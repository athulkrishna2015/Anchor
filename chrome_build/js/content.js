// Synchronously insert stylesheet to hide document element and prevent page content flashing
(function() {
    let style = document.createElement('style');
    style.id = 'anchor-hide-style';
    style.innerHTML = 'html { display: none !important; }';
    if (document.documentElement) {
        document.documentElement.appendChild(style);
    } else {
        let observer = new MutationObserver(function() {
            if (document.documentElement) {
                document.documentElement.appendChild(style);
                observer.disconnect();
            }
        });
        observer.observe(document, { childList: true, subtree: true });
    }
})();

function removeHideStyle() {
    let hideStyle = document.getElementById('anchor-hide-style');
    if (hideStyle) {
        hideStyle.remove();
    }
}

var anchorDomInitialized = false;
var activeInnerScroller = null;
var reInterventionTimerId = null;
var lastReelMediaKey = null;
var scrollCaptureAttached = false;
// Capture our injected jQuery up front: host pages (or other extensions)
// sometimes overwrite window.$/window.jQuery after injection, which would
// silently break every $a() call below if we kept resolving the global.
var anchorJQuery = (typeof jQuery !== 'undefined') ? jQuery : null;
function $a(sel) { return anchorJQuery ? anchorJQuery(sel) : $(sel); }

// --- Client-side log buffer (survives within a page; flushes to background) ---
var anchorLogBuffer = [];
var ANCHOR_LOG_MAX = 80;
var anchorLogFlushing = false;
var anchorLogTimerId = null;
function anchorLog(level, msg, ctx) {
    try {
        anchorLogBuffer.push({t: Date.now(), l: level, m: String(msg || ''), c: String(ctx || '')});
        if (anchorLogBuffer.length > ANCHOR_LOG_MAX) anchorLogBuffer = anchorLogBuffer.slice(anchorLogBuffer.length - ANCHOR_LOG_MAX);
        if (!anchorLogTimerId) {
            anchorLogTimerId = setInterval(flushAnchorLogs, 5000);
        }
        if (!anchorLogFlushing) flushAnchorLogs();
    } catch (e) {}
}
function flushAnchorLogs() {
    if (anchorLogFlushing) return;
    if (anchorLogBuffer.length === 0) return;
    // Stop retrying if the extension context has been invalidated (e.g. reload/update).
    if (!isFirefoxEnv() && (typeof chrome === 'undefined' || !chrome.runtime || !chrome.runtime.id)) {
        if (anchorLogTimerId) { clearInterval(anchorLogTimerId); anchorLogTimerId = null; }
        return;
    }
    anchorLogFlushing = true;
    var batch = anchorLogBuffer.splice(0, anchorLogBuffer.length);
    extSendMessage({type: "batchLogs", logs: batch}, function(response) {
        anchorLogFlushing = false;
        if (response === undefined) {
            // Background worker unreachable/asleep: restore the batch and wait
            // for the periodic interval instead of recursing in a tight loop.
            anchorLogBuffer = batch.concat(anchorLogBuffer);
            if (anchorLogBuffer.length > ANCHOR_LOG_MAX) {
                anchorLogBuffer = anchorLogBuffer.slice(anchorLogBuffer.length - ANCHOR_LOG_MAX);
            }
            return;
        }
        if (anchorLogBuffer.length > 0) flushAnchorLogs();
    });
}

function isFirefoxEnv() {
    return typeof browser !== 'undefined' && browser.runtime && typeof browser.runtime.sendMessage === 'function';
}

// chrome.runtime.sendMessage uses a callback in Chrome; in Firefox the
// browser.* promise form is the reliable path (callbacks may never fire
// while the background event page is waking up). Normalize both here.
function extSendMessage(message, callback, timeoutMs) {
    var done = false;
    var timer = null;
    function finish(response) {
        if (done) return;
        done = true;
        if (timer) { clearTimeout(timer); timer = null; }
        if (callback) callback(response);
    }
    // Safety net: UI flows (slider/decision) wait on these replies to fade
    // the overlay and start the sink. A silently dropped reply (background
    // worker asleep/killed mid-message) must never strand the user there,
    // so answer with undefined after a timeout and let callers proceed.
    timer = setTimeout(function() {
        console.warn('Anchor: sendMessage timed out (' + (message && message.type) + '), proceeding without reply.');
        finish(undefined);
    }, (typeof timeoutMs === 'number' && timeoutMs > 0) ? timeoutMs : 4000);
    try {
        if (isFirefoxEnv()) {
            var promise = browser.runtime.sendMessage(message);
            if (promise && typeof promise.then === 'function') {
                promise.then(finish, function() { finish(undefined); });
            } else {
                finish(undefined);
            }
        } else {
            chrome.runtime.sendMessage(message, function(response) {
                if (chrome.runtime.lastError) {
                    console.warn('Anchor: sendMessage failed: ' + chrome.runtime.lastError.message);
                    finish(undefined);
                } else {
                    finish(response);
                }
            });
        }
    } catch (e) {
        finish(undefined);
    }
}

function getEffectiveScrollTop() {
    var y = window.scrollY || 0;
    var d = document.documentElement ? (document.documentElement.scrollTop || 0) : 0;
    var b = document.body ? (document.body.scrollTop || 0) : 0;
    y = Math.max(y, d, b);
    if (activeInnerScroller && activeInnerScroller.isConnected) {
        y = Math.max(y, activeInnerScroller.scrollTop || 0);
    }
    return y;
}

function getEffectiveScrollHeight() {
    if (activeInnerScroller && activeInnerScroller.isConnected) {
        return activeInnerScroller.scrollHeight || 0;
    }
    var d = document.documentElement ? (document.documentElement.scrollHeight || 0) : 0;
    var b = document.body ? (document.body.scrollHeight || 0) : 0;
    return Math.max(d, b);
}

function isFormTarget(e) {
    var t = e && e.target;
    if (!t) return false;
    var tag = t.tagName;
    if (tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT') return true;
    return t.isContentEditable === true;
}

function runWhenBodyExists(callback) {
    if (document.body) {
        callback();
    } else {
        let observer = new MutationObserver(function() {
            if (document.body) {
                observer.disconnect();
                callback();
            }
        });
        observer.observe(document.documentElement || document, { childList: true, subtree: true });
    }
}

var depthBottomMeters = 10; //Depth in meters
var cpuSetting = 'high';
var reelLimit = 10;
var scrollBufferMeters = 2;
var reelBuffer = 2;
var isReelMode = false;
var reelsWatched = 0;
var lastUrl = window.location.href;
var depthBottomPixel;
var depthStart;

// Scroll loop tracker for scroll-based re-interventions
var currentScrollLoop = 1;
var globalSettings = null;
var visitedReels = [];
var visitedReelMediaKeys = [];

// The re-intervention overlay must not change the page: no body CSS that
// clamps scroll, no re-init. Media is paused while the overlay is visible.
var pausedSiteMedia = [];

function pauseSiteMedia() {
    pausedSiteMedia = pausedSiteMedia.filter(function(m) { return m && m.isConnected; });
    var media = document.querySelectorAll('video, audio');
    for (var i = 0; i < media.length; i++) {
        var m = media[i];
        if (!m.paused && !m.ended) {
            try {
                m.pause();
                if (pausedSiteMedia.indexOf(m) === -1) pausedSiteMedia.push(m);
            } catch (e) {}
        }
    }
}

var hapticsEnabled = true;
var visitStartedAt = null;

var lastUserGestureAt = 0;
['pointerdown', 'keydown', 'touchstart', 'click', 'input'].forEach(function(evt) {
    window.addEventListener(evt, function() { lastUserGestureAt = Date.now(); }, {capture: true, passive: true});
});

function buzz(pattern) {
    try {
        if (!hapticsEnabled || typeof navigator === 'undefined' || !navigator.vibrate) return;
        // Chrome blocks vibrate without transient user activation in this frame
        // and warns in the console. Require a fresh, real gesture in THIS frame
        // (slider drags, clicks, typing) — timer-driven buzzes stay silent.
        // Fail closed when the UserActivation API is unavailable.
        if (Date.now() - lastUserGestureAt > 5000) return;
        if (!navigator.userActivation || !navigator.userActivation.isActive) return;
        navigator.vibrate(pattern);
    } catch (e) {}
}

function pickRandom(arr) {
    return arr[Math.floor(Math.random() * arr.length)];
}

// One short buzz per minute stepped through, so dragging the time slider
// literally feels like spending minutes.
function buzzSteps(steps) {
    var n = Math.min(Math.abs(steps || 0), 10);
    if (!n) return;
    var pat = [];
    for (var i = 0; i < n; i++) {
        pat.push(12);
        if (i < n - 1) pat.push(35);
    }
    buzz(pat);
}

function timeEquivalents(mins) {
    return {
        pages: Math.max(1, Math.round(mins * 0.6)),
        walkM: mins * 80,
        words: mins * 2,
        pushups: mins * 12
    };
}

function resumeSiteMedia() {
    for (var i = 0; i < pausedSiteMedia.length; i++) {
        var m = pausedSiteMedia[i];
        if (m && m.isConnected) {
            try {
                var p = m.play();
                if (p && typeof p.catch === 'function') p.catch(function() {});
            } catch (e) {}
        }
    }
    pausedSiteMedia = [];
}

function checkReelMode() {
    var host = (window.location.hostname || '').toLowerCase();
    var path = window.location.pathname || '';
    function hostIs(domain) { return host === domain || host.endsWith('.' + domain); }
    if (hostIs('tiktok.com')) {
        var nonVideo = ['/messages', '/setting', '/login', '/signup', '/upload', '/about', '/legal', '/terms', '/privacy', '/business', '/creators'];
        for (var np = 0; np < nonVideo.length; np++) {
            if (path.indexOf(nonVideo[np]) === 0) return false;
        }
        return true;
    }
    if (hostIs('youtube.com') && path.indexOf('/shorts') === 0) return true;
    if (hostIs('instagram.com') && (path.indexOf('/reel') === 0 || path.indexOf('/reels') === 0)) return true;
    if (hostIs('facebook.com') && (path.indexOf('/reel') === 0 || path.indexOf('/reels') === 0)) return true;
    return false;
}

function getReelMediaKey() {
    // TikTok / Instagram reels often swap the <video> without changing the
    // URL, so URL polling alone misses swipes. Key on the dominant video.
    var best = null;
    var bestScore = -1;
    var vids = document.querySelectorAll('video');
    for (var i = 0; i < vids.length; i++) {
        var v = vids[i];
        if (!v.currentSrc) continue;
        var r = v.getBoundingClientRect();
        // A playing video must always win over larger paused preloads
        // (TikTok keeps the next video at full size; its area alone can
        // exceed a smaller playing element plus the old bonus).
        var score = (v.paused ? 0 : 10000000) + Math.max(0, r.width * r.height);
        if (score > bestScore) { bestScore = score; best = v; }
    }
    return best ? best.currentSrc : '';
}

var init = function(){

	if (anchorDomInitialized) return;
	anchorLog('info', 'init.start', window.location.href);
	// NOTE: anchorDomInitialized is only set after the DOM below is built.
	// Setting it up front meant a single throw left the sink dead for the
	// whole page lifetime with no way to retry — the root cause of the
	// intermittent "addon does nothing after the slider" reports.

	if ('scrollRestoration' in history) {
		history.scrollRestoration = 'manual';
	}
	window.scrollTo(0, 0);
	$a(window).scrollTop(0);

	if (window.location.hash) {
		setTimeout(function() {
			window.scrollTo(0, 0);
			$a(window).scrollTop(0);
		}, 50);
		setTimeout(function() {
			window.scrollTo(0, 0);
			$a(window).scrollTop(0);
		}, 200);
	}

	depthBottomPixel = meterToPixel(depthBottomMeters);
	depthStart = depthBottomMeters > scrollBufferMeters ? meterToPixel(scrollBufferMeters) : 0;

	// Create elements
	$a(".anchor").remove();
	$a("#anchor-blocker").remove();
	$a("html").append('<div class="anchor"></div>');
	$a(".anchor").append('<div class="creatures"></div>');
	$a(".anchor").append('<div class="sea"></div>');

	let showIndicator = globalSettings && globalSettings.showDepthIndicator !== false;
	if (showIndicator) {
		$a(".anchor").append('<div class="depth"><div class="depth--line"></div><div class="depth--line"></div><div class="depth--line"></div><div class="depth--line"></div><div class="depth--line"></div></div>');
		$a(".anchor").append('<div class="depth--marker"><div class="marker"><span>0m</span></div></div>');
	}

	loadCreatures();
	if (!visitStartedAt) visitStartedAt = Date.now();

	isReelMode = checkReelMode();
	if (isReelMode) {
		visitedReels = [window.location.href];
	}

    function attachScrollListener() {
        var ticking = false;
        var $window = $a(window);
        var $anchor = $a(".anchor");
        var $sea = $a(".sea");
        var $marker = $a(".marker");

        if (!scrollCaptureAttached) {
            scrollCaptureAttached = true;
            // Capture inner-element scrolling (Reddit/X/Instagram feeds scroll
            // an inner div, not the window). Scroll events do not bubble, but
            // a capture listener on window still sees them.
            window.addEventListener('scroll', function(e) {
                var t = e.target;
                if (t && t !== document && t.nodeType === 1 && t.scrollHeight > t.clientHeight) {
                    activeInnerScroller = t;
                    if (!isReelMode) $a(window).triggerHandler('scroll.anchorSink');
                }
            }, {passive: true, capture: true});
        }

        $window.off('scroll.anchorSink').on('scroll.anchorSink', function(e){
            if (!ticking) {
                ticking = true;
                var ran = false;
                var runScrollFrame = function() {
                    if (ran) return;
                    ran = true;
                    ticking = false;
                    try {
                    if (!depthBottomPixel || !Number.isFinite(depthBottomPixel) || depthBottomPixel <= 0) return;
                    if (depthStart === depthBottomPixel) return;
                    var s = getEffectiveScrollTop();
                    var docHeight = getEffectiveScrollHeight();

                    if ($anchor.outerHeight() != docHeight) {
                        $anchor.css({"height": docHeight + "px"});
                    }
                    var progress = (s - depthStart) / (depthBottomPixel - depthStart);
                    var easedProgress = progress * 0.99;
                    if (progress <= 0) {
                        $sea.css({"opacity": 0});
                    } else if (progress <= 1) {
                        $sea.css({"opacity": easedProgress});
                    } else {
                        if (s > depthBottomPixel) {
                            // Lock scrolling at rock bottom only if we don't trigger scroll-based re-interventions
                            if (globalSettings && globalSettings.reInterventionEnabled && globalSettings.reInterventionMode === 'scroll') {
                                // Allow infinite scrolling, color stays deep blue
                            } else if (activeInnerScroller && activeInnerScroller.isConnected && activeInnerScroller.scrollTop >= depthBottomPixel) {
                                activeInnerScroller.scrollTop = depthBottomPixel;
                            } else {
                                $window.scrollTop(depthBottomPixel);
                            }
                        }
                        $sea.css({"opacity": 0.99});
                    }

                    // Scroll-based Re-Intervention Check
                    if (globalSettings && globalSettings.reInterventionEnabled && globalSettings.reInterventionMode === 'scroll') {
                        let mult = globalSettings.reInterventionScrollMult || 1.0;
                        let threshold = depthBottomPixel * currentScrollLoop * mult;
                        if (s >= threshold && $a("#anchor-overlay").length === 0) {
                            currentScrollLoop++;
                            runReIntervention(globalSettings);
                        }
                    }

                    var markerProgress = (s / depthBottomPixel);
                    if (markerProgress < 0) markerProgress = 0;
                    if (markerProgress > 0.9 && $a(".rock").length == 0) {
                        $anchor.append('<svg class="rock" viewBox="0 0 1333 291" version="1.1" xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink"><g id="Page-1" stroke="none" stroke-width="1" fill="none" fill-rule="evenodd"><g id="Desktop-HD" transform="translate(-34.000000, -705.000000)" fill="#D8D8D8"><path d="M34,937.037871 L102.36719,782.763552 L195.974042,782.763552 L262.011649,859.900712 L396.492082,907.191989 L396.492082,949.404322 L262.011649,995.171538 L34,982.517914 L34,982.517914 Z M1216.41445,817.476134 L1136.52101,875.733964 L1089.01915,848.308754 L1078.10749,789.816737 L1023.71941,726.417772 L1036.0869,704.996645 L1117.73953,721.172024 L1229.73933,794.396771 L1216.41445,817.476134 Z M837.058065,952.238533 L982.51325,858.382082 L1132.35531,905.310308 L1132.35531,983.688137 L837.058065,952.238533 Z M549,861.613678 L698.562209,810 L782.472553,862.707043 L782.472553,981.125972 L634.21128,995.171538 L549,940.751588 L549,861.613678 Z M834.207142,798.121399 L915.213072,719.153854 L972.273831,758.637627 L972.273831,830.188964 L875.829517,858.382082 L817,830.188964 L834.207142,798.121399 Z M434.090409,903.686877 L387.590849,800.557712 L444.209388,760.442383 L511.445651,784.914382 L504.952619,885.185007 L458.338873,930.824055 L434.090409,903.686877 Z M1276.35036,837.894431 L1367.0178,905.549797 L1336.94641,968.084667 L1266.27598,979.277762 L1223.34276,888.431213 L1241.98581,825.91561 L1276.35036,837.894431 Z" id="Combined-Shape"></path></g></g></svg>');
                        $a(".rock").css({"top": (depthBottomPixel + window.innerHeight) + "px"});
                    }
                    if (markerProgress > 1) markerProgress = 1;
                    var pos = markerProgress * (window.innerHeight - 60);
                    $marker.css({"transform": "translate(0, " + pos + "px)"});
                    var m = Math.round(s / 100) / 10;
                    $marker.find("span").text(m + 'm');

                    } catch (e) {
                        // A throwing scroll frame must never wedge 'ticking'
                        // (it is already reset above) or kill the listener.
                        console.error('Anchor: scroll frame failed:', e);
                    }
                };
                if (window.requestAnimationFrame) window.requestAnimationFrame(runScrollFrame);
                // Hidden/background tabs throttle or suspend requestAnimationFrame;
                // without this fallback 'ticking' would stay true forever after
                // the tab is shown again and the depth meter would freeze.
                setTimeout(runScrollFrame, 60);
            }
        });
    }

    // Block downward scrolling using capture phase when limit is reached
    $a("body").append('<div id="anchor-blocker" style="position:fixed;top:0;left:0;width:100%;height:100%;z-index:9999999999;background:transparent;pointer-events:none;"></div>');
    $a("body").append('<div id="anchor-bottom-note">Rock bottom — the feed has nothing new down here. Scrolling back up is free.</div>');
    
    const stopEvent = (e) => {
        if (isFormTarget(e)) return;
        let shouldBlock = false;
        if (isReelMode) {
            shouldBlock = reelsWatched >= reelLimit;
        } else {
            // Only block scroll if not in scroll-based re-intervention mode
            if (globalSettings && globalSettings.reInterventionEnabled && globalSettings.reInterventionMode === 'scroll') {
                shouldBlock = false;
            } else {
                var s = getEffectiveScrollTop();
                shouldBlock = s >= depthBottomPixel;
            }
        }

        if (shouldBlock) {
            if (!document.documentElement.classList.contains('anchor-at-bottom')) {
                let noteEl = document.getElementById('anchor-bottom-note');
                if (noteEl) {
                    noteEl.textContent = pickRandom([
                        'Rock bottom — the feed has nothing new down here. Scrolling back up is free.',
                        'This is the floor. Everything below here is just the same loop again.',
                        'Nothing new lives past this point. Your attention is worth more than one more scroll.',
                        'Bottom reached. The only way out is up — and out.'
                    ]);
                }
            }
            document.documentElement.classList.add('anchor-at-bottom');
            e.preventDefault(); 
            e.stopPropagation(); 
            e.stopImmediatePropagation(); 
        }
    };
    
    window.addEventListener('wheel', function(e) {
        if (e.deltaY > 0) {
            stopEvent(e);
        } else {
            document.documentElement.classList.remove('anchor-at-bottom');
        }
    }, {passive:false, capture:true});
    
    let lastTouchY = 0;
    window.addEventListener('touchstart', function(e) {
        if (!e.touches || !e.touches.length) return;
        lastTouchY = e.touches[0].clientY;
    }, {passive:true, capture:true});
    
    window.addEventListener('touchmove', function(e) {
        if (!e.touches || !e.touches.length) return;
        let currentY = e.touches[0].clientY;
        if (lastTouchY > currentY) {
            stopEvent(e);
        } else {
            document.documentElement.classList.remove('anchor-at-bottom');
        }
        lastTouchY = currentY;
    }, {passive:false, capture:true});
    
    window.addEventListener('keydown', function(e){
        if(["ArrowDown","Space","PageDown"].indexOf(e.code) > -1) {
            stopEvent(e);
        } else if (["ArrowUp","PageUp","Home"].indexOf(e.code) > -1) {
            document.documentElement.classList.remove('anchor-at-bottom');
        }
    }, {passive:false, capture:true});

    if (isReelMode) {
        updateReelsUI();
    } else {
        attachScrollListener();
    }

    // DOM is in place and listeners are attached: from here on a re-entry
    // must never duplicate .anchor/#anchor-blocker/listeners.
    anchorLog('info', 'init.done', window.location.href);
    anchorDomInitialized = true;

    // Continuously poll for URL changes to handle SPA navigation
    setInterval(function() {
      try {
        if (window.location.href !== lastUrl) {
            var prevUrl = lastUrl;
            var wasReelMode = isReelMode;
            lastUrl = window.location.href;
            isReelMode = checkReelMode();
            anchorLog('nav', 'spa', prevUrl + ' -> ' + window.location.href);

            if (isReelMode && wasReelMode) {
                if (visitedReels.length > 1 && window.location.href === visitedReels[visitedReels.length - 2]) {
                    visitedReels.pop();
                    reelsWatched--;
                    if (reelsWatched < 0) reelsWatched = 0;
                } else {
                    visitedReels.push(window.location.href);
                    reelsWatched++;
                }
                lastReelMediaKey = getReelMediaKey() || null;
                updateReelsUI();
            } else if (isReelMode && !wasReelMode) {
                $a(window).off('scroll.anchorSink');
                visitedReels = [window.location.href];
                visitedReelMediaKeys = [];
                reelsWatched = 0;
                currentScrollLoop = 1;
                lastReelMediaKey = null;
                updateReelsUI();
            } else if (!isReelMode && wasReelMode) {
                $a(".sea").css({"opacity": 0});
                $a(".marker span").text("0m");
                visitedReels = [];
                visitedReelMediaKeys = [];
                currentScrollLoop = 1;
                lastReelMediaKey = null;
                attachScrollListener();
            }
        } else if (isReelMode) {
            var mediaKey = getReelMediaKey();
            if (mediaKey) {
                if (lastReelMediaKey === null) {
                    lastReelMediaKey = mediaKey;
                    if (visitedReelMediaKeys.indexOf(mediaKey) === -1) visitedReelMediaKeys.push(mediaKey);
                } else if (mediaKey !== lastReelMediaKey) {
                    lastReelMediaKey = mediaKey;
                    if (visitedReelMediaKeys.indexOf(mediaKey) === -1) {
                        visitedReelMediaKeys.push(mediaKey);
                        reelsWatched++;
                        updateReelsUI();
                    }
                }
            }
        }
      } catch (e) {
        // One bad SPA navigation frame must never kill the poller: the sink
        // would silently stop tracking feed/reel navigation for the page.
        console.error('Anchor: SPA poll tick failed:', e);
      }
    }, 500);

};

function updateReelsUI() {
    if (globalSettings && globalSettings.reInterventionEnabled && globalSettings.reInterventionMode === 'scroll' && $a("#anchor-overlay").length === 0) {
        let rMult = globalSettings.reInterventionScrollMult || 1.0;
        let rThreshold = reelLimit * currentScrollLoop * rMult;
        if (reelsWatched >= rThreshold) {
            currentScrollLoop++;
            runReIntervention(globalSettings);
            return;
        }
    }
    var safeReelLimit = Math.max(1, Number(reelLimit) || 1);
    var progress = 0;
    if (safeReelLimit > reelBuffer) {
        progress = (reelsWatched - reelBuffer) / (safeReelLimit - reelBuffer);
    } else {
        progress = reelsWatched / safeReelLimit;
    }
    var easedProgress = progress * 0.99;
    
    let markerProgress = progress;
    if (markerProgress < 0) markerProgress = 0;
    if (markerProgress > 1) markerProgress = 1;
    let markerPos = markerProgress * (window.innerHeight - 60);
    $a(".marker").css({"transform": "translate(0, " + markerPos + "px)"});
    let currentDepthMeters = Math.round(markerProgress * depthBottomMeters * 10) / 10;
    $a(".marker span").text(currentDepthMeters + 'm');
    
    if (progress <= 0) {
        $a(".sea").css({"opacity": 0});
        $a(".rock").remove();
    } else if (progress < 1) {
        $a(".sea").css({"opacity": easedProgress});
        $a(".rock").remove();
    } else {
        $a(".sea").css({"opacity": 0.99});
        if($a(".rock").length == 0){
            $a(".anchor").append('<svg class="rock" viewBox="0 0 1333 291" version="1.1" xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink"><g id="Page-1" stroke="none" stroke-width="1" fill="none" fill-rule="evenodd"><g id="Desktop-HD" transform="translate(-34.000000, -705.000000)" fill="#D8D8D8"><path d="M34,937.037871 L102.36719,782.763552 L195.974042,782.763552 L262.011649,859.900712 L396.492082,907.191989 L396.492082,949.404322 L262.011649,995.171538 L34,982.517914 L34,937.037871 Z M1216.41445,817.476134 L1136.52101,875.733964 L1089.01915,848.308754 L1078.10749,789.816737 L1023.71941,726.417772 L1036.0869,704.996645 L1117.73953,721.172024 L1229.73933,794.396771 L1216.41445,817.476134 Z M837.058065,952.238533 L982.51325,858.382082 L1132.35531,905.310308 L1132.35531,983.688137 L837.058065,952.238533 Z M549,861.613678 L698.562209,810 L782.472553,862.707043 L782.472553,981.125972 L634.21128,995.171538 L549,940.751588 L549,861.613678 Z M834.207142,798.121399 L915.213072,719.153854 L972.273831,758.637627 L972.273831,830.188964 L875.829517,858.382082 L817,830.188964 L834.207142,798.121399 Z M434.090409,903.686877 L387.590849,800.557712 L444.209388,760.442383 L511.445651,784.914382 L504.952619,885.185007 L458.338873,930.824055 L434.090409,903.686877 Z M1276.35036,837.894431 L1367.0178,905.549797 L1336.94641,968.084667 L1266.27598,979.277762 L1223.34276,888.431213 L1241.98581,825.91561 L1276.35036,837.894431 Z" id="Combined-Shape"></path></g></g></svg>');
        }
        $a(".rock").css({"top": (window.innerHeight - 200) + "px"});
    }

    if (reelsWatched < reelLimit) {
        document.documentElement.classList.remove('anchor-at-bottom');
        $a("body").removeClass('anchor-at-bottom');
    }
}

function meterToPixel(m){
	return m * 1000;
}

function loadCreatures(){
	var fishCount = 30;
	if (cpuSetting === 'low') fishCount = 5;
	if (cpuSetting === 'none') fishCount = 0;

	for(var i = 1; i <= fishCount; i++){
		var pos = depthStart + (window.innerHeight * 1.1) + ((1 - Math.pow(i / fishCount, 2)) * (depthBottomPixel - depthStart));
		var jellyLeft = (Math.random() * 100);
		var delay = Math.random() * 6;
		var fish1 = '<div class="creature--wrapper" style="transform: translate(0, ' + pos + 'px)"><svg class="fish creature" style="animation-delay: ' + delay + 's;" width="101px" height="44px" viewBox="0 0 101 44" version="1.1" xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink"><g id="Page-1" stroke="none" stroke-width="1" fill="none" fill-rule="evenodd"><g id="Desktop-HD" transform="translate(-101.000000, -173.000000)" fill="#FFD400"><path d="M145.355311,217 L101.355311,217 L145.355311,173 L189.355311,173 L189.355311,217 L145.355311,217 Z M201.623182,207.354662 L189.355311,195.086792 L201.623182,182.818921 L201.623182,207.354662 Z" id="Combined-Shape"></path></g></g></svg></div>';
		var fish2 = '<div class="creature--wrapper" style="transform: translate(0, ' + pos + 'px)"><svg class="fish2 creature" style="animation-delay: ' + delay + 's;" width="101px" height="44px" viewBox="0 0 101 44" version="1.1" xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink"><g id="Page-1" stroke="none" stroke-width="1" fill="none" fill-rule="evenodd"><g id="Desktop-HD" transform="translate(-101.000000, -173.000000)" fill="#FF8D00"><path d="M145.355311,217 L101.355311,217 L145.355311,173 L189.355311,173 L189.355311,217 L145.355311,217 Z M201.623182,207.354662 L189.355311,195.086792 L201.623182,182.818921 L201.623182,207.354662 Z" id="Combined-Shape"></path></g></g></svg></div>';
		var jelly = '<div class="creature--wrapper jelly--wrapper" style="transform: translate(' + jellyLeft + 'vw, ' + pos + 'px)"><svg class="jelly creature" style="animation-delay: ' + delay + 's;" width="32px" height="38px" viewBox="0 0 32 38" version="1.1" xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink"><g id="Page-1" stroke="none" stroke-width="1" fill="none" fill-rule="evenodd"><g id="Group-2" transform="translate(0.460966, 0.482941)"><g id="Group" fill="#FFD1D1"><path d="M0,15.5390344 C0,6.95706267 6.95706267,0 15.5390344,0 C24.1210061,0 31.0780688,6.95706267 31.0780688,15.5390344 L0,15.5390344 Z" id="Combined-Shape"></path><rect id="Rectangle" x="0" y="15.5170591" width="31.0780688" height="4"></rect></g><path d="M15.5390344,13.7855223 L15.5390344,35.31971" id="Line" stroke="#FFD1D1" stroke-width="4" stroke-linecap="square"></path><path d="M25.5548655,10 L25.5548655,31.5341877" id="Line-Copy" stroke="#FFD1D1" stroke-width="4" stroke-linecap="square"></path><path d="M5.52320328,10 L5.52320328,31.5341877" id="Line-Copy-2" stroke="#FFD1D1" stroke-width="4" stroke-linecap="square"></path></g></g></svg></div>';
		var fishRandom = Math.round(Math.random() * 2);
		if(fishRandom == 0){
			$a(".creatures").append(fish1);
		} else if(fishRandom == 1) {
			$a(".creatures").append(fish2);
		} else {
			$a(".creatures").append(jelly);
		}


	}

	var whalePos = depthStart + (0.7 * (depthBottomPixel - depthStart));
	var whale = '<div class="creature--wrapper" style="transform: translate(0, ' + whalePos + 'px)"><svg class="whale creature" xmlns="http://www.w3.org/2000/svg" viewBox="0 0 392.4 194.84"><defs><style>.cls-1{fill:#dae3ec;}.cls-2{fill:#b5c8d7;}.cls-3{fill:#e6eef2;}</style></defs><title>Whale_1</title><g id="Layer_2" data-name="Layer 2"><g id="Layer_1-2" data-name="Layer 1"><polygon class="cls-1" points="285.05 153.09 158.05 194.09 75.05 173.09 16.05 135.09 0 95.62 285.05 153.09"/><polygon class="cls-2" points="392.4 51.97 368.55 59.92 343.17 55.34 285.05 153.09 0 95.62 58.54 53.2 338.66 53.48 337.06 26.9 350.82 0 356.02 39.44 392.4 51.97"/><polygon class="cls-3" points="286.06 153.84 159.06 194.84 76.06 173.84 17.06 135.84 1.01 96.37 286.06 153.84"/></g></g></svg></div>';
	$a(".creatures").append(whale);

}

function runAnchorIntervention(settings, onComplete) {
    if ($a("#anchor-overlay").length > 0) return;

    let type = settings.anchorType;
    let duration = settings.escalatingDelayEnabled && settings.effectiveAnchorDuration ? settings.effectiveAnchorDuration : (settings.anchorDuration + Math.min((settings.attemptsCount24h || 0) * 2, 20));
    let phrase = settings.anchorPhrase;
    let textLength = settings.anchorTextLength;
    let textComplexity = settings.anchorTextComplexity;
    let closeTabOnLeave = settings.closeTabOnLeave;

    let mathComplexity = settings.anchorMathComplexity || 'medium';
    let rawAlts = settings.anchorAlternativesList || '';
    let showIntentionWarning = settings.anchorIntentionWarning === undefined ? true : settings.anchorIntentionWarning;

    let siteName = window.location.hostname;
    if (siteName.startsWith("www.")) {
        siteName = siteName.substring(4);
    } else if (siteName.startsWith("m.")) {
        siteName = siteName.substring(2);
    }

    let overlay = $a('<div id="anchor-overlay"></div>');
    let wrapper = $a('<div class="anchor-wrapper"></div>');
    overlay.append(wrapper);
    $a("body").append(overlay);
    // Re-interventions are pure overlays: never clamp the page scroll/layout.
    let usesBodyLock = !settings.isReIntervention;
    if (usesBodyLock) $a("body").addClass("anchor-active");
    removeHideStyle();
    pauseSiteMedia();
    let mediaGuardId = setInterval(function() {
        if (!overlay[0] || !document.contains(overlay[0])) {
            clearInterval(mediaGuardId);
            return;
        }
        pauseSiteMedia();
    }, 1000);

    function prependFavicon() {
        let uniqueId = "fav-" + Math.random().toString(36).substr(2, 9);
        wrapper.append(`
            <div id="${uniqueId}" class="anchor-favicon-placeholder" style="width:48px; height:48px; border-radius:10px; margin:0 auto 24px auto; box-shadow:0 4px 12px rgba(0,0,0,0.25); display:flex; align-items:center; justify-content:center; background:#27272a; border:1px solid #3f3f46; font-size:24px; font-weight:700; color:#cbd5e1;">
                🌐
            </div>
        `);
        
        extSendMessage({type: "fetchFavicon", domain: siteName}, function(response) {
            if (response && typeof response.dataUrl === 'string' && response.dataUrl.startsWith('data:image/')) {
                let img = $a('<img class="anchor-favicon" style="width:48px; height:48px; border-radius:10px; margin:0 auto 24px auto; box-shadow:0 4px 12px rgba(0,0,0,0.25); display:block;" />').attr('src', response.dataUrl);
                $a(`#${uniqueId}`).replaceWith(img);
            }
        });
    }

    function logAttempt(action, callback) {
        extSendMessage({type: "logAttempt", action: action}, function(response) {
            if (callback) callback();
        });
    }

    function handleCancel() {
        logAttempt('saved');
        if (closeTabOnLeave) {
            extSendMessage({type: "closeTab"});
        } else {
            if (document.referrer && /^https?:\/\//i.test(document.referrer)) {
                window.location.href = document.referrer;
            } else {
                var hrefBeforeBack = window.location.href;
                history.back();
                setTimeout(function() {
                    if (window.location.href === hrefBeforeBack) {
                        window.location.href = "https://www.google.com";
                    }
                }, 800);
            }
        }
    }

    // Single, guarded completion path for every "let me in" exit. The sink
    // (via onComplete -> init) and the re-intervention timer must start even
    // if the background reply is lost or slow — otherwise the addon looks
    // dead for the rest of the page right after the slider.
    var interventionFinished = false;
    function finishIntervention() {
        if (interventionFinished) return;
        interventionFinished = true;
        clearInterval(mediaGuardId);
        anchorLog('intervention', 'finish', settings.isReIntervention ? 'reintervention' : 'anchor');
        try { if (usesBodyLock) $a("body").removeClass("anchor-active"); } catch (e) {}
        try { overlay.css("opacity", "0"); } catch (e) {}
        setTimeout(function() {
            try { overlay.remove(); } catch (e) {}
            try { resumeSiteMedia(); } catch (e) {}
            try { onComplete(); } catch (e) {
                console.error('Anchor: completion step failed:', e);
            }
            // Last-resort recovery: if the sink never actually appeared
            // (init threw, or onComplete was a no-op in this flow), retry
            // it once shortly after — better a late sink than a dead page.
            setTimeout(function() {
                try {
                    if (!document.querySelector('.anchor') && !document.querySelector('#anchor-overlay') && settings.sinkingEnabled !== false && !settings.isReIntervention) {
                        init();
                    }
                } catch (e) { console.error('Anchor: sink recovery failed:', e); }
            }, 1200);
        }, 500);
    }

    function handleProceed() {
        if (settings.anchorBypassMode === 'cooldown' && settings.reInterventionEnabled !== false) {
            showCooldownDecisionScreen();
        } else {
            logAttempt('opened');
            extSendMessage({type: "bypassSuccess"}, function() {
                finishIntervention();
            });
        }
    }

    function generateMathProblem(complexity) {
        let num1, num2, answer, text;
        if (complexity === 'easy') {
            num1 = Math.floor(Math.random() * 20) + 5;
            num2 = Math.floor(Math.random() * 20) + 5;
            answer = num1 + num2;
            text = `${num1} + ${num2} = ?`;
        } else if (complexity === 'hard') {
            num1 = Math.floor(Math.random() * 11) + 11;
            num2 = Math.floor(Math.random() * 8) + 3;
            answer = num1 * num2;
            text = `${num1} * ${num2} = ?`;
        } else { // medium
            num1 = Math.floor(Math.random() * 8) + 2;
            num2 = Math.floor(Math.random() * 8) + 2;
            answer = num1 * num2;
            text = `${num1} * ${num2} = ?`;
        }
        return {
            question: text,
            answer: answer.toString()
        };
    }

    function showCooldownDecisionScreen() {
        wrapper.empty();
        prependFavicon();
        
        // Reset card wrapper styling to a clean transparent layout for full-screen slider view
        wrapper.css({
            "background": "transparent",
            "border": "none",
            "box-shadow": "none",
            "backdrop-filter": "none",
            "max-width": "600px",
            "padding": "0"
        });

        let capitalizedDomain = siteName.split('.')[0];
        capitalizedDomain = capitalizedDomain.charAt(0).toUpperCase() + capitalizedDomain.slice(1);

        wrapper.append($a('<h2 style="font-size:32px; font-weight:700; color:#ffffff; margin-bottom:12px; font-family:\'Outfit\', sans-serif;"></h2>').text(`How much time do you need on ${capitalizedDomain}?`));
        wrapper.append('<p style="font-size:16px; color:#a1a1aa; margin-bottom:48px; font-family:\'Outfit\', sans-serif;">Be realistic – give yourself the time you need to complete the task in mind.</p>');

        // Slider Container
        let sliderContainer = $a('<div style="width:100%; display:flex; flex-direction:column; align-items:center; gap:24px; margin-bottom:48px;"></div>');
        
        let maxVal = parseInt(settings.reInterventionInterval) || 10;
        let defaultVal = parseInt(settings.activeCooldownRemainingMinutes) || 1;
        if (defaultVal > maxVal) defaultVal = maxVal;
        
        let slider = $a(`<input type="range" min="1" max="${maxVal}" value="${defaultVal}" style="width:100%; max-width:360px; -webkit-appearance:none; -moz-appearance:none; appearance:none; height:32px; background:transparent; outline:none;">`);
        
        // CSS for range track and thumb (scoped to #anchor-overlay, bypassing Firefox clipping)
        let styleTag = $a('<style>' +
            '#anchor-overlay input[type=range]::-webkit-slider-runnable-track { width: 100%; height: 6px; background: #27272a; border-radius: 3px; }' +
            '#anchor-overlay input[type=range]::-moz-range-track { width: 100%; height: 6px; background: #27272a; border-radius: 3px; }' +
            '#anchor-overlay input[type=range]::-webkit-slider-thumb { -webkit-appearance: none; height: 24px; width: 24px; border-radius: 50%; background: #ffffff; cursor: pointer; box-shadow: 0 2px 6px rgba(0,0,0,0.3); margin-top: -9px; }' +
            '#anchor-overlay input[type=range]::-moz-range-thumb { height: 24px; width: 24px; border-radius: 50%; background: #ffffff; cursor: pointer; border: none; box-shadow: 0 2px 6px rgba(0,0,0,0.3); }' +
            '</style>');
        overlay.append(styleTag);

        let valueDisplay = $a(`<div style="font-size:28px; font-weight:700; color:#ffffff; font-family:'Outfit', sans-serif;">${defaultVal} minute${defaultVal > 1 ? 's' : ''}</div>`);
        
        sliderContainer.append(slider).append(valueDisplay);
        if (slider[0]) slider[0].focus();
        wrapper.append(sliderContainer);

        let costDisplay = $a('<div style="font-size:14px; color:#eab308; font-family:\'Outfit\', sans-serif; text-align:center; max-width:420px; line-height:1.5;"></div>');
        function updateSliderCost(val) {
            let mins = parseInt(val, 10) || 1;
            let eq = timeEquivalents(mins);
            // Phrasing rotates deterministically with the chosen minutes so the
            // numbers stay stable while dragging; today-count folds into this
            // single block instead of stacking a second message below it.
            let templates = [
                `That is about ${eq.pages} page${eq.pages > 1 ? 's' : ''} of a book, ${eq.walkM} m of a walk, or ${eq.words} words of a new language you will never learn while scrolling.`,
                `${mins} minute${mins > 1 ? 's' : ''} here is ${eq.pages} page${eq.pages > 1 ? 's' : ''} unread, ${eq.walkM} m unwalked, ${eq.words} words unlearned.`,
                `Spend it here and it is gone: ${eq.pages} page${eq.pages > 1 ? 's' : ''}, ${eq.walkM} m, ${eq.words} words. Gone either way — your call.`
            ];
            let text = templates[mins % templates.length];
            let todayCount = settings.attemptsCount24h || 0;
            if (todayCount > 0) {
                text += ` You have already opened ${siteName} ${todayCount} time${todayCount > 1 ? 's' : ''} today.`;
            }
            costDisplay.text(text);
        }
        updateSliderCost(defaultVal);
        sliderContainer.append(costDisplay);

        let lastSliderVal = defaultVal;
        slider.on('input', function() {
            let val = $a(this).val();
            valueDisplay.text(`${val} minute${val > 1 ? 's' : ''}`);
            let valNum = parseInt(val, 10);
            if (Number.isFinite(valNum) && valNum !== lastSliderVal) {
                buzzSteps(valNum - lastSliderVal);
                lastSliderVal = valNum;
            }
            updateSliderCost(val);
        });

        // Action Buttons
        let cancelBtn = $a('<button class="anchor-btn" style="background:#6366f1; color:white; border:none; padding:14px 48px; border-radius:9999px; font-size:16px; font-weight:600; cursor:pointer; outline:none; transition:background 0.2s; margin-bottom:24px; width:100%; max-width:280px; font-family:\'Outfit\', sans-serif;"></button>').text(`I don't want to open ${capitalizedDomain}`);
        let proceedBtn = $a('<button style="background:transparent; border:none; color:#a1a1aa; font-size:15px; font-weight:600; cursor:pointer; outline:none; text-decoration:underline; font-family:\'Outfit\', sans-serif;"></button>').text(`Continue to ${capitalizedDomain}`);

        wrapper.append(cancelBtn).append(proceedBtn);

        cancelBtn.click(handleCancel);
        proceedBtn.click(function() {
            // Disable immediately: a double-click (or a slow background reply)
            // must not fire the completion path twice.
            proceedBtn.prop('disabled', true);
            let parsedMins = parseInt(slider.val(), 10);
            let selectedMins = Number.isFinite(parsedMins) ? Math.min(maxVal, Math.max(1, parsedMins)) : 1;
            anchorLog('slider', 'set', selectedMins + ' min');
            logAttempt('opened');

            // The visit window and the next check-in use the same selected duration.
            settings.anchorBypassTime = selectedMins;
            settings.reInterventionInterval = selectedMins;

            extSendMessage({
                type: "bypassSuccessCustom",
                durationMinutes: selectedMins
            }, function() {
                finishIntervention();
            });
        });
    }

    function showDecisionScreen() {
        wrapper.empty();
        prependFavicon();
        wrapper.append('<div class="anchor-title">Mindful Check-in</div>');
        wrapper.append($a('<div class="anchor-subtitle"></div>').text('You paused. Do you still want to visit ' + siteName + '?'));
        // Exactly one persuasion line per screen, picked at random from the pool.
        let urgeLines = [
            'An urge peaks after about a minute and fades if you do not feed it. Ride this one out.',
            'Nothing on this page will matter in an hour. Your evening could.',
            'Future you is watching this exact choice.',
            'You came here on autopilot. Staying is a decision. Make it one.',
            'The feed is infinite. Your attention is not.',
            'How will you feel about this visit at dinner tonight?',
            'This tab is one tap away from costing you the evening.',
            'Boredom is not an emergency. It is a doorbell — answer it with something real.'
        ];
        if ((settings.savedStreakDays || 0) >= 2) {
            urgeLines.push(
                `${settings.savedStreakDays} days in a row you closed this tab instead. Today can keep the streak.`,
                `That ${settings.savedStreakDays}-day streak is future you begging you not to break it.`
            );
        }
        wrapper.append($a('<div class="anchor-subtitle" style="color:#eab308; margin-bottom:18px;"></div>').text(pickRandom(urgeLines)));
        
        let actionBox = $a('<div class="anchor-choices"></div>');
        let cancelBtn = $a('<button class="anchor-btn anchor-btn-secondary">No, close this tab</button>');
        let proceedBtn = $a('<button class="anchor-btn anchor-btn-primary">Yes, I need to open it</button>');
        actionBox.append(cancelBtn).append(proceedBtn);
        wrapper.append(actionBox);

        cancelBtn.click(handleCancel);
        proceedBtn.click(handleProceed);
        if (proceedBtn[0]) proceedBtn[0].focus();
    }

    prependFavicon();

    function runBreathCycle(showStats) {
        var bubbleMargin = showStats ? '30px' : '50px';
        wrapper.css({
            "background": "transparent",
            "border": "none",
            "box-shadow": "none",
            "backdrop-filter": "none"
        });

        if (showStats) {
            let instructionText = $a('<h1 style="font-size:24px; font-weight:600; color:#cbd5e1; font-family:\'Outfit\', sans-serif; text-align:center; margin-bottom: 20px;"></h1>').text(phrase);
            wrapper.append(instructionText);
        }

        let secondsLeft = duration;
        let elapsed = 0;
        let timerId;
        // Event-driven focus tracking — more reliable than polling document.hasFocus()
        // on mobile/touch devices where hasFocus() can return false for 100-500ms after
        // the tab becomes active again.
        let isTabActive = !document.hidden && document.hasFocus();

        let bubble = $a(`
            <div class="breath-bubble" style="width: 140px; height: 140px; border-radius: 50%; background: radial-gradient(circle, rgba(99, 102, 241, 0.1) 0%, rgba(6, 182, 212, 0.4) 100%); border: 2px solid rgba(6, 182, 212, 0.6); box-shadow: 0 0 30px rgba(6, 182, 212, 0.3); display: flex; flex-direction: column; align-items: center; justify-content: center; margin: ${bubbleMargin} auto; transition: transform 3.8s ease-in-out, box-shadow 3.8s ease-in-out, background 3.8s ease-in-out; transform: scale(0.9); pointer-events: none;">
                <span class="breath-action" style="font-size: 20px; font-weight: 700; color: #ffffff; text-shadow: 0 1px 4px rgba(0,0,0,0.5);">Breathe</span>
                <span class="breath-timer" style="font-size: 14px; font-weight: 500; color: rgba(255, 255, 255, 0.6); margin-top: 4px; display: block;">${secondsLeft}s left</span>
            </div>
        `);
        wrapper.append(bubble);
        
        if (showStats) {
            let statsLabel = $a('<div style="font-size: 14px; color: #71717a; text-align:center; margin-top:20px;">Loading stats...</div>');
            wrapper.append(statsLabel);

            let count = settings.attemptsCount24h || 0;
            let statsText = count > 0
                ? `Attempts to open ${siteName} in last 24h: ${count}`
                : `First attempt to open ${siteName} today`;
            if ((settings.savedStreakDays || 0) >= 2) {
                statsText += ` \u2022 ${settings.savedStreakDays}-day streak of choosing real life over this tab.`;
            }
            statsLabel.text(statsText);
        }
        
        function updateBreathCycle() {
            let phase = elapsed % 8;
            if (phase < 4) {
                if (phase === 0 || bubble.find(".breath-action").text().indexOf("Inhale") === -1) {
                    bubble.css({
                        "transform": "scale(1.35)",
                        "box-shadow": "0 0 45px rgba(6, 182, 212, 0.6)",
                        "background": "radial-gradient(circle, rgba(6, 182, 212, 0.2) 0%, rgba(6, 182, 212, 0.6) 100%)"
                      });
                }
                bubble.find(".breath-action").text("Inhale");
            } else {
                if (phase === 4 || bubble.find(".breath-action").text().indexOf("Exhale") === -1) {
                    bubble.css({
                        "transform": "scale(0.9)",
                        "box-shadow": "0 0 15px rgba(6, 182, 212, 0.1)",
                        "background": "radial-gradient(circle, rgba(99, 102, 241, 0.05) 0%, rgba(99, 102, 241, 0.25) 100%)"
                    });
                }
                bubble.find(".breath-action").text("Exhale");
            }
        }

        var breathAnimTimerId = null;
        function scheduleBreathAnim() {
            if (breathAnimTimerId) clearTimeout(breathAnimTimerId);
            breathAnimTimerId = setTimeout(function() {
                breathAnimTimerId = null;
                if (isTabActive) updateBreathCycle();
            }, 150);
        }

        function doReset(animate) {
            if (breathAnimTimerId) { clearTimeout(breathAnimTimerId); breathAnimTimerId = null; }
            elapsed = 0;
            secondsLeft = duration;
            bubble.find(".breath-timer").text(`${secondsLeft}s left`);
            bubble.find(".breath-action").text(animate ? "Inhale" : "Paused");
            bubble.css({
                "transform": "scale(0.9)",
                "box-shadow": "0 0 30px rgba(6, 182, 212, 0.3)",
                "background": "radial-gradient(circle, rgba(99, 102, 241, 0.1) 0%, rgba(6, 182, 212, 0.4) 100%)"
            });
            if (bubble[0]) { bubble[0].offsetHeight; }
            if (animate) scheduleBreathAnim();
        }

        function startTicking() {
            clearInterval(timerId);
            timerId = setInterval(function() {
                if (!bubble[0] || !document.contains(bubble[0])) {
                    clearInterval(timerId);
                    cleanupListeners();
                    return;
                }
                elapsed++;
                secondsLeft--;
                if (secondsLeft <= 0) {
                    clearInterval(timerId);
                    cleanupListeners();
                    wrapper.css({
                        "background": "#18181b",
                        "border": "1px solid #27272a",
                        "box-shadow": "0 10px 30px rgba(0, 0, 0, 0.5)",
                        "padding": "32px 24px"
                    });
                    showDecisionScreen();
                } else {
                    bubble.find(".breath-timer").text(`${secondsLeft}s left`);
                    updateBreathCycle();
                }
            }, 1000);
        }

        var pendingGainId = null;
        function handleFocusLost() {
            if (pendingGainId) { clearTimeout(pendingGainId); pendingGainId = null; }
            if (!isTabActive) return; // already paused — ignore double-fires
            isTabActive = false;
            clearInterval(timerId);
            doReset(false);
        }

        function handleFocusGained() {
            if (isTabActive) return; // already running
            if (document.hidden) return; // visibility hasn't resolved yet
            isTabActive = true;
            doReset(true); // fresh start so the user sees a clean timer
            startTicking();
        }

        function handleVisibilityChange() {
            if (document.hidden) {
                handleFocusLost();
            } else {
                // Small delay so document.hasFocus() has time to settle on mobile
                if (pendingGainId) clearTimeout(pendingGainId);
                pendingGainId = setTimeout(function() { pendingGainId = null; handleFocusGained(); }, 150);
            }
        }

        window.addEventListener('blur', handleFocusLost);
        window.addEventListener('focus', handleFocusGained);
        document.addEventListener('visibilitychange', handleVisibilityChange);

        function cleanupListeners() {
            if (pendingGainId) { clearTimeout(pendingGainId); pendingGainId = null; }
            if (breathAnimTimerId) { clearTimeout(breathAnimTimerId); breathAnimTimerId = null; }
            window.removeEventListener('blur', handleFocusLost);
            window.removeEventListener('focus', handleFocusGained);
            document.removeEventListener('visibilitychange', handleVisibilityChange);
        }
        
        if (isTabActive) {
            bubble.find(".breath-action").text("Inhale");
            scheduleBreathAnim();
            startTicking();
        } else {
            bubble.find(".breath-action").text("Paused");
        }
    }

    if (type === 'basicBreath') {
        runBreathCycle(true);
    } else if (type === 'minimalBreath') {
        runBreathCycle(false);
    } else if (type === 'typeRandomText') {
        wrapper.append('<div class="anchor-title">Solve the math problem to unlock</div>');
        wrapper.append('<div class="anchor-subtitle">Focus your attention by typing the correct answer below:</div>');

        let mathObj = generateMathProblem(mathComplexity);
        let targetCode = mathObj.answer;

        let mathBox = $a('<div class="anchor-math-box"></div>');
        mathBox.append('<div class="anchor-math-eq" style="font-family: monospace !important; font-size: 32px; font-weight: 800; background: rgba(0,0,0,0.2); padding: 15px; border-radius: 8px;">' + mathObj.question + '</div>');
        let mathInput = $a('<input type="text" class="anchor-math-input" placeholder="Type answer here..." style="font-family: monospace !important;" autocomplete="off" spellcheck="false">');
        mathBox.append(mathInput);
        wrapper.append(mathBox);

        let statusMsg = $a('<div style="font-size: 13px; margin: 10px 0; min-height: 20px; color:#feb2b2;"></div>');
        wrapper.append(statusMsg);

        let actionBox = $a('<div class="anchor-choices"></div>');
        let cancelBtn = $a('<button class="anchor-btn anchor-btn-secondary">No, close this tab</button>');
        let proceedBtn = $a('<button class="anchor-btn anchor-btn-primary" disabled></button>').text('Open ' + siteName);
        actionBox.append(cancelBtn).append(proceedBtn);
        wrapper.append(actionBox);

        cancelBtn.click(handleCancel);
        proceedBtn.click(handleProceed);

        mathInput.focus();
        mathInput.on('input', function() {
            let val = String($a(this).val() || '').trim().replace(/^0+(?=\d)/, '');
            
            if (val === targetCode) {
                buzz([15, 40, 15]);
                proceedBtn.prop('disabled', false);
                mathInput.css('border-color', '#48bb78');
                statusMsg.text("Match! You can proceed.").css("color", "#48bb78");
            } else if (targetCode.startsWith(val)) {
                proceedBtn.prop('disabled', true);
                mathInput.css('border-color', 'rgba(255, 255, 255, 0.15)');
                statusMsg.text("");
            } else {
                buzz([70, 40, 70]);
                statusMsg.text("Oops! You made a mistake. Re-generating puzzle!").css("color", "#feb2b2");
                $a(this).val("");
                mathObj = generateMathProblem(mathComplexity);
                targetCode = mathObj.answer;
                mathBox.find(".anchor-math-eq").text(mathObj.question);
                proceedBtn.prop('disabled', true);
                mathInput.css('border-color', '#e53e3e');
            }
        });

    } else if (type === 'alternative') {
        wrapper.append('<div class="anchor-title">Healthy Alternatives</div>');
        wrapper.append($a('<div class="anchor-subtitle"></div>').text('Would you rather do something else instead of visiting ' + siteName + '?'));

        let altList = $a('<div class="anchor-alt-list"></div>');
        
        let displayAlts = [];
        if (rawAlts && rawAlts.trim().length > 0) {
            displayAlts = rawAlts.split("\n")
                .map(line => line.trim())
                .filter(line => line.length > 0);
        }
        
        if (displayAlts.length === 0) {
            displayAlts = [
                "📚 Read a few pages of a book",
                "💧 Drink a glass of water",
                "🧘 Stretch and take a deep breath",
                "🚶 Go for a short 5-minute walk"
            ];
        }

        displayAlts.forEach(alt => {
            altList.append($a('<div class="anchor-alt-item"></div>').text(alt));
        });
        wrapper.append(altList);

        let actionBox = $a('<div class="anchor-choices"></div>');
        let cancelBtn = $a('<button class="anchor-btn anchor-btn-primary">Yes, I will do one of these!</button>');
        let proceedBtn = $a('<button class="anchor-btn anchor-btn-secondary"></button>').text('No, open ' + siteName + ' (5s delay)');
        actionBox.append(cancelBtn).append(proceedBtn);
        wrapper.append(actionBox);

        cancelBtn.click(handleCancel);
        
        let secondsLeft = 5;
        proceedBtn.prop('disabled', true);
        proceedBtn.text('No, open ' + siteName + ' (' + secondsLeft + 's)');
        
        let delayId = setInterval(function() {
            if (!proceedBtn[0] || !document.contains(proceedBtn[0])) { clearInterval(delayId); return; }
            secondsLeft--;
            if (secondsLeft <= 0) {
                clearInterval(delayId);
                proceedBtn.prop('disabled', false);
                proceedBtn.text('No, open ' + siteName);
            } else {
                proceedBtn.text('No, open ' + siteName + ' (' + secondsLeft + 's)');
            }
        }, 1000);

        proceedBtn.click(handleProceed);

    } else if (type === 'emotion') {
        wrapper.append('<div class="anchor-title">State Your Intention</div>');
        wrapper.append($a('<div class="anchor-subtitle"></div>').text('Why are you opening ' + siteName + ' right now?'));

        let optionBox = $a('<div class="anchor-intention-box"></div>');
        let optionList = $a('<div class="anchor-option-list"></div>');
        
        let options = [
            { id: "work", label: "💼 Essential for work or study" },
            { id: "comm", label: "💬 Message someone / quick reply" },
            { id: "info", label: "🔍 Lookup specific information" },
            { id: "bored", label: "🥱 Mindless scrolling / bored" }
        ];

        options.forEach(opt => {
            let item = $a('<div class="anchor-option-item" data-id="' + opt.id + '"><input type="radio" name="anchor-opt" id="opt-' + opt.id + '"><label for="opt-' + opt.id + '">' + opt.label + '</label></div>');
            optionList.append(item);
        });
        optionBox.append(optionList);
        wrapper.append(optionBox);

        let actionBox = $a('<div class="anchor-choices"></div>');
        let cancelBtn = $a('<button class="anchor-btn anchor-btn-secondary">No, close this tab</button>');
        let proceedBtn = $a('<button class="anchor-btn anchor-btn-primary" disabled></button>').text('Open ' + siteName);
        actionBox.append(cancelBtn).append(proceedBtn);
        wrapper.append(actionBox);

        cancelBtn.click(handleCancel);
        let boredMathDone = false;
        proceedBtn.click(function() {
            if (selectedId !== 'bored' || boredMathDone || !showIntentionWarning) {
                handleProceed();
                return;
            }
            // "Mindless scrolling" is the one answer that must earn its way in:
            // solve a quick equation first. Genuine reasons skip this entirely.
            boredMathDone = true;
            let boredObj = generateMathProblem(mathComplexity);
            let boredBox = $a('<div class="anchor-math-box"></div>');
            let boredEq = $a('<div class="anchor-math-eq"></div>').text('Prove you mean it: ' + boredObj.question);
            let boredInput = $a('<input type="text" class="anchor-math-input" placeholder="Type answer..." autocomplete="off" spellcheck="false">');
            boredBox.append(boredEq).append(boredInput);
            optionBox.append(boredBox);
            proceedBtn.prop('disabled', true).text('Solve above to open anyway');
            boredInput.focus();
            boredInput.on('input', function() {
                let v = String($a(this).val() || '').trim().replace(/^0+(?=\d)/, '');
                if (v === boredObj.answer) {
                    buzz([15, 40, 15]);
                    $a(this).css('border-color', '#48bb78');
                    proceedBtn.prop('disabled', false).text('Open ' + siteName + ' anyway');
                } else if (v && !boredObj.answer.startsWith(v)) {
                    buzz([70, 40, 70]);
                    boredObj = generateMathProblem(mathComplexity);
                    boredEq.text('Prove you mean it: ' + boredObj.question);
                    $a(this).val('').css('border-color', '#e53e3e');
                    proceedBtn.prop('disabled', true);
                }
            });
        });

        let selectedId = "";
        optionList.on('click', '.anchor-option-item', function() {
            $a(".anchor-option-item").removeClass('selected');
            $a(this).addClass('selected');
            $a(this).find('input').prop('checked', true);
            
            selectedId = $a(this).data('id');
            // Reset any previously spawned bored-mode math challenge when switching options.
            boredMathDone = false;
            optionBox.find(".anchor-math-box").remove();
            proceedBtn.prop('disabled', false).text('Open ' + siteName);

            $a(".anchor-warning").remove();
            if (selectedId === 'bored' && showIntentionWarning) {
                optionBox.append('<div class="anchor-warning">⚠️ Warning: Mindless browsing can be a time sink. Consider closing this tab!</div>');
            }
        });
    } else if (type === 'futureSelf') {
        wrapper.append('<div class="anchor-title">A letter from future you</div>');
        let openers = [
            'One year from now, I will not remember a single thing from this feed. I will remember what I did with my evenings.',
            'I am you, twelve months from now. The feed you are about to open? I do not remember any of it. I barely remember the years.',
            'Future you here. I got my evenings back one closed tab at a time. This is one of those times.'
        ];
        let letterText = pickRandom(openers);
        let attemptsToday = settings.attemptsCount24h || 0;
        if (attemptsToday > 0) {
            letterText += ` You have opened ${siteName} ${attemptsToday} time${attemptsToday > 1 ? 's' : ''} today already — at that pace roughly ${attemptsToday * 365} visits a year traded away.`;
        } else {
            letterText += ' This is your first visit today. Keep the streak — future you is counting on it.';
        }
        if ((settings.savedStreakDays || 0) >= 2) {
            letterText += ` And that ${settings.savedStreakDays}-day streak of closing the tab instead? Protect it.`;
        }
        letterText += ' Close this tab and do one real thing with the next few minutes.';
        wrapper.append($a('<div class="anchor-subtitle" style="text-align:left; line-height:1.6;"></div>').text(letterText));

        let actionBox = $a('<div class="anchor-choices"></div>');
        let cancelBtn = $a('<button class="anchor-btn anchor-btn-primary">I will do something real instead</button>');
        let proceedBtn = $a('<button class="anchor-btn anchor-btn-secondary">Open anyway</button>');
        actionBox.append(cancelBtn).append(proceedBtn);
        wrapper.append(actionBox);

        cancelBtn.click(handleCancel);
        let secondsLeft = 5;
        proceedBtn.prop('disabled', true);
        proceedBtn.text('Open anyway (' + secondsLeft + 's)');
        let delayId = setInterval(function() {
            if (!proceedBtn[0] || !document.contains(proceedBtn[0])) { clearInterval(delayId); return; }
            secondsLeft--;
            if (secondsLeft <= 0) {
                clearInterval(delayId);
                proceedBtn.prop('disabled', false);
                proceedBtn.text('Open anyway');
            } else {
                proceedBtn.text('Open anyway (' + secondsLeft + 's)');
            }
        }, 1000);
        proceedBtn.click(handleProceed);
    } else {
        // Unknown/stale stored type must never trap the user on a blank overlay.
        runBreathCycle(true);
    }
}

function runReIntervention(settings) {
    if ($a("#anchor-overlay").length > 0) return;
    anchorLog('reintervention', 'start', window.location.href);
    // Pure overlay: leave the page, its scroll position and its video alone.
    // Only pause media while the check-in is visible; never re-init the sink.
    pauseSiteMedia();

    var inOverlay = function(e) {
        var t = e.target;
        return !!(t && t.closest && t.closest('#anchor-overlay'));
    };
    var blockScroll = function(e) {
        if (inOverlay(e)) return;
        e.preventDefault(); e.stopPropagation();
    };
    var blockKeys = function(e) {
        if (inOverlay(e)) return;
        if (["ArrowDown","Space","PageDown","PageUp","ArrowUp","Home","End"].indexOf(e.code) > -1) {
            e.preventDefault();
            e.stopPropagation();
        }
    };
    window.addEventListener('wheel', blockScroll, {passive:false, capture:true});
    window.addEventListener('touchmove', blockScroll, {passive:false, capture:true});
    window.addEventListener('keydown', blockKeys, {passive:false, capture:true});

    function unblockPage() {
        window.removeEventListener('wheel', blockScroll, {capture:true});
        window.removeEventListener('touchmove', blockScroll, {capture:true});
        window.removeEventListener('keydown', blockKeys, {capture:true});
    }

    let siteName = window.location.hostname;
    if (siteName.startsWith("www.")) {
        siteName = siteName.substring(4);
    } else if (siteName.startsWith("m.")) {
        siteName = siteName.substring(2);
    }

    let overlay = $a('<div id="anchor-overlay" style="background:#18181b;"></div>');
    let wrapper = $a('<div class="anchor-re-wrapper" style="text-align:center; display:flex; flex-direction:column; align-items:center; justify-content:center;"></div>');
    
    let uniqueId = "fav-" + Math.random().toString(36).substr(2, 9);
    wrapper.append(`
        <div id="${uniqueId}" class="anchor-favicon-placeholder" style="width:48px; height:48px; border-radius:10px; margin:0 auto 24px auto; box-shadow:0 4px 12px rgba(0,0,0,0.25); display:flex; align-items:center; justify-content:center; background:#27272a; border:1px solid #3f3f46; font-size:24px; font-weight:700; color:#cbd5e1;">
            🌐
        </div>
    `);
    
    extSendMessage({type: "fetchFavicon", domain: siteName}, function(response) {
        if (response && typeof response.dataUrl === 'string' && response.dataUrl.startsWith('data:image/')) {
            let img = $a('<img class="anchor-favicon" style="width:48px; height:48px; border-radius:10px; margin:0 auto 24px auto; box-shadow:0 4px 12px rgba(0,0,0,0.25); display:block;" />').attr('src', response.dataUrl);
            $a(`#${uniqueId}`).replaceWith(img);
        }
    });

    overlay.append(wrapper);
    $a("body").append(overlay);
    // No body.anchor-active here: it forces overflow:hidden/height:100vh and
    // can clamp or jump the scroll position of the underlying page.
    let reMediaGuardId = setInterval(function() {
        if (!overlay[0] || !document.contains(overlay[0])) {
            clearInterval(reMediaGuardId);
            return;
        }
        pauseSiteMedia();
    }, 1000);

    function handleCancel() {
        extSendMessage({type: "logAttempt", action: "saved"}, function() {
            if (settings.closeTabOnLeave === false) {
                if (document.referrer && /^https?:\/\//i.test(document.referrer)) {
                    unblockPage();
                    window.location.href = document.referrer;
                } else {
                    var hrefBeforeBack = window.location.href;
                    history.back();
                    setTimeout(function() {
                        if (window.location.href === hrefBeforeBack) {
                            window.location.href = "https://www.google.com";
                        }
                    }, 800);
                }
            } else {
                extSendMessage({type: "closeTab"});
            }
        });
    }

    // Add hourglass SVG with flip animation
    wrapper.append(`
        <svg class="anchor-hourglass" width="64" height="64" viewBox="0 0 24 24" fill="none" stroke="#6366f1" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round" style="margin-bottom: 24px; animation: anchor-flip 4s infinite ease-in-out;">
            <path d="M5 2h14"></path>
            <path d="M5 22h14"></path>
            <path d="M19 2v4c0 3.3-2.7 6-6 6s-6-2.7-6-6V2"></path>
            <path d="M5 22v-4c0-3.3 2.7-6 6-6s6 2.7 6 6v4"></path>
        </svg>
    `);

    // Title
    let capitalizedDomain = siteName.split('.')[0];
    capitalizedDomain = capitalizedDomain.charAt(0).toUpperCase() + capitalizedDomain.slice(1);
    wrapper.append($a('<h2 class="anchor-re-title" style="font-size:32px; font-weight:700; color:#ffffff; margin-bottom:12px; font-family:\'Outfit\', sans-serif;"></h2>').text(`Do you still need ${capitalizedDomain}?`));
    wrapper.append($a('<p class="anchor-re-subtitle" style="font-size:16px; color:#a1a1aa; margin-bottom:48px; max-width:400px; line-height:1.5; font-family:\'Outfit\', sans-serif;"></p>').text(`You’ll need to go through another intervention to unlock ${capitalizedDomain} again.`));
    if (visitStartedAt) {
        let sessionMins = Math.max(1, Math.round((Date.now() - visitStartedAt) / 60000));
        let sessionLines = [
            `You have been on ${siteName} for about ${sessionMins} minute${sessionMins > 1 ? 's' : ''} this stretch. That time does not come back.`,
            `${sessionMins} minute${sessionMins > 1 ? 's' : ''} on ${siteName} just became part of today. Was it on purpose?`,
            `This stretch has already cost about ${sessionMins} minute${sessionMins > 1 ? 's' : ''}. The next ones are a choice, not a slide.`
        ];
        wrapper.append($a('<p style="font-size:15px; color:#eab308; margin:-24px 0 32px 0; max-width:400px; line-height:1.5; font-family:\'Outfit\', sans-serif;"></p>')
            .text(pickRandom(sessionLines)));
    }


    let closeBtn = $a('<button class="anchor-btn" style="background:#6366f1; color:white; border:none; padding:14px 48px; border-radius:9999px; font-size:16px; font-weight:600; cursor:pointer; outline:none; transition:background 0.2s; margin-bottom:24px; width: 100%; max-width: 200px; font-family:\'Outfit\', sans-serif;">Close</button>');
    let interventionBtn = $a('<button style="background:transparent; border:none; color:#71717a; font-size:14px; font-weight:600; cursor:pointer; outline:none; font-family:\'Outfit\', sans-serif;">Intervention</button>');
    
    wrapper.append(closeBtn).append(interventionBtn);

    closeBtn.click(function() {
        clearInterval(reMediaGuardId);
        unblockPage();
        handleCancel();
    });
    interventionBtn.click(function() {
        clearInterval(reMediaGuardId);
        overlay.remove();

        let reSettings = { ...settings };
        reSettings.isReIntervention = true;
        if (settings.reInterventionType && settings.reInterventionType !== 'same') {
            reSettings.anchorType = settings.reInterventionType;
        }

        // Keep the page exactly as it was. Do NOT call init(): that would
        // scroll to top and re-create the sink. Resume media only after the
        // user finishes this second mindful pause.
        runAnchorIntervention(reSettings, function() {
            unblockPage();
            resumeSiteMedia();
            startReInterventionTimer(reSettings);
        });
    });
}

function startReInterventionTimer(settings) {
    visitStartedAt = Date.now();
    if (reInterventionTimerId) {
        clearTimeout(reInterventionTimerId);
        reInterventionTimerId = null;
    }
    if (settings.reInterventionEnabled && settings.reInterventionMode === 'time') {
        let mins = parseFloat(settings.reInterventionInterval);
        if (!Number.isFinite(mins) || mins <= 0) mins = 10;
        let intervalMs = mins * 60 * 1000;
        reInterventionTimerId = setTimeout(function() {
            reInterventionTimerId = null;
            if ($a("body").length > 0 && $a("#anchor-overlay").length === 0) {
                runReIntervention(settings);
            }
        }, intervalMs);
    }
}

function getAnchorNavigationType() {
    if (performance && performance.getEntriesByType) {
        let navEntries = performance.getEntriesByType('navigation');
        if (navEntries && navEntries.length > 0) {
            return navEntries[0].type;
        }
    }
    if (performance && performance.navigation && performance.navigation.type === 1) {
        return 'reload';
    }
    return 'navigate';
}

var sharedPoolHeartbeatId = null;

function applyFeedSurgery(settings) {
    if (!settings) return;
    var host = (window.location.hostname || '').toLowerCase();
    function hostIs(d) { return host === d || host.endsWith('.' + d); }
    var cssRules = [];
    var bannerText = '';

    if (settings.ytStudyMode && hostIs('youtube.com')) {
        cssRules.push(
            'ytd-browse[page-subtype="home"] #contents, ' +
            'ytd-browse[page-subtype="home"] ytd-rich-grid-renderer, ' +
            '#secondary #related, ytd-watch-next-secondary-results-renderer, ' +
            '#comments, ytd-comments, .ytp-ce-element, ' +
            'ytd-rich-shelf-renderer[is-shorts], ytd-reel-shelf-renderer { display: none !important; }'
        );
        bannerText = 'YouTube Study Mode active — home feed, recommendations, Shorts, and comments are hidden.';
    }

    if (settings.feedEradicatorEnabled) {
        if (hostIs('reddit.com')) {
            cssRules.push('shreddit-feed, [data-testid="frontpage-feed"], div.ListingLayout-outerContainer .rpBJOHq2PR60pnwJlUyP0 { display: none !important; }');
            bannerText = settings.feedGoalMessage || 'Stay anchored on what matters today.';
        } else if (hostIs('x.com') || hostIs('twitter.com')) {
            cssRules.push('[aria-label="Timeline: Your Home Timeline"], [data-testid="primaryColumn"] section[role="region"] { display: none !important; }');
            bannerText = settings.feedGoalMessage || 'Stay anchored on what matters today.';
        } else if (hostIs('linkedin.com')) {
            cssRules.push('.scaffold-finite-scroll__content, main.scaffold-layout__main [data-finite-scroll-hotkey-context="FEED"] { display: none !important; }');
            bannerText = settings.feedGoalMessage || 'Stay anchored on what matters today.';
        } else if (hostIs('facebook.com')) {
            cssRules.push('[role="feed"] { display: none !important; }');
            bannerText = settings.feedGoalMessage || 'Stay anchored on what matters today.';
        }
    }

    var existingStyle = document.getElementById('anchor-feed-surgery-style');
    if (cssRules.length === 0) {
        if (existingStyle) existingStyle.remove();
        var oldBanner = document.getElementById('anchor-feed-surgery-banner');
        if (oldBanner) oldBanner.remove();
        return;
    }

    if (!existingStyle) {
        existingStyle = document.createElement('style');
        existingStyle.id = 'anchor-feed-surgery-style';
        (document.head || document.documentElement).appendChild(existingStyle);
    }
    existingStyle.textContent = cssRules.join('\n');

    if (bannerText && document.body && !document.getElementById('anchor-feed-surgery-banner')) {
        var banner = document.createElement('div');
        banner.id = 'anchor-feed-surgery-banner';
        banner.setAttribute('style',
            'position:fixed;bottom:18px;right:18px;z-index:2147483640;max-width:340px;' +
            'background:rgba(15,23,42,0.95);color:#f8fafc;border:1px solid rgba(56,189,248,0.45);' +
            'border-radius:14px;padding:12px 16px;font:600 13px/1.45 system-ui,-apple-system,sans-serif;' +
            'box-shadow:0 12px 30px rgba(0,0,0,0.35);'
        );
        banner.textContent = 'Anchor Focus: ' + bannerText;
        document.body.appendChild(banner);
    }
}

function showLimitLockOverlay(settings, title, subtitle) {
    pauseSiteMedia();
    blockPage();
    $a("#anchor-overlay").remove();
    var overlay = $a('<div id="anchor-overlay" style="position:fixed;inset:0;z-index:2147483647;background:#09090b;color:#f4f4f5;display:flex;align-items:center;justify-content:center;padding:24px;font-family:system-ui,-apple-system,sans-serif;"></div>');
    var card = $a('<div style="max-width:440px;width:100%;background:#18181b;border:1px solid #27272a;border-radius:20px;padding:28px;text-align:center;"></div>');
    card.append($a('<h2 style="margin:0 0 10px 0;font-size:22px;color:#38bdf8;"></h2>').text(title));
    card.append($a('<p style="margin:0 0 22px 0;font-size:14px;line-height:1.5;color:#a1a1aa;"></p>').text(subtitle));
    var btnRow = $a('<div style="display:flex;flex-direction:column;gap:10px;"></div>');
    if (settings && settings.productiveRedirectUrl) {
        var redirectBtn = $a('<button style="padding:12px 16px;border-radius:999px;border:none;background:#38bdf8;color:#09090b;font-weight:700;cursor:pointer;">Go to Productive Destination</button>');
        redirectBtn.on('click', function() {
            window.location.href = settings.productiveRedirectUrl;
        });
        btnRow.append(redirectBtn);
    }
    var leaveBtn = $a('<button style="padding:12px 16px;border-radius:999px;border:1px solid #3f3f46;background:#27272a;color:#f4f4f5;font-weight:600;cursor:pointer;">Close Tab</button>');
    leaveBtn.on('click', function() {
        extSendMessage({ type: "closeTab" });
    });
    btnRow.append(leaveBtn);
    card.append(btnRow);
    overlay.append(card);
    $a("body").append(overlay);
    removeHideStyle();
}

function startSharedPoolTracker(settings) {
    if (sharedPoolHeartbeatId) {
        clearInterval(sharedPoolHeartbeatId);
        sharedPoolHeartbeatId = null;
    }
    if (!settings || !settings.sharedDailyPoolMinutes || settings.sharedDailyPoolMinutes <= 0) return;
    sharedPoolHeartbeatId = setInterval(function() {
        if (document.hidden) return;
        extSendMessage({ type: "recordPoolMinutes", minutes: 1 }, function(res) {
            if (res && res.exhausted) {
                clearInterval(sharedPoolHeartbeatId);
                sharedPoolHeartbeatId = null;
                showLimitLockOverlay(
                    settings,
                    'Shared Daily Distraction Pool Reached',
                    'You have used ' + res.usedMinutes + ' of ' + res.limitMinutes + ' shared distraction minutes today.'
                );
            }
        });
    }, 60 * 1000);
}

var anchorStatusHandled = false;
var anchorStatusStartedAt = Date.now();
function requestStatusWithRetry(retriesLeft, navType) {
    if (anchorStatusHandled) return;
    var currentUrl = window.location.href;

    // If the URL hasn't resolved to a real page yet (e.g. about:blank on a freshly
    // duplicated or new tab), wait a tick and retry rather than checking the wrong domain.
    if (!currentUrl || !currentUrl.startsWith('http')) {
        if (retriesLeft > 0 && Date.now() - anchorStatusStartedAt < 20000) {
            setTimeout(function() {
                requestStatusWithRetry(retriesLeft - 1, navType);
            }, 50);
        } else {
            removeHideStyle();
        }
        return;
    }

    // Give a cold/asleep MV3 worker enough time to wake and answer. The old
    // 4-second budget could expire before the first real reply arrived; the
    // retry then issued a second request while the first was still in flight.
    // anchorStatusHandled ensures only the first successful response runs the
    // intervention path.
    extSendMessage({
        type: "status",
        url: currentUrl,
        navigationType: navType
    }, function(response) {
        if (anchorStatusHandled) return;
        // Undefined means the background worker was unreachable/waking up — retry.
        if (response === undefined) {
            if (retriesLeft > 0 && Date.now() - anchorStatusStartedAt < 20000) {
                setTimeout(function() {
                    requestStatusWithRetry(retriesLeft - 1, navType);
                }, 100);
            } else {
                console.error("Anchor: Failed to contact background script after multiple retries. Showing page.");
                anchorLog('error', 'status.timeout', currentUrl);
                anchorStatusHandled = true;
                removeHideStyle();
            }
            return;
        }
        anchorStatusHandled = true;

        if (response && response.status == 1) {
            globalSettings = response;
            if (response.anchorHaptics !== undefined) hapticsEnabled = response.anchorHaptics !== false;
            if (response.customDepth) depthBottomMeters = response.customDepth;
            if (response.cpuSetting) cpuSetting = response.cpuSetting;
            if (response.reelLimit) reelLimit = response.reelLimit;
            if (response.scrollBuffer !== undefined) scrollBufferMeters = response.scrollBuffer;
            if (response.reelBuffer !== undefined) reelBuffer = response.reelBuffer;

            // Apply Feed Surgery / Study Mode even on non-target pages when enabled
            if (response.ytStudyMode || response.feedEradicatorEnabled) {
                runWhenBodyExists(function() { applyFeedSurgery(response); });
            }

            // If this page is not a blocked target website, do not run sink/interventions
            if (!response.isTarget) {
                removeHideStyle();
                return;
            }

            let anchorEnabled = response.anchorEnabled;
            let sinkingEnabled = response.sinkingEnabled !== false;

            runWhenBodyExists(function() {
                if (response.ytStudyMode || response.feedEradicatorEnabled) {
                    applyFeedSurgery(response);
                }
                if (!response.isExcluded && response.sharedPoolExhausted) {
                    showLimitLockOverlay(
                        response,
                        'Shared Daily Distraction Pool Reached',
                        'You have used ' + response.sharedPoolUsedMinutes + ' of ' + response.sharedDailyPoolMinutes + ' shared distraction minutes today.'
                    );
                    return;
                }
                if (!response.isExcluded && response.dailyOpenCapReached) {
                    showLimitLockOverlay(
                        response,
                        'Daily Open Limit Reached',
                        'You have reached your cap of ' + response.dailyOpenCap + ' opens across distracting sites today.'
                    );
                    return;
                }
                if (!response.isExcluded && anchorEnabled) {
                    runAnchorIntervention(response, function() {
                        if (sinkingEnabled) init();
                        startReInterventionTimer(response);
                        startSharedPoolTracker(response);
                    });
                } else if (!response.isExcluded) {
                    if (sinkingEnabled) init();
                    startReInterventionTimer(response);
                    startSharedPoolTracker(response);
                    removeHideStyle();
                } else {
                    startSharedPoolTracker(response);
                    removeHideStyle();
                }
            });
        } else {
            removeHideStyle();
        }
    }, 15000);
}

// Capture navigation type once up front before the document mutates,
// then start with up to 30 retries for a cold MV3 worker. Retries are also
// bounded by a 20-second elapsed-time budget in requestStatusWithRetry().
requestStatusWithRetry(30, getAnchorNavigationType());


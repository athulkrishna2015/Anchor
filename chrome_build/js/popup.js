$(document).ready(function() {
    try {
        $("#extension-version").text("v" + chrome.runtime.getManifest().version);
    } catch(e) {}

    // UI log helper (popup context): sends to background for storage.
    function anchorLogUI(level, msg, ctx) {
        try {
            chrome.runtime.sendMessage({type: "batchLogs", logs: [{t: Date.now(), l: level, m: String(msg || ''), c: String(ctx || '')}]});
        } catch(e) {}
    }
    anchorLogUI('ui', 'popup.open', document.referrer || '(none)');

    function normalizeDomain(host) {
        if (!host || typeof host !== 'string') return '';
        var d = host.trim().toLowerCase().replace(/^https?:\/\//, '').split('/')[0].split(':')[0].replace(/\.+$/, '');
        if (d.startsWith('www.')) d = d.substring(4);
        else if (d.startsWith('m.')) d = d.substring(2);
        return d;
    }

    function domainMatchesEntry(domain, entry) {
        var e = normalizeDomain(entry);
        return Boolean(e && (e === domain || domain.endsWith('.' + e)));
    }

    function listHasDomain(list, domain) {
        return (list || []).some(function(ex) {
            return domainMatchesEntry(domain, ex);
        });
    }

    function isStrictScheduleActive(res) {
        if (!res || !res.scheduleEnabled || !res.scheduleStrict) return false;
        var scheduleDays = [0, 1, 2, 3, 4, 5, 6];
        if (Array.isArray(res.scheduleDays)) {
            var validDays = res.scheduleDays.filter(function(d) {
                return Number.isInteger(d) && d >= 0 && d <= 6;
            });
            scheduleDays = (res.scheduleDays.length === 0) ? [] : (validDays.length ? validDays : [0, 1, 2, 3, 4, 5, 6]);
        }
        var now = new Date();
        var currentDay = now.getDay();
        var prevDay = (currentDay + 6) % 7;
        function toMins(v, fb) {
            var pt = String(v || '').split(':');
            var hh = parseInt(pt[0], 10), mm = parseInt(pt[1], 10);
            if (!Number.isFinite(hh) || !Number.isFinite(mm) || hh < 0 || hh > 23 || mm < 0 || mm > 59) return fb;
            return hh * 60 + mm;
        }
        var cur = now.getHours() * 60 + now.getMinutes();
        var st = toMins(res.scheduleStart, 9 * 60);
        var en = toMins(res.scheduleEnd, 17 * 60);
        return (st <= en)
            ? (scheduleDays.includes(currentDay) && cur >= st && cur <= en)
            : ((scheduleDays.includes(currentDay) && cur >= st) || (scheduleDays.includes(prevDay) && cur <= en));
    }

    let activeTabDomain = "";
    let activeTabId = null;

    // Load stats and attempts log
    chrome.storage.local.get([
        'anchor_stats_total', 'anchor_stats_saved', 'anchor_attempts_log',
        'operatingMode', 'exclusions', 'allowlist',
        'scheduleEnabled', 'scheduleStart', 'scheduleEnd', 'scheduleDays', 'scheduleStrict'
    ], function(result) {
        let statsSaved = result.anchor_stats_saved || 0;
        let attemptsLog = result.anchor_attempts_log || [];

        // 3 mins saved per prevented attempt (matches 7x prevented = 21 mins saved in screenshot)
        let timeSavedMin = statsSaved * 3;
        $("#stat--saved-total").text(`You have saved ${timeSavedMin} mins in total.`);

        // Detect active tab domain to filter attempts Specifically
        chrome.tabs.query({active: true, currentWindow: true}, function(tabs) {
            if (tabs[0] && tabs[0].url) {
                activeTabId = tabs[0].id;
                try {
                    let url = new URL(tabs[0].url);
                    if (url.protocol.startsWith("http")) {
                        activeTabDomain = normalizeDomain(url.hostname);
                    }
                } catch(e) {}
            }

            let filteredAttempts = [];
            let now = Date.now();
            let dayMs = 24 * 60 * 60 * 1000;

            // Filter attempts in the last 24 hours
            let last24hAttempts = attemptsLog.filter(l => (now - l.timestamp) <= dayMs);

            if (activeTabDomain) {
                // Filter specifically for active domain
                filteredAttempts = last24hAttempts.filter(l => {
                    return normalizeDomain(l.host || "") === activeTabDomain;
                });

                // Capitalize first letter of domain for visual elegance (e.g., Instagram)
                let capitalizedDomain = activeTabDomain.replace(/^www\./, '').replace(/^m\./, '').split('.')[0];
                capitalizedDomain = capitalizedDomain.charAt(0).toUpperCase() + capitalizedDomain.slice(1);
                
                $("#stat--label").text(`Attempts to open ${capitalizedDomain} within the last 24h.`);
            } else {
                // Total across all sites
                filteredAttempts = last24hAttempts;
                $("#stat--label").text(`Attempts to open blocked websites within the last 24h.`);
            }

            $("#stat--attempts").text(filteredAttempts.length);

            // Configure Quick Add/Remove Toggle Button
            if (activeTabDomain) {
                let strictLocked = isStrictScheduleActive(result);
                let mode = result.operatingMode || 'allowlist';
                let exclusions = result.exclusions || [];
                let allowlist = result.allowlist || [];

                let isAlreadyConfigured = false;
                if (mode === 'blocklist') {
                    isAlreadyConfigured = listHasDomain(exclusions, activeTabDomain);
                } else {
                    isAlreadyConfigured = listHasDomain(allowlist, activeTabDomain);
                }

                $("#quick-add-area").show();

                if (strictLocked) {
                    $("#btn-quick-toggle").text("Locked during strict focus schedule").prop("disabled", true).css("opacity", "0.5");
                } else if (mode === 'blocklist') {
                    if (isAlreadyConfigured) {
                        // Current site is excluded (unblocked) -> Option to block it again
                        $("#btn-quick-toggle").text(`Block ${activeTabDomain}`);
                        $("#btn-quick-toggle").off('click').click(function() {
                            let updatedEx = exclusions.filter(d => !domainMatchesEntry(activeTabDomain, d));
                            chrome.storage.local.set({ exclusions: updatedEx }, function() {
                                if (activeTabId) chrome.tabs.reload(activeTabId);
                                window.close();
                            });
                        });
                    } else {
                        // Current site is blocked by default -> Option to exclude it
                        $("#btn-quick-toggle").text(`Exclude ${activeTabDomain}`);
                        $("#btn-quick-toggle").off('click').click(function() {
                            $(this).prop('disabled', true);
                            if (!exclusions.includes(activeTabDomain)) exclusions.push(activeTabDomain);
                            chrome.storage.local.set({ exclusions: exclusions }, function() {
                                if (activeTabId) chrome.tabs.reload(activeTabId);
                                window.close();
                            });
                        });
                    }
                } else {
                    if (isAlreadyConfigured) {
                        // Current site is blocked (allowlist matched) -> Option to allow it
                        $("#btn-quick-toggle").text(`Allow ${activeTabDomain}`);
                        $("#btn-quick-toggle").off('click').click(function() {
                            let updatedAl = allowlist.filter(d => !domainMatchesEntry(activeTabDomain, d));
                            chrome.storage.local.set({ allowlist: updatedAl }, function() {
                                if (activeTabId) chrome.tabs.reload(activeTabId);
                                window.close();
                            });
                        });
                    } else {
                        // Current site is allowed by default -> Option to block it (add to allowlist)
                        $("#btn-quick-toggle").text(`Block ${activeTabDomain}`);
                        $("#btn-quick-toggle").off('click').click(function() {
                            $(this).prop('disabled', true);
                            if (!allowlist.includes(activeTabDomain)) allowlist.push(activeTabDomain);
                            chrome.storage.local.set({ allowlist: allowlist }, function() {
                                if (activeTabId) chrome.tabs.reload(activeTabId);
                                window.close();
                            });
                        });
                    }
                }
            }
        });
    });

    // One-time "What's new" notice after an automatic update.
    chrome.storage.local.get(['anchor_update_show_whatsnew', 'anchor_update_current_version', 'anchor_update_previous_version'], function(result) {
        if (result.anchor_update_show_whatsnew && result.anchor_update_current_version) {
            let ver = result.anchor_update_current_version;
            let prev = result.anchor_update_previous_version || '';
            $("#anchor-update-version").text("v" + ver + (prev ? " (was v" + prev + ")" : ""));
            $("#anchor-update-link").attr("href", "https://github.com/athulkrishna2015/Anchor/releases/tag/v" + ver);
            $("#anchor-update-notice").show();

            $("#anchor-update-dismiss").click(function() {
                chrome.storage.local.set({
                    anchor_update_show_whatsnew: false,
                    anchor_seen_version: ver
                });
                $("#anchor-update-notice").hide();
            });

            // Clicking the release notes also counts as "seen".
            $("#anchor-update-link").one('click', function() {
                chrome.storage.local.set({
                    anchor_update_show_whatsnew: false,
                    anchor_seen_version: ver
                });
            });
        }
    });

    // Open Dashboard Button
    $("#btn-dashboard").click(function() {
        if (chrome.runtime.openOptionsPage) {
            chrome.runtime.openOptionsPage();
        } else {
            chrome.tabs.create({url: chrome.runtime.getURL("dashboard.html")});
        }
    });
});

var bypassedTabs = {}; // tabId -> expiry timestamp; mirrored to storage so bypasses survive service-worker restarts
var BYPASSED_TABS_KEY = 'anchor_bypassed_tabs';
var ONCE_MODE_BYPASS_MS = 12 * 60 * 60 * 1000;
var LOG_MAX = 300;
var LOG_KEY = 'anchor_logs';
var logQueue = Promise.resolve();
var anchorLogQueue = Promise.resolve();
var bypassQueue = Promise.resolve();

function appendAnchorLogs(entries, clear) {
    anchorLogQueue = anchorLogQueue.then(function() {
        return new Promise(function(resolve) {
            if (clear) {
                chrome.storage.local.set({ [LOG_KEY]: [] }, function() { resolve(); });
                return;
            }
            chrome.storage.local.get([LOG_KEY], function(r) {
                var logs = r && r[LOG_KEY] && Array.isArray(r[LOG_KEY]) ? r[LOG_KEY] : [];
                if (entries && entries.length) logs.push.apply(logs, entries);
                if (logs.length > LOG_MAX) logs = logs.slice(logs.length - LOG_MAX);
                var set = {}; set[LOG_KEY] = logs;
                chrome.storage.local.set(set, function() { resolve(); });
            });
        });
    }).catch(function() {});
    return anchorLogQueue;
}

// Append a bounded log entry (capped at LOG_MAX) so bugs can be traced
// across page/background/popup lifetimes. Never throws.
function anchorLog(level, msg, ctx) {
    try {
        var entry = {t: Date.now(), l: level, m: String(msg || ''), c: String(ctx || '')};
        appendAnchorLogs([entry], false);
    } catch (e) {}
}

const SHARED_POOL_KEY = "anchor_shared_pool_usage";

function getLocalDateKey(dateObj) {
    let d = dateObj || new Date();
    let y = d.getFullYear();
    let m = String(d.getMonth() + 1).padStart(2, '0');
    let day = String(d.getDate()).padStart(2, '0');
    return y + '-' + m + '-' + day;
}

function computeEffectiveAnchorDuration(baseDuration, opensToday, escalatingEnabled, stepSec, maxSec) {
    let base = clampNum(baseDuration, 5, 1, 300);
    if (!escalatingEnabled) return base;
    let step = clampNum(stepSec, 5, 1, 60);
    let maxVal = Math.max(base, clampNum(maxSec, 60, 5, 300));
    let opens = Math.max(0, parseInt(opensToday, 10) || 0);
    return Math.min(maxVal, base + (opens * step));
}

function sanitizeRedirectUrl(raw) {
    if (!raw || typeof raw !== 'string') return '';
    let trimmed = raw.trim();
    if (!trimmed) return '';
    try {
        let u = new URL(trimmed);
        if (u.protocol === 'https:' || u.protocol === 'http:') return u.href;
    } catch (e) {}
    return '';
}

function normalizeDomain(host) {
    if (!host || typeof host !== 'string') return '';
    var d = host.trim().toLowerCase().replace(/^https?:\/\//, '').split('/')[0].split(':')[0].replace(/\.+$/, '');
    if (d.startsWith('www.')) d = d.substring(4);
    else if (d.startsWith('m.')) d = d.substring(2);
    return d;
}

function domainMatches(hostname, entry, scope) {
    var h = normalizeDomain(hostname);
    var e = normalizeDomain(entry);
    if (!h || !e) return false;
    if (scope === 'exact') return h === e;
    return h === e || h.endsWith('.' + e);
}

function clampNum(value, fallback, min, max) {
    var n = Number(value);
    if (!Number.isFinite(n)) return fallback;
    return Math.min(max, Math.max(min, n));
}

function parseBypassEntry(raw) {
    if (typeof raw === 'number' && Number.isFinite(raw)) {
        return { expiry: raw, domain: '' };
    }
    if (raw && typeof raw === 'object' && Number.isFinite(raw.expiry)) {
        return { expiry: raw.expiry, domain: normalizeDomain(raw.domain || '') };
    }
    return null;
}

function isTabBypassedForDomain(tabId, domain, now) {
    var entry = parseBypassEntry(bypassedTabs[tabId]);
    if (!entry || !(entry.expiry > now)) return false;
    // Domain-bound bypasses only apply to the domain that earned them.
    if (entry.domain && domain && entry.domain !== domain) return false;
    return true;
}

function mergeBypassedTabs(saved) {
    if (!saved || typeof saved !== 'object') return;
    var now = Date.now();
    Object.keys(saved).forEach(function(k) {
        var entry = parseBypassEntry(saved[k]);
        if (entry && entry.expiry > now) bypassedTabs[k] = entry;
    });
}

function persistBypassedTabs(removedTabId) {
    bypassQueue = bypassQueue.then(function() {
        return new Promise(function(resolve) {
            chrome.storage.local.get([BYPASSED_TABS_KEY], function(result) {
                var merged = (result && result[BYPASSED_TABS_KEY]) || {};
                var now = Date.now();
                if (removedTabId !== undefined) {
                    delete merged[removedTabId];
                    delete merged[String(removedTabId)];
                }
                Object.keys(merged).forEach(function(k) {
                    var e = parseBypassEntry(merged[k]);
                    if (!e || !(e.expiry > now)) delete merged[k];
                    else merged[k] = e;
                });
                Object.keys(bypassedTabs).forEach(function(k) {
                    var e = parseBypassEntry(bypassedTabs[k]);
                    if (e && e.expiry > now) merged[k] = e;
                    else delete bypassedTabs[k];
                });
                chrome.storage.local.set({ [BYPASSED_TABS_KEY]: merged }, function() { resolve(); });
            });
        });
    }).catch(function() {});
    return bypassQueue;
}

function rememberBypass(tabId, expiry, domain) {
    bypassedTabs[tabId] = { expiry: expiry, domain: normalizeDomain(domain || '') };
    persistBypassedTabs();
    return expiry;
}

chrome.tabs.onRemoved.addListener(function(tabId) {
    delete bypassedTabs[tabId];
    persistBypassedTabs(tabId);
});

chrome.runtime.onMessage.addListener(
  function(request, sender, sendResponse) {
    if (request.type === "fetchFavicon") {
        let domain = normalizeDomain(request.domain);
        if (!domain || !/^[a-z0-9.-]+$/.test(domain)) {
            sendResponse({error: 'invalid domain'});
            return;
        }
        let url = `https://www.google.com/s2/favicons?sz=128&domain=${encodeURIComponent(domain)}`;
        fetch(url)
            .then(response => {
                if (!response.ok) throw new Error('favicon HTTP ' + response.status);
                return response.blob();
            })
            .then(blob => blob.arrayBuffer().then(buf => {
                let bytes = new Uint8Array(buf);
                let binary = '';
                let chunkSize = 0x8000;
                for (let i = 0; i < bytes.length; i += chunkSize) {
                    binary += String.fromCharCode.apply(null, bytes.subarray(i, i + chunkSize));
                }
                let mime = (blob.type && blob.type.startsWith('image/')) ? blob.type : 'image/png';
                sendResponse({dataUrl: `data:${mime};base64,${btoa(binary)}`});
            }))
            .catch(err => {
                sendResponse({error: err.toString()});
            });
        return true; // Keep channel open for async response
    }

    if (request.type === "closeTab" && sender.tab) {
      chrome.tabs.remove(sender.tab.id);
      sendResponse({ success: true });
      return;
    }
    
    if (request.type === "bypassSuccess" && sender.tab) {
        let tabId = sender.tab.id;
        let domain = '';
        try {
            domain = normalizeDomain(new URL(sender.tab.url).hostname);
        } catch(e) {}
        anchorLog('info', 'bypassSuccess', domain || '(unknown)');

        chrome.storage.local.get(['anchorBypassMode', 'anchorBypassTime'], function(result) {
            let mode = result.anchorBypassMode || 'cooldown';
            let time = clampNum(result.anchorBypassTime, 5, 1, 1440);
            let expiry;
            if (mode === 'cooldown') {
                expiry = Date.now() + time * 60 * 1000;
                if (domain) {
                    chrome.storage.local.set({ ["cooldown_" + domain]: expiry });
                }
            } else {
                // 'once' mode: remember this tab only, no domain cooldown.
                expiry = Date.now() + ONCE_MODE_BYPASS_MS;
            }
            rememberBypass(tabId, expiry, domain);
            sendResponse({ success: true });
        });
        return true;
    }
    
    if (request.type === "bypassSuccessCustom" && sender.tab) {
        let tabId = sender.tab.id;
        let durationMinutes = clampNum(request.durationMinutes, 5, 1, 1440);
        let domain = '';

        try {
            domain = normalizeDomain(new URL(sender.tab.url).hostname);
        } catch(e) {}

        let expiry = Date.now() + durationMinutes * 60 * 1000;
        rememberBypass(tabId, expiry, domain);
        if (domain) {
            chrome.storage.local.set({ ["cooldown_" + domain]: expiry });
        }

        sendResponse({ success: true });
        return;
    }
    
    if (request.type === "logAttempt") {
        let action = request.action;
        if (action !== 'saved' && action !== 'opened') {
            sendResponse({ success: false });
            return;
        }
        let domain = '';
        if (sender.tab && sender.tab.url) {
            try {
                domain = normalizeDomain(new URL(sender.tab.url).hostname);
            } catch(e) {}
        }
        if (!domain) {
            sendResponse({ success: false });
            return;
        }
        anchorLog(action === 'saved' ? 'saved' : 'opened', 'attempt', domain);
        // Serialize read-modify-write so concurrent tabs cannot lose increments,
        // and prune the log so it can never grow past the storage quota.
        logQueue = logQueue.then(function() {
            return new Promise(function(resolve) {
                chrome.storage.local.get(['anchor_attempts_log', 'anchor_stats_total', 'anchor_stats_saved', 'anchor_stats_opened'], function(result) {
                    let cutoff = Date.now() - 365 * 24 * 60 * 60 * 1000;
                    let log = (result.anchor_attempts_log || []).filter(function(e) {
                        return e && Number.isFinite(e.timestamp) && e.timestamp >= cutoff;
                    });
                    while (log.length > 10000) log.shift();
                    let total = result.anchor_stats_total || 0;
                    let saved = result.anchor_stats_saved || 0;
                    let opened = result.anchor_stats_opened || 0;

                    log.push({
                        timestamp: Date.now(),
                        host: domain,
                        action: action
                    });

                    let update = {
                        anchor_attempts_log: log,
                        anchor_stats_total: total + 1
                    };
                    if (action === 'saved') {
                        update.anchor_stats_saved = saved + 1;
                    } else {
                        update.anchor_stats_opened = opened + 1;
                    }

                    chrome.storage.local.set(update, function() { resolve(); });
                });
            });
        }).then(function() {
            sendResponse({ success: true });
        }).catch(function() {
            sendResponse({ success: false });
        });
        return true;
    }

    if (request.type === "status") {
      let domain = "";
      let checkUrl = request.url || (sender.tab && sender.tab.url);
      if (checkUrl) {
          try {
              domain = normalizeDomain(new URL(checkUrl).hostname);
          } catch(e) {}
      }
      
      let cooldownKey = "cooldown_" + domain;
      let domainSettingsKey = "domainSettings_" + domain;

      let fastKeys = [
          'status', 'operatingMode', 'exclusions', 'allowlist',
          'scheduleEnabled', 'scheduleStart', 'scheduleEnd', 'scheduleDays',
          'customDepth', 'cpuSetting', 'reelLimit', 'scrollBuffer', 'reelBuffer',
          'anchorEnabled', 'anchorType', 'anchorDuration', 'anchorPhrase',
          'anchorTextLength', 'anchorTextComplexity', 'closeTabOnLeave',
          'anchorMathComplexity', 'anchorAlternativesList', 'anchorIntentionWarning',
          'anchorBypassMode', 'anchorBypassTime',
          'reInterventionEnabled', 'reInterventionInterval', 'reInterventionMode',
          'reInterventionScrollMult', 'reInterventionType',
          'anchorHaptics', 'showDepthIndicator',
          'escalatingDelayEnabled', 'escalatingStepSeconds', 'escalatingMaxSeconds',
          'sharedDailyPoolMinutes', 'dailyOpenCap',
          'ytStudyMode', 'feedEradicatorEnabled', 'feedGoalMessage', 'productiveRedirectUrl',
          SHARED_POOL_KEY,
          BYPASSED_TABS_KEY, cooldownKey, domainSettingsKey
      ];

      chrome.storage.local.get(fastKeys, function(result) {
        mergeBypassedTabs(result[BYPASSED_TABS_KEY]);
        let currentStatus = result.status;
        if (currentStatus === undefined) currentStatus = 1; // default to 1

        let mode = result.operatingMode || 'allowlist';
        let activeList = mode === 'blocklist' ? (result.exclusions || []) : (result.allowlist || []);
        let listSettingKeys = activeList
            .map(function(ex) { return "domainSettings_" + normalizeDomain(ex); })
            .filter(function(k) { return k !== domainSettingsKey; });

        let continueStatus = function(extraSettings) {
          let allDomainSettings = extraSettings || {};
          if (result[domainSettingsKey]) {
              allDomainSettings[domainSettingsKey] = result[domainSettingsKey];
          }

          let isExcluded = false;
          let isTarget = false;
          let matchedRuleDomain = "";
          if (checkUrl) {
              try {
                  let url = new URL(checkUrl);
                  let findMatch = function(list) {
                      for (let i = 0; i < (list || []).length; i++) {
                          let ex = list[i];
                          let normEx = normalizeDomain(ex);
                          let siteSettings = allDomainSettings["domainSettings_" + normEx];
                          if (domainMatches(url.hostname, ex, siteSettings && siteSettings.scope)) {
                              return normEx;
                          }
                      }
                      return "";
                  };
                  if (mode === 'blocklist') {
                      if (result.exclusions) {
                          let matched = findMatch(result.exclusions);
                          isTarget = !matched;
                          if (matched) isExcluded = true;
                      } else {
                          isTarget = true;
                      }
                  } else if (mode === 'allowlist') {
                      if (result.allowlist) {
                          matchedRuleDomain = findMatch(result.allowlist);
                          isTarget = Boolean(matchedRuleDomain);
                          if (!isTarget) isExcluded = true;
                      } else {
                          isExcluded = true; // No allowlist configured: blocked nowhere
                      }
                  }
              } catch(e) {}
          }

          // Fast exit for non-target sites without loading anchor_attempts_log
          if (!isTarget || currentStatus !== 1) {
              sendResponse({
                  status: currentStatus,
                  isExcluded: true,
                  isTarget: isTarget,
                  attemptsCount24h: 0,
                  savedStreakDays: 0,
                  ytStudyMode: currentStatus === 1 && Boolean(result.ytStudyMode),
                  feedEradicatorEnabled: currentStatus === 1 && Boolean(result.feedEradicatorEnabled),
                  feedGoalMessage: result.feedGoalMessage || 'Stay anchored on what matters today.'
              });
              return;
          }

          let reInterventionEnabled = result.reInterventionEnabled === undefined ? true : result.reInterventionEnabled;
          let reInterventionInterval = clampNum(result.reInterventionInterval, 10, 1, 1440);
          let reInterventionType = result.reInterventionType || 'same';
          let sinkingEnabled = true;
          let activeCooldownRemainingMinutes = null;
          let anchorEnabledVal = result.anchorEnabled === undefined ? true : result.anchorEnabled;
          let anchorDurationVal = clampNum(result.anchorDuration, 5, 1, 3600);

          // Merge domain-specific overrides (exact domain takes precedence, then matched parent rule)
          let domainOverrides = allDomainSettings[domainSettingsKey] ||
              (matchedRuleDomain ? allDomainSettings["domainSettings_" + matchedRuleDomain] : null);
          if (domainOverrides) {
              if (domainOverrides.anchorEnabled !== undefined) {
                  anchorEnabledVal = domainOverrides.anchorEnabled;
              }
              if (domainOverrides.anchorDuration !== undefined) {
                  anchorDurationVal = clampNum(domainOverrides.anchorDuration, anchorDurationVal, 1, 3600);
              }
              if (domainOverrides.reInterventionEnabled !== undefined) {
                  reInterventionEnabled = domainOverrides.reInterventionEnabled;
              }
              if (domainOverrides.reInterventionInterval !== undefined) {
                  reInterventionInterval = domainOverrides.reInterventionInterval;
              }
              if (domainOverrides.reInterventionType !== undefined) {
                  reInterventionType = domainOverrides.reInterventionType;
              }
              if (domainOverrides.sinkingEnabled !== undefined) {
                  sinkingEnabled = domainOverrides.sinkingEnabled;
              }
          }

          // Check if there is an active bypass cooldown/session for this tab or domain
          let anchorBypassMode = result.anchorBypassMode || 'cooldown';
          let nowMs = Date.now();
          if (anchorBypassMode === 'cooldown') {
               let cooldownVal = result[cooldownKey];
               if (cooldownVal && nowMs < cooldownVal) {
                    activeCooldownRemainingMinutes = Math.max(1, Math.ceil((cooldownVal - nowMs) / (60 * 1000)));
                    if (request.navigationType !== 'reload' && sender.tab && isTabBypassedForDomain(sender.tab.id, domain, nowMs)) {
                        isExcluded = true;
                    }
               }
          } else if (anchorBypassMode === 'once') {
               if (sender.tab && isTabBypassedForDomain(sender.tab.id, domain, nowMs)) {
                    isExcluded = true;
               }
          }

          // Focus Schedule check
          let scheduleEnabled = result.scheduleEnabled === undefined ? false : result.scheduleEnabled;
          let scheduleStart = result.scheduleStart || '09:00';
          let scheduleEnd = result.scheduleEnd || '17:00';
          let scheduleDays = [0, 1, 2, 3, 4, 5, 6];
          if (Array.isArray(result.scheduleDays)) {
              let validDays = result.scheduleDays.filter(function(d) {
                  return Number.isInteger(d) && d >= 0 && d <= 6;
              });
              scheduleDays = (result.scheduleDays.length === 0) ? [] : (validDays.length ? validDays : [0, 1, 2, 3, 4, 5, 6]);
          }
          function parseTimeToMinutes(value, fallback) {
              let parts = String(value || '').split(':');
              let h = parseInt(parts[0], 10);
              let m = parseInt(parts[1], 10);
              if (!Number.isFinite(h) || !Number.isFinite(m) || h < 0 || h > 23 || m < 0 || m > 59) return fallback;
              return h * 60 + m;
          }

          if (!isExcluded && currentStatus === 1 && scheduleEnabled) {
              let now = new Date();
              let currentDay = now.getDay();
              let prevDay = (currentDay + 6) % 7;
              let currentTimeVal = now.getHours() * 60 + now.getMinutes();
              let startTimeVal = parseTimeToMinutes(scheduleStart, 9 * 60);
              let endTimeVal = parseTimeToMinutes(scheduleEnd, 17 * 60);
              let inSchedule = (startTimeVal <= endTimeVal)
                  ? (scheduleDays.includes(currentDay) && currentTimeVal >= startTimeVal && currentTimeVal <= endTimeVal)
                  : ((scheduleDays.includes(currentDay) && currentTimeVal >= startTimeVal) ||
                     (scheduleDays.includes(prevDay) && currentTimeVal <= endTimeVal));
              if (!inSchedule) {
                  isExcluded = true;
              }
          }

          chrome.storage.local.get(['anchor_attempts_log'], function(logRes) {
              let attemptsLog = (logRes && logRes.anchor_attempts_log) || [];
              let savedStreakDays = 0;
              {
                  let savedDays = new Set();
                  attemptsLog.forEach(function(l) {
                      if (l && l.action === 'saved' && Number.isFinite(l.timestamp)) {
                          let d = new Date(l.timestamp);
                          savedDays.add(d.getFullYear() + '-' + d.getMonth() + '-' + d.getDate());
                      }
                  });
                  let cursor = new Date();
                  let keyOf = function(d) { return d.getFullYear() + '-' + d.getMonth() + '-' + d.getDate(); };
                  if (!savedDays.has(keyOf(cursor))) cursor.setDate(cursor.getDate() - 1);
                  while (savedDays.has(keyOf(cursor))) {
                      savedStreakDays++;
                      cursor.setDate(cursor.getDate() - 1);
                  }
              }
              let now = Date.now();
              let dayMs = 24 * 60 * 60 * 1000;
              let siteAttempts = attemptsLog.filter(l => {
                  let logHost = normalizeDomain(l.host || "");
                  return logHost === domain && (now - l.timestamp) <= dayMs;
              });

              let todayKey = getLocalDateKey(new Date());
              let opensToday = 0;
              let domainOpensToday = 0;
              attemptsLog.forEach(function(l) {
                  if (l && l.action === 'opened' && Number.isFinite(l.timestamp)) {
                      if (getLocalDateKey(new Date(l.timestamp)) === todayKey) {
                          opensToday++;
                          if (normalizeDomain(l.host || "") === domain) domainOpensToday++;
                      }
                  }
              });
              let escalatingDelayEnabled = Boolean(result.escalatingDelayEnabled);
              let escalatingStepSeconds = clampNum(result.escalatingStepSeconds, 5, 1, 60);
              let escalatingMaxSeconds = clampNum(result.escalatingMaxSeconds, 60, 5, 300);
              let effectiveAnchorDuration = computeEffectiveAnchorDuration(
                  anchorDurationVal, domainOpensToday, escalatingDelayEnabled, escalatingStepSeconds, escalatingMaxSeconds
              );
              let sharedDailyPoolMinutes = clampNum(result.sharedDailyPoolMinutes, 0, 0, 720);
              let poolData = result[SHARED_POOL_KEY];
              let sharedPoolUsedMinutes = (poolData && poolData.date === todayKey && Number.isFinite(poolData.minutes))
                  ? poolData.minutes : 0;
              let sharedPoolExhausted = sharedDailyPoolMinutes > 0 && sharedPoolUsedMinutes >= sharedDailyPoolMinutes;
              let dailyOpenCap = clampNum(result.dailyOpenCap, 0, 0, 200);
              let dailyOpenCapReached = dailyOpenCap > 0 && opensToday >= dailyOpenCap;

              sendResponse({
                  status: currentStatus,
                  isExcluded: isExcluded,
                  isTarget: isTarget,
                  attemptsCount24h: siteAttempts.length,
                  savedStreakDays: savedStreakDays,
                  opensToday: opensToday,
                  domainOpensToday: domainOpensToday,
                  escalatingDelayEnabled: escalatingDelayEnabled,
                  effectiveAnchorDuration: effectiveAnchorDuration,
                  sharedDailyPoolMinutes: sharedDailyPoolMinutes,
                  sharedPoolUsedMinutes: sharedPoolUsedMinutes,
                  sharedPoolExhausted: sharedPoolExhausted,
                  dailyOpenCap: dailyOpenCap,
                  dailyOpenCapReached: dailyOpenCapReached,
                  ytStudyMode: Boolean(result.ytStudyMode),
                  feedEradicatorEnabled: Boolean(result.feedEradicatorEnabled),
                  feedGoalMessage: result.feedGoalMessage || 'Stay anchored on what matters today.',
                  productiveRedirectUrl: sanitizeRedirectUrl(result.productiveRedirectUrl),
                  customDepth: clampNum(result.customDepth, 10, 1, 1000),
                  cpuSetting: result.cpuSetting || 'high',
                  reelLimit: clampNum(result.reelLimit, 10, 1, 10000),
                  scrollBuffer: clampNum(result.scrollBuffer, 2, 0, 1000),
                  reelBuffer: clampNum(result.reelBuffer, 2, 0, 1000),
                  anchorEnabled: anchorEnabledVal,
                  anchorType: result.anchorType || 'basicBreath',
                  anchorDuration: anchorDurationVal,
                  anchorPhrase: result.anchorPhrase || 'Take a deep breath...',
                  anchorTextLength: result.anchorTextLength || 'short',
                  anchorTextComplexity: result.anchorTextComplexity || 'lowercase',
                  closeTabOnLeave: result.closeTabOnLeave === undefined ? true : result.closeTabOnLeave,
                  anchorMathComplexity: result.anchorMathComplexity || 'medium',
                  anchorAlternativesList: result.anchorAlternativesList || '',
                  anchorIntentionWarning: result.anchorIntentionWarning === undefined ? true : result.anchorIntentionWarning,
                  anchorBypassMode: anchorBypassMode,
                  anchorBypassTime: clampNum(result.anchorBypassTime, 5, 1, 1440),
                  activeCooldownRemainingMinutes: activeCooldownRemainingMinutes,
                  reInterventionEnabled: reInterventionEnabled,
                  reInterventionInterval: clampNum(reInterventionInterval, 10, 1, 1440),
                  reInterventionMode: result.reInterventionMode || 'time',
                  reInterventionScrollMult: clampNum(result.reInterventionScrollMult, 1.0, 0.1, 100),
                  reInterventionType: reInterventionType,
                  anchorHaptics: result.anchorHaptics === undefined ? true : result.anchorHaptics,
                  sinkingEnabled: sinkingEnabled,
                  showDepthIndicator: result.showDepthIndicator === undefined ? true : result.showDepthIndicator
              });
          });
        };

        if (listSettingKeys.length > 0) {
            chrome.storage.local.get(listSettingKeys, continueStatus);
        } else {
            continueStatus({});
        }
      });
      return true;
    }

    if (request.type === "getLogs") {
        chrome.storage.local.get([LOG_KEY], function(r) {
            var logs = r && r[LOG_KEY] && Array.isArray(r[LOG_KEY]) ? r[LOG_KEY] : [];
            sendResponse({ logs: logs });
        });
        return true;
    }

    if (request.type === "batchLogs") {
        var logs = Array.isArray(request.logs) ? request.logs : [];
        appendAnchorLogs(logs, Boolean(request.clear)).then(function() {
            sendResponse({ success: true });
        });
        return true;
    }

    if (request.type === "recordPoolMinutes") {
        let addMins = clampNum(request.minutes, 1, 1, 60);
        let todayKey = getLocalDateKey(new Date());
        chrome.storage.local.get([SHARED_POOL_KEY, 'sharedDailyPoolMinutes'], function(r) {
            let cur = r && r[SHARED_POOL_KEY];
            let used = (cur && cur.date === todayKey && Number.isFinite(cur.minutes)) ? cur.minutes : 0;
            let nextUsed = used + addMins;
            let limit = clampNum(r && r.sharedDailyPoolMinutes, 0, 0, 720);
            let update = {};
            update[SHARED_POOL_KEY] = { date: todayKey, minutes: nextUsed };
            chrome.storage.local.set(update, function() {
                sendResponse({
                    usedMinutes: nextUsed,
                    limitMinutes: limit,
                    exhausted: limit > 0 && nextUsed >= limit
                });
            });
        });
        return true;
    }
});

chrome.runtime.onInstalled.addListener(function(details) {
    // Database migration from old onesec_* keys to new anchor_* keys
    chrome.storage.local.get(null, function(result) {
        let migration = {};
        let keysToMigrate = {
            'onesec_attempts_log': 'anchor_attempts_log',
            'onesec_stats_total': 'anchor_stats_total',
            'onesec_stats_saved': 'anchor_stats_saved',
            'onesec_stats_opened': 'anchor_stats_opened',
            'oneSecEnabled': 'anchorEnabled',
            'oneSecType': 'anchorType',
            'oneSecDuration': 'anchorDuration',
            'oneSecPhrase': 'anchorPhrase',
            'oneSecTextLength': 'anchorTextLength',
            'oneSecTextComplexity': 'anchorTextComplexity',
            'onesecMathComplexity': 'anchorMathComplexity',
            'onesecAlternativesList': 'anchorAlternativesList',
            'onesecIntentionWarning': 'anchorIntentionWarning',
            'onesecBypassMode': 'anchorBypassMode',
            'onesecBypassTime': 'anchorBypassTime'
        };
        for (let oldKey in keysToMigrate) {
            let newKey = keysToMigrate[oldKey];
            if (result[oldKey] !== undefined && result[newKey] === undefined) {
                migration[newKey] = result[oldKey];
            }
        }
        
        // Migrate domain-specific settings overrides
        for (let key in result) {
            if (key.startsWith("domainSettings_")) {
                let overrides = result[key];
                if (overrides) {
                    let updated = false;
                    let newOverrides = { ...overrides };
                    if (overrides.oneSecEnabled !== undefined) {
                        newOverrides.anchorEnabled = overrides.oneSecEnabled;
                        delete newOverrides.oneSecEnabled;
                        updated = true;
                    }
                    if (overrides.oneSecDuration !== undefined) {
                        newOverrides.anchorDuration = overrides.oneSecDuration;
                        delete newOverrides.oneSecDuration;
                        updated = true;
                    }
                    if (updated) {
                        migration[key] = newOverrides;
                    }
                }
            }
        }

        if (Object.keys(migration).length > 0) {
            chrome.storage.local.set(migration);
        }
    });

    // After an automatic Chrome/Firefox update, surface a one-time "What's
    // new" notice the next time the user opens Anchor, so they learn about
    // the new release without a forced tab opening on every update.
    if (details.reason === "update") {
        let previous = details.previousVersion || '';
        let current = chrome.runtime.getManifest().version;
        chrome.storage.local.get(['anchor_seen_version'], function(result) {
            let seen = result.anchor_seen_version || '';
            if (previous && previous !== current && seen !== current) {
                chrome.storage.local.set({
                    anchor_update_previous_version: previous,
                    anchor_update_current_version: current,
                    anchor_update_show_whatsnew: true
                });
            }
        });
    }

    if (details.reason === "install") {
        chrome.tabs.create({url: chrome.runtime.getURL("onboarding.html")});
    }
});

package com.athulkrishna.anchor.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.athulkrishna.anchor.AnchorApplication
import com.athulkrishna.anchor.data.SystemPackageResolver
import com.athulkrishna.anchor.data.UsageStatsHelper
import com.athulkrishna.anchor.domain.AnchorEngine
import com.athulkrishna.anchor.ui.intervention.InterventionActivity

/**
 * Core AccessibilityService providing real-time detection and enforcement:
 * 1. Foreground app launch interception -> Mindful Intervention / Hard Block / Daily Limit
 * 2. In-app Reels / YouTube Shorts / Snapchat Spotlight / Facebook Reels blocking
 * 3. Mobile browser URL bar inspection -> Website Blocker, Adult Blocker, Browser Study Mode
 * 4. YouTube Study Mode filtering
 * 5. Regain-parity Block Protection: Uninstall / Settings bypass prevention during Strict Lock
 */
class AnchorAccessibilityService : AccessibilityService() {

    private var lastForegroundPackage: String = ""
    private var lastInterventionLaunchMs: Long = 0L
    private var lastReelsBackMs: Long = 0L
    private var reelsSwipeCount: Int = 0
    private var lastUrlChecked: String = ""
    private var lastEventLogMs: Long = 0L
    private var lastEventLogKey: String = ""
    private var systemExemptPackages: Set<String> = emptySet()
    private var settingsPackageName: String = "com.android.settings"
    private var lastExemptRefreshMs: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        refreshSystemExemptions(System.currentTimeMillis())
        val repo = (application as? AnchorApplication)?.repository
        val before = serviceInfo
        repo?.addLog("a11y", "service.connected.before", formatServiceInfo(before))

        // Samsung One UI can bind an upgraded/sideloaded service with empty
        // AccessibilityServiceInfo (eventTypes=0, feedbackType=0, flags=0,
        // timeout=0). Re-apply the dynamically configurable fields declared
        // in accessibility_service_config.xml via setServiceInfo().
        val expectedEvents = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or
            AccessibilityEvent.TYPE_VIEW_SCROLLED
        val expectedFlags = AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or
            AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
            AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS

        val current = before ?: AccessibilityServiceInfo()
        val needsRuntimeReapply = (current.eventTypes and expectedEvents) != expectedEvents ||
            current.feedbackType == 0 ||
            (current.flags and expectedFlags) != expectedFlags ||
            current.notificationTimeout == 0L

        if (needsRuntimeReapply) {
            current.eventTypes = current.eventTypes or expectedEvents
            if (current.feedbackType == 0) {
                current.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
            }
            current.flags = current.flags or expectedFlags
            if (current.notificationTimeout == 0L) {
                current.notificationTimeout = 120L
            }
            current.packageNames = null
            runCatching { setServiceInfo(current) }
                .onFailure { err ->
                    repo?.addLog("error", "service.setInfo.failed", err.javaClass.simpleName)
                }
            repo?.addLog("a11y", "service.connected.after", formatServiceInfo(serviceInfo))
        }

        val effective = serviceInfo
        if (effective == null || effective.eventTypes == 0 || effective.capabilities == 0) {
            repo?.addLog(
                "warn",
                "service.restricted_or_empty",
                "If sideloaded on Android 13+, open App info -> More -> Allow restricted settings, then toggle Accessibility off/on."
            )
        }
    }

    private fun refreshSystemExemptions(nowMs: Long) {
        if (systemExemptPackages.isEmpty() || nowMs - lastExemptRefreshMs > 5 * 60_000L) {
            systemExemptPackages = SystemPackageResolver.resolveExemptPackages(this)
            settingsPackageName = SystemPackageResolver.resolveSettingsPackage(this)
            lastExemptRefreshMs = nowMs
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val evt = event ?: return
        val pkg = evt.packageName?.toString() ?: return
        val repo = (application as? AnchorApplication)?.repository ?: return
        val settings = repo.settings.value
        val now = System.currentTimeMillis()
        refreshSystemExemptions(now)
        logEventRateLimited(repo, evt.eventType, pkg, now)

        if (evt.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && pkg != lastForegroundPackage) {
            repo.currentForegroundPackage = pkg
            if (pkg !in AnchorEngine.KNOWN_BROWSER_PACKAGES) {
                lastUrlChecked = ""
            }
        }

        if (!settings.masterEnabled) return

        val isFocusRunning = repo.isFocusRunning(now)
        val isStrict = AnchorEngine.isStrictLockActive(settings, now, isFocusRunning)

        // 1. Uninstall & Accessibility Disable Protection when Strict Mode or Uninstall Protection is active
        if ((settings.uninstallProtectionEnabled || isStrict) &&
            (pkg == "com.android.settings" || pkg == settingsPackageName)
        ) {
            val root = rootInActiveWindow
            if (root != null && isAttemptingToTamperWithAnchor(root)) {
                repo.addLog("guard", "tamper.blocked", "Prevented Settings tamper during strict lock")
                performGlobalAction(GLOBAL_ACTION_HOME)
                return
            }
        }

        // 2. Foreground App Change -> Check app rules, daily limits, hard blocks, or mindful intervention
        if (evt.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && pkg != lastForegroundPackage) {
            val previousPkg = lastForegroundPackage
            lastForegroundPackage = pkg
            if (previousPkg != pkg) {
                reelsSwipeCount = 0
            }

            if (AnchorEngine.isAppTargeted(pkg, settings, packageName, systemExemptPackages)) {
                repo.addLog("a11y", "rule.targeted", "$pkg mode=${settings.operatingMode.name}")
                val appRule = settings.appRules.find { it.packageName == pkg }
                val appLabel = appRule?.appName?.takeIf { it.isNotBlank() } ?: resolveAppLabel(pkg)

                // Check daily limit
                val dailyLimit = appRule?.dailyLimitMinutes
                if (dailyLimit != null && dailyLimit > 0) {
                    val usedToday = UsageStatsHelper.queryTodayUsageByPackage(this)[pkg] ?: 0
                    if (usedToday >= dailyLimit) {
                        launchIntervention(pkg, appLabel, hardBlockReason = "Daily limit reached ($usedToday / $dailyLimit min)")
                        return
                    }
                }

                // Shared daily distraction pool across all targeted apps.
                val usageToday = UsageStatsHelper.queryTodayUsageByPackage(this)
                val totalBlockedMinutesToday = if (settings.operatingMode == com.athulkrishna.anchor.domain.OperatingMode.ALLOWLIST) {
                    settings.appRules.filter { it.enabled }.sumOf { usageToday[it.packageName] ?: 0 }
                } else {
                    val disabled = settings.appRules.filter { !it.enabled }.map { it.packageName }.toSet()
                    usageToday.entries.filter {
                        it.key !in disabled &&
                            it.key != packageName &&
                            it.key !in AnchorEngine.CRITICAL_SYSTEM_PACKAGES &&
                            it.key !in systemExemptPackages
                    }.sumOf { it.value }
                }
                if (AnchorEngine.isSharedDailyPoolExhausted(settings, totalBlockedMinutesToday)) {
                    launchIntervention(
                        pkg,
                        appLabel,
                        hardBlockReason = "Shared daily distraction pool reached ($totalBlockedMinutesToday / ${settings.sharedDailyPoolMinutes} min today)"
                    )
                    return
                }

                // Daily open-count cap across distracting apps.
                val opensToday = repo.countOpensToday(now)
                if (AnchorEngine.isDailyOpenCapReached(settings, opensToday)) {
                    launchIntervention(
                        pkg,
                        appLabel,
                        hardBlockReason = "Daily open limit reached ($opensToday / ${settings.dailyOpenCap} opens today)"
                    )
                    return
                }

                // Check schedule/focus hard block
                if (AnchorEngine.isHardBlockActive(settings, now, isFocusRunning)) {
                    launchIntervention(pkg, appLabel, hardBlockReason = "Blocked during active Focus Session / Schedule")
                    return
                }

                // Check if intervention is enabled and no active bypass exists
                val shouldIntervene = appRule?.interventionEnabled ?: settings.interventionEnabled
                if (shouldIntervene && !repo.isBypassActive(pkg, now)) {
                    launchIntervention(pkg, appLabel, hardBlockReason = null)
                    return
                } else {
                    repo.addLog("a11y", "rule.skipped", "$pkg intervene=$shouldIntervene bypass=${repo.isBypassActive(pkg, now)}")
                }
            } else {
                repo.addLog("a11y", "rule.untargeted", "$pkg mode=${settings.operatingMode.name}")
            }
        }

        // 3. In-App Short-Form Content Blocker (Instagram Reels, YouTube Shorts, Snapchat Spotlight, Facebook Reels)
        val root = rootInActiveWindow ?: return
        if ((settings.reelsBlockingEnabled || settings.youtubeStudyModeEnabled) &&
            pkg in AnchorEngine.SHORT_FORM_PACKAGES
        ) {
            val viewIds = mutableListOf<String>()
            val descs = mutableListOf<String>()
            val texts = mutableListOf<String>()

            // Direct ID lookups bypass tree depth limits (YouTube's Shorts hierarchy is often 14-20+ levels deep).
            evt.source?.viewIdResourceName?.let { viewIds.add(it) }
            var directFound = false
            for (shortId in AnchorEngine.directShortFormViewIdsForPackage(pkg)) {
                val fullId = "$pkg:id/$shortId"
                val matches = runCatching { root.findAccessibilityNodeInfosByViewId(fullId) }.getOrNull()
                if (!matches.isNullOrEmpty()) {
                    viewIds.add(fullId)
                    directFound = true
                    break
                }
            }

            var selectedShortsTab = false
            // Walk unless a direct ID matched; evt.source alone must not mask the
            // selected-Shorts-tab fallback when every direct ID missed.
            if (!directFound || settings.youtubeStudyModeEnabled) {
                val state = NodeScanState()
                collectNodeMetadata(root, viewIds, descs, texts, depth = 0, state = state)
                selectedShortsTab = state.selectedShortsTab
            }

            val shortFeed = AnchorEngine.detectShortFormFeed(
                packageName = pkg,
                viewIds = viewIds,
                contentDescriptions = descs,
                settings = settings,
                selectedShortsTab = selectedShortsTab
            )
            if (shortFeed != null && now - lastReelsBackMs > 900L) {
                if (settings.reelsHardBlock) {
                    lastReelsBackMs = now
                    repo.recordAttempt(pkg, shortFeed, "saved")
                    repo.addLog("reels", "blocked", shortFeed)
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    return
                } else if (evt.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
                    reelsSwipeCount++
                    if (reelsSwipeCount > settings.reelsWatchLimit) {
                        lastReelsBackMs = now
                        repo.recordAttempt(pkg, shortFeed, "saved")
                        repo.addLog("reels", "blocked", "$shortFeed (swipe limit)")
                        performGlobalAction(GLOBAL_ACTION_BACK)
                        return
                    }
                }
            }

            // 4. YouTube Study Mode: block non-study videos when enabled
            if ((pkg == "com.google.android.youtube" || pkg == "app.revanced.android.youtube") &&
                settings.youtubeStudyModeEnabled &&
                viewIds.any { it.contains("watch_player", true) || it.contains("player_view", true) }
            ) {
                if (!AnchorEngine.isYoutubeContentAllowedInStudyMode(texts, settings) &&
                    now - lastReelsBackMs > 1500L
                ) {
                    lastReelsBackMs = now
                    repo.recordAttempt(pkg, "YouTube (Non-Study)", "saved")
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    return
                }
            }
        }

        // 5. Mobile Browser URL Inspection -> Website Blocker, Adult Blocker, Browser Study Mode
        if (pkg in AnchorEngine.KNOWN_BROWSER_PACKAGES) {
            val urlText = extractBrowserUrl(root)
            if (!urlText.isNullOrBlank() && urlText != lastUrlChecked) {
                lastUrlChecked = urlText
                val blockReason = AnchorEngine.checkBrowserUrlBlocked(
                    rawUrl = urlText,
                    settings = settings,
                    isFocusSessionRunning = isFocusRunning
                )
                if (blockReason != null) {
                    // Navigate the browser back off the blocked page so reopening it later does not stay stuck on the blocked URL
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    repo.recordAttempt(AnchorEngine.normalizeDomain(urlText), urlText, "saved")
                    launchIntervention(pkg, AnchorEngine.normalizeDomain(urlText), hardBlockReason = blockReason)
                }
            }
        }
    }

    private fun launchIntervention(packageName: String, appLabel: String, hardBlockReason: String?) {
        val now = System.currentTimeMillis()
        if (now - lastInterventionLaunchMs < 1200L) return
        lastInterventionLaunchMs = now

        val intent = Intent(this, InterventionActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(InterventionActivity.EXTRA_PACKAGE_NAME, packageName)
            putExtra(InterventionActivity.EXTRA_APP_LABEL, appLabel)
            putExtra(InterventionActivity.EXTRA_HARD_BLOCK_REASON, hardBlockReason)
            val productivePackage = (application as? AnchorApplication)?.repository?.settings?.value?.productiveSwapPackage.orEmpty()
            if (productivePackage.isNotBlank() && productivePackage != packageName) {
                putExtra(InterventionActivity.EXTRA_PRODUCTIVE_PACKAGE, productivePackage)
            }
        }
        startActivity(intent)
    }

    private fun resolveAppLabel(pkg: String): String {
        return runCatching {
            val info = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(info).toString()
        }.getOrDefault(pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() })
    }

    private fun isAttemptingToTamperWithAnchor(root: AccessibilityNodeInfo): Boolean {
        val texts = mutableListOf<String>()
        collectNodeMetadata(root, mutableListOf(), mutableListOf(), texts, depth = 0)
        val joined = texts.joinToString(" ").lowercase()
        val mentionsAnchor = joined.contains("anchor")
        val dangerousAction = joined.contains("uninstall") ||
            joined.contains("force stop") ||
            joined.contains("use anchor") ||
            joined.contains("stop service") ||
            joined.contains("deactivate")
        return mentionsAnchor && dangerousAction
    }

    private fun extractBrowserUrl(root: AccessibilityNodeInfo): String? {
        val urlBarIds = listOf(
            "com.android.chrome:id/url_bar",
            "org.mozilla.firefox:id/mozac_browser_toolbar_url_view",
            "com.brave.browser:id/url_bar",
            "com.microsoft.emmx:id/url_bar",
            "com.sec.android.app.sbrowser:id/location_bar_edit_text",
            "com.duckduckgo.mobile.android:id/omnibarTextInput"
        )
        for (id in urlBarIds) {
            val nodes = root.findAccessibilityNodeInfosByViewId(id)
            val txt = nodes?.firstOrNull()?.text?.toString()
            if (!txt.isNullOrBlank()) return txt
        }
        return null
    }

    private class NodeScanState(
        var visited: Int = 0,
        var selectedShortsTab: Boolean = false
    )

    private fun collectNodeMetadata(
        node: AccessibilityNodeInfo?,
        viewIds: MutableList<String>,
        descs: MutableList<String>,
        texts: MutableList<String>,
        depth: Int,
        state: NodeScanState = NodeScanState()
    ) {
        if (node == null || depth > 20 || state.visited >= 250) return
        state.visited++
        node.viewIdResourceName?.let { viewIds.add(it) }
        val desc = node.contentDescription?.toString()?.takeIf { it.isNotBlank() }
        val text = node.text?.toString()?.takeIf { it.isNotBlank() }
        if (desc != null) descs.add(desc)
        if (text != null) texts.add(text)
        if (node.isSelected &&
            (desc.equals("Shorts", ignoreCase = true) || text.equals("Shorts", ignoreCase = true))
        ) {
            state.selectedShortsTab = true
        }
        for (i in 0 until node.childCount) {
            collectNodeMetadata(node.getChild(i), viewIds, descs, texts, depth + 1, state)
        }
    }

    private fun formatServiceInfo(info: AccessibilityServiceInfo?): String {
        if (info == null) return "null"
        val pkgs = info.packageNames?.joinToString(",") ?: "*"
        return "eventTypes=0x${info.eventTypes.toString(16)} " +
            "feedback=0x${info.feedbackType.toString(16)} " +
            "flags=0x${info.flags.toString(16)} " +
            "caps=0x${info.capabilities.toString(16)} " +
            "timeout=${info.notificationTimeout} " +
            "pkgs=$pkgs"
    }

    private fun logEventRateLimited(
        repo: com.athulkrishna.anchor.data.AnchorRepository,
        eventType: Int,
        pkg: String,
        nowMs: Long
    ) {
        val key = "$eventType:$pkg"
        if (key == lastEventLogKey && nowMs - lastEventLogMs < 1500L) return
        if (eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && nowMs - lastEventLogMs < 2000L) return
        lastEventLogKey = key
        lastEventLogMs = nowMs
        repo.addLog("a11y", "event", "type=0x${eventType.toString(16)} pkg=$pkg")
    }

    override fun onInterrupt() {
        // No-op
    }
}

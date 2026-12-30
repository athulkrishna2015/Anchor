package com.athulkrishna.anchor.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.athulkrishna.anchor.AnchorApplication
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

    override fun onServiceConnected() {
        super.onServiceConnected()
        // The declared XML is also loaded by Android, but explicitly applying
        // the same capabilities protects enforcement on OEM builds that bind
        // the service with default/empty ServiceInfo values. Without these,
        // TYPE_WINDOW_STATE_CHANGED may never be delivered and
        // rootInActiveWindow remains unavailable.
        serviceInfo = android.accessibilityservice.AccessibilityServiceInfo().apply {
            eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
                AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or
                AccessibilityEvent.TYPE_VIEW_SCROLLED
            feedbackType = android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_GENERIC
            flags = android.accessibilityservice.AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or
                android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
                android.accessibilityservice.AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
            notificationTimeout = 120
            // Fully qualified names are used for the capability constants below
            // so this defensive initialization stays self-contained.
            capabilities = android.accessibilityservice.AccessibilityServiceInfo.CAPABILITY_CAN_RETRIEVE_WINDOW_CONTENT
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val evt = event ?: return
        val pkg = evt.packageName?.toString() ?: return
        val repo = (application as? AnchorApplication)?.repository ?: return
        val settings = repo.settings.value
        if (!settings.masterEnabled) return

        val now = System.currentTimeMillis()
        val isStrict = AnchorEngine.isStrictLockActive(settings, now, repo.isFocusSessionRunning)

        // 1. Uninstall & Accessibility Disable Protection when Strict Mode or Uninstall Protection is active
        if ((settings.uninstallProtectionEnabled || isStrict) && pkg == "com.android.settings") {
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

            if (AnchorEngine.isAppTargeted(pkg, settings, packageName)) {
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
                // UsageStats includes every enabled allowlist rule (and, in
                // blocklist mode, every package except disabled rules). This
                // is checked before focus/hard-block and normal interventions
                // so switching apps cannot bypass the combined budget.
                val usageToday = UsageStatsHelper.queryTodayUsageByPackage(this)
                val totalBlockedMinutesToday = if (settings.operatingMode == com.athulkrishna.anchor.domain.OperatingMode.ALLOWLIST) {
                    settings.appRules.filter { it.enabled }.sumOf { usageToday[it.packageName] ?: 0 }
                } else {
                    val disabled = settings.appRules.filter { !it.enabled }.map { it.packageName }.toSet()
                    usageToday.entries.filter { it.key !in disabled }.sumOf { it.value }
                }
                if (AnchorEngine.isSharedDailyPoolExhausted(settings, totalBlockedMinutesToday)) {
                    launchIntervention(
                        pkg,
                        appLabel,
                        hardBlockReason = "Shared daily distraction pool reached ($totalBlockedMinutesToday / ${settings.sharedDailyPoolMinutes} min today)"
                    )
                    return
                }

                // Daily open-count cap across distracting apps. The count is
                // derived solely from recorded Anchor attempts, matching the
                // browser extension's opened-attempt accounting.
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
                if (AnchorEngine.isHardBlockActive(settings, now, repo.isFocusSessionRunning)) {
                    launchIntervention(pkg, appLabel, hardBlockReason = "Blocked during active Focus Session / Schedule")
                    return
                }

                // Check if intervention is enabled and no active bypass exists
                val shouldIntervene = appRule?.interventionEnabled ?: settings.interventionEnabled
                if (shouldIntervene && !repo.isBypassActive(pkg, now)) {
                    launchIntervention(pkg, appLabel, hardBlockReason = null)
                    return
                }
            }
        }

        // 3. In-App Short-Form Content Blocker (Instagram Reels, YouTube Shorts, Snapchat Spotlight, Facebook Reels)
        val root = rootInActiveWindow ?: return
        if (settings.reelsBlockingEnabled || settings.youtubeStudyModeEnabled) {
            val viewIds = mutableListOf<String>()
            val descs = mutableListOf<String>()
            val texts = mutableListOf<String>()
            collectNodeMetadata(root, viewIds, descs, texts, depth = 0)

            val shortFeed = AnchorEngine.detectShortFormFeed(pkg, viewIds, descs, settings)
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
                    isFocusSessionRunning = repo.isFocusSessionRunning
                )
                if (blockReason != null) {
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

    private fun collectNodeMetadata(
        node: AccessibilityNodeInfo?,
        viewIds: MutableList<String>,
        descs: MutableList<String>,
        texts: MutableList<String>,
        depth: Int
    ) {
        if (node == null || depth > 8 || viewIds.size > 80) return
        node.viewIdResourceName?.let { viewIds.add(it) }
        node.contentDescription?.toString()?.let { if (it.isNotBlank()) descs.add(it) }
        node.text?.toString()?.let { if (it.isNotBlank()) texts.add(it) }
        for (i in 0 until node.childCount) {
            collectNodeMetadata(node.getChild(i), viewIds, descs, texts, depth + 1)
        }
    }

    override fun onInterrupt() {
        // No-op
    }
}

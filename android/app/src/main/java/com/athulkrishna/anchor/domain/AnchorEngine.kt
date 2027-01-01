package com.athulkrishna.anchor.domain

import java.util.Calendar
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Pure, unit-testable core engine implementing full feature parity with:
 * - Anchor browser extension (mindful interventions, escalating friction, schedules with overnight rollover, streaks, time equivalents)
 * - one sec (unlimited apps, cooldowns, adult/site blocking, intention tracking)
 * - Regain (Reels/Shorts detection, daily limits, YouTube Study Mode, Browser Study Mode, Strict Mode anti-bypass)
 */
object AnchorEngine {

    const val MINUTES_SAVED_PER_PREVENTED = 3
    const val DAY_MS = 24L * 60L * 60L * 1000L

    /**
     * Core system packages that must never be blocked in Block All Except Exclusions
     * or Strict Focus mode (supplemented at runtime by SystemPackageResolver).
     */
    val CRITICAL_SYSTEM_PACKAGES = setOf(
        "com.android.systemui",
        "android",
        "com.android.settings",
        "com.android.dialer",
        "com.google.android.dialer",
        "com.samsung.android.dialer",
        "com.samsung.android.incallui",
        "com.android.server.telecom",
        "com.android.phone",
        "com.android.launcher",
        "com.android.launcher3",
        "com.google.android.apps.nexuslauncher",
        "com.sec.android.app.launcher",
        "com.android.inputmethod.latin",
        "com.google.android.inputmethod.latin",
        "com.samsung.android.honeyboard",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller"
    )

    val ADULT_DOMAIN_KEYWORDS = setOf(
        "pornhub", "xvideos", "xnxx", "xhamster", "redtube", "youporn",
        "onlyfans", "chaturbate", "stripchat", "spankbang", "eporner",
        "brazzers", "rule34", "nhentai", "hanime"
    )

    val KNOWN_BROWSER_PACKAGES = setOf(
        "com.android.chrome",
        "com.chrome.beta",
        "com.chrome.dev",
        "org.mozilla.firefox",
        "org.mozilla.fenix",
        "com.brave.browser",
        "com.microsoft.emmx",
        "com.sec.android.app.sbrowser",
        "com.opera.browser",
        "com.vivaldi.browser",
        "com.duckduckgo.mobile.android"
    )

    fun normalizeDomain(raw: String): String {
        var d = raw.trim().lowercase(Locale.ROOT)
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
            .substringBefore(':')
            .trimEnd('.')
        if (d.startsWith("www.")) d = d.removePrefix("www.")
        else if (d.startsWith("m.")) d = d.removePrefix("m.")
        return d
    }

    fun domainMatches(hostname: String, ruleDomain: String, exactOnly: Boolean = false): Boolean {
        val h = normalizeDomain(hostname)
        val r = normalizeDomain(ruleDomain)
        if (h.isEmpty() || r.isEmpty()) return false
        return if (exactOnly) h == r else (h == r || h.endsWith(".$r"))
    }

    fun isAdultUrl(urlOrHost: String): Boolean {
        val host = normalizeDomain(urlOrHost)
        if (host.isEmpty()) return false
        return ADULT_DOMAIN_KEYWORDS.any { keyword ->
            host == keyword || host.contains(keyword)
        }
    }

    /**
     * Checks if a FocusSchedule is active at [nowMs], accurately handling overnight schedules
     * (e.g. Monday 22:30 -> Tuesday 07:00 stays active on Tuesday 02:00 because Monday was enabled).
     */
    fun isScheduleActive(schedule: FocusSchedule, nowMs: Long): Boolean {
        if (!schedule.enabled || schedule.daysOfWeek.isEmpty()) return false
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        // Calendar.SUNDAY is 1..SATURDAY is 7 -> convert to 0=Sun..6=Sat
        val currentDay = cal.get(Calendar.DAY_OF_WEEK) - 1
        val prevDay = (currentDay + 6) % 7
        val curMins = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val startMins = schedule.startHour.coerceIn(0, 23) * 60 + schedule.startMinute.coerceIn(0, 59)
        val endMins = schedule.endHour.coerceIn(0, 23) * 60 + schedule.endMinute.coerceIn(0, 59)

        return if (startMins <= endMins) {
            schedule.daysOfWeek.contains(currentDay) && curMins in startMins..endMins
        } else {
            (schedule.daysOfWeek.contains(currentDay) && curMins >= startMins) ||
                (schedule.daysOfWeek.contains(prevDay) && curMins <= endMins)
        }
    }

    fun isStrictLockActive(settings: AnchorSettings, nowMs: Long, isFocusSessionRunning: Boolean): Boolean {
        if (isFocusSessionRunning && settings.focusStrictMode) return true
        return settings.schedules.any { it.strictLock && isScheduleActive(it, nowMs) }
    }

    fun isHardBlockActive(settings: AnchorSettings, nowMs: Long, isFocusSessionRunning: Boolean): Boolean {
        if (isFocusSessionRunning && settings.focusStrictMode) return true
        return settings.schedules.any { it.hardBlockApps && isScheduleActive(it, nowMs) }
    }

    /**
     * Determines if [packageName] is targeted for intervention/blocking under the current operating mode.
     * Core system apps (launchers, dialers, keyboards, Settings) are always exempt.
     */
    fun isAppTargeted(
        packageName: String,
        settings: AnchorSettings,
        ownPackageName: String,
        systemExemptPackages: Set<String> = emptySet()
    ): Boolean {
        if (!settings.masterEnabled) return false
        if (packageName.isBlank() || packageName == ownPackageName) return false
        if (packageName in CRITICAL_SYSTEM_PACKAGES || packageName in systemExemptPackages) return false

        val rule = settings.appRules.find { it.packageName == packageName }
        return when (settings.operatingMode) {
            OperatingMode.ALLOWLIST -> rule != null && rule.enabled
            OperatingMode.BLOCKLIST -> rule == null || !rule.enabled
        }
    }

    /**
     * Escalating breathing duration: base + min(attempts24h * 2, 20), matching Anchor extension parity.
     */
    fun effectiveInterventionDurationSeconds(
        baseSeconds: Int,
        perAppOverrideSeconds: Int?,
        attemptsLast24h: Int
    ): Int {
        val base = (perAppOverrideSeconds ?: baseSeconds).coerceIn(1, 300)
        val escalation = min(max(0, attemptsLast24h) * 2, 20)
        return base + escalation
    }

    /**
     * Configurable escalating pause (ScreenZen-style): base + opensToday * step, clamped to max.
     * Falls back to default 24h escalation when escalatingDelayEnabled is false.
     */
    fun effectiveEscalatingDurationSeconds(
        settings: AnchorSettings,
        perAppOverrideSeconds: Int?,
        opensToday: Int
    ): Int {
        val base = (perAppOverrideSeconds ?: settings.baseDurationSeconds).coerceIn(1, 300)
        if (!settings.escalatingDelayEnabled) {
            return effectiveInterventionDurationSeconds(settings.baseDurationSeconds, perAppOverrideSeconds, opensToday)
        }
        val step = settings.escalatingStepSeconds.coerceIn(1, 60)
        val maxSec = max(base, settings.escalatingMaxSeconds.coerceIn(5, 300))
        return min(maxSec, base + max(0, opensToday) * step)
    }

    /**
     * Shared daily distraction pool across ALL targeted apps (Mindova-style anti-app-hopping).
     */
    fun isSharedDailyPoolExhausted(settings: AnchorSettings, totalBlockedMinutesToday: Int): Boolean {
        val limit = settings.sharedDailyPoolMinutes
        return limit > 0 && totalBlockedMinutesToday >= limit
    }

    /**
     * Daily open-count cap across distracting apps (ScreenZen + Opal parity).
     */
    fun isDailyOpenCapReached(settings: AnchorSettings, opensToday: Int): Boolean {
        val cap = settings.dailyOpenCap
        return cap > 0 && opensToday >= cap
    }

    /**
     * Normalizes an NFC tag UID byte array to canonical uppercase colon-separated hex.
     */
    fun formatNfcTagUid(uidBytes: ByteArray): String {
        if (uidBytes.isEmpty()) return ""
        return uidBytes.joinToString(":") { b -> String.format(Locale.ROOT, "%02X", b.toInt() and 0xFF) }
    }

    /**
     * Constant-time normalized comparison for physical NFC tag UID or printed QR unlock tokens.
     */
    fun verifyPhysicalUnlockToken(expectedToken: String, scannedToken: String): Boolean {
        val a = expectedToken.trim().uppercase(Locale.ROOT).replace(" ", "")
        val b = scannedToken.trim().uppercase(Locale.ROOT).replace(" ", "")
        if (a.isEmpty() || a.length != b.length) return false
        var diff = 0
        for (i in a.indices) {
            diff = diff or (a[i].code xor b[i].code)
        }
        return diff == 0
    }

    fun generateMathProblem(complexity: MathComplexity, rng: Random = Random.Default): MathProblem {
        return when (complexity) {
            MathComplexity.EASY -> {
                val a = rng.nextInt(5, 25)
                val b = rng.nextInt(5, 25)
                MathProblem("$a + $b = ?", (a + b).toString())
            }
            MathComplexity.MEDIUM -> {
                val a = rng.nextInt(2, 10)
                val b = rng.nextInt(2, 10)
                MathProblem("$a × $b = ?", (a * b).toString())
            }
            MathComplexity.HARD -> {
                val a = rng.nextInt(11, 22)
                val b = rng.nextInt(3, 11)
                MathProblem("$a × $b = ?", (a * b).toString())
            }
        }
    }

    fun calculateTimeEquivalents(minutes: Int): TimeEquivalents {
        val m = minutes.coerceAtLeast(1)
        return TimeEquivalents(
            bookPages = max(1, (m * 0.6).roundToInt()),
            walkMeters = m * 80,
            languageWords = m * 2,
            pushups = m * 12
        )
    }

    fun calculateSavings(attempts: List<AttemptRecord>, nowMs: Long): SavingsSummary {
        val totalSaved = attempts.count { it.action == "saved" }
        val totalOpened = attempts.count { it.action == "opened" }
        val last24hSaved = attempts.count { it.action == "saved" && (nowMs - it.timestampMs) in 0..DAY_MS }
        val streak = calculateSavedStreakDays(attempts, nowMs)

        return SavingsSummary(
            totalSavedCount = totalSaved,
            totalOpenedCount = totalOpened,
            totalSavedMinutes = totalSaved * MINUTES_SAVED_PER_PREVENTED,
            last24hSavedCount = last24hSaved,
            last24hSavedMinutes = last24hSaved * MINUTES_SAVED_PER_PREVENTED,
            annualizedPrevented = last24hSaved * 365,
            annualizedSavedMinutes = last24hSaved * MINUTES_SAVED_PER_PREVENTED * 365,
            savedStreakDays = streak
        )
    }

    fun calculateSavedStreakDays(attempts: List<AttemptRecord>, nowMs: Long): Int {
        val savedDays = HashSet<String>()
        val cal = Calendar.getInstance()
        for (a in attempts) {
            if (a.action == "saved" && a.timestampMs > 0L) {
                cal.timeInMillis = a.timestampMs
                savedDays.add("${cal.get(Calendar.YEAR)}-${cal.get(Calendar.DAY_OF_YEAR)}")
            }
        }
        val cursor = Calendar.getInstance().apply { timeInMillis = nowMs }
        fun keyOf(c: Calendar) = "${c.get(Calendar.YEAR)}-${c.get(Calendar.DAY_OF_YEAR)}"
        if (!savedDays.contains(keyOf(cursor))) {
            cursor.add(Calendar.DAY_OF_YEAR, -1)
        }
        var streak = 0
        while (savedDays.contains(keyOf(cursor))) {
            streak++
            cursor.add(Calendar.DAY_OF_YEAR, -1)
        }
        return streak
    }

    fun countAttempts24hForTarget(attempts: List<AttemptRecord>, target: String, nowMs: Long): Int {
        return attempts.count { it.target == target && (nowMs - it.timestampMs) in 0..DAY_MS }
    }

    /**
     * Checks whether a browser URL should be blocked (Adult Blocker, Browser Study Mode, or Blocked Domains).
     * Returns a human-readable reason if blocked, or null if allowed.
     */
    fun checkBrowserUrlBlocked(
        rawUrl: String,
        settings: AnchorSettings,
        isFocusSessionRunning: Boolean
    ): String? {
        if (!settings.masterEnabled) return null
        val host = normalizeDomain(rawUrl)
        if (host.isEmpty() || !host.contains('.')) return null

        if (settings.blockAdultWebsites && isAdultUrl(host)) {
            return "Adult content blocked by Anchor"
        }

        if (settings.browserStudyModeEnabled || (isFocusSessionRunning && settings.browserStudyModeEnabled)) {
            val allowed = settings.browserStudyAllowDomains.any { domainMatches(host, it) }
            if (!allowed) {
                return "Browser Study Mode: only study websites allowed"
            }
        }

        if (settings.websiteBlockerEnabled) {
            if (settings.blockedDomains.any { domainMatches(host, it) }) {
                return "Blocked website: $host"
            }
        }

        return null
    }

    /**
     * Evaluates whether a YouTube video/screen title matches YouTube Study Mode allow keywords.
     */
    fun isYoutubeContentAllowedInStudyMode(visibleTexts: List<String>, settings: AnchorSettings): Boolean {
        if (!settings.youtubeStudyModeEnabled) return true
        if (settings.youtubeStudyAllowKeywords.isEmpty()) return true
        val combined = visibleTexts.joinToString(" ").lowercase(Locale.ROOT)
        if (combined.isBlank()) return true
        return settings.youtubeStudyAllowKeywords.any { kw ->
            kw.isNotBlank() && combined.contains(kw.trim().lowercase(Locale.ROOT))
        }
    }

    val SHORT_FORM_PACKAGES = setOf(
        "com.instagram.android",
        "com.google.android.youtube",
        "app.revanced.android.youtube",
        "com.snapchat.android",
        "com.facebook.katana",
        "com.facebook.lite",
        "com.zhiliaoapp.musically",
        "com.ss.android.ugc.trill"
    )

    val YOUTUBE_SHORTS_VIEW_IDS = listOf(
        "reel_recycler",
        "reel_watch_fragment_root",
        "reel_watch_player",
        "reel_player_page_container",
        "reel_player_overlay",
        "reel_main_container",
        "reel_dyn_remix",
        "reel_dyn_comment",
        "reel_dyn_share",
        "reel_dyn_like",
        "reel_dyn_dislike",
        "reel_progress_bar",
        "reel_time_bar",
        "reel_vod_link",
        "shorts_player_view",
        "shorts_container",
        "shorts_recycler_view",
    )

    val INSTAGRAM_REELS_VIEW_IDS = listOf(
        "clips_viewer_view_pager",
        "clips_video_container",
        "reel_viewer_root"
    )

    val SNAPCHAT_SPOTLIGHT_VIEW_IDS = listOf(
        "spotlight_feed",
        "opera_view"
    )

    val FACEBOOK_REELS_VIEW_IDS = listOf(
        "fb_shorts_viewer",
        "reels_viewer"
    )

    fun directShortFormViewIdsForPackage(packageName: String): List<String> = when (packageName) {
        "com.google.android.youtube", "app.revanced.android.youtube" -> YOUTUBE_SHORTS_VIEW_IDS
        "com.instagram.android" -> INSTAGRAM_REELS_VIEW_IDS
        "com.snapchat.android" -> SNAPCHAT_SPOTLIGHT_VIEW_IDS
        "com.facebook.katana", "com.facebook.lite" -> FACEBOOK_REELS_VIEW_IDS
        else -> emptyList()
    }

    /**
     * Checks whether a short-form feed view (Instagram Reels, YouTube Shorts, Snapchat Spotlight,
     * Facebook Reels, TikTok) is currently active based on package name + accessibility view IDs / text.
     */
    fun detectShortFormFeed(
        packageName: String,
        viewIds: Collection<String>,
        contentDescriptions: Collection<String>,
        settings: AnchorSettings,
        selectedShortsTab: Boolean = false
    ): String? {
        if (!settings.masterEnabled) return null
        val isYoutube = packageName == "com.google.android.youtube" ||
            packageName == "app.revanced.android.youtube"
        if (!settings.reelsBlockingEnabled && !(isYoutube && settings.youtubeStudyModeEnabled)) {
            return null
        }
        val appRule = settings.appRules.find { it.packageName == packageName }
        if (appRule != null && !appRule.blockReelsAndShorts) return null

        return when (packageName) {
            "com.instagram.android" -> {
                if (!settings.blockInstagramReels) return null
                val isReels = viewIds.any {
                    it.contains("clips_viewer", ignoreCase = true) ||
                        it.contains("clips_video", ignoreCase = true) ||
                        it.contains("reel_viewer", ignoreCase = true)
                }
                if (isReels) "Instagram Reels" else null
            }
            "com.google.android.youtube", "app.revanced.android.youtube" -> {
                if (!settings.blockYoutubeShorts && !settings.youtubeStudyModeEnabled) return null
                val isShorts = selectedShortsTab || viewIds.any {
                    it.contains("reel_watch", ignoreCase = true) ||
                        it.contains("reel_player", ignoreCase = true) ||
                        it.contains("reel_recycler", ignoreCase = true) ||
                        it.contains("reel_main_container", ignoreCase = true) ||
                        it.contains("reel_dyn_", ignoreCase = true) ||
                        it.contains("reel_progress_bar", ignoreCase = true) ||
                        it.contains("reel_time_bar", ignoreCase = true) ||
                        it.contains("reel_vod_link", ignoreCase = true) ||
                        it.contains("shorts_player", ignoreCase = true) ||
                        it.contains("shorts_container", ignoreCase = true) ||
                        it.contains("shorts_recycler", ignoreCase = true)
                } || contentDescriptions.any {
                    // Exclude *_pivot_button: the Shorts tab button sits in YouTube's
                    // bottom pivot bar on every screen, selected or not.
                    it.equals("Shorts", ignoreCase = true) && viewIds.any { id ->
                        (id.contains("reel", ignoreCase = true) || id.contains("shorts", ignoreCase = true)) &&
                            !id.contains("pivot", ignoreCase = true)
                    }
                }
                if (isShorts) "YouTube Shorts" else null
            }
            "com.snapchat.android" -> {
                if (!settings.blockSnapchatSpotlight) return null
                val isSpotlight = viewIds.any {
                    it.contains("spotlight", ignoreCase = true) ||
                        it.contains("opera_view", ignoreCase = true)
                }
                if (isSpotlight) "Snapchat Spotlight" else null
            }
            "com.facebook.katana", "com.facebook.lite" -> {
                if (!settings.blockFacebookReels) return null
                val isReels = viewIds.any {
                    it.contains("fb_shorts", ignoreCase = true) ||
                        it.contains("reels_viewer", ignoreCase = true)
                }
                if (isReels) "Facebook Reels" else null
            }
            "com.zhiliaoapp.musically", "com.ss.android.ugc.trill" -> {
                if (settings.blockTikTok) "TikTok" else null
            }
            else -> null
        }
    }
}

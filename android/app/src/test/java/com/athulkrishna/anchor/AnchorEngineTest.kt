package com.athulkrishna.anchor

import com.athulkrishna.anchor.domain.AnchorEngine
import com.athulkrishna.anchor.domain.AnchorSettings
import com.athulkrishna.anchor.domain.AppRule
import com.athulkrishna.anchor.domain.AttemptRecord
import com.athulkrishna.anchor.domain.FocusSchedule
import com.athulkrishna.anchor.domain.MathComplexity
import com.athulkrishna.anchor.domain.OperatingMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import kotlin.random.Random

class AnchorEngineTest {

    @Test
    fun normalizeDomain_stripsProtocolsWwwMobileAndPaths() {
        assertEquals("instagram.com", AnchorEngine.normalizeDomain("https://www.instagram.com/reels/123?foo=bar"))
        assertEquals("youtube.com", AnchorEngine.normalizeDomain("http://m.youtube.com/shorts/abc"))
        assertEquals("reddit.com", AnchorEngine.normalizeDomain("  REDDIT.COM:443/r/all  "))
    }

    @Test
    fun overnightSchedule_staysActivePastMidnightIntoNextDay() {
        // Monday (day index 1) 22:00 -> 06:00
        val schedule = FocusSchedule(
            id = "night",
            name = "Night",
            enabled = true,
            startHour = 22,
            startMinute = 0,
            endHour = 6,
            endMinute = 0,
            daysOfWeek = listOf(1), // Monday only
            strictLock = true
        )
        // Tuesday 2026-12-29 02:00 AM (Calendar.TUESDAY = 3 -> day index 2)
        val tuesday2am = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 29, 2, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        assertTrue("Monday overnight schedule must remain active at Tuesday 02:00", AnchorEngine.isScheduleActive(schedule, tuesday2am))

        // Tuesday 2026-12-29 07:00 AM -> should be inactive
        val tuesday7am = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 29, 7, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        assertFalse("Overnight schedule should end at 06:00", AnchorEngine.isScheduleActive(schedule, tuesday7am))
    }

    @Test
    fun escalatingDuration_capsAtPlusTwentySeconds() {
        assertEquals(6, AnchorEngine.effectiveInterventionDurationSeconds(6, null, 0))
        assertEquals(10, AnchorEngine.effectiveInterventionDurationSeconds(6, null, 2))
        assertEquals(26, AnchorEngine.effectiveInterventionDurationSeconds(6, null, 50))
        assertEquals(32, AnchorEngine.effectiveInterventionDurationSeconds(6, 12, 25))
    }

    @Test
    fun operatingModes_allowlistAndBlocklistWorkCorrectly() {
        val allowSettings = AnchorSettings(
            operatingMode = OperatingMode.ALLOWLIST,
            appRules = listOf(AppRule("com.instagram.android", "Instagram", enabled = true))
        )
        assertTrue(AnchorEngine.isAppTargeted("com.instagram.android", allowSettings, "com.athulkrishna.anchor"))
        assertFalse(AnchorEngine.isAppTargeted("com.whatsapp", allowSettings, "com.athulkrishna.anchor"))
        assertFalse(AnchorEngine.isAppTargeted("com.athulkrishna.anchor", allowSettings, "com.athulkrishna.anchor"))

        val blockSettings = allowSettings.copy(operatingMode = OperatingMode.BLOCKLIST)
        assertFalse(AnchorEngine.isAppTargeted("com.instagram.android", blockSettings, "com.athulkrishna.anchor"))
        assertTrue(AnchorEngine.isAppTargeted("com.whatsapp", blockSettings, "com.athulkrishna.anchor"))
    }

    @Test
    fun browserUrlBlocker_enforcesAdultAndStudyModeAndDomains() {
        val settings = AnchorSettings(
            websiteBlockerEnabled = true,
            blockAdultWebsites = true,
            blockedDomains = listOf("reddit.com"),
            browserStudyModeEnabled = true,
            browserStudyAllowDomains = listOf("wikipedia.org", "github.com")
        )
        assertNotNull(AnchorEngine.checkBrowserUrlBlocked("https://www.pornhub.com/video", settings, false))
        assertNotNull(AnchorEngine.checkBrowserUrlBlocked("https://old.reddit.com/r/all", settings, false))
        assertNotNull(AnchorEngine.checkBrowserUrlBlocked("https://news.ycombinator.com", settings, false))
        assertNull(AnchorEngine.checkBrowserUrlBlocked("https://en.wikipedia.org/wiki/Kerala", settings, false))
        assertNull(AnchorEngine.checkBrowserUrlBlocked("https://github.com/athulkrishna2015/Anchor", settings, false))
    }

    @Test
    fun detectShortFormFeed_detectsReelsShortsSpotlightAndTikTok() {
        val settings = AnchorSettings(reelsBlockingEnabled = true)
        assertEquals(
            "Instagram Reels",
            AnchorEngine.detectShortFormFeed("com.instagram.android", listOf("com.instagram.android:id/clips_viewer_view_pager"), emptyList(), settings)
        )
        assertEquals(
            "YouTube Shorts",
            AnchorEngine.detectShortFormFeed("com.google.android.youtube", listOf("com.google.android.youtube:id/reel_watch_fragment_root"), emptyList(), settings)
        )
        assertEquals(
            "Snapchat Spotlight",
            AnchorEngine.detectShortFormFeed("com.snapchat.android", listOf("com.snapchat.android:id/spotlight_feed"), emptyList(), settings)
        )
        assertEquals(
            "TikTok",
            AnchorEngine.detectShortFormFeed("com.zhiliaoapp.musically", emptyList(), emptyList(), settings)
        )
        assertNull(
            AnchorEngine.detectShortFormFeed("com.instagram.android", listOf("com.instagram.android:id/direct_inbox"), emptyList(), settings)
        )
    }

    @Test
    fun detectShortFormFeed_detectsModernYoutubeShortsIdsSelectedTabAndStudyMode() {
        val settings = AnchorSettings(reelsBlockingEnabled = true)
        assertEquals(
            "YouTube Shorts",
            AnchorEngine.detectShortFormFeed(
                "com.google.android.youtube",
                listOf("com.google.android.youtube:id/reel_player_page_container"),
                emptyList(),
                settings
            )
        )
        assertEquals(
            "YouTube Shorts",
            AnchorEngine.detectShortFormFeed(
                "com.google.android.youtube",
                listOf("com.google.android.youtube:id/reel_dyn_remix"),
                emptyList(),
                settings
            )
        )
        assertEquals(
            "YouTube Shorts",
            AnchorEngine.detectShortFormFeed(
                "com.google.android.youtube",
                emptyList(),
                listOf("Shorts"),
                settings,
                selectedShortsTab = true
            )
        )
        // YouTube Study Mode should still block Shorts even when general reelsBlockingEnabled is off
        val studyOnly = AnchorSettings(reelsBlockingEnabled = false, blockYoutubeShorts = false, youtubeStudyModeEnabled = true)
        assertEquals(
            "YouTube Shorts",
            AnchorEngine.detectShortFormFeed(
                "com.google.android.youtube",
                listOf("com.google.android.youtube:id/reel_recycler"),
                emptyList(),
                studyOnly
            )
        )
        // Normal YouTube Home screen with an unselected Shorts shelf should not false-positive
        assertNull(
            AnchorEngine.detectShortFormFeed(
                "com.google.android.youtube",
                listOf("com.google.android.youtube:id/results"),
                listOf("Shorts"),
                settings,
                selectedShortsTab = false
            )
        )
        // The Shorts pivot (bottom-bar) button exists on every YouTube screen; it
        // must not false-positive Home when the tab is unselected
        assertNull(
            AnchorEngine.detectShortFormFeed(
                "com.google.android.youtube",
                listOf(
                    "com.google.android.youtube:id/results",
                    "com.google.android.youtube:id/reel_pivot_button",
                    "com.google.android.youtube:id/shorts_pivot_button"
                ),
                listOf("Shorts"),
                settings,
                selectedShortsTab = false
            )
        )
    }

    @Test
    fun youtubeStudyMode_allowsMatchingKeywordsOnly() {
        val settings = AnchorSettings(
            youtubeStudyModeEnabled = true,
            youtubeStudyAllowKeywords = listOf("kerala psc", "physics")
        )
        assertTrue(AnchorEngine.isYoutubeContentAllowedInStudyMode(listOf("Kerala PSC Degree Prelims Class 12"), settings))
        assertFalse(AnchorEngine.isYoutubeContentAllowedInStudyMode(listOf("Top 10 Funny Cat Fails"), settings))
    }

    @Test
    fun mathProblemsAndTimeEquivalentsAndStreaks() {
        val rng = Random(42)
        for (c in MathComplexity.entries) {
            val prob = AnchorEngine.generateMathProblem(c, rng)
            assertTrue(prob.answer.toInt() > 0)
        }
        val eq = AnchorEngine.calculateTimeEquivalents(10)
        assertEquals(6, eq.bookPages)
        assertEquals(800, eq.walkMeters)
        assertEquals(20, eq.languageWords)
        assertEquals(120, eq.pushups)

        val now = System.currentTimeMillis()
        val attempts = listOf(
            AttemptRecord(now - 1000L, "com.instagram.android", "Instagram", "saved"),
            AttemptRecord(now - AnchorEngine.DAY_MS, "com.instagram.android", "Instagram", "saved"),
            AttemptRecord(now - 2 * AnchorEngine.DAY_MS, "com.instagram.android", "Instagram", "saved")
        )
        val summary = AnchorEngine.calculateSavings(attempts, now)
        assertEquals(3, summary.totalSavedCount)
        assertEquals(9, summary.totalSavedMinutes)
        assertEquals(3, summary.savedStreakDays)
    }

    @Test
    fun escalatingDelay_scalesAndClampsCorrectly() {
        val settings = AnchorSettings(
            baseDurationSeconds = 5,
            escalatingDelayEnabled = true,
            escalatingStepSeconds = 5,
            escalatingMaxSeconds = 30
        )
        assertEquals(5, AnchorEngine.effectiveEscalatingDurationSeconds(settings, null, 0))
        assertEquals(20, AnchorEngine.effectiveEscalatingDurationSeconds(settings, null, 3))
        assertEquals(30, AnchorEngine.effectiveEscalatingDurationSeconds(settings, null, 10))
    }

    @Test
    fun sharedDailyPool_exhaustionAndUnlimited() {
        val unlimited = AnchorSettings(sharedDailyPoolMinutes = 0)
        assertFalse(AnchorEngine.isSharedDailyPoolExhausted(unlimited, 500))

        val pooled = AnchorSettings(sharedDailyPoolMinutes = 45)
        assertFalse(AnchorEngine.isSharedDailyPoolExhausted(pooled, 44))
        assertTrue(AnchorEngine.isSharedDailyPoolExhausted(pooled, 45))
    }

    @Test
    fun dailyOpenCap_enforcesThreshold() {
        val unlimited = AnchorSettings(dailyOpenCap = 0)
        assertFalse(AnchorEngine.isDailyOpenCapReached(unlimited, 99))

        val capped = AnchorSettings(dailyOpenCap = 5)
        assertFalse(AnchorEngine.isDailyOpenCapReached(capped, 4))
        assertTrue(AnchorEngine.isDailyOpenCapReached(capped, 5))
    }

    @Test
    fun physicalUnlockToken_normalizesAndVerifies() {
        assertTrue(AnchorEngine.verifyPhysicalUnlockToken("ANCHOR-1A2B3C4D", " anchor-1a2b 3c4d "))
        assertFalse(AnchorEngine.verifyPhysicalUnlockToken("ANCHOR-1A2B3C4D", "ANCHOR-WRONG"))
        assertFalse(AnchorEngine.verifyPhysicalUnlockToken("", ""))
    }

    @Test
    fun nfcUidFormatting_producesCanonicalHex() {
        val uid = byteArrayOf(0x04, 0xA1.toByte(), 0xFF.toByte(), 0x09)
        assertEquals("04:A1:FF:09", AnchorEngine.formatNfcTagUid(uid))
        assertEquals("", AnchorEngine.formatNfcTagUid(byteArrayOf()))
    }

    @Test
    fun blocklistMode_exemptsLaunchersDialersKeyboardsAndSettings() {
        val blockAll = AnchorSettings(operatingMode = OperatingMode.BLOCKLIST)
        val runtimeExempt = setOf("com.custom.launcher", "com.custom.dialer", "com.custom.ime")

        assertFalse(AnchorEngine.isAppTargeted("com.android.launcher3", blockAll, "com.athulkrishna.anchor", runtimeExempt))
        assertFalse(AnchorEngine.isAppTargeted("com.android.dialer", blockAll, "com.athulkrishna.anchor", runtimeExempt))
        assertFalse(AnchorEngine.isAppTargeted("com.android.settings", blockAll, "com.athulkrishna.anchor", runtimeExempt))
        assertFalse(AnchorEngine.isAppTargeted("com.custom.launcher", blockAll, "com.athulkrishna.anchor", runtimeExempt))
        assertFalse(AnchorEngine.isAppTargeted("com.custom.dialer", blockAll, "com.athulkrishna.anchor", runtimeExempt))
        assertFalse(AnchorEngine.isAppTargeted("com.custom.ime", blockAll, "com.athulkrishna.anchor", runtimeExempt))
        assertTrue(AnchorEngine.isAppTargeted("com.instagram.android", blockAll, "com.athulkrishna.anchor", runtimeExempt))
    }
}

package com.athulkrishna.anchor.domain

import kotlinx.serialization.Serializable

@Serializable
enum class OperatingMode {
    ALLOWLIST, // Block only selected apps
    BLOCKLIST  // Block all launchable user apps except exclusions
}

@Serializable
enum class InterventionType(val title: String, val subtitle: String) {
    BASIC_BREATH(
        "Basic Breath",
        "Guided 4s inhale / 4s exhale orb with custom phrase, attempt stats, and streak."
    ),
    MINIMAL_BREATH(
        "Minimal Breathing",
        "Distraction-free breathing bubble without text or statistics."
    ),
    MATH_PUZZLE(
        "Math Puzzle",
        "Solve an arithmetic challenge to break autopilot — regenerates on mistakes."
    ),
    INTENTION(
        "State Your Intention",
        "Declare why you are opening the app — mindless scrolling triggers a warning and math check."
    ),
    ALTERNATIVES(
        "Healthy Alternatives",
        "Curated offline activities to do instead, with a 5-second reflection delay."
    ),
    FUTURE_SELF(
        "Future Self Letter",
        "A personal letter from you in one year, with today's visit count and streak."
    )
}

@Serializable
enum class MathComplexity { EASY, MEDIUM, HARD }

@Serializable
enum class BypassMode { COOLDOWN, ONCE }

@Serializable
enum class FocusTimerMode { POMODORO, COUNTDOWN, STOPWATCH }

@Serializable
enum class FocusPhase { IDLE, FOCUS, SHORT_BREAK, LONG_BREAK }

@Serializable
data class ActiveFocusSession(
    val mode: FocusTimerMode = FocusTimerMode.POMODORO,
    val phase: FocusPhase = FocusPhase.IDLE,
    val isRunning: Boolean = false,
    val phaseEndEpochMs: Long = 0L,
    val remainingSecondsWhenPaused: Int = 0,
    val totalPhaseSeconds: Int = 0,
    val startedEpochMs: Long = 0L,
    val elapsedSecondsWhenPaused: Int = 0,
    val completedPomodoros: Int = 0,
    val label: String = "Deep Focus"
)

@Serializable
data class AppRule(
    val packageName: String,
    val appName: String = "",
    val enabled: Boolean = true,
    val interventionEnabled: Boolean? = null,
    val interventionTypeOverride: InterventionType? = null,
    val customDurationSeconds: Int? = null,
    val reInterventionEnabled: Boolean? = null,
    val reInterventionIntervalMinutes: Int? = null,
    val reInterventionType: InterventionType? = null,
    val dailyLimitMinutes: Int? = null,
    val blockReelsAndShorts: Boolean = true
)

@Serializable
data class FocusSchedule(
    val id: String,
    val name: String,
    val enabled: Boolean = true,
    val startHour: Int = 9,
    val startMinute: Int = 0,
    val endHour: Int = 17,
    val endMinute: Int = 0,
    /** Calendar.SUNDAY (1) .. Calendar.SATURDAY (7) -> stored as 0=Sun..6=Sat for parity with Anchor extension */
    val daysOfWeek: List<Int> = listOf(1, 2, 3, 4, 5),
    val strictLock: Boolean = false,
    val hardBlockApps: Boolean = false
)

@Serializable
data class AttemptRecord(
    val timestampMs: Long,
    val target: String,
    val targetLabel: String,
    val action: String, // "saved" | "opened"
    val intention: String? = null
)

@Serializable
data class FocusSessionRecord(
    val timestampMs: Long,
    val durationMinutes: Int,
    val mode: FocusTimerMode,
    val label: String = "Deep Focus",
    val completed: Boolean = true
)

@Serializable
data class BatchedNotification(
    val timestampMs: Long,
    val packageName: String,
    val title: String,
    val text: String
)

@Serializable
data class DiagnosticLogEntry(
    val timestampMs: Long,
    val level: String,
    val message: String,
    val context: String = ""
)

@Serializable
data class AnchorSettings(
    val masterEnabled: Boolean = true,
    val operatingMode: OperatingMode = OperatingMode.ALLOWLIST,
    val interventionEnabled: Boolean = true,
    val interventionType: InterventionType = InterventionType.BASIC_BREATH,
    val baseDurationSeconds: Int = 6,
    val breathPhrase: String = "Take a deep breath...",
    val mathComplexity: MathComplexity = MathComplexity.MEDIUM,
    val intentionWarningEnabled: Boolean = true,
    val healthyAlternatives: List<String> = listOf(
        "Read 2 pages of a book",
        "Drink a full glass of water",
        "Stretch and rest your eyes for 30 seconds",
        "Take a short 5-minute walk"
    ),
    val bypassMode: BypassMode = BypassMode.COOLDOWN,
    val defaultBypassMinutes: Int = 5,
    val reInterventionEnabled: Boolean = true,
    val reInterventionIntervalMinutes: Int = 10,
    val reInterventionType: InterventionType? = null, // null = same as global
    val hapticsEnabled: Boolean = true,
    val liveCountdownNotification: Boolean = true,
    // Reels & Shorts Blocker (Anchor + Regain + one sec parity)
    val reelsBlockingEnabled: Boolean = true,
    val blockInstagramReels: Boolean = true,
    val blockYoutubeShorts: Boolean = true,
    val blockSnapchatSpotlight: Boolean = true,
    val blockFacebookReels: Boolean = true,
    val blockTikTok: Boolean = true,
    val reelsHardBlock: Boolean = true, // true = immediately press Back; false = allow up to reelsWatchLimit
    val reelsWatchLimit: Int = 5,
    // Website & Adult Blocker (one sec + Regain parity)
    val websiteBlockerEnabled: Boolean = true,
    val blockAdultWebsites: Boolean = true,
    val adultBlockLocked: Boolean = false,
    val blockedDomains: List<String> = listOf(
        "instagram.com",
        "tiktok.com",
        "reddit.com",
        "x.com",
        "twitter.com",
        "facebook.com"
    ),
    // Study Modes (Regain parity)
    val youtubeStudyModeEnabled: Boolean = false,
    val youtubeStudyAllowKeywords: List<String> = listOf(
        "lecture", "tutorial", "course", "exam", "psc", "ssc", "math", "physics", "history", "coding"
    ),
    val browserStudyModeEnabled: Boolean = false,
    val browserStudyAllowDomains: List<String> = listOf(
        "wikipedia.org",
        "github.com",
        "stackoverflow.com",
        "developer.android.com",
        "khanacademy.org",
        "scholar.google.com"
    ),
    // Block Protection / Anti-Bypass (Regain parity)
    val uninstallProtectionEnabled: Boolean = false,
    val splitScreenProtectionEnabled: Boolean = true,
    // Focus Timer defaults (Regain parity)
    val pomodoroFocusMinutes: Int = 25,
    val pomodoroShortBreakMinutes: Int = 5,
    val pomodoroLongBreakMinutes: Int = 15,
    val pomodoroCyclesBeforeLongBreak: Int = 4,
    val focusStrictMode: Boolean = true,
    // Escalating Friction, Shared Daily Pool & Open Cap (ScreenZen + Mindova parity)
    val escalatingDelayEnabled: Boolean = false,
    val escalatingStepSeconds: Int = 5,
    val escalatingMaxSeconds: Int = 60,
    val sharedDailyPoolMinutes: Int = 0, // 0 = unlimited
    val dailyOpenCap: Int = 0, // 0 = unlimited
    val productiveSwapPackage: String = "",
    // Notification Batching & Physical NFC/QR Unlock (AppBlock + Brick parity)
    val silenceBlockedNotifications: Boolean = true,
    val nfcQrUnlockEnabled: Boolean = false,
    val registeredUnlockToken: String = "",
    // Rules & Schedules
    val appRules: List<AppRule> = emptyList(),
    val schedules: List<FocusSchedule> = listOf(
        FocusSchedule(
            id = "default_study",
            name = "Deep Study",
            enabled = false,
            startHour = 9,
            startMinute = 0,
            endHour = 12,
            endMinute = 30,
            daysOfWeek = listOf(1, 2, 3, 4, 5, 6),
            strictLock = false,
            hardBlockApps = false
        ),
        FocusSchedule(
            id = "default_sleep",
            name = "Bedtime Wind-down",
            enabled = false,
            startHour = 22,
            startMinute = 30,
            endHour = 7,
            endMinute = 0,
            daysOfWeek = listOf(0, 1, 2, 3, 4, 5, 6),
            strictLock = false,
            hardBlockApps = true
        )
    )
)

data class MathProblem(
    val question: String,
    val answer: String
)

data class TimeEquivalents(
    val bookPages: Int,
    val walkMeters: Int,
    val languageWords: Int,
    val pushups: Int
)

data class SavingsSummary(
    val totalSavedCount: Int,
    val totalOpenedCount: Int,
    val totalSavedMinutes: Int,
    val last24hSavedCount: Int,
    val last24hSavedMinutes: Int,
    val annualizedPrevented: Int,
    val annualizedSavedMinutes: Int,
    val savedStreakDays: Int
)

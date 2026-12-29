package com.athulkrishna.anchor.domain

/**
 * Pure state machine for Regain-parity Focus Timer (Pomodoro, Countdown, Stopwatch).
 */
data class FocusTimerState(
    val mode: FocusTimerMode = FocusTimerMode.POMODORO,
    val phase: FocusPhase = FocusPhase.IDLE,
    val isRunning: Boolean = false,
    val remainingSeconds: Int = 25 * 60,
    val totalPhaseSeconds: Int = 25 * 60,
    val elapsedSeconds: Int = 0,
    val completedPomodoros: Int = 0,
    val label: String = "Deep Focus"
) {
    val progress: Float
        get() = when {
            mode == FocusTimerMode.STOPWATCH -> ((elapsedSeconds % 60) / 60f)
            totalPhaseSeconds <= 0 -> 0f
            else -> (1f - (remainingSeconds.toFloat() / totalPhaseSeconds.toFloat())).coerceIn(0f, 1f)
        }
}

object FocusTimerEngine {

    fun start(
        mode: FocusTimerMode,
        focusMinutes: Int,
        label: String = "Deep Focus"
    ): FocusTimerState {
        val safeMins = focusMinutes.coerceIn(1, 240)
        return when (mode) {
            FocusTimerMode.POMODORO, FocusTimerMode.COUNTDOWN -> FocusTimerState(
                mode = mode,
                phase = FocusPhase.FOCUS,
                isRunning = true,
                remainingSeconds = safeMins * 60,
                totalPhaseSeconds = safeMins * 60,
                elapsedSeconds = 0,
                completedPomodoros = 0,
                label = label
            )
            FocusTimerMode.STOPWATCH -> FocusTimerState(
                mode = mode,
                phase = FocusPhase.FOCUS,
                isRunning = true,
                remainingSeconds = 0,
                totalPhaseSeconds = 0,
                elapsedSeconds = 0,
                completedPomodoros = 0,
                label = label
            )
        }
    }

    /**
     * Advances the timer by 1 second. Returns Pair(newState, completedFocusMinutesOrNull).
     */
    fun tick(
        state: FocusTimerState,
        focusMinutes: Int,
        shortBreakMinutes: Int,
        longBreakMinutes: Int,
        cyclesBeforeLongBreak: Int
    ): Pair<FocusTimerState, Int?> {
        if (!state.isRunning || state.phase == FocusPhase.IDLE) return state to null

        if (state.mode == FocusTimerMode.STOPWATCH) {
            return state.copy(elapsedSeconds = state.elapsedSeconds + 1) to null
        }

        val nextRemaining = state.remainingSeconds - 1
        if (nextRemaining > 0) {
            return state.copy(
                remainingSeconds = nextRemaining,
                elapsedSeconds = state.elapsedSeconds + 1
            ) to null
        }

        // Phase finished
        return when (state.mode) {
            FocusTimerMode.COUNTDOWN -> {
                val mins = (state.totalPhaseSeconds / 60).coerceAtLeast(1)
                state.copy(
                    phase = FocusPhase.IDLE,
                    isRunning = false,
                    remainingSeconds = 0
                ) to mins
            }
            FocusTimerMode.POMODORO -> {
                if (state.phase == FocusPhase.FOCUS) {
                    val newCompleted = state.completedPomodoros + 1
                    val isLong = newCompleted % cyclesBeforeLongBreak.coerceAtLeast(1) == 0
                    val breakMins = (if (isLong) longBreakMinutes else shortBreakMinutes).coerceIn(1, 60)
                    val completedFocusMins = (state.totalPhaseSeconds / 60).coerceAtLeast(1)
                    state.copy(
                        phase = if (isLong) FocusPhase.LONG_BREAK else FocusPhase.SHORT_BREAK,
                        remainingSeconds = breakMins * 60,
                        totalPhaseSeconds = breakMins * 60,
                        completedPomodoros = newCompleted
                    ) to completedFocusMins
                } else {
                    val nextFocus = focusMinutes.coerceIn(1, 240)
                    state.copy(
                        phase = FocusPhase.FOCUS,
                        remainingSeconds = nextFocus * 60,
                        totalPhaseSeconds = nextFocus * 60
                    ) to null
                }
            }
            FocusTimerMode.STOPWATCH -> state to null
        }
    }
}

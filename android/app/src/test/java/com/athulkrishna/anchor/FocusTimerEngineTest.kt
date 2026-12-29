package com.athulkrishna.anchor

import com.athulkrishna.anchor.domain.FocusPhase
import com.athulkrishna.anchor.domain.FocusTimerEngine
import com.athulkrishna.anchor.domain.FocusTimerMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusTimerEngineTest {

    @Test
    fun pomodoro_transitionsFocusToShortBreakAndLongBreak() {
        var state = FocusTimerEngine.start(FocusTimerMode.POMODORO, focusMinutes = 1, label = "PSC Prep")
        assertEquals(FocusPhase.FOCUS, state.phase)
        assertEquals(60, state.remainingSeconds)

        var completedMins: Int? = null
        repeat(60) {
            val (next, mins) = FocusTimerEngine.tick(state, 1, 1, 5, cyclesBeforeLongBreak = 2)
            state = next
            if (mins != null) completedMins = mins
        }
        assertEquals(1, completedMins)
        assertEquals(FocusPhase.SHORT_BREAK, state.phase)
        assertEquals(1, state.completedPomodoros)

        // Finish short break -> back to focus
        repeat(60) {
            state = FocusTimerEngine.tick(state, 1, 1, 5, cyclesBeforeLongBreak = 2).first
        }
        assertEquals(FocusPhase.FOCUS, state.phase)

        // Finish 2nd focus -> long break (5m = 300s)
        repeat(60) {
            state = FocusTimerEngine.tick(state, 1, 1, 5, cyclesBeforeLongBreak = 2).first
        }
        assertEquals(FocusPhase.LONG_BREAK, state.phase)
        assertEquals(300, state.remainingSeconds)
        assertEquals(2, state.completedPomodoros)
    }

    @Test
    fun countdown_completesAndStops() {
        var state = FocusTimerEngine.start(FocusTimerMode.COUNTDOWN, focusMinutes = 1)
        var completed: Int? = null
        repeat(60) {
            val (next, mins) = FocusTimerEngine.tick(state, 1, 5, 15, 4)
            state = next
            if (mins != null) completed = mins
        }
        assertEquals(1, completed)
        assertEquals(FocusPhase.IDLE, state.phase)
        assertFalse(state.isRunning)
    }

    @Test
    fun stopwatch_incrementsElapsedSeconds() {
        var state = FocusTimerEngine.start(FocusTimerMode.STOPWATCH, focusMinutes = 25)
        repeat(90) {
            val (next, mins) = FocusTimerEngine.tick(state, 25, 5, 15, 4)
            assertNull(mins)
            state = next
        }
        assertTrue(state.isRunning)
        assertEquals(90, state.elapsedSeconds)
    }
}

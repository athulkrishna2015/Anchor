package com.athulkrishna.anchor.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.athulkrishna.anchor.AnchorApplication
import com.athulkrishna.anchor.MainActivity
import com.athulkrishna.anchor.domain.FocusPhase
import com.athulkrishna.anchor.domain.FocusSessionRecord
import com.athulkrishna.anchor.domain.FocusTimerMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Foreground service that keeps Focus Sessions ticking and visible even if Anchor is
 * swiped away from Recents, and guarantees strict focus locks expire cleanly on time.
 */
class FocusTimerService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var tickerJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannel()
        val repo = (application as? AnchorApplication)?.repository
        val session = repo?.activeFocusSession?.value
        // startForegroundService() contract: startForeground() must be called
        // promptly on every start, even if the session already expired or was
        // cleared while the process was dead - otherwise Android crashes the
        // app with RemoteServiceException.
        startForeground(
            NOTIF_ID,
            buildNotification(
                session?.label ?: "Deep Focus",
                session?.phase ?: FocusPhase.FOCUS,
                0,
                isStopwatch = session?.mode == FocusTimerMode.STOPWATCH
            )
        )
        when (intent?.action) {
            ACTION_STOP -> {
                tickerJob?.cancel()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                if (session == null || !session.isRunning) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return START_NOT_STICKY
                }
                startTicker()
            }
        }
        return START_STICKY
    }

    private fun startTicker() {
        tickerJob?.cancel()
        val repo = (application as AnchorApplication).repository
        tickerJob = scope.launch {
            while (true) {
                val session = repo.activeFocusSession.value
                if (session == null || !session.isRunning) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    break
                }

                val now = System.currentTimeMillis()
                val nm = getSystemService(NotificationManager::class.java)

                if (session.mode == FocusTimerMode.STOPWATCH) {
                    val elapsed = session.elapsedSecondsWhenPaused +
                        ((now - session.startedEpochMs) / 1000L).toInt().coerceAtLeast(0)
                    nm?.notify(NOTIF_ID, buildNotification(session.label, session.phase, elapsed, isStopwatch = true))
                } else {
                    val remaining = ((session.phaseEndEpochMs - now + 999L) / 1000L).toInt().coerceAtLeast(0)
                    if (remaining > 0) {
                        nm?.notify(NOTIF_ID, buildNotification(session.label, session.phase, remaining, isStopwatch = false))
                    } else {
                        val settings = repo.settings.value
                        when (session.mode) {
                            FocusTimerMode.COUNTDOWN -> {
                                val mins = (session.totalPhaseSeconds / 60).coerceAtLeast(1)
                                repo.recordFocusSession(
                                    FocusSessionRecord(
                                        timestampMs = now,
                                        durationMinutes = mins,
                                        mode = FocusTimerMode.COUNTDOWN,
                                        label = session.label,
                                        completed = true
                                    )
                                )
                                repo.clearActiveFocusSession()
                                stopForeground(STOP_FOREGROUND_REMOVE)
                                stopSelf()
                                break
                            }
                            FocusTimerMode.POMODORO -> {
                                if (session.phase == FocusPhase.FOCUS) {
                                    val newCompleted = session.completedPomodoros + 1
                                    val isLong = newCompleted % settings.pomodoroCyclesBeforeLongBreak.coerceAtLeast(1) == 0
                                    val breakMins = (if (isLong) settings.pomodoroLongBreakMinutes else settings.pomodoroShortBreakMinutes).coerceIn(1, 60)
                                    val completedFocusMins = (session.totalPhaseSeconds / 60).coerceAtLeast(1)
                                    repo.recordFocusSession(
                                        FocusSessionRecord(
                                            timestampMs = now,
                                            durationMinutes = completedFocusMins,
                                            mode = FocusTimerMode.POMODORO,
                                            label = session.label,
                                            completed = true
                                        )
                                    )
                                    repo.saveActiveFocusSession(
                                        session.copy(
                                            phase = if (isLong) FocusPhase.LONG_BREAK else FocusPhase.SHORT_BREAK,
                                            phaseEndEpochMs = now + breakMins * 60_000L,
                                            remainingSecondsWhenPaused = breakMins * 60,
                                            totalPhaseSeconds = breakMins * 60,
                                            completedPomodoros = newCompleted
                                        )
                                    )
                                } else {
                                    val nextFocusMins = settings.pomodoroFocusMinutes.coerceIn(1, 240)
                                    repo.saveActiveFocusSession(
                                        session.copy(
                                            phase = FocusPhase.FOCUS,
                                            phaseEndEpochMs = now + nextFocusMins * 60_000L,
                                            remainingSecondsWhenPaused = nextFocusMins * 60,
                                            totalPhaseSeconds = nextFocusMins * 60
                                        )
                                    )
                                }
                            }
                            FocusTimerMode.STOPWATCH -> Unit
                        }
                    }
                }
                delay(1000L)
            }
        }
    }

    private fun buildNotification(label: String, phase: FocusPhase, seconds: Int, isStopwatch: Boolean): Notification {
        val mins = seconds / 60
        val secs = seconds % 60
        val timeText = String.format("%02d:%02d", mins, secs)
        val phaseTitle = when (phase) {
            FocusPhase.FOCUS -> label.ifBlank { "Deep Focus" }
            FocusPhase.SHORT_BREAK -> "Short Break"
            FocusPhase.LONG_BREAK -> "Long Break"
            FocusPhase.IDLE -> "Focus"
        }
        val body = if (isStopwatch) "Elapsed: $timeText" else "$timeText remaining"
        val openPending = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Anchor • $phaseTitle")
            .setContentText(body)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPending)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Anchor Focus Timer",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows active Focus Session countdown and keeps strict locks on schedule."
            }
            nm?.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        tickerJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "anchor_focus_timer"
        const val NOTIF_ID = 4042
        const val ACTION_START = "com.athulkrishna.anchor.FOCUS_START"
        const val ACTION_STOP = "com.athulkrishna.anchor.FOCUS_STOP"

        fun start(context: Context) {
            val intent = Intent(context, FocusTimerService::class.java).apply {
                action = ACTION_START
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, FocusTimerService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.stopService(intent) }
        }
    }
}

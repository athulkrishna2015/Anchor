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
import com.athulkrishna.anchor.ui.intervention.InterventionActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Foreground service implementing one sec's "Don't Get Lost" live countdown notification
 * and timed Re-Intervention trigger ("Do you still need Instagram?").
 */
class ReInterventionService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var countdownJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannel()
        when (intent?.action) {
            ACTION_START_COUNTDOWN -> {
                val pkg = intent.getStringExtra(EXTRA_PACKAGE) ?: return START_NOT_STICKY
                val label = intent.getStringExtra(EXTRA_APP_LABEL) ?: pkg
                val minutes = intent.getIntExtra(EXTRA_MINUTES, 5).coerceIn(1, 1440)
                startForeground(NOTIF_ID, buildNotification(label, minutes * 60))
                startCountdown(pkg, label, minutes)
            }
            ACTION_STOP -> {
                countdownJob?.cancel()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun startCountdown(packageName: String, appLabel: String, grantedMinutes: Int) {
        countdownJob?.cancel()
        val repo = (application as AnchorApplication).repository
        val totalSeconds = grantedMinutes * 60
        countdownJob = scope.launch {
            var remaining = totalSeconds
            while (remaining > 0) {
                if (repo.settings.value.liveCountdownNotification) {
                    val nm = getSystemService(NotificationManager::class.java)
                    nm?.notify(NOTIF_ID, buildNotification(appLabel, remaining))
                }
                delay(1000L)
                remaining--
            }

            // Compute elapsed minutes BEFORE clearing bypass/visit start time
            val visitStart = repo.getVisitStartedAt(packageName)
            val elapsedMinutes = visitStart?.let {
                ((System.currentTimeMillis() - it) / 60_000L).toInt().coerceAtLeast(1)
            } ?: grantedMinutes.coerceAtLeast(1)

            repo.clearBypass(packageName)

            // Only show the re-intervention prompt if the user is still inside the targeted app
            val foregroundPkg = repo.currentForegroundPackage
            if (foregroundPkg == packageName) {
                repo.addLog("reintervention", "timer.expired", "$appLabel (${elapsedMinutes}m)")
                val overlayIntent = Intent(this@ReInterventionService, InterventionActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    putExtra(InterventionActivity.EXTRA_PACKAGE_NAME, packageName)
                    putExtra(InterventionActivity.EXTRA_APP_LABEL, appLabel)
                    putExtra(InterventionActivity.EXTRA_IS_REINTERVENTION, true)
                    putExtra(InterventionActivity.EXTRA_ELAPSED_MINUTES, elapsedMinutes)
                }
                startActivity(overlayIntent)
            } else {
                repo.addLog("reintervention", "timer.expired.background", "$appLabel (fg=$foregroundPkg)")
            }

            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun buildNotification(appLabel: String, remainingSeconds: Int): Notification {
        val mins = remainingSeconds / 60
        val secs = remainingSeconds % 60
        val timeText = String.format("%02d:%02d", mins, secs)
        val openPending = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Anchor • Don't Get Lost on $appLabel")
            .setContentText("Mindful check-in in $timeText")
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
                "Anchor Live Check-In Timer",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows remaining mindful visit time before Anchor checks back in."
            }
            nm?.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        countdownJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "anchor_live_timer"
        const val NOTIF_ID = 4041
        const val ACTION_START_COUNTDOWN = "com.athulkrishna.anchor.START_COUNTDOWN"
        const val ACTION_STOP = "com.athulkrishna.anchor.STOP_COUNTDOWN"
        const val EXTRA_PACKAGE = "extra_pkg"
        const val EXTRA_APP_LABEL = "extra_label"
        const val EXTRA_MINUTES = "extra_minutes"

        fun startCountdown(context: Context, packageName: String, appLabel: String, minutes: Int) {
            val intent = Intent(context, ReInterventionService::class.java).apply {
                action = ACTION_START_COUNTDOWN
                putExtra(EXTRA_PACKAGE, packageName)
                putExtra(EXTRA_APP_LABEL, appLabel)
                putExtra(EXTRA_MINUTES, minutes)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}

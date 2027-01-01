package com.athulkrishna.anchor.service

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.athulkrishna.anchor.AnchorApplication
import com.athulkrishna.anchor.data.SystemPackageResolver
import com.athulkrishna.anchor.domain.AnchorEngine
import com.athulkrishna.anchor.domain.BatchedNotification

/**
 * Silences and batches notifications from distracting apps while a Focus Session
 * or Strict Schedule is active (inspired by AppBlock & Stay Focused).
 */
class AnchorNotificationListenerService : NotificationListenerService() {

    private var systemExemptPackages: Set<String> = emptySet()

    override fun onListenerConnected() {
        super.onListenerConnected()
        systemExemptPackages = SystemPackageResolver.resolveExemptPackages(this)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        if (sbn.isOngoing) return
        // Group summaries duplicate the individual notifications in the digest.
        if ((sbn.notification?.flags ?: 0) and Notification.FLAG_GROUP_SUMMARY != 0) return
        val pkg = sbn.packageName ?: return
        val app = application as? AnchorApplication ?: return
        val repo = app.repository
        val settings = repo.settings.value
        if (!settings.masterEnabled || !settings.silenceBlockedNotifications) return

        val nowMs = System.currentTimeMillis()
        val isFocusRunning = repo.isFocusRunning(nowMs)
        val strictOrFocus = isFocusRunning || AnchorEngine.isStrictLockActive(settings, nowMs, isFocusRunning)
        if (!strictOrFocus) return

        if (systemExemptPackages.isEmpty()) {
            systemExemptPackages = SystemPackageResolver.resolveExemptPackages(this)
        }
        if (!AnchorEngine.isAppTargeted(pkg, settings, packageName, systemExemptPackages)) return

        val extras = sbn.notification?.extras
        val appLabel = runCatching {
            val info = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(info).toString()
        }.getOrDefault(pkg)
        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            ?: extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()

        cancelNotification(sbn.key)
        repo.recordBatchedNotification(
            BatchedNotification(
                timestampMs = nowMs,
                packageName = pkg,
                title = if (title.isNotBlank()) "$appLabel — $title" else appLabel,
                text = text
            )
        )
    }
}

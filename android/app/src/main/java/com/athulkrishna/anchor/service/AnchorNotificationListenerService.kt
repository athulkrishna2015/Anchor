package com.athulkrishna.anchor.service

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.athulkrishna.anchor.AnchorApplication
import com.athulkrishna.anchor.domain.AnchorEngine
import com.athulkrishna.anchor.domain.BatchedNotification

/**
 * Silences and batches notifications from distracting apps while a Focus Session
 * or Strict Schedule is active (inspired by AppBlock & Stay Focused).
 */
class AnchorNotificationListenerService : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        val pkg = sbn.packageName ?: return
        val app = application as? AnchorApplication ?: return
        val repo = app.repository
        val settings = repo.settings.value
        if (!settings.masterEnabled || !settings.silenceBlockedNotifications) return

        val nowMs = System.currentTimeMillis()
        val isFocusRunning = repo.isFocusRunning()
        val strictOrFocus = isFocusRunning || AnchorEngine.isStrictLockActive(settings, nowMs, isFocusRunning)
        if (!strictOrFocus) return

        if (!AnchorEngine.isAppTargeted(pkg, settings, packageName)) return

        val extras = sbn.notification?.extras
        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()

        cancelNotification(sbn.key)
        repo.recordBatchedNotification(
            BatchedNotification(
                timestampMs = nowMs,
                packageName = pkg,
                title = title.ifBlank { pkg },
                text = text
            )
        )
    }
}

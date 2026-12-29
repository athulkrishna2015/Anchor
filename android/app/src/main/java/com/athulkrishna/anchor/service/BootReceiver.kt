package com.athulkrishna.anchor.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.athulkrishna.anchor.AnchorApplication

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED) {
            val app = context.applicationContext as? AnchorApplication
            app?.repository?.addLog("system", "boot.completed", "Anchor initialized after reboot")
        }
    }
}

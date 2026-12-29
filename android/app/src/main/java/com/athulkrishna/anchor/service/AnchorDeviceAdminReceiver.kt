package com.athulkrishna.anchor.service

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent

/**
 * Optional Device Admin receiver (inspired by Stay Focused) to prevent accidental
 * uninstallation of Anchor during active Strict Mode or Focus Sessions.
 */
class AnchorDeviceAdminReceiver : DeviceAdminReceiver() {
    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        return "Disabling Anchor Device Admin removes uninstall protection during active Focus Sessions."
    }
}

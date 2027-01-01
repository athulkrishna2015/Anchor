package com.athulkrishna.anchor.data

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.telecom.TelecomManager
import android.view.inputmethod.InputMethodManager

/**
 * Dynamically resolves critical system packages (launchers, dialers, keyboards, Settings)
 * so "Block All Except Exclusions" and Strict Focus sessions never lock the user out
 * of Home, phone calls, typing, or system Settings.
 */
object SystemPackageResolver {

    fun resolveExemptPackages(context: Context): Set<String> {
        val exempt = mutableSetOf<String>()
        val pm = context.packageManager

        // Home launchers
        runCatching {
            val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            pm.queryIntentActivities(homeIntent, 0).forEach { info ->
                info.activityInfo?.packageName?.takeIf { it.isNotBlank() }?.let(exempt::add)
            }
        }

        // Dialer / Phone apps
        runCatching {
            val dialIntent = Intent(Intent.ACTION_DIAL)
            pm.queryIntentActivities(dialIntent, 0).forEach { info ->
                info.activityInfo?.packageName?.takeIf { it.isNotBlank() }?.let(exempt::add)
            }
        }
        runCatching {
            val telecom = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
            telecom?.defaultDialerPackage?.takeIf { it.isNotBlank() }?.let(exempt::add)
        }

        // Enabled keyboards (IMEs)
        runCatching {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.enabledInputMethodList?.forEach { imi ->
                imi.packageName?.takeIf { it.isNotBlank() }?.let(exempt::add)
            }
        }

        // Settings app
        runCatching {
            pm.resolveActivity(Intent(Settings.ACTION_SETTINGS), 0)
                ?.activityInfo?.packageName?.takeIf { it.isNotBlank() }?.let(exempt::add)
        }

        return exempt
    }

    fun resolveSettingsPackage(context: Context): String {
        return runCatching {
            context.packageManager
                .resolveActivity(Intent(Settings.ACTION_SETTINGS), 0)
                ?.activityInfo?.packageName
                ?.takeIf { it.isNotBlank() }
        }.getOrNull() ?: "com.android.settings"
    }
}

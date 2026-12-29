package com.athulkrishna.anchor.data

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import java.util.Calendar

data class InstalledAppInfo(
    val packageName: String,
    val label: String,
    val todayUsageMinutes: Int = 0
)

data class ScreenTimeInsights(
    val totalTodayMinutes: Int,
    val distractedTodayMinutes: Int,
    val productiveTodayMinutes: Int,
    val perAppMinutes: Map<String, Int>
)

object UsageStatsHelper {

    fun hasUsageStatsPermission(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun queryTodayUsageByPackage(context: Context): Map<String, Int> {
        if (!hasUsageStatsPermission(context)) return emptyMap()
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return emptyMap()
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val start = cal.timeInMillis
        val end = System.currentTimeMillis()
        val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, start, end) ?: return emptyMap()
        val totals = HashMap<String, Long>()
        for (item in stats) {
            if (item.totalTimeInForeground > 0L) {
                totals[item.packageName] = (totals[item.packageName] ?: 0L) + item.totalTimeInForeground
            }
        }
        return totals.mapValues { (_, ms) -> (ms / 60_000L).toInt() }
    }

    fun computeScreenTimeInsights(
        context: Context,
        distractingPackages: Set<String>
    ): ScreenTimeInsights {
        val perApp = queryTodayUsageByPackage(context)
        val total = perApp.values.sum()
        val distracted = perApp.filterKeys { it in distractingPackages }.values.sum()
        val productive = (total - distracted).coerceAtLeast(0)
        return ScreenTimeInsights(
            totalTodayMinutes = total,
            distractedTodayMinutes = distracted,
            productiveTodayMinutes = productive,
            perAppMinutes = perApp
        )
    }

    fun getLaunchableApps(context: Context): List<InstalledAppInfo> {
        val pm = context.packageManager
        val usage = queryTodayUsageByPackage(context)
        val apps = pm.getInstalledApplications(PackageManager.GET_META_DATA)
        return apps
            .filter { info ->
                info.packageName != context.packageName &&
                    pm.getLaunchIntentForPackage(info.packageName) != null &&
                    (info.flags and ApplicationInfo.FLAG_SYSTEM == 0 ||
                        info.packageName in POPULAR_SYSTEM_APPS)
            }
            .map { info ->
                InstalledAppInfo(
                    packageName = info.packageName,
                    label = pm.getApplicationLabel(info).toString(),
                    todayUsageMinutes = usage[info.packageName] ?: 0
                )
            }
            .sortedBy { it.label.lowercase() }
    }

    private val POPULAR_SYSTEM_APPS = setOf(
        "com.google.android.youtube",
        "com.android.chrome",
        "com.facebook.katana",
        "com.instagram.android"
    )
}

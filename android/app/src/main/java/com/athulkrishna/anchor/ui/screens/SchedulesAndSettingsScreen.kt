package com.athulkrishna.anchor.ui.screens

import android.app.TimePickerDialog
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.athulkrishna.anchor.domain.OperatingMode
import com.athulkrishna.anchor.service.AnchorDeviceAdminReceiver
import com.athulkrishna.anchor.ui.MainViewModel
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SchedulesAndSettingsScreen(viewModel: MainViewModel) {
    val settings by viewModel.settings.collectAsState()
    val logs by viewModel.logs.collectAsState()
    val batchedNotifications by viewModel.batchedNotifications.collectAsState()
    val context = LocalContext.current
    val strictLocked = viewModel.isStrictLockedNow()
    val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    val digestFmt = SimpleDateFormat("HH:mm", Locale.getDefault())

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Focus Schedules (with overnight, strict lock & editable times)
        item {
            Text("Repeating Focus Schedules", style = MaterialTheme.typography.titleLarge)
        }

        items(settings.schedules, key = { it.id }) { sched ->
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(sched.name, style = MaterialTheme.typography.titleMedium)
                            val range = String.format(
                                "%02d:%02d – %02d:%02d",
                                sched.startHour, sched.startMinute, sched.endHour, sched.endMinute
                            )
                            Text(
                                text = "$range • ${if (sched.hardBlockApps) "Hard Block" else "Mindful Pause"}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = sched.enabled,
                            enabled = !strictLocked,
                            onCheckedChange = { enabled -> viewModel.upsertSchedule(sched.copy(enabled = enabled)) }
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            enabled = !strictLocked,
                            onClick = {
                                TimePickerDialog(
                                    context,
                                    { _, h, m -> viewModel.upsertSchedule(sched.copy(startHour = h, startMinute = m)) },
                                    sched.startHour,
                                    sched.startMinute,
                                    true
                                ).show()
                            }
                        ) {
                            Text(String.format("Start %02d:%02d", sched.startHour, sched.startMinute))
                        }
                        OutlinedButton(
                            enabled = !strictLocked,
                            onClick = {
                                TimePickerDialog(
                                    context,
                                    { _, h, m -> viewModel.upsertSchedule(sched.copy(endHour = h, endMinute = m)) },
                                    sched.endHour,
                                    sched.endMinute,
                                    true
                                ).show()
                            }
                        ) {
                            Text(String.format("End %02d:%02d", sched.endHour, sched.endMinute))
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = sched.strictLock,
                            enabled = !strictLocked,
                            onClick = { viewModel.upsertSchedule(sched.copy(strictLock = !sched.strictLock)) },
                            label = { Text("Strict Lock") }
                        )
                        FilterChip(
                            selected = sched.hardBlockApps,
                            enabled = !strictLocked,
                            onClick = { viewModel.upsertSchedule(sched.copy(hardBlockApps = !sched.hardBlockApps)) },
                            label = { Text("Hard Block Apps") }
                        )
                    }
                }
            }
        }

        // Operating Mode & Block Protection (Regain parity)
        item {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Operating Mode & Anti-Bypass Protection", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OperatingMode.entries.forEach { mode ->
                            FilterChip(
                                selected = settings.operatingMode == mode,
                                enabled = !strictLocked,
                                onClick = { viewModel.updateSettingsIfUnlocked { it.copy(operatingMode = mode) } },
                                label = { Text(if (mode == OperatingMode.ALLOWLIST) "Selected Apps Only" else "Block All Except Exclusions") }
                            )
                        }
                    }
                    ToggleSettingRow(
                        title = "Uninstall & Settings Protection",
                        subtitle = "Block Settings tamper screens (Uninstall / Force Stop / Accessibility Off) while protected",
                        checked = settings.uninstallProtectionEnabled,
                        enabled = !strictLocked,
                        onCheckedChange = { v -> viewModel.updateSettingsIfUnlocked { it.copy(uninstallProtectionEnabled = v) } }
                    )
                }
            }
        }

        // Escalating Delay, Shared Daily Pool & Open Cap (ScreenZen + Mindova parity)
        item {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Escalating Friction & Shared Pool", style = MaterialTheme.typography.titleMedium)
                    ToggleSettingRow(
                        title = "Escalating Delay",
                        subtitle = "+${settings.escalatingStepSeconds}s per open today (up to ${settings.escalatingMaxSeconds}s)",
                        checked = settings.escalatingDelayEnabled,
                        enabled = !strictLocked,
                        onCheckedChange = { v -> viewModel.updateSettingsIfUnlocked { it.copy(escalatingDelayEnabled = v) } }
                    )
                    Text(
                        text = "Shared Daily Distraction Pool: ${if (settings.sharedDailyPoolMinutes == 0) "Unlimited" else "${settings.sharedDailyPoolMinutes} min"}",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0, 30, 45, 60, 90).forEach { mins ->
                            FilterChip(
                                selected = settings.sharedDailyPoolMinutes == mins,
                                enabled = !strictLocked,
                                onClick = { viewModel.updateSettingsIfUnlocked { it.copy(sharedDailyPoolMinutes = mins) } },
                                label = { Text(if (mins == 0) "Off" else "${mins}m") }
                            )
                        }
                    }
                    Text(
                        text = "Daily Open-Count Cap: ${if (settings.dailyOpenCap == 0) "Unlimited" else "${settings.dailyOpenCap} opens/day"}",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0, 5, 10, 15, 25).forEach { cap ->
                            FilterChip(
                                selected = settings.dailyOpenCap == cap,
                                enabled = !strictLocked,
                                onClick = { viewModel.updateSettingsIfUnlocked { it.copy(dailyOpenCap = cap) } },
                                label = { Text(if (cap == 0) "Off" else "$cap") }
                            )
                        }
                    }
                }
            }
        }

        // Notification Silencing Digest & Device Admin Lock
        item {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Notification Silencing & Uninstall Lock", style = MaterialTheme.typography.titleMedium)
                    ToggleSettingRow(
                        title = "Silence & Batch Blocked Notifications",
                        subtitle = "Suppress distracting alerts during Focus/Strict sessions (${batchedNotifications.size} in digest)",
                        checked = settings.silenceBlockedNotifications,
                        enabled = !strictLocked,
                        onCheckedChange = { v -> viewModel.updateSettingsIfUnlocked { it.copy(silenceBlockedNotifications = v) } }
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        }) {
                            Text("Notification Access")
                        }
                        if (batchedNotifications.isNotEmpty()) {
                            OutlinedButton(onClick = { viewModel.repository.clearBatchedNotifications() }) {
                                Text("Clear Digest")
                            }
                        }
                    }
                    if (batchedNotifications.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Silenced Notification Digest",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            batchedNotifications.takeLast(20).reversed().forEach { item ->
                                Column(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                                    Text(
                                        text = "[${digestFmt.format(Date(item.timestampMs))}] ${item.title}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    if (item.text.isNotBlank()) {
                                        Text(
                                            text = item.text,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                    OutlinedButton(onClick = {
                        val adminComponent = ComponentName(context, AnchorDeviceAdminReceiver::class.java)
                        val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                            putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent)
                            putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "Protects Anchor from accidental uninstallation during Strict Focus sessions.")
                        }
                        context.startActivity(intent)
                    }) {
                        Text("Enable Device Admin Uninstall Lock")
                    }
                }
            }
        }

        // Local Diagnostic Logs (Anchor v4.0.4 parity)
        item {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Local Diagnostic Logs (${logs.size}/300)", style = MaterialTheme.typography.titleMedium)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(onClick = {
                            val clipboard = context.getSystemService(ClipboardManager::class.java)
                            clipboard?.setPrimaryClip(
                                ClipData.newPlainText("Anchor diagnostic logs", viewModel.repository.exportLogsJson())
                            )
                            Toast.makeText(context, "Copied ${logs.size} log entries", Toast.LENGTH_SHORT).show()
                        }) {
                            Text("Copy")
                        }
                        OutlinedButton(onClick = {
                            val json = viewModel.repository.exportLogsJson()
                            val dir = context.getExternalFilesDir(null) ?: context.filesDir
                            val file = File(dir, "anchor-logs.json")
                            runCatching { file.writeText(json) }
                            Toast.makeText(context, "Exported to ${file.absolutePath}", Toast.LENGTH_LONG).show()
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "Anchor diagnostic logs")
                                putExtra(Intent.EXTRA_TEXT, json)
                            }
                            runCatching { context.startActivity(Intent.createChooser(send, "Export Anchor logs")) }
                        }) {
                            Text("Export")
                        }
                        OutlinedButton(onClick = { viewModel.repository.clearLogs() }) {
                            Text("Clear")
                        }
                    }
                    if (logs.isEmpty()) {
                        Text("No log entries yet.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        logs.takeLast(12).reversed().forEach { entry ->
                            Text(
                                text = "[${timeFmt.format(Date(entry.timestampMs))}] ${entry.level}: ${entry.message} ${entry.context}",
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Normal
                            )
                        }
                    }
                }
            }
        }

        // Support development (native button; opens browser, no remote scripts)
        item {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Support Anchor", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Anchor is free and open source, with no ads, trackers, or accounts. " +
                            "If it helps you reclaim your time, you can support its development on Ko-fi.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(onClick = {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://ko-fi.com/D1D01W6NQT"))
                        runCatching { context.startActivity(intent) }
                    }) {
                        Text("Support on Ko-fi")
                    }
                    listOf("UPI" to "UPI.jpg", "Bitcoin" to "BTC.jpg", "Ethereum" to "ETH.jpg").forEach { (label, file) ->
                        var image by remember(file) { mutableStateOf<Bitmap?>(null) }
                        LaunchedEffect(file) {
                            image = withContext(Dispatchers.IO) {
                                runCatching {
                                    context.assets.open("Support/$file").use { BitmapFactory.decodeStream(it) }
                                }.getOrNull()
                            }
                        }
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(label, style = MaterialTheme.typography.titleSmall)
                                val qrImage = image
                                if (qrImage != null) {
                                    Image(
                                        bitmap = qrImage.asImageBitmap(),
                                        contentDescription = "$label support QR code",
                                        modifier = Modifier.fillMaxWidth(),
                                        contentScale = ContentScale.FillWidth
                                    )
                                }
                            }
                        }
                    }
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                "UPI address: athulkrishnasv2015-2@okhdfcbank",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace
                            )
                            Text(
                                "BTC: bc1qrrek3m7sr33qujjrktj949wav6mehdsk057cfx",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace
                            )
                            Text(
                                "ETH: 0xce6899e4903EcB08bE5Be65E44549fadC3F45D27",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            }
        }
    }
}

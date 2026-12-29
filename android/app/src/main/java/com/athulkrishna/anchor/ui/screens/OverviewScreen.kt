package com.athulkrishna.anchor.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.athulkrishna.anchor.ui.MainViewModel

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun OverviewScreen(viewModel: MainViewModel) {
    val settings by viewModel.settings.collectAsState()
    val savings by viewModel.savings.collectAsState()
    val screenTime by viewModel.screenTime.collectAsState()
    val permissions by viewModel.permissions.collectAsState()
    val sessions by viewModel.focusSessions.collectAsState()
    val context = LocalContext.current
    val strictLocked = viewModel.isStrictLockedNow()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (strictLocked) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Strict Focus Lock Active — settings cannot be weakened until your focus session or schedule ends.",
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        }

        // Master Protection Card
        item {
            Card(
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(20.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Anchor Protection", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = if (settings.masterEnabled) "Active • 100% Free & Offline" else "Paused",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.masterEnabled,
                        enabled = !strictLocked,
                        onCheckedChange = { enabled ->
                            viewModel.updateSettingsIfUnlocked { it.copy(masterEnabled = enabled) }
                        }
                    )
                }
            }
        }

        // Permissions Health Card (when any permission is missing)
        if (!permissions.accessibilityEnabled || !permissions.usageStatsEnabled || !permissions.overlayEnabled) {
            item {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Setup Required for App & Reels Blocking",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                        if (!permissions.accessibilityEnabled) {
                            Button(
                                onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("1. Enable Accessibility Service") }
                        }
                        if (!permissions.usageStatsEnabled) {
                            FilledTonalButton(
                                onClick = { context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("2. Grant Usage Access (Screen Time & Limits)") }
                        }
                        if (!permissions.overlayEnabled) {
                            OutlinedButton(
                                onClick = {
                                    context.startActivity(
                                        Intent(
                                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                            Uri.parse("package:${context.packageName}")
                                        )
                                    )
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("3. Allow Display Over Other Apps") }
                        }
                    }
                }
            }
        }

        // Expressive Hero Savings Card
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(32.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(Color(0xFF4F46E5), Color(0xFF0891B2))
                        )
                    )
                    .padding(24.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "TOTAL TIME RECLAIMED",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color(0xCCFFFFFF)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(
                                text = "${savings.totalSavedCount}x",
                                style = MaterialTheme.typography.displaySmall,
                                color = Color.White
                            )
                            Text("Distractions prevented", color = Color(0xCCFFFFFF), style = MaterialTheme.typography.bodyMedium)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            val hrs = savings.totalSavedMinutes / 60
                            val mins = savings.totalSavedMinutes % 60
                            Text(
                                text = if (hrs > 0) "${hrs}h ${mins}m" else "${mins}m",
                                style = MaterialTheme.typography.displaySmall,
                                color = Color.White
                            )
                            Text("Streak: ${savings.savedStreakDays} days", color = Color(0xFFFDE047), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }

        // 24h & Annualized Projection Row
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("Last 24 hours", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
                        Spacer(Modifier.height(6.dp))
                        Text("${savings.last24hSavedCount}x", style = MaterialTheme.typography.headlineMedium)
                        Text("${savings.last24hSavedMinutes} mins saved", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("365-Day Forecast", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(6.dp))
                        val daysSaved = savings.annualizedSavedMinutes / 1440.0
                        Text(
                            text = if (daysSaved >= 1.0) String.format("%.1f days", daysSaved) else "${savings.annualizedSavedMinutes}m",
                            style = MaterialTheme.typography.headlineMedium
                        )
                        Text("${savings.annualizedPrevented}x prevented/yr", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        // Screen Time Insights Card (Regain parity: Productive vs Distracted)
        item {
            Card(
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Screen Time Insights (Today)", style = MaterialTheme.typography.titleLarge)
                    val total = screenTime.totalTodayMinutes.coerceAtLeast(1)
                    val productiveRatio = (screenTime.productiveTodayMinutes.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                    LinearWavyProgressIndicator(
                        progress = { productiveRatio },
                        modifier = Modifier.fillMaxWidth().height(12.dp)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Productive: ${screenTime.productiveTodayMinutes} min", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Text("Distracted: ${screenTime.distractedTodayMinutes} min", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                    }
                    val totalFocusMins = sessions.sumOf { it.durationMinutes }
                    Text(
                        text = "Deep Focus Sessions Completed: ${sessions.size} ($totalFocusMins min total)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Reset Stats action
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                OutlinedButton(
                    onClick = { if (!strictLocked) viewModel.repository.resetStats() },
                    enabled = !strictLocked
                ) {
                    Text("Reset Statistics")
                }
            }
        }
    }
}

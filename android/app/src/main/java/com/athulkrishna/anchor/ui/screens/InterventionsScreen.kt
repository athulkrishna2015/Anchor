package com.athulkrishna.anchor.ui.screens

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.athulkrishna.anchor.domain.InterventionType
import com.athulkrishna.anchor.domain.MathComplexity
import com.athulkrishna.anchor.ui.MainViewModel
import com.athulkrishna.anchor.ui.intervention.InterventionActivity
import kotlin.math.roundToInt

@Composable
fun InterventionsScreen(viewModel: MainViewModel) {
    val settings by viewModel.settings.collectAsState()
    val strictLocked = viewModel.isStrictLockedNow()
    val context = LocalContext.current

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Choose Your Mindful Intervention", style = MaterialTheme.typography.titleLarge)
            Text(
                text = "All 6 Anchor + one sec interventions included free. Tap Preview to test any screen live.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        items(InterventionType.entries) { type ->
            val isSelected = settings.interventionType == type
            Card(
                shape = RoundedCornerShape(24.dp),
                border = if (isSelected) BorderStroke(2.dp, MaterialTheme.colorScheme.secondary) else null,
                colors = CardDefaults.cardColors(
                    containerColor = if (isSelected) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainer
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(type.title, style = MaterialTheme.typography.titleMedium)
                    Text(type.subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (isSelected) {
                            FilledTonalButton(onClick = {}, enabled = false) { Text("Active") }
                        } else {
                            Button(
                                enabled = !strictLocked,
                                onClick = { viewModel.updateSettingsIfUnlocked { it.copy(interventionType = type) } }
                            ) { Text("Activate") }
                        }
                        OutlinedButton(onClick = {
                            val intent = Intent(context, InterventionActivity::class.java).apply {
                                putExtra(InterventionActivity.EXTRA_APP_LABEL, "Instagram")
                                putExtra(InterventionActivity.EXTRA_IS_PREVIEW, true)
                                putExtra(InterventionActivity.EXTRA_PREVIEW_TYPE, type.name)
                            }
                            context.startActivity(intent)
                        }) { Text("Preview") }
                    }
                }
            }
        }

        // Intervention Tuning Card
        item {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Friction & Re-Intervention Tuning", style = MaterialTheme.typography.titleMedium)

                    Text("Base Breathing Duration: ${settings.baseDurationSeconds}s (+2s per repeat attempt)", style = MaterialTheme.typography.bodyMedium)
                    Slider(
                        value = settings.baseDurationSeconds.toFloat(),
                        enabled = !strictLocked,
                        onValueChange = { v -> viewModel.updateSettingsIfUnlocked { it.copy(baseDurationSeconds = v.roundToInt()) } },
                        valueRange = 2f..30f
                    )

                    Text("Max Re-Intervention Interval: ${settings.reInterventionIntervalMinutes} min", style = MaterialTheme.typography.bodyMedium)
                    Slider(
                        value = settings.reInterventionIntervalMinutes.toFloat(),
                        enabled = !strictLocked,
                        onValueChange = { v -> viewModel.updateSettingsIfUnlocked { it.copy(reInterventionIntervalMinutes = v.roundToInt()) } },
                        valueRange = 1f..60f
                    )

                    Text("Math Puzzle Complexity", style = MaterialTheme.typography.bodyMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MathComplexity.entries.forEach { level ->
                            FilterChip(
                                selected = settings.mathComplexity == level,
                                enabled = !strictLocked,
                                onClick = { viewModel.updateSettingsIfUnlocked { it.copy(mathComplexity = level) } },
                                label = { Text(level.name) }
                            )
                        }
                    }

                    ToggleSettingRow(
                        title = "Timed Re-Intervention Check-Ins",
                        subtitle = "Ask 'Do you still need this app?' when your chosen time budget expires",
                        checked = settings.reInterventionEnabled,
                        enabled = !strictLocked,
                        onCheckedChange = { v -> viewModel.updateSettingsIfUnlocked { it.copy(reInterventionEnabled = v) } }
                    )
                    ToggleSettingRow(
                        title = "Live Update Countdown Notification",
                        subtitle = "'Don't Get Lost' ongoing timer showing remaining minutes",
                        checked = settings.liveCountdownNotification,
                        enabled = !strictLocked,
                        onCheckedChange = { v -> viewModel.updateSettingsIfUnlocked { it.copy(liveCountdownNotification = v) } }
                    )
                    ToggleSettingRow(
                        title = "Haptic Feedback",
                        subtitle = "Feel every minute on the time-budget slider as a tactile pulse",
                        checked = settings.hapticsEnabled,
                        enabled = !strictLocked,
                        onCheckedChange = { v -> viewModel.updateSettingsIfUnlocked { it.copy(hapticsEnabled = v) } }
                    )
                }
            }
        }
    }
}

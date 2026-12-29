package com.athulkrishna.anchor.ui.screens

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.athulkrishna.anchor.domain.FocusPhase
import com.athulkrishna.anchor.domain.FocusTimerMode
import com.athulkrishna.anchor.ui.MainViewModel

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FocusTimerScreen(viewModel: MainViewModel) {
    val timer by viewModel.timerState.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val sessions by viewModel.focusSessions.collectAsState()
    val strictBlockedStop = timer.isRunning && settings.focusStrictMode && timer.phase == FocusPhase.FOCUS

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Mode Selector Chips (Pomodoro / Timer / Stopwatch)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
            ) {
                FocusTimerMode.entries.forEach { mode ->
                    FilterChip(
                        selected = timer.mode == mode,
                        onClick = { viewModel.selectTimerMode(mode) },
                        enabled = !timer.isRunning,
                        label = {
                            Text(
                                when (mode) {
                                    FocusTimerMode.POMODORO -> "Pomodoro"
                                    FocusTimerMode.COUNTDOWN -> "Timer"
                                    FocusTimerMode.STOPWATCH -> "Stopwatch"
                                }
                            )
                        }
                    )
                }
            }
        }

        // Expressive Wavy Circular Progress Ring
        item {
            Card(
                shape = RoundedCornerShape(36.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = when (timer.phase) {
                            FocusPhase.IDLE -> "Ready for ${timer.label}"
                            FocusPhase.FOCUS -> "Deep Focus • Cycle ${timer.completedPomodoros + 1}"
                            FocusPhase.SHORT_BREAK -> "Short Break"
                            FocusPhase.LONG_BREAK -> "Long Break"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    Spacer(Modifier.height(20.dp))
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(220.dp)) {
                        CircularWavyProgressIndicator(
                            progress = { timer.progress },
                            modifier = Modifier.fillMaxSize()
                        )
                        val displaySeconds = if (timer.mode == FocusTimerMode.STOPWATCH) timer.elapsedSeconds else timer.remainingSeconds
                        val mins = displaySeconds / 60
                        val secs = displaySeconds % 60
                        Text(
                            text = String.format("%02d:%02d", mins, secs),
                            style = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                    Spacer(Modifier.height(24.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (timer.phase == FocusPhase.IDLE) {
                            Button(
                                onClick = { viewModel.startFocusTimer() },
                                shape = RoundedCornerShape(28.dp),
                                modifier = Modifier.height(52.dp)
                            ) {
                                Text("Start Focus Session", style = MaterialTheme.typography.titleMedium)
                            }
                        } else {
                            FilledTonalButton(
                                onClick = { viewModel.pauseOrResumeFocusTimer() },
                                enabled = !strictBlockedStop,
                                shape = RoundedCornerShape(28.dp)
                            ) {
                                Text(if (timer.isRunning) "Pause" else "Resume")
                            }
                            OutlinedButton(
                                onClick = { viewModel.stopFocusTimer() },
                                enabled = !strictBlockedStop,
                                shape = RoundedCornerShape(28.dp)
                            ) {
                                Text(if (strictBlockedStop) "Strict Locked" else "Stop")
                            }
                        }
                    }
                }
            }
        }

        // Focus Duration Presets
        if (!timer.isRunning && timer.mode != FocusTimerMode.STOPWATCH) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                ) {
                    listOf(15, 25, 45, 60).forEach { mins ->
                        FilterChip(
                            selected = settings.pomodoroFocusMinutes == mins,
                            onClick = {
                                viewModel.updateSettingsIfUnlocked { it.copy(pomodoroFocusMinutes = mins) }
                                viewModel.selectTimerMode(timer.mode)
                            },
                            label = { Text("${mins}m") }
                        )
                    }
                }
            }
        }

        // Regain-Parity Study & Strict Focus Toggles
        item {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Focus Guardrails", style = MaterialTheme.typography.titleMedium)
                    ToggleSettingRow(
                        title = "Strict Focus Mode",
                        subtitle = "Block early exits and hard-block distracting apps during active sessions",
                        checked = settings.focusStrictMode,
                        enabled = !timer.isRunning,
                        onCheckedChange = { v -> viewModel.updateSettingsIfUnlocked { it.copy(focusStrictMode = v) } }
                    )
                    ToggleSettingRow(
                        title = "YouTube Study Mode",
                        subtitle = "Block Shorts and non-study YouTube videos outside your study keywords",
                        checked = settings.youtubeStudyModeEnabled,
                        enabled = !strictBlockedStop,
                        onCheckedChange = { v -> viewModel.updateSettingsIfUnlocked { it.copy(youtubeStudyModeEnabled = v) } }
                    )
                    ToggleSettingRow(
                        title = "Browser Study Mode",
                        subtitle = "Allow only approved study websites in mobile browsers",
                        checked = settings.browserStudyModeEnabled,
                        enabled = !strictBlockedStop,
                        onCheckedChange = { v -> viewModel.updateSettingsIfUnlocked { it.copy(browserStudyModeEnabled = v) } }
                    )
                }
            }
        }

        // Recent Focus Sessions
        if (sessions.isNotEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Recent Focus Sessions", style = MaterialTheme.typography.titleMedium)
                        sessions.takeLast(5).reversed().forEach { rec ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("${rec.label} (${rec.mode.name})", style = MaterialTheme.typography.bodyMedium)
                                Text("${rec.durationMinutes} min", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ToggleSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, enabled = enabled, onCheckedChange = onCheckedChange)
    }
}

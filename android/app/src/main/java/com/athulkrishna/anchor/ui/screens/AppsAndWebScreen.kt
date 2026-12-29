package com.athulkrishna.anchor.ui.screens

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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.athulkrishna.anchor.domain.AnchorEngine
import com.athulkrishna.anchor.domain.AppRule
import com.athulkrishna.anchor.ui.MainViewModel

@Composable
fun AppsAndWebScreen(viewModel: MainViewModel) {
    val settings by viewModel.settings.collectAsState()
    val installedApps by viewModel.installedApps.collectAsState()
    val strictLocked = viewModel.isStrictLockedNow()

    var searchQuery by remember { mutableStateOf("") }
    var newDomainText by remember { mutableStateOf("") }
    var editingRule by remember { mutableStateOf<AppRule?>(null) }

    val filteredApps = remember(installedApps, searchQuery) {
        if (searchQuery.isBlank()) installedApps
        else installedApps.filter {
            it.label.contains(searchQuery, ignoreCase = true) ||
                it.packageName.contains(searchQuery, ignoreCase = true)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Reels & Shorts Master Controls (Regain + one sec + Anchor parity)
        item {
            Card(
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Short-Form Feed Blocker (Unlimited & Free)", style = MaterialTheme.typography.titleMedium)
                    ToggleSettingRow(
                        title = "Block Reels, Shorts & Spotlight",
                        subtitle = "Automatically exit addictive short-form video feeds",
                        checked = settings.reelsBlockingEnabled,
                        enabled = !strictLocked,
                        onCheckedChange = { v -> viewModel.updateSettingsIfUnlocked { it.copy(reelsBlockingEnabled = v) } }
                    )
                    if (settings.reelsBlockingEnabled) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = settings.blockInstagramReels,
                                enabled = !strictLocked,
                                onClick = { viewModel.updateSettingsIfUnlocked { it.copy(blockInstagramReels = !it.blockInstagramReels) } },
                                label = { Text("IG Reels") }
                            )
                            FilterChip(
                                selected = settings.blockYoutubeShorts,
                                enabled = !strictLocked,
                                onClick = { viewModel.updateSettingsIfUnlocked { it.copy(blockYoutubeShorts = !it.blockYoutubeShorts) } },
                                label = { Text("YT Shorts") }
                            )
                            FilterChip(
                                selected = settings.blockSnapchatSpotlight,
                                enabled = !strictLocked,
                                onClick = { viewModel.updateSettingsIfUnlocked { it.copy(blockSnapchatSpotlight = !it.blockSnapchatSpotlight) } },
                                label = { Text("Spotlight") }
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = settings.blockFacebookReels,
                                enabled = !strictLocked,
                                onClick = { viewModel.updateSettingsIfUnlocked { it.copy(blockFacebookReels = !it.blockFacebookReels) } },
                                label = { Text("FB Reels") }
                            )
                            FilterChip(
                                selected = settings.blockTikTok,
                                enabled = !strictLocked,
                                onClick = { viewModel.updateSettingsIfUnlocked { it.copy(blockTikTok = !it.blockTikTok) } },
                                label = { Text("TikTok") }
                            )
                        }
                    }
                }
            }
        }

        // Website & Adult Blocker (one sec + Regain parity)
        item {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Website & Adult Content Blocker", style = MaterialTheme.typography.titleMedium)
                    ToggleSettingRow(
                        title = "Block Adult Websites",
                        subtitle = if (settings.adultBlockLocked) "Locked ON for protection" else "Blocks adult domains in Chrome, Firefox, Brave, Edge & Samsung Internet",
                        checked = settings.blockAdultWebsites,
                        enabled = !strictLocked && !settings.adultBlockLocked,
                        onCheckedChange = { v -> viewModel.updateSettingsIfUnlocked { it.copy(blockAdultWebsites = v) } }
                    )
                    ToggleSettingRow(
                        title = "Lock Adult Blocker",
                        subtitle = "Prevent turning off adult blocking on impulse",
                        checked = settings.adultBlockLocked,
                        enabled = !strictLocked && !settings.adultBlockLocked,
                        onCheckedChange = { v -> viewModel.updateSettingsIfUnlocked { it.copy(adultBlockLocked = v, blockAdultWebsites = true) } }
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = newDomainText,
                            onValueChange = { newDomainText = it },
                            label = { Text("Add blocked website (e.g. reddit.com)") },
                            singleLine = true,
                            enabled = !strictLocked,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            enabled = !strictLocked && newDomainText.isNotBlank(),
                            onClick = {
                                val dom = AnchorEngine.normalizeDomain(newDomainText)
                                if (dom.contains('.')) {
                                    viewModel.updateSettingsIfUnlocked { s ->
                                        if (dom in s.blockedDomains) s else s.copy(blockedDomains = s.blockedDomains + dom)
                                    }
                                    newDomainText = ""
                                }
                            }
                        ) { Text("Add") }
                    }
                    Text(
                        text = "Blocked sites: ${settings.blockedDomains.joinToString(", ")}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Unlimited Installed App Picker
        item {
            Text("Blocked Apps (Unlimited — No Pro Paywall)", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                label = { Text("Search installed apps...") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        items(filteredApps, key = { it.packageName }) { app ->
            val rule = settings.appRules.find { it.packageName == app.packageName }
            val isEnabled = rule?.enabled == true
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(app.label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                        val meta = buildString {
                            append("Today: ${app.todayUsageMinutes}m")
                            rule?.dailyLimitMinutes?.let { append(" • Limit: ${it}m/day") }
                            rule?.customDurationSeconds?.let { append(" • Pause: ${it}s") }
                        }
                        Text(meta, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (isEnabled && !strictLocked) {
                        TextButton(onClick = {
                            editingRule = rule ?: AppRule(packageName = app.packageName, appName = app.label, enabled = true)
                        }) {
                            Text("Limits")
                        }
                    }
                    Switch(
                        checked = isEnabled,
                        enabled = !strictLocked,
                        onCheckedChange = { viewModel.toggleAppRule(app) }
                    )
                }
            }
        }
    }

    // Per-App Override & Daily Limit Dialog
    editingRule?.let { current ->
        var limitText by remember(current) { mutableStateOf(current.dailyLimitMinutes?.toString() ?: "") }
        var durationText by remember(current) { mutableStateOf(current.customDurationSeconds?.toString() ?: "") }
        var reIntervalText by remember(current) { mutableStateOf(current.reInterventionIntervalMinutes?.toString() ?: "") }

        AlertDialog(
            onDismissRequest = { editingRule = null },
            title = { Text("Customize ${current.appName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = limitText,
                        onValueChange = { limitText = it.filter(Char::isDigit) },
                        label = { Text("Daily time limit (minutes, blank = none)") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = durationText,
                        onValueChange = { durationText = it.filter(Char::isDigit) },
                        label = { Text("Custom pause duration (seconds)") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = reIntervalText,
                        onValueChange = { reIntervalText = it.filter(Char::isDigit) },
                        label = { Text("Max check-in slider (minutes)") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.saveAppRuleOverride(
                        current.copy(
                            dailyLimitMinutes = limitText.toIntOrNull()?.coerceIn(1, 1440),
                            customDurationSeconds = durationText.toIntOrNull()?.coerceIn(1, 300),
                            reInterventionIntervalMinutes = reIntervalText.toIntOrNull()?.coerceIn(1, 120)
                        )
                    )
                    editingRule = null
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { editingRule = null }) { Text("Cancel") }
            }
        )
    }
}

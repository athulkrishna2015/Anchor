package com.athulkrishna.anchor.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.athulkrishna.anchor.AnchorApplication
import com.athulkrishna.anchor.data.InstalledAppInfo
import com.athulkrishna.anchor.data.ScreenTimeInsights
import com.athulkrishna.anchor.data.UsageStatsHelper
import com.athulkrishna.anchor.domain.ActiveFocusSession
import com.athulkrishna.anchor.domain.AnchorEngine
import com.athulkrishna.anchor.domain.AnchorSettings
import com.athulkrishna.anchor.domain.AppRule
import com.athulkrishna.anchor.domain.FocusPhase
import com.athulkrishna.anchor.domain.FocusSchedule
import com.athulkrishna.anchor.domain.FocusSessionRecord
import com.athulkrishna.anchor.domain.FocusTimerMode
import com.athulkrishna.anchor.domain.FocusTimerState
import com.athulkrishna.anchor.domain.SavingsSummary
import com.athulkrishna.anchor.service.AnchorAccessibilityService
import com.athulkrishna.anchor.service.FocusTimerService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class PermissionStatus(
    val accessibilityEnabled: Boolean = false,
    val usageStatsEnabled: Boolean = false,
    val overlayEnabled: Boolean = false,
    val notificationsEnabled: Boolean = true
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    val repository = (application as AnchorApplication).repository
    val settings: StateFlow<AnchorSettings> = repository.settings
    val attempts = repository.attempts
    val focusSessions = repository.focusSessions
    val logs = repository.logs
    val batchedNotifications = repository.batchedNotifications

    val savings: StateFlow<SavingsSummary> = attempts
        .map { AnchorEngine.calculateSavings(it, System.currentTimeMillis()) }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            AnchorEngine.calculateSavings(attempts.value, System.currentTimeMillis())
        )

    private val _installedApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppInfo>> = _installedApps.asStateFlow()

    private val _screenTime = MutableStateFlow(ScreenTimeInsights(0, 0, 0, emptyMap()))
    val screenTime: StateFlow<ScreenTimeInsights> = _screenTime.asStateFlow()

    private val _permissions = MutableStateFlow(PermissionStatus())
    val permissions: StateFlow<PermissionStatus> = _permissions.asStateFlow()

    private val _timerState = MutableStateFlow(
        buildTimerStateFromSession(repository.activeFocusSession.value)
    )
    val timerState: StateFlow<FocusTimerState> = _timerState.asStateFlow()

    private var timerJob: Job? = null

    init {
        refreshSystemData()
        val persisted = repository.activeFocusSession.value
        if (persisted != null && persisted.isRunning) {
            FocusTimerService.start(getApplication())
            startUiSyncTicker()
        }
        viewModelScope.launch {
            repository.activeFocusSession.collect { session ->
                _timerState.value = buildTimerStateFromSession(session, _timerState.value.mode, _timerState.value.label)
                if (session != null && session.isRunning) {
                    if (timerJob?.isActive != true) startUiSyncTicker()
                } else {
                    timerJob?.cancel()
                }
            }
        }
    }

    private fun buildTimerStateFromSession(
        session: ActiveFocusSession?,
        fallbackMode: FocusTimerMode = FocusTimerMode.POMODORO,
        fallbackLabel: String = "Deep Focus"
    ): FocusTimerState {
        if (session == null) {
            val mins = settings.value.pomodoroFocusMinutes
            return FocusTimerState(
                mode = fallbackMode,
                phase = FocusPhase.IDLE,
                isRunning = false,
                remainingSeconds = if (fallbackMode == FocusTimerMode.STOPWATCH) 0 else mins * 60,
                totalPhaseSeconds = if (fallbackMode == FocusTimerMode.STOPWATCH) 0 else mins * 60,
                label = fallbackLabel
            )
        }
        val now = System.currentTimeMillis()
        return if (session.mode == FocusTimerMode.STOPWATCH) {
            val elapsed = if (session.isRunning) {
                session.elapsedSecondsWhenPaused + ((now - session.startedEpochMs) / 1000L).toInt().coerceAtLeast(0)
            } else {
                session.elapsedSecondsWhenPaused
            }
            FocusTimerState(
                mode = session.mode,
                phase = session.phase,
                isRunning = session.isRunning,
                remainingSeconds = 0,
                totalPhaseSeconds = 0,
                elapsedSeconds = elapsed,
                completedPomodoros = session.completedPomodoros,
                label = session.label
            )
        } else {
            val remaining = if (session.isRunning) {
                ((session.phaseEndEpochMs - now + 999L) / 1000L).toInt().coerceAtLeast(0)
            } else {
                session.remainingSecondsWhenPaused
            }
            FocusTimerState(
                mode = session.mode,
                phase = session.phase,
                isRunning = session.isRunning,
                remainingSeconds = remaining,
                totalPhaseSeconds = session.totalPhaseSeconds,
                elapsedSeconds = (session.totalPhaseSeconds - remaining).coerceAtLeast(0),
                completedPomodoros = session.completedPomodoros,
                label = session.label
            )
        }
    }

    fun isStrictLockedNow(): Boolean {
        val now = System.currentTimeMillis()
        return AnchorEngine.isStrictLockActive(
            settings = settings.value,
            nowMs = now,
            isFocusSessionRunning = repository.isFocusRunning(now)
        )
    }

    fun refreshSystemData() {
        val ctx = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            val apps = UsageStatsHelper.getLaunchableApps(ctx)
            _installedApps.value = apps
            val targeted = settings.value.appRules.filter { it.enabled }.map { it.packageName }.toSet()
            _screenTime.value = UsageStatsHelper.computeScreenTimeInsights(ctx, targeted)
            val notifGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            _permissions.value = PermissionStatus(
                accessibilityEnabled = isAccessibilityServiceEnabled(),
                usageStatsEnabled = UsageStatsHelper.hasUsageStatsPermission(ctx),
                overlayEnabled = Settings.canDrawOverlays(ctx),
                notificationsEnabled = notifGranted
            )
        }
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val ctx = getApplication<Application>()
        val expected = "${ctx.packageName}/${AnchorAccessibilityService::class.java.name}"
        val enabled = Settings.Secure.getString(
            ctx.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.split(':').any { it.equals(expected, ignoreCase = true) || it.contains(AnchorAccessibilityService::class.java.simpleName) }
    }

    fun updateSettingsIfUnlocked(transform: (AnchorSettings) -> AnchorSettings): Boolean {
        if (isStrictLockedNow()) return false
        repository.updateSettings(transform)
        return true
    }

    fun toggleAppRule(app: InstalledAppInfo) {
        updateSettingsIfUnlocked { current ->
            val existing = current.appRules.find { it.packageName == app.packageName }
            val updated = if (existing == null) {
                current.appRules + AppRule(packageName = app.packageName, appName = app.label, enabled = true)
            } else {
                current.appRules.map {
                    if (it.packageName == app.packageName) it.copy(enabled = !it.enabled) else it
                }
            }
            current.copy(appRules = updated)
        }
    }

    fun saveAppRuleOverride(rule: AppRule) {
        updateSettingsIfUnlocked { current ->
            val exists = current.appRules.any { it.packageName == rule.packageName }
            val updated = if (exists) {
                current.appRules.map { if (it.packageName == rule.packageName) rule else it }
            } else {
                current.appRules + rule
            }
            current.copy(appRules = updated)
        }
    }

    fun upsertSchedule(schedule: FocusSchedule) {
        updateSettingsIfUnlocked { current ->
            val exists = current.schedules.any { it.id == schedule.id }
            val updated = if (exists) {
                current.schedules.map { if (it.id == schedule.id) schedule else it }
            } else {
                current.schedules + schedule
            }
            current.copy(schedules = updated)
        }
    }

    fun deleteSchedule(id: String) {
        updateSettingsIfUnlocked { current ->
            current.copy(schedules = current.schedules.filterNot { it.id == id })
        }
    }

    // --- Focus Timer (Regain parity: Pomodoro, Countdown, Stopwatch) ---

    fun selectTimerMode(mode: FocusTimerMode) {
        if (_timerState.value.isRunning) return
        val mins = settings.value.pomodoroFocusMinutes
        _timerState.value = FocusTimerState(
            mode = mode,
            phase = FocusPhase.IDLE,
            isRunning = false,
            remainingSeconds = if (mode == FocusTimerMode.STOPWATCH) 0 else mins * 60,
            totalPhaseSeconds = if (mode == FocusTimerMode.STOPWATCH) 0 else mins * 60,
            label = _timerState.value.label
        )
    }

    fun setFocusLabel(label: String) {
        _timerState.value = _timerState.value.copy(label = label)
    }

    fun startFocusTimer(customMinutes: Int? = null) {
        val s = settings.value
        val mins = (customMinutes ?: s.pomodoroFocusMinutes).coerceIn(1, 240)
        val mode = _timerState.value.mode
        val now = System.currentTimeMillis()
        val session = if (mode == FocusTimerMode.STOPWATCH) {
            ActiveFocusSession(
                mode = mode,
                phase = FocusPhase.FOCUS,
                isRunning = true,
                phaseEndEpochMs = 0L,
                remainingSecondsWhenPaused = 0,
                totalPhaseSeconds = 0,
                startedEpochMs = now,
                elapsedSecondsWhenPaused = 0,
                completedPomodoros = 0,
                label = _timerState.value.label
            )
        } else {
            ActiveFocusSession(
                mode = mode,
                phase = FocusPhase.FOCUS,
                isRunning = true,
                phaseEndEpochMs = now + mins * 60_000L,
                remainingSecondsWhenPaused = mins * 60,
                totalPhaseSeconds = mins * 60,
                startedEpochMs = now,
                elapsedSecondsWhenPaused = 0,
                completedPomodoros = 0,
                label = _timerState.value.label
            )
        }
        repository.saveActiveFocusSession(session)
        repository.addLog("focus", "session.start", "${mode.name} ${mins}m")
        FocusTimerService.start(getApplication())
        startUiSyncTicker()
    }

    fun pauseOrResumeFocusTimer() {
        val session = repository.activeFocusSession.value ?: return
        if (session.phase == FocusPhase.IDLE) return
        // Strict focus mode blocks pausing/stopping during focus
        if (session.isRunning && settings.value.focusStrictMode && session.phase == FocusPhase.FOCUS) {
            return
        }
        val now = System.currentTimeMillis()
        if (session.isRunning) {
            val paused = if (session.mode == FocusTimerMode.STOPWATCH) {
                val elapsed = session.elapsedSecondsWhenPaused + ((now - session.startedEpochMs) / 1000L).toInt().coerceAtLeast(0)
                session.copy(isRunning = false, elapsedSecondsWhenPaused = elapsed)
            } else {
                val rem = ((session.phaseEndEpochMs - now + 999L) / 1000L).toInt().coerceAtLeast(1)
                session.copy(isRunning = false, remainingSecondsWhenPaused = rem)
            }
            repository.saveActiveFocusSession(paused)
            FocusTimerService.stop(getApplication())
            timerJob?.cancel()
        } else {
            val resumed = if (session.mode == FocusTimerMode.STOPWATCH) {
                session.copy(isRunning = true, startedEpochMs = now)
            } else {
                val rem = session.remainingSecondsWhenPaused.coerceAtLeast(1)
                session.copy(isRunning = true, phaseEndEpochMs = now + rem * 1000L)
            }
            repository.saveActiveFocusSession(resumed)
            FocusTimerService.start(getApplication())
            startUiSyncTicker()
        }
    }

    fun stopFocusTimer() {
        val session = repository.activeFocusSession.value
        val current = _timerState.value
        if (current.isRunning && settings.value.focusStrictMode && current.phase == FocusPhase.FOCUS) {
            return
        }
        timerJob?.cancel()
        FocusTimerService.stop(getApplication())
        if (session != null && session.mode == FocusTimerMode.STOPWATCH) {
            val now = System.currentTimeMillis()
            val elapsed = if (session.isRunning) {
                session.elapsedSecondsWhenPaused + ((now - session.startedEpochMs) / 1000L).toInt().coerceAtLeast(0)
            } else {
                session.elapsedSecondsWhenPaused
            }
            if (elapsed >= 60) {
                repository.recordFocusSession(
                    FocusSessionRecord(
                        timestampMs = now,
                        durationMinutes = elapsed / 60,
                        mode = FocusTimerMode.STOPWATCH,
                        label = session.label,
                        completed = true
                    )
                )
            }
        }
        repository.clearActiveFocusSession()
        val mins = settings.value.pomodoroFocusMinutes
        _timerState.value = FocusTimerState(
            mode = current.mode,
            phase = FocusPhase.IDLE,
            isRunning = false,
            remainingSeconds = if (current.mode == FocusTimerMode.STOPWATCH) 0 else mins * 60,
            totalPhaseSeconds = if (current.mode == FocusTimerMode.STOPWATCH) 0 else mins * 60,
            label = current.label
        )
    }

    private fun startUiSyncTicker() {
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            while (true) {
                val session = repository.activeFocusSession.value
                if (session == null || !session.isRunning) {
                    _timerState.value = buildTimerStateFromSession(session, _timerState.value.mode, _timerState.value.label)
                    break
                }
                // Check expiration even if service hasn't ticked yet
                repository.isFocusRunning()
                _timerState.value = buildTimerStateFromSession(repository.activeFocusSession.value, _timerState.value.mode, _timerState.value.label)
                delay(1000L)
            }
        }
    }
}

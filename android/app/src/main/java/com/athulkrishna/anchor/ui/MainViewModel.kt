package com.athulkrishna.anchor.ui

import android.app.Application
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.athulkrishna.anchor.AnchorApplication
import com.athulkrishna.anchor.data.InstalledAppInfo
import com.athulkrishna.anchor.data.ScreenTimeInsights
import com.athulkrishna.anchor.data.UsageStatsHelper
import com.athulkrishna.anchor.domain.AnchorEngine
import com.athulkrishna.anchor.domain.AnchorSettings
import com.athulkrishna.anchor.domain.AppRule
import com.athulkrishna.anchor.domain.FocusPhase
import com.athulkrishna.anchor.domain.FocusSchedule
import com.athulkrishna.anchor.domain.FocusSessionRecord
import com.athulkrishna.anchor.domain.FocusTimerEngine
import com.athulkrishna.anchor.domain.FocusTimerMode
import com.athulkrishna.anchor.domain.FocusTimerState
import com.athulkrishna.anchor.domain.SavingsSummary
import com.athulkrishna.anchor.service.AnchorAccessibilityService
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
    val overlayEnabled: Boolean = false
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
        FocusTimerState(
            remainingSeconds = settings.value.pomodoroFocusMinutes * 60,
            totalPhaseSeconds = settings.value.pomodoroFocusMinutes * 60
        )
    )
    val timerState: StateFlow<FocusTimerState> = _timerState.asStateFlow()

    private var timerJob: Job? = null

    init {
        refreshSystemData()
    }

    fun isStrictLockedNow(): Boolean {
        return AnchorEngine.isStrictLockActive(
            settings = settings.value,
            nowMs = System.currentTimeMillis(),
            isFocusSessionRunning = _timerState.value.isRunning && _timerState.value.phase == FocusPhase.FOCUS
        )
    }

    fun refreshSystemData() {
        val ctx = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            val apps = UsageStatsHelper.getLaunchableApps(ctx)
            _installedApps.value = apps
            val targeted = settings.value.appRules.filter { it.enabled }.map { it.packageName }.toSet()
            _screenTime.value = UsageStatsHelper.computeScreenTimeInsights(ctx, targeted)
            _permissions.value = PermissionStatus(
                accessibilityEnabled = isAccessibilityServiceEnabled(),
                usageStatsEnabled = UsageStatsHelper.hasUsageStatsPermission(ctx),
                overlayEnabled = Settings.canDrawOverlays(ctx)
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
        val mins = customMinutes ?: s.pomodoroFocusMinutes
        val mode = _timerState.value.mode
        repository.setFocusRunning(true)
        _timerState.value = FocusTimerEngine.start(mode, mins, _timerState.value.label)
        repository.isFocusSessionRunning = true
        repository.addLog("focus", "session.start", "${mode.name} ${mins}m")
        startTicker()
    }

    fun pauseOrResumeFocusTimer() {
        val current = _timerState.value
        if (current.phase == FocusPhase.IDLE) return
        // Strict focus mode blocks pausing/stopping during focus
        if (current.isRunning && settings.value.focusStrictMode && current.phase == FocusPhase.FOCUS) {
            return
        }
        val nextRunning = !current.isRunning
        _timerState.value = current.copy(isRunning = nextRunning)
        repository.isFocusSessionRunning = nextRunning && current.phase == FocusPhase.FOCUS
        if (nextRunning) startTicker() else timerJob?.cancel()
    }

    fun stopFocusTimer() {
        val current = _timerState.value
        if (current.isRunning && settings.value.focusStrictMode && current.phase == FocusPhase.FOCUS) {
            return
        }
        timerJob?.cancel()
        if (current.mode == FocusTimerMode.STOPWATCH && current.elapsedSeconds >= 60) {
            repository.recordFocusSession(
                FocusSessionRecord(
                    timestampMs = System.currentTimeMillis(),
                    durationMinutes = current.elapsedSeconds / 60,
                    mode = FocusTimerMode.STOPWATCH,
                    label = current.label,
                    completed = true
                )
            )
        }
        repository.isFocusSessionRunning = false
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

    private fun startTicker() {
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            while (true) {
                delay(1000L)
                val s = settings.value
                val (next, completedMins) = FocusTimerEngine.tick(
                    state = _timerState.value,
                    focusMinutes = s.pomodoroFocusMinutes,
                    shortBreakMinutes = s.pomodoroShortBreakMinutes,
                    longBreakMinutes = s.pomodoroLongBreakMinutes,
                    cyclesBeforeLongBreak = s.pomodoroCyclesBeforeLongBreak
                )
                _timerState.value = next
                repository.isFocusSessionRunning = next.isRunning && next.phase == FocusPhase.FOCUS
                if (completedMins != null) {
                    repository.recordFocusSession(
                        FocusSessionRecord(
                            timestampMs = System.currentTimeMillis(),
                            durationMinutes = completedMins,
                            mode = next.mode,
                            label = next.label,
                            completed = true
                        )
                    )
                }
                if (!next.isRunning) break
            }
        }
    }
}

package com.athulkrishna.anchor.data

import android.content.Context
import com.athulkrishna.anchor.domain.ActiveFocusSession
import com.athulkrishna.anchor.domain.AnchorSettings
import com.athulkrishna.anchor.domain.AttemptRecord
import com.athulkrishna.anchor.domain.BatchedNotification
import com.athulkrishna.anchor.domain.DiagnosticLogEntry
import com.athulkrishna.anchor.domain.FocusPhase
import com.athulkrishna.anchor.domain.FocusSessionRecord
import com.athulkrishna.anchor.domain.FocusTimerMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.concurrent.ConcurrentHashMap

class AnchorRepository(context: Context) {

    private val prefs = context.getSharedPreferences("anchor_android_prefs", Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<AnchorSettings> = _settings.asStateFlow()

    private val _attempts = MutableStateFlow(loadAttempts())
    val attempts: StateFlow<List<AttemptRecord>> = _attempts.asStateFlow()

    private val _focusSessions = MutableStateFlow(loadFocusSessions())
    val focusSessions: StateFlow<List<FocusSessionRecord>> = _focusSessions.asStateFlow()

    private val _logs = MutableStateFlow(loadLogs())
    val logs: StateFlow<List<DiagnosticLogEntry>> = _logs.asStateFlow()

    private val _batchedNotifications = MutableStateFlow(loadBatchedNotifications())
    val batchedNotifications: StateFlow<List<BatchedNotification>> = _batchedNotifications.asStateFlow()

    private val _activeFocusSession = MutableStateFlow(loadActiveFocusSession())
    val activeFocusSession: StateFlow<ActiveFocusSession?> = _activeFocusSession.asStateFlow()

    /** packageName -> expiry timestamp ms (persisted across process death) */
    private val activeBypasses = ConcurrentHashMap<String, Long>(loadActiveBypasses())
    /** packageName -> visit start timestamp ms (for Re-Intervention elapsed minutes, persisted across process death) */
    private val visitStartTimes = ConcurrentHashMap<String, Long>(loadVisitStartTimes(activeBypasses.keys))

    /** Most recent foreground package seen by AnchorAccessibilityService */
    @Volatile
    var currentForegroundPackage: String = ""

    /** Single source of truth for whether a focus phase is actively blocking right now */
    val isFocusSessionRunning: Boolean
        get() = isFocusRunning()

    private fun loadSettings(): AnchorSettings {
        val raw = prefs.getString(KEY_SETTINGS, null) ?: return AnchorSettings()
        return runCatching { json.decodeFromString<AnchorSettings>(raw) }.getOrDefault(AnchorSettings())
    }

    fun updateSettings(transform: (AnchorSettings) -> AnchorSettings) {
        val updated = transform(_settings.value)
        _settings.value = updated
        prefs.edit().putString(KEY_SETTINGS, json.encodeToString(updated)).apply()
    }

    private fun loadAttempts(): List<AttemptRecord> {
        val raw = prefs.getString(KEY_ATTEMPTS, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<AttemptRecord>>(raw) }.getOrDefault(emptyList())
    }

    @Synchronized
    fun recordAttempt(target: String, targetLabel: String, action: String, intention: String? = null) {
        val cutoff = System.currentTimeMillis() - 365L * 24L * 60L * 60L * 1000L
        val current = _attempts.value.filter { it.timestampMs >= cutoff }.takeLast(9999)
        val updated = current + AttemptRecord(
            timestampMs = System.currentTimeMillis(),
            target = target,
            targetLabel = targetLabel,
            action = action,
            intention = intention
        )
        _attempts.value = updated
        prefs.edit().putString(KEY_ATTEMPTS, json.encodeToString(updated)).apply()
        addLog(action, "attempt", "$targetLabel ($target)")
    }

    @Synchronized
    fun resetStats() {
        _attempts.value = emptyList()
        prefs.edit().remove(KEY_ATTEMPTS).apply()
        addLog("info", "stats.reset", "Cleared all attempt statistics")
    }

    private fun loadFocusSessions(): List<FocusSessionRecord> {
        val raw = prefs.getString(KEY_SESSIONS, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<FocusSessionRecord>>(raw) }.getOrDefault(emptyList())
    }

    @Synchronized
    fun recordFocusSession(record: FocusSessionRecord) {
        val updated = (_focusSessions.value + record).takeLast(500)
        _focusSessions.value = updated
        prefs.edit().putString(KEY_SESSIONS, json.encodeToString(updated)).apply()
        addLog("focus", "session.complete", "${record.durationMinutes}m (${record.mode.name})")
    }

    private fun loadActiveFocusSession(): ActiveFocusSession? {
        val raw = prefs.getString(KEY_ACTIVE_FOCUS, null) ?: return null
        val loaded = runCatching { json.decodeFromString<ActiveFocusSession>(raw) }.getOrNull() ?: return null
        val now = System.currentTimeMillis()
        if (loaded.isRunning &&
            loaded.mode != FocusTimerMode.STOPWATCH &&
            loaded.phaseEndEpochMs > 0L &&
            now >= loaded.phaseEndEpochMs
        ) {
            prefs.edit().remove(KEY_ACTIVE_FOCUS).apply()
            return null
        }
        return loaded
    }

    @Synchronized
    fun saveActiveFocusSession(session: ActiveFocusSession?) {
        _activeFocusSession.value = session
        if (session == null) {
            prefs.edit().remove(KEY_ACTIVE_FOCUS).apply()
        } else {
            prefs.edit().putString(KEY_ACTIVE_FOCUS, json.encodeToString(session)).apply()
        }
    }

    @Synchronized
    fun clearActiveFocusSession() {
        saveActiveFocusSession(null)
    }

    /**
     * Returns true only when an active FOCUS phase is currently running and has not passed
     * its persisted wall-clock end time. Auto-expires stale countdown/pomodoro focus sessions
     * so clearing the app from Recents can never leave apps permanently blocked.
     */
    fun isFocusRunning(nowMs: Long = System.currentTimeMillis()): Boolean {
        val session = _activeFocusSession.value ?: return false
        if (!session.isRunning || session.phase != FocusPhase.FOCUS) return false
        if (session.mode != FocusTimerMode.STOPWATCH &&
            session.phaseEndEpochMs > 0L &&
            nowMs >= session.phaseEndEpochMs
        ) {
            // Grace window: FocusTimerService ticks every second and owns
            // phase transitions (Pomodoro focus -> break) and completion
            // recording. Only auto-expire here if the service has clearly
            // not handled it, so the two never race at phase end.
            if (nowMs - session.phaseEndEpochMs > EXPIRY_GRACE_MS) {
                expireTimedFocusSessionIfElapsed(session, nowMs)
            }
            return false
        }
        return true
    }

    @Synchronized
    private fun expireTimedFocusSessionIfElapsed(expected: ActiveFocusSession, nowMs: Long) {
        val current = _activeFocusSession.value ?: return
        if (current != expected) return
        if (current.mode != FocusTimerMode.STOPWATCH &&
            current.phaseEndEpochMs > 0L &&
            nowMs >= current.phaseEndEpochMs
        ) {
            if (current.phase == FocusPhase.FOCUS) {
                val mins = (current.totalPhaseSeconds / 60).coerceAtLeast(1)
                recordFocusSession(
                    FocusSessionRecord(
                        timestampMs = nowMs,
                        durationMinutes = mins,
                        mode = current.mode,
                        label = current.label,
                        completed = true
                    )
                )
            }
            saveActiveFocusSession(null)
        }
    }

    private fun loadLogs(): List<DiagnosticLogEntry> {
        val raw = prefs.getString(KEY_LOGS, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<DiagnosticLogEntry>>(raw) }.getOrDefault(emptyList())
    }

    @Synchronized
    fun addLog(level: String, message: String, context: String = "") {
        val updated = (_logs.value + DiagnosticLogEntry(
            timestampMs = System.currentTimeMillis(),
            level = level,
            message = message,
            context = context
        )).takeLast(300)
        _logs.value = updated
        prefs.edit().putString(KEY_LOGS, json.encodeToString(updated)).apply()
    }

    @Synchronized
    fun clearLogs() {
        _logs.value = emptyList()
        prefs.edit().remove(KEY_LOGS).apply()
    }

    fun exportLogsJson(): String {
        return json.encodeToString(_logs.value)
    }

    private fun loadLongMap(key: String): Map<String, Long> {
        val raw = prefs.getString(key, null) ?: return emptyMap()
        return runCatching { json.decodeFromString<Map<String, Long>>(raw) }.getOrDefault(emptyMap())
    }

    private fun loadActiveBypasses(nowMs: Long = System.currentTimeMillis()): Map<String, Long> {
        val loaded = loadLongMap(KEY_BYPASSES)
        val active = loaded.filterValues { it > nowMs }
        if (active.size != loaded.size) {
            prefs.edit().putString(KEY_BYPASSES, json.encodeToString(active)).apply()
        }
        return active
    }

    private fun loadVisitStartTimes(activePackages: Set<String>): Map<String, Long> {
        val loaded = loadLongMap(KEY_VISIT_STARTS)
        val active = loaded.filterKeys { it in activePackages }
        if (active.size != loaded.size) {
            prefs.edit().putString(KEY_VISIT_STARTS, json.encodeToString(active)).apply()
        }
        return active
    }

    @Synchronized
    private fun persistBypassState() {
        prefs.edit()
            .putString(KEY_BYPASSES, json.encodeToString(activeBypasses.toMap()))
            .putString(KEY_VISIT_STARTS, json.encodeToString(visitStartTimes.toMap()))
            .apply()
    }

    @Synchronized
    fun grantBypass(packageName: String, durationMinutes: Int) {
        val now = System.currentTimeMillis()
        val expiry = now + durationMinutes.coerceIn(1, 1440) * 60_000L
        activeBypasses[packageName] = expiry
        visitStartTimes.putIfAbsent(packageName, now)
        persistBypassState()
        addLog("bypass", "granted", "$packageName for ${durationMinutes}m")
    }

    fun isBypassActive(packageName: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val expiry = activeBypasses[packageName] ?: return false
        if (expiry > nowMs) return true
        clearExpiredBypass(packageName, expiry)
        return false
    }

    fun remainingBypassMinutes(packageName: String, nowMs: Long = System.currentTimeMillis()): Int? {
        val expiry = activeBypasses[packageName] ?: return null
        if (expiry <= nowMs) {
            clearExpiredBypass(packageName, expiry)
            return null
        }
        return ((expiry - nowMs + 59_999L) / 60_000L).toInt().coerceAtLeast(1)
    }

    @Synchronized
    private fun clearExpiredBypass(packageName: String, expectedExpiry: Long) {
        if (activeBypasses.remove(packageName, expectedExpiry)) {
            visitStartTimes.remove(packageName)
            persistBypassState()
        }
    }

    @Synchronized
    fun clearBypass(packageName: String) {
        val removedBypass = activeBypasses.remove(packageName) != null
        val removedVisit = visitStartTimes.remove(packageName) != null
        if (removedBypass || removedVisit) {
            persistBypassState()
        }
    }

    fun getVisitStartedAt(packageName: String): Long? = visitStartTimes[packageName]

    private fun loadBatchedNotifications(): List<BatchedNotification> {
        val raw = prefs.getString(KEY_BATCHED_NOTIFS, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<BatchedNotification>>(raw) }.getOrDefault(emptyList())
    }

    @Synchronized
    fun recordBatchedNotification(item: BatchedNotification) {
        // Notification updates repost the same content; don't duplicate it.
        val isDuplicate = _batchedNotifications.value.any {
            it.packageName == item.packageName && it.title == item.title && it.text == item.text &&
                item.timestampMs - it.timestampMs in 0..120_000L
        }
        if (isDuplicate) return
        val updated = (_batchedNotifications.value + item).takeLast(100)
        _batchedNotifications.value = updated
        prefs.edit().putString(KEY_BATCHED_NOTIFS, json.encodeToString(updated)).apply()
    }

    @Synchronized
    fun clearBatchedNotifications() {
        _batchedNotifications.value = emptyList()
        prefs.edit().remove(KEY_BATCHED_NOTIFS).apply()
    }

    fun countOpensToday(nowMs: Long = System.currentTimeMillis()): Int {
        val cal = java.util.Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val startOfDay = cal.timeInMillis
        return _attempts.value.count { it.action == "opened" && it.timestampMs >= startOfDay }
    }

    companion object {
        private const val KEY_SETTINGS = "anchor_settings_v1"
        private const val KEY_ATTEMPTS = "anchor_attempts_v1"
        private const val KEY_SESSIONS = "anchor_focus_sessions_v1"
        private const val KEY_LOGS = "anchor_logs_v1"
        private const val KEY_BYPASSES = "anchor_active_bypasses_v1"
        private const val KEY_VISIT_STARTS = "anchor_visit_starts_v1"
        private const val KEY_ACTIVE_FOCUS = "anchor_active_focus_v1"
        private const val KEY_BATCHED_NOTIFS = "anchor_batched_notifs_v1"
        private const val EXPIRY_GRACE_MS = 15_000L
    }
}

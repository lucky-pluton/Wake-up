package com.wakeup.gemini.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.util.UUID

class AppRepository(context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val prefs: SharedPreferences =
        context.getSharedPreferences("riseai_data_prefs", Context.MODE_PRIVATE)

    private val secretPrefs: SharedPreferences = createSecretPrefs(context)

    private val _apiKey = MutableStateFlow(secretPrefs.getString(KEY_API_KEY, "") ?: "")
    val apiKey: StateFlow<String> = _apiKey.asStateFlow()

    private val _alarms = MutableStateFlow(loadAlarms())
    val alarms: StateFlow<List<AlarmConfig>> = _alarms.asStateFlow()

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _dailyPlans = MutableStateFlow(loadPlans())
    val dailyPlans: StateFlow<List<DailyPlanItem>> = _dailyPlans.asStateFlow()

    private val _lastSummary = MutableStateFlow(prefs.getString(KEY_LAST_SUMMARY, "") ?: "")
    val lastSummary: StateFlow<String> = _lastSummary.asStateFlow()

    private fun createSecretPrefs(context: Context): SharedPreferences {
        return try {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                "riseai_secret_prefs",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (_: Exception) {
            context.getSharedPreferences("riseai_secret_fallback", Context.MODE_PRIVATE)
        }
    }

    fun saveApiKey(newKey: String) {
        val trimmed = newKey.trim()
        secretPrefs.edit().putString(KEY_API_KEY, trimmed).apply()
        _apiKey.value = trimmed
    }

    fun updateSettings(newSettings: AppSettings) {
        prefs.edit().putString(KEY_SETTINGS, json.encodeToString(newSettings)).apply()
        _settings.value = newSettings
    }

    fun upsertAlarm(alarm: AlarmConfig) {
        val updated = _alarms.value.toMutableList()
        val idx = updated.indexOfFirst { it.id == alarm.id }
        if (idx >= 0) {
            updated[idx] = alarm
        } else {
            updated.add(alarm)
        }
        updated.sortWith(compareBy({ it.hour }, { it.minute }))
        saveAlarms(updated)
    }

    fun deleteAlarm(alarmId: String) {
        saveAlarms(_alarms.value.filterNot { it.id == alarmId })
    }

    fun getAlarm(alarmId: String): AlarmConfig? = _alarms.value.firstOrNull { it.id == alarmId }

    fun addPlanItem(title: String, timeHint: String? = null, priority: String = "normal"): DailyPlanItem {
        val today = LocalDate.now().toString()
        val item = DailyPlanItem(
            id = UUID.randomUUID().toString(),
            dateIso = today,
            title = title.trim(),
            timeHint = timeHint?.takeIf { it.isNotBlank() }?.trim(),
            priority = priority.lowercase().ifBlank { "normal" },
            completed = false
        )
        val updated = _dailyPlans.value + item
        savePlans(updated)
        return item
    }

    fun togglePlanCompleted(itemId: String) {
        val updated = _dailyPlans.value.map {
            if (it.id == itemId) it.copy(completed = !it.completed) else it
        }
        savePlans(updated)
    }

    fun deletePlanItem(itemId: String) {
        savePlans(_dailyPlans.value.filterNot { it.id == itemId })
    }

    fun clearTodayPlans() {
        val today = LocalDate.now().toString()
        savePlans(_dailyPlans.value.filterNot { it.dateIso == today })
    }

    fun saveLastSummary(summary: String) {
        val clean = summary.trim()
        prefs.edit().putString(KEY_LAST_SUMMARY, clean).apply()
        _lastSummary.value = clean
    }

    private fun saveAlarms(list: List<AlarmConfig>) {
        prefs.edit().putString(KEY_ALARMS, json.encodeToString(list)).apply()
        _alarms.value = list
    }

    private fun loadAlarms(): List<AlarmConfig> {
        val raw = prefs.getString(KEY_ALARMS, null)
        if (raw.isNullOrBlank()) {
            val defaultAlarm = AlarmConfig(
                id = "default_morning",
                hour = 7,
                minute = 0,
                enabled = false,
                label = "Morning Rise & Plan",
                strictness = WakeStrictness.PERSISTENT
            )
            return listOf(defaultAlarm)
        }
        return runCatching { json.decodeFromString<List<AlarmConfig>>(raw) }.getOrDefault(emptyList())
    }

    private fun loadSettings(): AppSettings {
        val raw = prefs.getString(KEY_SETTINGS, null) ?: return AppSettings()
        return runCatching { json.decodeFromString<AppSettings>(raw) }.getOrDefault(AppSettings())
    }

    private fun savePlans(list: List<DailyPlanItem>) {
        prefs.edit().putString(KEY_PLANS, json.encodeToString(list)).apply()
        _dailyPlans.value = list
    }

    private fun loadPlans(): List<DailyPlanItem> {
        val raw = prefs.getString(KEY_PLANS, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<DailyPlanItem>>(raw) }.getOrDefault(emptyList())
    }

    companion object {
        private const val KEY_API_KEY = "gemini_api_key"
        private const val KEY_ALARMS = "alarms_json"
        private const val KEY_SETTINGS = "settings_json"
        private const val KEY_PLANS = "daily_plans_json"
        private const val KEY_LAST_SUMMARY = "last_morning_summary"
    }
}

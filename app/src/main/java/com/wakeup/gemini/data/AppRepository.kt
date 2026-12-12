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
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Calendar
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

    private val _memories = MutableStateFlow(loadMemories())
    val memories: StateFlow<List<UserMemoryItem>> = _memories.asStateFlow()

    private val _lastSummary = MutableStateFlow(prefs.getString(KEY_LAST_SUMMARY, "") ?: "")
    val lastSummary: StateFlow<String> = _lastSummary.asStateFlow()

    private val _nightReflection = MutableStateFlow(loadNightReflection())
    val nightReflection: StateFlow<NightReflection?> = _nightReflection.asStateFlow()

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

    fun addPlanItem(
        title: String,
        timeHint: String? = null,
        priority: String = "normal",
        dateIso: String = LocalDate.now().toString(),
        promisedLastNight: Boolean = false,
        note: String? = null
    ): DailyPlanItem {
        val item = DailyPlanItem(
            id = UUID.randomUUID().toString(),
            dateIso = dateIso,
            title = title.trim(),
            timeHint = timeHint?.takeIf { it.isNotBlank() }?.trim(),
            priority = priority.lowercase().ifBlank { "normal" },
            completed = false,
            promisedLastNight = promisedLastNight,
            note = note?.takeIf { it.isNotBlank() }?.trim()
        )
        val updated = _dailyPlans.value + item
        savePlans(updated)
        return item
    }

    fun getPlansForDate(dateIso: String): List<DailyPlanItem> =
        _dailyPlans.value.filter { it.dateIso == dateIso }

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

    fun rememberFact(fact: String, category: String = "general"): UserMemoryItem {
        val cleanFact = fact.trim()
        val cleanCategory = category.trim().lowercase().ifBlank { "general" }
        val existing = _memories.value.toMutableList()
        // Deduplicate near-identical facts
        existing.removeAll { it.fact.equals(cleanFact, ignoreCase = true) }
        val entry = UserMemoryItem(
            id = UUID.randomUUID().toString(),
            category = cleanCategory,
            fact = cleanFact
        )
        existing.add(0, entry)
        val capped = existing.take(40)
        saveMemories(capped)
        return entry
    }

    fun deleteMemory(memoryId: String) {
        saveMemories(_memories.value.filterNot { it.id == memoryId })
    }

    fun saveLastSummary(summary: String) {
        val clean = summary.trim()
        prefs.edit().putString(KEY_LAST_SUMMARY, clean).apply()
        _lastSummary.value = clean
    }

    fun saveNightReflection(reflection: NightReflection) {
        prefs.edit().putString(KEY_NIGHT_REFLECTION, json.encodeToString(reflection)).apply()
        _nightReflection.value = reflection
    }

    fun resolveUpcomingWakeDateIso(hour: Int = 7, minute: Int = 0): String {
        val now = Calendar.getInstance()
        val candidate = (now.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (candidate.timeInMillis <= now.timeInMillis) {
            candidate.add(Calendar.DAY_OF_YEAR, 1)
        }
        return Instant.ofEpochMilli(candidate.timeInMillis)
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
            .toString()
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

    private fun saveMemories(list: List<UserMemoryItem>) {
        prefs.edit().putString(KEY_MEMORIES, json.encodeToString(list)).apply()
        _memories.value = list
    }

    private fun loadMemories(): List<UserMemoryItem> {
        val raw = prefs.getString(KEY_MEMORIES, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<UserMemoryItem>>(raw) }.getOrDefault(emptyList())
    }

    private fun loadNightReflection(): NightReflection? {
        val raw = prefs.getString(KEY_NIGHT_REFLECTION, null) ?: return null
        return runCatching { json.decodeFromString<NightReflection>(raw) }.getOrNull()
    }

    companion object {
        private const val KEY_API_KEY = "gemini_api_key"
        private const val KEY_ALARMS = "alarms_json"
        private const val KEY_SETTINGS = "settings_json"
        private const val KEY_PLANS = "daily_plans_json"
        private const val KEY_MEMORIES = "user_memories_json"
        private const val KEY_LAST_SUMMARY = "last_morning_summary"
        private const val KEY_NIGHT_REFLECTION = "night_reflection_json"
    }
}

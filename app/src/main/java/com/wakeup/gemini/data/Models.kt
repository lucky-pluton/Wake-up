package com.wakeup.gemini.data

import kotlinx.serialization.Serializable

@Serializable
enum class WakeStrictness(val title: String, val description: String) {
    GENTLE("Friendly", "Warm call-out with soft chimes until you confirm"),
    PERSISTENT("Persistent", "Escalates volume & re-prompts every 18s if ignored"),
    RELENTLESS("No-Excuse", "Max alarm escalation & firm check-in until you speak clearly")
}

@Serializable
data class AlarmConfig(
    val id: String,
    val hour: Int,
    val minute: Int,
    val enabled: Boolean = true,
    val label: String = "Morning Wake-Up",
    val daysOfWeek: Set<Int> = emptySet(), // Calendar.SUNDAY..Calendar.SATURDAY; empty = next occurrence
    val strictness: WakeStrictness = WakeStrictness.PERSISTENT
)

@Serializable
data class DailyPlanItem(
    val id: String,
    val dateIso: String,
    val title: String,
    val timeHint: String? = null,
    val priority: String = "normal",
    val completed: Boolean = false,
    val promisedLastNight: Boolean = false,
    val note: String? = null
)

@Serializable
data class NightReflection(
    val targetDateIso: String,
    val summary: String,
    val wakeTimeDisplay: String,
    val timestampMs: Long = System.currentTimeMillis()
)

@Serializable
data class AppSettings(
    val userName: String = "",
    val modelId: String = "gemini-4-live",
    val voiceName: String = "Kore",
    val personaNote: String = "Warm, encouraging, slightly playful morning friend who helps me actually get out of bed and organize my day."
)

enum class SessionMode {
    MORNING_WAKEUP,
    MORNING_PRACTICE,
    NIGHT_CHECKIN,
    PHONE_ASSISTANT
}

enum class WakePhase {
    IDLE,
    NIGHT_TALKING,
    NIGHT_COMPLETED,
    RINGING_AND_CALLING,
    PLANNING_DAY,
    ASSISTANT_ACTIVE,
    COMPLETED,
    OFFLINE_FALLBACK
}

enum class Speaker {
    GEMINI,
    USER,
    SYSTEM
}

data class TranscriptMessage(
    val id: String,
    val speaker: Speaker,
    val text: String,
    val timestampMs: Long = System.currentTimeMillis()
)

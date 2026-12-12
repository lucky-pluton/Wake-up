package com.wakeup.gemini.data

import kotlinx.serialization.Serializable

@Serializable
enum class WakeStrictness(val title: String, val description: String) {
    GENTLE("Friendly", "Warm call-out with soft chimes until you confirm"),
    PERSISTENT("Persistent", "Escalates volume & re-prompts every 18s if ignored"),
    RELENTLESS("No-Excuse", "Max alarm escalation & firm check-in until you speak clearly")
}

@Serializable
enum class CompanionStyle(val title: String, val instruction: String) {
    WARM_CARING(
        "Warm & Caring",
        "Speak like a deeply caring, empathetic close friend who genuinely checks on their wellbeing, celebrates small wins, notices when they sound tired or stressed, and takes care of things for them."
    ),
    MOTIVATING_BUDDY(
        "Motivating Buddy",
        "Speak like an energetic, supportive best friend & accountability buddy who keeps them hyped, gently calls out excuses, and helps them crush their goals."
    ),
    CALM_MINDFUL(
        "Calm & Grounded",
        "Speak like a calm, comforting, patient companion who helps them slow down, breathe, organize their thoughts, and feel taken care of."
    )
}

@Serializable
data class AlarmConfig(
    val id: String,
    val hour: Int,
    val minute: Int,
    val enabled: Boolean = true,
    val label: String = "Morning Wake-Up",
    val daysOfWeek: Set<Int> = emptySet(),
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
data class UserMemoryItem(
    val id: String,
    val category: String, // e.g. preference, mood, goal, routine, person
    val fact: String,
    val updatedAtMs: Long = System.currentTimeMillis()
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
    val companionName: String = "Aria",
    val companionStyle: CompanionStyle = CompanionStyle.WARM_CARING,
    val modelId: String = "gemini-4-live",
    val voiceName: String = "Aoede",
    val personaNote: String = "Be warm, natural, emotionally attentive, remember what I share, check how I'm feeling, and seamlessly handle my phone commands while talking with me."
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

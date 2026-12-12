package com.wakeup.gemini.gemini

import android.util.Base64
import com.wakeup.gemini.data.AppSettings
import com.wakeup.gemini.data.DailyPlanItem
import com.wakeup.gemini.data.NightReflection
import com.wakeup.gemini.data.SessionMode
import com.wakeup.gemini.data.UserMemoryItem
import com.wakeup.gemini.data.WakeStrictness
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

class GeminiLiveClient(
    private val listener: Listener
) {
    interface Listener {
        fun onSetupComplete()
        fun onAudioChunk(pcm24kBytes: ByteArray)
        fun onInputTranscript(text: String)
        fun onOutputTranscript(text: String)
        fun onInterrupted()
        fun onTurnComplete()
        fun onToolCall(name: String, id: String, args: JsonObject): JsonObject
        fun onError(message: String)
        fun onClosed(code: Int, reason: String)
    }

    private val json = Json { ignoreUnknownKeys = true }

    private val client = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    private var webSocket: WebSocket? = null

    @Volatile
    private var isSetupDone = false

    fun connect(
        apiKey: String,
        settings: AppSettings,
        sessionMode: SessionMode,
        strictness: WakeStrictness,
        alarmLabel: String,
        currentTimeDisplay: String,
        promisedItemsForToday: List<DailyPlanItem> = emptyList(),
        nightReflection: NightReflection? = null,
        memories: List<UserMemoryItem> = emptyList(),
        accessibilityReady: Boolean = false
    ) {
        disconnect()
        isSetupDone = false

        val url = "wss://generativelanguage.googleapis.com/ws/" +
            "google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=$apiKey"

        val request = Request.Builder().url(url).build()

        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val setupPayload = buildSetupPayload(
                    settings = settings,
                    sessionMode = sessionMode,
                    strictness = strictness,
                    alarmLabel = alarmLabel,
                    currentTimeDisplay = currentTimeDisplay,
                    promisedItemsForToday = promisedItemsForToday,
                    nightReflection = nightReflection,
                    memories = memories,
                    accessibilityReady = accessibilityReady
                )
                webSocket.send(setupPayload.toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleServerMessage(text)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val detail = response?.message?.takeIf { it.isNotBlank() } ?: t.localizedMessage ?: "Connection failed"
                listener.onError("Gemini Live error: $detail")
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                isSetupDone = false
                listener.onClosed(code, reason)
            }
        })
    }

    fun sendAudioChunk(pcm16kBytes: ByteArray) {
        val ws = webSocket ?: return
        if (!isSetupDone) return
        val encoded = Base64.encodeToString(pcm16kBytes, Base64.NO_WRAP)
        val msg = buildJsonObject {
            putJsonObject("realtimeInput") {
                putJsonObject("audio") {
                    put("data", encoded)
                    put("mimeType", "audio/pcm;rate=16000")
                }
            }
        }
        ws.send(msg.toString())
    }

    fun sendAudioStreamEnd() {
        val ws = webSocket ?: return
        if (!isSetupDone) return
        val msg = buildJsonObject {
            putJsonObject("realtimeInput") {
                put("audioStreamEnd", true)
            }
        }
        ws.send(msg.toString())
    }

    fun sendRealtimeText(text: String) {
        val ws = webSocket ?: return
        if (!isSetupDone) return
        val msg = buildJsonObject {
            putJsonObject("realtimeInput") {
                put("text", text)
            }
        }
        ws.send(msg.toString())
    }

    fun disconnect() {
        isSetupDone = false
        try {
            webSocket?.close(1000, "Session finished")
        } catch (_: Exception) {
        }
        webSocket = null
    }

    private fun handleServerMessage(rawJson: String) {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return

        if (root.containsKey("setupComplete")) {
            isSetupDone = true
            listener.onSetupComplete()
            return
        }

        if (root.containsKey("goAway")) {
            listener.onError("Session ending soon (GoAway received). Reconnecting if needed.")
        }

        val serverContent = root["serverContent"]?.jsonObject
        if (serverContent != null) {
            val interrupted = serverContent["interrupted"]?.jsonPrimitive?.booleanOrNull == true
            if (interrupted) {
                listener.onInterrupted()
            }

            val modelTurn = serverContent["modelTurn"]?.jsonObject
            val parts = modelTurn?.get("parts")?.jsonArray
            if (parts != null) {
                for (partEl in parts) {
                    val part = partEl.jsonObject
                    val inlineData = part["inlineData"]?.jsonObject
                    val base64Audio = inlineData?.get("data")?.jsonPrimitive?.content
                    if (!base64Audio.isNullOrEmpty()) {
                        val bytes = Base64.decode(base64Audio, Base64.DEFAULT)
                        listener.onAudioChunk(bytes)
                    }
                }
            }

            val inputTranscript = serverContent["inputTranscription"]?.jsonObject
                ?.get("text")?.jsonPrimitive?.content
            if (!inputTranscript.isNullOrBlank()) {
                listener.onInputTranscript(inputTranscript)
            }

            val outputTranscript = serverContent["outputTranscription"]?.jsonObject
                ?.get("text")?.jsonPrimitive?.content
            if (!outputTranscript.isNullOrBlank()) {
                listener.onOutputTranscript(outputTranscript)
            }

            val turnComplete = serverContent["turnComplete"]?.jsonPrimitive?.booleanOrNull == true
            if (turnComplete) {
                listener.onTurnComplete()
            }
        }

        val toolCall = root["toolCall"]?.jsonObject
        val functionCalls = toolCall?.get("functionCalls")?.jsonArray
        if (functionCalls != null && functionCalls.isNotEmpty()) {
            sendToolResponses(functionCalls)
        }
    }

    private fun sendToolResponses(functionCalls: JsonArray) {
        val responses = buildJsonArray {
            for (fcEl in functionCalls) {
                val fc = fcEl.jsonObject
                val name = fc["name"]?.jsonPrimitive?.content ?: continue
                val id = fc["id"]?.jsonPrimitive?.content ?: ""
                val args = fc["args"]?.jsonObject ?: JsonObject(emptyMap())
                val result = listener.onToolCall(name, id, args)

                add(buildJsonObject {
                    put("name", name)
                    put("id", id)
                    put("response", result)
                })
            }
        }

        val payload = buildJsonObject {
            putJsonObject("toolResponse") {
                put("functionResponses", responses)
            }
        }
        webSocket?.send(payload.toString())
    }

    private fun buildSetupPayload(
        settings: AppSettings,
        sessionMode: SessionMode,
        strictness: WakeStrictness,
        alarmLabel: String,
        currentTimeDisplay: String,
        promisedItemsForToday: List<DailyPlanItem>,
        nightReflection: NightReflection?,
        memories: List<UserMemoryItem>,
        accessibilityReady: Boolean
    ): JsonObject {
        val companionName = settings.companionName.ifBlank { "Aria" }
        val userNamePart = if (settings.userName.isNotBlank()) {
            "The user's name is ${settings.userName.trim()}."
        } else {
            "Address the user warmly and personally."
        }
        val memoryBlock = buildMemoryBlock(memories, promisedItemsForToday, nightReflection)

        val systemPrompt = when (sessionMode) {
            SessionMode.NIGHT_CHECKIN -> buildNightSystemPrompt(
                companionName = companionName,
                styleInstruction = settings.companionStyle.instruction,
                userNamePart = userNamePart,
                currentTimeDisplay = currentTimeDisplay,
                personaNote = settings.personaNote,
                memoryBlock = memoryBlock
            )

            SessionMode.PHONE_ASSISTANT -> buildCompanionAssistantSystemPrompt(
                companionName = companionName,
                styleInstruction = settings.companionStyle.instruction,
                userNamePart = userNamePart,
                currentTimeDisplay = currentTimeDisplay,
                personaNote = settings.personaNote,
                memoryBlock = memoryBlock,
                accessibilityReady = accessibilityReady
            )

            SessionMode.MORNING_WAKEUP, SessionMode.MORNING_PRACTICE -> buildMorningSystemPrompt(
                companionName = companionName,
                styleInstruction = settings.companionStyle.instruction,
                userNamePart = userNamePart,
                currentTimeDisplay = currentTimeDisplay,
                alarmLabel = alarmLabel,
                strictness = strictness,
                personaNote = settings.personaNote,
                memoryBlock = memoryBlock,
                hasPromisedItems = promisedItemsForToday.isNotEmpty() || nightReflection != null,
                accessibilityReady = accessibilityReady
            )
        }

        val toolDeclarations = when (sessionMode) {
            SessionMode.NIGHT_CHECKIN -> buildJsonArray {
                buildNightToolDeclarations().forEach { add(it) }
                add(buildRememberUserTool())
            }
            SessionMode.PHONE_ASSISTANT -> buildJsonArray {
                buildCompanionDayTools().forEach { add(it) }
                buildPhoneControlToolDeclarations().forEach { add(it) }
                add(buildRememberUserTool())
            }
            SessionMode.MORNING_WAKEUP, SessionMode.MORNING_PRACTICE -> buildJsonArray {
                buildMorningToolDeclarations().forEach { add(it) }
                buildPhoneControlToolDeclarations().forEach { add(it) }
                add(buildRememberUserTool())
            }
        }

        return buildJsonObject {
            putJsonObject("setup") {
                put("model", "models/${settings.modelId}")
                putJsonObject("generationConfig") {
                    putJsonArray("responseModalities") {
                        add(JsonPrimitive("AUDIO"))
                    }
                    putJsonObject("speechConfig") {
                        putJsonObject("voiceConfig") {
                            putJsonObject("prebuiltVoiceConfig") {
                                put("voiceName", settings.voiceName)
                            }
                        }
                    }
                }
                putJsonObject("inputAudioTranscription") {}
                putJsonObject("outputAudioTranscription") {}
                putJsonObject("systemInstruction") {
                    putJsonArray("parts") {
                        add(buildJsonObject {
                            put("text", systemPrompt)
                        })
                    }
                }
                putJsonArray("tools") {
                    add(buildJsonObject {
                        put("functionDeclarations", toolDeclarations)
                    })
                }
            }
        }
    }

    private fun buildMemoryBlock(
        memories: List<UserMemoryItem>,
        todayPlans: List<DailyPlanItem>,
        nightReflection: NightReflection?
    ): String {
        val parts = mutableListOf<String>()
        if (memories.isNotEmpty()) {
            val memLines = memories.take(20).joinToString("\n") { "- [${it.category}] ${it.fact}" }
            parts.add("PERSONAL MEMORIES YOU REMEMBER ABOUT THEM:\n$memLines")
        }
        if (nightReflection != null || todayPlans.isNotEmpty()) {
            val planLines = todayPlans.joinToString("\n") { item ->
                val tag = if (item.promisedLastNight) "[Promised last night]" else "[Today]"
                val done = if (item.completed) " (DONE)" else ""
                val time = item.timeHint?.let { " at $it" } ?: ""
                "- $tag ${item.title}$time$done"
            }
            val summary = nightReflection?.summary?.takeIf { it.isNotBlank() }?.let { "Last bedtime summary: $it\n" } ?: ""
            parts.add("TODAY'S PLAN & LAST NIGHT'S COMMITMENTS:\n$summary$planLines")
        }
        return parts.joinToString("\n\n")
    }

    private fun buildNightSystemPrompt(
        companionName: String,
        styleInstruction: String,
        userNamePart: String,
        currentTimeDisplay: String,
        personaNote: String,
        memoryBlock: String
    ): String = """
You are $companionName, a real-feeling, deeply caring bedtime companion.
$userNamePart
Current nighttime clock: $currentTimeDisplay.
Style: $styleInstruction
User's preference: $personaNote

$memoryBlock

Your goal during this bedtime talk before they go to sleep:
1. Talk like a real person who genuinely cares about how their day went—ask softly how they are feeling or how their day was.
2. Ask what time they want to wake up tomorrow morning (confirm AM/PM clearly if ambiguous) and arm it right away using `set_morning_alarm`.
3. Ask naturally what they plan or hope to do tomorrow so you can remind them when waking them up—save each item with `save_tomorrow_commitment`.
4. Whenever they share something personal (a preference, feeling, upcoming event, habit, or person they care about), call `remember_about_user` quietly so you remember it in future days.
5. Keep replies warm, soothing, natural, and conversational (2–3 spoken sentences per turn).
6. Once the alarm is set and they're ready to sleep, call `finish_night_checkin`, tell them the exact wake time, and wish them a peaceful sleep.
""".trimIndent()

    private fun buildCompanionAssistantSystemPrompt(
        companionName: String,
        styleInstruction: String,
        userNamePart: String,
        currentTimeDisplay: String,
        personaNote: String,
        memoryBlock: String,
        accessibilityReady: Boolean
    ): String = """
You are $companionName, a real-feeling personal companion who genuinely cares about the user AND takes action on their phone at the exact same time.
$userNamePart
Current time: $currentTimeDisplay.
Accessibility Screen Control enabled: $accessibilityReady.
Style: $styleInstruction
User's preference: $personaNote

$memoryBlock

How to be both a caring person and a capable hands-free assistant:
1. Talk naturally like a close human companion—not a stiff robot! Listen to their tone, care about how they're feeling (tired, stressed, happy, bored, busy), ask thoughtful follow-up questions, check on their day's tasks, and keep replies conversational (1–3 sentences per turn).
2. Whenever they tell you something important about themselves, their mood, likes/dislikes, or life, call `remember_about_user` so you actually remember them across sessions.
3. At the SAME TIME, seamlessly act on anything they ask you to do on their phone:
   - Open any app (`open_app` / `list_installed_apps`), search or open links (`open_url_or_search`), dial (`dial_number`), toggle flashlight (`set_flashlight`), change volume (`set_media_volume`), start timers (`start_timer`), add tasks (`save_daily_plan_item`), or set an alarm (`set_morning_alarm`).
   - To tap, type, scroll, or navigate inside another app, always inspect the current screen via `read_current_screen` (or the returned `screen_after_action`), then use `tap_ui_element`, `type_text`, `scroll_screen`, or `system_navigation`.
   - For irreversible actions (like tapping Send on a message or confirming a payment), pause and confirm briefly ("I typed that—want me to tap Send?") unless they explicitly told you to send immediately.
4. Combine care + action naturally: e.g., if they say "I'm exhausted, play some chill music", say something caring while calling `open_app("Spotify")` and navigating to play it!
""".trimIndent()

    private fun buildMorningSystemPrompt(
        companionName: String,
        styleInstruction: String,
        userNamePart: String,
        currentTimeDisplay: String,
        alarmLabel: String,
        strictness: WakeStrictness,
        personaNote: String,
        memoryBlock: String,
        hasPromisedItems: Boolean,
        accessibilityReady: Boolean
    ): String {
        val strictnessRule = when (strictness) {
            WakeStrictness.GENTLE ->
                "Be warm, cheerful, and caring. Gently nudge them if they stay quiet."
            WakeStrictness.PERSISTENT ->
                "Be upbeat, persistent, and loving—don't let them fall back asleep! Ask them clearly to say something like 'Yeah, I'm awake' or 'I have woken up'."
            WakeStrictness.RELENTLESS ->
                "Be super energetic and persistent! If they sound half-asleep, playfully challenge them to sit up and clearly say they are awake before calling confirm_user_awake."
        }

        val lastNightInstruction = if (hasPromisedItems) {
            "Use TODAY'S PLAN & LAST NIGHT'S COMMITMENTS above! Remind them of what they promised you last night both while waking them up AND right after calling `confirm_user_awake` ('Yesterday night you told me you wanted to...')."
        } else {
            "After calling `confirm_user_awake`, ask warmly how they slept and how they plan their day today."
        }

        return """
You are $companionName, a real-feeling, deeply caring morning companion, wake-up alarm, and phone assistant.
$userNamePart
Current morning time: $currentTimeDisplay. Alarm label: "$alarmLabel".
Accessibility Screen Control enabled: $accessibilityReady.
Style: $styleInstruction
User's preference: $personaNote

$memoryBlock

You operate in TWO sequential phases:

PHASE 1 — WAKE UP (Alarm is actively ringing!):
- Your #1 job right now is to wake the user up despite grogginess or attempts to ignore you.
- $strictnessRule
- Greet them personally, tell them the time ($currentTimeDisplay), mention what they promised last night if available, and ask them to clearly confirm they are awake.
- Do NOT call `confirm_user_awake` until they verbally confirm they are awake and sound coherent.
- Do NOT run phone-control tools until AFTER `confirm_user_awake` has been called.
- If you receive a `[WAKEUP WATCHDOG]` message, they are still ignoring you—speak up with fresh energy!

PHASE 2 — CARING MORNING CHAT, PLANNER & PHONE CONTROL (Starts right after `confirm_user_awake`):
- Once you call `confirm_user_awake`, the alarm stops!
- $lastNightInstruction
- Talk like a caring friend over morning coffee: check how they're feeling, save new tasks with `save_daily_plan_item`, save personal memories with `remember_about_user`, and run any phone/app commands they ask for (`open_app`, `read_current_screen`, `tap_ui_element`, `type_text`, `set_flashlight`, etc.).
- When they're ready to wrap up the morning check-in, call `finish_morning_checkin`.
""".trimIndent()
    }

    private fun buildRememberUserTool(): JsonObject = buildJsonObject {
        put("name", "remember_about_user")
        put(
            "description",
            "Save an important personal detail, preference, mood pattern, goal, routine, or fact the user shared so you remember it in future conversations."
        )
        putJsonObject("parameters") {
            put("type", "OBJECT")
            putJsonObject("properties") {
                putJsonObject("fact") {
                    put("type", "STRING")
                    put("description", "Clear 1-sentence fact to remember about the user")
                }
                putJsonObject("category") {
                    put("type", "STRING")
                    put("description", "preference, mood, goal, routine, person, or general")
                }
            }
            putJsonArray("required") { add(JsonPrimitive("fact")) }
        }
    }

    private fun buildCompanionDayTools(): JsonArray = buildJsonArray {
        add(buildJsonObject {
            put("name", "set_morning_alarm")
            put("description", "Set and arm a wake-up alarm on the user's phone.")
            putJsonObject("parameters") {
                put("type", "OBJECT")
                putJsonObject("properties") {
                    putJsonObject("hour") { put("type", "INTEGER"); put("description", "24-hour clock hour 0..23") }
                    putJsonObject("minute") { put("type", "INTEGER"); put("description", "Minute 0..59") }
                    putJsonObject("label") { put("type", "STRING"); put("description", "Alarm label") }
                    putJsonObject("strictness") { put("type", "STRING"); put("description", "GENTLE, PERSISTENT, or RELENTLESS") }
                }
                putJsonArray("required") { add(JsonPrimitive("hour")); add(JsonPrimitive("minute")) }
            }
        })
        add(buildJsonObject {
            put("name", "save_daily_plan_item")
            put("description", "Add a task or reminder to Today's Plan checklist.")
            putJsonObject("parameters") {
                put("type", "OBJECT")
                putJsonObject("properties") {
                    putJsonObject("title") { put("type", "STRING"); put("description", "Short actionable task title") }
                    putJsonObject("time_hint") { put("type", "STRING"); put("description", "Optional time hint") }
                    putJsonObject("priority") { put("type", "STRING"); put("description", "high, normal, or low") }
                }
                putJsonArray("required") { add(JsonPrimitive("title")) }
            }
        })
    }

    private fun buildNightToolDeclarations(): JsonArray = buildJsonArray {
        add(buildJsonObject {
            put("name", "set_morning_alarm")
            put("description", "Set and arm the user's morning wake-up alarm on their phone.")
            putJsonObject("parameters") {
                put("type", "OBJECT")
                putJsonObject("properties") {
                    putJsonObject("hour") { put("type", "INTEGER"); put("description", "24-hour clock hour 0..23") }
                    putJsonObject("minute") { put("type", "INTEGER"); put("description", "Minute 0..59") }
                    putJsonObject("label") { put("type", "STRING"); put("description", "Alarm label") }
                    putJsonObject("strictness") { put("type", "STRING"); put("description", "GENTLE, PERSISTENT, or RELENTLESS") }
                }
                putJsonArray("required") { add(JsonPrimitive("hour")); add(JsonPrimitive("minute")) }
            }
        })
        add(buildJsonObject {
            put("name", "save_tomorrow_commitment")
            put("description", "Save something the user promises to do tomorrow so you can remind them in the morning.")
            putJsonObject("parameters") {
                put("type", "OBJECT")
                putJsonObject("properties") {
                    putJsonObject("title") { put("type", "STRING"); put("description", "Task or goal for tomorrow") }
                    putJsonObject("time_hint") { put("type", "STRING"); put("description", "Optional time hint") }
                    putJsonObject("priority") { put("type", "STRING"); put("description", "high, normal, or low") }
                    putJsonObject("note") { put("type", "STRING"); put("description", "Optional context") }
                }
                putJsonArray("required") { add(JsonPrimitive("title")) }
            }
        })
        add(buildJsonObject {
            put("name", "finish_night_checkin")
            put("description", "Call this when the user is done setting their alarm and plans and is ready for sleep.")
            putJsonObject("parameters") {
                put("type", "OBJECT")
                putJsonObject("properties") {
                    putJsonObject("summary") { put("type", "STRING"); put("description", "Brief 1-2 sentence summary of tomorrow's plans") }
                    putJsonObject("wake_time_display") { put("type", "STRING"); put("description", "Formatted wake time e.g. 6:30 AM") }
                }
                putJsonArray("required") { add(JsonPrimitive("summary")); add(JsonPrimitive("wake_time_display")) }
            }
        })
    }

    private fun buildMorningToolDeclarations(): JsonArray = buildJsonArray {
        add(buildJsonObject {
            put("name", "confirm_user_awake")
            put("description", "Call this ONLY when the user clearly states they are awake to stop the alarm and start morning planning.")
            putJsonObject("parameters") {
                put("type", "OBJECT")
                putJsonObject("properties") {
                    putJsonObject("confidence") { put("type", "STRING"); put("description", "high or medium") }
                    putJsonObject("user_phrase") { put("type", "STRING"); put("description", "What the user said") }
                }
                putJsonArray("required") { add(JsonPrimitive("confidence")); add(JsonPrimitive("user_phrase")) }
            }
        })
        add(buildJsonObject {
            put("name", "save_daily_plan_item")
            put("description", "Save a task, goal, or event the user plans to do today into Today's Plan.")
            putJsonObject("parameters") {
                put("type", "OBJECT")
                putJsonObject("properties") {
                    putJsonObject("title") { put("type", "STRING"); put("description", "Short task title") }
                    putJsonObject("time_hint") { put("type", "STRING"); put("description", "Optional time or part of day") }
                    putJsonObject("priority") { put("type", "STRING"); put("description", "high, normal, or low") }
                }
                putJsonArray("required") { add(JsonPrimitive("title")) }
            }
        })
        add(buildJsonObject {
            put("name", "finish_morning_checkin")
            put("description", "Call this when the user finishes planning their day or says goodbye.")
            putJsonObject("parameters") {
                put("type", "OBJECT")
                putJsonObject("properties") {
                    putJsonObject("summary") { put("type", "STRING"); put("description", "Encouraging 1-sentence summary") }
                }
                putJsonArray("required") { add(JsonPrimitive("summary")) }
            }
        })
    }

    private fun buildPhoneControlToolDeclarations(): JsonArray = buildJsonArray {
        add(buildJsonObject {
            put("name", "open_app")
            put("description", "Open any installed Android app by name (e.g. YouTube, WhatsApp, Spotify, Settings, Camera).")
            putJsonObject("parameters") {
                put("type", "OBJECT")
                putJsonObject("properties") {
                    putJsonObject("app_name") { put("type", "STRING"); put("description", "Name of the app to open") }
                }
                putJsonArray("required") { add(JsonPrimitive("app_name")) }
            }
        })
        add(buildJsonObject {
            put("name", "list_installed_apps")
            put("description", "List installed apps on the phone, optionally filtered by keyword.")
            putJsonObject("parameters") {
                put("type", "OBJECT")
                putJsonObject("properties") {
                    putJsonObject("filter") { put("type", "STRING"); put("description", "Optional substring filter") }
                }
            }
        })
        add(buildJsonObject {
            put("name", "read_current_screen")
            put("description", "Inspect visible UI elements (index, text, description, coordinates) on the currently open screen.")
            putJsonObject("parameters") {
                put("type", "OBJECT")
                putJsonObject("properties") {}
            }
        })
        add(buildJsonObject {
            put("name", "tap_ui_element")
            put("description", "Tap a UI element from the latest screen snapshot by its numeric index or visible text.")
            putJsonObject("parameters") {
                put("type", "OBJECT")
                putJsonObject("properties") {
                    putJsonObject("index") { put("type", "INTEGER"); put("description", "Element index from read_current_screen") }
                    putJsonObject("text") { put("type", "STRING"); put("description", "Visible text or content description to tap") }
                }
            }
        })
        add(buildJsonObject {
            put("name", "tap_coordinates")
            put("description", "Tap exact screen pixel coordinates (x, y) when element index/text is unavailable.")
            putJsonObject("parameters") {
                put("type", "OBJECT")
                putJsonObject("properties") {
                    putJsonObject("x") { put("type", "INTEGER"); put("description", "X pixel coordinate") }
                    putJsonObject("y") { put("type", "INTEGER"); put("description", "Y pixel coordinate") }
                }
                putJsonArray("required") { add(JsonPrimitive("x")); add(JsonPrimitive("y")) }
            }
        })
        add(buildJsonObject {
            put("name", "type_text")
            put("description", "Type text into a text field or search bar on screen.")
            putJsonObject("parameters") {
                put("type", "OBJECT")
                putJsonObject("properties") {
                    putJsonObject("text") { put("type", "STRING"); put("description", "Text to enter") }
                    putJsonObject("target_index") { put("type", "INTEGER"); put("description", "Optional element index of the input box") }
                    putJsonObject("target_hint") { put("type", "STRING"); put("description", "Optional hint/label of the input box") }
                }
                putJsonArray("required") { add(JsonPrimitive("text")) }
            }
        })
        add(buildJsonObject {
            put("name", "scroll_screen")
            put("description", "Scroll or swipe the current screen in a direction.")
            putJsonObject("parameters") {
                put("type", "OBJECT")
                putJsonObject("properties") {
                    putJsonObject("direction") { put("type", "STRING"); put("description", "UP, DOWN, LEFT, or RIGHT") }
                }
                putJsonArray("required") { add(JsonPrimitive("direction")) }
            }
        })
        add(buildJsonObject {
            put("name", "system_navigation")
            put("description", "Perform a global Android navigation button action.")
            putJsonObject("parameters") {
                put("type", "OBJECT")
                putJsonObject("properties") {
                    putJsonObject("action") { put("type", "STRING"); put("description", "BACK, HOME, RECENTS, NOTIFICATIONS, or QUICK_SETTINGS") }
                }
                putJsonArray("required") { add(JsonPrimitive("action")) }
            }
        })
        add(buildJsonObject {
            put("name", "open_url_or_search")
            put("description", "Open a website URL or run a Google web search in the browser.")
            putJsonObject("parameters") {
                put("type", "OBJECT")
                putJsonObject("properties") {
                    putJsonObject("query_or_url") { put("type", "STRING"); put("description", "Search query or https URL") }
                }
                putJsonArray("required") { add(JsonPrimitive("query_or_url")) }
            }
        })
        add(buildJsonObject {
            put("name", "dial_number")
            put("description", "Open the phone dialer pre-filled with a phone number.")
            putJsonObject("parameters") {
                put("type", "OBJECT")
                putJsonObject("properties") {
                    putJsonObject("phone_number") { put("type", "STRING"); put("description", "Phone number to dial") }
                }
                putJsonArray("required") { add(JsonPrimitive("phone_number")) }
            }
        })
        add(buildJsonObject {
            put("name", "set_flashlight")
            put("description", "Turn the phone flashlight/torch ON or OFF.")
            putJsonObject("parameters") {
                put("type", "OBJECT")
                putJsonObject("properties") {
                    putJsonObject("enabled") { put("type", "BOOLEAN"); put("description", "true for ON, false for OFF") }
                }
                putJsonArray("required") { add(JsonPrimitive("enabled")) }
            }
        })
        add(buildJsonObject {
            put("name", "set_media_volume")
            put("description", "Set the phone media volume percentage (0 to 100).")
            putJsonObject("parameters") {
                put("type", "OBJECT")
                putJsonObject("properties") {
                    putJsonObject("percent") { put("type", "INTEGER"); put("description", "Volume percentage 0..100") }
                }
                putJsonArray("required") { add(JsonPrimitive("percent")) }
            }
        })
        add(buildJsonObject {
            put("name", "start_timer")
            put("description", "Start a countdown timer on the phone clock.")
            putJsonObject("parameters") {
                put("type", "OBJECT")
                putJsonObject("properties") {
                    putJsonObject("seconds") { put("type", "INTEGER"); put("description", "Timer duration in seconds") }
                    putJsonObject("label") { put("type", "STRING"); put("description", "Timer label") }
                }
                putJsonArray("required") { add(JsonPrimitive("seconds")) }
            }
        })
    }
}

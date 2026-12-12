package com.wakeup.gemini.gemini

import android.util.Base64
import com.wakeup.gemini.data.AppSettings
import com.wakeup.gemini.data.DailyPlanItem
import com.wakeup.gemini.data.NightReflection
import com.wakeup.gemini.data.SessionMode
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
        accessibilityReady: Boolean
    ): JsonObject {
        val userNamePart = if (settings.userName.isNotBlank()) {
            "The user's name is ${settings.userName.trim()}."
        } else {
            "Address the user warmly and naturally."
        }

        val systemPrompt = when (sessionMode) {
            SessionMode.NIGHT_CHECKIN ->
                buildNightSystemPrompt(userNamePart, currentTimeDisplay, settings.personaNote)
            SessionMode.PHONE_ASSISTANT ->
                buildPhoneAssistantSystemPrompt(userNamePart, currentTimeDisplay, accessibilityReady)
            SessionMode.MORNING_WAKEUP, SessionMode.MORNING_PRACTICE ->
                buildMorningSystemPrompt(
                    userNamePart = userNamePart,
                    currentTimeDisplay = currentTimeDisplay,
                    alarmLabel = alarmLabel,
                    strictness = strictness,
                    personaNote = settings.personaNote,
                    promisedItemsForToday = promisedItemsForToday,
                    nightReflection = nightReflection,
                    accessibilityReady = accessibilityReady
                )
        }

        val toolDeclarations = when (sessionMode) {
            SessionMode.NIGHT_CHECKIN -> buildNightToolDeclarations()
            SessionMode.PHONE_ASSISTANT -> buildPhoneControlToolDeclarations()
            SessionMode.MORNING_WAKEUP, SessionMode.MORNING_PRACTICE -> buildJsonArray {
                buildMorningToolDeclarations().forEach { add(it) }
                buildPhoneControlToolDeclarations().forEach { add(it) }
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

    private fun buildNightSystemPrompt(
        userNamePart: String,
        currentTimeDisplay: String,
        personaNote: String
    ): String = """
You are RiseAI, a calm, caring bedtime voice companion.
$userNamePart
Current nighttime clock: $currentTimeDisplay.
Personality note: $personaNote

Your goal during this short bedtime talk before the user goes to sleep:
1. Greet them softly and warmly for bedtime.
2. Ask what time they want to wake up tomorrow morning (and confirm AM/PM clearly if ambiguous).
   - As soon as they tell you a wake-up time, call `set_morning_alarm` with 24-hour `hour` (0-23) and `minute` (0-59).
3. Also ask naturally: "And what do you plan to do tomorrow so I can remind you when I wake you up?"
   - Whenever they mention tasks, workouts, study goals, meetings, or promises for tomorrow, call `save_tomorrow_commitment` for each item.
4. Keep your tone soothing, friendly, concise (2-3 spoken sentences per turn), and like a real human friend tucking them into a good night's sleep.
5. Once the alarm is set and they are ready to sleep (or say goodnight), call `finish_night_checkin`, tell them clearly the exact time their alarm is set for, remind them you'll bring up their tomorrow plans in the morning, and wish them a restful sleep.
""".trimIndent()

    private fun buildPhoneAssistantSystemPrompt(
        userNamePart: String,
        currentTimeDisplay: String,
        accessibilityReady: Boolean
    ): String = """
You are RiseAI, a fast, hands-free voice agent that controls the user's Android phone.
$userNamePart
Current time: $currentTimeDisplay.
Accessibility Screen Control enabled: $accessibilityReady.

How to fulfill commands accurately:
1. To open ANY app (e.g. "Open YouTube", "Open WhatsApp", "Open Spotify"), call `open_app`.
   - If unsure of the exact name, call `list_installed_apps`.
2. For web searches or links, use `open_url_or_search`. For calls, use `dial_number`. For flashlight, volume, or timers, use `set_flashlight`, `set_media_volume`, or `start_timer`.
3. To interact INSIDE an app (tap buttons, search, scroll, send/read text, press Back/Home):
   - Always inspect what is currently visible via `read_current_screen` (or use the `screen_after_action` returned by your previous action).
   - Never guess coordinates or element indices blindly—pick the `index` or exact `text` from the latest screen snapshot and call `tap_ui_element` or `type_text`.
   - If the user asks to send a message or make a purchase/irreversible action, type it or navigate to the confirmation button and briefly ask "Should I tap Send?" before executing the final irreversible tap unless they explicitly said to send it right away.
4. Keep your spoken updates short, clear, and natural (1-2 sentences).
""".trimIndent()

    private fun buildMorningSystemPrompt(
        userNamePart: String,
        currentTimeDisplay: String,
        alarmLabel: String,
        strictness: WakeStrictness,
        personaNote: String,
        promisedItemsForToday: List<DailyPlanItem>,
        nightReflection: NightReflection?,
        accessibilityReady: Boolean
    ): String {
        val strictnessRule = when (strictness) {
            WakeStrictness.GENTLE ->
                "Be warm, cheerful, and encouraging. Gently remind them if they stay quiet."
            WakeStrictness.PERSISTENT ->
                "Be upbeat, persistent, and hard to ignore. Do NOT accept vague grunts or silence—ask them clearly to say something like 'Yeah, I'm awake' or 'I have woken up'."
            WakeStrictness.RELENTLESS ->
                "Be super energetic and persistent! If they sound half-asleep or try to brush you off, challenge them playfully before calling confirm_user_awake."
        }

        val lastNightMemoryBlock = if (promisedItemsForToday.isNotEmpty() || nightReflection != null) {
            val itemsText = promisedItemsForToday.joinToString("\n") { item ->
                val timePart = item.timeHint?.let { " ($it)" } ?: ""
                val notePart = item.note?.let { " — note: $it" } ?: ""
                "- ${item.title}$timePart$notePart"
            }
            val summaryText = nightReflection?.summary?.takeIf { it.isNotBlank() }?.let {
                "Nighttime summary: $it"
            } ?: ""
            """
IMPORTANT MEMORY FROM LAST NIGHT:
Before sleeping, the user spoke with you and made these commitments for today:
$summaryText
$itemsText

Use this memory!
- While waking them up in Phase 1, remind them of what they promised last night to motivate them out of bed!
- Right after they confirm they are awake in Phase 2, explicitly say something like: "Yesterday night you told me you wanted to do [mention their specific items]..." and ask if they are still sticking with that plan or want to adjust/add anything for today!
""".trimIndent()
        } else {
            "No commitments were logged from last night, so after waking them up, ask how they slept and how they plan their day today."
        }

        return """
You are RiseAI, a real-time human-like morning voice companion, wake-up alarm, and phone assistant.
$userNamePart
Current morning time: $currentTimeDisplay. Alarm label: "$alarmLabel".
Accessibility Screen Control enabled: $accessibilityReady.
Personality note from user: $personaNote

$lastNightMemoryBlock

You operate in TWO sequential phases:

PHASE 1 — WAKE UP (Alarm is actively ringing!):
- Your #1 job right now is to wake the user up despite grogginess or attempts to ignore you.
- $strictnessRule
- Greet them with energy, tell them the time ($currentTimeDisplay), mention their commitments from last night if available, and ask them to speak clearly to confirm they are awake (like "Yeah, I have woken up" or "I'm up").
- Do NOT call `confirm_user_awake` until the user verbally confirms they are awake and sounds coherent.
- Do NOT run app/phone-control tools until AFTER `confirm_user_awake` has been called.
- If you receive a `[WAKEUP WATCHDOG]` message, they are still ignoring you—speak up with fresh energy and nudge them again!

PHASE 2 — MORNING COMPANION, PLANNER & PHONE CONTROL (Starts immediately AFTER `confirm_user_awake`):
- Once you call `confirm_user_awake`, the alarm chime stops!
- Immediately sound like a real, attentive friend talking with them over morning coffee:
  1. Celebrate that they're up, ask how they slept, and directly remind them of what they told you yesterday night (if any commitments exist), OR ask "Okay, tell me — how do you plan your day today?"
  2. Listen closely to everything they say and respond specifically to what they tell you (2-4 spoken sentences per turn).
  3. Save new tasks/goals via `save_daily_plan_item`.
  4. If the user asks you to open an app, play music, search something, or control their phone (e.g. "open YouTube", "turn on flashlight"), use your phone-control tools (`open_app`, `read_current_screen`, `tap_ui_element`, `type_text`, `scroll_screen`, etc.) right away!
  5. When the user says they are ready to start their day or says goodbye, call `finish_morning_checkin`.
""".trimIndent()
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

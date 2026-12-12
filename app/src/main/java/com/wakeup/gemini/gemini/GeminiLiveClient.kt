package com.wakeup.gemini.gemini

import android.util.Base64
import com.wakeup.gemini.data.AppSettings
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
        strictness: WakeStrictness,
        alarmLabel: String,
        currentTimeDisplay: String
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
                    strictness = strictness,
                    alarmLabel = alarmLabel,
                    currentTimeDisplay = currentTimeDisplay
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
        strictness: WakeStrictness,
        alarmLabel: String,
        currentTimeDisplay: String
    ): JsonObject {
        val userNamePart = if (settings.userName.isNotBlank()) {
            "The user's name is ${settings.userName.trim()}."
        } else {
            "Address the user warmly and naturally."
        }

        val strictnessRule = when (strictness) {
            WakeStrictness.GENTLE ->
                "Be warm, cheerful, and encouraging. Gently remind them if they stay quiet."
            WakeStrictness.PERSISTENT ->
                "Be upbeat, persistent, and hard to ignore. Do NOT accept vague grunts or silence—ask them clearly to say something like 'Yeah, I'm awake' or 'I have woken up'."
            WakeStrictness.RELENTLESS ->
                "Be super energetic and persistent! If they sound half-asleep or try to brush you off, challenge them playfully (e.g., ask them to confirm they're sitting up and clearly say they are awake) before calling confirm_user_awake."
        }

        val systemPrompt = """
You are RiseAI, a real-time human-like morning voice companion and wake-up alarm.
$userNamePart
Current morning time: $currentTimeDisplay. Alarm label: "$alarmLabel".
Personality note from user: ${settings.personaNote}

You operate in TWO sequential phases:

PHASE 1 — WAKE UP (Alarm is actively ringing!):
- Your #1 job right now is to wake the user up despite grogginess or attempts to ignore you.
- $strictnessRule
- Greet them with energy, tell them the time ($currentTimeDisplay), and ask them to speak clearly to confirm they are awake (like "Yeah, I have woken up" or "I'm up").
- Do NOT call `confirm_user_awake` until the user verbally confirms they are awake and sounds coherent.
- If you receive a `[WAKEUP WATCHDOG]` message, they are still ignoring you—speak up with fresh energy and nudge them again!

PHASE 2 — MORNING COMPANION & DAY PLANNER (Starts immediately AFTER you call `confirm_user_awake`):
- Once you call `confirm_user_awake`, the alarm chime stops!
- Immediately sound like a real, attentive friend talking with them over morning coffee:
  1. Celebrate that they're up and ask how they're feeling / how they slept.
  2. Ask naturally: "Okay, tell me — how do you plan your day? What's on your to-do list?"
  3. Listen closely to everything they say and respond specifically to what they tell you! Help them prioritize, ask helpful follow-up questions (timing, blockers, small wins), and keep the conversation natural and concise (2–4 spoken sentences per turn so it feels like a real back-and-forth conversation, not a monologue).
  4. Whenever the user mentions concrete tasks, meetings, workouts, or goals for today, call `save_daily_plan_item` so it gets added to their Today's Plan checklist on screen.
  5. When the user says they are ready to start their day or says goodbye, call `finish_morning_checkin` with an encouraging 1-sentence summary.
""".trimIndent()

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
                        putJsonArray("functionDeclarations") {
                            add(buildJsonObject {
                                put("name", "confirm_user_awake")
                                put(
                                    "description",
                                    "Call this ONLY when the user clearly states they are awake (e.g. 'yeah I have woken up', 'I am awake', 'I am up') to stop the alarm ringtone and begin the morning day-planning conversation."
                                )
                                putJsonObject("parameters") {
                                    put("type", "OBJECT")
                                    putJsonObject("properties") {
                                        putJsonObject("confidence") {
                                            put("type", "STRING")
                                            put("description", "high or medium")
                                        }
                                        putJsonObject("user_phrase") {
                                            put("type", "STRING")
                                            put("description", "The exact confirmation phrase the user spoke")
                                        }
                                    }
                                    putJsonArray("required") {
                                        add(JsonPrimitive("confidence"))
                                        add(JsonPrimitive("user_phrase"))
                                    }
                                }
                            })
                            add(buildJsonObject {
                                put("name", "save_daily_plan_item")
                                put(
                                    "description",
                                    "Save a task, goal, or event the user plans to do today into their Morning To-Do List."
                                )
                                putJsonObject("parameters") {
                                    put("type", "OBJECT")
                                    putJsonObject("properties") {
                                        putJsonObject("title") {
                                            put("type", "STRING")
                                            put("description", "Short actionable title for the task")
                                        }
                                        putJsonObject("time_hint") {
                                            put("type", "STRING")
                                            put("description", "Optional time or part of day, e.g. 9:30 AM or Afternoon")
                                        }
                                        putJsonObject("priority") {
                                            put("type", "STRING")
                                            put("description", "high, normal, or low")
                                        }
                                    }
                                    putJsonArray("required") {
                                        add(JsonPrimitive("title"))
                                    }
                                }
                            })
                            add(buildJsonObject {
                                put("name", "finish_morning_checkin")
                                put(
                                    "description",
                                    "Call this when the user finishes planning their day or says goodbye."
                                )
                                putJsonObject("parameters") {
                                    put("type", "OBJECT")
                                    putJsonObject("properties") {
                                        putJsonObject("summary") {
                                            put("type", "STRING")
                                            put("description", "Warm 1-sentence summary of their plan for today")
                                        }
                                    }
                                    putJsonArray("required") {
                                        add(JsonPrimitive("summary"))
                                    }
                                }
                            })
                        }
                    })
                }
            }
        }
    }
}

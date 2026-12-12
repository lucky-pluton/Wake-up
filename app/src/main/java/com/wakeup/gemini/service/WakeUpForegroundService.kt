package com.wakeup.gemini.service

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.wakeup.gemini.WakeUpApp
import com.wakeup.gemini.alarm.AlarmScheduler
import com.wakeup.gemini.audio.LiveAudioEngine
import com.wakeup.gemini.data.AlarmConfig
import com.wakeup.gemini.data.NightReflection
import com.wakeup.gemini.data.SessionMode
import com.wakeup.gemini.data.Speaker
import com.wakeup.gemini.data.WakePhase
import com.wakeup.gemini.data.WakeStrictness
import com.wakeup.gemini.gemini.GeminiLiveClient
import com.wakeup.gemini.ui.wakeup.WakeUpActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale

class WakeUpForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var app: WakeUpApp
    private lateinit var soundController: AlarmSoundController
    private lateinit var audioEngine: LiveAudioEngine
    private lateinit var geminiClient: GeminiLiveClient

    private var wakeLock: PowerManager.WakeLock? = null
    private var watchdogJob: Job? = null
    private var levelForwardJob: Job? = null
    private var currentStrictness: WakeStrictness = WakeStrictness.PERSISTENT
    private var currentMode: SessionMode = SessionMode.MORNING_WAKEUP

    override fun onCreate() {
        super.onCreate()
        app = applicationContext as WakeUpApp
        soundController = AlarmSoundController(this)
        audioEngine = LiveAudioEngine(this)
        geminiClient = GeminiLiveClient(geminiListener)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_WAKEUP, ACTION_START_PRACTICE, ACTION_START_NIGHT_CHECKIN -> {
                currentMode = when (intent.action) {
                    ACTION_START_NIGHT_CHECKIN -> SessionMode.NIGHT_CHECKIN
                    ACTION_START_PRACTICE -> SessionMode.MORNING_PRACTICE
                    else -> SessionMode.MORNING_WAKEUP
                }
                val defaultLabel = if (currentMode == SessionMode.NIGHT_CHECKIN) {
                    "Bedtime Check-In"
                } else {
                    "Morning Wake-Up"
                }
                val label = intent.getStringExtra(AlarmScheduler.EXTRA_ALARM_LABEL) ?: defaultLabel
                val strictnessName = intent.getStringExtra(AlarmScheduler.EXTRA_ALARM_STRICTNESS)
                currentStrictness = strictnessName?.let {
                    runCatching { WakeStrictness.valueOf(it) }.getOrNull()
                } ?: WakeStrictness.PERSISTENT

                beginSession(label)
            }

            ACTION_TOGGLE_MUTE -> {
                val nextMuted = !WakeUpSessionState.isMuted.value
                WakeUpSessionState.setMuted(nextMuted)
                audioEngine.setMuted(nextMuted)
                if (nextMuted) {
                    geminiClient.sendAudioStreamEnd()
                }
            }

            ACTION_SEND_TEXT -> {
                val text = intent.getStringExtra(EXTRA_USER_TEXT)
                if (!text.isNullOrBlank()) {
                    WakeUpSessionState.appendTranscript(Speaker.USER, text)
                    geminiClient.sendRealtimeText(text)
                }
            }

            ACTION_FORCE_STOP -> {
                stopSessionAndSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun beginSession(label: String) {
        acquireWakeLock()

        val initialPhase = if (currentMode == SessionMode.NIGHT_CHECKIN) {
            WakePhase.NIGHT_TALKING
        } else {
            WakePhase.RINGING_AND_CALLING
        }
        val defaultWakeDate = app.repository.resolveUpcomingWakeDateIso(7, 0)
        WakeUpSessionState.resetForNewSession(label, initialPhase, defaultWakeDate)

        val notification = when (currentMode) {
            SessionMode.NIGHT_CHECKIN -> buildNotification(
                title = "RiseAI — Bedtime Talk",
                body = "Set tomorrow's alarm & share your plan before sleep"
            )
            SessionMode.MORNING_PRACTICE -> buildNotification(
                title = "RiseAI Morning Practice",
                body = "Say \"Yeah, I have woken up\" to start planning your day"
            )
            SessionMode.MORNING_WAKEUP -> buildNotification(
                title = "RiseAI — Time to Wake Up!",
                body = "Say \"Yeah, I have woken up\" to start planning your day"
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        launchWakeUpActivity()

        if (currentMode != SessionMode.NIGHT_CHECKIN) {
            val initialVol = when {
                currentMode == SessionMode.MORNING_PRACTICE -> 0.20f
                currentStrictness == WakeStrictness.RELENTLESS -> 0.65f
                currentStrictness == WakeStrictness.PERSISTENT -> 0.45f
                else -> 0.30f
            }
            soundController.startAlarm(initialVol)
        }

        val apiKey = app.repository.apiKey.value
        val hasMicPermission = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (apiKey.isBlank()) {
            if (currentMode == SessionMode.NIGHT_CHECKIN) {
                WakeUpSessionState.setError("No Gemini API key configured. Add your key in Settings.")
                WakeUpSessionState.setPhase(WakePhase.NIGHT_COMPLETED)
            } else {
                WakeUpSessionState.setPhase(WakePhase.OFFLINE_FALLBACK)
                WakeUpSessionState.setError("No Gemini API key configured. Use Settings to add your key.")
            }
            return
        }

        if (!hasMicPermission) {
            if (currentMode == SessionMode.NIGHT_CHECKIN) {
                WakeUpSessionState.setError("Microphone permission is required for voice talk.")
                WakeUpSessionState.setPhase(WakePhase.NIGHT_COMPLETED)
            } else {
                WakeUpSessionState.setPhase(WakePhase.OFFLINE_FALLBACK)
                WakeUpSessionState.setError("Microphone permission is required for voice wake-up.")
            }
            return
        }

        levelForwardJob?.cancel()
        levelForwardJob = serviceScope.launch {
            launch {
                audioEngine.micLevel.collect { WakeUpSessionState.updateMicLevel(it) }
            }
            launch {
                audioEngine.speakerLevel.collect { WakeUpSessionState.updateSpeakerLevel(it) }
            }
        }

        val nowText = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())
        val todayIso = LocalDate.now().toString()
        val promisedItems = if (currentMode != SessionMode.NIGHT_CHECKIN) {
            app.repository.getPlansForDate(todayIso)
        } else {
            emptyList()
        }
        val reflection = if (currentMode != SessionMode.NIGHT_CHECKIN) {
            app.repository.nightReflection.value
        } else {
            null
        }

        geminiClient.connect(
            apiKey = apiKey,
            settings = app.repository.settings.value,
            sessionMode = currentMode,
            strictness = currentStrictness,
            alarmLabel = label,
            currentTimeDisplay = nowText,
            promisedItemsForToday = promisedItems,
            nightReflection = reflection
        )
    }

    private fun launchWakeUpActivity() {
        val intent = Intent(this, WakeUpActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            )
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
        }
    }

    private fun buildNotification(title: String, body: String): Notification {
        val fullScreenIntent = Intent(this, WakeUpActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val fullScreenPendingIntent = PendingIntent.getActivity(
            this,
            9001,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, WakeUpApp.CHANNEL_ALARM_WAKEUP)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(fullScreenPendingIntent)
            .setFullScreenIntent(fullScreenPendingIntent, currentMode != SessionMode.NIGHT_CHECKIN)
            .build()
    }

    private fun startEscalationWatchdog() {
        watchdogJob?.cancel()
        val intervalMs = when (currentStrictness) {
            WakeStrictness.GENTLE -> 25_000L
            WakeStrictness.PERSISTENT -> 18_000L
            WakeStrictness.RELENTLESS -> 12_000L
        }

        watchdogJob = serviceScope.launch {
            var count = 0
            while (isActive && WakeUpSessionState.phase.value == WakePhase.RINGING_AND_CALLING) {
                delay(intervalMs)
                if (WakeUpSessionState.phase.value != WakePhase.RINGING_AND_CALLING) break

                count++
                WakeUpSessionState.setEscalationCount(count)

                soundController.escalate(0.15f)
                soundController.duckForVoice(false)
                delay(3_500L)
                if (WakeUpSessionState.phase.value != WakePhase.RINGING_AND_CALLING) break
                soundController.duckForVoice(true)

                geminiClient.sendRealtimeText(
                    "[WAKEUP WATCHDOG #$count: The user is still ignoring you and has not confirmed they are awake. Speak firmly with upbeat energy and ask them to clearly say 'Yeah, I have woken up'.]"
                )
            }
        }
    }

    private val geminiListener = object : GeminiLiveClient.Listener {
        override fun onSetupComplete() {
            serviceScope.launch {
                WakeUpSessionState.setConnected(true)
                val nowText = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())

                if (currentMode == SessionMode.NIGHT_CHECKIN) {
                    WakeUpSessionState.appendTranscript(
                        Speaker.SYSTEM,
                        "Bedtime voice chat connected — tell RiseAI when to wake you up."
                    )
                    audioEngine.start { pcmChunk ->
                        geminiClient.sendAudioChunk(pcmChunk)
                    }
                    geminiClient.sendRealtimeText(
                        "The user just started their bedtime talk at $nowText. Greet them softly, ask what time they want their wake-up alarm set for tomorrow morning, and ask what they plan to do tomorrow so you can remind them when they wake up."
                    )
                } else {
                    WakeUpSessionState.appendTranscript(
                        Speaker.SYSTEM,
                        "Connected to Gemini Live — listening..."
                    )
                    delay(2_200L)
                    soundController.duckForVoice(true)

                    audioEngine.start { pcmChunk ->
                        geminiClient.sendAudioChunk(pcmChunk)
                    }

                    geminiClient.sendRealtimeText(
                        "Start waking me up now! It is $nowText (${WakeUpSessionState.alarmLabel.value}). Ask me to confirm I have woken up."
                    )

                    startEscalationWatchdog()
                }
            }
        }

        override fun onAudioChunk(pcm24kBytes: ByteArray) {
            audioEngine.enqueueOutputAudio(pcm24kBytes)
        }

        override fun onInputTranscript(text: String) {
            WakeUpSessionState.appendTranscript(Speaker.USER, text)
        }

        override fun onOutputTranscript(text: String) {
            WakeUpSessionState.appendTranscript(Speaker.GEMINI, text)
        }

        override fun onInterrupted() {
            audioEngine.clearOutputQueue()
        }

        override fun onTurnComplete() {
        }

        override fun onToolCall(name: String, id: String, args: JsonObject): JsonObject {
            return when (name) {
                "set_morning_alarm" -> {
                    val hour = (args["hour"]?.jsonPrimitive?.intOrNull ?: 7).coerceIn(0, 23)
                    val minute = (args["minute"]?.jsonPrimitive?.intOrNull ?: 0).coerceIn(0, 59)
                    val label = args["label"]?.jsonPrimitive?.content ?: "Morning Wake-Up"
                    val strictnessArg = args["strictness"]?.jsonPrimitive?.content
                    val strictness = strictnessArg?.let {
                        runCatching { WakeStrictness.valueOf(it.uppercase()) }.getOrNull()
                    } ?: WakeStrictness.PERSISTENT

                    val targetDateIso = app.repository.resolveUpcomingWakeDateIso(hour, minute)
                    val alarm = AlarmConfig(
                        id = NIGHT_ALARM_ID,
                        hour = hour,
                        minute = minute,
                        enabled = true,
                        label = label,
                        daysOfWeek = emptySet(),
                        strictness = strictness
                    )
                    app.repository.upsertAlarm(alarm)
                    app.alarmScheduler.schedule(alarm)

                    val h12 = if (hour == 0) 12 else if (hour > 12) hour - 12 else hour
                    val amPm = if (hour < 12) "AM" else "PM"
                    val formattedTime = String.format(Locale.getDefault(), "%d:%02d %s", h12, minute, amPm)

                    WakeUpSessionState.setNightAlarmInfo(formattedTime, targetDateIso)
                    WakeUpSessionState.appendTranscript(
                        Speaker.SYSTEM,
                        "Alarm armed for $formattedTime ($targetDateIso)"
                    )

                    buildJsonObject {
                        put("status", "alarm_set")
                        put("wake_time", formattedTime)
                        put("date", targetDateIso)
                    }
                }

                "save_tomorrow_commitment" -> {
                    val title = args["title"]?.jsonPrimitive?.content ?: "Morning goal"
                    val timeHint = args["time_hint"]?.jsonPrimitive?.content
                    val priority = args["priority"]?.jsonPrimitive?.content ?: "normal"
                    val note = args["note"]?.jsonPrimitive?.content
                    val targetDate = WakeUpSessionState.nightTargetDateIso.value

                    app.repository.addPlanItem(
                        title = title,
                        timeHint = timeHint,
                        priority = priority,
                        dateIso = targetDate,
                        promisedLastNight = true,
                        note = note
                    )
                    WakeUpSessionState.appendTranscript(
                        Speaker.SYSTEM,
                        "Saved for tomorrow ($targetDate): $title" + (timeHint?.let { " ($it)" } ?: "")
                    )
                    buildJsonObject {
                        put("status", "saved_for_morning")
                        put("title", title)
                        put("date", targetDate)
                    }
                }

                "finish_night_checkin" -> {
                    val summary = args["summary"]?.jsonPrimitive?.content ?: "Sleep well!"
                    val wakeDisplay = args["wake_time_display"]?.jsonPrimitive?.content
                        ?: WakeUpSessionState.scheduledNightAlarmText.value
                        ?: "morning"
                    val targetDate = WakeUpSessionState.nightTargetDateIso.value

                    app.repository.saveNightReflection(
                        NightReflection(
                            targetDateIso = targetDate,
                            summary = summary,
                            wakeTimeDisplay = wakeDisplay
                        )
                    )
                    serviceScope.launch {
                        WakeUpSessionState.setPhase(WakePhase.NIGHT_COMPLETED)
                        WakeUpSessionState.appendTranscript(
                            Speaker.SYSTEM,
                            "Goodnight! Alarm set for $wakeDisplay. Tomorrow's reminders are saved."
                        )
                    }
                    buildJsonObject {
                        put("status", "night_checkin_complete")
                        put("wake_time", wakeDisplay)
                    }
                }

                "confirm_user_awake" -> {
                    val phrase = args["user_phrase"]?.jsonPrimitive?.content ?: "Awake"
                    serviceScope.launch {
                        watchdogJob?.cancel()
                        soundController.stopAll()
                        WakeUpSessionState.setPhase(WakePhase.PLANNING_DAY)
                        WakeUpSessionState.appendTranscript(
                            Speaker.SYSTEM,
                            "Wake-up confirmed (\"$phrase\"). Alarm stopped — let's plan your day!"
                        )
                        val mgr = getSystemService(NotificationManager::class.java)
                        mgr.notify(
                            NOTIFICATION_ID,
                            buildNotification(
                                title = "RiseAI — Morning Planning",
                                body = "Reviewing your plans & talking through today"
                            )
                        )
                    }
                    buildJsonObject {
                        put("status", "alarm_stopped")
                        put("phase", "PLANNING_DAY")
                        put(
                            "instruction",
                            "Now remind them warmly of what they told you yesterday night (if any commitments exist), ask how they slept, and talk through their day plan."
                        )
                    }
                }

                "save_daily_plan_item" -> {
                    val title = args["title"]?.jsonPrimitive?.content ?: "Morning task"
                    val timeHint = args["time_hint"]?.jsonPrimitive?.content
                    val priority = args["priority"]?.jsonPrimitive?.content ?: "normal"
                    app.repository.addPlanItem(
                        title = title,
                        timeHint = timeHint,
                        priority = priority,
                        dateIso = LocalDate.now().toString(),
                        promisedLastNight = false
                    )
                    WakeUpSessionState.appendTranscript(
                        Speaker.SYSTEM,
                        "Added to Today's Plan: $title" + (timeHint?.let { " ($it)" } ?: "")
                    )
                    buildJsonObject {
                        put("status", "saved")
                        put("title", title)
                    }
                }

                "finish_morning_checkin" -> {
                    val summary = args["summary"]?.jsonPrimitive?.content ?: "Have a productive day!"
                    app.repository.saveLastSummary(summary)
                    serviceScope.launch {
                        WakeUpSessionState.setPhase(WakePhase.COMPLETED)
                        WakeUpSessionState.appendTranscript(Speaker.SYSTEM, "Morning check-in saved: $summary")
                    }
                    buildJsonObject {
                        put("status", "completed")
                        put("summary", summary)
                    }
                }

                else -> buildJsonObject {
                    put("error", "Unknown function: $name")
                }
            }
        }

        override fun onError(message: String) {
            serviceScope.launch {
                WakeUpSessionState.setConnected(false)
                WakeUpSessionState.setError(message)
                if (WakeUpSessionState.phase.value == WakePhase.RINGING_AND_CALLING) {
                    soundController.duckForVoice(false)
                    WakeUpSessionState.setPhase(WakePhase.OFFLINE_FALLBACK)
                }
            }
        }

        override fun onClosed(code: Int, reason: String) {
            serviceScope.launch {
                WakeUpSessionState.setConnected(false)
            }
        }
    }

    private fun stopSessionAndSelf() {
        watchdogJob?.cancel()
        levelForwardJob?.cancel()
        soundController.stopAll()
        audioEngine.stop()
        geminiClient.disconnect()
        WakeUpSessionState.setPhase(WakePhase.IDLE)
        WakeUpSessionState.setConnected(false)
        releaseWakeLock()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(PowerManager::class.java)
        wakeLock = pm.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "RiseAI:MorningServiceWakeLock"
        ).apply {
            acquire(20 * 60 * 1000L)
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (_: Exception) {
        }
        wakeLock = null
    }

    override fun onDestroy() {
        watchdogJob?.cancel()
        levelForwardJob?.cancel()
        soundController.stopAll()
        audioEngine.stop()
        geminiClient.disconnect()
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val NOTIFICATION_ID = 7001
        const val NIGHT_ALARM_ID = "night_scheduled_alarm"
        const val ACTION_START_WAKEUP = "com.wakeup.gemini.service.START_WAKEUP"
        const val ACTION_START_PRACTICE = "com.wakeup.gemini.service.START_PRACTICE"
        const val ACTION_START_NIGHT_CHECKIN = "com.wakeup.gemini.service.START_NIGHT_CHECKIN"
        const val ACTION_TOGGLE_MUTE = "com.wakeup.gemini.service.TOGGLE_MUTE"
        const val ACTION_SEND_TEXT = "com.wakeup.gemini.service.SEND_TEXT"
        const val ACTION_FORCE_STOP = "com.wakeup.gemini.service.FORCE_STOP"
        const val EXTRA_USER_TEXT = "extra_user_text"
    }
}

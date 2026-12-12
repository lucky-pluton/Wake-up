package com.wakeup.gemini.ui.wakeup

import android.app.KeyguardManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.wakeup.gemini.MainActivity
import com.wakeup.gemini.WakeUpApp
import com.wakeup.gemini.data.Speaker
import com.wakeup.gemini.data.WakePhase
import com.wakeup.gemini.service.WakeUpForegroundService
import com.wakeup.gemini.service.WakeUpSessionState
import com.wakeup.gemini.ui.theme.CalmTeal
import com.wakeup.gemini.ui.theme.MidnightBg
import com.wakeup.gemini.ui.theme.MorningGold
import com.wakeup.gemini.ui.theme.RiseAITheme
import com.wakeup.gemini.ui.theme.SunriseAmber
import com.wakeup.gemini.ui.theme.SunriseCoral
import com.wakeup.gemini.ui.theme.SurfaceCard
import com.wakeup.gemini.ui.theme.SurfaceElevated
import com.wakeup.gemini.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale
import kotlin.random.Random

private val NightLavender = Color(0xFFA78BFA)
private val NightIndigoBg = Color(0xFF1A143B)

class WakeUpActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableWakeOverLockscreen()

        val app = application as WakeUpApp

        setContent {
            RiseAITheme {
                WakeUpScreen(
                    app = app,
                    onToggleMute = {
                        sendServiceAction(WakeUpForegroundService.ACTION_TOGGLE_MUTE)
                    },
                    onSendText = { msg ->
                        val intent = Intent(this, WakeUpForegroundService::class.java).apply {
                            action = WakeUpForegroundService.ACTION_SEND_TEXT
                            putExtra(WakeUpForegroundService.EXTRA_USER_TEXT, msg)
                        }
                        ContextCompat.startForegroundService(this, intent)
                    },
                    onFinishAndOpenHome = {
                        sendServiceAction(WakeUpForegroundService.ACTION_FORCE_STOP)
                        startActivity(
                            Intent(this, MainActivity::class.java).apply {
                                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                            }
                        )
                        finish()
                    }
                )
            }
        }
    }

    private fun enableWakeOverLockscreen() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
            val km = getSystemService(KeyguardManager::class.java)
            km?.requestDismissKeyguard(this, null)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun sendServiceAction(action: String) {
        val intent = Intent(this, WakeUpForegroundService::class.java).apply {
            this.action = action
        }
        startService(intent)
    }
}

@Composable
private fun WakeUpScreen(
    app: WakeUpApp,
    onToggleMute: () -> Unit,
    onSendText: (String) -> Unit,
    onFinishAndOpenHome: () -> Unit
) {
    val phase by WakeUpSessionState.phase.collectAsState()
    val alarmLabel by WakeUpSessionState.alarmLabel.collectAsState()
    val isConnected by WakeUpSessionState.isConnected.collectAsState()
    val isMuted by WakeUpSessionState.isMuted.collectAsState()
    val micLevel by WakeUpSessionState.micLevel.collectAsState()
    val speakerLevel by WakeUpSessionState.speakerLevel.collectAsState()
    val escalationCount by WakeUpSessionState.escalationCount.collectAsState()
    val scheduledNightAlarm by WakeUpSessionState.scheduledNightAlarmText.collectAsState()
    val nightTargetDateIso by WakeUpSessionState.nightTargetDateIso.collectAsState()
    val errorMsg by WakeUpSessionState.errorMessage.collectAsState()
    val transcripts by WakeUpSessionState.transcripts.collectAsState()
    val plans by app.repository.dailyPlans.collectAsState()
    val settings by app.repository.settings.collectAsState()
    val companionName = settings.companionName.ifBlank { "Aria" }

    val isNightMode = phase == WakePhase.NIGHT_TALKING || phase == WakePhase.NIGHT_COMPLETED
    val isAssistantMode = phase == WakePhase.ASSISTANT_ACTIVE

    val activeDateIso = remember(isNightMode, nightTargetDateIso) {
        if (isNightMode) nightTargetDateIso else LocalDate.now().toString()
    }
    val relevantPlans = remember(plans, activeDateIso) {
        plans.filter { it.dateIso == activeDateIso }
    }

    BackHandler(enabled = phase == WakePhase.RINGING_AND_CALLING || phase == WakePhase.OFFLINE_FALLBACK) {
    }

    var currentTime by remember { mutableStateOf(SimpleDateFormat("h:mm", Locale.getDefault()).format(Date())) }
    var currentAmPm by remember { mutableStateOf(SimpleDateFormat("a", Locale.getDefault()).format(Date())) }
    LaunchedEffect(Unit) {
        while (true) {
            val now = Date()
            currentTime = SimpleDateFormat("h:mm", Locale.getDefault()).format(now)
            currentAmPm = SimpleDateFormat("a", Locale.getDefault()).format(now)
            delay(5000L)
        }
    }

    val bgTopColor by animateColorAsState(
        targetValue = when (phase) {
            WakePhase.RINGING_AND_CALLING, WakePhase.OFFLINE_FALLBACK -> Color(0xFF2D1215)
            WakePhase.PLANNING_DAY -> Color(0xFF14284B)
            WakePhase.ASSISTANT_ACTIVE -> Color(0xFF0A2E36)
            WakePhase.NIGHT_TALKING, WakePhase.NIGHT_COMPLETED -> NightIndigoBg
            else -> MidnightBg
        },
        animationSpec = tween(700),
        label = "bgTop"
    )

    val orbScale by animateFloatAsState(
        targetValue = 1f + (maxOf(micLevel, speakerLevel) * 0.35f),
        animationSpec = tween(120),
        label = "orbScale"
    )

    val listState = rememberLazyListState()
    LaunchedEffect(transcripts.size) {
        if (transcripts.isNotEmpty()) {
            listState.animateScrollToItem(transcripts.lastIndex)
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(bgTopColor, MidnightBg))),
        color = Color.Transparent
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(SurfaceElevated.copy(alpha = 0.85f))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                phase == WakePhase.OFFLINE_FALLBACK -> SunriseCoral
                                isNightMode && isConnected -> NightLavender
                                isConnected -> CalmTeal
                                else -> SunriseAmber
                            }
                        )
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = when (phase) {
                        WakePhase.NIGHT_TALKING -> "$companionName • BEDTIME CHECK-IN"
                        WakePhase.NIGHT_COMPLETED -> "GOODNIGHT • READY FOR SLEEP"
                        WakePhase.ASSISTANT_ACTIVE -> "$companionName • COMPANION & PHONE CONTROL"
                        WakePhase.RINGING_AND_CALLING ->
                            if (escalationCount > 0) "WAKE UP! (Nudge #$escalationCount)" else "WAKE UP ALARM • $alarmLabel"
                        WakePhase.PLANNING_DAY -> "$companionName • PLANNING YOUR DAY"
                        WakePhase.COMPLETED -> "READY FOR THE DAY"
                        WakePhase.OFFLINE_FALLBACK -> "OFFLINE ALARM FALLBACK"
                        WakePhase.IDLE -> "SESSION ENDED"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = currentTime,
                    fontSize = 54.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = currentAmPm,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Medium,
                    color = when {
                        isNightMode -> NightLavender
                        isAssistantMode -> CalmTeal
                        else -> SunriseAmber
                    },
                    modifier = Modifier.padding(bottom = 10.dp)
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Box(
                modifier = Modifier.size(136.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(128.dp)
                        .scale(orbScale)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                colors = when (phase) {
                                    WakePhase.NIGHT_TALKING, WakePhase.NIGHT_COMPLETED ->
                                        listOf(NightLavender.copy(alpha = 0.85f), Color(0xFF4C1D95).copy(alpha = 0.25f), Color.Transparent)
                                    WakePhase.PLANNING_DAY, WakePhase.COMPLETED, WakePhase.ASSISTANT_ACTIVE ->
                                        listOf(CalmTeal.copy(alpha = 0.85f), MorningGold.copy(alpha = 0.25f), Color.Transparent)
                                    else ->
                                        listOf(SunriseCoral.copy(alpha = 0.85f), SunriseAmber.copy(alpha = 0.30f), Color.Transparent)
                                }
                            )
                        )
                )
                Box(
                    modifier = Modifier
                        .size(76.dp)
                        .clip(CircleShape)
                        .background(
                            when (phase) {
                                WakePhase.NIGHT_TALKING, WakePhase.NIGHT_COMPLETED -> NightLavender
                                WakePhase.PLANNING_DAY, WakePhase.COMPLETED, WakePhase.ASSISTANT_ACTIVE -> CalmTeal
                                else -> SunriseAmber
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = when (phase) {
                            WakePhase.NIGHT_TALKING, WakePhase.NIGHT_COMPLETED -> Icons.Default.NightsStay
                            WakePhase.ASSISTANT_ACTIVE -> Icons.Default.PhoneAndroid
                            WakePhase.PLANNING_DAY, WakePhase.COMPLETED -> Icons.Default.WbSunny
                            else -> Icons.Default.Mic
                        },
                        contentDescription = null,
                        tint = MidnightBg,
                        modifier = Modifier.size(34.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = when (phase) {
                    WakePhase.NIGHT_TALKING ->
                        "Tell RiseAI what time to wake you & what you'll do tomorrow"
                    WakePhase.NIGHT_COMPLETED ->
                        errorMsg ?: "Alarm armed! Sleep well — RiseAI will remind you tomorrow."
                    WakePhase.ASSISTANT_ACTIVE ->
                        "Chat naturally with $companionName or ask her to open apps & handle tasks"
                    WakePhase.RINGING_AND_CALLING ->
                        "Speak clearly: \"Yeah, I have woken up!\""
                    WakePhase.PLANNING_DAY ->
                        "Talk naturally about your plans & to-do list today"
                    WakePhase.COMPLETED ->
                        errorMsg ?: "Done!"
                    WakePhase.OFFLINE_FALLBACK ->
                        errorMsg ?: "Solve the quick challenge below to stop the alarm"
                    WakePhase.IDLE -> "Session ended"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = when {
                    isNightMode -> NightLavender
                    isAssistantMode -> CalmTeal
                    phase == WakePhase.RINGING_AND_CALLING -> MorningGold
                    else -> TextSecondary
                },
                textAlign = TextAlign.Center
            )

            if (isNightMode && scheduledNightAlarm != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Card(
                    colors = CardDefaults.cardColors(containerColor = NightLavender.copy(alpha = 0.16f)),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Alarm,
                            contentDescription = null,
                            tint = NightLavender,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Morning alarm armed for $scheduledNightAlarm ($nightTargetDateIso)",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White,
                            maxLines = 1
                        )
                    }
                }
            }

            if (!isAssistantMode && relevantPlans.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Card(
                    colors = CardDefaults.cardColors(containerColor = CalmTeal.copy(alpha = 0.14f)),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = CalmTeal,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        val prefix = if (isNightMode) "Saved for tomorrow" else "Plan items"
                        Text(
                            text = "$prefix (${relevantPlans.size}): ${relevantPlans.last().title}",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White,
                            maxLines = 1
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (phase == WakePhase.OFFLINE_FALLBACK) {
                OfflineChallengeCard(
                    errorText = errorMsg,
                    onSolved = onFinishAndOpenHome,
                    modifier = Modifier.weight(1f)
                )
            } else {
                Card(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = SurfaceCard.copy(alpha = 0.85f)),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(transcripts, key = { it.id }) { msg ->
                            TranscriptBubble(msg.speaker, msg.text, isNightMode, companionName)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            when (phase) {
                WakePhase.RINGING_AND_CALLING -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = onToggleMute,
                            modifier = Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .background(if (isMuted) SunriseCoral else SurfaceElevated)
                        ) {
                            Icon(
                                imageVector = if (isMuted) Icons.Default.MicOff else Icons.Default.Mic,
                                contentDescription = "Toggle Mic",
                                tint = Color.White
                            )
                        }

                        HoldToOverrideButton(
                            modifier = Modifier.weight(1f),
                            onComplete = onFinishAndOpenHome
                        )
                    }
                }

                WakePhase.PLANNING_DAY, WakePhase.NIGHT_TALKING, WakePhase.ASSISTANT_ACTIVE -> {
                    var draftText by remember { mutableStateOf("") }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IconButton(
                            onClick = onToggleMute,
                            modifier = Modifier
                                .size(50.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        isMuted -> SunriseCoral
                                        isNightMode -> NightLavender
                                        else -> CalmTeal
                                    }
                                )
                        ) {
                            Icon(
                                imageVector = if (isMuted) Icons.Default.MicOff else Icons.Default.Mic,
                                contentDescription = "Mute/Unmute",
                                tint = MidnightBg
                            )
                        }
                        OutlinedTextField(
                            value = draftText,
                            onValueChange = { draftText = it },
                            placeholder = { Text("Or type a command...") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(24.dp)
                        )
                        IconButton(
                            onClick = {
                                if (draftText.isNotBlank()) {
                                    onSendText(draftText.trim())
                                    draftText = ""
                                }
                            },
                            modifier = Modifier
                                .size(50.dp)
                                .clip(CircleShape)
                                .background(if (isNightMode) NightLavender else SunriseAmber)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = "Send",
                                tint = MidnightBg
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = onFinishAndOpenHome,
                        colors = ButtonDefaults.buttonColors(containerColor = SurfaceElevated),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(
                            text = when {
                                isNightMode -> "Goodnight — Finish & Sleep"
                                isAssistantMode -> "Stop Voice Phone Control"
                                else -> "I'm Ready — Save & Open My Day Plan"
                            },
                            color = Color.White
                        )
                    }
                }

                WakePhase.NIGHT_COMPLETED -> {
                    Button(
                        onClick = onFinishAndOpenHome,
                        colors = ButtonDefaults.buttonColors(containerColor = NightLavender),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Text(
                            "Goodnight — Close & Sleep",
                            color = MidnightBg,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                WakePhase.COMPLETED, WakePhase.IDLE -> {
                    Button(
                        onClick = onFinishAndOpenHome,
                        colors = ButtonDefaults.buttonColors(containerColor = CalmTeal),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Text(
                            "Back to RiseAI",
                            color = MidnightBg,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                WakePhase.OFFLINE_FALLBACK -> {
                }
            }
        }
    }
}

@Composable
private fun TranscriptBubble(
    speaker: Speaker,
    text: String,
    isNightMode: Boolean,
    companionName: String
) {
    val isUser = speaker == Speaker.USER
    val isSystem = speaker == Speaker.SYSTEM
    val aiLabelColor = if (isNightMode) NightLavender else SunriseAmber

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = when {
            isUser -> Alignment.End
            isSystem -> Alignment.CenterHorizontally
            else -> Alignment.Start
        }
    ) {
        if (!isSystem) {
            Text(
                text = if (isUser) "You" else companionName,
                style = MaterialTheme.typography.labelSmall,
                color = if (isUser) CalmTeal else aiLabelColor
            )
            Spacer(modifier = Modifier.height(2.dp))
        }
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(
                    when {
                        isUser -> CalmTeal.copy(alpha = 0.2f)
                        isSystem -> SurfaceElevated.copy(alpha = 0.65f)
                        else -> SurfaceElevated
                    }
                )
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Text(
                text = text,
                style = if (isSystem) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                color = if (isSystem) TextSecondary else Color.White
            )
        }
    }
}

@Composable
private fun HoldToOverrideButton(
    modifier: Modifier = Modifier,
    onComplete: () -> Unit
) {
    var progress by remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()

    Box(
        modifier = modifier
            .height(54.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(SurfaceElevated)
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        val job = scope.launch {
                            val steps = 40
                            for (i in 1..steps) {
                                delay(100L)
                                progress = i / steps.toFloat()
                            }
                            onComplete()
                        }
                        tryAwaitRelease()
                        job.cancel()
                        progress = 0f
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        if (progress > 0f) {
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxSize(),
                color = SunriseCoral.copy(alpha = 0.45f),
                trackColor = Color.Transparent
            )
        }
        Text(
            text = if (progress > 0f) "Keep holding..." else "Emergency Dismiss (Hold 4s)",
            color = TextSecondary,
            style = MaterialTheme.typography.labelLarge
        )
    }
}

@Composable
private fun OfflineChallengeCard(
    errorText: String?,
    onSolved: () -> Unit,
    modifier: Modifier = Modifier
) {
    val a = remember { Random.nextInt(12, 39) }
    val b = remember { Random.nextInt(11, 29) }
    val expected = a + b
    var answer by remember { mutableStateOf("") }
    var wrongAttempts by remember { mutableIntStateOf(0) }

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = SurfaceCard),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(20.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Offline Wake-Up Challenge",
                style = MaterialTheme.typography.titleMedium,
                color = SunriseAmber,
                fontWeight = FontWeight.Bold
            )
            if (!errorText.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = errorText,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    textAlign = TextAlign.Center
                )
            }
            Spacer(modifier = Modifier.height(18.dp))
            Text(
                text = "$a + $b = ?",
                fontSize = 36.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
            Spacer(modifier = Modifier.height(14.dp))
            OutlinedTextField(
                value = answer,
                onValueChange = { answer = it.filter { ch -> ch.isDigit() } },
                label = { Text("Enter answer to stop alarm") },
                singleLine = true
            )
            if (wrongAttempts > 0) {
                Spacer(modifier = Modifier.height(6.dp))
                Text("Not quite — wake up and try again!", color = SunriseCoral, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = {
                    if (answer.toIntOrNull() == expected) {
                        onSolved()
                    } else {
                        wrongAttempts++
                        answer = ""
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = SunriseAmber),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Verify & Stop Alarm", color = MidnightBg, fontWeight = FontWeight.Bold)
            }
        }
    }
}

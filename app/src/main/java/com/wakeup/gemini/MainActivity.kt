package com.wakeup.gemini

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.wakeup.gemini.agent.PhoneControlAccessibilityService
import com.wakeup.gemini.alarm.AlarmScheduler
import com.wakeup.gemini.data.WakeStrictness
import com.wakeup.gemini.service.WakeUpForegroundService
import com.wakeup.gemini.ui.home.HomeScreen
import com.wakeup.gemini.ui.home.ReadinessIssue
import com.wakeup.gemini.ui.plan.TodayPlanScreen
import com.wakeup.gemini.ui.settings.SettingsScreen
import com.wakeup.gemini.ui.theme.MidnightBg
import com.wakeup.gemini.ui.theme.RiseAITheme
import com.wakeup.gemini.ui.theme.SurfaceCard
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as WakeUpApp

        setContent {
            RiseAITheme {
                MainAppShell(app)
            }
        }
    }
}

@Composable
private fun MainAppShell(app: WakeUpApp) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var selectedTab by remember { mutableIntStateOf(0) }
    var refreshTick by remember { mutableIntStateOf(0) }

    val apiKey by app.repository.apiKey.collectAsState()
    val alarms by app.repository.alarms.collectAsState()
    val settings by app.repository.settings.collectAsState()
    val dailyPlans by app.repository.dailyPlans.collectAsState()
    val memories by app.repository.memories.collectAsState()
    val lastSummary by app.repository.lastSummary.collectAsState()
    val nightReflection by app.repository.nightReflection.collectAsState()
    val accessibilityConnected by PhoneControlAccessibilityService.isConnected.collectAsState()

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        refreshTick++
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val isAccessibilityReady = remember(refreshTick, accessibilityConnected) {
        accessibilityConnected || PhoneControlAccessibilityService.isAccessibilityEnabled(context)
    }

    val isOverlayReady = remember(refreshTick) {
        Settings.canDrawOverlays(context)
    }

    val readinessIssues = remember(apiKey, refreshTick, isAccessibilityReady, isOverlayReady) {
        buildList {
            if (apiKey.isBlank()) {
                add(ReadinessIssue("Gemini API key is not set", "Add Key") {
                    selectedTab = 2
                })
            }

            val hasMic = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasMic) {
                add(ReadinessIssue("Microphone permission needed to hear you", "Allow") {
                    permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                })
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val hasNotif = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
                if (!hasNotif) {
                    add(ReadinessIssue("Notification permission needed for wake-up screen", "Allow") {
                        permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                    })
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !app.alarmScheduler.canScheduleExactAlarms()) {
                add(ReadinessIssue("Exact Alarm permission needed to wake on time", "Enable") {
                    val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                        data = Uri.parse("package:${context.packageName}")
                    }
                    context.startActivity(intent)
                })
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val nm = context.getSystemService(NotificationManager::class.java)
                if (!nm.canUseFullScreenIntent()) {
                    add(ReadinessIssue("Full-screen lock-screen display permission", "Enable") {
                        val intent = Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                            data = Uri.parse("package:${context.packageName}")
                        }
                        context.startActivity(intent)
                    })
                }
            }

            val pm = context.getSystemService(PowerManager::class.java)
            if (!pm.isIgnoringBatteryOptimizations(context.packageName)) {
                add(ReadinessIssue("Unrestricted battery recommended for reliable alarms", "Allow") {
                    val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                        data = Uri.parse("package:${context.packageName}")
                    }
                    context.startActivity(intent)
                })
            }

            if (!isOverlayReady) {
                add(ReadinessIssue("Floating pill over other apps (during voice control)", "Enable") {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}")
                    )
                    context.startActivity(intent)
                })
            }

            if (!isAccessibilityReady) {
                add(ReadinessIssue("Accessibility service (to tap, scroll & type in other apps)", "Enable") {
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                })
            }
        }
    }

    val nextAlarmSummary = remember(alarms) {
        val nextMillis = alarms
            .filter { it.enabled }
            .minOfOrNull { app.alarmScheduler.computeNextTriggerMillis(it) }
        nextMillis?.let {
            val formatted = SimpleDateFormat("EEE, h:mm a", Locale.getDefault()).format(Date(it))
            "Next wake-up: $formatted"
        }
    }

    fun launchVoiceSession(action: String, label: String) {
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
        } else if (apiKey.isBlank()) {
            selectedTab = 2
        } else {
            val intent = Intent(context, WakeUpForegroundService::class.java).apply {
                this.action = action
                putExtra(AlarmScheduler.EXTRA_ALARM_LABEL, label)
                putExtra(AlarmScheduler.EXTRA_ALARM_STRICTNESS, WakeStrictness.PERSISTENT.name)
            }
            ContextCompat.startForegroundService(context, intent)
        }
    }

    Scaffold(
        containerColor = MidnightBg,
        bottomBar = {
            NavigationBar(containerColor = SurfaceCard) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.Alarm, contentDescription = "Alarms") },
                    label = { Text("Alarms") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.Checklist, contentDescription = "Today's Plan") },
                    label = { Text("Today's Plan") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.Settings, contentDescription = "Settings") },
                    label = { Text("Settings") }
                )
            }
        }
    ) { innerPadding ->
        androidx.compose.foundation.layout.Box(modifier = Modifier.padding(innerPadding)) {
            when (selectedTab) {
                0 -> HomeScreen(
                    alarms = alarms,
                    readinessIssues = readinessIssues,
                    nextAlarmSummary = nextAlarmSummary,
                    nightReflection = nightReflection,
                    companionName = settings.companionName,
                    memoryCount = memories.size,
                    isAccessibilityReady = isAccessibilityReady,
                    isOverlayReady = isOverlayReady,
                    onSaveAlarm = { updated ->
                        app.repository.upsertAlarm(updated)
                        app.alarmScheduler.schedule(updated)
                    },
                    onDeleteAlarm = { id ->
                        app.alarmScheduler.cancel(id)
                        app.repository.deleteAlarm(id)
                    },
                    onStartNightCheckIn = {
                        launchVoiceSession(
                            WakeUpForegroundService.ACTION_START_NIGHT_CHECKIN,
                            "Bedtime Check-In"
                        )
                    },
                    onStartPhoneAssistant = {
                        launchVoiceSession(
                            WakeUpForegroundService.ACTION_START_ASSISTANT,
                            settings.companionName.ifBlank { "Aria" }
                        )
                    },
                    onTestMorningSession = {
                        launchVoiceSession(
                            WakeUpForegroundService.ACTION_START_PRACTICE,
                            "Morning Check-In"
                        )
                    }
                )

                1 -> TodayPlanScreen(
                    allPlans = dailyPlans,
                    lastSummary = lastSummary,
                    onToggleCompleted = { app.repository.togglePlanCompleted(it) },
                    onAddManual = { title -> app.repository.addPlanItem(title = title) },
                    onDelete = { app.repository.deletePlanItem(it) },
                    onClearToday = { app.repository.clearTodayPlans() }
                )

                2 -> SettingsScreen(
                    currentApiKey = apiKey,
                    currentSettings = settings,
                    memories = memories,
                    onSaveApiKey = { app.repository.saveApiKey(it) },
                    onSaveSettings = { app.repository.updateSettings(it) },
                    onDeleteMemory = { app.repository.deleteMemory(it) }
                )
            }
        }
    }
}

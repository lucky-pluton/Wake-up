package com.wakeup.gemini.ui.home

import android.app.TimePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wakeup.gemini.data.AlarmConfig
import com.wakeup.gemini.data.NightReflection
import com.wakeup.gemini.data.WakeStrictness
import com.wakeup.gemini.ui.theme.CalmTeal
import com.wakeup.gemini.ui.theme.MidnightBg
import com.wakeup.gemini.ui.theme.MorningGold
import com.wakeup.gemini.ui.theme.SunriseAmber
import com.wakeup.gemini.ui.theme.SunriseCoral
import com.wakeup.gemini.ui.theme.SurfaceCard
import com.wakeup.gemini.ui.theme.SurfaceElevated
import com.wakeup.gemini.ui.theme.TextSecondary
import java.util.Calendar
import java.util.Locale
import java.util.UUID

data class ReadinessIssue(
    val title: String,
    val actionLabel: String,
    val onFix: () -> Unit
)

@Composable
fun HomeScreen(
    alarms: List<AlarmConfig>,
    readinessIssues: List<ReadinessIssue>,
    nextAlarmSummary: String?,
    nightReflection: NightReflection?,
    companionName: String,
    memoryCount: Int,
    isAccessibilityReady: Boolean,
    isOverlayReady: Boolean,
    onSaveAlarm: (AlarmConfig) -> Unit,
    onDeleteAlarm: (String) -> Unit,
    onStartNightCheckIn: () -> Unit,
    onStartPhoneAssistant: () -> Unit,
    onTestMorningSession: () -> Unit
) {
    var editingAlarm by remember { mutableStateOf<AlarmConfig?>(null) }

    Scaffold(
        containerColor = MidnightBg,
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    editingAlarm = AlarmConfig(
                        id = UUID.randomUUID().toString(),
                        hour = 7,
                        minute = 0,
                        enabled = true
                    )
                },
                containerColor = SunriseAmber,
                contentColor = MidnightBg
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add Alarm")
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "RiseAI Wake-Up",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Text(
                    text = nextAlarmSummary ?: "No active alarm scheduled",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SunriseAmber
                )
            }

            if (readinessIssues.isNotEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = SunriseCoral.copy(alpha = 0.14f)),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = SunriseCoral,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    "Setup checklist for alarm & phone control",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color.White
                                )
                            }
                            readinessIssues.forEach { issue ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = issue.title,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(onClick = issue.onFix) {
                                        Text(issue.actionLabel, color = SunriseAmber)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Caring Companion + Phone Control Hero Card
            item {
                val activeName = companionName.ifBlank { "Aria" }
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF0E2C36)),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.PhoneAndroid,
                                contentDescription = null,
                                tint = CalmTeal,
                                modifier = Modifier.size(26.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "Talk with $activeName",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                                Text(
                                    text = "Chat naturally like a caring friend while she remembers your day & runs your phone commands.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                        }

                        val statusText = when {
                            isAccessibilityReady && isOverlayReady ->
                                "Phone control active • $memoryCount personal memories saved"
                            isAccessibilityReady ->
                                "Screen control active (enable Overlay for floating pill) • $memoryCount memories"
                            else ->
                                "App launcher ready • Enable Accessibility above to tap/scroll inside apps"
                        }
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isAccessibilityReady) CalmTeal else MorningGold
                        )

                        Button(
                            onClick = onStartPhoneAssistant,
                            colors = ButtonDefaults.buttonColors(containerColor = CalmTeal),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.PhoneAndroid, contentDescription = null, tint = MidnightBg)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                "Talk & Control Phone Now",
                                color = MidnightBg,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // Night Check-In Card
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF211B45)),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.NightsStay,
                                contentDescription = null,
                                tint = Color(0xFFA78BFA),
                                modifier = Modifier.size(26.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "Talk Before Sleep",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                                Text(
                                    text = "Tell RiseAI what time to wake you & what you'll do tomorrow—it'll remind you in the morning.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                        }

                        if (nightReflection != null) {
                            Text(
                                text = "Last bedtime plan (${nightReflection.wakeTimeDisplay}): ${nightReflection.summary}",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFC4B5FD)
                            )
                        }

                        Button(
                            onClick = onStartNightCheckIn,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFA78BFA)),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.NightsStay, contentDescription = null, tint = MidnightBg)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                "Start Night Talk & Set Alarm",
                                color = MidnightBg,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SurfaceElevated),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Try Morning Wake-Up Now",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White
                            )
                            Text(
                                text = "Test waking up, hearing yesterday's reminders, and planning today.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Button(
                            onClick = onTestMorningSession,
                            colors = ButtonDefaults.buttonColors(containerColor = SunriseAmber),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, tint = MidnightBg)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Test", color = MidnightBg, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            item {
                Text(
                    text = "Your Alarms",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            items(alarms, key = { it.id }) { alarm ->
                AlarmCard(
                    alarm = alarm,
                    onToggle = { enabled -> onSaveAlarm(alarm.copy(enabled = enabled)) },
                    onEdit = { editingAlarm = alarm },
                    onDelete = { onDeleteAlarm(alarm.id) }
                )
            }

            item {
                Spacer(modifier = Modifier.height(72.dp))
            }
        }
    }

    editingAlarm?.let { target ->
        AlarmEditorDialog(
            initial = target,
            onDismiss = { editingAlarm = null },
            onSave = { updated ->
                onSaveAlarm(updated)
                editingAlarm = null
            }
        )
    }
}

@Composable
private fun AlarmCard(
    alarm: AlarmConfig,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val timeFormatted = remember(alarm.hour, alarm.minute) {
        val h12 = when {
            alarm.hour == 0 -> 12
            alarm.hour > 12 -> alarm.hour - 12
            else -> alarm.hour
        }
        val amPm = if (alarm.hour < 12) "AM" else "PM"
        String.format(Locale.getDefault(), "%d:%02d %s", h12, alarm.minute, amPm)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onEdit),
        colors = CardDefaults.cardColors(containerColor = SurfaceCard),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.Alarm,
                        contentDescription = null,
                        tint = if (alarm.enabled) SunriseAmber else TextSecondary
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = timeFormatted,
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (alarm.enabled) Color.White else TextSecondary
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(
                        checked = alarm.enabled,
                        onCheckedChange = onToggle,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = MidnightBg,
                            checkedTrackColor = SunriseAmber
                        )
                    )
                    IconButton(onClick = onDelete) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = "Delete Alarm",
                            tint = TextSecondary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = alarm.label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(SurfaceElevated)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = alarm.strictness.title,
                        style = MaterialTheme.typography.labelSmall,
                        color = MorningGold
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            DayBadges(alarm.daysOfWeek)
        }
    }
}

@Composable
private fun DayBadges(days: Set<Int>) {
    if (days.isEmpty()) {
        Text(
            text = "Once (next occurrence)",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary
        )
        return
    }
    val ordered = listOf(
        Calendar.SUNDAY to "S",
        Calendar.MONDAY to "M",
        Calendar.TUESDAY to "T",
        Calendar.WEDNESDAY to "W",
        Calendar.THURSDAY to "T",
        Calendar.FRIDAY to "F",
        Calendar.SATURDAY to "S"
    )
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ordered.forEach { (calDay, letter) ->
            val active = calDay in days
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(if (active) SunriseAmber else SurfaceElevated),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = letter,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (active) MidnightBg else TextSecondary
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AlarmEditorDialog(
    initial: AlarmConfig,
    onDismiss: () -> Unit,
    onSave: (AlarmConfig) -> Unit
) {
    val context = LocalContext.current
    var hour by remember { mutableIntStateOf(initial.hour) }
    var minute by remember { mutableIntStateOf(initial.minute) }
    var label by remember { mutableStateOf(initial.label) }
    var selectedDays by remember { mutableStateOf(initial.daysOfWeek) }
    var strictness by remember { mutableStateOf(initial.strictness) }

    val formattedTime = remember(hour, minute) {
        val h12 = if (hour == 0) 12 else if (hour > 12) hour - 12 else hour
        val amPm = if (hour < 12) "AM" else "PM"
        String.format(Locale.getDefault(), "%d:%02d %s", h12, minute, amPm)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard,
        title = {
            Text("Configure Wake-Up Alarm", color = Color.White, fontWeight = FontWeight.Bold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    onClick = {
                        TimePickerDialog(
                            context,
                            { _, pickedHour, pickedMinute ->
                                hour = pickedHour
                                minute = pickedMinute
                            },
                            hour,
                            minute,
                            false
                        ).show()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Time: $formattedTime (Tap to change)",
                        color = SunriseAmber,
                        fontWeight = FontWeight.Bold
                    )
                }

                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Alarm Label") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Repeat Days (leave empty for once)", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                val dayOptions = listOf(
                    Calendar.MONDAY to "Mon",
                    Calendar.TUESDAY to "Tue",
                    Calendar.WEDNESDAY to "Wed",
                    Calendar.THURSDAY to "Thu",
                    Calendar.FRIDAY to "Fri",
                    Calendar.SATURDAY to "Sat",
                    Calendar.SUNDAY to "Sun"
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    dayOptions.forEach { (day, name) ->
                        val active = day in selectedDays
                        FilterChip(
                            selected = active,
                            onClick = {
                                selectedDays = if (active) selectedDays - day else selectedDays + day
                            },
                            label = { Text(name) }
                        )
                    }
                }

                Text("Wake-Up Persistence", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    WakeStrictness.entries.forEach { level ->
                        FilterChip(
                            selected = strictness == level,
                            onClick = { strictness = level },
                            label = { Text("${level.title} — ${level.description}") }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        initial.copy(
                            hour = hour,
                            minute = minute,
                            label = label.ifBlank { "Morning Wake-Up" },
                            daysOfWeek = selectedDays,
                            strictness = strictness,
                            enabled = true
                        )
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = SunriseAmber)
            ) {
                Text("Save Alarm", color = MidnightBg, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextSecondary)
            }
        }
    )
}

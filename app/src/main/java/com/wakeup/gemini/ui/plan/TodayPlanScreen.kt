package com.wakeup.gemini.ui.plan

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.wakeup.gemini.data.DailyPlanItem
import com.wakeup.gemini.ui.theme.CalmTeal
import com.wakeup.gemini.ui.theme.MidnightBg
import com.wakeup.gemini.ui.theme.MorningGold
import com.wakeup.gemini.ui.theme.SunriseAmber
import com.wakeup.gemini.ui.theme.SurfaceCard
import com.wakeup.gemini.ui.theme.SurfaceElevated
import com.wakeup.gemini.ui.theme.TextSecondary
import java.time.LocalDate

@Composable
fun TodayPlanScreen(
    allPlans: List<DailyPlanItem>,
    lastSummary: String,
    onToggleCompleted: (String) -> Unit,
    onAddManual: (String) -> Unit,
    onDelete: (String) -> Unit,
    onClearToday: () -> Unit
) {
    val todayIso = remember { LocalDate.now().toString() }
    val tomorrowIso = remember { LocalDate.now().plusDays(1).toString() }
    val todayPlans = remember(allPlans, todayIso) {
        allPlans.filter { it.dateIso == todayIso }
    }
    val tomorrowPlans = remember(allPlans, tomorrowIso) {
        allPlans.filter { it.dateIso == tomorrowIso }
    }
    var newTask by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Today's Plan",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = todayIso,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                if (todayPlans.isNotEmpty()) {
                    TextButton(onClick = onClearToday) {
                        Text("Clear Today", color = TextSecondary)
                    }
                }
            }
        }

        if (lastSummary.isNotBlank()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SurfaceElevated),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.WbSunny, contentDescription = null, tint = MorningGold)
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                "Morning Check-In Summary",
                                style = MaterialTheme.typography.labelMedium,
                                color = MorningGold
                            )
                            Text(
                                text = lastSummary,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White
                            )
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = newTask,
                    onValueChange = { newTask = it },
                    placeholder = { Text("Add a task manually...") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp)
                )
                IconButton(
                    onClick = {
                        if (newTask.isNotBlank()) {
                            onAddManual(newTask.trim())
                            newTask = ""
                        }
                    }
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Add Task", tint = SunriseAmber)
                }
            }
        }

        if (todayPlans.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SurfaceCard),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Text(
                            text = "No tasks captured yet today",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Talk with RiseAI at night before sleeping or in the morning when you wake up—your commitments & daily plan appear here automatically.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                }
            }
        } else {
            items(todayPlans, key = { it.id }) { item ->
                PlanItemCard(item = item, onToggleCompleted = onToggleCompleted, onDelete = onDelete)
            }
        }

        if (tomorrowPlans.isNotEmpty()) {
            item {
                Spacer(modifier = Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.NightsStay,
                        contentDescription = null,
                        tint = Color(0xFFA78BFA),
                        modifier = Modifier.padding(end = 6.dp)
                    )
                    Text(
                        text = "Tomorrow's Commitments ($tomorrowIso)",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color(0xFFC4B5FD),
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            items(tomorrowPlans, key = { it.id }) { item ->
                PlanItemCard(item = item, onToggleCompleted = onToggleCompleted, onDelete = onDelete)
            }
        }

        item { Spacer(modifier = Modifier.height(24.dp)) }
    }
}

@Composable
private fun PlanItemCard(
    item: DailyPlanItem,
    onToggleCompleted: (String) -> Unit,
    onDelete: (String) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = SurfaceCard),
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = item.completed,
                onCheckedChange = { onToggleCompleted(item.id) },
                colors = CheckboxDefaults.colors(
                    checkedColor = CalmTeal,
                    checkmarkColor = MidnightBg
                )
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (item.completed) TextSecondary else Color.White,
                    textDecoration = if (item.completed) TextDecoration.LineThrough else null
                )
                val meta = listOfNotNull(
                    if (item.promisedLastNight) "Promised last night" else null,
                    item.timeHint,
                    if (item.priority == "high") "High priority" else null
                ).joinToString(" • ")
                if (meta.isNotBlank()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (item.promisedLastNight) Color(0xFFA78BFA) else SunriseAmber
                    )
                }
            }
            IconButton(onClick = { onDelete(item.id) }) {
                Icon(Icons.Default.Delete, contentDescription = "Delete", tint = TextSecondary)
            }
        }
    }
}

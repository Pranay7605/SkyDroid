package com.skydroid.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skydroid.app.data.db.TaskEntity
import com.skydroid.app.data.db.TaskStepEntity
import com.skydroid.app.ui.components.GlassCard
import com.skydroid.app.ui.components.StatusPill
import com.skydroid.app.ui.theme.SkyDroidColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HistoryScreen(
    tasks: List<TaskEntity>,
    expandedSteps: Map<Long, List<TaskStepEntity>>,
    onExpandTask: (Long) -> Unit,
    onDeleteTask: (Long) -> Unit,
    onClearAll: () -> Unit
) {
    var filter by remember { mutableStateOf("ALL") }
    var expandedTaskId by remember { mutableStateOf<Long?>(null) }

    val filtered = remember(tasks, filter) {
        when (filter) {
            "LOCAL" -> tasks.filter { it.mode == "LOCAL" }
            "LLM" -> tasks.filter { it.mode == "LLM" }
            "BLOCKED" -> tasks.filter { it.status == "BLOCKED" }
            "FAILED" -> tasks.filter { it.status == "FAILED" || it.status == "MAX_STEPS" }
            else -> tasks
        }
    }

    val dateFormatter = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SkyDroidColors.Obsidian)
            .padding(horizontal = 18.dp, vertical = 16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text("Task History", style = MaterialTheme.typography.headlineLarge)
                Text("${tasks.size} recorded commands", style = MaterialTheme.typography.labelMedium)
            }
            if (tasks.isNotEmpty()) {
                IconButton(onClick = onClearAll) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteSweep,
                        contentDescription = "Clear all history",
                        tint = SkyDroidColors.TextSecondary
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("ALL", "LOCAL", "LLM", "BLOCKED", "FAILED").forEach { chip ->
                val selected = filter == chip
                Surface(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable { filter = chip },
                    shape = RoundedCornerShape(50),
                    color = if (selected) SkyDroidColors.CyanSoft else SkyDroidColors.Surface,
                    border = BorderStroke(1.dp, if (selected) SkyDroidColors.Cyan else SkyDroidColors.Border)
                ) {
                    Text(
                        text = chip,
                        color = if (selected) SkyDroidColors.Cyan else SkyDroidColors.TextSecondary,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        if (filtered.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        tint = SkyDroidColors.TextMuted,
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text("No tasks yet", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Voice and text commands will appear here.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(filtered, key = { it.id }) { task ->
                    val isExpanded = expandedTaskId == task.id
                    val (statusColor, statusBg) = when (task.status) {
                        "COMPLETED" -> SkyDroidColors.Emerald to SkyDroidColors.EmeraldSoft
                        "BLOCKED" -> SkyDroidColors.Amber to SkyDroidColors.AmberSoft
                        "RUNNING" -> SkyDroidColors.Cyan to SkyDroidColors.CyanSoft
                        else -> SkyDroidColors.Coral to SkyDroidColors.CoralSoft
                    }

                    GlassCard(
                        onClick = {
                            if (isExpanded) {
                                expandedTaskId = null
                            } else {
                                expandedTaskId = task.id
                                onExpandTask(task.id)
                            }
                        }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                StatusPill(task.status, statusColor, statusBg)
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = SkyDroidColors.SurfaceElevated
                                ) {
                                    Text(
                                        text = "${task.mode} • ${task.source}",
                                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 10.sp),
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            Text(
                                text = dateFormatter.format(Date(task.startedAtMs)),
                                style = MaterialTheme.typography.labelMedium
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = task.command,
                            style = MaterialTheme.typography.titleMedium
                        )
                        if (task.summary.isNotBlank()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = task.summary,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${task.stepsCount} step(s) • ${task.language}",
                                style = MaterialTheme.typography.labelMedium
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { onDeleteTask(task.id) },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.Delete,
                                        contentDescription = "Delete",
                                        tint = SkyDroidColors.TextMuted,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                Icon(
                                    imageVector = if (isExpanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = null,
                                    tint = SkyDroidColors.TextSecondary
                                )
                            }
                        }

                        AnimatedVisibility(visible = isExpanded) {
                            val steps = expandedSteps[task.id].orEmpty()
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (steps.isEmpty()) {
                                    Text(
                                        "No individual steps recorded.",
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                } else {
                                    steps.forEach { step ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .background(SkyDroidColors.Obsidian, RoundedCornerShape(10.dp))
                                                .padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(7.dp)
                                                    .background(
                                                        when (step.status) {
                                                            "OK", "CONFIRMED" -> SkyDroidColors.Emerald
                                                            "BLOCKED", "DENIED" -> SkyDroidColors.Amber
                                                            else -> SkyDroidColors.Coral
                                                        },
                                                        CircleShape
                                                    )
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "#${step.stepNumber} ${step.toolName}",
                                                    style = MaterialTheme.typography.labelMedium.copy(
                                                        color = SkyDroidColors.Cyan,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                )
                                                Text(
                                                    text = step.description,
                                                    style = MaterialTheme.typography.bodySmall.copy(
                                                        color = SkyDroidColors.TextPrimary
                                                    )
                                                )
                                            }
                                            Text(
                                                text = step.status,
                                                style = MaterialTheme.typography.labelMedium.copy(fontSize = 10.sp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

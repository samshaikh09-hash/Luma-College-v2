package io.github.impostor343.luma.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.impostor343.luma.data.db.CalendarEventEntity
import io.github.impostor343.luma.data.model.EventCategory
import io.github.impostor343.luma.domain.DailyRecapEngine
import io.github.impostor343.luma.domain.LumaTime
import io.github.impostor343.luma.domain.TaskCompletionPolicy
import io.github.impostor343.luma.scoring.LumaScoringInput
import io.github.impostor343.luma.ui.theme.LocalLumaColors
import io.github.impostor343.luma.ui.theme.MonoFontFamily
import java.time.LocalTime
import java.util.Locale

/**
 * Reusable completion dialog for ALL task categories (Calendar, Home, Bytewise).
 * - Prepopulates actual duration automatically from (actualStart ?: scheduledStart) -> now.
 * - Editing actual duration is completely optional (never compulsory).
 * - When finishing before scheduled end, lets the user explicitly choose:
 *   A. Fully Completed (awards full available task points)
 *   B. Partially Completed / Stopped Early (proportional points: maxPoints * actual / scheduled)
 * - Always preserves the original scheduled window for historical reference.
 */
@Composable
fun TaskCompletionDialog(
    event: CalendarEventEntity,
    onDismiss: () -> Unit,
    onConfirm: (
        actualStartMinutes: Int?,
        actualEndMinutes: Int?,
        actualDurationMinutes: Int?,
        completionMode: String
    ) -> Unit
) {
    val ext = LocalLumaColors.current
    val category = EventCategory.fromNameOrDefault(event.category)
    val nowMin = remember {
        LocalTime.now(LumaTime.zone()).let { it.hour * 60 + it.minute }
    }
    val scheduledStart = event.startTimeMinutes
    val scheduledEnd = event.endTimeMinutes?.takeIf { scheduledStart != null && it > scheduledStart }
    val scheduledDuration = remember(event.id) {
        TaskCompletionPolicy.scheduledDurationMinutes(scheduledStart, scheduledEnd, defaultMinutes = 30)
    }
    val defaultActualStart = remember(event.id) {
        event.actualStartTimeMinutes ?: scheduledStart ?: (nowMin - scheduledDuration).coerceAtLeast(0)
    }
    val defaultActualDuration = remember(event.id) {
        TaskCompletionPolicy.calculateDefaultActualDuration(
            actualStartMinutes = event.actualStartTimeMinutes,
            scheduledStartMinutes = scheduledStart,
            scheduledEndMinutes = scheduledEnd,
            currentTimeMinutes = nowMin,
            defaultMinutes = scheduledDuration
        )
    }

    var actualDurationText by remember(event.id) { mutableStateOf(defaultActualDuration.toString()) }
    var completionMode by remember(event.id) { mutableStateOf(TaskCompletionPolicy.MODE_FULL) }

    val parsedDuration = actualDurationText.toIntOrNull()?.takeIf { it > 0 } ?: defaultActualDuration
    val finishedEarly = TaskCompletionPolicy.isFinishedEarly(parsedDuration, scheduledDuration)
    val maxPoints = remember(category, scheduledDuration) {
        LumaScoringInput.maxPointsForTask(category, scheduledDuration)
    }
    val fullPointsPreview = maxPoints
    val partialPointsPreview = TaskCompletionPolicy.computeAwardedPoints(
        maxPoints = maxPoints,
        scheduledDurationMinutes = scheduledDuration,
        actualDurationMinutes = parsedDuration,
        completionMode = TaskCompletionPolicy.MODE_PARTIAL
    )
    val effectiveAwardedPoints = if (finishedEarly && completionMode == TaskCompletionPolicy.MODE_PARTIAL) {
        partialPointsPreview
    } else {
        fullPointsPreview
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 500.dp)
                .heightIn(max = 680.dp),
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, ext.cardBorder)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "COMPLETE TASK • ${category.label.uppercase(Locale.US)}",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.4.sp
                            ),
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = event.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close")
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Preserved original scheduled window
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = ext.cardSoftBg,
                        border = BorderStroke(0.75.dp, ext.cardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Schedule,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (scheduledStart != null && scheduledEnd != null) {
                                        "Scheduled: ${formatTaskMinutes(scheduledStart)} – ${formatTaskMinutes(scheduledEnd)} (${DailyRecapEngine.formatDuration(scheduledDuration)})"
                                    } else {
                                        "Scheduled duration: ${DailyRecapEngine.formatDuration(scheduledDuration)}"
                                    },
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Original schedule is preserved for history.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (maxPoints > 0.0) {
                                LumaPillBadge(
                                    label = "Max +${TaskCompletionPolicy.formatPoints(maxPoints)}",
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    // Actual time spent (prepopulated & optional)
                    OutlinedTextField(
                        value = actualDurationText,
                        onValueChange = { raw ->
                            actualDurationText = raw.filter { it.isDigit() }.take(4)
                        },
                        label = { Text("Actual time spent (minutes, optional)") },
                        placeholder = { Text("$defaultActualDuration") },
                        leadingIcon = { Icon(Icons.Rounded.Timer, contentDescription = null) },
                        supportingText = {
                            Text("Auto-calculated from start time to now. Leave as-is or edit before confirming.")
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("task_completion_duration_input")
                    )

                    // Quick duration chips
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val quickOptions = remember(scheduledDuration, defaultActualDuration) {
                            listOf(15, 30, 45, scheduledDuration).filter { it > 0 }.distinct().sorted().take(4)
                        }
                        quickOptions.forEach { mins ->
                            LumaFilterPill(
                                label = DailyRecapEngine.formatDuration(mins),
                                selected = parsedDuration == mins,
                                onClick = { actualDurationText = mins.toString() }
                            )
                        }
                    }

                    // Early-finish choice (ALL categories, not just Bytewise)
                    if (finishedEarly) {
                        Text(
                            text = "Finished Early — How should this count?",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )

                        CompletionOptionCard(
                            title = "A. Fully Completed",
                            subtitle = "Task succeeded even though it finished ahead of schedule.",
                            badge = if (maxPoints > 0.0) "+${TaskCompletionPolicy.formatPoints(fullPointsPreview)} pts" else "Full credit",
                            badgeColor = ext.success,
                            selected = completionMode == TaskCompletionPolicy.MODE_FULL,
                            onClick = { completionMode = TaskCompletionPolicy.MODE_FULL }
                        )

                        CompletionOptionCard(
                            title = "B. Partially Completed / Stopped Early",
                            subtitle = "Stopped early (tired, incomplete, or skipping remainder). Proportional to time spent.",
                            badge = if (maxPoints > 0.0) "+${TaskCompletionPolicy.formatPoints(partialPointsPreview)} pts" else "$parsedDuration/${scheduledDuration}m",
                            badgeColor = ext.warning,
                            selected = completionMode == TaskCompletionPolicy.MODE_PARTIAL,
                            onClick = { completionMode = TaskCompletionPolicy.MODE_PARTIAL }
                        )
                    } else if (maxPoints > 0.0) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = ext.success.copy(alpha = 0.10f),
                            border = BorderStroke(0.8.dp, ext.success.copy(alpha = 0.3f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Points to award",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "+${TaskCompletionPolicy.formatPoints(effectiveAwardedPoints)} pts",
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontFamily = MonoFontFamily,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = ext.success
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = {
                            val chosenMode = if (finishedEarly) completionMode else TaskCompletionPolicy.MODE_FULL
                            val endMin = (defaultActualStart + parsedDuration).coerceIn(defaultActualStart + 1, 23 * 60 + 59)
                            onConfirm(defaultActualStart, endMin, parsedDuration, chosenMode)
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("task_completion_confirm_btn")
                    ) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (maxPoints > 0.0) {
                                "Complete (+${TaskCompletionPolicy.formatPoints(effectiveAwardedPoints)})"
                            } else {
                                "Complete Task"
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompletionOptionCard(
    title: String,
    subtitle: String,
    badge: String,
    badgeColor: androidx.compose.ui.graphics.Color,
    selected: Boolean,
    onClick: () -> Unit
) {
    val ext = LocalLumaColors.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) badgeColor.copy(alpha = 0.12f) else ext.cardSoftBg,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 0.8.dp,
            color = if (selected) badgeColor else ext.cardBorder
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            RadioButton(selected = selected, onClick = onClick)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            LumaPillBadge(label = badge, color = badgeColor)
        }
    }
}

private fun formatTaskMinutes(mins: Int): String {
    val clamped = mins.coerceIn(0, 23 * 60 + 59)
    val h24 = clamped / 60
    val m = clamped % 60
    val amPm = if (h24 >= 12) "PM" else "AM"
    val h12 = when {
        h24 == 0 -> 12
        h24 > 12 -> h24 - 12
        else -> h24
    }
    return String.format(Locale.US, "%d:%02d %s", h12, m, amPm)
}

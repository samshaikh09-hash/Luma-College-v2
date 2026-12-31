package io.github.impostor343.luma.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import io.github.impostor343.luma.data.db.CalendarEventEntity
import io.github.impostor343.luma.data.db.FlashOutcome
import io.github.impostor343.luma.data.model.EventCategory
import io.github.impostor343.luma.data.model.MascotExpression
import io.github.impostor343.luma.domain.FlashInterruptionEngine
import io.github.impostor343.luma.ui.theme.LocalLumaColors
import io.github.impostor343.luma.ui.theme.categoryColor
import kotlinx.coroutines.delay

/**
 * In-app Flash Interruption panel triggered when a scheduled task starts, ends, or needs confirmation.
 * Supports configurable durationSeconds (>= 5s) with live ticking countdown & outcome logging.
 */
@Composable
fun FlashInterruptionDialog(
    event: CalendarEventEntity,
    customColors: Map<String, String>,
    onOpenTask: () -> Unit,
    onMarkCompleted: () -> Unit,
    onMarkNotCompleted: () -> Unit,
    onSnooze: () -> Unit,
    onDismiss: () -> Unit,
    onPauseInterruptions: () -> Unit,
    durationSeconds: Int = 0,
    snoozeMinutes: Int = 5,
    priorityLabel: String = "Normal",
    onLogOutcome: (outcome: String, elapsedSeconds: Int) -> Unit = { _, _ -> }
) {
    val category = EventCategory.fromNameOrDefault(event.category)
    val isBytewise = category == EventCategory.BYTEWISE || event.id.startsWith("bw_plan_")
    val color = categoryColor(event.category, customColors)
    val ext = LocalLumaColors.current

    var remainingSeconds by remember(event.id, durationSeconds) {
        mutableIntStateOf(if (durationSeconds > 0) durationSeconds.coerceAtLeast(5) else 0)
    }
    var elapsedSeconds by remember(event.id) { mutableIntStateOf(0) }

    LaunchedEffect(event.id, durationSeconds) {
        if (durationSeconds > 0) {
            var left = durationSeconds.coerceAtLeast(5)
            remainingSeconds = left
            while (left > 0) {
                delay(1_000L)
                left -= 1
                elapsedSeconds += 1
                remainingSeconds = left
            }
            onLogOutcome(FlashOutcome.AUTO_CLOSED, durationSeconds)
            onDismiss()
        }
    }

    Dialog(onDismissRequest = {
        onLogOutcome(FlashOutcome.DISMISSED, elapsedSeconds)
        onDismiss()
    }) {
        LumaCard(
            contentPadding = PaddingValues(20.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                LumaMascotImage(
                    expression = MascotExpression.NEUTRAL,
                    size = 56.dp
                )
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isBytewise) "Bytewise Session Check" else "Flash Reminder",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (durationSeconds > 0) {
                            LumaPillBadge(
                                label = "Auto ${FlashInterruptionEngine.formatDurationLabel(remainingSeconds)}",
                                color = if (remainingSeconds <= 3) ext.warning else MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    Text(
                        text = event.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                CategoryPill(label = category.label, color = color)
                if (!priorityLabel.equals("Normal", ignoreCase = true)) {
                    LumaPillBadge(
                        label = "$priorityLabel Priority",
                        color = if (priorityLabel.equals("Critical", ignoreCase = true)) ext.danger else ext.warning
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            Text(
                text = "${event.dateIso} • ${formatTimeRange(event.startTimeMinutes, event.endTimeMinutes)}" +
                    if (event.location.isNotBlank()) " • ${event.location}" else "",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (event.description.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = event.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(16.dp))
            Text(
                text = if (isBytewise) "Did you finish this Bytewise session? Missing it deducts 5 pts."
                else "Did you complete this task? Snoozing shifts time +${snoozeMinutes}m (-2 pts).",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        onLogOutcome(FlashOutcome.ACKNOWLEDGED, elapsedSeconds)
                        onMarkCompleted()
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 46.dp).testTag("flash_mark_completed"),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                ) { Text("Completed", maxLines = 1) }
                OutlinedButton(
                    onClick = {
                        onLogOutcome(FlashOutcome.DISMISSED, elapsedSeconds)
                        onMarkNotCompleted()
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 46.dp).testTag("flash_mark_not_completed"),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, ext.cardBorder),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                ) { Text(if (isBytewise) "Not Done" else "Not Yet", maxLines = 1) }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = {
                    onLogOutcome(FlashOutcome.SNOOZED, elapsedSeconds)
                    onSnooze()
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).testTag("flash_snooze"),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Text(
                    text = "Snooze ${snoozeMinutes}m (-2 pts)",
                    maxLines = 1,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(Modifier.height(6.dp))
            TextButton(onClick = {
                onLogOutcome(FlashOutcome.ACKNOWLEDGED, elapsedSeconds)
                onOpenTask()
            }, modifier = Modifier.align(Alignment.End)) {
                Text(if (isBytewise) "Plan & review session" else "Open task details")
            }

            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TextButton(onClick = onPauseInterruptions) {
                    Text("Pause Flash Alerts", style = MaterialTheme.typography.labelMedium)
                }
                TextButton(onClick = {
                    onLogOutcome(FlashOutcome.DISMISSED, elapsedSeconds)
                    onDismiss()
                }) {
                    Text("Dismiss", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

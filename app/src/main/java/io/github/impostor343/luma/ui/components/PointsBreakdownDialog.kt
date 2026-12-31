package io.github.impostor343.luma.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.impostor343.luma.domain.DailyRecapEngine
import io.github.impostor343.luma.domain.TaskCompletionPolicy
import io.github.impostor343.luma.scoring.DayScore
import io.github.impostor343.luma.scoring.LumaScoringInput
import io.github.impostor343.luma.ui.theme.LocalLumaColors
import io.github.impostor343.luma.ui.theme.MonoFontFamily

/**
 * Interactive category-wise points breakdown dialog shared by Home Recap and Detailed Insights.
 * Shows time spent, effective rate/hr, earned points, deductions, adjustments, and blank-time penalties.
 */
@Composable
fun PointsBreakdownDialog(
    title: String = "Points Breakdown",
    subtitle: String = "Exact category rates, time spent, adjustments & deductions",
    dayScore: DayScore?,
    onDismiss: () -> Unit
) {
    val ext = LocalLumaColors.current
    val rows = remember(dayScore) { LumaScoringInput.computePointsBreakdown(dayScore) }
    val earned = remember(dayScore) { LumaScoringInput.totalEarnedPoints(dayScore) }
    val deducted = remember(dayScore) { LumaScoringInput.totalDeductedPoints(dayScore) }
    val net = earned - deducted

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .heightIn(max = 700.dp)
                .widthIn(max = 520.dp),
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
                            text = "POINTS LEDGER${dayScore?.dateIso?.let { " • $it" }.orEmpty()}",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.4.sp
                            ),
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close breakdown")
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Summary Strip
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PointsStatTile(
                            label = "Earned",
                            value = "+${TaskCompletionPolicy.formatPoints(earned)}",
                            color = ext.success,
                            modifier = Modifier.weight(1f)
                        )
                        PointsStatTile(
                            label = "Deducted",
                            value = "-${TaskCompletionPolicy.formatPoints(deducted)}",
                            color = ext.danger,
                            modifier = Modifier.weight(1f)
                        )
                        PointsStatTile(
                            label = "Net",
                            value = "${if (net >= 0) "+" else ""}${TaskCompletionPolicy.formatPoints(net)}",
                            color = if (net >= 0) MaterialTheme.colorScheme.primary else ext.danger,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    if (rows.isEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = ext.cardSoftBg,
                            border = BorderStroke(0.75.dp, ext.cardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Analytics,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "No points recorded for this period yet.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        val gains = rows.filter { !it.isDeduction }
                        val losses = rows.filter { it.isDeduction }
                        if (gains.isNotEmpty()) {
                            Text(
                                text = "Earned by Category",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = ext.success
                            )
                            gains.forEach { row ->
                                PointsBreakdownRowCard(row.source, row.minutes, row.ratePerHour, row.points, row.note, ext.success)
                            }
                        }
                        if (losses.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Deductions & Blank Time",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = ext.danger
                            )
                            losses.forEach { row ->
                                PointsBreakdownRowCard(row.source, row.minutes, row.ratePerHour, row.points, row.note, ext.danger)
                            }
                        }
                    }

                    Text(
                        text = "Tip: Overlapping tasks and logs are deduplicated automatically so minutes are never double-counted. Day % uses 3-hour blocks capped to 0–100 including your sleep head start.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) { Text("Close") }
                }
            }
        }
    }
}

@Composable
private fun PointsStatTile(
    label: String,
    value: String,
    color: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    val ext = LocalLumaColors.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = ext.cardSoftBg,
        border = BorderStroke(0.8.dp, color.copy(alpha = 0.35f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontFamily = MonoFontFamily,
                    fontWeight = FontWeight.Bold
                ),
                color = color,
                maxLines = 1
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun PointsBreakdownRowCard(
    source: String,
    minutes: Int,
    ratePerHour: Double,
    points: Double,
    note: String,
    accent: androidx.compose.ui.graphics.Color
) {
    val ext = LocalLumaColors.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = ext.cardSoftBg,
        border = BorderStroke(0.75.dp, ext.cardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = source,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val meta = buildString {
                    if (minutes > 0) append(DailyRecapEngine.formatDuration(minutes))
                    val rateStr = TaskCompletionPolicy.formatPoints(ratePerHour)
                    if (source == "Snoozed" || source == "Missed Bytewise") {
                        if (isNotEmpty()) append(" • ")
                        append("$rateStr pts/event")
                    } else if (minutes > 0) {
                        if (isNotEmpty()) append(" • ")
                        append("${if (ratePerHour > 0) "+" else ""}$rateStr pts/hr")
                    }
                    if (note.isNotBlank()) {
                        if (isNotEmpty()) append(" • ")
                        append(note)
                    }
                }
                if (meta.isNotBlank()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            LumaPillBadge(
                label = "${if (points > 0) "+" else ""}${TaskCompletionPolicy.formatPoints(points)} pts",
                color = accent
            )
        }
    }
}

package io.github.impostor343.luma.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.impostor343.luma.data.prefs.InsightsConfig
import io.github.impostor343.luma.data.prefs.InsightsSectionId
import io.github.impostor343.luma.domain.BlockInsightSummary
import io.github.impostor343.luma.domain.HourlyActivityBucket
import io.github.impostor343.luma.domain.InsightDayStatus
import io.github.impostor343.luma.domain.InsightDrillRecord
import io.github.impostor343.luma.domain.MonthlyHeatmapCell
import io.github.impostor343.luma.ui.theme.LocalLumaColors
import io.github.impostor343.luma.ui.theme.MonoFontFamily
import kotlin.math.max
import kotlin.math.roundToInt

@Composable
fun HourlyActivityInteractiveChart(
    buckets: List<HourlyActivityBucket>,
    chartType: String,
    selectedHour: Int?,
    onSelectHour: (Int?) -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalLumaColors.current
    val primary = MaterialTheme.colorScheme.primary
    val leisureColor = MaterialTheme.colorScheme.tertiary
    val dangerColor = ext.danger
    val successColor = ext.success
    val mutedColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)

    if (buckets.isEmpty()) return

    val maxMins = remember(buckets) {
        max(30, buckets.maxOf { it.totalActiveMinutes })
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (chartType == "DISTRIBUTION") {
            val totalProd = buckets.sumOf { it.productiveMinutes }
            val totalLeis = buckets.sumOf { it.leisureMinutes }
            val totalWaste = buckets.sumOf { it.wastedMinutes }
            PlannedVsActualMixBar(
                productiveMinutes = totalProd,
                leisureMinutes = totalLeis,
                wastedMinutes = totalWaste
            )
        } else {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(148.dp)
                    .pointerInput(buckets) {
                        detectTapGestures { offset ->
                            if (buckets.isNotEmpty() && size.width > 0) {
                                val slotW = size.width.toFloat() / buckets.size
                                val tapped = (offset.x / slotW).toInt().coerceIn(0, buckets.lastIndex)
                                val hr = buckets[tapped].hour
                                onSelectHour(if (selectedHour == hr) null else hr)
                            }
                        }
                    }
            ) {
                val w = size.width
                val h = size.height
                val chartH = h - 8.dp.toPx()
                val n = buckets.size
                val slotW = w / n.toFloat()

                // Horizontal baseline + 50% gridline
                drawLine(mutedColor, Offset(0f, chartH), Offset(w, chartH), strokeWidth = 1.dp.toPx())
                drawLine(mutedColor, Offset(0f, chartH * 0.5f), Offset(w, chartH * 0.5f), strokeWidth = 0.7.dp.toPx())

                if (chartType == "LINE") {
                    val points = mutableListOf<Offset>()
                    buckets.forEachIndexed { idx, b ->
                        val cx = idx * slotW + slotW / 2f
                        val cy = chartH - (b.productiveMinutes.toFloat() / maxMins.toFloat()) * chartH
                        if (!b.isFuture) points += Offset(cx, cy)
                    }
                    if (points.size >= 2) {
                        val areaPath = Path().apply {
                            moveTo(points.first().x, chartH)
                            points.forEach { lineTo(it.x, it.y) }
                            lineTo(points.last().x, chartH)
                            close()
                        }
                        drawPath(
                            path = areaPath,
                            brush = Brush.verticalGradient(
                                listOf(primary.copy(alpha = 0.30f), Color.Transparent)
                            )
                        )
                        val linePath = Path().apply {
                            moveTo(points.first().x, points.first().y)
                            for (i in 1 until points.size) {
                                lineTo(points[i].x, points[i].y)
                            }
                        }
                        drawPath(linePath, color = primary, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round))
                    }
                    buckets.forEachIndexed { idx, b ->
                        val cx = idx * slotW + slotW / 2f
                        val cy = chartH - (b.productiveMinutes.toFloat() / maxMins.toFloat()) * chartH
                        if (!b.isFuture && (b.productiveMinutes > 0 || selectedHour == b.hour)) {
                            drawCircle(
                                color = if (selectedHour == b.hour) primary else successColor,
                                radius = if (selectedHour == b.hour) 5.dp.toPx() else 3.dp.toPx(),
                                center = Offset(cx, cy)
                            )
                        }
                    }
                } else {
                    // Stacked vertical bars
                    val barW = (slotW * 0.62f).coerceAtLeast(3.dp.toPx())
                    buckets.forEachIndexed { idx, b ->
                        val x = idx * slotW + (slotW - barW) / 2f
                        val isSelected = selectedHour == b.hour
                        if (isSelected) {
                            drawRoundRect(
                                color = primary.copy(alpha = 0.14f),
                                topLeft = Offset(idx * slotW, 0f),
                                size = Size(slotW, chartH),
                                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                            )
                        }
                        if (b.isFuture) {
                            drawRoundRect(
                                color = mutedColor.copy(alpha = 0.35f),
                                topLeft = Offset(x, chartH - 3.dp.toPx()),
                                size = Size(barW, 3.dp.toPx()),
                                cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                            )
                        } else {
                            var cursorY = chartH
                            fun stackSegment(mins: Int, col: Color) {
                                if (mins <= 0) return
                                val segH = ((mins.toFloat() / maxMins.toFloat()) * chartH).coerceAtLeast(3.dp.toPx())
                                cursorY -= segH
                                drawRoundRect(
                                    color = if (isSelected) col else col.copy(alpha = 0.88f),
                                    topLeft = Offset(x, cursorY.coerceAtLeast(0f)),
                                    size = Size(barW, segH),
                                    cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                                )
                            }
                            stackSegment(b.productiveMinutes, successColor)
                            stackSegment(b.leisureMinutes, leisureColor)
                            stackSegment(b.wastedMinutes, dangerColor)
                        }
                    }
                }
            }

            // Hour tick labels (12a, 6a, 12p, 6p, 11p)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf("12a", "6a", "12p", "6p", "11p").forEach { tick ->
                    Text(
                        text = tick,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily, fontSize = 10.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Legend + Selected hour quick strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ChartLegendDot("Productive", successColor)
            ChartLegendDot("Leisure", leisureColor)
            ChartLegendDot("Wasted", dangerColor)
            Spacer(Modifier.weight(1f))
            Text(
                text = "Tap any hour",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ChartLegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(color))
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun BlockScoreInteractiveChart(
    blocks: List<BlockInsightSummary>,
    selectedBlock: Int?,
    onSelectBlock: (Int?) -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalLumaColors.current
    val primary = MaterialTheme.colorScheme.primary
    if (blocks.isEmpty()) return

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().height(112.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            blocks.forEach { block ->
                val pct = block.percent ?: 0
                val isSelected = selectedBlock == block.blockIndex
                val barColor = when {
                    block.isFuture -> MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                    pct >= 75 -> ext.success
                    pct >= 50 -> primary
                    else -> ext.danger
                }
                val barFraction = if (block.isFuture) 0.12f else (pct / 100f).coerceIn(0.08f, 1f)

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isSelected) primary.copy(alpha = 0.12f) else Color.Transparent)
                        .clickable(enabled = !block.isFuture) {
                            onSelectBlock(if (isSelected) null else block.blockIndex)
                        }
                        .padding(horizontal = 2.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom
                ) {
                    Text(
                        text = if (block.isFuture) "—" else "${pct}%",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily, fontSize = 9.sp),
                        fontWeight = FontWeight.Bold,
                        color = if (block.isFuture) MaterialTheme.colorScheme.onSurfaceVariant else barColor,
                        maxLines = 1
                    )
                    Spacer(Modifier.height(3.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.75f)
                            .weight(1f),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .fillMaxHeight(barFraction)
                                .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                                .background(barColor)
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = block.shortLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily, fontSize = 9.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
fun PlannedVsActualMixBar(
    productiveMinutes: Int,
    leisureMinutes: Int,
    wastedMinutes: Int,
    modifier: Modifier = Modifier
) {
    val ext = LocalLumaColors.current
    val leisureColor = MaterialTheme.colorScheme.tertiary
    val total = (productiveMinutes + leisureMinutes + wastedMinutes).coerceAtLeast(1)

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            if (productiveMinutes > 0) {
                Box(
                    modifier = Modifier
                        .weight(productiveMinutes.toFloat() / total)
                        .fillMaxHeight()
                        .background(ext.success)
                )
            }
            if (leisureMinutes > 0) {
                Box(
                    modifier = Modifier
                        .weight(leisureMinutes.toFloat() / total)
                        .fillMaxHeight()
                        .background(leisureColor)
                )
            }
            if (wastedMinutes > 0) {
                Box(
                    modifier = Modifier
                        .weight(wastedMinutes.toFloat() / total)
                        .fillMaxHeight()
                        .background(ext.danger)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                "Productive ${productiveMinutes}m",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = ext.success
            )
            Text(
                "Leisure ${leisureMinutes}m",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = leisureColor
            )
            Text(
                "Wasted ${wastedMinutes}m",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = ext.danger
            )
        }
    }
}

@Composable
fun MonthlyHeatmapGridChart(
    cells: List<MonthlyHeatmapCell>,
    selectedDateIso: String?,
    onSelectCell: (MonthlyHeatmapCell) -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalLumaColors.current
    val primary = MaterialTheme.colorScheme.primary

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val rows = remember(cells) { cells.chunked(7) }
        rows.forEach { rowCells ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                rowCells.forEach { cell ->
                    val isSelected = selectedDateIso == cell.dateIso
                    val (bgColor, textColor, subText) = when (cell.status) {
                        InsightDayStatus.SCORED -> {
                            val p = cell.scorePercent ?: 0
                            val c = when {
                                p >= 80 -> ext.success
                                p >= 65 -> primary
                                p >= 45 -> Color(0xFFD97706)
                                else -> ext.danger
                            }
                            Triple(c.copy(alpha = 0.20f), c, "${p}%")
                        }
                        InsightDayStatus.INACTIVE -> Triple(
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                            MaterialTheme.colorScheme.onSurfaceVariant,
                            "0"
                        )
                        InsightDayStatus.NO_DATA -> Triple(
                            Color.Transparent,
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                            "—"
                        )
                        InsightDayStatus.FUTURE -> Triple(
                            Color.Transparent,
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.32f),
                            ""
                        )
                    }

                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = cell.status != InsightDayStatus.FUTURE) {
                                onSelectCell(cell)
                            },
                        shape = RoundedCornerShape(10.dp),
                        color = bgColor,
                        border = BorderStroke(
                            width = if (isSelected) 1.6.dp else 0.7.dp,
                            color = if (isSelected) primary else ext.cardBorder
                        )
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(3.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = "${cell.dayOfMonth}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily, fontSize = 11.sp),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface.copy(
                                    alpha = if (cell.status == InsightDayStatus.FUTURE) 0.35f else 1f
                                )
                            )
                            if (subText.isNotEmpty()) {
                                Text(
                                    text = subText,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily, fontSize = 9.sp),
                                    color = textColor,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
                repeat(7 - rowCells.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ChartLegendDot("80%+", ext.success)
            ChartLegendDot("65–79%", primary)
            ChartLegendDot("<65%", ext.danger)
            ChartLegendDot("Inactive", MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun InsightDrillDownDialog(
    title: String,
    subtitle: String,
    records: List<InsightDrillRecord>,
    onOpenEventId: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val ext = LocalLumaColors.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .heightIn(max = 620.dp)
                .widthIn(max = 520.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, ext.cardBorder)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 18.dp, end = 10.dp, top = 14.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close")
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                if (records.isEmpty()) {
                    Box(modifier = Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                        Text("No activities recorded inside this selection.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(records, key = { it.id }) { rec ->
                            val ptsRounded = rec.points.roundToInt()
                            val ptsCol = if (ptsRounded >= 0) ext.success else ext.danger
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = ext.cardSoftBg,
                                border = BorderStroke(0.8.dp, ext.cardBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = rec.eventId != null) {
                                        rec.eventId?.let {
                                            onDismiss()
                                            onOpenEventId(it)
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = rec.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${rec.timeText} • ${rec.subtitle}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2
                                        )
                                    }
                                    LumaPillBadge(
                                        label = "${if (ptsRounded > 0) "+" else ""}$ptsRounded pts",
                                        color = ptsCol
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

@Composable
fun InsightsCustomizeSheet(
    config: InsightsConfig,
    availableCategories: List<Pair<String, String>>,
    availableMonths: List<String>,
    onSaveConfig: (InsightsConfig) -> Unit,
    onDismiss: () -> Unit
) {
    val ext = LocalLumaColors.current
    var draft by remember(config) { mutableStateOf(config) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .heightIn(max = 720.dp)
                .widthIn(max = 540.dp),
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, ext.cardBorder)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 14.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("CUSTOMIZE INSIGHTS", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        Text("Layout, Metrics & Filters", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close")
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Display density & chart type
                    LumaDialogSectionCard(title = "Display & Chart Style", icon = Icons.Rounded.BarChart) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Compact Mode", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text("Tighter spacing and high-density summaries", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(
                                checked = draft.compactMode,
                                onCheckedChange = { draft = draft.copy(compactMode = it) }
                            )
                        }

                        Text("Default Chart Type", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(listOf("BAR" to "Bar Chart", "LINE" to "Activity Curve", "DISTRIBUTION" to "Mix Distribution")) { (key, lbl) ->
                                LumaFilterPill(
                                    label = lbl,
                                    selected = draft.chartType == key,
                                    onClick = { draft = draft.copy(chartType = key) }
                                )
                            }
                        }
                    }

                    // Scope & Range
                    LumaDialogSectionCard(title = "Data Scope & Range", icon = Icons.Rounded.FilterAlt) {
                        Text("Activity Type", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(listOf("ALL" to "All", "PLANNED" to "Planned", "UNPLANNED" to "Unplanned", "FREESTYLE" to "Freestyle")) { (key, lbl) ->
                                LumaFilterPill(
                                    label = lbl,
                                    selected = draft.activityScope == key,
                                    onClick = { draft = draft.copy(activityScope = key) }
                                )
                            }
                        }

                        Text("Monthly Time Range", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(listOf("MONTH" to "Selected Month", "7D" to "7 Days", "14D" to "14 Days", "30D" to "30 Days")) { (key, lbl) ->
                                LumaFilterPill(
                                    label = lbl,
                                    selected = draft.rangePreset == key,
                                    onClick = { draft = draft.copy(rangePreset = key) }
                                )
                            }
                        }

                        if (availableMonths.isNotEmpty()) {
                            Text("Compare Month", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                item {
                                    LumaFilterPill(
                                        label = "Previous Month",
                                        selected = draft.compareMonthYm.isBlank(),
                                        onClick = { draft = draft.copy(compareMonthYm = "") }
                                    )
                                }
                                items(availableMonths) { ym ->
                                    LumaFilterPill(
                                        label = ym,
                                        selected = draft.compareMonthYm == ym,
                                        onClick = { draft = draft.copy(compareMonthYm = ym) }
                                    )
                                }
                            }
                        }

                        if (availableCategories.isNotEmpty()) {
                            Text(
                                text = if (draft.selectedCategories.isEmpty()) "Categories (Showing All)" else "Categories (${draft.selectedCategories.size} selected)",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                item {
                                    LumaFilterPill(
                                        label = "All",
                                        selected = draft.selectedCategories.isEmpty(),
                                        onClick = { draft = draft.copy(selectedCategories = emptySet()) }
                                    )
                                }
                                items(availableCategories) { (key, label) ->
                                    val selected = key in draft.selectedCategories
                                    LumaFilterPill(
                                        label = label,
                                        selected = selected,
                                        onClick = {
                                            val updated = if (selected) draft.selectedCategories - key else draft.selectedCategories + key
                                            draft = draft.copy(selectedCategories = updated)
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // Section visibility & ordering
                    LumaDialogSectionCard(title = "Sections & Order", icon = Icons.Rounded.Reorder) {
                        val order = remember(draft.sectionOrder) {
                            (draft.sectionOrder + InsightsSectionId.DEFAULT_ORDER).distinct()
                        }
                        order.forEachIndexed { idx, secId ->
                            val visible = draft.isSectionVisible(secId)
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = ext.cardSoftBg,
                                border = BorderStroke(0.75.dp, ext.cardBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    IconButton(
                                        enabled = idx > 0,
                                        onClick = {
                                            val mutable = order.toMutableList()
                                            val item = mutable.removeAt(idx)
                                            mutable.add(idx - 1, item)
                                            draft = draft.copy(sectionOrder = mutable)
                                        },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move up", modifier = Modifier.size(16.dp))
                                    }
                                    IconButton(
                                        enabled = idx < order.lastIndex,
                                        onClick = {
                                            val mutable = order.toMutableList()
                                            val item = mutable.removeAt(idx)
                                            mutable.add(idx + 1, item)
                                            draft = draft.copy(sectionOrder = mutable)
                                        },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move down", modifier = Modifier.size(16.dp))
                                    }
                                    Text(
                                        text = InsightsSectionId.label(secId),
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (visible) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Switch(
                                        checked = visible,
                                        onCheckedChange = { show ->
                                            val nextHidden = if (show) draft.hiddenSections - secId else draft.hiddenSections + secId
                                            draft = draft.copy(hiddenSections = nextHidden)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = { draft = InsightsConfig() }
                    ) {
                        Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Reset")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onDismiss) { Text("Cancel") }
                        Button(
                            onClick = {
                                onSaveConfig(draft)
                                onDismiss()
                            },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Save Layout")
                        }
                    }
                }
            }
        }
    }
}

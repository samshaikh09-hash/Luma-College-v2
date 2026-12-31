package io.github.impostor343.luma.ui.screens.settings

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.impostor343.luma.data.db.SubjectEntity
import io.github.impostor343.luma.data.model.MascotExpression
import io.github.impostor343.luma.data.prefs.CustomStore
import io.github.impostor343.luma.data.prefs.LumaPreferences
import io.github.impostor343.luma.data.prefs.QUOTE_MOODS
import io.github.impostor343.luma.data.prefs.QUOTE_MOOD_ANY
import io.github.impostor343.luma.data.prefs.QUOTE_MOOD_AUTO
import io.github.impostor343.luma.data.prefs.QuoteMode
import io.github.impostor343.luma.domain.SubjectInitials
import io.github.impostor343.luma.domain.SubjectVisuals
import io.github.impostor343.luma.ui.LumaUiState
import io.github.impostor343.luma.ui.components.LumaCard
import io.github.impostor343.luma.ui.components.LumaDivider
import io.github.impostor343.luma.ui.components.LumaFilterPill
import io.github.impostor343.luma.ui.components.LumaMascotImage
import io.github.impostor343.luma.ui.components.LumaPillBadge
import io.github.impostor343.luma.ui.components.LumaPrimaryButton
import io.github.impostor343.luma.ui.components.LumaSecondaryButton
import io.github.impostor343.luma.ui.components.LumaSegmentedControl
import io.github.impostor343.luma.ui.components.LumaTonalButton
import io.github.impostor343.luma.ui.theme.LocalLumaColors
import io.github.impostor343.luma.ui.theme.MonoFontFamily
import io.github.impostor343.luma.widgets.AgendaWidgetProvider
import io.github.impostor343.luma.widgets.MascotWidgetProvider
import io.github.impostor343.luma.widgets.MonthlyCalendarWidgetProvider
import io.github.impostor343.luma.widgets.NextClassExamWidgetProvider
import io.github.impostor343.luma.widgets.NextUpWidgetConfig
import io.github.impostor343.luma.widgets.SubjectsGridWidgetConfig
import io.github.impostor343.luma.widgets.SubjectsGridWidgetProvider
import io.github.impostor343.luma.widgets.QuoteBackgroundStyle
import io.github.impostor343.luma.widgets.QuoteBlendPalette
import io.github.impostor343.luma.widgets.QuoteFontStyle
import io.github.impostor343.luma.widgets.QuoteLayoutStyle
import io.github.impostor343.luma.widgets.QuoteOutlineStyle
import io.github.impostor343.luma.widgets.QuoteTextSize
import io.github.impostor343.luma.widgets.QuoteWidgetProvider
import io.github.impostor343.luma.widgets.QuoteWidgetRenderer
import io.github.impostor343.luma.widgets.QuoteWidgetStyle

@Composable
fun SettingsWidgetsScreen(
    state: LumaUiState,
    onBack: () -> Unit,
    onUpdateMascot: (Boolean?, Boolean?, Boolean?, MascotExpression?) -> Unit,
    onUpdateCalendarTime: (Boolean?, Boolean?, Int?, Int?) -> Unit,
    onUpdateWidgetSettings: (
        mascotDeadlineDays: Int?,
        mascotIncludeExams: Boolean?,
        mascotTapAction: String?,
        calendarShowEvents: Boolean?,
        calendarHideCompleted: Boolean?,
        calendarMaxChips: Int?,
        agendaDefaultSection: String?,
        agendaShowAttendanceBanner: Boolean?,
        agendaShowLectures: Boolean?,
        agendaShowCollegeEvents: Boolean?,
        agendaShowPersonalEvents: Boolean?,
        agendaShowCompleted: Boolean?,
        agendaHorizonDays: Int?,
        agendaMaxItems: Int?
    ) -> Unit,
    onRefreshWidgets: () -> Unit,
    onShowMessage: (String) -> Unit,
    onSaveSubject: (SubjectEntity) -> Unit = {},
    onUpdateMascotTaskLabel: (
        enabled: Boolean?,
        mode: String?,
        position: String?,
        align: String?,
        textSp: Int?,
        maxLines: Int?,
        bold: Boolean?,
        bgEnabled: Boolean?,
        textColorHex: String?,
        gapDp: Int?,
        hideIdle: Boolean?,
        idleText: String?,
        showTime: Boolean?
    ) -> Unit = { _, _, _, _, _, _, _, _, _, _, _, _, _ -> }
) {
    val context = LocalContext.current
    val ext = LocalLumaColors.current
    val settings = state.settings
    val appWidgetMgr = remember { AppWidgetManager.getInstance(context) }

    val mascotCount = remember(state.settings) {
        runCatching {
            appWidgetMgr.getAppWidgetIds(ComponentName(context, MascotWidgetProvider::class.java)).size
        }.getOrDefault(0)
    }
    val calCount = remember(state.settings) {
        runCatching {
            appWidgetMgr.getAppWidgetIds(ComponentName(context, MonthlyCalendarWidgetProvider::class.java)).size
        }.getOrDefault(0)
    }
    val agendaCount = remember(state.settings) {
        runCatching {
            appWidgetMgr.getAppWidgetIds(ComponentName(context, AgendaWidgetProvider::class.java)).size
        }.getOrDefault(0)
    }
    val quoteCount = remember(state.settings) {
        runCatching {
            appWidgetMgr.getAppWidgetIds(ComponentName(context, QuoteWidgetProvider::class.java)).size
        }.getOrDefault(0)
    }
    val nextClassCount = remember(state.settings) {
        runCatching {
            appWidgetMgr.getAppWidgetIds(ComponentName(context, NextClassExamWidgetProvider::class.java)).size
        }.getOrDefault(0)
    }
    val subjectsGridCount = remember(state.settings) {
        runCatching {
            appWidgetMgr.getAppWidgetIds(ComponentName(context, SubjectsGridWidgetProvider::class.java)).size
        }.getOrDefault(0)
    }
    val totalPinned = mascotCount + calCount + agendaCount + quoteCount + nextClassCount + subjectsGridCount

    var quoteStyle by remember { mutableStateOf(QuoteWidgetRenderer.loadStyle(context)) }
    var previewQuote by remember { mutableStateOf(QuoteWidgetProvider.resolveCurrentQuote(context)) }
    var previewBackdrop by remember { mutableStateOf("sunset") }

    fun updateQuoteStyle(next: QuoteWidgetStyle) {
        quoteStyle = next
        QuoteWidgetRenderer.saveStyle(context, next)
        QuoteWidgetProvider.refreshNow(context, styleOverride = next)
    }

    fun pinWidget(providerClass: Class<*>, label: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && appWidgetMgr.isRequestPinAppWidgetSupported) {
            val ok = runCatching {
                appWidgetMgr.requestPinAppWidget(ComponentName(context, providerClass), null, null)
            }.getOrDefault(false)
            if (ok) {
                onShowMessage("Follow the launcher prompt to place the $label widget.")
            } else {
                onShowMessage("Long-press your home screen → Widgets → Luma to add $label.")
            }
        } else {
            onShowMessage("Long-press your home screen → Widgets → Luma to add $label.")
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 680.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SettingsSubHeader(
                eyebrow = "HOME SCREEN",
                title = "Widgets",
                onBack = onBack,
                badge = "$totalPinned PINNED"
            )
        }

        // Overview & Force Refresh Card
        item {
            LumaCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = "Live Widget Sync",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Every toggle below writes directly to Luma's widget store and redraws all home-screen widgets immediately.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    WidgetCountTile("Mascot", mascotCount, Modifier.weight(1f))
                    WidgetCountTile("Cal", calCount, Modifier.weight(1f))
                    WidgetCountTile("Agenda", agendaCount, Modifier.weight(1f))
                    WidgetCountTile("Quotes", quoteCount, Modifier.weight(1f))
                    WidgetCountTile("Next", nextClassCount, Modifier.weight(1f))
                }
                Spacer(Modifier.height(12.dp))
                LumaPrimaryButton(
                    text = "Refresh All Widgets Now",
                    onClick = onRefreshWidgets,
                    icon = Icons.Rounded.Refresh,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // 1. Companion / Mascot Widget
        item {
            LumaCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box {
                        LumaMascotImage(
                            expression = state.mascotExpression,
                            size = 56.dp,
                            interactive = true
                        )
                        if (settings.mascotShowDeadlineNumber && state.upcomingDeadlinesCount > 0) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.error),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = state.upcomingDeadlinesCount.coerceAtMost(99).toString(),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onError
                                )
                            }
                        }
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Companion Mascot Widget", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            text = "Transparent face widget with live mood & optional deadline counter.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                LumaDivider()
                Spacer(Modifier.height(4.dp))

                SettingsSwitchRow(
                    title = "Enable Mascot Widget Updates",
                    subtitle = "Sync mascot mood changes from Home & Sleep mode",
                    checked = settings.mascotWidgetEnabled,
                    onCheckedChange = { onUpdateMascot(it, null, null, null) }
                )
                SettingsSwitchRow(
                    title = "Show Deadline Badge",
                    subtitle = "Displays upcoming due count in top-right corner",
                    checked = settings.mascotShowDeadlineNumber,
                    onCheckedChange = { onUpdateMascot(null, it, null, null) }
                )
                if (settings.mascotShowDeadlineNumber) {
                    Spacer(Modifier.height(6.dp))
                    Text("Deadline Badge Window", style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1, 3, 7, 14).forEach { days ->
                            LumaFilterPill(
                                label = "${days}d",
                                selected = settings.widgetMascotDeadlineDays == days,
                                onClick = {
                                    onUpdateWidgetSettings(days, null, null, null, null, null, null, null, null, null, null, null, null, null)
                                }
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    SettingsSwitchRow(
                        title = "Include College Exams in Badge",
                        subtitle = "Count upcoming exams alongside assignments & deadlines",
                        checked = settings.widgetMascotIncludeExams,
                        onCheckedChange = {
                            onUpdateWidgetSettings(null, it, null, null, null, null, null, null, null, null, null, null, null, null)
                        }
                    )
                }

                SettingsSwitchRow(
                    title = "Automatic Mood Expression",
                    subtitle = "Reflects daily + monthly score, sleep & exams",
                    checked = settings.mascotAutoExpression,
                    onCheckedChange = { onUpdateMascot(null, null, it, null) }
                )

                if (!settings.mascotAutoExpression) {
                    Spacer(Modifier.height(6.dp))
                    Text("Manual Widget Expression", style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(MascotExpression.entries) { expr ->
                            LumaFilterPill(
                                label = expr.label,
                                selected = settings.mascotManualExpression == expr,
                                onClick = { onUpdateMascot(null, null, null, expr) }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Text("Widget Tap Action", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                val tapOptions = listOf(
                    "home" to "Home",
                    "calendar" to "Calendar",
                    "add_event" to "Quick Add",
                    "freestyle" to "Freestyle"
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(tapOptions) { (key, label) ->
                        LumaFilterPill(
                            label = label,
                            selected = settings.widgetMascotTapAction == key,
                            onClick = {
                                onUpdateWidgetSettings(null, null, key, null, null, null, null, null, null, null, null, null, null, null)
                            }
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                LumaDivider()
                Spacer(Modifier.height(6.dp))

                Text("Active Task Label on Mascot", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(
                    text = "Shows your currently active task name or category directly on the Mascot widget — no separate widget needed.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                SettingsSwitchRow(
                    title = "Show Active Task on Mascot",
                    subtitle = "Displays active scheduled task, started task, or live Freestyle",
                    checked = settings.mascotTaskEnabled,
                    onCheckedChange = {
                        onUpdateMascotTaskLabel(it, null, null, null, null, null, null, null, null, null, null, null, null)
                    }
                )
                if (settings.mascotTaskEnabled) {
                    Spacer(Modifier.height(6.dp))
                    // Live preview
                    val previewColor = remember(settings.mascotTaskTextColorHex, settings.mascotTaskBgEnabled) {
                        runCatching {
                            val raw = settings.mascotTaskTextColorHex.trim()
                            if (raw.isNotBlank()) Color(android.graphics.Color.parseColor(if (raw.startsWith("#")) raw else "#$raw"))
                            else if (settings.mascotTaskBgEnabled) Color(0xFF172026) else Color.White
                        }.getOrDefault(Color(0xFF172026))
                    }
                    val previewText = when (settings.mascotTaskMode) {
                        "CATEGORY" -> "Study"
                        "BOTH" -> "Study · Deep Focus"
                        else -> "Deep Focus"
                    } + if (settings.mascotTaskShowTime) " · 12:15–1:15 PM" else ""
                    val previewHAlign = when (settings.mascotTaskAlign) {
                        "START" -> Alignment.Start
                        "END" -> Alignment.End
                        else -> Alignment.CenterHorizontally
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        border = BorderStroke(0.8.dp, ext.cardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(settings.mascotTaskGapDp.dp)
                        ) {
                            @Composable
                            fun PreviewPill() {
                                Box(
                                    modifier = Modifier.fillMaxWidth(),
                                    contentAlignment = when (previewHAlign) {
                                        Alignment.Start -> Alignment.CenterStart
                                        Alignment.End -> Alignment.CenterEnd
                                        else -> Alignment.Center
                                    }
                                ) {
                                    Text(
                                        text = previewText,
                                        color = previewColor,
                                        fontWeight = if (settings.mascotTaskBold) FontWeight.Bold else FontWeight.Normal,
                                        fontSize = with(LocalDensity.current) { settings.mascotTaskTextSp.dp.toSp() },
                                        maxLines = settings.mascotTaskMaxLines,
                                        modifier = if (settings.mascotTaskBgEnabled) {
                                            Modifier
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(Color(0xEEF5F7F5))
                                                .padding(horizontal = 10.dp, vertical = 4.dp)
                                        } else Modifier
                                    )
                                }
                            }
                            if (settings.mascotTaskPosition == "TOP") PreviewPill()
                            LumaMascotImage(expression = state.mascotExpression, size = 56.dp, interactive = false)
                            if (settings.mascotTaskPosition != "TOP") PreviewPill()
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Text("Label Content", style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("NAME" to "Name", "CATEGORY" to "Category", "BOTH" to "Both").forEach { (k, l) ->
                            LumaFilterPill(
                                label = l,
                                selected = settings.mascotTaskMode == k,
                                onClick = {
                                    onUpdateMascotTaskLabel(null, k, null, null, null, null, null, null, null, null, null, null, null)
                                }
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Text("Position & Alignment", style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("BOTTOM" to "Below", "TOP" to "Above").forEach { (k, l) ->
                            LumaFilterPill(
                                label = l,
                                selected = settings.mascotTaskPosition == k,
                                onClick = {
                                    onUpdateMascotTaskLabel(null, null, k, null, null, null, null, null, null, null, null, null, null)
                                }
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                        listOf("START" to "L", "CENTER" to "C", "END" to "R").forEach { (k, l) ->
                            LumaFilterPill(
                                label = l,
                                selected = settings.mascotTaskAlign == k,
                                onClick = {
                                    onUpdateMascotTaskLabel(null, null, null, k, null, null, null, null, null, null, null, null, null)
                                }
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Text("Text Size (${settings.mascotTaskTextSp}sp) & Spacing (${settings.mascotTaskGapDp}dp)", style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = settings.mascotTaskTextSp.toFloat(),
                        onValueChange = {
                            onUpdateMascotTaskLabel(null, null, null, null, it.toInt(), null, null, null, null, null, null, null, null)
                        },
                        valueRange = 9f..18f,
                        steps = 8
                    )
                    Slider(
                        value = settings.mascotTaskGapDp.toFloat(),
                        onValueChange = {
                            onUpdateMascotTaskLabel(null, null, null, null, null, null, null, null, null, it.toInt(), null, null, null)
                        },
                        valueRange = 0f..14f,
                        steps = 13
                    )

                    Text("Max Lines", style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1, 2, 3).forEach { lines ->
                            LumaFilterPill(
                                label = "$lines",
                                selected = settings.mascotTaskMaxLines == lines,
                                onClick = {
                                    onUpdateMascotTaskLabel(null, null, null, null, null, lines, null, null, null, null, null, null, null)
                                }
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Text("Text Color", style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.height(4.dp))
                    val swatchOptions = listOf(
                        "" to "Auto",
                        "#172026" to "Ink",
                        "#FFFFFF" to "White",
                        "#2D6A4F" to "Sage",
                        "#1E5F9E" to "Ocean",
                        "#B45309" to "Amber",
                        "#9D174D" to "Berry"
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(swatchOptions) { (hex, label) ->
                            LumaFilterPill(
                                label = label,
                                selected = settings.mascotTaskTextColorHex.equals(hex, ignoreCase = true),
                                onClick = {
                                    onUpdateMascotTaskLabel(null, null, null, null, null, null, null, null, hex, null, null, null, null)
                                }
                            )
                        }
                    }

                    SettingsSwitchRow(
                        title = "Bold Label Text",
                        subtitle = "Easier to read over busy wallpapers",
                        checked = settings.mascotTaskBold,
                        onCheckedChange = {
                            onUpdateMascotTaskLabel(null, null, null, null, null, null, it, null, null, null, null, null, null)
                        }
                    )
                    SettingsSwitchRow(
                        title = "Soft Pill Background",
                        subtitle = "Adds a crisp translucent backdrop behind the text",
                        checked = settings.mascotTaskBgEnabled,
                        onCheckedChange = {
                            onUpdateMascotTaskLabel(null, null, null, null, null, null, null, it, null, null, null, null, null)
                        }
                    )
                    SettingsSwitchRow(
                        title = "Show Time Range",
                        subtitle = "Append start–end time next to active task",
                        checked = settings.mascotTaskShowTime,
                        onCheckedChange = {
                            onUpdateMascotTaskLabel(null, null, null, null, null, null, null, null, null, null, null, null, it)
                        }
                    )
                    SettingsSwitchRow(
                        title = "Hide When Idle",
                        subtitle = "Hide label when no task or Freestyle is running",
                        checked = settings.mascotTaskHideIdle,
                        onCheckedChange = {
                            onUpdateMascotTaskLabel(null, null, null, null, null, null, null, null, null, null, it, null, null)
                        }
                    )
                    if (!settings.mascotTaskHideIdle) {
                        var idleDraft by remember(settings.mascotTaskIdleText) { mutableStateOf(settings.mascotTaskIdleText) }
                        OutlinedTextField(
                            value = idleDraft,
                            onValueChange = {
                                idleDraft = it
                                onUpdateMascotTaskLabel(null, null, null, null, null, null, null, null, null, null, null, it, null)
                            },
                            label = { Text("Idle text") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                LumaTonalButton(
                    text = "Pin Companion Widget to Home",
                    onClick = { pinWidget(MascotWidgetProvider::class.java, "Companion Mascot") },
                    icon = Icons.Rounded.AddToHomeScreen,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // 2. Monthly Calendar Widget
        item {
            LumaCard {
                SettingsSectionHeading(icon = Icons.Rounded.CalendarMonth, title = "Monthly Calendar Widget")
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Full-month grid with category-coloured event chips, quick + add button, and month navigation.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                LumaDivider()
                Spacer(Modifier.height(4.dp))

                SettingsSwitchRow(
                    title = "Show Event Title Chips",
                    subtitle = "Display coloured task & lecture titles inside date cells",
                    checked = settings.widgetCalendarShowEvents,
                    onCheckedChange = {
                        onUpdateWidgetSettings(null, null, null, it, null, null, null, null, null, null, null, null, null, null)
                    }
                )
                if (settings.widgetCalendarShowEvents) {
                    SettingsSwitchRow(
                        title = "Hide Completed Events",
                        subtitle = "Keep calendar cells focused only on open items",
                        checked = settings.widgetCalendarHideCompleted,
                        onCheckedChange = {
                            onUpdateWidgetSettings(null, null, null, null, it, null, null, null, null, null, null, null, null, null)
                        }
                    )
                    Spacer(Modifier.height(6.dp))
                    Text("Max Event Chips per Day Cell", style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.height(6.dp))
                    LumaSegmentedControl(
                        items = listOf(1, 2),
                        selected = settings.widgetCalendarMaxChips,
                        labelFor = { if (it == 1) "1 Chip (Clean)" else "2 Chips (Detailed)" },
                        onSelect = { max ->
                            onUpdateWidgetSettings(null, null, null, null, null, max, null, null, null, null, null, null, null, null)
                        }
                    )
                }

                Spacer(Modifier.height(12.dp))
                Text("Week Starts On (Synced with Calendar)", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                LumaSegmentedControl(
                    items = listOf(false, true),
                    selected = settings.weekStartsMonday,
                    labelFor = { if (it) "Monday (M–S)" else "Sunday (S–S)" },
                    onSelect = { mon -> onUpdateCalendarTime(null, mon, null, null) }
                )

                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    LumaSecondaryButton(
                        text = "Jump to Today",
                        onClick = {
                            LumaPreferences(context).setWidgetPrefInt("calendar_widget_month_offset", 0)
                            onRefreshWidgets()
                        },
                        icon = Icons.Rounded.Today,
                        modifier = Modifier.weight(1f)
                    )
                    LumaTonalButton(
                        text = "Pin Widget",
                        onClick = { pinWidget(MonthlyCalendarWidgetProvider::class.java, "Monthly Calendar") },
                        icon = Icons.Rounded.AddToHomeScreen,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // 3. Configurable Agenda Widget
        item {
            LumaCard {
                SettingsSectionHeading(icon = Icons.Rounded.ViewAgenda, title = "Configurable Agenda Widget")
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Dual-tab College & Personal agenda widget. Toggle individual sections, upcoming horizon, and item density.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                LumaDivider()
                Spacer(Modifier.height(10.dp))

                Text("Active / Default Tab", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                LumaSegmentedControl(
                    items = listOf(AgendaWidgetProvider.SECTION_COLLEGE, AgendaWidgetProvider.SECTION_PERSONAL),
                    selected = settings.widgetAgendaDefaultSection,
                    labelFor = { if (it == AgendaWidgetProvider.SECTION_COLLEGE) "College Tab" else "Personal Tab" },
                    onSelect = { sec ->
                        onUpdateWidgetSettings(null, null, null, null, null, null, sec, null, null, null, null, null, null, null)
                    }
                )

                Spacer(Modifier.height(10.dp))
                Text("Visible Agenda Sections", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(4.dp))

                SettingsSwitchRow(
                    title = "Attendance Summary Banner",
                    subtitle = "Show semester attendance %, safe skips & recovery alert",
                    checked = settings.widgetAgendaShowAttendanceBanner,
                    onCheckedChange = {
                        onUpdateWidgetSettings(null, null, null, null, null, null, null, it, null, null, null, null, null, null)
                    }
                )
                SettingsSwitchRow(
                    title = "Today's Timetable Lectures",
                    subtitle = "List today's scheduled classes with live attendance status",
                    checked = settings.widgetAgendaShowLectures,
                    onCheckedChange = {
                        onUpdateWidgetSettings(null, null, null, null, null, null, null, null, it, null, null, null, null, null)
                    }
                )
                SettingsSwitchRow(
                    title = "Upcoming College Events & Exams",
                    subtitle = "Show exams, assignments & academic deadlines in College tab",
                    checked = settings.widgetAgendaShowCollegeEvents,
                    onCheckedChange = {
                        onUpdateWidgetSettings(null, null, null, null, null, null, null, null, null, it, null, null, null, null)
                    }
                )
                SettingsSwitchRow(
                    title = "Personal Tasks & Events",
                    subtitle = "Show tasks, projects, reading & custom items in Personal tab",
                    checked = settings.widgetAgendaShowPersonalEvents,
                    onCheckedChange = {
                        onUpdateWidgetSettings(null, null, null, null, null, null, null, null, null, null, it, null, null, null)
                    }
                )
                SettingsSwitchRow(
                    title = "Include Completed Items",
                    subtitle = "Display finished tasks with strikethrough instead of hiding",
                    checked = settings.widgetAgendaShowCompleted,
                    onCheckedChange = {
                        onUpdateWidgetSettings(null, null, null, null, null, null, null, null, null, null, null, it, null, null)
                    }
                )

                Spacer(Modifier.height(10.dp))
                Text("Upcoming Horizon", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "How far ahead regular events and tasks appear in both tabs.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf(1, 3, 7, 14, 30, 60, 90)) { days ->
                        LumaFilterPill(
                            label = if (days == 1) "Today" else "${days}d",
                            selected = settings.widgetAgendaHorizonDays == days,
                            onClick = {
                                onUpdateWidgetSettings(null, null, null, null, null, null, null, null, null, null, null, null, days, null)
                            }
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                val agendaPrefs = remember(context) { LumaPreferences(context) }
                var examHorizonDays by remember {
                    mutableIntStateOf(
                        agendaPrefs.getWidgetPrefInt(
                            io.github.impostor343.luma.widgets.AgendaWidgetClassifier.PREF_EXAM_HORIZON_DAYS,
                            io.github.impostor343.luma.widgets.AgendaWidgetClassifier.DEFAULT_EXAM_HORIZON_DAYS
                        )
                    )
                }
                Text("Exams & Academic Deadlines Window", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "College exams, assignments & subject-linked deadlines stay visible in the College tab up to this many days ahead — even if your general horizon is shorter.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf(7, 14, 30, 60, 90)) { days ->
                        LumaFilterPill(
                            label = "${days} Days",
                            selected = examHorizonDays == days,
                            onClick = {
                                examHorizonDays = days
                                agendaPrefs.setWidgetPrefInt(
                                    io.github.impostor343.luma.widgets.AgendaWidgetClassifier.PREF_EXAM_HORIZON_DAYS,
                                    days
                                )
                                onRefreshWidgets()
                            }
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                Text("Maximum Items Listed", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf(15, 30, 60, 100, 120)) { cap ->
                        LumaFilterPill(
                            label = "$cap",
                            selected = settings.widgetAgendaMaxItems == cap,
                            onClick = {
                                onUpdateWidgetSettings(null, null, null, null, null, null, null, null, null, null, null, null, null, cap)
                            }
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                LumaTonalButton(
                    text = "Pin Agenda Widget to Home",
                    onClick = { pinWidget(AgendaWidgetProvider::class.java, "College & Personal Agenda") },
                    icon = Icons.Rounded.AddToHomeScreen,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // 4. Customizable Wallpaper Quotes Widget (Real 9 TTF Fonts + Backgrounds + Solid/Gradient + Moods)
        item {
            val density = LocalDensity.current.density
            val quoteMode = CustomStore.quoteMode.value
            val customLineCount = CustomStore.customLines.value.count { it.enabled }
            val moodQuotesOn = CustomStore.moodBasedQuotesEnabled.value
            val activeMood = CustomStore.activeQuoteMood.value
            val sourceSummary = buildString {
                append(
                    when (quoteMode) {
                        QuoteMode.BUILT_IN -> "Built-in quotes"
                        QuoteMode.BOTH -> "Built-in + $customLineCount custom"
                        QuoteMode.MINE -> if (customLineCount > 0) "$customLineCount custom lines" else "My lines"
                        QuoteMode.OFF -> if (customLineCount > 0) "$customLineCount custom lines" else "Built-in lines"
                    }
                )
                if (moodQuotesOn) append(" · Mood: $activeMood")
            }

            val previewBitmap = remember(previewQuote.text, previewQuote.speaker, quoteStyle, density) {
                QuoteWidgetRenderer.renderQuoteBitmap(
                    context = context,
                    quoteText = previewQuote.text,
                    speaker = previewQuote.speaker,
                    style = quoteStyle,
                    widthPx = (320 * density).toInt().coerceIn(480, 960),
                    heightPx = (180 * density).toInt().coerceIn(270, 540),
                    density = density
                )
            }

            val backdropBrush = remember(previewBackdrop) {
                when (previewBackdrop) {
                    "bright" -> Brush.linearGradient(
                        listOf(Color(0xFFE0F2FE), Color(0xFFFEF3C7), Color(0xFFFCE7F3))
                    )
                    "night" -> Brush.linearGradient(
                        listOf(Color(0xFF0F172A), Color(0xFF1E1B4B), Color(0xFF312E81))
                    )
                    else -> Brush.linearGradient(
                        listOf(Color(0xFF3B1D5E), Color(0xFF9D3C72), Color(0xFFE88D67))
                    )
                }
            }

            LumaCard {
                SettingsSectionHeading(icon = Icons.Rounded.FormatQuote, title = "Wallpaper Quotes Widget")
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Every font, color, glass card, outline, shadow, author & mood setting updates your real home-screen Quotes Widget immediately.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                LumaPillBadge(
                    label = sourceSummary,
                    color = MaterialTheme.colorScheme.primary
                )

                Spacer(Modifier.height(12.dp))

                // Live WYSIWYG widget preview over switchable wallpaper backdrops
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(192.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(backdropBrush)
                        .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
                        .padding(10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        bitmap = previewBitmap.asImageBitmap(),
                        contentDescription = "Quotes widget preview",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Backdrop:",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    listOf("bright" to "Bright", "sunset" to "Colorful", "night" to "Dark").forEach { (key, label) ->
                        LumaFilterPill(
                            label = label,
                            selected = previewBackdrop == key,
                            onClick = { previewBackdrop = key }
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                LumaDivider()
                Spacer(Modifier.height(10.dp))

                // 9 Genuinely Distinct Bundled TTF Fonts
                Text("Font Family (${QuoteFontStyle.entries.size} Real Fonts)", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(QuoteFontStyle.entries) { fontOpt ->
                        val selected = quoteStyle.font == fontOpt
                        val composeFamily = remember(fontOpt) { FontFamily(Font(fontOpt.fontRes)) }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f) else ext.cardSoftBg,
                            border = BorderStroke(
                                width = if (selected) 2.dp else 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { updateQuoteStyle(quoteStyle.copy(font = fontOpt)) }
                        ) {
                            Column(
                                modifier = Modifier
                                    .width(108.dp)
                                    .padding(horizontal = 10.dp, vertical = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = "Aa",
                                    fontFamily = composeFamily,
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = fontOpt.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1
                                )
                                Text(
                                    text = fontOpt.sampleTag,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                Text("Widget Card Background", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(QuoteBackgroundStyle.entries) { bg ->
                        LumaFilterPill(
                            label = bg.label,
                            selected = quoteStyle.backgroundStyle == bg,
                            onClick = { updateQuoteStyle(quoteStyle.copy(backgroundStyle = bg)) }
                        )
                    }
                }
                if (quoteStyle.backgroundStyle != QuoteBackgroundStyle.TRANSPARENT) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Card Opacity: ${(quoteStyle.backgroundOpacity * 100f).toInt()}%",
                        style = MaterialTheme.typography.labelMedium
                    )
                    Slider(
                        value = quoteStyle.backgroundOpacity,
                        onValueChange = { raw ->
                            val snapped = (kotlin.math.round(raw * 20f) / 20f).coerceIn(0.15f, 0.92f)
                            updateQuoteStyle(quoteStyle.copy(backgroundOpacity = snapped))
                        },
                        valueRange = 0.15f..0.92f
                    )
                }

                Spacer(Modifier.height(10.dp))
                Text("Color Mode", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                val colorMode = when {
                    quoteStyle.useSolidColor -> "solid"
                    quoteStyle.useCustomBlend -> "custom"
                    else -> "palette"
                }
                LumaSegmentedControl(
                    items = listOf("palette", "custom", "solid"),
                    selected = colorMode,
                    labelFor = {
                        when (it) {
                            "solid" -> "Solid"
                            "custom" -> "2-Color"
                            else -> "Palettes"
                        }
                    },
                    onSelect = { mode ->
                        when (mode) {
                            "solid" -> updateQuoteStyle(quoteStyle.copy(useSolidColor = true, useCustomBlend = false))
                            "custom" -> updateQuoteStyle(quoteStyle.copy(useSolidColor = false, useCustomBlend = true))
                            else -> updateQuoteStyle(quoteStyle.copy(useSolidColor = false, useCustomBlend = false))
                        }
                    }
                )

                Spacer(Modifier.height(10.dp))
                when (colorMode) {
                    "solid" -> {
                        Text("Solid Text Color", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(6.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(QuoteWidgetRenderer.CUSTOM_COLOR_SWATCHES) { (_, argb) ->
                                val selected = quoteStyle.solidColor == argb
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .background(Color(argb))
                                        .border(
                                            width = if (selected) 3.dp else 1.dp,
                                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                            shape = CircleShape
                                        )
                                        .clickable {
                                            updateQuoteStyle(quoteStyle.copy(solidColor = argb, useSolidColor = true))
                                        }
                                )
                            }
                        }
                    }
                    "custom" -> {
                        Text("Top Blend Color", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(6.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(QuoteWidgetRenderer.CUSTOM_COLOR_SWATCHES) { (_, argb) ->
                                val selected = quoteStyle.customStartColor == argb
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(Color(argb))
                                        .border(
                                            width = if (selected) 3.dp else 1.dp,
                                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                            shape = CircleShape
                                        )
                                        .clickable {
                                            updateQuoteStyle(quoteStyle.copy(customStartColor = argb, useCustomBlend = true, useSolidColor = false))
                                        }
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text("Bottom Blend Color", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(6.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(QuoteWidgetRenderer.CUSTOM_COLOR_SWATCHES) { (_, argb) ->
                                val selected = quoteStyle.customEndColor == argb
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(Color(argb))
                                        .border(
                                            width = if (selected) 3.dp else 1.dp,
                                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                            shape = CircleShape
                                        )
                                        .clickable {
                                            updateQuoteStyle(quoteStyle.copy(customEndColor = argb, useCustomBlend = true, useSolidColor = false))
                                        }
                                )
                            }
                        }
                    }
                    else -> {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(QuoteBlendPalette.entries) { palette ->
                                val selected = !quoteStyle.useCustomBlend && !quoteStyle.useSolidColor && quoteStyle.palette == palette
                                val swatchColors = palette.colors.map { Color(it) }
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f) else ext.cardSoftBg,
                                    border = BorderStroke(
                                        width = if (selected) 2.dp else 1.dp,
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                                    ),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable {
                                            updateQuoteStyle(quoteStyle.copy(palette = palette, useCustomBlend = false, useSolidColor = false))
                                        }
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .width(96.dp)
                                            .padding(8.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(22.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(Brush.horizontalGradient(swatchColors))
                                                .border(1.dp, Color(palette.darkOutline).copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                                        )
                                        Text(
                                            text = palette.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                Text("Text Outline", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(QuoteOutlineStyle.entries) { outline ->
                        LumaFilterPill(
                            label = outline.label,
                            selected = quoteStyle.outline == outline,
                            onClick = { updateQuoteStyle(quoteStyle.copy(outline = outline)) }
                        )
                    }
                }

                if (quoteStyle.outline != QuoteOutlineStyle.NONE) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Outline Thickness: ${(quoteStyle.outlineWidthScale * 100f).toInt()}%",
                        style = MaterialTheme.typography.labelMedium
                    )
                    Slider(
                        value = quoteStyle.outlineWidthScale,
                        onValueChange = { raw ->
                            val snapped = (kotlin.math.round(raw * 20f) / 20f).coerceIn(0.60f, 1.80f)
                            updateQuoteStyle(quoteStyle.copy(outlineWidthScale = snapped))
                        },
                        valueRange = 0.60f..1.80f
                    )
                }

                Spacer(Modifier.height(8.dp))
                Text("Layout Alignment", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                LumaSegmentedControl(
                    items = QuoteLayoutStyle.entries,
                    selected = quoteStyle.layout,
                    labelFor = {
                        when (it) {
                            QuoteLayoutStyle.STAGGERED -> "Staggered"
                            QuoteLayoutStyle.CENTERED -> "Centered"
                            QuoteLayoutStyle.LEFT_EDITORIAL -> "Editorial"
                        }
                    },
                    onSelect = { updateQuoteStyle(quoteStyle.copy(layout = it)) }
                )

                Spacer(Modifier.height(10.dp))
                SettingsSwitchRow(
                    title = "Show Author / Speaker",
                    subtitle = "Display \"— Speaker\" neatly beneath the quote",
                    checked = quoteStyle.showSpeaker,
                    onCheckedChange = { updateQuoteStyle(quoteStyle.copy(showSpeaker = it)) }
                )
                SettingsSwitchRow(
                    title = "Italic Slant",
                    subtitle = "Apply expressive italic tilt to the quote text",
                    checked = quoteStyle.italicize,
                    onCheckedChange = { updateQuoteStyle(quoteStyle.copy(italicize = it)) }
                )
                SettingsSwitchRow(
                    title = "ALL CAPS Display",
                    subtitle = "Transform quote text to bold uppercase poster style",
                    checked = quoteStyle.uppercase,
                    onCheckedChange = { updateQuoteStyle(quoteStyle.copy(uppercase = it)) }
                )
                SettingsSwitchRow(
                    title = "Ambient Drop Shadow",
                    subtitle = "Boost contrast over busy wallpapers",
                    checked = quoteStyle.dropShadow,
                    onCheckedChange = { updateQuoteStyle(quoteStyle.copy(dropShadow = it)) }
                )

                Spacer(Modifier.height(8.dp))
                Text("Text Size Preset", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(QuoteTextSize.entries) { sz ->
                        LumaFilterPill(
                            label = sz.label,
                            selected = quoteStyle.textSize == sz,
                            onClick = { updateQuoteStyle(quoteStyle.copy(textSize = sz)) }
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Quote Scale: ${(quoteStyle.textScale * 100f).toInt()}%",
                        style = MaterialTheme.typography.labelLarge
                    )
                    if ((quoteStyle.textScale * 100f).toInt() != 100) {
                        TextButton(
                            onClick = { updateQuoteStyle(quoteStyle.copy(textScale = 1.0f)) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                        ) {
                            Text("Reset", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                Slider(
                    value = quoteStyle.textScale,
                    onValueChange = { raw ->
                        val snapped = (kotlin.math.round(raw * 20f) / 20f).coerceIn(0.60f, 1.80f)
                        updateQuoteStyle(quoteStyle.copy(textScale = snapped))
                    },
                    valueRange = 0.60f..1.80f
                )

                Text(
                    text = "Line Spacing: ${(quoteStyle.lineSpacingScale * 100f).toInt()}%",
                    style = MaterialTheme.typography.labelLarge
                )
                Slider(
                    value = quoteStyle.lineSpacingScale,
                    onValueChange = { raw ->
                        val snapped = (kotlin.math.round(raw * 20f) / 20f).coerceIn(0.85f, 1.45f)
                        updateQuoteStyle(quoteStyle.copy(lineSpacingScale = snapped))
                    },
                    valueRange = 0.85f..1.45f
                )

                Text(
                    text = "Letter Spacing: +${(quoteStyle.letterSpacingExtra * 100f).toInt()}%",
                    style = MaterialTheme.typography.labelLarge
                )
                Slider(
                    value = quoteStyle.letterSpacingExtra,
                    onValueChange = { raw ->
                        val snapped = (kotlin.math.round(raw * 50f) / 50f).coerceIn(0.0f, 0.16f)
                        updateQuoteStyle(quoteStyle.copy(letterSpacingExtra = snapped))
                    },
                    valueRange = 0.0f..0.16f
                )

                Spacer(Modifier.height(8.dp))
                LumaDivider()
                Spacer(Modifier.height(8.dp))

                SettingsSwitchRow(
                    title = "Mascot Mood Quotes",
                    subtitle = "Show quotes matched to your live Mascot mood (full checklist in Freestyle & Quotes)",
                    checked = moodQuotesOn,
                    onCheckedChange = {
                        CustomStore.setMoodBasedQuotesEnabled(it)
                        previewQuote = QuoteWidgetProvider.shuffleAndRefresh(context)
                    }
                )
                if (moodQuotesOn) {
                    Spacer(Modifier.height(6.dp))
                    val moodChoices = remember { listOf(QUOTE_MOOD_AUTO) + QUOTE_MOODS.filter { it != QUOTE_MOOD_ANY } }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(moodChoices) { m ->
                            LumaFilterPill(
                                label = if (m == QUOTE_MOOD_AUTO) "Auto (Live Mascot)" else m,
                                selected = activeMood.equals(m, ignoreCase = true),
                                onClick = {
                                    CustomStore.setActiveQuoteMood(m)
                                    previewQuote = QuoteWidgetProvider.shuffleAndRefresh(context)
                                }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Text("Tap Action", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                LumaSegmentedControl(
                    items = listOf(QuoteWidgetStyle.TAP_SHUFFLE, QuoteWidgetStyle.TAP_HOME),
                    selected = quoteStyle.tapAction,
                    labelFor = { if (it == QuoteWidgetStyle.TAP_SHUFFLE) "Next Quote" else "Open Luma" },
                    onSelect = { updateQuoteStyle(quoteStyle.copy(tapAction = it)) }
                )

                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    LumaSecondaryButton(
                        text = "Next Quote",
                        onClick = {
                            previewQuote = QuoteWidgetProvider.shuffleAndRefresh(context)
                        },
                        icon = Icons.Rounded.Shuffle,
                        modifier = Modifier.weight(1f)
                    )
                    LumaTonalButton(
                        text = "Pin Widget",
                        onClick = { pinWidget(QuoteWidgetProvider::class.java, "Wallpaper Quotes") },
                        icon = Icons.Rounded.AddToHomeScreen,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // 5. Next Up Single-Item Widget (4×4) — Lecture-only attendance + full customisation
        item {
            var nextUpConfig by remember { mutableStateOf(NextUpWidgetConfig.load(context)) }
            fun updateNextUp(next: NextUpWidgetConfig) {
                nextUpConfig = next
                NextUpWidgetConfig.save(context, next)
                NextClassExamWidgetProvider.refreshNow(context)
            }

            LumaCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    SettingsSectionHeading(icon = Icons.Rounded.School, title = "Next Up: Lecture / Exam (4×4)")
                    LumaPillBadge(label = "4×4", color = MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Shows the single next lecture, exam, or submission with live countdown and 1-tap actions. Attendance is strictly shown for lectures only — never for exams.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(Modifier.height(10.dp))
                LumaDivider()
                Spacer(Modifier.height(10.dp))

                Text("Card Theme", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(
                        listOf(
                            NextUpWidgetConfig.THEME_LIGHT to "Light",
                            NextUpWidgetConfig.THEME_GLASS to "Frosted",
                            NextUpWidgetConfig.THEME_DARK to "Dark",
                            NextUpWidgetConfig.THEME_TRANSPARENT to "Transparent"
                        )
                    ) { (key, label) ->
                        LumaFilterPill(
                            label = label,
                            selected = nextUpConfig.themeMode == key,
                            onClick = { updateNextUp(nextUpConfig.copy(themeMode = key)) }
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                Text("Hero Title Size", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                LumaSegmentedControl(
                    items = listOf(NextUpWidgetConfig.SIZE_COMPACT, NextUpWidgetConfig.SIZE_MEDIUM, NextUpWidgetConfig.SIZE_LARGE),
                    selected = nextUpConfig.titleSizeMode,
                    labelFor = {
                        when (it) {
                            NextUpWidgetConfig.SIZE_COMPACT -> "Compact"
                            NextUpWidgetConfig.SIZE_MEDIUM -> "Medium"
                            else -> "Large"
                        }
                    },
                    onSelect = { updateNextUp(nextUpConfig.copy(titleSizeMode = it)) }
                )

                Spacer(Modifier.height(10.dp))
                Text("Corner Radius: ${nextUpConfig.cornerRadiusDp}dp", style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = nextUpConfig.cornerRadiusDp.toFloat(),
                    onValueChange = { updateNextUp(nextUpConfig.copy(cornerRadiusDp = it.toInt())) },
                    valueRange = 8f..32f,
                    steps = 23
                )

                var headerDraft by remember(nextUpConfig.customHeaderLabel) { mutableStateOf(nextUpConfig.customHeaderLabel) }
                OutlinedTextField(
                    value = headerDraft,
                    onValueChange = {
                        headerDraft = it.take(24)
                        updateNextUp(nextUpConfig.copy(customHeaderLabel = headerDraft))
                    },
                    label = { Text("Custom Header Badge (blank = Auto)") },
                    placeholder = { Text("e.g. UP NEXT") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                var emptyDraft by remember(nextUpConfig.emptyMessage) { mutableStateOf(nextUpConfig.emptyMessage) }
                OutlinedTextField(
                    value = emptyDraft,
                    onValueChange = {
                        emptyDraft = it.take(40)
                        updateNextUp(nextUpConfig.copy(emptyMessage = emptyDraft))
                    },
                    label = { Text("Empty State Message") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(10.dp))
                Text("Accent Color Override", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        LumaFilterPill(
                            label = "Auto",
                            selected = nextUpConfig.accentOverrideHex.isBlank(),
                            onClick = { updateNextUp(nextUpConfig.copy(accentOverrideHex = "")) }
                        )
                    }
                    items(SubjectVisuals.backgroundPaletteHex.take(12)) { hex ->
                        val c = SubjectVisuals.parseColorOrDefault(hex)
                        val selected = nextUpConfig.accentOverrideHex.equals(hex, ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(c)
                                .border(
                                    width = if (selected) 2.5.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.onSurface else ext.cardBorder,
                                    shape = CircleShape
                                )
                                .clickable { updateNextUp(nextUpConfig.copy(accentOverrideHex = hex)) }
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                Text("Visible Content", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                SettingsSwitchRow(
                    title = "Attendance Badge (Lectures Only)",
                    subtitle = "Shows % & skip count strictly on lectures — always hidden for exams",
                    checked = nextUpConfig.showAttendanceOnLectures,
                    onCheckedChange = { updateNextUp(nextUpConfig.copy(showAttendanceOnLectures = it)) }
                )
                SettingsSwitchRow(
                    title = "Full Subject / Event Subtitle",
                    subtitle = "Show full name beneath large initials",
                    checked = nextUpConfig.showSubtitle,
                    onCheckedChange = { updateNextUp(nextUpConfig.copy(showSubtitle = it)) }
                )
                SettingsSwitchRow(
                    title = "Live Countdown Timer",
                    subtitle = "Show ticking timer or days-away pill",
                    checked = nextUpConfig.showCountdown,
                    onCheckedChange = { updateNextUp(nextUpConfig.copy(showCountdown = it)) }
                )
                SettingsSwitchRow(
                    title = "Class & Floor / Location",
                    subtitle = "Show room, floor, and building line",
                    checked = nextUpConfig.showLocation,
                    onCheckedChange = { updateNextUp(nextUpConfig.copy(showLocation = it)) }
                )
                SettingsSwitchRow(
                    title = "Day & Time Slot",
                    subtitle = "Show formatted schedule time underneath location",
                    checked = nextUpConfig.showTimeSlot,
                    onCheckedChange = { updateNextUp(nextUpConfig.copy(showTimeSlot = it)) }
                )
                SettingsSwitchRow(
                    title = "Quick Action Buttons",
                    subtitle = "1-tap Skipped/Attended (lectures) or Open/Mark Done (events)",
                    checked = nextUpConfig.showActionButtons,
                    onCheckedChange = { updateNextUp(nextUpConfig.copy(showActionButtons = it)) }
                )

                Spacer(Modifier.height(8.dp))
                Text("Included Item Types", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        LumaFilterPill(
                            label = "Lectures",
                            selected = nextUpConfig.includeLectures,
                            onClick = { updateNextUp(nextUpConfig.copy(includeLectures = !nextUpConfig.includeLectures)) }
                        )
                    }
                    item {
                        LumaFilterPill(
                            label = "Exams",
                            selected = nextUpConfig.includeExams,
                            onClick = { updateNextUp(nextUpConfig.copy(includeExams = !nextUpConfig.includeExams)) }
                        )
                    }
                    item {
                        LumaFilterPill(
                            label = "Submissions",
                            selected = nextUpConfig.includeSubmissions,
                            onClick = { updateNextUp(nextUpConfig.copy(includeSubmissions = !nextUpConfig.includeSubmissions)) }
                        )
                    }
                    item {
                        LumaFilterPill(
                            label = "Other College",
                            selected = nextUpConfig.includeOtherCollege,
                            onClick = { updateNextUp(nextUpConfig.copy(includeOtherCollege = !nextUpConfig.includeOtherCollege)) }
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LumaSecondaryButton(
                        text = "Reset",
                        onClick = { updateNextUp(NextUpWidgetConfig()) },
                        icon = Icons.Rounded.RestartAlt,
                        modifier = Modifier.weight(1f)
                    )
                    LumaTonalButton(
                        text = "Pin 4×4 Widget",
                        onClick = { pinWidget(NextClassExamWidgetProvider::class.java, "Next Up (4×4)") },
                        icon = Icons.Rounded.AddToHomeScreen,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // 6. Customisable Subjects Notes & Materials Widget (4×4, up to 12 icons, ALL app symbols, NO attendance)
        item {
            var sgConfig by remember { mutableStateOf(SubjectsGridWidgetConfig.load(context)) }
            var selectedIconCategory by remember { mutableStateOf("All") }
            var expandedSubjectId by remember { mutableStateOf<String?>(null) }

            fun updateSg(next: SubjectsGridWidgetConfig) {
                sgConfig = next
                SubjectsGridWidgetConfig.save(context, next)
                SubjectsGridWidgetProvider.refreshNow(context)
            }

            LumaCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    SettingsSectionHeading(icon = Icons.Rounded.Apps, title = "Subjects Notes & Materials")
                    LumaPillBadge(label = "All Symbols • 4×4", color = MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Quick-access widget rendering every exact symbol from Luma's ${SubjectVisuals.iconOptions.size - 1}+ icon library across up to 12 subjects (no attendance shown).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(Modifier.height(10.dp))
                LumaDivider()
                Spacer(Modifier.height(10.dp))

                Text("Widget Backdrop Style", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(
                        listOf(
                            SubjectsGridWidgetConfig.CARD_TRANSPARENT to "Transparent",
                            SubjectsGridWidgetConfig.CARD_FROSTED to "Frosted",
                            SubjectsGridWidgetConfig.CARD_DARK_GLASS to "Dark Glass",
                            SubjectsGridWidgetConfig.CARD_LIGHT_CARD to "Light Card"
                        )
                    ) { (key, label) ->
                        LumaFilterPill(
                            label = label,
                            selected = sgConfig.cardStyle == key,
                            onClick = { updateSg(sgConfig.copy(cardStyle = key)) }
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                Text("Tile Shape", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                LumaSegmentedControl(
                    items = listOf(
                        SubjectsGridWidgetConfig.SHAPE_SQUIRCLE,
                        SubjectsGridWidgetConfig.SHAPE_ROUNDED,
                        SubjectsGridWidgetConfig.SHAPE_CIRCLE,
                        SubjectsGridWidgetConfig.SHAPE_SHARP
                    ),
                    selected = sgConfig.tileShape,
                    labelFor = {
                        when (it) {
                            SubjectsGridWidgetConfig.SHAPE_ROUNDED -> "Rounded"
                            SubjectsGridWidgetConfig.SHAPE_CIRCLE -> "Circle"
                            SubjectsGridWidgetConfig.SHAPE_SHARP -> "Sharp"
                            else -> "Squircle"
                        }
                    },
                    onSelect = { updateSg(sgConfig.copy(tileShape = it)) }
                )

                Spacer(Modifier.height(10.dp))
                Text("Label Beneath Each Tile", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(
                        listOf(
                            SubjectsGridWidgetConfig.META_COUNTS to "Ch / Files",
                            SubjectsGridWidgetConfig.META_CODE to "Code",
                            SubjectsGridWidgetConfig.META_NAME to "Name",
                            SubjectsGridWidgetConfig.META_INITIALS to "Initials",
                            SubjectsGridWidgetConfig.META_NONE to "Icon Only"
                        )
                    ) { (key, label) ->
                        LumaFilterPill(
                            label = label,
                            selected = sgConfig.metaMode == key,
                            onClick = { updateSg(sgConfig.copy(metaMode = key, showMetaLabel = key != SubjectsGridWidgetConfig.META_NONE)) }
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                Text("Icon Size (${sgConfig.iconSizeDp}dp) & Tile Opacity (${sgConfig.tileOpacityPercent}%)", style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = sgConfig.iconSizeDp.toFloat(),
                    onValueChange = { updateSg(sgConfig.copy(iconSizeDp = it.toInt())) },
                    valueRange = 42f..68f,
                    steps = 25
                )
                Slider(
                    value = sgConfig.tileOpacityPercent.toFloat(),
                    onValueChange = { updateSg(sgConfig.copy(tileOpacityPercent = it.toInt())) },
                    valueRange = 50f..100f,
                    steps = 9
                )

                Text("Max Subjects Shown: ${sgConfig.maxSubjects}", style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = sgConfig.maxSubjects.toFloat(),
                    onValueChange = { updateSg(sgConfig.copy(maxSubjects = it.toInt())) },
                    valueRange = 1f..12f,
                    steps = 10
                )

                SettingsSwitchRow(
                    title = "Show Header Title",
                    subtitle = "Toggle eyebrow & semester/custom title at top of widget",
                    checked = sgConfig.showHeader,
                    onCheckedChange = { updateSg(sgConfig.copy(showHeader = it)) }
                )
                if (sgConfig.showHeader) {
                    var sgEyebrowDraft by remember(sgConfig.subtitleText) { mutableStateOf(sgConfig.subtitleText) }
                    OutlinedTextField(
                        value = sgEyebrowDraft,
                        onValueChange = {
                            sgEyebrowDraft = it.take(28)
                            updateSg(sgConfig.copy(subtitleText = sgEyebrowDraft))
                        },
                        label = { Text("Header Eyebrow Text") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    var sgTitleDraft by remember(sgConfig.customTitle) { mutableStateOf(sgConfig.customTitle) }
                    OutlinedTextField(
                        value = sgTitleDraft,
                        onValueChange = {
                            sgTitleDraft = it.take(28)
                            updateSg(sgConfig.copy(customTitle = sgTitleDraft))
                        },
                        label = { Text("Custom Title (blank = Active Semester)") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                SettingsSwitchRow(
                    title = "Show Initials Under Symbol",
                    subtitle = "Pair each vector icon with subject initials inside the tile",
                    checked = sgConfig.showInitialsUnderIcon,
                    onCheckedChange = { updateSg(sgConfig.copy(showInitialsUnderIcon = it)) }
                )
                SettingsSwitchRow(
                    title = "Subtle Tile Border",
                    subtitle = "Crisp hairline outline on every subject tile",
                    checked = sgConfig.showTileBorder,
                    onCheckedChange = { updateSg(sgConfig.copy(showTileBorder = it)) }
                )
                SettingsSwitchRow(
                    title = "Drop Shadow on Tiles",
                    subtitle = "Helps floating tiles pop over busy wallpapers",
                    checked = sgConfig.showShadow,
                    onCheckedChange = { updateSg(sgConfig.copy(showShadow = it)) }
                )

                Spacer(Modifier.height(8.dp))
                Text("Text / Label Color", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(
                        listOf(
                            "#FFFFFF" to "White",
                            "#0F172A" to "Ink",
                            "#FEF08A" to "Gold",
                            "#BAE6FD" to "Ice",
                            "#BBF7D0" to "Mint",
                            "#FBCFE8" to "Blush"
                        )
                    ) { (hex, label) ->
                        LumaFilterPill(
                            label = label,
                            selected = sgConfig.labelColorHex.equals(hex, ignoreCase = true),
                            onClick = { updateSg(sgConfig.copy(labelColorHex = hex)) }
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                LumaDivider()
                Spacer(Modifier.height(10.dp))

                Text("Customize Each Subject (Symbol, Color & Visibility)", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Tap any subject below to change its widget icon from all ${SubjectVisuals.iconOptions.size - 1}+ symbols, tile color, icon tint, or hide it from the widget.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))

                if (state.activeSubjects.isEmpty()) {
                    Text(
                        text = "No subjects in the active semester yet. Add subjects in College → Subjects.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.activeSubjects.take(12).forEach { subject ->
                            val bg = SubjectVisuals.parseColorOrDefault(subject.colorHex)
                            val fg = SubjectVisuals.resolveIconTint(subject.iconColorHex, bg)
                            val iconOpt = SubjectVisuals.optionForKey(subject.iconKey)
                            val initials = SubjectInitials.resolve(subject)
                            val isHidden = subject.id in sgConfig.hiddenSubjectIds
                            val isExpanded = expandedSubjectId == subject.id

                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = ext.cardSoftBg,
                                border = BorderStroke(
                                    if (isExpanded) 1.5.dp else 0.8.dp,
                                    if (isExpanded) MaterialTheme.colorScheme.primary else ext.cardBorder
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { expandedSubjectId = if (isExpanded) null else subject.id },
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(38.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(if (isHidden) bg.copy(alpha = 0.35f) else bg),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (iconOpt.icon != null) {
                                                Icon(
                                                    imageVector = iconOpt.icon,
                                                    contentDescription = null,
                                                    tint = fg,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            } else {
                                                Text(
                                                    text = initials.take(3),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    color = fg
                                                )
                                            }
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = subject.name,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1
                                            )
                                            Text(
                                                text = "${iconOpt.label} · ${if (isHidden) "Hidden on widget" else "Shown"}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                val nextHidden = if (isHidden) sgConfig.hiddenSubjectIds - subject.id else sgConfig.hiddenSubjectIds + subject.id
                                                updateSg(sgConfig.copy(hiddenSubjectIds = nextHidden))
                                            },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (isHidden) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                                contentDescription = "Toggle visibility",
                                                tint = if (isHidden) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }

                                    if (isExpanded) {
                                        Text("Symbol Category", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            items(SubjectVisuals.iconCategories) { cat ->
                                                LumaFilterPill(
                                                    label = cat,
                                                    selected = selectedIconCategory == cat,
                                                    onClick = { selectedIconCategory = cat }
                                                )
                                            }
                                        }
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            items(SubjectVisuals.optionsInCategory(selectedIconCategory), key = { it.key }) { opt ->
                                                val picked = subject.iconKey == opt.key
                                                Surface(
                                                    onClick = { onSaveSubject(subject.copy(iconKey = opt.key)) },
                                                    shape = RoundedCornerShape(10.dp),
                                                    color = if (picked) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                                    border = BorderStroke(
                                                        if (picked) 1.5.dp else 0.8.dp,
                                                        if (picked) MaterialTheme.colorScheme.primary else ext.cardBorder
                                                    )
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                                    ) {
                                                        if (opt.icon != null) {
                                                            Icon(opt.icon, contentDescription = null, modifier = Modifier.size(16.dp))
                                                        } else {
                                                            Text(initials.take(2), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                                        }
                                                        Text(opt.label, style = MaterialTheme.typography.labelSmall)
                                                    }
                                                }
                                            }
                                        }

                                        Text("Tile Background Color", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            items(SubjectVisuals.backgroundPaletteHex) { hex ->
                                                val swatch = SubjectVisuals.parseColorOrDefault(hex)
                                                val selected = subject.colorHex.equals(hex, ignoreCase = true)
                                                Box(
                                                    modifier = Modifier
                                                        .size(26.dp)
                                                        .clip(CircleShape)
                                                        .background(swatch)
                                                        .border(
                                                            width = if (selected) 2.5.dp else 1.dp,
                                                            color = if (selected) MaterialTheme.colorScheme.primary else ext.cardBorder,
                                                            shape = CircleShape
                                                        )
                                                        .clickable { onSaveSubject(subject.copy(colorHex = hex)) }
                                                )
                                            }
                                        }

                                        Text("Symbol / Text Color", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            items(SubjectVisuals.iconColorPaletteHex, key = { it.first }) { (hex, label) ->
                                                LumaFilterPill(
                                                    label = label,
                                                    selected = subject.iconColorHex.equals(hex, ignoreCase = true),
                                                    onClick = { onSaveSubject(subject.copy(iconColorHex = hex)) }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LumaSecondaryButton(
                        text = "Reset Style",
                        onClick = { updateSg(SubjectsGridWidgetConfig()) },
                        icon = Icons.Rounded.RestartAlt,
                        modifier = Modifier.weight(1f)
                    )
                    LumaTonalButton(
                        text = "Pin 4×4 Widget",
                        onClick = { pinWidget(SubjectsGridWidgetProvider::class.java, "Subjects Notes & Materials") },
                        icon = Icons.Rounded.AddToHomeScreen,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun WidgetCountTile(label: String, count: Int, modifier: Modifier = Modifier) {
    val ext = LocalLumaColors.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = ext.cardSoftBg,
        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.75f))
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.titleLarge.copy(fontFamily = MonoFontFamily),
                fontWeight = FontWeight.Bold,
                color = if (count > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

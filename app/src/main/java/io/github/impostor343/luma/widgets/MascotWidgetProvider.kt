package io.github.impostor343.luma.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.RemoteViews
import io.github.impostor343.luma.MainActivity
import io.github.impostor343.luma.R
import io.github.impostor343.luma.data.db.CalendarEventEntity
import io.github.impostor343.luma.data.db.LumaDatabase
import io.github.impostor343.luma.data.model.EventCategory
import io.github.impostor343.luma.data.model.MascotExpression
import io.github.impostor343.luma.data.prefs.LumaPreferences
import io.github.impostor343.luma.domain.LumaTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime

data class MascotTaskLabelConfig(
    val enabled: Boolean = true,
    val mode: String = "NAME", // NAME, CATEGORY, BOTH
    val position: String = "BOTTOM", // BOTTOM, TOP
    val align: String = "CENTER", // START, CENTER, END
    val textSp: Int = 11,
    val maxLines: Int = 2,
    val bold: Boolean = true,
    val bgEnabled: Boolean = true,
    val textColorHex: String = "",
    val gapDp: Int = 4,
    val hideIdle: Boolean = false,
    val idleText: String = "No active task",
    val showTime: Boolean = false
)

object MascotTaskLabelFormatter {
    fun isExcludedFromActiveTask(event: CalendarEventEntity): Boolean {
        if (io.github.impostor343.luma.domain.DayViewHelpers.isDiaryCalendarMarker(event)) return true
        val titleNorm = event.title.trim()
        if (titleNorm.equals("Diary entry", ignoreCase = true)) return true
        if (event.category.equals("REVIEW", ignoreCase = true)) return true
        if (event.customTag.trim().equals("REVIEW", ignoreCase = true)) return true
        if (event.id.startsWith("review_cal_", ignoreCase = true) ||
            event.id.startsWith("review_", ignoreCase = true)
        ) return true
        if (titleNorm.equals("Review entry", ignoreCase = true) ||
            titleNorm.equals("Review", ignoreCase = true)
        ) return true
        return false
    }

    fun findActiveEvent(
        events: List<CalendarEventEntity>,
        todayIso: String,
        nowMinute: Int
    ): CalendarEventEntity? {
        val todayOpen = events.filter {
            !it.isCompleted && it.dateIso == todayIso && !isExcludedFromActiveTask(it)
        }
        // 1. Prefer explicitly started tasks (actualStart set, actualEnd not set yet).
        val started = todayOpen.firstOrNull {
            it.actualStartTimeMinutes != null && it.actualEndTimeMinutes == null && it.actualStartTimeMinutes <= nowMinute
        }
        if (started != null) return started
        // 2. Otherwise pick the task currently inside its planned interval.
        return todayOpen
            .filter {
                val s = it.startTimeMinutes
                val e = it.endTimeMinutes ?: if (s != null) s + 60 else null
                s != null && e != null && nowMinute in s until e
            }
            .minByOrNull { it.startTimeMinutes ?: Int.MAX_VALUE }
    }

    fun formatLabel(
        activeEvent: CalendarEventEntity?,
        isFreestyleRunning: Boolean,
        config: MascotTaskLabelConfig,
        use24h: Boolean = false
    ): String? {
        if (!config.enabled) return null
        if (activeEvent != null) {
            val cat = EventCategory.fromNameOrDefault(activeEvent.category).label
            val base = when (config.mode.uppercase()) {
                "CATEGORY" -> cat
                "BOTH" -> "$cat · ${activeEvent.title.trim()}"
                else -> activeEvent.title.trim().ifBlank { cat }
            }
            if (!config.showTime) return base
            val startMin = activeEvent.actualStartTimeMinutes ?: activeEvent.startTimeMinutes
            val endMin = activeEvent.actualEndTimeMinutes ?: activeEvent.endTimeMinutes
            if (startMin == null) return base
            val timeRange = if (endMin != null && endMin > startMin) {
                "${io.github.impostor343.luma.domain.NextUpSelector.formatMinutes(startMin, use24h)}–${io.github.impostor343.luma.domain.NextUpSelector.formatMinutes(endMin, use24h)}"
            } else {
                io.github.impostor343.luma.domain.NextUpSelector.formatMinutes(startMin, use24h)
            }
            return "$base · $timeRange"
        }
        if (isFreestyleRunning) {
            return when (config.mode.uppercase()) {
                "CATEGORY" -> "Freestyle"
                "BOTH" -> "Freestyle · Active"
                else -> "Freestyle session"
            }
        }
        if (config.hideIdle) return null
        return config.idleText.trim().ifBlank { null }
    }
}

/**
 * Widget A: Transparent Face-Only Mascot Widget with optional customizable active-task label.
 * Uses the same scoring rules as the app (LumaScoring), so the widget and the app always agree.
 * If anything fails while reading data, it still draws the neutral mascot instead of
 * leaving the widget broken.
 */
class MascotWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        updateWidgets(context, appWidgetManager, appWidgetIds)
    }

    companion object {
        private const val TAG = "LumaMascotWidget"

        fun updateWidgets(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
            val appCtx = context.applicationContext
            CoroutineScope(Dispatchers.IO).launch {
                var expression = MascotExpression.NEUTRAL
                var badgeCount = 0
                var showBadge = false
                var taskLabel: String? = null
                var labelConfig = MascotTaskLabelConfig()
                var activeCategoryColorHex: String? = null
                try {
                    val db = LumaDatabase.getInstance(appCtx)
                    val prefs = LumaPreferences(appCtx)
                    val today = LocalDate.now(LumaTime.zone())
                    val todayIso = today.toString()
                    val nowMin = LocalTime.now(LumaTime.zone()).let { it.hour * 60 + it.minute }

                    val events = db.calendarEventDao().getAllSnapshot()
                    val isDeadline: (CalendarEventEntity) -> Boolean = {
                        it.isDeadline || it.category == EventCategory.DEADLINE.name ||
                            it.category == EventCategory.ASSIGNMENT.name || it.category == EventCategory.COLLEGE_EXAM.name
                    }

                    expression = MascotMoodResolver.resolveLiveExpression(appCtx)

                    showBadge = prefs.getWidgetPrefBoolean("mascot_show_deadline", true)
                    val deadlineDays = prefs.getWidgetPrefInt("mascot_deadline_days", 3).coerceIn(1, 30)
                    val includeExams = prefs.getWidgetPrefBoolean("mascot_include_exams", false)
                    val badgeHorizonIso = today.plusDays(deadlineDays.toLong()).toString()
                    badgeCount = events.count {
                        !it.isCompleted &&
                            (includeExams || it.category != EventCategory.COLLEGE_EXAM.name) &&
                            isDeadline(it) &&
                            it.dateIso in todayIso..badgeHorizonIso
                    }

                    labelConfig = MascotTaskLabelConfig(
                        enabled = prefs.getWidgetPrefBoolean("mascot_task_enabled", true),
                        mode = prefs.getWidgetPrefString("mascot_task_mode", "NAME"),
                        position = prefs.getWidgetPrefString("mascot_task_position", "BOTTOM"),
                        align = prefs.getWidgetPrefString("mascot_task_align", "CENTER"),
                        textSp = prefs.getWidgetPrefInt("mascot_task_text_sp", 11).coerceIn(9, 18),
                        maxLines = prefs.getWidgetPrefInt("mascot_task_max_lines", 2).coerceIn(1, 3),
                        bold = prefs.getWidgetPrefBoolean("mascot_task_bold", true),
                        bgEnabled = prefs.getWidgetPrefBoolean("mascot_task_bg_enabled", true),
                        textColorHex = prefs.getWidgetPrefString("mascot_task_color_hex", ""),
                        gapDp = prefs.getWidgetPrefInt("mascot_task_gap_dp", 4).coerceIn(0, 14),
                        hideIdle = prefs.getWidgetPrefBoolean("mascot_task_hide_idle", false),
                        idleText = prefs.getWidgetPrefString("mascot_task_idle_text", "No active task"),
                        showTime = prefs.getWidgetPrefBoolean("mascot_task_show_time", false)
                    )
                    val use24h = prefs.getWidgetPrefBoolean("use_24h_time", false)
                    val freestyleRunning = prefs.getWidgetPrefString("freestyle_state", "OFF") == "ON"
                    val activeEvent = MascotTaskLabelFormatter.findActiveEvent(events, todayIso, nowMin)
                    activeCategoryColorHex = activeEvent?.let { evt ->
                        val customMap = prefs.getCustomCategoryColorsSync()
                        evt.colorHexOverride ?: customMap[evt.category]
                    }
                    taskLabel = MascotTaskLabelFormatter.formatLabel(
                        activeEvent = activeEvent,
                        isFreestyleRunning = freestyleRunning,
                        config = labelConfig,
                        use24h = use24h
                    )
                } catch (e: Exception) {
                    Log.e(TAG, "Mascot widget data failed, showing neutral mascot", e)
                }

                val tapAction = runCatching {
                    LumaPreferences(appCtx).getWidgetPrefString("mascot_tap_action", "home")
                }.getOrDefault("home")
                val launchIntent = Intent(appCtx, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    when (tapAction) {
                        "calendar" -> putExtra(MainActivity.EXTRA_OPEN_TAB, "calendar")
                        "add_event" -> {
                            putExtra(MainActivity.EXTRA_OPEN_TAB, "calendar")
                            putExtra(MainActivity.EXTRA_OPEN_ADD_EVENT, true)
                        }
                        "freestyle" -> putExtra(MainActivity.EXTRA_FREESTYLE_CHECKIN, true)
                        else -> putExtra(MainActivity.EXTRA_OPEN_TAB, "home")
                    }
                }
                val launchPi = PendingIntent.getActivity(
                    appCtx,
                    2001,
                    launchIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )

                val density = appCtx.resources.displayMetrics.density
                val gapPx = (labelConfig.gapDp * density).toInt()
                val textColor = parseSafeColor(
                    raw = labelConfig.textColorHex.ifBlank { activeCategoryColorHex.orEmpty() },
                    fallback = if (labelConfig.bgEnabled) Color.parseColor("#172026") else Color.parseColor("#FFFFFF")
                )
                val gravity = when (labelConfig.align.uppercase()) {
                    "START", "LEFT" -> Gravity.START or Gravity.CENTER_VERTICAL
                    "END", "RIGHT" -> Gravity.END or Gravity.CENTER_VERTICAL
                    else -> Gravity.CENTER
                }

                for (widgetId in appWidgetIds) {
                    try {
                        val rv = RemoteViews(appCtx.packageName, R.layout.widget_mascot)
                        rv.setImageViewResource(R.id.mascot_image, expression.drawableRes)
                        if (showBadge && badgeCount > 0) {
                            rv.setViewVisibility(R.id.mascot_deadline_badge, View.VISIBLE)
                            rv.setTextViewText(R.id.mascot_deadline_badge, if (badgeCount > 99) "99" else badgeCount.toString())
                        } else {
                            rv.setViewVisibility(R.id.mascot_deadline_badge, View.GONE)
                        }

                        val showTop = !taskLabel.isNullOrBlank() && labelConfig.position.equals("TOP", ignoreCase = true)
                        val showBottom = !taskLabel.isNullOrBlank() && !labelConfig.position.equals("TOP", ignoreCase = true)
                        applyTaskLabelView(rv, R.id.mascot_task_top, if (showTop) taskLabel else null, labelConfig, textColor, gravity, isTop = true, gapPx = gapPx)
                        applyTaskLabelView(rv, R.id.mascot_task_bottom, if (showBottom) taskLabel else null, labelConfig, textColor, gravity, isTop = false, gapPx = gapPx)

                        rv.setOnClickPendingIntent(R.id.mascot_widget_root, launchPi)
                        appWidgetManager.updateAppWidget(widgetId, rv)
                    } catch (e: Exception) {
                        Log.e(TAG, "Mascot widget $widgetId could not be drawn", e)
                    }
                }
            }
        }

        private fun applyTaskLabelView(
            rv: RemoteViews,
            viewId: Int,
            text: String?,
            config: MascotTaskLabelConfig,
            textColor: Int,
            gravity: Int,
            isTop: Boolean,
            gapPx: Int
        ) {
            if (text.isNullOrBlank()) {
                rv.setViewVisibility(viewId, View.GONE)
                return
            }
            rv.setViewVisibility(viewId, View.VISIBLE)
            val styledText: CharSequence = if (config.bold) {
                SpannableString(text).apply {
                    setSpan(StyleSpan(Typeface.BOLD), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            } else {
                text
            }
            rv.setTextViewText(viewId, styledText)
            rv.setTextViewTextSize(viewId, TypedValue.COMPLEX_UNIT_SP, config.textSp.toFloat())
            rv.setTextColor(viewId, textColor)
            rv.setInt(viewId, "setMaxLines", config.maxLines)
            rv.setInt(viewId, "setGravity", gravity)
            rv.setInt(
                viewId,
                "setBackgroundResource",
                if (config.bgEnabled) R.drawable.widget_chip_bg else android.R.color.transparent
            )
            if (isTop) {
                rv.setViewPadding(viewId, 16, 6, 16, 6 + gapPx)
            } else {
                rv.setViewPadding(viewId, 16, 6 + gapPx, 16, 6)
            }
        }

        private fun parseSafeColor(raw: String, fallback: Int): Int {
            if (raw.isBlank()) return fallback
            return runCatching { Color.parseColor(if (raw.startsWith("#")) raw else "#$raw") }
                .getOrDefault(fallback)
        }
    }
}

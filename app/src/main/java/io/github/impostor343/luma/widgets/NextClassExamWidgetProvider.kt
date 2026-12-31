package io.github.impostor343.luma.widgets

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.os.SystemClock
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import io.github.impostor343.luma.LumaApplication
import io.github.impostor343.luma.MainActivity
import io.github.impostor343.luma.R
import io.github.impostor343.luma.data.db.LumaDatabase
import io.github.impostor343.luma.data.model.AttendanceStatus
import io.github.impostor343.luma.data.prefs.LumaPreferences
import io.github.impostor343.luma.domain.AttendanceCalculator
import io.github.impostor343.luma.domain.LumaTime
import io.github.impostor343.luma.domain.NextUpItem
import io.github.impostor343.luma.domain.NextUpSelector
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Editable visual & content configuration for the Next Up (4×4) home-screen widget.
 * Note: attendance badges are strictly restricted to LECTURES only (never exams or submissions).
 */
data class NextUpWidgetConfig(
    val showAttendanceOnLectures: Boolean = true,
    val showSubtitle: Boolean = true,
    val showCountdown: Boolean = true,
    val showLocation: Boolean = true,
    val showTimeSlot: Boolean = true,
    val showActionButtons: Boolean = true,
    val includeLectures: Boolean = true,
    val includeExams: Boolean = true,
    val includeSubmissions: Boolean = true,
    val includeOtherCollege: Boolean = true,
    val customHeaderLabel: String = "",
    val emptyMessage: String = "Nothing queued next",
    val titleSizeMode: String = SIZE_LARGE, // COMPACT, MEDIUM, LARGE
    val themeMode: String = THEME_LIGHT, // LIGHT, DARK, GLASS, TRANSPARENT
    val accentOverrideHex: String = "", // "" = Auto from subject/event color
    val cornerRadiusDp: Int = 22
) {
    val heroTextSizeSp: Float
        get() = when (titleSizeMode) {
            SIZE_COMPACT -> 38f
            SIZE_MEDIUM -> 46f
            else -> 52f
        }

    companion object {
        const val SIZE_COMPACT = "COMPACT"
        const val SIZE_MEDIUM = "MEDIUM"
        const val SIZE_LARGE = "LARGE"

        const val THEME_LIGHT = "LIGHT"
        const val THEME_DARK = "DARK"
        const val THEME_GLASS = "GLASS"
        const val THEME_TRANSPARENT = "TRANSPARENT"

        private const val K_SHOW_ATT = "nu_show_attendance_lectures"
        private const val K_SHOW_SUB = "nu_show_subtitle"
        private const val K_SHOW_COUNT = "nu_show_countdown"
        private const val K_SHOW_LOC = "nu_show_location"
        private const val K_SHOW_TIME = "nu_show_time_slot"
        private const val K_SHOW_ACTIONS = "nu_show_actions"
        private const val K_INC_LEC = "nu_include_lectures"
        private const val K_INC_EXAM = "nu_include_exams"
        private const val K_INC_SUB = "nu_include_submissions"
        private const val K_INC_OTHER = "nu_include_other"
        private const val K_HEADER = "nu_custom_header"
        private const val K_EMPTY = "nu_empty_message"
        private const val K_SIZE = "nu_title_size"
        private const val K_THEME = "nu_theme_mode"
        private const val K_ACCENT = "nu_accent_override"
        private const val K_RADIUS = "nu_corner_radius"

        fun load(context: Context): NextUpWidgetConfig {
            val prefs = LumaPreferences(context)
            return NextUpWidgetConfig(
                showAttendanceOnLectures = prefs.getWidgetPrefBoolean(K_SHOW_ATT, true),
                showSubtitle = prefs.getWidgetPrefBoolean(K_SHOW_SUB, true),
                showCountdown = prefs.getWidgetPrefBoolean(K_SHOW_COUNT, true),
                showLocation = prefs.getWidgetPrefBoolean(K_SHOW_LOC, true),
                showTimeSlot = prefs.getWidgetPrefBoolean(K_SHOW_TIME, true),
                showActionButtons = prefs.getWidgetPrefBoolean(K_SHOW_ACTIONS, true),
                includeLectures = prefs.getWidgetPrefBoolean(K_INC_LEC, true),
                includeExams = prefs.getWidgetPrefBoolean(K_INC_EXAM, true),
                includeSubmissions = prefs.getWidgetPrefBoolean(K_INC_SUB, true),
                includeOtherCollege = prefs.getWidgetPrefBoolean(K_INC_OTHER, true),
                customHeaderLabel = prefs.getWidgetPrefString(K_HEADER, ""),
                emptyMessage = prefs.getWidgetPrefString(K_EMPTY, "Nothing queued next"),
                titleSizeMode = prefs.getWidgetPrefString(K_SIZE, SIZE_LARGE),
                themeMode = prefs.getWidgetPrefString(K_THEME, THEME_LIGHT),
                accentOverrideHex = prefs.getWidgetPrefString(K_ACCENT, ""),
                cornerRadiusDp = prefs.getWidgetPrefInt(K_RADIUS, 22).coerceIn(8, 32)
            )
        }

        fun save(context: Context, config: NextUpWidgetConfig) {
            val prefs = LumaPreferences(context)
            prefs.setWidgetPrefBoolean(K_SHOW_ATT, config.showAttendanceOnLectures)
            prefs.setWidgetPrefBoolean(K_SHOW_SUB, config.showSubtitle)
            prefs.setWidgetPrefBoolean(K_SHOW_COUNT, config.showCountdown)
            prefs.setWidgetPrefBoolean(K_SHOW_LOC, config.showLocation)
            prefs.setWidgetPrefBoolean(K_SHOW_TIME, config.showTimeSlot)
            prefs.setWidgetPrefBoolean(K_SHOW_ACTIONS, config.showActionButtons)
            prefs.setWidgetPrefBoolean(K_INC_LEC, config.includeLectures)
            prefs.setWidgetPrefBoolean(K_INC_EXAM, config.includeExams)
            prefs.setWidgetPrefBoolean(K_INC_SUB, config.includeSubmissions)
            prefs.setWidgetPrefBoolean(K_INC_OTHER, config.includeOtherCollege)
            prefs.setWidgetPrefString(K_HEADER, config.customHeaderLabel.trim().take(24))
            prefs.setWidgetPrefString(K_EMPTY, config.emptyMessage.trim().ifBlank { "Nothing queued next" }.take(40))
            prefs.setWidgetPrefString(K_SIZE, config.titleSizeMode)
            prefs.setWidgetPrefString(K_THEME, config.themeMode)
            prefs.setWidgetPrefString(K_ACCENT, config.accentOverrideHex.trim())
            prefs.setWidgetPrefInt(K_RADIUS, config.cornerRadiusDp.coerceIn(8, 32))
        }
    }
}

/**
 * Widget E (4×4): Focused & Customisable Single-Item Next Lecture / Exam / Submission Widget.
 * - Attendance badge is strictly shown for LECTURES ONLY (never for exams, submissions, or other events).
 * - Fully configurable from Settings → Widgets (theme, filters, header label, hero size, visibility, accent color).
 * - Direct 1-tap Skipped & Attended buttons for lectures, and Open / Mark Done for exams & tasks.
 */
class NextClassExamWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pendingResult = goAsync()
        updateWidgets(context, appWidgetManager, appWidgetIds) {
            pendingResult.finish()
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: android.os.Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        val pendingResult = goAsync()
        updateWidgets(context, appWidgetManager, intArrayOf(appWidgetId)) {
            pendingResult.finish()
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_MARK_ATTENDED, ACTION_MARK_SKIPPED -> {
                val semesterId = intent.getStringExtra(EXTRA_SEMESTER_ID).orEmpty()
                val subjectId = intent.getStringExtra(EXTRA_SUBJECT_ID).orEmpty()
                val lectureId = intent.getStringExtra(EXTRA_LECTURE_ID).orEmpty()
                val dateIso = intent.getStringExtra(EXTRA_DATE_ISO).orEmpty()
                if (semesterId.isBlank() || subjectId.isBlank() || lectureId.isBlank() || dateIso.isBlank()) return

                val status = if (intent.action == ACTION_MARK_ATTENDED) {
                    AttendanceStatus.ATTENDED
                } else {
                    AttendanceStatus.ABSENT
                }
                val reason = if (status == AttendanceStatus.ATTENDED) {
                    "Marked Attended from Next Up widget"
                } else {
                    "Marked Skipped from Next Up widget"
                }
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val repo = (context.applicationContext as LumaApplication).repository
                        repo.markAttendance(
                            semesterId = semesterId,
                            subjectId = subjectId,
                            lectureId = lectureId,
                            dateIso = dateIso,
                            status = status,
                            reason = reason
                        )
                    } finally {
                        pendingResult.finish()
                    }
                }
            }

            ACTION_MARK_EVENT_DONE -> {
                val eventId = intent.getStringExtra(EXTRA_EVENT_ID).orEmpty()
                if (eventId.isBlank()) return
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val appCtx = context.applicationContext
                        val db = LumaDatabase.getInstance(appCtx)
                        val evt = db.calendarEventDao().getById(eventId)
                        if (evt != null && !evt.isCompleted) {
                            val repo = (appCtx as LumaApplication).repository
                            repo.toggleEventCompleted(evt, true)
                        } else {
                            LumaWidgetUpdater.refreshAll(appCtx)
                        }
                    } finally {
                        pendingResult.finish()
                    }
                }
            }

            ACTION_AUTO_ADVANCE -> {
                val pendingResult = goAsync()
                val mgr = AppWidgetManager.getInstance(context)
                val ids = mgr.getAppWidgetIds(ComponentName(context, NextClassExamWidgetProvider::class.java))
                if (ids.isNotEmpty()) {
                    updateWidgets(context, mgr, ids) { pendingResult.finish() }
                } else {
                    pendingResult.finish()
                }
            }
        }
    }

    companion object {
        const val ACTION_MARK_ATTENDED = "io.github.impostor343.luma.WIDGET_NEXTUP_MARK_ATTENDED"
        const val ACTION_MARK_SKIPPED = "io.github.impostor343.luma.WIDGET_NEXTUP_MARK_SKIPPED"
        const val ACTION_MARK_EVENT_DONE = "io.github.impostor343.luma.WIDGET_NEXTUP_MARK_EVENT_DONE"
        const val ACTION_AUTO_ADVANCE = "io.github.impostor343.luma.WIDGET_NEXTUP_AUTO_ADVANCE"

        private const val EXTRA_SEMESTER_ID = "extra_nu_sem_id"
        private const val EXTRA_SUBJECT_ID = "extra_nu_sub_id"
        private const val EXTRA_LECTURE_ID = "extra_nu_lec_id"
        private const val EXTRA_DATE_ISO = "extra_nu_date_iso"
        private const val EXTRA_EVENT_ID = "extra_nu_evt_id"

        private const val AUTO_ADVANCE_REQ_CODE = 4590

        fun refreshNow(context: Context) {
            val appCtx = context.applicationContext
            val mgr = AppWidgetManager.getInstance(appCtx)
            val ids = mgr.getAppWidgetIds(ComponentName(appCtx, NextClassExamWidgetProvider::class.java))
            if (ids.isNotEmpty()) {
                updateWidgets(appCtx, mgr, ids)
            }
        }

        fun updateWidgets(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetIds: IntArray,
            onComplete: () -> Unit = {}
        ) {
            val appCtx = context.applicationContext
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val db = LumaDatabase.getInstance(appCtx)
                    val prefs = LumaPreferences(appCtx)
                    val use24h = prefs.getWidgetPrefBoolean("use_24h_time", false)
                    val config = NextUpWidgetConfig.load(appCtx)

                    val zone = LumaTime.zone()
                    val now = ZonedDateTime.now(zone)
                    val nowMillis = now.toInstant().toEpochMilli()
                    val today = now.toLocalDate()
                    val todayIso = today.toString()

                    val activeSem = db.collegeDao().getActiveSemester()
                    val subjects = if (activeSem != null) db.collegeDao().getSubjectsForSemester(activeSem.id) else emptyList()
                    val lectures = if (activeSem != null) db.collegeDao().getLecturesForSemester(activeSem.id) else emptyList()
                    val attendance = if (activeSem != null) db.collegeDao().getAttendanceForSemester(activeSem.id) else emptyList()
                    val threshold = activeSem?.attendanceThresholdPercent ?: 70
                    val events = db.calendarEventDao().getAllSnapshot()

                    val nextItem = NextUpSelector.findNextSingleItem(
                        lectures = lectures,
                        subjects = subjects,
                        attendanceRecords = attendance,
                        events = events,
                        now = now,
                        use24h = use24h,
                        includeLectures = config.includeLectures,
                        includeExams = config.includeExams,
                        includeSubmissions = config.includeSubmissions,
                        includeOtherCollege = config.includeOtherCollege
                    )

                    val attendanceBySubject = attendance.groupBy { it.subjectId }

                    if (nextItem != null) {
                        val boundaryMs = if (nextItem.isOngoing) nextItem.endEpochMillis else nextItem.startEpochMillis
                        scheduleAutoAdvance(appCtx, boundaryMs + 2_000L)
                    } else {
                        cancelAutoAdvance(appCtx)
                    }

                    val openCollegePi = PendingIntent.getActivity(
                        appCtx, 4501,
                        Intent(appCtx, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                            putExtra(MainActivity.EXTRA_OPEN_TAB, "college")
                        },
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )

                    val isDarkSurface = config.themeMode == NextUpWidgetConfig.THEME_DARK ||
                        config.themeMode == NextUpWidgetConfig.THEME_TRANSPARENT
                    val surfaceBitmap = renderThemeBackgroundBitmap(appCtx, config)

                    val primaryTextColor = if (isDarkSurface) Color.parseColor("#F8FAFC") else Color.parseColor("#0F172A")
                    val secondaryTextColor = if (isDarkSurface) Color.parseColor("#CBD5E1") else Color.parseColor("#475569")
                    val mutedTextColor = if (isDarkSurface) Color.parseColor("#94A3B8") else Color.parseColor("#64748B")

                    for (widgetId in appWidgetIds) {
                        val rv = RemoteViews(appCtx.packageName, R.layout.widget_next_class_exam)
                        rv.setOnClickPendingIntent(R.id.nce_widget_root, openCollegePi)

                        if (surfaceBitmap != null) {
                            rv.setImageViewBitmap(R.id.nce_bg_image, surfaceBitmap)
                            rv.setViewVisibility(R.id.nce_bg_image, View.VISIBLE)
                            rv.setInt(R.id.nce_widget_root, "setBackgroundColor", Color.TRANSPARENT)
                        } else {
                            rv.setViewVisibility(R.id.nce_bg_image, View.GONE)
                            rv.setInt(R.id.nce_widget_root, "setBackgroundColor", Color.TRANSPARENT)
                        }

                        rv.setTextViewTextSize(R.id.nce_big_initials, TypedValue.COMPLEX_UNIT_SP, config.heroTextSizeSp)

                        if (nextItem == null) {
                            val clearTag = config.customHeaderLabel.ifBlank { "ALL CLEAR" }
                            rv.setTextViewText(R.id.nce_tag_badge, clearTag.uppercase(Locale.US))
                            rv.setTextColor(R.id.nce_tag_badge, if (isDarkSurface) Color.parseColor("#6EE7B7") else Color.parseColor("#1A7F55"))
                            // Never show attendance badge on empty state either
                            rv.setViewVisibility(R.id.nce_sync_bunk_badge, View.GONE)

                            rv.setTextViewText(R.id.nce_big_initials, "FREE")
                            rv.setTextColor(R.id.nce_big_initials, primaryTextColor)
                            rv.setViewVisibility(R.id.nce_subject_subtitle, if (config.showSubtitle) View.VISIBLE else View.GONE)
                            rv.setTextViewText(R.id.nce_subject_subtitle, activeSem?.name ?: "No upcoming items")
                            rv.setTextColor(R.id.nce_subject_subtitle, secondaryTextColor)

                            rv.setViewVisibility(R.id.nce_timer_pill, if (config.showCountdown) View.VISIBLE else View.GONE)
                            rv.setTextViewText(R.id.nce_timer_prefix, "")
                            rv.setViewVisibility(R.id.nce_timer_chronometer, View.GONE)
                            rv.setViewVisibility(R.id.nce_timer_fallback, View.VISIBLE)
                            rv.setTextViewText(R.id.nce_timer_fallback, config.emptyMessage)
                            rv.setTextColor(R.id.nce_timer_fallback, primaryTextColor)

                            rv.setViewVisibility(R.id.nce_class_floor_text, if (config.showLocation) View.VISIBLE else View.GONE)
                            rv.setTextViewText(R.id.nce_class_floor_text, "Tap to open College timetable")
                            rv.setTextColor(R.id.nce_class_floor_text, secondaryTextColor)

                            rv.setViewVisibility(R.id.nce_time_slot_text, if (config.showTimeSlot) View.VISIBLE else View.GONE)
                            rv.setTextViewText(R.id.nce_time_slot_text, "Customize in Settings → Widgets")
                            rv.setTextColor(R.id.nce_time_slot_text, mutedTextColor)

                            rv.setViewVisibility(R.id.nce_actions_row, View.GONE)
                            rv.setOnClickPendingIntent(R.id.nce_hero_container, openCollegePi)
                        } else {
                            // Tag pill (optional custom header override)
                            val tagText = config.customHeaderLabel.ifBlank { nextItem.tagLabel }.uppercase(Locale.US)
                            rv.setTextViewText(R.id.nce_tag_badge, tagText)
                            rv.setTextColor(R.id.nce_tag_badge, tagTextColor(nextItem.tagLabel, isDarkSurface))

                            // STRICT RULE: Show attendance / Smart Bunk badge ONLY for lectures — NEVER for exams or other events!
                            if (nextItem is NextUpItem.LectureItem && config.showAttendanceOnLectures && nextItem.subject != null) {
                                val subjectSummary = AttendanceCalculator.calculateForSubject(
                                    subject = nextItem.subject,
                                    subjectRecords = attendanceBySubject[nextItem.subject.id].orEmpty(),
                                    thresholdPercent = threshold,
                                    todayIso = todayIso
                                )
                                rv.setViewVisibility(R.id.nce_sync_bunk_badge, View.VISIBLE)
                                rv.setTextViewText(R.id.nce_sync_bunk_badge, AttendanceCalculator.smartBunkBadge(subjectSummary))
                                rv.setTextColor(
                                    R.id.nce_sync_bunk_badge,
                                    when {
                                        subjectSummary.totalConducted == 0 -> mutedTextColor
                                        subjectSummary.isBelowThreshold -> if (isDarkSurface) Color.parseColor("#FCA5A5") else Color.parseColor("#C6383F")
                                        subjectSummary.isNearThreshold -> if (isDarkSurface) Color.parseColor("#FCD34D") else Color.parseColor("#B86B11")
                                        else -> if (isDarkSurface) Color.parseColor("#6EE7B7") else Color.parseColor("#1A7F55")
                                    }
                                )
                            } else {
                                rv.setViewVisibility(R.id.nce_sync_bunk_badge, View.GONE)
                                rv.setTextViewText(R.id.nce_sync_bunk_badge, "")
                            }

                            // Hero Subject Initials + Subtitle
                            val effectiveAccentHex = config.accentOverrideHex.ifBlank { nextItem.accentHex }
                            rv.setTextViewText(R.id.nce_big_initials, nextItem.initials)
                            rv.setTextColor(R.id.nce_big_initials, parseColorSafe(effectiveAccentHex, isDarkSurface))

                            rv.setViewVisibility(R.id.nce_subject_subtitle, if (config.showSubtitle) View.VISIBLE else View.GONE)
                            rv.setTextViewText(R.id.nce_subject_subtitle, nextItem.fullTitle)
                            rv.setTextColor(R.id.nce_subject_subtitle, secondaryTextColor)

                            // Live Countdown Timer
                            if (config.showCountdown) {
                                rv.setViewVisibility(R.id.nce_timer_pill, View.VISIBLE)
                                val targetMs = if (nextItem.isOngoing) nextItem.endEpochMillis else nextItem.startEpochMillis
                                val deltaMs = (targetMs - nowMillis).coerceAtLeast(0L)
                                val twentyFourHoursMs = 24L * 60L * 60L * 1000L

                                if (deltaMs in 1L..twentyFourHoursMs) {
                                    rv.setTextViewText(
                                        R.id.nce_timer_prefix,
                                        if (nextItem.isOngoing) "LIVE · ENDS IN  " else "STARTS IN  "
                                    )
                                    rv.setTextColor(
                                        R.id.nce_timer_prefix,
                                        if (nextItem.isOngoing) Color.parseColor("#DC2626") else Color.parseColor("#0B57D0")
                                    )
                                    rv.setViewVisibility(R.id.nce_timer_chronometer, View.VISIBLE)
                                    rv.setViewVisibility(R.id.nce_timer_fallback, View.GONE)
                                    val baseElapsed = SystemClock.elapsedRealtime() + deltaMs
                                    rv.setChronometer(R.id.nce_timer_chronometer, baseElapsed, null, true)
                                    rv.setChronometerCountDown(R.id.nce_timer_chronometer, true)
                                } else {
                                    rv.setViewVisibility(R.id.nce_timer_chronometer, View.GONE)
                                    rv.setViewVisibility(R.id.nce_timer_fallback, View.VISIBLE)
                                    val itemDate = runCatching { LocalDate.parse(nextItem.dateIso) }.getOrNull()
                                    val daysAway = if (itemDate != null) ChronoUnit.DAYS.between(today, itemDate).toInt() else 0
                                    val hoursRem = ((deltaMs / (60L * 60L * 1000L)) % 24L).toInt()
                                    val fallbackText = when {
                                        daysAway <= 0 -> "TODAY"
                                        daysAway == 1 -> "TOMORROW"
                                        else -> "IN ${daysAway}D ${hoursRem}H"
                                    }
                                    rv.setTextViewText(R.id.nce_timer_prefix, "")
                                    rv.setTextViewText(R.id.nce_timer_fallback, fallbackText)
                                    rv.setTextColor(
                                        R.id.nce_timer_fallback,
                                        if (daysAway <= 1) Color.parseColor("#B86B11") else Color.parseColor("#0F3566")
                                    )
                                }
                            } else {
                                rv.setViewVisibility(R.id.nce_timer_pill, View.GONE)
                            }

                            // Location + Time Slot
                            rv.setViewVisibility(R.id.nce_class_floor_text, if (config.showLocation) View.VISIBLE else View.GONE)
                            rv.setTextViewText(R.id.nce_class_floor_text, nextItem.locationLine.ifBlank { "Location not set" })
                            rv.setTextColor(R.id.nce_class_floor_text, primaryTextColor)

                            rv.setViewVisibility(R.id.nce_time_slot_text, if (config.showTimeSlot) View.VISIBLE else View.GONE)
                            val itemDate = runCatching { LocalDate.parse(nextItem.dateIso) }.getOrNull()
                            val dayPrefix = when {
                                itemDate == null || itemDate == today -> "Today"
                                itemDate == today.plusDays(1) -> "Tomorrow"
                                else -> itemDate.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()) +
                                    " ${itemDate.dayOfMonth} " +
                                    itemDate.month.getDisplayName(TextStyle.SHORT, Locale.getDefault())
                            }
                            rv.setTextViewText(R.id.nce_time_slot_text, "$dayPrefix • ${nextItem.timeRangeText}")
                            rv.setTextColor(R.id.nce_time_slot_text, mutedTextColor)

                            val heroPi = when (nextItem) {
                                is NextUpItem.LectureItem -> PendingIntent.getActivity(
                                    appCtx, 4502,
                                    Intent(appCtx, MainActivity::class.java).apply {
                                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                                        putExtra(MainActivity.EXTRA_OPEN_LECTURE_ID, nextItem.lecture.id)
                                        putExtra(MainActivity.EXTRA_OPEN_LECTURE_DATE, nextItem.dateIso)
                                    },
                                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                                )
                                is NextUpItem.EventItem -> PendingIntent.getActivity(
                                    appCtx, 4503,
                                    Intent(appCtx, MainActivity::class.java).apply {
                                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                                        putExtra(MainActivity.EXTRA_OPEN_EVENT_ID, nextItem.event.id)
                                    },
                                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                                )
                            }
                            rv.setOnClickPendingIntent(R.id.nce_hero_container, heroPi)

                            // Bottom 1-Tap Action Buttons
                            if (config.showActionButtons) {
                                rv.setViewVisibility(R.id.nce_actions_row, View.VISIBLE)
                                when (nextItem) {
                                    is NextUpItem.LectureItem -> {
                                        rv.setTextViewText(R.id.nce_btn_skipped, "Skipped")
                                        rv.setTextViewText(R.id.nce_btn_attended, "Attended")

                                        val skipIntent = Intent(appCtx, NextClassExamWidgetProvider::class.java).apply {
                                            action = ACTION_MARK_SKIPPED
                                            putExtra(EXTRA_SEMESTER_ID, nextItem.lecture.semesterId)
                                            putExtra(EXTRA_SUBJECT_ID, nextItem.lecture.subjectId)
                                            putExtra(EXTRA_LECTURE_ID, nextItem.lecture.id)
                                            putExtra(EXTRA_DATE_ISO, nextItem.dateIso)
                                        }
                                        val skipPi = PendingIntent.getBroadcast(
                                            appCtx, 4510, skipIntent,
                                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                                        )
                                        val attIntent = Intent(appCtx, NextClassExamWidgetProvider::class.java).apply {
                                            action = ACTION_MARK_ATTENDED
                                            putExtra(EXTRA_SEMESTER_ID, nextItem.lecture.semesterId)
                                            putExtra(EXTRA_SUBJECT_ID, nextItem.lecture.subjectId)
                                            putExtra(EXTRA_LECTURE_ID, nextItem.lecture.id)
                                            putExtra(EXTRA_DATE_ISO, nextItem.dateIso)
                                        }
                                        val attPi = PendingIntent.getBroadcast(
                                            appCtx, 4511, attIntent,
                                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                                        )
                                        rv.setOnClickPendingIntent(R.id.nce_btn_skipped, skipPi)
                                        rv.setOnClickPendingIntent(R.id.nce_btn_attended, attPi)
                                    }

                                    is NextUpItem.EventItem -> {
                                        rv.setTextViewText(R.id.nce_btn_skipped, "Open")
                                        rv.setTextViewText(R.id.nce_btn_attended, "Mark Done")

                                        val openTargetPi = if (nextItem.subject != null) {
                                            PendingIntent.getActivity(
                                                appCtx, 4512,
                                                Intent(appCtx, MainActivity::class.java).apply {
                                                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                                                    putExtra(MainActivity.EXTRA_OPEN_SUBJECT_ID, nextItem.subject.id)
                                                },
                                                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                                            )
                                        } else heroPi

                                        val doneIntent = Intent(appCtx, NextClassExamWidgetProvider::class.java).apply {
                                            action = ACTION_MARK_EVENT_DONE
                                            putExtra(EXTRA_EVENT_ID, nextItem.event.id)
                                        }
                                        val donePi = PendingIntent.getBroadcast(
                                            appCtx, 4513, doneIntent,
                                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                                        )
                                        rv.setOnClickPendingIntent(R.id.nce_btn_skipped, openTargetPi)
                                        rv.setOnClickPendingIntent(R.id.nce_btn_attended, donePi)
                                    }
                                }
                            } else {
                                rv.setViewVisibility(R.id.nce_actions_row, View.GONE)
                            }
                        }

                        appWidgetManager.updateAppWidget(widgetId, rv)
                    }
                } finally {
                    onComplete()
                }
            }
        }

        private fun renderThemeBackgroundBitmap(context: Context, config: NextUpWidgetConfig): Bitmap? {
            if (config.themeMode == NextUpWidgetConfig.THEME_TRANSPARENT) return null
            val density = context.resources.displayMetrics.density
            val w = 360
            val h = 360
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val radius = (config.cornerRadiusDp * density).coerceIn(10f, 64f)
            val rect = RectF(2f, 2f, w - 2f, h - 2f)

            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = when (config.themeMode) {
                    NextUpWidgetConfig.THEME_DARK -> Color.parseColor("#F0121826")
                    NextUpWidgetConfig.THEME_GLASS -> Color.parseColor("#CCF8FAFC")
                    else -> Color.parseColor("#F7FFFFFF")
                }
            }
            val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2.5f
                color = when (config.themeMode) {
                    NextUpWidgetConfig.THEME_DARK -> Color.parseColor("#47FFFFFF")
                    NextUpWidgetConfig.THEME_GLASS -> Color.parseColor("#88FFFFFF")
                    else -> Color.parseColor("#240F172A")
                }
            }
            canvas.drawRoundRect(rect, radius, radius, fillPaint)
            canvas.drawRoundRect(rect, radius, radius, strokePaint)
            return bmp
        }

        private fun scheduleAutoAdvance(context: Context, triggerAtMillis: Long) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val safeTrigger = triggerAtMillis.coerceAtLeast(System.currentTimeMillis() + 15_000L)
            val pi = PendingIntent.getBroadcast(
                context,
                AUTO_ADVANCE_REQ_CODE,
                Intent(context, NextClassExamWidgetProvider::class.java).setAction(ACTION_AUTO_ADVANCE),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) am.canScheduleExactAlarms() else true
            runCatching {
                if (canExact) am.setExactAndAllowWhileIdle(AlarmManager.RTC, safeTrigger, pi)
                else am.setAndAllowWhileIdle(AlarmManager.RTC, safeTrigger, pi)
            }.onFailure {
                runCatching { am.set(AlarmManager.RTC, safeTrigger, pi) }
            }
        }

        private fun cancelAutoAdvance(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val pi = PendingIntent.getBroadcast(
                context,
                AUTO_ADVANCE_REQ_CODE,
                Intent(context, NextClassExamWidgetProvider::class.java).setAction(ACTION_AUTO_ADVANCE),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            ) ?: return
            am.cancel(pi)
            pi.cancel()
        }

        private fun tagTextColor(tag: String, isDark: Boolean): Int = when {
            tag.contains("EXAM", ignoreCase = true) ->
                if (isDark) Color.parseColor("#FCA5A5") else Color.parseColor("#B91C1C")
            tag.contains("SUBMISSION", ignoreCase = true) || tag.contains("ASSIGN", ignoreCase = true) ->
                if (isDark) Color.parseColor("#C4B5FD") else Color.parseColor("#7C3AED")
            tag.contains("VIVA", ignoreCase = true) || tag.contains("LAB", ignoreCase = true) ->
                if (isDark) Color.parseColor("#FCD34D") else Color.parseColor("#B45309")
            else ->
                if (isDark) Color.parseColor("#93C5FD") else Color.parseColor("#0F3566")
        }

        private fun parseColorSafe(hex: String, isDark: Boolean): Int {
            val fallback = if (isDark) "#F8FAFC" else "#0F172A"
            val raw = runCatching { Color.parseColor(hex) }.getOrDefault(Color.parseColor(fallback))
            val lum = 0.299 * Color.red(raw) + 0.587 * Color.green(raw) + 0.114 * Color.blue(raw)
            return when {
                isDark && lum < 80 -> Color.parseColor("#E2E8F0")
                !isDark && lum > 185 -> Color.parseColor("#0F3566")
                else -> raw
            }
        }
    }
}

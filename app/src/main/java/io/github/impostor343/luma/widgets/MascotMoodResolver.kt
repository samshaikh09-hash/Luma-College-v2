package io.github.impostor343.luma.widgets

import android.content.Context
import io.github.impostor343.luma.data.db.CalendarEventEntity
import io.github.impostor343.luma.data.db.LumaDatabase
import io.github.impostor343.luma.data.model.EventCategory
import io.github.impostor343.luma.data.model.MascotExpression
import io.github.impostor343.luma.data.prefs.LumaPreferences
import io.github.impostor343.luma.domain.ExamMood
import io.github.impostor343.luma.domain.LumaTime
import io.github.impostor343.luma.domain.ProductivityInputBuilder
import io.github.impostor343.luma.domain.SleepStore
import io.github.impostor343.luma.scoring.LumaScoring
import io.github.impostor343.luma.scoring.LumaScoringInput
import java.time.LocalDate

/**
 * Single source of truth for resolving the live Mascot mood across widgets
 * (Mascot Widget + Mood-Based Quotes Widget) using LumaScoring.
 */
object MascotMoodResolver {
    private const val PREF_LAST_LIVE_EXPR = "mascot_last_live_expr"

    suspend fun resolveLiveExpression(context: Context): MascotExpression {
        val appCtx = context.applicationContext
        val prefs = LumaPreferences(appCtx)
        val autoExpr = prefs.getWidgetPrefBoolean("mascot_auto_expr", true)
        val resolved = if (!autoExpr) {
            MascotExpression.fromNameOrDefault(
                prefs.getWidgetPrefString("mascot_manual_expr", MascotExpression.HAPPY.name)
            )
        } else {
            val db = LumaDatabase.getInstance(appCtx)
            val today = LocalDate.now(LumaTime.zone())
            val todayIso = today.toString()
            val events = db.calendarEventDao().getAllSnapshot()
            val isDeadline: (CalendarEventEntity) -> Boolean = {
                it.isDeadline ||
                    it.category == EventCategory.DEADLINE.name ||
                    it.category == EventCategory.ASSIGNMENT.name ||
                    it.category == EventCategory.COLLEGE_EXAM.name
            }
            val overdueDeadlines = events.count { !it.isCompleted && isDeadline(it) && it.dateIso < todayIso }

            val allCompletions = db.bytewiseSyncDao().getAllCompletionsSnapshot()
            val allPlanned = db.bytewiseSyncDao().getAllPlannedLecturesSnapshot()
            val allFreestyle = db.freestyleLogDao().getAllSnapshot()
            val sleeps = SleepStore(appCtx).load()
            val scoringZone = LumaTime.zone()
            val nowMinuteNow = ProductivityInputBuilder.nowMinuteOfDay()

            val todayPercent = LumaScoringInput.dayScore(
                todayIso, todayIso, nowMinuteNow, events, allFreestyle, allCompletions, scoringZone, sleeps,
                plannedLectures = allPlanned
            )?.percent
            val monthPercentNow = LumaScoringInput.allMonths(
                todayIso, nowMinuteNow, events, allFreestyle, allCompletions, scoringZone, sleeps,
                plannedLectures = allPlanned
            ).firstOrNull()?.percent

            val examInfo = ExamMood.evaluate(events, todayIso, nowMinuteNow)

            LumaScoring.expressionFor(
                LumaScoring.mascot(
                    sleepMinutes = LumaScoringInput.sleepMinutes(sleeps, System.currentTimeMillis()),
                    dayPercent = todayPercent,
                    monthPercent = monthPercentNow,
                    overdueDeadlines = overdueDeadlines,
                    daysToExam = examInfo.daysToNextExam,
                    examDayActive = examInfo.examDayActive
                ).face
            )
        }
        cacheLiveExpression(appCtx, resolved)
        return resolved
    }

    fun cacheLiveExpression(context: Context, expression: MascotExpression) {
        runCatching {
            LumaPreferences(context.applicationContext).setWidgetPrefString(PREF_LAST_LIVE_EXPR, expression.name)
        }
    }

    fun cachedLiveExpression(context: Context): MascotExpression {
        val prefs = LumaPreferences(context.applicationContext)
        val autoExpr = prefs.getWidgetPrefBoolean("mascot_auto_expr", true)
        if (!autoExpr) {
            return MascotExpression.fromNameOrDefault(
                prefs.getWidgetPrefString("mascot_manual_expr", MascotExpression.HAPPY.name)
            )
        }
        val cached = prefs.getWidgetPrefString(PREF_LAST_LIVE_EXPR, "")
        return if (cached.isNotBlank()) {
            MascotExpression.fromNameOrDefault(cached)
        } else {
            MascotExpression.HAPPY
        }
    }
}

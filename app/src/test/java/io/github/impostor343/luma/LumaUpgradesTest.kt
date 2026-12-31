package io.github.impostor343.luma

import io.github.impostor343.luma.data.db.CalendarEventEntity
import io.github.impostor343.luma.data.db.ExamPlanEntity
import io.github.impostor343.luma.data.db.ExamPlanItemEntity
import io.github.impostor343.luma.data.model.EventCategory
import io.github.impostor343.luma.data.model.MascotExpression
import io.github.impostor343.luma.domain.DailyQuote
import io.github.impostor343.luma.domain.DailyQuoteProvider
import io.github.impostor343.luma.domain.ExamPrepScheduleEngine
import io.github.impostor343.luma.domain.NextUpItem
import io.github.impostor343.luma.domain.NextUpSelector
import io.github.impostor343.luma.reminders.ReminderScheduler
import io.github.impostor343.luma.scoring.LumaScoringInput
import io.github.impostor343.luma.scoring.PointOverrides
import io.github.impostor343.luma.scoring.PointRules
import io.github.impostor343.luma.widgets.QuoteFontStyle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class LumaUpgradesTest {

    @Before
    fun resetOverrides() {
        PointOverrides.set(emptyMap())
        PointOverrides.setSkipPenaltyCategories(null)
    }

    @After
    fun cleanupOverrides() {
        PointOverrides.set(emptyMap())
        PointOverrides.setSkipPenaltyCategories(null)
    }

    @Test
    fun examPrepAutoScheduleDistributesAcrossMultipleDaysAndBuildsCalendarEvents() {
        val plan = ExamPlanEntity(
            id = "plan_1",
            title = "GTU Mid Sem",
            examDateIso = "2026-12-20",
            startDateIso = "2026-12-15",
            dailyStudyMinutes = 120,
            defaultStartMinute = 18 * 60,
            syncToTasks = true
        )
        val items = listOf(
            ExamPlanItemEntity(id = "i1", planId = "plan_1", title = "Unit 1 Trees", estimatedMinutes = 60, priority = "HIGH", phase = "STUDY", sortOrder = 0),
            ExamPlanItemEntity(id = "i2", planId = "plan_1", title = "Unit 2 Graphs", estimatedMinutes = 60, priority = "MEDIUM", phase = "STUDY", sortOrder = 1),
            ExamPlanItemEntity(id = "i3", planId = "plan_1", title = "PYQ Practice", estimatedMinutes = 60, priority = "HIGH", phase = "PRACTICE", sortOrder = 2),
            ExamPlanItemEntity(id = "i4", planId = "plan_1", title = "Full Revision", estimatedMinutes = 60, priority = "HIGH", phase = "REVISION", sortOrder = 3)
        )

        val scheduled = ExamPrepScheduleEngine.autoSchedulePlan(plan, items, todayIso = "2026-12-15")
        assertEquals(4, scheduled.size)
        assertTrue(scheduled.all { !it.scheduledDateIso.isNullOrBlank() })
        assertTrue(scheduled.all { it.startTimeMinutes != null && it.endTimeMinutes != null && it.endTimeMinutes!! > it.startTimeMinutes!! })

        val distinctDates = scheduled.mapNotNull { it.scheduledDateIso }.distinct()
        assertTrue("Expected multi-day distribution across at least 2 days, got $distinctDates", distinctDates.size >= 2)
        assertTrue("Expected sessions scheduled before exam day 2026-12-20", distinctDates.all { it < "2026-12-20" })

        val evt = ExamPrepScheduleEngine.buildCalendarEventForItem(plan, scheduled.first())
        assertNotNull(evt)
        assertEquals(ExamPrepScheduleEngine.linkedEventIdFor(scheduled.first().id), evt!!.id)
        assertEquals(EventCategory.READING.name, evt.category)
        assertEquals(ExamPrepScheduleEngine.EXAM_PREP_CUSTOM_TAG, evt.customTag)

        val unsyncedEvt = ExamPrepScheduleEngine.buildCalendarEventForItem(plan.copy(syncToTasks = false), scheduled.first())
        assertNull(unsyncedEvt)

        val metrics = ExamPrepScheduleEngine.computePlanMetrics(plan, scheduled, todayIso = "2026-12-15")
        assertEquals(4, metrics.scheduledItems)
        assertEquals(240, metrics.remainingMinutes)
        assertEquals(5, metrics.daysUntilExam)
    }

    @Test
    fun skipTaskPenaltyDefaultsToMinus50AndRespectsCustomPointsAndCategoryCheckboxes() {
        assertEquals(-50.0, PointRules.DEFAULT_SKIPPED, 0.001)
        assertEquals(-50.0, PointRules.SKIPPED_TASK_PENALTY, 0.001)

        val zone = ZoneId.of("UTC")
        val missedStudyTask = CalendarEventEntity(
            id = "e_study",
            title = "Algorithm Practice",
            category = EventCategory.READING.name,
            dateIso = "2026-12-15",
            startTimeMinutes = 9 * 60,
            endTimeMinutes = 11 * 60,
            isCompleted = false
        )

        val defaultScore = LumaScoringInput.dayScore(
            dateIso = "2026-12-15",
            todayIso = "2026-12-15",
            nowMinute = 14 * 60,
            events = listOf(missedStudyTask),
            freestyle = emptyList(),
            completions = emptyList(),
            zone = zone,
            sleeps = emptyList()
        )
        assertNotNull(defaultScore)
        assertEquals(-50.0, defaultScore!!.pointsBySource["Skipped plan"] ?: 0.0, 0.1)

        // Custom skip penalty: -75 pts
        PointOverrides.set(mapOf(PointRules.KEY_SKIPPED to -75.0))
        val customScore = LumaScoringInput.dayScore(
            dateIso = "2026-12-15",
            todayIso = "2026-12-15",
            nowMinute = 14 * 60,
            events = listOf(missedStudyTask),
            freestyle = emptyList(),
            completions = emptyList(),
            zone = zone,
            sleeps = emptyList()
        )
        assertEquals(-75.0, customScore!!.pointsBySource["Skipped plan"] ?: 0.0, 0.1)

        // Uncheck READING from skip penalty categories -> 0.0 penalty for READING, still penalized for COLLEGE_EXAM
        PointOverrides.set(emptyMap())
        PointOverrides.setSkipPenaltyCategories(setOf(EventCategory.COLLEGE_EXAM))
        assertFalse(PointRules.isSkipPenaltyEnabledFor(EventCategory.READING))
        assertTrue(PointRules.isSkipPenaltyEnabledFor(EventCategory.COLLEGE_EXAM))

        val uncheckedScore = LumaScoringInput.dayScore(
            dateIso = "2026-12-15",
            todayIso = "2026-12-15",
            nowMinute = 14 * 60,
            events = listOf(missedStudyTask),
            freestyle = emptyList(),
            completions = emptyList(),
            zone = zone,
            sleeps = emptyList()
        )
        assertEquals(0.0, uncheckedScore!!.pointsBySource["Skipped plan"] ?: 0.0, 0.1)
    }

    @Test
    fun allDayEventStartsAtMidnightAndNeverLeaksClockTime() {
        assertEquals("All Day", ReminderScheduler.timeRangeText(null, null))

        val zone = ZoneId.of("UTC")
        val allDayEvent = CalendarEventEntity(
            id = "evt_allday",
            title = "College Annual Tech Fest",
            category = EventCategory.COLLEGE_EXAM.name,
            dateIso = "2026-12-15",
            startTimeMinutes = null,
            endTimeMinutes = null,
            isCompleted = false
        )

        // Even at 00:05 AM (beginning of day at night), the all-day event is already active ("All Day")
        val earlyMorning = ZonedDateTime.of(LocalDate.of(2026, 12, 15), LocalTime.of(0, 5), zone)
        val picked = NextUpSelector.findNextSingleItem(
            lectures = emptyList(),
            subjects = emptyList(),
            attendanceRecords = emptyList(),
            events = listOf(allDayEvent),
            now = earlyMorning
        )
        assertNotNull(picked)
        assertTrue(picked is NextUpItem.EventItem)
        assertTrue(picked!!.isOngoing)
        assertEquals("All Day", picked.timeRangeText)
        assertEquals(
            ZonedDateTime.of(LocalDate.of(2026, 12, 15), LocalTime.MIDNIGHT, zone).toInstant().toEpochMilli(),
            picked.startEpochMillis
        )
    }

    @Test
    fun quotesMoodFilterMatchesMascotMoodAndNineDistinctFontsWorkAccurately() {
        assertTrue("Expected at least 8 distinct fonts", QuoteFontStyle.entries.size >= 8)
        assertEquals(QuoteFontStyle.PLAYFAIR_SERIF, QuoteFontStyle.fromKey("poetic_serif"))
        assertEquals(QuoteFontStyle.CAVEAT_SCRIPT, QuoteFontStyle.fromKey("calm_italic"))

        assertEquals(MascotExpression.CELEBRATE.label, DailyQuoteProvider.resolveAutoMood(MascotExpression.CELEBRATE))
        assertEquals(MascotExpression.SLEEPY.label, DailyQuoteProvider.resolveAutoMood(MascotExpression.SLEEPY))
        assertEquals(MascotExpression.PANIC.label, DailyQuoteProvider.resolveAutoMood(MascotExpression.PANIC))
        assertEquals(MascotExpression.ANGRY.label, DailyQuoteProvider.resolveAutoMood(MascotExpression.ANGRY))

        val quotes = listOf(
            DailyQuote("Take a slow breath through the storm", "Luma", "", mood = MascotExpression.PANIC.label),
            DailyQuote("One task at a time beats panic", "Luma", "", mood = "Stressed"), // legacy label normalizes to Panicked
            DailyQuote("Rest gently tonight", "Luma", "", mood = MascotExpression.SLEEPY.label),
            DailyQuote("Celebrate how far you came", "Luma", "", mood = MascotExpression.CELEBRATE.label)
        )
        val panicOnly = DailyQuoteProvider.filterByMood(
            quotes,
            moodBasedEnabled = true,
            targetMood = MascotExpression.PANIC.label
        )
        assertEquals(2, panicOnly.size)
        assertTrue(panicOnly.any { it.text.contains("storm") })
        assertTrue(panicOnly.any { it.text.contains("panic") })

        val allWhenOff = DailyQuoteProvider.filterByMood(
            quotes,
            moodBasedEnabled = false,
            targetMood = MascotExpression.PANIC.label
        )
        assertEquals(4, allWhenOff.size)
    }
}

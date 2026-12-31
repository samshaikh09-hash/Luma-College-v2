package io.github.impostor343.luma

import io.github.impostor343.luma.data.db.CalendarEventEntity
import io.github.impostor343.luma.data.db.ExamPlanEntity
import io.github.impostor343.luma.data.db.ExamPlanItemEntity
import io.github.impostor343.luma.data.model.EventCategory
import io.github.impostor343.luma.domain.ExamPrepScheduleEngine
import io.github.impostor343.luma.domain.NextUpItem
import io.github.impostor343.luma.domain.NextUpSelector
import io.github.impostor343.luma.reminders.ReminderScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class LumaUpgradesTest {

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
}

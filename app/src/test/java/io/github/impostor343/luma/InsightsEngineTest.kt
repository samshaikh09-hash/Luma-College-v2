package io.github.impostor343.luma

import io.github.impostor343.luma.data.db.AlarmOutcomeEntity
import io.github.impostor343.luma.data.db.CalendarEventEntity
import io.github.impostor343.luma.data.db.FreestyleLogEntity
import io.github.impostor343.luma.data.model.EventCategory
import io.github.impostor343.luma.data.model.FreestyleActivityType
import io.github.impostor343.luma.data.prefs.InsightsConfig
import io.github.impostor343.luma.domain.InsightDayStatus
import io.github.impostor343.luma.domain.InsightsEngine
import io.github.impostor343.luma.scoring.SleepRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class InsightsEngineTest {

    private val zone = ZoneOffset.UTC

    @Test
    fun emptyDatabaseReturnsNoDataSafelyWithNullAverages() {
        val daily = InsightsEngine.buildDailyReport(
            dateIso = "2026-04-10",
            todayIso = "2026-04-10",
            nowMinute = 14 * 60,
            events = emptyList(),
            freestyle = emptyList(),
            completions = emptyList(),
            plannedLectures = emptyList(),
            sleeps = emptyList(),
            alarmOutcomes = emptyList(),
            zone = zone
        )
        assertEquals(InsightDayStatus.NO_DATA, daily.status)
        assertNull(daily.dailyScorePercent)
        assertNull(daily.completionRatePercent)
        assertEquals(0, daily.productiveMinutes)

        val monthly = InsightsEngine.buildMonthlyReport(
            yearMonth = "2026-04",
            todayIso = "2026-04-10",
            nowMinute = 14 * 60,
            events = emptyList(),
            freestyle = emptyList(),
            completions = emptyList(),
            plannedLectures = emptyList(),
            sleeps = emptyList(),
            alarmOutcomes = emptyList(),
            zone = zone
        )
        assertEquals(0, monthly.scoredDaysCount)
        assertNull(monthly.avgScorePercent)
        assertEquals(1, monthly.findings.size) // insufficient sample guard
    }

    @Test
    fun todayExcludesFutureHoursAndBlocksFromMetrics() {
        val today = "2026-04-10"
        val nowMinute = 12 * 60 // 12:00 PM
        val dayEpoch = LocalDate.parse(today).atStartOfDay(zone).toInstant().toEpochMilli()

        val events = listOf(
            CalendarEventEntity(
                id = "morning",
                title = "Morning Study",
                category = EventCategory.READING.name,
                dateIso = today,
                startTimeMinutes = 9 * 60,
                endTimeMinutes = 11 * 60,
                isCompleted = true,
                createdAt = dayEpoch
            ),
            CalendarEventEntity(
                id = "evening",
                title = "Evening Lecture",
                category = EventCategory.COLLEGE_LECTURE.name,
                dateIso = today,
                startTimeMinutes = 19 * 60,
                endTimeMinutes = 20 * 60,
                isCompleted = false,
                createdAt = dayEpoch
            )
        )

        val report = InsightsEngine.buildDailyReport(
            dateIso = today,
            todayIso = today,
            nowMinute = nowMinute,
            events = events,
            freestyle = emptyList(),
            completions = emptyList(),
            plannedLectures = emptyList(),
            sleeps = emptyList(),
            alarmOutcomes = emptyList(),
            zone = zone
        )

        assertEquals(InsightDayStatus.SCORED, report.status)
        assertFalse(report.hourlyBuckets[10].isFuture)
        assertTrue(report.hourlyBuckets[15].isFuture)
        assertTrue(report.blockSummaries[5].isFuture) // 3pm-6pm block is future at 12:00 PM
        assertNull(report.blockSummaries[5].percent)
        assertEquals(120, report.productiveMinutes)
    }

    @Test
    fun futureDateReturnsFutureStatusAndZeroScores() {
        val report = InsightsEngine.buildDailyReport(
            dateIso = "2026-04-20",
            todayIso = "2026-04-10",
            nowMinute = 600,
            events = emptyList(),
            freestyle = emptyList(),
            completions = emptyList(),
            plannedLectures = emptyList(),
            sleeps = emptyList(),
            alarmOutcomes = emptyList(),
            zone = zone
        )
        assertEquals(InsightDayStatus.FUTURE, report.status)
        assertNull(report.dailyScorePercent)
        assertTrue(report.hourlyBuckets.all { it.isFuture })
    }

    @Test
    fun monthlyAveragesExcludeNoDataAndInactiveDaysInsteadOfDividingByCalendarDays() {
        val today = "2026-04-10"
        val day1Start = LocalDate.parse("2026-04-05").atStartOfDay(zone).toInstant().toEpochMilli()
        val day2Start = LocalDate.parse("2026-04-08").atStartOfDay(zone).toInstant().toEpochMilli()

        val events = listOf(
            CalendarEventEntity(
                id = "e1",
                title = "Deep Focus",
                category = EventCategory.PERSONAL_TASK.name,
                dateIso = "2026-04-05",
                startTimeMinutes = 9 * 60,
                endTimeMinutes = 11 * 60,
                isCompleted = true,
                createdAt = day1Start
            ),
            CalendarEventEntity(
                id = "e2",
                title = "Algorithms",
                category = EventCategory.BYTEWISE.name,
                dateIso = "2026-04-08",
                startTimeMinutes = 10 * 60,
                endTimeMinutes = 12 * 60,
                isCompleted = true,
                createdAt = day2Start
            )
        )

        val monthly = InsightsEngine.buildMonthlyReport(
            yearMonth = "2026-04",
            todayIso = today,
            nowMinute = 18 * 60,
            events = events,
            freestyle = emptyList(),
            completions = emptyList(),
            plannedLectures = emptyList(),
            sleeps = emptyList(),
            alarmOutcomes = emptyList(),
            zone = zone
        )

        // Only Apr 5 and Apr 8 have actual logs -> scoredDaysCount must be 2, not 10 or 30
        assertEquals(2, monthly.scoredDaysCount)
        assertTrue(monthly.inactiveDaysCount > 0)
        assertTrue(monthly.noDataDaysCount > 0)
        assertEquals(240, monthly.totalProductiveMinutes)
    }

    @Test
    fun activityScopeFiltersIsolatePlannedVsFreestyleAndTrackSleepAlarms() {
        val today = "2026-04-10"
        val dayStart = LocalDate.parse(today).atStartOfDay(zone).toInstant().toEpochMilli()

        val events = listOf(
            CalendarEventEntity(
                id = "p1",
                title = "Math Study",
                category = EventCategory.READING.name,
                dateIso = today,
                startTimeMinutes = 8 * 60,
                endTimeMinutes = 9 * 60,
                isCompleted = true,
                createdAt = dayStart
            )
        )
        val freestyle = listOf(
            FreestyleLogEntity(
                id = "f1",
                activityType = FreestyleActivityType.LEARNING.name,
                title = "Kotlin Practice",
                startedAt = dayStart + 10 * 3_600_000L,
                endedAt = dayStart + 10 * 3_600_000L + 45 * 60_000L,
                durationMinutes = 45,
                dateIso = today
            )
        )
        val sleeps = listOf(
            SleepRecord(startMs = dayStart, wakeMs = dayStart + 7 * 3_600_000L)
        )
        val alarms = listOf(
            AlarmOutcomeEntity(
                id = "ao1",
                alarmId = "a1",
                dateIso = today,
                outcome = "STOPPED",
                createdAt = dayStart + 7 * 3_600_000L
            )
        )

        val plannedOnly = InsightsEngine.buildDailyReport(
            dateIso = today,
            todayIso = today,
            nowMinute = 18 * 60,
            events = events,
            freestyle = freestyle,
            completions = emptyList(),
            plannedLectures = emptyList(),
            sleeps = sleeps,
            alarmOutcomes = alarms,
            zone = zone,
            config = InsightsConfig(activityScope = "PLANNED")
        )
        assertEquals(60, plannedOnly.plannedMinutes)
        assertEquals(0, plannedOnly.freestyleMinutes)
        assertEquals(420, plannedOnly.sleepAlarm.sleepMinutes)
        assertEquals(1, plannedOnly.sleepAlarm.alarmStoppedCount)

        val freestyleOnly = InsightsEngine.buildDailyReport(
            dateIso = today,
            todayIso = today,
            nowMinute = 18 * 60,
            events = events,
            freestyle = freestyle,
            completions = emptyList(),
            plannedLectures = emptyList(),
            sleeps = sleeps,
            alarmOutcomes = alarms,
            zone = zone,
            config = InsightsConfig(activityScope = "FREESTYLE")
        )
        assertEquals(0, freestyleOnly.plannedMinutes)
        assertEquals(45, freestyleOnly.freestyleMinutes)
    }
}

package io.github.impostor343.luma

import io.github.impostor343.luma.data.db.AttendanceRecordEntity
import io.github.impostor343.luma.data.db.CalendarEventEntity
import io.github.impostor343.luma.data.db.FreestyleLogEntity
import io.github.impostor343.luma.data.db.SubjectEntity
import io.github.impostor343.luma.data.model.AttendanceStatus
import io.github.impostor343.luma.data.model.EventCategory
import io.github.impostor343.luma.data.model.FreestyleActivityType
import io.github.impostor343.luma.domain.AttendanceCalculator
import io.github.impostor343.luma.domain.DailyRecapEngine
import io.github.impostor343.luma.domain.DayViewHelpers
import io.github.impostor343.luma.domain.FreestyleClock
import io.github.impostor343.luma.domain.FreestyleSplitInput
import io.github.impostor343.luma.domain.FreestyleTimelinePlanner
import io.github.impostor343.luma.domain.RecapTone
import io.github.impostor343.luma.domain.SubjectAttendanceSummary
import io.github.impostor343.luma.scoring.LumaScoringInput
import io.github.impostor343.luma.scoring.SleepRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneOffset

class FreestyleAndWrapTest {

    @Test
    fun freestyleClock_pauseResumeAndCheckpointAvoidDoubleRecordingOnStop() {
        val zone = ZoneOffset.UTC
        val t0 = LocalDate.of(2026, 6, 15).atTime(10, 0).toInstant(zone).toEpochMilli()

        // 1. Start at 10:00, run 40m, pause for 15m, resume for 20m -> total 60m elapsed
        val started = FreestyleClock().startOrResume(t0)
        assertTrue(started.isActive)
        assertTrue(started.isRunning)

        val tPause = t0 + 40 * 60_000L
        val paused = started.pauseAt(tPause)
        assertTrue(paused.isActive)
        assertFalse(paused.isRunning)
        assertEquals(40, paused.elapsedMinutes(tPause + 15 * 60_000L))

        val tResume = tPause + 15 * 60_000L
        val resumed = paused.startOrResume(tResume)
        val tCheckIn = tResume + 20 * 60_000L // 11:15
        assertEquals(60, resumed.elapsedMinutes(tCheckIn))

        // 2. Log multi-category splits from check-in notification (35m Learning + 25m Personal)
        val checkInLogs = FreestyleTimelinePlanner.buildSplitLogs(
            splits = listOf(
                FreestyleSplitInput(FreestyleActivityType.LEARNING, "Kotlin Coroutines", 35),
                FreestyleSplitInput(FreestyleActivityType.PERSONAL, "Lunch Prep", 25)
            ),
            nowMs = tCheckIn,
            sessionStartMs = resumed.sessionStartMs,
            anchorAtSessionStart = false,
            zone = zone
        )
        assertEquals(2, checkInLogs.size)
        assertEquals(35, checkInLogs[0].durationMinutes)
        assertEquals(25, checkInLogs[1].durationMinutes)
        assertEquals(checkInLogs[0].endedAt, checkInLogs[1].startedAt)
        assertEquals(tCheckIn, checkInLogs[1].endedAt)

        // 3. Checkpoint clock at tCheckIn: starts next segment at tCheckIn with 0 accumulated
        val continued = resumed.checkpointAt(tCheckIn)
        assertTrue(continued.isActive)
        assertTrue(continued.isRunning)
        assertEquals(tCheckIn, continued.sessionStartMs)
        assertEquals(0L, continued.accumulatedMs)
        assertEquals(0, continued.elapsedMinutes(tCheckIn))

        // 4. Continue for 25m until tStop, then Stop: only the new 25m segment is reported & logged
        val tStop = tCheckIn + 25 * 60_000L
        assertEquals(25, continued.elapsedMinutes(tStop))
        val stopLogs = FreestyleTimelinePlanner.buildSplitLogs(
            splits = listOf(
                FreestyleSplitInput(FreestyleActivityType.READING, "Architecture Notes", 25)
            ),
            nowMs = tStop,
            sessionStartMs = continued.sessionStartMs,
            anchorAtSessionStart = true,
            zone = zone
        )
        assertEquals(1, stopLogs.size)
        assertEquals(tCheckIn, stopLogs[0].startedAt)
        assertEquals(tStop, stopLogs[0].endedAt)
        assertEquals(25, stopLogs[0].durationMinutes)

        // Total logged across check-in + stop is 60 + 25 = 85m (never 60 + 85 = 145m!)
        val totalLogged = (checkInLogs + stopLogs).sumOf { it.durationMinutes }
        assertEquals(85, totalLogged)
    }

    @Test
    fun freestyleClock_checkpointWhilePausedPreservesPausedState() {
        val paused = FreestyleClock(sessionStartMs = 1_000L, accumulatedMs = 3_600_000L, runningSinceMs = 0L)
        val after = paused.checkpointAt(5_000L)
        assertTrue(after.isActive)
        assertFalse(after.isRunning)
        assertEquals(5_000L, after.sessionStartMs)
        assertEquals(0L, after.accumulatedMs)
    }

    @Test
    fun dayViewHelpers_neverExposesPrivateDiaryContentInCalendar() {
        val diaryMarker = CalendarEventEntity(
            id = "diary_cal_entry_1",
            title = "Very Private Title",
            description = "Secret reflection",
            category = EventCategory.DIARY.name,
            dateIso = "2026-06-15",
            startTimeMinutes = 20 * 60
        )
        val regularTask = CalendarEventEntity(
            id = "evt_task_1",
            title = "OS Revision",
            category = EventCategory.READING.name,
            dateIso = "2026-06-15",
            startTimeMinutes = 9 * 60
        )

        assertTrue(DayViewHelpers.isDiaryCalendarMarker(diaryMarker))
        assertEquals("Diary entry", DayViewHelpers.safeCalendarEventTitle(diaryMarker))
        assertEquals("OS Revision", DayViewHelpers.safeCalendarEventTitle(regularTask))

        // Both locked and unlocked summaries must only show "Diary entry"
        val (lockedTitle, lockedSub) = DayViewHelpers.diaryCalendarSummary("8:00 PM", locked = true)
        val (unlockedTitle, unlockedSub) = DayViewHelpers.diaryCalendarSummary("8:00 PM", locked = false)
        assertEquals("Diary entry", lockedTitle)
        assertEquals("Diary entry", unlockedTitle)
        assertTrue(lockedSub.contains("Locked"))
        assertFalse(unlockedSub.contains("Secret"))
    }

    @Test
    fun dailyRecap_capturesOversleepSnoozesBorderlineAttendanceAndMixedDayStats() {
        val zone = ZoneOffset.UTC
        val todayIso = "2026-06-15"
        val today = LocalDate.parse(todayIso)
        val wakeMs = today.atTime(9, 30).toInstant(zone).toEpochMilli()
        val sleepStartMs = wakeMs - 9L * 60L * 60_000L // 540 min (oversleep > 495m)

        val snoozedMissed = CalendarEventEntity(
            id = "evt_missed",
            title = "Morning Problem Set",
            category = EventCategory.ASSIGNMENT.name,
            dateIso = todayIso,
            startTimeMinutes = 10 * 60,
            endTimeMinutes = 11 * 60,
            isCompleted = false,
            snoozeCount = 3
        )
        val doneBlock = CalendarEventEntity(
            id = "evt_done",
            title = "System Design Prep",
            category = EventCategory.READING.name,
            dateIso = todayIso,
            startTimeMinutes = 13 * 60,
            endTimeMinutes = 14 * 60,
            isCompleted = true
        )

        // Borderline subject: 3/4 = 75% with threshold 75 -> 0 skippable lectures
        val borderlineSubject = SubjectAttendanceSummary(
            subject = SubjectEntity(id = "sub1", semesterId = "s1", code = "CS401", name = "Compilers"),
            summary = AttendanceCalculator.calculateCounts(attended = 3, absent = 1, thresholdPercent = 75)
        )
        val todayAtt = listOf(
            AttendanceRecordEntity(
                id = "a1", semesterId = "s1", subjectId = "sub1", lectureId = "l1",
                dateIso = todayIso, status = AttendanceStatus.ATTENDED.name
            ),
            AttendanceRecordEntity(
                id = "a2", semesterId = "s1", subjectId = "sub1", lectureId = "l2",
                dateIso = todayIso, status = AttendanceStatus.ABSENT.name
            )
        )

        val recap = DailyRecapEngine.buildRecap(
            todayIso = todayIso,
            nowMinute = 18 * 60,
            dailyScorePercent = 58,
            monthlyScorePercent = 76,
            events = listOf(snoozedMissed, doneBlock),
            freestyleLogs = listOf(
                FreestyleLogEntity(
                    id = "f_drift",
                    activityType = FreestyleActivityType.DOOMSCROLLING.name,
                    title = "Feeds",
                    startedAt = wakeMs + 3 * 60 * 60_000L,
                    endedAt = wakeMs + 4 * 60 * 60_000L,
                    durationMinutes = 60,
                    dateIso = todayIso
                )
            ),
            sleepRecords = listOf(SleepRecord(startMs = sleepStartMs, wakeMs = wakeMs)),
            sleepActive = false,
            subjectAttendances = listOf(borderlineSubject),
            todayAttendance = todayAtt,
            diaryEntries = emptyList(),
            reviews = emptyList(),
            zone = zone
        )

        assertEquals(3, recap.snoozedCountToday)
        assertEquals(1, recap.missedBlocksToday)
        assertEquals(60, recap.wastedMinutesToday)
        assertEquals("1/2", recap.wins.first { it.id == "win_attendance" }.badge)

        assertTrue(recap.improvements.any { it.id == "imp_snooze" })
        assertTrue(recap.improvements.any { it.id == "imp_missed_today" })
        assertTrue(recap.improvements.any { it.id == "imp_oversleep" })
        assertTrue(recap.improvements.any { it.id == "imp_attendance_borderline" })

        val momentumNote = recap.situationalNotes.first { it.id == "note_baseline" }
        assertEquals(RecapTone.WARNING, momentumNote.tone)
        assertTrue(recap.coachingCommentary.isNotBlank())
    }

    @Test
    fun monthlyWrap_computesWeekdayWeekendSplitNarrativeAndUnplannedMediaInsights() {
        val zone = ZoneOffset.UTC
        val events = mutableListOf<CalendarEventEntity>()
        val freestyle = mutableListOf<FreestyleLogEntity>()

        // Build 10 days in June 2026: Mon-Fri strong study blocks, Sat-Sun unplanned movie binges
        for (dayNum in 1..10) {
            val date = LocalDate.of(2026, 6, dayNum)
            val iso = date.toString()
            val startMs = date.atTime(9, 0).toInstant(zone).toEpochMilli()
            val isWeekend = date.dayOfWeek == DayOfWeek.SATURDAY || date.dayOfWeek == DayOfWeek.SUNDAY

            if (!isWeekend) {
                events += CalendarEventEntity(
                    id = "evt_study_$dayNum",
                    title = "Deep Study",
                    category = EventCategory.READING.name,
                    dateIso = iso,
                    startTimeMinutes = 9 * 60,
                    endTimeMinutes = 12 * 60,
                    isCompleted = true,
                    createdAt = startMs,
                    updatedAt = startMs
                )
            } else {
                freestyle += FreestyleLogEntity(
                    id = "free_movie_$dayNum",
                    activityType = FreestyleActivityType.MOVIES.name,
                    title = "Weekend Marathon",
                    startedAt = startMs,
                    endedAt = startMs + 180 * 60_000L,
                    durationMinutes = 180,
                    dateIso = iso
                )
            }
        }

        val wraps = LumaScoringInput.allMonths(
            todayIso = "2026-06-10",
            nowMinute = 20 * 60,
            events = events,
            freestyle = freestyle,
            completions = emptyList(),
            zone = zone
        )

        assertEquals(1, wraps.size)
        val june = wraps.first()
        assertNotNull(june.weekdayAvgPercent)
        assertNotNull(june.weekendAvgPercent)
        assertTrue(june.weekdayAvgPercent!! > june.weekendAvgPercent!!)
        assertTrue(june.narrativeSummary.isNotBlank())
        assertTrue(june.strengths.isNotEmpty())
        assertTrue(june.watchouts.isNotEmpty())
        assertTrue(june.patternInsights.any { it.id == "pat_week_split" })
        assertTrue(june.improvementCards.any { it.id == "fix_unplanned_media" })
    }
}

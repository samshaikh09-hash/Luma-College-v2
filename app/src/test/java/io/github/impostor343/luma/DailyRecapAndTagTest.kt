package io.github.impostor343.luma

import io.github.impostor343.luma.data.db.AttendanceRecordEntity
import io.github.impostor343.luma.data.db.CalendarEventEntity
import io.github.impostor343.luma.data.db.DiaryEntryEntity
import io.github.impostor343.luma.data.db.FreestyleLogEntity
import io.github.impostor343.luma.data.db.ReviewEntity
import io.github.impostor343.luma.data.db.SubjectEntity
import io.github.impostor343.luma.data.model.AttendanceStatus
import io.github.impostor343.luma.data.model.EventCategory
import io.github.impostor343.luma.data.model.FreestyleActivityType
import io.github.impostor343.luma.data.model.ReviewCategory
import io.github.impostor343.luma.domain.AttendanceCalculator
import io.github.impostor343.luma.domain.DailyRecapEngine
import io.github.impostor343.luma.domain.RecapActionType
import io.github.impostor343.luma.domain.SubjectAttendanceSummary
import io.github.impostor343.luma.scoring.SleepRecord
import io.github.impostor343.luma.ui.components.TagHistoryHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class DailyRecapAndTagTest {

    @Test
    fun dailyRecap_generatesWinsAndCoachingActionsForMixedDay() {
        val zone = ZoneOffset.UTC
        val todayIso = "2026-06-15"
        val today = LocalDate.parse(todayIso)
        val wakeMs = today.atTime(7, 30).toInstant(zone).toEpochMilli()
        val sleepStartMs = wakeMs - 7L * 60L * 60_000L

        val events = listOf(
            // Overdue task from yesterday
            CalendarEventEntity(
                id = "evt_overdue",
                title = "Lab File",
                category = EventCategory.ASSIGNMENT.name,
                dateIso = "2026-06-14",
                startTimeMinutes = 10 * 60,
                endTimeMinutes = 11 * 60,
                isCompleted = false
            ),
            // Completed today
            CalendarEventEntity(
                id = "evt_done",
                title = "Algorithms Revision",
                category = EventCategory.READING.name,
                dateIso = todayIso,
                startTimeMinutes = 9 * 60,
                endTimeMinutes = 10 * 60,
                isCompleted = true
            ),
            // Yesterday activity for streak = 2 days
            CalendarEventEntity(
                id = "evt_yday_done",
                title = "DP Practice",
                category = EventCategory.BYTEWISE.name,
                dateIso = "2026-06-14",
                startTimeMinutes = 16 * 60,
                endTimeMinutes = 17 * 60,
                isCompleted = true
            )
        )

        val subject = SubjectEntity(
            id = "sub_os",
            semesterId = "sem1",
            code = "CS301",
            name = "Operating Systems"
        )
        val attSummary = AttendanceCalculator.calculateCounts(
            attended = 6,
            absent = 4,
            thresholdPercent = 75
        )
        val subjectAttendance = SubjectAttendanceSummary(subject = subject, summary = attSummary)

        val todayAttendance = listOf(
            AttendanceRecordEntity(
                id = "att1",
                semesterId = "sem1",
                subjectId = "sub_os",
                lectureId = "lec1",
                dateIso = todayIso,
                status = AttendanceStatus.ATTENDED.name
            )
        )

        val freestyle = listOf(
            FreestyleLogEntity(
                id = "free1",
                activityType = FreestyleActivityType.LEARNING.name,
                title = "System Design",
                startedAt = wakeMs + 60_000L,
                endedAt = wakeMs + 31 * 60_000L,
                durationMinutes = 30,
                dateIso = todayIso
            )
        )

        val diary = listOf(
            DiaryEntryEntity(
                id = "d1",
                dateIso = todayIso,
                timeMinutes = 20 * 60,
                title = "Evening Note",
                body = "Stayed focused during morning study.",
                tagsCsv = "Study, Win"
            )
        )

        val recap = DailyRecapEngine.buildRecap(
            todayIso = todayIso,
            nowMinute = 18 * 60,
            dailyScorePercent = 78,
            monthlyScorePercent = 74,
            events = events,
            freestyleLogs = freestyle,
            sleepRecords = listOf(SleepRecord(startMs = sleepStartMs, wakeMs = wakeMs)),
            sleepActive = false,
            subjectAttendances = listOf(subjectAttendance),
            todayAttendance = todayAttendance,
            diaryEntries = diary,
            reviews = emptyList<ReviewEntity>(),
            bytewiseCompletedTodayCount = 1,
            zone = zone
        )

        assertEquals(1, recap.completedBlocksToday)
        assertEquals(1, recap.totalScheduledToday)
        assertEquals(90, recap.studyMinutesToday)
        assertEquals(420, recap.sleepDurationMinutes)
        assertEquals(1, recap.overdueCount)
        assertEquals(2, recap.streakDays)
        assertTrue(recap.diaryWrittenToday)

        assertTrue(recap.wins.any { it.id == "win_tasks" })
        assertTrue(recap.wins.any { it.id == "win_focus" })
        assertTrue(recap.wins.any { it.id == "win_attendance" })
        assertTrue(recap.wins.any { it.id == "win_sleep" })
        assertTrue(recap.wins.any { it.id == "win_reflection" })
        assertTrue(recap.wins.any { it.id == "win_streak" })

        val overdueImp = recap.improvements.first { it.id == "imp_overdue" }
        assertEquals(RecapActionType.MOVE_OVERDUE_TODAY, overdueImp.actionType)

        val attImp = recap.improvements.first { it.id == "imp_attendance" }
        assertEquals(RecapActionType.OPEN_COLLEGE, attImp.actionType)
        assertTrue(attImp.title.contains("Operating Systems"))
    }

    @Test
    fun dailyRecap_suggestsFocusSprintAndDiaryInBalancedEvening() {
        val recap = DailyRecapEngine.buildRecap(
            todayIso = "2026-06-15",
            nowMinute = 19 * 60,
            dailyScorePercent = 40,
            monthlyScorePercent = 50,
            events = emptyList(),
            freestyleLogs = listOf(
                FreestyleLogEntity(
                    id = "f_leisure",
                    activityType = FreestyleActivityType.DOOMSCROLLING.name,
                    title = "Reels",
                    startedAt = 1_750_000_000_000L,
                    endedAt = 1_750_000_000_000L + 90 * 60_000L,
                    durationMinutes = 90,
                    dateIso = "2026-06-15"
                )
            ),
            sleepRecords = emptyList(),
            sleepActive = false,
            subjectAttendances = emptyList(),
            todayAttendance = emptyList(),
            diaryEntries = emptyList(),
            reviews = emptyList(),
            zone = ZoneOffset.UTC
        )

        assertTrue(recap.improvements.any { it.id == "imp_rebalance" && it.actionType == RecapActionType.START_FOCUS_SPRINT })
        assertTrue(recap.improvements.any { it.id == "imp_sleep" && it.actionType == RecapActionType.LOG_SLEEP })
        assertTrue(recap.improvements.any { it.id == "imp_diary" && it.actionType == RecapActionType.WRITE_DIARY })
    }

    @Test
    fun tagHistoryHelper_extractsLastUsedPrioritizesCategoriesAndTogglesCsv() {
        val diary = listOf(
            DiaryEntryEntity(
                id = "d_old",
                dateIso = "2026-06-10",
                timeMinutes = 600,
                body = "Old",
                tagsCsv = "Focus, study",
                createdAt = 100L,
                updatedAt = 100L
            ),
            DiaryEntryEntity(
                id = "d_new",
                dateIso = "2026-06-15",
                timeMinutes = 900,
                body = "New",
                tagsCsv = "Win, Study, Calm",
                createdAt = 500L,
                updatedAt = 500L
            )
        )

        val lastDiary = TagHistoryHelper.lastUsedFromDiary(diary)
        assertEquals(listOf("Win", "Study", "Calm", "Focus"), lastDiary)

        val toggled = TagHistoryHelper.toggleCsvTag("Win, Study", "study")
        assertEquals("Win", toggled)
        val added = TagHistoryHelper.toggleCsvTag(toggled, "Focus")
        assertEquals("Win, Focus", added)
        assertTrue(TagHistoryHelper.isCsvTagSelected(added, "focus"))
        assertFalse(TagHistoryHelper.isCsvTagSelected(added, "Study"))

        val events = listOf(
            CalendarEventEntity(
                id = "e1",
                title = "Watchlist",
                category = EventCategory.PERSONAL_TASK.name,
                dateIso = "2026-06-15",
                customTag = "Routine",
                updatedAt = 900L
            ),
            CalendarEventEntity(
                id = "e2",
                title = "Oppenheimer",
                category = EventCategory.MOVIE.name,
                dateIso = "2026-06-14",
                customTag = "IMAX",
                updatedAt = 200L
            )
        )
        val movieTags = TagHistoryHelper.lastUsedFromEvents(events, category = EventCategory.MOVIE)
        assertEquals(listOf("IMAX", "Routine"), movieTags)

        val reviews = listOf(
            ReviewEntity(
                id = "r1",
                title = "Exam",
                category = ReviewCategory.EXAMS.name,
                dateIso = "2026-06-15",
                tagsCsv = "Tricky, Conceptual",
                updatedAt = 300L
            )
        )
        val reviewTags = TagHistoryHelper.lastUsedFromReviews(reviews, ReviewCategory.EXAMS)
        assertEquals(listOf("Tricky", "Conceptual"), reviewTags)
        assertTrue(TagHistoryHelper.commonTagsForEventCategory(EventCategory.SERIES).isNotEmpty())
        assertTrue(TagHistoryHelper.commonTagsForDiary().contains("Win"))
    }
}

package io.github.impostor343.luma

import io.github.impostor343.luma.data.db.BytewiseCompletionEntity
import io.github.impostor343.luma.data.db.BytewisePlannedLectureEntity
import io.github.impostor343.luma.data.db.CalendarEventEntity
import io.github.impostor343.luma.data.db.FreestyleLogEntity
import io.github.impostor343.luma.data.model.EventCategory
import io.github.impostor343.luma.data.model.FreestyleActivityType
import io.github.impostor343.luma.domain.FlashInterruptionEngine
import io.github.impostor343.luma.domain.TaskCompletionPolicy
import io.github.impostor343.luma.scoring.LumaScoringInput
import io.github.impostor343.luma.scoring.PointRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

class ComprehensiveAuditTest {

    private val zone = ZoneOffset.UTC
    private val today = "2026-12-20"

    @Test
    fun partialCompletion_usesExactProportionalFormula() {
        // Example from spec: scheduled 60m, 10 max pts, stopped after 30m -> 5 pts
        val pts = TaskCompletionPolicy.computeAwardedPoints(
            maxPoints = 10.0,
            scheduledDurationMinutes = 60,
            actualDurationMinutes = 30,
            completionMode = TaskCompletionPolicy.MODE_PARTIAL
        )
        assertEquals(5.0, pts, 0.001)
    }

    @Test
    fun fullCompletion_awardsFullPointsEvenWhenFinishedEarly() {
        val pts = TaskCompletionPolicy.computeAwardedPoints(
            maxPoints = 10.0,
            scheduledDurationMinutes = 60,
            actualDurationMinutes = 30,
            completionMode = TaskCompletionPolicy.MODE_FULL
        )
        assertEquals(10.0, pts, 0.001)
    }

    @Test
    fun partialCompletion_clampsAtMaxWhenActualExceedsScheduled() {
        val pts = TaskCompletionPolicy.computeAwardedPoints(
            maxPoints = 10.0,
            scheduledDurationMinutes = 60,
            actualDurationMinutes = 90,
            completionMode = TaskCompletionPolicy.MODE_PARTIAL
        )
        assertEquals(10.0, pts, 0.001)
    }

    @Test
    fun defaultActualDuration_autoCalculatesFromStartToNow() {
        val dur = TaskCompletionPolicy.calculateDefaultActualDuration(
            actualStartMinutes = 12 * 60 + 15,
            scheduledStartMinutes = 12 * 60,
            scheduledEndMinutes = 13 * 60,
            currentTimeMinutes = 12 * 60 + 45
        )
        assertEquals(30, dur)
    }

    @Test
    fun overlapDeduplication_subtractsOccupiedMinutesCleanly() {
        val occupied = BooleanArray(1440)
        TaskCompletionPolicy.markOccupied(600, 630, occupied) // 10:00 - 10:30
        val free = TaskCompletionPolicy.subtractOccupiedMinutes(585, 660, occupied) // 09:45 - 11:00
        assertEquals(listOf(585 to 600, 630 to 660), free)
    }

    @Test
    fun dayScore_awardsFullVsPartialPointsCorrectly() {
        val maxRate = PointRules.planned[EventCategory.READING]!!
        val fullEvent = CalendarEventEntity(
            id = "evt_full",
            title = "Read Chapter 4",
            category = EventCategory.READING.name,
            dateIso = today,
            startTimeMinutes = 10 * 60,
            endTimeMinutes = 11 * 60,
            actualStartTimeMinutes = 10 * 60,
            actualEndTimeMinutes = 10 * 60 + 30,
            actualDurationMinutes = 30,
            completionMode = TaskCompletionPolicy.MODE_FULL,
            isCompleted = true
        )
        val fullScore = LumaScoringInput.dayScore(
            dateIso = today,
            todayIso = today,
            nowMinute = 12 * 60,
            events = listOf(fullEvent),
            freestyle = emptyList(),
            completions = emptyList(),
            zone = zone
        )
        assertNotNull(fullScore)
        val labelPrefix = "Planned: ${EventCategory.READING.label}"
        val fullPts = fullScore!!.pointsBySource.entries
            .filter { it.key.startsWith(labelPrefix) }
            .sumOf { it.value }
        assertEquals(maxRate, fullPts, 0.05)

        val partialEvent = fullEvent.copy(
            id = "evt_partial",
            completionMode = TaskCompletionPolicy.MODE_PARTIAL
        )
        val partialScore = LumaScoringInput.dayScore(
            dateIso = today,
            todayIso = today,
            nowMinute = 12 * 60,
            events = listOf(partialEvent),
            freestyle = emptyList(),
            completions = emptyList(),
            zone = zone
        )
        assertNotNull(partialScore)
        val partialPts = partialScore!!.pointsBySource.entries
            .filter { it.key.startsWith(labelPrefix) }
            .sumOf { it.value }
        assertEquals(maxRate * 0.5, partialPts, 0.05)
    }

    @Test
    fun dayScore_preventsDoubleCountingOverlappingFreestyleLog() {
        val startMs = LocalDate.parse(today).atTime(LocalTime.of(10, 0)).toInstant(zone).toEpochMilli()
        val endMs = startMs + 60 * 60_000L
        val event = CalendarEventEntity(
            id = "evt_bw",
            title = "Day 5: Kotlin Coroutines",
            category = EventCategory.BYTEWISE.name,
            dateIso = today,
            startTimeMinutes = 10 * 60,
            endTimeMinutes = 11 * 60,
            isCompleted = true
        )
        val overlappingLog = FreestyleLogEntity(
            id = "fs_overlap",
            activityType = FreestyleActivityType.LEARNING.name,
            title = "Coroutines notes",
            startedAt = startMs,
            endedAt = endMs,
            durationMinutes = 60,
            dateIso = today
        )
        val score = LumaScoringInput.dayScore(
            dateIso = today,
            todayIso = today,
            nowMinute = 12 * 60,
            events = listOf(event),
            freestyle = listOf(overlappingLog),
            completions = emptyList(),
            zone = zone
        )
        assertNotNull(score)
        val totalPositiveMinutes = score!!.minutesBySource
            .filter { (src, _) -> (score.pointsBySource[src] ?: 0.0) > 0.0 }
            .values
            .sum()
        // Must count 60 minutes total, NOT 120 minutes!
        assertEquals(60, totalPositiveMinutes)
    }

    @Test
    fun dayScore_excludesHoldSkippedAndDismissedBytewisePlansFromPenalty() {
        val pastDate = "2026-12-19"
        val heldPlan = BytewisePlannedLectureEntity(
            planItemId = "p_held",
            moduleId = "m_hold",
            moduleName = "Hold Module",
            scheduledDate = pastDate,
            day = 10,
            sessionId = "D0010",
            topicId = "t_1",
            topicName = "Topic 1",
            title = "Held session",
            phase = "Core",
            status = "HOLD"
        )
        val dismissedPlan = BytewisePlannedLectureEntity(
            planItemId = "p_deleted",
            moduleId = "m_active",
            moduleName = "Active Module",
            scheduledDate = pastDate,
            day = 11,
            sessionId = "D0011",
            topicId = "t_2",
            topicName = "Topic 2",
            title = "Deleted session",
            phase = "Core",
            status = ""
        )
        val score = LumaScoringInput.dayScore(
            dateIso = pastDate,
            todayIso = today,
            nowMinute = 12 * 60,
            events = emptyList(),
            freestyle = emptyList(),
            completions = emptyList<BytewiseCompletionEntity>(),
            zone = zone,
            plannedLectures = listOf(heldPlan, dismissedPlan),
            heldModuleIds = setOf("m_hold"),
            dismissedPlanIds = setOf("p_deleted")
        )
        assertNotNull(score)
        val missedBw = score!!.pointsBySource["Missed Bytewise"] ?: 0.0
        assertEquals(0.0, missedBw, 0.001)
    }

    @Test
    fun pointsBreakdown_matchesTotalEarnedAndDeducted() {
        val event = CalendarEventEntity(
            id = "evt_study",
            title = "Study Algorithms",
            category = EventCategory.ASSIGNMENT.name,
            dateIso = today,
            startTimeMinutes = 9 * 60,
            endTimeMinutes = 10 * 60,
            isCompleted = true
        )
        val score = LumaScoringInput.dayScore(
            dateIso = today,
            todayIso = today,
            nowMinute = 12 * 60,
            events = listOf(event),
            freestyle = emptyList(),
            completions = emptyList(),
            zone = zone
        )
        val rows = LumaScoringInput.computePointsBreakdown(score)
        val earnedSum = rows.filter { !it.isDeduction }.sumOf { it.points }
        val deductedSum = rows.filter { it.isDeduction }.sumOf { -it.points }
        assertEquals(LumaScoringInput.totalEarnedPoints(score), earnedSum, 0.001)
        assertEquals(LumaScoringInput.totalDeductedPoints(score), deductedSum, 0.001)
    }

    @Test
    fun flashReminderSeparation_neverLeaksStartFlashOntoPreStartReminder() {
        // Pre-start reminder with reminderUseFlash = false must NEVER flash even if category flash rule is ON
        assertFalse(
            FlashInterruptionEngine.shouldTriggerFlashForReminder(
                isStartTimeTrigger = false,
                reminderUseFlash = false,
                flashRuleEnabled = true,
                flashRuleFlashEnabled = true,
                respectScreenOff = false,
                screenOn = false
            )
        )
        // Start-time trigger preserves flash when category flash rule is ON
        assertTrue(
            FlashInterruptionEngine.shouldTriggerFlashForReminder(
                isStartTimeTrigger = true,
                reminderUseFlash = false,
                flashRuleEnabled = true,
                flashRuleFlashEnabled = true,
                respectScreenOff = false,
                screenOn = false
            )
        )
        // Pre-start reminder with explicit individual opt-in DOES flash
        assertTrue(
            FlashInterruptionEngine.shouldTriggerFlashForReminder(
                isStartTimeTrigger = false,
                reminderUseFlash = true,
                flashRuleEnabled = true,
                flashRuleFlashEnabled = false,
                respectScreenOff = false,
                screenOn = true
            )
        )
    }
}

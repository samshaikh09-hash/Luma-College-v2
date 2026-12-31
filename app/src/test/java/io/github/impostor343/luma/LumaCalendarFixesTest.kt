package io.github.impostor343.luma

import io.github.impostor343.luma.data.db.BytewisePlannedLectureEntity
import io.github.impostor343.luma.data.db.CalendarEventEntity
import io.github.impostor343.luma.data.db.FlashPriorityLevel
import io.github.impostor343.luma.data.db.ReviewEntity
import io.github.impostor343.luma.data.model.EventCategory
import io.github.impostor343.luma.data.model.FreestyleActivityType
import io.github.impostor343.luma.data.model.ReviewCategory
import io.github.impostor343.luma.domain.FlashInterruptionEngine
import io.github.impostor343.luma.scoring.LumaScoringInput
import io.github.impostor343.luma.sync.BytewiseActiveSessionMeta
import io.github.impostor343.luma.sync.BytewisePlansParser
import io.github.impostor343.luma.ui.components.SentenceTextFormatter
import io.github.impostor343.luma.ui.screens.reviews.sortReviewsNewestFirst
import io.github.impostor343.luma.widgets.MascotTaskLabelConfig
import io.github.impostor343.luma.widgets.MascotTaskLabelFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LumaCalendarFixesTest {

    // -------------------------------------------------------------------------
    // 1. Bytewise HOLD / SKIPPED / Active Session parsing & filtering
    // -------------------------------------------------------------------------

    @Test
    fun parsePayload_readsHoldSkippedAndActiveSession() {
        val json = """
            {
              "plansSchemaVersion": 1,
              "reason": "curriculum_update",
              "plansHash": "abc123",
              "updatedAt": "2026-12-19T10:00:00Z",
              "activeSession": {
                "day": 12,
                "sessionId": "D0012",
                "title": "Binary Trees Deep Dive",
                "moduleId": "mod_dsa",
                "topicId": "top_trees"
              },
              "heldModuleIds": ["mod_hold"],
              "skippedModuleIds": ["mod_skip"],
              "heldTopicIds": ["top_hold"],
              "skippedTopicIds": ["top_skip"],
              "items": [
                {
                  "planItemId": "p1",
                  "moduleId": "mod_dsa",
                  "scheduledDate": "2026-12-19",
                  "day": 12,
                  "sessionId": "D0012",
                  "topicId": "top_trees",
                  "title": "Binary Trees Deep Dive",
                  "isCurrentActive": true
                },
                {
                  "planItemId": "p2",
                  "moduleId": "mod_dsa",
                  "scheduledDate": "2026-12-20",
                  "day": 13,
                  "sessionId": "D0013",
                  "title": "Paused Topic",
                  "status": "HOLD"
                },
                {
                  "planItemId": "p3",
                  "moduleId": "mod_dsa",
                  "scheduledDate": "2026-12-21",
                  "day": 14,
                  "sessionId": "D0014",
                  "title": "Skipped Topic",
                  "skipped": true
                }
              ]
            }
        """.trimIndent()

        val parsed = BytewisePlansParser.parsePayload(json, sourceEpoch = "epoch_1", nowMs = 1000L)
        assertEquals(12, parsed.activeDay)
        assertEquals("D0012", parsed.activeSessionId)
        assertEquals("Binary Trees Deep Dive", parsed.activeSessionTitle)
        assertEquals(setOf("mod_hold"), parsed.heldModuleIds)
        assertEquals(setOf("mod_skip"), parsed.skippedModuleIds)
        assertEquals(setOf("top_hold"), parsed.heldTopicIds)
        assertEquals(setOf("top_skip"), parsed.skippedTopicIds)

        val p1 = parsed.items.first { it.planItemId == "p1" }
        val p2 = parsed.items.first { it.planItemId == "p2" }
        val p3 = parsed.items.first { it.planItemId == "p3" }
        assertTrue(p1.isCurrentActive)
        assertFalse(BytewisePlansParser.isPlanInactive(p1, parsed.heldModuleIds, parsed.skippedModuleIds, parsed.heldTopicIds, parsed.skippedTopicIds))
        assertEquals(BytewisePlansParser.STATUS_HOLD, p2.status)
        assertTrue(BytewisePlansParser.isPlanInactive(p2))
        assertEquals(BytewisePlansParser.STATUS_SKIPPED, p3.status)
        assertTrue(BytewisePlansParser.isPlanInactive(p3))
    }

    @Test
    fun resolveCurrentActiveSession_skipsHeldOrSkippedMetaAndFallsBackToActivePlan() {
        val heldMeta = BytewiseActiveSessionMeta(
            day = 5,
            sessionId = "D0005",
            title = "Held Session",
            moduleId = "mod_hold"
        )
        val plans = listOf(
            BytewisePlannedLectureEntity(
                planItemId = "p_hold",
                moduleId = "mod_hold",
                moduleName = "Held",
                scheduledDate = "2026-12-19",
                day = 5,
                sessionId = "D0005",
                topicId = "t1",
                topicName = "T1",
                title = "Held Session",
                phase = "P1",
                estimatedTime = "60 min",
                dayFocus = "",
                orderInDay = 0,
                sessionsInDay = 1,
                planReason = "",
                planUpdatedAt = "",
                sourceEpoch = "e1",
                syncedAt = 1L,
                status = "HOLD",
                isCurrentActive = true
            ),
            BytewisePlannedLectureEntity(
                planItemId = "p_live",
                moduleId = "mod_ok",
                moduleName = "Core",
                scheduledDate = "2026-12-19",
                day = 6,
                sessionId = "D0006",
                topicId = "t2",
                topicName = "Graphs",
                title = "BFS & DFS",
                phase = "P1",
                estimatedTime = "60 min",
                dayFocus = "",
                orderInDay = 1,
                sessionsInDay = 1,
                planReason = "",
                planUpdatedAt = "",
                sourceEpoch = "e1",
                syncedAt = 1L,
                status = "ACTIVE",
                isCurrentActive = true
            )
        )

        val resolved = BytewisePlansParser.resolveCurrentActiveSession(
            metaActive = heldMeta,
            plannedLectures = plans,
            activeCompletedDays = emptySet(),
            heldModuleIds = setOf("mod_hold"),
            skippedModuleIds = emptySet(),
            heldTopicIds = emptySet(),
            skippedTopicIds = emptySet()
        )
        assertNotNull(resolved)
        assertEquals(6, resolved?.day)
        assertEquals("BFS & DFS", resolved?.title)
        assertEquals("PLANNED_FLAG", resolved?.source)
    }

    // -------------------------------------------------------------------------
    // 2. Flexible Task Scheduling: actual vs planned intervals
    // -------------------------------------------------------------------------

    @Test
    fun effectiveInterval_usesActualWhenValidOtherwisePreservesPlanned() {
        val withActual = CalendarEventEntity(
            id = "e1",
            title = "Study OS",
            dateIso = "2026-12-19",
            startTimeMinutes = 12 * 60,
            endTimeMinutes = 13 * 60,
            actualStartTimeMinutes = 12 * 60 + 15,
            actualEndTimeMinutes = 13 * 60 + 25
        )
        assertEquals((12 * 60 + 15) to (13 * 60 + 25), LumaScoringInput.effectiveInterval(withActual, 720, 780))

        val invalidActual = withActual.copy(actualStartTimeMinutes = 800, actualEndTimeMinutes = 790)
        assertEquals(720 to 780, LumaScoringInput.effectiveInterval(invalidActual, 720, 780))

        val partialActual = withActual.copy(actualEndTimeMinutes = null)
        assertEquals(720 to 780, LumaScoringInput.effectiveInterval(partialActual, 720, 780))
    }

    // -------------------------------------------------------------------------
    // 3. Flash Separation & Collision Priority
    // -------------------------------------------------------------------------

    @Test
    fun shouldTriggerFlashForReminder_separatesPreStartAndStartTime() {
        // Pre-start reminder defaults OFF even when flash rule is enabled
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
        // Explicit per-reminder opt-in enables flash on pre-start reminder
        assertTrue(
            FlashInterruptionEngine.shouldTriggerFlashForReminder(
                isStartTimeTrigger = false,
                reminderUseFlash = true,
                flashRuleEnabled = true,
                flashRuleFlashEnabled = false,
                respectScreenOff = false,
                screenOn = false
            )
        )
        // Start-time trigger preserves screen-off flash behavior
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
        // Respect screen-off blocks flash when screen is off
        assertFalse(
            FlashInterruptionEngine.shouldTriggerFlashForReminder(
                isStartTimeTrigger = true,
                reminderUseFlash = true,
                flashRuleEnabled = true,
                flashRuleFlashEnabled = true,
                respectScreenOff = true,
                screenOn = false
            )
        )
    }

    @Test
    fun shouldAllowOverlayCollision_prioritizesTaskCompletion() {
        // Incoming completion check preempts active reminder
        assertTrue(
            FlashInterruptionEngine.shouldAllowOverlayCollision(
                incomingIsTaskCompletion = true,
                incomingPriority = FlashPriorityLevel.NORMAL,
                nowMs = 1_000L,
                activeUntilMs = 10_000L,
                activePriority = FlashPriorityLevel.CRITICAL,
                activeIsTaskCompletion = false
            )
        )
        // Incoming reminder (even CRITICAL) cannot interrupt active completion check
        assertFalse(
            FlashInterruptionEngine.shouldAllowOverlayCollision(
                incomingIsTaskCompletion = false,
                incomingPriority = FlashPriorityLevel.CRITICAL,
                nowMs = 1_000L,
                activeUntilMs = 10_000L,
                activePriority = FlashPriorityLevel.NORMAL,
                activeIsTaskCompletion = true
            )
        )
        // After active window expires, any alert can proceed
        assertTrue(
            FlashInterruptionEngine.shouldAllowOverlayCollision(
                incomingIsTaskCompletion = false,
                incomingPriority = FlashPriorityLevel.NORMAL,
                nowMs = 12_000L,
                activeUntilMs = 10_000L,
                activePriority = FlashPriorityLevel.HIGH,
                activeIsTaskCompletion = true
            )
        )
    }

    // -------------------------------------------------------------------------
    // 4. Mascot Active Task Label Formatter
    // -------------------------------------------------------------------------

    @Test
    fun mascotTaskLabelFormatter_picksStartedOrPlannedAndFormatsModes() {
        val planned = CalendarEventEntity(
            id = "e1",
            title = "DBMS Lecture",
            category = EventCategory.COLLEGE_LECTURE.name,
            dateIso = "2026-12-19",
            startTimeMinutes = 600,
            endTimeMinutes = 660
        )
        val started = CalendarEventEntity(
            id = "e2",
            title = "Graph Practice",
            category = EventCategory.BYTEWISE.name,
            dateIso = "2026-12-19",
            startTimeMinutes = 540,
            endTimeMinutes = 600,
            actualStartTimeMinutes = 605,
            actualEndTimeMinutes = null
        )

        val picked = MascotTaskLabelFormatter.findActiveEvent(listOf(planned, started), "2026-12-19", 615)
        assertEquals("e2", picked?.id)

        assertEquals(
            "Graph Practice",
            MascotTaskLabelFormatter.formatLabel(started, false, MascotTaskLabelConfig(mode = "NAME"))
        )
        assertEquals(
            EventCategory.BYTEWISE.label,
            MascotTaskLabelFormatter.formatLabel(started, false, MascotTaskLabelConfig(mode = "CATEGORY"))
        )
        assertEquals(
            "${EventCategory.BYTEWISE.label} · Graph Practice",
            MascotTaskLabelFormatter.formatLabel(started, false, MascotTaskLabelConfig(mode = "BOTH"))
        )
        assertEquals(
            "Freestyle session",
            MascotTaskLabelFormatter.formatLabel(null, true, MascotTaskLabelConfig(mode = "NAME"))
        )
        assertNull(
            MascotTaskLabelFormatter.formatLabel(null, false, MascotTaskLabelConfig(hideIdle = true))
        )

        val diaryMarker = CalendarEventEntity(
            id = "diary_cal_abc",
            title = "Diary entry",
            category = EventCategory.DIARY.name,
            dateIso = "2026-12-19",
            startTimeMinutes = 610
        )
        val reviewMarker = CalendarEventEntity(
            id = "review_cal_xyz",
            title = "Review entry",
            category = EventCategory.CUSTOM.name,
            dateIso = "2026-12-19",
            startTimeMinutes = 610
        )
        assertNull(
            MascotTaskLabelFormatter.findActiveEvent(listOf(diaryMarker, reviewMarker), "2026-12-19", 615)
        )
        assertEquals(
            "e1",
            MascotTaskLabelFormatter.findActiveEvent(listOf(diaryMarker, reviewMarker, planned), "2026-12-19", 615)?.id
        )
    }

    // -------------------------------------------------------------------------
    // 5. Category consistency & newest-first review ordering
    // -------------------------------------------------------------------------

    @Test
    fun freestyleReadingMapsToStudyTopics_andReviewsSortNewestFirst() {
        assertEquals(ReviewCategory.STUDY_TOPICS, FreestyleActivityType.READING.suggestedReviewCategory)

        val oldMovie = ReviewEntity(
            id = "r1",
            title = "Old Movie",
            category = ReviewCategory.MOVIES.name,
            dateIso = "2026-12-10",
            createdAt = 100L
        )
        val newerBook = ReviewEntity(
            id = "r2",
            title = "Newer Book",
            category = ReviewCategory.BOOKS.name,
            dateIso = "2026-12-18",
            createdAt = 300L
        )
        val tiedOlderDate = ReviewEntity(
            id = "r3",
            title = "Tied Older Date",
            category = ReviewCategory.CUSTOM.name,
            dateIso = "2026-12-15",
            createdAt = 300L
        )
        val sorted = sortReviewsNewestFirst(listOf(oldMovie, tiedOlderDate, newerBook))
        assertEquals(listOf("r2", "r3", "r1"), sorted.map { it.id })
    }

    // -------------------------------------------------------------------------
    // 6. Sentence Auto-Capitalization
    // -------------------------------------------------------------------------

    @Test
    fun sentenceTextFormatter_capitalizesStartAndAfterPunctuation() {
        assertEquals(
            "Hello world. Next sentence! Really? Yes\nNew line",
            SentenceTextFormatter.autoCapitalize("hello world. next sentence! really? yes\nnew line")
        )
    }
}

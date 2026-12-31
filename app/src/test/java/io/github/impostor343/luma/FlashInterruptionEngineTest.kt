package io.github.impostor343.luma

import io.github.impostor343.luma.data.db.CalendarEventEntity
import io.github.impostor343.luma.data.db.FlashInterruptionConfigEntity
import io.github.impostor343.luma.data.db.FlashPriorityLevel
import io.github.impostor343.luma.data.db.FlashTargetType
import io.github.impostor343.luma.data.model.EventCategory
import io.github.impostor343.luma.data.model.FreestyleActivityType
import io.github.impostor343.luma.data.model.MainCategory
import io.github.impostor343.luma.domain.FlashInterruptionEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlashInterruptionEngineTest {

    @Test
    fun durationClampingEnforcesFiveSecondMinimumAndTenMinuteCap() {
        assertEquals(5, FlashInterruptionEngine.DEFAULT_DURATION_SECONDS)
        assertEquals(5, FlashInterruptionEngine.resolveFromMap(emptyMap()).durationSeconds)
        assertEquals(5, FlashInterruptionEngine.clampDurationSeconds(0))
        assertEquals(5, FlashInterruptionEngine.clampDurationSeconds(3))
        assertEquals(5, FlashInterruptionEngine.clampDurationSeconds(5))
        assertEquals(30, FlashInterruptionEngine.clampDurationSeconds(30))
        assertEquals(600, FlashInterruptionEngine.clampDurationSeconds(900))
    }

    @Test
    fun hierarchyResolvesTaskOverCustomOverCategoryOverMainOverGlobal() {
        val globalCfg = FlashInterruptionEngine.defaultConfigForTarget(
            targetKey = FlashInterruptionEngine.GLOBAL_KEY,
            targetType = FlashTargetType.GLOBAL,
            targetLabel = "Global"
        ).copy(durationSeconds = 10)
        val mainCfg = FlashInterruptionEngine.defaultConfigForTarget(
            targetKey = FlashInterruptionEngine.targetKeyForMain(MainCategory.SCHEDULE),
            targetType = FlashTargetType.MAIN_CATEGORY,
            targetLabel = "Schedule"
        ).copy(durationSeconds = 15)
        val catCfg = FlashInterruptionEngine.defaultConfigForTarget(
            targetKey = FlashInterruptionEngine.targetKeyForCategory(EventCategory.READING),
            targetType = FlashTargetType.CATEGORY,
            targetLabel = "Study"
        ).copy(durationSeconds = 20)
        val customCfg = FlashInterruptionEngine.defaultConfigForTarget(
            targetKey = FlashInterruptionEngine.targetKeyForCustom("Deep Focus"),
            targetType = FlashTargetType.CUSTOM_CATEGORY,
            targetLabel = "Deep Focus"
        ).copy(durationSeconds = 25)
        val taskCfg = FlashInterruptionEngine.defaultConfigForTarget(
            targetKey = FlashInterruptionEngine.targetKeyForTask("ev_123"),
            targetType = FlashTargetType.TASK,
            targetLabel = "OS Exam Prep"
        ).copy(durationSeconds = 45, priority = FlashPriorityLevel.HIGH)

        val map = listOf(globalCfg, mainCfg, catCfg, customCfg, taskCfg).associateBy { it.targetKey }
        val event = CalendarEventEntity(
            id = "ev_123",
            title = "OS Exam Prep",
            category = EventCategory.READING.name,
            customTag = "Deep Focus",
            dateIso = "2026-04-10"
        )

        val taskRule = FlashInterruptionEngine.resolveFromMap(map, event = event)
        assertEquals(45, taskRule.durationSeconds)
        assertEquals(FlashPriorityLevel.HIGH, taskRule.priority)
        assertEquals(taskCfg.targetKey, taskRule.sourceKey)

        // Removing task override should fall back to custom tag
        val withoutTask = map - taskCfg.targetKey
        val tagRule = FlashInterruptionEngine.resolveFromMap(withoutTask, event = event)
        assertEquals(25, tagRule.durationSeconds)
        assertEquals(customCfg.targetKey, tagRule.sourceKey)

        // Removing custom tag override falls back to category
        val withoutCustom = withoutTask - customCfg.targetKey
        val catRule = FlashInterruptionEngine.resolveFromMap(withoutCustom, event = event)
        assertEquals(20, catRule.durationSeconds)
        assertEquals(catCfg.targetKey, catRule.sourceKey)
    }

    @Test
    fun criticalRuleBreaksThroughGlobalPauseAndQuietHours() {
        val catCfg = FlashInterruptionConfigEntity(
            targetKey = FlashInterruptionEngine.targetKeyForCategory(EventCategory.COLLEGE_EXAM),
            targetType = FlashTargetType.CATEGORY,
            targetLabel = "Exams",
            enabled = true,
            durationSeconds = 30,
            priority = FlashPriorityLevel.CRITICAL
        )
        val normalCfg = FlashInterruptionConfigEntity(
            targetKey = FlashInterruptionEngine.targetKeyForCategory(EventCategory.PERSONAL_TASK),
            targetType = FlashTargetType.CATEGORY,
            targetLabel = "Personal",
            enabled = true,
            durationSeconds = 10,
            priority = FlashPriorityLevel.NORMAL
        )
        val map = listOf(catCfg, normalCfg).associateBy { it.targetKey }

        val examRule = FlashInterruptionEngine.resolveFromMap(
            configsByKey = map,
            categoryName = EventCategory.COLLEGE_EXAM.name,
            globalMasterEnabled = false
        )
        assertTrue(examRule.enabled)
        assertTrue(examRule.allowDuringQuietHours)

        val normalRule = FlashInterruptionEngine.resolveFromMap(
            configsByKey = map,
            categoryName = EventCategory.PERSONAL_TASK.name,
            globalMasterEnabled = false
        )
        assertFalse(normalRule.enabled)
    }

    @Test
    fun discoverTargetsIncludesGlobalUnplannedCategoriesFreestyleAndCustomTags() {
        val events = listOf(
            CalendarEventEntity(
                id = "t1",
                title = "Lab Report",
                category = EventCategory.ASSIGNMENT.name,
                customTag = "LabWork",
                dateIso = "2026-04-10"
            )
        )
        val descriptors = FlashInterruptionEngine.discoverTargets(events, emptyList())
        val keys = descriptors.map { it.targetKey }.toSet()
        assertTrue(FlashInterruptionEngine.GLOBAL_KEY in keys)
        assertTrue(FlashInterruptionEngine.UNPLANNED_KEY in keys)
        assertTrue(FlashInterruptionEngine.targetKeyForCategory(EventCategory.ASSIGNMENT) in keys)
        assertTrue(FlashInterruptionEngine.targetKeyForFreestyle(FreestyleActivityType.DOOMSCROLLING) in keys)
        assertTrue(FlashInterruptionEngine.targetKeyForCustom("LabWork") in keys)
    }

    @Test
    fun formatDurationLabelFormatsSecondsAndMinutesCleanly() {
        assertEquals("5s", FlashInterruptionEngine.formatDurationLabel(5))
        assertEquals("45s", FlashInterruptionEngine.formatDurationLabel(45))
        assertEquals("1m", FlashInterruptionEngine.formatDurationLabel(60))
        assertEquals("1m 30s", FlashInterruptionEngine.formatDurationLabel(90))
    }
}

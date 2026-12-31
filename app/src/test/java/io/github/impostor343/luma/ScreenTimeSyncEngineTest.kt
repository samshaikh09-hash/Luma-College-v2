package io.github.impostor343.luma

import io.github.impostor343.luma.data.db.FreestyleLogEntity
import io.github.impostor343.luma.data.db.ManualScreenTimeEntity
import io.github.impostor343.luma.data.model.FreestyleActivityType
import io.github.impostor343.luma.domain.FreestyleAppCodec
import io.github.impostor343.luma.domain.FreestyleAppTrackingPolicy
import io.github.impostor343.luma.domain.FreestyleSplitInput
import io.github.impostor343.luma.domain.FreestyleTimelinePlanner
import io.github.impostor343.luma.domain.ScreenTimeSourceFilter
import io.github.impostor343.luma.domain.ScreenTimeSuggestionSeverity
import io.github.impostor343.luma.domain.ScreenTimeSyncEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class ScreenTimeSyncEngineTest {

    @Test
    fun policyOnlyAllowsDoomscrollingDidNothingAndCustom() {
        assertTrue(FreestyleAppTrackingPolicy.supportsApps(FreestyleActivityType.DOOMSCROLLING))
        assertTrue(FreestyleAppTrackingPolicy.supportsApps(FreestyleActivityType.DID_NOTHING))
        assertTrue(FreestyleAppTrackingPolicy.supportsApps(FreestyleActivityType.CUSTOM))

        FreestyleActivityType.entries
            .filterNot { it in FreestyleAppTrackingPolicy.ALLOWED_TYPES }
            .forEach { disallowed ->
                assertFalse(
                    "Expected ${disallowed.name} to disallow app tracking",
                    FreestyleAppTrackingPolicy.supportsApps(disallowed)
                )
            }
    }

    @Test
    fun autoDistributePreservesExactTotalMinutesWithRemainder() {
        val allocs = FreestyleAppCodec.autoDistribute(listOf("Instagram", "YouTube", "Reddit"), 50)
        assertEquals(3, allocs.size)
        assertEquals(50, allocs.sumOf { it.minutes })
        assertEquals(17, allocs[0].minutes)
        assertEquals(17, allocs[1].minutes)
        assertEquals(16, allocs[2].minutes)
    }

    @Test
    fun sanitizeStripsAppsFromDisallowedCategories() {
        val kept = FreestyleAppCodec.sanitizeForCategory(
            FreestyleActivityType.DOOMSCROLLING,
            "instagram, youtube",
            40
        )
        assertEquals("Instagram:20,YouTube:20", kept)

        val stripped = FreestyleAppCodec.sanitizeForCategory(
            FreestyleActivityType.LEARNING,
            "Instagram:20,YouTube:20",
            40
        )
        assertEquals("", stripped)
    }

    @Test
    fun buildSplitLogsSanitizesAppsByCategory() {
        val logs = FreestyleTimelinePlanner.buildSplitLogs(
            splits = listOf(
                FreestyleSplitInput(FreestyleActivityType.DOOMSCROLLING, "Scroll", 30, "Instagram,Reels"),
                FreestyleSplitInput(FreestyleActivityType.MOVIES, "Film", 90, "Netflix:90")
            ),
            nowMs = 1_760_000_000_000L,
            zone = ZoneOffset.UTC
        )
        assertEquals(2, logs.size)
        assertEquals("Instagram:15,Reels:15", logs[0].appsCsv)
        assertEquals("", logs[1].appsCsv)
    }

    @Test
    fun buildSummaryCombinesFreestyleAndManualAndDetectsLimitsAndUntagged() {
        val today = "2026-12-20"
        val fsLogs = listOf(
            FreestyleLogEntity(
                id = "f1",
                activityType = FreestyleActivityType.DOOMSCROLLING.name,
                title = "Night scroll",
                startedAt = 1_766_260_800_000L, // fixed UTC timestamp
                endedAt = 1_766_260_800_000L + 40 * 60_000L,
                durationMinutes = 40,
                dateIso = today,
                appsCsv = "Instagram:25,YouTube:15"
            ),
            FreestyleLogEntity(
                id = "f2",
                activityType = FreestyleActivityType.DID_NOTHING.name,
                title = "Staring at phone",
                startedAt = 1_766_264_400_000L,
                endedAt = 1_766_264_400_000L + 20 * 60_000L,
                durationMinutes = 20,
                dateIso = today,
                appsCsv = ""
            ),
            // Disallowed category must never contribute even if stale CSV exists
            FreestyleLogEntity(
                id = "f3",
                activityType = FreestyleActivityType.LEARNING.name,
                title = "Kotlin study",
                startedAt = 1_766_250_000_000L,
                endedAt = 1_766_250_000_000L + 60 * 60_000L,
                durationMinutes = 60,
                dateIso = today,
                appsCsv = "Chrome:60"
            )
        )
        val manual = listOf(
            ManualScreenTimeEntity(
                id = "m1",
                dateIso = today,
                appName = "Instagram",
                category = FreestyleActivityType.CUSTOM.name,
                minutes = 20
            )
        )

        val summary = ScreenTimeSyncEngine.buildSummary(
            periodDates = listOf(today),
            todayIso = today,
            freestyleLogs = fsLogs,
            manualEntries = manual,
            dailyGoalMinutes = 50,
            appLimits = mapOf("Instagram" to 30),
            sourceFilter = ScreenTimeSourceFilter.ALL,
            zone = ZoneOffset.UTC
        )

        assertEquals(60, summary.totalMinutes)
        assertEquals(40, summary.freestyleMinutes)
        assertEquals(20, summary.manualMinutes)
        assertEquals(20, summary.untaggedEligibleMinutes)
        assertEquals(1, summary.untaggedLogs.size)

        val ig = summary.appStats.first { it.appName == "Instagram" }
        assertEquals(45, ig.totalMinutes)
        assertEquals(25, ig.freestyleMinutes)
        assertEquals(20, ig.manualMinutes)
        assertTrue(ig.isOverLimit)
        assertEquals(15, ig.overLimitByMinutes)

        assertTrue(summary.suggestions.any { it.severity == ScreenTimeSuggestionSeverity.WARNING })
        assertTrue(summary.suggestions.any { it.title.contains("Tag apps") })
        assertEquals(0, summary.underGoalStreakDays)

        val manualOnly = ScreenTimeSyncEngine.buildSummary(
            periodDates = listOf(today),
            todayIso = today,
            freestyleLogs = fsLogs,
            manualEntries = manual,
            dailyGoalMinutes = 50,
            sourceFilter = ScreenTimeSourceFilter.MANUAL,
            zone = ZoneOffset.UTC
        )
        assertEquals(1, manualOnly.records.size)
        assertEquals("Instagram", manualOnly.records.first().appName)
    }

    @Test
    fun parseHandlesDuplicateAppsAndBareNames() {
        val parsed = FreestyleAppCodec.parse("instagram, YouTube, Instagram", 31)
        assertEquals(2, parsed.size)
        assertEquals(31, parsed.sumOf { it.minutes })
    }
}

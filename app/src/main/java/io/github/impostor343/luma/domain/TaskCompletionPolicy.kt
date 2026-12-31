package io.github.impostor343.luma.domain

import io.github.impostor343.luma.data.db.CalendarEventEntity
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Single source of truth for task completion modes, elapsed duration calculation,
 * and proportional vs full point awarding across all task categories.
 *
 * Pure Kotlin — zero Android dependencies.
 */
object TaskCompletionPolicy {
    /** Finished successfully (full points even if finished before scheduled end). */
    const val MODE_FULL = "FULL"

    /** Stopped early due to tiredness, incomplete work, or skipping remaining time (proportional points). */
    const val MODE_PARTIAL = "PARTIAL"

    fun normalizeMode(raw: String?): String =
        if (raw.equals(MODE_PARTIAL, ignoreCase = true)) MODE_PARTIAL else MODE_FULL

    /** Scheduled duration in minutes, falling back to [defaultMinutes] when missing or invalid. */
    fun scheduledDurationMinutes(
        startMinutes: Int?,
        endMinutes: Int?,
        defaultMinutes: Int = 60
    ): Int {
        if (startMinutes != null && endMinutes != null && endMinutes > startMinutes) {
            return (endMinutes - startMinutes).coerceAtLeast(1)
        }
        return defaultMinutes.coerceAtLeast(1)
    }

    /**
     * Auto-calculates elapsed duration in minutes from the task's recorded/scheduled start time
     * to [currentTimeMinutes], never returning less than 1 minute.
     */
    fun calculateDefaultActualDuration(
        actualStartMinutes: Int?,
        scheduledStartMinutes: Int?,
        scheduledEndMinutes: Int?,
        currentTimeMinutes: Int,
        defaultMinutes: Int = 60
    ): Int {
        val effectiveStart = actualStartMinutes ?: scheduledStartMinutes
        if (effectiveStart != null && currentTimeMinutes > effectiveStart) {
            return (currentTimeMinutes - effectiveStart).coerceIn(1, 24 * 60)
        }
        return scheduledDurationMinutes(scheduledStartMinutes, scheduledEndMinutes, defaultMinutes)
    }

    /** True when the recorded/entered [actualDurationMinutes] is shorter than [scheduledDurationMinutes]. */
    fun isFinishedEarly(
        actualDurationMinutes: Int,
        scheduledDurationMinutes: Int
    ): Boolean = scheduledDurationMinutes > 0 && actualDurationMinutes < scheduledDurationMinutes

    /**
     * Computes awarded points for a completed task according to [completionMode]:
     * - [MODE_FULL]: full available task points ([maxPoints]) even when finished early.
     * - [MODE_PARTIAL]: proportional points = maxPoints * (actualDuration / scheduledDuration),
     *   clamped to [0, maxPoints] when maxPoints >= 0.
     *
     * Example: scheduled 60m, max 10 pts, actual 30m, PARTIAL -> 5.0 pts.
     */
    fun computeAwardedPoints(
        maxPoints: Double,
        scheduledDurationMinutes: Int,
        actualDurationMinutes: Int,
        completionMode: String
    ): Double {
        if (normalizeMode(completionMode) == MODE_FULL) return maxPoints
        val safeScheduled = scheduledDurationMinutes.coerceAtLeast(1).toDouble()
        val safeActual = actualDurationMinutes.coerceAtLeast(0).toDouble()
        val ratio = (safeActual / safeScheduled).coerceIn(0.0, 1.0)
        return maxPoints * ratio
    }

    /** Effective actual duration for an already-completed [event], honoring explicit override first. */
    fun resolveEventActualDuration(
        event: CalendarEventEntity,
        plannedStart: Int,
        plannedEnd: Int
    ): Int {
        val explicit = event.actualDurationMinutes
        if (explicit != null && explicit > 0) return explicit
        val aStart = event.actualStartTimeMinutes
        val aEnd = event.actualEndTimeMinutes
        if (aStart != null && aEnd != null && aEnd > aStart) {
            return (aEnd - aStart).coerceAtLeast(1)
        }
        return (plannedEnd - plannedStart).coerceAtLeast(1)
    }

    /** Formats a point value cleanly without trailing ".0" (e.g., 10 -> "10", 5.5 -> "5.5"). */
    fun formatPoints(points: Double): String {
        val rounded1 = (points * 10.0).roundToInt() / 10.0
        val asInt = rounded1.roundToInt()
        return if (kotlin.math.abs(rounded1 - asInt.toDouble()) < 0.05) {
            asInt.toString()
        } else {
            String.format(java.util.Locale.US, "%.1f", rounded1)
        }
    }

    /**
     * Resolves an interval [start, end) against an existing occupied minute bitmask.
     * Returns contiguous uncovered sub-intervals so overlapping tasks/logs never double-count.
     */
    fun subtractOccupiedMinutes(
        start: Int,
        end: Int,
        occupied: BooleanArray
    ): List<Pair<Int, Int>> {
        val lo = max(0, start)
        val hi = min(occupied.size, end)
        if (hi <= lo) return emptyList()
        val out = mutableListOf<Pair<Int, Int>>()
        var runStart = -1
        for (m in lo until hi) {
            if (!occupied[m]) {
                if (runStart < 0) runStart = m
            } else if (runStart >= 0) {
                out += runStart to m
                runStart = -1
            }
        }
        if (runStart >= 0) out += runStart to hi
        return out
    }

    fun markOccupied(start: Int, end: Int, occupied: BooleanArray) {
        val lo = max(0, start)
        val hi = min(occupied.size, end)
        for (m in lo until hi) occupied[m] = true
    }
}

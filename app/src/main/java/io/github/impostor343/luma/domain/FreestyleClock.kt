package io.github.impostor343.luma.domain

import io.github.impostor343.luma.data.db.FreestyleLogEntity
import io.github.impostor343.luma.data.model.FreestyleActivityType
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/**
 * Freestyle clock. START begins it (or resumes it), PAUSE freezes it, STOP ends it and records it.
 * Paused time does not count. Checkpointing after a notification/check-in log advances
 * [sessionStartMs] to the log entry timestamp so Freestyle continues seamlessly without duplicating time.
 */
data class FreestyleClock(
    /** Wall-clock time of the start of the active unlogged Freestyle segment. 0 means no session. */
    val sessionStartMs: Long = 0L,
    /** Running time collected before the current run. */
    val accumulatedMs: Long = 0L,
    /** Wall-clock time the current run began. 0 means paused or stopped. */
    val runningSinceMs: Long = 0L
) {
    val isActive: Boolean get() = sessionStartMs != 0L
    val isRunning: Boolean get() = runningSinceMs != 0L

    /** Active time so far, without paused gaps. */
    fun elapsedMs(nowMs: Long): Long =
        accumulatedMs + if (isRunning) (nowMs - runningSinceMs).coerceAtLeast(0L) else 0L

    /** Active elapsed minutes so far, rounded down (0+). */
    fun elapsedMinutes(nowMs: Long): Int =
        (elapsedMs(nowMs) / 60_000L).toInt().coerceAtLeast(0)

    fun startOrResume(nowMs: Long): FreestyleClock = when {
        !isActive -> FreestyleClock(sessionStartMs = nowMs, accumulatedMs = 0L, runningSinceMs = nowMs)
        !isRunning -> copy(runningSinceMs = nowMs)
        else -> this
    }

    fun pauseAt(nowMs: Long): FreestyleClock =
        if (isRunning) copy(accumulatedMs = elapsedMs(nowMs), runningSinceMs = 0L) else this

    /**
     * Advances the active session start to [nowMs] after recording check-in entries up to [nowMs].
     * Preserves whether Freestyle was running or paused so tracking continues cleanly from [nowMs]
     * without re-recording previously logged minutes when stopped later.
     */
    fun checkpointAt(nowMs: Long): FreestyleClock = when {
        !isActive -> FreestyleClock()
        isRunning -> FreestyleClock(sessionStartMs = nowMs, accumulatedMs = 0L, runningSinceMs = nowMs)
        else -> FreestyleClock(sessionStartMs = nowMs, accumulatedMs = 0L, runningSinceMs = 0L)
    }
}

data class FreestyleSplitInput(
    val activityType: FreestyleActivityType,
    val title: String,
    val minutes: Int,
    val appsCsv: String = ""
)

object FreestyleTimelinePlanner {

    /**
     * Builds sequential [FreestyleLogEntity] rows ending at [nowMs] (for check-in / manual logs)
     * or starting at [sessionStartMs] bounded by [nowMs] (for stopping an active session).
     */
    fun buildSplitLogs(
        splits: List<FreestyleSplitInput>,
        nowMs: Long,
        sessionStartMs: Long = 0L,
        anchorAtSessionStart: Boolean = false,
        notes: String = "",
        zone: ZoneId = LumaTime.zone(),
        idGenerator: () -> String = { "free_${UUID.randomUUID().toString().take(8)}" }
    ): List<FreestyleLogEntity> {
        val valid = splits.filter { it.minutes > 0 }
        if (valid.isEmpty()) return emptyList()
        val totalMs = valid.sumOf { it.minutes.coerceAtLeast(1).toLong() } * 60_000L
        var cursor = if (anchorAtSessionStart && sessionStartMs > 0L) {
            minOf(sessionStartMs, nowMs - totalMs)
        } else {
            nowMs - totalMs
        }
        return valid.map { split ->
            val mins = split.minutes.coerceAtLeast(1)
            val start = cursor
            val end = start + mins * 60_000L
            cursor = end
            val dateIso = Instant.ofEpochMilli(start).atZone(zone).toLocalDate().toString()
            FreestyleLogEntity(
                id = idGenerator(),
                activityType = split.activityType.name,
                title = split.title.ifBlank { split.activityType.label },
                notes = notes,
                startedAt = start,
                endedAt = end,
                durationMinutes = mins,
                dateIso = dateIso,
                appsCsv = FreestyleAppCodec.sanitizeForCategory(split.activityType, split.appsCsv, mins)
            )
        }
    }

    fun formatElapsedShort(elapsedMs: Long): String {
        val totalMin = (elapsedMs / 60_000L).toInt().coerceAtLeast(0)
        val hours = totalMin / 60
        val mins = totalMin % 60
        return when {
            hours > 0 && mins > 0 -> "${hours}h ${mins}m"
            hours > 0 -> "${hours}h"
            totalMin > 0 -> "${totalMin}m"
            else -> "<1m"
        }
    }
}

object FreestyleAppTrackingPolicy {
    val eligibleCategories: Set<FreestyleActivityType> = setOf(
        FreestyleActivityType.DOOMSCROLLING,
        FreestyleActivityType.DID_NOTHING,
        FreestyleActivityType.CUSTOM
    )

    fun supportsApps(type: FreestyleActivityType): Boolean = type in eligibleCategories

    fun supportsApps(rawCategory: String): Boolean =
        runCatching { FreestyleActivityType.valueOf(rawCategory.trim().uppercase()) }
            .getOrNull()
            ?.let(::supportsApps) == true

    fun normalizeEligibleCategory(raw: String): FreestyleActivityType =
        runCatching { FreestyleActivityType.valueOf(raw.trim().uppercase()) }
            .getOrNull()
            ?.takeIf { it in eligibleCategories }
            ?: FreestyleActivityType.CUSTOM
}

object FreestyleAppCodec {
    fun normalizeAppName(raw: String): String =
        raw.trim().replace(Regex("\\s+"), " ").take(48)

    fun fromUserText(raw: String, @Suppress("UNUSED_PARAMETER") totalMinutes: Int): String =
        raw.split(',', ';', '\n')
            .mapNotNull { token ->
                val cleaned = token.substringBefore(':').trim()
                normalizeAppName(cleaned).takeIf { it.isNotEmpty() }
            }
            .distinctBy { it.lowercase() }
            .joinToString(", ")

    fun sanitizeForCategory(
        activityType: FreestyleActivityType,
        appsCsv: String,
        totalMinutes: Int
    ): String = if (FreestyleAppTrackingPolicy.supportsApps(activityType)) {
        fromUserText(appsCsv, totalMinutes)
    } else {
        ""
    }

    fun sanitizeForCategory(
        activityType: String,
        appsCsv: String,
        totalMinutes: Int
    ): String = if (FreestyleAppTrackingPolicy.supportsApps(activityType)) {
        fromUserText(appsCsv, totalMinutes)
    } else {
        ""
    }
}

package io.github.impostor343.luma.domain

import io.github.impostor343.luma.data.db.FreestyleLogEntity
import io.github.impostor343.luma.data.db.ManualScreenTimeEntity
import io.github.impostor343.luma.data.model.FreestyleActivityType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

/**
 * Single source of truth for Freestyle ↔ Screen Time synchronization.
 *
 * App tracking inside Freestyle is strictly restricted to:
 * - [FreestyleActivityType.DOOMSCROLLING]
 * - [FreestyleActivityType.DID_NOTHING]
 * - [FreestyleActivityType.CUSTOM]
 *
 * Screen time is never duplicated into a shadow table: auto-synced entries are
 * computed directly from `freestyle_logs` (`appsCsv`) and combined with
 * `manual_screen_time_entries`. Editing or deleting a Freestyle log updates
 * Screen Time immediately with zero drift or inconsistencies.
 */
object FreestyleAppTrackingPolicy {
    val ALLOWED_TYPES: Set<FreestyleActivityType> = linkedSetOf(
        FreestyleActivityType.DOOMSCROLLING,
        FreestyleActivityType.DID_NOTHING,
        FreestyleActivityType.CUSTOM
    )

    val ALLOWED_ORDERED: List<FreestyleActivityType> = listOf(
        FreestyleActivityType.DOOMSCROLLING,
        FreestyleActivityType.DID_NOTHING,
        FreestyleActivityType.CUSTOM
    )

    fun supportsApps(type: FreestyleActivityType): Boolean = type in ALLOWED_TYPES

    fun supportsApps(activityTypeName: String): Boolean {
        val parsed = FreestyleActivityType.entries.firstOrNull { it.name == activityTypeName }
            ?: return false
        return supportsApps(parsed)
    }

    fun normalizeEligibleCategory(activityTypeName: String): FreestyleActivityType {
        val parsed = FreestyleActivityType.entries.firstOrNull { it.name == activityTypeName }
        return if (parsed != null && supportsApps(parsed)) parsed else FreestyleActivityType.DOOMSCROLLING
    }

    val DEFAULT_TRACKED_APPS: List<String> = listOf(
        "Instagram",
        "YouTube",
        "Reels",
        "Shorts",
        "X / Twitter",
        "Reddit",
        "WhatsApp",
        "Snapchat",
        "Chrome",
        "Games",
        "Netflix"
    )
}

data class AppMinuteAllocation(
    val appName: String,
    val minutes: Int
)

/**
 * Serializes/deserializes `appsCsv` inside `freestyle_logs`.
 * Format: `"Instagram:25,YouTube:15"` (or legacy/quick bare `"Instagram,YouTube"`).
 */
object FreestyleAppCodec {

    private val canonicalNames: Map<String, String> =
        FreestyleAppTrackingPolicy.DEFAULT_TRACKED_APPS.associateBy { it.lowercase() }

    fun normalizeAppName(raw: String): String {
        val cleaned = raw
            .replace(',', ' ')
            .replace(':', ' ')
            .trim()
            .replace(Regex("\\s+"), " ")
            .take(32)
        if (cleaned.isEmpty()) return ""
        return canonicalNames[cleaned.lowercase()]
            ?: cleaned.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
    }

    fun parse(appsCsv: String, totalMinutes: Int = 0): List<AppMinuteAllocation> {
        if (appsCsv.isBlank()) return emptyList()
        val parsed = linkedMapOf<String, Int?>()
        for (token in appsCsv.split(',')) {
            val trimmed = token.trim()
            if (trimmed.isEmpty()) continue
            val colonIdx = trimmed.lastIndexOf(':')
            val rawName = if (colonIdx > 0) trimmed.substring(0, colonIdx) else trimmed
            val rawMins = if (colonIdx > 0) trimmed.substring(colonIdx + 1).trim().toIntOrNull() else null
            val name = normalizeAppName(rawName)
            if (name.isEmpty()) continue
            val key = name.lowercase()
            val prev = parsed[key]
            val existingMins = prev ?: 0
            val nextMins = if (rawMins != null && rawMins > 0) existingMins + rawMins else prev
            // Keep canonical casing of first occurrence
            if (key !in parsed) {
                parsed[key] = rawMins?.takeIf { it > 0 }
            } else if (nextMins != null) {
                parsed[key] = nextMins
            }
        }
        if (parsed.isEmpty()) return emptyList()

        // Preserve original canonical casing from first split pass
        val displayNames = linkedMapOf<String, String>()
        for (token in appsCsv.split(',')) {
            val trimmed = token.trim()
            if (trimmed.isEmpty()) continue
            val colonIdx = trimmed.lastIndexOf(':')
            val rawName = if (colonIdx > 0) trimmed.substring(0, colonIdx) else trimmed
            val name = normalizeAppName(rawName)
            if (name.isNotEmpty() && name.lowercase() !in displayNames) {
                displayNames[name.lowercase()] = name
            }
        }

        val allExplicit = parsed.values.all { it != null && it > 0 }
        if (allExplicit) {
            return parsed.entries.map { (k, v) ->
                AppMinuteAllocation(displayNames[k] ?: k, (v ?: 0).coerceAtLeast(0))
            }.filter { it.minutes > 0 }
        }

        // Mix of bare names and explicit numbers: auto-distribute remaining minutes evenly.
        val safeTotal = totalMinutes.coerceAtLeast(0)
        val explicitSum = parsed.values.filterNotNull().sum()
        val bareKeys = parsed.entries.filter { it.value == null }.map { it.key }
        if (safeTotal <= 0) {
            return parsed.entries.map { (k, v) ->
                AppMinuteAllocation(displayNames[k] ?: k, (v ?: 0).coerceAtLeast(0))
            }
        }
        if (bareKeys.isNotEmpty()) {
            val remaining = (safeTotal - explicitSum).coerceAtLeast(0)
            val base = remaining / bareKeys.size
            val rem = remaining % bareKeys.size
            var idx = 0
            return parsed.entries.map { (k, v) ->
                val mins = if (v != null) {
                    v.coerceAtLeast(0)
                } else {
                    val share = base + if (idx < rem) 1 else 0
                    idx++
                    share
                }
                AppMinuteAllocation(displayNames[k] ?: k, mins)
            }
        }
        return parsed.entries.map { (k, v) ->
            AppMinuteAllocation(displayNames[k] ?: k, (v ?: 0).coerceAtLeast(0))
        }
    }

    fun encode(allocations: List<AppMinuteAllocation>): String {
        val merged = linkedMapOf<String, AppMinuteAllocation>()
        for (item in allocations) {
            val name = normalizeAppName(item.appName)
            if (name.isEmpty()) continue
            val key = name.lowercase()
            val prev = merged[key]
            val mins = item.minutes.coerceAtLeast(0)
            merged[key] = if (prev == null) {
                AppMinuteAllocation(name, mins)
            } else {
                prev.copy(minutes = prev.minutes + mins)
            }
        }
        if (merged.isEmpty()) return ""
        return merged.values.joinToString(",") {
            if (it.minutes > 0) "${it.appName}:${it.minutes}" else it.appName
        }
    }

    /** Distributes [totalMinutes] across [appNames] so the sum strictly equals [totalMinutes]. */
    fun autoDistribute(appNames: List<String>, totalMinutes: Int): List<AppMinuteAllocation> {
        val unique = linkedMapOf<String, String>()
        for (raw in appNames) {
            val name = normalizeAppName(raw)
            if (name.isNotEmpty() && name.lowercase() !in unique) {
                unique[name.lowercase()] = name
            }
        }
        val names = unique.values.toList()
        if (names.isEmpty()) return emptyList()
        val safeTotal = totalMinutes.coerceAtLeast(0)
        val base = safeTotal / names.size
        val rem = safeTotal % names.size
        return names.mapIndexed { idx, name ->
            AppMinuteAllocation(name, base + if (idx < rem) 1 else 0)
        }
    }

    fun toggleApp(appsCsv: String, appName: String, totalMinutes: Int): String {
        val normalized = normalizeAppName(appName)
        if (normalized.isEmpty()) return appsCsv
        val current = parse(appsCsv, totalMinutes)
        val exists = current.any { it.appName.equals(normalized, ignoreCase = true) }
        val updatedNames = if (exists) {
            current.filterNot { it.appName.equals(normalized, ignoreCase = true) }.map { it.appName }
        } else {
            current.map { it.appName } + normalized
        }
        return if (updatedNames.isEmpty()) "" else encode(autoDistribute(updatedNames, totalMinutes))
    }

    fun updateAppMinutes(appsCsv: String, appName: String, minutes: Int, totalMinutes: Int = 0): String {
        val normalized = normalizeAppName(appName)
        if (normalized.isEmpty()) return appsCsv
        val current = parse(appsCsv, totalMinutes).toMutableList()
        val idx = current.indexOfFirst { it.appName.equals(normalized, ignoreCase = true) }
        val safeMins = minutes.coerceAtLeast(0)
        if (idx >= 0) {
            current[idx] = current[idx].copy(minutes = safeMins)
        } else {
            current += AppMinuteAllocation(normalized, safeMins)
        }
        return encode(current)
    }

    fun appNames(appsCsv: String): List<String> =
        parse(appsCsv, 0).map { it.appName }

    fun allocationSum(appsCsv: String, totalMinutes: Int): Int =
        parse(appsCsv, totalMinutes).sumOf { it.minutes }

    /**
     * Enforces the strict category rule: non-eligible Freestyle categories can NEVER
     * retain tagged apps, preventing stale or leaked screen time.
     */
    fun sanitizeForCategory(type: FreestyleActivityType, appsCsv: String, totalMinutes: Int): String {
        if (!FreestyleAppTrackingPolicy.supportsApps(type)) return ""
        return encode(parse(appsCsv, totalMinutes))
    }

    fun sanitizeForCategory(activityTypeName: String, appsCsv: String, totalMinutes: Int): String {
        if (!FreestyleAppTrackingPolicy.supportsApps(activityTypeName)) return ""
        return encode(parse(appsCsv, totalMinutes))
    }

    /** Formats a comma-separated user text input (e.g. from FlashOverlayService) into `appsCsv`. */
    fun fromUserText(rawText: String, totalMinutes: Int): String {
        val names = rawText.split(',', ';', '\n').map { it.trim() }.filter { it.isNotEmpty() }
        return encode(autoDistribute(names, totalMinutes))
    }
}

enum class ScreenTimeSource(val label: String) {
    FREESTYLE("Freestyle"),
    MANUAL("Manual")
}

enum class ScreenTimeSourceFilter(val label: String) {
    ALL("All"),
    FREESTYLE("Freestyle"),
    MANUAL("Manual")
}

enum class ScreenTimePeriod(val label: String, val days: Int) {
    TODAY("Today", 1),
    WEEK("7 Days", 7),
    MONTH("30 Days", 30)
}

enum class ScreenTimeSuggestionSeverity {
    INFO,
    TIP,
    WARNING,
    POSITIVE
}

data class ScreenTimeRecord(
    val id: String,
    val source: ScreenTimeSource,
    val sourceRecordId: String,
    val dateIso: String,
    val appName: String,
    val category: FreestyleActivityType,
    val minutes: Int,
    val title: String,
    val notes: String,
    val timestampMs: Long,
    val hourOfDay: Int?
)

data class AppScreenTimeStat(
    val appName: String,
    val totalMinutes: Int,
    val freestyleMinutes: Int,
    val manualMinutes: Int,
    val sessionsCount: Int,
    val dailyLimitMinutes: Int?,
    val isOverLimit: Boolean,
    val overLimitByMinutes: Int,
    val peakHourLabel: String?
)

data class CategoryScreenTimeStat(
    val category: FreestyleActivityType,
    val totalMinutes: Int,
    val freestyleMinutes: Int,
    val manualMinutes: Int
)

data class DailyScreenTimeTrendPoint(
    val dateIso: String,
    val dayShortLabel: String,
    val freestyleMinutes: Int,
    val manualMinutes: Int
) {
    val totalMinutes: Int get() = freestyleMinutes + manualMinutes
}

data class ScreenTimeSuggestion(
    val title: String,
    val detail: String,
    val actionHint: String,
    val severity: ScreenTimeSuggestionSeverity
)

data class ScreenTimeSummary(
    val periodDates: List<String>,
    val totalMinutes: Int,
    val freestyleMinutes: Int,
    val manualMinutes: Int,
    val averagePerDayMinutes: Int,
    val dailyGoalMinutes: Int,
    val underGoalStreakDays: Int,
    val untaggedEligibleMinutes: Int,
    val untaggedLogs: List<FreestyleLogEntity>,
    val appStats: List<AppScreenTimeStat>,
    val categoryStats: List<CategoryScreenTimeStat>,
    val records: List<ScreenTimeRecord>,
    val last7DaysTrend: List<DailyScreenTimeTrendPoint>,
    val suggestions: List<ScreenTimeSuggestion>,
    val recentTrackedApps: List<String>
)

object ScreenTimeSyncEngine {

    fun formatDuration(minutes: Int): String {
        val safe = minutes.coerceAtLeast(0)
        val h = safe / 60
        val m = safe % 60
        return when {
            h > 0 && m > 0 -> "${h}h ${m}m"
            h > 0 -> "${h}h"
            else -> "${m}m"
        }
    }

    fun formatHourLabel(hour: Int): String {
        val h = ((hour % 24) + 24) % 24
        val amPm = if (h < 12) "AM" else "PM"
        val display = when (h % 12) {
            0 -> 12
            else -> h % 12
        }
        return "$display $amPm"
    }

    fun periodDates(todayIso: String, period: ScreenTimePeriod): List<String> {
        val today = runCatching { LocalDate.parse(todayIso) }.getOrElse { LocalDate.now() }
        return (period.days - 1 downTo 0).map { today.minusDays(it.toLong()).toString() }
    }

    fun buildSummary(
        periodDates: List<String>,
        todayIso: String,
        freestyleLogs: List<FreestyleLogEntity>,
        manualEntries: List<ManualScreenTimeEntity>,
        dailyGoalMinutes: Int = 120,
        appLimits: Map<String, Int> = emptyMap(),
        sourceFilter: ScreenTimeSourceFilter = ScreenTimeSourceFilter.ALL,
        zone: ZoneId = LumaTime.zone()
    ): ScreenTimeSummary {
        val safeGoal = dailyGoalMinutes.coerceIn(15, 720)
        val dateSet = periodDates.toSet()
        val normalizedLimits = appLimits.entries.associate { (k, v) -> k.trim().lowercase() to v }

        val allFreestyleRecords = mutableListOf<ScreenTimeRecord>()
        val untaggedLogs = mutableListOf<FreestyleLogEntity>()
        val recentAppsSet = linkedMapOf<String, Long>()

        for (log in freestyleLogs) {
            if (!FreestyleAppTrackingPolicy.supportsApps(log.activityType)) continue
            val cat = FreestyleAppTrackingPolicy.normalizeEligibleCategory(log.activityType)
            val allocations = FreestyleAppCodec.parse(log.appsCsv, log.durationMinutes)
                .filter { it.minutes > 0 }

            for (alloc in allocations) {
                val key = alloc.appName
                val prevTs = recentAppsSet[key] ?: 0L
                if (log.endedAt > prevTs) recentAppsSet[key] = log.endedAt
            }

            if (log.dateIso !in dateSet) continue

            if (allocations.isEmpty()) {
                untaggedLogs += log
                continue
            }

            val hour = runCatching {
                Instant.ofEpochMilli(log.startedAt).atZone(zone).hour
            }.getOrNull()

            allocations.forEachIndexed { idx, alloc ->
                allFreestyleRecords += ScreenTimeRecord(
                    id = "fs_${log.id}_$idx",
                    source = ScreenTimeSource.FREESTYLE,
                    sourceRecordId = log.id,
                    dateIso = log.dateIso,
                    appName = alloc.appName,
                    category = cat,
                    minutes = alloc.minutes,
                    title = log.title.ifBlank { cat.label },
                    notes = log.notes,
                    timestampMs = log.startedAt,
                    hourOfDay = hour
                )
            }
        }

        val allManualRecords = mutableListOf<ScreenTimeRecord>()
        for (entry in manualEntries) {
            val cleanApp = FreestyleAppCodec.normalizeAppName(entry.appName)
            if (cleanApp.isEmpty() || entry.minutes <= 0) continue
            val prevTs = recentAppsSet[cleanApp] ?: 0L
            if (entry.updatedAt > prevTs) recentAppsSet[cleanApp] = entry.updatedAt
            if (entry.dateIso !in dateSet) continue

            val cat = FreestyleAppTrackingPolicy.normalizeEligibleCategory(entry.category)
            allManualRecords += ScreenTimeRecord(
                id = "mn_${entry.id}",
                source = ScreenTimeSource.MANUAL,
                sourceRecordId = entry.id,
                dateIso = entry.dateIso,
                appName = cleanApp,
                category = cat,
                minutes = entry.minutes,
                title = entry.notes.ifBlank { "${cat.label} (manual)" },
                notes = entry.notes,
                timestampMs = entry.updatedAt,
                hourOfDay = null
            )
        }

        val visibleRecords = when (sourceFilter) {
            ScreenTimeSourceFilter.ALL -> allFreestyleRecords + allManualRecords
            ScreenTimeSourceFilter.FREESTYLE -> allFreestyleRecords
            ScreenTimeSourceFilter.MANUAL -> allManualRecords
        }.sortedByDescending { it.timestampMs }

        val freestyleMinutes = allFreestyleRecords.sumOf { it.minutes }
        val manualMinutes = allManualRecords.sumOf { it.minutes }
        val totalMinutes = freestyleMinutes + manualMinutes
        val untaggedEligibleMinutes = untaggedLogs.sumOf { it.durationMinutes.coerceAtLeast(0) }
        val daysCount = periodDates.size.coerceAtLeast(1)
        val averagePerDay = (totalMinutes.toDouble() / daysCount.toDouble()).toInt()

        // Per-app stats over visibleRecords (respecting filter) so UI stays consistent
        val appGroups = visibleRecords.groupBy { it.appName.lowercase() }
        val appStats = appGroups.values.map { list ->
            val displayName = list.first().appName
            val fsMins = list.filter { it.source == ScreenTimeSource.FREESTYLE }.sumOf { it.minutes }
            val mnMins = list.filter { it.source == ScreenTimeSource.MANUAL }.sumOf { it.minutes }
            val sumMins = fsMins + mnMins
            val limit = normalizedLimits[displayName.lowercase()]?.takeIf { it > 0 }
            val effectiveLimit = limit?.times(daysCount)
            val overBy = if (effectiveLimit != null && sumMins > effectiveLimit) sumMins - effectiveLimit else 0
            val peakHour = list.mapNotNull { it.hourOfDay }
                .groupingBy { it }
                .eachCount()
                .maxByOrNull { it.value }
                ?.key
                ?.let(::formatHourLabel)
            AppScreenTimeStat(
                appName = displayName,
                totalMinutes = sumMins,
                freestyleMinutes = fsMins,
                manualMinutes = mnMins,
                sessionsCount = list.size,
                dailyLimitMinutes = limit,
                isOverLimit = overBy > 0,
                overLimitByMinutes = overBy,
                peakHourLabel = peakHour
            )
        }.sortedByDescending { it.totalMinutes }

        val categoryStats = FreestyleAppTrackingPolicy.ALLOWED_ORDERED.map { cat ->
            val catRecords = visibleRecords.filter { it.category == cat }
            CategoryScreenTimeStat(
                category = cat,
                totalMinutes = catRecords.sumOf { it.minutes },
                freestyleMinutes = catRecords.filter { it.source == ScreenTimeSource.FREESTYLE }.sumOf { it.minutes },
                manualMinutes = catRecords.filter { it.source == ScreenTimeSource.MANUAL }.sumOf { it.minutes }
            )
        }

        // Build 7-day trend anchored on todayIso (always uses combined Freestyle + Manual)
        val todayDate = runCatching { LocalDate.parse(todayIso) }.getOrElse { LocalDate.now() }
        val trendDates = (6 downTo 0).map { todayDate.minusDays(it.toLong()) }
        val fsByDate = mutableMapOf<String, Int>()
        val mnByDate = mutableMapOf<String, Int>()
        for (log in freestyleLogs) {
            if (!FreestyleAppTrackingPolicy.supportsApps(log.activityType)) continue
            val allocSum = FreestyleAppCodec.parse(log.appsCsv, log.durationMinutes).sumOf { it.minutes }
            if (allocSum > 0) {
                fsByDate[log.dateIso] = (fsByDate[log.dateIso] ?: 0) + allocSum
            }
        }
        for (entry in manualEntries) {
            if (entry.minutes > 0) {
                mnByDate[entry.dateIso] = (mnByDate[entry.dateIso] ?: 0) + entry.minutes
            }
        }
        val last7DaysTrend = trendDates.map { d ->
            val iso = d.toString()
            DailyScreenTimeTrendPoint(
                dateIso = iso,
                dayShortLabel = d.dayOfWeek.name.take(1) + d.dayOfWeek.name.substring(1, 3).lowercase(),
                freestyleMinutes = fsByDate[iso] ?: 0,
                manualMinutes = mnByDate[iso] ?: 0
            )
        }

        // Under-goal streak walking backwards from today (only counts days with recorded activity OR today <= goal)
        var streak = 0
        for (i in 0 until 30) {
            val iso = todayDate.minusDays(i.toLong()).toString()
            val dayTotal = (fsByDate[iso] ?: 0) + (mnByDate[iso] ?: 0)
            if (dayTotal <= safeGoal) {
                streak++
            } else {
                break
            }
        }

        val suggestions = buildSuggestions(
            daysCount = daysCount,
            totalMinutes = totalMinutes,
            freestyleMinutes = freestyleMinutes,
            manualMinutes = manualMinutes,
            dailyGoalMinutes = safeGoal,
            streakDays = streak,
            untaggedLogs = untaggedLogs,
            untaggedEligibleMinutes = untaggedEligibleMinutes,
            appStats = appStats,
            categoryStats = categoryStats,
            visibleRecords = visibleRecords,
            last7DaysTrend = last7DaysTrend
        )

        val recentTrackedApps = recentAppsSet.entries
            .sortedByDescending { it.value }
            .map { it.key }
            .take(10)

        return ScreenTimeSummary(
            periodDates = periodDates,
            totalMinutes = totalMinutes,
            freestyleMinutes = freestyleMinutes,
            manualMinutes = manualMinutes,
            averagePerDayMinutes = averagePerDay,
            dailyGoalMinutes = safeGoal,
            underGoalStreakDays = streak,
            untaggedEligibleMinutes = untaggedEligibleMinutes,
            untaggedLogs = untaggedLogs.sortedByDescending { it.startedAt },
            appStats = appStats,
            categoryStats = categoryStats,
            records = visibleRecords,
            last7DaysTrend = last7DaysTrend,
            suggestions = suggestions,
            recentTrackedApps = recentTrackedApps
        )
    }

    private fun buildSuggestions(
        daysCount: Int,
        totalMinutes: Int,
        freestyleMinutes: Int,
        manualMinutes: Int,
        dailyGoalMinutes: Int,
        streakDays: Int,
        untaggedLogs: List<FreestyleLogEntity>,
        untaggedEligibleMinutes: Int,
        appStats: List<AppScreenTimeStat>,
        categoryStats: List<CategoryScreenTimeStat>,
        visibleRecords: List<ScreenTimeRecord>,
        last7DaysTrend: List<DailyScreenTimeTrendPoint>
    ): List<ScreenTimeSuggestion> {
        val out = mutableListOf<ScreenTimeSuggestion>()

        // 1. Over-limit app alert (highest priority)
        val worstOver = appStats.filter { it.isOverLimit }.maxByOrNull { it.overLimitByMinutes }
        if (worstOver != null && worstOver.dailyLimitMinutes != null) {
            out += ScreenTimeSuggestion(
                title = "${worstOver.appName} is over your limit",
                detail = "Logged ${formatDuration(worstOver.totalMinutes)} (${formatDuration(worstOver.overLimitByMinutes)} above your ${formatDuration(worstOver.dailyLimitMinutes)}/day limit).",
                actionHint = "Move ${worstOver.appName} off your home screen or add a 15m timer.",
                severity = ScreenTimeSuggestionSeverity.WARNING
            )
        }

        // 2. Untagged eligible Freestyle sessions prompt (improves sync completeness)
        if (untaggedLogs.isNotEmpty() && untaggedEligibleMinutes > 0) {
            val countLabel = if (untaggedLogs.size == 1) "1 session" else "${untaggedLogs.size} sessions"
            out += ScreenTimeSuggestion(
                title = "Tag apps on $countLabel (${formatDuration(untaggedEligibleMinutes)})",
                detail = "You logged Doomscrolling, Did nothing, or Custom time without naming the apps used.",
                actionHint = "Tap + Tag app below to sync those minutes automatically.",
                severity = ScreenTimeSuggestionSeverity.INFO
            )
        }

        // 3. Daily goal overflow
        val periodGoal = dailyGoalMinutes * daysCount
        if (totalMinutes > periodGoal) {
            val over = totalMinutes - periodGoal
            out += ScreenTimeSuggestion(
                title = "Above daily goal by ${formatDuration(over)}",
                detail = "Combined Freestyle (${formatDuration(freestyleMinutes)}) + Manual (${formatDuration(manualMinutes)}) reached ${formatDuration(totalMinutes)} vs ${formatDuration(periodGoal)} goal.",
                actionHint = "Schedule a 20m walk, reading, or Bytewise block before picking up your phone.",
                severity = ScreenTimeSuggestionSeverity.WARNING
            )
        }

        // 4. Peak distraction hour
        val peakHourEntry = visibleRecords
            .filter { it.hourOfDay != null && it.source == ScreenTimeSource.FREESTYLE }
            .groupBy { it.hourOfDay!! }
            .mapValues { (_, list) -> list.sumOf { it.minutes } }
            .maxByOrNull { it.value }
        if (peakHourEntry != null && peakHourEntry.value >= 25) {
            val label = formatHourLabel(peakHourEntry.key)
            out += ScreenTimeSuggestion(
                title = "Peak drift hour: around $label",
                detail = "${formatDuration(peakHourEntry.value)} of Freestyle app time started near $label.",
                actionHint = "Try turning on quiet focus or placing a planned task in that slot.",
                severity = ScreenTimeSuggestionSeverity.TIP
            )
        }

        // 5. Top time-sink weekly projection
        val topApp = appStats.firstOrNull()
        if (topApp != null && topApp.totalMinutes >= 20) {
            val dailyAvg = (topApp.totalMinutes.toDouble() / daysCount.toDouble()).toInt().coerceAtLeast(1)
            val weeklyProjection = dailyAvg * 7
            out += ScreenTimeSuggestion(
                title = "Top time sink: ${topApp.appName}",
                detail = "At ~${formatDuration(dailyAvg)}/day, ${topApp.appName} adds up to ${formatDuration(weeklyProjection)} every week.",
                actionHint = if (topApp.dailyLimitMinutes == null) {
                    "Set a daily limit for ${topApp.appName} to keep it in check."
                } else {
                    "Trim one 15m check per day to reclaim ${formatDuration(15 * 7)} weekly."
                },
                severity = ScreenTimeSuggestionSeverity.TIP
            )
        }

        // 6. Category-specific swap suggestion
        val didNothingMins = categoryStats.firstOrNull { it.category == FreestyleActivityType.DID_NOTHING }?.totalMinutes ?: 0
        val doomMins = categoryStats.firstOrNull { it.category == FreestyleActivityType.DOOMSCROLLING }?.totalMinutes ?: 0
        if (didNothingMins >= 30 && didNothingMins >= doomMins) {
            out += ScreenTimeSuggestion(
                title = "Idle phone time spotted",
                detail = "${formatDuration(didNothingMins)} was spent in Did nothing sessions with apps open.",
                actionHint = "Use a 10m reset break (stretch, water, notebook) instead of passive scrolling.",
                severity = ScreenTimeSuggestionSeverity.TIP
            )
        } else if (doomMins >= 45) {
            out += ScreenTimeSuggestion(
                title = "Break the Doomscrolling loop",
                detail = "${formatDuration(doomMins)} logged as Doomscrolling in this view.",
                actionHint = "Leave your phone charging across the room after your last study block.",
                severity = ScreenTimeSuggestionSeverity.TIP
            )
        }

        // 7. 7-day trend delta
        if (last7DaysTrend.size >= 2) {
            val todayTotal = last7DaysTrend.last().totalMinutes
            val yesterdayTotal = last7DaysTrend[last7DaysTrend.lastIndex - 1].totalMinutes
            if (yesterdayTotal >= 20 && todayTotal > 0) {
                val diff = todayTotal - yesterdayTotal
                if (diff <= -15) {
                    out += ScreenTimeSuggestion(
                        title = "Down ${formatDuration(abs(diff))} vs yesterday",
                        detail = "You're spending noticeably less time in distracting apps today.",
                        actionHint = "Keep your momentum going tonight.",
                        severity = ScreenTimeSuggestionSeverity.POSITIVE
                    )
                }
            }
        }

        // 8. Positive streak feedback
        if (out.none { it.severity == ScreenTimeSuggestionSeverity.WARNING } && totalMinutes <= periodGoal) {
            if (totalMinutes == 0 && untaggedLogs.isEmpty()) {
                out += ScreenTimeSuggestion(
                    title = "Ready to sync automatically",
                    detail = "Log a Freestyle session in Doomscrolling, Did nothing, or Custom and tag the apps you used.",
                    actionHint = "You can also tap + Manual to add app time directly.",
                    severity = ScreenTimeSuggestionSeverity.INFO
                )
            } else {
                val streakNote = if (streakDays >= 2) " ($streakDays-day streak under goal)" else ""
                out += ScreenTimeSuggestion(
                    title = "On track with your goal$streakNote",
                    detail = "${formatDuration(totalMinutes)} logged against your ${formatDuration(periodGoal)} target.",
                    actionHint = "Nice balance — protect your next planned block the same way.",
                    severity = ScreenTimeSuggestionSeverity.POSITIVE
                )
            }
        }

        return out.take(5)
    }
}

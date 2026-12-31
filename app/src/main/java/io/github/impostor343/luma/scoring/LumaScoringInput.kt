package io.github.impostor343.luma.scoring

import io.github.impostor343.luma.data.db.BytewiseCompletionEntity
import io.github.impostor343.luma.data.db.BytewisePlannedLectureEntity
import io.github.impostor343.luma.data.db.CalendarEventEntity
import io.github.impostor343.luma.data.db.FreestyleLogEntity
import io.github.impostor343.luma.data.model.EventCategory
import io.github.impostor343.luma.domain.TaskCompletionPolicy
import io.github.impostor343.luma.sync.BytewisePlansParser
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** One sleep. wakeMs is null while the user is still asleep. */
data class SleepRecord(val startMs: Long, val wakeMs: Long?)

/** Breakdown of one scoring source (earned OR spent/deducted) across a month. */
data class WrapSourceMetric(
    val source: String,
    val points: Double,
    val minutes: Int,
    val daysPresent: Int,
    val isGain: Boolean,
    val sharePercent: Int
)

/** Average performance for one 3-hour daily block across the month. */
data class WrapBlockMetric(
    val blockIndex: Int,
    val label: String,
    val shortLabel: String,
    val avgPercent: Int,
    val daysTracked: Int
)

/** Structured, actionable improvement mission for the Monthly Wrap Action Lab. */
data class WrapImprovementCard(
    val id: String,
    val title: String,
    val category: String,
    val priority: String,
    val metricBadge: String,
    val insight: String,
    val actionPlan: String,
    val recoverablePoints: Int,
    val potentialBoostPercent: Int
)

/** Diagnostic pattern insight surfaced in Monthly Wrap Spotlight & Rhythm chapters. */
data class WrapPatternInsight(
    val id: String,
    val tag: String,
    val title: String,
    val detail: String,
    val metric: String = "",
    val isPositive: Boolean = true
)

/** One month's wrap. */
data class MonthWrap(
    val yearMonth: String,
    val percent: Int?,
    val daysScored: Int,
    /** Points by source for the whole month. */
    val pointsBySource: Map<String, Double>,
    val bestDay: DayScore?,
    val worstDay: DayScore?,
    val daysAtOrAbove70: Int,
    val suggestions: List<String>,
    val previousPercent: Int? = null,
    val dailyScores: List<DayScore> = emptyList(),
    val minutesBySource: Map<String, Int> = emptyMap(),
    val earnedSources: List<WrapSourceMetric> = emptyList(),
    val spentSources: List<WrapSourceMetric> = emptyList(),
    val totalEarnedPoints: Double = 0.0,
    val totalSpentPoints: Double = 0.0,
    val longestStrongStreak: Int = 0,
    val blockBreakdown: List<WrapBlockMetric> = emptyList(),
    val improvementCards: List<WrapImprovementCard> = emptyList(),
    val personaTitle: String = "",
    val personaSubtitle: String = "",
    val narrativeSummary: String = "",
    val weekdayAvgPercent: Int? = null,
    val weekendAvgPercent: Int? = null,
    val firstHalfAvgPercent: Int? = null,
    val secondHalfAvgPercent: Int? = null,
    val blankHours: Int = 0,
    val oversleepHours: Int = 0,
    val wastedHours: Double = 0.0,
    val patternInsights: List<WrapPatternInsight> = emptyList(),
    val strengths: List<String> = emptyList(),
    val watchouts: List<String> = emptyList()
)

/**
 * Interactive category-level points breakdown shared identically by Home, Recap, and Insights.
 * Built directly from [DayScore.pointsBySource] and [DayScore.minutesBySource].
 */
data class PointsCategoryBreakdown(
    val source: String,
    val minutes: Int,
    val points: Double,
    val ratePerHour: Double,
    val isDeduction: Boolean,
    val note: String = ""
)

/**
 * Turns stored records into scoring items. Every value is per hour (see PointRules).
 *
 * Only records that earn points are scored. Event, Reminder and Diary records are stored and shown,
 * but they never count, including for blank hours.
 *
 * Blank hour: a full waking hour with no scored record and no freestyle, Bytewise or planned record.
 * Each blank hour costs PointRules.BLANK_POINTS_PER_HOUR. Hours during sleep are not blank.
 */
object LumaScoringInput {
    private const val DEFAULT_BLOCK_MINUTES = 30
    private const val BYTEWISE_SOURCE = "Bytewise (unplanned)"
    private const val BYTEWISE_MISSED_SOURCE = "Missed Bytewise"
    private const val SKIPPED_SOURCE = "Skipped plan"
    private const val OVERSLEEP_SOURCE = "Oversleep"
    private const val SNOOZE_SOURCE = "Snoozed reminders"
    private const val BLANK_SOURCE = "Blank time"
    private const val HOUR_MS = 3_600_000L

    private val plannedRates: Map<EventCategory, Double> get() = PointRules.planned

    /** True for records that earn points. */
    fun countsForProgress(categoryName: String): Boolean =
        plannedRates.containsKey(EventCategory.fromNameOrDefault(categoryName))

    /** Minutes of the sleep in progress, or null when no sleep is active. */
    fun sleepMinutes(sleeps: List<SleepRecord>, nowMs: Long): Int? {
        val active = sleeps.firstOrNull { it.wakeMs == null } ?: return null
        return ((nowMs - active.startMs) / 60_000L).toInt().coerceAtLeast(0)
    }

    /** Wake-up time for each date: the first wake-up of that day. */
    fun wakeUpTimes(sleeps: List<SleepRecord>, zone: ZoneId): Map<String, Long> {
        val result = mutableMapOf<String, Long>()
        sleeps.mapNotNull { it.wakeMs }.sorted().forEach { wake ->
            val date = Instant.ofEpochMilli(wake).atZone(zone).toLocalDate().toString()
            if (!result.containsKey(date)) result[date] = wake
        }
        return result
    }

    /** Sleep intervals of one day, as [start, end) minutes from midnight. Sleep still running counts up to now. */
    private fun sleepIntervals(
        dateIso: String,
        sleeps: List<SleepRecord>,
        zone: ZoneId,
        nowMs: Long
    ): List<Pair<Int, Int>> {
        val day = LocalDate.parse(dateIso)
        val dayStart = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val dayEnd = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return sleeps.mapNotNull { s ->
            val end = s.wakeMs ?: nowMs
            val from = max(s.startMs, dayStart)
            val to = min(end, dayEnd)
            if (to <= from) {
                null
            } else {
                (((from - dayStart) / 60_000L).toInt()) to (((to - dayStart) / 60_000L).toInt())
            }
        }
    }

    /** Oversleep penalty for each full hour after the 8-hour limit, until the user wakes up. */
    private fun oversleepItems(
        dateIso: String,
        sleeps: List<SleepRecord>,
        nowMs: Long,
        zone: ZoneId
    ): List<ScoreItem> {
        val items = mutableListOf<ScoreItem>()
        val limitMs = LumaScoring.SLEEP_LIMIT_MINUTES * 60_000L
        sleeps.forEach { s ->
            val endMs = s.wakeMs ?: nowMs
            var k = 1L
            while (s.startMs + limitMs + k * HOUR_MS <= endMs) {
                val (date, minute) = localDateAndMinute(s.startMs + limitMs + k * HOUR_MS, zone)
                if (date == dateIso) {
                    items += ScoreItem(
                        minute, minute + 60, PointRules.OVERSLEEP_POINTS_PER_HOUR,
                        OVERSLEEP_SOURCE, appliesWhileAsleep = true
                    )
                }
                k++
            }
        }
        return items
    }

    /**
     * Converts a [DayScore] into sorted interactive category rows (gains first, then deductions).
     * Guarantees Dashboard, Recap, and Insights display identical numbers and explanations.
     */
    fun computePointsBreakdown(dayScore: DayScore?): List<PointsCategoryBreakdown> {
        if (dayScore == null) return emptyList()
        return dayScore.pointsBySource.entries
            .filter { abs(it.value) > 0.001 }
            .map { (source, pts) ->
                val mins = dayScore.minutesBySource[source] ?: 0
                val rate = when {
                    source == SNOOZE_SOURCE -> PointRules.SNOOZE_PENALTY_POINTS
                    source == BYTEWISE_MISSED_SOURCE -> PointRules.BYTEWISE_MISSED_POINTS
                    source == BLANK_SOURCE -> PointRules.BLANK_POINTS_PER_HOUR
                    source == OVERSLEEP_SOURCE -> PointRules.OVERSLEEP_POINTS_PER_HOUR
                    mins > 0 -> pts * 60.0 / mins.toDouble()
                    else -> pts
                }
                val note = when {
                    source.contains("(partial)") -> "Stopped early — proportional points awarded"
                    source.contains("(actual)") -> "Actual timing recorded; full task points awarded"
                    source == BLANK_SOURCE -> "Unlogged waking hour penalty"
                    source == OVERSLEEP_SOURCE -> "Beyond 8-hour sleep cap"
                    source == SNOOZE_SOURCE -> "Flat penalty per snooze"
                    source == BYTEWISE_MISSED_SOURCE -> "Missed planned Bytewise session"
                    source == SKIPPED_SOURCE -> "Missed scheduled task"
                    else -> ""
                }
                PointsCategoryBreakdown(
                    source = source,
                    minutes = mins,
                    points = pts,
                    ratePerHour = rate,
                    isDeduction = pts < 0.0,
                    note = note
                )
            }
            .sortedWith(compareBy<PointsCategoryBreakdown> { it.isDeduction }.thenByDescending { abs(it.points) })
    }

    /** Total earned (positive) points across all sources for [dayScore]. */
    fun totalEarnedPoints(dayScore: DayScore?): Double =
        dayScore?.pointsBySource?.values?.filter { it > 0.0 }?.sum() ?: 0.0

    /** Total deducted (negative, returned as positive magnitude) points for [dayScore]. */
    fun totalDeductedPoints(dayScore: DayScore?): Double =
        dayScore?.pointsBySource?.values?.filter { it < 0.0 }?.sumOf { -it } ?: 0.0

    /** Returns the max available points for a planned task given its category and scheduled duration. */
    fun maxPointsForTask(category: EventCategory, scheduledDurationMinutes: Int): Double {
        val rate = plannedRates[category] ?: return 0.0
        return rate * scheduledDurationMinutes.coerceAtLeast(1) / 60.0
    }

    /** Scores one calendar day from the stored records. Null for future days. */
    fun dayScore(
        dateIso: String,
        todayIso: String,
        nowMinute: Int,
        events: List<CalendarEventEntity>,
        freestyle: List<FreestyleLogEntity>,
        completions: List<BytewiseCompletionEntity>,
        zone: ZoneId,
        sleeps: List<SleepRecord> = emptyList(),
        nowMs: Long = System.currentTimeMillis(),
        plannedLectures: List<BytewisePlannedLectureEntity> = emptyList(),
        heldModuleIds: Set<String> = emptySet(),
        skippedModuleIds: Set<String> = emptySet(),
        heldTopicIds: Set<String> = emptySet(),
        skippedTopicIds: Set<String> = emptySet(),
        dismissedPlanIds: Set<String> = emptySet()
    ): DayScore? {
        val intervals = sleepIntervals(dateIso, sleeps, zone, nowMs)
        val items = itemsFor(
            dateIso = dateIso,
            todayIso = todayIso,
            nowMinute = nowMinute,
            events = events,
            freestyle = freestyle,
            completions = completions,
            zone = zone,
            plannedLectures = plannedLectures,
            heldModuleIds = heldModuleIds,
            skippedModuleIds = skippedModuleIds,
            heldTopicIds = heldTopicIds,
            skippedTopicIds = skippedTopicIds,
            dismissedPlanIds = dismissedPlanIds
        ) +
            oversleepItems(dateIso, sleeps, nowMs, zone) +
            blankHourItems(dateIso, todayIso, nowMinute, events, freestyle, completions, zone, intervals)
        return LumaScoring.scoreDay(dateIso, items, todayIso, nowMinute, intervals)
    }

    private fun itemsFor(
        dateIso: String,
        todayIso: String,
        nowMinute: Int,
        events: List<CalendarEventEntity>,
        freestyle: List<FreestyleLogEntity>,
        completions: List<BytewiseCompletionEntity>,
        zone: ZoneId,
        plannedLectures: List<BytewisePlannedLectureEntity> = emptyList(),
        heldModuleIds: Set<String> = emptySet(),
        skippedModuleIds: Set<String> = emptySet(),
        heldTopicIds: Set<String> = emptySet(),
        skippedTopicIds: Set<String> = emptySet(),
        dismissedPlanIds: Set<String> = emptySet()
    ): List<ScoreItem> {
        val now = if (dateIso == todayIso) nowMinute else LumaScoring.MINUTES_PER_DAY
        val items = mutableListOf<ScoreItem>()
        val dayEvents = events.filter { it.dateIso == dateIso }
        val eventIdsOnDay = dayEvents.map { it.id }.toSet()
        // Minute occupancy guard prevents overlapping completed tasks, Bytewise completions, and Freestyle logs
        // from double-counting points or minutes in the same slot.
        val occupied = BooleanArray(LumaScoring.MINUTES_PER_DAY)
        var completedBytewiseEventCount = 0

        // Priority 1: Completed planned events
        dayEvents.filter { it.isCompleted }.forEach { e ->
            val category = EventCategory.fromNameOrDefault(e.category)
            val rate = plannedRates[category] ?: return@forEach
            val start = e.startTimeMinutes ?: return@forEach
            val end = e.endTimeMinutes?.takeIf { it > start } ?: (start + DEFAULT_BLOCK_MINUTES)
            if (category == EventCategory.BYTEWISE) completedBytewiseEventCount++

            val scheduledMins = (end - start).coerceAtLeast(1)
            val maxPoints = rate * scheduledMins / 60.0
            val mode = TaskCompletionPolicy.normalizeMode(e.completionMode)
            val actualMins = TaskCompletionPolicy.resolveEventActualDuration(e, start, end)
            val awardedPoints = TaskCompletionPolicy.computeAwardedPoints(
                maxPoints = maxPoints,
                scheduledDurationMinutes = scheduledMins,
                actualDurationMinutes = actualMins,
                completionMode = mode
            )

            val (effStart, effEnd) = effectiveInterval(e, start, end)
            val scoreStart = effStart.coerceIn(0, LumaScoring.MINUTES_PER_DAY - 1)
            val desiredSpan = if (e.actualDurationMinutes != null && e.actualDurationMinutes > 0) {
                e.actualDurationMinutes.coerceAtLeast(1)
            } else {
                (effEnd - effStart).coerceAtLeast(1)
            }
            val scoreEnd = (scoreStart + desiredSpan).coerceIn(scoreStart + 1, LumaScoring.MINUTES_PER_DAY)
            val freeSegments = TaskCompletionPolicy.subtractOccupiedMinutes(scoreStart, scoreEnd, occupied)
            val freeTotalMins = freeSegments.sumOf { it.second - it.first }
            if (freeTotalMins > 0) {
                val effectiveRate = awardedPoints * 60.0 / freeTotalMins.toDouble()
                val label = when {
                    mode == TaskCompletionPolicy.MODE_PARTIAL && actualMins < scheduledMins ->
                        "Planned: ${category.label} (partial)"
                    scoreStart != start || scoreEnd != end ->
                        "Planned: ${category.label} (actual)"
                    else -> "Planned: ${category.label}"
                }
                freeSegments.forEach { (segStart, segEnd) ->
                    items += ScoreItem(segStart, segEnd, effectiveRate, label)
                    TaskCompletionPolicy.markOccupied(segStart, segEnd, occupied)
                }
            }
        }

        // Priority 2: Standalone Bytewise completions not already linked to a completed BYTEWISE event
        var skippedForPlanned = 0
        completions
            .filter { it.isActive && it.localDate == dateIso }
            .distinctBy { it.sessionId.ifBlank { "day_${it.day}" } }
            .forEach { c ->
                if (skippedForPlanned < completedBytewiseEventCount) {
                    skippedForPlanned++
                    return@forEach
                }
                val s = parseMinute(c.localTime) ?: return@forEach
                val freeSegments = TaskCompletionPolicy.subtractOccupiedMinutes(s, s + DEFAULT_BLOCK_MINUTES, occupied)
                freeSegments.forEach { (segStart, segEnd) ->
                    items += ScoreItem(segStart, segEnd, PointRules.BYTEWISE_POINTS_PER_HOUR, BYTEWISE_SOURCE)
                    TaskCompletionPolicy.markOccupied(segStart, segEnd, occupied)
                }
            }

        // Priority 3: Freestyle logs (only uncovered minutes so overlapping logs never double-count)
        freestyle.filter { it.dateIso == dateIso }.forEach { f ->
            val (source, rate) = PointRules.unplanned(f.activityType)
            val started = Instant.ofEpochMilli(f.startedAt).atZone(zone)
            val s = started.hour * 60 + started.minute
            val e = s + f.durationMinutes.coerceAtLeast(0)
            val freeSegments = TaskCompletionPolicy.subtractOccupiedMinutes(s, e, occupied)
            freeSegments.forEach { (segStart, segEnd) ->
                items += ScoreItem(segStart, segEnd, rate, source)
                TaskCompletionPolicy.markOccupied(segStart, segEnd, occupied)
            }
        }

        // Priority 4: Missed/skipped penalties for past incomplete scheduled blocks (only if slot wasn't covered)
        dayEvents.filter { !it.isCompleted }.forEach { e ->
            val category = EventCategory.fromNameOrDefault(e.category)
            if (!plannedRates.containsKey(category)) return@forEach
            val start = e.startTimeMinutes ?: return@forEach
            val end = e.endTimeMinutes?.takeIf { it > start } ?: (start + DEFAULT_BLOCK_MINUTES)
            if (end <= now && PointRules.isSkipPenaltyEnabledFor(category)) {
                val freeSegments = TaskCompletionPolicy.subtractOccupiedMinutes(start, end, occupied)
                val freeTotal = freeSegments.sumOf { it.second - it.first }
                if (freeTotal > 0) {
                    val durationMins = freeTotal.coerceAtLeast(1)
                    if (category == EventCategory.BYTEWISE) {
                        val hourlyPenalty = PointRules.BYTEWISE_MISSED_POINTS * 60.0 / durationMins.toDouble()
                        freeSegments.forEach { (segStart, segEnd) ->
                            items += ScoreItem(segStart, segEnd, hourlyPenalty, BYTEWISE_MISSED_SOURCE)
                        }
                    } else if (PointRules.SKIPPED_TASK_PENALTY != 0.0) {
                        val hourlyPenalty = PointRules.SKIPPED_TASK_PENALTY * 60.0 / durationMins.toDouble()
                        freeSegments.forEach { (segStart, segEnd) ->
                            items += ScoreItem(segStart, segEnd, hourlyPenalty, SKIPPED_SOURCE)
                        }
                    }
                }
            }
        }

        // Flat per-count snooze penalty (-2 pts per snooze) across ALL categories including reminders
        dayEvents.forEach { e ->
            if (e.snoozeCount > 0) {
                val slotStart = (e.startTimeMinutes ?: 0).coerceIn(0, 23 * 60)
                items += ScoreItem(
                    startMinute = slotStart,
                    endMinute = slotStart + 60,
                    pointsPerHour = PointRules.SNOOZE_PENALTY_POINTS * e.snoozeCount.toDouble(),
                    source = SNOOZE_SOURCE,
                    appliesWhileAsleep = true
                )
            }
        }

        // Flat -5 deduction for past-due planned Bytewise lectures that were NOT scheduled, NOT completed,
        // NOT HOLD/SKIPPED, and NOT explicitly deleted/dismissed by the user.
        if (plannedLectures.isNotEmpty() && dateIso < todayIso) {
            val activeCompletions = completions.filter { it.isActive }
            val activeDays = activeCompletions.map { it.day }.toSet()
            val activeSessionIds = activeCompletions.mapNotNull { it.sessionId.ifBlank { null } }.toSet()
            val completedDaySet = dayEvents
                .filter { it.isCompleted && it.category == EventCategory.BYTEWISE.name }
                .mapNotNull { Regex("""^Day (\d+):""").find(it.title)?.groupValues?.getOrNull(1)?.toIntOrNull() }
                .toSet()
            plannedLectures
                .filter { it.scheduledDate == dateIso }
                .forEach { plan ->
                    if (plan.planItemId in dismissedPlanIds) return@forEach
                    if (BytewisePlansParser.isPlanInactive(plan, heldModuleIds, skippedModuleIds, heldTopicIds, skippedTopicIds)) {
                        return@forEach
                    }
                    val linkedEventId = "bw_plan_${plan.planItemId}"
                    if (linkedEventId in eventIdsOnDay) return@forEach
                    if (plan.day > 0 && plan.day in completedDaySet) return@forEach
                    if (!BytewisePlansParser.isCompleted(plan, activeDays, activeSessionIds)) {
                        items += ScoreItem(23 * 60, 24 * 60, PointRules.BYTEWISE_MISSED_POINTS, BYTEWISE_MISSED_SOURCE)
                    }
                }
        }

        return items
    }

    /**
     * One penalty per full waking hour with no scored record covering it.
     * Only scored records count, so a reminder or diary entry does not stop an hour being blank.
     */
    private fun blankHourItems(
        dateIso: String,
        todayIso: String,
        nowMinute: Int,
        events: List<CalendarEventEntity>,
        freestyle: List<FreestyleLogEntity>,
        completions: List<BytewiseCompletionEntity>,
        zone: ZoneId,
        sleeps: List<Pair<Int, Int>>
    ): List<ScoreItem> {
        val now = if (dateIso == todayIso) nowMinute else LumaScoring.MINUTES_PER_DAY
        val covered = BooleanArray(LumaScoring.MINUTES_PER_DAY)
        fun mark(start: Int, end: Int) {
            for (m in start.coerceAtLeast(0) until end.coerceAtMost(LumaScoring.MINUTES_PER_DAY)) covered[m] = true
        }
        events.filter { it.dateIso == dateIso && countsForProgress(it.category) }.forEach { e ->
            val plannedStart = e.startTimeMinutes ?: return@forEach
            val plannedEnd = e.endTimeMinutes?.takeIf { it > plannedStart } ?: (plannedStart + DEFAULT_BLOCK_MINUTES)
            val (s, end) = effectiveInterval(e, plannedStart, plannedEnd)
            mark(s, end)
        }
        freestyle.filter { it.dateIso == dateIso }.forEach { f ->
            val started = Instant.ofEpochMilli(f.startedAt).atZone(zone)
            val s = started.hour * 60 + started.minute
            mark(s, s + f.durationMinutes.coerceAtLeast(0))
        }
        completions.filter { it.isActive && it.localDate == dateIso }.forEach { c ->
            val s = parseMinute(c.localTime) ?: return@forEach
            mark(s, s + DEFAULT_BLOCK_MINUTES)
        }

        val items = mutableListOf<ScoreItem>()
        for (hour in 0 until 24) {
            val start = hour * 60
            val end = start + 60
            if (end > now) break
            if ((start until end).any { covered[it] }) continue
            if ((start until end).any { LumaScoring.isAsleep(it, sleeps) }) continue
            items += ScoreItem(start, end, PointRules.BLANK_POINTS_PER_HOUR, BLANK_SOURCE)
        }
        return items
    }

    /** Uses actual recorded start/end when valid (actualEnd > actualStart), preserving planned interval otherwise. */
    fun effectiveInterval(
        event: CalendarEventEntity,
        plannedStart: Int,
        plannedEnd: Int
    ): Pair<Int, Int> {
        val aStart = event.actualStartTimeMinutes
        val aEnd = event.actualEndTimeMinutes
        if (aStart != null && aEnd != null && aEnd > aStart) {
            return aStart.coerceIn(0, LumaScoring.MINUTES_PER_DAY - 1) to
                aEnd.coerceIn(aStart + 1, LumaScoring.MINUTES_PER_DAY)
        }
        return plannedStart to plannedEnd
    }

    /** Face for every day from the first tracked day to today, from the scoring itself. */
    fun dailyFaces(
        todayIso: String,
        nowMinute: Int,
        events: List<CalendarEventEntity>,
        freestyle: List<FreestyleLogEntity>,
        completions: List<BytewiseCompletionEntity>,
        zone: ZoneId,
        sleeps: List<SleepRecord>,
        nowMs: Long = System.currentTimeMillis(),
        plannedLectures: List<BytewisePlannedLectureEntity> = emptyList()
    ): Map<String, Face> {
        val first = firstTrackedDate(events, freestyle, zone) ?: return emptyMap()
        val result = mutableMapOf<String, Face>()
        var day = LocalDate.parse(first)
        val last = LocalDate.parse(todayIso)
        while (!day.isAfter(last)) {
            val iso = day.toString()
            dayScore(iso, todayIso, nowMinute, events, freestyle, completions, zone, sleeps, nowMs, plannedLectures)
                ?.percent?.let { result[iso] = LumaScoring.bandFor(it) }
            day = day.plusDays(1)
        }
        return result
    }

    /** First day anything was tracked. Earlier days are not counted in month scores. */
    fun firstTrackedDate(
        events: List<CalendarEventEntity>,
        freestyle: List<FreestyleLogEntity>,
        zone: ZoneId
    ): String? {
        val dates = events.map { Instant.ofEpochMilli(it.createdAt).atZone(zone).toLocalDate().toString() } +
            freestyle.map { it.dateIso }
        return dates.minOrNull()
    }

    /** Every month from the first tracked month to the current month, newest first. */
    fun allMonths(
        todayIso: String,
        nowMinute: Int,
        events: List<CalendarEventEntity>,
        freestyle: List<FreestyleLogEntity>,
        completions: List<BytewiseCompletionEntity>,
        zone: ZoneId,
        sleeps: List<SleepRecord> = emptyList(),
        nowMs: Long = System.currentTimeMillis(),
        plannedLectures: List<BytewisePlannedLectureEntity> = emptyList()
    ): List<MonthWrap> {
        val first = firstTrackedDate(events, freestyle, zone) ?: return emptyList()
        var month = YearMonth.parse(first.take(7))
        val last = YearMonth.parse(todayIso.take(7))
        val result = mutableListOf<MonthWrap>()
        var previous: Int? = null
        while (!month.isAfter(last)) {
            val wrap = buildMonth(month, first, todayIso, nowMinute, events, freestyle, completions, zone, sleeps, nowMs, previous, plannedLectures)
            result += wrap
            previous = wrap.percent
            month = month.plusMonths(1)
        }
        return result.asReversed()
    }

    private fun buildMonth(
        month: YearMonth,
        firstTracked: String,
        todayIso: String,
        nowMinute: Int,
        events: List<CalendarEventEntity>,
        freestyle: List<FreestyleLogEntity>,
        completions: List<BytewiseCompletionEntity>,
        zone: ZoneId,
        sleeps: List<SleepRecord>,
        nowMs: Long,
        previousPercent: Int?,
        plannedLectures: List<BytewisePlannedLectureEntity> = emptyList()
    ): MonthWrap {
        val days = (1..month.lengthOfMonth())
            .map { month.atDay(it).toString() }
            .filter { it >= firstTracked && it <= todayIso }
            .mapNotNull { dateIso ->
                dayScore(dateIso, todayIso, nowMinute, events, freestyle, completions, zone, sleeps, nowMs, plannedLectures)
            }

        val percent = LumaScoring.monthPercent(days, null)

        val pointsBySource = mutableMapOf<String, Double>()
        val minutesBySource = mutableMapOf<String, Int>()
        val daysPresentBySource = mutableMapOf<String, Int>()

        days.forEach { d ->
            d.pointsBySource.forEach { (source, points) ->
                pointsBySource[source] = (pointsBySource[source] ?: 0.0) + points
                daysPresentBySource[source] = (daysPresentBySource[source] ?: 0) + 1
            }
            d.minutesBySource.forEach { (source, mins) ->
                minutesBySource[source] = (minutesBySource[source] ?: 0) + mins
            }
        }

        val earnedRaw = pointsBySource.entries.filter { it.value > 0.0 }.sortedByDescending { it.value }
        val spentRaw = pointsBySource.entries.filter { it.value < 0.0 }.sortedBy { it.value }
        val totalEarned = earnedRaw.sumOf { it.value }
        val totalSpent = spentRaw.sumOf { -it.value }

        val earnedSources = earnedRaw.map { (src, pts) ->
            val share = if (totalEarned > 0.0) ((pts / totalEarned) * 100.0).roundToInt().coerceIn(1, 100) else 0
            WrapSourceMetric(
                source = src,
                points = pts,
                minutes = minutesBySource[src] ?: 0,
                daysPresent = daysPresentBySource[src] ?: 0,
                isGain = true,
                sharePercent = share
            )
        }
        val spentSources = spentRaw.map { (src, pts) ->
            val mag = -pts
            val share = if (totalSpent > 0.0) ((mag / totalSpent) * 100.0).roundToInt().coerceIn(1, 100) else 0
            WrapSourceMetric(
                source = src,
                points = pts,
                minutes = minutesBySource[src] ?: 0,
                daysPresent = daysPresentBySource[src] ?: 0,
                isGain = false,
                sharePercent = share
            )
        }

        val blockShortLabels = listOf("12-3a", "3-6a", "6-9a", "9-12p", "12-3p", "3-6p", "6-9p", "9-12a")
        val blockAverage = mutableMapOf<Int, Double>()
        val blockBreakdown = mutableListOf<WrapBlockMetric>()
        LumaScoring.BLOCKS.indices.forEach { idx ->
            val values = days.flatMap { d -> d.blocks.filter { it.index == idx }.map { it.percent.toDouble() } }
            if (values.isNotEmpty()) {
                val avg = values.average()
                blockAverage[idx] = avg
                blockBreakdown += WrapBlockMetric(
                    blockIndex = idx,
                    label = LumaScoring.blockLabel(idx),
                    shortLabel = blockShortLabels.getOrElse(idx) { "B${idx + 1}" },
                    avgPercent = avg.roundToInt(),
                    daysTracked = values.size
                )
            }
        }

        var longestStreak = 0
        var currentStreak = 0
        days.forEach { d ->
            if ((d.percent ?: 0) >= 70) {
                currentStreak++
                if (currentStreak > longestStreak) longestStreak = currentStreak
            } else {
                currentStreak = 0
            }
        }

        val daysAt70 = days.count { (it.percent ?: 0) >= 70 }
        val scoredDays = days.filter { it.percent != null }
        val weekdayValues = scoredDays.mapNotNull { d ->
            val dow = runCatching { LocalDate.parse(d.dateIso).dayOfWeek }.getOrNull()
            if (dow != null && dow != DayOfWeek.SATURDAY && dow != DayOfWeek.SUNDAY) d.percent?.toDouble() else null
        }
        val weekendValues = scoredDays.mapNotNull { d ->
            val dow = runCatching { LocalDate.parse(d.dateIso).dayOfWeek }.getOrNull()
            if (dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY) d.percent?.toDouble() else null
        }
        val weekdayAvg = weekdayValues.takeIf { it.isNotEmpty() }?.average()?.roundToInt()
        val weekendAvg = weekendValues.takeIf { it.isNotEmpty() }?.average()?.roundToInt()

        val (firstHalfAvg, secondHalfAvg) = if (scoredDays.size >= 4) {
            val mid = scoredDays.size / 2
            val first = scoredDays.take(mid).mapNotNull { it.percent?.toDouble() }.average().roundToInt()
            val second = scoredDays.drop(mid).mapNotNull { it.percent?.toDouble() }.average().roundToInt()
            first to second
        } else {
            null to null
        }

        val blankHours = (minutesBySource[BLANK_SOURCE] ?: 0) / 60
        val oversleepHours = (minutesBySource[OVERSLEEP_SOURCE] ?: 0) / 60
        val wastedHours = (minutesBySource["Wasted"] ?: 0) / 60.0

        val bestDay = days.maxByOrNull { it.percent ?: -1 }
        val worstDay = days.minByOrNull { it.percent ?: 101 }

        val cards = buildImprovementCards(
            days = days,
            pointsBySource = pointsBySource,
            minutesBySource = minutesBySource,
            percent = percent,
            previousPercent = previousPercent,
            blockBreakdown = blockBreakdown,
            daysAt70 = daysAt70,
            weekdayAvg = weekdayAvg,
            weekendAvg = weekendAvg,
            firstHalfAvg = firstHalfAvg,
            secondHalfAvg = secondHalfAvg,
            bestDay = bestDay,
            worstDay = worstDay
        )
        val (personaTitle, personaSubtitle) = resolvePersona(
            percent = percent,
            previousPercent = previousPercent,
            daysScored = days.size,
            daysAt70 = daysAt70,
            longestStreak = longestStreak,
            earnedSources = earnedSources,
            totalEarnedPoints = totalEarned,
            totalSpentPoints = totalSpent,
            blockBreakdown = blockBreakdown,
            weekdayAvg = weekdayAvg,
            weekendAvg = weekendAvg,
            firstHalfAvg = firstHalfAvg,
            secondHalfAvg = secondHalfAvg,
            bestDay = bestDay,
            worstDay = worstDay
        )
        val patternInsights = buildPatternInsights(
            days = days,
            pointsBySource = pointsBySource,
            minutesBySource = minutesBySource,
            earnedSources = earnedSources,
            spentSources = spentSources,
            blockBreakdown = blockBreakdown,
            weekdayAvg = weekdayAvg,
            weekendAvg = weekendAvg,
            firstHalfAvg = firstHalfAvg,
            secondHalfAvg = secondHalfAvg,
            bestDay = bestDay,
            worstDay = worstDay,
            blankHours = blankHours,
            oversleepHours = oversleepHours,
            wastedHours = wastedHours
        )
        val strengths = buildStrengths(
            days = days,
            daysAt70 = daysAt70,
            longestStreak = longestStreak,
            earnedSources = earnedSources,
            pointsBySource = pointsBySource,
            blockBreakdown = blockBreakdown,
            totalEarnedPoints = totalEarned,
            totalSpentPoints = totalSpent,
            firstHalfAvg = firstHalfAvg,
            secondHalfAvg = secondHalfAvg
        )
        val watchouts = buildWatchouts(
            days = days,
            spentSources = spentSources,
            pointsBySource = pointsBySource,
            blockBreakdown = blockBreakdown,
            weekdayAvg = weekdayAvg,
            weekendAvg = weekendAvg,
            firstHalfAvg = firstHalfAvg,
            secondHalfAvg = secondHalfAvg,
            blankHours = blankHours,
            oversleepHours = oversleepHours
        )
        val narrativeSummary = buildNarrativeSummary(
            percent = percent,
            previousPercent = previousPercent,
            daysScored = days.size,
            daysAt70 = daysAt70,
            longestStreak = longestStreak,
            topEarn = earnedSources.firstOrNull(),
            topDrain = spentSources.firstOrNull(),
            weekdayAvg = weekdayAvg,
            weekendAvg = weekendAvg,
            firstHalfAvg = firstHalfAvg,
            secondHalfAvg = secondHalfAvg
        )

        return MonthWrap(
            yearMonth = month.toString(),
            percent = percent,
            daysScored = days.size,
            pointsBySource = pointsBySource,
            bestDay = bestDay,
            worstDay = worstDay,
            daysAtOrAbove70 = daysAt70,
            suggestions = cards.take(3).map { "${it.title}: ${it.insight}" },
            previousPercent = previousPercent,
            dailyScores = days,
            minutesBySource = minutesBySource,
            earnedSources = earnedSources,
            spentSources = spentSources,
            totalEarnedPoints = totalEarned,
            totalSpentPoints = totalSpent,
            longestStrongStreak = longestStreak,
            blockBreakdown = blockBreakdown,
            improvementCards = cards,
            personaTitle = personaTitle,
            personaSubtitle = personaSubtitle,
            narrativeSummary = narrativeSummary,
            weekdayAvgPercent = weekdayAvg,
            weekendAvgPercent = weekendAvg,
            firstHalfAvgPercent = firstHalfAvg,
            secondHalfAvgPercent = secondHalfAvg,
            blankHours = blankHours,
            oversleepHours = oversleepHours,
            wastedHours = wastedHours,
            patternInsights = patternInsights,
            strengths = strengths,
            watchouts = watchouts
        )
    }

    private fun resolvePersona(
        percent: Int?,
        previousPercent: Int?,
        daysScored: Int,
        daysAt70: Int,
        longestStreak: Int,
        earnedSources: List<WrapSourceMetric>,
        totalEarnedPoints: Double,
        totalSpentPoints: Double,
        blockBreakdown: List<WrapBlockMetric>,
        weekdayAvg: Int?,
        weekendAvg: Int?,
        firstHalfAvg: Int?,
        secondHalfAvg: Int?,
        bestDay: DayScore?,
        worstDay: DayScore?
    ): Pair<String, String> {
        val p = percent ?: return "Fresh Canvas" to "Log your first blocks to unlock your monthly rhythm."
        val delta = if (previousPercent != null) p - previousPercent else 0
        val peakBlock = blockBreakdown.maxByOrNull { it.avgPercent }
        val topEarn = earnedSources.firstOrNull()?.source
        val studyEarnedPts = earnedSources
            .filter {
                val lower = it.source.lowercase()
                lower.contains("study") || lower.contains("bytewise") ||
                    lower.contains("reading") || lower.contains("book") ||
                    lower.contains("assignment") || lower.contains("project")
            }
            .sumOf { it.points }
        val spread = (bestDay?.percent ?: p) - (worstDay?.percent ?: p)
        val halfDelta = if (firstHalfAvg != null && secondHalfAvg != null) secondHalfAvg - firstHalfAvg else 0

        return when {
            p >= 85 && longestStreak >= 5 ->
                "Peak Performer" to "Elite consistency with a $longestStreak-day streak at 70%+."
            delta >= 8 ->
                "Comeback Surge" to "Up +$delta% over last month — your new routine is compounding."
            halfDelta >= 10 && p >= 62 ->
                "Strong Finisher" to "Accelerated +$halfDelta% in the second half ($firstHalfAvg% → $secondHalfAvg%)."
            weekdayAvg != null && weekendAvg != null && weekdayAvg >= 72 && weekdayAvg - weekendAvg >= 15 ->
                "Weekday Architect" to "Crushed Mon–Fri at $weekdayAvg%, while weekends dipped to $weekendAvg%."
            weekendAvg != null && weekdayAvg != null && weekendAvg >= 72 && weekendAvg - weekdayAvg >= 12 ->
                "Weekend Sprinter" to "Your sharpest output happens on weekends ($weekendAvg% vs $weekdayAvg% weekdays)."
            totalEarnedPoints > 0 && totalSpentPoints <= totalEarnedPoints * 0.22 && p >= 75 ->
                "Balanced Strategist" to "Low point leakage and steady gains across $daysAt70 of $daysScored strong days."
            totalEarnedPoints > 0 && studyEarnedPts >= totalEarnedPoints * 0.55 && p >= 68 ->
                "Deep Focus Scholar" to "Over half your points came from focused study, reading, and Bytewise work."
            peakBlock != null && peakBlock.blockIndex in listOf(6, 7, 0) && p >= 65 ->
                "Night Owl Finisher" to "You do your sharpest work during ${peakBlock.label} (${peakBlock.avgPercent}%)."
            peakBlock != null && peakBlock.blockIndex in listOf(2, 3) && p >= 65 ->
                "Morning Architect" to "Strong starts in ${peakBlock.label} (${peakBlock.avgPercent}%) set your pace."
            daysScored >= 6 && spread >= 45 && daysAt70 >= 3 ->
                "High-Peak Dynamo" to "Massive ceiling (${bestDay?.percent}% best day) — smoothing low-floor days lifts everything."
            p >= 70 ->
                "Steady Builder" to "$daysAt70 of $daysScored days hit 70%+" + (topEarn?.let { " led by $it." } ?: ".")
            p >= 50 ->
                "Momentum Seeker" to "Solid foundation — plugging your top point leaks unlocks 75%+."
            else ->
                "Reset & Rebuild" to "A few small habit tweaks next month can lift your score rapidly."
        }
    }

    private fun buildNarrativeSummary(
        percent: Int?,
        previousPercent: Int?,
        daysScored: Int,
        daysAt70: Int,
        longestStreak: Int,
        topEarn: WrapSourceMetric?,
        topDrain: WrapSourceMetric?,
        weekdayAvg: Int?,
        weekendAvg: Int?,
        firstHalfAvg: Int?,
        secondHalfAvg: Int?
    ): String {
        val p = percent ?: return "Start tracking daily blocks, study sprints, and sleep to generate a full monthly narrative."
        val parts = mutableListOf<String>()
        val deltaText = previousPercent?.let { prev ->
            val d = p - prev
            when {
                d > 0 -> " (+$d% vs last month)"
                d < 0 -> " ($d% vs last month)"
                else -> " (matching last month)"
            }
        } ?: ""
        parts += "You closed the month at $p%$deltaText, hitting the 70%+ target on $daysAt70 of $daysScored tracked days" +
            if (longestStreak >= 2) " with a best streak of $longestStreak days." else "."

        if (firstHalfAvg != null && secondHalfAvg != null) {
            val halfDiff = secondHalfAvg - firstHalfAvg
            when {
                halfDiff >= 8 -> parts += "Momentum climbed sharply in the back half ($firstHalfAvg% → $secondHalfAvg%)."
                halfDiff <= -8 -> parts += "Pace cooled after mid-month ($firstHalfAvg% → $secondHalfAvg%), pointing to fatigue or slipped schedules."
                else -> parts += "Pacing held steady from start to finish ($firstHalfAvg% vs $secondHalfAvg%)."
            }
        }

        if (weekdayAvg != null && weekendAvg != null && abs(weekdayAvg - weekendAvg) >= 10) {
            if (weekdayAvg > weekendAvg) {
                parts += "Weekdays averaged $weekdayAvg% compared to $weekendAvg% on weekends."
            } else {
                parts += "Weekends outperformed weekdays ($weekendAvg% vs $weekdayAvg%)."
            }
        }

        if (topEarn != null && topDrain != null) {
            parts += "${topEarn.source} powered +${topEarn.points.roundToInt()} pts, while ${topDrain.source} was the biggest leak (${topDrain.points.roundToInt()} pts)."
        } else if (topEarn != null) {
            parts += "${topEarn.source} led all gains with +${topEarn.points.roundToInt()} pts."
        }

        return parts.joinToString(" ")
    }

    private fun buildPatternInsights(
        days: List<DayScore>,
        pointsBySource: Map<String, Double>,
        minutesBySource: Map<String, Int>,
        earnedSources: List<WrapSourceMetric>,
        spentSources: List<WrapSourceMetric>,
        blockBreakdown: List<WrapBlockMetric>,
        weekdayAvg: Int?,
        weekendAvg: Int?,
        firstHalfAvg: Int?,
        secondHalfAvg: Int?,
        bestDay: DayScore?,
        worstDay: DayScore?,
        blankHours: Int,
        oversleepHours: Int,
        wastedHours: Double
    ): List<WrapPatternInsight> {
        val insights = mutableListOf<WrapPatternInsight>()
        if (days.isEmpty()) return insights

        if (weekdayAvg != null && weekendAvg != null) {
            val gap = weekdayAvg - weekendAvg
            insights += WrapPatternInsight(
                id = "pat_week_split",
                tag = "WEEKLY RHYTHM",
                title = when {
                    gap >= 12 -> "Stronger on weekdays (+$gap%)"
                    gap <= -12 -> "Weekend surge (+${-gap}%)"
                    else -> "Balanced weekday & weekend rhythm"
                },
                detail = when {
                    gap >= 12 -> "Mon–Fri averaged $weekdayAvg% while Sat–Sun dropped to $weekendAvg%. Locking one light Saturday morning block narrows the gap."
                    gap <= -12 -> "Weekends hit $weekendAvg% vs $weekdayAvg% on busy weekdays. Carry one weekend habit into mid-week evenings."
                    else -> "Weekdays ($weekdayAvg%) and weekends ($weekendAvg%) stayed closely aligned — healthy sustainable pacing."
                },
                metric = "$weekdayAvg% vs $weekendAvg%",
                isPositive = abs(gap) < 12
            )
        }

        if (firstHalfAvg != null && secondHalfAvg != null) {
            val delta = secondHalfAvg - firstHalfAvg
            insights += WrapPatternInsight(
                id = "pat_trajectory",
                tag = "TRAJECTORY",
                title = when {
                    delta >= 8 -> "Accelerating finish (+$delta%)"
                    delta <= -8 -> "Second-half fade ($delta%)"
                    else -> "Consistent pace all month"
                },
                detail = when {
                    delta >= 8 -> "Lifted from $firstHalfAvg% in the first half to $secondHalfAvg% later — your adjustments stuck."
                    delta <= -8 -> "Dropped from $firstHalfAvg% early to $secondHalfAvg% later. Schedule lighter recovery blocks in week 3 to prevent burnout."
                    else -> "Held steady between the first half ($firstHalfAvg%) and second half ($secondHalfAvg%)."
                },
                metric = "$firstHalfAvg% → $secondHalfAvg%",
                isPositive = delta >= -5
            )
        }

        val peak = blockBreakdown.maxByOrNull { it.avgPercent }
        val dip = blockBreakdown.minByOrNull { it.avgPercent }
        if (peak != null && dip != null && peak.blockIndex != dip.blockIndex) {
            val swing = peak.avgPercent - dip.avgPercent
            insights += WrapPatternInsight(
                id = "pat_energy_gap",
                tag = "ENERGY CURVE",
                title = "${peak.shortLabel} peak (${peak.avgPercent}%) vs ${dip.shortLabel} dip (${dip.avgPercent}%)",
                detail = if (swing >= 25) {
                    "A ${swing}% energy swing separates your golden window from your slump. Put heavy study in ${peak.label} and light check-ins in ${dip.label}."
                } else {
                    "Only a ${swing}% spread between your strongest (${peak.shortLabel}) and slowest (${dip.shortLabel}) hours."
                },
                metric = "${swing}% spread",
                isPositive = swing < 25
            )
        }

        // Bounce-back resilience after tough days (<55%)
        val scoredList = days.mapNotNull { d -> d.percent?.let { d.dateIso to it } }
        var lowDays = 0
        var quickRecoveries = 0
        for (i in 0 until scoredList.lastIndex) {
            if (scoredList[i].second < 55) {
                lowDays++
                if (scoredList[i + 1].second >= 65) quickRecoveries++
            }
        }
        if (lowDays > 0) {
            val bounceRate = (quickRecoveries * 100) / lowDays
            insights += WrapPatternInsight(
                id = "pat_resilience",
                tag = "RESILIENCE",
                title = if (bounceRate >= 60) "Fast bounce-back ($bounceRate%)" else "Multi-day slumps ($bounceRate% recovery)",
                detail = if (bounceRate >= 60) {
                    "Rebounded to 65%+ the very next day after $quickRecoveries of $lowDays tough days — great mental reset speed."
                } else {
                    "Low days lingered into the next day ($quickRecoveries/$lowDays quick recoveries). A quick 25m morning win breaks slump chains."
                },
                metric = "$quickRecoveries/$lowDays rebounds",
                isPositive = bounceRate >= 60
            )
        }

        // Intentional vs Unplanned media/wasted habits
        val plannedMediaPts = (pointsBySource["Planned: Movie"] ?: 0.0) + (pointsBySource["Planned: Series"] ?: 0.0)
        val unplannedMediaPts = (pointsBySource["Movies (unplanned)"] ?: 0.0) + (pointsBySource["Series (unplanned)"] ?: 0.0)
        val unplannedMediaMins = (minutesBySource["Movies (unplanned)"] ?: 0) + (minutesBySource["Series (unplanned)"] ?: 0)
        if (plannedMediaPts > 0 || unplannedMediaPts < 0 || wastedHours >= 1.5) {
            insights += WrapPatternInsight(
                id = "pat_habit_quality",
                tag = "HABIT MIX",
                title = when {
                    plannedMediaPts > 0 && unplannedMediaPts >= 0 && wastedHours < 2.0 ->
                        "Intentional leisure worked (+${plannedMediaPts.roundToInt()} pts)"
                    unplannedMediaMins >= 90 ->
                        "Spontaneous screen time drained points"
                    else ->
                        "${"%.1f".format(wastedHours)}h lost to social/idle drift"
                },
                detail = when {
                    unplannedMediaMins >= 90 ->
                        "Logged ${unplannedMediaMins / 60}h+ of unplanned movies/series (${unplannedMediaPts.roundToInt()} pts). Putting a watch slot on Calendar flips it to +10 pts/hr!"
                    plannedMediaPts > 0 ->
                        "Scheduled movies/series earned +${plannedMediaPts.roundToInt()} pts instead of draining your score — keep planning downtime."
                    else ->
                        "Social media, doomscrolling, and idle gaps totaled ${"%.1f".format(wastedHours)}h across the month."
                },
                metric = if (plannedMediaPts > 0 && unplannedMediaPts >= 0) "+${plannedMediaPts.roundToInt()} planned" else "-${(-unplannedMediaPts + (-(pointsBySource["Wasted"] ?: 0.0))).roundToInt()} drain",
                isPositive = unplannedMediaPts >= 0 && wastedHours < 2.0
            )
        }

        // Tracking & Sleep discipline
        if (blankHours >= 10 || oversleepHours >= 3) {
            insights += WrapPatternInsight(
                id = "pat_discipline",
                tag = "LEAK AUDIT",
                title = if (blankHours >= 10) "$blankHours blank hours left untracked" else "$oversleepHours oversleep hours logged",
                detail = buildString {
                    if (blankHours >= 10) append("$blankHours waking hours had zero logs (-${(-(pointsBySource[BLANK_SOURCE] ?: 0.0)).roundToInt()} pts). Quick Freestyle check-ins plug that instantly. ")
                    if (oversleepHours >= 3) append("$oversleepHours hours past the 8h sleep cap cost ${(-(pointsBySource[OVERSLEEP_SOURCE] ?: 0.0)).roundToInt()} pts.")
                }.trim(),
                metric = "${blankHours}h blank · ${oversleepHours}h over",
                isPositive = false
            )
        }

        // Best-to-worst ceiling highlight if sparse insights
        if (insights.size < 3 && bestDay != null && worstDay != null && bestDay.dateIso != worstDay.dateIso) {
            insights += WrapPatternInsight(
                id = "pat_range",
                tag = "SCORE RANGE",
                title = "Ceiling ${bestDay.percent ?: 0}% • Floor ${worstDay.percent ?: 0}%",
                detail = "Your best day proved how high your routine can score when planned blocks and focus line up cleanly.",
                metric = "${(bestDay.percent ?: 0) - (worstDay.percent ?: 0)}% gap",
                isPositive = (worstDay.percent ?: 0) >= 50
            )
        }

        return insights.take(6)
    }

    private fun buildStrengths(
        days: List<DayScore>,
        daysAt70: Int,
        longestStreak: Int,
        earnedSources: List<WrapSourceMetric>,
        pointsBySource: Map<String, Double>,
        blockBreakdown: List<WrapBlockMetric>,
        totalEarnedPoints: Double,
        totalSpentPoints: Double,
        firstHalfAvg: Int?,
        secondHalfAvg: Int?
    ): List<String> {
        val list = mutableListOf<String>()
        if (days.isNotEmpty() && daysAt70 * 2 >= days.size) {
            list += "Hit the 70%+ Happy threshold on $daysAt70 of ${days.size} tracked days."
        }
        if (longestStreak >= 3) {
            list += "Sustained a $longestStreak-day consecutive streak at 70% or higher."
        }
        earnedSources.firstOrNull()?.let { top ->
            list += "Primary engine: ${top.source} generated +${top.points.roundToInt()} pts across ${top.daysPresent} day(s)."
        }
        val peak = blockBreakdown.maxByOrNull { it.avgPercent }
        if (peak != null && peak.avgPercent >= 75) {
            list += "Peak execution window in ${peak.label} averaging ${peak.avgPercent}%."
        }
        if (firstHalfAvg != null && secondHalfAvg != null && secondHalfAvg - firstHalfAvg >= 6) {
            list += "Finished stronger than you started (+${secondHalfAvg - firstHalfAvg}% in second half)."
        }
        if (totalEarnedPoints > 0 && totalSpentPoints <= totalEarnedPoints * 0.25) {
            list += "Tight leak control — kept penalties under 25% of earned points."
        }
        if ((pointsBySource["Planned: Movie"] ?: 0.0) + (pointsBySource["Planned: Series"] ?: 0.0) > 0.0) {
            list += "Scheduled downtime intentionally on Calendar instead of unplanned bingeing."
        }
        return list.take(4)
    }

    private fun buildWatchouts(
        days: List<DayScore>,
        spentSources: List<WrapSourceMetric>,
        pointsBySource: Map<String, Double>,
        blockBreakdown: List<WrapBlockMetric>,
        weekdayAvg: Int?,
        weekendAvg: Int?,
        firstHalfAvg: Int?,
        secondHalfAvg: Int?,
        blankHours: Int,
        oversleepHours: Int
    ): List<String> {
        val list = mutableListOf<String>()
        spentSources.firstOrNull()?.let { leak ->
            list += "Largest drain: ${leak.source} cost ${leak.points.roundToInt()} pts across ${leak.daysPresent} day(s)."
        }
        if (weekdayAvg != null && weekendAvg != null && weekdayAvg - weekendAvg >= 12) {
            list += "Weekend drop-off: Sat–Sun averaged $weekendAvg% vs $weekdayAvg% on weekdays."
        }
        if (firstHalfAvg != null && secondHalfAvg != null && firstHalfAvg - secondHalfAvg >= 8) {
            list += "Late-month fade of -${firstHalfAvg - secondHalfAvg}% from your strong opening pace."
        }
        val dip = blockBreakdown.minByOrNull { it.avgPercent }
        if (dip != null && dip.avgPercent < 60) {
            list += "Consistent energy slump during ${dip.label} (${dip.avgPercent}% average)."
        }
        if (blankHours >= 12) {
            list += "$blankHours waking hours went completely unlogged (${(pointsBySource[BLANK_SOURCE] ?: 0.0).roundToInt()} pts)."
        }
        if (oversleepHours >= 3) {
            list += "Oversleep past 8h cost ${(-(pointsBySource[OVERSLEEP_SOURCE] ?: 0.0)).roundToInt()} pts over $oversleepHours hour(s)."
        }
        if ((pointsBySource[SNOOZE_SOURCE] ?: 0.0) <= -6.0) {
            val count = ((-pointsBySource[SNOOZE_SOURCE]!!) / 2.0).roundToInt().coerceAtLeast(1)
            list += "Reminder snoozes happened ~$count times, shifting planned blocks off schedule."
        }
        return list.take(4)
    }

    private fun buildImprovementCards(
        days: List<DayScore>,
        pointsBySource: Map<String, Double>,
        minutesBySource: Map<String, Int>,
        percent: Int?,
        previousPercent: Int?,
        blockBreakdown: List<WrapBlockMetric>,
        daysAt70: Int,
        weekdayAvg: Int? = null,
        weekendAvg: Int? = null,
        firstHalfAvg: Int? = null,
        secondHalfAvg: Int? = null,
        bestDay: DayScore? = null,
        worstDay: DayScore? = null
    ): List<WrapImprovementCard> {
        val n = days.size
        val cards = mutableListOf<WrapImprovementCard>()
        if (n > 0) {
            val skipped = pointsBySource[SKIPPED_SOURCE] ?: 0.0
            if (skipped <= -10) {
                val loss = (-skipped).roundToInt()
                val hrs = ((minutesBySource[SKIPPED_SOURCE] ?: 0) / 60.0)
                cards += WrapImprovementCard(
                    id = "fix_skipped",
                    title = "Trim Over-Planned Slots",
                    category = "Schedule",
                    priority = "HIGH IMPACT",
                    metricBadge = "-$loss pts · ${"%.1f".format(hrs)}h skipped",
                    insight = "Unfinished planned blocks cost $loss points this month.",
                    actionPlan = "Plan 20% fewer blocks per day, leave 15-minute buffers between slots, and reschedule incomplete tasks before their end time instead of letting them expire.",
                    recoverablePoints = loss,
                    potentialBoostPercent = (loss / (n * 4.0)).roundToInt().coerceIn(3, 14)
                )
            }

            val missedBw = pointsBySource[BYTEWISE_MISSED_SOURCE] ?: 0.0
            if (missedBw <= -5) {
                val loss = (-missedBw).roundToInt()
                val count = (loss / 5).coerceAtLeast(1)
                val peakLabel = blockBreakdown.maxByOrNull { it.avgPercent }?.label ?: "your strongest energy block"
                cards += WrapImprovementCard(
                    id = "fix_bytewise",
                    title = "Protect Bytewise Sessions",
                    category = "Study",
                    priority = "HIGH IMPACT",
                    metricBadge = "-$loss pts · ~$count missed",
                    insight = "Missed planned Bytewise sessions deducted $loss points.",
                    actionPlan = "Lock a recurring 45-minute slot inside $peakLabel for Bytewise so sessions finish long before late-night fatigue.",
                    recoverablePoints = loss,
                    potentialBoostPercent = (loss / (n * 3.5)).roundToInt().coerceIn(2, 10)
                )
            }

            val blank = pointsBySource[BLANK_SOURCE] ?: 0.0
            if (blank <= -20) {
                val loss = (-blank).roundToInt()
                val hrs = (minutesBySource[BLANK_SOURCE] ?: 0) / 60
                cards += WrapImprovementCard(
                    id = "fix_blank",
                    title = "Reclaim Untracked Hours",
                    category = "Tracking",
                    priority = "QUICK WIN",
                    metricBadge = "-$loss pts · ${hrs}h blank",
                    insight = "Untracked waking hours quietly drained $loss points across the month.",
                    actionPlan = "Start Freestyle timer when stepping off-calendar — even logging a 15-minute check-in closes an entire blank hour.",
                    recoverablePoints = (loss * 0.6).roundToInt().coerceAtLeast(10),
                    potentialBoostPercent = (loss / (n * 5.0)).roundToInt().coerceIn(3, 12)
                )
            }

            val wasted = pointsBySource["Wasted"] ?: 0.0
            if (wasted <= -10) {
                val loss = (-wasted).roundToInt()
                val hrs = ((minutesBySource["Wasted"] ?: 0) / 60.0)
                cards += WrapImprovementCard(
                    id = "fix_wasted",
                    title = "Swap Scroll & Idle Drains",
                    category = "Focus",
                    priority = "HIGH IMPACT",
                    metricBadge = "-$loss pts · ${"%.1f".format(hrs)}h drain",
                    insight = "Doomscrolling, social media, and idle sessions cost $loss points.",
                    actionPlan = "Replace the first 25 minutes of evening scrolling with a Focus Sprint, then reward yourself with a scheduled Movie/Series block instead of endless feeds.",
                    recoverablePoints = loss,
                    potentialBoostPercent = (loss / (n * 3.5)).roundToInt().coerceIn(3, 14)
                )
            }

            val unplannedMedia = (pointsBySource["Movies (unplanned)"] ?: 0.0) + (pointsBySource["Series (unplanned)"] ?: 0.0)
            if (unplannedMedia <= -8) {
                val loss = (-unplannedMedia).roundToInt()
                val hrs = (((minutesBySource["Movies (unplanned)"] ?: 0) + (minutesBySource["Series (unplanned)"] ?: 0)) / 60.0)
                cards += WrapImprovementCard(
                    id = "fix_unplanned_media",
                    title = "Schedule Downtime Instead of Bingeing",
                    category = "Media Balance",
                    priority = "QUICK WIN",
                    metricBadge = "-$loss pts · ${"%.1f".format(hrs)}h unplanned",
                    insight = "Unplanned movies and series cost $loss points (-5 pts/hr), whereas scheduled Movie/Series blocks earn +10 pts/hr.",
                    actionPlan = "Add planned episodes or movies to your Calendar upfront (or link Luma Media watch blocks) so intentional relaxation builds points instead of draining them.",
                    recoverablePoints = loss + (hrs * 10).roundToInt(),
                    potentialBoostPercent = ((loss + hrs * 10) / (n * 4.5)).roundToInt().coerceIn(2, 10)
                )
            }

            val oversleep = pointsBySource[OVERSLEEP_SOURCE] ?: 0.0
            if (oversleep <= -4) {
                val loss = (-oversleep).roundToInt()
                val hrs = (minutesBySource[OVERSLEEP_SOURCE] ?: 0) / 60
                cards += WrapImprovementCard(
                    id = "fix_oversleep",
                    title = "Cap Sleep at 8 Hours",
                    category = "Sleep",
                    priority = "QUICK WIN",
                    metricBadge = "-$loss pts · ${hrs}h over",
                    insight = "Sleeping past the 8-hour window cost $loss points this month.",
                    actionPlan = "Set your morning alarm 7h 45m after starting Sleep Tracker so you keep the full 35% head-start bonus with zero penalty.",
                    recoverablePoints = loss,
                    potentialBoostPercent = (loss / (n * 4.0)).roundToInt().coerceIn(2, 8)
                )
            }

            val snoozed = pointsBySource[SNOOZE_SOURCE] ?: 0.0
            if (snoozed <= -4) {
                val loss = (-snoozed).roundToInt()
                val snoozeCount = (loss / 2).coerceAtLeast(1)
                cards += WrapImprovementCard(
                    id = "fix_snoozes",
                    title = "Stop Delaying Start Times",
                    category = "Discipline",
                    priority = "QUICK WIN",
                    metricBadge = "-$loss pts · ${snoozeCount}x snoozed",
                    insight = "Snoozing reminders cost $loss points (-2 pts each) and compressed later blocks.",
                    actionPlan = "Use a 2-minute launch rule when the Flash alert fires, or shift recurring tasks 15 minutes later so your first chime actually matches when you start.",
                    recoverablePoints = loss,
                    potentialBoostPercent = (loss / (n * 3.0)).roundToInt().coerceIn(2, 8)
                )
            }

            if (weekdayAvg != null && weekendAvg != null && weekdayAvg - weekendAvg >= 12) {
                val gap = weekdayAvg - weekendAvg
                cards += WrapImprovementCard(
                    id = "fix_weekend_dip",
                    title = "Bridge the Weekend Drop (-$gap%)",
                    category = "Rhythm",
                    priority = "HIGH IMPACT",
                    metricBadge = "Weekdays $weekdayAvg% vs Sat–Sun $weekendAvg%",
                    insight = "Scores dropped $gap percentage points on weekends compared to Mon–Fri.",
                    actionPlan = "Keep weekends light but structured: schedule just one 45m morning anchor on Saturday and Sunday before opening guilt-free downtime.",
                    recoverablePoints = (gap * 3).coerceAtLeast(25),
                    potentialBoostPercent = (gap / 4.0).roundToInt().coerceIn(3, 10)
                )
            }

            if (firstHalfAvg != null && secondHalfAvg != null && firstHalfAvg - secondHalfAvg >= 10) {
                val drop = firstHalfAvg - secondHalfAvg
                cards += WrapImprovementCard(
                    id = "fix_second_half_fade",
                    title = "Prevent Mid-Month Burnout",
                    category = "Pacing",
                    priority = "ENERGY FIX",
                    metricBadge = "$firstHalfAvg% → $secondHalfAvg% (-$drop%)",
                    insight = "Your first half averaged $firstHalfAvg%, then slipped to $secondHalfAvg% in the back half.",
                    actionPlan = "Build one lighter 'reset day' every 7 days with fewer scheduled tasks and logged downtime so your routine stays sustainable through week 4.",
                    recoverablePoints = (drop * 4).coerceAtLeast(25),
                    potentialBoostPercent = (drop / 3.0).roundToInt().coerceIn(3, 9)
                )
            }

            val weakest = blockBreakdown.minByOrNull { it.avgPercent }
            val strongest = blockBreakdown.maxByOrNull { it.avgPercent }
            if (weakest != null && weakest.avgPercent < 65) {
                cards += WrapImprovementCard(
                    id = "fix_weak_block",
                    title = "Lift Your ${weakest.shortLabel} Energy Dip",
                    category = "Energy Peak",
                    priority = "ENERGY FIX",
                    metricBadge = "${weakest.shortLabel} · ${weakest.avgPercent}% avg",
                    insight = "${weakest.label} was your lowest block at ${weakest.avgPercent}% (vs ${strongest?.avgPercent ?: 0}% at your peak).",
                    actionPlan = "Anchor one low-friction task (reading, flash revision, or planned personal chore) inside ${weakest.label} to raise your daily floor without draining willpower.",
                    recoverablePoints = ((70 - weakest.avgPercent) * 0.4 * n).roundToInt().coerceAtLeast(15),
                    potentialBoostPercent = ((70 - weakest.avgPercent) / 8.0).roundToInt().coerceIn(2, 9)
                )
            }

            val morningBlocks = blockBreakdown.filter { it.blockIndex in listOf(2, 3) }
            if (morningBlocks.isNotEmpty() && morningBlocks.all { it.avgPercent < 55 }) {
                val mornAvg = morningBlocks.map { it.avgPercent }.average().roundToInt()
                cards += WrapImprovementCard(
                    id = "fix_morning_ignition",
                    title = "Sharpen Morning Launches (6 AM–12 PM)",
                    category = "Morning",
                    priority = "ENERGY FIX",
                    metricBadge = "Morning avg $mornAvg%",
                    insight = "Morning blocks averaged $mornAvg%, leaving you playing catch-up later in the day.",
                    actionPlan = "Pick tomorrow's #1 25-minute task the night before and log wake-up sleep immediately so morning momentum starts green.",
                    recoverablePoints = ((65 - mornAvg) * 0.45 * n).roundToInt().coerceAtLeast(20),
                    potentialBoostPercent = 5
                )
            }

            val spread = (bestDay?.percent ?: 0) - (worstDay?.percent ?: 0)
            val lowDaysCount = days.count { (it.percent ?: 100) < 50 }
            if (n >= 6 && spread >= 45 && lowDaysCount >= 2) {
                cards += WrapImprovementCard(
                    id = "fix_volatile_swings",
                    title = "Raise Your Bad-Day Floor",
                    category = "Consistency",
                    priority = "STREAK BOOST",
                    metricBadge = "${worstDay?.percent ?: 0}%–${bestDay?.percent ?: 0}% range · ${lowDaysCount} low days",
                    insight = "High-output days prove your potential, while $lowDaysCount sub-50% days pulled down your monthly average.",
                    actionPlan = "Define a 'minimum viable day': even on exhausted days, log sleep, complete 1 short 25m sprint, and record Freestyle downtime to avoid -5 blank-hour stacking.",
                    recoverablePoints = (lowDaysCount * 22).coerceAtLeast(25),
                    potentialBoostPercent = 6
                )
            } else if (n >= 4 && daysAt70 * 2 < n) {
                cards += WrapImprovementCard(
                    id = "fix_consistency",
                    title = "Build a 3-Day 70% Anchor",
                    category = "Consistency",
                    priority = "STREAK BOOST",
                    metricBadge = "$daysAt70/$n days ≥ 70%",
                    insight = "Less than half of your scored days reached the 70% Happy band.",
                    actionPlan = "Pick one non-negotiable 1-hour focus block every afternoon; hitting 70% three days in a row builds momentum fast.",
                    recoverablePoints = (n * 10),
                    potentialBoostPercent = 6
                )
            }

            if (percent != null && previousPercent != null && percent > previousPercent) {
                val gain = percent - previousPercent
                cards += WrapImprovementCard(
                    id = "keep_momentum",
                    title = "Double Down on What Worked",
                    category = "Momentum",
                    priority = "KEEP GOING",
                    metricBadge = "+$gain% vs last month",
                    insight = "You climbed +$gain% compared to last month — your current rhythm is paying off.",
                    actionPlan = "Keep protecting ${strongest?.label ?: "your strongest block"} and carry your top habits into next month.",
                    recoverablePoints = 0,
                    potentialBoostPercent = 3
                )
            }
        }

        if (cards.isEmpty()) {
            cards += WrapImprovementCard(
                id = "steady_excellence",
                title = "Maintain Your Winning Rhythm",
                category = "Momentum",
                priority = "KEEP GOING",
                metricBadge = "${percent ?: 0}% avg",
                insight = "No major point leaks detected this month — your tracking and execution stayed balanced.",
                actionPlan = "Challenge yourself with a longer 70%+ streak or add a daily Exam Planner revision target.",
                recoverablePoints = 0,
                potentialBoostPercent = 2
            )
        }

        return cards.sortedByDescending { it.recoverablePoints }.take(6)
    }

    private fun localDateAndMinute(ms: Long, zone: ZoneId): Pair<String, Int> {
        val t = Instant.ofEpochMilli(ms).atZone(zone)
        return t.toLocalDate().toString() to (t.hour * 60 + t.minute)
    }

    private fun parseMinute(text: String): Int? = try {
        val t = LocalTime.parse(text.trim().take(5))
        t.hour * 60 + t.minute
    } catch (e: Exception) {
        null
    }
}

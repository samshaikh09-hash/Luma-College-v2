package io.github.impostor343.luma.domain

import io.github.impostor343.luma.data.db.AlarmOutcomeEntity
import io.github.impostor343.luma.data.db.BytewiseCompletionEntity
import io.github.impostor343.luma.data.db.BytewisePlannedLectureEntity
import io.github.impostor343.luma.data.db.CalendarEventEntity
import io.github.impostor343.luma.data.db.FreestyleLogEntity
import io.github.impostor343.luma.data.model.EventCategory
import io.github.impostor343.luma.data.model.FreestyleActivityType
import io.github.impostor343.luma.data.prefs.InsightsConfig
import io.github.impostor343.luma.scoring.DayScore
import io.github.impostor343.luma.scoring.LumaScoring
import io.github.impostor343.luma.scoring.LumaScoringInput
import io.github.impostor343.luma.scoring.PointRules
import io.github.impostor343.luma.scoring.SleepRecord
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Real-data analytics engine for Daily & Monthly Insights.
 * Pure Kotlin (no Android UI imports) for deterministic unit testing and fast recomposition caching.
 */
object InsightsEngine {

    private val blockShortLabels = listOf("12-3a", "3-6a", "6-9a", "9-12p", "12-3p", "3-6p", "6-9p", "9-12a")

    private fun includePlanned(scope: String): Boolean = scope == "ALL" || scope == "PLANNED"
    private fun includeUnplanned(scope: String): Boolean = scope == "ALL" || scope == "UNPLANNED"
    private fun includeFreestyle(scope: String): Boolean = scope == "ALL" || scope == "FREESTYLE" || scope == "UNPLANNED"

    private fun matchesCategoryFilter(key: String, config: InsightsConfig): Boolean {
        val selected = config.selectedCategories
        return selected.isEmpty() || key in selected
    }

    private fun isProductiveFreestyle(type: FreestyleActivityType): Boolean = when (type) {
        FreestyleActivityType.LEARNING,
        FreestyleActivityType.READING,
        FreestyleActivityType.PERSONAL,
        FreestyleActivityType.CUSTOM -> true
        else -> false
    }

    private fun isWastedFreestyle(type: FreestyleActivityType): Boolean = when (type) {
        FreestyleActivityType.DOOMSCROLLING,
        FreestyleActivityType.DID_NOTHING,
        FreestyleActivityType.SOCIAL_MEDIA -> true
        else -> false
    }

    private fun isProductiveCategory(cat: EventCategory): Boolean = when (cat) {
        EventCategory.MOVIE, EventCategory.SERIES, EventCategory.HOLIDAY -> false
        else -> true
    }

    private fun parseLocalDateSafe(iso: String): LocalDate? = runCatching { LocalDate.parse(iso) }.getOrNull()

    private fun sleepMinutesForDate(
        dateIso: String,
        sleeps: List<SleepRecord>,
        zone: ZoneId,
        nowMs: Long
    ): Int? {
        val day = parseLocalDateSafe(dateIso) ?: return null
        val dayStart = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val dayEnd = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        var totalMins = 0
        var hasOverlap = false
        sleeps.forEach { s ->
            val end = s.wakeMs ?: nowMs
            val from = max(s.startMs, dayStart)
            val to = min(end, dayEnd)
            if (to > from) {
                hasOverlap = true
                totalMins += ((to - from) / 60_000L).toInt()
            }
        }
        return if (hasOverlap) totalMins else null
    }

    private fun parseBytewiseMinutes(localTime: String): Int? {
        val parts = localTime.trim().split(":")
        if (parts.size < 2) return null
        val h = parts[0].toIntOrNull()?.coerceIn(0, 23) ?: return null
        val m = parts[1].take(2).toIntOrNull()?.coerceIn(0, 59) ?: return null
        return h * 60 + m
    }

    fun availableCategoryFilterOptions(
        events: List<CalendarEventEntity>,
        freestyle: List<FreestyleLogEntity>
    ): List<Pair<String, String>> {
        val map = linkedMapOf<String, String>()
        events.filter { it.category != EventCategory.DIARY.name }.forEach { e ->
            val cat = EventCategory.fromNameOrDefault(e.category)
            map["CAT_${cat.name}"] = cat.label
        }
        freestyle.forEach { f ->
            val type = FreestyleActivityType.entries.firstOrNull { it.name == f.activityType }
            if (type != null) {
                map["FREE_${type.name}"] = type.label
            }
        }
        return map.entries.sortedBy { it.value }.map { it.key to it.value }
    }

    fun buildDailyReport(
        dateIso: String,
        todayIso: String,
        nowMinute: Int,
        events: List<CalendarEventEntity>,
        freestyle: List<FreestyleLogEntity>,
        completions: List<BytewiseCompletionEntity>,
        plannedLectures: List<BytewisePlannedLectureEntity>,
        sleeps: List<SleepRecord>,
        alarmOutcomes: List<AlarmOutcomeEntity>,
        zone: ZoneId,
        nowMs: Long = System.currentTimeMillis(),
        config: InsightsConfig = InsightsConfig()
    ): DailyInsightsReport {
        val firstTracked = LumaScoringInput.firstTrackedDate(events, freestyle, zone)
        if (dateIso > todayIso) {
            return emptyDailyReport(dateIso, InsightDayStatus.FUTURE, nowMinute, todayIso)
        }

        val effectiveNow = if (dateIso == todayIso) nowMinute.coerceIn(0, LumaScoring.MINUTES_PER_DAY) else LumaScoring.MINUTES_PER_DAY
        val dayScore = LumaScoringInput.dayScore(
            dateIso = dateIso,
            todayIso = todayIso,
            nowMinute = nowMinute,
            events = events,
            freestyle = freestyle,
            completions = completions,
            zone = zone,
            sleeps = sleeps,
            nowMs = nowMs,
            plannedLectures = plannedLectures
        )

        val dayEvents = events.filter { it.dateIso == dateIso && it.category != EventCategory.DIARY.name }
        val dayFreestyle = freestyle.filter { it.dateIso == dateIso }
        val dayCompletions = completions.filter { it.isActive && it.localDate == dateIso }
        val dayAlarms = alarmOutcomes.filter { it.dateIso == dateIso }
        val sleepMins = sleepMinutesForDate(dateIso, sleeps, zone, nowMs)

        val hasAnyActivity = dayEvents.isNotEmpty() || dayFreestyle.isNotEmpty() ||
            dayCompletions.isNotEmpty() || sleepMins != null || dayAlarms.isNotEmpty()

        val status = when {
            firstTracked == null || dateIso < firstTracked -> if (hasAnyActivity) InsightDayStatus.SCORED else InsightDayStatus.NO_DATA
            !hasAnyActivity -> InsightDayStatus.INACTIVE
            dayScore?.percent == null -> InsightDayStatus.NO_DATA
            else -> InsightDayStatus.SCORED
        }

        // Collect all drill records (filtered by InsightsConfig scope & selected categories)
        val records = mutableListOf<InsightDrillRecord>()
        val scope = config.activityScope

        var plannedMinutes = 0
        var unplannedMinutes = 0
        var freestyleMinutes = 0
        var productiveMinutes = 0
        var wastedMinutes = 0
        var completedCount = 0
        var totalPlannedCount = 0
        var completedBytewiseEventCount = 0

        val bucketProd = IntArray(24)
        val bucketLeis = IntArray(24)
        val bucketWaste = IntArray(24)
        val bucketPts = DoubleArray(24)
        val bucketRecords = Array(24) { mutableListOf<InsightDrillRecord>() }

        fun assignToHours(startMin: Int, endMin: Int, catKind: Int, points: Double, rec: InsightDrillRecord) {
            // catKind: 0 = productive, 1 = leisure, 2 = wasted, 3 = penalty/neutral
            val s = startMin.coerceIn(0, LumaScoring.MINUTES_PER_DAY - 1)
            val e = endMin.coerceIn(s + 1, LumaScoring.MINUTES_PER_DAY)
            val totalSpan = (e - s).coerceAtLeast(1)
            for (h in 0 until 24) {
                val hStart = h * 60
                val hEnd = hStart + 60
                val overlap = (min(e, hEnd) - max(s, hStart)).coerceAtLeast(0)
                if (overlap > 0) {
                    when (catKind) {
                        0 -> bucketProd[h] += overlap
                        1 -> bucketLeis[h] += overlap
                        2 -> bucketWaste[h] += overlap
                    }
                    bucketPts[h] += points * (overlap.toDouble() / totalSpan.toDouble())
                    if (bucketRecords[h].none { it.id == rec.id }) {
                        bucketRecords[h] += rec
                    }
                }
            }
        }

        if (includePlanned(scope)) {
            dayEvents.forEach { evt ->
                val cat = EventCategory.fromNameOrDefault(evt.category)
                val catKey = "CAT_${cat.name}"
                if (!matchesCategoryFilter(catKey, config)) return@forEach

                val s = evt.startTimeMinutes
                val e = if (s != null) evt.endTimeMinutes?.takeIf { it > s } ?: (s + 30) else null
                val span = if (s != null && e != null) (e - s).coerceAtLeast(1) else 0
                val countsForScore = LumaScoringInput.countsForProgress(cat.name)

                if (countsForScore && s != null) {
                    totalPlannedCount++
                }

                val rate = PointRules.planned[cat] ?: 0.0
                val earnedPts: Double = when {
                    evt.isCompleted && countsForScore -> {
                        completedCount++
                        if (cat == EventCategory.BYTEWISE) completedBytewiseEventCount++
                        rate * span / 60.0
                    }
                    !evt.isCompleted && countsForScore && e != null && e <= effectiveNow && PointRules.isSkipPenaltyEnabledFor(cat) -> {
                        if (cat == EventCategory.BYTEWISE) PointRules.BYTEWISE_MISSED_POINTS
                        else PointRules.SKIPPED_TASK_PENALTY
                    }
                    else -> 0.0
                }
                val snoozePenalty = if (evt.snoozeCount > 0) PointRules.SNOOZE_PENALTY_POINTS * evt.snoozeCount else 0.0
                val netPts = earnedPts + snoozePenalty

                if (evt.isCompleted && span > 0) {
                    plannedMinutes += span
                    if (isProductiveCategory(cat)) productiveMinutes += span
                }

                val timeStr = if (s != null && e != null) {
                    "${LumaScoring.formatClock(s)} – ${LumaScoring.formatClock(e)}"
                } else if (s != null) {
                    LumaScoring.formatClock(s)
                } else {
                    "All day"
                }
                val rec = InsightDrillRecord(
                    id = "evt_${evt.id}",
                    kind = "PLANNED",
                    title = evt.title.ifBlank { cat.label },
                    subtitle = buildString {
                        append(cat.label)
                        if (evt.isCompleted) append(" • Completed")
                        else if (e != null && e <= effectiveNow) append(" • Missed/Overdue")
                        else append(" • Scheduled")
                        if (evt.snoozeCount > 0) append(" • Snoozed ${evt.snoozeCount}x")
                    },
                    categoryKey = catKey,
                    categoryLabel = cat.label,
                    dateIso = dateIso,
                    timeText = timeStr,
                    startMinute = s ?: 0,
                    minutes = if (evt.isCompleted) span else 0,
                    points = netPts,
                    isPositive = netPts >= 0.0 && evt.isCompleted,
                    eventId = evt.id
                )
                records += rec

                if (s != null && e != null) {
                    val kindInt = when {
                        !evt.isCompleted -> 3
                        isProductiveCategory(cat) -> 0
                        else -> 1
                    }
                    if (evt.isCompleted || netPts != 0.0) {
                        assignToHours(s, e, kindInt, netPts, rec)
                    }
                }
            }
        }

        if (includeFreestyle(scope)) {
            dayFreestyle.forEach { f ->
                val type = FreestyleActivityType.entries.firstOrNull { it.name == f.activityType }
                    ?: FreestyleActivityType.CUSTOM
                val catKey = "FREE_${type.name}"
                if (!matchesCategoryFilter(catKey, config)) return@forEach

                val (_, rate) = PointRules.unplanned(f.activityType)
                val dur = f.durationMinutes.coerceAtLeast(1)
                val pts = rate * dur / 60.0
                val startedZ = Instant.ofEpochMilli(f.startedAt).atZone(zone)
                val sMin = (startedZ.hour * 60 + startedZ.minute).coerceIn(0, LumaScoring.MINUTES_PER_DAY - 1)
                val eMin = (sMin + dur).coerceAtMost(LumaScoring.MINUTES_PER_DAY)

                unplannedMinutes += dur
                freestyleMinutes += dur
                val kindInt = when {
                    isWastedFreestyle(type) -> {
                        wastedMinutes += dur
                        2
                    }
                    isProductiveFreestyle(type) -> {
                        productiveMinutes += dur
                        0
                    }
                    else -> 1
                }

                val rec = InsightDrillRecord(
                    id = "free_${f.id}",
                    kind = "FREESTYLE",
                    title = f.title.ifBlank { type.label },
                    subtitle = "${type.label} • Freestyle (${dur}m)",
                    categoryKey = catKey,
                    categoryLabel = type.label,
                    dateIso = dateIso,
                    timeText = "${LumaScoring.formatClock(sMin)} (${dur}m)",
                    startMinute = sMin,
                    minutes = dur,
                    points = pts,
                    isPositive = pts >= 0.0
                )
                records += rec
                assignToHours(sMin, eMin, kindInt, pts, rec)
            }
        }

        if (includeUnplanned(scope)) {
            var skippedForPlanned = 0
            dayCompletions
                .distinctBy { it.sessionId.ifBlank { "day_${it.day}" } }
                .forEach { c ->
                    if (skippedForPlanned < completedBytewiseEventCount) {
                        skippedForPlanned++
                        return@forEach
                    }
                    val catKey = "CAT_${EventCategory.BYTEWISE.name}"
                    if (!matchesCategoryFilter(catKey, config)) return@forEach
                    val sMin = parseBytewiseMinutes(c.localTime) ?: return@forEach
                    val dur = 30
                    val pts = PointRules.BYTEWISE_POINTS_PER_HOUR * dur / 60.0
                    unplannedMinutes += dur
                    productiveMinutes += dur
                    val rec = InsightDrillRecord(
                        id = "bw_${c.completionId}",
                        kind = "BYTEWISE",
                        title = c.title.ifBlank { "Bytewise Day ${c.day}" },
                        subtitle = "${c.moduleName} • Bytewise (${dur}m)",
                        categoryKey = catKey,
                        categoryLabel = EventCategory.BYTEWISE.label,
                        dateIso = dateIso,
                        timeText = LumaScoring.formatClock(sMin),
                        startMinute = sMin,
                        minutes = dur,
                        points = pts,
                        isPositive = true
                    )
                    records += rec
                    assignToHours(sMin, (sMin + dur).coerceAtMost(1440), 0, pts, rec)
                }
        }

        // Sleep & Alarm summary (real records only)
        val oversleepPts = (dayScore?.pointsBySource?.get("Oversleep") ?: 0.0)
        val headStartPoints = if (sleepMins != null && sleepMins > 0) {
            val cappedSleep = min(sleepMins, LumaScoring.SLEEP_LIMIT_MINUTES)
            LumaScoring.BLOCK_POINTS * (LumaScoring.HEAD_START_PERCENT / 100.0) * (cappedSleep / 180.0)
        } else 0.0

        val alarmStopped = dayAlarms.count { it.outcome.equals("STOPPED", ignoreCase = true) }
        val alarmSnoozed = dayAlarms.count { it.outcome.equals("SNOOZED", ignoreCase = true) }
        val alarmMissed = dayAlarms.count { it.outcome.equals("IGNORED", ignoreCase = true) || it.outcome.equals("MISSED", ignoreCase = true) }
        val alarmRecords = dayAlarms.map { a ->
            val zt = Instant.ofEpochMilli(a.createdAt).atZone(zone)
            val m = zt.hour * 60 + zt.minute
            InsightDrillRecord(
                id = "alarm_${a.id}",
                kind = "ALARM",
                title = "Alarm ${a.outcome.lowercase().replaceFirstChar { it.uppercase() }}",
                subtitle = if (a.snoozeCount > 0) "Snoozed ${a.snoozeCount}x" else "Direct response",
                categoryKey = "ALARM",
                categoryLabel = "Alarms",
                dateIso = dateIso,
                timeText = LumaScoring.formatClock(m),
                startMinute = m,
                minutes = 0,
                points = 0.0,
                isPositive = a.outcome.equals("STOPPED", ignoreCase = true)
            )
        }

        // Previous day & rolling 7-day average (respecting SCORED days strictly, no future/no-data dilution)
        val dateObj = parseLocalDateSafe(dateIso)
        val prevDayScore = dateObj?.minusDays(1)?.let { prev ->
            if (firstTracked != null && prev.toString() >= firstTracked) {
                LumaScoringInput.dayScore(
                    prev.toString(), todayIso, nowMinute, events, freestyle, completions, zone, sleeps, nowMs, plannedLectures
                )?.percent
            } else null
        }

        val rollingScores = (1L..7L).mapNotNull { offset ->
            val d = dateObj?.minusDays(offset)?.toString() ?: return@mapNotNull null
            if (firstTracked != null && d < firstTracked) return@mapNotNull null
            val hasDayActivity = events.any { it.dateIso == d && it.category != EventCategory.DIARY.name } ||
                freestyle.any { it.dateIso == d } ||
                completions.any { it.isActive && it.localDate == d }
            if (!hasDayActivity) return@mapNotNull null
            LumaScoringInput.dayScore(
                d, todayIso, nowMinute, events, freestyle, completions, zone, sleeps, nowMs, plannedLectures
            )?.percent?.toDouble()
        }
        val rolling7Avg = rollingScores.takeIf { it.isNotEmpty() }?.average()?.roundToInt()

        // Hourly buckets (mark future hours explicitly on todayIso)
        val hourlyBuckets = (0 until 24).map { h ->
            val hStart = h * 60
            val isFutureHour = dateIso == todayIso && hStart >= effectiveNow
            val amPm = if (h < 12) "AM" else "PM"
            val h12 = if (h % 12 == 0) 12 else h % 12
            val shortLbl = "$h12${if (h < 12) "a" else "p"}"
            HourlyActivityBucket(
                hour = h,
                label = "$h12:00 $amPm",
                shortLabel = shortLbl,
                productiveMinutes = if (isFutureHour) 0 else bucketProd[h],
                leisureMinutes = if (isFutureHour) 0 else bucketLeis[h],
                wastedMinutes = if (isFutureHour) 0 else bucketWaste[h],
                isFuture = isFutureHour,
                netPoints = if (isFutureHour) 0.0 else bucketPts[h],
                records = if (isFutureHour) emptyList() else bucketRecords[h].toList()
            )
        }

        // 3-hour blocks mapped with records
        val blockMap = dayScore?.blocks?.associateBy { it.index }.orEmpty()
        val blockSummaries = LumaScoring.BLOCKS.mapIndexed { idx, (start, end) ->
            val isFutureBlock = dateIso == todayIso && start >= effectiveNow
            val b = blockMap[idx]
            val blockRecs = records.filter { r -> r.startMinute in start until end }
            BlockInsightSummary(
                blockIndex = idx,
                label = LumaScoring.blockLabel(idx),
                shortLabel = blockShortLabels.getOrElse(idx) { "B${idx + 1}" },
                percent = if (isFutureBlock) null else b?.percent,
                points = if (isFutureBlock) 0.0 else (b?.points ?: 0.0),
                isFuture = isFutureBlock,
                records = if (isFutureBlock) emptyList() else blockRecs
            )
        }

        // Category breakdowns
        val categoryBreakdowns = buildCategoryBreakdowns(records, dayEvents)

        val earnedPts = records.filter { it.points > 0.0 }.sumOf { it.points } + headStartPoints
        val lostPts = records.filter { it.points < 0.0 }.sumOf { -it.points } + abs(oversleepPts) +
            abs(dayScore?.pointsBySource?.get("Blank time") ?: 0.0)
        val blankHoursCount = ((dayScore?.minutesBySource?.get("Blank time") ?: 0) / 60).coerceAtLeast(0)

        val completionRate = if (totalPlannedCount > 0) {
            ((completedCount.toDouble() / totalPlannedCount) * 100.0).roundToInt().coerceIn(0, 100)
        } else null

        val activeTrackedTotal = productiveMinutes + wastedMinutes +
            records.filter { it.categoryKey in setOf("CAT_MOVIE", "CAT_SERIES", "FREE_MOVIES", "FREE_SERIES") }.sumOf { it.minutes }
        val focusEfficiency = if (activeTrackedTotal >= 15) {
            ((productiveMinutes.toDouble() / activeTrackedTotal) * 100.0).roundToInt().coerceIn(0, 100)
        } else null

        val topPositives = records.filter { it.points > 0.0 || (it.isPositive && it.minutes > 0) }
            .sortedByDescending { it.points }
            .take(5)
        val topNegatives = records.filter { it.points < 0.0 || !it.isPositive && it.minutes > 0 }
            .sortedBy { it.points }
            .take(5)

        val findings = buildDailyFindings(
            status = status,
            scorePercent = dayScore?.percent,
            rolling7Avg = rolling7Avg,
            productiveMinutes = productiveMinutes,
            wastedMinutes = wastedMinutes,
            blankHours = blankHoursCount,
            completionRate = completionRate,
            totalPlannedCount = totalPlannedCount,
            sleepMins = sleepMins,
            alarmSnoozed = alarmSnoozed,
            alarmMissed = alarmMissed,
            blockSummaries = blockSummaries
        )

        return DailyInsightsReport(
            dateIso = dateIso,
            status = status,
            dailyScorePercent = if (status == InsightDayStatus.SCORED || status == InsightDayStatus.INACTIVE) dayScore?.percent else null,
            previousDayScorePercent = prevDayScore,
            rolling7DayAvgPercent = rolling7Avg,
            earnedPoints = earnedPts,
            lostPoints = lostPts,
            productiveMinutes = productiveMinutes,
            plannedMinutes = plannedMinutes,
            unplannedMinutes = unplannedMinutes,
            freestyleMinutes = freestyleMinutes,
            wastedMinutes = wastedMinutes,
            blankHoursCount = blankHoursCount,
            completedCount = completedCount,
            totalPlannedCount = totalPlannedCount,
            completionRatePercent = completionRate,
            focusEfficiencyPercent = focusEfficiency,
            hourlyBuckets = hourlyBuckets,
            blockSummaries = blockSummaries,
            categoryBreakdowns = categoryBreakdowns,
            sleepAlarm = SleepAlarmDaySummary(
                sleepMinutes = sleepMins,
                targetMinutes = LumaScoring.SLEEP_LIMIT_MINUTES,
                sleepHeadStartPoints = headStartPoints,
                oversleepPenaltyPoints = abs(oversleepPts),
                alarmStoppedCount = alarmStopped,
                alarmSnoozedCount = alarmSnoozed,
                alarmMissedCount = alarmMissed,
                alarmLogs = alarmRecords
            ),
            topPositiveContributors = topPositives,
            topNegativeDrains = topNegatives,
            findings = findings,
            allRecords = records.sortedBy { it.startMinute }
        )
    }

    fun buildMonthlyReport(
        yearMonth: String,
        todayIso: String,
        nowMinute: Int,
        events: List<CalendarEventEntity>,
        freestyle: List<FreestyleLogEntity>,
        completions: List<BytewiseCompletionEntity>,
        plannedLectures: List<BytewisePlannedLectureEntity>,
        sleeps: List<SleepRecord>,
        alarmOutcomes: List<AlarmOutcomeEntity>,
        zone: ZoneId,
        nowMs: Long = System.currentTimeMillis(),
        config: InsightsConfig = InsightsConfig()
    ): MonthlyInsightsReport {
        val ym = runCatching { YearMonth.parse(yearMonth) }.getOrElse { YearMonth.from(LocalDate.parse(todayIso)) }
        val todayDate = parseLocalDateSafe(todayIso) ?: LocalDate.now(zone)

        // Resolve active date range from InsightsConfig rangePreset
        val datesInScope: List<LocalDate> = when (config.rangePreset) {
            "7D" -> (6L downTo 0L).map { todayDate.minusDays(it) }
            "14D" -> (13L downTo 0L).map { todayDate.minusDays(it) }
            "30D" -> (29L downTo 0L).map { todayDate.minusDays(it) }
            "CUSTOM" -> {
                val cs = parseLocalDateSafe(config.customStartIso)
                val ce = parseLocalDateSafe(config.customEndIso)
                if (cs != null && ce != null && !ce.isBefore(cs)) {
                    generateSequence(cs) { d -> if (d < ce) d.plusDays(1) else null }.take(90).toList()
                } else {
                    (1..ym.lengthOfMonth()).map { ym.atDay(it) }
                }
            }
            else -> (1..ym.lengthOfMonth()).map { ym.atDay(it) }
        }

        val rangeLabel = when (config.rangePreset) {
            "7D" -> "Last 7 Days"
            "14D" -> "Last 14 Days"
            "30D" -> "Last 30 Days"
            "CUSTOM" -> if (datesInScope.isNotEmpty()) "${datesInScope.first()} → ${datesInScope.last()}" else ym.toString()
            else -> ym.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault()))
        }

        val dailyReports = datesInScope.map { date ->
            buildDailyReport(
                dateIso = date.toString(),
                todayIso = todayIso,
                nowMinute = nowMinute,
                events = events,
                freestyle = freestyle,
                completions = completions,
                plannedLectures = plannedLectures,
                sleeps = sleeps,
                alarmOutcomes = alarmOutcomes,
                zone = zone,
                nowMs = nowMs,
                config = config
            )
        }

        val dayCells = dailyReports.map { r ->
            val dom = parseLocalDateSafe(r.dateIso)?.dayOfMonth ?: 1
            val leisureM = r.hourlyBuckets.sumOf { it.leisureMinutes }
            MonthlyHeatmapCell(
                dateIso = r.dateIso,
                dayOfMonth = dom,
                status = r.status,
                scorePercent = r.dailyScorePercent,
                productiveMinutes = r.productiveMinutes,
                leisureMinutes = leisureM,
                wastedMinutes = r.wastedMinutes,
                completedCount = r.completedCount,
                totalPlannedCount = r.totalPlannedCount
            )
        }

        val scoredReports = dailyReports.filter { it.status == InsightDayStatus.SCORED && it.dailyScorePercent != null }
        val inactiveDaysCount = dailyReports.count { it.status == InsightDayStatus.INACTIVE }
        val noDataDaysCount = dailyReports.count { it.status == InsightDayStatus.NO_DATA }
        val avgScorePercent = scoredReports.mapNotNull { it.dailyScorePercent?.toDouble() }
            .takeIf { it.isNotEmpty() }?.average()?.roundToInt()

        // Comparison month (user-selected or previous month)
        val compareYm = config.compareMonthYm.takeIf {
            it.isNotBlank() && runCatching { YearMonth.parse(it) }.isSuccess
        } ?: ym.minusMonths(1).toString()
        val compareMonth = YearMonth.parse(compareYm)
        val prevDates = (1..compareMonth.lengthOfMonth()).map { compareMonth.atDay(it) }
        val prevReports = prevDates.map { d ->
            buildDailyReport(
                dateIso = d.toString(),
                todayIso = todayIso,
                nowMinute = nowMinute,
                events = events,
                freestyle = freestyle,
                completions = completions,
                plannedLectures = plannedLectures,
                sleeps = sleeps,
                alarmOutcomes = alarmOutcomes,
                zone = zone,
                nowMs = nowMs,
                config = config
            )
        }
        val prevScoredReports = prevReports.filter { it.status == InsightDayStatus.SCORED && it.dailyScorePercent != null }
        val previousMonthAvgScore = prevScoredReports.mapNotNull { it.dailyScorePercent?.toDouble() }
            .takeIf { it.isNotEmpty() }?.average()?.roundToInt()
        val deltaFromPrevMonth = if (avgScorePercent != null && previousMonthAvgScore != null) {
            avgScorePercent - previousMonthAvgScore
        } else null

        val scoredCells = dayCells.filter { it.status == InsightDayStatus.SCORED && it.scorePercent != null }
        val bestDay = scoredCells.maxByOrNull { it.scorePercent ?: -1 }
        val worstDay = scoredCells.minByOrNull { it.scorePercent ?: 101 }

        var longestStreak = 0
        var curStreak = 0
        dayCells.forEach { cell ->
            if (cell.status == InsightDayStatus.SCORED && (cell.scorePercent ?: 0) >= 70) {
                curStreak++
                if (curStreak > longestStreak) longestStreak = curStreak
            } else if (cell.status == InsightDayStatus.SCORED) {
                curStreak = 0
            }
        }

        // Weekly summaries (chunked by 7-day blocks across the range)
        val weekChunks = dailyReports.chunked(7)
        val weeks = mutableListOf<WeekInsightSummary>()
        var prevWeekAvg: Int? = null
        weekChunks.forEachIndexed { idx, chunk ->
            val wkScored = chunk.filter { it.status == InsightDayStatus.SCORED && it.dailyScorePercent != null }
            val wkAvg = wkScored.mapNotNull { it.dailyScorePercent?.toDouble() }
                .takeIf { it.isNotEmpty() }?.average()?.roundToInt()
            val wkCompleted = chunk.sumOf { it.completedCount }
            val wkTotal = chunk.sumOf { it.totalPlannedCount }
            val wkCompPct = if (wkTotal > 0) ((wkCompleted.toDouble() / wkTotal) * 100.0).roundToInt() else null
            val firstDayNum = parseLocalDateSafe(chunk.first().dateIso)?.dayOfMonth ?: 1
            val lastDayNum = parseLocalDateSafe(chunk.last().dateIso)?.dayOfMonth ?: firstDayNum
            weeks += WeekInsightSummary(
                weekNumber = idx + 1,
                dateRangeLabel = "Days $firstDayNum–$lastDayNum",
                scoredDays = wkScored.size,
                inactiveDays = chunk.count { it.status == InsightDayStatus.INACTIVE },
                avgScorePercent = wkAvg,
                deltaFromPrevWeekPercent = if (wkAvg != null && prevWeekAvg != null) wkAvg - prevWeekAvg else null,
                productiveMinutes = chunk.sumOf { it.productiveMinutes },
                wastedMinutes = chunk.sumOf { it.wastedMinutes },
                completionPercent = wkCompPct
            )
            if (wkAvg != null) prevWeekAvg = wkAvg
        }

        val allRecords = dailyReports.flatMap { it.allRecords }
        val scopeEvents = events.filter { it.dateIso in dailyReports.map { d -> d.dateIso }.toSet() }
        val categoryBreakdowns = buildCategoryBreakdowns(allRecords, scopeEvents)

        val prevAllRecords = prevReports.flatMap { it.allRecords }
        val prevScopeEvents = events.filter { it.dateIso in prevReports.map { d -> d.dateIso }.toSet() }
        val prevCategoryMap = buildCategoryBreakdowns(prevAllRecords, prevScopeEvents).associateBy { it.key }

        val monthComparisons = categoryBreakdowns.map { cur ->
            val prev = prevCategoryMap[cur.key]
            val prevMins = prev?.totalMinutes ?: 0
            val curComp = cur.completionRatePercent
            val prevComp = prev?.completionRatePercent
            MonthlyCategoryComparison(
                key = cur.key,
                label = cur.label,
                currentMinutes = cur.totalMinutes,
                prevMinutes = prevMins,
                currentCompletionPercent = curComp,
                prevCompletionPercent = prevComp,
                deltaMinutes = cur.totalMinutes - prevMins,
                deltaCompletionPercent = if (curComp != null && prevComp != null) curComp - prevComp else null,
                currentNetPoints = cur.netPoints
            )
        }

        // Aggregate 24-hour rhythm across active days
        val hourlyRhythm = (0 until 24).map { h ->
            val hBuckets = dailyReports.filter { it.status == InsightDayStatus.SCORED }
                .mapNotNull { it.hourlyBuckets.getOrNull(h) }
                .filter { !it.isFuture }
            val amPm = if (h < 12) "AM" else "PM"
            val h12 = if (h % 12 == 0) 12 else h % 12
            HourlyActivityBucket(
                hour = h,
                label = "$h12:00 $amPm",
                shortLabel = "$h12${if (h < 12) "a" else "p"}",
                productiveMinutes = hBuckets.sumOf { it.productiveMinutes },
                leisureMinutes = hBuckets.sumOf { it.leisureMinutes },
                wastedMinutes = hBuckets.sumOf { it.wastedMinutes },
                isFuture = false,
                netPoints = hBuckets.sumOf { it.netPoints },
                records = emptyList()
            )
        }

        val weekdayScores = scoredReports.filter {
            val dow = parseLocalDateSafe(it.dateIso)?.dayOfWeek
            dow != null && dow != DayOfWeek.SATURDAY && dow != DayOfWeek.SUNDAY
        }.mapNotNull { it.dailyScorePercent?.toDouble() }
        val weekendScores = scoredReports.filter {
            val dow = parseLocalDateSafe(it.dateIso)?.dayOfWeek
            dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY
        }.mapNotNull { it.dailyScorePercent?.toDouble() }
        val weekdayAvg = weekdayScores.takeIf { it.isNotEmpty() }?.average()?.roundToInt()
        val weekendAvg = weekendScores.takeIf { it.isNotEmpty() }?.average()?.roundToInt()

        val completedTotal = dailyReports.sumOf { it.completedCount }
        val plannedTotal = dailyReports.sumOf { it.totalPlannedCount }
        val completionPct = if (plannedTotal > 0) ((completedTotal.toDouble() / plannedTotal) * 100.0).roundToInt().coerceIn(0, 100) else null

        val sleepDays = dailyReports.mapNotNull { it.sleepAlarm.sleepMinutes }
        val sleepAvg = sleepDays.takeIf { it.isNotEmpty() }?.average()?.roundToInt()
        val oversleepDays = dailyReports.count { (it.sleepAlarm.sleepMinutes ?: 0) > LumaScoring.SLEEP_LIMIT_MINUTES }
        val alarmStoppedTotal = dailyReports.sumOf { it.sleepAlarm.alarmStoppedCount }
        val alarmSnoozedTotal = dailyReports.sumOf { it.sleepAlarm.alarmSnoozedCount }
        val alarmMissedTotal = dailyReports.sumOf { it.sleepAlarm.alarmMissedCount }

        val findings = buildMonthlyFindings(
            scoredDays = scoredReports,
            weekdayAvg = weekdayAvg,
            weekendAvg = weekendAvg,
            hourlyRhythm = hourlyRhythm,
            sleepAvg = sleepAvg,
            oversleepDays = oversleepDays,
            alarmStoppedTotal = alarmStoppedTotal,
            alarmSnoozedTotal = alarmSnoozedTotal,
            categoryBreakdowns = categoryBreakdowns,
            deltaFromPrevMonth = deltaFromPrevMonth
        )

        return MonthlyInsightsReport(
            yearMonth = ym.toString(),
            rangeLabel = rangeLabel,
            compareYearMonth = compareYm,
            dayCells = dayCells,
            scoredDaysCount = scoredReports.size,
            inactiveDaysCount = inactiveDaysCount,
            noDataDaysCount = noDataDaysCount,
            avgScorePercent = avgScorePercent,
            previousMonthAvgScore = previousMonthAvgScore,
            deltaFromPrevMonth = deltaFromPrevMonth,
            bestDay = bestDay,
            worstDay = worstDay,
            longestStreak = longestStreak,
            completionRatePercent = completionPct,
            completedCount = completedTotal,
            totalPlannedCount = plannedTotal,
            totalProductiveMinutes = dailyReports.sumOf { it.productiveMinutes },
            totalPlannedMinutes = dailyReports.sumOf { it.plannedMinutes },
            totalUnplannedMinutes = dailyReports.sumOf { it.unplannedMinutes },
            totalWastedMinutes = dailyReports.sumOf { it.wastedMinutes },
            weeks = weeks,
            categoryBreakdowns = categoryBreakdowns,
            monthComparisons = monthComparisons,
            hourlyRhythm = hourlyRhythm,
            weekdayAvg = weekdayAvg,
            weekendAvg = weekendAvg,
            sleepAvgMinutes = sleepAvg,
            oversleepDaysCount = oversleepDays,
            alarmStoppedTotal = alarmStoppedTotal,
            alarmSnoozedTotal = alarmSnoozedTotal,
            alarmMissedTotal = alarmMissedTotal,
            findings = findings
        )
    }

    private fun buildCategoryBreakdowns(
        records: List<InsightDrillRecord>,
        events: List<CalendarEventEntity>
    ): List<CategoryInsightBreakdown> {
        val grouped = records.groupBy { it.categoryKey }
        val snoozesByCat = events.groupBy { "CAT_${EventCategory.fromNameOrDefault(it.category).name}" }
            .mapValues { (_, list) -> list.sumOf { it.snoozeCount } }
        val missedByCat = events.filter { !it.isCompleted }.groupBy { "CAT_${EventCategory.fromNameOrDefault(it.category).name}" }
            .mapValues { (_, list) -> list.count { it.startTimeMinutes != null } }

        return grouped.entries.map { (key, list) ->
            val first = list.first()
            val isFree = key.startsWith("FREE_")
            val plannedItems = list.filter { it.kind == "PLANNED" }
            val completedItems = plannedItems.filter { it.subtitle.contains("Completed") }
            val missedCount = if (isFree) 0 else (missedByCat[key] ?: 0)
            val totalCount = if (isFree) list.size else plannedItems.size.coerceAtLeast(list.size)
            val compPct = if (!isFree && plannedItems.isNotEmpty()) {
                ((completedItems.size.toDouble() / plannedItems.size) * 100.0).roundToInt().coerceIn(0, 100)
            } else null
            val plannedMins = plannedItems.sumOf { it.minutes }
            val unplannedMins = list.filter { it.kind == "FREESTYLE" || it.kind == "BYTEWISE" }.sumOf { it.minutes }
            val freestyleMins = list.filter { it.kind == "FREESTYLE" }.sumOf { it.minutes }
            val totalMins = plannedMins + unplannedMins
            val nonZeroCount = list.count { it.minutes > 0 }.coerceAtLeast(1)
            val groupLabel = when {
                isFree -> "Freestyle"
                key.startsWith("CAT_COLLEGE") || key == "CAT_ASSIGNMENT" || key == "CAT_REMINDER_COLLEGE" -> "College"
                key == "CAT_BYTEWISE" -> "Bytewise"
                key == "CAT_MOVIE" || key == "CAT_SERIES" || key == "CAT_BOOK" -> "Media"
                else -> "Personal & Tasks"
            }

            CategoryInsightBreakdown(
                key = key,
                label = first.categoryLabel,
                groupLabel = groupLabel,
                totalCount = totalCount,
                completedCount = if (isFree) list.size else completedItems.size,
                missedCount = missedCount,
                snoozedCount = snoozesByCat[key] ?: 0,
                plannedMinutes = plannedMins,
                unplannedMinutes = unplannedMins,
                freestyleMinutes = freestyleMins,
                netPoints = list.sumOf { it.points },
                completionRatePercent = compPct,
                avgSessionMinutes = if (totalMins > 0) totalMins / nonZeroCount else 0,
                bestActivityTitle = list.maxByOrNull { it.points }?.title,
                worstActivityTitle = list.minByOrNull { it.points }?.title,
                records = list.sortedByDescending { abs(it.points) }
            )
        }.sortedByDescending { abs(it.netPoints) + it.totalMinutes }
    }

    private fun buildDailyFindings(
        status: InsightDayStatus,
        scorePercent: Int?,
        rolling7Avg: Int?,
        productiveMinutes: Int,
        wastedMinutes: Int,
        blankHours: Int,
        completionRate: Int?,
        totalPlannedCount: Int,
        sleepMins: Int?,
        alarmSnoozed: Int,
        alarmMissed: Int,
        blockSummaries: List<BlockInsightSummary>
    ): List<InsightFinding> {
        val list = mutableListOf<InsightFinding>()
        if (status == InsightDayStatus.FUTURE) {
            list += InsightFinding("day_future", "FUTURE DATE", "Future date", "Predictions are hidden — metrics calculate only from elapsed hours.", "--", true)
            return list
        }
        if (status == InsightDayStatus.NO_DATA || status == InsightDayStatus.INACTIVE) {
            list += InsightFinding("day_nodata", "NO LOGS", "No recorded activity on this date", "Log tasks, freestyle sprints, or sleep to unlock deep daily telemetry.", "0 logs", false)
            return list
        }
        if (scorePercent != null && rolling7Avg != null && abs(scorePercent - rolling7Avg) >= 10) {
            val diff = scorePercent - rolling7Avg
            list += InsightFinding(
                id = "day_vs_7d",
                tag = "TREND VS 7D",
                title = if (diff > 0) "Running +$diff% above your 7-day average" else "Trailing ${abs(diff)}% behind your 7-day average",
                detail = "Today sits at $scorePercent% vs your $rolling7Avg% 7-day baseline.",
                metricBadge = "${if (diff > 0) "+" else ""}$diff%",
                tonePositive = diff > 0
            )
        }
        val activeBlocks = blockSummaries.filter { !it.isFuture && it.percent != null }
        val peakBlock = activeBlocks.maxByOrNull { it.percent ?: -1 }
        if (peakBlock != null && (peakBlock.percent ?: 0) >= 65) {
            list += InsightFinding(
                id = "day_peak",
                tag = "PEAK WINDOW",
                title = "Strongest execution during ${peakBlock.shortLabel} (${peakBlock.percent}%)",
                detail = "Your highest output block so far earned ${peakBlock.points.roundToInt()} pts.",
                metricBadge = "${peakBlock.percent}%",
                tonePositive = true
            )
        }
        if (totalPlannedCount >= 2 && completionRate != null) {
            list += InsightFinding(
                id = "day_exec",
                tag = "PLAN ADHERENCE",
                title = if (completionRate >= 75) "Crisp schedule follow-through ($completionRate%)" else "Scheduled plan slippage ($completionRate% done)",
                detail = "Completed $completionRate% of timed scheduled blocks today.",
                metricBadge = "$completionRate%",
                tonePositive = completionRate >= 70
            )
        }
        if (wastedMinutes >= 45 || blankHours >= 4) {
            list += InsightFinding(
                id = "day_leaks",
                tag = "ATTENTION AUDIT",
                title = "${wastedMinutes}m wasted • ${blankHours}h untracked",
                detail = "Converting even one untracked hour with a quick 25m focus sprint recovers score immediately.",
                metricBadge = "-${wastedMinutes}m",
                tonePositive = false
            )
        }
        if (sleepMins != null && (alarmSnoozed >= 2 || alarmMissed >= 1 || sleepMins > 480)) {
            list += InsightFinding(
                id = "day_sleep_alarm",
                tag = "MORNING SIGNAL",
                title = when {
                    alarmMissed > 0 -> "Missed alarm detected (${sleepMins / 60}h ${sleepMins % 60}m sleep)"
                    alarmSnoozed >= 2 -> "Snoozed alarm ${alarmSnoozed}x today"
                    else -> "Sleep crossed 8h target (${sleepMins / 60}h ${sleepMins % 60}m)"
                },
                detail = "Wake discipline directly shapes morning block momentum.",
                metricBadge = "${sleepMins / 60}h ${sleepMins % 60}m",
                tonePositive = false
            )
        }
        if (productiveMinutes >= 180) {
            list += InsightFinding(
                id = "day_deep_vol",
                tag = "DEEP OUTPUT",
                title = "${productiveMinutes / 60}h ${productiveMinutes % 60}m productive time logged",
                detail = "Sustained productive output across planned and freestyle blocks.",
                metricBadge = "${productiveMinutes}m",
                tonePositive = true
            )
        }
        return list.take(6)
    }

    private fun buildMonthlyFindings(
        scoredDays: List<DailyInsightsReport>,
        weekdayAvg: Int?,
        weekendAvg: Int?,
        hourlyRhythm: List<HourlyActivityBucket>,
        sleepAvg: Int?,
        oversleepDays: Int,
        alarmStoppedTotal: Int,
        alarmSnoozedTotal: Int,
        categoryBreakdowns: List<CategoryInsightBreakdown>,
        deltaFromPrevMonth: Int?
    ): List<InsightFinding> {
        val list = mutableListOf<InsightFinding>()
        // Statistical significance guard: require at least 3 scored days before claiming patterns
        if (scoredDays.size < 3) {
            list += InsightFinding(
                id = "m_sample_guard",
                tag = "INSUFFICIENT SAMPLE",
                title = "Log at least 3 active days for monthly pattern correlations",
                detail = "Currently ${scoredDays.size} active day(s) recorded — Luma refuses to invent patterns from sparse data.",
                metricBadge = "${scoredDays.size}/3 days",
                tonePositive = true
            )
            return list
        }

        deltaFromPrevMonth?.let { d ->
            if (abs(d) >= 5) {
                list += InsightFinding(
                    id = "m_delta",
                    tag = "MONTH-OVER-MONTH",
                    title = if (d > 0) "Up +$d% compared to comparison month" else "Down ${abs(d)}% compared to comparison month",
                    detail = "Average scored-day performance shifted by ${if (d > 0) "+" else ""}$d points.",
                    metricBadge = "${if (d > 0) "+" else ""}$d%",
                    tonePositive = d > 0
                )
            }
        }

        if (weekdayAvg != null && weekendAvg != null && scoredDays.size >= 5) {
            val gap = weekdayAvg - weekendAvg
            if (abs(gap) >= 10) {
                list += InsightFinding(
                    id = "m_wk_split",
                    tag = "WEEKEND VS WEEKDAY",
                    title = if (gap > 0) "Weekdays outperform weekends (+$gap%)" else "Weekends outperform weekdays (+${-gap}%)",
                    detail = "Mon–Fri averaged $weekdayAvg% while Sat–Sun averaged $weekendAvg%.",
                    metricBadge = "$weekdayAvg% / $weekendAvg%",
                    tonePositive = abs(gap) < 15
                )
            }
        }

        val peakHour = hourlyRhythm.filter { it.productiveMinutes > 0 }.maxByOrNull { it.productiveMinutes }
        if (peakHour != null && peakHour.productiveMinutes >= 60) {
            list += InsightFinding(
                id = "m_golden_hr",
                tag = "GOLDEN HOUR",
                title = "Peak focus hour: ${peakHour.label}",
                detail = "Logged ${peakHour.productiveMinutes} productive minutes during this hour across tracked days.",
                metricBadge = "${peakHour.productiveMinutes}m",
                tonePositive = true
            )
        }

        val peakWasteHour = hourlyRhythm.filter { it.wastedMinutes > 0 }.maxByOrNull { it.wastedMinutes }
        if (peakWasteHour != null && peakWasteHour.wastedMinutes >= 45) {
            list += InsightFinding(
                id = "m_leak_hr",
                tag = "DISTRACTION WINDOW",
                title = "Most distraction clusters around ${peakWasteHour.label}",
                detail = "${peakWasteHour.wastedMinutes}m of wasted activity fell in this hour — guard it with a Flash rule.",
                metricBadge = "${peakWasteHour.wastedMinutes}m",
                tonePositive = false
            )
        }

        if (alarmStoppedTotal + alarmSnoozedTotal >= 3) {
            val snoozedDaysScore = scoredDays.filter { it.sleepAlarm.alarmSnoozedCount > 0 }.mapNotNull { it.dailyScorePercent?.toDouble() }
            val crispDaysScore = scoredDays.filter { it.sleepAlarm.alarmStoppedCount > 0 && it.sleepAlarm.alarmSnoozedCount == 0 }.mapNotNull { it.dailyScorePercent?.toDouble() }
            if (snoozedDaysScore.size >= 2 && crispDaysScore.size >= 2) {
                val sAvg = snoozedDaysScore.average().roundToInt()
                val cAvg = crispDaysScore.average().roundToInt()
                list += InsightFinding(
                    id = "m_alarm_corr",
                    tag = "WAKE CORRELATION",
                    title = if (cAvg > sAvg) "No-snooze mornings average +${cAvg - sAvg}% higher days" else "Alarm response tracked across ${alarmStoppedTotal + alarmSnoozedTotal} rings",
                    detail = "Clean wake-up days averaged $cAvg% vs $sAvg% on snoozed mornings.",
                    metricBadge = "$cAvg% vs $sAvg%",
                    tonePositive = cAvg >= sAvg
                )
            }
        }

        if (sleepAvg != null && oversleepDays >= 2) {
            list += InsightFinding(
                id = "m_sleep",
                tag = "SLEEP CONSISTENCY",
                title = "Average sleep ${sleepAvg / 60}h ${sleepAvg % 60}m • $oversleepDays oversleep day(s)",
                detail = "Keeping sleep under 8h preserves early block momentum and avoids oversleep penalties.",
                metricBadge = "${sleepAvg / 60}h ${sleepAvg % 60}m",
                tonePositive = false
            )
        }

        categoryBreakdowns.firstOrNull { it.netPoints > 0 }?.let { topCat ->
            list += InsightFinding(
                id = "m_top_cat",
                tag = "TOP ENGINE",
                title = "${topCat.label} led with +${topCat.netPoints.roundToInt()} pts",
                detail = "Logged ${topCat.totalMinutes}m total" + (topCat.completionRatePercent?.let { " at $it% completion." } ?: "."),
                metricBadge = "+${topCat.netPoints.roundToInt()} pts",
                tonePositive = true
            )
        }

        return list.take(7)
    }

    private fun emptyDailyReport(
        dateIso: String,
        status: InsightDayStatus,
        nowMinute: Int,
        todayIso: String
    ): DailyInsightsReport {
        val emptyHours = (0 until 24).map { h ->
            val h12 = if (h % 12 == 0) 12 else h % 12
            val amPm = if (h < 12) "AM" else "PM"
            HourlyActivityBucket(
                hour = h,
                label = "$h12:00 $amPm",
                shortLabel = "$h12${if (h < 12) "a" else "p"}",
                productiveMinutes = 0,
                leisureMinutes = 0,
                wastedMinutes = 0,
                isFuture = dateIso > todayIso || (dateIso == todayIso && h * 60 >= nowMinute),
                netPoints = 0.0,
                records = emptyList()
            )
        }
        val emptyBlocks = LumaScoring.BLOCKS.mapIndexed { idx, (start, _) ->
            BlockInsightSummary(
                blockIndex = idx,
                label = LumaScoring.blockLabel(idx),
                shortLabel = blockShortLabels.getOrElse(idx) { "B${idx + 1}" },
                percent = null,
                points = 0.0,
                isFuture = dateIso > todayIso || (dateIso == todayIso && start >= nowMinute),
                records = emptyList()
            )
        }
        return DailyInsightsReport(
            dateIso = dateIso,
            status = status,
            dailyScorePercent = null,
            previousDayScorePercent = null,
            rolling7DayAvgPercent = null,
            earnedPoints = 0.0,
            lostPoints = 0.0,
            productiveMinutes = 0,
            plannedMinutes = 0,
            unplannedMinutes = 0,
            freestyleMinutes = 0,
            wastedMinutes = 0,
            blankHoursCount = 0,
            completedCount = 0,
            totalPlannedCount = 0,
            completionRatePercent = null,
            focusEfficiencyPercent = null,
            hourlyBuckets = emptyHours,
            blockSummaries = emptyBlocks,
            categoryBreakdowns = emptyList(),
            sleepAlarm = SleepAlarmDaySummary(null, 480, 0.0, 0.0, 0, 0, 0, emptyList()),
            topPositiveContributors = emptyList(),
            topNegativeDrains = emptyList(),
            findings = buildDailyFindings(status, null, null, 0, 0, 0, null, 0, null, 0, 0, emptyBlocks),
            allRecords = emptyList()
        )
    }
}

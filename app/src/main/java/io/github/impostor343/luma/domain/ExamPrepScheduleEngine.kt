package io.github.impostor343.luma.domain

import io.github.impostor343.luma.data.db.CalendarEventEntity
import io.github.impostor343.luma.data.db.ExamPlanEntity
import io.github.impostor343.luma.data.db.ExamPlanItemEntity
import io.github.impostor343.luma.data.db.SubjectEntity
import io.github.impostor343.luma.data.model.EventCategory
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.math.ceil

data class TimeInterval(
    val startMin: Int,
    val endMin: Int
) {
    fun overlaps(otherStart: Int, otherEnd: Int): Boolean =
        otherStart < endMin && otherEnd > startMin
}

data class ExamPrepScheduleConfig(
    val startDateIso: String? = null,
    val examDateIso: String? = null,
    val timeLimitLabel: String? = null,
    val dailyStudyMinutes: Int = 180,
    val dayStartMinute: Int = 18 * 60,
    val dayEndMinute: Int = 22 * 60,
    val breakMinutes: Int = 10,
    val allowedWeekdays: Set<Int> = (1..7).toSet(),
    val spreadMode: String = ExamPrepScheduleEngine.SPREAD_BALANCED,
    val includeExamDay: Boolean = false,
    val respectManualSlots: Boolean = true,
    val pinnedItemIds: Set<String> = emptySet(),
    val busyIntervalsByDate: Map<String, List<TimeInterval>> = emptyMap()
)

data class ExamPrepDayLoad(
    val dateIso: String,
    val sessionCount: Int,
    val totalMinutes: Int,
    val overloaded: Boolean
)

data class AutoScheduleResult(
    val items: List<ExamPlanItemEntity>,
    val warnings: List<String> = emptyList(),
    val overloadedDays: List<String> = emptyList(),
    val conflictShifts: Int = 0,
    val keptManualCount: Int = 0,
    val dayLoads: List<ExamPrepDayLoad> = emptyList()
)

data class ExamPrepMetrics(
    val totalItems: Int,
    val completedItems: Int,
    val scheduledItems: Int,
    val totalEstimatedMinutes: Int,
    val remainingMinutes: Int,
    val daysUntilExam: Int?,
    val recommendedDailyMinutes: Int,
    val overdueScheduledCount: Int,
    val scheduledDaysCount: Int
)

/**
 * Pure offline multi-day exam preparation scheduler and Calendar/Tasks synchronization builder.
 * Supports conflict avoidance against calendar events, active lectures, and other exam plans,
 * configurable daily study windows, allowed weekdays, break durations, spread modes,
 * pinned manual slots, time-limit horizons, and Revision/Mock buffer sessions.
 */
object ExamPrepScheduleEngine {

    const val EVENT_ID_PREFIX = "exam_prep_"
    const val EXAM_PREP_CUSTOM_TAG = "Exam Prep"

    const val SPREAD_BALANCED = "BALANCED"
    const val SPREAD_FRONTLOAD = "FRONTLOAD"
    const val SPREAD_URGENT = "URGENT"

    val SPREAD_MODES = listOf(SPREAD_BALANCED, SPREAD_FRONTLOAD, SPREAD_URGENT)
    val PRIORITIES = listOf("HIGH", "MEDIUM", "LOW")
    val PHASES = listOf("STUDY", "PRACTICE", "REVISION", "MOCK")
    val BREAK_OPTIONS = listOf(0, 5, 10, 15, 20, 30)

    fun linkedEventIdFor(itemId: String): String = "$EVENT_ID_PREFIX$itemId"

    fun isExamPrepEventId(eventId: String): Boolean = eventId.startsWith(EVENT_ID_PREFIX)

    fun extractItemIdFromEventId(eventId: String): String? =
        if (eventId.startsWith(EVENT_ID_PREFIX)) eventId.removePrefix(EVENT_ID_PREFIX) else null

    fun priorityRank(priority: String): Int = when (priority.uppercase()) {
        "HIGH" -> 0
        "LOW" -> 2
        else -> 1
    }

    fun phaseRank(phase: String): Int = when (phase.uppercase()) {
        "STUDY" -> 0
        "PRACTICE" -> 1
        "REVISION" -> 2
        "MOCK" -> 3
        else -> 0
    }

    fun phaseLabel(phase: String): String = when (phase.uppercase()) {
        "PRACTICE" -> "Practice"
        "REVISION" -> "Revision"
        "MOCK" -> "Mock Test"
        else -> "Study"
    }

    fun priorityLabel(priority: String): String = when (priority.uppercase()) {
        "HIGH" -> "High"
        "LOW" -> "Low"
        else -> "Medium"
    }

    fun spreadModeLabel(mode: String): String = when (mode.uppercase()) {
        SPREAD_FRONTLOAD -> "Finish Early"
        SPREAD_URGENT -> "Priority First"
        else -> "Balanced"
    }

    /**
     * Parses freeform or preset time-limit labels (e.g. "2 hrs", "1 day", "3 days", "1 week", "2 weeks")
     * into a day horizon count so plans without an explicit exam date stay bounded properly.
     */
    fun parseTimeLimitDays(label: String?): Int? {
        val raw = label?.trim()?.lowercase()?.takeIf { it.isNotBlank() } ?: return null
        val match = Regex("""(\d+)\s*(h|hr|hrs|hour|hours|d|day|days|w|wk|wks|week|weeks|m|mo|month|months)""").find(raw)
        if (match != null) {
            val num = match.groupValues[1].toIntOrNull()?.coerceAtLeast(1) ?: return null
            return when (match.groupValues[2]) {
                "h", "hr", "hrs", "hour", "hours" -> maxOf(1, ceil(num / 24.0).toInt())
                "d", "day", "days" -> num
                "w", "wk", "wks", "week", "weeks" -> num * 7
                "m", "mo", "month", "months" -> num * 30
                else -> null
            }
        }
        return when {
            "today" in raw -> 1
            "tomorrow" in raw -> 2
            "tonight" in raw -> 1
            "weekend" in raw -> 2
            else -> null
        }
    }

    /** Backwards-compatible wrapper returning only the scheduled item list. */
    fun autoSchedulePlan(
        plan: ExamPlanEntity,
        items: List<ExamPlanItemEntity>,
        todayIso: String,
        startDateOverrideIso: String? = null,
        dailyStudyMinutes: Int = plan.dailyStudyMinutes,
        defaultStartMinute: Int = plan.defaultStartMinute
    ): List<ExamPlanItemEntity> = autoSchedulePlanDetailed(
        plan = plan,
        items = items,
        todayIso = todayIso,
        config = ExamPrepScheduleConfig(
            startDateIso = startDateOverrideIso ?: plan.startDateIso,
            examDateIso = plan.examDateIso,
            timeLimitLabel = plan.timeLimitLabel,
            dailyStudyMinutes = dailyStudyMinutes,
            dayStartMinute = defaultStartMinute,
            dayEndMinute = maxOf(defaultStartMinute + dailyStudyMinutes.coerceIn(60, 480), 22 * 60).coerceAtMost(23 * 60 + 45)
        )
    ).items

    /**
     * Full conflict-aware, customizable multi-day scheduler returning detailed diagnostics.
     */
    fun autoSchedulePlanDetailed(
        plan: ExamPlanEntity,
        items: List<ExamPlanItemEntity>,
        todayIso: String,
        config: ExamPrepScheduleConfig
    ): AutoScheduleResult {
        if (items.isEmpty()) return AutoScheduleResult(items = emptyList())

        val today = runCatching { LocalDate.parse(todayIso) }.getOrElse { LocalDate.now(LumaTime.zone()) }
        val configuredStart = (config.startDateIso ?: plan.startDateIso)
            ?.takeIf { it.isNotBlank() }
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val startDate = if (configuredStart != null && !configuredStart.isBefore(today)) configuredStart else today

        val safeDailyBudget = config.dailyStudyMinutes.coerceIn(30, 720)
        val safeStartMin = config.dayStartMinute.coerceIn(4 * 60, 22 * 60 + 30)
        val safeEndMin = config.dayEndMinute.coerceIn(safeStartMin + 30, 23 * 60 + 55)
        val safeBreakMin = config.breakMinutes.coerceIn(0, 60)
        val allowedWeekdays = config.allowedWeekdays.filter { it in 1..7 }.toSet().ifEmpty { (1..7).toSet() }
        val windowCapacity = (safeEndMin - safeStartMin).coerceAtLeast(30)

        val warnings = mutableListOf<String>()
        if (safeDailyBudget > windowCapacity) {
            warnings += "Daily budget (${safeDailyBudget}m) is larger than your study window (${windowCapacity}m). Sessions will spill to the next day instead of piling up late at night."
        }

        val effectiveExamDate = (config.examDateIso ?: plan.examDateIso)
            ?.takeIf { it.isNotBlank() }
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        if (effectiveExamDate != null && effectiveExamDate.isBefore(today)) {
            warnings += "Exam date (${effectiveExamDate}) is in the past. Mapping sessions starting today."
        }

        // Separate pinned/kept manual slots from items we are allowed to re-map
        val keptManualIds = mutableSetOf<String>()
        val busyByDate = mutableMapOf<String, MutableList<TimeInterval>>()
        config.busyIntervalsByDate.forEach { (date, list) ->
            busyByDate[date] = list.map { TimeInterval(it.startMin.coerceIn(0, 24 * 60), it.endMin.coerceIn(0, 24 * 60)) }
                .filter { it.endMin > it.startMin }
                .toMutableList()
        }

        // Completed items with a slot remain locked; pinned pending items remain locked when respectManualSlots is on.
        items.forEach { item ->
            val hasSlot = !item.scheduledDateIso.isNullOrBlank() && item.startTimeMinutes != null
            val isPinned = item.id in config.pinnedItemIds
            val keepPendingManual = !item.isChecked && config.respectManualSlots && isPinned && hasSlot
            if (keepPendingManual) {
                keptManualIds += item.id
            }
            if ((item.isChecked || keepPendingManual) && hasSlot) {
                val dateIso = item.scheduledDateIso!!
                val s = item.startTimeMinutes!!
                val e = item.endTimeMinutes ?: (s + item.estimatedMinutes.coerceIn(15, 240))
                busyByDate.getOrPut(dateIso) { mutableListOf() }.add(TimeInterval(s, e))
            }
        }

        val spreadMode = config.spreadMode.uppercase()
        val pending = items
            .filter { !it.isChecked && it.id !in keptManualIds }
            .sortedWith(
                when (spreadMode) {
                    SPREAD_URGENT -> compareBy<ExamPlanItemEntity>(
                        { if (it.phase.uppercase() in listOf("REVISION", "MOCK")) 1 else 0 },
                        { priorityRank(it.priority) },
                        { phaseRank(it.phase) },
                        { it.sortOrder },
                        { it.id }
                    )
                    else -> compareBy<ExamPlanItemEntity>(
                        { phaseRank(it.phase) },
                        { priorityRank(it.priority) },
                        { it.sortOrder },
                        { it.id }
                    )
                }
            )

        if (pending.isEmpty()) {
            return AutoScheduleResult(
                items = items.map { existing ->
                    existing.copy(
                        linkedCalendarEventId = existing.linkedCalendarEventId
                            ?: if (!existing.scheduledDateIso.isNullOrBlank()) linkedEventIdFor(existing.id) else null
                    )
                },
                warnings = warnings,
                keptManualCount = keptManualIds.size
            )
        }

        val totalPendingMinutes = pending.sumOf { it.estimatedMinutes.coerceIn(15, 240) }
        val timeLimitDays = parseTimeLimitDays(config.timeLimitLabel ?: plan.timeLimitLabel)

        val rawEndDate: LocalDate = when {
            effectiveExamDate != null && effectiveExamDate.isAfter(startDate) ->
                if (config.includeExamDay) effectiveExamDate else effectiveExamDate.minusDays(1L)
            effectiveExamDate != null -> startDate
            timeLimitDays != null -> startDate.plusDays((timeLimitDays - 1).coerceAtLeast(0).toLong())
            else -> {
                val effectiveCap = minOf(safeDailyBudget, windowCapacity).coerceAtLeast(30)
                val neededDays = ceil(totalPendingMinutes.toDouble() / effectiveCap.toDouble())
                    .toLong()
                    .coerceAtLeast(1L)
                startDate.plusDays(neededDays - 1L)
            }
        }

        val hasHardDeadline = effectiveExamDate != null && !effectiveExamDate.isBefore(today)
        var allowedDays = collectAllowedDates(startDate, rawEndDate, allowedWeekdays)
        if (allowedDays.isEmpty()) {
            allowedDays = listOf(startDate)
            warnings += "No allowed study days fit before your target date — falling back to $startDate."
        }

        // If no hard exam deadline, expand days further so we never drop or pile sessions past windowEnd
        val maxSearchHorizonDate = if (hasHardDeadline) rawEndDate else startDate.plusDays(120)
        val dayCount = allowedDays.size.coerceAtLeast(1)
        val effectiveDailyCap = when (spreadMode) {
            SPREAD_FRONTLOAD -> minOf(safeDailyBudget, windowCapacity).coerceAtLeast(30)
            SPREAD_URGENT -> maxOf(30, minOf(windowCapacity, ceil(totalPendingMinutes.toDouble() / dayCount.toDouble()).toInt()))
            else -> { // BALANCED
                val evenTarget = ceil(totalPendingMinutes.toDouble() / dayCount.toDouble()).toInt().coerceAtLeast(30)
                minOf(windowCapacity, maxOf(evenTarget, minOf(safeDailyBudget, evenTarget + 30)))
            }
        }

        val scheduledById = mutableMapOf<String, ExamPlanItemEntity>()
        val loadMinutesByDate = mutableMapOf<String, Int>()
        val sessionCountByDate = mutableMapOf<String, Int>()
        var conflictShifts = 0
        var overflowCount = 0
        val now = System.currentTimeMillis()

        // Seed existing kept manual items into load counters
        items.filter { it.id in keptManualIds && !it.scheduledDateIso.isNullOrBlank() }.forEach { m ->
            val d = m.scheduledDateIso!!
            loadMinutesByDate[d] = (loadMinutesByDate[d] ?: 0) + m.estimatedMinutes.coerceIn(15, 240)
            sessionCountByDate[d] = (sessionCountByDate[d] ?: 0) + 1
        }

        // Pre-compute target day order index cursor for balanced/urgent spread
        var dayCursorIdx = 0
        val availableDays = allowedDays.toMutableList()

        fun ensureNextDayAfter(last: LocalDate): LocalDate? {
            var probe = last.plusDays(1)
            while (!probe.isAfter(maxSearchHorizonDate)) {
                if (probe.dayOfWeek.value in allowedWeekdays) {
                    availableDays.add(probe)
                    return probe
                }
                probe = probe.plusDays(1)
            }
            return null
        }

        for (item in pending) {
            val dur = item.estimatedMinutes.coerceIn(15, 240)
            val effectiveDur = dur.coerceAtMost(windowCapacity)

            // Reserve Revision & Mock items toward the final allowed days in BALANCED/URGENT modes
            val isEndPhase = item.phase.uppercase() in listOf("REVISION", "MOCK")
            val preferredStartIdx = when {
                isEndPhase && availableDays.size >= 3 && spreadMode != SPREAD_FRONTLOAD ->
                    maxOf(dayCursorIdx, (availableDays.size - 2).coerceAtLeast(0))
                else -> dayCursorIdx.coerceIn(0, availableDays.lastIndex)
            }

            var placedDate: LocalDate? = null
            var placedSlot: TimeInterval? = null
            var shiftedForConflict = false

            var idx = preferredStartIdx
            while (idx < availableDays.size) {
                val candidateDate = availableDays[idx]
                val dateIso = candidateDate.toString()
                val currentLoad = loadMinutesByDate[dateIso] ?: 0
                val respectCap = idx < availableDays.lastIndex || !hasHardDeadline
                val withinBudget = if (respectCap) {
                    currentLoad == 0 || currentLoad + effectiveDur <= effectiveDailyCap
                } else {
                    true
                }

                if (withinBudget) {
                    val existingBusy = busyByDate[dateIso].orEmpty()
                    val slotResult = findFreeSlot(
                        dayStartMin = safeStartMin,
                        dayEndMin = safeEndMin,
                        durationMin = effectiveDur,
                        breakMin = safeBreakMin,
                        busyIntervals = existingBusy
                    )
                    if (slotResult != null) {
                        placedDate = candidateDate
                        placedSlot = slotResult.first
                        shiftedForConflict = slotResult.second
                        if (spreadMode != SPREAD_FRONTLOAD && !isEndPhase) {
                            dayCursorIdx = idx
                            if (currentLoad + effectiveDur >= effectiveDailyCap && idx < availableDays.lastIndex) {
                                dayCursorIdx = idx + 1
                            }
                        } else if (spreadMode == SPREAD_FRONTLOAD && currentLoad + effectiveDur >= safeDailyBudget && idx < availableDays.lastIndex) {
                            dayCursorIdx = idx + 1
                        }
                        break
                    }
                }
                idx++
            }

            // If no slot found in initial days, extend forward when no hard deadline
            if (placedDate == null && !hasHardDeadline) {
                var nextDay = ensureNextDayAfter(availableDays.last())
                while (nextDay != null && placedDate == null) {
                    val dateIso = nextDay.toString()
                    val slotResult = findFreeSlot(
                        dayStartMin = safeStartMin,
                        dayEndMin = safeEndMin,
                        durationMin = effectiveDur,
                        breakMin = safeBreakMin,
                        busyIntervals = busyByDate[dateIso].orEmpty()
                    )
                    if (slotResult != null) {
                        placedDate = nextDay
                        placedSlot = slotResult.first
                        shiftedForConflict = slotResult.second
                        break
                    }
                    nextDay = ensureNextDayAfter(nextDay)
                }
            }

            // Final pass across ALL allowed days (ignoring daily cap, still honoring [dayStart, dayEnd] & conflicts)
            if (placedDate == null) {
                for (candidateDate in availableDays.sortedBy { loadMinutesByDate[it.toString()] ?: 0 }) {
                    val dateIso = candidateDate.toString()
                    val slotResult = findFreeSlot(
                        dayStartMin = safeStartMin,
                        dayEndMin = safeEndMin,
                        durationMin = effectiveDur,
                        breakMin = safeBreakMin,
                        busyIntervals = busyByDate[dateIso].orEmpty()
                    )
                    if (slotResult != null) {
                        placedDate = candidateDate
                        placedSlot = slotResult.first
                        shiftedForConflict = slotResult.second
                        break
                    }
                }
            }

            if (placedDate != null && placedSlot != null) {
                val dateIso = placedDate.toString()
                if (shiftedForConflict) conflictShifts++
                busyByDate.getOrPut(dateIso) { mutableListOf() }.add(placedSlot)
                loadMinutesByDate[dateIso] = (loadMinutesByDate[dateIso] ?: 0) + dur
                sessionCountByDate[dateIso] = (sessionCountByDate[dateIso] ?: 0) + 1
                scheduledById[item.id] = item.copy(
                    scheduledDateIso = dateIso,
                    startTimeMinutes = placedSlot.startMin,
                    endTimeMinutes = placedSlot.endMin,
                    linkedCalendarEventId = linkedEventIdFor(item.id),
                    updatedAt = now
                )
            } else {
                // Hard deadline window is completely full — leave date unassigned and warn instead of clamping to 11:55 PM
                overflowCount++
                scheduledById[item.id] = item.copy(
                    scheduledDateIso = null,
                    startTimeMinutes = null,
                    endTimeMinutes = null,
                    updatedAt = now
                )
            }
        }

        if (overflowCount > 0) {
            warnings += "$overflowCount session${if (overflowCount == 1) "" else "s"} couldn't fit inside your study window before the exam date without overlapping existing events. Widen your study window or enable more days."
        }
        if (timeLimitDays != null && effectiveExamDate == null) {
            warnings += "Using target horizon of $timeLimitDays day${if (timeLimitDays == 1) "" else "s"} from \"${config.timeLimitLabel ?: plan.timeLimitLabel}\"."
        }

        val finalItems = items.map { existing ->
            scheduledById[existing.id] ?: existing.copy(
                linkedCalendarEventId = existing.linkedCalendarEventId
                    ?: if (!existing.scheduledDateIso.isNullOrBlank()) linkedEventIdFor(existing.id) else null
            )
        }

        val dayLoads = finalItems
            .filter { !it.isChecked && !it.scheduledDateIso.isNullOrBlank() }
            .groupBy { it.scheduledDateIso!! }
            .toSortedMap()
            .map { (dateIso, dayItems) ->
                val mins = dayItems.sumOf { it.estimatedMinutes.coerceIn(15, 240) }
                ExamPrepDayLoad(
                    dateIso = dateIso,
                    sessionCount = dayItems.size,
                    totalMinutes = mins,
                    overloaded = mins > safeDailyBudget
                )
            }

        val overloadedDays = dayLoads.filter { it.overloaded }.map { it.dateIso }
        if (overloadedDays.isNotEmpty()) {
            warnings += "${overloadedDays.size} day${if (overloadedDays.size == 1) "" else "s"} exceed your ${safeDailyBudget}m daily study budget."
        }

        return AutoScheduleResult(
            items = finalItems,
            warnings = warnings,
            overloadedDays = overloadedDays,
            conflictShifts = conflictShifts,
            keptManualCount = keptManualIds.size,
            dayLoads = dayLoads
        )
    }

    private fun collectAllowedDates(
        start: LocalDate,
        end: LocalDate,
        allowedWeekdays: Set<Int>
    ): List<LocalDate> {
        if (end.isBefore(start)) return emptyList()
        val result = mutableListOf<LocalDate>()
        var cursor = start
        while (!cursor.isAfter(end)) {
            if (cursor.dayOfWeek.value in allowedWeekdays) {
                result.add(cursor)
            }
            cursor = cursor.plusDays(1)
        }
        return result
    }

    /**
     * Scans `[dayStartMin, dayEndMin]` in order for the earliest free interval of length [durationMin],
     * respecting [busyIntervals] and adding [breakMin] gaps around existing sessions.
     * Returns `Pair(interval, shiftedDueToConflict)` or null if the day cannot fit it.
     */
    private fun findFreeSlot(
        dayStartMin: Int,
        dayEndMin: Int,
        durationMin: Int,
        breakMin: Int,
        busyIntervals: List<TimeInterval>
    ): Pair<TimeInterval, Boolean>? {
        val sortedBusy = busyIntervals
            .filter { it.endMin > dayStartMin && it.startMin < dayEndMin }
            .sortedBy { it.startMin }

        var cursor = dayStartMin
        var shifted = false
        for (busy in sortedBusy) {
            val bufferedStart = (busy.startMin - breakMin).coerceAtLeast(0)
            val bufferedEnd = (busy.endMin + breakMin).coerceAtMost(24 * 60)
            if (cursor + durationMin <= bufferedStart) {
                return TimeInterval(cursor, cursor + durationMin) to shifted
            }
            // If cursor overlaps the busy slot itself (ignoring trailing break), push past it
            if (cursor < bufferedEnd && cursor + durationMin > bufferedStart) {
                if (busy.overlaps(cursor, cursor + durationMin)) {
                    shifted = true
                }
                cursor = maxOf(cursor, bufferedEnd)
            }
        }
        return if (cursor + durationMin <= dayEndMin) {
            TimeInterval(cursor, cursor + durationMin) to shifted
        } else {
            null
        }
    }

    /**
     * Generates optional Revision and Mock Test buffer items if not already present in [existingItems].
     */
    fun buildRevisionAndMockBufferItems(
        plan: ExamPlanEntity,
        existingItems: List<ExamPlanItemEntity>,
        includeRevision: Boolean,
        revisionDays: Int = 1,
        includeMock: Boolean
    ): List<ExamPlanItemEntity> {
        val now = System.currentTimeMillis()
        var nextOrder = (existingItems.maxOfOrNull { it.sortOrder } ?: -1) + 1
        val created = mutableListOf<ExamPlanItemEntity>()

        if (includeRevision && existingItems.none { it.phase.uppercase() == "REVISION" }) {
            val count = revisionDays.coerceIn(1, 3)
            repeat(count) { idx ->
                val label = if (count == 1) "Full Syllabus Revision" else "Revision Day ${idx + 1}"
                created += ExamPlanItemEntity(
                    id = "epi_rev_${UUID.randomUUID().toString().take(8)}",
                    planId = plan.id,
                    itemType = "TOPIC",
                    title = label,
                    subjectId = plan.subjectId,
                    phase = "REVISION",
                    priority = "HIGH",
                    estimatedMinutes = 90,
                    sortOrder = nextOrder++,
                    updatedAt = now
                )
            }
        }

        if (includeMock && existingItems.none { it.phase.uppercase() == "MOCK" }) {
            created += ExamPlanItemEntity(
                id = "epi_mock_${UUID.randomUUID().toString().take(8)}",
                planId = plan.id,
                itemType = "TOPIC",
                title = "Timed Mock Test & Error Review",
                subjectId = plan.subjectId,
                phase = "MOCK",
                priority = "HIGH",
                estimatedMinutes = 120,
                sortOrder = nextOrder++,
                updatedAt = now
            )
        }

        return created
    }

    /**
     * Builds the Calendar/Tasks event corresponding to one scheduled Exam Plan session.
     * Uses EventCategory.READING ("Study") with customTag "Exam Prep" so study sessions
     * never pollute the real Exams list in CollegeScreen.
     */
    fun buildCalendarEventForItem(
        plan: ExamPlanEntity,
        item: ExamPlanItemEntity,
        subject: SubjectEntity? = null
    ): CalendarEventEntity? {
        if (!plan.syncToTasks) return null
        val dateIso = item.scheduledDateIso?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val start = item.startTimeMinutes ?: plan.defaultStartMinute.coerceIn(0, 23 * 60 + 30)
        val dur = item.estimatedMinutes.coerceIn(15, 240)
        val end = (item.endTimeMinutes ?: (start + dur)).coerceIn(start + 15, 23 * 60 + 55)

        val subjectTag = subject?.let { it.initials.ifBlank { it.code.ifBlank { it.name.take(12) } } }
        val prefix = listOfNotNull(
            subjectTag?.takeIf { it.isNotBlank() },
            phaseLabel(item.phase)
        ).joinToString(" • ")

        val notesParts = buildList {
            add("Exam Plan: ${plan.title}")
            add("Phase: ${phaseLabel(item.phase)} • Priority: ${priorityLabel(item.priority)} • Est. ${dur}m")
            if (!plan.examDateIso.isNullOrBlank()) add("Exam Date: ${plan.examDateIso}")
            if (item.tagsCsv.isNotBlank()) add("Tags: ${item.tagsCsv}")
            if (item.notes.isNotBlank()) add(item.notes)
        }

        val now = System.currentTimeMillis()
        return CalendarEventEntity(
            id = item.linkedCalendarEventId?.takeIf { it.isNotBlank() } ?: linkedEventIdFor(item.id),
            title = if (prefix.isNotBlank()) "[$prefix] ${item.title}" else "${plan.title}: ${item.title}",
            category = EventCategory.READING.name,
            customTag = EXAM_PREP_CUSTOM_TAG,
            dateIso = dateIso,
            startTimeMinutes = start,
            endTimeMinutes = end,
            location = subject?.name.orEmpty(),
            description = notesParts.joinToString("\n"),
            isCompleted = item.isChecked,
            completedAt = if (item.isChecked) now else null,
            isDeadline = false,
            subjectId = item.subjectId ?: plan.subjectId,
            semesterId = subject?.semesterId,
            colorHexOverride = subject?.colorHex?.takeIf { it.isNotBlank() },
            createdAt = now,
            updatedAt = now
        )
    }

    fun computePlanMetrics(
        plan: ExamPlanEntity,
        items: List<ExamPlanItemEntity>,
        todayIso: String,
        allowedWeekdays: Set<Int> = (1..7).toSet(),
        includeExamDay: Boolean = false
    ): ExamPrepMetrics {
        val today = runCatching { LocalDate.parse(todayIso) }.getOrElse { LocalDate.now(LumaTime.zone()) }
        val configuredStart = plan.startDateIso?.takeIf { it.isNotBlank() }
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val effectiveStart = if (configuredStart != null && configuredStart.isAfter(today)) configuredStart else today

        val total = items.size
        val completed = items.count { it.isChecked }
        val scheduled = items.count { !it.scheduledDateIso.isNullOrBlank() }
        val totalMins = items.sumOf { it.estimatedMinutes.coerceIn(15, 240) }
        val remainingMins = items.filter { !it.isChecked }.sumOf { it.estimatedMinutes.coerceIn(15, 240) }

        val examDate = plan.examDateIso?.takeIf { it.isNotBlank() }
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val daysUntil = examDate?.let { ChronoUnit.DAYS.between(today, it).toInt() }
        val studyDaysAvailable = when {
            examDate != null -> {
                if (examDate.isBefore(effectiveStart)) 1
                else {
                    val lastStudy = if (includeExamDay || !examDate.isAfter(effectiveStart)) examDate else examDate.minusDays(1)
                    collectAllowedDates(effectiveStart, lastStudy, allowedWeekdays).size.coerceAtLeast(1)
                }
            }
            else -> parseTimeLimitDays(plan.timeLimitLabel) ?: 1
        }
        val recommendedDaily = if (remainingMins <= 0) 0 else ceil(remainingMins.toDouble() / studyDaysAvailable.toDouble()).toInt()
        val overdue = items.count { !it.isChecked && !it.scheduledDateIso.isNullOrBlank() && it.scheduledDateIso < todayIso }
        val distinctDays = items.mapNotNull { it.scheduledDateIso?.takeIf { d -> d.isNotBlank() } }.distinct().size

        return ExamPrepMetrics(
            totalItems = total,
            completedItems = completed,
            scheduledItems = scheduled,
            totalEstimatedMinutes = totalMins,
            remainingMinutes = remainingMins,
            daysUntilExam = daysUntil,
            recommendedDailyMinutes = recommendedDaily,
            overdueScheduledCount = overdue,
            scheduledDaysCount = distinctDays
        )
    }
}

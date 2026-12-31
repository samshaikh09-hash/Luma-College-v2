package io.github.impostor343.luma.domain

import io.github.impostor343.luma.data.db.AttendanceRecordEntity
import io.github.impostor343.luma.data.db.CalendarEventEntity
import io.github.impostor343.luma.data.db.DiaryEntryEntity
import io.github.impostor343.luma.data.db.FreestyleLogEntity
import io.github.impostor343.luma.data.db.ReviewEntity
import io.github.impostor343.luma.data.model.AttendanceStatus
import io.github.impostor343.luma.data.model.EventCategory
import io.github.impostor343.luma.data.model.FreestyleActivityType
import io.github.impostor343.luma.data.model.MainCategory
import io.github.impostor343.luma.scoring.LumaScoringInput
import io.github.impostor343.luma.scoring.SleepRecord
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

enum class RecapActionType {
    MOVE_OVERDUE_TODAY,
    OPEN_CALENDAR,
    OPEN_COLLEGE,
    LOG_SLEEP,
    START_FOCUS_SPRINT,
    WRITE_DIARY
}

enum class RecapTone {
    POSITIVE,
    WARNING,
    NEUTRAL
}

data class RecapWin(
    val id: String,
    val title: String,
    val detail: String,
    val badge: String
)

data class RecapImprovement(
    val id: String,
    val title: String,
    val detail: String,
    val actionLabel: String? = null,
    val actionType: RecapActionType? = null,
    val priority: Int = 1
)

data class RecapSituationalNote(
    val id: String,
    val tag: String,
    val headline: String,
    val detail: String,
    val tone: RecapTone = RecapTone.NEUTRAL
)

data class DailyRecapSummary(
    val dateIso: String,
    val dailyScorePercent: Int,
    val monthlyScorePercent: Int,
    val completedBlocksToday: Int,
    val totalScheduledToday: Int,
    val earlyFinishesToday: Int,
    val attendedLecturesToday: Int,
    val absentLecturesToday: Int,
    val studyMinutesToday: Int,
    val leisureMinutesToday: Int,
    val sleepDurationMinutes: Int?,
    val overdueCount: Int,
    val diaryWrittenToday: Boolean,
    val reviewsWrittenToday: Int,
    val streakDays: Int,
    val coachingHeadline: String,
    val wins: List<RecapWin>,
    val improvements: List<RecapImprovement>,
    val dayVibeTag: String = "Balanced Day",
    val coachingCommentary: String = "",
    val situationalNotes: List<RecapSituationalNote> = emptyList(),
    val wastedMinutesToday: Int = 0,
    val snoozedCountToday: Int = 0,
    val missedBlocksToday: Int = 0,
    val remainingBlocksToday: Int = 0
)

object DailyRecapEngine {

    private val studyFreestyleTypes = setOf(
        FreestyleActivityType.READING.name,
        FreestyleActivityType.LEARNING.name
    )

    private val wastedFreestyleTypes = setOf(
        FreestyleActivityType.SOCIAL_MEDIA.name,
        FreestyleActivityType.DOOMSCROLLING.name,
        FreestyleActivityType.DID_NOTHING.name
    )

    private val leisureFreestyleTypes = setOf(
        FreestyleActivityType.MOVIES.name,
        FreestyleActivityType.SERIES.name,
        FreestyleActivityType.SOCIAL_MEDIA.name,
        FreestyleActivityType.DOOMSCROLLING.name,
        FreestyleActivityType.DID_NOTHING.name
    )

    fun buildRecap(
        todayIso: String,
        nowMinute: Int,
        dailyScorePercent: Int,
        monthlyScorePercent: Int,
        events: List<CalendarEventEntity>,
        freestyleLogs: List<FreestyleLogEntity>,
        sleepRecords: List<SleepRecord>,
        sleepActive: Boolean,
        subjectAttendances: List<SubjectAttendanceSummary>,
        todayAttendance: List<AttendanceRecordEntity>,
        diaryEntries: List<DiaryEntryEntity>,
        reviews: List<ReviewEntity>,
        bytewiseCompletedTodayCount: Int = 0,
        zone: ZoneId = LumaTime.zone()
    ): DailyRecapSummary {
        val today = runCatching { LocalDate.parse(todayIso) }.getOrElse { LocalDate.now(zone) }

        val nonMarkerTodayEvents = events.filter {
            it.dateIso == todayIso && !DayViewHelpers.isDiaryCalendarMarker(it)
        }
        val trackableToday = nonMarkerTodayEvents.filter {
            val cat = EventCategory.fromNameOrDefault(it.category)
            cat.main != MainCategory.EVENT && LumaScoringInput.countsForProgress(it.category)
        }
        val completedToday = trackableToday.count { it.isCompleted }
        val earlyFinishes = trackableToday.count { evt ->
            if (!evt.isCompleted || !evt.earlyFinishEnabled) return@count false
            val end = evt.endTimeMinutes ?: return@count false
            val completedAt = evt.completedAt ?: return@count false
            val doneMin = Instant.ofEpochMilli(completedAt).atZone(zone).let { it.hour * 60 + it.minute }
            doneMin < end
        }
        val missedToday = trackableToday.filter { evt ->
            if (evt.isCompleted) return@filter false
            val start = evt.startTimeMinutes ?: return@filter false
            val end = evt.endTimeMinutes?.takeIf { it > start } ?: (start + 30)
            end <= nowMinute
        }
        val remainingToday = trackableToday.filter { evt ->
            if (evt.isCompleted) return@filter false
            val start = evt.startTimeMinutes ?: return@filter true
            val end = evt.endTimeMinutes?.takeIf { it > start } ?: (start + 30)
            end > nowMinute
        }
        val snoozedToday = nonMarkerTodayEvents.sumOf { it.snoozeCount.coerceAtLeast(0) }

        val attendedToday = todayAttendance.count { it.dateIso == todayIso && it.status == AttendanceStatus.ATTENDED.name }
        val absentToday = todayAttendance.count { it.dateIso == todayIso && it.status == AttendanceStatus.ABSENT.name }
        val totalAttendanceToday = attendedToday + absentToday

        val todayLogs = freestyleLogs.filter { it.dateIso == todayIso }
        val studyMinsFreestyle = todayLogs.filter { it.activityType in studyFreestyleTypes }.sumOf { it.durationMinutes }
        val scheduledStudyMins = nonMarkerTodayEvents
            .filter {
                it.isCompleted && (
                    it.category == EventCategory.READING.name ||
                        it.category == EventCategory.BOOK.name ||
                        it.category == EventCategory.BYTEWISE.name ||
                        it.category == EventCategory.ASSIGNMENT.name ||
                        it.category == EventCategory.PROJECT.name
                    )
            }
            .sumOf {
                val s = it.startTimeMinutes
                val e = it.endTimeMinutes
                if (s != null && e != null && e > s) (e - s) else 30
            }
        val totalStudyMins = studyMinsFreestyle + scheduledStudyMins
        val leisureMins = todayLogs.filter { it.activityType in leisureFreestyleTypes }.sumOf { it.durationMinutes }
        val wastedMins = todayLogs.filter { it.activityType in wastedFreestyleTypes }.sumOf { it.durationMinutes }
        val personalFreestyleMins = todayLogs.filter { it.activityType == FreestyleActivityType.PERSONAL.name }.sumOf { it.durationMinutes }
        val plannedMediaMins = nonMarkerTodayEvents
            .filter { it.isCompleted && (it.category == EventCategory.MOVIE.name || it.category == EventCategory.SERIES.name) }
            .sumOf {
                val s = it.startTimeMinutes
                val e = it.endTimeMinutes
                if (s != null && e != null && e > s) (e - s) else 60
            }

        // Sleep ending today (or overlapping into today morning)
        val todayStartMs = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val tomorrowStartMs = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val sleepMinsToday = sleepRecords
            .filter { it.wakeMs != null && it.wakeMs in todayStartMs until tomorrowStartMs }
            .sumOf { (((it.wakeMs ?: 0L) - it.startMs).coerceAtLeast(0L) / 60_000L).toInt() }
            .takeIf { it > 0 }

        val overdueEvents = events.filter {
            !it.isCompleted &&
                !DayViewHelpers.isDiaryCalendarMarker(it) &&
                it.dateIso < todayIso &&
                EventCategory.fromNameOrDefault(it.category).main != MainCategory.EVENT
        }.sortedBy { it.dateIso }

        val diaryToday = diaryEntries.any { it.dateIso == todayIso }
        val reviewsToday = reviews.count { it.dateIso == todayIso }

        val streakDays = computeMomentumStreak(
            today = today,
            events = events,
            freestyleLogs = freestyleLogs,
            diaryEntries = diaryEntries
        )

        val upcomingDueEvents = events
            .filter {
                !it.isCompleted &&
                    !DayViewHelpers.isDiaryCalendarMarker(it) &&
                    it.dateIso in todayIso..today.plusDays(2).toString() &&
                    (it.isDeadline ||
                        it.category == EventCategory.COLLEGE_EXAM.name ||
                        it.category == EventCategory.ASSIGNMENT.name ||
                        it.category == EventCategory.DEADLINE.name)
            }
            .sortedBy { it.dateIso }
        val upcomingDue = upcomingDueEvents.firstOrNull()

        val atRiskSubjects = subjectAttendances
            .filter { it.summary.totalConducted > 0 && it.summary.isBelowThreshold }
            .sortedBy { it.summary.percentage }
        val atRiskSubject = atRiskSubjects.firstOrNull()
        val borderlineSubject = subjectAttendances
            .filter {
                it.summary.totalConducted >= 3 &&
                    !it.summary.isBelowThreshold &&
                    it.summary.skippableLectures == 0
            }
            .minByOrNull { it.summary.percentage }
        val safestSubject = subjectAttendances
            .filter { it.summary.totalConducted >= 3 && it.summary.skippableLectures >= 2 }
            .maxByOrNull { it.summary.skippableLectures }

        // -----------------------------------------------------------------
        // WINS (Preserving core IDs while adding rich situational detail)
        // -----------------------------------------------------------------
        val wins = buildList {
            if (completedToday > 0) {
                val allDone = trackableToday.isNotEmpty() && completedToday == trackableToday.size
                val ratioText = if (trackableToday.isNotEmpty()) "$completedToday/${trackableToday.size}" else "$completedToday"
                add(
                    RecapWin(
                        id = "win_tasks",
                        title = if (allDone) {
                            "Cleared all $completedToday planned block${if (completedToday == 1) "" else "s"}"
                        } else {
                            "Completed $ratioText scheduled block${if (completedToday == 1) "" else "s"}"
                        },
                        detail = when {
                            earlyFinishes > 0 -> "Includes $earlyFinishes finished ahead of schedule — crisp execution."
                            allDone && snoozedToday == 0 -> "100% completion rate today without hitting snooze once."
                            allDone -> "Everything planned on today's timeline is checked off."
                            remainingToday.isNotEmpty() -> "Solid traction with ${remainingToday.size} block(s) still ahead."
                            else -> "Kept momentum moving on today's agenda."
                        },
                        badge = when {
                            earlyFinishes > 0 -> "$earlyFinishes early"
                            allDone -> "100%"
                            else -> "Done"
                        }
                    )
                )
            }
            if (totalStudyMins > 0 || bytewiseCompletedTodayCount > 0) {
                val parts = buildList {
                    if (totalStudyMins > 0) add(formatDuration(totalStudyMins))
                    if (bytewiseCompletedTodayCount > 0) add("$bytewiseCompletedTodayCount Bytewise")
                }.joinToString(" • ")
                val title = when {
                    totalStudyMins >= 180 -> "Deep study marathon (${formatDuration(totalStudyMins)})"
                    totalStudyMins >= 120 -> "Deep work flow (${formatDuration(totalStudyMins)})"
                    else -> "Focused learning time logged"
                }
                add(
                    RecapWin(
                        id = "win_focus",
                        title = title,
                        detail = when {
                            totalStudyMins >= 120 && wastedMins <= 20 ->
                                "Invested $parts into deep study with minimal digital distraction."
                            bytewiseCompletedTodayCount >= 2 ->
                                "Invested $parts — staying consistent across multiple Bytewise sessions."
                            else -> "Invested $parts into study, reading, or skill work today."
                        },
                        badge = if (totalStudyMins >= 60) "${totalStudyMins}m" else "Focus"
                    )
                )
            }
            if (attendedToday > 0) {
                val attDetail = when {
                    absentToday == 0 && atRiskSubject == null ->
                        "100% attendance across today's logged lectures."
                    absentToday == 0 && atRiskSubject != null ->
                        "Full attendance today — helps lift ${atRiskSubject.subject.name} toward ${atRiskSubject.summary.thresholdPercent}%."
                    else ->
                        "Attended $attendedToday of $totalAttendanceToday logged lecture(s) today."
                }
                add(
                    RecapWin(
                        id = "win_attendance",
                        title = "Showed up for $attendedToday class${if (attendedToday == 1) "" else "es"}",
                        detail = attDetail,
                        badge = "$attendedToday/${totalAttendanceToday.coerceAtLeast(attendedToday)}"
                    )
                )
            }
            if (sleepMinsToday != null && sleepMinsToday >= 390) {
                val isOptimal = sleepMinsToday in 420..495
                add(
                    RecapWin(
                        id = "win_sleep",
                        title = if (isOptimal) {
                            "Optimal rest window (${formatDuration(sleepMinsToday)})"
                        } else {
                            "Strong rest logged (${formatDuration(sleepMinsToday)})"
                        },
                        detail = if (isOptimal) {
                            "Locked in the 7h–8h15 sweet spot: full 35% head start with zero oversleep penalty."
                        } else if (sleepMinsToday > 495) {
                            "Logged full rest hours; capping closer to 8h keeps morning momentum sharper."
                        } else {
                            "Adequate sleep keeps focus sharp and protects energy blocks."
                        },
                        badge = formatDuration(sleepMinsToday)
                    )
                )
            }
            if (diaryToday || reviewsToday > 0) {
                val label = when {
                    diaryToday && reviewsToday > 0 -> "Wrote in Diary & added $reviewsToday review(s)"
                    diaryToday -> "Captured a private Diary reflection"
                    else -> "Saved $reviewsToday review${if (reviewsToday == 1) "" else "s"} today"
                }
                add(
                    RecapWin(
                        id = "win_reflection",
                        title = label,
                        detail = "Self-reflection turns daily experiences into lasting clarity.",
                        badge = "Mindful"
                    )
                )
            }
            if (streakDays >= 2) {
                add(
                    RecapWin(
                        id = "win_streak",
                        title = "$streakDays-day momentum streak",
                        detail = when {
                            streakDays >= 14 -> "Two-week consistency habit built — daily execution is now automatic."
                            streakDays >= 7 -> "A full week of consecutive active days compounds fast."
                            else -> "Consistent daily progress compounds faster than cramming."
                        },
                        badge = "${streakDays}d streak"
                    )
                )
            }
            if (totalStudyMins >= 60 && wastedMins <= 20 && (leisureMins in 15..90 || plannedMediaMins in 15..120)) {
                add(
                    RecapWin(
                        id = "win_balance",
                        title = "Balanced focus & intentional rest",
                        detail = "Paired ${formatDuration(totalStudyMins)} of learning with guilt-free downtime and low scroll drift.",
                        badge = "Balanced"
                    )
                )
            }
            if (completedToday >= 2 && snoozedToday == 0) {
                add(
                    RecapWin(
                        id = "win_zero_snooze",
                        title = "Zero snoozes on today's launches",
                        detail = "Started scheduled blocks without delaying timers — saved points and mental friction.",
                        badge = "On Time"
                    )
                )
            }
            if (personalFreestyleMins >= 30 && wastedMins < personalFreestyleMins) {
                add(
                    RecapWin(
                        id = "win_life_admin",
                        title = "Handled personal errands (${formatDuration(personalFreestyleMins)})",
                        detail = "Logged offline personal tasks instead of letting waking hours slip away untracked.",
                        badge = formatDuration(personalFreestyleMins)
                    )
                )
            }
            if (overdueEvents.isEmpty() && dailyScorePercent >= 75) {
                add(
                    RecapWin(
                        id = "win_clean_queue",
                        title = "Zero overdue backlog",
                        detail = "Nothing carries over unfinished from earlier days.",
                        badge = "Clear"
                    )
                )
            }
        }

        // -----------------------------------------------------------------
        // IMPROVEMENTS & ACTIONABLE SUGGESTIONS (Diverse Situations)
        // -----------------------------------------------------------------
        val improvements = mutableListOf<RecapImprovement>()
        if (overdueEvents.isNotEmpty()) {
            val overdueTitleSample = overdueEvents.first().title
            val detail = when {
                overdueEvents.size == 1 ->
                    "\"$overdueTitleSample\" is still open from ${overdueEvents.first().dateIso} — pull it into today or clear it cleanly."
                overdueEvents.size >= 4 ->
                    "You have ${overdueEvents.size} overdue items (starting with \"$overdueTitleSample\"). Triage the top 2 today and reschedule or drop low-value clutter."
                else ->
                    "Move unfinished past tasks like \"$overdueTitleSample\" onto today's timeline or drop what no longer matters."
            }
            improvements += RecapImprovement(
                id = "imp_overdue",
                title = "Clear ${overdueEvents.size} overdue item${if (overdueEvents.size == 1) "" else "s"}",
                detail = detail,
                actionLabel = "Move to Today",
                actionType = RecapActionType.MOVE_OVERDUE_TODAY,
                priority = 0
            )
        }

        if (atRiskSubject != null) {
            val recoveryNeeded = atRiskSubject.summary.lecturesNeededToRecover.takeIf { it > 0 }
                ?: classesNeededToReachThreshold(
                    attended = atRiskSubject.summary.attended,
                    conducted = atRiskSubject.summary.totalConducted,
                    thresholdPercent = atRiskSubject.summary.thresholdPercent
                )
            val otherAtRiskText = if (atRiskSubjects.size > 1) {
                " (${atRiskSubjects.size - 1} other subject(s) also need recovery)"
            } else ""
            improvements += RecapImprovement(
                id = "imp_attendance",
                title = "${atRiskSubject.subject.name} is at ${atRiskSubject.summary.percentage.toInt()}%",
                detail = "Below your ${atRiskSubject.summary.thresholdPercent}% target$otherAtRiskText — attend the next $recoveryNeeded lecture(s) without skipping to recover.",
                actionLabel = "Open College",
                actionType = RecapActionType.OPEN_COLLEGE,
                priority = 1
            )
        } else if (borderlineSubject != null) {
            improvements += RecapImprovement(
                id = "imp_attendance_borderline",
                title = "Zero skip buffer in ${borderlineSubject.subject.name} (${borderlineSubject.summary.percentage.toInt()}%)",
                detail = "Currently sitting right on your ${borderlineSubject.summary.thresholdPercent}% line — missing even 1 next lecture drops it below target.",
                actionLabel = "Open College",
                actionType = RecapActionType.OPEN_COLLEGE,
                priority = 2
            )
        } else if (absentToday > 0 && attendedToday == 0) {
            improvements += RecapImprovement(
                id = "imp_absent_today",
                title = "Missed $absentToday lecture${if (absentToday == 1) "" else "s"} today",
                detail = "Do a quick 25m catch-up review of today's slides or notes so tomorrow's class doesn't feel disconnected.",
                actionLabel = "25m Catch-Up",
                actionType = RecapActionType.START_FOCUS_SPRINT,
                priority = 2
            )
        }

        if (upcomingDue != null) {
            val dueTag = when (upcomingDue.dateIso) {
                todayIso -> "due today"
                today.plusDays(1).toString() -> "due tomorrow"
                else -> "due ${upcomingDue.dateIso}"
            }
            val isExam = upcomingDue.category == EventCategory.COLLEGE_EXAM.name
            improvements += RecapImprovement(
                id = "imp_deadline",
                title = if (isExam) "Prep sprint for ${upcomingDue.title}" else "Prepare for ${upcomingDue.title}",
                detail = when {
                    upcomingDueEvents.size > 1 ->
                        "Marked as $dueTag (${upcomingDueEvents.size} urgent deliverables within 48h) — lock a focused 25m sprint on your highest-weight piece first."
                    isExam ->
                        "Exam $dueTag — solve past/predicted questions in a timed 25m sprint rather than passive re-reading."
                    else ->
                        "Marked as $dueTag — lock a 25m focus sprint or review key notes early."
                },
                actionLabel = "25m Sprint",
                actionType = RecapActionType.START_FOCUS_SPRINT,
                priority = if (upcomingDue.dateIso == todayIso) 1 else 2
            )
        }

        if (missedToday.isNotEmpty() && nowMinute >= 12 * 60) {
            val firstMissed = missedToday.first()
            improvements += RecapImprovement(
                id = "imp_missed_today",
                title = "Reschedule ${missedToday.size} slipped block${if (missedToday.size == 1) "" else "s"}",
                detail = "\"${firstMissed.title}\" slipped past its scheduled window — drag it to an open evening slot or remove it if plans changed.",
                actionLabel = "Open Calendar",
                actionType = RecapActionType.OPEN_CALENDAR,
                priority = 2
            )
        }

        if (snoozedToday >= 2) {
            improvements += RecapImprovement(
                id = "imp_snooze",
                title = "Break the snooze loop (${snoozedToday}x today)",
                detail = "Repeatedly snoozing cost -${snoozedToday * 2} pts and compressed later blocks. Use a 2-minute launch or set start times 15m later upfront.",
                actionLabel = "Adjust Schedule",
                actionType = RecapActionType.OPEN_CALENDAR,
                priority = 2
            )
        }

        if (leisureMins >= 60 && totalStudyMins < 30) {
            improvements += RecapImprovement(
                id = "imp_rebalance",
                title = "Rebalance leisure (${formatDuration(leisureMins)}) with study",
                detail = "A single 25-minute Focus Sprint swings momentum back into productive territory.",
                actionLabel = "Start 25m Focus",
                actionType = RecapActionType.START_FOCUS_SPRINT,
                priority = 2
            )
        } else if (wastedMins >= 45) {
            improvements += RecapImprovement(
                id = "imp_wasted_drift",
                title = "Reclaim ${formatDuration(wastedMins)} of scroll/idle drift",
                detail = "Social feeds and idle gaps drained focus today — park your phone out of reach and convert the next break into a timed 25m sprint.",
                actionLabel = "Start 25m Focus",
                actionType = RecapActionType.START_FOCUS_SPRINT,
                priority = 2
            )
        } else if (totalStudyMins == 0 && trackableToday.isEmpty() && nowMinute < 21 * 60) {
            improvements += RecapImprovement(
                id = "imp_first_block",
                title = "Turn today intentional with 1 focus block",
                detail = "Run a quick Pomodoro sprint or schedule one concrete win on your calendar.",
                actionLabel = "Start 25m Focus",
                actionType = RecapActionType.START_FOCUS_SPRINT,
                priority = 3
            )
        }

        if (!sleepActive && sleepMinsToday == null && nowMinute >= 9 * 60) {
            improvements += RecapImprovement(
                id = "imp_sleep",
                title = "Log last night's sleep",
                detail = "Rest hours credit the 35% daily head start and improve score accuracy.",
                actionLabel = "Log Sleep",
                actionType = RecapActionType.LOG_SLEEP,
                priority = 3
            )
        } else if (sleepMinsToday != null && sleepMinsToday > 495) {
            val overMins = sleepMinsToday - 480
            improvements += RecapImprovement(
                id = "imp_oversleep",
                title = "Trim ${formatDuration(overMins)} oversleep window",
                detail = "Sleeping ${formatDuration(sleepMinsToday)} triggered the beyond-8h drain (-2 pts/hr). Aim for a 7h 45m alarm window tomorrow.",
                actionLabel = "Open Calendar",
                actionType = RecapActionType.OPEN_CALENDAR,
                priority = 3
            )
        } else if (sleepMinsToday != null && sleepMinsToday < 360) {
            improvements += RecapImprovement(
                id = "imp_short_sleep",
                title = "Protect recovery tonight (${formatDuration(sleepMinsToday)} slept)",
                detail = "Short sleep caps late-day willpower — keep tasks lean today and start Sleep Tracker 30m earlier tonight.",
                actionLabel = "Start 25m Focus",
                actionType = RecapActionType.START_FOCUS_SPRINT,
                priority = 3
            )
        }

        if (!diaryToday && nowMinute >= 17 * 60) {
            improvements += RecapImprovement(
                id = "imp_diary",
                title = "Add a quick end-of-day Diary note",
                detail = "Jot down one win and one thing to improvise tomorrow.",
                actionLabel = "Write Note",
                actionType = RecapActionType.WRITE_DIARY,
                priority = 4
            )
        }

        if (improvements.isEmpty() || (dailyScorePercent >= 80 && overdueEvents.isEmpty() && nowMinute >= 19 * 60 && improvements.none { it.id == "imp_plan_tomorrow" })) {
            improvements += RecapImprovement(
                id = "imp_plan_tomorrow",
                title = "Plan tomorrow's top priority tonight",
                detail = if (dailyScorePercent >= 80) {
                    "You crushed today at ${dailyScorePercent}% — dropping 1 anchor block into tomorrow locks in morning momentum."
                } else {
                    "Your day is balanced and clear — picking one anchor task for tomorrow makes starting effortless."
                },
                actionLabel = "Open Calendar",
                actionType = RecapActionType.OPEN_CALENDAR,
                priority = 5
            )
        }

        // -----------------------------------------------------------------
        // SITUATIONAL NOTES (Detailed Context Diagnostics)
        // -----------------------------------------------------------------
        val situationalNotes = buildList {
            // 1. Time-of-day pacing diagnostic
            val phaseHeadline = when {
                nowMinute < 11 * 60 -> when {
                    completedToday > 0 || totalStudyMins >= 25 -> "Strong morning ignition"
                    sleepActive -> "Rest & launch window"
                    else -> "Morning runway open"
                }
                nowMinute < 16 * 60 + 30 -> when {
                    missedToday.size >= 2 -> "Midday course-correction needed"
                    completedToday > 0 || totalStudyMins >= 45 -> "Steady midday pace"
                    else -> "Afternoon reset opportunity"
                }
                nowMinute < 21 * 60 -> when {
                    remainingToday.isNotEmpty() -> "${remainingToday.size} block(s) left before night"
                    dailyScorePercent >= 75 -> "Strong closing position"
                    else -> "Evening catch-up window open"
                }
                else -> when {
                    dailyScorePercent >= 80 -> "Clean close to a high-output day"
                    totalStudyMins >= 60 -> "Productive day — time to wind down"
                    else -> "Late-night wrap — protect tomorrow's sleep"
                }
            }
            val phaseDetail = when {
                nowMinute < 11 * 60 && remainingToday.isNotEmpty() ->
                    "${remainingToday.size} scheduled block(s) ahead today — finishing \"${remainingToday.first().title}\" early builds buffer."
                nowMinute < 11 * 60 ->
                    "Morning hours have the cleanest focus runway; locking one 25m–50m block sets the whole day's tone."
                remainingToday.isNotEmpty() ->
                    "Next up: \"${remainingToday.first().title}\". Clearing ${remainingToday.size} remaining slot(s) keeps late-evening stress near zero."
                trackableToday.isNotEmpty() ->
                    "Executed $completedToday of ${trackableToday.size} scheduled blocks" +
                        if (missedToday.isNotEmpty()) " (${missedToday.size} slipped)." else " with zero missed slots."
                else ->
                    "No fixed calendar blocks were scheduled today — Freestyle logs are carrying your timeline."
            }
            add(
                RecapSituationalNote(
                    id = "note_pacing",
                    tag = "PACING",
                    headline = phaseHeadline,
                    detail = phaseDetail,
                    tone = when {
                        missedToday.size >= 2 -> RecapTone.WARNING
                        completedToday > 0 && missedToday.isEmpty() -> RecapTone.POSITIVE
                        else -> RecapTone.NEUTRAL
                    }
                )
            )

            // 2. Score vs Monthly Baseline
            val scoreDelta = dailyScorePercent - monthlyScorePercent
            val baselineNote = when {
                monthlyScorePercent <= 0 -> RecapSituationalNote(
                    id = "note_baseline",
                    tag = "SCORE",
                    headline = "Today stands at $dailyScorePercent%",
                    detail = "Each completed block, active study minute, and rest interval shapes your score in real time.",
                    tone = if (dailyScorePercent >= 70) RecapTone.POSITIVE else RecapTone.NEUTRAL
                )
                scoreDelta >= 10 -> RecapSituationalNote(
                    id = "note_baseline",
                    tag = "MOMENTUM",
                    headline = "+$scoreDelta% above your $monthlyScorePercent% monthly norm",
                    detail = "Outpacing your monthly average thanks to ${formatDuration(totalStudyMins)} study and $completedToday finished block(s).",
                    tone = RecapTone.POSITIVE
                )
                scoreDelta <= -10 -> RecapSituationalNote(
                    id = "note_baseline",
                    tag = "MOMENTUM",
                    headline = "${abs(scoreDelta)}% below your $monthlyScorePercent% monthly norm",
                    detail = buildString {
                        append("Main drags today: ")
                        val drags = buildList {
                            if (missedToday.isNotEmpty()) add("${missedToday.size} missed block(s)")
                            if (wastedMins >= 30) add("${formatDuration(wastedMins)} scroll/idle")
                            if (snoozedToday > 0) add("${snoozedToday}x snooze")
                            if (sleepMinsToday == null && !sleepActive && nowMinute >= 10 * 60) add("unlogged sleep")
                            if (overdueEvents.isNotEmpty()) add("${overdueEvents.size} overdue")
                        }
                        append(if (drags.isEmpty()) "light activity density so far." else drags.joinToString(", ") + ".")
                    },
                    tone = RecapTone.WARNING
                )
                else -> RecapSituationalNote(
                    id = "note_baseline",
                    tag = "MOMENTUM",
                    headline = "Tracking near your $monthlyScorePercent% monthly rhythm ($dailyScorePercent%)",
                    detail = "One extra 25m focus sprint or clearing a lingering task pushes today clearly above average.",
                    tone = RecapTone.NEUTRAL
                )
            }
            add(baselineNote)

            // 3. Focus vs Screen/Leisure Balance
            if (totalStudyMins > 0 || leisureMins > 0 || plannedMediaMins > 0) {
                val totalTracked = totalStudyMins + leisureMins + plannedMediaMins + personalFreestyleMins
                val studyPct = if (totalTracked > 0) ((totalStudyMins * 100f) / totalTracked).toInt() else 0
                add(
                    RecapSituationalNote(
                        id = "note_focus_mix",
                        tag = "TIME MIX",
                        headline = when {
                            wastedMins >= 60 && totalStudyMins < wastedMins -> "Distraction-heavy mix (${formatDuration(wastedMins)} drift)"
                            totalStudyMins >= 90 && wastedMins <= 20 -> "High-signal focus (${studyPct}% deep work)"
                            plannedMediaMins > 0 && wastedMins == 0 -> "Intentional leisure & steady output"
                            else -> "$studyPct% study across ${formatDuration(totalTracked)} logged"
                        },
                        detail = buildString {
                            append("Study ${formatDuration(totalStudyMins)}")
                            if (personalFreestyleMins > 0) append(" • Personal ${formatDuration(personalFreestyleMins)}")
                            if (plannedMediaMins > 0) append(" • Planned Media ${formatDuration(plannedMediaMins)}")
                            if (wastedMins > 0) append(" • Scroll/Idle ${formatDuration(wastedMins)}")
                            else if (leisureMins > 0) append(" • Leisure ${formatDuration(leisureMins)}")
                        },
                        tone = when {
                            wastedMins >= 45 && totalStudyMins < wastedMins -> RecapTone.WARNING
                            totalStudyMins >= 60 && wastedMins <= 20 -> RecapTone.POSITIVE
                            else -> RecapTone.NEUTRAL
                        }
                    )
                )
            }

            // 4. College Attendance Landscape
            if (subjectAttendances.isNotEmpty()) {
                add(
                    when {
                        atRiskSubject != null -> RecapSituationalNote(
                            id = "note_attendance",
                            tag = "COLLEGE",
                            headline = "${atRiskSubjects.size} subject${if (atRiskSubjects.size == 1) "" else "s"} below target",
                            detail = "${atRiskSubject.subject.name} is lowest at ${atRiskSubject.summary.percentage.toInt()}% (needs ${atRiskSubject.summary.lecturesNeededToRecover} straight class(es)).",
                            tone = RecapTone.WARNING
                        )
                        borderlineSubject != null -> RecapSituationalNote(
                            id = "note_attendance",
                            tag = "COLLEGE",
                            headline = "${borderlineSubject.subject.name} is on the edge (${borderlineSubject.summary.percentage.toInt()}%)",
                            detail = "Zero skips available right now; ${safestSubject?.let { "${it.subject.name} holds a ${it.summary.skippableLectures}-class buffer." } ?: "keep next classes green."}",
                            tone = RecapTone.WARNING
                        )
                        safestSubject != null -> RecapSituationalNote(
                            id = "note_attendance",
                            tag = "COLLEGE",
                            headline = "All subjects safe • Strongest margin: ${safestSubject.subject.name}",
                            detail = "${safestSubject.subject.name} sits at ${safestSubject.summary.percentage.toInt()}% (${safestSubject.summary.skippableLectures} class buffer available).",
                            tone = RecapTone.POSITIVE
                        )
                        else -> RecapSituationalNote(
                            id = "note_attendance",
                            tag = "COLLEGE",
                            headline = "Attendance is on track",
                            detail = "All tracked subjects are meeting your target threshold.",
                            tone = RecapTone.POSITIVE
                        )
                    }
                )
            }
        }

        // -----------------------------------------------------------------
        // VIBE TAG, HEADLINE & DETAILED SITUATIONAL COMMENTARY
        // -----------------------------------------------------------------
        val dayVibeTag = when {
            sleepActive -> "Resting"
            upcomingDue?.dateIso == todayIso && totalStudyMins >= 60 -> "Deadline Push"
            dailyScorePercent >= 85 && overdueEvents.isEmpty() -> "Peak Execution"
            totalStudyMins >= 120 && wastedMins <= 20 -> "Deep Work Flow"
            dailyScorePercent - monthlyScorePercent >= 10 -> "Comeback Surge"
            wastedMins >= 60 && totalStudyMins < 30 -> "Scroll Drift"
            overdueEvents.size >= 4 -> "Backlog Triage"
            atRiskSubject != null && attendedToday > 0 -> "Attendance Saver"
            completedToday > 0 && missedToday.isEmpty() -> "Clean Momentum"
            nowMinute < 11 * 60 -> "Morning Runway"
            else -> "Balanced Pace"
        }

        val headline = when {
            sleepActive ->
                "Sleep tracker is active — ease into your first priority once you wake."
            dailyScorePercent >= 85 && overdueEvents.isEmpty() ->
                "Strong, disciplined day — high execution with zero backlog."
            dailyScorePercent >= 75 && wastedMins >= 60 ->
                "High output today, though trimming ${formatDuration(wastedMins)} of scroll drift would elevate it further."
            dailyScorePercent >= 65 && snoozedToday >= 2 ->
                "Solid momentum overall — cutting ${snoozedToday}x snoozes unlocks smoother starts."
            dailyScorePercent >= 65 ->
                "Solid momentum — clear one lingering item to finish strong."
            wastedMins >= 60 && totalStudyMins < 30 ->
                "Distraction crept in (${formatDuration(wastedMins)}). One 25m Focus Sprint flips the day's ratio."
            completedToday > 0 || totalStudyMins >= 25 ->
                "Progress is underway — a short 25m sprint will lift your score."
            overdueEvents.isNotEmpty() ->
                "Reset smoothly: pull ${overdueEvents.size} overdue task(s) into today and start with one small win."
            else ->
                "Fresh canvas today — start a 25m Focus Sprint or plan your next block."
        }

        val coachingCommentary = buildString {
            val parts = mutableListOf<String>()
            if (totalStudyMins > 0 || completedToday > 0) {
                parts += "You've logged ${formatDuration(totalStudyMins)} of study/skill work and completed $completedToday/${trackableToday.size.coerceAtLeast(completedToday)} trackable blocks today" +
                    if (streakDays >= 2) " (${streakDays}d active streak)." else "."
            } else {
                parts += "No focus blocks or study time are logged yet for today."
            }
            val nextMove = improvements.minByOrNull { it.priority }
            if (nextMove != null) {
                parts += "Best lever right now: ${nextMove.title.lowercase().replaceFirstChar { it.uppercase() }}."
            }
            append(parts.joinToString(" "))
        }

        return DailyRecapSummary(
            dateIso = todayIso,
            dailyScorePercent = dailyScorePercent,
            monthlyScorePercent = monthlyScorePercent,
            completedBlocksToday = completedToday,
            totalScheduledToday = trackableToday.size,
            earlyFinishesToday = earlyFinishes,
            attendedLecturesToday = attendedToday,
            absentLecturesToday = absentToday,
            studyMinutesToday = totalStudyMins,
            leisureMinutesToday = leisureMins,
            sleepDurationMinutes = sleepMinsToday,
            overdueCount = overdueEvents.size,
            diaryWrittenToday = diaryToday,
            reviewsWrittenToday = reviewsToday,
            streakDays = streakDays,
            coachingHeadline = headline,
            wins = wins,
            improvements = improvements.sortedBy { it.priority },
            dayVibeTag = dayVibeTag,
            coachingCommentary = coachingCommentary,
            situationalNotes = situationalNotes,
            wastedMinutesToday = wastedMins,
            snoozedCountToday = snoozedToday,
            missedBlocksToday = missedToday.size,
            remainingBlocksToday = remainingToday.size
        )
    }

    private fun computeMomentumStreak(
        today: LocalDate,
        events: List<CalendarEventEntity>,
        freestyleLogs: List<FreestyleLogEntity>,
        diaryEntries: List<DiaryEntryEntity>
    ): Int {
        val activeDates = hashSetOf<String>()
        events.filter { it.isCompleted && !DayViewHelpers.isDiaryCalendarMarker(it) }.forEach {
            activeDates += it.dateIso
        }
        freestyleLogs.filter { it.activityType in studyFreestyleTypes && it.durationMinutes >= 10 }.forEach {
            activeDates += it.dateIso
        }
        diaryEntries.forEach { activeDates += it.dateIso }

        var streak = 0
        var cursor = if (today.toString() in activeDates) today else today.minusDays(1)
        while (cursor.toString() in activeDates && streak < 365) {
            streak++
            cursor = cursor.minusDays(1)
        }
        return streak
    }

    private fun classesNeededToReachThreshold(
        attended: Int,
        conducted: Int,
        thresholdPercent: Int
    ): Int {
        val t = thresholdPercent.coerceIn(1, 99) / 100.0
        var extra = 0
        while (extra < 100) {
            val pct = (attended + extra).toDouble() / (conducted + extra).coerceAtLeast(1)
            if (pct + 1e-9 >= t) return extra.coerceAtLeast(1)
            extra++
        }
        return 1
    }

    fun formatDuration(minutes: Int): String {
        val m = minutes.coerceAtLeast(0)
        val h = m / 60
        val rem = m % 60
        return when {
            h > 0 && rem > 0 -> "${h}h ${rem}m"
            h > 0 -> "${h}h"
            else -> "${rem}m"
        }
    }
}

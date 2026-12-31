package io.github.impostor343.luma.ui
import io.github.impostor343.luma.domain.LumaTime
import io.github.impostor343.luma.domain.SleepStore
import io.github.impostor343.luma.scoring.SleepRecord
import io.github.impostor343.luma.scoring.LumaScoring
import io.github.impostor343.luma.scoring.LumaScoringInput
import io.github.impostor343.luma.scoring.MonthWrap
import io.github.impostor343.luma.domain.FreestyleClock
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import java.time.ZoneId
import java.time.Instant
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChangedBy
import io.github.impostor343.luma.data.db.MascotDailyStateEntity
import io.github.impostor343.luma.domain.MascotMoodInput
import io.github.impostor343.luma.domain.ExamMood

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.impostor343.luma.LumaApplication
import io.github.impostor343.luma.data.LumaRepository
import io.github.impostor343.luma.data.db.*
import io.github.impostor343.luma.data.model.*
import io.github.impostor343.luma.data.prefs.InsightsConfig
import io.github.impostor343.luma.data.prefs.UserSettings
import android.content.SharedPreferences
import io.github.impostor343.luma.domain.*
import io.github.impostor343.luma.reminders.FlashOverlayService
import io.github.impostor343.luma.reminders.FreestyleTimerStore
import io.github.impostor343.luma.reminders.ReminderScheduler
import io.github.impostor343.luma.sync.BytewiseCurriculumCatalog
import io.github.impostor343.luma.sync.BytewiseModuleCatalog
import io.github.impostor343.luma.sync.BytewiseSessionCatalog
import io.github.impostor343.luma.sync.BytewiseSyncAuth
import io.github.impostor343.luma.sync.BytewiseTopicCatalog
import io.github.impostor343.luma.sync.LumaMediaConnectionStatus
import io.github.impostor343.luma.widgets.LumaWidgetUpdater
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.UUID

data class LumaMediaSyncOverviewState(
    val connectionStatus: LumaMediaConnectionStatus = LumaMediaConnectionStatus.NOT_INSTALLED,
    val isSyncing: Boolean = false,
    val lastSyncAt: String = "",
    val lastSummary: String = "",
    val lastError: String = "",
    val remoteAppVersion: String = "",
    val remoteReviewCount: Int = 0,
    val remoteSeriesCount: Int = 0,
    val remoteTopListCount: Int = 0
)

data class BytewiseModuleProgressItem(
    val module: BytewiseModuleCatalog,
    val completedSessions: Int,
    val totalSessions: Int,
    val percent: Float,
    val topics: List<BytewiseTopicProgressItem>,
    val status: String = "" // "", HOLD, SKIPPED, INACTIVE
) {
    val isInactive: Boolean get() = io.github.impostor343.luma.sync.BytewisePlansParser.isInactiveStatus(status)
}

data class BytewiseTopicProgressItem(
    val topic: BytewiseTopicCatalog,
    val completedSessions: Int,
    val totalSessions: Int,
    val percent: Float,
    val status: String = "" // "", HOLD, SKIPPED, INACTIVE
) {
    val isInactive: Boolean get() = io.github.impostor343.luma.sync.BytewisePlansParser.isInactiveStatus(status)
}

data class BytewiseOverviewState(
    val totalSessions: Int = 1179,
    val completedSessions: Int = 0,
    val overallPercent: Float = 0f,
    val nextSession: BytewiseSessionCatalog? = null,
    val activeSessionTitle: String = "",
    val activeSessionSource: String = "",
    val isLiveActiveSession: Boolean = false,
    val currentModule: BytewiseModuleCatalog? = null,
    val currentTopic: BytewiseTopicCatalog? = null,
    val heldModuleIds: Set<String> = emptySet(),
    val skippedModuleIds: Set<String> = emptySet(),
    val heldTopicIds: Set<String> = emptySet(),
    val skippedTopicIds: Set<String> = emptySet(),
    val moduleProgress: List<BytewiseModuleProgressItem> = emptyList(),
    val recentCompletions: List<BytewiseCompletionEntity> = emptyList(),
    val allCompletions: List<BytewiseCompletionEntity> = emptyList(),
    val plannedLectures: List<BytewisePlannedLectureEntity> = emptyList(),
    val activeCompletedDays: Set<Int> = emptySet(),
    val activeCompletedSessionIds: Set<String> = emptySet(),
    val plansUpdatedAt: String = "",
    val plansReason: String = "",
    val plansModuleCount: Int = 0,
    val bytewiseInstalled: Boolean = false,
    val bytewiseTrusted: Boolean = false,
    val connectionStatus: String = "Not checked",
    val lastSyncAt: String = "",
    val pendingOutboxCount: Long = 0L,
    val sourceEpoch: String = "",
    val lastError: String = "",
    val sessionLinksByPlanId: Map<String, BytewiseSessionLinkEntity> = emptyMap(),
    val sessionLinksByEventId: Map<String, BytewiseSessionLinkEntity> = emptyMap(),
    val pendingLumaOutboundCount: Int = 0
) {
    fun isPlanCompleted(plan: BytewisePlannedLectureEntity): Boolean =
        io.github.impostor343.luma.sync.BytewisePlansParser.isCompleted(
            plan = plan,
            activeCompletedDays = activeCompletedDays,
            activeCompletedSessionIds = activeCompletedSessionIds
        )

    fun isPlanInactive(plan: BytewisePlannedLectureEntity): Boolean =
        io.github.impostor343.luma.sync.BytewisePlansParser.isPlanInactive(
            plan = plan,
            heldModuleIds = heldModuleIds,
            skippedModuleIds = skippedModuleIds,
            heldTopicIds = heldTopicIds,
            skippedTopicIds = skippedTopicIds
        )

    fun plannedForDate(dateIso: String): List<BytewisePlannedLectureEntity> =
        plannedLectures.filter { it.scheduledDate == dateIso }

    fun linkForPlan(planItemId: String): BytewiseSessionLinkEntity? = sessionLinksByPlanId[planItemId]

    fun linkForEvent(eventId: String): BytewiseSessionLinkEntity? = sessionLinksByEventId[eventId]

    val activePlannedLectures: List<BytewisePlannedLectureEntity>
        get() = plannedLectures.filter { !isPlanInactive(it) }

    val plannedCompletedCount: Int
        get() = activePlannedLectures.count { isPlanCompleted(it) }
}

/** One part of a freestyle session, e.g. 30 min Learning plus 60 min Doomscrolling (with optional apps). */
data class FreestyleSplit(
    val type: FreestyleActivityType,
    val title: String,
    val minutes: Int,
    val appsCsv: String = ""
)

data class LumaUiState(
    val todayIso: String = LocalDate.now(LumaTime.zone()).toString(),
    val settings: UserSettings = UserSettings(),
    val events: List<CalendarEventEntity> = emptyList(),
    val reminders: List<ReminderRuleEntity> = emptyList(),
    val dailyMoods: Map<String, MascotExpression> = emptyMap(),
    val freestyleLogs: List<FreestyleLogEntity> = emptyList(),
    val manualScreenTimeEntries: List<ManualScreenTimeEntity> = emptyList(),
    val semesters: List<SemesterEntity> = emptyList(),
    val activeSemester: SemesterEntity? = null,
    val activeSubjects: List<SubjectEntity> = emptyList(),
    val activeLectures: List<TimetableLectureEntity> = emptyList(),
    val activeAttendance: List<AttendanceRecordEntity> = emptyList(),
    val attendanceHistory: List<AttendanceHistoryEntity> = emptyList(),
    val overallAttendance: AttendanceSummary = AttendanceCalculator.calculate(emptyList(), 70),
    val subjectAttendances: List<SubjectAttendanceSummary> = emptyList(),
    val reviews: List<ReviewEntity> = emptyList(),
    val diaryEntries: List<DiaryEntryEntity> = emptyList(),
    val mascotExpression: MascotExpression = MascotExpression.HAPPY,
    val upcomingDeadlinesCount: Int = 0,
    val dailyProgressPercent: Int = 0,
    val monthlyProgressPercent: Int = 0,
    val bytewise: BytewiseOverviewState = BytewiseOverviewState(),
    val snackbarMessage: String? = null,
    val pendingReviewPromptEvent: CalendarEventEntity? = null,
    val pendingReviewPromptFreestyle: FreestyleLogEntity? = null,
    val flashEvent: CalendarEventEntity? = null,
    val integrityReport: DataIntegrityReport? = null,
    val monthlyWraps: List<MonthWrap> = emptyList(),
    val sleepActive: Boolean = false,
    val sleepStartMs: Long = 0L,
    val wakeUpByDate: Map<String, Long> = emptyMap(),
    val sleepRecords: List<SleepRecord> = emptyList(),
    val alarmOutcomes: List<AlarmOutcomeEntity> = emptyList(),
    val todayDayScore: io.github.impostor343.luma.scoring.DayScore? = null
)

class LumaViewModel(application: Application) : AndroidViewModel(application) {
    private val repo: LumaRepository = (application as LumaApplication).repository
    private val catalog: BytewiseCurriculumCatalog = repo.bytewiseCatalog

    private val _snackbar = MutableStateFlow<String?>(null)
    private val _reviewPromptEvent = MutableStateFlow<CalendarEventEntity?>(null)
    private val _reviewPromptFreestyle = MutableStateFlow<FreestyleLogEntity?>(null)
    private val _flashEvent = MutableStateFlow<CalendarEventEntity?>(null)
    private val _integrityReport = MutableStateFlow<DataIntegrityReport?>(null)
    private val _mediaSyncing = MutableStateFlow(false)
    private val _mediaStatusTick = MutableStateFlow(0)

    // Freestyle clock: START begins or resumes, PAUSE freezes, STOP ends and records.
    private val clockPrefs = FreestyleTimerStore.prefs(application)
    private val _clock = MutableStateFlow(FreestyleTimerStore.read(application))
    val freestyleClock: StateFlow<FreestyleClock> = _clock

    private val clockPrefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        _clock.value = FreestyleTimerStore.read(getApplication())
    }

    // College-only app shell (Living Yearbook removed)

    init {
        repo.mediaSyncClient.scheduleSilentAutoSync(debounceMs = 1200L)
        clockPrefs.registerOnSharedPreferenceChangeListener(clockPrefsListener)
    }

    override fun onCleared() {
        clockPrefs.unregisterOnSharedPreferenceChangeListener(clockPrefsListener)
        super.onCleared()
    }

    private val coreDataFlow = combine(
        repo.prefs.settingsFlow,
        repo.eventsFlow,
        repo.remindersFlow,
        repo.freestyleLogsFlow,
        combine(repo.reviewsFlow, repo.diaryEntriesFlow, repo.manualScreenTimeFlow) { reviews, diary, manualScreen ->
            Triple(reviews, diary, manualScreen)
        }
    ) { settings, events, reminders, freestyle, extra ->
        CoreData(settings, events, reminders, freestyle, extra.first, extra.second, extra.third)
    }

    private val collegeDataFlow = combine(
        repo.semestersFlow,
        repo.subjectsFlow,
        repo.lecturesFlow,
        repo.attendanceFlow,
        repo.attendanceHistoryFlow
    ) { semesters, subjects, lectures, attendance, history ->
        CollegeData(semesters, subjects, lectures, attendance, history)
    }

    private val bytewiseDataFlow = combine(
        repo.bytewiseCompletionsFlow,
        repo.bytewisePlannedLecturesFlow,
        repo.bytewiseSyncMetaFlow,
        repo.bytewiseSessionLinksFlow,
        repo.bytewiseOutboundEventsFlow
    ) { completions, planned, meta, links, outbound ->
        buildBytewiseOverview(completions, planned, meta, links, outbound)
    }

    private val uiOverlaysFlow = combine(
        _snackbar,
        _reviewPromptEvent,
        _reviewPromptFreestyle,
        _flashEvent,
        _integrityReport
    ) { snack, revEvt, revFree, flash, integrity ->
        UiOverlays(snack, revEvt, revFree, flash, integrity)
    }

    private val sleepStore = SleepStore(application)
    private val _sleepRecords = MutableStateFlow(sleepStore.load())

    private val overlaysAndSleepFlow = combine(uiOverlaysFlow, _sleepRecords) { overlays, sleeps ->
        overlays to sleeps
    }

    /** Settings switch. Sleep mode is locked on until Wake up is pressed on Home. */
    fun startSleep() {
        sleepStore.start(System.currentTimeMillis())
        _sleepRecords.value = sleepStore.load()
        LumaWidgetUpdater.refreshAll(getApplication())
    }

    /** Activity log: add a past sleep. It gives the head start for its hours. */
    fun addSleep(startMs: Long, wakeMs: Long): Boolean {
        val saved = sleepStore.addRecord(startMs, wakeMs, System.currentTimeMillis())
        if (saved) {
            _sleepRecords.value = sleepStore.load()
            LumaWidgetUpdater.refreshAll(getApplication())
        }
        return saved
    }

    /** Home Wake up button: ends sleep and starts the day. */
    fun wakeUp() {
        sleepStore.wake(System.currentTimeMillis())
        _sleepRecords.value = sleepStore.load()
        LumaWidgetUpdater.refreshAll(getApplication())
    }

    val uiState: StateFlow<LumaUiState> = combine(
        coreDataFlow,
        collegeDataFlow,
        bytewiseDataFlow,
        overlaysAndSleepFlow,
        repo.mascotAlarmFlow
    ) { core, college, bytewise, (overlays, sleepRecords), mascotAlarm ->
        val activeSleep = sleepRecords.firstOrNull { it.wakeMs == null }
        val today = LocalDate.now(LumaTime.zone())
        val todayIso = today.toString()
        val deadlineHorizon = today.plusDays(14).toString()

        val activeSem = college.semesters.firstOrNull { it.isActive && !it.isArchived }
            ?: college.semesters.firstOrNull { !it.isArchived }

        val activeSubjects = if (activeSem != null) {
            college.subjects.filter { it.semesterId == activeSem.id }
        } else emptyList()

        val activeLectures = if (activeSem != null) {
            college.lectures.filter { it.semesterId == activeSem.id }
        } else emptyList()

        val activeAttendance = if (activeSem != null) {
            college.attendance.filter { it.semesterId == activeSem.id }
        } else emptyList()

        val threshold = activeSem?.attendanceThresholdPercent ?: 70
        val overallAtt = AttendanceCalculator.calculateOverall(activeSubjects, activeAttendance, threshold, todayIso)
        val subjectAtt = AttendanceCalculator.calculateBySubject(activeSubjects, activeAttendance, threshold, todayIso)

        val todayEvents = core.events.filter {
            it.dateIso == todayIso && LumaScoringInput.countsForProgress(it.category)
        }
        val completedToday = todayEvents.count { it.isCompleted }

        val overdueDeadlines = core.events.count {
            !it.isCompleted && isDeadlineEvent(it) && it.dateIso < todayIso
        }
        val upcomingDeadlines = core.events.count {
            !it.isCompleted && isDeadlineEvent(it) && it.dateIso in todayIso..deadlineHorizon
        }
        val totalDeadlinesBadge = overdueDeadlines + upcomingDeadlines

        // Scoring (LumaScoring): 10:00 to 23:00 in blocks. Day % = average of block %.
        val scoringZone = LumaTime.zone()
        val nowMinuteNow = ProductivityInputBuilder.nowMinuteOfDay()
        val scoringDay = LumaScoringInput.dayScore(
            todayIso, todayIso, nowMinuteNow, core.events, core.freestyle, bytewise.allCompletions, scoringZone, sleepRecords,
            plannedLectures = bytewise.plannedLectures
        )
        val dailyPct = scoringDay?.percent ?: 0
        val monthlyWraps: List<MonthWrap> = LumaScoringInput.allMonths(
            todayIso, nowMinuteNow, core.events, core.freestyle, bytewise.allCompletions, scoringZone, sleepRecords,
            plannedLectures = bytewise.plannedLectures
        )
        val monthScore = monthlyWraps.firstOrNull()?.percent

        val examInfo = ExamMood.evaluate(core.events, todayIso, nowMinuteNow)
        val nextExamDays = examInfo.daysToNextExam

        val mascotResult = LumaScoring.mascot(
            sleepMinutes = LumaScoringInput.sleepMinutes(sleepRecords, System.currentTimeMillis()),
            dayPercent = scoringDay?.percent,
            monthPercent = monthScore,
            overdueDeadlines = core.events.count { !it.isCompleted && isDeadlineEvent(it) && it.dateIso < todayIso },
            daysToExam = nextExamDays,
            examDayActive = examInfo.examDayActive
        )
        val mascotExpr = if (core.settings.mascotAutoExpression) {
            LumaScoring.expressionFor(mascotResult.face)
        } else {
            core.settings.mascotManualExpression
        }

        LumaUiState(
            todayIso = todayIso,
            settings = core.settings,
            events = core.events,
            reminders = core.reminders,
            freestyleLogs = core.freestyle,
            manualScreenTimeEntries = core.manualScreenTime,
            semesters = college.semesters,
            activeSemester = activeSem,
            activeSubjects = activeSubjects,
            activeLectures = activeLectures,
            activeAttendance = activeAttendance,
            attendanceHistory = college.history.filter { activeSem == null || it.semesterId == activeSem.id },
            overallAttendance = overallAtt,
            subjectAttendances = subjectAtt,
            reviews = core.reviews,
            diaryEntries = core.diaryEntries,
            mascotExpression = mascotExpr,
            dailyMoods = LumaScoringInput.dailyFaces(
                todayIso, nowMinuteNow, core.events, core.freestyle, bytewise.allCompletions, scoringZone, sleepRecords,
                plannedLectures = bytewise.plannedLectures
            ).mapValues { LumaScoring.expressionFor(it.value) },
            upcomingDeadlinesCount = totalDeadlinesBadge,
            dailyProgressPercent = dailyPct,
            monthlyProgressPercent = monthScore ?: 0,
            bytewise = bytewise,
            snackbarMessage = overlays.snackbar,
            pendingReviewPromptEvent = overlays.reviewPromptEvent,
            pendingReviewPromptFreestyle = overlays.reviewPromptFreestyle,
            flashEvent = overlays.flashEvent,
            integrityReport = overlays.integrityReport,
            monthlyWraps = monthlyWraps,
            sleepActive = activeSleep != null,
            sleepStartMs = activeSleep?.startMs ?: 0L,
            wakeUpByDate = LumaScoringInput.wakeUpTimes(sleepRecords, scoringZone),
            sleepRecords = sleepRecords,
            alarmOutcomes = mascotAlarm.second,
            todayDayScore = scoringDay
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = LumaUiState()
    )


    private fun isDeadlineEvent(e: CalendarEventEntity): Boolean =
        e.isDeadline ||
            e.category == EventCategory.DEADLINE.name ||
            e.category == EventCategory.ASSIGNMENT.name ||
            e.category == EventCategory.COLLEGE_EXAM.name

    private fun buildBytewiseOverview(
        completions: List<BytewiseCompletionEntity>,
        plannedLectures: List<BytewisePlannedLectureEntity>,
        metaList: List<BytewiseSyncMetaEntity>,
        sessionLinks: List<BytewiseSessionLinkEntity>,
        outboundEvents: List<BytewiseOutboundEventEntity>
    ): BytewiseOverviewState {
        val meta = metaList.associate { it.key to it.value }
        val activeCompletions = completions.filter { it.isActive }
        val activeDays = activeCompletions.map { it.day }.toSet()
        val activeSessionIds = activeCompletions.mapNotNull { it.sessionId.ifBlank { null } }.toSet()
        val totalSessions = catalog.meta.totalSessions.coerceAtLeast(1)
        val completedCount = activeDays.size.coerceAtMost(totalSessions)
        val overallPct = completedCount.toFloat() / totalSessions.toFloat()

        val heldModuleIds = io.github.impostor343.luma.sync.BytewisePlansParser.parseStatusSet(meta["held_module_ids"])
        val skippedModuleIds = io.github.impostor343.luma.sync.BytewisePlansParser.parseStatusSet(meta["skipped_module_ids"])
        val heldTopicIds = io.github.impostor343.luma.sync.BytewisePlansParser.parseStatusSet(meta["held_topic_ids"])
        val skippedTopicIds = io.github.impostor343.luma.sync.BytewisePlansParser.parseStatusSet(meta["skipped_topic_ids"])

        val sessionsByModule = catalog.sessions.groupBy { it.moduleId }
        val sessionsByTopic = catalog.sessions.groupBy { it.topicId }
        val topicsByModule = catalog.topics.groupBy { it.moduleId }

        val moduleItems = catalog.modules.map { mod ->
            val modSessions = sessionsByModule[mod.id].orEmpty()
            val modTotal = modSessions.size.coerceAtLeast(mod.days).coerceAtLeast(1)
            val modDone = modSessions.count { it.day in activeDays }
            val modStatus = when {
                mod.id in skippedModuleIds -> io.github.impostor343.luma.sync.BytewisePlansParser.STATUS_SKIPPED
                mod.id in heldModuleIds -> io.github.impostor343.luma.sync.BytewisePlansParser.STATUS_HOLD
                else -> ""
            }
            val topicItems = topicsByModule[mod.id].orEmpty().map { topic ->
                val tSessions = sessionsByTopic[topic.id].orEmpty()
                val tTotal = tSessions.size.coerceAtLeast(topic.days.size).coerceAtLeast(1)
                val tDone = tSessions.count { it.day in activeDays }
                val topicStatus = when {
                    topic.id in skippedTopicIds || mod.id in skippedModuleIds -> io.github.impostor343.luma.sync.BytewisePlansParser.STATUS_SKIPPED
                    topic.id in heldTopicIds || mod.id in heldModuleIds -> io.github.impostor343.luma.sync.BytewisePlansParser.STATUS_HOLD
                    else -> ""
                }
                BytewiseTopicProgressItem(
                    topic = topic,
                    completedSessions = tDone,
                    totalSessions = tTotal,
                    percent = (tDone.toFloat() / tTotal.toFloat()).coerceIn(0f, 1f),
                    status = topicStatus
                )
            }
            BytewiseModuleProgressItem(
                module = mod,
                completedSessions = modDone,
                totalSessions = modTotal,
                percent = (modDone.toFloat() / modTotal.toFloat()).coerceIn(0f, 1f),
                topics = topicItems,
                status = modStatus
            )
        }

        val sortedPlanned = plannedLectures.sortedWith(
            compareBy<BytewisePlannedLectureEntity> { it.scheduledDate }
                .thenBy { it.orderInDay }
                .thenBy { it.day }
                .thenBy { it.planItemId }
        )

        val metaActive = io.github.impostor343.luma.sync.BytewiseActiveSessionMeta(
            day = meta["active_day"]?.toIntOrNull() ?: 0,
            sessionId = meta["active_session_id"].orEmpty(),
            title = meta["active_session_title"].orEmpty(),
            moduleId = meta["active_module_id"].orEmpty(),
            topicId = meta["active_topic_id"].orEmpty(),
            source = "BYTEWISE_LIVE"
        )
        val resolvedLive = io.github.impostor343.luma.sync.BytewisePlansParser.resolveCurrentActiveSession(
            metaActive = metaActive,
            plannedLectures = sortedPlanned,
            activeCompletedDays = activeDays,
            heldModuleIds = heldModuleIds,
            skippedModuleIds = skippedModuleIds,
            heldTopicIds = heldTopicIds,
            skippedTopicIds = skippedTopicIds
        )

        // Prefer Bytewise's live active session; fallback skips HOLD/SKIPPED modules & topics so they never appear as pending.
        val nextSession = (resolvedLive?.takeIf { it.day > 0 }?.let { live ->
            catalog.sessions.firstOrNull { it.day == live.day }
        }) ?: (resolvedLive?.sessionId?.takeIf { it.isNotBlank() }?.let { sid ->
            catalog.sessions.firstOrNull { it.id == sid }
        }) ?: catalog.sessions.firstOrNull { s ->
            s.day !in activeDays &&
                s.moduleId !in heldModuleIds &&
                s.moduleId !in skippedModuleIds &&
                s.topicId !in heldTopicIds &&
                s.topicId !in skippedTopicIds
        } ?: catalog.sessions.lastOrNull()

        val currentMod = resolvedLive?.moduleId?.takeIf { it.isNotBlank() }?.let { mid ->
            catalog.modules.firstOrNull { it.id == mid }
        } ?: nextSession?.let { ns -> catalog.modules.firstOrNull { it.id == ns.moduleId } }

        val currentTopic = resolvedLive?.topicId?.takeIf { it.isNotBlank() }?.let { tid ->
            catalog.topics.firstOrNull { it.id == tid }
        } ?: nextSession?.let { ns -> catalog.topics.firstOrNull { it.id == ns.topicId } }

        val activeTitle = resolvedLive?.title?.takeIf { it.isNotBlank() } ?: nextSession?.title.orEmpty()
        val isLive = resolvedLive != null

        val appCtx = getApplication<Application>()
        val installed = BytewiseSyncAuth.isBytewiseInstalled(appCtx)
        val trusted = if (installed) BytewiseSyncAuth.isTrustedBytewiseInstalled(appCtx) else false

        val plansModuleCount = meta["plans_module_count"]?.toIntOrNull()
            ?: sortedPlanned.mapNotNull { it.moduleId.ifBlank { null } }.distinct().size

        return BytewiseOverviewState(
            totalSessions = totalSessions,
            completedSessions = completedCount,
            overallPercent = overallPct,
            nextSession = nextSession,
            activeSessionTitle = activeTitle,
            activeSessionSource = resolvedLive?.source.orEmpty(),
            isLiveActiveSession = isLive,
            currentModule = currentMod,
            currentTopic = currentTopic,
            heldModuleIds = heldModuleIds,
            skippedModuleIds = skippedModuleIds,
            heldTopicIds = heldTopicIds,
            skippedTopicIds = skippedTopicIds,
            moduleProgress = moduleItems,
            recentCompletions = completions.take(25),
            allCompletions = completions,
            plannedLectures = sortedPlanned,
            activeCompletedDays = activeDays,
            activeCompletedSessionIds = activeSessionIds,
            plansUpdatedAt = meta["plans_updated_at"].orEmpty(),
            plansReason = meta["plans_reason"].orEmpty(),
            plansModuleCount = plansModuleCount,
            bytewiseInstalled = installed,
            bytewiseTrusted = trusted,
            connectionStatus = meta["connection_status"] ?: if (installed) "Ready to sync" else "Bytewise not installed",
            lastSyncAt = meta["last_sync_at"].orEmpty(),
            pendingOutboxCount = meta["pending_outbox_count"]?.toLongOrNull() ?: 0L,
            sourceEpoch = meta["source_epoch"].orEmpty(),
            lastError = meta["last_error"].orEmpty(),
            sessionLinksByPlanId = sessionLinks.associateBy { it.planItemId },
            sessionLinksByEventId = sessionLinks.associateBy { it.calendarEventId },
            pendingLumaOutboundCount = outboundEvents.count { !it.syncedToBytewise }
        )
    }

    fun clearSnackbar() {
        _snackbar.value = null
    }

    fun showMessage(msg: String) {
        _snackbar.value = msg
    }

    fun triggerFlashForEventId(eventId: String) {
        viewModelScope.launch {
            val evt = repo.db.calendarEventDao().getById(eventId)
            if (evt != null) _flashEvent.value = evt
        }
    }

    fun dismissFlashEvent() {
        _flashEvent.value = null
    }

    fun snoozeFlashEvent(event: CalendarEventEntity) {
        val link = uiState.value.bytewise.linkForEvent(event.id)
        val snoozeMin = link?.snoozeMinutes?.takeIf { it > 0 }
            ?: io.github.impostor343.luma.domain.SnoozePolicy.DEFAULT_SNOOZE_MINUTES
        val nowMin = ProductivityInputBuilder.nowMinuteOfDay()
        val isEndCheck = event.endTimeMinutes != null && nowMin >= event.endTimeMinutes
        _flashEvent.value = null
        viewModelScope.launch {
            val latest = repo.db.calendarEventDao().getById(event.id) ?: event
            val updated = io.github.impostor343.luma.domain.SnoozePolicy.applySnoozeToEvent(latest, snoozeMin)
            repo.db.calendarEventDao().upsert(updated)
            val existingLink = repo.db.bytewiseSyncDao().getSessionLinkByEventId(updated.id)
            if (existingLink != null && updated.startTimeMinutes != null) {
                val newEnd = updated.endTimeMinutes ?: (updated.startTimeMinutes + existingLink.durationLimitMinutes)
                repo.db.bytewiseSyncDao().upsertSessionLink(
                    existingLink.copy(
                        startTimeMinutes = updated.startTimeMinutes,
                        endTimeMinutes = newEnd,
                        updatedAt = updated.updatedAt
                    )
                )
            }
            val rules = repo.db.reminderRuleDao().getForEvent(updated.id)
            val ctx = getApplication<android.app.Application>()
            ReminderScheduler.cancelForEvent(ctx, updated.id, rules)
            if (isEndCheck) {
                ReminderScheduler.scheduleTaskEndSnooze(
                    context = ctx,
                    eventId = updated.id,
                    title = updated.title,
                    category = updated.category,
                    minutes = snoozeMin,
                    scheduledDateIso = updated.dateIso,
                    scheduledStartMin = updated.startTimeMinutes ?: -1,
                    scheduledEndMin = updated.endTimeMinutes ?: -1
                )
            } else {
                ReminderScheduler.scheduleForEvent(
                    context = ctx,
                    event = updated,
                    rules = rules,
                    useFlashEnd = existingLink?.useFlashEnd ?: true,
                    snoozeMinutes = snoozeMin
                )
            }
            io.github.impostor343.luma.widgets.LumaWidgetUpdater.refreshAll(ctx)
            showMessage("Snoozed \"${updated.title}\" +${snoozeMin}m (-2 pts).")
        }
    }

    fun dismissReviewPrompts() {
        _reviewPromptEvent.value = null
        _reviewPromptFreestyle.value = null
    }

    // --- Calendar Events & Multi-Reminders ---
    fun saveEvent(event: CalendarEventEntity, reminders: List<ReminderRuleEntity>) {
        viewModelScope.launch {
            repo.saveEventWithReminders(event, reminders)
            showMessage("Saved \"${event.title}\".")
        }
    }

    fun quickCreateEvent(
        title: String,
        category: EventCategory,
        dateIso: String,
        startMinutes: Int,
        endMinutes: Int
    ) {
        viewModelScope.launch {
            val eventId = java.util.UUID.randomUUID().toString()
            val now = System.currentTimeMillis()
            val event = CalendarEventEntity(
                id = eventId,
                title = title.trim().ifBlank { category.label },
                category = category.name,
                dateIso = dateIso,
                startTimeMinutes = startMinutes,
                endTimeMinutes = endMinutes,
                isDeadline = category == EventCategory.DEADLINE || category == EventCategory.ASSIGNMENT || category == EventCategory.COLLEGE_EXAM,
                createdAt = now,
                updatedAt = now
            )
            val defaults = repo.getDefaultRemindersForCategory(category)
            val boundRules = defaults.map { rule ->
                rule.copy(
                    id = java.util.UUID.randomUUID().toString(),
                    eventId = eventId
                )
            }
            repo.saveEventWithReminders(event, boundRules)
            showMessage("Added \"${event.title}\".")
        }
    }

    fun rescheduleEventTime(eventId: String, startMinutes: Int, endMinutes: Int) {
        viewModelScope.launch {
            repo.rescheduleEventTime(eventId, startMinutes, endMinutes)
            showMessage("Updated schedule time.")
        }
    }

    /** Opens the post-task review prompt for a task the user confirmed as done from the end-time check. */
    fun openReviewForEvent(eventId: String) {
        viewModelScope.launch {
            repo.db.calendarEventDao().getById(eventId)?.let { _reviewPromptEvent.value = it }
        }
    }

    fun toggleEventComplete(event: CalendarEventEntity) {
        viewModelScope.launch {
            val nextDone = !event.isCompleted
            repo.toggleEventCompleted(event, nextDone)
            if (nextDone && uiState.value.settings.postTaskReviewPrompts && EventCategory.fromNameOrDefault(event.category).reviewable) {
                _reviewPromptEvent.value = event
            }
        }
    }

    fun completeEventWithOptions(
        event: CalendarEventEntity,
        actualStartMinutes: Int?,
        actualEndMinutes: Int?,
        actualDurationMinutes: Int?,
        completionMode: String
    ) {
        viewModelScope.launch {
            repo.completeEventWithOptions(
                event = event,
                actualStartMinutes = actualStartMinutes,
                actualEndMinutes = actualEndMinutes,
                actualDurationMinutes = actualDurationMinutes,
                completionMode = completionMode
            )
            val modeLabel = if (completionMode == io.github.impostor343.luma.domain.TaskCompletionPolicy.MODE_PARTIAL) {
                "Partially completed"
            } else {
                "Completed"
            }
            val durLabel = actualDurationMinutes?.let { " (${it}m)" }.orEmpty()
            showMessage("$modeLabel: \"${event.title}\"$durLabel")
            if (uiState.value.settings.postTaskReviewPrompts && EventCategory.fromNameOrDefault(event.category).reviewable) {
                _reviewPromptEvent.value = event.copy(isCompleted = true)
            }
        }
    }

    fun markEventNotCompleted(event: CalendarEventEntity) {
        viewModelScope.launch {
            repo.toggleEventCompleted(event, false)
            val isBw = event.category == EventCategory.BYTEWISE.name || event.id.startsWith("bw_plan_")
            if (isBw) {
                repo.recordBytewiseMissedForEvent(event.id)
                showMessage("Marked \"${event.title}\" not completed (-5 pts).")
            } else {
                showMessage("Marked \"${event.title}\" as not completed.")
            }
        }
    }

    fun deleteEvent(eventId: String) {
        viewModelScope.launch {
            repo.deleteEvent(eventId)
            showMessage("Event deleted. Linked reviews remain saved.")
        }
    }

    fun saveDefaultReminder(rule: ReminderRuleEntity) {
        viewModelScope.launch {
            repo.upsertDefaultReminderRule(rule)
            showMessage("Reminder rule saved.")
        }
    }

    fun deleteReminderRule(ruleId: String) {
        viewModelScope.launch {
            repo.deleteReminderRule(ruleId)
        }
    }

    suspend fun getDefaultRemindersForCategory(category: EventCategory): List<ReminderRuleEntity> =
        repo.getDefaultRemindersForCategory(category)

    // --- Freestyle Mode ---
    fun setFreestyleState(state: FreestyleState) {
        viewModelScope.launch {
            repo.prefs.setFreestyleState(state)
            when (state) {
                FreestyleState.ON -> {
                    if (uiState.value.settings.freestyleHourlyCheckIn) {
                        ReminderScheduler.scheduleFreestyleCheckIn(getApplication())
                    } else {
                        ReminderScheduler.cancelFreestyleCheckIn(getApplication())
                    }
                }
                FreestyleState.PAUSE, FreestyleState.OFF -> ReminderScheduler.cancelFreestyleCheckIn(getApplication())
            }
        }
    }

    val seriesList: StateFlow<List<SeriesEntity>> =
        repo.seriesFlow.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun saveSeries(series: SeriesEntity) {
        viewModelScope.launch { repo.upsertSeries(series) }
    }

    fun updateSeriesPoster(seriesId: String, coverUri: String?, coverText: String) {
        viewModelScope.launch {
            repo.updateSeriesPoster(seriesId, coverUri, coverText)
            showMessage("Series poster updated.")
        }
    }

    fun deleteSeries(id: String) {
        viewModelScope.launch { repo.deleteSeries(id) }
    }

    fun refreshFreestyleClock() {
        _clock.value = FreestyleTimerStore.read(getApplication())
    }

    private fun saveClock(c: FreestyleClock) {
        FreestyleTimerStore.write(getApplication(), c)
        _clock.value = c
    }

    /** START: begins a session, or resumes a paused one. The hourly check-in runs while ON. */
    fun freestyleStart() {
        val now = System.currentTimeMillis()
        val next = _clock.value.startOrResume(now)
        saveClock(next)
        setFreestyleState(FreestyleState.ON)
    }

    /** PAUSE: freezes the clock and stops the hourly check-in until START is pressed again. */
    fun freestylePause() {
        val now = System.currentTimeMillis()
        val next = _clock.value.pauseAt(now)
        saveClock(next)
        setFreestyleState(FreestyleState.PAUSE)
    }

    /**
     * STOP: saves any remaining unlogged session time since the last start/checkpoint, then ends the clock.
     * Any length is allowed, including under an hour. Categories run sequentially from the active segment start.
     */
    fun freestyleStop(splits: List<FreestyleSplit>) {
        val prevClock = _clock.value
        val start = prevClock.sessionStartMs
        val now = System.currentTimeMillis()
        saveClock(FreestyleClock())
        FreestyleTimerStore.cancelCheckInNotification(getApplication())
        setFreestyleState(FreestyleState.OFF)
        if (start == 0L || splits.isEmpty()) return
        viewModelScope.launch {
            val inputs = splits.map { FreestyleSplitInput(it.type, it.title, it.minutes, it.appsCsv) }
            val logs = FreestyleTimelinePlanner.buildSplitLogs(
                splits = inputs,
                nowMs = now,
                sessionStartMs = start,
                anchorAtSessionStart = true,
                zone = LumaTime.zone()
            )
            var firstLog: FreestyleLogEntity? = null
            logs.forEach { log ->
                repo.addFreestyleLog(log)
                if (firstLog == null) firstLog = log
            }
            if (uiState.value.settings.postTaskReviewPrompts && firstLog != null) {
                _reviewPromptFreestyle.value = firstLog
            }
        }
    }

    /**
     * Saves each category as its own freestyle log.
     * If Freestyle is currently active (e.g. opened from check-in notification or while running),
     * also advances the active Freestyle start time to [now] so tracking continues cleanly from
     * this moment without duplicating previously logged minutes when stopped later.
     */
    fun logFreestyleSplits(splits: List<FreestyleSplit>, notes: String) {
        if (splits.isEmpty()) return
        val now = System.currentTimeMillis()
        val currentClock = _clock.value
        val wasActive = currentClock.isActive
        if (wasActive) {
            _clock.value = FreestyleTimerStore.checkpointAfterLog(getApplication(), now)
        }
        viewModelScope.launch {
            if (wasActive) {
                repo.prefs.checkpointFreestyle(now)
            }
            val inputs = splits.map { FreestyleSplitInput(it.type, it.title, it.minutes, it.appsCsv) }
            val logs = FreestyleTimelinePlanner.buildSplitLogs(
                splits = inputs,
                nowMs = now,
                sessionStartMs = currentClock.sessionStartMs,
                anchorAtSessionStart = false,
                notes = notes,
                zone = LumaTime.zone()
            )
            var firstLog: FreestyleLogEntity? = null
            logs.forEach { log ->
                repo.addFreestyleLog(log)
                if (firstLog == null) firstLog = log
            }
            val totalMins = logs.sumOf { it.durationMinutes }
            if (wasActive && totalMins > 0) {
                showMessage("Logged ${totalMins}m • Freestyle continues from now.")
            }
            // Review prompt opens for the first category; every category can still be reviewed later.
            if (uiState.value.settings.postTaskReviewPrompts && firstLog != null) {
                _reviewPromptFreestyle.value = firstLog
            }
        }
    }

    fun updateFreestyleLog(log: FreestyleLogEntity) {
        viewModelScope.launch {
            repo.updateFreestyleLog(log)
            showMessage("Updated Freestyle log & synced Screen Time.")
        }
    }

    fun deleteFreestyleLog(id: String) {
        viewModelScope.launch { repo.deleteFreestyleLog(id) }
    }

    fun saveManualScreenTime(entry: ManualScreenTimeEntity) {
        viewModelScope.launch {
            repo.upsertManualScreenTime(entry)
            showMessage("Saved ${entry.minutes}m for ${entry.appName}.")
        }
    }

    fun deleteManualScreenTime(id: String) {
        viewModelScope.launch {
            repo.deleteManualScreenTime(id)
        }
    }

    fun updateScreenTimeDailyGoal(minutes: Int) {
        viewModelScope.launch {
            repo.prefs.setScreenTimeDailyGoal(minutes)
        }
    }

    fun addCustomTrackedApp(appName: String) {
        viewModelScope.launch {
            repo.prefs.addCustomTrackedApp(appName)
        }
    }

    fun removeCustomTrackedApp(appName: String) {
        viewModelScope.launch {
            repo.prefs.removeCustomTrackedApp(appName)
        }
    }

    fun setScreenTimeAppLimit(appName: String, limitMinutes: Int?) {
        viewModelScope.launch {
            repo.prefs.setAppDailyLimit(appName, limitMinutes)
        }
    }

    // --- College Semesters, Subjects, Timetable, Attendance ---
    fun saveSemester(semester: SemesterEntity, makeActive: Boolean = false) {
        viewModelScope.launch {
            repo.upsertSemester(semester, makeActive)
            showMessage("Saved ${semester.name}.")
        }
    }

    fun switchSemester(semesterId: String) {
        viewModelScope.launch {
            repo.switchActiveSemester(semesterId)
        }
    }

    fun archiveSemester(semester: SemesterEntity, archived: Boolean) {
        viewModelScope.launch {
            repo.archiveSemester(semester, archived)
            showMessage(if (archived) "${semester.name} archived." else "${semester.name} restored.")
        }
    }

    fun saveSubject(subject: SubjectEntity) {
        viewModelScope.launch {
            repo.upsertSubject(subject)
            showMessage("Saved subject ${subject.name}.")
        }
    }

    fun deleteSubject(id: String) {
        viewModelScope.launch { repo.deleteSubject(id) }
    }

    fun saveLecture(lecture: TimetableLectureEntity) {
        viewModelScope.launch {
            repo.upsertLecture(lecture)
            showMessage("Timetable lecture saved.")
        }
    }

    fun deleteLecture(id: String) {
        viewModelScope.launch { repo.deleteLecture(id) }
    }

    fun markAttendance(
        semesterId: String,
        subjectId: String,
        lectureId: String,
        dateIso: String,
        status: AttendanceStatus,
        reason: String = ""
    ) {
        viewModelScope.launch {
            repo.markAttendance(semesterId, subjectId, lectureId, dateIso, status, reason)
            showMessage("Attendance updated: ${status.label}.")
        }
    }

    val aiImportBatches: StateFlow<List<AiImportBatchRecord>>
        get() = repo.aiImportHistoryStore.batches

    fun confirmCollegeImport(payload: ImportedSemesterPayload, targetSemester: SemesterEntity?) {
        viewModelScope.launch {
            val (subs, lecs, evts) = repo.applyCollegeImport(payload, targetSemester)
            showMessage("Imported $subs subject(s), $lecs lecture(s), and $evts event(s).")
        }
    }

    fun deleteAiImportSection(batchId: String, sectionKey: String) {
        viewModelScope.launch {
            val count = repo.deleteAiImportSection(batchId, sectionKey)
            showMessage("Deleted $count ${AiImportSectionKey.labelFor(sectionKey).lowercase()} item(s) from AI import.")
        }
    }

    fun deleteAiImportBatch(batchId: String) {
        viewModelScope.launch {
            val count = repo.deleteAiImportBatch(batchId)
            showMessage("Deleted entire AI import ($count record(s)).")
        }
    }

    fun deleteAllAiImports() {
        viewModelScope.launch {
            val count = repo.deleteAllAiImports()
            showMessage("Cleared all AI imports ($count record(s)).")
        }
    }

    fun batchUpdateSavedEvents(
        eventIds: Collection<String>,
        newCategory: EventCategory? = null,
        newDateIso: String? = null,
        shiftDays: Int = 0,
        newStartTimeMinutes: Int? = null,
        newEndTimeMinutes: Int? = null,
        updateTimes: Boolean = false,
        newLocation: String? = null,
        newDescription: String? = null,
        newSubjectId: String? = null
    ) {
        viewModelScope.launch {
            val count = repo.batchUpdateSavedEvents(
                eventIds = eventIds,
                newCategory = newCategory,
                newDateIso = newDateIso,
                shiftDays = shiftDays,
                newStartTimeMinutes = newStartTimeMinutes,
                newEndTimeMinutes = newEndTimeMinutes,
                updateTimes = updateTimes,
                newLocation = newLocation,
                newDescription = newDescription,
                newSubjectId = newSubjectId
            )
            if (count == 0) {
                showMessage("No saved events updated.")
            } else if (newCategory != null && newDateIso == null && shiftDays == 0 && !updateTimes && newLocation == null && newDescription == null && newSubjectId == null) {
                showMessage("Updated category to ${newCategory.label} for $count event(s).")
            } else {
                showMessage("Updated $count event(s).")
            }
        }
    }

    fun batchDeleteAiImportedItems(
        subjectIds: Collection<String>,
        lectureIds: Collection<String>,
        eventIds: Collection<String>
    ) {
        viewModelScope.launch {
            val count = repo.batchDeleteAiImportedItems(subjectIds, lectureIds, eventIds)
            showMessage("Deleted $count selected item(s).")
        }
    }

    fun removeDuplicateCollegeRecords(semesterId: String) {
        viewModelScope.launch {
            val (lecs, evts) = repo.removeDuplicateCollegeRecords(semesterId)
            if (lecs == 0 && evts == 0) {
                showMessage("No duplicate lectures or events found in this semester.")
            } else {
                showMessage("Removed $lecs duplicate lecture(s) and $evts duplicate event(s).")
            }
        }
    }

    // --- Reviews ---
    fun saveReview(review: ReviewEntity) {
        viewModelScope.launch {
            repo.saveReview(review)
            showMessage("Review saved.")
        }
    }

    fun updateReviewPoster(reviewId: String, coverUri: String?, coverText: String, movieTitle: String? = null) {
        viewModelScope.launch {
            repo.updateReviewPoster(reviewId, coverUri, coverText, movieTitle)
            showMessage("Poster updated.")
        }
    }

    fun saveReviewWithExamQuestions(
        review: ReviewEntity,
        examQuestions: List<ExamReviewQuestionEntity>
    ) {
        viewModelScope.launch {
            repo.saveReviewWithExamQuestions(review, examQuestions)
            val msg = if (review.category == ReviewCategory.EXAMS.name && examQuestions.isNotEmpty()) {
                val fmt = PaperFormatType.fromCode(review.examFormat.ifBlank { PaperFormatType.MID_SEM_CO.code })
                val customMax = if (fmt == PaperFormatType.CUSTOM) review.examMaxMarks else 0.0
                val summary = ExamReviewScoring.calculateScore(fmt, examQuestions, customMax)
                "Exam review saved (${ExamReviewScoring.formatScoreNum(summary.totalScored)} / ${ExamReviewScoring.formatScoreNum(summary.maxScoreable)})."
            } else {
                "Review saved."
            }
            showMessage(msg)
        }
    }

    fun deleteReview(id: String) {
        viewModelScope.launch {
            repo.deleteReview(id)
            showMessage("Review deleted.")
        }
    }

    // --- Diary ---
    fun saveDiaryEntry(entry: DiaryEntryEntity) {
        viewModelScope.launch {
            repo.saveDiaryEntry(entry)
            showMessage("Diary entry saved & synced to Calendar.")
        }
    }

    fun deleteDiaryEntry(id: String) {
        viewModelScope.launch {
            repo.deleteDiaryEntry(id)
            showMessage("Diary entry deleted.")
        }
    }

    fun moveOverdueEventsToToday() {
        viewModelScope.launch {
            val todayIso = LocalDate.now(LumaTime.zone()).toString()
            val overdue = repo.db.calendarEventDao().getAllSnapshot().filter {
                !it.isCompleted &&
                    !DayViewHelpers.isDiaryCalendarMarker(it) &&
                    it.dateIso < todayIso &&
                    EventCategory.fromNameOrDefault(it.category).main != io.github.impostor343.luma.data.model.MainCategory.EVENT
            }
            if (overdue.isEmpty()) {
                showMessage("No overdue items to move.")
                return@launch
            }
            overdue.forEach { evt ->
                val rules = repo.db.reminderRuleDao().getForEvent(evt.id)
                repo.saveEventWithReminders(evt.copy(dateIso = todayIso), rules)
            }
            showMessage("Moved ${overdue.size} overdue item${if (overdue.size == 1) "" else "s"} to today.")
        }
    }

    fun quickSaveWinToDiary(title: String, body: String) {
        viewModelScope.launch {
            val todayIso = LocalDate.now(LumaTime.zone()).toString()
            val nowMinute = ProductivityInputBuilder.nowMinuteOfDay()
            val nowMs = System.currentTimeMillis()
            val entry = DiaryEntryEntity(
                id = UUID.randomUUID().toString(),
                dateIso = todayIso,
                timeMinutes = nowMinute,
                title = title.trim().ifBlank { "Today's Win" },
                body = body.trim().ifBlank { title.trim() },
                mood = io.github.impostor343.luma.data.model.DiaryMood.PROUD.name,
                tagsCsv = "Win",
                createdAt = nowMs,
                updatedAt = nowMs
            )
            repo.saveDiaryEntry(entry)
            showMessage("Saved win to Diary.")
        }
    }

    // --- Bytewise Offline Two-Way Sync, Scheduling & App Switching ---
    fun syncBytewiseNow() {
        viewModelScope.launch {
            val res = repo.syncBytewiseNow()
            showMessage(res.message)
        }
    }

    fun openBytewiseApp() {
        val opened = repo.openBytewiseApp()
        if (!opened) {
            showMessage("Bytewise is not installed on this device yet. Install the separate Bytewise APK to switch directly.")
        }
    }

    fun saveBytewiseSessionPlan(
        planItemId: String,
        day: Int,
        sessionId: String,
        title: String,
        moduleName: String,
        topicName: String,
        phase: String,
        dayFocus: String,
        dateIso: String,
        startTimeMinutes: Int,
        endTimeMinutes: Int,
        remindBeforeMinutes: Int,
        useNotification: Boolean,
        useFlashStart: Boolean,
        useFlashEnd: Boolean,
        soundEnabled: Boolean,
        vibrateEnabled: Boolean,
        alarmMode: String,
        alarmSoundUri: String?,
        snoozeMinutes: Int,
        isCompleted: Boolean
    ) {
        viewModelScope.launch {
            repo.saveBytewiseSessionPlan(
                planItemId = planItemId,
                day = day,
                sessionId = sessionId,
                title = title,
                moduleName = moduleName,
                topicName = topicName,
                phase = phase,
                dayFocus = dayFocus,
                dateIso = dateIso,
                startTimeMinutes = startTimeMinutes,
                endTimeMinutes = endTimeMinutes,
                remindBeforeMinutes = remindBeforeMinutes,
                useNotification = useNotification,
                useFlashStart = useFlashStart,
                useFlashEnd = useFlashEnd,
                soundEnabled = soundEnabled,
                vibrateEnabled = vibrateEnabled,
                alarmMode = alarmMode,
                alarmSoundUri = alarmSoundUri,
                snoozeMinutes = snoozeMinutes,
                isCompleted = isCompleted
            )
            showMessage("Bytewise session schedule & alerts saved.")
        }
    }

    fun deleteBytewiseSession(planItemId: String, eventId: String? = null) {
        viewModelScope.launch {
            repo.syncManager.deleteBytewiseSession(planItemId, eventId)
            showMessage("Bytewise session deleted.")
        }
    }

    fun toggleBytewiseSessionCompleted(
        planItemId: String,
        day: Int,
        sessionId: String,
        title: String,
        moduleId: String = "",
        moduleName: String = "",
        topicId: String = "",
        topicName: String = "",
        phase: String = "",
        completed: Boolean
    ) {
        viewModelScope.launch {
            repo.setBytewiseSessionCompleted(
                planItemId = planItemId,
                day = day,
                sessionId = sessionId,
                title = title,
                moduleId = moduleId,
                moduleName = moduleName,
                topicId = topicId,
                topicName = topicName,
                phase = phase,
                completed = completed
            )
            showMessage(
                if (completed) "Completed Bytewise session (+points) & synced."
                else "Marked Bytewise session incomplete."
            )
            if (completed && uiState.value.settings.postTaskReviewPrompts) {
                val eventId = io.github.impostor343.luma.sync.BytewiseSyncManager.eventIdForPlan(planItemId)
                val linked = repo.db.calendarEventDao().getById(eventId)
                val promptEvent = linked ?: CalendarEventEntity(
                    id = eventId,
                    title = if (day > 0 && !title.startsWith("Day $day")) "Day $day: $title" else title,
                    description = listOf(moduleName, topicName).filter { it.isNotBlank() }.joinToString(" • "),
                    category = EventCategory.BYTEWISE.name,
                    dateIso = uiState.value.todayIso,
                    isCompleted = true
                )
                _reviewPromptEvent.value = promptEvent
            }
        }
    }

    fun setBytewiseModuleSyncEnabled(enabled: Boolean) = viewModelScope.launch {
        repo.prefs.updateBytewiseSessionDefaults(moduleSyncEnabled = enabled)
        if (enabled) {
            repo.syncManager.materializePlannedLecturesToSchedule()
            LumaWidgetUpdater.refreshAll(getApplication())
            showMessage("Bytewise module synchronization enabled.")
        } else {
            showMessage("Bytewise module synchronization placed on hold.")
        }
    }

    fun updateBytewiseSessionDefaults(
        moduleSyncEnabled: Boolean? = null,
        autoSchedulePlanned: Boolean? = null,
        defaultStartMinutes: Int? = null,
        defaultDurationMinutes: Int? = null,
        useEstimatedDuration: Boolean? = null,
        remindBeforeMinutes: Int? = null,
        useNotification: Boolean? = null,
        useFlashStart: Boolean? = null,
        useFlashEnd: Boolean? = null,
        soundEnabled: Boolean? = null,
        vibrateEnabled: Boolean? = null,
        alarmMode: String? = null,
        alarmToneUri: String? = null,
        snoozeMinutes: Int? = null
    ) = viewModelScope.launch {
        repo.prefs.updateBytewiseSessionDefaults(
            moduleSyncEnabled = moduleSyncEnabled,
            autoSchedulePlanned = autoSchedulePlanned,
            defaultStartMinutes = defaultStartMinutes,
            defaultDurationMinutes = defaultDurationMinutes,
            useEstimatedDuration = useEstimatedDuration,
            remindBeforeMinutes = remindBeforeMinutes,
            useNotification = useNotification,
            useFlashStart = useFlashStart,
            useFlashEnd = useFlashEnd,
            soundEnabled = soundEnabled,
            vibrateEnabled = vibrateEnabled,
            alarmMode = alarmMode,
            alarmToneUri = alarmToneUri,
            snoozeMinutes = snoozeMinutes
        )
    }

    fun applyBytewiseDefaultsToUpcoming() = viewModelScope.launch {
        repo.applyBytewiseDefaultsToUpcoming()
        showMessage("Applied Bytewise defaults to upcoming uncustomized sessions.")
    }

    // --- Settings & Backup ---
    /** Called after Customize saves lines, points, names or mascot percentages. */
    fun onCustomizationChanged() = viewModelScope.launch { repo.prefs.bumpCustomRevision() }
    fun setThemeMode(mode: ThemeMode) = viewModelScope.launch { repo.prefs.setThemeMode(mode) }
    fun setAccentPreset(preset: AccentPreset) = viewModelScope.launch { repo.prefs.setAccentPreset(preset) }
    fun setFontScalePreset(preset: FontScalePreset) = viewModelScope.launch { repo.prefs.setFontScalePreset(preset) }
    fun setFontScaleMultiplier(multiplier: Float) = viewModelScope.launch { repo.prefs.setFontScaleMultiplier(multiplier) }
    fun setAutoFontScaling(enabled: Boolean) = viewModelScope.launch { repo.prefs.setAutoFontScaling(enabled) }
    fun setFontStyle(preset: FontStylePreset) = viewModelScope.launch { repo.prefs.setFontStylePreset(preset) }
    fun setColorMix(preset: ColorMixPreset) = viewModelScope.launch { repo.prefs.setColorMixPreset(preset) }
    fun setReducedMotionOverride(enabled: Boolean) = viewModelScope.launch { repo.prefs.setReducedMotionOverride(enabled) }
    fun setCategoryColor(category: EventCategory, hex: String) = viewModelScope.launch {
        repo.prefs.setCategoryColor(category, hex)
        LumaWidgetUpdater.refreshAll(getApplication())
    }
    fun resetCategoryColors() = viewModelScope.launch {
        repo.prefs.resetCategoryColors()
        LumaWidgetUpdater.refreshAll(getApplication())
    }

    fun updateCalendarTimeSettings(
        use24HourTime: Boolean? = null,
        weekStartsMonday: Boolean? = null,
        dayTimelineStartHour: Int? = null,
        dayTimelineEndHour: Int? = null
    ) = viewModelScope.launch {
        repo.prefs.updateCalendarTimeSettings(use24HourTime, weekStartsMonday, dayTimelineStartHour, dayTimelineEndHour)
        LumaWidgetUpdater.refreshAll(getApplication())
    }

    fun updateModuleSettings(
        showCollegeTab: Boolean? = null,
        collegeCustomLabel: String? = null,
        freestyleHourlyCheckIn: Boolean? = null,
        diaryCalendarMarkers: Boolean? = null,
        postTaskReviewPrompts: Boolean? = null
    ) = viewModelScope.launch {
        repo.prefs.updateModuleSettings(
            showCollegeTab, collegeCustomLabel, freestyleHourlyCheckIn, diaryCalendarMarkers, postTaskReviewPrompts
        )
        if (freestyleHourlyCheckIn == false) {
            ReminderScheduler.cancelFreestyleCheckIn(getApplication())
        } else if (freestyleHourlyCheckIn == true && uiState.value.settings.freestyleState == FreestyleState.ON) {
            ReminderScheduler.scheduleFreestyleCheckIn(getApplication())
        }
    }

    fun updateWidgetSettings(
        mascotDeadlineDays: Int? = null,
        mascotIncludeExams: Boolean? = null,
        mascotTapAction: String? = null,
        calendarShowEvents: Boolean? = null,
        calendarHideCompleted: Boolean? = null,
        calendarMaxChips: Int? = null,
        agendaDefaultSection: String? = null,
        agendaShowAttendanceBanner: Boolean? = null,
        agendaShowLectures: Boolean? = null,
        agendaShowCollegeEvents: Boolean? = null,
        agendaShowPersonalEvents: Boolean? = null,
        agendaShowCompleted: Boolean? = null,
        agendaHorizonDays: Int? = null,
        agendaMaxItems: Int? = null
    ) = viewModelScope.launch {
        repo.prefs.updateWidgetSettings(
            mascotDeadlineDays, mascotIncludeExams, mascotTapAction,
            calendarShowEvents, calendarHideCompleted, calendarMaxChips,
            agendaDefaultSection, agendaShowAttendanceBanner, agendaShowLectures,
            agendaShowCollegeEvents, agendaShowPersonalEvents, agendaShowCompleted,
            agendaHorizonDays, agendaMaxItems
        )
        LumaWidgetUpdater.refreshAll(getApplication())
    }

    fun refreshAllWidgets() {
        LumaWidgetUpdater.refreshAll(getApplication())
        showMessage("All home-screen widgets refreshed.")
    }

    val flashConfigs: StateFlow<List<FlashInterruptionConfigEntity>> = repo.flashConfigsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val flashLogs: StateFlow<List<FlashInterruptionLogEntity>> = repo.flashLogsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun saveFlashConfig(config: FlashInterruptionConfigEntity) {
        viewModelScope.launch {
            repo.upsertFlashConfig(config)
            showMessage("Saved Flash rule for ${config.targetLabel.ifBlank { "target" }}.")
        }
    }

    fun deleteFlashConfig(targetKey: String) {
        viewModelScope.launch {
            repo.deleteFlashConfig(targetKey)
            showMessage("Reset Flash rule to inherited default.")
        }
    }

    fun logFlashOutcome(
        event: CalendarEventEntity,
        targetKey: String,
        outcome: String,
        durationSeconds: Int,
        elapsedSeconds: Int
    ) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            repo.insertFlashLog(
                FlashInterruptionLogEntity(
                    id = UUID.randomUUID().toString(),
                    eventId = event.id,
                    targetKey = targetKey,
                    title = event.title,
                    category = event.category,
                    outcome = outcome,
                    durationSeconds = durationSeconds,
                    elapsedSeconds = elapsedSeconds,
                    triggeredAt = now - elapsedSeconds * 1000L,
                    respondedAt = now,
                    dateIso = LocalDate.now(LumaTime.zone()).toString()
                )
            )
        }
    }

    fun updateInsightsConfig(config: InsightsConfig) {
        viewModelScope.launch {
            repo.prefs.updateInsightsConfig(config)
        }
    }

    fun triggerTestFlash() {
        triggerCustomTestFlash(
            targetKey = FlashInterruptionEngine.GLOBAL_KEY,
            durationSeconds = FlashInterruptionEngine.DEFAULT_DURATION_SECONDS,
            useSystemOverlay = false
        )
    }

    fun triggerCustomTestFlash(
        targetKey: String = FlashInterruptionEngine.GLOBAL_KEY,
        durationSeconds: Int = FlashInterruptionEngine.DEFAULT_DURATION_SECONDS,
        useSystemOverlay: Boolean = false
    ) {
        val configsByKey = flashConfigs.value.associateBy { it.targetKey }
        val cfg = configsByKey[targetKey]
        val rule = FlashInterruptionEngine.resolveFromMap(
            configsByKey = configsByKey,
            globalMasterEnabled = uiState.value.settings.flashInterruptionsEnabled,
            globalSoundEnabled = uiState.value.settings.notificationSoundEnabled,
            globalVibrateEnabled = uiState.value.settings.notificationVibrateEnabled
        )
        val effectiveDuration = cfg?.durationSeconds?.let { FlashInterruptionEngine.clampDurationSeconds(it) }
            ?: FlashInterruptionEngine.clampDurationSeconds(durationSeconds)
        val effectivePriority = cfg?.priority ?: rule.priority
        val todayIso = LocalDate.now(LumaTime.zone()).toString()
        val nowMin = ProductivityInputBuilder.nowMinuteOfDay()
        val previewTitle = if (cfg != null && cfg.targetLabel.isNotBlank()) {
            "Flash Preview • ${cfg.targetLabel}"
        } else {
            "Flash Interruption Preview (${FlashInterruptionEngine.formatDurationLabel(effectiveDuration)})"
        }

        if (useSystemOverlay && FlashOverlayService.canShow(getApplication())) {
            FlashOverlayService.show(
                context = getApplication(),
                eventId = "test_flash_preview",
                title = previewTitle,
                category = EventCategory.PERSONAL_TASK.name,
                timeText = io.github.impostor343.luma.reminders.ReminderScheduler.timeRangeText(
                    nowMin,
                    (nowMin + 30).coerceAtMost(1439)
                ),
                notifId = 824699,
                useFlash = cfg?.flashEnabled ?: rule.flashEnabled,
                taskEnd = false,
                snoozeMinutes = cfg?.snoozeMinutes ?: rule.snoozeMinutes,
                durationSeconds = effectiveDuration,
                priority = effectivePriority,
                targetKey = targetKey,
                playAudioDirectly = true,
                soundEnabled = cfg?.soundEnabled ?: rule.soundEnabled,
                readAloudEnabled = cfg?.readAloudEnabled ?: rule.readAloudEnabled,
                vibrateEnabled = cfg?.vibrateEnabled ?: rule.vibrateEnabled
            )
            return
        }

        _flashEvent.value = CalendarEventEntity(
            id = "test_flash_preview",
            title = previewTitle,
            description = "Rule source: ${cfg?.targetLabel ?: rule.sourceLabel} • Auto-closes in ${FlashInterruptionEngine.formatDurationLabel(effectiveDuration)}.",
            dateIso = todayIso,
            startTimeMinutes = nowMin,
            endTimeMinutes = (nowMin + 30).coerceAtMost(1439),
            category = EventCategory.PERSONAL_TASK.name,
            isCompleted = false,
            isDeadline = false
        )
    }

    fun updateMascotSettings(
        widgetEnabled: Boolean? = null,
        showDeadlineNumber: Boolean? = null,
        autoExpression: Boolean? = null,
        manualExpression: MascotExpression? = null
    ) = viewModelScope.launch {
        repo.prefs.updateMascotSettings(widgetEnabled, showDeadlineNumber, autoExpression, manualExpression)
        LumaWidgetUpdater.refreshAll(getApplication())
    }

    fun updateMascotTaskLabelSettings(
        enabled: Boolean? = null,
        mode: String? = null,
        position: String? = null,
        align: String? = null,
        textSp: Int? = null,
        maxLines: Int? = null,
        bold: Boolean? = null,
        bgEnabled: Boolean? = null,
        textColorHex: String? = null,
        gapDp: Int? = null,
        hideIdle: Boolean? = null,
        idleText: String? = null,
        showTime: Boolean? = null
    ) = viewModelScope.launch {
        repo.prefs.updateMascotTaskLabelSettings(
            enabled = enabled,
            mode = mode,
            position = position,
            align = align,
            textSp = textSp,
            maxLines = maxLines,
            bold = bold,
            bgEnabled = bgEnabled,
            textColorHex = textColorHex,
            gapDp = gapDp,
            hideIdle = hideIdle,
            idleText = idleText,
            showTime = showTime
        )
        LumaWidgetUpdater.refreshAll(getApplication())
    }

    fun recordEventActualTiming(
        eventId: String,
        actualStartMinutes: Int?,
        actualEndMinutes: Int?,
        markCompleted: Boolean? = null
    ) = viewModelScope.launch {
        repo.recordEventActualTiming(eventId, actualStartMinutes, actualEndMinutes, markCompleted)
    }

    fun updateNotificationSettings(
        flashEnabled: Boolean? = null,
        respectScreenOff: Boolean? = null,
        soundEnabled: Boolean? = null,
        vibrateEnabled: Boolean? = null,
        quietEnabled: Boolean? = null,
        quietStartHour: Int? = null,
        quietEndHour: Int? = null
    ) = viewModelScope.launch {
        repo.prefs.updateNotificationSettings(
            flashEnabled, respectScreenOff, soundEnabled, vibrateEnabled, quietEnabled, quietStartHour, quietEndHour
        )
    }

    suspend fun exportBackupJson(): String = repo.exportBackupJson()

    fun restoreBackupJson(rawJson: String) {
        viewModelScope.launch {
            repo.restoreBackupJson(rawJson)
                .onSuccess { count -> showMessage("Restored $count local records safely.") }
                .onFailure { err -> showMessage("Restore failed: ${err.message}") }
        }
    }

    fun runIntegrityCheck() {
        viewModelScope.launch {
            _integrityReport.value = repo.runDataIntegrityCheck()
        }
    }

    fun dismissIntegrityReport() {
        _integrityReport.value = null
    }

    // --- Study Vault (Chapters, PDFs/Materials, Question Bank, Revision Sessions) ---
    val subjectChapters: StateFlow<List<SubjectChapterEntity>> = repo.subjectChaptersFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val chapterMaterials: StateFlow<List<ChapterMaterialEntity>> = repo.chapterMaterialsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val subjectQuestions: StateFlow<List<SubjectQuestionEntity>> = repo.subjectQuestionsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val revisionSessions: StateFlow<List<RevisionSessionEntity>> = repo.revisionSessionsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun updateSubjectManualAttendance(
        subject: SubjectEntity,
        manualAttended: Int,
        manualAbsent: Int,
        manualOverride: Boolean
    ) {
        viewModelScope.launch {
            repo.updateSubjectManualAttendance(subject, manualAttended, manualAbsent, manualOverride)
            showMessage("Updated attendance for ${subject.name}.")
        }
    }

    fun quickAdjustSubjectAttendance(subject: SubjectEntity, attendedDelta: Int, absentDelta: Int) {
        viewModelScope.launch {
            val nextAtt = (subject.manualAttended + attendedDelta).coerceAtLeast(0)
            val nextAbs = (subject.manualAbsent + absentDelta).coerceAtLeast(0)
            repo.updateSubjectManualAttendance(subject, nextAtt, nextAbs, subject.manualOverride)
        }
    }

    fun saveSubjectChapter(chapter: SubjectChapterEntity) {
        viewModelScope.launch {
            repo.saveSubjectChapter(chapter)
            showMessage("Saved chapter \"${chapter.title}\".")
        }
    }

    fun toggleChapterRevised(chapter: SubjectChapterEntity) {
        viewModelScope.launch {
            val nextRevised = !chapter.isRevised
            repo.saveSubjectChapter(
                chapter.copy(
                    isRevised = nextRevised,
                    isCompleted = if (nextRevised) true else chapter.isCompleted,
                    revisionCount = if (nextRevised) chapter.revisionCount + 1 else chapter.revisionCount,
                    lastRevisedAt = if (nextRevised) System.currentTimeMillis() else chapter.lastRevisedAt
                )
            )
        }
    }

    fun deleteSubjectChapter(chapterId: String) {
        viewModelScope.launch {
            repo.deleteSubjectChapter(chapterId)
            showMessage("Chapter deleted.")
        }
    }

    fun saveChapterMaterial(material: ChapterMaterialEntity) {
        viewModelScope.launch {
            repo.saveChapterMaterial(material)
            showMessage("Saved material \"${material.title}\".")
        }
    }

    fun saveChapterMaterials(materials: List<ChapterMaterialEntity>) {
        if (materials.isEmpty()) return
        viewModelScope.launch {
            repo.saveChapterMaterials(materials)
            val count = materials.size
            showMessage(if (count == 1) "Uploaded \"${materials.first().title}\"." else "Uploaded $count PDFs.")
        }
    }

    fun deleteChapterMaterial(materialId: String) {
        viewModelScope.launch {
            repo.deleteChapterMaterial(materialId)
            showMessage("Material removed.")
        }
    }

    fun saveSubjectQuestion(question: SubjectQuestionEntity) {
        viewModelScope.launch {
            repo.saveSubjectQuestion(question)
            showMessage("Saved question to Question Bank.")
        }
    }

    fun importQuestionBank(
        newChapters: List<SubjectChapterEntity>,
        questions: List<SubjectQuestionEntity>
    ) {
        if (newChapters.isEmpty() && questions.isEmpty()) return
        viewModelScope.launch {
            repo.importQuestionBank(newChapters, questions)
            val chapPart = if (newChapters.isNotEmpty()) " across ${newChapters.size} new chapter${if (newChapters.size == 1) "" else "s"}" else ""
            showMessage("Imported ${questions.size} question${if (questions.size == 1) "" else "s"}$chapPart.")
        }
    }

    fun deleteSubjectQuestion(questionId: String) {
        viewModelScope.launch {
            repo.deleteSubjectQuestion(questionId)
            showMessage("Question deleted.")
        }
    }

    fun logRevisionSession(
        subjectId: String?,
        examEventId: String?,
        chapterId: String?,
        durationMinutes: Int,
        sessionTitle: String
    ) {
        viewModelScope.launch {
            val todayIso = LocalDate.now(LumaTime.zone()).toString()
            repo.logRevisionSession(
                subjectId = subjectId,
                examEventId = examEventId,
                chapterId = chapterId,
                durationMinutes = durationMinutes,
                dateIso = todayIso,
                alsoLogFreestyleStudy = true,
                sessionTitle = sessionTitle
            )
            showMessage("Logged ${durationMinutes}m revision session!")
        }
    }

    // --- Personal Top Lists (Reviews) ---
    val personalTopLists: StateFlow<List<PersonalTopListEntity>> = repo.personalTopListsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val personalTopListItems: StateFlow<List<PersonalTopListItemEntity>> = repo.personalTopListItemsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun savePersonalTopList(list: PersonalTopListEntity) {
        viewModelScope.launch {
            repo.savePersonalTopList(list)
            showMessage("Saved list \"${list.title}\".")
        }
    }

    fun deletePersonalTopList(listId: String) {
        viewModelScope.launch {
            repo.deletePersonalTopList(listId)
            showMessage("Top list deleted.")
        }
    }

    fun savePersonalTopListItem(item: PersonalTopListItemEntity) {
        viewModelScope.launch {
            repo.savePersonalTopListItem(item)
        }
    }

    fun deletePersonalTopListItem(itemId: String) {
        viewModelScope.launch {
            repo.deletePersonalTopListItem(itemId)
        }
    }

    fun reorderPersonalTopListItems(listId: String, orderedIds: List<String>) {
        viewModelScope.launch {
            repo.reorderPersonalTopListItems(listId, orderedIds)
        }
    }

    // --- Luma Media 2-Way Offline Sync ---
    val lumaMediaSyncState: StateFlow<LumaMediaSyncOverviewState> = combine(
        repo.mediaSyncMetaFlow,
        _mediaSyncing,
        _mediaStatusTick
    ) { metaList, syncing, _ ->
        val meta = metaList.associate { it.key to it.value }
        LumaMediaSyncOverviewState(
            connectionStatus = repo.getLumaMediaConnectionStatus(),
            isSyncing = syncing,
            lastSyncAt = meta["last_sync_at"].orEmpty(),
            lastSummary = meta["last_summary"].orEmpty(),
            lastError = meta["last_error"].orEmpty(),
            remoteAppVersion = meta["remote_app_version"].orEmpty(),
            remoteReviewCount = meta["remote_review_count"]?.toIntOrNull() ?: 0,
            remoteSeriesCount = meta["remote_series_count"]?.toIntOrNull() ?: 0,
            remoteTopListCount = meta["remote_top_list_count"]?.toIntOrNull() ?: 0
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = LumaMediaSyncOverviewState(connectionStatus = repo.getLumaMediaConnectionStatus())
    )

    fun refreshLumaMediaStatus() {
        _mediaStatusTick.value = _mediaStatusTick.value + 1
    }

    fun syncLumaMediaNow() {
        if (_mediaSyncing.value) return
        viewModelScope.launch {
            _mediaSyncing.value = true
            try {
                val res = repo.syncLumaMediaNow()
                _mediaStatusTick.value = _mediaStatusTick.value + 1
                showMessage(res.message)
            } finally {
                _mediaSyncing.value = false
            }
        }
    }

    fun openLumaMediaApp() {
        _mediaStatusTick.value = _mediaStatusTick.value + 1
        if (!repo.openLumaMediaApp()) {
            showMessage("Luma Media is not installed on this device.")
        }
    }

    suspend fun exportLumaMediaSyncJson(): String = repo.exportLumaMediaSyncJson()

    fun importLumaMediaSyncJson(rawJson: String) {
        viewModelScope.launch {
            _mediaSyncing.value = true
            try {
                repo.importLumaMediaSyncJson(rawJson)
                    .onSuccess { stats ->
                        _mediaStatusTick.value = _mediaStatusTick.value + 1
                        val msg = if (stats.totalChanged == 0) {
                            "Luma Media JSON already up to date."
                        } else {
                            "Imported Luma Media JSON (+${stats.added} added, ${stats.updated} updated, ${stats.deleted} deleted)."
                        }
                        showMessage(msg)
                    }
                    .onFailure { err ->
                        showMessage("Luma Media JSON import failed: ${err.message}")
                    }
            } finally {
                _mediaSyncing.value = false
            }
        }
    }

    // --- Exam Planner (Chapters & Practice/Revision Topics Checklist) ---
    val examPlans: StateFlow<List<ExamPlanEntity>> = repo.examPlansFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val examPlanItems: StateFlow<List<ExamPlanItemEntity>> = repo.examPlanItemsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val examPlanExtras: StateFlow<Map<String, ExamPlanExtras>>
        get() = repo.examPlanExtrasStore.extrasMap

    fun saveExamPlanExtras(planId: String, extras: ExamPlanExtras) {
        repo.examPlanExtrasStore.saveFor(planId, extras)
    }

    fun toggleExamPlanItemPinned(planId: String, itemId: String, pinned: Boolean) {
        repo.examPlanExtrasStore.setItemPinned(planId, itemId, pinned)
        showMessage(if (pinned) "Slot locked — Re-Map will keep it here." else "Slot unlocked — Re-Map can move it.")
    }

    fun saveExamPlan(
        plan: ExamPlanEntity,
        initialItems: List<ExamPlanItemEntity>? = null,
        extras: ExamPlanExtras? = null
    ) {
        viewModelScope.launch {
            if (extras != null) {
                repo.examPlanExtrasStore.saveFor(plan.id, extras)
            }
            repo.saveExamPlan(plan, initialItems)
            showMessage("Saved exam plan \"${plan.title}\".")
        }
    }

    fun syncExamPlanDate(plan: ExamPlanEntity, newExamDateIso: String) {
        viewModelScope.launch {
            repo.saveExamPlan(plan.copy(examDateIso = newExamDateIso))
            showMessage("Synced exam date to $newExamDateIso.")
        }
    }

    fun deleteExamPlan(planId: String) {
        viewModelScope.launch {
            repo.deleteExamPlan(planId)
            showMessage("Exam plan deleted.")
        }
    }

    fun saveExamPlanItem(item: ExamPlanItemEntity) {
        viewModelScope.launch {
            repo.saveExamPlanItem(item)
        }
    }

    fun saveExamPlanItems(items: List<ExamPlanItemEntity>) {
        viewModelScope.launch {
            repo.saveExamPlanItems(items)
            showMessage("Added ${items.size} item(s) to exam plan.")
        }
    }

    fun deleteExamPlanItem(itemId: String) {
        viewModelScope.launch {
            repo.deleteExamPlanItem(itemId)
        }
    }

    fun setAllExamPlanItemsChecked(planId: String, checked: Boolean) {
        viewModelScope.launch {
            repo.setAllExamPlanItemsChecked(planId, checked)
        }
    }

    fun autoScheduleExamPlan(
        plan: ExamPlanEntity,
        startDateIso: String? = null,
        dailyStudyMinutes: Int = plan.dailyStudyMinutes,
        defaultStartMinute: Int = plan.defaultStartMinute,
        syncToTasks: Boolean = plan.syncToTasks,
        extras: ExamPlanExtras? = null,
        includeRevisionBuffer: Boolean = false,
        revisionBufferDays: Int = 1,
        includeMockBuffer: Boolean = false
    ) {
        viewModelScope.launch {
            val result = repo.autoScheduleExamPlan(
                plan = plan,
                todayIso = uiState.value.todayIso,
                startDateIso = startDateIso,
                dailyStudyMinutes = dailyStudyMinutes,
                defaultStartMinute = defaultStartMinute,
                syncToTasks = syncToTasks,
                extras = extras,
                includeRevisionBuffer = includeRevisionBuffer,
                revisionBufferDays = revisionBufferDays,
                includeMockBuffer = includeMockBuffer
            )
            val mappedCount = result.items.count { !it.isChecked && !it.scheduledDateIso.isNullOrBlank() }
            val parts = buildList {
                add("Mapped $mappedCount session${if (mappedCount == 1) "" else "s"}")
                if (result.keptManualCount > 0) add("kept ${result.keptManualCount} locked")
                if (result.conflictShifts > 0) add("dodged ${result.conflictShifts} clash${if (result.conflictShifts == 1) "" else "es"}")
                if (syncToTasks) add("synced to Calendar")
            }
            val warnSuffix = result.warnings.firstOrNull()?.let { " • $it" }.orEmpty()
            showMessage(parts.joinToString(", ") + warnSuffix)
        }
    }

    // --- Paper Prediction & Real Exam Question Reviews ---
    val allSubjects: StateFlow<List<SubjectEntity>> = repo.subjectsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val predictedPapers: StateFlow<List<PredictedPaperEntity>> = repo.predictedPapersFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val examReviewQuestions: StateFlow<List<ExamReviewQuestionEntity>> = repo.examReviewQuestionsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val actualExamPapers: StateFlow<List<ActualExamPaperEntity>> = repo.actualExamPapersFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val actualExamQuestions: StateFlow<List<ActualExamQuestionEntity>> = repo.actualExamQuestionsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun savePredictedPaper(paper: PredictedPaperEntity) {
        viewModelScope.launch {
            repo.savePredictedPaper(paper)
            showMessage("Saved predicted paper \"${paper.title}\".")
        }
    }

    fun deletePredictedPaper(paperId: String) {
        viewModelScope.launch {
            repo.deletePredictedPaper(paperId)
            showMessage("Predicted paper deleted.")
        }
    }

    fun saveActualExamPaperWithQuestions(
        paper: ActualExamPaperEntity,
        questions: List<ActualExamQuestionEntity>,
        optInQuestionIdsToAddToBank: Set<String> = emptySet(),
        onResult: (Result<ActualExamPaperEntity>) -> Unit = {}
    ) {
        viewModelScope.launch {
            val res = repo.saveActualExamPaperWithQuestions(paper, questions, optInQuestionIdsToAddToBank)
            res.onSuccess { saved ->
                val qbNote = if (optInQuestionIdsToAddToBank.isNotEmpty()) " (+ added opted-in Qs to Q-Bank)" else ""
                showMessage("Saved exam paper \"${saved.title}\"$qbNote.")
            }.onFailure { err ->
                showMessage(err.message ?: "Could not save exam paper.")
            }
            onResult(res)
        }
    }

    fun saveActualExamQuestion(
        question: ActualExamQuestionEntity,
        showToast: Boolean = true
    ) {
        viewModelScope.launch {
            val res = repo.saveActualExamQuestion(question)
            res.onSuccess {
                if (showToast) showMessage("Saved review for ${ActualExamPaperAnalytics.displayNumber(it)}.")
            }.onFailure { err ->
                showMessage(err.message ?: "Could not save question review.")
            }
        }
    }

    fun saveActualExamOverallReview(paper: ActualExamPaperEntity) {
        viewModelScope.launch {
            val res = repo.saveActualExamOverallReview(paper)
            res.onSuccess {
                showMessage("Saved overall paper review.")
            }.onFailure { err ->
                showMessage(err.message ?: "Could not save overall review.")
            }
        }
    }

    fun deleteActualExamPaper(paperId: String) {
        viewModelScope.launch {
            repo.deleteActualExamPaper(paperId)
            showMessage("Actual exam paper deleted (Question Bank untouched).")
        }
    }

    // --- Private Locked Gallery ---
    val galleryCategories: StateFlow<List<GalleryCategoryEntity>> = repo.galleryCategoriesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val galleryMedia: StateFlow<List<GalleryMediaEntity>> = repo.galleryMediaFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val galleryComments: StateFlow<List<GalleryCommentEntity>> = repo.galleryCommentsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val galleryStories: StateFlow<List<GalleryStoryEntity>> = repo.galleryStoriesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val galleryHighlights: StateFlow<List<GalleryHighlightEntity>> = repo.galleryHighlightsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val galleryHighlightItems: StateFlow<List<GalleryHighlightItemEntity>> = repo.galleryHighlightItemsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _galleryBusy = MutableStateFlow(false)
    val galleryBusy: StateFlow<Boolean> = _galleryBusy

    fun importGalleryUris(
        uris: List<Uri>,
        categoryId: String? = null,
        showInDiary: Boolean = false
    ) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _galleryBusy.value = true
            val imported = repo.importGalleryUris(uris, categoryId, showInDiary)
            _galleryBusy.value = false
            showMessage(
                if (imported.isEmpty()) "Could not import selected media."
                else "Added ${imported.size} item${if (imported.size == 1) "" else "s"} to private Gallery."
            )
        }
    }

    fun importSharedMediaUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _galleryBusy.value = true
            val imported = repo.importGalleryUris(uris)
            _galleryBusy.value = false
            if (imported.isNotEmpty()) {
                showMessage("Saved ${imported.size} shared item${if (imported.size == 1) "" else "s"} to locked Gallery.")
            }
        }
    }

    suspend fun importGalleryAudioUri(uri: Uri): ImportedAudioMetadata? =
        repo.importGalleryAudioUri(uri)

    suspend fun importGalleryAudioArtUri(uri: Uri): String? =
        repo.importGalleryAudioArtUri(uri)

    fun saveGalleryMedia(media: GalleryMediaEntity, onSaved: () -> Unit = {}) {
        viewModelScope.launch {
            repo.saveGalleryMedia(media)
            showMessage("Saved memory.")
            onSaved()
        }
    }

    fun toggleGalleryFavorite(mediaId: String) {
        viewModelScope.launch {
            repo.toggleGalleryFavorite(mediaId)
        }
    }

    fun deleteGalleryMedia(ids: List<String>) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            repo.deleteGalleryMedia(ids)
            showMessage("Deleted ${ids.size} item${if (ids.size == 1) "" else "s"}.")
        }
    }

    fun assignGalleryCategoryBatch(ids: List<String>, categoryId: String?) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            repo.assignGalleryCategoryBatch(ids, categoryId)
            showMessage("Updated category for ${ids.size} item${if (ids.size == 1) "" else "s"}.")
        }
    }

    fun setGalleryFavoriteBatch(ids: List<String>, favorite: Boolean) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            repo.setGalleryFavoriteBatch(ids, favorite)
            showMessage(if (favorite) "Added to favorites." else "Removed from favorites.")
        }
    }

    fun applyPhotoEdit(
        mediaId: String,
        spec: GalleryEditSpec,
        saveAsCopy: Boolean,
        onDone: (GalleryMediaEntity?) -> Unit = {}
    ) {
        viewModelScope.launch {
            _galleryBusy.value = true
            val result = repo.applyPhotoEdit(mediaId, spec, saveAsCopy)
            _galleryBusy.value = false
            if (result != null) {
                showMessage(if (saveAsCopy) "Saved edited copy." else "Photo updated.")
            } else {
                showMessage("Could not save edited photo.")
            }
            onDone(result)
        }
    }

    fun saveGalleryCategory(category: GalleryCategoryEntity) {
        viewModelScope.launch {
            repo.saveGalleryCategory(category)
            showMessage("Saved category \"${category.name.trim()}\".")
        }
    }

    fun setGalleryCategoryCover(categoryId: String, coverMediaId: String?) {
        viewModelScope.launch {
            repo.setGalleryCategoryCover(categoryId, coverMediaId)
            showMessage("Updated category cover.")
        }
    }

    fun deleteGalleryCategory(categoryId: String) {
        viewModelScope.launch {
            repo.deleteGalleryCategory(categoryId)
            showMessage("Category deleted (media kept).")
        }
    }

    fun addGalleryComment(mediaId: String, text: String) {
        viewModelScope.launch {
            repo.addGalleryComment(mediaId, text)
        }
    }

    fun deleteGalleryComment(commentId: String) {
        viewModelScope.launch {
            repo.deleteGalleryComment(commentId)
        }
    }

    fun createGalleryStoryFromUri(
        uri: Uri,
        draft: GalleryStoryEntity
    ) {
        viewModelScope.launch {
            _galleryBusy.value = true
            val story = repo.createGalleryStoryFromUri(uri, draft)
            _galleryBusy.value = false
            showMessage(if (story != null) "Story posted for 24h." else "Could not post story.")
        }
    }

    fun createGalleryStoryFromMedia(
        media: GalleryMediaEntity,
        draft: GalleryStoryEntity
    ) {
        viewModelScope.launch {
            _galleryBusy.value = true
            val story = repo.createGalleryStoryFromMedia(media, draft)
            _galleryBusy.value = false
            showMessage(if (story != null) "Story posted for 24h." else "Could not post story.")
        }
    }

    fun updateGalleryStory(story: GalleryStoryEntity, onUpdated: (GalleryStoryEntity) -> Unit = {}) {
        viewModelScope.launch {
            val saved = repo.updateGalleryStory(story)
            showMessage("Story updated.")
            onUpdated(saved)
        }
    }

    fun saveStoryToGallery(story: GalleryStoryEntity) {
        viewModelScope.launch {
            _galleryBusy.value = true
            val saved = repo.saveStoryToGallery(story)
            _galleryBusy.value = false
            showMessage(if (saved != null) "Saved story to Gallery." else "Could not save story.")
        }
    }

    fun deleteGalleryStory(storyId: String) {
        viewModelScope.launch {
            repo.deleteGalleryStory(storyId)
            showMessage("Story deleted.")
        }
    }

    fun backfillStoryThumbnail(story: GalleryStoryEntity) {
        viewModelScope.launch {
            repo.backfillStoryThumbnail(story)
        }
    }

    fun saveGalleryHighlightWithStory(
        title: String,
        story: GalleryStoryEntity,
        existingHighlightId: String? = null
    ) {
        viewModelScope.launch {
            val h = repo.saveGalleryHighlight(title, story, existingHighlightId)
            repo.addStoryToHighlight(h.id, story)
            showMessage("Added story to highlight \"${h.title}\".")
        }
    }

    fun saveGalleryHighlight(title: String, existingHighlightId: String? = null) {
        viewModelScope.launch {
            repo.saveGalleryHighlight(title, null, existingHighlightId)
            showMessage("Highlight saved.")
        }
    }

    fun removeStoryFromHighlight(highlightId: String, storyId: String) {
        viewModelScope.launch {
            repo.removeStoryFromHighlight(highlightId, storyId)
            showMessage("Removed from highlight.")
        }
    }

    fun deleteGalleryHighlight(highlightId: String) {
        viewModelScope.launch {
            repo.deleteGalleryHighlight(highlightId)
            showMessage("Highlight deleted.")
        }
    }

    fun saveDayPlannerEvent(event: CalendarEventEntity) {
        viewModelScope.launch {
            val existingRules = repo.db.reminderRuleDao().getForEvent(event.id)
            val rules = if (existingRules.isNotEmpty()) existingRules else {
                repo.getDefaultRemindersForCategory(EventCategory.fromNameOrDefault(event.category)).map { rule ->
                    rule.copy(id = UUID.randomUUID().toString(), eventId = event.id)
                }
            }
            repo.saveEventWithReminders(event, rules)
            showMessage("Planned \"${event.title}\".")
        }
    }

    // ---- Luma College 2-Way Offline Sync ----
    private val _collegeSyncState = MutableStateFlow(
        io.github.impostor343.luma.sync.LumaCollegeSyncOverviewState()
    )
    val collegeSyncState: StateFlow<io.github.impostor343.luma.sync.LumaCollegeSyncOverviewState> =
        _collegeSyncState.asStateFlow()

    fun refreshLumaCollegeStatus() {
        val status = repo.collegeSyncClient.connectionStatus()
        val lastMs = repo.collegeSyncClient.lastSyncTimestampMs()
        val lastAt = if (lastMs > 0L) {
            java.time.Instant.ofEpochMilli(lastMs)
                .atZone(java.time.ZoneId.systemDefault())
                .format(java.time.format.DateTimeFormatter.ofPattern("dd MMM, hh:mm a"))
        } else ""
        val snap = uiState.value
        _collegeSyncState.value = _collegeSyncState.value.copy(
            connectionStatus = status,
            lastSyncAt = lastAt,
            lastSummary = repo.collegeSyncClient.lastSyncSummary(),
            semesterCount = snap.semesters.size,
            subjectCount = snap.activeSubjects.size,
            lectureCount = snap.activeLectures.size
        )
    }

    fun syncLumaCollegeNow() {
        if (_collegeSyncState.value.isSyncing) return
        viewModelScope.launch {
            _collegeSyncState.value = _collegeSyncState.value.copy(isSyncing = true, lastError = "")
            val res = repo.collegeSyncClient.syncNow()
            val lastMs = repo.collegeSyncClient.lastSyncTimestampMs()
            val lastAt = if (lastMs > 0L) {
                java.time.Instant.ofEpochMilli(lastMs)
                    .atZone(java.time.ZoneId.systemDefault())
                    .format(java.time.format.DateTimeFormatter.ofPattern("dd MMM, hh:mm a"))
            } else ""
            val snap = uiState.value
            _collegeSyncState.value = io.github.impostor343.luma.sync.LumaCollegeSyncOverviewState(
                connectionStatus = res.status,
                isSyncing = false,
                lastSyncAt = lastAt,
                lastSummary = if (res.ok) res.summary else repo.collegeSyncClient.lastSyncSummary(),
                lastError = res.error,
                semesterCount = snap.semesters.size,
                subjectCount = snap.activeSubjects.size,
                lectureCount = snap.activeLectures.size
            )
            LumaWidgetUpdater.refreshAll(getApplication())
            showMessage(if (res.ok) res.summary else (res.error.ifBlank { res.summary }))
        }
    }

    suspend fun exportLumaCollegeSyncJson(): String = repo.collegeSyncClient.exportSyncJson(pretty = true)

    fun importLumaCollegeSyncJson(rawJson: String) {
        viewModelScope.launch {
            runCatching {
                repo.collegeSyncClient.importSyncOrBackupJson(rawJson)
            }.onSuccess { stats ->
                refreshLumaCollegeStatus()
                LumaWidgetUpdater.refreshAll(getApplication())
                showMessage("Imported ${stats.added} new, ${stats.updated} updated (${stats.skipped} unchanged).")
            }.onFailure { err ->
                showMessage("Import failed: ${err.message ?: "invalid JSON"}")
            }
        }
    }
}

private data class CoreData(
    val settings: UserSettings,
    val events: List<CalendarEventEntity>,
    val reminders: List<ReminderRuleEntity>,
    val freestyle: List<FreestyleLogEntity>,
    val reviews: List<ReviewEntity>,
    val diaryEntries: List<DiaryEntryEntity>,
    val manualScreenTime: List<ManualScreenTimeEntity>
)

private data class CollegeData(
    val semesters: List<SemesterEntity>,
    val subjects: List<SubjectEntity>,
    val lectures: List<TimetableLectureEntity>,
    val attendance: List<AttendanceRecordEntity>,
    val history: List<AttendanceHistoryEntity>
)

private data class UiOverlays(
    val snackbar: String?,
    val reviewPromptEvent: CalendarEventEntity?,
    val reviewPromptFreestyle: FreestyleLogEntity?,
    val flashEvent: CalendarEventEntity?,
    val integrityReport: DataIntegrityReport?
)

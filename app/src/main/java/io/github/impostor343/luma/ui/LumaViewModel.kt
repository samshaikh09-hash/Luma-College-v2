package io.github.impostor343.luma.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.impostor343.luma.LumaApplication
import io.github.impostor343.luma.data.LumaRepository
import io.github.impostor343.luma.data.db.*
import io.github.impostor343.luma.data.model.*
import io.github.impostor343.luma.data.prefs.UserSettings
import io.github.impostor343.luma.domain.*
import io.github.impostor343.luma.sync.LumaCollegeSyncOverviewState
import io.github.impostor343.luma.widgets.LumaWidgetUpdater
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

data class LumaUiState(
    val todayIso: String = LocalDate.now(LumaTime.zone()).toString(),
    val settings: UserSettings = UserSettings(),
    val events: List<CalendarEventEntity> = emptyList(),
    val reminders: List<ReminderRuleEntity> = emptyList(),
    val semesters: List<SemesterEntity> = emptyList(),
    val activeSemester: SemesterEntity? = null,
    val activeSubjects: List<SubjectEntity> = emptyList(),
    val activeLectures: List<TimetableLectureEntity> = emptyList(),
    val activeAttendance: List<AttendanceRecordEntity> = emptyList(),
    val attendanceHistory: List<AttendanceHistoryEntity> = emptyList(),
    val overallAttendance: AttendanceSummary = AttendanceCalculator.calculate(emptyList(), 70),
    val subjectAttendances: List<SubjectAttendanceSummary> = emptyList(),
    val upcomingDeadlinesCount: Int = 0,
    val dailyProgressPercent: Int = 0,
    val snackbarMessage: String? = null,
    val integrityReport: DataIntegrityReport? = null
)

class LumaViewModel(application: Application) : AndroidViewModel(application) {
    private val repo: LumaRepository = (application as LumaApplication).repository

    private val _snackbar = MutableStateFlow<String?>(null)
    private val _integrityReport = MutableStateFlow<DataIntegrityReport?>(null)

    private val coreDataFlow = combine(
        repo.prefs.settingsFlow,
        repo.eventsFlow,
        repo.remindersFlow
    ) { settings, events, reminders ->
        CoreData(settings, events, reminders)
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

    private val uiOverlaysFlow = combine(_snackbar, _integrityReport) { snack, integrity ->
        UiOverlays(snack, integrity)
    }

    val uiState: StateFlow<LumaUiState> = combine(
        coreDataFlow,
        collegeDataFlow,
        uiOverlaysFlow
    ) { core, college, overlays ->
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

        val threshold = activeSem?.attendanceThresholdPercent ?: 75
        val overallAtt = AttendanceCalculator.calculateOverall(activeSubjects, activeAttendance, threshold, todayIso)
        val subjectAtt = AttendanceCalculator.calculateBySubject(activeSubjects, activeAttendance, threshold, todayIso)

        val todayEvents = core.events.filter { it.dateIso == todayIso && it.category != EventCategory.HOLIDAY.name }
        val completedToday = todayEvents.count { it.isCompleted }
        val dailyPct = if (todayEvents.isNotEmpty()) ((completedToday * 100) / todayEvents.size) else overallAtt.percentage.toInt()

        val overdueDeadlines = core.events.count {
            !it.isCompleted && isDeadlineEvent(it) && it.dateIso < todayIso
        }
        val upcomingDeadlines = core.events.count {
            !it.isCompleted && isDeadlineEvent(it) && it.dateIso in todayIso..deadlineHorizon
        }

        LumaUiState(
            todayIso = todayIso,
            settings = core.settings,
            events = core.events,
            reminders = core.reminders,
            semesters = college.semesters,
            activeSemester = activeSem,
            activeSubjects = activeSubjects,
            activeLectures = activeLectures,
            activeAttendance = activeAttendance,
            attendanceHistory = college.history.filter { activeSem == null || it.semesterId == activeSem.id },
            overallAttendance = overallAtt,
            subjectAttendances = subjectAtt,
            upcomingDeadlinesCount = overdueDeadlines + upcomingDeadlines,
            dailyProgressPercent = dailyPct.coerceIn(0, 100),
            snackbarMessage = overlays.snackbar,
            integrityReport = overlays.integrityReport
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

    fun clearSnackbar() {
        _snackbar.value = null
    }

    fun showMessage(msg: String) {
        _snackbar.value = msg
    }

    // --- College Events & Reminders ---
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
            val eventId = UUID.randomUUID().toString()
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
                rule.copy(id = UUID.randomUUID().toString(), eventId = eventId)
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

    fun toggleEventComplete(event: CalendarEventEntity) {
        viewModelScope.launch {
            repo.toggleEventCompleted(event, !event.isCompleted)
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
            val durLabel = actualDurationMinutes?.let { " (${it}m)" }.orEmpty()
            showMessage("Completed: \"${event.title}\"$durLabel")
        }
    }

    fun deleteEvent(eventId: String) {
        viewModelScope.launch {
            repo.deleteEvent(eventId)
            showMessage("Event deleted.")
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

    fun moveOverdueEventsToToday() {
        viewModelScope.launch {
            val todayIso = LocalDate.now(LumaTime.zone()).toString()
            val overdue = repo.db.calendarEventDao().getAllSnapshot().filter {
                !it.isCompleted &&
                    it.dateIso < todayIso &&
                    EventCategory.fromNameOrDefault(it.category).main != MainCategory.EVENT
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

    // --- AI Import ---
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

    // --- Settings & Backup ---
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

    fun updateWidgetSettings(
        agendaShowAttendanceBanner: Boolean? = null,
        agendaShowLectures: Boolean? = null,
        agendaShowCollegeEvents: Boolean? = null,
        agendaShowCompleted: Boolean? = null,
        agendaHorizonDays: Int? = null,
        agendaMaxItems: Int? = null
    ) = viewModelScope.launch {
        repo.prefs.updateWidgetSettings(
            agendaShowAttendanceBanner = agendaShowAttendanceBanner,
            agendaShowLectures = agendaShowLectures,
            agendaShowCollegeEvents = agendaShowCollegeEvents,
            agendaShowCompleted = agendaShowCompleted,
            agendaHorizonDays = agendaHorizonDays,
            agendaMaxItems = agendaMaxItems
        )
        LumaWidgetUpdater.refreshAll(getApplication())
    }

    fun refreshAllWidgets() {
        LumaWidgetUpdater.refreshAll(getApplication())
        showMessage("All College widgets refreshed.")
    }

    fun updateNotificationSettings(
        soundEnabled: Boolean? = null,
        vibrateEnabled: Boolean? = null,
        quietEnabled: Boolean? = null,
        quietStartHour: Int? = null,
        quietEndHour: Int? = null
    ) = viewModelScope.launch {
        repo.prefs.updateNotificationSettings(
            flashEnabled = false,
            respectScreenOff = true,
            soundEnabled = soundEnabled,
            vibrateEnabled = vibrateEnabled,
            quietEnabled = quietEnabled,
            quietStartHour = quietStartHour,
            quietEndHour = quietEndHour
        )
    }

    suspend fun exportBackupJson(): String = repo.exportBackupJson()

    fun restoreBackupJson(rawJson: String) {
        viewModelScope.launch {
            repo.restoreBackupJson(rawJson)
                .onSuccess { count -> showMessage("Restored $count College records safely.") }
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

    // --- Study Vault ---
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
        @Suppress("UNUSED_PARAMETER") sessionTitle: String = "Revision"
    ) {
        viewModelScope.launch {
            val todayIso = LocalDate.now(LumaTime.zone()).toString()
            repo.logRevisionSession(
                subjectId = subjectId,
                examEventId = examEventId,
                chapterId = chapterId,
                durationMinutes = durationMinutes,
                dateIso = todayIso
            )
            showMessage("Logged ${durationMinutes}m revision session!")
        }
    }

    // --- Exam Planner ---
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

    // --- Paper Prediction & Actual Exam Reviews ---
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

    fun saveActualExamQuestion(question: ActualExamQuestionEntity, showToast: Boolean = true) {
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
            res.onSuccess { showMessage("Saved overall paper review.") }
                .onFailure { err -> showMessage(err.message ?: "Could not save overall review.") }
        }
    }

    fun deleteActualExamPaper(paperId: String) {
        viewModelScope.launch {
            repo.deleteActualExamPaper(paperId)
            showMessage("Actual exam paper deleted (Question Bank untouched).")
        }
    }

    // ---- Luma College 2-Way Offline Sync ----
    private val _collegeSyncState = MutableStateFlow(LumaCollegeSyncOverviewState())
    val collegeSyncState: StateFlow<LumaCollegeSyncOverviewState> = _collegeSyncState.asStateFlow()

    fun refreshLumaCollegeStatus() {
        val status = repo.collegeSyncClient.connectionStatus()
        val lastMs = repo.collegeSyncClient.lastSyncTimestampMs()
        val lastAt = if (lastMs > 0L) {
            Instant.ofEpochMilli(lastMs)
                .atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("dd MMM, hh:mm a"))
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

    fun triggerSilentLumaCollegeSync(debounceMs: Long = 1_500L) {
        repo.collegeSyncClient.scheduleSilentAutoSync(
            scope = viewModelScope,
            debounceMs = debounceMs,
            onFinished = { res ->
                refreshLumaCollegeStatus()
                if (res.ok && (res.stats.added > 0 || res.stats.updated > 0)) {
                    LumaWidgetUpdater.refreshAll(getApplication())
                }
            }
        )
    }

    fun syncLumaCollegeNow() {
        if (_collegeSyncState.value.isSyncing) return
        viewModelScope.launch {
            _collegeSyncState.value = _collegeSyncState.value.copy(isSyncing = true, lastError = "")
            val res = repo.collegeSyncClient.syncNow(silent = false)
            val lastMs = repo.collegeSyncClient.lastSyncTimestampMs()
            val lastAt = if (lastMs > 0L) {
                Instant.ofEpochMilli(lastMs)
                    .atZone(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("dd MMM, hh:mm a"))
            } else ""
            val snap = uiState.value
            _collegeSyncState.value = LumaCollegeSyncOverviewState(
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
    val reminders: List<ReminderRuleEntity>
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
    val integrityReport: DataIntegrityReport?
)

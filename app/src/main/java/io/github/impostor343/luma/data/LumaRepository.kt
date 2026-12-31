package io.github.impostor343.luma.data

import android.content.Context
import androidx.room.withTransaction
import io.github.impostor343.luma.data.db.*
import io.github.impostor343.luma.data.model.AttendanceStatus
import io.github.impostor343.luma.data.model.EventCategory
import io.github.impostor343.luma.data.model.MainCategory
import io.github.impostor343.luma.data.model.ReminderCategoryGroup
import io.github.impostor343.luma.data.model.ReminderUnit
import io.github.impostor343.luma.data.prefs.LumaPreferences
import io.github.impostor343.luma.domain.ActualExamPaperSnapshotFactory
import io.github.impostor343.luma.domain.AiImportBatchRecord
import io.github.impostor343.luma.domain.AiImportHistoryStore
import io.github.impostor343.luma.domain.AiImportSectionKey
import io.github.impostor343.luma.domain.AutoScheduleResult
import io.github.impostor343.luma.domain.BackupManager
import io.github.impostor343.luma.domain.CollegeImportParser
import io.github.impostor343.luma.domain.DataIntegrityReport
import io.github.impostor343.luma.domain.ExamPlanExtras
import io.github.impostor343.luma.domain.ExamPlanExtrasStore
import io.github.impostor343.luma.domain.ExamPrepScheduleConfig
import io.github.impostor343.luma.domain.ExamPrepScheduleEngine
import io.github.impostor343.luma.domain.ExamReviewScoring
import io.github.impostor343.luma.domain.ImportedSemesterPayload
import io.github.impostor343.luma.domain.SemesterIsolationEngine
import io.github.impostor343.luma.domain.TimeInterval
import io.github.impostor343.luma.reminders.PostLectureAttendanceManager
import io.github.impostor343.luma.reminders.ReminderScheduler
import io.github.impostor343.luma.sync.LumaCollegeSyncClient
import io.github.impostor343.luma.widgets.LumaWidgetUpdater
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import java.util.UUID

class LumaRepository(private val context: Context) {
    private val appContext = context.applicationContext
    val db: LumaDatabase = LumaDatabase.getInstance(appContext)
    val prefs: LumaPreferences = LumaPreferences(appContext)
    val aiImportHistoryStore: AiImportHistoryStore = AiImportHistoryStore.getInstance(appContext)
    val examPlanExtrasStore: ExamPlanExtrasStore = ExamPlanExtrasStore.getInstance(appContext)
    val collegeSyncClient: LumaCollegeSyncClient = LumaCollegeSyncClient(appContext, db)
    val backupManager: BackupManager = BackupManager(db, java.io.File(appContext.filesDir, "covers"))

    val eventsFlow: Flow<List<CalendarEventEntity>> = db.calendarEventDao().observeAll()
    val remindersFlow: Flow<List<ReminderRuleEntity>> = db.reminderRuleDao().observeAll()
    val semestersFlow: Flow<List<SemesterEntity>> = db.collegeDao().observeSemesters()
    val subjectsFlow: Flow<List<SubjectEntity>> = db.collegeDao().observeAllSubjects()
    val lecturesFlow: Flow<List<TimetableLectureEntity>> = db.collegeDao().observeAllLectures()
    val attendanceFlow: Flow<List<AttendanceRecordEntity>> = db.collegeDao().observeAllAttendance()
    val attendanceHistoryFlow: Flow<List<AttendanceHistoryEntity>> = db.collegeDao().observeAttendanceHistory()
    val subjectChaptersFlow: Flow<List<SubjectChapterEntity>> = db.studyVaultDao().observeAllChapters()
    val chapterMaterialsFlow: Flow<List<ChapterMaterialEntity>> = db.studyVaultDao().observeAllMaterials()
    val subjectQuestionsFlow: Flow<List<SubjectQuestionEntity>> = db.studyVaultDao().observeAllQuestions()
    val revisionSessionsFlow: Flow<List<RevisionSessionEntity>> = db.studyVaultDao().observeAllRevisionSessions()
    val examPlansFlow: Flow<List<ExamPlanEntity>> = db.examPlanDao().observeAllPlans()
    val examPlanItemsFlow: Flow<List<ExamPlanItemEntity>> = db.examPlanDao().observeAllItems()
    val predictedPapersFlow: Flow<List<PredictedPaperEntity>> = db.examPaperDao().observeAllPredictedPapers()
    val examReviewQuestionsFlow: Flow<List<ExamReviewQuestionEntity>> = db.examPaperDao().observeAllExamReviewQuestions()
    val actualExamPapersFlow: Flow<List<ActualExamPaperEntity>> = db.actualExamPaperDao().observeAllPapers()
    val actualExamQuestionsFlow: Flow<List<ActualExamQuestionEntity>> = db.actualExamPaperDao().observeAllQuestions()

    suspend fun ensureDefaultCategoryReminders() {
        val existing = db.reminderRuleDao().getAllSnapshot().filter { it.eventId == null }
        if (existing.isNotEmpty()) return
        val defaults = ReminderCategoryGroup.entries.map { group ->
            val (value, unit) = when {
                group.defaultOffsetMinutes >= 1440 && group.defaultOffsetMinutes % 1440 == 0 ->
                    (group.defaultOffsetMinutes / 1440) to ReminderUnit.DAYS
                group.defaultOffsetMinutes >= 60 && group.defaultOffsetMinutes % 60 == 0 ->
                    (group.defaultOffsetMinutes / 60) to ReminderUnit.HOURS
                else -> group.defaultOffsetMinutes to ReminderUnit.MINUTES
            }
            ReminderRuleEntity(
                id = "def_${group.name.lowercase()}",
                eventId = null,
                categoryGroup = group.name,
                offsetValue = value,
                offsetUnit = unit.name,
                offsetMinutes = group.defaultOffsetMinutes,
                useNotification = true,
                useFlashInterruption = false,
                alarmMode = null
            )
        }
        db.reminderRuleDao().upsertAll(defaults)
    }

    suspend fun saveEventWithReminders(
        event: CalendarEventEntity,
        reminders: List<ReminderRuleEntity>
    ) {
        val normalizedEvent = if (EventCategory.fromNameOrDefault(event.category).main == MainCategory.EVENT) {
            event.copy(startTimeMinutes = null, endTimeMinutes = null)
        } else event
        val oldRules = db.reminderRuleDao().getForEvent(normalizedEvent.id)
        ReminderScheduler.cancelForEvent(appContext, normalizedEvent.id, oldRules)

        val now = System.currentTimeMillis()
        db.calendarEventDao().upsert(normalizedEvent.copy(updatedAt = now))
        db.reminderRuleDao().deleteForEvent(normalizedEvent.id)
        val linkedRules = reminders.map { it.copy(eventId = normalizedEvent.id) }
        if (linkedRules.isNotEmpty()) {
            db.reminderRuleDao().upsertAll(linkedRules)
        }
        if (ExamPrepScheduleEngine.isExamPrepEventId(normalizedEvent.id)) {
            syncCalendarEventBackToExamPlanItem(normalizedEvent)
        }
        ReminderScheduler.scheduleForEvent(
            context = appContext,
            event = normalizedEvent,
            rules = linkedRules,
            snoozeMinutes = ReminderScheduler.DEFAULT_SNOOZE_MINUTES
        )
        LumaWidgetUpdater.refreshAll(appContext)
    }

    suspend fun rescheduleEventTime(eventId: String, newStartMinutes: Int, newEndMinutes: Int) {
        val evt = db.calendarEventDao().getById(eventId) ?: return
        if (EventCategory.fromNameOrDefault(evt.category).main == MainCategory.EVENT) return
        val safeStart = newStartMinutes.coerceIn(0, 23 * 60 + 45)
        val safeEnd = newEndMinutes.coerceIn(safeStart + 15, 24 * 60 - 1)
        val updated = evt.copy(
            startTimeMinutes = safeStart,
            endTimeMinutes = safeEnd,
            updatedAt = System.currentTimeMillis()
        )
        val rules = db.reminderRuleDao().getForEvent(eventId)
        ReminderScheduler.cancelForEvent(appContext, eventId, rules)
        db.calendarEventDao().upsert(updated)
        if (ExamPrepScheduleEngine.isExamPrepEventId(updated.id)) {
            syncCalendarEventBackToExamPlanItem(updated)
        }
        if (!updated.isCompleted) {
            ReminderScheduler.scheduleForEvent(appContext, updated, rules)
        }
        LumaWidgetUpdater.refreshAll(appContext)
    }

    suspend fun toggleEventCompleted(event: CalendarEventEntity, completed: Boolean) {
        val now = System.currentTimeMillis()
        db.calendarEventDao().setCompleted(event.id, completed, if (completed) now else null, now)
        if (ExamPrepScheduleEngine.isExamPrepEventId(event.id)) {
            syncCalendarEventBackToExamPlanItem(event.copy(isCompleted = completed, updatedAt = now))
        }
        val rules = db.reminderRuleDao().getForEvent(event.id)
        if (completed) {
            ReminderScheduler.cancelForEvent(appContext, event.id, rules)
        } else {
            ReminderScheduler.scheduleForEvent(appContext, event.copy(isCompleted = false), rules)
        }
        LumaWidgetUpdater.refreshAll(appContext)
    }

    suspend fun completeEventWithOptions(
        event: CalendarEventEntity,
        actualStartMinutes: Int?,
        actualEndMinutes: Int?,
        actualDurationMinutes: Int?,
        completionMode: String
    ) {
        val now = System.currentTimeMillis()
        val safeMode = if (completionMode.equals("PARTIAL", ignoreCase = true)) "PARTIAL" else "FULL"
        val safeStart = actualStartMinutes?.coerceIn(0, 23 * 60 + 59)
        val safeEnd = actualEndMinutes?.coerceIn(0, 23 * 60 + 59)?.takeIf {
            safeStart == null || it > safeStart
        }
        val safeDuration = actualDurationMinutes?.coerceIn(1, 24 * 60)
            ?: if (safeStart != null && safeEnd != null) (safeEnd - safeStart).coerceAtLeast(1) else null
        val updated = event.copy(
            actualStartTimeMinutes = safeStart ?: event.actualStartTimeMinutes,
            actualEndTimeMinutes = safeEnd ?: event.actualEndTimeMinutes,
            actualDurationMinutes = safeDuration,
            completionMode = safeMode,
            isCompleted = true,
            completedAt = now,
            updatedAt = now
        )
        db.calendarEventDao().upsert(updated)
        if (ExamPrepScheduleEngine.isExamPrepEventId(event.id)) {
            syncCalendarEventBackToExamPlanItem(updated)
        }
        val rules = db.reminderRuleDao().getForEvent(event.id)
        ReminderScheduler.cancelForEvent(appContext, event.id, rules)
        LumaWidgetUpdater.refreshAll(appContext)
    }

    suspend fun recordEventActualTiming(
        eventId: String,
        actualStartMinutes: Int?,
        actualEndMinutes: Int?,
        markCompleted: Boolean? = null
    ) {
        val existing = db.calendarEventDao().getById(eventId) ?: return
        val now = System.currentTimeMillis()
        val safeStart = actualStartMinutes?.coerceIn(0, 23 * 60 + 59)
        val safeEnd = actualEndMinutes?.coerceIn(0, 23 * 60 + 59)?.takeIf {
            safeStart == null || it > safeStart
        }
        val derivedDuration = if (safeStart != null && safeEnd != null) (safeEnd - safeStart).coerceAtLeast(1) else existing.actualDurationMinutes
        val completed = markCompleted ?: existing.isCompleted
        val updated = existing.copy(
            actualStartTimeMinutes = safeStart,
            actualEndTimeMinutes = safeEnd,
            actualDurationMinutes = derivedDuration,
            isCompleted = completed,
            completedAt = if (completed) (existing.completedAt ?: now) else null,
            updatedAt = now
        )
        db.calendarEventDao().upsert(updated)
        if (markCompleted == true && !existing.isCompleted) {
            val rules = db.reminderRuleDao().getForEvent(eventId)
            ReminderScheduler.cancelForEvent(appContext, eventId, rules)
        }
        LumaWidgetUpdater.refreshAll(appContext)
    }

    suspend fun deleteEvent(eventId: String) {
        val rules = db.reminderRuleDao().getForEvent(eventId)
        ReminderScheduler.cancelForEvent(appContext, eventId, rules)
        db.reminderRuleDao().deleteForEvent(eventId)
        db.calendarEventDao().deleteById(eventId)
        if (ExamPrepScheduleEngine.isExamPrepEventId(eventId)) {
            val linkedItem = db.examPlanDao().getItemByLinkedEventId(eventId)
                ?: ExamPrepScheduleEngine.extractItemIdFromEventId(eventId)?.let { db.examPlanDao().getItemById(it) }
            if (linkedItem != null) {
                db.examPlanDao().upsertItem(
                    linkedItem.copy(
                        scheduledDateIso = null,
                        startTimeMinutes = null,
                        endTimeMinutes = null,
                        linkedCalendarEventId = null,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
        }
        LumaWidgetUpdater.refreshAll(appContext)
    }

    suspend fun upsertDefaultReminderRule(rule: ReminderRuleEntity) {
        db.reminderRuleDao().upsert(rule.copy(eventId = null))
    }

    suspend fun deleteReminderRule(ruleId: String) {
        db.reminderRuleDao().deleteById(ruleId)
    }

    // ---- College Semesters, Subjects, Timetable, Attendance ----

    suspend fun upsertSemester(semester: SemesterEntity, makeActive: Boolean = false) {
        val existing = db.collegeDao().getSemestersSnapshot()
        val shouldActivate = makeActive || existing.isEmpty() || semester.isActive
        db.collegeDao().upsertSemester(semester.copy(isActive = shouldActivate))
        if (shouldActivate) {
            db.collegeDao().setActiveSemester(semester.id)
        }
        PostLectureAttendanceManager.rescheduleAll(appContext)
        LumaWidgetUpdater.refreshAll(appContext)
    }

    suspend fun switchActiveSemester(semesterId: String) {
        db.collegeDao().setActiveSemester(semesterId)
        PostLectureAttendanceManager.rescheduleAll(appContext)
        LumaWidgetUpdater.refreshAll(appContext)
    }

    suspend fun archiveSemester(semester: SemesterEntity, archived: Boolean) {
        db.collegeDao().upsertSemester(semester.copy(isArchived = archived, isActive = if (archived) false else semester.isActive))
        if (archived && semester.isActive) {
            val next = db.collegeDao().getSemestersSnapshot().firstOrNull { !it.isArchived && it.id != semester.id }
            if (next != null) db.collegeDao().setActiveSemester(next.id)
        }
        PostLectureAttendanceManager.rescheduleAll(appContext)
        LumaWidgetUpdater.refreshAll(appContext)
    }

    suspend fun upsertSubject(subject: SubjectEntity) {
        db.collegeDao().upsertSubject(subject)
        LumaWidgetUpdater.refreshAll(appContext)
    }

    suspend fun deleteSubject(subjectId: String) {
        db.collegeDao().deleteAttendanceForSubject(subjectId)
        db.collegeDao().deleteLecturesForSubject(subjectId)
        db.resultsDao().deleteInternalForSubject(subjectId)
        db.studyVaultDao().deleteChaptersForSubject(subjectId)
        db.studyVaultDao().deleteMaterialsForSubject(subjectId)
        db.studyVaultDao().deleteQuestionsForSubject(subjectId)
        db.examPaperDao().deletePredictedPapersForSubject(subjectId)
        db.collegeDao().deleteSubject(subjectId)
        PostLectureAttendanceManager.rescheduleAll(appContext)
        LumaWidgetUpdater.refreshAll(appContext)
    }

    suspend fun upsertLecture(lecture: TimetableLectureEntity) {
        db.collegeDao().upsertLecture(lecture)
        PostLectureAttendanceManager.rescheduleAll(appContext)
        LumaWidgetUpdater.refreshAll(appContext)
    }

    suspend fun deleteLecture(lectureId: String) {
        db.collegeDao().deleteLecture(lectureId)
        PostLectureAttendanceManager.cancelLectureAlarm(appContext, lectureId)
        PostLectureAttendanceManager.rescheduleAll(appContext)
        LumaWidgetUpdater.refreshAll(appContext)
    }

    suspend fun markAttendance(
        semesterId: String,
        subjectId: String,
        lectureId: String,
        dateIso: String,
        status: AttendanceStatus,
        reason: String = ""
    ) {
        val now = System.currentTimeMillis()
        val existing = db.collegeDao().findAttendanceRecord(semesterId, lectureId, dateIso)
        val previousStatus = existing?.status

        if (previousStatus == status.name) {
            PostLectureAttendanceManager.dismissNotification(appContext, lectureId, dateIso)
            LumaWidgetUpdater.refreshAll(appContext)
            return
        }

        val recordId = existing?.id ?: "att_${UUID.randomUUID().toString().take(10)}"

        val updated = AttendanceRecordEntity(
            id = recordId,
            semesterId = semesterId,
            subjectId = subjectId,
            lectureId = lectureId,
            dateIso = dateIso,
            status = status.name,
            markedAt = existing?.markedAt ?: now,
            updatedAt = now,
            notes = reason
        )
        db.collegeDao().upsertAttendance(updated)
        val prevLabel = previousStatus?.let { raw ->
            AttendanceStatus.entries.firstOrNull { it.name == raw }?.label ?: raw
        }
        db.collegeDao().insertHistory(
            AttendanceHistoryEntity(
                id = "hist_${UUID.randomUUID().toString().take(10)}",
                attendanceRecordId = recordId,
                semesterId = semesterId,
                subjectId = subjectId,
                dateIso = dateIso,
                previousStatus = previousStatus,
                newStatus = status.name,
                changedAt = now,
                reason = reason.ifBlank {
                    if (prevLabel == null) "Marked ${status.label}"
                    else "Corrected from $prevLabel to ${status.label}"
                }
            )
        )
        PostLectureAttendanceManager.dismissNotification(appContext, lectureId, dateIso)
        LumaWidgetUpdater.refreshAll(appContext)
    }

    suspend fun applyCollegeImport(
        payload: ImportedSemesterPayload,
        targetSemester: SemesterEntity?
    ): Triple<Int, Int, Int> {
        val existingSubjects = if (targetSemester != null) {
            db.collegeDao().getSubjectsForSemester(targetSemester.id)
        } else emptyList()
        val existingLectures = if (targetSemester != null) {
            db.collegeDao().getLecturesForSemester(targetSemester.id)
        } else emptyList()
        val existingEvents = db.calendarEventDao().getAllSnapshot()

        val mat = CollegeImportParser.materialize(
            payload = payload,
            targetSemester = targetSemester,
            existingSubjects = existingSubjects,
            existingLectures = existingLectures,
            existingEvents = existingEvents
        )

        mat.semesterToUpsert?.let { upsertSemester(it, makeActive = true) }
        if (mat.subjectsToUpsert.isNotEmpty()) db.collegeDao().upsertSubjects(mat.subjectsToUpsert)
        if (mat.lecturesToInsert.isNotEmpty()) db.collegeDao().upsertLectures(mat.lecturesToInsert)
        if (mat.eventsToInsert.isNotEmpty()) db.calendarEventDao().upsertAll(mat.eventsToInsert)
        for (evt in mat.eventsToInsert) {
            val rules = defaultRulesCopyFor(evt)
            if (rules.isNotEmpty()) db.reminderRuleDao().upsertAll(rules)
            ReminderScheduler.scheduleForEvent(appContext, evt, rules)
        }

        aiImportHistoryStore.recordBatch(
            AiImportBatchRecord(
                targetSemesterId = mat.targetSemesterId,
                targetSemesterName = mat.targetSemesterName,
                createdSemesterId = mat.semesterToUpsert?.id,
                subjectIds = mat.subjectsToUpsert.map { it.id },
                lectureIds = mat.lecturesToInsert.map { it.id },
                holidayEventIds = mat.holidayEvents.map { it.id },
                examEventIds = mat.examEvents.map { it.id },
                assignmentEventIds = mat.assignmentEvents.map { it.id },
                academicEventIds = mat.academicEvents.map { it.id },
                teachingDayEventIds = mat.teachingDayEvents.map { it.id },
                itemEventIds = mat.itemEvents.map { it.id }
            )
        )

        PostLectureAttendanceManager.rescheduleAll(appContext)
        LumaWidgetUpdater.refreshAll(appContext)
        return Triple(mat.subjectsToUpsert.size, mat.lecturesToInsert.size, mat.eventsToInsert.size)
    }

    suspend fun deleteAiImportSection(batchId: String, sectionKey: String): Int {
        val batch = aiImportHistoryStore.current.firstOrNull { it.id == batchId } ?: return 0
        val ids = batch.idsForSection(sectionKey)
        if (ids.isEmpty()) return 0
        when (sectionKey) {
            AiImportSectionKey.SUBJECTS -> ids.forEach { deleteSubject(it) }
            AiImportSectionKey.LECTURES -> ids.forEach { deleteLecture(it) }
            else -> ids.forEach { deleteEvent(it) }
        }
        aiImportHistoryStore.removeSection(batchId, sectionKey)
        PostLectureAttendanceManager.rescheduleAll(appContext)
        LumaWidgetUpdater.refreshAll(appContext)
        return ids.size
    }

    suspend fun deleteAiImportBatch(batchId: String): Int {
        val batch = aiImportHistoryStore.current.firstOrNull { it.id == batchId } ?: return 0
        val count = deleteBatchRecords(batch)
        aiImportHistoryStore.removeBatch(batchId)
        PostLectureAttendanceManager.rescheduleAll(appContext)
        LumaWidgetUpdater.refreshAll(appContext)
        return count
    }

    suspend fun deleteAllAiImports(): Int {
        val all = aiImportHistoryStore.current.toList()
        var total = 0
        for (batch in all) {
            total += deleteBatchRecords(batch)
        }
        aiImportHistoryStore.clearAll()
        PostLectureAttendanceManager.rescheduleAll(appContext)
        LumaWidgetUpdater.refreshAll(appContext)
        return total
    }

    suspend fun batchUpdateSavedEvents(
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
    ): Int {
        if (eventIds.isEmpty()) return 0
        val now = System.currentTimeMillis()
        val cleanDate = newDateIso?.trim()?.takeIf { runCatching { LocalDate.parse(it) }.isSuccess }
        val cleanLocation = newLocation?.trim()?.takeIf { it.isNotBlank() }
        val cleanNotes = newDescription?.trim()?.takeIf { it.isNotBlank() }
        val cleanSubject = newSubjectId?.trim()?.takeIf { it.isNotBlank() }
        val updatedEvents = mutableListOf<CalendarEventEntity>()

        for (id in eventIds.distinct()) {
            val existing = db.calendarEventDao().getById(id) ?: continue
            val oldCategory = EventCategory.fromNameOrDefault(existing.category)
            val resolvedCategory = newCategory ?: oldCategory
            val resolvedDate = cleanDate ?: if (shiftDays != 0) {
                runCatching { LocalDate.parse(existing.dateIso).plusDays(shiftDays.toLong()).toString() }
                    .getOrDefault(existing.dateIso)
            } else existing.dateIso
            val resolvedStart = if (updateTimes && newStartTimeMinutes != null) {
                newStartTimeMinutes.coerceIn(0, 1439)
            } else existing.startTimeMinutes
            val resolvedEnd = if (updateTimes && newEndTimeMinutes != null) {
                newEndTimeMinutes.coerceIn(0, 1439).takeIf { resolvedStart == null || it > resolvedStart }
            } else existing.endTimeMinutes?.takeIf { resolvedStart == null || it > resolvedStart }
            val resolvedIsDeadline = if (newCategory != null) {
                newCategory == EventCategory.ASSIGNMENT ||
                    newCategory == EventCategory.COLLEGE_EXAM ||
                    newCategory == EventCategory.DEADLINE
            } else existing.isDeadline
            val resolvedIsRoutine = if (newCategory != null) {
                newCategory.main == MainCategory.SCHEDULE && existing.isRoutine
            } else existing.isRoutine

            updatedEvents += existing.copy(
                category = resolvedCategory.name,
                dateIso = resolvedDate,
                startTimeMinutes = resolvedStart,
                endTimeMinutes = resolvedEnd,
                location = cleanLocation ?: existing.location,
                description = cleanNotes ?: existing.description,
                subjectId = cleanSubject ?: existing.subjectId,
                isDeadline = resolvedIsDeadline,
                isRoutine = resolvedIsRoutine,
                updatedAt = now
            )
        }

        if (updatedEvents.isEmpty()) return 0
        db.calendarEventDao().upsertAll(updatedEvents)
        for (evt in updatedEvents) {
            val oldRules = db.reminderRuleDao().getForEvent(evt.id)
            ReminderScheduler.cancelForEvent(appContext, evt.id, oldRules)
            val rulesToSchedule = if (newCategory != null) {
                db.reminderRuleDao().deleteForEvent(evt.id)
                val fresh = defaultRulesCopyFor(evt)
                if (fresh.isNotEmpty()) db.reminderRuleDao().upsertAll(fresh)
                fresh
            } else oldRules
            ReminderScheduler.scheduleForEvent(appContext, evt, rulesToSchedule)
        }
        LumaWidgetUpdater.refreshAll(appContext)
        return updatedEvents.size
    }

    suspend fun batchDeleteAiImportedItems(
        subjectIds: Collection<String>,
        lectureIds: Collection<String>,
        eventIds: Collection<String>
    ): Int {
        val uniqEvents = eventIds.distinct()
        val uniqLectures = lectureIds.distinct()
        val uniqSubjects = subjectIds.distinct()
        uniqEvents.forEach { deleteEvent(it) }
        uniqLectures.forEach { deleteLecture(it) }
        uniqSubjects.forEach { deleteSubject(it) }
        aiImportHistoryStore.removeItemIds(
            subjectIds = uniqSubjects,
            lectureIds = uniqLectures,
            eventIds = uniqEvents
        )
        PostLectureAttendanceManager.rescheduleAll(appContext)
        LumaWidgetUpdater.refreshAll(appContext)
        return uniqEvents.size + uniqLectures.size + uniqSubjects.size
    }

    private suspend fun deleteBatchRecords(batch: AiImportBatchRecord): Int {
        var count = 0
        batch.allEventIds().forEach { id ->
            deleteEvent(id)
            count++
        }
        batch.lectureIds.forEach { id ->
            deleteLecture(id)
            count++
        }
        batch.subjectIds.forEach { id ->
            deleteSubject(id)
            count++
        }
        batch.createdSemesterId?.let { semId ->
            db.collegeDao().deleteSemester(semId)
            val remaining = db.collegeDao().getSemestersSnapshot().filter { !it.isArchived }
            if (remaining.isNotEmpty() && remaining.none { it.isActive }) {
                db.collegeDao().setActiveSemester(remaining.first().id)
            }
            count++
        }
        return count
    }

    suspend fun removeDuplicateCollegeRecords(semesterId: String): Pair<Int, Int> {
        var removedLectures = 0
        var removedEvents = 0

        val lectures = db.collegeDao().getLecturesForSemester(semesterId).sortedBy { it.id }
        val seenLectureSlots = mutableSetOf<String>()
        val seenLectureSubjects = mutableSetOf<String>()
        for (lec in lectures) {
            val slotKey = "${lec.dayOfWeek}|${lec.lectureNumber}|${lec.startTimeMinutes}"
            val subjKey = "${lec.dayOfWeek}|${lec.subjectId}|${lec.startTimeMinutes}"
            if (!seenLectureSlots.add(slotKey) || !seenLectureSubjects.add(subjKey)) {
                deleteLecture(lec.id)
                removedLectures++
            }
        }

        val events = db.calendarEventDao().getAllSnapshot()
            .filter { it.semesterId == semesterId }
            .sortedBy { it.createdAt }
        val seenEvents = mutableSetOf<String>()
        for (evt in events) {
            val key = "${evt.dateIso}|${evt.title.trim().replace(Regex("\\s+"), " ").lowercase()}"
            if (!seenEvents.add(key)) {
                deleteEvent(evt.id)
                removedEvents++
            }
        }

        if (removedLectures > 0 || removedEvents > 0) {
            PostLectureAttendanceManager.rescheduleAll(appContext)
            LumaWidgetUpdater.refreshAll(appContext)
        }
        return removedLectures to removedEvents
    }

    suspend fun exportBackupJson(): String = backupManager.exportJson()

    suspend fun restoreBackupJson(rawJson: String): Result<Int> = runCatching {
        val bundle = backupManager.restoreJson(rawJson)
        val remindersByEvent = bundle.reminders.filter { it.eventId != null }.groupBy { it.eventId!! }
        bundle.events.filter { !it.isCompleted }.forEach { evt ->
            ReminderScheduler.scheduleForEvent(
                context = appContext,
                event = evt,
                rules = remindersByEvent[evt.id].orEmpty()
            )
        }
        PostLectureAttendanceManager.rescheduleAll(appContext)
        LumaWidgetUpdater.refreshAll(appContext)
        bundle.events.size + bundle.semesters.size + bundle.subjects.size + bundle.lectures.size +
            bundle.examPlans.size + bundle.actualExamPapers.size + bundle.resultSemesters.size
    }

    suspend fun runDataIntegrityCheck(): DataIntegrityReport = backupManager.runIntegrityCheck()

    private suspend fun defaultRulesCopyFor(event: CalendarEventEntity): List<ReminderRuleEntity> {
        val cat = EventCategory.fromNameOrDefault(event.category)
        val own = db.reminderRuleDao().getDefaultsForGroup("CAT_${cat.name}")
        val rules = own.ifEmpty { db.reminderRuleDao().getDefaultsForGroup(cat.reminderGroup.name) }
        return rules.map {
            it.copy(id = "rem_${UUID.randomUUID().toString().take(8)}", eventId = event.id)
        }
    }

    suspend fun getDefaultRemindersForCategory(category: EventCategory): List<ReminderRuleEntity> {
        val own = db.reminderRuleDao().getDefaultsForGroup("CAT_${category.name}")
        val rules = own.ifEmpty { db.reminderRuleDao().getDefaultsForGroup(category.reminderGroup.name) }
        return rules.map {
            it.copy(id = "rem_${UUID.randomUUID().toString().take(8)}")
        }
    }

    // ---- Manual Subject-Wise Attendance ----

    suspend fun updateSubjectManualAttendance(
        subject: SubjectEntity,
        manualAttended: Int,
        manualAbsent: Int,
        manualOverride: Boolean
    ) {
        val updated = subject.copy(
            manualAttended = manualAttended.coerceAtLeast(0),
            manualAbsent = manualAbsent.coerceAtLeast(0),
            manualOverride = manualOverride
        )
        db.collegeDao().upsertSubject(updated)
        LumaWidgetUpdater.refreshAll(appContext)
    }

    // ---- Subject Study Vault ----

    suspend fun saveSubjectChapter(chapter: SubjectChapterEntity) {
        db.studyVaultDao().upsertChapter(chapter.copy(updatedAt = System.currentTimeMillis()))
        LumaWidgetUpdater.refreshAll(appContext)
    }

    suspend fun deleteSubjectChapter(chapterId: String) {
        db.studyVaultDao().deleteMaterialsForChapter(chapterId)
        db.studyVaultDao().clearChapterFromQuestions(chapterId)
        db.studyVaultDao().deleteChapter(chapterId)
        LumaWidgetUpdater.refreshAll(appContext)
    }

    suspend fun saveChapterMaterial(material: ChapterMaterialEntity) {
        db.studyVaultDao().upsertMaterial(material)
        LumaWidgetUpdater.refreshAll(appContext)
    }

    suspend fun saveChapterMaterials(materials: List<ChapterMaterialEntity>) {
        if (materials.isEmpty()) return
        db.studyVaultDao().upsertMaterials(materials)
        LumaWidgetUpdater.refreshAll(appContext)
    }

    suspend fun deleteChapterMaterial(materialId: String) {
        db.studyVaultDao().deleteMaterial(materialId)
        LumaWidgetUpdater.refreshAll(appContext)
    }

    suspend fun saveSubjectQuestion(question: SubjectQuestionEntity) {
        db.studyVaultDao().upsertQuestion(question.copy(updatedAt = System.currentTimeMillis()))
        LumaWidgetUpdater.refreshAll(appContext)
    }

    suspend fun importQuestionBank(
        newChapters: List<SubjectChapterEntity>,
        questions: List<SubjectQuestionEntity>
    ) {
        val now = System.currentTimeMillis()
        if (newChapters.isNotEmpty()) {
            db.studyVaultDao().upsertChapters(newChapters.map { it.copy(updatedAt = now) })
        }
        if (questions.isNotEmpty()) {
            db.studyVaultDao().upsertQuestions(questions.map { it.copy(updatedAt = now) })
        }
        LumaWidgetUpdater.refreshAll(appContext)
    }

    suspend fun deleteSubjectQuestion(questionId: String) {
        db.studyVaultDao().deleteQuestion(questionId)
        LumaWidgetUpdater.refreshAll(appContext)
    }

    suspend fun logRevisionSession(
        subjectId: String?,
        examEventId: String?,
        chapterId: String?,
        durationMinutes: Int,
        dateIso: String
    ) {
        val mins = durationMinutes.coerceAtLeast(1)
        val now = System.currentTimeMillis()
        db.studyVaultDao().upsertRevisionSession(
            RevisionSessionEntity(
                id = "rev_sess_${UUID.randomUUID().toString().take(10)}",
                subjectId = subjectId,
                examEventId = examEventId,
                chapterId = chapterId,
                durationMinutes = mins,
                dateIso = dateIso,
                completedAt = now
            )
        )
        LumaWidgetUpdater.refreshAll(appContext)
    }

    // ---- Exam Planner ----

    private suspend fun syncCalendarEventBackToExamPlanItem(event: CalendarEventEntity) {
        val item = db.examPlanDao().getItemByLinkedEventId(event.id)
            ?: ExamPrepScheduleEngine.extractItemIdFromEventId(event.id)?.let { db.examPlanDao().getItemById(it) }
            ?: return
        val newDuration = if (event.startTimeMinutes != null && event.endTimeMinutes != null && event.endTimeMinutes > event.startTimeMinutes) {
            (event.endTimeMinutes - event.startTimeMinutes).coerceIn(15, 240)
        } else item.estimatedMinutes
        db.examPlanDao().upsertItem(
            item.copy(
                isChecked = event.isCompleted,
                scheduledDateIso = event.dateIso,
                startTimeMinutes = event.startTimeMinutes,
                endTimeMinutes = event.endTimeMinutes,
                estimatedMinutes = newDuration,
                linkedCalendarEventId = event.id,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    private suspend fun removeLinkedCalendarEvent(eventId: String?) {
        val cleanId = eventId?.takeIf { it.isNotBlank() } ?: return
        val rules = db.reminderRuleDao().getForEvent(cleanId)
        ReminderScheduler.cancelForEvent(appContext, cleanId, rules)
        db.reminderRuleDao().deleteForEvent(cleanId)
        db.calendarEventDao().deleteById(cleanId)
    }

    private suspend fun syncExamPlanItemToCalendar(
        plan: ExamPlanEntity,
        item: ExamPlanItemEntity,
        subjectsById: Map<String, SubjectEntity>
    ): ExamPlanItemEntity {
        val eventId = item.linkedCalendarEventId?.takeIf { it.isNotBlank() } ?: ExamPrepScheduleEngine.linkedEventIdFor(item.id)
        val subject = subjectsById[item.subjectId ?: plan.subjectId]
        val built = ExamPrepScheduleEngine.buildCalendarEventForItem(plan, item.copy(linkedCalendarEventId = eventId), subject)
        if (built == null) {
            val existingRules = db.reminderRuleDao().getForEvent(eventId)
            if (existingRules.isNotEmpty()) {
                examPlanExtrasStore.cacheReminderOffsets(
                    plan.id,
                    mapOf(item.id to existingRules.map { it.offsetMinutes }.distinct())
                )
            }
            removeLinkedCalendarEvent(eventId)
            return if (item.linkedCalendarEventId != null && !plan.syncToTasks) {
                item.copy(linkedCalendarEventId = null)
            } else item
        }
        val existing = db.calendarEventDao().getById(built.id)
        val merged = if (existing != null) {
            built.copy(
                createdAt = existing.createdAt,
                completedAt = if (built.isCompleted) (existing.completedAt ?: System.currentTimeMillis()) else null
            )
        } else built
        val existingRules = db.reminderRuleDao().getForEvent(merged.id)
        val rules = if (existingRules.isNotEmpty()) {
            existingRules
        } else {
            val cachedOffsets = examPlanExtrasStore.getFor(plan.id).cachedRemindersByItemId[item.id].orEmpty()
            if (cachedOffsets.isNotEmpty()) {
                cachedOffsets.map { offset ->
                    ReminderRuleEntity(
                        id = UUID.randomUUID().toString(),
                        eventId = merged.id,
                        categoryGroup = ReminderCategoryGroup.EXAMINATIONS.name,
                        offsetValue = offset,
                        offsetUnit = ReminderUnit.MINUTES.name,
                        offsetMinutes = offset,
                        useNotification = true,
                        useFlashInterruption = false,
                        soundEnabled = true,
                        vibrateEnabled = true,
                        enabled = true
                    )
                }
            } else {
                getDefaultRemindersForCategory(EventCategory.COLLEGE_EXAM).map { rule ->
                    rule.copy(id = UUID.randomUUID().toString(), eventId = merged.id)
                }
            }
        }
        ReminderScheduler.cancelForEvent(appContext, merged.id, existingRules)
        db.calendarEventDao().upsert(merged)
        if (existingRules.isEmpty() && rules.isNotEmpty()) {
            db.reminderRuleDao().upsertAll(rules)
        }
        if (!merged.isCompleted) {
            ReminderScheduler.scheduleForEvent(appContext, merged, rules)
        }
        return item.copy(linkedCalendarEventId = merged.id)
    }

    suspend fun saveExamPlan(plan: ExamPlanEntity, initialItems: List<ExamPlanItemEntity>? = null) {
        val now = System.currentTimeMillis()
        val updatedPlan = plan.copy(updatedAt = now)
        db.examPlanDao().upsertPlan(updatedPlan)
        val subjectsById = db.collegeDao().getAllSubjectsSnapshot().associateBy { it.id }
        val targetItems = if (!initialItems.isNullOrEmpty()) {
            initialItems.map { it.copy(planId = updatedPlan.id, updatedAt = now) }
        } else {
            db.examPlanDao().getItemsForPlanSnapshot(updatedPlan.id)
        }
        if (targetItems.isNotEmpty()) {
            val synced = targetItems.map { syncExamPlanItemToCalendar(updatedPlan, it, subjectsById) }
            db.examPlanDao().upsertItems(synced)
        }
        LumaWidgetUpdater.refreshAll(appContext)
    }

    suspend fun deleteExamPlan(planId: String) {
        val items = db.examPlanDao().getItemsForPlanSnapshot(planId)
        for (item in items) {
            removeLinkedCalendarEvent(item.linkedCalendarEventId ?: ExamPrepScheduleEngine.linkedEventIdFor(item.id))
        }
        db.examPlanDao().deleteItemsForPlan(planId)
        db.examPlanDao().deletePlan(planId)
        examPlanExtrasStore.deleteFor(planId)
        LumaWidgetUpdater.refreshAll(appContext)
    }

    suspend fun saveExamPlanItem(item: ExamPlanItemEntity) {
        val now = System.currentTimeMillis()
        val plan = db.examPlanDao().getPlanById(item.planId)
        val subjectsById = db.collegeDao().getAllSubjectsSnapshot().associateBy { it.id }
        val prepared = item.copy(updatedAt = now)
        val synced = if (plan != null) syncExamPlanItemToCalendar(plan, prepared, subjectsById) else prepared
        db.examPlanDao().upsertItem(synced)
        LumaWidgetUpdater.refreshAll(appContext)
    }

    suspend fun saveExamPlanItems(items: List<ExamPlanItemEntity>) {
        if (items.isEmpty()) return
        val now = System.currentTimeMillis()
        val plansById = db.examPlanDao().getAllPlansSnapshot().associateBy { it.id }
        val subjectsById = db.collegeDao().getAllSubjectsSnapshot().associateBy { it.id }
        val synced = items.map { item ->
            val prepared = item.copy(updatedAt = now)
            val plan = plansById[item.planId]
            if (plan != null) syncExamPlanItemToCalendar(plan, prepared, subjectsById) else prepared
        }
        db.examPlanDao().upsertItems(synced)
        LumaWidgetUpdater.refreshAll(appContext)
    }

    suspend fun buildExamPlanBusyIntervals(
        excludePlanId: String,
        todayIso: String,
        startDateIso: String?,
        examDateIso: String?
    ): Map<String, List<TimeInterval>> {
        val result = mutableMapOf<String, MutableList<TimeInterval>>()
        val ownItemIds = db.examPlanDao().getItemsForPlanSnapshot(excludePlanId).map { it.id }.toSet()
        val ownEventIds = ownItemIds.map { ExamPrepScheduleEngine.linkedEventIdFor(it) }.toSet()

        val events = db.calendarEventDao().getAllSnapshot()
        events.forEach { ev ->
            if (ev.isCompleted || ev.id in ownEventIds) return@forEach
            val s = ev.startTimeMinutes ?: return@forEach
            val e = ev.endTimeMinutes ?: (s + 45)
            if (e > s && ev.dateIso >= todayIso) {
                result.getOrPut(ev.dateIso) { mutableListOf() }.add(TimeInterval(s, e))
            }
        }

        val allPlanItems = db.examPlanDao().getAllItemsSnapshot()
        allPlanItems.forEach { item ->
            if (item.planId == excludePlanId || item.isChecked) return@forEach
            val d = item.scheduledDateIso?.takeIf { it.isNotBlank() && it >= todayIso } ?: return@forEach
            val s = item.startTimeMinutes ?: return@forEach
            val e = item.endTimeMinutes ?: (s + item.estimatedMinutes.coerceIn(15, 240))
            if (e > s) {
                result.getOrPut(d) { mutableListOf() }.add(TimeInterval(s, e))
            }
        }

        val activeSem = db.collegeDao().getActiveSemester()
        val allLectures = db.collegeDao().getAllLecturesSnapshot()
        val activeLectures = if (activeSem != null) allLectures.filter { it.semesterId == activeSem.id } else allLectures
        if (activeLectures.isNotEmpty()) {
            val today = runCatching { LocalDate.parse(todayIso) }.getOrElse { LocalDate.now() }
            val start = startDateIso?.takeIf { it.isNotBlank() }
                ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                ?.let { if (it.isBefore(today)) today else it } ?: today
            val end = examDateIso?.takeIf { it.isNotBlank() }
                ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                ?.let { if (it.isBefore(start)) start.plusDays(30) else it }
                ?: start.plusDays(60)
            val cappedEnd = if (end.isAfter(start.plusDays(120))) start.plusDays(120) else end
            var cursor = start
            while (!cursor.isAfter(cappedEnd)) {
                val dow = cursor.dayOfWeek.value
                val iso = cursor.toString()
                activeLectures.filter { it.dayOfWeek == dow }.forEach { lec ->
                    if (lec.endTimeMinutes > lec.startTimeMinutes) {
                        result.getOrPut(iso) { mutableListOf() }.add(
                            TimeInterval(lec.startTimeMinutes, lec.endTimeMinutes)
                        )
                    }
                }
                cursor = cursor.plusDays(1)
            }
        }
        return result
    }

    suspend fun autoScheduleExamPlan(
        plan: ExamPlanEntity,
        todayIso: String,
        startDateIso: String? = null,
        dailyStudyMinutes: Int = plan.dailyStudyMinutes,
        defaultStartMinute: Int = plan.defaultStartMinute,
        syncToTasks: Boolean = plan.syncToTasks,
        extras: ExamPlanExtras? = null,
        includeRevisionBuffer: Boolean = false,
        revisionBufferDays: Int = 1,
        includeMockBuffer: Boolean = false
    ): AutoScheduleResult {
        val now = System.currentTimeMillis()
        val effectiveExtras = (extras ?: examPlanExtrasStore.getFor(plan.id)).copy(
            autoRevisionBuffer = includeRevisionBuffer || (extras?.autoRevisionBuffer ?: false),
            revisionBufferDays = revisionBufferDays.coerceIn(1, 7),
            mockBufferEnabled = includeMockBuffer || (extras?.mockBufferEnabled ?: false)
        )
        examPlanExtrasStore.saveFor(plan.id, effectiveExtras)

        val updatedPlan = plan.copy(
            startDateIso = startDateIso?.takeIf { it.isNotBlank() } ?: plan.startDateIso,
            dailyStudyMinutes = dailyStudyMinutes.coerceIn(30, 720),
            defaultStartMinute = defaultStartMinute.coerceIn(4 * 60, 22 * 60 + 30),
            syncToTasks = syncToTasks,
            updatedAt = now
        )
        db.examPlanDao().upsertPlan(updatedPlan)

        var items = db.examPlanDao().getItemsForPlanSnapshot(updatedPlan.id)
        if (includeRevisionBuffer || includeMockBuffer) {
            val extrasToAdd = ExamPrepScheduleEngine.buildRevisionAndMockBufferItems(
                plan = updatedPlan,
                existingItems = items,
                includeRevision = includeRevisionBuffer,
                revisionDays = revisionBufferDays,
                includeMock = includeMockBuffer
            )
            if (extrasToAdd.isNotEmpty()) {
                db.examPlanDao().upsertItems(extrasToAdd)
                items = items + extrasToAdd
            }
        }
        if (items.isEmpty()) return AutoScheduleResult(items = emptyList())

        val busyIntervals = buildExamPlanBusyIntervals(
            excludePlanId = updatedPlan.id,
            todayIso = todayIso,
            startDateIso = updatedPlan.startDateIso,
            examDateIso = updatedPlan.examDateIso
        )

        val result = ExamPrepScheduleEngine.autoSchedulePlanDetailed(
            plan = updatedPlan,
            items = items,
            todayIso = todayIso,
            config = ExamPrepScheduleConfig(
                startDateIso = updatedPlan.startDateIso,
                examDateIso = updatedPlan.examDateIso,
                timeLimitLabel = updatedPlan.timeLimitLabel,
                dailyStudyMinutes = updatedPlan.dailyStudyMinutes,
                dayStartMinute = updatedPlan.defaultStartMinute,
                dayEndMinute = effectiveExtras.dayEndMinute,
                breakMinutes = effectiveExtras.breakMinutes,
                allowedWeekdays = effectiveExtras.normalizedWeekdays(),
                spreadMode = effectiveExtras.spreadMode,
                includeExamDay = effectiveExtras.includeExamDay,
                respectManualSlots = effectiveExtras.respectManualSlots,
                pinnedItemIds = effectiveExtras.pinnedItemIds.toSet(),
                busyIntervalsByDate = busyIntervals
            )
        )
        val subjectsById = db.collegeDao().getAllSubjectsSnapshot().associateBy { it.id }
        val synced = result.items.map { syncExamPlanItemToCalendar(updatedPlan, it, subjectsById) }
        db.examPlanDao().upsertItems(synced)
        LumaWidgetUpdater.refreshAll(appContext)
        return result.copy(items = synced)
    }

    suspend fun deleteExamPlanItem(itemId: String) {
        val existing = db.examPlanDao().getItemById(itemId)
        removeLinkedCalendarEvent(existing?.linkedCalendarEventId ?: ExamPrepScheduleEngine.linkedEventIdFor(itemId))
        db.examPlanDao().deleteItem(itemId)
        LumaWidgetUpdater.refreshAll(appContext)
    }

    suspend fun setAllExamPlanItemsChecked(planId: String, checked: Boolean) {
        val now = System.currentTimeMillis()
        db.examPlanDao().setAllCheckedForPlan(planId, checked, now)
        val plan = db.examPlanDao().getPlanById(planId)
        if (plan != null) {
            val items = db.examPlanDao().getItemsForPlanSnapshot(planId)
            val subjectsById = db.collegeDao().getAllSubjectsSnapshot().associateBy { it.id }
            val synced = items.map { syncExamPlanItemToCalendar(plan, it, subjectsById) }
            db.examPlanDao().upsertItems(synced)
        }
        LumaWidgetUpdater.refreshAll(appContext)
    }

    // ---- Paper Prediction ----

    suspend fun savePredictedPaper(paper: PredictedPaperEntity) {
        val subject = db.collegeDao().getAllSubjectsSnapshot().firstOrNull { it.id == paper.subjectId }
        val resolvedSemesterId = subject?.semesterId?.takeIf { it.isNotBlank() } ?: paper.semesterId
        db.examPaperDao().upsertPredictedPaper(
            paper.copy(
                semesterId = resolvedSemesterId,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun deletePredictedPaper(id: String) {
        db.examPaperDao().deletePredictedPaper(id)
    }

    // ---- Actual Exam Paper Review ----

    suspend fun saveActualExamPaperWithQuestions(
        paper: ActualExamPaperEntity,
        questions: List<ActualExamQuestionEntity>,
        optInQuestionIdsToAddToBank: Set<String> = emptySet()
    ): Result<ActualExamPaperEntity> {
        val semesters = db.collegeDao().getSemestersSnapshot()
        val allSubjects = db.collegeDao().getAllSubjectsSnapshot()
        val allBankQuestions = db.studyVaultDao().getAllQuestionsSnapshot()
        val existingPaper = db.actualExamPaperDao().getPaperById(paper.id)

        val validation = SemesterIsolationEngine.validateActualExamPaper(
            paper = paper,
            questions = questions,
            existingPaper = existingPaper,
            semesters = semesters,
            allSubjects = allSubjects,
            allBankQuestions = allBankQuestions
        )
        if (validation.isFailure) {
            return Result.failure(validation.exceptionOrNull() ?: IllegalArgumentException("Invalid exam paper."))
        }

        val now = System.currentTimeMillis()
        val semesterName = semesters.firstOrNull { it.id == paper.semesterId }?.name
            ?: paper.semesterNameSnapshot
        val subjectName = allSubjects.firstOrNull { it.id == paper.subjectId }?.name
            ?: paper.subjectNameSnapshot

        val normalizedPaper = paper.copy(
            semesterNameSnapshot = semesterName,
            subjectNameSnapshot = subjectName,
            title = paper.title.trim(),
            totalMarks = paper.totalMarks.coerceAtLeast(0.0),
            durationMinutes = paper.durationMinutes.coerceAtLeast(0),
            createdAt = existingPaper?.createdAt ?: paper.createdAt.takeIf { it > 0L } ?: now,
            updatedAt = now
        )

        val normalizedQuestions = questions.mapIndexed { idx, q ->
            val safeMax = q.maxMarks.coerceAtLeast(0.0)
            val safeObtained = q.marksObtained?.coerceIn(0.0, safeMax)
            q.copy(
                paperId = normalizedPaper.id,
                sortOrder = idx,
                maxMarks = safeMax,
                marksObtained = if (q.attempted) safeObtained else if (q.isReviewed) 0.0 else null,
                updatedAt = now
            )
        }

        val existingSubjectQKeys = allBankQuestions
            .filter { it.subjectId == normalizedPaper.subjectId }
            .map { it.question.trim().lowercase() }
            .toMutableSet()
        val optInBankEntities = if (optInQuestionIdsToAddToBank.isNotEmpty()) {
            normalizedQuestions
                .filter { it.id in optInQuestionIdsToAddToBank && it.sourceQuestionBankId.isNullOrBlank() && it.questionText.isNotBlank() }
                .filter { existingSubjectQKeys.add(it.questionText.trim().lowercase()) }
                .map { ActualExamPaperSnapshotFactory.toQuestionBankEntity(normalizedPaper.subjectId, it) }
        } else emptyList()

        db.withTransaction {
            db.actualExamPaperDao().upsertPaper(normalizedPaper)
            db.actualExamPaperDao().deleteQuestionsForPaper(normalizedPaper.id)
            if (normalizedQuestions.isNotEmpty()) {
                db.actualExamPaperDao().upsertQuestions(normalizedQuestions)
            }
            if (optInBankEntities.isNotEmpty()) {
                db.studyVaultDao().upsertQuestions(optInBankEntities)
            }
        }
        return Result.success(normalizedPaper)
    }

    suspend fun saveActualExamQuestion(question: ActualExamQuestionEntity): Result<ActualExamQuestionEntity> {
        val safeMax = question.maxMarks.coerceAtLeast(0.0)
        val rawObtained = question.marksObtained
        if (rawObtained != null && (rawObtained < 0.0 || rawObtained > safeMax + 0.0001)) {
            return Result.failure(
                IllegalArgumentException(
                    "Marks obtained cannot exceed maximum marks (${ExamReviewScoring.formatScoreNum(safeMax)})."
                )
            )
        }
        val now = System.currentTimeMillis()
        val normalized = question.copy(
            maxMarks = safeMax,
            marksObtained = if (!question.attempted && question.isReviewed) 0.0 else rawObtained?.coerceIn(0.0, safeMax),
            updatedAt = now
        )
        db.withTransaction {
            db.actualExamPaperDao().upsertQuestion(normalized)
            val parent = db.actualExamPaperDao().getPaperById(normalized.paperId)
            if (parent != null) {
                db.actualExamPaperDao().upsertPaper(parent.copy(updatedAt = now))
            }
        }
        return Result.success(normalized)
    }

    suspend fun saveActualExamOverallReview(paper: ActualExamPaperEntity): Result<ActualExamPaperEntity> {
        val existing = db.actualExamPaperDao().getPaperById(paper.id)
            ?: return Result.failure(IllegalArgumentException("Exam paper no longer exists."))
        val now = System.currentTimeMillis()
        val updated = existing.copy(
            overallReviewed = paper.overallReviewed,
            overallExperience = paper.overallExperience.trim(),
            overallWhatWentWell = paper.overallWhatWentWell.trim(),
            overallWhatWentWrong = paper.overallWhatWentWrong.trim(),
            confidentTopics = paper.confidentTopics.trim(),
            struggledTopics = paper.struggledTopics.trim(),
            timeManagementNote = paper.timeManagementNote.trim(),
            paperDifficulty = paper.paperDifficulty.trim(),
            mistakesMade = paper.mistakesMade.trim(),
            improvementPlan = paper.improvementPlan.trim(),
            overallPersonalNotes = paper.overallPersonalNotes.trim(),
            updatedAt = now
        )
        db.actualExamPaperDao().upsertPaper(updated)
        return Result.success(updated)
    }

    suspend fun deleteActualExamPaper(paperId: String) {
        db.withTransaction {
            db.actualExamPaperDao().deleteQuestionsForPaper(paperId)
            db.actualExamPaperDao().deletePaper(paperId)
        }
    }
}

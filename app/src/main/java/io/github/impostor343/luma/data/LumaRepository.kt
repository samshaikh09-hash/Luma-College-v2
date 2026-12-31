package io.github.impostor343.luma.data

import kotlinx.coroutines.flow.combine
import android.content.Context
import androidx.room.withTransaction
import io.github.impostor343.luma.data.db.*
import io.github.impostor343.luma.data.model.AttendanceStatus
import io.github.impostor343.luma.data.model.EventCategory
import io.github.impostor343.luma.data.model.ReminderCategoryGroup
import io.github.impostor343.luma.data.model.ReminderUnit
import io.github.impostor343.luma.data.model.ReviewCategory
import io.github.impostor343.luma.data.prefs.LumaPreferences
import android.net.Uri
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
import io.github.impostor343.luma.domain.TimeInterval
import io.github.impostor343.luma.domain.FlashInterruptionEngine
import io.github.impostor343.luma.domain.FreestyleAppCodec
import io.github.impostor343.luma.domain.FreestyleAppTrackingPolicy
import io.github.impostor343.luma.domain.GalleryBitmapEditor
import io.github.impostor343.luma.domain.GalleryDomain
import io.github.impostor343.luma.domain.GalleryEditSpec
import io.github.impostor343.luma.domain.GalleryMediaType
import io.github.impostor343.luma.domain.GalleryStorage
import io.github.impostor343.luma.domain.ImportedAudioMetadata
import io.github.impostor343.luma.domain.ImportedSemesterPayload
import io.github.impostor343.luma.domain.PaperFormatType
import io.github.impostor343.luma.domain.SemesterIsolationEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import io.github.impostor343.luma.reminders.PostLectureAttendanceManager
import io.github.impostor343.luma.reminders.ReminderScheduler
import io.github.impostor343.luma.sync.BytewiseCurriculumCatalog
import io.github.impostor343.luma.sync.BytewiseCurriculumIndex
import io.github.impostor343.luma.sync.BytewiseSyncManager
import io.github.impostor343.luma.sync.BytewiseSyncResult
import io.github.impostor343.luma.sync.LumaMediaConnectionStatus
import io.github.impostor343.luma.sync.LumaMediaSyncClient
import io.github.impostor343.luma.sync.LumaMediaSyncContract
import io.github.impostor343.luma.sync.LumaMediaSyncEngine
import io.github.impostor343.luma.sync.LumaMediaSyncResult
import io.github.impostor343.luma.sync.MediaSyncMergeStats
import io.github.impostor343.luma.widgets.LumaWidgetUpdater
import io.github.impostor343.luma.scoring.SleepRecord
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import java.util.UUID

class LumaRepository(private val context: Context) {
    private val appContext = context.applicationContext
    val db: LumaDatabase = LumaDatabase.getInstance(appContext)
    val prefs: LumaPreferences = LumaPreferences(appContext)
    val syncManager: BytewiseSyncManager = BytewiseSyncManager(appContext)
    val aiImportHistoryStore: AiImportHistoryStore = AiImportHistoryStore.getInstance(appContext)
    val examPlanExtrasStore: ExamPlanExtrasStore = ExamPlanExtrasStore.getInstance(appContext)
    val mediaSyncClient: LumaMediaSyncClient = LumaMediaSyncClient(appContext)
    val collegeSyncClient: io.github.impostor343.luma.sync.LumaCollegeSyncClient =
        io.github.impostor343.luma.sync.LumaCollegeSyncClient(appContext, db)
    val backupManager: BackupManager = BackupManager(db, java.io.File(appContext.filesDir, "covers"))
    val bytewiseCatalog: BytewiseCurriculumCatalog by lazy { BytewiseCurriculumIndex.load(appContext) }

    val eventsFlow: Flow<List<CalendarEventEntity>> = db.calendarEventDao().observeAll()
    val remindersFlow: Flow<List<ReminderRuleEntity>> = db.reminderRuleDao().observeAll()
    val freestyleLogsFlow: Flow<List<FreestyleLogEntity>> = db.freestyleLogDao().observeAll()
    val manualScreenTimeFlow: Flow<List<ManualScreenTimeEntity>> = db.manualScreenTimeDao().observeAll()
    val semestersFlow: Flow<List<SemesterEntity>> = db.collegeDao().observeSemesters()
    val subjectsFlow: Flow<List<SubjectEntity>> = db.collegeDao().observeAllSubjects()
    val lecturesFlow: Flow<List<TimetableLectureEntity>> = db.collegeDao().observeAllLectures()
    val attendanceFlow: Flow<List<AttendanceRecordEntity>> = db.collegeDao().observeAllAttendance()
    val attendanceHistoryFlow: Flow<List<AttendanceHistoryEntity>> = db.collegeDao().observeAttendanceHistory()
    val reviewsFlow: Flow<List<ReviewEntity>> = db.reviewDao().observeAll()
    val seriesFlow: Flow<List<SeriesEntity>> = db.seriesDao().observeAll()
    val mediaSyncMetaFlow: Flow<List<MediaSyncMetaEntity>> = db.mediaSyncDao().observeMeta()

    val galleryCategoriesFlow: Flow<List<GalleryCategoryEntity>> = db.galleryDao().observeCategories()
    val galleryMediaFlow: Flow<List<GalleryMediaEntity>> = db.galleryDao().observeAllMedia()
    val galleryCommentsFlow: Flow<List<GalleryCommentEntity>> = db.galleryDao().observeAllComments()
    val galleryStoriesFlow: Flow<List<GalleryStoryEntity>> = db.galleryDao().observeAllStories()
    val galleryHighlightsFlow: Flow<List<GalleryHighlightEntity>> = db.galleryDao().observeHighlights()
    val galleryHighlightItemsFlow: Flow<List<GalleryHighlightItemEntity>> = db.galleryDao().observeHighlightItems()

    // College-focused repository (Living Yearbook removed)

    suspend fun upsertSeries(series: SeriesEntity) {
        val now = System.currentTimeMillis()
        val existing = db.seriesDao().getById(series.id)
        db.seriesDao().upsert(
            series.copy(
                createdAt = existing?.createdAt?.takeIf { it > 0L } ?: series.createdAt.takeIf { it > 0L } ?: now,
                updatedAt = now
            )
        )
        mediaSyncClient.clearTombstone(LumaMediaSyncContract.TOMBSTONE_SERIES, series.id)
        mediaSyncClient.scheduleSilentAutoSync()
    }

    /** Updates ONLY the series poster image and custom initials; never affects scores, completion, or timestamps. */
    suspend fun updateSeriesPoster(seriesId: String, coverUri: String?, coverText: String) {
        val cleanInitials = coverText.trim().take(4).uppercase()
        db.seriesDao().updatePosterAndInitials(seriesId, coverUri, cleanInitials)
    }

    suspend fun importMedia(series: List<SeriesEntity>, reviews: List<ReviewEntity>) {
        // Upsert series first so every imported episode is attached to a known permanent ID.
        val now = System.currentTimeMillis()
        series.forEach { s ->
            val existing = db.seriesDao().getById(s.id)
            db.seriesDao().upsert(
                s.copy(
                    createdAt = existing?.createdAt?.takeIf { it > 0L } ?: now,
                    updatedAt = now
                )
            )
        }
        // Re-importing the same file (even on a later day) must not duplicate existing movies or episodes.
        val existingKeys = db.reviewDao().getAllSnapshot().mapNotNull { review ->
            when {
                review.category == "SERIES" && review.episodeRef.isNotBlank() ->
                    "SERIES|${review.episodeRef.trim().uppercase()}"
                review.category == "MOVIES" ->
                    "MOVIES|${review.title.trim().lowercase()}"
                else -> null
            }
        }.toMutableSet()
        val unique = reviews.filter { review ->
            val key = when {
                review.category == "SERIES" && review.episodeRef.isNotBlank() ->
                    "SERIES|${review.episodeRef.trim().uppercase()}"
                review.category == "MOVIES" ->
                    "MOVIES|${review.title.trim().lowercase()}"
                else -> review.id
            }
            existingKeys.add(key)
        }
        saveReviews(unique)
        mediaSyncClient.scheduleSilentAutoSync()
    }
    suspend fun deleteSeries(id: String) {
        // Episode reviews are keyed by the permanent series ID, so remove only this series' history.
        val series = db.seriesDao().getById(id)
        val now = System.currentTimeMillis()
        val allReviews = db.reviewDao().getAllSnapshot()
        val affectedEpisodes = allReviews.filter { rev ->
            rev.category == "SERIES" && (
                rev.episodeRef.startsWith(id) ||
                    rev.seriesId == id ||
                    (rev.episodeRef.isBlank() && !series?.title.isNullOrBlank() && rev.title == series?.title)
                )
        }
        affectedEpisodes.forEach { ep ->
            db.reviewDao().deleteById(ep.id)
            mediaSyncClient.recordTombstone(LumaMediaSyncContract.TOMBSTONE_REVIEW, ep.id, now)
        }
        db.reviewDao().deleteEpisodesForSeries("$id%", series?.title.orEmpty())
        db.seriesDao().deleteById(id)
        mediaSyncClient.recordTombstone(LumaMediaSyncContract.TOMBSTONE_SERIES, id, now)
        mediaSyncClient.scheduleSilentAutoSync()
    }
    val diaryEntriesFlow: Flow<List<DiaryEntryEntity>> = db.diaryDao().observeAll()
    val bytewiseCompletionsFlow: Flow<List<BytewiseCompletionEntity>> = db.bytewiseSyncDao().observeCompletions()
    val bytewisePlannedLecturesFlow: Flow<List<BytewisePlannedLectureEntity>> = db.bytewiseSyncDao().observePlannedLectures()
    val bytewiseSyncMetaFlow: Flow<List<BytewiseSyncMetaEntity>> = db.bytewiseSyncDao().observeMeta()
    val bytewiseSessionLinksFlow: Flow<List<BytewiseSessionLinkEntity>> = db.bytewiseSyncDao().observeSessionLinks()
    val bytewiseOutboundEventsFlow: Flow<List<BytewiseOutboundEventEntity>> = db.bytewiseSyncDao().observeOutboundEvents()
    val mascotStatesFlow: Flow<List<MascotDailyStateEntity>> = db.mascotStateDao().observeRecent()
    val mascotAlarmFlow = combine(db.mascotStateDao().observeRecent(), db.alarmDao().observeOutcomes()) { m, o -> m to o }
    val bytewiseSyncEventsFlow: Flow<List<BytewiseSyncEventLogEntity>> = db.bytewiseSyncDao().observeRecentEvents()
    val subjectChaptersFlow: Flow<List<SubjectChapterEntity>> = db.studyVaultDao().observeAllChapters()
    val chapterMaterialsFlow: Flow<List<ChapterMaterialEntity>> = db.studyVaultDao().observeAllMaterials()
    val subjectQuestionsFlow: Flow<List<SubjectQuestionEntity>> = db.studyVaultDao().observeAllQuestions()
    val revisionSessionsFlow: Flow<List<RevisionSessionEntity>> = db.studyVaultDao().observeAllRevisionSessions()
    val personalTopListsFlow: Flow<List<PersonalTopListEntity>> = db.personalTopListDao().observeAllLists()
    val personalTopListItemsFlow: Flow<List<PersonalTopListItemEntity>> = db.personalTopListDao().observeAllItems()
    val examPlansFlow: Flow<List<ExamPlanEntity>> = db.examPlanDao().observeAllPlans()
    val examPlanItemsFlow: Flow<List<ExamPlanItemEntity>> = db.examPlanDao().observeAllItems()
    val predictedPapersFlow: Flow<List<PredictedPaperEntity>> = db.examPaperDao().observeAllPredictedPapers()
    val examReviewQuestionsFlow: Flow<List<ExamReviewQuestionEntity>> = db.examPaperDao().observeAllExamReviewQuestions()
    val actualExamPapersFlow: Flow<List<ActualExamPaperEntity>> = db.actualExamPaperDao().observeAllPapers()
    val actualExamQuestionsFlow: Flow<List<ActualExamQuestionEntity>> = db.actualExamPaperDao().observeAllQuestions()
    val flashConfigsFlow: Flow<List<FlashInterruptionConfigEntity>> = db.flashInterruptionDao().observeConfigs()
    val flashLogsFlow: Flow<List<FlashInterruptionLogEntity>> = db.flashInterruptionDao().observeRecentLogs()

    suspend fun ensureDefaultCategoryReminders() {
        val existing = db.reminderRuleDao().getAllSnapshot().filter { it.eventId == null }
        if (existing.isNotEmpty()) {
            // Personal Tasks moved from a 30-minute default to "remind at start time".
            val personal = existing.firstOrNull { it.id == "def_personal_tasks" }
            if (personal != null && personal.offsetMinutes == 30) {
                db.reminderRuleDao().upsertAll(listOf(personal.copy(
                    offsetValue = 0,
                    offsetUnit = ReminderUnit.MINUTES.name,
                    offsetMinutes = 0,
                    useFlashInterruption = true
                )))
            }
            // Ensure Bytewise Sessions default rule exists on upgrades from earlier DB versions.
            if (existing.none { it.categoryGroup == ReminderCategoryGroup.BYTEWISE_SESSIONS.name }) {
                db.reminderRuleDao().upsert(
                    ReminderRuleEntity(
                        id = "def_bytewise_sessions",
                        eventId = null,
                        categoryGroup = ReminderCategoryGroup.BYTEWISE_SESSIONS.name,
                        offsetValue = ReminderCategoryGroup.BYTEWISE_SESSIONS.defaultOffsetMinutes,
                        offsetUnit = ReminderUnit.MINUTES.name,
                        offsetMinutes = ReminderCategoryGroup.BYTEWISE_SESSIONS.defaultOffsetMinutes,
                        useNotification = true,
                        useFlashInterruption = true,
                        alarmMode = io.github.impostor343.luma.reminders.AlarmPlayer.MODE_READ_ALOUD
                    )
                )
            }
            return
        }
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
                useFlashInterruption = group == ReminderCategoryGroup.PERSONAL_TASKS ||
                    group == ReminderCategoryGroup.DEADLINES ||
                    group == ReminderCategoryGroup.BYTEWISE_SESSIONS,
                alarmMode = if (group == ReminderCategoryGroup.BYTEWISE_SESSIONS) {
                    io.github.impostor343.luma.reminders.AlarmPlayer.MODE_READ_ALOUD
                } else {
                    io.github.impostor343.luma.reminders.AlarmPlayer.MODE_NONE
                }
            )
        }
        db.reminderRuleDao().upsertAll(defaults)
    }

    suspend fun saveEventWithReminders(
        event: CalendarEventEntity,
        reminders: List<ReminderRuleEntity>
    ) {
        val normalizedEvent = if (EventCategory.fromNameOrDefault(event.category).main == io.github.impostor343.luma.data.model.MainCategory.EVENT) {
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
        val bwLink = db.bytewiseSyncDao().getSessionLinkByEventId(normalizedEvent.id)
        if (bwLink != null && normalizedEvent.startTimeMinutes != null) {
            val safeEnd = (normalizedEvent.endTimeMinutes ?: (normalizedEvent.startTimeMinutes + bwLink.durationLimitMinutes))
                .coerceIn(normalizedEvent.startTimeMinutes + 15, 24 * 60 - 1)
            db.bytewiseSyncDao().upsertSessionLink(
                bwLink.copy(
                    scheduledDate = normalizedEvent.dateIso,
                    startTimeMinutes = normalizedEvent.startTimeMinutes,
                    endTimeMinutes = safeEnd,
                    durationLimitMinutes = (safeEnd - normalizedEvent.startTimeMinutes).coerceAtLeast(15),
                    userCustomizedTiming = true,
                    updatedAt = now
                )
            )
        }
        if (ExamPrepScheduleEngine.isExamPrepEventId(normalizedEvent.id)) {
            syncCalendarEventBackToExamPlanItem(normalizedEvent)
        }
        // Task-end confirmation is independent of optional start-reminder rules.
        ReminderScheduler.scheduleForEvent(
            context = appContext,
            event = normalizedEvent,
            rules = linkedRules,
            useFlashEnd = bwLink?.useFlashEnd ?: true,
            snoozeMinutes = bwLink?.snoozeMinutes ?: io.github.impostor343.luma.domain.SnoozePolicy.DEFAULT_SNOOZE_MINUTES
        )
        LumaWidgetUpdater.refreshAll(appContext)
        if (LumaMediaSyncEngine.isSyncableMediaEventCategory(normalizedEvent.category)) {
            mediaSyncClient.clearTombstone(LumaMediaSyncContract.TOMBSTONE_PLANNED_EVENT, normalizedEvent.id)
            mediaSyncClient.scheduleSilentAutoSync()
        }
    }

    /**
     * Updates an event's start/end time directly (e.g. from Day view drag handles),
     * keeping Bytewise session links and system reminders synchronized.
     */
    suspend fun rescheduleEventTime(eventId: String, newStartMinutes: Int, newEndMinutes: Int) {
        val evt = db.calendarEventDao().getById(eventId) ?: return
        // All-day events stay full-day (00:00 - 23:59) and never adopt a clock slot.
        if (EventCategory.fromNameOrDefault(evt.category).main == io.github.impostor343.luma.data.model.MainCategory.EVENT) {
            return
        }
        val safeStart = newStartMinutes.coerceIn(0, 23 * 60 + 45)
        val safeEnd = newEndMinutes.coerceIn(safeStart + 15, 24 * 60 - 1)
        val bwLink = db.bytewiseSyncDao().getSessionLinkByEventId(eventId)
        if (bwLink != null) {
            val plan = db.bytewiseSyncDao().getAllPlannedLecturesSnapshot().firstOrNull { it.planItemId == bwLink.planItemId }
            syncManager.saveBytewiseSessionPlan(
                planItemId = bwLink.planItemId,
                day = bwLink.day,
                sessionId = bwLink.sessionId,
                title = plan?.title ?: evt.title,
                moduleName = plan?.moduleName.orEmpty(),
                topicName = plan?.topicName.orEmpty(),
                phase = plan?.phase.orEmpty(),
                dayFocus = plan?.dayFocus.orEmpty(),
                dateIso = evt.dateIso,
                startTimeMinutes = safeStart,
                endTimeMinutes = safeEnd,
                remindBeforeMinutes = bwLink.remindBeforeMinutes,
                useNotification = bwLink.useNotification,
                useFlashStart = bwLink.useFlashStart,
                useFlashEnd = bwLink.useFlashEnd,
                soundEnabled = bwLink.soundEnabled,
                vibrateEnabled = bwLink.vibrateEnabled,
                alarmMode = bwLink.alarmMode,
                alarmSoundUri = bwLink.alarmSoundUri,
                snoozeMinutes = bwLink.snoozeMinutes,
                isCompleted = evt.isCompleted
            )
            return
        }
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
        if (LumaMediaSyncEngine.isSyncableMediaEventCategory(updated.category)) {
            mediaSyncClient.scheduleSilentAutoSync()
        }
    }

    suspend fun toggleEventCompleted(event: CalendarEventEntity, completed: Boolean) {
        val bwLink = db.bytewiseSyncDao().getSessionLinkByEventId(event.id)
        if (bwLink != null || event.category == EventCategory.BYTEWISE.name || event.id.startsWith("bw_plan_")) {
            if (bwLink != null) {
                syncManager.recordLumaCompletionForEvent(event.id, completed)
                return
            }
        }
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
        if (LumaMediaSyncEngine.isSyncableMediaEventCategory(event.category)) {
            mediaSyncClient.scheduleSilentAutoSync()
        }
    }

    suspend fun completeEventWithOptions(
        event: CalendarEventEntity,
        actualStartMinutes: Int?,
        actualEndMinutes: Int?,
        actualDurationMinutes: Int?,
        completionMode: String
    ) {
        val now = System.currentTimeMillis()
        val safeMode = io.github.impostor343.luma.domain.TaskCompletionPolicy.normalizeMode(completionMode)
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
        val bwLink = db.bytewiseSyncDao().getSessionLinkByEventId(event.id)
        if (bwLink != null) {
            syncManager.recordLumaCompletionForEvent(event.id, true)
        }
        if (ExamPrepScheduleEngine.isExamPrepEventId(event.id)) {
            syncCalendarEventBackToExamPlanItem(updated)
        }
        val rules = db.reminderRuleDao().getForEvent(event.id)
        ReminderScheduler.cancelForEvent(appContext, event.id, rules)
        LumaWidgetUpdater.refreshAll(appContext)
        if (LumaMediaSyncEngine.isSyncableMediaEventCategory(event.category)) {
            mediaSyncClient.scheduleSilentAutoSync()
        }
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
        val existing = db.calendarEventDao().getById(eventId)
        val bwLink = db.bytewiseSyncDao().getSessionLinkByEventId(eventId)
        if (bwLink != null || eventId.startsWith("bw_plan_")) {
            val planId = bwLink?.planItemId ?: eventId.removePrefix("bw_plan_")
            syncManager.deleteBytewiseSession(planId, eventId)
            return
        }
        val rules = db.reminderRuleDao().getForEvent(eventId)
        ReminderScheduler.cancelForEvent(appContext, eventId, rules)
        db.reminderRuleDao().deleteForEvent(eventId)
        db.calendarEventDao().deleteById(eventId)
        runCatching { db.flashInterruptionDao().deleteConfig(FlashInterruptionEngine.targetKeyForTask(eventId)) }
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
        // Note: reviews referencing sourceEventId are intentionally NEVER deleted
        LumaWidgetUpdater.refreshAll(appContext)
        if (existing != null && LumaMediaSyncEngine.isSyncableMediaEventCategory(existing.category)) {
            mediaSyncClient.recordTombstone(LumaMediaSyncContract.TOMBSTONE_PLANNED_EVENT, eventId)
            mediaSyncClient.scheduleSilentAutoSync()
        }
    }

    suspend fun upsertDefaultReminderRule(rule: ReminderRuleEntity) {
        db.reminderRuleDao().upsert(rule.copy(eventId = null))
    }

    suspend fun deleteReminderRule(ruleId: String) {
        db.reminderRuleDao().deleteById(ruleId)
    }

    suspend fun addFreestyleLog(log: FreestyleLogEntity) {
        val sanitized = log.copy(
            appsCsv = FreestyleAppCodec.sanitizeForCategory(log.activityType, log.appsCsv, log.durationMinutes)
        )
        db.freestyleLogDao().upsert(sanitized)
        LumaWidgetUpdater.refreshAll(appContext)
    }

    suspend fun updateFreestyleLog(log: FreestyleLogEntity) {
        val safeMins = log.durationMinutes.coerceAtLeast(1)
        val sanitized = log.copy(
            durationMinutes = safeMins,
            endedAt = log.startedAt + safeMins * 60_000L,
            appsCsv = FreestyleAppCodec.sanitizeForCategory(log.activityType, log.appsCsv, safeMins)
        )
        db.freestyleLogDao().upsert(sanitized)
        LumaWidgetUpdater.refreshAll(appContext)
    }

    suspend fun deleteFreestyleLog(id: String) {
        db.freestyleLogDao().deleteById(id)
        LumaWidgetUpdater.refreshAll(appContext)
    }

    suspend fun upsertManualScreenTime(entry: ManualScreenTimeEntity) {
        val now = System.currentTimeMillis()
        val eligibleCat = FreestyleAppTrackingPolicy.normalizeEligibleCategory(entry.category).name
        val cleanApp = FreestyleAppCodec.normalizeAppName(entry.appName)
        if (cleanApp.isEmpty() || entry.minutes <= 0) return
        db.manualScreenTimeDao().upsert(
            entry.copy(
                appName = cleanApp,
                category = eligibleCat,
                minutes = entry.minutes.coerceIn(1, 1440),
                notes = entry.notes.trim(),
                updatedAt = now
            )
        )
    }

    suspend fun deleteManualScreenTime(id: String) {
        db.manualScreenTimeDao().deleteById(id)
    }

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

    /**
     * Marks or corrects attendance for a specific lecture occurrence without ever creating duplicates.
     * Always appends an audit entry to attendance_history.
     */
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

        // Prevent duplicate audit entries & redundant writes if identical status is re-submitted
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
        // Imported events get their category's default reminders and notifications, like events created in the app.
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

    /** Deletes a single section (subjects, lectures, holidays, exams, etc.) from a recorded AI import batch. */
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

    /** Deletes EVERY record created by an AI import batch (and its semester if the batch created it). */
    suspend fun deleteAiImportBatch(batchId: String): Int {
        val batch = aiImportHistoryStore.current.firstOrNull { it.id == batchId } ?: return 0
        val count = deleteBatchRecords(batch)
        aiImportHistoryStore.removeBatch(batchId)
        PostLectureAttendanceManager.rescheduleAll(appContext)
        LumaWidgetUpdater.refreshAll(appContext)
        return count
    }

    /** Deletes every recorded AI import batch across all sections and semesters. */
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

    /**
     * Batch-updates selected saved calendar events (category, date or day shift, start/end time,
     * location, notes, subject) and refreshes reminder alarms + widgets.
     */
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
        var mediaChanged = false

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
            } else {
                existing.startTimeMinutes
            }
            val resolvedEnd = if (updateTimes && newEndTimeMinutes != null) {
                newEndTimeMinutes.coerceIn(0, 1439).takeIf { resolvedStart == null || it > resolvedStart }
            } else {
                existing.endTimeMinutes?.takeIf { resolvedStart == null || it > resolvedStart }
            }
            val resolvedIsDeadline = if (newCategory != null) {
                newCategory == EventCategory.ASSIGNMENT ||
                    newCategory == EventCategory.COLLEGE_EXAM ||
                    newCategory == EventCategory.DEADLINE
            } else existing.isDeadline
            val resolvedIsRoutine = if (newCategory != null) {
                newCategory.main == io.github.impostor343.luma.data.model.MainCategory.SCHEDULE && existing.isRoutine
            } else existing.isRoutine

            val next = existing.copy(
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
            updatedEvents += next
            if (LumaMediaSyncEngine.isSyncableMediaEventCategory(existing.category) ||
                LumaMediaSyncEngine.isSyncableMediaEventCategory(next.category)
            ) {
                mediaChanged = true
            }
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
            } else {
                oldRules
            }
            ReminderScheduler.scheduleForEvent(appContext, evt, rulesToSchedule)
        }
        LumaWidgetUpdater.refreshAll(appContext)
        if (mediaChanged) mediaSyncClient.scheduleSilentAutoSync()
        return updatedEvents.size
    }

    /** Deletes any combination of selected saved subjects, lectures, and events and prunes batch history. */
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

    /**
     * Scans already-saved timetable lectures & events inside the given semester and removes exact duplicates
     * (keeps the first copy of each duplicate slot/event and cancels reminders for removed copies).
     */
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

    suspend fun saveReview(review: ReviewEntity) {
        val persisted = review.copy(updatedAt = System.currentTimeMillis())
        db.reviewDao().upsert(persisted)
        val isBytewise = persisted.category == io.github.impostor343.luma.data.model.ReviewCategory.BYTEWISE.name ||
            persisted.sourceEventId?.startsWith("bw_plan_") == true
        if (isBytewise) {
            val link = persisted.sourceEventId?.let { db.bytewiseSyncDao().getSessionLinkByEventId(it) }
            val planItemId = link?.planItemId
                ?: persisted.sourceEventId?.removePrefix("bw_plan_").orEmpty().ifBlank { "manual:${persisted.id}" }
            val day = link?.day ?: Regex("""Day\s+(\d+)""", RegexOption.IGNORE_CASE)
                .find(persisted.title)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            val sessionId = link?.sessionId.orEmpty()
                .ifBlank { if (day > 0) "D${day.toString().padStart(4, '0')}" else "" }
            syncManager.recordBytewiseSessionReview(
                planItemId = planItemId,
                day = day,
                sessionId = sessionId,
                review = persisted
            )
        }
        if (LumaMediaSyncEngine.isSyncableReviewCategory(persisted.category)) {
            mediaSyncClient.clearTombstone(LumaMediaSyncContract.TOMBSTONE_REVIEW, persisted.id)
            mediaSyncClient.scheduleSilentAutoSync()
        }
    }

    /** Updates ONLY the review/movie poster image and custom initials; never touches rating, dates, completion, or scoring points. */
    suspend fun updateReviewPoster(reviewId: String, coverUri: String?, coverText: String, movieTitle: String? = null) {
        val cleanInitials = coverText.trim().take(4).uppercase()
        if (!movieTitle.isNullOrBlank()) {
            db.reviewDao().updateMoviePosterByTitle(movieTitle, coverUri, cleanInitials)
        } else {
            db.reviewDao().updatePosterAndInitials(reviewId, coverUri, cleanInitials)
        }
    }

    suspend fun saveReviews(reviews: List<ReviewEntity>) {
        if (reviews.isNotEmpty()) {
            val now = System.currentTimeMillis()
            db.reviewDao().upsertAll(reviews.map { it.copy(updatedAt = now) })
            val syncable = reviews.filter { LumaMediaSyncEngine.isSyncableReviewCategory(it.category) }
            if (syncable.isNotEmpty()) {
                syncable.forEach { mediaSyncClient.clearTombstone(LumaMediaSyncContract.TOMBSTONE_REVIEW, it.id) }
                mediaSyncClient.scheduleSilentAutoSync()
            }
        }
    }

    suspend fun deleteReview(id: String) {
        val existing = db.reviewDao().getAllSnapshot().firstOrNull { it.id == id }
        db.examPaperDao().deleteQuestionsForReview(id)
        db.reviewDao().deleteById(id)
        if (existing == null || LumaMediaSyncEngine.isSyncableReviewCategory(existing.category)) {
            mediaSyncClient.recordTombstone(LumaMediaSyncContract.TOMBSTONE_REVIEW, id)
            mediaSyncClient.scheduleSilentAutoSync()
        }
    }

    suspend fun saveReviewWithExamQuestions(
        review: ReviewEntity,
        examQuestions: List<ExamReviewQuestionEntity>
    ) {
        val now = System.currentTimeMillis()
        val isExam = review.category == ReviewCategory.EXAMS.name
        val persistedReview = if (isExam && examQuestions.isNotEmpty()) {
            val format = PaperFormatType.fromCode(review.examFormat.ifBlank { PaperFormatType.MID_SEM_CO.code })
            val customMax = if (format == PaperFormatType.CUSTOM) review.examMaxMarks else 0.0
            val summary = ExamReviewScoring.calculateScore(format, examQuestions, customMax)
            review.copy(
                examFormat = format.code,
                examMaxMarks = summary.maxScoreable,
                examPrintedMarks = summary.totalPrinted,
                examScoredMarks = summary.totalScored,
                updatedAt = now
            )
        } else {
            review.copy(
                examFormat = if (isExam) review.examFormat else "",
                examMaxMarks = if (isExam) review.examMaxMarks else 0.0,
                examPrintedMarks = if (isExam) review.examPrintedMarks else 0.0,
                examScoredMarks = if (isExam) review.examScoredMarks else 0.0,
                updatedAt = now
            )
        }

        val normalizedQuestions = if (isExam) {
            examQuestions.mapIndexed { idx, q ->
                val maxM = q.maxMarks.coerceAtLeast(0.0)
                val scored = if (q.attempted) q.marksScored.coerceIn(0.0, maxM) else 0.0
                q.copy(
                    reviewId = persistedReview.id,
                    sortOrder = idx,
                    maxMarks = maxM,
                    marksScored = scored,
                    updatedAt = now
                )
            }
        } else {
            emptyList()
        }

        db.withTransaction {
            db.reviewDao().upsert(persistedReview)
            db.examPaperDao().deleteQuestionsForReview(persistedReview.id)
            if (normalizedQuestions.isNotEmpty()) {
                db.examPaperDao().upsertExamReviewQuestions(normalizedQuestions)
            }
        }

        val isBytewise = persistedReview.category == ReviewCategory.BYTEWISE.name ||
            persistedReview.sourceEventId?.startsWith("bw_plan_") == true
        if (isBytewise) {
            val link = persistedReview.sourceEventId?.let { db.bytewiseSyncDao().getSessionLinkByEventId(it) }
            val planItemId = link?.planItemId
                ?: persistedReview.sourceEventId?.removePrefix("bw_plan_").orEmpty().ifBlank { "manual:${persistedReview.id}" }
            val day = link?.day ?: Regex("""Day\s+(\d+)""", RegexOption.IGNORE_CASE)
                .find(persistedReview.title)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            val sessionId = link?.sessionId.orEmpty()
                .ifBlank { if (day > 0) "D${day.toString().padStart(4, '0')}" else "" }
            syncManager.recordBytewiseSessionReview(
                planItemId = planItemId,
                day = day,
                sessionId = sessionId,
                review = persistedReview
            )
        }
        if (LumaMediaSyncEngine.isSyncableReviewCategory(persistedReview.category)) {
            mediaSyncClient.clearTombstone(LumaMediaSyncContract.TOMBSTONE_REVIEW, persistedReview.id)
            mediaSyncClient.scheduleSilentAutoSync()
        }
    }

    /**
     * Saves a diary entry and syncs a privacy-safe 'Diary entry' marker to Calendar
     * at the entry's date and time — NEVER copying paragraphs into Calendar or widgets.
     */
    suspend fun saveDiaryEntry(entry: DiaryEntryEntity) {
        val now = System.currentTimeMillis()
        val calendarEventId = entry.linkedCalendarEventId ?: "diary_cal_${entry.id}"
        val persistedEntry = entry.copy(
            linkedCalendarEventId = calendarEventId,
            updatedAt = now
        )
        db.diaryDao().upsert(persistedEntry)

        val existingCal = db.calendarEventDao().getById(calendarEventId)
        val calMarker = CalendarEventEntity(
            id = calendarEventId,
            title = "Diary entry",
            description = "",
            category = EventCategory.DIARY.name,
            dateIso = persistedEntry.dateIso,
            startTimeMinutes = persistedEntry.timeMinutes,
            endTimeMinutes = null,
            location = "",
            isCompleted = false,
            isDeadline = false,
            isRoutine = false,
            createdAt = existingCal?.createdAt ?: now,
            updatedAt = now
        )
        db.calendarEventDao().upsert(calMarker)
        LumaWidgetUpdater.refreshAll(appContext)
    }

    suspend fun deleteDiaryEntry(entryId: String) {
        val existing = db.diaryDao().getById(entryId)
        val linkedCalId = existing?.linkedCalendarEventId ?: "diary_cal_$entryId"
        db.galleryDao().unlinkDiaryEntry(entryId, System.currentTimeMillis())
        db.diaryDao().deleteById(entryId)
        db.calendarEventDao().deleteById(linkedCalId)
        LumaWidgetUpdater.refreshAll(appContext)
    }

    suspend fun saveDailyMascotState(state: MascotDailyStateEntity) {
        db.mascotStateDao().upsert(state)
    }

    suspend fun syncBytewiseNow(): BytewiseSyncResult = syncManager.reconcileNow()

    fun openBytewiseApp(): Boolean = syncManager.launchBytewiseApp()

    suspend fun saveBytewiseSessionPlan(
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
    ): BytewiseSessionLinkEntity = syncManager.saveBytewiseSessionPlan(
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

    suspend fun setBytewiseSessionCompleted(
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
    ) = syncManager.setBytewiseSessionCompleted(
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

    suspend fun recordBytewiseMissedForEvent(eventId: String) =
        syncManager.recordLumaMissedForEvent(eventId)

    suspend fun applyBytewiseDefaultsToUpcoming() {
        syncManager.materializePlannedLecturesToSchedule(forceApplyDefaultsToUpcomingUncustomized = true)
        LumaWidgetUpdater.refreshAll(appContext)
    }

    suspend fun exportBackupJson(): String = backupManager.exportJson()

    suspend fun restoreBackupJson(rawJson: String): Result<Int> {
        val res = backupManager.restoreFromJson(rawJson)
        return res.map { bundle ->
            // Restored event reminders exist only in the database until handed back to the system scheduler.
            val remindersByEvent = bundle.reminders.filter { it.eventId != null }.groupBy { it.eventId!! }
            val linksByEvent = bundle.bytewiseSessionLinks.associateBy { it.calendarEventId }
            bundle.events.filter { !it.isCompleted }.forEach { evt ->
                val link = linksByEvent[evt.id]
                ReminderScheduler.scheduleForEvent(
                    context = appContext,
                    event = evt,
                    rules = remindersByEvent[evt.id].orEmpty(),
                    useFlashEnd = link?.useFlashEnd ?: true,
                    snoozeMinutes = link?.snoozeMinutes ?: 10
                )
            }
            LumaWidgetUpdater.refreshAll(appContext)
            bundle.events.size + bundle.semesters.size + bundle.lectures.size + bundle.reviews.size +
                bundle.diaryEntries.size + bundle.series.size + bundle.alarms.size
        }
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

    // ---- Subject Study Vault (Chapters, PDFs/Materials, Question Bank, Revision Sessions) ----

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
        dateIso: String,
        alsoLogFreestyleStudy: Boolean = true,
        sessionTitle: String = "Exam Revision"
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
        if (alsoLogFreestyleStudy) {
            db.freestyleLogDao().upsert(
                FreestyleLogEntity(
                    id = "free_rev_${UUID.randomUUID().toString().take(8)}",
                    activityType = io.github.impostor343.luma.data.model.FreestyleActivityType.LEARNING.name,
                    title = sessionTitle,
                    notes = "Logged via Exam Revision Mode",
                    startedAt = now - mins * 60_000L,
                    endedAt = now,
                    durationMinutes = mins,
                    dateIso = dateIso
                )
            )
        }
        LumaWidgetUpdater.refreshAll(appContext)
    }

    // ---- Personal Top Lists (Reviews) ----

    suspend fun savePersonalTopList(list: PersonalTopListEntity) {
        db.personalTopListDao().upsertList(list.copy(updatedAt = System.currentTimeMillis()))
        mediaSyncClient.clearTombstone(LumaMediaSyncContract.TOMBSTONE_TOP_LIST, list.id)
        mediaSyncClient.scheduleSilentAutoSync()
    }

    suspend fun deletePersonalTopList(listId: String) {
        val now = System.currentTimeMillis()
        val children = db.personalTopListDao().getItemsForListSnapshot(listId)
        children.forEach { child ->
            mediaSyncClient.recordTombstone(LumaMediaSyncContract.TOMBSTONE_TOP_LIST_ITEM, child.id, now)
        }
        db.personalTopListDao().deleteItemsForList(listId)
        db.personalTopListDao().deleteList(listId)
        mediaSyncClient.recordTombstone(LumaMediaSyncContract.TOMBSTONE_TOP_LIST, listId, now)
        mediaSyncClient.scheduleSilentAutoSync()
    }

    suspend fun savePersonalTopListItem(item: PersonalTopListItemEntity) {
        db.personalTopListDao().upsertItem(item.copy(updatedAt = System.currentTimeMillis()))
        mediaSyncClient.clearTombstone(LumaMediaSyncContract.TOMBSTONE_TOP_LIST_ITEM, item.id)
        mediaSyncClient.scheduleSilentAutoSync()
    }

    suspend fun deletePersonalTopListItem(itemId: String) {
        db.personalTopListDao().deleteItem(itemId)
        mediaSyncClient.recordTombstone(LumaMediaSyncContract.TOMBSTONE_TOP_LIST_ITEM, itemId)
        mediaSyncClient.scheduleSilentAutoSync()
    }

    suspend fun reorderPersonalTopListItems(listId: String, orderedIds: List<String>) {
        val now = System.currentTimeMillis()
        val current = db.personalTopListDao().getItemsForListSnapshot(listId).associateBy { it.id }
        val updated = orderedIds.mapIndexedNotNull { idx, id ->
            current[id]?.copy(rankOrder = idx + 1, updatedAt = now)
        }
        if (updated.isNotEmpty()) {
            db.personalTopListDao().upsertItems(updated)
            mediaSyncClient.scheduleSilentAutoSync()
        }
    }

    // ---- Luma Media 2-Way Offline Sync ----

    fun getLumaMediaConnectionStatus(): LumaMediaConnectionStatus =
        mediaSyncClient.checkConnectionStatus()

    suspend fun syncLumaMediaNow(): LumaMediaSyncResult =
        mediaSyncClient.syncTwoWay()

    fun openLumaMediaApp(): Boolean =
        mediaSyncClient.openLumaMediaApp()

    suspend fun exportLumaMediaSyncJson(): String =
        mediaSyncClient.exportSyncBundleJson()

    suspend fun importLumaMediaSyncJson(rawJson: String): Result<MediaSyncMergeStats> =
        mediaSyncClient.importSyncBundleJson(rawJson)

    // ---- Exam Planner (Multi-Day Mapped Study Sessions Synced with Tasks & Calendar) ----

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
            // Preserve custom reminder offsets before removing the linked calendar event so toggling sync back on restores them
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
                        categoryGroup = ReminderCategoryGroup.BOOKS_AND_READING.name,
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
                getDefaultRemindersForCategory(EventCategory.READING).map { rule ->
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

        // 1. Existing non-completed timed calendar events (excluding this plan's own synced blocks)
        val events = db.calendarEventDao().getAllSnapshot()
        events.forEach { ev ->
            if (ev.isCompleted || ev.id in ownEventIds) return@forEach
            val s = ev.startTimeMinutes ?: return@forEach
            val e = ev.endTimeMinutes ?: (s + 45)
            if (e > s && ev.dateIso >= todayIso) {
                result.getOrPut(ev.dateIso) { mutableListOf() }.add(TimeInterval(s, e))
            }
        }

        // 2. Other exam plans' scheduled pending sessions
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

        // 3. Active semester timetable lectures expanded across the target date horizon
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

    // ---- Paper Prediction (Mid-Sem CO, Final GTU 70m, Custom Marks — Strictly Semester-Isolated) ----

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

    // ---- Actual Exam Paper Review (Completely Separated from Predicted Papers & Question Bank) ----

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

        // Explicit opt-in ONLY: never auto-insert AI or manual exam questions into the Question Bank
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
        // Never allow overall review save to alter semesterId or subjectId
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

    /**
     * Deletes ONLY the Actual Exam Paper and its question snapshots.
     * NEVER deletes or modifies original Subject Question Bank entries.
     */
    suspend fun deleteActualExamPaper(paperId: String) {
        db.withTransaction {
            db.actualExamPaperDao().deleteQuestionsForPaper(paperId)
            db.actualExamPaperDao().deletePaper(paperId)
        }
    }

    // --- Universal Flash Interruption Rules & Logs ---
    suspend fun upsertFlashConfig(config: FlashInterruptionConfigEntity) {
        val normalized = config.copy(
            durationSeconds = FlashInterruptionEngine.clampDurationSeconds(config.durationSeconds),
            snoozeMinutes = config.snoozeMinutes.coerceIn(1, 60),
            cooldownMinutes = config.cooldownMinutes.coerceIn(0, 120),
            updatedAt = System.currentTimeMillis()
        )
        db.flashInterruptionDao().upsertConfig(normalized)
        if (normalized.targetKey == FlashInterruptionEngine.GLOBAL_KEY) {
            prefs.updateNotificationSettings(
                flashEnabled = normalized.enabled,
                soundEnabled = normalized.soundEnabled,
                vibrateEnabled = normalized.vibrateEnabled
            )
        }
    }

    suspend fun deleteFlashConfig(targetKey: String) {
        db.flashInterruptionDao().deleteConfig(targetKey)
    }

    suspend fun insertFlashLog(log: FlashInterruptionLogEntity) {
        db.flashInterruptionDao().insertLog(log)
    }

    suspend fun pruneOldFlashLogs(daysToKeep: Int = 60) {
        val cutoff = System.currentTimeMillis() - daysToKeep * 86_400_000L
        db.flashInterruptionDao().pruneOlderThan(cutoff)
    }

    // --- Private Locked Gallery ---

    suspend fun importGalleryUris(
        uris: List<Uri>,
        categoryId: String? = null,
        showInDiary: Boolean = false
    ): List<GalleryMediaEntity> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val imported = mutableListOf<GalleryMediaEntity>()
        uris.forEach { uri ->
            val meta = GalleryStorage.importMediaUri(appContext, uri) ?: return@forEach
            val entity = GalleryMediaEntity(
                id = meta.id,
                title = meta.suggestedTitle,
                caption = "",
                mediaType = meta.mediaType,
                localFilePath = meta.localFilePath,
                thumbnailPath = meta.thumbnailPath,
                mimeType = meta.mimeType,
                width = meta.width,
                height = meta.height,
                durationMs = meta.durationMs,
                fileSizeBytes = meta.fileSizeBytes,
                dateIso = meta.dateIso,
                timeMinutes = meta.timeMinutes,
                categoryId = categoryId,
                showInDiary = showInDiary,
                createdAt = now,
                updatedAt = now
            )
            saveGalleryMedia(entity)
            imported.add(db.galleryDao().getMediaById(entity.id) ?: entity)
        }
        imported
    }

    suspend fun importGalleryAudioUri(uri: Uri): ImportedAudioMetadata? = withContext(Dispatchers.IO) {
        GalleryStorage.importAudioUri(appContext, uri)
    }

    suspend fun saveGalleryMedia(media: GalleryMediaEntity) {
        val now = System.currentTimeMillis()
        var linkedDiaryId = media.linkedDiaryEntryId
        if (media.showInDiary) {
            val diaryId = linkedDiaryId ?: "gallery_diary_${media.id}"
            val existingDiary = db.diaryDao().getById(diaryId)
            val fallbackTitle = media.title.ifBlank {
                if (media.mediaType == GalleryMediaType.VIDEO.key) "Video memory" else "Photo memory"
            }
            val bodyText = media.caption.ifBlank {
                if (media.mediaType == GalleryMediaType.VIDEO.key) "Saved video memory from Gallery."
                else "Saved photo memory from Gallery."
            }
            val entry = DiaryEntryEntity(
                id = diaryId,
                dateIso = media.dateIso,
                timeMinutes = media.timeMinutes,
                title = fallbackTitle,
                body = bodyText,
                mood = existingDiary?.mood ?: "CALM",
                tagsCsv = existingDiary?.tagsCsv ?: "gallery",
                linkedCalendarEventId = existingDiary?.linkedCalendarEventId ?: "diary_cal_$diaryId",
                createdAt = existingDiary?.createdAt ?: now,
                updatedAt = now
            )
            saveDiaryEntry(entry)
            linkedDiaryId = diaryId
        } else if (linkedDiaryId != null && linkedDiaryId.startsWith("gallery_diary_")) {
            val existingAuto = db.diaryDao().getById(linkedDiaryId)
            if (existingAuto != null) {
                val calId = existingAuto.linkedCalendarEventId ?: "diary_cal_$linkedDiaryId"
                db.diaryDao().deleteById(linkedDiaryId)
                db.calendarEventDao().deleteById(calId)
                LumaWidgetUpdater.refreshAll(appContext)
            }
            linkedDiaryId = null
        }
        val persisted = media.copy(
            linkedDiaryEntryId = linkedDiaryId,
            createdAt = if (media.createdAt > 0L) media.createdAt else now,
            updatedAt = now
        )
        db.galleryDao().upsertMedia(persisted)
    }

    suspend fun toggleGalleryFavorite(mediaId: String) {
        val item = db.galleryDao().getMediaById(mediaId) ?: return
        db.galleryDao().upsertMedia(item.copy(isFavorite = !item.isFavorite, updatedAt = System.currentTimeMillis()))
    }

    suspend fun deleteGalleryMedia(ids: List<String>) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        var touchedDiary = false
        ids.forEach { id ->
            val existing = db.galleryDao().getMediaById(id) ?: return@forEach
            db.galleryDao().deleteCommentsForMedia(id)
            db.galleryDao().clearCoverMediaId(id, now)
            db.galleryDao().deleteMediaById(id)

            // Clean up auto-linked Diary entry + Calendar placeholder so no orphaned records stay behind
            val linkedDiaryId = existing.linkedDiaryEntryId
            if (linkedDiaryId != null && linkedDiaryId.startsWith("gallery_diary_")) {
                val diaryEntry = db.diaryDao().getById(linkedDiaryId)
                if (diaryEntry != null) {
                    val calId = diaryEntry.linkedCalendarEventId ?: "diary_cal_$linkedDiaryId"
                    db.diaryDao().deleteById(linkedDiaryId)
                    db.calendarEventDao().deleteById(calId)
                    touchedDiary = true
                }
            }

            GalleryStorage.deleteIfPrivate(appContext, existing.localFilePath)
            if (existing.thumbnailPath != existing.localFilePath) {
                GalleryStorage.deleteIfPrivate(appContext, existing.thumbnailPath)
            }
            // Reference-safe audio deletion: only delete if no other media or story uses it
            val audioPath = existing.audioUri
            if (!existing.audioIsBuiltIn && !audioPath.isNullOrBlank()) {
                val refs = db.galleryDao().countMediaUsingAudio(audioPath) +
                    db.galleryDao().countStoriesUsingAudio(audioPath)
                if (refs == 0) {
                    GalleryStorage.deleteIfPrivate(appContext, audioPath)
                }
            }
        }
        if (touchedDiary) {
            LumaWidgetUpdater.refreshAll(appContext)
        }
    }

    suspend fun assignGalleryCategoryBatch(ids: List<String>, categoryId: String?) {
        if (ids.isEmpty()) return
        db.galleryDao().assignCategoryBatch(ids, categoryId, System.currentTimeMillis())
    }

    suspend fun setGalleryFavoriteBatch(ids: List<String>, favorite: Boolean) {
        if (ids.isEmpty()) return
        db.galleryDao().setFavoriteBatch(ids, favorite, System.currentTimeMillis())
    }

    suspend fun applyPhotoEdit(
        mediaId: String,
        spec: GalleryEditSpec,
        saveAsCopy: Boolean
    ): GalleryMediaEntity? = withContext(Dispatchers.IO) {
        val existing = db.galleryDao().getMediaById(mediaId) ?: return@withContext null
        if (existing.mediaType != GalleryMediaType.PHOTO.key) return@withContext null
        val result = GalleryBitmapEditor.saveEditedPhoto(appContext, existing.localFilePath, spec)
            ?: return@withContext null
        val now = System.currentTimeMillis()
        if (saveAsCopy) {
            val copy = existing.copy(
                id = UUID.randomUUID().toString(),
                title = if (existing.title.isNotBlank()) "${existing.title} (Edited)" else "Edited photo",
                localFilePath = result.editedPath,
                thumbnailPath = result.thumbnailPath,
                mimeType = "image/jpeg",
                width = result.width,
                height = result.height,
                fileSizeBytes = result.fileSizeBytes,
                editStateJson = spec.toJson(),
                linkedDiaryEntryId = null,
                showInDiary = false,
                createdAt = now,
                updatedAt = now
            )
            db.galleryDao().upsertMedia(copy)
            copy
        } else {
            val oldPath = existing.localFilePath
            val oldThumb = existing.thumbnailPath
            val updated = existing.copy(
                localFilePath = result.editedPath,
                thumbnailPath = result.thumbnailPath,
                mimeType = "image/jpeg",
                width = result.width,
                height = result.height,
                fileSizeBytes = result.fileSizeBytes,
                editStateJson = spec.toJson(),
                updatedAt = now
            )
            db.galleryDao().upsertMedia(updated)
            GalleryStorage.deleteIfPrivate(appContext, oldPath)
            if (oldThumb != oldPath) GalleryStorage.deleteIfPrivate(appContext, oldThumb)
            updated
        }
    }

    suspend fun saveGalleryCategory(category: GalleryCategoryEntity) {
        val now = System.currentTimeMillis()
        db.galleryDao().upsertCategory(
            category.copy(
                name = category.name.trim().ifBlank { "Untitled" },
                createdAt = if (category.createdAt > 0L) category.createdAt else now,
                updatedAt = now
            )
        )
    }

    suspend fun setGalleryCategoryCover(categoryId: String, coverMediaId: String?) {
        db.galleryDao().setCategoryCover(categoryId, coverMediaId, System.currentTimeMillis())
    }

    suspend fun deleteGalleryCategory(categoryId: String) {
        db.galleryDao().clearCategoryFromMedia(categoryId, System.currentTimeMillis())
        db.galleryDao().deleteCategoryById(categoryId)
    }

    suspend fun addGalleryComment(mediaId: String, text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        db.galleryDao().upsertComment(
            GalleryCommentEntity(
                id = UUID.randomUUID().toString(),
                mediaId = mediaId,
                text = clean,
                createdAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun deleteGalleryComment(commentId: String) {
        db.galleryDao().deleteCommentById(commentId)
    }

    suspend fun importGalleryAudioArtUri(uri: Uri): String? = withContext(Dispatchers.IO) {
        GalleryStorage.importAudioArtUri(appContext, uri)
    }

    suspend fun createGalleryStoryFromUri(
        uri: Uri,
        draft: GalleryStoryEntity
    ): GalleryStoryEntity? = withContext(Dispatchers.IO) {
        val meta = GalleryStorage.importMediaUri(appContext, uri, targetDir = GalleryStorage.storiesDir(appContext))
            ?: return@withContext null
        val detectedVideoMs = if (meta.mediaType == GalleryMediaType.VIDEO.key) {
            meta.durationMs.takeIf { it > 0L } ?: GalleryStorage.probeMediaDurationMs(meta.localFilePath)
        } else {
            0L
        }
        val now = System.currentTimeMillis()
        val story = draft.copy(
            id = UUID.randomUUID().toString(),
            mediaId = null,
            mediaType = meta.mediaType,
            localFilePath = meta.localFilePath,
            thumbnailPath = meta.thumbnailPath.ifBlank {
                GalleryStorage.createThumbnailForStory(appContext, meta.localFilePath, meta.mediaType)
            },
            caption = draft.caption.trim(),
            videoDurationMs = detectedVideoMs,
            musicX = GalleryDomain.clampNormalizedPos(draft.musicX),
            musicY = GalleryDomain.clampNormalizedPos(draft.musicY),
            musicScale = GalleryDomain.clampStickerScale(draft.musicScale),
            captionX = GalleryDomain.clampNormalizedPos(draft.captionX),
            captionY = GalleryDomain.clampNormalizedPos(draft.captionY),
            captionScale = GalleryDomain.clampStickerScale(draft.captionScale),
            createdAt = now,
            expiresAt = now + GalleryDomain.STORY_TTL_MS
        )
        db.galleryDao().upsertStory(story)
        story
    }

    suspend fun createGalleryStoryFromMedia(
        media: GalleryMediaEntity,
        draft: GalleryStoryEntity
    ): GalleryStoryEntity? = withContext(Dispatchers.IO) {
        val storyPath = GalleryStorage.copyMediaForStory(appContext, media.localFilePath) ?: return@withContext null
        val thumbPath = GalleryStorage.createThumbnailForStory(appContext, storyPath, media.mediaType)
        val detectedVideoMs = if (media.mediaType == GalleryMediaType.VIDEO.key) {
            media.durationMs.takeIf { it > 0L } ?: GalleryStorage.probeMediaDurationMs(storyPath)
        } else {
            0L
        }
        val now = System.currentTimeMillis()
        val story = draft.copy(
            id = UUID.randomUUID().toString(),
            mediaId = media.id,
            mediaType = media.mediaType,
            localFilePath = storyPath,
            thumbnailPath = thumbPath.ifBlank {
                if (media.mediaType != GalleryMediaType.VIDEO.key) storyPath else ""
            },
            caption = draft.caption.trim(),
            videoDurationMs = detectedVideoMs,
            musicX = GalleryDomain.clampNormalizedPos(draft.musicX),
            musicY = GalleryDomain.clampNormalizedPos(draft.musicY),
            musicScale = GalleryDomain.clampStickerScale(draft.musicScale),
            captionX = GalleryDomain.clampNormalizedPos(draft.captionX),
            captionY = GalleryDomain.clampNormalizedPos(draft.captionY),
            captionScale = GalleryDomain.clampStickerScale(draft.captionScale),
            createdAt = now,
            expiresAt = now + GalleryDomain.STORY_TTL_MS
        )
        db.galleryDao().upsertStory(story)
        story
    }

    suspend fun backfillStoryThumbnail(story: GalleryStoryEntity) = withContext(Dispatchers.IO) {
        if (story.thumbnailPath.isNotBlank() && java.io.File(story.thumbnailPath).exists()) return@withContext
        val generated = GalleryStorage.createThumbnailForStory(appContext, story.localFilePath, story.mediaType)
        if (generated.isNotBlank()) {
            db.galleryDao().upsertStory(story.copy(thumbnailPath = generated))
            val highlightsUsing = db.galleryDao().getHighlightsByCoverStory(story.id)
            val now = System.currentTimeMillis()
            highlightsUsing.forEach { h ->
                db.galleryDao().upsertHighlight(h.copy(coverPath = generated, updatedAt = now))
            }
        }
    }

    suspend fun updateGalleryStory(story: GalleryStoryEntity): GalleryStoryEntity = withContext(Dispatchers.IO) {
        val normalized = story.copy(
            caption = story.caption.trim(),
            musicX = GalleryDomain.clampNormalizedPos(story.musicX),
            musicY = GalleryDomain.clampNormalizedPos(story.musicY),
            musicScale = GalleryDomain.clampStickerScale(story.musicScale),
            captionX = GalleryDomain.clampNormalizedPos(story.captionX),
            captionY = GalleryDomain.clampNormalizedPos(story.captionY),
            captionScale = GalleryDomain.clampStickerScale(story.captionScale)
        )
        db.galleryDao().upsertStory(normalized)
        normalized
    }

    suspend fun saveStoryToGallery(story: GalleryStoryEntity): GalleryMediaEntity? = withContext(Dispatchers.IO) {
        val meta = GalleryStorage.copyStoryToGalleryMedia(appContext, story) ?: return@withContext null
        val now = System.currentTimeMillis()
        val entity = GalleryMediaEntity(
            id = meta.id,
            title = meta.suggestedTitle,
            caption = story.caption.trim(),
            mediaType = meta.mediaType,
            localFilePath = meta.localFilePath,
            thumbnailPath = meta.thumbnailPath,
            mimeType = meta.mimeType,
            width = meta.width,
            height = meta.height,
            durationMs = meta.durationMs,
            fileSizeBytes = meta.fileSizeBytes,
            dateIso = meta.dateIso,
            timeMinutes = meta.timeMinutes,
            audioUri = story.audioUri,
            audioTitle = story.audioTitle,
            audioIsBuiltIn = story.audioIsBuiltIn,
            audioStartMs = story.audioStartMs,
            audioDurationMs = story.audioDurationMs,
            createdAt = now,
            updatedAt = now
        )
        db.galleryDao().upsertMedia(entity)
        entity
    }

    suspend fun deleteGalleryStory(storyId: String) = withContext(Dispatchers.IO) {
        val existing = db.galleryDao().getStoryById(storyId) ?: return@withContext
        val affectedHighlights = db.galleryDao().getHighlightsByCoverStory(storyId)
        db.galleryDao().deleteHighlightLinksForStory(storyId)
        db.galleryDao().deleteStoryById(storyId)

        // Repair any highlight whose cover pointed to this deleted story
        val now = System.currentTimeMillis()
        affectedHighlights.forEach { h ->
            repairHighlightCover(h, now)
        }

        GalleryStorage.deleteIfPrivate(appContext, existing.localFilePath)
        if (existing.thumbnailPath.isNotBlank() && existing.thumbnailPath != existing.localFilePath) {
            GalleryStorage.deleteIfPrivate(appContext, existing.thumbnailPath)
        }
        val audioPath = existing.audioUri
        if (!existing.audioIsBuiltIn && !audioPath.isNullOrBlank()) {
            val refs = db.galleryDao().countMediaUsingAudio(audioPath) +
                db.galleryDao().countStoriesUsingAudio(audioPath)
            if (refs == 0) {
                GalleryStorage.deleteIfPrivate(appContext, audioPath)
            }
        }
        if (existing.audioArtPath.isNotBlank() && db.galleryDao().countStoriesUsingAudioArt(existing.audioArtPath) == 0) {
            GalleryStorage.deleteIfPrivate(appContext, existing.audioArtPath)
        }
    }

    private suspend fun repairHighlightCover(highlight: GalleryHighlightEntity, now: Long) {
        val remaining = db.galleryDao().getHighlightItemsForHighlight(highlight.id)
        val replacement = remaining.firstNotNullOfOrNull { item ->
            db.galleryDao().getStoryById(item.storyId)
        }
        db.galleryDao().upsertHighlight(
            highlight.copy(
                coverStoryId = replacement?.id,
                coverPath = replacement?.thumbnailPath?.ifBlank { replacement.localFilePath }.orEmpty(),
                updatedAt = now
            )
        )
    }

    suspend fun saveGalleryHighlight(title: String, coverStory: GalleryStoryEntity?, existingId: String? = null): GalleryHighlightEntity {
        val now = System.currentTimeMillis()
        val id = existingId ?: UUID.randomUUID().toString()
        val existing = existingId?.let { db.galleryDao().getHighlightById(it) }
        val resolvedCoverPath = coverStory?.thumbnailPath?.ifBlank { coverStory.localFilePath }
            ?: existing?.coverPath.orEmpty()
        val entity = GalleryHighlightEntity(
            id = id,
            title = title.trim().ifBlank { "Highlight" },
            coverStoryId = coverStory?.id ?: existing?.coverStoryId,
            coverPath = resolvedCoverPath,
            createdAt = existing?.createdAt ?: now,
            updatedAt = now
        )
        db.galleryDao().upsertHighlight(entity)
        return entity
    }

    suspend fun addStoryToHighlight(highlightId: String, story: GalleryStoryEntity) {
        val now = System.currentTimeMillis()
        db.galleryDao().upsertHighlightItem(
            GalleryHighlightItemEntity(
                id = "${highlightId}_${story.id}",
                highlightId = highlightId,
                storyId = story.id,
                sortOrder = (now / 1000L).toInt(),
                addedAt = now
            )
        )
        val highlight = db.galleryDao().getHighlightById(highlightId)
        if (highlight != null && highlight.coverPath.isBlank()) {
            db.galleryDao().upsertHighlight(
                highlight.copy(
                    coverStoryId = story.id,
                    coverPath = story.thumbnailPath.ifBlank { story.localFilePath },
                    updatedAt = now
                )
            )
        }
    }

    suspend fun removeStoryFromHighlight(highlightId: String, storyId: String) {
        db.galleryDao().removeStoryFromHighlight(highlightId, storyId)
        val highlight = db.galleryDao().getHighlightById(highlightId)
        if (highlight != null && highlight.coverStoryId == storyId) {
            repairHighlightCover(highlight, System.currentTimeMillis())
        }
    }

    suspend fun deleteGalleryHighlight(highlightId: String) {
        db.galleryDao().deleteItemsForHighlight(highlightId)
        db.galleryDao().deleteHighlightById(highlightId)
    }

}

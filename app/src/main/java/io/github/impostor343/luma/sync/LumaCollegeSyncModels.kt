package io.github.impostor343.luma.sync

import io.github.impostor343.luma.BuildConfig
import io.github.impostor343.luma.data.db.*
import kotlinx.serialization.Serializable

/**
 * Full bidirectional sync payload containing all College-domain entities.
 * Field names match LumaBackupBundle verbatim so Luma backup JSON files import cleanly too!
 */
@Serializable
data class CollegeSyncBundle(
    val schemaVersion: Int = LumaCollegeSyncContract.SCHEMA_VERSION,
    val protocolVersion: Int = LumaCollegeSyncContract.PROTOCOL_VERSION,
    val sourceApp: String = LumaCollegeSyncContract.LUMA_COLLEGE_PACKAGE,
    val appVersion: String = BuildConfig.VERSION_NAME,
    val exportedAtMs: Long = System.currentTimeMillis(),
    val semesters: List<SemesterEntity> = emptyList(),
    val subjects: List<SubjectEntity> = emptyList(),
    val lectures: List<TimetableLectureEntity> = emptyList(),
    val attendanceRecords: List<AttendanceRecordEntity> = emptyList(),
    val attendanceHistory: List<AttendanceHistoryEntity> = emptyList(),
    val events: List<CalendarEventEntity> = emptyList(),
    val reminders: List<ReminderRuleEntity> = emptyList(),
    val resultSemesters: List<ResultSemesterEntity> = emptyList(),
    val resultSubjects: List<ResultSubjectEntity> = emptyList(),
    val internalMarks: List<InternalMarksEntity> = emptyList(),
    val subjectChapters: List<SubjectChapterEntity> = emptyList(),
    val chapterMaterials: List<ChapterMaterialEntity> = emptyList(),
    val subjectQuestions: List<SubjectQuestionEntity> = emptyList(),
    val revisionSessions: List<RevisionSessionEntity> = emptyList(),
    val examPlans: List<ExamPlanEntity> = emptyList(),
    val examPlanItems: List<ExamPlanItemEntity> = emptyList(),
    val predictedPapers: List<PredictedPaperEntity> = emptyList(),
    val actualExamPapers: List<ActualExamPaperEntity> = emptyList(),
    val actualExamQuestions: List<ActualExamQuestionEntity> = emptyList()
)

data class CollegeSyncMergeStats(
    val added: Int = 0,
    val updated: Int = 0,
    val skipped: Int = 0
) {
    operator fun plus(other: CollegeSyncMergeStats) = CollegeSyncMergeStats(
        added = added + other.added,
        updated = updated + other.updated,
        skipped = skipped + other.skipped
    )

    val totalChanged: Int get() = added + updated
}

data class LumaCollegeSyncResult(
    val ok: Boolean,
    val status: LumaCollegeConnectionStatus,
    val summary: String,
    val error: String = "",
    val stats: CollegeSyncMergeStats = CollegeSyncMergeStats(),
    val syncedAtMs: Long = System.currentTimeMillis()
)

data class LumaCollegeSyncOverviewState(
    val connectionStatus: LumaCollegeConnectionStatus = LumaCollegeConnectionStatus.NOT_INSTALLED,
    val isSyncing: Boolean = false,
    val lastSyncAt: String = "",
    val lastSummary: String = "",
    val lastError: String = "",
    val semesterCount: Int = 0,
    val subjectCount: Int = 0,
    val lectureCount: Int = 0
)

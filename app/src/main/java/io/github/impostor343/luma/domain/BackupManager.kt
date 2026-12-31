package io.github.impostor343.luma.domain

import androidx.room.withTransaction
import io.github.impostor343.luma.BuildConfig
import io.github.impostor343.luma.data.db.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.time.Instant

/**
 * College-only backup bundle. Uses `ignoreUnknownKeys = true` so full backups
 * exported from the main LUMA Calendar app restore all College tables cleanly.
 */
@Serializable
data class LumaBackupBundle(
    val schemaVersion: Int = 1,
    val exportedAtIso: String = Instant.now().toString(),
    val appVersion: String = BuildConfig.VERSION_NAME,
    val events: List<CalendarEventEntity> = emptyList(),
    val reminders: List<ReminderRuleEntity> = emptyList(),
    val semesters: List<SemesterEntity> = emptyList(),
    val subjects: List<SubjectEntity> = emptyList(),
    val lectures: List<TimetableLectureEntity> = emptyList(),
    val attendanceRecords: List<AttendanceRecordEntity> = emptyList(),
    val attendanceHistory: List<AttendanceHistoryEntity> = emptyList(),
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
    val examReviewQuestions: List<ExamReviewQuestionEntity> = emptyList(),
    val actualExamPapers: List<ActualExamPaperEntity> = emptyList(),
    val actualExamQuestions: List<ActualExamQuestionEntity> = emptyList()
)

data class DataIntegrityReport(
    val totalEvents: Int,
    val totalSemesters: Int,
    val totalLectures: Int,
    val totalAttendanceRecords: Int,
    val duplicateAttendanceIssues: Int,
    val orphanedLectureIssues: Int,
    val duplicateSubjectIssues: Int = 0,
    val orphanedResultIssues: Int = 0,
    val isHealthy: Boolean,
    val summary: String
)

class BackupManager(
    private val db: LumaDatabase,
    @Suppress("UNUSED_PARAMETER") private val coversDir: File? = null
) {

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    suspend fun exportJson(): String {
        val bundle = LumaBackupBundle(
            events = db.calendarEventDao().getAllSnapshot(),
            reminders = db.reminderRuleDao().getAllSnapshot(),
            semesters = db.collegeDao().getSemestersSnapshot(),
            subjects = db.collegeDao().getAllSubjectsSnapshot(),
            lectures = db.collegeDao().getAllLecturesSnapshot(),
            attendanceRecords = db.collegeDao().getAllAttendanceSnapshot(),
            attendanceHistory = db.collegeDao().getAllHistorySnapshot(),
            resultSemesters = db.resultsDao().getSemestersSnapshot(),
            resultSubjects = db.resultsDao().getSubjectsSnapshot(),
            internalMarks = db.resultsDao().getInternalSnapshot(),
            subjectChapters = db.studyVaultDao().getAllChaptersSnapshot(),
            chapterMaterials = db.studyVaultDao().getAllMaterialsSnapshot(),
            subjectQuestions = db.studyVaultDao().getAllQuestionsSnapshot(),
            revisionSessions = db.studyVaultDao().getAllRevisionSessionsSnapshot(),
            examPlans = db.examPlanDao().getAllPlansSnapshot(),
            examPlanItems = db.examPlanDao().getAllItemsSnapshot(),
            predictedPapers = db.examPaperDao().getAllPredictedPapersSnapshot(),
            examReviewQuestions = db.examPaperDao().getAllExamReviewQuestionsSnapshot(),
            actualExamPapers = db.actualExamPaperDao().getAllPapersSnapshot(),
            actualExamQuestions = db.actualExamPaperDao().getAllQuestionsSnapshot()
        )
        return json.encodeToString(bundle)
    }

    suspend fun restoreJson(rawJson: String): LumaBackupBundle {
        val bundle = json.decodeFromString<LumaBackupBundle>(rawJson)
        db.withTransaction {
            db.reminderRuleDao().clearAll()
            db.calendarEventDao().clearAll()
            db.collegeDao().clearHistory()
            db.collegeDao().clearAttendance()
            db.collegeDao().clearLectures()
            db.collegeDao().clearSubjects()
            db.collegeDao().clearSemesters()
            db.resultsDao().clearInternal()
            db.resultsDao().clearSubjects()
            db.resultsDao().clearSemesters()
            db.studyVaultDao().clearAllRevisionSessions()
            db.studyVaultDao().clearAllQuestions()
            db.studyVaultDao().clearAllMaterials()
            db.studyVaultDao().clearAllChapters()
            db.examPlanDao().clearAllItems()
            db.examPlanDao().clearAllPlans()
            db.examPaperDao().deleteAllPredictedPapers()
            db.examPaperDao().deleteAllExamReviewQuestions()
            db.actualExamPaperDao().deleteAllQuestions()
            db.actualExamPaperDao().deleteAllPapers()

            if (bundle.events.isNotEmpty()) db.calendarEventDao().upsertAll(bundle.events)
            if (bundle.reminders.isNotEmpty()) db.reminderRuleDao().upsertAll(bundle.reminders)
            if (bundle.semesters.isNotEmpty()) db.collegeDao().upsertSemesters(bundle.semesters)
            if (bundle.subjects.isNotEmpty()) db.collegeDao().upsertSubjects(bundle.subjects)
            if (bundle.lectures.isNotEmpty()) db.collegeDao().upsertLectures(bundle.lectures)
            if (bundle.attendanceRecords.isNotEmpty()) db.collegeDao().upsertAllAttendance(bundle.attendanceRecords)
            if (bundle.attendanceHistory.isNotEmpty()) db.collegeDao().insertAllHistory(bundle.attendanceHistory)
            if (bundle.resultSemesters.isNotEmpty()) db.resultsDao().upsertSemesters(bundle.resultSemesters)
            if (bundle.resultSubjects.isNotEmpty()) db.resultsDao().upsertSubjects(bundle.resultSubjects)
            if (bundle.internalMarks.isNotEmpty()) db.resultsDao().upsertInternals(bundle.internalMarks)
            if (bundle.subjectChapters.isNotEmpty()) db.studyVaultDao().upsertChapters(bundle.subjectChapters)
            if (bundle.chapterMaterials.isNotEmpty()) db.studyVaultDao().upsertMaterials(bundle.chapterMaterials)
            if (bundle.subjectQuestions.isNotEmpty()) db.studyVaultDao().upsertQuestions(bundle.subjectQuestions)
            if (bundle.revisionSessions.isNotEmpty()) db.studyVaultDao().upsertRevisionSessions(bundle.revisionSessions)
            if (bundle.examPlans.isNotEmpty()) db.examPlanDao().upsertPlans(bundle.examPlans)
            if (bundle.examPlanItems.isNotEmpty()) db.examPlanDao().upsertItems(bundle.examPlanItems)
            if (bundle.predictedPapers.isNotEmpty()) db.examPaperDao().upsertPredictedPapers(bundle.predictedPapers)
            if (bundle.examReviewQuestions.isNotEmpty()) db.examPaperDao().upsertExamReviewQuestions(bundle.examReviewQuestions)
            if (bundle.actualExamPapers.isNotEmpty()) db.actualExamPaperDao().upsertPapers(bundle.actualExamPapers)
            if (bundle.actualExamQuestions.isNotEmpty()) db.actualExamPaperDao().upsertQuestions(bundle.actualExamQuestions)
        }
        return bundle
    }

    suspend fun runIntegrityCheck(): DataIntegrityReport {
        val events = db.calendarEventDao().getAllSnapshot()
        val semesters = db.collegeDao().getSemestersSnapshot()
        val subjects = db.collegeDao().getAllSubjectsSnapshot()
        val lectures = db.collegeDao().getAllLecturesSnapshot()
        val attendance = db.collegeDao().getAllAttendanceSnapshot()
        val resultSems = db.resultsDao().getSemestersSnapshot()
        val resultSubs = db.resultsDao().getSubjectsSnapshot()

        val subjectIds = subjects.mapTo(mutableSetOf()) { it.id }
        val lectureIds = lectures.mapTo(mutableSetOf()) { it.id }
        val resultSemIds = resultSems.mapTo(mutableSetOf()) { it.id }

        val duplicateAtt = attendance
            .groupBy { Triple(it.semesterId, it.lectureId, it.dateIso) }
            .count { it.value.size > 1 }
        val orphanedLectures = lectures.count { it.subjectId !in subjectIds }
        val orphanedAtt = attendance.count { it.lectureId !in lectureIds }
        val dupSubjects = subjects
            .groupBy { it.semesterId to it.name.trim().lowercase() }
            .count { it.value.size > 1 }
        val orphanedResults = resultSubs.count { it.resultSemesterId !in resultSemIds }

        val healthy = duplicateAtt == 0 && orphanedLectures == 0 && orphanedAtt == 0 && orphanedResults == 0
        val summary = buildString {
            append("${semesters.size} semesters, ${subjects.size} subjects, ${lectures.size} lectures, ")
            append("${attendance.size} attendance logs, ${events.size} events.")
            if (duplicateAtt > 0) append(" Duplicate attendance slots: $duplicateAtt.")
            if (orphanedLectures > 0) append(" Orphaned lectures: $orphanedLectures.")
            if (orphanedAtt > 0) append(" Orphaned attendance logs: $orphanedAtt.")
            if (dupSubjects > 0) append(" Similar subject names: $dupSubjects.")
            if (orphanedResults > 0) append(" Orphaned result rows: $orphanedResults.")
        }

        return DataIntegrityReport(
            totalEvents = events.size,
            totalSemesters = semesters.size,
            totalLectures = lectures.size,
            totalAttendanceRecords = attendance.size,
            duplicateAttendanceIssues = duplicateAtt,
            orphanedLectureIssues = orphanedLectures,
            duplicateSubjectIssues = dupSubjects,
            orphanedResultIssues = orphanedResults,
            isHealthy = healthy,
            summary = summary
        )
    }
}

package io.github.impostor343.luma.sync

import androidx.room.withTransaction
import io.github.impostor343.luma.data.db.LumaDatabase
import io.github.impostor343.luma.data.model.EventCategory
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Bidirectional merge & JSON import/export engine for Luma <-> Luma College.
 * Accepts both CollegeSyncBundle JSON AND full LumaBackupBundle JSON seamlessly.
 */
class LumaCollegeSyncEngine(private val db: LumaDatabase) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    private val compactJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    suspend fun buildSnapshot(sinceUpdatedAt: Long = 0L): CollegeSyncBundle {
        val collegeEvents = db.calendarEventDao().getAllSnapshot().filter { evt ->
            EventCategory.fromNameOrDefault(evt.category).isCollegeRelated &&
                (sinceUpdatedAt <= 0L || evt.updatedAt >= sinceUpdatedAt)
        }
        val collegeEventIds = collegeEvents.mapTo(mutableSetOf()) { it.id }
        val reminders = db.reminderRuleDao().getAllSnapshot().filter { it.eventId in collegeEventIds }

        val attendance = db.collegeDao().getAllAttendanceSnapshot().filter {
            sinceUpdatedAt <= 0L || it.updatedAt >= sinceUpdatedAt
        }
        val chapters = db.studyVaultDao().getAllChaptersSnapshot().filter {
            sinceUpdatedAt <= 0L || it.updatedAt >= sinceUpdatedAt
        }
        val questions = db.studyVaultDao().getAllQuestionsSnapshot().filter {
            sinceUpdatedAt <= 0L || it.updatedAt >= sinceUpdatedAt
        }
        val examPlans = db.examPlanDao().getAllPlansSnapshot().filter {
            sinceUpdatedAt <= 0L || it.updatedAt >= sinceUpdatedAt
        }
        val examPlanItems = db.examPlanDao().getAllItemsSnapshot().filter {
            sinceUpdatedAt <= 0L || it.updatedAt >= sinceUpdatedAt
        }
        val predicted = db.examPaperDao().getAllPredictedPapersSnapshot().filter {
            sinceUpdatedAt <= 0L || it.updatedAt >= sinceUpdatedAt
        }
        val actualPapers = db.actualExamPaperDao().getAllPapersSnapshot().filter {
            sinceUpdatedAt <= 0L || it.updatedAt >= sinceUpdatedAt
        }
        val actualQuestions = db.actualExamPaperDao().getAllQuestionsSnapshot().filter {
            sinceUpdatedAt <= 0L || it.updatedAt >= sinceUpdatedAt
        }
        val resultSems = db.resultsDao().getSemestersSnapshot().filter {
            sinceUpdatedAt <= 0L || it.updatedAt >= sinceUpdatedAt
        }

        return CollegeSyncBundle(
            semesters = db.collegeDao().getSemestersSnapshot(),
            subjects = db.collegeDao().getAllSubjectsSnapshot(),
            lectures = db.collegeDao().getAllLecturesSnapshot(),
            attendanceRecords = attendance,
            attendanceHistory = db.collegeDao().getAllHistorySnapshot(),
            events = collegeEvents,
            reminders = reminders,
            resultSemesters = resultSems,
            resultSubjects = db.resultsDao().getSubjectsSnapshot(),
            internalMarks = db.resultsDao().getInternalSnapshot(),
            subjectChapters = chapters,
            chapterMaterials = db.studyVaultDao().getAllMaterialsSnapshot(),
            subjectQuestions = questions,
            revisionSessions = db.studyVaultDao().getAllRevisionSessionsSnapshot(),
            examPlans = examPlans,
            examPlanItems = examPlanItems,
            predictedPapers = predicted,
            actualExamPapers = actualPapers,
            actualExamQuestions = actualQuestions
        )
    }

    suspend fun exportJson(pretty: Boolean = true, sinceUpdatedAt: Long = 0L): String {
        val bundle = buildSnapshot(sinceUpdatedAt)
        return if (pretty) json.encodeToString(bundle) else compactJson.encodeToString(bundle)
    }

    suspend fun importAndMergeJson(rawJson: String): CollegeSyncMergeStats {
        val bundle = compactJson.decodeFromString<CollegeSyncBundle>(rawJson)
        return mergeBundle(bundle)
    }

    suspend fun mergeBundle(incoming: CollegeSyncBundle): CollegeSyncMergeStats {
        var added = 0
        var updated = 0
        var skipped = 0

        db.withTransaction {
            // Semesters: preserve local active flag if already set
            val existingSemesters = db.collegeDao().getSemestersSnapshot().associateBy { it.id }
            val hasLocalActive = existingSemesters.values.any { it.isActive }
            incoming.semesters.forEachIndexed { idx, sem ->
                val cur = existingSemesters[sem.id]
                if (cur == null) {
                    val makeActive = if (hasLocalActive) false else (sem.isActive || idx == 0)
                    db.collegeDao().upsertSemester(sem.copy(isActive = makeActive))
                    added++
                } else if (cur != sem) {
                    db.collegeDao().upsertSemester(sem.copy(isActive = cur.isActive))
                    updated++
                } else {
                    skipped++
                }
            }

            // Subjects
            val existingSubjects = db.collegeDao().getAllSubjectsSnapshot().associateBy { it.id }
            incoming.subjects.forEach { sub ->
                val cur = existingSubjects[sub.id]
                if (cur == null) {
                    db.collegeDao().upsertSubject(sub)
                    added++
                } else if (cur != sub) {
                    db.collegeDao().upsertSubject(sub)
                    updated++
                } else skipped++
            }

            // Timetable lectures
            val existingLectures = db.collegeDao().getAllLecturesSnapshot().associateBy { it.id }
            incoming.lectures.forEach { lec ->
                val cur = existingLectures[lec.id]
                if (cur == null) {
                    db.collegeDao().upsertLecture(lec)
                    added++
                } else if (cur != lec) {
                    db.collegeDao().upsertLecture(lec)
                    updated++
                } else skipped++
            }

            // Attendance records (LWW by updatedAt)
            val existingAtt = db.collegeDao().getAllAttendanceSnapshot().associateBy { it.id }
            incoming.attendanceRecords.forEach { rec ->
                val cur = existingAtt[rec.id]
                when {
                    cur == null -> {
                        db.collegeDao().upsertAttendance(rec)
                        added++
                    }
                    rec.updatedAt > cur.updatedAt -> {
                        db.collegeDao().upsertAttendance(rec)
                        updated++
                    }
                    else -> skipped++
                }
            }

            // Attendance history (append-only by id)
            val existingHistIds = db.collegeDao().getAllHistorySnapshot().mapTo(mutableSetOf()) { it.id }
            val newHist = incoming.attendanceHistory.filter { it.id !in existingHistIds }
            if (newHist.isNotEmpty()) {
                db.collegeDao().insertAllHistory(newHist)
                added += newHist.size
            }

            // College Calendar events (LWW by updatedAt)
            val existingEvents = db.calendarEventDao().getAllSnapshot().associateBy { it.id }
            val collegeIncoming = incoming.events.filter {
                EventCategory.fromNameOrDefault(it.category).isCollegeRelated
            }
            collegeIncoming.forEach { evt ->
                val cur = existingEvents[evt.id]
                when {
                    cur == null -> {
                        db.calendarEventDao().upsert(evt)
                        added++
                    }
                    evt.updatedAt > cur.updatedAt -> {
                        db.calendarEventDao().upsert(evt)
                        updated++
                    }
                    else -> skipped++
                }
            }

            // Reminders for college events
            val validEventIds = db.calendarEventDao().getAllSnapshot().mapTo(mutableSetOf()) { it.id }
            val existingRemIds = db.reminderRuleDao().getAllSnapshot().mapTo(mutableSetOf()) { it.id }
            incoming.reminders.filter { it.eventId in validEventIds }.forEach { rem ->
                if (rem.id !in existingRemIds) {
                    db.reminderRuleDao().upsert(rem)
                    added++
                } else {
                    skipped++
                }
            }

            // Results (Semesters, Subjects, Internals)
            val existingResSems = db.resultsDao().getSemestersSnapshot().associateBy { it.id }
            incoming.resultSemesters.forEach { rs ->
                val cur = existingResSems[rs.id]
                if (cur == null) {
                    db.resultsDao().upsertSemester(rs); added++
                } else if (rs.updatedAt >= cur.updatedAt && rs != cur) {
                    db.resultsDao().upsertSemester(rs); updated++
                } else skipped++
            }
            val existingResSubs = db.resultsDao().getSubjectsSnapshot().associateBy { it.id }
            incoming.resultSubjects.forEach { rsub ->
                val cur = existingResSubs[rsub.id]
                if (cur == null) {
                    db.resultsDao().upsertSubject(rsub); added++
                } else if (cur != rsub) {
                    db.resultsDao().upsertSubject(rsub); updated++
                } else skipped++
            }
            val existingInternals = db.resultsDao().getInternalSnapshot().associateBy { it.id }
            incoming.internalMarks.forEach { m ->
                val cur = existingInternals[m.id]
                if (cur == null) {
                    db.resultsDao().upsertInternal(m); added++
                } else if (cur != m) {
                    db.resultsDao().upsertInternal(m); updated++
                } else skipped++
            }

            // Study Vault (Chapters, Materials, Questions, Revision Sessions)
            val existingCh = db.studyVaultDao().getAllChaptersSnapshot().associateBy { it.id }
            incoming.subjectChapters.forEach { ch ->
                val cur = existingCh[ch.id]
                when {
                    cur == null -> { db.studyVaultDao().upsertChapter(ch); added++ }
                    ch.updatedAt > cur.updatedAt -> { db.studyVaultDao().upsertChapter(ch); updated++ }
                    else -> skipped++
                }
            }
            val existingMat = db.studyVaultDao().getAllMaterialsSnapshot().associateBy { it.id }
            incoming.chapterMaterials.forEach { mat ->
                val cur = existingMat[mat.id]
                if (cur == null) { db.studyVaultDao().upsertMaterial(mat); added++ }
                else if (cur != mat) { db.studyVaultDao().upsertMaterial(mat); updated++ }
                else skipped++
            }
            val existingQ = db.studyVaultDao().getAllQuestionsSnapshot().associateBy { it.id }
            incoming.subjectQuestions.forEach { q ->
                val cur = existingQ[q.id]
                when {
                    cur == null -> { db.studyVaultDao().upsertQuestion(q); added++ }
                    q.updatedAt > cur.updatedAt -> { db.studyVaultDao().upsertQuestion(q); updated++ }
                    else -> skipped++
                }
            }
            val existingRevIds = db.studyVaultDao().getAllRevisionSessionsSnapshot().mapTo(mutableSetOf()) { it.id }
            incoming.revisionSessions.filter { it.id !in existingRevIds }.forEach {
                db.studyVaultDao().upsertRevisionSession(it); added++
            }

            // Exam Plans & Items
            val existingPlans = db.examPlanDao().getAllPlansSnapshot().associateBy { it.id }
            incoming.examPlans.forEach { p ->
                val cur = existingPlans[p.id]
                when {
                    cur == null -> { db.examPlanDao().upsertPlan(p); added++ }
                    p.updatedAt > cur.updatedAt -> { db.examPlanDao().upsertPlan(p); updated++ }
                    else -> skipped++
                }
            }
            val existingItems = db.examPlanDao().getAllItemsSnapshot().associateBy { it.id }
            incoming.examPlanItems.forEach { item ->
                val cur = existingItems[item.id]
                when {
                    cur == null -> { db.examPlanDao().upsertItem(item); added++ }
                    item.updatedAt > cur.updatedAt -> { db.examPlanDao().upsertItem(item); updated++ }
                    else -> skipped++
                }
            }

            // Predicted & Actual Exam Papers
            val existingPred = db.examPaperDao().getAllPredictedPapersSnapshot().associateBy { it.id }
            incoming.predictedPapers.forEach { p ->
                val cur = existingPred[p.id]
                when {
                    cur == null -> { db.examPaperDao().upsertPredictedPaper(p); added++ }
                    p.updatedAt > cur.updatedAt -> { db.examPaperDao().upsertPredictedPaper(p); updated++ }
                    else -> skipped++
                }
            }
            val existingActual = db.actualExamPaperDao().getAllPapersSnapshot().associateBy { it.id }
            incoming.actualExamPapers.forEach { p ->
                val cur = existingActual[p.id]
                when {
                    cur == null -> { db.actualExamPaperDao().upsertPaper(p); added++ }
                    p.updatedAt > cur.updatedAt -> { db.actualExamPaperDao().upsertPaper(p); updated++ }
                    else -> skipped++
                }
            }
            val existingActualQ = db.actualExamPaperDao().getAllQuestionsSnapshot().associateBy { it.id }
            incoming.actualExamQuestions.forEach { q ->
                val cur = existingActualQ[q.id]
                when {
                    cur == null -> { db.actualExamPaperDao().upsertQuestion(q); added++ }
                    q.updatedAt > cur.updatedAt -> { db.actualExamPaperDao().upsertQuestion(q); updated++ }
                    else -> skipped++
                }
            }
        }

        return CollegeSyncMergeStats(added = added, updated = updated, skipped = skipped)
    }
}

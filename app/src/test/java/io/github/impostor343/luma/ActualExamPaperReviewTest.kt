package io.github.impostor343.luma

import io.github.impostor343.luma.data.db.ActualExamPaperEntity
import io.github.impostor343.luma.data.db.ActualExamQuestionEntity
import io.github.impostor343.luma.data.db.PredictedPaperEntity
import io.github.impostor343.luma.data.db.SemesterEntity
import io.github.impostor343.luma.data.db.SubjectChapterEntity
import io.github.impostor343.luma.data.db.SubjectEntity
import io.github.impostor343.luma.data.db.SubjectQuestionEntity
import io.github.impostor343.luma.domain.ActualExamPaperAiImporter
import io.github.impostor343.luma.domain.ActualExamPaperAnalytics
import io.github.impostor343.luma.domain.ActualExamPaperSnapshotFactory
import io.github.impostor343.luma.domain.ActualPaperReviewStatus
import io.github.impostor343.luma.domain.LumaBackupBundle
import io.github.impostor343.luma.domain.QuestionCorrectness
import io.github.impostor343.luma.domain.SemesterIsolationEngine
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActualExamPaperReviewTest {

    private val sem1 = SemesterEntity(id = "sem_1", name = "Semester 1", startDateIso = "2026-07-01", endDateIso = "2026-12-15", isActive = true)
    private val sem2 = SemesterEntity(id = "sem_2", name = "Semester 2", startDateIso = "2027-01-05", endDateIso = "2027-05-30", isActive = false)
    private val allSemesters = listOf(sem1, sem2)

    private val sub1A = SubjectEntity(id = "sub_s1_cn", semesterId = "sem_1", name = "Computer Networks")
    private val sub1B = SubjectEntity(id = "sub_s1_os", semesterId = "sem_1", name = "Operating Systems")
    private val sub2A = SubjectEntity(id = "sub_s2_ai", semesterId = "sem_2", name = "Artificial Intelligence")
    private val sub2B = SubjectEntity(id = "sub_s2_db", semesterId = "sem_2", name = "Database Systems")
    private val allSubjects = listOf(sub1A, sub1B, sub2A, sub2B)

    private val ch1 = SubjectChapterEntity(id = "ch_1", subjectId = "sub_s1_cn", chapterNumber = 1, title = "OSI Model")
    private val ch2 = SubjectChapterEntity(id = "ch_2", subjectId = "sub_s2_ai", chapterNumber = 1, title = "Search")
    private val allChapters = listOf(ch1, ch2)

    private val qbSem1Q1 = SubjectQuestionEntity(
        id = "qb_s1_1",
        subjectId = "sub_s1_cn",
        chapterId = "ch_1",
        question = "Explain TCP 3-way handshake with state diagram.",
        answer = "SYN -> SYN-ACK -> ACK",
        priority = "High",
        marks = "7 Marks",
        co = "CO2"
    )
    private val qbSem1Q2 = SubjectQuestionEntity(
        id = "qb_s1_2",
        subjectId = "sub_s1_cn",
        chapterId = "ch_1",
        question = "Differentiate OSI and TCP/IP models.",
        answer = "7 layers vs 4 layers",
        priority = "Medium",
        marks = "5 Marks",
        co = "CO1"
    )
    private val qbSem2Q1 = SubjectQuestionEntity(
        id = "qb_s2_1",
        subjectId = "sub_s2_ai",
        chapterId = "ch_2",
        question = "Explain A* heuristic search admissibility.",
        answer = "h(n) <= h*(n)",
        priority = "High",
        marks = "7 Marks",
        co = "CO1"
    )
    private val allBankQuestions = listOf(qbSem1Q1, qbSem1Q2, qbSem2Q1)

    // Scenario 1 & 2: Semester 1 exposes ONLY Semester 1 subjects (never Semester 2)
    @Test
    fun semester1_strictlyIsolatesSubjectsAndQuestions() {
        val sem1Subs = SemesterIsolationEngine.subjectsForSemester("sem_1", allSubjects)
        assertEquals(listOf("Computer Networks", "Operating Systems"), sem1Subs.map { it.name })
        assertFalse(sem1Subs.any { it.semesterId == "sem_2" })

        val sem1CnQs = SemesterIsolationEngine.questionsForSubjectInSemester("sem_1", "sub_s1_cn", allSubjects, allBankQuestions)
        assertEquals(2, sem1CnQs.size)
        assertTrue(sem1CnQs.all { it.subjectId == "sub_s1_cn" })

        // Requesting Semester 2 subject under Semester 1 MUST return empty
        val crossLeak = SemesterIsolationEngine.questionsForSubjectInSemester("sem_1", "sub_s2_ai", allSubjects, allBankQuestions)
        assertTrue(crossLeak.isEmpty())
    }

    // Scenario 3 & 13: Add questions from Q-Bank -> immutable snapshot & paper-local ordering
    @Test
    fun questionBankSnapshot_preservesOriginalTextWhenBankLaterEdited() {
        val snap1 = ActualExamPaperSnapshotFactory.fromQuestionBank(
            paperId = "aep_1",
            source = qbSem1Q1,
            chaptersById = mapOf(ch1.id to ch1),
            questionNumber = "Q1",
            sortOrder = 0
        )
        val snap2 = ActualExamPaperSnapshotFactory.fromQuestionBank(
            paperId = "aep_1",
            source = qbSem1Q2,
            chaptersById = mapOf(ch1.id to ch1),
            questionNumber = "Q2",
            sortOrder = 1
        )

        // Simulate editing the original Q-Bank entry later
        val editedBank = qbSem1Q1.copy(question = "COMPLETELY REWRITTEN BANK QUESTION", marks = "3 Marks")
        assertEquals("Explain TCP 3-way handshake with state diagram.", snap1.questionText)
        assertEquals(7.0, snap1.maxMarks, 0.001)
        assertNotEquals(editedBank.question, snap1.questionText)

        // Paper-local reordering doesn't mutate source QB list order
        val reorderedPaper = listOf(snap2.copy(sortOrder = 0), snap1.copy(sortOrder = 1))
        assertEquals("qb_s1_2", reorderedPaper[0].sourceQuestionBankId)
        assertEquals("qb_s1_1", allBankQuestions[0].id)
    }

    // Scenario 4: Manually add brand-new question not in Question Bank
    @Test
    fun manualQuestion_notLinkedToQuestionBank_validatesCleanly() {
        val paper = ActualExamPaperEntity(
            id = "aep_manual",
            semesterId = "sem_1",
            subjectId = "sub_s1_cn",
            title = "CN Mid-Sem 1",
            examDateIso = "2026-10-12",
            totalMarks = 15.0
        )
        val manualQ = ActualExamQuestionEntity(
            id = "aeq_manual_1",
            paperId = paper.id,
            sourceQuestionBankId = null,
            questionNumber = "Q1",
            questionText = "Calculate CRC remainder for 1101011011 using generator x^4 + x + 1.",
            maxMarks = 5.0
        )
        val result = SemesterIsolationEngine.validateActualExamPaper(
            paper = paper,
            questions = listOf(manualQ),
            existingPaper = null,
            semesters = allSemesters,
            allSubjects = allSubjects,
            allBankQuestions = allBankQuestions
        )
        assertTrue(result.isSuccess)
        assertNull(manualQ.sourceQuestionBankId)
    }

    // Scenario 5: AI Import structured JSON with sections -> questions -> subquestions & verbatim wording
    @Test
    fun aiImportJson_preservesVerbatimHierarchyMarksAndFlagsUnclearItems() {
        val json = """
            ```json
            {
              "examName": "Mid-Sem Examination — Computer Networks",
              "suggestedSubject": "Computer Networks",
              "examType": "Mid-Sem",
              "examDate": "2026-10-15",
              "totalMarks": 30,
              "durationMinutes": 90,
              "instructions": "Attempt any two from each section.",
              "sections": [
                {
                  "title": "Section A",
                  "questions": [
                    {
                      "number": "Q1",
                      "marks": 10,
                      "subquestions": [
                        {
                          "label": "A",
                          "questionText": "Explain sliding window protocol verbatim with example.",
                          "marks": 5,
                          "questionType": "Medium"
                        },
                        {
                          "label": "B",
                          "questionText": "Compare Go-Back-N and Selective Repeat ARQ.",
                          "marks": 5,
                          "questionType": "Medium"
                        }
                      ]
                    },
                    {
                      "number": "Q2",
                      "marks": 0,
                      "questionText": "Blurry scanned question on BGP routing.",
                      "needsCorrection": true,
                      "correctionNote": "Marks unreadable on scan"
                    }
                  ]
                }
              ]
            }
            ```
        """.trimIndent()

        val res = ActualExamPaperAiImporter.parse(json, paperId = "aep_ai_1")
        assertTrue(res.isSuccess)
        val preview = res.getOrThrow()
        assertEquals("Mid-Sem Examination — Computer Networks", preview.title)
        assertEquals("Computer Networks", preview.suggestedSubject)
        assertEquals(3, preview.questions.size)

        val q1a = preview.questions[0]
        val q1b = preview.questions[1]
        val q2 = preview.questions[2]

        assertEquals("Section A", q1a.sectionTitle)
        assertEquals("Q1", q1a.parentQuestionNumber)
        assertEquals("A", q1a.subQuestionLabel)
        assertEquals("Q1 (A)", ActualExamPaperAnalytics.displayNumber(q1a))
        assertEquals("Explain sliding window protocol verbatim with example.", q1a.questionText)
        assertEquals(5.0, q1a.maxMarks, 0.001)
        assertFalse(q1a.needsCorrectionFlag)
        assertNull(q1a.sourceQuestionBankId) // Never auto-linked to Q-Bank!

        assertEquals("Q1 (B)", ActualExamPaperAnalytics.displayNumber(q1b))
        assertEquals(5.0, q1b.maxMarks, 0.001)

        assertTrue(q2.needsCorrectionFlag)
        assertEquals(1, preview.flaggedCount)
        assertTrue(preview.warnings.isNotEmpty())
    }

    // Scenario 6: AI Import plain-text Q1 (10 Marks) / A. (5 Marks) / B. (5 Marks) & parent/sub consistency check
    @Test
    fun aiImportPlainText_parsesSubquestionHierarchyAndDetectsMarksMismatch() {
        val rawText = """
            Section A
            Q1 (10 Marks)
            A. Explain topic X (5 Marks)
            B. Explain topic Y (4 Marks)
            Q2. Derive Shannon capacity theorem (7 Marks)
        """.trimIndent()

        val res = ActualExamPaperAiImporter.parse(rawText, paperId = "aep_txt_1")
        assertTrue(res.isSuccess)
        val preview = res.getOrThrow()
        assertEquals(3, preview.questions.size)
        assertEquals("Q1 (A)", ActualExamPaperAnalytics.displayNumber(preview.questions[0]))
        assertEquals("Explain topic X", preview.questions[0].questionText)
        assertEquals(5.0, preview.questions[0].maxMarks, 0.001)
        assertEquals("Q1 (B)", ActualExamPaperAnalytics.displayNumber(preview.questions[1]))
        assertEquals(4.0, preview.questions[1].maxMarks, 0.001)
        assertEquals("Q2", preview.questions[2].questionNumber)
        assertEquals(7.0, preview.questions[2].maxMarks, 0.001)

        // Parent Q1 declared 10M while A(5) + B(4) = 9M -> must emit consistency warning!
        assertTrue(preview.warnings.any { it.contains("Q1") && it.contains("10") && it.contains("9") })
    }

    // Scenario 7 & 8: Partial review saves & unreviewed questions NEVER treated as zero in percentage
    @Test
    fun partialReview_excludesUnreviewedQuestionsFromPercentageCalculation() {
        val paper = ActualExamPaperEntity(
            id = "aep_partial",
            semesterId = "sem_1",
            subjectId = "sub_s1_cn",
            title = "CN Partial Review",
            examDateIso = "2026-10-18",
            totalMarks = 20.0
        )
        val qs = listOf(
            ActualExamQuestionEntity(
                id = "q1", paperId = paper.id, sortOrder = 0, questionNumber = "Q1",
                questionText = "Question 1", maxMarks = 10.0,
                isReviewed = true, attempted = true, marksObtained = 8.0,
                correctness = QuestionCorrectness.CORRECT.code
            ),
            ActualExamQuestionEntity(
                id = "q2", paperId = paper.id, sortOrder = 1, questionNumber = "Q2",
                questionText = "Question 2", maxMarks = 10.0,
                isReviewed = false, attempted = true, marksObtained = null
            )
        )

        val metrics = ActualExamPaperAnalytics.compute(paper, qs)
        assertEquals(ActualPaperReviewStatus.IN_PROGRESS, metrics.reviewStatus)
        assertEquals(1, metrics.reviewedCount)
        assertEquals(1, metrics.unreviewedCount)
        assertFalse(metrics.isFullyGraded)
        // Final percentage MUST be null while unreviewed questions remain!
        assertNull(metrics.finalPercentage)
        // Evaluated percentage MUST be 8/10 = 80%, NEVER 8/20 = 40%!
        assertNotNull(metrics.evaluatedPercentage)
        assertEquals(80.0, metrics.evaluatedPercentage!!, 0.01)
    }

    // Scenario 9 & 10: Complete review & overall reflection computes exact final percentage (incl. not attempted = 0)
    @Test
    fun completeReview_calculatesExactFinalMarksAndPercentage() {
        val paper = ActualExamPaperEntity(
            id = "aep_done",
            semesterId = "sem_1",
            subjectId = "sub_s1_cn",
            title = "CN Mid-Sem Complete",
            examDateIso = "2026-10-20",
            totalMarks = 20.0,
            overallReviewed = true,
            overallExperience = "Balanced paper, ran short on last subquestion."
        )
        val qs = listOf(
            ActualExamQuestionEntity(
                id = "q1", paperId = paper.id, sortOrder = 0, questionNumber = "Q1",
                questionText = "Q1", maxMarks = 10.0,
                isReviewed = true, attempted = true, marksObtained = 9.0,
                correctness = QuestionCorrectness.CORRECT.code
            ),
            ActualExamQuestionEntity(
                id = "q2", paperId = paper.id, sortOrder = 1, questionNumber = "Q2",
                questionText = "Q2", maxMarks = 5.0,
                isReviewed = true, attempted = true, marksObtained = 3.0,
                correctness = QuestionCorrectness.PARTIAL.code
            ),
            ActualExamQuestionEntity(
                id = "q3", paperId = paper.id, sortOrder = 2, questionNumber = "Q3",
                questionText = "Q3", maxMarks = 5.0,
                isReviewed = true, attempted = false, marksObtained = 0.0
            )
        )

        val metrics = ActualExamPaperAnalytics.compute(paper, qs)
        assertEquals(ActualPaperReviewStatus.COMPLETED, metrics.reviewStatus)
        assertTrue(metrics.isFullyGraded)
        assertEquals(12.0, metrics.evaluatedObtainedMarks, 0.001)
        assertEquals(20.0, metrics.evaluatedMaxMarks, 0.001)
        assertEquals(60.0, metrics.finalPercentage!!, 0.01)
        assertEquals(2, metrics.attemptedCount)
        assertEquals(1, metrics.notAttemptedCount)
        assertEquals(1, metrics.correctCount)
        assertEquals(1, metrics.partialCount)
        assertEquals(0, metrics.unreviewedCount)
    }

    // Scenario 11 & 12: Cross-semester subjects, cross-semester QB questions, over-max marks, and semester mutation are all blocked
    @Test
    fun validator_blocksCrossSemesterSubjectQuestionsOverMaxMarksAndSemesterChange() {
        // 1. Cross-semester subject (Sem 2 paper pointing at Sem 1 subject)
        val badSubjectPaper = ActualExamPaperEntity(
            id = "aep_bad_1", semesterId = "sem_2", subjectId = "sub_s1_cn",
            title = "Bad Sem Paper", examDateIso = "2026-10-20"
        )
        assertTrue(
            SemesterIsolationEngine.validateActualExamPaper(
                badSubjectPaper, emptyList(), null, allSemesters, allSubjects, allBankQuestions
            ).isFailure
        )

        // 2. Cross-semester Q-Bank item inside Sem 2 paper
        val sem2Paper = ActualExamPaperEntity(
            id = "aep_sem2", semesterId = "sem_2", subjectId = "sub_s2_ai",
            title = "AI Mid-Sem", examDateIso = "2026-10-21"
        )
        val stolenSem1Q = ActualExamQuestionEntity(
            id = "aeq_stolen", paperId = sem2Paper.id, sourceQuestionBankId = "qb_s1_1",
            questionNumber = "Q1", questionText = "TCP handshake", maxMarks = 7.0
        )
        assertTrue(
            SemesterIsolationEngine.validateActualExamPaper(
                sem2Paper, listOf(stolenSem1Q), null, allSemesters, allSubjects, allBankQuestions
            ).isFailure
        )

        // 3. Marks obtained exceeding max marks
        val overMaxQ = ActualExamQuestionEntity(
            id = "aeq_over", paperId = sem2Paper.id, questionNumber = "Q1",
            questionText = "A* search", maxMarks = 5.0, isReviewed = true, marksObtained = 6.0
        )
        assertTrue(
            SemesterIsolationEngine.validateActualExamPaper(
                sem2Paper, listOf(overMaxQ), null, allSemesters, allSubjects, allBankQuestions
            ).isFailure
        )

        // 4. Attempting to mutate an existing paper's semester
        val mutatedSemPaper = sem2Paper.copy(semesterId = "sem_1", subjectId = "sub_s1_cn")
        assertTrue(
            SemesterIsolationEngine.validateActualExamPaper(
                mutatedSemPaper, emptyList(), existingPaper = sem2Paper,
                allSemesters, allSubjects, allBankQuestions
            ).isFailure
        )
    }

    // Scenario 14: Opt-in Q-Bank export helper creates an independent Question Bank copy only when explicitly invoked
    @Test
    fun explicitOptInQuestionBankExport_createsCleanCopyWithoutTouchingPaper() {
        val actualQ = ActualExamQuestionEntity(
            id = "aeq_new_1", paperId = "aep_1", questionNumber = "Q4",
            questionText = "Explain Bellman-Ford distance vector routing.",
            maxMarks = 7.0, topicOrUnit = "Routing", difficulty = "Hard"
        )
        val bankCopy = ActualExamPaperSnapshotFactory.toQuestionBankEntity("sub_s1_cn", actualQ)
        assertEquals("sub_s1_cn", bankCopy.subjectId)
        assertEquals("Explain Bellman-Ford distance vector routing.", bankCopy.question)
        assertEquals("7 Marks", bankCopy.marks)
        assertNotEquals(actualQ.id, bankCopy.id)
    }

    // Scenario 15: Predicted papers are strictly isolated per semester
    @Test
    fun predictedPapers_areStrictlyIsolatedBySemester() {
        val predSem1 = PredictedPaperEntity(
            id = "pp_1", semesterId = "sem_1", subjectId = "sub_s1_cn",
            title = "CN Predicted", paperType = "MID_SEM_CO", totalPrintedMarks = 90, maxScoreableMarks = 60
        )
        val predSem2 = PredictedPaperEntity(
            id = "pp_2", semesterId = "sem_2", subjectId = "sub_s2_ai",
            title = "AI Predicted", paperType = "FINAL_GTU", totalPrintedMarks = 119, maxScoreableMarks = 70
        )
        val allPred = listOf(predSem1, predSem2)

        val onlySem1 = SemesterIsolationEngine.predictedPapersForSemester("sem_1", allSubjects, allPred)
        assertEquals(listOf("pp_1"), onlySem1.map { it.id })

        val onlySem2 = SemesterIsolationEngine.predictedPapersForSemester("sem_2", allSubjects, allPred)
        assertEquals(listOf("pp_2"), onlySem2.map { it.id })

        val crossSub = SemesterIsolationEngine.predictedPapersForSubjectInSemester("sem_1", "sub_s2_ai", allSubjects, allPred)
        assertTrue(crossSub.isEmpty())
    }

    // Scenario 16: Backward-compatible backup deserialization when older backup JSON lacks actual exam paper fields
    @Test
    fun backupBundle_isBackwardCompatibleWithPreUpgradeJson() {
        val legacyJson = """{"exportedAt":1700000000000,"version":24}"""
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val decoded = json.decodeFromString<LumaBackupBundle>(legacyJson)
        assertTrue(decoded.actualExamPapers.isEmpty())
        assertTrue(decoded.actualExamQuestions.isEmpty())
    }
}

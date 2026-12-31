package io.github.impostor343.luma.domain

import io.github.impostor343.luma.data.db.ActualExamPaperEntity
import io.github.impostor343.luma.data.db.ActualExamQuestionEntity
import io.github.impostor343.luma.data.db.PredictedPaperEntity
import io.github.impostor343.luma.data.db.SemesterEntity
import io.github.impostor343.luma.data.db.SubjectChapterEntity
import io.github.impostor343.luma.data.db.SubjectEntity
import io.github.impostor343.luma.data.db.SubjectQuestionEntity
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

enum class ActualPaperReviewStatus(val label: String) {
    NOT_STARTED("Not Started"),
    IN_PROGRESS("In Progress"),
    COMPLETED("Completed")
}

enum class QuestionCorrectness(val code: String, val label: String) {
    CORRECT("CORRECT", "Correct"),
    PARTIAL("PARTIAL", "Partially Correct"),
    INCORRECT("INCORRECT", "Incorrect");

    companion object {
        fun fromCode(raw: String): QuestionCorrectness? =
            entries.firstOrNull { it.code.equals(raw.trim(), ignoreCase = true) }
    }
}

data class ActualExamPaperMetrics(
    val totalQuestions: Int,
    val reviewedCount: Int,
    val unreviewedCount: Int,
    val gradedCount: Int,
    val reviewStatus: ActualPaperReviewStatus,
    val declaredTotalMarks: Double,
    val questionsMaxMarksSum: Double,
    val evaluatedObtainedMarks: Double,
    val evaluatedMaxMarks: Double,
    /** Percentage computed ONLY across reviewed/graded questions (null if none graded yet). */
    val evaluatedPercentage: Double?,
    /** True only when every question has been reviewed and has valid marks (or explicitly not attempted). */
    val isFullyGraded: Boolean,
    /** Non-null ONLY when [isFullyGraded] is true — never treats unreviewed questions as zero. */
    val finalPercentage: Double?,
    val attemptedCount: Int,
    val notAttemptedCount: Int,
    val correctCount: Int,
    val partialCount: Int,
    val incorrectCount: Int,
    val ungradedCount: Int,
    val flaggedCount: Int,
    val marksConsistencyNote: String?
)

data class ActualExamAiImportPreview(
    val title: String,
    val suggestedSubject: String,
    val examType: String,
    val examDateIso: String,
    val totalMarks: Double,
    val durationMinutes: Int,
    val instructions: String,
    val questions: List<ActualExamQuestionEntity>,
    val warnings: List<String>,
    val flaggedCount: Int
)

/**
 * Enforces strict semester isolation & relational integrity across Original Question Bank,
 * Predicted Examination Papers, and Actual Examination Papers.
 */
object SemesterIsolationEngine {

    fun subjectsForSemester(
        semesterId: String,
        allSubjects: List<SubjectEntity>
    ): List<SubjectEntity> {
        if (semesterId.isBlank()) return emptyList()
        return allSubjects
            .filter { it.semesterId == semesterId }
            .sortedBy { it.name.lowercase(Locale.US) }
    }

    fun questionsForSubjectInSemester(
        semesterId: String,
        subjectId: String,
        allSubjects: List<SubjectEntity>,
        allQuestions: List<SubjectQuestionEntity>
    ): List<SubjectQuestionEntity> {
        if (semesterId.isBlank() || subjectId.isBlank()) return emptyList()
        val subject = allSubjects.firstOrNull { it.id == subjectId && it.semesterId == semesterId }
            ?: return emptyList()
        return allQuestions.filter { it.subjectId == subject.id }
    }

    fun chaptersForSubjectInSemester(
        semesterId: String,
        subjectId: String,
        allSubjects: List<SubjectEntity>,
        allChapters: List<SubjectChapterEntity>
    ): List<SubjectChapterEntity> {
        if (semesterId.isBlank() || subjectId.isBlank()) return emptyList()
        val subject = allSubjects.firstOrNull { it.id == subjectId && it.semesterId == semesterId }
            ?: return emptyList()
        return allChapters
            .filter { it.subjectId == subject.id }
            .sortedBy { it.chapterNumber }
    }

    fun predictedPapersForSubjectInSemester(
        semesterId: String,
        subjectId: String,
        allSubjects: List<SubjectEntity>,
        allPredictedPapers: List<PredictedPaperEntity>
    ): List<PredictedPaperEntity> {
        if (semesterId.isBlank() || subjectId.isBlank()) return emptyList()
        val subject = allSubjects.firstOrNull { it.id == subjectId && it.semesterId == semesterId }
            ?: return emptyList()
        return allPredictedPapers.filter { p ->
            p.subjectId == subject.id && (p.semesterId.isBlank() || p.semesterId == semesterId)
        }
    }

    fun predictedPapersForSemester(
        semesterId: String,
        allSubjects: List<SubjectEntity>,
        allPredictedPapers: List<PredictedPaperEntity>
    ): List<PredictedPaperEntity> {
        if (semesterId.isBlank()) return emptyList()
        val semSubjectIds = allSubjects.filter { it.semesterId == semesterId }.map { it.id }.toSet()
        return allPredictedPapers.filter { p ->
            if (p.semesterId.isNotBlank()) p.semesterId == semesterId && p.subjectId in semSubjectIds
            else p.subjectId in semSubjectIds
        }
    }

    fun actualPapersForSemester(
        semesterId: String,
        allActualPapers: List<ActualExamPaperEntity>
    ): List<ActualExamPaperEntity> {
        if (semesterId.isBlank()) return emptyList()
        return allActualPapers.filter { it.semesterId == semesterId }
    }

    /**
     * Validates an Actual Exam Paper and its questions before persisting.
     * Guarantees:
     * 1. Explicit non-blank semester & subject.
     * 2. Subject strictly belongs to the selected semester.
     * 3. Existing paper's semester is never silently changed.
     * 4. Any linked Question Bank ID strictly belongs to this paper's subject (and therefore semester).
     * 5. Every question's marksObtained is within [0.0, maxMarks].
     */
    fun validateActualExamPaper(
        paper: ActualExamPaperEntity,
        questions: List<ActualExamQuestionEntity>,
        existingPaper: ActualExamPaperEntity?,
        semesters: List<SemesterEntity>,
        allSubjects: List<SubjectEntity>,
        allBankQuestions: List<SubjectQuestionEntity>
    ): Result<Unit> {
        if (paper.title.isBlank()) {
            return Result.failure(IllegalArgumentException("Paper title is required."))
        }
        if (paper.semesterId.isBlank()) {
            return Result.failure(IllegalArgumentException("Every exam paper must belong to a semester."))
        }
        if (paper.subjectId.isBlank()) {
            return Result.failure(IllegalArgumentException("Please select a subject from the chosen semester."))
        }
        if (existingPaper != null && existingPaper.semesterId.isNotBlank() && existingPaper.semesterId != paper.semesterId) {
            return Result.failure(IllegalArgumentException("Cannot change the semester of an existing examination paper."))
        }
        if (semesters.isNotEmpty() && semesters.none { it.id == paper.semesterId }) {
            return Result.failure(IllegalArgumentException("Selected semester does not exist."))
        }
        val subject = allSubjects.firstOrNull { it.id == paper.subjectId }
            ?: return Result.failure(IllegalArgumentException("Selected subject does not exist."))
        if (subject.semesterId != paper.semesterId) {
            return Result.failure(
                IllegalArgumentException(
                    "Semester integrity violation: \"${subject.name}\" does not belong to the selected semester."
                )
            )
        }

        val bankById = allBankQuestions.associateBy { it.id }
        for (q in questions) {
            val qbId = q.sourceQuestionBankId
            if (!qbId.isNullOrBlank()) {
                val qb = bankById[qbId]
                if (qb != null && qb.subjectId != paper.subjectId) {
                    return Result.failure(
                        IllegalArgumentException(
                            "Cross-subject/cross-semester question blocked for ${q.questionNumber}."
                        )
                    )
                }
            }
            if (q.maxMarks < 0.0) {
                return Result.failure(IllegalArgumentException("Marks cannot be negative for ${q.questionNumber}."))
            }
            val obtained = q.marksObtained
            if (obtained != null && (obtained < 0.0 || obtained > q.maxMarks + 0.0001)) {
                return Result.failure(
                    IllegalArgumentException(
                        "Marks obtained (${ExamReviewScoring.formatScoreNum(obtained)}) cannot exceed max marks (${ExamReviewScoring.formatScoreNum(q.maxMarks)}) for ${q.questionNumber}."
                    )
                )
            }
        }
        return Result.success(Unit)
    }
}

/**
 * Pure analytics calculator for Actual Exam Papers.
 * Strictly distinguishes reviewed vs unreviewed questions and NEVER treats unreviewed or
 * missing marks as zero in performance percentage calculations.
 */
object ActualExamPaperAnalytics {

    val QUESTION_TYPES = listOf("Short", "Medium", "Descriptive", "Numerical", "Derivation", "MCQ", "Case Study")
    val EXAM_TYPES = listOf("Mid-Sem", "Final GTU", "Internal", "Quiz", "Practical / Viva", "Mock", "Other")
    val DIFFICULTY_LEVELS = listOf("Easy", "Medium", "Hard", "Very Hard")
    val PAPER_DIFFICULTY_LEVELS = listOf("Easy", "Moderate", "Tough", "Very Tough")

    fun displayNumber(q: ActualExamQuestionEntity): String {
        val parent = q.parentQuestionNumber.trim()
        val sub = q.subQuestionLabel.trim()
        val num = q.questionNumber.trim()
        return when {
            parent.isNotBlank() && sub.isNotBlank() -> "$parent ($sub)"
            num.isNotBlank() && sub.isNotBlank() && !num.contains("($sub)", ignoreCase = true) -> "$num ($sub)"
            num.isNotBlank() -> num
            else -> "Q"
        }
    }

    fun effectiveObtainedMarks(q: ActualExamQuestionEntity): Double? {
        if (!q.isReviewed) return null
        val maxM = q.maxMarks.coerceAtLeast(0.0)
        return if (!q.attempted) 0.0 else q.marksObtained?.coerceIn(0.0, maxM)
    }

    fun compute(
        paper: ActualExamPaperEntity,
        questions: List<ActualExamQuestionEntity>
    ): ActualExamPaperMetrics {
        val totalQ = questions.size
        val reviewedQ = questions.count { it.isReviewed }
        val unreviewedQ = (totalQ - reviewedQ).coerceAtLeast(0)

        val status = when {
            totalQ == 0 -> if (paper.overallReviewed) ActualPaperReviewStatus.COMPLETED else ActualPaperReviewStatus.NOT_STARTED
            reviewedQ == 0 && !paper.overallReviewed -> ActualPaperReviewStatus.NOT_STARTED
            reviewedQ == totalQ -> ActualPaperReviewStatus.COMPLETED
            else -> ActualPaperReviewStatus.IN_PROGRESS
        }

        val questionsMaxSum = questions.sumOf { it.maxMarks.coerceAtLeast(0.0) }
        val declaredTotal = if (paper.totalMarks > 0.0) paper.totalMarks else questionsMaxSum

        var evaluatedObtained = 0.0
        var evaluatedMax = 0.0
        var gradedCount = 0

        var attemptedCount = 0
        var notAttemptedCount = 0
        var correctCount = 0
        var partialCount = 0
        var incorrectCount = 0
        var ungradedCount = 0

        for (q in questions) {
            if (q.isReviewed) {
                if (q.attempted) attemptedCount++ else notAttemptedCount++
                when (QuestionCorrectness.fromCode(q.correctness)) {
                    QuestionCorrectness.CORRECT -> correctCount++
                    QuestionCorrectness.PARTIAL -> partialCount++
                    QuestionCorrectness.INCORRECT -> incorrectCount++
                    null -> if (!q.attempted) {
                        // Explicitly not attempted counts as unattempted, not ungraded
                    } else {
                        ungradedCount++
                    }
                }
                val eff = effectiveObtainedMarks(q)
                if (eff != null) {
                    evaluatedObtained += eff
                    evaluatedMax += q.maxMarks.coerceAtLeast(0.0)
                    gradedCount++
                }
            } else {
                ungradedCount++
            }
        }

        val isFullyGraded = totalQ > 0 && unreviewedQ == 0 && gradedCount == totalQ
        val evaluatedPct = if (evaluatedMax > 0.0) {
            ((evaluatedObtained / evaluatedMax) * 100.0).coerceIn(0.0, 100.0)
        } else null

        val finalPct = if (isFullyGraded && evaluatedMax > 0.0) {
            val denom = if (paper.totalMarks > 0.0 && evaluatedObtained <= paper.totalMarks + 0.0001 && abs(questionsMaxSum - paper.totalMarks) < 0.01) {
                paper.totalMarks
            } else {
                evaluatedMax
            }
            ((evaluatedObtained / denom) * 100.0).coerceIn(0.0, 100.0)
        } else null

        val flaggedCount = questions.count { it.needsCorrectionFlag }

        val consistencyNote = when {
            totalQ == 0 -> null
            paper.totalMarks > 0.0 && abs(questionsMaxSum - paper.totalMarks) >= 0.5 -> {
                val diff = questionsMaxSum - paper.totalMarks
                if (diff > 0) {
                    "Question marks sum (${ExamReviewScoring.formatScoreNum(questionsMaxSum)}M) exceeds declared paper total (${ExamReviewScoring.formatScoreNum(paper.totalMarks)}M) — likely includes OR/optional questions."
                } else {
                    "Question marks sum (${ExamReviewScoring.formatScoreNum(questionsMaxSum)}M) is less than declared paper total (${ExamReviewScoring.formatScoreNum(paper.totalMarks)}M)."
                }
            }
            else -> null
        }

        return ActualExamPaperMetrics(
            totalQuestions = totalQ,
            reviewedCount = reviewedQ,
            unreviewedCount = unreviewedQ,
            gradedCount = gradedCount,
            reviewStatus = status,
            declaredTotalMarks = declaredTotal,
            questionsMaxMarksSum = questionsMaxSum,
            evaluatedObtainedMarks = evaluatedObtained,
            evaluatedMaxMarks = evaluatedMax,
            evaluatedPercentage = evaluatedPct,
            isFullyGraded = isFullyGraded,
            finalPercentage = finalPct,
            attemptedCount = attemptedCount,
            notAttemptedCount = notAttemptedCount,
            correctCount = correctCount,
            partialCount = partialCount,
            incorrectCount = incorrectCount,
            ungradedCount = ungradedCount,
            flaggedCount = flaggedCount,
            marksConsistencyNote = consistencyNote
        )
    }
}

/**
 * Creates immutable snapshots when copying from Original Question Bank into an Actual Exam Paper,
 * and supports explicit opt-in export back to Question Bank (never automatic).
 */
object ActualExamPaperSnapshotFactory {

    fun fromQuestionBank(
        paperId: String,
        source: SubjectQuestionEntity,
        chaptersById: Map<String, SubjectChapterEntity>,
        questionNumber: String,
        sortOrder: Int
    ): ActualExamQuestionEntity {
        val parsedMarks = PaperPredictionEngine.parseMarksInt(source.marks)?.toDouble() ?: 0.0
        val chap = source.chapterId?.let { chaptersById[it] }
        val topic = buildList {
            if (chap != null) add("Ch ${chap.chapterNumber}: ${chap.title}")
            if (source.co.isNotBlank()) add(source.co)
        }.joinToString(" • ")

        val inferredType = when {
            parsedMarks <= 0.0 -> ""
            parsedMarks <= 3.0 -> "Short"
            parsedMarks <= 5.0 -> "Medium"
            else -> "Descriptive"
        }

        return ActualExamQuestionEntity(
            id = "aeq_${UUID.randomUUID().toString().take(10)}",
            paperId = paperId,
            sortOrder = sortOrder,
            sourceQuestionBankId = source.id,
            sectionTitle = "",
            questionNumber = questionNumber,
            parentQuestionNumber = "",
            subQuestionLabel = "",
            questionText = source.question, // immutable snapshot
            maxMarks = parsedMarks,
            questionType = inferredType,
            topicOrUnit = topic,
            referenceAnswer = source.answer,
            updatedAt = System.currentTimeMillis()
        )
    }

    /**
     * Explicit opt-in helper to copy a brand-new actual exam question into the Subject Question Bank.
     * Must ONLY be called when the user explicitly approves adding it to the Question Bank.
     */
    fun toQuestionBankEntity(
        subjectId: String,
        actualQuestion: ActualExamQuestionEntity
    ): SubjectQuestionEntity {
        val now = System.currentTimeMillis()
        val marksLabel = if (actualQuestion.maxMarks > 0.0) {
            "${ExamReviewScoring.formatScoreNum(actualQuestion.maxMarks)} Marks"
        } else ""
        return SubjectQuestionEntity(
            id = "q_${UUID.randomUUID().toString().take(10)}",
            subjectId = subjectId,
            chapterId = null,
            question = actualQuestion.questionText.trim(),
            answer = actualQuestion.referenceAnswer.trim(),
            priority = "High",
            marks = marksLabel,
            co = "",
            difficulty = actualQuestion.difficulty.ifBlank { "Medium" },
            isImportant = true,
            isRevised = false,
            tagsCsv = listOfNotNull(
                actualQuestion.topicOrUnit.takeIf { it.isNotBlank() },
                "Actual Exam"
            ).joinToString(", "),
            createdAt = now,
            updatedAt = now
        )
    }
}

/**
 * Offline AI Import parser & verbatim extraction prompt builder specifically for Actual Exam Papers.
 * Preserves exact wording, sections, numbering, subquestion hierarchy (e.g. Q1 -> A, B),
 * marks consistency verification, and unclear-item correction flags.
 */
object ActualExamPaperAiImporter {

    private val lenientJson = Json {
        isLenient = true
        ignoreUnknownKeys = true
    }

    fun buildPrompt(semesterName: String, subjectName: String): String = """
You are extracting an ACTUAL examination question paper (from the attached PDF, photograph, or scanned document) into clean JSON for LUMA Exam Paper Review.

SELECTED CONTEXT (DO NOT CHANGE SEMESTER):
- Semester: $semesterName
- Subject: $subjectName

STRICT EXTRACTION RULES:
1. Extract the EXACT original question wording verbatim. NEVER silently rewrite, paraphrase, or shorten questions.
2. Preserve exact section headings, question numbers, subquestion relationships (e.g., Q1 -> A, B), and marks.
3. Do NOT invent missing questions, subquestions, or marks. If marks are unreadable/missing, set marks to 0 and set "needsCorrection": true with a short "correctionNote".
4. Verify parent question marks against the sum of its subquestions where applicable.
5. You may suggest the detected subject name in "suggestedSubject", but never reassign the semester.
6. Return ONLY valid JSON matching this schema (no markdown commentary outside the JSON):

{
  "examName": "Mid-Semester Examination — $subjectName",
  "suggestedSubject": "$subjectName",
  "examType": "Mid-Sem",
  "examDate": "YYYY-MM-DD or empty string",
  "totalMarks": 60,
  "durationMinutes": 90,
  "instructions": "Attempt any two questions from each section.",
  "sections": [
    {
      "title": "Section A",
      "questions": [
        {
          "number": "Q1",
          "marks": 10,
          "questionText": "",
          "subquestions": [
            {
              "label": "A",
              "questionText": "Explain topic X verbatim as printed on the paper.",
              "marks": 5,
              "questionType": "Medium",
              "topicOrUnit": "",
              "needsCorrection": false,
              "correctionNote": ""
            },
            {
              "label": "B",
              "questionText": "Explain topic Y verbatim as printed on the paper.",
              "marks": 5,
              "questionType": "Medium",
              "topicOrUnit": "",
              "needsCorrection": false,
              "correctionNote": ""
            }
          ]
        }
      ]
    }
  ]
}
""".trimIndent()

    fun parse(
        rawInput: String,
        paperId: String
    ): Result<ActualExamAiImportPreview> = runCatching {
        val cleaned = rawInput.trim()
        require(cleaned.isNotBlank()) { "Paste the AI-extracted JSON or exam paper text first." }

        val jsonCandidate = tryExtractJsonObject(cleaned)
        if (jsonCandidate != null) {
            parseFromJson(jsonCandidate, paperId)
        } else {
            parseFromStructuredText(cleaned, paperId)
        }
    }

    private fun tryExtractJsonObject(raw: String): JsonObject? {
        val stripped = raw
            .replace(Regex("^```(?:json)?\\s*", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s*```$"), "")
            .trim()
        val start = stripped.indexOf('{')
        val end = stripped.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return runCatching {
            lenientJson.parseToJsonElement(stripped.substring(start, end + 1)) as? JsonObject
        }.getOrNull()
    }

    private fun parseFromJson(root: JsonObject, paperId: String): ActualExamAiImportPreview {
        val warnings = mutableListOf<String>()
        val title = str(root, "examName", "title", "paperTitle", "name")
        val suggestedSubject = str(root, "suggestedSubject", "subject", "subjectName")
        val examType = str(root, "examType", "type", "format")
        val examDate = str(root, "examDate", "date", "dateIso").takeIf { CollegeImportParser.isValidIsoDate(it) }.orEmpty()
        val totalMarks = dbl(root, "totalMarks", "maxMarks", "total") ?: 0.0
        val durationMin = intVal(root, "durationMinutes", "duration", "durationMins") ?: 0
        val instructions = str(root, "instructions", "generalInstructions", "notes")

        val extracted = mutableListOf<ActualExamQuestionEntity>()
        val now = System.currentTimeMillis()

        fun consumeQuestionObject(qObj: JsonObject, sectionTitle: String, autoIdx: Int) {
            val qNum = str(qObj, "number", "questionNumber", "qNo", "label").ifBlank { "Q$autoIdx" }
            val parentText = str(qObj, "questionText", "question", "text", "prompt")
            val parentMarks = dbl(qObj, "marks", "maxMarks", "weightage")
            val parentTopic = str(qObj, "topicOrUnit", "topic", "unit", "co")
            val parentType = str(qObj, "questionType", "type")
            val parentNeedsFix = boolVal(qObj, "needsCorrection", "unclear", "flagged") ?: false
            val parentFixNote = str(qObj, "correctionNote", "warning", "note")

            val subs = arr(qObj, "subquestions", "subQuestions", "parts", "items")
            if (subs.isNotEmpty()) {
                var subMarksSum = 0.0
                subs.forEachIndexed { sIdx, sEl ->
                    val sObj = sEl as? JsonObject ?: return@forEachIndexed
                    val subLabel = str(sObj, "label", "subQuestion", "part", "letter", "number")
                        .ifBlank { ('A' + sIdx).toString() }
                    val rawSubText = str(sObj, "questionText", "question", "text", "prompt")
                    val fullText = if (parentText.isNotBlank() && rawSubText.isNotBlank()) {
                        "$parentText\n$rawSubText"
                    } else {
                        rawSubText.ifBlank { parentText }
                    }
                    val subMarks = dbl(sObj, "marks", "maxMarks", "weightage")
                    val resolvedMarks = subMarks ?: 0.0
                    subMarksSum += resolvedMarks

                    var needsFix = (boolVal(sObj, "needsCorrection", "unclear", "flagged") ?: false) || parentNeedsFix
                    val fixReasons = mutableListOf<String>()
                    val explicitNote = str(sObj, "correctionNote", "warning", "note").ifBlank { parentFixNote }
                    if (explicitNote.isNotBlank()) fixReasons.add(explicitNote)
                    if (fullText.isBlank()) {
                        needsFix = true
                        fixReasons.add("Missing question wording — please review.")
                    }
                    if (subMarks == null || subMarks <= 0.0) {
                        needsFix = true
                        fixReasons.add("Marks unclear or missing — verify manually.")
                    }

                    extracted.add(
                        ActualExamQuestionEntity(
                            id = "aeq_${UUID.randomUUID().toString().take(10)}",
                            paperId = paperId,
                            sortOrder = extracted.size,
                            sourceQuestionBankId = null,
                            sectionTitle = sectionTitle,
                            questionNumber = "$qNum($subLabel)",
                            parentQuestionNumber = qNum,
                            subQuestionLabel = subLabel,
                            questionText = fullText,
                            maxMarks = resolvedMarks,
                            questionType = str(sObj, "questionType", "type").ifBlank { parentType },
                            topicOrUnit = str(sObj, "topicOrUnit", "topic", "unit", "co").ifBlank { parentTopic },
                            referenceAnswer = str(sObj, "referenceAnswer", "answer", "solution"),
                            needsCorrectionFlag = needsFix,
                            correctionNote = fixReasons.joinToString(" "),
                            updatedAt = now
                        )
                    )
                }
                if (parentMarks != null && parentMarks > 0.0 && subMarksSum > 0.0 && abs(parentMarks - subMarksSum) >= 0.5) {
                    warnings.add(
                        "$qNum declared ${ExamReviewScoring.formatScoreNum(parentMarks)}M, while its subquestions sum to ${ExamReviewScoring.formatScoreNum(subMarksSum)}M. Please verify."
                    )
                }
            } else {
                var needsFix = parentNeedsFix
                val fixReasons = mutableListOf<String>()
                if (parentFixNote.isNotBlank()) fixReasons.add(parentFixNote)
                if (parentText.isBlank()) {
                    needsFix = true
                    fixReasons.add("Missing question wording — please review.")
                }
                if (parentMarks == null || parentMarks <= 0.0) {
                    needsFix = true
                    fixReasons.add("Marks unclear or missing — verify manually.")
                }
                extracted.add(
                    ActualExamQuestionEntity(
                        id = "aeq_${UUID.randomUUID().toString().take(10)}",
                        paperId = paperId,
                        sortOrder = extracted.size,
                        sourceQuestionBankId = null,
                        sectionTitle = sectionTitle,
                        questionNumber = qNum,
                        parentQuestionNumber = "",
                        subQuestionLabel = "",
                        questionText = parentText,
                        maxMarks = parentMarks ?: 0.0,
                        questionType = parentType,
                        topicOrUnit = parentTopic,
                        referenceAnswer = str(qObj, "referenceAnswer", "answer", "solution"),
                        needsCorrectionFlag = needsFix,
                        correctionNote = fixReasons.joinToString(" "),
                        updatedAt = now
                    )
                )
            }
        }

        val sections = arr(root, "sections", "parts")
        var qCounter = 1
        for (secEl in sections) {
            val secObj = secEl as? JsonObject ?: continue
            val secTitle = str(secObj, "title", "name", "section", "heading")
            val secQs = arr(secObj, "questions", "items")
            for (qEl in secQs) {
                val qObj = qEl as? JsonObject ?: continue
                consumeQuestionObject(qObj, secTitle, qCounter++)
            }
        }

        val topQuestions = arr(root, "questions")
        for (qEl in topQuestions) {
            val qObj = qEl as? JsonObject ?: continue
            val secTitle = str(qObj, "section", "sectionTitle")
            consumeQuestionObject(qObj, secTitle, qCounter++)
        }

        require(extracted.isNotEmpty()) { "No questions were found in the imported JSON. Check the structure and try again." }

        val sumMarks = extracted.sumOf { it.maxMarks }
        val resolvedTotal = if (totalMarks > 0.0) totalMarks else sumMarks
        if (totalMarks > 0.0 && sumMarks > 0.0 && abs(totalMarks - sumMarks) >= 0.5) {
            warnings.add(
                "Paper total is ${ExamReviewScoring.formatScoreNum(totalMarks)}M while extracted questions sum to ${ExamReviewScoring.formatScoreNum(sumMarks)}M (normal if paper includes OR/optional choices)."
            )
        }
        val flagged = extracted.count { it.needsCorrectionFlag }
        if (flagged > 0) {
            warnings.add("$flagged question(s) were flagged for manual verification before saving.")
        }

        return ActualExamAiImportPreview(
            title = title,
            suggestedSubject = suggestedSubject,
            examType = examType,
            examDateIso = examDate,
            totalMarks = resolvedTotal,
            durationMinutes = durationMin,
            instructions = instructions,
            questions = extracted,
            warnings = warnings,
            flaggedCount = flagged
        )
    }

    /**
     * Structured plain-text parser preserving verbatim wording, sections, parent Q1 -> subquestions A/B, and marks.
     * Example:
     *   Section A
     *   Q1 (10 Marks)
     *   A. Explain topic X (5 Marks)
     *   B. Explain topic Y (5 Marks)
     */
    private fun parseFromStructuredText(raw: String, paperId: String): ActualExamAiImportPreview {
        val lines = raw.lines().map { it.trim() }.filter { it.isNotBlank() }
        val warnings = mutableListOf<String>()
        val extracted = mutableListOf<ActualExamQuestionEntity>()
        val now = System.currentTimeMillis()

        val sectionRegex = Regex("^(?:SECTION|PART)\\s*[-:]?\\s*([A-Z0-9].*)$", RegexOption.IGNORE_CASE)
        val parentQRegex = Regex("^(Q\\s*[-.]?\\s*\\d+)(?:\\s*[:.)-])?\\s*(.*)$", RegexOption.IGNORE_CASE)
        val subQRegex = Regex("^\\(?([A-Za-z]|i{1,3}|iv|v)\\)?[.)]\\s+(.+)$")
        val marksRegex = Regex("\\(?\\[?(\\d+(?:\\.\\d+)?)\\s*(?:marks?|m)\\]?\\)?\\s*$", RegexOption.IGNORE_CASE)

        var currentSection = ""
        var activeParentNum = ""
        var activeParentPrompt = ""
        var activeParentMarks: Double? = null
        var activeParentHadSubs = false
        var activeParentSubSum = 0.0

        fun flushOrphanParent() {
            if (activeParentNum.isNotBlank() && !activeParentHadSubs && activeParentPrompt.isNotBlank()) {
                val m = activeParentMarks ?: 0.0
                val missingMarks = activeParentMarks == null || m <= 0.0
                extracted.add(
                    ActualExamQuestionEntity(
                        id = "aeq_${UUID.randomUUID().toString().take(10)}",
                        paperId = paperId,
                        sortOrder = extracted.size,
                        sectionTitle = currentSection,
                        questionNumber = activeParentNum,
                        parentQuestionNumber = "",
                        subQuestionLabel = "",
                        questionText = activeParentPrompt,
                        maxMarks = m,
                        needsCorrectionFlag = missingMarks,
                        correctionNote = if (missingMarks) "Marks not detected — verify manually." else "",
                        updatedAt = now
                    )
                )
            } else if (activeParentNum.isNotBlank() && activeParentHadSubs && activeParentMarks != null && activeParentMarks!! > 0.0 && abs(activeParentMarks!! - activeParentSubSum) >= 0.5) {
                warnings.add(
                    "$activeParentNum declared ${ExamReviewScoring.formatScoreNum(activeParentMarks!!)}M while subquestions sum to ${ExamReviewScoring.formatScoreNum(activeParentSubSum)}M."
                )
            }
            activeParentNum = ""
            activeParentPrompt = ""
            activeParentMarks = null
            activeParentHadSubs = false
            activeParentSubSum = 0.0
        }

        fun splitTrailingMarks(text: String): Pair<String, Double?> {
            val match = marksRegex.find(text)
            if (match == null) return text.trim() to null
            val marks = match.groupValues[1].toDoubleOrNull()
            val clean = text.removeRange(match.range).trim().trimEnd('-', ':')
            return clean to marks
        }

        for (line in lines) {
            if (sectionRegex.matches(line)) {
                flushOrphanParent()
                currentSection = line
                continue
            }

            val pMatch = parentQRegex.find(line)
            if (pMatch != null) {
                flushOrphanParent()
                val rawNum = pMatch.groupValues[1].replace(Regex("\\s+"), "").uppercase(Locale.US)
                val (restClean, m) = splitTrailingMarks(pMatch.groupValues[2])
                activeParentNum = rawNum
                activeParentPrompt = restClean
                activeParentMarks = m
                activeParentHadSubs = false
                activeParentSubSum = 0.0
                continue
            }

            val sMatch = subQRegex.find(line)
            if (sMatch != null && activeParentNum.isNotBlank()) {
                val subLabel = sMatch.groupValues[1].uppercase(Locale.US)
                val (subClean, m) = splitTrailingMarks(sMatch.groupValues[2])
                activeParentHadSubs = true
                val resolvedM = m ?: 0.0
                activeParentSubSum += resolvedM
                val fullText = if (activeParentPrompt.isNotBlank()) "$activeParentPrompt\n$subClean" else subClean
                val missingMarks = m == null || resolvedM <= 0.0
                extracted.add(
                    ActualExamQuestionEntity(
                        id = "aeq_${UUID.randomUUID().toString().take(10)}",
                        paperId = paperId,
                        sortOrder = extracted.size,
                        sectionTitle = currentSection,
                        questionNumber = "$activeParentNum($subLabel)",
                        parentQuestionNumber = activeParentNum,
                        subQuestionLabel = subLabel,
                        questionText = fullText,
                        maxMarks = resolvedM,
                        needsCorrectionFlag = missingMarks,
                        correctionNote = if (missingMarks) "Marks not detected — verify manually." else "",
                        updatedAt = now
                    )
                )
                continue
            }

            // Continuation line or standalone question
            if (activeParentNum.isNotBlank() && !activeParentHadSubs) {
                val (clean, m) = splitTrailingMarks(line)
                activeParentPrompt = listOf(activeParentPrompt, clean).filter { it.isNotBlank() }.joinToString(" ")
                if (m != null && activeParentMarks == null) activeParentMarks = m
            } else if (extracted.isNotEmpty()) {
                val last = extracted.removeAt(extracted.lastIndex)
                extracted.add(last.copy(questionText = "${last.questionText}\n$line"))
            }
        }
        flushOrphanParent()

        require(extracted.isNotEmpty()) {
            "Could not detect questions. Use the AI Prompt to extract structured JSON, or format lines like 'Q1 (10 Marks)' and 'A. Question text (5 Marks)'."
        }

        val flagged = extracted.count { it.needsCorrectionFlag }
        if (flagged > 0) {
            warnings.add("$flagged question(s) have missing/unclear marks — please verify in the preview.")
        }

        return ActualExamAiImportPreview(
            title = "",
            suggestedSubject = "",
            examType = "",
            examDateIso = "",
            totalMarks = extracted.sumOf { it.maxMarks },
            durationMinutes = 0,
            instructions = "",
            questions = extracted,
            warnings = warnings,
            flaggedCount = flagged
        )
    }

    private fun str(obj: JsonObject, vararg keys: String): String {
        for (k in keys) {
            val el = obj[k] ?: continue
            if (el is JsonNull) continue
            if (el is JsonPrimitive) {
                val v = el.contentOrNull?.trim().orEmpty()
                if (v.isNotBlank()) return v
            }
        }
        return ""
    }

    private fun dbl(obj: JsonObject, vararg keys: String): Double? {
        for (k in keys) {
            val el = obj[k] as? JsonPrimitive ?: continue
            el.doubleOrNull?.let { return it }
            val s = el.contentOrNull.orEmpty()
            Regex("\\d+(?:\\.\\d+)?").find(s)?.value?.toDoubleOrNull()?.let { return it }
        }
        return null
    }

    private fun intVal(obj: JsonObject, vararg keys: String): Int? {
        for (k in keys) {
            val el = obj[k] as? JsonPrimitive ?: continue
            el.intOrNull?.let { return it }
            Regex("\\d+").find(el.contentOrNull.orEmpty())?.value?.toIntOrNull()?.let { return it }
        }
        return null
    }

    private fun boolVal(obj: JsonObject, vararg keys: String): Boolean? {
        for (k in keys) {
            val el = obj[k] as? JsonPrimitive ?: continue
            el.booleanOrNull?.let { return it }
            when (el.contentOrNull?.trim()?.lowercase(Locale.US)) {
                "true", "yes", "1" -> return true
                "false", "no", "0" -> return false
            }
        }
        return null
    }

    private fun arr(obj: JsonObject, vararg keys: String): JsonArray {
        for (k in keys) {
            val el = obj[k]
            if (el is JsonArray) return el
        }
        return JsonArray(emptyList())
    }
}

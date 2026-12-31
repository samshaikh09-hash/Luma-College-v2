package io.github.impostor343.luma.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

/**
 * Saved predicted exam paper for a College subject (Mid-Sem CO Pattern, Final GTU 70m, or Custom Marks).
 * Stores an immutable JSON snapshot of generated slots so editing/deleting Question Bank items later
 * never breaks or corrupts previously saved predicted papers.
 */
@Serializable
@Entity(
    tableName = "predicted_papers",
    indices = [Index("semesterId"), Index("subjectId"), Index("updatedAt")]
)
data class PredictedPaperEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(defaultValue = "''") val semesterId: String = "",
    val subjectId: String,
    val title: String,
    val paperType: String, // MID_SEM_CO, FINAL_GTU, CUSTOM
    val totalPrintedMarks: Int,
    val maxScoreableMarks: Int,
    @ColumnInfo(defaultValue = "''") val priorityMode: String = "HIGH_MIX",
    @ColumnInfo(defaultValue = "''") val coMappingJson: String = "",
    val slotsJson: String = "[]",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * Question-by-question breakdown & review attached to a real Exam Review (ReviewEntity with category == EXAMS).
 * Supports both Mid-Sem (Section A/B, solve any 2 of 3) and Final GTU (Q1..Q5 with OR rules) as well as Custom exams.
 */
@Serializable
@Entity(
    tableName = "exam_review_questions",
    indices = [Index("reviewId"), Index("sortOrder")]
)
data class ExamReviewQuestionEntity(
    @PrimaryKey val id: String,
    val reviewId: String,
    val sortOrder: Int = 0,
    val sectionLabel: String = "", // e.g. "Section A", "Section B", or "" for GTU/Custom
    val questionNumber: Int = 1, // 1..5
    val subQuestion: String = "A", // "A", "B", "C", or "" for standalone
    val optionGroup: String = "", // e.g. "Q2_C", "Q3", "Q4", "Q5" for OR choices
    val optionBranch: Int = 1, // 1 = Option 1, 2 = Option 2 (OR)
    val questionText: String = "",
    val maxMarks: Double = 3.0,
    val attempted: Boolean = true,
    val marksScored: Double = 0.0,
    val performanceTag: String = "", // Nailed, Partial, Tough, Forgot, Out of Syllabus
    val reviewNote: String = "",
    val co: String = "", // optional CO1..CO5
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * Dedicated Actual Examination Paper record — completely separated from Original Question Bank
 * and Predicted Examination Papers. Explicitly bound to one Semester and one Subject in that Semester.
 */
@Serializable
@Entity(
    tableName = "actual_exam_papers",
    indices = [Index("semesterId"), Index("subjectId"), Index("examDateIso"), Index("updatedAt")]
)
data class ActualExamPaperEntity(
    @PrimaryKey val id: String,
    val semesterId: String,
    val subjectId: String,
    val semesterNameSnapshot: String = "",
    val subjectNameSnapshot: String = "",
    val title: String,
    val examDateIso: String,
    val totalMarks: Double = 0.0,
    val durationMinutes: Int = 0, // optional (0 = not specified)
    val examType: String = "", // optional (e.g., Mid-Sem, Final GTU, Internal, Practical)
    val instructions: String = "",
    val notes: String = "",
    val sourceDocumentUri: String = "",
    val sourceDocumentName: String = "",
    // Complete Overall Paper Review fields (independently savable)
    val overallReviewed: Boolean = false,
    val overallExperience: String = "",
    val overallWhatWentWell: String = "",
    val overallWhatWentWrong: String = "",
    val confidentTopics: String = "",
    val struggledTopics: String = "",
    val timeManagementNote: String = "",
    val paperDifficulty: String = "",
    val mistakesMade: String = "",
    val improvementPlan: String = "",
    val overallPersonalNotes: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * Question snapshot belonging to an Actual Examination Paper.
 * Preserves an immutable snapshot of original question text, numbering, subquestion hierarchy,
 * and marks so later edits or deletions in the Question Bank never corrupt historical exam records.
 */
@Serializable
@Entity(
    tableName = "actual_exam_questions",
    indices = [Index("paperId"), Index("sortOrder"), Index("sourceQuestionBankId")]
)
data class ActualExamQuestionEntity(
    @PrimaryKey val id: String,
    val paperId: String,
    val sortOrder: Int = 0,
    val sourceQuestionBankId: String? = null,
    val sectionTitle: String = "",
    val questionNumber: String = "Q1",
    val parentQuestionNumber: String = "", // e.g. "Q1" when subQuestionLabel is "A" or "B"
    val subQuestionLabel: String = "", // e.g. "A", "B", "i", or ""
    val questionText: String = "",
    val maxMarks: Double = 0.0,
    val questionType: String = "", // e.g. Short, Medium, Descriptive, Numerical, MCQ, Derivation
    val topicOrUnit: String = "",
    val referenceAnswer: String = "",
    val imageUri: String = "",
    val needsCorrectionFlag: Boolean = false,
    val correctionNote: String = "",
    // Individual Question Review fields
    val isReviewed: Boolean = false,
    val attempted: Boolean = true,
    val marksObtained: Double? = null, // null = not yet graded; never treated as 0 until reviewed
    val correctness: String = "", // "", "CORRECT", "PARTIAL", "INCORRECT"
    val difficulty: String = "", // "", "Easy", "Medium", "Hard", "Very Hard"
    val attemptedAnswer: String = "",
    val whatIDidWell: String = "",
    val whatIDidWrong: String = "",
    val whatToImprove: String = "",
    val personalNotes: String = "",
    val updatedAt: Long = System.currentTimeMillis()
)

@Dao
interface ExamPaperDao {
    // Predicted Papers
    @Query("SELECT * FROM predicted_papers ORDER BY updatedAt DESC")
    fun observeAllPredictedPapers(): Flow<List<PredictedPaperEntity>>

    @Query("SELECT * FROM predicted_papers WHERE subjectId = :subjectId ORDER BY updatedAt DESC")
    fun observePredictedPapersForSubject(subjectId: String): Flow<List<PredictedPaperEntity>>

    @Query("SELECT * FROM predicted_papers WHERE semesterId = :semesterId ORDER BY updatedAt DESC")
    fun observePredictedPapersForSemester(semesterId: String): Flow<List<PredictedPaperEntity>>

    @Query("SELECT * FROM predicted_papers ORDER BY updatedAt DESC")
    suspend fun getAllPredictedPapersSnapshot(): List<PredictedPaperEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPredictedPaper(paper: PredictedPaperEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPredictedPapers(papers: List<PredictedPaperEntity>)

    @Query("DELETE FROM predicted_papers WHERE id = :id")
    suspend fun deletePredictedPaper(id: String)

    @Query("DELETE FROM predicted_papers WHERE subjectId = :subjectId")
    suspend fun deletePredictedPapersForSubject(subjectId: String)

    @Query("DELETE FROM predicted_papers")
    suspend fun deleteAllPredictedPapers()

    // Real Exam Review Questions (legacy ReviewEntity category == EXAMS attachment)
    @Query("SELECT * FROM exam_review_questions ORDER BY reviewId ASC, sortOrder ASC")
    fun observeAllExamReviewQuestions(): Flow<List<ExamReviewQuestionEntity>>

    @Query("SELECT * FROM exam_review_questions WHERE reviewId = :reviewId ORDER BY sortOrder ASC")
    fun observeQuestionsForReview(reviewId: String): Flow<List<ExamReviewQuestionEntity>>

    @Query("SELECT * FROM exam_review_questions WHERE reviewId = :reviewId ORDER BY sortOrder ASC")
    suspend fun getQuestionsForReviewSnapshot(reviewId: String): List<ExamReviewQuestionEntity>

    @Query("SELECT * FROM exam_review_questions ORDER BY reviewId ASC, sortOrder ASC")
    suspend fun getAllExamReviewQuestionsSnapshot(): List<ExamReviewQuestionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertExamReviewQuestions(items: List<ExamReviewQuestionEntity>)

    @Query("DELETE FROM exam_review_questions WHERE reviewId = :reviewId")
    suspend fun deleteQuestionsForReview(reviewId: String)

    @Query("DELETE FROM exam_review_questions")
    suspend fun deleteAllExamReviewQuestions()
}

@Dao
interface ActualExamPaperDao {
    @Query("SELECT * FROM actual_exam_papers ORDER BY examDateIso DESC, updatedAt DESC")
    fun observeAllPapers(): Flow<List<ActualExamPaperEntity>>

    @Query("SELECT * FROM actual_exam_papers WHERE semesterId = :semesterId ORDER BY examDateIso DESC, updatedAt DESC")
    fun observePapersForSemester(semesterId: String): Flow<List<ActualExamPaperEntity>>

    @Query("SELECT * FROM actual_exam_papers WHERE id = :paperId LIMIT 1")
    suspend fun getPaperById(paperId: String): ActualExamPaperEntity?

    @Query("SELECT * FROM actual_exam_papers ORDER BY examDateIso DESC, updatedAt DESC")
    suspend fun getAllPapersSnapshot(): List<ActualExamPaperEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPaper(paper: ActualExamPaperEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPapers(papers: List<ActualExamPaperEntity>)

    @Query("DELETE FROM actual_exam_papers WHERE id = :paperId")
    suspend fun deletePaper(paperId: String)

    @Query("DELETE FROM actual_exam_papers")
    suspend fun deleteAllPapers()

    @Query("SELECT * FROM actual_exam_questions ORDER BY paperId ASC, sortOrder ASC")
    fun observeAllQuestions(): Flow<List<ActualExamQuestionEntity>>

    @Query("SELECT * FROM actual_exam_questions WHERE paperId = :paperId ORDER BY sortOrder ASC")
    fun observeQuestionsForPaper(paperId: String): Flow<List<ActualExamQuestionEntity>>

    @Query("SELECT * FROM actual_exam_questions WHERE paperId = :paperId ORDER BY sortOrder ASC")
    suspend fun getQuestionsForPaperSnapshot(paperId: String): List<ActualExamQuestionEntity>

    @Query("SELECT * FROM actual_exam_questions ORDER BY paperId ASC, sortOrder ASC")
    suspend fun getAllQuestionsSnapshot(): List<ActualExamQuestionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertQuestion(question: ActualExamQuestionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertQuestions(questions: List<ActualExamQuestionEntity>)

    @Query("DELETE FROM actual_exam_questions WHERE id = :questionId")
    suspend fun deleteQuestion(questionId: String)

    @Query("DELETE FROM actual_exam_questions WHERE paperId = :paperId")
    suspend fun deleteQuestionsForPaper(paperId: String)

    @Query("DELETE FROM actual_exam_questions")
    suspend fun deleteAllQuestions()
}

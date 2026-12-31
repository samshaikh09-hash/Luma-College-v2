package io.github.impostor343.luma.domain

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

/**
 * Per-question self-check state stored outside Room to avoid schema migrations.
 * Room's `SubjectQuestionEntity.isRevised` is also kept in sync when marking revised/done.
 */
@Serializable
data class QuestionCheckState(
    val questionId: String,
    val isDone: Boolean = false,
    val revisedCount: Int = 0,
    val lastCheckedAt: Long = 0L,
    val confidence: Int = 0, // 0=unrated, 1=Again/Hard, 2=Good, 3=Easy/Mastered
    val isBookmarked: Boolean = false,
    val nextReviewAt: Long = 0L,
    val mnemonic: String = "" // Optional private memory hook / trick
)

@Serializable
data class CheckDailyStats(
    val lastStudyDateIso: String = "",
    val todayReviewedCount: Int = 0,
    val dailyGoal: Int = 20,
    val streakDays: Int = 0,
    val totalCardsReviewed: Int = 0
)

@Serializable
data class RevisionPlanItem(
    val questionId: String,
    val allocatedMinutes: Int,
    val orderIndex: Int,
    val breakBeforeMinutes: Int = 0
)

@Serializable
data class RevisionStudyPlan(
    val id: String = "rplan_${UUID.randomUUID().toString().take(8)}",
    val subjectId: String,
    val title: String,
    val startDateIso: String,
    val startTimeHHmm: String = "09:00",
    val totalMinutes: Int = 45,
    val breakEveryMinutes: Int = 0,
    val breakDurationMinutes: Int = 5,
    val weightedByMarksAndPriority: Boolean = true,
    val items: List<RevisionPlanItem> = emptyList(),
    val completedQuestionIds: Set<String> = emptySet(),
    val createdAt: Long = System.currentTimeMillis()
)

/**
 * One customizable section inside a [PaperBlueprint].
 * Example: "Section A — Short Questions", Attempt 4 of 6, 3 marks each, High priority bias.
 */
@Serializable
data class BlueprintSection(
    val id: String = "sec_${UUID.randomUUID().toString().take(8)}",
    val title: String = "Section A",
    val instruction: String = "",
    val marksPerQuestion: Int = 3,
    val totalQuestions: Int = 3,
    val attemptCount: Int = 3,
    val hasOrChoice: Boolean = false,
    val requiredCo: String = "", // "" or "ANY", or "CO1".."CO5"
    val allowedChapterIds: Set<String> = emptySet(),
    val priorityBias: String = "ANY", // "ANY", "High", "Medium", "Low"
    val requiredTag: String = "" // optional keyword in tagsCsv e.g. "PYQ", "Numerical"
) {
    val safeMarks: Int get() = marksPerQuestion.coerceIn(1, 50)
    val safeTotal: Int get() = totalQuestions.coerceIn(1, 40)
    val safeAttempt: Int get() = attemptCount.coerceIn(1, safeTotal)

    /** Printed marks on the sheet (doubles when each question has an OR alternative). */
    val printedMarks: Int
        get() = safeTotal * safeMarks * (if (hasOrChoice) 2 else 1)

    /** Maximum scoreable marks counting only [safeAttempt] questions (never double-counting OR). */
    val scoreableMarks: Int
        get() = safeAttempt * safeMarks
}

/**
 * User-customizable exam paper blueprint persisted locally.
 */
@Serializable
data class PaperBlueprint(
    val id: String = "bp_${UUID.randomUUID().toString().take(8)}",
    val name: String = "Custom Blueprint",
    val description: String = "",
    val durationMinutes: Int = 90,
    val instructions: String = "Attempt questions as directed in each section.",
    val sections: List<BlueprintSection> = emptyList(),
    val isBuiltIn: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
) {
    val totalPrintedMarks: Int get() = sections.sumOf { it.printedMarks }
    val totalScoreableMarks: Int get() = sections.sumOf { it.scoreableMarks }
}

@Serializable
data class StudyVaultExtrasSnapshot(
    val questionChecks: Map<String, QuestionCheckState> = emptyMap(),
    val customBlueprints: List<PaperBlueprint> = emptyList(),
    val dailyStats: CheckDailyStats = CheckDailyStats(),
    val revisionPlans: List<RevisionStudyPlan> = emptyList()
)

/**
 * Lightweight SharedPreferences + JSON store for:
 * 1) Subject Check flashcard progress (done/mastered, revision count, last checked timestamp)
 * 2) Custom Exam Paper Blueprints
 *
 * Uses zero Room schema changes so Room v36 remains untouched.
 */
class StudyVaultExtrasStore private constructor(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }

    private val _state = MutableStateFlow(load())
    val state: StateFlow<StudyVaultExtrasSnapshot> = _state.asStateFlow()

    val current: StudyVaultExtrasSnapshot
        get() = _state.value

    private fun load(): StudyVaultExtrasSnapshot {
        val raw = prefs.getString(KEY_DATA, null) ?: return StudyVaultExtrasSnapshot()
        return runCatching { json.decodeFromString<StudyVaultExtrasSnapshot>(raw) }
            .getOrDefault(StudyVaultExtrasSnapshot())
    }

    private fun persist(next: StudyVaultExtrasSnapshot) {
        _state.value = next
        prefs.edit().putString(KEY_DATA, json.encodeToString(next)).apply()
    }

    fun getCheckState(questionId: String): QuestionCheckState =
        _state.value.questionChecks[questionId] ?: QuestionCheckState(questionId = questionId)

    fun recordRevised(questionId: String, now: Long = System.currentTimeMillis()): QuestionCheckState {
        val existing = getCheckState(questionId)
        val updated = computeNextCheckState(existing, rating = "REVISED", now = now)
        val nextMap = _state.value.questionChecks + (questionId to updated)
        persist(_state.value.copy(questionChecks = nextMap))
        return updated
    }

    fun setDone(questionId: String, isDone: Boolean, now: Long = System.currentTimeMillis()): QuestionCheckState {
        val existing = getCheckState(questionId)
        val updated = existing.copy(
            isDone = isDone,
            revisedCount = if (isDone && existing.revisedCount == 0) 1 else existing.revisedCount,
            confidence = if (isDone) maxOf(existing.confidence, 3) else if (existing.confidence == 3) 2 else existing.confidence,
            lastCheckedAt = now,
            nextReviewAt = if (isDone) now + SEVEN_DAYS_MS else now
        )
        val nextMap = _state.value.questionChecks + (questionId to updated)
        persist(_state.value.copy(questionChecks = nextMap))
        return updated
    }

    fun recordRating(
        questionId: String,
        rating: String,
        now: Long = System.currentTimeMillis()
    ): QuestionCheckState {
        val existing = getCheckState(questionId)
        val updated = computeNextCheckState(existing, rating = rating, now = now)
        val nextMap = _state.value.questionChecks + (questionId to updated)
        persist(_state.value.copy(questionChecks = nextMap))
        return updated
    }

    fun toggleBookmark(questionId: String): QuestionCheckState {
        val existing = getCheckState(questionId)
        val updated = existing.copy(isBookmarked = !existing.isBookmarked)
        val nextMap = _state.value.questionChecks + (questionId to updated)
        persist(_state.value.copy(questionChecks = nextMap))
        return updated
    }

    fun saveMnemonic(questionId: String, mnemonic: String): QuestionCheckState {
        val existing = getCheckState(questionId)
        val updated = existing.copy(mnemonic = mnemonic.trim())
        val nextMap = _state.value.questionChecks + (questionId to updated)
        persist(_state.value.copy(questionChecks = nextMap))
        return updated
    }

    fun recordDailyCardReviewed(todayIso: String = java.time.LocalDate.now().toString()) {
        val updated = updateDailyStats(_state.value.dailyStats, todayIso)
        persist(_state.value.copy(dailyStats = updated))
    }

    fun setDailyGoal(goal: Int) {
        val safe = goal.coerceIn(5, 200)
        persist(_state.value.copy(dailyStats = _state.value.dailyStats.copy(dailyGoal = safe)))
    }

    fun restoreCheckState(questionId: String, previous: QuestionCheckState?) {
        val nextMap = if (previous == null) {
            _state.value.questionChecks - questionId
        } else {
            _state.value.questionChecks + (questionId to previous)
        }
        persist(_state.value.copy(questionChecks = nextMap))
    }

    fun resetCheckForQuestion(questionId: String) {
        val nextMap = _state.value.questionChecks - questionId
        persist(_state.value.copy(questionChecks = nextMap))
    }

    fun resetChecksForQuestions(questionIds: Collection<String>) {
        if (questionIds.isEmpty()) return
        val idSet = questionIds.toSet()
        val nextMap = _state.value.questionChecks.filterKeys { it !in idSet }
        persist(_state.value.copy(questionChecks = nextMap))
    }

    fun upsertBlueprint(blueprint: PaperBlueprint) {
        val cleaned = blueprint.copy(
            id = blueprint.id.ifBlank { "bp_${UUID.randomUUID().toString().take(8)}" },
            isBuiltIn = false,
            updatedAt = System.currentTimeMillis()
        )
        val existing = _state.value.customBlueprints
        val next = if (existing.any { it.id == cleaned.id }) {
            existing.map { if (it.id == cleaned.id) cleaned else it }
        } else {
            listOf(cleaned) + existing
        }
        persist(_state.value.copy(customBlueprints = next))
    }

    fun deleteBlueprint(blueprintId: String) {
        val next = _state.value.customBlueprints.filterNot { it.id == blueprintId }
        persist(_state.value.copy(customBlueprints = next))
    }

    fun upsertRevisionPlan(plan: RevisionStudyPlan) {
        val cleaned = plan.copy(
            id = plan.id.ifBlank { "rplan_${UUID.randomUUID().toString().take(8)}" },
            title = plan.title.trim().ifBlank { "Timed Revision Session" }
        )
        val existing = _state.value.revisionPlans
        val next = if (existing.any { it.id == cleaned.id }) {
            existing.map { if (it.id == cleaned.id) cleaned else it }
        } else {
            listOf(cleaned) + existing
        }
        persist(_state.value.copy(revisionPlans = next))
    }

    fun deleteRevisionPlan(planId: String) {
        val next = _state.value.revisionPlans.filterNot { it.id == planId }
        persist(_state.value.copy(revisionPlans = next))
    }

    fun markRevisionPlanQuestionDone(planId: String, questionId: String, done: Boolean) {
        val next = _state.value.revisionPlans.map { plan ->
            if (plan.id != planId) plan else {
                val updatedDone = if (done) plan.completedQuestionIds + questionId else plan.completedQuestionIds - questionId
                plan.copy(completedQuestionIds = updatedDone)
            }
        }
        persist(_state.value.copy(revisionPlans = next))
    }

    companion object {
        private const val PREFS_NAME = "luma_study_vault_extras"
        private const val KEY_DATA = "extras_v1"
        const val TEN_MINUTES_MS = 10L * 60L * 1000L
        const val ONE_DAY_MS = 24L * 60L * 60L * 1000L
        const val THREE_DAYS_MS = 3L * ONE_DAY_MS
        const val SEVEN_DAYS_MS = 7L * ONE_DAY_MS

        /**
         * Pure spaced-repetition transition helper (also unit-testable on JVM).
         * Supported ratings: "AGAIN", "HARD", "REVISED", "GOOD", "EASY", "DONE".
         */
        fun computeNextCheckState(
            existing: QuestionCheckState,
            rating: String,
            now: Long = System.currentTimeMillis()
        ): QuestionCheckState = when (rating.uppercase()) {
            "AGAIN" -> existing.copy(
                isDone = false,
                revisedCount = existing.revisedCount + 1,
                confidence = 1,
                lastCheckedAt = now,
                nextReviewAt = now + TEN_MINUTES_MS
            )
            "HARD" -> existing.copy(
                isDone = false,
                revisedCount = existing.revisedCount + 1,
                confidence = 1,
                lastCheckedAt = now,
                nextReviewAt = now + ONE_DAY_MS
            )
            "REVISED" -> existing.copy(
                revisedCount = existing.revisedCount + 1,
                confidence = maxOf(existing.confidence, 2),
                lastCheckedAt = now,
                nextReviewAt = now + ONE_DAY_MS
            )
            "GOOD" -> existing.copy(
                isDone = false,
                revisedCount = existing.revisedCount + 1,
                confidence = 2,
                lastCheckedAt = now,
                nextReviewAt = now + THREE_DAYS_MS
            )
            "EASY", "DONE" -> existing.copy(
                isDone = true,
                revisedCount = existing.revisedCount + 1,
                confidence = 3,
                lastCheckedAt = now,
                nextReviewAt = now + SEVEN_DAYS_MS
            )
            else -> existing.copy(
                revisedCount = existing.revisedCount + 1,
                lastCheckedAt = now
            )
        }

        /**
         * Pure daily goal & study streak updater (also unit-testable on JVM).
         */
        fun updateDailyStats(
            current: CheckDailyStats,
            todayIso: String
        ): CheckDailyStats {
            val today = runCatching { java.time.LocalDate.parse(todayIso) }.getOrNull()
            val last = runCatching { java.time.LocalDate.parse(current.lastStudyDateIso) }.getOrNull()
            val isSameDay = current.lastStudyDateIso == todayIso
            val isConsecutive = today != null && last != null && last.plusDays(1) == today
            val nextCount = if (isSameDay) current.todayReviewedCount + 1 else 1
            val nextStreak = when {
                isSameDay -> current.streakDays.coerceAtLeast(1)
                isConsecutive -> current.streakDays + 1
                else -> 1
            }
            return current.copy(
                lastStudyDateIso = todayIso,
                todayReviewedCount = nextCount,
                streakDays = nextStreak,
                totalCardsReviewed = current.totalCardsReviewed + 1
            )
        }

        @Volatile
        private var instance: StudyVaultExtrasStore? = null

        fun getInstance(context: Context): StudyVaultExtrasStore =
            instance ?: synchronized(this) {
                instance ?: StudyVaultExtrasStore(context).also { instance = it }
            }
    }
}

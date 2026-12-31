package io.github.impostor343.luma.domain

import io.github.impostor343.luma.data.db.ExamReviewQuestionEntity
import io.github.impostor343.luma.data.db.PredictedPaperEntity
import io.github.impostor343.luma.data.db.SubjectChapterEntity
import io.github.impostor343.luma.data.db.SubjectQuestionEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

enum class PaperFormatType(val code: String, val label: String, val shortLabel: String) {
    MID_SEM_CO("MID_SEM_CO", "Mid-Sem (CO Pattern)", "Mid-Sem"),
    FINAL_GTU("FINAL_GTU", "Final GTU (70 Marks)", "GTU Final"),
    CUSTOM("CUSTOM", "Custom Marks", "Custom");

    companion object {
        fun fromCode(raw: String): PaperFormatType =
            entries.firstOrNull { it.code.equals(raw.trim(), ignoreCase = true) } ?: MID_SEM_CO
    }
}

enum class PriorityMixMode(val code: String, val label: String, val subtitle: String) {
    HIGH_MIX("HIGH_MIX", "High + Smart Mix", "High-priority focus blended with Medium & Low"),
    HIGH_FIRST("HIGH_FIRST", "High Priority First", "Strict High → Medium → Low ordering"),
    EVEN_MIX("EVEN_MIX", "Balanced Mix", "Even coverage across High, Medium & Low");

    companion object {
        fun fromCode(raw: String): PriorityMixMode =
            entries.firstOrNull { it.code.equals(raw.trim(), ignoreCase = true) } ?: HIGH_MIX
    }
}

/**
 * Exact Section-Wise CO Pattern for Mid-Semester Exam (60 scoreable / 90 printed):
 * - Section A: every (A) 3m -> coX1, every (B) 5m -> coY1, every (C) 7m -> coZ1 (same in Q-1, Q-2, Q-3)
 * - Section B: every (A) 3m -> coX2, every (B) 5m -> coY2, every (C) 7m -> coZ2 (same in Q-1, Q-2, Q-3)
 * Empty string "" or "ANY" means any CO/chapter is eligible.
 */
@Serializable
data class MidSemCoPattern(
    val coX1: String = "CO1",
    val coY1: String = "CO2",
    val coZ1: String = "CO3",
    val coX2: String = "CO4",
    val coY2: String = "CO5",
    val coZ2: String = "CO3"
) {
    fun coFor(section: String, subQuestion: String): String {
        val isSecA = section.contains("A", ignoreCase = true)
        return when (subQuestion.uppercase(Locale.US)) {
            "A" -> if (isSecA) coX1 else coX2
            "B" -> if (isSecA) coY1 else coY2
            else -> if (isSecA) coZ1 else coZ2
        }.trim().uppercase(Locale.US)
    }
}

@Serializable
data class CustomPaperSpec(
    val targetMarks: Int = 30,
    val count3m: Int = 0,
    val count4m: Int = 0,
    val count5m: Int = 0,
    val count7m: Int = 0,
    val allowedChapterIds: Set<String> = emptySet(),
    val allowedCos: Set<String> = emptySet()
) {
    val hasExplicitCounts: Boolean
        get() = count3m > 0 || count4m > 0 || count5m > 0 || count7m > 0

    val explicitTotalMarks: Int
        get() = count3m * 3 + count4m * 4 + count5m * 5 + count7m * 7
}

@Serializable
data class PredictionScoringOptions(
    val allowMarksEquivalence: Boolean = true, // 4M<->5M and 5M<->7M
    val balanceChapters: Boolean = true,       // spread selections evenly across units/chapters
    val boostPastPaperTags: Boolean = true,    // prioritize PYQ/GTU/IMP/repeated tags
    val preferUnmastered: Boolean = false,     // deprioritize questions marked Done in Check mode
    val avoidSimilarWording: Boolean = true    // reduce near-duplicate questions in one paper
)

@Serializable
data class SavedPaperMetadataEnvelope(
    val coPattern: MidSemCoPattern? = null,
    val isTopicWise: Boolean = false,
    val isBlueprint: Boolean = false,
    val blueprintId: String? = null,
    val blueprintName: String = "",
    val durationMinutes: Int = 0,
    val instructions: String = ""
)

@Serializable
data class PredictedPaperSlot(
    val id: String,
    val sectionLabel: String = "", // "Section A", "Section B", or custom blueprint/topic label
    val questionNumber: Int, // 1..N
    val subQuestion: String = "", // "A", "B", "C", or ""
    val optionGroup: String = "", // "SEC_A", "SEC_B", "Q2_C", "Q3", "Q4", "Q5", custom OR group, ""
    val optionBranch: Int = 1, // 1 = primary / Option 1, 2 = OR / Option 2
    val targetMarks: Int,
    val co: String = "", // e.g. "CO1".."CO5" or ""
    val bloomLevel: String = "", // L1..L6 hint
    val questionId: String? = null,
    val questionText: String = "",
    val answerText: String = "",
    val priority: String = "Medium",
    val sourceMarksText: String = "",
    val sourceMarksValue: Int? = null,
    val chapterId: String? = null,
    val chapterLabel: String = "",
    val matchQuality: String = "EXACT", // EXACT, EQUIV_4_5, EQUIV_5_7, FALLBACK, UNFILLED
    val selfChecked: Boolean = false,
    val matchReason: String = "",
    val confidencePercent: Int = 0,
    val sectionInstruction: String = "",
    val attemptCount: Int = 0
) {
    val displayCode: String
        get() = buildString {
            if (sectionLabel.isNotBlank()) append(sectionLabel).append(" • ")
            append("Q-$questionNumber")
            if (subQuestion.isNotBlank()) append("($subQuestion)")
            if (optionBranch == 2 && optionGroup.isNotBlank()) append(" [OR]")
        }
}

data class PredictedPaperResult(
    val format: PaperFormatType,
    val title: String,
    val totalPrintedMarks: Int,
    val maxScoreableMarks: Int,
    val priorityMode: PriorityMixMode,
    val coPattern: MidSemCoPattern? = null,
    val slots: List<PredictedPaperSlot>,
    val highCount: Int,
    val mediumCount: Int,
    val lowCount: Int,
    val unfilledCount: Int,
    val warnings: List<String> = emptyList(),
    val isTopicWise: Boolean = false,
    val isBlueprint: Boolean = false,
    val blueprintId: String? = null,
    val blueprintName: String = "",
    val durationMinutes: Int = 0,
    val instructions: String = ""
)

data class ExamScoreSummary(
    val format: PaperFormatType,
    val totalScored: Double,
    val maxScoreable: Double,
    val totalPrinted: Double,
    val attemptedCount: Int,
    val totalQuestionsCount: Int,
    val percentage: Double,
    val sectionBreakdown: List<Pair<String, String>> = emptyList()
)

/**
 * Pure offline Paper Prediction & Real Exam Review Scoring engine.
 *
 * Key universal mark equivalence rules:
 * - 4 marks <-> 5 marks are treated as equivalent (a 4-mark QB question can fill a 5-mark slot & vice versa).
 * - 5 marks <-> 7 marks are treated as equivalent (a 5-mark QB question can fill a 7-mark slot & vice versa).
 * - High priority questions are prioritized and blended with Medium and Low priorities for realistic papers.
 */
object PaperPredictionEngine {

    val CO_OPTIONS = listOf("ANY", "CO1", "CO2", "CO3", "CO4", "CO5")
    val STANDARD_MARKS_OPTIONS = listOf(3, 4, 5, 7)

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }

    fun encodeSlots(slots: List<PredictedPaperSlot>): String = json.encodeToString(slots)

    fun decodeSlots(raw: String): List<PredictedPaperSlot> =
        runCatching { json.decodeFromString<List<PredictedPaperSlot>>(raw) }.getOrDefault(emptyList())

    fun encodeCoPattern(pattern: MidSemCoPattern?): String =
        if (pattern == null) "" else json.encodeToString(pattern)

    fun decodeCoPattern(raw: String): MidSemCoPattern? {
        if (raw.isBlank()) return null
        val env = runCatching { json.decodeFromString<SavedPaperMetadataEnvelope>(raw) }.getOrNull()
        if (env != null && (env.isTopicWise || env.isBlueprint || env.coPattern != null || env.blueprintName.isNotBlank() || env.durationMinutes > 0 || env.instructions.isNotBlank())) {
            return env.coPattern
        }
        return runCatching { json.decodeFromString<MidSemCoPattern>(raw) }.getOrNull()
    }

    fun encodeMetadataEnvelope(result: PredictedPaperResult): String {
        val env = SavedPaperMetadataEnvelope(
            coPattern = result.coPattern,
            isTopicWise = result.isTopicWise,
            isBlueprint = result.isBlueprint,
            blueprintId = result.blueprintId,
            blueprintName = result.blueprintName,
            durationMinutes = result.durationMinutes,
            instructions = result.instructions
        )
        return json.encodeToString(env)
    }

    fun decodeMetadataEnvelope(raw: String): SavedPaperMetadataEnvelope {
        if (raw.isBlank()) return SavedPaperMetadataEnvelope()
        val env = runCatching { json.decodeFromString<SavedPaperMetadataEnvelope>(raw) }.getOrNull()
        if (env != null && (env.isTopicWise || env.isBlueprint || env.coPattern != null || env.blueprintName.isNotBlank() || env.durationMinutes > 0 || env.instructions.isNotBlank())) {
            return env
        }
        val legacy = runCatching { json.decodeFromString<MidSemCoPattern>(raw) }.getOrNull()
        return SavedPaperMetadataEnvelope(coPattern = legacy)
    }

    /** Ready-to-use exam blueprint templates that users can run directly or duplicate & edit. */
    fun builtInBlueprints(): List<PaperBlueprint> = listOf(
        PaperBlueprint(
            id = "builtin_gtu_70",
            name = "GTU Standard 70M",
            description = "Balanced 3M / 4M / 7M structure with OR options in long questions",
            durationMinutes = 150,
            instructions = "Q-1 compulsory. Attempt alternatives where OR is printed.",
            isBuiltIn = true,
            sections = listOf(
                BlueprintSection(id = "gtu_s1", title = "Part A — Short (3M)", instruction = "Attempt all 5", marksPerQuestion = 3, totalQuestions = 5, attemptCount = 5, hasOrChoice = false),
                BlueprintSection(id = "gtu_s2", title = "Part B — Medium (4M)", instruction = "Attempt all 5", marksPerQuestion = 4, totalQuestions = 5, attemptCount = 5, hasOrChoice = false),
                BlueprintSection(id = "gtu_s3", title = "Part C — Long (7M)", instruction = "Each has an OR option", marksPerQuestion = 7, totalQuestions = 5, attemptCount = 5, hasOrChoice = true)
            )
        ),
        PaperBlueprint(
            id = "builtin_midsem_30",
            name = "Mid-Sem 30M",
            description = "Classic 1-hour college mid-sem paper",
            durationMinutes = 60,
            instructions = "Attempt all compulsory questions. Support answers with neat diagrams.",
            isBuiltIn = true,
            sections = listOf(
                BlueprintSection(id = "ms_s1", title = "Section A — Short", instruction = "Attempt any 2 of 3", marksPerQuestion = 3, totalQuestions = 3, attemptCount = 2, hasOrChoice = false, priorityBias = "High"),
                BlueprintSection(id = "ms_s2", title = "Section B — Medium", instruction = "Attempt any 2 of 3", marksPerQuestion = 5, totalQuestions = 3, attemptCount = 2, hasOrChoice = false),
                BlueprintSection(id = "ms_s3", title = "Section C — Descriptive", instruction = "Attempt any 2 of 3", marksPerQuestion = 7, totalQuestions = 3, attemptCount = 2, hasOrChoice = false)
            )
        ),
        PaperBlueprint(
            id = "builtin_quick_20",
            name = "Quick Test 20M",
            description = "Fast 40-min self-test with High-priority focus",
            durationMinutes = 40,
            instructions = "Time yourself strictly. Check answers after completing.",
            isBuiltIn = true,
            sections = listOf(
                BlueprintSection(id = "qt_s1", title = "Short Questions", instruction = "Attempt all 2", marksPerQuestion = 3, totalQuestions = 2, attemptCount = 2, priorityBias = "High"),
                BlueprintSection(id = "qt_s2", title = "Long Questions", instruction = "Attempt all 2", marksPerQuestion = 7, totalQuestions = 2, attemptCount = 2, priorityBias = "High")
            )
        ),
        PaperBlueprint(
            id = "builtin_crash_50",
            name = "High-Priority Crash 50M",
            description = "Only high-impact & PYQ style questions for last-day prep",
            durationMinutes = 90,
            instructions = "Focus on exact definitions, diagrams, and key steps.",
            isBuiltIn = true,
            sections = listOf(
                BlueprintSection(id = "cr_s1", title = "Core Concepts (3M)", instruction = "Attempt all 4", marksPerQuestion = 3, totalQuestions = 4, attemptCount = 4, priorityBias = "High"),
                BlueprintSection(id = "cr_s2", title = "Application (5M)", instruction = "Attempt any 3 of 4", marksPerQuestion = 5, totalQuestions = 4, attemptCount = 3, priorityBias = "High"),
                BlueprintSection(id = "cr_s3", title = "Mastery (7M)", instruction = "Attempt all 3 (OR given)", marksPerQuestion = 7, totalQuestions = 3, attemptCount = 3, hasOrChoice = true, priorityBias = "High")
            )
        )
    )

    /**
     * Parses numeric marks from flexible strings like "4", "4 Marks", "5M", "7 marks", "3-4M".
     * For hyphenated ranges like "3-4M" or "4/5", picks the upper bound (e.g., 4 or 5).
     */
    fun parseMarksInt(raw: String): Int? {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return null
        val nums = Regex("\\d+").findAll(trimmed).mapNotNull { it.value.toIntOrNull() }.filter { it in 1..100 }.toList()
        if (nums.isEmpty()) return null
        return nums.max()
    }

    fun formatMarksBadge(marks: Int): String = "$marks Marks"

    fun normalizeCo(raw: String): String {
        val cleaned = raw.trim().uppercase(Locale.US)
        if (cleaned.isBlank() || cleaned == "ANY" || cleaned == "AUTO") return ""
        val digit = Regex("[1-9]").find(cleaned)?.value
        return if (digit != null && (cleaned.startsWith("CO") || cleaned.length == 1)) {
            "CO$digit"
        } else {
            cleaned.take(6)
        }
    }

    /**
     * Direct equivalence rules requested:
     * - Exact match
     * - 4 marks <-> 5 marks (treated as same)
     * - 5 marks <-> 7 marks (treated as same)
     */
    fun areMarksEquivalent(targetMarks: Int, candidateMarks: Int): Boolean {
        if (targetMarks == candidateMarks) return true
        if ((targetMarks == 4 && candidateMarks == 5) || (targetMarks == 5 && candidateMarks == 4)) return true
        if ((targetMarks == 5 && candidateMarks == 7) || (targetMarks == 7 && candidateMarks == 5)) return true
        return false
    }

    /**
     * Returns (tier, matchQualityCode) for placing a QB question with [candidateMarks] into a [targetMarks] slot.
     * Lower tier = stronger match:
     * - Tier 0: Exact marks match
     * - Tier 1: Official direct equivalence (4<->5 or 5<->7)
     * - Tier 2: Close fallback (e.g., 4m in 7m slot, 3m in 4m slot, or un-marked QB question)
     * - Tier 3: Distant fallback (only used when QB has very few questions)
     */
    fun evaluateMarksMatch(targetMarks: Int, candidateMarks: Int?): Pair<Int, String> {
        if (candidateMarks == null) return 2 to "FALLBACK"
        if (candidateMarks == targetMarks) return 0 to "EXACT"
        if ((targetMarks == 4 && candidateMarks == 5) || (targetMarks == 5 && candidateMarks == 4)) {
            return 1 to "EQUIV_4_5"
        }
        if ((targetMarks == 5 && candidateMarks == 7) || (targetMarks == 7 && candidateMarks == 5)) {
            return 1 to "EQUIV_5_7"
        }
        val diff = abs(targetMarks - candidateMarks)
        return when {
            diff <= 2 || (targetMarks == 7 && candidateMarks == 4) || (targetMarks == 4 && candidateMarks == 7) -> 2 to "FALLBACK"
            else -> 3 to "FALLBACK"
        }
    }

    /**
     * Resolves a question's Course Outcome (CO1..CO5):
     * 1. Explicit `question.co` (e.g. "CO3")
     * 2. Explicit tag containing CO1..CO5 (e.g. "CO2")
     * 3. Linked chapter number 1..5 -> "CO1".."CO5" fallback
     */
    fun resolveQuestionCo(
        question: SubjectQuestionEntity,
        chaptersById: Map<String, SubjectChapterEntity>
    ): String {
        val direct = normalizeCo(question.co)
        if (direct.isNotBlank()) return direct

        val tagMatch = Regex("\\bCO\\s*([1-9])\\b", RegexOption.IGNORE_CASE).find(question.tagsCsv)
        if (tagMatch != null) return "CO${tagMatch.groupValues[1]}"

        val chapNum = question.chapterId?.let { chaptersById[it]?.chapterNumber }
        if (chapNum != null && chapNum in 1..6) return "CO$chapNum"
        return ""
    }

    private fun bloomForMarks(marks: Int): String = when {
        marks <= 3 -> "L1-L2"
        marks <= 5 -> "L3-L4"
        else -> "L4-L6"
    }

    private data class SlotBlueprint(
        val sectionLabel: String,
        val questionNumber: Int,
        val subQuestion: String,
        val optionGroup: String,
        val optionBranch: Int,
        val targetMarks: Int,
        val requiredCo: String = "",
        val allowedChapterIds: Set<String> = emptySet(),
        val priorityBias: String = "",
        val requiredTag: String = "",
        val sectionInstruction: String = "",
        val attemptCount: Int = 0,
        val wholeSubjectOnly: Boolean = false
    )

    private val PYQ_TAG_REGEX = Regex("\\b(pyq|gtu|imp|important|repeat(ed)?|must|top|20(1[5-9]|2[0-9])|winter|summer|mid\\s*sem|final)\\b", RegexOption.IGNORE_CASE)
    private val STOP_WORDS = setOf(
        "the", "and", "for", "with", "that", "this", "from", "what", "when", "where", "which",
        "how", "why", "into", "between", "explain", "define", "write", "describe", "discuss",
        "short", "note", "notes", "give", "state", "list", "show", "about", "differentiate",
        "difference", "compare", "briefly", "detail", "example", "examples", "using", "their"
    )

    private fun extractKeyTokens(text: String): Set<String> =
        text.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length >= 3 && it !in STOP_WORDS }
            .toSet()

    private fun hasPastPaperSignal(question: SubjectQuestionEntity): Boolean =
        PYQ_TAG_REGEX.containsMatchIn(question.tagsCsv) || question.isImportant

    private fun jaccardSimilarity(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val inter = a.intersect(b).size
        if (inter == 0) return 0.0
        val union = a.size + b.size - inter
        return if (union <= 0) 0.0 else inter.toDouble() / union.toDouble()
    }

    /**
     * Filters Question Bank questions by optional selected Chapter IDs and/or COs.
     * Empty sets mean "All Syllabus" (no filtering for that axis).
     */
    fun filterQuestionsByScope(
        questions: List<SubjectQuestionEntity>,
        chapters: List<SubjectChapterEntity>,
        allowedChapterIds: Set<String> = emptySet(),
        allowedCos: Set<String> = emptySet()
    ): List<SubjectQuestionEntity> {
        val normCos = allowedCos.map { normalizeCo(it) }.filter { it.isNotBlank() && it != "ANY" }.toSet()
        if (allowedChapterIds.isEmpty() && normCos.isEmpty()) return questions
        val chaptersById = chapters.associateBy { it.id }
        return questions.filter { q ->
            val chapOk = allowedChapterIds.isEmpty() || (q.chapterId != null && q.chapterId in allowedChapterIds)
            val coOk = normCos.isEmpty() || resolveQuestionCo(q, chaptersById) in normCos
            chapOk && coOk
        }
    }

    private fun buildScopeSuffix(
        chapters: List<SubjectChapterEntity>,
        allowedChapterIds: Set<String>,
        allowedCos: Set<String>
    ): String {
        val normCos = allowedCos.map { normalizeCo(it) }.filter { it.isNotBlank() && it != "ANY" }.sorted()
        val chNums = chapters.filter { it.id in allowedChapterIds }.sortedBy { it.chapterNumber }.map { "Ch ${it.chapterNumber}" }
        val parts = buildList {
            if (normCos.isNotEmpty()) add(normCos.joinToString(", "))
            if (chNums.isNotEmpty()) add(chNums.joinToString(", "))
        }
        return if (parts.isEmpty()) "" else " (${parts.joinToString(" • ")})"
    }

    fun generateMidSemPaper(
        subjectName: String,
        questions: List<SubjectQuestionEntity>,
        chapters: List<SubjectChapterEntity>,
        coPattern: MidSemCoPattern = MidSemCoPattern(),
        priorityMode: PriorityMixMode = PriorityMixMode.HIGH_MIX,
        seed: Long = System.currentTimeMillis(),
        allowedChapterIds: Set<String> = emptySet(),
        allowedCos: Set<String> = emptySet(),
        scoringOptions: PredictionScoringOptions = PredictionScoringOptions(),
        doneQuestionIds: Set<String> = emptySet()
    ): PredictedPaperResult {
        val scopedQuestions = filterQuestionsByScope(questions, chapters, allowedChapterIds, allowedCos)
        val scopeSuffix = buildScopeSuffix(chapters, allowedChapterIds, allowedCos)
        val blueprints = mutableListOf<SlotBlueprint>()
        listOf("Section A", "Section B").forEach { sec ->
            val optGroup = if (sec == "Section A") "SEC_A" else "SEC_B"
            for (qNum in 1..3) {
                blueprints.add(SlotBlueprint(sec, qNum, "A", optGroup, qNum, 3, coPattern.coFor(sec, "A")))
                blueprints.add(SlotBlueprint(sec, qNum, "B", optGroup, qNum, 5, coPattern.coFor(sec, "B")))
                blueprints.add(SlotBlueprint(sec, qNum, "C", optGroup, qNum, 7, coPattern.coFor(sec, "C")))
            }
        }
        return fillBlueprints(
            format = PaperFormatType.MID_SEM_CO,
            title = "$subjectName — Mid-Sem Predicted Paper$scopeSuffix",
            blueprints = blueprints,
            maxScoreableMarks = 60, // Solve ANY 2 of 3 per section (30 + 30)
            totalPrintedMarks = 90, // 2 sections * 3 questions * 15 marks
            questions = scopedQuestions,
            chapters = chapters,
            coPattern = coPattern,
            enforceCo = true,
            priorityMode = priorityMode,
            seed = seed,
            scoringOptions = scoringOptions,
            doneQuestionIds = doneQuestionIds,
            durationMinutes = 90,
            instructions = "Attempt ANY 2 of 3 questions in each section (60 Scoreable / 90 Printed Marks)."
        )
    }

    fun generateGtuFinalPaper(
        subjectName: String,
        questions: List<SubjectQuestionEntity>,
        chapters: List<SubjectChapterEntity>,
        priorityMode: PriorityMixMode = PriorityMixMode.HIGH_MIX,
        seed: Long = System.currentTimeMillis(),
        allowedChapterIds: Set<String> = emptySet(),
        allowedCos: Set<String> = emptySet(),
        scoringOptions: PredictionScoringOptions = PredictionScoringOptions(),
        doneQuestionIds: Set<String> = emptySet()
    ): PredictedPaperResult {
        val scopedQuestions = filterQuestionsByScope(questions, chapters, allowedChapterIds, allowedCos)
        val scopeSuffix = buildScopeSuffix(chapters, allowedChapterIds, allowedCos)
        val blueprints = mutableListOf<SlotBlueprint>()
        // Q-1: compulsory (no option) -> A(3), B(4), C(7) = 14 marks
        blueprints.add(SlotBlueprint("", 1, "A", "", 1, 3))
        blueprints.add(SlotBlueprint("", 1, "B", "", 1, 4))
        blueprints.add(SlotBlueprint("", 1, "C", "", 1, 7))

        // Q-2: option ONLY for C sub-question -> A(3), B(4), C(7) OR C(7) = 21 printed / 14 scoreable
        blueprints.add(SlotBlueprint("", 2, "A", "", 1, 3))
        blueprints.add(SlotBlueprint("", 2, "B", "", 1, 4))
        blueprints.add(SlotBlueprint("", 2, "C", "Q2_C", 1, 7))
        blueprints.add(SlotBlueprint("", 2, "C", "Q2_C", 2, 7))

        // Q-3, Q-4, Q-5: whole question as OR (Option 1 OR Option 2), each A(3), B(4), C(7) = 28 printed / 14 scoreable
        for (qNum in 3..5) {
            val group = "Q$qNum"
            for (branch in 1..2) {
                blueprints.add(SlotBlueprint("", qNum, "A", group, branch, 3))
                blueprints.add(SlotBlueprint("", qNum, "B", group, branch, 4))
                blueprints.add(SlotBlueprint("", qNum, "C", group, branch, 7))
            }
        }

        return fillBlueprints(
            format = PaperFormatType.FINAL_GTU,
            title = "$subjectName — GTU Final Predicted Paper$scopeSuffix",
            blueprints = blueprints,
            maxScoreableMarks = 70, // 5 * 14 marks
            totalPrintedMarks = 119, // 14 + 21 + 28 + 28 + 28
            questions = scopedQuestions,
            chapters = chapters,
            coPattern = null,
            enforceCo = false,
            priorityMode = priorityMode,
            seed = seed,
            scoringOptions = scoringOptions,
            doneQuestionIds = doneQuestionIds,
            durationMinutes = 150,
            instructions = "Q-1 compulsory. Q-2 has OR only in (C). Q-3, Q-4 & Q-5 have full-question OR options."
        )
    }

    /**
     * Generates a Custom Marks predicted paper matching the exact user-entered target marks
     * (or explicit 3m/4m/5m/7m slot counts) with optional Chapter & CO scoping.
     */
    fun generateCustomMarksPaper(
        subjectName: String,
        questions: List<SubjectQuestionEntity>,
        chapters: List<SubjectChapterEntity>,
        spec: CustomPaperSpec,
        priorityMode: PriorityMixMode = PriorityMixMode.HIGH_MIX,
        seed: Long = System.currentTimeMillis(),
        allowedChapterIds: Set<String> = spec.allowedChapterIds,
        allowedCos: Set<String> = spec.allowedCos,
        scoringOptions: PredictionScoringOptions = PredictionScoringOptions(),
        doneQuestionIds: Set<String> = emptySet()
    ): PredictedPaperResult {
        val scopedQuestions = filterQuestionsByScope(questions, chapters, allowedChapterIds, allowedCos)
        val scopeSuffix = buildScopeSuffix(chapters, allowedChapterIds, allowedCos)
        val markSlots = if (spec.hasExplicitCounts) {
            buildList {
                repeat(spec.count3m.coerceIn(0, 30)) { add(3) }
                repeat(spec.count4m.coerceIn(0, 30)) { add(4) }
                repeat(spec.count5m.coerceIn(0, 30)) { add(5) }
                repeat(spec.count7m.coerceIn(0, 30)) { add(7) }
            }
        } else {
            partitionMarksIntoSlots(spec.targetMarks.coerceIn(3, 200))
        }

        val totalMarks = markSlots.sum()
        val blueprints = markSlots.mapIndexed { idx, m ->
            SlotBlueprint(
                sectionLabel = when {
                    m <= 3 -> "Part A — Short"
                    m <= 5 -> "Part B — Medium"
                    else -> "Part C — Descriptive"
                },
                questionNumber = idx + 1,
                subQuestion = "",
                optionGroup = "",
                optionBranch = 1,
                targetMarks = m
            )
        }

        return fillBlueprints(
            format = PaperFormatType.CUSTOM,
            title = "$subjectName — Custom ${totalMarks}M Paper$scopeSuffix",
            blueprints = blueprints,
            maxScoreableMarks = totalMarks,
            totalPrintedMarks = totalMarks,
            questions = scopedQuestions,
            chapters = chapters,
            coPattern = null,
            enforceCo = false,
            priorityMode = priorityMode,
            seed = seed,
            scoringOptions = scoringOptions,
            doneQuestionIds = doneQuestionIds
        )
    }

    /**
     * Generates a Topic-Wise / Chapter-Wise question paper grouped cleanly by each selected
     * chapter (or "Whole Subject"). If [targetTotalMarks] is null or <= 0, includes all matching
     * questions up to [maxAllQuestions].
     */
    fun generateTopicWisePaper(
        subjectName: String,
        questions: List<SubjectQuestionEntity>,
        chapters: List<SubjectChapterEntity>,
        selectedChapterIds: Set<String> = emptySet(),
        includeWholeSubject: Boolean = false,
        requiredTag: String = "",
        targetTotalMarks: Int? = null,
        priorityMode: PriorityMixMode = PriorityMixMode.HIGH_MIX,
        addOrOptions: Boolean = false,
        seed: Long = System.currentTimeMillis(),
        scoringOptions: PredictionScoringOptions = PredictionScoringOptions(),
        doneQuestionIds: Set<String> = emptySet(),
        maxAllQuestions: Int = 60
    ): PredictedPaperResult {
        val sortedChapters = chapters.sortedBy { it.chapterNumber }
        val tagFilter = requiredTag.trim()
        val tagFiltered = if (tagFilter.isBlank()) questions else questions.filter {
            it.tagsCsv.contains(tagFilter, ignoreCase = true) ||
                it.question.contains(tagFilter, ignoreCase = true)
        }

        data class TopicGroup(
            val label: String,
            val chapterIds: Set<String>,
            val pool: List<SubjectQuestionEntity>,
            val wholeSubjectOnly: Boolean = false
        )

        val groups = mutableListOf<TopicGroup>()
        val targetChapters = if (selectedChapterIds.isEmpty()) sortedChapters else sortedChapters.filter { it.id in selectedChapterIds }
        targetChapters.forEach { ch ->
            val chQs = tagFiltered.filter { it.chapterId == ch.id }
            if (chQs.isNotEmpty()) {
                groups += TopicGroup("Ch ${ch.chapterNumber}: ${ch.title}", setOf(ch.id), chQs, wholeSubjectOnly = false)
            }
        }
        val wholeQs = tagFiltered.filter { it.chapterId.isNullOrBlank() }
        if ((includeWholeSubject || selectedChapterIds.isEmpty()) && wholeQs.isNotEmpty()) {
            groups += TopicGroup("Whole Subject / General", emptySet(), wholeQs, wholeSubjectOnly = true)
        }

        if (groups.isEmpty()) {
            return PredictedPaperResult(
                format = PaperFormatType.CUSTOM,
                title = "$subjectName — Topic-Wise Paper",
                totalPrintedMarks = 0,
                maxScoreableMarks = 0,
                priorityMode = priorityMode,
                slots = emptyList(),
                highCount = 0,
                mediumCount = 0,
                lowCount = 0,
                unfilledCount = 0,
                warnings = listOf("No Question Bank items match the selected topics or tag filter."),
                isTopicWise = true
            )
        }

        val blueprints = mutableListOf<SlotBlueprint>()
        var qCounter = 1
        var totalScoreable = 0
        var totalPrinted = 0
        val useAll = targetTotalMarks == null || targetTotalMarks <= 0

        if (useAll) {
            groups.forEach { grp ->
                val groupPool = grp.pool.take(maxAllQuestions.coerceAtLeast(1))
                if (addOrOptions && groupPool.size >= 2) {
                    groupPool.chunked(2).forEach { pair ->
                        val firstMarks = parseMarksInt(pair[0].marks) ?: 5
                        if (pair.size == 2) {
                            val secondMarks = parseMarksInt(pair[1].marks) ?: firstMarks
                            val optGrp = "TW_$qCounter"
                            blueprints += SlotBlueprint(
                                sectionLabel = grp.label,
                                questionNumber = qCounter,
                                subQuestion = "",
                                optionGroup = optGrp,
                                optionBranch = 1,
                                targetMarks = firstMarks,
                                allowedChapterIds = grp.chapterIds,
                                requiredTag = tagFilter,
                                sectionInstruction = "Attempt either option",
                                wholeSubjectOnly = grp.wholeSubjectOnly
                            )
                            blueprints += SlotBlueprint(
                                sectionLabel = grp.label,
                                questionNumber = qCounter,
                                subQuestion = "",
                                optionGroup = optGrp,
                                optionBranch = 2,
                                targetMarks = secondMarks,
                                allowedChapterIds = grp.chapterIds,
                                requiredTag = tagFilter,
                                sectionInstruction = "Attempt either option",
                                wholeSubjectOnly = grp.wholeSubjectOnly
                            )
                            totalScoreable += maxOf(firstMarks, secondMarks)
                            totalPrinted += firstMarks + secondMarks
                        } else {
                            blueprints += SlotBlueprint(
                                sectionLabel = grp.label,
                                questionNumber = qCounter,
                                subQuestion = "",
                                optionGroup = "",
                                optionBranch = 1,
                                targetMarks = firstMarks,
                                allowedChapterIds = grp.chapterIds,
                                requiredTag = tagFilter,
                                sectionInstruction = "Topic Practice",
                                wholeSubjectOnly = grp.wholeSubjectOnly
                            )
                            totalScoreable += firstMarks
                            totalPrinted += firstMarks
                        }
                        qCounter++
                    }
                } else {
                    groupPool.forEach { q ->
                        val m = parseMarksInt(q.marks) ?: 5
                        blueprints += SlotBlueprint(
                            sectionLabel = grp.label,
                            questionNumber = qCounter++,
                            subQuestion = "",
                            optionGroup = "",
                            optionBranch = 1,
                            targetMarks = m,
                            allowedChapterIds = grp.chapterIds,
                            requiredTag = tagFilter,
                            sectionInstruction = "Topic Practice",
                            wholeSubjectOnly = grp.wholeSubjectOnly
                        )
                        totalScoreable += m
                        totalPrinted += m
                    }
                }
            }
        } else {
            val safeTarget = targetTotalMarks!!.coerceIn(3, 250)
            val perGroupBudget = (safeTarget / groups.size).coerceAtLeast(3)
            var remainingBudget = safeTarget
            groups.forEachIndexed { idx, grp ->
                val budget = if (idx == groups.lastIndex) remainingBudget.coerceAtLeast(3) else perGroupBudget
                val markSlots = partitionMarksIntoSlots(budget)
                remainingBudget -= markSlots.sum()
                markSlots.forEach { m ->
                    val optGrp = if (addOrOptions) "TW_$qCounter" else ""
                    blueprints += SlotBlueprint(
                        sectionLabel = grp.label,
                        questionNumber = qCounter,
                        subQuestion = "",
                        optionGroup = optGrp,
                        optionBranch = 1,
                        targetMarks = m,
                        allowedChapterIds = grp.chapterIds,
                        requiredTag = tagFilter,
                        sectionInstruction = if (addOrOptions) "Attempt either option" else "Attempt all",
                        wholeSubjectOnly = grp.wholeSubjectOnly
                    )
                    if (addOrOptions) {
                        blueprints += SlotBlueprint(
                            sectionLabel = grp.label,
                            questionNumber = qCounter,
                            subQuestion = "",
                            optionGroup = optGrp,
                            optionBranch = 2,
                            targetMarks = m,
                            allowedChapterIds = grp.chapterIds,
                            requiredTag = tagFilter,
                            sectionInstruction = "Attempt either option",
                            wholeSubjectOnly = grp.wholeSubjectOnly
                        )
                    }
                    totalScoreable += m
                    totalPrinted += if (addOrOptions) m * 2 else m
                    qCounter++
                }
            }
        }

        val topicSummary = if (selectedChapterIds.isEmpty()) "All Topics" else "${groups.size} Topic(s)"
        val tagSuffix = if (tagFilter.isNotBlank()) " • $tagFilter" else ""
        return fillBlueprints(
            format = PaperFormatType.CUSTOM,
            title = "$subjectName — Topic-Wise ($topicSummary$tagSuffix)",
            blueprints = blueprints,
            maxScoreableMarks = totalScoreable,
            totalPrintedMarks = totalPrinted,
            questions = tagFiltered,
            chapters = chapters,
            coPattern = null,
            enforceCo = false,
            priorityMode = priorityMode,
            seed = seed,
            scoringOptions = scoringOptions,
            doneQuestionIds = doneQuestionIds,
            isTopicWise = true,
            instructions = if (tagFilter.isNotBlank()) "Topic-wise paper filtered by tag \"$tagFilter\"." else "Topic-wise grouped practice paper."
        )
    }

    /**
     * Generates a paper strictly following a user-created or built-in [PaperBlueprint].
     */
    fun generateBlueprintPaper(
        subjectName: String,
        questions: List<SubjectQuestionEntity>,
        chapters: List<SubjectChapterEntity>,
        blueprint: PaperBlueprint,
        priorityMode: PriorityMixMode = PriorityMixMode.HIGH_MIX,
        seed: Long = System.currentTimeMillis(),
        scoringOptions: PredictionScoringOptions = PredictionScoringOptions(),
        doneQuestionIds: Set<String> = emptySet()
    ): PredictedPaperResult {
        val blueprints = mutableListOf<SlotBlueprint>()
        var qNum = 1
        blueprint.sections.forEachIndexed { secIdx, sec ->
            val inst = sec.instruction.ifBlank {
                val base = if (sec.safeAttempt < sec.safeTotal) "Attempt any ${sec.safeAttempt} of ${sec.safeTotal}" else "Attempt all ${sec.safeTotal}"
                if (sec.hasOrChoice) "$base (with OR options)" else base
            }
            for (i in 1..sec.safeTotal) {
                val optGrp = if (sec.hasOrChoice) "BP_S${secIdx}_Q$qNum" else ""
                blueprints += SlotBlueprint(
                    sectionLabel = sec.title.ifBlank { "Section ${secIdx + 1}" },
                    questionNumber = qNum,
                    subQuestion = "",
                    optionGroup = optGrp,
                    optionBranch = 1,
                    targetMarks = sec.safeMarks,
                    requiredCo = normalizeCo(sec.requiredCo),
                    allowedChapterIds = sec.allowedChapterIds,
                    priorityBias = sec.priorityBias.takeUnless { it.equals("ANY", ignoreCase = true) }.orEmpty(),
                    requiredTag = sec.requiredTag.trim(),
                    sectionInstruction = inst,
                    attemptCount = sec.safeAttempt
                )
                if (sec.hasOrChoice) {
                    blueprints += SlotBlueprint(
                        sectionLabel = sec.title.ifBlank { "Section ${secIdx + 1}" },
                        questionNumber = qNum,
                        subQuestion = "",
                        optionGroup = optGrp,
                        optionBranch = 2,
                        targetMarks = sec.safeMarks,
                        requiredCo = normalizeCo(sec.requiredCo),
                        allowedChapterIds = sec.allowedChapterIds,
                        priorityBias = sec.priorityBias.takeUnless { it.equals("ANY", ignoreCase = true) }.orEmpty(),
                        requiredTag = sec.requiredTag.trim(),
                        sectionInstruction = inst,
                        attemptCount = sec.safeAttempt
                    )
                }
                qNum++
            }
        }

        val enforceAnyCo = blueprint.sections.any { normalizeCo(it.requiredCo).isNotBlank() }
        return fillBlueprints(
            format = PaperFormatType.CUSTOM,
            title = "$subjectName — ${blueprint.name}",
            blueprints = blueprints,
            maxScoreableMarks = blueprint.totalScoreableMarks,
            totalPrintedMarks = blueprint.totalPrintedMarks,
            questions = questions,
            chapters = chapters,
            coPattern = null,
            enforceCo = enforceAnyCo,
            priorityMode = priorityMode,
            seed = seed,
            scoringOptions = scoringOptions,
            doneQuestionIds = doneQuestionIds,
            isBlueprint = true,
            blueprintId = blueprint.id,
            blueprintName = blueprint.name,
            durationMinutes = blueprint.durationMinutes,
            instructions = blueprint.instructions
        )
    }

    /**
     * Partitions any target total marks (>= 3) cleanly into standard exam slots (3, 4, 5, 7)
     * whose sum equals [targetMarks] exactly (with a balanced short/medium/long distribution).
     */
    fun partitionMarksIntoSlots(targetMarks: Int): List<Int> {
        val target = targetMarks.coerceAtLeast(3)
        if (target in listOf(3, 4, 5, 7)) return listOf(target)
        if (target == 6) return listOf(3, 3)

        // Exact dynamic programming / greedy-balanced composition prioritizing classic (3, 4, 5, 7) blocks
        val slots = mutableListOf<Int>()
        var rem = target

        // First allocate realistic 14m (3+4+7) or 15m (3+5+7) balanced triplets while rem >= 18
        var toggle = true
        while (rem >= 18) {
            if (toggle) {
                slots.addAll(listOf(3, 5, 7))
                rem -= 15
            } else {
                slots.addAll(listOf(3, 4, 7))
                rem -= 14
            }
            toggle = !toggle
        }

        // Exact lookup for remainder 0..17 using {3, 4, 5, 7}
        val tail = when (rem) {
            0 -> emptyList()
            1 -> { // Adjust last 3 -> 4 if possible
                if (slots.isNotEmpty()) {
                    val idx = slots.indexOfFirst { it == 3 }
                    if (idx >= 0) {
                        slots[idx] = 4
                        emptyList()
                    } else listOf(1)
                } else listOf(1)
            }
            2 -> {
                val idx = slots.indexOfFirst { it == 3 }
                if (idx >= 0) {
                    slots[idx] = 5
                    emptyList()
                } else listOf(2)
            }
            3 -> listOf(3)
            4 -> listOf(4)
            5 -> listOf(5)
            6 -> listOf(3, 3)
            7 -> listOf(7)
            8 -> listOf(4, 4)
            9 -> listOf(4, 5)
            10 -> listOf(3, 7)
            11 -> listOf(4, 7)
            12 -> listOf(5, 7)
            13 -> listOf(3, 5, 5)
            14 -> listOf(3, 4, 7)
            15 -> listOf(3, 5, 7)
            16 -> listOf(4, 5, 7)
            17 -> listOf(3, 7, 7)
            else -> listOf(rem)
        }
        slots.addAll(tail)
        return slots.sorted()
    }

    /**
     * Swaps a single slot's question with the next best unused Question Bank candidate
     * (respecting marks equivalence, CO when applicable, and priority).
     */
    fun swapSlotQuestion(
        slots: List<PredictedPaperSlot>,
        slotId: String,
        questions: List<SubjectQuestionEntity>,
        chapters: List<SubjectChapterEntity>,
        enforceCo: Boolean,
        seed: Long = System.currentTimeMillis(),
        allowedChapterIds: Set<String> = emptySet(),
        allowedCos: Set<String> = emptySet()
    ): List<PredictedPaperSlot> {
        val targetSlot = slots.firstOrNull { it.id == slotId } ?: return slots
        val chaptersById = chapters.associateBy { it.id }
        val usedIds = slots.mapNotNull { it.questionId }.toSet()
        val rng = Random(seed)
        val scoped = filterQuestionsByScope(questions, chapters, allowedChapterIds, allowedCos)

        // Prefer unused questions; if none left, allow any question except the current one
        val pool = scoped.filter { it.id !in usedIds }
            .ifEmpty { scoped.filter { it.id != targetSlot.questionId } }
        if (pool.isEmpty()) return slots

        val picked = pickBestCandidate(
            pool = pool,
            targetMarks = targetSlot.targetMarks,
            requiredCo = if (enforceCo) targetSlot.co else "",
            desiredPriority = null,
            chaptersById = chaptersById,
            rng = rng
        ) ?: return slots

        val (q, matchQuality) = picked
        val chapLabel = q.chapterId?.let { chaptersById[it] }?.let { "Ch ${it.chapterNumber}: ${it.title}" }
            ?: "Whole Subject"
        val resolvedCo = targetSlot.co.ifBlank { resolveQuestionCo(q, chaptersById) }

        return slots.map { slot ->
            if (slot.id != slotId) slot
            else slot.copy(
                questionId = q.id,
                questionText = q.question,
                answerText = q.answer,
                priority = q.priority,
                sourceMarksText = q.marks,
                sourceMarksValue = parseMarksInt(q.marks),
                chapterId = q.chapterId,
                chapterLabel = chapLabel,
                co = resolvedCo,
                matchQuality = matchQuality
            )
        }
    }

    private fun fillBlueprints(
        format: PaperFormatType,
        title: String,
        blueprints: List<SlotBlueprint>,
        maxScoreableMarks: Int,
        totalPrintedMarks: Int,
        questions: List<SubjectQuestionEntity>,
        chapters: List<SubjectChapterEntity>,
        coPattern: MidSemCoPattern?,
        enforceCo: Boolean,
        priorityMode: PriorityMixMode,
        seed: Long,
        scoringOptions: PredictionScoringOptions = PredictionScoringOptions(),
        doneQuestionIds: Set<String> = emptySet(),
        isTopicWise: Boolean = false,
        isBlueprint: Boolean = false,
        blueprintId: String? = null,
        blueprintName: String = "",
        durationMinutes: Int = 0,
        instructions: String = ""
    ): PredictedPaperResult {
        val rng = Random(seed)
        val chaptersById = chapters.associateBy { it.id }
        val remaining = questions.toMutableList()
        val warnings = mutableListOf<String>()
        val usedChapterCounts = mutableMapOf<String, Int>()
        val selectedTokenSets = mutableListOf<Set<String>>()

        if (questions.isEmpty()) {
            warnings.add("Question Bank is empty for this subject. Add or AI-import questions in Q-Bank first.")
        } else if (questions.size < blueprints.size) {
            warnings.add("Question Bank has ${questions.size} question(s) for ${blueprints.size} slots. Remaining slots are left open or need more QB questions.")
        }

        val desiredPriorities = buildDesiredPrioritySchedule(blueprints.size, priorityMode, rng)

        var fallbackCount = 0
        var coRelaxedCount = 0
        var chapterRelaxedCount = 0

        val processingOrder = blueprints.indices.sortedWith(
            compareByDescending<Int> { if (blueprints[it].allowedChapterIds.isNotEmpty() || blueprints[it].wholeSubjectOnly) 1 else 0 }
                .thenByDescending { if (blueprints[it].requiredTag.isNotBlank()) 1 else 0 }
                .thenByDescending { blueprints[it].targetMarks }
                .thenByDescending { if ((enforceCo || blueprints[it].requiredCo.isNotBlank()) && blueprints[it].requiredCo.isNotBlank()) 1 else 0 }
                .thenBy { it }
        )

        val slotArray = arrayOfNulls<PredictedPaperSlot>(blueprints.size)
        for (idx in processingOrder) {
            val bp = blueprints[idx]
            val slotScopedPool = remaining.filter { q ->
                val chOk = when {
                    bp.wholeSubjectOnly -> q.chapterId.isNullOrBlank()
                    bp.allowedChapterIds.isNotEmpty() -> q.chapterId != null && q.chapterId in bp.allowedChapterIds
                    else -> true
                }
                val tagOk = bp.requiredTag.isBlank() ||
                    q.tagsCsv.contains(bp.requiredTag, ignoreCase = true) ||
                    q.question.contains(bp.requiredTag, ignoreCase = true)
                chOk && tagOk
            }
            val effectivePool = if (slotScopedPool.isNotEmpty()) {
                slotScopedPool
            } else if (bp.allowedChapterIds.isNotEmpty() || bp.wholeSubjectOnly || bp.requiredTag.isNotBlank()) {
                // Only fall back when the blueprint isn't strictly topic-wise; topic-wise keeps missing slots obvious
                if (isTopicWise) emptyList() else {
                    chapterRelaxedCount++
                    remaining
                }
            } else {
                remaining
            }

            val desiredPrio = bp.priorityBias.ifBlank { desiredPriorities.getOrNull(idx).orEmpty() }.ifBlank { null }
            val picked = pickBestCandidate(
                pool = effectivePool,
                targetMarks = bp.targetMarks,
                requiredCo = if (enforceCo || bp.requiredCo.isNotBlank()) bp.requiredCo else "",
                desiredPriority = desiredPrio,
                chaptersById = chaptersById,
                rng = rng,
                scoringOptions = scoringOptions,
                doneQuestionIds = doneQuestionIds,
                usedChapterCounts = usedChapterCounts,
                selectedTokenSets = selectedTokenSets
            )

            slotArray[idx] = if (picked == null) {
                PredictedPaperSlot(
                    id = "slot_${idx + 1}_${UUID.randomUUID().toString().take(6)}",
                    sectionLabel = bp.sectionLabel,
                    questionNumber = bp.questionNumber,
                    subQuestion = bp.subQuestion,
                    optionGroup = bp.optionGroup,
                    optionBranch = bp.optionBranch,
                    targetMarks = bp.targetMarks,
                    co = bp.requiredCo,
                    bloomLevel = bloomForMarks(bp.targetMarks),
                    questionId = null,
                    questionText = "No unused Question Bank item available for this ${bp.targetMarks}-mark slot.",
                    matchQuality = "UNFILLED",
                    sectionInstruction = bp.sectionInstruction,
                    attemptCount = bp.attemptCount,
                    matchReason = "Needs Q",
                    confidencePercent = 0
                )
            } else {
                val (q, quality) = picked
                remaining.removeAll { it.id == q.id }
                q.chapterId?.let { cid -> usedChapterCounts[cid] = (usedChapterCounts[cid] ?: 0) + 1 }
                selectedTokenSets += extractKeyTokens(q.question)
                if (quality == "FALLBACK") fallbackCount++
                val qCo = resolveQuestionCo(q, chaptersById)
                if ((enforceCo || bp.requiredCo.isNotBlank()) && bp.requiredCo.isNotBlank() && bp.requiredCo != "ANY" && qCo != bp.requiredCo) {
                    coRelaxedCount++
                }
                val chapLabel = q.chapterId?.let { chaptersById[it] }?.let { "Ch ${it.chapterNumber}: ${it.title}" }
                    ?: "Whole Subject"
                val reasonParts = buildList {
                    when (quality) {
                        "EXACT" -> add("Exact ${bp.targetMarks}M")
                        "EQUIV_4_5" -> add("Equiv 4M↔5M")
                        "EQUIV_5_7" -> add("Equiv 5M↔7M")
                        else -> add("Closest fit")
                    }
                    if (q.priority.equals("High", true)) add("High")
                    if (hasPastPaperSignal(q)) add("PYQ/IMP")
                    if (scoringOptions.balanceChapters && (q.chapterId != null) && (usedChapterCounts[q.chapterId] ?: 0) == 1) {
                        add("Fresh Unit")
                    }
                }
                val confidence = computeConfidencePercent(
                    quality = quality,
                    question = q,
                    coMatches = bp.requiredCo.isBlank() || qCo.equals(bp.requiredCo, true),
                    isFreshChapter = q.chapterId != null && (usedChapterCounts[q.chapterId] ?: 0) == 1
                )
                PredictedPaperSlot(
                    id = "slot_${idx + 1}_${UUID.randomUUID().toString().take(6)}",
                    sectionLabel = bp.sectionLabel,
                    questionNumber = bp.questionNumber,
                    subQuestion = bp.subQuestion,
                    optionGroup = bp.optionGroup,
                    optionBranch = bp.optionBranch,
                    targetMarks = bp.targetMarks,
                    co = bp.requiredCo.ifBlank { qCo },
                    bloomLevel = bloomForMarks(bp.targetMarks),
                    questionId = q.id,
                    questionText = q.question,
                    answerText = q.answer,
                    priority = q.priority,
                    sourceMarksText = q.marks,
                    sourceMarksValue = parseMarksInt(q.marks),
                    chapterId = q.chapterId,
                    chapterLabel = chapLabel,
                    matchQuality = quality,
                    matchReason = reasonParts.joinToString(" • "),
                    confidencePercent = confidence,
                    sectionInstruction = bp.sectionInstruction,
                    attemptCount = bp.attemptCount
                )
            }
        }
        val filledSlots = slotArray.filterNotNull()

        if (coRelaxedCount > 0) {
            warnings.add("$coRelaxedCount slot(s) used questions from other COs/chapters because matching CO questions ran out in Q-Bank.")
        }
        if (chapterRelaxedCount > 0) {
            warnings.add("$chapterRelaxedCount blueprint slot(s) drew from the full Q-Bank because the scoped chapter/tag ran out of unused questions.")
        }
        if (fallbackCount > 0) {
            warnings.add("$fallbackCount slot(s) used closest-marks fallback questions. Edit question marks in Q-Bank for tighter matching.")
        }

        return PredictedPaperResult(
            format = format,
            title = title,
            totalPrintedMarks = totalPrintedMarks,
            maxScoreableMarks = maxScoreableMarks,
            priorityMode = priorityMode,
            coPattern = coPattern,
            slots = filledSlots,
            highCount = filledSlots.count { it.questionId != null && it.priority.equals("High", ignoreCase = true) },
            mediumCount = filledSlots.count { it.questionId != null && it.priority.equals("Medium", ignoreCase = true) },
            lowCount = filledSlots.count { it.questionId != null && it.priority.equals("Low", ignoreCase = true) },
            unfilledCount = filledSlots.count { it.questionId == null },
            warnings = warnings,
            isTopicWise = isTopicWise,
            isBlueprint = isBlueprint,
            blueprintId = blueprintId,
            blueprintName = blueprintName,
            durationMinutes = durationMinutes,
            instructions = instructions
        )
    }

    private fun computeConfidencePercent(
        quality: String,
        question: SubjectQuestionEntity,
        coMatches: Boolean,
        isFreshChapter: Boolean
    ): Int {
        var score = when (quality) {
            "EXACT" -> 76
            "EQUIV_4_5", "EQUIV_5_7" -> 66
            else -> 48
        }
        if (coMatches) score += 6
        if (question.priority.equals("High", true)) score += 9
        else if (question.priority.equals("Medium", true)) score += 4
        if (hasPastPaperSignal(question)) score += 7
        if (isFreshChapter) score += 3
        return score.coerceIn(30, 99)
    }

    private fun buildDesiredPrioritySchedule(
        slotCount: Int,
        mode: PriorityMixMode,
        rng: Random
    ): List<String?> {
        if (slotCount <= 0) return emptyList()
        return when (mode) {
            PriorityMixMode.HIGH_FIRST -> List(slotCount) { "High" }
            PriorityMixMode.HIGH_MIX -> {
                // ~60% High, ~28% Medium, ~12% Low — shuffled so every section gets a realistic blend
                val highN = (slotCount * 0.60).roundToInt().coerceAtLeast(1)
                val medN = (slotCount * 0.28).roundToInt()
                val lowN = (slotCount - highN - medN).coerceAtLeast(0)
                (List(highN) { "High" } + List(medN) { "Medium" } + List(lowN) { "Low" })
                    .take(slotCount)
                    .shuffled(rng)
            }
            PriorityMixMode.EVEN_MIX -> {
                val base = slotCount / 3
                val rem = slotCount % 3
                (List(base + if (rem > 0) 1 else 0) { "High" } +
                    List(base + if (rem > 1) 1 else 0) { "Medium" } +
                    List(base) { "Low" })
                    .shuffled(rng)
            }
        }
    }

    private fun pickBestCandidate(
        pool: List<SubjectQuestionEntity>,
        targetMarks: Int,
        requiredCo: String,
        desiredPriority: String?,
        chaptersById: Map<String, SubjectChapterEntity>,
        rng: Random,
        scoringOptions: PredictionScoringOptions = PredictionScoringOptions(),
        doneQuestionIds: Set<String> = emptySet(),
        usedChapterCounts: Map<String, Int> = emptyMap(),
        selectedTokenSets: List<Set<String>> = emptyList()
    ): Pair<SubjectQuestionEntity, String>? {
        if (pool.isEmpty()) return null
        val normReqCo = normalizeCo(requiredCo)

        data class ScoredCandidate(
            val question: SubjectQuestionEntity,
            val coPenalty: Int,
            val marksTier: Int,
            val similarityPenalty: Int,
            val masteryPenalty: Int,
            val priorityPenalty: Int,
            val chapterRepeatPenalty: Int,
            val pyqBonus: Int,
            val tieBreaker: Double,
            val matchQuality: String
        )

        val scored = pool.map { q ->
            val qMarks = parseMarksInt(q.marks)
            val (rawTier, rawQuality) = evaluateMarksMatch(targetMarks, qMarks)
            val (marksTier, quality) = if (!scoringOptions.allowMarksEquivalence && rawTier == 1) {
                2 to "FALLBACK"
            } else {
                rawTier to rawQuality
            }
            val qCo = resolveQuestionCo(q, chaptersById)
            val coPenalty = if (normReqCo.isBlank()) {
                0
            } else if (qCo.equals(normReqCo, ignoreCase = true)) {
                0
            } else if (qCo.isBlank()) {
                1
            } else {
                2
            }

            val prioPenalty = when {
                desiredPriority == null -> when (q.priority.lowercase(Locale.US)) {
                    "high" -> 0
                    "medium" -> 1
                    else -> 2
                }
                q.priority.equals(desiredPriority, ignoreCase = true) -> 0
                q.priority.equals("High", ignoreCase = true) -> 1
                q.priority.equals("Medium", ignoreCase = true) -> 2
                else -> 3
            }

            val simPenalty = if (scoringOptions.avoidSimilarWording && selectedTokenSets.isNotEmpty()) {
                val toks = extractKeyTokens(q.question)
                val maxSim = selectedTokenSets.maxOfOrNull { jaccardSimilarity(toks, it) } ?: 0.0
                if (maxSim >= 0.65) 1 else 0
            } else 0

            val masteryPenalty = if (scoringOptions.preferUnmastered && q.id in doneQuestionIds) 1 else 0
            val chapterRepeatPenalty = if (scoringOptions.balanceChapters && q.chapterId != null) {
                usedChapterCounts[q.chapterId] ?: 0
            } else 0
            val pyqBonus = if (scoringOptions.boostPastPaperTags && hasPastPaperSignal(q)) 0 else 1

            ScoredCandidate(
                question = q,
                coPenalty = coPenalty,
                marksTier = marksTier,
                similarityPenalty = simPenalty,
                masteryPenalty = masteryPenalty,
                priorityPenalty = prioPenalty,
                chapterRepeatPenalty = chapterRepeatPenalty,
                pyqBonus = pyqBonus,
                tieBreaker = rng.nextDouble(),
                matchQuality = quality
            )
        }

        val best = scored.minWith(
            compareBy<ScoredCandidate>(
                { it.coPenalty },
                { it.marksTier },
                { it.similarityPenalty },
                { it.masteryPenalty },
                { it.priorityPenalty },
                { it.chapterRepeatPenalty },
                { it.pyqBonus },
                { it.tieBreaker }
            )
        )
        return best.question to best.matchQuality
    }

    fun toEntity(
        subjectId: String,
        result: PredictedPaperResult,
        existingId: String? = null,
        semesterId: String = ""
    ): PredictedPaperEntity {
        val now = System.currentTimeMillis()
        val encodedMeta = if (result.isTopicWise || result.isBlueprint || result.durationMinutes > 0 || result.instructions.isNotBlank()) {
            encodeMetadataEnvelope(result)
        } else {
            encodeCoPattern(result.coPattern)
        }
        return PredictedPaperEntity(
            id = existingId ?: "paper_${UUID.randomUUID().toString().take(10)}",
            semesterId = semesterId,
            subjectId = subjectId,
            title = result.title,
            paperType = result.format.code,
            totalPrintedMarks = result.totalPrintedMarks,
            maxScoreableMarks = result.maxScoreableMarks,
            priorityMode = result.priorityMode.code,
            coMappingJson = encodedMeta,
            slotsJson = encodeSlots(result.slots),
            createdAt = now,
            updatedAt = now
        )
    }
}

/**
 * Real Exam Review question scaffolding & exact score calculation for Mid-Sem (60m),
 * Final GTU (70m), and Custom exams. Guarantees total scored never overflows max scoreable
 * marks even when optional/OR branches are filled.
 */
object ExamReviewScoring {

    val PERFORMANCE_TAGS = listOf("Nailed", "Partial", "Tough", "Forgot", "Out of Syllabus")

    fun scaffoldQuestions(format: PaperFormatType, reviewId: String): List<ExamReviewQuestionEntity> {
        val now = System.currentTimeMillis()
        val list = mutableListOf<ExamReviewQuestionEntity>()
        var order = 0

        when (format) {
            PaperFormatType.MID_SEM_CO -> {
                listOf("Section A", "Section B").forEach { sec ->
                    val optGroup = if (sec == "Section A") "SEC_A" else "SEC_B"
                    for (qNum in 1..3) {
                        // Default Q1 & Q2 attempted, Q3 optional (solve any 2 of 3)
                        val defaultAttempted = qNum <= 2
                        listOf("A" to 3.0, "B" to 5.0, "C" to 7.0).forEach { (sub, marks) ->
                            list.add(
                                ExamReviewQuestionEntity(
                                    id = "erq_${UUID.randomUUID().toString().take(10)}",
                                    reviewId = reviewId,
                                    sortOrder = order++,
                                    sectionLabel = sec,
                                    questionNumber = qNum,
                                    subQuestion = sub,
                                    optionGroup = optGroup,
                                    optionBranch = qNum,
                                    questionText = "",
                                    maxMarks = marks,
                                    attempted = defaultAttempted,
                                    marksScored = 0.0,
                                    updatedAt = now
                                )
                            )
                        }
                    }
                }
            }

            PaperFormatType.FINAL_GTU -> {
                // Q-1 (compulsory, no OR)
                listOf("A" to 3.0, "B" to 4.0, "C" to 7.0).forEach { (sub, marks) ->
                    list.add(
                        ExamReviewQuestionEntity(
                            id = "erq_${UUID.randomUUID().toString().take(10)}",
                            reviewId = reviewId,
                            sortOrder = order++,
                            sectionLabel = "",
                            questionNumber = 1,
                            subQuestion = sub,
                            optionGroup = "",
                            optionBranch = 1,
                            maxMarks = marks,
                            attempted = true,
                            updatedAt = now
                        )
                    )
                }
                // Q-2 (OR only for C)
                list.add(
                    ExamReviewQuestionEntity(
                        id = "erq_${UUID.randomUUID().toString().take(10)}",
                        reviewId = reviewId,
                        sortOrder = order++,
                        questionNumber = 2,
                        subQuestion = "A",
                        maxMarks = 3.0,
                        attempted = true,
                        updatedAt = now
                    )
                )
                list.add(
                    ExamReviewQuestionEntity(
                        id = "erq_${UUID.randomUUID().toString().take(10)}",
                        reviewId = reviewId,
                        sortOrder = order++,
                        questionNumber = 2,
                        subQuestion = "B",
                        maxMarks = 4.0,
                        attempted = true,
                        updatedAt = now
                    )
                )
                list.add(
                    ExamReviewQuestionEntity(
                        id = "erq_${UUID.randomUUID().toString().take(10)}",
                        reviewId = reviewId,
                        sortOrder = order++,
                        questionNumber = 2,
                        subQuestion = "C",
                        optionGroup = "Q2_C",
                        optionBranch = 1,
                        maxMarks = 7.0,
                        attempted = true,
                        updatedAt = now
                    )
                )
                list.add(
                    ExamReviewQuestionEntity(
                        id = "erq_${UUID.randomUUID().toString().take(10)}",
                        reviewId = reviewId,
                        sortOrder = order++,
                        questionNumber = 2,
                        subQuestion = "C",
                        optionGroup = "Q2_C",
                        optionBranch = 2,
                        maxMarks = 7.0,
                        attempted = false,
                        updatedAt = now
                    )
                )
                // Q-3, Q-4, Q-5 (whole question OR: Opt 1 vs Opt 2)
                for (qNum in 3..5) {
                    for (branch in 1..2) {
                        listOf("A" to 3.0, "B" to 4.0, "C" to 7.0).forEach { (sub, marks) ->
                            list.add(
                                ExamReviewQuestionEntity(
                                    id = "erq_${UUID.randomUUID().toString().take(10)}",
                                    reviewId = reviewId,
                                    sortOrder = order++,
                                    questionNumber = qNum,
                                    subQuestion = sub,
                                    optionGroup = "Q$qNum",
                                    optionBranch = branch,
                                    maxMarks = marks,
                                    attempted = branch == 1,
                                    updatedAt = now
                                )
                            )
                        }
                    }
                }
            }

            PaperFormatType.CUSTOM -> {
                // Start with 3 clean editable questions
                listOf(3.0, 5.0, 7.0).forEachIndexed { idx, marks ->
                    list.add(
                        ExamReviewQuestionEntity(
                            id = "erq_${UUID.randomUUID().toString().take(10)}",
                            reviewId = reviewId,
                            sortOrder = order++,
                            questionNumber = idx + 1,
                            subQuestion = "",
                            maxMarks = marks,
                            attempted = true,
                            updatedAt = now
                        )
                    )
                }
            }
        }
        return list
    }

    fun calculateScore(
        format: PaperFormatType,
        questions: List<ExamReviewQuestionEntity>,
        customMaxScoreable: Double = 0.0
    ): ExamScoreSummary {
        fun clamped(q: ExamReviewQuestionEntity): Double =
            if (!q.attempted) 0.0 else q.marksScored.coerceIn(0.0, q.maxMarks.coerceAtLeast(0.0))

        val totalPrinted = questions.sumOf { it.maxMarks.coerceAtLeast(0.0) }
        val attemptedCount = questions.count { it.attempted }

        val breakdown = mutableListOf<Pair<String, String>>()
        val (scored, maxScoreable) = when (format) {
            PaperFormatType.MID_SEM_CO -> {
                // Mid-Sem: Section A (best 2 of 3 questions = max 30) + Section B (best 2 of 3 = max 30)
                val secA = questions.filter { it.sectionLabel.contains("A", ignoreCase = true) }
                val secB = questions.filter { it.sectionLabel.contains("B", ignoreCase = true) }
                val other = questions.filter {
                    !it.sectionLabel.contains("A", ignoreCase = true) && !it.sectionLabel.contains("B", ignoreCase = true)
                }

                fun scoreSectionBestTwo(secQs: List<ExamReviewQuestionEntity>): Pair<Double, Double> {
                    if (secQs.isEmpty()) return 0.0 to 0.0
                    val byQ = secQs.groupBy { it.questionNumber }
                    val qScores = byQ.values.map { qs -> qs.sumOf { clamped(it) } }.sortedDescending()
                    val qMaxes = byQ.values.map { qs -> qs.sumOf { it.maxMarks.coerceAtLeast(0.0) } }.sortedDescending()
                    val bestTwoScore = qScores.take(2).sum()
                    val bestTwoMax = qMaxes.take(2).sum()
                    return bestTwoScore.coerceAtMost(bestTwoMax) to bestTwoMax
                }

                val (aScore, aMax) = scoreSectionBestTwo(secA)
                val (bScore, bMax) = scoreSectionBestTwo(secB)
                val otherScore = other.sumOf { clamped(it) }
                val otherMax = other.sumOf { it.maxMarks.coerceAtLeast(0.0) }

                if (secA.isNotEmpty()) breakdown.add("Section A (Best 2)" to "${formatScoreNum(aScore)} / ${formatScoreNum(aMax)}")
                if (secB.isNotEmpty()) breakdown.add("Section B (Best 2)" to "${formatScoreNum(bScore)} / ${formatScoreNum(bMax)}")

                val computedMax = if (customMaxScoreable > 0.0) customMaxScoreable
                else (aMax + bMax + otherMax).takeIf { it > 0.0 } ?: 60.0
                (aScore + bScore + otherScore).coerceIn(0.0, computedMax) to computedMax
            }

            PaperFormatType.FINAL_GTU -> {
                // GTU Final: Q1 compulsory; Q2 A+B+max(C1,C2); Q3/Q4/Q5 max(Opt1, Opt2)
                val byQ = questions.groupBy { it.questionNumber }.toSortedMap()
                var sumScored = 0.0
                var sumMax = 0.0

                byQ.forEach { (qNum, qs) ->
                    val groupedByOpt = qs.groupBy { it.optionGroup }
                    var qScored = 0.0
                    var qMax = 0.0
                    groupedByOpt.forEach { (optGroup, groupQs) ->
                        if (optGroup.isBlank()) {
                            qScored += groupQs.sumOf { clamped(it) }
                            qMax += groupQs.sumOf { it.maxMarks.coerceAtLeast(0.0) }
                        } else {
                            // OR group: take best single branch so OR options never double-count
                            val byBranch = groupQs.groupBy { it.optionBranch }
                            val bestBranchScore = byBranch.values.maxOfOrNull { bQs -> bQs.sumOf { clamped(it) } } ?: 0.0
                            val bestBranchMax = byBranch.values.maxOfOrNull { bQs -> bQs.sumOf { it.maxMarks.coerceAtLeast(0.0) } } ?: 0.0
                            qScored += bestBranchScore.coerceAtMost(bestBranchMax)
                            qMax += bestBranchMax
                        }
                    }
                    breakdown.add("Q-$qNum" to "${formatScoreNum(qScored)} / ${formatScoreNum(qMax)}")
                    sumScored += qScored
                    sumMax += qMax
                }

                val computedMax = if (customMaxScoreable > 0.0) customMaxScoreable
                else sumMax.takeIf { it > 0.0 } ?: 70.0
                sumScored.coerceIn(0.0, computedMax) to computedMax
            }

            PaperFormatType.CUSTOM -> {
                val rawScored = questions.sumOf { clamped(it) }
                val computedMax = if (customMaxScoreable > 0.0) customMaxScoreable
                else totalPrinted.takeIf { it > 0.0 } ?: 0.0
                val clampedScored = if (computedMax > 0.0) rawScored.coerceIn(0.0, computedMax) else rawScored
                clampedScored to computedMax
            }
        }

        val pct = if (maxScoreable > 0.0) ((scored / maxScoreable) * 100.0).coerceIn(0.0, 100.0) else 0.0
        return ExamScoreSummary(
            format = format,
            totalScored = scored,
            maxScoreable = maxScoreable,
            totalPrinted = totalPrinted,
            attemptedCount = attemptedCount,
            totalQuestionsCount = questions.size,
            percentage = pct,
            sectionBreakdown = breakdown
        )
    }

    fun formatScoreNum(v: Double): String {
        val roundedInt = v.roundToInt()
        return if (abs(v - roundedInt) < 0.001) roundedInt.toString()
        else String.format(Locale.US, "%.1f", v)
    }
}

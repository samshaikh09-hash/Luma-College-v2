package io.github.impostor343.luma.domain

import io.github.impostor343.luma.data.db.SubjectQuestionEntity
import java.util.Locale
import kotlin.math.roundToInt

data class RecallGradeResult(
    val scorePercent: Int,
    val matchedKeywords: List<String>,
    val missedKeywords: List<String>,
    val suggestedRating: String, // "AGAIN", "GOOD", "EASY"
    val verdict: String
)

data class ClozePart(
    val text: String,
    val isBlank: Boolean,
    val blankIndex: Int = -1
)

data class PlannedTimeSlot(
    val questionId: String,
    val startOffsetMinutes: Int,
    val durationMinutes: Int,
    val breakBeforeMinutes: Int = 0
)

/**
 * Pure offline intelligence for LUMA's Full-Screen Flashcard Studio.
 * Zero Android framework dependencies so every feature is 100% JVM unit-testable.
 */
object FlashcardSmartEngine {

    private val PYQ_SIGNAL = Regex(
        "\\b(pyq|gtu|imp|important|repeat(ed)?|must|top|20(1[5-9]|2[0-9])|winter|summer|mid\\s*sem|final)\\b",
        RegexOption.IGNORE_CASE
    )

    private val STOP_WORDS = setOf(
        "the", "and", "for", "with", "that", "this", "from", "what", "when", "where", "which",
        "how", "why", "into", "about", "your", "have", "has", "had", "was", "were", "are",
        "will", "can", "may", "not", "but", "all", "any", "each", "more", "most", "some",
        "such", "only", "also", "very", "just", "than", "then", "them", "they", "their",
        "there", "here", "used", "using", "uses", "make", "makes", "made", "does", "done",
        "give", "given", "show", "shown", "between", "explain", "define", "write", "describe",
        "discuss", "state", "list", "brief", "short", "note", "notes", "answer", "example",
        "examples", "following", "called", "known", "like", "type", "types", "form", "forms",
        "part", "parts", "step", "steps", "time", "data", "over", "under", "both", "same",
        "must", "should", "would", "could", "being", "been", "other", "another", "first",
        "second", "third", "one", "two", "three"
    )

    /** Extracts meaningful technical keywords in appearance order (deduped, lowercased display kept). */
    fun extractKeywords(text: String, maxCount: Int = 12): List<String> {
        if (text.isBlank()) return emptyList()
        val seen = linkedSetOf<String>()
        val result = mutableListOf<String>()
        val matches = Regex("[A-Za-z][A-Za-z0-9_+-]{2,}").findAll(text)
        for (m in matches) {
            val raw = m.value.trim('+', '-', '_')
            val lower = raw.lowercase(Locale.US)
            if (lower.length < 3 || lower in STOP_WORDS || lower in seen) continue
            seen += lower
            result += raw
            if (result.size >= maxCount) break
        }
        return result
    }

    /**
     * Grades a student's typed active-recall attempt against the saved answer using
     * technical keyword coverage (with light stem/prefix tolerance).
     */
    fun scoreRecall(userAttempt: String, referenceAnswer: String): RecallGradeResult {
        val targetKeywords = extractKeywords(referenceAnswer, maxCount = 12)
        if (targetKeywords.isEmpty()) {
            val typed = extractKeywords(userAttempt, maxCount = 6)
            return RecallGradeResult(
                scorePercent = if (typed.isNotEmpty()) 60 else 0,
                matchedKeywords = typed,
                missedKeywords = emptyList(),
                suggestedRating = if (typed.isNotEmpty()) "GOOD" else "AGAIN",
                verdict = if (typed.isNotEmpty()) "No saved answer to compare — check your points." else "Try writing at least a few key terms."
            )
        }
        val attemptLower = userAttempt.lowercase(Locale.US)
        val attemptTokens = extractKeywords(userAttempt, maxCount = 40).map { it.lowercase(Locale.US) }

        val matched = mutableListOf<String>()
        val missed = mutableListOf<String>()
        for (kw in targetKeywords) {
            val lk = kw.lowercase(Locale.US)
            val stem = if (lk.length >= 5) lk.take(lk.length - 1) else lk
            val hit = attemptLower.contains(lk) || attemptTokens.any { tok ->
                tok == lk || (stem.length >= 4 && (tok.startsWith(stem) || lk.startsWith(tok.take(4.coerceAtLeast(tok.length - 1)))))
            }
            if (hit) matched += kw else missed += kw
        }

        val pct = ((matched.size.toFloat() / targetKeywords.size.toFloat()) * 100f).roundToInt().coerceIn(0, 100)
        val (rating, verdict) = when {
            pct >= 70 -> "EASY" to "Strong Recall! Ready to mark Done."
            pct >= 35 -> "GOOD" to "Partial Recall — review the missed terms."
            else -> "AGAIN" to "Needs another pass — study the highlighted keywords."
        }
        return RecallGradeResult(
            scorePercent = pct,
            matchedKeywords = matched,
            missedKeywords = missed,
            suggestedRating = rating,
            verdict = verdict
        )
    }

    /**
     * Converts an answer into interactive fill-in-the-blank segments by blanking out
     * up to [maxBlanks] key technical words spaced evenly through the text.
     */
    fun buildClozeParts(answer: String, maxBlanks: Int = 6): List<ClozePart> {
        val trimmed = answer.trim()
        if (trimmed.isBlank()) return emptyList()
        val wordRegex = Regex("[A-Za-z][A-Za-z0-9_+-]{3,}")
        val candidates = wordRegex.findAll(trimmed)
            .filter { m -> m.value.lowercase(Locale.US) !in STOP_WORDS }
            .toList()
        if (candidates.isEmpty()) return listOf(ClozePart(trimmed, isBlank = false))

        val desired = maxBlanks.coerceIn(1, candidates.size)
        val step = candidates.size.toFloat() / desired.toFloat()
        val chosen = (0 until desired)
            .map { i -> candidates[(i * step).toInt().coerceIn(0, candidates.lastIndex)] }
            .distinctBy { it.range.first }

        val parts = mutableListOf<ClozePart>()
        var cursor = 0
        chosen.forEachIndexed { blankIdx, match ->
            if (match.range.first > cursor) {
                parts += ClozePart(trimmed.substring(cursor, match.range.first), isBlank = false)
            }
            parts += ClozePart(match.value, isBlank = true, blankIndex = blankIdx)
            cursor = match.range.last + 1
        }
        if (cursor < trimmed.length) {
            parts += ClozePart(trimmed.substring(cursor), isBlank = false)
        }
        return parts
    }

    /**
     * Splits an answer into concise checkable rubric bullet points so students can
     * tick off what they actually recalled aloud on long 5M/7M questions.
     */
    fun extractRubricPoints(answer: String, maxPoints: Int = 8): List<String> {
        val cleaned = answer.trim()
        if (cleaned.isBlank()) return emptyList()
        val lineSplits = cleaned.lines()
            .map { it.trim().replace(Regex("^([•\\-*]|\\d+[.)])\\s*"), "").trim() }
            .filter { it.length >= 6 }

        val base = if (lineSplits.size >= 2) {
            lineSplits
        } else {
            cleaned.split(Regex("(?<=[.!?])\\s+|;\\s+"))
                .map { it.trim() }
                .filter { it.length >= 8 }
        }
        return base.take(maxPoints).ifEmpty { listOf(cleaned.take(140)) }
    }

    /**
     * Computes a 0..99 exam impact score combining priority, marks weight, PYQ/IMP tags,
     * important star, mastery weakness, and due status.
     */
    fun computeExamImpactScore(
        question: SubjectQuestionEntity,
        checkState: QuestionCheckState?,
        now: Long = System.currentTimeMillis()
    ): Int {
        var score = 38
        score += when (question.priority.lowercase(Locale.US)) {
            "high" -> 26
            "medium" -> 14
            else -> 4
        }
        val marks = PaperPredictionEngine.parseMarksInt(question.marks) ?: 0
        score += when {
            marks >= 7 -> 14
            marks >= 5 -> 10
            marks >= 4 -> 7
            marks >= 3 -> 4
            else -> 0
        }
        if (question.isImportant) score += 8
        if (PYQ_SIGNAL.containsMatchIn(question.tagsCsv) || PYQ_SIGNAL.containsMatchIn(question.question)) {
            score += 11
        }
        if (checkState?.confidence == 1) score += 10
        if (checkState?.isBookmarked == true) score += 5
        if (!question.isRevised && checkState?.isDone != true) score += 6
        if (checkState != null && checkState.isDone) score -= 18
        if (checkState != null && checkState.nextReviewAt > now && checkState.isDone) score -= 10
        return score.coerceIn(10, 99)
    }

    /** Builds a clean copyable cheat-sheet summarizing missed/pinned cards. */
    fun buildCheatSheet(
        subjectName: String,
        questions: List<SubjectQuestionEntity>,
        checkStates: Map<String, QuestionCheckState>
    ): String {
        if (questions.isEmpty()) return "$subjectName — Quick Cheat Sheet (empty)"
        return buildString {
            appendLine("$subjectName — Last-Minute Cheat Sheet (${questions.size} Qs)")
            appendLine("=".repeat(44))
            questions.forEachIndexed { idx, q ->
                val marks = q.marks.ifBlank { "—" }
                appendLine("${idx + 1}. [${q.priority} | $marks] ${q.question}")
                val hook = checkStates[q.id]?.mnemonic.orEmpty().trim()
                if (hook.isNotBlank()) appendLine("   Hook: $hook")
                if (q.answer.isNotBlank()) appendLine("   Ans: ${q.answer.trim().replace("\n", " / ").take(260)}")
                appendLine()
            }
        }.trim()
    }

    /**
     * Builds a sequential timed revision schedule across [questions] inside [totalMinutes].
     * When [weighted] is true, higher-mark and High-priority questions receive proportionally more time.
     * Optional Pomodoro-style breaks are inserted every [breakEveryMinutes] of active study.
     */
    fun buildTimedRevisionSchedule(
        questions: List<SubjectQuestionEntity>,
        totalMinutes: Int,
        weighted: Boolean = true,
        breakEveryMinutes: Int = 0,
        breakDurationMinutes: Int = 5
    ): List<PlannedTimeSlot> {
        if (questions.isEmpty()) return emptyList()
        val count = questions.size
        val safeTotal = totalMinutes.coerceAtLeast(count)
        val safeBreakEvery = breakEveryMinutes.coerceAtLeast(0)
        val safeBreakDur = breakDurationMinutes.coerceIn(1, 30)

        // Reserve approximate break time only when session is longer than one focus block
        val estBreaks = if (safeBreakEvery > 0 && safeTotal > safeBreakEvery + safeBreakDur) {
            ((safeTotal - 1) / (safeBreakEvery + safeBreakDur)).coerceAtLeast(0)
        } else 0
        val studyBudget = (safeTotal - estBreaks * safeBreakDur).coerceAtLeast(count)

        val weights = questions.map { q ->
            if (!weighted) {
                1.0
            } else {
                val marks = (PaperPredictionEngine.parseMarksInt(q.marks) ?: 3).coerceIn(1, 15)
                val prioBoost = when (q.priority.lowercase(Locale.US)) {
                    "high" -> 1.35
                    "medium" -> 1.05
                    else -> 0.85
                }
                (marks.toDouble() / 3.0).coerceAtLeast(0.75) * prioBoost
            }
        }
        val weightSum = weights.sum().coerceAtLeast(0.001)

        val allocations = MutableList(count) { idx ->
            ((weights[idx] / weightSum) * studyBudget).roundToInt().coerceAtLeast(1)
        }
        // Adjust rounding delta so sum of study durations matches studyBudget closely
        var delta = studyBudget - allocations.sum()
        var cursorIdx = 0
        var guard = 0
        while (delta != 0 && guard < count * 8) {
            val i = cursorIdx % count
            if (delta > 0) {
                allocations[i]++
                delta--
            } else if (allocations[i] > 1) {
                allocations[i]--
                delta++
            }
            cursorIdx++
            guard++
        }

        val slots = mutableListOf<PlannedTimeSlot>()
        var elapsed = 0
        var activeSinceBreak = 0
        questions.forEachIndexed { idx, q ->
            var brk = 0
            if (safeBreakEvery > 0 && idx > 0 && activeSinceBreak >= safeBreakEvery) {
                brk = safeBreakDur
                elapsed += brk
                activeSinceBreak = 0
            }
            val dur = allocations[idx].coerceAtLeast(1)
            slots += PlannedTimeSlot(
                questionId = q.id,
                startOffsetMinutes = elapsed,
                durationMinutes = dur,
                breakBeforeMinutes = brk
            )
            elapsed += dur
            activeSinceBreak += dur
        }
        return slots
    }

    /** Formats HH:mm shifted forward by [offsetMinutes], wrapping cleanly past midnight. */
    fun formatOffsetClockTime(startTimeHHmm: String, offsetMinutes: Int): String {
        val parts = startTimeHHmm.trim().split(":")
        val h = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: 9
        val m = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: 0
        val rawTotal = (h * 60 + m + offsetMinutes) % (24 * 60)
        val wrapped = if (rawTotal < 0) rawTotal + 24 * 60 else rawTotal
        return String.format(Locale.US, "%02d:%02d", wrapped / 60, wrapped % 60)
    }
}

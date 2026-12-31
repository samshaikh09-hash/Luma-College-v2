package io.github.impostor343.luma.ui.screens.college

import android.speech.tts.TextToSpeech
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.impostor343.luma.data.db.SubjectChapterEntity
import io.github.impostor343.luma.data.db.SubjectEntity
import io.github.impostor343.luma.data.db.SubjectQuestionEntity
import io.github.impostor343.luma.domain.CheckDailyStats
import io.github.impostor343.luma.domain.FlashcardSmartEngine
import io.github.impostor343.luma.domain.PaperPredictionEngine
import io.github.impostor343.luma.domain.QuestionCheckState
import io.github.impostor343.luma.domain.RevisionStudyPlan
import io.github.impostor343.luma.ui.components.LumaCard
import io.github.impostor343.luma.ui.components.LumaDivider
import io.github.impostor343.luma.ui.components.LumaEmptyState
import io.github.impostor343.luma.ui.components.LumaFilterPill
import io.github.impostor343.luma.ui.components.LumaPillBadge
import io.github.impostor343.luma.ui.theme.LocalLumaColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

enum class CheckPriorityMode(val label: String, val subtitle: String) {
    EXAM_ODDS("Exam Odds", "Ranked by marks, PYQ tags & weakness"),
    HIGH_ONLY("High Priority", "Only High priority questions"),
    MIXTURE("Smart Mix", "60% High • 28% Med • 12% Low"),
    ALL_PRIORITY("All Priorities", "Random mix across everything"),
    MEDIUM_ONLY("Medium", "Only Medium priority"),
    LOW_ONLY("Low", "Only Low priority")
}

enum class CheckStatusMode(val label: String) {
    NOT_DONE("Not Done"),
    UNREVISED("Unrevised"),
    DUE("Due Now"),
    HARD("Hard / Again"),
    BOOKMARKED("Pinned"),
    REVISED("Revised"),
    ALL("All")
}

private enum class SwipeDecision(val label: String) {
    DONE("DONE"),
    AGAIN("AGAIN"),
    REVISED("REVISED"),
    SKIP("SKIP")
}

private enum class CardFontScale(val label: String, val multiplier: Float) {
    COMPACT("Small", 0.88f),
    NORMAL("Normal", 1.0f),
    LARGE("Large", 1.14f),
    XL("XL", 1.28f)
}

private enum class AnswerDisplayMode(val label: String) {
    FULL("Full"),
    CLOZE("Blanks"),
    RUBRIC("Rubric")
}

private enum class SummaryCategory(val label: String) {
    ALL("All"),
    AGAIN("Again"),
    SKIPPED("Skipped"),
    REVISED("Revised"),
    DONE("Done")
}

private data class FlashcardUndoEntry(
    val previousIndex: Int,
    val questionId: String,
    val previousCheckState: QuestionCheckState?,
    val previousIsRevised: Boolean,
    val requeuedAtIndex: Int?,
    val previousStreak: Int,
    val decision: SwipeDecision
)

internal fun buildCheckDeck(
    questions: List<SubjectQuestionEntity>,
    checkStates: Map<String, QuestionCheckState>,
    priorityMode: CheckPriorityMode,
    statusMode: CheckStatusMode,
    selectedChapterId: String,
    selectedMarks: Int? = null,
    deckSize: Int?, // null = All
    seed: Long,
    now: Long = System.currentTimeMillis()
): List<SubjectQuestionEntity> {
    val rng = Random(seed)
    val baseFiltered = questions.filter { q ->
        val chapOk = when (selectedChapterId) {
            "ALL" -> true
            "WHOLE" -> q.chapterId.isNullOrBlank()
            else -> q.chapterId == selectedChapterId
        }
        val marksOk = if (selectedMarks == null) {
            true
        } else {
            PaperPredictionEngine.parseMarksInt(q.marks) == selectedMarks
        }
        val state = checkStates[q.id]
        val isDone = state?.isDone == true
        val statusOk = when (statusMode) {
            CheckStatusMode.NOT_DONE -> !isDone
            CheckStatusMode.UNREVISED -> !q.isRevised && !isDone
            CheckStatusMode.DUE -> !isDone && (state == null || state.nextReviewAt == 0L || state.nextReviewAt <= now)
            CheckStatusMode.HARD -> state != null && state.confidence == 1
            CheckStatusMode.BOOKMARKED -> state?.isBookmarked == true
            CheckStatusMode.REVISED -> q.isRevised
            CheckStatusMode.ALL -> true
        }
        chapOk && marksOk && statusOk
    }
    if (baseFiltered.isEmpty()) return emptyList()

    val ordered = when (priorityMode) {
        CheckPriorityMode.EXAM_ODDS -> baseFiltered
            .shuffled(rng)
            .sortedByDescending { FlashcardSmartEngine.computeExamImpactScore(it, checkStates[it.id], now) }
        CheckPriorityMode.HIGH_ONLY -> baseFiltered.filter { it.priority.equals("High", true) }.shuffled(rng)
        CheckPriorityMode.MEDIUM_ONLY -> baseFiltered.filter { it.priority.equals("Medium", true) }.shuffled(rng)
        CheckPriorityMode.LOW_ONLY -> baseFiltered.filter { it.priority.equals("Low", true) }.shuffled(rng)
        CheckPriorityMode.ALL_PRIORITY -> baseFiltered.shuffled(rng)
        CheckPriorityMode.MIXTURE -> {
            val high = baseFiltered.filter { it.priority.equals("High", true) }.shuffled(rng)
            val med = baseFiltered.filter { it.priority.equals("Medium", true) }.shuffled(rng)
            val low = baseFiltered.filter { it.priority.equals("Low", true) }.shuffled(rng)
            val targetCount = (deckSize ?: baseFiltered.size).coerceAtMost(baseFiltered.size)
            val wantHigh = (targetCount * 0.60).roundToInt().coerceAtLeast(1)
            val wantMed = (targetCount * 0.28).roundToInt()
            val wantLow = (targetCount - wantHigh - wantMed).coerceAtLeast(0)
            val picked = (high.take(wantHigh) + med.take(wantMed) + low.take(wantLow)).toMutableList()
            if (picked.size < targetCount) {
                val usedIds = picked.map { it.id }.toSet()
                picked += baseFiltered.filter { it.id !in usedIds }.shuffled(rng).take(targetCount - picked.size)
            }
            picked.shuffled(rng)
        }
    }
    return if (deckSize == null) ordered else ordered.take(deckSize)
}

private fun formatElapsedSeconds(totalSeconds: Int): String {
    val safe = totalSeconds.coerceAtLeast(0)
    return String.format(Locale.US, "%02d:%02d", safe / 60, safe % 60)
}

private fun buildHintStepText(
    question: SubjectQuestionEntity,
    mnemonic: String,
    step: Int,
    chapterLabel: String,
    showReverse: Boolean
): Pair<String, String> {
    if (showReverse) {
        val words = question.question.split(Regex("\\s+")).filter { it.length > 2 }
        return if (step == 1) {
            "HINT 1 / 2 • TOPIC" to (chapterLabel + if (question.tagsCsv.isNotBlank()) " • ${question.tagsCsv}" else "")
        } else {
            "HINT 2 / 2 • STARTS WITH" to if (words.isEmpty()) "No hint available." else "\"${words.take(3).joinToString(" ")}...\""
        }
    }
    return when (step) {
        1 -> "HINT 1 / 3 • TOPIC & TAGS" to buildString {
            append(chapterLabel)
            if (question.marks.isNotBlank()) append(" • ${question.marks}")
            if (question.tagsCsv.isNotBlank()) append(" • ${question.tagsCsv}")
        }
        2 -> if (mnemonic.isNotBlank()) {
            "HINT 2 / 3 • MEMORY HOOK" to mnemonic
        } else {
            val kws = FlashcardSmartEngine.extractKeywords(question.answer, maxCount = 4)
            "HINT 2 / 3 • KEY TERMS" to if (kws.isNotEmpty()) kws.joinToString(" • ") else "Think of definition, steps & diagram."
        }
        else -> {
            val firstLine = question.answer.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().trim()
            val snippet = firstLine.split(Regex("\\s+")).take(9).joinToString(" ")
            "HINT 3 / 3 • OPENING LINE" to if (snippet.isNotBlank()) "\"$snippet...\"" else "No saved answer yet — tap Edit to add one!"
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SubjectCheckFlashcardsPanel(
    subject: SubjectEntity,
    chapters: List<SubjectChapterEntity>,
    questions: List<SubjectQuestionEntity>,
    checkStates: Map<String, QuestionCheckState>,
    onMarkRevised: (SubjectQuestionEntity) -> Unit,
    onToggleDone: (SubjectQuestionEntity, Boolean) -> Unit,
    onToggleImportant: (SubjectQuestionEntity) -> Unit,
    onResetSubjectChecks: (List<String>) -> Unit,
    onOpenPdfExport: () -> Unit,
    onJumpToQBank: () -> Unit,
    onShowMessage: (String) -> Unit,
    onRecordRating: (SubjectQuestionEntity, String) -> Unit = { q, rating ->
        if (rating == "EASY" || rating == "DONE") onToggleDone(q, true)
        else onMarkRevised(q)
    },
    onToggleBookmark: (String) -> Unit = {},
    onRestoreQuestionCheck: (String, QuestionCheckState?, Boolean) -> Unit = { _, _, _ -> },
    onUpdateQuestion: (SubjectQuestionEntity) -> Unit = {},
    dailyStats: CheckDailyStats = CheckDailyStats(),
    onSaveMnemonic: (String, String) -> Unit = { _, _ -> },
    onRecordDailyCard: () -> Unit = {},
    onSetDailyGoal: (Int) -> Unit = {},
    revisionPlans: List<RevisionStudyPlan> = emptyList(),
    onSaveRevisionPlan: (RevisionStudyPlan) -> Unit = {},
    onDeleteRevisionPlan: (String) -> Unit = {},
    onMarkRevisionPlanQuestionDone: (String, String, Boolean) -> Unit = { _, _, _ -> }
) {
    val context = LocalContext.current
    val ext = LocalLumaColors.current
    val chaptersById = remember(chapters) { chapters.associateBy { it.id } }
    val sortedChapters = remember(chapters) { chapters.sortedBy { it.chapterNumber } }

    var priorityMode by remember(subject.id) { mutableStateOf(CheckPriorityMode.EXAM_ODDS) }
    var statusMode by remember(subject.id) { mutableStateOf(CheckStatusMode.NOT_DONE) }
    var selectedChapterId by remember(subject.id) { mutableStateOf("ALL") }
    var selectedMarks by remember(subject.id) { mutableStateOf<Int?>(null) }
    var deckSize by remember(subject.id) { mutableStateOf<Int?>(10) }
    var shuffleSeed by remember(subject.id) { mutableLongStateOf(System.currentTimeMillis()) }

    // Studio preferences
    var reverseMode by remember(subject.id) { mutableStateOf(false) }
    var examBlindMode by remember(subject.id) { mutableStateOf(false) }
    var requeueHardCards by remember(subject.id) { mutableStateOf(true) }
    var autoFlipSeconds by remember(subject.id) { mutableIntStateOf(0) }
    var speedLimitSeconds by remember(subject.id) { mutableIntStateOf(0) }
    var studioSpeedOverride by remember(subject.id) { mutableStateOf<Int?>(null) }
    var defaultAnswerMode by remember(subject.id) { mutableStateOf(AnswerDisplayMode.FULL) }
    var startCommuteAudio by remember(subject.id) { mutableStateOf(false) }
    var showFullScreenStudio by remember(subject.id) { mutableStateOf(false) }
    var studioLaunchDeckIds by remember(subject.id) { mutableStateOf<List<String>>(emptyList()) }
    var studioLaunchNonce by remember(subject.id) { mutableLongStateOf(0L) }
    var activePlanId by remember(subject.id) { mutableStateOf<String?>(null) }

    // Revision Planner state
    var showRevisionPlanner by remember(subject.id) { mutableStateOf(false) }
    var plannerInitialIds by remember(subject.id) { mutableStateOf<Set<String>>(emptySet()) }
    var editingPlan by remember(subject.id) { mutableStateOf<RevisionStudyPlan?>(null) }

    val subjectPlans = remember(revisionPlans, subject.id) {
        revisionPlans.filter { it.subjectId == subject.id }.sortedByDescending { it.createdAt }
    }

    val availableMarks = remember(questions) {
        questions.mapNotNull { PaperPredictionEngine.parseMarksInt(it.marks) }.distinct().sorted()
    }

    val nowMs = remember(shuffleSeed, statusMode, checkStates.size) { System.currentTimeMillis() }
    val deckIds = remember(
        subject.id,
        questions.size,
        priorityMode,
        statusMode,
        selectedChapterId,
        selectedMarks,
        deckSize,
        shuffleSeed
    ) {
        buildCheckDeck(
            questions = questions,
            checkStates = checkStates,
            priorityMode = priorityMode,
            statusMode = statusMode,
            selectedChapterId = selectedChapterId,
            selectedMarks = selectedMarks,
            deckSize = deckSize,
            seed = shuffleSeed,
            now = nowMs
        ).map { it.id }
    }
    val questionsById = remember(questions) { questions.associateBy { it.id } }
    val deckQuestions = remember(deckIds, questionsById) { deckIds.mapNotNull { questionsById[it] } }

    val totalQs = questions.size
    val totalDoneCount = questions.count { checkStates[it.id]?.isDone == true }
    val totalRevisedCount = questions.count { it.isRevised || checkStates[it.id]?.isDone == true }
    val hardCount = questions.count { checkStates[it.id]?.confidence == 1 }
    val dueCount = questions.count {
        val st = checkStates[it.id]
        st?.isDone != true && (st == null || st.nextReviewAt == 0L || st.nextReviewAt <= nowMs)
    }
    val pinnedCount = questions.count { checkStates[it.id]?.isBookmarked == true }
    val hooksCount = questions.count { !checkStates[it.id]?.mnemonic.isNullOrBlank() }
    val masteryFraction = if (totalQs == 0) 0f else totalDoneCount.toFloat() / totalQs.toFloat()
    val dailyFraction = (dailyStats.todayReviewedCount.toFloat() / dailyStats.dailyGoal.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)

    fun launchStudio(
        customIds: List<String> = deckIds,
        commuteAudio: Boolean = false,
        speedOverrideSec: Int? = null,
        linkedPlanId: String? = null
    ) {
        if (customIds.isEmpty()) {
            onShowMessage("No matching questions to study. Try another filter.")
            return
        }
        startCommuteAudio = commuteAudio
        studioSpeedOverride = speedOverrideSec
        activePlanId = linkedPlanId
        studioLaunchDeckIds = customIds
        studioLaunchNonce = System.currentTimeMillis()
        showFullScreenStudio = true
    }

    fun openPlanner(preselectedIds: Set<String> = emptySet(), planToEdit: RevisionStudyPlan? = null) {
        if (questions.isEmpty()) {
            onShowMessage("Add questions in Q-Bank first.")
            return
        }
        editingPlan = planToEdit
        plannerInitialIds = preselectedIds
        showRevisionPlanner = true
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // 1. Mastery, Daily Goal & Quick Launch Card
        LumaCard(contentPadding = PaddingValues(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "CHECK • SMART FLASHCARD STUDIO",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "$totalDoneCount / $totalQs Mastered • $totalRevisedCount Revised",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(
                    onClick = onOpenPdfExport,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("QB PDF", maxLines = 1, softWrap = false)
                }
            }

            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { masteryFraction.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp)),
                color = ext.success,
                trackColor = ext.cardSoftBg
            )

            // Daily Goal + Streak Row
            Spacer(Modifier.height(10.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = ext.cardSoftBg,
                border = BorderStroke(0.75.dp, ext.cardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Today: ${dailyStats.todayReviewedCount} / ${dailyStats.dailyGoal} cards",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (dailyStats.streakDays > 0) "Streak: ${dailyStats.streakDays}d" else "Tap to set goal",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (dailyStats.streakDays > 0) ext.warning else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.clickable {
                                val nextGoal = when (dailyStats.dailyGoal) {
                                    10 -> 20
                                    20 -> 30
                                    30 -> 50
                                    else -> 10
                                }
                                onSetDailyGoal(nextGoal)
                                onShowMessage("Daily flashcard goal set to $nextGoal cards.")
                            }
                        )
                    }
                    LinearProgressIndicator(
                        progress = { dailyFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surface
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                LumaPillBadge(label = "Due: $dueCount", color = MaterialTheme.colorScheme.primary)
                if (hardCount > 0) LumaPillBadge(label = "Hard: $hardCount", color = ext.danger)
                if (pinnedCount > 0) LumaPillBadge(label = "Pinned: $pinnedCount", color = ext.warning)
                if (hooksCount > 0) LumaPillBadge(label = "Hooks: $hooksCount", color = ext.dustyBlue)
                LumaPillBadge(label = "Done: $totalDoneCount", color = ext.success)
            }

            if (questions.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                Button(
                    onClick = { launchStudio(deckIds, commuteAudio = false) },
                    enabled = deckQuestions.isNotEmpty(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                ) {
                    Icon(Icons.Rounded.Style, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (deckQuestions.isEmpty()) "No Cards Match Filter" else "Start Full-Screen Flashcards (${deckQuestions.size})",
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(Modifier.height(8.dp))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilledTonalButton(
                        onClick = { openPlanner(preselectedIds = deckIds.toSet()) },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Rounded.Schedule, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Plan Revise", maxLines = 1, softWrap = false)
                    }
                    FilledTonalButton(
                        enabled = deckQuestions.isNotEmpty(),
                        onClick = { launchStudio(deckIds, commuteAudio = true) },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Rounded.Headphones, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Audio Loop", maxLines = 1, softWrap = false)
                    }
                    if (hardCount > 0) {
                        FilledTonalButton(
                            onClick = {
                                val hardIds = questions.filter { checkStates[it.id]?.confidence == 1 }.shuffled().map { it.id }
                                launchStudio(hardIds, commuteAudio = false)
                            },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.LocalFireDepartment, contentDescription = null, modifier = Modifier.size(16.dp), tint = ext.danger)
                            Spacer(Modifier.width(5.dp))
                            Text("Drill Hard ($hardCount)", maxLines = 1, softWrap = false)
                        }
                    }
                    if (pinnedCount > 0) {
                        OutlinedButton(
                            onClick = {
                                val pinnedIds = questions.filter { checkStates[it.id]?.isBookmarked == true }.shuffled().map { it.id }
                                launchStudio(pinnedIds, commuteAudio = false)
                            },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.Bookmark, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Pinned ($pinnedCount)", maxLines = 1, softWrap = false)
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            val focusPool = questions.filter { checkStates[it.id]?.confidence == 1 || checkStates[it.id]?.isBookmarked == true || it.isImportant }
                                .ifEmpty { deckQuestions }
                            val sheet = FlashcardSmartEngine.buildCheatSheet(subject.name, focusPool, checkStates)
                            copyTextToClipboard(context, "${subject.name} Cheat Sheet", sheet)
                            onShowMessage("Copied cheat sheet (${focusPool.size} Qs)!")
                        },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Cheat Sheet", maxLines = 1, softWrap = false)
                    }
                }
            }
        }

        // 2. Saved Timed Revision Plans
        if (subjectPlans.isNotEmpty()) {
            LumaCard(contentPadding = PaddingValues(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "SAVED REVISION PLANS (${subjectPlans.size})",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    TextButton(
                        onClick = { openPlanner(preselectedIds = questions.map { it.id }.toSet()) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("New Plan", maxLines = 1, softWrap = false)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    subjectPlans.forEach { plan ->
                        val planIds = plan.items.sortedBy { it.orderIndex }.map { it.questionId }.filter { it in questionsById }
                        val doneInPlan = planIds.count { it in plan.completedQuestionIds || checkStates[it]?.isDone == true }
                        val prog = if (planIds.isEmpty()) 0f else doneInPlan.toFloat() / planIds.size.toFloat()
                        val endClock = FlashcardSmartEngine.formatOffsetClockTime(plan.startTimeHHmm, plan.totalMinutes)
                        val avgSecs = ((plan.totalMinutes * 60) / planIds.size.coerceAtLeast(1)).coerceIn(30, 600)
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = ext.cardSoftBg,
                            border = BorderStroke(0.8.dp, ext.cardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = plan.title,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${plan.startDateIso} • ${plan.startTimeHHmm}–$endClock (${plan.totalMinutes}m) • $doneInPlan/${planIds.size} done",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Row {
                                        IconButton(
                                            onClick = { openPlanner(planToEdit = plan) },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(Icons.Rounded.Edit, contentDescription = "Edit plan", modifier = Modifier.size(16.dp))
                                        }
                                        IconButton(
                                            onClick = {
                                                onDeleteRevisionPlan(plan.id)
                                                onShowMessage("Deleted revision plan.")
                                            },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete plan", tint = ext.danger, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                                LinearProgressIndicator(
                                    progress = { prog.coerceIn(0f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(5.dp)
                                        .clip(RoundedCornerShape(3.dp)),
                                    color = ext.success,
                                    trackColor = MaterialTheme.colorScheme.surface
                                )
                                Button(
                                    enabled = planIds.isNotEmpty(),
                                    onClick = {
                                        launchStudio(
                                            customIds = planIds,
                                            commuteAudio = false,
                                            speedOverrideSec = avgSecs,
                                            linkedPlanId = plan.id
                                        )
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(17.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("Start Timed Session (${planIds.size} Qs)", maxLines = 1, softWrap = false)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. Deck Builder Filters Card
        LumaCard(contentPadding = PaddingValues(14.dp)) {
            Text("Priority / Ranking Mode", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(CheckPriorityMode.entries, key = { it.name }) { mode ->
                    LumaFilterPill(
                        label = mode.label,
                        selected = priorityMode == mode,
                        onClick = { priorityMode = mode }
                    )
                }
            }
            Spacer(Modifier.height(3.dp))
            Text(
                text = priorityMode.subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(10.dp))
            Text("Status Filter", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(CheckStatusMode.entries, key = { it.name }) { mode ->
                    LumaFilterPill(
                        label = mode.label,
                        selected = statusMode == mode,
                        onClick = { statusMode = mode }
                    )
                }
            }

            if (sortedChapters.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text("Chapter / Topic", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        LumaFilterPill(label = "All Chapters", selected = selectedChapterId == "ALL", onClick = { selectedChapterId = "ALL" })
                    }
                    item {
                        LumaFilterPill(label = "Whole Subject", selected = selectedChapterId == "WHOLE", onClick = { selectedChapterId = "WHOLE" })
                    }
                    items(sortedChapters, key = { "chk_ch_${it.id}" }) { ch ->
                        LumaFilterPill(
                            label = "Ch ${ch.chapterNumber}",
                            selected = selectedChapterId == ch.id,
                            onClick = { selectedChapterId = if (selectedChapterId == ch.id) "ALL" else ch.id }
                        )
                    }
                }
            }

            if (availableMarks.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text("Marks Weight", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        LumaFilterPill(label = "Any Marks", selected = selectedMarks == null, onClick = { selectedMarks = null })
                    }
                    items(availableMarks, key = { "chk_m_$it" }) { m ->
                        LumaFilterPill(
                            label = "${m}M",
                            selected = selectedMarks == m,
                            onClick = { selectedMarks = if (selectedMarks == m) null else m }
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Text("Deck Size & Modes", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(5, 10, 15, 20, null).forEach { count ->
                    LumaFilterPill(label = count?.let { "$it Qs" } ?: "All Qs", selected = deckSize == count, onClick = { deckSize = count })
                }
                LumaFilterPill(label = if (reverseMode) "A → Q" else "Q → A", selected = reverseMode, onClick = { reverseMode = !reverseMode })
                LumaFilterPill(label = "Exam Blind", selected = examBlindMode, onClick = { examBlindMode = !examBlindMode })
                LumaFilterPill(label = "Re-queue Hard", selected = requeueHardCards, onClick = { requeueHardCards = !requeueHardCards })
                LumaFilterPill(
                    label = "Answer: ${defaultAnswerMode.label}",
                    selected = defaultAnswerMode != AnswerDisplayMode.FULL,
                    onClick = {
                        defaultAnswerMode = when (defaultAnswerMode) {
                            AnswerDisplayMode.FULL -> AnswerDisplayMode.CLOZE
                            AnswerDisplayMode.CLOZE -> AnswerDisplayMode.RUBRIC
                            AnswerDisplayMode.RUBRIC -> AnswerDisplayMode.FULL
                        }
                    }
                )
                LumaFilterPill(
                    label = if (speedLimitSeconds == 0) "Speed: Off" else "Speed: ${speedLimitSeconds}s",
                    selected = speedLimitSeconds > 0,
                    onClick = {
                        speedLimitSeconds = when (speedLimitSeconds) {
                            0 -> 30
                            30 -> 60
                            60 -> 90
                            else -> 0
                        }
                    }
                )
                LumaFilterPill(
                    label = if (autoFlipSeconds == 0) "Auto-Flip: Off" else "Auto-Flip: ${autoFlipSeconds}s",
                    selected = autoFlipSeconds > 0,
                    onClick = {
                        autoFlipSeconds = when (autoFlipSeconds) {
                            0 -> 15
                            15 -> 30
                            30 -> 60
                            else -> 0
                        }
                    }
                )
            }

            Spacer(Modifier.height(10.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilledTonalButton(
                    onClick = { shuffleSeed = System.currentTimeMillis() },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Shuffle Deck", maxLines = 1, softWrap = false)
                }
                if (totalDoneCount > 0 || hardCount > 0) {
                    TextButton(
                        onClick = {
                            onResetSubjectChecks(questions.map { it.id })
                            onShowMessage("Reset Check progress for ${subject.name}.")
                        }
                    ) {
                        Text("Reset Progress")
                    }
                }
            }
        }

        // 4. Empty State or Preview Card
        if (questions.isEmpty()) {
            LumaEmptyState(
                title = "No questions to check yet",
                subtitle = "Add or AI-import questions in Q-Bank first, then practice with full-screen flashcards here.",
                actionLabel = "Go to Q-Bank",
                onAction = onJumpToQBank,
                icon = Icons.Rounded.Quiz
            )
            return@Column
        }

        if (deckQuestions.isEmpty()) {
            LumaCard(contentPadding = PaddingValues(18.dp)) {
                Text("No questions match this filter", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Switch status to \"All\" or priority to \"Exam Odds\" / \"All Priorities\".",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = {
                    statusMode = CheckStatusMode.ALL
                    priorityMode = CheckPriorityMode.ALL_PRIORITY
                    selectedChapterId = "ALL"
                    selectedMarks = null
                }) { Text("Show All Questions") }
            }
            return@Column
        }

        val previewQ = deckQuestions.first()
        val previewImpact = FlashcardSmartEngine.computeExamImpactScore(previewQ, checkStates[previewQ.id], nowMs)
        val previewChapter = previewQ.chapterId?.let { chaptersById[it] }?.let { "Ch ${it.chapterNumber}: ${it.title}" } ?: "Whole Subject"
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .clickable { launchStudio(deckIds, commuteAudio = false) }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LazyRow(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        item { LumaPillBadge(label = "FIRST CARD", color = MaterialTheme.colorScheme.primary) }
                        item { LumaPillBadge(label = "$previewImpact% Impact", color = ext.danger) }
                    }
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.Rounded.OpenInFull,
                        contentDescription = "Open full screen",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    text = previewChapter,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (reverseMode && previewQ.answer.isNotBlank()) previewQ.answer else previewQ.question,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
                LumaDivider()
                Text(
                    text = "Tap to launch • Recall Check • Scratchpad • Blanks • Rubric • Planner",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    if (showFullScreenStudio) {
        FullScreenFlashcardStudioDialog(
            subject = subject,
            chaptersById = chaptersById,
            questionsById = questionsById,
            initialDeckIds = studioLaunchDeckIds,
            sessionNonce = studioLaunchNonce,
            checkStates = checkStates,
            dailyStats = dailyStats,
            initialReverseMode = reverseMode,
            initialExamBlindMode = examBlindMode,
            initialRequeueHard = requeueHardCards,
            initialAutoFlipSeconds = autoFlipSeconds,
            initialSpeedLimitSeconds = studioSpeedOverride ?: speedLimitSeconds,
            initialAnswerMode = defaultAnswerMode,
            initialCommuteAudio = startCommuteAudio,
            linkedPlanId = activePlanId,
            onDismiss = {
                showFullScreenStudio = false
                studioSpeedOverride = null
                activePlanId = null
            },
            onMarkRevised = onMarkRevised,
            onRecordRating = onRecordRating,
            onMarkPlanItemDone = { qid, done ->
                activePlanId?.let { pid -> onMarkRevisionPlanQuestionDone(pid, qid, done) }
            },
            onToggleBookmark = onToggleBookmark,
            onToggleImportant = onToggleImportant,
            onSaveMnemonic = onSaveMnemonic,
            onRecordDailyCard = onRecordDailyCard,
            onRestoreQuestionCheck = onRestoreQuestionCheck,
            onUpdateQuestion = onUpdateQuestion,
            onOpenPdfExport = {
                showFullScreenStudio = false
                onOpenPdfExport()
            },
            onOpenPlannerWithIds = { preselected ->
                showFullScreenStudio = false
                openPlanner(preselectedIds = preselected)
            },
            onShuffleNewDeck = {
                val nextSeed = System.currentTimeMillis()
                shuffleSeed = nextSeed
                val fresh = buildCheckDeck(
                    questions = questions,
                    checkStates = checkStates,
                    priorityMode = priorityMode,
                    statusMode = statusMode,
                    selectedChapterId = selectedChapterId,
                    selectedMarks = selectedMarks,
                    deckSize = deckSize,
                    seed = nextSeed
                ).map { it.id }
                if (fresh.isNotEmpty()) {
                    studioSpeedOverride = null
                    activePlanId = null
                    studioLaunchDeckIds = fresh
                    studioLaunchNonce = nextSeed
                } else {
                    showFullScreenStudio = false
                    onShowMessage("All matching cards are complete!")
                }
            },
            onShowMessage = onShowMessage
        )
    }

    if (showRevisionPlanner) {
        TimedRevisionPlannerDialog(
            subject = subject,
            chapters = sortedChapters,
            questions = questions,
            checkStates = checkStates,
            initialSelectedIds = plannerInitialIds,
            existingPlan = editingPlan,
            onDismiss = {
                showRevisionPlanner = false
                editingPlan = null
            },
            onSavePlan = { plan ->
                onSaveRevisionPlan(plan)
                onShowMessage("Saved \"${plan.title}\" (${plan.items.size} Qs, ${plan.totalMinutes}m).")
            },
            onStartTimedSession = { plan, avgSecs ->
                val orderedIds = plan.items.sortedBy { it.orderIndex }.map { it.questionId }
                launchStudio(
                    customIds = orderedIds,
                    commuteAudio = false,
                    speedOverrideSec = avgSecs,
                    linkedPlanId = plan.id
                )
            },
            onShowMessage = onShowMessage
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FullScreenFlashcardStudioDialog(
    subject: SubjectEntity,
    chaptersById: Map<String, SubjectChapterEntity>,
    questionsById: Map<String, SubjectQuestionEntity>,
    initialDeckIds: List<String>,
    sessionNonce: Long,
    checkStates: Map<String, QuestionCheckState>,
    dailyStats: CheckDailyStats,
    initialReverseMode: Boolean,
    initialExamBlindMode: Boolean,
    initialRequeueHard: Boolean,
    initialAutoFlipSeconds: Int,
    initialSpeedLimitSeconds: Int,
    initialAnswerMode: AnswerDisplayMode,
    initialCommuteAudio: Boolean,
    linkedPlanId: String?,
    onDismiss: () -> Unit,
    onMarkRevised: (SubjectQuestionEntity) -> Unit,
    onRecordRating: (SubjectQuestionEntity, String) -> Unit,
    onMarkPlanItemDone: (String, Boolean) -> Unit,
    onToggleBookmark: (String) -> Unit,
    onToggleImportant: (SubjectQuestionEntity) -> Unit,
    onSaveMnemonic: (String, String) -> Unit,
    onRecordDailyCard: () -> Unit,
    onRestoreQuestionCheck: (String, QuestionCheckState?, Boolean) -> Unit,
    onUpdateQuestion: (SubjectQuestionEntity) -> Unit,
    onOpenPdfExport: () -> Unit,
    onOpenPlannerWithIds: (Set<String>) -> Unit,
    onShuffleNewDeck: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val ext = LocalLumaColors.current
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    val originalDeckIds = remember(sessionNonce) { initialDeckIds.distinct() }
    var sessionQueue by remember(sessionNonce) { mutableStateOf(initialDeckIds) }
    var currentIndex by remember(sessionNonce) { mutableIntStateOf(0) }
    var isFlipped by remember(sessionNonce, currentIndex) { mutableStateOf(false) }
    var hintStep by remember(sessionNonce, currentIndex) { mutableIntStateOf(0) }
    var revealedBlanks by remember(sessionNonce, currentIndex) { mutableStateOf<Set<Int>>(emptySet()) }
    var checkedRubric by remember(sessionNonce, currentIndex) { mutableStateOf<Set<Int>>(emptySet()) }
    var undoStack by remember(sessionNonce) { mutableStateOf<List<FlashcardUndoEntry>>(emptyList()) }
    var requeueCounts by remember(sessionNonce) { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var missedIds by remember(sessionNonce) { mutableStateOf<Set<String>>(emptySet()) }
    var sessionDoneIds by remember(sessionNonce) { mutableStateOf<Set<String>>(emptySet()) }
    var sessionRevisedIds by remember(sessionNonce) { mutableStateOf<Set<String>>(emptySet()) }
    var sessionSkippedIds by remember(sessionNonce) { mutableStateOf<Set<String>>(emptySet()) }
    var cardsCompletedCount by remember(sessionNonce) { mutableIntStateOf(0) }
    var streak by remember(sessionNonce) { mutableIntStateOf(0) }
    var bestStreak by remember(sessionNonce) { mutableIntStateOf(0) }

    // Summary inspection state
    var selectedSummaryCategory by remember(sessionNonce) { mutableStateOf(SummaryCategory.ALL) }
    var expandedSummaryCardId by remember(sessionNonce) { mutableStateOf<String?>(null) }

    // Studio settings
    var reverseMode by remember { mutableStateOf(initialReverseMode) }
    var examBlindMode by remember { mutableStateOf(initialExamBlindMode) }
    var requeueHard by remember { mutableStateOf(initialRequeueHard) }
    var autoFlipSeconds by remember { mutableIntStateOf(initialAutoFlipSeconds) }
    var speedLimitSeconds by remember(sessionNonce, initialSpeedLimitSeconds) { mutableIntStateOf(initialSpeedLimitSeconds) }
    var answerDisplayMode by remember { mutableStateOf(initialAnswerMode) }
    var commuteAudioActive by remember(sessionNonce) { mutableStateOf(initialCommuteAudio) }
    var fontScale by remember { mutableStateOf(CardFontScale.NORMAL) }

    // Feature dialogs
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showDeckJumpSheet by remember { mutableStateOf(false) }
    var showScratchpadFor by remember { mutableStateOf<SubjectQuestionEntity?>(null) }
    var showRecallCheckFor by remember { mutableStateOf<SubjectQuestionEntity?>(null) }
    var editingQuestion by remember { mutableStateOf<SubjectQuestionEntity?>(null) }

    // Timers
    var elapsedSeconds by remember(sessionNonce) { mutableIntStateOf(0) }
    var timerPaused by remember(sessionNonce) { mutableStateOf(false) }
    val isFinished = currentIndex >= sessionQueue.size

    LaunchedEffect(sessionNonce, timerPaused, isFinished) {
        while (!timerPaused && !isFinished) {
            delay(1000L)
            elapsedSeconds++
        }
    }

    var autoFlipRemaining by remember(sessionNonce, currentIndex, autoFlipSeconds, isFlipped) {
        mutableIntStateOf(autoFlipSeconds)
    }
    LaunchedEffect(sessionNonce, currentIndex, autoFlipSeconds, isFlipped, timerPaused, isFinished, commuteAudioActive) {
        if (commuteAudioActive || autoFlipSeconds <= 0 || isFlipped || timerPaused || isFinished) return@LaunchedEffect
        var left = autoFlipSeconds
        autoFlipRemaining = left
        while (left > 0) {
            delay(1000L)
            if (timerPaused) continue
            left--
            autoFlipRemaining = left
        }
        isFlipped = true
    }

    var speedRemaining by remember(sessionNonce, currentIndex, speedLimitSeconds) {
        mutableIntStateOf(speedLimitSeconds)
    }
    LaunchedEffect(sessionNonce, currentIndex, speedLimitSeconds, timerPaused, isFinished) {
        if (speedLimitSeconds <= 0 || timerPaused || isFinished) return@LaunchedEffect
        var left = speedLimitSeconds
        speedRemaining = left
        while (left > 0) {
            delay(1000L)
            if (timerPaused) continue
            left--
            speedRemaining = left
        }
        if (!isFlipped) isFlipped = true
    }

    // Text-to-Speech lifecycle
    var ttsReady by remember { mutableStateOf(false) }
    val tts = remember(context) {
        var engine: TextToSpeech? = null
        runCatching {
            engine = TextToSpeech(context) { status ->
                ttsReady = status == TextToSpeech.SUCCESS
            }
        }
        engine
    }
    DisposableEffect(tts) {
        onDispose {
            runCatching {
                tts?.stop()
                tts?.shutdown()
            }
        }
    }

    fun speakText(text: String) {
        if (!ttsReady || tts == null || text.isBlank()) return
        runCatching {
            tts.language = Locale.getDefault()
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "luma_fc_${System.currentTimeMillis()}")
        }
    }

    // Swipe animation state (horizontal drag only so vertical scrolling NEVER breaks!)
    val offsetX = remember { Animatable(0f) }
    val offsetY = remember { Animatable(0f) }
    var isAnimatingOut by remember { mutableStateOf(false) }
    var crossedThreshold by remember { mutableStateOf(false) }

    val horizontalThresholdPx = with(density) { 105.dp.toPx() }
    val flyDistanceX = with(density) { 520.dp.toPx() }
    val flyDistanceY = with(density) { 680.dp.toPx() }

    fun resetOffsetsImmediate() {
        scope.launch {
            offsetX.snapTo(0f)
            offsetY.snapTo(0f)
            crossedThreshold = false
            isAnimatingOut = false
        }
    }

    fun restartWithIds(ids: List<String>, preserveSummary: Boolean = false) {
        if (ids.isEmpty()) return
        sessionQueue = ids
        currentIndex = 0
        requeueCounts = emptyMap()
        undoStack = emptyList()
        isFlipped = false
        hintStep = 0
        revealedBlanks = emptySet()
        checkedRubric = emptySet()
        if (!preserveSummary) {
            missedIds = emptySet()
            sessionSkippedIds = emptySet()
        }
        resetOffsetsImmediate()
    }

    fun commitDecision(
        decision: SwipeDecision,
        cardQ: SubjectQuestionEntity,
        ratingOverride: String? = null
    ) {
        if (isAnimatingOut) return
        val prevState = checkStates[cardQ.id]
        val prevRevised = cardQ.isRevised
        val prevIdx = currentIndex
        val prevStreak = streak
        var insertedIdx: Int? = null

        when (decision) {
            SwipeDecision.DONE -> {
                val rating = ratingOverride ?: "DONE"
                onRecordRating(cardQ, rating)
                if (linkedPlanId != null) onMarkPlanItemDone(cardQ.id, true)
                sessionDoneIds = sessionDoneIds + cardQ.id
                sessionRevisedIds = sessionRevisedIds + cardQ.id
                missedIds = missedIds - cardQ.id
                sessionSkippedIds = sessionSkippedIds - cardQ.id
                streak += 1
                if (streak > bestStreak) bestStreak = streak
                cardsCompletedCount++
                onRecordDailyCard()
            }
            SwipeDecision.REVISED -> {
                val rating = ratingOverride ?: "REVISED"
                if (rating == "GOOD") onRecordRating(cardQ, "GOOD") else onMarkRevised(cardQ)
                sessionRevisedIds = sessionRevisedIds + cardQ.id
                sessionSkippedIds = sessionSkippedIds - cardQ.id
                streak += 1
                if (streak > bestStreak) bestStreak = streak
                cardsCompletedCount++
                onRecordDailyCard()
            }
            SwipeDecision.AGAIN -> {
                onRecordRating(cardQ, ratingOverride ?: "AGAIN")
                missedIds = missedIds + cardQ.id
                sessionRevisedIds = sessionRevisedIds + cardQ.id
                sessionDoneIds = sessionDoneIds - cardQ.id
                sessionSkippedIds = sessionSkippedIds - cardQ.id
                streak = 0
                val alreadyRequeued = requeueCounts[cardQ.id] ?: 0
                if (requeueHard && alreadyRequeued < 2) {
                    val target = (currentIndex + 3).coerceAtMost(sessionQueue.size)
                    sessionQueue = sessionQueue.toMutableList().apply { add(target, cardQ.id) }
                    requeueCounts = requeueCounts + (cardQ.id to (alreadyRequeued + 1))
                    insertedIdx = target
                }
                cardsCompletedCount++
                onRecordDailyCard()
            }
            SwipeDecision.SKIP -> {
                sessionSkippedIds = sessionSkippedIds + cardQ.id
            }
        }

        undoStack = (undoStack + FlashcardUndoEntry(
            previousIndex = prevIdx,
            questionId = cardQ.id,
            previousCheckState = prevState,
            previousIsRevised = prevRevised,
            requeuedAtIndex = insertedIdx,
            previousStreak = prevStreak,
            decision = decision
        )).takeLast(30)

        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        isAnimatingOut = true
        runCatching { tts?.stop() }

        scope.launch {
            when (decision) {
                SwipeDecision.DONE -> offsetX.animateTo(flyDistanceX, tween(200))
                SwipeDecision.AGAIN -> offsetX.animateTo(-flyDistanceX, tween(200))
                SwipeDecision.REVISED -> offsetY.animateTo(-flyDistanceY, tween(200))
                SwipeDecision.SKIP -> offsetY.animateTo(flyDistanceY, tween(200))
            }
            currentIndex = (prevIdx + 1).coerceAtMost(sessionQueue.size)
            isFlipped = false
            hintStep = 0
            revealedBlanks = emptySet()
            checkedRubric = emptySet()
            offsetX.snapTo(0f)
            offsetY.snapTo(0f)
            crossedThreshold = false
            isAnimatingOut = false
        }
    }

    // Hands-Free Commute Audio Loop
    LaunchedEffect(commuteAudioActive, currentIndex, ttsReady, isFinished, timerPaused) {
        if (!commuteAudioActive || !ttsReady || isFinished || timerPaused) return@LaunchedEffect
        val qid = sessionQueue.getOrNull(currentIndex) ?: return@LaunchedEffect
        val q = questionsById[qid] ?: return@LaunchedEffect
        val qPrompt = if (reverseMode && q.answer.isNotBlank()) q.answer else q.question
        val aPrompt = if (reverseMode) q.question else q.answer.ifBlank { "No answer saved." }
        isFlipped = false
        speakText(qPrompt)
        delay((qPrompt.length * 52L).coerceIn(2600L, 12000L) + 4500L)
        if (!commuteAudioActive || timerPaused) return@LaunchedEffect
        isFlipped = true
        speakText(aPrompt)
        delay((aPrompt.length * 52L).coerceIn(2800L, 16000L) + 1800L)
        if (!commuteAudioActive || timerPaused) return@LaunchedEffect
        commitDecision(SwipeDecision.REVISED, q, ratingOverride = "REVISED")
    }

    fun performUndo() {
        val last = undoStack.lastOrNull() ?: return
        undoStack = undoStack.dropLast(1)
        if (last.decision != SwipeDecision.SKIP) {
            onRestoreQuestionCheck(last.questionId, last.previousCheckState, last.previousIsRevised)
            cardsCompletedCount = (cardsCompletedCount - 1).coerceAtLeast(0)
        } else {
            sessionSkippedIds = sessionSkippedIds - last.questionId
        }
        last.requeuedAtIndex?.let { rIdx ->
            if (rIdx in sessionQueue.indices && sessionQueue[rIdx] == last.questionId) {
                sessionQueue = sessionQueue.toMutableList().apply { removeAt(rIdx) }
                val rc = (requeueCounts[last.questionId] ?: 1) - 1
                requeueCounts = if (rc <= 0) requeueCounts - last.questionId else requeueCounts + (last.questionId to rc)
            }
        }
        streak = last.previousStreak
        currentIndex = last.previousIndex.coerceIn(0, (sessionQueue.size - 1).coerceAtLeast(0))
        isFlipped = false
        hintStep = 0
        revealedBlanks = emptySet()
        checkedRubric = emptySet()
        resetOffsetsImmediate()
        onShowMessage("Undid last card (${last.decision.label}).")
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        EnsureFullScreenDialogWindow()
        BackHandler { onDismiss() }

        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .systemBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Compact single-row Header (prevents squeezing title text!)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Exit full screen")
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = subject.name,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = buildString {
                                append(if (isFinished) "Complete" else "${(currentIndex + 1).coerceAtMost(sessionQueue.size)} / ${sessionQueue.size}")
                                append(" • ${formatElapsedSeconds(elapsedSeconds)}")
                                if (timerPaused) append(" (paused)")
                                if (streak >= 2) append(" • ${streak}x")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (timerPaused) ext.warning else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable { timerPaused = !timerPaused }
                        )
                    }
                    IconButton(
                        onClick = {
                            commuteAudioActive = !commuteAudioActive
                            if (!commuteAudioActive) runCatching { tts?.stop() }
                            onShowMessage(if (commuteAudioActive) "Hands-Free Audio Loop ON" else "Audio Loop OFF")
                        },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Headphones,
                            contentDescription = "Hands-free audio loop",
                            tint = if (commuteAudioActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        onClick = { performUndo() },
                        enabled = undoStack.isNotEmpty(),
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Undo", modifier = Modifier.size(20.dp))
                    }
                    IconButton(
                        onClick = { showSettingsSheet = true },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(Icons.Rounded.Tune, contentDescription = "Flashcard settings", modifier = Modifier.size(20.dp))
                    }
                }

                // Slim Progress Bar
                val progress = if (sessionQueue.isEmpty()) 0f else currentIndex.toFloat() / sessionQueue.size.toFloat()
                val animProgress by animateFloatAsState(
                    targetValue = progress.coerceIn(0f, 1f),
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                    label = "fc_progress"
                )
                LinearProgressIndicator(
                    progress = { animProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp)),
                    color = ext.success,
                    trackColor = ext.cardSoftBg
                )

                // Body
                if (isFinished || sessionQueue.isEmpty()) {
                    val avgSec = if (cardsCompletedCount > 0) (elapsedSeconds / cardsCompletedCount) else 0
                    val allSessionIds = remember(originalDeckIds, sessionQueue, sessionDoneIds, sessionRevisedIds, missedIds, sessionSkippedIds) {
                        (originalDeckIds + sessionQueue + sessionDoneIds + sessionRevisedIds + missedIds + sessionSkippedIds)
                            .distinct()
                            .filter { it in questionsById }
                    }
                    val revisedOnlyIds = remember(sessionRevisedIds, sessionDoneIds) {
                        sessionRevisedIds.filter { it in questionsById }
                    }
                    val categoryIds = when (selectedSummaryCategory) {
                        SummaryCategory.ALL -> allSessionIds
                        SummaryCategory.DONE -> sessionDoneIds.filter { it in questionsById }
                        SummaryCategory.REVISED -> revisedOnlyIds
                        SummaryCategory.AGAIN -> missedIds.filter { it in questionsById }
                        SummaryCategory.SKIPPED -> sessionSkippedIds.filter { it in questionsById }
                    }
                    val planCandidateIds = if (categoryIds.isNotEmpty()) categoryIds.toSet()
                        else (missedIds + sessionSkippedIds).ifEmpty { allSessionIds.toSet() }

                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentPadding = PaddingValues(vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Summary Hero
                        item {
                            Surface(
                                shape = RoundedCornerShape(22.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.2.dp, ext.success.copy(alpha = 0.45f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(18.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Surface(
                                            shape = CircleShape,
                                            color = ext.success.copy(alpha = 0.14f),
                                            modifier = Modifier.size(44.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(Icons.Rounded.EmojiEvents, contentDescription = null, tint = ext.success, modifier = Modifier.size(24.dp))
                                            }
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("Session Complete!", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                            Text(
                                                text = "${formatElapsedSeconds(elapsedSeconds)} • Avg ${avgSec}s/card • Best streak $bestStreak • Today ${dailyStats.todayReviewedCount}/${dailyStats.dailyGoal}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }

                                    Text(
                                        text = "Tap any category below to inspect the questions inside:",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    // Tappable Category Tiles
                                    val categoryEntries = listOf(
                                        Triple(SummaryCategory.ALL, allSessionIds.size, MaterialTheme.colorScheme.primary),
                                        Triple(SummaryCategory.AGAIN, missedIds.size, ext.danger),
                                        Triple(SummaryCategory.SKIPPED, sessionSkippedIds.size, ext.warning),
                                        Triple(SummaryCategory.REVISED, revisedOnlyIds.size, ext.dustyBlue),
                                        Triple(SummaryCategory.DONE, sessionDoneIds.size, ext.success)
                                    )
                                    LazyRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        items(categoryEntries, key = { it.first.name }) { (cat, count, accent) ->
                                            val selected = selectedSummaryCategory == cat
                                            Surface(
                                                onClick = {
                                                    selectedSummaryCategory = cat
                                                    expandedSummaryCardId = null
                                                },
                                                shape = RoundedCornerShape(14.dp),
                                                color = if (selected) accent else accent.copy(alpha = 0.11f),
                                                border = BorderStroke(if (selected) 1.6.dp else 0.9.dp, accent.copy(alpha = if (selected) 1f else 0.4f))
                                            ) {
                                                Column(
                                                    modifier = Modifier
                                                        .widthIn(min = 72.dp)
                                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                                    horizontalAlignment = Alignment.CenterHorizontally
                                                ) {
                                                    Text(
                                                        text = count.toString(),
                                                        style = MaterialTheme.typography.titleMedium,
                                                        fontWeight = FontWeight.ExtraBold,
                                                        color = if (selected) MaterialTheme.colorScheme.surface else accent,
                                                        maxLines = 1,
                                                        softWrap = false
                                                    )
                                                    Text(
                                                        text = cat.label,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = if (selected) MaterialTheme.colorScheme.surface else accent,
                                                        maxLines = 1,
                                                        softWrap = false
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    // Quick Session Actions
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        if (categoryIds.isNotEmpty()) {
                                            Button(
                                                onClick = { restartWithIds(categoryIds, preserveSummary = true) },
                                                shape = RoundedCornerShape(12.dp),
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                                            ) {
                                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Study ${selectedSummaryCategory.label} (${categoryIds.size})", maxLines = 1, softWrap = false)
                                            }
                                        }
                                        FilledTonalButton(
                                            onClick = { onOpenPlannerWithIds(planCandidateIds) },
                                            shape = RoundedCornerShape(12.dp),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                                        ) {
                                            Icon(Icons.Rounded.Schedule, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Plan Revise (${planCandidateIds.size})", maxLines = 1, softWrap = false)
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                val exportQs = categoryIds.ifEmpty { allSessionIds }.mapNotNull { questionsById[it] }
                                                val sheet = FlashcardSmartEngine.buildCheatSheet(subject.name, exportQs, checkStates)
                                                copyTextToClipboard(context, "${subject.name} Cheat Sheet", sheet)
                                                onShowMessage("Copied Cheat Sheet (${exportQs.size} Qs)!")
                                            },
                                            shape = RoundedCornerShape(12.dp),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                                        ) {
                                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Cheat Sheet", maxLines = 1, softWrap = false)
                                        }
                                    }
                                }
                            }
                        }

                        // Category Header
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${selectedSummaryCategory.label.uppercase(Locale.US)} QUESTIONS (${categoryIds.size})",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "Tap a card to view answer",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (categoryIds.isEmpty()) {
                            item {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = ext.cardSoftBg,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "No questions in \"${selectedSummaryCategory.label}\" for this session.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(16.dp)
                                    )
                                }
                            }
                        } else {
                            items(categoryIds, key = { "sum_${selectedSummaryCategory.name}_$it" }) { qid ->
                                val q = questionsById[qid] ?: return@items
                                val expanded = expandedSummaryCardId == qid
                                val chapText = q.chapterId?.let { chaptersById[it] }?.let { "Ch ${it.chapterNumber}" } ?: "Whole"
                                val hook = checkStates[qid]?.mnemonic.orEmpty()
                                val statusBadge = when {
                                    qid in sessionDoneIds -> "Done" to ext.success
                                    qid in missedIds -> "Again" to ext.danger
                                    qid in sessionSkippedIds -> "Skipped" to ext.warning
                                    qid in sessionRevisedIds -> "Revised" to MaterialTheme.colorScheme.primary
                                    else -> "Queued" to ext.dustyBlue
                                }
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(0.9.dp, ext.cardBorder),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { expandedSummaryCardId = if (expanded) null else qid }
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                            item { LumaPillBadge(label = statusBadge.first, color = statusBadge.second) }
                                            item { LumaPillBadge(label = q.priority, color = if (q.priority.equals("High", true)) ext.danger else ext.warning) }
                                            if (q.marks.isNotBlank()) item { LumaPillBadge(label = q.marks, color = MaterialTheme.colorScheme.primary) }
                                            item { LumaPillBadge(label = chapText, color = ext.dustyBlue) }
                                        }
                                        Text(
                                            text = q.question,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            lineHeight = 21.sp
                                        )
                                        if (expanded) {
                                            LumaDivider()
                                            if (hook.isNotBlank()) {
                                                Text(
                                                    text = "Hook: $hook",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = ext.warning
                                                )
                                            }
                                            Text(
                                                text = q.answer.ifBlank { "No answer saved yet." },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                lineHeight = 20.sp
                                            )
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                FilledTonalButton(
                                                    onClick = { restartWithIds(listOf(q.id), preserveSummary = true) },
                                                    shape = RoundedCornerShape(10.dp),
                                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Text("Study Card", maxLines = 1, softWrap = false)
                                                }
                                                OutlinedButton(
                                                    onClick = {
                                                        onRecordRating(q, "DONE")
                                                        if (linkedPlanId != null) onMarkPlanItemDone(q.id, true)
                                                        sessionDoneIds = sessionDoneIds + q.id
                                                        sessionRevisedIds = sessionRevisedIds + q.id
                                                        missedIds = missedIds - q.id
                                                        sessionSkippedIds = sessionSkippedIds - q.id
                                                    },
                                                    shape = RoundedCornerShape(10.dp),
                                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Text(if (qid in sessionDoneIds) "Done ✓" else "Mark Done", maxLines = 1, softWrap = false)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Bottom Summary Actions
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Spacer(Modifier.height(4.dp))
                                OutlinedButton(
                                    onClick = onShuffleNewDeck,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Start Another Random Deck", maxLines = 1, softWrap = false)
                                }
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = onOpenPdfExport, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)) {
                                        Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("QB PDF", maxLines = 1, softWrap = false)
                                    }
                                    Button(onClick = onDismiss, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)) {
                                        Text("Finish", maxLines = 1, softWrap = false)
                                    }
                                }
                            }
                        }
                    }
                } else {
                    val safeIndex = currentIndex.coerceIn(0, sessionQueue.lastIndex)
                    val cardId = sessionQueue[safeIndex]
                    val cardQ = questionsById[cardId]

                    if (cardQ == null) {
                        LaunchedEffect(cardId) { currentIndex = (safeIndex + 1).coerceAtMost(sessionQueue.size) }
                    } else {
                        val cardState = checkStates[cardQ.id]
                        val isDone = cardState?.isDone == true
                        val isBookmarked = cardState?.isBookmarked == true
                        val mnemonic = cardState?.mnemonic.orEmpty()
                        val revCount = cardState?.revisedCount ?: 0
                        val impactScore = remember(cardQ, cardState) {
                            FlashcardSmartEngine.computeExamImpactScore(cardQ, cardState)
                        }
                        val clozeParts = remember(cardQ.id, cardQ.answer) {
                            FlashcardSmartEngine.buildClozeParts(cardQ.answer, maxBlanks = 6)
                        }
                        val rubricPoints = remember(cardQ.id, cardQ.answer) {
                            FlashcardSmartEngine.extractRubricPoints(cardQ.answer, maxPoints = 8)
                        }
                        val chapterLabel = cardQ.chapterId?.let { chaptersById[it] }?.let { "Ch ${it.chapterNumber}: ${it.title}" } ?: "Whole Subject"
                        val resolvedCo = PaperPredictionEngine.resolveQuestionCo(cardQ, chaptersById)
                        val priorityColor = when (cardQ.priority.lowercase(Locale.US)) {
                            "high" -> ext.danger
                            "low" -> ext.success
                            else -> ext.warning
                        }

                        // Safe 3D flip: faceRotationY stays strictly in -90..+90 (never mirrored, never zoomed!)
                        val flipProgress by animateFloatAsState(
                            targetValue = if (isFlipped) 1f else 0f,
                            animationSpec = tween(durationMillis = 300),
                            label = "fc_flip"
                        )
                        val showBackFace = flipProgress >= 0.5f
                        val faceRotationY = if (!showBackFace) flipProgress * 180f else (flipProgress - 1f) * 180f

                        val dragX = offsetX.value
                        val dragY = offsetY.value
                        val absX = abs(dragX)
                        val absY = abs(dragY)
                        val dominantSwipe: SwipeDecision? = when {
                            absX > 28f && dragX > 28f -> SwipeDecision.DONE
                            absX > 28f && dragX < -28f -> SwipeDecision.AGAIN
                            absY > 28f && dragY < -28f -> SwipeDecision.REVISED
                            absY > 28f && dragY > 28f -> SwipeDecision.SKIP
                            else -> null
                        }
                        val stampProgress = when (dominantSwipe) {
                            SwipeDecision.DONE, SwipeDecision.AGAIN -> (absX / horizontalThresholdPx).coerceIn(0f, 1f)
                            SwipeDecision.REVISED, SwipeDecision.SKIP -> (absY / flyDistanceY).coerceIn(0f, 1f)
                            null -> 0f
                        }

                        // Slim external Tool Strip (keeps the card clean, tall & spacious!)
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(0.75.dp, ext.cardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            LazyRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                item {
                                    IconButton(
                                        onClick = {
                                            val toSpeak = if (!showBackFace) {
                                                if (reverseMode && cardQ.answer.isNotBlank()) cardQ.answer else cardQ.question
                                            } else {
                                                if (reverseMode) cardQ.question else cardQ.answer.ifBlank { "No answer saved yet." }
                                            }
                                            if (!ttsReady) onShowMessage("Speech reader is unavailable.")
                                            else speakText(toSpeak)
                                        },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(Icons.AutoMirrored.Rounded.VolumeUp, contentDescription = "Read aloud", modifier = Modifier.size(19.dp))
                                    }
                                }
                                item {
                                    IconButton(
                                        onClick = { showScratchpadFor = cardQ },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(Icons.Rounded.Draw, contentDescription = "Rough work scratchpad", modifier = Modifier.size(19.dp))
                                    }
                                }
                                item {
                                    IconButton(
                                        onClick = { showRecallCheckFor = cardQ },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(Icons.Rounded.Grading, contentDescription = "Write & check recall", modifier = Modifier.size(19.dp))
                                    }
                                }
                                item {
                                    IconButton(
                                        onClick = { editingQuestion = cardQ },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(Icons.Rounded.EditNote, contentDescription = "Edit answer & hook", modifier = Modifier.size(20.dp))
                                    }
                                }
                                item {
                                    IconButton(
                                        onClick = { onToggleBookmark(cardQ.id) },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (isBookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                            contentDescription = "Pin card",
                                            tint = if (isBookmarked) ext.warning else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(19.dp)
                                        )
                                    }
                                }
                                item {
                                    IconButton(
                                        onClick = { onToggleImportant(cardQ) },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (cardQ.isImportant) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                            contentDescription = "Important",
                                            tint = if (cardQ.isImportant) ext.starGold else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(19.dp)
                                        )
                                    }
                                }
                                item {
                                    TextButton(
                                        onClick = {
                                            val vals = CardFontScale.entries
                                            fontScale = vals[(fontScale.ordinal + 1) % vals.size]
                                            onShowMessage("Text size: ${fontScale.label}")
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = "Aa • ${fontScale.label}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        }

                        // Spacious Card Stack (horizontal swipe only -> smooth vertical reading scroll!)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            key(cardQ.id, safeIndex) {
                                val borderColor = when (dominantSwipe) {
                                    SwipeDecision.DONE -> ext.success.copy(alpha = 0.4f + 0.6f * stampProgress)
                                    SwipeDecision.AGAIN -> ext.danger.copy(alpha = 0.4f + 0.6f * stampProgress)
                                    SwipeDecision.REVISED -> MaterialTheme.colorScheme.primary.copy(alpha = 0.4f + 0.6f * stampProgress)
                                    SwipeDecision.SKIP -> ext.warning.copy(alpha = 0.4f + 0.6f * stampProgress)
                                    null -> when {
                                        isDone -> ext.success.copy(alpha = 0.55f)
                                        cardQ.isRevised -> MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                                        else -> ext.cardBorder
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .offset { IntOffset(dragX.roundToInt(), dragY.roundToInt()) }
                                        .graphicsLayer {
                                            rotationZ = (dragX / 52f).coerceIn(-8f, 8f)
                                            rotationY = faceRotationY
                                            cameraDistance = 64f * density.density
                                        }
                                        .pointerInput(cardQ.id, safeIndex, sessionQueue.size) {
                                            detectHorizontalDragGestures(
                                                onDragEnd = {
                                                    if (isAnimatingOut) return@detectHorizontalDragGestures
                                                    val dx = offsetX.value
                                                    when {
                                                        dx > horizontalThresholdPx -> commitDecision(SwipeDecision.DONE, cardQ)
                                                        dx < -horizontalThresholdPx -> commitDecision(SwipeDecision.AGAIN, cardQ)
                                                        else -> {
                                                            crossedThreshold = false
                                                            scope.launch { offsetX.animateTo(0f, spring(stiffness = Spring.StiffnessMedium)) }
                                                        }
                                                    }
                                                },
                                                onDragCancel = {
                                                    crossedThreshold = false
                                                    scope.launch { offsetX.animateTo(0f, spring(stiffness = Spring.StiffnessMedium)) }
                                                },
                                                onHorizontalDrag = { change, dragAmount ->
                                                    if (isAnimatingOut) return@detectHorizontalDragGestures
                                                    change.consume()
                                                    scope.launch {
                                                        offsetX.snapTo(offsetX.value + dragAmount)
                                                        val hit = abs(offsetX.value) > horizontalThresholdPx
                                                        if (hit && !crossedThreshold) {
                                                            crossedThreshold = true
                                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        } else if (!hit) {
                                                            crossedThreshold = false
                                                        }
                                                    }
                                                }
                                            )
                                        }
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null
                                        ) {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            isFlipped = !isFlipped
                                        }
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(24.dp),
                                        color = if (showBackFace) ext.cardSoftBg else MaterialTheme.colorScheme.surface,
                                        border = BorderStroke(if (dominantSwipe != null) 2.2.dp else 1.2.dp, borderColor),
                                        shadowElevation = 4.dp,
                                        modifier = Modifier.fillMaxSize()
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(horizontal = 16.dp, vertical = 14.dp),
                                            verticalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            // Single-line scrollable badge strip (never wraps into 3 lines!)
                                            LazyRow(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                item {
                                                    LumaPillBadge(
                                                        label = when {
                                                            !showBackFace && reverseMode -> "ANSWER"
                                                            showBackFace && reverseMode -> "QUESTION"
                                                            !showBackFace -> "QUESTION"
                                                            else -> "ANSWER"
                                                        },
                                                        color = if (showBackFace) ext.success else MaterialTheme.colorScheme.primary
                                                    )
                                                }
                                                if (!examBlindMode || showBackFace) {
                                                    item { LumaPillBadge(label = cardQ.priority.uppercase(Locale.US), color = priorityColor) }
                                                    if (cardQ.marks.isNotBlank()) {
                                                        item { LumaPillBadge(label = cardQ.marks, color = MaterialTheme.colorScheme.primary) }
                                                    }
                                                    if (resolvedCo.isNotBlank()) {
                                                        item { LumaPillBadge(label = resolvedCo, color = ext.dustyBlue) }
                                                    }
                                                    item { LumaPillBadge(label = "$impactScore% Impact", color = ext.danger) }
                                                } else {
                                                    item { LumaPillBadge(label = "BLIND", color = ext.warning) }
                                                }
                                                if (speedLimitSeconds > 0) {
                                                    val sColor = when {
                                                        speedRemaining <= 8 -> ext.danger
                                                        speedRemaining <= 18 -> ext.warning
                                                        else -> ext.success
                                                    }
                                                    item { LumaPillBadge(label = formatElapsedSeconds(speedRemaining), color = sColor) }
                                                }
                                                if (revCount > 0 && showBackFace) {
                                                    item { LumaPillBadge(label = "Rev ×$revCount", color = ext.warning) }
                                                }
                                            }

                                            if (autoFlipSeconds > 0 && !isFlipped && !commuteAudioActive) {
                                                LinearProgressIndicator(
                                                    progress = { (autoFlipRemaining.toFloat() / autoFlipSeconds.toFloat()).coerceIn(0f, 1f) },
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(3.dp)
                                                        .clip(RoundedCornerShape(2.dp)),
                                                    color = ext.warning,
                                                    trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                                                )
                                            }

                                            LumaDivider()

                                            // Spacious Scrollable Question / Answer Face
                                            Column(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .fillMaxWidth()
                                                    .verticalScroll(rememberScrollState()),
                                                verticalArrangement = Arrangement.Top
                                            ) {
                                                if (!showBackFace) {
                                                    if (!examBlindMode) {
                                                        Text(
                                                            text = chapterLabel,
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                            maxLines = 2,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        Spacer(Modifier.height(10.dp))
                                                    }
                                                    val frontText = if (reverseMode && cardQ.answer.isNotBlank()) cardQ.answer else cardQ.question
                                                    Text(
                                                        text = frontText,
                                                        fontSize = (17.5f * fontScale.multiplier).sp,
                                                        lineHeight = (25.5f * fontScale.multiplier).sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = MaterialTheme.colorScheme.onSurface,
                                                        textAlign = TextAlign.Start,
                                                        modifier = Modifier.fillMaxWidth()
                                                    )
                                                    if (hintStep > 0) {
                                                        Spacer(Modifier.height(14.dp))
                                                        val (hLabel, hText) = buildHintStepText(cardQ, mnemonic, hintStep, chapterLabel, reverseMode)
                                                        Surface(
                                                            shape = RoundedCornerShape(14.dp),
                                                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                                                            border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                                                            modifier = Modifier.fillMaxWidth()
                                                        ) {
                                                            Column(
                                                                modifier = Modifier.padding(12.dp),
                                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                                            ) {
                                                                Text(hLabel, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                                                Text(hText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                                                            }
                                                        }
                                                    }
                                                } else {
                                                    Text(
                                                        text = if (reverseMode) "PROMPT" else "QUESTION",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.Bold,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                    Spacer(Modifier.height(3.dp))
                                                    Text(
                                                        text = if (reverseMode) cardQ.answer.ifBlank { "No answer saved yet." } else cardQ.question,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        fontWeight = FontWeight.Medium,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        lineHeight = 19.sp
                                                    )
                                                    if (mnemonic.isNotBlank()) {
                                                        Spacer(Modifier.height(10.dp))
                                                        Surface(
                                                            shape = RoundedCornerShape(12.dp),
                                                            color = ext.warning.copy(alpha = 0.13f),
                                                            border = BorderStroke(0.8.dp, ext.warning.copy(alpha = 0.45f)),
                                                            modifier = Modifier.fillMaxWidth()
                                                        ) {
                                                            Row(
                                                                modifier = Modifier.padding(10.dp),
                                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                                verticalAlignment = Alignment.CenterVertically
                                                            ) {
                                                                Icon(Icons.Rounded.Psychology, contentDescription = null, tint = ext.warning, modifier = Modifier.size(18.dp))
                                                                Column(modifier = Modifier.weight(1f)) {
                                                                    Text("MEMORY HOOK", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = ext.warning)
                                                                    Text(mnemonic, style = MaterialTheme.typography.bodySmall)
                                                                }
                                                            }
                                                        }
                                                    }
                                                    Spacer(Modifier.height(10.dp))
                                                    if (!reverseMode && cardQ.answer.isNotBlank()) {
                                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                            items(AnswerDisplayMode.entries, key = { it.name }) { mode ->
                                                                LumaFilterPill(
                                                                    label = mode.label,
                                                                    selected = answerDisplayMode == mode,
                                                                    onClick = { answerDisplayMode = mode }
                                                                )
                                                            }
                                                        }
                                                        Spacer(Modifier.height(10.dp))
                                                    }
                                                    when {
                                                        reverseMode -> {
                                                            Text("QUESTION", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = ext.success)
                                                            Spacer(Modifier.height(4.dp))
                                                            Text(
                                                                text = cardQ.question,
                                                                fontSize = (16.5f * fontScale.multiplier).sp,
                                                                lineHeight = (24f * fontScale.multiplier).sp,
                                                                modifier = Modifier.fillMaxWidth()
                                                            )
                                                        }
                                                        cardQ.answer.isBlank() -> {
                                                            Text(
                                                                text = "No answer saved yet. Tap the Edit icon above to add key points and a Memory Hook!",
                                                                style = MaterialTheme.typography.bodyMedium,
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                                            )
                                                        }
                                                        answerDisplayMode == AnswerDisplayMode.CLOZE -> {
                                                            InteractiveClozeAnswerView(
                                                                parts = clozeParts,
                                                                revealedIndices = revealedBlanks,
                                                                fontScaleMultiplier = fontScale.multiplier,
                                                                onRevealBlank = { idx -> revealedBlanks = revealedBlanks + idx },
                                                                onRevealAll = { revealedBlanks = clozeParts.filter { it.isBlank }.map { it.blankIndex }.toSet() }
                                                            )
                                                        }
                                                        answerDisplayMode == AnswerDisplayMode.RUBRIC -> {
                                                            AnswerRubricChecklistView(
                                                                points = rubricPoints,
                                                                checkedIndices = checkedRubric,
                                                                fontScaleMultiplier = fontScale.multiplier,
                                                                onTogglePoint = { idx ->
                                                                    checkedRubric = if (idx in checkedRubric) checkedRubric - idx else checkedRubric + idx
                                                                }
                                                            )
                                                        }
                                                        else -> {
                                                            Text("ANSWER / KEY POINTS", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = ext.success)
                                                            Spacer(Modifier.height(5.dp))
                                                            Text(
                                                                text = cardQ.answer,
                                                                fontSize = (15f * fontScale.multiplier).sp,
                                                                lineHeight = (22.5f * fontScale.multiplier).sp,
                                                                color = MaterialTheme.colorScheme.onSurface,
                                                                modifier = Modifier.fillMaxWidth()
                                                            )
                                                        }
                                                    }
                                                }
                                            }

                                            // Safe Footer Row (weight(1f) + maxLines = 1 prevents vertical character wrapping!)
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                if (!showBackFace) {
                                                    val maxHints = if (reverseMode) 2 else 3
                                                    TextButton(
                                                        onClick = { hintStep = if (hintStep >= maxHints) 0 else hintStep + 1 },
                                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                                    ) {
                                                        Icon(Icons.Rounded.Lightbulb, contentDescription = null, modifier = Modifier.size(16.dp))
                                                        Spacer(Modifier.width(3.dp))
                                                        Text(
                                                            text = if (hintStep == 0) "Hint" else if (hintStep < maxHints) "Hint $hintStep/$maxHints" else "Clear",
                                                            maxLines = 1,
                                                            softWrap = false,
                                                            fontSize = 12.sp
                                                        )
                                                    }
                                                } else {
                                                    TextButton(
                                                        onClick = {
                                                            val text = formatQuestionForClipboard(cardQ, resolvedCo, chapterLabel)
                                                            copyTextToClipboard(context, "Flashcard", text)
                                                            onShowMessage("Copied Q&A.")
                                                        },
                                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                                    ) {
                                                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                                                        Spacer(Modifier.width(3.dp))
                                                        Text("Copy", maxLines = 1, softWrap = false, fontSize = 12.sp)
                                                    }
                                                }

                                                Text(
                                                    text = if (commuteAudioActive) "Audio playing…" else if (showBackFace) "Tap to flip back" else "Tap to flip",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    textAlign = TextAlign.Center,
                                                    modifier = Modifier.weight(1f)
                                                )

                                                TextButton(
                                                    onClick = { showDeckJumpSheet = true },
                                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                                ) {
                                                    Icon(Icons.Rounded.GridView, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(3.dp))
                                                    Text("Queue", maxLines = 1, softWrap = false, fontSize = 12.sp)
                                                }
                                            }
                                        }
                                    }

                                    // Subtle Swipe Stamp Overlay (upright, never mirrored!)
                                    if (dominantSwipe != null && stampProgress > 0.2f) {
                                        val stampColor = when (dominantSwipe) {
                                            SwipeDecision.DONE -> ext.success
                                            SwipeDecision.AGAIN -> ext.danger
                                            SwipeDecision.REVISED -> MaterialTheme.colorScheme.primary
                                            SwipeDecision.SKIP -> ext.warning
                                        }
                                        val stampAlign = when (dominantSwipe) {
                                            SwipeDecision.DONE -> Alignment.TopStart
                                            SwipeDecision.AGAIN -> Alignment.TopEnd
                                            SwipeDecision.REVISED -> Alignment.BottomCenter
                                            SwipeDecision.SKIP -> Alignment.TopCenter
                                        }
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(24.dp),
                                            contentAlignment = stampAlign
                                        ) {
                                            Surface(
                                                shape = RoundedCornerShape(12.dp),
                                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                                                border = BorderStroke(2.2.dp, stampColor),
                                                modifier = Modifier.alpha(stampProgress)
                                            ) {
                                                Text(
                                                    text = dominantSwipe.label,
                                                    fontSize = 18.sp,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    color = stampColor,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Compact Bottom Rating Bar (5 clean non-wrapping actions!)
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(0.9.dp, ext.cardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    FilledTonalButton(
                                        onClick = { commitDecision(SwipeDecision.AGAIN, cardQ, ratingOverride = "AGAIN") },
                                        colors = ButtonDefaults.filledTonalButtonColors(containerColor = ext.danger.copy(alpha = 0.14f), contentColor = ext.danger),
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 2.dp, vertical = 8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text("Again", fontWeight = FontWeight.Bold, fontSize = 11.5.sp, maxLines = 1, softWrap = false)
                                            Text(if (requeueHard) "Now" else "10m", fontSize = 9.5.sp, maxLines = 1, softWrap = false)
                                        }
                                    }
                                    FilledTonalButton(
                                        onClick = { commitDecision(SwipeDecision.SKIP, cardQ) },
                                        colors = ButtonDefaults.filledTonalButtonColors(containerColor = ext.warning.copy(alpha = 0.15f), contentColor = ext.warning),
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 2.dp, vertical = 8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text("Skip", fontWeight = FontWeight.Bold, fontSize = 11.5.sp, maxLines = 1, softWrap = false)
                                            Text("Later", fontSize = 9.5.sp, maxLines = 1, softWrap = false)
                                        }
                                    }
                                    FilledTonalButton(
                                        onClick = { commitDecision(SwipeDecision.REVISED, cardQ, ratingOverride = "REVISED") },
                                        colors = ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f), contentColor = MaterialTheme.colorScheme.primary),
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 2.dp, vertical = 8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text("Revise", fontWeight = FontWeight.Bold, fontSize = 11.5.sp, maxLines = 1, softWrap = false)
                                            Text("1d", fontSize = 9.5.sp, maxLines = 1, softWrap = false)
                                        }
                                    }
                                    FilledTonalButton(
                                        onClick = { commitDecision(SwipeDecision.REVISED, cardQ, ratingOverride = "GOOD") },
                                        colors = ButtonDefaults.filledTonalButtonColors(containerColor = ext.dustyBlue.copy(alpha = 0.16f), contentColor = ext.dustyBlue),
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 2.dp, vertical = 8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text("Good", fontWeight = FontWeight.Bold, fontSize = 11.5.sp, maxLines = 1, softWrap = false)
                                            Text("3d", fontSize = 9.5.sp, maxLines = 1, softWrap = false)
                                        }
                                    }
                                    Button(
                                        onClick = { commitDecision(SwipeDecision.DONE, cardQ, ratingOverride = "EASY") },
                                        colors = ButtonDefaults.buttonColors(containerColor = ext.success),
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 2.dp, vertical = 8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text("Done", fontWeight = FontWeight.Bold, fontSize = 11.5.sp, maxLines = 1, softWrap = false)
                                            Text("7d", fontSize = 9.5.sp, maxLines = 1, softWrap = false)
                                        }
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Swipe ← Again • → Done • Scroll up/down to read",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "Done ${sessionDoneIds.size} • Skip ${sessionSkippedIds.size}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Scratchpad Canvas Dialog
    showScratchpadFor?.let { q ->
        FlashcardScratchpadDialog(questionTitle = q.question, onDismiss = { showScratchpadFor = null })
    }

    // Active Recall Write-and-Check Dialog
    showRecallCheckFor?.let { q ->
        RecallWriteCheckDialog(
            questionText = q.question,
            referenceAnswer = q.answer,
            onDismiss = { showRecallCheckFor = null },
            onApplySuggestedRating = { suggested ->
                val decision = when (suggested) {
                    "EASY" -> SwipeDecision.DONE
                    "GOOD" -> SwipeDecision.REVISED
                    else -> SwipeDecision.AGAIN
                }
                commitDecision(decision, q, ratingOverride = suggested)
            }
        )
    }

    // Studio Quick Settings Dialog
    if (showSettingsSheet) {
        AlertDialog(
            onDismissRequest = { showSettingsSheet = false },
            title = { Text("Flashcard Studio Settings", fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Card Face Order", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LumaFilterPill(label = "Q → A", selected = !reverseMode, onClick = { reverseMode = false })
                        LumaFilterPill(label = "A → Q (Reverse)", selected = reverseMode, onClick = { reverseMode = true })
                    }
                    Text("Answer View", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        AnswerDisplayMode.entries.forEach { m ->
                            LumaFilterPill(label = m.label, selected = answerDisplayMode == m, onClick = { answerDisplayMode = m })
                        }
                    }
                    Text("Font Size", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        CardFontScale.entries.forEach { fs ->
                            LumaFilterPill(label = fs.label, selected = fontScale == fs, onClick = { fontScale = fs })
                        }
                    }
                    Text("Speed Drill (per card)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0, 30, 60, 90, 120).forEach { sec ->
                            LumaFilterPill(label = if (sec == 0) "Off" else "${sec}s", selected = speedLimitSeconds == sec, onClick = { speedLimitSeconds = sec })
                        }
                    }
                    Text("Auto-Reveal Answer Timer", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0, 15, 30, 60).forEach { sec ->
                            LumaFilterPill(label = if (sec == 0) "Off" else "${sec}s", selected = autoFlipSeconds == sec, onClick = { autoFlipSeconds = sec })
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { examBlindMode = !examBlindMode }.padding(vertical = 3.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Exam Blind Mode (hide badges)", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        Switch(checked = examBlindMode, onCheckedChange = { examBlindMode = it })
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { requeueHard = !requeueHard }.padding(vertical = 3.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Re-queue Again cards in session", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        Switch(checked = requeueHard, onCheckedChange = { requeueHard = it })
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSettingsSheet = false }) { Text("Done") } }
        )
    }

    // Queue Jump Dialog
    if (showDeckJumpSheet) {
        AlertDialog(
            onDismissRequest = { showDeckJumpSheet = false },
            title = { Text("Deck Queue (${sessionQueue.size})", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    sessionQueue.forEachIndexed { idx, qid ->
                        val q = questionsById[qid] ?: return@forEachIndexed
                        val st = checkStates[qid]
                        val isCurrent = idx == currentIndex
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else ext.cardSoftBg,
                            modifier = Modifier.fillMaxWidth().clickable {
                                currentIndex = idx
                                isFlipped = false
                                hintStep = 0
                                revealedBlanks = emptySet()
                                checkedRubric = emptySet()
                                showDeckJumpSheet = false
                                resetOffsetsImmediate()
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "${idx + 1}.",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = q.question,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                when {
                                    st?.isDone == true -> Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = ext.success, modifier = Modifier.size(16.dp))
                                    st?.confidence == 1 -> Icon(Icons.Rounded.LocalFireDepartment, contentDescription = null, tint = ext.danger, modifier = Modifier.size(16.dp))
                                    q.isRevised -> Icon(Icons.Rounded.Refresh, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showDeckJumpSheet = false }) { Text("Close") } }
        )
    }

    // Inline Edit Answer + Memory Hook + Tags Dialog
    editingQuestion?.let { target ->
        var answerDraft by remember(target.id) { mutableStateOf(target.answer) }
        var hookDraft by remember(target.id) { mutableStateOf(checkStates[target.id]?.mnemonic.orEmpty()) }
        var tagsDraft by remember(target.id) { mutableStateOf(target.tagsCsv) }
        AlertDialog(
            onDismissRequest = { editingQuestion = null },
            title = { Text("Edit Answer & Memory Hook", fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(target.question, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    OutlinedTextField(
                        value = hookDraft,
                        onValueChange = { hookDraft = it },
                        label = { Text("Memory Hook / Mnemonic (optional)") },
                        singleLine = false,
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = answerDraft,
                        onValueChange = { answerDraft = it },
                        label = { Text("Answer / Key Points") },
                        minLines = 4,
                        maxLines = 9,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = tagsDraft,
                        onValueChange = { tagsDraft = it },
                        label = { Text("Tags (comma separated)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    onSaveMnemonic(target.id, hookDraft)
                    onUpdateQuestion(target.copy(answer = answerDraft.trim(), tagsCsv = tagsDraft.trim(), updatedAt = System.currentTimeMillis()))
                    editingQuestion = null
                    onShowMessage("Saved answer & memory hook.")
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editingQuestion = null }) { Text("Cancel") } }
        )
    }
}

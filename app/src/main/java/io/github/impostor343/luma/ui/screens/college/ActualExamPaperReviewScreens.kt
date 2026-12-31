package io.github.impostor343.luma.ui.screens.college

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import io.github.impostor343.luma.data.db.ActualExamPaperEntity
import io.github.impostor343.luma.data.db.ActualExamQuestionEntity
import io.github.impostor343.luma.domain.ActualExamPaperAnalytics
import io.github.impostor343.luma.domain.ActualExamPaperMetrics
import io.github.impostor343.luma.domain.ActualPaperReviewStatus
import io.github.impostor343.luma.domain.ExamReviewScoring
import io.github.impostor343.luma.domain.QuestionCorrectness
import io.github.impostor343.luma.ui.components.LumaAnimatedProgressBar
import io.github.impostor343.luma.ui.components.LumaCard
import io.github.impostor343.luma.ui.components.LumaDivider
import io.github.impostor343.luma.ui.components.LumaFilterPill
import io.github.impostor343.luma.ui.components.LumaPrimaryButton
import io.github.impostor343.luma.ui.components.LumaTonalButton
import io.github.impostor343.luma.ui.theme.LocalLumaColors
import io.github.impostor343.luma.ui.theme.MonoFontFamily
import java.util.Locale

@Composable
fun ActualExamPaperDetailScreen(
    paper: ActualExamPaperEntity,
    questions: List<ActualExamQuestionEntity>,
    semesterName: String,
    subjectName: String,
    onBack: () -> Unit,
    onEditPaper: () -> Unit,
    onDeletePaper: () -> Unit,
    onOpenQuestionReview: (startIndex: Int) -> Unit,
    onOpenOverallReview: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val ext = LocalLumaColors.current
    val context = LocalContext.current
    val sortedQuestions = remember(questions) { questions.sortedBy { it.sortOrder } }
    val metrics = remember(paper, sortedQuestions) {
        ActualExamPaperAnalytics.compute(paper, sortedQuestions)
    }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    BackHandler { onBack() }

    val firstUnreviewedIndex = remember(sortedQuestions) {
        val idx = sortedQuestions.indexOfFirst { !it.isReviewed }
        if (idx >= 0) idx else 0
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(0.8.dp, ext.cardBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Rounded.ArrowBack, contentDescription = "Back")
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = paper.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "$semesterName • $subjectName",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = onEditPaper) {
                        Icon(Icons.Rounded.Edit, contentDescription = "Edit paper")
                    }
                    IconButton(onClick = { showDeleteConfirm = true }) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete paper", tint = ext.danger)
                    }
                }
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Metadata + Source Attachment Card
            item(key = "paper_meta") {
                LumaCard(contentPadding = PaddingValues(14.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            MetaBadge(text = semesterName, color = MaterialTheme.colorScheme.primary)
                            MetaBadge(text = subjectName, color = ext.dustyBlue)
                            if (paper.examType.isNotBlank()) {
                                MetaBadge(text = paper.examType, color = ext.mutedOrange)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Text(
                                text = "Date: ${paper.examDateIso}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "Total: ${ExamReviewScoring.formatScoreNum(metrics.declaredTotalMarks)}M",
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                                fontWeight = FontWeight.SemiBold
                            )
                            if (paper.durationMinutes > 0) {
                                Text(
                                    text = "${paper.durationMinutes} mins",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (paper.instructions.isNotBlank()) {
                            Text(
                                text = paper.instructions,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (paper.notes.isNotBlank()) {
                            Text(
                                text = "Notes: ${paper.notes}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        if (paper.sourceDocumentUri.isNotBlank()) {
                            Surface(
                                onClick = { openActualExamDocument(context, paper.sourceDocumentUri, onShowMessage) },
                                shape = RoundedCornerShape(10.dp),
                                color = ext.heroSageBg,
                                border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.PictureAsPdf,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = paper.sourceDocumentName.ifBlank { "Open Attached Exam Paper" },
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(
                                        Icons.Rounded.OpenInNew,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Performance & Progress Summary Card
            item(key = "paper_metrics") {
                ExamPaperMetricsCard(
                    paper = paper,
                    metrics = metrics
                )
            }

            // Primary Workflow Buttons
            item(key = "paper_actions") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LumaPrimaryButton(
                        text = when {
                            sortedQuestions.isEmpty() -> "Add Questions"
                            metrics.reviewedCount == 0 -> "Review Questions"
                            metrics.unreviewedCount > 0 -> "Continue Review"
                            else -> "Review Questions"
                        },
                        icon = if (sortedQuestions.isEmpty()) Icons.Rounded.Add else Icons.Rounded.RateReview,
                        onClick = {
                            if (sortedQuestions.isEmpty()) onEditPaper()
                            else onOpenQuestionReview(firstUnreviewedIndex)
                        },
                        modifier = Modifier.weight(1f)
                    )
                    LumaTonalButton(
                        text = if (paper.overallReviewed) "Overall ✓" else "Overall Review",
                        icon = Icons.Rounded.Summarize,
                        onClick = onOpenOverallReview,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Questions Section Header
            item(key = "questions_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Questions (${sortedQuestions.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Reviewed: ${metrics.reviewedCount}/${metrics.totalQuestions}",
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (sortedQuestions.isEmpty()) {
                item(key = "no_questions_yet") {
                    LumaCard(contentPadding = PaddingValues(18.dp)) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "No questions on this paper yet",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Tap Edit to add questions from Question Bank, manually, or with AI Import.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                itemsIndexed(sortedQuestions, key = { _, q -> q.id }) { idx, q ->
                    val dispNum = ActualExamPaperAnalytics.displayNumber(q)
                    val effMarks = ActualExamPaperAnalytics.effectiveObtainedMarks(q)
                    val correctness = QuestionCorrectness.fromCode(q.correctness)
                    LumaCard(
                        onClick = { onOpenQuestionReview(idx) },
                        contentPadding = PaddingValues(13.dp),
                        borderColor = when {
                            q.needsCorrectionFlag -> ext.warning.copy(alpha = 0.65f)
                            q.isReviewed -> ext.success.copy(alpha = 0.40f)
                            else -> ext.cardBorder
                        }
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(7.dp),
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                    ) {
                                        Text(
                                            text = dispNum,
                                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                        )
                                    }
                                    if (q.sectionTitle.isNotBlank()) {
                                        Text(
                                            text = q.sectionTitle,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                // Right score / status pill
                                val scoreLabel = when {
                                    !q.isReviewed -> "Unreviewed • ${ExamReviewScoring.formatScoreNum(q.maxMarks)}M"
                                    !q.attempted -> "Not Attempted (0/${ExamReviewScoring.formatScoreNum(q.maxMarks)}M)"
                                    effMarks != null -> "${ExamReviewScoring.formatScoreNum(effMarks)} / ${ExamReviewScoring.formatScoreNum(q.maxMarks)}M"
                                    else -> "Reviewed • ${ExamReviewScoring.formatScoreNum(q.maxMarks)}M"
                                }
                                val badgeColor = when {
                                    !q.isReviewed -> MaterialTheme.colorScheme.onSurfaceVariant
                                    correctness == QuestionCorrectness.CORRECT -> ext.success
                                    correctness == QuestionCorrectness.PARTIAL -> ext.warning
                                    correctness == QuestionCorrectness.INCORRECT || !q.attempted -> ext.danger
                                    else -> MaterialTheme.colorScheme.primary
                                }
                                Surface(
                                    shape = RoundedCornerShape(7.dp),
                                    color = badgeColor.copy(alpha = 0.14f)
                                ) {
                                    Text(
                                        text = scoreLabel,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                        fontWeight = FontWeight.SemiBold,
                                        color = badgeColor,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                    )
                                }
                            }

                            Text(
                                text = q.questionText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (correctness != null) {
                                    Text(
                                        text = correctness.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = when (correctness) {
                                            QuestionCorrectness.CORRECT -> ext.success
                                            QuestionCorrectness.PARTIAL -> ext.warning
                                            QuestionCorrectness.INCORRECT -> ext.danger
                                        }
                                    )
                                }
                                if (q.difficulty.isNotBlank()) {
                                    Text(
                                        text = "• ${q.difficulty}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (q.topicOrUnit.isNotBlank()) {
                                    Text(
                                        text = "• ${q.topicOrUnit}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                }
                                if (q.needsCorrectionFlag) {
                                    Text(
                                        text = "⚠ Needs Check",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ext.warning,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            shape = RoundedCornerShape(24.dp),
            title = { Text("Delete Actual Exam Paper?", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Delete \"${paper.title}\" and all its question reviews? Your original Subject Question Bank entries will NOT be modified or deleted.",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        onDeletePaper()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ext.danger)
                ) {
                    Text("Delete Paper")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
internal fun ExamPaperMetricsCard(
    paper: ActualExamPaperEntity,
    metrics: ActualExamPaperMetrics
) {
    val ext = LocalLumaColors.current
    val statusColor = when (metrics.reviewStatus) {
        ActualPaperReviewStatus.NOT_STARTED -> MaterialTheme.colorScheme.onSurfaceVariant
        ActualPaperReviewStatus.IN_PROGRESS -> ext.warning
        ActualPaperReviewStatus.COMPLETED -> ext.success
    }
    val progress = if (metrics.totalQuestions > 0) {
        metrics.reviewedCount.toFloat() / metrics.totalQuestions.toFloat()
    } else if (paper.overallReviewed) 1f else 0f

    LumaCard(contentPadding = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Examination Performance",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = statusColor.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = metrics.reviewStatus.label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = statusColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            // Progress indicator
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Reviewed: ${metrics.reviewedCount}/${metrics.totalQuestions} questions",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (paper.overallReviewed) "Overall Review: Done" else "Overall Review: Pending",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (paper.overallReviewed) ext.success else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                LumaAnimatedProgressBar(
                    progress = progress,
                    color = statusColor,
                    height = 6.dp
                )
            }

            // Score summary — strictly separating evaluated vs unreviewed (no fake zeroes!)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MetricTile(
                    label = "Total Marks",
                    value = "${ExamReviewScoring.formatScoreNum(metrics.declaredTotalMarks)}M",
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = if (metrics.isFullyGraded) "Marks Obtained" else "Graded Marks",
                    value = if (metrics.gradedCount > 0) {
                        "${ExamReviewScoring.formatScoreNum(metrics.evaluatedObtainedMarks)} / ${ExamReviewScoring.formatScoreNum(metrics.evaluatedMaxMarks)}"
                    } else "—",
                    highlight = metrics.gradedCount > 0,
                    modifier = Modifier.weight(1.15f)
                )
                MetricTile(
                    label = if (metrics.isFullyGraded) "Final %" else "Evaluated %",
                    value = when {
                        metrics.finalPercentage != null -> String.format(Locale.US, "%.1f%%", metrics.finalPercentage)
                        metrics.evaluatedPercentage != null -> String.format(Locale.US, "%.1f%%*", metrics.evaluatedPercentage)
                        else -> "—"
                    },
                    highlight = metrics.finalPercentage != null || metrics.evaluatedPercentage != null,
                    modifier = Modifier.weight(0.95f)
                )
            }

            if (!metrics.isFullyGraded && metrics.unreviewedCount > 0) {
                Text(
                    text = "* Evaluated across ${metrics.gradedCount}/${metrics.totalQuestions} graded question(s). ${metrics.unreviewedCount} unreviewed question(s) are excluded (never counted as 0).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Breakdown row
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item { BreakdownChip("Attempted: ${metrics.attemptedCount}", MaterialTheme.colorScheme.primary) }
                item { BreakdownChip("Not Attempted: ${metrics.notAttemptedCount}", ext.mutedOrange) }
                item { BreakdownChip("Correct: ${metrics.correctCount}", ext.success) }
                item { BreakdownChip("Partial: ${metrics.partialCount}", ext.warning) }
                item { BreakdownChip("Incorrect: ${metrics.incorrectCount}", ext.danger) }
                item { BreakdownChip("Unreviewed: ${metrics.unreviewedCount}", MaterialTheme.colorScheme.onSurfaceVariant) }
            }

            if (!metrics.marksConsistencyNote.isNullOrBlank()) {
                Text(
                    text = metrics.marksConsistencyNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = ext.warning
                )
            }
        }
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    highlight: Boolean = false
) {
    val ext = LocalLumaColors.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = if (highlight) ext.heroSageBg else ext.cardSoftBg,
        border = BorderStroke(0.75.dp, ext.cardBorder)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall.copy(fontFamily = MonoFontFamily),
                fontWeight = FontWeight.Bold,
                color = if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun BreakdownChip(label: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = color.copy(alpha = 0.12f)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = color,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun MetaBadge(text: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = color.copy(alpha = 0.13f)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun IndividualQuestionReviewScreen(
    paper: ActualExamPaperEntity,
    questions: List<ActualExamQuestionEntity>,
    initialIndex: Int,
    onBack: () -> Unit,
    onSaveQuestion: (ActualExamQuestionEntity) -> Unit,
    onOpenOverallReview: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val ext = LocalLumaColors.current
    val sortedQuestions = remember(questions) { questions.sortedBy { it.sortOrder } }
    if (sortedQuestions.isEmpty()) {
        onBack()
        return
    }

    var currentIndex by remember(paper.id) {
        mutableIntStateOf(initialIndex.coerceIn(0, sortedQuestions.lastIndex))
    }
    val currentQ = sortedQuestions[currentIndex.coerceIn(0, sortedQuestions.lastIndex)]
    val reviewedCount = remember(sortedQuestions) { sortedQuestions.count { it.isReviewed } }

    // Per-question draft state keyed by currentQ.id
    var isReviewed by remember(currentQ.id) { mutableStateOf(currentQ.isReviewed) }
    var attempted by remember(currentQ.id) { mutableStateOf(currentQ.attempted) }
    var marksText by remember(currentQ.id) {
        mutableStateOf(
            currentQ.marksObtained?.let { ExamReviewScoring.formatScoreNum(it) }.orEmpty()
        )
    }
    var correctness by remember(currentQ.id) { mutableStateOf(currentQ.correctness) }
    var difficulty by remember(currentQ.id) { mutableStateOf(currentQ.difficulty) }
    var topicOrUnit by remember(currentQ.id) { mutableStateOf(currentQ.topicOrUnit) }
    var attemptedAnswer by remember(currentQ.id) { mutableStateOf(currentQ.attemptedAnswer) }
    var referenceAnswer by remember(currentQ.id) { mutableStateOf(currentQ.referenceAnswer) }
    var whatIDidWell by remember(currentQ.id) { mutableStateOf(currentQ.whatIDidWell) }
    var whatIDidWrong by remember(currentQ.id) { mutableStateOf(currentQ.whatIDidWrong) }
    var whatToImprove by remember(currentQ.id) { mutableStateOf(currentQ.whatToImprove) }
    var personalNotes by remember(currentQ.id) { mutableStateOf(currentQ.personalNotes) }
    var needsFlag by remember(currentQ.id) { mutableStateOf(currentQ.needsCorrectionFlag) }
    var marksError by remember(currentQ.id) { mutableStateOf<String?>(null) }

    fun buildUpdatedQuestion(forceReviewed: Boolean): ActualExamQuestionEntity? {
        val rawMarks = marksText.trim()
        val parsedMarks = if (!attempted) {
            0.0
        } else if (rawMarks.isBlank()) {
            null
        } else {
            val v = rawMarks.toDoubleOrNull()
            if (v == null || v < 0.0 || v > currentQ.maxMarks + 0.0001) {
                marksError = "Marks obtained must be between 0 and ${ExamReviewScoring.formatScoreNum(currentQ.maxMarks)}."
                return null
            }
            v
        }
        marksError = null
        val anyReviewContent = parsedMarks != null ||
            !attempted ||
            correctness.isNotBlank() ||
            difficulty.isNotBlank() ||
            attemptedAnswer.isNotBlank() ||
            whatIDidWell.isNotBlank() ||
            whatIDidWrong.isNotBlank() ||
            whatToImprove.isNotBlank() ||
            personalNotes.isNotBlank()

        val resolvedReviewed = when {
            forceReviewed -> true
            isReviewed -> true
            anyReviewContent -> true
            else -> false
        }

        return currentQ.copy(
            isReviewed = resolvedReviewed,
            attempted = attempted,
            marksObtained = if (!attempted) 0.0 else parsedMarks,
            correctness = correctness,
            difficulty = difficulty,
            topicOrUnit = topicOrUnit.trim(),
            attemptedAnswer = attemptedAnswer.trim(),
            referenceAnswer = referenceAnswer.trim(),
            whatIDidWell = whatIDidWell.trim(),
            whatIDidWrong = whatIDidWrong.trim(),
            whatToImprove = whatToImprove.trim(),
            personalNotes = personalNotes.trim(),
            needsCorrectionFlag = needsFlag,
            correctionNote = if (needsFlag) currentQ.correctionNote else "",
            updatedAt = System.currentTimeMillis()
        )
    }

    fun persistCurrent(forceReviewed: Boolean, showToast: Boolean = false): Boolean {
        val updated = buildUpdatedQuestion(forceReviewed) ?: return false
        onSaveQuestion(updated)
        if (showToast) onShowMessage("Saved review for ${ActualExamPaperAnalytics.displayNumber(updated)}")
        return true
    }

    BackHandler {
        persistCurrent(forceReviewed = false)
        onBack()
    }

    val scrollState = rememberScrollState()
    LaunchedEffect(currentQ.id) { scrollState.scrollTo(0) }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(0.8.dp, ext.cardBorder)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = {
                            persistCurrent(forceReviewed = false)
                            onBack()
                        }) {
                            Icon(Icons.Rounded.ArrowBack, contentDescription = "Back to paper")
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Question ${currentIndex + 1} of ${sortedQuestions.size}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Reviewed: $reviewedCount/${sortedQuestions.size} questions • ${paper.title}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        TextButton(onClick = { persistCurrent(forceReviewed = false, showToast = true) }) {
                            Text("Save", fontWeight = FontWeight.Bold)
                        }
                    }
                    LumaAnimatedProgressBar(
                        progress = reviewedCount.toFloat() / sortedQuestions.size.coerceAtLeast(1).toFloat(),
                        height = 3.dp
                    )
                }
            }
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(0.85.dp, ext.cardBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = {
                            if (persistCurrent(forceReviewed = false) && currentIndex > 0) {
                                currentIndex -= 1
                            }
                        },
                        enabled = currentIndex > 0,
                        modifier = Modifier
                            .weight(0.38f)
                            .defaultMinSize(minHeight = 48.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Rounded.ChevronLeft, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("Prev", maxLines = 1)
                    }

                    val isLast = currentIndex >= sortedQuestions.lastIndex
                    LumaPrimaryButton(
                        text = if (isLast) "Save & Overall Review" else "Save & Next",
                        icon = if (isLast) Icons.Rounded.DoneAll else Icons.Rounded.ChevronRight,
                        onClick = {
                            if (persistCurrent(forceReviewed = true)) {
                                if (isLast) onOpenOverallReview()
                                else currentIndex += 1
                            }
                        },
                        modifier = Modifier.weight(0.62f)
                    )
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Original Question Card
            LumaCard(contentPadding = PaddingValues(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            ) {
                                Text(
                                    text = ActualExamPaperAnalytics.displayNumber(currentQ),
                                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = MonoFontFamily),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                            if (currentQ.sectionTitle.isNotBlank()) {
                                MetaBadge(currentQ.sectionTitle, ext.dustyBlue)
                            }
                            if (currentQ.questionType.isNotBlank()) {
                                MetaBadge(currentQ.questionType, ext.mutedOrange)
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = ext.stoneButtonBg
                        ) {
                            Text(
                                text = "Max ${ExamReviewScoring.formatScoreNum(currentQ.maxMarks)}M",
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Text(
                        text = currentQ.questionText,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    if (currentQ.imageUri.isNotBlank()) {
                        AsyncImage(
                            model = currentQ.imageUri,
                            contentDescription = "Question diagram",
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp)
                                .clip(RoundedCornerShape(12.dp)),
                            contentScale = ContentScale.Fit
                        )
                    }

                    if (needsFlag) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = ext.warning.copy(alpha = 0.14f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = currentQ.correctionNote.ifBlank { "Flagged for verification during import" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ext.warning,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = { needsFlag = false }) {
                                    Text("Clear Flag", color = ext.warning)
                                }
                            }
                        }
                    }
                }
            }

            // Scoring & Evaluation Card (all fields optional!)
            LumaCard(contentPadding = PaddingValues(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "Question Evaluation",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "All fields optional — save partial progress anytime",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Reviewed", style = MaterialTheme.typography.labelMedium)
                            Switch(checked = isReviewed, onCheckedChange = { isReviewed = it })
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Attempted in Exam?", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Switch(
                            checked = attempted,
                            onCheckedChange = {
                                attempted = it
                                marksError = null
                                if (!it) {
                                    marksText = "0"
                                    correctness = ""
                                }
                            }
                        )
                    }

                    if (attempted) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(
                                value = marksText,
                                onValueChange = { raw ->
                                    marksText = raw.filter { c -> c.isDigit() || c == '.' }
                                    val parsed = marksText.toDoubleOrNull()
                                    marksError = if (parsed != null && parsed > currentQ.maxMarks + 0.0001) {
                                        "Cannot exceed max marks (${ExamReviewScoring.formatScoreNum(currentQ.maxMarks)}M)"
                                    } else null
                                    if (parsed != null && parsed <= currentQ.maxMarks + 0.0001) {
                                        isReviewed = true
                                    }
                                },
                                label = { Text("Marks Obtained (0 – ${ExamReviewScoring.formatScoreNum(currentQ.maxMarks)})") },
                                placeholder = { Text("Leave blank if not graded yet") },
                                isError = !marksError.isNullOrBlank(),
                                supportingText = marksError?.let { err -> { Text(err, color = ext.danger) } },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (currentQ.maxMarks > 0.0) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    LumaFilterPill(
                                        label = "0M",
                                        selected = marksText == "0",
                                        onClick = { marksText = "0"; marksError = null; isReviewed = true }
                                    )
                                    val halfStr = ExamReviewScoring.formatScoreNum(currentQ.maxMarks / 2.0)
                                    LumaFilterPill(
                                        label = "Half ($halfStr)",
                                        selected = marksText == halfStr,
                                        onClick = { marksText = halfStr; marksError = null; isReviewed = true }
                                    )
                                    val fullStr = ExamReviewScoring.formatScoreNum(currentQ.maxMarks)
                                    LumaFilterPill(
                                        label = "Full ($fullStr)",
                                        selected = marksText == fullStr,
                                        onClick = { marksText = fullStr; marksError = null; isReviewed = true }
                                    )
                                }
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Correctness", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(QuestionCorrectness.entries) { c ->
                                    LumaFilterPill(
                                        label = c.label,
                                        selected = correctness == c.code,
                                        onClick = {
                                            correctness = if (correctness == c.code) "" else c.code
                                            if (correctness.isNotBlank()) isReviewed = true
                                        }
                                    )
                                }
                            }
                        }
                    } else {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = ext.cardSoftBg,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Marked as Not Attempted — once reviewed, scores 0 / ${ExamReviewScoring.formatScoreNum(currentQ.maxMarks)}M.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Question Difficulty", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(ActualExamPaperAnalytics.DIFFICULTY_LEVELS) { lvl ->
                                LumaFilterPill(
                                    label = lvl,
                                    selected = difficulty.equals(lvl, ignoreCase = true),
                                    onClick = { difficulty = if (difficulty.equals(lvl, ignoreCase = true)) "" else lvl }
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = topicOrUnit,
                        onValueChange = { topicOrUnit = it },
                        label = { Text("Topic / Unit (optional)") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // Answers & Reflection Card (all optional)
            LumaCard(contentPadding = PaddingValues(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Answers & Reflection (Optional)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    OutlinedTextField(
                        value = attemptedAnswer,
                        onValueChange = { attemptedAnswer = it },
                        label = { Text("My Attempted Answer") },
                        minLines = 2,
                        maxLines = 6,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = referenceAnswer,
                        onValueChange = { referenceAnswer = it },
                        label = { Text("Expected / Reference Answer") },
                        minLines = 2,
                        maxLines = 6,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = whatIDidWell,
                        onValueChange = { whatIDidWell = it },
                        label = { Text("What I Did Well") },
                        minLines = 2,
                        maxLines = 4,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = whatIDidWrong,
                        onValueChange = { whatIDidWrong = it },
                        label = { Text("What I Did Wrong") },
                        minLines = 2,
                        maxLines = 4,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = whatToImprove,
                        onValueChange = { whatToImprove = it },
                        label = { Text("What I Should Improve") },
                        minLines = 2,
                        maxLines = 4,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = personalNotes,
                        onValueChange = { personalNotes = it },
                        label = { Text("Personal Notes") },
                        minLines = 2,
                        maxLines = 4,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
fun ActualExamOverallReviewScreen(
    paper: ActualExamPaperEntity,
    questions: List<ActualExamQuestionEntity>,
    semesterName: String,
    subjectName: String,
    onBack: () -> Unit,
    onSaveOverallReview: (ActualExamPaperEntity) -> Unit
) {
    val ext = LocalLumaColors.current
    val metrics = remember(paper, questions) {
        ActualExamPaperAnalytics.compute(paper, questions)
    }

    var paperDifficulty by remember(paper.id) { mutableStateOf(paper.paperDifficulty) }
    var overallExperience by remember(paper.id) { mutableStateOf(paper.overallExperience) }
    var whatWentWell by remember(paper.id) { mutableStateOf(paper.overallWhatWentWell) }
    var whatWentWrong by remember(paper.id) { mutableStateOf(paper.overallWhatWentWrong) }
    var confidentTopics by remember(paper.id) { mutableStateOf(paper.confidentTopics) }
    var struggledTopics by remember(paper.id) { mutableStateOf(paper.struggledTopics) }
    var timeManagement by remember(paper.id) { mutableStateOf(paper.timeManagementNote) }
    var mistakesMade by remember(paper.id) { mutableStateOf(paper.mistakesMade) }
    var improvementPlan by remember(paper.id) { mutableStateOf(paper.improvementPlan) }
    var personalNotes by remember(paper.id) { mutableStateOf(paper.overallPersonalNotes) }
    var markCompleted by remember(paper.id) { mutableStateOf(true) }

    BackHandler { onBack() }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(0.8.dp, ext.cardBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Rounded.ArrowBack, contentDescription = "Back")
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Overall Paper Review",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${paper.title} • $semesterName • $subjectName",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(0.85.dp, ext.cardBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onBack,
                        modifier = Modifier
                            .weight(0.35f)
                            .defaultMinSize(minHeight = 48.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Back")
                    }
                    LumaPrimaryButton(
                        text = "Save Overall Review",
                        icon = Icons.Rounded.Check,
                        onClick = {
                            onSaveOverallReview(
                                paper.copy(
                                    overallReviewed = markCompleted,
                                    paperDifficulty = paperDifficulty.trim(),
                                    overallExperience = overallExperience.trim(),
                                    overallWhatWentWell = whatWentWell.trim(),
                                    overallWhatWentWrong = whatWentWrong.trim(),
                                    confidentTopics = confidentTopics.trim(),
                                    struggledTopics = struggledTopics.trim(),
                                    timeManagementNote = timeManagement.trim(),
                                    mistakesMade = mistakesMade.trim(),
                                    improvementPlan = improvementPlan.trim(),
                                    overallPersonalNotes = personalNotes.trim(),
                                    updatedAt = System.currentTimeMillis()
                                )
                            )
                        },
                        modifier = Modifier.weight(0.65f)
                    )
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ExamPaperMetricsCard(paper = paper, metrics = metrics)

            LumaCard(contentPadding = PaddingValues(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
                    Text(
                        text = "Overall Reflection",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Savable independently of individual question reviews — capture your full exam takeaways.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Overall Paper Difficulty", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(ActualExamPaperAnalytics.PAPER_DIFFICULTY_LEVELS) { lvl ->
                                LumaFilterPill(
                                    label = lvl,
                                    selected = paperDifficulty.equals(lvl, ignoreCase = true),
                                    onClick = { paperDifficulty = if (paperDifficulty.equals(lvl, ignoreCase = true)) "" else lvl }
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = overallExperience,
                        onValueChange = { overallExperience = it },
                        label = { Text("Overall Examination Experience") },
                        minLines = 2,
                        maxLines = 5,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = whatWentWell,
                        onValueChange = { whatWentWell = it },
                        label = { Text("What Went Well") },
                        minLines = 2,
                        maxLines = 4,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = whatWentWrong,
                        onValueChange = { whatWentWrong = it },
                        label = { Text("What Went Wrong") },
                        minLines = 2,
                        maxLines = 4,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = confidentTopics,
                        onValueChange = { confidentTopics = it },
                        label = { Text("Topics I Was Confident In") },
                        minLines = 2,
                        maxLines = 4,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = struggledTopics,
                        onValueChange = { struggledTopics = it },
                        label = { Text("Topics I Struggled With") },
                        minLines = 2,
                        maxLines = 4,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = timeManagement,
                        onValueChange = { timeManagement = it },
                        label = { Text("Time Management") },
                        minLines = 2,
                        maxLines = 4,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = mistakesMade,
                        onValueChange = { mistakesMade = it },
                        label = { Text("Mistakes I Made") },
                        minLines = 2,
                        maxLines = 4,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = improvementPlan,
                        onValueChange = { improvementPlan = it },
                        label = { Text("What to Improve Before Next Exam") },
                        minLines = 2,
                        maxLines = 4,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = personalNotes,
                        onValueChange = { personalNotes = it },
                        label = { Text("Additional Personal Notes") },
                        minLines = 2,
                        maxLines = 4,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { markCompleted = !markCompleted },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Mark Overall Review as Completed",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Switch(checked = markCompleted, onCheckedChange = { markCompleted = it })
                    }
                }
            }
        }
    }
}

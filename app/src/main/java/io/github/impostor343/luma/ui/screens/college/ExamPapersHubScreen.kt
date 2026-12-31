package io.github.impostor343.luma.ui.screens.college

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.impostor343.luma.data.db.ActualExamPaperEntity
import io.github.impostor343.luma.data.db.ActualExamQuestionEntity
import io.github.impostor343.luma.data.db.PredictedPaperEntity
import io.github.impostor343.luma.data.db.SemesterEntity
import io.github.impostor343.luma.data.db.SubjectChapterEntity
import io.github.impostor343.luma.data.db.SubjectEntity
import io.github.impostor343.luma.data.db.SubjectQuestionEntity
import io.github.impostor343.luma.domain.ActualExamPaperAnalytics
import io.github.impostor343.luma.domain.ActualPaperReviewStatus
import io.github.impostor343.luma.domain.ExamReviewScoring
import io.github.impostor343.luma.domain.SemesterIsolationEngine
import io.github.impostor343.luma.ui.components.LumaAnimatedProgressBar
import io.github.impostor343.luma.ui.components.LumaCard
import io.github.impostor343.luma.ui.components.LumaEmptyState
import io.github.impostor343.luma.ui.components.LumaFilterPill
import io.github.impostor343.luma.ui.components.LumaPrimaryButton
import io.github.impostor343.luma.ui.components.LumaSegmentedControl
import io.github.impostor343.luma.ui.components.LumaTonalButton
import io.github.impostor343.luma.ui.theme.LocalLumaColors
import io.github.impostor343.luma.ui.theme.MonoFontFamily
import java.util.Locale

enum class ExamPaperWorkflowTab(val label: String) {
    ACTUAL_EXAM_REVIEWS("Actual Papers"),
    PAPER_PREDICTION("Paper Prediction")
}

private enum class ActualPaperSortMode(val label: String) {
    EXAM_DATE("Exam Date"),
    SEMESTER("Semester"),
    SUBJECT("Subject"),
    UPDATED("Recently Updated")
}

private sealed interface ActualPaperSubRoute {
    data object List : ActualPaperSubRoute
    data class Detail(val paperId: String) : ActualPaperSubRoute
    data class CreateOrEdit(
        val paperId: String? = null,
        val openAiImportImmediately: Boolean = false
    ) : ActualPaperSubRoute
    data class QuestionReview(val paperId: String, val startIndex: Int) : ActualPaperSubRoute
    data class OverallReview(val paperId: String) : ActualPaperSubRoute
}

@Composable
fun ExamPapersHubScreen(
    initialWorkflow: ExamPaperWorkflowTab = ExamPaperWorkflowTab.ACTUAL_EXAM_REVIEWS,
    todayIso: String,
    semesters: List<SemesterEntity>,
    allSubjects: List<SubjectEntity>,
    allChapters: List<SubjectChapterEntity>,
    allBankQuestions: List<SubjectQuestionEntity>,
    predictedPapers: List<PredictedPaperEntity>,
    actualExamPapers: List<ActualExamPaperEntity>,
    actualExamQuestions: List<ActualExamQuestionEntity>,
    onBack: () -> Unit,
    onSavePredictedPaper: (PredictedPaperEntity) -> Unit,
    onDeletePredictedPaper: (String) -> Unit,
    onUpdateBankQuestion: (SubjectQuestionEntity) -> Unit,
    onSaveActualPaperWithQuestions: (ActualExamPaperEntity, List<ActualExamQuestionEntity>, Set<String>) -> Unit,
    onSaveActualQuestion: (ActualExamQuestionEntity) -> Unit,
    onSaveActualOverallReview: (ActualExamPaperEntity) -> Unit,
    onDeleteActualPaper: (String) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val ext = LocalLumaColors.current
    var activeTab by remember { mutableStateOf(initialWorkflow) }
    var subRoute by remember { mutableStateOf<ActualPaperSubRoute>(ActualPaperSubRoute.List) }

    val semestersById = remember(semesters) { semesters.associateBy { it.id } }
    val subjectsById = remember(allSubjects) { allSubjects.associateBy { it.id } }
    val questionsByPaperId = remember(actualExamQuestions) {
        actualExamQuestions.groupBy { it.paperId }.mapValues { (_, list) -> list.sortedBy { it.sortOrder } }
    }

    fun semNameFor(paper: ActualExamPaperEntity): String =
        semestersById[paper.semesterId]?.name ?: paper.semesterNameSnapshot.ifBlank { "Semester" }

    fun subNameFor(paper: ActualExamPaperEntity): String =
        subjectsById[paper.subjectId]?.name ?: paper.subjectNameSnapshot.ifBlank { "Subject" }

    // Actual Exam Paper history filters
    var filterSemesterId by remember { mutableStateOf<String?>(null) }
    var filterSubjectId by remember { mutableStateOf<String?>(null) }
    var sortMode by remember { mutableStateOf(ActualPaperSortMode.EXAM_DATE) }
    var searchQuery by remember { mutableStateOf("") }
    var pendingDeletePaper by remember { mutableStateOf<ActualExamPaperEntity?>(null) }

    // Paper Prediction tab strict semester -> subject selectors
    val defaultPredSemId = remember(semesters) {
        semesters.firstOrNull { it.isActive }?.id ?: semesters.firstOrNull()?.id ?: ""
    }
    var predSemesterId by remember { mutableStateOf(defaultPredSemId) }
    val predSemesterSubjects = remember(predSemesterId, allSubjects) {
        SemesterIsolationEngine.subjectsForSemester(predSemesterId, allSubjects)
    }
    var predSubjectId by remember(predSemesterId, predSemesterSubjects) {
        mutableStateOf(predSemesterSubjects.firstOrNull()?.id.orEmpty())
    }

    // Sub-routes for Actual Exam Paper workflow
    when (val route = subRoute) {
        is ActualPaperSubRoute.CreateOrEdit -> {
            val existingPaper = route.paperId?.let { id -> actualExamPapers.firstOrNull { it.id == id } }
            val existingQs = existingPaper?.let { questionsByPaperId[it.id].orEmpty() }.orEmpty()
            ActualExamPaperEditorScreen(
                initialPaper = existingPaper,
                initialQuestions = existingQs,
                semesters = semesters,
                allSubjects = allSubjects,
                allChapters = allChapters,
                allBankQuestions = allBankQuestions,
                todayIso = todayIso,
                defaultSemesterId = filterSemesterId,
                openAiImportImmediately = route.openAiImportImmediately,
                onCancel = {
                    subRoute = if (existingPaper != null) ActualPaperSubRoute.Detail(existingPaper.id)
                    else ActualPaperSubRoute.List
                },
                onSave = { savedPaper, savedQs, optInIds ->
                    onSaveActualPaperWithQuestions(savedPaper, savedQs, optInIds)
                    subRoute = ActualPaperSubRoute.Detail(savedPaper.id)
                },
                onShowMessage = onShowMessage
            )
            return
        }

        is ActualPaperSubRoute.Detail -> {
            val paper = actualExamPapers.firstOrNull { it.id == route.paperId }
            if (paper == null) {
                subRoute = ActualPaperSubRoute.List
            } else {
                ActualExamPaperDetailScreen(
                    paper = paper,
                    questions = questionsByPaperId[paper.id].orEmpty(),
                    semesterName = semNameFor(paper),
                    subjectName = subNameFor(paper),
                    onBack = { subRoute = ActualPaperSubRoute.List },
                    onEditPaper = { subRoute = ActualPaperSubRoute.CreateOrEdit(paperId = paper.id) },
                    onDeletePaper = {
                        onDeleteActualPaper(paper.id)
                        subRoute = ActualPaperSubRoute.List
                    },
                    onOpenQuestionReview = { startIdx ->
                        subRoute = ActualPaperSubRoute.QuestionReview(paper.id, startIdx)
                    },
                    onOpenOverallReview = {
                        subRoute = ActualPaperSubRoute.OverallReview(paper.id)
                    },
                    onShowMessage = onShowMessage
                )
                return
            }
        }

        is ActualPaperSubRoute.QuestionReview -> {
            val paper = actualExamPapers.firstOrNull { it.id == route.paperId }
            if (paper == null) {
                subRoute = ActualPaperSubRoute.List
            } else {
                IndividualQuestionReviewScreen(
                    paper = paper,
                    questions = questionsByPaperId[paper.id].orEmpty(),
                    initialIndex = route.startIndex,
                    onBack = { subRoute = ActualPaperSubRoute.Detail(paper.id) },
                    onSaveQuestion = onSaveActualQuestion,
                    onOpenOverallReview = { subRoute = ActualPaperSubRoute.OverallReview(paper.id) },
                    onShowMessage = onShowMessage
                )
                return
            }
        }

        is ActualPaperSubRoute.OverallReview -> {
            val paper = actualExamPapers.firstOrNull { it.id == route.paperId }
            if (paper == null) {
                subRoute = ActualPaperSubRoute.List
            } else {
                ActualExamOverallReviewScreen(
                    paper = paper,
                    questions = questionsByPaperId[paper.id].orEmpty(),
                    semesterName = semNameFor(paper),
                    subjectName = subNameFor(paper),
                    onBack = { subRoute = ActualPaperSubRoute.Detail(paper.id) },
                    onSaveOverallReview = { updated ->
                        onSaveActualOverallReview(updated)
                        subRoute = ActualPaperSubRoute.Detail(paper.id)
                    }
                )
                return
            }
        }

        ActualPaperSubRoute.List -> Unit
    }

    BackHandler { onBack() }

    // Filter subjects strictly to selected semester when a semester filter is active
    val availableFilterSubjects = remember(filterSemesterId, allSubjects) {
        if (filterSemesterId != null) {
            SemesterIsolationEngine.subjectsForSemester(filterSemesterId!!, allSubjects)
        } else {
            allSubjects.sortedBy { it.name.lowercase(Locale.US) }
        }
    }

    val filteredActualPapers = remember(actualExamPapers, filterSemesterId, filterSubjectId, searchQuery, sortMode, semestersById, subjectsById) {
        val q = searchQuery.trim().lowercase(Locale.US)
        val base = actualExamPapers.filter { p ->
            val matchSem = filterSemesterId == null || p.semesterId == filterSemesterId
            val matchSub = filterSubjectId == null || p.subjectId == filterSubjectId
            val matchText = q.isBlank() ||
                p.title.lowercase(Locale.US).contains(q) ||
                semNameFor(p).lowercase(Locale.US).contains(q) ||
                subNameFor(p).lowercase(Locale.US).contains(q) ||
                p.examType.lowercase(Locale.US).contains(q) ||
                p.examDateIso.contains(q)
            matchSem && matchSub && matchText
        }
        when (sortMode) {
            ActualPaperSortMode.EXAM_DATE -> base.sortedWith(compareByDescending<ActualExamPaperEntity> { it.examDateIso }.thenByDescending { it.updatedAt })
            ActualPaperSortMode.SEMESTER -> base.sortedWith(compareBy<ActualExamPaperEntity> { semNameFor(it).lowercase(Locale.US) }.thenByDescending { it.examDateIso })
            ActualPaperSortMode.SUBJECT -> base.sortedWith(compareBy<ActualExamPaperEntity> { subNameFor(it).lowercase(Locale.US) }.thenByDescending { it.examDateIso })
            ActualPaperSortMode.UPDATED -> base.sortedByDescending { it.updatedAt }
        }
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
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 8.dp, end = 14.dp, top = 8.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.Rounded.ArrowBack, contentDescription = "Back to Reviews")
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Exam Papers",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (activeTab == ExamPaperWorkflowTab.ACTUAL_EXAM_REVIEWS) {
                                    "Actual Exam Paper History & Question-by-Question Review"
                                } else {
                                    "Semester-Isolated Paper Prediction (Mid-Sem CO & Final GTU)"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // Strict separation between Actual Exam Paper Review & Paper Prediction
                    LumaSegmentedControl(
                        items = ExamPaperWorkflowTab.entries,
                        selected = activeTab,
                        labelFor = { it.label },
                        onSelect = { activeTab = it },
                        modifier = Modifier.padding(start = 6.dp)
                    )
                }
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (activeTab == ExamPaperWorkflowTab.ACTUAL_EXAM_REVIEWS) {
                // Create + AI Import Quick Actions
                item(key = "actual_actions") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LumaPrimaryButton(
                            text = "Create Paper",
                            icon = Icons.Rounded.Add,
                            onClick = { subRoute = ActualPaperSubRoute.CreateOrEdit() },
                            modifier = Modifier.weight(1f)
                        )
                        LumaTonalButton(
                            text = "AI Import Paper",
                            icon = Icons.Rounded.AutoAwesome,
                            onClick = {
                                subRoute = ActualPaperSubRoute.CreateOrEdit(openAiImportImmediately = true)
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // Search, Semester Filter, Subject Filter (Semester-Scoped), Sort
                item(key = "actual_filters") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Search exam name, semester, subject, date...") },
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                            trailingIcon = {
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { searchQuery = "" }) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Clear", modifier = Modifier.size(18.dp))
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        if (semesters.isNotEmpty()) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                item {
                                    LumaFilterPill(
                                        label = "All Semesters",
                                        selected = filterSemesterId == null,
                                        onClick = {
                                            filterSemesterId = null
                                            filterSubjectId = null
                                        }
                                    )
                                }
                                items(semesters, key = { it.id }) { sem ->
                                    LumaFilterPill(
                                        label = sem.name,
                                        selected = filterSemesterId == sem.id,
                                        onClick = {
                                            if (filterSemesterId == sem.id) {
                                                filterSemesterId = null
                                                filterSubjectId = null
                                            } else {
                                                filterSemesterId = sem.id
                                                // Reset subject filter if it doesn't belong to this semester
                                                val semSubs = SemesterIsolationEngine.subjectsForSemester(sem.id, allSubjects)
                                                if (filterSubjectId != null && semSubs.none { it.id == filterSubjectId }) {
                                                    filterSubjectId = null
                                                }
                                            }
                                        }
                                    )
                                }
                            }
                        }

                        if (availableFilterSubjects.isNotEmpty()) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                item {
                                    LumaFilterPill(
                                        label = if (filterSemesterId != null) "All Subjects in Sem" else "All Subjects",
                                        selected = filterSubjectId == null,
                                        onClick = { filterSubjectId = null }
                                    )
                                }
                                items(availableFilterSubjects, key = { it.id }) { sub ->
                                    LumaFilterPill(
                                        label = sub.name,
                                        selected = filterSubjectId == sub.id,
                                        onClick = { filterSubjectId = if (filterSubjectId == sub.id) null else sub.id }
                                    )
                                }
                            }
                        }

                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(ActualPaperSortMode.entries) { mode ->
                                LumaFilterPill(
                                    label = "Sort: ${mode.label}",
                                    selected = sortMode == mode,
                                    onClick = { sortMode = mode }
                                )
                            }
                        }
                    }
                }

                if (filteredActualPapers.isEmpty()) {
                    item(key = "actual_empty") {
                        LumaEmptyState(
                            title = if (actualExamPapers.isEmpty()) "No actual exam papers yet" else "No matching exam papers",
                            subtitle = "Create an actual exam paper from your semester's Question Bank, enter questions manually, or use AI Import — then review each question and your overall performance.",
                            actionLabel = "Create Actual Exam Paper",
                            onAction = { subRoute = ActualPaperSubRoute.CreateOrEdit() },
                            icon = Icons.Rounded.AssignmentTurnedIn
                        )
                    }
                } else {
                    items(filteredActualPapers, key = { it.id }) { paper ->
                        val paperQs = questionsByPaperId[paper.id].orEmpty()
                        val metrics = ActualExamPaperAnalytics.compute(paper, paperQs)
                        ActualExamPaperHistoryCard(
                            paper = paper,
                            semesterName = semNameFor(paper),
                            subjectName = subNameFor(paper),
                            metrics = metrics,
                            onOpen = { subRoute = ActualPaperSubRoute.Detail(paper.id) },
                            onDelete = { pendingDeletePaper = paper }
                        )
                    }
                }
            } else {
                // TAB 2: PAPER PREDICTION — Strictly Semester-Isolated (Preserves Existing Functionality)
                item(key = "pred_semester_selector") {
                    LumaCard(contentPadding = PaddingValues(14.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = "Select Semester & Subject",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Each semester is strictly isolated — only subjects, Question Bank entries, and saved predicted papers from the selected semester appear below.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (semesters.isEmpty()) {
                                Text(
                                    text = "Create a semester in the College tab to use Paper Prediction.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ext.danger
                                )
                            } else {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(semesters, key = { it.id }) { sem ->
                                        LumaFilterPill(
                                            label = sem.name,
                                            selected = predSemesterId == sem.id,
                                            onClick = { predSemesterId = sem.id }
                                        )
                                    }
                                }
                            }

                            if (predSemesterSubjects.isEmpty()) {
                                Text(
                                    text = "No subjects in this semester yet.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(predSemesterSubjects, key = { it.id }) { sub ->
                                        LumaFilterPill(
                                            label = sub.name,
                                            selected = predSubjectId == sub.id,
                                            onClick = { predSubjectId = sub.id }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                val selectedPredSubject = predSemesterSubjects.firstOrNull { it.id == predSubjectId }
                if (selectedPredSubject != null) {
                    item(key = "pred_panel_${selectedPredSubject.id}") {
                        val isolatedChapters = remember(predSemesterId, selectedPredSubject.id, allSubjects, allChapters) {
                            SemesterIsolationEngine.chaptersForSubjectInSemester(
                                predSemesterId, selectedPredSubject.id, allSubjects, allChapters
                            )
                        }
                        val isolatedQuestions = remember(predSemesterId, selectedPredSubject.id, allSubjects, allBankQuestions) {
                            SemesterIsolationEngine.questionsForSubjectInSemester(
                                predSemesterId, selectedPredSubject.id, allSubjects, allBankQuestions
                            )
                        }
                        val isolatedSavedPapers = remember(predSemesterId, selectedPredSubject.id, allSubjects, predictedPapers) {
                            SemesterIsolationEngine.predictedPapersForSubjectInSemester(
                                predSemesterId, selectedPredSubject.id, allSubjects, predictedPapers
                            )
                        }
                        SubjectPaperPredictionPanel(
                            subject = selectedPredSubject,
                            chapters = isolatedChapters,
                            questions = isolatedQuestions,
                            savedPapers = isolatedSavedPapers,
                            onSavePredictedPaper = { p ->
                                onSavePredictedPaper(p.copy(semesterId = selectedPredSubject.semesterId))
                            },
                            onDeletePredictedPaper = onDeletePredictedPaper,
                            onUpdateQuestion = onUpdateBankQuestion,
                            onJumpToQuestionBank = {
                                onShowMessage("Open College → ${selectedPredSubject.name} → Question Bank to add more questions.")
                            },
                            onShowMessage = onShowMessage
                        )
                    }
                }
            }
        }
    }

    pendingDeletePaper?.let { paperToDelete ->
        AlertDialog(
            onDismissRequest = { pendingDeletePaper = null },
            shape = RoundedCornerShape(24.dp),
            title = { Text("Delete Actual Exam Paper?", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Delete \"${paperToDelete.title}\" and its saved question reviews? Original Question Bank questions will NOT be deleted.",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteActualPaper(paperToDelete.id)
                        pendingDeletePaper = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ext.danger)
                ) {
                    Text("Delete Paper")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeletePaper = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun ActualExamPaperHistoryCard(
    paper: ActualExamPaperEntity,
    semesterName: String,
    subjectName: String,
    metrics: io.github.impostor343.luma.domain.ActualExamPaperMetrics,
    onOpen: () -> Unit,
    onDelete: () -> Unit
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

    LumaCard(
        onClick = onOpen,
        contentPadding = PaddingValues(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = paper.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "$semesterName • $subjectName • ${paper.examDateIso}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete paper",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(7.dp),
                    color = statusColor.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = "${metrics.reviewStatus.label} (${metrics.reviewedCount}/${metrics.totalQuestions})",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = statusColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                Surface(
                    shape = RoundedCornerShape(7.dp),
                    color = ext.stoneButtonBg
                ) {
                    Text(
                        text = "Total ${ExamReviewScoring.formatScoreNum(metrics.declaredTotalMarks)}M",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                if (metrics.gradedCount > 0) {
                    val pctText = when {
                        metrics.finalPercentage != null -> String.format(Locale.US, "%.0f%%", metrics.finalPercentage)
                        metrics.evaluatedPercentage != null -> String.format(Locale.US, "%.0f%%*", metrics.evaluatedPercentage)
                        else -> ""
                    }
                    Surface(
                        shape = RoundedCornerShape(7.dp),
                        color = ext.heroSageBg
                    ) {
                        Text(
                            text = "${ExamReviewScoring.formatScoreNum(metrics.evaluatedObtainedMarks)}/${ExamReviewScoring.formatScoreNum(metrics.evaluatedMaxMarks)}M $pctText".trim(),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            if (metrics.totalQuestions > 0) {
                LumaAnimatedProgressBar(progress = progress, color = statusColor, height = 4.dp)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = buildList {
                        if (paper.examType.isNotBlank()) add(paper.examType)
                        if (paper.overallReviewed) add("Overall Review Done")
                        if (metrics.flaggedCount > 0) add("${metrics.flaggedCount} flagged")
                    }.joinToString(" • ").ifBlank { "Tap to open & review questions" },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

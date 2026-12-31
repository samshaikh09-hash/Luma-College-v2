package io.github.impostor343.luma.ui.screens.college

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Assignment
import androidx.compose.material.icons.automirrored.rounded.EventNote
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.impostor343.luma.data.db.CalendarEventEntity
import io.github.impostor343.luma.data.db.ChapterMaterialEntity
import io.github.impostor343.luma.data.db.ExamPlanEntity
import io.github.impostor343.luma.data.db.ExamPlanItemEntity
import io.github.impostor343.luma.data.db.PredictedPaperEntity
import io.github.impostor343.luma.data.db.RevisionSessionEntity
import io.github.impostor343.luma.data.db.SemesterEntity
import io.github.impostor343.luma.data.db.SubjectChapterEntity
import io.github.impostor343.luma.data.db.SubjectEntity
import io.github.impostor343.luma.data.db.SubjectQuestionEntity
import io.github.impostor343.luma.data.db.TimetableLectureEntity
import io.github.impostor343.luma.data.model.AttendanceStatus
import io.github.impostor343.luma.data.model.EventCategory
import io.github.impostor343.luma.domain.AttendanceCalculator
import io.github.impostor343.luma.domain.ExamPlanExtras
import io.github.impostor343.luma.domain.ExamPrepScheduleEngine
import io.github.impostor343.luma.domain.ImportedSemesterPayload
import io.github.impostor343.luma.ui.LumaUiState
import io.github.impostor343.luma.ui.components.*
import io.github.impostor343.luma.ui.theme.LocalLumaColors
import io.github.impostor343.luma.ui.theme.MonoFontFamily
import io.github.impostor343.luma.ui.theme.botanicalTimetableColors
import io.github.impostor343.luma.ui.theme.categoryColor
import io.github.impostor343.luma.ui.theme.parseHexColor
import java.time.LocalDate
import java.util.Locale

private enum class CollegeSubTab(val label: String) {
    TIMETABLE("Timetable"),
    SUBJECTS("Subjects"),
    EXAMS("Exams & Planner"),
    RESULTS("Results"),
    AI_IMPORT("AI Import")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CollegeScreen(
    state: LumaUiState,
    onSaveSemester: (SemesterEntity, Boolean) -> Unit,
    onSwitchSemester: (String) -> Unit,
    onArchiveSemester: (SemesterEntity, Boolean) -> Unit,
    onSaveSubject: (SubjectEntity) -> Unit,
    onDeleteSubject: (String) -> Unit,
    onSaveLecture: (TimetableLectureEntity) -> Unit,
    onDeleteLecture: (String) -> Unit,
    onOpenLecture: (String, String) -> Unit,
    onAddCollegeEvent: () -> Unit,
    onOpenEvent: (CalendarEventEntity) -> Unit,
    onConfirmImport: (ImportedSemesterPayload, SemesterEntity?) -> Unit,
    chapters: List<SubjectChapterEntity> = emptyList(),
    materials: List<ChapterMaterialEntity> = emptyList(),
    questions: List<SubjectQuestionEntity> = emptyList(),
    revisionSessions: List<RevisionSessionEntity> = emptyList(),
    examPlans: List<ExamPlanEntity> = emptyList(),
    examPlanItems: List<ExamPlanItemEntity> = emptyList(),
    examPlanExtras: Map<String, ExamPlanExtras> = emptyMap(),
    predictedPapers: List<PredictedPaperEntity> = emptyList(),
    onUpdateManualAttendance: (SubjectEntity, Int, Int, Boolean) -> Unit = { _, _, _, _ -> },
    onQuickAdjustAttendance: (SubjectEntity, Int, Int) -> Unit = { _, _, _ -> },
    onSaveChapter: (SubjectChapterEntity) -> Unit = {},
    onToggleChapterRevised: (SubjectChapterEntity) -> Unit = {},
    onDeleteChapter: (String) -> Unit = {},
    onSaveMaterial: (ChapterMaterialEntity) -> Unit = {},
    onSaveMaterials: (List<ChapterMaterialEntity>) -> Unit = { list -> list.forEach(onSaveMaterial) },
    onDeleteMaterial: (String) -> Unit = {},
    onSaveQuestion: (SubjectQuestionEntity) -> Unit = {},
    onImportQuestionBank: (List<SubjectChapterEntity>, List<SubjectQuestionEntity>) -> Unit = { chs, qs ->
        chs.forEach(onSaveChapter)
        qs.forEach(onSaveQuestion)
    },
    onDeleteQuestion: (String) -> Unit = {},
    onSavePredictedPaper: (PredictedPaperEntity) -> Unit = {},
    onDeletePredictedPaper: (String) -> Unit = {},
    onLogRevisionSession: (String?, String?, String?, Int, String) -> Unit = { _, _, _, _, _ -> },
    onSaveExamPlan: (ExamPlanEntity, List<ExamPlanItemEntity>?, ExamPlanExtras?) -> Unit = { _, _, _ -> },
    onSyncExamPlanDate: (ExamPlanEntity, String) -> Unit = { _, _ -> },
    onToggleExamPlanItemPinned: (String, String, Boolean) -> Unit = { _, _, _ -> },
    onDeleteExamPlan: (String) -> Unit = {},
    onSaveExamPlanItem: (ExamPlanItemEntity) -> Unit = {},
    onSaveExamPlanItems: (List<ExamPlanItemEntity>) -> Unit = {},
    onDeleteExamPlanItem: (String) -> Unit = {},
    onSetAllExamPlanItemsChecked: (String, Boolean) -> Unit = { _, _ -> },
    onAutoScheduleExamPlan: (
        ExamPlanEntity,
        String?,
        Int,
        Int,
        Boolean,
        ExamPlanExtras?,
        Boolean,
        Int,
        Boolean
    ) -> Unit = { _, _, _, _, _, _, _, _, _ -> },
    openSubjectId: String? = null,
    onOpenSubjectConsumed: () -> Unit = {},
    onShowMessage: (String) -> Unit = {},
    incomingCollegeShare: io.github.impostor343.luma.share.IncomingSharePayload? = null,
    onIncomingCollegeShareConsumed: () -> Unit = {},
    aiImportBatches: List<io.github.impostor343.luma.domain.AiImportBatchRecord> = emptyList(),
    onDeleteAiImportSection: (String, String) -> Unit = { _, _ -> },
    onDeleteAiImportBatch: (String) -> Unit = {},
    onDeleteAllAiImports: () -> Unit = {},
    onRemoveDuplicateCollegeRecords: (String) -> Unit = {},
    onDeleteEvent: (String) -> Unit = {},
    onBatchUpdateSavedEvents: (
        eventIds: Collection<String>,
        newCategory: EventCategory?,
        newDateIso: String?,
        shiftDays: Int,
        newStartTimeMinutes: Int?,
        newEndTimeMinutes: Int?,
        updateTimes: Boolean,
        newLocation: String?,
        newDescription: String?,
        newSubjectId: String?
    ) -> Unit = { _, _, _, _, _, _, _, _, _, _ -> },
    onBatchDeleteAiImportedItems: (subjectIds: Collection<String>, lectureIds: Collection<String>, eventIds: Collection<String>) -> Unit = { _, _, _ -> },
    externalSubTabIndex: Int? = null,
    onExternalSubTabChange: ((Int) -> Unit)? = null,
    onOpenExamPapersHub: () -> Unit = {},
    onQuickMarkAttendance: (semesterId: String, subjectId: String, lectureId: String, dateIso: String, status: AttendanceStatus) -> Unit = { _, _, _, _, _ -> },
    showInternalSubTabBar: Boolean = true
) {
    val today = remember(state.todayIso) { LocalDate.parse(state.todayIso) }
    val savedExamEvents = remember(state.events) {
        state.events.filter {
            it.category == EventCategory.COLLEGE_EXAM.name &&
                !ExamPrepScheduleEngine.isExamPrepEventId(it.id)
        }
    }
    var internalSubTab by remember { mutableStateOf(CollegeSubTab.TIMETABLE) }
    val activeSubTab = externalSubTabIndex?.let { CollegeSubTab.entries.getOrNull(it) } ?: internalSubTab
    val selectSubTab: (CollegeSubTab) -> Unit = { target ->
        internalSubTab = target
        onExternalSubTabChange?.invoke(target.ordinal)
    }
    var selectedDow by remember(state.todayIso) { mutableIntStateOf(today.dayOfWeek.value) }
    var showSemesterDialog by remember { mutableStateOf(false) }
    var editingSubject by remember { mutableStateOf<SubjectEntity?>(null) }
    var showSubjectDialog by remember { mutableStateOf(false) }
    var editingLecture by remember { mutableStateOf<TimetableLectureEntity?>(null) }
    var showLectureDialog by remember { mutableStateOf(false) }

    // Study Vault, Manual Attendance, Smart Bunk Simulator, Exam Revision Mode, Exam Planner state
    var openVaultSubjectId by remember { mutableStateOf<String?>(null) }
    var openVaultInitialTab by remember { mutableStateOf(SubjectVaultTab.CHAPTERS) }
    var openVaultChapterFilter by remember { mutableStateOf<String?>(null) }
    var manualAttSubject by remember { mutableStateOf<SubjectEntity?>(null) }
    var simulateSkipTomorrow by remember { mutableStateOf(false) }
    var simulateSkipExtraCount by remember { mutableIntStateOf(0) }
    var subjectSearchQuery by remember { mutableStateOf("") }
    var subjectStatusFilter by remember { mutableStateOf("ALL") }

    var revisionExam by remember { mutableStateOf<CalendarEventEntity?>(null) }
    var revisionSubject by remember { mutableStateOf<SubjectEntity?>(null) }
    var showRevisionDialog by remember { mutableStateOf(false) }

    var openExamPlanId by remember { mutableStateOf<String?>(null) }
    var editingExamPlan by remember { mutableStateOf<ExamPlanEntity?>(null) }
    var showExamPlanEditor by remember { mutableStateOf(false) }

    val ext = LocalLumaColors.current
    val reducedMotion = rememberReducedMotion()
    val activeSemester = state.activeSemester
    val subjectsById = remember(state.activeSubjects) { state.activeSubjects.associateBy { it.id } }
    val subjectIndexById = remember(state.activeSubjects) {
        state.activeSubjects.mapIndexed { idx, s -> s.id to idx }.toMap()
    }
    val selectedDowDateIso = remember(today, selectedDow) {
        val delta = (today.dayOfWeek.value - selectedDow + 7) % 7
        today.minusDays(delta.toLong()).toString()
    }
    val selectedDateAttendanceByLecture = remember(state.activeAttendance, selectedDowDateIso) {
        state.activeAttendance.filter { it.dateIso == selectedDowDateIso }.associateBy { it.lectureId }
    }

    val collegeEvents = remember(state.events, activeSemester) {
        state.events.filter { evt ->
            val cat = EventCategory.fromNameOrDefault(evt.category)
            cat.isCollegeRelated && (activeSemester == null || evt.semesterId == null || evt.semesterId == activeSemester.id)
        }.sortedBy { it.dateIso }
    }
    val threshold = activeSemester?.attendanceThresholdPercent ?: 70

    LaunchedEffect(openSubjectId, state.activeSubjects) {
        val targetId = openSubjectId ?: return@LaunchedEffect
        if (state.activeSubjects.any { it.id == targetId }) {
            selectSubTab(CollegeSubTab.SUBJECTS)
            openExamPlanId = null
            openVaultSubjectId = targetId
            openVaultInitialTab = SubjectVaultTab.CHAPTERS
            openVaultChapterFilter = null
            onOpenSubjectConsumed()
        }
    }

    LaunchedEffect(incomingCollegeShare?.nonce) {
        if (incomingCollegeShare != null) {
            openVaultSubjectId = null
            openExamPlanId = null
            selectSubTab(CollegeSubTab.AI_IMPORT)
        }
    }

    // Full-screen Subject Study Vault overlay (takes precedence even when opened from Exam Planner)
    val openVaultSubject = openVaultSubjectId?.let { subjectsById[it] }
    if (openVaultSubject != null) {
        val vaultSummary = state.subjectAttendances.firstOrNull { it.subject.id == openVaultSubject.id }?.summary
            ?: AttendanceCalculator.calculateForSubject(
                openVaultSubject,
                state.activeAttendance.filter { it.subjectId == openVaultSubject.id },
                threshold,
                state.todayIso
            )
        val loggedAtt = state.activeAttendance.count {
            it.subjectId == openVaultSubject.id && it.status == AttendanceStatus.ATTENDED.name
        }
        val loggedAbs = state.activeAttendance.count {
            it.subjectId == openVaultSubject.id && it.status == AttendanceStatus.ABSENT.name
        }
        SubjectStudyVaultScreen(
            subject = openVaultSubject,
            attendanceSummary = vaultSummary,
            loggedAttended = loggedAtt,
            loggedAbsent = loggedAbs,
            chapters = chapters.filter { it.subjectId == openVaultSubject.id },
            materials = materials.filter { it.subjectId == openVaultSubject.id },
            questions = questions.filter { it.subjectId == openVaultSubject.id },
            onBack = {
                openVaultSubjectId = null
                openVaultInitialTab = SubjectVaultTab.CHAPTERS
                openVaultChapterFilter = null
            },
            onUpdateManualAttendance = onUpdateManualAttendance,
            onQuickAdjustAttendance = onQuickAdjustAttendance,
            onSaveChapter = onSaveChapter,
            onToggleChapterRevised = onToggleChapterRevised,
            onDeleteChapter = onDeleteChapter,
            onSaveMaterial = onSaveMaterial,
            onSaveMaterials = onSaveMaterials,
            onDeleteMaterial = onDeleteMaterial,
            onSaveQuestion = onSaveQuestion,
            onImportQuestionBank = onImportQuestionBank,
            onDeleteQuestion = onDeleteQuestion,
            predictedPapers = predictedPapers.filter { it.subjectId == openVaultSubject.id },
            onSavePredictedPaper = onSavePredictedPaper,
            onDeletePredictedPaper = onDeletePredictedPaper,
            onShowMessage = onShowMessage,
            initialTab = openVaultInitialTab,
            initialChapterIdFilter = openVaultChapterFilter
        )
        return
    }

    // Full-screen Exam Plan Detail screen
    val openExamPlan = openExamPlanId?.let { id -> examPlans.firstOrNull { it.id == id } }
    if (openExamPlan != null) {
        ExamPlanDetailScreen(
            plan = openExamPlan,
            planItems = examPlanItems.filter { it.planId == openExamPlan.id },
            todayIso = state.todayIso,
            subjects = state.activeSubjects,
            allChapters = chapters,
            allMaterials = materials,
            allQuestions = questions,
            extras = examPlanExtras[openExamPlan.id] ?: ExamPlanExtras(),
            savedExamEvents = savedExamEvents,
            existingEvents = state.events,
            lectures = state.activeLectures,
            otherPlanItems = examPlanItems.filter { it.planId != openExamPlan.id },
            onBack = { openExamPlanId = null },
            onEditPlan = {
                editingExamPlan = openExamPlan
                showExamPlanEditor = true
            },
            onSavePlanItem = onSaveExamPlanItem,
            onSavePlanItems = onSaveExamPlanItems,
            onDeletePlanItem = onDeleteExamPlanItem,
            onSetAllChecked = onSetAllExamPlanItemsChecked,
            onAutoSchedulePlan = onAutoScheduleExamPlan,
            onToggleItemPinned = { itemId, pinned ->
                onToggleExamPlanItemPinned(openExamPlan.id, itemId, pinned)
            },
            onSyncExamDate = { newIso ->
                onSyncExamPlanDate(openExamPlan, newIso)
            },
            onOpenSubjectVault = { subId, tab, chapId ->
                openVaultSubjectId = subId
                openVaultInitialTab = tab
                openVaultChapterFilter = chapId
            },
            onSaveQuestion = onSaveQuestion,
            onStartRevision = { sub ->
                revisionExam = null
                revisionSubject = sub
                showRevisionDialog = true
            },
            onShowMessage = onShowMessage
        )
        if (showExamPlanEditor) {
            val editTarget = editingExamPlan
            ExamPlanEditorDialog(
                initial = editTarget,
                initialExtras = editTarget?.let { examPlanExtras[it.id] } ?: ExamPlanExtras(),
                todayIso = state.todayIso,
                subjects = state.activeSubjects,
                allChapters = chapters,
                savedExamEvents = savedExamEvents,
                existingEvents = state.events,
                lectures = state.activeLectures,
                onDismiss = { showExamPlanEditor = false },
                onSave = { plan, items, extras ->
                    onSaveExamPlan(plan, items, extras)
                    showExamPlanEditor = false
                }
            )
        }
        if (showRevisionDialog) {
            ExamRevisionModeDialog(
                exam = revisionExam,
                initialSubject = revisionSubject,
                subjects = state.activeSubjects,
                allChapters = chapters,
                allQuestions = questions,
                onDismiss = { showRevisionDialog = false },
                onToggleChapterRevised = onToggleChapterRevised,
                onToggleQuestionRevised = { q -> onSaveQuestion(q.copy(isRevised = !q.isRevised)) },
                onLogRevisionSession = onLogRevisionSession,
                onShowMessage = onShowMessage
            )
        }
        return
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 760.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (showInternalSubTabBar) {
            // Standalone Editorial Header
            item(key = "college_header") {
                LumaScreenHeader(
                    eyebrow = "Academics",
                    title = "College"
                ) {
                    LumaIconPillButton(
                        icon = Icons.Rounded.School,
                        contentDescription = "Manage semesters",
                        onClick = { showSemesterDialog = true },
                        active = activeSemester != null
                    )
                }
            }

            // Top Action Row: Semester Selector + Create/Manage Semesters + AI Import
            item(key = "college_action_row") {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    item {
                        Surface(
                            onClick = { showSemesterDialog = true },
                            modifier = Modifier
                                .defaultMinSize(minHeight = 42.dp)
                                .testTag("college_semester_selector"),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(0.85.dp, MaterialTheme.colorScheme.outline),
                            tonalElevation = 0.dp,
                            shadowElevation = 0.dp
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = activeSemester?.name ?: "No Semester",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Icon(
                                    Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = "Switch semester",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                    item {
                        LumaPrimaryButton(
                            text = if (activeSemester == null) "Create Semester" else "Semesters",
                            icon = Icons.Rounded.Add,
                            onClick = { showSemesterDialog = true },
                            modifier = Modifier.testTag("college_create_first_sem")
                        )
                    }
                    item {
                        LumaTonalButton(
                            text = if (aiImportBatches.isNotEmpty()) "AI Imports (${aiImportBatches.size})" else "AI Import",
                            icon = Icons.Rounded.AutoAwesome,
                            onClick = { selectSubTab(CollegeSubTab.AI_IMPORT) }
                        )
                    }
                }
            }

            // Architectural Overall Attendance Hero Card (only in standalone mode; Home tab hosts it otherwise)
            item(key = "college_attendance_hero") {
                val att = state.overallAttendance
                val statusColor = when {
                    att.totalConducted == 0 -> MaterialTheme.colorScheme.primary
                    att.isBelowThreshold -> ext.danger
                    att.isNearThreshold -> ext.warning
                    else -> ext.success
                }
                val pctText = if (att.totalConducted == 0) "--%" else String.format(Locale.US, "%.1f%%", att.percentage)

                LumaCard {
                    if (activeSemester == null) {
                        Text(
                            text = "No active semester yet",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Create a semester profile or import your college timetable with the offline AI Import Assistant.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "ATTENDANCE",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 2.4.sp
                                    ),
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = pctText,
                                    style = MaterialTheme.typography.displaySmall.copy(
                                        fontFamily = MonoFontFamily,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = statusColor
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "${activeSemester.startDateIso} → ${activeSemester.endDateIso} • Target ${activeSemester.attendanceThresholdPercent}%",
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.BarChart,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        LumaAnimatedProgressBar(
                            progress = if (att.totalConducted == 0) 0f else (att.percentage / 100.0).toFloat(),
                            color = statusColor,
                            trackColor = statusColor.copy(alpha = 0.16f),
                            height = 8.dp
                        )

                        Spacer(Modifier.height(10.dp))
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "${att.attended} / ${att.totalConducted} Lectures",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(end = 12.dp)
                            )
                            Text(
                                text = if (att.isBelowThreshold) {
                                    "Attend ${att.lecturesNeededToRecover} in a row"
                                } else {
                                    "Absent ${att.absent} • Skippable ${att.skippableLectures}"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = statusColor
                            )
                        }

                        Spacer(Modifier.height(8.dp))
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = ext.cardBg.copy(alpha = if (ext.isDark) 0.55f else 0.72f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = att.explanation,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                            )
                        }
                    }
                }
            }

            if (externalSubTabIndex == null) {
                item(key = "college_subtabs") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(CollegeSubTab.entries) { tab ->
                            LumaFilterPill(
                                label = tab.label,
                                selected = activeSubTab == tab,
                                onClick = { selectSubTab(tab) },
                                modifier = Modifier.testTag("college_tab_${tab.name.lowercase()}")
                            )
                        }
                    }
                }
            }
        } else {
            // Sleek compact semester & live-attendance bar when hosted inside CollegeAppShell
            item(key = "college_compact_strip") {
                val att = state.overallAttendance
                val statusColor = when {
                    att.totalConducted == 0 -> MaterialTheme.colorScheme.primary
                    att.isBelowThreshold -> ext.danger
                    att.isNearThreshold -> ext.warning
                    else -> ext.success
                }
                val pctText = if (att.totalConducted == 0) "--%" else String.format(Locale.US, "%.0f%%", att.percentage)
                val tabTitle = when (activeSubTab) {
                    CollegeSubTab.TIMETABLE -> "Timetable"
                    CollegeSubTab.SUBJECTS -> "Subjects"
                    CollegeSubTab.EXAMS -> "Exams & Planner"
                    CollegeSubTab.RESULTS -> "Results"
                    CollegeSubTab.AI_IMPORT -> "AI Import"
                }

                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = ext.cardBg,
                    border = BorderStroke(0.9.dp, ext.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(
                                text = tabTitle,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = activeSemester?.let {
                                    "${it.name} • Target ${it.attendanceThresholdPercent}%"
                                } ?: "Tap to create or select a semester",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (activeSemester != null) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = statusColor.copy(alpha = 0.13f),
                                border = BorderStroke(0.75.dp, statusColor.copy(alpha = 0.35f))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(statusColor)
                                    )
                                    Text(
                                        text = pctText,
                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                                        fontWeight = FontWeight.Bold,
                                        color = statusColor,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                        Surface(
                            onClick = { showSemesterDialog = true },
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (ext.isDark) 0.5f else 0.78f),
                            border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 40.dp)
                                .testTag("college_semester_selector")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.School,
                                    contentDescription = "Manage semesters",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = if (activeSemester == null) "Setup" else "Terms",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }

        when (activeSubTab) {
            CollegeSubTab.RESULTS -> {
                item(key = "college_results_section") {
                    ResultsSection(
                        activeSubjects = state.activeSubjects,
                        activeAttendance = state.activeAttendance,
                        activeSemester = activeSemester
                    )
                }
            }

            CollegeSubTab.TIMETABLE -> {
                // Weekly Timetable Pastel Grid Overview (when lectures exist)
                if (state.activeLectures.isNotEmpty()) {
                    item(key = "weekly_timetable_grid") {
                        WeeklyTimetableOverviewCard(
                            lectures = state.activeLectures,
                            subjectsById = subjectsById,
                            subjectIndexById = subjectIndexById,
                            selectedDow = selectedDow,
                            onSelectDow = { selectedDow = it }
                        )
                    }
                }

                // Weekday Selector Strip (Mon..Sun)
                item(key = "weekday_strip") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        (1..7).forEach { dow ->
                            val selected = selectedDow == dow
                            val bg by animateColorAsState(
                                targetValue = if (selected) MaterialTheme.colorScheme.primary else ext.cardBg,
                                animationSpec = tween(if (reducedMotion) 0 else LumaMotion.FAST_MS),
                                label = "dow_bg"
                            )
                            val fg by animateColorAsState(
                                targetValue = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                animationSpec = tween(if (reducedMotion) 0 else LumaMotion.FAST_MS),
                                label = "dow_fg"
                            )
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(40.dp)
                                    .clip(RoundedCornerShape(11.dp))
                                    .clickable { selectedDow = dow }
                                    .testTag("timetable_dow_$dow"),
                                shape = RoundedCornerShape(11.dp),
                                color = bg,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else ext.cardBorder
                                )
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = weekdayName(dow),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = fg,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                item(key = "day_lectures_header") {
                    SectionHeader(
                        title = "${fullWeekdayName(selectedDow)} Lectures",
                        actionLabel = if (activeSemester != null) "+ Add Lecture" else null,
                        onAction = {
                            if (activeSemester != null) {
                                editingLecture = null
                                showLectureDialog = true
                            }
                        }
                    )
                }

                val dayLectures = state.activeLectures.filter { it.dayOfWeek == selectedDow }
                    .sortedWith(compareBy({ it.lectureNumber }, { it.startTimeMinutes }))

                if (dayLectures.isEmpty()) {
                    item(key = "day_lectures_empty") {
                        LumaEmptyState(
                            title = "No lectures on ${fullWeekdayName(selectedDow)}",
                            subtitle = "Add lectures manually or use AI Import to bring in your full timetable.",
                            actionLabel = if (activeSemester != null) "Add Lecture" else "AI Import",
                            onAction = {
                                if (activeSemester != null) {
                                    editingLecture = null
                                    showLectureDialog = true
                                } else {
                                    selectSubTab(CollegeSubTab.AI_IMPORT)
                                }
                            },
                            icon = Icons.AutoMirrored.Rounded.EventNote
                        )
                    }
                } else {
                    items(dayLectures, key = { it.id }) { lec ->
                        val subject = subjectsById[lec.subjectId]
                        val subIdx = subjectIndexById[lec.subjectId] ?: lec.lectureNumber
                        val (tileBg, tileFg) = botanicalTimetableColors(subIdx, ext.isDark)
                        val attForDay = selectedDateAttendanceByLecture[lec.id]
                        val statusBadge = when (attForDay?.status) {
                            AttendanceStatus.ATTENDED.name -> "Attended" to ext.success
                            AttendanceStatus.ABSENT.name -> "Absent" to ext.danger
                            AttendanceStatus.CANCELLED.name -> "Cancelled" to MaterialTheme.colorScheme.onSurfaceVariant
                            AttendanceStatus.HOLIDAY.name -> "Holiday" to ext.dustyBlue
                            else -> "Details" to MaterialTheme.colorScheme.primary
                        }
                        LumaCard(
                            modifier = Modifier
                                .clip(RoundedCornerShape(18.dp))
                                .clickable { onOpenLecture(lec.id, selectedDowDateIso) }
                                .testTag("college_lecture_${lec.id}"),
                            contentPadding = PaddingValues(14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(tileBg),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "L${lec.lectureNumber}",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = tileFg
                                    )
                                }
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = subject?.name ?: "Lecture ${lec.lectureNumber}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    val loc = listOf(lec.room, lec.building).filter { it.isNotBlank() }.joinToString(" • ")
                                    Text(
                                        text = formatTimeRange(lec.startTimeMinutes, lec.endTimeMinutes) +
                                            if (loc.isNotBlank()) " • $loc" else "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (lec.teacher.isNotBlank()) {
                                        Text(
                                            text = lec.teacher,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = statusBadge.second.copy(alpha = 0.14f)
                                    ) {
                                        Text(
                                            text = statusBadge.first,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = statusBadge.second,
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                        IconButton(
                                            onClick = {
                                                editingLecture = lec
                                                showLectureDialog = true
                                            },
                                            modifier = Modifier.testTag("edit_lecture_${lec.id}")
                                        ) {
                                            Icon(
                                                Icons.Rounded.Edit,
                                                contentDescription = "Edit lecture",
                                                modifier = Modifier.size(18.dp),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        IconButton(
                                            onClick = { onDeleteLecture(lec.id) },
                                            modifier = Modifier.testTag("delete_lecture_${lec.id}")
                                        ) {
                                            Icon(
                                                Icons.Rounded.DeleteOutline,
                                                contentDescription = "Delete lecture",
                                                modifier = Modifier.size(18.dp),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                            if (activeSemester != null) {
                                Spacer(Modifier.height(10.dp))
                                LumaDivider()
                                Spacer(Modifier.height(8.dp))
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    val markOptions = listOf(
                                        AttendanceStatus.ATTENDED to ("Attended" to ext.success),
                                        AttendanceStatus.ABSENT to ("Absent" to ext.danger),
                                        AttendanceStatus.CANCELLED to ("Cancel" to MaterialTheme.colorScheme.onSurfaceVariant)
                                    )
                                    markOptions.forEach { (status, meta) ->
                                        val isCurrent = attForDay?.status == status.name
                                        Surface(
                                            onClick = {
                                                onQuickMarkAttendance(
                                                    activeSemester.id,
                                                    lec.subjectId,
                                                    lec.id,
                                                    selectedDowDateIso,
                                                    status
                                                )
                                            },
                                            shape = RoundedCornerShape(10.dp),
                                            color = if (isCurrent) meta.second.copy(alpha = 0.18f) else ext.cardSoftBg,
                                            border = BorderStroke(
                                                if (isCurrent) 1.25.dp else 0.75.dp,
                                                if (isCurrent) meta.second else ext.cardBorder
                                            ),
                                            modifier = Modifier
                                                .defaultMinSize(minHeight = 40.dp)
                                                .testTag("quick_att_${lec.id}_${status.name.lowercase()}")
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    imageVector = when (status) {
                                                        AttendanceStatus.ATTENDED -> Icons.Rounded.Check
                                                        AttendanceStatus.ABSENT -> Icons.Rounded.Close
                                                        else -> Icons.Rounded.Remove
                                                    },
                                                    contentDescription = meta.first,
                                                    tint = if (isCurrent) meta.second else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(15.dp)
                                                )
                                                Text(
                                                    text = meta.first,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                                    color = if (isCurrent) meta.second else MaterialTheme.colorScheme.onSurface,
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

                // Bottom quick-action buttons matching reference ("Results" + "Manage Subjects")
                item(key = "college_quick_actions") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { selectSubTab(CollegeSubTab.RESULTS) },
                            shape = RoundedCornerShape(14.dp),
                            color = ext.stoneButtonBg,
                            border = BorderStroke(1.dp, ext.cardBorder)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                            ) {
                                Icon(
                                    Icons.Rounded.Grade,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    "Results",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    if (activeSemester != null) {
                                        selectSubTab(CollegeSubTab.SUBJECTS)
                                    } else {
                                        showSemesterDialog = true
                                    }
                                },
                            shape = RoundedCornerShape(14.dp),
                            color = ext.stoneButtonBg,
                            border = BorderStroke(1.dp, ext.cardBorder)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Rounded.MenuBook,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    "Manage Subjects",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            CollegeSubTab.SUBJECTS -> {
                // Smart Bunk "What if I skip tomorrow?" interactive simulator
                if (state.activeSubjects.isNotEmpty() && state.activeLectures.isNotEmpty()) {
                    item(key = "smart_bunk_simulator") {
                        val tomorrow = remember(today) { today.plusDays(1) }
                        val tomorrowDow = tomorrow.dayOfWeek.value
                        val skipPlan = remember(
                            state.activeSubjects,
                            state.activeLectures,
                            state.activeAttendance,
                            threshold,
                            today,
                            tomorrow
                        ) {
                            AttendanceCalculator.simulateSkipDay(
                                subjects = state.activeSubjects,
                                records = state.activeAttendance,
                                lectures = state.activeLectures,
                                thresholdPercent = threshold,
                                today = today,
                                targetDate = tomorrow
                            )
                        }
                        LumaCard(contentPadding = PaddingValues(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "SMART BUNK PLANNER",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = "What if I skip ${fullWeekdayName(tomorrowDow)}?",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = if (skipPlan.totalScheduledLectures == 0) {
                                            "No lectures scheduled tomorrow."
                                        } else {
                                            "${skipPlan.totalScheduledLectures} lecture(s) scheduled tomorrow"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = simulateSkipTomorrow,
                                    onCheckedChange = { simulateSkipTomorrow = it }
                                )
                            }

                            if (simulateSkipTomorrow && skipPlan.totalScheduledLectures > 0) {
                                Spacer(Modifier.height(10.dp))
                                LumaDivider()
                                Spacer(Modifier.height(10.dp))
                                val simColor = if (skipPlan.isSafeToSkipAll) ext.success else ext.danger
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (skipPlan.isSafeToSkipAll) "Safe to skip tomorrow" else "Skipping drops below $threshold%",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = simColor
                                    )
                                    Text(
                                        text = String.format(
                                            Locale.US,
                                            "%.1f%% → %.1f%%",
                                            skipPlan.overallBefore.percentage,
                                            skipPlan.overallAfter.percentage
                                        ),
                                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = MonoFontFamily),
                                        fontWeight = FontWeight.Bold,
                                        color = simColor
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    skipPlan.subjectImpacts.forEach { impact ->
                                        val impactColor = if (!impact.after.isBelowThreshold) ext.success else ext.danger
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = impactColor.copy(alpha = 0.09f),
                                            border = BorderStroke(1.dp, impactColor.copy(alpha = 0.30f)),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "${impact.subject.name} (-${impact.lecturesSkipped})",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Text(
                                                    text = String.format(
                                                        Locale.US,
                                                        "%.1f%% → %.1f%%",
                                                        impact.before.percentage,
                                                        impact.after.percentage
                                                    ),
                                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                                    fontWeight = FontWeight.Bold,
                                                    color = impactColor
                                                )
                                            }
                                        }
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                                LumaDivider()
                                Spacer(Modifier.height(8.dp))
                                val ovAtt = state.overallAttendance
                                val projTotal = ovAtt.totalConducted + simulateSkipExtraCount
                                val projPct = if (projTotal == 0) 0.0 else (ovAtt.attended * 100.0 / projTotal)
                                val projColor = if (projTotal == 0 || projPct >= threshold) ext.success else ext.danger
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Skip N next lectures: $simulateSkipExtraCount",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = if (projTotal == 0) "--%" else String.format(Locale.US, "→ %.1f%%", projPct),
                                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = MonoFontFamily),
                                        fontWeight = FontWeight.Bold,
                                        color = projColor,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                                Slider(
                                    value = simulateSkipExtraCount.toFloat(),
                                    onValueChange = { simulateSkipExtraCount = it.toInt() },
                                    valueRange = 0f..15f,
                                    steps = 14
                                )
                            }
                        }
                    }
                }

                item(key = "subjects_header") {
                    SectionHeader(
                        title = "Subjects, Smart Bunk & Study Vault",
                        actionLabel = if (activeSemester != null) "+ Add Subject" else null,
                        onAction = {
                            if (activeSemester != null) {
                                editingSubject = null
                                showSubjectDialog = true
                            }
                        }
                    )
                }
                if (state.subjectAttendances.isNotEmpty()) {
                    item(key = "subjects_search_filter") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = subjectSearchQuery,
                                onValueChange = { subjectSearchQuery = it },
                                placeholder = { Text("Search subject name, code or faculty…") },
                                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                                trailingIcon = if (subjectSearchQuery.isNotEmpty()) {
                                    {
                                        IconButton(onClick = { subjectSearchQuery = "" }) {
                                            Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                                        }
                                    }
                                } else null,
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("subjects_search_input")
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                val filters = listOf(
                                    "ALL" to "All (${state.subjectAttendances.size})",
                                    "BELOW" to "Below Target",
                                    "NEAR" to "Near Target",
                                    "SAFE" to "Safe"
                                )
                                items(filters) { (key, label) ->
                                    LumaFilterPill(
                                        label = label,
                                        selected = subjectStatusFilter == key,
                                        onClick = { subjectStatusFilter = key },
                                        modifier = Modifier.testTag("subjects_filter_${key.lowercase()}")
                                    )
                                }
                            }
                        }
                    }
                }
                val filteredSubjects = state.subjectAttendances.filter { item ->
                    val q = subjectSearchQuery.trim().lowercase()
                    val matchesQuery = q.isEmpty() ||
                        item.subject.name.lowercase().contains(q) ||
                        item.subject.code.lowercase().contains(q) ||
                        item.subject.teacher.lowercase().contains(q)
                    val s = item.summary
                    val matchesStatus = when (subjectStatusFilter) {
                        "BELOW" -> s.totalConducted > 0 && s.isBelowThreshold
                        "NEAR" -> s.totalConducted > 0 && !s.isBelowThreshold && s.isNearThreshold
                        "SAFE" -> s.totalConducted == 0 || (!s.isBelowThreshold && !s.isNearThreshold)
                        else -> true
                    }
                    matchesQuery && matchesStatus
                }
                if (state.subjectAttendances.isEmpty()) {
                    item(key = "subjects_empty") {
                        LumaEmptyState(
                            title = "No subjects yet",
                            subtitle = "Add subjects for this semester or import your timetable.",
                            actionLabel = if (activeSemester != null) "Add Subject" else "Create Semester",
                            onAction = {
                                if (activeSemester != null) {
                                    editingSubject = null
                                    showSubjectDialog = true
                                } else showSemesterDialog = true
                            },
                            icon = Icons.AutoMirrored.Rounded.MenuBook
                        )
                    }
                } else if (filteredSubjects.isEmpty()) {
                    item(key = "subjects_filter_empty") {
                        LumaEmptyState(
                            title = "No matching subjects",
                            subtitle = "Try clearing your search or switching the attendance filter.",
                            actionLabel = "Reset Filters",
                            onAction = {
                                subjectSearchQuery = ""
                                subjectStatusFilter = "ALL"
                            },
                            icon = Icons.Rounded.SearchOff
                        )
                    }
                } else {
                    items(filteredSubjects, key = { it.subject.id }) { item ->
                        val s = item.summary
                        val dotColor = parseHexColor(item.subject.colorHex)
                        val barColor = when {
                            s.totalConducted == 0 -> MaterialTheme.colorScheme.primary
                            s.isBelowThreshold -> ext.danger
                            s.isNearThreshold -> ext.warning
                            else -> ext.success
                        }
                        val subChaptersCount = chapters.count { it.subjectId == item.subject.id }
                        val subQCount = questions.count { it.subjectId == item.subject.id }

                        LumaCard(
                            modifier = Modifier
                                .clip(RoundedCornerShape(18.dp))
                                .clickable {
                                    openVaultSubjectId = item.subject.id
                                    openVaultInitialTab = SubjectVaultTab.CHAPTERS
                                    openVaultChapterFilter = null
                                }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    val subInitials = io.github.impostor343.luma.domain.SubjectInitials.resolve(item.subject)
                                    val iconOpt = io.github.impostor343.luma.domain.SubjectVisuals.optionForKey(item.subject.iconKey)
                                    val onBadge = io.github.impostor343.luma.domain.SubjectVisuals.resolveIconTint(item.subject.iconColorHex, dotColor)
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(dotColor),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (iconOpt.icon != null) {
                                            Icon(
                                                imageVector = iconOpt.icon,
                                                contentDescription = subInitials,
                                                tint = onBadge,
                                                modifier = Modifier.size(21.dp)
                                            )
                                        } else {
                                            Text(
                                                text = subInitials,
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = onBadge,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.subject.name,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val subMeta = listOf(item.subject.code, item.subject.teacher)
                                            .filter { it.isNotBlank() }.joinToString(" • ")
                                        if (subMeta.isNotBlank()) {
                                            Text(
                                                text = subMeta,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = if (s.totalConducted == 0) "--%" else String.format(Locale.US, "%.1f%%", s.percentage),
                                    style = MaterialTheme.typography.titleLarge.copy(fontFamily = MonoFontFamily),
                                    fontWeight = FontWeight.Bold,
                                    color = barColor
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            LumaAnimatedProgressBar(
                                progress = if (s.totalConducted == 0) 0f else (s.percentage / 100.0).toFloat(),
                                color = barColor,
                                trackColor = barColor.copy(alpha = 0.16f),
                                height = 7.dp
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "Attended ${s.attended} / ${s.totalConducted} • Absent ${s.absent}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = AttendanceCalculator.smartBunkActionText(s),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = barColor
                            )

                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                LumaTonalButton(
                                    text = if (subChaptersCount > 0 || subQCount > 0) {
                                        "Vault (${subChaptersCount}ch • ${subQCount}Q)"
                                    } else {
                                        "Chapters & Q-Bank"
                                    },
                                    icon = Icons.AutoMirrored.Rounded.MenuBook,
                                    onClick = {
                                        openVaultSubjectId = item.subject.id
                                        openVaultInitialTab = SubjectVaultTab.CHAPTERS
                                        openVaultChapterFilter = null
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedButton(
                                    onClick = { manualAttSubject = item.subject },
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Rounded.EditCalendar, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Manual")
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(onClick = {
                                    editingSubject = item.subject
                                    showSubjectDialog = true
                                }) { Text("Edit") }
                                TextButton(onClick = { onDeleteSubject(item.subject.id) }) {
                                    Text("Delete", color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }

                if (state.attendanceHistory.isNotEmpty()) {
                    item(key = "attendance_history_header") {
                        SectionHeader(title = "Recent Attendance Changes")
                    }
                    items(state.attendanceHistory.take(10), key = { it.id }) { h ->
                        val subName = subjectsById[h.subjectId]?.name ?: "Subject"
                        val prevLabel = h.previousStatus?.let { raw ->
                            AttendanceStatus.entries.firstOrNull { it.name == raw }?.label ?: raw
                        } ?: "Unmarked"
                        val newLabel = AttendanceStatus.entries.firstOrNull { it.name == h.newStatus }?.label ?: h.newStatus
                        LumaCard(contentPadding = PaddingValues(14.dp)) {
                            Text(
                                text = "$subName • ${h.dateIso}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "$prevLabel → $newLabel" +
                                    if (h.reason.isNotBlank()) " (${h.reason})" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            CollegeSubTab.EXAMS -> {
                // 0. Exam Papers Hub shortcut (Predicted & Actual Paper Reviews)
                item(key = "exam_papers_hub_card") {
                    Surface(
                        onClick = onOpenExamPapersHub,
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (ext.isDark) 0.45f else 0.72f),
                        border = BorderStroke(0.9.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 68.dp)
                            .testTag("open_exam_papers_hub_card")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Rounded.Description,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "Exam Papers Hub",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Predicted papers, actual paper reviews & PDF generator (${predictedPapers.size} predicted)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                Icons.Rounded.ChevronRight,
                                contentDescription = "Open Exam Papers Hub",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                // 1. Exam Planner (Custom Checklists of Chapters & Practice/Revision Topics)
                item(key = "exam_planner_header") {
                    SectionHeader(
                        title = "Exam Planner Checklists",
                        actionLabel = "+ New Plan",
                        onAction = {
                            editingExamPlan = null
                            showExamPlanEditor = true
                        }
                    )
                }
                if (examPlans.isEmpty()) {
                    item(key = "exam_planner_empty") {
                        LumaCard(contentPadding = PaddingValues(14.dp)) {
                            Text(
                                text = "Plan your syllabus by exam",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Create an exam plan with optional date or time limit, select all chapters or pick manually, add Practice/Revision tags, and tap any item to open its Notes & Question Bank.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(10.dp))
                            LumaPrimaryButton(
                                text = "Create Exam Plan",
                                icon = Icons.Rounded.Checklist,
                                onClick = {
                                    editingExamPlan = null
                                    showExamPlanEditor = true
                                }
                            )
                        }
                    }
                } else {
                    items(examPlans, key = { "plan_${it.id}" }) { plan ->
                        ExamPlanOverviewCard(
                            plan = plan,
                            items = examPlanItems.filter { it.planId == plan.id },
                            todayIso = state.todayIso,
                            subjectsById = subjectsById,
                            extras = examPlanExtras[plan.id] ?: ExamPlanExtras(),
                            savedExamEvents = savedExamEvents,
                            onOpen = { openExamPlanId = plan.id },
                            onEdit = {
                                editingExamPlan = plan
                                showExamPlanEditor = true
                            },
                            onDelete = { onDeleteExamPlan(plan.id) },
                            onSyncExamDate = { newIso -> onSyncExamPlanDate(plan, newIso) }
                        )
                    }
                }

                // 2. Exam Countdown & Revision Mode (excludes study-prep blocks synced from Exam Planner)
                val examEvents = collegeEvents.filter {
                    it.category == EventCategory.COLLEGE_EXAM.name &&
                        !ExamPrepScheduleEngine.isExamPrepEventId(it.id)
                }
                val otherCollegeEvents = collegeEvents.filter {
                    it.category != EventCategory.COLLEGE_EXAM.name ||
                        ExamPrepScheduleEngine.isExamPrepEventId(it.id)
                }

                item(key = "college_exams_header") {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Exam Countdown & Revision",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.fillMaxWidth()
                        )
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            LumaTonalButton(
                                text = "Revision Mode",
                                icon = Icons.Rounded.Timer,
                                onClick = {
                                    revisionExam = examEvents.firstOrNull { !it.isCompleted && it.dateIso >= state.todayIso }
                                    revisionSubject = revisionExam?.let { resolveSubjectForExam(it, state.activeSubjects) }
                                        ?: state.activeSubjects.firstOrNull()
                                    showRevisionDialog = true
                                }
                            )
                            TextButton(onClick = onAddCollegeEvent) { Text("+ Add Event") }
                        }
                    }
                }

                if (examEvents.isEmpty() && otherCollegeEvents.isEmpty()) {
                    item(key = "college_exams_empty") {
                        LumaEmptyState(
                            title = "No scheduled exams or assignments yet",
                            subtitle = "Add exam dates for live countdowns & widget tracking, or use Revision Mode anytime.",
                            actionLabel = "Add Exam / Event",
                            onAction = onAddCollegeEvent,
                            icon = Icons.AutoMirrored.Rounded.Assignment
                        )
                    }
                } else {
                    items(examEvents, key = { it.id }) { examEvt ->
                        ExamCountdownCard(
                            exam = examEvt,
                            todayIso = state.todayIso,
                            subjects = state.activeSubjects,
                            chapters = chapters,
                            questions = questions,
                            revisionSessions = revisionSessions,
                            onOpenExam = { onOpenEvent(examEvt) },
                            onStartRevision = { matchedSub ->
                                revisionExam = examEvt
                                revisionSubject = matchedSub ?: state.activeSubjects.firstOrNull()
                                showRevisionDialog = true
                            }
                        )
                    }

                    if (otherCollegeEvents.isNotEmpty()) {
                        item(key = "college_other_events_header") {
                            SectionHeader(
                                title = "Assignments & Holidays",
                                actionLabel = "+ Add",
                                onAction = onAddCollegeEvent
                            )
                        }
                        items(otherCollegeEvents, key = { it.id }) { evt ->
                            val cat = EventCategory.fromNameOrDefault(evt.category)
                            val catColor = categoryColor(evt.category, state.settings.customCategoryColors)
                            LumaCard(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(18.dp))
                                    .clickable { onOpenEvent(evt) },
                                contentPadding = PaddingValues(14.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        CategoryPill(
                                            label = cat.label,
                                            color = catColor
                                        )
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            text = evt.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "${evt.dateIso} • ${formatTimeRange(evt.startTimeMinutes, evt.endTimeMinutes)}" +
                                                if (evt.location.isNotBlank()) " • ${evt.location}" else "",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (evt.isCompleted) {
                                        Icon(Icons.Rounded.CheckCircle, contentDescription = "Completed", tint = ext.success)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            CollegeSubTab.AI_IMPORT -> {
                item(key = "college_ai_import") {
                    AiImportAssistantSection(
                        semesters = state.semesters.filter { !it.isArchived },
                        activeSemester = activeSemester,
                        existingSubjects = state.activeSubjects,
                        existingLectures = state.activeLectures,
                        existingEvents = state.events,
                        onConfirmImport = { payload, target ->
                            onConfirmImport(payload, target)
                            if (payload.timetable.isNotEmpty()) {
                                selectSubTab(CollegeSubTab.TIMETABLE)
                            }
                        },
                        initialSharePayload = incomingCollegeShare,
                        onInitialShareConsumed = onIncomingCollegeShareConsumed,
                        importBatches = aiImportBatches,
                        onDeleteImportSection = onDeleteAiImportSection,
                        onDeleteImportBatch = onDeleteAiImportBatch,
                        onDeleteAllImports = onDeleteAllAiImports,
                        onRemoveExistingDuplicates = onRemoveDuplicateCollegeRecords,
                        onEditSavedSubject = { sub ->
                            editingSubject = sub
                            showSubjectDialog = true
                        },
                        onDeleteSavedSubject = onDeleteSubject,
                        onEditSavedLecture = { lec ->
                            editingLecture = lec
                            showLectureDialog = true
                        },
                        onDeleteSavedLecture = onDeleteLecture,
                        onOpenSavedEvent = onOpenEvent,
                        onDeleteSavedEvent = onDeleteEvent,
                        onBatchUpdateSavedEvents = onBatchUpdateSavedEvents,
                        onBatchDeleteSavedItems = onBatchDeleteAiImportedItems
                    )
                }
            }
        }
    }

    if (showSemesterDialog) {
        SemesterManagerDialog(
            semesters = state.semesters,
            onDismiss = { showSemesterDialog = false },
            onSaveSemester = { sem, makeActive -> onSaveSemester(sem, makeActive) },
            onSwitchSemester = { id ->
                onSwitchSemester(id)
                showSemesterDialog = false
            },
            onArchiveSemester = onArchiveSemester
        )
    }

    if (showSubjectDialog && activeSemester != null) {
        SubjectEditorDialog(
            semesterId = activeSemester.id,
            initial = editingSubject,
            onDismiss = { showSubjectDialog = false },
            onSave = {
                onSaveSubject(it)
                showSubjectDialog = false
            }
        )
    }

    if (showLectureDialog && activeSemester != null) {
        LectureEditorDialog(
            semesterId = activeSemester.id,
            subjects = state.activeSubjects,
            defaultDow = selectedDow,
            initial = editingLecture,
            onDismiss = { showLectureDialog = false },
            onSaveSubjectQuick = onSaveSubject,
            onSaveLecture = {
                onSaveLecture(it)
                showLectureDialog = false
            }
        )
    }

    manualAttSubject?.let { sub ->
        val loggedAtt = state.activeAttendance.count {
            it.subjectId == sub.id && it.status == AttendanceStatus.ATTENDED.name
        }
        val loggedAbs = state.activeAttendance.count {
            it.subjectId == sub.id && it.status == AttendanceStatus.ABSENT.name
        }
        ManualSubjectAttendanceDialog(
            subject = sub,
            loggedAttended = loggedAtt,
            loggedAbsent = loggedAbs,
            thresholdPercent = threshold,
            onDismiss = { manualAttSubject = null },
            onSave = { att, abs, overrideMode ->
                onUpdateManualAttendance(sub, att, abs, overrideMode)
                manualAttSubject = null
            }
        )
    }

    if (showRevisionDialog) {
        ExamRevisionModeDialog(
            exam = revisionExam,
            initialSubject = revisionSubject,
            subjects = state.activeSubjects,
            allChapters = chapters,
            allQuestions = questions,
            onDismiss = { showRevisionDialog = false },
            onToggleChapterRevised = onToggleChapterRevised,
            onToggleQuestionRevised = { q -> onSaveQuestion(q.copy(isRevised = !q.isRevised)) },
            onLogRevisionSession = onLogRevisionSession,
            onShowMessage = onShowMessage
        )
    }

    if (showExamPlanEditor) {
        val editTarget = editingExamPlan
        ExamPlanEditorDialog(
            initial = editTarget,
            initialExtras = editTarget?.let { examPlanExtras[it.id] } ?: ExamPlanExtras(),
            todayIso = state.todayIso,
            subjects = state.activeSubjects,
            allChapters = chapters,
            savedExamEvents = savedExamEvents,
            existingEvents = state.events,
            lectures = state.activeLectures,
            onDismiss = { showExamPlanEditor = false },
            onSave = { plan, items, extras ->
                onSaveExamPlan(plan, items, extras)
                showExamPlanEditor = false
            }
        )
    }
}

@Composable
private fun WeeklyTimetableOverviewCard(
    lectures: List<TimetableLectureEntity>,
    subjectsById: Map<String, SubjectEntity>,
    subjectIndexById: Map<String, Int>,
    selectedDow: Int,
    onSelectDow: (Int) -> Unit
) {
    val ext = LocalLumaColors.current
    val hasSunday = remember(lectures) { lectures.any { it.dayOfWeek == 7 } }
    val days = if (hasSunday) (1..7).toList() else (1..6).toList()
    val byDay = remember(lectures) {
        lectures.groupBy { it.dayOfWeek }
            .mapValues { (_, list) -> list.sortedWith(compareBy({ it.lectureNumber }, { it.startTimeMinutes })) }
    }

    LumaCard(contentPadding = PaddingValues(12.dp)) {
        Text(
            text = "Weekly Timetable",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(10.dp))
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val minColWidth = 64.dp
            val neededWidth = minColWidth * days.size + 5.dp * (days.size - 1)
            val fitsAll = maxWidth >= neededWidth
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (!fitsAll) Modifier.horizontalScroll(rememberScrollState())
                        else Modifier
                    ),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                days.forEach { dow ->
                    val dayItems = byDay[dow].orEmpty()
                    val isSelected = selectedDow == dow
                    Column(
                        modifier = (if (fitsAll) Modifier.weight(1f) else Modifier.width(minColWidth))
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                                else Color.Transparent
                            )
                            .clickable { onSelectDow(dow) }
                            .padding(vertical = 4.dp, horizontal = 3.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = weekdayName(dow),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            softWrap = false
                        )
                    if (dayItems.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(28.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(ext.cardSoftBg),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "—",
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                            )
                        }
                    } else {
                        dayItems.take(4).forEach { lec ->
                            val sub = subjectsById[lec.subjectId]
                            val idx = subjectIndexById[lec.subjectId] ?: lec.lectureNumber
                            val (bg, fg) = botanicalTimetableColors(idx, ext.isDark)
                            val shortName = sub?.code?.ifBlank { null }
                                ?: sub?.name?.trim()?.split(" ")
                                    ?.filter { it.isNotBlank() }
                                    ?.let { parts ->
                                        if (parts.size == 1) parts[0].take(4).uppercase(Locale.US)
                                        else parts.take(3).joinToString("") { it.first().uppercase() }
                                    }
                                ?: "L${lec.lectureNumber}"
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(bg)
                                    .padding(vertical = 5.dp, horizontal = 3.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = shortName,
                                    fontSize = 10.sp,
                                    lineHeight = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = fg,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                        if (dayItems.size > 4) {
                            Text(
                                text = "+${dayItems.size - 4}",
                                fontSize = 9.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        }
                    }
                }
            }
        }
    }
}

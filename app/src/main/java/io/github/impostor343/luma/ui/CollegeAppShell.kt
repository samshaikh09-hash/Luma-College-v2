package io.github.impostor343.luma.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.rounded.Assignment
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.outlined.CalendarViewWeek
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Grade
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.impostor343.luma.data.db.CalendarEventEntity
import io.github.impostor343.luma.data.model.AttendanceStatus
import io.github.impostor343.luma.data.model.EventCategory
import io.github.impostor343.luma.share.IncomingSharePayload
import io.github.impostor343.luma.sync.LumaCollegeConnectionStatus
import io.github.impostor343.luma.ui.components.LumaCard
import io.github.impostor343.luma.ui.screens.calendar.EventEditorDialog
import io.github.impostor343.luma.ui.screens.college.*
import io.github.impostor343.luma.ui.screens.settings.CollegeSettingsScreen
import io.github.impostor343.luma.ui.screens.settings.SettingsWidgetsScreen
import io.github.impostor343.luma.ui.theme.LocalLumaColors
import io.github.impostor343.luma.ui.theme.LumaTheme
import java.util.UUID

data class LaunchDeepLink(
    val openTab: String? = null,
    val openDateIso: String? = null,
    val openAddEvent: Boolean = false,
    val openEventId: String? = null,
    val flashEventId: String? = null,
    val openLectureId: String? = null,
    val openLectureDateIso: String? = null,
    val openSubjectId: String? = null,
    val openFreestyleCheckIn: Boolean = false,
    val sharedMediaUris: List<String> = emptyList(),
    val incomingShare: IncomingSharePayload? = null
)

enum class CollegeNavTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    TIMETABLE("Timetable", Icons.Rounded.CalendarViewWeek, Icons.Outlined.CalendarViewWeek),
    SUBJECTS("Subjects", Icons.AutoMirrored.Rounded.MenuBook, Icons.AutoMirrored.Outlined.MenuBook),
    EXAMS("Exams", Icons.AutoMirrored.Rounded.Assignment, Icons.AutoMirrored.Rounded.Assignment),
    RESULTS("Results", Icons.Rounded.Grade, Icons.Outlined.Grade),
    IMPORT("Import", Icons.Rounded.AutoAwesome, Icons.Outlined.FileUpload)
}

@Composable
fun LumaApp(
    viewModel: LumaViewModel,
    deepLink: LaunchDeepLink? = null,
    onDeepLinkConsumed: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val syncState by viewModel.collegeSyncState.collectAsStateWithLifecycle()
    val chapters by viewModel.subjectChapters.collectAsStateWithLifecycle()
    val materials by viewModel.chapterMaterials.collectAsStateWithLifecycle()
    val questions by viewModel.subjectQuestions.collectAsStateWithLifecycle()
    val revisionSessions by viewModel.revisionSessions.collectAsStateWithLifecycle()
    val examPlans by viewModel.examPlans.collectAsStateWithLifecycle()
    val examPlanItems by viewModel.examPlanItems.collectAsStateWithLifecycle()
    val examPlanExtras by viewModel.examPlanExtras.collectAsStateWithLifecycle()
    val predictedPapers by viewModel.predictedPapers.collectAsStateWithLifecycle()
    val actualExamPapers by viewModel.actualExamPapers.collectAsStateWithLifecycle()
    val actualExamQuestions by viewModel.actualExamQuestions.collectAsStateWithLifecycle()
    val aiImportBatches by viewModel.aiImportBatches.collectAsStateWithLifecycle()
    val allSubjects by viewModel.allSubjects.collectAsStateWithLifecycle()
    val flashConfigs by viewModel.flashConfigs.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.refreshLumaCollegeStatus()
    }

    var activeTab by remember { mutableStateOf(CollegeNavTab.TIMETABLE) }
    var showSettings by remember { mutableStateOf(false) }
    var showWidgets by remember { mutableStateOf(false) }
    var showExamPapersHub by remember { mutableStateOf(false) }
    var showGlobalSearch by remember { mutableStateOf(false) }
    var showSemesterDialog by remember { mutableStateOf(false) }
    var openLecturePair by remember { mutableStateOf<Pair<String, String>?>(null) }
    var openSubjectId by remember { mutableStateOf<String?>(null) }
    var incomingShare by remember { mutableStateOf<IncomingSharePayload?>(null) }

    var editingEvent by remember { mutableStateOf<CalendarEventEntity?>(null) }
    var showEventEditor by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(state.snackbarMessage) {
        state.snackbarMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearSnackbar()
        }
    }

    // Consume deep links from widgets & Android Share Sheet
    LaunchedEffect(deepLink) {
        val link = deepLink ?: return@LaunchedEffect
        if (link.openLectureId != null) {
            showSettings = false
            showWidgets = false
            openLecturePair = link.openLectureId to (link.openLectureDateIso ?: state.todayIso)
        } else if (link.openSubjectId != null) {
            showSettings = false
            showWidgets = false
            activeTab = CollegeNavTab.SUBJECTS
            openSubjectId = link.openSubjectId
        } else if (link.openAddEvent) {
            activeTab = CollegeNavTab.EXAMS
            editingEvent = null
            showEventEditor = true
        } else if (link.openEventId != null) {
            val found = state.events.firstOrNull { it.id == link.openEventId }
            if (found != null) {
                editingEvent = found
                showEventEditor = true
            } else {
                activeTab = CollegeNavTab.EXAMS
            }
        } else if (link.incomingShare != null) {
            showSettings = false
            showWidgets = false
            activeTab = CollegeNavTab.IMPORT
            incomingShare = link.incomingShare
        } else if (link.openTab == "settings") {
            showSettings = true
        } else if (link.openTab == "widgets") {
            showWidgets = true
        }
        onDeepLinkConsumed()
    }

    LumaTheme(
        themeMode = state.settings.themeMode,
        accentPreset = state.settings.accentPreset,
        fontScalePreset = state.settings.fontScalePreset,
        fontScaleMultiplier = state.settings.fontScaleMultiplier,
        autoFontScaling = state.settings.autoFontScaling,
        fontStylePreset = state.settings.fontStylePreset,
        colorMixPreset = state.settings.colorMixPreset,
        reducedMotionOverride = state.settings.reducedMotionOverride
    ) {
        val ext = LocalLumaColors.current

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            // Full-screen routes (with BackHandler)
            when {
                openLecturePair != null -> {
                    val (lecId, lecDate) = openLecturePair!!
                    LectureDetailScreen(
                        state = state,
                        lectureId = lecId,
                        initialDateIso = lecDate,
                        onBack = { openLecturePair = null },
                        onMarkAttendance = { semId, subId, lid, dIso, status, reason ->
                            viewModel.markAttendance(semId, subId, lid, dIso, status, reason)
                        },
                        onWriteLectureReview = { _ -> openLecturePair = null }
                    )
                }

                showWidgets -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                            .navigationBarsPadding(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        SettingsWidgetsScreen(
                            state = state,
                            onBack = { showWidgets = false },
                            onUpdateMascot = viewModel::updateMascotSettings,
                            onUpdateCalendarTime = viewModel::updateCalendarTimeSettings,
                            onUpdateWidgetSettings = viewModel::updateWidgetSettings,
                            onRefreshWidgets = { viewModel.showMessage("All widgets refreshed.") },
                            onShowMessage = viewModel::showMessage,
                            onSaveSubject = viewModel::saveSubject,
                            onUpdateMascotTaskLabel = viewModel::updateMascotTaskLabelSettings
                        )
                    }
                }

                showSettings -> {
                    CollegeSettingsScreen(
                        state = state,
                        syncState = syncState,
                        onBack = { showSettings = false },
                        onOpenWidgets = { showWidgets = true },
                        onOpenSemesters = { showSemesterDialog = true },
                        onSyncLumaNow = viewModel::syncLumaCollegeNow,
                        onExportSyncJson = viewModel::exportLumaCollegeSyncJson,
                        onImportSyncJson = viewModel::importLumaCollegeSyncJson,
                        onSetThemeMode = viewModel::setThemeMode,
                        onSetAccentPreset = viewModel::setAccentPreset,
                        onSetColorMix = viewModel::setColorMix,
                        onSetFontStyle = viewModel::setFontStyle,
                        onSetFontScaleMultiplier = viewModel::setFontScaleMultiplier,
                        onSetAutoFontScaling = viewModel::setAutoFontScaling,
                        onSetReducedMotion = viewModel::setReducedMotionOverride,
                        onTogglePostLecturePrompts = { enabled ->
                            viewModel.showMessage(
                                if (enabled) "Post-lecture attendance prompts enabled."
                                else "Post-lecture attendance prompts paused."
                            )
                        },
                        onShowMessage = viewModel::showMessage,
                        onRunIntegrityCheck = { viewModel.runIntegrityCheck() }
                    )
                }

                showExamPapersHub -> {
                    BackHandler { showExamPapersHub = false }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                            .navigationBarsPadding(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        ExamPapersHubScreen(
                            initialWorkflow = ExamPaperWorkflowTab.ACTUAL_EXAM_REVIEWS,
                            todayIso = state.todayIso,
                            semesters = state.semesters,
                            allSubjects = allSubjects,
                            allChapters = chapters,
                            allBankQuestions = questions,
                            predictedPapers = predictedPapers,
                            actualExamPapers = actualExamPapers,
                            actualExamQuestions = actualExamQuestions,
                            onBack = { showExamPapersHub = false },
                            onSavePredictedPaper = viewModel::savePredictedPaper,
                            onDeletePredictedPaper = viewModel::deletePredictedPaper,
                            onUpdateBankQuestion = viewModel::saveSubjectQuestion,
                            onSaveActualPaperWithQuestions = viewModel::saveActualExamPaperWithQuestions,
                            onSaveActualQuestion = viewModel::saveActualExamQuestion,
                            onSaveActualOverallReview = viewModel::saveActualExamOverallReview,
                            onDeleteActualPaper = viewModel::deleteActualExamPaper,
                            onShowMessage = viewModel::showMessage
                        )
                    }
                }

                else -> {
                    // Adaptive Spacious Main Shell (NavigationBar on Compact, NavigationRail on Medium/Expanded)
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val useRail = maxWidth >= 600.dp

                        Scaffold(
                            containerColor = MaterialTheme.colorScheme.background,
                            contentWindowInsets = WindowInsets.safeDrawing,
                            snackbarHost = { SnackbarHost(snackbarHostState) },
                            bottomBar = {
                                if (!useRail) {
                                    NavigationBar(
                                        containerColor = MaterialTheme.colorScheme.surface,
                                        tonalElevation = 2.dp
                                    ) {
                                        CollegeNavTab.entries.forEach { tab ->
                                            val selected = activeTab == tab
                                            NavigationBarItem(
                                                selected = selected,
                                                onClick = { activeTab = tab },
                                                icon = {
                                                    Icon(
                                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                        contentDescription = tab.label
                                                    )
                                                },
                                                label = {
                                                    Text(
                                                        text = tab.label,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                        overflow = TextOverflow.Ellipsis,
                                                        style = MaterialTheme.typography.labelSmall
                                                    )
                                                },
                                                modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}")
                                            )
                                        }
                                    }
                                }
                            }
                        ) { innerPadding ->
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(innerPadding)
                            ) {
                                if (useRail) {
                                    NavigationRail(
                                        containerColor = MaterialTheme.colorScheme.surface
                                    ) {
                                        Spacer(Modifier.height(12.dp))
                                        CollegeNavTab.entries.forEach { tab ->
                                            val selected = activeTab == tab
                                            NavigationRailItem(
                                                selected = selected,
                                                onClick = { activeTab = tab },
                                                icon = {
                                                    Icon(
                                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                        contentDescription = tab.label
                                                    )
                                                },
                                                label = {
                                                    Text(
                                                        text = tab.label,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            )
                                        }
                                        Spacer(Modifier.weight(1f))
                                        IconButton(onClick = { showWidgets = true }) {
                                            Icon(Icons.Rounded.Widgets, contentDescription = "Widgets")
                                        }
                                        IconButton(onClick = {
                                            viewModel.refreshLumaCollegeStatus()
                                            showSettings = true
                                        }) {
                                            Icon(Icons.Rounded.Settings, contentDescription = "Settings")
                                        }
                                        Spacer(Modifier.height(12.dp))
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight(),
                                    contentAlignment = Alignment.TopCenter
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .widthIn(max = 760.dp)
                                    ) {
                                        // Clean Spacious Top Utility Strip
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 16.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Surface(
                                                onClick = {
                                                    viewModel.refreshLumaCollegeStatus()
                                                    showSettings = true
                                                },
                                                shape = RoundedCornerShape(14.dp),
                                                color = MaterialTheme.colorScheme.surface,
                                                border = BorderStroke(0.8.dp, ext.cardBorder),
                                                modifier = Modifier
                                                    .defaultMinSize(minHeight = 40.dp)
                                                    .weight(1f, fill = false)
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    val dotColor = when (syncState.connectionStatus) {
                                                        LumaCollegeConnectionStatus.LINKED -> ext.success
                                                        LumaCollegeConnectionStatus.PROVIDER_PENDING -> ext.warning
                                                        LumaCollegeConnectionStatus.SIGNING_MISMATCH -> ext.danger
                                                        LumaCollegeConnectionStatus.NOT_INSTALLED -> MaterialTheme.colorScheme.onSurfaceVariant
                                                    }
                                                    Box(
                                                        modifier = Modifier
                                                            .size(8.dp)
                                                            .clip(CircleShape)
                                                            .background(dotColor)
                                                    )
                                                    Text(
                                                        text = "Luma College",
                                                        style = MaterialTheme.typography.labelLarge,
                                                        fontWeight = FontWeight.Bold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                            Spacer(Modifier.weight(1f))
                                            IconButton(
                                                onClick = { showGlobalSearch = true },
                                                modifier = Modifier.testTag("college_global_search_btn")
                                            ) {
                                                Icon(
                                                    Icons.Rounded.Search,
                                                    contentDescription = "Search subjects, chapters, questions"
                                                )
                                            }
                                            IconButton(
                                                onClick = { showWidgets = true },
                                                modifier = Modifier.testTag("college_widgets_btn")
                                            ) {
                                                Icon(
                                                    Icons.Rounded.Widgets,
                                                    contentDescription = "Widgets Studio"
                                                )
                                            }
                                            IconButton(
                                                onClick = {
                                                    viewModel.refreshLumaCollegeStatus()
                                                    showSettings = true
                                                },
                                                modifier = Modifier.testTag("college_settings_btn")
                                            ) {
                                                Icon(
                                                    Icons.Rounded.Settings,
                                                    contentDescription = "Settings & Sync"
                                                )
                                            }
                                        }

                                        CollegeScreen(
                                            state = state,
                                            externalSubTabIndex = activeTab.ordinal,
                                            onExternalSubTabChange = { idx ->
                                                CollegeNavTab.entries.getOrNull(idx)?.let { activeTab = it }
                                            },
                                            onOpenExamPapersHub = { showExamPapersHub = true },
                                            onQuickMarkAttendance = { semId, subId, lecId, dIso, status ->
                                                viewModel.markAttendance(semId, subId, lecId, dIso, status, "Quick timetable mark")
                                            },
                                            onSaveSemester = viewModel::saveSemester,
                                            onSwitchSemester = viewModel::switchSemester,
                                            onArchiveSemester = viewModel::archiveSemester,
                                            onSaveSubject = viewModel::saveSubject,
                                            onDeleteSubject = viewModel::deleteSubject,
                                            onSaveLecture = viewModel::saveLecture,
                                            onDeleteLecture = viewModel::deleteLecture,
                                            onOpenLecture = { lid, dIso -> openLecturePair = lid to dIso },
                                            onAddCollegeEvent = {
                                                editingEvent = null
                                                showEventEditor = true
                                            },
                                            onOpenEvent = { evt ->
                                                editingEvent = evt
                                                showEventEditor = true
                                            },
                                            onConfirmImport = viewModel::confirmCollegeImport,
                                            chapters = chapters,
                                            materials = materials,
                                            questions = questions,
                                            revisionSessions = revisionSessions,
                                            examPlans = examPlans,
                                            examPlanItems = examPlanItems,
                                            examPlanExtras = examPlanExtras,
                                            predictedPapers = predictedPapers,
                                            onUpdateManualAttendance = viewModel::updateSubjectManualAttendance,
                                            onQuickAdjustAttendance = viewModel::quickAdjustSubjectAttendance,
                                            onSaveChapter = viewModel::saveSubjectChapter,
                                            onToggleChapterRevised = viewModel::toggleChapterRevised,
                                            onDeleteChapter = viewModel::deleteSubjectChapter,
                                            onSaveMaterial = viewModel::saveChapterMaterial,
                                            onSaveMaterials = viewModel::saveChapterMaterials,
                                            onDeleteMaterial = viewModel::deleteChapterMaterial,
                                            onSaveQuestion = viewModel::saveSubjectQuestion,
                                            onImportQuestionBank = viewModel::importQuestionBank,
                                            onDeleteQuestion = viewModel::deleteSubjectQuestion,
                                            onSavePredictedPaper = viewModel::savePredictedPaper,
                                            onDeletePredictedPaper = viewModel::deletePredictedPaper,
                                            onLogRevisionSession = viewModel::logRevisionSession,
                                            onSaveExamPlan = viewModel::saveExamPlan,
                                            onSyncExamPlanDate = viewModel::syncExamPlanDate,
                                            onToggleExamPlanItemPinned = viewModel::toggleExamPlanItemPinned,
                                            onDeleteExamPlan = viewModel::deleteExamPlan,
                                            onSaveExamPlanItem = viewModel::saveExamPlanItem,
                                            onSaveExamPlanItems = viewModel::saveExamPlanItems,
                                            onDeleteExamPlanItem = viewModel::deleteExamPlanItem,
                                            onSetAllExamPlanItemsChecked = viewModel::setAllExamPlanItemsChecked,
                                            onAutoScheduleExamPlan = viewModel::autoScheduleExamPlan,
                                            openSubjectId = openSubjectId,
                                            onOpenSubjectConsumed = { openSubjectId = null },
                                            onShowMessage = viewModel::showMessage,
                                            incomingCollegeShare = incomingShare,
                                            onIncomingCollegeShareConsumed = { incomingShare = null },
                                            aiImportBatches = aiImportBatches,
                                            onDeleteAiImportSection = viewModel::deleteAiImportSection,
                                            onDeleteAiImportBatch = viewModel::deleteAiImportBatch,
                                            onDeleteAllAiImports = viewModel::deleteAllAiImports,
                                            onRemoveDuplicateCollegeRecords = viewModel::removeDuplicateCollegeRecords,
                                            onDeleteEvent = viewModel::deleteEvent,
                                            onBatchUpdateSavedEvents = viewModel::batchUpdateSavedEvents,
                                            onBatchDeleteAiImportedItems = viewModel::batchDeleteAiImportedItems
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Semester Dialog accessible from Settings too
            if (showSemesterDialog) {
                SemesterManagerDialog(
                    semesters = state.semesters,
                    onDismiss = { showSemesterDialog = false },
                    onSaveSemester = { sem, makeActive -> viewModel.saveSemester(sem, makeActive) },
                    onSwitchSemester = { id ->
                        viewModel.switchSemester(id)
                        showSemesterDialog = false
                    },
                    onArchiveSemester = viewModel::archiveSemester
                )
            }

            // Event Editor Dialog (College Exams, Assignments, Holidays, Study blocks)
            if (showEventEditor) {
                val initEvt = editingEvent
                val initReminders = remember(initEvt?.id, state.reminders) {
                    initEvt?.let { e -> state.reminders.filter { it.eventId == e.id } }.orEmpty()
                }
                EventEditorDialog(
                    initialEvent = initEvt,
                    initialDateIso = initEvt?.dateIso ?: state.todayIso,
                    initialReminders = initReminders,
                    customColors = state.settings.customCategoryColors,
                    subjects = state.activeSubjects,
                    activeSemesterId = state.activeSemester?.id,
                    existingEvents = state.events,
                    flashConfigs = flashConfigs,
                    onSaveFlashConfig = viewModel::saveFlashConfig,
                    onDeleteFlashConfig = viewModel::deleteFlashConfig,
                    onDismiss = { showEventEditor = false },
                    onSave = { evt, rems ->
                        viewModel.saveEvent(evt, rems)
                        showEventEditor = false
                    }
                )
            }

            // Global College Quick Search Dialog
            if (showGlobalSearch) {
                CollegeQuickSearchDialog(
                    state = state,
                    chapters = chapters,
                    questions = questions,
                    onDismiss = { showGlobalSearch = false },
                    onOpenSubject = { subId ->
                        showGlobalSearch = false
                        activeTab = CollegeNavTab.SUBJECTS
                        openSubjectId = subId
                    },
                    onOpenLecture = { lecId, dateIso ->
                        showGlobalSearch = false
                        openLecturePair = lecId to dateIso
                    },
                    onOpenEvent = { evt ->
                        showGlobalSearch = false
                        editingEvent = evt
                        showEventEditor = true
                    }
                )
            }

            state.integrityReport?.let { report ->
                AlertDialog(
                    onDismissRequest = viewModel::dismissIntegrityReport,
                    shape = RoundedCornerShape(24.dp),
                    title = { Text("Data Integrity Report") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Healthy: ${if (report.isHealthy) "Yes" else "Issues detected"}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = report.summary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = viewModel::dismissIntegrityReport) { Text("Done") }
                    }
                )
            }
        }
    }
}

@Composable
private fun CollegeQuickSearchDialog(
    state: io.github.impostor343.luma.ui.LumaUiState,
    chapters: List<io.github.impostor343.luma.data.db.SubjectChapterEntity>,
    questions: List<io.github.impostor343.luma.data.db.SubjectQuestionEntity>,
    onDismiss: () -> Unit,
    onOpenSubject: (String) -> Unit,
    onOpenLecture: (String, String) -> Unit,
    onOpenEvent: (CalendarEventEntity) -> Unit
) {
    var query by remember { mutableStateOf("") }
    val q = query.trim().lowercase()
    val subjectsById = remember(state.activeSubjects) { state.activeSubjects.associateBy { it.id } }

    val matchingSubjects = remember(q, state.activeSubjects) {
        if (q.isEmpty()) state.activeSubjects.take(5)
        else state.activeSubjects.filter {
            it.name.lowercase().contains(q) || it.code.lowercase().contains(q) || it.teacher.lowercase().contains(q)
        }.take(8)
    }
    val matchingChapters = remember(q, chapters) {
        if (q.isEmpty()) emptyList()
        else chapters.filter { it.title.lowercase().contains(q) || it.notes.lowercase().contains(q) }.take(6)
    }
    val matchingQuestions = remember(q, questions) {
        if (q.isEmpty()) emptyList()
        else questions.filter { it.question.lowercase().contains(q) || it.answer.lowercase().contains(q) }.take(6)
    }
    val matchingEvents = remember(q, state.events) {
        val col = state.events.filter { EventCategory.fromNameOrDefault(it.category).isCollegeRelated }
        if (q.isEmpty()) emptyList()
        else col.filter { it.title.lowercase().contains(q) || it.description.lowercase().contains(q) }.take(6)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        title = { Text("Quick Search") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Subjects, chapters, Q-bank, exams…") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (matchingSubjects.isNotEmpty()) {
                        item {
                            Text("Subjects", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                        items(matchingSubjects, key = { "s_${it.id}" }) { sub ->
                            Surface(
                                onClick = { onOpenSubject(sub.id) },
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = listOf(sub.name, sub.code).filter { it.isNotBlank() }.joinToString(" • "),
                                    modifier = Modifier.padding(12.dp),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    if (matchingChapters.isNotEmpty()) {
                        item {
                            Text("Chapters", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                        items(matchingChapters, key = { "c_${it.id}" }) { ch ->
                            Surface(
                                onClick = { onOpenSubject(ch.subjectId) },
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Ch ${ch.chapterNumber}: ${ch.title}",
                                    modifier = Modifier.padding(12.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    if (matchingQuestions.isNotEmpty()) {
                        item {
                            Text("Question Bank", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                        items(matchingQuestions, key = { "q_${it.id}" }) { qItem ->
                            Surface(
                                onClick = { onOpenSubject(qItem.subjectId) },
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = qItem.question,
                                    modifier = Modifier.padding(12.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    if (matchingEvents.isNotEmpty()) {
                        item {
                            Text("Exams & Events", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                        items(matchingEvents, key = { "e_${it.id}" }) { evt ->
                            Surface(
                                onClick = { onOpenEvent(evt) },
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "${evt.title} (${evt.dateIso})",
                                    modifier = Modifier.padding(12.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    if (q.isNotEmpty() && matchingSubjects.isEmpty() && matchingChapters.isEmpty() && matchingQuestions.isEmpty() && matchingEvents.isEmpty()) {
                        item {
                            Text(
                                text = "No matching records found.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 12.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

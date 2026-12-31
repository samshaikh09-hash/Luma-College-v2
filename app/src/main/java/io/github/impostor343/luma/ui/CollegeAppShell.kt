package io.github.impostor343.luma.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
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
import androidx.compose.material.icons.outlined.Grade
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.impostor343.luma.data.db.CalendarEventEntity
import io.github.impostor343.luma.data.model.AttendanceStatus
import io.github.impostor343.luma.share.IncomingSharePayload
import io.github.impostor343.luma.sync.LumaCollegeConnectionStatus
import io.github.impostor343.luma.ui.components.bringIntoViewOnFocus
import io.github.impostor343.luma.ui.components.rememberReducedMotion
import io.github.impostor343.luma.ui.screens.calendar.EventEditorDialog
import io.github.impostor343.luma.ui.screens.college.*
import io.github.impostor343.luma.ui.screens.settings.CollegeSettingsScreen
import io.github.impostor343.luma.ui.screens.settings.SettingsWidgetsScreen
import io.github.impostor343.luma.ui.theme.LocalLumaColors
import io.github.impostor343.luma.ui.theme.LumaExtendedColors
import io.github.impostor343.luma.ui.theme.LumaTheme
import io.github.impostor343.luma.widgets.AgendaWidgetClassifier
import java.time.LocalDate
import java.time.temporal.ChronoUnit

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
    val unselectedIcon: ImageVector,
    val collegeSubTabIndex: Int?
) {
    HOME("Home", Icons.Rounded.Home, Icons.Outlined.Home, null),
    TIMETABLE("Schedule", Icons.Rounded.CalendarViewWeek, Icons.Outlined.CalendarViewWeek, 0),
    SUBJECTS("Subjects", Icons.AutoMirrored.Rounded.MenuBook, Icons.AutoMirrored.Outlined.MenuBook, 1),
    EXAMS("Exams", Icons.AutoMirrored.Rounded.Assignment, Icons.AutoMirrored.Rounded.Assignment, 2),
    RESULTS("Results", Icons.Rounded.Grade, Icons.Outlined.Grade, 3);

    fun accentColor(ext: LumaExtendedColors): Color = when (this) {
        HOME -> ext.teal
        TIMETABLE -> ext.dustyBlue
        SUBJECTS -> ext.subtleLavender
        EXAMS -> ext.mutedOrange
        RESULTS -> ext.starGold
    }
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

    // Strictly College-only calendar events everywhere inside Luma College
    val collegeOnlyState = remember(state) {
        state.copy(
            events = state.events.filter { AgendaWidgetClassifier.isCollegeEvent(it) }
        )
    }

    // Silent automatic sync on launch & whenever local college data counts change
    LaunchedEffect(Unit) {
        viewModel.refreshLumaCollegeStatus()
        viewModel.triggerSilentLumaCollegeSync(debounceMs = 800L)
    }
    LaunchedEffect(
        state.semesters.size,
        state.activeSubjects.size,
        state.activeLectures.size,
        state.activeAttendance.size,
        collegeOnlyState.events.size
    ) {
        viewModel.triggerSilentLumaCollegeSync(debounceMs = 2_500L)
    }

    var activeTab by remember { mutableStateOf(CollegeNavTab.HOME) }
    val tabBackStack = remember { mutableStateListOf<CollegeNavTab>() }
    fun navigateToTab(target: CollegeNavTab) {
        if (target == activeTab) return
        if (target == CollegeNavTab.HOME) {
            tabBackStack.clear()
        } else {
            tabBackStack.remove(activeTab)
            tabBackStack.add(activeTab)
        }
        activeTab = target
    }

    var showAiImport by remember { mutableStateOf(false) }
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

    // Real system Back button handling at shell level (never exits abruptly from a tab/dialog)
    val canPopShellBack = showGlobalSearch || showEventEditor || showSemesterDialog ||
        state.integrityReport != null || openLecturePair != null || showWidgets ||
        showSettings || showExamPapersHub || showAiImport || tabBackStack.isNotEmpty() ||
        activeTab != CollegeNavTab.HOME

    BackHandler(enabled = canPopShellBack) {
        when {
            state.integrityReport != null -> viewModel.dismissIntegrityReport()
            showGlobalSearch -> showGlobalSearch = false
            showEventEditor -> showEventEditor = false
            showSemesterDialog -> showSemesterDialog = false
            openLecturePair != null -> openLecturePair = null
            showWidgets -> showWidgets = false
            showSettings -> showSettings = false
            showExamPapersHub -> showExamPapersHub = false
            showAiImport -> showAiImport = false
            tabBackStack.isNotEmpty() -> activeTab = tabBackStack.removeAt(tabBackStack.lastIndex)
            activeTab != CollegeNavTab.HOME -> activeTab = CollegeNavTab.HOME
        }
    }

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
            showAiImport = false
            openLecturePair = link.openLectureId to (link.openLectureDateIso ?: state.todayIso)
        } else if (link.openSubjectId != null) {
            showSettings = false
            showWidgets = false
            showAiImport = false
            navigateToTab(CollegeNavTab.SUBJECTS)
            openSubjectId = link.openSubjectId
        } else if (link.openAddEvent) {
            showAiImport = false
            navigateToTab(CollegeNavTab.EXAMS)
            editingEvent = null
            showEventEditor = true
        } else if (link.openEventId != null) {
            val found = collegeOnlyState.events.firstOrNull { it.id == link.openEventId }
            if (found != null) {
                editingEvent = found
                showEventEditor = true
            } else {
                navigateToTab(CollegeNavTab.EXAMS)
            }
        } else if (link.incomingShare != null) {
            showSettings = false
            showWidgets = false
            showAiImport = true
            incomingShare = link.incomingShare
        } else if (link.openTab == "settings") {
            showSettings = true
        } else if (link.openTab == "widgets") {
            showWidgets = true
        } else if (link.openTab == "home") {
            showSettings = false
            showWidgets = false
            showAiImport = false
            navigateToTab(CollegeNavTab.HOME)
        } else if (link.openTab == "exams") {
            showAiImport = false
            navigateToTab(CollegeNavTab.EXAMS)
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
            when {
                openLecturePair != null -> {
                    val (lecId, lecDate) = openLecturePair!!
                    LectureDetailScreen(
                        state = collegeOnlyState,
                        lectureId = lecId,
                        initialDateIso = lecDate,
                        onBack = { openLecturePair = null },
                        onMarkAttendance = { semId, subId, lid, dIso, status, reason ->
                            viewModel.markAttendance(semId, subId, lid, dIso, status, reason)
                            viewModel.triggerSilentLumaCollegeSync()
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
                            state = collegeOnlyState,
                            onBack = { showWidgets = false },
                            onUpdateMascot = viewModel::updateMascotSettings,
                            onUpdateCalendarTime = viewModel::updateCalendarTimeSettings,
                            onUpdateWidgetSettings = viewModel::updateWidgetSettings,
                            onRefreshWidgets = {
                                viewModel.refreshAllWidgets()
                                viewModel.showMessage("All 4 College widgets refreshed.")
                            },
                            onShowMessage = viewModel::showMessage,
                            onSaveSubject = viewModel::saveSubject,
                            onUpdateMascotTaskLabel = viewModel::updateMascotTaskLabelSettings
                        )
                    }
                }

                showSettings -> {
                    CollegeSettingsScreen(
                        state = collegeOnlyState,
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
                    val reducedMotion = rememberReducedMotion()
                    val hasLowAttendance = remember(state.subjectAttendances) {
                        state.subjectAttendances.any { it.summary.totalConducted > 0 && it.summary.isBelowThreshold }
                    }
                    val hasUrgentExam = remember(collegeOnlyState.events, state.todayIso) {
                        val today = runCatching { LocalDate.parse(state.todayIso) }.getOrNull() ?: return@remember false
                        collegeOnlyState.events.any { evt ->
                            if (evt.isCompleted) return@any false
                            val d = runCatching { LocalDate.parse(evt.dateIso) }.getOrNull() ?: return@any false
                            val diff = ChronoUnit.DAYS.between(today, d)
                            diff in 0L..3L
                        }
                    }
                    val activeTabAccent by animateColorAsState(
                        targetValue = if (showAiImport) ext.teal else activeTab.accentColor(ext),
                        animationSpec = if (reducedMotion) tween(0) else tween(220),
                        label = "active_tab_accent"
                    )

                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val useRail = maxWidth >= 600.dp

                        Scaffold(
                            containerColor = MaterialTheme.colorScheme.background,
                            contentWindowInsets = WindowInsets.safeDrawing,
                            snackbarHost = { SnackbarHost(snackbarHostState) },
                            bottomBar = {
                                if (!useRail) {
                                    ColorfulCollegeBottomBar(
                                        activeTab = if (showAiImport) null else activeTab,
                                        hasLowAttendance = hasLowAttendance,
                                        hasUrgentExam = hasUrgentExam,
                                        reducedMotion = reducedMotion,
                                        onSelectTab = { tab ->
                                            showAiImport = false
                                            navigateToTab(tab)
                                        }
                                    )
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
                                            val selected = !showAiImport && activeTab == tab
                                            val tint = tab.accentColor(ext)
                                            NavigationRailItem(
                                                selected = selected,
                                                onClick = {
                                                    showAiImport = false
                                                    navigateToTab(tab)
                                                },
                                                colors = NavigationRailItemDefaults.colors(
                                                    selectedIconColor = tint,
                                                    selectedTextColor = tint,
                                                    indicatorColor = tint.copy(alpha = 0.16f),
                                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                                ),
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
                                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                                    )
                                                }
                                            )
                                        }
                                        Spacer(Modifier.weight(1f))
                                        IconButton(onClick = { showAiImport = true }) {
                                            Icon(
                                                Icons.Rounded.AutoAwesome,
                                                contentDescription = "AI Import",
                                                tint = if (showAiImport) ext.teal else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        IconButton(onClick = { showWidgets = true }) {
                                            Icon(Icons.Rounded.Widgets, contentDescription = "Widgets", tint = ext.success)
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
                                        // Clean Spacious Top Utility Strip tinted with the active tab color
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 16.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Surface(
                                                onClick = {
                                                    viewModel.refreshLumaCollegeStatus()
                                                    showSettings = true
                                                },
                                                shape = RoundedCornerShape(14.dp),
                                                color = activeTabAccent.copy(alpha = 0.08f),
                                                border = BorderStroke(0.85.dp, activeTabAccent.copy(alpha = 0.30f)),
                                                modifier = Modifier
                                                    .defaultMinSize(minHeight = 48.dp)
                                                    .weight(1f, fill = false)
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                                                ) {
                                                    val dotColor = when (syncState.connectionStatus) {
                                                        LumaCollegeConnectionStatus.LINKED -> ext.success
                                                        LumaCollegeConnectionStatus.PROVIDER_PENDING -> activeTabAccent
                                                        LumaCollegeConnectionStatus.SIGNING_MISMATCH -> ext.danger
                                                        LumaCollegeConnectionStatus.NOT_INSTALLED -> activeTabAccent
                                                    }
                                                    Box(
                                                        modifier = Modifier
                                                            .size(8.dp)
                                                            .clip(CircleShape)
                                                            .background(dotColor)
                                                    )
                                                    Text(
                                                        text = if (showAiImport) "AI Import"
                                                        else if (activeTab == CollegeNavTab.HOME) "Luma College"
                                                        else activeTab.label,
                                                        style = MaterialTheme.typography.labelLarge,
                                                        fontWeight = FontWeight.Bold,
                                                        color = MaterialTheme.colorScheme.onSurface,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                            Spacer(Modifier.weight(1f))
                                            IconButton(
                                                onClick = { showAiImport = !showAiImport },
                                                modifier = Modifier.testTag("college_ai_import_btn")
                                            ) {
                                                Icon(
                                                    Icons.Rounded.AutoAwesome,
                                                    contentDescription = "AI Import",
                                                    tint = if (showAiImport) ext.teal else MaterialTheme.colorScheme.onSurface
                                                )
                                            }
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

                                        // Smooth, lightweight tab switch transition (zero idle GPU/CPU cost)
                                        val contentKey = if (showAiImport) -1 else activeTab.ordinal
                                        AnimatedContent(
                                            targetState = contentKey,
                                            transitionSpec = {
                                                if (reducedMotion) {
                                                    fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                                                } else {
                                                    val forward = targetState >= initialState
                                                    (fadeIn(tween(180)) + slideInHorizontally(tween(200)) { w ->
                                                        if (forward) w / 16 else -w / 16
                                                    }) togetherWith (fadeOut(tween(140)) + slideOutHorizontally(tween(160)) { w ->
                                                        if (forward) -w / 24 else w / 24
                                                    })
                                                }
                                            },
                                            label = "college_tab_transition",
                                            modifier = Modifier.weight(1f)
                                        ) { key ->
                                            if (key == CollegeNavTab.HOME.ordinal) {
                                                CollegeHomeDashboard(
                                                    state = collegeOnlyState,
                                                    syncState = syncState,
                                                    onOpenTimetable = { navigateToTab(CollegeNavTab.TIMETABLE) },
                                                    onOpenSubjects = { navigateToTab(CollegeNavTab.SUBJECTS) },
                                                    onOpenExams = { navigateToTab(CollegeNavTab.EXAMS) },
                                                    onOpenResults = { navigateToTab(CollegeNavTab.RESULTS) },
                                                    onOpenImport = { showAiImport = true },
                                                    onOpenExamPapersHub = { showExamPapersHub = true },
                                                    onOpenWidgets = { showWidgets = true },
                                                    onOpenSettings = {
                                                        viewModel.refreshLumaCollegeStatus()
                                                        showSettings = true
                                                    },
                                                    onOpenSemesters = { showSemesterDialog = true },
                                                    onOpenSearch = { showGlobalSearch = true },
                                                    onAddCollegeEvent = {
                                                        editingEvent = null
                                                        showEventEditor = true
                                                    },
                                                    onOpenSubjectVault = { subId ->
                                                        navigateToTab(CollegeNavTab.SUBJECTS)
                                                        openSubjectId = subId
                                                    },
                                                    onOpenLecture = { lid, dIso -> openLecturePair = lid to dIso },
                                                    onOpenEvent = { evt ->
                                                        editingEvent = evt
                                                        showEventEditor = true
                                                    },
                                                    onQuickMarkAttendance = { semId, subId, lecId, dIso, status ->
                                                        viewModel.markAttendance(semId, subId, lecId, dIso, status, "Quick home mark")
                                                        viewModel.triggerSilentLumaCollegeSync()
                                                    },
                                                    chapters = chapters,
                                                    questions = questions,
                                                    actualExamPapersCount = actualExamPapers.size,
                                                    onShowMessage = viewModel::showMessage
                                                )
                                            } else {
                                                val mappedIndex = if (key == -1) 4 else (CollegeNavTab.entries.getOrNull(key)?.collegeSubTabIndex ?: 0)
                                                CollegeScreen(
                                                    state = collegeOnlyState,
                                                    externalSubTabIndex = mappedIndex,
                                                    onExternalSubTabChange = { idx ->
                                                        if (idx == 4) {
                                                            showAiImport = true
                                                        } else {
                                                            showAiImport = false
                                                            CollegeNavTab.entries.firstOrNull { it.collegeSubTabIndex == idx }
                                                                ?.let { navigateToTab(it) }
                                                        }
                                                    },
                                                onOpenExamPapersHub = { showExamPapersHub = true },
                                                onQuickMarkAttendance = { semId, subId, lecId, dIso, status ->
                                                    viewModel.markAttendance(semId, subId, lecId, dIso, status, "Quick timetable mark")
                                                    viewModel.triggerSilentLumaCollegeSync()
                                                },
                                                onSaveSemester = { sem, active ->
                                                    viewModel.saveSemester(sem, active)
                                                    viewModel.triggerSilentLumaCollegeSync()
                                                },
                                                onSwitchSemester = viewModel::switchSemester,
                                                onArchiveSemester = viewModel::archiveSemester,
                                                onSaveSubject = { sub ->
                                                    viewModel.saveSubject(sub)
                                                    viewModel.triggerSilentLumaCollegeSync()
                                                },
                                                onDeleteSubject = viewModel::deleteSubject,
                                                onSaveLecture = { lec ->
                                                    viewModel.saveLecture(lec)
                                                    viewModel.triggerSilentLumaCollegeSync()
                                                },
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
                                                onConfirmImport = { payload, sem ->
                                                    viewModel.confirmCollegeImport(payload, sem)
                                                    viewModel.triggerSilentLumaCollegeSync()
                                                },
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
                }
            }

            if (showSemesterDialog) {
                SemesterManagerDialog(
                    semesters = state.semesters,
                    onDismiss = { showSemesterDialog = false },
                    onSaveSemester = { sem, makeActive ->
                        viewModel.saveSemester(sem, makeActive)
                        viewModel.triggerSilentLumaCollegeSync()
                    },
                    onSwitchSemester = { id ->
                        viewModel.switchSemester(id)
                        showSemesterDialog = false
                    },
                    onArchiveSemester = viewModel::archiveSemester
                )
            }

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
                    existingEvents = collegeOnlyState.events,
                    flashConfigs = flashConfigs,
                    onSaveFlashConfig = viewModel::saveFlashConfig,
                    onDeleteFlashConfig = viewModel::deleteFlashConfig,
                    onDismiss = { showEventEditor = false },
                    onSave = { evt, rems ->
                        viewModel.saveEvent(evt, rems)
                        viewModel.triggerSilentLumaCollegeSync()
                        showEventEditor = false
                    }
                )
            }

            if (showGlobalSearch) {
                CollegeQuickSearchDialog(
                    state = collegeOnlyState,
                    chapters = chapters,
                    questions = questions,
                    onDismiss = { showGlobalSearch = false },
                    onOpenSubject = { subId ->
                        showGlobalSearch = false
                        showAiImport = false
                        navigateToTab(CollegeNavTab.SUBJECTS)
                        openSubjectId = subId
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

/**
 * Colorful, spacious bottom navigation bar with battery-friendly one-shot animations:
 * - Each tab has its own semantic accent color.
 * - A tinted pill indicator smoothly slides & recolors on tap via a settled spring.
 * - Selected icon pops briefly (1.0 -> 1.12 -> settle).
 * - Static alert dots indicate low attendance (Home) or exam within 3 days (Exams) with ZERO idle looping.
 */
@Composable
private fun ColorfulCollegeBottomBar(
    activeTab: CollegeNavTab?,
    hasLowAttendance: Boolean,
    hasUrgentExam: Boolean,
    reducedMotion: Boolean,
    onSelectTab: (CollegeNavTab) -> Unit
) {
    val ext = LocalLumaColors.current
    val tabs = CollegeNavTab.entries
    val selectedIndex = activeTab?.ordinal ?: -1
    val pillColor by animateColorAsState(
        targetValue = activeTab?.accentColor(ext)?.copy(alpha = 0.16f) ?: Color.Transparent,
        animationSpec = if (reducedMotion) tween(0) else tween(200),
        label = "nav_pill_color"
    )

    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp,
        shadowElevation = 6.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            HorizontalDivider(thickness = 0.6.dp, color = ext.cardBorder)
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                val tabWidth = maxWidth / tabs.size
                if (selectedIndex >= 0) {
                    val pillOffset by animateDpAsState(
                        targetValue = tabWidth * selectedIndex,
                        animationSpec = if (reducedMotion) tween(0) else spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMedium
                        ),
                        label = "nav_pill_offset"
                    )
                    Box(
                        modifier = Modifier
                            .offset(x = pillOffset)
                            .width(tabWidth)
                            .padding(horizontal = 6.dp)
                            .height(54.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(pillColor)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    tabs.forEach { tab ->
                        val selected = activeTab == tab
                        val accent = tab.accentColor(ext)
                        val iconTint by animateColorAsState(
                            targetValue = if (selected) accent else accent.copy(alpha = 0.58f),
                            animationSpec = if (reducedMotion) tween(0) else tween(180),
                            label = "nav_icon_${tab.name}"
                        )
                        val labelColor by animateColorAsState(
                            targetValue = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                            animationSpec = if (reducedMotion) tween(0) else tween(180),
                            label = "nav_label_${tab.name}"
                        )
                        val iconScale by animateFloatAsState(
                            targetValue = if (selected) 1.12f else 1.0f,
                            animationSpec = if (reducedMotion) tween(0) else spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMediumLow
                            ),
                            label = "nav_scale_${tab.name}"
                        )
                        val showDot = (tab == CollegeNavTab.HOME && hasLowAttendance) ||
                            (tab == CollegeNavTab.EXAMS && hasUrgentExam)

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 54.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .clickable { onSelectTab(tab) }
                                .testTag("nav_tab_${tab.name.lowercase()}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                modifier = Modifier.padding(vertical = 6.dp)
                            ) {
                                Box(contentAlignment = Alignment.TopEnd) {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label,
                                        tint = iconTint,
                                        modifier = Modifier
                                            .size(22.dp)
                                            .graphicsLayer {
                                                scaleX = iconScale
                                                scaleY = iconScale
                                            }
                                    )
                                    if (showDot) {
                                        Box(
                                            modifier = Modifier
                                                .offset(x = 4.dp, y = (-2).dp)
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(ext.danger)
                                        )
                                    }
                                }
                                Text(
                                    text = tab.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = labelColor,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}


@Composable
private fun CollegeQuickSearchDialog(
    state: LumaUiState,
    chapters: List<io.github.impostor343.luma.data.db.SubjectChapterEntity>,
    questions: List<io.github.impostor343.luma.data.db.SubjectQuestionEntity>,
    onDismiss: () -> Unit,
    onOpenSubject: (String) -> Unit,
    onOpenEvent: (CalendarEventEntity) -> Unit
) {
    val ext = LocalLumaColors.current
    var query by remember { mutableStateOf("") }
    val q = query.trim().lowercase()

    val matchingSubjects = remember(q, state.activeSubjects) {
        if (q.isEmpty()) state.activeSubjects.take(6)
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
        if (q.isEmpty()) emptyList()
        else state.events.filter { it.title.lowercase().contains(q) || it.description.lowercase().contains(q) }.take(6)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .heightIn(max = 560.dp),
            shape = RoundedCornerShape(26.dp),
            color = ext.cardBg,
            border = BorderStroke(1.dp, ext.cardBorder)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Quick Search", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close search")
                    }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Subjects, chapters, Q-bank, exams…") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewOnFocus()
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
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
                            Text("Exams & Deadlines", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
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
                                text = "No matching college records found.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 12.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Colorful, spacious bottom navigation bar with battery-friendly one-shot animations:
 * - Each tab has its own semantic accent color.
 * - A tinted pill indicator smoothly slides & recolors on tap via a settled spring.
 * - Selected icon pops briefly (1.0 -> 1.12 -> settle).
 * - Static alert dots indicate low attendance (Home) or exam within 3 days (Exams) with ZERO idle looping.
 */
@Composable
private fun ColorfulCollegeBottomBar(
    activeTab: CollegeNavTab?,
    hasLowAttendance: Boolean,
    hasUrgentExam: Boolean,
    reducedMotion: Boolean,
    onSelectTab: (CollegeNavTab) -> Unit
) {
    val ext = LocalLumaColors.current
    val tabs = CollegeNavTab.entries
    val selectedIndex = activeTab?.ordinal ?: -1
    val pillColor by animateColorAsState(
        targetValue = activeTab?.accentColor(ext)?.copy(alpha = 0.16f) ?: Color.Transparent,
        animationSpec = if (reducedMotion) tween(0) else tween(200),
        label = "nav_pill_color"
    )

    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp,
        shadowElevation = 6.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            HorizontalDivider(thickness = 0.6.dp, color = ext.cardBorder)
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                val tabWidth = maxWidth / tabs.size
                if (selectedIndex >= 0) {
                    val pillOffset by animateDpAsState(
                        targetValue = tabWidth * selectedIndex,
                        animationSpec = if (reducedMotion) tween(0) else spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMedium
                        ),
                        label = "nav_pill_offset"
                    )
                    Box(
                        modifier = Modifier
                            .offset(x = pillOffset)
                            .width(tabWidth)
                            .padding(horizontal = 6.dp)
                            .height(54.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(pillColor)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    tabs.forEach { tab ->
                        val selected = activeTab == tab
                        val accent = tab.accentColor(ext)
                        val iconTint by animateColorAsState(
                            targetValue = if (selected) accent else accent.copy(alpha = 0.58f),
                            animationSpec = if (reducedMotion) tween(0) else tween(180),
                            label = "nav_icon_${tab.name}"
                        )
                        val labelColor by animateColorAsState(
                            targetValue = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                            animationSpec = if (reducedMotion) tween(0) else tween(180),
                            label = "nav_label_${tab.name}"
                        )
                        val iconScale by animateFloatAsState(
                            targetValue = if (selected) 1.12f else 1.0f,
                            animationSpec = if (reducedMotion) tween(0) else spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMediumLow
                            ),
                            label = "nav_scale_${tab.name}"
                        )
                        val showDot = (tab == CollegeNavTab.HOME && hasLowAttendance) ||
                            (tab == CollegeNavTab.EXAMS && hasUrgentExam)

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 54.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .clickable { onSelectTab(tab) }
                                .testTag("nav_tab_${tab.name.lowercase()}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                modifier = Modifier.padding(vertical = 6.dp)
                            ) {
                                Box(contentAlignment = Alignment.TopEnd) {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label,
                                        tint = iconTint,
                                        modifier = Modifier
                                            .size(22.dp)
                                            .graphicsLayer {
                                                scaleX = iconScale
                                                scaleY = iconScale
                                            }
                                    )
                                    if (showDot) {
                                        Box(
                                            modifier = Modifier
                                                .offset(x = 4.dp, y = (-2).dp)
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(ext.danger)
                                        )
                                    }
                                }
                                Text(
                                    text = tab.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = labelColor,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}


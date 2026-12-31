package io.github.impostor343.luma.ui.screens.college

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.impostor343.luma.data.db.PredictedPaperEntity
import io.github.impostor343.luma.data.db.SubjectChapterEntity
import io.github.impostor343.luma.data.db.SubjectEntity
import io.github.impostor343.luma.data.db.SubjectQuestionEntity
import io.github.impostor343.luma.domain.*
import io.github.impostor343.luma.ui.components.*
import io.github.impostor343.luma.ui.theme.LocalLumaColors
import io.github.impostor343.luma.ui.theme.MonoFontFamily
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val MidSemBlue = Color(0xFF1E64C8)
private val MidSemOrange = Color(0xFFD97706)
private val MidSemGreen = Color(0xFF15803D)

private fun slotAccentColor(subQuestion: String, targetMarks: Int): Color = when {
    subQuestion.equals("A", ignoreCase = true) || targetMarks <= 3 -> MidSemBlue
    subQuestion.equals("B", ignoreCase = true) || targetMarks in 4..5 -> MidSemOrange
    else -> MidSemGreen
}

private fun matchQualityBadge(slot: PredictedPaperSlot): String? = when (slot.matchQuality) {
    "EQUIV_4_5", "EQUIV_5_7" -> {
        val src = slot.sourceMarksValue
        if (src != null && src != slot.targetMarks) "${src}M→${slot.targetMarks}M" else "Equiv"
    }
    "FALLBACK" -> {
        val src = slot.sourceMarksValue
        if (src != null) "From ${src}M" else "Auto-fit"
    }
    "UNFILLED" -> "Needs Q"
    else -> null
}

private fun computeSelfCheckScore(result: PredictedPaperResult): Int {
    val slots = result.slots
    return when (result.format) {
        PaperFormatType.MID_SEM_CO -> {
            fun secBestTwo(sec: String): Int {
                val secSlots = slots.filter { it.sectionLabel.equals(sec, ignoreCase = true) }
                return secSlots.groupBy { it.questionNumber }
                    .values
                    .map { qSlots -> qSlots.filter { it.selfChecked }.sumOf { it.targetMarks } }
                    .sortedDescending()
                    .take(2)
                    .sum()
            }
            (secBestTwo("Section A") + secBestTwo("Section B")).coerceAtMost(result.maxScoreableMarks)
        }
        PaperFormatType.FINAL_GTU -> {
            var sum = 0
            slots.groupBy { it.questionNumber }.forEach { (_, qSlots) ->
                qSlots.groupBy { it.optionGroup }.forEach { (grp, gSlots) ->
                    if (grp.isBlank()) {
                        sum += gSlots.filter { it.selfChecked }.sumOf { it.targetMarks }
                    } else {
                        sum += gSlots.groupBy { it.optionBranch }
                            .values
                            .maxOfOrNull { bSlots -> bSlots.filter { it.selfChecked }.sumOf { it.targetMarks } }
                            ?: 0
                    }
                }
            }
            sum.coerceAtMost(result.maxScoreableMarks)
        }
        PaperFormatType.CUSTOM -> {
            slots.filter { it.selfChecked }.sumOf { it.targetMarks }.coerceAtMost(result.maxScoreableMarks)
        }
    }
}

private data class CoSlotTarget(
    val title: String,
    val current: String,
    val onPick: (String) -> Unit
)

private enum class PredictionGeneratorMode(val shortLabel: String) {
    MID_SEM_CO("Mid-Sem"),
    FINAL_GTU("GTU Final"),
    CUSTOM("Custom"),
    TOPIC_WISE("Topic-Wise"),
    BLUEPRINT("Blueprint")
}

/**
 * Full Paper Prediction tab body embedded seamlessly in SubjectStudyVaultScreen's LazyColumn.
 */
@Composable
fun SubjectPaperPredictionPanel(
    subject: SubjectEntity,
    chapters: List<SubjectChapterEntity>,
    questions: List<SubjectQuestionEntity>,
    savedPapers: List<PredictedPaperEntity>,
    onSavePredictedPaper: (PredictedPaperEntity) -> Unit,
    onDeletePredictedPaper: (String) -> Unit,
    onUpdateQuestion: (SubjectQuestionEntity) -> Unit,
    onJumpToQuestionBank: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val ext = LocalLumaColors.current
    val extrasStore = remember(context) { StudyVaultExtrasStore.getInstance(context) }
    val extrasSnapshot by extrasStore.state.collectAsState()
    val doneQuestionIds = remember(extrasSnapshot.questionChecks) {
        extrasSnapshot.questionChecks.filterValues { it.isDone }.keys
    }
    val allBlueprints = remember(extrasSnapshot.customBlueprints) {
        extrasSnapshot.customBlueprints + PaperPredictionEngine.builtInBlueprints()
    }
    val questionsById = remember(questions) { questions.associateBy { it.id } }
    val sortedChapters = remember(chapters) { chapters.sortedBy { it.chapterNumber } }

    var generatorMode by remember(subject.id) { mutableStateOf(PredictionGeneratorMode.MID_SEM_CO) }
    var selectedFormat by remember(subject.id) { mutableStateOf(PaperFormatType.MID_SEM_CO) }
    var priorityMode by remember(subject.id) { mutableStateOf(PriorityMixMode.HIGH_MIX) }
    var coPattern by remember(subject.id) { mutableStateOf(MidSemCoPattern()) }

    // Accuracy tuning options
    var showAccuracyOptions by remember(subject.id) { mutableStateOf(false) }
    var scoringOptions by remember(subject.id) { mutableStateOf(PredictionScoringOptions()) }

    // Topic-Wise controls
    var topicChapterIds by remember(subject.id) { mutableStateOf<Set<String>>(emptySet()) }
    var topicIncludeWhole by remember(subject.id) { mutableStateOf(true) }
    var topicTagFilter by remember(subject.id) { mutableStateOf("") }
    var topicTargetMarksText by remember(subject.id) { mutableStateOf("") } // blank = All matching
    var topicAddOrOptions by remember(subject.id) { mutableStateOf(false) }

    // Blueprint controls
    var selectedBlueprintId by remember(subject.id) {
        mutableStateOf(allBlueprints.firstOrNull()?.id ?: "builtin_gtu_70")
    }
    var editingBlueprint by remember { mutableStateOf<PaperBlueprint?>(null) }
    var showBlueprintDialog by remember { mutableStateOf(false) }

    // CO & Chapter syllabus scope (empty = Whole Syllabus)
    var selectedScopeChapterIds by remember(subject.id) { mutableStateOf<Set<String>>(emptySet()) }
    var selectedScopeCos by remember(subject.id) { mutableStateOf<Set<String>>(emptySet()) }
    val scopedQuestions = remember(questions, chapters, selectedScopeChapterIds, selectedScopeCos) {
        PaperPredictionEngine.filterQuestionsByScope(questions, chapters, selectedScopeChapterIds, selectedScopeCos)
    }

    // Custom marks inputs
    var customTargetMarksText by remember(subject.id) { mutableStateOf("30") }
    var showCustomBreakdown by remember(subject.id) { mutableStateOf(false) }
    var count3m by remember(subject.id) { mutableIntStateOf(0) }
    var count4m by remember(subject.id) { mutableIntStateOf(0) }
    var count5m by remember(subject.id) { mutableIntStateOf(0) }
    var count7m by remember(subject.id) { mutableIntStateOf(0) }

    var generationSeed by remember(subject.id) { mutableLongStateOf(System.currentTimeMillis()) }
    var activePaper by remember(subject.id) { mutableStateOf<PredictedPaperResult?>(null) }
    var loadedPaperId by remember(subject.id) { mutableStateOf<String?>(null) }
    var showAnswers by remember(subject.id) { mutableStateOf(false) }
    var showPdfExportDialog by remember(subject.id) { mutableStateOf(false) }

    var coPickerTarget by remember { mutableStateOf<CoSlotTarget?>(null) }
    var editingMarksQuestion by remember { mutableStateOf<SubjectQuestionEntity?>(null) }
    var editingMarksSlotId by remember { mutableStateOf<String?>(null) }

    fun generateFreshPaper(newSeed: Long = System.currentTimeMillis()) {
        generationSeed = newSeed
        loadedPaperId = null
        activePaper = when (generatorMode) {
            PredictionGeneratorMode.MID_SEM_CO -> {
                selectedFormat = PaperFormatType.MID_SEM_CO
                PaperPredictionEngine.generateMidSemPaper(
                    subjectName = subject.name,
                    questions = questions,
                    chapters = chapters,
                    coPattern = coPattern,
                    priorityMode = priorityMode,
                    seed = newSeed,
                    allowedChapterIds = selectedScopeChapterIds,
                    allowedCos = selectedScopeCos,
                    scoringOptions = scoringOptions,
                    doneQuestionIds = doneQuestionIds
                )
            }
            PredictionGeneratorMode.FINAL_GTU -> {
                selectedFormat = PaperFormatType.FINAL_GTU
                PaperPredictionEngine.generateGtuFinalPaper(
                    subjectName = subject.name,
                    questions = questions,
                    chapters = chapters,
                    priorityMode = priorityMode,
                    seed = newSeed,
                    allowedChapterIds = selectedScopeChapterIds,
                    allowedCos = selectedScopeCos,
                    scoringOptions = scoringOptions,
                    doneQuestionIds = doneQuestionIds
                )
            }
            PredictionGeneratorMode.CUSTOM -> {
                selectedFormat = PaperFormatType.CUSTOM
                val target = customTargetMarksText.toIntOrNull()?.coerceIn(3, 200) ?: 30
                val spec = if (showCustomBreakdown && (count3m + count4m + count5m + count7m) > 0) {
                    CustomPaperSpec(
                        targetMarks = target,
                        count3m = count3m,
                        count4m = count4m,
                        count5m = count5m,
                        count7m = count7m,
                        allowedChapterIds = selectedScopeChapterIds,
                        allowedCos = selectedScopeCos
                    )
                } else {
                    CustomPaperSpec(
                        targetMarks = target,
                        allowedChapterIds = selectedScopeChapterIds,
                        allowedCos = selectedScopeCos
                    )
                }
                PaperPredictionEngine.generateCustomMarksPaper(
                    subjectName = subject.name,
                    questions = questions,
                    chapters = chapters,
                    spec = spec,
                    priorityMode = priorityMode,
                    seed = newSeed,
                    allowedChapterIds = selectedScopeChapterIds,
                    allowedCos = selectedScopeCos,
                    scoringOptions = scoringOptions,
                    doneQuestionIds = doneQuestionIds
                )
            }
            PredictionGeneratorMode.TOPIC_WISE -> {
                selectedFormat = PaperFormatType.CUSTOM
                PaperPredictionEngine.generateTopicWisePaper(
                    subjectName = subject.name,
                    questions = questions,
                    chapters = chapters,
                    selectedChapterIds = topicChapterIds,
                    includeWholeSubject = topicIncludeWhole,
                    requiredTag = topicTagFilter,
                    targetTotalMarks = topicTargetMarksText.toIntOrNull(),
                    priorityMode = priorityMode,
                    addOrOptions = topicAddOrOptions,
                    seed = newSeed,
                    scoringOptions = scoringOptions,
                    doneQuestionIds = doneQuestionIds
                )
            }
            PredictionGeneratorMode.BLUEPRINT -> {
                selectedFormat = PaperFormatType.CUSTOM
                val bp = allBlueprints.firstOrNull { it.id == selectedBlueprintId }
                    ?: PaperPredictionEngine.builtInBlueprints().first()
                PaperPredictionEngine.generateBlueprintPaper(
                    subjectName = subject.name,
                    questions = questions,
                    chapters = chapters,
                    blueprint = bp,
                    priorityMode = priorityMode,
                    seed = newSeed,
                    scoringOptions = scoringOptions,
                    doneQuestionIds = doneQuestionIds
                )
            }
        }
    }

    // Auto-generate initial preview once when opening the tab with questions available
    LaunchedEffect(subject.id, questions.size) {
        if (activePaper == null && questions.isNotEmpty()) {
            generateFreshPaper(generationSeed)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // 1. Format & Priority Configuration Card
        LumaCard {
            Text(
                text = "EXAM PAPER PREDICTION",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Generate exam-ready predicted papers from ${subject.name}'s Question Bank (${questions.size} Qs). 4M↔5M and 5M↔7M are automatically treated as equivalent.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(PredictionGeneratorMode.entries, key = { it.name }) { mode ->
                    LumaFilterPill(
                        label = mode.shortLabel,
                        selected = generatorMode == mode,
                        onClick = {
                            generatorMode = mode
                            if (questions.isNotEmpty()) {
                                generateFreshPaper(System.currentTimeMillis())
                            }
                        }
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            Text(
                text = "Priority Selection Mix",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(PriorityMixMode.entries, key = { it.code }) { mode ->
                    LumaFilterPill(
                        label = mode.label,
                        selected = priorityMode == mode,
                        onClick = { priorityMode = mode }
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { showAccuracyOptions = !showAccuracyOptions }
                    .padding(vertical = 3.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Smart Accuracy Settings",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
                Icon(
                    imageVector = if (showAccuracyOptions) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
            if (showAccuracyOptions) {
                Spacer(Modifier.height(4.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        LumaFilterPill(
                            label = "Balance Units",
                            selected = scoringOptions.balanceChapters,
                            onClick = { scoringOptions = scoringOptions.copy(balanceChapters = !scoringOptions.balanceChapters) }
                        )
                    }
                    item {
                        LumaFilterPill(
                            label = "PYQ/IMP Boost",
                            selected = scoringOptions.boostPastPaperTags,
                            onClick = { scoringOptions = scoringOptions.copy(boostPastPaperTags = !scoringOptions.boostPastPaperTags) }
                        )
                    }
                    item {
                        LumaFilterPill(
                            label = "Avoid Repeats",
                            selected = scoringOptions.avoidSimilarWording,
                            onClick = { scoringOptions = scoringOptions.copy(avoidSimilarWording = !scoringOptions.avoidSimilarWording) }
                        )
                    }
                    item {
                        LumaFilterPill(
                            label = "4↔5 & 5↔7M",
                            selected = scoringOptions.allowMarksEquivalence,
                            onClick = { scoringOptions = scoringOptions.copy(allowMarksEquivalence = !scoringOptions.allowMarksEquivalence) }
                        )
                    }
                    item {
                        LumaFilterPill(
                            label = "Skip Done (${doneQuestionIds.size})",
                            selected = scoringOptions.preferUnmastered,
                            onClick = { scoringOptions = scoringOptions.copy(preferUnmastered = !scoringOptions.preferUnmastered) }
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Syllabus Scope (CO / Chapter)",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (selectedScopeChapterIds.isEmpty() && selectedScopeCos.isEmpty()) {
                        "All • ${questions.size} Qs"
                    } else {
                        "${scopedQuestions.size} matching Qs"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item(key = "scope_all") {
                    LumaFilterPill(
                        label = "All Syllabus",
                        selected = selectedScopeChapterIds.isEmpty() && selectedScopeCos.isEmpty(),
                        onClick = {
                            selectedScopeChapterIds = emptySet()
                            selectedScopeCos = emptySet()
                        }
                    )
                }
                items(listOf("CO1", "CO2", "CO3", "CO4", "CO5"), key = { "scope_co_$it" }) { co ->
                    val selected = co in selectedScopeCos
                    LumaFilterPill(
                        label = co,
                        selected = selected,
                        onClick = {
                            selectedScopeCos = if (selected) selectedScopeCos - co else selectedScopeCos + co
                        }
                    )
                }
                items(sortedChapters, key = { "scope_ch_${it.id}" }) { ch ->
                    val selected = ch.id in selectedScopeChapterIds
                    LumaFilterPill(
                        label = "Ch ${ch.chapterNumber}",
                        selected = selected,
                        onClick = {
                            selectedScopeChapterIds = if (selected) selectedScopeChapterIds - ch.id else selectedScopeChapterIds + ch.id
                        }
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            LumaDivider()
            Spacer(Modifier.height(10.dp))

            // Mode-specific builder controls
            when (generatorMode) {
                PredictionGeneratorMode.MID_SEM_CO -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Section-Wise CO Pattern (60 / 90 Marks)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "CO is fixed by sub-question letter (A/B/C) across Q-1, Q-2 & Q-3. Tap any CO to change.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(onClick = { coPattern = MidSemCoPattern() }) {
                            Text("Reset", softWrap = false)
                        }
                    }
                    Spacer(Modifier.height(8.dp))

                    CoSectionMatrixRow(
                        sectionTitle = "Section A (Any 2 of 3 • 30M)",
                        coA = coPattern.coX1,
                        coB = coPattern.coY1,
                        coC = coPattern.coZ1,
                        onPickA = {
                            coPickerTarget = CoSlotTarget("Section A — (A) 3 Marks (COx1)", coPattern.coX1) { picked ->
                                coPattern = coPattern.copy(coX1 = picked)
                            }
                        },
                        onPickB = {
                            coPickerTarget = CoSlotTarget("Section A — (B) 5 Marks (COy1)", coPattern.coY1) { picked ->
                                coPattern = coPattern.copy(coY1 = picked)
                            }
                        },
                        onPickC = {
                            coPickerTarget = CoSlotTarget("Section A — (C) 7 Marks (COz1)", coPattern.coZ1) { picked ->
                                coPattern = coPattern.copy(coZ1 = picked)
                            }
                        }
                    )
                    Spacer(Modifier.height(8.dp))
                    CoSectionMatrixRow(
                        sectionTitle = "Section B (Any 2 of 3 • 30M)",
                        coA = coPattern.coX2,
                        coB = coPattern.coY2,
                        coC = coPattern.coZ2,
                        onPickA = {
                            coPickerTarget = CoSlotTarget("Section B — (A) 3 Marks (COx2)", coPattern.coX2) { picked ->
                                coPattern = coPattern.copy(coX2 = picked)
                            }
                        },
                        onPickB = {
                            coPickerTarget = CoSlotTarget("Section B — (B) 5 Marks (COy2)", coPattern.coY2) { picked ->
                                coPattern = coPattern.copy(coY2 = picked)
                            }
                        },
                        onPickC = {
                            coPickerTarget = CoSlotTarget("Section B — (C) 7 Marks (COz2)", coPattern.coZ2) { picked ->
                                coPattern = coPattern.copy(coZ2 = picked)
                            }
                        }
                    )
                }

                PredictionGeneratorMode.FINAL_GTU -> {
                    Surface(
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.22f))
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Official GTU Final Exam Pattern (70 / 119 Marks)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "• Q-1 (Compulsory, no OR): A(3M), B(4M), C(7M) = 14M\n" +
                                    "• Q-2 (OR only for C): A(3M), B(4M), C(7M) OR C(7M) = 14M\n" +
                                    "• Q-3, Q-4, Q-5 (Whole question OR): Option 1 OR Option 2, each A(3M), B(4M), C(7M)\n" +
                                    "• No CO mapping — smart priority mix across entire subject (4M↔5M & 5M↔7M equivalent).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                PredictionGeneratorMode.CUSTOM -> {
                    Text(
                        text = "Custom Target Marks",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = customTargetMarksText,
                            onValueChange = { raw ->
                                customTargetMarksText = raw.filter { it.isDigit() }.take(3)
                            },
                            label = { Text("Total Marks") },
                            placeholder = { Text("e.g., 50") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.width(130.dp)
                        )
                        LazyRow(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(listOf(20, 30, 40, 50, 60, 70, 100), key = { "preset_$it" }) { preset ->
                                LumaFilterPill(
                                    label = "${preset}M",
                                    selected = !showCustomBreakdown && customTargetMarksText == preset.toString(),
                                    onClick = {
                                        showCustomBreakdown = false
                                        customTargetMarksText = preset.toString()
                                    }
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { showCustomBreakdown = !showCustomBreakdown }
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (showCustomBreakdown) "Exact 3M / 4M / 5M / 7M counts (active)" else "Customize exact 3M / 4M / 5M / 7M counts (optional)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                        Icon(
                            imageVector = if (showCustomBreakdown) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (showCustomBreakdown) {
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            MarksCountStepper("3M", count3m, { count3m = it }, MidSemBlue, Modifier.weight(1f))
                            MarksCountStepper("4M", count4m, { count4m = it }, MidSemOrange, Modifier.weight(1f))
                            MarksCountStepper("5M", count5m, { count5m = it }, MidSemOrange, Modifier.weight(1f))
                            MarksCountStepper("7M", count7m, { count7m = it }, MidSemGreen, Modifier.weight(1f))
                        }
                        val explicitSum = count3m * 3 + count4m * 4 + count5m * 5 + count7m * 7
                        if (explicitSum > 0) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Custom breakdown total: $explicitSum Marks",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                PredictionGeneratorMode.TOPIC_WISE -> {
                    Text(
                        text = "Topic-Wise Question Paper",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Pick topics/chapters to build a grouped paper. Leave Target Marks blank to include every matching question.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            LumaFilterPill(
                                label = "All Topics",
                                selected = topicChapterIds.isEmpty(),
                                onClick = { topicChapterIds = emptySet() }
                            )
                        }
                        item {
                            LumaFilterPill(
                                label = "Whole Subject",
                                selected = topicIncludeWhole,
                                onClick = { topicIncludeWhole = !topicIncludeWhole }
                            )
                        }
                        items(sortedChapters, key = { "tw_ch_${it.id}" }) { ch ->
                            val sel = ch.id in topicChapterIds
                            LumaFilterPill(
                                label = "Ch ${ch.chapterNumber}",
                                selected = sel,
                                onClick = {
                                    topicChapterIds = if (sel) topicChapterIds - ch.id else topicChapterIds + ch.id
                                }
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = topicTargetMarksText,
                            onValueChange = { topicTargetMarksText = it.filter { c -> c.isDigit() }.take(3) },
                            label = { Text("Marks (blank=All)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = topicTagFilter,
                            onValueChange = { topicTagFilter = it },
                            label = { Text("Tag (e.g. PYQ)") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            LumaFilterPill(label = "All Matching", selected = topicTargetMarksText.isBlank(), onClick = { topicTargetMarksText = "" })
                        }
                        items(listOf(15, 20, 30, 50, 70)) { preset ->
                            LumaFilterPill(
                                label = "${preset}M",
                                selected = topicTargetMarksText == preset.toString(),
                                onClick = { topicTargetMarksText = preset.toString() }
                            )
                        }
                        item {
                            LumaFilterPill(
                                label = if (topicAddOrOptions) "OR Options: ON" else "OR Options: OFF",
                                selected = topicAddOrOptions,
                                onClick = { topicAddOrOptions = !topicAddOrOptions }
                            )
                        }
                    }
                }

                PredictionGeneratorMode.BLUEPRINT -> {
                    val activeBp = allBlueprints.firstOrNull { it.id == selectedBlueprintId }
                        ?: PaperPredictionEngine.builtInBlueprints().first()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Custom Paper Blueprints",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Build your own sections, marks/Q, OR pairs, CO, chapter & priority rules.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        FilledTonalButton(
                            onClick = {
                                editingBlueprint = null
                                showBlueprintDialog = true
                            },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("New", maxLines = 1, softWrap = false)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(allBlueprints, key = { it.id }) { bp ->
                            LumaFilterPill(
                                label = if (bp.isBuiltIn) bp.name else "★ ${bp.name}",
                                selected = bp.id == activeBp.id,
                                onClick = { selectedBlueprintId = bp.id }
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        color = ext.cardSoftBg,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, ext.cardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "${activeBp.name} • ${activeBp.totalScoreableMarks}M Scoreable / ${activeBp.totalPrintedMarks}M Printed • ${activeBp.durationMinutes} min",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            activeBp.sections.forEach { sec ->
                                val orTxt = if (sec.hasOrChoice) " +OR" else ""
                                val coTxt = if (sec.requiredCo.isNotBlank()) " • ${sec.requiredCo}" else ""
                                Text(
                                    text = "• ${sec.title}: ${sec.safeAttempt}/${sec.safeTotal} × ${sec.safeMarks}M$orTxt$coTxt",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                TextButton(
                                    onClick = {
                                        editingBlueprint = activeBp
                                        showBlueprintDialog = true
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                ) {
                                    Text(if (activeBp.isBuiltIn) "Duplicate & Customize" else "Edit")
                                }
                                if (!activeBp.isBuiltIn) {
                                    TextButton(
                                        onClick = {
                                            extrasStore.deleteBlueprint(activeBp.id)
                                            selectedBlueprintId = PaperPredictionEngine.builtInBlueprints().first().id
                                            onShowMessage("Deleted blueprint.")
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                    ) {
                                        Text("Delete", color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        if (questions.isEmpty()) {
                            onShowMessage("Add or AI-import questions in Q-Bank first.")
                        } else {
                            generateFreshPaper(System.currentTimeMillis())
                        }
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 11.dp)
                ) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (activePaper == null) "Generate Paper" else "Shuffle Paper",
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
                FilledTonalButton(
                    enabled = activePaper != null,
                    onClick = {
                        val paper = activePaper ?: return@FilledTonalButton
                        val entity = PaperPredictionEngine.toEntity(
                            subjectId = subject.id,
                            result = paper,
                            existingId = loadedPaperId,
                            semesterId = subject.semesterId
                        )
                        loadedPaperId = entity.id
                        onSavePredictedPaper(entity)
                    },
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 11.dp)
                ) {
                    Icon(Icons.Rounded.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Save", fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                }
                OutlinedButton(
                    enabled = activePaper != null,
                    onClick = { showPdfExportDialog = true },
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 11.dp)
                ) {
                    Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("PDF", fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                }
            }
        }

        // 2. Saved Predicted Papers Strip
        if (savedPapers.isNotEmpty()) {
            LumaCard(contentPadding = PaddingValues(12.dp)) {
                Text(
                    text = "SAVED PREDICTED PAPERS (${savedPapers.size})",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(savedPapers, key = { it.id }) { saved ->
                        val isLoaded = loadedPaperId == saved.id
                        val fmt = PaperFormatType.fromCode(saved.paperType)
                        val dateLabel = remember(saved.updatedAt) {
                            SimpleDateFormat("d MMM", Locale.US).format(Date(saved.updatedAt))
                        }
                        Surface(
                            color = if (isLoaded) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else ext.cardSoftBg,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(
                                1.dp,
                                if (isLoaded) MaterialTheme.colorScheme.primary else ext.cardBorder
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    val decodedSlots = PaperPredictionEngine.decodeSlots(saved.slotsJson)
                                    val env = PaperPredictionEngine.decodeMetadataEnvelope(saved.coMappingJson)
                                    val decodedCo = env.coPattern
                                    selectedFormat = fmt
                                    generatorMode = when {
                                        env.isTopicWise -> PredictionGeneratorMode.TOPIC_WISE
                                        env.isBlueprint -> PredictionGeneratorMode.BLUEPRINT
                                        fmt == PaperFormatType.MID_SEM_CO -> PredictionGeneratorMode.MID_SEM_CO
                                        fmt == PaperFormatType.FINAL_GTU -> PredictionGeneratorMode.FINAL_GTU
                                        else -> PredictionGeneratorMode.CUSTOM
                                    }
                                    priorityMode = PriorityMixMode.fromCode(saved.priorityMode)
                                    if (decodedCo != null) coPattern = decodedCo
                                    loadedPaperId = saved.id
                                    activePaper = PredictedPaperResult(
                                        format = fmt,
                                        title = saved.title,
                                        totalPrintedMarks = saved.totalPrintedMarks,
                                        maxScoreableMarks = saved.maxScoreableMarks,
                                        priorityMode = PriorityMixMode.fromCode(saved.priorityMode),
                                        coPattern = decodedCo,
                                        slots = decodedSlots,
                                        highCount = decodedSlots.count { it.questionId != null && it.priority.equals("High", true) },
                                        mediumCount = decodedSlots.count { it.questionId != null && it.priority.equals("Medium", true) },
                                        lowCount = decodedSlots.count { it.questionId != null && it.priority.equals("Low", true) },
                                        unfilledCount = decodedSlots.count { it.questionId == null },
                                        isTopicWise = env.isTopicWise,
                                        isBlueprint = env.isBlueprint,
                                        blueprintId = env.blueprintId,
                                        blueprintName = env.blueprintName,
                                        durationMinutes = env.durationMinutes,
                                        instructions = env.instructions
                                    )
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Column {
                                    Text(
                                        text = "${fmt.shortLabel} • ${saved.maxScoreableMarks}M",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = "Printed ${saved.totalPrintedMarks}M • $dateLabel",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        if (loadedPaperId == saved.id) loadedPaperId = null
                                        onDeletePredictedPaper(saved.id)
                                    },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.DeleteOutline,
                                        contentDescription = "Delete saved paper",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. Empty Q-Bank prompt or Generated Paper Display
        if (questions.isEmpty() && activePaper == null) {
            LumaEmptyState(
                title = "Question Bank is empty",
                subtitle = "Import questions with AI Import or add questions in the Q-Bank tab to predict Mid-Sem (CO), Final GTU (70M), or Custom Marks papers.",
                actionLabel = "Go to Q-Bank",
                onAction = onJumpToQuestionBank,
                icon = Icons.Rounded.Quiz
            )
        }

        activePaper?.let { paper ->
            val projectedSelfCheck = remember(paper) { computeSelfCheckScore(paper) }

            // Summary & Controls Card
            LumaCard(contentPadding = PaddingValues(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = paper.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "To Score: ${paper.maxScoreableMarks} Marks • Printed Total: ${paper.totalPrintedMarks} Marks",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {
                                val text = formatPaperForClipboard(subject.name, paper, showAnswers)
                                copyTextToClipboard(context, "${subject.name} ${paper.title}", text)
                                onShowMessage("Copied full paper to clipboard.")
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                Icons.Rounded.ContentCopy,
                                contentDescription = "Copy entire paper",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        IconButton(
                            onClick = { showPdfExportDialog = true },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                Icons.Rounded.PictureAsPdf,
                                contentDescription = "Export PDF",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        LumaFilterPill(
                            label = if (showAnswers) "Hide Ans" else "Show Ans",
                            selected = showAnswers,
                            onClick = { showAnswers = !showAnswers }
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item { LumaPillBadge(label = "High: ${paper.highCount}", color = ext.danger) }
                    item { LumaPillBadge(label = "Med: ${paper.mediumCount}", color = ext.warning) }
                    item { LumaPillBadge(label = "Low: ${paper.lowCount}", color = ext.success) }
                    item {
                        LumaPillBadge(
                            label = "Self-Check: $projectedSelfCheck / ${paper.maxScoreableMarks}",
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                if (paper.warnings.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        color = ext.warning.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            paper.warnings.forEach { warn ->
                                Text(
                                    text = "• $warn",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }

            // Helper callbacks for slot actions
            val onSwapSlot: (PredictedPaperSlot) -> Unit = { slot ->
                val updatedSlots = PaperPredictionEngine.swapSlotQuestion(
                    slots = paper.slots,
                    slotId = slot.id,
                    questions = questions,
                    chapters = chapters,
                    enforceCo = paper.format == PaperFormatType.MID_SEM_CO,
                    seed = System.currentTimeMillis(),
                    allowedChapterIds = selectedScopeChapterIds,
                    allowedCos = selectedScopeCos
                )
                activePaper = paper.copy(
                    slots = updatedSlots,
                    highCount = updatedSlots.count { it.questionId != null && it.priority.equals("High", true) },
                    mediumCount = updatedSlots.count { it.questionId != null && it.priority.equals("Medium", true) },
                    lowCount = updatedSlots.count { it.questionId != null && it.priority.equals("Low", true) },
                    unfilledCount = updatedSlots.count { it.questionId == null }
                )
            }

            val onToggleSelfCheck: (PredictedPaperSlot) -> Unit = { slot ->
                activePaper = paper.copy(
                    slots = paper.slots.map { s ->
                        if (s.id == slot.id) s.copy(selfChecked = !s.selfChecked) else s
                    }
                )
            }

            val onEditSlotMarks: (PredictedPaperSlot) -> Unit = { slot ->
                val linked = slot.questionId?.let { questionsById[it] }
                if (linked != null) {
                    editingMarksQuestion = linked
                    editingMarksSlotId = slot.id
                } else {
                    onShowMessage("Question is no longer in Q-Bank. Tap Swap to pick another.")
                }
            }

            val onCopySlot: (PredictedPaperSlot) -> Unit = { slot ->
                val text = formatSlotForClipboard(slot, includeAnswer = showAnswers || slot.answerText.isNotBlank())
                copyTextToClipboard(context, "Question", text)
                onShowMessage("Question copied to clipboard.")
            }

            // Structured Paper Rendering by Format
            when (paper.format) {
                PaperFormatType.MID_SEM_CO -> {
                    listOf("Section A", "Section B").forEach { secName ->
                        val secSlots = paper.slots.filter { it.sectionLabel.equals(secName, ignoreCase = true) }
                        if (secSlots.isNotEmpty()) {
                            Surface(
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = secName.uppercase(Locale.US),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = "Solve ANY 2 of 3 • 30 Marks",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }

                            secSlots.groupBy { it.questionNumber }.toSortedMap().forEach { (qNum, qSlots) ->
                                LumaCard(contentPadding = PaddingValues(14.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Q-$qNum",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.ExtraBold
                                        )
                                        LumaPillBadge(
                                            label = "[${qSlots.sumOf { it.targetMarks }} Marks]",
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    qSlots.forEachIndexed { idx, slot ->
                                        if (idx > 0) {
                                            Spacer(Modifier.height(8.dp))
                                            LumaDivider()
                                            Spacer(Modifier.height(8.dp))
                                        }
                                        PredictedSlotRow(
                                            slot = slot,
                                            showCo = true,
                                            showAnswer = showAnswers,
                                            onCopy = { onCopySlot(slot) },
                                            onSwap = { onSwapSlot(slot) },
                                            onEditMarks = { onEditSlotMarks(slot) },
                                            onToggleSelfCheck = { onToggleSelfCheck(slot) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                PaperFormatType.FINAL_GTU -> {
                    paper.slots.groupBy { it.questionNumber }.toSortedMap().forEach { (qNum, qSlots) ->
                        val headerSub = when (qNum) {
                            1 -> "Compulsory • No Option • 14M"
                            2 -> "Option ONLY for (C) • 14M"
                            else -> "Whole Question OR • Attempt Option 1 or 2 • 14M"
                        }
                        LumaCard(contentPadding = PaddingValues(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Question $qNum",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                    Text(
                                        text = headerSub,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                LumaPillBadge(label = "14M", color = MaterialTheme.colorScheme.primary)
                            }
                            Spacer(Modifier.height(8.dp))

                            if (qNum == 1) {
                                qSlots.forEachIndexed { idx, slot ->
                                    if (idx > 0) {
                                        Spacer(Modifier.height(8.dp))
                                        LumaDivider()
                                        Spacer(Modifier.height(8.dp))
                                    }
                                    PredictedSlotRow(
                                        slot = slot,
                                        showCo = true,
                                        showAnswer = showAnswers,
                                        onCopy = { onCopySlot(slot) },
                                        onSwap = { onSwapSlot(slot) },
                                        onEditMarks = { onEditSlotMarks(slot) },
                                        onToggleSelfCheck = { onToggleSelfCheck(slot) }
                                    )
                                }
                            } else if (qNum == 2) {
                                val compulsory = qSlots.filter { it.optionGroup.isBlank() }
                                val cOpt1 = qSlots.filter { it.optionGroup == "Q2_C" && it.optionBranch == 1 }
                                val cOpt2 = qSlots.filter { it.optionGroup == "Q2_C" && it.optionBranch == 2 }
                                compulsory.forEachIndexed { idx, slot ->
                                    if (idx > 0) {
                                        Spacer(Modifier.height(8.dp))
                                        LumaDivider()
                                        Spacer(Modifier.height(8.dp))
                                    }
                                    PredictedSlotRow(
                                        slot = slot,
                                        showCo = true,
                                        showAnswer = showAnswers,
                                        onCopy = { onCopySlot(slot) },
                                        onSwap = { onSwapSlot(slot) },
                                        onEditMarks = { onEditSlotMarks(slot) },
                                        onToggleSelfCheck = { onToggleSelfCheck(slot) }
                                    )
                                }
                                cOpt1.forEach { slot ->
                                    Spacer(Modifier.height(8.dp))
                                    LumaDivider()
                                    Spacer(Modifier.height(8.dp))
                                    PredictedSlotRow(
                                        slot = slot,
                                        showCo = true,
                                        showAnswer = showAnswers,
                                        onCopy = { onCopySlot(slot) },
                                        onSwap = { onSwapSlot(slot) },
                                        onEditMarks = { onEditSlotMarks(slot) },
                                        onToggleSelfCheck = { onToggleSelfCheck(slot) }
                                    )
                                }
                                if (cOpt2.isNotEmpty()) {
                                    OrDividerBadge("OR — ATTEMPT ANY ONE (C)")
                                    cOpt2.forEach { slot ->
                                        PredictedSlotRow(
                                            slot = slot,
                                            showCo = true,
                                            showAnswer = showAnswers,
                                            onCopy = { onCopySlot(slot) },
                                            onSwap = { onSwapSlot(slot) },
                                            onEditMarks = { onEditSlotMarks(slot) },
                                            onToggleSelfCheck = { onToggleSelfCheck(slot) }
                                        )
                                    }
                                }
                            } else {
                                // Q-3, Q-4, Q-5: Whole Question Option 1 OR Option 2
                                val opt1 = qSlots.filter { it.optionBranch == 1 }
                                val opt2 = qSlots.filter { it.optionBranch == 2 }
                                Text(
                                    text = "OPTION 1",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(6.dp))
                                opt1.forEachIndexed { idx, slot ->
                                    if (idx > 0) {
                                        Spacer(Modifier.height(8.dp))
                                        LumaDivider()
                                        Spacer(Modifier.height(8.dp))
                                    }
                                    PredictedSlotRow(
                                        slot = slot,
                                        showCo = true,
                                        showAnswer = showAnswers,
                                        onCopy = { onCopySlot(slot) },
                                        onSwap = { onSwapSlot(slot) },
                                        onEditMarks = { onEditSlotMarks(slot) },
                                        onToggleSelfCheck = { onToggleSelfCheck(slot) }
                                    )
                                }
                                if (opt2.isNotEmpty()) {
                                    OrDividerBadge("OR — Q-$qNum OPTION 2")
                                    opt2.forEachIndexed { idx, slot ->
                                        if (idx > 0) {
                                            Spacer(Modifier.height(8.dp))
                                            LumaDivider()
                                            Spacer(Modifier.height(8.dp))
                                        }
                                        PredictedSlotRow(
                                            slot = slot,
                                            showCo = true,
                                            showAnswer = showAnswers,
                                            onCopy = { onCopySlot(slot) },
                                            onSwap = { onSwapSlot(slot) },
                                            onEditMarks = { onEditSlotMarks(slot) },
                                            onToggleSelfCheck = { onToggleSelfCheck(slot) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                PaperFormatType.CUSTOM -> {
                    paper.slots.groupBy { it.sectionLabel }.forEach { (partTitle, partSlots) ->
                        val secInst = partSlots.firstOrNull { it.sectionInstruction.isNotBlank() }?.sectionInstruction.orEmpty()
                        val secMarks = partSlots.filter { it.optionBranch == 1 }.sumOf { it.targetMarks }
                        LumaCard(contentPadding = PaddingValues(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = partTitle.ifBlank { "Custom Questions" },
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    if (secInst.isNotBlank()) {
                                        Text(
                                            text = secInst,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                                LumaPillBadge(
                                    label = "$secMarks Marks",
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            partSlots.groupBy { it.questionNumber }.toSortedMap().entries.forEachIndexed { grpIdx, (_, qSlots) ->
                                if (grpIdx > 0) {
                                    Spacer(Modifier.height(8.dp))
                                    LumaDivider()
                                    Spacer(Modifier.height(8.dp))
                                }
                                val branch1 = qSlots.filter { it.optionBranch == 1 }
                                val branch2 = qSlots.filter { it.optionBranch == 2 }
                                branch1.forEach { slot ->
                                    PredictedSlotRow(
                                        slot = slot,
                                        showCo = true,
                                        showAnswer = showAnswers,
                                        onCopy = { onCopySlot(slot) },
                                        onSwap = { onSwapSlot(slot) },
                                        onEditMarks = { onEditSlotMarks(slot) },
                                        onToggleSelfCheck = { onToggleSelfCheck(slot) }
                                    )
                                }
                                if (branch2.isNotEmpty()) {
                                    OrDividerBadge("OR")
                                    branch2.forEach { slot ->
                                        PredictedSlotRow(
                                            slot = slot,
                                            showCo = true,
                                            showAnswer = showAnswers,
                                            onCopy = { onCopySlot(slot) },
                                            onSwap = { onSwapSlot(slot) },
                                            onEditMarks = { onEditSlotMarks(slot) },
                                            onToggleSelfCheck = { onToggleSelfCheck(slot) }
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

    if (showBlueprintDialog) {
        PaperBlueprintBuilderDialog(
            initial = editingBlueprint,
            chapters = sortedChapters,
            onDismiss = { showBlueprintDialog = false },
            onSave = { savedBp ->
                extrasStore.upsertBlueprint(savedBp)
                selectedBlueprintId = savedBp.id
                generatorMode = PredictionGeneratorMode.BLUEPRINT
                showBlueprintDialog = false
                onShowMessage("Saved blueprint \"${savedBp.name}\".")
                if (questions.isNotEmpty()) {
                    generateFreshPaper(System.currentTimeMillis())
                }
            }
        )
    }

    // CO Picker Dialog for Mid-Sem Section-Wise Pattern
    coPickerTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { coPickerTarget = null },
            shape = RoundedCornerShape(24.dp),
            containerColor = ext.cardBg,
            title = { Text(target.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Pick the Course Outcome mapped to this sub-question letter across Q-1, Q-2, and Q-3.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PaperPredictionEngine.CO_OPTIONS.take(3).forEach { opt ->
                            val isSel = (opt == "ANY" && target.current.isBlank()) || target.current.equals(opt, true)
                            LumaFilterPill(
                                label = opt,
                                selected = isSel,
                                onClick = {
                                    target.onPick(if (opt == "ANY") "" else opt)
                                    coPickerTarget = null
                                }
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PaperPredictionEngine.CO_OPTIONS.drop(3).forEach { opt ->
                            val isSel = target.current.equals(opt, true)
                            LumaFilterPill(
                                label = opt,
                                selected = isSel,
                                onClick = {
                                    target.onPick(opt)
                                    coPickerTarget = null
                                }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { coPickerTarget = null }) { Text("Close") }
            }
        )
    }

    // Quick Edit Question Marks, Chapter & CO Dialog (persists straight to Question Bank + updates active slot!)
    editingMarksQuestion?.let { q ->
        var marksDraft by remember(q.id) { mutableStateOf(q.marks) }
        var coDraft by remember(q.id) { mutableStateOf(PaperPredictionEngine.normalizeCo(q.co)) }
        var chapterIdDraft by remember(q.id) { mutableStateOf(q.chapterId) }
        val chaptersByIdLocal = remember(chapters) { chapters.associateBy { it.id } }
        AlertDialog(
            onDismissRequest = {
                editingMarksQuestion = null
                editingMarksSlotId = null
            },
            shape = RoundedCornerShape(24.dp),
            containerColor = ext.cardBg,
            title = { Text("Edit Marks, Chapter & CO", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = q.question,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val parsed = PaperPredictionEngine.parseMarksInt(marksDraft)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PaperPredictionEngine.STANDARD_MARKS_OPTIONS.forEach { m ->
                            LumaFilterPill(
                                label = "${m}M",
                                selected = parsed == m,
                                onClick = { marksDraft = PaperPredictionEngine.formatMarksBadge(m) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = marksDraft,
                        onValueChange = { marksDraft = it.take(16) },
                        label = { Text("Custom Marks") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Chapter Mapping", style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            LumaFilterPill(
                                label = "Whole Subject",
                                selected = chapterIdDraft == null,
                                onClick = { chapterIdDraft = null }
                            )
                        }
                        items(sortedChapters, key = { "edit_ch_${it.id}" }) { ch ->
                            LumaFilterPill(
                                label = "Ch ${ch.chapterNumber}",
                                selected = chapterIdDraft == ch.id,
                                onClick = { chapterIdDraft = ch.id }
                            )
                        }
                    }
                    Text("Course Outcome (CO)", style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            LumaFilterPill(label = "Auto", selected = coDraft.isBlank(), onClick = { coDraft = "" })
                        }
                        items(listOf("CO1", "CO2", "CO3", "CO4", "CO5")) { opt ->
                            LumaFilterPill(
                                label = opt,
                                selected = coDraft.equals(opt, true),
                                onClick = { coDraft = opt }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cleanedMarks = marksDraft.trim().let { raw ->
                            if (raw.all { it.isDigit() } && raw.isNotBlank()) "$raw Marks" else raw
                        }
                        val updatedQ = q.copy(
                            marks = cleanedMarks,
                            chapterId = chapterIdDraft,
                            co = PaperPredictionEngine.normalizeCo(coDraft),
                            updatedAt = System.currentTimeMillis()
                        )
                        onUpdateQuestion(updatedQ)
                        val newChapLabel = updatedQ.chapterId?.let { chaptersByIdLocal[it] }
                            ?.let { "Ch ${it.chapterNumber}: ${it.title}" } ?: "Whole Subject"
                        val resolvedCo = PaperPredictionEngine.resolveQuestionCo(updatedQ, chaptersByIdLocal)
                        // Reflect immediately on the currently displayed paper slot
                        val slotId = editingMarksSlotId
                        if (slotId != null) {
                            activePaper = activePaper?.let { cur ->
                                cur.copy(
                                    slots = cur.slots.map { s ->
                                        if (s.questionId != updatedQ.id) s
                                        else {
                                            val newVal = PaperPredictionEngine.parseMarksInt(updatedQ.marks)
                                            val (_, qual) = PaperPredictionEngine.evaluateMarksMatch(s.targetMarks, newVal)
                                            s.copy(
                                                sourceMarksText = updatedQ.marks,
                                                sourceMarksValue = newVal,
                                                chapterId = updatedQ.chapterId,
                                                chapterLabel = newChapLabel,
                                                co = updatedQ.co.ifBlank { resolvedCo },
                                                matchQuality = qual
                                            )
                                        }
                                    }
                                )
                            }
                        }
                        editingMarksQuestion = null
                        editingMarksSlotId = null
                    },
                    shape = RoundedCornerShape(12.dp)
                ) { Text("Update Q-Bank") }
            },
            dismissButton = {
                TextButton(onClick = {
                    editingMarksQuestion = null
                    editingMarksSlotId = null
                }) { Text("Cancel") }
            }
        )
    }

    if (showPdfExportDialog && activePaper != null) {
        val paperToExport = activePaper!!
        var includeAnswers by remember(paperToExport.title) { mutableStateOf(showAnswers) }
        var includeCo by remember { mutableStateOf(true) }
        var includePriority by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { showPdfExportDialog = false },
            shape = RoundedCornerShape(24.dp),
            containerColor = ext.cardBg,
            title = {
                Text(
                    "Export Predicted Paper PDF",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "${subject.name} • ${paperToExport.maxScoreableMarks} Marks",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { includeAnswers = !includeAnswers }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = includeAnswers, onCheckedChange = { includeAnswers = it })
                        Spacer(Modifier.width(4.dp))
                        Text("Include Answer Key & Hints", style = MaterialTheme.typography.bodyMedium)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { includeCo = !includeCo }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = includeCo, onCheckedChange = { includeCo = it })
                        Spacer(Modifier.width(4.dp))
                        Text("Show CO Tags (CO1–CO5)", style = MaterialTheme.typography.bodyMedium)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { includePriority = !includePriority }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = includePriority, onCheckedChange = { includePriority = it })
                        Spacer(Modifier.width(4.dp))
                        Text("Show Priority Tags (High / Med / Low)", style = MaterialTheme.typography.bodyMedium)
                    }
                    val opts = PredictedPaperPdfOptions(
                        includeAnswers = includeAnswers,
                        includeCoBadges = includeCo,
                        includePriorityTags = includePriority
                    )
                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = {
                            PredictedPaperPdfEngine.generatePdfFile(context, subject.name, subject.code, paperToExport, opts)
                                .onSuccess { file ->
                                    PredictedPaperPdfEngine.openPdf(context, file)
                                        .onFailure { onShowMessage("No PDF viewer app found: ${it.message}") }
                                    showPdfExportDialog = false
                                }
                                .onFailure { onShowMessage("Could not generate PDF: ${it.message}") }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Open PDF", fontWeight = FontWeight.Bold)
                    }
                    FilledTonalButton(
                        onClick = {
                            PredictedPaperPdfEngine.generatePdfFile(context, subject.name, subject.code, paperToExport, opts)
                                .onSuccess { file ->
                                    PredictedPaperPdfEngine.sharePdf(context, file, subject.name, paperToExport.title)
                                        .onFailure { onShowMessage("Could not share PDF: ${it.message}") }
                                    showPdfExportDialog = false
                                }
                                .onFailure { onShowMessage("Could not generate PDF: ${it.message}") }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Share PDF", fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = {
                            PredictedPaperPdfEngine.generatePdfFile(context, subject.name, subject.code, paperToExport, opts)
                                .onSuccess { file ->
                                    PredictedPaperPdfEngine.savePdfToDownloads(context, file, file.name)
                                        .onSuccess {
                                            onShowMessage("Saved to Downloads/LUMA Papers/${file.name}")
                                            showPdfExportDialog = false
                                        }
                                        .onFailure { onShowMessage("Download failed: ${it.message}") }
                                }
                                .onFailure { onShowMessage("Could not generate PDF: ${it.message}") }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Download to Device", fontWeight = FontWeight.SemiBold)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPdfExportDialog = false }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun CoSectionMatrixRow(
    sectionTitle: String,
    coA: String,
    coB: String,
    coC: String,
    onPickA: () -> Unit,
    onPickB: () -> Unit,
    onPickC: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = sectionTitle,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CoColorChip(label = "(A) 3M", coValue = coA.ifBlank { "ANY" }, color = MidSemBlue, onClick = onPickA, modifier = Modifier.weight(1f))
            CoColorChip(label = "(B) 5M", coValue = coB.ifBlank { "ANY" }, color = MidSemOrange, onClick = onPickB, modifier = Modifier.weight(1f))
            CoColorChip(label = "(C) 7M", coValue = coC.ifBlank { "ANY" }, color = MidSemGreen, onClick = onPickC, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun CoColorChip(
    label: String,
    coValue: String,
    color: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = color.copy(alpha = 0.12f),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, color.copy(alpha = 0.45f)),
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = color,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = coValue,
                style = MaterialTheme.typography.labelLarge.copy(fontFamily = MonoFontFamily),
                color = color,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun MarksCountStepper(
    label: String,
    count: Int,
    onChange: (Int) -> Unit,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val ext = LocalLumaColors.current
    Surface(
        color = ext.cardSoftBg,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, ext.cardBorder),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(vertical = 6.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = accent)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.12f))
                        .clickable { onChange((count - 1).coerceAtLeast(0)) },
                    contentAlignment = Alignment.Center
                ) {
                    Text("-", fontWeight = FontWeight.Bold, color = accent)
                }
                Text(
                    text = "$count",
                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = MonoFontFamily),
                    fontWeight = FontWeight.Bold
                )
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.12f))
                        .clickable { onChange((count + 1).coerceAtMost(20)) },
                    contentAlignment = Alignment.Center
                ) {
                    Text("+", fontWeight = FontWeight.Bold, color = accent)
                }
            }
        }
    }
}

@Composable
private fun OrDividerBadge(label: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        HorizontalDivider(modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
        Surface(
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
            shape = RoundedCornerShape(999.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                softWrap = false
            )
        }
        HorizontalDivider(modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
    }
}

private fun formatSlotForClipboard(
    slot: PredictedPaperSlot,
    includeAnswer: Boolean
): String = buildString {
    val label = if (slot.subQuestion.isNotBlank()) "Q${slot.questionNumber}(${slot.subQuestion})" else "Q${slot.questionNumber}"
    append("$label ${slot.questionText.trim()}")
    val meta = buildList {
        add("${slot.targetMarks}M")
        if (slot.co.isNotBlank()) add(slot.co)
        if (slot.questionId != null && slot.priority.isNotBlank()) add("${slot.priority} Priority")
        if (slot.chapterLabel.isNotBlank()) add(slot.chapterLabel)
    }
    if (meta.isNotEmpty()) append(" [${meta.joinToString(" | ")}]")
    if (includeAnswer && slot.answerText.isNotBlank()) {
        append("\nAnswer: ${slot.answerText.trim()}")
    }
}

private fun formatPaperForClipboard(
    subjectName: String,
    paper: PredictedPaperResult,
    includeAnswers: Boolean
): String = buildString {
    appendLine("$subjectName — ${paper.title}")
    appendLine("To Score: ${paper.maxScoreableMarks} Marks | Printed Total: ${paper.totalPrintedMarks} Marks")
    paper.slots.groupBy { it.sectionLabel.ifBlank { "Questions" } }.forEach { (sec, secSlots) ->
        appendLine()
        appendLine("## $sec")
        secSlots.forEach { slot ->
            appendLine(formatSlotForClipboard(slot, includeAnswers))
            appendLine()
        }
    }
}.trim()

@Composable
private fun PredictedSlotRow(
    slot: PredictedPaperSlot,
    showCo: Boolean,
    showAnswer: Boolean,
    onCopy: () -> Unit,
    onSwap: () -> Unit,
    onEditMarks: () -> Unit,
    onToggleSelfCheck: () -> Unit
) {
    val ext = LocalLumaColors.current
    val accent = slotAccentColor(slot.subQuestion, slot.targetMarks)
    val prioColor = when (slot.priority.lowercase(Locale.US)) {
        "high" -> ext.danger
        "low" -> ext.success
        else -> ext.warning
    }
    val slotTag = buildString {
        if (slot.subQuestion.isNotBlank()) append("(${slot.subQuestion}) ")
        else append("Q${slot.questionNumber} ")
        append("${slot.targetMarks}M")
    }
    val qualityTag = matchQualityBadge(slot)

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                item {
                    Surface(
                        color = accent.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, accent.copy(alpha = 0.4f))
                    ) {
                        Text(
                            text = slotTag,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                            fontWeight = FontWeight.ExtraBold,
                            color = accent,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                            softWrap = false
                        )
                    }
                }
                if (showCo && slot.co.isNotBlank()) {
                    item { LumaPillBadge(label = slot.co, color = accent) }
                }
                if (slot.questionId != null) {
                    item { LumaPillBadge(label = slot.priority, color = prioColor) }
                }
                if (qualityTag != null) {
                    item { LumaPillBadge(label = qualityTag, color = MaterialTheme.colorScheme.secondary) }
                }
            }

            IconButton(onClick = onCopy, modifier = Modifier.size(30.dp)) {
                Icon(
                    Icons.Rounded.ContentCopy,
                    contentDescription = "Copy question",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
            IconButton(onClick = onEditMarks, modifier = Modifier.size(30.dp)) {
                Icon(
                    Icons.Rounded.Edit,
                    contentDescription = "Edit question marks",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
            IconButton(onClick = onSwap, modifier = Modifier.size(30.dp)) {
                Icon(
                    Icons.Rounded.Shuffle,
                    contentDescription = "Swap question",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(17.dp)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(20.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (slot.selfChecked) ext.success else Color.Transparent)
                    .border(
                        width = 1.5.dp,
                        color = if (slot.selfChecked) ext.success else MaterialTheme.colorScheme.outline,
                        shape = RoundedCornerShape(6.dp)
                    )
                    .clickable(onClick = onToggleSelfCheck),
                contentAlignment = Alignment.Center
            ) {
                if (slot.selfChecked) {
                    Icon(
                        Icons.Rounded.Check,
                        contentDescription = "Self-checked",
                        tint = Color.White,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = slot.questionText,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (slot.questionId != null) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (slot.questionId != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (slot.chapterLabel.isNotBlank() || slot.confidencePercent > 0) {
                    val metaLine = buildString {
                        if (slot.chapterLabel.isNotBlank()) append(slot.chapterLabel)
                        if (slot.confidencePercent > 0 && slot.questionId != null) {
                            if (isNotEmpty()) append("  •  ")
                            append("${slot.confidencePercent}% fit")
                            if (slot.matchReason.isNotBlank()) append(" (${slot.matchReason})")
                        }
                    }
                    Text(
                        text = metaLine,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (showAnswer && slot.questionId != null) {
                    Surface(
                        color = ext.cardSoftBg,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                    ) {
                        Text(
                            text = slot.answerText.ifBlank { "No answer saved in Q-Bank for this question." },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(9.dp)
                        )
                    }
                }
            }
        }
    }
}

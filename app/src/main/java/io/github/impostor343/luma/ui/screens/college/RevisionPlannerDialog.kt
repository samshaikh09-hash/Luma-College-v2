package io.github.impostor343.luma.ui.screens.college

import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import io.github.impostor343.luma.data.db.SubjectChapterEntity
import io.github.impostor343.luma.data.db.SubjectEntity
import io.github.impostor343.luma.data.db.SubjectQuestionEntity
import io.github.impostor343.luma.domain.FlashcardSmartEngine
import io.github.impostor343.luma.domain.QuestionCheckState
import io.github.impostor343.luma.domain.RevisionPlanItem
import io.github.impostor343.luma.domain.RevisionStudyPlan
import io.github.impostor343.luma.ui.components.LumaDivider
import io.github.impostor343.luma.ui.components.LumaFilterPill
import io.github.impostor343.luma.ui.components.LumaPillBadge
import io.github.impostor343.luma.ui.theme.LocalLumaColors
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

private enum class PlannerTab(val label: String) {
    QUESTIONS("Select Questions"),
    SCHEDULE("Time & Timeline")
}

private enum class PlannerFilterMode(val label: String) {
    ALL("All"),
    NOT_DONE("Not Done"),
    HARD("Hard / Again"),
    HIGH("High Priority"),
    PINNED("Pinned"),
    REVISED("Revised")
}

/** Ensures a Compose Dialog occupies the full device window across OEM Android skins. */
@Composable
internal fun EnsureFullScreenDialogWindow() {
    val view = LocalView.current
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        window.setLayout(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT
        )
    }
}

/**
 * Full-screen Timed Revision Planner allowing students to choose all questions or pick
 * individual ones with checkboxes, configure start date/time, session duration, Pomodoro
 * breaks, and smart weighted allocation, then save or launch a timed flashcard session.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TimedRevisionPlannerDialog(
    subject: SubjectEntity,
    chapters: List<SubjectChapterEntity>,
    questions: List<SubjectQuestionEntity>,
    checkStates: Map<String, QuestionCheckState>,
    initialSelectedIds: Set<String> = emptySet(),
    existingPlan: RevisionStudyPlan? = null,
    onDismiss: () -> Unit,
    onSavePlan: (RevisionStudyPlan) -> Unit,
    onStartTimedSession: (plan: RevisionStudyPlan, avgCardSeconds: Int) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val ext = LocalLumaColors.current
    val chaptersById = remember(chapters) { chapters.associateBy { it.id } }
    val sortedChapters = remember(chapters) { chapters.sortedBy { it.chapterNumber } }
    val today = remember { LocalDate.now() }
    val shortDateFmt = remember { DateTimeFormatter.ofPattern("dd MMM", Locale.US) }

    var activeTab by remember { mutableStateOf(PlannerTab.QUESTIONS) }
    var title by remember(existingPlan?.id) {
        mutableStateOf(existingPlan?.title ?: "${subject.name} Revision Session")
    }
    var selectedDateIso by remember(existingPlan?.id) {
        mutableStateOf(existingPlan?.startDateIso ?: today.toString())
    }
    var startHour by remember(existingPlan?.id) {
        val parsed = existingPlan?.startTimeHHmm?.split(":")?.getOrNull(0)?.toIntOrNull()
        mutableIntStateOf((parsed ?: 18).coerceIn(0, 23))
    }
    var startMinute by remember(existingPlan?.id) {
        val parsed = existingPlan?.startTimeHHmm?.split(":")?.getOrNull(1)?.toIntOrNull()
        mutableIntStateOf((parsed ?: 0).coerceIn(0, 59))
    }
    var totalMinutes by remember(existingPlan?.id) {
        mutableIntStateOf((existingPlan?.totalMinutes ?: 45).coerceIn(5, 360))
    }
    var breakEveryMinutes by remember(existingPlan?.id) {
        mutableIntStateOf(existingPlan?.breakEveryMinutes ?: 25)
    }
    var breakDurationMinutes by remember(existingPlan?.id) {
        mutableIntStateOf(existingPlan?.breakDurationMinutes ?: 5)
    }
    var weightedMode by remember(existingPlan?.id) {
        mutableStateOf(existingPlan?.weightedByMarksAndPriority ?: true)
    }

    var filterMode by remember { mutableStateOf(PlannerFilterMode.ALL) }
    var chapterFilterId by remember { mutableStateOf("ALL") }
    var searchQuery by remember { mutableStateOf("") }

    var selectedIds by remember(existingPlan?.id, initialSelectedIds) {
        val seed = when {
            existingPlan != null -> existingPlan.items.map { it.questionId }.toSet()
            initialSelectedIds.isNotEmpty() -> initialSelectedIds
            else -> questions.map { it.id }.toSet()
        }
        val validIds = questions.map { it.id }.toSet()
        mutableStateOf(seed.intersect(validIds))
    }

    val filteredQuestions = remember(questions, checkStates, filterMode, chapterFilterId, searchQuery) {
        val qLower = searchQuery.trim().lowercase(Locale.US)
        questions.filter { q ->
            val st = checkStates[q.id]
            val modeOk = when (filterMode) {
                PlannerFilterMode.ALL -> true
                PlannerFilterMode.NOT_DONE -> st?.isDone != true
                PlannerFilterMode.HARD -> st?.confidence == 1
                PlannerFilterMode.HIGH -> q.priority.equals("High", ignoreCase = true)
                PlannerFilterMode.PINNED -> st?.isBookmarked == true
                PlannerFilterMode.REVISED -> q.isRevised || st?.isDone == true
            }
            val chapOk = when (chapterFilterId) {
                "ALL" -> true
                "WHOLE" -> q.chapterId.isNullOrBlank()
                else -> q.chapterId == chapterFilterId
            }
            val textOk = qLower.isBlank() ||
                q.question.lowercase(Locale.US).contains(qLower) ||
                q.tagsCsv.lowercase(Locale.US).contains(qLower) ||
                q.marks.lowercase(Locale.US).contains(qLower)
            modeOk && chapOk && textOk
        }
    }

    val orderedSelectedQuestions = remember(questions, selectedIds, checkStates) {
        questions.filter { it.id in selectedIds }
            .sortedByDescending { FlashcardSmartEngine.computeExamImpactScore(it, checkStates[it.id]) }
    }

    val startTimeHHmm = remember(startHour, startMinute) {
        String.format(Locale.US, "%02d:%02d", startHour, startMinute)
    }

    val effectiveTotalMinutes = maxOf(totalMinutes, orderedSelectedQuestions.size.coerceAtLeast(1))
    val scheduleSlots = remember(
        orderedSelectedQuestions,
        effectiveTotalMinutes,
        weightedMode,
        breakEveryMinutes,
        breakDurationMinutes
    ) {
        FlashcardSmartEngine.buildTimedRevisionSchedule(
            questions = orderedSelectedQuestions,
            totalMinutes = effectiveTotalMinutes,
            weighted = weightedMode,
            breakEveryMinutes = breakEveryMinutes,
            breakDurationMinutes = breakDurationMinutes
        )
    }
    val slotsByQid = remember(scheduleSlots) { scheduleSlots.associateBy { it.questionId } }
    val questionsById = remember(questions) { questions.associateBy { it.id } }
    val endOffsetMinutes = scheduleSlots.lastOrNull()?.let { it.startOffsetMinutes + it.durationMinutes } ?: 0
    val endTimeHHmm = remember(startTimeHHmm, endOffsetMinutes) {
        FlashcardSmartEngine.formatOffsetClockTime(startTimeHHmm, endOffsetMinutes)
    }
    val breakCount = remember(scheduleSlots) { scheduleSlots.count { it.breakBeforeMinutes > 0 } }

    fun buildPlanObject(): RevisionStudyPlan {
        val items = scheduleSlots.mapIndexed { idx, slot ->
            RevisionPlanItem(
                questionId = slot.questionId,
                allocatedMinutes = slot.durationMinutes,
                orderIndex = idx,
                breakBeforeMinutes = slot.breakBeforeMinutes
            )
        }
        return RevisionStudyPlan(
            id = existingPlan?.id ?: "rplan_${UUID.randomUUID().toString().take(8)}",
            subjectId = subject.id,
            title = title.trim().ifBlank { "${subject.name} Revision Session" },
            startDateIso = selectedDateIso,
            startTimeHHmm = startTimeHHmm,
            totalMinutes = endOffsetMinutes.coerceAtLeast(totalMinutes),
            breakEveryMinutes = breakEveryMinutes,
            breakDurationMinutes = breakDurationMinutes,
            weightedByMarksAndPriority = weightedMode,
            items = items,
            completedQuestionIds = existingPlan?.completedQuestionIds.orEmpty().intersect(selectedIds),
            createdAt = existingPlan?.createdAt ?: System.currentTimeMillis()
        )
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
            ) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close planner")
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (existingPlan != null) "Edit Revision Plan" else "Timed Revision Planner",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${subject.name} • ${selectedIds.size} selected • $startTimeHHmm → $endTimeHHmm",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    LumaPillBadge(
                        label = "${endOffsetMinutes.coerceAtLeast(0)}m",
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(8.dp))
                }

                // Tab Switcher
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PlannerTab.entries.forEach { tab ->
                        val selected = activeTab == tab
                        Surface(
                            onClick = { activeTab = tab },
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) MaterialTheme.colorScheme.primary else ext.cardSoftBg,
                            border = BorderStroke(0.9.dp, if (selected) MaterialTheme.colorScheme.primary else ext.cardBorder),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (tab == PlannerTab.QUESTIONS) "${tab.label} (${selectedIds.size})" else tab.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))
                LumaDivider()

                // Body
                if (activeTab == PlannerTab.QUESTIONS) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text("Search questions, marks or tags...", maxLines = 1) },
                                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )

                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(PlannerFilterMode.entries, key = { it.name }) { m ->
                                    LumaFilterPill(
                                        label = m.label,
                                        selected = filterMode == m,
                                        onClick = { filterMode = m }
                                    )
                                }
                            }

                            if (sortedChapters.isNotEmpty()) {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    item {
                                        LumaFilterPill(
                                            label = "All Chapters",
                                            selected = chapterFilterId == "ALL",
                                            onClick = { chapterFilterId = "ALL" }
                                        )
                                    }
                                    item {
                                        LumaFilterPill(
                                            label = "Whole Subject",
                                            selected = chapterFilterId == "WHOLE",
                                            onClick = { chapterFilterId = "WHOLE" }
                                        )
                                    }
                                    items(sortedChapters, key = { "rp_ch_${it.id}" }) { ch ->
                                        LumaFilterPill(
                                            label = "Ch ${ch.chapterNumber}",
                                            selected = chapterFilterId == ch.id,
                                            onClick = { chapterFilterId = if (chapterFilterId == ch.id) "ALL" else ch.id }
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Showing ${filteredQuestions.size} • Selected ${selectedIds.size}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    TextButton(
                                        onClick = {
                                            selectedIds = selectedIds + filteredQuestions.map { it.id }
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        Text("Select All", maxLines = 1, softWrap = false, fontSize = 12.sp)
                                    }
                                    TextButton(
                                        onClick = {
                                            selectedIds = selectedIds - filteredQuestions.map { it.id }.toSet()
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        Text("Clear", maxLines = 1, softWrap = false, fontSize = 12.sp)
                                    }
                                }
                            }
                        }

                        LazyColumn(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (filteredQuestions.isEmpty()) {
                                item {
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = ext.cardSoftBg,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = "No questions match this filter.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(18.dp)
                                        )
                                    }
                                }
                            } else {
                                items(filteredQuestions, key = { "rp_q_${it.id}" }) { q ->
                                    val checked = q.id in selectedIds
                                    val st = checkStates[q.id]
                                    val slot = slotsByQid[q.id]
                                    val chapLabel = q.chapterId?.let { chaptersById[it] }?.let { "Ch ${it.chapterNumber}" } ?: "Whole"
                                    val prioColor = when (q.priority.lowercase(Locale.US)) {
                                        "high" -> ext.danger
                                        "low" -> ext.success
                                        else -> ext.warning
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = if (checked) MaterialTheme.colorScheme.primary.copy(alpha = 0.08f) else MaterialTheme.colorScheme.surface,
                                        border = BorderStroke(
                                            if (checked) 1.2.dp else 0.8.dp,
                                            if (checked) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else ext.cardBorder
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                selectedIds = if (checked) selectedIds - q.id else selectedIds + q.id
                                            }
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 8.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.Top,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Checkbox(
                                                checked = checked,
                                                onCheckedChange = { next ->
                                                    selectedIds = if (next) selectedIds + q.id else selectedIds - q.id
                                                },
                                                modifier = Modifier.size(32.dp)
                                            )
                                            Column(
                                                modifier = Modifier.weight(1f),
                                                verticalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                FlowRow(
                                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    LumaPillBadge(label = q.priority, color = prioColor)
                                                    if (q.marks.isNotBlank()) LumaPillBadge(label = q.marks, color = MaterialTheme.colorScheme.primary)
                                                    LumaPillBadge(label = chapLabel, color = ext.dustyBlue)
                                                    if (st?.isDone == true) LumaPillBadge(label = "Done", color = ext.success)
                                                    else if (st?.confidence == 1) LumaPillBadge(label = "Again", color = ext.danger)
                                                    if (checked && slot != null) {
                                                        LumaPillBadge(label = "${slot.durationMinutes}m", color = ext.warning)
                                                    }
                                                }
                                                Text(
                                                    text = q.question,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    lineHeight = 20.sp
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    // Schedule & Timeline tab
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentPadding = PaddingValues(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(0.9.dp, ext.cardBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    OutlinedTextField(
                                        value = title,
                                        onValueChange = { title = it },
                                        label = { Text("Study Session Name") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    Text("Session Date", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        items(listOf(0L, 1L, 2L, 3L, 5L, 7L)) { offset ->
                                            val d = today.plusDays(offset)
                                            val label = when (offset) {
                                                0L -> "Today"
                                                1L -> "Tomorrow"
                                                else -> d.format(shortDateFmt)
                                            }
                                            LumaFilterPill(
                                                label = label,
                                                selected = selectedDateIso == d.toString(),
                                                onClick = { selectedDateIso = d.toString() }
                                            )
                                        }
                                    }

                                    Text("Start Time", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = ext.cardSoftBg,
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                IconButton(onClick = { startHour = (startHour + 23) % 24 }, modifier = Modifier.size(32.dp)) {
                                                    Icon(Icons.Rounded.Remove, contentDescription = "Previous hour", modifier = Modifier.size(18.dp))
                                                }
                                                Text(
                                                    text = String.format(Locale.US, "%02d hr", startHour),
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = FontWeight.Bold
                                                )
                                                IconButton(onClick = { startHour = (startHour + 1) % 24 }, modifier = Modifier.size(32.dp)) {
                                                    Icon(Icons.Rounded.Add, contentDescription = "Next hour", modifier = Modifier.size(18.dp))
                                                }
                                            }
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = ext.cardSoftBg,
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                IconButton(onClick = { startMinute = (startMinute + 55) % 60 }, modifier = Modifier.size(32.dp)) {
                                                    Icon(Icons.Rounded.Remove, contentDescription = "Minus 5 min", modifier = Modifier.size(18.dp))
                                                }
                                                Text(
                                                    text = String.format(Locale.US, "%02d min", startMinute),
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = FontWeight.Bold
                                                )
                                                IconButton(onClick = { startMinute = (startMinute + 5) % 60 }, modifier = Modifier.size(32.dp)) {
                                                    Icon(Icons.Rounded.Add, contentDescription = "Plus 5 min", modifier = Modifier.size(18.dp))
                                                }
                                            }
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Total Session Duration", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            IconButton(onClick = { totalMinutes = (totalMinutes - 5).coerceAtLeast(5) }, modifier = Modifier.size(30.dp)) {
                                                Icon(Icons.Rounded.Remove, contentDescription = "Minus 5 minutes", modifier = Modifier.size(16.dp))
                                            }
                                            Text(
                                                text = "$totalMinutes min",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            IconButton(onClick = { totalMinutes = (totalMinutes + 5).coerceAtMost(360) }, modifier = Modifier.size(30.dp)) {
                                                Icon(Icons.Rounded.Add, contentDescription = "Plus 5 minutes", modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    }
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        items(listOf(15, 30, 45, 60, 90, 120)) { mins ->
                                            LumaFilterPill(
                                                label = "${mins}m",
                                                selected = totalMinutes == mins,
                                                onClick = { totalMinutes = mins }
                                            )
                                        }
                                    }

                                    Text("Breaks (Pomodoro)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        item {
                                            LumaFilterPill(
                                                label = "No Breaks",
                                                selected = breakEveryMinutes == 0,
                                                onClick = { breakEveryMinutes = 0 }
                                            )
                                        }
                                        item {
                                            LumaFilterPill(
                                                label = "5m / 25m",
                                                selected = breakEveryMinutes == 25 && breakDurationMinutes == 5,
                                                onClick = { breakEveryMinutes = 25; breakDurationMinutes = 5 }
                                            )
                                        }
                                        item {
                                            LumaFilterPill(
                                                label = "10m / 45m",
                                                selected = breakEveryMinutes == 45 && breakDurationMinutes == 10,
                                                onClick = { breakEveryMinutes = 45; breakDurationMinutes = 10 }
                                            )
                                        }
                                    }

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { weightedMode = !weightedMode },
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("Smart Time Weighting", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                            Text(
                                                "Give High-priority & 7M questions slightly more minutes",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Switch(checked = weightedMode, onCheckedChange = { weightedMode = it })
                                    }
                                }
                            }
                        }

                        // Summary Banner
                        item {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.09f),
                                border = BorderStroke(0.9.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Rounded.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "$selectedDateIso  •  $startTimeHHmm – $endTimeHHmm",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "${orderedSelectedQuestions.size} questions • $endOffsetMinutes total min" +
                                                if (breakCount > 0) " • $breakCount break(s)" else "",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }

                        if (scheduleSlots.isEmpty()) {
                            item {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = ext.cardSoftBg,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Select at least 1 question in \"Select Questions\" to generate your timed timeline.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(16.dp)
                                    )
                                }
                            }
                        } else {
                            item {
                                Text(
                                    text = "TIMED STUDY TIMELINE",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            items(scheduleSlots.indices.toList(), key = { "slot_$it" }) { idx ->
                                val slot = scheduleSlots[idx]
                                val q = questionsById[slot.questionId] ?: return@items
                                val slotStart = FlashcardSmartEngine.formatOffsetClockTime(startTimeHHmm, slot.startOffsetMinutes)
                                val slotEnd = FlashcardSmartEngine.formatOffsetClockTime(startTimeHHmm, slot.startOffsetMinutes + slot.durationMinutes)
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (slot.breakBeforeMinutes > 0) {
                                        val bStart = FlashcardSmartEngine.formatOffsetClockTime(startTimeHHmm, slot.startOffsetMinutes - slot.breakBeforeMinutes)
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = ext.warning.copy(alpha = 0.14f),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(Icons.Rounded.FreeBreakfast, contentDescription = null, tint = ext.warning, modifier = Modifier.size(16.dp))
                                                Text(
                                                    text = "$bStart – $slotStart  •  Break (${slot.breakBeforeMinutes}m)",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = ext.warning
                                                )
                                            }
                                        }
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.surface,
                                        border = BorderStroke(0.8.dp, ext.cardBorder),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(12.dp),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            verticalAlignment = Alignment.Top
                                        ) {
                                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                Text(slotStart, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                                Text("${slot.durationMinutes}m", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                                Text(
                                                    text = "Q${idx + 1}. ${q.question}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    fontWeight = FontWeight.Medium,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "$slotStart – $slotEnd  •  ${q.priority}" + if (q.marks.isNotBlank()) " • ${q.marks}" else "",
                                                    style = MaterialTheme.typography.labelSmall,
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

                // Bottom Action Bar
                LumaDivider()
                Surface(color = MaterialTheme.colorScheme.surface) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            enabled = selectedIds.isNotEmpty(),
                            onClick = {
                                if (selectedIds.isEmpty()) {
                                    onShowMessage("Select at least one question.")
                                    return@OutlinedButton
                                }
                                val plan = buildPlanObject()
                                onSavePlan(plan)
                                onDismiss()
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.BookmarkAdded, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Save Plan", maxLines = 1, softWrap = false)
                        }
                        Button(
                            enabled = selectedIds.isNotEmpty(),
                            onClick = {
                                if (selectedIds.isEmpty()) {
                                    onShowMessage("Select at least one question.")
                                    return@Button
                                }
                                val plan = buildPlanObject()
                                val avgSecs = ((endOffsetMinutes * 60) / plan.items.size.coerceAtLeast(1)).coerceIn(30, 600)
                                onSavePlan(plan)
                                onDismiss()
                                onStartTimedSession(plan, avgSecs)
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1.25f)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Start Timed", maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }
    }
}

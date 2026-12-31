package io.github.impostor343.luma.ui.screens.college

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.impostor343.luma.data.db.CalendarEventEntity
import io.github.impostor343.luma.data.db.ChapterMaterialEntity
import io.github.impostor343.luma.data.db.ExamPlanEntity
import io.github.impostor343.luma.data.db.ExamPlanItemEntity
import io.github.impostor343.luma.data.db.SubjectChapterEntity
import io.github.impostor343.luma.data.db.SubjectEntity
import io.github.impostor343.luma.data.db.SubjectQuestionEntity
import io.github.impostor343.luma.data.db.TimetableLectureEntity
import io.github.impostor343.luma.domain.ExamPlanExtras
import io.github.impostor343.luma.domain.ExamPrepScheduleConfig
import io.github.impostor343.luma.domain.ExamPrepScheduleEngine
import io.github.impostor343.luma.domain.LumaTime
import io.github.impostor343.luma.domain.TimeInterval
import io.github.impostor343.luma.scoring.LumaScoring
import io.github.impostor343.luma.ui.components.*
import io.github.impostor343.luma.ui.theme.LocalLumaColors
import io.github.impostor343.luma.ui.theme.MonoFontFamily
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.UUID

internal val EXAM_PLANNER_TAGS = listOf(
    "Practice",
    "Revision",
    "Important",
    "Numericals",
    "Viva",
    "Theory",
    "Weak Area"
)

internal fun parsePlanTags(csv: String): List<String> =
    csv.split(",").map { it.trim() }.filter { it.isNotBlank() }.distinct()

internal fun togglePlanTag(csv: String, tag: String): String {
    val current = parsePlanTags(csv).toMutableList()
    val idx = current.indexOfFirst { it.equals(tag, ignoreCase = true) }
    if (idx >= 0) current.removeAt(idx) else current.add(tag)
    return current.joinToString(", ")
}

@Composable
internal fun ExamPlanOverviewCard(
    plan: ExamPlanEntity,
    items: List<ExamPlanItemEntity>,
    todayIso: String,
    subjectsById: Map<String, SubjectEntity>,
    extras: ExamPlanExtras = ExamPlanExtras(),
    savedExamEvents: List<CalendarEventEntity> = emptyList(),
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onSyncExamDate: (String) -> Unit = {}
) {
    val ext = LocalLumaColors.current
    val doneCount = items.count { it.isChecked }
    val totalCount = items.size
    val ratio = if (totalCount == 0) 0f else doneCount.toFloat() / totalCount.toFloat()
    val linkedSubject = plan.subjectId?.let { subjectsById[it] }
    val linkedExamEvent = remember(extras.linkedExamEventId, savedExamEvents) {
        extras.linkedExamEventId?.let { id -> savedExamEvents.firstOrNull { it.id == id } }
    }
    val dateDrifted = linkedExamEvent != null && linkedExamEvent.dateIso.isNotBlank() && linkedExamEvent.dateIso != (plan.examDateIso ?: "")

    val daysBadge: Pair<String, Color>? = remember(plan.examDateIso, todayIso) {
        val raw = plan.examDateIso?.takeIf { it.isNotBlank() } ?: return@remember null
        val target = runCatching { LocalDate.parse(raw) }.getOrNull() ?: return@remember null
        val today = runCatching { LocalDate.parse(todayIso) }.getOrNull() ?: return@remember null
        val days = ChronoUnit.DAYS.between(today, target).toInt()
        when {
            days < 0 -> "${-days}d ago" to ext.danger
            days == 0 -> "TODAY" to ext.danger
            days == 1 -> "TOMORROW" to ext.warning
            days <= 5 -> "D-$days" to ext.warning
            else -> "D-$days" to ext.success
        }
    }

    val allTags = remember(items) {
        items.flatMap { parsePlanTags(it.tagsCsv) }.distinct().take(4)
    }

    val metrics = remember(plan, items, todayIso, extras.allowedWeekdays, extras.includeExamDay) {
        ExamPrepScheduleEngine.computePlanMetrics(
            plan = plan,
            items = items,
            todayIso = todayIso,
            allowedWeekdays = extras.normalizedWeekdays(),
            includeExamDay = extras.includeExamDay
        )
    }

    LumaCard(
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onOpen),
        contentPadding = PaddingValues(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (daysBadge != null) {
                        item { LumaPillBadge(label = daysBadge.first, color = daysBadge.second) }
                    }
                    if (plan.syncToTasks && metrics.scheduledItems > 0) {
                        item {
                            LumaPillBadge(
                                label = "Calendar Synced (${metrics.scheduledItems})",
                                color = ext.success
                            )
                        }
                    } else if (plan.timeLimitLabel.isNotBlank()) {
                        item { LumaPillBadge(label = plan.timeLimitLabel, color = MaterialTheme.colorScheme.primary) }
                    } else if (daysBadge == null) {
                        item { LumaPillBadge(label = "Prep Plan", color = MaterialTheme.colorScheme.primary) }
                    }
                    item {
                        LumaPillBadge(
                            label = ExamPrepScheduleEngine.spreadModeLabel(extras.spreadMode),
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                    if (dateDrifted) {
                        item { LumaPillBadge(label = "Exam Moved", color = ext.warning) }
                    }
                    if (metrics.overdueScheduledCount > 0) {
                        item {
                            LumaPillBadge(
                                label = "${metrics.overdueScheduledCount} overdue",
                                color = ext.danger
                            )
                        }
                    }
                }
                if (dateDrifted && linkedExamEvent != null) {
                    Surface(
                        onClick = { onSyncExamDate(linkedExamEvent.dateIso) },
                        shape = RoundedCornerShape(8.dp),
                        color = ext.warning.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = "Linked exam moved to ${linkedExamEvent.dateIso} • Tap to Sync Date",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = ext.warning,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
                Text(
                    text = plan.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val meta = buildList {
                    linkedSubject?.let { add(it.name) }
                    plan.examDateIso?.takeIf { it.isNotBlank() }?.let { add(it) }
                    add("$doneCount/$totalCount done")
                    if (metrics.remainingMinutes > 0) {
                        val remH = String.format(Locale.US, "%.1fh left", metrics.remainingMinutes / 60.0)
                        add(remH)
                    }
                    if (metrics.scheduledDaysCount > 0) {
                        add("${metrics.scheduledDaysCount}d mapped")
                    }
                }.joinToString(" • ")
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row {
                IconButton(onClick = onEdit, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Edit, contentDescription = "Edit plan", modifier = Modifier.size(17.dp))
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete plan",
                        modifier = Modifier.size(17.dp),
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        if (totalCount > 0) {
            Spacer(Modifier.height(10.dp))
            LumaAnimatedProgressBar(
                progress = ratio,
                color = if (doneCount == totalCount) ext.success else MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                height = 6.dp
            )
        }

        if (allTags.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(allTags) { tag ->
                    Surface(
                        shape = RoundedCornerShape(7.dp),
                        color = ext.heroSageBg
                    ) {
                        Text(
                            text = "#$tag",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ExamPlanDetailScreen(
    plan: ExamPlanEntity,
    planItems: List<ExamPlanItemEntity>,
    todayIso: String,
    subjects: List<SubjectEntity>,
    allChapters: List<SubjectChapterEntity>,
    allMaterials: List<ChapterMaterialEntity>,
    allQuestions: List<SubjectQuestionEntity>,
    extras: ExamPlanExtras = ExamPlanExtras(),
    savedExamEvents: List<CalendarEventEntity> = emptyList(),
    existingEvents: List<CalendarEventEntity> = emptyList(),
    lectures: List<TimetableLectureEntity> = emptyList(),
    otherPlanItems: List<ExamPlanItemEntity> = emptyList(),
    onBack: () -> Unit,
    onEditPlan: () -> Unit,
    onSavePlanItem: (ExamPlanItemEntity) -> Unit,
    onSavePlanItems: (List<ExamPlanItemEntity>) -> Unit,
    onDeletePlanItem: (String) -> Unit,
    onSetAllChecked: (String, Boolean) -> Unit,
    onAutoSchedulePlan: (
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
    onToggleItemPinned: (String, Boolean) -> Unit = { _, _ -> },
    onSyncExamDate: (String) -> Unit = {},
    onOpenSubjectVault: (subjectId: String, tab: SubjectVaultTab, chapterId: String?) -> Unit,
    onSaveQuestion: (SubjectQuestionEntity) -> Unit,
    onStartRevision: (SubjectEntity?) -> Unit,
    onShowMessage: (String) -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val ext = LocalLumaColors.current
    val subjectsById = remember(subjects) { subjects.associateBy { it.id } }
    val chaptersById = remember(allChapters) { allChapters.associateBy { it.id } }
    val linkedSubject = plan.subjectId?.let { subjectsById[it] }
    val linkedExamEvent = remember(extras.linkedExamEventId, savedExamEvents) {
        extras.linkedExamEventId?.let { id -> savedExamEvents.firstOrNull { it.id == id } }
    }
    val dateDrifted = linkedExamEvent != null && linkedExamEvent.dateIso.isNotBlank() && linkedExamEvent.dateIso != (plan.examDateIso ?: "")

    var viewMode by remember { mutableStateOf("SCHEDULE") } // SCHEDULE, CHAPTERS, CHECKLIST
    var statusFilter by remember { mutableStateOf("ALL") } // ALL, PENDING, DONE
    var tagFilter by remember { mutableStateOf<String?>(null) }
    var showAddChaptersDialog by remember { mutableStateOf(false) }
    var showTopicEditor by remember { mutableStateOf(false) }
    var prefillTopicSubjectId by remember { mutableStateOf<String?>(null) }
    var prefillTopicChapterId by remember { mutableStateOf<String?>(null) }
    var showAutoScheduleDialog by remember { mutableStateOf(false) }
    var editingTopicItem by remember { mutableStateOf<ExamPlanItemEntity?>(null) }
    var slotPickerItem by remember { mutableStateOf<ExamPlanItemEntity?>(null) }
    var activeStudyItem by remember { mutableStateOf<ExamPlanItemEntity?>(null) }
    var expandedChapters by remember { mutableStateOf(setOf<String>()) }

    val metrics = remember(plan, planItems, todayIso, extras.allowedWeekdays, extras.includeExamDay) {
        ExamPrepScheduleEngine.computePlanMetrics(
            plan = plan,
            items = planItems,
            todayIso = todayIso,
            allowedWeekdays = extras.normalizedWeekdays(),
            includeExamDay = extras.includeExamDay
        )
    }

    val sortedItems = remember(planItems) {
        planItems.sortedWith(
            compareBy<ExamPlanItemEntity> { it.isChecked }
                .thenBy { it.scheduledDateIso ?: "9999-99-99" }
                .thenBy { it.startTimeMinutes ?: Int.MAX_VALUE }
                .thenBy { ExamPrepScheduleEngine.priorityRank(it.priority) }
                .thenBy { it.sortOrder }
                .thenBy { it.title.lowercase(Locale.US) }
        )
    }
    val filteredItems = remember(sortedItems, statusFilter, tagFilter) {
        sortedItems.filter { item ->
            val matchStatus = when (statusFilter) {
                "PENDING" -> !item.isChecked
                "DONE" -> item.isChecked
                else -> true
            }
            val matchTag = tagFilter == null || parsePlanTags(item.tagsCsv).any { it.equals(tagFilter, ignoreCase = true) }
            matchStatus && matchTag
        }
    }

    val groupedByDate = remember(filteredItems) {
        filteredItems
            .groupBy { it.scheduledDateIso?.takeIf { d -> d.isNotBlank() } ?: "" }
            .entries
            .sortedWith(compareBy<Map.Entry<String, List<ExamPlanItemEntity>>> { it.key.isBlank() }.thenBy { it.key })
    }

    val groupedByChapter = remember(filteredItems, chaptersById) {
        filteredItems
            .groupBy { it.chapterId?.takeIf { id -> id.isNotBlank() } ?: "__UNLINKED__" }
            .entries
            .sortedWith(
                compareBy<Map.Entry<String, List<ExamPlanItemEntity>>> { it.key == "__UNLINKED__" }
                    .thenBy { chaptersById[it.key]?.chapterNumber ?: Int.MAX_VALUE }
                    .thenBy { chaptersById[it.key]?.title?.lowercase(Locale.US) ?: "zzz" }
            )
    }

    val doneCount = planItems.count { it.isChecked }
    val totalCount = planItems.size
    val progress = if (totalCount == 0) 0f else doneCount.toFloat() / totalCount.toFloat()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 680.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header
        item(key = "plan_detail_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    onClick = onBack,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(0.85.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.size(42.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", modifier = Modifier.size(20.dp))
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "EXAM PLANNER",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = plan.title,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onEditPlan) {
                    Icon(Icons.Rounded.Edit, contentDescription = "Edit exam plan")
                }
            }
        }

        // Progress & Meta Summary Card
        item(key = "plan_summary_card") {
            LumaCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = if (totalCount == 0) "0% Ready" else "${(progress * 100).toInt()}% Ready",
                            style = MaterialTheme.typography.headlineSmall.copy(fontFamily = MonoFontFamily),
                            fontWeight = FontWeight.Bold,
                            color = if (totalCount > 0 && doneCount == totalCount) ext.success else MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = buildList {
                                add("$doneCount of $totalCount checked")
                                linkedSubject?.let { add(it.name) }
                                plan.examDateIso?.takeIf { it.isNotBlank() }?.let { d ->
                                    val days = runCatching {
                                        ChronoUnit.DAYS.between(LocalDate.parse(todayIso), LocalDate.parse(d)).toInt()
                                    }.getOrNull()
                                    add(if (days != null && days >= 0) "$d (D-$days)" else d)
                                }
                                if (plan.timeLimitLabel.isNotBlank()) add("Limit: ${plan.timeLimitLabel}")
                            }.joinToString(" • "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    LumaTonalButton(
                        text = "Revise",
                        icon = Icons.Rounded.Timer,
                        onClick = { onStartRevision(linkedSubject) }
                    )
                }

                Spacer(Modifier.height(10.dp))
                LumaAnimatedProgressBar(
                    progress = progress,
                    color = if (totalCount > 0 && doneCount == totalCount) ext.success else MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                    height = 8.dp
                )

                // Executive Study Load & Schedule Telemetry Strip
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = ext.cardSoftBg,
                        border = BorderStroke(0.8.dp, ext.cardBorder),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text("MAPPED", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                "${metrics.scheduledItems}/${metrics.totalItems}",
                                style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFontFamily),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                if (plan.syncToTasks) "Synced to Tasks" else "Planner only",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (plan.syncToTasks) ext.success else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = ext.cardSoftBg,
                        border = BorderStroke(0.8.dp, ext.cardBorder),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text("REMAINING", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                String.format(Locale.US, "%.1fh", metrics.remainingMinutes / 60.0),
                                style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFontFamily),
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                if (metrics.recommendedDailyMinutes > 0) "${metrics.recommendedDailyMinutes}m/day pace" else "All done",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = ext.cardSoftBg,
                        border = BorderStroke(0.8.dp, ext.cardBorder),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text("BUDGET", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                "${plan.dailyStudyMinutes}m/d",
                                style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFontFamily),
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "${LumaScoring.formatClock(plan.defaultStartMinute)}–${LumaScoring.formatClock(extras.dayEndMinute)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    LumaPillBadge(
                        label = ExamPrepScheduleEngine.spreadModeLabel(extras.spreadMode),
                        color = MaterialTheme.colorScheme.primary
                    )
                    LumaPillBadge(
                        label = "${extras.breakMinutes}m break",
                        color = MaterialTheme.colorScheme.secondary
                    )
                    LumaPillBadge(
                        label = formatWeekdaySummary(extras.normalizedWeekdays()),
                        color = ext.success
                    )
                    if (extras.pinnedItemIds.isNotEmpty()) {
                        LumaPillBadge(
                            label = "${extras.pinnedItemIds.size} locked",
                            color = ext.warning
                        )
                    }
                }

                if (dateDrifted && linkedExamEvent != null) {
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = ext.warning.copy(alpha = 0.14f),
                        border = BorderStroke(0.8.dp, ext.warning.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.EventRepeat, contentDescription = null, tint = ext.warning, modifier = Modifier.size(18.dp))
                            Text(
                                text = "Linked exam \"${linkedExamEvent.title}\" moved to ${linkedExamEvent.dateIso}.",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { onSyncExamDate(linkedExamEvent.dateIso) }) {
                                Text("Sync Date", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                if (plan.notes.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = plan.notes,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(Modifier.height(12.dp))
                // Primary Auto-Schedule Dates + Sync to Tasks Action
                LumaPrimaryButton(
                    text = if (metrics.scheduledItems > 0) "Re-Map & Customize Schedule" else "Map Dates & Times",
                    icon = Icons.Rounded.EventRepeat,
                    onClick = { showAutoScheduleDialog = true },
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(8.dp))
                // Quick Add Chapters & Topics (responsive FlowRow on narrow widths)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    LumaTonalButton(
                        text = "+ Chapters",
                        icon = Icons.AutoMirrored.Rounded.MenuBook,
                        onClick = { showAddChaptersDialog = true }
                    )
                    LumaTonalButton(
                        text = "+ Topic",
                        icon = Icons.Rounded.AddTask,
                        onClick = {
                            editingTopicItem = null
                            showTopicEditor = true
                        }
                    )
                    if (totalCount > 0) {
                        OutlinedButton(
                            onClick = { onSetAllChecked(plan.id, true) },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Rounded.DoneAll, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Check All", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { onSetAllChecked(plan.id, false) },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Rounded.RemoveDone, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Uncheck All", maxLines = 1)
                        }
                    }
                }
            }
        }

        // View Switcher (Day-by-Day Schedule vs Flat Checklist) + Filters
        item(key = "plan_filters") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LumaSegmentedControl(
                    items = listOf("SCHEDULE", "CHAPTERS", "CHECKLIST"),
                    selected = viewMode,
                    labelFor = {
                        when (it) {
                            "SCHEDULE" -> "Schedule"
                            "CHAPTERS" -> "By Chapter"
                            else -> "Checklist"
                        }
                    },
                    onSelect = { viewMode = it }
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        LumaFilterPill(
                            label = "All ($totalCount)",
                            selected = statusFilter == "ALL",
                            onClick = { statusFilter = "ALL" }
                        )
                    }
                    item {
                        LumaFilterPill(
                            label = "Pending (${totalCount - doneCount})",
                            selected = statusFilter == "PENDING",
                            onClick = { statusFilter = "PENDING" }
                        )
                    }
                    item {
                        LumaFilterPill(
                            label = "Done ($doneCount)",
                            selected = statusFilter == "DONE",
                            onClick = { statusFilter = "DONE" }
                        )
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        LumaFilterPill(
                            label = "All Tags",
                            selected = tagFilter == null,
                            onClick = { tagFilter = null }
                        )
                    }
                    items(EXAM_PLANNER_TAGS) { tag ->
                        LumaFilterPill(
                            label = tag,
                            selected = tagFilter == tag,
                            onClick = { tagFilter = if (tagFilter == tag) null else tag }
                        )
                    }
                }
            }
        }

        // Schedule or Checklist Items
        if (filteredItems.isEmpty()) {
            item(key = "plan_items_empty") {
                LumaEmptyState(
                    title = if (planItems.isEmpty()) "No chapters or topics yet" else "No items match this filter",
                    subtitle = "Tap + Chapters to pick chapters or + Topic to add practice/revision sessions, then tap Auto-Map Dates to schedule them into Tasks & Calendar.",
                    actionLabel = if (planItems.isEmpty()) "Add Chapters" else "Clear Filters",
                    onAction = {
                        if (planItems.isEmpty()) showAddChaptersDialog = true
                        else {
                            statusFilter = "ALL"
                            tagFilter = null
                        }
                    },
                    icon = Icons.Rounded.Checklist
                )
            }
        } else if (viewMode == "SCHEDULE") {
            groupedByDate.forEach { (dateIsoKey, dayItems) ->
                val dayMinutes = dayItems.sumOf { it.estimatedMinutes.coerceIn(15, 240) }
                val dayDone = dayItems.count { it.isChecked }
                val dayLabel = formatExamPlanDayHeader(dateIsoKey, todayIso)
                val isOverdueDay = dateIsoKey.isNotBlank() && dateIsoKey < todayIso && dayDone < dayItems.size

                item(key = "day_hdr_${dateIsoKey.ifBlank { "unscheduled" }}") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (dateIsoKey.isBlank()) Icons.Rounded.EventBusy else Icons.Rounded.CalendarToday,
                                contentDescription = null,
                                tint = when {
                                    isOverdueDay -> ext.danger
                                    dateIsoKey == todayIso -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = dayLabel,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = when {
                                    isOverdueDay -> ext.danger
                                    dateIsoKey == todayIso -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.onSurface
                                }
                            )
                        }
                        LumaPillBadge(
                            label = "$dayDone/${dayItems.size} • ${dayMinutes}m",
                            color = if (isOverdueDay) ext.danger else MaterialTheme.colorScheme.primary
                        )
                    }
                }

                items(dayItems, key = { "sched_${it.id}" }) { item ->
                    ExamPlanSessionItemCard(
                        item = item,
                        plan = plan,
                        subjectsById = subjectsById,
                        chaptersById = chaptersById,
                        allMaterials = allMaterials,
                        allQuestions = allQuestions,
                        todayIso = todayIso,
                        isPinned = extras.isPinned(item.id),
                        onTogglePinned = { onToggleItemPinned(item.id, !extras.isPinned(item.id)) },
                        onOpenStudy = { activeStudyItem = item },
                        onToggleChecked = { checked -> onSavePlanItem(item.copy(isChecked = checked)) },
                        onQuickMapSlot = { slotPickerItem = item },
                        onEdit = {
                            editingTopicItem = item
                            prefillTopicSubjectId = null
                            prefillTopicChapterId = null
                            showTopicEditor = true
                        },
                        onDelete = { onDeletePlanItem(item.id) }
                    )
                }
            }
        } else if (viewMode == "CHAPTERS") {
            groupedByChapter.forEach { (chKey, chItems) ->
                val ch = if (chKey == "__UNLINKED__") null else chaptersById[chKey]
                val sub = ch?.let { subjectsById[it.subjectId] }
                val chDone = chItems.count { it.isChecked }
                val chMins = chItems.sumOf { it.estimatedMinutes.coerceIn(15, 240) }
                val chScheduled = chItems.count { !it.scheduledDateIso.isNullOrBlank() }
                val chProgress = if (chItems.isEmpty()) 0f else chDone.toFloat() / chItems.size.toFloat()
                val isExpanded = chKey !in expandedChapters // expanded by default so topics are immediately visible

                item(key = "ch_hdr_$chKey") {
                    LumaCard(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .clickable {
                                expandedChapters = if (chKey in expandedChapters) expandedChapters - chKey else expandedChapters + chKey
                            },
                        containerColor = ext.heroSageBg,
                        borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                        contentPadding = PaddingValues(13.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(9.dp),
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                ) {
                                    Text(
                                        text = ch?.let { "CH ${it.chapterNumber}" } ?: "MISC",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = ch?.title ?: "Standalone Topics",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = buildString {
                                            if (sub != null) append("${sub.code.ifBlank { sub.name }} • ")
                                            append("$chDone/${chItems.size} done • $chScheduled mapped • ${chMins}m")
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                TextButton(
                                    onClick = {
                                        editingTopicItem = null
                                        prefillTopicSubjectId = ch?.subjectId ?: plan.subjectId
                                        prefillTopicChapterId = ch?.id
                                        showTopicEditor = true
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(3.dp))
                                    Text("Topic", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            LinearProgressIndicator(
                                progress = { chProgress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = ext.stoneButtonBg
                            )
                        }
                    }
                }

                if (isExpanded) {
                    items(chItems, key = { "ch_item_${chKey}_${it.id}" }) { item ->
                        Box(modifier = Modifier.padding(start = 10.dp)) {
                            ExamPlanSessionItemCard(
                                item = item,
                                plan = plan,
                                subjectsById = subjectsById,
                                chaptersById = chaptersById,
                                allMaterials = allMaterials,
                                allQuestions = allQuestions,
                                todayIso = todayIso,
                                isPinned = extras.isPinned(item.id),
                                onTogglePinned = { onToggleItemPinned(item.id, !extras.isPinned(item.id)) },
                                onOpenStudy = { activeStudyItem = item },
                                onToggleChecked = { checked -> onSavePlanItem(item.copy(isChecked = checked)) },
                                onQuickMapSlot = { slotPickerItem = item },
                                onEdit = {
                                    editingTopicItem = item
                                    prefillTopicSubjectId = null
                                    prefillTopicChapterId = null
                                    showTopicEditor = true
                                },
                                onDelete = { onDeletePlanItem(item.id) }
                            )
                        }
                    }
                }
            }
        } else {
            items(filteredItems, key = { it.id }) { item ->
                ExamPlanSessionItemCard(
                    item = item,
                    plan = plan,
                    subjectsById = subjectsById,
                    chaptersById = chaptersById,
                    allMaterials = allMaterials,
                    allQuestions = allQuestions,
                    todayIso = todayIso,
                    isPinned = extras.isPinned(item.id),
                    onTogglePinned = { onToggleItemPinned(item.id, !extras.isPinned(item.id)) },
                    onOpenStudy = { activeStudyItem = item },
                    onToggleChecked = { checked -> onSavePlanItem(item.copy(isChecked = checked)) },
                    onQuickMapSlot = { slotPickerItem = item },
                    onEdit = {
                        editingTopicItem = item
                        prefillTopicSubjectId = null
                        prefillTopicChapterId = null
                        showTopicEditor = true
                    },
                    onDelete = { onDeletePlanItem(item.id) }
                )
            }
        }
    }

    if (showAutoScheduleDialog) {
        AutoScheduleExamPlanDialog(
            plan = plan,
            items = planItems,
            extras = extras,
            todayIso = todayIso,
            existingEvents = existingEvents,
            lectures = lectures,
            otherPlanItems = otherPlanItems,
            onDismiss = { showAutoScheduleDialog = false },
            onConfirm = { startIso, dailyMins, startMin, syncTasks, nextExtras, addRev, revDays, addMock ->
                onAutoSchedulePlan(
                    plan,
                    startIso,
                    dailyMins,
                    startMin,
                    syncTasks,
                    nextExtras,
                    addRev,
                    revDays,
                    addMock
                )
                showAutoScheduleDialog = false
                viewMode = "SCHEDULE"
            }
        )
    }

    if (showAddChaptersDialog) {
        AddChaptersToPlanDialog(
            plan = plan,
            existingChapterIds = planItems.mapNotNull { it.chapterId }.toSet(),
            existingCount = planItems.size,
            subjects = subjects,
            allChapters = allChapters,
            allQuestions = allQuestions,
            onDismiss = { showAddChaptersDialog = false },
            onAddItems = { itemsToAdd ->
                onSavePlanItems(itemsToAdd)
                showAddChaptersDialog = false
            }
        )
    }

    if (showTopicEditor) {
        ExamPlanTopicEditorDialog(
            plan = plan,
            initial = editingTopicItem,
            todayIso = todayIso,
            prefillSubjectId = prefillTopicSubjectId,
            prefillChapterId = prefillTopicChapterId,
            nextSortOrder = (planItems.maxOfOrNull { it.sortOrder } ?: 0) + 1,
            subjects = subjects,
            allChapters = allChapters,
            onDismiss = {
                showTopicEditor = false
                prefillTopicSubjectId = null
                prefillTopicChapterId = null
            },
            onSave = { item ->
                onSavePlanItem(item)
                showTopicEditor = false
                prefillTopicSubjectId = null
                prefillTopicChapterId = null
            }
        )
    }

    slotPickerItem?.let { target ->
        val wasPinned = extras.isPinned(target.id)
        SessionSlotPickerDialog(
            item = target,
            plan = plan,
            todayIso = todayIso,
            initialPinned = wasPinned,
            onDismiss = { slotPickerItem = null },
            onSaveSlot = { dateIso, startMin, endMin, durationMin, pinned ->
                val resolvedId = target.linkedCalendarEventId ?: if (dateIso != null) ExamPrepScheduleEngine.linkedEventIdFor(target.id) else null
                onSavePlanItem(
                    target.copy(
                        scheduledDateIso = dateIso,
                        startTimeMinutes = startMin,
                        endTimeMinutes = endMin,
                        estimatedMinutes = durationMin,
                        linkedCalendarEventId = resolvedId
                    )
                )
                onToggleItemPinned(target.id, dateIso != null && pinned)
                slotPickerItem = null
                onShowMessage(
                    if (dateIso != null) "Session mapped to $dateIso (${LumaScoring.formatClock(startMin ?: 0)} – ${LumaScoring.formatClock(endMin ?: 0)})${if (pinned) " • Locked" else ""}."
                    else "Session unscheduled."
                )
            }
        )
    }

    activeStudyItem?.let { tapped ->
        val freshItem = planItems.firstOrNull { it.id == tapped.id } ?: tapped
        val linkedChapter = freshItem.chapterId?.let { chaptersById[it] }
        val resolvedSubjectId = freshItem.subjectId ?: linkedChapter?.subjectId ?: plan.subjectId
        val resolvedSubject = resolvedSubjectId?.let { subjectsById[it] }
        ExamPlanItemStudySheet(
            item = freshItem,
            subject = resolvedSubject,
            chapter = linkedChapter,
            materials = allMaterials.filter { mat ->
                when {
                    linkedChapter != null -> mat.chapterId == linkedChapter.id || (mat.chapterId == null && mat.subjectId == linkedChapter.subjectId)
                    resolvedSubject != null -> mat.subjectId == resolvedSubject.id
                    else -> false
                }
            },
            questions = allQuestions.filter { q ->
                when {
                    linkedChapter != null -> q.chapterId == linkedChapter.id
                    resolvedSubject != null -> q.subjectId == resolvedSubject.id
                    else -> false
                }
            },
            onDismiss = { activeStudyItem = null },
            onUpdateItem = onSavePlanItem,
            onToggleQuestionRevised = { q -> onSaveQuestion(q.copy(isRevised = !q.isRevised)) },
            onToggleQuestionImportant = { q -> onSaveQuestion(q.copy(isImportant = !q.isImportant)) },
            onOpenPdf = { uri -> openAttachedPdf(context, uri, onShowMessage) },
            onOpenVaultNotes = {
                activeStudyItem = null
                resolvedSubject?.let { sub ->
                    onOpenSubjectVault(sub.id, SubjectVaultTab.CHAPTERS, linkedChapter?.id)
                }
            },
            onOpenVaultQBank = {
                activeStudyItem = null
                resolvedSubject?.let { sub ->
                    onOpenSubjectVault(sub.id, SubjectVaultTab.QBANK, linkedChapter?.id)
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ExamPlanEditorDialog(
    initial: ExamPlanEntity?,
    initialExtras: ExamPlanExtras = ExamPlanExtras(),
    todayIso: String,
    subjects: List<SubjectEntity>,
    allChapters: List<SubjectChapterEntity>,
    savedExamEvents: List<CalendarEventEntity> = emptyList(),
    existingEvents: List<CalendarEventEntity> = emptyList(),
    lectures: List<TimetableLectureEntity> = emptyList(),
    onDismiss: () -> Unit,
    onSave: (ExamPlanEntity, List<ExamPlanItemEntity>?, ExamPlanExtras) -> Unit
) {
    val ext = LocalLumaColors.current
    val today = remember(todayIso) { runCatching { LocalDate.parse(todayIso) }.getOrElse { LocalDate.now(LumaTime.zone()) } }

    var title by remember { mutableStateOf(initial?.title.orEmpty()) }
    var selectedSubjectId by remember { mutableStateOf(initial?.subjectId) }
    var linkedExamEventId by remember { mutableStateOf(initialExtras.linkedExamEventId) }
    var examDateIso by remember { mutableStateOf(initial?.examDateIso.orEmpty()) }
    var startDateIso by remember { mutableStateOf(initial?.startDateIso?.takeIf { it.isNotBlank() } ?: todayIso) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showStartDatePicker by remember { mutableStateOf(false) }
    var timeLimitLabel by remember { mutableStateOf(initial?.timeLimitLabel.orEmpty()) }
    var notes by remember { mutableStateOf(initial?.notes.orEmpty()) }
    var dailyStudyMinutes by remember { mutableIntStateOf(initial?.dailyStudyMinutes ?: 120) }
    var defaultStartMinute by remember { mutableIntStateOf(initial?.defaultStartMinute ?: (18 * 60)) }
    var dayEndMinute by remember { mutableIntStateOf(initialExtras.dayEndMinute.coerceAtLeast(defaultStartMinute + 30)) }
    var breakMinutes by remember { mutableIntStateOf(initialExtras.breakMinutes) }
    var allowedWeekdays by remember { mutableStateOf(initialExtras.normalizedWeekdays()) }
    var spreadMode by remember { mutableStateOf(initialExtras.spreadMode) }
    var includeExamDay by remember { mutableStateOf(initialExtras.includeExamDay) }
    var respectManualSlots by remember { mutableStateOf(initialExtras.respectManualSlots) }
    var addRevisionBuffer by remember { mutableStateOf(initialExtras.autoRevisionBuffer) }
    var revisionBufferDays by remember { mutableIntStateOf(initialExtras.revisionBufferDays) }
    var addMockBuffer by remember { mutableStateOf(initialExtras.mockBufferEnabled) }
    var syncToTasks by remember { mutableStateOf(initial?.syncToTasks ?: true) }
    var autoMapInitialItems by remember { mutableStateOf(initial == null) }

    // Chapter selection + per-chapter customization when creating a new exam plan
    val availableChapters = remember(allChapters, selectedSubjectId) {
        val base = if (selectedSubjectId != null) allChapters.filter { it.subjectId == selectedSubjectId } else allChapters
        base.sortedWith(compareBy({ it.subjectId }, { it.chapterNumber }, { it.title.lowercase(Locale.US) }))
    }
    var selectAllMode by remember(availableChapters) { mutableStateOf(true) }
    var selectedChapterIds by remember(availableChapters) {
        mutableStateOf(availableChapters.map { it.id }.toSet())
    }
    var chapterDurations by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var chapterPriorities by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var chapterPhases by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var defaultTagsCsv by remember { mutableStateOf("Revision") }

    val subjectsById = remember(subjects) { subjects.associateBy { it.id } }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.96f)
                .fillMaxHeight(0.92f)
                .imePadding(),
            shape = RoundedCornerShape(28.dp),
            color = ext.cardBg,
            border = BorderStroke(1.dp, ext.cardBorder)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (initial == null) "Detailed Exam Plan Maker" else "Edit Exam Plan",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close")
                    }
                }
                LumaDivider()

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (savedExamEvents.isNotEmpty()) {
                        Text("Pick from Saved Exams (optional)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(savedExamEvents.sortedBy { it.dateIso }, key = { it.id }) { ev ->
                                LumaFilterPill(
                                    label = "${ev.title.take(18)} • ${ev.dateIso.takeLast(5)}",
                                    selected = linkedExamEventId == ev.id,
                                    onClick = {
                                        if (linkedExamEventId == ev.id) {
                                            linkedExamEventId = null
                                        } else {
                                            linkedExamEventId = ev.id
                                            if (title.isBlank()) title = ev.title
                                            if (selectedSubjectId == null && ev.subjectId != null) {
                                                selectedSubjectId = ev.subjectId
                                            }
                                            examDateIso = ev.dateIso
                                        }
                                    }
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Exam Title *") },
                        placeholder = { Text("e.g., Mid-Sem 1, OS Viva, GTU Final") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (subjects.isNotEmpty()) {
                        Text("Subject Scope (optional)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            item {
                                LumaFilterPill(
                                    label = "All Subjects",
                                    selected = selectedSubjectId == null,
                                    onClick = { selectedSubjectId = null }
                                )
                            }
                            items(subjects, key = { it.id }) { sub ->
                                LumaFilterPill(
                                    label = sub.code.ifBlank { sub.name.take(16) },
                                    selected = selectedSubjectId == sub.id,
                                    onClick = { selectedSubjectId = sub.id }
                                )
                            }
                        }
                    }

                    // Start & Exam Dates
                    Text("Start Date & Exam Date", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showStartDatePicker = true },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = "Start\n$startDateIso",
                                style = MaterialTheme.typography.labelMedium,
                                textAlign = TextAlign.Center,
                                maxLines = 2
                            )
                        }
                        OutlinedButton(
                            onClick = { showDatePicker = true },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = if (examDateIso.isBlank()) "Exam Date\nOptional" else "Exam\n$examDateIso",
                                style = MaterialTheme.typography.labelMedium,
                                textAlign = TextAlign.Center,
                                maxLines = 2
                            )
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val quickDates = listOf(
                            "No Date" to "",
                            "Tomorrow" to today.plusDays(1).toString(),
                            "+3 Days" to today.plusDays(3).toString(),
                            "+7 Days" to today.plusDays(7).toString(),
                            "+14 Days" to today.plusDays(14).toString(),
                            "+30 Days" to today.plusDays(30).toString()
                        )
                        items(quickDates) { (label, iso) ->
                            LumaFilterPill(
                                label = label,
                                selected = examDateIso == iso,
                                onClick = {
                                    examDateIso = iso
                                    if (iso.isBlank()) linkedExamEventId = null
                                }
                            )
                        }
                    }

                    // Optional Time Limit (actively drives scheduling horizon when no Exam Date is set)
                    Text("Target Time Limit (used if no Exam Date)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("", "1 day", "3 days", "5 days", "1 week", "2 weeks").forEach { preset ->
                            item {
                                LumaFilterPill(
                                    label = preset.ifBlank { "No Limit" },
                                    selected = timeLimitLabel == preset,
                                    onClick = { timeLimitLabel = preset }
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = timeLimitLabel,
                        onValueChange = { timeLimitLabel = it },
                        label = { Text("Custom Time Limit (optional)") },
                        placeholder = { Text("e.g., 4 hours, 10 days, Weekend sprint") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Plan Notes / Strategy (optional)") },
                        minLines = 2,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    LumaDivider()
                    Text("Precise Study Window & Mapping Rules", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    ExamPlanScheduleControls(
                        dailyMinutes = dailyStudyMinutes,
                        onDailyMinutesChange = { dailyStudyMinutes = it },
                        startMinute = defaultStartMinute,
                        onStartMinuteChange = {
                            defaultStartMinute = it
                            if (dayEndMinute <= it + 30) dayEndMinute = (it + 60).coerceAtMost(23 * 60 + 55)
                        },
                        endMinute = dayEndMinute,
                        onEndMinuteChange = { dayEndMinute = it.coerceAtLeast(defaultStartMinute + 30) },
                        breakMinutes = breakMinutes,
                        onBreakMinutesChange = { breakMinutes = it },
                        allowedWeekdays = allowedWeekdays,
                        onAllowedWeekdaysChange = { allowedWeekdays = it },
                        spreadMode = spreadMode,
                        onSpreadModeChange = { spreadMode = it },
                        includeExamDay = includeExamDay,
                        onIncludeExamDayChange = { includeExamDay = it },
                        respectManualSlots = respectManualSlots,
                        onRespectManualSlotsChange = { respectManualSlots = it },
                        showBufferOptions = initial == null,
                        addRevisionBuffer = addRevisionBuffer,
                        onAddRevisionBufferChange = { addRevisionBuffer = it },
                        revisionBufferDays = revisionBufferDays,
                        onRevisionBufferDaysChange = { revisionBufferDays = it },
                        addMockBuffer = addMockBuffer,
                        onAddMockBufferChange = { addMockBuffer = it },
                        syncToTasks = syncToTasks,
                        onSyncToTasksChange = { syncToTasks = it }
                    )

                    if (initial == null && availableChapters.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text("Auto-Map Dates on Create", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                Text("Avoids classes & calendar events automatically", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(checked = autoMapInitialItems, onCheckedChange = { autoMapInitialItems = it })
                        }
                    }

                    // Initial chapter checklist picker with per-chapter duration/phase/priority customization
                    if (initial == null && availableChapters.isNotEmpty()) {
                        LumaDivider()
                        Text(
                            text = "Chapters (${selectedChapterIds.size}/${availableChapters.size} selected)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        LumaSegmentedControl(
                            items = listOf(true, false),
                            selected = selectAllMode,
                            labelFor = { if (it) "Select All" else "Select Manually" },
                            onSelect = { all ->
                                selectAllMode = all
                                selectedChapterIds = if (all) availableChapters.map { it.id }.toSet() else emptySet()
                            }
                        )
                        Text("Bulk Duration Preset (sets all chapters)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(listOf(30, 45, 60, 90, 120)) { mins ->
                                LumaFilterPill(
                                    label = "${mins}m",
                                    selected = false,
                                    onClick = {
                                        chapterDurations = availableChapters.associate { it.id to mins }
                                    }
                                )
                            }
                        }
                        Text("Default Tags for Selected Chapters", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(EXAM_PLANNER_TAGS) { tag ->
                                val active = parsePlanTags(defaultTagsCsv).any { it.equals(tag, ignoreCase = true) }
                                LumaFilterPill(
                                    label = tag,
                                    selected = active,
                                    onClick = { defaultTagsCsv = togglePlanTag(defaultTagsCsv, tag) }
                                )
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            availableChapters.forEach { ch ->
                                val checked = ch.id in selectedChapterIds
                                val chDur = chapterDurations[ch.id] ?: 60
                                val chPrio = chapterPriorities[ch.id] ?: "MEDIUM"
                                val chPhase = chapterPhases[ch.id] ?: "STUDY"
                                val subName = subjectsById[ch.subjectId]?.code?.ifBlank { subjectsById[ch.subjectId]?.name }.orEmpty()
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (checked) MaterialTheme.colorScheme.primary.copy(alpha = 0.08f) else ext.cardSoftBg,
                                    border = BorderStroke(
                                        1.dp,
                                        if (checked) MaterialTheme.colorScheme.primary.copy(alpha = 0.4f) else ext.cardBorder
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable {
                                            selectAllMode = false
                                            selectedChapterIds = if (checked) selectedChapterIds - ch.id else selectedChapterIds + ch.id
                                        }
                                ) {
                                    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Checkbox(
                                                checked = checked,
                                                onCheckedChange = { isChecked ->
                                                    selectAllMode = false
                                                    selectedChapterIds = if (isChecked) selectedChapterIds + ch.id else selectedChapterIds - ch.id
                                                }
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "Ch ${ch.chapterNumber}: ${ch.title}",
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                                if (subName.isNotBlank() || ch.pdfUri.isNotBlank()) {
                                                    Text(
                                                        text = listOfNotNull(
                                                            subName.takeIf { it.isNotBlank() },
                                                            if (ch.pdfUri.isNotBlank()) "PDF attached" else null
                                                        ).joinToString(" • "),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                        }
                                        if (checked) {
                                            FlowRow(
                                                modifier = Modifier.padding(start = 12.dp),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                val durOptions = listOf(30, 45, 60, 90, 120)
                                                LumaFilterPill(
                                                    label = "${chDur}m",
                                                    selected = true,
                                                    onClick = {
                                                        val next = durOptions[(durOptions.indexOf(chDur) + 1) % durOptions.size]
                                                        chapterDurations = chapterDurations + (ch.id to next)
                                                    }
                                                )
                                                LumaFilterPill(
                                                    label = ExamPrepScheduleEngine.priorityLabel(chPrio),
                                                    selected = chPrio == "HIGH",
                                                    onClick = {
                                                        val list = ExamPrepScheduleEngine.PRIORITIES
                                                        val next = list[(list.indexOf(chPrio) + 1) % list.size]
                                                        chapterPriorities = chapterPriorities + (ch.id to next)
                                                    }
                                                )
                                                LumaFilterPill(
                                                    label = ExamPrepScheduleEngine.phaseLabel(chPhase),
                                                    selected = chPhase != "STUDY",
                                                    onClick = {
                                                        val list = ExamPrepScheduleEngine.PHASES
                                                        val next = list[(list.indexOf(chPhase) + 1) % list.size]
                                                        chapterPhases = chapterPhases + (ch.id to next)
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                LumaDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        enabled = title.trim().isNotEmpty(),
                        onClick = {
                            val planId = initial?.id ?: "eplan_${UUID.randomUUID().toString().take(10)}"
                            val plan = ExamPlanEntity(
                                id = planId,
                                title = title.trim(),
                                subjectId = selectedSubjectId,
                                examDateIso = examDateIso.trim().ifBlank { null },
                                timeLimitLabel = timeLimitLabel.trim(),
                                notes = notes.trim(),
                                dailyStudyMinutes = dailyStudyMinutes,
                                defaultStartMinute = defaultStartMinute,
                                syncToTasks = syncToTasks,
                                startDateIso = startDateIso.ifBlank { todayIso },
                                createdAt = initial?.createdAt ?: System.currentTimeMillis()
                            )
                            val nextExtras = initialExtras.copy(
                                linkedExamEventId = linkedExamEventId,
                                dayEndMinute = dayEndMinute,
                                breakMinutes = breakMinutes,
                                allowedWeekdays = allowedWeekdays.sorted(),
                                spreadMode = spreadMode,
                                includeExamDay = includeExamDay,
                                respectManualSlots = respectManualSlots,
                                autoRevisionBuffer = addRevisionBuffer,
                                revisionBufferDays = revisionBufferDays,
                                mockBufferEnabled = addMockBuffer
                            )
                            val rawInitialItems = if (initial == null) {
                                val chapterItems = availableChapters.filter { it.id in selectedChapterIds }.mapIndexed { idx, ch ->
                                    ExamPlanItemEntity(
                                        id = "epitem_${UUID.randomUUID().toString().take(10)}",
                                        planId = planId,
                                        itemType = "CHAPTER",
                                        subjectId = ch.subjectId,
                                        chapterId = ch.id,
                                        title = "Ch ${ch.chapterNumber}: ${ch.title}",
                                        isChecked = false,
                                        tagsCsv = defaultTagsCsv,
                                        sortOrder = idx + 1,
                                        estimatedMinutes = chapterDurations[ch.id] ?: 60,
                                        priority = chapterPriorities[ch.id] ?: "MEDIUM",
                                        phase = chapterPhases[ch.id] ?: "STUDY"
                                    )
                                }
                                val buffers = ExamPrepScheduleEngine.buildRevisionAndMockBufferItems(
                                    plan = plan,
                                    existingItems = chapterItems,
                                    includeRevision = addRevisionBuffer,
                                    revisionDays = revisionBufferDays,
                                    includeMock = addMockBuffer
                                )
                                chapterItems + buffers
                            } else null
                            val initialItems = if (rawInitialItems != null && autoMapInitialItems && rawInitialItems.isNotEmpty()) {
                                val busy = buildClientBusyIntervals(
                                    excludePlanId = planId,
                                    todayIso = todayIso,
                                    startDateIso = plan.startDateIso,
                                    examDateIso = plan.examDateIso,
                                    existingEvents = existingEvents,
                                    lectures = lectures,
                                    otherPlanItems = emptyList()
                                )
                                ExamPrepScheduleEngine.autoSchedulePlanDetailed(
                                    plan = plan,
                                    items = rawInitialItems,
                                    todayIso = todayIso,
                                    config = ExamPrepScheduleConfig(
                                        startDateIso = plan.startDateIso,
                                        examDateIso = plan.examDateIso,
                                        timeLimitLabel = plan.timeLimitLabel,
                                        dailyStudyMinutes = dailyStudyMinutes,
                                        dayStartMinute = defaultStartMinute,
                                        dayEndMinute = dayEndMinute,
                                        breakMinutes = breakMinutes,
                                        allowedWeekdays = allowedWeekdays,
                                        spreadMode = spreadMode,
                                        includeExamDay = includeExamDay,
                                        respectManualSlots = respectManualSlots,
                                        pinnedItemIds = emptySet(),
                                        busyIntervalsByDate = busy
                                    )
                                ).items
                            } else rawInitialItems
                            onSave(plan, initialItems, nextExtras)
                        },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(if (initial == null) "Create Plan" else "Save Plan")
                    }
                }
            }
        }
    }

    if (showStartDatePicker) {
        val initialMillis = remember(startDateIso, today) {
            val parsed = runCatching { LocalDate.parse(startDateIso) }.getOrNull() ?: today
            parsed.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }
        val state = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { showStartDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        state.selectedDateMillis?.let { millis ->
                            startDateIso = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate().toString()
                        }
                        showStartDatePicker = false
                    }
                ) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showStartDatePicker = false }) { Text("Cancel") } }
        ) { DatePicker(state = state) }
    }

    if (showDatePicker) {
        val initialMillis = remember(examDateIso, today) {
            val parsed = runCatching { LocalDate.parse(examDateIso) }.getOrNull() ?: today
            parsed.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { millis ->
                            examDateIso = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate().toString()
                        }
                        showDatePicker = false
                    }
                ) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("Cancel") }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }
}

@Composable
private fun AddChaptersToPlanDialog(
    plan: ExamPlanEntity,
    existingChapterIds: Set<String>,
    existingCount: Int,
    subjects: List<SubjectEntity>,
    allChapters: List<SubjectChapterEntity>,
    allQuestions: List<SubjectQuestionEntity>,
    onDismiss: () -> Unit,
    onAddItems: (List<ExamPlanItemEntity>) -> Unit
) {
    val ext = LocalLumaColors.current
    var filterSubjectId by remember { mutableStateOf(plan.subjectId) }
    val candidates = remember(allChapters, existingChapterIds, filterSubjectId) {
        allChapters
            .filter { it.id !in existingChapterIds && (filterSubjectId == null || it.subjectId == filterSubjectId) }
            .sortedWith(compareBy({ it.subjectId }, { it.chapterNumber }, { it.title.lowercase(Locale.US) }))
    }
    var selectedIds by remember(candidates) { mutableStateOf<Set<String>>(emptySet()) }
    var tagsCsv by remember { mutableStateOf("Revision") }
    val subjectsById = remember(subjects) { subjects.associateBy { it.id } }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        containerColor = ext.cardBg,
        title = { Text("Add Chapters to Plan", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (subjects.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            LumaFilterPill(
                                label = "All Subjects",
                                selected = filterSubjectId == null,
                                onClick = { filterSubjectId = null }
                            )
                        }
                        items(subjects, key = { it.id }) { sub ->
                            LumaFilterPill(
                                label = sub.code.ifBlank { sub.name.take(14) },
                                selected = filterSubjectId == sub.id,
                                onClick = { filterSubjectId = sub.id }
                            )
                        }
                    }
                }

                if (candidates.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LumaTonalButton(
                            text = "Select All (${candidates.size})",
                            onClick = { selectedIds = candidates.map { it.id }.toSet() },
                            modifier = Modifier.weight(1f)
                        )
                        LumaSecondaryButton(
                            text = "Clear",
                            onClick = { selectedIds = emptySet() },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Text("Tags for added chapters", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(EXAM_PLANNER_TAGS) { tag ->
                            val active = parsePlanTags(tagsCsv).any { it.equals(tag, ignoreCase = true) }
                            LumaFilterPill(
                                label = tag,
                                selected = active,
                                onClick = { tagsCsv = togglePlanTag(tagsCsv, tag) }
                            )
                        }
                    }
                    candidates.forEach { ch ->
                        val checked = ch.id in selectedIds
                        val qCount = allQuestions.count { it.chapterId == ch.id }
                        val subLabel = subjectsById[ch.subjectId]?.code?.ifBlank { subjectsById[ch.subjectId]?.name }.orEmpty()
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (checked) MaterialTheme.colorScheme.primary.copy(alpha = 0.08f) else ext.cardSoftBg,
                            border = BorderStroke(1.dp, if (checked) MaterialTheme.colorScheme.primary else ext.cardBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    selectedIds = if (checked) selectedIds - ch.id else selectedIds + ch.id
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { isChecked ->
                                        selectedIds = if (isChecked) selectedIds + ch.id else selectedIds - ch.id
                                    }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Ch ${ch.chapterNumber}: ${ch.title}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        text = listOfNotNull(
                                            subLabel.takeIf { it.isNotBlank() },
                                            if (ch.pdfUri.isNotBlank()) "PDF" else null,
                                            if (qCount > 0) "$qCount Qs" else null
                                        ).joinToString(" • "),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                } else {
                    Text(
                        text = "All chapters for this subject are already in this plan, or no chapters have been added yet. Open any subject in Attendance → Study Vault to create chapters.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = selectedIds.isNotEmpty(),
                onClick = {
                    val items = candidates.filter { it.id in selectedIds }.mapIndexed { idx, ch ->
                        ExamPlanItemEntity(
                            id = "epitem_${UUID.randomUUID().toString().take(10)}",
                            planId = plan.id,
                            itemType = "CHAPTER",
                            subjectId = ch.subjectId,
                            chapterId = ch.id,
                            title = "Ch ${ch.chapterNumber}: ${ch.title}",
                            isChecked = false,
                            tagsCsv = tagsCsv,
                            sortOrder = existingCount + idx + 1
                        )
                    }
                    onAddItems(items)
                },
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Add (${selectedIds.size})")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExamPlanTopicEditorDialog(
    plan: ExamPlanEntity,
    initial: ExamPlanItemEntity?,
    todayIso: String = LocalDate.now(LumaTime.zone()).toString(),
    prefillSubjectId: String? = null,
    prefillChapterId: String? = null,
    nextSortOrder: Int,
    subjects: List<SubjectEntity>,
    allChapters: List<SubjectChapterEntity>,
    onDismiss: () -> Unit,
    onSave: (ExamPlanItemEntity) -> Unit
) {
    val ext = LocalLumaColors.current
    val today = remember(todayIso) { runCatching { LocalDate.parse(todayIso) }.getOrElse { LocalDate.now(LumaTime.zone()) } }
    var title by remember { mutableStateOf(initial?.title.orEmpty()) }
    var subjectId by remember { mutableStateOf(initial?.subjectId ?: prefillSubjectId ?: plan.subjectId) }
    var chapterId by remember { mutableStateOf(initial?.chapterId ?: prefillChapterId) }
    var tagsCsv by remember { mutableStateOf(initial?.tagsCsv ?: "Practice") }
    var customTagInput by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf(initial?.notes.orEmpty()) }

    var scheduledDateIso by remember { mutableStateOf(initial?.scheduledDateIso.orEmpty()) }
    var startTimeMinutes by remember { mutableIntStateOf(initial?.startTimeMinutes ?: plan.defaultStartMinute) }
    var estimatedMinutes by remember { mutableIntStateOf(initial?.estimatedMinutes ?: 60) }
    var endTimeMinutes by remember {
        mutableIntStateOf(
            initial?.endTimeMinutes ?: (startTimeMinutes + estimatedMinutes).coerceAtMost(23 * 60 + 55)
        )
    }
    var priority by remember { mutableStateOf(initial?.priority ?: "MEDIUM") }
    var phase by remember { mutableStateOf(initial?.phase ?: "STUDY") }
    var showDatePicker by remember { mutableStateOf(false) }
    var showStartTimePicker by remember { mutableStateOf(false) }
    var showEndTimePicker by remember { mutableStateOf(false) }

    val subjectChapters = remember(allChapters, subjectId) {
        if (subjectId == null) emptyList()
        else allChapters.filter { it.subjectId == subjectId }.sortedBy { it.chapterNumber }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        containerColor = ext.cardBg,
        title = { Text(if (initial == null) "Add Study Session" else "Edit Study Session", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Topic / Chapter Title *") },
                    placeholder = { Text("e.g., Banker's Algorithm Numericals") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                // Study Phase & Priority
                Text("Study Phase", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(ExamPrepScheduleEngine.PHASES) { p ->
                        LumaFilterPill(
                            label = ExamPrepScheduleEngine.phaseLabel(p),
                            selected = phase.equals(p, ignoreCase = true),
                            onClick = { phase = p }
                        )
                    }
                }

                Text("Priority", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ExamPrepScheduleEngine.PRIORITIES.forEach { pr ->
                        LumaFilterPill(
                            label = ExamPrepScheduleEngine.priorityLabel(pr),
                            selected = priority.equals(pr, ignoreCase = true),
                            onClick = { priority = pr }
                        )
                    }
                }

                // Scheduled Date & Session Slot (Synced to Tasks & Calendar)
                LumaDivider()
                Text("Scheduled Date & Session Slot", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val quickDates = listOf(
                        "Unscheduled" to "",
                        "Today" to today.toString(),
                        "Tomorrow" to today.plusDays(1).toString(),
                        "+2 Days" to today.plusDays(2).toString(),
                        "+3 Days" to today.plusDays(3).toString()
                    )
                    items(quickDates) { (label, iso) ->
                        LumaFilterPill(
                            label = label,
                            selected = scheduledDateIso == iso,
                            onClick = { scheduledDateIso = iso }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { showDatePicker = true },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.CalendarMonth, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (scheduledDateIso.isBlank()) "Pick Date" else scheduledDateIso, maxLines = 1)
                    }
                    if (scheduledDateIso.isNotBlank()) {
                        IconButton(onClick = { scheduledDateIso = "" }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear date", modifier = Modifier.size(16.dp))
                        }
                    }
                }

                Text("Duration (${estimatedMinutes}m)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(listOf(30, 45, 60, 90, 120)) { mins ->
                        LumaFilterPill(
                            label = if (mins >= 60 && mins % 60 == 0) "${mins / 60}h" else "${mins}m",
                            selected = estimatedMinutes == mins,
                            onClick = {
                                estimatedMinutes = mins
                                endTimeMinutes = (startTimeMinutes + mins).coerceAtMost(23 * 60 + 59)
                            }
                        )
                    }
                }

                if (scheduledDateIso.isNotBlank()) {
                    Text(
                        "Exact Session Timing",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showStartTimePicker = true },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Schedule, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Start: ${LumaScoring.formatClock(startTimeMinutes)}", maxLines = 1, style = MaterialTheme.typography.labelMedium)
                        }
                        OutlinedButton(
                            onClick = { showEndTimePicker = true },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Schedule, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("End: ${LumaScoring.formatClock(endTimeMinutes)}", maxLines = 1, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(listOf(6 * 60, 8 * 60, 10 * 60, 14 * 60, 16 * 60, 18 * 60, 19 * 60, 20 * 60, 21 * 60)) { min ->
                            LumaFilterPill(
                                label = LumaScoring.formatClock(min),
                                selected = startTimeMinutes == min,
                                onClick = {
                                    startTimeMinutes = min
                                    endTimeMinutes = (min + estimatedMinutes).coerceAtMost(23 * 60 + 59)
                                }
                            )
                        }
                    }
                }

                LumaDivider()
                Text("Practice & Revision Tags", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(EXAM_PLANNER_TAGS) { tag ->
                        val active = parsePlanTags(tagsCsv).any { it.equals(tag, ignoreCase = true) }
                        LumaFilterPill(
                            label = tag,
                            selected = active,
                            onClick = { tagsCsv = togglePlanTag(tagsCsv, tag) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = customTagInput,
                        onValueChange = { customTagInput = it },
                        label = { Text("Custom tag") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    )
                    LumaTonalButton(
                        text = "Add",
                        onClick = {
                            val clean = customTagInput.trim()
                            if (clean.isNotBlank()) {
                                val current = parsePlanTags(tagsCsv)
                                if (current.none { it.equals(clean, ignoreCase = true) }) {
                                    tagsCsv = (current + clean).joinToString(", ")
                                }
                                customTagInput = ""
                            }
                        }
                    )
                }

                if (subjects.isNotEmpty()) {
                    Text("Link Subject (for Notes & Q-Bank)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            LumaFilterPill(
                                label = "None",
                                selected = subjectId == null,
                                onClick = { subjectId = null; chapterId = null }
                            )
                        }
                        items(subjects, key = { it.id }) { sub ->
                            LumaFilterPill(
                                label = sub.code.ifBlank { sub.name.take(14) },
                                selected = subjectId == sub.id,
                                onClick = {
                                    subjectId = sub.id
                                    if (allChapters.none { it.id == chapterId && it.subjectId == sub.id }) chapterId = null
                                }
                            )
                        }
                    }
                }

                if (subjectChapters.isNotEmpty()) {
                    Text("Link Chapter (optional)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            LumaFilterPill(
                                label = "All Subject",
                                selected = chapterId == null,
                                onClick = { chapterId = null }
                            )
                        }
                        items(subjectChapters, key = { it.id }) { ch ->
                            LumaFilterPill(
                                label = "Ch ${ch.chapterNumber}",
                                selected = chapterId == ch.id,
                                onClick = { chapterId = ch.id }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Quick Notes / Formulas (optional)") },
                    minLines = 2,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = title.trim().isNotEmpty(),
                onClick = {
                    val cleanDate = scheduledDateIso.trim().ifBlank { null }
                    val resolvedStart = if (cleanDate != null) startTimeMinutes else null
                    val resolvedEnd = if (resolvedStart != null) endTimeMinutes.coerceAtLeast(resolvedStart + 15).coerceAtMost(23 * 60 + 59) else null
                    val id = initial?.id ?: "epitem_${UUID.randomUUID().toString().take(10)}"
                    onSave(
                        ExamPlanItemEntity(
                            id = id,
                            planId = plan.id,
                            itemType = initial?.itemType ?: "TOPIC",
                            subjectId = subjectId,
                            chapterId = chapterId,
                            title = title.trim(),
                            isChecked = initial?.isChecked ?: false,
                            tagsCsv = tagsCsv,
                            notes = notes.trim(),
                            sortOrder = initial?.sortOrder ?: nextSortOrder,
                            scheduledDateIso = cleanDate,
                            startTimeMinutes = resolvedStart,
                            endTimeMinutes = resolvedEnd,
                            estimatedMinutes = estimatedMinutes,
                            priority = priority,
                            phase = phase,
                            linkedCalendarEventId = initial?.linkedCalendarEventId ?: if (cleanDate != null) ExamPrepScheduleEngine.linkedEventIdFor(id) else null
                        )
                    )
                },
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )

    if (showDatePicker) {
        val initialMillis = remember(scheduledDateIso, today) {
            val parsed = runCatching { LocalDate.parse(scheduledDateIso) }.getOrNull() ?: today
            parsed.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { millis ->
                            scheduledDateIso = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate().toString()
                        }
                        showDatePicker = false
                    }
                ) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("Cancel") }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    if (showStartTimePicker) {
        val tpState = rememberTimePickerState(
            initialHour = (startTimeMinutes / 60).coerceIn(0, 23),
            initialMinute = (startTimeMinutes % 60).coerceIn(0, 59),
            is24Hour = false
        )
        AlertDialog(
            onDismissRequest = { showStartTimePicker = false },
            title = { Text("Start Time", fontWeight = FontWeight.Bold) },
            text = { TimePicker(state = tpState) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val picked = tpState.hour * 60 + tpState.minute
                        startTimeMinutes = picked
                        endTimeMinutes = (picked + estimatedMinutes).coerceAtMost(23 * 60 + 59)
                        showStartTimePicker = false
                    }
                ) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showStartTimePicker = false }) { Text("Cancel") }
            }
        )
    }

    if (showEndTimePicker) {
        val tpState = rememberTimePickerState(
            initialHour = (endTimeMinutes / 60).coerceIn(0, 23),
            initialMinute = (endTimeMinutes % 60).coerceIn(0, 59),
            is24Hour = false
        )
        AlertDialog(
            onDismissRequest = { showEndTimePicker = false },
            title = { Text("End Time", fontWeight = FontWeight.Bold) },
            text = { TimePicker(state = tpState) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val picked = (tpState.hour * 60 + tpState.minute).coerceAtLeast(startTimeMinutes + 15).coerceAtMost(23 * 60 + 59)
                        endTimeMinutes = picked
                        estimatedMinutes = (picked - startTimeMinutes).coerceIn(15, 360)
                        showEndTimePicker = false
                    }
                ) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showEndTimePicker = false }) { Text("Cancel") }
            }
        )
    }
}

/** Fast one-tap exact Date + Start/End Session Time mapper for any chapter or topic. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SessionSlotPickerDialog(
    item: ExamPlanItemEntity,
    plan: ExamPlanEntity,
    todayIso: String = LocalDate.now(LumaTime.zone()).toString(),
    initialPinned: Boolean = false,
    onDismiss: () -> Unit,
    onSaveSlot: (dateIso: String?, startMinutes: Int?, endMinutes: Int?, durationMinutes: Int, pinned: Boolean) -> Unit
) {
    val ext = LocalLumaColors.current
    val today = remember(todayIso) { runCatching { LocalDate.parse(todayIso) }.getOrElse { LocalDate.now(LumaTime.zone()) } }
    var dateIso by remember { mutableStateOf(item.scheduledDateIso ?: today.toString()) }
    var startMin by remember { mutableIntStateOf(item.startTimeMinutes ?: plan.defaultStartMinute) }
    var durationMin by remember { mutableIntStateOf(item.estimatedMinutes.coerceIn(15, 360)) }
    var endMin by remember { mutableIntStateOf(item.endTimeMinutes ?: (startMin + durationMin).coerceAtMost(23 * 60 + 59)) }
    var pinned by remember { mutableStateOf(initialPinned) }
    var showDate by remember { mutableStateOf(false) }
    var showStart by remember { mutableStateOf(false) }
    var showEnd by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(26.dp),
        containerColor = ext.cardBg,
        title = {
            Column {
                Text("Map Exact Session Slot", fontWeight = FontWeight.Bold)
                Text(
                    item.title,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(
                        listOf(
                            "Today" to today.toString(),
                            "Tomorrow" to today.plusDays(1).toString(),
                            "+2d" to today.plusDays(2).toString(),
                            "+3d" to today.plusDays(3).toString(),
                            "+7d" to today.plusDays(7).toString()
                        )
                    ) { (lbl, iso) ->
                        LumaFilterPill(
                            label = lbl,
                            selected = dateIso == iso,
                            onClick = { dateIso = iso }
                        )
                    }
                }
                OutlinedButton(
                    onClick = { showDate = true },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.CalendarMonth, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Date: $dateIso")
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { showStart = true },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            "Start\n${LumaScoring.formatClock(startMin)}",
                            style = MaterialTheme.typography.labelMedium,
                            textAlign = TextAlign.Center
                        )
                    }
                    OutlinedButton(
                        onClick = { showEnd = true },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            "End\n${LumaScoring.formatClock(endMin)}",
                            style = MaterialTheme.typography.labelMedium,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                Text(
                    "Duration: ${durationMin} min${if (plan.syncToTasks) " • Syncs to Calendar" else ""}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(listOf(15, 30, 45, 60, 90, 120, 180, 240)) { mins ->
                        LumaFilterPill(
                            label = if (mins >= 60 && mins % 60 == 0) "${mins / 60}h" else "${mins}m",
                            selected = durationMin == mins,
                            onClick = {
                                durationMin = mins
                                endMin = (startMin + mins).coerceAtMost(23 * 60 + 59)
                            }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Lock Slot on Re-Map", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Text("Keep this exact date & time when auto-scheduling", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = pinned, onCheckedChange = { pinned = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSaveSlot(dateIso, startMin, endMin, durationMin, pinned) },
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Save Slot")
            }
        },
        dismissButton = {
            Row {
                if (!item.scheduledDateIso.isNullOrBlank()) {
                    TextButton(onClick = { onSaveSlot(null, null, null, durationMin, false) }) {
                        Text("Unschedule", color = ext.danger)
                    }
                }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    )

    if (showDate) {
        val initMs = remember(dateIso, today) {
            (runCatching { LocalDate.parse(dateIso) }.getOrNull() ?: today)
                .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }
        val ds = rememberDatePickerState(initialSelectedDateMillis = initMs)
        DatePickerDialog(
            onDismissRequest = { showDate = false },
            confirmButton = {
                TextButton(onClick = {
                    ds.selectedDateMillis?.let { ms ->
                        dateIso = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate().toString()
                    }
                    showDate = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showDate = false }) { Text("Cancel") } }
        ) { DatePicker(state = ds) }
    }
    if (showStart) {
        val tp = rememberTimePickerState((startMin / 60).coerceIn(0, 23), (startMin % 60).coerceIn(0, 59), false)
        AlertDialog(
            onDismissRequest = { showStart = false },
            title = { Text("Start Time", fontWeight = FontWeight.Bold) },
            text = { TimePicker(state = tp) },
            confirmButton = {
                TextButton(onClick = {
                    startMin = tp.hour * 60 + tp.minute
                    endMin = (startMin + durationMin).coerceAtMost(23 * 60 + 59)
                    showStart = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showStart = false }) { Text("Cancel") } }
        )
    }
    if (showEnd) {
        val tp = rememberTimePickerState((endMin / 60).coerceIn(0, 23), (endMin % 60).coerceIn(0, 59), false)
        AlertDialog(
            onDismissRequest = { showEnd = false },
            title = { Text("End Time", fontWeight = FontWeight.Bold) },
            text = { TimePicker(state = tp) },
            confirmButton = {
                TextButton(onClick = {
                    endMin = (tp.hour * 60 + tp.minute).coerceAtLeast(startMin + 15).coerceAtMost(23 * 60 + 59)
                    durationMin = (endMin - startMin).coerceIn(15, 360)
                    showEnd = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showEnd = false }) { Text("Cancel") } }
        )
    }
}

private fun formatExamPlanDayHeader(dateIso: String, todayIso: String): String {
    if (dateIso.isBlank()) return "Unscheduled Sessions"
    val date = runCatching { LocalDate.parse(dateIso) }.getOrNull() ?: return dateIso
    val today = runCatching { LocalDate.parse(todayIso) }.getOrNull() ?: LocalDate.now(LumaTime.zone())
    val formatted = date.format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US))
    return when (ChronoUnit.DAYS.between(today, date).toInt()) {
        0 -> "Today • $formatted"
        1 -> "Tomorrow • $formatted"
        -1 -> "Yesterday (Overdue) • $formatted"
        in Int.MIN_VALUE..-2 -> "Overdue • $formatted"
        else -> formatted
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExamPlanSessionItemCard(
    item: ExamPlanItemEntity,
    plan: ExamPlanEntity,
    subjectsById: Map<String, SubjectEntity>,
    chaptersById: Map<String, SubjectChapterEntity>,
    allMaterials: List<ChapterMaterialEntity>,
    allQuestions: List<SubjectQuestionEntity>,
    todayIso: String,
    isPinned: Boolean = false,
    onTogglePinned: () -> Unit = {},
    onOpenStudy: () -> Unit,
    onToggleChecked: (Boolean) -> Unit,
    onQuickMapSlot: () -> Unit = {},
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val ext = LocalLumaColors.current
    val chap = item.chapterId?.let { chaptersById[it] }
    val sub = (item.subjectId ?: chap?.subjectId)?.let { subjectsById[it] }
    val itemQuestionsCount = remember(allQuestions, item.chapterId, sub?.id) {
        when {
            item.chapterId != null -> allQuestions.count { it.chapterId == item.chapterId }
            sub != null -> allQuestions.count { it.subjectId == sub.id }
            else -> 0
        }
    }
    val itemHasPdf = !chap?.pdfUri.isNullOrBlank() || allMaterials.any {
        (item.chapterId != null && it.chapterId == item.chapterId && it.uri.isNotBlank()) ||
            (item.chapterId == null && sub != null && it.subjectId == sub.id && it.uri.isNotBlank())
    }
    val tags = remember(item.tagsCsv) { parsePlanTags(item.tagsCsv) }
    val isOverdue = !item.isChecked && !item.scheduledDateIso.isNullOrBlank() && item.scheduledDateIso < todayIso
    val priorityColor = when (item.priority.uppercase()) {
        "HIGH" -> ext.danger
        "LOW" -> ext.success
        else -> ext.warning
    }

    LumaCard(
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onOpenStudy),
        contentPadding = PaddingValues(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Checkbox(
                checked = item.isChecked,
                onCheckedChange = onToggleChecked
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = priorityColor.copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = ExamPrepScheduleEngine.phaseLabel(item.phase).uppercase(Locale.US),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = priorityColor,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    item {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.11f)
                        ) {
                            Text(
                                text = "${item.estimatedMinutes}m",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    if (sub != null) {
                        item {
                            Text(
                                text = sub.code.ifBlank { sub.name },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    textDecoration = if (item.isChecked) TextDecoration.LineThrough else TextDecoration.None,
                    color = if (item.isChecked) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                )

                // Session Date & Time Slot pill (one-tap exact mapper!)
                if (!item.scheduledDateIso.isNullOrBlank()) {
                    val slotText = buildString {
                        append(item.scheduledDateIso)
                        if (item.startTimeMinutes != null) {
                            append(" • ")
                            append(LumaScoring.formatClock(item.startTimeMinutes))
                            if (item.endTimeMinutes != null) {
                                append(" – ")
                                append(LumaScoring.formatClock(item.endTimeMinutes))
                            }
                        }
                        if (plan.syncToTasks) append(" • In Tasks")
                    }
                    Surface(
                        onClick = onQuickMapSlot,
                        shape = RoundedCornerShape(8.dp),
                        color = (if (isOverdue) ext.danger else MaterialTheme.colorScheme.primary).copy(alpha = 0.11f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Schedule,
                                contentDescription = null,
                                tint = if (isOverdue) ext.danger else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = slotText,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                fontWeight = FontWeight.SemiBold,
                                color = if (isOverdue) ext.danger else MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                } else {
                    Surface(
                        onClick = onQuickMapSlot,
                        shape = RoundedCornerShape(8.dp),
                        color = ext.stoneButtonBg,
                        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.30f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.EventAvailable,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "Map Exact Date & Time",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                if (item.notes.isNotBlank()) {
                    Text(
                        text = item.notes,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (itemHasPdf) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(7.dp),
                                color = ext.success.copy(alpha = 0.14f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, tint = ext.success, modifier = Modifier.size(12.dp))
                                    Text("PDF Notes", style = MaterialTheme.typography.labelSmall, color = ext.success, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                    if (itemQuestionsCount > 0) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(7.dp),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.13f)
                            ) {
                                Text(
                                    text = "Q-Bank ($itemQuestionsCount)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                    items(tags) { tag ->
                        Surface(
                            shape = RoundedCornerShape(7.dp),
                            color = ext.heroSageBg
                        ) {
                            Text(
                                text = "#$tag",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (!item.scheduledDateIso.isNullOrBlank()) {
                TextButton(
                    onClick = onTogglePinned,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier.heightIn(min = 32.dp)
                ) {
                    Icon(
                        imageVector = if (isPinned) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                        tint = if (isPinned) ext.warning else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (isPinned) "Locked" else "Lock Slot",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isPinned) ext.warning else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            TextButton(
                onClick = onQuickMapSlot,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                modifier = Modifier.heightIn(min = 32.dp)
            ) {
                Icon(Icons.Rounded.Schedule, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("Date/Time", style = MaterialTheme.typography.labelSmall)
            }
            TextButton(
                onClick = onEdit,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                modifier = Modifier.heightIn(min = 32.dp)
            ) {
                Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("Edit", style = MaterialTheme.typography.labelSmall)
            }
            TextButton(
                onClick = onDelete,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                modifier = Modifier.heightIn(min = 32.dp)
            ) {
                Icon(
                    Icons.Rounded.DeleteOutline,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = MaterialTheme.colorScheme.error
                )
                Spacer(Modifier.width(4.dp))
                Text("Delete", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun AutoScheduleExamPlanDialog(
    plan: ExamPlanEntity,
    items: List<ExamPlanItemEntity>,
    extras: ExamPlanExtras,
    todayIso: String,
    existingEvents: List<CalendarEventEntity>,
    lectures: List<TimetableLectureEntity>,
    otherPlanItems: List<ExamPlanItemEntity>,
    onDismiss: () -> Unit,
    onConfirm: (
        startDateIso: String?,
        dailyStudyMinutes: Int,
        defaultStartMinute: Int,
        syncToTasks: Boolean,
        nextExtras: ExamPlanExtras,
        addRevisionBuffer: Boolean,
        revisionBufferDays: Int,
        addMockBuffer: Boolean
    ) -> Unit
) {
    val ext = LocalLumaColors.current
    val today = remember(todayIso) { runCatching { LocalDate.parse(todayIso) }.getOrElse { LocalDate.now(LumaTime.zone()) } }
    var startDateIso by remember { mutableStateOf(plan.startDateIso?.takeIf { it >= todayIso } ?: todayIso) }
    var dailyMinutes by remember { mutableIntStateOf(plan.dailyStudyMinutes.coerceIn(30, 720)) }
    var startMinute by remember { mutableIntStateOf(plan.defaultStartMinute.coerceIn(4 * 60, 22 * 60 + 30)) }
    var endMinute by remember { mutableIntStateOf(extras.dayEndMinute.coerceAtLeast(startMinute + 30)) }
    var breakMinutes by remember { mutableIntStateOf(extras.breakMinutes) }
    var allowedWeekdays by remember { mutableStateOf(extras.normalizedWeekdays()) }
    var spreadMode by remember { mutableStateOf(extras.spreadMode) }
    var includeExamDay by remember { mutableStateOf(extras.includeExamDay) }
    var respectManualSlots by remember { mutableStateOf(extras.respectManualSlots) }
    var addRevisionBuffer by remember { mutableStateOf(false) }
    var revisionBufferDays by remember { mutableIntStateOf(extras.revisionBufferDays) }
    var addMockBuffer by remember { mutableStateOf(false) }
    var syncToTasks by remember { mutableStateOf(plan.syncToTasks) }
    var showStartPicker by remember { mutableStateOf(false) }

    val pendingCount = items.count { !it.isChecked }
    val previewResult = remember(
        plan, items, startDateIso, dailyMinutes, startMinute, endMinute, breakMinutes,
        allowedWeekdays, spreadMode, includeExamDay, respectManualSlots,
        addRevisionBuffer, revisionBufferDays, addMockBuffer, extras.pinnedItemIds,
        existingEvents, lectures, otherPlanItems
    ) {
        val candidateItems = items + ExamPrepScheduleEngine.buildRevisionAndMockBufferItems(
            plan = plan,
            existingItems = items,
            includeRevision = addRevisionBuffer,
            revisionDays = revisionBufferDays,
            includeMock = addMockBuffer
        )
        val busy = buildClientBusyIntervals(
            excludePlanId = plan.id,
            todayIso = todayIso,
            startDateIso = startDateIso,
            examDateIso = plan.examDateIso,
            existingEvents = existingEvents,
            lectures = lectures,
            otherPlanItems = otherPlanItems
        )
        ExamPrepScheduleEngine.autoSchedulePlanDetailed(
            plan = plan.copy(
                startDateIso = startDateIso,
                dailyStudyMinutes = dailyMinutes,
                defaultStartMinute = startMinute,
                syncToTasks = syncToTasks
            ),
            items = candidateItems,
            todayIso = todayIso,
            config = ExamPrepScheduleConfig(
                startDateIso = startDateIso,
                examDateIso = plan.examDateIso,
                timeLimitLabel = plan.timeLimitLabel,
                dailyStudyMinutes = dailyMinutes,
                dayStartMinute = startMinute,
                dayEndMinute = endMinute,
                breakMinutes = breakMinutes,
                allowedWeekdays = allowedWeekdays,
                spreadMode = spreadMode,
                includeExamDay = includeExamDay,
                respectManualSlots = respectManualSlots,
                pinnedItemIds = extras.pinnedItemIds.toSet(),
                busyIntervalsByDate = busy
            )
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.96f)
                .fillMaxHeight(0.92f)
                .imePadding(),
            shape = RoundedCornerShape(28.dp),
            color = ext.cardBg,
            border = BorderStroke(1.dp, ext.cardBorder)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Custom Schedule Mapper", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, contentDescription = "Close") }
                }
                LumaDivider()

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Mapping $pendingCount pending session(s)${if (!plan.examDateIso.isNullOrBlank()) " before ${plan.examDateIso}" else ""}${if (plan.timeLimitLabel.isNotBlank() && plan.examDateIso.isNullOrBlank()) " • Horizon: ${plan.timeLimitLabel}" else ""} around your real classes & calendar events.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Text("Start Studying From", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LumaFilterPill(
                            label = "Today",
                            selected = startDateIso == todayIso,
                            onClick = { startDateIso = todayIso }
                        )
                        LumaFilterPill(
                            label = "Tomorrow",
                            selected = startDateIso == today.plusDays(1).toString(),
                            onClick = { startDateIso = today.plusDays(1).toString() }
                        )
                        LumaFilterPill(
                            label = if (startDateIso != todayIso && startDateIso != today.plusDays(1).toString()) startDateIso else "Pick Date",
                            selected = startDateIso != todayIso && startDateIso != today.plusDays(1).toString(),
                            onClick = { showStartPicker = true }
                        )
                    }

                    ExamPlanScheduleControls(
                        dailyMinutes = dailyMinutes,
                        onDailyMinutesChange = { dailyMinutes = it },
                        startMinute = startMinute,
                        onStartMinuteChange = {
                            startMinute = it
                            if (endMinute <= it + 30) endMinute = (it + 60).coerceAtMost(23 * 60 + 55)
                        },
                        endMinute = endMinute,
                        onEndMinuteChange = { endMinute = it.coerceAtLeast(startMinute + 30) },
                        breakMinutes = breakMinutes,
                        onBreakMinutesChange = { breakMinutes = it },
                        allowedWeekdays = allowedWeekdays,
                        onAllowedWeekdaysChange = { allowedWeekdays = it },
                        spreadMode = spreadMode,
                        onSpreadModeChange = { spreadMode = it },
                        includeExamDay = includeExamDay,
                        onIncludeExamDayChange = { includeExamDay = it },
                        respectManualSlots = respectManualSlots,
                        onRespectManualSlotsChange = { respectManualSlots = it },
                        showBufferOptions = true,
                        addRevisionBuffer = addRevisionBuffer,
                        onAddRevisionBufferChange = { addRevisionBuffer = it },
                        revisionBufferDays = revisionBufferDays,
                        onRevisionBufferDaysChange = { revisionBufferDays = it },
                        addMockBuffer = addMockBuffer,
                        onAddMockBufferChange = { addMockBuffer = it },
                        syncToTasks = syncToTasks,
                        onSyncToTasksChange = { syncToTasks = it }
                    )

                    // Live Schedule Preview before committing
                    LumaDivider()
                    Text("Live Schedule Preview", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        LumaPillBadge(
                            label = "${previewResult.dayLoads.size} study day(s)",
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (previewResult.conflictShifts > 0) {
                            LumaPillBadge(
                                label = "${previewResult.conflictShifts} clash(es) dodged",
                                color = ext.success
                            )
                        }
                        if (previewResult.keptManualCount > 0) {
                            LumaPillBadge(
                                label = "${previewResult.keptManualCount} locked kept",
                                color = ext.warning
                            )
                        }
                    }
                    previewResult.warnings.forEach { warn ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = ext.warning.copy(alpha = 0.14f),
                            border = BorderStroke(0.8.dp, ext.warning.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = warn,
                                style = MaterialTheme.typography.labelSmall,
                                color = ext.warning,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                            )
                        }
                    }
                    if (previewResult.dayLoads.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            previewResult.dayLoads.take(10).forEach { dl ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = formatExamPlanDayHeader(dl.dateIso, todayIso),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (dl.overloaded) ext.danger else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "${dl.sessionCount}s • ${dl.totalMinutes}m${if (dl.overloaded) " !" else ""}",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                                        color = if (dl.overloaded) ext.danger else MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            if (previewResult.dayLoads.size > 10) {
                                Text(
                                    "+${previewResult.dayLoads.size - 10} more day(s)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                LumaDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        enabled = pendingCount > 0 || addRevisionBuffer || addMockBuffer,
                        onClick = {
                            val nextExtras = extras.copy(
                                dayEndMinute = endMinute,
                                breakMinutes = breakMinutes,
                                allowedWeekdays = allowedWeekdays.sorted(),
                                spreadMode = spreadMode,
                                includeExamDay = includeExamDay,
                                respectManualSlots = respectManualSlots,
                                autoRevisionBuffer = extras.autoRevisionBuffer || addRevisionBuffer,
                                revisionBufferDays = revisionBufferDays,
                                mockBufferEnabled = extras.mockBufferEnabled || addMockBuffer
                            )
                            onConfirm(
                                startDateIso,
                                dailyMinutes,
                                startMinute,
                                syncToTasks,
                                nextExtras,
                                addRevisionBuffer,
                                revisionBufferDays,
                                addMockBuffer
                            )
                        },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Map & Sync")
                    }
                }
            }
        }
    }

    if (showStartPicker) {
        val initialMillis = remember(startDateIso, today) {
            val parsed = runCatching { LocalDate.parse(startDateIso) }.getOrNull() ?: today
            parsed.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }
        val state = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { showStartPicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        state.selectedDateMillis?.let { millis ->
                            startDateIso = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate().toString()
                        }
                        showStartPicker = false
                    }
                ) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showStartPicker = false }) { Text("Cancel") }
            }
        ) {
            DatePicker(state = state)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ExamPlanScheduleControls(
    dailyMinutes: Int,
    onDailyMinutesChange: (Int) -> Unit,
    startMinute: Int,
    onStartMinuteChange: (Int) -> Unit,
    endMinute: Int,
    onEndMinuteChange: (Int) -> Unit,
    breakMinutes: Int,
    onBreakMinutesChange: (Int) -> Unit,
    allowedWeekdays: Set<Int>,
    onAllowedWeekdaysChange: (Set<Int>) -> Unit,
    spreadMode: String,
    onSpreadModeChange: (String) -> Unit,
    includeExamDay: Boolean,
    onIncludeExamDayChange: (Boolean) -> Unit,
    respectManualSlots: Boolean,
    onRespectManualSlotsChange: (Boolean) -> Unit,
    showBufferOptions: Boolean,
    addRevisionBuffer: Boolean,
    onAddRevisionBufferChange: (Boolean) -> Unit,
    revisionBufferDays: Int,
    onRevisionBufferDaysChange: (Int) -> Unit,
    addMockBuffer: Boolean,
    onAddMockBufferChange: (Boolean) -> Unit,
    syncToTasks: Boolean,
    onSyncToTasksChange: (Boolean) -> Unit
) {
    var showStartPicker by remember { mutableStateOf(false) }
    var showEndPicker by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Daily Study Window (exact start & end)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = { showStartPicker = true },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text("Start\n${LumaScoring.formatClock(startMinute)}", style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
            }
            OutlinedButton(
                onClick = { showEndPicker = true },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text("End\n${LumaScoring.formatClock(endMinute)}", style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Daily Study Budget: ${dailyMinutes}m", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(
                    onClick = { onDailyMinutesChange((dailyMinutes - 15).coerceAtLeast(30)) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier.heightIn(min = 32.dp)
                ) { Text("-15m", style = MaterialTheme.typography.labelSmall) }
                OutlinedButton(
                    onClick = { onDailyMinutesChange((dailyMinutes + 15).coerceAtMost(720)) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier.heightIn(min = 32.dp)
                ) { Text("+15m", style = MaterialTheme.typography.labelSmall) }
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(listOf(60 to "1h", 90 to "1.5h", 120 to "2h", 180 to "3h", 240 to "4h", 300 to "5h", 360 to "6h")) { (mins, label) ->
                LumaFilterPill(
                    label = label,
                    selected = dailyMinutes == mins,
                    onClick = { onDailyMinutesChange(mins) }
                )
            }
        }

        Text("Allowed Study Days", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(1 to "Mon", 2 to "Tue", 3 to "Wed", 4 to "Thu", 5 to "Fri", 6 to "Sat", 7 to "Sun").forEach { (dow, lbl) ->
                val selected = dow in allowedWeekdays
                LumaFilterPill(
                    label = lbl,
                    selected = selected,
                    onClick = {
                        val next = if (selected) allowedWeekdays - dow else allowedWeekdays + dow
                        if (next.isNotEmpty()) onAllowedWeekdaysChange(next)
                    }
                )
            }
        }

        Text("Distribution Strategy", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ExamPrepScheduleEngine.SPREAD_MODES.forEach { mode ->
                LumaFilterPill(
                    label = ExamPrepScheduleEngine.spreadModeLabel(mode),
                    selected = spreadMode.equals(mode, ignoreCase = true),
                    onClick = { onSpreadModeChange(mode) }
                )
            }
        }

        Text("Break Between Sessions", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(ExamPrepScheduleEngine.BREAK_OPTIONS) { b ->
                LumaFilterPill(
                    label = if (b == 0) "No Break" else "${b}m",
                    selected = breakMinutes == b,
                    onClick = { onBreakMinutesChange(b) }
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text("Keep Locked Manual Slots", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text("Re-Map won't move sessions you locked", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = respectManualSlots, onCheckedChange = onRespectManualSlotsChange)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text("Allow Studying on Exam Day", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text("Off leaves exam day completely clear", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = includeExamDay, onCheckedChange = onIncludeExamDayChange)
        }

        if (showBufferOptions) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text("Auto-add Revision Buffer", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text("Schedules final revision block(s) before exam", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = addRevisionBuffer, onCheckedChange = onAddRevisionBufferChange)
            }
            if (addRevisionBuffer) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(1, 2, 3).forEach { days ->
                        LumaFilterPill(
                            label = "$days day${if (days == 1) "" else "s"}",
                            selected = revisionBufferDays == days,
                            onClick = { onRevisionBufferDaysChange(days) }
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text("Auto-add Mock Test Day", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text("Adds a 2-hour timed mock & error review block", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = addMockBuffer, onCheckedChange = onAddMockBufferChange)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text("Sync Sessions to Tasks & Calendar", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text("Saved as Study blocks (won't clutter real Exams list)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = syncToTasks, onCheckedChange = onSyncToTasksChange)
        }
    }

    if (showStartPicker) {
        val tp = rememberTimePickerState((startMinute / 60).coerceIn(0, 23), (startMinute % 60).coerceIn(0, 59), false)
        AlertDialog(
            onDismissRequest = { showStartPicker = false },
            title = { Text("Daily Study Start Time", fontWeight = FontWeight.Bold) },
            text = { TimePicker(state = tp) },
            confirmButton = {
                TextButton(onClick = {
                    onStartMinuteChange(tp.hour * 60 + tp.minute)
                    showStartPicker = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showStartPicker = false }) { Text("Cancel") } }
        )
    }
    if (showEndPicker) {
        val tp = rememberTimePickerState((endMinute / 60).coerceIn(0, 23), (endMinute % 60).coerceIn(0, 59), false)
        AlertDialog(
            onDismissRequest = { showEndPicker = false },
            title = { Text("Daily Study End Time", fontWeight = FontWeight.Bold) },
            text = { TimePicker(state = tp) },
            confirmButton = {
                TextButton(onClick = {
                    onEndMinuteChange(tp.hour * 60 + tp.minute)
                    showEndPicker = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showEndPicker = false }) { Text("Cancel") } }
        )
    }
}

private fun formatWeekdaySummary(days: Set<Int>): String = when {
    days.size == 7 -> "Every day"
    days == setOf(1, 2, 3, 4, 5) -> "Mon–Fri"
    days == setOf(6, 7) -> "Weekends"
    else -> days.sorted().joinToString("/") {
        when (it) {
            1 -> "M"
            2 -> "T"
            3 -> "W"
            4 -> "Th"
            5 -> "F"
            6 -> "Sa"
            else -> "Su"
        }
    }
}

private fun buildClientBusyIntervals(
    excludePlanId: String,
    todayIso: String,
    startDateIso: String?,
    examDateIso: String?,
    existingEvents: List<CalendarEventEntity>,
    lectures: List<TimetableLectureEntity>,
    otherPlanItems: List<ExamPlanItemEntity>
): Map<String, List<TimeInterval>> {
    val result = mutableMapOf<String, MutableList<TimeInterval>>()
    existingEvents.forEach { ev ->
        if (ev.isCompleted) return@forEach
        val s = ev.startTimeMinutes ?: return@forEach
        val e = ev.endTimeMinutes ?: (s + 45)
        if (e > s && ev.dateIso >= todayIso) {
            result.getOrPut(ev.dateIso) { mutableListOf() }.add(TimeInterval(s, e))
        }
    }
    otherPlanItems.forEach { item ->
        if (item.planId == excludePlanId || item.isChecked) return@forEach
        val d = item.scheduledDateIso?.takeIf { it.isNotBlank() && it >= todayIso } ?: return@forEach
        val s = item.startTimeMinutes ?: return@forEach
        val e = item.endTimeMinutes ?: (s + item.estimatedMinutes.coerceIn(15, 240))
        if (e > s) {
            result.getOrPut(d) { mutableListOf() }.add(TimeInterval(s, e))
        }
    }
    val activeLectures = lectures
    if (activeLectures.isNotEmpty()) {
        val today = runCatching { LocalDate.parse(todayIso) }.getOrElse { LocalDate.now(LumaTime.zone()) }
        val start = startDateIso?.takeIf { it.isNotBlank() }
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?.let { if (it.isBefore(today)) today else it } ?: today
        val end = examDateIso?.takeIf { it.isNotBlank() }
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?.let { if (it.isBefore(start)) start.plusDays(30) else it }
            ?: start.plusDays(60)
        val cappedEnd = if (end.isAfter(start.plusDays(90))) start.plusDays(90) else end
        var cursor = start
        while (!cursor.isAfter(cappedEnd)) {
            val dow = cursor.dayOfWeek.value
            val iso = cursor.toString()
            activeLectures.filter { it.dayOfWeek == dow }.forEach { lec ->
                if (lec.endTimeMinutes > lec.startTimeMinutes) {
                    result.getOrPut(iso) { mutableListOf() }.add(
                        TimeInterval(lec.startTimeMinutes, lec.endTimeMinutes)
                    )
                }
            }
            cursor = cursor.plusDays(1)
        }
    }
    return result
}

/**
 * Opened directly when tapping any chapter or topic in an Exam Plan.
 * Official Material 3 ModalBottomSheet showing PDF notes, inline notes, materials,
 * Question Bank cards, and quick Practice/Revision tags.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExamPlanItemStudySheet(
    item: ExamPlanItemEntity,
    subject: SubjectEntity?,
    chapter: SubjectChapterEntity?,
    materials: List<ChapterMaterialEntity>,
    questions: List<SubjectQuestionEntity>,
    onDismiss: () -> Unit,
    onUpdateItem: (ExamPlanItemEntity) -> Unit,
    onToggleQuestionRevised: (SubjectQuestionEntity) -> Unit,
    onToggleQuestionImportant: (SubjectQuestionEntity) -> Unit,
    onOpenPdf: (String) -> Unit,
    onOpenVaultNotes: () -> Unit,
    onOpenVaultQBank: () -> Unit
) {
    val ext = LocalLumaColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var expandedQIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    val activeTags = remember(item.tagsCsv) { parsePlanTags(item.tagsCsv) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ext.cardBg,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.86f)
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = listOfNotNull(
                            subject?.name,
                            if (item.itemType == "CHAPTER") "CHAPTER NOTES & Q-BANK" else "TOPIC NOTES & Q-BANK"
                        ).joinToString(" • ").uppercase(Locale.US),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close")
                }
            }
            LumaDivider()

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Completion & Quick Tags Row
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (item.isChecked) ext.success.copy(alpha = 0.08f) else ext.cardSoftBg,
                    border = BorderStroke(1.dp, if (item.isChecked) ext.success.copy(alpha = 0.4f) else ext.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (item.isChecked) "Marked Done in Exam Plan" else "Pending in Exam Plan",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = if (item.isChecked) ext.success else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            LumaTonalButton(
                                text = if (item.isChecked) "Uncheck" else "Mark Done",
                                icon = if (item.isChecked) Icons.AutoMirrored.Rounded.Undo else Icons.Rounded.Check,
                                onClick = { onUpdateItem(item.copy(isChecked = !item.isChecked)) }
                            )
                        }
                        Text("Tags (tap to toggle)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(EXAM_PLANNER_TAGS) { tag ->
                                val selected = activeTags.any { it.equals(tag, ignoreCase = true) }
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        onUpdateItem(item.copy(tagsCsv = togglePlanTag(item.tagsCsv, tag)))
                                    },
                                    label = { Text(tag, style = MaterialTheme.typography.labelSmall) },
                                    shape = RoundedCornerShape(10.dp)
                                )
                            }
                        }
                    }
                }

                // Section 1: Chapter / Topic Notes & PDFs
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Notes & PDF Materials", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    if (subject != null) {
                        TextButton(onClick = onOpenVaultNotes) {
                            Text("Open Vault Notes", maxLines = 1)
                        }
                    }
                }

                if (chapter != null && chapter.pdfUri.isNotBlank()) {
                    LumaPrimaryButton(
                        text = chapter.pdfTitle.ifBlank { "Open Chapter PDF Notes" },
                        icon = Icons.Rounded.PictureAsPdf,
                        onClick = { onOpenPdf(chapter.pdfUri) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                val combinedNotes = listOfNotNull(
                    item.notes.takeIf { it.isNotBlank() },
                    chapter?.notes?.takeIf { it.isNotBlank() }
                ).distinct().joinToString("\n\n")

                if (combinedNotes.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = ext.cardSoftBg,
                        border = BorderStroke(1.dp, ext.cardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = combinedNotes,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                if (materials.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        materials.forEach { mat ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = ext.cardSoftBg,
                                border = BorderStroke(1.dp, ext.cardBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable(enabled = mat.uri.isNotBlank()) { onOpenPdf(mat.uri) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(mat.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                        Text(mat.materialType, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    if (mat.uri.isNotBlank()) {
                                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "Open", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                } else if (chapter?.pdfUri.isNullOrBlank() && combinedNotes.isBlank()) {
                    Text(
                        text = if (subject != null) "No notes or PDF attached yet. Tap \"Open Vault Notes\" to attach a PDF or write chapter notes."
                        else "Link this topic to a subject & chapter to view its PDF notes and materials here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Section 2: Question Bank for this Chapter / Subject
                LumaDivider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Question Bank (${questions.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    if (subject != null) {
                        TextButton(onClick = onOpenVaultQBank) {
                            Text("Open Full Q-Bank", maxLines = 1)
                        }
                    }
                }

                if (questions.isEmpty()) {
                    Text(
                        text = if (subject != null) "No questions linked to this chapter yet. Tap \"Open Full Q-Bank\" to add exam & viva questions."
                        else "Link this item to a subject or chapter to load its Question Bank here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    questions.forEach { q ->
                        val expanded = q.id in expandedQIds
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = ext.cardSoftBg,
                            border = BorderStroke(1.dp, if (q.isRevised) ext.success.copy(alpha = 0.4f) else ext.cardBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    expandedQIds = if (expanded) expandedQIds - q.id else expandedQIds + q.id
                                }
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            LumaPillBadge(label = q.difficulty, color = MaterialTheme.colorScheme.primary)
                                            if (q.isRevised) LumaPillBadge(label = "Revised", color = ext.success)
                                        }
                                        Text(q.question, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        val qContext = LocalContext.current
                                        IconButton(
                                            onClick = {
                                                val text = formatQuestionForClipboard(q, q.co)
                                                copyTextToClipboard(qContext, "Question", text)
                                                android.widget.Toast.makeText(qContext, "Question copied", android.widget.Toast.LENGTH_SHORT).show()
                                            },
                                            modifier = Modifier.size(30.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.ContentCopy,
                                                contentDescription = "Copy question",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(17.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = { onToggleQuestionImportant(q) },
                                            modifier = Modifier.size(30.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (q.isImportant) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                                contentDescription = "Important",
                                                tint = if (q.isImportant) ext.starGold else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                                if (expanded) {
                                    LumaDivider()
                                    Text(
                                        text = q.answer.ifBlank { "No answer saved yet." },
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                        TextButton(onClick = { onToggleQuestionRevised(q) }) {
                                            Text(if (q.isRevised) "Mark Unrevised" else "Mark Revised")
                                        }
                                    }
                                } else {
                                    Text(
                                        text = "Tap to reveal answer",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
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

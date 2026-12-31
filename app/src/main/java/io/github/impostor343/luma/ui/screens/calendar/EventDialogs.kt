package io.github.impostor343.luma.ui.screens.calendar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Assignment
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.impostor343.luma.data.db.CalendarEventEntity
import io.github.impostor343.luma.data.db.ReminderRuleEntity
import io.github.impostor343.luma.data.db.SubjectEntity
import io.github.impostor343.luma.data.model.EventCategory
import io.github.impostor343.luma.data.model.MainCategory
import io.github.impostor343.luma.data.model.ReminderUnit
import io.github.impostor343.luma.domain.LumaTime
import io.github.impostor343.luma.ui.components.LumaAmPmTimeField
import io.github.impostor343.luma.ui.components.LumaDialogSectionCard
import io.github.impostor343.luma.ui.components.LumaDivider
import io.github.impostor343.luma.ui.components.TagHistoryHelper
import io.github.impostor343.luma.ui.components.TagQuickPickRows
import io.github.impostor343.luma.ui.components.bringIntoViewOnFocus
import io.github.impostor343.luma.ui.components.sentenceKeyboardOptions
import io.github.impostor343.luma.ui.theme.LocalLumaColors
import io.github.impostor343.luma.ui.theme.categoryColor
import java.time.LocalDate
import java.util.UUID

private val COLLEGE_EDITOR_CATEGORIES: List<EventCategory> = listOf(
    EventCategory.COLLEGE_EXAM,
    EventCategory.ASSIGNMENT,
    EventCategory.COLLEGE_LECTURE,
    EventCategory.DEADLINE,
    EventCategory.PROJECT,
    EventCategory.REMINDER_COLLEGE,
    EventCategory.WORKING_DAY,
    EventCategory.HOLIDAY
)

private data class EventCategoryFormSpec(
    val icon: ImageVector,
    val subtitle: String,
    val titlePlaceholder: String,
    val locationLabel: String?,
    val locationPlaceholder: String,
    val notesPlaceholder: String,
    val showSubjectPicker: Boolean,
    val showDeadlineToggle: Boolean
)

private fun formSpecFor(cat: EventCategory): EventCategoryFormSpec = when (cat) {
    EventCategory.COLLEGE_EXAM -> EventCategoryFormSpec(
        icon = Icons.Rounded.AssignmentTurnedIn,
        subtitle = "Exam schedule with hall, seat & subject link",
        titlePlaceholder = "e.g. DBMS Mid-Sem Exam",
        locationLabel = "Exam Hall / Seat (optional)",
        locationPlaceholder = "e.g. Block C • Room 202 • Seat 14",
        notesPlaceholder = "Syllabus, chapters, calculator rules…",
        showSubjectPicker = true,
        showDeadlineToggle = true
    )
    EventCategory.ASSIGNMENT -> EventCategoryFormSpec(
        icon = Icons.AutoMirrored.Rounded.Assignment,
        subtitle = "Lab submission or assignment due date",
        titlePlaceholder = "e.g. OS Lab 4 Submission",
        locationLabel = "Submission Portal / Room (optional)",
        locationPlaceholder = "e.g. Moodle, Lab 2",
        notesPlaceholder = "PDF naming, viva questions…",
        showSubjectPicker = true,
        showDeadlineToggle = true
    )
    EventCategory.COLLEGE_LECTURE -> EventCategoryFormSpec(
        icon = Icons.Rounded.School,
        subtitle = "Extra class, make-up lecture, or lab session",
        titlePlaceholder = "e.g. Operating Systems Lecture",
        locationLabel = "Class / Room / Floor",
        locationPlaceholder = "e.g. Room 304 • 3rd Floor",
        notesPlaceholder = "Topics or chapters to cover",
        showSubjectPicker = true,
        showDeadlineToggle = false
    )
    EventCategory.DEADLINE -> EventCategoryFormSpec(
        icon = Icons.Rounded.Flag,
        subtitle = "Important academic deadline or fee date",
        titlePlaceholder = "e.g. Exam Form Fee Last Date",
        locationLabel = "Portal / Office (optional)",
        locationPlaceholder = "e.g. Student Portal, Counter 3",
        notesPlaceholder = "Docs or requirements needed…",
        showSubjectPicker = true,
        showDeadlineToggle = true
    )
    EventCategory.PROJECT -> EventCategoryFormSpec(
        icon = Icons.Rounded.BuildCircle,
        subtitle = "Project milestone, review, or demo",
        titlePlaceholder = "e.g. Capstone Review 1",
        locationLabel = "Lab / Venue (optional)",
        locationPlaceholder = "e.g. Seminar Hall",
        notesPlaceholder = "Deliverables or slides checklist",
        showSubjectPicker = true,
        showDeadlineToggle = true
    )
    EventCategory.REMINDER_COLLEGE -> EventCategoryFormSpec(
        icon = Icons.Rounded.NotificationsActive,
        subtitle = "Quick single-time academic alert",
        titlePlaceholder = "e.g. Bring Lab Record to Prof. Shah",
        locationLabel = "Room / Office (optional)",
        locationPlaceholder = "e.g. Faculty Cabin 204",
        notesPlaceholder = "Extra reminder note",
        showSubjectPicker = true,
        showDeadlineToggle = true
    )
    EventCategory.WORKING_DAY -> EventCategoryFormSpec(
        icon = Icons.Rounded.WorkOutline,
        subtitle = "All-day campus working day marker",
        titlePlaceholder = "e.g. Saturday Make-up Classes",
        locationLabel = "Campus / Block (optional)",
        locationPlaceholder = "e.g. Academic Block B",
        notesPlaceholder = "Special timetable note",
        showSubjectPicker = false,
        showDeadlineToggle = false
    )
    EventCategory.HOLIDAY -> EventCategoryFormSpec(
        icon = Icons.Rounded.BeachAccess,
        subtitle = "All-day break — excluded from attendance",
        titlePlaceholder = "e.g. Festival Break",
        locationLabel = null,
        locationPlaceholder = "",
        notesPlaceholder = "Optional note",
        showSubjectPicker = false,
        showDeadlineToggle = false
    )
    else -> EventCategoryFormSpec(
        icon = Icons.Rounded.Event,
        subtitle = "College schedule item",
        titlePlaceholder = "e.g. Seminar or Workshop",
        locationLabel = "Room / Venue (optional)",
        locationPlaceholder = "e.g. Auditorium",
        notesPlaceholder = "Optional details…",
        showSubjectPicker = true,
        showDeadlineToggle = true
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EventEditorDialog(
    initialEvent: CalendarEventEntity?,
    initialDateIso: String,
    initialReminders: List<ReminderRuleEntity>,
    initialStartMinutes: Int? = null,
    initialEndMinutes: Int? = null,
    categoryDefaults: List<ReminderRuleEntity> = emptyList(),
    customColors: Map<String, String>,
    subjects: List<SubjectEntity> = emptyList(),
    activeSemesterId: String? = null,
    existingEvents: List<CalendarEventEntity> = emptyList(),
    onDismiss: () -> Unit,
    onSave: (CalendarEventEntity, List<ReminderRuleEntity>) -> Unit
) {
    val ext = LocalLumaColors.current
    var title by remember { mutableStateOf(initialEvent?.title.orEmpty()) }
    var description by remember { mutableStateOf(initialEvent?.description.orEmpty()) }
    var category by remember {
        val raw = EventCategory.fromNameOrDefault(initialEvent?.category)
        mutableStateOf(if (raw in COLLEGE_EDITOR_CATEGORIES) raw else EventCategory.COLLEGE_EXAM)
    }
    var dateIso by remember { mutableStateOf(initialEvent?.dateIso ?: initialDateIso) }
    val isAllDay = category.main == MainCategory.EVENT
    var startTimeText by remember {
        mutableStateOf(
            initialEvent?.startTimeMinutes?.let { LumaTime.formatClock(it) }
                ?: initialStartMinutes?.let { LumaTime.formatClock(it) }
                ?: "09:00 AM"
        )
    }
    var endTimeText by remember {
        mutableStateOf(
            initialEvent?.endTimeMinutes?.let { LumaTime.formatClock(it) }
                ?: initialEndMinutes?.let { LumaTime.formatClock(it) }
                ?: "10:00 AM"
        )
    }
    var location by remember { mutableStateOf(initialEvent?.location.orEmpty()) }
    var selectedSubjectId by remember { mutableStateOf(initialEvent?.subjectId) }
    var customTag by remember { mutableStateOf(initialEvent?.customTag.orEmpty()) }
    var isDeadline by remember {
        mutableStateOf(
            initialEvent?.isDeadline ?: (
                category == EventCategory.COLLEGE_EXAM ||
                    category == EventCategory.ASSIGNMENT ||
                    category == EventCategory.DEADLINE
                )
        )
    }

    val reminders = remember { mutableStateListOf<ReminderRuleEntity>().apply { addAll(initialReminders) } }
    var newRemValue by remember { mutableStateOf("30") }
    var newRemUnit by remember { mutableStateOf(ReminderUnit.MINUTES) }
    var newRemBefore by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val spec = remember(category) { formSpecFor(category) }
    val activeCatColor = categoryColor(category.name, customColors)
    val lastUsedEventTags = remember(existingEvents, category) {
        TagHistoryHelper.lastUsedFromEvents(existingEvents, category = category, limit = 8)
    }
    val commonEventTags = remember(category) {
        TagHistoryHelper.commonTagsForEventCategory(category)
    }

    fun pickCategory(cat: EventCategory) {
        category = cat
        val nextSpec = formSpecFor(cat)
        if (initialEvent == null) {
            reminders.clear()
            val own = categoryDefaults.filter { it.categoryGroup == "CAT_${cat.name}" }
            val rules = own.ifEmpty { categoryDefaults.filter { it.categoryGroup == cat.reminderGroup.name } }
            reminders.addAll(
                rules.map { it.copy(id = "rem_${UUID.randomUUID().toString().take(8)}", eventId = null) }
            )
            isDeadline = cat == EventCategory.DEADLINE || cat == EventCategory.ASSIGNMENT || cat == EventCategory.COLLEGE_EXAM
        } else if (!nextSpec.showDeadlineToggle) {
            isDeadline = false
        }
        if (!nextSpec.showSubjectPicker) {
            selectedSubjectId = null
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 560.dp)
                .fillMaxHeight(0.90f)
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
            shape = RoundedCornerShape(28.dp),
            color = ext.cardBg,
            border = BorderStroke(1.dp, ext.cardBorder)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = activeCatColor.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, activeCatColor.copy(alpha = 0.35f)),
                        modifier = Modifier.size(42.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = spec.icon,
                                contentDescription = null,
                                tint = activeCatColor,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (initialEvent == null) "New ${category.label}" else "Edit ${category.label}",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = spec.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Category pills (College-only)
                    LumaDialogSectionCard(
                        title = "Type",
                        icon = Icons.Rounded.Category,
                        accent = activeCatColor
                    ) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(COLLEGE_EDITOR_CATEGORIES) { cat ->
                                val c = categoryColor(cat.name, customColors)
                                FilterChip(
                                    selected = category == cat,
                                    onClick = { pickCategory(cat) },
                                    leadingIcon = {
                                        Box(
                                            modifier = Modifier
                                                .size(10.dp)
                                                .clip(CircleShape)
                                                .background(c)
                                        )
                                    },
                                    label = { Text(cat.label) }
                                )
                            }
                        }
                    }

                    // Details
                    LumaDialogSectionCard(
                        title = "Details",
                        icon = spec.icon,
                        accent = activeCatColor
                    ) {
                        OutlinedTextField(
                            value = title,
                            onValueChange = {
                                title = it
                                errorMsg = null
                            },
                            label = { Text("Title *") },
                            placeholder = { Text(spec.titlePlaceholder) },
                            keyboardOptions = sentenceKeyboardOptions(),
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .bringIntoViewOnFocus()
                                .testTag("event_editor_title")
                        )

                        if (spec.showSubjectPicker && subjects.isNotEmpty()) {
                            Text(
                                text = "Subject",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                item {
                                    FilterChip(
                                        selected = selectedSubjectId == null,
                                        onClick = { selectedSubjectId = null },
                                        label = { Text("General") }
                                    )
                                }
                                items(subjects, key = { it.id }) { sub ->
                                    FilterChip(
                                        selected = selectedSubjectId == sub.id,
                                        onClick = { selectedSubjectId = sub.id },
                                        label = { Text(sub.code.ifBlank { sub.name }, maxLines = 1) }
                                    )
                                }
                            }
                        }

                        if (spec.locationLabel != null) {
                            OutlinedTextField(
                                value = location,
                                onValueChange = { location = it },
                                label = { Text(spec.locationLabel) },
                                placeholder = { Text(spec.locationPlaceholder) },
                                keyboardOptions = sentenceKeyboardOptions(),
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .bringIntoViewOnFocus()
                            )
                        }

                        OutlinedTextField(
                            value = description,
                            onValueChange = { description = it },
                            label = { Text("Notes / Syllabus") },
                            placeholder = { Text(spec.notesPlaceholder) },
                            keyboardOptions = sentenceKeyboardOptions(),
                            minLines = 2,
                            maxLines = 5,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .bringIntoViewOnFocus()
                        )

                        TagQuickPickRows(
                            lastUsedTags = lastUsedEventTags,
                            commonTags = commonEventTags,
                            isSelected = { tag -> customTag.equals(tag, ignoreCase = true) },
                            onToggle = { tag -> customTag = if (customTag.equals(tag, ignoreCase = true)) "" else tag }
                        )
                    }

                    // Date & Time
                    LumaDialogSectionCard(
                        title = if (isAllDay) "Date (All Day)" else "Date & Time",
                        icon = Icons.Rounded.Schedule,
                        accent = activeCatColor
                    ) {
                        OutlinedTextField(
                            value = dateIso,
                            onValueChange = {
                                dateIso = it.trim()
                                errorMsg = null
                            },
                            label = { Text("Date (YYYY-MM-DD)") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .bringIntoViewOnFocus()
                        )
                        if (!isAllDay) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                LumaAmPmTimeField(
                                    label = "Start",
                                    value = startTimeText,
                                    onValueChange = { startTimeText = it },
                                    modifier = Modifier.weight(1f)
                                )
                                LumaAmPmTimeField(
                                    label = "End",
                                    value = endTimeText,
                                    onValueChange = { endTimeText = it },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        if (spec.showDeadlineToggle) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Track in Upcoming Deadlines",
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f)
                                )
                                Switch(checked = isDeadline, onCheckedChange = { isDeadline = it })
                            }
                        }
                    }

                    // Reminders
                    LumaDialogSectionCard(
                        title = "Reminders (${reminders.size})",
                        icon = Icons.Rounded.Notifications,
                        accent = activeCatColor
                    ) {
                        reminders.forEach { rule ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = ext.cardSoftBg,
                                border = BorderStroke(0.8.dp, ext.cardBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = reminderTimingText(rule.offsetValue, rule.offsetUnit, rule.offsetMinutes),
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(onClick = { reminders.remove(rule) }) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove reminder", modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = newRemValue,
                                onValueChange = { newRemValue = it.filter(Char::isDigit).take(3) },
                                label = { Text("Value") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.width(82.dp)
                            )
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                items(ReminderUnit.entries) { unit ->
                                    FilterChip(
                                        selected = newRemUnit == unit,
                                        onClick = { newRemUnit = unit },
                                        label = { Text(unit.label.take(3)) }
                                    )
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            FilterChip(
                                selected = newRemBefore,
                                onClick = { newRemBefore = !newRemBefore },
                                label = { Text(if (newRemBefore) "Before start" else "After start") }
                            )
                            FilledTonalButton(
                                onClick = {
                                    val v = newRemValue.toIntOrNull()?.coerceAtLeast(0) ?: 15
                                    val rawMins = when (newRemUnit) {
                                        ReminderUnit.MINUTES -> v
                                        ReminderUnit.HOURS -> v * 60
                                        ReminderUnit.DAYS -> v * 1440
                                    }
                                    val offset = if (newRemBefore) rawMins else -rawMins
                                    reminders.add(
                                        ReminderRuleEntity(
                                            id = "rem_${UUID.randomUUID().toString().take(8)}",
                                            eventId = initialEvent?.id,
                                            categoryGroup = category.reminderGroup.name,
                                            offsetValue = v,
                                            offsetUnit = newRemUnit.name,
                                            offsetMinutes = offset,
                                            useNotification = true,
                                            useFlashInterruption = false,
                                            enabled = true
                                        )
                                    )
                                }
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Add")
                            }
                        }
                    }

                    errorMsg?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                LumaDivider()

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Cancel")
                    }
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = {
                            val cleanTitle = title.trim()
                            if (cleanTitle.isEmpty()) {
                                errorMsg = "Please enter a title."
                                return@Button
                            }
                            if (runCatching { LocalDate.parse(dateIso) }.isFailure) {
                                errorMsg = "Use date format YYYY-MM-DD."
                                return@Button
                            }
                            val parsedStart = if (isAllDay) null else LumaTime.parseClockOrNull(startTimeText)
                            val parsedEnd = if (isAllDay) null else LumaTime.parseClockOrNull(endTimeText)
                            val now = System.currentTimeMillis()
                            val saved = CalendarEventEntity(
                                id = initialEvent?.id ?: "evt_${UUID.randomUUID().toString().take(12)}",
                                title = cleanTitle,
                                description = description.trim(),
                                category = category.name,
                                customTag = customTag.trim(),
                                dateIso = dateIso,
                                startTimeMinutes = parsedStart,
                                endTimeMinutes = parsedEnd?.takeIf { parsedStart == null || it > parsedStart },
                                location = location.trim(),
                                semesterId = initialEvent?.semesterId ?: activeSemesterId,
                                subjectId = selectedSubjectId,
                                isCompleted = initialEvent?.isCompleted ?: false,
                                isDeadline = isDeadline,
                                isRoutine = initialEvent?.isRoutine ?: false,
                                createdAt = initialEvent?.createdAt ?: now,
                                updatedAt = now
                            )
                            onSave(saved, reminders.map { it.copy(eventId = saved.id) })
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("event_editor_save")
                    ) {
                        Text("Save ${category.label}")
                    }
                }
            }
        }
    }
}

internal fun reminderTimingText(offsetValue: Int, offsetUnit: String, offsetMinutes: Int): String = when {
    offsetMinutes == 0 -> "At start time"
    offsetMinutes > 0 -> "$offsetValue ${offsetUnit.lowercase()} before"
    else -> "$offsetValue ${offsetUnit.lowercase()} after"
}

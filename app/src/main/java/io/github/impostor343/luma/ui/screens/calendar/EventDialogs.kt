package io.github.impostor343.luma.ui.screens.calendar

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
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.impostor343.luma.data.db.CalendarEventEntity
import io.github.impostor343.luma.data.db.FlashInterruptionConfigEntity
import io.github.impostor343.luma.data.db.FlashPriorityLevel
import io.github.impostor343.luma.data.db.FlashTargetType
import io.github.impostor343.luma.data.db.ReminderRuleEntity
import io.github.impostor343.luma.data.db.ReviewEntity
import io.github.impostor343.luma.data.db.SeriesEntity
import io.github.impostor343.luma.data.db.SubjectEntity
import io.github.impostor343.luma.data.model.EventCategory
import io.github.impostor343.luma.data.model.MainCategory
import io.github.impostor343.luma.data.model.ReminderUnit
import io.github.impostor343.luma.data.model.TimeMode
import io.github.impostor343.luma.domain.CollegeImportParser
import io.github.impostor343.luma.domain.DayViewHelpers
import io.github.impostor343.luma.domain.FlashInterruptionEngine
import io.github.impostor343.luma.domain.LumaTime
import io.github.impostor343.luma.domain.SubjectInitials
import io.github.impostor343.luma.reminders.AlarmPlayer
import io.github.impostor343.luma.reminders.AlarmTone
import io.github.impostor343.luma.scoring.LumaScoring
import io.github.impostor343.luma.ui.components.CategoryPill
import io.github.impostor343.luma.ui.components.LumaAmPmTimeField
import io.github.impostor343.luma.ui.components.LumaCard
import io.github.impostor343.luma.ui.components.LumaDialogSectionCard
import io.github.impostor343.luma.ui.components.LumaDivider
import io.github.impostor343.luma.ui.components.LumaFilterPill
import io.github.impostor343.luma.ui.components.LumaPillBadge
import io.github.impostor343.luma.ui.components.LumaPrimaryButton
import io.github.impostor343.luma.ui.components.LumaTonalButton
import io.github.impostor343.luma.ui.components.TagHistoryHelper
import io.github.impostor343.luma.ui.components.TagQuickPickRows
import io.github.impostor343.luma.ui.components.SentenceTextFormatter
import io.github.impostor343.luma.ui.components.bringIntoViewOnFocus
import io.github.impostor343.luma.ui.components.formatTimeRange
import io.github.impostor343.luma.ui.components.sentenceKeyboardOptions
import io.github.impostor343.luma.ui.theme.LocalLumaColors
import io.github.impostor343.luma.ui.theme.MonoFontFamily
import io.github.impostor343.luma.ui.theme.categoryColor
import java.time.LocalDate
import java.util.UUID

private data class EventCategoryFormSpec(
    val icon: ImageVector,
    val subtitle: String,
    val titleLabel: String,
    val titlePlaceholder: String,
    val locationLabel: String?,
    val locationPlaceholder: String,
    val notesLabel: String,
    val notesPlaceholder: String,
    val timeSectionTitle: String,
    val showSubjectPicker: Boolean,
    val showDeadlineToggle: Boolean,
    val showEarlyFinish: Boolean
)

private fun formSpecFor(cat: EventCategory): EventCategoryFormSpec = when (cat) {
    EventCategory.WORKING_DAY -> EventCategoryFormSpec(
        icon = Icons.Rounded.WorkOutline,
        subtitle = "Full-day campus or work schedule marker",
        titleLabel = "Working Day Title *",
        titlePlaceholder = "e.g. Saturday Make-up Classes",
        locationLabel = "Campus / Block (optional)",
        locationPlaceholder = "e.g. Academic Block B",
        notesLabel = "Schedule Note (optional)",
        notesPlaceholder = "Extra labs or special timetable note",
        timeSectionTitle = "All-Day Span",
        showSubjectPicker = false,
        showDeadlineToggle = false,
        showEarlyFinish = false
    )
    EventCategory.HOLIDAY -> EventCategoryFormSpec(
        icon = Icons.Rounded.BeachAccess,
        subtitle = "All-day break — lectures won't count against attendance",
        titleLabel = "Holiday Name *",
        titlePlaceholder = "e.g. Festival Break / Public Holiday",
        locationLabel = "Place / Plan (optional)",
        locationPlaceholder = "e.g. Home, Family Visit",
        notesLabel = "Holiday Note (optional)",
        notesPlaceholder = "Plans or reminders for the break",
        timeSectionTitle = "All-Day Span",
        showSubjectPicker = false,
        showDeadlineToggle = false,
        showEarlyFinish = false
    )
    EventCategory.COLLEGE_LECTURE -> EventCategoryFormSpec(
        icon = Icons.Rounded.School,
        subtitle = "College class or lab linked with subject attendance",
        titleLabel = "Lecture / Session Title *",
        titlePlaceholder = "e.g. Operating Systems Lecture",
        locationLabel = "Class / Room / Floor",
        locationPlaceholder = "e.g. Room 304 • 3rd Floor",
        notesLabel = "Topics / Prep Note (optional)",
        notesPlaceholder = "Unit or chapters to cover",
        timeSectionTitle = "Class Slot",
        showSubjectPicker = true,
        showDeadlineToggle = false,
        showEarlyFinish = false
    )
    EventCategory.COLLEGE_EXAM -> EventCategoryFormSpec(
        icon = Icons.Rounded.AssignmentTurnedIn,
        subtitle = "Exam schedule with seat info, subject link & prep deadline",
        titleLabel = "Exam Title *",
        titlePlaceholder = "e.g. DBMS Mid-Sem Exam",
        locationLabel = "Exam Hall / Seat (optional)",
        locationPlaceholder = "e.g. Block C • Room 202 • Seat 14",
        notesLabel = "Syllabus / Guidelines",
        notesPlaceholder = "Modules covered, calculator rules, etc.",
        timeSectionTitle = "Exam Window",
        showSubjectPicker = true,
        showDeadlineToggle = true,
        showEarlyFinish = false
    )
    EventCategory.PERSONAL_TASK -> EventCategoryFormSpec(
        icon = Icons.Rounded.SelfImprovement,
        subtitle = "Personal routine, workout, or focused habit block",
        titleLabel = "Session Title *",
        titlePlaceholder = "e.g. Evening Run / Desk Reset",
        locationLabel = "Place / Context (optional)",
        locationPlaceholder = "e.g. Track, Desk, Gym",
        notesLabel = "Notes (optional)",
        notesPlaceholder = "Steps or targets for this session",
        timeSectionTitle = "Time Window",
        showSubjectPicker = false,
        showDeadlineToggle = true,
        showEarlyFinish = true
    )
    EventCategory.MOVIE -> EventCategoryFormSpec(
        icon = Icons.Rounded.Movie,
        subtitle = "Scheduled movie watch — syncs cleanly with Luma Media",
        titleLabel = "Movie Title *",
        titlePlaceholder = "e.g. Dune: Part Two",
        locationLabel = "Platform / Cinema (optional)",
        locationPlaceholder = "e.g. Theatre, IMAX, Home TV",
        notesLabel = "Watch Notes (optional)",
        notesPlaceholder = "With friends, director cut, runtime note...",
        timeSectionTitle = "Screening Time",
        showSubjectPicker = false,
        showDeadlineToggle = false,
        showEarlyFinish = false
    )
    EventCategory.SERIES -> EventCategoryFormSpec(
        icon = Icons.Rounded.Tv,
        subtitle = "Episode watch block — link series, season & episode",
        titleLabel = "Show / Watch Title *",
        titlePlaceholder = "e.g. Severance • S02E04",
        locationLabel = "Platform / Watch Spot (optional)",
        locationPlaceholder = "e.g. Apple TV+, Laptop, TV",
        notesLabel = "Episode Notes (optional)",
        notesPlaceholder = "Recap or episode thoughts...",
        timeSectionTitle = "Watch Time",
        showSubjectPicker = false,
        showDeadlineToggle = false,
        showEarlyFinish = false
    )
    EventCategory.BOOK -> EventCategoryFormSpec(
        icon = Icons.Rounded.MenuBook,
        subtitle = "Dedicated reading session for books & literature",
        titleLabel = "Book Title *",
        titlePlaceholder = "e.g. Atomic Habits",
        locationLabel = "Chapters / Spot (optional)",
        locationPlaceholder = "e.g. Ch. 5-7 • Desk",
        notesLabel = "Reading Notes (optional)",
        notesPlaceholder = "Pages target or key questions",
        timeSectionTitle = "Reading Slot",
        showSubjectPicker = false,
        showDeadlineToggle = true,
        showEarlyFinish = true
    )
    EventCategory.READING -> EventCategoryFormSpec(
        icon = Icons.Rounded.AutoStories,
        subtitle = "Focused self-study, revision, or problem-solving block",
        titleLabel = "Study Topic *",
        titlePlaceholder = "e.g. Graph Traversal & BFS PYQs",
        locationLabel = "Desk / Resource (optional)",
        locationPlaceholder = "e.g. Library, Notebook, Tablet",
        notesLabel = "Study Plan (optional)",
        notesPlaceholder = "Problems or chapters to finish",
        timeSectionTitle = "Study Block",
        showSubjectPicker = true,
        showDeadlineToggle = true,
        showEarlyFinish = true
    )
    EventCategory.BYTEWISE -> EventCategoryFormSpec(
        icon = Icons.Rounded.Terminal,
        subtitle = "Structured technical skill & curriculum session",
        titleLabel = "Bytewise Session Title *",
        titlePlaceholder = "e.g. Dynamic Programming Day 4",
        locationLabel = "Module / Setup (optional)",
        locationPlaceholder = "e.g. Module 2 • Laptop",
        notesLabel = "Focus Notes (optional)",
        notesPlaceholder = "Concepts or exercises to complete",
        timeSectionTitle = "Session Slot",
        showSubjectPicker = false,
        showDeadlineToggle = true,
        showEarlyFinish = true
    )
    EventCategory.CUSTOM -> EventCategoryFormSpec(
        icon = Icons.Rounded.EventNote,
        subtitle = "Flexible custom time block for anything else",
        titleLabel = "Event Title *",
        titlePlaceholder = "e.g. Club Meetup / Call",
        locationLabel = "Place / Link (optional)",
        locationPlaceholder = "e.g. Studio, Online",
        notesLabel = "Description / Notes",
        notesPlaceholder = "Optional details...",
        timeSectionTitle = "Time Window",
        showSubjectPicker = false,
        showDeadlineToggle = true,
        showEarlyFinish = true
    )
    EventCategory.ASSIGNMENT -> EventCategoryFormSpec(
        icon = Icons.Rounded.Assignment,
        subtitle = "College submission task — eligible for early finish bonus",
        titleLabel = "Assignment Title *",
        titlePlaceholder = "e.g. OS Lab 4 Submission",
        locationLabel = "Submission Portal / Room (optional)",
        locationPlaceholder = "e.g. Moodle, Lab 2",
        notesLabel = "Submission Checklist",
        notesPlaceholder = "PDF naming, viva questions, etc.",
        timeSectionTitle = "Work / Due Window",
        showSubjectPicker = true,
        showDeadlineToggle = true,
        showEarlyFinish = true
    )
    EventCategory.PROJECT -> EventCategoryFormSpec(
        icon = Icons.Rounded.BuildCircle,
        subtitle = "Project milestone or sprint deliverable",
        titleLabel = "Project / Milestone Title *",
        titlePlaceholder = "e.g. API Sync Milestone",
        locationLabel = "Workspace / Repo (optional)",
        locationPlaceholder = "e.g. Desk, Lab, Team Call",
        notesLabel = "Deliverables / Notes",
        notesPlaceholder = "Tasks required to ship this milestone",
        timeSectionTitle = "Sprint Window",
        showSubjectPicker = false,
        showDeadlineToggle = true,
        showEarlyFinish = true
    )
    EventCategory.DEADLINE -> EventCategoryFormSpec(
        icon = Icons.Rounded.Flag,
        subtitle = "Hard due-date task tracked in Upcoming Deadlines",
        titleLabel = "Deadline Title *",
        titlePlaceholder = "e.g. Exam Form Fee Last Date",
        locationLabel = "Portal / Office (optional)",
        locationPlaceholder = "e.g. Student Portal, Counter 3",
        notesLabel = "Requirements / Docs Needed",
        notesPlaceholder = "ID card, receipt, attachments...",
        timeSectionTitle = "Due Window",
        showSubjectPicker = true,
        showDeadlineToggle = true,
        showEarlyFinish = true
    )
    EventCategory.REMINDER_COLLEGE -> EventCategoryFormSpec(
        icon = Icons.Rounded.NotificationsActive,
        subtitle = "Single-moment academic alert — no end clock needed",
        titleLabel = "College Reminder *",
        titlePlaceholder = "e.g. Bring Lab Record to Prof. Shah",
        locationLabel = "Room / Office (optional)",
        locationPlaceholder = "e.g. Faculty Cabin 204",
        notesLabel = "Note (optional)",
        notesPlaceholder = "Extra reminder context",
        timeSectionTitle = "Alert Time",
        showSubjectPicker = true,
        showDeadlineToggle = true,
        showEarlyFinish = false
    )
    EventCategory.REMINDER_PERSONAL -> EventCategoryFormSpec(
        icon = Icons.Rounded.Alarm,
        subtitle = "Quick single-time personal nudge",
        titleLabel = "Reminder *",
        titlePlaceholder = "e.g. Call home / Refill bottle",
        locationLabel = null,
        locationPlaceholder = "",
        notesLabel = "Note (optional)",
        notesPlaceholder = "Optional quick note",
        timeSectionTitle = "Alert Time",
        showSubjectPicker = false,
        showDeadlineToggle = false,
        showEarlyFinish = false
    )
    EventCategory.DIARY -> EventCategoryFormSpec(
        icon = Icons.Rounded.Book,
        subtitle = "Private calendar marker",
        titleLabel = "Title *",
        titlePlaceholder = "",
        locationLabel = null,
        locationPlaceholder = "",
        notesLabel = "Notes",
        notesPlaceholder = "",
        timeSectionTitle = "Time",
        showSubjectPicker = false,
        showDeadlineToggle = false,
        showEarlyFinish = false
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EventDetailDialog(
    event: CalendarEventEntity,
    reminders: List<ReminderRuleEntity>,
    customColors: Map<String, String>,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onToggleComplete: () -> Unit,
    onDelete: () -> Unit,
    onWriteReview: (() -> Unit)?,
    onRecordActualTiming: ((actualStart: Int?, actualEnd: Int?, markCompleted: Boolean?) -> Unit)? = null
) {
    val ext = LocalLumaColors.current
    val category = EventCategory.fromNameOrDefault(event.category)
    val color = categoryColor(event.category, customColors)
    val spec = remember(category) { formSpecFor(category) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 520.dp)
                .heightIn(max = 680.dp)
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(0.85.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.85f)),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Header (always visible)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 8.dp, top = 16.dp, bottom = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            CategoryPill(label = category.label, color = color)
                            if (event.customTag.isNotBlank()) {
                                LumaPillBadge(label = event.customTag, color = MaterialTheme.colorScheme.primary)
                            }
                            if (event.isDeadline) {
                                LumaPillBadge(label = "Deadline", color = ext.danger)
                            }
                        }
                        Text(
                            text = event.title,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (category == EventCategory.SERIES && (event.mediaSeasonNumber != null || event.mediaEpisodeNumber != null)) {
                            val sPart = event.mediaSeasonNumber?.let { "S${it.toString().padStart(2, '0')}" }.orEmpty()
                            val ePart = event.mediaEpisodeNumber?.let { "E${it.toString().padStart(2, '0')}" }.orEmpty()
                            val code = "$sPart$ePart"
                            val epText = listOfNotNull(code.takeIf { it.isNotBlank() }, event.mediaEpisodeTitle?.takeIf { it.isNotBlank() })
                                .joinToString(" • ")
                            if (epText.isNotBlank()) {
                                LumaPillBadge(label = epText, color = color)
                            }
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close")
                    }
                }

                // Scrollable middle content so long descriptions/reminders never push buttons off-screen
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = ext.cardSoftBg,
                        border = BorderStroke(0.85.dp, ext.cardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(
                                    imageVector = spec.icon,
                                    contentDescription = null,
                                    tint = color,
                                    modifier = Modifier.size(16.dp)
                                )
                                val timeText = if (category.main == MainCategory.EVENT) {
                                    "All Day"
                                } else {
                                    formatTimeRange(event.startTimeMinutes, event.endTimeMinutes)
                                }
                                Text(
                                    text = "${event.dateIso} • $timeText",
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontFamily = MonoFontFamily,
                                        fontWeight = FontWeight.Medium
                                    ),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (event.actualStartTimeMinutes != null || event.actualEndTimeMinutes != null || event.actualDurationMinutes != null) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Timer,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    val actualText = buildString {
                                        if (event.actualStartTimeMinutes != null || event.actualEndTimeMinutes != null) {
                                            append("Actual: ${formatTimeRange(event.actualStartTimeMinutes, event.actualEndTimeMinutes)}")
                                        } else {
                                            append("Actual")
                                        }
                                        event.actualDurationMinutes?.let { append(" (${it}m)") }
                                        if (event.isCompleted && event.completionMode == io.github.impostor343.luma.domain.TaskCompletionPolicy.MODE_PARTIAL) {
                                            append(" • Partial")
                                        }
                                    }
                                    Text(
                                        text = actualText,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontFamily = MonoFontFamily,
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                            if (event.location.isNotBlank()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Place,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = event.location,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }

                    if (event.description.isNotBlank()) {
                        Text(
                            text = event.description,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    if (reminders.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = ext.cardSoftBg,
                            border = BorderStroke(0.85.dp, ext.cardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "Reminders (${reminders.size})",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                reminders.forEach { rule ->
                                    val mode = if (rule.useFlashInterruption) "Notification + Flash" else "Notification"
                                    Text(
                                        text = "• ${reminderTimingText(rule.offsetValue, rule.offsetUnit, rule.offsetMinutes)} ($mode)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    if (category.main != MainCategory.EVENT && onRecordActualTiming != null && !event.isCompleted) {
                        val nowMin = java.time.LocalTime.now(LumaTime.zone()).let { it.hour * 60 + it.minute }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onRecordActualTiming(nowMin, event.actualEndTimeMinutes, null) },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = if (event.actualStartTimeMinutes != null) "Restart" else "Start Now",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    val aStart = event.actualStartTimeMinutes ?: event.startTimeMinutes ?: nowMin
                                    val aEnd = nowMin.coerceAtLeast(aStart + 1).coerceAtMost(23 * 60 + 59)
                                    onRecordActualTiming(aStart, aEnd, true)
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                            ) {
                                Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = "Finish Now",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }

                // Pinned action footer — Edit / Reschedule and Delete are ALWAYS visible
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (category.main != MainCategory.EVENT) {
                        LumaPrimaryButton(
                            text = if (event.isCompleted) "Mark Incomplete" else "Mark Completed",
                            onClick = onToggleComplete,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("event_detail_toggle_complete")
                        )
                    }

                    if (onWriteReview != null) {
                        LumaTonalButton(
                            text = if (category == EventCategory.COLLEGE_EXAM) "Write Exam Review" else "Write Review",
                            icon = Icons.Rounded.RateReview,
                            onClick = onWriteReview,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("event_detail_write_review")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onEdit,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("event_detail_edit"),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Edit / Reschedule",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = onDelete,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("event_detail_delete"),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f))
                        ) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete event", modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Delete", maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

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
    series: List<SeriesEntity> = emptyList(),
    reviews: List<ReviewEntity> = emptyList(),
    existingEvents: List<CalendarEventEntity> = emptyList(),
    flashConfigs: List<FlashInterruptionConfigEntity> = emptyList(),
    onSaveFlashConfig: (FlashInterruptionConfigEntity) -> Unit = {},
    onDeleteFlashConfig: (String) -> Unit = {},
    onDismiss: () -> Unit,
    onSave: (CalendarEventEntity, List<ReminderRuleEntity>) -> Unit
) {
    var title by remember { mutableStateOf(initialEvent?.title.orEmpty()) }
    var description by remember { mutableStateOf(initialEvent?.description.orEmpty()) }
    var category by remember { mutableStateOf(EventCategory.fromNameOrDefault(initialEvent?.category)) }
    var dateIso by remember { mutableStateOf(initialEvent?.dateIso ?: initialDateIso) }
    val isAllDay = category.main == MainCategory.EVENT
    var startTimeText by remember {
        mutableStateOf(
            initialEvent?.startTimeMinutes?.let { minsToHHmm(it) } ?: initialStartMinutes?.let { minsToHHmm(it) } ?: "09:00"
        )
    }
    var endTimeText by remember {
        mutableStateOf(
            initialEvent?.endTimeMinutes?.let { minsToHHmm(it) } ?: initialEndMinutes?.let { minsToHHmm(it) } ?: "10:00"
        )
    }
    var actualStartText by remember {
        mutableStateOf(initialEvent?.actualStartTimeMinutes?.let { minsToHHmm(it) }.orEmpty())
    }
    var actualEndText by remember {
        mutableStateOf(initialEvent?.actualEndTimeMinutes?.let { minsToHHmm(it) }.orEmpty())
    }
    var location by remember { mutableStateOf(initialEvent?.location.orEmpty()) }
    var selectedSubjectId by remember { mutableStateOf(initialEvent?.subjectId) }
    var customTag by remember { mutableStateOf(initialEvent?.customTag.orEmpty()) }
    var isDeadline by remember { mutableStateOf(initialEvent?.isDeadline ?: false) }
    var mainCategory by remember { mutableStateOf(category.main) }
    var earlyFinishAllowed by remember { mutableStateOf(initialEvent?.earlyFinishEnabled ?: false) }
    var earlyFinishOn by remember { mutableStateOf(initialEvent?.earlyFinishEnabled ?: false) }

    val existingTaskFlashConfig = remember(initialEvent?.id, flashConfigs) {
        val eid = initialEvent?.id ?: return@remember null
        flashConfigs.firstOrNull { it.targetKey == FlashInterruptionEngine.targetKeyForTask(eid) }
    }
    val inheritedFlashRule = remember(flashConfigs, category, customTag) {
        FlashInterruptionEngine.resolveFromMap(
            configsByKey = flashConfigs.associateBy { it.targetKey },
            categoryName = category.name
        )
    }
    // 0 = Inherit, 1 = Custom ON, 2 = Custom OFF
    var flashOverrideMode by remember(existingTaskFlashConfig) {
        mutableIntStateOf(
            when {
                existingTaskFlashConfig == null -> 0
                existingTaskFlashConfig.enabled -> 1
                else -> 2
            }
        )
    }
    var flashDurationSec by remember(existingTaskFlashConfig, inheritedFlashRule.durationSeconds) {
        mutableIntStateOf(existingTaskFlashConfig?.durationSeconds ?: inheritedFlashRule.durationSeconds)
    }
    var flashPriority by remember(existingTaskFlashConfig, inheritedFlashRule.priority) {
        mutableStateOf(existingTaskFlashConfig?.priority ?: inheritedFlashRule.priority)
    }
    var flashReadAloud by remember(existingTaskFlashConfig, inheritedFlashRule.readAloudEnabled) {
        mutableStateOf(existingTaskFlashConfig?.readAloudEnabled ?: inheritedFlashRule.readAloudEnabled)
    }

    // Series episode-wise fields
    var mediaSeriesId by remember { mutableStateOf(initialEvent?.mediaSeriesId) }
    var mediaSeasonText by remember { mutableStateOf(initialEvent?.mediaSeasonNumber?.toString().orEmpty()) }
    var mediaEpisodeText by remember { mutableStateOf(initialEvent?.mediaEpisodeNumber?.toString().orEmpty()) }
    var mediaEpisodeTitle by remember { mutableStateOf(initialEvent?.mediaEpisodeTitle.orEmpty()) }
    var plannedSeriesRef by remember {
        val sid = initialEvent?.mediaSeriesId.orEmpty()
        val sNum = initialEvent?.mediaSeasonNumber
        val eNum = initialEvent?.mediaEpisodeNumber
        val initialRef = if (sNum != null && eNum != null && sNum > 0 && eNum > 0) {
            "${sid}S${sNum.toString().padStart(2, '0')}E${eNum.toString().padStart(2, '0')}"
        } else ""
        mutableStateOf(initialRef)
    }

    val reminders = remember { mutableStateListOf<ReminderRuleEntity>().apply { addAll(initialReminders) } }
    var newRemValue by remember { mutableStateOf("30") }
    var newRemUnit by remember { mutableStateOf(ReminderUnit.MINUTES) }
    var newRemBefore by remember { mutableStateOf(true) }
    var newRemFlash by remember { mutableStateOf(false) }
    var newRemAlarmMode by remember { mutableStateOf(AlarmPlayer.MODE_NONE) }
    var newRemToneUri by remember { mutableStateOf("") }
    var newRemToneTitle by remember { mutableStateOf("") }
    var showAlarmPicker by remember { mutableStateOf(false) }
    val reminderContext = LocalContext.current
    val systemTones = remember { AlarmPlayer.listTones(reminderContext) }
    val ext = LocalLumaColors.current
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
        if (!nextSpec.showEarlyFinish) {
            earlyFinishAllowed = false
            earlyFinishOn = false
        }
        if (!nextSpec.showSubjectPicker) {
            selectedSubjectId = null
        }
        if (cat != EventCategory.SERIES) {
            mediaSeriesId = null
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.90f)
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
            shape = RoundedCornerShape(28.dp),
            color = ext.cardBg,
            border = BorderStroke(1.dp, ext.cardBorder)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header with live category badge & hint
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f)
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
                        Column {
                            Text(
                                text = if (initialEvent == null) "New ${mainCategory.label}" else "Edit ${category.label}",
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
                    // 1. Category Selection Card
                    LumaDialogSectionCard(
                        title = "Category",
                        icon = Icons.Rounded.Category,
                        accent = activeCatColor
                    ) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(MainCategory.entries) { main ->
                                FilterChip(
                                    selected = mainCategory == main,
                                    onClick = {
                                        if (mainCategory != main) {
                                            mainCategory = main
                                            pickCategory(EventCategory.inMain(main).first())
                                        }
                                    },
                                    label = { Text(main.label) },
                                    modifier = Modifier.testTag("event_main_${main.name.lowercase()}")
                                )
                            }
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(EventCategory.inMain(mainCategory)) { cat ->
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

                    // 2. Title & Primary Context Card
                    LumaDialogSectionCard(
                        title = "Details",
                        icon = spec.icon,
                        accent = activeCatColor
                    ) {
                        OutlinedTextField(
                            value = title,
                            onValueChange = { title = SentenceTextFormatter.autoCapitalize(it); errorMsg = null },
                            label = { Text(spec.titleLabel) },
                            placeholder = if (spec.titlePlaceholder.isNotBlank()) {
                                { Text(spec.titlePlaceholder) }
                            } else null,
                            singleLine = true,
                            keyboardOptions = sentenceKeyboardOptions(),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .bringIntoViewOnFocus()
                                .testTag("event_editor_title")
                        )

                        if (spec.locationLabel != null) {
                            OutlinedTextField(
                                value = location,
                                onValueChange = { location = SentenceTextFormatter.autoCapitalize(it) },
                                label = { Text(spec.locationLabel) },
                                placeholder = { Text(spec.locationPlaceholder) },
                                singleLine = true,
                                keyboardOptions = sentenceKeyboardOptions(),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .bringIntoViewOnFocus()
                            )
                        }

                        if (spec.showSubjectPicker && subjects.isNotEmpty()) {
                            Text("Link Subject", style = MaterialTheme.typography.labelLarge)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                item {
                                    LumaFilterPill(
                                        label = "None",
                                        selected = selectedSubjectId == null,
                                        onClick = { selectedSubjectId = null }
                                    )
                                }
                                items(subjects, key = { it.id }) { sub ->
                                    val subInit = SubjectInitials.resolve(sub)
                                    LumaFilterPill(
                                        label = "$subInit • ${sub.name}",
                                        selected = selectedSubjectId == sub.id,
                                        onClick = {
                                            selectedSubjectId = sub.id
                                            if (location.isBlank()) {
                                                location = listOf(sub.defaultRoom, sub.defaultBuilding)
                                                    .filter { it.isNotBlank() }
                                                    .joinToString(" • ")
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // 3. Dedicated Series Episode Picker & Season/Episode Steppers (always shown for SERIES)
                    if (category == EventCategory.SERIES) {
                        LumaDialogSectionCard(
                            title = "Series & Episode",
                            subtitle = "Pick a series or set Season & Episode for Luma Media sync",
                            icon = Icons.Rounded.Tv,
                            accent = activeCatColor
                        ) {
                            Text(
                                text = "Media series picker is managed in the main Luma app.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = mediaSeasonText,
                                    onValueChange = { v -> mediaSeasonText = v.filter(Char::isDigit).take(2) },
                                    label = { Text("Season #") },
                                    placeholder = { Text("e.g. 1") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("event_series_season")
                                )
                                OutlinedTextField(
                                    value = mediaEpisodeText,
                                    onValueChange = { v -> mediaEpisodeText = v.filter(Char::isDigit).take(3) },
                                    label = { Text("Episode #") },
                                    placeholder = { Text("e.g. 4") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("event_series_episode")
                                )
                            }

                            OutlinedTextField(
                                value = mediaEpisodeTitle,
                                onValueChange = { mediaEpisodeTitle = it },
                                label = { Text("Episode Title (optional)") },
                                placeholder = { Text("e.g. Woe's Hollow") },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("event_series_episode_title")
                            )

                            val sInt = mediaSeasonText.toIntOrNull()?.takeIf { it > 0 }
                            val eInt = mediaEpisodeText.toIntOrNull()?.takeIf { it > 0 }
                            if (sInt != null && eInt != null) {
                                val code = "S${sInt.toString().padStart(2, '0')}E${eInt.toString().padStart(2, '0')}"
                                OutlinedButton(
                                    onClick = {
                                        val base = title
                                            .replace(Regex("(?i)\\s*[•-]\\s*S\\d{1,2}E\\d{1,3}.*$"), "")
                                            .trim()
                                        val linkedTitle = series.firstOrNull { it.id == mediaSeriesId }?.title ?: base
                                        if (linkedTitle.isNotBlank()) {
                                            title = "$linkedTitle • $code"
                                        } else {
                                            title = code
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Format title with $code")
                                }
                            }
                        }
                    }

                    // 4. Date & Time Section Card
                    LumaDialogSectionCard(
                        title = spec.timeSectionTitle,
                        icon = Icons.Rounded.Schedule,
                        accent = activeCatColor
                    ) {
                        OutlinedTextField(
                            value = dateIso,
                            onValueChange = { dateIso = it; errorMsg = null },
                            label = { Text("Date (YYYY-MM-DD)") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val today = LocalDate.now(LumaTime.zone())
                            LumaFilterPill(label = "Today", selected = dateIso == today.toString(), onClick = { dateIso = today.toString() })
                            LumaFilterPill(label = "Tomorrow", selected = dateIso == today.plusDays(1).toString(), onClick = { dateIso = today.plusDays(1).toString() })
                            LumaFilterPill(label = "+7 days", selected = dateIso == today.plusDays(7).toString(), onClick = { dateIso = today.plusDays(7).toString() })
                        }

                        if (isAllDay) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = activeCatColor.copy(alpha = 0.12f),
                                border = BorderStroke(1.dp, activeCatColor.copy(alpha = 0.32f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Event,
                                        contentDescription = null,
                                        tint = activeCatColor,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Column {
                                        Text(
                                            text = "All-Day Event (12:00 AM – 11:59 PM)",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "Covers the whole day from midnight — no clock times needed.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        } else if (category.main.timeMode == TimeMode.START_ONLY) {
                            LumaAmPmTimeField(
                                value = startTimeText,
                                onValueChange = { startTimeText = it },
                                label = "Remind at",
                                placeholder = "9:00",
                                defaultIsPm = false,
                                modifier = Modifier.fillMaxWidth()
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(listOf("09:00 AM", "12:00 PM", "05:00 PM", "09:00 PM")) { preset ->
                                    LumaFilterPill(
                                        label = preset,
                                        selected = startTimeText.equals(preset, ignoreCase = true),
                                        onClick = { startTimeText = preset }
                                    )
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                LumaAmPmTimeField(
                                    value = startTimeText,
                                    onValueChange = { startTimeText = it },
                                    label = "Start",
                                    placeholder = "9:00",
                                    defaultIsPm = false,
                                    compact = true,
                                    modifier = Modifier.weight(1f)
                                )
                                LumaAmPmTimeField(
                                    value = endTimeText,
                                    onValueChange = { endTimeText = it },
                                    label = "End",
                                    placeholder = "10:00",
                                    defaultIsPm = false,
                                    compact = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(30 to "+30m", 60 to "+1h", 120 to "+2h").forEach { (durMins, label) ->
                                    LumaFilterPill(
                                        label = label,
                                        selected = false,
                                        onClick = {
                                            val start = CollegeImportParser.parseTimeMinutes(startTimeText)
                                            if (start != null) {
                                                endTimeText = minsToHHmm((start + durMins).coerceAtMost(23 * 60 + 59))
                                            }
                                        }
                                    )
                                }
                            }

                            Spacer(Modifier.height(6.dp))
                            LumaDivider()
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Actual Timing (optional)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        text = "Records when you actually started/ended without erasing the planned time.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (actualStartText.isNotBlank() || actualEndText.isNotBlank()) {
                                    TextButton(onClick = { actualStartText = ""; actualEndText = "" }) {
                                        Text("Clear")
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                LumaAmPmTimeField(
                                    value = actualStartText,
                                    onValueChange = { actualStartText = it },
                                    label = "Actual start",
                                    placeholder = "12:15",
                                    defaultIsPm = true,
                                    compact = true,
                                    modifier = Modifier.weight(1f)
                                )
                                LumaAmPmTimeField(
                                    value = actualEndText,
                                    onValueChange = { actualEndText = it },
                                    label = "Actual end",
                                    placeholder = "1:15",
                                    defaultIsPm = true,
                                    compact = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    // 5. Category-Specific Tag Card (Last Used + Common + Custom)
                    LumaDialogSectionCard(
                        title = "Tag (optional)",
                        icon = Icons.Rounded.LocalOffer,
                        accent = activeCatColor
                    ) {
                        TagQuickPickRows(
                            lastUsedTags = lastUsedEventTags,
                            commonTags = commonEventTags,
                            isSelected = { preset -> customTag.equals(preset, ignoreCase = true) },
                            onToggle = { preset ->
                                customTag = if (customTag.equals(preset, ignoreCase = true)) "" else preset
                            }
                        )
                        OutlinedTextField(
                            value = customTag,
                            onValueChange = { customTag = it.take(20) },
                            label = { Text("Custom Tag") },
                            placeholder = { Text(commonEventTags.take(3).joinToString(", ") + "...") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    // 6. Task Options & Notes Card (only showing relevant toggles for this category)
                    LumaDialogSectionCard(
                        title = "Options & Notes",
                        icon = Icons.Rounded.Tune,
                        accent = activeCatColor
                    ) {
                        if (spec.showDeadlineToggle) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Count as Deadline", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                    Text(
                                        "Pins in Upcoming Deadlines & counts toward deadline badges",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(checked = isDeadline, onCheckedChange = { isDeadline = it })
                            }
                        }

                        if (spec.showEarlyFinish) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Allow Early Finish", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                    Text(
                                        "Earn bonus points if completed before end time",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = earlyFinishAllowed && earlyFinishOn,
                                    onCheckedChange = { checked ->
                                        earlyFinishAllowed = checked
                                        earlyFinishOn = checked
                                    }
                                )
                            }
                        }

                        OutlinedTextField(
                            value = description,
                            onValueChange = { description = SentenceTextFormatter.autoCapitalize(it) },
                            label = { Text(spec.notesLabel) },
                            placeholder = if (spec.notesPlaceholder.isNotBlank()) {
                                { Text(spec.notesPlaceholder) }
                            } else null,
                            maxLines = 4,
                            keyboardOptions = sentenceKeyboardOptions(),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .bringIntoViewOnFocus()
                        )
                    }

                    if (category != EventCategory.DIARY) {
                        LumaDialogSectionCard(
                            title = "Flash Interruption Override",
                            icon = Icons.Rounded.Bolt,
                            accent = activeCatColor
                        ) {
                            Text(
                                text = "Inherited (${inheritedFlashRule.sourceLabel}): ${if (inheritedFlashRule.enabled) "ON" else "OFF"} • ${FlashInterruptionEngine.formatDurationLabel(inheritedFlashRule.durationSeconds)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(listOf(0 to "Inherit", 1 to "Custom ON", 2 to "Custom OFF")) { (mode, label) ->
                                    LumaFilterPill(
                                        label = label,
                                        selected = flashOverrideMode == mode,
                                        onClick = { flashOverrideMode = mode }
                                    )
                                }
                            }
                            if (flashOverrideMode == 1) {
                                Text("Duration (5s+)", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(FlashInterruptionEngine.DURATION_PRESETS_SECONDS) { sec ->
                                        LumaFilterPill(
                                            label = FlashInterruptionEngine.formatDurationLabel(sec),
                                            selected = flashDurationSec == sec,
                                            onClick = { flashDurationSec = sec }
                                        )
                                    }
                                }
                                Text("Priority & Voice", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(FlashPriorityLevel.ALL) { level ->
                                        LumaFilterPill(
                                            label = FlashPriorityLevel.label(level),
                                            selected = flashPriority == level,
                                            onClick = { flashPriority = level }
                                        )
                                    }
                                    item {
                                        LumaFilterPill(
                                            label = if (flashReadAloud) "Read Aloud: ON" else "Read Aloud: OFF",
                                            selected = flashReadAloud,
                                            onClick = { flashReadAloud = !flashReadAloud }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 7. Reminders Card
                    LumaDialogSectionCard(
                        title = "Reminders (${reminders.size})",
                        icon = Icons.Rounded.Notifications,
                        accent = activeCatColor
                    ) {
                        reminders.forEach { r ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = ext.cardBg,
                                border = BorderStroke(0.8.dp, ext.cardBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = reminderTimingText(r.offsetValue, r.offsetUnit, r.offsetMinutes) +
                                            (if (r.useFlashInterruption) " • Flash" else "") + alarmSuffix(r),
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = { reminders.remove(r) },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Remove reminder", modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = newRemValue,
                                onValueChange = { newRemValue = it.filter { ch -> ch.isDigit() } },
                                label = { Text("Offset") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.width(82.dp)
                            )
                            ReminderUnit.entries.forEach { unit ->
                                FilterChip(
                                    selected = newRemUnit == unit,
                                    onClick = { newRemUnit = unit },
                                    label = { Text(unit.label.take(4)) }
                                )
                            }
                        }

                        FilterChip(
                            selected = newRemValue == "0",
                            onClick = { newRemValue = "0"; newRemUnit = ReminderUnit.MINUTES },
                            label = { Text(if (isAllDay) "Remind at midnight (12:00 AM)" else "Remind at start time") }
                        )

                        OutlinedButton(
                            onClick = { showAlarmPicker = true },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("event_alarm_picker_btn")
                        ) {
                            Icon(Icons.Rounded.Notifications, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Alarm: " + alarmChoiceLabel(newRemAlarmMode, newRemToneTitle))
                        }

                        if (showAlarmPicker) {
                            AlarmSoundPickerDialog(
                                tones = systemTones,
                                selectedMode = newRemAlarmMode,
                                selectedToneUri = newRemToneUri,
                                onPick = { mode, uri, toneTitle ->
                                    newRemAlarmMode = mode
                                    newRemToneUri = uri
                                    newRemToneTitle = toneTitle
                                    showAlarmPicker = false
                                },
                                onDismiss = { showAlarmPicker = false }
                            )
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = newRemBefore,
                                onClick = { newRemBefore = true },
                                label = { Text("Before start", maxLines = 1) },
                                modifier = Modifier.weight(1f)
                            )
                            FilterChip(
                                selected = !newRemBefore,
                                onClick = { newRemBefore = false },
                                label = { Text("After start", maxLines = 1) },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            FilterChip(
                                selected = newRemFlash,
                                onClick = { newRemFlash = !newRemFlash },
                                label = { Text("Flash Interruption") }
                            )
                            FilledTonalButton(
                                onClick = {
                                    val v = newRemValue.toIntOrNull()?.coerceAtLeast(0) ?: 30
                                    val mins = (if (newRemBefore) v else -v) * newRemUnit.minutesMultiplier
                                    reminders.add(
                                        ReminderRuleEntity(
                                            id = "rem_${UUID.randomUUID().toString().take(8)}",
                                            eventId = initialEvent?.id,
                                            categoryGroup = category.reminderGroup.name,
                                            offsetValue = v,
                                            offsetUnit = newRemUnit.name,
                                            offsetMinutes = mins,
                                            useNotification = true,
                                            useFlashInterruption = newRemFlash,
                                            alarmMode = newRemAlarmMode,
                                            alarmSoundUri = if (newRemAlarmMode == AlarmPlayer.MODE_TONE) newRemToneUri.ifBlank { null } else null
                                        )
                                    )
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.testTag("event_add_reminder_btn")
                            ) {
                                Text("+ Add Reminder")
                            }
                        }
                    }

                    if (errorMsg != null) {
                        Text(
                            text = errorMsg!!,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                LumaDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            if (title.isBlank()) {
                                errorMsg = "Please enter an event title."
                                return@Button
                            }
                            if (!CollegeImportParser.isValidIsoDate(dateIso.trim())) {
                                errorMsg = "Enter a valid date in YYYY-MM-DD format."
                                return@Button
                            }
                            val startMin = if (isAllDay) null else CollegeImportParser.parseTimeMinutes(startTimeText)
                            val endMin = if (isAllDay || category.main.timeMode != TimeMode.START_END) null else CollegeImportParser.parseTimeMinutes(endTimeText)
                            if (!isAllDay && startMin == null) {
                                errorMsg = "Enter a valid start time (e.g., 9:00 AM or 2:30 PM)."
                                return@Button
                            }
                            if (!isAllDay && category.main.timeMode == TimeMode.START_END) {
                                if (endMin == null) {
                                    errorMsg = "Enter a valid end time (e.g., 10:00 AM or 3:30 PM)."
                                    return@Button
                                }
                                if (startMin != null && endMin <= startMin) {
                                    errorMsg = "End time must be after start time."
                                    return@Button
                                }
                            }
                            val id = initialEvent?.id ?: "evt_${UUID.randomUUID().toString().take(10)}"
                            val resolvedSeriesId = if (category == EventCategory.SERIES) {
                                mediaSeriesId?.takeIf { it.isNotBlank() }
                                    ?: series.firstOrNull {
                                        title.trim().startsWith(it.title.trim(), ignoreCase = true)
                                    }?.id
                            } else null
                            val resolvedSeasonNum = if (category == EventCategory.SERIES) {
                                mediaSeasonText.toIntOrNull()?.takeIf { it > 0 }
                            } else null
                            val resolvedEpNum = if (category == EventCategory.SERIES) {
                                mediaEpisodeText.toIntOrNull()?.takeIf { it > 0 }
                            } else null
                            val resolvedEpTitle = if (category == EventCategory.SERIES) {
                                mediaEpisodeTitle.trim().takeIf { it.isNotBlank() }
                            } else null

                            val actualStartMin = if (isAllDay || actualStartText.isBlank()) null else CollegeImportParser.parseTimeMinutes(actualStartText)
                            val actualEndMin = if (isAllDay || actualEndText.isBlank()) null else CollegeImportParser.parseTimeMinutes(actualEndText)
                            if (actualStartText.isNotBlank() && actualStartMin == null) {
                                errorMsg = "Enter a valid actual start time (e.g., 12:15 PM)."
                                return@Button
                            }
                            if (actualEndText.isNotBlank() && actualEndMin == null) {
                                errorMsg = "Enter a valid actual end time (e.g., 1:15 PM)."
                                return@Button
                            }
                            if (actualStartMin != null && actualEndMin != null && actualEndMin <= actualStartMin) {
                                errorMsg = "Actual end time must be after actual start time."
                                return@Button
                            }

                            val saved = CalendarEventEntity(
                                id = id,
                                title = title.trim(),
                                description = description.trim(),
                                category = category.name,
                                dateIso = dateIso.trim(),
                                startTimeMinutes = startMin,
                                endTimeMinutes = endMin,
                                location = if (spec.locationLabel != null) location.trim() else "",
                                isCompleted = initialEvent?.isCompleted ?: false,
                                completedAt = initialEvent?.completedAt,
                                isDeadline = if (spec.showDeadlineToggle) isDeadline else false,
                                isRoutine = category.main == MainCategory.SCHEDULE,
                                earlyFinishEnabled = spec.showEarlyFinish && earlyFinishAllowed && earlyFinishOn,
                                routineDaysCsv = initialEvent?.routineDaysCsv.orEmpty(),
                                semesterId = initialEvent?.semesterId ?: if (category.isCollegeRelated) activeSemesterId else null,
                                subjectId = if (spec.showSubjectPicker) selectedSubjectId else null,
                                colorHexOverride = initialEvent?.colorHexOverride,
                                customTag = customTag.trim(),
                                snoozeCount = initialEvent?.snoozeCount ?: 0,
                                mediaSeriesId = resolvedSeriesId,
                                mediaSeasonNumber = resolvedSeasonNum,
                                mediaEpisodeNumber = resolvedEpNum,
                                mediaEpisodeTitle = resolvedEpTitle,
                                actualStartTimeMinutes = actualStartMin,
                                actualEndTimeMinutes = actualEndMin,
                                createdAt = initialEvent?.createdAt ?: System.currentTimeMillis()
                            )
                            val taskFlashKey = FlashInterruptionEngine.targetKeyForTask(id)
                            when (flashOverrideMode) {
                                0 -> if (existingTaskFlashConfig != null) onDeleteFlashConfig(taskFlashKey)
                                1 -> onSaveFlashConfig(
                                    (existingTaskFlashConfig ?: FlashInterruptionEngine.defaultConfigForTarget(
                                        targetKey = taskFlashKey,
                                        targetType = FlashTargetType.TASK,
                                        targetLabel = saved.title
                                    )).copy(
                                        targetLabel = saved.title,
                                        enabled = true,
                                        durationSeconds = FlashInterruptionEngine.clampDurationSeconds(flashDurationSec),
                                        priority = flashPriority,
                                        readAloudEnabled = flashReadAloud,
                                        allowDuringQuietHours = flashPriority == FlashPriorityLevel.CRITICAL,
                                        updatedAt = System.currentTimeMillis()
                                    )
                                )
                                2 -> onSaveFlashConfig(
                                    (existingTaskFlashConfig ?: FlashInterruptionEngine.defaultConfigForTarget(
                                        targetKey = taskFlashKey,
                                        targetType = FlashTargetType.TASK,
                                        targetLabel = saved.title
                                    )).copy(
                                        targetLabel = saved.title,
                                        enabled = false,
                                        updatedAt = System.currentTimeMillis()
                                    )
                                )
                            }
                            onSave(saved, reminders.toList())
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("event_editor_save"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Save ${category.label}")
                    }
                }
            }
        }
    }
}

private fun minsToHHmm(mins: Int): String {
    val h = (mins / 60).coerceIn(0, 23)
    val m = (mins % 60).coerceIn(0, 59)
    return LumaScoring.formatClock(h * 60 + m)
}

private fun alarmSuffix(r: ReminderRuleEntity): String = when (r.alarmMode) {
    AlarmPlayer.MODE_READ_ALOUD -> " • Read aloud"
    AlarmPlayer.MODE_VIBRATE_ONLY -> " • Vibrate only"
    AlarmPlayer.MODE_TONE -> " • Alarm tone"
    else -> ""
}

internal fun alarmChoiceLabel(mode: String, toneTitle: String): String = when (mode) {
    AlarmPlayer.MODE_READ_ALOUD -> "Read aloud"
    AlarmPlayer.MODE_VIBRATE_ONLY -> "Vibrate only"
    AlarmPlayer.MODE_TONE -> toneTitle.ifBlank { "Tone" }
    else -> "None"
}

@Composable
internal fun AlarmSoundPickerDialog(
    tones: List<AlarmTone>,
    selectedMode: String,
    selectedToneUri: String,
    onPick: (mode: String, uri: String, title: String) -> Unit,
    onDismiss: () -> Unit
) {
    val ext = LocalLumaColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        containerColor = ext.cardBg,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        title = { Text("Alarm sound") },
        text = {
            LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                item {
                    AlarmPickerRow("None", selectedMode == AlarmPlayer.MODE_NONE) {
                        onPick(AlarmPlayer.MODE_NONE, "", "")
                    }
                }
                item {
                    AlarmPickerRow("Read aloud (speaks the task title)", selectedMode == AlarmPlayer.MODE_READ_ALOUD) {
                        onPick(AlarmPlayer.MODE_READ_ALOUD, "", "")
                    }
                }
                item {
                    AlarmPickerRow("Vibrate only", selectedMode == AlarmPlayer.MODE_VIBRATE_ONLY) {
                        onPick(AlarmPlayer.MODE_VIBRATE_ONLY, "", "")
                    }
                }
                items(tones) { tone ->
                    AlarmPickerRow(
                        tone.title.ifBlank { "Unnamed tone" },
                        selectedMode == AlarmPlayer.MODE_TONE && selectedToneUri == tone.uri
                    ) {
                        onPick(AlarmPlayer.MODE_TONE, tone.uri, tone.title)
                    }
                }
            }
        }
    )
}

@Composable
internal fun AlarmPickerRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(text = label, modifier = Modifier.padding(start = 8.dp))
    }
}

/** Timing text for a reminder: "At start time", "30 minutes before", or "15 minutes after". */
internal fun reminderTimingText(offsetValue: Int, offsetUnit: String, offsetMinutes: Int): String = when {
    offsetMinutes == 0 -> "At start time"
    offsetMinutes > 0 -> "$offsetValue ${offsetUnit.lowercase()} before"
    else -> "$offsetValue ${offsetUnit.lowercase()} after"
}

package io.github.impostor343.luma.ui.screens.college

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Deselect
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FilterListOff
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.impostor343.luma.data.model.EventCategory
import io.github.impostor343.luma.data.model.MainCategory
import io.github.impostor343.luma.domain.AiImportSectionKey
import io.github.impostor343.luma.domain.CollegeImportParser
import io.github.impostor343.luma.domain.ImportEntryRef
import io.github.impostor343.luma.domain.ImportValidationPreview
import io.github.impostor343.luma.domain.ImportedAcademicItem
import io.github.impostor343.luma.domain.ImportedDayLabel
import io.github.impostor343.luma.domain.ImportedItem
import io.github.impostor343.luma.domain.ImportedLecture
import io.github.impostor343.luma.domain.ImportedSemesterMeta
import io.github.impostor343.luma.domain.ImportedSemesterPayload
import io.github.impostor343.luma.domain.ImportedSubject
import io.github.impostor343.luma.ui.components.LumaCard
import io.github.impostor343.luma.ui.theme.LocalLumaColors

private val WEEKDAY_OPTIONS = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
private val ITEM_CATEGORIES = listOf("Event", "Schedule", "Task", "Reminder")

internal data class BulkEntryEditSpec(
    val category: EventCategory? = null,
    val dateIso: String? = null,
    val shiftDays: Int = 0,
    val startTime: String? = null,
    val endTime: String? = null,
    val location: String? = null,
    val subjectName: String? = null,
    val notes: String? = null
)

private sealed interface BulkCategoryTarget {
    data object Selected : BulkCategoryTarget
    data object WholeImport : BulkCategoryTarget
    data class Section(val sectionKey: String, val label: String) : BulkCategoryTarget
}

private sealed interface ActiveImportEditTarget {
    data object SemesterMeta : ActiveImportEditTarget
    data class Subject(val index: Int?) : ActiveImportEditTarget
    data class Lecture(val index: Int?) : ActiveImportEditTarget
    data class Academic(val sectionKey: String, val label: String, val index: Int?) : ActiveImportEditTarget
    data class TeachingDay(val index: Int?) : ActiveImportEditTarget
    data class CustomItem(val index: Int?) : ActiveImportEditTarget
}

/**
 * Full-control interactive pre-import workbench allowing users to inspect, edit in detail,
 * add, delete individual items, remove duplicates (per section or all at once), or wipe any
 * entire section / the whole import BEFORE saving to Luma.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiImportReviewEditor(
    preview: ImportValidationPreview,
    existingSubjectNames: List<String>,
    onPayloadChange: (ImportedSemesterPayload) -> Unit,
    onDiscardWholeImport: () -> Unit,
    onConfirmImport: () -> Unit
) {
    val ext = LocalLumaColors.current
    val payload = preview.payload
    val dupReport = preview.duplicateReport

    val expandedSections = remember {
        mutableStateMapOf(
            "SEMESTER" to true,
            AiImportSectionKey.SUBJECTS to false,
            AiImportSectionKey.LECTURES to true,
            AiImportSectionKey.HOLIDAYS to false,
            AiImportSectionKey.EXAMS to true,
            AiImportSectionKey.ASSIGNMENTS to true,
            AiImportSectionKey.ACADEMIC_EVENTS to false,
            AiImportSectionKey.TEACHING_DAYS to false,
            AiImportSectionKey.ITEMS to false
        )
    }
    var showWarnings by remember { mutableStateOf(false) }
    var editTarget by remember { mutableStateOf<ActiveImportEditTarget?>(null) }
    var confirmClearSection by remember { mutableStateOf<Pair<String, String>?>(null) }
    var confirmDiscardAll by remember { mutableStateOf(false) }
    var selectedRefs by remember { mutableStateOf<Set<ImportEntryRef>>(emptySet()) }
    var bulkCategoryTarget by remember { mutableStateOf<BulkCategoryTarget?>(null) }
    var showBulkEditDialog by remember { mutableStateOf(false) }
    var showConfirmDeleteSelected by remember { mutableStateOf(false) }

    val allRefs = remember(payload) { CollegeImportParser.allSelectableRefs(payload) }
    val validSelected = remember(allRefs, selectedRefs) { selectedRefs.intersect(allRefs) }
    val allSelected = allRefs.isNotEmpty() && validSelected.size == allRefs.size

    fun toggleRef(ref: ImportEntryRef) {
        selectedRefs = if (ref in validSelected) validSelected - ref else validSelected + ref
    }

    fun toggleSectionSelection(sectionKey: String) {
        val secRefs = CollegeImportParser.refsForSection(payload, sectionKey)
        if (secRefs.isEmpty()) return
        selectedRefs = if (secRefs.all { it in validSelected }) {
            validSelected - secRefs
        } else {
            validSelected + secRefs
        }
    }

    val subjectQuickPicks = remember(payload.subjects, existingSubjectNames) {
        (payload.subjects.mapNotNull { it.name?.trim()?.takeIf { n -> n.isNotBlank() } } + existingSubjectNames).distinct().sorted()
    }

    LumaCard {
        // Header & global controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Review & Edit Before Import",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${preview.subjectCount} subj • ${preview.lectureCount} lec • ${preview.holidayCount} hol • ${preview.examCount} exam • ${preview.assignmentCount} task • ${preview.academicEventCount} evt",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(
                onClick = { confirmDiscardAll = true },
                colors = ButtonDefaults.textButtonColors(contentColor = ext.danger),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Clear All", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Global bulk control bar: Select/Unselect All, Whole-Import Category, Bulk Edit, Bulk Delete
        if (allRefs.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = ext.cardSoftBg,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Checklist,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = if (validSelected.isEmpty()) {
                                "${allRefs.size} entr${if (allRefs.size == 1) "y" else "ies"} — select one, many, or all"
                            } else {
                                "${validSelected.size} of ${allRefs.size} selected"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(
                            onClick = { selectedRefs = if (allSelected) emptySet() else allRefs },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.heightIn(min = 34.dp)
                        ) {
                            Icon(
                                if (allSelected) Icons.Rounded.Deselect else Icons.Rounded.SelectAll,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (allSelected) "Unselect All" else "Select All", fontSize = 12.sp, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { bulkCategoryTarget = BulkCategoryTarget.WholeImport },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.heightIn(min = 34.dp)
                        ) {
                            Icon(Icons.Rounded.Category, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("All Categories", fontSize = 12.sp, maxLines = 1)
                        }
                        if (validSelected.isNotEmpty()) {
                            OutlinedButton(
                                onClick = { bulkCategoryTarget = BulkCategoryTarget.Selected },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier.heightIn(min = 34.dp)
                            ) {
                                Icon(Icons.Rounded.Category, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Category (${validSelected.size})", fontSize = 12.sp, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { showBulkEditDialog = true },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier.heightIn(min = 34.dp)
                            ) {
                                Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Update (${validSelected.size})", fontSize = 12.sp, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { showConfirmDeleteSelected = true },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = ext.danger),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier.heightIn(min = 34.dp)
                            ) {
                                Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Delete (${validSelected.size})", fontSize = 12.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }

        // Duplicate cleanup & warnings banner (wrapped cleanly so nothing clips on narrow screens)
        if (dupReport.totalDuplicateCount > 0 || preview.warnings.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (dupReport.totalDuplicateCount > 0) {
                    FilledDuplicateButton(
                        count = dupReport.totalDuplicateCount,
                        onClick = {
                            onPayloadChange(CollegeImportParser.removeDuplicates(payload, dupReport))
                        }
                    )
                }
                if (preview.warnings.isNotEmpty()) {
                    OutlinedButton(
                        onClick = { showWarnings = !showWarnings },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Rounded.Warning, contentDescription = null, tint = ext.warning, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = "${preview.warnings.size} Warning${if (preview.warnings.size == 1) "" else "s"}",
                            fontSize = 12.sp,
                            color = ext.warning,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        AnimatedVisibility(visible = showWarnings && preview.warnings.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = ext.warning.copy(alpha = 0.12f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    preview.warnings.forEach { w ->
                        Text("• $w", style = MaterialTheme.typography.bodySmall, color = ext.warning)
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        Spacer(Modifier.height(8.dp))

        // 0. Semester Metadata
        if (payload.semester != null) {
            val sem = payload.semester
            ImportSectionHeader(
                title = "Semester Details",
                count = 1,
                dupCount = 0,
                expanded = expandedSections["SEMESTER"] == true,
                onToggleExpand = { expandedSections["SEMESTER"] = !(expandedSections["SEMESTER"] ?: false) },
                onAdd = null,
                onRemoveDupes = null,
                onClearSection = { onPayloadChange(payload.copy(semester = null)) }
            )
            AnimatedVisibility(visible = expandedSections["SEMESTER"] == true) {
                ImportItemRow(
                    title = sem.name?.takeIf { it.isNotBlank() } ?: "Semester ${sem.semesterNumber ?: 1}",
                    subtitle = listOfNotNull(
                        sem.semesterNumber?.let { "Sem #$it" },
                        if (!sem.startDate.isNullOrBlank() || !sem.endDate.isNullOrBlank()) "${sem.startDate ?: "?"} → ${sem.endDate ?: "?"}" else null,
                        sem.attendanceThresholdPercent?.let { "Min $it%" }
                    ).joinToString(" • ").ifBlank { "Tap edit to set dates or threshold" },
                    isDuplicate = false,
                    onEdit = { editTarget = ActiveImportEditTarget.SemesterMeta },
                    onDelete = { onPayloadChange(payload.copy(semester = null)) }
                )
            }
            Spacer(Modifier.height(6.dp))
        } else {
            TextButton(
                onClick = { editTarget = ActiveImportEditTarget.SemesterMeta },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Add Semester Metadata", fontSize = 12.sp)
            }
        }

        // 1. Subjects
        ImportSectionBlock(
            sectionKey = AiImportSectionKey.SUBJECTS,
            title = "Subjects",
            count = payload.subjects.size,
            dupCount = dupReport.subjectDupIndices.size,
            expanded = expandedSections[AiImportSectionKey.SUBJECTS] == true,
            onToggleExpand = { expandedSections[AiImportSectionKey.SUBJECTS] = !(expandedSections[AiImportSectionKey.SUBJECTS] ?: false) },
            sectionAllSelected = payload.subjects.isNotEmpty() && payload.subjects.indices.all { ImportEntryRef(AiImportSectionKey.SUBJECTS, it) in validSelected },
            onToggleSelectSection = { toggleSectionSelection(AiImportSectionKey.SUBJECTS) },
            onChangeSectionCategory = null,
            onAdd = { editTarget = ActiveImportEditTarget.Subject(null) },
            onRemoveDupes = { onPayloadChange(CollegeImportParser.removeSectionDuplicates(payload, dupReport, AiImportSectionKey.SUBJECTS)) },
            onClearSection = { confirmClearSection = AiImportSectionKey.SUBJECTS to "Subjects" }
        ) {
            payload.subjects.forEachIndexed { idx, sub ->
                val ref = ImportEntryRef(AiImportSectionKey.SUBJECTS, idx)
                ImportItemRow(
                    title = listOfNotNull(sub.code?.takeIf { it.isNotBlank() }, sub.name?.takeIf { it.isNotBlank() }).joinToString(" · ").ifBlank { "(Unnamed subject)" },
                    subtitle = listOfNotNull(
                        sub.teacher?.takeIf { it.isNotBlank() },
                        sub.room?.takeIf { it.isNotBlank() }?.let { "Room $it" },
                        sub.building?.takeIf { it.isNotBlank() }
                    ).joinToString(" • ").ifBlank { "No teacher/room specified" },
                    isDuplicate = idx in dupReport.subjectDupIndices,
                    selected = ref in validSelected,
                    onToggleSelect = { toggleRef(ref) },
                    onEdit = { editTarget = ActiveImportEditTarget.Subject(idx) },
                    onDelete = { onPayloadChange(payload.copy(subjects = payload.subjects.toMutableList().apply { removeAt(idx) })) }
                )
            }
        }

        // 2. Timetable Lectures
        ImportSectionBlock(
            sectionKey = AiImportSectionKey.LECTURES,
            title = "Timetable Lectures",
            count = payload.timetable.size,
            dupCount = dupReport.lectureDupIndices.size,
            expanded = expandedSections[AiImportSectionKey.LECTURES] == true,
            onToggleExpand = { expandedSections[AiImportSectionKey.LECTURES] = !(expandedSections[AiImportSectionKey.LECTURES] ?: false) },
            sectionAllSelected = payload.timetable.isNotEmpty() && payload.timetable.indices.all { ImportEntryRef(AiImportSectionKey.LECTURES, it) in validSelected },
            onToggleSelectSection = { toggleSectionSelection(AiImportSectionKey.LECTURES) },
            onChangeSectionCategory = { bulkCategoryTarget = BulkCategoryTarget.Section(AiImportSectionKey.LECTURES, "Timetable Lectures") },
            onAdd = { editTarget = ActiveImportEditTarget.Lecture(null) },
            onRemoveDupes = { onPayloadChange(CollegeImportParser.removeSectionDuplicates(payload, dupReport, AiImportSectionKey.LECTURES)) },
            onClearSection = { confirmClearSection = AiImportSectionKey.LECTURES to "Timetable Lectures" }
        ) {
            payload.timetable.forEachIndexed { idx, lec ->
                val ref = ImportEntryRef(AiImportSectionKey.LECTURES, idx)
                ImportItemRow(
                    title = "${lec.weekday ?: "?"} L${lec.lectureNumber ?: (idx + 1)} · ${lec.subjectName ?: lec.subjectId ?: "(No subject)"}",
                    subtitle = listOfNotNull(
                        "${lec.startTime ?: "?"} – ${lec.endTime ?: "?"}",
                        lec.room?.takeIf { it.isNotBlank() }?.let { "Room $it" },
                        lec.teacher?.takeIf { it.isNotBlank() }
                    ).joinToString(" • "),
                    categoryBadge = EventCategory.COLLEGE_LECTURE.label,
                    isDuplicate = idx in dupReport.lectureDupIndices,
                    selected = ref in validSelected,
                    onToggleSelect = { toggleRef(ref) },
                    onEdit = { editTarget = ActiveImportEditTarget.Lecture(idx) },
                    onDelete = { onPayloadChange(payload.copy(timetable = payload.timetable.toMutableList().apply { removeAt(idx) })) }
                )
            }
        }

        // 3. Holidays
        AcademicSectionBlock(
            sectionKey = AiImportSectionKey.HOLIDAYS,
            title = "Holidays",
            singularLabel = "Holiday",
            defaultCategory = EventCategory.HOLIDAY,
            list = payload.holidays,
            dupIndices = dupReport.holidayDupIndices,
            selectedRefs = validSelected,
            expanded = expandedSections[AiImportSectionKey.HOLIDAYS] == true,
            onToggleExpand = { expandedSections[AiImportSectionKey.HOLIDAYS] = !(expandedSections[AiImportSectionKey.HOLIDAYS] ?: false) },
            onToggleSelectSection = { toggleSectionSelection(AiImportSectionKey.HOLIDAYS) },
            onToggleSelectRef = ::toggleRef,
            onChangeSectionCategory = { bulkCategoryTarget = BulkCategoryTarget.Section(AiImportSectionKey.HOLIDAYS, "Holidays") },
            onAdd = { editTarget = ActiveImportEditTarget.Academic(AiImportSectionKey.HOLIDAYS, "Holiday", null) },
            onEdit = { i -> editTarget = ActiveImportEditTarget.Academic(AiImportSectionKey.HOLIDAYS, "Holiday", i) },
            onDelete = { i -> onPayloadChange(payload.copy(holidays = payload.holidays.toMutableList().apply { removeAt(i) })) },
            onRemoveDupes = { onPayloadChange(CollegeImportParser.removeSectionDuplicates(payload, dupReport, AiImportSectionKey.HOLIDAYS)) },
            onClearSection = { confirmClearSection = AiImportSectionKey.HOLIDAYS to "Holidays" }
        )

        // 4. Examinations
        AcademicSectionBlock(
            sectionKey = AiImportSectionKey.EXAMS,
            title = "Examinations",
            singularLabel = "Exam",
            defaultCategory = EventCategory.COLLEGE_EXAM,
            list = payload.examinations,
            dupIndices = dupReport.examDupIndices,
            selectedRefs = validSelected,
            expanded = expandedSections[AiImportSectionKey.EXAMS] == true,
            onToggleExpand = { expandedSections[AiImportSectionKey.EXAMS] = !(expandedSections[AiImportSectionKey.EXAMS] ?: false) },
            onToggleSelectSection = { toggleSectionSelection(AiImportSectionKey.EXAMS) },
            onToggleSelectRef = ::toggleRef,
            onChangeSectionCategory = { bulkCategoryTarget = BulkCategoryTarget.Section(AiImportSectionKey.EXAMS, "Examinations") },
            onAdd = { editTarget = ActiveImportEditTarget.Academic(AiImportSectionKey.EXAMS, "Examination", null) },
            onEdit = { i -> editTarget = ActiveImportEditTarget.Academic(AiImportSectionKey.EXAMS, "Examination", i) },
            onDelete = { i -> onPayloadChange(payload.copy(examinations = payload.examinations.toMutableList().apply { removeAt(i) })) },
            onRemoveDupes = { onPayloadChange(CollegeImportParser.removeSectionDuplicates(payload, dupReport, AiImportSectionKey.EXAMS)) },
            onClearSection = { confirmClearSection = AiImportSectionKey.EXAMS to "Examinations" }
        )

        // 5. Assignments
        AcademicSectionBlock(
            sectionKey = AiImportSectionKey.ASSIGNMENTS,
            title = "Assignments",
            singularLabel = "Assignment",
            defaultCategory = EventCategory.ASSIGNMENT,
            list = payload.assignments,
            dupIndices = dupReport.assignmentDupIndices,
            selectedRefs = validSelected,
            expanded = expandedSections[AiImportSectionKey.ASSIGNMENTS] == true,
            onToggleExpand = { expandedSections[AiImportSectionKey.ASSIGNMENTS] = !(expandedSections[AiImportSectionKey.ASSIGNMENTS] ?: false) },
            onToggleSelectSection = { toggleSectionSelection(AiImportSectionKey.ASSIGNMENTS) },
            onToggleSelectRef = ::toggleRef,
            onChangeSectionCategory = { bulkCategoryTarget = BulkCategoryTarget.Section(AiImportSectionKey.ASSIGNMENTS, "Assignments") },
            onAdd = { editTarget = ActiveImportEditTarget.Academic(AiImportSectionKey.ASSIGNMENTS, "Assignment", null) },
            onEdit = { i -> editTarget = ActiveImportEditTarget.Academic(AiImportSectionKey.ASSIGNMENTS, "Assignment", i) },
            onDelete = { i -> onPayloadChange(payload.copy(assignments = payload.assignments.toMutableList().apply { removeAt(i) })) },
            onRemoveDupes = { onPayloadChange(CollegeImportParser.removeSectionDuplicates(payload, dupReport, AiImportSectionKey.ASSIGNMENTS)) },
            onClearSection = { confirmClearSection = AiImportSectionKey.ASSIGNMENTS to "Assignments" }
        )

        // 6. Academic Events
        AcademicSectionBlock(
            sectionKey = AiImportSectionKey.ACADEMIC_EVENTS,
            title = "Academic Events",
            singularLabel = "Event",
            defaultCategory = EventCategory.CUSTOM,
            list = payload.academicEvents,
            dupIndices = dupReport.academicEventDupIndices,
            selectedRefs = validSelected,
            expanded = expandedSections[AiImportSectionKey.ACADEMIC_EVENTS] == true,
            onToggleExpand = { expandedSections[AiImportSectionKey.ACADEMIC_EVENTS] = !(expandedSections[AiImportSectionKey.ACADEMIC_EVENTS] ?: false) },
            onToggleSelectSection = { toggleSectionSelection(AiImportSectionKey.ACADEMIC_EVENTS) },
            onToggleSelectRef = ::toggleRef,
            onChangeSectionCategory = { bulkCategoryTarget = BulkCategoryTarget.Section(AiImportSectionKey.ACADEMIC_EVENTS, "Academic Events") },
            onAdd = { editTarget = ActiveImportEditTarget.Academic(AiImportSectionKey.ACADEMIC_EVENTS, "Academic Event", null) },
            onEdit = { i -> editTarget = ActiveImportEditTarget.Academic(AiImportSectionKey.ACADEMIC_EVENTS, "Academic Event", i) },
            onDelete = { i -> onPayloadChange(payload.copy(academicEvents = payload.academicEvents.toMutableList().apply { removeAt(i) })) },
            onRemoveDupes = { onPayloadChange(CollegeImportParser.removeSectionDuplicates(payload, dupReport, AiImportSectionKey.ACADEMIC_EVENTS)) },
            onClearSection = { confirmClearSection = AiImportSectionKey.ACADEMIC_EVENTS to "Academic Events" }
        )

        // 7. Teaching / Holiday Days
        ImportSectionBlock(
            sectionKey = AiImportSectionKey.TEACHING_DAYS,
            title = "Teaching / Holiday Days",
            count = payload.regularTeachingDays.size,
            dupCount = dupReport.teachingDayDupIndices.size,
            expanded = expandedSections[AiImportSectionKey.TEACHING_DAYS] == true,
            onToggleExpand = { expandedSections[AiImportSectionKey.TEACHING_DAYS] = !(expandedSections[AiImportSectionKey.TEACHING_DAYS] ?: false) },
            sectionAllSelected = payload.regularTeachingDays.isNotEmpty() && payload.regularTeachingDays.indices.all { ImportEntryRef(AiImportSectionKey.TEACHING_DAYS, it) in validSelected },
            onToggleSelectSection = { toggleSectionSelection(AiImportSectionKey.TEACHING_DAYS) },
            onChangeSectionCategory = { bulkCategoryTarget = BulkCategoryTarget.Section(AiImportSectionKey.TEACHING_DAYS, "Teaching Days") },
            onAdd = { editTarget = ActiveImportEditTarget.TeachingDay(null) },
            onRemoveDupes = { onPayloadChange(CollegeImportParser.removeSectionDuplicates(payload, dupReport, AiImportSectionKey.TEACHING_DAYS)) },
            onClearSection = { confirmClearSection = AiImportSectionKey.TEACHING_DAYS to "Teaching Days" }
        ) {
            payload.regularTeachingDays.forEachIndexed { idx, day ->
                val isHol = day.type?.equals("HOLIDAY", ignoreCase = true) == true
                val ref = ImportEntryRef(AiImportSectionKey.TEACHING_DAYS, idx)
                ImportItemRow(
                    title = "${day.date ?: "?"} · ${day.title?.takeIf { it.isNotBlank() } ?: if (isHol) "Holiday" else "Regular teaching"}",
                    subtitle = if (isHol) "HOLIDAY" else "REGULAR TEACHING",
                    categoryBadge = if (isHol) EventCategory.HOLIDAY.label else EventCategory.WORKING_DAY.label,
                    isDuplicate = idx in dupReport.teachingDayDupIndices,
                    selected = ref in validSelected,
                    onToggleSelect = { toggleRef(ref) },
                    onEdit = { editTarget = ActiveImportEditTarget.TeachingDay(idx) },
                    onDelete = { onPayloadChange(payload.copy(regularTeachingDays = payload.regularTeachingDays.toMutableList().apply { removeAt(idx) })) }
                )
            }
        }

        // 8. Custom / Study / Routine / Media Items
        ImportSectionBlock(
            sectionKey = AiImportSectionKey.ITEMS,
            title = "Study, Routine & Custom Items",
            count = payload.items.size,
            dupCount = dupReport.itemDupIndices.size,
            expanded = expandedSections[AiImportSectionKey.ITEMS] == true,
            onToggleExpand = { expandedSections[AiImportSectionKey.ITEMS] = !(expandedSections[AiImportSectionKey.ITEMS] ?: false) },
            sectionAllSelected = payload.items.isNotEmpty() && payload.items.indices.all { ImportEntryRef(AiImportSectionKey.ITEMS, it) in validSelected },
            onToggleSelectSection = { toggleSectionSelection(AiImportSectionKey.ITEMS) },
            onChangeSectionCategory = { bulkCategoryTarget = BulkCategoryTarget.Section(AiImportSectionKey.ITEMS, "Custom Items") },
            onAdd = { editTarget = ActiveImportEditTarget.CustomItem(null) },
            onRemoveDupes = { onPayloadChange(CollegeImportParser.removeSectionDuplicates(payload, dupReport, AiImportSectionKey.ITEMS)) },
            onClearSection = { confirmClearSection = AiImportSectionKey.ITEMS to "Custom Items" }
        ) {
            payload.items.forEachIndexed { idx, item ->
                val whenText = item.date?.takeIf { it.isNotBlank() }
                    ?: item.weekdays.orEmpty().joinToString(", ") { it.take(3) }.ifBlank { "No date/weekdays" }
                val timeText = listOfNotNull(item.startTime?.takeIf { it.isNotBlank() }, item.endTime?.takeIf { it.isNotBlank() }).joinToString("–")
                val resolvedBadge = CollegeImportParser.resolveMainCategory(item.category)?.let { m ->
                    CollegeImportParser.resolveSubCategory(m, item.subCategory, item.name.orEmpty(), item.subjectName).label
                } ?: item.subCategory?.takeIf { it.isNotBlank() } ?: item.category
                val ref = ImportEntryRef(AiImportSectionKey.ITEMS, idx)
                ImportItemRow(
                    title = item.name?.takeIf { it.isNotBlank() } ?: "(Unnamed item)",
                    subtitle = listOfNotNull(
                        listOfNotNull(item.category, item.subCategory).joinToString(" / ").takeIf { it.isNotBlank() },
                        whenText,
                        timeText.takeIf { it.isNotBlank() },
                        item.location?.takeIf { it.isNotBlank() }
                    ).joinToString(" • "),
                    categoryBadge = resolvedBadge,
                    isDuplicate = idx in dupReport.itemDupIndices,
                    selected = ref in validSelected,
                    onToggleSelect = { toggleRef(ref) },
                    onEdit = { editTarget = ActiveImportEditTarget.CustomItem(idx) },
                    onDelete = { onPayloadChange(payload.copy(items = payload.items.toMutableList().apply { removeAt(idx) })) }
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        Button(
            onClick = onConfirmImport,
            enabled = preview.isValidToImport,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("ai_import_confirm_btn"),
            shape = RoundedCornerShape(14.dp)
        ) {
            Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (dupReport.totalDuplicateCount > 0) {
                    "Confirm & Import (skips ${dupReport.totalDuplicateCount} dup)"
                } else {
                    "Confirm & Save to Semester"
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }

    // Confirmation dialogs
    confirmClearSection?.let { (secKey, secTitle) ->
        AlertDialog(
            onDismissRequest = { confirmClearSection = null },
            title = { Text("Remove all $secTitle?") },
            text = { Text("This clears the entire $secTitle section from this import preview. Nothing saved in Luma yet is affected.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = ext.danger),
                    onClick = {
                        val updated = when (secKey) {
                            AiImportSectionKey.SUBJECTS -> payload.copy(subjects = emptyList())
                            AiImportSectionKey.LECTURES -> payload.copy(timetable = emptyList())
                            AiImportSectionKey.HOLIDAYS -> payload.copy(holidays = emptyList())
                            AiImportSectionKey.EXAMS -> payload.copy(examinations = emptyList())
                            AiImportSectionKey.ASSIGNMENTS -> payload.copy(assignments = emptyList())
                            AiImportSectionKey.ACADEMIC_EVENTS -> payload.copy(academicEvents = emptyList())
                            AiImportSectionKey.TEACHING_DAYS -> payload.copy(regularTeachingDays = emptyList())
                            AiImportSectionKey.ITEMS -> payload.copy(items = emptyList())
                            else -> payload
                        }
                        onPayloadChange(updated)
                        confirmClearSection = null
                    }
                ) { Text("Clear Section") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearSection = null }) { Text("Cancel") }
            }
        )
    }

    // Bulk category picker dialog (selected entries / single section / whole import)
    bulkCategoryTarget?.let { target ->
        val (title, subtitle) = when (target) {
            BulkCategoryTarget.Selected ->
                "Change Category (${validSelected.size} selected)" to "Updates every selected entry. Lectures or day labels move into Custom Items if given another category."
            BulkCategoryTarget.WholeImport ->
                "Change Whole Import Category" to "Changes the category of every holiday, exam, assignment, event, teaching day, and custom item in this preview."
            is BulkCategoryTarget.Section ->
                "Change ${target.label} Category" to "Applies this category to every entry inside ${target.label}."
        }
        EventCategoryPickerDialog(
            title = title,
            subtitle = subtitle,
            currentCategory = null,
            onDismiss = { bulkCategoryTarget = null },
            onSelect = { chosen ->
                val updated = when (target) {
                    BulkCategoryTarget.Selected -> CollegeImportParser.changeCategoryForSelected(payload, validSelected, chosen)
                    BulkCategoryTarget.WholeImport -> CollegeImportParser.changeCategoryForAllEvents(payload, chosen)
                    is BulkCategoryTarget.Section -> CollegeImportParser.changeCategoryForSection(payload, target.sectionKey, chosen)
                }
                onPayloadChange(updated)
                if (target == BulkCategoryTarget.Selected || target is BulkCategoryTarget.Section) {
                    selectedRefs = emptySet()
                }
                bulkCategoryTarget = null
            }
        )
    }

    if (showBulkEditDialog && validSelected.isNotEmpty()) {
        BulkEditEntriesDialog(
            title = "Update ${validSelected.size} Selected Entries",
            itemCount = validSelected.size,
            subjectQuickPicks = subjectQuickPicks,
            onDismiss = { showBulkEditDialog = false },
            onApply = { spec ->
                onPayloadChange(
                    CollegeImportParser.updateSelected(
                        payload = payload,
                        selected = validSelected,
                        newCategory = spec.category,
                        newDateIso = spec.dateIso,
                        shiftDays = spec.shiftDays,
                        newStartTime = spec.startTime,
                        newEndTime = spec.endTime,
                        newLocation = spec.location,
                        newSubjectName = spec.subjectName,
                        newNotes = spec.notes
                    )
                )
                selectedRefs = emptySet()
                showBulkEditDialog = false
            }
        )
    }

    if (showConfirmDeleteSelected && validSelected.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showConfirmDeleteSelected = false },
            title = { Text("Delete ${validSelected.size} selected entr${if (validSelected.size == 1) "y" else "ies"}?") },
            text = { Text("This removes the selected items from this import preview. Nothing already saved in Luma is affected.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = ext.danger),
                    onClick = {
                        onPayloadChange(CollegeImportParser.deleteSelected(payload, validSelected))
                        selectedRefs = emptySet()
                        showConfirmDeleteSelected = false
                    }
                ) { Text("Delete Selected") }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmDeleteSelected = false }) { Text("Cancel") }
            }
        )
    }

    if (confirmDiscardAll) {
        AlertDialog(
            onDismissRequest = { confirmDiscardAll = false },
            title = { Text("Discard whole import?") },
            text = { Text("This clears the pasted text and every item in the current import preview.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = ext.danger),
                    onClick = {
                        confirmDiscardAll = false
                        selectedRefs = emptySet()
                        onDiscardWholeImport()
                    }
                ) { Text("Discard All") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscardAll = false }) { Text("Cancel") }
            }
        )
    }

    // Detailed Editor Dialogs
    when (val target = editTarget) {
        null -> Unit
        ActiveImportEditTarget.SemesterMeta -> SemesterMetaEditDialog(
            initial = payload.semester,
            onDismiss = { editTarget = null },
            onSave = { updatedMeta ->
                onPayloadChange(payload.copy(semester = updatedMeta))
                editTarget = null
            }
        )
        is ActiveImportEditTarget.Subject -> SubjectImportEditDialog(
            initial = target.index?.let { payload.subjects.getOrNull(it) },
            onDismiss = { editTarget = null },
            onSave = { item ->
                val list = payload.subjects.toMutableList()
                if (target.index != null && target.index in list.indices) list[target.index] = item else list.add(item)
                onPayloadChange(payload.copy(subjects = list))
                editTarget = null
            }
        )
        is ActiveImportEditTarget.Lecture -> LectureImportEditDialog(
            initial = target.index?.let { payload.timetable.getOrNull(it) },
            subjectQuickPicks = subjectQuickPicks,
            defaultLectureNum = payload.timetable.size + 1,
            onDismiss = { editTarget = null },
            onSave = { item ->
                val list = payload.timetable.toMutableList()
                if (target.index != null && target.index in list.indices) list[target.index] = item else list.add(item)
                onPayloadChange(payload.copy(timetable = list))
                editTarget = null
            }
        )
        is ActiveImportEditTarget.Academic -> {
            val currentList = when (target.sectionKey) {
                AiImportSectionKey.HOLIDAYS -> payload.holidays
                AiImportSectionKey.EXAMS -> payload.examinations
                AiImportSectionKey.ASSIGNMENTS -> payload.assignments
                else -> payload.academicEvents
            }
            AcademicItemEditDialog(
                dialogTitle = if (target.index == null) "Add ${target.label}" else "Edit ${target.label}",
                initial = target.index?.let { currentList.getOrNull(it) },
                subjectQuickPicks = subjectQuickPicks,
                onDismiss = { editTarget = null },
                onSave = { item ->
                    val list = currentList.toMutableList()
                    if (target.index != null && target.index in list.indices) list[target.index] = item else list.add(item)
                    val updated = when (target.sectionKey) {
                        AiImportSectionKey.HOLIDAYS -> payload.copy(holidays = list)
                        AiImportSectionKey.EXAMS -> payload.copy(examinations = list)
                        AiImportSectionKey.ASSIGNMENTS -> payload.copy(assignments = list)
                        else -> payload.copy(academicEvents = list)
                    }
                    onPayloadChange(updated)
                    editTarget = null
                }
            )
        }
        is ActiveImportEditTarget.TeachingDay -> TeachingDayEditDialog(
            initial = target.index?.let { payload.regularTeachingDays.getOrNull(it) },
            onDismiss = { editTarget = null },
            onSave = { item ->
                val list = payload.regularTeachingDays.toMutableList()
                if (target.index != null && target.index in list.indices) list[target.index] = item else list.add(item)
                onPayloadChange(payload.copy(regularTeachingDays = list))
                editTarget = null
            }
        )
        is ActiveImportEditTarget.CustomItem -> CustomItemEditDialog(
            initial = target.index?.let { payload.items.getOrNull(it) },
            subjectQuickPicks = subjectQuickPicks,
            onDismiss = { editTarget = null },
            onSave = { item ->
                val list = payload.items.toMutableList()
                if (target.index != null && target.index in list.indices) list[target.index] = item else list.add(item)
                onPayloadChange(payload.copy(items = list))
                editTarget = null
            }
        )
    }
}

@Composable
private fun FilledDuplicateButton(
    count: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalLumaColors.current
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(
            containerColor = ext.warning.copy(alpha = 0.20f),
            contentColor = ext.warning
        ),
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        modifier = modifier
    ) {
        Icon(Icons.Rounded.FilterListOff, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(5.dp))
        Text("Remove $count Duplicate${if (count == 1) "" else "s"}", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun AcademicSectionBlock(
    sectionKey: String,
    title: String,
    singularLabel: String,
    defaultCategory: EventCategory,
    list: List<ImportedAcademicItem>,
    dupIndices: Set<Int>,
    selectedRefs: Set<ImportEntryRef>,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onToggleSelectSection: () -> Unit,
    onToggleSelectRef: (ImportEntryRef) -> Unit,
    onChangeSectionCategory: () -> Unit,
    onAdd: () -> Unit,
    onEdit: (Int) -> Unit,
    onDelete: (Int) -> Unit,
    onRemoveDupes: () -> Unit,
    onClearSection: () -> Unit
) {
    val allSecSelected = list.isNotEmpty() && list.indices.all { ImportEntryRef(sectionKey, it) in selectedRefs }
    ImportSectionBlock(
        sectionKey = sectionKey,
        title = title,
        count = list.size,
        dupCount = dupIndices.size,
        expanded = expanded,
        onToggleExpand = onToggleExpand,
        sectionAllSelected = allSecSelected,
        onToggleSelectSection = onToggleSelectSection,
        onChangeSectionCategory = onChangeSectionCategory,
        onAdd = onAdd,
        onRemoveDupes = onRemoveDupes,
        onClearSection = onClearSection
    ) {
        list.forEachIndexed { idx, item ->
            val timeRange = listOfNotNull(item.startTime?.takeIf { it.isNotBlank() }, item.endTime?.takeIf { it.isNotBlank() }).joinToString("–")
            val resolvedCat = CollegeImportParser.resolveEventCategoryForAcademic(item.category, defaultCategory)
            val ref = ImportEntryRef(sectionKey, idx)
            ImportItemRow(
                title = item.title?.takeIf { it.isNotBlank() } ?: "(Untitled $singularLabel)",
                subtitle = listOfNotNull(
                    item.date?.takeIf { it.isNotBlank() } ?: "No date",
                    timeRange.takeIf { it.isNotBlank() },
                    item.subjectName?.takeIf { it.isNotBlank() },
                    item.location?.takeIf { it.isNotBlank() }
                ).joinToString(" • "),
                categoryBadge = resolvedCat.label,
                isDuplicate = idx in dupIndices,
                selected = ref in selectedRefs,
                onToggleSelect = { onToggleSelectRef(ref) },
                onEdit = { onEdit(idx) },
                onDelete = { onDelete(idx) }
            )
        }
    }
}

@Composable
private fun ImportSectionBlock(
    sectionKey: String,
    title: String,
    count: Int,
    dupCount: Int,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    sectionAllSelected: Boolean = false,
    onToggleSelectSection: (() -> Unit)? = null,
    onChangeSectionCategory: (() -> Unit)? = null,
    onAdd: () -> Unit,
    onRemoveDupes: () -> Unit,
    onClearSection: () -> Unit,
    content: @Composable () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        ImportSectionHeader(
            title = title,
            count = count,
            dupCount = dupCount,
            expanded = expanded,
            onToggleExpand = onToggleExpand,
            sectionAllSelected = sectionAllSelected,
            onToggleSelectSection = if (count > 0) onToggleSelectSection else null,
            onChangeSectionCategory = if (count > 0) onChangeSectionCategory else null,
            onAdd = onAdd,
            onRemoveDupes = if (dupCount > 0) onRemoveDupes else null,
            onClearSection = if (count > 0) onClearSection else null
        )
        AnimatedVisibility(visible = expanded && count > 0) {
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(bottom = 8.dp)
            ) {
                content()
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ImportSectionHeader(
    title: String,
    count: Int,
    dupCount: Int,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    sectionAllSelected: Boolean = false,
    onToggleSelectSection: (() -> Unit)? = null,
    onChangeSectionCategory: (() -> Unit)? = null,
    onAdd: (() -> Unit)?,
    onRemoveDupes: (() -> Unit)?,
    onClearSection: (() -> Unit)?
) {
    val ext = LocalLumaColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onToggleExpand() }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "$title ($count)",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (dupCount > 0) {
                Text(
                    text = "$dupCount dup",
                    color = ext.warning,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    modifier = Modifier
                        .background(ext.warning.copy(alpha = 0.16f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
        if (onAdd != null || onRemoveDupes != null || onClearSection != null || onToggleSelectSection != null || onChangeSectionCategory != null) {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, bottom = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (onToggleSelectSection != null) {
                    TextButton(
                        onClick = onToggleSelectSection,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.heightIn(min = 32.dp)
                    ) {
                        Icon(
                            if (sectionAllSelected) Icons.Rounded.Deselect else Icons.Rounded.SelectAll,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(3.dp))
                        Text(if (sectionAllSelected) "None" else "Select All", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
                if (onChangeSectionCategory != null) {
                    TextButton(
                        onClick = onChangeSectionCategory,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.heightIn(min = 32.dp)
                    ) {
                        Icon(Icons.Rounded.Category, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("Category", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
                if (onAdd != null) {
                    TextButton(
                        onClick = onAdd,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.heightIn(min = 32.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("Add", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
                if (onRemoveDupes != null) {
                    TextButton(
                        onClick = onRemoveDupes,
                        colors = ButtonDefaults.textButtonColors(contentColor = ext.warning),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.heightIn(min = 32.dp)
                    ) {
                        Icon(Icons.Rounded.FilterListOff, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("Remove Dupes", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
                if (onClearSection != null) {
                    TextButton(
                        onClick = onClearSection,
                        colors = ButtonDefaults.textButtonColors(contentColor = ext.danger),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.heightIn(min = 32.dp)
                    ) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("Clear Section", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ImportItemRow(
    title: String,
    subtitle: String,
    categoryBadge: String? = null,
    isDuplicate: Boolean,
    selected: Boolean = false,
    onToggleSelect: (() -> Unit)? = null,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val ext = LocalLumaColors.current
    val bgColor = when {
        selected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
        isDuplicate -> ext.warning.copy(alpha = 0.10f)
        else -> ext.cardSoftBg
    }
    val borderColor = when {
        selected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
        isDuplicate -> ext.warning.copy(alpha = 0.55f)
        else -> androidx.compose.ui.graphics.Color.Transparent
    }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = bgColor,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = if (selected || isDuplicate) 1.dp else 0.dp,
                color = borderColor,
                shape = RoundedCornerShape(10.dp)
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (onToggleSelect != null) {
                    Checkbox(
                        checked = selected,
                        onCheckedChange = { onToggleSelect() },
                        modifier = Modifier.size(32.dp)
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!categoryBadge.isNullOrBlank()) {
                            Text(
                                text = categoryBadge.uppercase(),
                                color = MaterialTheme.colorScheme.primary,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                modifier = Modifier
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f), RoundedCornerShape(4.dp))
                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                        if (isDuplicate) {
                            Text(
                                text = "DUP",
                                color = ext.warning,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Black,
                                maxLines = 1,
                                modifier = Modifier
                                    .background(ext.warning.copy(alpha = 0.22f), RoundedCornerShape(4.dp))
                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                TextButton(
                    onClick = onEdit,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier.heightIn(min = 34.dp)
                ) {
                    Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Edit", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
                Spacer(Modifier.width(4.dp))
                TextButton(
                    onClick = onDelete,
                    colors = ButtonDefaults.textButtonColors(contentColor = ext.danger),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier.heightIn(min = 34.dp)
                ) {
                    Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Delete", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
    }
}

// ──────────────── Shared Bulk Category & Edit Dialogs ────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EventCategoryPickerDialog(
    title: String,
    subtitle: String? = null,
    currentCategory: EventCategory? = null,
    onDismiss: () -> Unit,
    onSelect: (EventCategory) -> Unit
) {
    var chosen by remember { mutableStateOf(currentCategory) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (!subtitle.isNullOrBlank()) {
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                MainCategory.entries.forEach { main ->
                    val cats = EventCategory.inMain(main)
                    if (cats.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(main.label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                cats.forEach { cat ->
                                    FilterChip(
                                        selected = chosen == cat,
                                        onClick = { chosen = cat },
                                        label = { Text(cat.label, fontSize = 11.sp, maxLines = 1) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = chosen != null,
                onClick = { chosen?.let(onSelect) }
            ) { Text("Apply Category") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BulkEditEntriesDialog(
    title: String,
    itemCount: Int,
    subjectQuickPicks: List<String>,
    onDismiss: () -> Unit,
    onApply: (BulkEntryEditSpec) -> Unit
) {
    var chosenCategory by remember { mutableStateOf<EventCategory?>(null) }
    var dateIso by remember { mutableStateOf("") }
    var shiftText by remember { mutableStateOf("") }
    var startTime by remember { mutableStateOf("") }
    var endTime by remember { mutableStateOf("") }
    var location by remember { mutableStateOf("") }
    var subjectName by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Leave any field blank to keep the existing value on each of the $itemCount selected entries.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text("Category (optional)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FilterChip(
                        selected = chosenCategory == null,
                        onClick = { chosenCategory = null },
                        label = { Text("Keep", fontSize = 11.sp) }
                    )
                    CollegeImportParser.selectableEventCategories().forEach { cat ->
                        FilterChip(
                            selected = chosenCategory == cat,
                            onClick = { chosenCategory = cat },
                            label = { Text(cat.label, fontSize = 11.sp, maxLines = 1) }
                        )
                    }
                }
                OutlinedTextField(
                    value = dateIso,
                    onValueChange = { dateIso = it },
                    label = { Text("Set Exact Date (YYYY-MM-DD)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Or Shift Dates by Days", style = MaterialTheme.typography.labelMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(-7, -1, 1, 7).forEach { delta ->
                        val label = if (delta > 0) "+${delta}d" else "${delta}d"
                        FilterChip(
                            selected = shiftText == delta.toString(),
                            onClick = { shiftText = if (shiftText == delta.toString()) "" else delta.toString() },
                            label = { Text(label, fontSize = 11.sp) }
                        )
                    }
                }
                OutlinedTextField(
                    value = shiftText,
                    onValueChange = { shiftText = it.filter { ch -> ch.isDigit() || ch == '-' } },
                    label = { Text("Custom Day Shift (e.g. 3 or -2)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = startTime, onValueChange = { startTime = it }, label = { Text("Start (AM/PM)") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = endTime, onValueChange = { endTime = it }, label = { Text("End (AM/PM)") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(value = location, onValueChange = { location = it }, label = { Text("Location / Room") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = subjectName, onValueChange = { subjectName = it }, label = { Text("Subject (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (subjectQuickPicks.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        subjectQuickPicks.take(6).forEach { pick ->
                            FilterChip(
                                selected = subjectName.equals(pick, ignoreCase = true),
                                onClick = { subjectName = pick },
                                label = { Text(pick.take(18), fontSize = 10.sp) }
                            )
                        }
                    }
                }
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Notes / Description") }, maxLines = 2, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onApply(
                        BulkEntryEditSpec(
                            category = chosenCategory,
                            dateIso = dateIso.trim().ifBlank { null },
                            shiftDays = shiftText.toIntOrNull() ?: 0,
                            startTime = startTime.trim().ifBlank { null },
                            endTime = endTime.trim().ifBlank { null },
                            location = location.trim().ifBlank { null },
                            subjectName = subjectName.trim().ifBlank { null },
                            notes = notes.trim().ifBlank { null }
                        )
                    )
                }
            ) { Text("Apply Updates") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

// ──────────────── Detailed Editor Dialogs ────────────────

@Composable
private fun SemesterMetaEditDialog(
    initial: ImportedSemesterMeta?,
    onDismiss: () -> Unit,
    onSave: (ImportedSemesterMeta) -> Unit
) {
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var number by remember { mutableStateOf(initial?.semesterNumber?.toString().orEmpty()) }
    var startDate by remember { mutableStateOf(initial?.startDate.orEmpty()) }
    var endDate by remember { mutableStateOf(initial?.endDate.orEmpty()) }
    var threshold by remember { mutableStateOf((initial?.attendanceThresholdPercent ?: 75).toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Semester Details") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Semester Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = number, onValueChange = { number = it.filter(Char::isDigit) }, label = { Text("Semester Number") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = startDate, onValueChange = { startDate = it }, label = { Text("Start Date (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = endDate, onValueChange = { endDate = it }, label = { Text("End Date (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = threshold, onValueChange = { threshold = it.filter(Char::isDigit) }, label = { Text("Attendance Threshold %") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(
                    ImportedSemesterMeta(
                        name = name.trim().ifBlank { null },
                        semesterNumber = number.toIntOrNull(),
                        startDate = startDate.trim().ifBlank { null },
                        endDate = endDate.trim().ifBlank { null },
                        attendanceThresholdPercent = threshold.toIntOrNull()?.coerceIn(1, 100)
                    )
                )
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun SubjectImportEditDialog(
    initial: ImportedSubject?,
    onDismiss: () -> Unit,
    onSave: (ImportedSubject) -> Unit
) {
    var code by remember { mutableStateOf(initial?.code.orEmpty()) }
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var teacher by remember { mutableStateOf(initial?.teacher.orEmpty()) }
    var room by remember { mutableStateOf(initial?.room.orEmpty()) }
    var building by remember { mutableStateOf(initial?.building.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add Subject" else "Edit Subject") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Subject Name *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Subject Code") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = teacher, onValueChange = { teacher = it }, label = { Text("Teacher / Faculty") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = room, onValueChange = { room = it }, label = { Text("Default Room") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = building, onValueChange = { building = it }, label = { Text("Building") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank(),
                onClick = {
                    onSave(
                        ImportedSubject(
                            id = initial?.id ?: code.trim().ifBlank { null },
                            code = code.trim().ifBlank { null },
                            name = name.trim(),
                            teacher = teacher.trim().ifBlank { null },
                            room = room.trim().ifBlank { null },
                            building = building.trim().ifBlank { null }
                        )
                    )
                }
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LectureImportEditDialog(
    initial: ImportedLecture?,
    subjectQuickPicks: List<String>,
    defaultLectureNum: Int,
    onDismiss: () -> Unit,
    onSave: (ImportedLecture) -> Unit
) {
    var weekday by remember { mutableStateOf(initial?.weekday ?: "Monday") }
    var lectureNum by remember { mutableStateOf((initial?.lectureNumber ?: defaultLectureNum).toString()) }
    var subjectName by remember { mutableStateOf(initial?.subjectName.orEmpty()) }
    var startTime by remember { mutableStateOf(initial?.startTime ?: "9:00 AM") }
    var endTime by remember { mutableStateOf(initial?.endTime ?: "10:00 AM") }
    var room by remember { mutableStateOf(initial?.room.orEmpty()) }
    var building by remember { mutableStateOf(initial?.building.orEmpty()) }
    var teacher by remember { mutableStateOf(initial?.teacher.orEmpty()) }
    var notes by remember { mutableStateOf(initial?.notes.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add Lecture" else "Edit Lecture") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Weekday", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    WEEKDAY_OPTIONS.forEach { d ->
                        FilterChip(
                            selected = weekday.equals(d, ignoreCase = true) || weekday.startsWith(d.take(3), ignoreCase = true),
                            onClick = { weekday = d },
                            label = { Text(d.take(3), fontSize = 11.sp) }
                        )
                    }
                }
                OutlinedTextField(value = subjectName, onValueChange = { subjectName = it }, label = { Text("Subject Name *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (subjectQuickPicks.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        subjectQuickPicks.take(8).forEach { pick ->
                            FilterChip(
                                selected = subjectName.equals(pick, ignoreCase = true),
                                onClick = { subjectName = pick },
                                label = { Text(pick.take(18), fontSize = 10.sp) }
                            )
                        }
                    }
                }
                OutlinedTextField(value = lectureNum, onValueChange = { lectureNum = it.filter(Char::isDigit) }, label = { Text("Lecture Number") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = startTime, onValueChange = { startTime = it }, label = { Text("Start (AM/PM)") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = endTime, onValueChange = { endTime = it }, label = { Text("End (AM/PM)") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = room, onValueChange = { room = it }, label = { Text("Room") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = building, onValueChange = { building = it }, label = { Text("Building") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(value = teacher, onValueChange = { teacher = it }, label = { Text("Teacher") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Notes") }, maxLines = 2, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                enabled = subjectName.isNotBlank(),
                onClick = {
                    onSave(
                        ImportedLecture(
                            weekday = weekday,
                            lectureNumber = lectureNum.toIntOrNull(),
                            subjectId = if (subjectName.equals(initial?.subjectName, ignoreCase = true)) initial?.subjectId else null,
                            subjectName = subjectName.trim(),
                            startTime = startTime.trim().ifBlank { null },
                            endTime = endTime.trim().ifBlank { null },
                            room = room.trim().ifBlank { null },
                            building = building.trim().ifBlank { null },
                            teacher = teacher.trim().ifBlank { null },
                            notes = notes.trim().ifBlank { null }
                        )
                    )
                }
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AcademicItemEditDialog(
    dialogTitle: String,
    initial: ImportedAcademicItem?,
    subjectQuickPicks: List<String>,
    onDismiss: () -> Unit,
    onSave: (ImportedAcademicItem) -> Unit
) {
    var title by remember { mutableStateOf(initial?.title.orEmpty()) }
    var date by remember { mutableStateOf(initial?.date.orEmpty()) }
    var startTime by remember { mutableStateOf(initial?.startTime.orEmpty()) }
    var endTime by remember { mutableStateOf(initial?.endTime.orEmpty()) }
    var location by remember { mutableStateOf(initial?.location.orEmpty()) }
    var subjectName by remember { mutableStateOf(initial?.subjectName.orEmpty()) }
    var notes by remember { mutableStateOf(initial?.notes.orEmpty()) }
    var categoryOverride by remember { mutableStateOf(initial?.category.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(dialogTitle) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Category Override", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilterChip(
                        selected = categoryOverride.isBlank(),
                        onClick = { categoryOverride = "" },
                        label = { Text("Default", fontSize = 10.sp) }
                    )
                    CollegeImportParser.selectableEventCategories().forEach { cat ->
                        FilterChip(
                            selected = categoryOverride.equals(cat.name, ignoreCase = true),
                            onClick = { categoryOverride = cat.name },
                            label = { Text(cat.label, fontSize = 10.sp, maxLines = 1) }
                        )
                    }
                }
                OutlinedTextField(value = date, onValueChange = { date = it }, label = { Text("Date (YYYY-MM-DD) *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = startTime, onValueChange = { startTime = it }, label = { Text("Start (AM/PM)") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = endTime, onValueChange = { endTime = it }, label = { Text("End (AM/PM)") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(value = location, onValueChange = { location = it }, label = { Text("Location / Hall") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = subjectName, onValueChange = { subjectName = it }, label = { Text("Subject (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (subjectQuickPicks.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        subjectQuickPicks.take(6).forEach { pick ->
                            FilterChip(
                                selected = subjectName.equals(pick, ignoreCase = true),
                                onClick = { subjectName = pick },
                                label = { Text(pick.take(18), fontSize = 10.sp) }
                            )
                        }
                    }
                }
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Notes") }, maxLines = 2, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                enabled = title.isNotBlank() && date.isNotBlank(),
                onClick = {
                    onSave(
                        ImportedAcademicItem(
                            title = title.trim(),
                            date = date.trim(),
                            startTime = startTime.trim().ifBlank { null },
                            endTime = endTime.trim().ifBlank { null },
                            location = location.trim().ifBlank { null },
                            subjectName = subjectName.trim().ifBlank { null },
                            notes = notes.trim().ifBlank { null },
                            category = categoryOverride.trim().ifBlank { null }
                        )
                    )
                }
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun TeachingDayEditDialog(
    initial: ImportedDayLabel?,
    onDismiss: () -> Unit,
    onSave: (ImportedDayLabel) -> Unit
) {
    var date by remember { mutableStateOf(initial?.date.orEmpty()) }
    var isHoliday by remember { mutableStateOf(initial?.type?.equals("HOLIDAY", ignoreCase = true) == true) }
    var title by remember { mutableStateOf(initial?.title.orEmpty()) }
    var notes by remember { mutableStateOf(initial?.notes.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add Day Label" else "Edit Day Label") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = date, onValueChange = { date = it }, label = { Text("Date (YYYY-MM-DD) *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !isHoliday, onClick = { isHoliday = false }, label = { Text("Regular Teaching") })
                    FilterChip(selected = isHoliday, onClick = { isHoliday = true }, label = { Text("Holiday") })
                }
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Label Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Notes") }, maxLines = 2, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                enabled = date.isNotBlank(),
                onClick = {
                    onSave(
                        ImportedDayLabel(
                            date = date.trim(),
                            type = if (isHoliday) "HOLIDAY" else "REGULAR_TEACHING",
                            title = title.trim().ifBlank { null },
                            notes = notes.trim().ifBlank { null }
                        )
                    )
                }
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomItemEditDialog(
    initial: ImportedItem?,
    subjectQuickPicks: List<String>,
    onDismiss: () -> Unit,
    onSave: (ImportedItem) -> Unit
) {
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var category by remember { mutableStateOf(initial?.category?.takeIf { it.isNotBlank() } ?: "Task") }
    var subCategory by remember { mutableStateOf(initial?.subCategory.orEmpty()) }
    var date by remember { mutableStateOf(initial?.date.orEmpty()) }
    val selectedWeekdays = remember {
        mutableStateListOf<String>().apply {
            addAll(initial?.weekdays.orEmpty())
        }
    }
    var startTime by remember { mutableStateOf(initial?.startTime.orEmpty()) }
    var endTime by remember { mutableStateOf(initial?.endTime.orEmpty()) }
    var location by remember { mutableStateOf(initial?.location.orEmpty()) }
    var subjectName by remember { mutableStateOf(initial?.subjectName.orEmpty()) }
    var notes by remember { mutableStateOf(initial?.notes.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add Custom Item" else "Edit Custom Item") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Item Name *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Category", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ITEM_CATEGORIES.forEach { cat ->
                        FilterChip(
                            selected = category.equals(cat, ignoreCase = true),
                            onClick = {
                                category = cat
                                val resolvedMain = CollegeImportParser.resolveMainCategory(cat)
                                if (resolvedMain != null) {
                                    val validSubs = EventCategory.inMain(resolvedMain)
                                    if (validSubs.none { it.defaultLabel.equals(subCategory, ignoreCase = true) || it.label.equals(subCategory, ignoreCase = true) }) {
                                        subCategory = validSubs.firstOrNull()?.defaultLabel.orEmpty()
                                    }
                                }
                            },
                            label = { Text(cat, fontSize = 11.sp) }
                        )
                    }
                }
                val activeMain = CollegeImportParser.resolveMainCategory(category) ?: MainCategory.TASK
                Text("Sub-category", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    EventCategory.inMain(activeMain).forEach { ec ->
                        FilterChip(
                            selected = subCategory.equals(ec.defaultLabel, ignoreCase = true) || subCategory.equals(ec.label, ignoreCase = true) || subCategory.equals(ec.name, ignoreCase = true),
                            onClick = { subCategory = ec.defaultLabel },
                            label = { Text(ec.label, fontSize = 10.sp, maxLines = 1) }
                        )
                    }
                }
                OutlinedTextField(value = subCategory, onValueChange = { subCategory = it }, label = { Text("Sub-category (e.g. Study, Projects, Personal)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = date, onValueChange = { date = it }, label = { Text("One-off Date (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Or Repeat on Weekdays", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    WEEKDAY_OPTIONS.forEach { d ->
                        val active = selectedWeekdays.any { it.equals(d, ignoreCase = true) || it.startsWith(d.take(3), ignoreCase = true) }
                        FilterChip(
                            selected = active,
                            onClick = {
                                if (active) selectedWeekdays.removeAll { it.equals(d, ignoreCase = true) || it.startsWith(d.take(3), ignoreCase = true) }
                                else selectedWeekdays.add(d)
                            },
                            label = { Text(d.take(3), fontSize = 11.sp) }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = startTime, onValueChange = { startTime = it }, label = { Text("Start (AM/PM)") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = endTime, onValueChange = { endTime = it }, label = { Text("End (AM/PM)") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(value = location, onValueChange = { location = it }, label = { Text("Location") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = subjectName, onValueChange = { subjectName = it }, label = { Text("Subject (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (subjectQuickPicks.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        subjectQuickPicks.take(6).forEach { pick ->
                            FilterChip(
                                selected = subjectName.equals(pick, ignoreCase = true),
                                onClick = { subjectName = pick },
                                label = { Text(pick.take(18), fontSize = 10.sp) }
                            )
                        }
                    }
                }
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Notes") }, maxLines = 2, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank() && (date.isNotBlank() || selectedWeekdays.isNotEmpty()),
                onClick = {
                    onSave(
                        ImportedItem(
                            name = name.trim(),
                            category = category,
                            subCategory = subCategory.trim().ifBlank { null },
                            date = date.trim().ifBlank { null },
                            weekdays = if (date.isBlank() && selectedWeekdays.isNotEmpty()) selectedWeekdays.toList() else null,
                            startTime = startTime.trim().ifBlank { null },
                            endTime = endTime.trim().ifBlank { null },
                            location = location.trim().ifBlank { null },
                            subjectName = subjectName.trim().ifBlank { null },
                            notes = notes.trim().ifBlank { null }
                        )
                    )
                }
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

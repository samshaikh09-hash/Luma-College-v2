package io.github.impostor343.luma.ui.screens.college

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import io.github.impostor343.luma.share.IncomingSharePayload
import io.github.impostor343.luma.share.LumaShareHelper
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.background
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.impostor343.luma.data.db.CalendarEventEntity
import io.github.impostor343.luma.data.db.SemesterEntity
import io.github.impostor343.luma.data.db.SubjectEntity
import io.github.impostor343.luma.data.db.TimetableLectureEntity
import io.github.impostor343.luma.data.model.EventCategory
import io.github.impostor343.luma.domain.AiImportBatchRecord
import io.github.impostor343.luma.domain.AiImportPreset
import io.github.impostor343.luma.domain.AiImportSectionKey
import io.github.impostor343.luma.domain.CollegeImportParser
import io.github.impostor343.luma.domain.ImportValidationPreview
import io.github.impostor343.luma.domain.ImportedSemesterPayload
import io.github.impostor343.luma.ui.components.LumaCard
import io.github.impostor343.luma.ui.components.LumaFilterPill
import io.github.impostor343.luma.ui.theme.LocalLumaColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class SavedBatchItemKey(val kind: String, val id: String)

private sealed interface SavedBatchCategoryTarget {
    data class WholeBatch(val batchName: String, val eventIds: List<String>) : SavedBatchCategoryTarget
    data class SelectedEvents(val eventIds: List<String>) : SavedBatchCategoryTarget
}

/**
 * Offline College AI File Import Assistant (Section 8).
 * Generates a schema-v1 ChatGPT prompt, supports pasting JSON/CSV/tables or importing files via SAF,
 * validates & previews everything before saving without duplicating existing semester records.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiImportAssistantSection(
    semesters: List<SemesterEntity>,
    activeSemester: SemesterEntity?,
    existingSubjects: List<SubjectEntity>,
    existingLectures: List<TimetableLectureEntity>,
    existingEvents: List<CalendarEventEntity>,
    onConfirmImport: (ImportedSemesterPayload, SemesterEntity?) -> Unit,
    initialSharePayload: IncomingSharePayload? = null,
    onInitialShareConsumed: () -> Unit = {},
    initialPreset: AiImportPreset = AiImportPreset.EVERYTHING,
    importBatches: List<AiImportBatchRecord> = emptyList(),
    onDeleteImportSection: (String, String) -> Unit = { _, _ -> },
    onDeleteImportBatch: (String) -> Unit = {},
    onDeleteAllImports: () -> Unit = {},
    onRemoveExistingDuplicates: (String) -> Unit = {},
    onEditSavedSubject: (SubjectEntity) -> Unit = {},
    onDeleteSavedSubject: (String) -> Unit = {},
    onEditSavedLecture: (TimetableLectureEntity) -> Unit = {},
    onDeleteSavedLecture: (String) -> Unit = {},
    onOpenSavedEvent: (CalendarEventEntity) -> Unit = {},
    onDeleteSavedEvent: (String) -> Unit = {},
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
    onBatchDeleteSavedItems: (subjectIds: Collection<String>, lectureIds: Collection<String>, eventIds: Collection<String>) -> Unit = { _, _, _ -> }
) {
    val context = LocalContext.current
    val ext = LocalLumaColors.current

    var selectedTargetSemesterId by remember(activeSemester) {
        mutableStateOf(activeSemester?.id) // null = create new semester from imported JSON
    }
    var selectedPreset by remember(initialPreset) { mutableStateOf(initialPreset) }
    var generatedPrompt by remember { mutableStateOf<String?>(null) }
    var promptCopiedNotice by remember { mutableStateOf(false) }
    var rawInput by remember { mutableStateOf("") }
    var attachedFileUri by remember { mutableStateOf<Uri?>(null) }
    var attachedFileName by remember { mutableStateOf("") }
    var attachedFileMime by remember { mutableStateOf("") }
    var validationPreview by remember { mutableStateOf<ImportValidationPreview?>(null) }
    var validationError by remember { mutableStateOf<String?>(null) }
    var confirmDeleteSection by remember { mutableStateOf<Pair<AiImportBatchRecord, String>?>(null) }
    var confirmDeleteBatch by remember { mutableStateOf<AiImportBatchRecord?>(null) }
    var showConfirmDeleteAll by remember { mutableStateOf(false) }
    var confirmCleanDupesSemester by remember { mutableStateOf<SemesterEntity?>(null) }
    var expandedBatchId by remember { mutableStateOf<String?>(null) }
    var selectedSavedKeys by remember { mutableStateOf<Set<SavedBatchItemKey>>(emptySet()) }
    var savedCategoryTarget by remember { mutableStateOf<SavedBatchCategoryTarget?>(null) }
    var savedBulkEditEventIds by remember { mutableStateOf<List<String>?>(null) }
    var confirmBulkDeleteSaved by remember { mutableStateOf<Triple<List<String>, List<String>, List<String>>?>(null) }
    val batchDateFormatter = remember { SimpleDateFormat("MMM d, yyyy • h:mm a", Locale.getDefault()) }
    val subjectsById = remember(existingSubjects) { existingSubjects.associateBy { it.id } }
    val lecturesById = remember(existingLectures) { existingLectures.associateBy { it.id } }
    val eventsById = remember(existingEvents) { existingEvents.associateBy { it.id } }
    val subjectQuickPicks = remember(existingSubjects) { existingSubjects.map { it.name }.distinct().sorted() }

    LaunchedEffect(initialSharePayload?.nonce) {
        val share = initialSharePayload ?: return@LaunchedEffect
        if (share.text.isNotBlank()) {
            rawInput = share.text
            validationPreview = null
            validationError = null
        }
        share.fileUri?.let { rawUri ->
            runCatching { Uri.parse(rawUri) }.getOrNull()?.let { uri ->
                attachedFileUri = uri
                attachedFileName = share.fileName.ifBlank { LumaShareHelper.queryDisplayName(context, uri) }
                attachedFileMime = share.mimeType
            }
        }
        onInitialShareConsumed()
    }

    val selectedSemester = semesters.firstOrNull { it.id == selectedTargetSemesterId }
    val dupCleanupSemester = selectedSemester ?: activeSemester

    LaunchedEffect(existingSubjects, existingLectures, existingEvents) {
        val current = validationPreview ?: return@LaunchedEffect
        validationPreview = CollegeImportParser.validatePayload(
            payload = current.payload,
            existingSubjects = existingSubjects,
            existingLectures = existingLectures,
            existingEvents = existingEvents
        )
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            attachedFileUri = uri
            attachedFileName = LumaShareHelper.queryDisplayName(context, uri)
            attachedFileMime = runCatching { context.contentResolver.getType(uri) }.getOrNull().orEmpty()
            val text = LumaShareHelper.readSharedTextSafely(context, uri, attachedFileMime, attachedFileName)
            if (text.isNotBlank()) {
                rawInput = text
                validationPreview = null
                validationError = null
            } else {
                validationError = "Attached \"$attachedFileName\". Tap \"Share Prompt + File\" below to send it directly to ChatGPT/Gemini, then paste the JSON reply here."
            }
        }
    }

    val attachForAiPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val name = LumaShareHelper.queryDisplayName(context, uri)
            val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull().orEmpty()
            attachedFileUri = uri
            attachedFileName = name
            attachedFileMime = mime
            val prompt = CollegeImportParser.generateChatGptPrompt(selectedSemester?.name, selectedPreset)
            generatedPrompt = prompt
            LumaShareHelper.sharePromptWithOptionalFile(
                context = context,
                prompt = prompt,
                subject = "LUMA AI Import Prompt (${selectedPreset.label})",
                fileUri = uri,
                mimeType = mime,
                chooserTitle = "Share file + AI prompt"
            )
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Intro, Preset & Target Semester
        LumaCard {
            Text(
                text = "Universal AI Import Assistant",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Import anything — college timetables, study schedules, revision plans, daily routines, tasks, projects, movies, series, or custom plans. Works 100% offline with full edit, bulk category, and multi-select control before and after saving.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(12.dp))
            Text("What do you want to import?", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(6.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AiImportPreset.entries.forEach { preset ->
                    LumaFilterPill(
                        label = preset.label,
                        selected = selectedPreset == preset,
                        onClick = {
                            selectedPreset = preset
                            if (generatedPrompt != null) {
                                generatedPrompt = CollegeImportParser.generateChatGptPrompt(selectedSemester?.name, preset)
                            }
                            promptCopiedNotice = false
                        }
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = selectedPreset.subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(12.dp))
            val isNonCollegePreset = selectedPreset == AiImportPreset.STUDY_SCHEDULE ||
                selectedPreset == AiImportPreset.DAILY_ROUTINE ||
                selectedPreset == AiImportPreset.MEDIA_AND_CUSTOM
            Text(
                text = if (isNonCollegePreset) {
                    "Semester Link (optional — skip for personal/custom plans)"
                } else {
                    "Target Semester (optional for personal items)"
                },
                style = MaterialTheme.typography.labelLarge
            )
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    LumaFilterPill(
                        label = if (isNonCollegePreset) "Personal / No Semester" else "New / Personal",
                        selected = selectedTargetSemesterId == null,
                        onClick = { selectedTargetSemesterId = null }
                    )
                }
                items(semesters, key = { it.id }) { sem ->
                    LumaFilterPill(
                        label = sem.name,
                        selected = selectedTargetSemesterId == sem.id,
                        onClick = { selectedTargetSemesterId = sem.id }
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            Button(
                onClick = {
                    val prompt = CollegeImportParser.generateChatGptPrompt(selectedSemester?.name, selectedPreset)
                    generatedPrompt = prompt
                    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cb.setPrimaryClip(ClipData.newPlainText("Luma AI Import Prompt", prompt))
                    promptCopiedNotice = true
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("ai_import_generate_prompt"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Copy ${selectedPreset.label} AI Prompt")
            }
            Spacer(Modifier.height(8.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = {
                        val prompt = CollegeImportParser.generateChatGptPrompt(selectedSemester?.name, selectedPreset)
                        generatedPrompt = prompt
                        LumaShareHelper.sharePromptWithOptionalFile(
                            context = context,
                            prompt = prompt,
                            subject = "LUMA AI Import Prompt (${selectedPreset.label})",
                            fileUri = attachedFileUri,
                            mimeType = attachedFileMime.ifBlank { null },
                            chooserTitle = "Share AI import prompt"
                        )
                    },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (attachedFileUri != null) "Share + File" else "Share Prompt",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = { attachForAiPicker.launch(arrayOf("*/*")) },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Icon(Icons.Rounded.AttachFile, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "File → AI",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (attachedFileName.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Rounded.Description, contentDescription = null, modifier = Modifier.size(15.dp), tint = MaterialTheme.colorScheme.primary)
                    Text(
                        text = "Attached: $attachedFileName",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = {
                            attachedFileUri = null
                            attachedFileName = ""
                            attachedFileMime = ""
                        },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                    ) { Text("Clear") }
                }
            }

            if (promptCopiedNotice) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Prompt copied to clipboard. Paste it into ChatGPT along with your timetable/calendar files.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ext.success,
                    fontWeight = FontWeight.SemiBold
                )
            }

            if (generatedPrompt != null) {
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ext.cardSoftBg,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = generatedPrompt!!.take(520) + "\n… (full schema copied)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        }

        // Paste / Import File Card
        LumaCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Paste AI Output or Import File",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = {
                        filePicker.launch(arrayOf("application/json", "text/csv", "text/plain", "text/*"))
                    },
                    modifier = Modifier.testTag("ai_import_file_btn")
                ) {
                    Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Import File", maxLines = 1)
                }
            }

            OutlinedTextField(
                value = rawInput,
                onValueChange = {
                    rawInput = it
                    validationPreview = null
                    validationError = null
                },
                label = { Text("Paste JSON from ChatGPT, CSV, or table rows") },
                minLines = 5,
                maxLines = 10,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("ai_import_paste_box")
            )

            Spacer(Modifier.height(10.dp))
            Button(
                onClick = {
                    val result = CollegeImportParser.parseAndValidate(
                        rawInput = rawInput,
                        existingSubjects = existingSubjects,
                        existingLectures = existingLectures,
                        existingEvents = existingEvents
                    )
                    result.onSuccess { preview ->
                        validationPreview = preview
                        validationError = null
                    }.onFailure { err ->
                        validationPreview = null
                        validationError = err.message
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("ai_import_validate_btn"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Validate & Preview Import")
            }

            if (validationError != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = validationError!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = ext.danger
                )
            }
        }

        // Full interactive pre-import review, edit, dedup & deletion editor
        validationPreview?.let { preview ->
            AiImportReviewEditor(
                preview = preview,
                existingSubjectNames = existingSubjects.map { it.name },
                onPayloadChange = { updated ->
                    validationPreview = CollegeImportParser.validatePayload(
                        payload = updated,
                        existingSubjects = existingSubjects,
                        existingLectures = existingLectures,
                        existingEvents = existingEvents
                    )
                },
                onDiscardWholeImport = {
                    rawInput = ""
                    validationPreview = null
                    validationError = null
                },
                onConfirmImport = {
                    onConfirmImport(preview.payload, selectedSemester)
                    rawInput = ""
                    validationPreview = null
                }
            )
        }

        // Manage Saved AI Imports & Duplicate Cleanup
        if (importBatches.isNotEmpty() || dupCleanupSemester != null) {
            LumaCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Manage AI Imports & Duplicates",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (importBatches.isEmpty()) {
                                "Clean duplicate lectures or events saved in your semester."
                            } else {
                                "Delete a single section, an entire import batch, or all AI imports."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    dupCleanupSemester?.let { sem ->
                        OutlinedButton(
                            onClick = { confirmCleanDupesSemester = sem },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier.testTag("ai_import_clean_saved_dupes")
                        ) {
                            Icon(
                                Icons.Rounded.FilterListOff,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = ext.warning
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Clean Duplicates in ${sem.name}",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (importBatches.isNotEmpty()) {
                        OutlinedButton(
                            onClick = { showConfirmDeleteAll = true },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = ext.danger),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier.testTag("ai_import_delete_all_saved")
                        ) {
                            Icon(
                                Icons.Rounded.DeleteSweep,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Delete All AI Imports (${importBatches.size})",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                if (importBatches.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        importBatches.forEach { batch ->
                            val isExpanded = expandedBatchId == batch.id
                            val liveSubjects = batch.subjectIds.mapNotNull { subjectsById[it] }
                            val liveLectures = batch.lectureIds.mapNotNull { lecturesById[it] }
                            val liveEventSections = listOf(
                                AiImportSectionKey.HOLIDAYS to batch.holidayEventIds.mapNotNull { eventsById[it] },
                                AiImportSectionKey.EXAMS to batch.examEventIds.mapNotNull { eventsById[it] },
                                AiImportSectionKey.ASSIGNMENTS to batch.assignmentEventIds.mapNotNull { eventsById[it] },
                                AiImportSectionKey.ACADEMIC_EVENTS to batch.academicEventIds.mapNotNull { eventsById[it] },
                                AiImportSectionKey.TEACHING_DAYS to batch.teachingDayEventIds.mapNotNull { eventsById[it] },
                                AiImportSectionKey.ITEMS to batch.itemEventIds.mapNotNull { eventsById[it] }
                            ).filter { it.second.isNotEmpty() }
                            val liveCount = liveSubjects.size + liveLectures.size + liveEventSections.sumOf { it.second.size }

                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = ext.cardSoftBg,
                                border = BorderStroke(0.85.dp, ext.cardBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = batch.targetSemesterName.ifBlank { "Imported Semester" },
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = buildString {
                                                append(batchDateFormatter.format(Date(batch.timestampMillis)))
                                                append(" • $liveCount live / ${batch.totalCount()} imported")
                                                if (batch.createdSemesterId != null) {
                                                    append(" • Created new semester")
                                                }
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }

                                    val sections = batch.nonEmptySections()
                                    if (sections.isNotEmpty()) {
                                        Text(
                                            text = "Tap a section chip to delete that section:",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        FlowRow(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            sections.forEach { (sectionKey, count) ->
                                                InputChip(
                                                    selected = false,
                                                    onClick = { confirmDeleteSection = batch to sectionKey },
                                                    label = {
                                                        Text(
                                                            text = "${AiImportSectionKey.labelFor(sectionKey)} ($count)",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    },
                                                    trailingIcon = {
                                                        Icon(
                                                            Icons.Rounded.Close,
                                                            contentDescription = "Delete ${AiImportSectionKey.labelFor(sectionKey)}",
                                                            modifier = Modifier.size(14.dp),
                                                            tint = ext.danger
                                                        )
                                                    }
                                                )
                                            }
                                        }
                                    }

                                    // Accessible full-liberty actions: View / Edit items, Whole-Batch Category, OR Delete Entire Import
                                    val liveEventIds = liveEventSections.flatMap { sec -> sec.second.map { it.id } }.distinct()
                                    val batchAllKeys = buildSet {
                                        liveSubjects.forEach { add(SavedBatchItemKey("SUB", it.id)) }
                                        liveLectures.forEach { add(SavedBatchItemKey("LEC", it.id)) }
                                        liveEventIds.forEach { add(SavedBatchItemKey("EVT", it)) }
                                    }
                                    val batchSelected = if (isExpanded) selectedSavedKeys.intersect(batchAllKeys) else emptySet()
                                    val batchAllSelected = batchAllKeys.isNotEmpty() && batchSelected.size == batchAllKeys.size
                                    val selectedSubIds = batchSelected.filter { it.kind == "SUB" }.map { it.id }
                                    val selectedLecIds = batchSelected.filter { it.kind == "LEC" }.map { it.id }
                                    val selectedEvtIds = batchSelected.filter { it.kind == "EVT" }.map { it.id }

                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        FilledTonalButton(
                                            onClick = {
                                                if (isExpanded) {
                                                    expandedBatchId = null
                                                    selectedSavedKeys = emptySet()
                                                } else {
                                                    expandedBatchId = batch.id
                                                    selectedSavedKeys = emptySet()
                                                }
                                            },
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                                        ) {
                                            Icon(
                                                if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.EditNote,
                                                contentDescription = null,
                                                modifier = Modifier.size(17.dp)
                                            )
                                            Spacer(Modifier.width(5.dp))
                                            Text(
                                                text = if (isExpanded) "Hide Items" else "View / Edit Items ($liveCount)",
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        if (liveEventIds.isNotEmpty()) {
                                            OutlinedButton(
                                                onClick = {
                                                    savedCategoryTarget = SavedBatchCategoryTarget.WholeBatch(
                                                        batchName = batch.targetSemesterName.ifBlank { "this batch" },
                                                        eventIds = liveEventIds
                                                    )
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                                            ) {
                                                Icon(Icons.Rounded.Category, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(5.dp))
                                                Text("Batch Category", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                        OutlinedButton(
                                            onClick = { confirmDeleteBatch = batch },
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = ext.danger),
                                            border = BorderStroke(1.dp, ext.danger.copy(alpha = 0.45f)),
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                                        ) {
                                            Icon(
                                                Icons.Rounded.Delete,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(Modifier.width(5.dp))
                                            Text("Delete Entire Import", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }

                                    // Expanded per-item inspector with Select/Unselect All, Bulk Category, Bulk Update & Bulk Delete
                                    AnimatedVisibility(visible = isExpanded) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(top = 6.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                            if (liveCount == 0) {
                                                Text(
                                                    text = "No saved items remain from this batch in the current semester view (they may belong to another semester or were already deleted).",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            } else {
                                                Surface(
                                                    shape = RoundedCornerShape(10.dp),
                                                    color = MaterialTheme.colorScheme.surface,
                                                    border = BorderStroke(0.75.dp, ext.cardBorder),
                                                    modifier = Modifier.fillMaxWidth()
                                                ) {
                                                    Column(
                                                        modifier = Modifier.padding(8.dp),
                                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                                    ) {
                                                        Text(
                                                            text = if (batchSelected.isEmpty()) "Select items for bulk edit or delete"
                                                            else "${batchSelected.size} of ${batchAllKeys.size} selected",
                                                            style = MaterialTheme.typography.labelMedium,
                                                            fontWeight = FontWeight.SemiBold
                                                        )
                                                        FlowRow(
                                                            modifier = Modifier.fillMaxWidth(),
                                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                                        ) {
                                                            OutlinedButton(
                                                                onClick = {
                                                                    selectedSavedKeys = if (batchAllSelected) emptySet() else batchAllKeys
                                                                },
                                                                shape = RoundedCornerShape(8.dp),
                                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                                modifier = Modifier.heightIn(min = 32.dp)
                                                            ) {
                                                                Icon(
                                                                    if (batchAllSelected) Icons.Rounded.Deselect else Icons.Rounded.SelectAll,
                                                                    contentDescription = null,
                                                                    modifier = Modifier.size(15.dp)
                                                                )
                                                                Spacer(Modifier.width(4.dp))
                                                                Text(if (batchAllSelected) "Unselect All" else "Select All", fontSize = 12.sp, maxLines = 1)
                                                            }
                                                            if (selectedEvtIds.isNotEmpty()) {
                                                                OutlinedButton(
                                                                    onClick = {
                                                                        savedCategoryTarget = SavedBatchCategoryTarget.SelectedEvents(selectedEvtIds)
                                                                    },
                                                                    shape = RoundedCornerShape(8.dp),
                                                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                                    modifier = Modifier.heightIn(min = 32.dp)
                                                                ) {
                                                                    Icon(Icons.Rounded.Category, contentDescription = null, modifier = Modifier.size(15.dp))
                                                                    Spacer(Modifier.width(4.dp))
                                                                    Text("Category (${selectedEvtIds.size})", fontSize = 12.sp, maxLines = 1)
                                                                }
                                                                OutlinedButton(
                                                                    onClick = { savedBulkEditEventIds = selectedEvtIds },
                                                                    shape = RoundedCornerShape(8.dp),
                                                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                                    modifier = Modifier.heightIn(min = 32.dp)
                                                                ) {
                                                                    Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(15.dp))
                                                                    Spacer(Modifier.width(4.dp))
                                                                    Text("Update (${selectedEvtIds.size})", fontSize = 12.sp, maxLines = 1)
                                                                }
                                                            }
                                                            if (batchSelected.isNotEmpty()) {
                                                                OutlinedButton(
                                                                    onClick = {
                                                                        confirmBulkDeleteSaved = Triple(selectedSubIds, selectedLecIds, selectedEvtIds)
                                                                    },
                                                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = ext.danger),
                                                                    shape = RoundedCornerShape(8.dp),
                                                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                                    modifier = Modifier.heightIn(min = 32.dp)
                                                                ) {
                                                                    Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(15.dp))
                                                                    Spacer(Modifier.width(4.dp))
                                                                    Text("Delete (${batchSelected.size})", fontSize = 12.sp, maxLines = 1)
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                            if (liveSubjects.isNotEmpty()) {
                                                SavedSectionLabel("Subjects (${liveSubjects.size})")
                                                liveSubjects.forEach { sub ->
                                                    val key = SavedBatchItemKey("SUB", sub.id)
                                                    SavedImportItemRow(
                                                        title = sub.name,
                                                        subtitle = listOf(sub.code, sub.teacher, sub.defaultRoom)
                                                            .filter { it.isNotBlank() }
                                                            .joinToString(" • ")
                                                            .ifBlank { "Subject" },
                                                        categoryBadge = "SUBJECT",
                                                        selected = key in batchSelected,
                                                        onToggleSelect = {
                                                            selectedSavedKeys = if (key in selectedSavedKeys) selectedSavedKeys - key else selectedSavedKeys + key
                                                        },
                                                        editLabel = "Edit",
                                                        onEdit = { onEditSavedSubject(sub) },
                                                        onDelete = { onDeleteSavedSubject(sub.id) }
                                                    )
                                                }
                                            }
                                            if (liveLectures.isNotEmpty()) {
                                                SavedSectionLabel("Lectures (${liveLectures.size})")
                                                liveLectures.forEach { lec ->
                                                    val sName = subjectsById[lec.subjectId]?.name ?: "Lecture ${lec.lectureNumber}"
                                                    val key = SavedBatchItemKey("LEC", lec.id)
                                                    SavedImportItemRow(
                                                        title = "${dayShortLabel(lec.dayOfWeek)} L${lec.lectureNumber} · $sName",
                                                        subtitle = listOf(
                                                            formatMinutesRange(lec.startTimeMinutes, lec.endTimeMinutes),
                                                            lec.room
                                                        ).filter { it.isNotBlank() }.joinToString(" • "),
                                                        categoryBadge = "LECTURE",
                                                        selected = key in batchSelected,
                                                        onToggleSelect = {
                                                            selectedSavedKeys = if (key in selectedSavedKeys) selectedSavedKeys - key else selectedSavedKeys + key
                                                        },
                                                        editLabel = "Edit",
                                                        onEdit = { onEditSavedLecture(lec) },
                                                        onDelete = { onDeleteSavedLecture(lec.id) }
                                                    )
                                                }
                                            }
                                            liveEventSections.forEach { (secKey, evts) ->
                                                val secIds = evts.map { it.id }
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    SavedSectionLabel("${AiImportSectionKey.labelFor(secKey)} (${evts.size})")
                                                    TextButton(
                                                        onClick = {
                                                            savedCategoryTarget = SavedBatchCategoryTarget.WholeBatch(
                                                                batchName = AiImportSectionKey.labelFor(secKey),
                                                                eventIds = secIds
                                                            )
                                                        },
                                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                                        modifier = Modifier.heightIn(min = 28.dp)
                                                    ) {
                                                        Icon(Icons.Rounded.Category, contentDescription = null, modifier = Modifier.size(14.dp))
                                                        Spacer(Modifier.width(4.dp))
                                                        Text("Change All", fontSize = 11.sp, maxLines = 1)
                                                    }
                                                }
                                                evts.forEach { evt ->
                                                    val key = SavedBatchItemKey("EVT", evt.id)
                                                    val catLabel = EventCategory.fromNameOrDefault(evt.category).label
                                                    SavedImportItemRow(
                                                        title = evt.title,
                                                        subtitle = listOf(
                                                            evt.dateIso,
                                                            formatMinutesRange(evt.startTimeMinutes, evt.endTimeMinutes),
                                                            evt.location
                                                        ).filter { it.isNotBlank() }.joinToString(" • "),
                                                        categoryBadge = catLabel,
                                                        selected = key in batchSelected,
                                                        onToggleSelect = {
                                                            selectedSavedKeys = if (key in selectedSavedKeys) selectedSavedKeys - key else selectedSavedKeys + key
                                                        },
                                                        editLabel = "Edit / Reschedule",
                                                        onEdit = { onOpenSavedEvent(evt) },
                                                        onDelete = { onDeleteSavedEvent(evt.id) }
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
            }
        }
    }

    confirmDeleteSection?.let { (batch, sectionKey) ->
        val label = AiImportSectionKey.labelFor(sectionKey)
        val count = batch.idsForSection(sectionKey).size
        AlertDialog(
            onDismissRequest = { confirmDeleteSection = null },
            title = { Text("Delete $label?") },
            text = {
                Text(
                    "This will permanently remove all $count imported item${if (count == 1) "" else "s"} from the $label section in \"${batch.targetSemesterName.ifBlank { "this semester" }}\"."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteImportSection(batch.id, sectionKey)
                        confirmDeleteSection = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ext.danger)
                ) {
                    Text("Delete $label")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteSection = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    confirmDeleteBatch?.let { batch ->
        AlertDialog(
            onDismissRequest = { confirmDeleteBatch = null },
            title = { Text("Delete Entire Import?") },
            text = {
                val semNote = if (batch.createdSemesterId != null) {
                    " It will also delete the semester \"${batch.targetSemesterName}\" that this import created."
                } else {
                    ""
                }
                Text(
                    "This will remove all ${batch.totalCount()} saved item${if (batch.totalCount() == 1) "" else "s"} imported into \"${batch.targetSemesterName.ifBlank { "this semester" }}\".$semNote"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteImportBatch(batch.id)
                        confirmDeleteBatch = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ext.danger)
                ) {
                    Text("Delete Import")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteBatch = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showConfirmDeleteAll) {
        AlertDialog(
            onDismissRequest = { showConfirmDeleteAll = false },
            title = { Text("Delete All AI Imports?") },
            text = {
                Text(
                    "This will permanently remove everything created across all ${importBatches.size} recorded AI import batch${if (importBatches.size == 1) "" else "es"}, including any semesters created by those imports."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteAllImports()
                        showConfirmDeleteAll = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ext.danger)
                ) {
                    Text("Delete All")
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmDeleteAll = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    confirmCleanDupesSemester?.let { sem ->
        AlertDialog(
            onDismissRequest = { confirmCleanDupesSemester = null },
            title = { Text("Clean Saved Duplicates?") },
            text = {
                Text(
                    "Remove duplicate lectures and duplicate calendar events inside \"${sem.name}\" while keeping the earliest saved copy of each?"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRemoveExistingDuplicates(sem.id)
                        confirmCleanDupesSemester = null
                    }
                ) {
                    Text("Remove Duplicates")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmCleanDupesSemester = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    savedCategoryTarget?.let { target ->
        val (title, subtitle, ids) = when (target) {
            is SavedBatchCategoryTarget.WholeBatch -> Triple(
                "Change Category: ${target.batchName}",
                "Applies this category to all ${target.eventIds.size} saved event(s) and refreshes their reminders.",
                target.eventIds
            )
            is SavedBatchCategoryTarget.SelectedEvents -> Triple(
                "Change Category (${target.eventIds.size} selected)",
                "Applies this category to the selected saved event(s) and refreshes their reminders.",
                target.eventIds
            )
        }
        EventCategoryPickerDialog(
            title = title,
            subtitle = subtitle,
            currentCategory = null,
            onDismiss = { savedCategoryTarget = null },
            onSelect = { chosen ->
                onBatchUpdateSavedEvents(ids, chosen, null, 0, null, null, false, null, null, null)
                selectedSavedKeys = emptySet()
                savedCategoryTarget = null
            }
        )
    }

    savedBulkEditEventIds?.let { ids ->
        BulkEditEntriesDialog(
            title = "Update ${ids.size} Saved Event(s)",
            itemCount = ids.size,
            subjectQuickPicks = subjectQuickPicks,
            onDismiss = { savedBulkEditEventIds = null },
            onApply = { spec ->
                val startMin = spec.startTime?.let { CollegeImportParser.parseTimeMinutes(it) }
                val endMin = spec.endTime?.let { CollegeImportParser.parseTimeMinutes(it) }
                val shouldUpdateTimes = startMin != null || endMin != null
                val resolvedSubId = spec.subjectName?.let { name ->
                    existingSubjects.firstOrNull { it.name.equals(name, ignoreCase = true) }?.id
                }
                onBatchUpdateSavedEvents(
                    ids,
                    spec.category,
                    spec.dateIso,
                    spec.shiftDays,
                    startMin,
                    endMin,
                    shouldUpdateTimes,
                    spec.location,
                    spec.notes,
                    resolvedSubId
                )
                selectedSavedKeys = emptySet()
                savedBulkEditEventIds = null
            }
        )
    }

    confirmBulkDeleteSaved?.let { (subIds, lecIds, evtIds) ->
        val total = subIds.size + lecIds.size + evtIds.size
        AlertDialog(
            onDismissRequest = { confirmBulkDeleteSaved = null },
            title = { Text("Delete $total selected item${if (total == 1) "" else "s"}?") },
            text = {
                Text("This permanently deletes the selected saved record(s) and cancels their reminders/alarms.")
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = ext.danger),
                    onClick = {
                        onBatchDeleteSavedItems(subIds, lecIds, evtIds)
                        selectedSavedKeys = emptySet()
                        confirmBulkDeleteSaved = null
                    }
                ) { Text("Delete Selected") }
            },
            dismissButton = {
                TextButton(onClick = { confirmBulkDeleteSaved = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun SavedSectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 4.dp)
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SavedImportItemRow(
    title: String,
    subtitle: String,
    categoryBadge: String? = null,
    selected: Boolean = false,
    onToggleSelect: (() -> Unit)? = null,
    editLabel: String,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val ext = LocalLumaColors.current
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (selected) 1.dp else 0.75.dp,
            color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f) else ext.cardBorder
        ),
        modifier = Modifier.fillMaxWidth()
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
                            maxLines = 2,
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
                    }
                    if (subtitle.isNotBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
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
                    Text(editLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.width(4.dp))
                TextButton(
                    onClick = onDelete,
                    colors = ButtonDefaults.textButtonColors(contentColor = ext.danger),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier.heightIn(min = 34.dp)
                ) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Delete", maxLines = 1)
                }
            }
        }
    }
}

private fun dayShortLabel(dayOfWeek: Int): String = when (dayOfWeek) {
    1 -> "Mon"
    2 -> "Tue"
    3 -> "Wed"
    4 -> "Thu"
    5 -> "Fri"
    6 -> "Sat"
    7 -> "Sun"
    else -> "D$dayOfWeek"
}

private fun formatMinutesRange(start: Int?, end: Int?): String {
    fun fmt(min: Int): String {
        val h24 = (min / 60).coerceIn(0, 23)
        val m = (min % 60).coerceIn(0, 59)
        val ampm = if (h24 < 12) "AM" else "PM"
        val h12 = when {
            h24 == 0 -> 12
            h24 > 12 -> h24 - 12
            else -> h24
        }
        return "%d:%02d %s".format(Locale.US, h12, m, ampm)
    }
    return when {
        start != null && end != null -> "${fmt(start)}–${fmt(end)}"
        start != null -> fmt(start)
        else -> ""
    }
}

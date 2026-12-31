package io.github.impostor343.luma.ui.screens.college

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import io.github.impostor343.luma.data.db.ActualExamPaperEntity
import io.github.impostor343.luma.data.db.ActualExamQuestionEntity
import io.github.impostor343.luma.data.db.SemesterEntity
import io.github.impostor343.luma.data.db.SubjectChapterEntity
import io.github.impostor343.luma.data.db.SubjectEntity
import io.github.impostor343.luma.data.db.SubjectQuestionEntity
import io.github.impostor343.luma.domain.ActualExamAiImportPreview
import io.github.impostor343.luma.domain.ActualExamPaperAiImporter
import io.github.impostor343.luma.domain.ActualExamPaperAnalytics
import io.github.impostor343.luma.domain.ActualExamPaperSnapshotFactory
import io.github.impostor343.luma.domain.ExamReviewScoring
import io.github.impostor343.luma.domain.SemesterIsolationEngine
import io.github.impostor343.luma.ui.components.LumaCard
import io.github.impostor343.luma.ui.components.LumaDivider
import io.github.impostor343.luma.ui.components.LumaFilterPill
import io.github.impostor343.luma.ui.components.LumaPrimaryButton
import io.github.impostor343.luma.ui.components.LumaTonalButton
import io.github.impostor343.luma.ui.theme.LocalLumaColors
import io.github.impostor343.luma.ui.theme.MonoFontFamily
import java.util.UUID
import kotlin.math.abs

internal fun resolveActualExamDocumentName(context: Context, uri: Uri): String {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() } else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "Attached Document" } ?: "Attached Document"
}

internal fun openActualExamDocument(context: Context, uriString: String, onError: (String) -> Unit) {
    if (uriString.isBlank()) {
        onError("No document attached.")
        return
    }
    runCatching {
        val uri = Uri.parse(uriString)
        val mime = context.contentResolver.getType(uri) ?: "*/*"
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "Open exam paper"))
    }.onFailure {
        onError("Could not open attachment. Ensure a viewer app is installed.")
    }
}

private fun takePersistableRead(context: Context, uri: Uri) {
    runCatching {
        context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}

@Composable
fun ActualExamPaperEditorScreen(
    initialPaper: ActualExamPaperEntity?,
    initialQuestions: List<ActualExamQuestionEntity>,
    semesters: List<SemesterEntity>,
    allSubjects: List<SubjectEntity>,
    allChapters: List<SubjectChapterEntity>,
    allBankQuestions: List<SubjectQuestionEntity>,
    todayIso: String,
    defaultSemesterId: String? = null,
    openAiImportImmediately: Boolean = false,
    onCancel: () -> Unit,
    onSave: (ActualExamPaperEntity, List<ActualExamQuestionEntity>, Set<String>) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val ext = LocalLumaColors.current
    val context = LocalContext.current
    val isEditing = initialPaper != null
    val paperId = remember(initialPaper?.id) {
        initialPaper?.id ?: "aep_${UUID.randomUUID().toString().take(10)}"
    }

    val initialSemId = remember(initialPaper, defaultSemesterId, semesters) {
        initialPaper?.semesterId?.takeIf { it.isNotBlank() }
            ?: defaultSemesterId?.takeIf { id -> semesters.any { it.id == id } }
            ?: semesters.firstOrNull { it.isActive }?.id
            ?: semesters.firstOrNull()?.id
            ?: ""
    }

    var selectedSemesterId by remember(paperId) { mutableStateOf(initialSemId) }
    val semesterSubjects = remember(selectedSemesterId, allSubjects) {
        SemesterIsolationEngine.subjectsForSemester(selectedSemesterId, allSubjects)
    }
    var selectedSubjectId by remember(paperId) {
        mutableStateOf(
            initialPaper?.subjectId?.takeIf { it.isNotBlank() }
                ?: SemesterIsolationEngine.subjectsForSemester(initialSemId, allSubjects).firstOrNull()?.id
                ?: ""
        )
    }

    var title by remember(paperId) { mutableStateOf(initialPaper?.title.orEmpty()) }
    var examDateIso by remember(paperId) { mutableStateOf(initialPaper?.examDateIso?.ifBlank { todayIso } ?: todayIso) }
    var totalMarksText by remember(paperId) {
        mutableStateOf(
            if ((initialPaper?.totalMarks ?: 0.0) > 0.0) ExamReviewScoring.formatScoreNum(initialPaper!!.totalMarks) else ""
        )
    }
    var durationText by remember(paperId) {
        mutableStateOf(
            if ((initialPaper?.durationMinutes ?: 0) > 0) initialPaper!!.durationMinutes.toString() else ""
        )
    }
    var examType by remember(paperId) { mutableStateOf(initialPaper?.examType.orEmpty()) }
    var instructions by remember(paperId) { mutableStateOf(initialPaper?.instructions.orEmpty()) }
    var notes by remember(paperId) { mutableStateOf(initialPaper?.notes.orEmpty()) }
    var sourceDocUri by remember(paperId) { mutableStateOf(initialPaper?.sourceDocumentUri.orEmpty()) }
    var sourceDocName by remember(paperId) { mutableStateOf(initialPaper?.sourceDocumentName.orEmpty()) }

    val draftQuestions = remember(paperId) {
        mutableStateListOf<ActualExamQuestionEntity>().apply {
            addAll(initialQuestions.sortedBy { it.sortOrder })
        }
    }
    val optInBankQuestionIds = remember(paperId) { mutableStateListOf<String>() }

    var showQuestionBankPicker by remember { mutableStateOf(false) }
    var editingManualQuestion by remember { mutableStateOf<ActualExamQuestionEntity?>(null) }
    var showManualQuestionDialog by remember { mutableStateOf(false) }
    var showAiImportDialog by remember { mutableStateOf(openAiImportImmediately) }
    var validationError by remember { mutableStateOf<String?>(null) }

    val selectedSemester = remember(selectedSemesterId, semesters) {
        semesters.firstOrNull { it.id == selectedSemesterId }
    }
    val selectedSubject = remember(selectedSubjectId, semesterSubjects) {
        semesterSubjects.firstOrNull { it.id == selectedSubjectId }
    }

    // Strict Semester -> Subject isolation: when semester changes on a new paper, reset subject & clear foreign Q-Bank snapshots
    fun selectSemester(newSemId: String) {
        if (isEditing || newSemId == selectedSemesterId) return
        selectedSemesterId = newSemId
        val nextSubs = SemesterIsolationEngine.subjectsForSemester(newSemId, allSubjects)
        val nextSubId = nextSubs.firstOrNull()?.id.orEmpty()
        if (nextSubId != selectedSubjectId) {
            selectedSubjectId = nextSubId
            val removed = draftQuestions.removeAll { !it.sourceQuestionBankId.isNullOrBlank() }
            if (removed) {
                onShowMessage("Removed Question Bank items from previous semester to preserve strict semester isolation.")
            }
        }
    }

    fun selectSubject(newSubId: String) {
        if (newSubId == selectedSubjectId) return
        selectedSubjectId = newSubId
        val removed = draftQuestions.removeAll { !it.sourceQuestionBankId.isNullOrBlank() }
        if (removed) {
            onShowMessage("Cleared Question Bank selections from previous subject.")
        }
    }

    val paperFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            takePersistableRead(context, uri)
            sourceDocUri = uri.toString()
            sourceDocName = resolveActualExamDocumentName(context, uri)
        }
    }

    BackHandler { onCancel() }

    val questionsMarksSum = draftQuestions.sumOf { it.maxMarks.coerceAtLeast(0.0) }
    val declaredMarksVal = totalMarksText.trim().toDoubleOrNull() ?: 0.0

    fun handleSave() {
        val cleanTitle = title.trim()
        val resolvedTotal = if (declaredMarksVal > 0.0) declaredMarksVal else questionsMarksSum
        val now = System.currentTimeMillis()
        val candidatePaper = (initialPaper ?: ActualExamPaperEntity(
            id = paperId,
            semesterId = selectedSemesterId,
            subjectId = selectedSubjectId,
            title = cleanTitle,
            examDateIso = examDateIso.trim().ifBlank { todayIso },
            createdAt = now
        )).copy(
            semesterId = if (isEditing) initialPaper!!.semesterId else selectedSemesterId,
            subjectId = selectedSubjectId,
            semesterNameSnapshot = selectedSemester?.name ?: initialPaper?.semesterNameSnapshot.orEmpty(),
            subjectNameSnapshot = selectedSubject?.name ?: initialPaper?.subjectNameSnapshot.orEmpty(),
            title = cleanTitle,
            examDateIso = examDateIso.trim().ifBlank { todayIso },
            totalMarks = resolvedTotal,
            durationMinutes = durationText.trim().toIntOrNull()?.coerceAtLeast(0) ?: 0,
            examType = examType.trim(),
            instructions = instructions.trim(),
            notes = notes.trim(),
            sourceDocumentUri = sourceDocUri,
            sourceDocumentName = sourceDocName,
            updatedAt = now
        )

        val orderedQuestions = draftQuestions.mapIndexed { idx, q ->
            q.copy(paperId = paperId, sortOrder = idx, updatedAt = now)
        }

        val check = SemesterIsolationEngine.validateActualExamPaper(
            paper = candidatePaper,
            questions = orderedQuestions,
            existingPaper = initialPaper,
            semesters = semesters,
            allSubjects = allSubjects,
            allBankQuestions = allBankQuestions
        )
        check.onFailure { err ->
            validationError = err.message ?: "Please complete all required paper details."
        }.onSuccess {
            validationError = null
            onSave(candidatePaper, orderedQuestions, optInBankQuestionIds.toSet())
        }
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(0.8.dp, ext.cardBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(onClick = onCancel) {
                        Icon(Icons.Rounded.ArrowBack, contentDescription = "Back")
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isEditing) "Edit Actual Exam Paper" else "Create Actual Exam Paper",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = listOfNotNull(
                                selectedSemester?.name,
                                selectedSubject?.name
                            ).joinToString(" • ").ifBlank { "Select semester & subject" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(0.85.dp, ext.cardBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onCancel,
                        modifier = Modifier
                            .weight(0.4f)
                            .defaultMinSize(minHeight = 48.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Cancel", fontWeight = FontWeight.SemiBold)
                    }
                    LumaPrimaryButton(
                        text = if (isEditing) "Save Changes" else "Save Paper",
                        icon = Icons.Rounded.Check,
                        onClick = ::handleSave,
                        modifier = Modifier.weight(0.6f)
                    )
                }
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!validationError.isNullOrBlank()) {
                item(key = "validation_error") {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = ext.danger.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, ext.danger.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = ext.danger)
                            Text(
                                text = validationError!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = ext.danger,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }

            // Paper Metadata Card
            item(key = "paper_metadata") {
                LumaCard(contentPadding = PaddingValues(14.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = "Paper Details",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )

                        OutlinedTextField(
                            value = title,
                            onValueChange = { title = it; validationError = null },
                            label = { Text("Paper Title *") },
                            placeholder = { Text("e.g., Mid-Sem 1 — Computer Networks") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        // Semester Selector (Strict isolation + immutable on edit)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Semester *",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold
                                )
                                if (isEditing) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.Lock,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Text(
                                            text = "Locked to original semester",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                            if (semesters.isEmpty()) {
                                Text(
                                    text = "No semesters found. Add a semester in the College tab first.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ext.danger
                                )
                            } else {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(semesters, key = { it.id }) { sem ->
                                        val isSel = sem.id == selectedSemesterId
                                        LumaFilterPill(
                                            label = sem.name,
                                            selected = isSel,
                                            onClick = {
                                                if (!isEditing) selectSemester(sem.id)
                                                else onShowMessage("Existing paper semester cannot be changed.")
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        // Subject Selector (Strictly filtered by selectedSemesterId)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Subject (in ${selectedSemester?.name ?: "selected semester"}) *",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (semesterSubjects.isEmpty()) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = ext.cardSoftBg,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "No subjects exist in this semester yet. Add subjects in College → ${selectedSemester?.name ?: "Semester"}.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            } else {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(semesterSubjects, key = { it.id }) { sub ->
                                        LumaFilterPill(
                                            label = sub.name,
                                            selected = sub.id == selectedSubjectId,
                                            onClick = { selectSubject(sub.id) }
                                        )
                                    }
                                }
                            }
                        }

                        // Exam Date & Marks Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedTextField(
                                value = examDateIso,
                                onValueChange = { examDateIso = it },
                                label = { Text("Exam Date") },
                                placeholder = { Text("YYYY-MM-DD") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = totalMarksText,
                                onValueChange = { totalMarksText = it.filter { c -> c.isDigit() || c == '.' } },
                                label = { Text("Total Marks") },
                                placeholder = { Text(if (questionsMarksSum > 0) ExamReviewScoring.formatScoreNum(questionsMarksSum) else "60") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(0.75f)
                            )
                        }

                        // Duration & Exam Type
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedTextField(
                                value = durationText,
                                onValueChange = { durationText = it.filter { c -> c.isDigit() } },
                                label = { Text("Duration (mins, opt.)") },
                                placeholder = { Text("90") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = examType,
                                onValueChange = { examType = it },
                                label = { Text("Exam Type (opt.)") },
                                placeholder = { Text("Mid-Sem / Final") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            )
                        }

                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(ActualExamPaperAnalytics.EXAM_TYPES) { typePreset ->
                                LumaFilterPill(
                                    label = typePreset,
                                    selected = examType.equals(typePreset, ignoreCase = true),
                                    onClick = { examType = if (examType.equals(typePreset, ignoreCase = true)) "" else typePreset }
                                )
                            }
                        }

                        OutlinedTextField(
                            value = instructions,
                            onValueChange = { instructions = it },
                            label = { Text("Paper Instructions (optional)") },
                            placeholder = { Text("e.g., Attempt any two from Section A & B") },
                            minLines = 2,
                            maxLines = 4,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = notes,
                            onValueChange = { notes = it },
                            label = { Text("Additional Notes (optional)") },
                            minLines = 1,
                            maxLines = 3,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        // Source Paper PDF / Photo Attachment
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = ext.cardSoftBg,
                            border = BorderStroke(0.8.dp, ext.cardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.AttachFile,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (sourceDocName.isNotBlank()) sourceDocName else "Attach Paper PDF / Photo (optional)",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (sourceDocUri.isNotBlank()) "Attached to this paper" else "Keep original exam paper scan handy",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (sourceDocUri.isNotBlank()) {
                                    IconButton(
                                        onClick = { openActualExamDocument(context, sourceDocUri, onShowMessage) },
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Icon(Icons.Rounded.OpenInNew, contentDescription = "Open file", modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(
                                        onClick = { sourceDocUri = ""; sourceDocName = "" },
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Remove file", modifier = Modifier.size(18.dp))
                                    }
                                } else {
                                    TextButton(onClick = {
                                        paperFileLauncher.launch(arrayOf("application/pdf", "image/*"))
                                    }) {
                                        Text("Attach", fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Three Clear Question Creation Methods
            item(key = "add_questions_methods") {
                LumaCard(contentPadding = PaddingValues(14.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Add Questions to Paper",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${draftQuestions.size} Qs • ${ExamReviewScoring.formatScoreNum(questionsMarksSum)}M",
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LumaTonalButton(
                                text = "From Q-Bank",
                                icon = Icons.Rounded.LibraryBooks,
                                enabled = selectedSubjectId.isNotBlank(),
                                onClick = { showQuestionBankPicker = true },
                                modifier = Modifier.weight(1f)
                            )
                            LumaTonalButton(
                                text = "Add Manually",
                                icon = Icons.Rounded.EditNote,
                                onClick = {
                                    editingManualQuestion = null
                                    showManualQuestionDialog = true
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Surface(
                            onClick = { showAiImportDialog = true },
                            shape = RoundedCornerShape(14.dp),
                            color = ext.heroSageBg,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "AI Import Actual Exam Paper",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = "Extract verbatim questions, subquestions (Q1 → A, B) & marks from PDF/Photo/Text with editable preview",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Icon(
                                    Icons.Rounded.ChevronRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        if (declaredMarksVal > 0.0 && draftQuestions.isNotEmpty() && abs(declaredMarksVal - questionsMarksSum) >= 0.5) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = ext.warning.copy(alpha = 0.12f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Note: Questions sum to ${ExamReviewScoring.formatScoreNum(questionsMarksSum)}M vs declared total ${ExamReviewScoring.formatScoreNum(declaredMarksVal)}M (expected if paper includes OR/optional questions).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ext.warning,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Paper Questions List Header
            if (draftQuestions.isEmpty()) {
                item(key = "empty_questions") {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = ext.cardSoftBg,
                        border = BorderStroke(0.8.dp, ext.cardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Rounded.Description,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(28.dp)
                            )
                            Text(
                                text = "No questions added yet",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Pick from this semester's Question Bank, type manually, or use AI Import above.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                itemsIndexed(draftQuestions, key = { _, q -> q.id }) { index, q ->
                    DraftPaperQuestionCard(
                        question = q,
                        index = index,
                        total = draftQuestions.size,
                        onMoveUp = {
                            if (index > 0) {
                                val moved = draftQuestions.removeAt(index)
                                draftQuestions.add(index - 1, moved)
                            }
                        },
                        onMoveDown = {
                            if (index < draftQuestions.lastIndex) {
                                val moved = draftQuestions.removeAt(index)
                                draftQuestions.add(index + 1, moved)
                            }
                        },
                        onEdit = {
                            editingManualQuestion = q
                            showManualQuestionDialog = true
                        },
                        onDelete = {
                            draftQuestions.removeAt(index)
                            optInBankQuestionIds.remove(q.id)
                        }
                    )
                }
            }
        }
    }

    // Method 1: Semester- & Subject-Scoped Question Bank Picker
    if (showQuestionBankPicker) {
        val scopedBankQuestions = remember(selectedSemesterId, selectedSubjectId, allSubjects, allBankQuestions) {
            SemesterIsolationEngine.questionsForSubjectInSemester(
                semesterId = selectedSemesterId,
                subjectId = selectedSubjectId,
                allSubjects = allSubjects,
                allQuestions = allBankQuestions
            )
        }
        val scopedChapters = remember(selectedSemesterId, selectedSubjectId, allSubjects, allChapters) {
            SemesterIsolationEngine.chaptersForSubjectInSemester(
                semesterId = selectedSemesterId,
                subjectId = selectedSubjectId,
                allSubjects = allSubjects,
                allChapters = allChapters
            )
        }
        val alreadyLinkedIds = remember(draftQuestions.toList()) {
            draftQuestions.mapNotNull { it.sourceQuestionBankId }.toSet()
        }
        SemesterScopedQuestionBankPickerDialog(
            semesterName = selectedSemester?.name.orEmpty(),
            subjectName = selectedSubject?.name.orEmpty(),
            chapters = scopedChapters,
            questions = scopedBankQuestions,
            alreadyAddedSourceIds = alreadyLinkedIds,
            onDismiss = { showQuestionBankPicker = false },
            onConfirmAdd = { chosen ->
                val chapMap = scopedChapters.associateBy { it.id }
                val startIdx = draftQuestions.size
                chosen.forEachIndexed { offset, bankQ ->
                    val snap = ActualExamPaperSnapshotFactory.fromQuestionBank(
                        paperId = paperId,
                        source = bankQ,
                        chaptersById = chapMap,
                        questionNumber = "Q${startIdx + offset + 1}",
                        sortOrder = startIdx + offset
                    )
                    draftQuestions.add(snap)
                }
                showQuestionBankPicker = false
                if (chosen.isNotEmpty()) {
                    onShowMessage("Added ${chosen.size} snapshot question(s) from Question Bank.")
                }
            }
        )
    }

    // Method 2: Manual Question Creator / Editor
    if (showManualQuestionDialog) {
        ManualActualQuestionDialog(
            paperId = paperId,
            initial = editingManualQuestion,
            suggestedNumber = "Q${draftQuestions.size + 1}",
            onDismiss = {
                showManualQuestionDialog = false
                editingManualQuestion = null
            },
            onSave = { savedQ ->
                val existingIdx = draftQuestions.indexOfFirst { it.id == savedQ.id }
                if (existingIdx >= 0) {
                    draftQuestions[existingIdx] = savedQ.copy(sortOrder = existingIdx)
                } else {
                    draftQuestions.add(savedQ.copy(sortOrder = draftQuestions.size))
                }
                showManualQuestionDialog = false
                editingManualQuestion = null
            }
        )
    }

    // Method 3: Dedicated Actual Exam Paper AI Import
    if (showAiImportDialog) {
        ActualExamPaperAiImportDialog(
            paperId = paperId,
            semesterName = selectedSemester?.name.orEmpty().ifBlank { "Selected Semester" },
            subjectName = selectedSubject?.name.orEmpty().ifBlank { "Selected Subject" },
            semesterSubjects = semesterSubjects,
            currentSubjectId = selectedSubjectId,
            hasExistingDraftQuestions = draftQuestions.isNotEmpty(),
            onDismiss = { showAiImportDialog = false },
            onShowMessage = onShowMessage,
            onApplyImport = { preview, editedQuestions, replaceExisting, alsoAddToQuestionBank, switchedSubjectId, attachedUri, attachedName ->
                if (switchedSubjectId != null && semesterSubjects.any { it.id == switchedSubjectId }) {
                    selectedSubjectId = switchedSubjectId
                }
                if (title.isBlank() && preview.title.isNotBlank()) title = preview.title
                if (examType.isBlank() && preview.examType.isNotBlank()) examType = preview.examType
                if (preview.examDateIso.isNotBlank()) examDateIso = preview.examDateIso
                if (totalMarksText.isBlank() && preview.totalMarks > 0.0) {
                    totalMarksText = ExamReviewScoring.formatScoreNum(preview.totalMarks)
                }
                if (durationText.isBlank() && preview.durationMinutes > 0) {
                    durationText = preview.durationMinutes.toString()
                }
                if (instructions.isBlank() && preview.instructions.isNotBlank()) {
                    instructions = preview.instructions
                }
                if (attachedUri.isNotBlank() && sourceDocUri.isBlank()) {
                    sourceDocUri = attachedUri
                    sourceDocName = attachedName
                }

                if (replaceExisting) {
                    draftQuestions.clear()
                    optInBankQuestionIds.clear()
                }
                val start = draftQuestions.size
                editedQuestions.forEachIndexed { idx, q ->
                    val normalized = q.copy(paperId = paperId, sortOrder = start + idx)
                    draftQuestions.add(normalized)
                    if (alsoAddToQuestionBank && normalized.sourceQuestionBankId.isNullOrBlank()) {
                        optInBankQuestionIds.add(normalized.id)
                    }
                }
                showAiImportDialog = false
                onShowMessage("Imported ${editedQuestions.size} question(s) into exam paper preview.")
            }
        )
    }
}

@Composable
private fun DraftPaperQuestionCard(
    question: ActualExamQuestionEntity,
    index: Int,
    total: Int,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val ext = LocalLumaColors.current
    val dispNum = ActualExamPaperAnalytics.displayNumber(question)
    val isFromQb = !question.sourceQuestionBankId.isNullOrBlank()

    LumaCard(
        contentPadding = PaddingValues(13.dp),
        borderColor = if (question.needsCorrectionFlag) ext.warning.copy(alpha = 0.65f) else ext.cardBorder
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = dispNum,
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = ext.stoneButtonBg
                    ) {
                        Text(
                            text = "${ExamReviewScoring.formatScoreNum(question.maxMarks)}M",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (isFromQb) ext.dustyBlue.copy(alpha = 0.15f) else ext.heroSageBg
                    ) {
                        Text(
                            text = if (isFromQb) "Q-Bank Snapshot" else "Paper Only",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = if (isFromQb) ext.dustyBlue else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    IconButton(onClick = onMoveUp, enabled = index > 0, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Move up", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onMoveDown, enabled = index < total - 1, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Move down", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onEdit, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Rounded.Edit, contentDescription = "Edit", modifier = Modifier.size(16.dp))
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove", modifier = Modifier.size(16.dp), tint = ext.danger)
                    }
                }
            }

            if (question.sectionTitle.isNotBlank() || question.topicOrUnit.isNotBlank() || question.questionType.isNotBlank()) {
                Text(
                    text = listOf(question.sectionTitle, question.questionType, question.topicOrUnit)
                        .filter { it.isNotBlank() }
                        .joinToString(" • "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Text(
                text = question.questionText.ifBlank { "(Empty question text — tap edit)" },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )

            if (question.needsCorrectionFlag) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = ext.warning.copy(alpha = 0.14f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = ext.warning, modifier = Modifier.size(14.dp))
                        Text(
                            text = question.correctionNote.ifBlank { "Flagged for manual verification" },
                            style = MaterialTheme.typography.labelSmall,
                            color = ext.warning
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SemesterScopedQuestionBankPickerDialog(
    semesterName: String,
    subjectName: String,
    chapters: List<SubjectChapterEntity>,
    questions: List<SubjectQuestionEntity>,
    alreadyAddedSourceIds: Set<String>,
    onDismiss: () -> Unit,
    onConfirmAdd: (List<SubjectQuestionEntity>) -> Unit
) {
    val ext = LocalLumaColors.current
    var search by remember { mutableStateOf("") }
    var selectedChapterId by remember { mutableStateOf<String?>(null) }
    var selectedPriority by remember { mutableStateOf<String?>(null) }
    val selectedIds = remember { mutableStateListOf<String>() }
    val chaptersById = remember(chapters) { chapters.associateBy { it.id } }

    val filtered = remember(questions, search, selectedChapterId, selectedPriority) {
        val q = search.trim().lowercase()
        questions.filter { item ->
            val matchText = q.isBlank() ||
                item.question.lowercase().contains(q) ||
                item.co.lowercase().contains(q) ||
                item.tagsCsv.lowercase().contains(q)
            val matchChap = selectedChapterId == null || item.chapterId == selectedChapterId
            val matchPrio = selectedPriority == null || item.priority.equals(selectedPriority, ignoreCase = true)
            matchText && matchChap && matchPrio
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(12.dp),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, ext.cardBorder)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Pick from Question Bank",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "$semesterName • $subjectName (${questions.size} available)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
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
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        placeholder = { Text("Search questions, CO, tags...") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            LumaFilterPill(
                                label = "All Priorities",
                                selected = selectedPriority == null,
                                onClick = { selectedPriority = null }
                            )
                        }
                        items(listOf("High", "Medium", "Low")) { p ->
                            LumaFilterPill(
                                label = p,
                                selected = selectedPriority == p,
                                onClick = { selectedPriority = if (selectedPriority == p) null else p }
                            )
                        }
                    }
                    if (chapters.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            item {
                                LumaFilterPill(
                                    label = "All Chapters",
                                    selected = selectedChapterId == null,
                                    onClick = { selectedChapterId = null }
                                )
                            }
                            items(chapters, key = { it.id }) { ch ->
                                LumaFilterPill(
                                    label = "Ch ${ch.chapterNumber}",
                                    selected = selectedChapterId == ch.id,
                                    onClick = { selectedChapterId = if (selectedChapterId == ch.id) null else ch.id }
                                )
                            }
                        }
                    }
                }

                if (filtered.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (questions.isEmpty()) {
                                "No questions in $subjectName's Question Bank yet. Only questions from $semesterName → $subjectName are shown here."
                            } else "No matching questions.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(filtered, key = { it.id }) { q ->
                            val isChecked = q.id in selectedIds
                            val alreadyInPaper = q.id in alreadyAddedSourceIds
                            val chap = q.chapterId?.let { chaptersById[it] }
                            Surface(
                                onClick = {
                                    if (isChecked) selectedIds.remove(q.id) else selectedIds.add(q.id)
                                },
                                shape = RoundedCornerShape(14.dp),
                                color = if (isChecked) ext.heroSageBg else ext.cardSoftBg,
                                border = BorderStroke(
                                    1.dp,
                                    if (isChecked) MaterialTheme.colorScheme.primary else ext.cardBorder
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Checkbox(
                                        checked = isChecked,
                                        onCheckedChange = {
                                            if (it) {
                                                if (q.id !in selectedIds) selectedIds.add(q.id)
                                            } else selectedIds.remove(q.id)
                                        }
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = q.question,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        val meta = buildList {
                                            if (q.marks.isNotBlank()) add(q.marks)
                                            if (q.priority.isNotBlank()) add("${q.priority} Priority")
                                            if (chap != null) add("Ch ${chap.chapterNumber}")
                                            if (q.co.isNotBlank()) add(q.co)
                                            if (alreadyInPaper) add("Already added")
                                        }.joinToString(" • ")
                                        if (meta.isNotBlank()) {
                                            Text(
                                                text = meta,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (alreadyInPaper) ext.warning else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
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
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(0.4f)
                            .defaultMinSize(minHeight = 46.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Cancel")
                    }
                    LumaPrimaryButton(
                        text = "Add Selected (${selectedIds.size})",
                        enabled = selectedIds.isNotEmpty(),
                        onClick = {
                            val chosen = questions.filter { it.id in selectedIds }
                            onConfirmAdd(chosen)
                        },
                        modifier = Modifier.weight(0.6f)
                    )
                }
            }
        }
    }
}

@Composable
internal fun ManualActualQuestionDialog(
    paperId: String,
    initial: ActualExamQuestionEntity?,
    suggestedNumber: String,
    onDismiss: () -> Unit,
    onSave: (ActualExamQuestionEntity) -> Unit
) {
    val ext = LocalLumaColors.current
    val context = LocalContext.current

    var sectionTitle by remember { mutableStateOf(initial?.sectionTitle.orEmpty()) }
    var questionNumber by remember { mutableStateOf(initial?.questionNumber?.ifBlank { suggestedNumber } ?: suggestedNumber) }
    var parentNumber by remember { mutableStateOf(initial?.parentQuestionNumber.orEmpty()) }
    var subLabel by remember { mutableStateOf(initial?.subQuestionLabel.orEmpty()) }
    var questionText by remember { mutableStateOf(initial?.questionText.orEmpty()) }
    var maxMarksText by remember {
        mutableStateOf(
            if ((initial?.maxMarks ?: 0.0) > 0.0) ExamReviewScoring.formatScoreNum(initial!!.maxMarks) else ""
        )
    }
    var questionType by remember { mutableStateOf(initial?.questionType.orEmpty()) }
    var topicOrUnit by remember { mutableStateOf(initial?.topicOrUnit.orEmpty()) }
    var referenceAnswer by remember { mutableStateOf(initial?.referenceAnswer.orEmpty()) }
    var imageUri by remember { mutableStateOf(initial?.imageUri.orEmpty()) }
    var clearFlag by remember { mutableStateOf(initial?.needsCorrectionFlag ?: false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            takePersistableRead(context, uri)
            imageUri = uri.toString()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(14.dp),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, ext.cardBorder)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 680.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (initial == null) "Add Question Manually" else "Edit Question",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close")
                    }
                }
                LumaDivider()

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (!errorMsg.isNullOrBlank()) {
                        Text(errorMsg!!, style = MaterialTheme.typography.bodySmall, color = ext.danger)
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = sectionTitle,
                            onValueChange = { sectionTitle = it },
                            label = { Text("Section (opt.)") },
                            placeholder = { Text("Section A") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = maxMarksText,
                            onValueChange = { maxMarksText = it.filter { c -> c.isDigit() || c == '.' } },
                            label = { Text("Max Marks") },
                            placeholder = { Text("5") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(0.7f)
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = questionNumber,
                            onValueChange = { questionNumber = it },
                            label = { Text("Q Number") },
                            placeholder = { Text("Q1") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = parentNumber,
                            onValueChange = { parentNumber = it },
                            label = { Text("Parent Q# (opt.)") },
                            placeholder = { Text("Q1") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = subLabel,
                            onValueChange = { subLabel = it },
                            label = { Text("Sub (opt.)") },
                            placeholder = { Text("A") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(0.75f)
                        )
                    }

                    OutlinedTextField(
                        value = questionText,
                        onValueChange = { questionText = it; errorMsg = null },
                        label = { Text("Question Text (verbatim) *") },
                        minLines = 3,
                        maxLines = 8,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text("Question Type (optional)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(ActualExamPaperAnalytics.QUESTION_TYPES) { type ->
                            LumaFilterPill(
                                label = type,
                                selected = questionType.equals(type, ignoreCase = true),
                                onClick = { questionType = if (questionType.equals(type, ignoreCase = true)) "" else type }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = topicOrUnit,
                        onValueChange = { topicOrUnit = it },
                        label = { Text("Topic / Unit (optional)") },
                        placeholder = { Text("e.g., Ch 3: TCP Congestion Control") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = referenceAnswer,
                        onValueChange = { referenceAnswer = it },
                        label = { Text("Expected / Reference Answer (optional)") },
                        minLines = 2,
                        maxLines = 5,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    // Optional image attachment
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = ext.cardSoftBg,
                        border = BorderStroke(0.8.dp, ext.cardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (imageUri.isNotBlank()) "Question Image Attached" else "Question Diagram / Image (optional)",
                                    style = MaterialTheme.typography.labelLarge
                                )
                                if (imageUri.isNotBlank()) {
                                    TextButton(onClick = { imageUri = "" }) { Text("Remove", color = ext.danger) }
                                } else {
                                    TextButton(onClick = { imagePicker.launch(arrayOf("image/*")) }) { Text("Attach Image") }
                                }
                            }
                            if (imageUri.isNotBlank()) {
                                AsyncImage(
                                    model = imageUri,
                                    contentDescription = "Question image",
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(140.dp)
                                        .clip(RoundedCornerShape(10.dp)),
                                    contentScale = ContentScale.Crop
                                )
                            }
                        }
                    }

                    if (initial?.needsCorrectionFlag == true) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Checkbox(checked = !clearFlag, onCheckedChange = { clearFlag = !it })
                            Text("Mark correction warning as resolved", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                LumaDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(0.4f)
                            .defaultMinSize(minHeight = 46.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Cancel")
                    }
                    LumaPrimaryButton(
                        text = if (initial == null) "Add Question" else "Update",
                        onClick = {
                            if (questionText.isBlank()) {
                                errorMsg = "Question text cannot be empty."
                                return@LumaPrimaryButton
                            }
                            val parsedMarks = maxMarksText.trim().toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
                            val now = System.currentTimeMillis()
                            val saved = (initial ?: ActualExamQuestionEntity(
                                id = "aeq_${UUID.randomUUID().toString().take(10)}",
                                paperId = paperId
                            )).copy(
                                sectionTitle = sectionTitle.trim(),
                                questionNumber = questionNumber.trim().ifBlank { suggestedNumber },
                                parentQuestionNumber = parentNumber.trim(),
                                subQuestionLabel = subLabel.trim(),
                                questionText = questionText.trim(),
                                maxMarks = parsedMarks,
                                questionType = questionType.trim(),
                                topicOrUnit = topicOrUnit.trim(),
                                referenceAnswer = referenceAnswer.trim(),
                                imageUri = imageUri,
                                needsCorrectionFlag = clearFlag,
                                correctionNote = if (clearFlag) initial?.correctionNote.orEmpty() else "",
                                updatedAt = now
                            )
                            onSave(saved)
                        },
                        modifier = Modifier.weight(0.6f)
                    )
                }
            }
        }
    }
}

@Composable
private fun ActualExamPaperAiImportDialog(
    paperId: String,
    semesterName: String,
    subjectName: String,
    semesterSubjects: List<SubjectEntity>,
    currentSubjectId: String,
    hasExistingDraftQuestions: Boolean,
    onDismiss: () -> Unit,
    onShowMessage: (String) -> Unit,
    onApplyImport: (
        preview: ActualExamAiImportPreview,
        editedQuestions: List<ActualExamQuestionEntity>,
        replaceExisting: Boolean,
        alsoAddToQuestionBank: Boolean,
        switchedSubjectId: String?,
        attachedUri: String,
        attachedName: String
    ) -> Unit
) {
    val ext = LocalLumaColors.current
    val context = LocalContext.current

    var rawInput by remember { mutableStateOf("") }
    var attachedUri by remember { mutableStateOf("") }
    var attachedName by remember { mutableStateOf("") }
    var parseError by remember { mutableStateOf<String?>(null) }

    var preview by remember { mutableStateOf<ActualExamAiImportPreview?>(null) }
    val previewQuestions = remember { mutableStateListOf<ActualExamQuestionEntity>() }
    var editingPreviewQuestion by remember { mutableStateOf<ActualExamQuestionEntity?>(null) }
    var showEditPreviewQuestion by remember { mutableStateOf(false) }

    // Explicit opt-in ONLY — strictly FALSE by default!
    var alsoAddToQuestionBank by remember { mutableStateOf(false) }
    var replaceExisting by remember { mutableStateOf(false) }
    var adoptedSubjectId by remember { mutableStateOf<String?>(null) }

    val fileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            takePersistableRead(context, uri)
            val name = resolveActualExamDocumentName(context, uri)
            val mime = context.contentResolver.getType(uri).orEmpty()
            if (mime.contains("text") || mime.contains("json") || name.endsWith(".txt", true) || name.endsWith(".json", true)) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                }.getOrNull()?.takeIf { it.isNotBlank() }?.let { text ->
                    rawInput = text
                    onShowMessage("Loaded text from $name")
                }
            } else {
                attachedUri = uri.toString()
                attachedName = name
                onShowMessage("Attached $name. Copy the prompt below and send it with this file to your AI tool, then paste the result here.")
            }
        }
    }

    val promptText = remember(semesterName, subjectName) {
        ActualExamPaperAiImporter.buildPrompt(semesterName, subjectName)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(10.dp),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, ext.cardBorder)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (preview == null) "AI Import Actual Exam Paper" else "Editable Import Preview",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "$semesterName • $subjectName",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close")
                    }
                }
                LumaDivider()

                if (preview == null) {
                    // STEP 1: Attach Source, Copy Prompt, Paste Extracted Output
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = ext.heroSageBg,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "How Actual Exam Paper AI Import Works",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "1. Optionally attach your exam PDF/photo (saved on this paper) or load a .txt/.json file.\n2. Copy the verbatim extraction prompt and give it + your paper to any AI assistant.\n3. Paste the extracted JSON (or structured Q1/A/B paper text) below and review every question before saving.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    LumaPrimaryButton(
                                        text = "Copy Prompt",
                                        icon = Icons.Rounded.ContentCopy,
                                        onClick = {
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            cm.setPrimaryClip(ClipData.newPlainText("LUMA Exam Paper Prompt", promptText))
                                            onShowMessage("Verbatim exam paper extraction prompt copied!")
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                    OutlinedButton(
                                        onClick = {
                                            fileLauncher.launch(
                                                arrayOf("application/pdf", "image/*", "text/plain", "application/json")
                                            )
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .defaultMinSize(minHeight = 48.dp),
                                        shape = RoundedCornerShape(14.dp)
                                    ) {
                                        Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(17.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Attach File", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                if (attachedName.isNotBlank()) {
                                    Text(
                                        text = "Attached: $attachedName",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ext.success,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }

                        if (!parseError.isNullOrBlank()) {
                            Text(parseError!!, style = MaterialTheme.typography.bodySmall, color = ext.danger)
                        }

                        OutlinedTextField(
                            value = rawInput,
                            onValueChange = { rawInput = it; parseError = null },
                            label = { Text("Paste AI JSON or Structured Exam Paper Text") },
                            placeholder = {
                                Text(
                                    "Paste JSON from AI prompt, or plain text:\nSection A\nQ1 (10 Marks)\nA. Explain topic X (5 Marks)\nB. Explain topic Y (5 Marks)"
                                )
                            },
                            minLines = 8,
                            maxLines = 16,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    LumaDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .weight(0.4f)
                                .defaultMinSize(minHeight = 46.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Cancel")
                        }
                        LumaPrimaryButton(
                            text = "Parse & Preview",
                            icon = Icons.Rounded.Preview,
                            enabled = rawInput.isNotBlank(),
                            onClick = {
                                ActualExamPaperAiImporter.parse(rawInput, paperId)
                                    .onFailure { parseError = it.message ?: "Could not parse exam paper." }
                                    .onSuccess { parsed ->
                                        parseError = null
                                        preview = parsed
                                        previewQuestions.clear()
                                        previewQuestions.addAll(parsed.questions)
                                    }
                            },
                            modifier = Modifier.weight(0.6f)
                        )
                    }
                } else {
                    // STEP 2: Editable Preview Before Saving
                    val p = preview!!
                    val matchedSuggestedSubject = remember(p.suggestedSubject, semesterSubjects, currentSubjectId) {
                        if (p.suggestedSubject.isBlank()) null
                        else semesterSubjects.firstOrNull { sub ->
                            sub.id != currentSubjectId &&
                                (sub.name.equals(p.suggestedSubject, ignoreCase = true) ||
                                    sub.name.contains(p.suggestedSubject, ignoreCase = true) ||
                                    p.suggestedSubject.contains(sub.name, ignoreCase = true))
                        }
                    }

                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Summary & Warnings
                        item(key = "preview_summary") {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = ext.cardSoftBg,
                                border = BorderStroke(0.8.dp, ext.cardBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${previewQuestions.size} questions extracted • ${ExamReviewScoring.formatScoreNum(previewQuestions.sumOf { it.maxMarks })}M",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        TextButton(onClick = {
                                            editingPreviewQuestion = null
                                            showEditPreviewQuestion = true
                                        }) {
                                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Add Q")
                                        }
                                    }
                                    if (p.title.isNotBlank()) {
                                        Text("Detected Title: ${p.title}", style = MaterialTheme.typography.bodySmall)
                                    }
                                    p.warnings.forEach { warn ->
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.Top
                                        ) {
                                            Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = ext.warning, modifier = Modifier.size(15.dp))
                                            Text(warn, style = MaterialTheme.typography.bodySmall, color = ext.warning)
                                        }
                                    }
                                    if (matchedSuggestedSubject != null) {
                                        Surface(
                                            onClick = {
                                                adoptedSubjectId = if (adoptedSubjectId == matchedSuggestedSubject.id) null else matchedSuggestedSubject.id
                                            },
                                            shape = RoundedCornerShape(10.dp),
                                            color = if (adoptedSubjectId == matchedSuggestedSubject.id) ext.heroSageBg else MaterialTheme.colorScheme.surface,
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(15.dp))
                                                Text(
                                                    text = if (adoptedSubjectId == matchedSuggestedSubject.id) {
                                                        "Will switch subject to ${matchedSuggestedSubject.name} (in $semesterName)"
                                                    } else {
                                                        "AI detected \"${matchedSuggestedSubject.name}\" in $semesterName — tap to use"
                                                    },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Editable questions list
                        itemsIndexed(previewQuestions, key = { _, q -> q.id }) { idx, q ->
                            DraftPaperQuestionCard(
                                question = q,
                                index = idx,
                                total = previewQuestions.size,
                                onMoveUp = {
                                    if (idx > 0) {
                                        val m = previewQuestions.removeAt(idx)
                                        previewQuestions.add(idx - 1, m)
                                    }
                                },
                                onMoveDown = {
                                    if (idx < previewQuestions.lastIndex) {
                                        val m = previewQuestions.removeAt(idx)
                                        previewQuestions.add(idx + 1, m)
                                    }
                                },
                                onEdit = {
                                    editingPreviewQuestion = q
                                    showEditPreviewQuestion = true
                                },
                                onDelete = { previewQuestions.removeAt(idx) }
                            )
                        }

                        // Explicit Opt-In Controls (Strict Rule 9)
                        item(key = "preview_options") {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = ext.cardSoftBg,
                                border = BorderStroke(0.8.dp, ext.cardBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { alsoAddToQuestionBank = !alsoAddToQuestionBank }
                                    ) {
                                        Checkbox(
                                            checked = alsoAddToQuestionBank,
                                            onCheckedChange = { alsoAddToQuestionBank = it }
                                        )
                                        Column {
                                            Text(
                                                text = "Also save new questions to $subjectName Question Bank",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = "Off by default — keeps your Original Question Bank completely clean unless you explicitly opt in.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    if (hasExistingDraftQuestions) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { replaceExisting = !replaceExisting }
                                        ) {
                                            Checkbox(
                                                checked = replaceExisting,
                                                onCheckedChange = { replaceExisting = it }
                                            )
                                            Text(
                                                text = "Replace existing draft questions instead of appending",
                                                style = MaterialTheme.typography.bodySmall
                                            )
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
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { preview = null },
                            modifier = Modifier
                                .weight(0.4f)
                                .defaultMinSize(minHeight = 46.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Back")
                        }
                        LumaPrimaryButton(
                            text = "Apply (${previewQuestions.size} Qs)",
                            icon = Icons.Rounded.Check,
                            enabled = previewQuestions.isNotEmpty(),
                            onClick = {
                                onApplyImport(
                                    p,
                                    previewQuestions.toList(),
                                    replaceExisting,
                                    alsoAddToQuestionBank,
                                    adoptedSubjectId,
                                    attachedUri,
                                    attachedName
                                )
                            },
                            modifier = Modifier.weight(0.6f)
                        )
                    }
                }
            }
        }
    }

    if (showEditPreviewQuestion) {
        ManualActualQuestionDialog(
            paperId = paperId,
            initial = editingPreviewQuestion,
            suggestedNumber = "Q${previewQuestions.size + 1}",
            onDismiss = {
                showEditPreviewQuestion = false
                editingPreviewQuestion = null
            },
            onSave = { updated ->
                val idx = previewQuestions.indexOfFirst { it.id == updated.id }
                if (idx >= 0) previewQuestions[idx] = updated else previewQuestions.add(updated)
                showEditPreviewQuestion = false
                editingPreviewQuestion = null
            }
        )
    }
}

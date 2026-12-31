package io.github.impostor343.luma.ui.screens.college

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.impostor343.luma.data.db.SubjectChapterEntity
import io.github.impostor343.luma.data.db.SubjectEntity
import io.github.impostor343.luma.data.db.SubjectQuestionEntity
import io.github.impostor343.luma.domain.QuestionBankGroupMode
import io.github.impostor343.luma.domain.QuestionBankPdfEngine
import io.github.impostor343.luma.domain.QuestionBankPdfOptions
import io.github.impostor343.luma.domain.QuestionBankStatusFilter
import io.github.impostor343.luma.domain.QuestionCheckState
import io.github.impostor343.luma.ui.components.LumaFilterPill

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuestionBankPdfExportDialog(
    subject: SubjectEntity,
    chapters: List<SubjectChapterEntity>,
    questions: List<SubjectQuestionEntity>,
    checkStates: Map<String, QuestionCheckState>,
    initialChapterId: String? = null,
    onDismiss: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val sortedChapters = remember(chapters) { chapters.sortedBy { it.chapterNumber } }

    var customTitle by remember { mutableStateOf("${subject.name} — Question Bank") }
    var groupMode by remember { mutableStateOf(QuestionBankGroupMode.TOPIC_WISE) }
    var selectedChapterIds by remember {
        mutableStateOf(if (!initialChapterId.isNullOrBlank()) setOf(initialChapterId) else emptySet())
    }
    var includeWholeSubject by remember { mutableStateOf(initialChapterId.isNullOrBlank()) }
    var selectedPriorities by remember { mutableStateOf<Set<String>>(emptySet()) }
    var importantOnly by remember { mutableStateOf(false) }
    var selectedMarks by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var selectedCos by remember { mutableStateOf<Set<String>>(emptySet()) }
    var statusFilter by remember { mutableStateOf(QuestionBankStatusFilter.ALL) }
    var searchQuery by remember { mutableStateOf("") }

    var includeAnswers by remember { mutableStateOf(true) }
    var includeBadges by remember { mutableStateOf(true) }
    var includeCheckboxes by remember { mutableStateOf(true) }
    var includeSummaryHeader by remember { mutableStateOf(true) }
    var spaciousMode by remember { mutableStateOf(false) }

    val options = QuestionBankPdfOptions(
        customTitle = customTitle,
        groupMode = groupMode,
        selectedChapterIds = selectedChapterIds,
        includeWholeSubject = includeWholeSubject,
        selectedPriorities = selectedPriorities,
        importantOnly = importantOnly,
        selectedMarks = selectedMarks,
        selectedCos = selectedCos,
        statusFilter = statusFilter,
        searchQuery = searchQuery,
        includeAnswers = includeAnswers,
        includeBadges = includeBadges,
        includeCheckboxes = includeCheckboxes,
        includeSummaryHeader = includeSummaryHeader,
        spaciousMode = spaciousMode
    )

    val previewSections = remember(questions, chapters, checkStates, options) {
        QuestionBankPdfEngine.filterAndGroupQuestions(questions, chapters, checkStates, options)
    }
    val previewCount = previewSections.sumOf { it.questions.size }

    fun generateAndRun(action: (java.io.File) -> Unit) {
        QuestionBankPdfEngine.generatePdfFile(
            context = context,
            subjectName = subject.name,
            subjectCode = subject.code,
            questions = questions,
            chapters = chapters,
            checkStates = checkStates,
            options = options
        ).onSuccess { file ->
            action(file)
        }.onFailure { err ->
            onShowMessage(err.message ?: "Could not create PDF.")
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text("Export & Open Question Bank PDF", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (previewCount == 0) "No questions match these filters."
                        else "Ready: $previewCount question(s) in ${previewSections.size} section(s)",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (previewCount == 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                    )
                }

                OutlinedTextField(
                    value = customTitle,
                    onValueChange = { customTitle = it },
                    label = { Text("PDF Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Organize / Categorize PDF By", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    QuestionBankGroupMode.entries.forEach { mode ->
                        LumaFilterPill(
                            label = mode.shortLabel,
                            selected = groupMode == mode,
                            onClick = { groupMode = mode }
                        )
                    }
                }

                if (sortedChapters.isNotEmpty()) {
                    Text("Topics / Chapters (none = all)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        LumaFilterPill(
                            label = "Whole Subject",
                            selected = includeWholeSubject,
                            onClick = { includeWholeSubject = !includeWholeSubject }
                        )
                        sortedChapters.forEach { ch ->
                            val sel = ch.id in selectedChapterIds
                            LumaFilterPill(
                                label = "Ch ${ch.chapterNumber}",
                                selected = sel,
                                onClick = {
                                    selectedChapterIds = if (sel) selectedChapterIds - ch.id else selectedChapterIds + ch.id
                                }
                            )
                        }
                    }
                }

                Text("Priority Filter", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("High", "Medium", "Low").forEach { prio ->
                        val sel = prio in selectedPriorities
                        LumaFilterPill(
                            label = prio,
                            selected = sel,
                            onClick = {
                                selectedPriorities = if (sel) selectedPriorities - prio else selectedPriorities + prio
                            }
                        )
                    }
                    LumaFilterPill(
                        label = "★ Important",
                        selected = importantOnly,
                        onClick = { importantOnly = !importantOnly }
                    )
                }

                Text("Marks Filter", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(1, 2, 3, 4, 5, 7, 0).forEach { m ->
                        val sel = m in selectedMarks
                        LumaFilterPill(
                            label = if (m == 0) "Unmarked" else "${m}M",
                            selected = sel,
                            onClick = {
                                selectedMarks = if (sel) selectedMarks - m else selectedMarks + m
                            }
                        )
                    }
                }

                Text("CO Filter", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("CO1", "CO2", "CO3", "CO4", "CO5").forEach { co ->
                        val sel = co in selectedCos
                        LumaFilterPill(
                            label = co,
                            selected = sel,
                            onClick = {
                                selectedCos = if (sel) selectedCos - co else selectedCos + co
                            }
                        )
                    }
                }

                Text("Revision Status", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    QuestionBankStatusFilter.entries.forEach { sf ->
                        LumaFilterPill(
                            label = sf.label,
                            selected = statusFilter == sf,
                            onClick = { statusFilter = sf }
                        )
                    }
                }

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    label = { Text("Keyword / Tag Filter (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("PDF Layout Options", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    LumaFilterPill(label = "Answers", selected = includeAnswers, onClick = { includeAnswers = !includeAnswers })
                    LumaFilterPill(label = "Badges", selected = includeBadges, onClick = { includeBadges = !includeBadges })
                    LumaFilterPill(label = "Rev/Done Boxes", selected = includeCheckboxes, onClick = { includeCheckboxes = !includeCheckboxes })
                    LumaFilterPill(label = "Summary Stats", selected = includeSummaryHeader, onClick = { includeSummaryHeader = !includeSummaryHeader })
                    LumaFilterPill(label = "Write-On Space", selected = spaciousMode, onClick = { spaciousMode = !spaciousMode })
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        enabled = previewCount > 0,
                        onClick = {
                            generateAndRun { file ->
                                QuestionBankPdfEngine.sharePdf(context, file, subject.name, customTitle)
                                    .onFailure { onShowMessage("Could not share PDF.") }
                            }
                        }
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Share", maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(
                        enabled = previewCount > 0,
                        onClick = {
                            generateAndRun { file ->
                                QuestionBankPdfEngine.savePdfToDownloads(context, file)
                                    .onSuccess { onShowMessage("Saved ${file.name} to Downloads/LUMA Papers.") }
                                    .onFailure { onShowMessage("Could not save PDF to Downloads.") }
                            }
                        }
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Save PDF", maxLines = 1, softWrap = false)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = previewCount > 0,
                onClick = {
                    generateAndRun { file ->
                        QuestionBankPdfEngine.openPdf(context, file)
                            .onFailure { onShowMessage("No PDF viewer found. Use Share or Save PDF instead.") }
                    }
                }
            ) {
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp))
                Text("Open PDF", maxLines = 1, softWrap = false)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

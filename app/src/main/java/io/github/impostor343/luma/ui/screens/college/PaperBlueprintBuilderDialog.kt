package io.github.impostor343.luma.ui.screens.college

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.impostor343.luma.data.db.SubjectChapterEntity
import io.github.impostor343.luma.domain.BlueprintSection
import io.github.impostor343.luma.domain.PaperBlueprint
import io.github.impostor343.luma.ui.components.LumaDivider
import io.github.impostor343.luma.ui.components.LumaFilterPill
import io.github.impostor343.luma.ui.theme.LocalLumaColors
import java.util.UUID

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PaperBlueprintBuilderDialog(
    initial: PaperBlueprint?,
    chapters: List<SubjectChapterEntity>,
    onDismiss: () -> Unit,
    onSave: (PaperBlueprint) -> Unit
) {
    val ext = LocalLumaColors.current
    val sortedChapters = remember(chapters) { chapters.sortedBy { it.chapterNumber } }

    var name by remember { mutableStateOf(initial?.name ?: "My Custom Blueprint") }
    var description by remember { mutableStateOf(initial?.description.orEmpty()) }
    var durationText by remember { mutableStateOf((initial?.durationMinutes ?: 90).toString()) }
    var instructions by remember {
        mutableStateOf(initial?.instructions ?: "Attempt questions as directed in each section.")
    }
    var sections by remember {
        mutableStateOf(
            if (initial != null && initial.sections.isNotEmpty()) {
                initial.sections
            } else {
                listOf(
                    BlueprintSection(
                        title = "Section A — Short",
                        instruction = "Attempt all 3",
                        marksPerQuestion = 3,
                        totalQuestions = 3,
                        attemptCount = 3
                    ),
                    BlueprintSection(
                        title = "Section B — Long",
                        instruction = "Attempt any 2 of 3",
                        marksPerQuestion = 7,
                        totalQuestions = 3,
                        attemptCount = 2,
                        hasOrChoice = false
                    )
                )
            }
        )
    }

    val totalPrinted = sections.sumOf { it.printedMarks }
    val totalScoreable = sections.sumOf { it.scoreableMarks }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (initial == null || initial.isBuiltIn) "Create Paper Blueprint" else "Edit Paper Blueprint",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 500.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Scoreable: ${totalScoreable}M  •  Printed: ${totalPrinted}M  •  ${sections.size} Section(s)",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                    )
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Blueprint Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = durationText,
                        onValueChange = { durationText = it.filter { c -> c.isDigit() }.take(3) },
                        label = { Text("Minutes") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.width(108.dp)
                    )
                    OutlinedTextField(
                        value = instructions,
                        onValueChange = { instructions = it },
                        label = { Text("Paper Instructions") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                LumaDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Sections", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    FilledTonalButton(
                        onClick = {
                            sections = sections + BlueprintSection(
                                id = "sec_${UUID.randomUUID().toString().take(8)}",
                                title = "Section ${sections.size + 1}",
                                marksPerQuestion = 5,
                                totalQuestions = 2,
                                attemptCount = 2
                            )
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Add Section", maxLines = 1, softWrap = false)
                    }
                }

                sections.forEachIndexed { idx, sec ->
                    Surface(
                        color = ext.cardSoftBg,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, ext.cardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Section ${idx + 1} • ${sec.scoreableMarks}M/${sec.printedMarks}M",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        enabled = idx > 0,
                                        onClick = {
                                            val mut = sections.toMutableList()
                                            val tmp = mut[idx - 1]
                                            mut[idx - 1] = mut[idx]
                                            mut[idx] = tmp
                                            sections = mut
                                        },
                                        modifier = Modifier.size(28.dp)
                                    ) { Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Move up", modifier = Modifier.size(18.dp)) }
                                    IconButton(
                                        enabled = idx < sections.lastIndex,
                                        onClick = {
                                            val mut = sections.toMutableList()
                                            val tmp = mut[idx + 1]
                                            mut[idx + 1] = mut[idx]
                                            mut[idx] = tmp
                                            sections = mut
                                        },
                                        modifier = Modifier.size(28.dp)
                                    ) { Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Move down", modifier = Modifier.size(18.dp)) }
                                    IconButton(
                                        enabled = sections.size > 1,
                                        onClick = { sections = sections.filterIndexed { i, _ -> i != idx } },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.DeleteOutline,
                                            contentDescription = "Delete section",
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }

                            OutlinedTextField(
                                value = sec.title,
                                onValueChange = { v ->
                                    sections = sections.mapIndexed { i, s -> if (i == idx) s.copy(title = v) else s }
                                },
                                label = { Text("Section Title") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedTextField(
                                    value = sec.marksPerQuestion.toString(),
                                    onValueChange = { raw ->
                                        val m = raw.filter { it.isDigit() }.toIntOrNull() ?: 1
                                        sections = sections.mapIndexed { i, s -> if (i == idx) s.copy(marksPerQuestion = m.coerceIn(1, 50)) else s }
                                    },
                                    label = { Text("Marks/Q") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = sec.totalQuestions.toString(),
                                    onValueChange = { raw ->
                                        val t = raw.filter { it.isDigit() }.toIntOrNull() ?: 1
                                        sections = sections.mapIndexed { i, s ->
                                            if (i == idx) s.copy(
                                                totalQuestions = t.coerceIn(1, 30),
                                                attemptCount = s.attemptCount.coerceIn(1, t.coerceIn(1, 30))
                                            ) else s
                                        }
                                    },
                                    label = { Text("Total Qs") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = sec.attemptCount.toString(),
                                    onValueChange = { raw ->
                                        val a = raw.filter { it.isDigit() }.toIntOrNull() ?: 1
                                        sections = sections.mapIndexed { i, s ->
                                            if (i == idx) s.copy(attemptCount = a.coerceIn(1, s.safeTotal)) else s
                                        }
                                    },
                                    label = { Text("Attempt") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                LumaFilterPill(
                                    label = if (sec.hasOrChoice) "OR Choice: ON" else "OR Choice: OFF",
                                    selected = sec.hasOrChoice,
                                    onClick = {
                                        sections = sections.mapIndexed { i, s -> if (i == idx) s.copy(hasOrChoice = !s.hasOrChoice) else s }
                                    }
                                )
                                listOf("ANY", "High", "Medium", "Low").forEach { prio ->
                                    LumaFilterPill(
                                        label = if (prio == "ANY") "Any Prio" else prio,
                                        selected = sec.priorityBias.equals(prio, true),
                                        onClick = {
                                            sections = sections.mapIndexed { i, s -> if (i == idx) s.copy(priorityBias = prio) else s }
                                        }
                                    )
                                }
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                listOf("", "CO1", "CO2", "CO3", "CO4", "CO5").forEach { co ->
                                    LumaFilterPill(
                                        label = co.ifBlank { "Any CO" },
                                        selected = sec.requiredCo.equals(co, true),
                                        onClick = {
                                            sections = sections.mapIndexed { i, s -> if (i == idx) s.copy(requiredCo = co) else s }
                                        }
                                    )
                                }
                            }

                            if (sortedChapters.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    LumaFilterPill(
                                        label = "All Ch",
                                        selected = sec.allowedChapterIds.isEmpty(),
                                        onClick = {
                                            sections = sections.mapIndexed { i, s -> if (i == idx) s.copy(allowedChapterIds = emptySet()) else s }
                                        }
                                    )
                                    sortedChapters.forEach { ch ->
                                        val sel = ch.id in sec.allowedChapterIds
                                        LumaFilterPill(
                                            label = "Ch ${ch.chapterNumber}",
                                            selected = sel,
                                            onClick = {
                                                val nextSet = if (sel) sec.allowedChapterIds - ch.id else sec.allowedChapterIds + ch.id
                                                sections = sections.mapIndexed { i, s -> if (i == idx) s.copy(allowedChapterIds = nextSet) else s }
                                            }
                                        )
                                    }
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedTextField(
                                    value = sec.requiredTag,
                                    onValueChange = { v ->
                                        sections = sections.mapIndexed { i, s -> if (i == idx) s.copy(requiredTag = v) else s }
                                    },
                                    label = { Text("Tag filter (e.g. PYQ)") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = sec.instruction,
                                    onValueChange = { v ->
                                        sections = sections.mapIndexed { i, s -> if (i == idx) s.copy(instruction = v) else s }
                                    },
                                    label = { Text("Instruction") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank() && sections.isNotEmpty(),
                onClick = {
                    val savedId = if (initial == null || initial.isBuiltIn) {
                        "bp_${UUID.randomUUID().toString().take(8)}"
                    } else {
                        initial.id
                    }
                    onSave(
                        PaperBlueprint(
                            id = savedId,
                            name = name.trim(),
                            description = description.trim(),
                            durationMinutes = (durationText.toIntOrNull() ?: 90).coerceIn(10, 360),
                            instructions = instructions.trim(),
                            sections = sections,
                            isBuiltIn = false,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                }
            ) {
                Text("Save Blueprint")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

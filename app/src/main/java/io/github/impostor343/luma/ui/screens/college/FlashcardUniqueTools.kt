package io.github.impostor343.luma.ui.screens.college

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.impostor343.luma.domain.ClozePart
import io.github.impostor343.luma.domain.FlashcardSmartEngine
import io.github.impostor343.luma.domain.RecallGradeResult
import io.github.impostor343.luma.ui.components.LumaDivider
import io.github.impostor343.luma.ui.components.LumaPillBadge
import io.github.impostor343.luma.ui.theme.LocalLumaColors

private data class ScratchStroke(
    val points: List<Offset>,
    val color: Color,
    val widthPx: Float
)

/**
 * Lightweight offline touch-drawing scratchpad dialog for sketching trees,
 * ER diagrams, equations, or state tables while studying a flashcard.
 */
@Composable
internal fun FlashcardScratchpadDialog(
    questionTitle: String,
    onDismiss: () -> Unit
) {
    val ext = LocalLumaColors.current
    val inkColors = listOf(
        MaterialTheme.colorScheme.onSurface,
        MaterialTheme.colorScheme.primary,
        ext.danger,
        ext.success,
        ext.warning
    )
    var selectedColor by remember { mutableStateOf(inkColors.first()) }
    var strokes by remember { mutableStateOf<List<ScratchStroke>>(emptyList()) }
    var activePoints by remember { mutableStateOf<List<Offset>>(emptyList()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Rough Work Pad", fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    IconButton(
                        enabled = strokes.isNotEmpty(),
                        onClick = { strokes = strokes.dropLast(1) },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Undo stroke", modifier = Modifier.size(18.dp))
                    }
                    IconButton(
                        enabled = strokes.isNotEmpty() || activePoints.isNotEmpty(),
                        onClick = {
                            strokes = emptyList()
                            activePoints = emptyList()
                        },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Clear canvas", modifier = Modifier.size(18.dp))
                    }
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = questionTitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    inkColors.forEach { c ->
                        val active = c == selectedColor
                        Surface(
                            shape = CircleShape,
                            color = c,
                            border = BorderStroke(if (active) 3.dp else 1.dp, if (active) MaterialTheme.colorScheme.primary else ext.cardBorder),
                            modifier = Modifier
                                .size(if (active) 28.dp else 24.dp)
                                .clickable { selectedColor = c }
                        ) {}
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = "${strokes.size} strokes",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = ext.cardSoftBg,
                    border = BorderStroke(1.2.dp, ext.cardBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(270.dp)
                ) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(selectedColor) {
                                detectDragGestures(
                                    onDragStart = { start ->
                                        activePoints = listOf(start)
                                    },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        activePoints = activePoints + change.position
                                    },
                                    onDragEnd = {
                                        if (activePoints.size >= 2) {
                                            strokes = strokes + ScratchStroke(activePoints, selectedColor, 5.5f)
                                        }
                                        activePoints = emptyList()
                                    },
                                    onDragCancel = {
                                        activePoints = emptyList()
                                    }
                                )
                            }
                    ) {
                        val gridColor = Color.Gray.copy(alpha = 0.14f)
                        val step = 36f
                        var gx = step
                        while (gx < size.width) {
                            drawLine(gridColor, Offset(gx, 0f), Offset(gx, size.height), strokeWidth = 1f)
                            gx += step
                        }
                        var gy = step
                        while (gy < size.height) {
                            drawLine(gridColor, Offset(0f, gy), Offset(size.width, gy), strokeWidth = 1f)
                            gy += step
                        }
                        val allStrokes = if (activePoints.size >= 2) {
                            strokes + ScratchStroke(activePoints, selectedColor, 5.5f)
                        } else strokes
                        allStrokes.forEach { st ->
                            val path = Path().apply {
                                val first = st.points.first()
                                moveTo(first.x, first.y)
                                st.points.drop(1).forEach { pt -> lineTo(pt.x, pt.y) }
                            }
                            drawPath(
                                path = path,
                                color = st.color,
                                style = Stroke(
                                    width = st.widthPx,
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round
                                )
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
}

/**
 * Active-recall typing + offline keyword-match grader shown inside the flashcard dialog.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RecallWriteCheckDialog(
    questionText: String,
    referenceAnswer: String,
    onDismiss: () -> Unit,
    onApplySuggestedRating: (String) -> Unit
) {
    val ext = LocalLumaColors.current
    var draft by remember { mutableStateOf("") }
    var grade by remember { mutableStateOf<RecallGradeResult?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Active Recall Check", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = questionText,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold
                )
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    label = { Text("Write key points from memory...") },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        grade = FlashcardSmartEngine.scoreRecall(draft, referenceAnswer)
                    },
                    enabled = draft.isNotBlank(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Grading, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Check My Recall")
                }

                grade?.let { res ->
                    val scoreColor = when {
                        res.scorePercent >= 70 -> ext.success
                        res.scorePercent >= 35 -> ext.warning
                        else -> ext.danger
                    }
                    LumaDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${res.scorePercent}% Match",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = scoreColor
                        )
                        LumaPillBadge(
                            label = "Suggest: ${res.suggestedRating}",
                            color = scoreColor
                        )
                    }
                    Text(
                        text = res.verdict,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (res.matchedKeywords.isNotEmpty()) {
                        Text("Hit Keywords", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = ext.success)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            res.matchedKeywords.forEach { kw ->
                                LumaPillBadge(label = "✓ $kw", color = ext.success)
                            }
                        }
                    }
                    if (res.missedKeywords.isNotEmpty()) {
                        Text("Missed Keywords", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = ext.danger)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            res.missedKeywords.forEach { kw ->
                                LumaPillBadge(label = kw, color = ext.danger)
                            }
                        }
                    }
                    FilledTonalButton(
                        onClick = {
                            onApplySuggestedRating(res.suggestedRating)
                            onDismiss()
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Apply \"${res.suggestedRating}\" & Next Card")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

/**
 * Interactive fill-in-the-blank view for an answer: tap any blank pill to reveal that term.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun InteractiveClozeAnswerView(
    parts: List<ClozePart>,
    revealedIndices: Set<Int>,
    fontScaleMultiplier: Float,
    onRevealBlank: (Int) -> Unit,
    onRevealAll: () -> Unit
) {
    val ext = LocalLumaColors.current
    val totalBlanks = remember(parts) { parts.count { it.isBlank } }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "TAP BLANKS (${revealedIndices.size}/$totalBlanks revealed)",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (revealedIndices.size < totalBlanks) {
                TextButton(
                    onClick = onRevealAll,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                ) {
                    Text("Reveal All", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false)
                }
            }
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            parts.forEach { part ->
                if (!part.isBlank) {
                    val tokens = part.text.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
                    tokens.forEach { tok ->
                        Text(
                            text = tok,
                            fontSize = (15f * fontScaleMultiplier).sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                } else {
                    val isRevealed = part.blankIndex in revealedIndices
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (isRevealed) ext.success.copy(alpha = 0.16f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                        border = BorderStroke(
                            1.dp,
                            if (isRevealed) ext.success.copy(alpha = 0.5f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                        ),
                        modifier = Modifier.clickable {
                            if (!isRevealed) onRevealBlank(part.blankIndex)
                        }
                    ) {
                        Text(
                            text = if (isRevealed) part.text else "_____",
                            fontSize = (14.5f * fontScaleMultiplier).sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isRevealed) ext.success else MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Interactive rubric checklist that splits a long answer into checkable recalled points.
 */
@Composable
internal fun AnswerRubricChecklistView(
    points: List<String>,
    checkedIndices: Set<Int>,
    fontScaleMultiplier: Float,
    onTogglePoint: (Int) -> Unit
) {
    val ext = LocalLumaColors.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "SELF-CHECK RUBRIC",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(6.dp))
            LumaPillBadge(
                label = "${checkedIndices.size} / ${points.size} Recalled",
                color = if (checkedIndices.size == points.size && points.isNotEmpty()) ext.success else MaterialTheme.colorScheme.primary
            )
        }
        points.forEachIndexed { idx, pt ->
            val checked = idx in checkedIndices
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (checked) ext.success.copy(alpha = 0.10f) else MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                border = BorderStroke(0.8.dp, if (checked) ext.success.copy(alpha = 0.45f) else ext.cardBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onTogglePoint(idx) }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (checked) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
                        contentDescription = null,
                        tint = if (checked) ext.success else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = pt,
                        fontSize = (14.5f * fontScaleMultiplier).sp,
                        lineHeight = (20f * fontScaleMultiplier).sp,
                        color = if (checked) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

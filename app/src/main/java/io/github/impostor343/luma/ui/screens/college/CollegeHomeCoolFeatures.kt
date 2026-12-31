package io.github.impostor343.luma.ui.screens.college

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.impostor343.luma.data.db.AttendanceRecordEntity
import io.github.impostor343.luma.data.db.SubjectChapterEntity
import io.github.impostor343.luma.data.db.SubjectEntity
import io.github.impostor343.luma.data.db.SubjectQuestionEntity
import io.github.impostor343.luma.data.db.TimetableLectureEntity
import io.github.impostor343.luma.domain.AttendanceCalculator
import io.github.impostor343.luma.domain.AttendanceSummary
import io.github.impostor343.luma.ui.components.LumaCard
import io.github.impostor343.luma.ui.components.LumaPillBadge
import io.github.impostor343.luma.ui.components.rememberReducedMotion
import io.github.impostor343.luma.ui.theme.LocalLumaColors
import io.github.impostor343.luma.ui.theme.MonoFontFamily
import io.github.impostor343.luma.ui.theme.parseHexColor
import kotlinx.coroutines.delay
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/**
 * Interactive "What-If Skip Day" Simulator backed by real [AttendanceCalculator.simulateSkipDay].
 * Zero background timers — recomputes only when user toggles day offset or attendance changes.
 */
@Composable
fun SkipDaySimulatorCard(
    subjects: List<SubjectEntity>,
    records: List<AttendanceRecordEntity>,
    lectures: List<TimetableLectureEntity>,
    thresholdPercent: Int,
    today: LocalDate,
    modifier: Modifier = Modifier
) {
    val ext = LocalLumaColors.current
    val reducedMotion = rememberReducedMotion()
    var dayOffset by remember { mutableIntStateOf(1) }
    var expanded by remember { mutableStateOf(false) }

    val targetDate = remember(today, dayOffset) { today.plusDays(dayOffset.toLong()) }
    val plan = remember(subjects, records, lectures, thresholdPercent, today, targetDate) {
        AttendanceCalculator.simulateSkipDay(
            subjects = subjects,
            records = records,
            lectures = lectures,
            thresholdPercent = thresholdPercent,
            today = today,
            targetDate = targetDate
        )
    }

    val accent = when {
        plan.totalScheduledLectures == 0 -> ext.dustyBlue
        plan.isSafeToSkipAll -> ext.success
        else -> ext.danger
    }
    val delta = plan.overallAfter.percentage - plan.overallBefore.percentage
    val dayShort = targetDate.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())

    LumaCard(
        contentPadding = PaddingValues(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("home_skip_simulator_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (plan.isSafeToSkipAll || plan.totalScheduledLectures == 0)
                            Icons.Rounded.VerifiedUser else Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Column {
                    Text(
                        text = "What-If Skip Simulator",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "$dayShort • ${plan.totalScheduledLectures} class${if (plan.totalScheduledLectures == 1) "" else "es"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            LumaPillBadge(
                label = when {
                    plan.totalScheduledLectures == 0 -> "Free Day"
                    plan.isSafeToSkipAll -> "Safe"
                    else -> "Risk"
                },
                color = accent
            )
        }

        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(1 to "Tomorrow", 2 to "+2 Days", 3 to "+3 Days").forEach { (offset, label) ->
                val active = dayOffset == offset
                Surface(
                    onClick = { dayOffset = offset },
                    shape = RoundedCornerShape(12.dp),
                    color = if (active) accent.copy(alpha = 0.16f) else ext.cardSoftBg,
                    border = BorderStroke(
                        if (active) 1.dp else 0.7.dp,
                        if (active) accent.copy(alpha = 0.65f) else ext.cardBorder
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp)) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = if (active) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        if (plan.totalScheduledLectures > 0) {
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(accent.copy(alpha = 0.08f))
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${String.format(Locale.US, "%.1f%%", plan.overallBefore.percentage)}  →  ${String.format(Locale.US, "%.1f%%", plan.overallAfter.percentage)}",
                        style = MaterialTheme.typography.titleSmall.copy(fontFamily = MonoFontFamily),
                        fontWeight = FontWeight.Bold,
                        color = accent
                    )
                    Text(
                        text = String.format(Locale.US, "%.1f%% impact • Tap for subjects", delta),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Collapse subject impact" else "Expand subject impact",
                    tint = accent
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = if (reducedMotion) fadeIn(tween(0)) else expandVertically(tween(220)) + fadeIn(tween(180)),
                exit = if (reducedMotion) fadeOut(tween(0)) else shrinkVertically(tween(180)) + fadeOut(tween(140))
            ) {
                Column(
                    modifier = Modifier.padding(top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    plan.subjectImpacts.forEach { impact ->
                        val risk = impact.after.isBelowThreshold
                        val rowColor = if (risk) ext.danger else ext.success
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(ext.cardSoftBg)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = impact.subject.name,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "-${impact.lecturesSkipped} lecture${if (impact.lecturesSkipped == 1) "" else "s"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = "${String.format(Locale.US, "%.0f%%", impact.before.percentage)} → ${String.format(Locale.US, "%.0f%%", impact.after.percentage)}",
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                                fontWeight = FontWeight.Bold,
                                color = rowColor
                            )
                        }
                    }
                }
            }
        } else {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "No lectures scheduled for $dayShort — enjoy the breather or revise a weak chapter.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * Battery-friendly Study Focus / Pomodoro Timer.
 * Only ticks once per second while actively running on screen; uses epoch-millis end time so drift is impossible.
 */
@Composable
fun StudyFocusTimerCard(
    subjects: List<SubjectEntity>,
    onSessionFinished: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalLumaColors.current
    val haptic = LocalHapticFeedback.current
    val reducedMotion = rememberReducedMotion()
    val presets = remember { listOf(15, 25, 45, 60) }

    var selectedMinutes by remember { mutableIntStateOf(25) }
    var selectedSubjectId by remember { mutableStateOf<String?>(null) }
    var isRunning by remember { mutableStateOf(false) }
    var remainingSeconds by remember { mutableIntStateOf(selectedMinutes * 60) }
    var endTimeMillis by remember { mutableLongStateOf(0L) }

    LaunchedEffect(isRunning, endTimeMillis) {
        if (!isRunning) return@LaunchedEffect
        while (isRunning) {
            val leftMs = (endTimeMillis - System.currentTimeMillis()).coerceAtLeast(0L)
            val leftSec = ((leftMs + 999L) / 1000L).toInt()
            remainingSeconds = leftSec
            if (leftSec <= 0) {
                isRunning = false
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                val subName = subjects.firstOrNull { it.id == selectedSubjectId }?.name
                onSessionFinished(
                    if (subName != null) "Focus complete: $selectedMinutes min on $subName!"
                    else "Focus session complete ($selectedMinutes min)!"
                )
                remainingSeconds = selectedMinutes * 60
                break
            }
            delay(1_000L)
        }
    }

    val totalSec = (selectedMinutes * 60).coerceAtLeast(1)
    val progressTarget = ((totalSec - remainingSeconds).toFloat() / totalSec.toFloat()).coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = progressTarget,
        animationSpec = if (reducedMotion) tween(0) else tween(320),
        label = "focus_timer_progress"
    )
    val timerAccent = if (isRunning) ext.teal else ext.subtleLavender
    val formatted = remember(remainingSeconds) {
        String.format(Locale.US, "%02d:%02d", remainingSeconds / 60, remainingSeconds % 60)
    }

    LumaCard(
        contentPadding = PaddingValues(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("home_focus_timer_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(timerAccent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Timer,
                        contentDescription = null,
                        tint = timerAccent,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Column {
                    Text(
                        text = "Focus Timer",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (isRunning) "Running • Screen timer only" else "Pick duration & lock in",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Text(
                text = formatted,
                style = MaterialTheme.typography.headlineSmall.copy(fontFamily = MonoFontFamily),
                fontWeight = FontWeight.ExtraBold,
                color = timerAccent
            )
        }

        Spacer(Modifier.height(10.dp))

        LinearProgressIndicator(
            progress = { animatedProgress },
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(99.dp)),
            color = timerAccent,
            trackColor = timerAccent.copy(alpha = 0.14f)
        )

        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            presets.forEach { mins ->
                val active = selectedMinutes == mins
                Surface(
                    onClick = {
                        if (!isRunning) {
                            selectedMinutes = mins
                            remainingSeconds = mins * 60
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    color = if (active) timerAccent.copy(alpha = 0.16f) else ext.cardSoftBg,
                    border = BorderStroke(
                        if (active) 1.dp else 0.6.dp,
                        if (active) timerAccent.copy(alpha = 0.6f) else ext.cardBorder
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 38.dp)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 7.dp)) {
                        Text(
                            text = "${mins}m",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = if (active) timerAccent else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        if (subjects.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    val active = selectedSubjectId == null
                    FilterChip(
                        selected = active,
                        onClick = { selectedSubjectId = null },
                        label = { Text("General", maxLines = 1) }
                    )
                }
                items(subjects.take(8), key = { "focus_sub_${it.id}" }) { sub ->
                    val active = selectedSubjectId == sub.id
                    FilterChip(
                        selected = active,
                        onClick = { selectedSubjectId = if (active) null else sub.id },
                        label = {
                            Text(
                                text = sub.code.ifBlank { sub.name.take(10) },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = {
                    if (isRunning) {
                        val leftMs = (endTimeMillis - System.currentTimeMillis()).coerceAtLeast(0L)
                        remainingSeconds = ((leftMs + 999L) / 1000L).toInt().coerceAtLeast(1)
                        isRunning = false
                    } else {
                        endTimeMillis = System.currentTimeMillis() + remainingSeconds * 1000L
                        isRunning = true
                    }
                },
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = timerAccent),
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp)
            ) {
                Icon(
                    imageVector = if (isRunning) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(if (isRunning) "Pause" else "Start Focus", fontWeight = FontWeight.Bold)
            }
            OutlinedButton(
                onClick = {
                    isRunning = false
                    remainingSeconds = selectedMinutes * 60
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Reset timer", modifier = Modifier.size(20.dp))
            }
        }
    }
}

/**
 * Compact 7-day Weekly Lecture Load Chart + Syllabus Vault Readiness card.
 * Zero continuous animations — bars settle once on appearance with a crisp spring.
 */
@Composable
fun WeeklyLoadAndVaultCard(
    lectures: List<TimetableLectureEntity>,
    chapters: List<SubjectChapterEntity>,
    questions: List<SubjectQuestionEntity>,
    actualExamPapersCount: Int,
    todayDow: Int,
    onOpenTimetable: () -> Unit,
    onOpenSubjects: () -> Unit,
    onOpenExamPapersHub: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalLumaColors.current
    val reducedMotion = rememberReducedMotion()
    val countsByDay = remember(lectures) {
        (1..7).map { dow -> dow to lectures.count { it.dayOfWeek == dow } }
    }
    val maxCount = remember(countsByDay) { countsByDay.maxOfOrNull { it.second }?.coerceAtLeast(1) ?: 1 }
    val revisedChapters = remember(chapters) { chapters.count { it.isRevised } }
    val chapterProgress = if (chapters.isNotEmpty()) revisedChapters.toFloat() / chapters.size.toFloat() else 0f
    val animChapter by animateFloatAsState(
        targetValue = chapterProgress,
        animationSpec = if (reducedMotion) tween(0) else spring(stiffness = Spring.StiffnessMediumLow),
        label = "chapter_readiness"
    )

    LumaCard(
        contentPadding = PaddingValues(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("home_weekly_load_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Weekly Lecture Load",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            TextButton(onClick = onOpenTimetable) {
                Text("Schedule")
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(86.dp)
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            countsByDay.forEach { (dow, count) ->
                val isToday = dow == todayDow
                val barFraction = if (count == 0) 0.10f else (count.toFloat() / maxCount.toFloat()).coerceIn(0.18f, 1f)
                val barColor = when {
                    isToday -> ext.teal
                    count == 0 -> MaterialTheme.colorScheme.surfaceVariant
                    else -> ext.dustyBlue
                }
                val label = DayOfWeek.of(dow).getDisplayName(TextStyle.NARROW, Locale.getDefault())
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onOpenTimetable() },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom
                ) {
                    Text(
                        text = if (count > 0) "$count" else "·",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                        fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                        color = if (isToday) ext.teal else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.72f)
                            .height((44f * barFraction).dp)
                            .clip(RoundedCornerShape(topStart = 7.dp, topEnd = 7.dp, bottomStart = 3.dp, bottomEnd = 3.dp))
                            .background(barColor.copy(alpha = if (isToday) 1f else if (count > 0) 0.78f else 0.6f))
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (isToday) FontWeight.ExtraBold else FontWeight.Medium,
                        color = if (isToday) ext.teal else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        HorizontalDivider(
            modifier = Modifier.padding(vertical = 12.dp),
            color = ext.divider
        )

        // Syllabus & Vault Readiness Snapshot
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Study Vault Readiness",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (chapters.isNotEmpty()) "$revisedChapters/${chapters.size} revised" else "0 chapters",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                    fontWeight = FontWeight.Bold,
                    color = ext.subtleLavender
                )
            }
            LinearProgressIndicator(
                progress = { animChapter },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(RoundedCornerShape(99.dp)),
                color = ext.subtleLavender,
                trackColor = ext.subtleLavender.copy(alpha = 0.14f)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                VaultMiniPill(
                    label = "Chapters",
                    value = "${chapters.size}",
                    icon = Icons.AutoMirrored.Rounded.MenuBook,
                    color = ext.subtleLavender,
                    onClick = onOpenSubjects,
                    modifier = Modifier.weight(1f)
                )
                VaultMiniPill(
                    label = "Questions",
                    value = "${questions.size}",
                    icon = Icons.Rounded.Quiz,
                    color = ext.mutedOrange,
                    onClick = onOpenSubjects,
                    modifier = Modifier.weight(1f)
                )
                VaultMiniPill(
                    label = "Papers",
                    value = "$actualExamPapersCount",
                    icon = Icons.Rounded.Description,
                    color = ext.starGold,
                    onClick = onOpenExamPapersHub,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun VaultMiniPill(
    label: String,
    value: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    color: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = color.copy(alpha = 0.10f),
        border = BorderStroke(0.7.dp, color.copy(alpha = 0.25f)),
        modifier = modifier.defaultMinSize(minHeight = 48.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
            Column {
                Text(
                    text = value,
                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = MonoFontFamily),
                    fontWeight = FontWeight.Bold,
                    color = color,
                    maxLines = 1
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * Interactive Attendance Goal Calculator dialog (no DB writes).
 * Lets students test "Attend next X" and "Bunk next Y" instantly.
 */
@Composable
fun AttendanceGoalCalcDialog(
    overall: AttendanceSummary,
    thresholdPercent: Int,
    onDismiss: () -> Unit
) {
    val ext = LocalLumaColors.current
    var extraAttend by remember { mutableIntStateOf(0) }
    var extraSkip by remember { mutableIntStateOf(0) }

    val projected = remember(overall, extraAttend, extraSkip, thresholdPercent) {
        AttendanceCalculator.calculateCounts(
            attended = overall.attended + extraAttend,
            absent = overall.absent + extraSkip,
            cancelledOrHoliday = overall.cancelledOrHoliday,
            thresholdPercent = thresholdPercent
        )
    }
    val statusColor = when {
        projected.totalConducted == 0 -> MaterialTheme.colorScheme.primary
        projected.isBelowThreshold -> ext.danger
        projected.isNearThreshold -> ext.warning
        else -> ext.success
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            border = BorderStroke(1.dp, ext.cardBorder)
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Calculate, contentDescription = null, tint = ext.teal)
                        Text(
                            text = "Attendance Goal Calculator",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close calculator")
                    }
                }

                // Result Card
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = statusColor.copy(alpha = 0.11f),
                    border = BorderStroke(1.dp, statusColor.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = if (projected.totalConducted > 0)
                                String.format(Locale.US, "%.1f%%", projected.percentage)
                            else "--%",
                            style = MaterialTheme.typography.displaySmall.copy(fontFamily = MonoFontFamily),
                            fontWeight = FontWeight.ExtraBold,
                            color = statusColor
                        )
                        Text(
                            text = "${projected.attended} / ${projected.totalConducted} conducted • Target $thresholdPercent%",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = AttendanceCalculator.smartBunkActionText(projected),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = statusColor
                        )
                    }
                }

                GoalStepperRow(
                    label = "Attend next lectures",
                    value = extraAttend,
                    accent = ext.success,
                    onDecrement = { if (extraAttend > 0) extraAttend-- },
                    onIncrement = { if (extraAttend < 60) extraAttend++ }
                )

                GoalStepperRow(
                    label = "Skip next lectures",
                    value = extraSkip,
                    accent = ext.danger,
                    onDecrement = { if (extraSkip > 0) extraSkip-- },
                    onIncrement = { if (extraSkip < 60) extraSkip++ }
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            extraAttend = 0
                            extraSkip = 0
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("Reset")
                    }
                    Button(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ext.teal),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("Done", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun GoalStepperRow(
    label: String,
    value: Int,
    accent: Color,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit
) {
    val ext = LocalLumaColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ext.cardSoftBg)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            IconButton(onClick = onDecrement) {
                Icon(Icons.Rounded.RemoveCircleOutline, contentDescription = "Decrease $label", tint = accent)
            }
            Text(
                text = "+$value",
                style = MaterialTheme.typography.titleSmall.copy(fontFamily = MonoFontFamily),
                fontWeight = FontWeight.Bold,
                color = accent,
                modifier = Modifier.widthIn(min = 34.dp)
            )
            IconButton(onClick = onIncrement) {
                Icon(Icons.Rounded.AddCircleOutline, contentDescription = "Increase $label", tint = accent)
            }
        }
    }
}

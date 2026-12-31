package io.github.impostor343.luma.ui.screens.college

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Assignment
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.impostor343.luma.data.db.CalendarEventEntity
import io.github.impostor343.luma.data.db.SubjectChapterEntity
import io.github.impostor343.luma.data.db.SubjectEntity
import io.github.impostor343.luma.data.db.SubjectQuestionEntity
import io.github.impostor343.luma.data.db.TimetableLectureEntity
import io.github.impostor343.luma.data.model.AttendanceStatus
import io.github.impostor343.luma.data.model.EventCategory
import io.github.impostor343.luma.domain.AttendanceCalculator
import io.github.impostor343.luma.domain.ExamPrepScheduleEngine
import io.github.impostor343.luma.domain.LumaTime
import io.github.impostor343.luma.domain.SubjectAttendanceSummary
import io.github.impostor343.luma.sync.LumaCollegeConnectionStatus
import io.github.impostor343.luma.sync.LumaCollegeSyncOverviewState
import io.github.impostor343.luma.ui.LumaUiState
import io.github.impostor343.luma.ui.components.LumaCard
import io.github.impostor343.luma.ui.components.LumaPillBadge
import io.github.impostor343.luma.ui.components.rememberReducedMotion
import io.github.impostor343.luma.ui.theme.LocalLumaColors
import io.github.impostor343.luma.ui.theme.MonoFontFamily
import io.github.impostor343.luma.ui.theme.parseHexColor
import io.github.impostor343.luma.widgets.AgendaWidgetClassifier
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.util.Locale

@Composable
fun CollegeHomeDashboard(
    state: LumaUiState,
    syncState: LumaCollegeSyncOverviewState,
    onOpenTimetable: () -> Unit,
    onOpenSubjects: () -> Unit,
    onOpenExams: () -> Unit,
    onOpenResults: () -> Unit,
    onOpenImport: () -> Unit,
    onOpenExamPapersHub: () -> Unit,
    onOpenWidgets: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSemesters: () -> Unit,
    onOpenSearch: () -> Unit,
    onAddCollegeEvent: () -> Unit,
    onOpenSubjectVault: (String) -> Unit,
    onOpenLecture: (String, String) -> Unit,
    onOpenEvent: (CalendarEventEntity) -> Unit,
    onQuickMarkAttendance: (semesterId: String, subjectId: String, lectureId: String, dateIso: String, status: AttendanceStatus) -> Unit,
    chapters: List<SubjectChapterEntity> = emptyList(),
    questions: List<SubjectQuestionEntity> = emptyList(),
    actualExamPapersCount: Int = 0,
    onShowMessage: (String) -> Unit = {}
) {
    val ext = LocalLumaColors.current
    val reducedMotion = rememberReducedMotion()
    var showGoalCalc by remember { mutableStateOf(false) }
    val today = remember(state.todayIso) { runCatching { LocalDate.parse(state.todayIso) }.getOrElse { LocalDate.now() } }
    var nowMinute by remember { mutableIntStateOf(LocalTime.now(LumaTime.zone()).let { it.hour * 60 + it.minute }) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L)
            val t = LocalTime.now(LumaTime.zone())
            nowMinute = t.hour * 60 + t.minute
        }
    }
    val greeting = remember(nowMinute) {
        when (nowMinute / 60) {
            in 4..11 -> "Good morning"
            in 12..16 -> "Good afternoon"
            else -> "Good evening"
        }
    }

    val activeSemester = state.activeSemester
    val threshold = activeSemester?.attendanceThresholdPercent ?: 75
    val subjectsById = remember(state.activeSubjects) { state.activeSubjects.associateBy { it.id } }

    val overall = remember(state.activeSubjects, state.activeAttendance, threshold, state.todayIso) {
        AttendanceCalculator.calculateOverall(
            subjects = state.activeSubjects,
            records = state.activeAttendance,
            thresholdPercent = threshold,
            todayIso = state.todayIso
        )
    }

    val todayDow = today.dayOfWeek.value
    val todayLectures = remember(state.activeLectures, todayDow) {
        state.activeLectures
            .filter { it.dayOfWeek == todayDow }
            .sortedWith(compareBy({ it.startTimeMinutes }, { it.lectureNumber }))
    }
    val todayAttByLecture = remember(state.activeAttendance, state.todayIso) {
        state.activeAttendance.filter { it.dateIso == state.todayIso }.associateBy { it.lectureId }
    }

    val currentOrNextLecture = remember(todayLectures, nowMinute, todayAttByLecture) {
        todayLectures.firstOrNull { nowMinute in it.startTimeMinutes..it.endTimeMinutes }
            ?: todayLectures.firstOrNull { it.startTimeMinutes > nowMinute }
            ?: todayLectures.firstOrNull { todayAttByLecture[it.id] == null }
    }

    // Strictly College-only upcoming events (no personal/non-college Luma calendar entries!)
    val upcomingCollegeEvents = remember(state.events, state.todayIso, activeSemester) {
        state.events
            .filter { evt ->
                AgendaWidgetClassifier.isCollegeEvent(evt) &&
                    !ExamPrepScheduleEngine.isExamPrepEventId(evt.id) &&
                    !evt.isCompleted &&
                    evt.dateIso >= state.todayIso &&
                    (activeSemester == null || evt.semesterId == null || evt.semesterId == activeSemester.id)
            }
            .sortedWith(compareBy({ it.dateIso }, { it.startTimeMinutes ?: 9999 }))
            .take(5)
    }

    val belowTargetSubjects = remember(state.subjectAttendances) {
        state.subjectAttendances
            .filter { it.summary.totalConducted > 0 && it.summary.isBelowThreshold }
            .sortedBy { it.summary.percentage }
    }
    val sortedSubjects = remember(state.subjectAttendances) {
        state.subjectAttendances.sortedWith(
            compareBy<SubjectAttendanceSummary>(
                { !(it.summary.totalConducted > 0 && it.summary.isBelowThreshold) },
                { if (it.summary.totalConducted == 0) 999.0 else it.summary.percentage }
            )
        )
    }

    // Semester progress calculation (when valid start/end dates exist)
    val semesterProgress = remember(activeSemester, today) {
        val sem = activeSemester ?: return@remember null
        val start = runCatching { LocalDate.parse(sem.startDateIso) }.getOrNull() ?: return@remember null
        val end = runCatching { LocalDate.parse(sem.endDateIso) }.getOrNull() ?: return@remember null
        val totalDays = ChronoUnit.DAYS.between(start, end).coerceAtLeast(1L)
        val elapsedDays = ChronoUnit.DAYS.between(start, today).coerceIn(0L, totalDays)
        val remainingDays = ChronoUnit.DAYS.between(today, end).coerceAtLeast(0L)
        val totalWeeks = ((totalDays + 6L) / 7L).coerceAtLeast(1L)
        val currentWeek = ((elapsedDays / 7L) + 1L).coerceIn(1L, totalWeeks)
        Triple(elapsedDays.toFloat() / totalDays.toFloat(), "Week $currentWeek of $totalWeeks", remainingDays)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 760.dp)
            .testTag("college_home_dashboard"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Greeting & Semester Banner
        item(key = "home_greeting") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "$greeting • " +
                            today.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, Locale.getDefault()) +
                            ", " + today.month.getDisplayName(java.time.format.TextStyle.SHORT, Locale.getDefault()) +
                            " ${today.dayOfMonth}",
                        style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 0.4.sp),
                        color = ext.teal,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = activeSemester?.name ?: "College Hub",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    onClick = onOpenSemesters,
                    shape = RoundedCornerShape(14.dp),
                    color = if (ext.isDark) Color(0xFF172554).copy(alpha = 0.72f) else ext.teal.copy(alpha = 0.11f),
                    border = BorderStroke(
                        0.9.dp,
                        if (ext.isDark) Color(0xFF38BDF8).copy(alpha = 0.34f) else ext.teal.copy(alpha = 0.32f)
                    ),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            Icons.Rounded.School,
                            contentDescription = "Switch semester",
                            tint = if (ext.isDark) Color(0xFF7DD3FC) else ext.teal,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (activeSemester != null) "Terms" else "Setup",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (ext.isDark) Color(0xFFE0F2FE) else ext.teal,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // 2. Attendance Overview Hero Card with Progress Bar & Target Marker
        item(key = "home_attendance_hero") {
            val pctFloat = if (overall.totalConducted > 0) {
                (overall.percentage / 100.0).toFloat().coerceIn(0f, 1f)
            } else 0f
            val animatedPct by animateFloatAsState(
                targetValue = pctFloat,
                animationSpec = if (reducedMotion) tween(0) else tween(durationMillis = 480),
                label = "attendance_bar"
            )
            val statusColor = when {
                overall.totalConducted == 0 -> MaterialTheme.colorScheme.primary
                overall.isBelowThreshold -> ext.danger
                overall.isNearThreshold -> ext.warning
                else -> ext.success
            }
            val actionText = when {
                activeSemester == null -> "Create a semester or run AI Import to start tracking"
                overall.totalConducted == 0 -> "Mark your first lecture to unlock skip & recovery math"
                overall.isBelowThreshold && overall.lecturesNeededToRecover == Int.MAX_VALUE -> "100% target missed for this term"
                overall.isBelowThreshold -> "Attend next ${overall.lecturesNeededToRecover} lecture${if (overall.lecturesNeededToRecover == 1) "" else "s"} to reach $threshold%"
                overall.skippableLectures == 0 -> "Right at target — 0 safe skips right now"
                else -> "Safe zone • You can skip ${overall.skippableLectures} lecture${if (overall.skippableLectures == 1) "" else "s"}"
            }

            val heroInk = if (ext.isDark) Color(0xFFF8FAFC) else Color(0xFF0F172A)
            val heroMuted = if (ext.isDark) Color(0xFFCBD5E1) else Color(0xFF475569)
            val heroGradient = if (ext.isDark) {
                Brush.linearGradient(
                    listOf(
                        Color(0xFF111B3E),
                        Color(0xFF162452),
                        Color(0xFF0F172A)
                    )
                )
            } else {
                Brush.linearGradient(
                    listOf(
                        Color(0xFFFFFFFF),
                        Color(0xFFF1F5FB),
                        statusColor.copy(alpha = 0.08f)
                    )
                )
            }
            val heroBorder = if (ext.isDark) {
                BorderStroke(1.dp, Color(0xFF38BDF8).copy(alpha = 0.24f))
            } else {
                BorderStroke(1.dp, statusColor.copy(alpha = 0.26f))
            }
            val accentChipBg = if (ext.isDark) Color(0xFF38BDF8).copy(alpha = 0.16f) else ext.teal.copy(alpha = 0.13f)
            val accentChipFg = if (ext.isDark) Color(0xFF7DD3FC) else ext.teal

            Surface(
                shape = RoundedCornerShape(26.dp),
                color = if (ext.isDark) Color(0xFF111B3E) else Color.White,
                border = heroBorder,
                shadowElevation = if (ext.isDark) 0.dp else 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(heroGradient)
                        .padding(20.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "OVERALL ATTENDANCE",
                                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.6.sp),
                                    fontWeight = FontWeight.Bold,
                                    color = if (ext.isDark) Color(0xFF7DD3FC) else statusColor
                                )
                                Text(
                                    text = if (overall.totalConducted > 0) {
                                        String.format(Locale.US, "%.1f%%", overall.percentage)
                                    } else "--%",
                                    style = MaterialTheme.typography.displayMedium.copy(
                                        fontFamily = MonoFontFamily,
                                        lineHeight = 46.sp
                                    ),
                                    fontWeight = FontWeight.ExtraBold,
                                    color = heroInk
                                )
                            }
                            Column(
                                horizontalAlignment = Alignment.End,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                LumaPillBadge(
                                    label = "Target $threshold%",
                                    color = statusColor
                                )
                                Surface(
                                    onClick = { showGoalCalc = true },
                                    shape = RoundedCornerShape(12.dp),
                                    color = accentChipBg,
                                    border = BorderStroke(0.8.dp, accentChipFg.copy(alpha = 0.40f)),
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("home_goal_calc_btn")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.Calculate,
                                            contentDescription = "Open attendance goal calculator",
                                            tint = accentChipFg,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = "Goal Calc",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = accentChipFg
                                        )
                                    }
                                }
                            }
                        }

                        // Progress Bar with exact vertical Target Threshold Marker
                        AttendanceProgressBarWithTarget(
                            progress = animatedPct,
                            targetFraction = (threshold / 100f).coerceIn(0.1f, 0.99f),
                            barColor = statusColor,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Text(
                            text = actionText,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = statusColor
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            HomeMiniStat("Attended", "${overall.attended}/${overall.totalConducted}", ext.success, Modifier.weight(1f))
                            HomeMiniStat("Absent", "${overall.absent}", ext.danger, Modifier.weight(1f))
                            HomeMiniStat("Low Subj", "${belowTargetSubjects.size}", if (belowTargetSubjects.isNotEmpty()) ext.warning else accentChipFg, Modifier.weight(1f))
                        }

                        semesterProgress?.let { (semFrac, weekLabel, daysLeft) ->
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "Semester • $weekLabel",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = heroMuted
                                    )
                                    Text(
                                        text = if (daysLeft > 0L) "$daysLeft days left" else "Final day",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                        color = heroMuted
                                    )
                                }
                                LinearProgressIndicator(
                                    progress = { semFrac.coerceIn(0f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(99.dp)),
                                    color = if (ext.isDark) Color(0xFF38BDF8) else MaterialTheme.colorScheme.primary,
                                    trackColor = if (ext.isDark) Color.White.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3. Live / Next Class Card with 1-tap attendance
        item(key = "home_next_class") {
            val lec = currentOrNextLecture
            if (lec != null && activeSemester != null) {
                val sub = subjectsById[lec.subjectId]
                val att = todayAttByLecture[lec.id]
                val isLive = nowMinute in lec.startTimeMinutes..lec.endTimeMinutes
                val subColor = parseHexColor(sub?.colorHex ?: "#6FB1EC")
                val elapsedFrac = if (isLive) {
                    val dur = (lec.endTimeMinutes - lec.startTimeMinutes).coerceAtLeast(1)
                    ((nowMinute - lec.startTimeMinutes).toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                } else 0f

                LumaCard(
                    contentPadding = PaddingValues(16.dp),
                    modifier = Modifier.clickable { onOpenLecture(lec.id, state.todayIso) }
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
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(if (isLive) ext.success else subColor)
                            )
                            Text(
                                text = if (isLive) "ONGOING LECTURE" else "NEXT CLASS TODAY",
                                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.2.sp),
                                fontWeight = FontWeight.Bold,
                                color = if (isLive) ext.success else MaterialTheme.colorScheme.primary
                            )
                        }
                        Text(
                            text = "${formatClock(lec.startTimeMinutes)} – ${formatClock(lec.endTimeMinutes)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = sub?.name ?: "Lecture ${lec.lectureNumber}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val roomLine = listOfNotNull(
                        lec.room.takeIf { it.isNotBlank() }?.let { "Room $it" },
                        lec.floor.takeIf { it.isNotBlank() },
                        sub?.teacher?.takeIf { it.isNotBlank() }
                    ).joinToString(" • ")
                    if (roomLine.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = roomLine,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (isLive) {
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { elapsedFrac },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(99.dp)),
                            color = ext.success,
                            trackColor = ext.success.copy(alpha = 0.16f)
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val cur = att?.status
                        QuickAttButton(
                            label = "Present",
                            selected = cur == AttendanceStatus.ATTENDED.name,
                            color = ext.success,
                            modifier = Modifier.weight(1f),
                            onClick = { onQuickMarkAttendance(activeSemester.id, lec.subjectId, lec.id, state.todayIso, AttendanceStatus.ATTENDED) }
                        )
                        QuickAttButton(
                            label = "Absent",
                            selected = cur == AttendanceStatus.ABSENT.name,
                            color = ext.danger,
                            modifier = Modifier.weight(1f),
                            onClick = { onQuickMarkAttendance(activeSemester.id, lec.subjectId, lec.id, state.todayIso, AttendanceStatus.ABSENT) }
                        )
                        QuickAttButton(
                            label = "Cancel",
                            selected = cur == AttendanceStatus.CANCELLED.name,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                            onClick = { onQuickMarkAttendance(activeSemester.id, lec.subjectId, lec.id, state.todayIso, AttendanceStatus.CANCELLED) }
                        )
                    }
                }
            } else {
                LumaCard(contentPadding = PaddingValues(16.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            Icons.Rounded.EventAvailable,
                            contentDescription = null,
                            tint = ext.success,
                            modifier = Modifier.size(28.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (activeSemester == null) "Set up your semester" else "No classes left today",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (activeSemester == null) "Add subjects & timetable manually or import with AI."
                                else "Tap Schedule to review the full week.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(onClick = if (activeSemester == null) onOpenImport else onOpenTimetable) {
                            Text(if (activeSemester == null) "Import" else "Schedule")
                        }
                    }
                }
            }
        }

        // 4. Quick College Actions (vibrant color-coded tiles)
        item(key = "home_quick_actions") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Quick Actions",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    QuickActionTile("AI Import", Icons.Rounded.AutoAwesome, ext.teal, Modifier.weight(1f), onOpenImport)
                    QuickActionTile("Exam Papers", Icons.Rounded.Description, ext.dustyBlue, Modifier.weight(1f), onOpenExamPapersHub)
                    QuickActionTile("Add Exam", Icons.Rounded.AddCircleOutline, ext.mutedOrange, Modifier.weight(1f), onAddCollegeEvent)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    QuickActionTile("Goal Calc", Icons.Rounded.Calculate, ext.subtleLavender, Modifier.weight(1f)) { showGoalCalc = true }
                    QuickActionTile("Widgets", Icons.Rounded.Widgets, ext.success, Modifier.weight(1f), onOpenWidgets)
                    QuickActionTile("Results", Icons.Rounded.Grade, ext.starGold, Modifier.weight(1f), onOpenResults)
                }
            }
        }

        // 4b. New Cool Feature: Interactive What-If Skip Simulator
        if (activeSemester != null && state.activeLectures.isNotEmpty()) {
            item(key = "home_skip_simulator") {
                SkipDaySimulatorCard(
                    subjects = state.activeSubjects,
                    records = state.activeAttendance,
                    lectures = state.activeLectures,
                    thresholdPercent = threshold,
                    today = today
                )
            }
        }

        // 4c. New Cool Feature: Weekly Lecture Load & Study Vault Readiness
        item(key = "home_weekly_load") {
            WeeklyLoadAndVaultCard(
                lectures = state.activeLectures,
                chapters = chapters,
                questions = questions,
                actualExamPapersCount = actualExamPapersCount,
                todayDow = todayDow,
                onOpenTimetable = onOpenTimetable,
                onOpenSubjects = onOpenSubjects,
                onOpenExamPapersHub = onOpenExamPapersHub
            )
        }

        // 4d. New Cool Feature: Battery-Friendly Study Focus Timer
        item(key = "home_focus_timer") {
            StudyFocusTimerCard(
                subjects = state.activeSubjects,
                onSessionFinished = onShowMessage
            )
        }

        // 5. Today's Schedule Compact Timeline
        if (todayLectures.isNotEmpty() && activeSemester != null) {
            item(key = "home_today_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Today's Lectures (${todayLectures.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    TextButton(onClick = onOpenTimetable) {
                        Text("Full Timetable")
                    }
                }
            }
            items(todayLectures, key = { "home_lec_${it.id}" }) { lec ->
                val sub = subjectsById[lec.subjectId]
                val att = todayAttByLecture[lec.id]
                val subColor = parseHexColor(sub?.colorHex ?: "#6FB1EC")
                val (badgeLabel, badgeColor) = when (att?.status) {
                    AttendanceStatus.ATTENDED.name -> "Present" to ext.success
                    AttendanceStatus.ABSENT.name -> "Absent" to ext.danger
                    AttendanceStatus.CANCELLED.name -> "Cancelled" to MaterialTheme.colorScheme.onSurfaceVariant
                    AttendanceStatus.HOLIDAY.name -> "Holiday" to ext.dustyBlue
                    else -> "Pending" to ext.warning
                }
                Surface(
                    onClick = { onOpenLecture(lec.id, state.todayIso) },
                    shape = RoundedCornerShape(16.dp),
                    color = ext.cardBg,
                    border = BorderStroke(0.85.dp, ext.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(4.dp)
                                .height(36.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(subColor)
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = sub?.name ?: "Lecture ${lec.lectureNumber}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${formatClock(lec.startTimeMinutes)} – ${formatClock(lec.endTimeMinutes)}" +
                                    if (lec.room.isNotBlank()) " • Room ${lec.room}" else "",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        LumaPillBadge(label = badgeLabel, color = badgeColor)
                    }
                }
            }
        }

        // 6. Subject Attendance Mini Progress Bars (low attendance highlighted first)
        if (sortedSubjects.isNotEmpty()) {
            item(key = "home_subjects_progress") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Subject Attendance",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        TextButton(onClick = onOpenSubjects) {
                            Text("All (${sortedSubjects.size})")
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(sortedSubjects, key = { "home_sub_${it.subject.id}" }) { row ->
                            val s = row.summary
                            val color = when {
                                s.totalConducted == 0 -> parseHexColor(row.subject.colorHex)
                                s.isBelowThreshold -> ext.danger
                                s.isNearThreshold -> ext.warning
                                else -> ext.success
                            }
                            Surface(
                                onClick = { onOpenSubjectVault(row.subject.id) },
                                shape = RoundedCornerShape(18.dp),
                                color = ext.cardBg,
                                border = BorderStroke(
                                    width = if (s.isBelowThreshold && s.totalConducted > 0) 1.2.dp else 0.85.dp,
                                    color = if (s.isBelowThreshold && s.totalConducted > 0) ext.danger.copy(alpha = 0.6f) else ext.cardBorder
                                ),
                                modifier = Modifier.width(172.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = row.subject.code.ifBlank { row.subject.name.take(6).uppercase(Locale.US) },
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1
                                        )
                                        Text(
                                            text = if (s.totalConducted > 0) String.format(Locale.US, "%.0f%%", s.percentage) else "--%",
                                            style = MaterialTheme.typography.labelLarge.copy(fontFamily = MonoFontFamily),
                                            fontWeight = FontWeight.Bold,
                                            color = color
                                        )
                                    }
                                    Text(
                                        text = row.subject.name,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    LinearProgressIndicator(
                                        progress = { if (s.totalConducted > 0) (s.percentage / 100.0).toFloat().coerceIn(0f, 1f) else 0f },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(RoundedCornerShape(99.dp)),
                                        color = color,
                                        trackColor = color.copy(alpha = 0.14f)
                                    )
                                    Text(
                                        text = when {
                                            s.totalConducted == 0 -> "No logs yet"
                                            s.isBelowThreshold -> "Need ${s.lecturesNeededToRecover} more"
                                            s.skippableLectures == 0 -> "0 skips left"
                                            else -> "Skip ${s.skippableLectures} safely"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (s.isBelowThreshold && s.totalConducted > 0) ext.danger else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 7. Upcoming College Exams & Deadlines (strictly college events only!)
        item(key = "home_exams_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Upcoming Exams & Deadlines",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                TextButton(onClick = onOpenExams) {
                    Text("Planner")
                }
            }
        }
        if (upcomingCollegeEvents.isEmpty()) {
            item(key = "home_exams_empty") {
                LumaCard(contentPadding = PaddingValues(16.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Assignment, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Column(modifier = Modifier.weight(1f)) {
                            Text("All clear", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Only college exams, assignments, and submissions appear here.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(onClick = onAddCollegeEvent) { Text("Add") }
                    }
                }
            }
        } else {
            items(upcomingCollegeEvents, key = { "home_evt_${it.id}" }) { evt ->
                val evtDate = runCatching { LocalDate.parse(evt.dateIso) }.getOrNull()
                val daysAway = evtDate?.let { ChronoUnit.DAYS.between(today, it) }
                val (dayLabel, dayColor) = when {
                    daysAway == 0L -> "Today" to ext.danger
                    daysAway == 1L -> "Tomorrow" to ext.danger
                    daysAway != null && daysAway in 2L..7L -> "In ${daysAway}d" to ext.warning
                    daysAway != null -> "In ${daysAway}d" to ext.dustyBlue
                    else -> evt.dateIso to MaterialTheme.colorScheme.primary
                }
                val cat = EventCategory.fromNameOrDefault(evt.category)
                Surface(
                    onClick = { onOpenEvent(evt) },
                    shape = RoundedCornerShape(16.dp),
                    color = ext.cardBg,
                    border = BorderStroke(0.85.dp, ext.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = evt.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = listOfNotNull(
                                    cat.label,
                                    evt.subjectId?.let { subjectsById[it]?.name },
                                    evt.dateIso
                                ).joinToString(" • "),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        LumaPillBadge(label = dayLabel, color = dayColor)
                    }
                }
            }
        }

        // 8. Quiet Auto-Sync Footer Pill
        item(key = "home_sync_footer") {
            val syncDotColor = when (syncState.connectionStatus) {
                LumaCollegeConnectionStatus.LINKED -> ext.success
                LumaCollegeConnectionStatus.PROVIDER_PENDING -> MaterialTheme.colorScheme.primary
                LumaCollegeConnectionStatus.SIGNING_MISMATCH -> ext.danger
                LumaCollegeConnectionStatus.NOT_INSTALLED -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            Surface(
                onClick = onOpenSettings,
                shape = RoundedCornerShape(14.dp),
                color = ext.cardSoftBg,
                border = BorderStroke(0.8.dp, ext.cardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(syncDotColor)
                    )
                    Text(
                        text = buildString {
                            append(syncState.connectionStatus.label)
                            if (syncState.lastSyncAt.isNotBlank()) append(" • ${syncState.lastSyncAt}")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        Icons.Rounded.ChevronRight,
                        contentDescription = "Open sync settings",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }

    if (showGoalCalc) {
        AttendanceGoalCalcDialog(
            overall = overall,
            thresholdPercent = threshold,
            onDismiss = { showGoalCalc = false }
        )
    }
}

@Composable
private fun AttendanceProgressBarWithTarget(
    progress: Float,
    targetFraction: Float,
    barColor: Color,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(
        modifier = modifier
            .height(18.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        val markerOffset = maxWidth * targetFraction.coerceIn(0.05f, 0.95f)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(12.dp)
                .clip(RoundedCornerShape(99.dp))
                .background(barColor.copy(alpha = 0.16f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress.coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(99.dp))
                    .background(barColor)
            )
        }
        Box(
            modifier = Modifier
                .offset(x = markerOffset - 1.5.dp)
                .width(3.dp)
                .height(18.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f))
        )
    }
}

@Composable
private fun HomeMiniStat(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    val ext = LocalLumaColors.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = color.copy(alpha = if (ext.isDark) 0.14f else 0.09f),
        border = BorderStroke(0.75.dp, color.copy(alpha = if (ext.isDark) 0.28f else 0.20f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall.copy(fontFamily = MonoFontFamily),
                fontWeight = FontWeight.ExtraBold,
                color = color,
                maxLines = 1
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (ext.isDark) Color(0xFFCBD5E1) else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun QuickAttButton(
    label: String,
    selected: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) color else color.copy(alpha = 0.10f),
        border = BorderStroke(if (selected) 0.dp else 0.85.dp, color.copy(alpha = 0.42f)),
        modifier = modifier.defaultMinSize(minHeight = 48.dp)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = if (selected) Color.White else color,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun QuickActionTile(
    label: String,
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val ext = LocalLumaColors.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = if (ext.isDark) ext.cardBg else Color.White,
        border = BorderStroke(0.9.dp, if (ext.isDark) tint.copy(alpha = 0.28f) else ext.cardBorder),
        shadowElevation = if (ext.isDark) 0.dp else 1.dp,
        modifier = modifier.defaultMinSize(minHeight = 82.dp)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(tint.copy(alpha = if (ext.isDark) 0.18f else 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun formatClock(totalMinutes: Int): String {
    val h24 = (totalMinutes / 60).coerceIn(0, 23)
    val m = (totalMinutes % 60).coerceIn(0, 59)
    val amPm = if (h24 >= 12) "PM" else "AM"
    val h12 = when {
        h24 == 0 -> 12
        h24 > 12 -> h24 - 12
        else -> h24
    }
    return String.format(Locale.US, "%d:%02d %s", h12, m, amPm)
}

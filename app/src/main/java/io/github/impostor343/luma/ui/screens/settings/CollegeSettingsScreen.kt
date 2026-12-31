package io.github.impostor343.luma.ui.screens.settings

import android.net.Uri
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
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
import androidx.compose.ui.unit.sp
import io.github.impostor343.luma.BuildConfig
import io.github.impostor343.luma.data.model.*
import io.github.impostor343.luma.reminders.PostLectureAttendanceManager
import io.github.impostor343.luma.sync.LumaCollegeSyncOverviewState
import io.github.impostor343.luma.ui.LumaUiState
import io.github.impostor343.luma.ui.components.*
import io.github.impostor343.luma.ui.security.LockSettingsCard
import io.github.impostor343.luma.ui.theme.LocalLumaColors
import io.github.impostor343.luma.ui.theme.MonoFontFamily
import io.github.impostor343.luma.ui.theme.parseHexColor
import io.github.impostor343.luma.ui.theme.previewTextStyleFor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
internal fun SettingsSubHeader(
    eyebrow: String,
    title: String,
    onBack: () -> Unit,
    badge: String? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier.testTag("settings_sub_back")
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(0.85.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.85f)),
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = eyebrow.uppercase(Locale.US),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 2.0.sp
                ),
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (!badge.isNullOrBlank()) {
            LumaPillBadge(label = badge, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
internal fun SettingsSectionHeading(icon: ImageVector, title: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(18.dp)
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CollegeSettingsScreen(
    state: LumaUiState,
    syncState: LumaCollegeSyncOverviewState,
    onBack: () -> Unit,
    onOpenWidgets: () -> Unit,
    onOpenSemesters: () -> Unit,
    onSyncLumaNow: () -> Unit,
    onExportSyncJson: suspend () -> String,
    onImportSyncJson: (String) -> Unit,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetAccentPreset: (AccentPreset) -> Unit,
    onSetColorMix: (ColorMixPreset) -> Unit,
    onSetFontStyle: (FontStylePreset) -> Unit,
    onSetFontScaleMultiplier: (Float) -> Unit,
    onSetAutoFontScaling: (Boolean) -> Unit,
    onSetReducedMotion: (Boolean) -> Unit,
    onTogglePostLecturePrompts: (Boolean) -> Unit,
    onShowMessage: (String) -> Unit,
    onRunIntegrityCheck: () -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ext = LocalLumaColors.current
    val settings = state.settings
    var postLectureEnabled by remember {
        mutableStateOf(PostLectureAttendanceManager.loadConfig(context).enabled)
    }

    val importJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val raw = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    }.getOrNull()
                }
                if (raw.isNullOrBlank()) {
                    onShowMessage("Could not read selected JSON file.")
                } else {
                    onImportSyncJson(raw)
                }
            }
        }
    }

    val exportJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val jsonText = onExportSyncJson()
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(jsonText) }
                        true
                    }.getOrDefault(false)
                }
                onShowMessage(if (ok) "Exported Luma College sync JSON." else "Export failed.")
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item(key = "header") {
                SettingsSubHeader(
                    eyebrow = "Luma College",
                    title = "Settings & Sync",
                    onBack = onBack,
                    badge = "v${BuildConfig.VERSION_NAME}"
                )
            }

            // 1. Luma 2-Way Offline Sync
            item(key = "luma_sync") {
                LumaCollegeSyncCard(
                    state = syncState,
                    onSyncNow = onSyncLumaNow,
                    onImportJson = {
                        importJsonLauncher.launch(arrayOf("application/json", "text/*"))
                    },
                    onExportJson = {
                        exportJsonLauncher.launch("luma-college-sync-${state.todayIso}.json")
                    }
                )
            }

            // 2. Quick Shortcuts: Semesters & Widgets Studio
            item(key = "quick_nav") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingsActionRow(
                        icon = Icons.Rounded.Widgets,
                        title = "Widgets Studio",
                        subtitle = "Configure, preview & stack all 6 exact Luma widgets",
                        accent = MaterialTheme.colorScheme.primary,
                        onClick = onOpenWidgets
                    )
                    SettingsActionRow(
                        icon = Icons.Rounded.School,
                        title = "Semesters & Thresholds",
                        subtitle = state.activeSemester?.let {
                            "${it.name} • Target ${it.attendanceThresholdPercent}%"
                        } ?: "Create or switch your active semester",
                        accent = ext.dustyBlue,
                        onClick = onOpenSemesters
                    )
                }
            }

            // 3. Appearance & Theme
            item(key = "appearance") {
                LumaCard(contentPadding = PaddingValues(18.dp)) {
                    SettingsSectionHeading(icon = Icons.Rounded.Palette, title = "Appearance & Theme")
                    Spacer(Modifier.height(14.dp))

                    Text(
                        text = "Theme Mode",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ThemeMode.entries.forEach { mode ->
                            LumaFilterPill(
                                label = mode.label,
                                selected = settings.themeMode == mode,
                                onClick = { onSetThemeMode(mode) }
                            )
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = "Accent Palette",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(AccentPreset.entries) { preset ->
                            val selected = settings.accentPreset == preset && settings.colorMixPreset == ColorMixPreset.NONE
                            val swatch = parseHexColor(preset.primaryHex)
                            Surface(
                                onClick = {
                                    onSetColorMix(ColorMixPreset.NONE)
                                    onSetAccentPreset(preset)
                                },
                                shape = RoundedCornerShape(14.dp),
                                color = if (selected) swatch.copy(alpha = 0.16f) else ext.cardSoftBg,
                                border = BorderStroke(
                                    if (selected) 1.5.dp else 0.85.dp,
                                    if (selected) swatch else ext.cardBorder
                                ),
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clip(CircleShape)
                                            .background(swatch)
                                    )
                                    Text(
                                        text = preset.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = "Typography Style",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(FontStylePreset.entries) { stylePreset ->
                            val selected = settings.fontStylePreset == stylePreset
                            Surface(
                                onClick = { onSetFontStyle(stylePreset) },
                                shape = RoundedCornerShape(14.dp),
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer else ext.cardSoftBg,
                                border = BorderStroke(
                                    if (selected) 1.5.dp else 0.85.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else ext.cardBorder
                                ),
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = stylePreset.label,
                                        style = previewTextStyleFor(stylePreset),
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 4. Text Scaling & Comfort
            item(key = "scaling") {
                LumaCard(contentPadding = PaddingValues(18.dp)) {
                    SettingsSectionHeading(icon = Icons.Rounded.FormatSize, title = "Display & Text Scaling")
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Text Size",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = String.format(Locale.US, "%.0f%%", settings.fontScaleMultiplier * 100f),
                            style = MaterialTheme.typography.labelLarge.copy(fontFamily = MonoFontFamily),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = settings.fontScaleMultiplier.coerceIn(0.80f, 1.25f),
                        onValueChange = { onSetFontScaleMultiplier(it) },
                        valueRange = 0.80f..1.25f,
                        steps = 8
                    )
                    Text(
                        text = "Scaling is safely clamped so labels stay crisp and never squeeze into vertical stacks.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    LumaDivider()
                    Spacer(Modifier.height(8.dp))
                    SettingsSwitchRow(
                        title = "Auto-Fit Screen Scaling",
                        subtitle = "Automatically adapts text slightly on compact phones and tablets",
                        checked = settings.autoFontScaling,
                        onCheckedChange = onSetAutoFontScaling
                    )
                    SettingsSwitchRow(
                        title = "Reduced Motion",
                        subtitle = "Calmer transitions with minimal animation",
                        checked = settings.reducedMotionOverride,
                        onCheckedChange = onSetReducedMotion
                    )
                }
            }

            // 5. College Reminders & Daily Digest
            item(key = "reminders") {
                LumaCard(contentPadding = PaddingValues(18.dp)) {
                    SettingsSectionHeading(icon = Icons.Rounded.NotificationsActive, title = "College Reminders")
                    Spacer(Modifier.height(8.dp))
                    SettingsSwitchRow(
                        title = "Post-Lecture Attendance Prompt",
                        subtitle = "Ask Attended / Absent / Cancelled right after each scheduled lecture ends",
                        checked = postLectureEnabled,
                        onCheckedChange = { enabled ->
                            postLectureEnabled = enabled
                            PostLectureAttendanceManager.updateConfig(context, enabled = enabled)
                            scope.launch(Dispatchers.IO) {
                                PostLectureAttendanceManager.rescheduleAll(context)
                            }
                            onTogglePostLecturePrompts(enabled)
                        }
                    )
                }
            }

            item(key = "daily_digest") {
                DailyDigestCard()
            }

            // 6. Security (App Lock)
            item(key = "security") {
                LockSettingsCard()
            }

            // 7. Data Integrity & About
            item(key = "integrity_about") {
                LumaCard(contentPadding = PaddingValues(18.dp)) {
                    SettingsSectionHeading(icon = Icons.Rounded.VerifiedUser, title = "Storage & Integrity")
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Semesters: ${state.semesters.size} • Subjects: ${state.activeSubjects.size} • Lectures: ${state.activeLectures.size} • Attendance logs: ${state.activeAttendance.size}",
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LumaTonalButton(
                            text = "Check Data Integrity",
                            icon = Icons.Rounded.HealthAndSafety,
                            onClick = onRunIntegrityCheck
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    LumaDivider()
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Luma College v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Dedicated academic companion synced with Luma. 100% offline-first.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item(key = "bottom_spacer") {
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun SettingsActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accent: Color,
    onClick: () -> Unit
) {
    val ext = LocalLumaColors.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = ext.cardBg,
        border = BorderStroke(0.85.dp, ext.cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
internal fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

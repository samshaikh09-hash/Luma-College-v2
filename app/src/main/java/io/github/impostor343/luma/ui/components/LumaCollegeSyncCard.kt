package io.github.impostor343.luma.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.impostor343.luma.sync.LumaCollegeConnectionStatus
import io.github.impostor343.luma.sync.LumaCollegeSyncOverviewState
import io.github.impostor343.luma.ui.theme.LocalLumaColors
import io.github.impostor343.luma.ui.theme.MonoFontFamily

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LumaCollegeSyncCard(
    state: LumaCollegeSyncOverviewState,
    onSyncNow: () -> Unit,
    onImportJson: () -> Unit,
    onExportJson: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalLumaColors.current
    val statusColor = when (state.connectionStatus) {
        LumaCollegeConnectionStatus.LINKED -> ext.success
        LumaCollegeConnectionStatus.PROVIDER_PENDING -> MaterialTheme.colorScheme.primary
        LumaCollegeConnectionStatus.SIGNING_MISMATCH -> ext.danger
        LumaCollegeConnectionStatus.NOT_INSTALLED -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    LumaCard(modifier = modifier, contentPadding = PaddingValues(18.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = statusColor.copy(alpha = 0.14f),
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (state.connectionStatus == LumaCollegeConnectionStatus.LINKED) {
                            Icons.Rounded.CloudDone
                        } else {
                            Icons.Rounded.Autorenew
                        },
                        contentDescription = null,
                        tint = statusColor,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Automatic Luma Sync",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = state.connectionStatus.label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = statusColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        Text(
            text = "Runs silently in the background on launch, resume, and after college updates whenever Luma's bridge is available. Backup JSON import/export also works anytime offline.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.height(12.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            LumaPillBadge(
                label = "${state.semesterCount} Sem",
                color = MaterialTheme.colorScheme.primary
            )
            LumaPillBadge(
                label = "${state.subjectCount} Subjects",
                color = ext.dustyBlue
            )
            LumaPillBadge(
                label = "${state.lectureCount} Lectures",
                color = ext.teal
            )
        }

        if (state.lastSummary.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = ext.cardSoftBg,
                border = BorderStroke(0.8.dp, ext.cardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = buildString {
                        append(state.lastSummary)
                        if (state.lastSyncAt.isNotBlank()) append("\nLast sync: ${state.lastSyncAt}")
                    },
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }

        if (state.lastError.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = state.lastError,
                style = MaterialTheme.typography.bodySmall,
                color = if (state.connectionStatus == LumaCollegeConnectionStatus.SIGNING_MISMATCH) {
                    ext.danger
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }

        Spacer(Modifier.height(14.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LumaPrimaryButton(
                text = if (state.isSyncing) "Syncing…" else "Sync Now",
                icon = Icons.Rounded.Sync,
                onClick = onSyncNow,
                enabled = !state.isSyncing
            )
            LumaTonalButton(
                text = "Import JSON",
                icon = Icons.Rounded.FileDownload,
                onClick = onImportJson
            )
            LumaSecondaryButton(
                text = "Export JSON",
                icon = Icons.Rounded.FileUpload,
                onClick = onExportJson
            )
        }
    }
}

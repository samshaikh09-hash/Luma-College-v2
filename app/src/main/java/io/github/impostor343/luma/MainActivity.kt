package io.github.impostor343.luma

import android.Manifest
import android.content.Intent
import android.content.ClipData
import android.net.Uri
import android.provider.Settings
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import io.github.impostor343.luma.security.AppLockManager
import io.github.impostor343.luma.diagnostics.CrashReporter
import androidx.activity.compose.setContent
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.unit.dp
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import io.github.impostor343.luma.share.IncomingSharePayload
import io.github.impostor343.luma.share.IncomingShareTarget
import io.github.impostor343.luma.share.LumaShareHelper
import io.github.impostor343.luma.ui.LaunchDeepLink
import io.github.impostor343.luma.ui.LumaApp
import io.github.impostor343.luma.ui.LumaViewModel

class MainActivity : FragmentActivity() {

    private val viewModel: LumaViewModel by viewModels()
    private val pendingDeepLink = mutableStateOf<LaunchDeepLink?>(null)
    private val pendingCrashReport = mutableStateOf<String?>(null)

    private val notifPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Gracefully respect user choice */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingCrashReport.value = CrashReporter.consumePendingCrashReport(this)
        AppLockManager.init(this)
        enableEdgeToEdge()
        parseIntent(intent)
        requestNotificationPermissionIfNeeded()
        requestOverlayPermissionOnce()

        setContent {
            LumaApp(
                viewModel = viewModel,
                deepLink = pendingDeepLink.value,
                onDeepLinkConsumed = { pendingDeepLink.value = null }
            )
            pendingCrashReport.value?.let { report ->
                AlertDialog(
                    onDismissRequest = { pendingCrashReport.value = null },
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
                    title = { Text("Luma College recovered from a crash") },
                    text = {
                        Text(
                            "Luma College closed unexpectedly last time. A diagnostic report was saved on this device. " +
                                "Share it so the problem can be identified.\n\n" +
                                report.take(2200) +
                                if (report.length > 2200) "\n\n…Full report is included when you share it." else ""
                        )
                    },
                    confirmButton = {
                        Button(
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                            onClick = {
                                val send = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, "Luma College crash report")
                                    putExtra(Intent.EXTRA_TEXT, report)
                                    clipData = ClipData.newPlainText("Luma College crash report", report)
                                }
                                runCatching {
                                    startActivity(Intent.createChooser(send, "Share crash report"))
                                }
                                pendingCrashReport.value = null
                            }
                        ) { Text("Share report") }
                    },
                    dismissButton = {
                        TextButton(onClick = { pendingCrashReport.value = null }) { Text("Close") }
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        parseIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        AppLockManager.onAppForegrounded()
    }

    override fun onStop() {
        super.onStop()
        AppLockManager.onAppBackgrounded()
    }

    override fun onResume() {
        super.onResume()
        val repo = (application as LumaApplication).repository
        repo.syncManager.reconcileInBackground()
        viewModel.refreshLumaCollegeStatus()
    }

    private fun parseIntent(intent: Intent?) {
        if (intent == null) return
        val action = intent.action
        val sharedUris = mutableListOf<String>()
        if (action == Intent.ACTION_SEND) {
            val streamUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
            }
            if (streamUri != null) {
                sharedUris.add(streamUri.toString())
            }
        } else if (action == Intent.ACTION_SEND_MULTIPLE) {
            val streamList = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
            }
            streamList?.forEach { uri ->
                if (uri != null) sharedUris.add(uri.toString())
            }
        }
        // Fallback to ClipData if provided without EXTRA_STREAM
        if (sharedUris.isEmpty() && (action == Intent.ACTION_SEND || action == Intent.ACTION_SEND_MULTIPLE)) {
            intent.clipData?.let { cd ->
                for (i in 0 until cd.itemCount) {
                    cd.getItemAt(i)?.uri?.let { sharedUris.add(it.toString()) }
                }
            }
        }

        val aliasTarget = LumaShareHelper.resolveTargetFromComponent(intent.component?.className)
        val mimeType = intent.type.orEmpty()
        val extraText = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
        val firstSharedUri = sharedUris.firstOrNull()?.let { runCatching { Uri.parse(it) }.getOrNull() }
        val isGenericImportShare = action == Intent.ACTION_SEND && aliasTarget == null &&
            !LumaShareHelper.isGalleryMediaMime(mimeType) &&
            (extraText.isNotBlank() || firstSharedUri != null)

        val incomingSharePayload: IncomingSharePayload? = if (action == Intent.ACTION_SEND && (aliasTarget != null || isGenericImportShare)) {
            val target = aliasTarget ?: IncomingShareTarget.CHOOSER
            val displayName = firstSharedUri?.let { LumaShareHelper.queryDisplayName(this, it) }.orEmpty()
            val resolvedMime = mimeType.ifBlank {
                firstSharedUri?.let { runCatching { contentResolver.getType(it) }.getOrNull() }.orEmpty()
            }
            val textFromFile = if (extraText.isBlank() && firstSharedUri != null) {
                LumaShareHelper.readSharedTextSafely(this, firstSharedUri, resolvedMime, displayName)
            } else {
                ""
            }
            val combinedText = extraText.ifBlank { textFromFile }
            IncomingSharePayload(
                target = target,
                text = combinedText,
                fileUri = firstSharedUri?.toString(),
                fileName = displayName,
                mimeType = resolvedMime
            )
        } else {
            null
        }

        val galleryMediaUris = if (incomingSharePayload == null) sharedUris else emptyList()
        if (galleryMediaUris.isNotEmpty()) {
            // Queue immediately in ViewModel so temporary content URI permissions are consumed before expiry
            viewModel.importSharedMediaUris(galleryMediaUris.mapNotNull { runCatching { Uri.parse(it) }.getOrNull() })
        }

        intent.getStringExtra(EXTRA_REVIEW_EVENT_ID)?.let { viewModel.openReviewForEvent(it) }
        val tab = intent.getStringExtra(EXTRA_OPEN_TAB) ?: if (galleryMediaUris.isNotEmpty()) "gallery" else null
        val dateIso = intent.getStringExtra(EXTRA_OPEN_DATE_ISO)
        val addEvent = intent.getBooleanExtra(EXTRA_OPEN_ADD_EVENT, false)
        val eventId = intent.getStringExtra(EXTRA_OPEN_EVENT_ID)
        val flashId = intent.getStringExtra(EXTRA_FLASH_EVENT_ID)
        val lecId = intent.getStringExtra(EXTRA_OPEN_LECTURE_ID)
        val lecDate = intent.getStringExtra(EXTRA_OPEN_LECTURE_DATE)
        val subjectId = intent.getStringExtra(EXTRA_OPEN_SUBJECT_ID)
        val freestyleCheckIn = intent.getBooleanExtra(EXTRA_FREESTYLE_CHECKIN, false)

        if (tab != null || dateIso != null || addEvent || eventId != null || flashId != null || lecId != null || subjectId != null || freestyleCheckIn || galleryMediaUris.isNotEmpty() || incomingSharePayload != null) {
            pendingDeepLink.value = LaunchDeepLink(
                openTab = tab,
                openDateIso = dateIso,
                openAddEvent = addEvent,
                openEventId = eventId,
                flashEventId = flashId,
                openLectureId = lecId,
                openLectureDateIso = lecDate,
                openSubjectId = subjectId,
                openFreestyleCheckIn = freestyleCheckIn,
                sharedMediaUris = galleryMediaUris,
                incomingShare = incomingSharePayload
            )
        }
    }

    private fun requestOverlayPermissionOnce() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            val prefs = getSharedPreferences("luma_permission_prompts", MODE_PRIVATE)
            if (!prefs.getBoolean("overlay_prompted", false)) {
                prefs.edit().putBoolean("overlay_prompted", true).apply()
                window.decorView.postDelayed({
                    runCatching {
                        startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:$packageName")))
                    }
                }, 900)
            }
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    companion object {
        const val EXTRA_OPEN_TAB = "luma_open_tab"
        const val EXTRA_OPEN_DATE_ISO = "luma_open_date_iso"
        const val EXTRA_OPEN_ADD_EVENT = "luma_open_add_event"
        const val EXTRA_OPEN_EVENT_ID = "luma_open_event_id"
        const val EXTRA_FLASH_EVENT_ID = "luma_flash_event_id"
        const val EXTRA_REVIEW_EVENT_ID = "luma_review_event_id"
        const val EXTRA_OPEN_LECTURE_ID = "luma_open_lecture_id"
        const val EXTRA_OPEN_LECTURE_DATE = "luma_open_lecture_date"
        const val EXTRA_OPEN_SUBJECT_ID = "luma_open_subject_id"
        const val EXTRA_FREESTYLE_CHECKIN = "luma_open_freestyle_checkin"
    }
}

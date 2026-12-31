package io.github.impostor343.luma.share

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.Locale

enum class IncomingShareTarget {
    COLLEGE_IMPORT,
    SERIES_IMPORT,
    MOVIE_IMPORT,
    QUESTION_BANK_IMPORT,
    CHOOSER
}

data class IncomingSharePayload(
    val target: IncomingShareTarget,
    val text: String = "",
    val fileUri: String? = null,
    val fileName: String = "",
    val mimeType: String = "",
    val nonce: Long = System.nanoTime()
)

object LumaShareHelper {

    const val ALIAS_COLLEGE_IMPORT = "io.github.impostor343.luma.share.CollegeImportAlias"
    const val ALIAS_SERIES_IMPORT = "io.github.impostor343.luma.share.SeriesImportAlias"
    const val ALIAS_MOVIE_IMPORT = "io.github.impostor343.luma.share.MovieImportAlias"
    const val ALIAS_QUESTION_BANK_IMPORT = "io.github.impostor343.luma.share.QuestionBankImportAlias"

    fun resolveTargetFromComponent(className: String?): IncomingShareTarget? = when (className) {
        ALIAS_COLLEGE_IMPORT -> IncomingShareTarget.COLLEGE_IMPORT
        ALIAS_SERIES_IMPORT -> IncomingShareTarget.SERIES_IMPORT
        ALIAS_MOVIE_IMPORT -> IncomingShareTarget.MOVIE_IMPORT
        ALIAS_QUESTION_BANK_IMPORT -> IncomingShareTarget.QUESTION_BANK_IMPORT
        else -> null
    }

    fun isGalleryMediaMime(mimeType: String?): Boolean {
        val m = mimeType?.lowercase(Locale.US).orEmpty()
        return m.startsWith("image/") || m.startsWith("video/")
    }

    fun isLikelyTextMime(mimeType: String?, fileName: String = ""): Boolean {
        val m = mimeType?.lowercase(Locale.US).orEmpty()
        val f = fileName.lowercase(Locale.US)
        if (m.startsWith("text/") ||
            m == "application/json" ||
            m == "application/xml" ||
            m == "application/csv" ||
            m == "application/x-ndjson" ||
            m.endsWith("+json") ||
            m.endsWith("+xml")
        ) return true
        return f.endsWith(".json") ||
            f.endsWith(".txt") ||
            f.endsWith(".csv") ||
            f.endsWith(".md") ||
            f.endsWith(".xml") ||
            f.endsWith(".tsv")
    }

    fun queryDisplayName(context: Context, uri: Uri): String {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) cursor.getString(idx).orEmpty() else ""
                    } else ""
                }.orEmpty()
        }.getOrDefault("").ifBlank { uri.lastPathSegment.orEmpty() }
    }

    /**
     * Reads UTF-8 text safely for text/JSON/CSV files up to [maxBytes].
     * Returns empty string for binary files (PDFs, images, etc.) so callers can attach them directly.
     */
    fun readSharedTextSafely(
        context: Context,
        uri: Uri,
        mimeType: String? = null,
        fileName: String = "",
        maxBytes: Int = 512 * 1024
    ): String {
        val resolvedMime = mimeType ?: runCatching { context.contentResolver.getType(uri) }.getOrNull()
        val resolvedName = fileName.ifBlank { queryDisplayName(context, uri) }
        val mimeLower = resolvedMime?.lowercase(Locale.US).orEmpty()
        val isKnownBinary = mimeLower.startsWith("application/pdf") ||
            mimeLower.startsWith("image/") ||
            mimeLower.startsWith("video/") ||
            mimeLower.startsWith("audio/") ||
            mimeLower.startsWith("application/zip") ||
            resolvedName.endsWith(".pdf", ignoreCase = true)
        if (isKnownBinary) return ""

        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val buffer = ByteArray(4096)
                val out = ByteArrayOutputStream()
                var total = 0
                while (total < maxBytes) {
                    val read = input.read(buffer, 0, minOf(buffer.size, maxBytes - total))
                    if (read <= 0) break
                    out.write(buffer, 0, read)
                    total += read
                }
                val bytes = out.toByteArray()
                if (bytes.isEmpty()) return@use ""
                // Reject binary payloads containing NUL bytes unless mime explicitly indicates text
                if (!isLikelyTextMime(resolvedMime, resolvedName) && bytes.any { it == 0.toByte() }) {
                    return@use ""
                }
                String(bytes, StandardCharsets.UTF_8).trim()
            }.orEmpty()
        }.getOrDefault("")
    }

    /**
     * Shares an AI prompt (and optionally an attached file URI such as a PDF, image, or notes file)
     * directly to ChatGPT, Gemini, Claude, or any Android share target.
     */
    fun sharePromptWithOptionalFile(
        context: Context,
        prompt: String,
        subject: String,
        fileUri: Uri? = null,
        mimeType: String? = null,
        chooserTitle: String = "Share AI prompt"
    ): Result<Unit> = runCatching {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, prompt)
            if (fileUri != null) {
                val effectiveMime = mimeType?.takeIf { it.isNotBlank() }
                    ?: runCatching { context.contentResolver.getType(fileUri) }.getOrNull()
                    ?: "*/*"
                type = effectiveMime
                putExtra(Intent.EXTRA_STREAM, fileUri)
                clipData = ClipData.newUri(context.contentResolver, subject, fileUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } else {
                type = "text/plain"
                clipData = ClipData.newPlainText(subject, prompt)
            }
        }
        val chooser = Intent.createChooser(sendIntent, chooserTitle).apply {
            if (fileUri != null) {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            if (context !is android.app.Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        context.startActivity(chooser)
    }
}

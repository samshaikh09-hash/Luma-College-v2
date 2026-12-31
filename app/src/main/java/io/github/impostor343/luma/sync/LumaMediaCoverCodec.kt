package io.github.impostor343.luma.sync

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Compact JPEG Base64 encoder (<=480px) and path-confined decoder for Review cover images
 * transferred offline between Luma Calendar and Luma Media.
 */
object LumaMediaCoverCodec {
    const val MAX_EDGE_PX = 480
    const val JPEG_QUALITY = 76
    const val MAX_DECODED_BYTES = 2 * 1024 * 1024 // 2 MB hard safety cap per image
    const val MAX_ENCODED_CHARS = 2_800_000

    /**
     * Encodes a local cover URI into a compact <=480px JPEG Base64 string.
     * Safe to call on Android runtime; returns null if missing or unreadable.
     */
    fun encodeAndroidCoverToBase64(context: Context, coverUri: String?): String? {
        if (coverUri.isNullOrBlank()) return null
        return runCatching {
            val rawBytes = readBytesFromUri(context, coverUri) ?: return null
            if (rawBytes.isEmpty()) return null
            val jpegBytes = downscaleToCompactJpeg(rawBytes) ?: rawBytes
            if (jpegBytes.size > MAX_DECODED_BYTES) return null
            Base64.getEncoder().encodeToString(jpegBytes)
        }.getOrNull()
    }

    /**
     * Pure JVM/file encoder useful when raw bytes are already compact or in unit tests.
     */
    fun encodeFileBytesToBase64(file: File): String? {
        if (!file.isFile) return null
        return runCatching {
            val bytes = file.readBytes()
            if (bytes.isEmpty() || bytes.size > MAX_DECODED_BYTES) return null
            Base64.getEncoder().encodeToString(bytes)
        }.getOrNull()
    }

    /**
     * Decodes a Base64 cover image into a strictly path-confined file inside [coversDir].
     * Returns a `file://...` URI string, or null if invalid/oversized.
     */
    fun decodeBase64ToCoversDir(coversDir: File, reviewId: String, base64: String?): String? {
        if (base64.isNullOrBlank() || base64.length > MAX_ENCODED_CHARS) return null
        return runCatching {
            val cleaned = base64.trim().replace("\n", "").replace("\r", "")
            val bytes = Base64.getDecoder().decode(cleaned)
            if (bytes.isEmpty() || bytes.size > MAX_DECODED_BYTES) return null

            coversDir.mkdirs()
            val safeId = reviewId.replace(Regex("[^A-Za-z0-9_-]"), "_").take(48).ifBlank { "cover" }
            val fileName = "media_sync_${safeId}.jpg"
            val canonicalDir = coversDir.canonicalFile
            val target = File(canonicalDir, fileName).canonicalFile
            // Strict path traversal confinement check
            if (!target.path.startsWith(canonicalDir.path + File.separator)) return null

            target.writeBytes(bytes)
            "file://${target.absolutePath}"
        }.getOrNull()
    }

    private fun readBytesFromUri(context: Context, rawUri: String): ByteArray? {
        val uri = Uri.parse(rawUri)
        return when (uri.scheme?.lowercase()) {
            "file", null -> {
                val path = uri.path ?: rawUri
                val f = File(path)
                if (f.isFile) f.readBytes() else null
            }
            "content" -> context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            else -> null
        }
    }

    private fun downscaleToCompactJpeg(rawBytes: ByteArray): ByteArray? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
        val srcW = bounds.outWidth
        val srcH = bounds.outHeight
        if (srcW <= 0 || srcH <= 0) return null

        var sample = 1
        while (max(srcW / sample, srcH / sample) > MAX_EDGE_PX * 2) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts) ?: return null
        val longest = max(decoded.width, decoded.height)
        val finalBitmap = if (longest > MAX_EDGE_PX) {
            val scale = MAX_EDGE_PX.toFloat() / longest.toFloat()
            val targetW = (decoded.width * scale).roundToInt().coerceAtLeast(1)
            val targetH = (decoded.height * scale).roundToInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(decoded, targetW, targetH, true).also {
                if (it !== decoded) decoded.recycle()
            }
        } else {
            decoded
        }
        return try {
            val out = ByteArrayOutputStream()
            finalBitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            out.toByteArray()
        } finally {
            finalBitmap.recycle()
        }
    }
}

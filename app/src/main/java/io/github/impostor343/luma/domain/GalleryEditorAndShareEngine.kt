package io.github.impostor343.luma.domain

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import io.github.impostor343.luma.data.db.GalleryCategoryEntity
import io.github.impostor343.luma.data.db.GalleryMediaEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.min
import kotlin.math.roundToInt

enum class GalleryCropRatio(val label: String, val ratio: Float?) {
    ORIGINAL("Original", null),
    SQUARE_1_1("1:1", 1f),
    PORTRAIT_4_5("4:5", 4f / 5f),
    LANDSCAPE_16_9("16:9", 16f / 9f)
}

enum class GalleryFilterPreset(val label: String) {
    ORIGINAL("Original"),
    WARM("Warm"),
    COOL("Cool"),
    VINTAGE("Vintage"),
    BW("B&W"),
    FADE("Fade"),
    VIVID("Vivid"),
    SEPIA("Sepia"),
    BOTANICAL("Sage")
}

@Serializable
data class GalleryEditSpec(
    val cropRatio: String = GalleryCropRatio.ORIGINAL.name,
    val rotateDegrees: Int = 0,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val filterPreset: String = GalleryFilterPreset.ORIGINAL.name,
    val brightness: Float = 0f,     // -60f .. +60f
    val contrast: Float = 1f,       // 0.6f .. 1.6f
    val saturation: Float = 1f      // 0f .. 2f
) {
    fun normalized(): GalleryEditSpec = copy(
        rotateDegrees = ((rotateDegrees % 360) + 360) % 360,
        brightness = brightness.coerceIn(-60f, 60f),
        contrast = contrast.coerceIn(0.6f, 1.6f),
        saturation = saturation.coerceIn(0f, 2f)
    )

    fun toJson(): String = json.encodeToString(normalized())

    val hasEdits: Boolean
        get() = cropRatio != GalleryCropRatio.ORIGINAL.name ||
            rotateDegrees % 360 != 0 ||
            flipHorizontal ||
            flipVertical ||
            filterPreset != GalleryFilterPreset.ORIGINAL.name ||
            brightness != 0f ||
            contrast != 1f ||
            saturation != 1f

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        fun fromJson(raw: String): GalleryEditSpec {
            if (raw.isBlank()) return GalleryEditSpec()
            return runCatching { json.decodeFromString<GalleryEditSpec>(raw) }.getOrDefault(GalleryEditSpec())
        }
    }
}

@Serializable
data class GalleryShareCardOptions(
    val includeImage: Boolean = true,
    val includeTitle: Boolean = true,
    val includeCaption: Boolean = true,
    val includeDate: Boolean = true,
    val includeCategory: Boolean = true,
    val includeAudioLabel: Boolean = true,
    val includeCommentsSummary: Boolean = false
)

object GalleryBitmapEditor {

    fun buildColorMatrix(spec: GalleryEditSpec): ColorMatrix {
        val result = ColorMatrix()
        val preset = runCatching { GalleryFilterPreset.valueOf(spec.filterPreset) }
            .getOrDefault(GalleryFilterPreset.ORIGINAL)

        when (preset) {
            GalleryFilterPreset.ORIGINAL -> Unit
            GalleryFilterPreset.WARM -> result.postConcat(
                ColorMatrix(
                    floatArrayOf(
                        1.08f, 0f, 0f, 0f, 10f,
                        0f, 1.02f, 0f, 0f, 4f,
                        0f, 0f, 0.90f, 0f, -6f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
            GalleryFilterPreset.COOL -> result.postConcat(
                ColorMatrix(
                    floatArrayOf(
                        0.92f, 0f, 0f, 0f, -4f,
                        0f, 1.02f, 0f, 0f, 4f,
                        0f, 0f, 1.12f, 0f, 10f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
            GalleryFilterPreset.VINTAGE -> result.postConcat(
                ColorMatrix(
                    floatArrayOf(
                        1.04f, 0.08f, 0.04f, 0f, 12f,
                        0.04f, 0.96f, 0.02f, 0f, 8f,
                        0.02f, 0.06f, 0.78f, 0f, 2f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
            GalleryFilterPreset.BW -> {
                val bw = ColorMatrix().apply { setSaturation(0f) }
                result.postConcat(bw)
            }
            GalleryFilterPreset.FADE -> result.postConcat(
                ColorMatrix(
                    floatArrayOf(
                        0.88f, 0f, 0f, 0f, 22f,
                        0f, 0.88f, 0f, 0f, 22f,
                        0f, 0f, 0.88f, 0f, 20f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
            GalleryFilterPreset.VIVID -> {
                val sat = ColorMatrix().apply { setSaturation(1.42f) }
                result.postConcat(sat)
                result.postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            1.08f, 0f, 0f, 0f, -6f,
                            0f, 1.08f, 0f, 0f, -6f,
                            0f, 0f, 1.08f, 0f, -6f,
                            0f, 0f, 0f, 1f, 0f
                        )
                    )
                )
            }
            GalleryFilterPreset.SEPIA -> result.postConcat(
                ColorMatrix(
                    floatArrayOf(
                        0.393f, 0.769f, 0.189f, 0f, 0f,
                        0.349f, 0.686f, 0.168f, 0f, 0f,
                        0.272f, 0.534f, 0.131f, 0f, 0f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
            GalleryFilterPreset.BOTANICAL -> result.postConcat(
                ColorMatrix(
                    floatArrayOf(
                        0.93f, 0.04f, 0f, 0f, 2f,
                        0.03f, 1.05f, 0.02f, 0f, 6f,
                        0f, 0.05f, 0.94f, 0f, 4f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
        }

        val satMatrix = ColorMatrix().apply { setSaturation(spec.saturation.coerceIn(0f, 2f)) }
        result.postConcat(satMatrix)

        val c = spec.contrast.coerceIn(0.6f, 1.6f)
        val b = spec.brightness.coerceIn(-60f, 60f)
        val t = (1f - c) * 128f + b
        result.postConcat(
            ColorMatrix(
                floatArrayOf(
                    c, 0f, 0f, 0f, t,
                    0f, c, 0f, 0f, t,
                    0f, 0f, c, 0f, t,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
        return result
    }

    fun applyEdits(source: Bitmap, rawSpec: GalleryEditSpec): Bitmap {
        val spec = rawSpec.normalized()
        // Step 1: Rotate & flip
        val matrix = Matrix().apply {
            if (spec.rotateDegrees != 0) postRotate(spec.rotateDegrees.toFloat())
            val sx = if (spec.flipHorizontal) -1f else 1f
            val sy = if (spec.flipVertical) -1f else 1f
            if (sx != 1f || sy != 1f) postScale(sx, sy)
        }
        val transformed = Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)

        // Step 2: Center crop to target ratio
        val cropEnum = runCatching { GalleryCropRatio.valueOf(spec.cropRatio) }
            .getOrDefault(GalleryCropRatio.ORIGINAL)
        val cropped = if (cropEnum.ratio != null) {
            val targetRatio = cropEnum.ratio
            val w = transformed.width
            val h = transformed.height
            val currentRatio = w.toFloat() / h.toFloat()
            val (cw, ch) = if (currentRatio > targetRatio) {
                (h * targetRatio).roundToInt().coerceAtLeast(1) to h
            } else {
                w to (w / targetRatio).roundToInt().coerceAtLeast(1)
            }
            val left = ((w - cw) / 2).coerceAtLeast(0)
            val top = ((h - ch) / 2).coerceAtLeast(0)
            val cBmp = Bitmap.createBitmap(transformed, left, top, cw.coerceAtMost(w - left), ch.coerceAtMost(h - top))
            if (cBmp !== transformed) transformed.recycle()
            cBmp
        } else {
            transformed
        }

        // Step 3: Filter + adjustments
        val output = Bitmap.createBitmap(cropped.width, cropped.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(buildColorMatrix(spec))
        }
        canvas.drawBitmap(cropped, 0f, 0f, paint)
        if (cropped !== source) cropped.recycle()
        return output
    }

    /** Saves an edited JPEG into private Gallery storage and returns (editedPath, thumbPath, width, height, sizeBytes). */
    fun saveEditedPhoto(
        context: Context,
        sourcePath: String,
        spec: GalleryEditSpec
    ): EditedPhotoResult? {
        val base = GalleryStorage.decodeSampledBitmapWithExif(sourcePath, maxDim = 2048) ?: return null
        val edited = applyEdits(base, spec)
        base.recycle()
        val id = UUID.randomUUID().toString()
        val editedFile = File(GalleryStorage.editedDir(context), "edit_${id}.jpg")
        val thumbFile = File(GalleryStorage.thumbsDir(context), "edit_${id}_thumb.jpg")
        val ok = GalleryStorage.saveScaledJpeg(edited, editedFile, maxDim = 1920, quality = 92)
        GalleryStorage.saveScaledJpeg(edited, thumbFile, maxDim = 640, quality = 85)
        val w = edited.width
        val h = edited.height
        edited.recycle()
        if (!ok || !editedFile.exists()) return null
        return EditedPhotoResult(
            editedPath = editedFile.absolutePath,
            thumbnailPath = thumbFile.absolutePath.takeIf { File(it).exists() } ?: editedFile.absolutePath,
            width = w,
            height = h,
            fileSizeBytes = editedFile.length()
        )
    }
}

data class EditedPhotoResult(
    val editedPath: String,
    val thumbnailPath: String,
    val width: Int,
    val height: Int,
    val fileSizeBytes: Long
)

/** Renders a clean editorial LUMA memory card PNG and shares it via FileProvider. */
object GalleryShareCardRenderer {

    fun renderCardBitmap(
        item: GalleryMediaEntity,
        category: GalleryCategoryEntity?,
        commentsCount: Int,
        options: GalleryShareCardOptions,
        todayIso: String
    ): Bitmap {
        val cardWidth = 1080
        val pad = 64
        val innerW = cardWidth - pad * 2
        val bgColor = Color.parseColor("#F4F1EA")
        val surfaceColor = Color.parseColor("#FFFFFF")
        val primaryColor = Color.parseColor("#4F6D5A")
        val textColor = Color.parseColor("#1E2421")
        val mutedColor = Color.parseColor("#616B64")
        val chipBg = Color.parseColor("#E6ECE6")

        val imagePath = if (item.mediaType == GalleryMediaType.VIDEO.key) {
            item.thumbnailPath.ifBlank { item.localFilePath }
        } else {
            item.localFilePath
        }
        val photoBmp = if (options.includeImage) {
            GalleryStorage.decodeSampledBitmapWithExif(imagePath, maxDim = 1200)
        } else null

        val imageDrawHeight = if (photoBmp != null) {
            val aspect = photoBmp.height.toFloat() / photoBmp.width.coerceAtLeast(1).toFloat()
            (innerW * aspect).roundToInt().coerceIn(520, 1060)
        } else 0

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColor
            textSize = 48f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        val captionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColor
            textSize = 34f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryColor
            textSize = 27f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val subtlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = mutedColor
            textSize = 24f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }

        val showTitle = options.includeTitle && item.title.isNotBlank()
        val showCaption = options.includeCaption && item.caption.isNotBlank()
        val showCategory = options.includeCategory && category != null
        val showDate = options.includeDate
        val showAudio = options.includeAudioLabel && (item.audioIsBuiltIn || item.audioTitle.isNotBlank())
        val showComments = options.includeCommentsSummary && commentsCount > 0

        val titleLayout = if (showTitle) {
            StaticLayout.Builder.obtain(item.title, 0, item.title.length, titlePaint, innerW - 64)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setMaxLines(3)
                .build()
        } else null

        val captionLayout = if (showCaption) {
            StaticLayout.Builder.obtain(item.caption, 0, item.caption.length, captionPaint, innerW - 64)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(6f, 1.0f)
                .setMaxLines(8)
                .build()
        } else null

        var contentH = 44 // Top card padding
        if (showCategory || showDate) contentH += 56
        if (photoBmp != null) contentH += imageDrawHeight + 36
        if (titleLayout != null) contentH += titleLayout.height + 20
        if (captionLayout != null) contentH += captionLayout.height + 24
        if (showAudio || showComments) contentH += 54
        contentH += 72 // footer brand line
        val cardHeight = (pad * 2 + contentH).coerceAtLeast(520)

        val out = Bitmap.createBitmap(cardWidth, cardHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(bgColor)

        val cardRect = RectF(pad.toFloat(), pad.toFloat(), (cardWidth - pad).toFloat(), (cardHeight - pad).toFloat())
        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = surfaceColor }
        canvas.drawRoundRect(cardRect, 44f, 44f, cardPaint)
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#DCD8CE")
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
        }
        canvas.drawRoundRect(cardRect, 44f, 44f, borderPaint)

        val x = (pad + 32).toFloat()
        var y = (pad + 42).toFloat()

        // Top row: Category chip + Date
        if (showCategory || showDate) {
            if (showCategory && category != null) {
                val catText = category.name.uppercase()
                val textW = metaPaint.measureText(catText)
                val pillRect = RectF(x, y, x + textW + 40f, y + 44f)
                canvas.drawRoundRect(pillRect, 22f, 22f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = chipBg })
                canvas.drawText(catText, x + 20f, y + 31f, metaPaint)
            }
            if (showDate) {
                val dateLabel = GalleryDomain.prettyDayLabel(item.dateIso, todayIso).replace("Today • ", "")
                val dw = subtlePaint.measureText(dateLabel)
                canvas.drawText(dateLabel, (cardWidth - pad - 32 - dw), y + 31f, subtlePaint)
            }
            y += 66f
        }

        // Photo/Video frame
        if (photoBmp != null) {
            val imgRect = RectF(x, y, (cardWidth - pad - 32).toFloat(), y + imageDrawHeight)
            val clipPath = Path().apply { addRoundRect(imgRect, 28f, 28f, Path.Direction.CW) }
            canvas.save()
            canvas.clipPath(clipPath)
            val srcRect = centerCropRect(photoBmp.width, photoBmp.height, imgRect.width() / imgRect.height())
            canvas.drawBitmap(photoBmp, srcRect, imgRect, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            canvas.restore()
            if (item.mediaType == GalleryMediaType.VIDEO.key) {
                val badgeRect = RectF(imgRect.right - 148f, imgRect.top + 20f, imgRect.right - 20f, imgRect.top + 66f)
                canvas.drawRoundRect(badgeRect, 23f, 23f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(175, 20, 24, 21)
                })
                val vp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    textSize = 24f
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                }
                canvas.drawText("VIDEO", badgeRect.left + 26f, badgeRect.top + 31f, vp)
            }
            photoBmp.recycle()
            y += imageDrawHeight + 36f
        }

        // Title
        if (titleLayout != null) {
            canvas.save()
            canvas.translate(x, y)
            titleLayout.draw(canvas)
            canvas.restore()
            y += titleLayout.height + 18f
        }

        // Caption
        if (captionLayout != null) {
            canvas.save()
            canvas.translate(x, y)
            captionLayout.draw(canvas)
            canvas.restore()
            y += captionLayout.height + 24f
        }

        // Audio / Comments chips
        if (showAudio || showComments) {
            var cx = x
            if (showAudio) {
                val label = "♪ ${item.audioTitle.ifBlank { GalleryDefaultAudio.DEFAULT_CLIP_LABEL }}"
                val shortLabel = if (label.length > 36) label.take(35) + "…" else label
                val w = subtlePaint.measureText(shortLabel)
                val r = RectF(cx, y, cx + w + 36f, y + 44f)
                canvas.drawRoundRect(r, 22f, 22f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = chipBg })
                canvas.drawText(shortLabel, cx + 18f, y + 30f, Paint(subtlePaint).apply { color = primaryColor })
                cx += r.width() + 16f
            }
            if (showComments) {
                val label = if (commentsCount == 1) "1 note" else "$commentsCount notes"
                val w = subtlePaint.measureText(label)
                val r = RectF(cx, y, cx + w + 36f, y + 44f)
                canvas.drawRoundRect(r, 22f, 22f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = chipBg })
                canvas.drawText(label, cx + 18f, y + 30f, subtlePaint)
            }
            y += 58f
        }

        // Editorial footer
        val footerY = (cardHeight - pad - 32).toFloat()
        canvas.drawLine(x, footerY - 30f, (cardWidth - pad - 32).toFloat(), footerY - 30f, Paint().apply {
            color = Color.parseColor("#E4E0D6")
            strokeWidth = 2f
        })
        canvas.drawText("LUMA MEMORY", x, footerY, Paint(metaPaint).apply {
            letterSpacing = 0.14f
            textSize = 22f
        })
        return out
    }

    fun exportAndShareCard(
        context: Context,
        item: GalleryMediaEntity,
        category: GalleryCategoryEntity?,
        commentsCount: Int,
        options: GalleryShareCardOptions,
        todayIso: String
    ): Boolean {
        return runCatching {
            val bmp = renderCardBitmap(item, category, commentsCount, options, todayIso)
            val dir = GalleryStorage.shareCacheDir(context)
            val outFile = File(dir, "luma_memory_${System.currentTimeMillis()}.png")
            FileOutputStream(outFile).use { stream ->
                bmp.compress(Bitmap.CompressFormat.PNG, 95, stream)
            }
            bmp.recycle()
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                outFile
            )
            val captionShare = buildString {
                if (options.includeTitle && item.title.isNotBlank()) append(item.title)
                if (options.includeCaption && item.caption.isNotBlank()) {
                    if (isNotEmpty()) append("\n")
                    append(item.caption)
                }
            }
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                if (captionShare.isNotBlank()) {
                    putExtra(Intent.EXTRA_TEXT, captionShare)
                }
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(send, "Share LUMA memory card").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }

    private fun centerCropRect(srcW: Int, srcH: Int, targetAspect: Float): Rect {
        val safeAspect = targetAspect.coerceAtLeast(0.1f)
        val srcAspect = srcW.toFloat() / srcH.coerceAtLeast(1).toFloat()
        return if (srcAspect > safeAspect) {
            val newW = (srcH * safeAspect).roundToInt().coerceIn(1, srcW)
            val left = (srcW - newW) / 2
            Rect(left, 0, left + newW, srcH)
        } else {
            val newH = (srcW / safeAspect).roundToInt().coerceIn(1, srcH)
            val top = (srcH - newH) / 2
            Rect(0, top, srcW, top + newH)
        }
    }
}

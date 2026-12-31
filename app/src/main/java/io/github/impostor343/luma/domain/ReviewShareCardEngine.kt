package io.github.impostor343.luma.domain

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.FileProvider
import io.github.impostor343.luma.data.db.ReviewEntity
import io.github.impostor343.luma.data.model.ReviewCategory
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Official editorial templates for shareable social-media review cards.
 */
enum class ReviewCardTemplate(
    val label: String,
    val bgTopHex: String,
    val bgBottomHex: String,
    val surfaceHex: String,
    val primaryTextHex: String,
    val secondaryTextHex: String,
    val accentHex: String,
    val dividerHex: String,
    val starHex: String,
    val proHex: String,
    val conHex: String,
    val isDark: Boolean,
    val useSerifTitle: Boolean = false
) {
    EDITORIAL_PAPER(
        label = "Editorial",
        bgTopHex = "#FBF9F4",
        bgBottomHex = "#F1ECE2",
        surfaceHex = "#FFFFFF",
        primaryTextHex = "#14161A",
        secondaryTextHex = "#5A5E66",
        accentHex = "#1F3A5F",
        dividerHex = "#DDD5C6",
        starHex = "#C98A16",
        proHex = "#1B7A54",
        conHex = "#B43C46",
        isDark = false,
        useSerifTitle = true
    ),
    CINEMA_NOIR(
        label = "Cinema",
        bgTopHex = "#0B0F19",
        bgBottomHex = "#182033",
        surfaceHex = "#1F2940",
        primaryTextHex = "#F8FAFC",
        secondaryTextHex = "#A3B1C6",
        accentHex = "#F59E0B",
        dividerHex = "#2E3B56",
        starHex = "#FBBF24",
        proHex = "#34D399",
        conHex = "#FB7185",
        isDark = true,
        useSerifTitle = false
    ),
    SWISS_MINIMAL(
        label = "Minimal",
        bgTopHex = "#FFFFFF",
        bgBottomHex = "#F8FAFC",
        surfaceHex = "#F1F5F9",
        primaryTextHex = "#09090B",
        secondaryTextHex = "#64748B",
        accentHex = "#09090B",
        dividerHex = "#E2E8F0",
        starHex = "#09090B",
        proHex = "#15803D",
        conHex = "#BE123C",
        isDark = false,
        useSerifTitle = false
    ),
    MAGAZINE_COVER(
        label = "Magazine",
        bgTopHex = "#111827",
        bgBottomHex = "#1E1B4B",
        surfaceHex = "#262D42",
        primaryTextHex = "#FFFFFF",
        secondaryTextHex = "#CBD5E1",
        accentHex = "#A78BFA",
        dividerHex = "#475569",
        starHex = "#FDE047",
        proHex = "#6EE7B7",
        conHex = "#FDA4AF",
        isDark = true,
        useSerifTitle = true
    ),
    ACADEMY_REPORT(
        label = "Academic",
        bgTopHex = "#F4F7FB",
        bgBottomHex = "#E9EFF7",
        surfaceHex = "#FFFFFF",
        primaryTextHex = "#0F172A",
        secondaryTextHex = "#475569",
        accentHex = "#2563EB",
        dividerHex = "#CBD5E1",
        starHex = "#D97706",
        proHex = "#059669",
        conHex = "#DC2626",
        isDark = false,
        useSerifTitle = false
    ),
    SUNSET_WARM(
        label = "Warm Clay",
        bgTopHex = "#F8EFE8",
        bgBottomHex = "#EFE0D5",
        surfaceHex = "#FFF9F5",
        primaryTextHex = "#261813",
        secondaryTextHex = "#6E5246",
        accentHex = "#9A3412",
        dividerHex = "#DFCABE",
        starHex = "#B45309",
        proHex = "#166534",
        conHex = "#991B1B",
        isDark = false,
        useSerifTitle = true
    )
}

/**
 * Social-media export aspect ratios rendered at crisp high resolution.
 */
enum class ReviewCardAspect(
    val label: String,
    val widthPx: Int,
    val heightPx: Int
) {
    PORTRAIT_4_5("Feed 4:5", 1080, 1350),
    STORY_9_16("Story 9:16", 1080, 1920),
    SQUARE_1_1("Square 1:1", 1080, 1080),
    LANDSCAPE_16_9("Wide 16:9", 1280, 720);

    val ratio: Float get() = widthPx.toFloat() / heightPx.toFloat()
}

data class ReviewShareCardOptions(
    val template: ReviewCardTemplate = ReviewCardTemplate.EDITORIAL_PAPER,
    val aspect: ReviewCardAspect = ReviewCardAspect.PORTRAIT_4_5,
    val includePoster: Boolean = true,
    val includeCategoryBadge: Boolean = true,
    val includeRating: Boolean = true,
    val includeDate: Boolean = true,
    val includeMetaDetails: Boolean = true,
    val includeExamScore: Boolean = true,
    val includeWrittenReview: Boolean = true,
    val includeGoodThings: Boolean = true,
    val includeBadThings: Boolean = true,
    val includeKeyTakeaways: Boolean = true,
    val includeFavouriteMoments: Boolean = true,
    val includeTags: Boolean = true,
    val includePersonalNotes: Boolean = false,
    val includeSpoilerBadge: Boolean = false,
    val includeBranding: Boolean = true,
    val reviewerSignature: String = ""
)

data class ReviewCardAvailableSections(
    val hasPoster: Boolean,
    val hasMetaDetails: Boolean,
    val hasExamScore: Boolean,
    val hasWrittenReview: Boolean,
    val hasGoodThings: Boolean,
    val hasBadThings: Boolean,
    val hasKeyTakeaways: Boolean,
    val hasFavouriteMoments: Boolean,
    val hasTags: Boolean,
    val hasPersonalNotes: Boolean
)

/**
 * Pure Kotlin renderer & exporter for official, social-ready LUMA review cards.
 */
object ReviewShareCardEngine {

    fun suggestedTemplateFor(category: String): ReviewCardTemplate = when (category) {
        ReviewCategory.MOVIES.name, ReviewCategory.SERIES.name -> ReviewCardTemplate.CINEMA_NOIR
        ReviewCategory.EXAMS.name,
        ReviewCategory.LECTURES.name,
        ReviewCategory.STUDY_TOPICS.name,
        ReviewCategory.BYTEWISE.name -> ReviewCardTemplate.ACADEMY_REPORT
        ReviewCategory.BOOKS.name -> ReviewCardTemplate.SUNSET_WARM
        else -> ReviewCardTemplate.EDITORIAL_PAPER
    }

    fun isTenPointScale(category: String): Boolean =
        category == ReviewCategory.MOVIES.name || category == ReviewCategory.SERIES.name

    fun categoryDisplayLabel(review: ReviewEntity): String =
        ReviewCategory.entries.firstOrNull { it.name == review.category }?.label
            ?: review.customCategory.ifBlank { review.category }

    fun extractMetaParts(review: ReviewEntity): List<String> = buildList {
        if (review.episodeRef.isNotBlank()) {
            val cleanRef = if (review.seriesId != null && review.episodeRef.startsWith(review.seriesId)) {
                review.episodeRef.removePrefix(review.seriesId)
            } else {
                review.episodeRef
            }
            if (cleanRef.isNotBlank()) add(cleanRef)
        }
        if (review.genre.isNotBlank()) add(review.genre.trim())
        if (review.difficulty.isNotBlank()) add(review.difficulty.trim())
        if (review.emotionalReaction.isNotBlank()) add(review.emotionalReaction.trim())
    }

    fun extractTags(review: ReviewEntity): List<String> =
        review.tagsCsv.split(",")
            .map { it.trim().removePrefix("#") }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(Locale.US) }

    fun availableSections(review: ReviewEntity): ReviewCardAvailableSections =
        ReviewCardAvailableSections(
            hasPoster = !review.coverUri.isNullOrBlank(),
            hasMetaDetails = extractMetaParts(review).isNotEmpty(),
            hasExamScore = review.category == ReviewCategory.EXAMS.name &&
                (review.examMaxMarks > 0.0 || review.examScoredMarks > 0.0),
            hasWrittenReview = review.writtenReview.isNotBlank(),
            hasGoodThings = review.goodThings.isNotBlank(),
            hasBadThings = review.badThings.isNotBlank(),
            hasKeyTakeaways = review.keyTakeaways.isNotBlank() || review.whatWasLearned.isNotBlank(),
            hasFavouriteMoments = review.favouriteMoments.isNotBlank(),
            hasTags = extractTags(review).isNotEmpty(),
            hasPersonalNotes = review.personalNotes.isNotBlank()
        )

    fun buildShareCaption(review: ReviewEntity, options: ReviewShareCardOptions): String = buildString {
        if (options.includeSpoilerBadge) {
            append("[Contains Spoilers]\n")
        }
        append(review.title.trim())
        if (options.includeCategoryBadge) {
            append(" (${categoryDisplayLabel(review)})")
        }
        if (options.includeRating) {
            if (isTenPointScale(review.category)) {
                append(" — ${String.format(Locale.US, "%.1f/10", review.rating)}")
            } else {
                append(" — ★ ${String.format(Locale.US, "%.1f/5", review.rating)}")
            }
        }
        if (options.includeExamScore && review.category == ReviewCategory.EXAMS.name && review.examMaxMarks > 0.0) {
            val scored = ExamReviewScoring.formatScoreNum(review.examScoredMarks)
            val max = ExamReviewScoring.formatScoreNum(review.examMaxMarks)
            val pct = ((review.examScoredMarks / review.examMaxMarks) * 100.0).coerceIn(0.0, 100.0)
            append("\nScore: $scored/$max (${String.format(Locale.US, "%.0f%%", pct)})")
        }
        if (options.includeMetaDetails) {
            val meta = extractMetaParts(review)
            if (meta.isNotEmpty()) append("\n${meta.joinToString(" • ")}")
        }
        if (options.includeWrittenReview && review.writtenReview.isNotBlank()) {
            append("\n\n\"${review.writtenReview.trim()}\"")
        }
        if (options.includeGoodThings && review.goodThings.isNotBlank()) {
            append("\n\n+ Highlights: ${review.goodThings.trim()}")
        }
        if (options.includeBadThings && review.badThings.isNotBlank()) {
            append("\n- Drawbacks: ${review.badThings.trim()}")
        }
        if (options.includeKeyTakeaways) {
            val takeaway = listOf(review.keyTakeaways, review.whatWasLearned)
                .map { it.trim() }
                .firstOrNull { it.isNotEmpty() }
            if (takeaway != null) append("\n\nKey takeaway: $takeaway")
        }
        if (options.includeFavouriteMoments && review.favouriteMoments.isNotBlank()) {
            append("\n\nFavourite moment: ${review.favouriteMoments.trim()}")
        }
        if (options.includePersonalNotes && review.personalNotes.isNotBlank()) {
            append("\n\nNotes: ${review.personalNotes.trim()}")
        }
        if (options.includeDate && review.dateIso.isNotBlank()) {
            append("\n\n${review.dateIso}")
        }
        if (options.includeTags) {
            val tags = extractTags(review).take(6)
            if (tags.isNotEmpty()) {
                append("\n")
                append(tags.joinToString(" ") { "#${it.replace(' ', '_')}" })
            }
        }
        val sig = options.reviewerSignature.trim()
        if (sig.isNotEmpty()) {
            append("\n— $sig")
        }
        if (options.includeBranding) {
            append("\nReviewed in LUMA")
        }
    }.trim()

    fun decodeCoverBitmap(context: Context, coverUri: String?, maxDimPx: Int = 1080): Bitmap? {
        if (coverUri.isNullOrBlank()) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            openStreamOrFile(context, coverUri, bounds)
            val srcMax = maxOf(bounds.outWidth, bounds.outHeight)
            var sample = 1
            while (srcMax / (sample * 2) >= maxDimPx) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sample.coerceAtLeast(1)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            openStreamOrFile(context, coverUri, decodeOpts)
        }.getOrNull()
    }

    private fun openStreamOrFile(context: Context, rawUri: String, opts: BitmapFactory.Options): Bitmap? {
        return when {
            rawUri.startsWith("content://") || rawUri.startsWith("file://") -> {
                context.contentResolver.openInputStream(Uri.parse(rawUri))?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, opts)
                }
            }
            else -> {
                val f = File(rawUri)
                if (f.exists()) BitmapFactory.decodeFile(f.absolutePath, opts) else null
            }
        }
    }

    fun renderCardBitmap(
        review: ReviewEntity,
        options: ReviewShareCardOptions,
        coverBitmap: Bitmap? = null,
        scaleFactor: Float = 1f
    ): Bitmap {
        val tpl = options.template
        val w = (options.aspect.widthPx * scaleFactor).roundToInt().coerceAtLeast(360)
        val h = (options.aspect.heightPx * scaleFactor).roundToInt().coerceAtLeast(240)
        val s = w.toFloat() / options.aspect.widthPx.toFloat()
        val isWide = options.aspect == ReviewCardAspect.LANDSCAPE_16_9
        val isStory = options.aspect == ReviewCardAspect.STORY_9_16
        val isSquare = options.aspect == ReviewCardAspect.SQUARE_1_1

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)

        val bgTop = Color.parseColor(tpl.bgTopHex)
        val bgBot = Color.parseColor(tpl.bgBottomHex)
        val surfaceColor = Color.parseColor(tpl.surfaceHex)
        val primaryText = Color.parseColor(tpl.primaryTextHex)
        val secondaryText = Color.parseColor(tpl.secondaryTextHex)
        val accentColor = Color.parseColor(tpl.accentHex)
        val dividerColor = Color.parseColor(tpl.dividerHex)
        val starColor = Color.parseColor(tpl.starHex)
        val proColor = Color.parseColor(tpl.proHex)
        val conColor = Color.parseColor(tpl.conHex)

        // 1. Background gradient
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, w.toFloat() * 0.35f, h.toFloat(),
                bgTop, bgBot, Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)

        // Magazine template: rich soft poster backdrop overlay if cover exists
        val showPoster = options.includePoster && coverBitmap != null && !coverBitmap.isRecycled
        if (tpl == ReviewCardTemplate.MAGAZINE_COVER && showPoster && coverBitmap != null) {
            val crop = centerCropRect(coverBitmap.width, coverBitmap.height, w.toFloat() / h.toFloat())
            val artPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { alpha = 105 }
            canvas.drawBitmap(coverBitmap, crop, RectF(0f, 0f, w.toFloat(), h.toFloat()), artPaint)
            val scrim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, 0f, h.toFloat(),
                    intArrayOf(
                        Color.argb(175, 10, 12, 22),
                        Color.argb(215, 12, 14, 28),
                        Color.argb(248, 12, 14, 26)
                    ),
                    floatArrayOf(0f, 0.45f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), scrim)
        }

        // Subtle academic top accent bar
        if (tpl == ReviewCardTemplate.ACADEMY_REPORT) {
            canvas.drawRect(0f, 0f, w.toFloat(), 18f * s, Paint().apply { color = accentColor })
        }

        val outerPad = (when {
            isWide -> 44f
            isStory -> 60f
            else -> 54f
        }) * s
        val innerPad = (when {
            isWide -> 34f
            isSquare -> 38f
            else -> 44f
        }) * s

        // Outer editorial frame
        val cardRect = RectF(outerPad, outerPad, w - outerPad, h - outerPad)
        val frameRadius = (if (tpl == ReviewCardTemplate.SWISS_MINIMAL) 8f else 34f) * s
        val cardFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (tpl == ReviewCardTemplate.MAGAZINE_COVER && showPoster) {
                Color.argb(150, 18, 22, 36)
            } else {
                Color.argb(if (tpl.isDark) 215 else 242, Color.red(surfaceColor), Color.green(surfaceColor), Color.blue(surfaceColor))
            }
        }
        if (tpl != ReviewCardTemplate.EDITORIAL_PAPER || isStory) {
            canvas.drawRoundRect(cardRect, frameRadius, frameRadius, cardFillPaint)
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = (if (tpl == ReviewCardTemplate.SWISS_MINIMAL) 2.5f else 1.8f) * s
            color = if (tpl == ReviewCardTemplate.MAGAZINE_COVER) Color.argb(72, 255, 255, 255) else dividerColor
        }
        canvas.drawRoundRect(cardRect, frameRadius, frameRadius, borderPaint)

        // Subtle decorative quote mark on Editorial / Warm Clay
        if (tpl.useSerifTitle && !isWide) {
            val qPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(if (tpl.isDark) 34 else 24, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
                textSize = 230f * s
                typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            }
            canvas.drawText("“", cardRect.left + innerPad * 0.45f, cardRect.bottom - innerPad * 2.2f, qPaint)
        }

        val leftX = cardRect.left + innerPad
        val rightX = cardRect.right - innerPad
        val contentW = (rightX - leftX).roundToInt().coerceAtLeast(100)
        var y = cardRect.top + innerPad

        // Footer reservation height
        val footerHeight = (if (options.includeBranding || options.includeDate || options.reviewerSignature.isNotBlank()) {
            if (isWide) 62f else 82f
        } else 20f) * s
        val maxBodyY = cardRect.bottom - innerPad - footerHeight

        val titleTypeface = if (tpl.useSerifTitle) {
            Typeface.create(Typeface.SERIF, Typeface.BOLD)
        } else {
            Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val bodyTypeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        val boldSans = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        val monoBold = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)

        // 2. Top row: Category pill + Spoiler badge (left) and small Official Mark (right)
        var drewTopRow = false
        var pillX = leftX
        if (options.includeCategoryBadge) {
            val catLabel = categoryDisplayLabel(review).uppercase(Locale.US)
            pillX += drawPill(
                canvas = canvas,
                text = catLabel,
                x = pillX,
                y = y,
                bgColor = Color.argb(if (tpl.isDark) 52 else 28, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)),
                textColor = if (tpl.isDark && tpl != ReviewCardTemplate.CINEMA_NOIR) primaryText else accentColor,
                textSize = (if (isWide) 18f else 21f) * s,
                typeface = boldSans,
                scale = s
            ) + 12f * s
            drewTopRow = true
        }
        if (options.includeSpoilerBadge) {
            drawPill(
                canvas = canvas,
                text = "SPOILER WARNING",
                x = pillX,
                y = y,
                bgColor = Color.argb(if (tpl.isDark) 72 else 34, 220, 38, 38),
                textColor = if (tpl.isDark) Color.parseColor("#FCA5A5") else Color.parseColor("#B91C1C"),
                textSize = (if (isWide) 17f else 19f) * s,
                typeface = boldSans,
                scale = s
            )
            drewTopRow = true
        }
        if (options.includeBranding) {
            val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = secondaryText
                textSize = (if (isWide) 18f else 20f) * s
                typeface = monoBold
                letterSpacing = 0.14f
                textAlign = Paint.Align.RIGHT
            }
            canvas.drawText("LUMA REVIEW", rightX, y + (if (isWide) 24f else 28f) * s, brandPaint)
            drewTopRow = true
        }
        if (drewTopRow) {
            y += (if (isWide) 52f else 68f) * s
        }

        // 3. Header section: Larger Poster (left, photo or custom initials tile) + Title / Meta / Rating / Exam score
        val isMediaScale = isTenPointScale(review.category)
        val hasPosterNow = showPoster && (coverBitmap != null || isMediaScale)
        val posterW = if (hasPosterNow) {
            (when {
                isWide -> 232f
                isSquare -> 208f
                isStory -> 276f
                else -> 252f
            }) * s
        } else 0f
        val posterH = if (hasPosterNow) posterW * 1.46f else 0f
        val headerTextX = if (hasPosterNow) leftX + posterW + (if (isWide) 30f else 34f) * s else leftX
        val headerTextW = (rightX - headerTextX).roundToInt().coerceAtLeast(100)
        var headerY = y

        if (hasPosterNow) {
            val pRect = RectF(leftX, y, leftX + posterW, y + posterH)
            val pRadius = 20f * s
            // Soft shadow behind poster
            val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(if (tpl.isDark) 125 else 48, 0, 0, 0)
            }
            canvas.drawRoundRect(
                RectF(pRect.left + 4f * s, pRect.top + 9f * s, pRect.right + 4f * s, pRect.bottom + 9f * s),
                pRadius, pRadius, shadowPaint
            )
            val path = Path().apply { addRoundRect(pRect, pRadius, pRadius, Path.Direction.CW) }
            canvas.save()
            canvas.clipPath(path)
            if (coverBitmap != null) {
                val src = centerCropRect(coverBitmap.width, coverBitmap.height, pRect.width() / pRect.height())
                canvas.drawBitmap(coverBitmap, src, pRect, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            } else {
                val palette = intArrayOf(
                    Color.rgb(74, 107, 138), Color.rgb(58, 107, 82), Color.rgb(156, 94, 72),
                    Color.rgb(107, 92, 140), Color.rgb(153, 122, 66), Color.rgb(62, 115, 125)
                )
                val base = palette[(review.title.lowercase(Locale.US).hashCode() and 0x7fffffff) % palette.size]
                val dark = Color.rgb(
                    (Color.red(base) * 0.65f).toInt().coerceIn(0, 255),
                    (Color.green(base) * 0.65f).toInt().coerceIn(0, 255),
                    (Color.blue(base) * 0.72f).toInt().coerceIn(0, 255)
                )
                val gradPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(pRect.left, pRect.top, pRect.right, pRect.bottom, base, dark, Shader.TileMode.CLAMP)
                }
                canvas.drawRect(pRect, gradPaint)
                val initials = review.coverText.trim()
                    .ifBlank {
                        review.title.split(" ", "-").filter { it.isNotBlank() }
                            .map { it.first().uppercaseChar() }.joinToString("")
                    }
                    .take(4)
                    .uppercase(Locale.US)
                val initPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    textAlign = Paint.Align.CENTER
                    typeface = monoBold
                    textSize = (when {
                        initials.length <= 2 -> 64f
                        initials.length == 3 -> 52f
                        else -> 42f
                    }) * s
                }
                val fm = initPaint.fontMetrics
                val initBaseline = pRect.centerY() - (fm.ascent + fm.descent) / 2f
                canvas.drawText(initials, pRect.centerX(), initBaseline, initPaint)
                canvas.drawLine(
                    pRect.centerX() - 28f * s,
                    initBaseline + 22f * s,
                    pRect.centerX() + 28f * s,
                    initBaseline + 22f * s,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.argb(120, 255, 255, 255)
                        strokeWidth = 3f * s
                    }
                )
            }
            canvas.restore()
            canvas.drawRoundRect(pRect, pRadius, pRadius, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 1.8f * s
                color = Color.argb(if (tpl.isDark) 78 else 38, 255, 255, 255)
            })
        }

        // Title
        val titleSize = (when {
            isWide -> if (review.title.length > 26) 40f else 48f
            isSquare -> if (review.title.length > 26) 44f else 54f
            isStory -> if (review.title.length > 26) 52f else 62f
            else -> if (review.title.length > 26) 48f else 56f
        }) * s
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryText
            textSize = titleSize
            typeface = titleTypeface
        }
        val titleLayout = buildStaticLayout(review.title.ifBlank { "Untitled Review" }, titlePaint, headerTextW, maxLines = 3)
        canvas.save()
        canvas.translate(headerTextX, headerY)
        titleLayout.draw(canvas)
        canvas.restore()
        headerY += titleLayout.height + 12f * s

        // Meta line (episode / genre / difficulty / reaction)
        if (options.includeMetaDetails) {
            val metaParts = extractMetaParts(review)
            if (metaParts.isNotEmpty()) {
                val metaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = secondaryText
                    textSize = (if (isWide) 21f else 24f) * s
                    typeface = boldSans
                }
                val metaLayout = buildStaticLayout(metaParts.joinToString("  •  "), metaPaint, headerTextW, maxLines = 2)
                canvas.save()
                canvas.translate(headerTextX, headerY)
                metaLayout.draw(canvas)
                canvas.restore()
                headerY += metaLayout.height + 14f * s
            }
        }

        // Rating row: numeric-only score badge for 0–10 media (NO stars), 5 stars for 1–5 academic/other reviews
        if (options.includeRating) {
            val isTen = isTenPointScale(review.category)
            if (isTen) {
                val scoreAccent = when {
                    review.rating >= 8.0f -> Color.rgb(16, 185, 129)
                    review.rating >= 6.0f -> starColor
                    review.rating >= 4.0f -> Color.rgb(249, 115, 22)
                    else -> secondaryText
                }
                val badgeH = (if (isWide) 62f else 72f) * s
                val numText = String.format(Locale.US, "%.1f", review.rating)
                val denText = " / 10"
                val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = scoreAccent
                    textSize = (if (isWide) 36f else 42f) * s
                    typeface = monoBold
                }
                val denPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(195, Color.red(scoreAccent), Color.green(scoreAccent), Color.blue(scoreAccent))
                    textSize = (if (isWide) 22f else 25f) * s
                    typeface = monoBold
                }
                val numW = numPaint.measureText(numText)
                val denW = denPaint.measureText(denText)
                val padH = 20f * s
                val badgeRect = RectF(headerTextX, headerY, headerTextX + numW + denW + padH * 2f, headerY + badgeH)
                canvas.drawRoundRect(
                    badgeRect, 14f * s, 14f * s,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.argb(if (tpl.isDark) 52 else 30, Color.red(scoreAccent), Color.green(scoreAccent), Color.blue(scoreAccent))
                    }
                )
                canvas.drawRoundRect(
                    badgeRect, 14f * s, 14f * s,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeWidth = 1.8f * s
                        color = Color.argb(if (tpl.isDark) 130 else 92, Color.red(scoreAccent), Color.green(scoreAccent), Color.blue(scoreAccent))
                    }
                )
                val fmNum = numPaint.fontMetrics
                val baseLine = badgeRect.centerY() - (fmNum.ascent + fmNum.descent) / 2f
                canvas.drawText(numText, badgeRect.left + padH, baseLine, numPaint)
                canvas.drawText(denText, badgeRect.left + padH + numW, baseLine, denPaint)
                headerY += badgeH + 16f * s
            } else {
                val starCount = 5
                val filledFloat = review.rating.coerceIn(0f, 5f)
                val starSize = (if (isWide) 26f else 31f) * s
                val starGap = 7f * s
                for (i in 0 until starCount) {
                    val cx = headerTextX + starSize / 2f + i * (starSize + starGap)
                    val cy = headerY + starSize / 2f + 2f * s
                    val fraction = (filledFloat - i).coerceIn(0f, 1f)
                    drawStar(canvas, cx, cy, starSize / 2f, starColor, Color.argb(if (tpl.isDark) 65 else 45, Color.red(secondaryText), Color.green(secondaryText), Color.blue(secondaryText)), fraction)
                }
                val scoreStr = String.format(Locale.US, "%.1f / 5", review.rating)
                val scorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = primaryText
                    textSize = (if (isWide) 25f else 30f) * s
                    typeface = monoBold
                }
                val scoreX = headerTextX + starCount * (starSize + starGap) + 12f * s
                canvas.drawText(scoreStr, scoreX, headerY + starSize * 0.84f, scorePaint)
                headerY += starSize + 18f * s
            }
        }

        // Exam Score pill & mini progress bar (for EXAMS only)
        if (options.includeExamScore && review.category == ReviewCategory.EXAMS.name &&
            (review.examMaxMarks > 0.0 || review.examScoredMarks > 0.0)
        ) {
            val scoredStr = ExamReviewScoring.formatScoreNum(review.examScoredMarks)
            val maxStr = ExamReviewScoring.formatScoreNum(review.examMaxMarks)
            val pct = if (review.examMaxMarks > 0.0) {
                ((review.examScoredMarks / review.examMaxMarks) * 100.0).coerceIn(0.0, 100.0)
            } else 0.0
            val fmtLabel = PaperFormatType.fromCode(review.examFormat.ifBlank { "MID_SEM_CO" }).shortLabel
            val badgeText = "SCORE  $scoredStr / $maxStr  •  ${String.format(Locale.US, "%.0f%%", pct)}  •  $fmtLabel"
            drawPill(
                canvas = canvas,
                text = badgeText,
                x = headerTextX,
                y = headerY,
                bgColor = Color.argb(if (tpl.isDark) 60 else 28, Color.red(proColor), Color.green(proColor), Color.blue(proColor)),
                textColor = proColor,
                textSize = (if (isWide) 18f else 20f) * s,
                typeface = monoBold,
                scale = s
            )
            headerY += (if (isWide) 44f else 52f) * s
        }

        y = maxOf(headerY, if (hasPosterNow) y + posterH + 10f * s else headerY) + (if (isWide) 16f else 24f) * s

        // Hairline divider under header
        canvas.drawLine(leftX, y, rightX, y, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = dividerColor
            strokeWidth = 1.6f * s
        })
        y += (if (isWide) 20f else 28f) * s

        // 4. Written review body (auto-scales slightly if long so it fits beautifully)
        if (options.includeWrittenReview && review.writtenReview.isNotBlank() && y < maxBodyY - 60f * s) {
            val text = review.writtenReview.trim()
            val remainingH = (maxBodyY - y).toInt()
            val targetMaxLines = when {
                isWide -> 4
                isSquare -> 6
                isStory -> 12
                else -> 8
            }
            val baseQuoteSize = (when {
                isWide -> 24f
                isSquare -> 26f
                isStory -> 31f
                else -> 28f
            }) * s
            val quoteSize = when {
                text.length > 420 -> baseQuoteSize * 0.78f
                text.length > 260 -> baseQuoteSize * 0.88f
                else -> baseQuoteSize
            }
            val accentBarW = 6f * s
            val quoteX = leftX + accentBarW + 18f * s
            val quoteW = (rightX - quoteX).roundToInt().coerceAtLeast(80)
            val quotePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = primaryText
                textSize = quoteSize
                typeface = if (tpl.useSerifTitle) {
                    Typeface.create(Typeface.SERIF, Typeface.ITALIC)
                } else {
                    bodyTypeface
                }
            }
            val maxHeightCap = (remainingH * if (review.goodThings.isBlank() && review.badThings.isBlank()) 0.85f else 0.56f).toInt()
                .coerceAtLeast((quoteSize * 2f).toInt())
            var quoteLayout = buildStaticLayout("“$text”", quotePaint, quoteW, maxLines = targetMaxLines)
            while (quoteLayout.height > maxHeightCap && quotePaint.textSize > 19f * s) {
                quotePaint.textSize -= 1.5f * s
                quoteLayout = buildStaticLayout("“$text”", quotePaint, quoteW, maxLines = targetMaxLines)
            }
            // Left vertical editorial bar
            canvas.drawRoundRect(
                RectF(leftX, y + 4f * s, leftX + accentBarW, y + quoteLayout.height - 2f * s),
                accentBarW / 2f, accentBarW / 2f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor }
            )
            canvas.save()
            canvas.translate(quoteX, y)
            quoteLayout.draw(canvas)
            canvas.restore()
            y += quoteLayout.height + (if (isWide) 18f else 28f) * s
        }

        // 5. Two-column Highlights / Drawbacks (Good & Bad Things)
        val showGood = options.includeGoodThings && review.goodThings.isNotBlank()
        val showBad = options.includeBadThings && review.badThings.isNotBlank()
        if ((showGood || showBad) && y < maxBodyY - 64f * s) {
            val colGap = 24f * s
            val colW = if (showGood && showBad) ((contentW - colGap) / 2f).roundToInt() else contentW
            var maxColH = 0f
            val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = (if (isWide) 17f else 19f) * s
                typeface = boldSans
                letterSpacing = 0.08f
            }
            val itemPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = primaryText
                textSize = (if (isWide) 19f else 22f) * s
                typeface = bodyTypeface
            }
            val colMaxLines = if (isWide) 2 else if (isStory) 5 else 3

            if (showGood) {
                labelPaint.color = proColor
                canvas.drawText("+ HIGHLIGHTS", leftX, y + 18f * s, labelPaint)
                val lay = buildStaticLayout(review.goodThings.trim(), itemPaint, colW, maxLines = colMaxLines)
                canvas.save()
                canvas.translate(leftX, y + 28f * s)
                lay.draw(canvas)
                canvas.restore()
                maxColH = maxOf(maxColH, 28f * s + lay.height)
            }
            if (showBad) {
                val bx = if (showGood) leftX + colW + colGap else leftX
                labelPaint.color = conColor
                canvas.drawText("− DRAWBACKS", bx, y + 18f * s, labelPaint)
                val lay = buildStaticLayout(review.badThings.trim(), itemPaint, colW, maxLines = colMaxLines)
                canvas.save()
                canvas.translate(bx, y + 28f * s)
                lay.draw(canvas)
                canvas.restore()
                maxColH = maxOf(maxColH, 28f * s + lay.height)
            }
            y += maxColH + (if (isWide) 16f else 24f) * s
        }

        // 6. Key Takeaways / What Was Learned
        if (options.includeKeyTakeaways && y < maxBodyY - 58f * s) {
            val takeaway = listOf(review.keyTakeaways, review.whatWasLearned)
                .map { it.trim() }
                .firstOrNull { it.isNotEmpty() }
            if (takeaway != null) {
                y = drawLabeledSection(
                    canvas = canvas,
                    label = "KEY TAKEAWAY",
                    text = takeaway,
                    x = leftX,
                    y = y,
                    width = contentW,
                    labelColor = accentColor,
                    textColor = secondaryText,
                    scale = s,
                    isWide = isWide,
                    maxLines = if (isStory) 4 else 2
                )
            }
        }

        // 7. Favourite Moments
        if (options.includeFavouriteMoments && review.favouriteMoments.isNotBlank() && y < maxBodyY - 58f * s) {
            y = drawLabeledSection(
                canvas = canvas,
                label = "FAVOURITE MOMENT",
                text = review.favouriteMoments.trim(),
                x = leftX,
                y = y,
                width = contentW,
                labelColor = accentColor,
                textColor = secondaryText,
                scale = s,
                isWide = isWide,
                maxLines = if (isStory) 4 else 2
            )
        }

        // 8. Personal Notes (opt-in only)
        if (options.includePersonalNotes && review.personalNotes.isNotBlank() && y < maxBodyY - 58f * s) {
            y = drawLabeledSection(
                canvas = canvas,
                label = "NOTES",
                text = review.personalNotes.trim(),
                x = leftX,
                y = y,
                width = contentW,
                labelColor = secondaryText,
                textColor = secondaryText,
                scale = s,
                isWide = isWide,
                maxLines = if (isStory) 3 else 2
            )
        }

        // 9. Tags row (anchored neatly just above footer if room allows)
        if (options.includeTags) {
            val tags = extractTags(review).take(if (isWide) 5 else 6)
            if (tags.isNotEmpty() && y < maxBodyY - 40f * s) {
                var tx = leftX
                val pillSize = (if (isWide) 16f else 19f) * s
                for (tag in tags) {
                    val label = "#$tag"
                    val estW = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        textSize = pillSize
                        typeface = boldSans
                    }.measureText(label) + 28f * s
                    if (tx + estW > rightX) break
                    drawPill(
                        canvas = canvas,
                        text = label,
                        x = tx,
                        y = maxBodyY - 48f * s,
                        bgColor = Color.argb(if (tpl.isDark) 42 else 18, Color.red(primaryText), Color.green(primaryText), Color.blue(primaryText)),
                        textColor = secondaryText,
                        textSize = pillSize,
                        typeface = boldSans,
                        scale = s
                    )
                    tx += estW + 10f * s
                }
            }
        }

        // 10. Official Footer
        if (options.includeBranding || options.includeDate || options.reviewerSignature.isNotBlank()) {
            val footerTopY = cardRect.bottom - innerPad - footerHeight + 16f * s
            canvas.drawLine(leftX, footerTopY, rightX, footerTopY, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = dividerColor
                strokeWidth = 1.4f * s
            })
            val textY = cardRect.bottom - innerPad - (if (isWide) 4f else 8f) * s
            val sig = options.reviewerSignature.trim()
            val leftFooter = buildList {
                if (sig.isNotEmpty()) add("— $sig")
                if (options.includeDate && review.dateIso.isNotBlank()) add(review.dateIso)
            }.joinToString("  •  ")
            if (leftFooter.isNotEmpty()) {
                canvas.drawText(leftFooter, leftX, textY, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = secondaryText
                    textSize = (if (isWide) 18f else 21f) * s
                    typeface = boldSans
                })
            }
            if (options.includeBranding) {
                canvas.drawText("LUMA  •  PERSONAL REVIEW", rightX, textY, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = accentColor
                    textSize = (if (isWide) 16f else 18f) * s
                    typeface = monoBold
                    letterSpacing = 0.12f
                    textAlign = Paint.Align.RIGHT
                })
            }
        }

        return out
    }

    private fun drawLabeledSection(
        canvas: Canvas,
        label: String,
        text: String,
        x: Float,
        y: Float,
        width: Int,
        labelColor: Int,
        textColor: Int,
        scale: Float,
        isWide: Boolean,
        maxLines: Int
    ): Float {
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = labelColor
            textSize = (if (isWide) 16f else 18f) * scale
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.10f
        }
        canvas.drawText(label, x, y + 18f * scale, labelPaint)
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColor
            textSize = (if (isWide) 19f else 22f) * scale
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val lay = buildStaticLayout(text, bodyPaint, width, maxLines = maxLines)
        canvas.save()
        canvas.translate(x, y + 28f * scale)
        lay.draw(canvas)
        canvas.restore()
        return y + 28f * scale + lay.height + (if (isWide) 14f else 20f) * scale
    }

    private fun drawPill(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        bgColor: Int,
        textColor: Int,
        textSize: Float,
        typeface: Typeface,
        scale: Float
    ): Float {
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColor
            this.textSize = textSize
            this.typeface = typeface
            letterSpacing = 0.06f
        }
        val padH = 16f * scale
        val height = textSize + 18f * scale
        val textW = textPaint.measureText(text)
        val pillW = textW + padH * 2f
        val rect = RectF(x, y, x + pillW, y + height)
        canvas.drawRoundRect(rect, height / 2f, height / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = bgColor
        })
        val fm = textPaint.fontMetrics
        val textY = rect.centerY() - (fm.ascent + fm.descent) / 2f
        canvas.drawText(text, x + padH, textY, textPaint)
        return pillW
    }

    private fun drawStar(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        outerRadius: Float,
        filledColor: Int,
        emptyColor: Int,
        fraction: Float
    ) {
        val path = Path()
        val innerRadius = outerRadius * 0.45f
        for (i in 0 until 10) {
            val angle = Math.toRadians((i * 36.0) - 90.0)
            val r = if (i % 2 == 0) outerRadius else innerRadius
            val px = cx + (r * cos(angle)).toFloat()
            val py = cy + (r * sin(angle)).toFloat()
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = emptyColor })
        if (fraction > 0f) {
            canvas.save()
            if (fraction < 1f) {
                canvas.clipRect(
                    cx - outerRadius,
                    cy - outerRadius,
                    cx - outerRadius + (outerRadius * 2f * fraction),
                    cy + outerRadius
                )
            }
            canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = filledColor })
            canvas.restore()
        }
    }

    private fun buildStaticLayout(
        text: String,
        paint: TextPaint,
        widthPx: Int,
        maxLines: Int
    ): StaticLayout {
        val safeW = widthPx.coerceAtLeast(32)
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, safeW)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, 1.18f)
            .setEllipsize(TextUtils.TruncateAt.END)
            .setMaxLines(maxLines.coerceAtLeast(1))
            .build()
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

    /**
     * Renders a full-resolution PNG into cache/gallery_share and launches the Android share sheet
     * so the card can be posted straight to Instagram, WhatsApp, X, Telegram, etc.
     */
    fun exportAndShare(
        context: Context,
        review: ReviewEntity,
        options: ReviewShareCardOptions
    ): Boolean {
        return runCatching {
            val cover = if (options.includePoster) decodeCoverBitmap(context, review.coverUri) else null
            val bmp = renderCardBitmap(review, options, coverBitmap = cover, scaleFactor = 1f)
            cover?.recycle()
            val dir = GalleryStorage.shareCacheDir(context)
            // Keep cache tidy by writing a clean timestamped PNG
            val slug = review.title.lowercase(Locale.US)
                .replace(Regex("[^a-z0-9]+"), "_")
                .trim('_')
                .take(28)
                .ifEmpty { "review" }
            val outFile = File(dir, "luma_review_${slug}_${System.currentTimeMillis()}.png")
            FileOutputStream(outFile).use { stream ->
                bmp.compress(Bitmap.CompressFormat.PNG, 95, stream)
            }
            bmp.recycle()
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                outFile
            )
            val caption = buildShareCaption(review, options)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                if (caption.isNotBlank()) {
                    putExtra(Intent.EXTRA_TEXT, caption)
                }
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(send, "Share Review Card").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }

    /**
     * Saves the rendered PNG card directly to Pictures/LUMA Reviews so users can archive or
     * upload it anywhere manually.
     */
    fun saveToGallery(
        context: Context,
        review: ReviewEntity,
        options: ReviewShareCardOptions
    ): Boolean {
        return runCatching {
            val cover = if (options.includePoster) decodeCoverBitmap(context, review.coverUri) else null
            val bmp = renderCardBitmap(review, options, coverBitmap = cover, scaleFactor = 1f)
            cover?.recycle()
            val slug = review.title.lowercase(Locale.US)
                .replace(Regex("[^a-z0-9]+"), "_")
                .trim('_')
                .take(28)
                .ifEmpty { "review" }
            val fileName = "LUMA_${slug}_${System.currentTimeMillis()}.png"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/LUMA Reviews")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@runCatching false.also { bmp.recycle() }
            resolver.openOutputStream(uri)?.use { stream ->
                bmp.compress(Bitmap.CompressFormat.PNG, 96, stream)
            }
            bmp.recycle()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            true
        }.getOrDefault(false)
    }
}

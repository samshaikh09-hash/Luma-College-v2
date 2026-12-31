package io.github.impostor343.luma.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import android.widget.RemoteViews
import io.github.impostor343.luma.MainActivity
import io.github.impostor343.luma.R
import io.github.impostor343.luma.data.db.LumaDatabase
import io.github.impostor343.luma.data.prefs.LumaPreferences
import io.github.impostor343.luma.domain.SubjectInitials
import io.github.impostor343.luma.domain.SubjectVisuals
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Editable visual & layout configuration for the Subjects Notes & Materials widget.
 */
data class SubjectsGridWidgetConfig(
    val customTitle: String = "", // "" = active semester name
    val subtitleText: String = "NOTES & MATERIALS",
    val showHeader: Boolean = true,
    val showMetaLabel: Boolean = true,
    val metaMode: String = META_COUNTS, // COUNTS, CODE, NAME, INITIALS, NONE
    val showInitialsUnderIcon: Boolean = false,
    val tileShape: String = SHAPE_SQUIRCLE, // SQUIRCLE, ROUNDED, CIRCLE, SHARP
    val iconSizeDp: Int = 56, // 42..68
    val tileOpacityPercent: Int = 100, // 50..100
    val cardStyle: String = CARD_TRANSPARENT, // TRANSPARENT, FROSTED, DARK_GLASS, LIGHT_CARD
    val labelColorHex: String = "#FFFFFF",
    val showTileBorder: Boolean = true,
    val showShadow: Boolean = true,
    val maxSubjects: Int = 12,
    val hiddenSubjectIds: Set<String> = emptySet()
) {
    companion object {
        const val META_COUNTS = "COUNTS"
        const val META_CODE = "CODE"
        const val META_NAME = "NAME"
        const val META_INITIALS = "INITIALS"
        const val META_NONE = "NONE"

        const val SHAPE_SQUIRCLE = "SQUIRCLE"
        const val SHAPE_ROUNDED = "ROUNDED"
        const val SHAPE_CIRCLE = "CIRCLE"
        const val SHAPE_SHARP = "SHARP"

        const val CARD_TRANSPARENT = "TRANSPARENT"
        const val CARD_FROSTED = "FROSTED"
        const val CARD_DARK_GLASS = "DARK_GLASS"
        const val CARD_LIGHT_CARD = "LIGHT_CARD"

        private const val K_TITLE = "sg_custom_title"
        private const val K_SUBTITLE = "sg_subtitle"
        private const val K_SHOW_HEADER = "sg_show_header"
        private const val K_SHOW_META = "sg_show_meta"
        private const val K_META_MODE = "sg_meta_mode"
        private const val K_SUB_INITIALS = "sg_sub_initials"
        private const val K_SHAPE = "sg_tile_shape"
        private const val K_ICON_SIZE = "sg_icon_size_dp"
        private const val K_OPACITY = "sg_tile_opacity"
        private const val K_CARD_STYLE = "sg_card_style"
        private const val K_LABEL_COLOR = "sg_label_color"
        private const val K_BORDER = "sg_tile_border"
        private const val K_SHADOW = "sg_tile_shadow"
        private const val K_MAX = "sg_max_subjects"
        private const val K_HIDDEN = "sg_hidden_subjects_csv"

        fun load(context: Context): SubjectsGridWidgetConfig {
            val prefs = LumaPreferences(context)
            val hiddenRaw = prefs.getWidgetPrefString(K_HIDDEN, "")
            val hiddenSet = hiddenRaw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            return SubjectsGridWidgetConfig(
                customTitle = prefs.getWidgetPrefString(K_TITLE, ""),
                subtitleText = prefs.getWidgetPrefString(K_SUBTITLE, "NOTES & MATERIALS"),
                showHeader = prefs.getWidgetPrefBoolean(K_SHOW_HEADER, true),
                showMetaLabel = prefs.getWidgetPrefBoolean(K_SHOW_META, true),
                metaMode = prefs.getWidgetPrefString(K_META_MODE, META_COUNTS),
                showInitialsUnderIcon = prefs.getWidgetPrefBoolean(K_SUB_INITIALS, false),
                tileShape = prefs.getWidgetPrefString(K_SHAPE, SHAPE_SQUIRCLE),
                iconSizeDp = prefs.getWidgetPrefInt(K_ICON_SIZE, 56).coerceIn(42, 68),
                tileOpacityPercent = prefs.getWidgetPrefInt(K_OPACITY, 100).coerceIn(50, 100),
                cardStyle = prefs.getWidgetPrefString(K_CARD_STYLE, CARD_TRANSPARENT),
                labelColorHex = prefs.getWidgetPrefString(K_LABEL_COLOR, "#FFFFFF"),
                showTileBorder = prefs.getWidgetPrefBoolean(K_BORDER, true),
                showShadow = prefs.getWidgetPrefBoolean(K_SHADOW, true),
                maxSubjects = prefs.getWidgetPrefInt(K_MAX, 12).coerceIn(1, 12),
                hiddenSubjectIds = hiddenSet
            )
        }

        fun save(context: Context, config: SubjectsGridWidgetConfig) {
            val prefs = LumaPreferences(context)
            prefs.setWidgetPrefString(K_TITLE, config.customTitle.trim().take(28))
            prefs.setWidgetPrefString(K_SUBTITLE, config.subtitleText.trim().take(28))
            prefs.setWidgetPrefBoolean(K_SHOW_HEADER, config.showHeader)
            prefs.setWidgetPrefBoolean(K_SHOW_META, config.showMetaLabel)
            prefs.setWidgetPrefString(K_META_MODE, config.metaMode)
            prefs.setWidgetPrefBoolean(K_SUB_INITIALS, config.showInitialsUnderIcon)
            prefs.setWidgetPrefString(K_SHAPE, config.tileShape)
            prefs.setWidgetPrefInt(K_ICON_SIZE, config.iconSizeDp.coerceIn(42, 68))
            prefs.setWidgetPrefInt(K_OPACITY, config.tileOpacityPercent.coerceIn(50, 100))
            prefs.setWidgetPrefString(K_CARD_STYLE, config.cardStyle)
            prefs.setWidgetPrefString(K_LABEL_COLOR, config.labelColorHex.trim().ifBlank { "#FFFFFF" })
            prefs.setWidgetPrefBoolean(K_BORDER, config.showTileBorder)
            prefs.setWidgetPrefBoolean(K_SHADOW, config.showShadow)
            prefs.setWidgetPrefInt(K_MAX, config.maxSubjects.coerceIn(1, 12))
            prefs.setWidgetPrefString(K_HIDDEN, config.hiddenSubjectIds.joinToString(","))
        }
    }
}

/**
 * Widget F (4×4): Customisable Subjects Notes & Materials Quick-Access Icon Grid Widget.
 * - Renders EVERY symbol from SubjectVisuals.iconOptions using exact Compose ImageVector paths.
 * - Never shows attendance percentages — displays only notes/materials/codes/initials per user style.
 * - Tapping any subject icon deep-links directly into that Subject's Study Vault.
 */
class SubjectsGridWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pendingResult = goAsync()
        updateWidgets(context, appWidgetManager, appWidgetIds) {
            pendingResult.finish()
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: android.os.Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        val pendingResult = goAsync()
        updateWidgets(context, appWidgetManager, intArrayOf(appWidgetId)) {
            pendingResult.finish()
        }
    }

    companion object {
        const val MAX_ICONS = 12

        private data class SlotIds(
            val containerId: Int,
            val iconId: Int,
            val metaId: Int
        )

        private val SLOTS = listOf(
            SlotIds(R.id.subgrid_slot_0, R.id.subgrid_icon_0, R.id.subgrid_meta_0),
            SlotIds(R.id.subgrid_slot_1, R.id.subgrid_icon_1, R.id.subgrid_meta_1),
            SlotIds(R.id.subgrid_slot_2, R.id.subgrid_icon_2, R.id.subgrid_meta_2),
            SlotIds(R.id.subgrid_slot_3, R.id.subgrid_icon_3, R.id.subgrid_meta_3),
            SlotIds(R.id.subgrid_slot_4, R.id.subgrid_icon_4, R.id.subgrid_meta_4),
            SlotIds(R.id.subgrid_slot_5, R.id.subgrid_icon_5, R.id.subgrid_meta_5),
            SlotIds(R.id.subgrid_slot_6, R.id.subgrid_icon_6, R.id.subgrid_meta_6),
            SlotIds(R.id.subgrid_slot_7, R.id.subgrid_icon_7, R.id.subgrid_meta_7),
            SlotIds(R.id.subgrid_slot_8, R.id.subgrid_icon_8, R.id.subgrid_meta_8),
            SlotIds(R.id.subgrid_slot_9, R.id.subgrid_icon_9, R.id.subgrid_meta_9),
            SlotIds(R.id.subgrid_slot_10, R.id.subgrid_icon_10, R.id.subgrid_meta_10),
            SlotIds(R.id.subgrid_slot_11, R.id.subgrid_icon_11, R.id.subgrid_meta_11)
        )

        fun refreshNow(context: Context) {
            val appCtx = context.applicationContext
            val mgr = AppWidgetManager.getInstance(appCtx)
            val ids = mgr.getAppWidgetIds(ComponentName(appCtx, SubjectsGridWidgetProvider::class.java))
            if (ids.isNotEmpty()) {
                updateWidgets(appCtx, mgr, ids)
            }
        }

        fun updateWidgets(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetIds: IntArray,
            onComplete: () -> Unit = {}
        ) {
            val appCtx = context.applicationContext
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val db = LumaDatabase.getInstance(appCtx)
                    val config = SubjectsGridWidgetConfig.load(appCtx)
                    val activeSem = db.collegeDao().getActiveSemester()
                    val allSubjects = if (activeSem != null) db.collegeDao().getSubjectsForSemester(activeSem.id) else emptyList()
                    val visibleSubjects = allSubjects
                        .filter { it.id !in config.hiddenSubjectIds }
                        .take(config.maxSubjects.coerceIn(1, MAX_ICONS))
                    val activeSubjectIds = visibleSubjects.map { it.id }.toSet()

                    val chapterCountBySubject = if (activeSubjectIds.isNotEmpty()) {
                        db.studyVaultDao().getAllChaptersSnapshot()
                            .filter { it.subjectId in activeSubjectIds }
                            .groupingBy { it.subjectId }
                            .eachCount()
                    } else emptyMap()

                    val materialCountBySubject = if (activeSubjectIds.isNotEmpty()) {
                        db.studyVaultDao().getAllMaterialsSnapshot()
                            .filter { it.subjectId in activeSubjectIds }
                            .groupingBy { it.subjectId }
                            .eachCount()
                    } else emptyMap()

                    val openCollegePi = PendingIntent.getActivity(
                        appCtx, 4799,
                        Intent(appCtx, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                            putExtra(MainActivity.EXTRA_OPEN_TAB, "college")
                        },
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )

                    val density = appCtx.resources.displayMetrics.density
                    val iconSizePx = (config.iconSizeDp * density).toInt().coerceIn(96, 256)
                    val labelArgb = runCatching { Color.parseColor(config.labelColorHex) }
                        .getOrDefault(
                            if (config.cardStyle == SubjectsGridWidgetConfig.CARD_LIGHT_CARD) Color.parseColor("#0F172A")
                            else Color.WHITE
                        )
                    val headerTextArgb = when (config.cardStyle) {
                        SubjectsGridWidgetConfig.CARD_LIGHT_CARD -> Color.parseColor("#0F172A")
                        SubjectsGridWidgetConfig.CARD_FROSTED -> Color.parseColor("#0F172A")
                        else -> labelArgb
                    }
                    val eyebrowArgb = when (config.cardStyle) {
                        SubjectsGridWidgetConfig.CARD_LIGHT_CARD, SubjectsGridWidgetConfig.CARD_FROSTED ->
                            Color.parseColor("#475569")
                        else -> Color.argb(215, Color.red(labelArgb), Color.green(labelArgb), Color.blue(labelArgb))
                    }
                    val backdropBmp = renderCardBackdrop(appCtx, config.cardStyle)

                    for (widgetId in appWidgetIds) {
                        val rv = RemoteViews(appCtx.packageName, R.layout.widget_subjects_grid)
                        rv.setOnClickPendingIntent(R.id.subgrid_widget_root, openCollegePi)

                        if (backdropBmp != null) {
                            rv.setImageViewBitmap(R.id.subgrid_bg_image, backdropBmp)
                            rv.setViewVisibility(R.id.subgrid_bg_image, View.VISIBLE)
                        } else {
                            rv.setViewVisibility(R.id.subgrid_bg_image, View.GONE)
                        }

                        // Header customization
                        rv.setViewVisibility(R.id.subgrid_header_container, if (config.showHeader) View.VISIBLE else View.GONE)
                        rv.setTextViewText(R.id.subgrid_eyebrow_title, config.subtitleText.ifBlank { "NOTES & MATERIALS" })
                        rv.setTextColor(R.id.subgrid_eyebrow_title, eyebrowArgb)
                        rv.setTextViewText(
                            R.id.subgrid_semester_title,
                            config.customTitle.ifBlank { activeSem?.name ?: "Luma Subjects" }
                        )
                        rv.setTextColor(R.id.subgrid_semester_title, headerTextArgb)
                        // Strictly hide any attendance badge on the Notes & Materials widget
                        rv.setViewVisibility(R.id.subgrid_overall_badge, View.GONE)

                        if (visibleSubjects.isEmpty()) {
                            rv.setViewVisibility(R.id.subgrid_empty_view, View.VISIBLE)
                            rv.setTextColor(R.id.subgrid_empty_view, headerTextArgb)
                            rv.setViewVisibility(R.id.subgrid_rows_container, View.GONE)
                            SLOTS.forEach { slot ->
                                rv.setViewVisibility(slot.containerId, View.GONE)
                                rv.setImageViewBitmap(slot.iconId, null)
                                rv.setTextViewText(slot.metaId, "")
                            }
                        } else {
                            rv.setViewVisibility(R.id.subgrid_empty_view, View.GONE)
                            rv.setViewVisibility(R.id.subgrid_rows_container, View.VISIBLE)
                            rv.setViewVisibility(R.id.subgrid_row_1, View.VISIBLE)
                            rv.setViewVisibility(R.id.subgrid_row_2, if (visibleSubjects.size > 4) View.VISIBLE else View.GONE)
                            rv.setViewVisibility(R.id.subgrid_row_3, if (visibleSubjects.size > 8) View.VISIBLE else View.GONE)

                            SLOTS.forEachIndexed { idx, slot ->
                                val sub = visibleSubjects.getOrNull(idx)
                                if (sub == null) {
                                    rv.setViewVisibility(slot.containerId, View.GONE)
                                    rv.setImageViewBitmap(slot.iconId, null)
                                    rv.setTextViewText(slot.metaId, "")
                                } else {
                                    rv.setViewVisibility(slot.containerId, View.VISIBLE)
                                    val initials = SubjectInitials.resolve(sub)
                                    val iconOpt = SubjectVisuals.optionForKey(sub.iconKey)
                                    val rawBg = runCatching { Color.parseColor(sub.colorHex) }
                                        .getOrDefault(Color.parseColor("#2563EB"))
                                    val tileAlpha = ((config.tileOpacityPercent.coerceIn(50, 100) / 100f) * 255).toInt()
                                    val bgColor = Color.argb(tileAlpha, Color.red(rawBg), Color.green(rawBg), Color.blue(rawBg))
                                    val fgColor = SubjectVisuals.resolveIconArgb(sub.iconColorHex, rawBg)

                                    val bmp = renderSubjectTileBitmap(
                                        iconVector = iconOpt.icon,
                                        initials = initials,
                                        showInitialsUnderIcon = config.showInitialsUnderIcon,
                                        bgColor = bgColor,
                                        fgColor = fgColor,
                                        shape = config.tileShape,
                                        showBorder = config.showTileBorder,
                                        showShadow = config.showShadow,
                                        sizePx = iconSizePx
                                    )
                                    rv.setImageViewBitmap(slot.iconId, bmp)

                                    val chCount = chapterCountBySubject[sub.id] ?: 0
                                    val matCount = materialCountBySubject[sub.id] ?: 0
                                    val metaStr = if (!config.showMetaLabel || config.metaMode == SubjectsGridWidgetConfig.META_NONE) {
                                        ""
                                    } else {
                                        when (config.metaMode) {
                                            SubjectsGridWidgetConfig.META_CODE -> sub.code.ifBlank { initials }
                                            SubjectsGridWidgetConfig.META_NAME -> sub.name.take(9)
                                            SubjectsGridWidgetConfig.META_INITIALS -> initials
                                            else -> when {
                                                chCount > 0 && matCount > 0 -> "${chCount}ch · $matCount"
                                                matCount > 0 -> "$matCount files"
                                                chCount > 0 -> "$chCount ch"
                                                sub.code.isNotBlank() -> sub.code.take(7)
                                                else -> sub.name.take(8)
                                            }
                                        }
                                    }
                                    rv.setViewVisibility(slot.metaId, if (metaStr.isBlank()) View.GONE else View.VISIBLE)
                                    rv.setTextViewText(slot.metaId, metaStr)
                                    rv.setTextColor(
                                        slot.metaId,
                                        when (config.cardStyle) {
                                            SubjectsGridWidgetConfig.CARD_LIGHT_CARD, SubjectsGridWidgetConfig.CARD_FROSTED ->
                                                Color.parseColor("#0F172A")
                                            else -> labelArgb
                                        }
                                    )

                                    val openSubjectIntent = Intent(appCtx, MainActivity::class.java).apply {
                                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                                        putExtra(MainActivity.EXTRA_OPEN_TAB, "college")
                                        putExtra(MainActivity.EXTRA_OPEN_SUBJECT_ID, sub.id)
                                    }
                                    val subPi = PendingIntent.getActivity(
                                        appCtx,
                                        4700 + idx,
                                        openSubjectIntent,
                                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                                    )
                                    rv.setOnClickPendingIntent(slot.containerId, subPi)
                                }
                            }
                        }

                        appWidgetManager.updateAppWidget(widgetId, rv)
                    }
                } finally {
                    onComplete()
                }
            }
        }

        private fun renderCardBackdrop(context: Context, cardStyle: String): Bitmap? {
            if (cardStyle == SubjectsGridWidgetConfig.CARD_TRANSPARENT) return null
            val density = context.resources.displayMetrics.density
            val w = 360
            val h = 360
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val radius = (22f * density).coerceIn(18f, 64f)
            val rect = RectF(2f, 2f, w - 2f, h - 2f)

            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = when (cardStyle) {
                    SubjectsGridWidgetConfig.CARD_FROSTED -> Color.parseColor("#C8FFFFFF")
                    SubjectsGridWidgetConfig.CARD_DARK_GLASS -> Color.parseColor("#B80F172A")
                    SubjectsGridWidgetConfig.CARD_LIGHT_CARD -> Color.parseColor("#F5FFFFFF")
                    else -> Color.TRANSPARENT
                }
            }
            val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2.5f
                color = when (cardStyle) {
                    SubjectsGridWidgetConfig.CARD_DARK_GLASS -> Color.parseColor("#47FFFFFF")
                    SubjectsGridWidgetConfig.CARD_FROSTED -> Color.parseColor("#99FFFFFF")
                    else -> Color.parseColor("#1F0F172A")
                }
            }
            canvas.drawRoundRect(rect, radius, radius, fillPaint)
            canvas.drawRoundRect(rect, radius, radius, strokePaint)
            return bmp
        }

        /**
         * Renders a crisp anti-aliased tile containing either the EXACT Compose [ImageVector]
         * symbol from SubjectVisuals.iconOptions OR bold subject initials.
         */
        fun renderSubjectTileBitmap(
            iconVector: androidx.compose.ui.graphics.vector.ImageVector?,
            initials: String,
            showInitialsUnderIcon: Boolean,
            bgColor: Int,
            fgColor: Int,
            shape: String,
            showBorder: Boolean,
            showShadow: Boolean,
            sizePx: Int
        ): Bitmap {
            val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val pad = sizePx * 0.08f
            val rect = RectF(pad, pad, sizePx - pad, sizePx - pad)

            val radius = when (shape) {
                SubjectsGridWidgetConfig.SHAPE_CIRCLE -> sizePx / 2f
                SubjectsGridWidgetConfig.SHAPE_ROUNDED -> sizePx * 0.22f
                SubjectsGridWidgetConfig.SHAPE_SHARP -> sizePx * 0.08f
                else -> sizePx * 0.32f // SQUIRCLE
            }

            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = bgColor
                style = Paint.Style.FILL
                if (showShadow) {
                    setShadowLayer(sizePx * 0.055f, 0f, sizePx * 0.024f, Color.argb(120, 0, 0, 0))
                }
            }
            canvas.drawRoundRect(rect, radius, radius, bgPaint)

            if (showBorder) {
                val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(82, 255, 255, 255)
                    style = Paint.Style.STROKE
                    strokeWidth = (sizePx * 0.026f).coerceAtLeast(2f)
                }
                canvas.drawRoundRect(rect, radius, radius, strokePaint)
            }

            if (iconVector != null) {
                if (showInitialsUnderIcon) {
                    VectorIconRenderer.drawImageVector(
                        canvas = canvas,
                        vector = iconVector,
                        centerX = sizePx / 2f,
                        centerY = sizePx * 0.40f,
                        targetSizePx = sizePx * 0.38f,
                        tintColor = fgColor
                    )
                    val initPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.argb(230, Color.red(fgColor), Color.green(fgColor), Color.blue(fgColor))
                        textSize = sizePx * 0.17f
                        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                        textAlign = Paint.Align.CENTER
                    }
                    val fm = initPaint.fontMetrics
                    val cy = sizePx * 0.74f - (fm.ascent + fm.descent) / 2f
                    canvas.drawText(initials.take(4), sizePx / 2f, cy, initPaint)
                } else {
                    VectorIconRenderer.drawImageVector(
                        canvas = canvas,
                        vector = iconVector,
                        centerX = sizePx / 2f,
                        centerY = sizePx / 2f,
                        targetSizePx = sizePx * 0.48f,
                        tintColor = fgColor
                    )
                }
            } else {
                val textScale = when (initials.length) {
                    1 -> 0.42f
                    2 -> 0.36f
                    3 -> 0.29f
                    else -> 0.24f
                }
                val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = fgColor
                    textSize = sizePx * textScale
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                }
                val fm = textPaint.fontMetrics
                val cy = sizePx / 2f - (fm.ascent + fm.descent) / 2f
                canvas.drawText(initials.take(4), sizePx / 2f, cy, textPaint)
            }
            return bmp
        }
    }
}

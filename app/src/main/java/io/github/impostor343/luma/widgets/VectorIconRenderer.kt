package io.github.impostor343.luma.widgets

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorNode
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath

/**
 * Renders any Compose [ImageVector] (including every Material Icons.Rounded.* symbol in
 * SubjectVisuals.iconOptions) directly onto an Android [Canvas] so home-screen AppWidgets
 * display the exact same symbols as the in-app UI with zero missing glyphs.
 */
object VectorIconRenderer {

    fun drawImageVector(
        canvas: Canvas,
        vector: ImageVector,
        centerX: Float,
        centerY: Float,
        targetSizePx: Float,
        tintColor: Int,
        alpha: Int = 255
    ) {
        val vpW = vector.viewportWidth.takeIf { it > 0f } ?: 24f
        val vpH = vector.viewportHeight.takeIf { it > 0f } ?: 24f
        val scale = targetSizePx / maxOf(vpW, vpH)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = tintColor
            this.alpha = alpha.coerceIn(0, 255)
            style = Paint.Style.FILL
            isDither = true
        }

        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = tintColor
            this.alpha = alpha.coerceIn(0, 255)
            style = Paint.Style.STROKE
            isDither = true
        }

        canvas.save()
        canvas.translate(centerX - (vpW * scale) / 2f, centerY - (vpH * scale) / 2f)
        canvas.scale(scale, scale)
        drawGroup(canvas, vector.root, paint, strokePaint)
        canvas.restore()
    }

    private fun drawGroup(
        canvas: Canvas,
        group: VectorGroup,
        fillPaint: Paint,
        strokePaint: Paint
    ) {
        canvas.save()
        canvas.translate(group.translationX, group.translationY)
        canvas.translate(group.pivotX, group.pivotY)
        if (group.rotation != 0f) canvas.rotate(group.rotation)
        if (group.scaleX != 1f || group.scaleY != 1f) canvas.scale(group.scaleX, group.scaleY)
        canvas.translate(-group.pivotX, -group.pivotY)

        for (i in 0 until group.size) {
            when (val node: VectorNode = group[i]) {
                is VectorGroup -> drawGroup(canvas, node, fillPaint, strokePaint)
                is VectorPath -> drawPath(canvas, node, fillPaint, strokePaint)
            }
        }
        canvas.restore()
    }

    private fun drawPath(
        canvas: Canvas,
        vPath: VectorPath,
        fillPaint: Paint,
        strokePaint: Paint
    ) {
        if (vPath.pathData.isEmpty()) return
        val androidPath: Path = runCatching {
            vPath.pathData.toPath().asAndroidPath()
        }.getOrNull() ?: return

        androidPath.fillType = if (vPath.pathFillType == PathFillType.EvenOdd) {
            Path.FillType.EVEN_ODD
        } else {
            Path.FillType.WINDING
        }

        if (vPath.fill != null) {
            val savedAlpha = fillPaint.alpha
            fillPaint.alpha = (savedAlpha * vPath.fillAlpha).toInt().coerceIn(0, 255)
            canvas.drawPath(androidPath, fillPaint)
            fillPaint.alpha = savedAlpha
        }

        if (vPath.stroke != null && vPath.strokeLineWidth > 0f) {
            val savedAlpha = strokePaint.alpha
            strokePaint.alpha = (savedAlpha * vPath.strokeAlpha).toInt().coerceIn(0, 255)
            strokePaint.strokeWidth = vPath.strokeLineWidth
            canvas.drawPath(androidPath, strokePaint)
            strokePaint.alpha = savedAlpha
        }
    }
}

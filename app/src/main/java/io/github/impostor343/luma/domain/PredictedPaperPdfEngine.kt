package io.github.impostor343.luma.domain

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class PredictedPaperPdfOptions(
    val includeAnswers: Boolean = false,
    val includeCoBadges: Boolean = true,
    val includePriorityTags: Boolean = true
)

/**
 * Generates clean, print-ready A4 PDF exam papers from a [PredictedPaperResult].
 * Supports opening in any PDF viewer, sharing via Android Share Sheet, and saving to Downloads.
 */
object PredictedPaperPdfEngine {

    private const val PAGE_WIDTH = 595 // A4 @ 72dpi
    private const val PAGE_HEIGHT = 842
    private const val MARGIN_X = 40f
    private const val MARGIN_TOP = 42f
    private const val MARGIN_BOTTOM = 44f
    private const val CONTENT_WIDTH = PAGE_WIDTH - MARGIN_X * 2f

    private val COLOR_INK = Color.rgb(20, 24, 33)
    private val COLOR_MUTED = Color.rgb(92, 102, 120)
    private val COLOR_ACCENT = Color.rgb(30, 100, 200)
    private val COLOR_ACCENT_SOFT = Color.rgb(236, 243, 253)
    private val COLOR_BORDER = Color.rgb(218, 224, 234)
    private val COLOR_SOFT_BG = Color.rgb(246, 248, 251)
    private val COLOR_HIGH = Color.rgb(198, 40, 40)
    private val COLOR_MED = Color.rgb(180, 105, 8)
    private val COLOR_LOW = Color.rgb(21, 128, 61)

    fun buildSuggestedFileName(subjectName: String, paper: PredictedPaperResult): String {
        val cleanSub = subjectName.trim().replace(Regex("[^A-Za-z0-9]+"), "_").trim('_').ifBlank { "Subject" }
        val cleanFmt = paper.format.shortLabel.replace(Regex("[^A-Za-z0-9]+"), "_").trim('_')
        val dateStamp = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
        return "LUMA_${cleanSub}_${cleanFmt}_${paper.maxScoreableMarks}M_$dateStamp.pdf"
    }

    fun generatePdfFile(
        context: Context,
        subjectName: String,
        subjectCode: String,
        paper: PredictedPaperResult,
        options: PredictedPaperPdfOptions = PredictedPaperPdfOptions()
    ): Result<File> = runCatching {
        val dir = File(context.cacheDir, "predicted_papers").apply { mkdirs() }
        val fileName = buildSuggestedFileName(subjectName, paper)
        val outFile = File(dir, fileName)

        val doc = PdfDocument()
        try {
            val renderer = PaperPdfRenderer(
                doc = doc,
                subjectName = subjectName,
                subjectCode = subjectCode,
                paper = paper,
                options = options
            )
            renderer.render()
            FileOutputStream(outFile).use { fos -> doc.writeTo(fos) }
        } finally {
            doc.close()
        }
        outFile
    }

    fun openPdf(context: Context, pdfFile: File): Result<Unit> = runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", pdfFile)
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/pdf")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is android.app.Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        context.startActivity(Intent.createChooser(viewIntent, "Open Predicted Paper PDF"))
    }

    fun sharePdf(
        context: Context,
        pdfFile: File,
        subjectName: String,
        paperTitle: String
    ): Result<Unit> = runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", pdfFile)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "$subjectName — $paperTitle")
            putExtra(Intent.EXTRA_TEXT, "$subjectName • $paperTitle (Generated with LUMA)")
            clipData = ClipData.newUri(context.contentResolver, "$subjectName Predicted Paper", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(shareIntent, "Share Predicted Paper PDF").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is android.app.Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        context.startActivity(chooser)
    }

    fun savePdfToDownloads(
        context: Context,
        sourceFile: File,
        displayName: String = sourceFile.name
    ): Result<Uri> = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/LUMA Papers")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not create file in Downloads.")
            resolver.openOutputStream(uri)?.use { out ->
                sourceFile.inputStream().use { input -> input.copyTo(out) }
            } ?: error("Could not open Downloads output stream.")
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            uri
        } else {
            @Suppress("DEPRECATION")
            val downloadsDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "LUMA Papers"
            ).apply { mkdirs() }
            val destFile = File(downloadsDir, displayName)
            sourceFile.copyTo(destFile, overwrite = true)
            MediaScannerConnection.scanFile(
                context,
                arrayOf(destFile.absolutePath),
                arrayOf("application/pdf"),
                null
            )
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", destFile)
        }
    }

    private class PaperPdfRenderer(
        private val doc: PdfDocument,
        private val subjectName: String,
        private val subjectCode: String,
        private val paper: PredictedPaperResult,
        private val options: PredictedPaperPdfOptions
    ) {
        private var pageNumber = 0
        private var currentPage: PdfDocument.Page? = null
        private var canvas: Canvas? = null
        private var y = MARGIN_TOP

        private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK
            textSize = 18f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        private val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_MUTED
            textSize = 9.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        private val eyebrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_ACCENT
            textSize = 8.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.08f
        }
        private val sectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_ACCENT
            textSize = 11f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        private val qHeaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK
            textSize = 11f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK
            textSize = 10f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        private val answerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(42, 63, 88)
            textSize = 9f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.ITALIC)
        }
        private val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_MUTED
            textSize = 8f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        private val marksPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK
            textSize = 9.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = COLOR_BORDER
            strokeWidth = 0.8f
        }
        private val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_MUTED
            textSize = 7.8f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }

        fun render() {
            startNewPage()
            drawHeaderBanner()

            when {
                paper.isTopicWise || paper.isBlueprint -> renderGroupedPaper()
                paper.format == PaperFormatType.MID_SEM_CO -> renderMidSem()
                paper.format == PaperFormatType.FINAL_GTU -> renderFinalGtu()
                else -> renderCustom()
            }

            if (options.includeAnswers && paper.slots.any { it.answerText.isNotBlank() }) {
                renderAnswerKey()
            }

            finishCurrentPage()
        }

        private fun startNewPage() {
            finishCurrentPage()
            pageNumber += 1
            val info = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
            val page = doc.startPage(info)
            currentPage = page
            canvas = page.canvas
            y = MARGIN_TOP
        }

        private fun finishCurrentPage() {
            val page = currentPage ?: return
            val c = page.canvas
            val footerY = PAGE_HEIGHT - 22f
            strokePaint.color = COLOR_BORDER
            c.drawLine(MARGIN_X, footerY - 12f, PAGE_WIDTH - MARGIN_X, footerY - 12f, strokePaint)
            footerPaint.textAlign = Paint.Align.LEFT
            c.drawText(
                "LUMA • $subjectName • Predicted Exam Paper",
                MARGIN_X,
                footerY,
                footerPaint
            )
            footerPaint.textAlign = Paint.Align.RIGHT
            c.drawText("Page $pageNumber", PAGE_WIDTH - MARGIN_X, footerY, footerPaint)
            doc.finishPage(page)
            currentPage = null
            canvas = null
        }

        private fun ensureSpace(neededHeight: Float) {
            if (y + neededHeight > PAGE_HEIGHT - MARGIN_BOTTOM) {
                startNewPage()
            }
        }

        private fun drawHeaderBanner() {
            val c = canvas ?: return
            val dateLabel = SimpleDateFormat("dd MMM yyyy", Locale.US).format(Date())
            val codePart = if (subjectCode.isNotBlank()) "  •  $subjectCode" else ""
            val instructions = when {
                paper.instructions.isNotBlank() -> paper.instructions
                paper.isTopicWise -> "Topic-wise practice paper • ${paper.maxScoreableMarks} Scoreable Marks."
                paper.isBlueprint -> "Custom blueprint paper (${paper.blueprintName}) • ${paper.maxScoreableMarks} Scoreable / ${paper.totalPrintedMarks} Printed Marks."
                paper.format == PaperFormatType.MID_SEM_CO -> "Attempt ANY 2 of 3 questions in each section (60 Scoreable / ${paper.totalPrintedMarks} Printed Marks)."
                paper.format == PaperFormatType.FINAL_GTU -> "Q-1 compulsory. Q-2 has OR only in (C). Q-3, Q-4 & Q-5 have full-question OR options (70 Scoreable Marks)."
                else -> "Custom marks practice paper • ${paper.maxScoreableMarks} Scoreable Marks (${paper.priorityMode.label})."
            }

            // Top accent strip
            fillPaint.color = COLOR_ACCENT
            c.drawRoundRect(RectF(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + 4f), 2f, 2f, fillPaint)
            y += 18f

            c.drawText("${paper.format.label.uppercase(Locale.US)}$codePart", MARGIN_X, y, eyebrowPaint)
            val dateWidth = subtitlePaint.measureText(dateLabel)
            c.drawText(dateLabel, PAGE_WIDTH - MARGIN_X - dateWidth, y, subtitlePaint)
            y += 20f

            val titleLines = wrapText(subjectName.ifBlank { paper.title }, titlePaint, CONTENT_WIDTH - 110f)
            titleLines.forEach { line ->
                c.drawText(line, MARGIN_X, y, titlePaint)
                y += 21f
            }

            c.drawText(paper.title, MARGIN_X, y, subtitlePaint)
            val marksBadge = "MAX MARKS: ${paper.maxScoreableMarks}"
            val badgeW = metaPaint.measureText(marksBadge) + 18f
            val badgeTop = MARGIN_TOP + 24f
            fillPaint.color = COLOR_ACCENT_SOFT
            c.drawRoundRect(RectF(PAGE_WIDTH - MARGIN_X - badgeW, badgeTop, PAGE_WIDTH - MARGIN_X, badgeTop + 22f), 6f, 6f, fillPaint)
            val savedAlign = metaPaint.textAlign
            metaPaint.color = COLOR_ACCENT
            metaPaint.textAlign = Paint.Align.CENTER
            c.drawText(marksBadge, PAGE_WIDTH - MARGIN_X - badgeW / 2f, badgeTop + 14.5f, metaPaint)
            metaPaint.textAlign = savedAlign
            metaPaint.color = COLOR_MUTED

            y += 14f
            // Metadata box
            val boxH = 38f
            fillPaint.color = COLOR_SOFT_BG
            c.drawRoundRect(RectF(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + boxH), 8f, 8f, fillPaint)
            strokePaint.color = COLOR_BORDER
            c.drawRoundRect(RectF(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + boxH), 8f, 8f, strokePaint)

            val durationPart = if (paper.durationMinutes > 0) "   •   Time: ${paper.durationMinutes} min" else ""
            val metaLine = "Printed: ${paper.totalPrintedMarks}M$durationPart   •   Mix: ${paper.priorityMode.label}   •   " +
                "High ${paper.highCount} / Med ${paper.mediumCount} / Low ${paper.lowCount}"
            c.drawText(metaLine, MARGIN_X + 12f, y + 15f, metaPaint)
            val instLines = wrapText(instructions, subtitlePaint, CONTENT_WIDTH - 24f)
            c.drawText(instLines.firstOrNull().orEmpty(), MARGIN_X + 12f, y + 29f, subtitlePaint)

            y += boxH + 18f
        }

        private fun renderMidSem() {
            listOf("Section A", "Section B").forEach { secName ->
                val secSlots = paper.slots.filter { it.sectionLabel.equals(secName, ignoreCase = true) }
                if (secSlots.isEmpty()) return@forEach
                drawSectionHeader(secName.uppercase(Locale.US), "Solve ANY 2 of 3  •  30 Marks")
                secSlots.groupBy { it.questionNumber }.toSortedMap().forEach { (qNum, qSlots) ->
                    drawQuestionGroupHeader("Q-$qNum", "${qSlots.sumOf { it.targetMarks }} Marks")
                    qSlots.forEach { slot -> drawSlot(slot, showSubPrefix = true) }
                    y += 8f
                }
            }
        }

        private fun renderFinalGtu() {
            paper.slots.groupBy { it.questionNumber }.toSortedMap().forEach { (qNum, qSlots) ->
                val subtitle = when (qNum) {
                    1 -> "Compulsory  •  14 Marks"
                    2 -> "Option ONLY for (C)  •  14 Marks"
                    else -> "Whole Question OR  •  14 Marks"
                }
                drawQuestionGroupHeader("Q-$qNum", subtitle)
                val branch1 = qSlots.filter { it.optionBranch == 1 }
                val branch2 = qSlots.filter { it.optionBranch == 2 }
                branch1.forEach { slot -> drawSlot(slot, showSubPrefix = true) }
                if (branch2.isNotEmpty()) {
                    drawOrDivider()
                    branch2.forEach { slot -> drawSlot(slot, showSubPrefix = true) }
                }
                y += 10f
            }
        }

        private fun renderCustom() {
            paper.slots.sortedBy { it.questionNumber }.forEach { slot ->
                drawSlot(slot, showSubPrefix = false, numberedOverride = "Q-${slot.questionNumber}")
            }
        }

        private fun renderGroupedPaper() {
            val grouped = paper.slots.groupBy { it.sectionLabel.ifBlank { "Questions" } }
            grouped.forEach { (secLabel, secSlots) ->
                val instruction = secSlots.firstOrNull { it.sectionInstruction.isNotBlank() }?.sectionInstruction.orEmpty()
                val secMarks = secSlots.filter { it.optionBranch == 1 }.sumOf { it.targetMarks }
                val rightNote = if (instruction.isNotBlank()) "$instruction • ${secMarks}M" else "${secMarks} Marks"
                drawSectionHeader(secLabel.uppercase(Locale.US), rightNote)

                secSlots.groupBy { it.questionNumber }.toSortedMap().forEach { (qNum, qSlots) ->
                    val branch1 = qSlots.filter { it.optionBranch == 1 }
                    val branch2 = qSlots.filter { it.optionBranch == 2 }
                    branch1.forEach { slot ->
                        drawSlot(slot, showSubPrefix = false, numberedOverride = "Q-$qNum")
                    }
                    if (branch2.isNotEmpty()) {
                        drawOrDivider()
                        branch2.forEach { slot ->
                            drawSlot(slot, showSubPrefix = false, numberedOverride = "Q-$qNum")
                        }
                    }
                }
                y += 8f
            }
        }

        private fun drawSectionHeader(title: String, rightNote: String) {
            ensureSpace(34f)
            val c = canvas ?: return
            fillPaint.color = COLOR_ACCENT_SOFT
            c.drawRoundRect(RectF(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + 24f), 6f, 6f, fillPaint)
            c.drawText(title, MARGIN_X + 10f, y + 16f, sectionPaint)
            val noteW = metaPaint.measureText(rightNote)
            metaPaint.color = COLOR_ACCENT
            c.drawText(rightNote, PAGE_WIDTH - MARGIN_X - 10f - noteW, y + 15.5f, metaPaint)
            metaPaint.color = COLOR_MUTED
            y += 32f
        }

        private fun drawQuestionGroupHeader(label: String, rightText: String) {
            ensureSpace(26f)
            val c = canvas ?: return
            c.drawText(label, MARGIN_X, y + 13f, qHeaderPaint)
            c.drawText(rightText, PAGE_WIDTH - MARGIN_X, y + 13f, marksPaint)
            y += 17f
            strokePaint.color = COLOR_BORDER
            c.drawLine(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y, strokePaint)
            y += 8f
        }

        private fun drawOrDivider() {
            ensureSpace(20f)
            val c = canvas ?: return
            val midX = PAGE_WIDTH / 2f
            strokePaint.color = COLOR_ACCENT
            c.drawLine(MARGIN_X + 20f, y + 6f, midX - 24f, y + 6f, strokePaint)
            c.drawLine(midX + 24f, y + 6f, PAGE_WIDTH - MARGIN_X - 20f, y + 6f, strokePaint)
            val saved = metaPaint.textAlign
            metaPaint.textAlign = Paint.Align.CENTER
            metaPaint.color = COLOR_ACCENT
            c.drawText("OR", midX, y + 9.5f, metaPaint)
            metaPaint.textAlign = saved
            metaPaint.color = COLOR_MUTED
            y += 18f
        }

        private fun drawSlot(
            slot: PredictedPaperSlot,
            showSubPrefix: Boolean,
            numberedOverride: String? = null
        ) {
            val prefix = when {
                numberedOverride != null -> numberedOverride
                showSubPrefix && slot.subQuestion.isNotBlank() -> "(${slot.subQuestion})"
                else -> "Q-${slot.questionNumber}"
            }
            val textX = MARGIN_X + 34f
            val marksColW = 52f
            val maxTextW = CONTENT_WIDTH - 34f - marksColW
            val qText = slot.questionText.ifBlank { "[Unfilled slot — add a matching ${slot.targetMarks}M question in Q-Bank]" }
            val lines = wrapText(qText, bodyPaint, maxTextW)

            val metaParts = buildList {
                if (options.includeCoBadges && slot.co.isNotBlank()) add(slot.co)
                if (slot.chapterLabel.isNotBlank()) add(slot.chapterLabel)
                if (options.includePriorityTags && slot.questionId != null) add("${slot.priority.uppercase(Locale.US)} PRIORITY")
                if (slot.matchQuality == "EQUIV_4_5" || slot.matchQuality == "EQUIV_5_7") {
                    val src = slot.sourceMarksValue
                    if (src != null && src != slot.targetMarks) add("${src}M→${slot.targetMarks}M")
                }
            }
            val extraMetaH = if (metaParts.isNotEmpty()) 13f else 0f
            val totalH = lines.size * 14f + extraMetaH + 9f
            ensureSpace(totalH)

            val c = canvas ?: return
            c.drawText(prefix, MARGIN_X + 4f, y + 10f, qHeaderPaint)
            c.drawText("[${slot.targetMarks}M]", PAGE_WIDTH - MARGIN_X, y + 10f, marksPaint)

            lines.forEachIndexed { idx, line ->
                c.drawText(line, textX, y + 10f + idx * 14f, bodyPaint)
            }
            y += lines.size * 14f

            if (metaParts.isNotEmpty()) {
                val pColor = when {
                    slot.priority.equals("High", true) -> COLOR_HIGH
                    slot.priority.equals("Low", true) -> COLOR_LOW
                    else -> COLOR_MED
                }
                metaPaint.color = if (options.includePriorityTags && slot.questionId != null) pColor else COLOR_MUTED
                c.drawText(metaParts.joinToString("  •  "), textX, y + 8f, metaPaint)
                metaPaint.color = COLOR_MUTED
                y += 13f
            }
            y += 7f
        }

        private fun renderAnswerKey() {
            startNewPage()
            drawSectionHeader("ANSWER KEY & STUDY HINTS", "${paper.title}")
            paper.slots.forEach { slot ->
                if (slot.answerText.isBlank()) return@forEach
                val label = slot.displayCode
                val ansLines = wrapText(slot.answerText, answerPaint, CONTENT_WIDTH - 14f)
                val needed = 16f + ansLines.size * 12.5f + 8f
                ensureSpace(needed)
                val c = canvas ?: return@forEach
                c.drawText("$label  [${slot.targetMarks}M]", MARGIN_X, y + 10f, qHeaderPaint)
                y += 14f
                ansLines.forEach { line ->
                    c.drawText(line, MARGIN_X + 10f, y + 9f, answerPaint)
                    y += 12.5f
                }
                y += 7f
            }
        }

        private fun wrapText(text: String, paint: Paint, maxWidth: Float): List<String> {
            val result = mutableListOf<String>()
            val paragraphs = text.replace("\r\n", "\n").split("\n")
            for (para in paragraphs) {
                val words = para.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
                if (words.isEmpty()) continue
                var line = words.first()
                for (i in 1 until words.size) {
                    val candidate = "$line ${words[i]}"
                    if (paint.measureText(candidate) <= maxWidth) {
                        line = candidate
                    } else {
                        result.add(line)
                        line = words[i]
                    }
                }
                result.add(line)
            }
            return if (result.isEmpty()) listOf("") else result
        }
    }
}

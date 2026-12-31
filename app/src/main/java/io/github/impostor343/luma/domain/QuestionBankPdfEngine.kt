package io.github.impostor343.luma.domain

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import io.github.impostor343.luma.data.db.SubjectChapterEntity
import io.github.impostor343.luma.data.db.SubjectQuestionEntity
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class QuestionBankGroupMode(val label: String, val shortLabel: String) {
    TOPIC_WISE("Topic / Chapter-Wise", "Topic"),
    PRIORITY_WISE("Priority-Wise (High → Low)", "Priority"),
    MARKS_WISE("Marks-Wise (7M → 1M)", "Marks"),
    STATUS_WISE("Status-Wise (Unrevised / Revised / Done)", "Status"),
    CO_WISE("CO-Wise (CO1 → CO5)", "CO"),
    DIFFICULTY_WISE("Difficulty-Wise (Hard → Easy)", "Difficulty"),
    TAG_WISE("Tag / Category-Wise", "Tags"),
    FLAT_LIST("Compact Single List", "Flat")
}

enum class QuestionBankStatusFilter(val label: String) {
    ALL("All"),
    NOT_DONE("Not Done"),
    UNREVISED("Unrevised"),
    REVISED("Revised"),
    DONE("Done / Mastered")
}

data class QuestionBankPdfOptions(
    val customTitle: String = "",
    val groupMode: QuestionBankGroupMode = QuestionBankGroupMode.TOPIC_WISE,
    val selectedChapterIds: Set<String> = emptySet(),
    val includeWholeSubject: Boolean = true,
    val selectedPriorities: Set<String> = emptySet(), // empty = all; values "High","Medium","Low"
    val importantOnly: Boolean = false,
    val selectedMarks: Set<Int> = emptySet(), // empty = all; 0 = unmarked
    val selectedCos: Set<String> = emptySet(), // empty = all
    val statusFilter: QuestionBankStatusFilter = QuestionBankStatusFilter.ALL,
    val searchQuery: String = "",
    val includeAnswers: Boolean = true,
    val includeBadges: Boolean = true,
    val includeCheckboxes: Boolean = true,
    val includeSummaryHeader: Boolean = true,
    val spaciousMode: Boolean = false
)

data class QuestionBankPdfSection(
    val title: String,
    val questions: List<SubjectQuestionEntity>
)

/**
 * Generates clean, print-ready A4 PDFs of a subject's Question Bank organized by Topic/Chapter,
 * Priority, Marks, CO, Revision Status, Difficulty, Tags, or Flat list.
 */
object QuestionBankPdfEngine {

    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN_X = 38f
    private const val MARGIN_TOP = 40f
    private const val MARGIN_BOTTOM = 42f
    private const val CONTENT_WIDTH = PAGE_WIDTH - MARGIN_X * 2f

    private val COLOR_INK = 0xFF141821.toInt()
    private val COLOR_MUTED = 0xFF5C6678.toInt()
    private val COLOR_ACCENT = 0xFF1E64C8.toInt()
    private val COLOR_ACCENT_SOFT = 0xFFECF3FD.toInt()
    private val COLOR_BORDER = 0xFFDAE0EA.toInt()
    private val COLOR_SOFT_BG = 0xFFF6F8FB.toInt()
    private val COLOR_HIGH = 0xFFC62828.toInt()
    private val COLOR_MED = 0xFFB46908.toInt()
    private val COLOR_LOW = 0xFF15803D.toInt()

    /** Pure filter + grouping helper also reusable by UI previews and unit tests. */
    fun filterAndGroupQuestions(
        questions: List<SubjectQuestionEntity>,
        chapters: List<SubjectChapterEntity>,
        checkStates: Map<String, QuestionCheckState>,
        options: QuestionBankPdfOptions
    ): List<QuestionBankPdfSection> {
        val chaptersById = chapters.associateBy { it.id }
        val normCos = options.selectedCos.map { PaperPredictionEngine.normalizeCo(it) }.filter { it.isNotBlank() }.toSet()
        val query = options.searchQuery.trim().lowercase(Locale.US)

        val filtered = questions.filter { q ->
            val chapOk = if (options.selectedChapterIds.isEmpty()) {
                options.includeWholeSubject || !q.chapterId.isNullOrBlank()
            } else {
                (q.chapterId != null && q.chapterId in options.selectedChapterIds) ||
                    (options.includeWholeSubject && q.chapterId.isNullOrBlank())
            }
            val prioOk = options.selectedPriorities.isEmpty() ||
                options.selectedPriorities.any { it.equals(q.priority, ignoreCase = true) }
            val impOk = !options.importantOnly || q.isImportant
            val marksInt = PaperPredictionEngine.parseMarksInt(q.marks) ?: 0
            val marksOk = options.selectedMarks.isEmpty() || marksInt in options.selectedMarks
            val resolvedCo = PaperPredictionEngine.resolveQuestionCo(q, chaptersById)
            val coOk = normCos.isEmpty() || resolvedCo in normCos

            val isDone = checkStates[q.id]?.isDone == true
            val statusOk = when (options.statusFilter) {
                QuestionBankStatusFilter.ALL -> true
                QuestionBankStatusFilter.NOT_DONE -> !isDone
                QuestionBankStatusFilter.UNREVISED -> !q.isRevised && !isDone
                QuestionBankStatusFilter.REVISED -> q.isRevised && !isDone
                QuestionBankStatusFilter.DONE -> isDone
            }

            val queryOk = query.isBlank() ||
                q.question.lowercase(Locale.US).contains(query) ||
                q.answer.lowercase(Locale.US).contains(query) ||
                q.tagsCsv.lowercase(Locale.US).contains(query)

            chapOk && prioOk && impOk && marksOk && coOk && statusOk && queryOk
        }

        if (filtered.isEmpty()) return emptyList()

        val sortedBase = filtered.sortedWith(
            compareBy<SubjectQuestionEntity>(
                { priorityRank(it.priority) },
                { -(PaperPredictionEngine.parseMarksInt(it.marks) ?: 0) },
                { if (it.isImportant) 0 else 1 },
                { it.question.lowercase(Locale.US) }
            )
        )

        return when (options.groupMode) {
            QuestionBankGroupMode.TOPIC_WISE -> {
                val sections = mutableListOf<QuestionBankPdfSection>()
                chapters.sortedBy { it.chapterNumber }.forEach { ch ->
                    val list = sortedBase.filter { it.chapterId == ch.id }
                    if (list.isNotEmpty()) {
                        sections += QuestionBankPdfSection("Chapter ${ch.chapterNumber}: ${ch.title}", list)
                    }
                }
                val whole = sortedBase.filter { it.chapterId.isNullOrBlank() || it.chapterId !in chaptersById }
                if (whole.isNotEmpty()) {
                    sections += QuestionBankPdfSection("Whole Subject / General", whole)
                }
                sections
            }

            QuestionBankGroupMode.PRIORITY_WISE -> listOf("High", "Medium", "Low").mapNotNull { prio ->
                val list = sortedBase.filter { it.priority.equals(prio, ignoreCase = true) }
                if (list.isEmpty()) null else QuestionBankPdfSection("$prio Priority", list)
            }

            QuestionBankGroupMode.MARKS_WISE -> {
                sortedBase.groupBy { PaperPredictionEngine.parseMarksInt(it.marks) ?: 0 }
                    .toSortedMap(compareByDescending { it })
                    .map { (m, list) ->
                        val title = if (m <= 0) "Unmarked Questions" else "$m-Mark Questions"
                        QuestionBankPdfSection(title, list)
                    }
            }

            QuestionBankGroupMode.STATUS_WISE -> {
                val unrevised = sortedBase.filter { !it.isRevised && checkStates[it.id]?.isDone != true }
                val revised = sortedBase.filter { it.isRevised && checkStates[it.id]?.isDone != true }
                val done = sortedBase.filter { checkStates[it.id]?.isDone == true }
                buildList {
                    if (unrevised.isNotEmpty()) add(QuestionBankPdfSection("Unrevised / To Study", unrevised))
                    if (revised.isNotEmpty()) add(QuestionBankPdfSection("Revised", revised))
                    if (done.isNotEmpty()) add(QuestionBankPdfSection("Done / Mastered", done))
                }
            }

            QuestionBankGroupMode.CO_WISE -> {
                sortedBase.groupBy {
                    PaperPredictionEngine.resolveQuestionCo(it, chaptersById).ifBlank { "Unassigned" }
                }.toSortedMap(compareBy({ it == "Unassigned" }, { it }))
                    .map { (co, list) -> QuestionBankPdfSection(co, list) }
            }

            QuestionBankGroupMode.DIFFICULTY_WISE -> {
                listOf("Hard", "Medium", "Easy").mapNotNull { diff ->
                    val list = sortedBase.filter { it.difficulty.equals(diff, ignoreCase = true) }
                    if (list.isEmpty()) null else QuestionBankPdfSection("$diff Difficulty", list)
                }
            }

            QuestionBankGroupMode.TAG_WISE -> {
                sortedBase.groupBy { q ->
                    q.tagsCsv.split(",", ";", "|")
                        .map { it.trim() }
                        .firstOrNull { it.isNotBlank() }
                        ?: "Untagged"
                }.toSortedMap(compareBy({ it == "Untagged" }, { it.lowercase(Locale.US) }))
                    .map { (tag, list) -> QuestionBankPdfSection(tag, list) }
            }

            QuestionBankGroupMode.FLAT_LIST -> listOf(
                QuestionBankPdfSection("All Questions", sortedBase)
            )
        }
    }

    private fun priorityRank(priority: String): Int = when (priority.lowercase(Locale.US)) {
        "high" -> 0
        "medium" -> 1
        else -> 2
    }

    fun buildSuggestedFileName(subjectName: String, groupMode: QuestionBankGroupMode): String {
        val cleanSub = subjectName.trim().replace(Regex("[^A-Za-z0-9]+"), "_").trim('_').ifBlank { "Subject" }
        val cleanMode = groupMode.shortLabel.replace(Regex("[^A-Za-z0-9]+"), "_").trim('_')
        val dateStamp = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
        return "LUMA_QB_${cleanSub}_${cleanMode}_$dateStamp.pdf"
    }

    fun generatePdfFile(
        context: Context,
        subjectName: String,
        subjectCode: String,
        questions: List<SubjectQuestionEntity>,
        chapters: List<SubjectChapterEntity>,
        checkStates: Map<String, QuestionCheckState>,
        options: QuestionBankPdfOptions
    ): Result<File> = runCatching {
        val sections = filterAndGroupQuestions(questions, chapters, checkStates, options)
        require(sections.isNotEmpty()) { "No questions match the selected filters." }

        val dir = File(context.cacheDir, "predicted_papers").apply { mkdirs() }
        val outFile = File(dir, buildSuggestedFileName(subjectName, options.groupMode))

        val doc = PdfDocument()
        try {
            val renderer = QuestionBankPdfRenderer(
                doc = doc,
                subjectName = subjectName,
                subjectCode = subjectCode,
                sections = sections,
                chaptersById = chapters.associateBy { it.id },
                checkStates = checkStates,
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
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/pdf")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is android.app.Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        context.startActivity(Intent.createChooser(intent, "Open Question Bank PDF"))
    }

    fun sharePdf(context: Context, pdfFile: File, subjectName: String, title: String): Result<Unit> = runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", pdfFile)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "$subjectName — $title")
            putExtra(Intent.EXTRA_TEXT, "$subjectName • $title (Generated with LUMA)")
            clipData = ClipData.newUri(context.contentResolver, "$subjectName Question Bank", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, "Share Question Bank PDF").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is android.app.Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        context.startActivity(chooser)
    }

    fun savePdfToDownloads(context: Context, sourceFile: File) =
        PredictedPaperPdfEngine.savePdfToDownloads(context, sourceFile, sourceFile.name)

    private class QuestionBankPdfRenderer(
        private val doc: PdfDocument,
        private val subjectName: String,
        private val subjectCode: String,
        private val sections: List<QuestionBankPdfSection>,
        private val chaptersById: Map<String, SubjectChapterEntity>,
        private val checkStates: Map<String, QuestionCheckState>,
        private val options: QuestionBankPdfOptions
    ) {
        private var pageNumber = 0
        private var currentPage: PdfDocument.Page? = null
        private var canvas: Canvas? = null
        private var y = MARGIN_TOP

        private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK; textSize = 17f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        private val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_MUTED; textSize = 9.2f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        private val eyebrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_ACCENT; textSize = 8.2f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.08f
        }
        private val sectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_ACCENT; textSize = 10.6f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        private val qNumPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK; textSize = 9.8f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK; textSize = 9.6f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        private val answerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(42, 63, 88); textSize = 8.8f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.ITALIC)
        }
        private val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_MUTED; textSize = 7.8f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        private val rightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK; textSize = 8.8f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; color = COLOR_BORDER; strokeWidth = 0.75f
        }
        private val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_MUTED; textSize = 7.6f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }

        fun render() {
            startNewPage()
            drawHeader()
            var globalIdx = 1
            sections.forEach { section ->
                drawSectionHeader(section.title, "${section.questions.size} Qs")
                section.questions.forEach { q ->
                    drawQuestion(globalIdx++, q)
                }
                y += 6f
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
            val footerY = PAGE_HEIGHT - 20f
            strokePaint.color = COLOR_BORDER
            c.drawLine(MARGIN_X, footerY - 12f, PAGE_WIDTH - MARGIN_X, footerY - 12f, strokePaint)
            footerPaint.textAlign = Paint.Align.LEFT
            c.drawText("LUMA • $subjectName • Question Bank (${options.groupMode.shortLabel})", MARGIN_X, footerY, footerPaint)
            footerPaint.textAlign = Paint.Align.RIGHT
            c.drawText("Page $pageNumber", PAGE_WIDTH - MARGIN_X, footerY, footerPaint)
            doc.finishPage(page)
            currentPage = null
            canvas = null
        }

        private fun ensureSpace(heightNeeded: Float) {
            if (y + heightNeeded > PAGE_HEIGHT - MARGIN_BOTTOM) startNewPage()
        }

        private fun drawHeader() {
            val c = canvas ?: return
            val allQs = sections.flatMap { it.questions }
            val dateLabel = SimpleDateFormat("dd MMM yyyy", Locale.US).format(Date())
            val codeSuffix = if (subjectCode.isNotBlank()) "  •  $subjectCode" else ""
            val title = options.customTitle.trim().ifBlank { "$subjectName — Question Bank" }

            fillPaint.color = COLOR_ACCENT
            c.drawRoundRect(RectF(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + 4f), 2f, 2f, fillPaint)
            y += 17f

            c.drawText("ORGANIZED BY ${options.groupMode.label.uppercase(Locale.US)}$codeSuffix", MARGIN_X, y, eyebrowPaint)
            val dateW = subtitlePaint.measureText(dateLabel)
            c.drawText(dateLabel, PAGE_WIDTH - MARGIN_X - dateW, y, subtitlePaint)
            y += 20f

            wrapText(title, titlePaint, CONTENT_WIDTH).forEach { line ->
                c.drawText(line, MARGIN_X, y, titlePaint)
                y += 20f
            }

            if (options.includeSummaryHeader) {
                val high = allQs.count { it.priority.equals("High", true) }
                val med = allQs.count { it.priority.equals("Medium", true) }
                val low = allQs.count { it.priority.equals("Low", true) }
                val done = allQs.count { checkStates[it.id]?.isDone == true }
                val revised = allQs.count { it.isRevised && checkStates[it.id]?.isDone != true }
                val totalMarks = allQs.sumOf { PaperPredictionEngine.parseMarksInt(it.marks) ?: 0 }

                val boxH = 40f
                fillPaint.color = COLOR_SOFT_BG
                c.drawRoundRect(RectF(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + boxH), 8f, 8f, fillPaint)
                strokePaint.color = COLOR_BORDER
                c.drawRoundRect(RectF(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + boxH), 8f, 8f, strokePaint)

                val line1 = "Total: ${allQs.size} Qs (${sections.size} groups)   •   High $high  |  Med $med  |  Low $low" +
                    if (totalMarks > 0) "   •   Mapped Marks: ${totalMarks}M" else ""
                val line2 = "Progress: $done Done  •  $revised Revised  •  ${allQs.size - done - revised} Unrevised"
                c.drawText(line1, MARGIN_X + 12f, y + 15.5f, metaPaint)
                c.drawText(line2, MARGIN_X + 12f, y + 30f, subtitlePaint)
                y += boxH + 14f
            } else {
                y += 6f
            }
        }

        private fun drawSectionHeader(title: String, rightBadge: String) {
            ensureSpace(34f)
            val c = canvas ?: return
            fillPaint.color = COLOR_ACCENT_SOFT
            c.drawRoundRect(RectF(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + 23f), 6f, 6f, fillPaint)
            c.drawText(title, MARGIN_X + 10f, y + 15.5f, sectionPaint)
            metaPaint.color = COLOR_ACCENT
            val w = metaPaint.measureText(rightBadge)
            c.drawText(rightBadge, PAGE_WIDTH - MARGIN_X - 10f - w, y + 15f, metaPaint)
            metaPaint.color = COLOR_MUTED
            y += 30f
        }

        private fun drawQuestion(number: Int, q: SubjectQuestionEntity) {
            val prefix = "Q$number."
            val textX = MARGIN_X + 30f
            val marksColW = 50f
            val maxW = CONTENT_WIDTH - 30f - marksColW
            val qLines = wrapText(q.question.trim(), bodyPaint, maxW)
            val ansLines = if (options.includeAnswers && q.answer.isNotBlank()) {
                wrapText("Ans: ${q.answer.trim()}", answerPaint, CONTENT_WIDTH - 36f)
            } else emptyList()

            val checkState = checkStates[q.id]
            val isDone = checkState?.isDone == true
            val badges = if (options.includeBadges) buildList {
                add(q.priority.uppercase(Locale.US))
                val co = PaperPredictionEngine.resolveQuestionCo(q, chaptersById)
                if (co.isNotBlank()) add(co)
                if (q.difficulty.isNotBlank()) add(q.difficulty)
                val ch = q.chapterId?.let { chaptersById[it] }
                if (ch != null && options.groupMode != QuestionBankGroupMode.TOPIC_WISE) add("Ch ${ch.chapterNumber}")
                if (isDone) add("DONE")
                else if (q.isRevised) add("REVISED")
                if (q.tagsCsv.isNotBlank()) add(q.tagsCsv.take(28))
            } else emptyList()

            val metaH = if (badges.isNotEmpty() || options.includeCheckboxes) 13f else 0f
            val ansH = if (ansLines.isNotEmpty()) ansLines.size * 11.8f + 5f else 0f
            val writePad = if (options.spaciousMode) 26f else 6f
            val totalH = qLines.size * 13.2f + metaH + ansH + writePad + 4f
            ensureSpace(totalH)

            val c = canvas ?: return
            c.drawText(prefix, MARGIN_X + 2f, y + 10f, qNumPaint)
            val marksLabel = PaperPredictionEngine.parseMarksInt(q.marks)?.let { "[${it}M]" } ?: ""
            if (marksLabel.isNotBlank()) {
                c.drawText(marksLabel, PAGE_WIDTH - MARGIN_X, y + 10f, rightPaint)
            }
            qLines.forEachIndexed { idx, line ->
                c.drawText(line, textX, y + 10f + idx * 13.2f, bodyPaint)
            }
            y += qLines.size * 13.2f

            if (badges.isNotEmpty() || options.includeCheckboxes) {
                val pColor = when {
                    q.priority.equals("High", true) -> COLOR_HIGH
                    q.priority.equals("Low", true) -> COLOR_LOW
                    else -> COLOR_MED
                }
                if (badges.isNotEmpty()) {
                    metaPaint.color = pColor
                    c.drawText(badges.joinToString("  •  "), textX, y + 8f, metaPaint)
                    metaPaint.color = COLOR_MUTED
                }
                if (options.includeCheckboxes) {
                    val revBox = if (q.isRevised || isDone) "☑" else "☐"
                    val doneBox = if (isDone) "☑" else "☐"
                    val chk = "$revBox Rev  $doneBox Done"
                    val saved = metaPaint.textAlign
                    metaPaint.textAlign = Paint.Align.RIGHT
                    metaPaint.color = COLOR_MUTED
                    c.drawText(chk, PAGE_WIDTH - MARGIN_X, y + 8f, metaPaint)
                    metaPaint.textAlign = saved
                }
                y += 13f
            }

            if (ansLines.isNotEmpty()) {
                y += 2f
                ansLines.forEachIndexed { idx, line ->
                    c.drawText(line, textX + 4f, y + 9f + idx * 11.8f, answerPaint)
                }
                y += ansLines.size * 11.8f + 3f
            }

            if (options.spaciousMode) {
                strokePaint.color = Color.rgb(232, 236, 242)
                c.drawLine(textX, y + 10f, PAGE_WIDTH - MARGIN_X, y + 10f, strokePaint)
                c.drawLine(textX, y + 22f, PAGE_WIDTH - MARGIN_X, y + 22f, strokePaint)
                y += 26f
            } else {
                y += 4f
                strokePaint.color = Color.rgb(238, 241, 246)
                c.drawLine(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y, strokePaint)
                y += 4f
            }
        }

        private fun wrapText(text: String, paint: Paint, maxWidth: Float): List<String> {
            val result = mutableListOf<String>()
            for (para in text.replace("\r\n", "\n").split("\n")) {
                val words = para.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
                if (words.isEmpty()) continue
                var line = words.first()
                for (i in 1 until words.size) {
                    val candidate = "$line ${words[i]}"
                    if (paint.measureText(candidate) <= maxWidth) line = candidate
                    else { result.add(line); line = words[i] }
                }
                result.add(line)
            }
            return if (result.isEmpty()) listOf("") else result
        }
    }
}

package io.github.impostor343.luma

import io.github.impostor343.luma.data.db.SubjectChapterEntity
import io.github.impostor343.luma.data.db.SubjectQuestionEntity
import io.github.impostor343.luma.domain.BlueprintSection
import io.github.impostor343.luma.domain.CheckDailyStats
import io.github.impostor343.luma.domain.FlashcardSmartEngine
import io.github.impostor343.luma.domain.PaperBlueprint
import io.github.impostor343.luma.domain.PaperFormatType
import io.github.impostor343.luma.domain.PaperPredictionEngine
import io.github.impostor343.luma.domain.PredictionScoringOptions
import io.github.impostor343.luma.domain.PriorityMixMode
import io.github.impostor343.luma.domain.QuestionBankGroupMode
import io.github.impostor343.luma.domain.QuestionBankPdfEngine
import io.github.impostor343.luma.domain.QuestionBankPdfOptions
import io.github.impostor343.luma.domain.QuestionBankStatusFilter
import io.github.impostor343.luma.domain.QuestionCheckState
import io.github.impostor343.luma.domain.StudyVaultExtrasStore
import io.github.impostor343.luma.ui.screens.college.CheckPriorityMode
import io.github.impostor343.luma.ui.screens.college.CheckStatusMode
import io.github.impostor343.luma.ui.screens.college.buildCheckDeck
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StudyVaultUpgradeTest {

    private fun sampleChapters(subjectId: String = "sub_1"): List<SubjectChapterEntity> = listOf(
        SubjectChapterEntity(id = "ch_1", subjectId = subjectId, chapterNumber = 1, title = "Arrays & Lists"),
        SubjectChapterEntity(id = "ch_2", subjectId = subjectId, chapterNumber = 2, title = "Stacks & Queues"),
        SubjectChapterEntity(id = "ch_3", subjectId = subjectId, chapterNumber = 3, title = "Trees & Graphs")
    )

    private fun sampleQuestions(subjectId: String = "sub_1"): List<SubjectQuestionEntity> {
        val list = mutableListOf<SubjectQuestionEntity>()
        val specs = listOf(
            // ch_1
            Triple("ch_1", "3 Marks", "High") to ("CO1" to "PYQ, GTU"),
            Triple("ch_1", "4 Marks", "Medium") to ("CO1" to "Theory"),
            Triple("ch_1", "5 Marks", "High") to ("CO1" to "IMP"),
            Triple("ch_1", "7 Marks", "Low") to ("CO1" to "Numerical"),
            // ch_2
            Triple("ch_2", "3 Marks", "Medium") to ("CO2" to "Theory"),
            Triple("ch_2", "5 Marks", "High") to ("CO2" to "PYQ, Repeated"),
            Triple("ch_2", "7 Marks", "High") to ("CO2" to "GTU"),
            Triple("ch_2", "4 Marks", "Low") to ("CO2" to ""),
            // ch_3
            Triple("ch_3", "3 Marks", "High") to ("CO3" to "IMP"),
            Triple("ch_3", "5 Marks", "Medium") to ("CO3" to "Numerical"),
            Triple("ch_3", "7 Marks", "High") to ("CO3" to "PYQ"),
            Triple("ch_3", "4 Marks", "High") to ("CO3" to "Theory")
        )
        specs.forEachIndexed { idx, (triple, coTags) ->
            val (chapId, marks, prio) = triple
            val (co, tags) = coTags
            list += SubjectQuestionEntity(
                id = "q_${idx + 1}",
                subjectId = subjectId,
                chapterId = chapId,
                question = "Explain concept ${idx + 1} in $chapId for $marks",
                answer = "Detailed answer ${idx + 1}",
                priority = prio,
                marks = marks,
                co = co,
                difficulty = when (prio) {
                    "High" -> "Hard"
                    "Medium" -> "Medium"
                    else -> "Easy"
                },
                tagsCsv = tags,
                isImportant = prio == "High",
                isRevised = idx % 4 == 0
            )
        }
        // Whole subject item
        list += SubjectQuestionEntity(
            id = "q_whole",
            subjectId = subjectId,
            chapterId = null,
            question = "Compare time complexity across all major data structures",
            answer = "Comparison table",
            priority = "High",
            marks = "7 Marks",
            co = "CO3",
            difficulty = "Hard",
            tagsCsv = "IMP, PYQ",
            isImportant = true,
            isRevised = false
        )
        return list
    }

    @Test
    fun builtInBlueprints_haveValidPositiveMarksAndSections() {
        val builtIns = PaperPredictionEngine.builtInBlueprints()
        assertTrue(builtIns.size >= 4)
        builtIns.forEach { bp ->
            assertTrue("${bp.name} must have sections", bp.sections.isNotEmpty())
            assertTrue("${bp.name} printed marks must be > 0", bp.totalPrintedMarks > 0)
            assertTrue("${bp.name} scoreable marks must be > 0", bp.totalScoreableMarks > 0)
            assertTrue("${bp.name} scoreable <= printed", bp.totalScoreableMarks <= bp.totalPrintedMarks)
        }
    }

    @Test
    fun blueprintSection_printedAndScoreableMarksNeverDoubleCountOr() {
        val sec = BlueprintSection(
            title = "Section B",
            marksPerQuestion = 5,
            totalQuestions = 4,
            attemptCount = 3,
            hasOrChoice = true
        )
        assertEquals(40, sec.printedMarks)   // 4 * 5 * 2
        assertEquals(15, sec.scoreableMarks) // 3 * 5

        val bp = PaperBlueprint(name = "Custom Test", sections = listOf(sec))
        assertEquals(40, bp.totalPrintedMarks)
        assertEquals(15, bp.totalScoreableMarks)
    }

    @Test
    fun generateBlueprintPaper_honorsSectionsOrChoicesAndMetadataRoundTrip() {
        val bp = PaperBlueprint(
            id = "bp_custom_1",
            name = "Viva + Long Blueprint",
            durationMinutes = 75,
            instructions = "Attempt neatly with diagrams.",
            sections = listOf(
                BlueprintSection(
                    title = "Part A",
                    marksPerQuestion = 3,
                    totalQuestions = 2,
                    attemptCount = 2,
                    hasOrChoice = false,
                    priorityBias = "High"
                ),
                BlueprintSection(
                    title = "Part B",
                    marksPerQuestion = 7,
                    totalQuestions = 2,
                    attemptCount = 1,
                    hasOrChoice = true,
                    requiredCo = "CO2"
                )
            )
        )

        val paper = PaperPredictionEngine.generateBlueprintPaper(
            subjectName = "DSA",
            questions = sampleQuestions(),
            chapters = sampleChapters(),
            blueprint = bp,
            priorityMode = PriorityMixMode.HIGH_FIRST,
            seed = 7L
        )

        assertEquals(PaperFormatType.CUSTOM, paper.format)
        assertTrue(paper.isBlueprint)
        assertEquals("bp_custom_1", paper.blueprintId)
        assertEquals(75, paper.durationMinutes)
        assertEquals(6 + 28, paper.totalPrintedMarks) // Part A: 2*3, Part B: 2*7*2
        assertEquals(6 + 7, paper.maxScoreableMarks)  // Part A: 2*3, Part B: 1*7
        assertEquals(6, paper.slots.size)             // 2 + (2*2)
        assertTrue(paper.slots.all { it.confidencePercent in 0..100 })
        assertTrue(paper.slots.any { it.optionBranch == 2 && it.sectionLabel == "Part B" })

        val encoded = PaperPredictionEngine.encodeMetadataEnvelope(paper)
        val decoded = PaperPredictionEngine.decodeMetadataEnvelope(encoded)
        assertTrue(decoded.isBlueprint)
        assertEquals("bp_custom_1", decoded.blueprintId)
        assertEquals("Viva + Long Blueprint", decoded.blueprintName)
        assertEquals(75, decoded.durationMinutes)
        assertEquals("Attempt neatly with diagrams.", decoded.instructions)
    }

    @Test
    fun decodeMetadataEnvelope_supportsLegacyMidSemCoPatternJson() {
        val legacyJson = """{"coX1":"CO2","coY1":"CO4","coZ1":"CO1","coX2":"CO5","coY2":"CO3","coZ2":"CO2"}"""
        val decoded = PaperPredictionEngine.decodeMetadataEnvelope(legacyJson)
        assertFalse(decoded.isBlueprint)
        assertFalse(decoded.isTopicWise)
        assertEquals("CO2", decoded.coPattern?.coX1)
        assertEquals("CO5", decoded.coPattern?.coX2)
    }

    @Test
    fun generateTopicWisePaper_filtersChaptersAndTagsAndAddsOrOptions() {
        val qsWithOrPair = sampleQuestions() + SubjectQuestionEntity(
            id = "q_1b",
            subjectId = "sub_1",
            chapterId = "ch_1",
            question = "Explain alternative array traversal strategy in ch_1",
            answer = "Iterative vs pointer walk",
            priority = "High",
            marks = "3 Marks",
            co = "CO1",
            difficulty = "Medium",
            tagsCsv = "PYQ, IMP",
            isImportant = true
        )
        val paper = PaperPredictionEngine.generateTopicWisePaper(
            subjectName = "DSA",
            questions = qsWithOrPair,
            chapters = sampleChapters(),
            selectedChapterIds = setOf("ch_1", "ch_2"),
            includeWholeSubject = false,
            requiredTag = "PYQ",
            targetTotalMarks = null,
            priorityMode = PriorityMixMode.HIGH_FIRST,
            addOrOptions = true,
            seed = 11L
        )

        assertTrue(paper.isTopicWise)
        assertEquals(PaperFormatType.CUSTOM, paper.format)
        assertEquals(3, paper.slots.size)
        assertEquals(0, paper.unfilledCount)
        assertTrue(paper.slots.all { it.chapterId == "ch_1" || it.chapterId == "ch_2" })
        assertTrue(paper.slots.any { it.questionId == "q_1" })
        assertTrue(paper.slots.any { it.questionId == "q_1b" })
        assertTrue(paper.slots.any { it.questionId == "q_6" })
        assertTrue(paper.slots.any { it.optionBranch == 2 && it.chapterId == "ch_1" })

        val encoded = PaperPredictionEngine.encodeMetadataEnvelope(paper)
        val decoded = PaperPredictionEngine.decodeMetadataEnvelope(encoded)
        assertTrue(decoded.isTopicWise)
    }

    @Test
    fun generateTopicWisePaper_wholeSubjectSlotNeverStealsChapterQuestions() {
        val paper = PaperPredictionEngine.generateTopicWisePaper(
            subjectName = "DSA",
            questions = sampleQuestions(),
            chapters = sampleChapters(),
            selectedChapterIds = setOf("ch_1"),
            includeWholeSubject = true,
            targetTotalMarks = 20,
            priorityMode = PriorityMixMode.HIGH_MIX,
            addOrOptions = false,
            seed = 23L
        )

        val wholeSlots = paper.slots.filter { it.sectionLabel.startsWith("Whole Subject") }
        assertTrue(wholeSlots.isNotEmpty())
        assertTrue(wholeSlots.all { it.questionId == null || it.chapterId.isNullOrBlank() })
    }

    @Test
    fun generateTopicWisePaper_respectsTargetMarksBudget() {
        val paper = PaperPredictionEngine.generateTopicWisePaper(
            subjectName = "DSA",
            questions = sampleQuestions(),
            chapters = sampleChapters(),
            selectedChapterIds = setOf("ch_1", "ch_2", "ch_3"),
            includeWholeSubject = true,
            targetTotalMarks = 20,
            priorityMode = PriorityMixMode.HIGH_MIX,
            addOrOptions = false,
            seed = 19L
        )

        assertTrue(paper.isTopicWise)
        assertTrue(paper.maxScoreableMarks in 1..27)
        assertEquals(paper.maxScoreableMarks, paper.totalPrintedMarks)
    }

    @Test
    fun scoringOptions_boostsPastPaperTagsAndAvoidsDoneQuestions() {
        val chapters = listOf(
            SubjectChapterEntity(id = "ch_1", subjectId = "sub_1", chapterNumber = 1, title = "Unit 1")
        )
        val qs = listOf(
            SubjectQuestionEntity(
                id = "q_plain",
                subjectId = "sub_1",
                chapterId = "ch_1",
                question = "Define recursion in simple words",
                priority = "High",
                marks = "7 Marks",
                co = "CO1",
                tagsCsv = ""
            ),
            SubjectQuestionEntity(
                id = "q_pyq",
                subjectId = "sub_1",
                chapterId = "ch_1",
                question = "Analyze quicksort recurrence relation completely",
                priority = "High",
                marks = "7 Marks",
                co = "CO1",
                tagsCsv = "PYQ, GTU, IMP"
            )
        )
        val bp = PaperBlueprint(
            name = "Single 7M",
            sections = listOf(BlueprintSection(title = "Q1", marksPerQuestion = 7, totalQuestions = 1, attemptCount = 1))
        )

        val boosted = PaperPredictionEngine.generateBlueprintPaper(
            subjectName = "Algo",
            questions = qs,
            chapters = chapters,
            blueprint = bp,
            priorityMode = PriorityMixMode.HIGH_FIRST,
            seed = 3L,
            scoringOptions = PredictionScoringOptions(boostPastPaperTags = true, preferUnmastered = true),
            doneQuestionIds = setOf("q_plain")
        )
        assertEquals("q_pyq", boosted.slots.first().questionId)
        assertTrue(boosted.slots.first().matchReason.contains("PYQ", ignoreCase = true) || boosted.slots.first().confidencePercent >= 80)

        // Marking q_pyq done with preferUnmastered = true pushes q_plain ahead when tag boost is off
        val skipDone = PaperPredictionEngine.generateBlueprintPaper(
            subjectName = "Algo",
            questions = qs,
            chapters = chapters,
            blueprint = bp,
            priorityMode = PriorityMixMode.HIGH_FIRST,
            seed = 3L,
            scoringOptions = PredictionScoringOptions(boostPastPaperTags = false, preferUnmastered = true),
            doneQuestionIds = setOf("q_pyq")
        )
        assertEquals("q_plain", skipDone.slots.first().questionId)
    }

    @Test
    fun scoringOptions_strictMarksDisablesEquivalenceMatching() {
        val chapters = listOf(
            SubjectChapterEntity(id = "ch_1", subjectId = "sub_1", chapterNumber = 1, title = "Unit 1")
        )
        val onlyFiveMark = listOf(
            SubjectQuestionEntity(
                id = "q_5",
                subjectId = "sub_1",
                chapterId = "ch_1",
                question = "Write Dijkstra algorithm steps",
                priority = "High",
                marks = "5 Marks",
                co = "CO1"
            )
        )
        val bp = PaperBlueprint(
            name = "One 7M",
            sections = listOf(BlueprintSection(title = "Q1", marksPerQuestion = 7, totalQuestions = 1, attemptCount = 1))
        )

        val allowEquiv = PaperPredictionEngine.generateBlueprintPaper(
            subjectName = "Algo",
            questions = onlyFiveMark,
            chapters = chapters,
            blueprint = bp,
            seed = 5L,
            scoringOptions = PredictionScoringOptions(allowMarksEquivalence = true)
        )
        assertEquals("EQUIV_5_7", allowEquiv.slots.first().matchQuality)

        val strict = PaperPredictionEngine.generateBlueprintPaper(
            subjectName = "Algo",
            questions = onlyFiveMark,
            chapters = chapters,
            blueprint = bp,
            seed = 5L,
            scoringOptions = PredictionScoringOptions(allowMarksEquivalence = false)
        )
        assertEquals("FALLBACK", strict.slots.first().matchQuality)
    }

    @Test
    fun questionBankPdfEngine_filterAndGroupCoversAllModesAndFilters() {
        val chapters = sampleChapters()
        val qs = sampleQuestions()
        val checks = mapOf(
            "q_1" to QuestionCheckState(questionId = "q_1", isDone = true, revisedCount = 2),
            "q_2" to QuestionCheckState(questionId = "q_2", isDone = false, revisedCount = 1)
        )

        // All 8 group modes produce non-empty valid groupings containing all questions
        QuestionBankGroupMode.entries.forEach { mode ->
            val sections = QuestionBankPdfEngine.filterAndGroupQuestions(
                questions = qs,
                chapters = chapters,
                checkStates = checks,
                options = QuestionBankPdfOptions(groupMode = mode)
            )
            assertTrue("Mode $mode should produce sections", sections.isNotEmpty())
            val flatCount = sections.sumOf { it.questions.size }
            assertTrue("Mode $mode should retain questions (got $flatCount)", flatCount >= qs.size)
        }

        // Priority filter
        val highOnly = QuestionBankPdfEngine.filterAndGroupQuestions(
            questions = qs,
            chapters = chapters,
            checkStates = checks,
            options = QuestionBankPdfOptions(
                groupMode = QuestionBankGroupMode.PRIORITY_WISE,
                selectedPriorities = setOf("High")
            )
        )
        assertEquals(1, highOnly.size)
        assertEquals("High Priority", highOnly.first().title)
        assertTrue(highOnly.first().questions.all { it.priority == "High" })

        // Done status filter
        val doneOnly = QuestionBankPdfEngine.filterAndGroupQuestions(
            questions = qs,
            chapters = chapters,
            checkStates = checks,
            options = QuestionBankPdfOptions(
                groupMode = QuestionBankGroupMode.STATUS_WISE,
                statusFilter = QuestionBankStatusFilter.DONE
            )
        )
        assertEquals(1, doneOnly.size)
        assertEquals(listOf("q_1"), doneOnly.first().questions.map { it.id })

        // Marks + chapter filter
        val ch2SevenMark = QuestionBankPdfEngine.filterAndGroupQuestions(
            questions = qs,
            chapters = chapters,
            checkStates = checks,
            options = QuestionBankPdfOptions(
                groupMode = QuestionBankGroupMode.MARKS_WISE,
                selectedChapterIds = setOf("ch_2"),
                includeWholeSubject = false,
                selectedMarks = setOf(7)
            )
        )
        assertEquals(1, ch2SevenMark.size)
        assertEquals(listOf("q_7"), ch2SevenMark.first().questions.map { it.id })

        // Search keyword filter
        val pyqSearch = QuestionBankPdfEngine.filterAndGroupQuestions(
            questions = qs,
            chapters = chapters,
            checkStates = checks,
            options = QuestionBankPdfOptions(
                groupMode = QuestionBankGroupMode.FLAT_LIST,
                searchQuery = "pyq"
            )
        )
        assertTrue(pyqSearch.first().questions.all { it.tagsCsv.contains("PYQ", ignoreCase = true) })
    }

    @Test
    fun spacedRepetitionRatings_computeIntervalsAndMasteryAccurately() {
        val now = 1_000_000L
        val initial = QuestionCheckState(questionId = "q_1")

        val again = StudyVaultExtrasStore.computeNextCheckState(initial, "AGAIN", now)
        assertFalse(again.isDone)
        assertEquals(1, again.confidence)
        assertEquals(1, again.revisedCount)
        assertEquals(now + StudyVaultExtrasStore.TEN_MINUTES_MS, again.nextReviewAt)

        val hard = StudyVaultExtrasStore.computeNextCheckState(again, "HARD", now)
        assertFalse(hard.isDone)
        assertEquals(1, hard.confidence)
        assertEquals(2, hard.revisedCount)
        assertEquals(now + StudyVaultExtrasStore.ONE_DAY_MS, hard.nextReviewAt)

        val good = StudyVaultExtrasStore.computeNextCheckState(hard, "GOOD", now)
        assertFalse(good.isDone)
        assertEquals(2, good.confidence)
        assertEquals(3, good.revisedCount)
        assertEquals(now + StudyVaultExtrasStore.THREE_DAYS_MS, good.nextReviewAt)

        val easy = StudyVaultExtrasStore.computeNextCheckState(good, "EASY", now)
        assertTrue(easy.isDone)
        assertEquals(3, easy.confidence)
        assertEquals(4, easy.revisedCount)
        assertEquals(now + StudyVaultExtrasStore.SEVEN_DAYS_MS, easy.nextReviewAt)
    }

    @Test
    fun buildCheckDeck_filtersHardPinnedDueAndMarksWeight() {
        val now = 5_000_000L
        val qs = sampleQuestions()
        val checks = mapOf(
            "q_1" to QuestionCheckState(questionId = "q_1", isDone = true, confidence = 3, nextReviewAt = now + StudyVaultExtrasStore.SEVEN_DAYS_MS),
            "q_2" to QuestionCheckState(questionId = "q_2", isDone = false, confidence = 1, isBookmarked = true, nextReviewAt = now - 1000L),
            "q_3" to QuestionCheckState(questionId = "q_3", isDone = false, confidence = 2, nextReviewAt = now + StudyVaultExtrasStore.THREE_DAYS_MS),
            "q_7" to QuestionCheckState(questionId = "q_7", isDone = false, confidence = 1, nextReviewAt = now - 500L)
        )

        val hardDeck = buildCheckDeck(qs, checks, CheckPriorityMode.ALL_PRIORITY, CheckStatusMode.HARD, "ALL", null, null, 1L, now)
        assertEquals(setOf("q_2", "q_7"), hardDeck.map { it.id }.toSet())

        val pinnedDeck = buildCheckDeck(qs, checks, CheckPriorityMode.ALL_PRIORITY, CheckStatusMode.BOOKMARKED, "ALL", null, null, 1L, now)
        assertEquals(listOf("q_2"), pinnedDeck.map { it.id })

        val dueDeck = buildCheckDeck(qs, checks, CheckPriorityMode.ALL_PRIORITY, CheckStatusMode.DUE, "ALL", null, null, 1L, now)
        assertFalse("q_1 (done) must not be due", dueDeck.any { it.id == "q_1" })
        assertFalse("q_3 (future review) must not be due", dueDeck.any { it.id == "q_3" })
        assertTrue("q_2 (overdue) must be due", dueDeck.any { it.id == "q_2" })

        val sevenMarkHigh = buildCheckDeck(qs, checks, CheckPriorityMode.HIGH_ONLY, CheckStatusMode.ALL, "ALL", selectedMarks = 7, deckSize = null, seed = 2L, now = now)
        assertTrue(sevenMarkHigh.isNotEmpty())
        assertTrue(sevenMarkHigh.all { it.priority == "High" && it.marks.startsWith("7") })
    }

    @Test
    fun flashcardSmartEngine_scoreRecallHandlesStrongPartialWeakAndBlankRef() {
        val ref = "Binary search maintains sorted array partitions and divides search interval logarithmically."

        val strong = FlashcardSmartEngine.scoreRecall(
            "binary search keeps a sorted array partition and divides the interval logarithmically",
            ref
        )
        assertTrue("Expected >= 70% got ${strong.scorePercent}", strong.scorePercent >= 70)
        assertEquals("EASY", strong.suggestedRating)
        assertTrue(strong.matchedKeywords.isNotEmpty())

        val partial = FlashcardSmartEngine.scoreRecall(
            "binary search works on sorted arrays",
            ref
        )
        assertTrue("Expected 35..69% got ${partial.scorePercent}", partial.scorePercent in 35..69)
        assertEquals("GOOD", partial.suggestedRating)
        assertTrue(partial.missedKeywords.isNotEmpty())

        val weak = FlashcardSmartEngine.scoreRecall("unrelated topic about networking", ref)
        assertTrue("Expected < 35% got ${weak.scorePercent}", weak.scorePercent < 35)
        assertEquals("AGAIN", weak.suggestedRating)

        val blankRefWithDraft = FlashcardSmartEngine.scoreRecall("stack fifo overflow", "   ")
        assertEquals("GOOD", blankRefWithDraft.suggestedRating)
        assertTrue(blankRefWithDraft.missedKeywords.isEmpty())

        val blankRefNoDraft = FlashcardSmartEngine.scoreRecall("   ", "")
        assertEquals(0, blankRefNoDraft.scorePercent)
        assertEquals("AGAIN", blankRefNoDraft.suggestedRating)
    }

    @Test
    fun flashcardSmartEngine_buildClozePartsProducesBlanksAndPreservesExactText() {
        val answer = "Dijkstra algorithm computes shortest paths in weighted graphs using priority queue relaxation."
        val parts = FlashcardSmartEngine.buildClozeParts(answer, maxBlanks = 4)
        val blanks = parts.filter { it.isBlank }
        assertTrue(blanks.isNotEmpty())
        assertTrue(blanks.size <= 4)
        assertEquals(blanks.indices.toList(), blanks.map { it.blankIndex })
        assertEquals(answer, parts.joinToString(separator = "") { it.text })

        assertTrue(FlashcardSmartEngine.buildClozeParts("   ").isEmpty())
    }

    @Test
    fun flashcardSmartEngine_extractRubricPointsSplitsBulletsAndParagraphs() {
        val bullets = """
            • Initialize visited array to false
            1. Push source node into queue
            - Relax adjacent edges when shorter
        """.trimIndent()
        val parsedBullets = FlashcardSmartEngine.extractRubricPoints(bullets)
        assertEquals(3, parsedBullets.size)
        assertTrue(parsedBullets[0].startsWith("Initialize"))
        assertTrue(parsedBullets[1].startsWith("Push source"))
        assertTrue(parsedBullets[2].startsWith("Relax adjacent"))

        val paragraph = "Paging avoids external fragmentation completely. It divides logical memory into fixed pages; physical memory is split into matching frames."
        val parsedParagraph = FlashcardSmartEngine.extractRubricPoints(paragraph, maxPoints = 5)
        assertEquals(3, parsedParagraph.size)
    }

    @Test
    fun flashcardSmartEngine_examImpactAndCheatSheetHighlightWeakPyqCards() {
        val now = 10_000_000L
        val hotCard = SubjectQuestionEntity(
            id = "q_hot",
            subjectId = "sub_1",
            chapterId = "ch_1",
            question = "Explain B-Tree deletion cases (GTU PYQ)",
            answer = "Handle leaf underflow by borrowing from sibling or merging keys.",
            priority = "High",
            marks = "7 Marks",
            tagsCsv = "PYQ, IMP",
            isImportant = true,
            isRevised = false
        )
        val masteredLow = SubjectQuestionEntity(
            id = "q_cold",
            subjectId = "sub_1",
            chapterId = "ch_2",
            question = "List array limitations",
            answer = "Fixed size and costly shifts.",
            priority = "Low",
            marks = "3 Marks",
            tagsCsv = "",
            isImportant = false,
            isRevised = true
        )
        val checks = mapOf(
            "q_hot" to QuestionCheckState(
                questionId = "q_hot",
                isDone = false,
                confidence = 1,
                isBookmarked = true,
                mnemonic = "Borrow first, Merge last"
            ),
            "q_cold" to QuestionCheckState(
                questionId = "q_cold",
                isDone = true,
                confidence = 3,
                nextReviewAt = now + StudyVaultExtrasStore.SEVEN_DAYS_MS
            )
        )

        val hotScore = FlashcardSmartEngine.computeExamImpactScore(hotCard, checks["q_hot"], now)
        val coldScore = FlashcardSmartEngine.computeExamImpactScore(masteredLow, checks["q_cold"], now)
        assertTrue("Expected hotScore ($hotScore) > coldScore ($coldScore)", hotScore > coldScore)
        assertTrue(hotScore in 10..99)
        assertTrue(coldScore in 10..99)

        val sheet = FlashcardSmartEngine.buildCheatSheet("DSA", listOf(hotCard), checks)
        assertTrue(sheet.contains("B-Tree deletion"))
        assertTrue(sheet.contains("Hook: Borrow first, Merge last"))
        assertTrue(sheet.contains("Handle leaf underflow"))

        val emptySheet = FlashcardSmartEngine.buildCheatSheet("DSA", emptyList(), emptyMap())
        assertTrue(emptySheet.contains("empty"))

        val examOddsDeck = buildCheckDeck(
            questions = listOf(masteredLow, hotCard),
            checkStates = checks,
            priorityMode = CheckPriorityMode.EXAM_ODDS,
            statusMode = CheckStatusMode.ALL,
            selectedChapterId = "ALL",
            selectedMarks = null,
            deckSize = null,
            seed = 9L,
            now = now
        )
        assertEquals(listOf("q_hot", "q_cold"), examOddsDeck.map { it.id })
    }

    @Test
    fun updateDailyStats_tracksFirstDaySameDayConsecutiveStreakAndGapReset() {
        val day1 = StudyVaultExtrasStore.updateDailyStats(CheckDailyStats(dailyGoal = 15), "2026-12-01")
        assertEquals("2026-12-01", day1.lastStudyDateIso)
        assertEquals(1, day1.todayReviewedCount)
        assertEquals(1, day1.streakDays)
        assertEquals(1, day1.totalCardsReviewed)
        assertEquals(15, day1.dailyGoal)

        val sameDay = StudyVaultExtrasStore.updateDailyStats(day1, "2026-12-01")
        assertEquals(2, sameDay.todayReviewedCount)
        assertEquals(1, sameDay.streakDays)
        assertEquals(2, sameDay.totalCardsReviewed)

        val nextDay = StudyVaultExtrasStore.updateDailyStats(sameDay, "2026-12-02")
        assertEquals("2026-12-02", nextDay.lastStudyDateIso)
        assertEquals(1, nextDay.todayReviewedCount)
        assertEquals(2, nextDay.streakDays)
        assertEquals(3, nextDay.totalCardsReviewed)

        val afterGap = StudyVaultExtrasStore.updateDailyStats(nextDay, "2026-12-05")
        assertEquals("2026-12-05", afterGap.lastStudyDateIso)
        assertEquals(1, afterGap.todayReviewedCount)
        assertEquals(1, afterGap.streakDays)
        assertEquals(4, afterGap.totalCardsReviewed)
    }

    @Test
    fun flashcardSmartEngine_buildTimedRevisionScheduleAndClockFormat() {
        val qs = listOf(
            SubjectQuestionEntity(id = "q_7h", subjectId = "s", chapterId = "c1", question = "Long 7M Q", priority = "High", marks = "7 Marks"),
            SubjectQuestionEntity(id = "q_3l", subjectId = "s", chapterId = "c1", question = "Short 3M Q", priority = "Low", marks = "3 Marks"),
            SubjectQuestionEntity(id = "q_5m", subjectId = "s", chapterId = "c2", question = "Mid 5M Q", priority = "Medium", marks = "5 Marks"),
            SubjectQuestionEntity(id = "q_7h2", subjectId = "s", chapterId = "c2", question = "Another 7M Q", priority = "High", marks = "7 Marks")
        )

        val weighted = FlashcardSmartEngine.buildTimedRevisionSchedule(
            questions = qs,
            totalMinutes = 40,
            weighted = true,
            breakEveryMinutes = 0
        )
        assertEquals(4, weighted.size)
        assertEquals(40, weighted.sumOf { it.durationMinutes })
        val d7 = weighted.first { it.questionId == "q_7h" }.durationMinutes
        val d3 = weighted.first { it.questionId == "q_3l" }.durationMinutes
        assertTrue("Expected 7M High ($d7) > 3M Low ($d3)", d7 > d3)

        val equal = FlashcardSmartEngine.buildTimedRevisionSchedule(
            questions = qs,
            totalMinutes = 40,
            weighted = false,
            breakEveryMinutes = 0
        )
        assertTrue(equal.all { it.durationMinutes == 10 })

        val withBreak = FlashcardSmartEngine.buildTimedRevisionSchedule(
            questions = qs,
            totalMinutes = 60,
            weighted = false,
            breakEveryMinutes = 25,
            breakDurationMinutes = 5
        )
        assertTrue("Expected at least one break inserted", withBreak.any { it.breakBeforeMinutes == 5 })
        assertTrue(withBreak.all { it.durationMinutes >= 1 })

        assertTrue(FlashcardSmartEngine.buildTimedRevisionSchedule(emptyList(), 30).isEmpty())

        assertEquals("09:15", FlashcardSmartEngine.formatOffsetClockTime("09:00", 15))
        assertEquals("00:10", FlashcardSmartEngine.formatOffsetClockTime("23:50", 20))
        assertEquals("18:05", FlashcardSmartEngine.formatOffsetClockTime("17:45", 20))
    }
}

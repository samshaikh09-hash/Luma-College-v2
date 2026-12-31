package io.github.impostor343.luma

import io.github.impostor343.luma.data.db.ExamReviewQuestionEntity
import io.github.impostor343.luma.data.db.SubjectChapterEntity
import io.github.impostor343.luma.data.db.SubjectQuestionEntity
import io.github.impostor343.luma.domain.*
import org.junit.Assert.*
import org.junit.Test

class PaperPredictionAndExamReviewTest {

    private fun sampleChapters(subjectId: String = "sub_1"): List<SubjectChapterEntity> =
        (1..5).map { num ->
            SubjectChapterEntity(
                id = "ch_$num",
                subjectId = subjectId,
                chapterNumber = num,
                title = "Chapter $num"
            )
        }

    private fun sampleQuestions(subjectId: String = "sub_1"): List<SubjectQuestionEntity> {
        val list = mutableListOf<SubjectQuestionEntity>()
        val priorities = listOf("High", "High", "Medium", "Low")
        val marksList = listOf("3 Marks", "4 Marks", "5 Marks", "7 Marks")
        var idx = 1
        for (coNum in 1..5) {
            for (m in marksList) {
                for (k in 1..3) {
                    val prio = priorities[(idx + k) % priorities.size]
                    list.add(
                        SubjectQuestionEntity(
                            id = "q_$idx",
                            subjectId = subjectId,
                            chapterId = "ch_$coNum",
                            question = "CO$coNum ($m) Question #$idx [$prio]",
                            answer = "Answer for Q#$idx",
                            priority = prio,
                            marks = m,
                            co = "CO$coNum",
                            isImportant = prio == "High"
                        )
                    )
                    idx++
                }
            }
        }
        return list
    }

    @Test
    fun marksParsingAndEquivalenceRules_workAccurately() {
        assertEquals(3, PaperPredictionEngine.parseMarksInt("3"))
        assertEquals(4, PaperPredictionEngine.parseMarksInt("4 Marks"))
        assertEquals(5, PaperPredictionEngine.parseMarksInt("5M"))
        assertEquals(7, PaperPredictionEngine.parseMarksInt("5-7 marks"))
        assertNull(PaperPredictionEngine.parseMarksInt(""))

        // Exact matches
        assertTrue(PaperPredictionEngine.areMarksEquivalent(3, 3))
        assertTrue(PaperPredictionEngine.areMarksEquivalent(4, 4))
        assertTrue(PaperPredictionEngine.areMarksEquivalent(5, 5))
        assertTrue(PaperPredictionEngine.areMarksEquivalent(7, 7))

        // Direct equivalence: 4 <-> 5 and 5 <-> 7
        assertTrue(PaperPredictionEngine.areMarksEquivalent(4, 5))
        assertTrue(PaperPredictionEngine.areMarksEquivalent(5, 4))
        assertTrue(PaperPredictionEngine.areMarksEquivalent(5, 7))
        assertTrue(PaperPredictionEngine.areMarksEquivalent(7, 5))

        // Non-direct pairs
        assertFalse(PaperPredictionEngine.areMarksEquivalent(3, 7))
        assertFalse(PaperPredictionEngine.areMarksEquivalent(3, 5))

        // Tier ordering: Exact(0) < Equiv(1) < Fallback(2)
        val (tExact, qExact) = PaperPredictionEngine.evaluateMarksMatch(5, 5)
        val (t45, q45) = PaperPredictionEngine.evaluateMarksMatch(5, 4)
        val (t57, q57) = PaperPredictionEngine.evaluateMarksMatch(7, 5)
        val (tFall, qFall) = PaperPredictionEngine.evaluateMarksMatch(7, 3)
        assertEquals(0, tExact)
        assertEquals("EXACT", qExact)
        assertEquals(1, t45)
        assertEquals("EQUIV_4_5", q45)
        assertEquals(1, t57)
        assertEquals("EQUIV_5_7", q57)
        assertTrue(tFall >= 2)
        assertEquals("FALLBACK", qFall)
    }

    @Test
    fun midSemCoPattern_enforcesSectionLetterCoMappingAnd60of90Marks() {
        val chapters = sampleChapters()
        val questions = sampleQuestions()
        // Mixed, out-of-order, repeated CO across sections (exact rule from reference PNG)
        val pattern = MidSemCoPattern(
            coX1 = "CO3",
            coY1 = "CO1",
            coZ1 = "CO5",
            coX2 = "CO2",
            coY2 = "CO4",
            coZ2 = "CO3"
        )

        val paper = PaperPredictionEngine.generateMidSemPaper(
            subjectName = "DSA",
            questions = questions,
            chapters = chapters,
            coPattern = pattern,
            priorityMode = PriorityMixMode.HIGH_MIX,
            seed = 42L
        )

        assertEquals(PaperFormatType.MID_SEM_CO, paper.format)
        assertEquals(60, paper.maxScoreableMarks)
        assertEquals(90, paper.totalPrintedMarks)
        assertEquals(18, paper.slots.size)
        assertEquals(0, paper.unfilledCount)
        assertEquals(18, paper.slots.mapNotNull { it.questionId }.distinct().size)

        // Verify CO is fixed by letter inside Section A across Q-1, Q-2, Q-3
        val secA = paper.slots.filter { it.sectionLabel == "Section A" }
        assertEquals(9, secA.size)
        secA.filter { it.subQuestion == "A" }.forEach { slot ->
            assertEquals(3, slot.targetMarks)
            assertEquals("CO3", slot.co)
            assertTrue(slot.questionText.startsWith("CO3"))
        }
        secA.filter { it.subQuestion == "B" }.forEach { slot ->
            assertEquals(5, slot.targetMarks)
            assertEquals("CO1", slot.co)
            assertTrue(slot.questionText.startsWith("CO1"))
        }
        secA.filter { it.subQuestion == "C" }.forEach { slot ->
            assertEquals(7, slot.targetMarks)
            assertEquals("CO5", slot.co)
            assertTrue(slot.questionText.startsWith("CO5"))
        }

        // Verify CO is fixed by letter inside Section B across Q-1, Q-2, Q-3
        val secB = paper.slots.filter { it.sectionLabel == "Section B" }
        assertEquals(9, secB.size)
        secB.filter { it.subQuestion == "A" }.forEach { assertEquals("CO2", it.co) }
        secB.filter { it.subQuestion == "B" }.forEach { assertEquals("CO4", it.co) }
        secB.filter { it.subQuestion == "C" }.forEach { assertEquals("CO3", it.co) }
    }

    @Test
    fun equivalence4to5And5to7_fillsMidSemAndGtuSlotsCleanly() {
        val chapters = sampleChapters()
        // Question bank contains ONLY 3M, 4M, and 5M questions (zero 7M questions, and zero 5M for CO1)
        val qs = listOf(
            SubjectQuestionEntity(id = "q3a", subjectId = "s", chapterId = "ch_1", question = "3M Q1", marks = "3 Marks", co = "CO1", priority = "High"),
            SubjectQuestionEntity(id = "q4a", subjectId = "s", chapterId = "ch_1", question = "4M Q used as 5M", marks = "4 Marks", co = "CO1", priority = "High"),
            SubjectQuestionEntity(id = "q5a", subjectId = "s", chapterId = "ch_1", question = "5M Q used as 7M", marks = "5 Marks", co = "CO1", priority = "High")
        )

        val custom = PaperPredictionEngine.generateCustomMarksPaper(
            subjectName = "OS",
            questions = qs,
            chapters = chapters,
            spec = CustomPaperSpec(count3m = 1, count5m = 1, count7m = 1),
            priorityMode = PriorityMixMode.HIGH_FIRST,
            seed = 7L
        )
        assertEquals(15, custom.maxScoreableMarks)
        assertEquals(3, custom.slots.size)
        val slot3 = custom.slots.first { it.targetMarks == 3 }
        val slot5 = custom.slots.first { it.targetMarks == 5 }
        val slot7 = custom.slots.first { it.targetMarks == 7 }

        assertEquals("q3a", slot3.questionId)
        assertEquals("EXACT", slot3.matchQuality)
        assertEquals("q4a", slot5.questionId)
        assertEquals("EQUIV_4_5", slot5.matchQuality)
        assertEquals("q5a", slot7.questionId)
        assertEquals("EQUIV_5_7", slot7.matchQuality)
    }

    @Test
    fun finalGtuPattern_matchesExactStructure70Scoreable119Printed() {
        val chapters = sampleChapters()
        val questions = sampleQuestions()

        val paper = PaperPredictionEngine.generateGtuFinalPaper(
            subjectName = "DBMS",
            questions = questions,
            chapters = chapters,
            priorityMode = PriorityMixMode.HIGH_MIX,
            seed = 101L
        )

        assertEquals(PaperFormatType.FINAL_GTU, paper.format)
        assertEquals(70, paper.maxScoreableMarks)
        assertEquals(119, paper.totalPrintedMarks)
        assertEquals(25, paper.slots.size)
        assertEquals(0, paper.unfilledCount)
        assertEquals(25, paper.slots.mapNotNull { it.questionId }.distinct().size)

        // Q1: 3 slots (A=3, B=4, C=7), no optionGroup
        val q1 = paper.slots.filter { it.questionNumber == 1 }
        assertEquals(listOf(3, 4, 7), q1.map { it.targetMarks })
        assertTrue(q1.all { it.optionGroup.isBlank() })

        // Q2: 4 slots (A=3, B=4, C=7 branch 1, C=7 branch 2)
        val q2 = paper.slots.filter { it.questionNumber == 2 }
        assertEquals(listOf(3, 4, 7, 7), q2.map { it.targetMarks })
        assertEquals(2, q2.count { it.optionGroup == "Q2_C" })
        assertEquals(setOf(1, 2), q2.filter { it.optionGroup == "Q2_C" }.map { it.optionBranch }.toSet())

        // Q3, Q4, Q5: 6 slots each (Option 1: 3,4,7 OR Option 2: 3,4,7)
        for (qNum in 3..5) {
            val qSlots = paper.slots.filter { it.questionNumber == qNum }
            assertEquals(6, qSlots.size)
            assertEquals(listOf(3, 4, 7), qSlots.filter { it.optionBranch == 1 }.map { it.targetMarks })
            assertEquals(listOf(3, 4, 7), qSlots.filter { it.optionBranch == 2 }.map { it.targetMarks })
            assertTrue(qSlots.all { it.optionGroup == "Q$qNum" })
        }

        // Priority mix should include High priority heavily + mix of others
        assertTrue("High priority should be prominent", paper.highCount >= 10)
        assertTrue("Other priorities should be mixed in", paper.mediumCount + paper.lowCount > 0)
    }

    @Test
    fun customTargetMarksPartition_hitsExactTotalForRange3To120() {
        for (target in 3..120) {
            val slots = PaperPredictionEngine.partitionMarksIntoSlots(target)
            assertEquals("Partition sum must equal $target", target, slots.sum())
            assertTrue("All slots should be positive for $target", slots.all { it > 0 })
        }
    }

    @Test
    fun swapSlotQuestion_replacesWithUnusedCandidateAndRoundtripsJson() {
        val chapters = sampleChapters()
        val questions = sampleQuestions()
        val paper = PaperPredictionEngine.generateCustomMarksPaper(
            subjectName = "CN",
            questions = questions,
            chapters = chapters,
            spec = CustomPaperSpec(targetMarks = 30),
            priorityMode = PriorityMixMode.HIGH_MIX,
            seed = 9L
        )
        val targetSlot = paper.slots.first()
        val oldIds = paper.slots.mapNotNull { it.questionId }.toSet()

        val swapped = PaperPredictionEngine.swapSlotQuestion(
            slots = paper.slots,
            slotId = targetSlot.id,
            questions = questions,
            chapters = chapters,
            enforceCo = false,
            seed = 99L
        )
        val newSlot = swapped.first { it.id == targetSlot.id }
        assertNotEquals(targetSlot.questionId, newSlot.questionId)
        assertFalse("Swapped question should be previously unused", newSlot.questionId in oldIds)

        val encoded = PaperPredictionEngine.encodeSlots(swapped)
        val decoded = PaperPredictionEngine.decodeSlots(encoded)
        assertEquals(swapped, decoded)
    }

    @Test
    fun realExamScoring_midSemBestTwoOfThreeNeverExceeds60() {
        val scaffold = ExamReviewScoring.scaffoldQuestions(PaperFormatType.MID_SEM_CO, "rev_1")
        assertEquals(18, scaffold.size)

        // Student attempts ALL 3 questions in both sections with different scores:
        // Section A: Q1 = 10, Q2 = 14, Q3 = 12 -> Best 2 = 14 + 12 = 26 / 30
        // Section B: Q1 = 15, Q2 = 15, Q3 = 15 -> Best 2 = 15 + 15 = 30 / 30 (capped, NOT 45!)
        val scoredQs = scaffold.map { q ->
            val score = when {
                q.sectionLabel == "Section A" && q.questionNumber == 1 -> when (q.subQuestion) {
                    "A" -> 2.0; "B" -> 3.0; else -> 5.0 // 10
                }
                q.sectionLabel == "Section A" && q.questionNumber == 2 -> when (q.subQuestion) {
                    "A" -> 3.0; "B" -> 4.0; else -> 7.0 // 14
                }
                q.sectionLabel == "Section A" && q.questionNumber == 3 -> when (q.subQuestion) {
                    "A" -> 2.0; "B" -> 4.0; else -> 6.0 // 12
                }
                else -> q.maxMarks // Section B all full marks (15 each)
            }
            q.copy(attempted = true, marksScored = score)
        }

        val summary = ExamReviewScoring.calculateScore(PaperFormatType.MID_SEM_CO, scoredQs)
        assertEquals(90.0, summary.totalPrinted, 0.001)
        assertEquals(60.0, summary.maxScoreable, 0.001)
        assertEquals(56.0, summary.totalScored, 0.001) // 26 + 30
        assertEquals((56.0 / 60.0) * 100.0, summary.percentage, 0.01)
    }

    @Test
    fun realExamScoring_gtuFinalOrBranchesNeverDoubleCount() {
        val scaffold = ExamReviewScoring.scaffoldQuestions(PaperFormatType.FINAL_GTU, "rev_gtu")
        assertEquals(25, scaffold.size)

        // Student scores in BOTH OR branches on Q2(C) and Q3..Q5:
        // Q1: 3 + 4 + 6 = 13
        // Q2: A=3, B=4, C(Opt1)=5, C(Opt2)=7 -> max(5,7)=7 -> Q2 = 14
        // Q3: Opt1=10, Opt2=12 -> 12
        // Q4: Opt1=14, Opt2=14 -> 14 (NOT 28!)
        // Q5: Opt1=8.5, Opt2=0 -> 8.5
        // Total = 13 + 14 + 12 + 14 + 8.5 = 61.5 / 70
        val scoredQs = scaffold.map { q ->
            val sc = when {
                q.questionNumber == 1 -> if (q.subQuestion == "C") 6.0 else q.maxMarks
                q.questionNumber == 2 && q.optionGroup == "Q2_C" -> if (q.optionBranch == 1) 5.0 else 7.0
                q.questionNumber == 2 -> q.maxMarks
                q.questionNumber == 3 && q.optionBranch == 1 -> if (q.subQuestion == "C") 3.0 else q.maxMarks // 3+4+3=10
                q.questionNumber == 3 && q.optionBranch == 2 -> if (q.subQuestion == "C") 5.0 else q.maxMarks // 3+4+5=12
                q.questionNumber == 4 -> q.maxMarks // both branches full 14
                q.questionNumber == 5 && q.optionBranch == 1 -> when (q.subQuestion) {
                    "A" -> 2.5; "B" -> 3.0; else -> 3.0 // 8.5
                }
                else -> 0.0
            }
            q.copy(attempted = true, marksScored = sc)
        }

        val summary = ExamReviewScoring.calculateScore(PaperFormatType.FINAL_GTU, scoredQs)
        assertEquals(119.0, summary.totalPrinted, 0.001)
        assertEquals(70.0, summary.maxScoreable, 0.001)
        assertEquals(61.5, summary.totalScored, 0.001)
    }

    @Test
    fun aiImportParser_parsesCoAndNormalizesNumericMarks() {
        val raw = """
            {
              "chapters": [
                {
                  "chapterNumber": 2,
                  "title": "Trees & Graphs",
                  "questions": [
                    {
                      "question": "Explain AVL tree rotations with example.",
                      "answer": "LL, RR, LR, RL rotations.",
                      "priority": "High",
                      "marks": "7",
                      "co": "CO3",
                      "difficulty": "Hard",
                      "tags": ["IMP"]
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val preview = QuestionBankAiImportParser.parseAndPreview(
            rawInput = raw,
            subjectId = "sub_1",
            existingChapters = emptyList(),
            existingQuestions = emptyList()
        ).getOrThrow()
        assertEquals(1, preview.newChapters.size)
        assertEquals(1, preview.questionsToInsert.size)
        assertEquals("CO3", preview.questionsToInsert.first().co)
        assertEquals("7 Marks", preview.questionsToInsert.first().marks)
    }
}

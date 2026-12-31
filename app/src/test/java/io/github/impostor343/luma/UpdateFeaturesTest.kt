package io.github.impostor343.luma

import io.github.impostor343.luma.data.db.CalendarEventEntity
import io.github.impostor343.luma.data.db.ResultSemesterEntity
import io.github.impostor343.luma.data.db.ResultSubjectEntity
import io.github.impostor343.luma.data.db.SubjectEntity
import io.github.impostor343.luma.data.db.TimetableLectureEntity
import io.github.impostor343.luma.data.model.EventCategory
import io.github.impostor343.luma.domain.CgpaStatus
import io.github.impostor343.luma.domain.GtuAcademicEngine
import io.github.impostor343.luma.domain.NextUpItem
import io.github.impostor343.luma.domain.NextUpSelector
import io.github.impostor343.luma.domain.SemesterCompletionStatus
import io.github.impostor343.luma.domain.SubjectVisuals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Verifies the new customization, icon catalog, Next Up widget filtering,
 * and pending/empty-grade current-semester results rules.
 */
class UpdateFeaturesTest {

    private val zone = ZoneId.of("UTC")

    @Test
    fun subjectVisuals_hasExpandedUniqueIconsAndCategoryFiltering() {
        val all = SubjectVisuals.iconOptions
        assertTrue("Expected expanded icon library (>40 entries)", all.size > 40)

        val keys = all.map { it.key }
        assertEquals("Every icon key must be unique", keys.size, keys.toSet().size)

        // All non-empty icon entries must expose a Compose ImageVector for exact widget rendering.
        all.filter { it.key.isNotEmpty() }.forEach { opt ->
            assertNotNull("Icon '${opt.key}' must provide an ImageVector", opt.icon)
        }

        // Category filtering returns subsets and "All" returns everything.
        assertEquals(all.size, SubjectVisuals.optionsInCategory("All").size)
        SubjectVisuals.iconCategories.filter { it != "All" }.forEach { cat ->
            val filtered = SubjectVisuals.optionsInCategory(cat)
            assertTrue("Category '$cat' should not be empty", filtered.isNotEmpty())
            assertTrue(filtered.all { it.category == cat })
        }

        // Unknown key safely falls back to the Initials option.
        assertEquals("", SubjectVisuals.optionForKey("does_not_exist").key)
    }

    @Test
    fun nextUpSelector_respectsIncludeTypeFilters() {
        val monday = LocalDate.of(2026, 12, 7)
        val now = ZonedDateTime.of(2026, 12, 7, 8, 0, 0, 0, zone)

        val os = SubjectEntity(
            id = "s_os",
            semesterId = "sem5",
            name = "Operating Systems"
        )
        val lecture = TimetableLectureEntity(
            id = "l1",
            semesterId = "sem5",
            dayOfWeek = monday.dayOfWeek.value,
            lectureNumber = 1,
            subjectId = os.id,
            startTimeMinutes = 9 * 60,
            endTimeMinutes = 10 * 60
        )
        val examEvent = CalendarEventEntity(
            id = "e_exam",
            title = "OS Midsem Exam",
            category = EventCategory.COLLEGE_EXAM.name,
            dateIso = monday.toString(),
            startTimeMinutes = 10 * 60,
            endTimeMinutes = 11 * 60,
            subjectId = os.id
        )
        val submissionEvent = CalendarEventEntity(
            id = "e_sub",
            title = "OS Lab Report",
            category = EventCategory.ASSIGNMENT.name,
            dateIso = monday.toString(),
            startTimeMinutes = 12 * 60,
            endTimeMinutes = 12 * 60 + 30,
            isDeadline = true,
            subjectId = os.id
        )

        // Excluding lectures picks the exam instead.
        val withoutLectures = NextUpSelector.findNextSingleItem(
            lectures = listOf(lecture),
            subjects = listOf(os),
            attendanceRecords = emptyList(),
            events = listOf(examEvent, submissionEvent),
            now = now,
            includeLectures = false
        )
        assertTrue(withoutLectures is NextUpItem.EventItem)
        assertEquals("e_exam", (withoutLectures as NextUpItem.EventItem).event.id)

        // Excluding both lectures and exams picks the submission.
        val onlySubmissions = NextUpSelector.findNextSingleItem(
            lectures = listOf(lecture),
            subjects = listOf(os),
            attendanceRecords = emptyList(),
            events = listOf(examEvent, submissionEvent),
            now = now,
            includeLectures = false,
            includeExams = false
        )
        assertTrue(onlySubmissions is NextUpItem.EventItem)
        assertEquals("e_sub", (onlySubmissions as NextUpItem.EventItem).event.id)

        // Excluding all types returns null.
        val nothing = NextUpSelector.findNextSingleItem(
            lectures = listOf(lecture),
            subjects = listOf(os),
            attendanceRecords = emptyList(),
            events = listOf(examEvent, submissionEvent),
            now = now,
            includeLectures = false,
            includeExams = false,
            includeSubmissions = false,
            includeOtherCollege = false
        )
        assertNull(nothing)
    }

    @Test
    fun gtuAcademicEngine_pendingEmptyGradeSubjectsDoNotAffectMetrics() {
        val sem5Id = GtuAcademicEngine.resultSemesterId(5)
        val sem5 = ResultSemesterEntity(
            id = sem5Id,
            yearNumber = GtuAcademicEngine.yearOfGlobalSem(5),
            semesterNumber = GtuAcademicEngine.semInYearOfGlobalSem(5),
            isResultComplete = true
        )
        val pendingA = ResultSubjectEntity(
            id = "rsub_auto_${sem5Id}_a",
            resultSemesterId = sem5Id,
            name = "Operating Systems",
            subjectCode = "3150710",
            credits = 3.0,
            grade = "",
            gradePoint = 0.0,
            passed = false,
            attemptNumber = 1,
            attemptType = "REGULAR",
            recordedAt = 1000L
        )
        val pendingB = ResultSubjectEntity(
            id = "rsub_auto_${sem5Id}_b",
            resultSemesterId = sem5Id,
            name = "Computer Networks",
            subjectCode = "3150711",
            credits = 3.0,
            grade = "   ",
            gradePoint = 0.0,
            passed = false,
            attemptNumber = 1,
            attemptType = "REGULAR",
            recordedAt = 1000L
        )

        assertTrue(GtuAcademicEngine.isAttemptPending(pendingA))
        assertTrue(GtuAcademicEngine.isAttemptPending(pendingB))
        assertFalse(GtuAcademicEngine.isAttemptPassing(pendingA))
        assertEquals(0.0, GtuAcademicEngine.resolvedGradePoint(pendingA), 0.0)

        val reportPendingOnly = GtuAcademicEngine.evaluate(
            semesters = listOf(sem5),
            subjects = listOf(pendingA, pendingB)
        )
        val s5Pending = reportPendingOnly.semester(5)
        assertTrue(s5Pending.hasAnyData)
        assertEquals(2, s5Pending.pendingSubjects.size)
        assertTrue(s5Pending.resolvedSubjects.isEmpty())
        assertNull(s5Pending.effectiveSpi)
        assertEquals(0.0, s5Pending.earnedCredits, 0.0)
        assertEquals(0, s5Pending.unresolvedBacklogs)
        assertEquals(SemesterCompletionStatus.INCOMPLETE, s5Pending.status)
        assertNull(reportPendingOnly.overallCpi.value)
        assertNull(reportPendingOnly.degreeCgpa.value)
        assertEquals(CgpaStatus.NOT_AVAILABLE, reportPendingOnly.degreeCgpa.status)

        // Once one subject is graded and the other stays pending:
        // SPI reflects only the graded subject; the pending one remains listed without distorting stats.
        val gradedA = pendingA.copy(grade = "AA", gradePoint = 10.0, passed = true)
        val reportMixed = GtuAcademicEngine.evaluate(
            semesters = listOf(sem5),
            subjects = listOf(gradedA, pendingB)
        )
        val s5Mixed = reportMixed.semester(5)
        assertEquals(1, s5Mixed.resolvedSubjects.size)
        assertEquals(1, s5Mixed.pendingSubjects.size)
        assertEquals("Computer Networks", s5Mixed.pendingSubjects.first().name)
        assertEquals(10.0, s5Mixed.effectiveSpi!!, 0.0001)
        assertEquals(3.0, s5Mixed.earnedCredits, 0.0001)
        assertEquals(0, s5Mixed.unresolvedBacklogs)
        assertEquals(SemesterCompletionStatus.INCOMPLETE, s5Mixed.status)
        assertEquals(CgpaStatus.PROVISIONAL, reportMixed.degreeCgpa.status)
    }
}

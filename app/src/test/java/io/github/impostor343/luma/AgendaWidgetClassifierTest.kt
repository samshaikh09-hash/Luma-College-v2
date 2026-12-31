package io.github.impostor343.luma

import io.github.impostor343.luma.data.db.CalendarEventEntity
import io.github.impostor343.luma.data.model.EventCategory
import io.github.impostor343.luma.widgets.AgendaWidgetClassifier
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies that every college-related event routes to the Agenda widget's College tab
 * (never leaking into Personal) and that exams/deadlines use the extended visibility window.
 */
class AgendaWidgetClassifierTest {

    @Test
    fun isCollegeEvent_catchesAllCollegeCategoriesLinksAndTags() {
        assertTrue(
            AgendaWidgetClassifier.isCollegeEvent(
                CalendarEventEntity(id = "1", title = "OS Exam", category = EventCategory.COLLEGE_EXAM.name, dateIso = "2026-12-31")
            )
        )
        assertTrue(
            AgendaWidgetClassifier.isCollegeEvent(
                CalendarEventEntity(id = "2", title = "Assignment", category = EventCategory.ASSIGNMENT.name, dateIso = "2026-12-31")
            )
        )
        // Subject-linked deadline or project belongs in College even when its category is DEADLINE/PROJECT.
        assertTrue(
            AgendaWidgetClassifier.isCollegeEvent(
                CalendarEventEntity(
                    id = "3",
                    title = "DBMS Mini Project",
                    category = EventCategory.PROJECT.name,
                    dateIso = "2026-12-31",
                    subjectId = "sub_dbms"
                )
            )
        )
        assertTrue(
            AgendaWidgetClassifier.isCollegeEvent(
                CalendarEventEntity(
                    id = "4",
                    title = "Fee Receipt",
                    category = EventCategory.DEADLINE.name,
                    dateIso = "2026-12-31",
                    semesterId = "sem5"
                )
            )
        )
        // Custom-tagged exam/viva event also belongs in College.
        assertTrue(
            AgendaWidgetClassifier.isCollegeEvent(
                CalendarEventEntity(
                    id = "5",
                    title = "External Viva",
                    category = EventCategory.CUSTOM.name,
                    dateIso = "2026-12-31",
                    customTag = "Viva"
                )
            )
        )
        // Plain personal event stays strictly in Personal.
        assertFalse(
            AgendaWidgetClassifier.isCollegeEvent(
                CalendarEventEntity(
                    id = "6",
                    title = "Dentist Appointment",
                    category = EventCategory.PERSONAL_TASK.name,
                    dateIso = "2026-12-25"
                )
            )
        )
    }

    @Test
    fun isVisibleInCollegeAgenda_showsExamNineDaysOutEvenWhenGeneralHorizonIsSevenDays() {
        val todayIso = "2026-12-22"
        val generalEndIso = "2026-12-29" // +7 days
        val examEndIso = "2027-01-21"    // +30 days
        val nineDaysOut = "2026-12-31"

        val exam = CalendarEventEntity(
            id = "e_exam",
            title = "CN Endsem Exam",
            category = EventCategory.COLLEGE_EXAM.name,
            dateIso = nineDaysOut
        )
        val nonExamCollegeReminder = CalendarEventEntity(
            id = "e_rem",
            title = "Library Notice",
            category = EventCategory.REMINDER_COLLEGE.name,
            dateIso = nineDaysOut
        )

        assertTrue(
            AgendaWidgetClassifier.isVisibleInCollegeAgenda(
                event = exam,
                todayIso = todayIso,
                generalHorizonEndIso = generalEndIso,
                examHorizonEndIso = examEndIso,
                showCompleted = true
            )
        )
        assertFalse(
            AgendaWidgetClassifier.isVisibleInCollegeAgenda(
                event = nonExamCollegeReminder,
                todayIso = todayIso,
                generalHorizonEndIso = generalEndIso,
                examHorizonEndIso = examEndIso,
                showCompleted = true
            )
        )
        assertFalse(
            AgendaWidgetClassifier.isVisibleInCollegeAgenda(
                event = exam.copy(isCompleted = true),
                todayIso = todayIso,
                generalHorizonEndIso = generalEndIso,
                examHorizonEndIso = examEndIso,
                showCompleted = false
            )
        )
    }
}

package io.github.impostor343.luma

import io.github.impostor343.luma.data.db.CalendarEventEntity
import io.github.impostor343.luma.data.db.SubjectEntity
import io.github.impostor343.luma.data.db.SemesterEntity
import io.github.impostor343.luma.data.db.TimetableLectureEntity
import io.github.impostor343.luma.data.model.EventCategory
import io.github.impostor343.luma.data.model.MainCategory
import io.github.impostor343.luma.domain.AiImportPreset
import io.github.impostor343.luma.domain.AiImportSectionKey
import io.github.impostor343.luma.domain.CollegeImportParser
import io.github.impostor343.luma.domain.ImportEntryRef
import io.github.impostor343.luma.domain.ImportedAcademicItem
import io.github.impostor343.luma.domain.ImportedDayLabel
import io.github.impostor343.luma.domain.ImportedItem
import io.github.impostor343.luma.domain.ImportedLecture
import io.github.impostor343.luma.domain.ImportedSemesterPayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CollegeImportParserTest {

    @Test
    fun `generated ChatGPT prompt contains schemaVersion 1 and strict anti-hallucination rules`() {
        val prompt = CollegeImportParser.generateChatGptPrompt("Semester 5")
        assertTrue(prompt.contains("\"schemaVersion\": 1"))
        assertTrue(prompt.contains("Semester 5"))
        assertTrue(prompt.contains("NEVER invent or guess"))
        assertTrue(prompt.contains("\"holidays\""))
        assertTrue(prompt.contains("\"examinations\""))
        assertTrue(prompt.contains("\"assignments\""))
        assertTrue(prompt.contains("\"academicEvents\""))
    }

    @Test
    fun `parses fenced JSON detects duplicates and materializes entities`() {
        val fencedJson = """
            ```json
            {
              "schemaVersion": 1,
              "source": "college-timetable-and-calendar",
              "semester": {
                "name": "Semester 5",
                "semesterNumber": 5,
                "startDate": "2026-08-01",
                "endDate": "2026-12-20",
                "attendanceThresholdPercent": 75
              },
              "subjects": [
                { "id": "CS501", "code": "CS501", "name": "Database Management Systems", "teacher": "Dr. Mehta", "room": "B-204", "building": "Block B" },
                { "id": "CS502", "code": "CS502", "name": "Operating Systems", "teacher": "Prof. Sen", "room": "B-206", "building": "Block B" }
              ],
              "timetable": [
                { "weekday": "Monday", "lectureNumber": 1, "subjectId": "CS501", "subjectName": "Database Management Systems", "startTime": "09:00", "endTime": "10:00", "room": "B-204" },
                { "weekday": "Tuesday", "lectureNumber": 2, "subjectId": "CS502", "subjectName": "Operating Systems", "startTime": "10:15", "endTime": "11:15", "room": "B-206" }
              ],
              "holidays": [
                { "title": "Diwali Break", "date": "2026-11-05" }
              ],
              "examinations": [
                { "title": "MSE-2 (DBMS)", "date": "2026-11-23", "startTime": "09:00", "endTime": "11:00", "subjectName": "Database Management Systems" }
              ],
              "assignments": [
                { "title": "ER Diagram Submission", "date": "2026-10-15", "startTime": "23:59", "subjectName": "Database Management Systems" }
              ],
              "academicEvents": [
                { "title": "Department Seminar", "date": "2026-09-18", "startTime": "14:00", "endTime": "16:00" }
              ]
            }
            ```
        """.trimIndent()

        val existingSubjects = listOf(
            SubjectEntity("sub_existing", "sem_5", "CS501", "Database Management Systems", "Dr. Mehta", "B-204", "Block B", "#6FB1EC")
        )
        val existingLectures = listOf(
            TimetableLectureEntity("lec_existing", "sem_5", "sub_existing", 1, 1, 540, 600, "B-204", "Block B", "Dr. Mehta", "")
        )
        val existingEvents = listOf(
            CalendarEventEntity(
                id = "evt_existing",
                title = "Diwali Break",
                category = EventCategory.HOLIDAY.name,
                dateIso = "2026-11-05"
            )
        )

        val previewResult = CollegeImportParser.parseAndValidate(
            rawInput = fencedJson,
            existingSubjects = existingSubjects,
            existingLectures = existingLectures,
            existingEvents = existingEvents
        )

        assertTrue(previewResult.isSuccess)
        val preview = previewResult.getOrThrow()
        assertEquals(2, preview.subjectCount)
        assertEquals(2, preview.lectureCount)
        assertEquals(1, preview.holidayCount)
        assertEquals(1, preview.examCount)
        assertEquals(1, preview.assignmentCount)
        assertEquals(1, preview.academicEventCount)
        assertTrue(preview.warnings.isEmpty())
        assertEquals(3, preview.duplicateWarnings.size)

        val materialized = CollegeImportParser.materialize(
            payload = preview.payload,
            targetSemester = SemesterEntity(
                id = "sem_5",
                name = "Semester 5",
                semesterNumber = 5,
                startDateIso = "2026-08-01",
                endDateIso = "2026-12-20"
            ),
            existingSubjects = existingSubjects,
            existingLectures = existingLectures,
            existingEvents = existingEvents
        )

        // Existing subject, lecture, and holiday are skipped; new ones are created
        assertEquals(1, materialized.subjectsToUpsert.size)
        assertEquals("Operating Systems", materialized.subjectsToUpsert.first().name)
        assertEquals(1, materialized.lecturesToInsert.size)
        assertEquals(2, materialized.lecturesToInsert.first().dayOfWeek)
        assertEquals(3, materialized.eventsToInsert.size)
        assertTrue(materialized.eventsToInsert.any { it.category == EventCategory.COLLEGE_EXAM.name && it.isDeadline })
        assertTrue(materialized.eventsToInsert.any { it.category == EventCategory.ASSIGNMENT.name && it.isDeadline })
    }

    @Test
    fun `parses CSV timetable fallback and reports invalid dates or times`() {
        val csv = """
            Day,Lecture,Subject,Start,End,Room,Teacher
            Monday,1,Data Structures,09:00,10:00,A-101,Dr. Roy
            Funday,2,Bad Entry,25:99,08:00,A-102,Dr. X
        """.trimIndent()

        val result = CollegeImportParser.parseAndValidate(
            rawInput = csv,
            existingSubjects = emptyList(),
            existingLectures = emptyList(),
            existingEvents = emptyList()
        )
        assertTrue(result.isSuccess)
        val preview = result.getOrThrow()
        assertEquals(2, preview.lectureCount)
        assertTrue(preview.warnings.any { it.contains("invalid weekday") })
        assertTrue(preview.warnings.any { it.contains("startTime") })
    }

    @Test
    fun `same named subject in another semester is not reused during import`() {
        val payload = io.github.impostor343.luma.domain.ImportedSemesterPayload(
            subjects = listOf(
                io.github.impostor343.luma.domain.ImportedSubject(id = "CS501", name = "Database Systems")
            ),
            timetable = listOf(
                io.github.impostor343.luma.domain.ImportedLecture(
                    weekday = "Monday",
                    lectureNumber = 1,
                    subjectId = "CS501",
                    subjectName = "Database Systems",
                    startTime = "09:00",
                    endTime = "10:00"
                )
            )
        )
        val otherSemesterSubject = SubjectEntity(
            id = "old_subject",
            semesterId = "semester_4",
            code = "CS401",
            name = "Database Systems"
        )
        val target = io.github.impostor343.luma.data.db.SemesterEntity(
            id = "semester_5",
            name = "Semester 5",
            semesterNumber = 5,
            startDateIso = "2026-08-01",
            endDateIso = "2026-12-20"
        )

        val result = CollegeImportParser.materialize(
            payload = payload,
            targetSemester = target,
            existingSubjects = listOf(otherSemesterSubject),
            existingLectures = emptyList(),
            existingEvents = emptyList()
        )

        assertEquals(1, result.subjectsToUpsert.size)
        assertEquals("semester_5", result.subjectsToUpsert.single().semesterId)
        assertEquals(result.subjectsToUpsert.single().id, result.lecturesToInsert.single().subjectId)
        assertTrue(result.lecturesToInsert.single().subjectId != otherSemesterSubject.id)
    }

    @Test
    fun `duplicate subject names inside one import are reported and merged`() {
        val json = """
            {
              "schemaVersion": 1,
              "subjects": [
                { "id": "A", "name": "Database Systems" },
                { "id": "B", "name": "  database   systems " }
              ]
            }
        """.trimIndent()
        val preview = CollegeImportParser.parseAndValidate(
            rawInput = json,
            existingSubjects = emptyList(),
            existingLectures = emptyList(),
            existingEvents = emptyList()
        ).getOrThrow()

        assertEquals(1, preview.duplicateWarnings.size)
    }

    @Test
    fun `all AI import presets generate valid schemaVersion 1 prompts with contract rules`() {
        AiImportPreset.entries.forEach { preset ->
            val prompt = CollegeImportParser.generateChatGptPrompt("Semester 5", preset)
            assertTrue("Missing schemaVersion for $preset", prompt.contains("\"schemaVersion\": 1"))
            assertTrue("Missing anti-hallucination rule for $preset", prompt.contains("NEVER invent or guess"))
            assertTrue("Missing trailing comma rule for $preset", prompt.contains("no trailing commas"))
            assertTrue("Missing single-place rule for $preset", prompt.contains("ONLY ONE place"))
            assertTrue("Missing holidays key for $preset", prompt.contains("\"holidays\""))
            assertTrue("Missing examinations key for $preset", prompt.contains("\"examinations\""))
            assertTrue("Missing assignments key for $preset", prompt.contains("\"assignments\""))
            assertTrue("Missing academicEvents key for $preset", prompt.contains("\"academicEvents\""))
            assertTrue("Missing items key for $preset", prompt.contains("\"items\""))
        }
        val studyPrompt = CollegeImportParser.generateChatGptPrompt(null, AiImportPreset.STUDY_SCHEDULE)
        assertTrue(studyPrompt.contains("Study"))
        val mediaPrompt = CollegeImportParser.generateChatGptPrompt(null, AiImportPreset.MEDIA_AND_CUSTOM)
        assertTrue(mediaPrompt.contains("Movies") || mediaPrompt.contains("Movie"))
    }

    @Test
    fun `resolveSubCategory maps study revision media and custom aliases cleanly`() {
        assertEquals(
            EventCategory.READING,
            CollegeImportParser.resolveSubCategory(MainCategory.SCHEDULE, "Study", "DSA Practice", null)
        )
        assertEquals(
            EventCategory.READING,
            CollegeImportParser.resolveSubCategory(MainCategory.SCHEDULE, "Revision", "Math Ch 4", null)
        )
        assertEquals(
            EventCategory.READING,
            CollegeImportParser.resolveSubCategory(MainCategory.SCHEDULE, "Exam Prep", "DBMS Mock", null)
        )
        assertEquals(
            EventCategory.BOOK,
            CollegeImportParser.resolveSubCategory(MainCategory.SCHEDULE, "Books", "Clean Code", null)
        )
        assertEquals(
            EventCategory.MOVIE,
            CollegeImportParser.resolveSubCategory(MainCategory.SCHEDULE, "Movies", "Interstellar", null)
        )
        assertEquals(
            EventCategory.SERIES,
            CollegeImportParser.resolveSubCategory(MainCategory.SCHEDULE, "Series", "Dark", null)
        )
        assertEquals(
            EventCategory.BYTEWISE,
            CollegeImportParser.resolveSubCategory(MainCategory.SCHEDULE, "Bytewise", "Daily Session", null)
        )
    }

    @Test
    fun `academic item category override changes materialized category and flags`() {
        val payload = ImportedSemesterPayload(
            examinations = listOf(
                ImportedAcademicItem(
                    title = "Group Revision Session",
                    date = "2026-09-10",
                    startTime = "18:00",
                    endTime = "20:00",
                    category = EventCategory.READING.name
                )
            ),
            academicEvents = listOf(
                ImportedAcademicItem(
                    title = "Final Submission",
                    date = "2026-09-12",
                    category = EventCategory.DEADLINE.name
                )
            )
        )
        val target = SemesterEntity(
            id = "semester_5",
            name = "Semester 5",
            semesterNumber = 5,
            startDateIso = "2026-08-01",
            endDateIso = "2026-12-20"
        )
        val result = CollegeImportParser.materialize(payload, target, emptyList(), emptyList(), emptyList())
        val revisionEvt = result.eventsToInsert.first { it.title == "Group Revision Session" }
        assertEquals(EventCategory.READING.name, revisionEvt.category)
        assertFalse(revisionEvt.isDeadline)
        assertTrue(revisionEvt.isRoutine)

        val deadlineEvt = result.eventsToInsert.first { it.title == "Final Submission" }
        assertEquals(EventCategory.DEADLINE.name, deadlineEvt.category)
        assertTrue(deadlineEvt.isDeadline)
        assertFalse(deadlineEvt.isRoutine)
    }

    @Test
    fun `changeCategoryForSection and changeCategoryForAllEvents update categories across payload`() {
        val payload = ImportedSemesterPayload(
            holidays = listOf(ImportedAcademicItem(title = "Day 1", date = "2026-09-01")),
            assignments = listOf(ImportedAcademicItem(title = "Lab 1", date = "2026-09-02")),
            items = listOf(
                ImportedItem(
                    name = "Evening Read",
                    category = "Schedule",
                    subCategory = "Study",
                    date = "2026-09-03",
                    startTime = "19:00",
                    endTime = "20:00"
                )
            )
        )

        val sectionUpdated = CollegeImportParser.changeCategoryForSection(
            payload,
            AiImportSectionKey.ASSIGNMENTS,
            EventCategory.PROJECT
        )
        assertEquals(EventCategory.PROJECT.name, sectionUpdated.assignments.single().category)
        assertNull(sectionUpdated.holidays.single().category)

        val allUpdated = CollegeImportParser.changeCategoryForAllEvents(sectionUpdated, EventCategory.BYTEWISE)
        assertEquals(EventCategory.BYTEWISE.name, allUpdated.holidays.single().category)
        assertEquals(EventCategory.BYTEWISE.name, allUpdated.assignments.single().category)
        assertEquals("Schedule", allUpdated.items.single().category)
        assertEquals("Bytewise", allUpdated.items.single().subCategory)
    }

    @Test
    fun `changeCategoryForSelected converts lectures and teaching days into custom items`() {
        val payload = ImportedSemesterPayload(
            timetable = listOf(
                ImportedLecture(
                    weekday = "Monday",
                    lectureNumber = 1,
                    subjectName = "Algorithms",
                    startTime = "09:00",
                    endTime = "10:00",
                    room = "204"
                )
            ),
            regularTeachingDays = listOf(
                ImportedDayLabel(date = "2026-09-04", type = "REGULAR_TEACHING", title = "Self Study Day")
            )
        )

        val converted = CollegeImportParser.changeCategoryForSelected(
            payload = payload,
            selected = setOf(
                ImportEntryRef(AiImportSectionKey.LECTURES, 0),
                ImportEntryRef(AiImportSectionKey.TEACHING_DAYS, 0)
            ),
            targetCategory = EventCategory.READING
        )

        assertTrue(converted.timetable.isEmpty())
        assertTrue(converted.regularTeachingDays.isEmpty())
        assertEquals(2, converted.items.size)
        assertTrue(converted.items.all { it.category == "Schedule" && it.subCategory == "Study" })
        assertTrue(converted.items.any { it.name == "Algorithms" && it.weekdays == listOf("Monday") && it.location == "204" })
        assertTrue(converted.items.any { it.name == "Self Study Day" && it.date == "2026-09-04" })
    }

    @Test
    fun `deleteSelected removes only chosen entries across multiple sections`() {
        val payload = ImportedSemesterPayload(
            holidays = listOf(
                ImportedAcademicItem(title = "Keep Holiday", date = "2026-09-01"),
                ImportedAcademicItem(title = "Remove Holiday", date = "2026-09-02")
            ),
            assignments = listOf(
                ImportedAcademicItem(title = "Remove Lab", date = "2026-09-03"),
                ImportedAcademicItem(title = "Keep Lab", date = "2026-09-04")
            ),
            items = listOf(
                ImportedItem(name = "Remove Item", category = "Schedule", subCategory = "Study", date = "2026-09-05")
            )
        )

        val trimmed = CollegeImportParser.deleteSelected(
            payload,
            setOf(
                ImportEntryRef(AiImportSectionKey.HOLIDAYS, 1),
                ImportEntryRef(AiImportSectionKey.ASSIGNMENTS, 0),
                ImportEntryRef(AiImportSectionKey.ITEMS, 0)
            )
        )

        assertEquals(listOf("Keep Holiday"), trimmed.holidays.map { it.title })
        assertEquals(listOf("Keep Lab"), trimmed.assignments.map { it.title })
        assertTrue(trimmed.items.isEmpty())
    }

    @Test
    fun `updateSelected applies date shift times location subject notes and category together`() {
        val payload = ImportedSemesterPayload(
            assignments = listOf(
                ImportedAcademicItem(title = "Task A", date = "2026-09-10", startTime = "10:00", endTime = "11:00"),
                ImportedAcademicItem(title = "Task B", date = "2026-09-10", startTime = "10:00", endTime = "11:00")
            ),
            items = listOf(
                ImportedItem(name = "Session 1", category = "Schedule", subCategory = "Study", weekdays = listOf("Tuesday"))
            )
        )

        val shifted = CollegeImportParser.updateSelected(
            payload = payload,
            selected = setOf(ImportEntryRef(AiImportSectionKey.ASSIGNMENTS, 0)),
            newCategory = EventCategory.READING,
            shiftDays = 3,
            newStartTime = "18:00",
            newEndTime = "19:30",
            newLocation = "Library",
            newSubjectName = "DBMS",
            newNotes = "Bring notebook"
        )

        val a = shifted.assignments[0]
        assertEquals("2026-09-13", a.date)
        assertEquals("18:00", a.startTime)
        assertEquals("19:30", a.endTime)
        assertEquals("Library", a.location)
        assertEquals("DBMS", a.subjectName)
        assertEquals("Bring notebook", a.notes)
        assertEquals(EventCategory.READING.name, a.category)

        val b = shifted.assignments[1]
        assertEquals("2026-09-10", b.date)
        assertNull(b.category)

        val exactDated = CollegeImportParser.updateSelected(
            payload = shifted,
            selected = setOf(ImportEntryRef(AiImportSectionKey.ITEMS, 0)),
            newDateIso = "2026-09-20"
        )
        assertEquals("2026-09-20", exactDated.items.single().date)
        assertNull(exactDated.items.single().weekdays)
    }

}

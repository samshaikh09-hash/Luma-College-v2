package io.github.impostor343.luma.domain

import io.github.impostor343.luma.data.db.CalendarEventEntity
import io.github.impostor343.luma.data.db.SemesterEntity
import io.github.impostor343.luma.data.db.SubjectEntity
import io.github.impostor343.luma.data.db.TimetableLectureEntity
import io.github.impostor343.luma.data.model.EventCategory
import io.github.impostor343.luma.data.model.MainCategory
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.util.UUID

@Serializable
data class ImportedSemesterPayload(
    val schemaVersion: Int = 1,
    val source: String? = null,
    val semester: ImportedSemesterMeta? = null,
    val subjects: List<ImportedSubject> = emptyList(),
    val timetable: List<ImportedLecture> = emptyList(),
    val holidays: List<ImportedAcademicItem> = emptyList(),
    val examinations: List<ImportedAcademicItem> = emptyList(),
    val assignments: List<ImportedAcademicItem> = emptyList(),
    val academicEvents: List<ImportedAcademicItem> = emptyList(),
    val regularTeachingDays: List<ImportedDayLabel> = emptyList(),
    /** Anything with a main category (Event, Routine, Task, Reminder), sub-category, time and location. */
    val items: List<ImportedItem> = emptyList()
)

@Serializable
data class ImportedItem(
    val name: String? = null,
    val category: String? = null, // Event, Routine, Task or Reminder
    val subCategory: String? = null, // e.g. Working day, Lectures, Assignments, College
    val date: String? = null, // YYYY-MM-DD for a one-off item
    val weekdays: List<String>? = null, // e.g. ["Monday", "Wednesday"] for a repeating item
    val startTime: String? = null, // h:mm AM/PM
    val endTime: String? = null, // h:mm AM/PM, Routine and Task only
    val location: String? = null,
    val subjectName: String? = null,
    val notes: String? = null
)

@Serializable
data class ImportedSemesterMeta(
    val name: String? = null,
    val semesterNumber: Int? = null,
    val startDate: String? = null,
    val endDate: String? = null,
    val attendanceThresholdPercent: Int? = null
)

@Serializable
data class ImportedSubject(
    val id: String? = null,
    val code: String? = null,
    val name: String? = null,
    val teacher: String? = null,
    val room: String? = null,
    val building: String? = null
)

@Serializable
data class ImportedLecture(
    val weekday: String? = null, // Monday..Sunday or 1..7
    val lectureNumber: Int? = null,
    val subjectId: String? = null,
    val subjectName: String? = null,
    val startTime: String? = null, // h:mm AM/PM
    val endTime: String? = null, // h:mm AM/PM
    val room: String? = null,
    val building: String? = null,
    val teacher: String? = null,
    val notes: String? = null
)

@Serializable
data class ImportedAcademicItem(
    val title: String? = null,
    val date: String? = null, // YYYY-MM-DD
    val startTime: String? = null, // h:mm AM/PM or null
    val endTime: String? = null,
    val location: String? = null,
    val subjectName: String? = null,
    val notes: String? = null,
    /** Optional explicit EventCategory override (e.g. "READING", "PROJECT", "PERSONAL_TASK"). */
    val category: String? = null
)

/**
 * Prompt presets so users can import not just college lectures, but study schedules,
 * daily routines, tasks, projects, media plans, or literally anything at all.
 */
enum class AiImportPreset(
    val label: String,
    val subtitle: String
) {
    EVERYTHING("Everything", "College + study schedule + routines + tasks + media"),
    COLLEGE("College", "Semesters, timetable lectures, exams, assignments, holidays"),
    STUDY_SCHEDULE("Study Schedule", "Study blocks, revision plans, mock tests, reading"),
    DAILY_ROUTINE("Routine & Tasks", "Habits, gym, chores, projects, deadlines, reminders"),
    MEDIA_AND_CUSTOM("Media & Anything", "Movies, series, books, Bytewise, custom plans")
}

/** Identifies a single entry inside an [ImportedSemesterPayload] for multi-select bulk actions. */
data class ImportEntryRef(
    val sectionKey: String,
    val index: Int
)

@Serializable
data class ImportedDayLabel(
    val date: String? = null,
    val type: String? = null, // REGULAR_TEACHING or HOLIDAY
    val title: String? = null,
    val notes: String? = null
)

data class ImportDuplicateReport(
    val subjectDupIndices: Set<Int> = emptySet(),
    val lectureDupIndices: Set<Int> = emptySet(),
    val holidayDupIndices: Set<Int> = emptySet(),
    val examDupIndices: Set<Int> = emptySet(),
    val assignmentDupIndices: Set<Int> = emptySet(),
    val academicEventDupIndices: Set<Int> = emptySet(),
    val teachingDayDupIndices: Set<Int> = emptySet(),
    val itemDupIndices: Set<Int> = emptySet()
) {
    val totalDuplicateCount: Int
        get() = subjectDupIndices.size + lectureDupIndices.size + holidayDupIndices.size +
            examDupIndices.size + assignmentDupIndices.size + academicEventDupIndices.size +
            teachingDayDupIndices.size + itemDupIndices.size
}

data class ImportValidationPreview(
    val payload: ImportedSemesterPayload,
    val semesterCount: Int,
    val subjectCount: Int,
    val lectureCount: Int,
    val holidayCount: Int,
    val examCount: Int,
    val assignmentCount: Int,
    val academicEventCount: Int,
    val warnings: List<String>,
    val duplicateWarnings: List<String>,
    val isValidToImport: Boolean,
    val duplicateReport: ImportDuplicateReport = ImportDuplicateReport()
)

object CollegeImportParser {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private val nullLikeLiterals = setOf("null", "none", "n/a", "na", "tbd", "unknown", "-", "—")

    private fun cleanText(raw: String?): String? {
        val t = raw?.trim() ?: return null
        if (t.isBlank() || t.lowercase() in nullLikeLiterals) return null
        return t
    }

    fun generateChatGptPrompt(
        targetSemesterName: String?,
        preset: AiImportPreset = AiImportPreset.EVERYTHING
    ): String {
        val semHint = if (targetSemesterName.isNullOrBlank()) {
            "the semester/schedule shown in my attached files or notes"
        } else {
            "Semester \"$targetSemesterName\""
        }
        val presetFocus = when (preset) {
            AiImportPreset.EVERYTHING ->
                "Extract EVERYTHING I provide for $semHint — college timetables, exams, assignments, holidays, study schedules, revision plans, daily routines, tasks, projects, deadlines, reminders, books, movies, series, or any custom plan."
            AiImportPreset.COLLEGE ->
                "Extract all college timetable lectures, subjects, holidays, regular teaching days, examinations, assignments, and academic events for $semHint."
            AiImportPreset.STUDY_SCHEDULE ->
                "Extract my study schedule, revision blocks, exam prep sessions, mock tests, reading sessions, and chapter milestones for $semHint. Put study blocks in \"items\" with category \"Schedule\" and subCategory \"Study\" (or \"Books\" for reading books). Leave unused arrays empty []."
            AiImportPreset.DAILY_ROUTINE ->
                "Extract my daily routines, habits, workouts, chores, personal schedules, projects, deadlines, and reminders. Put recurring blocks in \"items\" with \"weekdays\" and one-off plans with \"date\". Leave unused arrays empty []."
            AiImportPreset.MEDIA_AND_CUSTOM ->
                "Extract my movies, series, books, Bytewise sessions, watch plans, or any custom schedule/list into \"items\" using exact matching subCategory values (\"Movies\", \"Series\", \"Books\", \"Bytewise\", \"Study\", \"Personal\", or \"Custom\"). Leave unused arrays empty []."
        }
        val itemsExamples = when (preset) {
            AiImportPreset.STUDY_SCHEDULE -> """
    { "name": "DBMS Chapter 1–2 Revision", "category": "Schedule", "subCategory": "Study", "date": "2026-08-10", "weekdays": null, "startTime": "6:00 PM", "endTime": "8:00 PM", "location": "Desk", "subjectName": "Database Management Systems", "notes": "Focus on normalization" },
    { "name": "Daily Morning Revision", "category": "Schedule", "subCategory": "Study", "date": null, "weekdays": ["Monday", "Tuesday", "Wednesday", "Thursday", "Friday"], "startTime": "6:30 AM", "endTime": "7:30 AM", "location": null, "subjectName": null, "notes": null },
    { "name": "Full Mock Test", "category": "Task", "subCategory": "Deadlines", "date": "2026-08-20", "weekdays": null, "startTime": "10:00 AM", "endTime": "12:00 PM", "location": null, "subjectName": null, "notes": null }"""
            AiImportPreset.DAILY_ROUTINE -> """
    { "name": "Morning Workout", "category": "Schedule", "subCategory": "Personal", "date": null, "weekdays": ["Monday", "Wednesday", "Friday"], "startTime": "7:00 AM", "endTime": "8:00 AM", "location": "Gym", "subjectName": null, "notes": null },
    { "name": "Capstone Project Sprint", "category": "Task", "subCategory": "Projects", "date": "2026-08-14", "weekdays": null, "startTime": "2:00 PM", "endTime": "4:00 PM", "location": null, "subjectName": null, "notes": null },
    { "name": "Pay Electricity Bill", "category": "Reminder", "subCategory": "Personal", "date": "2026-08-05", "weekdays": null, "startTime": "10:00 AM", "endTime": null, "location": null, "subjectName": null, "notes": null }"""
            AiImportPreset.MEDIA_AND_CUSTOM -> """
    { "name": "Interstellar", "category": "Schedule", "subCategory": "Movies", "date": "2026-08-15", "weekdays": null, "startTime": "8:30 PM", "endTime": "11:30 PM", "location": null, "subjectName": null, "notes": null },
    { "name": "Severance S02E01", "category": "Schedule", "subCategory": "Series", "date": "2026-08-16", "weekdays": null, "startTime": "9:00 PM", "endTime": "10:00 PM", "location": null, "subjectName": null, "notes": null },
    { "name": "Atomic Habits Ch. 3", "category": "Schedule", "subCategory": "Books", "date": null, "weekdays": ["Saturday", "Sunday"], "startTime": "10:00 AM", "endTime": "11:00 AM", "location": null, "subjectName": null, "notes": null }"""
            else -> """
    { "name": "Evening Study & Revision", "category": "Schedule", "subCategory": "Study", "date": null, "weekdays": ["Monday", "Wednesday", "Friday"], "startTime": "7:00 PM", "endTime": "8:30 PM", "location": null, "subjectName": null, "notes": null },
    { "name": "Capstone Project Review", "category": "Task", "subCategory": "Projects", "date": "2026-11-10", "weekdays": null, "startTime": "2:00 PM", "endTime": "3:00 PM", "location": "Lab 2", "subjectName": null, "notes": null },
    { "name": "Fee Payment Reminder", "category": "Reminder", "subCategory": "College", "date": "2026-09-05", "weekdays": null, "startTime": "10:00 AM", "endTime": null, "location": null, "subjectName": null, "notes": null }"""
        }
        return """
You are extracting structured schedule, study plan, routine, task, and college data for the offline Android app Luma (schemaVersion: 1).
$presetFocus

STRICT RULES:
1. Preserve the original information accurately.
2. NEVER invent or guess missing lecture times, rooms, teachers, dates, or subject names.
3. For any unknown or missing field, use JSON null (never write the string "null", "N/A", or placeholder text).
4. Use full, unabbreviated subject names wherever available. List every subject once in "subjects" with a stable "id" (leave "subjects": [] if not college-related).
5. Put each entry in ONLY ONE place — never duplicate the same class, study block, holiday, exam, or assignment across multiple arrays:
   - Weekly recurring college classes -> "timetable" ONLY (do NOT repeat them in "items", so attendance tracking links them cleanly).
   - College holidays -> "holidays" ONLY.
   - Regular teaching / working days -> "regularTeachingDays" ONLY.
   - Exams and tests -> "examinations" ONLY.
   - Assignments and submissions -> "assignments" ONLY.
   - Seminars, workshops, orientations, other college events -> "academicEvents" ONLY.
   - Study schedules, revision plans, reading, books, movies, series, Bytewise, personal routines, workouts, projects, standalone deadlines, reminders, or anything else -> "items" ONLY.
6. Allowed category and subCategory values inside "items" (use these spellings exactly):
   - Event: Working day, Holiday (date only; startTime and endTime must be null).
   - Schedule (or Routine): Study, Lectures, Exams, Personal, Movies, Series, Books, Bytewise, Custom (startTime and endTime).
   - Task: Assignments, Projects, Deadlines (startTime; endTime optional if single deadline moment, otherwise after startTime).
   - Reminder: College, Personal (startTime only; endTime must be null).
   Use "weekdays" (e.g. ["Monday", "Wednesday"]) for repeating items in "items", and "date" ("YYYY-MM-DD") for one-off items.
   You may also add an optional "category" field (e.g. "READING", "PERSONAL_TASK", "PROJECT", "DEADLINE", "CUSTOM", "MOVIE", "SERIES", "BOOK", "BYTEWISE") on items in "holidays", "examinations", "assignments", or "academicEvents" to override the default category.
7. Dates must be "YYYY-MM-DD". Every time must include AM or PM, like "9:00 AM" or "1:30 PM" (convert 24-hour times to AM/PM). endTime must always be after startTime.
8. Output ONLY a single valid JSON object (no Markdown code fences, no trailing commas, no commentary before or after). Keep unused arrays empty as []. Treat all values below as schema examples only and do not include them unless present in my documents/request:

{
  "schemaVersion": 1,
  "source": "luma-universal-ai-import",
  "semester": null,
  "subjects": [],
  "timetable": [],
  "holidays": [],
  "regularTeachingDays": [],
  "examinations": [],
  "assignments": [],
  "academicEvents": [],
  "items": [$itemsExamples
  ]
}
        """.trimIndent()
    }

    private fun sanitizeJsonText(raw: String): String {
        return raw
            .replace("\uFEFF", "")
            .replace(Regex(",\\s*([}\\]])"), "$1")
            .trim()
    }

    private fun extractJsonCandidate(raw: String): String? {
        val fenced = stripCodeFences(raw).trim()
        if (fenced.startsWith("{")) return fenced
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start >= 0 && end > start) {
            val slice = raw.substring(start, end + 1).trim()
            if (slice.contains("\"") || slice.contains(":")) return slice
        }
        return null
    }

    private fun decodePayload(candidate: String): Result<ImportedSemesterPayload> {
        val sanitized = sanitizeJsonText(candidate)
        val firstTry = runCatching { json.decodeFromString<ImportedSemesterPayload>(sanitized) }
        if (firstTry.isSuccess) return firstTry
        // Retry if an AI or Notes app inserted smart curly quotes.
        val normalizedQuotes = sanitized
            .replace('\u201C', '"')
            .replace('\u201D', '"')
            .replace('\u2018', '\'')
            .replace('\u2019', '\'')
        if (normalizedQuotes != sanitized) {
            val retry = runCatching { json.decodeFromString<ImportedSemesterPayload>(normalizedQuotes) }
            if (retry.isSuccess) return retry
        }
        return firstTry
    }

    fun parseAndValidate(
        rawInput: String,
        existingSubjects: List<SubjectEntity>,
        existingLectures: List<TimetableLectureEntity>,
        existingEvents: List<CalendarEventEntity>
    ): Result<ImportValidationPreview> {
        val cleaned = stripCodeFences(rawInput).trim()
        if (cleaned.isBlank()) {
            return Result.failure(IllegalArgumentException("Paste JSON, CSV, or table text first."))
        }

        val jsonCandidate = extractJsonCandidate(rawInput)
        val payload: ImportedSemesterPayload = if (jsonCandidate != null) {
            decodePayload(jsonCandidate).getOrElse { ex ->
                return Result.failure(
                    IllegalArgumentException(
                        "Invalid JSON structure: ${ex.message ?: "Check for missing quotes or brackets and ask the AI to return only valid JSON."}"
                    )
                )
            }
        } else {
            parseCsvOrTable(cleaned)
        }

        val preview = validatePayload(
            payload = payload,
            existingSubjects = existingSubjects,
            existingLectures = existingLectures,
            existingEvents = existingEvents
        )
        val totalItems = payload.subjects.size + payload.timetable.size + payload.holidays.size +
            payload.examinations.size + payload.assignments.size + payload.academicEvents.size +
            payload.regularTeachingDays.size + payload.items.size
        if (totalItems == 0) {
            return Result.failure(IllegalArgumentException("No subjects, lectures, holidays, exams, or assignments detected in input."))
        }
        return Result.success(preview)
    }

    /**
     * Re-computes live counts, warnings, and exact per-section duplicate indices for an edited payload.
     */
    fun validatePayload(
        payload: ImportedSemesterPayload,
        existingSubjects: List<SubjectEntity>,
        existingLectures: List<TimetableLectureEntity>,
        existingEvents: List<CalendarEventEntity>
    ): ImportValidationPreview {
        val warnings = mutableListOf<String>()
        val duplicates = mutableListOf<String>()

        val subjectDupIdx = mutableSetOf<Int>()
        val lectureDupIdx = mutableSetOf<Int>()
        val holidayDupIdx = mutableSetOf<Int>()
        val examDupIdx = mutableSetOf<Int>()
        val assignmentDupIdx = mutableSetOf<Int>()
        val academicEventDupIdx = mutableSetOf<Int>()
        val teachingDayDupIdx = mutableSetOf<Int>()
        val itemDupIdx = mutableSetOf<Int>()

        if (payload.schemaVersion != 1) {
            warnings.add("Unexpected schemaVersion ${payload.schemaVersion}; expected 1.")
        }

        payload.semester?.let { sem ->
            val startClean = cleanText(sem.startDate)
            val endClean = cleanText(sem.endDate)
            val startDate = startClean?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            val endDate = endClean?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            if (startClean != null && startDate == null) {
                warnings.add("Semester startDate '${sem.startDate}' is not valid YYYY-MM-DD.")
            }
            if (endClean != null && endDate == null) {
                warnings.add("Semester endDate '${sem.endDate}' is not valid YYYY-MM-DD.")
            }
            if (startDate != null && endDate != null && endDate.isBefore(startDate)) {
                warnings.add("Semester endDate '$endClean' is before startDate '$startClean'.")
            }
        }

        val existingSubjectNames = existingSubjects.map {
            it.name.trim().replace(Regex("\\s+"), " ").lowercase()
        }.toMutableSet()
        val existingSubjectCodes = existingSubjects.mapNotNull {
            it.code.trim().takeIf { code -> code.isNotBlank() }?.lowercase()
        }.toMutableSet()
        payload.subjects.forEachIndexed { i, sub ->
            val subName = cleanText(sub.name)
            if (subName == null) {
                warnings.add("Subject #${i + 1} is missing a name.")
            } else {
                val nameKey = subName.replace(Regex("\\s+"), " ").lowercase()
                val codeKey = cleanText(sub.code)?.lowercase()
                val duplicate = !existingSubjectNames.add(nameKey) ||
                    (codeKey != null && !existingSubjectCodes.add(codeKey))
                if (duplicate) {
                    codeKey?.let { existingSubjectCodes.add(it) }
                    subjectDupIdx.add(i)
                    duplicates.add("Subject '$subName' is repeated or already exists in this semester (will merge).")
                }
            }
        }

        val existingLectureSlotKeys = existingLectures.map {
            "${it.dayOfWeek}|${it.lectureNumber}|${it.startTimeMinutes}"
        }.toMutableSet()
        val seenLectureSubjectKeys = mutableSetOf<String>()

        payload.timetable.forEachIndexed { i, lec ->
            val dow = parseWeekday(lec.weekday)
            if (dow == null) {
                warnings.add("Lecture #${i + 1} has invalid weekday '${lec.weekday}'.")
            }
            val subName = cleanText(lec.subjectName)
            val subId = cleanText(lec.subjectId)
            if (subName == null && subId == null) {
                warnings.add("Lecture #${i + 1} is missing subject name/id.")
            }
            val startMin = parseTimeMinutes(lec.startTime)
            val endMin = parseTimeMinutes(lec.endTime)
            if (startMin == null) {
                warnings.add("Lecture #${i + 1} ('${subName ?: "?"}') has a missing or unclear startTime (write it with AM or PM, like 9:00 AM) '${lec.startTime}'.")
            }
            if (endMin == null) {
                warnings.add("Lecture #${i + 1} ('${subName ?: "?"}') has a missing or unclear endTime (write it with AM or PM, like 11:00 AM) '${lec.endTime}'.")
            } else if (startMin != null && endMin <= startMin) {
                warnings.add("Lecture #${i + 1} endTime '${lec.endTime}' must be after startTime '${lec.startTime}'.")
            }
            if (dow != null && startMin != null) {
                val slotKey = "$dow|${lec.lectureNumber ?: (i + 1)}|$startMin"
                val subjectTag = (subId ?: subName ?: "").lowercase()
                val subjectSlotKey = "$dow|$subjectTag|$startMin"
                val isSlotDup = !existingLectureSlotKeys.add(slotKey)
                val isSubjDup = subjectTag.isNotBlank() && !seenLectureSubjectKeys.add(subjectSlotKey)
                if (isSlotDup || isSubjDup) {
                    lectureDupIdx.add(i)
                    duplicates.add("Lecture '${subName ?: subId}' on ${lec.weekday} at ${lec.startTime} already exists or is repeated (will skip duplicate).")
                }
            }
        }

        val existingEventKeys = existingEvents.map { "${it.dateIso}|${it.title.trim().lowercase()}" }.toMutableSet()
        fun checkItems(label: String, list: List<ImportedAcademicItem>, dupTarget: MutableSet<Int>) {
            list.forEachIndexed { i, item ->
                val title = cleanText(item.title)
                val date = cleanText(item.date)
                if (title == null) {
                    warnings.add("$label #${i + 1} is missing a title.")
                }
                if (date == null || !isValidIsoDate(date)) {
                    warnings.add("$label '${title ?: "#${i + 1}"}' has invalid date '${item.date}'.")
                } else if (title != null) {
                    val key = "$date|${title.lowercase()}"
                    if (!existingEventKeys.add(key)) {
                        dupTarget.add(i)
                        duplicates.add("$label '$title' on $date already exists or is repeated (will skip duplicate).")
                    }
                }
                val startClean = cleanText(item.startTime)
                val endClean = cleanText(item.endTime)
                val startMin = parseTimeMinutes(startClean)
                val endMin = parseTimeMinutes(endClean)
                if (startClean != null && startMin == null) {
                    warnings.add("$label '${title ?: "#${i + 1}"}' has an unclear startTime '${item.startTime}' (write it with AM or PM, like 9:00 AM).")
                }
                if (endClean != null && endMin == null) {
                    warnings.add("$label '${title ?: "#${i + 1}"}' has an unclear endTime '${item.endTime}' (write it with AM or PM, like 11:00 AM).")
                } else if (startMin != null && endMin != null && endMin <= startMin) {
                    warnings.add("$label '${title ?: "#${i + 1}"}' endTime '${item.endTime}' must be after startTime '${item.startTime}'.")
                }
            }
        }

        checkItems("Holiday", payload.holidays, holidayDupIdx)
        checkItems("Examination", payload.examinations, examDupIdx)
        checkItems("Assignment", payload.assignments, assignmentDupIdx)
        checkItems("Academic Event", payload.academicEvents, academicEventDupIdx)

        var extraHolidays = 0
        var extraExams = 0
        var extraAssignments = 0
        var extraEvents = 0

        payload.regularTeachingDays.forEachIndexed { i, day ->
            val date = cleanText(day.date)
            val isHoliday = day.type?.trim()?.equals("HOLIDAY", ignoreCase = true) == true
            val title = cleanText(day.title) ?: if (isHoliday) "Holiday" else "Regular teaching"
            if (date == null || !isValidIsoDate(date)) {
                warnings.add("Calendar day #${i + 1} ('$title') has invalid date '${day.date}'.")
            } else {
                val key = "$date|${title.lowercase()}"
                if (!existingEventKeys.add(key)) {
                    teachingDayDupIdx.add(i)
                    duplicates.add("Calendar day '$title' on $date already exists or is repeated (will skip duplicate).")
                }
            }
            if (isHoliday) extraHolidays++ else extraEvents++
        }

        val seenRepeatingItemKeys = mutableSetOf<String>()
        payload.items.forEachIndexed { i, item ->
            val label = cleanText(item.name) ?: "#${i + 1}"
            if (cleanText(item.name) == null) warnings.add("Item #${i + 1} is missing a name.")
            val main = resolveMainCategory(item.category)
            if (main == null) {
                warnings.add("Item '$label' has unknown category '${item.category}' (use Event, Schedule/Routine, Task or Reminder); it will be skipped.")
            }
            val itemDate = cleanText(item.date)
            val validWeekdays = item.weekdays.orEmpty().mapNotNull { parseWeekday(it) }
            if (itemDate == null && item.weekdays.isNullOrEmpty()) {
                warnings.add("Item '$label' needs a date or weekdays; it will be skipped.")
            } else {
                if (itemDate != null && !isValidIsoDate(itemDate)) {
                    warnings.add("Item '$label' has invalid date '${item.date}'.")
                } else if (itemDate != null && cleanText(item.name) != null) {
                    val key = "$itemDate|${label.lowercase()}"
                    if (!existingEventKeys.add(key)) {
                        itemDupIdx.add(i)
                        duplicates.add("Item '$label' on $itemDate already exists or is repeated (will skip duplicate).")
                    }
                }
                if (!item.weekdays.isNullOrEmpty() && validWeekdays.isEmpty()) {
                    warnings.add("Item '$label' has invalid weekdays ${item.weekdays}.")
                } else if (itemDate == null && validWeekdays.isNotEmpty() && cleanText(item.name) != null) {
                    val repKey = "${label.lowercase()}|${validWeekdays.sorted().joinToString(",")}|${cleanText(item.startTime).orEmpty().lowercase()}"
                    if (!seenRepeatingItemKeys.add(repKey)) {
                        itemDupIdx.add(i)
                        duplicates.add("Repeating item '$label' is repeated in this import.")
                    }
                }
            }
            if (main != null && main != MainCategory.EVENT) {
                val startClean = cleanText(item.startTime)
                val endClean = cleanText(item.endTime)
                val startMin = parseTimeMinutes(startClean)
                val endMin = parseTimeMinutes(endClean)
                if (startClean != null && startMin == null) {
                    warnings.add("Item '$label' has an unclear startTime '${item.startTime}' (write it with AM or PM, like 9:00 AM).")
                }
                if (endClean != null && endMin == null) {
                    warnings.add("Item '$label' has an unclear endTime '${item.endTime}' (write it with AM or PM, like 11:00 AM).")
                } else if (startMin != null && endMin != null && endMin <= startMin) {
                    warnings.add("Item '$label' endTime '${item.endTime}' must be after startTime '${item.startTime}'.")
                }
            }
            if (main != null) {
                when (resolveSubCategory(main, item.subCategory, label, item.subjectName)) {
                    EventCategory.HOLIDAY -> extraHolidays++
                    EventCategory.COLLEGE_EXAM -> extraExams++
                    EventCategory.ASSIGNMENT, EventCategory.DEADLINE, EventCategory.PROJECT -> extraAssignments++
                    else -> extraEvents++
                }
            }
        }

        val totalItems = payload.subjects.size + payload.timetable.size + payload.holidays.size +
            payload.examinations.size + payload.assignments.size + payload.academicEvents.size +
            payload.regularTeachingDays.size + payload.items.size
        val semCount = if (payload.semester != null) 1 else 0
        return ImportValidationPreview(
            payload = payload,
            semesterCount = semCount,
            subjectCount = payload.subjects.size,
            lectureCount = payload.timetable.size,
            holidayCount = payload.holidays.size + extraHolidays,
            examCount = payload.examinations.size + extraExams,
            assignmentCount = payload.assignments.size + extraAssignments,
            academicEventCount = payload.academicEvents.size + extraEvents,
            warnings = warnings,
            duplicateWarnings = duplicates,
            isValidToImport = totalItems > 0,
            duplicateReport = ImportDuplicateReport(
                subjectDupIndices = subjectDupIdx,
                lectureDupIndices = lectureDupIdx,
                holidayDupIndices = holidayDupIdx,
                examDupIndices = examDupIdx,
                assignmentDupIndices = assignmentDupIdx,
                academicEventDupIndices = academicEventDupIdx,
                teachingDayDupIndices = teachingDayDupIdx,
                itemDupIndices = itemDupIdx
            )
        )
    }

    /** Removes every flagged duplicate item across all sections at once. */
    fun removeDuplicates(
        payload: ImportedSemesterPayload,
        report: ImportDuplicateReport
    ): ImportedSemesterPayload = payload.copy(
        subjects = payload.subjects.filterIndexed { i, _ -> i !in report.subjectDupIndices },
        timetable = payload.timetable.filterIndexed { i, _ -> i !in report.lectureDupIndices },
        holidays = payload.holidays.filterIndexed { i, _ -> i !in report.holidayDupIndices },
        examinations = payload.examinations.filterIndexed { i, _ -> i !in report.examDupIndices },
        assignments = payload.assignments.filterIndexed { i, _ -> i !in report.assignmentDupIndices },
        academicEvents = payload.academicEvents.filterIndexed { i, _ -> i !in report.academicEventDupIndices },
        regularTeachingDays = payload.regularTeachingDays.filterIndexed { i, _ -> i !in report.teachingDayDupIndices },
        items = payload.items.filterIndexed { i, _ -> i !in report.itemDupIndices }
    )

    /** Removes flagged duplicates from a single section only. */
    fun removeSectionDuplicates(
        payload: ImportedSemesterPayload,
        report: ImportDuplicateReport,
        sectionKey: String
    ): ImportedSemesterPayload = when (sectionKey) {
        AiImportSectionKey.SUBJECTS -> payload.copy(subjects = payload.subjects.filterIndexed { i, _ -> i !in report.subjectDupIndices })
        AiImportSectionKey.LECTURES -> payload.copy(timetable = payload.timetable.filterIndexed { i, _ -> i !in report.lectureDupIndices })
        AiImportSectionKey.HOLIDAYS -> payload.copy(holidays = payload.holidays.filterIndexed { i, _ -> i !in report.holidayDupIndices })
        AiImportSectionKey.EXAMS -> payload.copy(examinations = payload.examinations.filterIndexed { i, _ -> i !in report.examDupIndices })
        AiImportSectionKey.ASSIGNMENTS -> payload.copy(assignments = payload.assignments.filterIndexed { i, _ -> i !in report.assignmentDupIndices })
        AiImportSectionKey.ACADEMIC_EVENTS -> payload.copy(academicEvents = payload.academicEvents.filterIndexed { i, _ -> i !in report.academicEventDupIndices })
        AiImportSectionKey.TEACHING_DAYS -> payload.copy(regularTeachingDays = payload.regularTeachingDays.filterIndexed { i, _ -> i !in report.teachingDayDupIndices })
        AiImportSectionKey.ITEMS -> payload.copy(items = payload.items.filterIndexed { i, _ -> i !in report.itemDupIndices })
        else -> payload
    }

    private fun parseCsvOrTable(raw: String): ImportedSemesterPayload {
        val lines = raw.lines().map { it.trim() }.filter { it.isNotBlank() }
        val delimiter = if (lines.firstOrNull()?.contains('\t') == true) '\t' else ','
        val subjectsMap = linkedMapOf<String, ImportedSubject>()
        val lectures = mutableListOf<ImportedLecture>()

        val startIndex = if (lines.firstOrNull()?.lowercase()?.contains("day") == true ||
            lines.firstOrNull()?.lowercase()?.contains("subject") == true
        ) 1 else 0

        for (i in startIndex until lines.size) {
            val cols = lines[i].split(delimiter).map { it.trim().trim('"') }
            if (cols.size < 2) continue
            val weekday = cols.getOrNull(0)
            val secondAsNum = cols.getOrNull(1)?.toIntOrNull()
            val lecNum: Int
            val subjectName: String
            val startTime: String?
            val endTime: String?
            val room: String?
            val teacher: String?

            if (secondAsNum != null) {
                lecNum = secondAsNum
                subjectName = cols.getOrNull(2).orEmpty()
                startTime = cols.getOrNull(3)
                endTime = cols.getOrNull(4)
                room = cols.getOrNull(5)
                teacher = cols.getOrNull(6)
            } else {
                lecNum = lectures.size + 1
                subjectName = cols.getOrNull(1).orEmpty()
                startTime = cols.getOrNull(2)
                endTime = cols.getOrNull(3)
                room = cols.getOrNull(4)
                teacher = cols.getOrNull(5)
            }

            if (subjectName.isNotBlank()) {
                val key = subjectName.lowercase()
                if (key !in subjectsMap) {
                    subjectsMap[key] = ImportedSubject(
                        id = "SUB_${subjectsMap.size + 1}",
                        name = subjectName,
                        teacher = cleanText(teacher),
                        room = cleanText(room)
                    )
                }
                lectures.add(
                    ImportedLecture(
                        weekday = weekday,
                        lectureNumber = lecNum,
                        subjectId = subjectsMap[key]?.id,
                        subjectName = subjectName,
                        startTime = cleanText(startTime),
                        endTime = cleanText(endTime),
                        room = cleanText(room),
                        teacher = cleanText(teacher)
                    )
                )
            }
        }

        return ImportedSemesterPayload(
            schemaVersion = 1,
            source = "table-csv-import",
            subjects = subjectsMap.values.toList(),
            timetable = lectures
        )
    }

    fun stripCodeFences(raw: String): String {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("```")) return trimmed
        val firstNewline = trimmed.indexOf('\n')
        val body = if (firstNewline >= 0) trimmed.substring(firstNewline + 1) else trimmed.removePrefix("```")
        return body.removeSuffix("```").trim()
    }

    fun parseWeekday(raw: String?): Int? {
        val t = cleanText(raw)?.lowercase() ?: return null
        t.toIntOrNull()?.let { if (it in 1..7) return it }
        return when {
            t.startsWith("mon") -> 1
            t.startsWith("tue") -> 2
            t.startsWith("wed") -> 3
            t.startsWith("thu") -> 4
            t.startsWith("fri") -> 5
            t.startsWith("sat") -> 6
            t.startsWith("sun") -> 7
            else -> null
        }
    }

    fun parseTimeMinutes(raw: String?): Int? {
        val cleanedRaw = cleanText(raw) ?: return null
        val cleaned = cleanedRaw
            .uppercase()
            .replace("A.M.", "AM")
            .replace("P.M.", "PM")
            .replace("A.M", "AM")
            .replace("P.M", "PM")
            .replace(Regex("\\s+"), " ")
            .trim()
        val isPm = cleaned.endsWith("PM")
        val isAm = cleaned.endsWith("AM")
        val timePart = cleaned.removeSuffix("PM").removeSuffix("AM").trim()
        val parts = timePart.split(":")
        val hourToken = parts[0].trim()
        var h = hourToken.toIntOrNull() ?: return null
        val m = when (parts.size) {
            1 -> if (isAm || isPm) 0 else return null
            2, 3 -> {
                val minToken = parts[1].trim()
                if (minToken.length != 2) return null
                minToken.toIntOrNull() ?: return null
            }
            else -> return null
        }
        if (m !in 0..59) return null
        // "1:00" with no AM or PM could mean 1 AM or 1 PM, so it is rejected instead of guessed.
        if (!isPm && !isAm && hourToken.length == 1 && h in 1..11) return null
        if ((isAm || isPm) && h !in 1..12) return null
        if (isPm && h in 1..11) h += 12
        if (isAm && h == 12) h = 0
        if (h !in 0..23) return null
        return h * 60 + m
    }

    fun isValidIsoDate(raw: String?): Boolean {
        val cleaned = cleanText(raw) ?: return false
        return runCatching { LocalDate.parse(cleaned) }.isSuccess
    }

    data class MaterializedImport(
        val semesterToUpsert: SemesterEntity?,
        val subjectsToUpsert: List<SubjectEntity>,
        val lecturesToInsert: List<TimetableLectureEntity>,
        val eventsToInsert: List<CalendarEventEntity>,
        val targetSemesterId: String = "",
        val targetSemesterName: String = "",
        val holidayEvents: List<CalendarEventEntity> = emptyList(),
        val examEvents: List<CalendarEventEntity> = emptyList(),
        val assignmentEvents: List<CalendarEventEntity> = emptyList(),
        val academicEvents: List<CalendarEventEntity> = emptyList(),
        val teachingDayEvents: List<CalendarEventEntity> = emptyList(),
        val itemEvents: List<CalendarEventEntity> = emptyList()
    )

    fun resolveMainCategory(raw: String?): MainCategory? = when (cleanText(raw)?.lowercase()) {
        "event", "events" -> MainCategory.EVENT
        "routine", "routines", "schedule", "schedules" -> MainCategory.SCHEDULE
        "task", "tasks" -> MainCategory.TASK
        "reminder", "reminders" -> MainCategory.REMINDER
        else -> null
    }

    /** All user-selectable event categories (excludes internal DIARY marker). */
    fun selectableEventCategories(): List<EventCategory> =
        EventCategory.entries.filter { it != EventCategory.DIARY }

    /** Resolves an optional category override on an [ImportedAcademicItem]. */
    fun resolveEventCategoryForAcademic(rawCategory: String?, fallback: EventCategory): EventCategory {
        val cleaned = cleanText(rawCategory) ?: return fallback
        EventCategory.entries.firstOrNull {
            it != EventCategory.DIARY && (
                it.name.equals(cleaned, ignoreCase = true) ||
                    it.defaultLabel.equals(cleaned, ignoreCase = true) ||
                    it.label.equals(cleaned, ignoreCase = true) ||
                    it.name.replace('_', ' ').equals(cleaned, ignoreCase = true)
                )
        }?.let { return it }
        return when (cleaned.lowercase().removeSuffix("s")) {
            "study", "studying", "study session", "revision", "exam prep", "reading" -> EventCategory.READING
            "lecture", "class" -> EventCategory.COLLEGE_LECTURE
            "exam", "examination", "test", "quiz" -> EventCategory.COLLEGE_EXAM
            "assignment", "homework", "submission" -> EventCategory.ASSIGNMENT
            "project" -> EventCategory.PROJECT
            "deadline" -> EventCategory.DEADLINE
            "holiday" -> EventCategory.HOLIDAY
            "working day", "regular teaching" -> EventCategory.WORKING_DAY
            "movie", "film" -> EventCategory.MOVIE
            "serie", "series", "show", "tv show" -> EventCategory.SERIES
            "book" -> EventCategory.BOOK
            "bytewise" -> EventCategory.BYTEWISE
            "personal", "personal task", "routine", "habit" -> EventCategory.PERSONAL_TASK
            "custom", "event" -> EventCategory.CUSTOM
            "college reminder" -> EventCategory.REMINDER_COLLEGE
            "personal reminder", "reminder" -> EventCategory.REMINDER_PERSONAL
            else -> fallback
        }
    }

    /** Matches a sub-category by label, ignoring case and a plural s. Falls back to a sensible default. */
    fun resolveSubCategory(main: MainCategory, raw: String?, name: String, subjectName: String?): EventCategory {
        val wanted = cleanText(raw)?.lowercase()?.removeSuffix("s")
        if (wanted != null) {
            val aliases = mapOf(
                "regular teaching" to EventCategory.WORKING_DAY,
                "working day" to EventCategory.WORKING_DAY,
                "holiday" to EventCategory.HOLIDAY,
                "lecture" to EventCategory.COLLEGE_LECTURE,
                "class" to EventCategory.COLLEGE_LECTURE,
                "exam" to EventCategory.COLLEGE_EXAM,
                "examination" to EventCategory.COLLEGE_EXAM,
                "personal task" to EventCategory.PERSONAL_TASK,
                "routine" to EventCategory.PERSONAL_TASK,
                "habit" to EventCategory.PERSONAL_TASK,
                "study" to EventCategory.READING,
                "studying" to EventCategory.READING,
                "study session" to EventCategory.READING,
                "revision" to EventCategory.READING,
                "exam prep" to EventCategory.READING,
                "reading" to EventCategory.READING,
                "book" to EventCategory.BOOK,
                "movie" to EventCategory.MOVIE,
                "film" to EventCategory.MOVIE,
                "serie" to EventCategory.SERIES,
                "series" to EventCategory.SERIES,
                "tv show" to EventCategory.SERIES,
                "bytewise" to EventCategory.BYTEWISE,
                "assignment" to EventCategory.ASSIGNMENT,
                "project" to EventCategory.PROJECT,
                "deadline" to EventCategory.DEADLINE,
                "custom" to EventCategory.CUSTOM
            )
            aliases[wanted]?.let { if (it.main == main) return it }
            EventCategory.inMain(main).firstOrNull {
                it.defaultLabel.lowercase().removeSuffix("s") == wanted ||
                    it.label.lowercase().removeSuffix("s") == wanted ||
                    it.name.lowercase().replace('_', ' ') == wanted
            }?.let { return it }
        }
        return when (main) {
            MainCategory.EVENT -> if (name.contains("holiday", ignoreCase = true)) EventCategory.HOLIDAY else EventCategory.WORKING_DAY
            MainCategory.SCHEDULE -> when {
                name.contains("study", ignoreCase = true) || name.contains("revision", ignoreCase = true) -> EventCategory.READING
                cleanText(subjectName) == null -> EventCategory.PERSONAL_TASK
                else -> EventCategory.COLLEGE_LECTURE
            }
            MainCategory.TASK -> when {
                name.contains("project", ignoreCase = true) -> EventCategory.PROJECT
                name.contains("deadline", ignoreCase = true) -> EventCategory.DEADLINE
                else -> EventCategory.ASSIGNMENT
            }
            MainCategory.REMINDER -> if (cleanText(subjectName) == null) EventCategory.REMINDER_PERSONAL else EventCategory.REMINDER_COLLEGE
        }
    }

    /** Returns every selectable entry reference inside [payload]. */
    fun allSelectableRefs(payload: ImportedSemesterPayload): Set<ImportEntryRef> {
        val out = linkedSetOf<ImportEntryRef>()
        payload.subjects.indices.forEach { out += ImportEntryRef(AiImportSectionKey.SUBJECTS, it) }
        payload.timetable.indices.forEach { out += ImportEntryRef(AiImportSectionKey.LECTURES, it) }
        payload.holidays.indices.forEach { out += ImportEntryRef(AiImportSectionKey.HOLIDAYS, it) }
        payload.examinations.indices.forEach { out += ImportEntryRef(AiImportSectionKey.EXAMS, it) }
        payload.assignments.indices.forEach { out += ImportEntryRef(AiImportSectionKey.ASSIGNMENTS, it) }
        payload.academicEvents.indices.forEach { out += ImportEntryRef(AiImportSectionKey.ACADEMIC_EVENTS, it) }
        payload.regularTeachingDays.indices.forEach { out += ImportEntryRef(AiImportSectionKey.TEACHING_DAYS, it) }
        payload.items.indices.forEach { out += ImportEntryRef(AiImportSectionKey.ITEMS, it) }
        return out
    }

    /** Returns selectable entry references for a single section. */
    fun refsForSection(payload: ImportedSemesterPayload, sectionKey: String): Set<ImportEntryRef> {
        val size = when (sectionKey) {
            AiImportSectionKey.SUBJECTS -> payload.subjects.size
            AiImportSectionKey.LECTURES -> payload.timetable.size
            AiImportSectionKey.HOLIDAYS -> payload.holidays.size
            AiImportSectionKey.EXAMS -> payload.examinations.size
            AiImportSectionKey.ASSIGNMENTS -> payload.assignments.size
            AiImportSectionKey.ACADEMIC_EVENTS -> payload.academicEvents.size
            AiImportSectionKey.TEACHING_DAYS -> payload.regularTeachingDays.size
            AiImportSectionKey.ITEMS -> payload.items.size
            else -> 0
        }
        return (0 until size).mapTo(linkedSetOf()) { ImportEntryRef(sectionKey, it) }
    }

    /** Changes the category of every entry in a single section. */
    fun changeCategoryForSection(
        payload: ImportedSemesterPayload,
        sectionKey: String,
        targetCategory: EventCategory
    ): ImportedSemesterPayload = changeCategoryForSelected(
        payload = payload,
        selected = refsForSection(payload, sectionKey),
        targetCategory = targetCategory
    )

    /** Changes the category of every event/item/teaching-day across the entire import. */
    fun changeCategoryForAllEvents(
        payload: ImportedSemesterPayload,
        targetCategory: EventCategory
    ): ImportedSemesterPayload {
        val allEventRefs = refsForSection(payload, AiImportSectionKey.HOLIDAYS) +
            refsForSection(payload, AiImportSectionKey.EXAMS) +
            refsForSection(payload, AiImportSectionKey.ASSIGNMENTS) +
            refsForSection(payload, AiImportSectionKey.ACADEMIC_EVENTS) +
            refsForSection(payload, AiImportSectionKey.TEACHING_DAYS) +
            refsForSection(payload, AiImportSectionKey.ITEMS)
        return changeCategoryForSelected(payload, allEventRefs, targetCategory)
    }

    private fun applyCategoryToItem(item: ImportedItem, targetCategory: EventCategory): ImportedItem =
        item.copy(
            category = targetCategory.main.defaultLabel,
            subCategory = targetCategory.defaultLabel,
            endTime = when (targetCategory.main) {
                MainCategory.EVENT, MainCategory.REMINDER -> null
                MainCategory.SCHEDULE, MainCategory.TASK -> item.endTime
            }
        )

    /**
     * Changes the category of only the selected entries across any sections.
     * - Academic items receive an explicit [ImportedAcademicItem.category] override.
     * - Custom items update both main `category` and `subCategory`.
     * - Teaching days update `type` for HOLIDAY/WORKING_DAY, or move cleanly into `items` for any other category.
     * - Lectures convert cleanly into repeating weekday `items` when assigned a non-lecture category.
     */
    fun changeCategoryForSelected(
        payload: ImportedSemesterPayload,
        selected: Set<ImportEntryRef>,
        targetCategory: EventCategory
    ): ImportedSemesterPayload {
        if (selected.isEmpty()) return payload
        val bySec = selected.groupBy({ it.sectionKey }, { it.index }).mapValues { it.value.toSet() }
        val extraItems = mutableListOf<ImportedItem>()

        val newHolidays = payload.holidays.mapIndexed { i, it ->
            if (i in bySec[AiImportSectionKey.HOLIDAYS].orEmpty()) it.copy(category = targetCategory.name) else it
        }
        val newExams = payload.examinations.mapIndexed { i, it ->
            if (i in bySec[AiImportSectionKey.EXAMS].orEmpty()) it.copy(category = targetCategory.name) else it
        }
        val newAssignments = payload.assignments.mapIndexed { i, it ->
            if (i in bySec[AiImportSectionKey.ASSIGNMENTS].orEmpty()) it.copy(category = targetCategory.name) else it
        }
        val newAcademic = payload.academicEvents.mapIndexed { i, it ->
            if (i in bySec[AiImportSectionKey.ACADEMIC_EVENTS].orEmpty()) it.copy(category = targetCategory.name) else it
        }

        val daySel = bySec[AiImportSectionKey.TEACHING_DAYS].orEmpty()
        val newTeachingDays = mutableListOf<ImportedDayLabel>()
        payload.regularTeachingDays.forEachIndexed { i, day ->
            if (i !in daySel) {
                newTeachingDays += day
            } else {
                when (targetCategory) {
                    EventCategory.HOLIDAY -> newTeachingDays += day.copy(type = "HOLIDAY")
                    EventCategory.WORKING_DAY -> newTeachingDays += day.copy(type = "REGULAR_TEACHING")
                    else -> extraItems += ImportedItem(
                        name = cleanText(day.title) ?: "Imported Day",
                        category = targetCategory.main.defaultLabel,
                        subCategory = targetCategory.defaultLabel,
                        date = day.date,
                        startTime = if (targetCategory.main == MainCategory.EVENT) null else "9:00 AM",
                        endTime = if (targetCategory.main == MainCategory.SCHEDULE || targetCategory.main == MainCategory.TASK) "10:00 AM" else null,
                        notes = day.notes
                    )
                }
            }
        }

        val lecSel = bySec[AiImportSectionKey.LECTURES].orEmpty()
        val newLectures = mutableListOf<ImportedLecture>()
        payload.timetable.forEachIndexed { i, lec ->
            if (i in lecSel && targetCategory != EventCategory.COLLEGE_LECTURE) {
                val wd = cleanText(lec.weekday)
                extraItems += ImportedItem(
                    name = cleanText(lec.subjectName) ?: cleanText(lec.subjectId) ?: "Lecture ${lec.lectureNumber ?: (i + 1)}",
                    category = targetCategory.main.defaultLabel,
                    subCategory = targetCategory.defaultLabel,
                    weekdays = if (wd != null) listOf(wd) else null,
                    startTime = if (targetCategory.main == MainCategory.EVENT) null else lec.startTime,
                    endTime = if (targetCategory.main == MainCategory.SCHEDULE || targetCategory.main == MainCategory.TASK) lec.endTime else null,
                    location = listOfNotNull(cleanText(lec.room), cleanText(lec.building)).joinToString(", ").ifBlank { null },
                    subjectName = lec.subjectName,
                    notes = lec.notes
                )
            } else {
                newLectures += lec
            }
        }

        val itemSel = bySec[AiImportSectionKey.ITEMS].orEmpty()
        val newItems = payload.items.mapIndexed { i, it ->
            if (i in itemSel) applyCategoryToItem(it, targetCategory) else it
        } + extraItems

        return payload.copy(
            timetable = newLectures,
            holidays = newHolidays,
            examinations = newExams,
            assignments = newAssignments,
            academicEvents = newAcademic,
            regularTeachingDays = newTeachingDays,
            items = newItems
        )
    }

    /** Deletes all selected entries across any sections in one pass. */
    fun deleteSelected(
        payload: ImportedSemesterPayload,
        selected: Set<ImportEntryRef>
    ): ImportedSemesterPayload {
        if (selected.isEmpty()) return payload
        val bySec = selected.groupBy({ it.sectionKey }, { it.index }).mapValues { it.value.toSet() }
        return payload.copy(
            subjects = payload.subjects.filterIndexed { i, _ -> i !in bySec[AiImportSectionKey.SUBJECTS].orEmpty() },
            timetable = payload.timetable.filterIndexed { i, _ -> i !in bySec[AiImportSectionKey.LECTURES].orEmpty() },
            holidays = payload.holidays.filterIndexed { i, _ -> i !in bySec[AiImportSectionKey.HOLIDAYS].orEmpty() },
            examinations = payload.examinations.filterIndexed { i, _ -> i !in bySec[AiImportSectionKey.EXAMS].orEmpty() },
            assignments = payload.assignments.filterIndexed { i, _ -> i !in bySec[AiImportSectionKey.ASSIGNMENTS].orEmpty() },
            academicEvents = payload.academicEvents.filterIndexed { i, _ -> i !in bySec[AiImportSectionKey.ACADEMIC_EVENTS].orEmpty() },
            regularTeachingDays = payload.regularTeachingDays.filterIndexed { i, _ -> i !in bySec[AiImportSectionKey.TEACHING_DAYS].orEmpty() },
            items = payload.items.filterIndexed { i, _ -> i !in bySec[AiImportSectionKey.ITEMS].orEmpty() }
        )
    }

    private fun shiftIsoDate(rawDate: String?, shiftDays: Int): String? {
        if (shiftDays == 0) return rawDate
        val cleaned = cleanText(rawDate) ?: return rawDate
        val parsed = runCatching { LocalDate.parse(cleaned) }.getOrNull() ?: return rawDate
        return parsed.plusDays(shiftDays.toLong()).toString()
    }

    /**
     * Batch-updates selected preview entries: category, explicit date or relative date shift,
     * start/end times, location, subject, and/or notes. Blank/null update fields leave values untouched.
     */
    fun updateSelected(
        payload: ImportedSemesterPayload,
        selected: Set<ImportEntryRef>,
        newCategory: EventCategory? = null,
        newDateIso: String? = null,
        shiftDays: Int = 0,
        newStartTime: String? = null,
        newEndTime: String? = null,
        newLocation: String? = null,
        newSubjectName: String? = null,
        newNotes: String? = null
    ): ImportedSemesterPayload {
        if (selected.isEmpty()) return payload
        val cleanDate = cleanText(newDateIso)?.takeIf { isValidIsoDate(it) }
        val cleanStart = cleanText(newStartTime)
        val cleanEnd = cleanText(newEndTime)
        val cleanLoc = cleanText(newLocation)
        val cleanSubj = cleanText(newSubjectName)
        val cleanNotes = cleanText(newNotes)
        val bySec = selected.groupBy({ it.sectionKey }, { it.index }).mapValues { it.value.toSet() }

        fun updateAcad(item: ImportedAcademicItem): ImportedAcademicItem = item.copy(
            date = cleanDate ?: shiftIsoDate(item.date, shiftDays),
            startTime = cleanStart ?: item.startTime,
            endTime = cleanEnd ?: item.endTime,
            location = cleanLoc ?: item.location,
            subjectName = cleanSubj ?: item.subjectName,
            notes = cleanNotes ?: item.notes
        )

        val fieldUpdated = payload.copy(
            subjects = payload.subjects.mapIndexed { i, sub ->
                if (i !in bySec[AiImportSectionKey.SUBJECTS].orEmpty()) sub
                else sub.copy(room = cleanLoc ?: sub.room)
            },
            timetable = payload.timetable.mapIndexed { i, lec ->
                if (i !in bySec[AiImportSectionKey.LECTURES].orEmpty()) lec
                else lec.copy(
                    startTime = cleanStart ?: lec.startTime,
                    endTime = cleanEnd ?: lec.endTime,
                    room = cleanLoc ?: lec.room,
                    subjectName = cleanSubj ?: lec.subjectName,
                    notes = cleanNotes ?: lec.notes
                )
            },
            holidays = payload.holidays.mapIndexed { i, it ->
                if (i in bySec[AiImportSectionKey.HOLIDAYS].orEmpty()) updateAcad(it) else it
            },
            examinations = payload.examinations.mapIndexed { i, it ->
                if (i in bySec[AiImportSectionKey.EXAMS].orEmpty()) updateAcad(it) else it
            },
            assignments = payload.assignments.mapIndexed { i, it ->
                if (i in bySec[AiImportSectionKey.ASSIGNMENTS].orEmpty()) updateAcad(it) else it
            },
            academicEvents = payload.academicEvents.mapIndexed { i, it ->
                if (i in bySec[AiImportSectionKey.ACADEMIC_EVENTS].orEmpty()) updateAcad(it) else it
            },
            regularTeachingDays = payload.regularTeachingDays.mapIndexed { i, day ->
                if (i !in bySec[AiImportSectionKey.TEACHING_DAYS].orEmpty()) day
                else day.copy(
                    date = cleanDate ?: shiftIsoDate(day.date, shiftDays),
                    notes = cleanNotes ?: day.notes
                )
            },
            items = payload.items.mapIndexed { i, item ->
                if (i !in bySec[AiImportSectionKey.ITEMS].orEmpty()) item
                else item.copy(
                    date = if (cleanDate != null) cleanDate else shiftIsoDate(item.date, shiftDays),
                    weekdays = if (cleanDate != null) null else item.weekdays,
                    startTime = cleanStart ?: item.startTime,
                    endTime = cleanEnd ?: item.endTime,
                    location = cleanLoc ?: item.location,
                    subjectName = cleanSubj ?: item.subjectName,
                    notes = cleanNotes ?: item.notes
                )
            }
        )

        return if (newCategory != null) {
            changeCategoryForSelected(fieldUpdated, selected, newCategory)
        } else {
            fieldUpdated
        }
    }

    fun materialize(
        payload: ImportedSemesterPayload,
        targetSemester: SemesterEntity?,
        existingSubjects: List<SubjectEntity>,
        existingLectures: List<TimetableLectureEntity>,
        existingEvents: List<CalendarEventEntity>
    ): MaterializedImport {
        val today = LocalDate.now(LumaTime.zone())
        val semMeta = payload.semester
        val parsedStart = semMeta?.startDate?.let { cleanText(it) }?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: today
        val parsedEnd = semMeta?.endDate?.let { cleanText(it) }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?.takeIf { !it.isBefore(parsedStart) }
            ?: parsedStart.plusMonths(5)
        val semester = targetSemester ?: SemesterEntity(
            id = "sem_${UUID.randomUUID().toString().take(8)}",
            name = cleanText(semMeta?.name) ?: "Semester ${semMeta?.semesterNumber ?: 1}",
            semesterNumber = (semMeta?.semesterNumber ?: 1).coerceAtLeast(1),
            startDateIso = parsedStart.toString(),
            endDateIso = parsedEnd.toString(),
            attendanceThresholdPercent = (semMeta?.attendanceThresholdPercent ?: 70).coerceIn(1, 100),
            isActive = true
        )

        val subjectPalette = listOf("#6FB1EC", "#54A994", "#9E82DC", "#E7996B", "#6BB88F", "#DF6B75", "#768FE0")
        // Reuse only subjects from the target semester. Matching a same-named subject
        // from another semester can silently attach imported lectures to the wrong subject.
        fun subjectKey(name: String): String =
            name.trim().replace(Regex("\\s+"), " ").lowercase()
        val scopedExistingSubjects = existingSubjects
            .filter { it.semesterId == semester.id }
            .sortedBy { it.id }
        val subjectsByName = scopedExistingSubjects
            .associateBy { subjectKey(it.name) }
            .toMutableMap()
        val subjectsByCode = scopedExistingSubjects
            .filter { it.code.isNotBlank() }
            .associateBy { it.code.trim().lowercase() }
            .toMutableMap()
        val subjectsByImportId = mutableMapOf<String, SubjectEntity>()
        val toUpsertSubjects = mutableListOf<SubjectEntity>()

        fun getOrCreateSubject(importId: String?, name: String?, code: String?, teacher: String?, room: String?, building: String?): SubjectEntity {
            val cleanImportId = cleanText(importId)
            val resolvedName = cleanText(name) ?: cleanImportId ?: "Unnamed Subject"
            val key = subjectKey(resolvedName)
            val codeKey = cleanText(code)?.lowercase()
            val existing = codeKey?.let { subjectsByCode[it] } ?: subjectsByName[key]
            if (existing != null) {
                subjectsByName.putIfAbsent(key, existing)
                codeKey?.let { subjectsByCode.putIfAbsent(it, existing) }
                cleanImportId?.let { subjectsByImportId[it] = existing }
                return existing
            }
            val created = SubjectEntity(
                id = "sub_${UUID.randomUUID().toString().take(8)}",
                semesterId = semester.id,
                code = cleanText(code).orEmpty(),
                name = resolvedName,
                teacher = cleanText(teacher).orEmpty(),
                defaultRoom = cleanText(room).orEmpty(),
                defaultBuilding = cleanText(building).orEmpty(),
                colorHex = subjectPalette[(subjectsByName.size + toUpsertSubjects.size) % subjectPalette.size]
            )
            subjectsByName[key] = created
            codeKey?.let { subjectsByCode[it] = created }
            cleanImportId?.let { subjectsByImportId[it] = created }
            toUpsertSubjects.add(created)
            return created
        }

        payload.subjects.forEach { s ->
            if (cleanText(s.name) != null) {
                getOrCreateSubject(s.id, s.name, s.code, s.teacher, s.room, s.building)
            }
        }

        val existingLectureSlotKeys = existingLectures.map {
            "${it.dayOfWeek}|${it.lectureNumber}|${it.startTimeMinutes}"
        }.toMutableSet()
        val existingLectureSubjectKeys = existingLectures.map {
            "${it.dayOfWeek}|${it.subjectId}|${it.startTimeMinutes}"
        }.toMutableSet()
        val newLectures = mutableListOf<TimetableLectureEntity>()

        payload.timetable.forEachIndexed { idx, lec ->
            val dow = parseWeekday(lec.weekday) ?: return@forEachIndexed
            val start = parseTimeMinutes(lec.startTime) ?: return@forEachIndexed
            val end = parseTimeMinutes(lec.endTime)?.takeIf { it > start } ?: (start + 60).coerceAtMost(23 * 60 + 59)
            val sub = cleanText(lec.subjectId)?.let { subjectsByImportId[it] }
                ?: getOrCreateSubject(lec.subjectId, lec.subjectName, null, lec.teacher, lec.room, lec.building)
            val num = (lec.lectureNumber ?: (idx + 1)).coerceAtLeast(1)
            val slotKey = "$dow|$num|$start"
            val subjectKeySlot = "$dow|${sub.id}|$start"
            if (slotKey in existingLectureSlotKeys || subjectKeySlot in existingLectureSubjectKeys) return@forEachIndexed
            existingLectureSlotKeys.add(slotKey)
            existingLectureSubjectKeys.add(subjectKeySlot)
            newLectures.add(
                TimetableLectureEntity(
                    id = "lec_${UUID.randomUUID().toString().take(8)}",
                    semesterId = semester.id,
                    subjectId = sub.id,
                    dayOfWeek = dow,
                    lectureNumber = num,
                    startTimeMinutes = start,
                    endTimeMinutes = end,
                    room = cleanText(lec.room).orEmpty().ifBlank { sub.defaultRoom },
                    building = cleanText(lec.building).orEmpty().ifBlank { sub.defaultBuilding },
                    teacher = cleanText(lec.teacher).orEmpty().ifBlank { sub.teacher },
                    notes = cleanText(lec.notes).orEmpty()
                )
            )
        }

        val existingEventKeys = existingEvents.map { "${it.dateIso}|${it.title.trim().lowercase()}" }.toMutableSet()
        val holidayEvents = mutableListOf<CalendarEventEntity>()
        val examEvents = mutableListOf<CalendarEventEntity>()
        val assignmentEvents = mutableListOf<CalendarEventEntity>()
        val academicEventsList = mutableListOf<CalendarEventEntity>()
        val teachingDayEvents = mutableListOf<CalendarEventEntity>()
        val itemEvents = mutableListOf<CalendarEventEntity>()
        val newEvents = mutableListOf<CalendarEventEntity>()

        fun addEvents(
            items: List<ImportedAcademicItem>,
            category: EventCategory,
            isDeadline: Boolean,
            bucket: MutableList<CalendarEventEntity>
        ) {
            items.forEach { item ->
                val title = cleanText(item.title) ?: return@forEach
                val date = cleanText(item.date)?.takeIf { isValidIsoDate(it) } ?: return@forEach
                val key = "$date|${title.lowercase()}"
                if (key in existingEventKeys) return@forEach
                existingEventKeys.add(key)
                val subId = cleanText(item.subjectName)?.let { subjectsByName[subjectKey(it)]?.id }
                val start = parseTimeMinutes(item.startTime)
                val end = parseTimeMinutes(item.endTime)?.takeIf { start == null || it > start }
                val resolvedCategory = resolveEventCategoryForAcademic(item.category, category)
                val resolvedIsDeadline = resolvedCategory == EventCategory.ASSIGNMENT ||
                    resolvedCategory == EventCategory.COLLEGE_EXAM ||
                    resolvedCategory == EventCategory.DEADLINE ||
                    (item.category == null && isDeadline)
                val evt = CalendarEventEntity(
                    id = "evt_${UUID.randomUUID().toString().take(8)}",
                    title = title,
                    description = cleanText(item.notes).orEmpty(),
                    category = resolvedCategory.name,
                    dateIso = date,
                    startTimeMinutes = start,
                    endTimeMinutes = end,
                    location = cleanText(item.location).orEmpty(),
                    isDeadline = resolvedIsDeadline,
                    isRoutine = resolvedCategory.main == MainCategory.SCHEDULE && item.category != null,
                    semesterId = semester.id,
                    subjectId = subId
                )
                bucket.add(evt)
                newEvents.add(evt)
            }
        }

        addEvents(payload.holidays, EventCategory.HOLIDAY, false, holidayEvents)
        addEvents(payload.examinations, EventCategory.COLLEGE_EXAM, true, examEvents)
        addEvents(payload.assignments, EventCategory.ASSIGNMENT, true, assignmentEvents)
        addEvents(payload.academicEvents, EventCategory.CUSTOM, false, academicEventsList)
        payload.regularTeachingDays.forEach { day ->
            val isHoliday = day.type?.trim()?.equals("HOLIDAY", ignoreCase = true) == true
            addEvents(
                listOf(
                    ImportedAcademicItem(
                        title = cleanText(day.title) ?: if (isHoliday) "Holiday" else "Regular teaching",
                        date = day.date,
                        notes = day.notes
                    )
                ),
                if (isHoliday) EventCategory.HOLIDAY else EventCategory.WORKING_DAY,
                false,
                teachingDayEvents
            )
        }

        // Generic items: a weekday item is expanded to every matching date in the semester (max 200 per item).
        fun itemDates(item: ImportedItem): List<String> {
            cleanText(item.date)?.takeIf { isValidIsoDate(it) }?.let { return listOf(it) }
            val days = item.weekdays.orEmpty().mapNotNull { parseWeekday(it) }.toSet()
            if (days.isEmpty()) return emptyList()
            val from = runCatching { LocalDate.parse(semester.startDateIso) }.getOrDefault(today)
            val to = runCatching { LocalDate.parse(semester.endDateIso) }.getOrDefault(today.plusMonths(5))
            val out = mutableListOf<String>()
            var d = from
            while (!d.isAfter(to) && out.size < 200) {
                if (d.dayOfWeek.value in days) out.add(d.toString())
                d = d.plusDays(1)
            }
            return out
        }

        payload.items.forEach { item ->
            val name = cleanText(item.name) ?: return@forEach
            val main = resolveMainCategory(item.category) ?: return@forEach
            val cat = resolveSubCategory(main, item.subCategory, name, item.subjectName)
            val start = if (main == MainCategory.EVENT) null else parseTimeMinutes(item.startTime)
            val end = if (main == MainCategory.SCHEDULE || main == MainCategory.TASK) {
                parseTimeMinutes(item.endTime)?.takeIf { start == null || it > start }
            } else null
            val subId = cleanText(item.subjectName)?.let { subjectsByName[subjectKey(it)]?.id }
            itemDates(item).forEach { date ->
                val key = "$date|${name.lowercase()}"
                if (key in existingEventKeys) return@forEach
                existingEventKeys.add(key)
                val evt = CalendarEventEntity(
                    id = "evt_${UUID.randomUUID().toString().take(8)}",
                    title = name,
                    description = cleanText(item.notes).orEmpty(),
                    category = cat.name,
                    dateIso = date,
                    startTimeMinutes = start,
                    endTimeMinutes = end,
                    location = cleanText(item.location).orEmpty(),
                    isDeadline = cat == EventCategory.ASSIGNMENT || cat == EventCategory.COLLEGE_EXAM || cat == EventCategory.DEADLINE,
                    isRoutine = main == MainCategory.SCHEDULE,
                    semesterId = semester.id,
                    subjectId = subId
                )
                itemEvents.add(evt)
                newEvents.add(evt)
            }
        }

        return MaterializedImport(
            semesterToUpsert = if (targetSemester == null) semester else null,
            subjectsToUpsert = toUpsertSubjects,
            lecturesToInsert = newLectures,
            eventsToInsert = newEvents,
            targetSemesterId = semester.id,
            targetSemesterName = semester.name,
            holidayEvents = holidayEvents,
            examEvents = examEvents,
            assignmentEvents = assignmentEvents,
            academicEvents = academicEventsList,
            teachingDayEvents = teachingDayEvents,
            itemEvents = itemEvents
        )
    }
}

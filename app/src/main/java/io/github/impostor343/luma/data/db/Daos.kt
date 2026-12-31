package io.github.impostor343.luma.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface CalendarEventDao {
    @Query("SELECT * FROM calendar_events ORDER BY dateIso ASC, COALESCE(startTimeMinutes, -1) ASC, createdAt ASC")
    fun observeAll(): Flow<List<CalendarEventEntity>>

    @Query("SELECT * FROM calendar_events WHERE dateIso = :dateIso ORDER BY COALESCE(startTimeMinutes, -1) ASC")
    fun observeForDate(dateIso: String): Flow<List<CalendarEventEntity>>

    @Query("SELECT * FROM calendar_events WHERE dateIso >= :startIso AND dateIso <= :endIso ORDER BY dateIso ASC, COALESCE(startTimeMinutes, -1) ASC")
    suspend fun getInRange(startIso: String, endIso: String): List<CalendarEventEntity>

    @Query("SELECT * FROM calendar_events WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): CalendarEventEntity?

    @Query("SELECT * FROM calendar_events ORDER BY dateIso ASC, COALESCE(startTimeMinutes, -1) ASC")
    suspend fun getAllSnapshot(): List<CalendarEventEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(event: CalendarEventEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(events: List<CalendarEventEntity>)

    @Query("UPDATE calendar_events SET isCompleted = :completed, completedAt = :completedAt, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setCompleted(id: String, completed: Boolean, completedAt: Long?, updatedAt: Long)

    @Query("DELETE FROM calendar_events WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM calendar_events")
    suspend fun clearAll()
}

@Dao
interface ReminderRuleDao {
    @Query("SELECT * FROM reminder_rules ORDER BY offsetMinutes DESC")
    fun observeAll(): Flow<List<ReminderRuleEntity>>

    @Query("SELECT * FROM reminder_rules WHERE eventId = :eventId ORDER BY offsetMinutes DESC")
    fun observeForEvent(eventId: String): Flow<List<ReminderRuleEntity>>

    @Query("SELECT * FROM reminder_rules WHERE eventId = :eventId ORDER BY offsetMinutes DESC")
    suspend fun getForEvent(eventId: String): List<ReminderRuleEntity>

    @Query("SELECT * FROM reminder_rules WHERE eventId IS NULL AND categoryGroup = :categoryGroup ORDER BY offsetMinutes DESC")
    suspend fun getDefaultsForGroup(categoryGroup: String): List<ReminderRuleEntity>

    @Query("SELECT * FROM reminder_rules")
    suspend fun getAllSnapshot(): List<ReminderRuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rule: ReminderRuleEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(rules: List<ReminderRuleEntity>)

    @Query("DELETE FROM reminder_rules WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM reminder_rules WHERE eventId = :eventId")
    suspend fun deleteForEvent(eventId: String)

    @Query("DELETE FROM reminder_rules")
    suspend fun clearAll()
}

@Dao
interface CollegeDao {
    @Query("SELECT * FROM semesters ORDER BY isArchived ASC, semesterNumber DESC, createdAt DESC")
    fun observeSemesters(): Flow<List<SemesterEntity>>

    @Query("SELECT * FROM semesters ORDER BY isArchived ASC, semesterNumber DESC")
    suspend fun getSemestersSnapshot(): List<SemesterEntity>

    @Query("SELECT * FROM semesters WHERE isActive = 1 AND isArchived = 0 LIMIT 1")
    suspend fun getActiveSemester(): SemesterEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSemester(semester: SemesterEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSemesters(semesters: List<SemesterEntity>)

    @Query("UPDATE semesters SET isActive = CASE WHEN id = :semesterId THEN 1 ELSE 0 END")
    suspend fun setActiveSemester(semesterId: String)

    @Query("DELETE FROM semesters WHERE id = :semesterId")
    suspend fun deleteSemester(semesterId: String)

    // Subjects
    @Query("SELECT * FROM subjects ORDER BY name ASC")
    fun observeAllSubjects(): Flow<List<SubjectEntity>>

    @Query("SELECT * FROM subjects WHERE semesterId = :semesterId ORDER BY name ASC")
    suspend fun getSubjectsForSemester(semesterId: String): List<SubjectEntity>

    @Query("SELECT * FROM subjects")
    suspend fun getAllSubjectsSnapshot(): List<SubjectEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSubject(subject: SubjectEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSubjects(subjects: List<SubjectEntity>)

    @Query("DELETE FROM subjects WHERE id = :id")
    suspend fun deleteSubject(id: String)

    // Timetable lectures
    @Query("SELECT * FROM timetable_lectures ORDER BY dayOfWeek ASC, lectureNumber ASC, startTimeMinutes ASC")
    fun observeAllLectures(): Flow<List<TimetableLectureEntity>>

    @Query("SELECT * FROM timetable_lectures WHERE semesterId = :semesterId ORDER BY dayOfWeek ASC, lectureNumber ASC, startTimeMinutes ASC")
    suspend fun getLecturesForSemester(semesterId: String): List<TimetableLectureEntity>

    @Query("SELECT * FROM timetable_lectures WHERE id = :id LIMIT 1")
    suspend fun getLectureById(id: String): TimetableLectureEntity?

    @Query("SELECT * FROM timetable_lectures")
    suspend fun getAllLecturesSnapshot(): List<TimetableLectureEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLecture(lecture: TimetableLectureEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLectures(lectures: List<TimetableLectureEntity>)

    @Query("DELETE FROM timetable_lectures WHERE id = :id")
    suspend fun deleteLecture(id: String)

    @Query("DELETE FROM timetable_lectures WHERE subjectId = :subjectId")
    suspend fun deleteLecturesForSubject(subjectId: String)

    // Attendance records
    @Query("SELECT * FROM attendance_records ORDER BY dateIso DESC, updatedAt DESC")
    fun observeAllAttendance(): Flow<List<AttendanceRecordEntity>>

    @Query("SELECT * FROM attendance_records WHERE semesterId = :semesterId ORDER BY dateIso DESC")
    suspend fun getAttendanceForSemester(semesterId: String): List<AttendanceRecordEntity>

    @Query("SELECT * FROM attendance_records WHERE semesterId = :semesterId AND lectureId = :lectureId AND dateIso = :dateIso LIMIT 1")
    suspend fun findAttendanceRecord(semesterId: String, lectureId: String, dateIso: String): AttendanceRecordEntity?

    @Query("SELECT * FROM attendance_records")
    suspend fun getAllAttendanceSnapshot(): List<AttendanceRecordEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAttendance(record: AttendanceRecordEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAllAttendance(records: List<AttendanceRecordEntity>)

    @Query("DELETE FROM attendance_records WHERE id = :id")
    suspend fun deleteAttendance(id: String)

    @Query("DELETE FROM attendance_records WHERE subjectId = :subjectId")
    suspend fun deleteAttendanceForSubject(subjectId: String)

    // Attendance history
    @Query("SELECT * FROM attendance_history ORDER BY changedAt DESC")
    fun observeAttendanceHistory(): Flow<List<AttendanceHistoryEntity>>

    @Query("SELECT * FROM attendance_history")
    suspend fun getAllHistorySnapshot(): List<AttendanceHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHistory(entry: AttendanceHistoryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllHistory(entries: List<AttendanceHistoryEntity>)

    @Query("DELETE FROM semesters")
    suspend fun clearSemesters()

    @Query("DELETE FROM subjects")
    suspend fun clearSubjects()

    @Query("DELETE FROM timetable_lectures")
    suspend fun clearLectures()

    @Query("DELETE FROM attendance_records")
    suspend fun clearAttendance()

    @Query("DELETE FROM attendance_history")
    suspend fun clearHistory()
}

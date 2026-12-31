package io.github.impostor343.luma.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Serializable
@Entity(
    tableName = "calendar_events",
    indices = [Index("dateIso"), Index("category"), Index("semesterId")]
)
data class CalendarEventEntity(
    @PrimaryKey val id: String,
    val title: String,
    val description: String = "",
    val category: String = "COLLEGE_EXAM",
    val dateIso: String, // YYYY-MM-DD
    val startTimeMinutes: Int? = null, // null = all-day
    val endTimeMinutes: Int? = null,
    val location: String = "",
    val isCompleted: Boolean = false,
    val completedAt: Long? = null,
    val isDeadline: Boolean = false,
    val isRoutine: Boolean = false,
    val earlyFinishEnabled: Boolean = false,
    val routineDaysCsv: String = "", // e.g., "1,2,3,4,5"
    val semesterId: String? = null,
    val subjectId: String? = null,
    val colorHexOverride: String? = null,
    @ColumnInfo(defaultValue = "''") val customTag: String = "",
    @ColumnInfo(defaultValue = "0") val snoozeCount: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "NULL") val mediaSeriesId: String? = null,
    @ColumnInfo(defaultValue = "NULL") val mediaSeasonNumber: Int? = null,
    @ColumnInfo(defaultValue = "NULL") val mediaEpisodeNumber: Int? = null,
    @ColumnInfo(defaultValue = "NULL") val mediaEpisodeTitle: String? = null,
    @ColumnInfo(defaultValue = "NULL") val actualStartTimeMinutes: Int? = null,
    @ColumnInfo(defaultValue = "NULL") val actualEndTimeMinutes: Int? = null,
    @ColumnInfo(defaultValue = "NULL") val actualDurationMinutes: Int? = null,
    @ColumnInfo(defaultValue = "'FULL'") val completionMode: String = "FULL"
)

@Serializable
@Entity(
    tableName = "reminder_rules",
    indices = [Index("eventId"), Index("categoryGroup")]
)
data class ReminderRuleEntity(
    @PrimaryKey val id: String,
    val eventId: String? = null, // null => category default rule
    val categoryGroup: String? = null,
    val offsetValue: Int,
    val offsetUnit: String, // MINUTES, HOURS, DAYS
    val offsetMinutes: Int,
    val useNotification: Boolean = true,
    val useFlashInterruption: Boolean = false,
    val soundEnabled: Boolean = true,
    val vibrateEnabled: Boolean = true,
    val enabled: Boolean = true,
    val alarmMode: String? = null, // null or NONE, TONE, VIBRATE_ONLY
    val alarmSoundUri: String? = null
)

@Serializable
@Entity(tableName = "semesters")
data class SemesterEntity(
    @PrimaryKey val id: String,
    val name: String,
    val semesterNumber: Int = 1,
    val startDateIso: String,
    val endDateIso: String,
    val attendanceThresholdPercent: Int = 70,
    val countCancelledInTotal: Boolean = false,
    val isActive: Boolean = false,
    val isArchived: Boolean = false,
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Serializable
@Entity(
    tableName = "subjects",
    indices = [Index("semesterId")]
)
data class SubjectEntity(
    @PrimaryKey val id: String,
    val semesterId: String,
    val code: String = "",
    val name: String,
    val teacher: String = "",
    val defaultRoom: String = "",
    val defaultBuilding: String = "",
    val colorHex: String = "#6FB1EC",
    val notes: String = "",
    @ColumnInfo(defaultValue = "0") val manualAttended: Int = 0,
    @ColumnInfo(defaultValue = "0") val manualAbsent: Int = 0,
    @ColumnInfo(defaultValue = "0") val manualOverride: Boolean = false,
    @ColumnInfo(defaultValue = "''") val initials: String = "",
    @ColumnInfo(defaultValue = "''") val iconKey: String = "",
    @ColumnInfo(defaultValue = "''") val iconColorHex: String = ""
)

@Serializable
@Entity(
    tableName = "timetable_lectures",
    indices = [Index("semesterId"), Index("subjectId"), Index("dayOfWeek")]
)
data class TimetableLectureEntity(
    @PrimaryKey val id: String,
    val semesterId: String,
    val subjectId: String,
    val dayOfWeek: Int, // 1 = Monday .. 7 = Sunday
    val lectureNumber: Int,
    val startTimeMinutes: Int,
    val endTimeMinutes: Int,
    val room: String = "",
    val building: String = "",
    @ColumnInfo(defaultValue = "''") val floor: String = "",
    @ColumnInfo(defaultValue = "'Lecture'") val tag: String = "Lecture",
    val teacher: String = "",
    val notes: String = ""
)

@Serializable
@Entity(
    tableName = "attendance_records",
    indices = [
        Index(value = ["semesterId", "lectureId", "dateIso"], unique = true),
        Index("semesterId"),
        Index("subjectId"),
        Index("dateIso")
    ]
)
data class AttendanceRecordEntity(
    @PrimaryKey val id: String,
    val semesterId: String,
    val subjectId: String,
    val lectureId: String,
    val dateIso: String, // YYYY-MM-DD
    val status: String, // ATTENDED, ABSENT, CANCELLED, HOLIDAY
    val markedAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val notes: String = ""
)

@Serializable
@Entity(
    tableName = "attendance_history",
    indices = [Index("semesterId"), Index("attendanceRecordId")]
)
data class AttendanceHistoryEntity(
    @PrimaryKey val id: String,
    val attendanceRecordId: String,
    val semesterId: String,
    val subjectId: String,
    val dateIso: String,
    val previousStatus: String?,
    val newStatus: String,
    val changedAt: Long = System.currentTimeMillis(),
    val reason: String = ""
)

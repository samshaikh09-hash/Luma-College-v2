package io.github.impostor343.luma.data.db

import kotlinx.serialization.Serializable
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

object AlarmCategoryPresets {
    const val WAKE_UP = "WAKE_UP"
    const val STUDY = "STUDY"
    const val DEADLINE = "DEADLINE"
    const val COLLEGE = "COLLEGE"
    const val HABIT = "HABIT"
    const val CUSTOM = "CUSTOM"

    val ALL = listOf(WAKE_UP, STUDY, DEADLINE, COLLEGE, HABIT, CUSTOM)

    fun label(code: String): String = when (code) {
        WAKE_UP -> "Wake-Up"
        STUDY -> "Deep Study"
        DEADLINE -> "Deadline"
        COLLEGE -> "College"
        HABIT -> "Habit"
        CUSTOM -> "Custom"
        else -> "Alarm"
    }
}

object AlarmVibrationPatterns {
    const val PULSE = "PULSE"
    const val STANDARD = "STANDARD"
    const val HEARTBEAT = "HEARTBEAT"
    const val ESCALATING = "ESCALATING"

    val ALL = listOf(PULSE, STANDARD, HEARTBEAT, ESCALATING)

    fun label(code: String): String = when (code) {
        STANDARD -> "Steady"
        HEARTBEAT -> "Heartbeat"
        ESCALATING -> "Escalating"
        else -> "Pulse"
    }

    fun waveformFor(code: String): LongArray = when (code) {
        STANDARD -> longArrayOf(0, 1000, 1000)
        HEARTBEAT -> longArrayOf(0, 220, 140, 220, 650)
        ESCALATING -> longArrayOf(0, 300, 450, 550, 350, 900, 250)
        else -> longArrayOf(0, 700, 500)
    }
}

object AlarmPostActions {
    const val NONE = "NONE"
    const val OPEN_LUMA = "OPEN_LUMA"
    const val OPEN_CALENDAR = "OPEN_CALENDAR"
    const val START_FOCUS = "START_FOCUS"

    val ALL = listOf(NONE, OPEN_LUMA, OPEN_CALENDAR, START_FOCUS)

    fun label(code: String): String = when (code) {
        OPEN_LUMA -> "Open Luma Home"
        OPEN_CALENDAR -> "Open Calendar"
        START_FOCUS -> "Launch Focus Sprint"
        else -> "Just Dismiss"
    }
}

/**
 * A clock alarm.
 * repeatDays: comma-separated ISO weekdays (1 = Monday ... 7 = Sunday), e.g. "1,2,3,4,5".
 * Empty means the alarm rings once at the next set time and then switches itself off.
 */
@Serializable
@Entity(tableName = "alarms")
data class AlarmEntity(
    @PrimaryKey val id: String,
    val hour: Int,
    val minute: Int,
    val label: String,
    val enabled: Boolean,
    val soundMode: String, // TONE, READ_ALOUD, VIBRATE_ONLY
    val soundUri: String?, // used only when soundMode is TONE; null means default alarm tone
    val repeatDays: String = "",
    val vibrate: Boolean = true,
    val snoozeMinutes: Int = 5,
    val gradualVolume: Boolean = false,
    val skipUntilMillis: Long = 0L,
    @ColumnInfo(defaultValue = "'WAKE_UP'")
    val categoryId: String = AlarmCategoryPresets.WAKE_UP,
    @ColumnInfo(defaultValue = "1.0")
    val volume: Float = 1.0f,
    @ColumnInfo(defaultValue = "'PULSE'")
    val vibrationPattern: String = AlarmVibrationPatterns.PULSE,
    @ColumnInfo(defaultValue = "300")
    val soundDurationSeconds: Int = 300,
    @ColumnInfo(defaultValue = "0")
    val flashEnabled: Boolean = false,
    @ColumnInfo(defaultValue = "3")
    val maxSnoozeCount: Int = 3,
    @ColumnInfo(defaultValue = "0")
    val requireDismissConfirm: Boolean = false,
    @ColumnInfo(defaultValue = "'NONE'")
    val postAlarmAction: String = AlarmPostActions.NONE
)

/** Helpers for weekday repeats. Weekdays use java.time numbering: 1 = Monday ... 7 = Sunday. */
object AlarmDays {
    val ALL: Set<Int> = (1..7).toSet()
    val WEEKDAYS: Set<Int> = setOf(1, 2, 3, 4, 5)
    val WEEKENDS: Set<Int> = setOf(6, 7)

    fun parse(csv: String): Set<Int> =
        csv.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..7 }.toSet()

    fun toCsv(days: Set<Int>): String =
        days.filter { it in 1..7 }.sorted().joinToString(",")

    /** Text shown on the alarm card: "Once", "Every day", "Weekdays", "Weekends" or "Mon, Wed, Fri". */
    fun summary(csv: String): String {
        val days = parse(csv)
        return when {
            days.isEmpty() -> "Once"
            days == ALL -> "Every day"
            days == WEEKDAYS -> "Weekdays"
            days == WEEKENDS -> "Weekends"
            else -> days.sorted().joinToString(", ") {
                DayOfWeek.of(it).getDisplayName(TextStyle.SHORT, Locale.US)
            }
        }
    }
}

/** One row per alarm ring that ended: STOPPED, SNOOZED, or IGNORED (ran until timeout). */
@Serializable
@Entity(tableName = "alarm_outcomes")
data class AlarmOutcomeEntity(
    @PrimaryKey val id: String,
    val alarmId: String,
    val dateIso: String,
    val outcome: String,
    val createdAt: Long,
    @ColumnInfo(defaultValue = "0")
    val snoozeCount: Int = 0,
    @ColumnInfo(defaultValue = "''")
    val notes: String = ""
)

@Dao
interface AlarmDao {
    @Query("SELECT * FROM alarms ORDER BY hour, minute")
    fun observeAlarms(): Flow<List<AlarmEntity>>

    @Query("SELECT * FROM alarms")
    suspend fun getAllSnapshot(): List<AlarmEntity>

    @Query("SELECT * FROM alarms WHERE id = :id")
    suspend fun getById(id: String): AlarmEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(alarm: AlarmEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(alarms: List<AlarmEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOutcomes(outcomes: List<AlarmOutcomeEntity>)

    @Query("DELETE FROM alarms WHERE id = :id")
    suspend fun delete(id: String)

    @Query("SELECT * FROM alarm_outcomes ORDER BY createdAt DESC")
    fun observeOutcomes(): Flow<List<AlarmOutcomeEntity>>

    @Query("SELECT * FROM alarm_outcomes")
    suspend fun getOutcomesSnapshot(): List<AlarmOutcomeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOutcome(outcome: AlarmOutcomeEntity)
}

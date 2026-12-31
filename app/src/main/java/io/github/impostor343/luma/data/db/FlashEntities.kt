package io.github.impostor343.luma.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

object FlashTargetType {
    const val GLOBAL = "GLOBAL"
    const val MAIN_CATEGORY = "MAIN_CATEGORY"
    const val CATEGORY = "CATEGORY"
    const val CUSTOM_CATEGORY = "CUSTOM_CATEGORY"
    const val TASK = "TASK"
    const val FREESTYLE = "FREESTYLE"
    const val UNPLANNED = "UNPLANNED"
}

object FlashPriorityLevel {
    const val CRITICAL = "CRITICAL"
    const val HIGH = "HIGH"
    const val NORMAL = "NORMAL"
    const val LOW = "LOW"

    val ALL = listOf(CRITICAL, HIGH, NORMAL, LOW)

    fun label(code: String): String = when (code) {
        CRITICAL -> "Critical"
        HIGH -> "High"
        LOW -> "Low"
        else -> "Normal"
    }
}

object FlashOutcome {
    const val ACKNOWLEDGED = "ACKNOWLEDGED"
    const val DISMISSED = "DISMISSED"
    const val MISSED = "MISSED"
    const val AUTO_CLOSED = "AUTO_CLOSED"
    const val SNOOZED = "SNOOZED"
}

@Serializable
@Entity(tableName = "flash_interruption_configs")
data class FlashInterruptionConfigEntity(
    @PrimaryKey val targetKey: String,
    val targetType: String = FlashTargetType.CATEGORY,
    val targetLabel: String = "",
    val enabled: Boolean = true,
    @ColumnInfo(defaultValue = "10")
    val durationSeconds: Int = 10,
    @ColumnInfo(defaultValue = "'NORMAL'")
    val priority: String = FlashPriorityLevel.NORMAL,
    @ColumnInfo(defaultValue = "1")
    val flashEnabled: Boolean = true,
    @ColumnInfo(defaultValue = "1")
    val soundEnabled: Boolean = true,
    @ColumnInfo(defaultValue = "0")
    val readAloudEnabled: Boolean = false,
    @ColumnInfo(defaultValue = "1")
    val vibrateEnabled: Boolean = true,
    @ColumnInfo(defaultValue = "1")
    val visualNotificationEnabled: Boolean = true,
    @ColumnInfo(defaultValue = "1")
    val cooldownMinutes: Int = 1,
    @ColumnInfo(defaultValue = "0")
    val allowDuringQuietHours: Boolean = false,
    @ColumnInfo(defaultValue = "5")
    val snoozeMinutes: Int = 5,
    @ColumnInfo(defaultValue = "0")
    val updatedAt: Long = 0L
)

@Serializable
@Entity(
    tableName = "flash_interruption_logs",
    indices = [Index("dateIso"), Index("triggeredAt")]
)
data class FlashInterruptionLogEntity(
    @PrimaryKey val id: String,
    val eventId: String,
    val targetKey: String,
    val title: String,
    val category: String,
    val outcome: String,
    val durationSeconds: Int,
    val elapsedSeconds: Int,
    val triggeredAt: Long,
    val respondedAt: Long?,
    val dateIso: String
)

@Dao
interface FlashInterruptionDao {
    @Query("SELECT * FROM flash_interruption_configs ORDER BY targetType ASC, targetLabel ASC")
    fun observeConfigs(): Flow<List<FlashInterruptionConfigEntity>>

    @Query("SELECT * FROM flash_interruption_configs")
    suspend fun getConfigsSnapshot(): List<FlashInterruptionConfigEntity>

    @Query("SELECT * FROM flash_interruption_configs WHERE targetKey = :targetKey")
    suspend fun getConfig(targetKey: String): FlashInterruptionConfigEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConfig(config: FlashInterruptionConfigEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConfigs(configs: List<FlashInterruptionConfigEntity>)

    @Query("DELETE FROM flash_interruption_configs WHERE targetKey = :targetKey")
    suspend fun deleteConfig(targetKey: String)

    @Query("SELECT * FROM flash_interruption_logs ORDER BY triggeredAt DESC LIMIT 120")
    fun observeRecentLogs(): Flow<List<FlashInterruptionLogEntity>>

    @Query("SELECT * FROM flash_interruption_logs ORDER BY triggeredAt DESC")
    suspend fun getAllLogsSnapshot(): List<FlashInterruptionLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(log: FlashInterruptionLogEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLogs(logs: List<FlashInterruptionLogEntity>)

    @Query("DELETE FROM flash_interruption_logs WHERE triggeredAt < :cutoffMs")
    suspend fun pruneOlderThan(cutoffMs: Long)
}

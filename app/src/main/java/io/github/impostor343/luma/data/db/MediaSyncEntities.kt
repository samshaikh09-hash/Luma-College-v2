package io.github.impostor343.luma.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

/**
 * Deletion tombstones for 2-way LWW synchronization between Luma Calendar and Luma Media.
 */
@Serializable
@Entity(
    tableName = "media_sync_tombstones",
    indices = [Index("kind"), Index("deletedAt")]
)
data class MediaSyncTombstoneEntity(
    @PrimaryKey val compositeKey: String, // "$kind|$entityId"
    val kind: String,
    val entityId: String,
    val deletedAt: Long
) {
    companion object {
        fun keyOf(kind: String, entityId: String): String = "${kind.uppercase()}|$entityId"
    }
}

/**
 * Synced timestamped favourite moments captured in Luma Media (preserved losslessly across round-trips).
 */
@Serializable
@Entity(
    tableName = "media_favourite_moments",
    indices = [Index("reviewId"), Index("mediaId")]
)
data class MediaFavouriteMomentEntity(
    @PrimaryKey val id: String,
    val mediaId: String = "",
    val reviewId: String? = null,
    val timestampMs: Long = 0L,
    val note: String = "",
    val durationAtSaveMs: Long = 0L,
    val createdAt: Long = System.currentTimeMillis()
)

/**
 * Synced watch score logs from Luma Media for idempotent Freestyle / planned-event scoring integration.
 */
@Serializable
@Entity(
    tableName = "media_watch_score_logs",
    indices = [Index("dateIso"), Index("matchedEventId"), Index("reviewId")]
)
data class MediaWatchScoreLogEntity(
    @PrimaryKey val id: String,
    val reviewId: String? = null,
    val mediaId: String = "",
    val title: String,
    val category: String,
    val dateIso: String,
    val startMinuteOfDay: Int = 0,
    val durationMinutes: Int = 0,
    val scoredMinutes: Int = 0,
    val wasPlanned: Boolean = false,
    val matchedEventId: String? = null,
    val pointsDelta: Double = 0.0,
    val dailyScoreImpactPct: Double = 0.0,
    val explanation: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * Key-value state table for Luma Media sync status, timestamps, and last result summary.
 */
@Serializable
@Entity(tableName = "media_sync_meta")
data class MediaSyncMetaEntity(
    @PrimaryKey val key: String,
    val value: String
)

@Dao
interface MediaSyncDao {
    // Tombstones
    @Query("SELECT * FROM media_sync_tombstones ORDER BY deletedAt DESC")
    suspend fun getAllTombstonesSnapshot(): List<MediaSyncTombstoneEntity>

    @Query("SELECT * FROM media_sync_tombstones WHERE deletedAt >= :sinceEpochMs ORDER BY deletedAt ASC")
    suspend fun getTombstonesSince(sinceEpochMs: Long): List<MediaSyncTombstoneEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTombstone(tombstone: MediaSyncTombstoneEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTombstones(tombstones: List<MediaSyncTombstoneEntity>)

    @Query("DELETE FROM media_sync_tombstones WHERE compositeKey = :compositeKey")
    suspend fun deleteTombstone(compositeKey: String)

    // Favourite Moments
    @Query("SELECT * FROM media_favourite_moments ORDER BY createdAt DESC")
    suspend fun getAllMomentsSnapshot(): List<MediaFavouriteMomentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMoment(moment: MediaFavouriteMomentEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMoments(moments: List<MediaFavouriteMomentEntity>)

    @Query("DELETE FROM media_favourite_moments WHERE id = :id")
    suspend fun deleteMoment(id: String)

    // Watch Score Logs
    @Query("SELECT * FROM media_watch_score_logs ORDER BY dateIso DESC, createdAt DESC")
    suspend fun getAllScoreLogsSnapshot(): List<MediaWatchScoreLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertScoreLog(log: MediaWatchScoreLogEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertScoreLogs(logs: List<MediaWatchScoreLogEntity>)

    @Query("DELETE FROM media_watch_score_logs WHERE id = :id")
    suspend fun deleteScoreLog(id: String)

    // Sync Metadata
    @Query("SELECT * FROM media_sync_meta")
    fun observeMeta(): Flow<List<MediaSyncMetaEntity>>

    @Query("SELECT * FROM media_sync_meta")
    suspend fun getAllMetaSnapshot(): List<MediaSyncMetaEntity>

    @Query("SELECT value FROM media_sync_meta WHERE `key` = :key LIMIT 1")
    suspend fun getMetaValue(key: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putMeta(meta: MediaSyncMetaEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putAllMeta(items: List<MediaSyncMetaEntity>)
}

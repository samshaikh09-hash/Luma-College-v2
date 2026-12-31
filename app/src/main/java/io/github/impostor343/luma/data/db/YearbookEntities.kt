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
 * Single-row personal profile and Living Yearbook preferences (id = "primary").
 * Stored additively in Room so backups and migrations preserve everything cleanly.
 */
@Serializable
@Entity(tableName = "yearbook_profile")
data class YearbookProfileEntity(
    @PrimaryKey val id: String = "primary",
    val displayName: String = "",
    val birthDateIso: String = "", // YYYY-MM-DD, empty when not yet configured
    val avatarUri: String = "",
    val pronouns: String = "",
    val timeZoneOverride: String = "", // empty = follow device timezone
    val aboutMe: String = "",
    val milestonesCsv: String = "16,18,20,21,25,30,40,50",
    // Annual Wrap settings
    val autoWrapEnabled: Boolean = true,
    val autoPresentOnBirthday: Boolean = true,
    val periodMode: String = "BIRTHDAY_TO_BIRTHDAY", // BIRTHDAY_TO_BIRTHDAY | CALENDAR_YEAR
    val decadeEditionsEnabled: Boolean = true,
    val longerMilestoneStyle: Boolean = true,
    // Birthday Theme settings
    val fullAppThemeEnabled: Boolean = true,
    val themeDurationMode: String = "FULL_DAY", // FULL_DAY | UNTIL_DISMISSED | SESSION_ONLY
    val themeIntensity: String = "FULL", // FULL | SUBTLE
    // Experience, tone & accessibility
    val birthdayNotificationEnabled: Boolean = true,
    val humourIntensity: String = "BALANCED", // GENTLE | BALANCED | PLAYFUL
    val emotionalTone: String = "BALANCED", // BALANCED | WARM | DRY_WIT
    val mascotAnimationIntensity: String = "FULL", // FULL | CALM | REDUCED
    val hapticsEnabled: Boolean = true,
    // Content & privacy inclusions
    val includeGallery: Boolean = true,
    val includeDiary: Boolean = true,
    val includeEntertainment: Boolean = true,
    val includeAcademics: Boolean = true,
    val includeComparisons: Boolean = true,
    val capsuleNotificationPrivacy: Boolean = true, // hide message text/details in notifications
    val globalMisdirectionEnabled: Boolean = true,
    val dialogueHistoryJson: String = "[]",
    val lastOpenedDateIso: String = "",
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * Immutable snapshot of a generated Birthday Wrap, Milestone/Decade Edition, or Custom Event Edition.
 * Once completed/delivered, slidesJson and metricsSnapshotJson are never silently rewritten.
 */
@Serializable
@Entity(
    tableName = "yearbook_editions",
    indices = [
        Index(value = ["editionKey"], unique = true),
        Index(value = ["triggerDateIso"]),
        Index(value = ["editionType"]),
        Index(value = ["status"])
    ]
)
data class YearbookEditionEntity(
    @PrimaryKey val id: String,
    val editionKey: String, // e.g., "BDAY_2026" or "EVENT_<id>_2026"
    val editionType: String, // BIRTHDAY | MILESTONE | DECADE | CUSTOM_EVENT
    val title: String,
    val ageAtEdition: Int? = null,
    val periodStartIso: String,
    val periodEndIso: String,
    val isPartialPeriod: Boolean = false,
    val triggerDateIso: String,
    val timeZoneId: String,
    val sourceEventId: String? = null,
    val status: String = "PENDING", // PENDING | PRESENTING | PAUSED | COMPLETED | DISMISSED | ARCHIVED
    val currentSlideIndex: Int = 0,
    val totalSlides: Int = 0,
    val openingLocationId: String = "",
    val metricsSnapshotJson: String = "{}",
    val slidesJson: String = "[]",
    val deliveredCapsuleIdsCsv: String = "",
    val themePresetKey: String = "BIRTHDAY_GOLD",
    val isSecretEndingUnlocked: Boolean = false,
    val calculationVersion: Int = 1,
    val createdAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null,
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * Independent Time Capsule Message scheduled for a chosen future age OR exact calendar date.
 * Original `body` is immutable once status reaches DELIVERED/ARCHIVED; `replyBody` is stored separately.
 */
@Serializable
@Entity(
    tableName = "time_capsules",
    indices = [
        Index(value = ["status"]),
        Index(value = ["targetAge"]),
        Index(value = ["targetDateIso"])
    ]
)
data class TimeCapsuleEntity(
    @PrimaryKey val id: String,
    val title: String = "",
    val body: String,
    val createdAt: Long = System.currentTimeMillis(),
    val createdDateIso: String,
    val ageAtWriting: Int? = null,
    val targetType: String = "AGE", // AGE | DATE
    val targetAge: Int? = null,
    val targetDateIso: String? = null,
    val tagsCsv: String = "",
    val attachmentUrisJson: String = "[]",
    val status: String = "DRAFT", // DRAFT | SEALED | DUE | DELIVERED | ARCHIVED
    val deliveredAt: Long? = null,
    val deliveredEditionId: String? = null,
    val replyBody: String = "",
    val replyDateIso: String = "",
    val repliedAt: Long? = null,
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * User-created special non-birthday dates (graduation, launch, anniversary, etc.)
 * that can trigger their own Living Yearbook scene with optional dramatic misdirection.
 */
@Serializable
@Entity(
    tableName = "yearbook_special_events",
    indices = [Index(value = ["dateIso"])]
)
data class SpecialEventEntity(
    @PrimaryKey val id: String,
    val title: String,
    val dateIso: String, // YYYY-MM-DD
    val timeMinutes: Int? = null,
    val category: String = "MILESTONE", // MILESTONE | ACADEMIC | PROJECT | PERSONAL | ANNIVERSARY | ACHIEVEMENT
    val description: String = "",
    val locationText: String = "",
    val photoUrisJson: String = "[]",
    val linkedGalleryIdsJson: String = "[]",
    val reminderEnabled: Boolean = true,
    val makeSpecialScene: Boolean = true,
    val yearlyRecurrence: Boolean = false,
    val dramaticMisdirection: Boolean = false,
    val eventMessage: String = "",
    val lastPresentedYear: Int? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * Persisted state for whole-app birthday theme override so crashes, reboots,
 * or updates never leave Luma permanently stuck in birthday theme mode.
 */
@Serializable
@Entity(tableName = "yearbook_theme_state")
data class BirthdayThemeStateEntity(
    @PrimaryKey val id: String = "active",
    val isActive: Boolean = false,
    val editionId: String? = null,
    val activeDateIso: String = "",
    val themePresetKey: String = "BIRTHDAY_GOLD",
    val intensity: String = "FULL", // FULL | SUBTLE
    val expiresAtMillis: Long = 0L, // 0 = until dismissed / session end
    val savedOriginalThemeMode: String = "",
    val savedOriginalAccent: String = "",
    val savedOriginalColorMix: String = "",
    val activatedAt: Long = 0L
)

@Dao
interface YearbookDao {
    // Profile
    @Query("SELECT * FROM yearbook_profile WHERE id = 'primary' LIMIT 1")
    fun observeProfile(): Flow<YearbookProfileEntity?>

    @Query("SELECT * FROM yearbook_profile WHERE id = 'primary' LIMIT 1")
    suspend fun getProfile(): YearbookProfileEntity?

    @Query("SELECT * FROM yearbook_profile")
    suspend fun getAllProfilesSnapshot(): List<YearbookProfileEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(profile: YearbookProfileEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfiles(profiles: List<YearbookProfileEntity>)

    // Editions / Archive
    @Query("SELECT * FROM yearbook_editions ORDER BY triggerDateIso DESC, createdAt DESC")
    fun observeEditions(): Flow<List<YearbookEditionEntity>>

    @Query("SELECT * FROM yearbook_editions ORDER BY triggerDateIso DESC, createdAt DESC")
    suspend fun getAllEditionsSnapshot(): List<YearbookEditionEntity>

    @Query("SELECT * FROM yearbook_editions WHERE editionKey = :key LIMIT 1")
    suspend fun getEditionByKey(key: String): YearbookEditionEntity?

    @Query("SELECT * FROM yearbook_editions WHERE id = :id LIMIT 1")
    suspend fun getEditionById(id: String): YearbookEditionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEdition(edition: YearbookEditionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEditions(editions: List<YearbookEditionEntity>)

    @Query("UPDATE yearbook_editions SET status = :status, currentSlideIndex = :slideIndex, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateEditionProgress(id: String, status: String, slideIndex: Int, updatedAt: Long)

    @Query("UPDATE yearbook_editions SET status = :status, currentSlideIndex = :slideIndex, completedAt = :completedAt, updatedAt = :updatedAt WHERE id = :id")
    suspend fun markEditionCompleted(id: String, status: String, slideIndex: Int, completedAt: Long, updatedAt: Long)

    @Query("DELETE FROM yearbook_editions WHERE id = :id")
    suspend fun deleteEdition(id: String)

    // Time Capsules
    @Query("SELECT * FROM time_capsules ORDER BY createdAt DESC")
    fun observeTimeCapsules(): Flow<List<TimeCapsuleEntity>>

    @Query("SELECT * FROM time_capsules ORDER BY createdAt DESC")
    suspend fun getAllCapsulesSnapshot(): List<TimeCapsuleEntity>

    @Query("SELECT * FROM time_capsules WHERE id = :id LIMIT 1")
    suspend fun getCapsuleById(id: String): TimeCapsuleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCapsule(capsule: TimeCapsuleEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCapsules(capsules: List<TimeCapsuleEntity>)

    @Query("DELETE FROM time_capsules WHERE id = :id AND status IN ('DRAFT', 'SEALED')")
    suspend fun deleteUndeliveredCapsule(id: String)

    @Query("UPDATE time_capsules SET status = :status, deliveredAt = :deliveredAt, deliveredEditionId = :editionId, updatedAt = :updatedAt WHERE id = :id AND status != 'DELIVERED' AND status != 'ARCHIVED'")
    suspend fun markCapsuleDelivered(id: String, status: String, deliveredAt: Long, editionId: String?, updatedAt: Long)

    @Query("UPDATE time_capsules SET replyBody = :replyBody, replyDateIso = :replyDateIso, repliedAt = :repliedAt, updatedAt = :updatedAt WHERE id = :id")
    suspend fun saveCapsuleReply(id: String, replyBody: String, replyDateIso: String, repliedAt: Long, updatedAt: Long)

    // Special Events
    @Query("SELECT * FROM yearbook_special_events ORDER BY dateIso DESC, createdAt DESC")
    fun observeSpecialEvents(): Flow<List<SpecialEventEntity>>

    @Query("SELECT * FROM yearbook_special_events ORDER BY dateIso DESC, createdAt DESC")
    suspend fun getAllSpecialEventsSnapshot(): List<SpecialEventEntity>

    @Query("SELECT * FROM yearbook_special_events WHERE id = :id LIMIT 1")
    suspend fun getSpecialEventById(id: String): SpecialEventEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSpecialEvent(event: SpecialEventEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSpecialEvents(events: List<SpecialEventEntity>)

    @Query("DELETE FROM yearbook_special_events WHERE id = :id")
    suspend fun deleteSpecialEvent(id: String)

    // Theme State
    @Query("SELECT * FROM yearbook_theme_state WHERE id = 'active' LIMIT 1")
    fun observeThemeState(): Flow<BirthdayThemeStateEntity?>

    @Query("SELECT * FROM yearbook_theme_state WHERE id = 'active' LIMIT 1")
    suspend fun getThemeState(): BirthdayThemeStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertThemeState(state: BirthdayThemeStateEntity)

    @Query("UPDATE yearbook_theme_state SET isActive = 0, editionId = NULL, expiresAtMillis = 0 WHERE id = 'active'")
    suspend fun clearActiveThemeState()
}

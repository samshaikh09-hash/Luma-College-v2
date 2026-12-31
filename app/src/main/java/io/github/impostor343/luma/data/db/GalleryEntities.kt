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

@Serializable
@Entity(
    tableName = "gallery_categories",
    indices = [Index(value = ["sortOrder"])]
)
data class GalleryCategoryEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String = "",
    val coverMediaId: String? = null,
    val accentHex: String = "#5E7B67",
    val sortOrder: Int = 0,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
)

@Serializable
@Entity(
    tableName = "gallery_media",
    indices = [
        Index(value = ["dateIso"]),
        Index(value = ["categoryId"]),
        Index(value = ["linkedDiaryEntryId"]),
        Index(value = ["createdAt"])
    ]
)
data class GalleryMediaEntity(
    @PrimaryKey val id: String,
    val title: String = "",
    val caption: String = "",
    val mediaType: String = "PHOTO", // "PHOTO" | "VIDEO"
    val localFilePath: String,
    val thumbnailPath: String = "",
    val mimeType: String = "image/jpeg",
    val width: Int = 0,
    val height: Int = 0,
    val durationMs: Long = 0L,
    val fileSizeBytes: Long = 0L,
    val dateIso: String,
    val timeMinutes: Int = 720,
    val categoryId: String? = null,
    val isFavorite: Boolean = false,
    val showInDiary: Boolean = false,
    val linkedDiaryEntryId: String? = null,
    val audioUri: String? = null,
    val audioTitle: String = "",
    val audioIsBuiltIn: Boolean = false,
    val audioStartMs: Long = 0L,
    val audioDurationMs: Long = 30_000L,
    val editStateJson: String = "",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
)

@Serializable
@Entity(
    tableName = "gallery_comments",
    indices = [Index(value = ["mediaId"]), Index(value = ["createdAt"])]
)
data class GalleryCommentEntity(
    @PrimaryKey val id: String,
    val mediaId: String,
    val text: String,
    val createdAt: Long = 0L
)

@Serializable
@Entity(
    tableName = "gallery_stories",
    indices = [Index(value = ["expiresAt"]), Index(value = ["createdAt"])]
)
data class GalleryStoryEntity(
    @PrimaryKey val id: String,
    val mediaId: String? = null,
    val mediaType: String = "PHOTO",
    val localFilePath: String,
    val caption: String = "",
    val audioUri: String? = null,
    val audioTitle: String = "",
    val audioIsBuiltIn: Boolean = false,
    val audioStartMs: Long = 0L,
    val audioDurationMs: Long = 15_000L,
    val createdAt: Long = 0L,
    val expiresAt: Long = 0L,
    @ColumnInfo(defaultValue = "0") val videoDurationMs: Long = 0L,
    @ColumnInfo(defaultValue = "0") val displayDurationMs: Long = 0L,
    @ColumnInfo(defaultValue = "''") val audioArtist: String = "",
    @ColumnInfo(defaultValue = "''") val audioArtPath: String = "",
    @ColumnInfo(defaultValue = "'GLASS_PILL'") val musicStyle: String = "GLASS_PILL",
    @ColumnInfo(defaultValue = "0.5") val musicX: Float = 0.5f,
    @ColumnInfo(defaultValue = "0.78") val musicY: Float = 0.78f,
    @ColumnInfo(defaultValue = "1.0") val musicScale: Float = 1.0f,
    @ColumnInfo(defaultValue = "'SOFT_BOX'") val captionStyle: String = "SOFT_BOX",
    @ColumnInfo(defaultValue = "0.5") val captionX: Float = 0.5f,
    @ColumnInfo(defaultValue = "0.22") val captionY: Float = 0.22f,
    @ColumnInfo(defaultValue = "1.0") val captionScale: Float = 1.0f,
    @ColumnInfo(defaultValue = "'#FFFFFF'") val captionColorHex: String = "#FFFFFF",
    @ColumnInfo(defaultValue = "'#0E100F'") val backgroundHex: String = "#0E100F",
    @ColumnInfo(defaultValue = "'FIT'") val fitMode: String = "FIT",
    @ColumnInfo(defaultValue = "0") val videoMuted: Boolean = false,
    @ColumnInfo(defaultValue = "''") val thumbnailPath: String = ""
)

@Serializable
@Entity(
    tableName = "gallery_highlights",
    indices = [Index(value = ["createdAt"])]
)
data class GalleryHighlightEntity(
    @PrimaryKey val id: String,
    val title: String,
    val coverStoryId: String? = null,
    val coverPath: String = "",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
)

@Serializable
@Entity(
    tableName = "gallery_highlight_items",
    indices = [Index(value = ["highlightId"]), Index(value = ["storyId"])]
)
data class GalleryHighlightItemEntity(
    @PrimaryKey val id: String,
    val highlightId: String,
    val storyId: String,
    val sortOrder: Int = 0,
    val addedAt: Long = 0L
)

@Dao
interface GalleryDao {
    // Categories
    @Query("SELECT * FROM gallery_categories ORDER BY sortOrder ASC, createdAt DESC")
    fun observeCategories(): Flow<List<GalleryCategoryEntity>>

    @Query("SELECT * FROM gallery_categories ORDER BY sortOrder ASC, createdAt DESC")
    suspend fun getAllCategoriesSnapshot(): List<GalleryCategoryEntity>

    @Query("SELECT * FROM gallery_categories WHERE id = :id LIMIT 1")
    suspend fun getCategoryById(id: String): GalleryCategoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCategory(category: GalleryCategoryEntity)

    @Query("DELETE FROM gallery_categories WHERE id = :id")
    suspend fun deleteCategoryById(id: String)

    @Query("UPDATE gallery_media SET categoryId = NULL, updatedAt = :now WHERE categoryId = :categoryId")
    suspend fun clearCategoryFromMedia(categoryId: String, now: Long)

    @Query("UPDATE gallery_categories SET coverMediaId = NULL, updatedAt = :now WHERE coverMediaId = :mediaId")
    suspend fun clearCoverMediaId(mediaId: String, now: Long)

    @Query("UPDATE gallery_categories SET coverMediaId = :coverMediaId, updatedAt = :now WHERE id = :categoryId")
    suspend fun setCategoryCover(categoryId: String, coverMediaId: String?, now: Long)

    @Query("SELECT COUNT(*) FROM gallery_media WHERE audioUri = :path")
    suspend fun countMediaUsingAudio(path: String): Int

    @Query("SELECT COUNT(*) FROM gallery_stories WHERE audioUri = :path")
    suspend fun countStoriesUsingAudio(path: String): Int

    @Query("SELECT COUNT(*) FROM gallery_stories WHERE audioArtPath = :path")
    suspend fun countStoriesUsingAudioArt(path: String): Int

    @Query("SELECT * FROM gallery_highlights WHERE coverStoryId = :storyId")
    suspend fun getHighlightsByCoverStory(storyId: String): List<GalleryHighlightEntity>

    @Query("SELECT * FROM gallery_highlight_items WHERE highlightId = :highlightId ORDER BY sortOrder ASC, addedAt ASC")
    suspend fun getHighlightItemsForHighlight(highlightId: String): List<GalleryHighlightItemEntity>

    // Media
    @Query("SELECT * FROM gallery_media ORDER BY dateIso DESC, timeMinutes DESC, createdAt DESC")
    fun observeAllMedia(): Flow<List<GalleryMediaEntity>>

    @Query("SELECT * FROM gallery_media ORDER BY dateIso DESC, timeMinutes DESC, createdAt DESC")
    suspend fun getAllMediaSnapshot(): List<GalleryMediaEntity>

    @Query("SELECT * FROM gallery_media WHERE id = :id LIMIT 1")
    suspend fun getMediaById(id: String): GalleryMediaEntity?

    @Query("SELECT * FROM gallery_media WHERE linkedDiaryEntryId = :diaryEntryId")
    suspend fun getMediaForDiaryEntry(diaryEntryId: String): List<GalleryMediaEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMedia(media: GalleryMediaEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMediaAll(items: List<GalleryMediaEntity>)

    @Query("DELETE FROM gallery_media WHERE id = :id")
    suspend fun deleteMediaById(id: String)

    @Query("UPDATE gallery_media SET categoryId = :categoryId, updatedAt = :now WHERE id IN (:ids)")
    suspend fun assignCategoryBatch(ids: List<String>, categoryId: String?, now: Long)

    @Query("UPDATE gallery_media SET isFavorite = :favorite, updatedAt = :now WHERE id IN (:ids)")
    suspend fun setFavoriteBatch(ids: List<String>, favorite: Boolean, now: Long)

    @Query("UPDATE gallery_media SET linkedDiaryEntryId = NULL, showInDiary = 0, updatedAt = :now WHERE linkedDiaryEntryId = :diaryEntryId")
    suspend fun unlinkDiaryEntry(diaryEntryId: String, now: Long)

    // Comments
    @Query("SELECT * FROM gallery_comments ORDER BY createdAt ASC")
    fun observeAllComments(): Flow<List<GalleryCommentEntity>>

    @Query("SELECT * FROM gallery_comments WHERE mediaId = :mediaId ORDER BY createdAt ASC")
    suspend fun getCommentsForMedia(mediaId: String): List<GalleryCommentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertComment(comment: GalleryCommentEntity)

    @Query("DELETE FROM gallery_comments WHERE id = :id")
    suspend fun deleteCommentById(id: String)

    @Query("DELETE FROM gallery_comments WHERE mediaId = :mediaId")
    suspend fun deleteCommentsForMedia(mediaId: String)

    // Stories
    @Query("SELECT * FROM gallery_stories ORDER BY createdAt DESC")
    fun observeAllStories(): Flow<List<GalleryStoryEntity>>

    @Query("SELECT * FROM gallery_stories WHERE id = :id LIMIT 1")
    suspend fun getStoryById(id: String): GalleryStoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStory(story: GalleryStoryEntity)

    @Query("DELETE FROM gallery_stories WHERE id = :id")
    suspend fun deleteStoryById(id: String)

    // Highlights
    @Query("SELECT * FROM gallery_highlights ORDER BY updatedAt DESC, createdAt DESC")
    fun observeHighlights(): Flow<List<GalleryHighlightEntity>>

    @Query("SELECT * FROM gallery_highlights WHERE id = :id LIMIT 1")
    suspend fun getHighlightById(id: String): GalleryHighlightEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHighlight(highlight: GalleryHighlightEntity)

    @Query("DELETE FROM gallery_highlights WHERE id = :id")
    suspend fun deleteHighlightById(id: String)

    // Highlight Items
    @Query("SELECT * FROM gallery_highlight_items ORDER BY sortOrder ASC, addedAt ASC")
    fun observeHighlightItems(): Flow<List<GalleryHighlightItemEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHighlightItem(item: GalleryHighlightItemEntity)

    @Query("DELETE FROM gallery_highlight_items WHERE highlightId = :highlightId AND storyId = :storyId")
    suspend fun removeStoryFromHighlight(highlightId: String, storyId: String)

    @Query("DELETE FROM gallery_highlight_items WHERE highlightId = :highlightId")
    suspend fun deleteItemsForHighlight(highlightId: String)

    @Query("DELETE FROM gallery_highlight_items WHERE storyId = :storyId")
    suspend fun deleteHighlightLinksForStory(storyId: String)
}

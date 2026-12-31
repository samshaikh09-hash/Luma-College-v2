package io.github.impostor343.luma.sync

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Exact LumaMediaSyncBundle JSON Schema v2 shared between Luma Calendar and Luma Media.
 */
@Serializable
data class LumaMediaSyncBundle(
    val schemaVersion: Int = LumaMediaSyncContract.SCHEMA_VERSION,
    val sourcePackage: String = LumaMediaSyncContract.LUMA_CALENDAR_PACKAGE,
    val exportedAt: Long = System.currentTimeMillis(),
    val reviews: List<SyncMediaReviewDto> = emptyList(),
    val series: List<SyncSeriesDto> = emptyList(),
    val topLists: List<SyncTopListDto> = emptyList(),
    val topListItems: List<SyncTopListItemDto> = emptyList(),
    val favouriteMoments: List<SyncFavouriteMomentDto> = emptyList(),
    val plannedMediaEvents: List<SyncPlannedMediaEventDto> = emptyList(),
    val scoreLogs: List<SyncScoreLogDto> = emptyList(),
    val tombstones: List<SyncTombstoneDto> = emptyList()
)

@Serializable
data class SyncMediaReviewDto(
    val id: String = "",
    val title: String = "",
    val category: String = "MOVIES",
    val customCategory: String = "",
    val dateIso: String = "",
    val rating: Float = 0f,
    val writtenReview: String = "",
    val goodThings: String = "",
    val badThings: String = "",
    val tagsCsv: String = "",
    val description: String = "",
    val coverUri: String? = null,
    val coverImageBase64: String? = null,
    val episodeRef: String = "",
    val seriesId: String? = null,
    val personalNotes: String = "",
    val genre: String = "",
    val emotionalReaction: String = "",
    val favouriteMoments: String = "",
    val sourceEventId: String? = null,
    val sourceFreestyleId: String? = null,
    val trackCompletion: Boolean = false,
    val isCompleted: Boolean = true,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
)

@Serializable
data class SyncSeriesDto(
    val id: String = "",
    val title: String = "",
    val seasonEpisodesCsv: String = "",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
)

@Serializable
data class SyncTopListDto(
    val id: String = "",
    val title: String = "",
    val category: String = "ALL",
    val subtitle: String = "",
    val accentHex: String = "#4F46E5",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
)

@Serializable
data class SyncTopListItemDto(
    val id: String = "",
    val listId: String = "",
    val title: String = "",
    val subtitle: String = "",
    val note: String = "",
    val rating: Float = 0f,
    val reviewId: String? = null,
    val sortOrder: Int = 0,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
)

@Serializable
data class SyncFavouriteMomentDto(
    val id: String = "",
    val mediaId: String = "",
    val reviewId: String? = null,
    val timestampMs: Long = 0L,
    val note: String = "",
    val durationAtSaveMs: Long = 0L,
    val createdAt: Long = 0L
)

@Serializable
data class SyncPlannedMediaEventDto(
    val id: String = "",
    val title: String = "",
    val category: String = "MOVIE",
    val dateIso: String = "",
    val startMinutes: Int? = null,
    val endMinutes: Int? = null,
    val isCompleted: Boolean = false,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val seriesId: String? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val episodeTitle: String? = null,
    val notes: String? = null
)

typealias SyncPlannedEventDto = SyncPlannedMediaEventDto

@Serializable
data class SyncScoreLogDto(
    val id: String = "",
    val reviewId: String? = null,
    val mediaId: String = "",
    val title: String = "",
    val category: String = "MOVIES",
    val dateIso: String = "",
    val startMinuteOfDay: Int = 0,
    val durationMinutes: Int = 0,
    val scoredMinutes: Int = 0,
    val wasPlanned: Boolean = false,
    val matchedEventId: String? = null,
    val pointsDelta: Double = 0.0,
    val dailyScoreImpactPct: Double = 0.0,
    val explanation: String = "",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
)

@Serializable
data class SyncTombstoneDto(
    val kind: String = "",
    val id: String = "",
    val deletedAt: Long = 0L
)

object LumaMediaSyncCodec {
    @OptIn(ExperimentalSerializationApi::class)
    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
        coerceInputValues = true
        explicitNulls = false
    }

    fun encode(bundle: LumaMediaSyncBundle): String = json.encodeToString(bundle)

    fun decode(rawJson: String): Result<LumaMediaSyncBundle> = runCatching {
        val parsed = json.decodeFromString<LumaMediaSyncBundle>(rawJson)
        require(LumaMediaSyncContract.isSupportedSchemaVersion(parsed.schemaVersion)) {
            "Unsupported LumaMediaSyncBundle schemaVersion=${parsed.schemaVersion}"
        }
        parsed
    }
}

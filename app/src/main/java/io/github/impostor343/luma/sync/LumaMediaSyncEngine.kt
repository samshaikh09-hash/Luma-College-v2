package io.github.impostor343.luma.sync

import androidx.room.withTransaction
import io.github.impostor343.luma.data.db.CalendarEventEntity
import io.github.impostor343.luma.data.db.FreestyleLogEntity
import io.github.impostor343.luma.data.db.LumaDatabase
import io.github.impostor343.luma.data.db.MediaFavouriteMomentEntity
import io.github.impostor343.luma.data.db.MediaSyncTombstoneEntity
import io.github.impostor343.luma.data.db.MediaWatchScoreLogEntity
import io.github.impostor343.luma.data.db.PersonalTopListEntity
import io.github.impostor343.luma.data.db.PersonalTopListItemEntity
import io.github.impostor343.luma.data.db.ReviewEntity
import io.github.impostor343.luma.data.db.SeriesEntity
import io.github.impostor343.luma.data.model.EventCategory
import io.github.impostor343.luma.data.model.FreestyleActivityType
import io.github.impostor343.luma.data.model.ReviewCategory
import io.github.impostor343.luma.domain.LumaTime
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

data class LocalMediaSyncSnapshot(
    val reviews: List<ReviewEntity> = emptyList(),
    val series: List<SeriesEntity> = emptyList(),
    val topLists: List<PersonalTopListEntity> = emptyList(),
    val topListItems: List<PersonalTopListItemEntity> = emptyList(),
    val favouriteMoments: List<MediaFavouriteMomentEntity> = emptyList(),
    val events: List<CalendarEventEntity> = emptyList(),
    val freestyleLogs: List<FreestyleLogEntity> = emptyList(),
    val scoreLogs: List<MediaWatchScoreLogEntity> = emptyList(),
    val tombstones: List<MediaSyncTombstoneEntity> = emptyList()
)

data class MediaSyncMergeStats(
    val added: Int = 0,
    val updated: Int = 0,
    val deleted: Int = 0,
    val skipped: Int = 0,
    val conflicts: Int = 0
) {
    val totalChanged: Int get() = added + updated + deleted
}

data class MediaSyncMergePlan(
    val reviewsToUpsert: List<ReviewEntity> = emptyList(),
    val reviewIdsToDelete: Set<String> = emptySet(),
    val seriesToUpsert: List<SeriesEntity> = emptyList(),
    val seriesIdsToDelete: Set<String> = emptySet(),
    val topListsToUpsert: List<PersonalTopListEntity> = emptyList(),
    val topListIdsToDelete: Set<String> = emptySet(),
    val topListItemsToUpsert: List<PersonalTopListItemEntity> = emptyList(),
    val topListItemIdsToDelete: Set<String> = emptySet(),
    val momentsToUpsert: List<MediaFavouriteMomentEntity> = emptyList(),
    val momentIdsToDelete: Set<String> = emptySet(),
    val eventsToUpsert: List<CalendarEventEntity> = emptyList(),
    val eventIdsToDelete: Set<String> = emptySet(),
    val freestyleLogsToUpsert: List<FreestyleLogEntity> = emptyList(),
    val freestyleLogIdsToDelete: Set<String> = emptySet(),
    val scoreLogsToUpsert: List<MediaWatchScoreLogEntity> = emptyList(),
    val scoreLogIdsToDelete: Set<String> = emptySet(),
    val tombstonesToUpsert: List<MediaSyncTombstoneEntity> = emptyList(),
    val tombstoneKeysToDelete: Set<String> = emptySet(),
    val stats: MediaSyncMergeStats = MediaSyncMergeStats()
)

/**
 * Pure Last-Write-Wins (LWW) export & merge engine for Luma Calendar <-> Luma Media sync.
 * Keeps all conflict resolution, tombstone rules, planned-event windowing, and score-log
 * integration deterministic and directly JVM-testable.
 */
object LumaMediaSyncEngine {
    const val PLANNED_PAST_DAYS = 30L
    const val SCORE_LOG_FREESTYLE_PREFIX = "lm_score_"

    private val SXXEXX_ANY_REGEX = Regex("""(?i)\bS(\d{1,2})\s*E(\d{1,3})\b(?:\s*[-:]\s*(.+))?""")
    private val SEASON_EP_REGEX = Regex("""(?i)\bSeason\s+(\d{1,2})\s*(?:[,•\-]?\s*)?Episode\s+(\d{1,3})\b(?:\s*[-:]\s*(.+))?""")

    private data class ResolvedSeriesEpisodeMeta(
        val seriesId: String? = null,
        val seasonNumber: Int? = null,
        val episodeNumber: Int? = null,
        val episodeTitle: String? = null
    )

    private fun resolveSeriesEpisodeMeta(
        event: CalendarEventEntity,
        allSeries: List<SeriesEntity>,
        seriesTitleLookup: Map<String, SeriesEntity>
    ): ResolvedSeriesEpisodeMeta {
        val explicitSeriesId = event.mediaSeriesId?.trim()?.takeIf { it.isNotBlank() }
        val explicitSeason = event.mediaSeasonNumber?.takeIf { it > 0 }
        val explicitEpisode = event.mediaEpisodeNumber?.takeIf { it > 0 }
        val explicitEpTitle = event.mediaEpisodeTitle?.trim()?.takeIf { it.isNotBlank() }

        val titleText = event.title.trim()
        val descText = event.description.trim()
        val match = SXXEXX_ANY_REGEX.find(titleText)
            ?: SEASON_EP_REGEX.find(titleText)
            ?: SXXEXX_ANY_REGEX.find(descText)
            ?: SEASON_EP_REGEX.find(descText)

        val parsedSeason = explicitSeason ?: match?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it > 0 }
        val parsedEpisode = explicitEpisode ?: match?.groupValues?.getOrNull(2)?.toIntOrNull()?.takeIf { it > 0 }
        val parsedEpTitle = explicitEpTitle ?: match?.groupValues?.getOrNull(3)?.trim()
            ?.takeIf { it.isNotBlank() && !it.startsWith("(", ignoreCase = true) }

        val resolvedSeriesId = explicitSeriesId ?: run {
            val cleanedTitle = titleText
                .replace(Regex("""(?i)^watch\s+"""), "")
                .replace(SXXEXX_ANY_REGEX, "")
                .replace(SEASON_EP_REGEX, "")
                .trim(' ', '-', ':', '•')
                .lowercase(Locale.US)
            seriesTitleLookup[cleanedTitle]?.id
                ?: allSeries.firstOrNull { s ->
                    val normS = s.title.trim().lowercase(Locale.US)
                    normS.isNotBlank() && (cleanedTitle == normS || titleText.lowercase(Locale.US).contains(normS))
                }?.id
        }

        return ResolvedSeriesEpisodeMeta(
            seriesId = resolvedSeriesId,
            seasonNumber = parsedSeason,
            episodeNumber = parsedEpisode,
            episodeTitle = parsedEpTitle
        )
    }

    fun decodePushPayloadOrEmpty(rawJson: String?): LumaMediaSyncBundle {
        val trimmed = rawJson?.trim().orEmpty()
        if (trimmed.isBlank() || trimmed == "{}") {
            return LumaMediaSyncBundle()
        }
        return LumaMediaSyncCodec.decode(trimmed).getOrElse { LumaMediaSyncBundle() }
    }

    fun isSyncableReviewCategory(category: String): Boolean {
        val norm = category.trim().uppercase(Locale.US)
        return norm == ReviewCategory.MOVIES.name ||
            norm == ReviewCategory.SERIES.name ||
            norm == ReviewCategory.CUSTOM.name ||
            norm == "MOVIE"
    }

    fun isSyncableMediaEventCategory(category: String): Boolean {
        val norm = category.trim().uppercase(Locale.US)
        return norm == EventCategory.MOVIE.name ||
            norm == EventCategory.SERIES.name ||
            norm == "MOVIES"
    }

    fun normalizeReviewCategory(category: String): String {
        return when (category.trim().uppercase(Locale.US)) {
            "MOVIE", "MOVIES" -> ReviewCategory.MOVIES.name
            "SERIES" -> ReviewCategory.SERIES.name
            "CUSTOM", "OTHERS" -> ReviewCategory.CUSTOM.name
            else -> ReviewCategory.entries.firstOrNull {
                it.name.equals(category.trim(), ignoreCase = true)
            }?.name ?: ReviewCategory.CUSTOM.name
        }
    }

    private val GENERIC_MEDIA_TITLES = setOf(
        "movie", "movies", "watch movie", "watch movies", "movie night", "movie time",
        "movie session", "film", "films", "cinema", "free movie", "any movie",
        "series", "tv", "tv show", "tv series", "watch series", "show", "shows",
        "episode", "episodes", "binge", "binge watch", "binge session", "series night",
        "series time", "series session", "watch", "watching", "watch session",
        "media", "media session", "anime", "movie / series", "movie/series",
        "movies / series", "movies/series", "movie or series", "unassigned"
    )

    private val GENERIC_MEDIA_TITLE_REGEX = Regex(
        """^(?:(?:watch(?:ing)?|planned|free|random|any)\s+)*(?:a\s+|an\s+)?(?:movie|movies|film|cinema|series|tv\s*show|tv\s*series|show|episode|binge|anime|media)(?:\s+(?:night|time|session|block|slot|marathon|binge|unassigned))?$"""
    )

    private val LEADING_WATCH_REGEX = Regex("""^(?:watch(?:ing)?|planned)\s+""")
    private val NON_ALNUM_SPACE_REGEX = Regex("""[^a-z0-9\s/]+""")
    private val MULTI_SPACE_REGEX = Regex("""\s+""")

    private fun normalizeMediaTitle(raw: String): String {
        return raw
            .trim()
            .lowercase(Locale.US)
            .replace(NON_ALNUM_SPACE_REGEX, " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
    }

    private fun stripEpisodeAndWatchDecorators(raw: String): String {
        return raw
            .trim()
            .replace(SXXEXX_ANY_REGEX, "")
            .replace(SEASON_EP_REGEX, "")
            .lowercase(Locale.US)
            .replace(LEADING_WATCH_REGEX, "")
            .replace(NON_ALNUM_SPACE_REGEX, " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
    }

    private fun mediaTitlesMatch(eventTitle: String, watchedTitle: String): Boolean {
        val evNorm = stripEpisodeAndWatchDecorators(eventTitle)
        val wNorm = stripEpisodeAndWatchDecorators(watchedTitle)
        if (evNorm.isBlank() || wNorm.isBlank()) return false
        if (evNorm == wNorm) return true
        // Allow series/franchise prefix or word-boundary containment (e.g. "Watch Severance" <-> "Severance S02E02")
        val shorter = if (evNorm.length <= wNorm.length) evNorm else wNorm
        val longer = if (evNorm.length <= wNorm.length) wNorm else evNorm
        if (shorter.length < 3) return false
        val boundaryRegex = Regex("""(?:^|\s)${Regex.escape(shorter)}(?:\s|$)""")
        return boundaryRegex.containsMatchIn(longer)
    }

    /**
     * Returns true when a planned MOVIE/SERIES calendar event has no specific title/series assigned
     * (e.g., blank title, "Movie", "Movie Night", "Series", "Watch Series", "Movie / Series", etc.).
     */
    fun isGenericUnassignedMediaEvent(event: CalendarEventEntity): Boolean {
        if (!event.mediaSeriesId.isNullOrBlank()) return false
        if (event.mediaSeasonNumber != null && event.mediaSeasonNumber > 0) return false
        if (event.mediaEpisodeNumber != null && event.mediaEpisodeNumber > 0) return false
        val norm = normalizeMediaTitle(event.title)
        if (norm.isBlank()) return true
        if (norm in GENERIC_MEDIA_TITLES) return true
        return GENERIC_MEDIA_TITLE_REGEX.matches(norm)
    }

    private fun overlapMinutes(aStart: Int, aEnd: Int, bStart: Int, bEnd: Int): Int {
        return (minOf(aEnd, bEnd) - maxOf(aStart, bStart)).coerceAtLeast(0)
    }

    /**
     * Fallback matcher when an incoming Luma Media score log arrives with `wasPlanned = false`
     * (or a blank `matchedEventId`).
     *
     * Priority:
     * 1. Timed overlapping event of matching category whose title/series matches the watched media.
     * 2. Timed overlapping generic/unassigned event of matching category (supports multi-episode
     *    watches inside a single multi-hour block by NOT excluding already-completed events).
     * 3. All-day (`startTimeMinutes == null`) matching-title event on the same date.
     * 4. All-day generic/unassigned event on the same date.
     *
     * Specifically named slots for a *different* movie/series are never hijacked.
     */
    fun findMatchingPlannedMediaEvent(
        score: MediaWatchScoreLogEntity,
        events: Collection<CalendarEventEntity>
    ): CalendarEventEntity? {
        if (!isSyncableMediaEventCategory(score.category)) return null
        val targetCategory = normalizeEventCategory(score.category)
        val watchStart = score.startMinuteOfDay.coerceIn(0, 1439)
        val watchEnd = (watchStart + score.durationMinutes.coerceAtLeast(1)).coerceAtMost(1440)

        val candidates = events.filter { ev ->
            ev.dateIso == score.dateIso &&
                isSyncableMediaEventCategory(ev.category) &&
                normalizeEventCategory(ev.category) == targetCategory
        }
        if (candidates.isEmpty()) return null

        val timedTitleMatches = mutableListOf<Pair<CalendarEventEntity, Int>>()
        val timedGenericMatches = mutableListOf<Pair<CalendarEventEntity, Int>>()
        val allDayTitleMatches = mutableListOf<CalendarEventEntity>()
        val allDayGenericMatches = mutableListOf<CalendarEventEntity>()

        for (ev in candidates) {
            val isGeneric = isGenericUnassignedMediaEvent(ev)
            val isTitleMatch = !isGeneric && mediaTitlesMatch(ev.title, score.title)
            val start = ev.startTimeMinutes
            if (start != null) {
                val evStart = start.coerceIn(0, 1439)
                val evEnd = ev.endTimeMinutes?.takeIf { it > evStart }?.coerceAtMost(1440)
                    ?: (evStart + 120).coerceAtMost(1440)
                val overlap = overlapMinutes(watchStart, watchEnd, evStart, evEnd)
                if (overlap > 0) {
                    if (isTitleMatch) {
                        timedTitleMatches += ev to overlap
                    } else if (isGeneric) {
                        timedGenericMatches += ev to overlap
                    }
                }
            } else {
                if (isTitleMatch) {
                    allDayTitleMatches += ev
                } else if (isGeneric) {
                    allDayGenericMatches += ev
                }
            }
        }

        val comparator = compareByDescending<Pair<CalendarEventEntity, Int>> { !it.first.isCompleted }
            .thenByDescending { it.second }
            .thenBy { it.first.startTimeMinutes ?: Int.MAX_VALUE }

        timedTitleMatches.sortedWith(comparator).firstOrNull()?.first?.let { return it }
        timedGenericMatches.sortedWith(comparator).firstOrNull()?.first?.let { return it }
        allDayTitleMatches.sortedBy { it.isCompleted }.firstOrNull()?.let { return it }
        return allDayGenericMatches.sortedBy { it.isCompleted }.firstOrNull()
    }

    fun normalizeEventCategory(category: String): String {
        return when (category.trim().uppercase(Locale.US)) {
            "MOVIE", "MOVIES" -> EventCategory.MOVIE.name
            "SERIES" -> EventCategory.SERIES.name
            else -> EventCategory.MOVIE.name
        }
    }

    fun buildOutboundSnapshot(
        local: LocalMediaSyncSnapshot,
        today: LocalDate,
        sinceUpdatedAt: Long = 0L,
        nowMillis: Long = System.currentTimeMillis(),
        coverEncoder: (String?) -> String? = { null }
    ): LumaMediaSyncBundle {
        val windowStart = today.minusDays(PLANNED_PAST_DAYS).toString()

        val reviewsDto = local.reviews
            .filter { isSyncableReviewCategory(it.category) }
            .filter {
                val ts = if (it.updatedAt > 0L) it.updatedAt else it.createdAt
                sinceUpdatedAt <= 0L || ts >= sinceUpdatedAt || ts == 0L
            }
            .map { r ->
                val safeCreated = if (r.createdAt > 0L) r.createdAt else nowMillis
                val safeUpdated = if (r.updatedAt > 0L) r.updatedAt else safeCreated
                SyncMediaReviewDto(
                    id = r.id,
                    title = r.title,
                    category = normalizeReviewCategory(r.category),
                    customCategory = r.customCategory,
                    dateIso = r.dateIso,
                    rating = r.rating,
                    writtenReview = r.writtenReview,
                    goodThings = r.goodThings,
                    badThings = r.badThings,
                    tagsCsv = r.tagsCsv,
                    description = r.description,
                    coverUri = r.coverUri,
                    coverImageBase64 = coverEncoder(r.coverUri),
                    episodeRef = r.episodeRef,
                    seriesId = r.seriesId,
                    personalNotes = r.personalNotes,
                    genre = r.genre,
                    emotionalReaction = r.emotionalReaction,
                    favouriteMoments = r.favouriteMoments,
                    sourceEventId = r.sourceEventId,
                    sourceFreestyleId = r.sourceFreestyleId,
                    trackCompletion = r.trackCompletion,
                    isCompleted = r.isCompleted,
                    createdAt = safeCreated,
                    updatedAt = safeUpdated
                )
            }

        val seriesDto = local.series
            .filter {
                val ts = if (it.updatedAt > 0L) it.updatedAt else it.createdAt
                sinceUpdatedAt <= 0L || ts >= sinceUpdatedAt || ts == 0L
            }
            .map { s ->
                val safeCreated = if (s.createdAt > 0L) s.createdAt else nowMillis
                val safeUpdated = if (s.updatedAt > 0L) s.updatedAt else safeCreated
                SyncSeriesDto(
                    id = s.id,
                    title = s.title,
                    seasonEpisodesCsv = s.seasonEpisodesCsv,
                    createdAt = safeCreated,
                    updatedAt = safeUpdated
                )
            }

        val topListsDto = local.topLists
            .filter {
                val ts = if (it.updatedAt > 0L) it.updatedAt else it.createdAt
                sinceUpdatedAt <= 0L || ts >= sinceUpdatedAt || ts == 0L
            }
            .map { l ->
                val safeCreated = if (l.createdAt > 0L) l.createdAt else nowMillis
                val safeUpdated = if (l.updatedAt > 0L) l.updatedAt else safeCreated
                SyncTopListDto(
                    id = l.id,
                    title = l.title,
                    category = l.categoryScope,
                    subtitle = l.description,
                    accentHex = l.accentHex,
                    createdAt = safeCreated,
                    updatedAt = safeUpdated
                )
            }

        val topListItemsDto = local.topListItems
            .filter { sinceUpdatedAt <= 0L || maxOf(it.updatedAt, it.addedAt) >= sinceUpdatedAt }
            .map { item ->
                SyncTopListItemDto(
                    id = item.id,
                    listId = item.listId,
                    title = item.title,
                    subtitle = item.subtitle,
                    note = item.note,
                    rating = item.rating,
                    reviewId = item.refId,
                    sortOrder = item.rankOrder,
                    createdAt = item.addedAt,
                    updatedAt = if (item.updatedAt > 0L) item.updatedAt else item.addedAt
                )
            }

        val momentsDto = local.favouriteMoments
            .filter { sinceUpdatedAt <= 0L || it.createdAt >= sinceUpdatedAt }
            .map { m ->
                SyncFavouriteMomentDto(
                    id = m.id,
                    mediaId = m.mediaId,
                    reviewId = m.reviewId,
                    timestampMs = m.timestampMs,
                    note = m.note,
                    durationAtSaveMs = m.durationAtSaveMs,
                    createdAt = m.createdAt
                )
            }

        val todayStr = today.toString()
        val seriesTitleLookup = local.series.associateBy { it.title.trim().lowercase(Locale.US) }

        val plannedEventsDto = local.events
            .asSequence()
            .filter { isSyncableMediaEventCategory(it.category) }
            .filter { it.dateIso.isNotBlank() }
            .filter { it.dateIso >= windowStart } // includes recent past (-30d) + ALL today and future scheduled events
            .filter {
                val ts = if (it.updatedAt > 0L) it.updatedAt else it.createdAt
                sinceUpdatedAt <= 0L ||
                    (!it.isCompleted && it.dateIso >= todayStr) ||
                    ts >= sinceUpdatedAt ||
                    ts == 0L
            }
            .map { e ->
                val safeUpdated = if (e.updatedAt > 0L) e.updatedAt else e.createdAt.takeIf { it > 0L } ?: nowMillis
                val safeCreated = if (e.createdAt > 0L) e.createdAt else safeUpdated
                val normCategory = normalizeEventCategory(e.category)
                val normalizedStart = e.startTimeMinutes?.coerceIn(0, 1439)
                val normalizedEnd = e.endTimeMinutes?.coerceIn(0, 1439)
                val episodeMeta = if (normCategory == EventCategory.SERIES.name) {
                    resolveSeriesEpisodeMeta(e, local.series, seriesTitleLookup)
                } else {
                    ResolvedSeriesEpisodeMeta()
                }
                SyncPlannedMediaEventDto(
                    id = e.id,
                    title = e.title,
                    category = normCategory,
                    dateIso = e.dateIso,
                    startMinutes = normalizedStart,
                    endMinutes = normalizedEnd,
                    isCompleted = e.isCompleted,
                    createdAt = safeCreated,
                    updatedAt = safeUpdated,
                    seriesId = episodeMeta.seriesId,
                    seasonNumber = episodeMeta.seasonNumber,
                    episodeNumber = episodeMeta.episodeNumber,
                    episodeTitle = episodeMeta.episodeTitle,
                    notes = e.description.trim().takeIf { it.isNotBlank() }
                )
            }
            .sortedWith(
                compareBy<SyncPlannedMediaEventDto>(
                    { it.dateIso },
                    { it.startMinutes ?: Int.MAX_VALUE },
                    { it.endMinutes ?: Int.MAX_VALUE },
                    { it.title.lowercase(Locale.US) },
                    { it.id }
                )
            )
            .toList()

        val scoreLogsDto = local.scoreLogs
            .filter { sinceUpdatedAt <= 0L || it.updatedAt >= sinceUpdatedAt }
            .map { s ->
                SyncScoreLogDto(
                    id = s.id,
                    reviewId = s.reviewId,
                    mediaId = s.mediaId,
                    title = s.title,
                    category = s.category,
                    dateIso = s.dateIso,
                    startMinuteOfDay = s.startMinuteOfDay,
                    durationMinutes = s.durationMinutes,
                    scoredMinutes = s.scoredMinutes,
                    wasPlanned = s.wasPlanned,
                    matchedEventId = s.matchedEventId,
                    pointsDelta = s.pointsDelta,
                    dailyScoreImpactPct = s.dailyScoreImpactPct,
                    explanation = s.explanation,
                    createdAt = s.createdAt,
                    updatedAt = s.updatedAt
                )
            }

        val tombstonesDto = local.tombstones
            .filter { sinceUpdatedAt <= 0L || it.deletedAt >= sinceUpdatedAt }
            .map { t ->
                SyncTombstoneDto(
                    kind = t.kind,
                    id = t.entityId,
                    deletedAt = t.deletedAt
                )
            }

        return LumaMediaSyncBundle(
            schemaVersion = LumaMediaSyncContract.SCHEMA_VERSION,
            sourcePackage = LumaMediaSyncContract.LUMA_CALENDAR_PACKAGE,
            exportedAt = nowMillis,
            reviews = reviewsDto,
            series = seriesDto,
            topLists = topListsDto,
            topListItems = topListItemsDto,
            favouriteMoments = momentsDto,
            plannedMediaEvents = plannedEventsDto,
            scoreLogs = scoreLogsDto,
            tombstones = tombstonesDto
        )
    }

    /**
     * Performs an idempotent Last-Write-Wins (LWW) merge of [incoming] against [local].
     */
    fun computeMerge(
        local: LocalMediaSyncSnapshot,
        incoming: LumaMediaSyncBundle,
        coverDecoder: (reviewId: String, base64: String?) -> String? = { _, _ -> null },
        zone: ZoneId = LumaTime.zone(),
        nowMillis: Long = System.currentTimeMillis()
    ): MediaSyncMergePlan {
        var added = 0
        var updated = 0
        var deleted = 0
        var skipped = 0
        var conflicts = 0

        val reviewsMap = local.reviews.associateBy { it.id }.toMutableMap()
        val seriesMap = local.series.associateBy { it.id }.toMutableMap()
        val topListsMap = local.topLists.associateBy { it.id }.toMutableMap()
        val topListItemsMap = local.topListItems.associateBy { it.id }.toMutableMap()
        val momentsMap = local.favouriteMoments.associateBy { it.id }.toMutableMap()
        val eventsMap = local.events.associateBy { it.id }.toMutableMap()
        val scoreLogsMap = local.scoreLogs.associateBy { it.id }.toMutableMap()
        val tombstonesMap = local.tombstones.associateBy { it.compositeKey }.toMutableMap()

        val reviewsToUpsert = LinkedHashMap<String, ReviewEntity>()
        val reviewIdsToDelete = linkedSetOf<String>()
        val seriesToUpsert = LinkedHashMap<String, SeriesEntity>()
        val seriesIdsToDelete = linkedSetOf<String>()
        val topListsToUpsert = LinkedHashMap<String, PersonalTopListEntity>()
        val topListIdsToDelete = linkedSetOf<String>()
        val topListItemsToUpsert = LinkedHashMap<String, PersonalTopListItemEntity>()
        val topListItemIdsToDelete = linkedSetOf<String>()
        val momentsToUpsert = LinkedHashMap<String, MediaFavouriteMomentEntity>()
        val momentIdsToDelete = linkedSetOf<String>()
        val eventsToUpsert = LinkedHashMap<String, CalendarEventEntity>()
        val eventIdsToDelete = linkedSetOf<String>()
        val freestyleLogsToUpsert = LinkedHashMap<String, FreestyleLogEntity>()
        val freestyleLogIdsToDelete = linkedSetOf<String>()
        val scoreLogsToUpsert = LinkedHashMap<String, MediaWatchScoreLogEntity>()
        val scoreLogIdsToDelete = linkedSetOf<String>()
        val tombstonesToUpsert = LinkedHashMap<String, MediaSyncTombstoneEntity>()
        val tombstoneKeysToDelete = linkedSetOf<String>()

        fun recordTombstone(kind: String, id: String, deletedAt: Long) {
            val normKind = kind.trim().uppercase(Locale.US)
            val key = MediaSyncTombstoneEntity.keyOf(normKind, id)
            val existing = tombstonesMap[key]
            if (existing == null || deletedAt > existing.deletedAt) {
                val entity = MediaSyncTombstoneEntity(key, normKind, id, deletedAt)
                tombstonesMap[key] = entity
                tombstonesToUpsert[key] = entity
            }
        }

        // 1. Apply incoming tombstones first (only delete when deletedAt >= local.updatedAt)
        incoming.tombstones.forEach { t ->
            val kind = t.kind.trim().uppercase(Locale.US)
            if (t.id.isBlank()) return@forEach
            when (kind) {
                LumaMediaSyncContract.TOMBSTONE_REVIEW -> {
                    val localRow = reviewsMap[t.id]
                    if (localRow == null) {
                        recordTombstone(kind, t.id, t.deletedAt)
                        skipped++
                    } else if (t.deletedAt >= localRow.updatedAt) {
                        reviewsMap.remove(t.id)
                        reviewIdsToDelete += t.id
                        recordTombstone(kind, t.id, t.deletedAt)
                        deleted++
                    } else {
                        conflicts++
                        skipped++
                    }
                }
                LumaMediaSyncContract.TOMBSTONE_SERIES -> {
                    val localRow = seriesMap[t.id]
                    if (localRow == null) {
                        recordTombstone(kind, t.id, t.deletedAt)
                        skipped++
                    } else if (t.deletedAt >= localRow.updatedAt) {
                        seriesMap.remove(t.id)
                        seriesIdsToDelete += t.id
                        recordTombstone(kind, t.id, t.deletedAt)
                        deleted++
                    } else {
                        conflicts++
                        skipped++
                    }
                }
                LumaMediaSyncContract.TOMBSTONE_TOP_LIST -> {
                    val localRow = topListsMap[t.id]
                    if (localRow == null) {
                        recordTombstone(kind, t.id, t.deletedAt)
                        skipped++
                    } else if (t.deletedAt >= localRow.updatedAt) {
                        topListsMap.remove(t.id)
                        topListIdsToDelete += t.id
                        topListItemsMap.values.filter { it.listId == t.id }.forEach { child ->
                            topListItemIdsToDelete += child.id
                        }
                        recordTombstone(kind, t.id, t.deletedAt)
                        deleted++
                    } else {
                        conflicts++
                        skipped++
                    }
                }
                LumaMediaSyncContract.TOMBSTONE_TOP_LIST_ITEM -> {
                    val localRow = topListItemsMap[t.id]
                    val localTs = localRow?.let { maxOf(it.updatedAt, it.addedAt) } ?: 0L
                    if (localRow == null) {
                        recordTombstone(kind, t.id, t.deletedAt)
                        skipped++
                    } else if (t.deletedAt >= localTs) {
                        topListItemsMap.remove(t.id)
                        topListItemIdsToDelete += t.id
                        recordTombstone(kind, t.id, t.deletedAt)
                        deleted++
                    } else {
                        conflicts++
                        skipped++
                    }
                }
                LumaMediaSyncContract.TOMBSTONE_MOMENT -> {
                    val localRow = momentsMap[t.id]
                    if (localRow == null) {
                        recordTombstone(kind, t.id, t.deletedAt)
                        skipped++
                    } else if (t.deletedAt >= localRow.createdAt) {
                        momentsMap.remove(t.id)
                        momentIdsToDelete += t.id
                        recordTombstone(kind, t.id, t.deletedAt)
                        deleted++
                    } else {
                        conflicts++
                        skipped++
                    }
                }
                LumaMediaSyncContract.TOMBSTONE_PLANNED_EVENT -> {
                    val localRow = eventsMap[t.id]
                    if (localRow == null) {
                        recordTombstone(kind, t.id, t.deletedAt)
                        skipped++
                    } else if (t.deletedAt >= localRow.updatedAt) {
                        eventsMap.remove(t.id)
                        eventIdsToDelete += t.id
                        recordTombstone(kind, t.id, t.deletedAt)
                        deleted++
                    } else {
                        conflicts++
                        skipped++
                    }
                }
                LumaMediaSyncContract.TOMBSTONE_SCORE_LOG -> {
                    val localRow = scoreLogsMap[t.id]
                    if (localRow == null) {
                        recordTombstone(kind, t.id, t.deletedAt)
                        skipped++
                    } else if (t.deletedAt >= localRow.updatedAt) {
                        scoreLogsMap.remove(t.id)
                        scoreLogIdsToDelete += t.id
                        freestyleLogIdsToDelete += "$SCORE_LOG_FREESTYLE_PREFIX${t.id}"
                        recordTombstone(kind, t.id, t.deletedAt)
                        deleted++
                    } else {
                        conflicts++
                        skipped++
                    }
                }
            }
        }

        // 2. Merge Series (LWW)
        incoming.series.forEach { dto ->
            if (dto.id.isBlank() || dto.title.isBlank()) {
                skipped++
                return@forEach
            }
            val tombKey = MediaSyncTombstoneEntity.keyOf(LumaMediaSyncContract.TOMBSTONE_SERIES, dto.id)
            val tomb = tombstonesMap[tombKey]
            val incomingTs = maxOf(dto.updatedAt, dto.createdAt)
            if (tomb != null && tomb.deletedAt >= incomingTs) {
                skipped++
                return@forEach
            }
            val localRow = seriesMap[dto.id]
            val incomingEntity = SeriesEntity(
                id = dto.id,
                title = dto.title.trim(),
                coverText = localRow?.coverText?.ifBlank { dto.title.trim().take(2).uppercase(Locale.US) }
                    ?: dto.title.trim().take(2).uppercase(Locale.US),
                seasonEpisodesCsv = dto.seasonEpisodesCsv,
                coverUri = localRow?.coverUri,
                description = localRow?.description.orEmpty(),
                genre = localRow?.genre.orEmpty(),
                releaseYear = localRow?.releaseYear.orEmpty(),
                createdAt = if (dto.createdAt > 0L) dto.createdAt else (localRow?.createdAt ?: nowMillis),
                updatedAt = if (dto.updatedAt > 0L) dto.updatedAt else nowMillis
            )
            when {
                localRow == null -> {
                    seriesMap[dto.id] = incomingEntity
                    seriesToUpsert[dto.id] = incomingEntity
                    if (tomb != null) tombstoneKeysToDelete += tombKey
                    added++
                }
                incomingEntity.updatedAt > localRow.updatedAt -> {
                    seriesMap[dto.id] = incomingEntity
                    seriesToUpsert[dto.id] = incomingEntity
                    updated++
                }
                incomingEntity.updatedAt == localRow.updatedAt &&
                    (incomingEntity.title != localRow.title || incomingEntity.seasonEpisodesCsv != localRow.seasonEpisodesCsv) -> {
                    // Equal timestamp tie-breaker: skip (idempotent) or count conflict if data differs
                    conflicts++
                    skipped++
                }
                incomingEntity.updatedAt < localRow.updatedAt -> {
                    conflicts++
                    skipped++
                }
                else -> skipped++
            }
        }

        // 3. Merge Reviews (LWW + Base64 cover decoding)
        incoming.reviews.forEach { dto ->
            if (dto.id.isBlank() || dto.title.isBlank()) {
                skipped++
                return@forEach
            }
            val tombKey = MediaSyncTombstoneEntity.keyOf(LumaMediaSyncContract.TOMBSTONE_REVIEW, dto.id)
            val tomb = tombstonesMap[tombKey]
            val incomingTs = maxOf(dto.updatedAt, dto.createdAt)
            if (tomb != null && tomb.deletedAt >= incomingTs) {
                skipped++
                return@forEach
            }
            val localRow = reviewsMap[dto.id]
            val shouldApply = when {
                localRow == null -> true
                dto.updatedAt > localRow.updatedAt -> true
                dto.updatedAt < localRow.updatedAt -> {
                    conflicts++
                    skipped++
                    false
                }
                else -> {
                    // Identical timestamp: if local lacks cover and incoming provides Base64 cover, accept cover enrichment
                    if (localRow.coverUri.isNullOrBlank() && !dto.coverImageBase64.isNullOrBlank()) {
                        true
                    } else {
                        skipped++
                        false
                    }
                }
            }
            if (!shouldApply) return@forEach

            val decodedCover = if (!dto.coverImageBase64.isNullOrBlank()) {
                coverDecoder(dto.id, dto.coverImageBase64)
            } else null
            val safeIncomingUri = dto.coverUri?.takeIf {
                it.startsWith("file://") && !it.contains(LumaMediaSyncContract.LUMA_MEDIA_PACKAGE)
            }
            val resolvedCover = decodedCover ?: localRow?.coverUri ?: safeIncomingUri

            val merged = ReviewEntity(
                id = dto.id,
                title = dto.title.trim(),
                category = normalizeReviewCategory(dto.category),
                customCategory = dto.customCategory,
                dateIso = dto.dateIso.ifBlank { localRow?.dateIso ?: LocalDate.now(zone).toString() },
                rating = dto.rating,
                writtenReview = dto.writtenReview,
                goodThings = dto.goodThings,
                badThings = dto.badThings,
                tagsCsv = dto.tagsCsv,
                description = dto.description,
                coverUri = resolvedCover,
                coverText = localRow?.coverText.orEmpty(),
                episodeRef = dto.episodeRef,
                seriesId = dto.seriesId,
                personalNotes = dto.personalNotes,
                genre = dto.genre,
                emotionalReaction = dto.emotionalReaction,
                favouriteMoments = dto.favouriteMoments,
                understandingRating = localRow?.understandingRating ?: 0,
                difficulty = localRow?.difficulty.orEmpty(),
                keyTakeaways = localRow?.keyTakeaways.orEmpty(),
                whatWasLearned = localRow?.whatWasLearned.orEmpty(),
                needsRevision = localRow?.needsRevision ?: false,
                sourceEventId = dto.sourceEventId ?: localRow?.sourceEventId,
                sourceFreestyleId = dto.sourceFreestyleId ?: localRow?.sourceFreestyleId,
                trackCompletion = dto.trackCompletion,
                isCompleted = dto.isCompleted,
                createdAt = if (dto.createdAt > 0L) dto.createdAt else (localRow?.createdAt ?: nowMillis),
                updatedAt = if (dto.updatedAt > 0L) dto.updatedAt else nowMillis
            )
            reviewsMap[dto.id] = merged
            reviewsToUpsert[dto.id] = merged
            if (localRow == null) {
                if (tomb != null) tombstoneKeysToDelete += tombKey
                added++
            } else {
                updated++
            }
        }

        // 4. Merge Top Lists (LWW)
        incoming.topLists.forEach { dto ->
            if (dto.id.isBlank() || dto.title.isBlank()) {
                skipped++
                return@forEach
            }
            val tombKey = MediaSyncTombstoneEntity.keyOf(LumaMediaSyncContract.TOMBSTONE_TOP_LIST, dto.id)
            val tomb = tombstonesMap[tombKey]
            val incomingTs = maxOf(dto.updatedAt, dto.createdAt)
            if (tomb != null && tomb.deletedAt >= incomingTs) {
                skipped++
                return@forEach
            }
            val localRow = topListsMap[dto.id]
            val entity = PersonalTopListEntity(
                id = dto.id,
                title = dto.title.trim(),
                description = dto.subtitle,
                categoryScope = dto.category.ifBlank { "ALL" },
                moodTag = localRow?.moodTag.orEmpty(),
                accentHex = dto.accentHex.ifBlank { "#4F46E5" },
                createdAt = if (dto.createdAt > 0L) dto.createdAt else (localRow?.createdAt ?: nowMillis),
                updatedAt = if (dto.updatedAt > 0L) dto.updatedAt else nowMillis
            )
            when {
                localRow == null -> {
                    topListsMap[dto.id] = entity
                    topListsToUpsert[dto.id] = entity
                    if (tomb != null) tombstoneKeysToDelete += tombKey
                    added++
                }
                entity.updatedAt > localRow.updatedAt -> {
                    topListsMap[dto.id] = entity
                    topListsToUpsert[dto.id] = entity
                    updated++
                }
                entity.updatedAt < localRow.updatedAt -> {
                    conflicts++
                    skipped++
                }
                else -> skipped++
            }
        }

        // 5. Merge Top List Items (LWW)
        incoming.topListItems.forEach { dto ->
            if (dto.id.isBlank() || dto.listId.isBlank() || dto.title.isBlank()) {
                skipped++
                return@forEach
            }
            if (dto.listId in topListIdsToDelete) {
                skipped++
                return@forEach
            }
            val tombKey = MediaSyncTombstoneEntity.keyOf(LumaMediaSyncContract.TOMBSTONE_TOP_LIST_ITEM, dto.id)
            val tomb = tombstonesMap[tombKey]
            val incomingTs = maxOf(dto.updatedAt, dto.createdAt)
            if (tomb != null && tomb.deletedAt >= incomingTs) {
                skipped++
                return@forEach
            }
            val localRow = topListItemsMap[dto.id]
            val localTs = localRow?.let { maxOf(it.updatedAt, it.addedAt) } ?: 0L
            val entity = PersonalTopListItemEntity(
                id = dto.id,
                listId = dto.listId,
                rankOrder = dto.sortOrder,
                itemType = localRow?.itemType ?: if (!dto.reviewId.isNullOrBlank()) "REVIEW" else "CUSTOM",
                refId = dto.reviewId,
                title = dto.title.trim(),
                note = dto.note,
                rating = dto.rating,
                coverUri = localRow?.coverUri ?: dto.reviewId?.let { reviewsMap[it]?.coverUri },
                addedAt = if (dto.createdAt > 0L) dto.createdAt else (localRow?.addedAt ?: nowMillis),
                subtitle = dto.subtitle,
                updatedAt = if (dto.updatedAt > 0L) dto.updatedAt else nowMillis
            )
            when {
                localRow == null -> {
                    topListItemsMap[dto.id] = entity
                    topListItemsToUpsert[dto.id] = entity
                    if (tomb != null) tombstoneKeysToDelete += tombKey
                    added++
                }
                entity.updatedAt > localTs -> {
                    topListItemsMap[dto.id] = entity
                    topListItemsToUpsert[dto.id] = entity
                    updated++
                }
                entity.updatedAt < localTs -> {
                    conflicts++
                    skipped++
                }
                else -> skipped++
            }
        }

        // 6. Merge Favourite Moments
        incoming.favouriteMoments.forEach { dto ->
            if (dto.id.isBlank()) {
                skipped++
                return@forEach
            }
            val tombKey = MediaSyncTombstoneEntity.keyOf(LumaMediaSyncContract.TOMBSTONE_MOMENT, dto.id)
            val tomb = tombstonesMap[tombKey]
            if (tomb != null && tomb.deletedAt >= dto.createdAt) {
                skipped++
                return@forEach
            }
            val localRow = momentsMap[dto.id]
            val entity = MediaFavouriteMomentEntity(
                id = dto.id,
                mediaId = dto.mediaId,
                reviewId = dto.reviewId,
                timestampMs = dto.timestampMs,
                note = dto.note,
                durationAtSaveMs = dto.durationAtSaveMs,
                createdAt = if (dto.createdAt > 0L) dto.createdAt else (localRow?.createdAt ?: nowMillis)
            )
            when {
                localRow == null -> {
                    momentsMap[dto.id] = entity
                    momentsToUpsert[dto.id] = entity
                    if (tomb != null) tombstoneKeysToDelete += tombKey
                    added++
                }
                entity != localRow && entity.createdAt >= localRow.createdAt -> {
                    momentsMap[dto.id] = entity
                    momentsToUpsert[dto.id] = entity
                    updated++
                }
                else -> skipped++
            }
        }

        // 7. Merge Planned Media Events (LWW using updatedAt / createdAt)
        incoming.plannedMediaEvents.forEach { dto ->
            if (dto.id.isBlank() || dto.title.isBlank() || dto.dateIso.isBlank()) {
                skipped++
                return@forEach
            }
            val incomingTs = maxOf(dto.updatedAt, dto.createdAt)
            val tombKey = MediaSyncTombstoneEntity.keyOf(LumaMediaSyncContract.TOMBSTONE_PLANNED_EVENT, dto.id)
            val tomb = tombstonesMap[tombKey]
            if (tomb != null && tomb.deletedAt >= incomingTs) {
                skipped++
                return@forEach
            }
            val effectiveUpdatedAt = incomingTs.takeIf { it > 0L } ?: nowMillis
            val effectiveCreatedAt = dto.createdAt.takeIf { it > 0L } ?: effectiveUpdatedAt
            val localRow = eventsMap[dto.id]
            when {
                localRow == null -> {
                    val created = CalendarEventEntity(
                        id = dto.id,
                        title = dto.title.trim(),
                        description = dto.notes?.trim().orEmpty(),
                        category = normalizeEventCategory(dto.category),
                        dateIso = dto.dateIso,
                        startTimeMinutes = dto.startMinutes?.coerceIn(0, 1439),
                        endTimeMinutes = dto.endMinutes?.coerceIn(0, 1439),
                        mediaSeriesId = dto.seriesId?.trim()?.takeIf { it.isNotBlank() },
                        mediaSeasonNumber = dto.seasonNumber?.takeIf { it > 0 },
                        mediaEpisodeNumber = dto.episodeNumber?.takeIf { it > 0 },
                        mediaEpisodeTitle = dto.episodeTitle?.trim()?.takeIf { it.isNotBlank() },
                        isCompleted = dto.isCompleted,
                        completedAt = if (dto.isCompleted) effectiveUpdatedAt else null,
                        createdAt = effectiveCreatedAt,
                        updatedAt = effectiveUpdatedAt
                    )
                    eventsMap[dto.id] = created
                    eventsToUpsert[dto.id] = created
                    if (tomb != null) tombstoneKeysToDelete += tombKey
                    added++
                }
                incomingTs > localRow.updatedAt -> {
                    val mergedEvt = localRow.copy(
                        title = dto.title.trim(),
                        description = if (dto.notes != null) dto.notes.trim() else localRow.description,
                        category = normalizeEventCategory(dto.category),
                        dateIso = dto.dateIso,
                        startTimeMinutes = dto.startMinutes?.coerceIn(0, 1439) ?: localRow.startTimeMinutes,
                        endTimeMinutes = dto.endMinutes?.coerceIn(0, 1439) ?: localRow.endTimeMinutes,
                        mediaSeriesId = if (dto.seriesId != null) {
                            dto.seriesId.trim().takeIf { it.isNotBlank() }
                        } else {
                            localRow.mediaSeriesId
                        },
                        mediaSeasonNumber = if (dto.seasonNumber != null) {
                            dto.seasonNumber.takeIf { it > 0 }
                        } else {
                            localRow.mediaSeasonNumber
                        },
                        mediaEpisodeNumber = if (dto.episodeNumber != null) {
                            dto.episodeNumber.takeIf { it > 0 }
                        } else {
                            localRow.mediaEpisodeNumber
                        },
                        mediaEpisodeTitle = if (dto.episodeTitle != null) {
                            dto.episodeTitle.trim().takeIf { it.isNotBlank() }
                        } else {
                            localRow.mediaEpisodeTitle
                        },
                        isCompleted = dto.isCompleted,
                        completedAt = if (dto.isCompleted) (localRow.completedAt ?: incomingTs) else null,
                        createdAt = if (localRow.createdAt > 0L) localRow.createdAt else effectiveCreatedAt,
                        updatedAt = incomingTs
                    )
                    eventsMap[dto.id] = mergedEvt
                    eventsToUpsert[dto.id] = mergedEvt
                    updated++
                }
                incomingTs in 1L until localRow.updatedAt -> {
                    conflicts++
                    skipped++
                }
                else -> skipped++
            }
        }

        // 8. Merge Watch Score Logs -> mark matched planned events completed OR upsert unplanned Freestyle leisure log
        incoming.scoreLogs.forEach { dto ->
            if (dto.id.isBlank() || dto.dateIso.isBlank()) {
                skipped++
                return@forEach
            }
            val tombKey = MediaSyncTombstoneEntity.keyOf(LumaMediaSyncContract.TOMBSTONE_SCORE_LOG, dto.id)
            val tomb = tombstonesMap[tombKey]
            val incomingTs = maxOf(dto.updatedAt, dto.createdAt)
            if (tomb != null && tomb.deletedAt >= incomingTs) {
                skipped++
                return@forEach
            }
            val localRow = scoreLogsMap[dto.id]
            val shouldApply = when {
                localRow == null -> true
                dto.updatedAt > localRow.updatedAt -> true
                dto.updatedAt < localRow.updatedAt -> {
                    conflicts++
                    skipped++
                    false
                }
                else -> {
                    skipped++
                    false
                }
            }
            if (!shouldApply) return@forEach

            val rawScoreEntity = MediaWatchScoreLogEntity(
                id = dto.id,
                reviewId = dto.reviewId,
                mediaId = dto.mediaId,
                title = dto.title.trim().ifBlank { "Watched in Luma Media" },
                category = dto.category,
                dateIso = dto.dateIso,
                startMinuteOfDay = dto.startMinuteOfDay.coerceIn(0, 23 * 60 + 59),
                durationMinutes = dto.durationMinutes.coerceAtLeast(1),
                scoredMinutes = dto.scoredMinutes.coerceAtLeast(0),
                wasPlanned = dto.wasPlanned,
                matchedEventId = dto.matchedEventId,
                pointsDelta = dto.pointsDelta,
                dailyScoreImpactPct = dto.dailyScoreImpactPct,
                explanation = dto.explanation,
                createdAt = if (dto.createdAt > 0L) dto.createdAt else (localRow?.createdAt ?: nowMillis),
                updatedAt = if (dto.updatedAt > 0L) dto.updatedAt else nowMillis
            )

            // Fallback match when Luma Media sends wasPlanned = false (or blank matchedEventId)
            // for a watch that falls inside a matching planned MOVIE/SERIES block (especially unassigned slots).
            val fallbackMatch = if (!rawScoreEntity.wasPlanned || rawScoreEntity.matchedEventId.isNullOrBlank()) {
                findMatchingPlannedMediaEvent(rawScoreEntity, eventsMap.values)
            } else {
                null
            }
            val scoreEntity = if (fallbackMatch != null) {
                val slotLabel = fallbackMatch.title.trim().ifBlank { fallbackMatch.category }
                rawScoreEntity.copy(
                    wasPlanned = true,
                    matchedEventId = fallbackMatch.id,
                    pointsDelta = if (rawScoreEntity.pointsDelta < 0.0) 0.0 else rawScoreEntity.pointsDelta,
                    explanation = rawScoreEntity.explanation
                        .takeIf { it.isNotBlank() && !it.contains("unplanned", ignoreCase = true) }
                        ?: "Auto-matched planned slot: $slotLabel (${fallbackMatch.dateIso})"
                )
            } else {
                rawScoreEntity
            }

            scoreLogsMap[dto.id] = scoreEntity
            scoreLogsToUpsert[dto.id] = scoreEntity
            if (localRow == null) {
                if (tomb != null) tombstoneKeysToDelete += tombKey
                added++
            } else {
                updated++
            }

            // Apply scoring effect into Luma Calendar cleanly & idempotently
            val derivedFreestyleId = "$SCORE_LOG_FREESTYLE_PREFIX${scoreEntity.id}"
            if (scoreEntity.wasPlanned && !scoreEntity.matchedEventId.isNullOrBlank()) {
                val matchedEvent = eventsMap[scoreEntity.matchedEventId]
                if (matchedEvent != null && !matchedEvent.isCompleted) {
                    val completedEvent = matchedEvent.copy(
                        isCompleted = true,
                        completedAt = scoreEntity.updatedAt.takeIf { it > 0L } ?: nowMillis,
                        updatedAt = maxOf(matchedEvent.updatedAt, scoreEntity.updatedAt, nowMillis)
                    )
                    eventsMap[completedEvent.id] = completedEvent
                    eventsToUpsert[completedEvent.id] = completedEvent
                }
                // Ensure no duplicate unplanned freestyle entry remains if previously unplanned
                freestyleLogIdsToDelete += derivedFreestyleId
            } else if (!scoreEntity.wasPlanned) {
                val activityType = if (scoreEntity.category.trim().uppercase(Locale.US).contains("SERIES")) {
                    FreestyleActivityType.SERIES.name
                } else {
                    FreestyleActivityType.MOVIES.name
                }
                val startEpochMs = runCatching {
                    val date = LocalDate.parse(scoreEntity.dateIso)
                    val hour = (scoreEntity.startMinuteOfDay / 60).coerceIn(0, 23)
                    val min = (scoreEntity.startMinuteOfDay % 60).coerceIn(0, 59)
                    date.atTime(LocalTime.of(hour, min)).atZone(zone).toInstant().toEpochMilli()
                }.getOrDefault(scoreEntity.createdAt)
                val effectiveMinutes = (if (scoreEntity.scoredMinutes > 0) scoreEntity.scoredMinutes else scoreEntity.durationMinutes)
                    .coerceAtLeast(1)
                val endEpochMs = startEpochMs + effectiveMinutes * 60_000L
                freestyleLogsToUpsert[derivedFreestyleId] = FreestyleLogEntity(
                    id = derivedFreestyleId,
                    activityType = activityType,
                    title = scoreEntity.title,
                    notes = scoreEntity.explanation.ifBlank { "Synced from Luma Media (unplanned watch)" },
                    startedAt = startEpochMs,
                    endedAt = endEpochMs,
                    durationMinutes = effectiveMinutes,
                    dateIso = scoreEntity.dateIso,
                    reviewCreated = !scoreEntity.reviewId.isNullOrBlank()
                )
            }
        }

        return MediaSyncMergePlan(
            reviewsToUpsert = reviewsToUpsert.values.toList(),
            reviewIdsToDelete = reviewIdsToDelete,
            seriesToUpsert = seriesToUpsert.values.toList(),
            seriesIdsToDelete = seriesIdsToDelete,
            topListsToUpsert = topListsToUpsert.values.toList(),
            topListIdsToDelete = topListIdsToDelete,
            topListItemsToUpsert = topListItemsToUpsert.values.toList(),
            topListItemIdsToDelete = topListItemIdsToDelete,
            momentsToUpsert = momentsToUpsert.values.toList(),
            momentIdsToDelete = momentIdsToDelete,
            eventsToUpsert = eventsToUpsert.values.toList(),
            eventIdsToDelete = eventIdsToDelete,
            freestyleLogsToUpsert = freestyleLogsToUpsert.values.toList(),
            freestyleLogIdsToDelete = freestyleLogIdsToDelete,
            scoreLogsToUpsert = scoreLogsToUpsert.values.toList(),
            scoreLogIdsToDelete = scoreLogIdsToDelete,
            tombstonesToUpsert = tombstonesToUpsert.values.toList(),
            tombstoneKeysToDelete = tombstoneKeysToDelete,
            stats = MediaSyncMergeStats(
                added = added,
                updated = updated,
                deleted = deleted,
                skipped = skipped,
                conflicts = conflicts
            )
        )
    }

    suspend fun loadLocalSnapshot(db: LumaDatabase): LocalMediaSyncSnapshot = LocalMediaSyncSnapshot(
        reviews = db.reviewDao().getAllSnapshot(),
        series = db.seriesDao().getAllSnapshot(),
        topLists = db.personalTopListDao().getAllListsSnapshot(),
        topListItems = db.personalTopListDao().getAllItemsSnapshot(),
        favouriteMoments = db.mediaSyncDao().getAllMomentsSnapshot(),
        events = db.calendarEventDao().getAllSnapshot(),
        freestyleLogs = db.freestyleLogDao().getAllSnapshot(),
        scoreLogs = db.mediaSyncDao().getAllScoreLogsSnapshot(),
        tombstones = db.mediaSyncDao().getAllTombstonesSnapshot()
    )

    suspend fun applyMergePlan(db: LumaDatabase, plan: MediaSyncMergePlan) {
        db.withTransaction {
            plan.tombstoneKeysToDelete.forEach { db.mediaSyncDao().deleteTombstone(it) }
            if (plan.tombstonesToUpsert.isNotEmpty()) db.mediaSyncDao().upsertTombstones(plan.tombstonesToUpsert)

            plan.seriesIdsToDelete.forEach { db.seriesDao().deleteById(it) }
            if (plan.seriesToUpsert.isNotEmpty()) db.seriesDao().upsertAll(plan.seriesToUpsert)

            plan.reviewIdsToDelete.forEach { db.reviewDao().deleteById(it) }
            if (plan.reviewsToUpsert.isNotEmpty()) db.reviewDao().upsertAll(plan.reviewsToUpsert)

            plan.topListItemIdsToDelete.forEach { db.personalTopListDao().deleteItem(it) }
            plan.topListIdsToDelete.forEach { listId ->
                db.personalTopListDao().deleteItemsForList(listId)
                db.personalTopListDao().deleteList(listId)
            }
            if (plan.topListsToUpsert.isNotEmpty()) db.personalTopListDao().upsertLists(plan.topListsToUpsert)
            if (plan.topListItemsToUpsert.isNotEmpty()) db.personalTopListDao().upsertItems(plan.topListItemsToUpsert)

            plan.momentIdsToDelete.forEach { db.mediaSyncDao().deleteMoment(it) }
            if (plan.momentsToUpsert.isNotEmpty()) db.mediaSyncDao().upsertMoments(plan.momentsToUpsert)

            plan.eventIdsToDelete.forEach { eventId ->
                db.reminderRuleDao().deleteForEvent(eventId)
                db.calendarEventDao().deleteById(eventId)
            }
            if (plan.eventsToUpsert.isNotEmpty()) db.calendarEventDao().upsertAll(plan.eventsToUpsert)

            plan.freestyleLogIdsToDelete.forEach { db.freestyleLogDao().deleteById(it) }
            if (plan.freestyleLogsToUpsert.isNotEmpty()) db.freestyleLogDao().upsertAll(plan.freestyleLogsToUpsert)

            plan.scoreLogIdsToDelete.forEach { db.mediaSyncDao().deleteScoreLog(it) }
            if (plan.scoreLogsToUpsert.isNotEmpty()) db.mediaSyncDao().upsertScoreLogs(plan.scoreLogsToUpsert)
        }
    }

    const val SAFE_IPC_PUSH_MAX_CHARS = 180_000
    const val SAFE_IPC_PULL_MAX_CHARS = 180_000

    data class PullAttemptSpec(
        val sinceUpdatedAt: Long,
        val includeCovers: Boolean,
        val maxPayloadChars: Int,
        val isPartialWindow: Boolean,
        val label: String
    )

    /**
     * Ordered pull strategy ladder so large snapshots that exceed Android Binder limits
     * automatically fall back cleanly from full snapshot -> cover-free snapshot ->
     * incremental watermark -> bounded recent time windows without crashing or hanging.
     */
    fun buildPullAttempts(
        lastPullEpochMs: Long,
        nowMillis: Long,
        preferIncrementalFirst: Boolean = false
    ): List<PullAttemptSpec> {
        val attempts = mutableListOf<PullAttemptSpec>()
        val incrementalSince = if (lastPullEpochMs > 0L) {
            (lastPullEpochMs - 120_000L).coerceAtLeast(1L)
        } else {
            0L
        }

        if (preferIncrementalFirst && incrementalSince > 0L) {
            attempts += PullAttemptSpec(
                sinceUpdatedAt = incrementalSince,
                includeCovers = true,
                maxPayloadChars = SAFE_IPC_PULL_MAX_CHARS,
                isPartialWindow = false,
                label = "incremental"
            )
            attempts += PullAttemptSpec(
                sinceUpdatedAt = incrementalSince,
                includeCovers = false,
                maxPayloadChars = 150_000,
                isPartialWindow = false,
                label = "incremental_no_covers"
            )
        }

        attempts += PullAttemptSpec(
            sinceUpdatedAt = 0L,
            includeCovers = true,
            maxPayloadChars = SAFE_IPC_PULL_MAX_CHARS,
            isPartialWindow = false,
            label = "full"
        )
        attempts += PullAttemptSpec(
            sinceUpdatedAt = 0L,
            includeCovers = false,
            maxPayloadChars = 150_000,
            isPartialWindow = false,
            label = "full_no_covers"
        )

        if (!preferIncrementalFirst && incrementalSince > 0L) {
            attempts += PullAttemptSpec(
                sinceUpdatedAt = incrementalSince,
                includeCovers = true,
                maxPayloadChars = SAFE_IPC_PULL_MAX_CHARS,
                isPartialWindow = false,
                label = "incremental"
            )
            attempts += PullAttemptSpec(
                sinceUpdatedAt = incrementalSince,
                includeCovers = false,
                maxPayloadChars = 150_000,
                isPartialWindow = false,
                label = "incremental_no_covers"
            )
        }

        val thirtyDaysAgo = (nowMillis - 30L * 86_400_000L).coerceAtLeast(1L)
        val sevenDaysAgo = (nowMillis - 7L * 86_400_000L).coerceAtLeast(1L)
        val oneDayAgo = (nowMillis - 86_400_000L).coerceAtLeast(1L)

        attempts += PullAttemptSpec(
            sinceUpdatedAt = thirtyDaysAgo,
            includeCovers = false,
            maxPayloadChars = 150_000,
            isPartialWindow = true,
            label = "recent_30d"
        )
        attempts += PullAttemptSpec(
            sinceUpdatedAt = sevenDaysAgo,
            includeCovers = false,
            maxPayloadChars = 150_000,
            isPartialWindow = true,
            label = "recent_7d"
        )
        attempts += PullAttemptSpec(
            sinceUpdatedAt = oneDayAgo,
            includeCovers = false,
            maxPayloadChars = 150_000,
            isPartialWindow = true,
            label = "recent_24h"
        )
        return attempts.distinctBy { Triple(it.sinceUpdatedAt, it.includeCovers, it.maxPayloadChars) }
    }

    /**
     * Splits an outbound [LumaMediaSyncBundle] into one or more Schema v2 chunks that each
     * serialize well under Android's 1 MB Binder transaction buffer (UTF-16 Parcel strings take
     * 2 bytes/char, so ~180k chars ≈ 360 KB). Because LWW merge is idempotent per record,
     * pushing sequential batches is 100% protocol-compatible with Luma Media.
     */
    fun splitBundleForIpc(
        bundle: LumaMediaSyncBundle,
        maxJsonChars: Int = SAFE_IPC_PUSH_MAX_CHARS
    ): List<LumaMediaSyncBundle> {
        val safeLimit = maxJsonChars.coerceAtLeast(32_000)
        val fullJson = LumaMediaSyncCodec.encode(bundle)
        if (fullJson.length <= safeLimit) {
            return listOf(bundle)
        }

        val chunks = mutableListOf<LumaMediaSyncBundle>()
        val emptyBase = LumaMediaSyncBundle(
            schemaVersion = bundle.schemaVersion,
            sourcePackage = bundle.sourcePackage,
            exportedAt = bundle.exportedAt
        )

        // 1. Metadata & non-cover entities first (series, topLists, topListItems, moments, planned events, score logs, tombstones)
        val metaBundle = emptyBase.copy(
            series = bundle.series,
            topLists = bundle.topLists,
            topListItems = bundle.topListItems,
            favouriteMoments = bundle.favouriteMoments,
            plannedMediaEvents = bundle.plannedMediaEvents,
            scoreLogs = bundle.scoreLogs,
            tombstones = bundle.tombstones
        )
        val hasMeta = metaBundle.series.isNotEmpty() ||
            metaBundle.topLists.isNotEmpty() ||
            metaBundle.topListItems.isNotEmpty() ||
            metaBundle.favouriteMoments.isNotEmpty() ||
            metaBundle.plannedMediaEvents.isNotEmpty() ||
            metaBundle.scoreLogs.isNotEmpty() ||
            metaBundle.tombstones.isNotEmpty()

        if (hasMeta) {
            if (LumaMediaSyncCodec.encode(metaBundle).length <= safeLimit) {
                chunks += metaBundle
            } else {
                if (bundle.series.isNotEmpty()) chunks += emptyBase.copy(series = bundle.series)
                if (bundle.topLists.isNotEmpty()) chunks += emptyBase.copy(topLists = bundle.topLists)
                bundle.topListItems.chunked(120).forEach { part -> chunks += emptyBase.copy(topListItems = part) }
                bundle.favouriteMoments.chunked(120).forEach { part -> chunks += emptyBase.copy(favouriteMoments = part) }
                bundle.plannedMediaEvents.chunked(120).forEach { part -> chunks += emptyBase.copy(plannedMediaEvents = part) }
                bundle.scoreLogs.chunked(120).forEach { part -> chunks += emptyBase.copy(scoreLogs = part) }
                bundle.tombstones.chunked(200).forEach { part -> chunks += emptyBase.copy(tombstones = part) }
            }
        }

        // 2. Pack reviews (which may carry Base64 cover images) into Binder-safe chunks
        val currentReviews = mutableListOf<SyncMediaReviewDto>()
        var currentChars = 300
        for (rawReview in bundle.reviews) {
            val singleWithCover = emptyBase.copy(reviews = listOf(rawReview))
            val reviewToSend = if (LumaMediaSyncCodec.encode(singleWithCover).length > safeLimit) {
                rawReview.copy(coverImageBase64 = null)
            } else {
                rawReview
            }
            val itemCost = (reviewToSend.coverImageBase64?.length ?: 0) +
                reviewToSend.writtenReview.length +
                reviewToSend.personalNotes.length +
                reviewToSend.description.length +
                600

            if (currentReviews.isNotEmpty() && currentChars + itemCost > safeLimit) {
                chunks += emptyBase.copy(reviews = currentReviews.toList())
                currentReviews.clear()
                currentChars = 300
            }
            currentReviews += reviewToSend
            currentChars += itemCost
        }
        if (currentReviews.isNotEmpty()) {
            chunks += emptyBase.copy(reviews = currentReviews.toList())
        }

        return chunks.ifEmpty { listOf(emptyBase) }
    }

    /**
     * Ensures a single-response snapshot (used by ContentProvider METHOD_PULL_SNAPSHOT) stays
     * under Android's Binder reply size limit by prioritizing Base64 covers on the most recently
     * updated reviews first while keeping 100% of text/review/series/list/event records intact.
     */
    fun trimCoversToIpcBudget(
        bundle: LumaMediaSyncBundle,
        maxJsonChars: Int = SAFE_IPC_PULL_MAX_CHARS
    ): LumaMediaSyncBundle {
        val safeLimit = maxJsonChars.coerceAtLeast(32_000)
        if (LumaMediaSyncCodec.encode(bundle).length <= safeLimit) return bundle

        val noCovers = bundle.copy(reviews = bundle.reviews.map { it.copy(coverImageBase64 = null) })
        val baseLen = LumaMediaSyncCodec.encode(noCovers).length
        var remainingBudget = (safeLimit - baseLen).coerceAtLeast(0)
        if (remainingBudget == 0) return noCovers

        val allowedCoverIds = hashSetOf<String>()
        bundle.reviews
            .filter { !it.coverImageBase64.isNullOrBlank() }
            .sortedByDescending { it.updatedAt }
            .forEach { rev ->
                val cost = (rev.coverImageBase64?.length ?: 0) + 32
                if (cost <= remainingBudget) {
                    allowedCoverIds += rev.id
                    remainingBudget -= cost
                }
            }

        return bundle.copy(
            reviews = bundle.reviews.map { rev ->
                if (rev.id in allowedCoverIds) rev else rev.copy(coverImageBase64 = null)
            }
        )
    }

    suspend fun mergeIncomingBundleIntoDb(
        db: LumaDatabase,
        coversDir: File,
        incoming: LumaMediaSyncBundle,
        zone: ZoneId = LumaTime.zone()
    ): MediaSyncMergeStats = mergeIncomingBundleWithPlanIntoDb(db, coversDir, incoming, zone).stats

    suspend fun mergeIncomingBundleWithPlanIntoDb(
        db: LumaDatabase,
        coversDir: File,
        incoming: LumaMediaSyncBundle,
        zone: ZoneId = LumaTime.zone()
    ): MediaSyncMergePlan {
        val local = loadLocalSnapshot(db)
        val plan = computeMerge(
            local = local,
            incoming = incoming,
            coverDecoder = { reviewId, b64 -> LumaMediaCoverCodec.decodeBase64ToCoversDir(coversDir, reviewId, b64) },
            zone = zone
        )
        applyMergePlan(db, plan)
        return plan
    }
}

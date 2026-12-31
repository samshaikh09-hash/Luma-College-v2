package io.github.impostor343.luma.domain

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import io.github.impostor343.luma.data.db.GalleryMediaEntity
import io.github.impostor343.luma.data.db.GalleryStoryEntity
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

enum class GalleryBrowseMode(val label: String) {
    DAYS("Days"),
    MONTHS("Months"),
    CATEGORIES("Categories"),
    RANDOM("Random")
}

enum class GalleryViewLayout(val label: String) {
    GRID("Grid"),
    POST_FEED("Feed")
}

enum class GallerySortOrder(val label: String) {
    NEWEST("Newest"),
    OLDEST("Oldest"),
    FAVORITES("Favorites")
}

enum class GalleryMediaType(val key: String, val label: String) {
    PHOTO("PHOTO", "Photo"),
    VIDEO("VIDEO", "Video")
}

enum class StoryMusicStyle(val key: String, val label: String) {
    GLASS_PILL("GLASS_PILL", "Glass Pill"),
    ALBUM_CARD("ALBUM_CARD", "Album Card"),
    MINIMAL_LINE("MINIMAL_LINE", "Minimal"),
    COMPACT_BADGE("COMPACT_BADGE", "Badge"),
    HIDDEN("HIDDEN", "Hidden");

    fun next(): StoryMusicStyle {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }

    companion object {
        fun fromKey(key: String?): StoryMusicStyle =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: GLASS_PILL
    }
}

enum class StoryCaptionStyle(val key: String, val label: String) {
    SOFT_BOX("SOFT_BOX", "Soft Box"),
    CLEAN("CLEAN", "Clean"),
    ACCENT_PILL("ACCENT_PILL", "Accent Pill"),
    HIDDEN("HIDDEN", "Hidden");

    fun next(): StoryCaptionStyle {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }

    companion object {
        fun fromKey(key: String?): StoryCaptionStyle =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: SOFT_BOX
    }
}

enum class StoryFitMode(val key: String, val label: String) {
    FIT("FIT", "Fit"),
    FILL("FILL", "Fill");

    companion object {
        fun fromKey(key: String?): StoryFitMode =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: FIT
    }
}

object GalleryPalette {
    /** 16 curated Quiet Editorial × Soft Botanical accent colors for categories, albums & tags. */
    val categorySwatches = listOf(
        "#5E7B67", // Sage Leaf
        "#3F5E4D", // Deep Forest
        "#7C9A82", // Soft Eucalyptus
        "#7C6A5B", // Warm Taupe
        "#9A6B54", // Terracotta Clay
        "#B08968", // Desert Sand
        "#5B748B", // Dusty Blue
        "#3E5A75", // Slate Harbor
        "#4B6F7A", // Muted Teal
        "#8B5E66", // Dusky Rose
        "#A35C5C", // Muted Coral
        "#7B724E", // Olive Moss
        "#9E8248", // Warm Ochre
        "#65617D", // Soft Plum
        "#505579", // Twilight Indigo
        "#4A4E4B"  // Quiet Charcoal
    )
}

object StoryCanvasPresets {
    val backgroundHexes = listOf(
        "#0E100F", // Deep Charcoal Black
        "#232924", // Forest Night
        "#5E7B67", // Soft Sage
        "#3F5E4D", // Deep Moss
        "#3A342E", // Warm Espresso
        "#6E5041", // Terracotta
        "#2D3B46", // Muted Slate
        "#3E5A75", // Slate Blue
        "#4E383D", // Dusky Blush
        "#493F59", // Soft Plum
        "#EFECE4", // Warm Paper
        "#DCE3DC"  // Pale Mist
    )

    val captionColorHexes = listOf(
        "#FFFFFF", // Pure White
        "#1C211D", // Editorial Ink
        "#D4E4D8", // Pale Sage
        "#F5DFB0", // Warm Cream
        "#F2C4C4", // Soft Rose
        "#BDD4E7", // Misty Blue
        "#E6C2A3", // Warm Peach
        "#D8CCF0", // Soft Lavender
        "#CDE8DE", // Seafoam
        "#2F4538"  // Deep Pine
    )
}

/** Pure domain helpers for Gallery (unit-testable with zero Android dependencies). */
object GalleryDomain {
    const val STORY_TTL_MS: Long = 24L * 60L * 60L * 1000L
    const val CLIP_5S_MS: Long = 5_000L
    const val CLIP_10S_MS: Long = 10_000L
    const val CLIP_15S_MS: Long = 15_000L
    const val CLIP_30S_MS: Long = 30_000L
    const val CLIP_60S_MS: Long = 60_000L
    const val MIN_CLIP_MS: Long = 5_000L
    const val MAX_CLIP_MS: Long = 300_000L
    const val DEFAULT_PHOTO_STORY_MS: Long = 15_000L
    const val MIN_STORY_DURATION_MS: Long = 3_000L
    const val MAX_STORY_DURATION_MS: Long = 300_000L

    /**
     * Resolves exact playback duration for a story:
     * - If user set custom [displayDurationMs] > 0, use that (clamped 3s..5min).
     * - For VIDEO with [displayDurationMs] <= 0, return exact [videoDurationMs] (falling back to 15s only if probe failed/0).
     * - For PHOTO with [displayDurationMs] <= 0, return [fallbackPhotoMs] (default 15s).
     */
    fun resolveStoryDurationMs(
        mediaType: String,
        videoDurationMs: Long,
        displayDurationMs: Long,
        fallbackPhotoMs: Long = DEFAULT_PHOTO_STORY_MS
    ): Long {
        if (displayDurationMs > 0L) {
            return displayDurationMs.coerceIn(MIN_STORY_DURATION_MS, MAX_STORY_DURATION_MS)
        }
        return if (mediaType.equals(GalleryMediaType.VIDEO.key, ignoreCase = true) && videoDurationMs > 0L) {
            videoDurationMs.coerceIn(MIN_STORY_DURATION_MS, MAX_STORY_DURATION_MS)
        } else {
            fallbackPhotoMs.coerceIn(MIN_STORY_DURATION_MS, MAX_STORY_DURATION_MS)
        }
    }

    fun clampNormalizedPos(value: Float): Float = value.coerceIn(0.08f, 0.92f)

    fun clampStickerScale(value: Float): Float = value.coerceIn(0.7f, 1.5f)

    fun activeStories(stories: List<GalleryStoryEntity>, nowMs: Long): List<GalleryStoryEntity> =
        stories.filter { it.expiresAt > nowMs }.sortedByDescending { it.createdAt }

    fun clampAudioClip(
        startMs: Long,
        durationMs: Long,
        totalTrackMs: Long = 0L
    ): Pair<Long, Long> {
        val safeDur = durationMs.coerceIn(MIN_CLIP_MS, MAX_CLIP_MS)
        val safeStart = startMs.coerceAtLeast(0L)
        if (totalTrackMs <= 0L) return safeStart to safeDur
        val clampedStart = safeStart.coerceAtMost((totalTrackMs - MIN_CLIP_MS).coerceAtLeast(0L))
        val available = (totalTrackMs - clampedStart).coerceAtLeast(1_000L)
        return clampedStart to min(safeDur, available)
    }

    fun filterAndSort(
        items: List<GalleryMediaEntity>,
        categoryId: String? = null,
        monthKey: String? = null,
        dayIso: String? = null,
        favoritesOnly: Boolean = false,
        mediaTypeFilter: String? = null,
        searchQuery: String = "",
        sortOrder: GallerySortOrder = GallerySortOrder.NEWEST
    ): List<GalleryMediaEntity> {
        val q = searchQuery.trim().lowercase(Locale.getDefault())
        val filtered = items.filter { item ->
            val matchCat = categoryId == null || item.categoryId == categoryId
            val matchMonth = monthKey == null || item.dateIso.startsWith(monthKey)
            val matchDay = dayIso == null || item.dateIso == dayIso
            val matchFav = !favoritesOnly || item.isFavorite
            val matchType = mediaTypeFilter == null || item.mediaType.equals(mediaTypeFilter, ignoreCase = true)
            val matchQuery = q.isEmpty() ||
                item.title.lowercase(Locale.getDefault()).contains(q) ||
                item.caption.lowercase(Locale.getDefault()).contains(q) ||
                item.audioTitle.lowercase(Locale.getDefault()).contains(q) ||
                item.dateIso.contains(q)
            matchCat && matchMonth && matchDay && matchFav && matchType && matchQuery
        }
        return when (sortOrder) {
            GallerySortOrder.NEWEST -> filtered.sortedWith(
                compareByDescending<GalleryMediaEntity> { it.dateIso }
                    .thenByDescending { it.timeMinutes }
                    .thenByDescending { it.createdAt }
            )
            GallerySortOrder.OLDEST -> filtered.sortedWith(
                compareBy<GalleryMediaEntity> { it.dateIso }
                    .thenBy { it.timeMinutes }
                    .thenBy { it.createdAt }
            )
            GallerySortOrder.FAVORITES -> filtered.sortedWith(
                compareByDescending<GalleryMediaEntity> { it.isFavorite }
                    .thenByDescending { it.dateIso }
                    .thenByDescending { it.timeMinutes }
            )
        }
    }

    fun groupByDay(items: List<GalleryMediaEntity>): List<Pair<String, List<GalleryMediaEntity>>> =
        items.groupBy { it.dateIso }
            .entries
            .sortedByDescending { it.key }
            .map { (day, list) ->
                day to list.sortedWith(
                    compareByDescending<GalleryMediaEntity> { it.timeMinutes }
                        .thenByDescending { it.createdAt }
                )
            }

    fun groupByMonth(items: List<GalleryMediaEntity>): List<Pair<String, List<GalleryMediaEntity>>> =
        items.groupBy { if (it.dateIso.length >= 7) it.dateIso.substring(0, 7) else it.dateIso }
            .entries
            .sortedByDescending { it.key }
            .map { (month, list) ->
                month to list.sortedWith(
                    compareByDescending<GalleryMediaEntity> { it.dateIso }
                        .thenByDescending { it.timeMinutes }
                )
            }

    fun shuffleDeterministic(
        items: List<GalleryMediaEntity>,
        seed: Long
    ): List<GalleryMediaEntity> {
        if (items.size <= 1) return items
        return items.shuffled(Random(seed))
    }

    fun formatDurationMs(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val m = totalSec / 60L
        val s = totalSec % 60L
        return if (m > 0) "${m}:${s.toString().padStart(2, '0')}" else "${s}s"
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return "Unknown"
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        return when {
            mb >= 1.0 -> String.format(Locale.getDefault(), "%.1f MB", mb)
            kb >= 1.0 -> String.format(Locale.getDefault(), "%.0f KB", kb)
            else -> "$bytes B"
        }
    }

    fun prettyDayLabel(dateIso: String, todayIso: String): String {
        val parsed = runCatching { LocalDate.parse(dateIso) }.getOrNull() ?: return dateIso
        val formatted = parsed.format(DateTimeFormatter.ofPattern("EEE, d MMM yyyy", Locale.getDefault()))
        return if (dateIso == todayIso) "Today • $formatted" else formatted
    }

    fun prettyMonthLabel(monthKey: String): String {
        val parsed = runCatching { YearMonth.parse(monthKey) }.getOrNull() ?: return monthKey
        return parsed.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault()))
    }

    fun formatStoryAge(createdAtMs: Long, nowMs: Long): String {
        val diffMin = ((nowMs - createdAtMs).coerceAtLeast(0L)) / 60_000L
        return when {
            diffMin < 1L -> "Just now"
            diffMin < 60L -> "${diffMin}m ago"
            else -> "${diffMin / 60L}h ago"
        }
    }

    /** Resolves a category's cover media, falling back safely to the newest item if the chosen cover was deleted or removed. */
    fun resolveCategoryCover(
        coverMediaId: String?,
        allMedia: List<GalleryMediaEntity>,
        categoryItems: List<GalleryMediaEntity>
    ): GalleryMediaEntity? {
        if (!coverMediaId.isNullOrBlank()) {
            allMedia.firstOrNull { it.id == coverMediaId }?.let { return it }
        }
        return categoryItems.firstOrNull()
    }

    fun formatSelectionCount(selected: Int, total: Int): String =
        if (total > 0) "$selected of $total selected" else "$selected selected"
}

data class ImportedMediaMetadata(
    val id: String,
    val mediaType: String,
    val localFilePath: String,
    val thumbnailPath: String,
    val mimeType: String,
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val fileSizeBytes: Long,
    val dateIso: String,
    val timeMinutes: Int,
    val suggestedTitle: String
)

data class ImportedAudioMetadata(
    val localFilePath: String,
    val displayName: String,
    val durationMs: Long,
    val artist: String = "",
    val albumArtPath: String = ""
)

/** Manages app-private Gallery storage (no broad MANAGE_EXTERNAL_STORAGE permission required). */
object GalleryStorage {
    private fun rootDir(context: Context): File = File(context.filesDir, "gallery").apply { mkdirs() }
    fun mediaDir(context: Context): File = File(rootDir(context), "media").apply { mkdirs() }
    fun thumbsDir(context: Context): File = File(rootDir(context), "thumbs").apply { mkdirs() }
    fun editedDir(context: Context): File = File(rootDir(context), "edited").apply { mkdirs() }
    fun audioDir(context: Context): File = File(rootDir(context), "audio").apply { mkdirs() }
    fun storiesDir(context: Context): File = File(rootDir(context), "stories").apply { mkdirs() }
    fun shareCacheDir(context: Context): File = File(context.cacheDir, "gallery_share").apply { mkdirs() }

    fun importMediaUri(
        context: Context,
        uri: Uri,
        zoneId: ZoneId = LumaTime.zone(),
        targetDir: File = mediaDir(context)
    ): ImportedMediaMetadata? {
        return runCatching {
            val resolver = context.contentResolver
            val detectedMime = resolver.getType(uri).orEmpty().ifBlank {
                guessMimeFromName(queryDisplayName(context, uri))
            }
            val isVideo = detectedMime.startsWith("video/")
            val ext = extensionForMime(detectedMime, isVideo)
            val id = UUID.randomUUID().toString()
            val outFile = File(targetDir, "${id}.$ext")
            resolver.openInputStream(uri)?.use { input ->
                FileOutputStream(outFile).use { output ->
                    input.copyTo(output, bufferSize = 32 * 1024)
                }
            } ?: return null
            if (!outFile.exists() || outFile.length() == 0L) {
                outFile.delete()
                return null
            }

            val rawName = queryDisplayName(context, uri)
            val cleanTitle = rawName.substringBeforeLast('.').replace('_', ' ').trim().take(60)
            val nowZoned = Instant.now().atZone(zoneId)
            val dateIso = nowZoned.toLocalDate().toString()
            val timeMinutes = nowZoned.hour * 60 + nowZoned.minute

            var width = 0
            var height = 0
            var durationMs = 0L
            var thumbPath = ""

            if (isVideo) {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(outFile.absolutePath)
                    width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                    height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                    durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    val frame = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    if (frame != null) {
                        val thumbFile = File(thumbsDir(context), "${id}_thumb.jpg")
                        saveScaledJpeg(frame, thumbFile, maxDim = 640, quality = 84)
                        thumbPath = thumbFile.absolutePath
                        frame.recycle()
                    }
                } catch (_: Throwable) {
                    // Metadata extraction optional if device lacks codec
                } finally {
                    runCatching { retriever.release() }
                }
            } else {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(outFile.absolutePath, bounds)
                width = bounds.outWidth.coerceAtLeast(0)
                height = bounds.outHeight.coerceAtLeast(0)
                val thumbFile = File(thumbsDir(context), "${id}_thumb.jpg")
                val decoded = decodeSampledBitmapWithExif(outFile.absolutePath, maxDim = 720)
                if (decoded != null) {
                    width = decoded.width
                    height = decoded.height
                    saveScaledJpeg(decoded, thumbFile, maxDim = 640, quality = 84)
                    thumbPath = thumbFile.absolutePath
                    decoded.recycle()
                }
            }

            ImportedMediaMetadata(
                id = id,
                mediaType = if (isVideo) GalleryMediaType.VIDEO.key else GalleryMediaType.PHOTO.key,
                localFilePath = outFile.absolutePath,
                thumbnailPath = thumbPath.ifBlank { outFile.absolutePath },
                mimeType = detectedMime.ifBlank { if (isVideo) "video/mp4" else "image/jpeg" },
                width = width,
                height = height,
                durationMs = durationMs,
                fileSizeBytes = outFile.length(),
                dateIso = dateIso,
                timeMinutes = timeMinutes,
                suggestedTitle = cleanTitle
            )
        }.getOrNull()
    }

    fun copyMediaForStory(context: Context, sourcePath: String): String? {
        return runCatching {
            val src = File(sourcePath)
            if (!src.exists()) return null
            val ext = src.extension.ifBlank { "jpg" }
            val dst = File(storiesDir(context), "story_${UUID.randomUUID()}.$ext")
            src.copyTo(dst, overwrite = true)
            dst.absolutePath
        }.getOrNull()
    }

    fun createThumbnailForStory(context: Context, mediaPath: String, mediaType: String): String {
        val src = File(mediaPath)
        if (!src.exists()) return ""
        return runCatching {
            val thumbFile = File(thumbsDir(context), "story_thumb_${UUID.randomUUID()}.jpg")
            if (mediaType.equals(GalleryMediaType.VIDEO.key, ignoreCase = true)) {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(src.absolutePath)
                    val frame = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: retriever.getFrameAtTime(-1L)
                    if (frame != null) {
                        val ok = saveScaledJpeg(frame, thumbFile, maxDim = 640, quality = 84)
                        frame.recycle()
                        if (ok) thumbFile.absolutePath else ""
                    } else ""
                } finally {
                    runCatching { retriever.release() }
                }
            } else {
                val decoded = decodeSampledBitmapWithExif(src.absolutePath, maxDim = 640)
                if (decoded != null) {
                    val ok = saveScaledJpeg(decoded, thumbFile, maxDim = 640, quality = 84)
                    decoded.recycle()
                    if (ok) thumbFile.absolutePath else ""
                } else ""
            }
        }.getOrDefault("")
    }

    fun probeMediaDurationMs(path: String?): Long {
        if (path.isNullOrBlank()) return 0L
        val file = File(path)
        if (!file.exists()) return 0L
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Throwable) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    fun copyStoryToGalleryMedia(
        context: Context,
        story: GalleryStoryEntity,
        zoneId: ZoneId = LumaTime.zone()
    ): ImportedMediaMetadata? {
        return runCatching {
            val src = File(story.localFilePath)
            if (!src.exists()) return null
            val isVideo = story.mediaType.equals(GalleryMediaType.VIDEO.key, ignoreCase = true)
            val ext = src.extension.ifBlank { if (isVideo) "mp4" else "jpg" }
            val id = UUID.randomUUID().toString()
            val outFile = File(mediaDir(context), "${id}.$ext")
            src.copyTo(outFile, overwrite = true)
            val nowZoned = Instant.now().atZone(zoneId)
            var width = 0
            var height = 0
            var durationMs = story.videoDurationMs
            var thumbPath = ""

            if (isVideo) {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(outFile.absolutePath)
                    width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                    height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                    if (durationMs <= 0L) {
                        durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    }
                    val frame = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    if (frame != null) {
                        val thumbFile = File(thumbsDir(context), "${id}_thumb.jpg")
                        saveScaledJpeg(frame, thumbFile, maxDim = 640, quality = 84)
                        thumbPath = thumbFile.absolutePath
                        frame.recycle()
                    }
                } catch (_: Throwable) {
                    // Optional codec metadata
                } finally {
                    runCatching { retriever.release() }
                }
            } else {
                val decoded = decodeSampledBitmapWithExif(outFile.absolutePath, maxDim = 720)
                if (decoded != null) {
                    width = decoded.width
                    height = decoded.height
                    val thumbFile = File(thumbsDir(context), "${id}_thumb.jpg")
                    saveScaledJpeg(decoded, thumbFile, maxDim = 640, quality = 84)
                    thumbPath = thumbFile.absolutePath
                    decoded.recycle()
                }
            }

            ImportedMediaMetadata(
                id = id,
                mediaType = if (isVideo) GalleryMediaType.VIDEO.key else GalleryMediaType.PHOTO.key,
                localFilePath = outFile.absolutePath,
                thumbnailPath = thumbPath.ifBlank { outFile.absolutePath },
                mimeType = guessMimeFromName(outFile.name),
                width = width,
                height = height,
                durationMs = durationMs,
                fileSizeBytes = outFile.length(),
                dateIso = nowZoned.toLocalDate().toString(),
                timeMinutes = nowZoned.hour * 60 + nowZoned.minute,
                suggestedTitle = story.caption.trim().take(50).ifBlank { "Saved Story" }
            )
        }.getOrNull()
    }

    fun importAudioArtUri(context: Context, uri: Uri): String? {
        return runCatching {
            val outFile = File(thumbsDir(context), "audio_art_${UUID.randomUUID()}.jpg")
            context.contentResolver.openInputStream(uri)?.use { input ->
                val bmp = BitmapFactory.decodeStream(input) ?: return null
                val ok = saveScaledJpeg(bmp, outFile, maxDim = 512, quality = 88)
                bmp.recycle()
                if (ok) outFile.absolutePath else null
            }
        }.getOrNull()
    }

    fun importAudioUri(context: Context, uri: Uri): ImportedAudioMetadata? {
        return runCatching {
            val resolver = context.contentResolver
            val rawName = queryDisplayName(context, uri)
            val fallbackName = rawName.substringBeforeLast('.').replace('_', ' ').trim().ifBlank { "Audio clip" }
            val ext = rawName.substringAfterLast('.', "").lowercase(Locale.getDefault())
                .takeIf { it in setOf("mp3", "m4a", "wav", "ogg", "aac", "flac") } ?: "mp3"
            val audioId = UUID.randomUUID().toString()
            val outFile = File(audioDir(context), "audio_${audioId}.$ext")
            resolver.openInputStream(uri)?.use { input ->
                FileOutputStream(outFile).use { output ->
                    input.copyTo(output, bufferSize = 32 * 1024)
                }
            } ?: return null
            if (!outFile.exists() || outFile.length() == 0L) {
                outFile.delete()
                return null
            }
            var durationMs = 0L
            var metaTitle = ""
            var metaArtist = ""
            var albumArtPath = ""
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(outFile.absolutePath)
                durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                metaTitle = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE).orEmpty().trim()
                metaArtist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty().trim()
                val embedded = retriever.embeddedPicture
                if (embedded != null && embedded.isNotEmpty()) {
                    val artBmp = BitmapFactory.decodeByteArray(embedded, 0, embedded.size)
                    if (artBmp != null) {
                        val artFile = File(thumbsDir(context), "audio_art_${audioId}.jpg")
                        if (saveScaledJpeg(artBmp, artFile, maxDim = 512, quality = 88)) {
                            albumArtPath = artFile.absolutePath
                        }
                        artBmp.recycle()
                    }
                }
            } catch (_: Throwable) {
                // Ignore metadata/album art lookup failure
            } finally {
                runCatching { retriever.release() }
            }
            ImportedAudioMetadata(
                localFilePath = outFile.absolutePath,
                displayName = metaTitle.ifBlank { fallbackName }.take(80),
                durationMs = durationMs,
                artist = metaArtist.take(80),
                albumArtPath = albumArtPath
            )
        }.getOrNull()
    }

    fun deleteIfPrivate(context: Context, path: String?) {
        if (path.isNullOrBlank()) return
        runCatching {
            val f = File(path)
            val privateRoot = rootDir(context).canonicalPath + File.separator
            if (f.exists() && f.canonicalPath.startsWith(privateRoot)) {
                f.delete()
            }
        }
    }

    fun decodeSampledBitmapWithExif(path: String, maxDim: Int = 1600): Bitmap? {
        return runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, opts)
            val srcW = opts.outWidth
            val srcH = opts.outHeight
            if (srcW <= 0 || srcH <= 0) return null
            var inSample = 1
            while (max(srcW / inSample, srcH / inSample) > maxDim * 2) {
                inSample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = inSample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val raw = BitmapFactory.decodeFile(path, decodeOpts) ?: return null
            val rotated = applyExifRotation(raw, path)
            if (max(rotated.width, rotated.height) <= maxDim) return rotated
            val scale = maxDim.toFloat() / max(rotated.width, rotated.height).toFloat()
            val scaled = Bitmap.createScaledBitmap(
                rotated,
                (rotated.width * scale).toInt().coerceAtLeast(1),
                (rotated.height * scale).toInt().coerceAtLeast(1),
                true
            )
            if (scaled !== rotated) rotated.recycle()
            scaled
        }.getOrNull()
    }

    fun saveScaledJpeg(bitmap: Bitmap, dest: File, maxDim: Int = 1920, quality: Int = 90): Boolean {
        return runCatching {
            val outBmp = if (max(bitmap.width, bitmap.height) > maxDim) {
                val scale = maxDim.toFloat() / max(bitmap.width, bitmap.height).toFloat()
                Bitmap.createScaledBitmap(
                    bitmap,
                    (bitmap.width * scale).toInt().coerceAtLeast(1),
                    (bitmap.height * scale).toInt().coerceAtLeast(1),
                    true
                )
            } else {
                bitmap
            }
            FileOutputStream(dest).use { stream ->
                outBmp.compress(Bitmap.CompressFormat.JPEG, quality, stream)
            }
            if (outBmp !== bitmap) outBmp.recycle()
            true
        }.getOrDefault(false)
    }

    private fun applyExifRotation(bitmap: Bitmap, path: String): Bitmap {
        val orientation = runCatching {
            ExifInterface(path).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            else -> return bitmap
        }
        return runCatching {
            val transformed = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (transformed !== bitmap) bitmap.recycle()
            transformed
        }.getOrDefault(bitmap)
    }

    private fun queryDisplayName(context: Context, uri: Uri): String {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull().orEmpty().ifBlank { uri.lastPathSegment.orEmpty().ifBlank { "memory" } }
    }

    private fun guessMimeFromName(name: String): String {
        val lower = name.lowercase(Locale.getDefault())
        return when {
            lower.endsWith(".mp4") -> "video/mp4"
            lower.endsWith(".mov") -> "video/quicktime"
            lower.endsWith(".mkv") -> "video/x-matroska"
            lower.endsWith(".webm") -> "video/webm"
            lower.endsWith(".png") -> "image/png"
            lower.endsWith(".webp") -> "image/webp"
            lower.endsWith(".gif") -> "image/gif"
            else -> "image/jpeg"
        }
    }

    private fun extensionForMime(mime: String, isVideo: Boolean): String = when (mime.lowercase(Locale.getDefault())) {
        "image/png" -> "png"
        "image/webp" -> "webp"
        "image/gif" -> "gif"
        "video/mp4" -> "mp4"
        "video/webm" -> "webm"
        "video/quicktime" -> "mov"
        "video/x-matroska" -> "mkv"
        else -> if (isVideo) "mp4" else "jpg"
    }
}

/** Synthesizes a soft 30-second ambient chord WAV locally so LUMA always has a built-in music clip. */
object GalleryDefaultAudio {
    const val DEFAULT_CLIP_LABEL = "Soft Botanical (Default Clip)"
    private const val SAMPLE_RATE = 16_000
    private const val DURATION_SEC = 30

    fun ensureDefaultClipFile(context: Context): File {
        val file = File(GalleryStorage.audioDir(context), "luma_default_clip.wav")
        if (file.exists() && file.length() > 10_000L) return file
        runCatching {
            val totalSamples = SAMPLE_RATE * DURATION_SEC
            val pcm = ByteArray(totalSamples * 2)
            // Warm gentle pentatonic progression: Fmaj7 -> Dm7 -> Bbmaj7 -> C6
            val chords = listOf(
                doubleArrayOf(174.61, 220.00, 261.63, 329.63),
                doubleArrayOf(146.83, 220.00, 261.63, 349.23),
                doubleArrayOf(233.08, 293.66, 349.23, 440.00),
                doubleArrayOf(196.00, 261.63, 329.63, 392.00)
            )
            val buffer = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until totalSamples) {
                val t = i.toDouble() / SAMPLE_RATE
                val chordIdx = ((t / 7.5).toInt()) % chords.size
                val chordLocal = t % 7.5
                val env = when {
                    chordLocal < 0.8 -> chordLocal / 0.8
                    chordLocal > 6.3 -> ((7.5 - chordLocal) / 1.2).coerceAtLeast(0.0)
                    else -> 1.0
                }
                val masterFade = when {
                    t < 1.0 -> t
                    t > DURATION_SEC - 1.5 -> ((DURATION_SEC - t) / 1.5).coerceAtLeast(0.0)
                    else -> 1.0
                }
                val chord = chords[chordIdx]
                var sample = 0.0
                chord.forEachIndexed { idx, freq ->
                    val wobble = 1.0 + 0.002 * sin(2.0 * PI * (0.25 + idx * 0.07) * t)
                    sample += sin(2.0 * PI * freq * wobble * t) / chord.size
                }
                val value = (sample * env * masterFade * 0.22 * Short.MAX_VALUE)
                    .toInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                buffer.putShort(value.toShort())
            }
            writeWav(file, pcm, SAMPLE_RATE)
        }
        return file
    }

    private fun writeWav(dest: File, pcm: ByteArray, sampleRate: Int) {
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        val byteRate = sampleRate * 2
        header.put("RIFF".toByteArray())
        header.putInt(36 + pcm.size)
        header.put("WAVE".toByteArray())
        header.put("fmt ".toByteArray())
        header.putInt(16)
        header.putShort(1) // PCM
        header.putShort(1) // Mono
        header.putInt(sampleRate)
        header.putInt(byteRate)
        header.putShort(2) // Block align
        header.putShort(16) // Bits per sample
        header.put("data".toByteArray())
        header.putInt(pcm.size)
        FileOutputStream(dest).use { out ->
            out.write(header.array())
            out.write(pcm)
        }
    }
}

/** Lightweight clip-bounded MediaPlayer wrapper for Gallery posts & stories. */
class GalleryAudioPlayer {
    private var player: MediaPlayer? = null
    private val handler = Handler(Looper.getMainLooper())
    private var stopRunnable: Runnable? = null
    private var muted: Boolean = false
    var activeKey: String? = null
        private set

    fun setMuted(mute: Boolean) {
        muted = mute
        val vol = if (mute) 0f else 1f
        player?.let { mp ->
            runCatching { mp.setVolume(vol, vol) }
        }
    }

    fun playClip(
        context: Context,
        key: String,
        audioPath: String?,
        useBuiltIn: Boolean,
        startMs: Long,
        durationMs: Long,
        loop: Boolean = true,
        isMuted: Boolean = muted,
        onEnded: () -> Unit = {}
    ) {
        stop()
        muted = isMuted
        val resolvedPath = if (useBuiltIn) {
            GalleryDefaultAudio.ensureDefaultClipFile(context).absolutePath
        } else {
            audioPath?.takeIf { File(it).exists() }
        } ?: return

        val (safeStart, safeDuration) = GalleryDomain.clampAudioClip(startMs, durationMs)
        runCatching {
            val mp = MediaPlayer().apply {
                setDataSource(resolvedPath)
                isLooping = false
                prepare()
                val vol = if (muted) 0f else 1f
                setVolume(vol, vol)
                val total = duration.toLong().coerceAtLeast(1_000L)
                val seekPos = safeStart.coerceAtMost((total - 500L).coerceAtLeast(0L)).toInt()
                seekTo(seekPos)
                setOnCompletionListener {
                    if (loop && activeKey == key) {
                        runCatching {
                            seekTo(seekPos)
                            start()
                            scheduleStop(key, safeDuration, loop, seekPos, onEnded)
                        }
                    } else {
                        activeKey = null
                        onEnded()
                    }
                }
                start()
            }
            player = mp
            activeKey = key
            scheduleStop(key, safeDuration, loop, safeStart.toInt(), onEnded)
        }
    }

    private fun scheduleStop(
        key: String,
        durationMs: Long,
        loop: Boolean,
        seekPosMs: Int,
        onEnded: () -> Unit
    ) {
        stopRunnable?.let { handler.removeCallbacks(it) }
        val r = Runnable {
            val mp = player ?: return@Runnable
            if (activeKey != key) return@Runnable
            if (loop) {
                runCatching {
                    mp.seekTo(seekPosMs.coerceAtMost((mp.duration - 200).coerceAtLeast(0)))
                    mp.start()
                    scheduleStop(key, durationMs, true, seekPosMs, onEnded)
                }
            } else {
                stop()
                onEnded()
            }
        }
        stopRunnable = r
        handler.postDelayed(r, durationMs)
    }

    fun stop() {
        stopRunnable?.let { handler.removeCallbacks(it) }
        stopRunnable = null
        activeKey = null
        player?.let { mp ->
            runCatching {
                if (mp.isPlaying) mp.stop()
                mp.reset()
                mp.release()
            }
        }
        player = null
    }
}

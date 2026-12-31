package io.github.impostor343.luma.sync

import android.content.Context
import android.content.Intent
import android.os.Bundle
import io.github.impostor343.luma.data.db.LumaDatabase
import io.github.impostor343.luma.data.db.MediaSyncMetaEntity
import io.github.impostor343.luma.data.db.MediaSyncTombstoneEntity
import io.github.impostor343.luma.domain.LumaTime
import io.github.impostor343.luma.widgets.LumaWidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

data class LumaMediaSyncResult(
    val ok: Boolean,
    val connectionStatus: LumaMediaConnectionStatus,
    val message: String,
    val pulledStats: MediaSyncMergeStats = MediaSyncMergeStats(),
    val pushedStats: MediaSyncMergeStats = MediaSyncMergeStats(),
    val remoteAppVersion: String = "",
    val remoteReviewCount: Int = 0,
    val remoteSeriesCount: Int = 0,
    val remoteTopListCount: Int = 0
)

/**
 * Outbound signature-verified 2-way sync client calling Luma Media's ContentProvider
 * (content://io.github.impostor343.lumamedia.mediasync) plus offline JSON bundle fallback.
 */
class LumaMediaSyncClient(context: Context) {
    private val appContext = context.applicationContext
    private val db: LumaDatabase = LumaDatabase.getInstance(appContext)
    private val coversDir: File = File(appContext.filesDir, "covers")

    private val syncMutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val autoSyncDirty = AtomicBoolean(false)
    private val autoSyncRunning = AtomicBoolean(false)
    @Volatile
    private var debounceTimerJob: Job? = null

    fun checkConnectionStatus(): LumaMediaConnectionStatus =
        LumaMediaSyncAuth.getConnectionStatus(appContext)

    fun openLumaMediaApp(): Boolean {
        val launch = appContext.packageManager.getLaunchIntentForPackage(
            LumaMediaSyncContract.LUMA_MEDIA_PACKAGE
        ) ?: return false
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            appContext.startActivity(launch)
            true
        }.getOrDefault(false)
    }

    /**
     * Silently schedules a debounced 2-way sync in the background if Luma Media is installed
     * and shares the same signing certificate. Safe to invoke on every save/delete.
     *
     * IMPORTANT: Never cancels an in-flight syncTwoWay() coroutine — if a sync is already
     * executing, flags [autoSyncDirty] so a follow-up push runs immediately after completion.
     */
    fun scheduleSilentAutoSync(debounceMs: Long = 650L) {
        if (checkConnectionStatus() != LumaMediaConnectionStatus.LINKED) return
        autoSyncDirty.set(true)
        if (autoSyncRunning.get()) {
            // Current in-flight worker loop will pick up autoSyncDirty right after it finishes.
            return
        }
        debounceTimerJob?.cancel()
        debounceTimerJob = scope.launch {
            if (debounceMs > 0L) delay(debounceMs)
            drainAutoSyncLoop()
        }
    }

    private suspend fun drainAutoSyncLoop() {
        if (!autoSyncRunning.compareAndSet(false, true)) return
        try {
            while (autoSyncDirty.getAndSet(false)) {
                runCatching { syncTwoWay() }
                if (autoSyncDirty.get()) {
                    delay(250L)
                }
            }
        } finally {
            autoSyncRunning.set(false)
            // Guard against race where dirty was set right before autoSyncRunning flipped false
            if (autoSyncDirty.get()) {
                scope.launch { drainAutoSyncLoop() }
            }
        }
    }

    suspend fun recordTombstone(kind: String, entityId: String, deletedAt: Long = System.currentTimeMillis()) {
        if (entityId.isBlank()) return
        val normKind = kind.trim().uppercase()
        db.mediaSyncDao().upsertTombstone(
            MediaSyncTombstoneEntity(
                compositeKey = MediaSyncTombstoneEntity.keyOf(normKind, entityId),
                kind = normKind,
                entityId = entityId,
                deletedAt = deletedAt
            )
        )
    }

    suspend fun clearTombstone(kind: String, entityId: String) {
        if (entityId.isBlank()) return
        val normKind = kind.trim().uppercase()
        db.mediaSyncDao().deleteTombstone(MediaSyncTombstoneEntity.keyOf(normKind, entityId))
    }

    /**
     * Executes full offline 2-way sync:
     * METHOD_HANDSHAKE -> METHOD_PULL_SNAPSHOT -> LWW merge -> Binder-safe chunked METHOD_PUSH_DELTAS.
     */
    suspend fun syncTwoWay(): LumaMediaSyncResult = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            val status = checkConnectionStatus()
            if (status == LumaMediaConnectionStatus.NOT_INSTALLED) {
                saveMetaError("Luma Media is not installed on this device.")
                return@withLock LumaMediaSyncResult(
                    ok = false,
                    connectionStatus = status,
                    message = "Luma Media is not installed. You can still use JSON export/import."
                )
            }
            if (status == LumaMediaConnectionStatus.SIGNING_MISMATCH) {
                saveMetaError("Signing certificate mismatch with Luma Media.")
                return@withLock LumaMediaSyncResult(
                    ok = false,
                    connectionStatus = status,
                    message = "Signing mismatch: install both apps from the same release or debug build."
                )
            }
            if (!LumaMediaSyncAuth.isTrustedMediaProviderAvailable(appContext)) {
                saveMetaError("Luma Media sync provider not found (update Luma Media).")
                return@withLock LumaMediaSyncResult(
                    ok = false,
                    connectionStatus = status,
                    message = "Luma Media provider unavailable. Please update Luma Media."
                )
            }

            // 1. HANDSHAKE
            val handshakeExtras = Bundle().apply {
                putString(LumaMediaSyncContract.KEY_CALLER_PACKAGE, appContext.packageName)
            }
            val handshakeReply = callRemoteProvider(LumaMediaSyncContract.METHOD_HANDSHAKE, handshakeExtras)
                .getOrElse { err ->
                    return@withLock failWith(
                        "Unable to reach Luma Media sync bridge (${formatIpcError(err)}).",
                        if (err is SecurityException) LumaMediaConnectionStatus.SIGNING_MISMATCH else status
                    )
                }

            if (!handshakeReply.getBoolean(LumaMediaSyncContract.KEY_OK, false)) {
                val errStatus = handshakeReply.getString(LumaMediaSyncContract.KEY_STATUS).orEmpty()
                val errMsg = handshakeReply.getString(LumaMediaSyncContract.KEY_ERROR_MESSAGE)
                    ?.ifBlank { null } ?: "Handshake rejected ($errStatus)"
                val resolvedStatus = if (errStatus == LumaMediaSyncContract.STATUS_UNAUTHORIZED) {
                    LumaMediaConnectionStatus.SIGNING_MISMATCH
                } else status
                return@withLock failWith(errMsg, resolvedStatus)
            }

            val remoteVersion = handshakeReply.getString(LumaMediaSyncContract.KEY_APP_VERSION).orEmpty()
            val remoteReviews = handshakeReply.getInt(LumaMediaSyncContract.KEY_REVIEW_COUNT, 0)
            val remoteSeries = handshakeReply.getInt(LumaMediaSyncContract.KEY_SERIES_COUNT, 0)
            val remoteTopLists = handshakeReply.getInt(LumaMediaSyncContract.KEY_TOP_LIST_COUNT, 0)

            // 2. PULL SNAPSHOT WITH RESILIENT FALLBACK LADDER
            val nowPullMs = System.currentTimeMillis()
            val lastPullEpochMs = db.mediaSyncDao().getMetaValue("last_pull_epoch_ms")?.toLongOrNull() ?: 0L
            val fullPreviouslyOversized =
                db.mediaSyncDao().getMetaValue("last_pull_full_oversized") == "true"
            val pullOutcome = pullSnapshotResilient(
                lastPullEpochMs = lastPullEpochMs,
                nowMillis = nowPullMs,
                preferIncrementalFirst = fullPreviouslyOversized
            )

            var pulledStats = MediaSyncMergeStats()
            var pullError: Throwable? = null
            var pullUsedPartialWindow = false
            var pullHadAuthError = false

            when (pullOutcome) {
                is PullOutcome.Success -> {
                    pullUsedPartialWindow = pullOutcome.spec.isPartialWindow
                    val incomingJson = pullOutcome.reply.getString(LumaMediaSyncContract.KEY_PAYLOAD_JSON).orEmpty()
                    if (incomingJson.isNotBlank()) {
                        val incomingBundle = LumaMediaSyncCodec.decode(incomingJson).getOrElse { err ->
                            return@withLock failWith("Invalid snapshot from Luma Media: ${err.message}", status)
                        }
                        // 3. LWW MERGE INTO LOCAL DB
                        pulledStats = LumaMediaSyncEngine.mergeIncomingBundleIntoDb(
                            db = db,
                            coversDir = coversDir,
                            incoming = incomingBundle,
                            zone = LumaTime.zone()
                        )
                    }
                    val fullAttemptOversized = pullOutcome.spec.sinceUpdatedAt > 0L && !pullOutcome.spec.isPartialWindow
                    val metaUpdates = mutableListOf(
                        MediaSyncMetaEntity("last_pull_full_oversized", fullAttemptOversized.toString())
                    )
                    if (!pullOutcome.spec.isPartialWindow) {
                        metaUpdates += MediaSyncMetaEntity("last_pull_epoch_ms", nowPullMs.toString())
                    }
                    db.mediaSyncDao().putAllMeta(metaUpdates)
                }
                is PullOutcome.Failure -> {
                    pullError = pullOutcome.error
                    pullHadAuthError = pullOutcome.isAuthError
                    if (pullHadAuthError) {
                        return@withLock failWith(
                            pullOutcome.error.message ?: "Unauthorized Luma Media pull",
                            LumaMediaConnectionStatus.SIGNING_MISMATCH
                        )
                    }
                }
            }

            // 4. PUSH DELTAS / POST-MERGE SNAPSHOT BACK TO LUMA MEDIA IN BINDER-SAFE CHUNKS
            // Even if pull failed due to a remote IPC limit/empty reply, LWW guarantees outbound
            // push is safe (older local records never overwrite newer remote records in Luma Media).
            val nowMs = System.currentTimeMillis()
            val postMergeLocal = LumaMediaSyncEngine.loadLocalSnapshot(db)
            val outboundBundle = LumaMediaSyncEngine.buildOutboundSnapshot(
                local = postMergeLocal,
                today = LocalDate.now(LumaTime.zone()),
                sinceUpdatedAt = 0L,
                nowMillis = nowMs,
                coverEncoder = { uri -> LumaMediaCoverCodec.encodeAndroidCoverToBase64(appContext, uri) }
            )
            val outboundChunks = LumaMediaSyncEngine.splitBundleForIpc(outboundBundle)
            val batchRoot = "luma_cal_${UUID.randomUUID().toString().take(10)}"

            var pushedAdded = 0
            var pushedUpdated = 0
            var pushedDeleted = 0
            var pushedSkipped = 0
            var pushedConflicts = 0
            var ackTs = nowMs

            for ((index, chunk) in outboundChunks.withIndex()) {
                val batchId = if (outboundChunks.size == 1) batchRoot else "${batchRoot}_${index + 1}of${outboundChunks.size}"
                val chunkReply = pushChunkWithFallback(chunk, batchId).getOrElse { err ->
                    val prefix = if (pullError != null) {
                        "Pull failed (${formatIpcError(pullError)}); push deltas failed"
                    } else {
                        "Push deltas to Luma Media failed"
                    }
                    return@withLock failWith("$prefix (${formatIpcError(err)}).", status)
                }

                if (!chunkReply.getBoolean(LumaMediaSyncContract.KEY_OK, false)) {
                    val errMsg = chunkReply.getString(LumaMediaSyncContract.KEY_ERROR_MESSAGE)
                        ?.ifBlank { null } ?: "Push failed (${chunkReply.getString(LumaMediaSyncContract.KEY_STATUS)})"
                    return@withLock failWith(errMsg, status)
                }

                pushedAdded += chunkReply.getInt(LumaMediaSyncContract.KEY_ADDED, 0)
                pushedUpdated += chunkReply.getInt(LumaMediaSyncContract.KEY_UPDATED, 0)
                pushedDeleted += chunkReply.getInt(LumaMediaSyncContract.KEY_DELETED, 0)
                pushedSkipped += chunkReply.getInt(LumaMediaSyncContract.KEY_SKIPPED, 0)
                pushedConflicts += chunkReply.getInt(LumaMediaSyncContract.KEY_CONFLICTS, 0)
                ackTs = maxOf(ackTs, chunkReply.getLong(LumaMediaSyncContract.KEY_ACK_TIMESTAMP, nowMs))
            }

            val pushedStats = MediaSyncMergeStats(
                added = pushedAdded,
                updated = pushedUpdated,
                deleted = pushedDeleted,
                skipped = pushedSkipped,
                conflicts = pushedConflicts
            )

            val summary = buildString {
                if (pullError != null) {
                    append("Pull failed · Pushed +${pushedStats.added}/${pushedStats.updated}/${pushedStats.deleted}")
                } else {
                    append("Pulled +${pulledStats.added}/${pulledStats.updated}/${pulledStats.deleted}")
                    append(" · Pushed +${pushedStats.added}/${pushedStats.updated}/${pushedStats.deleted}")
                    if (pullUsedPartialWindow) {
                        append(" (recent window)")
                    }
                }
            }

            val finalErrorMsg = if (pullError != null) {
                "Pull snapshot from Luma Media failed (${formatIpcError(pullError)}). Outbound push succeeded."
            } else {
                ""
            }

            db.mediaSyncDao().putAllMeta(
                listOf(
                    MediaSyncMetaEntity("last_sync_at", Instant.ofEpochMilli(ackTs).toString()),
                    MediaSyncMetaEntity("last_sync_epoch_ms", ackTs.toString()),
                    MediaSyncMetaEntity("last_summary", summary),
                    MediaSyncMetaEntity("last_error", finalErrorMsg),
                    MediaSyncMetaEntity("remote_app_version", remoteVersion),
                    MediaSyncMetaEntity("remote_review_count", remoteReviews.toString()),
                    MediaSyncMetaEntity("remote_series_count", remoteSeries.toString()),
                    MediaSyncMetaEntity("remote_top_list_count", remoteTopLists.toString())
                )
            )

            if (pulledStats.totalChanged > 0) {
                LumaWidgetUpdater.refreshAll(appContext)
            }

            if (pullError != null) {
                val msg = if (pushedStats.totalChanged > 0) {
                    "Pushed +${pushedStats.added}/+${pushedStats.updated} to Luma Media, but pull failed (${formatIpcError(pullError)})."
                } else {
                    "Pull snapshot from Luma Media failed (${formatIpcError(pullError)})."
                }
                return@withLock LumaMediaSyncResult(
                    ok = false,
                    connectionStatus = LumaMediaConnectionStatus.LINKED,
                    message = msg,
                    pulledStats = pulledStats,
                    pushedStats = pushedStats,
                    remoteAppVersion = remoteVersion,
                    remoteReviewCount = remoteReviews,
                    remoteSeriesCount = remoteSeries,
                    remoteTopListCount = remoteTopLists
                )
            }

            val userMsg = if (pulledStats.totalChanged == 0 && pushedStats.totalChanged == 0) {
                "Luma Media is already up to date."
            } else {
                "Synced with Luma Media ($summary)."
            }

            LumaMediaSyncResult(
                ok = true,
                connectionStatus = LumaMediaConnectionStatus.LINKED,
                message = userMsg,
                pulledStats = pulledStats,
                pushedStats = pushedStats,
                remoteAppVersion = remoteVersion,
                remoteReviewCount = remoteReviews,
                remoteSeriesCount = remoteSeries,
                remoteTopListCount = remoteTopLists
            )
        }
    }

    private sealed interface PullOutcome {
        data class Success(
            val reply: Bundle,
            val spec: LumaMediaSyncEngine.PullAttemptSpec
        ) : PullOutcome

        data class Failure(
            val error: Throwable,
            val isAuthError: Boolean = false
        ) : PullOutcome
    }

    private suspend fun pullSnapshotResilient(
        lastPullEpochMs: Long,
        nowMillis: Long,
        preferIncrementalFirst: Boolean
    ): PullOutcome {
        val attempts = LumaMediaSyncEngine.buildPullAttempts(
            lastPullEpochMs = lastPullEpochMs,
            nowMillis = nowMillis,
            preferIncrementalFirst = preferIncrementalFirst
        )
        var lastError: Throwable? = null

        for ((index, spec) in attempts.withIndex()) {
            val pullExtras = Bundle().apply {
                putLong(LumaMediaSyncContract.KEY_SINCE_UPDATED_AT, spec.sinceUpdatedAt)
                putString(LumaMediaSyncContract.KEY_CALLER_PACKAGE, appContext.packageName)
                putBoolean(LumaMediaSyncContract.KEY_INCLUDE_COVERS, spec.includeCovers)
                putBoolean(LumaMediaSyncContract.KEY_STRIP_COVERS, !spec.includeCovers)
                putInt(LumaMediaSyncContract.KEY_MAX_PAYLOAD_CHARS, spec.maxPayloadChars)
            }

            val callResult = callRemoteProvider(LumaMediaSyncContract.METHOD_PULL_SNAPSHOT, pullExtras)
            val err = callResult.exceptionOrNull()
            if (err != null) {
                if (err is SecurityException) {
                    return PullOutcome.Failure(err, isAuthError = true)
                }
                lastError = err
                if (index < attempts.lastIndex) {
                    if (err is android.os.DeadObjectException || err.cause is android.os.DeadObjectException) {
                        delay(150L)
                    }
                    continue
                }
                break
            }

            val reply = callResult.getOrThrow()
            if (reply.getBoolean(LumaMediaSyncContract.KEY_OK, false)) {
                return PullOutcome.Success(reply = reply, spec = spec)
            }

            val errStatus = reply.getString(LumaMediaSyncContract.KEY_STATUS).orEmpty()
            val errMsg = reply.getString(LumaMediaSyncContract.KEY_ERROR_MESSAGE)
                ?.ifBlank { null } ?: "Pull snapshot failed ($errStatus)"
            val statusErr = IllegalStateException(errMsg)
            if (errStatus == LumaMediaSyncContract.STATUS_UNAUTHORIZED) {
                return PullOutcome.Failure(statusErr, isAuthError = true)
            }
            lastError = statusErr
            // Retry smaller windows/cover-free if the provider returned a non-auth error on full pull
        }

        return PullOutcome.Failure(
            error = lastError ?: IllegalStateException("Luma Media returned empty response for ${LumaMediaSyncContract.METHOD_PULL_SNAPSHOT}")
        )
    }

    /**
     * Pushes a single Binder-sized chunk, automatically retrying without Base64 cover images
     * if Android Binder rejects the transaction size or returns an empty/dead reply.
     */
    private fun pushChunkWithFallback(chunk: LumaMediaSyncBundle, batchId: String): Result<Bundle> {
        val primaryJson = LumaMediaSyncCodec.encode(chunk)
        val primaryExtras = Bundle().apply {
            putString(LumaMediaSyncContract.KEY_PAYLOAD_JSON, primaryJson)
            putString(LumaMediaSyncContract.KEY_BATCH_ID, batchId)
            putString(LumaMediaSyncContract.KEY_CALLER_PACKAGE, appContext.packageName)
        }
        val firstAttempt = callRemoteProvider(LumaMediaSyncContract.METHOD_PUSH_DELTAS, primaryExtras)
        if (firstAttempt.isSuccess) return firstAttempt

        val err = firstAttempt.exceptionOrNull()
        val hasCovers = chunk.reviews.any { !it.coverImageBase64.isNullOrBlank() }
        val isRecoverableIpcError = err is android.os.TransactionTooLargeException ||
            err?.cause is android.os.TransactionTooLargeException ||
            err is android.os.DeadObjectException ||
            err?.cause is android.os.DeadObjectException ||
            err is IllegalStateException
        if (hasCovers && isRecoverableIpcError) {
            val stripped = chunk.copy(reviews = chunk.reviews.map { it.copy(coverImageBase64 = null) })
            val fallbackExtras = Bundle().apply {
                putString(LumaMediaSyncContract.KEY_PAYLOAD_JSON, LumaMediaSyncCodec.encode(stripped))
                putString(LumaMediaSyncContract.KEY_BATCH_ID, "${batchId}_nocover")
                putString(LumaMediaSyncContract.KEY_CALLER_PACKAGE, appContext.packageName)
            }
            return callRemoteProvider(LumaMediaSyncContract.METHOD_PUSH_DELTAS, fallbackExtras)
        }
        return firstAttempt
    }

    /** Offline JSON fallback export (Schema v2). */
    suspend fun exportSyncBundleJson(): String = withContext(Dispatchers.IO) {
        val local = LumaMediaSyncEngine.loadLocalSnapshot(db)
        val bundle = LumaMediaSyncEngine.buildOutboundSnapshot(
            local = local,
            today = LocalDate.now(LumaTime.zone()),
            sinceUpdatedAt = 0L,
            nowMillis = System.currentTimeMillis(),
            coverEncoder = { uri -> LumaMediaCoverCodec.encodeAndroidCoverToBase64(appContext, uri) }
        )
        LumaMediaSyncCodec.encode(bundle)
    }

    /** Offline JSON fallback import with LWW merge (Schema v1..v2). */
    suspend fun importSyncBundleJson(rawJson: String): Result<MediaSyncMergeStats> = withContext(Dispatchers.IO) {
        val parsed = LumaMediaSyncCodec.decode(rawJson).getOrElse { return@withContext Result.failure(it) }
        runCatching {
            val stats = LumaMediaSyncEngine.mergeIncomingBundleIntoDb(
                db = db,
                coversDir = coversDir,
                incoming = parsed,
                zone = LumaTime.zone()
            )
            val nowMs = System.currentTimeMillis()
            db.mediaSyncDao().putAllMeta(
                listOf(
                    MediaSyncMetaEntity("last_sync_at", Instant.ofEpochMilli(nowMs).toString()),
                    MediaSyncMetaEntity("last_sync_epoch_ms", nowMs.toString()),
                    MediaSyncMetaEntity(
                        "last_summary",
                        "JSON import: +${stats.added} added · ${stats.updated} updated · ${stats.deleted} deleted"
                    ),
                    MediaSyncMetaEntity("last_error", "")
                )
            )
            if (stats.totalChanged > 0) {
                LumaWidgetUpdater.refreshAll(appContext)
            }
            stats
        }
    }

    private fun callRemoteProvider(method: String, extras: Bundle): Result<Bundle> {
        return runCatching {
            val client = appContext.contentResolver.acquireUnstableContentProviderClient(
                LumaMediaSyncContract.LUMA_MEDIA_URI
            ) ?: throw IllegalStateException("Luma Media sync provider unavailable")
            try {
                val reply = client.call(method, null, extras)
                reply ?: throw IllegalStateException("Luma Media returned empty response for $method")
            } finally {
                runCatching { client.close() }
            }
        }
    }

    private fun formatIpcError(err: Throwable): String {
        val name = err::class.java.simpleName.ifBlank { "IPCError" }
        val msg = err.message?.trim().orEmpty()
        return if (msg.isNotBlank()) "$name: $msg" else name
    }

    private suspend fun saveMetaError(message: String) {
        db.mediaSyncDao().putMeta(MediaSyncMetaEntity("last_error", message))
    }

    private suspend fun failWith(message: String, status: LumaMediaConnectionStatus): LumaMediaSyncResult {
        saveMetaError(message)
        return LumaMediaSyncResult(
            ok = false,
            connectionStatus = status,
            message = message
        )
    }
}

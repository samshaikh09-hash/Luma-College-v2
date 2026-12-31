package io.github.impostor343.luma.sync

import android.content.Context
import android.os.Bundle
import io.github.impostor343.luma.data.db.LumaDatabase
import io.github.impostor343.luma.widgets.LumaWidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Automatic two-way offline synchronization client between Luma College and Luma.
 * Silently syncs in the background on launch, resume, and after college changes
 * whenever Luma's signature-verified bridge is reachable.
 */
class LumaCollegeSyncClient(
    private val context: Context,
    private val db: LumaDatabase
) {
    private val appContext = context.applicationContext
    private val engine = LumaCollegeSyncEngine(db)
    private val prefs = appContext.getSharedPreferences("luma_college_sync", Context.MODE_PRIVATE)
    private val syncInProgress = AtomicBoolean(false)
    @Volatile
    private var autoSyncJob: Job? = null
    @Volatile
    private var lastAttemptMs: Long = 0L

    fun lastSyncTimestampMs(): Long = prefs.getLong("last_sync_ms", 0L)

    fun lastSyncSummary(): String = prefs.getString("last_sync_summary", "").orEmpty()

    fun connectionStatus(): LumaCollegeConnectionStatus =
        LumaCollegeSyncAuth.getConnectionStatus(appContext)

    fun scheduleSilentAutoSync(
        scope: CoroutineScope,
        debounceMs: Long = 1_500L,
        minIntervalMs: Long = 5_000L,
        onFinished: ((LumaCollegeSyncResult) -> Unit)? = null
    ) {
        autoSyncJob?.cancel()
        autoSyncJob = scope.launch(Dispatchers.IO) {
            delay(debounceMs)
            val now = System.currentTimeMillis()
            if (now - lastAttemptMs < minIntervalMs) return@launch
            val result = syncNow(silent = true)
            onFinished?.invoke(result)
        }
    }

    suspend fun syncNow(silent: Boolean = false): LumaCollegeSyncResult = withContext(Dispatchers.IO) {
        val status = connectionStatus()
        if (status != LumaCollegeConnectionStatus.LINKED) {
            val hint = if (silent) "" else when (status) {
                LumaCollegeConnectionStatus.NOT_INSTALLED ->
                    "Install Luma with the same signing key for automatic background sync, or use JSON import/export."
                LumaCollegeConnectionStatus.SIGNING_MISMATCH ->
                    "Sign both apps with the same keystore to enable automatic silent sync."
                LumaCollegeConnectionStatus.PROVIDER_PENDING ->
                    "Auto-sync is armed and will start silently once your main Luma app includes the College sync bridge."
                else -> ""
            }
            return@withContext LumaCollegeSyncResult(
                ok = false,
                status = status,
                summary = status.label,
                error = hint
            )
        }

        if (!syncInProgress.compareAndSet(false, true)) {
            return@withContext LumaCollegeSyncResult(
                ok = false,
                status = status,
                summary = "Sync already running"
            )
        }

        lastAttemptMs = System.currentTimeMillis()
        try {
            val resolver = appContext.contentResolver
            val sinceMs = lastSyncTimestampMs()

            // 1. Pull latest college data from Luma
            val pullArgs = Bundle().apply {
                putLong(LumaCollegeSyncContract.KEY_SINCE_UPDATED_AT, sinceMs)
                putString(LumaCollegeSyncContract.KEY_CALLER_PACKAGE, appContext.packageName)
            }
            val pullResp = resolver.call(
                LumaCollegeSyncContract.LUMA_URI,
                LumaCollegeSyncContract.METHOD_PULL_SNAPSHOT,
                null,
                pullArgs
            )
            var mergeStats = CollegeSyncMergeStats()
            if (pullResp != null && pullResp.getBoolean(LumaCollegeSyncContract.KEY_OK, false)) {
                val payload = pullResp.getString(LumaCollegeSyncContract.KEY_PAYLOAD_JSON).orEmpty()
                if (payload.isNotBlank()) {
                    mergeStats += engine.importAndMergeJson(payload)
                }
            }

            // 2. Push local college deltas back to Luma
            val outboundJson = engine.exportJson(pretty = false, sinceUpdatedAt = sinceMs)
            val pushArgs = Bundle().apply {
                putString(LumaCollegeSyncContract.KEY_PAYLOAD_JSON, outboundJson)
                putString(LumaCollegeSyncContract.KEY_CALLER_PACKAGE, appContext.packageName)
            }
            val pushResp = resolver.call(
                LumaCollegeSyncContract.LUMA_URI,
                LumaCollegeSyncContract.METHOD_PUSH_DELTAS,
                null,
                pushArgs
            )
            val pushAdded = pushResp?.getInt(LumaCollegeSyncContract.KEY_ADDED, 0) ?: 0
            val pushUpdated = pushResp?.getInt(LumaCollegeSyncContract.KEY_UPDATED, 0) ?: 0

            val now = System.currentTimeMillis()
            val pulledTotal = mergeStats.added + mergeStats.updated
            val pushedTotal = pushAdded + pushUpdated
            val summary = if (pulledTotal == 0 && pushedTotal == 0) {
                "Up to date with Luma"
            } else {
                "Auto-synced • Pulled $pulledTotal • Pushed $pushedTotal"
            }
            prefs.edit()
                .putLong("last_sync_ms", now)
                .putString("last_sync_summary", summary)
                .apply()

            if (pulledTotal > 0 || !silent) {
                LumaWidgetUpdater.refreshAll(appContext)
            }
            LumaCollegeSyncResult(
                ok = true,
                status = LumaCollegeConnectionStatus.LINKED,
                summary = summary,
                stats = mergeStats,
                syncedAtMs = now
            )
        } catch (err: Exception) {
            LumaCollegeSyncResult(
                ok = false,
                status = status,
                summary = if (silent) status.label else "Sync paused",
                error = if (silent) "" else (err.message ?: "Unable to reach Luma right now")
            )
        } finally {
            syncInProgress.set(false)
        }
    }

    suspend fun exportSyncJson(pretty: Boolean = true): String = withContext(Dispatchers.IO) {
        engine.exportJson(pretty = pretty, sinceUpdatedAt = 0L)
    }

    suspend fun importSyncOrBackupJson(rawJson: String): CollegeSyncMergeStats = withContext(Dispatchers.IO) {
        val stats = engine.importAndMergeJson(rawJson)
        val now = System.currentTimeMillis()
        val summary = "Imported ${stats.added} new / ${stats.updated} updated (${stats.skipped} unchanged)"
        prefs.edit()
            .putLong("last_sync_ms", now)
            .putString("last_sync_summary", summary)
            .apply()
        LumaWidgetUpdater.refreshAll(appContext)
        stats
    }
}

package io.github.impostor343.luma.sync

import android.content.Context
import android.os.Bundle
import io.github.impostor343.luma.data.db.LumaDatabase
import io.github.impostor343.luma.widgets.LumaWidgetUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Client for two-way offline synchronization from Luma College to Luma.
 * Gracefully falls back to JSON Backup/Sync file transfer if Luma is not installed
 * or hasn't yet installed the matching college sync bridge.
 */
class LumaCollegeSyncClient(
    private val context: Context,
    private val db: LumaDatabase
) {
    private val appContext = context.applicationContext
    private val engine = LumaCollegeSyncEngine(db)
    private val prefs = appContext.getSharedPreferences("luma_college_sync", Context.MODE_PRIVATE)

    fun lastSyncTimestampMs(): Long = prefs.getLong("last_sync_ms", 0L)

    fun lastSyncSummary(): String = prefs.getString("last_sync_summary", "").orEmpty()

    fun connectionStatus(): LumaCollegeConnectionStatus =
        LumaCollegeSyncAuth.getConnectionStatus(appContext)

    suspend fun syncNow(): LumaCollegeSyncResult = withContext(Dispatchers.IO) {
        val status = connectionStatus()
        if (status != LumaCollegeConnectionStatus.LINKED) {
            val hint = when (status) {
                LumaCollegeConnectionStatus.NOT_INSTALLED ->
                    "Luma is not installed. Use Export/Import Sync JSON to move data anytime."
                LumaCollegeConnectionStatus.SIGNING_MISMATCH ->
                    "Luma is installed with a different signing key. Sign both apps with the same keystore to enable live IPC."
                LumaCollegeConnectionStatus.PROVIDER_PENDING ->
                    "Luma is installed, waiting for its College Sync bridge provider. Use Import from Luma Backup JSON meanwhile."
                else -> "Unavailable"
            }
            return@withContext LumaCollegeSyncResult(
                ok = false,
                status = status,
                summary = status.label,
                error = hint
            )
        }

        runCatching {
            val resolver = appContext.contentResolver
            val sinceMs = lastSyncTimestampMs()

            // 1. Pull latest from Luma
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

            // 2. Push local deltas back to Luma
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
            val summary = "Synced! Pulled ${mergeStats.added} new / ${mergeStats.updated} updated • Pushed ${pushAdded + pushUpdated}"
            prefs.edit()
                .putLong("last_sync_ms", now)
                .putString("last_sync_summary", summary)
                .apply()

            LumaWidgetUpdater.refreshAll(appContext)
            LumaCollegeSyncResult(
                ok = true,
                status = LumaCollegeConnectionStatus.LINKED,
                summary = summary,
                stats = mergeStats,
                syncedAtMs = now
            )
        }.getOrElse { err ->
            LumaCollegeSyncResult(
                ok = false,
                status = status,
                summary = "Sync failed",
                error = err.message ?: "Unknown IPC error"
            )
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

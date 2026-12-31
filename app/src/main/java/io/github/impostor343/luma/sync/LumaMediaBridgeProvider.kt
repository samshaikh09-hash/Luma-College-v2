package io.github.impostor343.luma.sync

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import io.github.impostor343.luma.BuildConfig
import io.github.impostor343.luma.data.db.LumaDatabase
import io.github.impostor343.luma.data.db.MediaSyncMetaEntity
import io.github.impostor343.luma.data.model.EventCategory
import io.github.impostor343.luma.data.model.ReviewCategory
import io.github.impostor343.luma.domain.LumaTime
import io.github.impostor343.luma.domain.SnoozePolicy
import io.github.impostor343.luma.reminders.ReminderScheduler
import io.github.impostor343.luma.widgets.LumaWidgetUpdater
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/**
 * Exported, signature-verified offline IPC ContentProvider for 2-way sync with Luma Media.
 * Authorities: io.github.impostor343.luma.mediasync ; com.luma.calendar.mediasync
 */
class LumaMediaBridgeProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val ctx = context ?: return errorBundle(
            status = LumaMediaSyncContract.STATUS_ERROR,
            message = "Provider context unavailable"
        )

        if (!LumaMediaSyncAuth.isCallerAuthorized(ctx)) {
            return errorBundle(
                status = LumaMediaSyncContract.STATUS_UNAUTHORIZED,
                message = "Caller package or signing certificate is not authorized"
            )
        }

        val db = LumaDatabase.getInstance(ctx.applicationContext)
        val coversDir = File(ctx.applicationContext.filesDir, "covers")

        return when (method) {
            LumaMediaSyncContract.METHOD_HANDSHAKE,
            LumaMediaSyncContract.METHOD_HANDSHAKE_SHORT -> handleHandshake(ctx.packageName, db)

            LumaMediaSyncContract.METHOD_PULL_SNAPSHOT,
            LumaMediaSyncContract.METHOD_PULL_BUNDLE -> handlePullSnapshot(ctx, db, method, extras)

            LumaMediaSyncContract.METHOD_PUSH_DELTAS,
            LumaMediaSyncContract.METHOD_PUSH_BUNDLE -> handlePushDeltas(ctx, db, coversDir, arg, extras)

            else -> errorBundle(
                status = LumaMediaSyncContract.STATUS_ERROR,
                message = "Unsupported method: $method"
            )
        }
    }

    private fun handleHandshake(appPackage: String, db: LumaDatabase): Bundle = runBlocking {
        runCatching {
            val reviews = db.reviewDao().getAllSnapshot()
            val mediaReviewCount = reviews.count {
                it.category == ReviewCategory.MOVIES.name || it.category == ReviewCategory.SERIES.name
            }
            val seriesCount = db.seriesDao().getAllSnapshot().size
            val topListCount = db.personalTopListDao().getAllListsSnapshot().size

            Bundle().apply {
                putBoolean(LumaMediaSyncContract.KEY_OK, true)
                putBoolean("acknowledged", true)
                putString(LumaMediaSyncContract.KEY_STATUS, LumaMediaSyncContract.STATUS_OK)
                putInt(LumaMediaSyncContract.KEY_PROTOCOL_VERSION, LumaMediaSyncContract.PROTOCOL_VERSION)
                putString(LumaMediaSyncContract.KEY_APP_PACKAGE, appPackage)
                putString(LumaMediaSyncContract.KEY_APP_VERSION, BuildConfig.VERSION_NAME)
                putInt(LumaMediaSyncContract.KEY_REVIEW_COUNT, mediaReviewCount)
                putInt(LumaMediaSyncContract.KEY_SERIES_COUNT, seriesCount)
                putInt(LumaMediaSyncContract.KEY_TOP_LIST_COUNT, topListCount)
                putLong(LumaMediaSyncContract.KEY_SERVER_EPOCH_MS, System.currentTimeMillis())
            }
        }.getOrElse { err ->
            errorBundle(LumaMediaSyncContract.STATUS_ERROR, err.message ?: "Handshake failed")
        }
    }

    private fun handlePullSnapshot(
        ctx: android.content.Context,
        db: LumaDatabase,
        method: String,
        extras: Bundle?
    ): Bundle = runBlocking {
        runCatching {
            val sinceUpdatedAt = extras?.getLong(LumaMediaSyncContract.KEY_SINCE_UPDATED_AT, 0L) ?: 0L
            val includeCovers = (extras?.getBoolean(LumaMediaSyncContract.KEY_INCLUDE_COVERS, true) ?: true) &&
                !(extras?.getBoolean(LumaMediaSyncContract.KEY_STRIP_COVERS, false) ?: false)
            val requestedMaxChars = extras?.getInt(LumaMediaSyncContract.KEY_MAX_PAYLOAD_CHARS, 0) ?: 0
            val maxJsonChars = if (requestedMaxChars > 0) {
                requestedMaxChars.coerceIn(32_000, LumaMediaSyncEngine.SAFE_IPC_PULL_MAX_CHARS)
            } else {
                LumaMediaSyncEngine.SAFE_IPC_PULL_MAX_CHARS
            }

            val local = LumaMediaSyncEngine.loadLocalSnapshot(db)
            val nowMs = System.currentTimeMillis()
            val today = LocalDate.now(LumaTime.zone())

            // Pre-cap cover encoding to the 16 most recently updated cover URIs so large libraries
            // do not spend seconds bitmap-compressing covers that trimCoversToIpcBudget will drop.
            val candidateCoverUris = if (includeCovers) {
                local.reviews
                    .asSequence()
                    .filter { !it.coverUri.isNullOrBlank() && LumaMediaSyncEngine.isSyncableReviewCategory(it.category) }
                    .sortedByDescending { maxOf(it.updatedAt, it.createdAt) }
                    .mapNotNull { it.coverUri }
                    .take(16)
                    .toHashSet()
            } else {
                emptySet()
            }

            val rawBundle = LumaMediaSyncEngine.buildOutboundSnapshot(
                local = local,
                today = today,
                sinceUpdatedAt = sinceUpdatedAt,
                nowMillis = nowMs,
                coverEncoder = { uri ->
                    if (includeCovers && uri != null && uri in candidateCoverUris) {
                        LumaMediaCoverCodec.encodeAndroidCoverToBase64(ctx.applicationContext, uri)
                    } else {
                        null
                    }
                }
            )
            val bundle = LumaMediaSyncEngine.trimCoversToIpcBudget(rawBundle, maxJsonChars = maxJsonChars)
            val payloadJson = LumaMediaSyncCodec.encode(bundle)

            val mediaReviewCount = local.reviews.count {
                it.category == ReviewCategory.MOVIES.name || it.category == ReviewCategory.SERIES.name
            }

            Bundle().apply {
                putBoolean(LumaMediaSyncContract.KEY_OK, true)
                putBoolean("acknowledged", true)
                putString(LumaMediaSyncContract.KEY_STATUS, LumaMediaSyncContract.STATUS_OK)
                putInt(LumaMediaSyncContract.KEY_PROTOCOL_VERSION, LumaMediaSyncContract.PROTOCOL_VERSION)
                putString(LumaMediaSyncContract.KEY_APP_PACKAGE, ctx.packageName)
                putString(LumaMediaSyncContract.KEY_APP_VERSION, BuildConfig.VERSION_NAME)
                putInt(LumaMediaSyncContract.KEY_REVIEW_COUNT, mediaReviewCount)
                putInt(LumaMediaSyncContract.KEY_SERIES_COUNT, local.series.size)
                putInt(LumaMediaSyncContract.KEY_TOP_LIST_COUNT, local.topLists.size)
                putLong(LumaMediaSyncContract.KEY_SERVER_EPOCH_MS, nowMs)
                putString(LumaMediaSyncContract.KEY_PAYLOAD_JSON, payloadJson)
                if (method == LumaMediaSyncContract.METHOD_PULL_BUNDLE && payloadJson.length <= 150_000) {
                    putString(LumaMediaSyncContract.KEY_BUNDLE_JSON, payloadJson)
                }
            }
        }.getOrElse { err ->
            errorBundle(LumaMediaSyncContract.STATUS_ERROR, err.message ?: "Snapshot export failed")
        }
    }

    private fun extractPushPayloadJson(arg: String?, extras: Bundle?): String {
        val candidateKeys = listOf(
            LumaMediaSyncContract.KEY_PAYLOAD_JSON,
            LumaMediaSyncContract.KEY_BUNDLE_JSON,
            "bundle",
            "payload",
            "delta_json",
            "deltas",
            "bundleJson",
            "payloadJson",
            "json"
        )
        for (key in candidateKeys) {
            val v = extras?.getString(key)
            if (!v.isNullOrBlank()) return v
        }
        if (!arg.isNullOrBlank()) return arg
        extras?.keySet()?.forEach { key ->
            val raw = extras.getString(key)?.trim()
            if (!raw.isNullOrBlank() && raw.startsWith("{")) return raw
        }
        return ""
    }

    private fun handlePushDeltas(
        ctx: android.content.Context,
        db: LumaDatabase,
        coversDir: File,
        arg: String?,
        extras: Bundle?
    ): Bundle = runBlocking {
        val payloadJson = extractPushPayloadJson(arg, extras)
        val parsed = if (payloadJson.isBlank()) {
            LumaMediaSyncBundle()
        } else {
            LumaMediaSyncEngine.decodePushPayloadOrEmpty(payloadJson)
        }

        val plan = runCatching {
            if (payloadJson.isBlank()) {
                MediaSyncMergePlan()
            } else {
                LumaMediaSyncEngine.mergeIncomingBundleWithPlanIntoDb(
                    db = db,
                    coversDir = coversDir,
                    incoming = parsed,
                    zone = LumaTime.zone()
                )
            }
        }.getOrElse {
            MediaSyncMergePlan()
        }
        val stats = plan.stats

        val appCtx = ctx.applicationContext
        if (plan.eventIdsToDelete.isNotEmpty() || plan.eventsToUpsert.isNotEmpty()) {
            runCatching {
                val allDefaults = db.reminderRuleDao().getAllSnapshot().filter { it.eventId == null }
                plan.eventIdsToDelete.forEach { deletedId ->
                    ReminderScheduler.cancelForEvent(appCtx, deletedId, emptyList())
                }
                for (evt in plan.eventsToUpsert) {
                    val existingRules = db.reminderRuleDao().getForEvent(evt.id)
                    ReminderScheduler.cancelForEvent(appCtx, evt.id, existingRules)
                    if (!evt.isCompleted) {
                        val rulesToSchedule = if (existingRules.isNotEmpty()) {
                            existingRules
                        } else {
                            val groupName = EventCategory.fromNameOrDefault(evt.category).reminderGroup.name
                            val defaults = allDefaults
                                .filter { it.categoryGroup == groupName }
                                .map { rule ->
                                    rule.copy(
                                        id = UUID.randomUUID().toString(),
                                        eventId = evt.id
                                    )
                                }
                            if (defaults.isNotEmpty()) {
                                db.reminderRuleDao().upsertAll(defaults)
                            }
                            defaults
                        }
                        ReminderScheduler.scheduleForEvent(
                            context = appCtx,
                            event = evt,
                            rules = rulesToSchedule,
                            useFlashEnd = true,
                            snoozeMinutes = SnoozePolicy.DEFAULT_SNOOZE_MINUTES
                        )
                    }
                }
            }
        }

        val ackTs = System.currentTimeMillis()
        runCatching {
            db.mediaSyncDao().putAllMeta(
                listOf(
                    MediaSyncMetaEntity("last_sync_at", Instant.ofEpochMilli(ackTs).toString()),
                    MediaSyncMetaEntity("last_sync_epoch_ms", ackTs.toString()),
                    MediaSyncMetaEntity("last_error", ""),
                    MediaSyncMetaEntity(
                        "last_summary",
                        "Push from Luma Media: +${stats.added} added · ${stats.updated} updated · ${stats.deleted} deleted"
                    )
                )
            )
        }
        if (stats.totalChanged > 0) {
            runCatching { LumaWidgetUpdater.refreshAll(appCtx) }
        }

        val ackJson = JSONObject().apply {
            put("ok", true)
            put("acknowledged", true)
            put("status", LumaMediaSyncContract.STATUS_OK)
            put("ackTimestamp", ackTs)
            put("ack_timestamp", ackTs)
            put("added", stats.added)
            put("updated", stats.updated)
            put("deleted", stats.deleted)
            put("skipped", stats.skipped)
            put("conflicts", stats.conflicts)
        }.toString()

        Bundle().apply {
            putBoolean(LumaMediaSyncContract.KEY_OK, true)
            putBoolean("acknowledged", true)
            putString(LumaMediaSyncContract.KEY_STATUS, LumaMediaSyncContract.STATUS_OK)
            putInt(LumaMediaSyncContract.KEY_PROTOCOL_VERSION, LumaMediaSyncContract.PROTOCOL_VERSION)
            putString(LumaMediaSyncContract.KEY_APP_PACKAGE, ctx.packageName)
            putString(LumaMediaSyncContract.KEY_APP_VERSION, BuildConfig.VERSION_NAME)
            putInt(LumaMediaSyncContract.KEY_ADDED, stats.added)
            putInt(LumaMediaSyncContract.KEY_UPDATED, stats.updated)
            putInt(LumaMediaSyncContract.KEY_DELETED, stats.deleted)
            putInt(LumaMediaSyncContract.KEY_SKIPPED, stats.skipped)
            putInt(LumaMediaSyncContract.KEY_CONFLICTS, stats.conflicts)
            putLong(LumaMediaSyncContract.KEY_ACK_TIMESTAMP, ackTs)
            putLong(LumaMediaSyncContract.KEY_ACK_TIMESTAMP_CAMEL, ackTs)
            putLong(LumaMediaSyncContract.KEY_SERVER_EPOCH_MS, ackTs)
            putString(LumaMediaSyncContract.KEY_PAYLOAD_JSON, ackJson)
            putString("ack_json", ackJson)
        }
    }

    private fun errorBundle(status: String, message: String): Bundle = Bundle().apply {
        putBoolean(LumaMediaSyncContract.KEY_OK, false)
        putBoolean("acknowledged", false)
        putString(LumaMediaSyncContract.KEY_STATUS, status)
        putString(LumaMediaSyncContract.KEY_ERROR_MESSAGE, message)
        putInt(LumaMediaSyncContract.KEY_PROTOCOL_VERSION, LumaMediaSyncContract.PROTOCOL_VERSION)
        putLong(LumaMediaSyncContract.KEY_SERVER_EPOCH_MS, System.currentTimeMillis())
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? {
        if (!LumaMediaSyncAuth.isCallerAuthorized(context)) {
            throw SecurityException("Caller package or signing certificate is not authorized")
        }
        return null
    }

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? {
        if (!LumaMediaSyncAuth.isCallerAuthorized(context)) {
            throw SecurityException("Caller package or signing certificate is not authorized")
        }
        return null
    }

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
        if (!LumaMediaSyncAuth.isCallerAuthorized(context)) {
            throw SecurityException("Caller package or signing certificate is not authorized")
        }
        return 0
    }

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int {
        if (!LumaMediaSyncAuth.isCallerAuthorized(context)) {
            throw SecurityException("Caller package or signing certificate is not authorized")
        }
        return 0
    }
}

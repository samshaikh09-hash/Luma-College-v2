package io.github.impostor343.luma.sync

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import io.github.impostor343.luma.BuildConfig
import io.github.impostor343.luma.data.db.LumaDatabase
import io.github.impostor343.luma.widgets.LumaWidgetUpdater
import kotlinx.coroutines.runBlocking

/**
 * Signature-verified offline ContentProvider exposed by Luma College
 * so the main Luma app can push/pull college data bidirectionally.
 */
class LumaCollegeBridgeProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val ctx = context ?: return errorBundle(LumaCollegeSyncContract.STATUS_ERROR, "No context")
        if (!LumaCollegeSyncAuth.isCallerAuthorized(ctx)) {
            return errorBundle(LumaCollegeSyncContract.STATUS_UNAUTHORIZED, "Unauthorized caller signature")
        }

        val db = LumaDatabase.getInstance(ctx)
        val engine = LumaCollegeSyncEngine(db)

        return runBlocking {
            when (method) {
                LumaCollegeSyncContract.METHOD_HANDSHAKE -> {
                    val sems = db.collegeDao().getSemestersSnapshot().size
                    val subs = db.collegeDao().getAllSubjectsSnapshot().size
                    val lecs = db.collegeDao().getAllLecturesSnapshot().size
                    Bundle().apply {
                        putBoolean(LumaCollegeSyncContract.KEY_OK, true)
                        putString(LumaCollegeSyncContract.KEY_STATUS, LumaCollegeSyncContract.STATUS_OK)
                        putInt(LumaCollegeSyncContract.KEY_PROTOCOL_VERSION, LumaCollegeSyncContract.PROTOCOL_VERSION)
                        putString(LumaCollegeSyncContract.KEY_APP_PACKAGE, ctx.packageName)
                        putString(LumaCollegeSyncContract.KEY_APP_VERSION, BuildConfig.VERSION_NAME)
                        putInt(LumaCollegeSyncContract.KEY_SEMESTER_COUNT, sems)
                        putInt(LumaCollegeSyncContract.KEY_SUBJECT_COUNT, subs)
                        putInt(LumaCollegeSyncContract.KEY_LECTURE_COUNT, lecs)
                        putLong(LumaCollegeSyncContract.KEY_SERVER_EPOCH_MS, System.currentTimeMillis())
                    }
                }

                LumaCollegeSyncContract.METHOD_PULL_SNAPSHOT -> {
                    val since = extras?.getLong(LumaCollegeSyncContract.KEY_SINCE_UPDATED_AT, 0L) ?: 0L
                    val payload = engine.exportJson(pretty = false, sinceUpdatedAt = since)
                    Bundle().apply {
                        putBoolean(LumaCollegeSyncContract.KEY_OK, true)
                        putString(LumaCollegeSyncContract.KEY_STATUS, LumaCollegeSyncContract.STATUS_OK)
                        putString(LumaCollegeSyncContract.KEY_PAYLOAD_JSON, payload)
                        putLong(LumaCollegeSyncContract.KEY_ACK_TIMESTAMP, System.currentTimeMillis())
                    }
                }

                LumaCollegeSyncContract.METHOD_PUSH_DELTAS -> {
                    val raw = extras?.getString(LumaCollegeSyncContract.KEY_PAYLOAD_JSON)
                        ?: return@runBlocking errorBundle(
                            LumaCollegeSyncContract.STATUS_INVALID_PAYLOAD,
                            "Missing payload_json"
                        )
                    runCatching {
                        val stats = engine.importAndMergeJson(raw)
                        LumaWidgetUpdater.refreshAll(ctx)
                        Bundle().apply {
                            putBoolean(LumaCollegeSyncContract.KEY_OK, true)
                            putString(LumaCollegeSyncContract.KEY_STATUS, LumaCollegeSyncContract.STATUS_OK)
                            putInt(LumaCollegeSyncContract.KEY_ADDED, stats.added)
                            putInt(LumaCollegeSyncContract.KEY_UPDATED, stats.updated)
                            putInt(LumaCollegeSyncContract.KEY_SKIPPED, stats.skipped)
                            putLong(LumaCollegeSyncContract.KEY_ACK_TIMESTAMP, System.currentTimeMillis())
                        }
                    }.getOrElse { err ->
                        errorBundle(LumaCollegeSyncContract.STATUS_INVALID_PAYLOAD, err.message ?: "Parse error")
                    }
                }

                else -> errorBundle(LumaCollegeSyncContract.STATUS_ERROR, "Unknown method: $method")
            }
        }
    }

    private fun errorBundle(status: String, message: String) = Bundle().apply {
        putBoolean(LumaCollegeSyncContract.KEY_OK, false)
        putString(LumaCollegeSyncContract.KEY_STATUS, status)
        putString(LumaCollegeSyncContract.KEY_ERROR_MESSAGE, message)
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}

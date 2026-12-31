package io.github.impostor343.luma.sync

import android.net.Uri

/**
 * Shared offline IPC contract between Luma (io.github.impostor343.luma)
 * and Luma College (io.github.impostor343.lumacollege).
 * Mirrors the exact signature-verified pattern of LumaMediaSyncContract.
 */
object LumaCollegeSyncContract {
    const val PROTOCOL_VERSION = 1
    const val SCHEMA_VERSION = 1
    const val MIN_SUPPORTED_SCHEMA_VERSION = 1

    const val LUMA_PACKAGE = "io.github.impostor343.luma"
    const val LUMA_COLLEGE_PACKAGE = "io.github.impostor343.lumacollege"

    const val LUMA_AUTHORITY = "io.github.impostor343.luma.collegesync"
    const val LUMA_COLLEGE_AUTHORITY = "io.github.impostor343.lumacollege.collegesync"

    const val PERMISSION_LUMA_COLLEGE_SYNC = "io.github.impostor343.lumacollege.permission.COLLEGE_SYNC"
    const val PERMISSION_LUMA_SYNC = "io.github.impostor343.luma.permission.COLLEGE_SYNC"

    val LUMA_URI: Uri
        get() = Uri.parse("content://$LUMA_AUTHORITY")
    val LUMA_COLLEGE_URI: Uri
        get() = Uri.parse("content://$LUMA_COLLEGE_AUTHORITY")

    // ContentResolver.call() methods
    const val METHOD_HANDSHAKE = "college_sync_handshake"
    const val METHOD_PULL_SNAPSHOT = "college_sync_pull_snapshot"
    const val METHOD_PUSH_DELTAS = "college_sync_push_deltas"

    // Request Bundle keys
    const val KEY_SINCE_UPDATED_AT = "since_updated_at"
    const val KEY_PAYLOAD_JSON = "payload_json"
    const val KEY_BATCH_ID = "batch_id"
    const val KEY_CALLER_PACKAGE = "caller_package"

    // Response Bundle keys
    const val KEY_OK = "ok"
    const val KEY_STATUS = "status"
    const val KEY_ERROR_MESSAGE = "error_message"
    const val KEY_PROTOCOL_VERSION = "protocol_version"
    const val KEY_APP_PACKAGE = "app_package"
    const val KEY_APP_VERSION = "app_version"
    const val KEY_SEMESTER_COUNT = "semester_count"
    const val KEY_SUBJECT_COUNT = "subject_count"
    const val KEY_LECTURE_COUNT = "lecture_count"
    const val KEY_EVENT_COUNT = "event_count"
    const val KEY_SERVER_EPOCH_MS = "server_epoch_ms"
    const val KEY_ADDED = "added"
    const val KEY_UPDATED = "updated"
    const val KEY_SKIPPED = "skipped"
    const val KEY_ACK_TIMESTAMP = "ack_timestamp"

    // Status codes
    const val STATUS_OK = "OK"
    const val STATUS_UNAUTHORIZED = "UNAUTHORIZED"
    const val STATUS_INVALID_PAYLOAD = "INVALID_PAYLOAD"
    const val STATUS_ERROR = "ERROR"

    fun isSupportedSchemaVersion(version: Int): Boolean =
        version in MIN_SUPPORTED_SCHEMA_VERSION..SCHEMA_VERSION
}

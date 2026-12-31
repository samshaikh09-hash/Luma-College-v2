package io.github.impostor343.luma.sync

import android.net.Uri

/**
 * Exact shared offline IPC contract between Luma Calendar (io.github.impostor343.luma)
 * and Luma Media (io.github.impostor343.lumamedia).
 */
object LumaMediaSyncContract {
    const val PROTOCOL_VERSION = 2
    const val SCHEMA_VERSION = 2
    const val MIN_SUPPORTED_SCHEMA_VERSION = 1

    const val LUMA_CALENDAR_PACKAGE = "io.github.impostor343.luma"
    const val LUMA_MEDIA_PACKAGE = "io.github.impostor343.lumamedia"

    const val LUMA_CALENDAR_AUTHORITY = "io.github.impostor343.luma.mediasync"
    const val LUMA_CALENDAR_ALIAS_AUTHORITY = "com.luma.calendar.mediasync"
    const val LUMA_MEDIA_AUTHORITY = "io.github.impostor343.lumamedia.mediasync"

    const val PERMISSION_LUMA_CALENDAR_SYNC = "io.github.impostor343.luma.permission.MEDIA_SYNC"
    const val PERMISSION_LUMA_MEDIA_SYNC = "io.github.impostor343.lumamedia.permission.MEDIA_SYNC"

    val LUMA_CALENDAR_URI: Uri
        get() = Uri.parse("content://$LUMA_CALENDAR_AUTHORITY")
    val LUMA_MEDIA_URI: Uri
        get() = Uri.parse("content://$LUMA_MEDIA_AUTHORITY")

    // ContentResolver.call() methods
    const val METHOD_HANDSHAKE = "media_sync_handshake"
    const val METHOD_PULL_SNAPSHOT = "media_sync_pull_snapshot"
    const val METHOD_PUSH_DELTAS = "media_sync_push_deltas"
    const val METHOD_HANDSHAKE_SHORT = "handshake"
    const val METHOD_PULL_BUNDLE = "pull_bundle"
    const val METHOD_PUSH_BUNDLE = "push_bundle"

    // Request Bundle keys
    const val KEY_SINCE_UPDATED_AT = "since_updated_at"
    const val KEY_PAYLOAD_JSON = "payload_json"
    const val KEY_BUNDLE_JSON = "bundle_json"
    const val KEY_BATCH_ID = "batch_id"
    const val KEY_CALLER_PACKAGE = "caller_package"
    const val KEY_INCLUDE_COVERS = "include_covers"
    const val KEY_STRIP_COVERS = "strip_covers"
    const val KEY_MAX_PAYLOAD_CHARS = "max_payload_chars"

    // Response Bundle keys
    const val KEY_OK = "ok"
    const val KEY_STATUS = "status"
    const val KEY_ERROR_MESSAGE = "error_message"
    const val KEY_PROTOCOL_VERSION = "protocol_version"
    const val KEY_APP_PACKAGE = "app_package"
    const val KEY_APP_VERSION = "app_version"
    const val KEY_REVIEW_COUNT = "review_count"
    const val KEY_SERIES_COUNT = "series_count"
    const val KEY_TOP_LIST_COUNT = "top_list_count"
    const val KEY_SERVER_EPOCH_MS = "server_epoch_ms"
    const val KEY_ADDED = "added"
    const val KEY_UPDATED = "updated"
    const val KEY_DELETED = "deleted"
    const val KEY_SKIPPED = "skipped"
    const val KEY_CONFLICTS = "conflicts"
    const val KEY_ACK_TIMESTAMP = "ack_timestamp"
    const val KEY_ACK_TIMESTAMP_CAMEL = "ackTimestamp"

    // Status codes
    const val STATUS_OK = "OK"
    const val STATUS_UNAUTHORIZED = "UNAUTHORIZED"
    const val STATUS_INVALID_PAYLOAD = "INVALID_PAYLOAD"
    const val STATUS_ERROR = "ERROR"

    // Tombstone entity kinds
    const val TOMBSTONE_REVIEW = "REVIEW"
    const val TOMBSTONE_SERIES = "SERIES"
    const val TOMBSTONE_TOP_LIST = "TOP_LIST"
    const val TOMBSTONE_TOP_LIST_ITEM = "TOP_LIST_ITEM"
    const val TOMBSTONE_MOMENT = "MOMENT"
    const val TOMBSTONE_PLANNED_EVENT = "PLANNED_EVENT"
    const val TOMBSTONE_SCORE_LOG = "SCORE_LOG"

    fun isSupportedSchemaVersion(version: Int): Boolean =
        version in MIN_SUPPORTED_SCHEMA_VERSION..SCHEMA_VERSION
}

package io.github.impostor343.luma.sync

import io.github.impostor343.luma.data.db.BytewisePlannedLectureEntity
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import java.time.LocalDate

data class ParsedPlansPayload(
    val plansSchemaVersion: Int,
    val reason: String,
    val plannedCount: Int,
    val moduleCount: Int,
    val plansHash: String,
    val updatedAt: String,
    val truncated: Boolean,
    val items: List<BytewisePlannedLectureEntity>,
    val activeDay: Int = 0,
    val activeSessionId: String = "",
    val activeSessionTitle: String = "",
    val activeModuleId: String = "",
    val activeTopicId: String = "",
    val heldModuleIds: Set<String> = emptySet(),
    val skippedModuleIds: Set<String> = emptySet(),
    val heldTopicIds: Set<String> = emptySet(),
    val skippedTopicIds: Set<String> = emptySet()
)

data class BytewiseActiveSessionMeta(
    val day: Int = 0,
    val sessionId: String = "",
    val title: String = "",
    val moduleId: String = "",
    val topicId: String = "",
    val source: String = ""
) {
    val hasLivePointer: Boolean
        get() = day > 0 || sessionId.isNotBlank() || title.isNotBlank()
}

/**
 * Pure Kotlin parser & completion matcher for Bytewise "PLANS_UPDATED" IPC payloads.
 * Strictly read-only: preserves every field from Bytewise's canonical plan payload.
 */
object BytewisePlansParser {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val isoDateRegex = Regex("^\\d{4}-\\d{2}-\\d{2}$")

    fun parsePayload(
        payloadJson: String,
        sourceEpoch: String,
        nowMs: Long = System.currentTimeMillis()
    ): ParsedPlansPayload {
        val rootElement = json.parseToJsonElement(payloadJson)
        val root = rootElement as? JsonObject
            ?: throw IllegalArgumentException("PLANS_UPDATED payload must be a JSON object")

        val schemaVersion = root.optInt("plansSchemaVersion", BytewiseSyncContract.PLANS_SCHEMA_VERSION)
        val reason = root.optString("reason")
        val plansHash = root.optString("plansHash")
        val updatedAt = root.optString("updatedAt")
        val truncated = root.optBoolean("truncated", false)

        val rawItems = (root["items"] as? JsonArray).orEmpty()
        val dedup = LinkedHashMap<String, BytewisePlannedLectureEntity>()

        rawItems.forEachIndexed { idx, el ->
            val obj = el as? JsonObject ?: return@forEachIndexed
            val scheduledDate = normalizeDateIso(obj.optString("scheduledDate")) ?: return@forEachIndexed
            val moduleId = obj.optString("moduleId")
            val day = obj.optInt("day", 0).coerceAtLeast(0)
            val fallbackId = "$moduleId:$scheduledDate:${if (day > 0) day else idx}"
            val planItemId = obj.optString("planItemId").ifBlank { fallbackId }
            val sessionId = obj.optString("sessionId").ifBlank {
                if (day > 0) "D${day.toString().padStart(4, '0')}" else ""
            }
            val title = obj.optString("title").ifBlank {
                if (day > 0) "Day $day Session" else "Planned Lecture"
            }

            val rawStatus = obj.optString("status").uppercase()
            val normalizedStatus = when {
                rawStatus.isNotBlank() -> rawStatus
                obj.optBoolean("isSkipped", false) || obj.optBoolean("skipped", false) -> STATUS_SKIPPED
                obj.optBoolean("isHold", false) || obj.optBoolean("hold", false) || obj.optBoolean("onHold", false) -> STATUS_HOLD
                obj.optBoolean("isInactive", false) || obj.optBoolean("inactive", false) -> STATUS_INACTIVE
                else -> ""
            }
            val isCurrentActive = obj.optBoolean("isCurrentActive", false) ||
                obj.optBoolean("isCurrent", false) ||
                obj.optBoolean("isActiveSession", false)

            dedup[planItemId] = BytewisePlannedLectureEntity(
                planItemId = planItemId,
                moduleId = moduleId,
                moduleName = obj.optString("moduleName"),
                scheduledDate = scheduledDate,
                day = day,
                sessionId = sessionId,
                topicId = obj.optString("topicId"),
                topicName = obj.optString("topicName"),
                title = title,
                phase = obj.optString("phase"),
                estimatedTime = obj.optString("estimatedTime"),
                dayFocus = obj.optString("dayFocus"),
                orderInDay = obj.optInt("orderInDay", idx).coerceAtLeast(0),
                sessionsInDay = obj.optInt("sessionsInDay", 1).coerceAtLeast(1),
                planReason = obj.optString("planReason"),
                planUpdatedAt = obj.optString("planUpdatedAt").ifBlank { updatedAt },
                sourceEpoch = sourceEpoch,
                syncedAt = nowMs,
                status = normalizedStatus,
                isCurrentActive = isCurrentActive
            )
        }

        val sortedItems = dedup.values.sortedWith(
            compareBy<BytewisePlannedLectureEntity> { it.scheduledDate }
                .thenBy { it.orderInDay }
                .thenBy { it.day }
                .thenBy { it.planItemId }
        )

        val activeObj = root["activeSession"] as? JsonObject
        val activeFlagItem = sortedItems.firstOrNull { it.isCurrentActive && !isInactiveStatus(it.status) }
        val activeDay = (activeObj?.optInt("day", 0) ?: root.optInt("activeDay", 0))
            .takeIf { it > 0 } ?: activeFlagItem?.day ?: 0
        val activeSessionId = activeObj?.optString("sessionId").orEmpty()
            .ifBlank { root.optString("activeSessionId") }
            .ifBlank { activeFlagItem?.sessionId.orEmpty() }
        val activeSessionTitle = activeObj?.optString("title").orEmpty()
            .ifBlank { root.optString("activeSessionTitle") }
            .ifBlank { activeFlagItem?.title.orEmpty() }
        val activeModuleId = activeObj?.optString("moduleId").orEmpty()
            .ifBlank { root.optString("activeModuleId") }
            .ifBlank { activeFlagItem?.moduleId.orEmpty() }
        val activeTopicId = activeObj?.optString("topicId").orEmpty()
            .ifBlank { root.optString("activeTopicId") }
            .ifBlank { activeFlagItem?.topicId.orEmpty() }

        val heldModuleIds = root.optStringSet("heldModuleIds", "holdModuleIds")
        val skippedModuleIds = root.optStringSet("skippedModuleIds")
        val heldTopicIds = root.optStringSet("heldTopicIds", "holdTopicIds")
        val skippedTopicIds = root.optStringSet("skippedTopicIds")

        val declaredPlannedCount = root.optInt("plannedCount", sortedItems.size).coerceAtLeast(0)
        val distinctModules = sortedItems.mapNotNull { it.moduleId.ifBlank { null } }.distinct().size
        val declaredModuleCount = root.optInt("moduleCount", distinctModules).coerceAtLeast(0)

        return ParsedPlansPayload(
            plansSchemaVersion = schemaVersion,
            reason = reason,
            plannedCount = declaredPlannedCount,
            moduleCount = if (declaredModuleCount > 0 || sortedItems.isEmpty()) declaredModuleCount else distinctModules,
            plansHash = plansHash,
            updatedAt = updatedAt,
            truncated = truncated,
            items = sortedItems,
            activeDay = activeDay,
            activeSessionId = activeSessionId,
            activeSessionTitle = activeSessionTitle,
            activeModuleId = activeModuleId,
            activeTopicId = activeTopicId,
            heldModuleIds = heldModuleIds,
            skippedModuleIds = skippedModuleIds,
            heldTopicIds = heldTopicIds,
            skippedTopicIds = skippedTopicIds
        )
    }

    /**
     * Authoritative completion status for a planned lecture, derived strictly from active
     * Bytewise completion records so completion state is always 100% consistent across screens.
     */
    fun isCompleted(
        plan: BytewisePlannedLectureEntity,
        activeCompletedDays: Set<Int>,
        activeCompletedSessionIds: Set<String>
    ): Boolean {
        if (plan.day > 0 && plan.day in activeCompletedDays) return true
        if (plan.sessionId.isNotBlank() && plan.sessionId in activeCompletedSessionIds) return true
        return false
    }

    fun normalizeDateIso(raw: String): String? {
        val candidate = raw.trim().take(10)
        if (!isoDateRegex.matches(candidate)) return null
        return runCatching { LocalDate.parse(candidate).toString() }.getOrNull()
    }

    /**
     * Parses Bytewise estimatedTime strings like "45 min", "1.5h", "1 hr 30 min", "30-45m"
     * into minutes clamped to 15..360. Falls back to [fallbackMinutes] when blank or unparseable.
     */
    fun parseEstimatedMinutes(estimatedTime: String, fallbackMinutes: Int = 60): Int {
        val clean = estimatedTime.trim().lowercase()
        if (clean.isBlank()) return fallbackMinutes.coerceIn(15, 360)

        var total = 0.0
        var matched = false

        val hourRegex = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:hours?|hrs?|h\\b)")
        val minRegex = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:minutes?|mins?|m\\b)")

        val hourMatches = hourRegex.findAll(clean).toList()
        if (hourMatches.isNotEmpty()) {
            // If range like "1-2 hours", take the upper bound for safe time-limit planning.
            val lastVal = hourMatches.last().groupValues[1].toDoubleOrNull()
            if (lastVal != null) {
                total += lastVal * 60.0
                matched = true
            }
        }
        val minMatches = minRegex.findAll(clean).toList()
        if (minMatches.isNotEmpty()) {
            val lastVal = minMatches.last().groupValues[1].toDoubleOrNull()
            if (lastVal != null) {
                total += lastVal
                matched = true
            }
        }
        if (!matched) {
            val plain = Regex("(\\d+)").findAll(clean).lastOrNull()?.groupValues?.get(1)?.toIntOrNull()
            if (plain != null && plain > 0) {
                total = if (plain <= 6) plain * 60.0 else plain.toDouble()
                matched = true
            }
        }
        if (!matched || total <= 0.0) return fallbackMinutes.coerceIn(15, 360)
        return total.toInt().coerceIn(15, 360)
    }

    const val STATUS_HOLD = "HOLD"
    const val STATUS_SKIPPED = "SKIPPED"
    const val STATUS_INACTIVE = "INACTIVE"
    const val STATUS_ACTIVE = "ACTIVE"

    fun normalizeStatus(raw: String): String {
        return when (raw.trim().uppercase()) {
            "HOLD", "ON_HOLD", "PAUSED", "DEFERRED" -> STATUS_HOLD
            "SKIP", "SKIPPED", "OMITTED" -> STATUS_SKIPPED
            "INACTIVE", "DISABLED", "ARCHIVED" -> STATUS_INACTIVE
            "ACTIVE", "CURRENT", "IN_PROGRESS" -> STATUS_ACTIVE
            else -> raw.trim().uppercase()
        }
    }

    fun isHoldStatus(raw: String): Boolean = normalizeStatus(raw) == STATUS_HOLD

    fun isSkippedStatus(raw: String): Boolean = normalizeStatus(raw) == STATUS_SKIPPED

    fun isInactiveStatus(raw: String): Boolean {
        val norm = normalizeStatus(raw)
        return norm == STATUS_HOLD || norm == STATUS_SKIPPED || norm == STATUS_INACTIVE
    }

    fun isPlanInactive(
        plan: BytewisePlannedLectureEntity,
        heldModuleIds: Set<String> = emptySet(),
        skippedModuleIds: Set<String> = emptySet(),
        heldTopicIds: Set<String> = emptySet(),
        skippedTopicIds: Set<String> = emptySet()
    ): Boolean {
        if (isInactiveStatus(plan.status)) return true
        if (plan.moduleId.isNotBlank() && (plan.moduleId in heldModuleIds || plan.moduleId in skippedModuleIds)) return true
        if (plan.topicId.isNotBlank() && (plan.topicId in heldTopicIds || plan.topicId in skippedTopicIds)) return true
        return false
    }

    fun parseStatusSet(raw: String?): Set<String> {
        if (raw.isNullOrBlank()) return emptySet()
        val trimmed = raw.trim()
        if (trimmed.startsWith("[")) {
            return runCatching {
                val arr = json.parseToJsonElement(trimmed) as? JsonArray ?: return@runCatching emptySet()
                arr.mapNotNull { (it as? JsonPrimitive)?.content?.trim()?.takeIf { s -> s.isNotBlank() } }.toSet()
            }.getOrDefault(emptySet())
        }
        return trimmed.split(',', ';', '\n').map { it.trim() }.filter { it.isNotBlank() }.toSet()
    }

    fun resolveCurrentActiveSession(
        metaActive: BytewiseActiveSessionMeta,
        plannedLectures: List<BytewisePlannedLectureEntity>,
        activeCompletedDays: Set<Int>,
        heldModuleIds: Set<String>,
        skippedModuleIds: Set<String>,
        heldTopicIds: Set<String>,
        skippedTopicIds: Set<String>
    ): BytewiseActiveSessionMeta? {
        if (metaActive.hasLivePointer) {
            val moduleInactive = metaActive.moduleId.isNotBlank() &&
                (metaActive.moduleId in heldModuleIds || metaActive.moduleId in skippedModuleIds)
            val topicInactive = metaActive.topicId.isNotBlank() &&
                (metaActive.topicId in heldTopicIds || metaActive.topicId in skippedTopicIds)
            if (!moduleInactive && !topicInactive) {
                return metaActive.copy(source = metaActive.source.ifBlank { "BYTEWISE_LIVE" })
            }
        }
        val flagged = plannedLectures.firstOrNull {
            it.isCurrentActive &&
                it.day !in activeCompletedDays &&
                !isPlanInactive(it, heldModuleIds, skippedModuleIds, heldTopicIds, skippedTopicIds)
        }
        if (flagged != null) {
            return BytewiseActiveSessionMeta(
                day = flagged.day,
                sessionId = flagged.sessionId,
                title = flagged.title,
                moduleId = flagged.moduleId,
                topicId = flagged.topicId,
                source = "PLANNED_FLAG"
            )
        }
        return null
    }

    private fun JsonObject.optString(key: String): String {
        val prim = this[key] as? JsonPrimitive ?: return ""
        if (!prim.isString && prim.content == "null") return ""
        return prim.content.trim()
    }

    private fun JsonObject.optStringSet(vararg keys: String): Set<String> {
        for (key in keys) {
            val el = this[key] ?: continue
            when (el) {
                is JsonArray -> return el.mapNotNull {
                    (it as? JsonPrimitive)?.content?.trim()?.takeIf { s -> s.isNotBlank() }
                }.toSet()
                is JsonPrimitive -> if (el.content != "null") return parseStatusSet(el.content)
                else -> {}
            }
        }
        return emptySet()
    }

    private fun JsonObject.optInt(key: String, default: Int): Int {
        val prim = this[key] as? JsonPrimitive ?: return default
        return prim.intOrNull ?: prim.content.trim().toIntOrNull() ?: default
    }

    private fun JsonObject.optBoolean(key: String, default: Boolean): Boolean {
        val prim = this[key] as? JsonPrimitive ?: return default
        return prim.booleanOrNull ?: default
    }
}

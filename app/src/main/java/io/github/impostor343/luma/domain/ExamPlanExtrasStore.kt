package io.github.impostor343.luma.domain

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Zero-migration extended customization settings for an Exam Plan.
 * Stored in SharedPreferences as JSON keyed by `planId` so existing Room v36 tables stay untouched.
 */
@Serializable
data class ExamPlanExtras(
    val linkedExamEventId: String? = null,
    val dayEndMinute: Int = 22 * 60,
    val breakMinutes: Int = 10,
    val allowedWeekdays: List<Int> = listOf(1, 2, 3, 4, 5, 6, 7),
    val spreadMode: String = ExamPrepScheduleEngine.SPREAD_BALANCED,
    val includeExamDay: Boolean = false,
    val respectManualSlots: Boolean = true,
    val autoRevisionBuffer: Boolean = false,
    val revisionBufferDays: Int = 1,
    val mockBufferEnabled: Boolean = false,
    val pinnedItemIds: List<String> = emptyList(),
    val cachedRemindersByItemId: Map<String, List<Int>> = emptyMap()
) {
    fun normalizedWeekdays(): Set<Int> =
        allowedWeekdays.filter { it in 1..7 }.toSet().ifEmpty { (1..7).toSet() }

    fun isPinned(itemId: String): Boolean = itemId in pinnedItemIds
}

class ExamPlanExtrasStore private constructor(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val _extrasMap = MutableStateFlow(loadAll())
    val extrasMap: StateFlow<Map<String, ExamPlanExtras>> = _extrasMap.asStateFlow()

    private fun loadAll(): Map<String, ExamPlanExtras> {
        val raw = prefs.getString(KEY_EXTRAS, null)?.takeIf { it.isNotBlank() } ?: return emptyMap()
        return runCatching {
            json.decodeFromString<Map<String, ExamPlanExtras>>(raw)
        }.getOrDefault(emptyMap())
    }

    private fun persist(next: Map<String, ExamPlanExtras>) {
        _extrasMap.value = next
        runCatching {
            prefs.edit().putString(KEY_EXTRAS, json.encodeToString(next)).apply()
        }
    }

    fun getFor(planId: String): ExamPlanExtras =
        _extrasMap.value[planId] ?: ExamPlanExtras()

    fun saveFor(planId: String, extras: ExamPlanExtras) {
        if (planId.isBlank()) return
        val sanitized = extras.copy(
            dayEndMinute = extras.dayEndMinute.coerceIn(6 * 60, 23 * 60 + 55),
            breakMinutes = extras.breakMinutes.coerceIn(0, 60),
            allowedWeekdays = extras.allowedWeekdays.filter { it in 1..7 }.distinct().sorted().ifEmpty { listOf(1, 2, 3, 4, 5, 6, 7) },
            revisionBufferDays = extras.revisionBufferDays.coerceIn(1, 7),
            pinnedItemIds = extras.pinnedItemIds.distinct()
        )
        persist(_extrasMap.value + (planId to sanitized))
    }

    fun setItemPinned(planId: String, itemId: String, pinned: Boolean) {
        if (planId.isBlank() || itemId.isBlank()) return
        val current = getFor(planId)
        val nextPinned = if (pinned) {
            (current.pinnedItemIds + itemId).distinct()
        } else {
            current.pinnedItemIds.filterNot { it == itemId }
        }
        saveFor(planId, current.copy(pinnedItemIds = nextPinned))
    }

    fun cacheReminderOffsets(planId: String, offsetsByItemId: Map<String, List<Int>>) {
        if (planId.isBlank() || offsetsByItemId.isEmpty()) return
        val current = getFor(planId)
        val merged = current.cachedRemindersByItemId + offsetsByItemId.filterValues { it.isNotEmpty() }
        saveFor(planId, current.copy(cachedRemindersByItemId = merged))
    }

    fun deleteFor(planId: String) {
        if (planId !in _extrasMap.value) return
        persist(_extrasMap.value - planId)
    }

    companion object {
        private const val PREFS_NAME = "luma_exam_plan_extras"
        private const val KEY_EXTRAS = "extras_v1"

        @Volatile
        private var INSTANCE: ExamPlanExtrasStore? = null

        fun getInstance(context: Context): ExamPlanExtrasStore =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: ExamPlanExtrasStore(context.applicationContext).also { INSTANCE = it }
            }
    }
}

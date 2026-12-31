package io.github.impostor343.luma.domain

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

/**
 * Identifiers for each independently manageable section inside an AI import batch.
 */
object AiImportSectionKey {
    const val SUBJECTS = "SUBJECTS"
    const val LECTURES = "LECTURES"
    const val HOLIDAYS = "HOLIDAYS"
    const val EXAMS = "EXAMS"
    const val ASSIGNMENTS = "ASSIGNMENTS"
    const val ACADEMIC_EVENTS = "ACADEMIC_EVENTS"
    const val TEACHING_DAYS = "TEACHING_DAYS"
    const val ITEMS = "ITEMS"

    fun labelFor(key: String): String = when (key) {
        SUBJECTS -> "Subjects"
        LECTURES -> "Lectures"
        HOLIDAYS -> "Holidays"
        EXAMS -> "Exams"
        ASSIGNMENTS -> "Assignments"
        ACADEMIC_EVENTS -> "Academic Events"
        TEACHING_DAYS -> "Teaching Days"
        ITEMS -> "Custom Items"
        else -> key
    }
}

@Serializable
data class AiImportBatchRecord(
    val id: String = "imp_${UUID.randomUUID().toString().take(10)}",
    val timestampMillis: Long = System.currentTimeMillis(),
    val targetSemesterId: String = "",
    val targetSemesterName: String = "",
    val createdSemesterId: String? = null,
    val subjectIds: List<String> = emptyList(),
    val lectureIds: List<String> = emptyList(),
    val holidayEventIds: List<String> = emptyList(),
    val examEventIds: List<String> = emptyList(),
    val assignmentEventIds: List<String> = emptyList(),
    val academicEventIds: List<String> = emptyList(),
    val teachingDayEventIds: List<String> = emptyList(),
    val itemEventIds: List<String> = emptyList()
) {
    fun idsForSection(sectionKey: String): List<String> = when (sectionKey) {
        AiImportSectionKey.SUBJECTS -> subjectIds
        AiImportSectionKey.LECTURES -> lectureIds
        AiImportSectionKey.HOLIDAYS -> holidayEventIds
        AiImportSectionKey.EXAMS -> examEventIds
        AiImportSectionKey.ASSIGNMENTS -> assignmentEventIds
        AiImportSectionKey.ACADEMIC_EVENTS -> academicEventIds
        AiImportSectionKey.TEACHING_DAYS -> teachingDayEventIds
        AiImportSectionKey.ITEMS -> itemEventIds
        else -> emptyList()
    }

    fun allEventIds(): List<String> = (
        holidayEventIds + examEventIds + assignmentEventIds +
            academicEventIds + teachingDayEventIds + itemEventIds
        ).distinct()

    fun totalCount(): Int =
        subjectIds.size + lectureIds.size + allEventIds().size

    fun nonEmptySections(): List<Pair<String, Int>> = listOf(
        AiImportSectionKey.SUBJECTS to subjectIds.size,
        AiImportSectionKey.LECTURES to lectureIds.size,
        AiImportSectionKey.HOLIDAYS to holidayEventIds.size,
        AiImportSectionKey.EXAMS to examEventIds.size,
        AiImportSectionKey.ASSIGNMENTS to assignmentEventIds.size,
        AiImportSectionKey.ACADEMIC_EVENTS to academicEventIds.size,
        AiImportSectionKey.TEACHING_DAYS to teachingDayEventIds.size,
        AiImportSectionKey.ITEMS to itemEventIds.size
    ).filter { it.second > 0 }

    fun withoutSection(sectionKey: String): AiImportBatchRecord = when (sectionKey) {
        AiImportSectionKey.SUBJECTS -> copy(subjectIds = emptyList())
        AiImportSectionKey.LECTURES -> copy(lectureIds = emptyList())
        AiImportSectionKey.HOLIDAYS -> copy(holidayEventIds = emptyList())
        AiImportSectionKey.EXAMS -> copy(examEventIds = emptyList())
        AiImportSectionKey.ASSIGNMENTS -> copy(assignmentEventIds = emptyList())
        AiImportSectionKey.ACADEMIC_EVENTS -> copy(academicEventIds = emptyList())
        AiImportSectionKey.TEACHING_DAYS -> copy(teachingDayEventIds = emptyList())
        AiImportSectionKey.ITEMS -> copy(itemEventIds = emptyList())
        else -> this
    }
}

/**
 * Lightweight, zero-migration persistence store recording exact IDs created by each AI import batch,
 * grouped per section so users can delete a single section, an entire import batch, or all AI imports.
 */
class AiImportHistoryStore private constructor(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val _batches = MutableStateFlow(load())
    val batches: StateFlow<List<AiImportBatchRecord>> = _batches.asStateFlow()

    val current: List<AiImportBatchRecord>
        get() = _batches.value

    private fun load(): List<AiImportBatchRecord> {
        val raw = prefs.getString(KEY_BATCHES, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<AiImportBatchRecord>>(raw) }
            .getOrDefault(emptyList())
            .sortedByDescending { it.timestampMillis }
    }

    private fun persist(list: List<AiImportBatchRecord>) {
        val cleaned = list.sortedByDescending { it.timestampMillis }
        _batches.value = cleaned
        prefs.edit().putString(KEY_BATCHES, json.encodeToString(cleaned)).apply()
    }

    fun recordBatch(record: AiImportBatchRecord) {
        if (record.totalCount() == 0 && record.createdSemesterId == null) return
        persist(listOf(record) + _batches.value.filterNot { it.id == record.id })
    }

    fun removeSection(batchId: String, sectionKey: String) {
        val updated = _batches.value.mapNotNull { batch ->
            if (batch.id != batchId) batch
            else {
                val stripped = batch.withoutSection(sectionKey)
                if (stripped.totalCount() == 0 && stripped.createdSemesterId == null) null else stripped
            }
        }
        persist(updated)
    }

    /** Removes individual deleted IDs from recorded batches (and drops batches that become empty). */
    fun removeItemIds(
        subjectIds: Collection<String> = emptyList(),
        lectureIds: Collection<String> = emptyList(),
        eventIds: Collection<String> = emptyList()
    ) {
        val subSet = subjectIds.toSet()
        val lecSet = lectureIds.toSet()
        val evtSet = eventIds.toSet()
        if (subSet.isEmpty() && lecSet.isEmpty() && evtSet.isEmpty()) return
        val updated = _batches.value.mapNotNull { batch ->
            val cleaned = batch.copy(
                subjectIds = if (subSet.isEmpty()) batch.subjectIds else batch.subjectIds.filterNot { it in subSet },
                lectureIds = if (lecSet.isEmpty()) batch.lectureIds else batch.lectureIds.filterNot { it in lecSet },
                holidayEventIds = if (evtSet.isEmpty()) batch.holidayEventIds else batch.holidayEventIds.filterNot { it in evtSet },
                examEventIds = if (evtSet.isEmpty()) batch.examEventIds else batch.examEventIds.filterNot { it in evtSet },
                assignmentEventIds = if (evtSet.isEmpty()) batch.assignmentEventIds else batch.assignmentEventIds.filterNot { it in evtSet },
                academicEventIds = if (evtSet.isEmpty()) batch.academicEventIds else batch.academicEventIds.filterNot { it in evtSet },
                teachingDayEventIds = if (evtSet.isEmpty()) batch.teachingDayEventIds else batch.teachingDayEventIds.filterNot { it in evtSet },
                itemEventIds = if (evtSet.isEmpty()) batch.itemEventIds else batch.itemEventIds.filterNot { it in evtSet }
            )
            if (cleaned.totalCount() == 0 && cleaned.createdSemesterId == null) null else cleaned
        }
        persist(updated)
    }

    fun removeBatch(batchId: String) {
        persist(_batches.value.filterNot { it.id == batchId })
    }

    fun clearAll() {
        persist(emptyList())
    }

    companion object {
        private const val PREFS_NAME = "luma_ai_import_history"
        private const val KEY_BATCHES = "batches_v1"

        @Volatile
        private var instance: AiImportHistoryStore? = null

        fun getInstance(context: Context): AiImportHistoryStore =
            instance ?: synchronized(this) {
                instance ?: AiImportHistoryStore(context).also { instance = it }
            }
    }
}

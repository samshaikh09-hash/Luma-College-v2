package io.github.impostor343.luma.domain

import io.github.impostor343.luma.data.db.CalendarEventEntity
import io.github.impostor343.luma.data.model.EventCategory

/**
 * Shared pure domain helpers for Day View deduplication and Series planning titles.
 */
object DayViewHelpers {

    const val DIARY_CALENDAR_DISPLAY_TITLE = "Diary entry"

    /**
     * Diary entries also create a private marker event (`diary_cal_<id>`, category = DIARY)
     * for month dots / widgets. Day View and Selected Day Agenda render Diary entries directly
     * from `diary_entries`, so marker events are excluded from the regular events list to
     * prevent duplicate rendering.
     */
    fun isDiaryCalendarMarker(event: CalendarEventEntity): Boolean {
        return event.category.equals(EventCategory.DIARY.name, ignoreCase = true) ||
            event.id.startsWith("diary_cal_")
    }

    /** Never expose private diary titles in Calendar event chips or pills. */
    fun safeCalendarEventTitle(event: CalendarEventEntity): String =
        if (isDiaryCalendarMarker(event)) DIARY_CALENDAR_DISPLAY_TITLE else event.title

    /**
     * Privacy-invariant Calendar display pair (title, subtitle) for a DiaryEntryEntity.
     * Even when the diary vault is unlocked, Calendar must ONLY display "Diary entry"
     * and never expose the entry's title, body, or mood.
     */
    fun diaryCalendarSummary(timeText: String, locked: Boolean): Pair<String, String> {
        val subtitle = when {
            locked && timeText.isNotBlank() -> "$timeText • Locked • Tap to unlock"
            locked -> "Locked • Tap to unlock"
            timeText.isNotBlank() -> "$timeText • Tap to view in Diary"
            else -> "Tap to view in Diary"
        }
        return DIARY_CALENDAR_DISPLAY_TITLE to subtitle
    }

    fun filterCalendarEventsWithoutDiaryMarkers(
        events: List<CalendarEventEntity>,
        dateIso: String
    ): List<CalendarEventEntity> {
        return events.filter { it.dateIso == dateIso && !isDiaryCalendarMarker(it) }
    }

    /**
     * Converts a picked series title + internal episodeRef (e.g. "123456S02E05") into a crisp
     * Calendar event title (e.g. "Breaking Bad • S02E05").
     */
    fun formatSeriesPlanTitle(seriesTitle: String, episodeRef: String): String {
        val cleanTitle = seriesTitle.trim()
        if (cleanTitle.isBlank()) return ""
        val trimmedRef = episodeRef.trim()
        val match = Regex("S(\\d{1,2})E(\\d{1,3})", RegexOption.IGNORE_CASE).find(trimmedRef)
        return if (match != null) {
            val s = match.groupValues[1].padStart(2, '0')
            val e = match.groupValues[2].padStart(2, '0')
            "$cleanTitle • S${s}E${e}"
        } else {
            cleanTitle
        }
    }
}

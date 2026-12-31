package io.github.impostor343.luma.domain

import java.time.ZoneId
import java.util.Locale

/** The one place the app reads the device time zone and formats simple clock labels. */
object LumaTime {
    fun zone(): ZoneId = ZoneId.systemDefault()

    /** "12:00 AM", "9:00 AM", "12:00 PM", "11:00 PM". */
    fun formatClock(minutes: Int): String {
        val safe = ((minutes % 1440) + 1440) % 1440
        val h24 = (safe / 60) % 24
        val m = safe % 60
        val h12 = if (h24 % 12 == 0) 12 else h24 % 12
        return String.format(Locale.US, "%d:%02d %s", h12, m, if (h24 < 12) "AM" else "PM")
    }

    /** Parses "9:30 AM", "09:30 PM", or "14:45" into minutes since midnight (0..1439). */
    fun parseClockOrNull(raw: String): Int? {
        val trimmed = raw.trim().uppercase(Locale.US)
        if (trimmed.isBlank()) return null
        val amPmMatch = Regex("""^(\d{1,2}):(\d{2})\s*(AM|PM)$""").matchEntire(trimmed)
        if (amPmMatch != null) {
            var h = amPmMatch.groupValues[1].toIntOrNull() ?: return null
            val m = amPmMatch.groupValues[2].toIntOrNull() ?: return null
            if (h !in 1..12 || m !in 0..59) return null
            val pm = amPmMatch.groupValues[3] == "PM"
            if (pm && h != 12) h += 12
            if (!pm && h == 12) h = 0
            return h * 60 + m
        }
        val h24Match = Regex("""^(\d{1,2}):(\d{2})$""").matchEntire(trimmed)
        if (h24Match != null) {
            val h = h24Match.groupValues[1].toIntOrNull() ?: return null
            val m = h24Match.groupValues[2].toIntOrNull() ?: return null
            if (h !in 0..23 || m !in 0..59) return null
            return h * 60 + m
        }
        return null
    }
}

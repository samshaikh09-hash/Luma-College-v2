package io.github.impostor343.luma.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.impostor343.luma.ui.theme.LocalLumaColors
import java.util.Locale

/**
 * Pure clock helpers shared by [LumaAmPmTimeField] and Freestyle clock-time dialogs.
 */
object LumaAmPmTime {

    data class SplitTime(
        val timeText: String,
        val isPm: Boolean
    )

    private val full12hRegex = Regex("""^\s*(\d{1,2})(?::(\d{1,2}))?\s*(AM|PM|A|P)?\s*$""", RegexOption.IGNORE_CASE)

    /**
     * Converts any stored clock string ("6:00 PM", "18:30", "09:00", "7:15", "") into
     * a clean 12-hour text value ("6:00") and an AM/PM flag.
     */
    fun split(raw: String, defaultIsPm: Boolean = false): SplitTime {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return SplitTime("", defaultIsPm)
        val match = full12hRegex.matchEntire(trimmed) ?: return SplitTime(
            trimmed.filter { it.isDigit() || it == ':' }.take(5),
            defaultIsPm
        )
        val hRaw = match.groupValues[1].toIntOrNull() ?: return SplitTime("", defaultIsPm)
        val mStr = match.groupValues[2]
        val suffix = match.groupValues[3].uppercase(Locale.US)

        val (hour12, isPm) = when {
            suffix == "PM" || suffix == "P" -> {
                val h = when {
                    hRaw == 0 -> 12
                    hRaw > 12 -> hRaw - 12
                    else -> hRaw
                }
                h to true
            }
            suffix == "AM" || suffix == "A" -> {
                val h = when {
                    hRaw == 0 -> 12
                    hRaw > 12 -> hRaw - 12
                    else -> hRaw
                }
                h to false
            }
            hRaw >= 13 -> (hRaw - 12).coerceIn(1, 12) to true
            hRaw == 0 -> 12 to false
            hRaw == 12 -> 12 to true
            else -> hRaw to defaultIsPm
        }

        val normalizedMinutes = if (mStr.isNotEmpty()) {
            val m = mStr.toIntOrNull()?.coerceIn(0, 59) ?: 0
            String.format(Locale.US, ":%02d", m)
        } else {
            ":00"
        }
        return SplitTime("$hour12$normalizedMinutes", isPm)
    }

    /** Formats a 12-hour time text (like "6:30" or "6") plus an AM/PM flag into "6:30 PM". */
    fun format(timeText: String, isPm: Boolean): String {
        val cleaned = timeText.trim()
        if (cleaned.isBlank()) return ""
        val match = full12hRegex.matchEntire(cleaned)
        if (match == null) {
            return "$cleaned ${if (isPm) "PM" else "AM"}"
        }
        val hRaw = match.groupValues[1].toIntOrNull() ?: return ""
        val mRaw = if (match.groupValues[2].isNotEmpty()) match.groupValues[2].toIntOrNull() else 0
        if (mRaw == null || mRaw !in 0..59) return ""
        val hour12 = when {
            hRaw == 0 -> 12
            hRaw in 1..12 -> hRaw
            hRaw in 13..23 -> hRaw - 12
            else -> return ""
        }
        return String.format(Locale.US, "%d:%02d %s", hour12, mRaw, if (isPm) "PM" else "AM")
    }

    /** Parses a string like "6:00 PM", "18:30", or "6:00" (+ fallback [isPm]) into minutes since midnight (0..1439). */
    fun parseToMinutes(raw: String, fallbackIsPm: Boolean = false): Int? {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return null
        val match = full12hRegex.matchEntire(trimmed) ?: return null
        val hRaw = match.groupValues[1].toIntOrNull() ?: return null
        val mRaw = if (match.groupValues[2].isNotEmpty()) match.groupValues[2].toIntOrNull() else 0
        if (mRaw == null || mRaw !in 0..59) return null
        val suffix = match.groupValues[3].uppercase(Locale.US)

        val h24 = when {
            suffix == "AM" || suffix == "A" -> if (hRaw == 12) 0 else if (hRaw in 1..11) hRaw else return null
            suffix == "PM" || suffix == "P" -> if (hRaw == 12) 12 else if (hRaw in 1..11) hRaw + 12 else if (hRaw in 13..23) hRaw else return null
            hRaw in 13..23 -> hRaw
            hRaw == 0 -> 0
            hRaw == 12 -> if (fallbackIsPm) 12 else 0
            hRaw in 1..11 -> if (fallbackIsPm) hRaw + 12 else hRaw
            else -> return null
        }
        return (h24 * 60 + mRaw).coerceIn(0, 1439)
    }

    /** Formats minutes since midnight (0..1439) into "6:00 PM". */
    fun formatFromMinutes(minutesOfDay: Int): String {
        val norm = ((minutesOfDay % 1440) + 1440) % 1440
        val h24 = norm / 60
        val m = norm % 60
        val isPm = h24 >= 12
        val h12 = when {
            h24 == 0 -> 12
            h24 > 12 -> h24 - 12
            else -> h24
        }
        return String.format(Locale.US, "%d:%02d %s", h12, m, if (isPm) "PM" else "AM")
    }

    /** Computes duration in minutes between two clock strings, wrapping overnight when end <= start. */
    fun computeRangeDurationMinutes(startText: String, endText: String): Int? {
        val start = parseToMinutes(startText) ?: return null
        val end = parseToMinutes(endText) ?: return null
        val diff = if (end > start) end - start else (1440 - start) + end
        return diff.coerceIn(1, 1440)
    }
}

/**
 * Reusable clock time input field with a 2-button AM / PM selector so users never have to type AM/PM.
 * Emits formatted strings such as "6:00 PM" or "9:30 AM" (or "" when cleared).
 */
@Composable
fun LumaAmPmTimeField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String = "6:00",
    defaultIsPm: Boolean = false,
    compact: Boolean = false
) {
    val ext = LocalLumaColors.current
    var timeText by remember { mutableStateOf(LumaAmPmTime.split(value, defaultIsPm).timeText) }
    var isPm by remember { mutableStateOf(LumaAmPmTime.split(value, defaultIsPm).isPm) }

    // Sync whenever parent sets a new value programmatically (presets, quick-picks, edit dialog init)
    val lastSynced = remember { mutableStateOf(value) }
    if (value != lastSynced.value) {
        lastSynced.value = value
        if (value.isBlank()) {
            timeText = ""
        } else {
            val split = LumaAmPmTime.split(value, isPm)
            timeText = split.timeText
            isPm = split.isPm
        }
    }

    fun emit(nextText: String, nextIsPm: Boolean) {
        timeText = nextText
        isPm = nextIsPm
        val emitted = if (nextText.isBlank()) {
            ""
        } else {
            val parsed = LumaAmPmTime.format(nextText, nextIsPm)
            if (parsed.isNotBlank()) parsed else "$nextText ${if (nextIsPm) "PM" else "AM"}"
        }
        lastSynced.value = emitted
        onValueChange(emitted)
    }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp)
    ) {
        OutlinedTextField(
            value = timeText,
            onValueChange = { raw ->
                val lower = raw.lowercase(Locale.US)
                val full24h = Regex("""^\s*(1[3-9]|2[0-3]):(\d{2})""").containsMatchIn(raw)
                val hasMeridiem = lower.contains("p") || lower.contains("a")
                val detectedPm = when {
                    lower.contains("p") -> true
                    lower.contains("a") -> false
                    full24h -> true
                    else -> isPm
                }
                val cleaned = when {
                    raw.isBlank() -> ""
                    full24h || hasMeridiem -> LumaAmPmTime.split(raw, detectedPm).timeText
                    else -> raw.filter { it.isDigit() || it == ':' }.take(5)
                }
                emit(cleaned, detectedPm)
            },
            label = { Text(label, maxLines = 1, softWrap = false) },
            placeholder = { Text(placeholder, maxLines = 1, softWrap = false) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier
                .weight(1f)
                .bringIntoViewOnFocus()
        )

        val btnWidth = if (compact) 38.dp else 44.dp
        val btnHeight = if (compact) 25.dp else 27.dp
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = ext.cardSoftBg,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
            modifier = Modifier.padding(top = 6.dp)
        ) {
            Column(
                modifier = Modifier.width(btnWidth),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                AmPmButton(
                    text = "AM",
                    selected = !isPm,
                    onClick = { emit(timeText, false) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(btnHeight)
                )
                AmPmButton(
                    text = "PM",
                    selected = isPm,
                    onClick = { emit(timeText, true) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(btnHeight)
                )
            }
        }
    }
}

@Composable
private fun AmPmButton(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bg = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface.copy(alpha = 0.0f)
    val fg = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        shape = RoundedCornerShape(9.dp),
        color = bg,
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold
                ),
                color = fg,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

package io.github.impostor343.luma.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LocalOffer
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.impostor343.luma.data.db.CalendarEventEntity
import io.github.impostor343.luma.data.db.DiaryEntryEntity
import io.github.impostor343.luma.data.db.ReviewEntity
import io.github.impostor343.luma.data.model.EventCategory
import io.github.impostor343.luma.data.model.ReviewCategory
import io.github.impostor343.luma.ui.theme.LocalLumaColors
import java.util.Locale

object TagHistoryHelper {

    fun parseCsvTags(rawCsv: String): List<String> {
        val seen = LinkedHashSet<String>()
        val result = mutableListOf<String>()
        rawCsv.split(",").forEach { part ->
            val trimmed = part.trim()
            if (trimmed.isNotBlank()) {
                val key = trimmed.lowercase(Locale.US)
                if (seen.add(key)) {
                    result += trimmed
                }
            }
        }
        return result
    }

    fun toggleCsvTag(currentCsv: String, tag: String): String {
        val trimmed = tag.trim()
        if (trimmed.isBlank()) return currentCsv
        val parts = parseCsvTags(currentCsv).toMutableList()
        val existingIdx = parts.indexOfFirst { it.equals(trimmed, ignoreCase = true) }
        if (existingIdx >= 0) {
            parts.removeAt(existingIdx)
        } else {
            parts.add(trimmed)
        }
        return parts.joinToString(", ")
    }

    fun isCsvTagSelected(currentCsv: String, tag: String): Boolean {
        val trimmed = tag.trim()
        if (trimmed.isBlank()) return false
        return parseCsvTags(currentCsv).any { it.equals(trimmed, ignoreCase = true) }
    }

    fun lastUsedFromDiary(entries: List<DiaryEntryEntity>, limit: Int = 8): List<String> {
        val seen = LinkedHashSet<String>()
        val out = mutableListOf<String>()
        entries
            .sortedByDescending { maxOf(it.updatedAt, it.createdAt) }
            .forEach { entry ->
                parseCsvTags(entry.tagsCsv).forEach { tag ->
                    val key = tag.lowercase(Locale.US)
                    if (seen.add(key)) {
                        out += tag
                        if (out.size >= limit) return out
                    }
                }
            }
        return out
    }

    fun lastUsedFromEvents(
        events: List<CalendarEventEntity>,
        category: EventCategory? = null,
        limit: Int = 8
    ): List<String> {
        val seen = LinkedHashSet<String>()
        val out = mutableListOf<String>()
        val sorted = events.sortedByDescending { maxOf(it.updatedAt, it.createdAt) }
        val sameCategoryFirst = if (category != null) {
            sorted.filter { it.category.equals(category.name, ignoreCase = true) } +
                sorted.filterNot { it.category.equals(category.name, ignoreCase = true) }
        } else {
            sorted
        }
        for (evt in sameCategoryFirst) {
            val tag = evt.customTag.trim()
            if (tag.isNotBlank()) {
                val key = tag.lowercase(Locale.US)
                if (seen.add(key)) {
                    out += tag
                    if (out.size >= limit) break
                }
            }
        }
        return out
    }

    fun lastUsedFromReviews(
        reviews: List<ReviewEntity>,
        category: ReviewCategory? = null,
        limit: Int = 8
    ): List<String> {
        val seen = LinkedHashSet<String>()
        val out = mutableListOf<String>()
        val sorted = reviews.sortedByDescending { maxOf(it.updatedAt, it.createdAt) }
        val prioritized = if (category != null) {
            sorted.filter { it.category.equals(category.name, ignoreCase = true) } +
                sorted.filterNot { it.category.equals(category.name, ignoreCase = true) }
        } else {
            sorted
        }
        for (rev in prioritized) {
            for (tag in parseCsvTags(rev.tagsCsv)) {
                val key = tag.lowercase(Locale.US)
                if (seen.add(key)) {
                    out += tag
                    if (out.size >= limit) return out
                }
            }
        }
        return out
    }

    fun commonTagsForDiary(): List<String> = listOf(
        "Gratitude", "Win", "Study", "Reflection", "College", "Friends", "Health", "Goals", "Idea", "Sleep"
    )

    fun commonTagsForEventCategory(cat: EventCategory): List<String> = when (cat) {
        EventCategory.WORKING_DAY -> listOf("Extra Lab", "Make-up Day", "Full Day", "Practical", "Academic")
        EventCategory.HOLIDAY -> listOf("Public Holiday", "College Break", "Festival", "Rest Day", "Weekend")
        EventCategory.COLLEGE_LECTURE -> listOf("Lecture", "Lab", "Tutorial", "Practical", "Seminar")
        EventCategory.COLLEGE_EXAM -> listOf("Mid-Sem", "End-Sem", "Quiz", "Viva", "Practical Exam")
        EventCategory.PERSONAL_TASK -> listOf("Routine", "Focus", "Errand", "Health", "Fitness")
        EventCategory.MOVIE -> listOf("Theatre", "Rewatch", "Weekend", "IMAX", "Watchlist")
        EventCategory.SERIES -> listOf("New Episode", "Finale", "Binge", "Rewatch", "Catch-up")
        EventCategory.BOOK -> listOf("Chapter", "Fiction", "Non-Fiction", "Notes", "Night Read")
        EventCategory.READING -> listOf("Revision", "PYQ", "Notes", "Concept", "Practice")
        EventCategory.BYTEWISE -> listOf("Module", "DSA", "Coding", "Project", "Revision")
        EventCategory.CUSTOM -> listOf("Important", "Focus", "Meeting", "Personal")
        EventCategory.ASSIGNMENT -> listOf("Submission", "Lab File", "Report", "Homework", "Write-up")
        EventCategory.PROJECT -> listOf("Milestone", "Sprint", "Build", "Demo", "Review")
        EventCategory.DEADLINE -> listOf("Hard Deadline", "Form", "Fee", "Submission", "Registration")
        EventCategory.REMINDER_COLLEGE -> listOf("Bring File", "Submission", "Meet Prof", "Attendance", "Notice")
        EventCategory.REMINDER_PERSONAL -> listOf("Call", "Buy", "Pay Bill", "Medicine", "Follow Up")
        EventCategory.DIARY -> emptyList()
    }

    fun commonTagsForReviewCategory(cat: ReviewCategory): List<String> = when (cat) {
        ReviewCategory.MOVIES -> listOf("Sci-Fi", "Thriller", "Drama", "Must Watch", "Cinema", "Rewatchable", "Great Score")
        ReviewCategory.SERIES -> listOf("Binge-worthy", "Slow Burn", "Plot Twist", "Character Arc", "Finale", "Must Watch")
        ReviewCategory.BOOKS -> listOf("Insightful", "Page-turner", "Takeaways", "Reference", "Re-read")
        ReviewCategory.EXAMS -> listOf("Tricky", "Lengthy", "Scoring", "Conceptual", "Direct PYQ", "Needs Revision")
        ReviewCategory.LECTURES,
        ReviewCategory.STUDY_TOPICS,
        ReviewCategory.BYTEWISE -> listOf("High Yield", "Crystal Clear", "Tough Topic", "Exam Relevant", "Practice More")
        ReviewCategory.PROJECTS -> listOf("Shipped", "Clean UI", "Bug Fix", "Architecture", "Teamwork")
        ReviewCategory.CUSTOM -> listOf("Memorable", "Worth It", "Lesson Learned", "Recommended")
    }
}

@Composable
fun LumaDialogSectionCard(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    accent: Color = MaterialTheme.colorScheme.primary,
    content: @Composable ColumnScope.() -> Unit
) {
    val ext = LocalLumaColors.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = ext.cardSoftBg,
        border = BorderStroke(0.9.dp, ext.cardBorder),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (icon != null) {
                    Surface(
                        shape = RoundedCornerShape(9.dp),
                        color = accent.copy(alpha = 0.13f),
                        modifier = Modifier.size(26.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            content()
        }
    }
}

/**
 * Reusable Last-Used + Common quick-tag selector for CSV multi-tags or single-value tags.
 */
@Composable
fun TagQuickPickRows(
    lastUsedTags: List<String>,
    commonTags: List<String>,
    isSelected: (String) -> Boolean,
    onToggle: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (lastUsedTags.isNotEmpty()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.History,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "Last used",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(lastUsedTags, key = { "last_${it.lowercase(Locale.US)}" }) { tag ->
                    LumaFilterPill(
                        label = tag,
                        selected = isSelected(tag),
                        onClick = { onToggle(tag) }
                    )
                }
            }
        }
        val filteredCommon = commonTags.filter { common ->
            lastUsedTags.none { it.equals(common, ignoreCase = true) }
        }
        if (filteredCommon.isNotEmpty()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.LocalOffer,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "Common",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(filteredCommon, key = { "common_${it.lowercase(Locale.US)}" }) { tag ->
                    LumaFilterPill(
                        label = tag,
                        selected = isSelected(tag),
                        onClick = { onToggle(tag) }
                    )
                }
            }
        }
    }
}

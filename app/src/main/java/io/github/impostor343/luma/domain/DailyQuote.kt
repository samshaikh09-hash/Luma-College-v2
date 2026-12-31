package io.github.impostor343.luma.domain

import android.content.Context
import io.github.impostor343.luma.data.model.MascotExpression
import io.github.impostor343.luma.data.prefs.CustomStore
import io.github.impostor343.luma.data.prefs.QUOTE_MOOD_ANY
import io.github.impostor343.luma.data.prefs.QUOTE_MOOD_AUTO
import io.github.impostor343.luma.data.prefs.QuoteMode
import io.github.impostor343.luma.data.prefs.normalizeQuoteMood
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs

@Serializable
data class DailyQuote(
    val text: String,
    val speaker: String,
    val source: String,
    val category: String = "",
    val mood: String = ""
)

/**
 * Reads assets/daily_quotes.json once and provides quotes for both Home and the Quotes Widget.
 * Supports:
 * - Turning individual quotes (custom OR built-in) ON/OFF via checkbox without deleting them.
 * - Mascot-mood-based quote filtering (toggleable ON/OFF in Settings) with per-quote Mascot Mood
 *   assignments and automatic matching to the live Mascot expression.
 */
object DailyQuoteProvider {
    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    private var cache: List<DailyQuote>? = null

    private val MASCOT_MOODS: List<String> = MascotExpression.entries.map { it.label }

    /** Deterministically infers a Mascot mood for any quote without an explicit mood tag. */
    fun inferDefaultMood(text: String, category: String = ""): String {
        val lower = text.lowercase(Locale.US)
        return when {
            listOf("cry", "tears", "grief", "loss", "heartbreak", "broken", "sorrow", "weep")
                .any { it in lower } -> MascotExpression.CRYING.label
            listOf("angry", "rage", "fury", "revenge", "hate", "fire", "burn", "enemy", "wrath")
                .any { it in lower } -> MascotExpression.ANGRY.label
            listOf("fear", "panic", "chaos", "pressure", "overwhelm", "storm", "deadline", "hurry", "anx", "battle")
                .any { it in lower } -> MascotExpression.PANIC.label
            listOf("rest", "sleep", "tired", "weary", "slow", "pause", "quiet", "night", "tomorrow", "dream", "gentle")
                .any { it in lower } -> MascotExpression.SLEEPY.label
            listOf("lonely", "dark", "cruel", "scar", "hurt", "miss", "alone", "pain", "shadow", "fall")
                .any { it in lower } -> MascotExpression.SAD.label
            listOf("win", "victory", "champion", "extraordinary", "celebrate", "conquer", "great", "glory", "proud", "crown")
                .any { it in lower } -> MascotExpression.CELEBRATE.label
            listOf("joy", "happy", "smile", "laugh", "wonderful", "beautiful", "bright", "sun", "love", "grateful", "magic", "hope", "rise", "seize")
                .any { it in lower } -> MascotExpression.HAPPY.label
            listOf("focus", "mind", "discipline", "habit", "work", "craft", "study", "plan", "time", "calm", "peace", "still", "truth", "life", "learn")
                .any { it in lower } -> MascotExpression.NEUTRAL.label
            else -> {
                val seed = abs((text + category).hashCode())
                MASCOT_MOODS[seed % MASCOT_MOODS.size]
            }
        }
    }

    /** Maps the live Mascot expression directly into its canonical quote mood label. */
    fun resolveAutoMood(mascotExpression: MascotExpression?): String =
        (mascotExpression ?: MascotExpression.HAPPY).label

    /** Pure Mascot mood filter (easy to test). Keeps matching quotes; falls back gracefully if pool is empty. */
    fun filterByMood(
        quotes: List<DailyQuote>,
        moodBasedEnabled: Boolean,
        targetMood: String
    ): List<DailyQuote> {
        if (!moodBasedEnabled || quotes.isEmpty()) return quotes
        val normalized = normalizeQuoteMood(targetMood, allowAuto = false)
        if (normalized.isEmpty() || normalized.equals(QUOTE_MOOD_ANY, ignoreCase = true)) return quotes

        val exact = quotes.filter {
            normalizeQuoteMood(it.mood, allowAuto = false).equals(normalized, ignoreCase = true)
        }
        if (exact.size >= 2) return exact

        val withAny = quotes.filter {
            val m = normalizeQuoteMood(it.mood, allowAuto = false)
            m.equals(normalized, ignoreCase = true) || m.equals(QUOTE_MOOD_ANY, ignoreCase = true)
        }
        return when {
            exact.isNotEmpty() -> (exact + withAny).distinctBy { it.text }
            withAny.isNotEmpty() -> withAny
            else -> quotes
        }
    }

    /** Returns every built-in quote with its effective Mascot mood (user override if set, else inferred). */
    fun allBuiltInWithMood(context: Context): List<DailyQuote> {
        val overrides = CustomStore.builtInQuoteMoodOverrides.value
        return builtIn(context).map { q ->
            val override = overrides[CustomStore.quoteKey(q.text)]
            val effectiveMood = override?.takeIf { it.isNotBlank() }?.let { normalizeQuoteMood(it) }
                ?: q.mood.takeIf { it.isNotBlank() }?.let { normalizeQuoteMood(it) }
                ?: inferDefaultMood(q.text, q.category)
            q.copy(mood = effectiveMood)
        }
    }

    /** Active enabled built-in quotes (excluding unchecked / turned-off quotes). */
    private fun enabledBuiltIn(context: Context): List<DailyQuote> =
        allBuiltInWithMood(context).filter { CustomStore.isBuiltInQuoteEnabled(it.text) }

    /** Active enabled custom quotes (excluding unchecked / turned-off lines). */
    private fun enabledMine(): List<DailyQuote> =
        CustomStore.customLines.value
            .filter { it.enabled && it.text.isNotBlank() }
            .map {
                DailyQuote(
                    text = it.text,
                    speaker = it.speaker.ifBlank { "Me" },
                    source = "",
                    category = "custom",
                    mood = normalizeQuoteMood(it.mood, allowAuto = false)
                )
            }

    private fun resolveTargetMood(liveMoodHint: String?): String {
        val active = CustomStore.activeQuoteMood.value
        return if (active.equals(QUOTE_MOOD_AUTO, ignoreCase = true)) {
            normalizeQuoteMood(liveMoodHint, allowAuto = false)
                .takeIf { it != QUOTE_MOOD_ANY }
                ?: MascotExpression.HAPPY.label
        } else {
            normalizeQuoteMood(active, allowAuto = false)
        }
    }

    /** Built-in lines plus the user's own enabled lines, filtered by Mascot mood if enabled in Settings. */
    fun all(context: Context, liveMoodHint: String? = null): List<DailyQuote> {
        val builtIn = enabledBuiltIn(context)
        val mine = enabledMine()
        val combined = when (CustomStore.quoteMode.value) {
            QuoteMode.BUILT_IN, QuoteMode.OFF -> builtIn
            QuoteMode.BOTH -> builtIn + mine
            QuoteMode.MINE -> if (mine.isEmpty()) builtIn else mine
        }
        return filterByMood(
            quotes = combined,
            moodBasedEnabled = CustomStore.moodBasedQuotesEnabled.value,
            targetMood = resolveTargetMood(liveMoodHint)
        )
    }

    /**
     * Widget-safe quote list that ensures CustomStore is loaded from SharedPreferences
     * even when invoked from a cold AppWidgetProvider broadcast.
     */
    fun allForWidget(context: Context, liveMoodHint: String? = null): List<DailyQuote> {
        CustomStore.init(context.applicationContext)
        val builtIn = enabledBuiltIn(context)
        val mine = enabledMine()
        val combined = when (CustomStore.quoteMode.value) {
            QuoteMode.BUILT_IN -> builtIn
            QuoteMode.BOTH -> builtIn + mine
            QuoteMode.MINE -> if (mine.isEmpty()) builtIn else mine
            QuoteMode.OFF -> if (mine.isNotEmpty()) mine else builtIn
        }
        return filterByMood(
            quotes = combined,
            moodBasedEnabled = CustomStore.moodBasedQuotesEnabled.value,
            targetMood = resolveTargetMood(liveMoodHint)
        )
    }

    private fun builtIn(context: Context): List<DailyQuote> {
        cache?.let { return it }
        val raw = runCatching {
            context.assets.open("daily_quotes.json").bufferedReader().use { it.readText() }
        }.getOrNull()
        val list = raw?.let { runCatching { json.decodeFromString<List<DailyQuote>>(it) }.getOrNull() }.orEmpty()
        cache = list
        return list
    }

    /** A random line. Pass the current one as [avoid] so tapping for another never repeats it back-to-back. */
    fun randomQuote(context: Context, avoid: DailyQuote? = null, liveMoodHint: String? = null): DailyQuote {
        val list = all(context, liveMoodHint)
        if (list.isEmpty()) return DailyQuote("Keep going, one hour at a time.", "Luma", "", mood = MascotExpression.HAPPY.label)
        val pool = if (list.size > 1 && avoid != null) list.filter { it.text != avoid.text }.ifEmpty { list } else list
        return pool.random()
    }

    fun randomQuoteForWidget(context: Context, avoidText: String? = null, liveMoodHint: String? = null): DailyQuote {
        val list = allForWidget(context, liveMoodHint)
        if (list.isEmpty()) return DailyQuote("The world is cruel, yet it's also beautiful", "Luma", "", mood = MascotExpression.NEUTRAL.label)
        val pool = if (list.size > 1 && !avoidText.isNullOrBlank()) {
            list.filter { it.text != avoidText }.ifEmpty { list }
        } else list
        return pool.random()
    }

    fun forDate(context: Context, date: LocalDate, liveMoodHint: String? = null): DailyQuote {
        val list = all(context, liveMoodHint)
        if (list.isEmpty()) return DailyQuote("Keep going, one hour at a time.", "Luma", "", mood = MascotExpression.HAPPY.label)
        val index = ((date.toEpochDay() * 7919L) % list.size + list.size).toInt() % list.size
        return list[index]
    }

    fun forDateForWidget(context: Context, date: LocalDate, liveMoodHint: String? = null): DailyQuote {
        val list = allForWidget(context, liveMoodHint)
        if (list.isEmpty()) return DailyQuote("The world is cruel, yet it's also beautiful", "Luma", "", mood = MascotExpression.NEUTRAL.label)
        val index = ((date.toEpochDay() * 7919L) % list.size + list.size).toInt() % list.size
        return list[index]
    }
}

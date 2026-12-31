package io.github.impostor343.luma.data.prefs

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateOf
import io.github.impostor343.luma.data.model.CustomNames
import io.github.impostor343.luma.data.model.EventCategory
import io.github.impostor343.luma.data.model.MascotExpression
import io.github.impostor343.luma.scoring.MascotRules
import io.github.impostor343.luma.scoring.MascotThresholds
import io.github.impostor343.luma.scoring.PointOverrides
import io.github.impostor343.luma.scoring.PointRules
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Locale

@Serializable
data class CustomLine(
    val text: String,
    val speaker: String = "",
    val mood: String = QUOTE_MOOD_ANY,
    val enabled: Boolean = true
)

const val QUOTE_MOOD_ANY = "Any"
const val QUOTE_MOOD_AUTO = "Auto"

/** All quote moods correspond directly to the live Mascot moods (+ Any). */
val QUOTE_MOODS: List<String> = listOf(QUOTE_MOOD_ANY) + MascotExpression.entries.map { it.label }

/**
 * Normalizes any Mascot expression label/name or legacy mood label into a canonical Mascot quote mood.
 */
fun normalizeQuoteMood(raw: String?, allowAuto: Boolean = false): String {
    val clean = raw?.trim().orEmpty()
    if (clean.isEmpty()) return if (allowAuto) QUOTE_MOOD_AUTO else QUOTE_MOOD_ANY
    if (allowAuto && clean.equals(QUOTE_MOOD_AUTO, ignoreCase = true)) return QUOTE_MOOD_AUTO
    if (clean.equals(QUOTE_MOOD_ANY, ignoreCase = true)) return QUOTE_MOOD_ANY

    MascotExpression.entries.firstOrNull {
        it.label.equals(clean, ignoreCase = true) || it.name.equals(clean, ignoreCase = true)
    }?.let { return it.label }

    return when (clean.lowercase(Locale.US)) {
        "celebrate", "celebrating", "proud", "excited", "victorious" -> MascotExpression.CELEBRATE.label
        "happy", "motivated", "joy", "good", "grateful" -> MascotExpression.HAPPY.label
        "neutral", "focused", "calm", "reflective", "steady" -> MascotExpression.NEUTRAL.label
        "sleepy", "tired", "exhausted", "rest" -> MascotExpression.SLEEPY.label
        "sad", "down", "low", "lonely" -> MascotExpression.SAD.label
        "panic", "panicked", "stressed", "anxious", "overwhelmed" -> MascotExpression.PANIC.label
        "crying", "cry", "heartbroken" -> MascotExpression.CRYING.label
        "angry", "frustrated", "mad" -> MascotExpression.ANGRY.label
        else -> if (allowAuto) QUOTE_MOOD_AUTO else QUOTE_MOOD_ANY
    }
}

enum class QuoteMode(val label: String) {
    BUILT_IN("Built-in lines only"),
    BOTH("Built-in lines and my lines"),
    MINE("My lines only"),
    OFF("Hide the card")
}

/**
 * Everything the user changes from Settings > Customize & Settings > Quotes/Points:
 * own motivational lines (with mood & enabled checkbox), built-in quote toggles & mood assignments,
 * points & skip-penalty category selections, category names and mascot percentages.
 * Kept in its own SharedPreferences file so it loads instantly at app start (widgets and notifications need it too).
 */
object CustomStore {
    private const val PREFS = "luma_custom"
    private const val K_NAMES = "names_json"
    private const val K_POINTS = "points_json"
    private const val K_SKIP_CATS = "skip_penalty_categories_json"
    private const val K_LINES = "lines_json"
    private const val K_MODE = "quote_mode"
    private const val K_MOOD_QUOTES_ENABLED = "mood_based_quotes_enabled"
    private const val K_ACTIVE_QUOTE_MOOD = "active_quote_mood"
    private const val K_DISABLED_BUILTIN_QUOTES = "disabled_builtin_quotes_json"
    private const val K_BUILTIN_QUOTE_MOODS = "builtin_quote_moods_json"
    private const val K_CELEBRATE = "mascot_celebrate"
    private const val K_HAPPY = "mascot_happy"
    private const val K_NEUTRAL = "mascot_neutral"
    private const val K_SAD = "mascot_sad"

    const val MAX_LINES = 300
    const val MAX_LINE_LENGTH = 200
    const val MAX_NAME_LENGTH = 24

    private val json = Json { ignoreUnknownKeys = true }
    private var prefs: SharedPreferences? = null

    val customLines = mutableStateOf<List<CustomLine>>(emptyList())
    val quoteMode = mutableStateOf(QuoteMode.BUILT_IN)
    val moodBasedQuotesEnabled = mutableStateOf(false)
    val activeQuoteMood = mutableStateOf(QUOTE_MOOD_AUTO)
    val disabledBuiltInQuotes = mutableStateOf<Set<String>>(emptySet())
    val builtInQuoteMoodOverrides = mutableStateOf<Map<String, String>>(emptyMap())

    val skipPenaltyPoints = mutableStateOf(PointRules.DEFAULT_SKIPPED)
    val skipPenaltyCategories = mutableStateOf<Set<EventCategory>>(PointOverrides.defaultSkipPenaltyCategories())

    fun init(context: Context) {
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p

        CustomNames.replaceAll(readStringMap(p.getString(K_NAMES, null)))
        val loadedPoints = readDoubleMap(p.getString(K_POINTS, null))
        PointOverrides.set(loadedPoints)
        skipPenaltyPoints.value = PointRules.SKIPPED_TASK_PENALTY

        val rawSkipCats = p.getString(K_SKIP_CATS, null)
        if (rawSkipCats != null) {
            val names = readStringSet(rawSkipCats)
            PointOverrides.setSkipPenaltyCategoryNames(names)
            skipPenaltyCategories.value = PointOverrides.skipPenaltyCategoriesSnapshot()
        } else {
            PointOverrides.setSkipPenaltyCategories(null)
            skipPenaltyCategories.value = PointOverrides.defaultSkipPenaltyCategories()
        }

        val d = MascotRules.DEFAULTS
        MascotRules.set(
            MascotThresholds(
                celebrate = p.getInt(K_CELEBRATE, d.celebrate),
                happy = p.getInt(K_HAPPY, d.happy),
                neutral = p.getInt(K_NEUTRAL, d.neutral),
                sad = p.getInt(K_SAD, d.sad)
            )
        )

        customLines.value = runCatching {
            val raw = p.getString(K_LINES, null)
            if (raw.isNullOrBlank()) emptyList()
            else json.decodeFromString<List<CustomLine>>(raw).map {
                it.copy(mood = normalizeQuoteMood(it.mood, allowAuto = false))
            }
        }.getOrDefault(emptyList())
        quoteMode.value = QuoteMode.entries.firstOrNull { it.name == p.getString(K_MODE, null) } ?: QuoteMode.BUILT_IN
        moodBasedQuotesEnabled.value = p.getBoolean(K_MOOD_QUOTES_ENABLED, false)
        activeQuoteMood.value = normalizeQuoteMood(p.getString(K_ACTIVE_QUOTE_MOOD, QUOTE_MOOD_AUTO), allowAuto = true)
        disabledBuiltInQuotes.value = readStringSet(p.getString(K_DISABLED_BUILTIN_QUOTES, null))
        builtInQuoteMoodOverrides.value = readStringMap(p.getString(K_BUILTIN_QUOTE_MOODS, null))
            .mapValues { (_, v) -> normalizeQuoteMood(v, allowAuto = false) }
            .filterValues { it != QUOTE_MOOD_ANY }
    }

    private fun readStringMap(raw: String?): Map<String, String> = runCatching {
        if (raw.isNullOrBlank()) emptyMap() else json.decodeFromString<Map<String, String>>(raw)
    }.getOrDefault(emptyMap())

    private fun readDoubleMap(raw: String?): Map<String, Double> = runCatching {
        if (raw.isNullOrBlank()) emptyMap() else json.decodeFromString<Map<String, Double>>(raw)
    }.getOrDefault(emptyMap())

    private fun readStringSet(raw: String?): Set<String> = runCatching {
        if (raw.isNullOrBlank()) emptySet() else json.decodeFromString<List<String>>(raw).toSet()
    }.getOrDefault(emptySet())

    private fun store(): SharedPreferences? = prefs

    // ---- Category names ----

    /** Only custom names (not equal to the default) should be passed in. */
    fun setNames(names: Map<String, String>) {
        val clean = names.mapValues { it.value.trim().take(MAX_NAME_LENGTH) }.filterValues { it.isNotEmpty() }
        CustomNames.replaceAll(clean)
        store()?.edit()?.putString(K_NAMES, json.encodeToString(clean))?.apply()
    }

    // ---- Points & Skip Task Penalty ----

    /** Only values that differ from the defaults should be passed in. */
    fun setPoints(values: Map<String, Double>) {
        PointOverrides.set(values)
        skipPenaltyPoints.value = PointRules.SKIPPED_TASK_PENALTY
        store()?.edit()?.putString(K_POINTS, json.encodeToString(values))?.apply()
    }

    fun setSkipPenaltyPoints(points: Double) {
        val clamped = points.coerceIn(-250.0, 0.0)
        val current = PointOverrides.snapshot().toMutableMap()
        if (clamped == PointRules.DEFAULT_SKIPPED) {
            current.remove(PointRules.KEY_SKIPPED)
        } else {
            current[PointRules.KEY_SKIPPED] = clamped
        }
        setPoints(current)
    }

    fun setSkipPenaltyCategories(categories: Set<EventCategory>) {
        PointOverrides.setSkipPenaltyCategories(categories)
        skipPenaltyCategories.value = categories
        store()?.edit()?.putString(K_SKIP_CATS, json.encodeToString(categories.map { it.name }.sorted()))?.apply()
    }

    fun toggleSkipPenaltyCategory(category: EventCategory, enabled: Boolean) {
        val next = skipPenaltyCategories.value.toMutableSet()
        if (enabled) next.add(category) else next.remove(category)
        setSkipPenaltyCategories(next)
    }

    // ---- Mascot percentages ----

    fun setMascot(t: MascotThresholds): Boolean {
        if (!MascotRules.set(t)) return false
        store()?.edit()
            ?.putInt(K_CELEBRATE, t.celebrate)
            ?.putInt(K_HAPPY, t.happy)
            ?.putInt(K_NEUTRAL, t.neutral)
            ?.putInt(K_SAD, t.sad)
            ?.apply()
        return true
    }

    // ---- Motivational lines & Mood-based Quotes ----

    fun quoteKey(text: String): String = text.trim().lowercase()

    fun setLines(lines: List<CustomLine>) {
        val clean = lines
            .map {
                CustomLine(
                    text = it.text.trim().take(MAX_LINE_LENGTH),
                    speaker = it.speaker.trim().take(MAX_NAME_LENGTH),
                    mood = normalizeQuoteMood(it.mood, allowAuto = false),
                    enabled = it.enabled
                )
            }
            .filter { it.text.isNotEmpty() }
            .take(MAX_LINES)
        customLines.value = clean
        store()?.edit()?.putString(K_LINES, json.encodeToString(clean))?.apply()
    }

    fun setLineEnabled(index: Int, enabled: Boolean) {
        val cur = customLines.value
        if (index !in cur.indices) return
        setLines(cur.mapIndexed { i, line -> if (i == index) line.copy(enabled = enabled) else line })
    }

    fun setLineMood(index: Int, mood: String) {
        val cur = customLines.value
        if (index !in cur.indices) return
        setLines(cur.mapIndexed { i, line -> if (i == index) line.copy(mood = normalizeQuoteMood(mood, allowAuto = false)) else line })
    }

    fun setQuoteMode(mode: QuoteMode) {
        quoteMode.value = mode
        store()?.edit()?.putString(K_MODE, mode.name)?.apply()
    }

    fun setMoodBasedQuotesEnabled(enabled: Boolean) {
        moodBasedQuotesEnabled.value = enabled
        store()?.edit()?.putBoolean(K_MOOD_QUOTES_ENABLED, enabled)?.apply()
    }

    fun setActiveQuoteMood(mood: String) {
        val clean = normalizeQuoteMood(mood, allowAuto = true)
        activeQuoteMood.value = clean
        store()?.edit()?.putString(K_ACTIVE_QUOTE_MOOD, clean)?.apply()
    }

    fun isBuiltInQuoteEnabled(text: String): Boolean =
        quoteKey(text) !in disabledBuiltInQuotes.value

    fun setBuiltInQuoteEnabled(text: String, enabled: Boolean) {
        val key = quoteKey(text)
        val next = disabledBuiltInQuotes.value.toMutableSet()
        if (enabled) next.remove(key) else next.add(key)
        disabledBuiltInQuotes.value = next
        store()?.edit()?.putString(K_DISABLED_BUILTIN_QUOTES, json.encodeToString(next.toList()))?.apply()
    }

    fun setBuiltInQuoteMood(text: String, mood: String) {
        val key = quoteKey(text)
        val normalized = normalizeQuoteMood(mood, allowAuto = false)
        val next = builtInQuoteMoodOverrides.value.toMutableMap()
        if (normalized == QUOTE_MOOD_ANY) next.remove(key) else next[key] = normalized
        builtInQuoteMoodOverrides.value = next
        store()?.edit()?.putString(K_BUILTIN_QUOTE_MOODS, json.encodeToString(next))?.apply()
    }
}

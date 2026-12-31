package io.github.impostor343.luma.widgets

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.annotation.FontRes
import androidx.core.content.res.ResourcesCompat
import io.github.impostor343.luma.R
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Curated multi-color gradient blends for the Wallpaper Quotes Widget.
 */
enum class QuoteBlendPalette(
    val key: String,
    val label: String,
    val colors: IntArray,
    val darkOutline: Int
) {
    SUNSET_SILK(
        key = "sunset_silk",
        label = "Sunset Silk",
        colors = intArrayOf(
            Color.parseColor("#FFF4D9"),
            Color.parseColor("#FFB48A"),
            Color.parseColor("#F472B6"),
            Color.parseColor("#C084FC")
        ),
        darkOutline = Color.parseColor("#EB2A102B")
    ),
    AURORA_MINT(
        key = "aurora_mint",
        label = "Aurora Mint",
        colors = intArrayOf(
            Color.parseColor("#E0F2FE"),
            Color.parseColor("#7DD3FC"),
            Color.parseColor("#6EE7B7"),
            Color.parseColor("#C4B5FD")
        ),
        darkOutline = Color.parseColor("#EB0B2530")
    ),
    GOLDEN_HOUR(
        key = "golden_hour",
        label = "Golden Hour",
        colors = intArrayOf(
            Color.parseColor("#FFFBEB"),
            Color.parseColor("#FDE047"),
            Color.parseColor("#FB923C"),
            Color.parseColor("#FB7185")
        ),
        darkOutline = Color.parseColor("#EB34160A")
    ),
    CYBER_LILAC(
        key = "cyber_lilac",
        label = "Cyber Lilac",
        colors = intArrayOf(
            Color.parseColor("#F5D0FE"),
            Color.parseColor("#C084FC"),
            Color.parseColor("#818CF8"),
            Color.parseColor("#38BDF8")
        ),
        darkOutline = Color.parseColor("#EB17113A")
    ),
    SAKURA_CREAM(
        key = "sakura_cream",
        label = "Sakura Cream",
        colors = intArrayOf(
            Color.parseColor("#FFFFFF"),
            Color.parseColor("#FBCFE8"),
            Color.parseColor("#F472B6"),
            Color.parseColor("#DDD6FE")
        ),
        darkOutline = Color.parseColor("#EB331228")
    ),
    OCEAN_GLASS(
        key = "ocean_glass",
        label = "Ocean Glass",
        colors = intArrayOf(
            Color.parseColor("#ECFEFF"),
            Color.parseColor("#67E8F9"),
            Color.parseColor("#60A5FA"),
            Color.parseColor("#A5B4FC")
        ),
        darkOutline = Color.parseColor("#EB0B1C38")
    ),
    EMBER_GOLD(
        key = "ember_gold",
        label = "Ember Gold",
        colors = intArrayOf(
            Color.parseColor("#FEF3C7"),
            Color.parseColor("#FBBF24"),
            Color.parseColor("#F97316"),
            Color.parseColor("#E11D48")
        ),
        darkOutline = Color.parseColor("#EB2F0A0F")
    ),
    PURE_IVORY(
        key = "pure_ivory",
        label = "Pure Ivory",
        colors = intArrayOf(
            Color.parseColor("#FFFFFF"),
            Color.parseColor("#F8FAFC"),
            Color.parseColor("#E2E8F0")
        ),
        darkOutline = Color.parseColor("#EB111827")
    ),
    NEON_MINT(
        key = "neon_mint",
        label = "Neon Mint",
        colors = intArrayOf(
            Color.parseColor("#ECFEFF"),
            Color.parseColor("#34D399"),
            Color.parseColor("#2DD4BF"),
            Color.parseColor("#38BDF8")
        ),
        darkOutline = Color.parseColor("#EB062E2A")
    ),
    ROYAL_VIOLET(
        key = "royal_violet",
        label = "Royal Violet",
        colors = intArrayOf(
            Color.parseColor("#EDE9FE"),
            Color.parseColor("#A78BFA"),
            Color.parseColor("#C084FC"),
            Color.parseColor("#F472B6")
        ),
        darkOutline = Color.parseColor("#EB1E0B3D")
    ),
    ROSE_GOLD(
        key = "rose_gold",
        label = "Rose Gold",
        colors = intArrayOf(
            Color.parseColor("#FFF7ED"),
            Color.parseColor("#FDBA74"),
            Color.parseColor("#FDA4AF"),
            Color.parseColor("#F9A8D4")
        ),
        darkOutline = Color.parseColor("#EB381220")
    ),
    CRIMSON_DUSK(
        key = "crimson_dusk",
        label = "Crimson Dusk",
        colors = intArrayOf(
            Color.parseColor("#FFE4E6"),
            Color.parseColor("#FB7185"),
            Color.parseColor("#F43F5E"),
            Color.parseColor("#A855F7")
        ),
        darkOutline = Color.parseColor("#EB2D081B")
    ),
    MATCHA_CREAM(
        key = "matcha_cream",
        label = "Matcha Cream",
        colors = intArrayOf(
            Color.parseColor("#F7FEE7"),
            Color.parseColor("#BEF264"),
            Color.parseColor("#86EFAC"),
            Color.parseColor("#34D399")
        ),
        darkOutline = Color.parseColor("#EB0E2B18")
    ),
    MIDNIGHT_GOLD(
        key = "midnight_gold",
        label = "Midnight Gold",
        colors = intArrayOf(
            Color.parseColor("#FEF9C3"),
            Color.parseColor("#FACC15"),
            Color.parseColor("#F59E0B"),
            Color.parseColor("#FB923C")
        ),
        darkOutline = Color.parseColor("#EB241505")
    ),
    ARCTIC_ICE(
        key = "arctic_ice",
        label = "Arctic Ice",
        colors = intArrayOf(
            Color.parseColor("#FFFFFF"),
            Color.parseColor("#E0F2FE"),
            Color.parseColor("#93C5FD"),
            Color.parseColor("#60A5FA")
        ),
        darkOutline = Color.parseColor("#EB0A1D3D")
    ),
    PEACH_BLOSSOM(
        key = "peach_blossom",
        label = "Peach Blossom",
        colors = intArrayOf(
            Color.parseColor("#FFF1F2"),
            Color.parseColor("#FDBA74"),
            Color.parseColor("#FB7185"),
            Color.parseColor("#FDE047")
        ),
        darkOutline = Color.parseColor("#EB381119")
    ),
    ELECTRIC_CYAN(
        key = "electric_cyan",
        label = "Electric Cyan",
        colors = intArrayOf(
            Color.parseColor("#CFFAFE"),
            Color.parseColor("#22D3EE"),
            Color.parseColor("#38BDF8"),
            Color.parseColor("#818CF8")
        ),
        darkOutline = Color.parseColor("#EB08203E")
    ),
    AMETHYST_TEAL(
        key = "amethyst_teal",
        label = "Amethyst Teal",
        colors = intArrayOf(
            Color.parseColor("#A5F3FC"),
            Color.parseColor("#67E8F9"),
            Color.parseColor("#C084FC"),
            Color.parseColor("#E879F9")
        ),
        darkOutline = Color.parseColor("#EB1D0D36")
    );

    companion object {
        fun fromKey(key: String?): QuoteBlendPalette =
            entries.firstOrNull { it.key == key } ?: SUNSET_SILK
    }
}

enum class QuoteOutlineStyle(val key: String, val label: String) {
    DARK("dark", "Dark Ink"),
    TINTED("tinted", "Blend Ink"),
    LIGHT("light", "Frost Light"),
    BOLD_INK("bold_ink", "Bold Ink"),
    NONE("none", "No Outline");

    companion object {
        fun fromKey(key: String?): QuoteOutlineStyle =
            entries.firstOrNull { it.key == key } ?: DARK
    }
}

enum class QuoteBackgroundStyle(val key: String, val label: String) {
    TRANSPARENT("transparent", "Transparent"),
    FROSTED_DARK("frosted_dark", "Dark Glass"),
    FROSTED_LIGHT("frosted_light", "Light Glass"),
    TINTED_CARD("tinted_card", "Tinted Pill"),
    HAIRLINE_FRAME("hairline_frame", "Outline Frame");

    companion object {
        fun fromKey(key: String?): QuoteBackgroundStyle =
            entries.firstOrNull { it.key == key } ?: TRANSPARENT
    }
}

enum class QuoteLayoutStyle(val key: String, val label: String) {
    STAGGERED("staggered", "Poetic Stagger"),
    CENTERED("centered", "Centered"),
    LEFT_EDITORIAL("editorial", "Editorial Left");

    companion object {
        fun fromKey(key: String?): QuoteLayoutStyle =
            entries.firstOrNull { it.key == key } ?: STAGGERED
    }
}

/**
 * 9 genuinely distinct embedded TTF fonts from res/font/ so switching typography transforms
 * the home-screen Quotes Widget immediately and unmistakably.
 */
enum class QuoteFontStyle(
    val key: String,
    val label: String,
    val sampleTag: String,
    @FontRes val fontRes: Int,
    val sizeBoost: Float = 1.0f,
    val defaultLetterSpacing: Float = 0.02f,
    val fakeBold: Boolean = false
) {
    PLAYFAIR_SERIF(
        key = "playfair_serif",
        label = "Playfair Serif",
        sampleTag = "Editorial",
        fontRes = R.font.playfair_display,
        sizeBoost = 1.04f,
        defaultLetterSpacing = 0.02f,
        fakeBold = true
    ),
    CAVEAT_SCRIPT(
        key = "caveat_script",
        label = "Handwritten",
        sampleTag = "Script",
        fontRes = R.font.caveat,
        sizeBoost = 1.24f,
        defaultLetterSpacing = 0.015f,
        fakeBold = true
    ),
    OSWALD_CINEMA(
        key = "oswald_cinema",
        label = "Cinema Tall",
        sampleTag = "Condensed",
        fontRes = R.font.oswald,
        sizeBoost = 1.12f,
        defaultLetterSpacing = 0.06f,
        fakeBold = true
    ),
    SPACE_GROTESK(
        key = "space_grotesk",
        label = "Space Grotesk",
        sampleTag = "Futuristic",
        fontRes = R.font.space_grotesk,
        sizeBoost = 1.00f,
        defaultLetterSpacing = 0.02f,
        fakeBold = true
    ),
    JETBRAINS_MONO(
        key = "jetbrains_mono",
        label = "Typewriter",
        sampleTag = "Mono",
        fontRes = R.font.jetbrains_mono,
        sizeBoost = 0.90f,
        defaultLetterSpacing = 0.01f,
        fakeBold = true
    ),
    NUNITO_COZY(
        key = "nunito_cozy",
        label = "Cozy Rounded",
        sampleTag = "Soft",
        fontRes = R.font.nunito,
        sizeBoost = 1.02f,
        defaultLetterSpacing = 0.02f,
        fakeBold = true
    ),
    OUTFIT_MINIMAL(
        key = "outfit_minimal",
        label = "Minimal Clean",
        sampleTag = "Modern",
        fontRes = R.font.outfit,
        sizeBoost = 1.02f,
        defaultLetterSpacing = 0.03f,
        fakeBold = false
    ),
    DEJAVU_BOOK(
        key = "dejavu_book",
        label = "Classic Book",
        sampleTag = "Literary",
        fontRes = R.font.dejavu_serif_bold,
        sizeBoost = 0.96f,
        defaultLetterSpacing = 0.015f,
        fakeBold = false
    ),
    PLUS_JAKARTA(
        key = "plus_jakarta",
        label = "Studio Sans",
        sampleTag = "Crisp",
        fontRes = R.font.plus_jakarta_sans,
        sizeBoost = 1.00f,
        defaultLetterSpacing = 0.02f,
        fakeBold = true
    );

    companion object {
        fun fromKey(key: String?): QuoteFontStyle = when (key) {
            "poetic_serif" -> PLAYFAIR_SERIF
            "bold_display" -> OSWALD_CINEMA
            "calm_italic" -> CAVEAT_SCRIPT
            else -> entries.firstOrNull { it.key == key } ?: PLAYFAIR_SERIF
        }
    }
}

enum class QuoteTextSize(val key: String, val label: String, val baseSp: Float, val minSp: Float) {
    EXTRA_SMALL("xs", "XS", 19f, 12f),
    SMALL("small", "Small", 23f, 13f),
    MEDIUM("medium", "Medium", 27f, 15f),
    LARGE("large", "Large", 33f, 17f),
    EXTRA_LARGE("xl", "XL", 40f, 19f),
    JUMBO("jumbo", "Jumbo", 48f, 22f);

    companion object {
        fun fromKey(key: String?): QuoteTextSize =
            entries.firstOrNull { it.key == key } ?: LARGE
    }
}

data class QuoteWidgetStyle(
    val palette: QuoteBlendPalette = QuoteBlendPalette.SUNSET_SILK,
    val outline: QuoteOutlineStyle = QuoteOutlineStyle.DARK,
    val backgroundStyle: QuoteBackgroundStyle = QuoteBackgroundStyle.TRANSPARENT,
    val backgroundOpacity: Float = 0.52f,
    val layout: QuoteLayoutStyle = QuoteLayoutStyle.STAGGERED,
    val font: QuoteFontStyle = QuoteFontStyle.PLAYFAIR_SERIF,
    val textSize: QuoteTextSize = QuoteTextSize.LARGE,
    val textScale: Float = 1.0f,
    val lineSpacingScale: Float = 1.0f,
    val outlineWidthScale: Float = 1.0f,
    val letterSpacingExtra: Float = 0.0f,
    val useSolidColor: Boolean = false,
    val solidColor: Int = 0xFFFFFFFF.toInt(),
    val useCustomBlend: Boolean = false,
    val customStartColor: Int = 0xFFFFF4D9.toInt(),
    val customEndColor: Int = 0xFFC084FC.toInt(),
    val showSpeaker: Boolean = false,
    val uppercase: Boolean = false,
    val italicize: Boolean = false,
    val dropShadow: Boolean = true,
    val tapAction: String = TAP_SHUFFLE
) {
    companion object {
        const val TAP_SHUFFLE = "shuffle"
        const val TAP_HOME = "home"
    }
}

/**
 * Pure Kotlin poetic formatter + high-DPI Bitmap renderer for the Quotes Widget.
 * Every single style property (real TTF font, background glass/card, solid/gradient color,
 * outline, shadow, italic, uppercase, letter spacing, author attribution, layout & scale)
 * is visibly rendered onto the widget Bitmap and updated synchronously on the home screen.
 */
object QuoteWidgetRenderer {

    private const val PREFS_NAME = "luma_quote_widget_prefs"
    private const val KEY_PALETTE = "quote_palette"
    private const val KEY_OUTLINE = "quote_outline"
    private const val KEY_BG_STYLE = "quote_bg_style"
    private const val KEY_BG_OPACITY = "quote_bg_opacity"
    private const val KEY_LAYOUT = "quote_layout"
    private const val KEY_FONT = "quote_font"
    private const val KEY_TEXT_SIZE = "quote_text_size"
    private const val KEY_TEXT_SCALE = "quote_text_scale"
    private const val KEY_LINE_SPACING_SCALE = "quote_line_spacing_scale"
    private const val KEY_OUTLINE_WIDTH_SCALE = "quote_outline_width_scale"
    private const val KEY_LETTER_SPACING_EXTRA = "quote_letter_spacing_extra"
    private const val KEY_USE_SOLID_COLOR = "quote_use_solid_color"
    private const val KEY_SOLID_COLOR = "quote_solid_color"
    private const val KEY_USE_CUSTOM_BLEND = "quote_use_custom_blend"
    private const val KEY_CUSTOM_START_COLOR = "quote_custom_start_color"
    private const val KEY_CUSTOM_END_COLOR = "quote_custom_end_color"
    private const val KEY_SHOW_SPEAKER = "quote_show_speaker"
    private const val KEY_UPPERCASE = "quote_uppercase"
    private const val KEY_ITALICIZE = "quote_italicize"
    private const val KEY_DROP_SHADOW = "quote_drop_shadow"
    private const val KEY_TAP_ACTION = "quote_tap_action"
    private const val KEY_CURRENT_TEXT = "quote_current_text"
    private const val KEY_CURRENT_DAY = "quote_current_day"
    private const val KEY_CURRENT_MOOD = "quote_current_mood"

    private val fontCache = ConcurrentHashMap<Int, Typeface>()

    val CUSTOM_COLOR_SWATCHES: List<Pair<String, Int>> = listOf(
        "Ivory" to 0xFFFFFFFF.toInt(),
        "Cream" to 0xFFFEF3C7.toInt(),
        "Sun" to 0xFFFDE047.toInt(),
        "Amber" to 0xFFFB923C.toInt(),
        "Coral" to 0xFFFB7185.toInt(),
        "Rose" to 0xFFF472B6.toInt(),
        "Fuchsia" to 0xFFE879F9.toInt(),
        "Violet" to 0xFFC084FC.toInt(),
        "Indigo" to 0xFF818CF8.toInt(),
        "Sky" to 0xFF60A5FA.toInt(),
        "Cyan" to 0xFF22D3EE.toInt(),
        "Teal" to 0xFF2DD4BF.toInt(),
        "Mint" to 0xFF6EE7B7.toInt(),
        "Lime" to 0xFFBEF264.toInt(),
        "Crimson" to 0xFFF43F5E.toInt(),
        "Charcoal" to 0xFF1E293B.toInt()
    )

    private val PIVOT_WORDS = setOf("yet", "but", "still", "though", "although", "however", "until", "unless")
    private val WEAK_LINE_ENDERS = setOf(
        "a", "an", "the", "to", "of", "in", "on", "at", "by", "for", "with",
        "my", "your", "our", "his", "her", "its", "their", "this", "that", "as", "or"
    )
    private val WEAK_EMPHASIS_WORDS = setOf(
        "a", "an", "the", "to", "of", "in", "on", "at", "is", "it", "be", "am", "are", "was",
        "were", "me", "my", "we", "us", "so", "or", "as", "by", "if", "do", "up", "no", "too", "now"
    )

    fun loadStyle(context: Context): QuoteWidgetStyle {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return QuoteWidgetStyle(
            palette = QuoteBlendPalette.fromKey(prefs.getString(KEY_PALETTE, null)),
            outline = QuoteOutlineStyle.fromKey(prefs.getString(KEY_OUTLINE, null)),
            backgroundStyle = QuoteBackgroundStyle.fromKey(prefs.getString(KEY_BG_STYLE, null)),
            backgroundOpacity = prefs.getFloat(KEY_BG_OPACITY, 0.52f).coerceIn(0.15f, 0.92f),
            layout = QuoteLayoutStyle.fromKey(prefs.getString(KEY_LAYOUT, null)),
            font = QuoteFontStyle.fromKey(prefs.getString(KEY_FONT, null)),
            textSize = QuoteTextSize.fromKey(prefs.getString(KEY_TEXT_SIZE, null)),
            textScale = prefs.getFloat(KEY_TEXT_SCALE, 1.0f).coerceIn(0.60f, 1.80f),
            lineSpacingScale = prefs.getFloat(KEY_LINE_SPACING_SCALE, 1.0f).coerceIn(0.85f, 1.45f),
            outlineWidthScale = prefs.getFloat(KEY_OUTLINE_WIDTH_SCALE, 1.0f).coerceIn(0.60f, 1.80f),
            letterSpacingExtra = prefs.getFloat(KEY_LETTER_SPACING_EXTRA, 0.0f).coerceIn(0.0f, 0.16f),
            useSolidColor = prefs.getBoolean(KEY_USE_SOLID_COLOR, false),
            solidColor = prefs.getInt(KEY_SOLID_COLOR, Color.WHITE),
            useCustomBlend = prefs.getBoolean(KEY_USE_CUSTOM_BLEND, false),
            customStartColor = prefs.getInt(KEY_CUSTOM_START_COLOR, Color.parseColor("#FFF4D9")),
            customEndColor = prefs.getInt(KEY_CUSTOM_END_COLOR, Color.parseColor("#C084FC")),
            showSpeaker = prefs.getBoolean(KEY_SHOW_SPEAKER, false),
            uppercase = prefs.getBoolean(KEY_UPPERCASE, false),
            italicize = prefs.getBoolean(KEY_ITALICIZE, false),
            dropShadow = prefs.getBoolean(KEY_DROP_SHADOW, true),
            tapAction = prefs.getString(KEY_TAP_ACTION, QuoteWidgetStyle.TAP_SHUFFLE) ?: QuoteWidgetStyle.TAP_SHUFFLE
        )
    }

    /** Uses commit() so immediate home-screen widget redraws never race with stale prefs. */
    fun saveStyle(context: Context, style: QuoteWidgetStyle) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_PALETTE, style.palette.key)
            .putString(KEY_OUTLINE, style.outline.key)
            .putString(KEY_BG_STYLE, style.backgroundStyle.key)
            .putFloat(KEY_BG_OPACITY, style.backgroundOpacity.coerceIn(0.15f, 0.92f))
            .putString(KEY_LAYOUT, style.layout.key)
            .putString(KEY_FONT, style.font.key)
            .putString(KEY_TEXT_SIZE, style.textSize.key)
            .putFloat(KEY_TEXT_SCALE, style.textScale.coerceIn(0.60f, 1.80f))
            .putFloat(KEY_LINE_SPACING_SCALE, style.lineSpacingScale.coerceIn(0.85f, 1.45f))
            .putFloat(KEY_OUTLINE_WIDTH_SCALE, style.outlineWidthScale.coerceIn(0.60f, 1.80f))
            .putFloat(KEY_LETTER_SPACING_EXTRA, style.letterSpacingExtra.coerceIn(0.0f, 0.16f))
            .putBoolean(KEY_USE_SOLID_COLOR, style.useSolidColor)
            .putInt(KEY_SOLID_COLOR, style.solidColor)
            .putBoolean(KEY_USE_CUSTOM_BLEND, style.useCustomBlend)
            .putInt(KEY_CUSTOM_START_COLOR, style.customStartColor)
            .putInt(KEY_CUSTOM_END_COLOR, style.customEndColor)
            .putBoolean(KEY_SHOW_SPEAKER, style.showSpeaker)
            .putBoolean(KEY_UPPERCASE, style.uppercase)
            .putBoolean(KEY_ITALICIZE, style.italicize)
            .putBoolean(KEY_DROP_SHADOW, style.dropShadow)
            .putString(KEY_TAP_ACTION, style.tapAction)
            .commit()
    }

    fun loadSavedQuote(context: Context): Pair<String?, String?> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return Pair(
            prefs.getString(KEY_CURRENT_TEXT, null),
            prefs.getString(KEY_CURRENT_DAY, null)
        )
    }

    fun loadSavedQuoteMood(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_CURRENT_MOOD, "").orEmpty()
    }

    fun saveCurrentQuote(context: Context, text: String, dayIso: String, moodKey: String = "") {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_CURRENT_TEXT, text)
            .putString(KEY_CURRENT_DAY, dayIso)
            .putString(KEY_CURRENT_MOOD, moodKey)
            .commit()
    }

    fun resolveTypeface(context: Context?, font: QuoteFontStyle): Typeface {
        if (context == null) {
            return when (font) {
                QuoteFontStyle.PLAYFAIR_SERIF, QuoteFontStyle.DEJAVU_BOOK -> Typeface.SERIF
                QuoteFontStyle.JETBRAINS_MONO -> Typeface.MONOSPACE
                else -> Typeface.SANS_SERIF
            }
        }
        return fontCache.getOrPut(font.fontRes) {
            runCatching { ResourcesCompat.getFont(context.applicationContext, font.fontRes) }.getOrNull()
                ?: when (font) {
                    QuoteFontStyle.PLAYFAIR_SERIF, QuoteFontStyle.DEJAVU_BOOK -> Typeface.SERIF
                    QuoteFontStyle.JETBRAINS_MONO -> Typeface.MONOSPACE
                    else -> Typeface.SANS_SERIF
                }
        }
    }

    fun formatPoeticLines(rawText: String): List<String> {
        val trimmed = rawText.trim().trim('"', '“', '”')
        if (trimmed.isEmpty()) return listOf("Stay steady")

        if (trimmed.contains('\n')) {
            val manual = trimmed.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (manual.isNotEmpty()) return manual
        }

        val collapsed = trimmed.replace(Regex("\\s+"), " ")
        val clauses = splitIntoClauses(collapsed)
        val lines = mutableListOf<String>()

        for (clause in clauses) {
            lines.addAll(breakClausePoetically(clause))
        }

        val cleaned = lines.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleaned.isEmpty()) return listOf(collapsed)

        return cleaned.mapIndexed { idx, line ->
            val wordCount = line.split(' ').count { it.isNotBlank() }
            if (idx == 0 || wordCount == 1 || startsWithPivot(line)) {
                capitalizeLeadingLetter(line)
            } else {
                line
            }
        }
    }

    private fun splitIntoClauses(text: String): List<String> {
        val rawSegments = text
            .split(Regex("(?:,|;|\\s+[—–-]\\s+|:\\s+|(?<=[.!?])\\s+)"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val refined = mutableListOf<String>()
        for (seg in rawSegments) {
            val words = seg.split(' ').filter { it.isNotBlank() }
            if (words.size >= 4) {
                val pivotIdx = words.indexOfFirstIndexed { i, w ->
                    i in 2 until (words.size - 1) && w.lowercase().trimEnd(',', '.', ';', '!', '?') in PIVOT_WORDS
                }
                if (pivotIdx != -1) {
                    refined.add(words.subList(0, pivotIdx).joinToString(" "))
                    refined.add(words.subList(pivotIdx, words.size).joinToString(" "))
                } else {
                    refined.add(seg)
                }
            } else {
                refined.add(seg)
            }
        }
        return refined
    }

    private fun breakClausePoetically(clause: String): List<String> {
        val words = clause.split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()
        if (words.size <= 2) {
            return if (clause.length <= 16) listOf(clause) else words
        }

        if (words.size in 3..5) {
            val prefix = words.dropLast(1).joinToString(" ")
            val lastWord = words.last()
            val cleanLast = lastWord.lowercase().trim('.', '!', '?', ',', ';', ':', '"', '\'')
            val prefixEndsWeak = words[words.size - 2].lowercase() in WEAK_LINE_ENDERS
            if (prefix.length <= 16 &&
                cleanLast.length >= 4 &&
                cleanLast !in WEAK_EMPHASIS_WORDS &&
                !prefixEndsWeak
            ) {
                return listOf(prefix, lastWord)
            }
        }

        if (clause.length <= 15 && words.size <= 3) {
            return listOf(clause)
        }

        val out = mutableListOf<String>()
        var current = mutableListOf<String>()
        var currentLen = 0
        val targetChars = if (clause.length > 52) 20 else 16

        for (i in words.indices) {
            val word = words[i]
            val projected = if (current.isEmpty()) word.length else currentLen + 1 + word.length
            val remaining = words.size - i

            val shouldBreakBefore = current.isNotEmpty() && (
                (projected > targetChars && current.size >= 2) ||
                    (current.size >= 3 && projected > 13 && remaining >= 2)
                )

            if (shouldBreakBefore) {
                if (current.size >= 2 && current.last().lowercase() in WEAK_LINE_ENDERS) {
                    val carried = current.removeAt(current.lastIndex)
                    out.add(current.joinToString(" "))
                    current = mutableListOf(carried, word)
                    currentLen = carried.length + 1 + word.length
                } else {
                    out.add(current.joinToString(" "))
                    current = mutableListOf(word)
                    currentLen = word.length
                }
            } else {
                current.add(word)
                currentLen = projected
            }
        }
        if (current.isNotEmpty()) {
            out.add(current.joinToString(" "))
        }
        return out
    }

    private fun startsWithPivot(line: String): Boolean {
        val first = line.substringBefore(' ').lowercase().trim('.', ',', '!', '?')
        return first in PIVOT_WORDS
    }

    private fun capitalizeLeadingLetter(line: String): String {
        val idx = line.indexOfFirst { it.isLetter() }
        if (idx < 0) return line
        val ch = line[idx]
        if (ch.isUpperCase()) return line
        return line.substring(0, idx) + ch.uppercaseChar() + line.substring(idx + 1)
    }

    private inline fun <T> List<T>.indexOfFirstIndexed(predicate: (Int, T) -> Boolean): Int {
        for (i in indices) {
            if (predicate(i, this[i])) return i
        }
        return -1
    }

    /**
     * Renders quote lines + optional author + optional backdrop card onto a high-DPI ARGB_8888 Bitmap.
     */
    fun renderQuoteBitmap(
        context: Context? = null,
        quoteText: String,
        speaker: String = "",
        style: QuoteWidgetStyle,
        widthPx: Int,
        heightPx: Int,
        density: Float
    ): Bitmap {
        val safeW = widthPx.coerceIn(220, 1440)
        val safeH = heightPx.coerceIn(130, 1440)
        val bitmap = Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // Draw customizable card background if not transparent
        drawBackdrop(canvas, style, safeW, safeH, density)

        val baseLines = formatPoeticLines(quoteText)
        val lines = if (style.uppercase) {
            baseLines.map { it.uppercase(Locale.getDefault()) }
        } else {
            baseLines
        }

        val hasBackdrop = style.backgroundStyle != QuoteBackgroundStyle.TRANSPARENT
        val padX = max(if (hasBackdrop) 20f * density else 14f * density, safeW * if (hasBackdrop) 0.085f else 0.065f)
        val padY = max(if (hasBackdrop) 16f * density else 12f * density, safeH * if (hasBackdrop) 0.10f else 0.08f)
        val availW = (safeW - padX * 2f).coerceAtLeast(80f)
        val cleanSpeaker = if (style.showSpeaker && speaker.isNotBlank()) "— ${speaker.trim()}" else ""
        val speakerReserveH = if (cleanSpeaker.isNotEmpty()) 22f * density else 0f
        val availH = (safeH - padY * 2f - speakerReserveH).coerceAtLeast(56f)

        val isEmphasisLine = BooleanArray(lines.size) { i ->
            lines.size >= 2 &&
                lines[i].trim().split(' ').count { it.isNotBlank() } == 1 &&
                lines[i].length in 3..14
        }

        val baseTypeface = resolveTypeface(context, style.font)
        val scaleForArea = ((min(safeW, safeH) / density) / 145f).coerceIn(0.85f, 1.45f)
        val userScale = style.textScale.coerceIn(0.60f, 1.80f)
        var textSizePx = (style.textSize.baseSp * style.font.sizeBoost * userScale * scaleForArea * density)
            .coerceAtMost(availH * 0.46f)
        val minTextSizePx = (style.textSize.minSp * min(userScale, 1.0f) * density).coerceAtLeast(10f * density)

        val measurePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val baseStrokeFactor = when (style.outline) {
            QuoteOutlineStyle.NONE -> 0f
            QuoteOutlineStyle.BOLD_INK -> 0.175f
            else -> 0.125f
        }
        val strokeFactor = if (style.outline == QuoteOutlineStyle.NONE) 0f else {
            (baseStrokeFactor * style.outlineWidthScale.coerceIn(0.60f, 1.80f)).coerceIn(0.06f, 0.28f)
        }

        var lineMetrics = emptyList<LineDrawSpec>()
        var totalBlockHeight = 0f

        repeat(24) {
            val specs = buildLineSpecs(
                lines = lines,
                isEmphasisLine = isEmphasisLine,
                baseTextSizePx = textSizePx,
                baseTypeface = baseTypeface,
                style = style,
                paint = measurePaint
            )
            val strokePad = textSizePx * strokeFactor * 2.2f
            val staggerReserve = if (style.layout == QuoteLayoutStyle.STAGGERED && lines.size >= 2) {
                availW * 0.14f
            } else {
                0f
            }
            val maxLineW = (specs.maxOfOrNull { it.width } ?: 0f) + strokePad
            val blockH = specs.sumOf { it.lineHeight.toDouble() }.toFloat() + strokePad

            lineMetrics = specs
            totalBlockHeight = blockH

            val fitsWidth = maxLineW <= (availW - staggerReserve) || (maxLineW <= availW && textSizePx <= minTextSizePx * 1.15f)
            val fitsHeight = blockH <= availH
            if (fitsWidth && fitsHeight) return@repeat
            if (textSizePx <= minTextSizePx) return@repeat
            textSizePx = (textSizePx * 0.91f).coerceAtLeast(minTextSizePx)
        }

        val combinedH = totalBlockHeight + speakerReserveH
        val startY = ((safeH - combinedH) / 2f).coerceAtLeast(padY * 0.65f)

        val staggerRatios = floatArrayOf(0.06f, 0.52f, 0.10f, 0.24f, 0.44f, 0.14f)
        val positioned = mutableListOf<PositionedLine>()
        var cursorY = startY

        for (i in lineMetrics.indices) {
            val spec = lineMetrics[i]
            val slack = (availW - spec.width).coerceAtLeast(0f)
            val x = when (style.layout) {
                QuoteLayoutStyle.CENTERED -> padX + slack * 0.5f
                QuoteLayoutStyle.LEFT_EDITORIAL -> padX + if (spec.isEmphasis) min(slack * 0.06f, 10f * density) else 0f
                QuoteLayoutStyle.STAGGERED -> {
                    val baseRatio = staggerRatios[i % staggerRatios.size]
                    val ratio = when {
                        spec.isEmphasis && i == 1 -> 0.52f
                        spec.isEmphasis && i == lineMetrics.lastIndex -> 0.14f
                        spec.isEmphasis -> 0.42f
                        else -> baseRatio
                    }
                    padX + slack * ratio
                }
            }
            val baselineY = cursorY + spec.ascent
            positioned.add(PositionedLine(spec = spec, x = x, baselineY = baselineY))
            cursorY += spec.lineHeight
        }

        val blockLeft = positioned.minOfOrNull { it.x } ?: padX
        val blockRight = positioned.maxOfOrNull { it.x + it.spec.width } ?: (safeW - padX)
        val blockTop = startY
        val blockBottom = cursorY.coerceAtLeast(blockTop + 10f)

        val outlineColor = when (style.outline) {
            QuoteOutlineStyle.DARK -> Color.parseColor("#EE0B0E17")
            QuoteOutlineStyle.BOLD_INK -> Color.parseColor("#FA070910")
            QuoteOutlineStyle.TINTED -> when {
                style.useSolidColor -> darkenForOutline(style.solidColor)
                style.useCustomBlend -> darkenForOutline(style.customEndColor)
                else -> style.palette.darkOutline
            }
            QuoteOutlineStyle.LIGHT -> Color.parseColor("#F4FFFFFF")
            QuoteOutlineStyle.NONE -> Color.TRANSPARENT
        }
        val shadowColor = when (style.outline) {
            QuoteOutlineStyle.LIGHT -> Color.parseColor("#AA0F172A")
            QuoteOutlineStyle.BOLD_INK -> Color.parseColor("#D9000000")
            else -> Color.parseColor("#B5000000")
        }

        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            strokeMiter = 4f
            color = outlineColor
            isSubpixelText = true
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.FILL
            isSubpixelText = true
            if (style.useSolidColor) {
                color = style.solidColor
                shader = null
            } else {
                val gradientColors = if (style.useCustomBlend) {
                    intArrayOf(
                        style.customStartColor,
                        blendMidColor(style.customStartColor, style.customEndColor),
                        style.customEndColor
                    )
                } else {
                    style.palette.colors
                }
                shader = LinearGradient(
                    blockLeft,
                    blockTop,
                    blockRight.coerceAtLeast(blockLeft + 40f),
                    blockBottom,
                    gradientColors,
                    null,
                    Shader.TileMode.CLAMP
                )
            }
        }

        for (line in positioned) {
            val skew = if (line.spec.italicSkew) -0.22f else 0f
            if (style.outline != QuoteOutlineStyle.NONE) {
                val strokeW = (line.spec.textSize * strokeFactor).coerceAtLeast(2.0f * density)
                strokePaint.typeface = line.spec.typeface
                strokePaint.textSize = line.spec.textSize
                strokePaint.letterSpacing = line.spec.letterSpacing
                strokePaint.isFakeBoldText = line.spec.fakeBold
                strokePaint.textSkewX = skew
                strokePaint.strokeWidth = strokeW
                if (style.dropShadow) {
                    strokePaint.setShadowLayer(strokeW * 1.15f, 0f, strokeW * 0.38f, shadowColor)
                } else {
                    strokePaint.clearShadowLayer()
                }
                canvas.drawText(line.spec.text, line.x, line.baselineY, strokePaint)
            }

            fillPaint.typeface = line.spec.typeface
            fillPaint.textSize = line.spec.textSize
            fillPaint.letterSpacing = line.spec.letterSpacing
            fillPaint.isFakeBoldText = line.spec.fakeBold
            fillPaint.textSkewX = skew
            if (style.outline == QuoteOutlineStyle.NONE && style.dropShadow) {
                fillPaint.setShadowLayer(4f * density, 0f, 1.8f * density, shadowColor)
            } else {
                fillPaint.clearShadowLayer()
            }
            canvas.drawText(line.spec.text, line.x, line.baselineY, fillPaint)
        }

        // Optional author attribution line
        if (cleanSpeaker.isNotEmpty()) {
            val authorSize = (textSizePx * 0.44f).coerceIn(10.5f * density, 16f * density)
            val authorFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.style = Paint.Style.FILL
                typeface = baseTypeface
                textSize = authorSize
                letterSpacing = 0.05f
                textSkewX = if (style.italicize) -0.18f else 0f
                color = if (style.useSolidColor) {
                    Color.argb(220, Color.red(style.solidColor), Color.green(style.solidColor), Color.blue(style.solidColor))
                } else {
                    val topCol = if (style.useCustomBlend) style.customStartColor else style.palette.colors.first()
                    Color.argb(225, Color.red(topCol), Color.green(topCol), Color.blue(topCol))
                }
                if (style.dropShadow) {
                    setShadowLayer(3f * density, 0f, 1.2f * density, Color.argb(185, 0, 0, 0))
                }
            }
            val authorW = authorFill.measureText(cleanSpeaker)
            val authorX = when (style.layout) {
                QuoteLayoutStyle.CENTERED -> padX + ((availW - authorW).coerceAtLeast(0f) * 0.5f)
                QuoteLayoutStyle.LEFT_EDITORIAL -> padX
                QuoteLayoutStyle.STAGGERED -> (safeW - padX - authorW).coerceAtLeast(padX)
            }
            val authorY = (cursorY + authorSize * 0.85f).coerceAtMost(safeH - padY * 0.45f)
            if (style.outline != QuoteOutlineStyle.NONE) {
                val authorStroke = Paint(authorFill).apply {
                    this.style = Paint.Style.STROKE
                    color = outlineColor
                    strokeWidth = (authorSize * 0.14f).coerceAtLeast(1.5f * density)
                    strokeJoin = Paint.Join.ROUND
                }
                canvas.drawText(cleanSpeaker, authorX, authorY, authorStroke)
            }
            canvas.drawText(cleanSpeaker, authorX, authorY, authorFill)
        }

        return bitmap
    }

    private fun drawBackdrop(
        canvas: Canvas,
        style: QuoteWidgetStyle,
        safeW: Int,
        safeH: Int,
        density: Float
    ) {
        if (style.backgroundStyle == QuoteBackgroundStyle.TRANSPARENT) return
        val inset = 4f * density
        val rect = RectF(inset, inset, safeW - inset, safeH - inset)
        val corner = 22f * density
        val alphaInt = (style.backgroundOpacity.coerceIn(0.15f, 0.92f) * 255f).roundToInt()

        when (style.backgroundStyle) {
            QuoteBackgroundStyle.FROSTED_DARK -> {
                val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(alphaInt, 14, 18, 30)
                    this.style = Paint.Style.FILL
                }
                val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(72, 255, 255, 255)
                    this.style = Paint.Style.STROKE
                    strokeWidth = 1.2f * density
                }
                canvas.drawRoundRect(rect, corner, corner, fill)
                canvas.drawRoundRect(rect, corner, corner, border)
            }
            QuoteBackgroundStyle.FROSTED_LIGHT -> {
                val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(alphaInt, 250, 250, 255)
                    this.style = Paint.Style.FILL
                }
                val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(95, 255, 255, 255)
                    this.style = Paint.Style.STROKE
                    strokeWidth = 1.2f * density
                }
                canvas.drawRoundRect(rect, corner, corner, fill)
                canvas.drawRoundRect(rect, corner, corner, border)
            }
            QuoteBackgroundStyle.TINTED_CARD -> {
                val baseTint = if (style.useSolidColor) style.solidColor
                else if (style.useCustomBlend) style.customEndColor
                else style.palette.colors.last()
                val r = (Color.red(baseTint) * 0.28f).roundToInt().coerceIn(0, 255)
                val g = (Color.green(baseTint) * 0.28f).roundToInt().coerceIn(0, 255)
                val b = (Color.blue(baseTint) * 0.28f).roundToInt().coerceIn(0, 255)
                val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(alphaInt, r, g, b)
                    this.style = Paint.Style.FILL
                }
                val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(120, Color.red(baseTint), Color.green(baseTint), Color.blue(baseTint))
                    this.style = Paint.Style.STROKE
                    strokeWidth = 1.4f * density
                }
                canvas.drawRoundRect(rect, corner, corner, fill)
                canvas.drawRoundRect(rect, corner, corner, border)
            }
            QuoteBackgroundStyle.HAIRLINE_FRAME -> {
                val borderCol = if (style.useSolidColor) style.solidColor else style.palette.colors.first()
                val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(alphaInt.coerceAtLeast(110), Color.red(borderCol), Color.green(borderCol), Color.blue(borderCol))
                    this.style = Paint.Style.STROKE
                    strokeWidth = 1.8f * density
                }
                canvas.drawRoundRect(rect, corner, corner, border)
            }
            QuoteBackgroundStyle.TRANSPARENT -> Unit
        }
    }

    private fun blendMidColor(c1: Int, c2: Int): Int {
        val r = (Color.red(c1) + Color.red(c2)) / 2
        val g = (Color.green(c1) + Color.green(c2)) / 2
        val b = (Color.blue(c1) + Color.blue(c2)) / 2
        return Color.argb(255, r, g, b)
    }

    private fun darkenForOutline(color: Int): Int {
        val r = (Color.red(color) * 0.24f).roundToInt().coerceIn(0, 255)
        val g = (Color.green(color) * 0.24f).roundToInt().coerceIn(0, 255)
        val b = (Color.blue(color) * 0.24f).roundToInt().coerceIn(0, 255)
        return Color.argb(238, r, g, b)
    }

    private fun buildLineSpecs(
        lines: List<String>,
        isEmphasisLine: BooleanArray,
        baseTextSizePx: Float,
        baseTypeface: Typeface,
        style: QuoteWidgetStyle,
        paint: Paint
    ): List<LineDrawSpec> {
        val result = ArrayList<LineDrawSpec>(lines.size)
        val baseSpacing = if (lines.size <= 4) 1.30f else 1.22f
        val lineSpacingMultiplier = (baseSpacing * style.lineSpacingScale.coerceIn(0.85f, 1.45f)).coerceIn(1.02f, 1.90f)

        for (i in lines.indices) {
            val emphasis = isEmphasisLine[i]
            val size = if (emphasis) baseTextSizePx * 1.15f else baseTextSizePx
            val fakeBold = style.font.fakeBold || emphasis
            val italicSkew = style.italicize || (emphasis && style.font == QuoteFontStyle.PLAYFAIR_SERIF)
            val letterSpacing = style.font.defaultLetterSpacing +
                style.letterSpacingExtra.coerceIn(0f, 0.16f) +
                (if (emphasis) 0.02f else 0f)

            paint.typeface = baseTypeface
            paint.textSize = size
            paint.letterSpacing = letterSpacing
            paint.isFakeBoldText = fakeBold
            paint.textSkewX = if (italicSkew) -0.22f else 0f
            val fm = paint.fontMetrics
            val width = paint.measureText(lines[i])
            val ascent = -fm.ascent
            val lineHeight = (fm.descent - fm.ascent) * lineSpacingMultiplier

            result.add(
                LineDrawSpec(
                    text = lines[i],
                    textSize = size,
                    typeface = baseTypeface,
                    letterSpacing = letterSpacing,
                    fakeBold = fakeBold,
                    italicSkew = italicSkew,
                    width = width,
                    ascent = ascent,
                    lineHeight = lineHeight,
                    isEmphasis = emphasis
                )
            )
        }
        return result
    }

    private data class LineDrawSpec(
        val text: String,
        val textSize: Float,
        val typeface: Typeface,
        val letterSpacing: Float,
        val fakeBold: Boolean,
        val italicSkew: Boolean,
        val width: Float,
        val ascent: Float,
        val lineHeight: Float,
        val isEmphasis: Boolean
    )

    private data class PositionedLine(
        val spec: LineDrawSpec,
        val x: Float,
        val baselineY: Float
    )
}

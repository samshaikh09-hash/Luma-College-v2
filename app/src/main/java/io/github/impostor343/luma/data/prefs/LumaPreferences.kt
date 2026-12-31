package io.github.impostor343.luma.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.impostor343.luma.data.model.AccentPreset
import io.github.impostor343.luma.data.model.ColorMixPreset
import io.github.impostor343.luma.data.model.EventCategory
import io.github.impostor343.luma.data.model.FontScalePreset
import io.github.impostor343.luma.data.model.FontStylePreset
import io.github.impostor343.luma.data.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.lumaDataStore: DataStore<Preferences> by preferencesDataStore(name = "luma_prefs")

data class UserSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val accentPreset: AccentPreset = AccentPreset.EUCALYPTUS,
    val fontScalePreset: FontScalePreset = FontScalePreset.MEDIUM,
    val fontScaleMultiplier: Float = 1.0f,
    val autoFontScaling: Boolean = true,
    val fontStylePreset: FontStylePreset = FontStylePreset.LUMA,
    val colorMixPreset: ColorMixPreset = ColorMixPreset.NONE,
    val reducedMotionOverride: Boolean = false,
    val customCategoryColors: Map<String, String> = emptyMap(),
    // Notifications & Quiet Hours
    val notificationSoundEnabled: Boolean = true,
    val notificationVibrateEnabled: Boolean = true,
    val quietHoursEnabled: Boolean = false,
    val quietStartHour: Int = 23,
    val quietEndHour: Int = 7,
    // Calendar & Time display
    val use24HourTime: Boolean = false,
    val weekStartsMonday: Boolean = false,
    val dayTimelineStartHour: Int = 6,
    val dayTimelineEndHour: Int = 23,
    // College Module
    val showCollegeTab: Boolean = true,
    val collegeCustomLabel: String = "College",
    // Calendar Widget (kept for SettingsWidgetsScreen compatibility)
    val widgetCalendarShowEvents: Boolean = true,
    val widgetCalendarHideCompleted: Boolean = false,
    val widgetCalendarMaxChips: Int = 2,
    // Agenda Widget (College-only)
    val widgetAgendaDefaultSection: String = "COLLEGE",
    val widgetAgendaShowAttendanceBanner: Boolean = true,
    val widgetAgendaShowLectures: Boolean = true,
    val widgetAgendaShowCollegeEvents: Boolean = true,
    val widgetAgendaShowPersonalEvents: Boolean = false,
    val widgetAgendaShowCompleted: Boolean = true,
    val widgetAgendaHorizonDays: Int = 7,
    val widgetAgendaMaxItems: Int = 30,
    val customRevision: Int = 0
)

class LumaPreferences(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true }
    private val widgetPrefs = context.getSharedPreferences(WIDGET_PREFS_NAME, Context.MODE_PRIVATE)

    val settingsFlow: Flow<UserSettings> = context.lumaDataStore.data.map { p ->
        val colorsMap: Map<String, String> = runCatching {
            val raw = p[KEY_CATEGORY_COLORS]
            if (raw.isNullOrBlank()) emptyMap() else json.decodeFromString<Map<String, String>>(raw)
        }.getOrDefault(emptyMap())

        val resolvedFontPreset = FontScalePreset.entries.firstOrNull { it.name == p[KEY_FONT_SCALE] }
            ?: FontScalePreset.MEDIUM
        val resolvedFontMultiplier = (p[KEY_FONT_SCALE_MULTIPLIER] ?: resolvedFontPreset.scale).coerceIn(0.75f, 1.50f)

        UserSettings(
            themeMode = ThemeMode.entries.firstOrNull { it.name == p[KEY_THEME_MODE] } ?: ThemeMode.SYSTEM,
            accentPreset = AccentPreset.fromNameOrDefault(p[KEY_ACCENT]),
            fontScalePreset = resolvedFontPreset,
            fontScaleMultiplier = resolvedFontMultiplier,
            autoFontScaling = p[KEY_AUTO_FONT_SCALING] ?: true,
            fontStylePreset = FontStylePreset.entries.firstOrNull { it.name == p[KEY_FONT_STYLE] }
                ?: FontStylePreset.LUMA,
            colorMixPreset = ColorMixPreset.entries.firstOrNull { it.name == p[KEY_COLOR_MIX] }
                ?: ColorMixPreset.NONE,
            reducedMotionOverride = p[KEY_REDUCED_MOTION] ?: false,
            customCategoryColors = colorsMap,
            notificationSoundEnabled = p[KEY_NOTIF_SOUND] ?: true,
            notificationVibrateEnabled = p[KEY_NOTIF_VIBRATE] ?: true,
            quietHoursEnabled = p[KEY_QUIET_ENABLED] ?: false,
            quietStartHour = p[KEY_QUIET_START] ?: 23,
            quietEndHour = p[KEY_QUIET_END] ?: 7,
            use24HourTime = p[KEY_USE_24H] ?: false,
            weekStartsMonday = p[KEY_WEEK_STARTS_MON] ?: false,
            dayTimelineStartHour = (p[KEY_TIMELINE_START] ?: 6).coerceIn(0, 12),
            dayTimelineEndHour = (p[KEY_TIMELINE_END] ?: 23).coerceIn(16, 24),
            showCollegeTab = p[KEY_SHOW_COLLEGE_TAB] ?: true,
            collegeCustomLabel = p[KEY_COLLEGE_LABEL]?.takeIf { it.isNotBlank() } ?: "College",
            widgetCalendarShowEvents = p[KEY_WIDGET_CAL_EVENTS] ?: true,
            widgetCalendarHideCompleted = p[KEY_WIDGET_CAL_HIDE_DONE] ?: false,
            widgetCalendarMaxChips = (p[KEY_WIDGET_CAL_MAX_CHIPS] ?: 2).coerceIn(1, 2),
            widgetAgendaDefaultSection = p[KEY_WIDGET_AGENDA_SECTION] ?: "COLLEGE",
            widgetAgendaShowAttendanceBanner = p[KEY_WIDGET_AGENDA_ATT_BANNER] ?: true,
            widgetAgendaShowLectures = p[KEY_WIDGET_AGENDA_LECTURES] ?: true,
            widgetAgendaShowCollegeEvents = p[KEY_WIDGET_AGENDA_COLLEGE_EVENTS] ?: true,
            widgetAgendaShowPersonalEvents = false,
            widgetAgendaShowCompleted = p[KEY_WIDGET_AGENDA_SHOW_DONE] ?: true,
            widgetAgendaHorizonDays = (p[KEY_WIDGET_AGENDA_HORIZON] ?: 7).coerceIn(1, 90),
            widgetAgendaMaxItems = (p[KEY_WIDGET_AGENDA_MAX_ITEMS] ?: 30).coerceIn(3, 120),
            customRevision = p[KEY_CUSTOM_REV] ?: 0
        )
    }

    suspend fun bumpCustomRevision() {
        context.lumaDataStore.edit { it[KEY_CUSTOM_REV] = (it[KEY_CUSTOM_REV] ?: 0) + 1 }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.lumaDataStore.edit { it[KEY_THEME_MODE] = mode.name }
        widgetPrefs.edit().putString("theme_mode", mode.name).apply()
    }

    suspend fun setAccentPreset(preset: AccentPreset) {
        context.lumaDataStore.edit { it[KEY_ACCENT] = preset.name }
        widgetPrefs.edit().putString("accent_preset", preset.name).apply()
    }

    suspend fun setFontScalePreset(preset: FontScalePreset) {
        context.lumaDataStore.edit {
            it[KEY_FONT_SCALE] = preset.name
            it[KEY_FONT_SCALE_MULTIPLIER] = preset.scale
        }
    }

    suspend fun setFontScaleMultiplier(multiplier: Float) {
        val clamped = multiplier.coerceIn(0.75f, 1.50f)
        val nearest = FontScalePreset.entries.minByOrNull { kotlin.math.abs(it.scale - clamped) }
            ?: FontScalePreset.MEDIUM
        context.lumaDataStore.edit {
            it[KEY_FONT_SCALE_MULTIPLIER] = clamped
            it[KEY_FONT_SCALE] = nearest.name
        }
    }

    suspend fun setAutoFontScaling(enabled: Boolean) {
        context.lumaDataStore.edit { it[KEY_AUTO_FONT_SCALING] = enabled }
    }

    suspend fun setFontStylePreset(preset: FontStylePreset) {
        context.lumaDataStore.edit { it[KEY_FONT_STYLE] = preset.name }
    }

    suspend fun setColorMixPreset(preset: ColorMixPreset) {
        context.lumaDataStore.edit { it[KEY_COLOR_MIX] = preset.name }
        widgetPrefs.edit().putString("color_mix_preset", preset.name).apply()
    }

    suspend fun setReducedMotionOverride(enabled: Boolean) {
        context.lumaDataStore.edit { it[KEY_REDUCED_MOTION] = enabled }
    }

    suspend fun updateCalendarTimeSettings(
        use24HourTime: Boolean? = null,
        weekStartsMonday: Boolean? = null,
        dayTimelineStartHour: Int? = null,
        dayTimelineEndHour: Int? = null
    ) {
        context.lumaDataStore.edit { prefs ->
            use24HourTime?.let {
                prefs[KEY_USE_24H] = it
                widgetPrefs.edit().putBoolean("use_24h_time", it).apply()
            }
            weekStartsMonday?.let {
                prefs[KEY_WEEK_STARTS_MON] = it
                widgetPrefs.edit().putBoolean("week_starts_monday", it).apply()
            }
            dayTimelineStartHour?.let {
                prefs[KEY_TIMELINE_START] = it.coerceIn(0, 12)
            }
            dayTimelineEndHour?.let {
                prefs[KEY_TIMELINE_END] = it.coerceIn(16, 24)
            }
        }
    }

    suspend fun updateWidgetSettings(
        calendarShowEvents: Boolean? = null,
        calendarHideCompleted: Boolean? = null,
        calendarMaxChips: Int? = null,
        agendaDefaultSection: String? = null,
        agendaShowAttendanceBanner: Boolean? = null,
        agendaShowLectures: Boolean? = null,
        agendaShowCollegeEvents: Boolean? = null,
        agendaShowCompleted: Boolean? = null,
        agendaHorizonDays: Int? = null,
        agendaMaxItems: Int? = null
    ) {
        val editor = widgetPrefs.edit()
        context.lumaDataStore.edit { prefs ->
            calendarShowEvents?.let {
                prefs[KEY_WIDGET_CAL_EVENTS] = it
                editor.putBoolean("cal_widget_show_events", it)
            }
            calendarHideCompleted?.let {
                prefs[KEY_WIDGET_CAL_HIDE_DONE] = it
                editor.putBoolean("cal_widget_hide_completed", it)
            }
            calendarMaxChips?.let {
                val clamped = it.coerceIn(1, 2)
                prefs[KEY_WIDGET_CAL_MAX_CHIPS] = clamped
                editor.putInt("cal_widget_max_chips", clamped)
            }
            agendaDefaultSection?.let {
                prefs[KEY_WIDGET_AGENDA_SECTION] = it
                editor.putString("agenda_widget_active_section", it)
            }
            agendaShowAttendanceBanner?.let {
                prefs[KEY_WIDGET_AGENDA_ATT_BANNER] = it
                editor.putBoolean("agenda_show_att_banner", it)
            }
            agendaShowLectures?.let {
                prefs[KEY_WIDGET_AGENDA_LECTURES] = it
                editor.putBoolean("agenda_show_lectures", it)
            }
            agendaShowCollegeEvents?.let {
                prefs[KEY_WIDGET_AGENDA_COLLEGE_EVENTS] = it
                editor.putBoolean("agenda_show_college_events", it)
            }
            agendaShowCompleted?.let {
                prefs[KEY_WIDGET_AGENDA_SHOW_DONE] = it
                editor.putBoolean("agenda_show_completed", it)
            }
            agendaHorizonDays?.let {
                val clamped = it.coerceIn(1, 90)
                prefs[KEY_WIDGET_AGENDA_HORIZON] = clamped
                editor.putInt("agenda_horizon_days", clamped)
            }
            agendaMaxItems?.let {
                val clamped = it.coerceIn(3, 120)
                prefs[KEY_WIDGET_AGENDA_MAX_ITEMS] = clamped
                editor.putInt("agenda_max_items", clamped)
            }
        }
        editor.apply()
    }

    suspend fun setCategoryColor(category: EventCategory, hex: String) {
        context.lumaDataStore.edit { prefs ->
            val current = runCatching {
                val raw = prefs[KEY_CATEGORY_COLORS]
                if (raw.isNullOrBlank()) mutableMapOf()
                else json.decodeFromString<Map<String, String>>(raw).toMutableMap()
            }.getOrDefault(mutableMapOf())
            current[category.name] = hex
            val encoded = json.encodeToString(current)
            prefs[KEY_CATEGORY_COLORS] = encoded
            widgetPrefs.edit().putString("category_colors_json", encoded).apply()
        }
    }

    suspend fun resetCategoryColors() {
        context.lumaDataStore.edit { it.remove(KEY_CATEGORY_COLORS) }
        widgetPrefs.edit().remove("category_colors_json").apply()
    }

    suspend fun updateNotificationSettings(
        flashEnabled: Boolean? = null,
        respectScreenOff: Boolean? = null,
        soundEnabled: Boolean? = null,
        vibrateEnabled: Boolean? = null,
        quietEnabled: Boolean? = null,
        quietStartHour: Int? = null,
        quietEndHour: Int? = null
    ) {
        context.lumaDataStore.edit { prefs ->
            soundEnabled?.let {
                prefs[KEY_NOTIF_SOUND] = it
                widgetPrefs.edit().putBoolean("notif_sound", it).apply()
            }
            vibrateEnabled?.let {
                prefs[KEY_NOTIF_VIBRATE] = it
                widgetPrefs.edit().putBoolean("notif_vibrate", it).apply()
            }
            quietEnabled?.let {
                prefs[KEY_QUIET_ENABLED] = it
                widgetPrefs.edit().putBoolean("quiet_enabled", it).apply()
            }
            quietStartHour?.let {
                prefs[KEY_QUIET_START] = it
                widgetPrefs.edit().putInt("quiet_start", it).apply()
            }
            quietEndHour?.let {
                prefs[KEY_QUIET_END] = it
                widgetPrefs.edit().putInt("quiet_end", it).apply()
            }
        }
    }

    fun getWidgetPrefBoolean(key: String, default: Boolean): Boolean =
        widgetPrefs.getBoolean(key, default)

    fun getWidgetPrefString(key: String, default: String): String =
        widgetPrefs.getString(key, default) ?: default

    fun getWidgetPrefInt(key: String, default: Int): Int =
        widgetPrefs.getInt(key, default)

    fun setWidgetPrefBoolean(key: String, value: Boolean) {
        widgetPrefs.edit().putBoolean(key, value).apply()
    }

    fun setWidgetPrefString(key: String, value: String) {
        widgetPrefs.edit().putString(key, value).apply()
    }

    fun setWidgetPrefInt(key: String, value: Int) {
        widgetPrefs.edit().putInt(key, value).apply()
    }

    fun getCustomCategoryColorsSync(): Map<String, String> = runCatching {
        val raw = widgetPrefs.getString("category_colors_json", null)
        if (raw.isNullOrBlank()) emptyMap() else json.decodeFromString<Map<String, String>>(raw)
    }.getOrDefault(emptyMap())

    companion object {
        const val WIDGET_PREFS_NAME = "luma_widget_sync_prefs"
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_ACCENT = stringPreferencesKey("accent_preset")
        private val KEY_FONT_SCALE = stringPreferencesKey("font_scale")
        private val KEY_FONT_SCALE_MULTIPLIER = floatPreferencesKey("font_scale_multiplier")
        private val KEY_AUTO_FONT_SCALING = booleanPreferencesKey("auto_font_scaling")
        private val KEY_FONT_STYLE = stringPreferencesKey("font_style")
        private val KEY_COLOR_MIX = stringPreferencesKey("color_mix")
        private val KEY_REDUCED_MOTION = booleanPreferencesKey("reduced_motion_override")
        private val KEY_CATEGORY_COLORS = stringPreferencesKey("category_colors_json")
        private val KEY_NOTIF_SOUND = booleanPreferencesKey("notif_sound")
        private val KEY_NOTIF_VIBRATE = booleanPreferencesKey("notif_vibrate")
        private val KEY_QUIET_ENABLED = booleanPreferencesKey("quiet_enabled")
        private val KEY_QUIET_START = intPreferencesKey("quiet_start")
        private val KEY_QUIET_END = intPreferencesKey("quiet_end")
        private val KEY_USE_24H = booleanPreferencesKey("use_24h_time")
        private val KEY_WEEK_STARTS_MON = booleanPreferencesKey("week_starts_monday")
        private val KEY_TIMELINE_START = intPreferencesKey("timeline_start_hour")
        private val KEY_TIMELINE_END = intPreferencesKey("timeline_end_hour")
        private val KEY_SHOW_COLLEGE_TAB = booleanPreferencesKey("show_college_tab")
        private val KEY_COLLEGE_LABEL = stringPreferencesKey("college_custom_label")
        private val KEY_WIDGET_CAL_EVENTS = booleanPreferencesKey("widget_cal_show_events")
        private val KEY_WIDGET_CAL_HIDE_DONE = booleanPreferencesKey("widget_cal_hide_done")
        private val KEY_WIDGET_CAL_MAX_CHIPS = intPreferencesKey("widget_cal_max_chips")
        private val KEY_WIDGET_AGENDA_SECTION = stringPreferencesKey("widget_agenda_section")
        private val KEY_WIDGET_AGENDA_ATT_BANNER = booleanPreferencesKey("widget_agenda_att_banner")
        private val KEY_WIDGET_AGENDA_LECTURES = booleanPreferencesKey("widget_agenda_lectures")
        private val KEY_WIDGET_AGENDA_COLLEGE_EVENTS = booleanPreferencesKey("widget_agenda_college_events")
        private val KEY_WIDGET_AGENDA_SHOW_DONE = booleanPreferencesKey("widget_agenda_show_done")
        private val KEY_WIDGET_AGENDA_HORIZON = intPreferencesKey("widget_agenda_horizon")
        private val KEY_WIDGET_AGENDA_MAX_ITEMS = intPreferencesKey("widget_agenda_max_items")
        private val KEY_CUSTOM_REV = intPreferencesKey("custom_revision")
    }
}

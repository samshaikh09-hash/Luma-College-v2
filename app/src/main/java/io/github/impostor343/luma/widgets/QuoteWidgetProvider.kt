package io.github.impostor343.luma.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.widget.RemoteViews
import io.github.impostor343.luma.MainActivity
import io.github.impostor343.luma.R
import io.github.impostor343.luma.data.db.LumaDatabase
import io.github.impostor343.luma.data.model.MascotExpression
import io.github.impostor343.luma.data.prefs.CustomStore
import io.github.impostor343.luma.data.prefs.LumaPreferences
import io.github.impostor343.luma.data.prefs.QUOTE_MOOD_AUTO
import io.github.impostor343.luma.domain.DailyQuote
import io.github.impostor343.luma.domain.DailyQuoteProvider
import io.github.impostor343.luma.domain.LumaTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Widget D: Customizable Wallpaper Quotes Widget.
 *
 * Uses enabled custom/built-in quotes + optional Mood-Based Quote filtering and renders
 * real embedded TTF fonts, card/transparent backgrounds, outlines, shadows, and author attribution
 * directly onto a crisp home-screen Bitmap.
 */
class QuoteWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = goAsync()
        updateWidgets(context, appWidgetManager, appWidgetIds) {
            pending.finish()
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        val pending = goAsync()
        updateWidgets(context, appWidgetManager, intArrayOf(appWidgetId)) {
            pending.finish()
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_SHUFFLE_QUOTE) {
            val pending = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    shuffleAndRefreshSync(context)
                } finally {
                    pending.finish()
                }
            }
        }
    }

    companion object {
        private const val TAG = "LumaQuoteWidget"
        const val ACTION_SHUFFLE_QUOTE = "io.github.impostor343.luma.WIDGET_QUOTE_SHUFFLE"
        // Keep bitmap payload safely under Android's 1MB RemoteViews Binder limit on all launchers
        private const val MAX_BITMAP_PIXELS = 210_000f

        /** Forces an immediate redraw of every pinned Quotes widget using the latest saved or overridden style. */
        fun refreshNow(context: Context, styleOverride: QuoteWidgetStyle? = null) {
            val appCtx = context.applicationContext
            val mgr = AppWidgetManager.getInstance(appCtx)
            val ids = mgr.getAppWidgetIds(ComponentName(appCtx, QuoteWidgetProvider::class.java))
            if (ids.isNotEmpty()) {
                updateWidgets(appCtx, mgr, ids, styleOverride = styleOverride)
            }
        }

        fun shuffleAndRefresh(context: Context): DailyQuote {
            val appCtx = context.applicationContext
            CustomStore.init(appCtx)
            val (currentText, _) = QuoteWidgetRenderer.loadSavedQuote(appCtx)
            val liveMood = resolveLiveMoodQuick(appCtx)
            val next = DailyQuoteProvider.randomQuoteForWidget(appCtx, avoidText = currentText, liveMoodHint = liveMood)
            val todayIso = LocalDate.now(LumaTime.zone()).toString()
            QuoteWidgetRenderer.saveCurrentQuote(appCtx, next.text, todayIso, moodKey = liveMood.orEmpty())
            refreshNow(appCtx)
            return next
        }

        private suspend fun shuffleAndRefreshSync(context: Context): DailyQuote {
            val appCtx = context.applicationContext
            CustomStore.init(appCtx)
            val (currentText, _) = QuoteWidgetRenderer.loadSavedQuote(appCtx)
            val liveMood = resolveLiveMoodSuspend(appCtx)
            val next = DailyQuoteProvider.randomQuoteForWidget(appCtx, avoidText = currentText, liveMoodHint = liveMood)
            val todayIso = LocalDate.now(LumaTime.zone()).toString()
            QuoteWidgetRenderer.saveCurrentQuote(appCtx, next.text, todayIso, moodKey = liveMood.orEmpty())
            val mgr = AppWidgetManager.getInstance(appCtx)
            val ids = mgr.getAppWidgetIds(ComponentName(appCtx, QuoteWidgetProvider::class.java))
            if (ids.isNotEmpty()) {
                drawWidgetsNow(appCtx, mgr, ids, quoteOverride = next)
            }
            return next
        }

        private fun resolveLiveMoodQuick(context: Context): String? {
            if (!CustomStore.moodBasedQuotesEnabled.value) return null
            val chosen = CustomStore.activeQuoteMood.value
            if (!chosen.equals(QUOTE_MOOD_AUTO, ignoreCase = true)) return chosen
            val mascot = runCatching { MascotMoodResolver.cachedLiveExpression(context) }.getOrNull()
            return DailyQuoteProvider.resolveAutoMood(mascot)
        }

        private suspend fun resolveLiveMoodSuspend(context: Context): String? {
            if (!CustomStore.moodBasedQuotesEnabled.value) return null
            val chosen = CustomStore.activeQuoteMood.value
            if (!chosen.equals(QUOTE_MOOD_AUTO, ignoreCase = true)) return chosen
            val mascot = runCatching { MascotMoodResolver.resolveLiveExpression(context) }
                .getOrElse { MascotMoodResolver.cachedLiveExpression(context) }
            return DailyQuoteProvider.resolveAutoMood(mascot)
        }

        fun resolveCurrentQuote(context: Context, liveMoodHint: String? = null): DailyQuote {
            val appCtx = context.applicationContext
            val today = LocalDate.now(LumaTime.zone())
            val todayIso = today.toString()
            val mood = liveMoodHint ?: resolveLiveMoodQuick(appCtx)
            val effectiveMoodKey = mood.orEmpty()
            val pool = DailyQuoteProvider.allForWidget(appCtx, liveMoodHint = mood)
            val (savedText, savedDay) = QuoteWidgetRenderer.loadSavedQuote(appCtx)
            val savedMood = QuoteWidgetRenderer.loadSavedQuoteMood(appCtx)

            if (!savedText.isNullOrBlank() && savedDay == todayIso && savedMood.equals(effectiveMoodKey, ignoreCase = true)) {
                val match = pool.firstOrNull { it.text == savedText }
                if (match != null) return match
                if (pool.isEmpty()) {
                    return DailyQuote(savedText, "", "")
                }
            }

            val picked = DailyQuoteProvider.forDateForWidget(appCtx, today, liveMoodHint = mood)
            QuoteWidgetRenderer.saveCurrentQuote(appCtx, picked.text, todayIso, moodKey = effectiveMoodKey)
            return picked
        }

        fun updateWidgets(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetIds: IntArray,
            styleOverride: QuoteWidgetStyle? = null,
            onComplete: () -> Unit = {}
        ) {
            val appCtx = context.applicationContext
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    drawWidgetsNow(appCtx, appWidgetManager, appWidgetIds, styleOverride = styleOverride)
                } finally {
                    onComplete()
                }
            }
        }

        private suspend fun drawWidgetsNow(
            appCtx: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetIds: IntArray,
            styleOverride: QuoteWidgetStyle? = null,
            quoteOverride: DailyQuote? = null
        ) {
            CustomStore.init(appCtx)
            val liveMood = resolveLiveMoodSuspend(appCtx)
            val quote = quoteOverride ?: runCatching { resolveCurrentQuote(appCtx, liveMood) }
                .getOrElse { DailyQuote("The world is cruel, yet it's also beautiful", "Luma", "") }
            val style = styleOverride ?: runCatching { QuoteWidgetRenderer.loadStyle(appCtx) }
                .getOrElse { QuoteWidgetStyle() }

            val tapPendingIntent = if (style.tapAction == QuoteWidgetStyle.TAP_HOME) {
                val launchIntent = Intent(appCtx, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    putExtra(MainActivity.EXTRA_OPEN_TAB, "home")
                }
                PendingIntent.getActivity(
                    appCtx,
                    2041,
                    launchIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            } else {
                val shuffleIntent = Intent(appCtx, QuoteWidgetProvider::class.java).apply {
                    action = ACTION_SHUFFLE_QUOTE
                }
                PendingIntent.getBroadcast(
                    appCtx,
                    2042,
                    shuffleIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            }

            val density = appCtx.resources.displayMetrics.density.coerceIn(1f, 4f)

            for (widgetId in appWidgetIds) {
                try {
                    val options = appWidgetManager.getAppWidgetOptions(widgetId)
                    val minW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
                    val maxW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0)
                    val minH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
                    val maxH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)

                    val widthDp = when {
                        maxW > 0 && minW > 0 -> ((minW + maxW) / 2).coerceAtLeast(160)
                        minW > 0 -> minW.coerceAtLeast(160)
                        maxW > 0 -> maxW.coerceAtLeast(160)
                        else -> 310
                    }
                    val heightDp = when {
                        maxH > 0 && minH > 0 -> ((minH + maxH) / 2).coerceAtLeast(96)
                        minH > 0 -> minH.coerceAtLeast(96)
                        maxH > 0 -> maxH.coerceAtLeast(96)
                        else -> 165
                    }

                    var widthPx = (widthDp * density).roundToInt().coerceIn(260, 1080)
                    var heightPx = (heightDp * density).roundToInt().coerceIn(150, 960)
                    var renderDensity = density

                    val totalPixels = widthPx.toFloat() * heightPx.toFloat()
                    if (totalPixels > MAX_BITMAP_PIXELS) {
                        val scale = sqrt(MAX_BITMAP_PIXELS / totalPixels)
                        widthPx = (widthPx * scale).roundToInt().coerceAtLeast(220)
                        heightPx = (heightPx * scale).roundToInt().coerceAtLeast(130)
                        renderDensity = (density * scale).coerceAtLeast(1f)
                    }

                    val bitmap = QuoteWidgetRenderer.renderQuoteBitmap(
                        context = appCtx,
                        quoteText = quote.text,
                        speaker = quote.speaker,
                        style = style,
                        widthPx = widthPx,
                        heightPx = heightPx,
                        density = renderDensity
                    )

                    val rv = RemoteViews(appCtx.packageName, R.layout.widget_quote)
                    rv.setImageViewBitmap(R.id.quote_image, bitmap)
                    rv.setContentDescription(R.id.quote_image, quote.text)
                    rv.setOnClickPendingIntent(R.id.quote_widget_root, tapPendingIntent)
                    appWidgetManager.updateAppWidget(widgetId, rv)
                } catch (e: Exception) {
                    Log.e(TAG, "Quote widget $widgetId could not be drawn", e)
                }
            }
        }
    }
}

package io.github.impostor343.luma.reminders

import android.app.NotificationManager
import android.content.Context
import android.text.format.DateFormat
import io.github.impostor343.luma.data.model.FreestyleState
import io.github.impostor343.luma.data.prefs.LumaPreferences
import io.github.impostor343.luma.domain.FreestyleClock
import io.github.impostor343.luma.domain.FreestyleTimelinePlanner
import java.util.Date

/**
 * Single source of truth for reading, writing, and checkpointing the active Freestyle timer
 * across ReminderReceiver, FlashOverlayService, and LumaViewModel.
 */
object FreestyleTimerStore {
    const val PREFS_NAME = "freestyle_timer"
    const val KEY_SESSION_START = "session_start"
    const val KEY_ACCUMULATED_MS = "accumulated_ms"
    const val KEY_RUNNING_SINCE = "running_since"
    const val CHECKIN_NOTIFICATION_ID = 824611

    fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun read(context: Context): FreestyleClock {
        val p = prefs(context)
        return FreestyleClock(
            sessionStartMs = p.getLong(KEY_SESSION_START, 0L),
            accumulatedMs = p.getLong(KEY_ACCUMULATED_MS, 0L),
            runningSinceMs = p.getLong(KEY_RUNNING_SINCE, 0L)
        )
    }

    fun write(context: Context, clock: FreestyleClock) {
        prefs(context).edit()
            .putLong(KEY_SESSION_START, clock.sessionStartMs)
            .putLong(KEY_ACCUMULATED_MS, clock.accumulatedMs)
            .putLong(KEY_RUNNING_SINCE, clock.runningSinceMs)
            .apply()
    }

    /**
     * Advances the active Freestyle timer's start timestamp to [nowMs] after logging entries,
     * cancels the active check-in notification, and reschedules the next check-in from [nowMs]
     * if Freestyle is still ON.
     */
    fun checkpointAfterLog(context: Context, nowMs: Long): FreestyleClock {
        val current = read(context)
        val next = current.checkpointAt(nowMs)
        write(context, next)

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(CHECKIN_NOTIFICATION_ID)

        val lumaPrefs = LumaPreferences(context)
        val isOn = lumaPrefs.getWidgetPrefString("freestyle_state", FreestyleState.OFF.name) == FreestyleState.ON.name
        val checkInEnabled = lumaPrefs.getWidgetPrefBoolean("freestyle_hourly_checkin", true)
        if (next.isRunning && isOn && checkInEnabled) {
            ReminderScheduler.scheduleFreestyleCheckIn(context, nowMs + 60 * 60_000L)
        } else {
            ReminderScheduler.cancelFreestyleCheckIn(context)
        }
        return next
    }

    fun cancelCheckInNotification(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(CHECKIN_NOTIFICATION_ID)
    }

    fun formatStartClock(context: Context, sessionStartMs: Long): String {
        if (sessionStartMs <= 0L) return ""
        return DateFormat.getTimeFormat(context).format(Date(sessionStartMs))
    }

    fun formatElapsedShort(elapsedMs: Long): String =
        FreestyleTimelinePlanner.formatElapsedShort(elapsedMs)
}

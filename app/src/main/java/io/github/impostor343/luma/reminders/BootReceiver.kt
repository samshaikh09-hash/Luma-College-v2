package io.github.impostor343.luma.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.impostor343.luma.data.db.LumaDatabase
import io.github.impostor343.luma.widgets.LumaWidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Reschedules all pending College reminders without duplicates and refreshes widgets after reboot or update.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        DailyDigest.schedule(context)
        io.github.impostor343.luma.domain.AutoBackupManager.scheduleIfEnabled(context)
        val action = intent.action ?: return
        val allowed = action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_LOCKED_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == Intent.ACTION_TIME_CHANGED ||
            action == Intent.ACTION_TIMEZONE_CHANGED ||
            action == android.app.AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED
        if (!allowed) return

        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = LumaDatabase.getInstance(context)
                val events = db.calendarEventDao().getAllSnapshot()
                val allRules = db.reminderRuleDao().getAllSnapshot().groupBy { it.eventId }
                for (event in events) {
                    if (!event.isCompleted) {
                        ReminderScheduler.scheduleForEvent(
                            context = context,
                            event = event,
                            rules = allRules[event.id].orEmpty()
                        )
                    }
                }
                PostLectureAttendanceManager.rescheduleAll(context)
                LumaWidgetUpdater.refreshAll(context)
            } finally {
                pending.finish()
            }
        }
    }
}

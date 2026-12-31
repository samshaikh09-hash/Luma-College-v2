package io.github.impostor343.luma.reminders

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import io.github.impostor343.luma.MainActivity
import io.github.impostor343.luma.R
import io.github.impostor343.luma.data.db.CalendarEventEntity
import io.github.impostor343.luma.data.db.LumaDatabase
import io.github.impostor343.luma.data.model.EventCategory
import io.github.impostor343.luma.data.prefs.LumaPreferences
import io.github.impostor343.luma.widgets.LumaWidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalTime

class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val eventId = intent.getStringExtra(ReminderScheduler.EXTRA_EVENT_ID).orEmpty()
        val ruleId = intent.getStringExtra(ReminderScheduler.EXTRA_RULE_ID).orEmpty()
        val title = intent.getStringExtra(ReminderScheduler.EXTRA_TITLE).orEmpty().ifBlank { "College Reminder" }
        val category = intent.getStringExtra(ReminderScheduler.EXTRA_CATEGORY).orEmpty()
        val useNotification = intent.getBooleanExtra(ReminderScheduler.EXTRA_USE_NOTIFICATION, true)
        val soundEnabled = intent.getBooleanExtra(ReminderScheduler.EXTRA_SOUND_ENABLED, true)
        val vibrateEnabled = intent.getBooleanExtra(ReminderScheduler.EXTRA_VIBRATE_ENABLED, true)
        val snoozeMinutes = intent.getIntExtra(
            ReminderScheduler.EXTRA_SNOOZE_MINUTES,
            ReminderScheduler.DEFAULT_SNOOZE_MINUTES
        ).coerceIn(1, 60)
        val notifId = intent.getIntExtra(ReminderScheduler.EXTRA_NOTIFICATION_ID, 10001)
        val timeText = intent.getStringExtra(ReminderScheduler.EXTRA_TIME_TEXT).orEmpty()
        val scheduledDateIso = intent.getStringExtra(ReminderScheduler.EXTRA_SCHEDULED_DATE_ISO).orEmpty()
        val scheduledStartMin = intent.getIntExtra(ReminderScheduler.EXTRA_SCHEDULED_START_MIN, -1)
        val scheduledEndMin = intent.getIntExtra(ReminderScheduler.EXTRA_SCHEDULED_END_MIN, -1)
        val offsetMinutes = intent.getIntExtra(ReminderScheduler.EXTRA_OFFSET_MINUTES, -1)
        val scheduledTriggerMs = intent.getLongExtra(ReminderScheduler.EXTRA_SCHEDULED_TRIGGER_MS, 0L)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        when (action) {
            ReminderScheduler.ACTION_DISMISS -> {
                nm.cancel(notifId)
                return
            }

            ReminderScheduler.ACTION_SNOOZE -> {
                nm.cancel(notifId)
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val db = LumaDatabase.getInstance(context)
                        val evt = db.calendarEventDao().getById(eventId)
                        if (evt != null && !evt.isCompleted) {
                            val rules = db.reminderRuleDao().getForEvent(eventId)
                            ReminderScheduler.cancelForEvent(context, eventId, rules)
                            val shifted = shiftEventForSnooze(evt, snoozeMinutes)
                            db.calendarEventDao().upsert(shifted)
                            ReminderScheduler.scheduleForEvent(
                                context = context,
                                event = shifted,
                                rules = rules,
                                snoozeMinutes = snoozeMinutes
                            )
                            LumaWidgetUpdater.refreshAll(context)
                        } else {
                            ReminderScheduler.scheduleSnooze(
                                context = context,
                                eventId = eventId,
                                title = title,
                                category = category,
                                snoozeMinutes = snoozeMinutes,
                                timeText = timeText
                            )
                        }
                    } finally {
                        pending.finish()
                    }
                }
                return
            }

            ReminderScheduler.ACTION_MARK_DONE,
            ReminderScheduler.ACTION_TASK_YES -> {
                nm.cancel(notifId)
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val now = System.currentTimeMillis()
                        val db = LumaDatabase.getInstance(context)
                        db.calendarEventDao().setCompleted(eventId, true, now, now)
                        ReminderScheduler.cancelForEvent(context, eventId, db.reminderRuleDao().getForEvent(eventId))
                        LumaWidgetUpdater.refreshAll(context)
                    } finally {
                        pending.finish()
                    }
                }
                return
            }

            ReminderScheduler.ACTION_TASK_NO -> {
                nm.cancel(notifId)
                return
            }

            ReminderScheduler.ACTION_TASK_SNOOZE -> {
                nm.cancel(notifId)
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val db = LumaDatabase.getInstance(context)
                        val evt = db.calendarEventDao().getById(eventId)
                        if (evt != null && !evt.isCompleted) {
                            val rules = db.reminderRuleDao().getForEvent(eventId)
                            ReminderScheduler.cancelForEvent(context, eventId, rules)
                            val shifted = shiftEventForSnooze(evt, snoozeMinutes)
                            db.calendarEventDao().upsert(shifted)
                            ReminderScheduler.scheduleTaskEndSnooze(
                                context = context,
                                eventId = eventId,
                                title = shifted.title,
                                category = shifted.category,
                                minutes = snoozeMinutes,
                                timeText = ReminderScheduler.timeRangeText(shifted.startTimeMinutes, shifted.endTimeMinutes),
                                scheduledDateIso = shifted.dateIso,
                                scheduledStartMin = shifted.startTimeMinutes ?: -1,
                                scheduledEndMin = shifted.endTimeMinutes ?: -1
                            )
                            LumaWidgetUpdater.refreshAll(context)
                        } else {
                            ReminderScheduler.scheduleTaskEndSnooze(
                                context = context,
                                eventId = eventId,
                                title = title,
                                category = category,
                                minutes = snoozeMinutes,
                                timeText = timeText
                            )
                        }
                    } finally {
                        pending.finish()
                    }
                }
                return
            }

            ReminderScheduler.ACTION_TASK_END -> {
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val db = LumaDatabase.getInstance(context)
                        val evt = db.calendarEventDao().getById(eventId)
                        if (!isAlarmStillValid(evt, scheduledDateIso, scheduledStartMin, scheduledEndMin, isTaskEnd = true)) {
                            return@launch
                        }
                        val dedupePrefs = context.getSharedPreferences("luma_fired_reminders", Context.MODE_PRIVATE)
                        val dedupeKey = "$eventId|task_end|$scheduledTriggerMs"
                        val now = System.currentTimeMillis()
                        if (now - dedupePrefs.getLong(dedupeKey, 0L) < 90_000L) return@launch
                        dedupePrefs.edit().putLong(dedupeKey, now).apply()

                        val prefs = LumaPreferences(context)
                        if (isInQuietHours(prefs)) return@launch
                        if (!canNotify(context)) return@launch

                        val liveTitle = evt?.title?.ifBlank { title } ?: title
                        val liveTimeText = if (evt != null) {
                            ReminderScheduler.timeRangeText(evt.startTimeMinutes, evt.endTimeMinutes)
                        } else timeText

                        ReminderScheduler.ensureChannels(context)
                        val openIntent = Intent(context, MainActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                            putExtra(MainActivity.EXTRA_OPEN_EVENT_ID, eventId)
                        }
                        val openPi = PendingIntent.getActivity(
                            context, notifId, openIntent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )
                        val yesPi = PendingIntent.getBroadcast(
                            context, notifId + 11,
                            Intent(context, ReminderReceiver::class.java).apply {
                                this.action = ReminderScheduler.ACTION_TASK_YES
                                putExtra(ReminderScheduler.EXTRA_EVENT_ID, eventId)
                                putExtra(ReminderScheduler.EXTRA_CATEGORY, category)
                                putExtra(ReminderScheduler.EXTRA_NOTIFICATION_ID, notifId)
                            },
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )
                        val snoozeEndPi = PendingIntent.getBroadcast(
                            context, notifId + 13,
                            Intent(context, ReminderReceiver::class.java).apply {
                                this.action = ReminderScheduler.ACTION_TASK_SNOOZE
                                putExtra(ReminderScheduler.EXTRA_EVENT_ID, eventId)
                                putExtra(ReminderScheduler.EXTRA_TITLE, liveTitle)
                                putExtra(ReminderScheduler.EXTRA_CATEGORY, category)
                                putExtra(ReminderScheduler.EXTRA_TIME_TEXT, liveTimeText)
                                putExtra(ReminderScheduler.EXTRA_SNOOZE_MINUTES, snoozeMinutes)
                                putExtra(ReminderScheduler.EXTRA_NOTIFICATION_ID, notifId)
                            },
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )

                        val builder = NotificationCompat.Builder(context, ReminderScheduler.CHANNEL_REMINDERS)
                            .setSmallIcon(R.drawable.ic_luma_notification)
                            .setSubText("Session Complete?")
                            .setContentTitle(liveTitle)
                            .setContentText(
                                listOfNotNull(
                                    liveTimeText.ifBlank { null },
                                    "Mark complete or snooze ${snoozeMinutes}m"
                                ).joinToString(" · ")
                            )
                            .setPriority(NotificationCompat.PRIORITY_HIGH)
                            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                            .setCategory(NotificationCompat.CATEGORY_REMINDER)
                            .setAutoCancel(true)
                            .setContentIntent(openPi)
                            .addAction(0, "Done", yesPi)
                            .addAction(0, "Snooze ${snoozeMinutes}m", snoozeEndPi)

                        applyAlertDefaults(builder, soundEnabled, vibrateEnabled)
                        nm.notify(notifId, builder.build())
                    } finally {
                        pending.finish()
                    }
                }
                return
            }

            ReminderScheduler.ACTION_FIRE_REMINDER -> {
                if (!useNotification) return
                val prefs = LumaPreferences(context)
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val db = LumaDatabase.getInstance(context)
                        val liveEvt: CalendarEventEntity? = if (eventId.isNotBlank()) {
                            db.calendarEventDao().getById(eventId)
                        } else null

                        if (eventId.isNotBlank() && !isAlarmStillValid(liveEvt, scheduledDateIso, scheduledStartMin, scheduledEndMin, isTaskEnd = false)) {
                            return@launch
                        }

                        val dedupePrefs = context.getSharedPreferences("luma_fired_reminders", Context.MODE_PRIVATE)
                        val dedupeKey = "$eventId|$ruleId|$scheduledTriggerMs"
                        val now = System.currentTimeMillis()
                        if (now - dedupePrefs.getLong(dedupeKey, 0L) < 90_000L) return@launch
                        dedupePrefs.edit().putLong(dedupeKey, now).apply()

                        if (isInQuietHours(prefs)) return@launch
                        if (!canNotify(context)) return@launch

                        val displayTitle = liveEvt?.title?.ifBlank { title } ?: title
                        val catLabel = EventCategory.fromNameOrDefault(category).label.ifBlank { "College" }

                        ReminderScheduler.ensureChannels(context)
                        val openIntent = Intent(context, MainActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                            putExtra(MainActivity.EXTRA_OPEN_EVENT_ID, eventId)
                        }
                        val openPi = PendingIntent.getActivity(
                            context, notifId, openIntent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )
                        val donePi = PendingIntent.getBroadcast(
                            context, notifId + 1,
                            Intent(context, ReminderReceiver::class.java).apply {
                                this.action = ReminderScheduler.ACTION_MARK_DONE
                                putExtra(ReminderScheduler.EXTRA_EVENT_ID, eventId)
                                putExtra(ReminderScheduler.EXTRA_CATEGORY, category)
                                putExtra(ReminderScheduler.EXTRA_NOTIFICATION_ID, notifId)
                            },
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )
                        val snoozePi = PendingIntent.getBroadcast(
                            context, notifId + 2,
                            Intent(context, ReminderReceiver::class.java).apply {
                                this.action = ReminderScheduler.ACTION_SNOOZE
                                putExtra(ReminderScheduler.EXTRA_EVENT_ID, eventId)
                                putExtra(ReminderScheduler.EXTRA_TITLE, displayTitle)
                                putExtra(ReminderScheduler.EXTRA_CATEGORY, category)
                                putExtra(ReminderScheduler.EXTRA_SNOOZE_MINUTES, snoozeMinutes)
                                putExtra(ReminderScheduler.EXTRA_NOTIFICATION_ID, notifId)
                                putExtra(ReminderScheduler.EXTRA_TIME_TEXT, timeText)
                            },
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )
                        val dismissPi = PendingIntent.getBroadcast(
                            context, notifId + 3,
                            Intent(context, ReminderReceiver::class.java).apply {
                                this.action = ReminderScheduler.ACTION_DISMISS
                                putExtra(ReminderScheduler.EXTRA_NOTIFICATION_ID, notifId)
                            },
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )

                        val builder = NotificationCompat.Builder(context, ReminderScheduler.CHANNEL_REMINDERS)
                            .setSmallIcon(R.drawable.ic_luma_notification)
                            .setSubText(catLabel)
                            .setContentTitle(displayTitle)
                            .setContentText(
                                listOfNotNull(
                                    timeText.ifBlank { null },
                                    if (offsetMinutes > 0) "Starts in ${offsetMinutes}m" else "Starting now"
                                ).joinToString(" · ")
                            )
                            .setPriority(NotificationCompat.PRIORITY_HIGH)
                            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                            .setCategory(NotificationCompat.CATEGORY_REMINDER)
                            .setAutoCancel(true)
                            .setContentIntent(openPi)
                            .addAction(0, "Done", donePi)
                            .addAction(0, "Snooze ${snoozeMinutes}m", snoozePi)
                            .addAction(0, "Dismiss", dismissPi)

                        applyAlertDefaults(builder, soundEnabled, vibrateEnabled)
                        nm.notify(notifId, builder.build())
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }

    private fun shiftEventForSnooze(event: CalendarEventEntity, minutes: Int): CalendarEventEntity {
        val now = System.currentTimeMillis()
        val safeMin = minutes.coerceIn(1, 60)
        val newStart = event.startTimeMinutes?.let { (it + safeMin).coerceAtMost(23 * 60 + 59) }
        val newEnd = event.endTimeMinutes?.let { (it + safeMin).coerceAtMost(23 * 60 + 59) }
        return event.copy(
            startTimeMinutes = newStart,
            endTimeMinutes = newEnd,
            snoozeCount = event.snoozeCount + 1,
            updatedAt = now
        )
    }

    private fun isAlarmStillValid(
        liveEvent: CalendarEventEntity?,
        scheduledDateIso: String,
        scheduledStartMin: Int,
        scheduledEndMin: Int,
        isTaskEnd: Boolean
    ): Boolean {
        if (liveEvent == null) return false
        if (liveEvent.isCompleted) return false
        if (scheduledDateIso.isNotBlank() && liveEvent.dateIso != scheduledDateIso) return false
        if (isTaskEnd) {
            if (scheduledEndMin >= 0 && (liveEvent.endTimeMinutes ?: -1) != scheduledEndMin) return false
        } else {
            if (scheduledStartMin >= 0 && (liveEvent.startTimeMinutes ?: -1) != scheduledStartMin) return false
        }
        return true
    }

    private fun isInQuietHours(prefs: LumaPreferences): Boolean {
        if (!prefs.getWidgetPrefBoolean("quiet_hours_enabled", false)) return false
        val startMin = prefs.getWidgetPrefInt("quiet_hours_start_min", 23 * 60)
        val endMin = prefs.getWidgetPrefInt("quiet_hours_end_min", 7 * 60)
        val nowMin = LocalTime.now().let { it.hour * 60 + it.minute }
        return if (startMin <= endMin) {
            nowMin in startMin until endMin
        } else {
            nowMin >= startMin || nowMin < endMin
        }
    }

    private fun canNotify(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun applyAlertDefaults(
        builder: NotificationCompat.Builder,
        soundEnabled: Boolean,
        vibrateEnabled: Boolean
    ) {
        when {
            !soundEnabled && !vibrateEnabled -> builder.setSilent(true)
            soundEnabled && vibrateEnabled -> {
                builder.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))
                builder.setDefaults(NotificationCompat.DEFAULT_SOUND or NotificationCompat.DEFAULT_VIBRATE or NotificationCompat.DEFAULT_LIGHTS)
            }
            soundEnabled -> {
                builder.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))
                builder.setDefaults(NotificationCompat.DEFAULT_SOUND or NotificationCompat.DEFAULT_LIGHTS)
            }
            else -> {
                builder.setDefaults(NotificationCompat.DEFAULT_VIBRATE or NotificationCompat.DEFAULT_LIGHTS)
            }
        }
    }
}

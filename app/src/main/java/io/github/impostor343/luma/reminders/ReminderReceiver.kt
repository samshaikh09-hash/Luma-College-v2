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
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import io.github.impostor343.luma.MainActivity
import io.github.impostor343.luma.R
import io.github.impostor343.luma.data.db.CalendarEventEntity
import io.github.impostor343.luma.data.db.LumaDatabase
import io.github.impostor343.luma.data.model.EventCategory
import io.github.impostor343.luma.data.model.FreestyleState
import io.github.impostor343.luma.data.prefs.LumaPreferences
import io.github.impostor343.luma.domain.FlashInterruptionEngine
import io.github.impostor343.luma.domain.SnoozePolicy
import io.github.impostor343.luma.sync.BytewiseSyncManager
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
        val title = intent.getStringExtra(ReminderScheduler.EXTRA_TITLE).orEmpty().ifBlank { "Scheduled Task" }
        val category = intent.getStringExtra(ReminderScheduler.EXTRA_CATEGORY).orEmpty()
        val useFlash = intent.getBooleanExtra(ReminderScheduler.EXTRA_USE_FLASH, false)
        val useNotification = intent.getBooleanExtra(ReminderScheduler.EXTRA_USE_NOTIFICATION, true)
        val soundEnabled = intent.getBooleanExtra(ReminderScheduler.EXTRA_SOUND_ENABLED, true)
        val vibrateEnabled = intent.getBooleanExtra(ReminderScheduler.EXTRA_VIBRATE_ENABLED, true)
        val snoozeMinutes = intent.getIntExtra(
            ReminderScheduler.EXTRA_SNOOZE_MINUTES,
            SnoozePolicy.DEFAULT_SNOOZE_MINUTES
        ).coerceIn(1, 60)
        val notifId = intent.getIntExtra(ReminderScheduler.EXTRA_NOTIFICATION_ID, 10001)
        val alarmMode = intent.getStringExtra(ReminderScheduler.EXTRA_ALARM_MODE) ?: AlarmPlayer.MODE_NONE
        val alarmUri = intent.getStringExtra(ReminderScheduler.EXTRA_ALARM_URI).orEmpty()
        val timeText = intent.getStringExtra(ReminderScheduler.EXTRA_TIME_TEXT).orEmpty()
        val scheduledDateIso = intent.getStringExtra(ReminderScheduler.EXTRA_SCHEDULED_DATE_ISO).orEmpty()
        val scheduledStartMin = intent.getIntExtra(ReminderScheduler.EXTRA_SCHEDULED_START_MIN, -1)
        val scheduledEndMin = intent.getIntExtra(ReminderScheduler.EXTRA_SCHEDULED_END_MIN, -1)
        val offsetMinutes = intent.getIntExtra(ReminderScheduler.EXTRA_OFFSET_MINUTES, -1)
        val scheduledTriggerMs = intent.getLongExtra(ReminderScheduler.EXTRA_SCHEDULED_TRIGGER_MS, 0L)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        when (action) {
            ReminderScheduler.ACTION_FREESTYLE_CHECKIN -> {
                val prefs = LumaPreferences(context)
                val clock = FreestyleTimerStore.read(context)
                if (prefs.getWidgetPrefString("freestyle_state", "OFF") != FreestyleState.ON.name || !clock.isActive) {
                    ReminderScheduler.cancelFreestyleCheckIn(context)
                    FreestyleTimerStore.cancelCheckInNotification(context)
                    return
                }

                val now = System.currentTimeMillis()
                val elapsedMs = clock.elapsedMs(now)
                val elapsedLabel = FreestyleTimerStore.formatElapsedShort(elapsedMs)
                val startLabel = FreestyleTimerStore.formatStartClock(context, clock.sessionStartMs)

                ReminderScheduler.scheduleFreestyleCheckIn(context, now + 60 * 60_000L)
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val db = LumaDatabase.getInstance(context)
                        val flashRule = FlashInterruptionEngine.resolveLive(db, prefs, isUnplanned = true)
                        val inQuiet = isInQuietHours(prefs) && !flashRule.allowDuringQuietHours
                        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
                        val screenOn = pm.isInteractive
                        val respectScreenOff = prefs.getWidgetPrefBoolean("flash_respect_screen_off", false)
                        val flashEnabled = flashRule.enabled && !inQuiet

                        if (FlashOverlayService.canShow(context) && flashEnabled && screenOn) {
                            runCatching { FlashOverlayService.showFreestyleCheckIn(context) }
                        }

                        val screenOffFlash = flashEnabled && !screenOn && !respectScreenOff
                        if (screenOffFlash && FlashInterruptionEngine.canTriggerFlashOverlay(context, flashRule, now)) {
                            FlashInterruptionEngine.markFlashTriggered(context, flashRule, now)
                            wakeScreenForFlash(context, flashRule.durationSeconds)
                            launchScreenOffFlashIfPermitted(
                                context,
                                FlashPopupActivity.launchIntent(
                                    context = context,
                                    eventId = FlashPopupActivity.FREESTYLE_CHECKIN_EVENT_ID,
                                    title = "Freestyle Check-In • $elapsedLabel",
                                    category = EventCategory.PERSONAL_TASK.name,
                                    timeText = if (startLabel.isNotBlank()) "Started $startLabel" else elapsedLabel,
                                    notifId = FreestyleTimerStore.CHECKIN_NOTIFICATION_ID,
                                    taskEnd = false,
                                    snoozeMinutes = flashRule.snoozeMinutes,
                                    durationSeconds = flashRule.durationSeconds,
                                    priority = flashRule.priority,
                                    targetKey = flashRule.sourceKey,
                                    useFlash = flashRule.flashEnabled
                                )
                            )
                        }

                        val canNotify = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                        if (!canNotify) return@launch

                        ReminderScheduler.ensureChannels(context)
                        val palette = FlashThemeHelper.resolve(context)
                        val openIntent = Intent(context, MainActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                            putExtra(MainActivity.EXTRA_FREESTYLE_CHECKIN, true)
                        }
                        val openPi = PendingIntent.getActivity(
                            context, FreestyleTimerStore.CHECKIN_NOTIFICATION_ID, openIntent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )
                        val bodyText = if (startLabel.isNotBlank()) {
                            "Started $startLabel ($elapsedLabel total) — Log tasks & continue from now."
                        } else {
                            "$elapsedLabel elapsed — Tap to log category-wise tasks & continue."
                        }
                        val builder = NotificationCompat.Builder(context, ReminderScheduler.CHANNEL_FLASH)
                            .setSmallIcon(R.drawable.ic_luma_notification)
                            .setColor(palette.accentArgb)
                            .setSubText("Freestyle • $elapsedLabel")
                            .setContentTitle("Freestyle Check-In • $elapsedLabel")
                            .setContentText(bodyText)
                            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyText))
                            .setWhen((now - elapsedMs).coerceAtLeast(0L))
                            .setShowWhen(true)
                            .setUsesChronometer(clock.isRunning)
                            .setPriority(NotificationCompat.PRIORITY_MAX)
                            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                            .setCategory(if (screenOffFlash) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_REMINDER)
                            .setAutoCancel(false)
                            .setContentIntent(openPi)
                            .setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))
                            .setDefaults(NotificationCompat.DEFAULT_SOUND or NotificationCompat.DEFAULT_VIBRATE or NotificationCompat.DEFAULT_LIGHTS)
                            .addAction(0, "Log Tasks ($elapsedLabel)", openPi)
                        if (screenOffFlash) {
                            builder.setFullScreenIntent(
                                FlashPopupActivity.pendingIntent(
                                    context = context,
                                    eventId = FlashPopupActivity.FREESTYLE_CHECKIN_EVENT_ID,
                                    title = "Freestyle Check-In • $elapsedLabel",
                                    category = EventCategory.PERSONAL_TASK.name,
                                    timeText = if (startLabel.isNotBlank()) "Started $startLabel" else elapsedLabel,
                                    notifId = FreestyleTimerStore.CHECKIN_NOTIFICATION_ID,
                                    taskEnd = false,
                                    snoozeMinutes = flashRule.snoozeMinutes,
                                    durationSeconds = flashRule.durationSeconds,
                                    priority = flashRule.priority,
                                    targetKey = flashRule.sourceKey,
                                    useFlash = flashRule.flashEnabled
                                ),
                                true
                            )
                        }
                        nm.notify(FreestyleTimerStore.CHECKIN_NOTIFICATION_ID, builder.build())
                    } finally {
                        pending.finish()
                    }
                }
                return
            }

            ReminderScheduler.ACTION_DISMISS -> {
                AlarmPlayer.stopAll()
                FlashInterruptionEngine.clearActiveOverlayLock(context)
                nm.cancel(notifId)
                return
            }

            ReminderScheduler.ACTION_SNOOZE -> {
                AlarmPlayer.stopAll()
                FlashInterruptionEngine.clearActiveOverlayLock(context)
                nm.cancel(notifId)
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val db = LumaDatabase.getInstance(context)
                        val evt = db.calendarEventDao().getById(eventId)
                        if (evt != null && !evt.isCompleted) {
                            val rules = db.reminderRuleDao().getForEvent(eventId)
                            ReminderScheduler.cancelForEvent(context, eventId, rules)

                            // Deduct -2 pts (snoozeCount + 1) AND shift BOTH start & end times forward by snoozeMinutes
                            val shifted = SnoozePolicy.applySnoozeToEvent(evt, snoozeMinutes)
                            db.calendarEventDao().upsert(shifted)

                            val bwLink = db.bytewiseSyncDao().getSessionLinkByEventId(eventId)
                            if (bwLink != null && shifted.startTimeMinutes != null) {
                                val newEnd = shifted.endTimeMinutes ?: (shifted.startTimeMinutes + bwLink.durationLimitMinutes)
                                db.bytewiseSyncDao().upsertSessionLink(
                                    bwLink.copy(
                                        startTimeMinutes = shifted.startTimeMinutes,
                                        endTimeMinutes = newEnd,
                                        updatedAt = shifted.updatedAt
                                    )
                                )
                            }

                            // Reschedule shifted event cleanly so old time NEVER fires again and new time triggers once
                            ReminderScheduler.scheduleForEvent(
                                context = context,
                                event = shifted,
                                rules = rules,
                                useFlashEnd = bwLink?.useFlashEnd ?: true,
                                snoozeMinutes = snoozeMinutes
                            )
                            LumaWidgetUpdater.refreshAll(context)
                        } else {
                            ReminderScheduler.scheduleSnooze(
                                context = context,
                                eventId = eventId,
                                title = title,
                                category = category,
                                useFlash = useFlash,
                                snoozeMinutes = snoozeMinutes,
                                alarmMode = alarmMode,
                                alarmUri = alarmUri,
                                timeText = timeText
                            )
                        }
                    } finally {
                        pending.finish()
                    }
                }
                return
            }

            ReminderScheduler.ACTION_MARK_DONE -> {
                AlarmPlayer.stopAll()
                FlashInterruptionEngine.clearActiveOverlayLock(context)
                nm.cancel(notifId)
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val now = System.currentTimeMillis()
                        val db = LumaDatabase.getInstance(context)
                        db.calendarEventDao().setCompleted(eventId, true, now, now)
                        ReminderScheduler.cancelForEvent(context, eventId, db.reminderRuleDao().getForEvent(eventId))
                        if (category == EventCategory.BYTEWISE.name || eventId.startsWith("bw_plan_")) {
                            BytewiseSyncManager(context).recordLumaCompletionForEvent(eventId, true)
                        }
                        LumaWidgetUpdater.refreshAll(context)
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
                        if (!SnoozePolicy.isAlarmStillValid(
                                liveEvent = evt,
                                scheduledDateIso = scheduledDateIso,
                                scheduledStartMin = scheduledStartMin,
                                scheduledEndMin = scheduledEndMin,
                                isTaskEnd = true
                            )
                        ) return@launch

                        val liveTitle = evt?.title?.ifBlank { title } ?: title
                        val liveTimeText = if (evt != null) {
                            ReminderScheduler.timeRangeText(evt.startTimeMinutes, evt.endTimeMinutes)
                        } else timeText

                        val dedupePrefs = context.getSharedPreferences("luma_fired_reminders", Context.MODE_PRIVATE)
                        val dedupeKey = "$eventId|task_end|$scheduledTriggerMs"
                        val lastFired = dedupePrefs.getLong(dedupeKey, 0L)
                        val now = System.currentTimeMillis()
                        if (now - lastFired < 90_000L) return@launch
                        dedupePrefs.edit().putLong(dedupeKey, now).apply()

                        val prefs = LumaPreferences(context)
                        val flashRule = FlashInterruptionEngine.resolveLive(db, prefs, evt, category)
                        val effectiveSnooze = if (flashRule.isCustomized) flashRule.snoozeMinutes else snoozeMinutes
                        val inQuiet = isInQuietHours(prefs) && !flashRule.allowDuringQuietHours
                        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
                        val screenOn = pm.isInteractive
                        val respectScreenOff = prefs.getWidgetPrefBoolean("flash_respect_screen_off", false)

                        val canFireOverlay = !inQuiet &&
                            flashRule.enabled &&
                            screenOn &&
                            FlashOverlayService.canShow(context) &&
                            FlashInterruptionEngine.canTriggerFlashOverlay(context, flashRule, now, isTaskCompletion = true)

                        if (canFireOverlay) {
                            FlashInterruptionEngine.markFlashTriggered(context, flashRule, now, isTaskCompletion = true)
                            runCatching {
                                FlashOverlayService.show(
                                    context = context,
                                    eventId = eventId,
                                    title = liveTitle,
                                    category = category,
                                    timeText = liveTimeText,
                                    notifId = notifId,
                                    useFlash = flashRule.flashEnabled,
                                    taskEnd = true,
                                    snoozeMinutes = effectiveSnooze,
                                    durationSeconds = flashRule.durationSeconds,
                                    priority = flashRule.priority,
                                    targetKey = flashRule.sourceKey
                                )
                            }
                        }

                        val screenOffFlash = !inQuiet && flashRule.enabled && !screenOn && !respectScreenOff
                        if (screenOffFlash && FlashInterruptionEngine.canTriggerFlashOverlay(context, flashRule, now, isTaskCompletion = true)) {
                            FlashInterruptionEngine.markFlashTriggered(context, flashRule, now, isTaskCompletion = true)
                            wakeScreenForFlash(context, flashRule.durationSeconds)
                            launchScreenOffFlashIfPermitted(
                                context,
                                FlashPopupActivity.launchIntent(
                                    context = context,
                                    eventId = eventId,
                                    title = liveTitle,
                                    category = category,
                                    timeText = liveTimeText,
                                    notifId = notifId,
                                    taskEnd = true,
                                    snoozeMinutes = effectiveSnooze,
                                    durationSeconds = flashRule.durationSeconds,
                                    priority = flashRule.priority,
                                    targetKey = flashRule.sourceKey,
                                    useFlash = flashRule.flashEnabled
                                )
                            )
                        }

                        val effectiveSound = soundEnabled && flashRule.soundEnabled
                        val effectiveVibrate = vibrateEnabled && flashRule.vibrateEnabled
                        if (!inQuiet) {
                            when {
                                alarmMode != AlarmPlayer.MODE_NONE -> {
                                    val speechLabel = if (category == EventCategory.BYTEWISE.name) {
                                        "Bytewise session ended: $liveTitle"
                                    } else {
                                        "Time is up for $liveTitle"
                                    }
                                    AlarmPlayer.play(context, alarmMode, alarmUri, speechLabel)
                                }
                                flashRule.readAloudEnabled -> {
                                    AlarmPlayer.play(context, AlarmPlayer.MODE_READ_ALOUD, "", "Time is up for $liveTitle")
                                }
                                effectiveVibrate && !effectiveSound -> {
                                    AlarmPlayer.play(context, AlarmPlayer.MODE_VIBRATE_ONLY, "", liveTitle)
                                }
                            }
                        }

                        if (!flashRule.visualNotificationEnabled && !screenOffFlash) return@launch
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                            != PackageManager.PERMISSION_GRANTED
                        ) return@launch

                        ReminderScheduler.ensureChannels(context)
                        val palette = FlashThemeHelper.resolve(context)
                        val openIntent = Intent(context, MainActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                            putExtra(MainActivity.EXTRA_OPEN_EVENT_ID, eventId)
                            putExtra(MainActivity.EXTRA_FLASH_EVENT_ID, eventId)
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
                        val noPi = PendingIntent.getBroadcast(
                            context, notifId + 12,
                            Intent(context, ReminderReceiver::class.java).apply {
                                this.action = ReminderScheduler.ACTION_TASK_NO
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
                                putExtra(ReminderScheduler.EXTRA_SNOOZE_MINUTES, effectiveSnooze)
                                putExtra(ReminderScheduler.EXTRA_ALARM_MODE, alarmMode)
                                putExtra(ReminderScheduler.EXTRA_ALARM_URI, alarmUri)
                                putExtra(ReminderScheduler.EXTRA_NOTIFICATION_ID, notifId)
                            },
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )

                        val isBytewise = category == EventCategory.BYTEWISE.name || eventId.startsWith("bw_plan_")
                        val builder = NotificationCompat.Builder(context, ReminderScheduler.CHANNEL_FLASH)
                            .setSmallIcon(R.drawable.ic_luma_notification)
                            .setColor(palette.accentArgb)
                            .setSubText(if (isBytewise) "Bytewise Check" else "Session Check")
                            .setContentTitle(liveTitle)
                            .setContentText(
                                listOf(
                                    liveTimeText.ifBlank { null },
                                    if (isBytewise) "Completed, Missed (-5 pts), or Snooze ${effectiveSnooze}m (-2 pts)"
                                    else "Finished? Snooze shifts +${effectiveSnooze}m (-2 pts)"
                                ).filterNotNull().joinToString(" · ")
                            )
                            .setPriority(NotificationCompat.PRIORITY_MAX)
                            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                            .setCategory(if (screenOffFlash) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_REMINDER)
                            .setAutoCancel(false)
                            .setContentIntent(openPi)
                            .addAction(0, "Completed", yesPi)
                            .addAction(0, "Not Completed", noPi)
                            .addAction(0, "Snooze ${effectiveSnooze}m (-2 pts)", snoozeEndPi)

                        if (inQuiet || alarmMode != AlarmPlayer.MODE_NONE || flashRule.readAloudEnabled || (!effectiveSound && !effectiveVibrate)) {
                            builder.setSilent(true)
                        } else {
                            builder.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))
                            builder.setDefaults(NotificationCompat.DEFAULT_SOUND or NotificationCompat.DEFAULT_VIBRATE or NotificationCompat.DEFAULT_LIGHTS)
                        }
                        if (screenOffFlash) {
                            builder.setFullScreenIntent(
                                FlashPopupActivity.pendingIntent(
                                    context = context,
                                    eventId = eventId,
                                    title = liveTitle,
                                    category = category,
                                    timeText = liveTimeText,
                                    notifId = notifId,
                                    taskEnd = true,
                                    snoozeMinutes = effectiveSnooze,
                                    durationSeconds = flashRule.durationSeconds,
                                    priority = flashRule.priority,
                                    targetKey = flashRule.sourceKey,
                                    useFlash = flashRule.flashEnabled
                                ),
                                true
                            )
                        }
                        nm.notify(notifId, builder.build())
                    } finally {
                        pending.finish()
                    }
                }
                return
            }

            ReminderScheduler.ACTION_TASK_YES -> {
                nm.cancel(notifId)
                AlarmPlayer.stopAll()
                FlashInterruptionEngine.clearActiveOverlayLock(context)
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val now = System.currentTimeMillis()
                        val db = LumaDatabase.getInstance(context)
                        db.calendarEventDao().setCompleted(eventId, true, now, now)
                        ReminderScheduler.cancelForEvent(context, eventId, db.reminderRuleDao().getForEvent(eventId))
                        if (category == EventCategory.BYTEWISE.name || eventId.startsWith("bw_plan_")) {
                            BytewiseSyncManager(context).recordLumaCompletionForEvent(eventId, true)
                        }
                        LumaWidgetUpdater.refreshAll(context)
                        runCatching {
                            context.startActivity(Intent(context, MainActivity::class.java).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                                putExtra(MainActivity.EXTRA_REVIEW_EVENT_ID, eventId)
                            })
                        }
                    } finally {
                        pending.finish()
                    }
                }
                return
            }

            ReminderScheduler.ACTION_TASK_NO -> {
                nm.cancel(notifId)
                AlarmPlayer.stopAll()
                FlashInterruptionEngine.clearActiveOverlayLock(context)
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        if (category == EventCategory.BYTEWISE.name || eventId.startsWith("bw_plan_")) {
                            BytewiseSyncManager(context).recordLumaMissedForEvent(eventId)
                        }
                        LumaWidgetUpdater.refreshAll(context)
                    } finally {
                        pending.finish()
                    }
                }
                return
            }

            ReminderScheduler.ACTION_TASK_SNOOZE -> {
                nm.cancel(notifId)
                AlarmPlayer.stopAll()
                FlashInterruptionEngine.clearActiveOverlayLock(context)
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val db = LumaDatabase.getInstance(context)
                        val evt = db.calendarEventDao().getById(eventId)
                        if (evt != null && !evt.isCompleted) {
                            val rules = db.reminderRuleDao().getForEvent(eventId)
                            ReminderScheduler.cancelForEvent(context, eventId, rules)

                            // Deduct -2 pts AND shift BOTH start & end times by +snoozeMinutes
                            val shifted = SnoozePolicy.applySnoozeToEvent(evt, snoozeMinutes)
                            db.calendarEventDao().upsert(shifted)

                            val bwLink = db.bytewiseSyncDao().getSessionLinkByEventId(eventId)
                            if (bwLink != null && shifted.startTimeMinutes != null) {
                                val newEnd = shifted.endTimeMinutes ?: (shifted.startTimeMinutes + bwLink.durationLimitMinutes)
                                db.bytewiseSyncDao().upsertSessionLink(
                                    bwLink.copy(
                                        startTimeMinutes = shifted.startTimeMinutes,
                                        endTimeMinutes = newEnd,
                                        updatedAt = shifted.updatedAt
                                    )
                                )
                            }

                            val shiftedTimeText = ReminderScheduler.timeRangeText(
                                shifted.startTimeMinutes,
                                shifted.endTimeMinutes
                            )
                            ReminderScheduler.scheduleTaskEndSnooze(
                                context = context,
                                eventId = eventId,
                                title = shifted.title,
                                category = shifted.category,
                                minutes = snoozeMinutes,
                                timeText = shiftedTimeText,
                                alarmMode = alarmMode,
                                alarmUri = alarmUri,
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
                                timeText = timeText,
                                alarmMode = alarmMode,
                                alarmUri = alarmUri
                            )
                        }
                    } finally {
                        pending.finish()
                    }
                }
                return
            }

            ReminderScheduler.ACTION_FIRE_REMINDER -> {
                val prefs = LumaPreferences(context)
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val db = LumaDatabase.getInstance(context)
                        val liveEvt: CalendarEventEntity? = if (eventId.isNotBlank()) {
                            db.calendarEventDao().getById(eventId)
                        } else null

                        if (eventId.isNotBlank() && !SnoozePolicy.isAlarmStillValid(
                                liveEvent = liveEvt,
                                scheduledDateIso = scheduledDateIso,
                                scheduledStartMin = scheduledStartMin,
                                scheduledEndMin = scheduledEndMin,
                                isTaskEnd = false
                            )
                        ) return@launch

                        val dedupePrefs = context.getSharedPreferences("luma_fired_reminders", Context.MODE_PRIVATE)
                        val dedupeKey = "$eventId|$ruleId|$scheduledTriggerMs"
                        val lastFired = dedupePrefs.getLong(dedupeKey, 0L)
                        val now = System.currentTimeMillis()
                        if (now - lastFired < 90_000L) return@launch
                        dedupePrefs.edit().putLong(dedupeKey, now).apply()

                        val flashRule = FlashInterruptionEngine.resolveLive(db, prefs, liveEvt, category)
                        val inQuiet = isInQuietHours(prefs) && !flashRule.allowDuringQuietHours
                        if (inQuiet) return@launch

                        val effectiveSnooze = if (flashRule.isCustomized) flashRule.snoozeMinutes else snoozeMinutes
                        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
                        val screenOn = pm.isInteractive
                        val respectScreenOff = prefs.getWidgetPrefBoolean("flash_respect_screen_off", false)
                        val isStartTimeTrigger = ruleId == ReminderScheduler.IMPLICIT_START_RULE_ID ||
                            offsetMinutes == 0 ||
                            ruleId.endsWith("_at_start")
                        val completionActive = FlashInterruptionEngine.isTaskCompletionActive(context, now)

                        val wantFlash = !completionActive && FlashInterruptionEngine.shouldTriggerFlashForReminder(
                            isStartTimeTrigger = isStartTimeTrigger,
                            reminderUseFlash = useFlash,
                            flashRuleEnabled = flashRule.enabled,
                            flashRuleFlashEnabled = flashRule.flashEnabled,
                            respectScreenOff = respectScreenOff,
                            screenOn = screenOn
                        )
                        val screenOffFlash = wantFlash && !screenOn

                        val canFireOverlay = wantFlash &&
                            screenOn &&
                            FlashOverlayService.canShow(context) &&
                            FlashInterruptionEngine.canTriggerFlashOverlay(context, flashRule, now, isTaskCompletion = false)

                        val displayTitle = liveEvt?.title?.ifBlank { title } ?: title

                        val effectiveUseFlash = if (isStartTimeTrigger) flashRule.flashEnabled else useFlash
                        if (canFireOverlay) {
                            FlashInterruptionEngine.markFlashTriggered(context, flashRule, now)
                            runCatching {
                                FlashOverlayService.show(
                                    context = context,
                                    eventId = eventId,
                                    title = displayTitle,
                                    category = category,
                                    timeText = timeText,
                                    notifId = notifId,
                                    useFlash = effectiveUseFlash,
                                    taskEnd = false,
                                    snoozeMinutes = effectiveSnooze,
                                    durationSeconds = flashRule.durationSeconds,
                                    priority = flashRule.priority,
                                    targetKey = flashRule.sourceKey
                                )
                            }
                        } else if (screenOffFlash && FlashInterruptionEngine.canTriggerFlashOverlay(context, flashRule, now)) {
                            FlashInterruptionEngine.markFlashTriggered(context, flashRule, now)
                            wakeScreenForFlash(context, flashRule.durationSeconds)
                            launchScreenOffFlashIfPermitted(
                                context,
                                FlashPopupActivity.launchIntent(
                                    context = context,
                                    eventId = eventId,
                                    title = displayTitle,
                                    category = category,
                                    timeText = timeText,
                                    notifId = notifId,
                                    taskEnd = false,
                                    snoozeMinutes = effectiveSnooze,
                                    durationSeconds = flashRule.durationSeconds,
                                    priority = flashRule.priority,
                                    targetKey = flashRule.sourceKey,
                                    useFlash = effectiveUseFlash
                                )
                            )
                        }

                        val hasAlarm = !completionActive && alarmMode != AlarmPlayer.MODE_NONE
                        val effectiveSound = !completionActive && soundEnabled && flashRule.soundEnabled
                        val effectiveVibrate = !completionActive && vibrateEnabled && flashRule.vibrateEnabled
                        val shouldVibrateFallback = !completionActive && !hasAlarm && effectiveVibrate && !effectiveSound
                        val showVisualNotif = useNotification && flashRule.visualNotificationEnabled

                        if ((showVisualNotif || screenOffFlash) && (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                            == PackageManager.PERMISSION_GRANTED)
                        ) {
                            ReminderScheduler.ensureChannels(context)
                            val palette = FlashThemeHelper.resolve(context)
                            val catLabel = EventCategory.fromNameOrDefault(category).label.ifBlank { "Schedule" }

                            val openIntent = Intent(context, MainActivity::class.java).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                                putExtra(MainActivity.EXTRA_OPEN_EVENT_ID, eventId)
                                if (wantFlash) putExtra(MainActivity.EXTRA_FLASH_EVENT_ID, eventId)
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
                                    putExtra(ReminderScheduler.EXTRA_USE_FLASH, wantFlash)
                                    putExtra(ReminderScheduler.EXTRA_SNOOZE_MINUTES, effectiveSnooze)
                                    putExtra(ReminderScheduler.EXTRA_NOTIFICATION_ID, notifId)
                                    putExtra(ReminderScheduler.EXTRA_ALARM_MODE, alarmMode)
                                    putExtra(ReminderScheduler.EXTRA_ALARM_URI, alarmUri)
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

                            val channel = if (wantFlash) ReminderScheduler.CHANNEL_FLASH else ReminderScheduler.CHANNEL_REMINDERS
                            val builder = NotificationCompat.Builder(context, channel)
                                .setSmallIcon(R.drawable.ic_luma_notification)
                                .setColor(palette.accentArgb)
                                .setSubText(catLabel)
                                .setContentTitle(displayTitle)
                                .setContentText(
                                    listOf(
                                        timeText.ifBlank { null },
                                        when {
                                            wantFlash -> "Flash Alert"
                                            offsetMinutes > 0 -> "Starts in ${offsetMinutes}m"
                                            else -> "Reminder"
                                        }
                                    ).filterNotNull().joinToString(" · ")
                                )
                                .setPriority(if (wantFlash) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_HIGH)
                                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                                .setCategory(if (screenOffFlash) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_REMINDER)
                                .setAutoCancel(false)
                                .setContentIntent(openPi)
                                .addAction(0, context.getString(R.string.action_mark_done), donePi)
                                .addAction(0, "Snooze ${effectiveSnooze}m (-2 pts)", snoozePi)
                                .addAction(0, context.getString(R.string.action_dismiss), dismissPi)

                            if (completionActive || hasAlarm || flashRule.readAloudEnabled || (!effectiveSound && !effectiveVibrate) || shouldVibrateFallback) {
                                builder.setSilent(true)
                            } else {
                                builder.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))
                                builder.setDefaults(NotificationCompat.DEFAULT_SOUND or NotificationCompat.DEFAULT_VIBRATE or NotificationCompat.DEFAULT_LIGHTS)
                            }

                            if (screenOffFlash) {
                                builder.setFullScreenIntent(
                                    FlashPopupActivity.pendingIntent(
                                        context = context,
                                        eventId = eventId,
                                        title = displayTitle,
                                        category = category,
                                        timeText = timeText,
                                        notifId = notifId,
                                        taskEnd = false,
                                        snoozeMinutes = effectiveSnooze,
                                        durationSeconds = flashRule.durationSeconds,
                                        priority = flashRule.priority,
                                        targetKey = flashRule.sourceKey,
                                        useFlash = flashRule.flashEnabled
                                    ),
                                    true
                                )
                            }
                            nm.notify(notifId, builder.build())
                        }

                        if (!completionActive) {
                            when {
                                hasAlarm -> AlarmPlayer.play(context, alarmMode, alarmUri, displayTitle)
                                flashRule.readAloudEnabled -> AlarmPlayer.play(context, AlarmPlayer.MODE_READ_ALOUD, "", displayTitle)
                                shouldVibrateFallback -> AlarmPlayer.play(context, AlarmPlayer.MODE_VIBRATE_ONLY, "", displayTitle)
                            }
                        }
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }

    private fun wakeScreenForFlash(context: Context, durationSeconds: Int) {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        if (pm.isInteractive) return
        val wakeMs = (durationSeconds.coerceIn(5, 30) * 1000L) + 1_500L
        @Suppress("DEPRECATION")
        runCatching {
            pm.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                "luma:flash_screen_wake"
            ).apply {
                setReferenceCounted(false)
                acquire(wakeMs)
            }
        }
    }

    private fun launchScreenOffFlashIfPermitted(context: Context, launchIntent: Intent) {
        if (Settings.canDrawOverlays(context) || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            runCatching { context.startActivity(launchIntent) }
        }
    }

    private fun isInQuietHours(prefs: LumaPreferences): Boolean {
        if (!prefs.getWidgetPrefBoolean("quiet_enabled", false)) return false
        val startH = prefs.getWidgetPrefInt("quiet_start", 23)
        val endH = prefs.getWidgetPrefInt("quiet_end", 7)
        val hour = LocalTime.now().hour
        return if (startH > endH) (hour >= startH || hour < endH) else (hour in startH until endH)
    }
}

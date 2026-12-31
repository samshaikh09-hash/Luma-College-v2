package io.github.impostor343.luma.reminders

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import io.github.impostor343.luma.MainActivity
import io.github.impostor343.luma.R
import io.github.impostor343.luma.data.db.FlashInterruptionLogEntity
import io.github.impostor343.luma.data.db.FlashOutcome
import io.github.impostor343.luma.data.db.FlashPriorityLevel
import io.github.impostor343.luma.data.db.LumaDatabase
import io.github.impostor343.luma.data.model.EventCategory
import io.github.impostor343.luma.data.model.FreestyleActivityType
import io.github.impostor343.luma.data.prefs.LumaPreferences
import io.github.impostor343.luma.domain.FlashInterruptionEngine
import io.github.impostor343.luma.domain.FreestyleAppCodec
import io.github.impostor343.luma.domain.FreestyleAppTrackingPolicy
import io.github.impostor343.luma.domain.FreestyleSplitInput
import io.github.impostor343.luma.domain.FreestyleTimelinePlanner
import io.github.impostor343.luma.domain.LumaTime
import io.github.impostor343.luma.domain.SnoozePolicy
import io.github.impostor343.luma.widgets.LumaWidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.UUID

/** Minimalist app-themed system overlay for scheduled Flash interruptions. */
class FlashOverlayService : Service() {
    private var windowManager: WindowManager? = null
    private var overlay: View? = null
    private val handler = Handler(Looper.getMainLooper())
    private var countdownRunnable: Runnable? = null
    private var pulseRunnable: Runnable? = null
    private var currentStartMs: Long = 0L

    private val hideOverlay = Runnable {
        removeOverlay()
        stopSelf()
    }

    companion object {
        const val EXTRA_TASK_END = "luma_task_end_overlay"
        const val EXTRA_FREESTYLE_CHECKIN = "luma_freestyle_checkin_overlay"
        const val EXTRA_DURATION_SECONDS = "luma_flash_duration_sec"
        const val EXTRA_PRIORITY = "luma_flash_priority"
        const val EXTRA_TARGET_KEY = "luma_flash_target_key"
        const val EXTRA_FLASH_EFFECT = "luma_flash_effect"
        const val EXTRA_PLAY_AUDIO_DIRECTLY = "luma_flash_audio_direct"
        const val EXTRA_SOUND_ENABLED = "luma_flash_sound_enabled"
        const val EXTRA_READ_ALOUD_ENABLED = "luma_flash_read_aloud"
        const val EXTRA_VIBRATE_ENABLED = "luma_flash_vibrate_enabled"

        fun canShow(context: Context): Boolean =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && Settings.canDrawOverlays(context)

        fun showFreestyleCheckIn(context: Context) {
            val intent = Intent(context, FlashOverlayService::class.java).apply {
                putExtra(EXTRA_FREESTYLE_CHECKIN, true)
            }
            val started = runCatching {
                ContextCompat.startForegroundService(context, intent)
                true
            }.getOrDefault(false)
            if (!started) {
                postFreestyleNotificationStatic(context)
            }
        }

        fun show(
            context: Context,
            eventId: String,
            title: String,
            category: String,
            timeText: String,
            notifId: Int,
            useFlash: Boolean,
            taskEnd: Boolean,
            snoozeMinutes: Int = SnoozePolicy.DEFAULT_SNOOZE_MINUTES,
            durationSeconds: Int = FlashInterruptionEngine.DEFAULT_DURATION_SECONDS,
            priority: String = FlashPriorityLevel.NORMAL,
            targetKey: String = FlashInterruptionEngine.GLOBAL_KEY,
            playAudioDirectly: Boolean = false,
            soundEnabled: Boolean = true,
            readAloudEnabled: Boolean = false,
            vibrateEnabled: Boolean = true
        ) {
            val clampedDuration = FlashInterruptionEngine.clampDurationSeconds(durationSeconds)
            val intent = Intent(context, FlashOverlayService::class.java).apply {
                putExtra(ReminderScheduler.EXTRA_EVENT_ID, eventId)
                putExtra(ReminderScheduler.EXTRA_TITLE, title)
                putExtra(ReminderScheduler.EXTRA_CATEGORY, category)
                putExtra(ReminderScheduler.EXTRA_TIME_TEXT, timeText)
                putExtra(ReminderScheduler.EXTRA_USE_FLASH, useFlash)
                putExtra(ReminderScheduler.EXTRA_NOTIFICATION_ID, notifId)
                putExtra(ReminderScheduler.EXTRA_SNOOZE_MINUTES, snoozeMinutes)
                putExtra(EXTRA_TASK_END, taskEnd)
                putExtra(EXTRA_DURATION_SECONDS, clampedDuration)
                putExtra(EXTRA_PRIORITY, priority)
                putExtra(EXTRA_TARGET_KEY, targetKey)
                putExtra(EXTRA_FLASH_EFFECT, useFlash)
                putExtra(EXTRA_PLAY_AUDIO_DIRECTLY, playAudioDirectly)
                putExtra(EXTRA_SOUND_ENABLED, soundEnabled)
                putExtra(EXTRA_READ_ALOUD_ENABLED, readAloudEnabled)
                putExtra(EXTRA_VIBRATE_ENABLED, vibrateEnabled)
            }
            val started = runCatching {
                ContextCompat.startForegroundService(context, intent)
                true
            }.getOrDefault(false)
            if (!started) {
                postTaskFallbackNotificationStatic(context, intent)
            }
        }

        private fun postFreestyleNotificationStatic(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) return
            val clock = FreestyleTimerStore.read(context)
            val now = System.currentTimeMillis()
            val elapsedMs = if (clock.isActive) clock.elapsedMs(now) else 60 * 60_000L
            val elapsedLabel = FreestyleTimerStore.formatElapsedShort(elapsedMs)
            val startLabel = FreestyleTimerStore.formatStartClock(context, clock.sessionStartMs)
            val palette = FlashThemeHelper.resolve(context)
            ReminderScheduler.ensureChannels(context)
            val openIntent = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(MainActivity.EXTRA_FREESTYLE_CHECKIN, true)
            }
            val openPi = PendingIntent.getActivity(
                context, 824612, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val text = if (startLabel.isNotBlank()) {
                "Started $startLabel ($elapsedLabel total) — Tap to log & continue from now."
            } else {
                "$elapsedLabel elapsed — Tap to log activities & continue."
            }
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.notify(
                FreestyleTimerStore.CHECKIN_NOTIFICATION_ID,
                NotificationCompat.Builder(context, ReminderScheduler.CHANNEL_FLASH)
                    .setSmallIcon(R.drawable.ic_luma_notification)
                    .setColor(palette.accentArgb)
                    .setSubText("Freestyle • $elapsedLabel")
                    .setContentTitle("Freestyle Check-In • $elapsedLabel")
                    .setContentText(text)
                    .setWhen((now - elapsedMs).coerceAtLeast(0L))
                    .setShowWhen(true)
                    .setUsesChronometer(clock.isRunning)
                    .setPriority(NotificationCompat.PRIORITY_MAX)
                    .setCategory(NotificationCompat.CATEGORY_REMINDER)
                    .setAutoCancel(false)
                    .setContentIntent(openPi)
                    .build()
            )
        }

        private fun postTaskFallbackNotificationStatic(context: Context, source: Intent) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) return
            val palette = FlashThemeHelper.resolve(context)
            val eventId = source.getStringExtra(ReminderScheduler.EXTRA_EVENT_ID).orEmpty()
            val title = source.getStringExtra(ReminderScheduler.EXTRA_TITLE).orEmpty().ifBlank { "Scheduled task" }
            val category = source.getStringExtra(ReminderScheduler.EXTRA_CATEGORY).orEmpty()
            val timeText = source.getStringExtra(ReminderScheduler.EXTRA_TIME_TEXT).orEmpty()
            val taskEnd = source.getBooleanExtra(EXTRA_TASK_END, false)
            val snoozeMinutes = source.getIntExtra(ReminderScheduler.EXTRA_SNOOZE_MINUTES, SnoozePolicy.DEFAULT_SNOOZE_MINUTES)
            val durationSeconds = source.getIntExtra(EXTRA_DURATION_SECONDS, FlashInterruptionEngine.DEFAULT_DURATION_SECONDS)
            val priority = source.getStringExtra(EXTRA_PRIORITY) ?: FlashPriorityLevel.NORMAL
            val targetKey = source.getStringExtra(EXTRA_TARGET_KEY) ?: FlashInterruptionEngine.GLOBAL_KEY
            ReminderScheduler.ensureChannels(context)
            val openIntent = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(MainActivity.EXTRA_OPEN_EVENT_ID, eventId)
                putExtra(MainActivity.EXTRA_FLASH_EVENT_ID, eventId)
            }
            val notifId = source.getIntExtra(ReminderScheduler.EXTRA_NOTIFICATION_ID, 824613)
            val openPi = PendingIntent.getActivity(
                context, notifId, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val fullScreenPi = FlashPopupActivity.pendingIntent(
                context = context,
                eventId = eventId,
                title = title,
                category = category,
                timeText = timeText,
                notifId = notifId,
                taskEnd = taskEnd,
                snoozeMinutes = snoozeMinutes,
                durationSeconds = durationSeconds,
                priority = priority,
                targetKey = targetKey
            )
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.notify(
                notifId,
                NotificationCompat.Builder(context, ReminderScheduler.CHANNEL_FLASH)
                    .setSmallIcon(R.drawable.ic_luma_notification)
                    .setColor(palette.accentArgb)
                    .setSubText(if (taskEnd) "Session Check" else "Flash Alert")
                    .setContentTitle(title)
                    .setContentText("Tap to open in Luma.")
                    .setPriority(NotificationCompat.PRIORITY_MAX)
                    .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                    .setCategory(NotificationCompat.CATEGORY_ALARM)
                    .setAutoCancel(true)
                    .setContentIntent(openPi)
                    .setFullScreenIntent(fullScreenPi, true)
                    .build()
            )
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || !Settings.canDrawOverlays(this)) {
            val source = intent ?: Intent()
            if (source.getBooleanExtra(EXTRA_FREESTYLE_CHECKIN, false)) {
                postFreestyleNotificationStatic(this)
            } else {
                postTaskFallbackNotificationStatic(this, source)
            }
            stopSelf()
            return START_NOT_STICKY
        }
        ensureChannel()
        val palette = FlashThemeHelper.resolve(this)
        runCatching {
            startForeground(
                824620,
                NotificationCompat.Builder(this, "luma_overlay_service")
                    .setSmallIcon(R.drawable.ic_luma_notification)
                    .setColor(palette.accentArgb)
                    .setContentTitle("Luma Flash")
                    .setContentText("Scheduled alert active")
                    .setOngoing(true)
                    .build()
            )
        }.onFailure {
            val source = intent ?: Intent()
            if (source.getBooleanExtra(EXTRA_FREESTYLE_CHECKIN, false)) {
                postFreestyleNotificationStatic(this)
            } else {
                postTaskFallbackNotificationStatic(this, source)
            }
            stopSelf(startId)
            return START_NOT_STICKY
        }

        val source = intent ?: Intent()
        if (source.getBooleanExtra(EXTRA_FREESTYLE_CHECKIN, false)) {
            if (!showFreestyleOverlay()) {
                postFreestyleNotificationStatic(this)
                stopSelf(startId)
                return START_NOT_STICKY
            }
        } else {
            if (!showOverlay(source)) {
                postTaskFallbackNotificationStatic(this, source)
                stopSelf(startId)
                return START_NOT_STICKY
            }
        }
        return START_NOT_STICKY
    }

    private fun showOverlay(source: Intent): Boolean {
        removeOverlay()
        val palette = FlashThemeHelper.resolve(this)
        val dp = { v: Int -> FlashThemeHelper.dp(this, v) }

        val eventId = source.getStringExtra(ReminderScheduler.EXTRA_EVENT_ID).orEmpty()
        val title = source.getStringExtra(ReminderScheduler.EXTRA_TITLE).orEmpty().ifBlank { "Scheduled task" }
        val category = source.getStringExtra(ReminderScheduler.EXTRA_CATEGORY).orEmpty()
        val useFlash = source.getBooleanExtra(EXTRA_FLASH_EFFECT, source.getBooleanExtra(ReminderScheduler.EXTRA_USE_FLASH, true))
        val taskEnd = source.getBooleanExtra(EXTRA_TASK_END, false)
        val timeText = source.getStringExtra(ReminderScheduler.EXTRA_TIME_TEXT).orEmpty()
        val notifId = source.getIntExtra(ReminderScheduler.EXTRA_NOTIFICATION_ID, 10001)
        val snoozeMinutes = source.getIntExtra(
            ReminderScheduler.EXTRA_SNOOZE_MINUTES,
            SnoozePolicy.DEFAULT_SNOOZE_MINUTES
        ).coerceIn(1, 60)
        val durationSeconds = FlashInterruptionEngine.clampDurationSeconds(
            source.getIntExtra(EXTRA_DURATION_SECONDS, FlashInterruptionEngine.DEFAULT_DURATION_SECONDS)
        )
        val priority = source.getStringExtra(EXTRA_PRIORITY) ?: FlashPriorityLevel.NORMAL
        val targetKey = source.getStringExtra(EXTRA_TARGET_KEY) ?: FlashInterruptionEngine.GLOBAL_KEY
        val playAudioDirectly = source.getBooleanExtra(EXTRA_PLAY_AUDIO_DIRECTLY, false)
        val soundEnabled = source.getBooleanExtra(EXTRA_SOUND_ENABLED, true)
        val readAloudEnabled = source.getBooleanExtra(EXTRA_READ_ALOUD_ENABLED, false)
        val vibrateEnabled = source.getBooleanExtra(EXTRA_VIBRATE_ENABLED, true)

        val isBytewise = category == EventCategory.BYTEWISE.name || eventId.startsWith("bw_plan_")
        val categoryLabel = EventCategory.fromNameOrDefault(category).label
        currentStartMs = System.currentTimeMillis()

        val root = FrameLayout(this).apply {
            if (taskEnd) {
                setBackgroundColor(palette.scrimArgb)
                setPadding(dp(18), dp(48), dp(18), dp(48))
            } else {
                setBackgroundColor(Color.TRANSPARENT)
                setPadding(dp(14), dp(10), dp(14), dp(10))
            }
        }

        val normalStroke = if (priority == FlashPriorityLevel.CRITICAL || priority == FlashPriorityLevel.HIGH) {
            palette.accentArgb
        } else {
            palette.borderArgb
        }
        val strokeWidth = if (priority == FlashPriorityLevel.CRITICAL) dp(2).coerceAtLeast(2) else dp(1).coerceAtLeast(1)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(18))
            background = FlashThemeHelper.roundedDrawable(
                fillArgb = palette.cardBgArgb,
                cornerRadiusPx = dp(24).toFloat(),
                strokeArgb = normalStroke,
                strokeWidthPx = strokeWidth
            )
            elevation = dp(12).toFloat()
        }

        // Top eyebrow row: subtle accent pill + priority + time badge + live countdown pill
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val eyebrowPill = TextView(this).apply {
            val priorityPrefix = if (priority == FlashPriorityLevel.CRITICAL || priority == FlashPriorityLevel.HIGH) {
                "${priority} • "
            } else ""
            text = priorityPrefix + when {
                isBytewise && taskEnd -> "BYTEWISE CHECK"
                isBytewise -> "BYTEWISE"
                taskEnd -> "SESSION CHECK"
                else -> categoryLabel.uppercase()
            }
            textSize = 11f
            letterSpacing = 0.08f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(palette.accentArgb)
            background = FlashThemeHelper.roundedDrawable(palette.accentSoftBgArgb, dp(10).toFloat())
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }
        topRow.addView(eyebrowPill)

        val spacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        }
        topRow.addView(spacer)

        if (timeText.isNotBlank()) {
            topRow.addView(TextView(this).apply {
                text = timeText
                textSize = 11.5f
                typeface = Typeface.MONOSPACE
                setTextColor(palette.secondaryTextArgb)
                setPadding(0, 0, dp(8), 0)
            })
        }

        val countdownView = TextView(this).apply {
            text = FlashInterruptionEngine.formatDurationLabel(durationSeconds)
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(palette.accentArgb)
            background = FlashThemeHelper.roundedDrawable(
                palette.cardSoftBgArgb,
                dp(8).toFloat(),
                palette.borderArgb,
                dp(1).coerceAtLeast(1)
            )
            setPadding(dp(8), dp(3), dp(8), dp(3))
        }
        topRow.addView(countdownView)
        card.addView(topRow)

        card.addView(TextView(this).apply {
            text = title
            setTextColor(palette.primaryTextArgb)
            textSize = if (taskEnd) 23f else 20f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setPadding(0, dp(12), 0, dp(4))
        })

        card.addView(TextView(this).apply {
            text = when {
                isBytewise && taskEnd -> "Time limit reached. Record Completed, Missed (-5 pts), or Snooze +${snoozeMinutes}m (-2 pts)."
                taskEnd -> "Time is up. Did you finish this block?"
                else -> "Starting now. Snooze shifts schedule +${snoozeMinutes}m (-2 pts)."
            }
            setTextColor(palette.secondaryTextArgb)
            textSize = 13.5f
            setPadding(0, dp(2), 0, dp(14))
        })

        card.addView(View(this).apply {
            setBackgroundColor(palette.borderArgb)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1).coerceAtLeast(1)).apply {
                bottomMargin = dp(14)
            }
        })

        fun recordFlashOutcome(outcome: String) {
            val elapsed = (((System.currentTimeMillis() - currentStartMs) / 1000L).toInt()).coerceIn(0, durationSeconds)
            FlashInterruptionEngine.clearActiveOverlayLock(this@FlashOverlayService)
            val log = FlashInterruptionLogEntity(
                id = UUID.randomUUID().toString(),
                eventId = eventId,
                targetKey = targetKey,
                title = title,
                category = category.ifBlank { EventCategory.CUSTOM.name },
                outcome = outcome,
                durationSeconds = durationSeconds,
                elapsedSeconds = elapsed,
                triggeredAt = currentStartMs,
                respondedAt = System.currentTimeMillis(),
                dateIso = LocalDate.now(LumaTime.zone()).toString()
            )
            CoroutineScope(Dispatchers.IO).launch {
                runCatching { LumaDatabase.getInstance(this@FlashOverlayService).flashInterruptionDao().insertLog(log) }
            }
        }

        fun sendAction(action: String, outcome: String) {
            recordFlashOutcome(outcome)
            val broadcast = Intent(this@FlashOverlayService, ReminderReceiver::class.java).apply {
                this.action = action
                putExtra(ReminderScheduler.EXTRA_EVENT_ID, eventId)
                putExtra(ReminderScheduler.EXTRA_TITLE, title)
                putExtra(ReminderScheduler.EXTRA_CATEGORY, category)
                putExtra(ReminderScheduler.EXTRA_TIME_TEXT, timeText)
                putExtra(ReminderScheduler.EXTRA_USE_FLASH, useFlash)
                putExtra(ReminderScheduler.EXTRA_SNOOZE_MINUTES, snoozeMinutes)
                putExtra(ReminderScheduler.EXTRA_NOTIFICATION_ID, notifId)
            }
            sendBroadcast(broadcast)
            AlarmPlayer.stopAll()
            stopSelf()
        }

        val primaryRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        if (taskEnd) {
            val btnCompleted = FlashThemeHelper.createMinimalButton(
                this, palette, "Completed", FlashThemeHelper.ButtonStyle.PRIMARY
            ) { sendAction(ReminderScheduler.ACTION_TASK_YES, FlashOutcome.ACKNOWLEDGED) }
            val btnNotCompleted = FlashThemeHelper.createMinimalButton(
                this, palette, "Not Done", FlashThemeHelper.ButtonStyle.OUTLINE
            ) { sendAction(ReminderScheduler.ACTION_TASK_NO, FlashOutcome.DISMISSED) }
            primaryRow.addView(btnCompleted, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(8) })
            primaryRow.addView(btnNotCompleted, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            card.addView(primaryRow)

            val btnSnooze = FlashThemeHelper.createMinimalButton(
                this, palette, "Snooze ${snoozeMinutes}m (-2 pts)", FlashThemeHelper.ButtonStyle.TONAL
            ) { sendAction(ReminderScheduler.ACTION_TASK_SNOOZE, FlashOutcome.SNOOZED) }
            card.addView(btnSnooze, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
            })
        } else {
            val btnDone = FlashThemeHelper.createMinimalButton(
                this, palette, "Done", FlashThemeHelper.ButtonStyle.PRIMARY
            ) { sendAction(ReminderScheduler.ACTION_MARK_DONE, FlashOutcome.ACKNOWLEDGED) }
            val btnDismiss = FlashThemeHelper.createMinimalButton(
                this, palette, "Dismiss", FlashThemeHelper.ButtonStyle.OUTLINE
            ) { sendAction(ReminderScheduler.ACTION_DISMISS, FlashOutcome.DISMISSED) }
            primaryRow.addView(btnDone, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(8) })
            primaryRow.addView(btnDismiss, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            card.addView(primaryRow)

            val btnSnooze = FlashThemeHelper.createMinimalButton(
                this, palette, "Snooze ${snoozeMinutes}m (-2 pts)", FlashThemeHelper.ButtonStyle.TONAL
            ) { sendAction(ReminderScheduler.ACTION_SNOOZE, FlashOutcome.SNOOZED) }
            card.addView(btnSnooze, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
            })
        }

        val cardLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            if (taskEnd) Gravity.CENTER else Gravity.TOP
        )
        root.addView(card, cardLp)

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            if (taskEnd) WindowManager.LayoutParams.MATCH_PARENT else WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = if (taskEnd) Gravity.CENTER else Gravity.TOP
            y = if (taskEnd) 0 else dp(44)
        }
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        overlay = root
        val added = runCatching { windowManager?.addView(root, params); true }.getOrDefault(false)
        if (!added) {
            overlay = null
            windowManager = null
            return false
        }

        if (playAudioDirectly) {
            when {
                readAloudEnabled -> AlarmPlayer.play(this, AlarmPlayer.MODE_READ_ALOUD, "", title)
                soundEnabled -> AlarmPlayer.play(this, AlarmPlayer.MODE_TONE, "", title)
                vibrateEnabled -> AlarmPlayer.play(this, AlarmPlayer.MODE_VIBRATE_ONLY, "", title)
            }
        }

        // Start ticking 1s countdown & timed auto-dismiss for exact 5s/10s/15s/30s/custom duration
        var remaining = durationSeconds
        val ticker = object : Runnable {
            override fun run() {
                remaining -= 1
                if (remaining > 0) {
                    countdownView.text = FlashInterruptionEngine.formatDurationLabel(remaining)
                    handler.postDelayed(this, 1000L)
                } else {
                    countdownView.text = "0s"
                    if (taskEnd && eventId.isNotBlank()) {
                        FlashExcuse.markUnanswered(this@FlashOverlayService, eventId)
                    }
                    recordFlashOutcome(FlashOutcome.AUTO_CLOSED)
                    removeOverlay()
                    stopSelf()
                }
            }
        }
        countdownRunnable = ticker
        handler.postDelayed(ticker, 1000L)
        handler.postDelayed(hideOverlay, durationSeconds * 1000L + 250L)

        // Subtle pulse outline when flash effect is enabled
        if (useFlash) {
            var accentPhase = true
            val pulser = object : Runnable {
                override fun run() {
                    if (overlay == null) return
                    accentPhase = !accentPhase
                    val pulseStroke = if (accentPhase) palette.accentArgb else palette.borderArgb
                    card.background = FlashThemeHelper.roundedDrawable(
                        fillArgb = palette.cardBgArgb,
                        cornerRadiusPx = dp(24).toFloat(),
                        strokeArgb = pulseStroke,
                        strokeWidthPx = if (accentPhase) dp(2).coerceAtLeast(2) else dp(1).coerceAtLeast(1)
                    )
                    handler.postDelayed(this, 850L)
                }
            }
            pulseRunnable = pulser
            handler.postDelayed(pulser, 850L)
        }

        return true
    }

    private data class FreestyleInputRow(
        val type: Spinner,
        val title: EditText,
        val minutes: EditText,
        val apps: EditText,
        val container: LinearLayout
    )

    private fun showFreestyleOverlay(): Boolean {
        removeOverlay()
        val palette = FlashThemeHelper.resolve(this)
        val dp = { v: Int -> FlashThemeHelper.dp(this, v) }
        val openNow = System.currentTimeMillis()
        val activeClock = FreestyleTimerStore.read(this)
        val elapsedMs = if (activeClock.isActive) activeClock.elapsedMs(openNow) else 60 * 60_000L
        val fetchedTotalMinutes = if (activeClock.isActive) {
            activeClock.elapsedMinutes(openNow).coerceAtLeast(1)
        } else {
            60
        }
        val elapsedLabel = FreestyleTimerStore.formatElapsedShort(elapsedMs)
        val startClockText = FreestyleTimerStore.formatStartClock(this, activeClock.sessionStartMs)

        val scrim = FrameLayout(this).apply {
            setBackgroundColor(palette.scrimArgb)
            setPadding(dp(16), dp(46), dp(16), dp(46))
        }

        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(18))
            background = FlashThemeHelper.roundedDrawable(
                fillArgb = palette.cardBgArgb,
                cornerRadiusPx = dp(24).toFloat(),
                strokeArgb = palette.borderArgb,
                strokeWidthPx = dp(1).coerceAtLeast(1)
            )
            elevation = dp(12).toFloat()
        }

        outer.addView(TextView(this).apply {
            text = if (startClockText.isNotBlank()) {
                "FREESTYLE CHECK-IN • STARTED $startClockText"
            } else {
                "FREESTYLE CHECK-IN"
            }
            textSize = 11f
            letterSpacing = 0.08f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(palette.accentArgb)
        })
        outer.addView(TextView(this).apply {
            text = "Log $elapsedLabel ($fetchedTotalMinutes min)"
            setTextColor(palette.primaryTextArgb)
            textSize = 21f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setPadding(0, dp(6), 0, dp(4))
        })
        outer.addView(TextView(this).apply {
            text = "Split your total time across categories below. Timer restarts from now when saved."
            setTextColor(palette.secondaryTextArgb)
            textSize = 13f
            setPadding(0, 0, 0, dp(8))
        })

        val allocationSummaryView = TextView(this).apply {
            textSize = 12f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(palette.accentArgb)
            setPadding(0, 0, 0, dp(10))
        }
        outer.addView(allocationSummaryView)

        val scroll = ScrollView(this)
        val rowsHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(rowsHost)
        outer.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val rows = mutableListOf<FreestyleInputRow>()
        val labels = FreestyleActivityType.entries.map { it.label }

        fun updateAllocationBanner() {
            val allocated = rows.sumOf { it.minutes.text.toString().toIntOrNull() ?: 0 }
            val remaining = fetchedTotalMinutes - allocated
            allocationSummaryView.text = when {
                remaining > 0 -> "Allocated: ${allocated}m / ${fetchedTotalMinutes}m • Remaining: ${remaining}m"
                remaining == 0 -> "Allocated: ${allocated}m / ${fetchedTotalMinutes}m • Full time assigned"
                else -> "Allocated: ${allocated}m / ${fetchedTotalMinutes}m • +${-remaining}m extra"
            }
        }

        fun addRow(defaultType: FreestyleActivityType = FreestyleActivityType.LEARNING, defaultMinutes: String = "0") {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = FlashThemeHelper.roundedDrawable(
                    palette.cardSoftBgArgb, dp(14).toFloat(), palette.borderArgb, dp(1).coerceAtLeast(1)
                )
            }
            val spinner = Spinner(this).apply {
                adapter = ArrayAdapter(this@FlashOverlayService, android.R.layout.simple_spinner_item, labels).also {
                    it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
                }
                setSelection(FreestyleActivityType.entries.indexOf(defaultType).coerceAtLeast(0))
            }
            val titleInput = EditText(this).apply {
                hint = "Activity name (optional)"
                setSingleLine(true)
                setTextColor(palette.primaryTextArgb)
                setHintTextColor(palette.secondaryTextArgb)
                setPadding(dp(8), dp(8), dp(8), dp(8))
            }
            val minutesInput = EditText(this).apply {
                hint = "Minutes"
                setSingleLine(true)
                inputType = android.text.InputType.TYPE_CLASS_NUMBER
                setText(defaultMinutes)
                setTextColor(palette.primaryTextArgb)
                setHintTextColor(palette.secondaryTextArgb)
                setPadding(dp(8), dp(8), dp(8), dp(8))
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                    override fun afterTextChanged(s: Editable?) {
                        updateAllocationBanner()
                    }
                })
            }
            val appsInput = EditText(this).apply {
                hint = "Apps used (e.g. Instagram, YouTube)"
                setSingleLine(true)
                setTextColor(palette.primaryTextArgb)
                setHintTextColor(palette.secondaryTextArgb)
                setPadding(dp(8), dp(8), dp(8), dp(8))
                visibility = if (FreestyleAppTrackingPolicy.supportsApps(defaultType)) View.VISIBLE else View.GONE
            }
            spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    val chosen = FreestyleActivityType.entries.getOrElse(position) { FreestyleActivityType.CUSTOM }
                    if (FreestyleAppTrackingPolicy.supportsApps(chosen)) {
                        appsInput.visibility = View.VISIBLE
                    } else {
                        appsInput.visibility = View.GONE
                        appsInput.setText("")
                    }
                }
                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            }
            card.addView(spinner)
            card.addView(titleInput)
            card.addView(minutesInput)
            card.addView(appsInput)

            val rowRef = FreestyleInputRow(spinner, titleInput, minutesInput, appsInput, card)
            if (rows.isNotEmpty()) {
                val removeBtn = FlashThemeHelper.createMinimalButton(
                    this, palette, "Remove", FlashThemeHelper.ButtonStyle.OUTLINE
                ) {
                    rows.remove(rowRef)
                    rowsHost.removeView(card)
                    updateAllocationBanner()
                }
                card.addView(removeBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(4)
                })
            }

            rowsHost.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
            rows.add(rowRef)
            updateAllocationBanner()
        }
        addRow(defaultType = FreestyleActivityType.LEARNING, defaultMinutes = fetchedTotalMinutes.toString())

        val addBtn = FlashThemeHelper.createMinimalButton(
            this, palette, "+ Add another activity", FlashThemeHelper.ButtonStyle.TONAL
        ) {
            if (rows.size < 12) {
                val allocated = rows.sumOf { it.minutes.text.toString().toIntOrNull() ?: 0 }
                val remaining = (fetchedTotalMinutes - allocated).coerceAtLeast(0)
                addRow(FreestyleActivityType.PERSONAL, remaining.toString())
            } else {
                Toast.makeText(this@FlashOverlayService, "You can add up to 12 activities per check-in.", Toast.LENGTH_SHORT).show()
            }
        }
        outer.addView(addBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8)
            bottomMargin = dp(10)
        })

        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END }
        val dismissBtn = FlashThemeHelper.createMinimalButton(
            this, palette, "Dismiss", FlashThemeHelper.ButtonStyle.OUTLINE
        ) { stopSelf() }
        lateinit var saveBtn: android.widget.Button
        saveBtn = FlashThemeHelper.createMinimalButton(
            this, palette, "Save & Continue", FlashThemeHelper.ButtonStyle.PRIMARY
        ) {
            val parsed = rows.mapNotNull { row ->
                val mins = row.minutes.text.toString().toIntOrNull() ?: 0
                val chosenType = FreestyleActivityType.entries.getOrElse(row.type.selectedItemPosition) { FreestyleActivityType.CUSTOM }
                val cleanApps = if (FreestyleAppTrackingPolicy.supportsApps(chosenType)) {
                    FreestyleAppCodec.fromUserText(row.apps.text.toString(), mins)
                } else ""
                if (mins <= 0) null else FreestyleSplitInput(
                    activityType = chosenType,
                    title = row.title.text.toString().trim(),
                    minutes = mins,
                    appsCsv = cleanApps
                )
            }
            val total = parsed.sumOf { it.minutes }
            val maxAllowed = maxOf(fetchedTotalMinutes + 15, 60)
            if (parsed.isEmpty()) {
                Toast.makeText(this, "Enter at least one activity with positive minutes.", Toast.LENGTH_LONG).show()
                return@createMinimalButton
            }
            if (activeClock.isActive && total > maxAllowed) {
                Toast.makeText(this, "Total (${total}m) exceeds active elapsed time (${fetchedTotalMinutes}m).", Toast.LENGTH_LONG).show()
                return@createMinimalButton
            }
            saveBtn.isEnabled = false
            val saveNow = System.currentTimeMillis()
            val logs = FreestyleTimelinePlanner.buildSplitLogs(
                splits = parsed,
                nowMs = saveNow,
                sessionStartMs = activeClock.sessionStartMs,
                anchorAtSessionStart = false,
                notes = "Freestyle check-in"
            )
            CoroutineScope(Dispatchers.IO).launch {
                val result = runCatching {
                    val dao = LumaDatabase.getInstance(this@FlashOverlayService).freestyleLogDao()
                    dao.upsertAll(logs)
                    if (activeClock.isActive) {
                        FreestyleTimerStore.checkpointAfterLog(this@FlashOverlayService, saveNow)
                        LumaPreferences(this@FlashOverlayService).checkpointFreestyle(saveNow)
                    } else {
                        FreestyleTimerStore.cancelCheckInNotification(this@FlashOverlayService)
                    }
                    LumaWidgetUpdater.refreshAll(this@FlashOverlayService)
                }
                Handler(Looper.getMainLooper()).post {
                    if (result.isSuccess) {
                        Toast.makeText(this@FlashOverlayService, "Logged ${total}m • Timer restarted from now.", Toast.LENGTH_SHORT).show()
                        stopSelf()
                    } else {
                        saveBtn.isEnabled = true
                        Toast.makeText(this@FlashOverlayService, "Could not save check-in. Please try again.", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
        actions.addView(dismissBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(8) })
        actions.addView(saveBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        outer.addView(actions)

        scrim.addView(outer, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            type,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_DIM_BEHIND,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
            dimAmount = 0.65f
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        overlay = scrim
        val added = runCatching { windowManager?.addView(scrim, params); true }.getOrDefault(false)
        if (!added) {
            overlay = null
            windowManager = null
        }
        return added
    }

    private fun removeOverlay() {
        handler.removeCallbacks(hideOverlay)
        countdownRunnable?.let { handler.removeCallbacks(it) }
        countdownRunnable = null
        pulseRunnable?.let { handler.removeCallbacks(it) }
        pulseRunnable = null
        overlay?.let { runCatching { windowManager?.removeView(it) } }
        overlay = null
        FlashInterruptionEngine.clearActiveOverlayLock(this)
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel("luma_overlay_service", "Luma overlay", NotificationManager.IMPORTANCE_LOW))
        }
    }

    override fun onDestroy() {
        removeOverlay()
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        super.onDestroy()
    }
}

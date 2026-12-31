package io.github.impostor343.luma.reminders

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import io.github.impostor343.luma.MainActivity
import io.github.impostor343.luma.data.db.FlashInterruptionLogEntity
import io.github.impostor343.luma.data.db.FlashOutcome
import io.github.impostor343.luma.data.db.FlashPriorityLevel
import io.github.impostor343.luma.data.db.LumaDatabase
import io.github.impostor343.luma.data.model.EventCategory
import io.github.impostor343.luma.data.prefs.LumaPreferences
import io.github.impostor343.luma.domain.FlashInterruptionEngine
import io.github.impostor343.luma.domain.LumaTime
import io.github.impostor343.luma.domain.SnoozePolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

/**
 * Minimalist app-themed full-screen flash used when the screen is OFF or locked.
 * Wakes the display, renders over the lock screen, and stays visible for the configured
 * Flash Interruption duration (default 5s) with live countdown and quick actions.
 */
class FlashPopupActivity : ComponentActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private var countdownRunnable: Runnable? = null
    private var pulseRunnable: Runnable? = null
    private var startMs: Long = 0L

    private val autoHide = Runnable {
        val eid = intent.getStringExtra(ReminderScheduler.EXTRA_EVENT_ID).orEmpty()
        val isTaskEnd = intent.getBooleanExtra(EXTRA_TASK_END, false)
        if (isTaskEnd && eid.isNotBlank()) {
            FlashExcuse.markUnanswered(this, eid)
        }
        AlarmPlayer.stopAll()
        logOutcome(FlashOutcome.AUTO_CLOSED)
        FlashInterruptionEngine.clearActiveOverlayLock(this)
        finish()
    }

    companion object {
        const val EXTRA_TASK_END = "luma_popup_task_end"
        const val EXTRA_DURATION_SECONDS = "luma_popup_duration_seconds"
        const val EXTRA_PRIORITY = "luma_popup_priority"
        const val EXTRA_TARGET_KEY = "luma_popup_target_key"
        const val EXTRA_FLASH_EFFECT = "luma_popup_flash_effect"
        const val FREESTYLE_CHECKIN_EVENT_ID = "freestyle_checkin"

        fun launchIntent(
            context: Context,
            eventId: String,
            title: String,
            category: String,
            timeText: String,
            notifId: Int,
            taskEnd: Boolean,
            snoozeMinutes: Int = SnoozePolicy.DEFAULT_SNOOZE_MINUTES,
            durationSeconds: Int = FlashInterruptionEngine.DEFAULT_DURATION_SECONDS,
            priority: String = FlashPriorityLevel.NORMAL,
            targetKey: String = FlashInterruptionEngine.GLOBAL_KEY,
            useFlash: Boolean = true
        ): Intent = Intent(context, FlashPopupActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            )
            putExtra(ReminderScheduler.EXTRA_EVENT_ID, eventId)
            putExtra(ReminderScheduler.EXTRA_TITLE, title)
            putExtra(ReminderScheduler.EXTRA_CATEGORY, category)
            putExtra(ReminderScheduler.EXTRA_TIME_TEXT, timeText)
            putExtra(ReminderScheduler.EXTRA_NOTIFICATION_ID, notifId)
            putExtra(ReminderScheduler.EXTRA_SNOOZE_MINUTES, snoozeMinutes)
            putExtra(EXTRA_TASK_END, taskEnd)
            putExtra(EXTRA_DURATION_SECONDS, FlashInterruptionEngine.clampDurationSeconds(durationSeconds))
            putExtra(EXTRA_PRIORITY, priority)
            putExtra(EXTRA_TARGET_KEY, targetKey)
            putExtra(EXTRA_FLASH_EFFECT, useFlash)
        }

        fun pendingIntent(
            context: Context,
            eventId: String,
            title: String,
            category: String,
            timeText: String,
            notifId: Int,
            taskEnd: Boolean,
            snoozeMinutes: Int = SnoozePolicy.DEFAULT_SNOOZE_MINUTES,
            durationSeconds: Int = FlashInterruptionEngine.DEFAULT_DURATION_SECONDS,
            priority: String = FlashPriorityLevel.NORMAL,
            targetKey: String = FlashInterruptionEngine.GLOBAL_KEY,
            useFlash: Boolean = true
        ): PendingIntent {
            val intent = launchIntent(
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
                targetKey = targetKey,
                useFlash = useFlash
            )
            return PendingIntent.getActivity(
                context, notifId + 5, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val sameNotif = intent.getIntExtra(ReminderScheduler.EXTRA_NOTIFICATION_ID, -1) ==
            this.intent.getIntExtra(ReminderScheduler.EXTRA_NOTIFICATION_ID, -2)
        if (sameNotif && System.currentTimeMillis() - startMs < 2_000L) {
            return
        }
        setIntent(intent)
        recreate()
    }

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startMs = System.currentTimeMillis()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        window.addFlags(
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        )

        val palette = FlashThemeHelper.resolve(this)
        val dp = { v: Int -> FlashThemeHelper.dp(this, v) }
        val prefs = LumaPreferences(this)
        val use24h = prefs.getWidgetPrefBoolean("use_24h_time", false)

        val eventId = intent.getStringExtra(ReminderScheduler.EXTRA_EVENT_ID).orEmpty()
        val title = intent.getStringExtra(ReminderScheduler.EXTRA_TITLE).orEmpty().ifBlank { "Scheduled task" }
        val category = intent.getStringExtra(ReminderScheduler.EXTRA_CATEGORY).orEmpty()
        val timeText = intent.getStringExtra(ReminderScheduler.EXTRA_TIME_TEXT).orEmpty()
        val notifId = intent.getIntExtra(ReminderScheduler.EXTRA_NOTIFICATION_ID, 10001)
        val snoozeMinutes = intent.getIntExtra(
            ReminderScheduler.EXTRA_SNOOZE_MINUTES,
            SnoozePolicy.DEFAULT_SNOOZE_MINUTES
        ).coerceIn(1, 60)
        val taskEnd = intent.getBooleanExtra(EXTRA_TASK_END, false)
        val durationSeconds = FlashInterruptionEngine.clampDurationSeconds(
            intent.getIntExtra(EXTRA_DURATION_SECONDS, FlashInterruptionEngine.DEFAULT_DURATION_SECONDS)
        )
        val priority = intent.getStringExtra(EXTRA_PRIORITY) ?: FlashPriorityLevel.NORMAL
        val useFlash = intent.getBooleanExtra(EXTRA_FLASH_EFFECT, true)
        val isFreestyle = eventId == FREESTYLE_CHECKIN_EVENT_ID
        val isBytewise = category == EventCategory.BYTEWISE.name || eventId.startsWith("bw_plan_")
        val categoryLabel = if (isFreestyle) "FREESTYLE" else EventCategory.fromNameOrDefault(category).label

        val scrim = FrameLayout(this).apply {
            setBackgroundColor(palette.scrimArgb)
            setPadding(dp(20), dp(48), dp(20), dp(48))
        }

        val normalStroke = if (priority == FlashPriorityLevel.CRITICAL || priority == FlashPriorityLevel.HIGH) {
            palette.accentArgb
        } else {
            palette.borderArgb
        }
        val baseStrokeW = if (priority == FlashPriorityLevel.CRITICAL) dp(2).coerceAtLeast(2) else dp(1).coerceAtLeast(1)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(22), dp(22), dp(22), dp(22))
            background = FlashThemeHelper.roundedDrawable(
                fillArgb = palette.cardBgArgb,
                cornerRadiusPx = dp(26).toFloat(),
                strokeArgb = normalStroke,
                strokeWidthPx = baseStrokeW
            )
            elevation = dp(14).toFloat()
            setOnClickListener { openLuma(eventId, taskEnd, notifId) }
        }

        val clockNow = LocalTime.now(LumaTime.zone())
            .format(DateTimeFormatter.ofPattern(if (use24h) "HH:mm" else "h:mm a", Locale.US))
        card.addView(TextView(this).apply {
            text = clockNow
            setTextColor(palette.secondaryTextArgb)
            textSize = 13f
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(10))
        })

        val badgeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        badgeRow.addView(TextView(this).apply {
            val priorityPrefix = if (priority == FlashPriorityLevel.CRITICAL || priority == FlashPriorityLevel.HIGH) {
                "$priority • "
            } else ""
            text = priorityPrefix + when {
                isFreestyle -> "FREESTYLE CHECK-IN"
                isBytewise && taskEnd -> "BYTEWISE SESSION CHECK"
                isBytewise -> "BYTEWISE SESSION"
                taskEnd -> "SESSION CHECK"
                else -> categoryLabel.uppercase(Locale.US)
            }
            textSize = 11f
            letterSpacing = 0.08f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(palette.accentArgb)
            background = FlashThemeHelper.roundedDrawable(palette.accentSoftBgArgb, dp(10).toFloat())
            setPadding(dp(12), dp(5), dp(12), dp(5))
        })

        val countdownPill = TextView(this).apply {
            text = "Closes in ${FlashInterruptionEngine.formatDurationLabel(durationSeconds)}"
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(palette.secondaryTextArgb)
            background = FlashThemeHelper.roundedDrawable(palette.cardSoftBgArgb, dp(10).toFloat(), palette.borderArgb, dp(1).coerceAtLeast(1))
            setPadding(dp(10), dp(5), dp(10), dp(5))
        }
        badgeRow.addView(countdownPill, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            leftMargin = dp(8)
        })
        card.addView(badgeRow)

        card.addView(TextView(this).apply {
            text = title
            setTextColor(palette.primaryTextArgb)
            textSize = 24f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, dp(6))
        })

        if (timeText.isNotBlank()) {
            card.addView(TextView(this).apply {
                text = timeText
                setTextColor(palette.secondaryTextArgb)
                textSize = 14f
                typeface = Typeface.MONOSPACE
                gravity = Gravity.CENTER
            })
        }

        card.addView(TextView(this).apply {
            text = when {
                isFreestyle -> "Tap Open Check-In to log category-wise time & restart timer."
                isBytewise && taskEnd -> "Session time limit reached. Mark Completed, Missed (-5 pts), or Snooze +${snoozeMinutes}m (-2 pts)."
                taskEnd -> "Time is up. Did you complete this block?"
                else -> "Starting now. Tap an action below, or tap the card to open Luma."
            }
            setTextColor(palette.secondaryTextArgb)
            textSize = 13.5f
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(16))
        })

        card.addView(View(this).apply {
            setBackgroundColor(palette.borderArgb)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1).coerceAtLeast(1)).apply {
                bottomMargin = dp(16)
            }
        })

        fun sendAction(action: String, outcome: String) {
            AlarmPlayer.stopAll()
            logOutcome(outcome)
            FlashInterruptionEngine.clearActiveOverlayLock(this@FlashPopupActivity)
            sendBroadcast(Intent(this@FlashPopupActivity, ReminderReceiver::class.java).apply {
                this.action = action
                putExtra(ReminderScheduler.EXTRA_EVENT_ID, eventId)
                putExtra(ReminderScheduler.EXTRA_TITLE, title)
                putExtra(ReminderScheduler.EXTRA_CATEGORY, category)
                putExtra(ReminderScheduler.EXTRA_TIME_TEXT, timeText)
                putExtra(ReminderScheduler.EXTRA_USE_FLASH, true)
                putExtra(ReminderScheduler.EXTRA_SNOOZE_MINUTES, snoozeMinutes)
                putExtra(ReminderScheduler.EXTRA_NOTIFICATION_ID, notifId)
            })
            finish()
        }

        val primaryRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        when {
            isFreestyle -> {
                val btnOpen = FlashThemeHelper.createMinimalButton(
                    this, palette, "Open Check-In", FlashThemeHelper.ButtonStyle.PRIMARY
                ) { openLuma(eventId, taskEnd = false, notifId = notifId) }
                val btnDismiss = FlashThemeHelper.createMinimalButton(
                    this, palette, "Dismiss", FlashThemeHelper.ButtonStyle.OUTLINE
                ) {
                    AlarmPlayer.stopAll()
                    logOutcome(FlashOutcome.DISMISSED)
                    FlashInterruptionEngine.clearActiveOverlayLock(this@FlashPopupActivity)
                    finish()
                }
                primaryRow.addView(btnOpen, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(8) })
                primaryRow.addView(btnDismiss, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                card.addView(primaryRow)
            }
            taskEnd -> {
                val btnCompleted = FlashThemeHelper.createMinimalButton(
                    this, palette, "Completed", FlashThemeHelper.ButtonStyle.PRIMARY
                ) { sendAction(ReminderScheduler.ACTION_TASK_YES, FlashOutcome.ACKNOWLEDGED) }
                val btnNotDone = FlashThemeHelper.createMinimalButton(
                    this, palette, "Not Done", FlashThemeHelper.ButtonStyle.OUTLINE
                ) { sendAction(ReminderScheduler.ACTION_TASK_NO, FlashOutcome.DISMISSED) }
                primaryRow.addView(btnCompleted, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(8) })
                primaryRow.addView(btnNotDone, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                card.addView(primaryRow)

                val btnSnooze = FlashThemeHelper.createMinimalButton(
                    this, palette, "Snooze ${snoozeMinutes}m (-2 pts)", FlashThemeHelper.ButtonStyle.TONAL
                ) { sendAction(ReminderScheduler.ACTION_TASK_SNOOZE, FlashOutcome.SNOOZED) }
                card.addView(btnSnooze, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(10)
                })
            }
            else -> {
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
                    topMargin = dp(10)
                })
            }
        }

        scrim.addView(
            card,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )
        setContentView(scrim)

        var remaining = durationSeconds
        val ticker = object : Runnable {
            override fun run() {
                remaining -= 1
                if (remaining > 0) {
                    countdownPill.text = "Closes in ${FlashInterruptionEngine.formatDurationLabel(remaining)}"
                    handler.postDelayed(this, 1000L)
                } else {
                    countdownPill.text = "Closing..."
                }
            }
        }
        countdownRunnable = ticker
        handler.postDelayed(ticker, 1000L)
        handler.postDelayed(autoHide, durationSeconds * 1000L)

        if (useFlash) {
            var accentPhase = true
            val pulser = object : Runnable {
                override fun run() {
                    if (isFinishing || isDestroyed) return
                    accentPhase = !accentPhase
                    card.background = FlashThemeHelper.roundedDrawable(
                        fillArgb = palette.cardBgArgb,
                        cornerRadiusPx = dp(26).toFloat(),
                        strokeArgb = if (accentPhase) palette.accentArgb else normalStroke,
                        strokeWidthPx = if (accentPhase) dp(2).coerceAtLeast(2) else baseStrokeW
                    )
                    handler.postDelayed(this, 650L)
                }
            }
            pulseRunnable = pulser
            handler.postDelayed(pulser, 650L)
        }
    }

    private fun logOutcome(outcome: String) {
        val eventId = intent.getStringExtra(ReminderScheduler.EXTRA_EVENT_ID).orEmpty()
        val title = intent.getStringExtra(ReminderScheduler.EXTRA_TITLE).orEmpty().ifBlank { "Scheduled task" }
        val category = intent.getStringExtra(ReminderScheduler.EXTRA_CATEGORY).orEmpty().ifBlank { EventCategory.CUSTOM.name }
        val targetKey = intent.getStringExtra(EXTRA_TARGET_KEY) ?: FlashInterruptionEngine.GLOBAL_KEY
        val durationSeconds = FlashInterruptionEngine.clampDurationSeconds(
            intent.getIntExtra(EXTRA_DURATION_SECONDS, FlashInterruptionEngine.DEFAULT_DURATION_SECONDS)
        )
        val elapsed = (((System.currentTimeMillis() - startMs) / 1000L).toInt()).coerceIn(0, durationSeconds)
        val entry = FlashInterruptionLogEntity(
            id = UUID.randomUUID().toString(),
            eventId = eventId,
            targetKey = targetKey,
            title = title,
            category = category,
            outcome = outcome,
            durationSeconds = durationSeconds,
            elapsedSeconds = elapsed,
            triggeredAt = startMs,
            respondedAt = System.currentTimeMillis(),
            dateIso = LocalDate.now(LumaTime.zone()).toString()
        )
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { LumaDatabase.getInstance(applicationContext).flashInterruptionDao().insertLog(entry) }
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(autoHide)
        countdownRunnable?.let { handler.removeCallbacks(it) }
        countdownRunnable = null
        pulseRunnable?.let { handler.removeCallbacks(it) }
        pulseRunnable = null
        AlarmPlayer.stopAll()
        FlashInterruptionEngine.clearActiveOverlayLock(this)
        super.onDestroy()
    }

    private fun openLuma(eventId: String, taskEnd: Boolean, notifId: Int) {
        AlarmPlayer.stopAll()
        logOutcome(FlashOutcome.ACKNOWLEDGED)
        FlashInterruptionEngine.clearActiveOverlayLock(this)
        if (eventId != FREESTYLE_CHECKIN_EVENT_ID) {
            runCatching {
                (getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)?.cancel(notifId)
            }
        }
        runCatching {
            startActivity(Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                if (eventId == FREESTYLE_CHECKIN_EVENT_ID) {
                    putExtra(MainActivity.EXTRA_FREESTYLE_CHECKIN, true)
                } else {
                    putExtra(MainActivity.EXTRA_OPEN_EVENT_ID, eventId)
                    if (taskEnd) putExtra(MainActivity.EXTRA_FLASH_EVENT_ID, eventId)
                }
            })
        }
        finish()
    }
}

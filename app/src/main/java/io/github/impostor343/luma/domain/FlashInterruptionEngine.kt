package io.github.impostor343.luma.domain

import android.content.Context
import io.github.impostor343.luma.data.db.CalendarEventEntity
import io.github.impostor343.luma.data.db.FlashInterruptionConfigEntity
import io.github.impostor343.luma.data.db.FlashPriorityLevel
import io.github.impostor343.luma.data.db.FlashTargetType
import io.github.impostor343.luma.data.db.LumaDatabase
import io.github.impostor343.luma.data.model.EventCategory
import io.github.impostor343.luma.data.model.FreestyleActivityType
import io.github.impostor343.luma.data.model.MainCategory
import io.github.impostor343.luma.data.prefs.LumaPreferences

data class FlashTargetDescriptor(
    val targetKey: String,
    val targetType: String,
    val label: String,
    val subtitle: String,
    val groupBadge: String,
    val config: FlashInterruptionConfigEntity?,
    val effective: ResolvedFlashRule
)

data class ResolvedFlashRule(
    val sourceKey: String,
    val sourceLabel: String,
    val enabled: Boolean,
    val durationSeconds: Int,
    val priority: String,
    val flashEnabled: Boolean,
    val soundEnabled: Boolean,
    val readAloudEnabled: Boolean,
    val vibrateEnabled: Boolean,
    val visualNotificationEnabled: Boolean,
    val cooldownMinutes: Int,
    val allowDuringQuietHours: Boolean,
    val snoozeMinutes: Int,
    val isCustomized: Boolean
)

/**
 * Hierarchical Flash Interruption resolver, target auto-discoverer, and cooldown/overlap guard.
 *
 * Resolution precedence (most specific -> broadest):
 *   1. Task-specific (`TASK_<eventId>`)
 *   2. Custom category / tag (`CUSTOM_<tagKey>`)
 *   3. Subcategory (`CAT_<EventCategory.name>`) or Freestyle (`FREE_<FreestyleActivityType.name>`)
 *   4. Main group (`MAIN_<MainCategory.name>`) or Unplanned (`UNPLANNED_ALL`)
 *   5. Global (`ALL`)
 *   6. Built-in default (`durationSeconds = 5`, respects LumaPreferences master settings)
 */
object FlashInterruptionEngine {
    const val GLOBAL_KEY = "ALL"
    const val UNPLANNED_KEY = "UNPLANNED_ALL"
    const val MIN_DURATION_SECONDS = 5
    const val MAX_DURATION_SECONDS = 600
    const val DEFAULT_DURATION_SECONDS = 5

    val DURATION_PRESETS_SECONDS = listOf(5, 10, 15, 20, 30, 60)
    val COOLDOWN_PRESETS_MINUTES = listOf(0, 1, 3, 5, 15)
    val SNOOZE_PRESETS_MINUTES = listOf(5, 10, 15)

    private const val RUNTIME_PREFS = "luma_flash_runtime"
    private const val KEY_ACTIVE_UNTIL_MS = "active_until_ms"
    private const val KEY_ACTIVE_PRIORITY = "active_priority"
    private const val KEY_ACTIVE_IS_COMPLETION = "active_is_completion"

    fun targetKeyForGlobal(): String = GLOBAL_KEY
    fun targetKeyForUnplanned(): String = UNPLANNED_KEY
    fun targetKeyForMain(main: MainCategory): String = "MAIN_${main.name}"
    fun targetKeyForCategory(cat: EventCategory): String = "CAT_${cat.name}"
    fun targetKeyForFreestyle(type: FreestyleActivityType): String = "FREE_${type.name}"
    fun targetKeyForCustom(name: String): String {
        val clean = name.trim().lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')
        return "CUSTOM_${clean.ifBlank { "custom" }}"
    }
    fun targetKeyForTask(eventId: String): String = "TASK_$eventId"

    fun clampDurationSeconds(seconds: Int): Int =
        seconds.coerceIn(MIN_DURATION_SECONDS, MAX_DURATION_SECONDS)

    fun formatDurationLabel(seconds: Int): String {
        val s = seconds.coerceAtLeast(1)
        return when {
            s < 60 -> "${s}s"
            s % 60 == 0 -> "${s / 60}m"
            else -> "${s / 60}m ${s % 60}s"
        }
    }

    fun defaultConfigForTarget(
        targetKey: String,
        targetType: String,
        targetLabel: String,
        globalFlashEnabled: Boolean = true,
        globalSoundEnabled: Boolean = true,
        globalVibrateEnabled: Boolean = true
    ): FlashInterruptionConfigEntity = FlashInterruptionConfigEntity(
        targetKey = targetKey,
        targetType = targetType,
        targetLabel = targetLabel,
        enabled = globalFlashEnabled,
        durationSeconds = DEFAULT_DURATION_SECONDS,
        priority = FlashPriorityLevel.NORMAL,
        flashEnabled = true,
        soundEnabled = globalSoundEnabled,
        readAloudEnabled = false,
        vibrateEnabled = globalVibrateEnabled,
        visualNotificationEnabled = true,
        cooldownMinutes = 1,
        allowDuringQuietHours = false,
        snoozeMinutes = SnoozePolicy.DEFAULT_SNOOZE_MINUTES,
        updatedAt = System.currentTimeMillis()
    )

    fun resolveFromMap(
        configsByKey: Map<String, FlashInterruptionConfigEntity>,
        event: CalendarEventEntity? = null,
        categoryName: String? = null,
        freestyleType: FreestyleActivityType? = null,
        isUnplanned: Boolean = false,
        globalMasterEnabled: Boolean = true,
        globalSoundEnabled: Boolean = true,
        globalVibrateEnabled: Boolean = true
    ): ResolvedFlashRule {
        val candidateKeys = mutableListOf<String>()

        if (event != null && event.id.isNotBlank()) {
            candidateKeys += targetKeyForTask(event.id)
        }
        val tag = event?.customTag?.trim().orEmpty()
        if (tag.isNotBlank()) {
            candidateKeys += targetKeyForCustom(tag)
        }
        if (freestyleType != null) {
            candidateKeys += targetKeyForFreestyle(freestyleType)
        }
        val resolvedCatName = categoryName?.takeIf { it.isNotBlank() } ?: event?.category
        val cat = resolvedCatName?.let { EventCategory.fromNameOrDefault(it) }
        if (cat != null) {
            candidateKeys += targetKeyForCategory(cat)
            candidateKeys += targetKeyForMain(cat.main)
        }
        if (isUnplanned || freestyleType != null) {
            candidateKeys += targetKeyForUnplanned()
        }
        candidateKeys += targetKeyForGlobal()

        val matched = candidateKeys.firstNotNullOfOrNull { configsByKey[it] }
        val base = matched ?: defaultConfigForTarget(
            targetKey = GLOBAL_KEY,
            targetType = FlashTargetType.GLOBAL,
            targetLabel = "All Alerts",
            globalFlashEnabled = globalMasterEnabled,
            globalSoundEnabled = globalSoundEnabled,
            globalVibrateEnabled = globalVibrateEnabled
        )

        // Global master pause switches off overlays except explicit CRITICAL overrides
        val isCritical = base.priority == FlashPriorityLevel.CRITICAL
        val finalEnabled = if (!globalMasterEnabled && !isCritical) false else base.enabled

        return ResolvedFlashRule(
            sourceKey = base.targetKey,
            sourceLabel = base.targetLabel.ifBlank { "Global Rule" },
            enabled = finalEnabled,
            durationSeconds = clampDurationSeconds(base.durationSeconds),
            priority = base.priority,
            flashEnabled = base.flashEnabled,
            soundEnabled = base.soundEnabled,
            readAloudEnabled = base.readAloudEnabled,
            vibrateEnabled = base.vibrateEnabled,
            visualNotificationEnabled = base.visualNotificationEnabled,
            cooldownMinutes = base.cooldownMinutes.coerceIn(0, 120),
            allowDuringQuietHours = base.allowDuringQuietHours || isCritical,
            snoozeMinutes = base.snoozeMinutes.coerceIn(1, 60),
            isCustomized = matched != null
        )
    }

    suspend fun resolveLive(
        db: LumaDatabase,
        prefs: LumaPreferences,
        event: CalendarEventEntity? = null,
        categoryName: String? = null,
        freestyleType: FreestyleActivityType? = null,
        isUnplanned: Boolean = false
    ): ResolvedFlashRule {
        val configs = runCatching { db.flashInterruptionDao().getConfigsSnapshot() }
            .getOrDefault(emptyList())
            .associateBy { it.targetKey }
        val globalMaster = prefs.getWidgetPrefBoolean("flash_enabled", true)
        val globalSound = prefs.getWidgetPrefBoolean("notif_sound", true)
        val globalVibrate = prefs.getWidgetPrefBoolean("notif_vibrate", true)
        return resolveFromMap(
            configsByKey = configs,
            event = event,
            categoryName = categoryName,
            freestyleType = freestyleType,
            isUnplanned = isUnplanned,
            globalMasterEnabled = globalMaster,
            globalSoundEnabled = globalSound,
            globalVibrateEnabled = globalVibrate
        )
    }

    /**
     * Auto-discovers every controllable Flash Interruption target across the app:
     * Global, Unplanned, Main Categories, Event Subcategories, Freestyle Types, Custom Tags, and Task Overrides.
     */
    fun discoverTargets(
        events: List<CalendarEventEntity>,
        savedConfigs: List<FlashInterruptionConfigEntity>,
        globalMasterEnabled: Boolean = true,
        globalSoundEnabled: Boolean = true,
        globalVibrateEnabled: Boolean = true
    ): List<FlashTargetDescriptor> {
        val configMap = savedConfigs.associateBy { it.targetKey }
        val result = mutableListOf<FlashTargetDescriptor>()

        fun addDescriptor(
            key: String,
            type: String,
            label: String,
            subtitle: String,
            badge: String,
            cat: EventCategory? = null,
            freestyle: FreestyleActivityType? = null,
            event: CalendarEventEntity? = null,
            isUnplanned: Boolean = false
        ) {
            val saved = configMap[key]
            val effective = resolveFromMap(
                configsByKey = configMap,
                event = event,
                categoryName = cat?.name,
                freestyleType = freestyle,
                isUnplanned = isUnplanned,
                globalMasterEnabled = globalMasterEnabled,
                globalSoundEnabled = globalSoundEnabled,
                globalVibrateEnabled = globalVibrateEnabled
            )
            result += FlashTargetDescriptor(
                targetKey = key,
                targetType = type,
                label = label,
                subtitle = subtitle,
                groupBadge = badge,
                config = saved,
                effective = effective
            )
        }

        // 1. Global & Unplanned
        addDescriptor(
            key = GLOBAL_KEY,
            type = FlashTargetType.GLOBAL,
            label = "Global Default",
            subtitle = "Applies to every alert without a stricter rule",
            badge = "Global"
        )
        addDescriptor(
            key = UNPLANNED_KEY,
            type = FlashTargetType.UNPLANNED,
            label = "Unplanned & Freestyle Check-Ins",
            subtitle = "Spontaneous blocks & hourly freestyle check-in flashes",
            badge = "Unplanned",
            isUnplanned = true
        )

        // 2. Main Categories
        MainCategory.entries.forEach { main ->
            addDescriptor(
                key = targetKeyForMain(main),
                type = FlashTargetType.MAIN_CATEGORY,
                label = "${main.label} Group",
                subtitle = "Default for all ${main.label.lowercase()} items",
                badge = "Main",
                cat = EventCategory.inMain(main).firstOrNull()
            )
        }

        // 3. Subcategories (every EventCategory except hidden Diary)
        EventCategory.entries
            .filter { it != EventCategory.DIARY }
            .forEach { cat ->
                addDescriptor(
                    key = targetKeyForCategory(cat),
                    type = FlashTargetType.CATEGORY,
                    label = cat.label,
                    subtitle = "${cat.main.label} • ${cat.reminderGroup.label}",
                    badge = cat.main.label,
                    cat = cat
                )
            }

        // 4. Freestyle Activity Types
        FreestyleActivityType.entries.forEach { ft ->
            addDescriptor(
                key = targetKeyForFreestyle(ft),
                type = FlashTargetType.FREESTYLE,
                label = "Freestyle: ${ft.label}",
                subtitle = "Freestyle timer & focus sessions",
                badge = "Freestyle",
                freestyle = ft,
                isUnplanned = true
            )
        }

        // 5. Auto-discovered Custom Tags from Events & Saved Custom Configs
        val discoveredTags = linkedMapOf<String, String>()
        events.forEach { evt ->
            val tag = evt.customTag.trim()
            if (tag.isNotBlank()) {
                val key = targetKeyForCustom(tag)
                if (!discoveredTags.containsKey(key)) discoveredTags[key] = tag
            }
        }
        savedConfigs.filter { it.targetType == FlashTargetType.CUSTOM_CATEGORY }.forEach { cfg ->
            if (!discoveredTags.containsKey(cfg.targetKey)) {
                discoveredTags[cfg.targetKey] = cfg.targetLabel.ifBlank { cfg.targetKey.removePrefix("CUSTOM_") }
            }
        }
        discoveredTags.forEach { (key, tagLabel) ->
            addDescriptor(
                key = key,
                type = FlashTargetType.CUSTOM_CATEGORY,
                label = "Tag: $tagLabel",
                subtitle = "Custom category / tag override",
                badge = "Custom",
                event = CalendarEventEntity(
                    id = "",
                    title = "",
                    category = EventCategory.CUSTOM.name,
                    dateIso = "",
                    customTag = tagLabel
                )
            )
        }

        // 6. Task-specific overrides
        val eventsById = events.associateBy { it.id }
        savedConfigs.filter { it.targetType == FlashTargetType.TASK }.forEach { cfg ->
            val eventId = cfg.targetKey.removePrefix("TASK_")
            val matchedEvt = eventsById[eventId]
            addDescriptor(
                key = cfg.targetKey,
                type = FlashTargetType.TASK,
                label = matchedEvt?.title?.ifBlank { cfg.targetLabel } ?: cfg.targetLabel.ifBlank { "Task Rule" },
                subtitle = if (matchedEvt != null) {
                    "${matchedEvt.dateIso} • Specific task override"
                } else {
                    "Specific task override"
                },
                badge = "Task",
                event = matchedEvt
            )
        }

        return result
    }

    /**
     * Pure decision helper for separating normal pre-start reminders from start-time flash alerts.
     * - Pre-start reminders NEVER trigger flash unless the user explicitly enabled [reminderUseFlash].
     * - Start-time triggers preserve existing screen-off flash behavior when [flashRuleEnabled] is true.
     */
    fun shouldTriggerFlashForReminder(
        isStartTimeTrigger: Boolean,
        reminderUseFlash: Boolean,
        flashRuleEnabled: Boolean,
        flashRuleFlashEnabled: Boolean,
        respectScreenOff: Boolean,
        screenOn: Boolean
    ): Boolean {
        if (!flashRuleEnabled) return false
        if (respectScreenOff && !screenOn) return false
        return if (isStartTimeTrigger) {
            reminderUseFlash || flashRuleFlashEnabled
        } else {
            reminderUseFlash
        }
    }

    /**
     * Pure collision rule: a task-completion check (ACTION_TASK_END) ALWAYS takes priority over
     * a new task reminder, and a new reminder never interrupts an active completion check.
     */
    fun shouldAllowOverlayCollision(
        incomingIsTaskCompletion: Boolean,
        incomingPriority: String,
        nowMs: Long,
        activeUntilMs: Long,
        activePriority: String,
        activeIsTaskCompletion: Boolean
    ): Boolean {
        if (nowMs >= activeUntilMs) return true
        if (incomingIsTaskCompletion && !activeIsTaskCompletion) return true
        if (activeIsTaskCompletion && !incomingIsTaskCompletion) return false
        val isCritical = incomingPriority == FlashPriorityLevel.CRITICAL
        return isCritical && activePriority != FlashPriorityLevel.CRITICAL
    }

    fun isTaskCompletionActive(
        context: Context,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(RUNTIME_PREFS, Context.MODE_PRIVATE)
        val activeUntil = prefs.getLong(KEY_ACTIVE_UNTIL_MS, 0L)
        return nowMs < activeUntil && prefs.getBoolean(KEY_ACTIVE_IS_COMPLETION, false)
    }

    /**
     * Checks whether a Flash overlay should fire now, preventing overlapping popups
     * and honoring per-rule cooldown minutes (task completion checks win over reminders;
     * CRITICAL bypasses non-critical non-completion locks).
     */
    fun canTriggerFlashOverlay(
        context: Context,
        rule: ResolvedFlashRule,
        nowMs: Long = System.currentTimeMillis(),
        isTaskCompletion: Boolean = false
    ): Boolean {
        if (!rule.enabled) return false
        val prefs = context.applicationContext.getSharedPreferences(RUNTIME_PREFS, Context.MODE_PRIVATE)
        val activeUntil = prefs.getLong(KEY_ACTIVE_UNTIL_MS, 0L)
        val activePriority = prefs.getString(KEY_ACTIVE_PRIORITY, FlashPriorityLevel.NORMAL) ?: FlashPriorityLevel.NORMAL
        val activeIsCompletion = prefs.getBoolean(KEY_ACTIVE_IS_COMPLETION, false)
        if (!shouldAllowOverlayCollision(
                incomingIsTaskCompletion = isTaskCompletion,
                incomingPriority = rule.priority,
                nowMs = nowMs,
                activeUntilMs = activeUntil,
                activePriority = activePriority,
                activeIsTaskCompletion = activeIsCompletion
            )
        ) {
            return false
        }
        val isCritical = rule.priority == FlashPriorityLevel.CRITICAL
        if (rule.cooldownMinutes > 0 && !isCritical && !isTaskCompletion) {
            val lastFired = prefs.getLong("cooldown_${rule.sourceKey}", 0L)
            if (nowMs - lastFired < rule.cooldownMinutes * 60_000L) {
                return false
            }
        }
        return true
    }

    fun markFlashTriggered(
        context: Context,
        rule: ResolvedFlashRule,
        nowMs: Long = System.currentTimeMillis(),
        isTaskCompletion: Boolean = false
    ) {
        val prefs = context.applicationContext.getSharedPreferences(RUNTIME_PREFS, Context.MODE_PRIVATE)
        prefs.edit()
            .putLong(KEY_ACTIVE_UNTIL_MS, nowMs + (rule.durationSeconds.coerceIn(5, 600) * 1000L))
            .putString(KEY_ACTIVE_PRIORITY, rule.priority)
            .putBoolean(KEY_ACTIVE_IS_COMPLETION, isTaskCompletion)
            .putLong("cooldown_${rule.sourceKey}", nowMs)
            .apply()
    }

    fun clearActiveOverlayLock(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(RUNTIME_PREFS, Context.MODE_PRIVATE)
        prefs.edit()
            .putLong(KEY_ACTIVE_UNTIL_MS, 0L)
            .putBoolean(KEY_ACTIVE_IS_COMPLETION, false)
            .apply()
    }

    fun priorityRank(priority: String): Int = when (priority) {
        FlashPriorityLevel.CRITICAL -> 4
        FlashPriorityLevel.HIGH -> 3
        FlashPriorityLevel.NORMAL -> 2
        else -> 1
    }
}

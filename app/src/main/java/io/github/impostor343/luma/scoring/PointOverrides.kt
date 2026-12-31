package io.github.impostor343.luma.scoring

import io.github.impostor343.luma.data.model.EventCategory
import io.github.impostor343.luma.data.model.MainCategory

/**
 * Points and penalty rules the user changed inside the app (Settings > Customize > Points).
 * Pure Kotlin. Empty means every value uses the default in PointRules.
 */
object PointOverrides {
    @Volatile private var values: Map<String, Double> = emptyMap()

    /**
     * Null means default (all scored non-Event, non-Diary categories enabled for skip penalty).
     * Non-null stores the exact set of EventCategory names that incur skip-task penalty.
     */
    @Volatile private var skipPenaltyCategoriesOverride: Set<String>? = null

    /** Goes up every time the overrides change, so cached rate tables know to rebuild. */
    @Volatile var revision: Int = 0
        private set

    fun defaultSkipPenaltyCategories(): Set<EventCategory> =
        EventCategory.entries
            .filter { it.main != MainCategory.EVENT && it.main != MainCategory.REMINDER && it != EventCategory.DIARY }
            .toSet()

    fun set(newValues: Map<String, Double>) {
        values = newValues.toMap()
        revision++
    }

    fun setSingle(key: String, value: Double?) {
        val next = values.toMutableMap()
        if (value == null) next.remove(key) else next[key] = value
        values = next.toMap()
        revision++
    }

    fun snapshot(): Map<String, Double> = values

    fun get(key: String, default: Double): Double = values[key] ?: default

    fun setSkipPenaltyCategories(categories: Set<EventCategory>?) {
        skipPenaltyCategoriesOverride = categories?.map { it.name }?.toSet()
        revision++
    }

    fun setSkipPenaltyCategoryNames(categoryNames: Set<String>?) {
        skipPenaltyCategoriesOverride = categoryNames?.toSet()
        revision++
    }

    fun skipPenaltyCategoriesSnapshot(): Set<EventCategory> {
        val override = skipPenaltyCategoriesOverride ?: return defaultSkipPenaltyCategories()
        return override.mapNotNull { name -> EventCategory.entries.firstOrNull { it.name == name } }.toSet()
    }

    fun hasCustomSkipPenaltyCategories(): Boolean = skipPenaltyCategoriesOverride != null

    fun isSkipPenaltyEnabled(category: EventCategory): Boolean {
        val override = skipPenaltyCategoriesOverride
        return if (override == null) {
            category in defaultSkipPenaltyCategories()
        } else {
            category.name in override
        }
    }
}

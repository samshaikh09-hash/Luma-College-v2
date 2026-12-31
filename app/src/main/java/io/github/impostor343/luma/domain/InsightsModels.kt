package io.github.impostor343.luma.domain

enum class InsightDayStatus {
    SCORED,
    INACTIVE,
    NO_DATA,
    FUTURE
}

data class InsightDrillRecord(
    val id: String,
    val kind: String, // PLANNED, FREESTYLE, BYTEWISE, SLEEP, ALARM, PENALTY
    val title: String,
    val subtitle: String,
    val categoryKey: String,
    val categoryLabel: String,
    val dateIso: String,
    val timeText: String,
    val startMinute: Int,
    val minutes: Int,
    val points: Double,
    val isPositive: Boolean,
    val eventId: String? = null
)

data class HourlyActivityBucket(
    val hour: Int,
    val label: String,
    val shortLabel: String,
    val productiveMinutes: Int,
    val leisureMinutes: Int,
    val wastedMinutes: Int,
    val isFuture: Boolean,
    val netPoints: Double,
    val records: List<InsightDrillRecord>
) {
    val totalActiveMinutes: Int get() = productiveMinutes + leisureMinutes + wastedMinutes
}

data class BlockInsightSummary(
    val blockIndex: Int,
    val label: String,
    val shortLabel: String,
    val percent: Int?,
    val points: Double,
    val isFuture: Boolean,
    val records: List<InsightDrillRecord>
)

data class CategoryInsightBreakdown(
    val key: String,
    val label: String,
    val groupLabel: String,
    val totalCount: Int,
    val completedCount: Int,
    val missedCount: Int,
    val snoozedCount: Int,
    val plannedMinutes: Int,
    val unplannedMinutes: Int,
    val freestyleMinutes: Int,
    val netPoints: Double,
    val completionRatePercent: Int?,
    val avgSessionMinutes: Int,
    val bestActivityTitle: String?,
    val worstActivityTitle: String?,
    val records: List<InsightDrillRecord>
) {
    val totalMinutes: Int get() = plannedMinutes + unplannedMinutes
}

data class SleepAlarmDaySummary(
    val sleepMinutes: Int?,
    val targetMinutes: Int = 480,
    val sleepHeadStartPoints: Double,
    val oversleepPenaltyPoints: Double,
    val alarmStoppedCount: Int,
    val alarmSnoozedCount: Int,
    val alarmMissedCount: Int,
    val alarmLogs: List<InsightDrillRecord>
)

data class InsightFinding(
    val id: String,
    val tag: String,
    val title: String,
    val detail: String,
    val metricBadge: String,
    val tonePositive: Boolean
)

data class DailyInsightsReport(
    val dateIso: String,
    val status: InsightDayStatus,
    val dailyScorePercent: Int?,
    val previousDayScorePercent: Int?,
    val rolling7DayAvgPercent: Int?,
    val earnedPoints: Double,
    val lostPoints: Double,
    val productiveMinutes: Int,
    val plannedMinutes: Int,
    val unplannedMinutes: Int,
    val freestyleMinutes: Int,
    val wastedMinutes: Int,
    val blankHoursCount: Int,
    val completedCount: Int,
    val totalPlannedCount: Int,
    val completionRatePercent: Int?,
    val focusEfficiencyPercent: Int?,
    val hourlyBuckets: List<HourlyActivityBucket>,
    val blockSummaries: List<BlockInsightSummary>,
    val categoryBreakdowns: List<CategoryInsightBreakdown>,
    val sleepAlarm: SleepAlarmDaySummary,
    val topPositiveContributors: List<InsightDrillRecord>,
    val topNegativeDrains: List<InsightDrillRecord>,
    val findings: List<InsightFinding>,
    val allRecords: List<InsightDrillRecord>
)

data class MonthlyHeatmapCell(
    val dateIso: String,
    val dayOfMonth: Int,
    val status: InsightDayStatus,
    val scorePercent: Int?,
    val productiveMinutes: Int,
    val leisureMinutes: Int,
    val wastedMinutes: Int,
    val completedCount: Int,
    val totalPlannedCount: Int
)

data class WeekInsightSummary(
    val weekNumber: Int,
    val dateRangeLabel: String,
    val scoredDays: Int,
    val inactiveDays: Int,
    val avgScorePercent: Int?,
    val deltaFromPrevWeekPercent: Int?,
    val productiveMinutes: Int,
    val wastedMinutes: Int,
    val completionPercent: Int?
)

data class MonthlyCategoryComparison(
    val key: String,
    val label: String,
    val currentMinutes: Int,
    val prevMinutes: Int,
    val currentCompletionPercent: Int?,
    val prevCompletionPercent: Int?,
    val deltaMinutes: Int,
    val deltaCompletionPercent: Int?,
    val currentNetPoints: Double
)

data class MonthlyInsightsReport(
    val yearMonth: String,
    val rangeLabel: String,
    val compareYearMonth: String?,
    val dayCells: List<MonthlyHeatmapCell>,
    val scoredDaysCount: Int,
    val inactiveDaysCount: Int,
    val noDataDaysCount: Int,
    val avgScorePercent: Int?,
    val previousMonthAvgScore: Int?,
    val deltaFromPrevMonth: Int?,
    val bestDay: MonthlyHeatmapCell?,
    val worstDay: MonthlyHeatmapCell?,
    val longestStreak: Int,
    val completionRatePercent: Int?,
    val completedCount: Int,
    val totalPlannedCount: Int,
    val totalProductiveMinutes: Int,
    val totalPlannedMinutes: Int,
    val totalUnplannedMinutes: Int,
    val totalWastedMinutes: Int,
    val weeks: List<WeekInsightSummary>,
    val categoryBreakdowns: List<CategoryInsightBreakdown>,
    val monthComparisons: List<MonthlyCategoryComparison>,
    val hourlyRhythm: List<HourlyActivityBucket>,
    val weekdayAvg: Int?,
    val weekendAvg: Int?,
    val sleepAvgMinutes: Int?,
    val oversleepDaysCount: Int,
    val alarmStoppedTotal: Int,
    val alarmSnoozedTotal: Int,
    val alarmMissedTotal: Int,
    val findings: List<InsightFinding>
)

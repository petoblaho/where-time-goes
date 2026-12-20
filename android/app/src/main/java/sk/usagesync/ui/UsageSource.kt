package sk.usagesync.ui

import sk.usagesync.core.data.HistorySettings
import sk.usagesync.core.tools.AppUsage
import sk.usagesync.core.tools.DailyTotals
import sk.usagesync.core.tools.TopApps
import java.time.LocalDate

/**
 * What the Today screen shows for one day. [updatedAt] is the last collection (epoch ms).
 * [hasData] is false for a day that isn't stored, which is different from a day without use.
 */
data class DayUsage(
    val apps: TopApps,
    val updatedAt: Long?,
    val hasData: Boolean = true,
    /** Only part of the day was collected: today so far, or a day Android had already cut short. */
    val partial: Boolean = false,
    /** Time per local clock hour (0 to 23); empty when hours aren't stored for the day. */
    val hours: Map<Int, Long> = emptyMap(),
    /** The day before's total; null when it has no data or only part of the day. */
    val previousMs: Long? = null,
)

/** The Trends screen: every day of the period, and the apps ranked over it. */
data class Trend(val days: List<LocalDate>, val totals: DailyTotals, val top: TopApps)

/** One app over a period: a value per day (null where nothing was collected). */
data class AppHistory(
    val pkg: String,
    val label: String,
    val days: List<LocalDate>,
    val values: List<Long?>,
    val totalMs: Long,
    val totalLaunches: Int,
    /** Over the complete days with data, unrounded; null if there are none. */
    val averageMs: Double?,
)

/** The screens' view of the database. Every call may throw when the database can't be read. */
interface UsageSource {
    suspend fun day(day: LocalDate, includeSystem: Boolean): DayUsage
    suspend fun trend(end: LocalDate, days: Int): Trend
    suspend fun appHistory(pkg: String, end: LocalDate, days: Int): AppHistory
    suspend fun settings(): SettingsInfo

    /** What history is kept; doesn't need the database. */
    suspend fun history(): HistorySettings

    /** How many stored days [settings] would delete. */
    suspend fun daysToDelete(settings: HistorySettings): Int

    /** Saves [settings] and deletes what they don't keep. */
    suspend fun changeHistory(settings: HistorySettings)

    /** Cheap and never fails: no database involved. */
    fun device(): DeviceInfo
}

/**
 * Joins `daily_totals` (which days have data) with one app's `usage_by_app` rows: a collected
 * day without that app is 0, a day never collected is null.
 */
internal fun appHistory(pkg: String, totals: DailyTotals, usage: AppUsage?): AppHistory {
    val byDay = usage?.days.orEmpty().associateBy { it.day }
    val days = totals.days.map { it.day }
    val values = totals.days.map { d ->
        byDay[d.day]?.foregroundMs ?: if (d.foregroundMs == null) null else 0L
    }
    // Today's partial day is shown but, as in daily_totals, left out of the average.
    val withData = values.filterIndexed { i, _ -> !totals.days[i].partial }.filterNotNull()
    return AppHistory(
        pkg = pkg,
        label = usage?.label ?: pkg,
        days = days,
        values = values,
        totalMs = usage?.totalMs ?: 0L,
        totalLaunches = usage?.totalLaunches ?: 0,
        averageMs = if (withData.isEmpty()) null else withData.sum().toDouble() / withData.size,
    )
}

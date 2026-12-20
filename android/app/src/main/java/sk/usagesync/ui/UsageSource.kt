package sk.usagesync.ui

import sk.usagesync.core.data.AppCategory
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
    /** Each listed app's category; an app missing here is Other. */
    val categories: Map<String, AppCategory> = emptyMap(),
)

/**
 * The Trends screen: every day of the period, and the apps ranked over it. [hours] is the time
 * per clock hour when the period is a single day with stored hours, else empty.
 */
data class Trend(
    val days: List<LocalDate>,
    val totals: DailyTotals,
    val top: TopApps,
    val hours: Map<Int, Long> = emptyMap(),
)

/** One app on one day. [ms] and [launches] are null where nothing was collected. */
data class AppHistoryDay(val day: LocalDate, val ms: Long?, val launches: Int?, val partial: Boolean = false)

/** One app over a period that ends with the day the user was looking at. */
data class AppHistory(
    val pkg: String,
    val label: String,
    /** Every day of the period, oldest first. */
    val days: List<AppHistoryDay>,
    /** Of all apps' time over the last 7 days, as in the app lists. */
    val share: Double,
    /** What the app would be without the user's choice. */
    val automaticCategory: AppCategory = AppCategory.OTHER,
    /** The user's own choice, or null to go by the app. */
    val chosenCategory: AppCategory? = null,
) {
    val category: AppCategory get() = chosenCategory ?: automaticCategory

    private val lastWeek get() = days.takeLast(7)
    val weekMs: Long get() = lastWeek.sumOf { it.ms ?: 0L }

    /** Over the last week's complete days with data, unrounded; null if there are none. */
    val averageMs: Double? get() = lastWeek.filter { !it.partial }.mapNotNull { it.ms }.let { if (it.isEmpty()) null else it.average() }
}

/** The screens' view of the database. Every call may throw when the database can't be read. */
interface UsageSource {
    suspend fun day(day: LocalDate, includeSystem: Boolean): DayUsage
    suspend fun trend(end: LocalDate, days: Int): Trend
    suspend fun appHistory(pkg: String, end: LocalDate, days: Int): AppHistory

    /** The habits of the [days] days up to [end]; see [Insights]. */
    suspend fun insights(end: LocalDate, days: Int): Insights = Insights(emptyList(), emptyList())
    suspend fun settings(): SettingsInfo

    /** What history is kept; doesn't need the database. */
    suspend fun history(): HistorySettings

    /** How many stored days [settings] would delete. */
    suspend fun daysToDelete(settings: HistorySettings): Int

    /** Saves [settings] and deletes what they don't keep. */
    suspend fun changeHistory(settings: HistorySettings)

    /** Saves the user's category for [pkg]; null goes back to automatic. Throws if it can't be saved. */
    suspend fun chooseCategory(pkg: String, category: AppCategory?) {}

    /** Cheap and never fails: no database involved. */
    fun device(): DeviceInfo
}

/**
 * Joins `daily_totals` (which days have data) with one app's `usage_by_app` rows: a collected
 * day without that app is 0, a day never collected is null.
 */
internal fun appHistory(
    pkg: String,
    totals: DailyTotals,
    usage: AppUsage?,
    share: Double,
    automaticCategory: AppCategory = AppCategory.OTHER,
    chosenCategory: AppCategory? = null,
): AppHistory {
    val byDay = usage?.days.orEmpty().associateBy { it.day }
    return AppHistory(
        pkg = pkg,
        label = usage?.label ?: pkg,
        days = totals.days.map { d ->
            val use = byDay[d.day]
            val collected = d.foregroundMs != null
            AppHistoryDay(
                d.day,
                ms = use?.foregroundMs ?: if (collected) 0L else null,
                launches = use?.launches ?: if (collected) 0 else null,
                partial = d.partial,
            )
        },
        share = share,
        automaticCategory = automaticCategory,
        chosenCategory = chosenCategory,
    )
}

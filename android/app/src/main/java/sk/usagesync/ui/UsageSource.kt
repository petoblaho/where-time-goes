package sk.usagesync.ui

import android.net.Uri
import sk.usagesync.core.data.AppCategory
import sk.usagesync.core.data.Category
import sk.usagesync.core.data.HistorySettings
import sk.usagesync.core.data.PausePreferences
import sk.usagesync.core.data.PauseRule
import sk.usagesync.core.data.QuietStep
import sk.usagesync.core.data.TimeBack
import sk.usagesync.core.tools.AppUsage
import sk.usagesync.core.tools.DailyTotals
import sk.usagesync.core.tools.TopApps
import sk.usagesync.summary.SummaryState
import java.time.LocalDate
import java.time.LocalTime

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
    /**
     * For today: the time usually reached by the time of the last collection (see [usualByNow]); null for
     * other days and without enough history per hour.
     */
    val usualByNowMs: Double? = null,
    /** What "Not now" on a pause has kept so far, over all days. */
    val timeBack: TimeBack = TimeBack(),
    /** Each listed app's category; an app missing here is Other. */
    val categories: Map<String, Category> = emptyMap(),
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
    /** The daily average of the same number of days just before; null when too few of them are whole. */
    val previousAverageMs: Double? = null,
)

/** The average, or null when fewer than [MIN_DAYS_FOR_USUAL] whole days have data. */
internal fun DailyTotals.steadyAverageMs(): Double? =
    averageMs.takeIf { days.count { !it.partial && it.foregroundMs != null } >= MIN_DAYS_FOR_USUAL }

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
    val automaticCategory: Category = Category.OTHER,
    /** The user's own choice, or null to go by the app. */
    val chosenCategory: Category? = null,
    /** Every category the app can be put in, built-in and the user's own. */
    val categories: List<Category> = emptyList(),
) {
    val category: Category get() = chosenCategory ?: automaticCategory

    private val lastWeek get() = days.takeLast(7)
    val weekMs: Long get() = lastWeek.sumOf { it.ms ?: 0L }

    /** Over the last week's complete days with data, unrounded; null if there are none. */
    val averageMs: Double? get() = lastWeek.filter { !it.partial }.mapNotNull { it.ms }.let { if (it.isEmpty()) null else it.average() }

    private val wholeWeek get() = lastWeek.filter { !it.partial && it.ms != null && it.launches != null }

    /** Opens a day over the last week's complete days with data; null if there are none. */
    val opensPerDay: Double? get() = wholeWeek.let { if (it.isEmpty()) null else it.sumOf { d -> d.launches!! }.toDouble() / it.size }

    /** Time per open over the same days; null when the app wasn't opened on them. */
    val msPerOpen: Long? get() = wholeWeek.sumOf { it.launches!! }.let { opens -> if (opens == 0) null else wholeWeek.sumOf { it.ms!! } / opens }
}

/** A measured app in the category settings: what it would be by itself, and the user's choice, if any. */
data class CategorizedApp(val pkg: String, val label: String, val automatic: Category, val chosen: Category? = null) {
    val category: Category get() = chosen ?: automatic
}

/**
 * Every category in the usual order, Other last, and every measured app, the most opened lately
 * first. The categories don't need the database: when it can't be read, [appsError] says so and
 * they can still be changed.
 */
data class CategorySetup(val categories: List<Category>, val apps: List<CategorizedApp>, val appsError: String? = null)

/** An app in the pause settings; [rule] is null while its pause is off. */
data class PauseApp(val pkg: String, val label: String, val rule: PauseRule?)

/**
 * The pause settings: the apps opened most over the last week, then any other app with a
 * pause. [canShow] is false while "Appear on top" isn't granted, without which no card comes.
 */
data class PauseSetup(
    val apps: List<PauseApp>,
    val canShow: Boolean,
    /** Seconds the card waits before its buttons appear; 0 is no wait. */
    val waitSeconds: Int = PausePreferences.DEFAULT_WAIT_SECONDS,
    /** Whether that wait grows once an app is opened more often than on its usual day. */
    val waitGrows: Boolean = false,
)

/** How many of the most opened apps the pause settings offer. */
const val PAUSE_SUGGESTIONS = 5

/** The screens' view of the database. Every call may throw when the database can't be read. */
interface UsageSource {
    suspend fun day(day: LocalDate, includeSystem: Boolean): DayUsage
    suspend fun trend(end: LocalDate, days: Int): Trend
    suspend fun appHistory(pkg: String, end: LocalDate, days: Int): AppHistory

    /** The habits of the [days] days up to [end]; see [Insights]. */
    suspend fun insights(end: LocalDate, days: Int): Insights = Insights(emptyList(), emptyList())

    /** The one-time changes the person marked as done; see `QuietPhonePreferences.done`. */
    suspend fun quietDone(): Map<QuietStep, String> = emptyMap()

    /** Marks [step] as done for [pkg], or opens it again with null. Throws if it can't be saved. */
    suspend fun markQuiet(step: QuietStep, pkg: String?) {}
    suspend fun settings(): SettingsInfo

    /** What history is kept; doesn't need the database. */
    suspend fun history(): HistorySettings

    /** How many stored days [settings] would delete. */
    suspend fun daysToDelete(settings: HistorySettings): Int

    /** Saves [settings] and deletes what they don't keep. */
    suspend fun changeHistory(settings: HistorySettings)

    /** How many stored days are older than [day]. */
    suspend fun daysBefore(day: LocalDate): Int

    /** Deletes the stored days before [day], once; the history settings stay. */
    suspend fun deleteBefore(day: LocalDate)

    /** Saves the user's category for [pkg]; null goes back to automatic. Throws if it can't be saved. */
    suspend fun chooseCategory(pkg: String, category: Category?) {}

    /** Puts all of [pkgs] in [category] at once; null goes back to automatic. Throws if it can't be saved. */
    suspend fun chooseCategories(pkgs: List<String>, category: Category?) {}

    /** The categories and the apps in them; see [CategorySetup]. */
    suspend fun categorySetup(end: LocalDate): CategorySetup = CategorySetup(builtInCategories(), emptyList())

    /** Makes a category of the user's own. Throws if it can't be saved. */
    suspend fun createCategory(name: String): Category = throw UnsupportedOperationException()

    suspend fun renameCategory(id: String, name: String) {}

    /** Deletes one of the user's categories; its apps go back to automatic. */
    suspend fun deleteCategory(id: String) {}

    /** The apps a pause can be switched on for, and whether the card can be shown; see [PauseSetup]. */
    suspend fun pauseSetup(end: LocalDate): PauseSetup = PauseSetup(emptyList(), canShow = true)

    /** Switches the pause on for an app, or changes when it comes. Throws if it can't be saved. */
    suspend fun savePause(rule: PauseRule) {}

    /** Changes how long every card waits before its buttons appear. Throws if it can't be saved. */
    suspend fun savePauseWait(seconds: Int) {}

    /** Switches the wait that grows with the day's opens on or off. Throws if it can't be saved. */
    suspend fun savePauseWaitGrows(grows: Boolean) {}

    /** Switches the pause off for an app. Throws if it can't be saved. */
    suspend fun removePause(pkg: String) {}

    /** The summary file for an assistant: whether one is kept, where, and since when; see `SummaryFile`. */
    suspend fun summaryState(): SummaryState = SummaryState()

    /** What the summary file would say now, word for word. */
    suspend fun summaryText(): String = ""

    /** Writes the summary to [file] and keeps it up to date from now on. Throws if [file] can't be used. */
    suspend fun startSummary(file: Uri) {}

    /** Stops keeping the file up to date. Throws if that can't be saved. */
    suspend fun stopSummary() {}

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
    automaticCategory: Category = Category.OTHER,
    chosenCategory: Category? = null,
    categories: List<Category> = emptyList(),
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
        categories = categories,
    )
}

/** The built-in categories, Other last: the menu when nothing else is known. */
internal fun builtInCategories(): List<Category> = AppCategory.entries.map(Category::of)

/** With fewer whole days than this, one odd day would decide what is usual. */
internal const val MIN_DAYS_FOR_USUAL = 3

/**
 * The time usually reached by [time]: each day's earlier clock hours in full and the current
 * hour by the minutes passed, averaged over [days], which hold the time per hour of whole days.
 * Null with fewer than [MIN_DAYS_FOR_USUAL] of them.
 */
internal fun usualByNow(days: List<Map<Int, Long>>, time: LocalTime): Double? {
    if (days.size < MIN_DAYS_FOR_USUAL) return null
    val part = (time.minute * 60 + time.second) / 3600.0
    return days.map { hours -> (0 until time.hour).sumOf { hours[it] ?: 0L } + (hours[time.hour] ?: 0L) * part }.average()
}

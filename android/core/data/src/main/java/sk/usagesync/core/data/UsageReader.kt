package sk.usagesync.core.data

import java.time.LocalDate

/** One app's summed use over a range of days. */
data class AppTotal(
    val pkg: String,
    val label: String,
    val isSystem: Boolean,
    val foregroundMs: Long,
    val launches: Int,
)

/** One app's use on one day. */
data class AppDayUsage(
    val day: LocalDate,
    val pkg: String,
    val label: String,
    val isSystem: Boolean,
    val foregroundMs: Long,
    val launches: Int,
)

/** Read side of the usage history, as the tool queries in `:core:tools` need it. */
interface UsageReader {
    /** Every app used between [from] and [to] (inclusive), most time first. */
    suspend fun appTotals(from: LocalDate, to: LocalDate): List<AppTotal>

    /** Every app's use on every day between [from] and [to] (inclusive), by day then package. */
    suspend fun appDays(from: LocalDate, to: LocalDate): List<AppDayUsage>

    /**
     * Days between [from] and [to] that have been collected at all, mapped to whether they are
     * complete (false for today, still growing). A day missing here has no data, which is
     * different from a day with zero use.
     */
    suspend fun collectedDays(from: LocalDate, to: LocalDate): Map<LocalDate, Boolean>

    /** When the newest collection ran (epoch ms), or null before the first one. */
    suspend fun lastCollectedAtOrNull(): Long?
}

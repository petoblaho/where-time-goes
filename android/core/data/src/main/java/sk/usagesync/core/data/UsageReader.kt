package sk.usagesync.core.data

import java.time.LocalDate

/**
 * One app's summed use over a range of days. [foregroundMs] is time in front, or only visible
 * while no other counted app was (a video over the home screen), and adds up to a day's total.
 * [pipMs] is time the app was only visible, such as a video in picture-in-picture, while another
 * app was in front: it belongs to the app's own time ([usedMs]), but in a total it would count
 * the same minutes twice.
 */
data class AppTotal(
    val pkg: String,
    val label: String,
    val isSystem: Boolean,
    val foregroundMs: Long,
    val launches: Int,
    val pipMs: Long = 0L,
) {
    val usedMs get() = foregroundMs + pipMs
}

/** One app's use on one day; see [AppTotal] for the two times. */
data class AppDayUsage(
    val day: LocalDate,
    val pkg: String,
    val label: String,
    val isSystem: Boolean,
    val foregroundMs: Long,
    val launches: Int,
    val pipMs: Long = 0L,
) {
    val usedMs get() = foregroundMs + pipMs
}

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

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

/** Read side of the usage history, as the tool queries in `:core:tools` need it. */
interface UsageReader {
    /** Every app used between [from] and [to] (inclusive), most time first. */
    suspend fun appTotals(from: LocalDate, to: LocalDate): List<AppTotal>

    /** When the newest collection ran (epoch ms), or null before the first one. */
    suspend fun lastCollectedAtOrNull(): Long?
}

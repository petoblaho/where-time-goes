package sk.usagesync.core.tools

import sk.usagesync.core.data.AppTotal
import sk.usagesync.core.data.UsageReader
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** A tool's answer: a result, or input the caller (a screen or the AI) should correct. */
sealed interface ToolResult<out T> {
    data class Ok<T>(val value: T) : ToolResult<T>
    data class InvalidInput(val message: String) : ToolResult<Nothing>
}

data class RankedApp(
    val rank: Int,
    val pkg: String,
    val label: String,
    val foregroundMs: Long,
    val launches: Int,
    /** Of [TopApps.totalMs], unrounded. */
    val share: Double,
)

/**
 * `top_apps`. [totalMs] and [totalLaunches] cover every counted app in the range, not only
 * the listed ones, so shares are relative to the whole.
 */
data class TopApps(val totalMs: Long, val totalLaunches: Int, val apps: List<RankedApp>)

/**
 * The read-only tools of docs/tools.md over the phone's own database. Numbers stay in
 * milliseconds here; rounding to minutes and 3-decimal shares happens only on output.
 */
class UsageTools(private val reader: UsageReader) {

    /** `top_apps`: apps ranked by time in [start]..[end], with their share of the total. */
    suspend fun topApps(
        start: LocalDate,
        end: LocalDate,
        limit: Int = DEFAULT_LIMIT,
        excludeSystem: Boolean = true,
    ): ToolResult<TopApps> {
        if (limit !in 1..MAX_LIMIT) return ToolResult.InvalidInput("limit ($limit) must be between 1 and $MAX_LIMIT")
        return when (val all = allApps(start, end, excludeSystem)) {
            is ToolResult.Ok -> ToolResult.Ok(all.value.copy(apps = all.value.apps.take(limit)))
            is ToolResult.InvalidInput -> all
        }
    }

    /** Like [topApps] without a limit: the whole ranking, as the Today screen shows it. */
    suspend fun allApps(start: LocalDate, end: LocalDate, excludeSystem: Boolean = true): ToolResult<TopApps> {
        checkRange(start, end)?.let { return it }
        val apps = reader.appTotals(start, end)
            .filter { !(excludeSystem && it.isSystem) && it.foregroundMs > 0 }
            .sortedWith(compareByDescending<AppTotal> { it.foregroundMs }.thenBy { it.pkg })
        val totalMs = apps.sumOf { it.foregroundMs }
        val ranked = apps.mapIndexed { i, a ->
            RankedApp(i + 1, a.pkg, a.label, a.foregroundMs, a.launches, a.foregroundMs.toDouble() / totalMs)
        }
        return ToolResult.Ok(TopApps(totalMs, apps.sumOf { it.launches }, ranked))
    }

    /**
     * When the newest collection that wrote a day ran (epoch ms). A collection reads events
     * up to the moment it runs, so this is also the newest event it could see: the envelope's
     * `data_through`.
     */
    suspend fun dataThrough(): Long? = reader.lastCollectedAtOrNull()

    private fun checkRange(start: LocalDate, end: LocalDate): ToolResult.InvalidInput? = when {
        end < start -> ToolResult.InvalidInput("end ($end) is before start ($start)")
        ChronoUnit.DAYS.between(start, end) + 1 > MAX_RANGE_DAYS ->
            ToolResult.InvalidInput("range $start to $end is longer than $MAX_RANGE_DAYS days")
        else -> null
    }

    companion object {
        const val DEFAULT_LIMIT = 10
        const val MAX_LIMIT = 50
        const val MAX_RANGE_DAYS = 400L
    }
}

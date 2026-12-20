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
    /** The app's own time, with picture-in-picture. */
    val foregroundMs: Long,
    val launches: Int,
    /** Of all counted apps' own times added up, unrounded. */
    val share: Double,
)

/**
 * `top_apps`. [totalMs] and [totalLaunches] cover every counted app in the range, not only
 * the listed ones. Picture-in-picture time is in the apps'
 * own times but not in the total (it overlaps the app in front), so the apps can add up to more,
 * and shares are of that sum.
 */
data class TopApps(val totalMs: Long, val totalLaunches: Int, val apps: List<RankedApp>)

/**
 * One day of `daily_totals`. Null time and launches mean the day has no data at all; [partial]
 * marks a day still being collected (today).
 */
data class DayTotal(val day: LocalDate, val foregroundMs: Long?, val launches: Int?, val partial: Boolean = false)

/** `daily_totals`: every day of the range, and the average over the complete days with data. */
data class DailyTotals(val days: List<DayTotal>, val averageMs: Double?)

data class AppDayPoint(val day: LocalDate, val foregroundMs: Long, val launches: Int)

data class AppUsage(
    val pkg: String,
    val label: String,
    /** Days with use only, oldest first. */
    val days: List<AppDayPoint>,
    val totalMs: Long,
    val totalLaunches: Int,
)

/** `usage_by_app`: per-app daily use, most total time first. */
data class UsageByApp(val apps: List<AppUsage>)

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
            .filter { !(excludeSystem && it.isSystem) && it.usedMs > 0 }
            .sortedWith(compareByDescending<AppTotal> { it.usedMs }.thenBy { it.pkg })
        val totalMs = apps.sumOf { it.foregroundMs }
        val usedMs = apps.sumOf { it.usedMs }
        val ranked = apps.mapIndexed { i, a ->
            RankedApp(i + 1, a.pkg, a.label, a.usedMs, a.launches, a.usedMs.toDouble() / usedMs)
        }
        return ToolResult.Ok(TopApps(totalMs, apps.sumOf { it.launches }, ranked))
    }

    /** `daily_totals`: total time and launches for every day in [start]..[end]. */
    suspend fun dailyTotals(start: LocalDate, end: LocalDate, excludeSystem: Boolean = true): ToolResult<DailyTotals> {
        checkRange(start, end)?.let { return it }
        val collected = reader.collectedDays(start, end)
        val byDay = reader.appDays(start, end)
            .filter { !(excludeSystem && it.isSystem) }
            .groupBy { it.day }
        val days = generateSequence(start) { it.plusDays(1) }.takeWhile { it <= end }.map { day ->
            val rows = byDay[day].orEmpty()
            val complete = collected[day]
            if (complete != null || rows.isNotEmpty()) {
                DayTotal(day, rows.sumOf { it.foregroundMs }, rows.sumOf { it.launches }, partial = complete != true)
            } else {
                DayTotal(day, null, null)
            }
        }.toList()
        // A partial day would pull the average down, most of all early in the morning.
        val withData = days.filter { !it.partial }.mapNotNull { it.foregroundMs }
        val average = if (withData.isEmpty()) null else withData.sum().toDouble() / withData.size
        return ToolResult.Ok(DailyTotals(days, average))
    }

    /**
     * `usage_by_app`: daily use per app in [start]..[end]. [app] matches a label substring or
     * an exact package, case-insensitively; every match is listed. Without [app], every app.
     */
    suspend fun usageByApp(
        start: LocalDate,
        end: LocalDate,
        app: String? = null,
        excludeSystem: Boolean = true,
    ): ToolResult<UsageByApp> {
        checkRange(start, end)?.let { return it }
        val query = app?.trim()?.takeIf { it.isNotEmpty() }
        val apps = reader.appDays(start, end)
            .filter { !(excludeSystem && it.isSystem) && it.usedMs > 0 }
            .filter { query == null || matches(it.pkg, it.label, query) }
            .groupBy { it.pkg }
            .map { (pkg, rows) ->
                AppUsage(
                    pkg = pkg,
                    label = rows.last().label,
                    days = rows.sortedBy { it.day }.map { AppDayPoint(it.day, it.usedMs, it.launches) },
                    totalMs = rows.sumOf { it.usedMs },
                    totalLaunches = rows.sumOf { it.launches },
                )
            }
            .sortedWith(compareByDescending<AppUsage> { it.totalMs }.thenBy { it.pkg })
        return ToolResult.Ok(UsageByApp(apps))
    }

    /**
     * When the newest collection that wrote a day ran (epoch ms). A collection reads events
     * up to the moment it runs, so this is also the newest event it could see: the envelope's
     * `data_through`.
     */
    suspend fun dataThrough(): Long? = reader.lastCollectedAtOrNull()

    private fun matches(pkg: String, label: String, query: String): Boolean =
        pkg.equals(query, ignoreCase = true) || label.contains(query, ignoreCase = true)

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

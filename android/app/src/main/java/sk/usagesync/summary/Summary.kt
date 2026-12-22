package sk.usagesync.summary

import sk.usagesync.core.data.UsageStore
import sk.usagesync.core.tools.DailyTotals
import sk.usagesync.core.tools.RankedApp
import sk.usagesync.core.tools.ToolResult
import sk.usagesync.core.tools.UsageTools
import sk.usagesync.ui.DayInsight
import sk.usagesync.ui.MIN_DAYS_FOR_USUAL
import sk.usagesync.ui.SessionInsight
import sk.usagesync.ui.roundedMinutes
import sk.usagesync.ui.toInsight
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * What the summary file is made from: the day before [today] and the 7 days that end with it.
 * [totals] covers the 14 days before [today], oldest first, so that both have something to be
 * compared with. Today is left out: it isn't over when the file is read.
 */
internal data class SummaryData(
    val today: LocalDate,
    val writtenAt: Instant,
    val zone: ZoneId,
    /** When usage was last collected (epoch ms); null before the first collection. */
    val collectedAt: Long?,
    val totals: DailyTotals,
    val yesterdayApps: List<RankedApp>,
    val weekApps: List<RankedApp>,
    val habits: Map<LocalDate, DayInsight>,
    /** Each day's long sessions; a day stored before they were kept is missing. */
    val sessions: Map<LocalDate, List<SessionInsight>> = emptyMap(),
)

internal suspend fun loadSummary(store: UsageStore, isVideo: (String) -> Boolean, now: Instant, zone: ZoneId): SummaryData {
    val tools = UsageTools(store)
    val today = now.atZone(zone).toLocalDate()
    val yesterday = today.minusDays(1)
    val weekStart = today.minusDays(WEEK)
    val apps = tools.allApps(weekStart, yesterday).get().apps
    val labels = apps.associate { it.pkg to it.label }
    return SummaryData(
        today = today,
        writtenAt = now,
        zone = zone,
        collectedAt = tools.dataThrough(),
        totals = tools.dailyTotals(today.minusDays(2 * WEEK), yesterday).get(),
        yesterdayApps = tools.topApps(yesterday, yesterday, TOP_APPS).get().apps,
        weekApps = apps.take(TOP_APPS),
        habits = store.habits(weekStart, yesterday).mapValues { (_, habits) -> habits.toInsight(zone) },
        sessions = store.longSessions(weekStart, yesterday).mapValues { (_, sessions) ->
            sessions.map { it.toInsight(isVideo) { pkg -> labels[pkg] ?: pkg } }
        },
    )
}

/**
 * The whole content of the file. Always in English with ISO dates and a 24-hour clock, whatever
 * the app's language: it is written for an assistant, which answers in the person's own language.
 * Everything that leaves the phone is in here, so a new line is a change of what leaves it.
 */
internal fun summaryText(data: SummaryData): String = buildString {
    val yesterday = data.today.minusDays(1)
    val weekStart = data.today.minusDays(WEEK)
    val week = data.totals.days.filter { it.day >= weekStart }
    val weekBefore = data.totals.days.filter { it.day < weekStart }

    appendLine("Where Time Goes: phone use summary")
    appendLine("Written: ${stamp(data.writtenAt, data.zone)}")
    appendLine("Usage collected up to: ${data.collectedAt?.let { stamp(Instant.ofEpochMilli(it), data.zone) } ?: "never"}")
    appendLine("Covers: $weekStart to $yesterday. If $yesterday isn't yesterday any more, this file is out of date.")

    appendLine()
    appendLine("Yesterday, ${named(yesterday)}")
    val total = week.last()
    val ms = total.foregroundMs
    if (ms == null) {
        appendLine("- No data for this day.")
    } else {
        if (total.partial) appendLine("- Only part of this day was collected, so the numbers are too low.")
        appendLine("- Screen time: ${time(ms)}")
        val before = data.totals.days.filter { it.day < yesterday && !it.partial }.takeLast(WEEK.toInt()).mapNotNull { it.foregroundMs }
        if (!total.partial && before.size >= MIN_DAYS_FOR_USUAL) {
            appendLine("- Compared with the average of the ${before.size} whole days before it: ${difference(ms, before.average())}")
        }
        if (data.yesterdayApps.isNotEmpty()) appendLine("- Most used apps: ${apps(data.yesterdayApps)}")
        data.habits[yesterday]?.let { habits(it, data.sessions[yesterday].orEmpty()) }
    }

    appendLine()
    appendLine("Last 7 days, $weekStart to $yesterday")
    for (day in week) {
        val value = day.foregroundMs?.let { time(it) + if (day.partial) " (only part of the day)" else "" } ?: "no data"
        appendLine("- ${named(day.day)}: $value")
    }
    val whole = week.filter { !it.partial }.mapNotNull { it.foregroundMs }
    if (whole.isNotEmpty()) {
        appendLine("- Average of whole days: ${time(whole.average().toLong())}")
        val earlier = weekBefore.filter { !it.partial }.mapNotNull { it.foregroundMs }
        if (whole.size >= MIN_DAYS_FOR_USUAL && earlier.size >= MIN_DAYS_FOR_USUAL) {
            appendLine("- Compared with the 7 days before: ${difference(whole.average().toLong(), earlier.average())} a day")
        }
    }
    if (data.weekApps.isNotEmpty()) appendLine("- Most used apps: ${apps(data.weekApps)}")
    val wholeDays = week.filter { !it.partial }.map { it.day }.toSet()
    val pickups = data.habits.filterKeys { it in wholeDays }.values.map { it.pickups }
    if (pickups.isNotEmpty()) appendLine("- Pickups a day on average: ${Math.round(pickups.average())}")
    // Days stored before sessions were kept may hold a longer one, so say when some are missing.
    val counted = data.sessions.keys
    val unknown = (data.habits.keys - counted).size
    if (counted.isNotEmpty() && unknown > 0) appendLine("- The longest sessions below are from ${counted.size} of these days; the others aren't known by kind.")
    longest(data.sessions.flatMap { (day, sessions) -> sessions.map { day to it } })
}

private fun StringBuilder.habits(day: DayInsight, sessions: List<SessionInsight>) {
    appendLine("- Pickups: ${day.pickups}, of which ${day.quickChecks} under 2 minutes")
    // Split by kind where that is known; either kind can be missing on a day.
    if (sessions.isEmpty()) appendLine("- Longest session: ${time(day.longestSessionMs)}")
    longest(sessions.map { null to it })
    val first = day.firstUse
    val last = day.lastUse
    if (first != null && last != null) appendLine("- First use ${clock(first)}, last use ${clock(last)}")
    day.lateNightMs?.let { appendLine("- Late-night use (before 5:00 and after 23:00): ${time(it)}") }
}

/** The longest session of watching (mostly video apps) and of everything else, each with its day if given. */
private fun StringBuilder.longest(sessions: List<Pair<LocalDate?, SessionInsight>>) {
    for ((watching, what) in listOf(true to "watching video", false to "of anything else")) {
        val (day, session) = sessions.filter { it.second.watching == watching }.maxByOrNull { it.second.ms } ?: continue
        val app = appName(session.app).ifEmpty { null }?.let { ", top app $it" }.orEmpty()
        appendLine("- Longest session $what: ${time(session.ms)}$app" + day?.let { ", on ${named(it)}" }.orEmpty())
    }
}

private fun apps(apps: List<RankedApp>) = apps.joinToString(", ") { "${appName(it.label)} ${time(it.foregroundMs)}" }

/** On one line and not too long: an app picks its own name, and it must not look like part of the file. */
private fun appName(label: String) = label.replace(Regex("[\\s\\p{Cntrl},]+"), " ").trim().take(MAX_APP_NAME)

private fun difference(ms: Long, usual: Double): String {
    val minutes = roundedMinutes(ms) - roundedMinutes(usual.toLong())
    return when {
        minutes == 0L -> "the same"
        minutes > 0 -> "${time(minutes * MINUTE_MS)} more"
        else -> "${time(-minutes * MINUTE_MS)} less"
    }
}

/** "0m", "42m", "1h 05m", in English whatever the app's language. */
private fun time(ms: Long): String {
    val minutes = roundedMinutes(ms)
    return if (minutes < 60) "${minutes}m" else "${minutes / 60}h ${(minutes % 60).toString().padStart(2, '0')}m"
}

private fun clock(time: LocalTime): String = time.format(DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH))
private fun named(day: LocalDate): String = day.format(DateTimeFormatter.ofPattern("EEEE yyyy-MM-dd", Locale.ENGLISH))
private fun stamp(at: Instant, zone: ZoneId): String =
    at.atZone(zone).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ENGLISH)) + " ($zone)"

private fun <T> ToolResult<T>.get(): T = when (this) {
    is ToolResult.Ok -> value
    is ToolResult.InvalidInput -> error(message)
}

private const val WEEK = 7L
private const val TOP_APPS = 5
private const val MAX_APP_NAME = 40
private const val MINUTE_MS = 60_000L

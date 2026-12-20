package sk.usagesync.ui

import sk.usagesync.core.data.DayHabits
import sk.usagesync.core.tools.RankedApp
import java.time.LocalDate
import java.time.LocalTime

/**
 * One day's habits as the Insights screen shows them; see [DayHabits]. Times are local; they
 * and [lateNightMs] are null when the history settings keep no hours.
 */
data class DayInsight(
    val pickups: Int,
    val quickChecks: Int,
    val longestSessionMs: Long,
    val firstUse: LocalTime?,
    val lastUse: LocalTime?,
    val lateNightMs: Long?,
)

/**
 * One day of the period. [insight] is null for a day without habits (collected before they were
 * counted, or not at all). [partial]: today so far, or a day Android had already cut short.
 */
data class InsightDay(val day: LocalDate, val insight: DayInsight?, val partial: Boolean = false)

/**
 * The Insights screen: every day of the period, oldest first, and the apps opened most often
 * over it. Averages are over the whole days with habits, so today's half day doesn't pull
 * them down; they are null when there is no such day yet.
 */
data class Insights(val days: List<InsightDay>, val mostOpened: List<RankedApp>) {

    private val whole get() = days.filter { !it.partial }.mapNotNull { it.insight }

    /** The last day, when it is still being collected (today) and has habits. */
    val today: DayInsight? get() = days.lastOrNull()?.takeIf { it.partial }?.insight

    /** Whether there is anything to show: a whole day, or today. Cut-short days alone aren't. */
    val hasAny: Boolean get() = whole.isNotEmpty() || today != null

    /** Days with habits, today's included; at least 1, to divide by. */
    val daysWithData: Int get() = days.count { it.insight != null }.coerceAtLeast(1)

    /** No late-night use on any day with a late-night time, today's included. */
    val noLateNight: Boolean get() = days.all { (it.insight?.lateNightMs ?: 0L) == 0L }

    val pickupsAverage: Double? get() = whole.averageOrNull { it.pickups.toDouble() }
    val quickChecksAverage: Double? get() = whole.averageOrNull { it.quickChecks.toDouble() }
    val lateNightAverageMs: Double? get() = whole.mapNotNull { it.lateNightMs }.averageOrNull { it.toDouble() }

    /** False when no day has a late-night time: hours are turned off. */
    val hasTimesOfDay: Boolean get() = days.any { it.insight?.lateNightMs != null }

    /** Of all pickups on the days with habits, today's included; null without any pickup. */
    val quickCheckShare: Double?
        get() {
            val all = days.mapNotNull { it.insight }
            val pickups = all.sumOf { it.pickups }
            return if (pickups == 0) null else all.sumOf { it.quickChecks }.toDouble() / pickups
        }

    /** The middle first use of the whole days: one late night doesn't move it as an average would. */
    val usualFirstUse: LocalTime? get() = median(whole.mapNotNull { it.firstUse })
    val usualLastUse: LocalTime? get() = median(whole.mapNotNull { it.lastUse })

    /** The day with the longest unlocked session, today's included. */
    val longestSession: InsightDay?
        get() = days.filter { (it.insight?.longestSessionMs ?: 0L) > 0L }.maxByOrNull { it.insight!!.longestSessionMs }

    /** The whole day with the most pickups. */
    val busiestDay: InsightDay?
        get() = days.filter { !it.partial && (it.insight?.pickups ?: 0) > 0 }.maxByOrNull { it.insight!!.pickups }

    private companion object {
        fun <T> List<T>.averageOrNull(value: (T) -> Double): Double? = if (isEmpty()) null else sumOf(value) / size

        fun median(times: List<LocalTime>): LocalTime? {
            if (times.isEmpty()) return null
            val sorted = times.map { it.toSecondOfDay() }.sorted()
            val mid = sorted.size / 2
            val seconds = if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2
            return LocalTime.ofSecondOfDay(seconds.toLong())
        }
    }
}

/**
 * A short, plain note on how many quick checks there were: says what the number means, never
 * what the person should feel about it.
 */
internal fun quickCheckNote(share: Double?): String? = when {
    share == null -> null
    share >= 0.5 -> "Most pickups last under 2 minutes. That's often the unlock, glance, lock loop."
    share >= 0.25 -> "About ${(share * 100).roundHalfUp()} % of pickups last under 2 minutes."
    else -> "Most pickups last longer than a quick glance."
}

/** Today so far against the usual day; today isn't over, so only "already more" is certain. */
internal fun pickupsNote(today: Int?, average: Double?): String? {
    if (today == null) return null
    if (average == null || average <= 0.0) return "$today today so far"
    return if (today > average) "$today today so far, more than a usual day" else "$today today so far"
}

/**
 * Small, optional things to try, picked from the person's own numbers. Phrased as experiments,
 * with no target.
 */
internal fun experiments(insights: Insights): List<String> = buildList {
    insights.mostOpened.firstOrNull()?.let {
        add("Move ${it.label} off your home screen for a day and see whether you still open it as often.")
    }
    if ((insights.quickCheckShare ?: 0.0) >= 0.25) {
        add("Before unlocking, ask yourself what you're picking the phone up for.")
    }
    if ((insights.lateNightAverageMs ?: 0.0) >= 10 * 60_000.0) {
        add("Charge the phone outside the bedroom for a night or two.")
    }
    val first = insights.usualFirstUse
    if (first != null && size < 3) {
        add("Try the first ${if (first.hour < 9) "half hour after waking" else "hour of the morning"} without the phone.")
    }
}.take(3)

/**
 * [time] turns epoch ms into local time. A last use at the next midnight (an app still open
 * then) becomes the end of the day, not 0:00, which would sort as the earliest time.
 */
internal fun DayHabits.toInsight(time: (Long) -> LocalTime) = DayInsight(
    pickups,
    quickChecks,
    longestSessionMs,
    firstUseAt?.let(time),
    lastUseAt?.let(time)?.let { if (it == LocalTime.MIDNIGHT) LocalTime.MAX else it },
    lateNightMs,
)

/** "about 12 a day", or "less than 1 a day" where rounding would say 0. */
internal fun perDay(count: Int, days: Int): String {
    val rate = count.toDouble() / days.coerceAtLeast(1)
    return if (rate < 0.5) "less than 1 a day" else "about ${rate.roundHalfUp()} a day"
}

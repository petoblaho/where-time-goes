package sk.usagesync.ui

import sk.usagesync.core.data.AppCategories
import sk.usagesync.core.data.AppCategory
import sk.usagesync.core.data.DayHabits
import sk.usagesync.core.data.LongSession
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
data class InsightDay(
    val day: LocalDate,
    val insight: DayInsight?,
    val partial: Boolean = false,
    /** The day's long sessions, or null for a day stored before they were kept. */
    val sessions: List<SessionInsight>? = null,
)

/**
 * One long unlocked session as Insights shows it: the time in apps during it, whether it was
 * mostly [watching] (video apps), and the name of the app that had most of it.
 */
data class SessionInsight(val ms: Long, val watching: Boolean, val app: String)

/**
 * [isVideo] says which apps are video apps today, by package; [label] names one. A session is
 * watching when video apps had more than half of its time.
 */
internal fun LongSession.toInsight(isVideo: (String) -> Boolean, label: (String) -> String): SessionInsight {
    val video = apps.filterKeys(isVideo).values.sum()
    val watching = video * 2 > ms
    // The app the session is named after is the biggest of its own kind.
    val main = apps.filterKeys { isVideo(it) == watching }.maxWithOrNull(compareBy<Map.Entry<String, Long>> { it.value }.thenBy { it.key })
        ?: apps.maxWithOrNull(compareBy<Map.Entry<String, Long>> { it.value }.thenBy { it.key })
    return SessionInsight(ms, watching, main?.key?.let(label).orEmpty())
}

/**
 * Tells video apps by package, each looked up once. An app in one of the user's own categories is
 * what it would be without that choice.
 */
internal fun AppCategories.videoApps(): (String) -> Boolean {
    val known = HashMap<String, Boolean>()
    return { pkg ->
        known.getOrPut(pkg) {
            val category = categoryOf(pkg)
            (if (category.isCustom) automatic(pkg) else category).builtIn == AppCategory.VIDEO
        }
    }
}

/**
 * The Insights screen: every day of the period, oldest first, and the apps opened most often
 * over it. Averages are over the whole days with habits, so today's half day doesn't pull
 * them down; they are null when there is no such day yet.
 */
data class Insights(
    val days: List<InsightDay>,
    val mostOpened: List<RankedApp>,
    /** Apps whose pause is old enough to compare before and after; see [pauseEffect]. */
    val pauseEffects: List<PauseEffect> = emptyList(),
) {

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

    /** Whether any day has its long sessions kept; before that only [longestSession] is known. */
    val hasLongSessions: Boolean get() = days.any { it.sessions != null }

    /** Days with habits, and how many of them have their long sessions too. */
    val habitDays: Int get() = days.count { it.insight != null }
    val sessionDays: Int get() = days.count { it.insight != null && it.sessions != null }

    /** The longest session spent mostly in video apps, with its day; today's included. */
    val longestWatching: Pair<InsightDay, SessionInsight>? get() = longestOf(watching = true)

    /** The longest session of every other kind, with its day. */
    val longestOther: Pair<InsightDay, SessionInsight>? get() = longestOf(watching = false)

    private fun longestOf(watching: Boolean): Pair<InsightDay, SessionInsight>? =
        days.flatMap { day -> day.sessions.orEmpty().filter { it.watching == watching }.map { day to it } }.maxByOrNull { it.second.ms }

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
    share >= 0.5 -> tr(
        "Most pickups last under 2 minutes. That's often the unlock, glance, lock loop.",
        "Väčšina zdvihnutí trvá menej ako 2 minúty. Často je to slučka odomknúť, pozrieť, zamknúť.",
    )
    share >= 0.25 -> tr(
        "About ${(share * 100).roundHalfUp()} % of pickups last under 2 minutes.",
        "Približne ${(share * 100).roundHalfUp()} % zdvihnutí trvá menej ako 2 minúty.",
    )
    else -> tr("Most pickups last longer than a quick glance.", "Väčšina zdvihnutí trvá dlhšie ako rýchly pohľad.")
}

/** Today so far against the usual day; today isn't over, so only "already more" is certain. */
internal fun pickupsNote(today: Int?, average: Double?): String? {
    if (today == null) return null
    val soFar = tr("$today today so far", "Dnes zatiaľ $today")
    if (average == null || average <= 0.0) return soFar
    return if (today > average) soFar + tr(", more than a usual day", ", viac ako v obvyklý deň") else soFar
}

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
    return if (rate < 0.5) tr("less than 1 a day", "menej ako raz denne") else tr("about ${rate.roundHalfUp()} a day", "približne ${rate.roundHalfUp()}× denne")
}

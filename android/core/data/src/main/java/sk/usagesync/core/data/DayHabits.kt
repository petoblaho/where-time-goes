package sk.usagesync.core.data

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * How the phone was used on one day, beyond the time: the patterns that say more about a habit
 * than the hours do. Times are epoch ms.
 *
 * - [pickups]: unlocks, as Digital Wellbeing counts them.
 * - [quickChecks]: unlocked sessions (unlock to screen off) shorter than [QUICK_CHECK_MS].
 * - [longestSessionMs]: the longest unlocked session, clipped to the day.
 * - [firstUseAt]: when an app was first in front from [NIGHT_ENDS] on, so scrolling past
 *   midnight isn't taken for the start of the day; null without use from then.
 * - [lastUseAt]: when an app was last in front; the next midnight if one was still open then.
 *   Launchers and system UI count for neither, as in the totals.
 * - [lateNightMs]: time in apps before [NIGHT_ENDS] and from [NIGHT_STARTS].
 *
 * The last three tell the time of day, so they are null when the history settings keep no
 * hours (see [withoutTimesOfDay]).
 */
data class DayHabits(
    val pickups: Int,
    val quickChecks: Int,
    val longestSessionMs: Long,
    val firstUseAt: Long?,
    val lastUseAt: Long?,
    val lateNightMs: Long?,
) {
    /** What is kept when the history settings keep no time of day. */
    fun withoutTimesOfDay() = copy(firstUseAt = null, lastUseAt = null, lateNightMs = null)

    companion object {
        const val QUICK_CHECK_MS = 2 * 60_000L
        val NIGHT_ENDS: LocalTime = LocalTime.of(5, 0)
        val NIGHT_STARTS: LocalTime = LocalTime.of(23, 0)
    }
}

/**
 * One long unlocked session of a day (unlock to screen off, clipped to the day): the time each
 * counted app was in front during it, by package. What kind of session it was, watching or
 * something else, is told from the apps when it is shown, since categories can change. No time
 * of day is kept.
 */
data class LongSession(val apps: Map<String, Long>) {
    /** Time in apps during the session. */
    val ms: Long get() = apps.values.sum()

    companion object {
        /** A session counts as long from this much time in apps. */
        const val MIN_MS = 10 * 60_000L

        /** An app is part of a session from this much time in front. */
        const val MIN_APP_MS = 60_000L

        /**
         * How many of a day's long sessions are kept, longest first. More than a day holds in
         * practice: which kind a session is gets decided when it is shown, so none may be
         * dropped for being short among the long ones.
         */
        const val KEPT = 48
    }
}

/**
 * Pure part of the habits calculation, fed the same events and intervals as [ForegroundTime]
 * while it runs over one day window [start, end), so the event log is read once. Events
 * before [start] (the look-back) only open sessions; nothing before [start] is counted.
 */
internal class HabitsCounter(day: LocalDate, zone: ZoneId, private val start: Long, private val end: Long) {

    private val nightEnds = day.atTime(DayHabits.NIGHT_ENDS).atZone(zone).toInstant().toEpochMilli()
    private val nightStarts = day.atTime(DayHabits.NIGHT_STARTS).atZone(zone).toInstant().toEpochMilli()

    private var pickups = 0
    private var quickChecks = 0
    private var longest = 0L
    private var unlockedAt: Long? = null
    private var lastEventAt: Long? = null
    private val intervals = ArrayList<UsageInterval>()
    private val sessions = ArrayList<Pair<Long, Long>>()

    fun event(e: UsageEvent) {
        if (e.kind == UsageEvent.Kind.SCREEN_ON) return // not a sign of use by itself
        val previous = lastEventAt
        lastEventAt = e.timestamp
        when (e.kind) {
            UsageEvent.Kind.UNLOCKED -> {
                if (e.timestamp in start until end) pickups++
                // An unlock while a session is open means its screen-off was never logged (the
                // battery ran out, say). It ended at the last sign of use, not at this screen-off.
                unlockedAt?.let { endSession(it, previous ?: it) }
                unlockedAt = e.timestamp
            }
            UsageEvent.Kind.SCREEN_OFF -> {
                val from = unlockedAt ?: return
                unlockedAt = null
                endSession(from, e.timestamp)
                if (from >= start && from < end && e.timestamp - from < DayHabits.QUICK_CHECK_MS) quickChecks++
            }
            else -> Unit
        }
    }

    /**
     * Time in front only; picture-in-picture is watching alongside, not picking up the phone,
     * also where it counts as screen time over the home screen.
     */
    fun interval(interval: UsageInterval) {
        if (!interval.pip && !interval.visibleOnly) intervals += interval
    }

    /**
     * The day's habits. [counts] says which apps count for first and last use and late night:
     * the collector leaves out system apps and apps it dropped as too short. A session still
     * open at [end] (today, still in use) counts for the longest, but not as a quick check.
     */
    fun result(counts: (String) -> Boolean): DayHabits {
        unlockedAt?.let { endSession(it, end) }
        unlockedAt = null
        val used = intervals.filter { counts(it.pkg) }
        return DayHabits(
            pickups = pickups,
            quickChecks = quickChecks,
            longestSessionMs = longest,
            firstUseAt = used.filter { it.until > nightEnds }.minOfOrNull { maxOf(it.from, nightEnds) },
            lastUseAt = used.maxOfOrNull { it.until },
            lateNightMs = used.sumOf { overlap(it, start, nightEnds) + overlap(it, nightStarts, end) },
        )
    }

    /**
     * The day's long sessions, longest first; call it after [result], which closes a session
     * still open at the end. [counts] as in [result].
     */
    fun longSessions(counts: (String) -> Boolean): List<LongSession> {
        val used = intervals.filter { counts(it.pkg) }
        return sessions.mapNotNull { (from, until) ->
            val apps = HashMap<String, Long>()
            for (i in used) {
                val ms = overlap(i, from, until)
                if (ms > 0) apps.merge(i.pkg, ms, Long::plus)
            }
            LongSession(apps.filterValues { it >= LongSession.MIN_APP_MS }).takeIf { it.ms >= LongSession.MIN_MS }
        }.sortedByDescending { it.ms }.take(LongSession.KEPT)
    }

    private fun endSession(from: Long, until: Long) {
        val clippedFrom = maxOf(from, start)
        val clippedUntil = minOf(until, end)
        val ms = clippedUntil - clippedFrom // negative when all before the window
        if (ms > longest) longest = ms
        if (ms >= LongSession.MIN_MS) sessions += clippedFrom to clippedUntil
    }

    private fun overlap(i: UsageInterval, from: Long, until: Long) = maxOf(0L, minOf(i.until, until) - maxOf(i.from, from))
}

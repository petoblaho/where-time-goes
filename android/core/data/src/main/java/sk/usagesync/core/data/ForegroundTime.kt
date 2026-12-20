package sk.usagesync.core.data

import java.time.LocalDate
import java.time.ZoneId

/** The usage events the foreground-time calculation needs, without Android types. */
internal data class UsageEvent(
    val pkg: String,
    val className: String,
    val kind: Kind,
    val timestamp: Long,
) {
    enum class Kind {
        /** ACTIVITY_RESUMED */
        RESUMED,

        /** ACTIVITY_PAUSED: no longer in front, but maybe still visible (picture-in-picture). */
        PAUSED,

        /** ACTIVITY_STOPPED: no longer visible. */
        STOPPED,

        /** SCREEN_NON_INTERACTIVE or DEVICE_SHUTDOWN: nothing is in the foreground after it. */
        SCREEN_OFF,

        /** KEYGUARD_HIDDEN: the phone was unlocked. Only [DayHabits] counts it. */
        UNLOCKED,

        /** SCREEN_INTERACTIVE: the screen came on. */
        SCREEN_ON,
    }
}

/**
 * [foregroundMs] is the app's part of the day's screen time: time in front, and time it was only
 * visible (a video in picture-in-picture) while no other counted app was in front, such as over
 * the home screen. [pipMs] is the rest of its visible time, while another counted app was in
 * front. They never overlap within one app, and [foregroundMs] of different apps never overlap,
 * so they add up to the day's total as Digital Wellbeing counts it.
 */
internal data class EventTotal(val foregroundMs: Long, val launches: Int, val pipMs: Long = 0L)

/**
 * One stretch of [from, until) in which the app was in front, or only visible if [pip].
 * [visibleOnly] marks visible time counted as foreground time because nothing else counted was
 * in front (see [ForegroundTime.compute]): screen time, but no sign of picking up the phone.
 */
internal data class UsageInterval(
    val pkg: String,
    val from: Long,
    val until: Long,
    val pip: Boolean,
    val visibleOnly: Boolean = false,
)

internal enum class Coverage { NONE, CUT, WHOLE }

/**
 * Pure part of [UsageCollector]: turns usage events into foreground time and launches per
 * app, for the window [start, end). Kept free of Android types so it runs in plain JUnit.
 */
internal object ForegroundTime {

    /** Apps with less visible time than this in a day are left out. */
    const val MIN_FOREGROUND_MS = 1_000L

    /**
     * Moving between two activities of one app logs PAUSED(A), RESUMED(B), STOPPED(A), so the
     * app is briefly in the background. A resume this soon after the same app's own pause,
     * with no other app or screen-off in between, continues the session: no new launch, and
     * the gap counts as foreground time. A session continued across midnight keeps its launch
     * on the day it started, like a session that runs through midnight without a break.
     */
    const val CONTINUATION_MS = 2_000L

    /**
     * Events name the activity class, not the instance. When a new instance replaces an old one
     * of the same class, the log reads PAUSED(old), RESUMED(new), STOPPED(old): a stop this
     * soon after such a resume belongs to the old instance and must not end the new one.
     */
    const val OLD_INSTANCE_STOP_MS = 5_000L

    /**
     * A screen-off logs the visible apps' stops right after it. A window that came back (see
     * the PAUSED case) and whose stop follows the screen-off this soon counts up to the screen-off.
     */
    const val STOP_AFTER_SCREEN_OFF_MS = 2_000L

    /**
     * The window to collect for [day]: local midnight to the next midnight (23 or 25 hours on
     * a DST change), cut at [now]. Null if the day hasn't started yet.
     */
    fun dayWindow(day: LocalDate, zone: ZoneId, now: Long): Pair<Long, Long>? {
        val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = minOf(day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(), now)
        return if (end > start) start to end else null
    }

    /**
     * How much of the window [start, end) Android's event log still covers, given its
     * [oldestEvent]. Without this, a day whose events are gone looks like a day without use.
     */
    fun coverage(start: Long, end: Long, oldestEvent: Long): Coverage = when {
        oldestEvent <= start -> Coverage.WHOLE
        oldestEvent < end -> Coverage.CUT
        else -> Coverage.NONE
    }

    /**
     * Events must be in time order and may start before [start] (a look-back), so an app
     * already open at midnight is counted from midnight. Time is clipped to [start, end);
     * a launch counts only if it happens inside the window. Apps still in the foreground or
     * visible at the last event are counted up to [end].
     *
     * [counts] says which apps count for the day's total (not launchers or system UI). Visible
     * time of a counted app becomes foreground time where no other counted app was in front
     * and no other counted app was visible already, so the same minutes never count twice.
     * By default no app counts, and visible time all stays apart.
     *
     * [onInterval] gets every counted stretch of time, already clipped, once all events are
     * read; per app the stretches add up to the returned totals. Apps under
     * [MIN_FOREGROUND_MS] are reported too, though the result leaves them out.
     */
    fun compute(
        events: Sequence<UsageEvent>,
        start: Long,
        end: Long,
        counts: (String) -> Boolean = { false },
        onInterval: (UsageInterval) -> Unit = {},
    ): Map<String, EventTotal> {
        val resumed = HashMap<String, MutableSet<String>>() // package -> resumed activity classes
        val paused = HashMap<String, MutableSet<String>>()  // package -> paused, still visible classes
        val replacedAt = HashMap<Pair<String, String>, Long>() // activity resumed while paused -> when
        val ignoredStop = HashMap<Pair<String, String>, Long>() // activity -> stop taken as an old instance's
        val since = HashMap<String, Long>()                 // package -> foreground start
        val tails = HashMap<String, Tail>()                 // package -> visible time after the front
        val intervals = ArrayList<UsageInterval>()
        val launches = HashMap<String, Int>()
        var lastClosedPkg: String? = null
        var lastClosedAt = 0L
        // The app the pause card came up over, while nothing else was in front since.
        var cardOver: String? = null
        // On once a SCREEN_ON is seen, so a pause logged late while the screen was off is no window.
        var screenOn = false
        val windowAtOff = HashMap<String, Pair<Long, Long>>() // package -> window start, screen-off

        fun add(pkg: String, from: Long, until: Long, pip: Boolean) {
            val clippedFrom = maxOf(from, start)
            val clippedUntil = minOf(until, end)
            if (clippedUntil > clippedFrom) intervals += UsageInterval(pkg, clippedFrom, clippedUntil, pip)
        }

        fun close(pkg: String, ts: Long) {
            add(pkg, since.remove(pkg) ?: return, ts, pip = false)
        }

        /**
         * Ends [pkg]'s visible time at [ts]. A window that came back counts only once its stop is
         * seen: it is dropped here unless stopped, and at a screen-off it waits for the stop.
         */
        fun endTail(pkg: String, ts: Long, screenOff: Boolean = false) {
            val tail = tails.remove(pkg) ?: return
            if (tail.bare && tail.until == null) {
                if (screenOff) windowAtOff[pkg] = tail.from to ts
                return
            }
            add(pkg, tail.from, tail.until ?: ts, pip = true)
        }

        /** [cls] left the front; the app did too if it was its last resumed activity. */
        fun leaveFront(pkg: String, cls: String, ts: Long) {
            val set = resumed[pkg] ?: return
            set -= cls
            if (set.isEmpty() && pkg in since) {
                close(pkg, ts)
                tails[pkg] = Tail(ts)
                lastClosedPkg = pkg
                lastClosedAt = ts
            }
        }

        for (e in events) {
            val pkg = e.pkg
            val ts = e.timestamp
            // The pause card is this app's own screen over the app just opened. It is no use of
            // its own, and going on into the app from it ("Open") is still the same open.
            if (e.className == PAUSE_CARD_CLASS) {
                if (e.kind == UsageEvent.Kind.RESUMED) cardOver = lastClosedPkg
                continue
            }
            val atOff = windowAtOff.remove(pkg)
            if (atOff != null && e.kind == UsageEvent.Kind.STOPPED && ts - atOff.second <= STOP_AFTER_SCREEN_OFF_MS) {
                add(pkg, atOff.first, atOff.second, pip = true)
            }
            when (e.kind) {
                UsageEvent.Kind.RESUMED -> {
                    // A new instance would be paused before another app comes to the front. If it
                    // wasn't, the ignored stop was its own (a crash, say) and ended its time.
                    ignoredStop.filterKeys { it.first != pkg }.forEach { (activity, stoppedAt) ->
                        ignoredStop.remove(activity)
                        leaveFront(activity.first, activity.second, stoppedAt)
                        tails[activity.first]?.until = stoppedAt
                    }
                    ignoredStop.remove(pkg to e.className)
                    val set = resumed.getOrPut(pkg) { mutableSetOf() }
                    if (set.isEmpty()) {
                        val continues = pkg == lastClosedPkg && ts - lastClosedAt <= CONTINUATION_MS
                        val afterCard = pkg == lastClosedPkg && pkg == cardOver
                        if (continues) {
                            since[pkg] = lastClosedAt
                            tails.remove(pkg) // the gap counts as foreground time instead
                        } else if (afterCard) {
                            tails.remove(pkg) // behind the card: neither use nor picture-in-picture
                            since[pkg] = ts
                        } else {
                            endTail(pkg, ts)
                            since[pkg] = ts
                            if (ts >= start && ts < end) launches[pkg] = (launches[pkg] ?: 0) + 1
                        }
                    }
                    cardOver = null
                    set += e.className
                    if (paused[pkg]?.remove(e.className) == true) replacedAt[pkg to e.className] = ts
                    if (pkg != lastClosedPkg) lastClosedPkg = null
                }
                UsageEvent.Kind.PAUSED -> {
                    if (resumed[pkg]?.contains(e.className) != true) {
                        // A pause with no resume before it, from an app with nothing on screen:
                        // its picture-in-picture window is back, typically as the screen comes on.
                        // Digital Wellbeing counts it as visible up to its stop, but not if the app
                        // comes to the front first. Without a stop seen, it adds nothing.
                        val visible = paused[pkg]?.contains(e.className) == true || tails[pkg]?.until == null && pkg in tails
                        if (screenOn && resumed[pkg].isNullOrEmpty() && !visible) {
                            endTail(pkg, ts)
                            paused.getOrPut(pkg) { mutableSetOf() } += e.className
                            tails[pkg] = Tail(ts, bare = true)
                        }
                        continue
                    }
                    ignoredStop.remove(pkg to e.className)
                    paused.getOrPut(pkg) { mutableSetOf() } += e.className
                    leaveFront(pkg, e.className, ts)
                }
                UsageEvent.Kind.STOPPED -> {
                    if (resumed[pkg]?.contains(e.className) == true) {
                        val replaced = replacedAt.remove(pkg to e.className)
                        if (replaced != null && ts - replaced <= OLD_INSTANCE_STOP_MS) {
                            ignoredStop[pkg to e.className] = ts
                            continue
                        }
                        leaveFront(pkg, e.className, ts) // Android may skip the pause
                    }
                    paused[pkg]?.remove(e.className)
                    if (paused[pkg].isNullOrEmpty()) {
                        tails[pkg]?.let { if (it.until == null) it.until = ts }
                    }
                }
                UsageEvent.Kind.SCREEN_OFF -> {
                    screenOn = false
                    since.keys.toList().forEach { close(it, ts) }
                    tails.keys.toList().forEach { endTail(it, ts, screenOff = true) }
                    resumed.clear()
                    paused.clear()
                    replacedAt.clear()
                    ignoredStop.clear()
                    lastClosedPkg = null
                }
                UsageEvent.Kind.SCREEN_ON -> screenOn = true
                UsageEvent.Kind.UNLOCKED -> Unit
            }
        }
        since.keys.toList().forEach { close(it, end) }
        tails.keys.toList().forEach { endTail(it, end) }

        val total = HashMap<String, Long>()
        val pip = HashMap<String, Long>()
        for (interval in screenTime(intervals, counts)) {
            val to = if (interval.pip) pip else total
            to[interval.pkg] = (to[interval.pkg] ?: 0L) + (interval.until - interval.from)
            onInterval(interval)
        }
        return (total.keys + pip.keys)
            .associateWith { EventTotal(total[it] ?: 0L, launches[it] ?: 0, pip[it] ?: 0L) }
            .filterValues { it.foregroundMs + it.pipMs >= MIN_FOREGROUND_MS }
    }

    /**
     * Turns the visible time of counted apps into foreground time where it covers no counted
     * app's foreground time and no visible time already turned, earliest first.
     */
    private fun screenTime(intervals: List<UsageInterval>, counts: (String) -> Boolean): List<UsageInterval> {
        val covered = Stretches()
        intervals.filter { !it.pip && counts(it.pkg) }.forEach { covered.add(it.from, it.until) }
        val result = intervals.filterTo(ArrayList()) { !it.pip || !counts(it.pkg) }
        for (interval in intervals.filter { it.pip && counts(it.pkg) }.sortedBy { it.from }) {
            var at = interval.from
            for ((from, until) in covered.gaps(interval.from, interval.until)) {
                if (from > at) result += interval.copy(from = at, until = from)
                result += interval.copy(from = from, until = until, pip = false, visibleOnly = true)
                at = until
            }
            if (at < interval.until) result += interval.copy(from = at)
            covered.add(interval.from, interval.until)
        }
        return result.sortedBy { it.from }
    }

    /** Disjoint stretches of time, kept merged. */
    private class Stretches {
        private val stretches = java.util.TreeMap<Long, Long>() // from -> until

        fun add(from: Long, until: Long) {
            var newFrom = from
            var newUntil = until
            stretches.floorEntry(from)?.takeIf { it.value >= from }?.let { newFrom = it.key; newUntil = maxOf(newUntil, it.value) }
            while (true) {
                val next = stretches.ceilingEntry(newFrom) ?: break
                if (next.key > newUntil) break
                newUntil = maxOf(newUntil, next.value)
                stretches.remove(next.key)
            }
            stretches[newFrom] = newUntil
        }

        /** The parts of [from, until) not covered yet, in order. */
        fun gaps(from: Long, until: Long): List<Pair<Long, Long>> {
            val gaps = ArrayList<Pair<Long, Long>>()
            var at = from
            stretches.floorEntry(from)?.let { if (it.value > at) at = it.value }
            for ((s, e) in stretches.subMap(from, true, until, false)) {
                if (s > at) gaps += at to minOf(s, until)
                at = maxOf(at, e)
                if (at >= until) break
            }
            if (at < until) gaps += at to until
            return gaps
        }
    }

    /**
     * Time an app stays visible after leaving the front; [until] is null while it still is.
     * [bare] if it started with a pause without a resume (see the PAUSED case).
     */
    private class Tail(val from: Long, var until: Long? = null, val bare: Boolean = false)
}

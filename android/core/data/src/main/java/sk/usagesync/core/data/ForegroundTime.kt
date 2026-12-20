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
    }
}

/**
 * [foregroundMs] is time in front, [pipMs] time still visible after leaving the front, such as
 * a video in picture-in-picture. They never overlap within one app, but an app's [pipMs]
 * overlaps another app's [foregroundMs].
 */
internal data class EventTotal(val foregroundMs: Long, val launches: Int, val pipMs: Long = 0L)

/** One stretch of [from, until) in which the app was in front, or only visible if [pip]. */
internal data class UsageInterval(val pkg: String, val from: Long, val until: Long, val pip: Boolean)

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
     * [onInterval] gets every counted stretch of time, already clipped; per app the stretches
     * add up to the returned totals. Apps under [MIN_FOREGROUND_MS] are reported too, though
     * the result leaves them out.
     */
    fun compute(
        events: Sequence<UsageEvent>,
        start: Long,
        end: Long,
        onInterval: (UsageInterval) -> Unit = {},
    ): Map<String, EventTotal> {
        val resumed = HashMap<String, MutableSet<String>>() // package -> resumed activity classes
        val paused = HashMap<String, MutableSet<String>>()  // package -> paused, still visible classes
        val replacedAt = HashMap<Pair<String, String>, Long>() // activity resumed while paused -> when
        val ignoredStop = HashMap<Pair<String, String>, Long>() // activity -> stop taken as an old instance's
        val since = HashMap<String, Long>()                 // package -> foreground start
        val tails = HashMap<String, Tail>()                 // package -> visible time after the front
        val total = HashMap<String, Long>()
        val pip = HashMap<String, Long>()
        val launches = HashMap<String, Int>()
        var lastClosedPkg: String? = null
        var lastClosedAt = 0L
        // The app the pause card came up over, while nothing else was in front since.
        var cardOver: String? = null

        fun add(to: HashMap<String, Long>, pkg: String, from: Long, until: Long) {
            val clippedFrom = maxOf(from, start)
            val clippedUntil = minOf(until, end)
            if (clippedUntil <= clippedFrom) return
            to[pkg] = (to[pkg] ?: 0L) + (clippedUntil - clippedFrom)
            onInterval(UsageInterval(pkg, clippedFrom, clippedUntil, pip = to === pip))
        }

        fun close(pkg: String, ts: Long) {
            add(total, pkg, since.remove(pkg) ?: return, ts)
        }

        fun endTail(pkg: String, ts: Long) {
            val tail = tails.remove(pkg) ?: return
            add(pip, pkg, tail.from, tail.until ?: ts)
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
                    // A pause with no resume before it is ignored, as Digital Wellbeing does.
                    if (resumed[pkg]?.contains(e.className) != true) continue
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
                    since.keys.toList().forEach { close(it, ts) }
                    tails.keys.toList().forEach { endTail(it, ts) }
                    resumed.clear()
                    paused.clear()
                    replacedAt.clear()
                    ignoredStop.clear()
                    lastClosedPkg = null
                }
                UsageEvent.Kind.UNLOCKED -> Unit
            }
        }
        since.keys.toList().forEach { close(it, end) }
        tails.keys.toList().forEach { endTail(it, end) }

        return (total.keys + pip.keys)
            .associateWith { EventTotal(total[it] ?: 0L, launches[it] ?: 0, pip[it] ?: 0L) }
            .filterValues { it.foregroundMs + it.pipMs >= MIN_FOREGROUND_MS }
    }

    /** Time an app stays visible after leaving the front; [until] is null while it still is. */
    private class Tail(val from: Long, var until: Long? = null)
}

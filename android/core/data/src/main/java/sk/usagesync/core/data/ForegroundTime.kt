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

        /** ACTIVITY_PAUSED or ACTIVITY_STOPPED */
        PAUSED,

        /** SCREEN_NON_INTERACTIVE or DEVICE_SHUTDOWN: nothing is in the foreground after it. */
        SCREEN_OFF,
    }
}

internal data class EventTotal(val foregroundMs: Long, val launches: Int)

/**
 * Pure part of [UsageCollector]: turns usage events into foreground time and launches per
 * app, for the window [start, end). Kept free of Android types so it runs in plain JUnit.
 */
internal object ForegroundTime {

    /** Apps with less foreground time than this in a day are left out. */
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
     * The window to collect for [day]: local midnight to the next midnight (23 or 25 hours on
     * a DST change), cut at [now]. Null if the day hasn't started yet.
     */
    fun dayWindow(day: LocalDate, zone: ZoneId, now: Long): Pair<Long, Long>? {
        val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = minOf(day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(), now)
        return if (end > start) start to end else null
    }

    /**
     * Events must be in time order and may start before [start] (a look-back), so an app
     * already open at midnight is counted from midnight. Time is clipped to [start, end);
     * a launch counts only if it happens inside the window. Apps still in the foreground at
     * the last event are counted up to [end].
     */
    fun compute(events: Sequence<UsageEvent>, start: Long, end: Long): Map<String, EventTotal> {
        val resumed = HashMap<String, MutableSet<String>>() // package -> resumed activity classes
        val since = HashMap<String, Long>()                 // package -> foreground start
        val total = HashMap<String, Long>()
        val launches = HashMap<String, Int>()
        var lastClosedPkg: String? = null
        var lastClosedAt = 0L

        fun close(pkg: String, ts: Long) {
            val s = since.remove(pkg) ?: return
            val from = maxOf(s, start)
            val to = minOf(ts, end)
            if (to > from) total[pkg] = (total[pkg] ?: 0L) + (to - from)
        }

        for (e in events) {
            val pkg = e.pkg
            val ts = e.timestamp
            when (e.kind) {
                UsageEvent.Kind.RESUMED -> {
                    val set = resumed.getOrPut(pkg) { mutableSetOf() }
                    if (set.isEmpty()) {
                        val continues = pkg == lastClosedPkg && ts - lastClosedAt <= CONTINUATION_MS
                        if (continues) {
                            since[pkg] = lastClosedAt
                        } else {
                            since[pkg] = ts
                            if (ts >= start && ts < end) launches[pkg] = (launches[pkg] ?: 0) + 1
                        }
                    }
                    set += e.className
                    if (pkg != lastClosedPkg) lastClosedPkg = null
                }
                UsageEvent.Kind.PAUSED -> {
                    val set = resumed[pkg] ?: continue
                    set -= e.className
                    if (set.isEmpty() && pkg in since) {
                        close(pkg, ts)
                        lastClosedPkg = pkg
                        lastClosedAt = ts
                    }
                }
                UsageEvent.Kind.SCREEN_OFF -> {
                    since.keys.toList().forEach { close(it, ts) }
                    resumed.clear()
                    lastClosedPkg = null
                }
            }
        }
        since.keys.toList().forEach { close(it, end) }

        return total
            .filterValues { it >= MIN_FOREGROUND_MS }
            .mapValues { (pkg, ms) -> EventTotal(ms, launches[pkg] ?: 0) }
    }
}

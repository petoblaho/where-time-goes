package sk.usagesync.core.data

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Process
import java.time.LocalDate
import java.time.ZoneId

data class AppDay(
    val day: LocalDate,
    val pkg: String,
    val label: String,
    val foregroundMs: Long,
    val launches: Int,
)

object UsageCollector {

    /** Look back before midnight so an app already open at 00:00 is counted correctly. */
    private const val LOOKBACK_MS = 6 * 60 * 60 * 1000L
    private const val MIN_FOREGROUND_MS = 1_000L

    fun hasUsageAccess(context: Context): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java)
        val mode = ops.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName,
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /** Collects the given days (local calendar days in the phone's timezone). */
    fun collect(context: Context, days: Collection<LocalDate>): Map<LocalDate, List<AppDay>> {
        val usm = context.getSystemService(UsageStatsManager::class.java)
        val pm = context.packageManager
        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val labels = HashMap<String, String>()

        return days.associateWith { day ->
            val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
            val end = minOf(day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(), now)
            if (end <= start) emptyList() else
                collectDay(usm, start, end).map { (pkg, stat) ->
                    val label = labels.getOrPut(pkg) { labelFor(pm, pkg) }
                    AppDay(day, pkg, label, stat.first, stat.second)
                }
        }
    }

    /**
     * Foreground time from ACTIVITY_RESUMED / ACTIVITY_PAUSED events — the same signal
     * Digital Wellbeing uses. queryUsageStats(INTERVAL_DAILY) is avoided because its
     * buckets don't line up with local midnight.
     */
    private fun collectDay(
        usm: UsageStatsManager,
        start: Long,
        end: Long,
    ): Map<String, Pair<Long, Int>> {
        val events = usm.queryEvents(start - LOOKBACK_MS, end)
        val resumed = HashMap<String, MutableSet<String>>() // package -> resumed activity classes
        val since = HashMap<String, Long>()                 // package -> foreground start
        val total = HashMap<String, Long>()
        val launches = HashMap<String, Int>()

        fun close(pkg: String, ts: Long) {
            val s = since.remove(pkg) ?: return
            val from = maxOf(s, start)
            val to = minOf(ts, end)
            if (to > from) total[pkg] = (total[pkg] ?: 0L) + (to - from)
        }

        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            val pkg = e.packageName ?: continue
            val ts = e.timeStamp
            when (e.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> {
                    val set = resumed.getOrPut(pkg) { mutableSetOf() }
                    if (set.isEmpty()) {
                        since[pkg] = ts
                        if (ts >= start) launches[pkg] = (launches[pkg] ?: 0) + 1
                    }
                    set += e.className.orEmpty()
                }
                UsageEvents.Event.ACTIVITY_PAUSED,
                UsageEvents.Event.ACTIVITY_STOPPED -> {
                    val set = resumed[pkg] ?: continue
                    set -= e.className.orEmpty()
                    if (set.isEmpty()) close(pkg, ts)
                }
                UsageEvents.Event.SCREEN_NON_INTERACTIVE,
                UsageEvents.Event.DEVICE_SHUTDOWN -> {
                    since.keys.toList().forEach { close(it, ts) }
                    resumed.clear()
                }
            }
        }
        // Apps still in the foreground at the end of the window.
        since.keys.toList().forEach { close(it, end) }

        return total
            .filterValues { it >= MIN_FOREGROUND_MS }
            .mapValues { (pkg, ms) -> ms to (launches[pkg] ?: 0) }
    }

    @Suppress("DEPRECATION")
    private fun labelFor(pm: PackageManager, pkg: String): String =
        try {
            pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            pkg
        }
}

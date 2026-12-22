package sk.usagesync.core.data

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Process
import java.time.LocalDate
import java.time.ZoneId

/**
 * One app's usage on one day. [pipMs] is extra time the app was visible behind another app's
 * foreground time (see [AppTotal]). [isSystem] marks launchers, system UI and other apps without a
 * launcher icon (see [UsageCollector]); the tools leave them out of totals by default. It is
 * null when the app is no longer installed, so the stored label and flag are kept. [hours]
 * splits both times by clock hour; only the collector fills it in.
 */
data class AppDay(
    val day: LocalDate,
    val pkg: String,
    val label: String,
    val foregroundMs: Long,
    val launches: Int,
    val isSystem: Boolean?,
    val pipMs: Long = 0L,
    val hours: List<HourUse> = emptyList(),
)

/**
 * One day's collected use. [cut] means Android had already dropped the start of the day.
 * [habits] is null only where a test builds one without.
 */
data class CollectedDay(
    val apps: List<AppDay>,
    val cut: Boolean,
    val habits: DayHabits? = null,
    /** The day's long sessions; they belong to [habits] and are stored with them. */
    val sessions: List<LongSession> = emptyList(),
    /** Android still had the hours before the day's midnight too, so nothing open at 00:00 is missed. */
    val lookedBack: Boolean = false,
)

object UsageCollector {

    /** Look back before midnight so an app already open at 00:00 is counted correctly. */
    private const val LOOKBACK_MS = 6 * 60 * 60 * 1000L

    /** Longer than Android keeps detailed events (about 7 to 10 days). */
    private const val RETENTION_MS = 60 * 24 * 60 * 60 * 1000L

    fun hasUsageAccess(context: Context): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java)
        val mode = ops.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName,
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /**
     * Collects the given days (local calendar days in the phone's timezone). Days Android no
     * longer has any events for are missing from the result: that is no data, not zero use.
     */
    fun collect(context: Context, days: Collection<LocalDate>): Map<LocalDate, CollectedDay> {
        val usm = context.getSystemService(UsageStatsManager::class.java)
        val pm = context.packageManager
        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val home = defaultHome(pm)
        val apps = HashMap<String, AppInfo>()

        val oldest = oldestEvent(usm, now) ?: return emptyMap()

        return days.mapNotNull { day ->
            val (start, end) = ForegroundTime.dayWindow(day, zone, now) ?: return@mapNotNull null
            val coverage = ForegroundTime.coverage(start, end, oldest)
            if (coverage == Coverage.NONE) return@mapNotNull null
            val hourly = HourlyUse(zone)
            val habits = HabitsCounter(day, zone, start, end)
            val dayEvents = events(usm, start - LOOKBACK_MS, end).onEach(habits::event)
            val info = { pkg: String -> apps.getOrPut(pkg) { appInfo(pm, pkg, home) } }
            // An uninstalled app (isSystem null) counts: it had a launcher icon when it was used.
            val counts = { pkg: String -> info(pkg).isSystem != true }
            val rows = ForegroundTime.compute(dayEvents, start, end, counts) { hourly.add(it); habits.interval(it) }.map { (pkg, t) ->
                val app = info(pkg)
                AppDay(day, pkg, app.label, t.foregroundMs, t.launches, app.isSystem, t.pipMs, hourly.hours(pkg))
            }
            val counted = rows.filter { it.isSystem != true }.mapTo(HashSet()) { it.pkg }
            val dayHabits = habits.result { it in counted }
            day to CollectedDay(rows, cut = coverage == Coverage.CUT, habits = dayHabits, sessions = habits.longSessions { it in counted }, lookedBack = oldest <= start - LOOKBACK_MS)
        }.toMap()
    }

    /** Time of the oldest event of any kind that Android still has; null if there is none. */
    private fun oldestEvent(usm: UsageStatsManager, now: Long): Long? {
        val events = usm.queryEvents(now - RETENTION_MS, now)
        val e = UsageEvents.Event()
        return if (events.getNextEvent(e)) e.timeStamp else null
    }

    /**
     * Foreground time comes from ACTIVITY_RESUMED / ACTIVITY_PAUSED events and picture-in-picture
     * time from the pause to ACTIVITY_STOPPED, which matches Digital Wellbeing (see [ForegroundTime]). queryUsageStats(INTERVAL_DAILY) is avoided because its buckets
     * don't line up with local midnight.
     */
    private fun events(usm: UsageStatsManager, from: Long, to: Long): Sequence<UsageEvent> = sequence {
        val events = usm.queryEvents(from, to)
        val e = UsageEvents.Event() // reused: only the needed fields are copied out
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            val kind = when (e.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> UsageEvent.Kind.RESUMED
                UsageEvents.Event.ACTIVITY_PAUSED -> UsageEvent.Kind.PAUSED
                UsageEvents.Event.ACTIVITY_STOPPED -> UsageEvent.Kind.STOPPED
                UsageEvents.Event.SCREEN_NON_INTERACTIVE,
                UsageEvents.Event.DEVICE_SHUTDOWN -> UsageEvent.Kind.SCREEN_OFF
                UsageEvents.Event.KEYGUARD_HIDDEN -> UsageEvent.Kind.UNLOCKED
                UsageEvents.Event.SCREEN_INTERACTIVE -> UsageEvent.Kind.SCREEN_ON
                else -> continue
            }
            // Keyguard and screen events belong to "android"; any package will do for them.
            val pkg = e.packageName ?: if (kind == UsageEvent.Kind.UNLOCKED || kind == UsageEvent.Kind.SCREEN_ON) "android" else continue
            yield(UsageEvent(pkg, e.className.orEmpty(), kind, e.timeStamp))
        }
    }

    private data class AppInfo(val label: String, val isSystem: Boolean?)

    /**
     * System means a home launcher or an app with no launcher icon (system UI, services,
     * keyboards, widget-only apps). The launcher-icon rule matches what people see as apps
     * better than FLAG_SYSTEM, which on Samsung also covers preinstalled Chrome or YouTube.
     * An app that is no longer installed gets its package name as label and isSystem null;
     * the DAO then keeps whatever was stored for it.
     */
    @Suppress("DEPRECATION")
    private fun appInfo(pm: PackageManager, pkg: String, home: String?): AppInfo =
        try {
            val label = pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString()
            AppInfo(label, isSystem = pkg == home || pm.getLaunchIntentForPackage(pkg) == null)
        } catch (_: PackageManager.NameNotFoundException) {
            AppInfo(pkg, isSystem = null)
        }

    /**
     * The launcher the phone actually uses. Not every package with a HOME filter: Settings has
     * one for its FallbackHome screen, and kids or car modes declare one too.
     */
    @Suppress("DEPRECATION")
    private fun defaultHome(pm: PackageManager): String? =
        pm.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName
            ?.takeIf { it != "android" } // the chooser, when no default is set
}

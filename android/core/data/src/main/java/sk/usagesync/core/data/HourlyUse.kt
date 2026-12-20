package sk.usagesync.core.data

import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** One app's use within one local clock hour (0 to 23); see [AppTotal] for the two times. */
data class HourUse(val hour: Int, val foregroundMs: Long, val pipMs: Long = 0L)

/**
 * Adds up one day's intervals per app and local clock hour. When the clocks go back, the
 * repeated hour is one entry of up to two hours; when they go forward, the skipped hour has
 * none.
 */
internal class HourlyUse(private val zone: ZoneId) {

    private val apps = HashMap<String, HashMap<Int, HourUse>>()

    fun add(interval: UsageInterval) {
        val hours = apps.getOrPut(interval.pkg) { HashMap() }
        var from = interval.from
        while (from < interval.until) {
            val local = Instant.ofEpochMilli(from).atZone(zone)
            val nextHour = local.truncatedTo(ChronoUnit.HOURS).plusHours(1).toInstant().toEpochMilli()
            val ms = minOf(nextHour, interval.until) - from
            val old = hours[local.hour] ?: HourUse(local.hour, 0L)
            hours[local.hour] =
                if (interval.pip) old.copy(pipMs = old.pipMs + ms) else old.copy(foregroundMs = old.foregroundMs + ms)
            from += ms
        }
    }

    /** The app's hours with use, earliest first. */
    fun hours(pkg: String): List<HourUse> = apps[pkg]?.values.orEmpty().sortedBy { it.hour }
}

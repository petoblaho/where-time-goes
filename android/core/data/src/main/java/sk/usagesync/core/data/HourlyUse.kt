package sk.usagesync.core.data

import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoField

/** One app's use within one local clock hour (0 to 23); see [AppTotal] for the two times. */
data class HourUse(val hour: Int, val foregroundMs: Long, val pipMs: Long = 0L)

/**
 * Adds up one day's intervals per app and local clock hour. When the clocks go back, the
 * repeated hour is one entry of up to two hours; when they go forward, the skipped hour has
 * none.
 */
internal class HourlyUse(private val zone: ZoneId) {

    private companion object {
        const val HOUR_MS = 3_600_000L
    }

    private val apps = HashMap<String, HashMap<Int, HourUse>>()

    fun add(interval: UsageInterval) {
        val hours = apps.getOrPut(interval.pkg) { HashMap() }
        var from = interval.from
        while (from < interval.until) {
            val instant = Instant.ofEpochMilli(from)
            val local = instant.atZone(zone)
            // Up to the next full hour on the clock, or to a clock change before that (Lord
            // Howe Island moves by half an hour). Both are after `from`, so the loop ends.
            val toNextHour = HOUR_MS - local.get(ChronoField.MILLI_OF_DAY) % HOUR_MS
            val clockChange = zone.rules.nextTransition(instant)?.instant?.toEpochMilli() ?: Long.MAX_VALUE
            val ms = minOf(from + toNextHour, clockChange, interval.until) - from
            val old = hours[local.hour] ?: HourUse(local.hour, 0L)
            hours[local.hour] =
                if (interval.pip) old.copy(pipMs = old.pipMs + ms) else old.copy(foregroundMs = old.foregroundMs + ms)
            from += ms
        }
    }

    /** The app's hours with use, earliest first. */
    fun hours(pkg: String): List<HourUse> = apps[pkg]?.values.orEmpty().sortedBy { it.hour }
}

package sk.usagesync.core.data

import org.junit.Assert.assertEquals
import org.junit.Test
import sk.usagesync.core.data.UsageEvent.Kind.PAUSED
import sk.usagesync.core.data.UsageEvent.Kind.RESUMED
import sk.usagesync.core.data.UsageEvent.Kind.STOPPED
import java.time.LocalDate
import java.time.ZoneId

class HourlyUseTest {

    private val min = 60_000L
    private val zone = ZoneId.of("Europe/Bratislava")

    private fun at(day: LocalDate, hour: Int, minute: Int) =
        day.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    private fun hoursOf(from: Long, until: Long, pip: Boolean = false) =
        HourlyUse(zone).apply { add(UsageInterval("a", from, until, pip)) }.hours("a")

    @Test
    fun `an interval is split at local clock hours`() {
        val day = LocalDate.of(2026, 12, 8)

        assertEquals(
            listOf(HourUse(9, 10 * min), HourUse(10, 60 * min), HourUse(11, 5 * min)),
            hoursOf(at(day, 9, 50), at(day, 11, 5)),
        )
    }

    @Test
    fun `an interval ending on the hour doesn't touch the next one`() {
        val day = LocalDate.of(2026, 12, 8)

        assertEquals(listOf(HourUse(9, 60 * min)), hoursOf(at(day, 9, 0), at(day, 10, 0)))
    }

    @Test
    fun `the repeated hour in autumn counts twice and the skipped one in spring not at all`() {
        val autumn = LocalDate.of(2026, 10, 25)
        assertEquals(
            listOf(HourUse(1, 60 * min), HourUse(2, 120 * min), HourUse(3, 60 * min)),
            hoursOf(at(autumn, 1, 0), at(autumn, 4, 0)),
        )

        val spring = LocalDate.of(2026, 3, 29)
        assertEquals(
            listOf(HourUse(1, 60 * min), HourUse(3, 60 * min)),
            hoursOf(at(spring, 1, 0), at(spring, 4, 0)),
        )
    }

    @Test
    fun `a half-hour clock change is split correctly both ways`() {
        val lordHowe = ZoneId.of("Australia/Lord_Howe")
        fun hours(day: LocalDate): List<HourUse> {
            val from = day.atTime(1, 0).atZone(lordHowe).toInstant().toEpochMilli()
            val until = day.atTime(4, 0).atZone(lordHowe).toInstant().toEpochMilli()
            return HourlyUse(lordHowe).apply { add(UsageInterval("a", from, until, pip = false)) }.hours("a")
        }

        // 02:00 goes back to 01:30.
        assertEquals(
            listOf(HourUse(1, 90 * min), HourUse(2, 60 * min), HourUse(3, 60 * min)),
            hours(LocalDate.of(2026, 4, 5)),
        )
        // 02:00 goes forward to 02:30.
        assertEquals(
            listOf(HourUse(1, 60 * min), HourUse(2, 30 * min), HourUse(3, 60 * min)),
            hours(LocalDate.of(2026, 10, 4)),
        )
    }

    @Test
    fun `an app without use has no hours`() {
        assertEquals(emptyList<HourUse>(), HourlyUse(zone).hours("a"))
    }

    @Test
    fun `the hours of every app add up to its day, clipped at midnight`() {
        val day = LocalDate.of(2026, 12, 8)
        val (start, end) = ForegroundTime.dayWindow(day, zone, now = Long.MAX_VALUE)!!
        val events = sequenceOf(
            UsageEvent("yt", "Main", RESUMED, start - 20 * min),
            UsageEvent("yt", "Main", PAUSED, start + 70 * min), // picture-in-picture from here
            UsageEvent("chat", "Main", RESUMED, start + 70 * min),
            UsageEvent("yt", "Main", STOPPED, start + 130 * min),
            UsageEvent("chat", "Main", PAUSED, start + 135 * min),
            UsageEvent("chat", "Main", STOPPED, start + 135 * min),
            UsageEvent("yt", "Main", RESUMED, end - 10 * min),
        )
        val hourly = HourlyUse(zone)

        val totals = ForegroundTime.compute(events, start, end, onInterval = hourly::add)

        assertEquals(
            listOf(HourUse(0, 60 * min), HourUse(1, 10 * min, 50 * min), HourUse(2, 0, 10 * min), HourUse(23, 10 * min)),
            hourly.hours("yt"),
        )
        totals.forEach { (pkg, total) ->
            assertEquals(total.foregroundMs, hourly.hours(pkg).sumOf { it.foregroundMs })
            assertEquals(total.pipMs, hourly.hours(pkg).sumOf { it.pipMs })
        }
    }
}

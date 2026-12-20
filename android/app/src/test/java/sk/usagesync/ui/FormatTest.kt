package sk.usagesync.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

class FormatTest {

    @Test
    fun `durations round to whole minutes half up`() {
        assertEquals("0m", formatDuration(29_999))
        assertEquals("1m", formatDuration(30_000))
        assertEquals("59m", formatDuration(59 * 60_000L))
        assertEquals("1h", formatDuration(60 * 60_000L))
        assertEquals("1h 05m", formatDuration(65 * 60_000L))
        assertEquals("2h", formatDuration(119 * 60_000L + 30_000))
    }

    @Test
    fun `day titles`() {
        val today = LocalDate.of(2026, 12, 10)
        assertEquals("Today", dayTitle(today, today))
        assertEquals("Yesterday", dayTitle(today.minusDays(1), today))
        assertEquals("Tue 8 Dec", dayTitle(today.minusDays(2), today, Locale.ENGLISH))
    }

    @Test
    fun `the updated time names the day when it isn't today`() {
        val zone = ZoneId.of("Europe/Bratislava")
        val today = LocalDate.of(2026, 12, 10)
        fun at(day: LocalDate, h: Int, m: Int) = day.atTime(h, m).atZone(zone).toInstant().toEpochMilli()

        assertEquals("10:42", formatUpdated(at(today, 10, 42), today, zone, Locale.UK))
        assertEquals("yesterday 22:42", formatUpdated(at(today.minusDays(1), 22, 42), today, zone, Locale.UK))
        assertEquals("8 Dec 10:02", formatUpdated(at(today.minusDays(2), 10, 2), today, zone, Locale.UK))
    }

    @Test
    fun `byte sizes`() {
        assertEquals("812 B", formatBytes(812, Locale.UK))
        assertEquals("1.0 KB", formatBytes(1024, Locale.UK))
        assertEquals("48 KB", formatBytes(48 * 1024, Locale.UK))
        assertEquals("1.5 MB", formatBytes(3 * 1024 * 1024 / 2, Locale.UK))
        assertEquals("2.0 GB", formatBytes(2L * 1024 * 1024 * 1024, Locale.UK))
        assertEquals("1.0 MB", formatBytes(1_048_575, Locale.UK))
        assertEquals("10 KB", formatBytes(10_230, Locale.UK))
    }

    @Test
    fun `spoken durations use words`() {
        assertEquals("0 minutes", spokenDuration(0))
        assertEquals("1 hour", spokenDuration(60 * 60_000L))
        assertEquals("2 hours 1 minute", spokenDuration(121 * 60_000L))
    }

    @Test
    fun `today is compared with the usual day by now, and a few minutes are no news`() {
        val min = 60_000L
        assertEquals("20m less than usual by now", usualComparison(100 * min, 120 * min))
        assertEquals("1h 10m more than usual by now", usualComparison(190 * min, 120 * min))
        assertEquals("About your usual by now", usualComparison(125 * min, 120 * min))
        assertEquals("About your usual by now", usualComparison(115 * min, 120 * min))
        assertEquals("6m more than usual by now", usualComparison(126 * min, 120 * min))
    }

    @Test
    fun `the usual time by now takes earlier hours in full and the current one in part`() {
        val min = 60_000L
        val day = mapOf(8 to 30 * min, 9 to 60 * min, 20 to 40 * min)
        val quiet = mapOf(9 to 20 * min)

        // By 9:30: 30 + half of 60 = 60 minutes on two days, and half of 20 = 10 minutes on the quiet one.
        assertEquals(130.0 / 3 * min, usualByNow(listOf(day, quiet, day.minus(20)), java.time.LocalTime.of(9, 30))!!, 1.0)
        assertEquals(0.0, usualByNow(listOf(day, day, day), java.time.LocalTime.MIDNIGHT)!!, 0.0)
        assertEquals(null, usualByNow(listOf(day, day), java.time.LocalTime.NOON)) // two days are too few
    }

    @Test
    fun `a day is compared by the minutes shown`() {
        val min = 60_000L
        assertEquals("38m less than all of yesterday", comparison(252 * min, 290 * min, isToday = true))
        assertEquals("1h 05m more than the day before", comparison(165 * min, 100 * min, isToday = false))
        assertEquals("Same as the day before", comparison(100 * min + 10_000, 100 * min, isToday = false))
    }

    @Test
    fun `the busiest hour is spoken`() {
        assertEquals(
            "Time per hour. Most between 20:00 and 21:00: 34 minutes.",
            hoursDescription(mapOf(7 to 60_000L, 20 to 34 * 60_000L)),
        )
    }
}

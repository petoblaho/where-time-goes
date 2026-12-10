package sk.usagesync.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

class FormatTest {

    @Test
    fun `durations round to whole minutes half up`() {
        assertEquals("0 min", formatDuration(29_999))
        assertEquals("1 min", formatDuration(30_000))
        assertEquals("59 min", formatDuration(59 * 60_000L))
        assertEquals("1 h", formatDuration(60 * 60_000L))
        assertEquals("1 h 5 min", formatDuration(65 * 60_000L))
        assertEquals("2 h", formatDuration(119 * 60_000L + 30_000))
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
}

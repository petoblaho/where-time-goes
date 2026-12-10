package sk.usagesync.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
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
}

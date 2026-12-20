package sk.usagesync.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import sk.usagesync.core.tools.AppDayPoint
import sk.usagesync.core.tools.AppUsage
import sk.usagesync.core.tools.DailyTotals
import sk.usagesync.core.tools.DayTotal
import java.time.LocalDate

class HistoryTest {

    private val d1 = LocalDate.of(2026, 12, 1)
    private val d2 = d1.plusDays(1)
    private val d3 = d1.plusDays(2)
    private val totals = DailyTotals(
        listOf(DayTotal(d1, null, null), DayTotal(d2, 5_000, 1), DayTotal(d3, 9_000, 2)),
        averageMs = 7_000.0,
    )

    @Test
    fun `days without the app are zero, days without data are null`() {
        val usage = AppUsage("a", "App A", listOf(AppDayPoint(d3, 4_000, 2)), 4_000, 2)

        val h = appHistory("a", totals, usage)

        assertEquals(listOf(d1, d2, d3), h.days)
        assertEquals(listOf(null, 0L, 4_000L), h.values)
        assertEquals(2_000.0, h.averageMs!!, 1e-9)
        assertEquals("App A", h.label)
    }

    @Test
    fun `an app not used in the period keeps its package as label`() {
        val h = appHistory("com.example", totals, usage = null)

        assertEquals("com.example", h.label)
        assertEquals(0L, h.totalMs)
        assertEquals(listOf(null, 0L, 0L), h.values)
    }

    @Test
    fun `today's partial day is shown but not averaged`() {
        val partial = DailyTotals(listOf(DayTotal(d2, 5_000, 1), DayTotal(d3, 1_000, 1, partial = true)), 5_000.0)
        val usage = AppUsage("a", "App A", listOf(AppDayPoint(d2, 4_000, 1), AppDayPoint(d3, 1_000, 1)), 5_000, 2)

        val h = appHistory("a", partial, usage)

        assertEquals(listOf(4_000L, 1_000L), h.values)
        assertEquals(4_000.0, h.averageMs!!, 1e-9)
    }

    @Test
    fun `no data at all has no average`() {
        val h = appHistory("a", DailyTotals(listOf(DayTotal(d1, null, null)), null), null)

        assertNull(h.averageMs)
    }

    @Test
    fun `the chart description names the average and the busiest day`() {
        assertEquals(
            "Daily time from Tue 1 Dec to Today. Average 2 minutes. Most on Today: 3 minutes.",
            chartDescription(listOf(d1, d2, d3), listOf(null, 60_000L, 180_000L), 120_000.0, today = d3),
        )
    }
}

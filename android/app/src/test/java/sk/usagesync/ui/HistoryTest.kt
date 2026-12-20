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

        val h = appHistory("a", totals, usage, share = 0.5)

        assertEquals(listOf(d1, d2, d3), h.days.map { it.day })
        assertEquals(listOf(null, 0L, 4_000L), h.days.map { it.ms })
        assertEquals(2_000.0, h.averageMs!!, 1e-9)
        assertEquals("App A", h.label)
    }

    @Test
    fun `an app not used in the period keeps its package as label`() {
        val h = appHistory("com.example", totals, usage = null, share = 0.0)

        assertEquals("com.example", h.label)
        assertEquals(0L, h.weekMs)
        assertEquals(listOf(null, 0L, 0L), h.days.map { it.ms })
    }

    @Test
    fun `today's partial day is shown but not averaged`() {
        val partial = DailyTotals(listOf(DayTotal(d2, 5_000, 1), DayTotal(d3, 1_000, 1, partial = true)), 5_000.0)
        val usage = AppUsage("a", "App A", listOf(AppDayPoint(d2, 4_000, 1), AppDayPoint(d3, 1_000, 1)), 5_000, 2)

        val h = appHistory("a", partial, usage, share = 0.5)

        assertEquals(listOf(4_000L, 1_000L), h.days.map { it.ms })
        assertEquals(4_000.0, h.averageMs!!, 1e-9)
    }

    @Test
    fun `no data at all has no average`() {
        val h = appHistory("a", DailyTotals(listOf(DayTotal(d1, null, null)), null), null, share = 0.0)

        assertNull(h.averageMs)
    }

    @Test
    fun `the chart description names the average and the busiest day`() {
        assertEquals(
            "Daily time from Tue 1 Dec to Today. Average 2 minutes. Most on Today: 3 minutes.",
            chartDescription(listOf(d1, d2, d3), listOf(null, 60_000L, 180_000L), 120_000.0, today = d3),
        )
    }

    @Test
    fun `the average and total cover the last 7 days only`() {
        val days = (0 until 10).map { AppHistoryDay(d1.plusDays(it.toLong()), if (it < 3) 100_000L else 7_000L, 1) }

        val h = AppHistory("a", "A", days, 0.1)

        assertEquals(49_000L, h.weekMs)
        assertEquals(7_000.0, h.averageMs!!, 1e-9)
    }

    @Test
    fun `weeks start on Monday, and unfinished or incomplete ones are marked`() {
        val end = LocalDate.of(2026, 12, 8) // a Tuesday
        val count = detailDays(end)
        val days = (0 until count).map { i ->
            val day = end.minusDays(count - 1L - i)
            // Collected from Thursday 26 November on.
            AppHistoryDay(day, if (day < LocalDate.of(2026, 11, 26)) null else 60_000L, 1)
        }

        val weeks = weeks(days, today = end)

        assertEquals((43..50).toList(), weeks.map { it.number })
        assertEquals(listOf(null, null, null, null, null, 4, 7, 2), weeks.map { it.ms?.div(60_000)?.toInt() })
        assertEquals(listOf(48), weeks.filter { it.gaps }.map { it.number })
        assertEquals(listOf(50), weeks.filter { it.unfinished }.map { it.number })
        assertEquals("Time per week. Most in week 49: 7 minutes.", weeksDescription(weeks))
    }

    @Test
    fun `a week that ended on a past Sunday is finished, today's Sunday isn't`() {
        val sunday = LocalDate.of(2026, 12, 6)
        val days = (0 until detailDays(sunday)).map { AppHistoryDay(sunday.minusDays(it.toLong()), 1L, 1) }.reversed()

        assertEquals(false, weeks(days, today = sunday.plusDays(2)).last().unfinished)
        assertEquals(true, weeks(days, today = sunday).last().unfinished)
    }
}

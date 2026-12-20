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

    private fun dayTotals(vararg ms: Long?, partialLast: Boolean = false): DailyTotals {
        val days = ms.mapIndexed { i, v -> DayTotal(d1.plusDays(i.toLong()), v, v?.let { 1 }, partial = partialLast && i == ms.lastIndex) }
        val whole = days.filter { !it.partial }.mapNotNull { it.foregroundMs }
        return DailyTotals(days, if (whole.isEmpty()) null else whole.average())
    }

    @Test
    fun `the takeaway compares the average with the days before`() {
        val hour = 3_600_000L
        val week = dayTotals(hour, hour, hour, 2 * hour)

        assertEquals("22m a day less than the 4 days before", trendTakeaway(week, 1.25 * hour + 22 * 60_000))
        assertEquals("1h 05m a day more than the 4 days before", trendTakeaway(week, 10.0 * 60_000))
        assertEquals("About the same as the 4 days before", trendTakeaway(week, 1.25 * hour + 4 * 60_000))
        assertEquals("22 minutes a day less than the 4 days before", trendTakeaway(week, 1.25 * hour + 22 * 60_000, ::spokenDuration))
    }

    @Test
    fun `no takeaway without enough whole days on either side`() {
        val hour = 3_600_000L

        assertNull(trendTakeaway(dayTotals(hour, hour, hour), null))
        assertNull(trendTakeaway(dayTotals(hour, hour, null, null), hour.toDouble()))
        // Today isn't over, so it doesn't count as a third day.
        assertNull(trendTakeaway(dayTotals(hour, hour, hour, partialLast = true), hour.toDouble()))
    }

    @Test
    fun `the lightest and heaviest day are whole days`() {
        val min = 60_000L
        // The last day has the least so far but isn't over.
        val week = dayTotals(80 * min, 302 * min, null, 120 * min, 5 * min, partialLast = true)

        assertEquals(
            "Lightest day: Tue 1 Dec, 1h 20m. Heaviest: Wed 2 Dec, 5h 02m.",
            lightAndHeavy(week, today = d1.plusDays(4)),
        )
        assertNull(lightAndHeavy(dayTotals(80 * min, 90 * min), today = d1.plusDays(4)))
        assertNull(lightAndHeavy(dayTotals(80 * min, 80 * min, 80 * min), today = d1.plusDays(4)))
    }

    @Test
    fun `opens a day and time per open come from the last week's whole days`() {
        val min = 60_000L
        val days = (0 until 8).map { AppHistoryDay(d1.plusDays(it.toLong()), 48 * min, 12) } +
            AppHistoryDay(d1.plusDays(8), 1 * min, 1, partial = true)

        assertEquals("About 12 opens a day · about 4m each", openHabit(AppHistory("a", "A", days, 0.1)))
        assertEquals("About 12 opens a day · about 4 minutes each", openHabit(AppHistory("a", "A", days, 0.1), ::spokenDuration))
    }

    @Test
    fun `rare or short opens are worded, unopened apps say nothing`() {
        val min = 60_000L
        fun week(ms: Long, opens: List<Int>) = AppHistory("a", "A", opens.mapIndexed { i, n -> AppHistoryDay(d1.plusDays(i.toLong()), ms, n) }, 0.1)

        assertEquals("Less than one open a day · about 14m each", openHabit(week(2 * min, listOf(1, 0, 0, 0, 0, 0, 0))))
        assertEquals("About 1 open a day · under a minute each", openHabit(week(min / 2, listOf(1, 1, 1))))
        assertNull(openHabit(week(2 * min, listOf(0, 0, 0))))
        assertNull(openHabit(AppHistory("a", "A", listOf(AppHistoryDay(d1, null, null)), 0.0)))
        assertNull(openHabit(AppHistory("a", "A", listOf(AppHistoryDay(d1, min, 3, partial = true)), 0.0)))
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

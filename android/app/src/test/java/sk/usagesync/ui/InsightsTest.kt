package sk.usagesync.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import sk.usagesync.core.data.DayHabits
import sk.usagesync.core.data.LongSession
import sk.usagesync.core.tools.RankedApp
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

class InsightsTest {

    private val today = LocalDate.of(2026, 12, 20)
    private val min = 60_000L

    private fun insight(pickups: Int, quick: Int = 0, first: LocalTime? = null, last: LocalTime? = null, night: Long = 0) =
        DayInsight(pickups, quick, longestSessionMs = 10 * min, first, last, night)

    private fun week(vararg insights: DayInsight?, todayInsight: DayInsight? = null) = Insights(
        days = insights.mapIndexed { i, it -> InsightDay(today.minusDays(insights.size - i.toLong()), it) } +
            InsightDay(today, todayInsight, partial = true),
        mostOpened = emptyList(),
    )

    @Test
    fun `averages leave out today and days without habits`() {
        val w = week(insight(40, quick = 10), null, insight(60, quick = 30), todayInsight = insight(5, quick = 5))

        assertEquals(50.0, w.pickupsAverage!!, 0.0)
        assertEquals(20.0, w.quickChecksAverage!!, 0.0)
        // The share counts today's pickups too: they are real pickups, only the day isn't over.
        assertEquals(45.0 / 105, w.quickCheckShare!!, 1e-9)
        assertEquals(5, w.today!!.pickups)
    }

    @Test
    fun `without a whole day there is no average`() {
        val w = week(null, null, todayInsight = insight(12))

        assertTrue(w.hasAny)
        assertNull(w.pickupsAverage)
        assertNull(w.busiestDay)
    }

    @Test
    fun `usual first and last use are the middle day's, not pulled by one late night`() {
        val w = week(
            insight(1, first = LocalTime.of(7, 0), last = LocalTime.of(22, 0)),
            insight(1, first = LocalTime.of(0, 30), last = LocalTime.of(23, 50)),
            insight(1, first = LocalTime.of(7, 20), last = LocalTime.of(22, 30)),
        )

        assertEquals(LocalTime.of(7, 0), w.usualFirstUse)
        assertEquals(LocalTime.of(22, 30), w.usualLastUse)
    }

    @Test
    fun `the busiest day is a whole day`() {
        val w = week(insight(40), insight(90), todayInsight = insight(120))

        assertEquals(today.minusDays(1), w.busiestDay!!.day)
    }

    @Test
    fun `notes describe, they don't judge`() {
        assertEquals("Most pickups last under 2 minutes. That's often the unlock, glance, lock loop.", quickCheckNote(0.6))
        assertEquals("About 30 % of pickups last under 2 minutes.", quickCheckNote(0.3))
        assertNull(quickCheckNote(null))
        assertEquals("12 today so far", pickupsNote(12, 50.0))
        assertEquals("70 today so far, more than a usual day", pickupsNote(70, 50.0))
        assertNull(pickupsNote(null, 50.0))
    }

    @Test
    fun `stored habits become local times`() {
        val at = today.atTime(7, 15).toInstant(ZoneOffset.ofHours(1)).toEpochMilli()
        val insight = DayHabits(3, 1, 5 * min, at, null, 0).toInsight(ZoneOffset.ofHours(1))

        assertEquals(LocalTime.of(7, 15), insight.firstUse)
        assertNull(insight.lastUse)
    }

    @Test
    fun `with hours turned off there are no times of day`() {
        val off = DayInsight(10, 2, 5 * min, null, null, null)
        val w = week(off, off)

        assertTrue(!w.hasTimesOfDay)
        assertNull(w.lateNightAverageMs)
        assertNull(w.usualFirstUse)
        assertEquals(10.0, w.pickupsAverage!!, 0.0)
    }

    @Test
    fun `an app open at midnight makes the last use the end of the day`() {
        val zone = ZoneOffset.UTC
        val midnight = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

        assertEquals(LocalTime.MAX, DayHabits(1, 0, min, null, midnight, 0).toInsight(zone).lastUse)
    }

    @Test
    fun `days Android cut short alone are nothing to show`() {
        val w = Insights(listOf(InsightDay(today.minusDays(3), insight(20), partial = true), InsightDay(today, null, partial = true)), emptyList())

        assertTrue(!w.hasAny)
    }

    @Test
    fun `opens per day round to something readable`() {
        assertEquals("less than 1 a day", perDay(3, 7))
        assertEquals("about 70 a day", perDay(140, 2))
        assertEquals("about 1 a day", perDay(1, 0))
    }

    @Test
    fun `opens a day are short, and never a zero`() {
        assertEquals("20×", opensADay(140, 7))
        assertEquals("<1×", opensADay(3, 7))
        assertEquals("1×", opensADay(1, 0))
    }

    @Test
    fun `the late part of the day's line starts at 23`() {
        assertEquals(0f, lateShare(LocalTime.of(7, 0), LocalTime.of(22, 30)), 0f)
        // 7:00 to 23:30 is 990 minutes, 30 of them late.
        assertEquals(30f / 990f, lateShare(LocalTime.of(7, 0), LocalTime.of(23, 30)), 0.0001f)
        // A day that only starts late is late all along.
        assertEquals(1f, lateShare(LocalTime.of(23, 10), LocalTime.of(23, 50)), 0f)
        // A last app at 0:40 is after midnight: 7:00 to 0:40 is 1060 minutes, 100 of them from 23:00.
        assertEquals(100f / 1060f, lateShare(LocalTime.of(7, 0), LocalTime.of(0, 40)), 0.0001f)
        assertEquals(0f, lateShare(LocalTime.of(7, 0), LocalTime.of(7, 0)), 0f)
    }

    @Test
    fun `a tally mark stands for more pickups only when they don't fit`() {
        assertEquals(1, tallyUnit(64, 100))
        assertEquals(1, tallyUnit(100, 100))
        assertEquals(2, tallyUnit(101, 100))
        assertEquals(5, tallyUnit(450, 100))
        assertEquals(10, tallyUnit(980, 100))
        assertEquals(20, tallyUnit(1200, 100))
        assertEquals(1, tallyUnit(0, 100))
    }

    @Test
    fun `the phone's day is as long as from its first app to its last`() {
        assertEquals(16 * 60 + 48, dayLengthMinutes(LocalTime.of(6, 48), LocalTime.of(23, 36)))
        // A last app at 0:40 is after midnight.
        assertEquals(17 * 60 + 40, dayLengthMinutes(LocalTime.of(7, 0), LocalTime.of(0, 40)))
        assertEquals(0, dayLengthMinutes(LocalTime.of(7, 0), LocalTime.of(7, 0)))
    }

    @Test
    fun `a session is watching when video apps had more than half of it, and is named after its biggest app of that kind`() {
        val isVideo = { pkg: String -> pkg == "yt" || pkg == "nf" }
        val label = { pkg: String -> pkg.uppercase() }

        assertEquals(SessionInsight(50 * min, watching = true, app = "YT"), LongSession(mapOf("yt" to 40 * min, "chat" to 10 * min)).toInsight(isVideo, label))
        // Two video apps together are more than half, though the chat is the biggest single app.
        assertEquals(SessionInsight(50 * min, watching = true, app = "YT"), LongSession(mapOf("yt" to 15 * min, "nf" to 14 * min, "chat" to 21 * min)).toInsight(isVideo, label))
        // Exactly half is not mostly watching.
        assertEquals(SessionInsight(40 * min, watching = false, app = "CHAT"), LongSession(mapOf("yt" to 20 * min, "chat" to 20 * min)).toInsight(isVideo, label))
    }

    @Test
    fun `the longest watching and the longest of everything else are found over the week`() {
        val today = LocalDate.of(2026, 12, 20)
        fun day(back: Long, sessions: List<SessionInsight>?) =
            InsightDay(today.minusDays(back), DayInsight(10, 2, 60 * min, null, null, null), sessions = sessions)
        val film = SessionInsight(95 * min, watching = true, app = "Netflix")
        val scroll = SessionInsight(35 * min, watching = false, app = "Instagram")
        val week = Insights(
            days = listOf(
                day(3, null),
                day(2, listOf(film, SessionInsight(20 * min, watching = false, app = "Chrome"))),
                day(1, listOf(SessionInsight(30 * min, watching = true, app = "YouTube"), scroll)),
            ),
            mostOpened = emptyList(),
        )

        assertTrue(week.hasLongSessions)
        assertEquals(today.minusDays(2) to film, week.longestWatching?.let { it.first.day to it.second })
        assertEquals(today.minusDays(1) to scroll, week.longestOther?.let { it.first.day to it.second })
        assertNull(Insights(listOf(day(1, listOf(scroll))), emptyList()).longestWatching)
        assertTrue(!Insights(listOf(day(1, null)), emptyList()).hasLongSessions)
    }
}

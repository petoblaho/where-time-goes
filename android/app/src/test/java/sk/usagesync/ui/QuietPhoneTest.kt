package sk.usagesync.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import sk.usagesync.core.data.QuietStep
import sk.usagesync.core.tools.RankedApp
import java.time.LocalDate
import java.time.LocalTime

class QuietPhoneTest {

    private val today = LocalDate.of(2026, 12, 20)
    private val min = 60_000L
    private val clock: (LocalTime) -> String = { "%d:%02d".format(it.hour, it.minute) }

    private fun week(last: LocalTime?, opened: List<RankedApp> = emptyList()) = Insights(
        days = (2 downTo 1).map {
            InsightDay(today.minusDays(it.toLong()), DayInsight(60, 20, 10 * min, LocalTime.of(7, 0), last, 0))
        },
        mostOpened = opened,
    )

    @Test
    fun `grey starts an hour before the phone's day usually ends, on the half hour`() {
        assertEquals(LocalTime.of(22, 30), greyFrom(LocalTime.of(23, 40)))
        assertEquals(LocalTime.of(22, 0), greyFrom(LocalTime.of(23, 29)))
        assertEquals(LocalTime.of(23, 30), greyFrom(LocalTime.of(0, 45))) // a day that ends after midnight
        assertEquals(LocalTime.of(22, 30), greyFrom(LocalTime.MAX)) // an app still open at midnight
        assertNull(greyFrom(LocalTime.of(15, 0))) // not an evening: no hour is suggested
        assertNull(greyFrom(null))
    }

    @Test
    fun `the changes name the person's own hour and most-opened app`() {
        val items = quietItems(
            week(LocalTime.of(23, 40), listOf(RankedApp(1, "ig", "Instagram", 120 * min, 40, 0.5))),
            done = mapOf(QuietStep.NOTIFICATIONS_OFF to "ig"),
            time = clock,
        )

        assertEquals(listOf(QuietStep.GREY_EVENINGS, QuietStep.NOTIFICATIONS_OFF, QuietStep.OFF_HOME_SCREEN), items.map { it.step })
        assertEquals("Grey screen from 22:30", items[0].title)
        assertEquals(
            "Your phone's day usually ends around 23:40. Colour is much of the pull. " +
                "Bedtime mode (Sleep mode on Samsung) can switch it off on a schedule.",
            items[0].reason,
        )
        assertEquals("Instagram notifications off", items[1].title)
        assertEquals("You open Instagram about 20 a day, more than any other app. Fewer pings, fewer pickups.", items[1].reason)
        assertEquals(listOf(false, true, false), items.map { it.done })
        assertNull(items[2].action)
    }

    @Test
    fun `a step done for another app is open again, and without apps only grey is offered`() {
        val other = quietItems(
            week(LocalTime.of(23, 40), listOf(RankedApp(1, "yt", "YouTube", 120 * min, 40, 0.5))),
            done = mapOf(QuietStep.NOTIFICATIONS_OFF to "ig", QuietStep.GREY_EVENINGS to ""),
            time = clock,
        )
        assertEquals(listOf(true, false, false), other.map { it.done })

        val plain = quietItems(week(last = null), emptyMap(), clock)
        assertEquals(listOf("Grey screen in the evening"), plain.map { it.title })
        assertEquals("Colour is much of the pull. Bedtime mode (Sleep mode on Samsung) can switch it off on a schedule.", plain.single().reason)
    }
}

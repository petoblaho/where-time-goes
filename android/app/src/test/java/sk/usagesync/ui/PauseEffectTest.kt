package sk.usagesync.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class PauseEffectTest {

    private val min = 60_000L
    private val today = LocalDate.of(2026, 12, 20)
    private fun days(from: LocalDate, count: Int) = (0 until count).map { from.plusDays(it.toLong()) }

    @Test
    fun `the last 14 days are compared with the 14 days before the pause`() {
        val since = today.minusDays(20)
        val before = days(since.minusDays(14), 14)
        val between = days(since, 6)
        val after = days(today.minusDays(14), 14)
        val used = before.associateWith { 72 * min } + between.associateWith { 500 * min } + after.associateWith { 48 * min }

        val effect = pauseEffect("yt", "YouTube", since, today, (before + between + after).toSet(), used)

        assertEquals(PauseEffect("yt", "YouTube", 72.0 * min, 48.0 * min), effect)
    }

    @Test
    fun `a whole day without the app is a day of no use, a day not collected doesn't count`() {
        val since = today.minusDays(14)
        val before = days(since.minusDays(14), 14)
        val after = days(since, 14)
        // Before: 10 whole days, the app used on 5 of them. After: every day whole, used on none.
        val whole = (before.take(10) + after).toSet()
        val used = before.take(5).associateWith { 60 * min } + before.drop(10).associateWith { 600 * min }

        val effect = pauseEffect("yt", "YouTube", since, today, whole, used)!!

        assertEquals(30.0 * min, effect.beforeMs, 1e-6)
        assertEquals(0.0, effect.afterMs, 1e-6)
    }

    @Test
    fun `nothing is said while the pause is young or a side has too few whole days`() {
        val all = days(today.minusDays(60), 60).toSet()

        assertNull(pauseEffect("yt", "YouTube", today.minusDays(13), today, all, emptyMap()))
        // Collected only from the day the pause began: there is no before.
        val since = today.minusDays(20)
        assertNull(pauseEffect("yt", "YouTube", since, today, days(since, 20).toSet(), emptyMap()))
        // Six whole days of the last fourteen are too few.
        assertNull(pauseEffect("yt", "YouTube", since, today, (days(since.minusDays(14), 14) + days(today.minusDays(6), 6)).toSet(), emptyMap()))
    }

    @Test
    fun `less, more and the same are said equally plainly`() {
        fun line(before: Long, after: Long) = pauseEffectLine(PauseEffect("yt", "YouTube", before.toDouble() * min, after.toDouble() * min))

        assertEquals("YouTube: 24m a day less than before the pause (48m, was 1h 12m).", line(72, 48))
        assertEquals("YouTube: 10m a day more than before the pause (1h 22m, was 1h 12m).", line(72, 82))
        assertEquals("YouTube: about the same as before the pause (1h 10m a day).", line(72, 70))
        assertEquals(
            "YouTube: 24 minutes a day less than before the pause (48 minutes, was 1 hour 12 minutes).",
            pauseEffectLine(PauseEffect("yt", "YouTube", 72.0 * min, 48.0 * min), ::spokenDuration),
        )
    }
}

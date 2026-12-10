package sk.usagesync.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import sk.usagesync.core.data.UsageEvent.Kind.PAUSED
import sk.usagesync.core.data.UsageEvent.Kind.RESUMED
import sk.usagesync.core.data.UsageEvent.Kind.SCREEN_OFF
import java.time.LocalDate
import java.time.ZoneId

class ForegroundTimeTest {

    private val sec = 1_000L
    private val min = 60 * sec
    private val hour = 60 * min

    // A day window from 0 to 24 h; events before 0 are the look-back.
    private val start = 0L
    private val end = 24 * hour

    private fun resumed(pkg: String, ts: Long, cls: String = "Main") = UsageEvent(pkg, cls, RESUMED, ts)
    private fun paused(pkg: String, ts: Long, cls: String = "Main") = UsageEvent(pkg, cls, PAUSED, ts)
    private fun screenOff(ts: Long) = UsageEvent("android", "", SCREEN_OFF, ts)

    private fun compute(vararg events: UsageEvent) = ForegroundTime.compute(events.asSequence(), start, end)

    @Test
    fun `a single session counts its time and one launch`() {
        val r = compute(resumed("a", 1 * hour), paused("a", 1 * hour + 10 * min))

        assertEquals(EventTotal(10 * min, 1), r["a"])
    }

    @Test
    fun `an app open across midnight counts only from midnight and no launch`() {
        val r = compute(resumed("a", -30 * min), paused("a", 20 * min))

        assertEquals(EventTotal(20 * min, 0), r["a"])
    }

    @Test
    fun `an app still open at the end of the window counts up to the end`() {
        val r = compute(resumed("a", end - 5 * min))

        assertEquals(EventTotal(5 * min, 1), r["a"])
    }

    @Test
    fun `an app open across the next midnight is cut at the end`() {
        val r = compute(resumed("a", end - 5 * min), paused("a", end + 5 * min))

        assertEquals(EventTotal(5 * min, 1), r["a"])
    }

    @Test
    fun `moving between activities of one app is one session and one launch`() {
        // Android's real order: A pauses before B resumes, then A stops.
        val r = compute(
            resumed("a", 1 * hour, "A"),
            paused("a", 1 * hour + 5 * min, "A"),
            resumed("a", 1 * hour + 5 * min + 300, "B"),
            paused("a", 1 * hour + 5 * min + 900, "A"), // ACTIVITY_STOPPED of A
            paused("a", 1 * hour + 10 * min, "B"),
        )

        assertEquals(EventTotal(10 * min, 1), r["a"])
    }

    @Test
    fun `coming back to an app after another app is a new launch`() {
        val r = compute(
            resumed("a", 1 * hour),
            paused("a", 1 * hour + 1 * min),
            resumed("b", 1 * hour + 1 * min + 100),
            paused("b", 1 * hour + 1 * min + 500),
            resumed("a", 1 * hour + 1 * min + 600),
            paused("a", 1 * hour + 2 * min),
        )

        assertEquals(2, r["a"]!!.launches)
    }

    @Test
    fun `reopening the same app later is a new launch`() {
        val r = compute(
            resumed("a", 1 * hour), paused("a", 1 * hour + 1 * min),
            resumed("a", 2 * hour), paused("a", 2 * hour + 1 * min),
        )

        assertEquals(EventTotal(2 * min, 2), r["a"])
    }

    @Test
    fun `screen off closes every open app`() {
        val r = compute(
            resumed("a", 1 * hour),
            screenOff(1 * hour + 3 * min),
            paused("a", 3 * hour), // logged late, after the screen went off
        )

        assertEquals(EventTotal(3 * min, 1), r["a"])
    }

    @Test
    fun `turning the screen back on to the same app is a new launch`() {
        val r = compute(
            resumed("a", 1 * hour), paused("a", 1 * hour + 1 * min),
            screenOff(1 * hour + 1 * min + 100),
            resumed("a", 1 * hour + 1 * min + 500), paused("a", 1 * hour + 2 * min),
        )

        assertEquals(2, r["a"]!!.launches)
    }

    @Test
    fun `apps under one second are left out`() {
        val r = compute(resumed("a", 1 * hour), paused("a", 1 * hour + 999))

        assertTrue(r.isEmpty())
    }

    @Test
    fun `a pause without a resume is ignored`() {
        val r = compute(paused("a", 1 * hour))

        assertTrue(r.isEmpty())
    }

    @Test
    fun `the day window runs from local midnight to the next one`() {
        val zone = ZoneId.of("Europe/Bratislava")
        val day = LocalDate.of(2026, 12, 8)

        val (from, to) = ForegroundTime.dayWindow(day, zone, now = Long.MAX_VALUE)!!

        assertEquals(day.atStartOfDay(zone).toInstant().toEpochMilli(), from)
        assertEquals(24 * hour, to - from)
    }

    @Test
    fun `a DST day is 23 hours long`() {
        val zone = ZoneId.of("Europe/Bratislava")

        val (from, to) = ForegroundTime.dayWindow(LocalDate.of(2026, 3, 29), zone, now = Long.MAX_VALUE)!!

        assertEquals(23 * hour, to - from)
    }

    @Test
    fun `today's window ends now and a future day has none`() {
        val zone = ZoneId.of("Europe/Bratislava")
        val day = LocalDate.of(2026, 12, 10)
        val midnight = day.atStartOfDay(zone).toInstant().toEpochMilli()

        assertEquals(midnight to midnight + 5 * hour, ForegroundTime.dayWindow(day, zone, midnight + 5 * hour))
        assertNull(ForegroundTime.dayWindow(day.plusDays(1), zone, midnight + 5 * hour))
    }
}

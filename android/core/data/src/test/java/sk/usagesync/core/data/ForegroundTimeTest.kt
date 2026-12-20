package sk.usagesync.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import sk.usagesync.core.data.UsageEvent.Kind.PAUSED
import sk.usagesync.core.data.UsageEvent.Kind.RESUMED
import sk.usagesync.core.data.UsageEvent.Kind.SCREEN_OFF
import sk.usagesync.core.data.UsageEvent.Kind.SCREEN_ON
import sk.usagesync.core.data.UsageEvent.Kind.STOPPED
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
    private fun stopped(pkg: String, ts: Long, cls: String = "Main") = UsageEvent(pkg, cls, STOPPED, ts)

    /** Leaving an app completely: paused and stopped at once. */
    private fun left(pkg: String, ts: Long, cls: String = "Main") = arrayOf(paused(pkg, ts, cls), stopped(pkg, ts, cls))
    private fun screenOff(ts: Long) = UsageEvent("android", "", SCREEN_OFF, ts)
    private fun screenOn(ts: Long) = UsageEvent("android", "", SCREEN_ON, ts)

    private fun compute(vararg events: UsageEvent) = ForegroundTime.compute(events.asSequence(), start, end)

    @Test
    fun `going on from the pause card is the same open, and the card is no use of its own`() {
        val card = PAUSE_CARD_CLASS
        val r = compute(
            resumed("a", 1 * hour),
            paused("a", 1 * hour + 1 * sec), // the card comes up over it
            resumed("sk.usagesync", 1 * hour + 1 * sec, card),
            *left("sk.usagesync", 1 * hour + 9 * sec, card), // "Open" after 8 seconds
            resumed("a", 1 * hour + 9 * sec),
            *left("a", 1 * hour + 10 * min),
        )

        assertEquals(EventTotal(1 * sec + 9 * min + 51 * sec, 1), r["a"])
        assertNull(r["sk.usagesync"])
    }

    @Test
    fun `not now on the pause card leaves one short open, and the next one counts again`() {
        val card = PAUSE_CARD_CLASS
        val r = compute(
            resumed("a", 1 * hour),
            paused("a", 1 * hour + 2 * sec),
            resumed("sk.usagesync", 1 * hour + 2 * sec, card),
            *left("sk.usagesync", 1 * hour + 6 * sec, card),
            resumed("home", 1 * hour + 6 * sec),
            stopped("a", 1 * hour + 6 * sec),
            *left("home", 2 * hour),
            resumed("a", 2 * hour),
            *left("a", 2 * hour + 5 * min),
        )

        assertEquals(2, r["a"]!!.launches)
        assertEquals(2 * sec + 5 * min, r["a"]!!.foregroundMs)
        assertNull(r["sk.usagesync"])
    }

    @Test
    fun `a single session counts its time and one launch`() {
        val r = compute(resumed("a", 1 * hour), *left("a", 1 * hour + 10 * min))

        assertEquals(EventTotal(10 * min, 1), r["a"])
    }

    @Test
    fun `an app open across midnight counts only from midnight and no launch`() {
        val r = compute(resumed("a", -30 * min), *left("a", 20 * min))

        assertEquals(EventTotal(20 * min, 0), r["a"])
    }

    @Test
    fun `an app still open at the end of the window counts up to the end`() {
        val r = compute(resumed("a", end - 5 * min))

        assertEquals(EventTotal(5 * min, 1), r["a"])
    }

    @Test
    fun `an app open across the next midnight is cut at the end`() {
        val r = compute(resumed("a", end - 5 * min), *left("a", end + 5 * min))

        assertEquals(EventTotal(5 * min, 1), r["a"])
    }

    @Test
    fun `moving between activities of one app is one session and one launch`() {
        // Android's real order: A pauses before B resumes, then A stops.
        val r = compute(
            resumed("a", 1 * hour, "A"),
            paused("a", 1 * hour + 5 * min, "A"),
            resumed("a", 1 * hour + 5 * min + 300, "B"),
            stopped("a", 1 * hour + 5 * min + 900, "A"),
            *left("a", 1 * hour + 10 * min, "B"),
        )

        assertEquals(EventTotal(10 * min, 1), r["a"])
    }

    @Test
    fun `coming back to an app after another app is a new launch`() {
        val r = compute(
            resumed("a", 1 * hour),
            *left("a", 1 * hour + 1 * min),
            resumed("b", 1 * hour + 1 * min + 100),
            *left("b", 1 * hour + 1 * min + 500),
            resumed("a", 1 * hour + 1 * min + 600),
            *left("a", 1 * hour + 2 * min),
        )

        assertEquals(2, r["a"]!!.launches)
    }

    @Test
    fun `reopening the same app later is a new launch`() {
        val r = compute(
            resumed("a", 1 * hour), *left("a", 1 * hour + 1 * min),
            resumed("a", 2 * hour), *left("a", 2 * hour + 1 * min),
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
            resumed("a", 1 * hour + 1 * min + 500), *left("a", 1 * hour + 2 * min),
        )

        assertEquals(2, r["a"]!!.launches)
    }

    @Test
    fun `apps under one second are left out`() {
        val r = compute(resumed("a", 1 * hour), *left("a", 1 * hour + 999))

        assertTrue(r.isEmpty())
    }

    @Test
    fun `a window that comes back with the screen counts as visible up to its stop`() {
        // Seen on a Galaxy S24: the picture-in-picture window is back when the screen comes on,
        // logged only as a pause. Digital Wellbeing counts it.
        val r = compute(
            resumed("yt", 1 * hour), paused("yt", 1 * hour + 1 * min),
            screenOff(1 * hour + 2 * min),
            screenOn(1 * hour + 10 * min),
            paused("yt", 1 * hour + 10 * min), resumed("b", 1 * hour + 10 * min),
            stopped("yt", 1 * hour + 13 * min),
            *left("b", 1 * hour + 20 * min),
        )

        assertEquals(EventTotal(1 * min, 1, pipMs = 1 * min + 3 * min), r["yt"])
    }

    @Test
    fun `a window that comes back counts up to a screen-off only if its stop follows at once`() {
        fun day(stopAt: Long) = compute(
            screenOn(1 * hour), paused("yt", 1 * hour),
            screenOff(1 * hour + 3 * min), stopped("yt", stopAt),
        )

        assertEquals(EventTotal(0, 0, pipMs = 3 * min), day(1 * hour + 3 * min)["yt"])
        // Seven hours later: a stop at the next unlock says nothing about that window.
        assertNull(day(8 * hour)["yt"])
    }

    @Test
    fun `a window that comes back counts nothing while its stop is not seen`() {
        val r = compute(screenOn(1 * hour), paused("yt", 1 * hour))

        assertTrue(r.isEmpty())
    }

    @Test
    fun `a pause without a resume is ignored`() {
        val r = compute(paused("a", 1 * hour))

        assertTrue(r.isEmpty())
    }

    @Test
    fun `a lone pause long after the screen came on is ignored`() {
        val r = compute(screenOn(1 * hour), paused("a", 1 * hour + 1 * min), screenOff(2 * hour))

        assertTrue(r.isEmpty())
    }

    @Test
    fun `a pause after the stop without a new resume adds nothing`() {
        // Seen on a Galaxy S24; Digital Wellbeing doesn't count it either.
        val r = compute(
            resumed("yt", 1 * hour), paused("yt", 1 * hour + 1 * min), stopped("yt", 1 * hour + 2 * min),
            paused("yt", 1 * hour + 4 * min),
            screenOff(1 * hour + 9 * min),
        )

        assertEquals(EventTotal(1 * min, 1, pipMs = 1 * min), r["yt"])
    }

    @Test
    fun `a window that comes back is not counted if the app comes to the front first`() {
        val r = compute(
            screenOn(1 * hour),
            paused("yt", 1 * hour), resumed("b", 1 * hour),
            *left("b", 1 * hour + 3 * min),
            resumed("yt", 1 * hour + 3 * min),
            *left("yt", 1 * hour + 4 * min),
        )

        assertEquals(EventTotal(1 * min, 1), r["yt"])
    }

    @Test
    fun `picture-in-picture over the home screen counts in the total, over another app it doesn't`() {
        val counts = { pkg: String -> pkg != "home" }
        val intervals = ArrayList<UsageInterval>()
        val r = ForegroundTime.compute(
            sequenceOf(
                resumed("yt", 1 * hour),
                paused("yt", 1 * hour + 5 * min), resumed("home", 1 * hour + 5 * min),
                *left("home", 1 * hour + 8 * min), resumed("b", 1 * hour + 8 * min),
                stopped("yt", 1 * hour + 10 * min),
                *left("b", 1 * hour + 20 * min),
            ),
            start, end, counts, intervals::add,
        )

        assertEquals(EventTotal(5 * min + 3 * min, 1, pipMs = 2 * min), r["yt"])
        // Screen time, but not picking up the phone.
        assertEquals(3 * min, intervals.filter { it.visibleOnly }.sumOf { it.until - it.from })
        assertEquals(EventTotal(12 * min, 1), r["b"])
    }

    @Test
    fun `two windows over the home screen count once in the total`() {
        val counts = { pkg: String -> pkg != "home" }
        val intervals = ArrayList<UsageInterval>()
        val r = ForegroundTime.compute(
            sequenceOf(
                resumed("yt", 1 * hour), paused("yt", 1 * hour + 1 * min),
                resumed("maps", 1 * hour + 1 * min), paused("maps", 1 * hour + 2 * min),
                resumed("home", 1 * hour + 2 * min),
                stopped("yt", 1 * hour + 6 * min), stopped("maps", 1 * hour + 8 * min),
                *left("home", 1 * hour + 9 * min),
            ),
            start, end, counts, intervals::add,
        )

        // yt's first minute of the window lies under maps in front, so it stays apart.
        assertEquals(EventTotal(4 * min + 1 * min, 1, pipMs = 1 * min), r["yt"])
        assertEquals(EventTotal(1 * min + 2 * min, 1, pipMs = 4 * min), r["maps"])
        // Per app the stretches add up to its totals.
        assertEquals(r["maps"]!!.pipMs, intervals.filter { it.pkg == "maps" && it.pip }.sumOf { it.until - it.from })
    }

    @Test
    fun `picture-in-picture time counts apart from foreground time`() {
        // YouTube shrinks to a small window over b, then is opened again and left for good.
        val r = compute(
            resumed("yt", 1 * hour),
            paused("yt", 1 * hour + 5 * min),
            resumed("b", 1 * hour + 5 * min),
            *left("b", 1 * hour + 15 * min),
            resumed("yt", 1 * hour + 15 * min),
            *left("yt", 1 * hour + 16 * min),
        )

        assertEquals(EventTotal(6 * min, 2, pipMs = 10 * min), r["yt"])
        assertEquals(EventTotal(10 * min, 1), r["b"])
    }

    @Test
    fun `picture-in-picture ends when the window is closed or the screen goes off`() {
        val closed = compute(resumed("yt", 1 * hour), paused("yt", 2 * hour), stopped("yt", 2 * hour + 3 * min))
        val screenOff = compute(resumed("yt", 1 * hour), paused("yt", 2 * hour), screenOff(2 * hour + 4 * min))

        assertEquals(3 * min, closed["yt"]!!.pipMs)
        assertEquals(4 * min, screenOff["yt"]!!.pipMs)
    }

    @Test
    fun `picture-in-picture is cut at midnight on both sides`() {
        val r = compute(
            resumed("yt", -10 * min), paused("yt", -5 * min), stopped("yt", 2 * min),
            resumed("yt", end - 5 * min), paused("yt", end - 3 * min), stopped("yt", end + 1 * min),
        )

        assertEquals(EventTotal(2 * min, 1, pipMs = 5 * min), r["yt"])
    }

    @Test
    fun `a pause after the stop adds nothing if the app comes to the front before a stop`() {
        // Seen on a Galaxy S24; Digital Wellbeing doesn't count it either.
        val r = compute(
            resumed("yt", 1 * hour), paused("yt", 1 * hour + 1 * min), stopped("yt", 1 * hour + 2 * min),
            paused("yt", 1 * hour + 4 * min),
            resumed("yt", 1 * hour + 9 * min), *left("yt", 1 * hour + 10 * min),
        )

        assertEquals(EventTotal(2 * min, 2, pipMs = 1 * min), r["yt"])
    }

    @Test
    fun `an old instance's stop doesn't end a new instance of the same class`() {
        val r = compute(
            resumed("a", 1 * hour),
            paused("a", 1 * hour + 1 * min),
            resumed("a", 1 * hour + 1 * min + 200),
            stopped("a", 1 * hour + 1 * min + 800), // the old instance
            *left("a", 1 * hour + 4 * min),
        )

        assertEquals(EventTotal(4 * min, 1), r["a"])
    }

    @Test
    fun `a crash right after coming back ends the time once another app opens`() {
        val r = compute(
            resumed("a", 1 * hour), paused("a", 1 * hour + 1 * min),
            resumed("a", 1 * hour + 2 * min),
            stopped("a", 1 * hour + 2 * min + 2 * sec), // its own stop, with no pause
            resumed("b", 1 * hour + 3 * min), *left("b", 1 * hour + 43 * min),
            screenOff(1 * hour + 43 * min),
        )

        assertEquals(EventTotal(1 * min + 2 * sec, 2, pipMs = 1 * min), r["a"])
    }

    @Test
    fun `a quick bounce in and out still ends at the real stop`() {
        val r = compute(
            resumed("a", 1 * hour), paused("a", 1 * hour + 1 * min),
            resumed("a", 1 * hour + 1 * min + 1 * sec), paused("a", 1 * hour + 1 * min + 2 * sec),
            stopped("a", 1 * hour + 1 * min + 4 * sec),
            screenOff(3 * hour),
        )

        assertEquals(EventTotal(1 * min + 2 * sec, 1, pipMs = 2 * sec), r["a"])
    }

    @Test
    fun `a stop without a pause ends the foreground time`() {
        val r = compute(resumed("a", 1 * hour), stopped("a", 1 * hour + 2 * min), screenOff(2 * hour))

        assertEquals(EventTotal(2 * min, 1), r["a"])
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
    fun `a day before the oldest event has no data and the one it falls in is cut`() {
        assertEquals(Coverage.NONE, ForegroundTime.coverage(start, end, oldestEvent = end))
        assertEquals(Coverage.CUT, ForegroundTime.coverage(start, end, oldestEvent = start + 1))
        assertEquals(Coverage.WHOLE, ForegroundTime.coverage(start, end, oldestEvent = start))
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

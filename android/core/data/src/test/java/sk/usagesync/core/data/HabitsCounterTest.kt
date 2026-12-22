package sk.usagesync.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import sk.usagesync.core.data.UsageEvent.Kind.PAUSED
import sk.usagesync.core.data.UsageEvent.Kind.RESUMED
import sk.usagesync.core.data.UsageEvent.Kind.SCREEN_OFF
import sk.usagesync.core.data.UsageEvent.Kind.STOPPED
import sk.usagesync.core.data.UsageEvent.Kind.UNLOCKED
import java.time.LocalDate
import java.time.ZoneOffset

class HabitsCounterTest {

    private val sec = 1_000L
    private val min = 60 * sec
    private val hour = 60 * min

    private val day = LocalDate.of(2026, 12, 20)
    private val zone = ZoneOffset.UTC
    private val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
    private val end = start + 24 * hour

    private fun at(h: Long, m: Long = 0) = start + h * hour + m * min
    private fun unlock(ts: Long) = UsageEvent("android", "", UNLOCKED, ts)
    private fun screenOff(ts: Long) = UsageEvent("android", "", SCREEN_OFF, ts)
    private fun open(pkg: String, ts: Long) = UsageEvent(pkg, "Main", RESUMED, ts)
    private fun close(pkg: String, ts: Long) =
        listOf(UsageEvent(pkg, "Main", PAUSED, ts), UsageEvent(pkg, "Main", STOPPED, ts))

    /** Runs the events through [ForegroundTime] the way the collector does. */
    private fun habits(vararg events: Any, until: Long = end, counts: (String) -> Boolean = { it != "launcher" }): DayHabits {
        val counter = HabitsCounter(day, zone, start, until)
        val flat = events.flatMap { if (it is List<*>) it.filterIsInstance<UsageEvent>() else listOf(it as UsageEvent) }
        ForegroundTime.compute(flat.asSequence().onEach(counter::event), start, until, onInterval = counter::interval)
        return counter.result(counts)
    }

    @Test
    fun `counts unlocks, quick checks and the longest session`() {
        val r = habits(
            unlock(at(8)), open("chat", at(8)), close("chat", at(8, 1)), screenOff(at(8, 1)),
            unlock(at(12)), open("video", at(12)), close("video", at(12, 30)), screenOff(at(12, 30)),
            unlock(at(13)), screenOff(at(13) + 30 * sec),
        )

        assertEquals(3, r.pickups)
        assertEquals(2, r.quickChecks)
        assertEquals(30 * min, r.longestSessionMs)
    }

    @Test
    fun `first and last use leave out the launcher`() {
        val r = habits(
            unlock(at(7)), open("launcher", at(7)), close("launcher", at(7, 1)),
            open("chat", at(7, 1)), close("chat", at(7, 5)),
            open("news", at(22)), close("news", at(22, 10)), open("launcher", at(22, 10)), close("launcher", at(22, 20)),
            screenOff(at(22, 20)),
        )

        assertEquals(at(7, 1), r.firstUseAt)
        assertEquals(at(22, 10), r.lastUseAt)
    }

    @Test
    fun `first use counts from 5, so a late night isn't the start of the day`() {
        val r = habits(
            open("video", at(0, 10)), close("video", at(0, 40)),
            open("chat", at(4, 50)), close("chat", at(5, 10)),
        )

        assertEquals(at(5), r.firstUseAt)
        assertEquals(at(5, 10), r.lastUseAt)
        assertNull(habits(open("video", at(1)), close("video", at(2))).firstUseAt)
    }

    @Test
    fun `late night is time in apps before 5 and from 23`() {
        val r = habits(
            open("video", at(4, 30)), close("video", at(5, 30)),
            open("chat", at(12)), close("chat", at(13)),
            open("video", at(22, 50)), close("video", at(23, 20)),
        )

        assertEquals(30 * min + 20 * min, r.lateNightMs)
    }

    @Test
    fun `a session from before midnight counts from midnight but not as a pickup or quick check`() {
        val r = habits(unlock(start - 1 * min), screenOff(start + 30 * sec))

        assertEquals(0, r.pickups)
        assertEquals(0, r.quickChecks)
        assertEquals(30 * sec, r.longestSessionMs)
    }

    @Test
    fun `a session still open at the end counts for the longest but is no quick check`() {
        val r = habits(unlock(at(10)), until = at(10) + 1 * min)

        assertEquals(1, r.pickups)
        assertEquals(0, r.quickChecks)
        assertEquals(1 * min, r.longestSessionMs)
    }

    @Test
    fun `an unlock while a session is open starts a new one, as the screen-off went unlogged`() {
        // The battery died at 10:05 without a shutdown event; the phone was unlocked again at 14:01.
        val r = habits(
            unlock(at(10)), open("chat", at(10)), close("chat", at(10, 5)),
            unlock(at(14, 1)), screenOff(at(14, 2)),
        )

        assertEquals(2, r.pickups)
        assertEquals(1, r.quickChecks)
        assertEquals(5 * min, r.longestSessionMs)
    }

    @Test
    fun `a day without use has no first or last use`() {
        val r = habits(unlock(at(9)), screenOff(at(9) + 5 * sec))

        assertNull(r.firstUseAt)
        assertNull(r.lastUseAt)
        assertEquals(0L, r.lateNightMs)
    }

    @Test
    fun `unlocks don't change foreground time`() {
        val events = listOf(open("chat", at(8)), unlock(at(8, 1))) + close("chat", at(8, 2))
        val withUnlock = ForegroundTime.compute(events.asSequence(), start, end)
        val without = ForegroundTime.compute(events.filter { it.kind != UNLOCKED }.asSequence(), start, end)

        assertEquals(without, withUnlock)
    }

    /** The long sessions of the events, counted the way the collector does. */
    private fun sessions(vararg events: Any, counts: (String) -> Boolean = { it != "launcher" }): List<LongSession> {
        val counter = HabitsCounter(day, zone, start, end)
        val flat = events.flatMap { if (it is List<*>) it.filterIsInstance<UsageEvent>() else listOf(it as UsageEvent) }
        ForegroundTime.compute(flat.asSequence().onEach(counter::event), start, end, onInterval = counter::interval)
        counter.result(counts)
        return counter.longSessions(counts)
    }

    @Test
    fun `long sessions keep the time of each app in them, longest first`() {
        val r = sessions(
            // Three minutes: not a long one.
            unlock(at(8)), open("chat", at(8)), close("chat", at(8, 3)), screenOff(at(8, 3)),
            // Forty minutes of video with a short look at the chat, which is too short to be part of it.
            unlock(at(12)), open("video", at(12)), close("video", at(12, 20)),
            open("chat", at(12, 20)), close("chat", at(12, 20) + 30 * sec),
            open("video", at(12, 20) + 30 * sec), close("video", at(12, 40)), screenOff(at(12, 40)),
            // An hour of two apps; the launcher between them counts for neither.
            unlock(at(20)), open("feed", at(20)), close("feed", at(20, 35)),
            open("launcher", at(20, 35)), close("launcher", at(20, 36)),
            open("news", at(20, 36)), close("news", at(21)), screenOff(at(21)),
        )

        assertEquals(
            listOf(
                LongSession(mapOf("feed" to 35 * min, "news" to 24 * min)),
                LongSession(mapOf("video" to 39 * min + 30 * sec)),
            ),
            r,
        )
        assertEquals(59 * min, r.first().ms)
    }

    @Test
    fun `a long session is clipped to the day and one of the launcher alone is none`() {
        val r = sessions(
            // Open since before midnight: only the part from midnight counts.
            unlock(start - 30 * min), open("video", start - 30 * min), close("video", at(0, 15)), screenOff(at(0, 15)),
            unlock(at(9)), open("launcher", at(9)), close("launcher", at(9, 30)), screenOff(at(9, 30)),
        )

        assertEquals(listOf(LongSession(mapOf("video" to 15 * min))), r)
    }
}

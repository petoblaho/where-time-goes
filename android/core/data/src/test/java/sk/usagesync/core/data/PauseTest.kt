package sk.usagesync.core.data

import android.content.Context
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import sk.usagesync.core.data.db.UsageDatabase
import java.time.LocalDate
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
class PauseTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val today = LocalDate.of(2026, 12, 20)
    private val min = 60_000L
    private val noHistory = PauseUsual(null, null, null)

    private fun moment(time: LocalTime, opens: Int = 1, usedMin: Long = 0, usual: PauseUsual = noHistory) =
        PauseMoment(time, opens, usedMin * min, usual)

    @Test
    fun `every time pauses always, the timer only from its limit`() {
        val noon = LocalTime.NOON
        assertEquals(PauseReason.EVERY_TIME, PauseRule("ig", PauseMode.EVERY_TIME).reasonAt(moment(noon)))

        val timer = PauseRule("ig", PauseMode.AFTER_LIMIT, limitMinutes = 30)
        assertNull(timer.reasonAt(moment(noon, usedMin = 29)))
        assertEquals(PauseReason.OVER_LIMIT, timer.reasonAt(moment(noon, usedMin = 30)))
        assertNull(timer.reasonAt(moment(LocalTime.of(23, 30), usedMin = 5))) // the timer doesn't look at the clock
    }

    @Test
    fun `when it matters pauses late, in a heavy hour, and after more opens than usual`() {
        val rule = PauseRule("ig")
        val usual = PauseUsual(opensPerDay = 20.0, openMs = 9.0 * min, hourMs = 4.0 * min)

        // The first open past the usual 20, then every fifth: 21, 26, 31.
        val paused = (1..31).filter { rule.reasonAt(moment(LocalTime.of(15, 0), opens = it, usual = usual)) != null }
        assertEquals(listOf(21, 26, 31), paused)
        assertEquals(PauseReason.MORE_THAN_USUAL, rule.reasonAt(moment(LocalTime.of(15, 0), opens = 21, usual = usual)))
        assertEquals(
            PauseReason.HEAVY_HOUR,
            rule.reasonAt(moment(LocalTime.of(21, 0), opens = 3, usual = usual.copy(hourMs = 10.0 * min))),
        )
        assertEquals(PauseReason.LATE_NIGHT, rule.reasonAt(moment(LocalTime.of(23, 0), usual = usual)))
        assertEquals(PauseReason.LATE_NIGHT, rule.reasonAt(moment(LocalTime.of(4, 59), usual = usual)))
        assertNull(rule.reasonAt(moment(LocalTime.of(5, 0), usual = usual)))
        // Without history only the clock can say that it matters.
        assertNull(rule.reasonAt(moment(LocalTime.of(15, 0), opens = 99)))
    }

    @Test
    fun `the usual values come from the whole days before today`() = runTest {
        val db = Room.inMemoryDatabaseBuilder(context, UsageDatabase::class.java).setDriver(AndroidSQLiteDriver()).build()
        val store = UsageStore(db)
        var saved = 0L
        suspend fun save(back: Long, complete: Boolean, minutes: Long, launches: Int, lateMinutes: Long) {
            val day = today.minusDays(back)
            // Another app at noon, so the day has hours stored even where "ig" has none at 22.
            val rows = listOf(
                AppDay(day, "ig", "Instagram", minutes * min, launches, isSystem = false, hours = listOf(HourUse(22, lateMinutes * min))),
                AppDay(day, "yt", "YouTube", 5 * min, 0, isSystem = false, hours = listOf(HourUse(12, 5 * min))),
            )
            assertTrue(store.saveDay(day, rows, complete, collectedAt = ++saved))
        }
        assertEquals(noHistory, store.pauseUsual("ig", hour = 22, today = today))

        save(back = 3, complete = true, minutes = 60, launches = 10, lateMinutes = 30)
        save(back = 2, complete = true, minutes = 30, launches = 20, lateMinutes = 10)
        // Two whole days are too few for a usual day; the length of one open needs no minimum.
        val early = store.pauseUsual("ig", hour = 22, today = today)
        assertNull(early.opensPerDay)
        assertNull(early.hourMs)
        assertEquals(3.0 * min, early.openMs!!, 0.0) // 90 minutes over 30 opens

        save(back = 1, complete = true, minutes = 40, launches = 300, lateMinutes = 20)
        // A day cut short and today don't count, whatever they hold.
        save(back = 4, complete = false, minutes = 600, launches = 500, lateMinutes = 0)
        save(back = 0, complete = false, minutes = 600, launches = 500, lateMinutes = 60)

        val usual = store.pauseUsual("ig", hour = 22, today = today)
        assertEquals(20.0, usual.opensPerDay!!, 0.0) // the middle of 10, 20 and 300
        assertEquals(20.0 * min, usual.hourMs!!, 0.0) // 30, 10 and 20 minutes on the three whole days
        assertEquals(0.0, store.pauseUsual("ig", hour = 9, today = today).hourMs!!, 0.0)
        // An app that was never opened has no usual number of opens: every open would be "more".
        assertNull(store.pauseUsual("yt", hour = 22, today = today).opensPerDay)
        assertNull(store.pauseUsual("other", hour = 22, today = today).openMs)
        db.close()
    }

    @Test
    fun `rules are remembered per app, and a broken one counts as none`() {
        val preferences = PausePreferences(context)
        assertEquals(emptyMap<String, PauseRule>(), preferences.rules())

        preferences.save(PauseRule("ig"))
        preferences.save(PauseRule("yt", PauseMode.AFTER_LIMIT, limitMinutes = 45))
        preferences.save(PauseRule("ig", PauseMode.EVERY_TIME))
        assertEquals(
            mapOf("ig" to PauseRule("ig", PauseMode.EVERY_TIME), "yt" to PauseRule("yt", PauseMode.AFTER_LIMIT, 45)),
            PausePreferences(context).rules(),
        )

        preferences.remove("ig")
        context.getSharedPreferences("pause", Context.MODE_PRIVATE).edit()
            .putString("a", "SOMETHING:30").putString("b", "EVERY_TIME:0").putString("c", "EVERY_TIME").putInt("d", 3).commit()
        assertEquals(setOf("yt"), preferences.rules().keys)
        assertTrue(runCatching { PauseRule("ig", limitMinutes = 0) }.isFailure)
    }

    @Test
    fun `the day a pause began is kept until the pause is switched off`() {
        val preferences = PausePreferences(context)
        val day = LocalDate.of(2026, 12, 20)

        preferences.save(PauseRule("ig"), today = day)
        preferences.save(PauseRule("ig", PauseMode.EVERY_TIME), today = day.plusDays(3)) // only when the card comes changed
        preferences.save(PauseRule("yt"), today = day.plusDays(1))
        assertEquals(mapOf("ig" to day, "yt" to day.plusDays(1)), PausePreferences(context).since())

        preferences.remove("ig")
        preferences.save(PauseRule("ig"), today = day.plusDays(9))
        assertEquals(day.plusDays(9), preferences.since()["ig"])
    }

    @Test
    fun `the wait before the buttons is one of the choices, three seconds unless changed`() {
        val preferences = PausePreferences(context)
        assertEquals(3, preferences.waitSeconds())

        preferences.saveWait(10)
        assertEquals(10, PausePreferences(context).waitSeconds())
        preferences.saveWait(0)
        assertEquals(0, preferences.waitSeconds())

        assertTrue(runCatching { preferences.saveWait(7) }.isFailure)
        // Kept apart from the rules, where every entry is an app.
        assertEquals(emptyMap<String, PauseRule>(), preferences.rules())
        context.getSharedPreferences("pause_card", Context.MODE_PRIVATE).edit().putInt("wait_seconds", 99).commit()
        assertEquals(3, preferences.waitSeconds())
    }

    @Test
    fun `a card that needs no numbers is known from the clock alone`() {
        val noon = LocalTime.of(12, 0)
        val night = LocalTime.of(23, 30)
        assertEquals(PauseReason.EVERY_TIME, PauseRule("ig", PauseMode.EVERY_TIME).certainAt(noon))
        assertEquals(PauseReason.LATE_NIGHT, PauseRule("ig").certainAt(night))
        assertEquals(PauseReason.LATE_NIGHT, PauseRule("ig").certainAt(LocalTime.of(2, 0)))
        assertNull(PauseRule("ig").certainAt(noon)) // by day only the numbers can tell
        assertNull(PauseRule("ig", PauseMode.AFTER_LIMIT, 30).certainAt(night))
        // Where it is certain, the numbers give the same reason.
        val usual = PauseUsual(null, null, null)
        assertEquals(PauseReason.LATE_NIGHT, PauseRule("ig").reasonAt(PauseMoment(night, 1, 0L, usual)))
    }

    @Test
    fun `a growing wait stays as chosen up to the usual opens, then grows in steps to ten seconds`() {
        // A usual day has 6 opens: a step every 3 opens past it.
        assertEquals(listOf(3, 3, 5, 5, 8, 8, 10, 10), listOf(1, 6, 7, 9, 10, 12, 13, 40).map { grownWait(3, it, 6.5) })
        // It starts from the wait that was chosen and never passes the longest.
        assertEquals(listOf(5, 8, 10, 10), listOf(6, 7, 10, 13).map { grownWait(5, it, 6.0) })
        assertEquals(10, grownWait(10, 30, 6.0))
        // A seldom opened app grows at most every second open.
        assertEquals(listOf(3, 5, 5, 8, 8, 10), (1..6).map { grownWait(3, it, 1.0) })
        // No wait chosen, no usual day yet, or an app opened on fewer than half the days: as chosen.
        assertEquals(0, grownWait(0, 30, 6.0))
        assertEquals(3, grownWait(3, 30, null))
        assertEquals(3, grownWait(3, 30, 0.5))
    }

    @Test
    fun `the growing wait is off until switched on`() {
        val preferences = PausePreferences(context)
        assertEquals(false, preferences.waitGrows())
        preferences.saveWaitGrows(true)
        assertEquals(true, PausePreferences(context).waitGrows())
        assertEquals(3, preferences.waitSeconds())
        assertEquals(emptyMap<String, PauseRule>(), preferences.rules())
    }
}

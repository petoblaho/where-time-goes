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

@RunWith(RobolectricTestRunner::class)
class PauseTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val today = LocalDate.of(2026, 12, 20)
    private val min = 60_000L
    private val noHistory = PauseUsual(null, null)

    private fun moment(opens: Int = 1, usedMin: Long = 0, usual: PauseUsual = noHistory) = PauseMoment(opens, usedMin * min, usual)

    /** What an older version stored: a rule without a wait, and one wait for all apps. */
    private fun saveOld(rule: String, wait: Int?, grows: Boolean) {
        context.getSharedPreferences("pause", Context.MODE_PRIVATE).edit().putString("ig", rule).commit()
        val card = context.getSharedPreferences("pause_card", Context.MODE_PRIVATE).edit().clear().putBoolean("wait_grows", grows)
        if (wait != null) card.putInt("wait_seconds", wait)
        card.commit()
    }

    @Test
    fun `every open is paused always, the timer only from its limit`() {
        val every = PauseRule("ig")
        assertEquals(PauseReason.EVERY_TIME, every.reasonAt(moment()))
        assertEquals(PauseReason.EVERY_TIME, every.certainReason) // known without the numbers

        val timer = PauseRule("ig", PauseMode.AFTER_LIMIT, limitMinutes = 30)
        assertNull(timer.certainReason)
        assertNull(timer.reasonAt(moment(usedMin = 29)))
        assertEquals(PauseReason.OVER_LIMIT, timer.reasonAt(moment(usedMin = 30)))
    }

    @Test
    fun `rules of older versions keep their mode and get the wait of back then`() {
        fun read(rule: String, wait: Int?, grows: Boolean): PauseRule? {
            saveOld(rule, wait, grows)
            return PausePreferences(context).rules()["ig"]
        }
        // Nothing was ever chosen: three seconds, not growing.
        assertEquals(PauseRule("ig", PauseMode.EVERY_TIME, 30, 3, false), read("EVERY_TIME:30", null, false))
        assertEquals(PauseRule("ig", PauseMode.EVERY_TIME, 30, 5, true), read("EVERY_TIME:30", 5, true))
        assertEquals(PauseRule("ig", PauseMode.AFTER_LIMIT, 45, 10, false), read("AFTER_LIMIT:45", 10, false))
        // Growing from none or from the longest never changed anything.
        assertEquals(PauseRule("ig", PauseMode.EVERY_TIME, 30, 0, false), read("EVERY_TIME:30", 0, true))
        assertEquals(PauseRule("ig", PauseMode.AFTER_LIMIT, 45, 10, false), read("AFTER_LIMIT:45", 10, true))
        // "When it matters" is every open with a wait that grows, whatever was chosen.
        assertEquals(PauseRule("ig", PauseMode.EVERY_TIME, 30, 3, true), read("WHEN_IT_MATTERS:30", null, false))
        assertEquals(PauseRule("ig", PauseMode.EVERY_TIME, 30, 5, true), read("WHEN_IT_MATTERS:30", 5, false))
        assertEquals(PauseRule("ig", PauseMode.EVERY_TIME, 30, 3, true), read("WHEN_IT_MATTERS:30", 0, true))
        assertEquals(PauseRule("ig", PauseMode.EVERY_TIME, 30, 3, true), read("WHEN_IT_MATTERS:30", 10, true))
    }

    @Test
    fun `an old rule keeps the day its pause began when it is changed`() {
        saveOld("WHEN_IT_MATTERS:30", 3, grows = false)
        context.getSharedPreferences("pause_since", Context.MODE_PRIVATE).edit().putLong("ig", today.minusDays(9).toEpochDay()).commit()
        val preferences = PausePreferences(context)
        assertEquals(mapOf("ig" to today.minusDays(9)), preferences.since())

        preferences.save(PauseRule("ig", waitSeconds = 10, waitGrows = false), today)
        assertEquals(PauseRule("ig", waitSeconds = 10, waitGrows = false), preferences.rules()["ig"])
        assertEquals(mapOf("ig" to today.minusDays(9)), preferences.since())
    }

    @Test
    fun `every app has a wait of its own`() {
        val preferences = PausePreferences(context)
        val slow = PauseRule("ig", waitSeconds = 10, waitGrows = false)
        val none = PauseRule("yt", PauseMode.AFTER_LIMIT, 15, waitSeconds = 0, waitGrows = false)
        val grows = PauseRule("tk")
        listOf(slow, none, grows).forEach { preferences.save(it) }
        assertEquals(mapOf("ig" to slow, "yt" to none, "tk" to grows), PausePreferences(context).rules())
        assertTrue(runCatching { PauseRule("ig", waitSeconds = 7) }.isFailure)
        assertTrue(runCatching { PauseRule("ig", waitSeconds = 0, waitGrows = true) }.isFailure)
    }

    @Test
    fun `a growing wait follows the opens, or the time past a daily limit`() {
        val usual = PauseUsual(opensPerDay = 6.0, openMs = null)
        assertEquals(5, PauseRule("ig").waitAt(moment(opens = 7, usual = usual)))
        assertEquals(3, PauseRule("ig", waitGrows = false).waitAt(moment(opens = 40, usual = usual)))

        val timer = PauseRule("ig", PauseMode.AFTER_LIMIT, limitMinutes = 30)
        // Many opens within the limit's time say nothing here; a third of the limit is a step.
        assertEquals(listOf(3, 3, 5, 8, 10, 10), listOf(30L, 39, 40, 50, 60, 600).map { timer.waitAt(moment(opens = 40, usedMin = it, usual = usual)) })
        assertEquals(listOf(5, 8, 10, 10), listOf(30L, 40, 50, 60).map { grownWaitOverLimit(5, it * min, 30) })
        assertEquals(0, grownWaitOverLimit(0, 600 * min, 30))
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
        assertEquals(noHistory, store.pauseUsual("ig", today = today))

        save(back = 3, complete = true, minutes = 60, launches = 10, lateMinutes = 30)
        save(back = 2, complete = true, minutes = 30, launches = 20, lateMinutes = 10)
        // Two whole days are too few for a usual day; the length of one open needs no minimum.
        val early = store.pauseUsual("ig", today = today)
        assertNull(early.opensPerDay)
        assertEquals(3.0 * min, early.openMs!!, 0.0) // 90 minutes over 30 opens

        save(back = 1, complete = true, minutes = 40, launches = 300, lateMinutes = 20)
        // A day cut short and today don't count, whatever they hold.
        save(back = 4, complete = false, minutes = 600, launches = 500, lateMinutes = 0)
        save(back = 0, complete = false, minutes = 600, launches = 500, lateMinutes = 60)

        val usual = store.pauseUsual("ig", today = today)
        assertEquals(20.0, usual.opensPerDay!!, 0.0) // the middle of 10, 20 and 300
        // An app that was never opened has no usual number of opens: every open would be "more".
        assertNull(store.pauseUsual("yt", today = today).opensPerDay)
        assertNull(store.pauseUsual("other", today = today).openMs)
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

}

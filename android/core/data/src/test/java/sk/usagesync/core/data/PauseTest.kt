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

        assertNull(rule.reasonAt(moment(LocalTime.of(15, 0), opens = 20, usual = usual)))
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
        fun day(back: Long, minutes: Long, launches: Int, lateMinutes: Long) = today.minusDays(back).let { d ->
            AppDay(d, "ig", "Instagram", minutes * min, launches, isSystem = false, hours = listOf(HourUse(22, lateMinutes * min)))
        }
        assertEquals(noHistory, store.pauseUsual("ig", hour = 22, today = today))

        assertTrue(store.saveDay(today.minusDays(3), listOf(day(3, minutes = 60, launches = 10, lateMinutes = 30)), complete = true, collectedAt = 1))
        assertTrue(store.saveDay(today.minusDays(2), listOf(day(2, minutes = 30, launches = 20, lateMinutes = 10)), complete = true, collectedAt = 2))
        // A whole day without the app, a day cut short, and today: only the first counts.
        assertTrue(store.saveDay(today.minusDays(1), emptyList(), complete = true, collectedAt = 3))
        assertTrue(store.saveDay(today.minusDays(4), listOf(day(4, minutes = 600, launches = 500, lateMinutes = 0)), complete = false, collectedAt = 4))
        assertTrue(store.saveDay(today, listOf(day(0, minutes = 600, launches = 500, lateMinutes = 60)), complete = false, collectedAt = 5))

        val usual = store.pauseUsual("ig", hour = 22, today = today)
        assertEquals(10.0, usual.opensPerDay!!, 0.0) // 30 opens over 3 whole days
        assertEquals(3.0 * min, usual.openMs!!, 0.0) // 90 minutes over 30 opens
        assertEquals(40.0 * min / 3, usual.hourMs!!, 0.001) // 40 minutes in this hour over the 3 days with hours
        assertEquals(0.0, store.pauseUsual("ig", hour = 9, today = today).hourMs!!, 0.0)
        assertNull(store.pauseUsual("yt", hour = 22, today = today).openMs)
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
}

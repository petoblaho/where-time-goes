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
class HistorySettingsTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val today = LocalDate.of(2026, 12, 20)

    @Test
    fun `everything is kept until the user says otherwise, and changes are remembered`() {
        assertEquals(HistorySettings(keepDays = null, keepHours = true), HistoryPreferences(context).load())

        val changed = HistorySettings(keepDays = 90, keepHours = false)
        HistoryPreferences(context).save(changed)

        assertEquals(changed, HistoryPreferences(context).load())
    }

    @Test
    fun `today counts as one of the kept days`() {
        assertEquals(LocalDate.of(2026, 11, 21), HistorySettings(keepDays = 30).oldestKept(today))
        assertNull(HistorySettings().oldestKept(today))
        assertTrue(runCatching { HistorySettings(keepDays = 7) }.isFailure)
    }

    @Test
    fun `a clock far ahead moves the deletion by one day at a time`() {
        val preferences = HistoryPreferences(context)
        preferences.startPruning(today)

        assertEquals(today, preferences.pruneDay(today))
        assertEquals(today.plusDays(1), preferences.pruneDay(today.plusYears(1)))
        assertEquals(today.plusDays(2), preferences.pruneDay(today.plusYears(1)))
        assertEquals(today, preferences.pruneDay(today)) // the clock is right again
    }

    @Test
    fun `deleted days stay out of the collector's reach when the date steps back`() {
        val lastDeleted = HistorySettings.latestCutoff(today).minusDays(1)
        val oldestCollected = today.minusDays(1).minusDays(HistorySettings.COLLECT_BACK_DAYS)
        assertTrue(lastDeleted < oldestCollected)
        assertEquals(HistorySettings.latestCutoff(today), today.minusDays(HistorySettings.ALWAYS_KEPT_DAYS - 1))
    }

    @Test
    fun `pruning follows the settings`() = runTest {
        val db = Room.inMemoryDatabaseBuilder(context, UsageDatabase::class.java).setDriver(AndroidSQLiteDriver()).build()
        try {
            val store = UsageStore(db)
            for (day in listOf(today.minusDays(30), today.minusDays(29), today)) {
                store.saveDay(day, listOf(AppDay(day, "a", "A", 1_000, 1, false, hours = listOf(HourUse(9, 1_000)))), true, 1)
            }

            assertEquals(0, store.daysBefore(today.minusDays(30))) // the picked day itself stays
            assertEquals(1, store.daysBefore(today.minusDays(29)))
            store.deleteBefore(today.minusDays(30))

            store.prune(HistorySettings(), today)
            assertEquals(3, store.stats().storedDays)
            assertEquals(0, store.daysToDelete(HistorySettings(), today))

            assertEquals(1, store.daysToDelete(HistorySettings(keepDays = 30), today))
            store.prune(HistorySettings(keepDays = 30), today)
            assertEquals(today.minusDays(29), store.stats().oldestDay)
            assertEquals(1, db.usageDao().hoursForDay(today.toString()).size)

            store.prune(HistorySettings(keepHours = false), today)
            assertEquals(0, db.usageDao().hoursForDay(today.toString()).size)
            assertEquals(2, store.stats().storedDays)
        } finally {
            db.close()
        }
    }
}

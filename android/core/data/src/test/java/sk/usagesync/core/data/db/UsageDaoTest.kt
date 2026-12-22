package sk.usagesync.core.data.db

import androidx.room3.Room
import androidx.room3.executeSQL
import androidx.room3.useWriterConnection
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class UsageDaoTest {

    private lateinit var db: UsageDatabase
    private val dao get() = db.usageDao()

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), UsageDatabase::class.java)
            .setDriver(AndroidSQLiteDriver()) // Robolectric's SQLite; SQLCipher needs the device
            .build()
    }

    @After
    fun tearDown() = db.close()

    private fun usage(day: String, pkg: String, ms: Long, launches: Int = 1) =
        AppUsageDailyEntity(day, pkg, ms, launches)

    private fun app(pkg: String, label: String = pkg, isSystem: Boolean? = false) = AppUpdate(pkg, label, isSystem)

    @Test
    fun `saves a day and reads it back with labels, longest first`() = runTest {
        val written = dao.saveDay(
            day = "2026-12-08",
            rows = listOf(usage("2026-12-08", "a", 1_000), usage("2026-12-08", "b", 5_000, launches = 3)),
            apps = listOf(app("a", "App A"), app("b", "App B")),
            complete = true,
            collectedAt = 42,
        )

        assertTrue(written)
        val rows = dao.appsForDay("2026-12-08")
        assertEquals(listOf("b", "a"), rows.map { it.pkg })
        assertEquals("App B", rows[0].label)
        assertEquals(3, rows[0].launches)
        assertEquals(listOf("2026-12-08"), dao.completeDays())
        assertEquals(42L, dao.lastCollectedAt())
    }

    @Test
    fun `a stored day never shrinks`() = runTest {
        dao.saveDay("2026-12-08", listOf(usage("2026-12-08", "a", 10_000)), listOf(app("a")), false, 1)

        val written = dao.saveDay("2026-12-08", listOf(usage("2026-12-08", "a", 4_000)), listOf(app("a")), true, 2)

        assertFalse(written)
        assertEquals(10_000L, dao.appsForDay("2026-12-08").single().foregroundMs)
        assertEquals(emptyList<String>(), dao.completeDays())
    }

    @Test
    fun `a collection that would lose picture-in-picture time is refused`() = runTest {
        fun row(ms: Long, pip: Long) = AppUsageDailyEntity("2026-12-08", "yt", ms, 1, pipMs = pip)
        dao.saveDay("2026-12-08", listOf(row(10_000, 60_000)), listOf(app("yt")), false, 1)

        assertFalse(dao.saveDay("2026-12-08", listOf(row(20_000, 0)), listOf(app("yt")), true, 2))
        assertEquals(60_000L, dao.appsForDay("2026-12-08").single().pipMs)

        // Coming straight back turns the last visible moment into foreground time.
        assertTrue(dao.saveDay("2026-12-08", listOf(row(12_000, 59_000)), listOf(app("yt")), true, 3))
    }

    @Test
    fun `a finished day from before the last change of times takes the new times`() = runTest {
        fun row(ms: Long, pip: Long) = AppUsageDailyEntity("2026-12-08", "yt", ms, 1, pipMs = pip)
        dao.saveDay("2026-12-08", listOf(row(10_000, 60_000)), listOf(app("yt")), true, 1)
        db.useWriterConnection { it.executeSQL("UPDATE collected_days SET calc_version = ${TIMES_VERSION - 1}") }

        // The new calculation moves picture-in-picture time into foreground time and finds more.
        assertTrue(dao.saveDay("2026-12-08", listOf(row(50_000, 30_000)), listOf(app("yt")), true, 2))
        assertEquals(50_000L, dao.storedTotal("2026-12-08"))
        assertEquals(listOf("2026-12-08"), dao.completeDays())
    }

    @Test
    fun `a whole recount replaces a day an older version calculated, also when it is lower`() = runTest {
        fun row(day: String, ms: Long, pip: Long) = AppUsageDailyEntity(day, "yt", ms, 1, pipMs = pip)
        // One day the older calculation counted too high, one it counted too low with a lot of picture-in-picture.
        dao.saveDay("2026-12-20", listOf(row("2026-12-20", 258_000, 0)), listOf(app("yt")), true, 1, habits = habits("2026-12-20", 40))
        dao.saveDay("2026-12-21", listOf(row("2026-12-21", 244_000, 60_000)), listOf(app("yt")), true, 1)
        db.useWriterConnection { it.executeSQL("UPDATE collected_days SET calc_version = ${TIMES_VERSION - 1}") }

        // From a cut log, less time is still lost events.
        assertFalse(dao.saveDay("2026-12-20", listOf(row("2026-12-20", 254_000, 0)), listOf(app("yt")), false, 2))
        assertFalse(dao.saveDay("2026-12-21", listOf(row("2026-12-21", 246_000, 0)), listOf(app("yt")), false, 2))
        assertEquals(258_000L, dao.storedTotal("2026-12-20"))

        // So it is when the day itself is whole but the evening before has aged out: an app open at midnight may be missing.
        assertFalse(dao.saveDay("2026-12-20", listOf(row("2026-12-20", 254_000, 0)), listOf(app("yt")), true, 2))
        assertEquals(258_000L, dao.storedTotal("2026-12-20"))
        assertEquals(listOf(habits("2026-12-20", 40)), dao.habitsBetween("2026-12-20", "2026-12-20"))

        // A whole one that reaches back before midnight lost nothing: its times are the new calculation's.
        assertTrue(dao.saveDay("2026-12-20", listOf(row("2026-12-20", 254_000, 0)), listOf(app("yt")), true, 3, habits = habits("2026-12-20", 41), lookedBack = true))
        assertTrue(dao.saveDay("2026-12-21", listOf(row("2026-12-21", 246_000, 0)), listOf(app("yt")), true, 3, lookedBack = true))
        assertEquals(254_000L, dao.storedTotal("2026-12-20"))
        assertEquals(246_000L, dao.storedTotal("2026-12-21"))
        assertEquals(0L, dao.appsForDay("2026-12-21").single().pipMs)
        assertEquals(listOf(habits("2026-12-20", 41)), dao.habitsBetween("2026-12-20", "2026-12-20"))
        assertEquals(listOf("2026-12-20", "2026-12-21"), dao.completeDays().sorted())

        // Now it is a day of the current calculation, and never shrinks again.
        assertFalse(dao.saveDay("2026-12-20", listOf(row("2026-12-20", 250_000, 0)), listOf(app("yt")), true, 4, lookedBack = true))
        assertEquals(254_000L, dao.storedTotal("2026-12-20"))
    }

    @Test
    fun `days from an older calculation need collecting again`() = runTest {
        dao.saveDay("2026-12-08", emptyList(), emptyList(), true, 1)

        assertEquals(listOf("2026-12-08"), dao.completeDays())
        assertEquals(emptyList<String>(), dao.completeDays(CALC_VERSION + 1))
    }

    @Test
    fun `a growing day replaces its rows, dropping apps no longer listed`() = runTest {
        dao.saveDay("2026-12-08", listOf(usage("2026-12-08", "a", 1_000), usage("2026-12-08", "b", 1_000)),
            listOf(app("a"), app("b")), false, 1)

        dao.saveDay("2026-12-08", listOf(usage("2026-12-08", "a", 9_000)), listOf(app("a")), true, 2)

        assertEquals(listOf("a"), dao.appsForDay("2026-12-08").map { it.pkg })
        assertEquals(listOf("2026-12-08"), dao.completeDays())
    }

    @Test
    fun `a day with no use is recorded as collected`() = runTest {
        assertTrue(dao.saveDay("2026-12-07", emptyList(), emptyList(), true, 1))

        assertEquals(0L, dao.storedTotal("2026-12-07"))
        assertNull(dao.storedTotal("2026-12-06"))
    }

    @Test
    fun `daily totals skip excluded packages and stay in range`() = runTest {
        dao.saveDay("2026-12-07", listOf(usage("2026-12-07", "a", 1_000, 2), usage("2026-12-07", "launcher", 7_000, 9)),
            listOf(app("a"), app("launcher")), true, 1)
        dao.saveDay("2026-12-08", listOf(usage("2026-12-08", "a", 3_000, 1)), listOf(app("a")), true, 1)
        dao.saveDay("2026-12-01", listOf(usage("2026-12-01", "a", 5_000, 1)), listOf(app("a")), true, 1)

        val totals = dao.dailyTotals("2026-12-02", "2026-12-08", listOf("launcher"))

        assertEquals(listOf("2026-12-08", "2026-12-07"), totals.map { it.day })
        assertEquals(1_000L, totals[1].foregroundMs)
        assertEquals(2, totals[1].launches)
    }

    @Test
    fun `an uninstalled app's package-name fallback doesn't replace its real label`() = runTest {
        dao.saveDay("2026-12-07", listOf(usage("2026-12-07", "com.whatsapp", 1_000)), listOf(app("com.whatsapp", "WhatsApp")), true, 1)

        dao.saveDay("2026-12-08", listOf(usage("2026-12-08", "com.whatsapp", 1_000)), listOf(app("com.whatsapp", "com.whatsapp", isSystem = null)), false, 2)

        assertEquals("WhatsApp", dao.appsForDay("2026-12-07").single().label)
    }

    @Test
    fun `a renamed app gets its new label`() = runTest {
        dao.saveDay("2026-12-07", listOf(usage("2026-12-07", "a", 1_000)), listOf(app("a", "Old")), true, 1)

        dao.saveDay("2026-12-08", listOf(usage("2026-12-08", "a", 1_000)), listOf(app("a", "New")), false, 2)

        assertEquals("New", dao.appsForDay("2026-12-07").single().label)
    }

    @Test
    fun `the system flag is stored and refreshed`() = runTest {
        dao.saveDay("2026-12-07", listOf(usage("2026-12-07", "kb", 1_000)), listOf(app("kb", "Keyboard", isSystem = true)), true, 1)
        assertTrue(dao.appsForDay("2026-12-07").single().isSystem)

        dao.saveDay("2026-12-08", listOf(usage("2026-12-08", "kb", 1_000)), listOf(app("kb", "Keyboard", isSystem = false)), false, 2)

        assertFalse(dao.appsForDay("2026-12-07").single().isSystem)
    }

    @Test
    fun `app info is refreshed even when a smaller day is kept`() = runTest {
        dao.saveDay("2026-12-07", listOf(usage("2026-12-07", "kb", 9_000)), listOf(app("kb", "Keyboard")), true, 1)

        val written = dao.saveDay("2026-12-07", listOf(usage("2026-12-07", "kb", 1_000)), listOf(app("kb", "Keyboard", isSystem = true)), true, 2)

        assertFalse(written)
        assertTrue(dao.appsForDay("2026-12-07").single().isSystem)
    }

    @Test
    fun `an uninstalled app doesn't reset its system flag`() = runTest {
        dao.saveDay("2026-12-07", listOf(usage("2026-12-07", "kb", 1_000)), listOf(app("kb", "Keyboard", isSystem = true)), true, 1)

        dao.saveDay("2026-12-08", listOf(usage("2026-12-08", "kb", 1_000)), listOf(app("kb", "kb", isSystem = null)), false, 2)

        assertTrue(dao.appsForDay("2026-12-07").single().isSystem)
    }

    @Test
    fun `app totals sum a range per app with label and system flag`() = runTest {
        dao.saveDay("2026-12-07", listOf(usage("2026-12-07", "a", 1_000, 2), usage("2026-12-07", "kb", 9_000, 1)),
            listOf(app("a", "App A"), app("kb", "Keyboard", isSystem = true)), true, 1)
        dao.saveDay("2026-12-08", listOf(usage("2026-12-08", "a", 3_000, 1)), listOf(app("a", "App A")), true, 1)
        dao.saveDay("2026-12-09", listOf(usage("2026-12-09", "a", 100_000, 1)), listOf(app("a", "App A")), false, 1)

        val totals = dao.appTotals("2026-12-07", "2026-12-08")

        assertEquals(
            listOf(AppTotalRow("kb", "Keyboard", true, 9_000, 1), AppTotalRow("a", "App A", false, 4_000, 3)),
            totals,
        )
    }

    @Test
    fun `app days and collected days cover the inclusive range`() = runTest {
        dao.saveDay("2026-12-06", listOf(usage("2026-12-06", "a", 1_000)), listOf(app("a", "App A")), true, 1)
        dao.saveDay("2026-12-07", emptyList(), emptyList(), true, 1)
        dao.saveDay("2026-12-08", listOf(usage("2026-12-08", "kb", 2_000, 3), usage("2026-12-08", "a", 5_000, 1)),
            listOf(app("a", "App A"), app("kb", "Keyboard", isSystem = true)), false, 1)
        dao.saveDay("2026-12-09", listOf(usage("2026-12-09", "a", 9_000)), listOf(app("a", "App A")), false, 1)

        assertEquals(
            listOf(
                AppDayRow("2026-12-08", "a", "App A", 5_000, 1, false),
                AppDayRow("2026-12-08", "kb", "Keyboard", 2_000, 3, true),
            ),
            dao.appDaysBetween("2026-12-07", "2026-12-08"),
        )
        assertEquals(
            listOf(CollectedDayRow("2026-12-07", true), CollectedDayRow("2026-12-08", false)),
            dao.collectedDaysBetween("2026-12-07", "2026-12-08"),
        )
    }

    @Test
    fun `picture-in-picture time is kept apart from foreground time`() = runTest {
        val rows = listOf(
            AppUsageDailyEntity("2026-12-08", "yt", 2_000, 1, pipMs = 5_000),
            usage("2026-12-08", "b", 6_000),
        )
        dao.saveDay("2026-12-08", rows, listOf(app("yt"), app("b")), true, 1)

        val totals = dao.appTotals("2026-12-08", "2026-12-08")
        assertEquals(listOf("yt" to 5_000L, "b" to 0L), totals.map { it.pkg to it.pipMs })
        assertEquals(listOf("yt", "b"), dao.appsForDay("2026-12-08").map { it.pkg })
        assertEquals(8_000L, dao.storedTotal("2026-12-08"))
        assertEquals(8_000L, dao.dailyTotals("2026-12-08", "2026-12-08", emptyList()).single().foregroundMs)
    }

    @Test
    fun `oldest day and stored day count`() = runTest {
        assertEquals(StatsRow(null, 0, null), dao.stats())

        dao.saveDay("2026-12-08", emptyList(), emptyList(), false, 7)
        dao.saveDay("2026-11-30", emptyList(), emptyList(), true, 3)

        assertEquals(StatsRow("2026-11-30", 2, 7), dao.stats())
    }

    @Test
    fun `negative values are rejected`() = runTest {
        val result = runCatching {
            dao.saveDay("2026-12-08", listOf(usage("2026-12-08", "a", -1)), listOf(app("a")), true, 1)
        }

        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
        assertNull(dao.storedTotal("2026-12-08"))
    }

    @Test
    fun `daily totals work with nothing excluded`() = runTest {
        dao.saveDay("2026-12-08", listOf(usage("2026-12-08", "a", 3_000)), listOf(app("a")), true, 1)

        assertEquals(3_000L, dao.dailyTotals("2026-12-08", "2026-12-08", emptyList()).single().foregroundMs)
    }

    private fun hour(pkg: String, hour: Int, ms: Long) = AppUsageHourlyEntity("2026-12-08", pkg, hour, ms, 0)

    @Test
    fun `hours are summed over apps, without system apps unless asked`() = runTest {
        dao.saveDay("2026-12-08", listOf(usage("2026-12-08", "a", 3_000), usage("2026-12-08", "b", 4_000), usage("2026-12-08", "kb", 9_000)),
            listOf(app("a"), app("b"), app("kb", isSystem = true)), true, 1,
            listOf(hour("a", 9, 1_000), hour("a", 21, 2_000), hour("b", 9, 4_000), hour("kb", 9, 9_000)))

        assertEquals(listOf(HourTotalRow(9, 5_000), HourTotalRow(21, 2_000)), dao.hourTotals("2026-12-08", includeSystem = false))
        assertEquals(listOf(HourTotalRow(9, 14_000), HourTotalRow(21, 2_000)), dao.hourTotals("2026-12-08", includeSystem = true))
    }

    @Test
    fun `a growing day replaces its hours and a refused one keeps them`() = runTest {
        fun day(ms: Long) = listOf(usage("2026-12-08", "a", ms))
        dao.saveDay("2026-12-08", day(1_000), listOf(app("a")), false, 1, listOf(hour("a", 8, 1_000)))

        dao.saveDay("2026-12-08", day(5_000), listOf(app("a")), false, 2, listOf(hour("a", 9, 5_000)))
        assertEquals(listOf(hour("a", 9, 5_000)), dao.hoursForDay("2026-12-08"))

        assertFalse(dao.saveDay("2026-12-08", day(2_000), listOf(app("a")), true, 3, listOf(hour("a", 10, 2_000))))
        assertEquals(listOf(hour("a", 9, 5_000)), dao.hoursForDay("2026-12-08"))
    }

    @Test
    fun `a finished day takes added hours but not other times`() = runTest {
        dao.saveDay("2026-12-08", listOf(usage("2026-12-08", "a", 5_000)), listOf(app("a")), true, 1)

        // Collected again in another time zone: the neighbouring day's use falls into it.
        assertFalse(dao.saveDay("2026-12-08", listOf(usage("2026-12-08", "a", 7_000)), listOf(app("a")), true, 2, listOf(hour("a", 9, 7_000))))
        assertEquals(5_000L, dao.storedTotal("2026-12-08"))

        assertTrue(dao.saveDay("2026-12-08", listOf(usage("2026-12-08", "a", 5_000)), listOf(app("a")), true, 3, listOf(hour("a", 9, 5_000))))
        assertEquals(listOf(hour("a", 9, 5_000)), dao.hoursForDay("2026-12-08"))
    }

    @Test
    fun `confirmed zero days before the first use stay`() = runTest {
        dao.saveDay("2026-12-10", emptyList(), emptyList(), true, 1)
        dao.saveDay("2026-12-11", listOf(usage("2026-12-11", "a", 5_000)), listOf(app("a")), true, 1)

        dao.deleteLeadingEmptyDays()
        assertEquals(0L, dao.storedTotal("2026-12-10"))

        // As if a version without the check had stored them.
        dao.deleteLeadingEmptyDays(checked = CALC_VERSION + 1)
        assertNull(dao.storedTotal("2026-12-10"))
        assertEquals(5_000L, dao.storedTotal("2026-12-11"))
    }

    @Test
    fun `a whole day stays complete when its start was dropped later`() = runTest {
        val day = listOf(usage("2026-12-08", "a", 5_000))
        dao.saveDay("2026-12-08", day, listOf(app("a")), true, 1)

        dao.saveDay("2026-12-08", day, listOf(app("a")), false, 2)

        assertEquals(listOf("2026-12-08"), dao.completeDays())
    }

    @Test
    fun `deleting old days removes every trace of them and keeps the rest`() = runTest {
        fun hourOf(day: String, pkg: String) = AppUsageHourlyEntity(day, pkg, 9, 1_000, 0)
        for ((day, pkg) in listOf("2026-11-01" to "old", "2026-11-02" to "a", "2026-11-03" to "a")) {
            dao.saveDay(day, listOf(usage(day, pkg, 1_000)), listOf(app(pkg, "Label $pkg")), true, 1, listOf(hourOf(day, pkg)))
        }
        assertEquals(2, dao.daysBefore("2026-11-03"))

        dao.deleteBefore("2026-11-03")

        assertEquals(0, dao.daysBefore("2026-11-03"))
        assertEquals(StatsRow("2026-11-03", 1, 1), dao.stats())
        assertEquals(listOf("Label a"), dao.appTotals("2026-01-01", "2026-12-31").map { it.label })
        assertEquals(emptyList<AppUsageHourlyEntity>(), dao.hoursForDay("2026-11-02"))
        assertEquals(1, dao.hoursForDay("2026-11-03").size)
        // The label went with the last day of that app.
        dao.saveDay("2026-11-04", listOf(usage("2026-11-04", "old", 1_000)), listOf(app("old", "old", isSystem = null)), true, 2)
        assertEquals("old", dao.appsForDay("2026-11-04").single().label)
    }

    private fun habits(day: String, pickups: Int) = DayHabitsEntity(day, pickups, 1, 60_000, 10L, 20L, 0)

    @Test
    fun `habits are saved with their day and only when the day is written`() = runTest {
        assertTrue(dao.saveDay("2026-12-08", listOf(usage("2026-12-08", "a", 10_000)), listOf(app("a")), false, 1, habits = habits("2026-12-08", 5)))
        // Less time: Android dropped events, so its habits would be short too.
        assertFalse(dao.saveDay("2026-12-08", listOf(usage("2026-12-08", "a", 4_000)), listOf(app("a")), false, 2, habits = habits("2026-12-08", 2)))
        assertEquals(listOf(habits("2026-12-08", 5)), dao.habitsBetween("2026-12-08", "2026-12-08"))

        assertTrue(dao.saveDay("2026-12-08", listOf(usage("2026-12-08", "a", 20_000)), listOf(app("a")), true, 3, habits = habits("2026-12-08", 9)))
        assertEquals(listOf(habits("2026-12-08", 9)), dao.habitsBetween("2026-12-08", "2026-12-08"))

        // Without habits (a test, or none counted) the stored ones stay.
        assertTrue(dao.saveDay("2026-12-09", listOf(usage("2026-12-09", "a", 1_000)), listOf(app("a")), true, 3))
        assertEquals(listOf("2026-12-08"), dao.habitsBetween("2026-12-01", "2026-12-31").map { it.day })
    }

    @Test
    fun `a day stored without habits gets them from a whole collection even when its times are kept`() = runTest {
        fun row(ms: Long, pip: Long) = AppUsageDailyEntity("2026-12-08", "yt", ms, 1, pipMs = pip)
        // Stored by an older calculation: a lot of picture-in-picture time, no habits yet.
        dao.saveDay("2026-12-08", listOf(row(334_000, 62_000)), listOf(app("yt")), true, 1)
        db.useWriterConnection { it.executeSQL("UPDATE collected_days SET calc_version = ${CALC_VERSION - 1}") }

        // A cut collection may have lost events: its habits are not taken.
        assertFalse(dao.saveDay("2026-12-08", listOf(row(338_000, 0)), listOf(app("yt")), false, 2, habits = habits("2026-12-08", 3)))
        assertEquals(emptyList<DayHabitsEntity>(), dao.habitsBetween("2026-12-08", "2026-12-08"))

        // Less foreground time than stored: events are gone, or the day's midnights moved.
        assertFalse(dao.saveDay("2026-12-08", listOf(row(300_000, 0)), listOf(app("yt")), true, 2, habits = habits("2026-12-08", 4)))
        assertEquals(emptyList<DayHabitsEntity>(), dao.habitsBetween("2026-12-08", "2026-12-08"))

        // A whole one counts picture-in-picture differently and loses on the times, but its habits are whole.
        assertFalse(dao.saveDay("2026-12-08", listOf(row(338_000, 0)), listOf(app("yt")), true, 3, habits = habits("2026-12-08", 7)))
        assertEquals(listOf(habits("2026-12-08", 7)), dao.habitsBetween("2026-12-08", "2026-12-08"))
        // The stored times are untouched.
        assertEquals(334_000L, dao.storedTotal("2026-12-08"))
        assertEquals(62_000L, dao.appsForDay("2026-12-08").single().pipMs)

        // Habits that are stored are never replaced by a collection that loses.
        assertFalse(dao.saveDay("2026-12-08", listOf(row(338_000, 0)), listOf(app("yt")), true, 4, habits = habits("2026-12-08", 9)))
        assertEquals(listOf(habits("2026-12-08", 7)), dao.habitsBetween("2026-12-08", "2026-12-08"))
    }

    @Test
    fun `a day of the current calculation is not given habits by a collection that loses`() = runTest {
        fun row(ms: Long, pip: Long) = AppUsageDailyEntity("2026-12-08", "yt", ms, 1, pipMs = pip)
        dao.saveDay("2026-12-08", listOf(row(334_000, 62_000)), listOf(app("yt")), true, 1)

        // Same calculation, other times: the midnights moved, so these habits are another day's.
        assertFalse(dao.saveDay("2026-12-08", listOf(row(338_000, 0)), listOf(app("yt")), true, 2, habits = habits("2026-12-08", 7)))
        assertEquals(emptyList<DayHabitsEntity>(), dao.habitsBetween("2026-12-08", "2026-12-08"))
    }

    @Test
    fun `a day's long sessions are replaced and deleted with its habits`() = runTest {
        fun session(n: Int, pkg: String, ms: Long) = DaySessionEntity("2026-12-08", n, pkg, ms)
        val first = listOf(session(0, "yt", 3_600_000), session(1, "chat", 900_000), session(1, "news", 700_000))
        assertTrue(dao.saveDay("2026-12-08", listOf(usage("2026-12-08", "a", 10_000)), listOf(app("a")), false, 1, habits = habits("2026-12-08", 5), sessions = first))
        assertEquals(first, dao.sessionsBetween("2026-12-08", "2026-12-08"))

        // A collection that loses keeps the stored sessions, as it keeps the habits.
        assertFalse(dao.saveDay("2026-12-08", listOf(usage("2026-12-08", "a", 4_000)), listOf(app("a")), false, 2, habits = habits("2026-12-08", 2), sessions = emptyList()))
        assertEquals(first, dao.sessionsBetween("2026-12-08", "2026-12-08"))

        // The grown day replaces them all.
        val second = listOf(session(0, "yt", 4_000_000))
        assertTrue(dao.saveDay("2026-12-08", listOf(usage("2026-12-08", "a", 20_000)), listOf(app("a")), true, 3, habits = habits("2026-12-08", 9), sessions = second))
        assertEquals(second, dao.sessionsBetween("2026-12-01", "2026-12-31"))

        dao.deleteBefore("2026-12-09")
        assertEquals(emptyList<DaySessionEntity>(), dao.sessionsBetween("2026-12-01", "2026-12-31"))
    }

    @Test
    fun `a whole day collected again from a cut log keeps its habits and sessions`() = runTest {
        val stored = listOf(DaySessionEntity("2026-12-08", 0, "yt", 3_600_000))
        assertTrue(dao.saveDay("2026-12-08", listOf(usage("2026-12-08", "a", 10_000)), listOf(app("a")), true, 1, habits = habits("2026-12-08", 40), sessions = stored))
        db.useWriterConnection { it.executeSQL("UPDATE collected_days SET calc_version = ${CALC_VERSION - 1}") }

        // The same times, so the day is written, but the cut part's unlocks are missing.
        assertTrue(dao.saveDay("2026-12-08", listOf(usage("2026-12-08", "a", 10_000)), listOf(app("a")), false, 2, habits = habits("2026-12-08", 34), sessions = emptyList()))
        assertEquals(listOf(habits("2026-12-08", 40)), dao.habitsBetween("2026-12-08", "2026-12-08"))
        assertEquals(stored, dao.sessionsBetween("2026-12-08", "2026-12-08"))

        // Today, not finished and never stored whole, keeps taking each new count.
        assertTrue(dao.saveDay("2026-12-09", listOf(usage("2026-12-09", "a", 10_000)), listOf(app("a")), false, 3, habits = habits("2026-12-09", 3)))
        assertTrue(dao.saveDay("2026-12-09", listOf(usage("2026-12-09", "a", 20_000)), listOf(app("a")), false, 4, habits = habits("2026-12-09", 7)))
        assertEquals(listOf(habits("2026-12-09", 7)), dao.habitsBetween("2026-12-09", "2026-12-09"))
    }

    @Test
    fun `deleting old days deletes their habits`() = runTest {
        dao.saveDay("2026-12-08", listOf(usage("2026-12-08", "a", 10_000)), listOf(app("a")), true, 1, habits = habits("2026-12-08", 5))
        dao.saveDay("2026-12-09", listOf(usage("2026-12-09", "a", 10_000)), listOf(app("a")), true, 1, habits = habits("2026-12-09", 6))

        dao.deleteBefore("2026-12-09")

        assertEquals(listOf("2026-12-09"), dao.habitsBetween("2026-12-01", "2026-12-31").map { it.day })
    }

    @Test
    fun `deleting the hours also deletes the habits' times of day`() = runTest {
        dao.saveDay("2026-12-08", listOf(usage("2026-12-08", "a", 10_000)), listOf(app("a")), true, 1, habits = habits("2026-12-08", 5))

        dao.deleteAllHours()

        assertEquals(
            listOf(DayHabitsEntity("2026-12-08", 5, 1, 60_000, null, null, null)),
            dao.habitsBetween("2026-12-01", "2026-12-31"),
        )
    }
}

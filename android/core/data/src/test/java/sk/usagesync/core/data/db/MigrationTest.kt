package sk.usagesync.core.data.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class MigrationTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    /** Creates a database exactly as the exported schema of [version] describes it. */
    private fun createFromSchema(version: Int, file: File): SQLiteDatabase {
        val schema = JSONObject(File("schemas/${UsageDatabase::class.java.name}/$version.json").readText())
            .getJSONObject("database")
        file.parentFile!!.mkdirs()
        return SQLiteDatabase.openOrCreateDatabase(file, null).apply {
            val entities = schema.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val e = entities.getJSONObject(i)
                execSQL(e.getString("createSql").replace("\${TABLE_NAME}", e.getString("tableName")))
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) execSQL(setup.getString(i))
            this.version = version
        }
    }

    private fun at(day: String) = java.time.Instant.parse("${day}T08:00:00Z").toEpochMilli()

    @Test
    fun `version 1 to the current one keeps the history and has it recalculated`() = runTest {
        val file = context.getDatabasePath("migration.db")
        createFromSchema(1, file).use { old ->
            old.execSQL("INSERT INTO apps (package, label, is_system) VALUES ('yt', 'YouTube', 0)")
            for (day in listOf("2026-12-01", "2026-12-11", "2026-12-19")) {
                old.execSQL("INSERT INTO app_usage_daily (day, package, foreground_ms, launches) VALUES ('$day', 'yt', 41000, 3)")
                old.execSQL("INSERT INTO collected_days (day, total_ms, complete, collected_at) VALUES ('$day', 41000, 1, 7)")
            }
            old.execSQL("INSERT INTO collected_days (day, total_ms, complete, collected_at) VALUES ('2026-12-20', 0, 0, 7)")
        }

        val db = Room.databaseBuilder<UsageDatabase>(context, file.absolutePath)
            .setDriver(AndroidSQLiteDriver())
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
            .build()
        try {
            val dao = db.usageDao()
            assertEquals(emptyList<String>(), dao.completeDays())
            // Until then, and for good if Android no longer has the events, they stay complete.
            assertEquals(
                listOf("2026-12-01", "2026-12-11", "2026-12-19"),
                dao.collectedDaysBetween("2026-12-01", "2026-12-20").filter { it.complete }.map { it.day },
            )
            assertEquals(
                AppTotalRow("yt", "YouTube", false, foregroundMs = 123_000, launches = 9, pipMs = 0),
                dao.appTotals("2026-12-01", "2026-12-20").single(),
            )

            // Collecting a day again adds its picture-in-picture time.
            val row = AppUsageDailyEntity("2026-12-19", "yt", 41_000, 3, pipMs = 21_000)
            assertTrue(dao.saveDay("2026-12-19", listOf(row), listOf(AppUpdate("yt", "YouTube", false)), true, 8))
            assertEquals(21_000L, dao.appsForDay("2026-12-19").single().pipMs)
            assertEquals(listOf("2026-12-19"), dao.completeDays())
        } finally {
            db.close()
        }
    }

    @Test
    fun `version 2 to 3 keeps the history and collects the hours of days Android still has`() = runTest {
        val file = context.getDatabasePath("migration-2-3.db")
        createFromSchema(2, file).use { old ->
            old.execSQL("INSERT INTO apps (package, label, is_system) VALUES ('yt', 'YouTube', 0)")
            old.execSQL("INSERT INTO app_usage_daily (day, package, foreground_ms, launches, pip_ms) VALUES ('2026-12-19', 'yt', 41000, 3, 21000)")
            old.execSQL("INSERT INTO collected_days (day, total_ms, complete, collected_at, calc_version) VALUES ('2026-12-19', 41000, 1, ${at("2026-12-28")}, 2)")
            old.execSQL("INSERT INTO app_usage_daily (day, package, foreground_ms, launches, pip_ms) VALUES ('2026-12-20', 'yt', 5000, 1, 0)")
            old.execSQL("INSERT INTO collected_days (day, total_ms, complete, collected_at, calc_version) VALUES ('2026-12-20', 5000, 1, ${at("2026-12-21")}, 2)")
            old.execSQL("INSERT INTO collected_days (day, total_ms, complete, collected_at, calc_version) VALUES ('2026-12-18', 0, 1, ${at("2026-12-28")}, 2)")
        }

        val db = Room.databaseBuilder<UsageDatabase>(context, file.absolutePath)
            .setDriver(AndroidSQLiteDriver())
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
            .build()
        try {
            val dao = db.usageDao()
            val stored = dao.appsForDay("2026-12-19").single()
            assertEquals(41_000L to 21_000L, stored.foregroundMs to stored.pipMs)
            assertEquals(emptyList<AppUsageHourlyEntity>(), dao.hoursForDay("2026-12-19"))
            assertEquals(emptyList<String>(), dao.completeDays())

            // Version 2 also called days complete whose start Android had already dropped.
            val cut = AppUsageDailyEntity("2026-12-19", "yt", 41_000, 3, pipMs = 21_000)
            assertTrue(dao.saveDay("2026-12-19", listOf(cut), listOf(AppUpdate("yt", "YouTube", false)), false, 8))
            assertEquals(listOf(CollectedDayRow("2026-12-19", false)), dao.collectedDaysBetween("2026-12-19", "2026-12-19"))

            // But one collected the day after was whole then, even if its start is gone by now.
            val whole = AppUsageDailyEntity("2026-12-20", "yt", 5_000, 1)
            assertTrue(dao.saveDay("2026-12-20", listOf(whole), listOf(AppUpdate("yt", "YouTube", false)), false, 8))
            assertEquals(listOf("2026-12-20"), dao.completeDays())
            // And it stored a zero day for one Android had no events left for.
            dao.deleteLeadingEmptyDays()
            assertEquals(null, dao.storedTotal("2026-12-18"))

            val hours = listOf(AppUsageHourlyEntity("2026-12-19", "yt", 20, 41_000, 21_000))
            val row = AppUsageDailyEntity("2026-12-19", "yt", 41_000, 3, pipMs = 21_000)
            assertTrue(dao.saveDay("2026-12-19", listOf(row), listOf(AppUpdate("yt", "YouTube", false)), true, 8, hours))
            assertEquals(hours, dao.hoursForDay("2026-12-19"))
            assertEquals(listOf("2026-12-19", "2026-12-20"), dao.completeDays().sorted())
        } finally {
            db.close()
        }
    }

    @Test
    fun `version 3 to 4 keeps the history and adds habits only for days collected again`() = runTest {
        val file = context.getDatabasePath("migration-3-4.db")
        createFromSchema(3, file).use { old ->
            old.execSQL("INSERT INTO apps (package, label, is_system) VALUES ('yt', 'YouTube', 0)")
            old.execSQL("INSERT INTO app_usage_daily (day, package, foreground_ms, launches, pip_ms) VALUES ('2026-12-19', 'yt', 41000, 3, 0)")
            old.execSQL("INSERT INTO app_usage_hourly (day, package, hour, foreground_ms, pip_ms) VALUES ('2026-12-19', 'yt', 20, 41000, 0)")
            old.execSQL("INSERT INTO collected_days (day, total_ms, complete, collected_at, calc_version) VALUES ('2026-12-19', 41000, 1, ${at("2026-12-20")}, 4)")
        }

        val db = Room.databaseBuilder<UsageDatabase>(context, file.absolutePath)
            .setDriver(AndroidSQLiteDriver())
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
            .build()
        try {
            val dao = db.usageDao()
            assertEquals(41_000L, dao.appsForDay("2026-12-19").single().foregroundMs)
            assertEquals(1, dao.hoursForDay("2026-12-19").size)
            assertEquals(emptyList<DayHabitsEntity>(), dao.habitsBetween("2026-12-01", "2026-12-31"))
            // Collected again while Android still has the events: same times, now with habits.
            assertEquals(emptyList<String>(), dao.completeDays())
            val row = AppUsageDailyEntity("2026-12-19", "yt", 41_000, 3)
            val habits = DayHabitsEntity("2026-12-19", 12, 4, 600_000, 1L, 2L, 0)
            assertTrue(dao.saveDay("2026-12-19", listOf(row), listOf(AppUpdate("yt", "YouTube", false)), true, 8, habits = habits))
            assertEquals(listOf(habits), dao.habitsBetween("2026-12-01", "2026-12-31"))
            assertEquals(listOf("2026-12-19"), dao.completeDays())
        } finally {
            db.close()
        }
    }

    @Test
    fun `version 4 to 5 keeps the history and its habits, and adds long sessions for days collected again`() = runTest {
        val file = context.getDatabasePath("migration-4-5.db")
        createFromSchema(4, file).use { old ->
            old.execSQL("INSERT INTO apps (package, label, is_system) VALUES ('yt', 'YouTube', 0)")
            old.execSQL("INSERT INTO app_usage_daily (day, package, foreground_ms, launches, pip_ms) VALUES ('2026-12-19', 'yt', 3600000, 3, 0)")
            old.execSQL("INSERT INTO app_usage_hourly (day, package, hour, foreground_ms, pip_ms) VALUES ('2026-12-19', 'yt', 20, 3600000, 0)")
            old.execSQL("INSERT INTO day_habits (day, pickups, quick_checks, longest_session_ms, first_use_at, last_use_at, late_night_ms) VALUES ('2026-12-19', 12, 4, 3600000, 1, 2, 0)")
            old.execSQL("INSERT INTO collected_days (day, total_ms, complete, collected_at, calc_version) VALUES ('2026-12-19', 3600000, 1, ${at("2026-12-20")}, 6)")
        }

        val db = Room.databaseBuilder<UsageDatabase>(context, file.absolutePath)
            .setDriver(AndroidSQLiteDriver())
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
            .build()
        try {
            val dao = db.usageDao()
            val habits = DayHabitsEntity("2026-12-19", 12, 4, 3_600_000, 1L, 2L, 0)
            assertEquals(3_600_000L, dao.appsForDay("2026-12-19").single().foregroundMs)
            assertEquals(1, dao.hoursForDay("2026-12-19").size)
            // The stored habits stay, marked as from before sessions were counted.
            assertEquals(listOf(habits), dao.habitsBetween("2026-12-01", "2026-12-31"))
            assertEquals(false, dao.habitsBetween("2026-12-01", "2026-12-31").single().sessionsCounted)
            assertEquals(emptyList<DaySessionEntity>(), dao.sessionsBetween("2026-12-01", "2026-12-31"))
            // Collected again while Android still has the events: same times, now with its long session.
            assertEquals(emptyList<String>(), dao.completeDays())
            val row = AppUsageDailyEntity("2026-12-19", "yt", 3_600_000, 3)
            val session = DaySessionEntity("2026-12-19", 0, "yt", 3_600_000)
            val counted = habits.copy(sessionsCounted = true)
            assertTrue(dao.saveDay("2026-12-19", listOf(row), listOf(AppUpdate("yt", "YouTube", false)), true, 8, habits = counted, sessions = listOf(session)))
            assertEquals(listOf(session), dao.sessionsBetween("2026-12-01", "2026-12-31"))
            assertEquals(listOf(counted), dao.habitsBetween("2026-12-01", "2026-12-31"))
            assertEquals(listOf("2026-12-19"), dao.completeDays())
        } finally {
            db.close()
        }
    }
}

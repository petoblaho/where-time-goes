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

    @Test
    fun `version 1 to 2 keeps the history and has it recalculated`() = runTest {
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
            .addMigrations(MIGRATION_1_2)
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
}

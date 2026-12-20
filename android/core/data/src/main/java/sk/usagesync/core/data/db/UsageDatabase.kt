package sk.usagesync.core.data.db

import androidx.room3.Database
import androidx.room3.RoomDatabase
import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

@Database(
    entities = [AppEntity::class, CollectedDayEntity::class, AppUsageDailyEntity::class],
    version = 2,
    exportSchema = true,
)
abstract class UsageDatabase : RoomDatabase() {
    abstract fun usageDao(): UsageDao
}

/**
 * Adds `pip_ms`, and reopens the newest days so the next collection fills it in for as long as
 * Android still has their events. A reopened day keeps its stored rows until then.
 */
internal val MIGRATION_1_2 = object : Migration(1, 2) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE app_usage_daily ADD COLUMN pip_ms INTEGER NOT NULL DEFAULT 0")
        connection.execSQL(
            "UPDATE collected_days SET complete = 0 " +
                "WHERE day >= (SELECT date(MAX(day), '-9 days') FROM collected_days)"
        )
    }
}

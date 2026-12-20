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
 * Adds `pip_ms`, and `calc_version` with 1 for the days stored so far: the next collections
 * recalculate those Android still has events for. The others stay complete as they are.
 */
internal val MIGRATION_1_2 = object : Migration(1, 2) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE app_usage_daily ADD COLUMN pip_ms INTEGER NOT NULL DEFAULT 0")
        connection.execSQL("ALTER TABLE collected_days ADD COLUMN calc_version INTEGER NOT NULL DEFAULT 1")
    }
}

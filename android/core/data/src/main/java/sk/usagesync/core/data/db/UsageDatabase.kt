package sk.usagesync.core.data.db

import androidx.room3.Database
import androidx.room3.RoomDatabase
import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

@Database(
    entities = [
        AppEntity::class, CollectedDayEntity::class, AppUsageDailyEntity::class, AppUsageHourlyEntity::class,
        DayHabitsEntity::class, DaySessionEntity::class,
    ],
    version = 5,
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

/** Adds `app_usage_hourly`. The raised [CALC_VERSION] fills it for days Android still has. */
internal val MIGRATION_2_3 = object : Migration(2, 3) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            """CREATE TABLE IF NOT EXISTS `app_usage_hourly` (`day` TEXT NOT NULL, `package` TEXT NOT NULL,
               `hour` INTEGER NOT NULL, `foreground_ms` INTEGER NOT NULL, `pip_ms` INTEGER NOT NULL,
               PRIMARY KEY(`day`, `package`, `hour`))"""
        )
    }
}

/** Adds `day_habits`. The raised [CALC_VERSION] fills it for days Android still has. */
internal val MIGRATION_3_4 = object : Migration(3, 4) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            """CREATE TABLE IF NOT EXISTS `day_habits` (`day` TEXT NOT NULL, `pickups` INTEGER NOT NULL,
               `quick_checks` INTEGER NOT NULL, `longest_session_ms` INTEGER NOT NULL, `first_use_at` INTEGER,
               `last_use_at` INTEGER, `late_night_ms` INTEGER, PRIMARY KEY(`day`))"""
        )
    }
}

/**
 * Adds `day_sessions`, and `sessions_counted` with 0 for the habits stored so far: their long
 * sessions are unknown. The raised [CALC_VERSION] counts them for days Android still has.
 */
internal val MIGRATION_4_5 = object : Migration(4, 5) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            """CREATE TABLE IF NOT EXISTS `day_sessions` (`day` TEXT NOT NULL, `n` INTEGER NOT NULL,
               `package` TEXT NOT NULL, `ms` INTEGER NOT NULL, PRIMARY KEY(`day`, `n`, `package`))"""
        )
        connection.execSQL("ALTER TABLE day_habits ADD COLUMN sessions_counted INTEGER NOT NULL DEFAULT 0")
    }
}

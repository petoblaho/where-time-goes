package sk.usagesync.core.data.db

import androidx.room3.Database
import androidx.room3.RoomDatabase

@Database(
    entities = [AppEntity::class, CollectedDayEntity::class, AppUsageDailyEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class UsageDatabase : RoomDatabase() {
    abstract fun usageDao(): UsageDao
}

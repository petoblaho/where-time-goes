package sk.usagesync.core.data

import android.content.Context
import androidx.room3.Room
import net.zetetic.database.sqlcipher.driver.SQLCipherDriver
import sk.usagesync.core.data.db.AppEntity
import sk.usagesync.core.data.db.AppUsageDailyEntity
import sk.usagesync.core.data.db.UsageDatabase
import java.io.File
import java.time.LocalDate

/**
 * The phone's own usage history (privacy mode 1, local only), in an encrypted database.
 *
 * Android keeps the detailed event log for only about 7-10 days, so this database is the
 * long-term record: a day is never wiped or shrunk by a later collection.
 */
class UsageStore(private val db: UsageDatabase) {

    data class DayTotal(val day: LocalDate, val foregroundMs: Long, val launches: Int)

    private val dao get() = db.usageDao()

    /** Days that are fully stored and need no further collection. */
    suspend fun completeDays(): Set<LocalDate> =
        dao.completeDays().mapTo(HashSet(), LocalDate::parse)

    /**
     * Stores one day's rows unless that would shrink the stored day (see `UsageDao.saveDay`).
     * Returns true if the day was written.
     */
    suspend fun saveDay(day: LocalDate, rows: List<AppDay>, complete: Boolean, collectedAt: Long): Boolean {
        val key = day.toString()
        return dao.saveDay(
            day = key,
            rows = rows.map { AppUsageDailyEntity(key, it.pkg, it.foregroundMs, it.launches) },
            // is_system is filled in by the collector work in #6; false until then.
            apps = rows.map { AppEntity(it.pkg, it.label, isSystem = false) },
            complete = complete,
            collectedAt = collectedAt,
        )
    }

    suspend fun appsForDay(day: LocalDate): List<AppDay> =
        dao.appsForDay(day.toString()).map { AppDay(day, it.pkg, it.label, it.foregroundMs, it.launches) }

    /** Per-day totals for [from]..[to], leaving out [excluded] packages (e.g. the launcher). */
    suspend fun dailyTotals(from: LocalDate, to: LocalDate, excluded: Set<String>): List<DayTotal> =
        dao.dailyTotals(from.toString(), to.toString(), excluded.toList())
            .map { DayTotal(LocalDate.parse(it.day), it.foregroundMs, it.launches) }

    suspend fun lastCollectedAt(): Long = dao.lastCollectedAt() ?: 0L

    companion object {
        /**
         * Until sign-in exists (Stage 1b) there is one database, `local.db`. Its passphrase
         * lives encrypted in `noBackupFilesDir`, wrapped by a Keystore key.
         */
        private const val DB_NAME = "local.db"
        private const val KEY_FILE = "local.db.key"
        private const val KEY_ALIAS = "usage-db-local"

        @Volatile private var instance: UsageStore? = null

        fun get(context: Context): UsageStore =
            instance ?: synchronized(this) {
                instance ?: open(context.applicationContext).also { instance = it }
            }

        private fun open(context: Context): UsageStore {
            System.loadLibrary("sqlcipher")
            val keys = KeyManager(File(context.noBackupFilesDir, KEY_FILE), KeystoreCipher(KEY_ALIAS))
            val driver = SQLCipherDriver(KeyManager.sqlcipherRawKey(keys.passphrase()), null, null)
            val db = Room.databaseBuilder<UsageDatabase>(context, context.getDatabasePath(DB_NAME).absolutePath)
                .setDriver(driver)
                .build()
            return UsageStore(db)
        }
    }
}

package sk.usagesync.core.data

import android.content.Context
import androidx.room3.Room
import net.zetetic.database.sqlcipher.driver.SQLCipherDriver
import sk.usagesync.core.data.db.AppUpdate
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
class UsageStore(private val db: UsageDatabase) : UsageReader {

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
            apps = rows.map { AppUpdate(it.pkg, it.label, it.isSystem) },
            complete = complete,
            collectedAt = collectedAt,
        )
    }

    suspend fun appsForDay(day: LocalDate): List<AppDay> =
        dao.appsForDay(day.toString()).map { AppDay(day, it.pkg, it.label, it.foregroundMs, it.launches, it.isSystem) }

    override suspend fun appTotals(from: LocalDate, to: LocalDate): List<AppTotal> =
        dao.appTotals(from.toString(), to.toString())
            .map { AppTotal(it.pkg, it.label, it.isSystem, it.foregroundMs, it.launches) }

    override suspend fun appDays(from: LocalDate, to: LocalDate): List<AppDayUsage> =
        dao.appDaysBetween(from.toString(), to.toString()).map {
            AppDayUsage(LocalDate.parse(it.day), it.pkg, it.label, it.isSystem, it.foregroundMs, it.launches)
        }

    override suspend fun collectedDays(from: LocalDate, to: LocalDate): Map<LocalDate, Boolean> =
        dao.collectedDaysBetween(from.toString(), to.toString()).associate { LocalDate.parse(it.day) to it.complete }

    override suspend fun lastCollectedAtOrNull(): Long? = dao.lastCollectedAt()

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

        /**
         * Opens the database. Throws [DatabaseKeyException] when the key can't be loaded:
         * that doesn't fix itself on a retry, and callers should show it, not crash.
         */
        internal fun open(
            context: Context,
            dbName: String = DB_NAME,
            keyFileName: String = KEY_FILE,
            keyAlias: String = KEY_ALIAS,
        ): UsageStore {
            val dbFile = context.getDatabasePath(dbName)
            val keyFile = File(context.noBackupFilesDir, keyFileName)
            if (dbFile.exists() && !keyFile.exists()) {
                // A new key would make the existing database unreadable for good.
                throw DatabaseKeyException("The database exists but its key file is missing", null)
            }
            val rawKey = try {
                System.loadLibrary("sqlcipher")
                val secret = KeyManager(keyFile, KeystoreCipher(keyAlias)).passphrase()
                KeyManager.sqlcipherRawKey(secret).also { secret.fill(0) }
            } catch (e: Exception) {
                throw DatabaseKeyException("Could not load the database key", e)
            } catch (e: UnsatisfiedLinkError) {
                throw DatabaseKeyException("Could not load SQLCipher", e)
            }
            // The driver keeps its own reference to rawKey: it needs it for every new connection.
            val db = Room.databaseBuilder<UsageDatabase>(context, dbFile.absolutePath)
                .setDriver(SQLCipherDriver(rawKey, null, null))
                .build()
            return UsageStore(db)
        }
    }

    /** Closes the database. Only for tests; the app keeps its one instance open. */
    internal fun close() = db.close()
}

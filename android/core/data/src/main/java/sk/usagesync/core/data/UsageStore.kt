package sk.usagesync.core.data

import android.content.Context
import androidx.room3.Room
import net.zetetic.database.sqlcipher.driver.SQLCipherDriver
import sk.usagesync.core.data.db.AppUpdate
import sk.usagesync.core.data.db.AppUsageDailyEntity
import sk.usagesync.core.data.db.AppUsageHourlyEntity
import sk.usagesync.core.data.db.DayHabitsEntity
import sk.usagesync.core.data.db.DaySessionEntity
import sk.usagesync.core.data.db.MIGRATION_1_2
import sk.usagesync.core.data.db.MIGRATION_2_3
import sk.usagesync.core.data.db.MIGRATION_3_4
import sk.usagesync.core.data.db.MIGRATION_4_5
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

    /** Days that are fully stored by the current calculation and need no further collection. */
    suspend fun completeDays(): Set<LocalDate> =
        dao.completeDays().mapTo(HashSet(), LocalDate::parse)

    /**
     * Stores one day's rows unless that would shrink the stored day (see `UsageDao.saveDay`).
     * Returns true if the day was written.
     */
    suspend fun saveDay(
        day: LocalDate,
        rows: List<AppDay>,
        complete: Boolean,
        collectedAt: Long,
        habits: DayHabits? = null,
        sessions: List<LongSession> = emptyList(),
        lookedBack: Boolean = false,
    ): Boolean {
        val key = day.toString()
        return dao.saveDay(
            day = key,
            rows = rows.map { AppUsageDailyEntity(key, it.pkg, it.foregroundMs, it.launches, it.pipMs) },
            apps = rows.map { AppUpdate(it.pkg, it.label, it.isSystem) },
            complete = complete,
            collectedAt = collectedAt,
            hours = rows.flatMap { app ->
                app.hours.map { AppUsageHourlyEntity(key, app.pkg, it.hour, it.foregroundMs, it.pipMs) }
            },
            habits = habits?.let {
                DayHabitsEntity(key, it.pickups, it.quickChecks, it.longestSessionMs, it.firstUseAt, it.lastUseAt, it.lateNightMs, sessionsCounted = true)
            },
            sessions = sessions.flatMapIndexed { n, session -> session.apps.map { (pkg, ms) -> DaySessionEntity(key, n, pkg, ms) } },
            lookedBack = lookedBack,
        )
    }

    /** Habits of the days between [from] and [to] that have them; see `day_habits`. */
    suspend fun habits(from: LocalDate, to: LocalDate): Map<LocalDate, DayHabits> =
        dao.habitsBetween(from.toString(), to.toString()).associate {
            LocalDate.parse(it.day) to
                DayHabits(it.pickups, it.quickChecks, it.longestSessionMs, it.firstUseAt, it.lastUseAt, it.lateNightMs)
        }

    /**
     * The long sessions of the days between [from] and [to], each day's longest first; see
     * `day_sessions`. A day whose sessions were counted and has none maps to an empty list; a
     * day stored before they were counted is missing, which is unknown, not none.
     */
    suspend fun longSessions(from: LocalDate, to: LocalDate): Map<LocalDate, List<LongSession>> {
        val rows = dao.sessionsBetween(from.toString(), to.toString()).groupBy { it.day }
        return dao.habitsBetween(from.toString(), to.toString()).filter { it.sessionsCounted }.associate { habits ->
            LocalDate.parse(habits.day) to rows[habits.day].orEmpty().groupBy { it.n }.toSortedMap().values
                .map { apps -> LongSession(apps.associate { it.pkg to it.ms }) }
        }
    }

    /** Removes zero days from before the first use; see `UsageDao.deleteLeadingEmptyDays`. */
    suspend fun deleteFalseZeroDays() = dao.deleteLeadingEmptyDays()

    /** How many stored days [settings] would delete on [today]. */
    suspend fun daysToDelete(settings: HistorySettings, today: LocalDate): Int =
        settings.oldestKept(today)?.let { dao.daysBefore(it.toString()) } ?: 0

    /** Deletes what [settings] says not to keep. */
    suspend fun prune(settings: HistorySettings, today: LocalDate) {
        settings.oldestKept(today)?.let { dao.deleteBefore(it.toString()) }
        if (!settings.keepHours) dao.deleteAllHours()
    }

    /** How many stored days are older than [day]. */
    suspend fun daysBefore(day: LocalDate): Int = dao.daysBefore(day.toString())

    /** Deletes everything stored for the days before [day]. */
    suspend fun deleteBefore(day: LocalDate) = dao.deleteBefore(day.toString())

    suspend fun appsForDay(day: LocalDate): List<AppDay> =
        dao.appsForDay(day.toString()).map { AppDay(day, it.pkg, it.label, it.foregroundMs, it.launches, it.isSystem, it.pipMs) }

    override suspend fun appTotals(from: LocalDate, to: LocalDate): List<AppTotal> =
        dao.appTotals(from.toString(), to.toString())
            .map { AppTotal(it.pkg, it.label, it.isSystem, it.foregroundMs, it.launches, it.pipMs) }

    override suspend fun appDays(from: LocalDate, to: LocalDate): List<AppDayUsage> =
        dao.appDaysBetween(from.toString(), to.toString()).map {
            AppDayUsage(LocalDate.parse(it.day), it.pkg, it.label, it.isSystem, it.foregroundMs, it.launches, it.pipMs)
        }

    override suspend fun collectedDays(from: LocalDate, to: LocalDate): Map<LocalDate, Boolean> =
        dao.collectedDaysBetween(from.toString(), to.toString()).associate { LocalDate.parse(it.day) to it.complete }

    /**
     * A day's time in front per local clock hour, for hours with use. Adds up to the day's total;
     * empty when hours weren't stored (older days, or turned off in the history settings).
     */
    suspend fun hourTotals(day: LocalDate, includeSystem: Boolean): Map<Int, Long> =
        dao.hourTotals(day.toString(), includeSystem).associate { it.hour to it.foregroundMs }

    /**
     * One app's time in the clock hour [hour] on each day from [from] to [to] that has hours
     * stored. Older days and days with hours turned off are missing, and so is a day without
     * any use at all, which can't be told apart from them.
     */
    suspend fun appHourByDay(pkg: String, hour: Int, from: LocalDate, to: LocalDate): Map<LocalDate, Long> =
        dao.appHourByDay(pkg, hour, from.toString(), to.toString()).associate { LocalDate.parse(it.day) to it.foregroundMs }

    override suspend fun lastCollectedAtOrNull(): Long? = dao.lastCollectedAt()

    /** Per-day totals for [from]..[to], leaving out [excluded] packages (e.g. the launcher). */
    suspend fun dailyTotals(from: LocalDate, to: LocalDate, excluded: Set<String>): List<DayTotal> =
        dao.dailyTotals(from.toString(), to.toString(), excluded.toList())
            .map { DayTotal(LocalDate.parse(it.day), it.foregroundMs, it.launches) }

    suspend fun lastCollectedAt(): Long = dao.lastCollectedAt() ?: 0L

    /** What the Settings screen shows about the stored history. */
    data class Stats(val oldestDay: LocalDate?, val storedDays: Int, val lastCollectedAt: Long?)

    suspend fun stats(): Stats =
        dao.stats().let { Stats(it.oldestDay?.let(LocalDate::parse), it.storedDays, it.lastCollectedAt) }

    companion object {
        /**
         * Until sign-in exists (Stage 1b) there is one database, `local.db`. Its passphrase
         * lives encrypted in `noBackupFilesDir`, wrapped by a Keystore key.
         */
        private const val DB_NAME = "local.db"
        private const val KEY_FILE = "local.db.key"
        private const val KEY_ALIAS = "usage-db-local"

        @Volatile private var instance: UsageStore? = null

        /** Bytes the database takes on disk, with its WAL, shared-memory and rollback-journal files. */
        fun databaseSize(context: Context): Long {
            val db = context.getDatabasePath(DB_NAME)
            return listOf(db, File(db.path + "-wal"), File(db.path + "-shm"), File(db.path + "-journal"))
                .sumOf { if (it.isFile) it.length() else 0L }
        }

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
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                .build()
            return UsageStore(db)
        }
    }

    /** Closes the database. Only for tests; the app keeps its one instance open. */
    internal fun close() = db.close()
}

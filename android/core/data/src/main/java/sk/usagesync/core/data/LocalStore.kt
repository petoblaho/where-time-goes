package sk.usagesync.core.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.time.LocalDate

/**
 * The phone's own usage history (privacy mode 1, local only). Plain SQLite through the
 * framework helper, so WorkManager stays the app's only dependency.
 *
 * Android keeps the detailed event log for only about 7-10 days, so this database is the
 * long-term record: a day is never wiped or shrunk by a later collection.
 */
class LocalStore private constructor(context: Context) :
    SQLiteOpenHelper(context, "usage.db", null, 1) {

    data class DayTotal(val day: LocalDate, val foregroundMs: Long, val launches: Int)

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE app_usage_daily (
                day TEXT NOT NULL,
                package TEXT NOT NULL,
                app_label TEXT NOT NULL,
                foreground_ms INTEGER NOT NULL CHECK (foreground_ms >= 0),
                launches INTEGER NOT NULL CHECK (launches >= 0),
                PRIMARY KEY (day, package))"""
        )
        // One row per stored day. complete = 1 once the day was collected after it ended.
        db.execSQL(
            """CREATE TABLE collected_days (
                day TEXT PRIMARY KEY,
                total_ms INTEGER NOT NULL,
                complete INTEGER NOT NULL,
                collected_at INTEGER NOT NULL)"""
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    /** Days that are fully stored and need no further collection. */
    fun completeDays(): Set<LocalDate> =
        readableDatabase.rawQuery("SELECT day FROM collected_days WHERE complete = 1", null).use { c ->
            buildSet { while (c.moveToNext()) add(LocalDate.parse(c.getString(0))) }
        }

    /**
     * Replaces one day's rows, unless the new collection has less total time than what is
     * stored. More time is the only expected change (the day grows, or a partial day gets
     * completed); less means the system already dropped some of that day's events.
     * Returns true if the day was written.
     */
    fun saveDay(day: LocalDate, rows: List<AppDay>, complete: Boolean, collectedAt: Long): Boolean {
        val db = writableDatabase
        val key = day.toString()
        val newTotal = rows.sumOf { it.foregroundMs }
        db.beginTransaction()
        try {
            val oldTotal = db.rawQuery("SELECT total_ms FROM collected_days WHERE day = ?", arrayOf(key))
                .use { c -> if (c.moveToFirst()) c.getLong(0) else null }
            if (oldTotal != null && newTotal < oldTotal) return false

            db.delete("app_usage_daily", "day = ?", arrayOf(key))
            rows.forEach {
                db.insertOrThrow("app_usage_daily", null, ContentValues().apply {
                    put("day", key)
                    put("package", it.pkg)
                    put("app_label", it.label)
                    put("foreground_ms", it.foregroundMs)
                    put("launches", it.launches)
                })
            }
            db.insertWithOnConflict("collected_days", null, ContentValues().apply {
                put("day", key)
                put("total_ms", newTotal)
                put("complete", if (complete) 1 else 0)
                put("collected_at", collectedAt)
            }, SQLiteDatabase.CONFLICT_REPLACE)
            db.setTransactionSuccessful()
            return true
        } finally {
            db.endTransaction()
        }
    }

    fun appsForDay(day: LocalDate): List<AppDay> =
        readableDatabase.rawQuery(
            "SELECT package, app_label, foreground_ms, launches FROM app_usage_daily " +
                "WHERE day = ? ORDER BY foreground_ms DESC",
            arrayOf(day.toString()),
        ).use { c ->
            buildList {
                while (c.moveToNext()) add(AppDay(day, c.getString(0), c.getString(1), c.getLong(2), c.getInt(3)))
            }
        }

    /** Per-day totals for [from]..[to], leaving out [excluded] packages (e.g. the launcher). */
    fun dailyTotals(from: LocalDate, to: LocalDate, excluded: Set<String>): List<DayTotal> {
        val args = mutableListOf(from.toString(), to.toString())
        val notIn = if (excluded.isEmpty()) "" else
            " AND package NOT IN (" + excluded.joinToString(",") { "?" } + ")"
        args += excluded
        return readableDatabase.rawQuery(
            "SELECT day, SUM(foreground_ms), SUM(launches) FROM app_usage_daily " +
                "WHERE day BETWEEN ? AND ?$notIn GROUP BY day ORDER BY day DESC",
            args.toTypedArray(),
        ).use { c ->
            buildList {
                while (c.moveToNext()) add(DayTotal(LocalDate.parse(c.getString(0)), c.getLong(1), c.getInt(2)))
            }
        }
    }

    fun lastCollectedAt(): Long =
        readableDatabase.rawQuery("SELECT MAX(collected_at) FROM collected_days", null)
            .use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else 0L }

    companion object {
        @Volatile private var instance: LocalStore? = null

        fun get(context: Context): LocalStore =
            instance ?: synchronized(this) {
                instance ?: LocalStore(context.applicationContext).also { instance = it }
            }
    }
}

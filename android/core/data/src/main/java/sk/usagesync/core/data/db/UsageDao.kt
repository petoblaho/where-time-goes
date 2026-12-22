package sk.usagesync.core.data.db

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Transaction
import androidx.room3.Upsert
import java.time.LocalDate
import java.time.ZoneOffset

/** One app's use on one day, joined with its label and system flag. */
data class AppDayRow(
    val day: String,
    val pkg: String,
    val label: String,
    val foregroundMs: Long,
    val launches: Int,
    val isSystem: Boolean,
    val pipMs: Long = 0L,
)

/**
 * What the collector knows about an app. [isSystem] is null when the app is no longer
 * installed: then a new row is added with what is known, but a stored row is left alone.
 */
data class AppUpdate(val pkg: String, val label: String, val isSystem: Boolean?)

/** One app's totals over a range of days. */
data class AppTotalRow(
    val pkg: String,
    val label: String,
    val isSystem: Boolean,
    val foregroundMs: Long,
    val launches: Int,
    val pipMs: Long = 0L,
)

/** Summary of the stored history. */
data class StatsRow(val oldestDay: String?, val storedDays: Int, val lastCollectedAt: Long?)

/** A collected day, and whether it is final. */
data class CollectedDayRow(val day: String, val complete: Boolean)

/** Totals for one day. */
data class DayTotalRow(
    val day: String,
    val foregroundMs: Long,
    val launches: Int,
)

/** Foreground time of all apps in one clock hour. */
/** One day's time of one app in one clock hour. */
data class DayHourRow(val day: String, val foregroundMs: Long)

data class HourTotalRow(val hour: Int, val foregroundMs: Long)

/** Android keeps events for at least a week: a day collected before this can't have been cut. */
private fun certainBefore(day: String): Long =
    LocalDate.parse(day).plusDays(6).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

@Dao
abstract class UsageDao {

    /** Complete days calculated by [calcVersion] or newer: nothing left to collect. */
    @Query("SELECT day FROM collected_days WHERE complete = 1 AND calc_version >= :calcVersion")
    abstract suspend fun completeDays(calcVersion: Int = CALC_VERSION): List<String>

    @Query("SELECT total_ms FROM collected_days WHERE day = :day")
    abstract suspend fun storedTotal(day: String): Long?

    @Query("SELECT COALESCE(SUM(pip_ms), 0) FROM app_usage_daily WHERE day = :day")
    protected abstract suspend fun storedPip(day: String): Long

    @Query("SELECT COUNT(*) > 0 FROM collected_days WHERE day = :day AND complete = 1 AND calc_version >= :version")
    protected abstract suspend fun isFinal(day: String, version: Int): Boolean

    /** Whether the stored day's times were calculated by [version] or newer, complete or not. */
    @Query("SELECT COUNT(*) > 0 FROM collected_days WHERE day = :day AND calc_version >= :version")
    protected abstract suspend fun hasTimesSince(day: String, version: Int): Boolean

    /**
     * Whether a day stored as complete really was whole: it was checked for that, or it was
     * collected before [certainBefore], when Android can't have dropped any of it yet.
     */
    @Query(
        """SELECT COUNT(*) > 0 FROM collected_days
           WHERE day = :day AND complete = 1 AND (calc_version >= :checked OR collected_at < :certainBefore)"""
    )
    protected abstract suspend fun wasWhole(day: String, certainBefore: Long, checked: Int = CUT_DAYS_VERSION): Boolean

    /**
     * Removes days without use from before the first day with use, if stored by a version that
     * also did so for days Android had no events left for: they are not evidence of no use.
     */
    @Query(
        """DELETE FROM collected_days
           WHERE total_ms = 0 AND calc_version < :checked AND day < (SELECT MIN(day) FROM app_usage_daily)"""
    )
    abstract suspend fun deleteLeadingEmptyDays(checked: Int = CUT_DAYS_VERSION)

    /** One query, so a collection writing meanwhile can't make the numbers disagree. */
    @Query(
        """SELECT MIN(day) AS oldestDay, COUNT(*) AS storedDays, MAX(collected_at) AS lastCollectedAt
           FROM collected_days"""
    )
    abstract suspend fun stats(): StatsRow

    @Query("SELECT MAX(collected_at) FROM collected_days")
    abstract suspend fun lastCollectedAt(): Long?

    @Query(
        """SELECT u.day AS day, u.package AS pkg, COALESCE(a.label, u.package) AS label,
                  u.foreground_ms AS foregroundMs, u.launches AS launches,
                  COALESCE(a.is_system, 0) AS isSystem, u.pip_ms AS pipMs
           FROM app_usage_daily u LEFT JOIN apps a ON a.package = u.package
           WHERE u.day = :day
           ORDER BY u.foreground_ms + u.pip_ms DESC"""
    )
    abstract suspend fun appsForDay(day: String): List<AppDayRow>

    @Query(
        """SELECT u.day AS day, u.package AS pkg, COALESCE(a.label, u.package) AS label,
                  u.foreground_ms AS foregroundMs, u.launches AS launches,
                  COALESCE(a.is_system, 0) AS isSystem, u.pip_ms AS pipMs
           FROM app_usage_daily u LEFT JOIN apps a ON a.package = u.package
           WHERE u.day BETWEEN :from AND :to
           ORDER BY u.day, u.package"""
    )
    abstract suspend fun appDaysBetween(from: String, to: String): List<AppDayRow>

    @Query("SELECT day, complete FROM collected_days WHERE day BETWEEN :from AND :to ORDER BY day")
    abstract suspend fun collectedDaysBetween(from: String, to: String): List<CollectedDayRow>

    @Query(
        """SELECT u.package AS pkg, COALESCE(a.label, u.package) AS label,
                  COALESCE(a.is_system, 0) AS isSystem,
                  SUM(u.foreground_ms) AS foregroundMs, SUM(u.launches) AS launches,
                  SUM(u.pip_ms) AS pipMs
           FROM app_usage_daily u LEFT JOIN apps a ON a.package = u.package
           WHERE u.day BETWEEN :from AND :to
           GROUP BY u.package
           ORDER BY SUM(u.foreground_ms + u.pip_ms) DESC, u.package"""
    )
    abstract suspend fun appTotals(from: String, to: String): List<AppTotalRow>

    @Query(
        """SELECT day, SUM(foreground_ms) AS foregroundMs, SUM(launches) AS launches
           FROM app_usage_daily
           WHERE day BETWEEN :from AND :to AND package NOT IN (:excluded)
           GROUP BY day ORDER BY day DESC"""
    )
    abstract suspend fun dailyTotals(from: String, to: String, excluded: List<String>): List<DayTotalRow>

    /** The day's foreground time per hour, hours with use only; see `app_usage_hourly`. */
    @Query(
        """SELECT h.hour AS hour, SUM(h.foreground_ms) AS foregroundMs
           FROM app_usage_hourly h LEFT JOIN apps a ON a.package = h.package
           WHERE h.day = :day AND (:includeSystem OR COALESCE(a.is_system, 0) = 0)
           GROUP BY h.hour ORDER BY h.hour"""
    )
    abstract suspend fun hourTotals(day: String, includeSystem: Boolean): List<HourTotalRow>

    /**
     * One app's time in one clock hour on each day from [from] to [to] that has any time per
     * hour stored; 0 on such a day without the app in that hour.
     */
    @Query(
        """SELECT day, SUM(CASE WHEN package = :pkg AND hour = :hour THEN foreground_ms ELSE 0 END) AS foregroundMs
           FROM app_usage_hourly WHERE day BETWEEN :from AND :to GROUP BY day ORDER BY day"""
    )
    abstract suspend fun appHourByDay(pkg: String, hour: Int, from: String, to: String): List<DayHourRow>

    @Query("SELECT * FROM app_usage_hourly WHERE day = :day ORDER BY package, hour")
    abstract suspend fun hoursForDay(day: String): List<AppUsageHourlyEntity>

    @Query("DELETE FROM app_usage_daily WHERE day = :day")
    protected abstract suspend fun deleteDay(day: String)

    @Query("DELETE FROM app_usage_hourly WHERE day = :day")
    protected abstract suspend fun deleteHours(day: String)

    @Upsert
    protected abstract suspend fun upsertHabits(habits: DayHabitsEntity)

    @Query("SELECT COUNT(*) > 0 FROM day_habits WHERE day = :day")
    protected abstract suspend fun hasHabits(day: String): Boolean

    @Query("SELECT * FROM day_sessions WHERE day BETWEEN :from AND :to ORDER BY day, n, ms DESC")
    abstract suspend fun sessionsBetween(from: String, to: String): List<DaySessionEntity>

    @Query("DELETE FROM day_sessions WHERE day = :day")
    protected abstract suspend fun deleteSessions(day: String)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    protected abstract suspend fun insertSessions(rows: List<DaySessionEntity>)

    /** A day's habits and its long sessions are one record: both are replaced together. */
    private suspend fun saveHabits(habits: DayHabitsEntity, sessions: List<DaySessionEntity>) {
        upsertHabits(habits)
        deleteSessions(habits.day)
        insertSessions(sessions)
    }

    @Query("SELECT * FROM day_habits WHERE day BETWEEN :from AND :to ORDER BY day")
    abstract suspend fun habitsBetween(from: String, to: String): List<DayHabitsEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    protected abstract suspend fun insertHours(rows: List<AppUsageHourlyEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    protected abstract suspend fun insertUsage(rows: List<AppUsageDailyEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract suspend fun insertAppsIfMissing(apps: List<AppEntity>)

    @Query("UPDATE apps SET label = :label, is_system = :isSystem WHERE package = :pkg")
    protected abstract suspend fun updateApp(pkg: String, label: String, isSystem: Boolean)

    /**
     * Adds new apps and refreshes label and `is_system` of known ones, but only from apps that
     * are still installed, so an uninstalled app keeps what was stored while it was installed.
     */
    private suspend fun saveApps(apps: List<AppUpdate>) {
        insertAppsIfMissing(apps.map { AppEntity(it.pkg, it.label, it.isSystem ?: false) })
        apps.forEach { if (it.isSystem != null) updateApp(it.pkg, it.label, it.isSystem) }
    }

    @Query("SELECT COUNT(*) FROM collected_days WHERE day < :day")
    abstract suspend fun daysBefore(day: String): Int

    @Query("DELETE FROM app_usage_daily WHERE day < :day")
    protected abstract suspend fun deleteUsageBefore(day: String)

    @Query("DELETE FROM app_usage_hourly WHERE day < :day")
    protected abstract suspend fun deleteHoursBefore(day: String)

    @Query("DELETE FROM collected_days WHERE day < :day")
    protected abstract suspend fun deleteCollectedBefore(day: String)

    @Query("DELETE FROM day_habits WHERE day < :day")
    protected abstract suspend fun deleteHabitsBefore(day: String)

    @Query("DELETE FROM day_sessions WHERE day < :day")
    protected abstract suspend fun deleteSessionsBefore(day: String)

    @Query("DELETE FROM apps WHERE package NOT IN (SELECT package FROM app_usage_daily)")
    protected abstract suspend fun deleteUnusedApps()

    /** Deletes every trace of the days before [day], including apps used only then. */
    @Transaction
    open suspend fun deleteBefore(day: String) {
        deleteUsageBefore(day)
        deleteHoursBefore(day)
        deleteHabitsBefore(day)
        deleteSessionsBefore(day)
        deleteCollectedBefore(day)
        deleteUnusedApps()
    }

    @Query("DELETE FROM app_usage_hourly")
    protected abstract suspend fun deleteHourRows()

    @Query("UPDATE day_habits SET first_use_at = NULL, last_use_at = NULL, late_night_ms = NULL")
    protected abstract suspend fun deleteHabitTimes()

    /** Deletes every time of day: the hours, and the habits that tell one. */
    @Transaction
    open suspend fun deleteAllHours() {
        deleteHourRows()
        deleteHabitTimes()
    }

    @Upsert
    protected abstract suspend fun upsertCollectedDay(day: CollectedDayEntity)

    /**
     * Replaces one day's rows, with their split into [hours], unless the new collection has less total time than what is
     * stored. More time is the only expected change (the day grows, or a partial day gets
     * completed); less means Android already dropped some of that day's events, and the
     * stored day is the better record. The exception is a day whose times an older version
     * calculated ([TIMES_VERSION]): a [complete] collection that [lookedBack], so that Android
     * still had the hours before the day's midnight which an app open at 00:00 is counted
     * from, lost no events, and it replaces the stored day whichever way the times differ. A finished day whose times are already right is only
     * written with the same times, to add detail: other times mean its midnights moved, because
     * the phone is in another time zone now, and the same use would end up on two days. Returns true if the day was written.
     * [habits] are written with the day: a collection that loses to the stored day may have lost
     * events, so its habits could be short too. The one exception is a day from an older
     * calculation that has no habits yet, and a [complete] collection with no less foreground time,
     * which lost none: its habits are saved although the stored times are kept. Null keeps the
     * stored ones.
     */
    @Transaction
    open suspend fun saveDay(
        day: String,
        rows: List<AppUsageDailyEntity>,
        apps: List<AppUpdate>,
        complete: Boolean,
        collectedAt: Long,
        hours: List<AppUsageHourlyEntity> = emptyList(),
        habits: DayHabitsEntity? = null,
        sessions: List<DaySessionEntity> = emptyList(),
        lookedBack: Boolean = false,
    ): Boolean {
        require(rows.all { it.day == day && it.foregroundMs >= 0 && it.pipMs >= 0 && it.launches >= 0 }) {
            "Invalid usage rows for $day"
        }
        require(hours.all { it.day == day && it.hour in 0..23 && it.foregroundMs >= 0 && it.pipMs >= 0 }) {
            "Invalid hourly rows for $day"
        }
        require(habits == null || habits.day == day) { "Habits for ${habits?.day} saved with $day" }
        require(sessions.all { it.day == day && it.n >= 0 && it.ms >= 0 }) { "Invalid sessions for $day" }
        require(habits != null || sessions.isEmpty()) { "Sessions for $day saved without its habits" }
        // App info is current even when the day itself is kept.
        saveApps(apps)
        val newTotal = rows.sumOf { it.foregroundMs }
        val oldTotal = storedTotal(day)
        if (oldTotal != null) {
            // Picture-in-picture can turn into foreground time, so it is compared with it.
            val newPip = rows.sumOf { it.pipMs }
            val oldPip = storedPip(day)
            // Less time normally means lost events. Not when an older version calculated the
            // stored times and this collection is whole: then nothing is lost, the times are
            // counted differently, and the recount is the better record in either direction.
            val recount = complete && lookedBack && !hasTimesSince(day, TIMES_VERSION)
            val kept = !recount && (
                newTotal < oldTotal || newTotal + newPip < oldTotal + oldPip ||
                    (isFinal(day, TIMES_VERSION) && (newTotal != oldTotal || newPip != oldPip))
                )
            if (kept) {
                // The stored times stay, but a day stored before habits were counted has none, and
                // would never get any. A whole collection of a finished day has every event habits
                // are counted from, so it may fill them in; it never replaces stored ones. Only
                // where the times differ because an older version calculated them, not because
                // events are gone or the midnights moved: the day is from an older calculation and
                // no foreground time is missing.
                val olderCalculation = !isFinal(day, CALC_VERSION) && newTotal >= oldTotal
                if (complete && habits != null && olderCalculation && !hasHabits(day)) saveHabits(habits, sessions)
                return false
            }
        }

        // Android may have dropped the start of the day since it was collected as a whole.
        val staysComplete = complete || wasWhole(day, certainBefore(day))
        deleteDay(day)
        insertUsage(rows)
        deleteHours(day)
        insertHours(hours)
        // A day stored whole and collected now from a cut log has the same times at best, but its
        // unlocks from the cut part are gone: the stored habits are the better record.
        val cutSinceStored = !complete && staysComplete
        if (habits != null && (!cutSinceStored || !hasHabits(day))) saveHabits(habits, sessions)
        upsertCollectedDay(CollectedDayEntity(day, newTotal, staysComplete, collectedAt))
        return true
    }
}

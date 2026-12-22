package sk.usagesync.core.data.db

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.PrimaryKey

/**
 * Table layout mirrors the server's mode 3 tables in docs/architecture.md, without
 * `user_id` and `device_id`, so both sides answer the same tool contract.
 * Days are local-time `YYYY-MM-DD` strings.
 */

/** Label and system flag per package. */
@Entity(tableName = "apps")
data class AppEntity(
    @PrimaryKey @ColumnInfo(name = "package") val pkg: String,
    val label: String,
    @ColumnInfo(name = "is_system") val isSystem: Boolean,
)

/**
 * Version of the usage calculation. Raise it when the numbers change: days stored by an older
 * version are then collected again while Android still has their events.
 * 2: picture-in-picture time. 3: time per hour.
 * 4: days Android has dropped, or dropped the start of, are told apart from whole ones.
 * 5: habits per day (`day_habits`).
 * 6: picture-in-picture over the home screen counts in the day's total, and a window that comes
 * back with the screen counts too, as in Digital Wellbeing.
 * 7: the long sessions of a day, with the apps in them (`day_sessions`).
 */
const val CALC_VERSION = 7

/** The last [CALC_VERSION] that changed a day's times; later ones only added detail to them. */
const val TIMES_VERSION = 6

/** Since this [CALC_VERSION], `complete` and zero days can be trusted; see [UsageDao.saveDay]. */
const val CUT_DAYS_VERSION = 4

/**
 * One row per collected day, including days with no use, so "no use" (0) and "no data"
 * (no row) can be told apart. `complete` is true once the day was collected after it ended,
 * from events that covered all of it.
 * `calc_version` is the [CALC_VERSION] that produced the day's rows.
 */
@Entity(tableName = "collected_days")
data class CollectedDayEntity(
    @PrimaryKey val day: String,
    @ColumnInfo(name = "total_ms") val totalMs: Long,
    val complete: Boolean,
    @ColumnInfo(name = "collected_at") val collectedAt: Long,
    @ColumnInfo(name = "calc_version", defaultValue = "1") val calcVersion: Int = CALC_VERSION,
)

/**
 * Foreground time and launches per app per day; rows only for apps with use. `pip_ms` is time
 * the app was only visible (picture-in-picture) while another counted app was in front; day
 * totals leave it out. Visible time with no other counted app in front, such as over the home
 * screen, is in `foreground_ms`, so the day's total counts it once.
 */
@Entity(tableName = "app_usage_daily", primaryKeys = ["day", "package"])
data class AppUsageDailyEntity(
    val day: String,
    @ColumnInfo(name = "package") val pkg: String,
    @ColumnInfo(name = "foreground_ms") val foregroundMs: Long,
    val launches: Int,
    @ColumnInfo(name = "pip_ms", defaultValue = "0") val pipMs: Long = 0L,
)

/**
 * A day's `app_usage_daily` times split by local clock hour (0 to 23); rows only for hours with
 * use. Days collected before this table existed have none, unless Android still had their
 * events. Stays on the phone: not part of the server's tables.
 */
@Entity(tableName = "app_usage_hourly", primaryKeys = ["day", "package", "hour"])
data class AppUsageHourlyEntity(
    val day: String,
    @ColumnInfo(name = "package") val pkg: String,
    val hour: Int,
    @ColumnInfo(name = "foreground_ms") val foregroundMs: Long,
    @ColumnInfo(name = "pip_ms") val pipMs: Long,
)

/**
 * A day's habits (see `DayHabits`): one row per collected day it was counted for. Days collected
 * before this table existed have none, unless Android still had their events. Times are epoch
 * ms; the time-of-day columns are null while the history settings keep no hours. Stays on the
 * phone: not part of the server's tables. The optional summary file has the last days' numbers.
 */
@Entity(tableName = "day_habits")
data class DayHabitsEntity(
    @PrimaryKey val day: String,
    val pickups: Int,
    @ColumnInfo(name = "quick_checks") val quickChecks: Int,
    @ColumnInfo(name = "longest_session_ms") val longestSessionMs: Long,
    @ColumnInfo(name = "first_use_at") val firstUseAt: Long?,
    @ColumnInfo(name = "last_use_at") val lastUseAt: Long?,
    @ColumnInfo(name = "late_night_ms") val lateNightMs: Long?,
    /** Whether the day's long sessions were counted with these habits; false for older rows, whose `day_sessions` are unknown, not none. */
    @ColumnInfo(name = "sessions_counted", defaultValue = "0") val sessionsCounted: Boolean = false,
)

/**
 * The apps of a day's long sessions (see `LongSession`): `n` numbers the day's sessions, longest
 * first, and `ms` is the time the app was in front during that one. Written and deleted with
 * the day's habits. No time of day. Stays on the phone: not part of the server's tables.
 */
@Entity(tableName = "day_sessions", primaryKeys = ["day", "n", "package"])
data class DaySessionEntity(
    val day: String,
    val n: Int,
    @ColumnInfo(name = "package") val pkg: String,
    val ms: Long,
)

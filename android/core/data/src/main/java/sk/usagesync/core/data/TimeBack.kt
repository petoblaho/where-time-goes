package sk.usagesync.core.data

import android.content.Context

/**
 * What choosing "Not now" on a pause has kept so far: the time those opens would usually have
 * taken, and how many there were. An estimate from the person's own usual use, not a measurement.
 */
data class TimeBack(val keptMs: Long = 0, val pauses: Int = 0)

/**
 * Keeps [TimeBack] in plain preferences. It only ever grows: there is no streak to break and
 * nothing to lose by opening an app anyway.
 */
class TimeBackPreferences(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("time_back", Context.MODE_PRIVATE)

    fun total(): TimeBack = TimeBack(prefs.getLong(KEPT_MS, 0).coerceAtLeast(0), prefs.getInt(PAUSES, 0).coerceAtLeast(0))

    /** Counts one "Not now" that kept [ms] (nothing when the app has no usual time yet). Throws if it can't be written. */
    @Synchronized
    fun add(ms: Long): TimeBack {
        val before = total()
        val after = TimeBack(before.keptMs + ms.coerceAtLeast(0), before.pauses + 1)
        check(prefs.edit().putLong(KEPT_MS, after.keptMs).putInt(PAUSES, after.pauses).commit()) { "Couldn't save the time kept" }
        return after
    }

    private companion object {
        const val KEPT_MS = "kept_ms"
        const val PAUSES = "pauses"
    }
}

package sk.usagesync.core.data

import android.content.Context
import java.time.LocalDate

/** What history to keep on this phone. [keepDays] is null to keep it for good. */
data class HistorySettings(val keepDays: Int? = null, val keepHours: Boolean = true) {
    init {
        // Shorter than the collector's look-back, and deleted days would be collected again.
        require(keepDays == null || keepDays >= MIN_KEEP_DAYS) { "keepDays is $keepDays" }
    }

    /** The oldest day to keep, counting [today] as the first; null to keep everything. */
    fun oldestKept(today: LocalDate): LocalDate? = keepDays?.let { today.minusDays(it - 1L) }

    companion object {
        const val MIN_KEEP_DAYS = 30

        /** How many days before today the collector looks for days that are missing or incomplete. */
        const val COLLECT_BACK_DAYS = 9L

        /** The newest days that can't be deleted by hand, today included; see [latestCutoff]. */
        const val ALWAYS_KEPT_DAYS = COLLECT_BACK_DAYS + 2

        /**
         * The last day to delete up to (it stays): the collector would bring back later ones. One
         * day more than it looks back, since the local date can step back (a flight west).
         */
        fun latestCutoff(today: LocalDate): LocalDate = today.minusDays(ALWAYS_KEPT_DAYS - 1)
    }
}

/** Keeps [HistorySettings] in plain preferences: they say nothing about the user's usage. */
class HistoryPreferences(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("history", Context.MODE_PRIVATE)

    fun load(): HistorySettings = HistorySettings(
        // An unreadable value falls back to keeping everything, never to deleting.
        keepDays = prefs.getInt(KEEP_DAYS, 0).takeIf { it >= HistorySettings.MIN_KEEP_DAYS },
        keepHours = prefs.getBoolean(KEEP_HOURS, true),
    )

    /** Returns only once written to disk; throws if that fails. */
    fun save(settings: HistorySettings) {
        val old = load()
        if (!put(settings).commit()) {
            put(old).apply() // commit() had already changed the values in memory
            error("Couldn't save the history settings")
        }
    }

    private fun put(settings: HistorySettings) = prefs.edit()
        .putInt(KEEP_DAYS, settings.keepDays ?: 0)
        .putBoolean(KEEP_HOURS, settings.keepHours)

    /** The day the user changed the settings on, from which [pruneDay] goes on. */
    fun startPruning(today: LocalDate) = prefs.edit().putLong(PRUNE_DAY, today.toEpochDay()).apply()

    /**
     * The day to count back from when deleting unattended: [today], but at most one day later
     * than on the previous call. If the phone's clock jumps ahead, history goes one day at a
     * time instead of all at once, and stops when the clock is right again.
     */
    fun pruneDay(today: LocalDate): LocalDate {
        val next = minOf(today.toEpochDay(), prefs.getLong(PRUNE_DAY, today.toEpochDay() - 1) + 1)
        prefs.edit().putLong(PRUNE_DAY, next).apply()
        return LocalDate.ofEpochDay(next)
    }

    private companion object {
        const val KEEP_DAYS = "keep_days"
        const val KEEP_HOURS = "keep_hours"
        const val PRUNE_DAY = "prune_day"
    }
}

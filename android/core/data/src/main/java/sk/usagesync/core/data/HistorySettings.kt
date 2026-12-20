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
        val saved = prefs.edit()
            .putInt(KEEP_DAYS, settings.keepDays ?: 0)
            .putBoolean(KEEP_HOURS, settings.keepHours)
            .commit()
        check(saved) { "Couldn't save the history settings" }
    }

    private companion object {
        const val KEEP_DAYS = "keep_days"
        const val KEEP_HOURS = "keep_hours"
    }
}

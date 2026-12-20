package sk.usagesync.pause

import sk.usagesync.core.data.PauseMode
import sk.usagesync.core.data.PauseRule

/**
 * Follows which app is in front, from the resume events of the usage log, and tells an open
 * from a return. This app's own screens don't count: the pause card comes up over the app it
 * is about, and closing the card is not a second open of that app.
 */
internal class FrontApp(private val own: String) {

    /** The app in front, or null before the first event. */
    var pkg: String? = null
        private set

    /** True when [resumed] is another app than the one in front: it was just opened. */
    fun resumed(resumed: String): Boolean {
        if (resumed == own || resumed == pkg) return false
        pkg = resumed
        return true
    }
}

/**
 * When an app opened at [openedAt] with [usedTodayMs] behind it reaches its daily limit, so
 * the card can come up at that moment and not only at the next open. Null for a rule without
 * a limit, or when the limit is already reached (the open itself is paused then).
 */
internal fun limitDueAt(rule: PauseRule, usedTodayMs: Long, openedAt: Long): Long? {
    if (rule.mode != PauseMode.AFTER_LIMIT) return null
    val left = rule.limitMinutes * 60_000L - usedTodayMs
    return if (left > 0) openedAt + left else null
}

package sk.usagesync.pause

import android.content.Intent
import android.content.pm.PackageManager
import sk.usagesync.core.data.PauseMode
import sk.usagesync.core.data.PauseRule

/**
 * Follows which app is in front, from the resume events of the usage log, and tells an open
 * from a return. Coming back within [RETURN_MS] to the app that was in front just before,
 * from a share sheet, a permission question or a call, is a return and gets no second card;
 * by way of the home screen ([home], its package) it is an open.
 */
internal class FrontApp(private val home: String?) {

    /** The app in front, or null before the first event. */
    var pkg: String? = null
        private set

    private var before: String? = null
    private var beforeLeftAt = 0L

    /** Takes in that [resumed] came to the front at [at]; true when that is an open of it. */
    fun resumed(resumed: String, at: Long): Boolean {
        val current = pkg
        if (resumed == current) return false
        val returns = resumed == before && current != home && at - beforeLeftAt <= RETURN_MS
        before = current
        beforeLeftAt = at
        pkg = resumed
        return !returns
    }

    companion object {
        const val RETURN_MS = 30_000L
    }
}

/**
 * When an app in front since [from] with [usedTodayMs] behind it reaches its daily limit, so
 * the card can come up at that moment and not only at the next open. Null for a rule without
 * a limit, or when the limit is already reached.
 */
internal fun limitDueAt(rule: PauseRule, usedTodayMs: Long, from: Long): Long? {
    if (rule.mode != PauseMode.AFTER_LIMIT) return null
    val left = rule.limitMinutes * 60_000L - usedTodayMs
    return if (left > 0) from + left else null
}

/**
 * Whether a pause makes sense for [pkg]: an installed app with a launcher icon, and neither the
 * home screen, which "Not now" goes to, nor [own], this app.
 */
internal fun canPause(pm: PackageManager, pkg: String, own: String): Boolean {
    val home = pm.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
    return pkg != own && pkg != home && pm.getLaunchIntentForPackage(pkg) != null
}

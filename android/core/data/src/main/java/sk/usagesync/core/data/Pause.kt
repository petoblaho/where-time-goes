package sk.usagesync.core.data

import android.content.Context
import java.time.LocalDate

/** When opening an app gets a pause. */
enum class PauseMode {
    EVERY_TIME,

    /** Once the app was used for [PauseRule.limitMinutes] today: the app timer. */
    AFTER_LIMIT,
}

/**
 * The person's choice for one app: when the card comes, and how long it waits before its
 * buttons. An app without a rule is never paused. [waitSeconds] is one of
 * [PausePreferences.WAIT_CHOICES], 0 for no wait; with [waitGrows] it is only where the wait
 * starts, see [waitAt].
 */
data class PauseRule(
    val pkg: String,
    val mode: PauseMode = PauseMode.EVERY_TIME,
    val limitMinutes: Int = DEFAULT_LIMIT_MINUTES,
    val waitSeconds: Int = PausePreferences.DEFAULT_WAIT_SECONDS,
    val waitGrows: Boolean = true,
) {
    init {
        require(limitMinutes in 1..MAX_LIMIT_MINUTES) { "limitMinutes is $limitMinutes" }
        require(waitSeconds in PausePreferences.WAIT_CHOICES) { "Not a wait to choose: $waitSeconds" }
        require(!waitGrows || canGrow(waitSeconds)) { "A wait of $waitSeconds s can't grow" }
    }

    companion object {
        const val DEFAULT_LIMIT_MINUTES = 30
        const val MAX_LIMIT_MINUTES = 24 * 60

        /** No wait has nothing to grow, and the longest one is already there. */
        fun canGrow(waitSeconds: Int): Boolean = waitSeconds > 0 && waitSeconds < WAIT_STEPS.last()
    }
}

/** Why an open is paused; the card says it in words, so a pause never comes unexplained. */
enum class PauseReason { EVERY_TIME, OVER_LIMIT }

/**
 * What the stored history says about one app: opens on a usual day, and how long one open
 * usually lasts. Each is null without history to tell it from.
 */
data class PauseUsual(val opensPerDay: Double?, val openMs: Double?)

/** One app at the moment it is opened. [opensToday] counts this open; [usedTodayMs] is the time before it. */
data class PauseMoment(val opensToday: Int, val usedTodayMs: Long, val usual: PauseUsual)

/** Whether this open gets a pause, and why. */
fun PauseRule.reasonAt(moment: PauseMoment): PauseReason? = when (mode) {
    PauseMode.EVERY_TIME -> PauseReason.EVERY_TIME
    PauseMode.AFTER_LIMIT -> PauseReason.OVER_LIMIT.takeIf { moment.usedTodayMs >= limitMinutes * 60_000L }
}

/**
 * The reason every open is paused whatever the app's numbers are, or null when only they can
 * tell. Where this isn't null, the card can be shown at once and its sentence filled in after.
 */
val PauseRule.certainReason: PauseReason? get() = PauseReason.EVERY_TIME.takeIf { mode == PauseMode.EVERY_TIME }

/**
 * Seconds the card waits at this open. A growing wait follows what the pause itself goes by:
 * the day's opens when every open is paused, the time past the limit after a daily limit.
 */
fun PauseRule.waitAt(moment: PauseMoment): Int = when {
    !waitGrows -> waitSeconds
    mode == PauseMode.AFTER_LIMIT -> grownWaitOverLimit(waitSeconds, moment.usedTodayMs, limitMinutes)
    else -> grownWait(waitSeconds, moment.opensToday, moment.usual.opensPerDay)
}

/**
 * Seconds the card waits before its buttons at this open, for a wait that grows with the
 * day's opens: [base] up to the app's usual number of opens, then one of [WAIT_STEPS] longer
 * for every further half of a usual day ([WAIT_STEP_OPENS] opens at least), and never above
 * the last step. [base] itself with no wait chosen, and without a usual day to go by (also
 * an app opened on fewer than half the days: every open of it would be "more"). Counted from
 * today's opens alone, so every day starts at [base] again.
 */
fun grownWait(base: Int, opensToday: Int, usualOpens: Double?): Int {
    if (base <= 0) return base
    val usual = Math.floor(usualOpens ?: return base).toInt()
    if (usual < 1 || opensToday <= usual) return base
    val perStep = maxOf(WAIT_STEP_OPENS, (usual + 1) / 2)
    return stepUp(base, (opensToday - usual + perStep - 1) / perStep)
}

/**
 * [grownWait] for a daily limit: [base] at the limit, then one of [WAIT_STEPS] longer for every
 * further third of it, so the longest wait comes at twice the limit at the latest.
 */
fun grownWaitOverLimit(base: Int, usedMs: Long, limitMinutes: Int): Int {
    val limitMs = limitMinutes * 60_000L
    if (base <= 0 || usedMs <= limitMs) return base
    return stepUp(base, ((usedMs - limitMs) * (WAIT_STEPS.size - 1) / limitMs).coerceAtMost(WAIT_STEPS.size.toLong()).toInt())
}

/** The wait [steps] steps after [base] in [WAIT_STEPS], never past the last. */
private fun stepUp(base: Int, steps: Int): Int {
    val start = WAIT_STEPS.indexOfFirst { it >= base }.takeIf { it >= 0 } ?: return base
    return WAIT_STEPS[minOf(start + steps, WAIT_STEPS.lastIndex)]
}

/** The waits a growing wait goes through, in seconds. */
val WAIT_STEPS = listOf(3, 5, 8, 10)

/** Past the usual number of opens, the wait grows a step at most every this many opens. */
const val WAIT_STEP_OPENS = 2

/**
 * The class of the screen that shows the pause card (in `:app`). The collector leaves its
 * events out, so a card doesn't count as use of this app or as a second open of the app under it.
 */
const val PAUSE_CARD_CLASS = "sk.usagesync.pause.PauseActivity"

/** With fewer whole days than this there is no usual day yet: one odd day would decide. */
const val MIN_USUAL_DAYS = 3

/** How many whole days before today the usual values are taken from. */
const val PAUSE_USUAL_DAYS = 14

/**
 * [PauseUsual] for [pkg], from the whole days among the [PAUSE_USUAL_DAYS] before [today]; days
 * cut short and today don't count. Opens a day is the middle value, so one extreme day doesn't
 * move it; a whole day without the app is a day with no opens. It is null with fewer than
 * [MIN_USUAL_DAYS] days to go by, and for an app that wasn't opened at all: every open would be
 * "more".
 */
suspend fun UsageStore.pauseUsual(pkg: String, today: LocalDate): PauseUsual {
    val from = today.minusDays(PAUSE_USUAL_DAYS.toLong())
    val to = today.minusDays(1)
    val whole = collectedDays(from, to).filterValues { it }.keys
    val rows = appDays(from, to).filter { it.pkg == pkg && it.day in whole }
    val opens = rows.sumOf { it.launches }
    val perDay = whole.map { day -> rows.filter { it.day == day }.sumOf { it.launches } }.sorted()
    return PauseUsual(
        opensPerDay = if (whole.size < MIN_USUAL_DAYS || opens == 0) null else median(perDay),
        openMs = if (opens == 0) null else rows.sumOf { it.foregroundMs }.toDouble() / opens,
    )
}

private fun median(sorted: List<Int>): Double {
    val mid = sorted.size / 2
    return if (sorted.size % 2 == 1) sorted[mid].toDouble() else (sorted[mid - 1] + sorted[mid]) / 2.0
}

/** Keeps the [PauseRule]s in plain preferences: the person's choices, with no usage numbers. */
class PausePreferences(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("pause", Context.MODE_PRIVATE)

    // The wait of all apps from before each had its own: only read, for rules saved back then.
    private val card = context.applicationContext.getSharedPreferences("pause_card", Context.MODE_PRIVATE)
    private val started = context.applicationContext.getSharedPreferences("pause_since", Context.MODE_PRIVATE)

    /** Every app with a rule, by package. A rule that can't be read counts as none. */
    fun rules(): Map<String, PauseRule> = buildMap {
        prefs.all.forEach { (pkg, value) -> parse(pkg, value as? String)?.let { put(pkg, it) } }
    }

    /**
     * Saves [rule] in place of the app's old one, and for a newly paused app remembers [today]
     * as the day its pause began. Throws if it can't be written.
     */
    fun save(rule: PauseRule, today: LocalDate = LocalDate.now()) {
        check(prefs.edit().putString(rule.pkg, format(rule)).commit()) { "Couldn't save the pause" }
        // Best effort: a missing day only means there is no before and after to compare later.
        if (!started.contains(rule.pkg)) started.edit().putLong(rule.pkg, today.toEpochDay()).apply()
    }

    /** The app is no longer paused. Throws if it can't be written. */
    fun remove(pkg: String) {
        check(prefs.edit().remove(pkg).commit()) { "Couldn't save the pause" }
        started.edit().remove(pkg).apply()
    }

    /** For every paused app, the day its pause was switched on; changing when the card comes keeps it. */
    fun since(): Map<String, LocalDate> = buildMap {
        val paused = rules().keys
        started.all.forEach { (pkg, day) -> if (pkg in paused && day is Long) put(pkg, LocalDate.ofEpochDay(day)) }
    }

    private fun format(rule: PauseRule) =
        "${rule.mode.name}:${rule.limitMinutes}:${rule.waitSeconds}:${if (rule.waitGrows) GROW else FIXED}"

    /**
     * A rule as [format] writes it, or as versions with one wait for all apps did,
     * `MODE:minutes`: that one takes the wait chosen back then. Read this way every time rather
     * than rewritten once, so an update can't lose a rule halfway.
     */
    private fun parse(pkg: String, value: String?): PauseRule? {
        val parts = value?.split(':') ?: return null
        val old = parts.size == 2
        val whenItMatters = old && parts[0] == OLD_WHEN_IT_MATTERS
        val mode = if (whenItMatters) PauseMode.EVERY_TIME else PauseMode.entries.find { it.name == parts[0] } ?: return null
        val minutes = parts.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1..PauseRule.MAX_LIMIT_MINUTES } ?: return null
        if (old) {
            val wait = oldWait()
            return when {
                // It chose its moments by itself; now the wait does, so it has to be one that grows.
                whenItMatters -> PauseRule(pkg, mode, minutes, wait.takeIf(PauseRule::canGrow) ?: DEFAULT_WAIT_SECONDS, waitGrows = true)
                else -> PauseRule(pkg, mode, minutes, wait, card.getBoolean(OLD_WAIT_GROWS, false) && PauseRule.canGrow(wait))
            }
        }
        val wait = parts.getOrNull(2)?.toIntOrNull()?.takeIf { it in WAIT_CHOICES } ?: DEFAULT_WAIT_SECONDS
        return PauseRule(pkg, mode, minutes, wait, parts.getOrNull(3) == GROW && PauseRule.canGrow(wait))
    }

    private fun oldWait(): Int = card.getInt(OLD_WAIT, DEFAULT_WAIT_SECONDS).takeIf { it in WAIT_CHOICES } ?: DEFAULT_WAIT_SECONDS

    companion object {
        private const val OLD_WAIT = "wait_seconds"
        private const val OLD_WAIT_GROWS = "wait_grows"
        private const val OLD_WHEN_IT_MATTERS = "WHEN_IT_MATTERS"
        private const val GROW = "grow"
        private const val FIXED = "fixed"

        /** The waits to choose from, in seconds; 0 is none. */
        val WAIT_CHOICES = listOf(0, 3, 5, 10)

        /** Short enough not to annoy, long enough that the tap is no longer a reflex. */
        const val DEFAULT_WAIT_SECONDS = 3
    }
}

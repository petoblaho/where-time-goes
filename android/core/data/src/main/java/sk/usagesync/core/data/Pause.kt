package sk.usagesync.core.data

import android.content.Context
import java.time.LocalDate
import java.time.LocalTime

/** When opening an app gets a pause. */
enum class PauseMode {
    /** Only when the person's own history says this open tends to cost them; see [PauseReason]. */
    WHEN_IT_MATTERS,
    EVERY_TIME,

    /** Once the app was used for [PauseRule.limitMinutes] today: the app timer. */
    AFTER_LIMIT,
}

/** The person's choice for one app. An app without a rule is never paused. */
data class PauseRule(val pkg: String, val mode: PauseMode = PauseMode.WHEN_IT_MATTERS, val limitMinutes: Int = DEFAULT_LIMIT_MINUTES) {
    init {
        require(limitMinutes in 1..MAX_LIMIT_MINUTES) { "limitMinutes is $limitMinutes" }
    }

    companion object {
        const val DEFAULT_LIMIT_MINUTES = 30
        const val MAX_LIMIT_MINUTES = 24 * 60
    }
}

/** Why an open is paused; the card says it in words, so a pause never comes unexplained. */
enum class PauseReason { EVERY_TIME, OVER_LIMIT, LATE_NIGHT, HEAVY_HOUR, MORE_THAN_USUAL }

/**
 * What the stored history says about one app: opens on a usual day, how long one open usually
 * lasts, and the time it usually takes in the current clock hour. Each is null without history
 * to tell it from.
 */
data class PauseUsual(val opensPerDay: Double?, val openMs: Double?, val hourMs: Double?)

/** One app at the moment it is opened. [opensToday] counts this open; [usedTodayMs] is the time before it. */
data class PauseMoment(val time: LocalTime, val opensToday: Int, val usedTodayMs: Long, val usual: PauseUsual)

/**
 * Whether this open gets a pause, and why. [PauseMode.WHEN_IT_MATTERS] pauses late at night,
 * in an hour that usually takes [HEAVY_HOUR_MS] or more of this app, and now and then once
 * there are more opens than on a usual day. An open at any other moment passes untouched: a
 * card that shows up every time stops being seen.
 */
fun PauseRule.reasonAt(moment: PauseMoment): PauseReason? = when (mode) {
    PauseMode.EVERY_TIME -> PauseReason.EVERY_TIME
    PauseMode.AFTER_LIMIT -> PauseReason.OVER_LIMIT.takeIf { moment.usedTodayMs >= limitMinutes * 60_000L }
    PauseMode.WHEN_IT_MATTERS -> when {
        moment.time >= DayHabits.NIGHT_STARTS || moment.time < DayHabits.NIGHT_ENDS -> PauseReason.LATE_NIGHT
        (moment.usual.hourMs ?: 0.0) >= HEAVY_HOUR_MS -> PauseReason.HEAVY_HOUR
        pastUsual(moment.opensToday, moment.usual.opensPerDay) -> PauseReason.MORE_THAN_USUAL
        else -> null
    }
}

/**
 * The reason an open at [time] is paused that needs none of the app's numbers, or null when
 * only they can tell: every time, and late at night for [PauseMode.WHEN_IT_MATTERS]. Where
 * this isn't null, [reasonAt] gives the same reason whatever the numbers are, so the card can
 * be shown at once and its sentence filled in after.
 */
fun PauseRule.certainAt(time: LocalTime): PauseReason? = when (mode) {
    PauseMode.EVERY_TIME -> PauseReason.EVERY_TIME
    PauseMode.WHEN_IT_MATTERS -> PauseReason.LATE_NIGHT.takeIf { time >= DayHabits.NIGHT_STARTS || time < DayHabits.NIGHT_ENDS }
    PauseMode.AFTER_LIMIT -> null
}

/**
 * True for the first open past the usual number, and then for every [PAST_USUAL_STEP]th after
 * it: on a heavy day the card comes back now and then, not at every open.
 */
private fun pastUsual(opensToday: Int, usual: Double?): Boolean {
    val over = opensToday - Math.floor(usual ?: return false).toInt()
    return over >= 1 && (over - 1) % PAST_USUAL_STEP == 0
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
    val steps = (opensToday - usual + perStep - 1) / perStep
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

/** Past the usual number of opens, every this many opens get a pause. */
const val PAST_USUAL_STEP = 5

/** With fewer whole days than this there is no usual day yet: one odd day would decide. */
const val MIN_USUAL_DAYS = 3

/** An hour counts as heavy for an app from this much of its usual time. */
const val HEAVY_HOUR_MS = 10 * 60_000L

/** How many whole days before today the usual values are taken from. */
const val PAUSE_USUAL_DAYS = 14

/**
 * [PauseUsual] for [pkg] in the clock hour [hour], from the whole days among the
 * [PAUSE_USUAL_DAYS] before [today]; days cut short and today don't count. Opens a day is the
 * middle value, so one extreme day doesn't move it; a whole day without the app is a day with
 * no opens. It and the hour's time are null with fewer than [MIN_USUAL_DAYS] days to go by,
 * and so is opens a day for an app that wasn't opened at all: every open would be "more".
 */
suspend fun UsageStore.pauseUsual(pkg: String, hour: Int, today: LocalDate): PauseUsual {
    val from = today.minusDays(PAUSE_USUAL_DAYS.toLong())
    val to = today.minusDays(1)
    val whole = collectedDays(from, to).filterValues { it }.keys
    val rows = appDays(from, to).filter { it.pkg == pkg && it.day in whole }
    val opens = rows.sumOf { it.launches }
    val perDay = whole.map { day -> rows.filter { it.day == day }.sumOf { it.launches } }.sorted()
    val hours = appHourByDay(pkg, hour, from, to).filterKeys { it in whole }.values
    return PauseUsual(
        opensPerDay = if (whole.size < MIN_USUAL_DAYS || opens == 0) null else median(perDay),
        openMs = if (opens == 0) null else rows.sumOf { it.foregroundMs }.toDouble() / opens,
        hourMs = if (hours.size < MIN_USUAL_DAYS) null else hours.average(),
    )
}

private fun median(sorted: List<Int>): Double {
    val mid = sorted.size / 2
    return if (sorted.size % 2 == 1) sorted[mid].toDouble() else (sorted[mid - 1] + sorted[mid]) / 2.0
}

/** Keeps the [PauseRule]s in plain preferences: the person's choices, with no usage numbers. */
class PausePreferences(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("pause", Context.MODE_PRIVATE)

    // Apart from the rules, so every entry there stays a rule.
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
        check(prefs.edit().putString(rule.pkg, "${rule.mode.name}:${rule.limitMinutes}").commit()) { "Couldn't save the pause" }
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

    /**
     * Seconds the card waits before its buttons appear, one of [WAIT_CHOICES]; 0 is no wait.
     * A value that isn't a choice counts as the default.
     */
    fun waitSeconds(): Int = card.getInt(WAIT, DEFAULT_WAIT_SECONDS).takeIf { it in WAIT_CHOICES } ?: DEFAULT_WAIT_SECONDS

    /** Throws if it can't be written, or [seconds] isn't one of [WAIT_CHOICES]. */
    fun saveWait(seconds: Int) {
        require(seconds in WAIT_CHOICES) { "Not a wait to choose: $seconds" }
        check(card.edit().putInt(WAIT, seconds).commit()) { "Couldn't save the pause" }
    }

    /** Whether the wait grows with the day's opens of an app, see [grownWait]. Off unless switched on. */
    fun waitGrows(): Boolean = card.getBoolean(WAIT_GROWS, false)

    /** Throws if it can't be written. */
    fun saveWaitGrows(grows: Boolean) {
        check(card.edit().putBoolean(WAIT_GROWS, grows).commit()) { "Couldn't save the pause" }
    }

    private fun parse(pkg: String, value: String?): PauseRule? {
        val parts = value?.split(':') ?: return null
        val mode = PauseMode.entries.find { it.name == parts.getOrNull(0) } ?: return null
        val minutes = parts.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1..PauseRule.MAX_LIMIT_MINUTES } ?: return null
        return PauseRule(pkg, mode, minutes)
    }

    companion object {
        private const val WAIT = "wait_seconds"
        private const val WAIT_GROWS = "wait_grows"

        /** The waits to choose from, in seconds; 0 is none. */
        val WAIT_CHOICES = listOf(0, 3, 5, 10)

        /** Short enough not to annoy, long enough that the tap is no longer a reflex. */
        const val DEFAULT_WAIT_SECONDS = 3
    }
}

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
 * in an hour that usually takes [HEAVY_HOUR_MS] or more of this app, and after more opens than
 * on a usual day. An open at any other moment passes untouched: a card that shows up every
 * time stops being seen.
 */
fun PauseRule.reasonAt(moment: PauseMoment): PauseReason? = when (mode) {
    PauseMode.EVERY_TIME -> PauseReason.EVERY_TIME
    PauseMode.AFTER_LIMIT -> PauseReason.OVER_LIMIT.takeIf { moment.usedTodayMs >= limitMinutes * 60_000L }
    PauseMode.WHEN_IT_MATTERS -> when {
        moment.time >= DayHabits.NIGHT_STARTS || moment.time < DayHabits.NIGHT_ENDS -> PauseReason.LATE_NIGHT
        (moment.usual.hourMs ?: 0.0) >= HEAVY_HOUR_MS -> PauseReason.HEAVY_HOUR
        moment.usual.opensPerDay?.let { moment.opensToday > it } == true -> PauseReason.MORE_THAN_USUAL
        else -> null
    }
}

/** An hour counts as heavy for an app from this much of its usual time. */
const val HEAVY_HOUR_MS = 10 * 60_000L

/** How many whole days before today the usual values are taken from. */
const val PAUSE_USUAL_DAYS = 14

/**
 * [PauseUsual] for [pkg] in the clock hour [hour], from the whole days among the
 * [PAUSE_USUAL_DAYS] before [today]. A whole day without the app counts as a day without opens.
 */
suspend fun UsageStore.pauseUsual(pkg: String, hour: Int, today: LocalDate): PauseUsual {
    val from = today.minusDays(PAUSE_USUAL_DAYS.toLong())
    val to = today.minusDays(1)
    val whole = collectedDays(from, to).filterValues { it }.keys
    val rows = appDays(from, to).filter { it.pkg == pkg && it.day in whole }
    val opens = rows.sumOf { it.launches }
    return PauseUsual(
        opensPerDay = if (whole.isEmpty()) null else opens.toDouble() / whole.size,
        openMs = if (opens == 0) null else rows.sumOf { it.foregroundMs }.toDouble() / opens,
        hourMs = usualHourMs(pkg, hour, from, to),
    )
}

/** Keeps the [PauseRule]s in plain preferences: the person's choices, with no usage numbers. */
class PausePreferences(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("pause", Context.MODE_PRIVATE)

    /** Every app with a rule, by package. A rule that can't be read counts as none. */
    fun rules(): Map<String, PauseRule> = buildMap {
        prefs.all.forEach { (pkg, value) -> parse(pkg, value as? String)?.let { put(pkg, it) } }
    }

    /** Saves [rule] in place of the app's old one. Throws if it can't be written. */
    fun save(rule: PauseRule) {
        check(prefs.edit().putString(rule.pkg, "${rule.mode.name}:${rule.limitMinutes}").commit()) { "Couldn't save the pause" }
    }

    /** The app is no longer paused. Throws if it can't be written. */
    fun remove(pkg: String) {
        check(prefs.edit().remove(pkg).commit()) { "Couldn't save the pause" }
    }

    private fun parse(pkg: String, value: String?): PauseRule? {
        val parts = value?.split(':') ?: return null
        val mode = PauseMode.entries.find { it.name == parts.getOrNull(0) } ?: return null
        val minutes = parts.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1..PauseRule.MAX_LIMIT_MINUTES } ?: return null
        return PauseRule(pkg, mode, minutes)
    }
}

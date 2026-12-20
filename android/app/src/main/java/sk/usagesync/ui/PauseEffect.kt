package sk.usagesync.ui

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** The days on each side of the comparison. */
const val EFFECT_DAYS = 14

/** With fewer whole days than this on a side, there is nothing fair to compare. */
const val MIN_EFFECT_DAYS = 7

/** Differences under this many minutes a day read as the same. */
private const val SAME_MINUTES = 5

/**
 * One app before and after its pause: the average time a day over the [EFFECT_DAYS] days
 * before the pause was switched on, and over the last [EFFECT_DAYS] days.
 */
data class PauseEffect(val pkg: String, val label: String, val beforeMs: Double, val afterMs: Double)

/**
 * [PauseEffect] for an app paused since [since], or null while the pause is younger than
 * [EFFECT_DAYS] days or either side has fewer than [MIN_EFFECT_DAYS] whole days. [whole] are
 * the completely collected days, [usedMs] the app's time on the days it was used; a whole day
 * without the app is a day of no use. Today, which isn't over, never counts.
 */
internal fun pauseEffect(
    pkg: String,
    label: String,
    since: LocalDate,
    today: LocalDate,
    whole: Set<LocalDate>,
    usedMs: Map<LocalDate, Long>,
): PauseEffect? {
    if (ChronoUnit.DAYS.between(since, today) < EFFECT_DAYS) return null
    fun average(from: LocalDate): Double? {
        val days = (0 until EFFECT_DAYS).map { from.plusDays(it.toLong()) }.filter { it in whole }
        return if (days.size < MIN_EFFECT_DAYS) null else days.sumOf { usedMs[it] ?: 0L }.toDouble() / days.size
    }
    val before = average(since.minusDays(EFFECT_DAYS.toLong())) ?: return null
    val after = average(today.minusDays(EFFECT_DAYS.toLong())) ?: return null
    return PauseEffect(pkg, label, before, after)
}

/**
 * Minutes a day after the pause minus before it: negative is less. 0 where the two are within
 * [SAME_MINUTES], which reads as the same.
 */
internal fun pauseChangeMinutes(effect: PauseEffect): Long {
    val minutes = (effect.afterMs / 60_000).roundHalfUp() - (effect.beforeMs / 60_000).roundHalfUp()
    return if (kotlin.math.abs(minutes) < SAME_MINUTES) 0 else minutes
}

/** "YouTube: 24m a day less than before the pause (48m, was 1h 12m)." Says more and the same just as plainly. */
internal fun pauseEffectLine(effect: PauseEffect, format: (Long) -> String = ::formatDuration): String {
    val minutes = pauseChangeMinutes(effect)
    val now = format((effect.afterMs / 60_000).roundHalfUp() * 60_000)
    val was = format((effect.beforeMs / 60_000).roundHalfUp() * 60_000)
    return when {
        minutes == 0L -> effect.label + tr(": about the same as before the pause ($now a day).", ": približne rovnako ako pred pauzou ($now denne).")
        minutes < 0 -> effect.label + ": " + format(-minutes * 60_000) +
            tr(" a day less than before the pause ($now, was $was).", " denne menej ako pred pauzou ($now, predtým $was).")
        else -> effect.label + ": " + format(minutes * 60_000) +
            tr(" a day more than before the pause ($now, was $was).", " denne viac ako pred pauzou ($now, predtým $was).")
    }
}

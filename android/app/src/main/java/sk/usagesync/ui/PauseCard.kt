package sk.usagesync.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import sk.usagesync.core.data.PauseMoment
import sk.usagesync.core.data.PauseReason
import sk.usagesync.core.data.PauseRule
import sk.usagesync.core.data.PauseUsual
import sk.usagesync.core.data.TimeBack

/** A usual time under a minute says nothing on the card. */
private const val WORTH_SAYING_MS = 60_000L

/**
 * The time this open would usually take, which the card shows and "Not now" keeps: the app's
 * usual time in this clock hour where the hour is the reason, else the usual length of one
 * open. Null when the history can't tell yet.
 */
internal fun pauseForecastMs(reason: PauseReason, usual: PauseUsual): Long? {
    val hour = usual.hourMs?.toLong()?.takeIf { it >= WORTH_SAYING_MS }
    val open = usual.openMs?.toLong()?.takeIf { it >= WORTH_SAYING_MS }
    return when (reason) {
        PauseReason.LATE_NIGHT, PauseReason.HEAVY_HOUR -> hour ?: open
        PauseReason.EVERY_TIME, PauseReason.OVER_LIMIT, PauseReason.MORE_THAN_USUAL -> open
    }
}

/**
 * The card's one sentence: a number from the person's own history, by why the open is paused.
 * It describes and never judges, and falls back to a plain question without a number.
 */
internal fun pauseHeadline(
    label: String,
    reason: PauseReason,
    rule: PauseRule,
    moment: PauseMoment,
    format: (Long) -> String = ::formatDuration,
): String {
    val usual = moment.usual
    val forecast = pauseForecastMs(reason, usual)
    val hour = usual.hourMs?.toLong()?.takeIf { it >= WORTH_SAYING_MS }
    val oneOpen = forecast?.let { tr("One open of $label usually lasts ${format(it)}.", "Jedno otvorenie $label obvykle trvá ${format(it)}.") }
    val openNow = tr("Open $label now?", "Otvoriť $label teraz?")
    return when (reason) {
        PauseReason.OVER_LIMIT ->
            tr(
                "$label has had ${format(moment.usedTodayMs)} today. Your limit is ${format(rule.limitMinutes * 60_000L)}.",
                "$label mala dnes ${format(moment.usedTodayMs)}. Tvoj limit je ${format(rule.limitMinutes * 60_000L)}.",
            )
        PauseReason.LATE_NIGHT ->
            if (hour != null) tr("At this hour of the night, $label usually takes you ${format(hour)}.", "V túto nočnú hodinu ti $label obvykle zaberie ${format(hour)}.")
            else oneOpen ?: tr("It's late. Open $label now?", "Je neskoro. Otvoriť $label teraz?")
        PauseReason.HEAVY_HOUR ->
            if (hour != null) tr("Around this hour, $label usually takes you ${format(hour)}.", "Okolo tejto hodiny ti $label obvykle zaberie ${format(hour)}.") else oneOpen ?: openNow
        PauseReason.MORE_THAN_USUAL -> {
            val usualOpens = usual.opensPerDay?.let { Math.floor(it).toInt() }
            if (usualOpens != null) tr(
                "Open number ${moment.opensToday} of $label today. A usual day has $usualOpens.",
                "Dnes ${moment.opensToday}. otvorenie $label. Obvyklý deň ich má $usualOpens.",
            )
            else oneOpen ?: openNow
        }
        PauseReason.EVERY_TIME -> oneOpen ?: openNow
    }
}

/**
 * Why the wait is longer at this open, for a wait that grew with the day's opens. Where the
 * card's sentence already gives the two numbers, they aren't said twice.
 */
internal fun pauseWaitWhy(reason: PauseReason, moment: PauseMoment): String? {
    val usual = moment.usual.opensPerDay?.let { Math.floor(it).toInt() } ?: return null
    val longer = tr("So the wait is a little longer.", "Preto je čakanie o trochu dlhšie.")
    return if (reason == PauseReason.MORE_THAN_USUAL) longer
    else tr("Open number ${moment.opensToday} today, a usual day has $usual. ", "Dnes ${moment.opensToday}. otvorenie, obvyklý deň ich má $usual. ") + longer
}

/** After "Not now": what this one kept and the total, or just the count without a usual time. */
internal fun keptLine(keptMs: Long?, total: TimeBack, format: (Long) -> String = ::formatDuration): String = when {
    keptMs != null && keptMs >= WORTH_SAYING_MS -> tr("${format(keptMs)} kept. ${format(total.keptMs)} so far.", "Získané ${format(keptMs)}. Zatiaľ spolu ${format(total.keptMs)}.")
    total.keptMs >= WORTH_SAYING_MS -> tr("${format(total.keptMs)} kept so far.", "Zatiaľ získané ${format(total.keptMs)}.")
    else -> tr("Okay, not now.", "Dobre, teraz nie.")
}

/** On Today: "Time back: 2h 10m, from 14 pauses". Null before the first "Not now". */
internal fun timeBackLine(total: TimeBack, format: (Long) -> String = ::formatDuration): String? = when {
    total.pauses == 0 -> null
    total.keptMs < WORTH_SAYING_MS -> tr("Not now chosen ", "Teraz nie zvolené ") + times(total.pauses)
    else -> tr("Time back: ", "Získaný čas: ") + format(total.keptMs) +
        tr(", from ${total.pauses} ", ", z ${total.pauses} ") + plural(total.pauses, "pause", "pauses", "pauzy", "páuz", "páuz")
}

private fun times(n: Int) = if (n == 1) tr("once", "raz") else "$n " + plural(n, "time", "times", "raz", "razy", "ráz")

/**
 * The pause shown when a chosen app is opened: its icon, one sentence, and two buttons. With
 * [waitSeconds] the buttons are not there at first: a ring counts the seconds down in their
 * place, then both appear and [onWaited] is called. Without a wait they are there at once.
 * [waitKey] changes when the card becomes about another app, which starts the wait again;
 * a [waitSeconds] that changes for the same card only moves the end, the seconds already
 * waited count. [waitWhy] is a line under the sentence, for a wait that is longer than usual.
 */
@Composable
internal fun PauseCard(
    pkg: String,
    label: String,
    headline: String,
    spokenHeadline: String,
    onNotNow: () -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    waitSeconds: Int = 0,
    onWaited: () -> Unit = {},
    waitKey: Any? = null,
    waitWhy: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    var elapsed by remember(waitKey) { mutableIntStateOf(0) }
    val left = (waitSeconds - elapsed).coerceAtLeast(0)
    val waited by rememberUpdatedState(onWaited)
    LaunchedEffect(waitKey, waitSeconds) {
        while (elapsed < waitSeconds) {
            delay(1_000)
            elapsed++
        }
        waited()
    }
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = colors.surfaceContainerHigh) {
        Column(
            Modifier.padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AppIcon(pkg, label, 56.dp)
            Text(
                headline,
                Modifier.semantics { contentDescription = spokenHeadline },
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
            )
            if (waitWhy != null) {
                Text(waitWhy, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
            }
            if (left > 0) {
                val spoken = tr("The buttons appear in ", "Tlačidlá sa objavia o ") + left + " " +
                    plural(left.toLong(), "second", "seconds", "sekundu", "sekundy", "sekúnd")
                // As tall as the two buttons, so the card doesn't jump when they come.
                Box(
                    Modifier.fillMaxWidth().heightIn(min = 120.dp).clearAndSetSemantics { contentDescription = spoken },
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        progress = { left.toFloat() / waitSeconds },
                        modifier = Modifier.size(72.dp),
                        trackColor = colors.surfaceContainerHighest,
                    )
                    Text(left.toString(), style = MaterialTheme.typography.headlineMedium)
                }
            } else {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onNotNow, Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(tr("Not now", "Teraz nie")) }
                    OutlinedButton(onClick = onOpen, Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(tr("Open $label", "Otvoriť $label")) }
                }
            }
        }
    }
}

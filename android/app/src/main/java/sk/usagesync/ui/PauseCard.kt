package sk.usagesync.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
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
    val oneOpen = forecast?.let { "One open of $label usually lasts ${format(it)}." }
    return when (reason) {
        PauseReason.OVER_LIMIT ->
            "$label has had ${format(moment.usedTodayMs)} today. Your limit is ${format(rule.limitMinutes * 60_000L)}."
        PauseReason.LATE_NIGHT ->
            if (hour != null) "At this hour of the night, $label usually takes you ${format(hour)}."
            else oneOpen ?: "It's late. Open $label now?"
        PauseReason.HEAVY_HOUR ->
            if (hour != null) "Around this hour, $label usually takes you ${format(hour)}." else oneOpen ?: "Open $label now?"
        PauseReason.MORE_THAN_USUAL -> {
            val usualOpens = usual.opensPerDay?.let { Math.floor(it).toInt() }
            if (usualOpens != null) "Open number ${moment.opensToday} of $label today. A usual day has $usualOpens."
            else oneOpen ?: "Open $label now?"
        }
        PauseReason.EVERY_TIME -> oneOpen ?: "Open $label now?"
    }
}

/** After "Not now": what this one kept and the total, or just the count without a usual time. */
internal fun keptLine(keptMs: Long?, total: TimeBack, format: (Long) -> String = ::formatDuration): String = when {
    keptMs != null && keptMs >= WORTH_SAYING_MS -> "${format(keptMs)} kept. ${format(total.keptMs)} so far."
    total.keptMs >= WORTH_SAYING_MS -> "${format(total.keptMs)} kept so far."
    else -> "Okay, not now."
}

/** On Today: "Time back: 2h 10m, from 14 pauses". Null before the first "Not now". */
internal fun timeBackLine(total: TimeBack, format: (Long) -> String = ::formatDuration): String? = when {
    total.pauses == 0 -> null
    total.keptMs < WORTH_SAYING_MS -> "Not now chosen ${times(total.pauses)}"
    else -> "Time back: ${format(total.keptMs)}, from ${total.pauses} ${if (total.pauses == 1) "pause" else "pauses"}"
}

private fun times(n: Int) = if (n == 1) "once" else "$n times"

/**
 * The pause shown when a chosen app is opened: its icon, one sentence, and two buttons of
 * which neither is hidden or delayed. Opening anyway is always one tap.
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
) {
    val colors = MaterialTheme.colorScheme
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
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onNotNow, Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Not now") }
                OutlinedButton(onClick = onOpen, Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Open $label") }
            }
        }
    }
}

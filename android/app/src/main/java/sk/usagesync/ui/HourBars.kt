package sk.usagesync.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp

private val CHART_HEIGHT = 64.dp

/** The day's time per clock hour, 24 bars; an hour without use is a low grey bar. */
@Composable
internal fun HourCard(hours: Map<Int, Long>, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            HintTitle(tr("By hour", "Po hodinách"), Hints.byHour())
            HourBars(hours)
        }
    }
}

@Composable
internal fun HourBars(hours: Map<Int, Long>, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val max = (hours.values.maxOrNull() ?: 0L).coerceAtLeast(1L)
    val description = hoursDescription(hours)
    Column(
        modifier.clearAndSetSemantics { contentDescription = description },
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().height(CHART_HEIGHT),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            repeat(24) { hour ->
                val ms = hours[hour] ?: 0L
                Box(
                    Modifier
                        .weight(1f)
                        .height((CHART_HEIGHT * (ms.toFloat() / max)).coerceAtLeast(4.dp))
                        .background(if (ms > 0) colors.primary else colors.outlineVariant, RoundedCornerShape(4.dp)),
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf("00", "06", "12", "18", "24").forEach {
                Text(it, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            }
        }
    }
}

/** What a screen reader says for the chart: the busiest hour. */
internal fun hoursDescription(hours: Map<Int, Long>): String {
    val busiest = hours.entries.sortedBy { it.key }.maxByOrNull { it.value } ?: return tr("Time per hour", "Čas po hodinách")
    return tr(
        "Time per hour. Most between ${busiest.key}:00 and ${busiest.key + 1}:00: ",
        "Čas po hodinách. Najviac medzi ${busiest.key}:00 a ${busiest.key + 1}:00: ",
    ) + spokenDuration(busiest.value) + "."
}

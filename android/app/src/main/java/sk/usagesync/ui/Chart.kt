package sk.usagesync.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.LocalDate

/**
 * One bar per day, oldest left. A null value (no data for that day) is drawn as a dot on the
 * baseline, so a gap in collection isn't mistaken for a day without use. [averageMs] adds a
 * dashed line.
 */
@Composable
fun DailyBars(
    days: List<LocalDate>,
    values: List<Long?>,
    averageMs: Double?,
    today: LocalDate,
    modifier: Modifier = Modifier,
) {
    require(days.size == values.size) { "days and values differ in size" }
    val bar = MaterialTheme.colorScheme.primary
    val faint = MaterialTheme.colorScheme.outlineVariant
    val line = MaterialTheme.colorScheme.tertiary
    val max = maxOf(values.maxOfOrNull { it ?: 0L } ?: 0L, averageMs?.toLong() ?: 0L, 1L)
    val description = chartDescription(days, values, averageMs, today)

    Column(modifier.fillMaxWidth()) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(160.dp)
                .semantics { contentDescription = description },
        ) {
            val slot = size.width / values.size.coerceAtLeast(1)
            val gap = (slot * 0.2f).coerceAtMost(8.dp.toPx())
            val radius = CornerRadius(4.dp.toPx())
            values.forEachIndexed { i, v ->
                val x = i * slot + gap / 2
                if (v == null) {
                    drawCircle(faint, radius = 2.dp.toPx(), center = Offset(x + (slot - gap) / 2, size.height - 2.dp.toPx()))
                } else {
                    val h = (v.toFloat() / max) * size.height
                    drawRoundRect(bar, Offset(x, size.height - h), Size(slot - gap, h), radius)
                }
            }
            drawLine(faint, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1.dp.toPx())
            if (averageMs != null) {
                val y = size.height - (averageMs.toFloat() / max) * size.height
                drawLine(
                    line, Offset(0f, y), Offset(size.width, y),
                    strokeWidth = 1.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx())),
                )
            }
        }
        if (days.isNotEmpty()) {
            Row(Modifier.fillMaxWidth()) {
                Text(dayTitle(days.first(), today), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall)
                Text(
                    dayTitle(days.last(), today),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    textAlign = TextAlign.End,
                )
            }
        }
    }
}

/** What a screen reader says for the chart: range, average and the busiest day. */
internal fun chartDescription(days: List<LocalDate>, values: List<Long?>, averageMs: Double?, today: LocalDate): String {
    if (days.isEmpty()) return "No days"
    val busiest = values.withIndex().filter { it.value != null }.maxByOrNull { it.value!! }
    return buildString {
        append("Daily time from ${dayTitle(days.first(), today)} to ${dayTitle(days.last(), today)}.")
        if (averageMs != null) append(" Average ${formatDuration(averageMs.toLong())}.")
        if (busiest != null) append(" Most on ${dayTitle(days[busiest.index], today)}: ${formatDuration(busiest.value!!)}.")
    }
}

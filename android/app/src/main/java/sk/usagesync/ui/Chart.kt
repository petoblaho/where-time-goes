package sk.usagesync.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.TextStyle

/**
 * One bar. A null [ms] means no data, drawn as a dot, so a gap in collection isn't mistaken for
 * no use. [dashed] marks a period that isn't over.
 */
internal data class Bar(
    val ms: Long?,
    val color: Color,
    val label: String? = null,
    val corner: Dp = 10.dp,
    val dashed: Boolean = false,
)

/**
 * Bars side by side; with [showValues], each has its value above and its label below.
 * [valueLabel] writes the value: a time by default, a count where [Bar.ms] holds one.
 */
@Composable
internal fun Bars(
    bars: List<Bar>,
    barHeight: Dp,
    showValues: Boolean,
    description: String,
    modifier: Modifier = Modifier,
    valueLabel: (Long) -> String = ::formatClock,
) {
    val max = (bars.maxOfOrNull { it.ms ?: 0L } ?: 0L).coerceAtLeast(1L)
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(if (showValues) 8.dp else 2.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        bars.forEach { bar ->
            Column(
                Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (showValues) SmallLabel(bar.ms?.let(valueLabel) ?: "", colors.onSurfaceVariant)
                if (bar.ms == null) {
                    Box(Modifier.size(4.dp).background(colors.outline, CircleShape))
                } else {
                    val height = (barHeight * (bar.ms.toFloat() / max)).coerceAtLeast(4.dp)
                    val corner = minOf(bar.corner, height / 2)
                    Box(Modifier.fillMaxWidth().height(height).then(
                        if (bar.dashed) Modifier.dashedBar(colors.primaryContainer, colors.primary, corner)
                        else Modifier.background(bar.color, RoundedCornerShape(corner)),
                    ))
                }
                if (bar.label != null) SmallLabel(bar.label, colors.onSurface)
            }
        }
    }
}

/** Shrinks to the bar's width, since a clipped "12:34" would read as another time. */
@Composable
private fun SmallLabel(text: String, color: Color) = Text(
    text,
    style = MaterialTheme.typography.labelSmall,
    color = color,
    autoSize = TextAutoSize.StepBased(minFontSize = 5.sp, maxFontSize = 11.sp),
    maxLines = 1,
    softWrap = false,
    overflow = TextOverflow.Visible,
)

private fun Modifier.dashedBar(fill: Color, line: Color, corner: Dp) = drawBehind {
    val stroke = 2.dp.toPx()
    val radius = CornerRadius(corner.toPx())
    drawRoundRect(fill, cornerRadius = radius)
    if (size.height > stroke * 2) {
        drawRoundRect(
            line,
            topLeft = Offset(stroke / 2, stroke / 2),
            size = Size(size.width - stroke, size.height - stroke),
            cornerRadius = radius,
            style = Stroke(stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))),
        )
    }
}

/** One bar per day: the last in primary, the busiest in tertiary, the others in a light primary. */
@Composable
internal fun DailyBars(days: List<LocalDate>, values: List<Long?>, averageMs: Double?, today: LocalDate, modifier: Modifier = Modifier) {
    require(days.size == values.size) { "days and values differ in size" }
    val colors = MaterialTheme.colorScheme
    val locale = LocalConfiguration.current.locales[0]
    val busiest = busiestIndex(values)
    val few = days.size <= 7
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Bars(
            days.mapIndexed { i, day ->
                Bar(
                    values[i],
                    color = when (i) {
                        days.lastIndex -> colors.primary
                        busiest -> colors.tertiary
                        else -> colors.primary.copy(alpha = 0.36f)
                    },
                    label = if (few) day.dayOfWeek.getDisplayName(TextStyle.NARROW_STANDALONE, locale) else null,
                    corner = if (!few) 4.dp else if (i == days.lastIndex) 18.dp else 10.dp,
                )
            },
            barHeight = 104.dp,
            showValues = few,
            description = chartDescription(days, values, averageMs, today),
        )
        if (!few) {
            Row(Modifier.fillMaxWidth().clearAndSetSemantics { }, horizontalArrangement = Arrangement.SpaceBetween) {
                SmallLabel(dayTitle(days.first(), today), colors.onSurface)
                SmallLabel(dayTitle(days.last(), today), colors.onSurface)
            }
        }
    }
}

private fun busiestIndex(values: List<Long?>): Int? =
    values.withIndex().filter { (it.value ?: 0L) > 0L }.maxByOrNull { it.value!! }?.index

/** What a screen reader says for the chart: range, average and the busiest day. */
internal fun chartDescription(days: List<LocalDate>, values: List<Long?>, averageMs: Double?, today: LocalDate): String {
    if (days.isEmpty()) return tr("No days", "Žiadne dni")
    val busiest = busiestIndex(values)
    return buildString {
        append(tr("Daily time from ${dayTitle(days.first(), today)} to ${dayTitle(days.last(), today)}.", "Čas po dňoch od ${dayTitle(days.first(), today)} do ${dayTitle(days.last(), today)}."))
        if (averageMs != null) append(tr(" Average ", " Priemer ") + spokenDuration(averageMs.toLong()) + ".")
        if (busiest != null) append(tr(" Most on ${dayTitle(days[busiest], today)}: ", " Najviac ${dayTitle(days[busiest], today)}: ") + spokenDuration(values[busiest]!!) + ".")
    }
}

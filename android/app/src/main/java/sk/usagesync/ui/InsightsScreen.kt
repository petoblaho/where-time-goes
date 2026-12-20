package sk.usagesync.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import sk.usagesync.core.data.DayHabits
import sk.usagesync.core.tools.RankedApp
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import kotlin.math.roundToLong

private const val INSIGHT_DAYS = 7

/**
 * Patterns behind the screen time over the last week: pickups, quick checks, when the phone's
 * day starts and ends, late-night use and the apps opened most. Meant to help notice a habit,
 * so it compares with the person's own usual day and never with a target. Right under the headline come a few
 * one-time changes to the phone, picked from the same numbers; see [QuietPhoneCard].
 */
@Composable
fun InsightsScreen(
    source: UsageSource,
    dataVersion: Int,
    today: () -> LocalDate,
    onOpenApp: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val end = today()
    val (load, retry) = rememberLoad(end, dataVersion) { source.insights(end, INSIGHT_DAYS) }
    val quiet = rememberQuietPhone(source)
    var more by rememberSaveable { mutableStateOf(false) }
    // Where the one-time changes go: under the headline while any is still to be made, last once
    // all are. Decided once per visit, so the card doesn't move away when the last one is marked.
    val shown = (load as? Load.Loaded)?.value
    var quietFirst by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(quiet.loaded, shown != null) {
        if (quietFirst == null && quiet.loaded && shown != null) quietFirst = quiet.hasOpen(shown)
    }

    LazyColumn(
        modifier.padding(horizontal = 20.dp),
        state = rememberRestoredListState(loaded = load is Load.Loaded),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = LocalBottomSpace.current),
    ) {
        item(key = "title") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Insights", style = MaterialTheme.typography.headlineLarge)
                Text(
                    "Patterns behind your screen time, last 7 days. Here to notice, not to judge.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        when (load) {
            Load.Loading -> item(key = "loading") { LoadingBody() }
            is Load.Failed -> item(key = "failed") {
                MessageBody(load.message, action = {
                    if (load.canRetry) OutlinedButton(onClick = retry) { Text("Try again") }
                })
            }
            is Load.Loaded -> {
                val insights = load.value
                if (!insights.hasAny) {
                    item(key = "empty") {
                        MessageBody(
                            "Insights fill in as the app collects. Android keeps the details for about a week, " +
                                "so days from before this version stay without them.",
                        )
                    }
                } else {
                    // One headline; what can be acted on comes next, the other numbers on request.
                    item(key = "pickups") { PickupsCard(insights, end) }
                    if (insights.pauseEffects.isNotEmpty()) item(key = "pause-effect") { PauseEffectCard(insights.pauseEffects) }
                    if (quietFirst == true) item(key = "quiet") { QuietPhoneCard(insights, quiet) }
                    item(key = "more") {
                        TextButton(onClick = { more = !more }, Modifier.fillMaxWidth()) {
                            Text(if (more) "Fewer patterns" else "More patterns")
                        }
                    }
                    if (more) {
                        item(key = "quick") { QuickChecksCard(insights) }
                        if (insights.hasTimesOfDay) {
                            item(key = "day") { DayEdgesRow(insights) }
                            item(key = "night") { LateNightCard(insights, end) }
                        }
                        insights.longestSession?.let { longest -> item(key = "longest") { LongestCard(longest, end) } }
                        if (insights.mostOpened.isNotEmpty()) {
                            item(key = "opened-title") {
                                Text("Opened most often", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp))
                            }
                            items(insights.mostOpened, key = { "app:" + it.pkg }) { app ->
                                OpenedRow(app, days = insights.daysWithData, onClick = { onOpenApp(app.pkg) })
                            }
                        }
                    }
                    // Also when the marks couldn't be read: the card then shows every change as open.
                    if (quietFirst == false || (quietFirst == null && quiet.failed)) item(key = "quiet") { QuietPhoneCard(insights, quiet) }
                }
            }
        }
    }
}

/** What changed for the apps with a pause, one plain sentence each. */
@Composable
private fun PauseEffectCard(effects: List<PauseEffect>) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = colors.surfaceContainer) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Before and after the pause", style = MaterialTheme.typography.titleSmall, color = colors.onSurfaceVariant)
            effects.forEach { effect ->
                Text(
                    pauseEffectLine(effect),
                    Modifier.semantics { contentDescription = pauseEffectLine(effect, ::spokenDuration) },
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            Text(
                "Time a day over the last $EFFECT_DAYS days, against the $EFFECT_DAYS days before the pause. Other things change too, so take it as a hint.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

/** The headline card: pickups a day, with the week as bars. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PickupsCard(insights: Insights, today: LocalDate) {
    val colors = MaterialTheme.colorScheme
    val average = insights.pickupsAverage
    val todayPickups = insights.today?.pickups
    val main = average?.roundToLong() ?: todayPickups?.toLong()
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = colors.surfaceContainer) {
        Box {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 28.dp, y = (-28).dp)
                    .size(120.dp)
                    .background(colors.primary.copy(alpha = 0.10f), MaterialShapes.Cookie9Sided.toShape()),
            )
            Column(
                Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    if (average != null) "Pickups a day" else "Pickups today",
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.onSurfaceVariant,
                )
                Text(
                    main?.toString() ?: "–",
                    style = MaterialTheme.typography.displayMedium,
                    autoSize = TextAutoSize.StepBased(minFontSize = 24.sp, maxFontSize = 52.sp),
                    maxLines = 1,
                )
                val note = if (average != null) pickupsNote(todayPickups, average) else null
                Text(
                    note ?: "How often you unlock the phone",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
                CountBars(
                    insights.days,
                    value = { it.pickups.toLong() },
                    today = today,
                    description = countDescription("Pickups", insights.days, today) { it.pickups.toLong() },
                    modifier = Modifier.padding(top = 12.dp),
                )
                insights.busiestDay?.let {
                    Text(
                        "Most on ${dayTitle(it.day, today)}: ${it.insight!!.pickups}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickChecksCard(insights: Insights) {
    val average = insights.quickChecksAverage ?: insights.today?.quickChecks?.toDouble()
    InfoCard(
        title = "Quick checks",
        value = average?.roundToLong()?.toString() ?: "–",
        valueSuffix = if (insights.quickChecksAverage != null) "a day" else "today",
        text = listOfNotNull("Unlocks that last under 2 minutes.", quickCheckNote(insights.quickCheckShare)).joinToString(" "),
    )
}

/** When the phone's day usually starts and ends, side by side. */
@Composable
private fun DayEdgesRow(insights: Insights) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        SmallTile("Usually first", insights.usualFirstUse, "first app of the day", Modifier.weight(1f))
        SmallTile("Usually last", insights.usualLastUse, "last app of the day", Modifier.weight(1f))
    }
}

@Composable
private fun SmallTile(title: String, time: LocalTime?, caption: String, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(modifier.fillMaxHeight(), shape = MaterialTheme.shapes.extraLarge, color = colors.secondaryContainer, contentColor = colors.onSecondaryContainer) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(time?.let { formatTimeOfDay(it) } ?: "–", style = MaterialTheme.typography.headlineMedium, maxLines = 1)
            Text(caption, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun LateNightCard(insights: Insights, today: LocalDate) {
    val colors = MaterialTheme.colorScheme
    val average = insights.lateNightAverageMs
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = colors.surfaceContainer) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Late night", style = MaterialTheme.typography.titleSmall, color = colors.onSurfaceVariant)
            val ms = average?.roundToLong() ?: insights.today?.lateNightMs
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    ms?.let(::formatDuration) ?: "–",
                    Modifier.semantics { if (ms != null) contentDescription = spokenDuration(ms) },
                    style = MaterialTheme.typography.headlineMedium,
                )
                Text(
                    if (average != null) "a day" else "today",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }
            Text(
                if (insights.noLateNight) "No use before 5:00 or after 23:00." else "Time in apps before 5:00 and after 23:00.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
            if (insights.days.any { (it.insight?.lateNightMs ?: 0L) > 0L }) {
                Bars(
                    insights.days.map { day ->
                        Bar(
                            day.insight?.lateNightMs,
                            color = colors.tertiary.copy(alpha = if (day.day == today) 1f else 0.5f),
                            label = weekday(day.day),
                        )
                    },
                    barHeight = 56.dp,
                    showValues = true,
                    description = "Late-night time per day, ${dayTitle(insights.days.first().day, today)} to today.",
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        }
    }
}

@Composable
private fun LongestCard(longest: InsightDay, today: LocalDate) {
    val ms = longest.insight!!.longestSessionMs
    InfoCard(
        title = "Longest session",
        value = formatDuration(ms),
        valueDescription = spokenDuration(ms),
        valueSuffix = dayTitle(longest.day, today),
        text = "The longest stretch from unlocking to the screen going off.",
    )
}

@Composable
private fun InfoCard(title: String, value: String, valueSuffix: String, text: String, valueDescription: String? = null) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = colors.surfaceContainer) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = colors.onSurfaceVariant)
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    value,
                    Modifier.semantics { if (valueDescription != null) contentDescription = valueDescription },
                    style = MaterialTheme.typography.headlineMedium,
                )
                Text(valueSuffix, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp))
            }
            Text(text, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun OpenedRow(app: RankedApp, days: Int, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClickLabel = "Open ${app.label}", onClick = onClick)
            .heightIn(min = 54.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(app.pkg, app.label, 40.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(app.label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${perDay(app.launches, days)} · ${formatDuration(app.foregroundMs)} in total",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text("${app.launches} opens", style = MaterialTheme.typography.titleSmall)
    }
}

/** A count per day as bars: today in primary, the others lighter; a dot for a day without habits. */
@Composable
private fun CountBars(
    days: List<InsightDay>,
    value: (DayInsight) -> Long,
    today: LocalDate,
    description: String,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Bars(
        days.map { day ->
            Bar(
                day.insight?.let(value),
                color = if (day.day == today) colors.primary else colors.primary.copy(alpha = 0.36f),
                label = weekday(day.day),
                corner = if (day.day == today) 18.dp else 10.dp,
            )
        },
        barHeight = 88.dp,
        showValues = true,
        description = description,
        modifier = modifier,
        valueLabel = { it.toString() },
    )
}

@Composable
private fun weekday(day: LocalDate): String =
    day.dayOfWeek.getDisplayName(TextStyle.NARROW_STANDALONE, LocalConfiguration.current.locales[0])

@Composable
private fun formatTimeOfDay(time: LocalTime): String =
    time.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(LocalConfiguration.current.locales[0]))

/** What a screen reader says for a count chart. */
internal fun countDescription(what: String, days: List<InsightDay>, today: LocalDate, value: (DayInsight) -> Long): String =
    "$what per day from ${dayTitle(days.first().day, today)} to ${dayTitle(days.last().day, today)}: " +
        days.joinToString(", ") { d -> "${dayTitle(d.day, today)} ${d.insight?.let(value) ?: "no data"}" }

/** Shared so the screen and its tests turn stored habits into local times the same way. */
internal fun DayHabits.toInsight(zone: java.time.ZoneId): DayInsight =
    toInsight { java.time.Instant.ofEpochMilli(it).atZone(zone).toLocalTime() }

package sk.usagesync.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import sk.usagesync.core.data.DayHabits
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import kotlin.math.roundToLong

private const val INSIGHT_DAYS = 7

/** How many of the most opened apps fit side by side. */
private const val OPENED_APPS = 4

/** Late night starts here; see [DayHabits]. */
private val LATE_FROM = LocalTime.of(23, 0)

/** A badge's fill and the colour of the icon on it; the same in the light and the dark theme. */
internal data class Tint(val fill: Color, val on: Color)

private val Green = Tint(Color(0xFF9BD4A4), Color(0xFF0B3A17))
private val Yellow = Tint(Color(0xFFFFE08A), Color(0xFF3D2F00))
private val Purple = Tint(Color(0xFFC9A8FF), Color(0xFF2E0F66))

/** Purple for lines and bars, dark enough to show on a light card. */
@Composable
private fun nightColor(): Color = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) Purple.fill else Color(0xFF6B3FC0)

/**
 * Patterns behind the screen time over the last week: pickups, quick checks, when the phone's
 * day starts and ends, late-night use and the apps opened most. Every number is a tile with its
 * own icon and a few words, all on one screen, so it reads at a glance. Meant to help notice a
 * habit, never to judge it. The last card offers one-time changes to the phone, picked from the
 * same numbers; see [QuietPhoneCard].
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

    LazyColumn(
        modifier.padding(horizontal = 20.dp),
        state = rememberRestoredListState(loaded = load is Load.Loaded),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = LocalBottomSpace.current),
    ) {
        item(key = "title") {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                BrandMark(Modifier.padding(bottom = 8.dp))
                Text(tr("Insights", "Prehľad"), style = MaterialTheme.typography.headlineLarge)
                Text(tr("Your last 7 days", "Tvojich posledných 7 dní"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        when (load) {
            Load.Loading -> item(key = "loading") { LoadingBody() }
            is Load.Failed -> item(key = "failed") {
                MessageBody(load.message, action = {
                    if (load.canRetry) OutlinedButton(onClick = retry) { Text(tr("Try again", "Skúsiť znova")) }
                })
            }
            is Load.Loaded -> {
                val insights = load.value
                if (!insights.hasAny) {
                    item(key = "empty") {
                        MessageBody(
                            tr(
                                "Insights fill in as the app collects. Android keeps the details for about a week, " +
                                    "so days from before this version stay without them.",
                                "Prehľad sa plní, ako aplikácia zbiera. Android drží podrobnosti asi týždeň, " +
                                    "takže dni spred tejto verzie zostanú bez nich.",
                            ),
                        )
                    }
                } else {
                    item(key = "pickups") { PickupsTile(insights, end) }
                    item(key = "checks") {
                        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            QuickChecksTile(insights, Modifier.weight(1f).fillMaxHeight())
                            insights.longestSession?.let { LongestTile(it, end, Modifier.weight(1f).fillMaxHeight()) }
                        }
                    }
                    if (insights.hasTimesOfDay) {
                        val first = insights.usualFirstUse
                        val last = insights.usualLastUse
                        if (first != null || last != null) item(key = "day") { PhoneDayTile(first, last) }
                        item(key = "night") { LateNightTile(insights, end) }
                    }
                    if (insights.mostOpened.isNotEmpty()) item(key = "opened") { OpenedTile(insights, onOpenApp) }
                    insights.pauseEffects.forEach { effect ->
                        item(key = "pause:" + effect.pkg) { PauseEffectTile(effect) }
                    }
                    // Not before the marks are read, or made changes would flash as still open. When
                    // they can't be read the card shows, with every change open.
                    if (quiet.loaded || quiet.failed) item(key = "quiet") { QuietPhoneCard(insights, quiet) }
                }
            }
        }
    }
}

/**
 * A card of the screen. With [merged], a screen reader says its texts as one. [info] puts a small
 * info icon in the top corner that explains the number in a popup.
 */
@Composable
internal fun Tile(modifier: Modifier = Modifier, merged: Boolean = true, info: Hint? = null, content: @Composable () -> Unit) {
    Surface(
        modifier.then(if (merged) Modifier.semantics(mergeDescendants = true) {} else Modifier),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Box {
            content()
            if (info != null) {
                InfoButton(info, Modifier.align(Alignment.TopEnd).padding(4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** The picture a number is found by: a line icon on a rounded square of its own colour. */
@Composable
internal fun Badge(icon: ImageVector, tint: Tint, size: Dp = 44.dp) {
    Box(Modifier.size(size).background(tint.fill, RoundedCornerShape(size * 0.36f)), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, Modifier.size(size * 0.55f), tint = tint.on)
    }
}

/** The big number of a tile; [spoken] is what a screen reader says instead ("1 hour 5 minutes"). */
@Composable
private fun BigNumber(text: String, modifier: Modifier = Modifier, spoken: String? = null, large: Boolean = false) {
    Text(
        text,
        modifier.semantics { if (spoken != null) contentDescription = spoken },
        style = if (large) MaterialTheme.typography.displayMedium else MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.Bold,
        autoSize = TextAutoSize.StepBased(minFontSize = 20.sp, maxFontSize = if (large) 52.sp else 30.sp),
        maxLines = 1,
    )
}

@Composable
private fun Label(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, style = MaterialTheme.typography.titleSmall)

/**
 * A number with its words beside it. The words keep their line; a long number gets smaller
 * to leave them room.
 */
@Composable
private fun NumberAndLabel(number: String, label: String, spoken: String? = null) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        // A weighted child is measured after the others, so the words are never the ones squeezed.
        BigNumber(number, Modifier.weight(1f, fill = false), spoken = spoken)
        Text(label, style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun Caption(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Chip(text: String) {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
        Text(text, Modifier.padding(horizontal = 12.dp, vertical = 7.dp), style = MaterialTheme.typography.labelLarge)
    }
}

/** The headline tile: pickups a day, with the week as bars. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PickupsTile(insights: Insights, today: LocalDate) {
    val colors = MaterialTheme.colorScheme
    val average = insights.pickupsAverage
    val todayPickups = insights.today?.pickups
    val main = average?.roundToLong() ?: todayPickups?.toLong()
    Tile(Modifier.fillMaxWidth(), merged = false, info = Hints.pickups()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(
                // Leaves the corner to the info icon.
                Modifier.padding(end = 28.dp).semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Badge(AppIcons.Phone, Tint(colors.primary, colors.onPrimary), size = 56.dp)
                BigNumber(main?.toString() ?: "–", large = true)
                Label(if (average != null) tr("pickups a day", "zdvihnutí denne") else tr("pickups today", "zdvihnutí dnes"), Modifier.weight(1f))
            }
            CountBars(
                insights.days,
                value = { it.pickups.toLong() },
                today = today,
                description = countDescription(tr("Pickups", "Zdvihnutia"), insights.days, today) { it.pickups.toLong() },
            )
            val note = if (average != null) pickupsNote(todayPickups, average) else null
            val most = insights.busiestDay
            if (note != null || most != null) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    note?.let { Chip(it) }
                    most?.let { Chip(tr("Most: ", "Najviac: ") + "${dayTitle(it.day, today)}, ${it.insight!!.pickups}") }
                }
            }
        }
    }
}

/** Quick checks a day, and how many of ten pickups they are, as dots. */
@Composable
private fun QuickChecksTile(insights: Insights, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val average = insights.quickChecksAverage ?: insights.today?.quickChecks?.toDouble()
    val ofTen = insights.quickCheckShare?.let { (it * 10).roundHalfUp().toInt().coerceIn(0, 10) }
    Tile(modifier, info = Hints.quickChecks()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Badge(AppIcons.Bolt, Tint(colors.tertiary, colors.onTertiary))
            BigNumber(average?.roundToLong()?.toString() ?: "–")
            Label(tr("quick checks", "rýchlych pozretí"))
            Caption((if (insights.quickChecksAverage != null) tr("a day", "denne") else tr("today", "dnes")) + tr(", under 2 min", ", do 2 min"))
            if (ofTen != null) {
                // Ten dots always: they share the width, so a narrow tile makes them smaller, not fewer.
                Row(
                    Modifier.widthIn(max = 136.dp).fillMaxWidth().clearAndSetSemantics { contentDescription = tr("$ofTen of 10 pickups", "$ofTen z 10 zdvihnutí") },
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    repeat(10) { i ->
                        Box(
                            Modifier
                                .weight(1f)
                                .aspectRatio(1f)
                                .background(if (i < ofTen) colors.tertiary else colors.surfaceContainerHighest, CircleShape),
                        )
                    }
                }
                Caption(tr("$ofTen of 10 pickups", "$ofTen z 10 zdvihnutí"), Modifier.clearAndSetSemantics {})
            }
        }
    }
}

@Composable
private fun LongestTile(longest: InsightDay, today: LocalDate, modifier: Modifier) {
    val ms = longest.insight!!.longestSessionMs
    Tile(modifier, info = Hints.longest()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Badge(AppIcons.Hourglass, Green)
            BigNumber(formatDuration(ms), spoken = spokenDuration(ms))
            Label(tr("longest session", "najdlhšie použitie"))
            Caption(dayTitle(longest.day, today))
        }
    }
}

/**
 * How much of the line from [first] to [last] is late night, which starts at 23:00: 0 when the
 * day ends before it. A [last] earlier on the clock than [first] is after midnight.
 */
internal fun lateShare(first: LocalTime, last: LocalTime): Float {
    val start = first.toSecondOfDay() / 60
    val end = (last.toSecondOfDay() / 60).let { if (it < start) it + 24 * 60 else it }
    val late = end - maxOf(start, LATE_FROM.toSecondOfDay() / 60)
    return if (end <= start || late <= 0) 0f else late.toFloat() / (end - start)
}

/** The phone's usual day as one line, from the first app in the morning to the last at night. */
@Composable
private fun PhoneDayTile(first: LocalTime?, last: LocalTime?) {
    val colors = MaterialTheme.colorScheme
    val late = if (first != null && last != null) lateShare(first, last) else 0f
    Tile(Modifier.fillMaxWidth(), info = Hints.phoneDay()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(tr("Your phone's day", "Tvoj deň s telefónom"), style = MaterialTheme.typography.titleSmall, color = colors.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Badge(AppIcons.Sunrise, Yellow)
                Row(Modifier.weight(1f).height(12.dp).clip(CircleShape)) {
                    if (late < 1f) Box(Modifier.weight(1f - late).fillMaxHeight().background(colors.primary))
                    if (late > 0f) Box(Modifier.weight(late).fillMaxHeight().background(nightColor()))
                }
                Badge(AppIcons.Moon, Purple)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    BigNumber(first?.let { formatTimeOfDay(it) } ?: "–")
                    Caption(tr("first app", "prvá aplikácia"))
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    BigNumber(last?.let { formatTimeOfDay(it) } ?: "–")
                    Caption(tr("last app", "posledná aplikácia"))
                }
            }
        }
    }
}

@Composable
private fun LateNightTile(insights: Insights, today: LocalDate) {
    val average = insights.lateNightAverageMs
    val ms = average?.roundToLong() ?: insights.today?.lateNightMs
    val night = nightColor()
    Tile(Modifier.fillMaxWidth(), info = Hints.lateNight()) {
        // The end leaves the corner to the info icon.
        Row(Modifier.padding(start = 18.dp, top = 18.dp, bottom = 18.dp, end = 44.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Badge(AppIcons.MoonStar, Purple)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                NumberAndLabel(ms?.let(::formatDuration) ?: "–", tr("late night", "neskorá noc"), spoken = ms?.let(::spokenDuration))
                Caption(
                    when {
                        insights.noLateNight -> tr("Nothing between 23:00 and 5:00", "Nič medzi 23:00 a 5:00")
                        average != null -> tr("a day, between 23:00 and 5:00", "denne, medzi 23:00 a 5:00")
                        else -> tr("today, between 23:00 and 5:00", "dnes, medzi 23:00 a 5:00")
                    },
                )
            }
            if (!insights.noLateNight) {
                val max = insights.days.maxOf { it.insight?.lateNightMs ?: 0L }.coerceAtLeast(1L)
                Row(
                    Modifier.height(44.dp).clearAndSetSemantics {
                        contentDescription = tr("Late-night time per day, ${dayTitle(insights.days.first().day, today)} to today.", "Čas neskoro v noci po dňoch, ${dayTitle(insights.days.first().day, today)} až dnes.")
                    },
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    insights.days.forEach { day ->
                        val part = (day.insight?.lateNightMs ?: 0L).toFloat() / max
                        Box(
                            Modifier
                                .width(8.dp)
                                .height((44.dp * part).coerceAtLeast(6.dp))
                                .background(night.copy(alpha = if (day.day == today) 1f else 0.5f), RoundedCornerShape(4.dp)),
                        )
                    }
                }
            }
        }
    }
}

/** "31×": opens a day, or "<1×" where rounding would say none. */
internal fun opensADay(launches: Int, days: Int): String {
    val rate = launches.toDouble() / days.coerceAtLeast(1)
    return if (rate < 0.5) "<1×" else "${rate.roundHalfUp()}×"
}

/** The apps opened most, as their icons with opens a day; each opens the app's page. */
@Composable
private fun OpenedTile(insights: Insights, onOpenApp: (String) -> Unit) {
    val apps = insights.mostOpened.take(OPENED_APPS)
    Tile(Modifier.fillMaxWidth(), merged = false, info = Hints.opened()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(tr("Opened most, per day", "Najčastejšie otvárané, za deň"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                apps.forEach { app ->
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(MaterialTheme.shapes.medium)
                            .clickable(onClickLabel = tr("Open ${app.label}", "Otvoriť ${app.label}")) { onOpenApp(app.pkg) }
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        AppIcon(app.pkg, app.label, 48.dp)
                        Text(
                            opensADay(app.launches, insights.daysWithData),
                            Modifier.semantics { contentDescription = perDay(app.launches, insights.daysWithData) },
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                        Text(
                            app.label,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                // Fewer apps than places: keep each as wide as it would be in a full row.
                repeat(OPENED_APPS - apps.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

/** What changed for an app with a pause: an arrow, the minutes a day, and whose they are. */
@Composable
private fun PauseEffectTile(effect: PauseEffect) {
    val colors = MaterialTheme.colorScheme
    val minutes = pauseChangeMinutes(effect)
    val shown = if (minutes == 0L) (effect.afterMs / 60_000).roundHalfUp() * 60_000 else kotlin.math.abs(minutes) * 60_000
    Tile(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = pauseEffectLine(effect, ::spokenDuration) + tr(" A hint, not proof.", " Náznak, nie dôkaz.") }) {
        Row(Modifier.padding(18.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            when {
                minutes < 0 -> Badge(AppIcons.Less, Green)
                minutes > 0 -> Badge(AppIcons.More, Tint(colors.tertiary, colors.onTertiary))
                else -> Badge(AppIcons.Same, Tint(colors.secondaryContainer, colors.onSecondaryContainer))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                NumberAndLabel(
                    formatDuration(shown),
                    when {
                        minutes < 0 -> tr("less a day", "denne menej")
                        minutes > 0 -> tr("more a day", "denne viac")
                        else -> tr("a day, as before", "denne, ako predtým")
                    },
                )
                Caption(tr("${effect.label}, $EFFECT_DAYS days with the pause against $EFFECT_DAYS before. A hint, not proof.", "${effect.label}, $EFFECT_DAYS dní s pauzou oproti $EFFECT_DAYS dňom predtým. Náznak, nie dôkaz."))
            }
        }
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
    tr("$what per day from ${dayTitle(days.first().day, today)} to ${dayTitle(days.last().day, today)}: ", "$what po dňoch od ${dayTitle(days.first().day, today)} do ${dayTitle(days.last().day, today)}: ") +
        days.joinToString(", ") { d -> "${dayTitle(d.day, today)} ${d.insight?.let(value) ?: tr("no data", "bez údajov")}" }

/** Shared so the screen and its tests turn stored habits into local times the same way. */
internal fun DayHabits.toInsight(zone: java.time.ZoneId): DayInsight =
    toInsight { java.time.Instant.ofEpochMilli(it).atZone(zone).toLocalTime() }

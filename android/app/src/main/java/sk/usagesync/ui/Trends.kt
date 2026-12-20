package sk.usagesync.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import sk.usagesync.core.data.DatabaseKeyException
import sk.usagesync.core.tools.DailyTotals
import java.time.LocalDate
import kotlin.math.abs

/** Loading state shared by Trends and App detail: keeps old data on screen while reloading. */
internal sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Loaded<T>(val key: Any, val value: T) : Load<T>
    data class Failed(val message: String, val canRetry: Boolean) : Load<Nothing>
}

/** Runs [block] whenever [key] or [dataVersion] change; a reload of the same [key] keeps the old value. */
@Composable
internal fun <T> rememberLoad(key: Any, dataVersion: Int, block: suspend () -> T): Pair<Load<T>, () -> Unit> {
    var state by remember { mutableStateOf<Load<T>>(Load.Loading) }
    // Right after the key changes, until the effect runs, the old value must not show.
    val shown = state.let { if (it is Load.Loaded && it.key != key) Load.Loading else it }
    var retry by remember { mutableStateOf(0) }
    LaunchedEffect(key, dataVersion, retry) {
        val current = state
        if (current !is Load.Loaded || current.key != key) state = Load.Loading
        state = try {
            Load.Loaded(key, block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Load.Failed(loadErrorMessage(e), canRetry = e !is DatabaseKeyException)
        }
    }
    return shown to { retry++ }
}

@Composable
internal fun <T> LoadContent(load: Load<T>, retry: () -> Unit, content: @Composable (T) -> Unit) {
    when (load) {
        Load.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        is Load.Failed -> Message(load.message, action = {
            if (load.canRetry) OutlinedButton(onClick = retry) { Text(tr("Try again", "Skúsiť znova")) }
        })
        is Load.Loaded -> content(load.value)
    }
}

private fun periods() = listOf(1 to tr("Day", "Deň"), 7 to tr("7 days", "7 dní"), 30 to tr("30 days", "30 dní"))

/**
 * The daily average over the last 7 or 30 days, or one day by hour (today, or an earlier one
 * picked with the arrows), and the apps that took the most time.
 */
@Composable
fun TrendsScreen(
    source: UsageSource,
    dataVersion: Int,
    today: () -> LocalDate,
    /** Opens an app's detail on the given day: the one the list is about. */
    onOpenApp: (String, LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    var period by rememberSaveable { mutableStateOf(7) }
    // Days before today in the Day view; counted from today, so it follows midnight.
    var daysBack by rememberSaveable { mutableStateOf(0) }
    val now = today()
    val end = if (period == 1) now.minusDays(daysBack.toLong()) else now
    val (load, retry) = rememberLoad(end to period, dataVersion) { source.trend(end, period) }

    LazyColumn(
        modifier.padding(horizontal = 20.dp),
        state = rememberRestoredListState(loaded = load is Load.Loaded),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = LocalBottomSpace.current),
    ) {
        item(key = "title") {
            Column {
                BrandMark(Modifier.padding(bottom = 10.dp))
                Text(tr("Trends", "Trendy"), style = MaterialTheme.typography.headlineLarge)
            }
        }
        item(key = "period") { ChoicePills(periods(), period, onSelect = { period = it; daysBack = 0 }, modifier = Modifier.fillMaxWidth()) }
        if (period == 1) item(key = "day") { DayStepper(end, now, onPrevious = { daysBack++ }, onNext = { daysBack = (daysBack - 1).coerceAtLeast(0) }) }
        when (load) {
            Load.Loading -> item(key = "loading") { LoadingBody() }
            is Load.Failed -> item(key = "failed") {
                MessageBody(load.message, action = {
                    if (load.canRetry) OutlinedButton(onClick = retry) { Text(tr("Try again", "Skúsiť znova")) }
                })
            }
            is Load.Loaded -> {
                val trend = load.value
                item(key = "chart") { TrendCard(trend, now) }
                if (trend.top.apps.isNotEmpty()) {
                    item(key = "apps") {
                        HintTitle(
                            if (trend.days.size == 1) {
                                when (end) {
                                    now -> tr("Top apps today", "Top aplikácie dnes")
                                    now.minusDays(1) -> tr("Top apps yesterday", "Top aplikácie včera")
                                    else -> tr("Top apps, ${dayTitle(end, now)}", "Top aplikácie, ${dayTitle(end, now)}")
                                }
                            } else tr("Top apps, last ${trend.days.size} days", "Top aplikácie, posledných ${trend.days.size} dní"),
                            Hints.trendTopApps(),
                            Modifier.padding(top = 4.dp),
                        )
                    }
                    items(trend.top.apps, key = { "app:" + it.pkg }) {
                        AppRow(it, top = trend.top.apps.first().foregroundMs, onClick = { onOpenApp(it.pkg, end) })
                    }
                }
            }
        }
    }
}

@Composable
private fun TrendCard(trend: Trend, today: LocalDate) {
    val colors = MaterialTheme.colorScheme
    val oneDay = trend.days.size == 1
    val day = trend.days.last()
    // A total of one day, or the average of several.
    val main = if (oneDay) trend.totals.days.single().foregroundMs else trend.totals.averageMs?.toLong()
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = colors.surfaceContainer) {
        Column(
            Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            HintTitle(
                when {
                    !oneDay -> tr("Daily average", "Denný priemer")
                    day == today -> tr("Today so far", "Dnes zatiaľ")
                    else -> tr("Screen time", "Čas na obrazovke")
                },
                if (!oneDay) Hints.trendAverage() else if (day == today) Hints.trendDay() else Hints.trendPastDay(),
                style = MaterialTheme.typography.titleSmall,
                color = colors.onSurfaceVariant,
            )
            Text(
                main?.let(::formatDuration) ?: if (oneDay && day != today) tr("No data for this day", "Za tento deň nie sú údaje") else tr("No data yet", "Zatiaľ bez údajov"),
                modifier = Modifier.semantics { if (main != null) contentDescription = spokenDuration(main) },
                style = MaterialTheme.typography.displayMedium,
                autoSize = TextAutoSize.StepBased(minFontSize = 24.sp, maxFontSize = 52.sp),
                maxLines = 1,
            )
            // The comparison when there is one: it says more than the period's total.
            fun summary(format: (Long) -> String) =
                if (oneDay) {
                    daySubtitle(day, today) +
                        if (day != today && trend.totals.days.single().partial) tr(" · only part of the day was collected", " · zachytená len časť dňa") else ""
                }
                else trendTakeaway(trend.totals, trend.previousAverageMs, format)
                    ?: format(trend.top.totalMs) + tr(" in total, ${dayTitle(trend.days.first(), today)} to today", " spolu, ${dayTitle(trend.days.first(), today)} až dnes")
            Text(
                summary(::formatDuration),
                Modifier.semantics { contentDescription = summary(::spokenDuration) },
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
            if (!oneDay) {
                DailyBars(
                    days = trend.days,
                    values = trend.totals.days.map { it.foregroundMs },
                    averageMs = trend.totals.averageMs,
                    today = today,
                    modifier = Modifier.padding(top = 12.dp),
                )
                if (lightAndHeavy(trend.totals, today) != null) {
                    Text(
                        lightAndHeavy(trend.totals, today, ::formatDuration).orEmpty(),
                        Modifier.padding(top = 8.dp).semantics {
                            contentDescription = lightAndHeavy(trend.totals, today, ::spokenDuration).orEmpty()
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            } else if (trend.hours.isNotEmpty()) {
                HourBars(trend.hours, Modifier.padding(top = 12.dp))
            }
        }
    }
}

/** Differences under this many minutes a day read as the same. */
private const val SAME_MINUTES = 5

/**
 * "22m a day less than the 7 days before": the period's daily average against the average of
 * the days just before. Null when either has too few whole days to say.
 */
internal fun trendTakeaway(totals: DailyTotals, previousAverageMs: Double?, format: (Long) -> String = ::formatDuration): String? {
    val average = totals.steadyAverageMs() ?: return null
    if (previousAverageMs == null) return null
    val minutes = (average / 60_000).roundHalfUp() - (previousAverageMs / 60_000).roundHalfUp()
    val before = tr("the ${totals.days.size} days before", "predchádzajúcich ${totals.days.size} dní")
    return when {
        abs(minutes) < SAME_MINUTES -> tr("About the same as $before", "Približne rovnako ako $before")
        minutes < 0 -> format(-minutes * 60_000) + tr(" a day less than $before", " denne menej ako $before")
        else -> format(minutes * 60_000) + tr(" a day more than $before", " denne viac ako $before")
    }
}

/**
 * "Lightest day: Tue 8 Dec, 1h 20m. Heaviest: Sat 5 Dec, 5h 02m." Whole days only, so a day
 * that isn't over can't be the lightest. Null when there are too few of them or all are equal.
 */
internal fun lightAndHeavy(totals: DailyTotals, today: LocalDate, format: (Long) -> String = ::formatDuration): String? {
    val whole = totals.days.filter { !it.partial && it.foregroundMs != null }
    if (whole.size < MIN_DAYS_FOR_USUAL) return null
    val light = whole.minBy { it.foregroundMs!! }
    val heavy = whole.maxBy { it.foregroundMs!! }
    if (light.foregroundMs == heavy.foregroundMs) return null
    return tr("Lightest day: ", "Najľahší deň: ") + "${dayTitle(light.day, today)}, ${format(light.foregroundMs!!)}. " +
        tr("Heaviest: ", "Najťažší: ") + "${dayTitle(heavy.day, today)}, ${format(heavy.foregroundMs!!)}."
}

/**
 * The Day view's day, with arrows to the day before and after; never past [today]. The arrows
 * count days rather than set a date, so two quick taps move two days.
 */
@Composable
private fun DayStepper(day: LocalDate, today: LocalDate, onPrevious: () -> Unit, onNext: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onPrevious) { Icon(AppIcons.Previous, contentDescription = tr("Previous day", "Predchádzajúci deň")) }
        Text(
            dayTitle(day, today),
            Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        IconButton(onClick = onNext, enabled = day < today) {
            Icon(AppIcons.Next, contentDescription = tr("Next day", "Nasledujúci deň"))
        }
    }
}

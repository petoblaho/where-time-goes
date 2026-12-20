package sk.usagesync.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import sk.usagesync.core.data.DatabaseKeyException
import java.time.LocalDate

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
            if (load.canRetry) OutlinedButton(onClick = retry) { Text("Try again") }
        })
        is Load.Loaded -> content(load.value)
    }
}

private val PERIODS = listOf(1 to "Day", 7 to "7 days", 30 to "30 days")

/** The daily average over the last 7 or 30 days, or today by hour, and the apps that took the most time. */
@Composable
fun TrendsScreen(
    source: UsageSource,
    dataVersion: Int,
    today: () -> LocalDate,
    onOpenApp: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var period by rememberSaveable { mutableStateOf(7) }
    val end = today()
    val (load, retry) = rememberLoad(end to period, dataVersion) { source.trend(end, period) }

    LazyColumn(
        modifier.padding(horizontal = 20.dp),
        state = rememberRestoredListState(loaded = load is Load.Loaded),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = LocalBottomSpace.current),
    ) {
        item(key = "title") { Text("Trends", style = MaterialTheme.typography.headlineLarge) }
        item(key = "period") { PeriodPicker(period, onPeriod = { period = it }) }
        when (load) {
            Load.Loading -> item(key = "loading") { LoadingBody() }
            is Load.Failed -> item(key = "failed") {
                MessageBody(load.message, action = {
                    if (load.canRetry) OutlinedButton(onClick = retry) { Text("Try again") }
                })
            }
            is Load.Loaded -> {
                val trend = load.value
                item(key = "chart") { TrendCard(trend, end) }
                if (trend.top.apps.isNotEmpty()) {
                    item(key = "apps") {
                        Text(
                            if (trend.days.size == 1) "Top apps today" else "Top apps, last ${trend.days.size} days",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    items(trend.top.apps, key = { "app:" + it.pkg }) {
                        AppRow(it, top = trend.top.apps.first().foregroundMs, onClick = { onOpenApp(it.pkg) })
                    }
                }
            }
        }
    }
}

/** Connected buttons; the chosen one is a full pill. */
@Composable
private fun PeriodPicker(period: Int, onPeriod: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        PERIODS.forEachIndexed { i, (days, label) ->
            val selected = days == period
            val start = if (selected || i == 0) 24.dp else 8.dp
            val end = if (selected || i == PERIODS.lastIndex) 24.dp else 8.dp
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(topStart = start, bottomStart = start, topEnd = end, bottomEnd = end))
                    .background(if (selected) colors.primary else colors.surfaceContainer)
                    .selectable(selected = selected, role = Role.RadioButton, onClick = { onPeriod(days) })
                    .heightIn(min = 48.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (selected) colors.onPrimary else colors.onSurface,
                )
            }
        }
    }
}

@Composable
private fun TrendCard(trend: Trend, today: LocalDate) {
    val colors = MaterialTheme.colorScheme
    val oneDay = trend.days.size == 1
    // A total of one day, or the average of several.
    val main = if (oneDay) trend.totals.days.single().foregroundMs else trend.totals.averageMs?.toLong()
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = colors.surfaceContainer) {
        Column(
            Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                if (oneDay) "Today so far" else "Daily average",
                style = MaterialTheme.typography.titleSmall,
                color = colors.onSurfaceVariant,
            )
            Text(
                main?.let(::formatDuration) ?: "No data yet",
                modifier = Modifier.semantics { if (main != null) contentDescription = spokenDuration(main) },
                style = MaterialTheme.typography.displayMedium,
                autoSize = TextAutoSize.StepBased(minFontSize = 24.sp, maxFontSize = 52.sp),
                maxLines = 1,
            )
            fun summary(format: (Long) -> String) =
                if (oneDay) daySubtitle(today, today)
                else "${format(trend.top.totalMs)} in total, ${dayTitle(trend.days.first(), today)} to today"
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
            } else if (trend.hours.isNotEmpty()) {
                HourBars(trend.hours, Modifier.padding(top = 12.dp))
            }
        }
    }
}

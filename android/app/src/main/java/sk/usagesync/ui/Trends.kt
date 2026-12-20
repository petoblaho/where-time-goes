package sk.usagesync.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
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

private val PERIODS = listOf(7, 30)

/** Daily totals over the last 7 or 30 days, and the apps that took the most time. */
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

    Column16(modifier) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            PERIODS.forEachIndexed { i, days ->
                SegmentedButton(
                    selected = period == days,
                    onClick = { period = days },
                    shape = SegmentedButtonDefaults.itemShape(i, PERIODS.size),
                ) { Text("$days days") }
            }
        }
        LoadContent(load, retry) { trend ->
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = LocalBottomSpace.current),
            ) {
                item {
                    val avg = trend.totals.averageMs
                    Text(
                        if (avg == null) "No data yet" else "${formatDuration(avg.toLong())} a day",
                        style = MaterialTheme.typography.headlineMedium,
                        modifier = Modifier.padding(top = 12.dp).semantics {
                            if (avg != null) contentDescription = "${spokenDuration(avg.toLong())} a day"
                        },
                    )
                    Text(
                        "Average over the days with data · ${formatDuration(trend.top.totalMs)} in total",
                        Modifier.semantics {
                            contentDescription = "Average over the days with data, ${spokenDuration(trend.top.totalMs)} in total"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                item {
                    DailyBars(
                        days = trend.days,
                        values = trend.totals.days.map { it.foregroundMs },
                        averageMs = trend.totals.averageMs,
                        today = end,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
                if (trend.top.apps.isNotEmpty()) {
                    item { Text("Top apps", style = MaterialTheme.typography.titleMedium) }
                    items(trend.top.apps, key = { it.pkg }) {
                        AppRow(it, top = trend.top.apps.first().foregroundMs, onClick = { onOpenApp(it.pkg) })
                    }
                }
            }
        }
    }
}

/** One app's 30 days up to [end]. */
@Composable
fun AppDetailScreen(
    pkg: String,
    end: LocalDate,
    source: UsageSource,
    dataVersion: Int,
    onBack: () -> Unit,
    today: () -> LocalDate,
    modifier: Modifier = Modifier,
) {
    val (load, retry) = rememberLoad(Triple(pkg, end, DETAIL_DAYS), dataVersion) { source.appHistory(pkg, end, DETAIL_DAYS) }

    Column16(modifier) {
        Row(
            Modifier.padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledIconButton(
                onClick = onBack,
                modifier = Modifier.size(48.dp),
                shape = CircleShape,
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
            ) { Icon(AppIcons.Back, contentDescription = "Back") }
            Text("App detail", style = MaterialTheme.typography.headlineSmall)
        }
        LoadContent(load, retry) { h ->
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(top = 12.dp, bottom = LocalBottomSpace.current),
            ) {
                item {
                    Text(h.label, style = MaterialTheme.typography.headlineMedium)
                    fun summary(format: (Long) -> String) =
                        "${dayTitle(h.days.first(), today())} to ${dayTitle(h.days.last(), today()).replaceFirstChar { it.lowercase() }}: ${format(h.totalMs)}, ${h.totalLaunches} launches" +
                            (h.averageMs?.let { " · ${format(it.toLong())} a day" } ?: "")
                    Text(
                        summary(::formatDuration),
                        Modifier.semantics { contentDescription = summary(::spokenDuration) },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                item {
                    DailyBars(h.days, h.values, h.averageMs, today(), Modifier.padding(vertical = 8.dp))
                }
                if (h.totalMs == 0L) {
                    item { Text("Not used in this period.", style = MaterialTheme.typography.bodyLarge) }
                }
            }
        }
    }
}

internal const val DETAIL_DAYS = 30

@Composable
private fun Column16(modifier: Modifier, content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.Column(modifier.padding(horizontal = 16.dp)) { content() }
}

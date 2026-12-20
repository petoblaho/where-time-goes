package sk.usagesync.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import sk.usagesync.core.data.DatabaseKeyException
import sk.usagesync.core.tools.RankedApp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

private sealed interface DayState {
    data object Loading : DayState
    data class Loaded(val day: LocalDate, val includeSystem: Boolean, val usage: DayUsage) : DayState
    data class Failed(val message: String, val canRetry: Boolean) : DayState
}

/**
 * Per-app time for one day, newest day first. [dataVersion] changes after every collection,
 * so the screen reloads when new data arrives.
 */
@Composable
fun TodayScreen(
    source: UsageSource,
    dataVersion: Int,
    collectStatus: String?,
    onCollect: () -> Unit,
    today: () -> LocalDate,
    onOpenApp: (pkg: String, day: LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    // null follows the current date, so an app left open over midnight moves on to the new day.
    var pinnedDay by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    val currentDay = today()
    val day = pinnedDay ?: currentDay
    var includeSystem by rememberSaveable { mutableStateOf(false) }
    var retry by remember { mutableStateOf(0) }
    var state by remember { mutableStateOf<DayState>(DayState.Loading) }

    LaunchedEffect(day, includeSystem, dataVersion, retry) {
        // A reload of the same view (after a collection) keeps the list on screen meanwhile.
        val current = state
        if (current !is DayState.Loaded || current.day != day || current.includeSystem != includeSystem) {
            state = DayState.Loading
        }
        state = try {
            DayState.Loaded(day, includeSystem, source.day(day, includeSystem))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DayState.Failed(loadErrorMessage(e), canRetry = e !is DatabaseKeyException)
        }
    }

    Column(modifier.padding(horizontal = 16.dp)) {
        DayPicker(day, currentDay, onDay = { pinnedDay = it.takeIf { d -> d != currentDay } })
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = includeSystem,
                onClick = { includeSystem = !includeSystem },
                label = { Text("Include system apps") },
            )
            TextButton(onClick = onCollect) { Text("Collect now") }
        }
        if (collectStatus != null) {
            Text(collectStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        when (val s = state) {
            DayState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            is DayState.Failed -> Message(
                s.message,
                action = { if (s.canRetry) OutlinedButton(onClick = { retry++ }) { Text("Try again") } },
            )
            is DayState.Loaded -> DayContent(s.usage, currentDay, onOpenApp = { onOpenApp(it, s.day) })
        }
    }
}

@Composable
private fun DayPicker(day: LocalDate, today: LocalDate, onDay: (LocalDate) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { onDay(day.minusDays(1)) }, modifier = Modifier.semantics { contentDescription = "Previous day" }) {
            Text("◀")
        }
        Text(
            dayTitle(day, today),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        TextButton(
            onClick = { onDay(day.plusDays(1)) },
            enabled = day < today,
            modifier = Modifier.semantics { contentDescription = "Next day" },
        ) { Text("▶") }
    }
}

@Composable
private fun DayContent(usage: DayUsage, today: LocalDate, onOpenApp: (String) -> Unit) {
    val apps = usage.apps
    if (!usage.hasData && usage.updatedAt != null) {
        Message("No data stored for this day.")
        return
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
        Text(
            formatDuration(apps.totalMs),
            style = MaterialTheme.typography.displaySmall,
        )
        Text(
            "${apps.totalLaunches} launches" + (usage.updatedAt?.let { " · updated ${formatUpdated(it, today)}" } ?: ""),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (apps.apps.isEmpty()) {
        Message(
            if (usage.updatedAt == null) {
                "Nothing collected yet. Usage is collected when you open the app and about every 6 hours."
            } else {
                "No app use recorded for this day."
            },
        )
        return
    }
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = LocalBottomSpace.current),
    ) {
        items(apps.apps, key = { it.pkg }) { AppRow(it, top = apps.apps.first().foregroundMs, onClick = { onOpenApp(it.pkg) }) }
    }
}

@Composable
internal fun AppRow(app: RankedApp, top: Long, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClickLabel = "Open ${app.label}", onClick = onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                app.label,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(formatDuration(app.foregroundMs), style = MaterialTheme.typography.bodyLarge)
        }
        // Bar length relative to the day's top app, so the list reads like a chart.
        LinearProgressIndicator(
            progress = { if (top > 0) app.foregroundMs.toFloat() / top else 0f },
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            drawStopIndicator = {},
        )
        Text(
            "${app.launches} launches · ${(app.share * 100).roundHalfUp()} %",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun Message(text: String, action: @Composable () -> Unit = {}) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = LocalBottomSpace.current).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        action()
    }
}

/** The message for a failed load; a lost key gets its own, since retrying can't fix it. */
internal fun loadErrorMessage(e: Exception): String =
    if (e is DatabaseKeyException) {
        "The key of the usage database is no longer available, for example after the " +
            "screen lock was removed, so the stored history can't be read."
    } else {
        "Couldn't read the usage database: ${e.message ?: e.javaClass.simpleName}"
    }

internal fun Double.roundHalfUp(): Long = Math.floor(this + 0.5).toLong()

/** Whole minutes, rounded half up as in docs/tools.md: "0 min", "42 min", "1 h 5 min". */
internal fun formatDuration(ms: Long): String {
    val minutes = (ms + 30_000) / 60_000
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h == 0L -> "$m min"
        m == 0L -> "$h h"
        else -> "$h h $m min"
    }
}

internal fun dayTitle(day: LocalDate, today: LocalDate, locale: Locale = Locale.getDefault()): String = when (day) {
    today -> "Today"
    today.minusDays(1) -> "Yesterday"
    else -> day.format(DateTimeFormatter.ofPattern("EEE d MMM", locale))
}

/** "10:42" today, "yesterday 22:10", or "8 Dec 10:02", so an old collection doesn't look fresh. */
internal fun formatUpdated(
    epochMs: Long,
    today: LocalDate,
    zone: ZoneId = ZoneId.systemDefault(),
    locale: Locale = Locale.getDefault(),
): String {
    val at = Instant.ofEpochMilli(epochMs).atZone(zone)
    val time = at.toLocalTime().format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale))
    return when (at.toLocalDate()) {
        today -> time
        today.minusDays(1) -> "yesterday $time"
        else -> at.format(DateTimeFormatter.ofPattern("d MMM", locale)) + " $time"
    }
}

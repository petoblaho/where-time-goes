package sk.usagesync.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import sk.usagesync.core.data.HistorySettings
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.concurrent.TimeUnit

private val KEEP_CHOICES = listOf(null to "Forever", 365 to "365 days", 90 to "90 days", 30 to "30 days")

/** A step that deletes stored history, waiting for the user's yes. */
private class PendingDelete(val message: String, val run: suspend () -> Unit)

/**
 * What history to keep and for how long. A change that deletes something is made only after a
 * confirmation that says what goes. [onChanged] runs after a change was saved or days were
 * deleted.
 */
@Composable
internal fun HistorySection(source: UsageSource, today: () -> LocalDate, onChanged: () -> Unit) {
    var current by remember { mutableStateOf<HistorySettings?>(null) }
    var pending by remember { mutableStateOf<PendingDelete?>(null) }
    // First and last day to offer. Saved, so that rotating the phone doesn't close the picker.
    var picking by rememberSaveable { mutableStateOf<Pair<LocalDate, LocalDate>?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun run(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        note = null
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = loadErrorMessage(e)
            } finally {
                busy = false
            }
        }
    }

    suspend fun save(settings: HistorySettings) {
        try {
            source.changeHistory(settings)
        } finally {
            // The settings may be saved even when deleting failed, so show what is stored.
            current = source.history()
        }
        onChanged()
    }

    LaunchedEffect(Unit) { run { current = source.history() } }

    val shown = current
    if (shown != null) {
        val rows = KEEP_CHOICES.size + 2
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            KEEP_CHOICES.forEachIndexed { i, (days, label) ->
                val selected = shown.keepDays == days
                GroupRow(
                    label,
                    groupShape(i, rows),
                    detail = if (days == null) "Keep everything. About 5 MB a year." else "Deletes older days automatically",
                    highlighted = selected,
                    control = Modifier.selectable(selected = selected, enabled = !busy, role = Role.RadioButton) {
                        val next = shown.copy(keepDays = days)
                        if (next != shown) run {
                            val lost = source.daysToDelete(next)
                            if (lost == 0) save(next) else pending = PendingDelete(
                                "This deletes ${storedDays(lost)} older than $days days. They can't be brought back.",
                            ) { save(next) }
                        }
                    },
                ) { RadioButton(selected = selected, onClick = null, enabled = !busy) }
            }
        }
        GroupRow(
            "Store time per hour",
            groupShape(rows - 2, rows),
            detail = "For the chart of the day and when your phone day starts and ends. Daily totals are always stored.",
            control = Modifier.toggleable(value = shown.keepHours, enabled = !busy, role = Role.Switch) { on ->
                val next = shown.copy(keepHours = on)
                if (on) run { save(next) } else pending = PendingDelete(
                    "This deletes the stored time per hour and the times of first, last and late-night use. Daily totals stay. The times can't be brought back.",
                ) { save(next) }
            },
        ) { Switch(checked = shown.keepHours, onCheckedChange = null, enabled = !busy) }
        GroupRow(
            "Delete before a date",
            groupShape(rows - 1, rows),
            detail = note ?: "Deletes once, the setting above stays. The last ${HistorySettings.ALWAYS_KEPT_DAYS} days always stay.",
            control = Modifier.clickable(enabled = !busy, onClickLabel = "Pick a day", role = Role.Button) {
                run {
                    val first = source.settings().oldestDay?.plusDays(1)
                    val last = HistorySettings.latestCutoff(today())
                    if (first == null || first > last) note = "Nothing is old enough to delete yet." else picking = first to last
                }
            },
        ) { Icon(AppIcons.Delete, contentDescription = null, Modifier.size(20.dp)) }
        Text(
            "Android itself keeps detailed usage for about a week only, so history deleted here can't be collected again.",
            Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    error?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }

    picking?.let { (first, last) ->
        DayPicker(first..last, onDismiss = { picking = null }) { day ->
            picking = null
            run {
                val lost = source.daysBefore(day)
                val date = day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG))
                pending = PendingDelete("This deletes ${storedDays(lost)} before $date. They can't be brought back.") {
                    source.deleteBefore(day)
                    onChanged()
                }
            }
        }
    }

    pending?.let { delete ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Delete history?") },
            text = { Text(delete.message) },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    run(delete.run)
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } },
        )
    }
}

private fun storedDays(count: Int) = if (count == 1) "1 stored day" else "$count stored days"

/** Asks for the first day to keep, one of [days]. Nothing is chosen at first, on purpose. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DayPicker(days: ClosedRange<LocalDate>, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(
        initialDisplayedMonthMillis = days.endInclusive.toPickerMillis(),
        yearRange = days.start.year..days.endInclusive.year,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = fromPickerMillis(utcTimeMillis) in days
        },
    )
    val picked = state.selectedDateMillis?.let(::fromPickerMillis)
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = { picked?.let(onPick) }, enabled = picked != null) { Text("Next") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) {
        DatePicker(
            state,
            Modifier.verticalScroll(rememberScrollState()),
            title = { Text("Delete days before", Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp)) },
            showModeToggle = false,
        )
    }
}

// The date picker speaks in UTC midnights, whatever the phone's time zone is.
private fun LocalDate.toPickerMillis() = TimeUnit.DAYS.toMillis(toEpochDay())
private fun fromPickerMillis(ms: Long): LocalDate = LocalDate.ofEpochDay(TimeUnit.MILLISECONDS.toDays(ms))

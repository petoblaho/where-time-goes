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

private fun keepChoices() = listOf(null to tr("Forever", "Navždy"), 365 to tr("365 days", "365 dní"), 90 to tr("90 days", "90 dní"), 30 to tr("30 days", "30 dní"))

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
        val rows = keepChoices().size + 2
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            keepChoices().forEachIndexed { i, (days, label) ->
                val selected = shown.keepDays == days
                GroupRow(
                    label,
                    groupShape(i, rows),
                    detail = if (days == null) tr("Keep everything. About 5 MB a year.", "Ponechať všetko. Približne 5 MB za rok.") else tr("Deletes older days automatically", "Staršie dni sa mažú automaticky"),
                    highlighted = selected,
                    control = Modifier.selectable(selected = selected, enabled = !busy, role = Role.RadioButton) {
                        val next = shown.copy(keepDays = days)
                        if (next != shown) run {
                            val lost = source.daysToDelete(next)
                            if (lost == 0) save(next) else pending = PendingDelete(
                                tr("This deletes ${storedDays(lost)} older than $days days. They can't be brought back.", "Zmaže sa ${storedDays(lost)} starších ako $days dní. Nedajú sa vrátiť."),
                            ) { save(next) }
                        }
                    },
                ) { RadioButton(selected = selected, onClick = null, enabled = !busy) }
            }
        }
        GroupRow(
            tr("Store time per hour", "Ukladať čas po hodinách"),
            groupShape(rows - 2, rows),
            detail = tr("For the chart of the day and when your phone day starts and ends. Daily totals are always stored.", "Pre graf dňa a pre to, kedy tvoj deň s telefónom začína a končí. Denné súčty sa ukladajú vždy."),
            control = Modifier.toggleable(value = shown.keepHours, enabled = !busy, role = Role.Switch) { on ->
                val next = shown.copy(keepHours = on)
                if (on) run { save(next) } else pending = PendingDelete(
                    tr(
                        "This deletes the stored time per hour and the times of first, last and late-night use. Daily totals stay. The times can't be brought back.",
                        "Zmaže sa uložený čas po hodinách a časy prvého, posledného a nočného používania. Denné súčty zostanú. Časy sa nedajú vrátiť.",
                    ),
                ) { save(next) }
            },
        ) { Switch(checked = shown.keepHours, onCheckedChange = null, enabled = !busy) }
        GroupRow(
            tr("Delete before a date", "Zmazať pred dátumom"),
            groupShape(rows - 1, rows),
            detail = note ?: tr(
                "Deletes once, the setting above stays. The last ${HistorySettings.ALWAYS_KEPT_DAYS} days always stay.",
                "Zmaže raz, nastavenie vyššie zostáva. Posledných ${HistorySettings.ALWAYS_KEPT_DAYS} dní zostane vždy.",
            ),
            control = Modifier.clickable(enabled = !busy, onClickLabel = tr("Pick a day", "Vybrať deň"), role = Role.Button) {
                run {
                    val first = source.settings().oldestDay?.plusDays(1)
                    val last = HistorySettings.latestCutoff(today())
                    if (first == null || first > last) note = tr("Nothing is old enough to delete yet.", "Zatiaľ nie je nič dosť staré na zmazanie.") else picking = first to last
                }
            },
        ) { Icon(AppIcons.Delete, contentDescription = null, Modifier.size(20.dp)) }
        Text(
            tr(
                "Android itself keeps detailed usage for about a week only, so history deleted here can't be collected again.",
                "Samotný Android drží podrobné používanie len asi týždeň, takže históriu zmazanú tu už nemožno znova zozbierať.",
            ),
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
                pending = PendingDelete(tr("This deletes ${storedDays(lost)} before $date. They can't be brought back.", "Zmaže sa ${storedDays(lost)} pred $date. Nedajú sa vrátiť.")) {
                    source.deleteBefore(day)
                    onChanged()
                }
            }
        }
    }

    pending?.let { delete ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(tr("Delete history?", "Zmazať históriu?")) },
            text = { Text(delete.message) },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    run(delete.run)
                }) { Text(tr("Delete", "Zmazať")) }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(tr("Cancel", "Zrušiť")) } },
        )
    }
}

private fun storedDays(count: Int) = "$count " + plural(count, "stored day", "stored days", "uložený deň", "uložené dni", "uložených dní")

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
            TextButton(onClick = { picked?.let(onPick) }, enabled = picked != null) { Text(tr("Next", "Ďalej")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel", "Zrušiť")) } },
    ) {
        DatePicker(
            state,
            Modifier.verticalScroll(rememberScrollState()),
            title = { Text(tr("Delete days before", "Zmazať dni pred"), Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp)) },
            showModeToggle = false,
        )
    }
}

// The date picker speaks in UTC midnights, whatever the phone's time zone is.
private fun LocalDate.toPickerMillis() = TimeUnit.DAYS.toMillis(toEpochDay())
private fun fromPickerMillis(ms: Long): LocalDate = LocalDate.ofEpochDay(TimeUnit.MILLISECONDS.toDays(ms))

package sk.usagesync.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import sk.usagesync.core.data.HistorySettings

private val KEEP_CHOICES = listOf(null to "Forever", 365 to "365 days", 90 to "90 days", 30 to "30 days")

/** A change that deletes stored history, waiting for the user's yes. */
private data class PendingChange(val settings: HistorySettings, val message: String)

/**
 * What history to keep and for how long. A change that deletes something is made only after a
 * confirmation that says what goes. [onChanged] runs after a change was saved.
 */
@Composable
internal fun HistorySection(source: UsageSource, onChanged: () -> Unit) {
    var current by remember { mutableStateOf<HistorySettings?>(null) }
    var pending by remember { mutableStateOf<PendingChange?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun run(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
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
        val rows = KEEP_CHOICES.size + 1
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            KEEP_CHOICES.forEachIndexed { i, (days, label) ->
                val selected = shown.keepDays == days
                GroupRow(
                    label,
                    groupShape(i, rows),
                    detail = if (days == null) "Keep everything. About 5 MB a year." else "Delete older days",
                    highlighted = selected,
                    control = Modifier.selectable(selected = selected, enabled = !busy, role = Role.RadioButton) {
                        val next = shown.copy(keepDays = days)
                        if (next != shown) run {
                            val lost = source.daysToDelete(next)
                            if (lost == 0) save(next) else pending = PendingChange(
                                next,
                                "This deletes ${if (lost == 1) "1 stored day" else "$lost stored days"} " +
                                    "older than $days days. They can't be brought back.",
                            )
                        }
                    },
                ) { RadioButton(selected = selected, onClick = null, enabled = !busy) }
            }
        }
        GroupRow(
            "Store time per hour",
            groupShape(rows - 1, rows),
            detail = "For the chart of the day and when your phone day starts and ends. Daily totals are always stored.",
            control = Modifier.toggleable(value = shown.keepHours, enabled = !busy, role = Role.Switch) { on ->
                val next = shown.copy(keepHours = on)
                if (on) run { save(next) } else pending = PendingChange(
                    next,
                    "This deletes the stored time per hour and the times of first, last and late-night use. Daily totals stay. The times can't be brought back.",
                )
            },
        ) { Switch(checked = shown.keepHours, onCheckedChange = null, enabled = !busy) }
        Text(
            "Android itself keeps detailed usage for about a week only, so history deleted here can't be collected again.",
            Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    error?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }

    pending?.let { change ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Delete history?") },
            text = { Text(change.message) },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    run { save(change.settings) }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } },
        )
    }
}

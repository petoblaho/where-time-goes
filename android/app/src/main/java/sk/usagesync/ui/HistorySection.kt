package sk.usagesync.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.Alignment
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
        Text("Keep history for", style = MaterialTheme.typography.bodyLarge)
        Column(Modifier.selectableGroup()) {
            KEEP_CHOICES.forEach { (days, label) ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .selectable(selected = shown.keepDays == days, enabled = !busy, role = Role.RadioButton) {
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
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = shown.keepDays == days, onClick = null, enabled = !busy)
                    Text(label, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .toggleable(value = shown.keepHours, enabled = !busy, role = Role.Switch) { on ->
                    val next = shown.copy(keepHours = on)
                    if (on) run { save(next) } else pending = PendingChange(
                        next,
                        "This deletes the stored time per hour. Daily totals stay. The hours can't be brought back.",
                    )
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Store time per hour", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Switch(checked = shown.keepHours, onCheckedChange = null, enabled = !busy)
        }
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

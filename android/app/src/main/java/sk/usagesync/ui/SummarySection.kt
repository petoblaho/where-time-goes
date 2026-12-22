package sk.usagesync.ui

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import sk.usagesync.summary.SummaryFile
import sk.usagesync.summary.SummaryState
import java.time.LocalDate

/**
 * The summary file for an AI assistant: off by default, switched on by picking where the file
 * goes. What it says can be read here before anything is written. [state] is held by the screen,
 * which also says where the data lives; [onChange] hands it the new one.
 */
@Composable
internal fun SummarySection(source: UsageSource, state: SummaryState, today: LocalDate, onChange: (SummaryState) -> Unit) {
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun run(failed: (Exception) -> String, block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = failed(e)
            } finally {
                busy = false
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(SummaryFile.MIME_TYPE)) { file ->
        if (file != null) {
            run({ tr("That place can't be used: the file couldn't be written. Try another app or folder.", "Toto miesto sa nedá použiť: súbor sa nepodarilo zapísať. Skús inú aplikáciu alebo priečinok.") }) {
                source.startSummary(file)
                onChange(source.summaryState())
            }
        }
    }

    GroupRow(
        tr("Write a summary file", "Zapisovať súbor so súhrnom"),
        groupShape(0, 2),
        icon = AppIcons.Cloud,
        detail = summaryDetail(state, today),
        control = Modifier.toggleable(value = state.on, enabled = !busy, role = Role.Switch) { on ->
            if (on) {
                error = null
                try {
                    picker.launch(SummaryFile.SUGGESTED_NAME)
                } catch (_: ActivityNotFoundException) {
                    error = tr("This phone has no file picker.", "Tento telefón nemá výber súborov.")
                }
            } else {
                run({ tr("Couldn't switch it off. Try again.", "Nepodarilo sa to vypnúť. Skús znova.") }) {
                    source.stopSummary()
                    onChange(source.summaryState())
                }
            }
        },
    ) { Switch(checked = state.on, onCheckedChange = null, enabled = !busy) }
    GroupRow(
        tr("See what it says", "Pozrieť, čo v ňom je"),
        groupShape(1, 2),
        detail = tr("The exact text, with today's numbers left out.", "Presný text. Dnešné čísla v ňom nie sú."),
        control = Modifier.clickable(enabled = !busy, role = Role.Button) {
            run(::loadErrorMessage) { preview = source.summaryText() }
        },
    ) { Icon(AppIcons.Next, contentDescription = null, Modifier.size(20.dp)) }
    Text(
        tr(
            "The app you save it in uploads the file, so its cloud can read it, and so can an assistant you let into that cloud. Switching this off stops the updates; delete the file in that app.",
            "Súbor nahrá aplikácia, do ktorej ho uložíš, takže ho môže čítať jej cloud aj asistent, ktorému doň dáš prístup. Vypnutím sa súbor prestane aktualizovať; zmažeš ho v tej aplikácii.",
        ),
        Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    error?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }

    preview?.let { text ->
        AlertDialog(
            onDismissRequest = { preview = null },
            title = { Text(tr("Summary file", "Súbor so súhrnom")) },
            text = { Text(text, Modifier.verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodySmall) },
            confirmButton = { TextButton(onClick = { preview = null }) { Text(tr("Close", "Zavrieť")) } },
        )
    }
}

/** Off: what it is for. On: where the file is and when it was last written, or that it fails. */
internal fun summaryDetail(state: SummaryState, today: LocalDate): String {
    if (!state.on) {
        return tr(
            "Yesterday and the last 7 days for an assistant such as Claude: screen time, app names, pickups, longest sessions, and when you first, last and late at night used the phone. Saved to Google Drive or another app you pick.",
            "Včerajšok a posledných 7 dní pre asistenta, ako je Claude: čas s telefónom, názvy aplikácií, zdvihnutia, najdlhšie použitia a kedy telefón používaš prvý raz, naposledy a neskoro v noci. Uloží sa na Disk Google alebo do inej aplikácie, ktorú si vyberieš.",
        )
    }
    val file = listOfNotNull(state.fileName, state.place).joinToString(", ").ifEmpty { tr("The file you picked", "Vybraný súbor") }
    val written = state.writtenAt?.let { formatUpdated(it, today) } ?: tr("never", "nikdy")
    return if (state.failing) {
        tr(
            "$file. The last update failed; last written: $written. It is tried again by itself. If it keeps failing, switch this off and on and pick a new file.",
            "$file. Posledná aktualizácia zlyhala; naposledy zapísané: $written. Skúsi sa znova sama. Ak bude zlyhávať, vypni to, zapni a vyber nový súbor.",
        )
    } else {
        tr("$file. Last written: $written. Updated a few times a day.", "$file. Naposledy zapísané: $written. Aktualizuje sa niekoľkokrát denne.")
    }
}

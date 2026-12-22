package sk.usagesync.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import sk.usagesync.core.data.PauseMode
import sk.usagesync.core.data.PausePreferences
import sk.usagesync.core.data.PauseRule
import java.time.LocalDate

/** The choices of when a pause comes, each one tap: a mode, and for the daily limit its minutes. */
internal fun pauseChoices(): List<Pair<String, (String) -> PauseRule>> = listOf(
    tr("When it matters", "Keď na tom záleží") to { pkg -> PauseRule(pkg, PauseMode.WHEN_IT_MATTERS) },
    tr("Every time", "Zakaždým") to { pkg -> PauseRule(pkg, PauseMode.EVERY_TIME) },
    tr("After ${formatDuration(15 * 60_000L)} a day", "Po ${formatDuration(15 * 60_000L)} denne") to { pkg -> PauseRule(pkg, PauseMode.AFTER_LIMIT, 15) },
    tr("After ${formatDuration(30 * 60_000L)} a day", "Po ${formatDuration(30 * 60_000L)} denne") to { pkg -> PauseRule(pkg, PauseMode.AFTER_LIMIT, 30) },
    tr("After ${formatDuration(60 * 60_000L)} a day", "Po ${formatDuration(60 * 60_000L)} denne") to { pkg -> PauseRule(pkg, PauseMode.AFTER_LIMIT, 60) },
)

/** What the chosen mode does, in one line under the app. */
internal fun pauseDetail(rule: PauseRule): String = when (rule.mode) {
    PauseMode.WHEN_IT_MATTERS -> tr(
        "A card late at night, in its usually long hours, and past a usual day's opens.",
        "Karta neskoro v noci, v jej obvykle dlhých hodinách a po obvyklom počte otvorení za deň.",
    )
    PauseMode.EVERY_TIME -> tr("A card every time it opens.", "Karta pri každom otvorení.")
    PauseMode.AFTER_LIMIT -> tr(
        "A card once it has had ${formatDuration(rule.limitMinutes * 60_000L)} today.",
        "Karta, keď už dnes mala ${formatDuration(rule.limitMinutes * 60_000L)}.",
    )
}

/** "Off", "3 s": a choice of how long the card waits before its buttons. */
internal fun waitLabel(seconds: Int): String = if (seconds == 0) tr("Off", "Vypnuté") else "$seconds s"

/** A rule made elsewhere with other minutes still shows as chosen nowhere, and keeps working. */
private fun PauseRule.sameChoice(other: PauseRule) =
    mode == other.mode && (mode != PauseMode.AFTER_LIMIT || limitMinutes == other.limitMinutes)

/**
 * Pause before opening: a switch per app, off for all until the person turns one on, and one
 * row of choices for when the card comes. [refresh] changes when the screen comes back from
 * the system settings, where "Appear on top" is granted.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PauseSection(source: UsageSource, today: LocalDate, refresh: Int, onOpenOverlaySettings: () -> Unit) {
    var changes by remember { mutableStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    val (load, _) = rememberLoad("pause", refresh + changes) { source.pauseSetup(today) }
    val scope = rememberCoroutineScope()
    fun change(block: suspend () -> Unit) {
        scope.launch {
            error = try {
                block()
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.message ?: tr("Couldn't save that.", "Nepodarilo sa to uložiť.")
            }
            changes++
        }
    }

    Text(
        tr(
            "Before an app you choose opens, a card says what it usually takes you, with Not now and Open. Off until you switch an app on.",
            "Pred otvorením aplikácie, ktorú si vyberieš, karta povie, koľko ti obvykle zaberie, s tlačidlami Teraz nie a Otvoriť. Vypnuté, kým aplikáciu nezapneš.",
        ),
        Modifier.padding(horizontal = 4.dp).padding(bottom = 6.dp),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    when (load) {
        Load.Loading -> GroupRow(tr("Loading…", "Načítava sa…"), groupShape(0, 1))
        is Load.Failed -> Text(load.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        is Load.Loaded -> {
            val setup = load.value
            if (setup.apps.isEmpty()) {
                GroupRow(
                    tr("No apps yet", "Zatiaľ žiadne aplikácie"), groupShape(0, 1),
                    detail = tr("The apps you open most show up here after the first collection.", "Aplikácie, ktoré otváraš najčastejšie, sa tu ukážu po prvom zbere."),
                )
            }
            if (!setup.canShow && setup.apps.any { it.rule != null }) {
                GroupRow(
                    tr("Allow \"Appear on top\"", "Povoliť \"Zobrazovať cez iné aplikácie\""), groupShape(0, 1), highlighted = true,
                    detail = tr(
                        "Needed once, so the card can open over another app. Opens the system settings.",
                        "Treba raz, aby sa karta mohla otvoriť cez inú aplikáciu. Otvorí systémové nastavenia.",
                    ),
                    control = Modifier.clickable(onClickLabel = tr("Open the system settings", "Otvoriť systémové nastavenia"), role = Role.Button, onClick = onOpenOverlaySettings),
                )
            }
            setup.apps.forEachIndexed { i, app ->
                val rule = app.rule
                GroupRow(
                    app.label, groupShape(i, setup.apps.size),
                    detail = rule?.let(::pauseDetail),
                    leading = { AppIcon(app.pkg, app.label, 32.dp) },
                    control = Modifier.toggleable(
                        value = rule != null,
                        role = Role.Switch,
                        onValueChange = { on -> change { if (on) source.savePause(PauseRule(app.pkg)) else source.removePause(app.pkg) } },
                    ),
                ) { Switch(checked = rule != null, onCheckedChange = null) }
                if (rule != null) {
                    FlowRow(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pauseChoices().forEach { (label, make) ->
                            val choice = make(app.pkg)
                            FilterChip(
                                selected = rule.sameChoice(choice),
                                onClick = { change { source.savePause(choice) } },
                                label = { Text(label) },
                            )
                        }
                    }
                }
            }
            if (setup.apps.any { it.rule != null }) {
                Text(
                    tr("Wait before the buttons", "Čakanie pred tlačidlami"),
                    Modifier.padding(horizontal = 4.dp).padding(top = 10.dp),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    tr(
                        "The card covers the whole screen and counts down first. Not now and Open appear after.",
                        "Karta zakryje celú obrazovku a najprv odpočítava. Teraz nie a Otvoriť sa objavia potom.",
                    ),
                    Modifier.padding(horizontal = 4.dp).padding(bottom = 6.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ChoicePills(
                    options = PausePreferences.WAIT_CHOICES.map { it to waitLabel(it) },
                    selected = setup.waitSeconds,
                    onSelect = { seconds -> change { source.savePauseWait(seconds) } },
                    modifier = Modifier.fillMaxWidth(),
                )
                // Without a wait there is nothing to grow.
                if (setup.waitSeconds > 0) {
                    GroupRow(
                        tr("Longer wait on busy days", "Dlhšie čakanie v rušné dni"), groupShape(0, 1),
                        modifier = Modifier.padding(top = 8.dp),
                        detail = tr(
                            "Once you open an app more often than on your usual day, its wait grows step by step, up to ${PausePreferences.WAIT_CHOICES.last()} s. The card says why. Every day starts again.",
                            "Keď aplikáciu otvoríš častejšie než v obvyklý deň, jej čakanie sa postupne predlžuje, najviac na ${PausePreferences.WAIT_CHOICES.last()} s. Karta povie prečo. Každý deň sa začína odznova.",
                        ),
                        control = Modifier.toggleable(
                            value = setup.waitGrows,
                            role = Role.Switch,
                            onValueChange = { on -> change { source.savePauseWaitGrows(on) } },
                        ),
                    ) { Switch(checked = setup.waitGrows, onCheckedChange = null) }
                }
            }
            error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        }
    }
}

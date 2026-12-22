package sk.usagesync.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import sk.usagesync.core.data.PauseMode
import sk.usagesync.core.data.PausePreferences
import sk.usagesync.core.data.PauseRule
import java.time.LocalDate

/** The daily limits to choose from, in minutes. A rule with another one keeps it until one of these is tapped. */
private val LIMIT_CHOICES = listOf(15, 30, 60)

/** One of the wait's pills: a fixed number of seconds (0 is none), or the one that grows. */
private const val GROWS = -1

private fun waitChoices(): List<Pair<Int, String>> =
    PausePreferences.WAIT_CHOICES.map { it to if (it == 0) tr("None", "Žiadne") else "$it s" } + (GROWS to tr("Grows", "Rastie"))

private fun PauseRule.withWait(choice: Int): PauseRule =
    if (choice == GROWS) copy(waitSeconds = PausePreferences.DEFAULT_WAIT_SECONDS, waitGrows = true) else copy(waitSeconds = choice, waitGrows = false)

/** "Every open · wait grows": a pause in a few words, for a row. */
internal fun pauseSummary(rule: PauseRule): String {
    val time = when (rule.mode) {
        PauseMode.EVERY_TIME -> tr("Every open", "Každé otvorenie")
        PauseMode.AFTER_LIMIT -> tr("After ${formatDuration(rule.limitMinutes * 60_000L)} a day", "Po ${formatDuration(rule.limitMinutes * 60_000L)} denne")
    }
    val wait = when {
        rule.waitGrows -> tr("wait grows", "čakanie rastie")
        rule.waitSeconds == 0 -> tr("no wait", "bez čakania")
        else -> tr("${rule.waitSeconds} s wait", "čakanie ${rule.waitSeconds} s")
    }
    return "$time · $wait"
}

/** What the chosen combination does, in whole sentences. */
internal fun pauseSentence(rule: PauseRule): String {
    val limit = formatDuration(rule.limitMinutes * 60_000L)
    val longest = PausePreferences.WAIT_CHOICES.last()
    val time = when (rule.mode) {
        PauseMode.EVERY_TIME -> tr("A card at every open.", "Karta pri každom otvorení.")
        PauseMode.AFTER_LIMIT -> tr("A card once the app has had $limit today, and at every open after that.", "Karta, keď už aplikácia dnes mala $limit, a potom pri každom otvorení.")
    }
    val wait = when {
        rule.waitGrows && rule.mode == PauseMode.EVERY_TIME -> tr(
            "It waits ${rule.waitSeconds} s before its buttons, and step by step up to $longest s once you open the app more than on a usual day.",
            "Pred tlačidlami čaká ${rule.waitSeconds} s a postupne až $longest s, keď aplikáciu otvoríš viackrát než v obvyklý deň.",
        )
        rule.waitGrows -> tr(
            "It waits ${rule.waitSeconds} s before its buttons, and step by step up to $longest s the further you go past the limit.",
            "Pred tlačidlami čaká ${rule.waitSeconds} s a postupne až $longest s, čím viac limit prekročíš.",
        )
        rule.waitSeconds == 0 -> tr("Its buttons are there at once.", "Tlačidlá má hneď.")
        else -> tr("It waits ${rule.waitSeconds} s before its buttons.", "Pred tlačidlami čaká ${rule.waitSeconds} s.")
    }
    return "$time $wait" + if (rule.waitGrows) tr(" Every day starts again.", " Každý deň sa začína odznova.") else ""
}

/** For the row in Settings. */
internal fun pausedAppsLine(state: PauseState): String = when {
    state.apps == 0 -> tr("Off for all apps", "Vypnutá pre všetky aplikácie")
    !state.canShow -> tr("Can't show its card, a permission is missing", "Nemôže ukázať kartu, chýba povolenie")
    else -> tr("On for ${state.apps} ", "Zapnutá pre ${state.apps} ") + plural(state.apps, "app", "apps", "aplikáciu", "aplikácie", "aplikácií")
}

/** Every app a pause can be switched on for, those that have one first. [onOpenApp] opens its [PauseAppScreen]. */
@Composable
internal fun PauseListScreen(source: UsageSource, version: Int, today: LocalDate, onOpenApp: (String) -> Unit, onOpenOverlaySettings: () -> Unit, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val (load, retry) = rememberLoad("pause", version) { source.pauseSetup(today) }
    var query by rememberSaveable { mutableStateOf("") }
    SubScreen(tr("Pause before opening", "Pauza pred otvorením"), onBack, modifier) {
        LoadContent(load, retry) { setup ->
            val (on, off) = setup.apps.filter { it.label.matchesSearch(query) }.partition { it.rule != null }
            LazyColumn(
                contentPadding = PaddingValues(top = 14.dp, bottom = LocalBottomSpace.current),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                item(key = "about") {
                    Note(
                        tr(
                            "Before an app you choose opens, a card says how long it usually takes you, with Not now and Open.",
                            "Pred otvorením aplikácie, ktorú si vyberieš, karta povie, koľko ti obvykle zaberie, s tlačidlami Teraz nie a Otvoriť.",
                        ),
                    )
                }
                if (!setup.canShow && setup.apps.any { it.rule != null }) item(key = "allow") { OverlayRow(onOpenOverlaySettings) }
                item(key = "search") { SearchField(query, { query = it }) }
                if (on.isEmpty() && off.isEmpty()) item(key = "none") { NoApps(query) }
                pauseApps("on", tr("On", "Zapnutá"), on, onOpenApp)
                pauseApps("off", if (on.isEmpty()) tr("All apps", "Všetky aplikácie") else tr("Other apps", "Ostatné aplikácie"), off, onOpenApp)
            }
        }
    }
}

private fun LazyListScope.pauseApps(key: String, title: String, apps: List<PauseApp>, onOpenApp: (String) -> Unit) {
    if (apps.isEmpty()) return
    item(key = key) { GroupTitle(title) }
    itemsIndexed(apps, key = { _, app -> app.pkg }) { i, app ->
        GroupRow(
            app.label, groupShape(i, apps.size),
            detail = app.rule?.let(::pauseSummary),
            leading = { AppIcon(app.pkg, app.label, 32.dp) },
            control = Modifier.clickable(role = Role.Button) { onOpenApp(app.pkg) },
        ) { Icon(AppIcons.Next, contentDescription = null, Modifier.size(20.dp)) }
    }
}

/**
 * One app's pause: on or off, when the card comes, how long it waits, and what that adds up
 * to. Opened from the list in Settings and from App detail. Read again on every resume, since
 * "Appear on top" is granted in the system settings.
 */
@Composable
internal fun PauseAppScreen(pkg: String, source: UsageSource, onOpenOverlaySettings: () -> Unit, onBack: () -> Unit, modifier: Modifier = Modifier) {
    var resumes by remember { mutableStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        onPauseOrDispose { }
    }
    var changes by remember { mutableStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    val (load, retry) = rememberLoad("pause:$pkg", resumes + changes) { source.pauseApp(pkg) }
    val scope = rememberCoroutineScope()
    val saving = remember { Mutex() }
    fun change(block: suspend () -> Unit) {
        scope.launchSave {
            error = try {
                saving.withLock { block() }
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.message ?: tr("Couldn't save that.", "Nepodarilo sa to uložiť.")
            }
            changes++
        }
    }
    val title = (load as? Load.Loaded)?.value?.app?.label ?: tr("Pause before opening", "Pauza pred otvorením")
    SubScreen(title, onBack, modifier) {
        LoadContent(load, retry) { setup ->
            SubScreenColumn {
                if (setup == null) {
                    Note(tr("This app can't have a pause.", "Táto aplikácia nemôže mať pauzu."))
                    return@SubScreenColumn
                }
                val rule = setup.app.rule
                GroupRow(
                    tr("Pause before opening", "Pauza pred otvorením"), groupShape(0, 1), highlighted = rule != null,
                    leading = { AppIcon(pkg, setup.app.label, 32.dp) },
                    control = Modifier.toggleable(value = rule != null, role = Role.Switch) { on ->
                        change { if (on) source.savePause(PauseRule(pkg)) else source.removePause(pkg) }
                    },
                ) { Switch(checked = rule != null, onCheckedChange = null) }
                if (rule != null) {
                    if (!setup.canShow) OverlayRow(onOpenOverlaySettings)
                    // Changes what is saved, not what is shown: a second quick tap mustn't undo the first.
                    PauseChoices(rule) { next -> change { source.pauseApp(pkg)?.app?.rule?.let { source.savePause(next(it)) } } }
                }
                ErrorText(error)
            }
        }
    }
}

/** The card can't open over another app without this permission. */
@Composable
private fun OverlayRow(onOpen: () -> Unit) = GroupRow(
    tr("Allow \"Appear on top\"", "Povoliť \"Zobrazovať cez iné aplikácie\""), groupShape(0, 1), Modifier.padding(top = 8.dp), highlighted = true,
    detail = tr(
        "Needed once, so the card can open over another app. Opens the system settings.",
        "Treba raz, aby sa karta mohla otvoriť cez inú aplikáciu. Otvorí systémové nastavenia.",
    ),
    control = Modifier.clickable(onClickLabel = tr("Open the system settings", "Otvoriť systémové nastavenia"), role = Role.Button, onClick = onOpen),
)

@Composable
private fun PauseChoices(rule: PauseRule, onChange: ((PauseRule) -> PauseRule) -> Unit) {
    GroupTitle(tr("Show the card", "Ukázať kartu"))
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(
            PauseMode.EVERY_TIME to tr("At every open", "Pri každom otvorení"),
            PauseMode.AFTER_LIMIT to tr("After a daily limit", "Po dennom limite"),
        ).forEachIndexed { i, (mode, label) ->
            val selected = rule.mode == mode
            GroupRow(
                label, groupShape(i, 2),
                control = Modifier.selectable(selected = selected, role = Role.RadioButton) { if (!selected) onChange { it.copy(mode = mode) } },
            ) { RadioButton(selected = selected, onClick = null) }
        }
    }
    if (rule.mode == PauseMode.AFTER_LIMIT) {
        ChoicePills(
            options = LIMIT_CHOICES.map { it to formatDuration(it * 60_000L) },
            selected = rule.limitMinutes,
            onSelect = { minutes -> onChange { it.copy(limitMinutes = minutes) } },
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        )
    }
    GroupTitle(tr("Wait before the buttons", "Čakanie pred tlačidlami"))
    ChoicePills(
        options = waitChoices(),
        selected = if (rule.waitGrows) GROWS else rule.waitSeconds,
        onSelect = { wait -> onChange { it.withWait(wait) } },
        modifier = Modifier.fillMaxWidth(),
    )
    Note(pauseSentence(rule), Modifier.padding(top = 8.dp))
}

/** App detail's way to the app's pause, with its state. Nothing for an app that can't have one. */
@Composable
internal fun PauseRow(pkg: String, source: UsageSource, dataVersion: Int, onOpen: () -> Unit) {
    val (load, _) = rememberLoad("pause:$pkg", dataVersion) { source.pauseApp(pkg) }
    val setup = (load as? Load.Loaded)?.value ?: return
    GroupRow(
        tr("Pause before opening", "Pauza pred otvorením"), groupShape(0, 1), icon = AppIcons.Pause,
        detail = setup.app.rule?.let(::pauseSummary) ?: tr("Off", "Vypnutá"),
        control = Modifier.clickable(role = Role.Button, onClick = onOpen),
    ) { Icon(AppIcons.Next, contentDescription = null, Modifier.size(20.dp)) }
}

@Composable
private fun Note(text: String, modifier: Modifier = Modifier) = Text(
    text, modifier.padding(horizontal = 4.dp).padding(bottom = 6.dp),
    style = MaterialTheme.typography.bodySmall,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)

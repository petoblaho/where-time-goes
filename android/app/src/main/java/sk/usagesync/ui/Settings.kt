package sk.usagesync.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.CancellationException
import sk.usagesync.summary.SummaryState
import java.time.LocalDate
import java.util.Locale

/** The stored history, from the database (may fail to load). */
data class SettingsInfo(
    val databaseBytes: Long,
    val oldestDay: LocalDate?,
    val storedDays: Int,
    val lastCollectedAt: Long?,
)

/** What the app knows without the database, so Settings can show it even when that fails. */
data class DeviceInfo(
    val version: String,
    /** True when Android lets the app run in the background without battery limits. */
    val batteryUnrestricted: Boolean,
)

/** The settings that have a screen of their own, opened from a row on the Settings page. */
enum class SettingsPage { Pause, Categories, History, Summary, Language }

/**
 * A short page: one row per topic with its current state, which opens a [SettingsPage] or the
 * system settings. No row depends on the database, so all stay usable when it can't be read.
 * Battery state is read again on every resume, since the user changes it in the system
 * settings and comes back.
 */
@Composable
fun SettingsScreen(
    source: UsageSource,
    dataVersion: Int,
    onOpenPage: (SettingsPage) -> Unit,
    onOpenUsageAccess: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onOpenSourceCode: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var resumes by remember { mutableStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        onPauseOrDispose { }
    }
    val device = remember(resumes) { source.device() }
    val summary by rememberSummary(source, dataVersion + resumes)
    val context = LocalContext.current
    var paused by remember { mutableStateOf(PauseState()) }
    LaunchedEffect(dataVersion, resumes) {
        try {
            paused = source.pauseState()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Only preferences; what was shown before stays.
        }
    }

    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 16.dp, bottom = LocalBottomSpace.current),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        BrandMark(Modifier.padding(bottom = 6.dp))
        Text(tr("Settings", "Nastavenia"), style = MaterialTheme.typography.headlineLarge)

        GroupTitle(tr("Your apps", "Tvoje aplikácie"))
        PageRow(tr("Pause before opening", "Pauza pred otvorením"), groupShape(0, 2), AppIcons.Pause, pausedAppsLine(paused)) { onOpenPage(SettingsPage.Pause) }
        PageRow(tr("Categories", "Kategórie"), groupShape(1, 2), AppIcons.Tag, tr("Which app counts where", "Ktorá aplikácia kam patrí")) { onOpenPage(SettingsPage.Categories) }

        GroupTitle(tr("Your data", "Tvoje údaje"))
        PageRow(
            tr("Data and history", "Údaje a história"), groupShape(0, 2), AppIcons.Phone,
            if (summary.on) tr("On this phone, plus your summary file", "V tomto telefóne a v tvojom súbore so súhrnom") else tr("Only on this phone", "Iba v tomto telefóne"),
        ) { onOpenPage(SettingsPage.History) }
        PageRow(
            tr("Summary for an assistant", "Súhrn pre asistenta"), groupShape(1, 2), AppIcons.Cloud,
            when {
                !summary.on -> tr("Off", "Vypnutý")
                summary.failing -> tr("On, but the last update failed", "Zapnutý, ale posledná aktualizácia zlyhala")
                else -> tr("On", "Zapnutý")
            },
        ) { onOpenPage(SettingsPage.Summary) }

        GroupTitle(tr("This app", "Táto aplikácia"))
        val rows = if (AppLanguages.supported) 5 else 4
        if (AppLanguages.supported) {
            PageRow(tr("Language", "Jazyk"), groupShape(0, rows), AppIcons.Language, languageLabel(AppLanguages.current(context))) { onOpenPage(SettingsPage.Language) }
        }
        GroupRow(
            tr("Usage access", "Prístup k údajom o používaní"), groupShape(rows - 4, rows), icon = AppIcons.Eye,
            control = Modifier.clickable(onClickLabel = tr("Open the system settings", "Otvoriť systémové nastavenia"), role = Role.Button, onClick = onOpenUsageAccess),
            value = { RowValue(tr("Granted", "Povolený"), good = true) }, // without it the app shows the onboarding instead
        )
        GroupRow(
            tr("Battery", "Batéria"), groupShape(rows - 3, rows), icon = AppIcons.Battery,
            // Only a phone that may hold the collection back needs the advice.
            detail = if (device.batteryUnrestricted) null else {
                tr(
                    "Android may delay background collection. Set Battery to Unrestricted; on " +
                        "Samsung also add WhereTimeGoes to \"Never sleeping apps\".",
                    "Android môže zber na pozadí odkladať. Nastav Batériu na Neobmedzené; na " +
                        "Samsungu pridaj WhereTimeGoes aj medzi \"Nikdy neuspávané aplikácie\".",
                )
            },
            control = Modifier.clickable(onClickLabel = tr("Open the system settings", "Otvoriť systémové nastavenia"), role = Role.Button, onClick = onOpenBatterySettings),
            value = { RowValue(if (device.batteryUnrestricted) tr("Unrestricted", "Neobmedzené") else tr("Optimised", "Optimalizované"), good = device.batteryUnrestricted) },
        )
        GroupRow(
            tr("Source code", "Zdrojový kód"), groupShape(rows - 2, rows), icon = AppIcons.Code,
            detail = tr("Open source, Apache-2.0. Opens in the browser.", "Otvorený zdrojový kód, Apache-2.0. Otvorí sa v prehliadači."),
            control = Modifier.clickable(onClickLabel = tr("Open in the browser", "Otvoriť v prehliadači"), role = Role.Button, onClick = onOpenSourceCode),
        ) { Icon(AppIcons.Next, contentDescription = null, Modifier.size(20.dp)) }
        GroupRow(tr("Version", "Verzia"), groupShape(rows - 1, rows), icon = AppIcons.Info, detail = tr("No internet permission", "Bez povolenia na internet"), value = { RowValue(device.version) })
    }
}

/** A row that opens a screen of the app; [state] says in a few words how things are now. */
@Composable
private fun PageRow(title: String, shape: Shape, icon: ImageVector, state: String, onOpen: () -> Unit) =
    GroupRow(title, shape, icon = icon, detail = state, control = Modifier.clickable(role = Role.Button, onClick = onOpen)) {
        Icon(AppIcons.Next, contentDescription = null, Modifier.size(20.dp))
    }

/** One [SettingsPage] on its own screen. */
@Composable
internal fun SettingsPageScreen(
    page: SettingsPage,
    source: UsageSource,
    dataVersion: Int,
    today: () -> LocalDate,
    onBack: () -> Unit,
    onOpenPause: (String) -> Unit,
    onOpenOverlaySettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // A collection may have run while the app was away.
    var resumes by remember { mutableStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        onPauseOrDispose { }
    }
    when (page) {
        SettingsPage.Pause -> PauseListScreen(source, dataVersion + resumes, today(), onOpenPause, onOpenOverlaySettings, onBack, modifier)
        SettingsPage.Categories -> CategoriesScreen(source, dataVersion, today, onBack, modifier)
        SettingsPage.History -> SubScreen(tr("Data and history", "Údaje a história"), onBack, modifier) {
            HistoryPage(source, dataVersion + resumes, today)
        }
        SettingsPage.Summary -> SubScreen(tr("Summary for an assistant", "Súhrn pre asistenta"), onBack, modifier) {
            var summary by rememberSummary(source, dataVersion + resumes)
            SubScreenColumn { SummarySection(source, summary, today(), onChange = { summary = it }) }
        }
        SettingsPage.Language -> SubScreen(tr("Language", "Jazyk"), onBack, modifier) {
            SubScreenColumn { LanguageChoice() }
        }
    }
}

/** Where the history is, what is kept of it, and what is stored now. */
@Composable
private fun HistoryPage(source: UsageSource, version: Int, today: () -> LocalDate) {
    var changes by remember { mutableStateOf(0) }
    val (load, retry) = rememberLoad("settings", version + changes) { source.settings() }
    val summary by rememberSummary(source, version)
    SubScreenColumn {
        GroupTitle(tr("Where your data lives", "Kde sú tvoje údaje"))
        StorageModes(summaryOn = summary.on)
        GroupTitle(tr("What to keep", "Čo ponechať"))
        HistorySection(source, today, onChanged = { changes++ })
        GroupTitle(tr("Stored now", "Teraz uložené"))
        StoredHistory(load, retry, today())
    }
}

/** The summary file's state, read again when [version] changes. */
@Composable
private fun rememberSummary(source: UsageSource, version: Int): MutableState<SummaryState> {
    val state = remember { mutableStateOf(SummaryState()) }
    LaunchedEffect(version) {
        try {
            state.value = source.summaryState()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Only preferences; what was shown before stays.
        }
    }
    return state
}

private fun languageLabel(language: AppLanguage) = when (language) {
    AppLanguage.SYSTEM -> tr("Phone's language", "Jazyk telefónu")
    AppLanguage.ENGLISH -> "English"
    AppLanguage.SLOVAK -> "Slovenčina"
}

/**
 * The app's own language, or the phone's. Android keeps the choice and opens the screens again in
 * the new language; the system's per-app language page shows the same choice.
 */
@Composable
private fun LanguageChoice() {
    val context = LocalContext.current
    var chosen by remember { mutableStateOf(AppLanguages.current(context)) }
    val choices = AppLanguage.entries.map { it to languageLabel(it) }
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        choices.forEachIndexed { i, (language, label) ->
            val selected = chosen == language
            GroupRow(
                label,
                groupShape(i, choices.size),
                detail = if (language == AppLanguage.SYSTEM) tr("The default. English unless the phone is in Slovak.", "Predvolené. Angličtina, ak telefón nie je v slovenčine.") else null,
                highlighted = selected,
                control = Modifier.selectable(selected = selected, role = Role.RadioButton) {
                    if (!selected) {
                        chosen = language
                        AppLanguages.set(context, language)
                    }
                },
            ) { RadioButton(selected = selected, onClick = null) }
        }
    }
}

/**
 * Only the phone exists as a place for the history so far; the others are named in one line, not
 * shown as choices. With [summaryOn] something does leave the phone, so it must not say otherwise.
 */
@Composable
private fun StorageModes(summaryOn: Boolean) {
    GroupRow(
        if (summaryOn) tr("Phone, plus your summary file", "Telefón a tvoj súbor so súhrnom") else tr("Phone only", "Iba telefón"),
        groupShape(0, 1), icon = AppIcons.Phone, highlighted = true,
        detail = if (summaryOn) {
            tr("The history stays in an encrypted database on this phone. Only the summary file leaves it.", "História zostáva v šifrovanej databáze v tomto telefóne. Opúšťa ho len súbor so súhrnom.")
        } else {
            tr("Nothing leaves this phone. No server, no sync. The database is encrypted.", "Nič neopustí tento telefón. Žiadny server, žiadna synchronizácia. Databáza je šifrovaná.")
        },
    ) { Icon(AppIcons.Check, contentDescription = tr("In use", "Používa sa"), tint = MaterialTheme.colorScheme.onPrimaryContainer) }
    Text(
        tr("Planned for later: a live connector for Claude or ChatGPT, and cloud sync.", "Plánované neskôr: živé prepojenie pre Claude alebo ChatGPT a synchronizácia cez cloud."),
        Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun StoredHistory(load: Load<SettingsInfo>, retry: () -> Unit, today: LocalDate) {
    when (load) {
        Load.Loading -> GroupRow(tr("Loading…", "Načítava sa…"), groupShape(0, 1))
        is Load.Failed -> {
            Text(load.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            if (load.canRetry) OutlinedButton(onClick = retry) { Text(tr("Try again", "Skúsiť znova")) }
        }
        is Load.Loaded -> {
            val info = load.value
            val rows = listOf(
                tr("Oldest day", "Najstarší deň") to (info.oldestDay?.let { dayTitle(it, today) } ?: tr("None yet", "Zatiaľ žiadny")),
                tr("Days stored", "Uložené dni") to info.storedDays.toString(),
                tr("Last collection", "Posledný zber") to (info.lastCollectedAt?.let { formatUpdated(it, today) } ?: tr("Never", "Nikdy")),
                tr("Database size", "Veľkosť databázy") to formatBytes(info.databaseBytes),
            )
            rows.forEachIndexed { i, (title, value) -> GroupRow(title, groupShape(i, rows.size), value = { RowValue(value) }) }
        }
    }
}

/** "812 B", "48 KB", "1.2 MB" (1 KB = 1024 B). */
internal fun formatBytes(bytes: Long, locale: Locale = Locale.getDefault()): String {
    if (bytes < 1024) return "$bytes B"
    val units = listOf("KB", "MB", "GB")
    var value = bytes / 1024.0
    var unit = 0
    // Compare with the rounded value, so 1023.99 KB shows as 1.0 MB, not "1024 KB".
    while (value >= 1023.5 && unit < units.lastIndex) {
        value /= 1024
        unit++
    }
    return if (value < 9.95) String.format(locale, "%.1f %s", value, units[unit])
    else String.format(locale, "%.0f %s", value, units[unit])
}

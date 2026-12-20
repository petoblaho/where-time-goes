package sk.usagesync.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import sk.usagesync.core.data.Category
import sk.usagesync.core.data.DatabaseKeyException
import sk.usagesync.core.tools.CategoryTotal
import sk.usagesync.core.tools.RankedApp
import sk.usagesync.core.tools.byCategory
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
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
    var byCategory by rememberSaveable { mutableStateOf(false) }
    // Category names, a list so it survives the App detail and a rotation.
    var expanded by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var showAll by rememberSaveable { mutableStateOf(false) }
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

    val list = rememberRestoredListState(loaded = state is DayState.Loaded)
    LazyColumn(
        modifier.padding(horizontal = 20.dp),
        state = list,
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = LocalBottomSpace.current),
    ) {
        item(key = "header") {
            Header(day, currentDay, onDay = { pinnedDay = it.takeIf { d -> d != currentDay } }, collectStatus)
        }
        when (val s = state) {
            DayState.Loading -> item(key = "loading") {
                LoadingBody()
            }
            is DayState.Failed -> item(key = "failed") {
                MessageBody(
                    s.message,
                    action = { if (s.canRetry) OutlinedButton(onClick = { retry++ }) { Text(tr("Try again", "Skúsiť znova")) } },
                )
            }
            is DayState.Loaded -> dayContent(
                s.usage, s.day, currentDay,
                onOpenApp = { onOpenApp(it, s.day) },
                byCategory = byCategory,
                onByCategory = { byCategory = it },
                expanded = expanded,
                onToggle = { name -> expanded = if (name in expanded) expanded - name else expanded + name },
                showAll = showAll,
                onShowAll = { showAll = it },
            )
        }
        // In every state, so collecting again stays possible when nothing could be shown.
        item(key = "footer") { Footer(includeSystem, onIncludeSystem = { includeSystem = it }, onCollect) }
    }
}

/**
 * A list state that keeps its restored position (back from a detail or another tab) although
 * the list is short while loading: it is set again once the rows are there.
 */
@Composable
internal fun rememberRestoredListState(loaded: Boolean): LazyListState {
    val list = rememberLazyListState()
    val restored = remember { list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset }
    var atRestored by remember { mutableStateOf(restored == 0 to 0) }
    LaunchedEffect(loaded) {
        if (loaded && !atRestored) {
            list.requestScrollToItem(restored.first, restored.second)
            atRestored = true
        }
    }
    return list
}

/** The day with its date, and the arrows to other days. */
@Composable
private fun Header(day: LocalDate, today: LocalDate, onDay: (LocalDate) -> Unit, collectStatus: String?) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(dayTitle(day, today), style = MaterialTheme.typography.headlineLarge)
                Text(daySubtitle(day, today), style = MaterialTheme.typography.bodyMedium, color = muted)
            }
            IconButton(onClick = { onDay(day.minusDays(1)) }) { Icon(AppIcons.Previous, contentDescription = tr("Previous day", "Predchádzajúci deň")) }
            // The arrow itself, not its touch area, lines up with the cards' edge.
            IconButton(onClick = { onDay(day.plusDays(1)) }, Modifier.offset(x = 12.dp), enabled = day < today) {
                Icon(AppIcons.Next, contentDescription = tr("Next day", "Nasledujúci deň"))
            }
        }
        if (collectStatus != null) {
            Text(collectStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
    }
}

/** Under the list, out of the way: the filter for system apps, and collecting now. */
@Composable
private fun Footer(includeSystem: Boolean, onIncludeSystem: (Boolean) -> Unit, onCollect: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        // The chip gets what is left, so the button keeps its size with a large font.
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            FilterChip(
                selected = includeSystem,
                onClick = { onIncludeSystem(!includeSystem) },
                label = { Text(tr("Include system apps", "Aj systémové aplikácie"), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        }
        IconButton(onClick = onCollect, Modifier.offset(x = 12.dp)) { Icon(AppIcons.Refresh, contentDescription = tr("Collect now", "Zozbierať teraz")) }
    }
}

/** Apps listed before "Show all". */
internal const val TOP_APPS = 5

private fun LazyListScope.dayContent(
    usage: DayUsage,
    day: LocalDate,
    today: LocalDate,
    onOpenApp: (String) -> Unit,
    byCategory: Boolean,
    onByCategory: (Boolean) -> Unit,
    expanded: List<String>,
    onToggle: (String) -> Unit,
    showAll: Boolean,
    onShowAll: (Boolean) -> Unit,
) {
    val apps = usage.apps
    if (usage.updatedAt == null && apps.apps.isEmpty()) {
        item(key = "message") {
            MessageBody(tr("Nothing collected yet. Usage is collected when you open the app and about every 6 hours.", "Zatiaľ nič nezozbierané. Používanie sa zbiera, keď otvoríš aplikáciu, a približne každých 6 hodín."))
        }
        return
    }
    if (!usage.hasData) {
        item(key = "message") { MessageBody(tr("No data stored for this day.", "Pre tento deň nie sú uložené žiadne údaje.")) }
        return
    }
    item(key = "total") { TotalCard(usage, day, today) }
    // A total over all days, so it belongs to today only.
    val timeBack = timeBackLine(usage.timeBack).takeIf { day == today }
    if (timeBack != null) {
        item(key = "time-back") {
            Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.tertiaryContainer) {
                HintTitle(
                    timeBack,
                    Hints.timeBack(),
                    Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                    spokenTitle = timeBackLine(usage.timeBack, ::spokenDuration).orEmpty(),
                    maxLines = 2,
                )
            }
        }
    }
    if (apps.apps.isEmpty()) {
        item(key = "message") { MessageBody(tr("No app use recorded for this day.", "V tento deň nie je zaznamenané žiadne používanie aplikácií.")) }
        return
    }
    if (usage.hours.isNotEmpty()) item(key = "hours") { HourCard(usage.hours) }
    item(key = "apps") { ListHeader(byCategory, onByCategory) }
    val top = apps.apps.first().foregroundMs
    if (!byCategory) {
        // The few apps that make up most of the day; the long tail only when asked for.
        items(if (showAll) apps.apps else apps.apps.take(TOP_APPS), key = { "app:" + it.pkg }) {
            AppRow(it, top = top, onClick = { onOpenApp(it.pkg) })
        }
        if (apps.apps.size > TOP_APPS) {
            item(key = "all") {
                TextButton(onClick = { onShowAll(!showAll) }, Modifier.fillMaxWidth()) {
                    Text(if (showAll) tr("Show top $TOP_APPS", "Ukázať top $TOP_APPS") else tr("Show all ${apps.apps.size} apps", "Ukázať všetkých ${apps.apps.size}"))
                }
            }
        }
        return
    }
    val categories = apps.byCategory { usage.categories[it] ?: Category.OTHER }
    val topCategory = categories.maxOf { it.foregroundMs }
    for (category in categories) {
        val id = category.category.id
        val open = id in expanded
        item(key = "category:$id") {
            CategoryRow(category, topCategory, open, onClick = { onToggle(id) })
        }
        if (open) {
            items(category.apps, key = { "category:$id:" + it.pkg }) {
                AppRow(it, top = top, onClick = { onOpenApp(it.pkg) }, modifier = Modifier.padding(start = 24.dp))
            }
        }
    }
}

/**
 * "Top apps" or "Categories", with the switch between the two. The switch moves under the
 * heading when both don't fit on one line (large font, narrow screen), so neither is cut off.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ListHeader(byCategory: Boolean, onByCategory: (Boolean) -> Unit) {
    var hint by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            HintLabel(
                if (byCategory) tr("Categories", "Kategórie") else tr("Top apps", "Top aplikácie"),
                hint,
                onToggle = { hint = !hint },
                Modifier.padding(end = 12.dp),
            )
            ChoicePills(
                options = listOf(false to tr("Apps", "Aplikácie"), true to tr("Categories", "Kategórie")),
                selected = byCategory,
                onSelect = onByCategory,
                fill = false,
            )
        }
        HintText(
            hint,
            if (byCategory) Hints.categories() else Hints.topApps(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** A category with its time, like an app row; opens to list its apps below it. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CategoryRow(category: CategoryTotal, top: Long, open: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val (container, content) = categoryColors(category.category)
    val label = category.category.shownLabel
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClickLabel = if (open) tr("Hide apps in $label", "Skryť aplikácie v kategórii $label") else tr("Show apps in $label", "Ukázať aplikácie v kategórii $label"), onClick = onClick)
            .heightIn(min = 54.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(44.dp).background(container, MaterialShapes.Cookie4Sided.toShape()),
            contentAlignment = Alignment.Center,
        ) {
            Icon(AppIcons.category(category.category), contentDescription = null, Modifier.size(22.dp), tint = content)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    formatDuration(category.foregroundMs),
                    Modifier.semantics { contentDescription = spokenDuration(category.foregroundMs) },
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Box(Modifier.fillMaxWidth().height(8.dp).background(colors.surfaceContainerHighest, CircleShape)) {
                val part = if (top > 0) (category.foregroundMs.toFloat() / top).coerceIn(0f, 1f) else 0f
                Box(Modifier.fillMaxWidth(part).widthIn(min = 8.dp).height(8.dp).background(colors.tertiary, CircleShape))
            }
            val count = category.apps.size
            Text(
                "$count ${plural(count, "app", "apps", "aplikácia", "aplikácie", "aplikácií")} · ${launches(category.launches)} · ${(category.share * 100).roundHalfUp()} %",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
        Icon(
            AppIcons.Expand,
            contentDescription = null, // the click label says it
            Modifier.size(20.dp).rotate(if (open) 180f else 0f),
            tint = colors.onSurfaceVariant,
        )
    }
}

/** A category's container and icon colours: the theme's three tonal pairs in turn, Other neutral. */
@Composable
internal fun categoryColors(category: Category): Pair<Color, Color> {
    val c = MaterialTheme.colorScheme
    if (category.isOther) return c.surfaceContainerHighest to c.onSurfaceVariant
    val index = category.builtIn?.ordinal ?: Math.floorMod(category.id.hashCode(), 3)
    return when (index % 3) {
        0 -> c.primaryContainer to c.onPrimaryContainer
        1 -> c.secondaryContainer to c.onSecondaryContainer
        else -> c.tertiaryContainer to c.onTertiaryContainer
    }
}

/** The day's total, as a wave against the day before. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TotalCard(usage: DayUsage, day: LocalDate, today: LocalDate) {
    val colors = MaterialTheme.colorScheme
    val total = usage.apps.totalMs
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(40.dp), color = colors.primary, contentColor = colors.onPrimary) {
        Box {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 34.dp, y = (-34).dp)
                    .size(150.dp)
                    .background(colors.onPrimary.copy(alpha = 0.14f), MaterialShapes.Cookie9Sided.toShape()),
            )
            Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                HintTitle(tr("Screen time", "Čas na obrazovke"), Hints.screenTime(), style = MaterialTheme.typography.titleSmall)
                Text(
                    formatDuration(total),
                    modifier = Modifier.semantics { contentDescription = spokenDuration(total) },
                    style = MaterialTheme.typography.displayLarge,
                    // Long times, narrow screens and large font sizes still get one line.
                    autoSize = TextAutoSize.StepBased(minFontSize = 28.sp, maxFontSize = 68.sp),
                    maxLines = 1,
                )
                val isToday = day == today
                // Today against what is usual by this time of day, which is fair at any hour;
                // against all of yesterday only while there is no usual day yet.
                val usual = usage.usualByNowMs?.roundHalfUp().takeIf { isToday }
                // Part of a past day against a whole one would look like less use.
                val before = usual ?: usage.previousMs.takeIf { isToday || !usage.partial }
                if (before != null) {
                    if (before > 0) {
                        LinearWavyProgressIndicator(
                            progress = { (total.toFloat() / before).coerceAtMost(1f) },
                            modifier = Modifier.fillMaxWidth().clearAndSetSemantics { }, // said by the text below
                            color = colors.onPrimary,
                            trackColor = colors.onPrimary.copy(alpha = 0.25f),
                            waveSpeed = 0.dp, // a still wave doesn't redraw the screen all the time
                        )
                    }
                    Surface(shape = CircleShape, color = colors.primaryContainer, contentColor = colors.onPrimaryContainer) {
                        Text(
                            if (usual != null) usualComparison(total, usual) else comparison(total, before, isToday),
                            Modifier
                                .padding(horizontal = 14.dp, vertical = 6.dp)
                                .semantics {
                                    contentDescription =
                                        if (usual != null) usualComparison(total, usual, ::spokenDuration)
                                        else comparison(total, before, isToday, ::spokenDuration)
                                },
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
                Text(
                    launches(usage.apps.totalLaunches) + (usage.updatedAt?.let { tr(" · updated ", " · aktualizované ") + formatUpdated(it, today) } ?: ""),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (usage.partial && !isToday) {
                    Text(tr("Only part of this day was collected.", "Z tohto dňa sa zozbierala len časť."), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
internal fun AppRow(app: RankedApp, top: Long, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClickLabel = tr("Open ${app.label}", "Otvoriť ${app.label}"), onClick = onClick)
            .heightIn(min = 54.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(app.pkg, app.label, 44.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    app.label,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    formatDuration(app.foregroundMs),
                    Modifier.semantics { contentDescription = spokenDuration(app.foregroundMs) },
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            // Bar length relative to the day's top app, so the list reads like a chart.
            Box(Modifier.fillMaxWidth().height(8.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape)) {
                val part = if (top > 0) (app.foregroundMs.toFloat() / top).coerceIn(0f, 1f) else 0f
                Box(Modifier.fillMaxWidth(part).widthIn(min = 8.dp).height(8.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
            }
            Text(
                "${launches(app.launches)} · ${(app.share * 100).roundHalfUp()} %",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun LoadingBody() {
    Box(Modifier.fillMaxWidth().padding(vertical = 96.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

/** A message in place of a whole screen; scrolls when the screen is too low for it. */
@Composable
internal fun Message(text: String, action: @Composable () -> Unit = {}) {
    Box(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = LocalBottomSpace.current),
        contentAlignment = Alignment.Center,
    ) { MessageBody(text, action) }
}

@Composable
internal fun MessageBody(text: String, action: @Composable () -> Unit = {}) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 48.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        action()
    }
}

/** The message for a failed load; a lost key gets its own, since retrying can't fix it. */
internal fun loadErrorMessage(e: Exception): String =
    if (e is DatabaseKeyException) {
        tr(
            "The key of the usage database is no longer available, for example after the " +
                "screen lock was removed, so the stored history can't be read.",
            "Kľúč k databáze používania už nie je dostupný, napríklad po odstránení zámky " +
                "obrazovky, takže uloženú históriu nemožno prečítať.",
        )
    } else {
        tr("Couldn't read the usage database: ", "Databázu používania sa nepodarilo prečítať: ") + (e.message ?: e.javaClass.simpleName)
    }

internal fun Double.roundHalfUp(): Long = Math.floor(this + 0.5).toLong()

/** Whole minutes, rounded half up as in docs/tools.md: "0m", "42m", "1h 05m", "2h". */
internal fun formatDuration(ms: Long): String {
    val minutes = roundedMinutes(ms)
    val h = minutes / 60
    val m = minutes % 60
    return when {
        slovak() && h == 0L -> "$m min"
        slovak() && m == 0L -> "$h h"
        slovak() -> "$h h ${m.toString().padStart(2, '0')} min"
        h == 0L -> "${m}m"
        m == 0L -> "${h}h"
        else -> "${h}h ${m.toString().padStart(2, '0')}m"
    }
}

/** [formatDuration] for screen readers, which may read "m" as metres: "1 hour 5 minutes". */
internal fun spokenDuration(ms: Long): String {
    val minutes = roundedMinutes(ms)
    val h = minutes / 60
    val m = minutes % 60
    return listOfNotNull(
        "$h ${plural(h, "hour", "hours", "hodina", "hodiny", "hodín")}".takeIf { h > 0 },
        "$m ${plural(m, "minute", "minutes", "minúta", "minúty", "minút")}".takeIf { m > 0 || h == 0L },
    ).joinToString(" ")
}

/** The short "h:mm" over a chart bar: "4:12", "0:38". */
internal fun formatClock(ms: Long): String =
    roundedMinutes(ms).let { "${it / 60}:${(it % 60).toString().padStart(2, '0')}" }

private fun roundedMinutes(ms: Long) = (ms + 30_000) / 60_000

/**
 * "38m less than the day before". Today isn't over, so it is compared with "all of yesterday":
 * less in the morning says nothing about the day yet.
 */
internal fun comparison(ms: Long, beforeMs: Long, isToday: Boolean, format: (Long) -> String = ::formatDuration): String {
    // From the rounded times on screen, so the difference always matches them.
    val minutes = roundedMinutes(ms) - roundedMinutes(beforeMs)
    val before = if (isToday) tr("all of yesterday", "celý včerajšok") else tr("the day before", "deň predtým")
    return when {
        minutes == 0L -> tr("Same as $before", "Rovnako ako $before")
        minutes < 0 -> format(-minutes * 60_000) + tr(" less than $before", " menej ako $before")
        else -> format(minutes * 60_000) + tr(" more than $before", " viac ako $before")
    }
}

/**
 * "20m less than usual by now": today so far against the time usually reached by this time of
 * day. Within [ABOUT_USUAL_MINUTES] either way it is simply the usual day, so a few minutes
 * don't read as news.
 */
internal fun usualComparison(ms: Long, usualMs: Long, format: (Long) -> String = ::formatDuration): String {
    val minutes = roundedMinutes(ms) - roundedMinutes(usualMs)
    return when {
        minutes in -ABOUT_USUAL_MINUTES..ABOUT_USUAL_MINUTES -> tr("About your usual by now", "Zatiaľ ako obvykle")
        minutes < 0 -> format(-minutes * 60_000) + tr(" less than usual by now", " menej ako obvykle do tejto hodiny")
        else -> format(minutes * 60_000) + tr(" more than usual by now", " viac ako obvykle do tejto hodiny")
    }
}

private const val ABOUT_USUAL_MINUTES = 5L

/** Under [dayTitle]: the full date, or for older days, whose title is the date, how long ago. */
internal fun daySubtitle(day: LocalDate, today: LocalDate, locale: Locale = Locale.getDefault()): String {
    val ago = ChronoUnit.DAYS.between(day, today)
    return if (ago in 0..1) day.format(DateTimeFormatter.ofPattern(if (locale.language == "sk") "EEEE d. MMMM" else "EEEE, d MMMM", locale))
    else tr("$ago days ago", "pred $ago dňami")
}

internal fun dayTitle(day: LocalDate, today: LocalDate, locale: Locale = Locale.getDefault()): String = when (day) {
    today -> tr("Today", "Dnes")
    today.minusDays(1) -> tr("Yesterday", "Včera")
    else -> day.format(DateTimeFormatter.ofPattern(if (locale.language == "sk") "EEE d. MMM" else "EEE d MMM", locale))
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
        today.minusDays(1) -> tr("yesterday $time", "včera $time")
        else -> at.format(DateTimeFormatter.ofPattern(if (locale.language == "sk") "d. MMM" else "d MMM", locale)) + " $time"
    }
}

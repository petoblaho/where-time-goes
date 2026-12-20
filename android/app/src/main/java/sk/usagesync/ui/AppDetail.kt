package sk.usagesync.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import sk.usagesync.R
import sk.usagesync.core.data.AppCategories
import sk.usagesync.core.data.Category
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.IsoFields
import java.time.temporal.TemporalAdjusters

/** The week chart's length: this week and the 7 before it. */
private const val WEEKS = 8

/** Days from the Monday 7 weeks before [end]'s week up to [end], so every week but the last is whole. */
internal fun detailDays(end: LocalDate): Int =
    ((WEEKS - 1) * 7 + end.dayOfWeek.value)

/** One app: its day, the last 7 days and the last 8 weeks, up to [end]. */
@Composable
fun AppDetailScreen(
    pkg: String,
    end: LocalDate,
    source: UsageSource,
    dataVersion: Int,
    onBack: () -> Unit,
    today: () -> LocalDate,
    modifier: Modifier = Modifier,
) {
    val days = detailDays(end)
    val (load, retry) = rememberLoad(Triple(pkg, end, days), dataVersion) { source.appHistory(pkg, end, days) }

    Column(modifier.padding(horizontal = 20.dp)) {
        Row(
            Modifier.padding(top = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledIconButton(
                onClick = onBack,
                modifier = Modifier.size(48.dp),
                shape = CircleShape,
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
            ) { Icon(AppIcons.Back, contentDescription = "Back") }
            Text("App detail", style = MaterialTheme.typography.headlineSmall)
        }
        LoadContent(load, retry) { history ->
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(top = 18.dp, bottom = LocalBottomSpace.current),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                AppHeader(history)
                CategoryChip(history, source)
                DayTiles(history.days.last(), today())
                WeekStats(history)
                WeeksCard(history, today())
            }
        }
    }
}

@Composable
private fun AppHeader(history: AppHistory) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        AppIcon(history.pkg, history.label, 68.dp)
        Column {
            Text(history.label, style = MaterialTheme.typography.headlineMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            // How the app is used rather than its package name, which says nothing to most people.
            if (openHabit(history) != null) {
                HintTitle(
                    openHabit(history).orEmpty(),
                    stringResource(R.string.hint_open_habit),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    spokenTitle = openHabit(history, ::spokenDuration).orEmpty(),
                    maxLines = 2,
                )
            }
        }
    }
}

/**
 * "About 12 opens a day · about 4m each", over the last 7 whole days. Null when there is no
 * whole day yet or the app wasn't opened on them.
 */
internal fun openHabit(history: AppHistory, format: (Long) -> String = ::formatDuration): String? {
    val opens = history.opensPerDay ?: return null
    val each = history.msPerOpen ?: return null
    val perDay = when (val n = opens.roundHalfUp()) {
        0L -> "Less than one open a day"
        1L -> "About 1 open a day"
        else -> "About $n opens a day"
    }
    return perDay + " · " + if (each < 60_000) "under a minute each" else "about ${format(each)} each"
}

/** A category the user picked here; its own object, so a late failure undoes only itself. */
private class Choice(val category: Category?)

/**
 * The app's category, and a menu to choose another, make a new one, or go back to what the app
 * says. Shows the choice at once, also over a reload that was read before it was saved; if
 * saving fails, the choice is taken back unless a newer one replaced it.
 */
@Composable
private fun CategoryChip(history: AppHistory, source: UsageSource) {
    var choice by remember(history.pkg) { mutableStateOf<Choice?>(null) }
    var created by remember(history.pkg) { mutableStateOf(emptyList<Category>()) }
    var menu by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // Saves run one after another, so the last choice is also the one stored.
    val saving = remember { Mutex() }
    val current = choice
    val chosen = if (current != null) current.category else history.chosenCategory
    val shown = chosen ?: history.automaticCategory
    val options = (history.categories.ifEmpty { builtInCategories() } + created).let { all ->
        // Other stays last, the user's new ones go just above it.
        all.filterNot { it.isOther } + all.filter { it.isOther }
    }.distinctBy { it.id }
    fun choose(category: Category?, before: Choice? = choice, save: suspend () -> Unit = { source.chooseCategory(history.pkg, category) }) {
        menu = false
        val mine = Choice(category)
        choice = mine
        scope.launch {
            try {
                saving.withLock { save() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (choice === mine) choice = before
            }
        }
    }
    // A chip of its own rather than a menu item, so the name field opens below in place.
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f, fill = false)) {
            AssistChip(
                onClick = { menu = true },
                label = { Text(shown.label + if (chosen == null) "" else " · your choice", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(AppIcons.category(shown), contentDescription = null, Modifier.size(AssistChipDefaults.IconSize)) },
                trailingIcon = { Icon(AppIcons.Expand, contentDescription = null, Modifier.size(AssistChipDefaults.IconSize)) },
                modifier = Modifier.semantics { contentDescription = "Category: ${shown.label}. Change category" },
            )
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text("Automatic (${history.automaticCategory.label})") },
                    onClick = { choose(null) },
                    trailingIcon = { if (chosen == null) Icon(AppIcons.Check, contentDescription = "Selected") },
                )
                HorizontalDivider()
                options.forEach { category ->
                    DropdownMenuItem(
                        text = { Text(category.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        onClick = { choose(category) },
                        leadingIcon = { CategoryBadge(category) },
                        trailingIcon = { if (chosen?.id == category.id) Icon(AppIcons.Check, contentDescription = "Selected") },
                    )
                }
            }
        }
        AssistChip(
            onClick = { naming = true },
            label = { Text("New category") },
            leadingIcon = { Icon(AppIcons.Add, contentDescription = null, Modifier.size(AssistChipDefaults.IconSize)) },
        )
    }
    if (naming) {
        CategoryNameField(
            confirm = "Create",
            onCancel = { naming = false },
            onConfirm = { name ->
                naming = false
                // Shown at once under a temporary id; saved, then the real one takes its place.
                val before = choice
                val draft = Category(Category.CUSTOM_PREFIX + "new", AppCategories.cleanName(name))
                choose(draft, before) {
                    val made = source.createCategory(name)
                    // In the menu even if putting the app in it fails, so a retry doesn't make a second one.
                    created = created + made
                    source.chooseCategory(history.pkg, made)
                    if (choice?.category === draft) choice = Choice(made)
                }
            },
        )
    }
}

@Composable
private fun DayTiles(day: AppHistoryDay, today: LocalDate) {
    val colors = MaterialTheme.colorScheme
    val title = dayTitle(day.day, today)
    // One-line texts keep both tiles equally high. Intrinsic heights would do it too, but they
    // are wrong for auto-sized text and cut it off.
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Tile(
            title, day.ms?.let(::formatDuration) ?: "No data", day.ms?.let(::spokenDuration),
            RoundedCornerShape(topStart = 36.dp, bottomStart = 36.dp, topEnd = 12.dp, bottomEnd = 12.dp),
            colors.primary, colors.onPrimary, Modifier.weight(1f),
        )
        Tile(
            "Opens " + if (day.day == today || day.day == today.minusDays(1)) title.lowercase() else "that day",
            day.launches?.toString() ?: "No data", null,
            RoundedCornerShape(topStart = 12.dp, bottomStart = 12.dp, topEnd = 36.dp, bottomEnd = 36.dp),
            colors.tertiaryContainer, colors.onTertiaryContainer, Modifier.weight(1f),
        )
    }
}

@Composable
private fun Tile(label: String, value: String, spoken: String?, shape: Shape, color: Color, content: Color, modifier: Modifier) {
    Surface(modifier, shape = shape, color = color, contentColor = content) {
        Column(Modifier.padding(20.dp)) {
            Text(label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                value,
                Modifier.semantics { if (spoken != null) contentDescription = spoken },
                style = MaterialTheme.typography.displaySmall,
                autoSize = TextAutoSize.StepBased(minFontSize = 18.sp, maxFontSize = 34.sp),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun WeekStats(history: AppHistory) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(top = 14.dp)) {
            HintTitle(
                stringResource(R.string.app_detail_week_title),
                stringResource(R.string.hint_week_stats),
                Modifier.padding(horizontal = 20.dp),
                style = MaterialTheme.typography.titleSmall,
            )
            Row(Modifier.padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 16.dp)) {
                val average = history.averageMs?.toLong()
                Stat(average?.let(::formatDuration) ?: "–", average?.let(::spokenDuration) ?: "No data", "7-day average", Modifier.weight(1f))
                Stat(formatDuration(history.weekMs), spokenDuration(history.weekMs), "7-day total", Modifier.weight(1f))
                val share = "${(history.share * 100).roundHalfUp()}%"
                Stat(share, share, "Of screen time", Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Stat(value: String, spoken: String, label: String, modifier: Modifier) {
    Column(modifier.semantics(mergeDescendants = true) { }, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            value,
            Modifier.semantics { contentDescription = spoken },
            style = MaterialTheme.typography.titleLarge,
            // Shrinks instead of dropping the minutes, which would leave a believable wrong time.
            autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 22.sp),
            softWrap = false,
            maxLines = 1,
        )
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/** One week of an app. [ms] is null when no day of it has data. */
internal data class WeekUse(
    /** ISO week number, the same in every locale. */
    val number: Int,
    val ms: Long?,
    /** The week [AppHistory] ends in, when it ends before Sunday or on a day still running. */
    val unfinished: Boolean,
    /** Some day of a finished week has no data or only part of it, so the week shows too little. */
    val gaps: Boolean,
)

internal fun weeks(days: List<AppHistoryDay>, today: LocalDate): List<WeekUse> {
    val last = days.last().day
    return days.groupBy { it.day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }.map { (monday, week) ->
        val unfinished = last in monday..monday.plusDays(6) && (last < monday.plusDays(6) || last == today)
        val collected = week.mapNotNull { it.ms }
        WeekUse(
            number = monday.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR),
            ms = if (collected.isEmpty()) null else collected.sum(),
            unfinished = unfinished,
            gaps = !unfinished && collected.isNotEmpty() && week.any { it.ms == null || it.partial },
        )
    }
}

@Composable
private fun WeeksCard(history: AppHistory, today: LocalDate) {
    val colors = MaterialTheme.colorScheme
    val weeks = weeks(history.days, today)
    val last = weeks.last()
    val end = history.days.last().day
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(32.dp), color = colors.surfaceContainer) {
        Column(
            Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            HintTitle("Last $WEEKS weeks", stringResource(R.string.hint_weeks))
            if (weeks.all { (it.ms ?: 0L) == 0L }) {
                Text("Not used in this time.", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                return@Column
            }
            fun summary(format: (Long) -> String) = buildString {
                append("Hours per week.")
                if (last.unfinished && last.ms != null) {
                    append(if (end == today) " This week so far: " else " The last week up to ${dayTitle(end, today)}: ")
                    append("${format(last.ms)}.")
                }
                if (weeks.any { it.gaps }) append(" Lighter weeks have days without data.")
            }
            Text(
                summary(::formatDuration),
                Modifier.semantics { contentDescription = summary(::spokenDuration) },
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            Bars(
                weeks.map {
                    Bar(
                        it.ms,
                        color = if (it.gaps) colors.primary.copy(alpha = 0.36f) else colors.primary,
                        label = "W${it.number}",
                        dashed = it.unfinished,
                    )
                },
                barHeight = 126.dp,
                showValues = true,
                description = weeksDescription(weeks),
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

/** What a screen reader says for the chart: the busiest week. */
internal fun weeksDescription(weeks: List<WeekUse>): String {
    val busiest = weeks.filter { it.ms != null }.maxByOrNull { it.ms!! } ?: return "Time per week"
    return "Time per week. Most in week ${busiest.number}: ${spokenDuration(busiest.ms!!)}."
}

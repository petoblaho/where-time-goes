package sk.usagesync.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import sk.usagesync.core.data.QuietStep
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * One change to make once. [action] names the button that opens the system page for it, null
 * when there is none. [pkg] is the app it is about, "" when it is about the phone.
 */
data class QuietItem(
    val step: QuietStep,
    val title: String,
    val reason: String,
    val action: String?,
    val pkg: String,
    val done: Boolean,
)

/**
 * When the screen could turn grey: an hour before the phone's day usually ends, on the half
 * hour. Null when that isn't in the evening (no usual last use, or an unusual day).
 */
internal fun greyFrom(usualLastUse: LocalTime?): LocalTime? {
    val from = usualLastUse?.minusHours(1)?.let { it.withMinute(if (it.minute < 30) 0 else 30).withSecond(0).withNano(0) } ?: return null
    return from.takeIf { it.hour >= 19 || it.hour < 3 }
}

/**
 * The changes to offer, picked from the person's own week: the hour comes from when their
 * phone's day ends, the app is the one they open most. They are made once and then keep
 * working without any effort, which no chart or goal does. [done] is what they marked.
 */
internal fun quietItems(insights: Insights, done: Map<QuietStep, String>, time: (LocalTime) -> String): List<QuietItem> = buildList {
    val grey = greyFrom(insights.usualLastUse)
    add(
        QuietItem(
            QuietStep.GREY_EVENINGS,
            title = if (grey != null) "Grey screen from ${time(grey)}" else "Grey screen in the evening",
            reason = (if (grey != null) "Your phone's day usually ends around ${time(insights.usualLastUse!!)}. " else "") +
                "Colour is much of the pull. Bedtime mode (Sleep mode on Samsung) can switch it off on a schedule.",
            action = "Open Bedtime mode",
            pkg = "",
            done = QuietStep.GREY_EVENINGS in done,
        ),
    )
    insights.mostOpened.firstOrNull()?.let { app ->
        add(
            QuietItem(
                QuietStep.NOTIFICATIONS_OFF,
                title = "${app.label} notifications off",
                reason = "You open ${app.label} ${perDay(app.launches, insights.daysWithData)}, more than any other app. Fewer pings, fewer pickups.",
                action = "Open its notification settings",
                pkg = app.pkg,
                done = done[QuietStep.NOTIFICATIONS_OFF] == app.pkg,
            ),
        )
        add(
            QuietItem(
                QuietStep.OFF_HOME_SCREEN,
                title = "${app.label} off the home screen",
                reason = "One more step to reach it is often enough. Long-press its icon and choose Remove; the app stays installed.",
                action = null,
                pkg = app.pkg,
                done = done[QuietStep.OFF_HOME_SCREEN] == app.pkg,
            ),
        )
    }
}

/** What the person marked as done, and how to change it. [error] is set when that couldn't be saved. */
internal class QuietPhoneState(
    val done: Map<QuietStep, String>,
    val error: String?,
    val mark: (QuietItem, Boolean) -> Unit,
    /** False until the marks are read, so a card isn't placed by marks that aren't known yet. */
    val loaded: Boolean = true,
    /** The marks couldn't be read; everything then counts as not done. */
    val failed: Boolean = false,
) {
    /** Whether a change offered for [insights] is still to be made. */
    fun hasOpen(insights: Insights): Boolean = loaded && quietItems(insights, done) { it.toString() }.any { !it.done }
}

/** Loads the marks and reloads them after every change made here. */
@Composable
internal fun rememberQuietPhone(source: UsageSource): QuietPhoneState {
    var changes by remember { mutableStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    val (load, _) = rememberLoad("quiet", changes) { source.quietDone() }
    val scope = rememberCoroutineScope()
    return QuietPhoneState(
        done = (load as? Load.Loaded<Map<QuietStep, String>>)?.value.orEmpty(),
        error = error,
        loaded = load is Load.Loaded,
        failed = load is Load.Failed,
        mark = { item, done ->
            scope.launch {
                error = try {
                    source.markQuiet(item.step, item.pkg.takeIf { done })
                    null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    e.message ?: "Couldn't save that."
                }
                changes++
            }
        },
    )
}

/** The picture of a change, and the few words under its title while it is still to be made. */
private fun QuietItem.icon(): ImageVector = when (step) {
    QuietStep.GREY_EVENINGS -> AppIcons.Grey
    QuietStep.NOTIFICATIONS_OFF -> AppIcons.BellOff
    QuietStep.OFF_HOME_SCREEN -> AppIcons.Home
}

private fun QuietItem.hint(): String = action ?: "Long-press its icon, choose Remove"

/**
 * The one-time changes as short rows: an icon, what to change, and a tap that opens the system
 * page for it. A made change shows a tick; the bars at the top count them.
 */
@Composable
internal fun QuietPhoneCard(insights: Insights, state: QuietPhoneState, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val items = quietItems(insights, state.done) { it.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)) }
    val made = items.count { it.done }
    Tile(modifier.fillMaxWidth(), merged = false) {
        Column(Modifier.padding(start = 18.dp, end = 10.dp, top = 18.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("A quieter phone", style = MaterialTheme.typography.titleSmall, color = colors.onSurfaceVariant)
                    Text("Change once, works on its own", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                Row(
                    Modifier.clearAndSetSemantics { contentDescription = "$made of ${items.size} done" },
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    items.forEachIndexed { i, _ ->
                        Box(Modifier.size(width = 22.dp, height = 6.dp).background(if (i < made) QuietDone.fill else colors.surfaceContainerHighest, CircleShape))
                    }
                }
            }
            items.forEach { item ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val opens = !item.done && item.action != null
                    Row(
                        Modifier
                            .weight(1f)
                            .clip(MaterialTheme.shapes.medium)
                            .then(if (opens) Modifier.clickable(role = Role.Button) { openQuietSettings(context, item) } else Modifier)
                            .padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (item.done) {
                            Badge(AppIcons.Check, Tint(colors.surfaceContainerHighest, colors.onSurface))
                        } else {
                            Badge(item.icon(), Tint(colors.primary, colors.onPrimary))
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(item.title, style = MaterialTheme.typography.titleSmall, color = if (item.done) colors.onSurfaceVariant else colors.onSurface)
                            Text(if (item.done) "Done" else item.hint(), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                    }
                    TextButton(
                        onClick = { state.mark(item, !item.done) },
                        modifier = Modifier.semantics {
                            contentDescription = if (item.done) "Undo ${item.title}" else "Mark ${item.title} as done"
                        },
                    ) { Text(if (item.done) "Undo" else "Done") }
                }
            }
            state.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.error) }
        }
    }
}

/** The green of a made change. */
private val QuietDone = Tint(Color(0xFF6FBF7C), Color(0xFF0B3A17))

/**
 * Opens the system page where [item]'s change is made; the app itself changes no setting.
 * Bedtime mode belongs to the phone's wellbeing app and has no public page, so that one falls
 * back to the Settings start page, and an app's notifications to its own system page.
 */
internal fun openQuietSettings(context: Context, item: QuietItem) {
    val pages = when (item.step) {
        QuietStep.GREY_EVENINGS -> listOf(Intent(ACTION_BEDTIME_SETTINGS), Intent(Settings.ACTION_SETTINGS))
        QuietStep.NOTIFICATIONS_OFF -> listOf(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, item.pkg),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", item.pkg, null)),
        )
        QuietStep.OFF_HOME_SCREEN -> emptyList()
    }
    for (page in pages) {
        try {
            context.startActivity(page.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (_: ActivityNotFoundException) {
            // This phone has no such page; try the next one.
        } catch (_: SecurityException) {
            // The page exists but isn't open to other apps; try the next one.
        }
    }
}

/** `Settings.ACTION_BEDTIME_SETTINGS`, which is not in the public SDK; a phone may not handle it. */
internal const val ACTION_BEDTIME_SETTINGS = "android.settings.BEDTIME_SETTINGS"

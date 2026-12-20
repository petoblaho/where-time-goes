package sk.usagesync.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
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

/** The one-time changes as a card: what, why from the person's own numbers, and one button each. */
@Composable
internal fun QuietPhoneCard(insights: Insights, state: QuietPhoneState, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val items = quietItems(insights, state.done) { it.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)) }
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = colors.primaryContainer, contentColor = colors.onPrimaryContainer) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("A quieter phone", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Changes you make once. After that they work on their own, with no willpower needed.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            items.forEach { item ->
                if (item.done) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("${item.title}: done", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        TextButton(
                            onClick = { state.mark(item, false) },
                            modifier = Modifier.semantics { contentDescription = "Undo ${item.title}" },
                        ) { Text("Undo") }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(item.title, style = MaterialTheme.typography.titleMedium)
                        Text(item.reason, style = MaterialTheme.typography.bodyMedium)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item.action?.let { action ->
                                Button(onClick = { openQuietSettings(context, item) }) { Text(action) }
                            }
                            TextButton(
                                onClick = { state.mark(item, true) },
                                modifier = Modifier.semantics { contentDescription = "Mark ${item.title} as done" },
                            ) { Text("Done") }
                        }
                    }
                }
            }
            state.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.error) }
        }
    }
}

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

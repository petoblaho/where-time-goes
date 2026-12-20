package sk.usagesync.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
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

/**
 * Where the data is, what history is kept, and what the app needs from this phone. The rows
 * under "This phone" don't depend on the database, so they stay usable when it can't be read.
 * Battery state is read again on every resume, since the user changes it in the system
 * settings and comes back.
 */
@Composable
fun SettingsScreen(
    source: UsageSource,
    dataVersion: Int,
    today: () -> LocalDate,
    onOpenUsageAccess: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onOpenSourceCode: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenOverlaySettings: () -> Unit = {},
) {
    var resumes by remember { mutableStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        onPauseOrDispose { }
    }
    val device = remember(resumes) { source.device() }
    var changes by remember { mutableStateOf(0) }
    val (load, retry) = rememberLoad("settings", dataVersion + resumes + changes) { source.settings() }

    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 16.dp, bottom = LocalBottomSpace.current),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineLarge)

        GroupTitle("Where your data lives")
        StorageModes()

        GroupTitle("Pause before opening")
        PauseSection(source, today(), refresh = dataVersion + resumes, onOpenOverlaySettings)

        GroupTitle("History")
        HistorySection(source, today, onChanged = { changes++ })

        GroupTitle("Categories")
        CategoriesSection(source)

        GroupTitle("Stored now")
        StoredHistory(load, retry, today())

        GroupTitle("This phone")
        GroupRow(
            "Usage access", groupShape(0, 4), icon = AppIcons.Eye,
            control = Modifier.clickable(onClickLabel = "Open the system settings", role = Role.Button, onClick = onOpenUsageAccess),
            value = { RowValue("Granted", good = true) }, // without it the app shows the onboarding instead
        )
        GroupRow(
            "Battery", groupShape(1, 4), icon = AppIcons.Battery,
            detail = if (device.batteryUnrestricted) {
                "Background collection can run on time."
            } else {
                "Android may delay background collection. Set Battery to Unrestricted; on " +
                    "Samsung also add WhereTimeGoes to \"Never sleeping apps\"."
            },
            control = Modifier.clickable(onClickLabel = "Open the system settings", role = Role.Button, onClick = onOpenBatterySettings),
            value = { RowValue(if (device.batteryUnrestricted) "Unrestricted" else "Optimised", good = device.batteryUnrestricted) },
        )
        GroupRow(
            "Source code", groupShape(2, 4), icon = AppIcons.Code,
            detail = "Open source, Apache-2.0. Opens in the browser.",
            control = Modifier.clickable(onClickLabel = "Open in the browser", role = Role.Button, onClick = onOpenSourceCode),
        ) { Icon(AppIcons.Next, contentDescription = null, Modifier.size(20.dp)) }
        GroupRow("Version", groupShape(3, 4), detail = "Local only, no internet permission", value = { RowValue(device.version) })
    }
}

/** Only the phone exists as a place so far; the others are named in one line, not shown as choices. */
@Composable
private fun StorageModes() {
    GroupRow(
        "Phone only", groupShape(0, 1), icon = AppIcons.Phone, highlighted = true,
        detail = "Nothing leaves this phone. No server, no sync. The database is encrypted.",
    ) { Icon(AppIcons.Check, contentDescription = "In use", tint = MaterialTheme.colorScheme.onPrimaryContainer) }
    Text(
        "Planned for later: a live connector for Claude or ChatGPT, and cloud sync.",
        Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun StoredHistory(load: Load<SettingsInfo>, retry: () -> Unit, today: LocalDate) {
    when (load) {
        Load.Loading -> GroupRow("Loading…", groupShape(0, 1))
        is Load.Failed -> {
            Text(load.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            if (load.canRetry) OutlinedButton(onClick = retry) { Text("Try again") }
        }
        is Load.Loaded -> {
            val info = load.value
            val rows = listOf(
                "Oldest day" to (info.oldestDay?.let { dayTitle(it, today) } ?: "None yet"),
                "Days stored" to info.storedDays.toString(),
                "Last collection" to (info.lastCollectedAt?.let { formatUpdated(it, today) } ?: "Never"),
                "Database size" to formatBytes(info.databaseBytes),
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

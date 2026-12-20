package sk.usagesync.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
 * Stored history, access and version. The access buttons and the version don't depend on the
 * database, so they stay usable when it can't be read. Battery state is read again on every
 * resume, since the user changes it in the system settings and comes back.
 */
@Composable
fun SettingsScreen(
    source: UsageSource,
    dataVersion: Int,
    today: () -> LocalDate,
    onOpenUsageAccess: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var resumes by remember { mutableStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        onPauseOrDispose { }
    }
    val device = remember(resumes) { source.device() }
    var changes by remember { mutableStateOf(0) }
    val (load, retry) = rememberLoad("settings", dataVersion + resumes + changes) { source.settings() }

    Column(modifier.padding(horizontal = 16.dp).verticalScroll(rememberScrollState())) {
        Text("Settings", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(vertical = 12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Section("Stored history")
            when (load) {
                Load.Loading -> Text("Loading…", style = MaterialTheme.typography.bodyMedium)
                is Load.Failed -> {
                    Text(load.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                    if (load.canRetry) OutlinedButton(onClick = retry) { Text("Try again") }
                }
                is Load.Loaded -> {
                    val info = load.value
                    Value("Oldest day", info.oldestDay?.let { dayTitle(it, today()) } ?: "None yet")
                    Value("Days stored", info.storedDays.toString())
                    Value("Last collection", info.lastCollectedAt?.let { formatUpdated(it, today()) } ?: "Never")
                    Value("Database size", formatBytes(info.databaseBytes))
                }
            }
            HistorySection(source, onChanged = { changes++ })
            Value("Where", "This phone only")
            Text(
                "Encrypted. Android itself keeps detailed usage for about a week only, so " +
                    "history deleted here can't be collected again.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider()

            Section("Access")
            Value("Usage access", "Granted")
            OutlinedButton(onClick = onOpenUsageAccess, modifier = Modifier.fillMaxWidth()) {
                Text("Usage access settings")
            }
            Value("Battery", if (device.batteryUnrestricted) "Unrestricted" else "Optimised")
            Text(
                if (device.batteryUnrestricted) {
                    "Background collection can run on time."
                } else {
                    "Android may delay background collection. Set Battery to Unrestricted; on " +
                        "Samsung also add WhereTimeGoes to \"Never sleeping apps\"."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = onOpenBatterySettings, modifier = Modifier.fillMaxWidth()) {
                Text("App battery settings")
            }
            HorizontalDivider()

            Section("About")
            Value("Version", device.version)
            Value("Mode", "Local only, no internet permission")
            Spacer(Modifier.height(LocalBottomSpace.current))
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun Value(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Text(value, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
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

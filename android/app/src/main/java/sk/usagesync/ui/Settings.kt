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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.util.Locale

/** What the Settings screen shows. */
data class SettingsInfo(
    val version: String,
    val databaseBytes: Long,
    val oldestDay: LocalDate?,
    val storedDays: Int,
    val lastCollectedAt: Long?,
    /** True when Android lets the app run in the background without battery limits. */
    val batteryUnrestricted: Boolean,
)

@Composable
fun SettingsScreen(
    source: UsageSource,
    dataVersion: Int,
    today: () -> LocalDate,
    onOpenUsageAccess: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val (load, retry) = rememberLoad("settings", dataVersion) { source.settings() }
    Column(modifier.padding(horizontal = 16.dp)) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(vertical = 12.dp))
        LoadContent(load, retry) { info ->
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Section("Stored history")
                Value("Oldest day", info.oldestDay?.let { dayTitle(it, today()) } ?: "None yet")
                Value("Days stored", info.storedDays.toString())
                Value("Last collection", info.lastCollectedAt?.let { formatUpdated(it, today()) } ?: "Never")
                Value("Database size", formatBytes(info.databaseBytes))
                Text(
                    "Encrypted, on this phone only. Android keeps detailed usage for about a week; " +
                        "this database keeps the daily totals for good.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                HorizontalDivider()

                Section("Access")
                Value("Usage access", "Granted")
                OutlinedButton(onClick = onOpenUsageAccess, modifier = Modifier.fillMaxWidth()) {
                    Text("Usage access settings")
                }
                Value("Battery", if (info.batteryUnrestricted) "Unrestricted" else "Optimised")
                Text(
                    if (info.batteryUnrestricted) {
                        "Background collection can run on time."
                    } else {
                        "Android may delay background collection. Set Battery to Unrestricted; on " +
                            "Samsung also add Usage Sync to \"Never sleeping apps\"."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(onClick = onOpenBatterySettings, modifier = Modifier.fillMaxWidth()) {
                    Text("App battery settings")
                }
                HorizontalDivider()

                Section("About")
                Value("Version", info.version)
                Value("Mode", "Local only, no internet permission")
            }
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
    while (value >= 1024 && unit < units.lastIndex) {
        value /= 1024
        unit++
    }
    return if (value < 10) String.format(locale, "%.1f %s", value, units[unit])
    else String.format(locale, "%.0f %s", value, units[unit])
}

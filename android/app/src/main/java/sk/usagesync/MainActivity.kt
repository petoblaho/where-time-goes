package sk.usagesync

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import sk.usagesync.core.data.UsageCollector
import sk.usagesync.core.data.UsageStore
import sk.usagesync.core.tools.ToolResult
import sk.usagesync.core.tools.UsageTools
import sk.usagesync.ui.DayLoader
import sk.usagesync.ui.DayUsage
import java.time.LocalDate
import sk.usagesync.ui.UsageSyncApp
import sk.usagesync.ui.theme.UsageSyncTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Always scheduled: without usage access the worker just does nothing.
        CollectWorker.schedule(this)
        setContent {
            UsageSyncTheme {
                UsageSyncApp(
                    hasUsageAccess = { UsageCollector.hasUsageAccess(this) },
                    openUsageAccessSettings = ::openUsageAccessSettings,
                    collectNow = { CollectWorker.collectNow(applicationContext) },
                    loader = DayLoader(::loadDay),
                )
            }
        }
    }

    // Not cached on failure, so a passing problem (disk, Keystore busy) clears on the next load.
    // A lost key (DatabaseKeyException) stays lost; the Today screen says so without a retry.
    private val tools by lazy { UsageTools(UsageStore.get(applicationContext)) }

    /** Opening the database touches the Keystore and disk, so it runs on IO. */
    private suspend fun loadDay(day: LocalDate, includeSystem: Boolean): DayUsage = withContext(Dispatchers.IO) {
        when (val r = tools.allApps(day, day, excludeSystem = !includeSystem)) {
            is ToolResult.Ok -> DayUsage(r.value, tools.dataThrough())
            is ToolResult.InvalidInput -> error(r.message)
        }
    }

    /** Opens our own entry where the phone supports it, else the full Usage access list. */
    private fun openUsageAccessSettings() {
        val own = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.fromParts("package", packageName, null))
        try {
            startActivity(own)
        } catch (_: ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        }
    }
}

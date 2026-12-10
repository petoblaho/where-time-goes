package sk.usagesync

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import sk.usagesync.core.data.UsageCollector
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
                )
            }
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

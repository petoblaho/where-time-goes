package sk.usagesync.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.ImageVector.Builder
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** The three top-level screens. App detail (#9) will need a back stack; these don't. */
enum class Tab(val label: String, val iconPath: String) {
    Today("Today", "M12,2A10,10 0 1,0 22,12A10,10 0 0,0 12,2M12,4A8,8 0 1,1 4,12A8,8 0 0,1 12,4M11,7V13L16,16L17,14.3L13,12V7Z"),
    Trends("Trends", "M4,20H20V18H4ZM6,16H9V9H6ZM10.5,16H13.5V5H10.5ZM15,16H18V12H15Z"),
    Settings("Settings", "M3,6H21V8H3ZM3,11H21V13H3ZM3,16H21V18H3Z"),
}

private const val IDLE_STATUS = "Nothing to show yet. Usage is collected about every 6 hours."

/**
 * Root of the UI. [hasUsageAccess] is checked again every time the app comes back to the
 * front, so returning from the system settings moves straight on to Today, and every resume
 * with access collects (cheap: complete days are skipped, and runs are serialised).
 */
@Composable
fun UsageSyncApp(
    hasUsageAccess: () -> Boolean,
    openUsageAccessSettings: () -> Unit,
    collectNow: suspend () -> Int,
) {
    var access by remember { mutableStateOf(hasUsageAccess()) }
    var status by rememberSaveable { mutableStateOf(IDLE_STATUS) }
    // Lives as long as the app UI, so switching tabs doesn't cancel a running collection.
    val scope = rememberCoroutineScope()
    val collect: () -> Unit = {
        scope.launch {
            status = try {
                "Collected ${collectNow()} day(s)."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "Collection failed: ${e.message}"
            }
        }
    }
    LifecycleResumeEffect(Unit) {
        access = hasUsageAccess()
        if (access) collect()
        onPauseOrDispose { }
    }

    if (access) MainShell(status, collect) else OnboardingScreen(onOpenSettings = openUsageAccessSettings)
}

@Composable
fun MainShell(status: String, onCollect: () -> Unit) {
    var tab by rememberSaveable { mutableStateOf(Tab.Today) }
    Scaffold(
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = t == tab,
                        onClick = { tab = t },
                        icon = { Icon(t.icon(), contentDescription = null) },
                        label = { Text(t.label) },
                    )
                }
            }
        },
    ) { padding ->
        val modifier = Modifier.padding(padding).fillMaxSize()
        when (tab) {
            Tab.Today -> TodayScreen(status, onCollect, modifier)
            Tab.Trends -> Placeholder("Trends", "Daily totals and trends come in a later update.", modifier)
            Tab.Settings -> Placeholder("Settings", "Settings come in a later update.", modifier)
        }
    }
}

/** Empty Today screen; the real one (totals and top apps) is #8. */
@Composable
fun TodayScreen(status: String, onCollect: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Today", style = MaterialTheme.typography.headlineMedium)
        Text(status, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        OutlinedButton(onClick = onCollect) { Text("Collect now") }
    }
}

@Composable
private fun Placeholder(title: String, text: String, modifier: Modifier) {
    Column(
        modifier.padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.headlineMedium)
        Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
    }
}

private val iconCache = HashMap<Tab, ImageVector>()

/** Tiny vector icons, so the app doesn't need the large material-icons-extended library. */
private fun Tab.icon(): ImageVector = iconCache.getOrPut(this) {
    Builder(name, 24.dp, 24.dp, 24f, 24f)
        .addPath(PathParser().parsePathString(iconPath).toNodes(), fill = SolidColor(Color.Black))
        .build()
}

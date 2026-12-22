package sk.usagesync.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Free space between the end of a scrolled list and what is below it. */
private val END_SPACE = 16.dp

/** Names of the screens on top of a tab, for their saved state. */
private const val DETAIL = "detail"
private const val PAGE = "page"

/** The top-level screens. */
enum class Tab(private val en: String, private val sk: String, val icon: ImageVector) {
    Today("Today", "Dnes", AppIcons.Today),
    Trends("Trends", "Trendy", AppIcons.Trends),
    Insights("Insights", "Prehľad", AppIcons.Insights),
    Settings("Settings", "Nastavenia", AppIcons.Settings),
    ;

    val label: String get() = tr(en, sk)
}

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
    source: UsageSource,
    today: () -> LocalDate = { LocalDate.now() },
    openBatterySettings: () -> Unit = {},
    openSourceCode: () -> Unit = {},
    openOverlaySettings: () -> Unit = {},
) {
    var access by remember { mutableStateOf(hasUsageAccess()) }
    var status by rememberSaveable { mutableStateOf<String?>(null) }
    var dataVersion by remember { mutableStateOf(0) }
    // Lives as long as the app UI, so switching tabs doesn't cancel a running collection.
    val scope = rememberCoroutineScope()
    val collect: () -> Unit = {
        scope.launch {
            status = try {
                collectNow()
                dataVersion++
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                tr("Collection failed: ", "Zber zlyhal: ") + e.message
            }
        }
    }
    LifecycleResumeEffect(Unit) {
        access = hasUsageAccess()
        if (access) collect()
        onPauseOrDispose { }
    }

    if (access) MainShell(source, dataVersion, status, collect, today, openUsageAccessSettings, openBatterySettings, openSourceCode, openOverlaySettings) else OnboardingScreen(onOpenSettings = openUsageAccessSettings)
}

@Composable
fun MainShell(
    source: UsageSource,
    dataVersion: Int,
    status: String?,
    onCollect: () -> Unit,
    today: () -> LocalDate,
    openUsageAccessSettings: () -> Unit,
    openBatterySettings: () -> Unit,
    openSourceCode: () -> Unit,
    openOverlaySettings: () -> Unit = {},
) {
    var tab by rememberSaveable { mutableStateOf(Tab.Today) }
    // The app whose detail is open, on top of the current tab, and the last day it covers
    // (the day the user was looking at). Back closes it.
    var openApp by rememberSaveable { mutableStateOf<String?>(null) }
    var openEnd by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    val open: (String, LocalDate) -> Unit = { pkg, end -> openApp = pkg; openEnd = end }
    // The settings screen open on top of the Settings tab.
    var page by rememberSaveable { mutableStateOf<SettingsPage?>(null) }
    // Keeps each tab's saved state (selected day, filter, period, scroll) while the detail or
    // another tab is shown, and that of a detail or settings page while an app's pause is on top.
    val tabState = rememberSaveableStateHolder()
    fun closeApp() {
        openApp = null
        tabState.removeState(DETAIL)
    }
    fun closePage() {
        page = null
        tabState.removeState(PAGE)
    }
    BackHandler(enabled = openApp != null) { closeApp() }
    BackHandler(enabled = page != null) { closePage() }
    // The app whose pause settings are open, on top of the settings page or the app's detail.
    var pauseApp by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(enabled = pauseApp != null) { pauseApp = null }
    val systemBottom = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()
    val detail = openApp
    val openPage = page
    val openPause = pauseApp
    val onTab = detail == null && openPage == null && openPause == null
    Surface(Modifier.fillMaxSize()) {
        Box {
            val modifier = Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .fillMaxSize()
            val bottomSpace = if (onTab) navBottom(systemBottom) + NAV_HEIGHT + END_SPACE else systemBottom + END_SPACE
            CompositionLocalProvider(LocalBottomSpace provides bottomSpace) {
                if (openPause != null) {
                    PauseAppScreen(openPause, source, openOverlaySettings, onBack = { pauseApp = null }, modifier)
                } else if (detail != null) tabState.SaveableStateProvider(DETAIL) {
                    AppDetailScreen(detail, openEnd ?: today(), source, dataVersion, onBack = { closeApp() }, today, modifier, onOpenPause = { pauseApp = detail })
                } else if (openPage != null) tabState.SaveableStateProvider(PAGE) {
                    SettingsPageScreen(openPage, source, dataVersion, today, onBack = { closePage() }, onOpenPause = { pauseApp = it }, openOverlaySettings, modifier)
                } else tabState.SaveableStateProvider(tab.name) {
                    when (tab) {
                        Tab.Today -> TodayScreen(source, dataVersion, status, onCollect, today, onOpenApp = open, modifier)
                        Tab.Trends -> TrendsScreen(source, dataVersion, today, onOpenApp = open, modifier)
                        Tab.Insights -> InsightsScreen(source, dataVersion, today, onOpenApp = { open(it, today()) }, modifier)
                        Tab.Settings -> SettingsScreen(source, dataVersion, onOpenPage = { page = it }, openUsageAccessSettings, openBatterySettings, openSourceCode, modifier)
                    }
                }
            }
            // Not on the screens on top of a tab, which have a back button instead.
            if (onTab) {
                FloatingNav(
                    tab,
                    onSelect = { tab = it },
                    Modifier
                        .align(Alignment.BottomCenter)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                        .padding(bottom = navBottom(systemBottom)),
                )
            }
        }
    }
}

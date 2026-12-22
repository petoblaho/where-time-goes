package sk.usagesync

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import sk.usagesync.core.data.AppCategories
import sk.usagesync.core.data.AppTotal
import sk.usagesync.core.data.Category
import sk.usagesync.core.data.HistoryPreferences
import sk.usagesync.core.data.HistorySettings
import sk.usagesync.core.data.QuietPhonePreferences
import sk.usagesync.core.data.PausePreferences
import sk.usagesync.core.data.PauseRule
import sk.usagesync.core.data.QuietStep
import sk.usagesync.core.data.TimeBackPreferences
import sk.usagesync.core.data.UsageCollector
import sk.usagesync.core.data.UsageStore
import sk.usagesync.core.tools.RankedApp
import sk.usagesync.core.tools.ToolResult
import sk.usagesync.core.tools.UsageTools
import sk.usagesync.ui.DayUsage
import sk.usagesync.ui.LauncherIcons
import sk.usagesync.ui.LocalAppIconLoader
import sk.usagesync.ui.DeviceInfo
import sk.usagesync.ui.InsightDay
import sk.usagesync.ui.Insights
import sk.usagesync.ui.toInsight
import sk.usagesync.ui.videoApps
import sk.usagesync.ui.SettingsInfo
import sk.usagesync.ui.EFFECT_DAYS
import sk.usagesync.ui.PauseEffect
import sk.usagesync.ui.pauseEffect
import sk.usagesync.ui.CategorizedApp
import sk.usagesync.ui.CategorySetup
import sk.usagesync.ui.loadErrorMessage
import sk.usagesync.ui.PauseApp
import sk.usagesync.ui.PauseAppSetup
import sk.usagesync.ui.PauseSetup
import sk.usagesync.ui.PauseState
import sk.usagesync.ui.Trend
import sk.usagesync.pause.PauseService
import sk.usagesync.pause.canPause
import sk.usagesync.summary.SummaryFile
import android.content.pm.PackageManager
import sk.usagesync.ui.UsageSource
import sk.usagesync.ui.appHistory
import sk.usagesync.ui.usualByNow
import sk.usagesync.ui.steadyAverageMs
import java.time.LocalDate
import java.time.Instant
import java.time.ZoneId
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
                CompositionLocalProvider(LocalAppIconLoader provides icons) {
                    UsageSyncApp(
                        hasUsageAccess = { UsageCollector.hasUsageAccess(this) },
                        openUsageAccessSettings = ::openUsageAccessSettings,
                        collectNow = { CollectWorker.collectNow(applicationContext) },
                        source = Source(),
                        openBatterySettings = ::openBatterySettings,
                        openSourceCode = ::openSourceCode,
                        openOverlaySettings = ::openOverlaySettings,
                    )
                }
            }
        }
    }

    /** Also here, so the pause comes back after Android stopped it or a permission was granted. */
    override fun onResume() {
        super.onResume()
        PauseService.sync(this)
    }

    private val icons by lazy { LauncherIcons(applicationContext) }

    // Not cached on failure, so a passing problem (disk, Keystore busy) clears on the next load.
    // A lost key (DatabaseKeyException) stays lost; the Today screen says so without a retry.
    private val tools by lazy { UsageTools(UsageStore.get(applicationContext)) }
    private val categories by lazy { AppCategories(applicationContext) }
    private val quietPhone by lazy { QuietPhonePreferences(applicationContext) }
    private val timeBack by lazy { TimeBackPreferences(applicationContext) }
    private val pauses by lazy { PausePreferences(applicationContext) }
    private val summaryFile by lazy { SummaryFile(applicationContext) }

    /** The screens' queries; opening the database touches the Keystore and disk, so all run on IO. */
    private inner class Source : UsageSource {
        override suspend fun day(day: LocalDate, includeSystem: Boolean) = io {
            val store = UsageStore.get(applicationContext)
            val before = day.minusDays(1)
            val complete = store.collectedDays(day, day)[day]
            val apps = tools.allApps(day, day, excludeSystem = !includeSystem).get()
            val updatedAt = tools.dataThrough()
            DayUsage(
                apps,
                updatedAt,
                hasData = complete != null,
                partial = complete == false,
                hours = store.hourTotals(day, includeSystem),
                previousMs = tools.dailyTotals(before, before, excludeSystem = !includeSystem).get()
                    .days.single().takeUnless { it.partial }?.foregroundMs,
                categories = apps.apps.associate { it.pkg to categories.categoryOf(it.pkg) },
                usualByNowMs = usualBy(day, updatedAt, includeSystem),
                timeBack = timeBack.total(),
            )
        }

        /**
         * The time usually reached by the moment of the last collection, when that was on
         * [day]: the stored total ends there, so the usual day must too. Null for any other day.
         */
        private suspend fun usualBy(day: LocalDate, updatedAt: Long?, includeSystem: Boolean): Double? {
            val at = updatedAt?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()) } ?: return null
            if (at.toLocalDate() != day) return null
            val store = UsageStore.get(applicationContext)
            val from = day.minusDays(USUAL_DAYS)
            val whole = store.collectedDays(from, day.minusDays(1)).filterValues { it }.keys
            val totals = tools.dailyTotals(from, day.minusDays(1), excludeSystem = !includeSystem).get().days.associate { it.day to it.foregroundMs }
            val hours = whole.mapNotNull { d ->
                // A day without stored hours doesn't count, unless it simply had no use.
                store.hourTotals(d, includeSystem).takeIf { it.isNotEmpty() || totals[d] == 0L }
            }
            return usualByNow(hours, at.toLocalTime())
        }

        override suspend fun trend(end: LocalDate, days: Int) = io {
            val start = end.minusDays(days - 1L)
            val totals = tools.dailyTotals(start, end).get()
            Trend(
                totals.days.map { it.day },
                totals,
                tools.topApps(start, end).get(),
                hours = if (days == 1) UsageStore.get(applicationContext).hourTotals(end, includeSystem = false) else emptyMap(),
                previousAverageMs = if (days == 1) null else {
                    tools.dailyTotals(start.minusDays(days.toLong()), start.minusDays(1)).get().steadyAverageMs()
                },
            )
        }

        override suspend fun appHistory(pkg: String, end: LocalDate, days: Int) = io {
            val start = end.minusDays(days - 1L)
            // Include system apps: the user opened this app on purpose.
            val totals = tools.dailyTotals(start, end, excludeSystem = false).get()
            val usage = tools.usageByApp(start, end, app = pkg, excludeSystem = false).get().apps.find { it.pkg == pkg }
            // The same share as in the app lists, which leave out system apps unless asked.
            val week = end.minusDays(6)
            val share = listOf(true, false).firstNotNullOfOrNull { excludeSystem ->
                tools.allApps(week, end, excludeSystem).get().apps.find { it.pkg == pkg }?.share
            }
            appHistory(pkg, totals, usage, share ?: 0.0, categories.automatic(pkg), categories.chosen(pkg), categories.all())
        }

        override suspend fun chooseCategory(pkg: String, category: Category?) = io { categories.choose(pkg, category) }
        override suspend fun chooseCategories(pkgs: List<String>, category: Category?) = io { categories.chooseAll(pkgs, category) }

        override suspend fun categorySetup(end: LocalDate) = io {
            try {
                CategorySetup(
                    categories.all(),
                    measuredApps(end) { categories.chosen(it) != null }.map { CategorizedApp(it.pkg, it.label, categories.automatic(it.pkg), categories.chosen(it.pkg)) },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CategorySetup(categories.all(), emptyList(), appsError = loadErrorMessage(e))
            }
        }

        /**
         * Every app in the stored history up to [end], the most opened over the last 7 days first,
         * then the most used. System apps are left out, as in the app lists, unless [always] says so.
         */
        private suspend fun measuredApps(end: LocalDate, always: (String) -> Boolean): List<AppTotal> {
            val store = UsageStore.get(applicationContext)
            val oldest = store.stats().oldestDay ?: return emptyList()
            val lately = store.appTotals(end.minusDays(6), end).associate { it.pkg to it.launches }
            return store.appTotals(oldest, end)
                .filter { it.usedMs > 0 && (!it.isSystem || always(it.pkg)) }
                .sortedWith(compareByDescending<AppTotal> { lately[it.pkg] ?: 0 }.thenByDescending { it.usedMs }.thenBy { it.pkg })
        }

        override suspend fun createCategory(name: String) = io { categories.create(name) }
        override suspend fun renameCategory(id: String, name: String) = io { categories.rename(id, name) }
        override suspend fun deleteCategory(id: String) = io { categories.delete(id) }

        override suspend fun insights(end: LocalDate, days: Int) = io {
            val store = UsageStore.get(applicationContext)
            val start = end.minusDays(days - 1L)
            val habits = store.habits(start, end)
            val collected = store.collectedDays(start, end)
            val sessions = store.longSessions(start, end)
            val zone = ZoneId.systemDefault()
            val apps = tools.allApps(start, end).get().apps
            val labels = apps.associate { it.pkg to it.label }
            val isVideo = categories.videoApps()
            Insights(
                days = (0 until days).map { start.plusDays(it.toLong()) }.map { day ->
                    InsightDay(
                        day,
                        habits[day]?.toInsight(zone),
                        partial = collected[day] == false,
                        // Null for a day whose habits are from before long sessions were counted.
                        sessions = sessions[day]?.map { it.toInsight(isVideo) { pkg -> labels[pkg] ?: pkg } },
                    )
                },
                mostOpened = apps
                    .filter { it.launches > 0 }
                    .sortedWith(compareByDescending<RankedApp> { it.launches }.thenBy { it.pkg })
                    .take(5),
                pauseEffects = pauseEffects(store, end),
            )
        }

        /** Before and after, for every app whose pause is old enough; see [pauseEffect]. */
        private suspend fun pauseEffects(store: UsageStore, today: LocalDate): List<PauseEffect> {
            val since = pauses.since()
            if (since.isEmpty()) return emptyList()
            val from = since.values.min().minusDays(EFFECT_DAYS.toLong())
            val to = today.minusDays(1)
            val whole = store.collectedDays(from, to).filterValues { it }.keys
            val rows = store.appDays(from, to).filter { it.pkg in since }.groupBy { it.pkg }
            return since.mapNotNull { (pkg, day) ->
                val used = rows[pkg].orEmpty()
                val label = used.lastOrNull()?.label ?: installedLabel(pkg) ?: pkg
                pauseEffect(pkg, label, day, today, whole, used.associate { it.day to it.foregroundMs })
            }.sortedBy { it.label }
        }


        override suspend fun pauseSetup(end: LocalDate) = io {
            val rules = pauses.rules()
            val measured = measuredApps(end) { it in rules }
                .filter { it.pkg in rules || installedLabel(it.pkg) != null }
                .map { PauseApp(it.pkg, it.label, rules[it.pkg]) }
            // An app with a pause is always there, so that it can be switched off.
            val others = (rules.keys - measured.map { it.pkg }.toSet()).sorted().map { PauseApp(it, installedLabel(it) ?: it, rules[it]) }
            // A card over this app itself makes no sense.
            PauseSetup((measured + others).filter { it.pkg != packageName }, canShow = Settings.canDrawOverlays(applicationContext))
        }

        override suspend fun pauseState() = io { PauseState(pauses.rules().size, canShow = Settings.canDrawOverlays(applicationContext)) }

        override suspend fun pauseApp(pkg: String) = io {
            val rule = pauses.rules()[pkg]
            // One that is there already can always be switched off.
            if (rule == null && !canPause(packageManager, pkg, own = packageName)) null
            else PauseAppSetup(PauseApp(pkg, installedLabel(pkg) ?: pkg, rule), canShow = Settings.canDrawOverlays(applicationContext))
        }

        override suspend fun savePause(rule: PauseRule) = io {
            require(rule.pkg != packageName) { "No pause for this app itself" }
            pauses.save(rule)
            PauseService.sync(applicationContext)
        }

        override suspend fun removePause(pkg: String) = io {
            pauses.remove(pkg)
            PauseService.sync(applicationContext)
        }

        /** Null for an app that is no longer installed. */
        private fun installedLabel(pkg: String): String? = try {
            packageManager.getApplicationInfo(pkg, 0).loadLabel(packageManager).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }

        override suspend fun quietDone() = io { quietPhone.done() }

        override suspend fun markQuiet(step: QuietStep, pkg: String?) = io { quietPhone.mark(step, pkg) }

        override suspend fun settings() = io {
            val stats = UsageStore.get(applicationContext).stats()
            SettingsInfo(
                databaseBytes = UsageStore.databaseSize(applicationContext),
                oldestDay = stats.oldestDay,
                storedDays = stats.storedDays,
                lastCollectedAt = stats.lastCollectedAt,
            )
        }

        override suspend fun summaryState() = io { summaryFile.state() }
        override suspend fun summaryText() = summaryFile.text()
        override suspend fun startSummary(file: Uri) = summaryFile.start(file)
        override suspend fun stopSummary() = summaryFile.stop()

        override suspend fun history() = io { HistoryPreferences(applicationContext).load() }

        override suspend fun daysToDelete(settings: HistorySettings) = io {
            UsageStore.get(applicationContext).daysToDelete(settings, LocalDate.now())
        }

        override suspend fun changeHistory(settings: HistorySettings) =
            CollectWorker.changeHistory(applicationContext, settings)

        override suspend fun daysBefore(day: LocalDate) = io { UsageStore.get(applicationContext).daysBefore(day) }

        override suspend fun deleteBefore(day: LocalDate) = CollectWorker.deleteBefore(applicationContext, day)

        override fun device() = DeviceInfo(
            version = packageManager.getPackageInfo(packageName, 0).versionName ?: "?",
            batteryUnrestricted = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName),
        )

        private suspend fun <T> io(block: suspend () -> T): T = withContext(Dispatchers.IO) { block() }

        private fun <T> ToolResult<T>.get(): T = when (this) {
            is ToolResult.Ok -> value
            is ToolResult.InvalidInput -> error(message)
        }
    }

    /** The app's own system page, where Battery (Unrestricted) lives on Pixel and Samsung. */
    private fun openBatterySettings() {
        val own = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
        try {
            startActivity(own)
        } catch (_: ActivityNotFoundException) {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (_: ActivityNotFoundException) {
                // Neither page exists (some managed profiles); nothing else to open.
            }
        }
    }

    /** "Appear on top" for this app, where the phone has that page, else the list of all apps. */
    private fun openOverlaySettings() {
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.fromParts("package", packageName, null)))
        } catch (_: ActivityNotFoundException) {
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
            } catch (_: ActivityNotFoundException) {
                // No such page on this phone; nothing else to open.
            }
        }
    }

    /** In the browser: this app itself has no internet permission. */
    private fun openSourceCode() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/petoblaho/where-time-goes")))
        } catch (_: ActivityNotFoundException) {
            // No browser installed; nothing to open.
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

/** How many days back the usual day is taken from. */
private const val USUAL_DAYS = 14L

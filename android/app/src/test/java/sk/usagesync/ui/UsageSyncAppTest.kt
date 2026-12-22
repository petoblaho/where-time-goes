package sk.usagesync.ui

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import java.time.LocalDate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import org.junit.Assert.assertNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import sk.usagesync.core.data.AppCategory
import sk.usagesync.core.data.Category
import sk.usagesync.core.data.DatabaseKeyException
import sk.usagesync.core.data.HistorySettings
import sk.usagesync.core.data.PauseMode
import sk.usagesync.core.data.PauseRule
import sk.usagesync.core.data.TimeBack
import sk.usagesync.core.tools.DailyTotals
import sk.usagesync.core.tools.DayTotal
import sk.usagesync.core.tools.RankedApp
import sk.usagesync.core.tools.TopApps
import sk.usagesync.summary.SummaryState
import sk.usagesync.ui.theme.UsageSyncTheme

@RunWith(RobolectricTestRunner::class)
// English formats ("Sat 31 Oct", "1.5 MB") on any build machine, and the size of a real phone.
@Config(sdk = [35], qualifiers = "en-rUS-w390dp-h844dp")
class UsageSyncAppTest {

    @get:Rule
    val compose = createComposeRule()

    private val today = LocalDate.of(2026, 12, 10)
    private val min = 60_000L

    /** Records every day load; answers with [answer] (an exception is thrown). */
    private inner class FakeLoader(var answer: suspend (LocalDate, Boolean) -> DayUsage) : UsageSource {
        val calls = mutableListOf<Pair<LocalDate, Boolean>>()
        val trendCalls = mutableListOf<Pair<LocalDate, Int>>()
        val appCalls = mutableListOf<String>()
        val appEnds = mutableListOf<LocalDate>()
        override suspend fun day(day: LocalDate, includeSystem: Boolean): DayUsage {
            calls += day to includeSystem
            return answer(day, includeSystem)
        }
        override suspend fun trend(end: LocalDate, days: Int): Trend {
            trendCalls += end to days
            val range = (0 until days).map { end.minusDays(days - 1L - it) }
            val totals = DailyTotals(range.map { DayTotal(it, if (it == end) 100 * min else null, if (it == end) 12 else null) }, 100.0 * min)
            return Trend(range, totals, sampleDay.apps)
        }
        override suspend fun appHistory(pkg: String, end: LocalDate, days: Int): AppHistory {
            appCalls += pkg
            appEnds += end
            val range = (0 until days).map { end.minusDays(days - 1L - it) }
            return AppHistory(pkg, "YouTube", range.map { AppHistoryDay(it, 2 * min, 7) }, share = 0.75)
        }
        var settingsAnswer: () -> SettingsInfo = { SettingsInfo(3 * 1024 * 1024 / 2, today.minusDays(40), 41, null) }
        override suspend fun settings() = settingsAnswer()
        var history = HistorySettings()
        var daysToDelete = 0
        override suspend fun history() = history
        override suspend fun daysToDelete(settings: HistorySettings) = daysToDelete
        override suspend fun changeHistory(settings: HistorySettings) { history = settings }
        val deletedBefore = mutableListOf<LocalDate>()
        override suspend fun daysBefore(day: LocalDate) = daysToDelete
        override suspend fun deleteBefore(day: LocalDate) { deletedBefore += day }
        val chosenCategories = mutableListOf<Pair<String, Category?>>()
        override suspend fun chooseCategory(pkg: String, category: Category?) { chosenCategories += pkg to category }
        val own = mutableListOf<Category>()
        val inCategory = mutableMapOf<String, Category?>()
        override suspend fun chooseCategories(pkgs: List<String>, category: Category?) { pkgs.forEach { inCategory[it] = category } }
        var categoryAppsError: String? = null
        override suspend fun categorySetup(end: LocalDate) = if (categoryAppsError != null) CategorySetup(builtInCategories() + own, emptyList(), categoryAppsError) else CategorySetup(
            builtInCategories().dropLast(1) + own + Category.OTHER,
            sampleDay.apps.apps.map { app ->
                // As in the preferences: a choice of a category that is gone counts as none.
                CategorizedApp(app.pkg, app.label, Category.OTHER, inCategory[app.pkg]?.takeIf { c -> !c.isCustom || own.any { it.id == c.id } })
            },
        )
        override suspend fun createCategory(name: String) = Category("custom:${own.size}", name.trim()).also { own += it }
        override suspend fun renameCategory(id: String, name: String) {
            own.replaceAll { if (it.id == id) it.copy(label = name) else it }
        }
        override suspend fun deleteCategory(id: String) { own.removeAll { it.id == id } }
        val pauses = mutableMapOf<String, PauseRule>()
        var canShowPause = true
        override suspend fun pauseSetup(end: LocalDate) =
            PauseSetup(sampleDay.apps.apps.map { PauseApp(it.pkg, it.label, pauses[it.pkg]) }, canShow = canShowPause)
        override suspend fun pauseState() = PauseState(pauses.size, canShowPause)
        override suspend fun pauseApp(pkg: String) = sampleDay.apps.apps.find { it.pkg == pkg }?.let { PauseAppSetup(PauseApp(pkg, it.label, pauses[pkg]), canShowPause) }
        var beforeSave: suspend () -> Unit = {}
        override suspend fun savePause(rule: PauseRule) {
            beforeSave()
            pauses[rule.pkg] = rule
        }
        override suspend fun removePause(pkg: String) { pauses.remove(pkg) }
        var summary = SummaryState()
        override suspend fun summaryState() = summary
        override suspend fun summaryText() = "Where Time Goes: phone use summary"
        override suspend fun stopSummary() { summary = SummaryState() }
        override fun device() = DeviceInfo("0.4-local", batteryUnrestricted = false)
    }

    private val sampleDay = DayUsage(
        TopApps(
            totalMs = 100 * min,
            totalLaunches = 12,
            apps = listOf(
                RankedApp(1, "com.google.android.youtube", "YouTube", 75 * min, 4, 0.75),
                RankedApp(2, "com.instagram.android", "Instagram", 25 * min, 8, 0.25),
            ),
        ),
        updatedAt = null,
    )
    private val emptyDay = DayUsage(TopApps(0, 0, emptyList()), updatedAt = 1L)
    private val neverCollected = DayUsage(TopApps(0, 0, emptyList()), updatedAt = null)
    private var now = today

    private var backDispatcher: OnBackPressedDispatcher? = null

    /** The system's back, not the button on the screen. */
    private fun pressBack() {
        compose.runOnIdle { backDispatcher!!.onBackPressed() }
        compose.waitForIdle()
    }

    private fun setApp(
        access: Boolean,
        onOpen: () -> Unit = {},
        onBattery: () -> Unit = {},
        onCode: () -> Unit = {},
        onOverlay: () -> Unit = {},
        collect: suspend () -> Int = { awaitCancellation() },
        loader: UsageSource = FakeLoader { _, _ -> sampleDay },
    ) {
        compose.setContent {
            backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            UsageSyncTheme {
                UsageSyncApp(
                    hasUsageAccess = { access },
                    openUsageAccessSettings = onOpen,
                    collectNow = collect,
                    source = loader,
                    today = { now },
                    openBatterySettings = onBattery,
                    openSourceCode = onCode,
                    openOverlaySettings = onOverlay,
                )
            }
        }
    }

    /** Scrolling stops when the row is just visible, which can be behind the navigation, so go on a bit. */
    private fun clickSetting(title: String) = clickAboveNav { compose.onNodeWithText(title) }

    /** Opens the Settings tab and the page behind its row [title]. */
    private fun openPage(title: String) {
        openTab("Settings")
        clickSetting(title)
    }

    /** Opens a category name field, types [text] and confirms with [confirm]. */
    private fun nameDialog(open: () -> Unit, text: String, confirm: String, replace: Boolean = false) {
        open()
        val field = compose.onNode(hasSetTextAction())
        if (replace) field.performTextReplacement(text) else field.performTextInput(text)
        clickAboveNav { compose.onNodeWithText(confirm) }
    }

    /** Clicks something in a list that may be below the screen's end or behind the navigation. */
    private fun clickInList(matcher: SemanticsMatcher) {
        compose.onNode(hasScrollAction()).performScrollToNode(matcher)
        clickAboveNav { compose.onNode(matcher) }
    }

    /** Scrolls [node] into view and out from under the floating navigation, then clicks it. */
    private fun clickAboveNav(node: () -> SemanticsNodeInteraction) {
        node().performScrollTo()
        // App detail has no navigation.
        val nav = compose.onAllNodesWithContentDescription("Trends").fetchSemanticsNodes().firstOrNull()?.boundsInRoot
        if (nav != null && node().getUnclippedBoundsInRoot().bottom.value > nav.top / compose.density.density) {
            compose.onNode(hasScrollAction()).performTouchInput { swipeUp(startY = centerY, endY = centerY - 150f) }
        }
        node().performClick()
    }

    /** Tabs that aren't current show only their icon. */
    private fun openTab(label: String) = compose.onNodeWithContentDescription(label).performClick()

    @Test
    fun `without usage access the onboarding opens the settings`() {
        var opened = 0
        setApp(access = false, onOpen = { opened++ })

        compose.onNodeWithText("Open Usage access settings").performClick()

        assertEquals(1, opened)
        compose.onNodeWithText("Today").assertDoesNotExist()
    }

    @Test
    fun `without usage access nothing is collected`() {
        var runs = 0
        setApp(access = false, collect = { ++runs })
        compose.waitForIdle()

        assertEquals(0, runs)
    }

    @Test
    fun `every tab shows the app name at the top`() {
        setApp(access = true)

        compose.onNodeWithText("Where Time Goes").assertIsDisplayed()
        for (tab in listOf("Trends", "Insights", "Settings")) {
            openTab(tab)
            compose.onNodeWithText("Where Time Goes").assertIsDisplayed()
        }
    }

    @Test
    fun `today shows the total and each app`() {
        setApp(access = true)

        compose.onNodeWithText("1h 40m").assertIsDisplayed()
        compose.onNodeWithText("12 launches", substring = true).assertIsDisplayed()
        compose.onNodeWithText("YouTube").assertIsDisplayed()
        compose.onNodeWithText("1h 15m").assertIsDisplayed()
        compose.onNodeWithText("8 launches · 25 %").assertIsDisplayed()
    }

    @Test
    fun `today is compared with yesterday and split by hour`() {
        setApp(access = true, loader = FakeLoader { _, _ -> sampleDay.copy(previousMs = 138 * min, hours = mapOf(9 to 60 * min, 20 to 40 * min)) })

        compose.onNodeWithText("38m less than all of yesterday").assertIsDisplayed()
        compose.onNodeWithText("By hour").assertIsDisplayed()
        compose.onNodeWithContentDescription("Most between 9:00 and 10:00", substring = true).assertIsDisplayed()
    }

    @Test
    fun `an info icon shows what a number means in a small popup`() {
        setApp(access = true)
        val hint = "Time apps were on the screen this day"

        compose.onNodeWithText(hint, substring = true).assertDoesNotExist()
        compose.onNodeWithText("Screen time").performClick()
        compose.onNodeWithText(hint, substring = true).assertIsDisplayed()
        // A tap on the popup closes it.
        compose.onNodeWithText(hint, substring = true).performClick()
        compose.onNodeWithText(hint, substring = true).assertDoesNotExist()
    }

    @Test
    fun `the list hint follows the apps or categories switch`() {
        setApp(access = true)
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Top"))

        clickAboveNav { compose.onNodeWithText("Top") }
        compose.onNodeWithText("The percentage is its part", substring = true).performClick()
        clickAboveNav { compose.onNodeWithText("Categories") }
        clickAboveNav { compose.onNodeWithText("Top") }
        compose.onNodeWithText("grouped by kind of app", substring = true).assertExists()
    }

    @Test
    fun `with a usual day, today is compared with what is usual by now`() {
        // 100 minutes so far (the sample day's total) against a usual 2 hours by this time.
        setApp(access = true, loader = FakeLoader { _, _ -> sampleDay.copy(previousMs = 138 * min, usualByNowMs = 120.0 * min) })

        compose.onNodeWithText("20m less than usual by now").assertIsDisplayed()
        compose.onNodeWithText("yesterday", substring = true).assertDoesNotExist()
    }

    @Test
    fun `without a day before or stored hours their parts are left out`() {
        setApp(access = true)

        compose.onNodeWithText("yesterday", substring = true).assertDoesNotExist()
        compose.onNodeWithText("By hour").assertDoesNotExist()
    }

    @Test
    fun `an empty day says so`() {
        setApp(access = true, loader = FakeLoader { _, _ -> emptyDay })

        compose.onNodeWithText("No app use recorded for this day.").assertIsDisplayed()
    }

    @Test
    fun `a day that isn't stored isn't shown as a day without use`() {
        setApp(access = true, loader = FakeLoader { _, _ -> emptyDay.copy(hasData = false) })

        compose.onNodeWithText("No data stored for this day.").assertIsDisplayed()
        compose.onNodeWithText("0m").assertDoesNotExist()
    }

    @Test
    fun `before the first collection the screen says nothing was collected yet`() {
        setApp(access = true, loader = FakeLoader { _, _ -> neverCollected })

        compose.onNodeWithText("Nothing collected yet", substring = true).assertIsDisplayed()
    }

    @Test
    fun `a lost database key is explained without a retry button`() {
        setApp(access = true, loader = FakeLoader { _, _ -> throw DatabaseKeyException("gone", null) })

        compose.onNodeWithText("key of the usage database is no longer available", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Try again").assertDoesNotExist()
    }

    @Test
    fun `after midnight the screen follows the new day`() {
        var runs = 0
        val loader = FakeLoader { _, _ -> sampleDay }
        setApp(access = true, collect = { ++runs }, loader = loader)
        compose.waitForIdle()

        now = today.plusDays(1)
        clickInList(hasContentDescription("Collect now")) // any recomposition picks up the date
        compose.waitForIdle()

        assertEquals(today.plusDays(1), loader.calls.last().first)
        compose.onNodeWithContentDescription("Next day").assertIsNotEnabled()
    }

    @Test
    fun `a reload after collecting keeps the list`() {
        var runs = 0
        setApp(access = true, collect = { ++runs })
        compose.onNodeWithText("YouTube").assertIsDisplayed()

        clickInList(hasContentDescription("Collect now"))

        compose.onNodeWithText("YouTube").assertIsDisplayed()
    }

    @Test
    fun `a database error shows a message and can be retried`() {
        val loader = FakeLoader { _, _ -> throw IllegalStateException("key missing") }
        setApp(access = true, loader = loader)
        compose.onNodeWithText("Couldn't read the usage database: key missing").assertIsDisplayed()

        loader.answer = { _, _ -> sampleDay }
        compose.onNodeWithText("Try again").performClick()

        compose.onNodeWithText("YouTube").assertIsDisplayed()
    }

    @Test
    fun `days can be browsed back but not into the future`() {
        val loader = FakeLoader { _, _ -> sampleDay }
        setApp(access = true, loader = loader)
        compose.onNodeWithContentDescription("Next day").assertIsNotEnabled()

        compose.onNodeWithContentDescription("Previous day").performClick()
        compose.onNodeWithText("Yesterday").assertIsDisplayed()
        compose.onNodeWithContentDescription("Previous day").performClick()

        compose.onNodeWithText("Tue 8 Dec").assertIsDisplayed()
        assertEquals(today.minusDays(2), loader.calls.last().first)
    }

    @Test
    fun `the system filter is passed to the query`() {
        val loader = FakeLoader { _, _ -> sampleDay }
        setApp(access = true, loader = loader)
        compose.waitForIdle()
        assertEquals(false, loader.calls.last().second)

        clickInList(hasText("Include system apps"))
        compose.waitForIdle()

        assertEquals(true, loader.calls.last().second)
    }

    @Test
    fun `a finished collection reloads the day`() {
        var runs = 0
        val loader = FakeLoader { _, _ -> sampleDay }
        setApp(access = true, collect = { ++runs }, loader = loader)
        compose.waitForIdle()
        val loadsAfterStart = loader.calls.size

        clickInList(hasContentDescription("Collect now"))
        compose.waitForIdle()

        assertEquals(2, runs) // once on resume, once on the button
        assertEquals(loadsAfterStart + 1, loader.calls.size)
    }

    @Test
    fun `the navigation bar switches screens`() {
        setApp(access = true)

        openTab("Trends")
        compose.onNodeWithText("7 days").assertIsDisplayed()

        openTab("Settings")
        compose.onNodeWithText("Version").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `the navigation keeps its width and stays easy to tap whichever tab is current`() {
        setApp(access = true)

        for (tab in listOf("Trends", "Insights", "Settings", "Today")) {
            openTab(tab)
            compose.waitForIdle()
            val tabs = compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
            tabs.assertCountEquals(4)
            val bounds = (0..3).map { tabs[it].getUnclippedBoundsInRoot() }
            // 390 dp wide: 16 dp beside the pill and 8 dp inside it, on each side.
            assertEquals("left edge on $tab", 24f, bounds.first().left.value, 1f)
            assertEquals("right edge on $tab", 366f, bounds.last().right.value, 1f)
            for (b in bounds) {
                assertEquals("height on $tab", 56f, b.height.value, 1f)
                assertTrue("a tab is only ${b.width} wide on $tab", b.width >= 56.dp)
            }
        }
    }

    @Test
    fun `the navigation sits just above the system bar, or near the edge without one`() {
        assertEquals(28.dp, navBottom(24.dp))
        assertEquals(12.dp, navBottom(0.dp))
    }

    @Test
    fun `the end of the list can be scrolled clear of the floating navigation`() {
        val many = (1..30).map { RankedApp(it, "app$it", "App number $it", (31 - it) * min, 1, 0.03) }
        setApp(access = true, loader = FakeLoader { _, _ -> DayUsage(TopApps(465 * min, 30, many), updatedAt = null) })
        clickInList(hasText("Show all 30 apps"))

        compose.onNode(hasScrollAction()).performScrollToNode(hasContentDescription("Collect now"))
        compose.onNode(hasScrollAction()).performTouchInput { swipeUp() }

        val last = compose.onNodeWithContentDescription("Collect now").getUnclippedBoundsInRoot()
        val nav = compose.onNodeWithContentDescription("Trends").getUnclippedBoundsInRoot()
        assertTrue("the list ends at ${last.bottom}, navigation starts at ${nav.top}", last.bottom <= nav.top)
    }

    @Test
    fun `the list shows the top apps, and all of them when asked`() {
        val many = (1..7).map { RankedApp(it, "app$it", "App number $it", (8 - it) * min, 1, 0.1) }
        setApp(access = true, loader = FakeLoader { _, _ -> DayUsage(TopApps(28 * min, 7, many), updatedAt = null) })
        val list = compose.onNode(hasScrollAction())

        list.performScrollToNode(hasText("App number 5"))
        compose.onNodeWithText("App number 6").assertDoesNotExist()
        clickInList(hasText("Show all 7 apps"))

        list.performScrollToNode(hasText("App number 7"))
        list.performScrollToNode(hasText("Show top 5"))
    }

    @Test
    fun `today shows the time kept once there is some`() {
        setApp(access = true, loader = FakeLoader { _, _ -> sampleDay.copy(timeBack = TimeBack(130 * min, 14)) })

        compose.onNodeWithText("Time back: 2h 10m, from 14 pauses").assertIsDisplayed()
        compose.onNodeWithContentDescription("Previous day").performClick()
        compose.onNodeWithText("Time back", substring = true).assertDoesNotExist()
    }

    @Test
    fun `a short list has no button to show more`() {
        setApp(access = true)

        compose.onNodeWithText("YouTube").assertIsDisplayed()
        compose.onNodeWithText("Show all", substring = true).assertDoesNotExist()
        // Settings says where the data lives; Today doesn't repeat it.
        compose.onNodeWithText("Phone only").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "en-rUS-w780dp-h300dp-land")
    fun `on a short screen an error can be scrolled to its button`() {
        var fail = true
        setApp(access = true, loader = FakeLoader { _, _ -> if (fail) error("disk I/O") else sampleDay })

        fail = false
        compose.onNode(hasScrollAction()).performTouchInput { swipeUp() }
        compose.onNodeWithText("Try again").performClick()

        compose.onNodeWithText("Try again").assertDoesNotExist()
    }

    @Test
    fun `back from a detail returns to the same place in the list`() {
        val many = (1..30).map { RankedApp(it, "app$it", "App number $it", (31 - it) * min, 1, 0.03) }
        setApp(access = true, loader = FakeLoader { _, _ -> delay(50); DayUsage(TopApps(465 * min, 30, many), updatedAt = 1L) })
        fun awaitDay() = compose.waitUntil { compose.onAllNodesWithText("updated", substring = true).fetchSemanticsNodes().isNotEmpty() || compose.onAllNodesWithText("App number", substring = true).fetchSemanticsNodes().isNotEmpty() }
        awaitDay()
        clickInList(hasText("Show all 30 apps"))
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("App number 20"))

        compose.onNodeWithText("App number 20").performClick()
        compose.onNodeWithContentDescription("Back").performClick()
        awaitDay()

        compose.onNodeWithText("App number 20").assertIsDisplayed()
    }

    @Test
    fun `part of a past day isn't compared with a whole day`() {
        setApp(access = true, loader = FakeLoader { _, _ -> sampleDay.copy(previousMs = 138 * min, partial = true) })
        compose.onNodeWithText("38m less than all of yesterday").assertIsDisplayed() // today is always partial

        compose.onNodeWithContentDescription("Previous day").performClick()

        compose.onNodeWithText("Only part of this day was collected.").assertIsDisplayed()
        compose.onNodeWithText("less than", substring = true).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h640dp", fontScale = 1.5f)
    fun `with a large font on a narrow screen collecting keeps its button`() {
        setApp(access = true)

        compose.onNode(hasScrollAction()).performScrollToNode(hasContentDescription("Collect now"))
        compose.onNodeWithContentDescription("Collect now").assertWidthIsAtLeast(40.dp)
    }

    @Test
    fun `a detail has a back button instead of the navigation`() {
        setApp(access = true)

        compose.onNodeWithText("YouTube").performClick()

        compose.onNodeWithContentDescription("Back").assertIsDisplayed()
        compose.onNodeWithContentDescription("Trends").assertDoesNotExist()
    }

    @Test
    fun `a failed collection stays visible across a tab switch`() {
        setApp(access = true, collect = { error("binder died") })
        compose.onNodeWithText("Collection failed: binder died").assertIsDisplayed()

        openTab("Settings")
        openTab("Today")

        compose.onNodeWithText("Collection failed: binder died").assertIsDisplayed()
    }

    @Test
    fun `trends show the average and switch between 7 and 30 days`() {
        val loader = FakeLoader { _, _ -> sampleDay }
        setApp(access = true, loader = loader)
        openTab("Trends")

        compose.onNodeWithText("1h 40m").assertIsDisplayed()
        compose.onNodeWithText("30 days").performClick()
        compose.waitForIdle()

        assertEquals(today to 30, loader.trendCalls.last())
    }

    @Test
    fun `tapping an app opens its detail, and back returns`() {
        val loader = FakeLoader { _, _ -> sampleDay }
        setApp(access = true, loader = loader)

        compose.onNodeWithText("YouTube").performClick()
        compose.onNodeWithText("7-day total").assertIsDisplayed()
        // Shown instead of the package name.
        compose.onNodeWithText("About 7 opens a day · under a minute each").assertIsDisplayed()
        compose.onNodeWithText("com.google.android.youtube").assertDoesNotExist()
        assertEquals("com.google.android.youtube", loader.appCalls.last())

        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("8 launches · 25 %").assertIsDisplayed()
    }

    @Test
    fun `categories add up the apps and open to show them`() {
        val categorized = sampleDay.copy(
            categories = mapOf(
                "com.google.android.youtube" to Category.of(AppCategory.VIDEO),
                "com.instagram.android" to Category.of(AppCategory.SOCIAL),
            ),
        )
        setApp(access = true, loader = FakeLoader { _, _ -> categorized })
        val list = compose.onNode(hasScrollAction())

        list.performScrollToNode(hasText("Top"))
        compose.onNodeWithText("Categories").performClick()
        list.performScrollToNode(hasText("Social"))
        compose.onNodeWithText("1 app · 8 launches · 25 %").assertExists()
        compose.onNodeWithText("Instagram").assertDoesNotExist()

        compose.onNodeWithText("Social").performClick()
        list.performScrollToNode(hasText("Instagram"))
        compose.onNodeWithText("Instagram").assertExists()
    }

    @Test
    fun `the category can be changed in the detail`() {
        val loader = FakeLoader { _, _ -> sampleDay }
        setApp(access = true, loader = loader)

        compose.onNodeWithText("YouTube").performClick()
        compose.onNodeWithContentDescription("Category: Other. Change category").performClick()
        compose.onNodeWithText("Video").performClick()
        compose.waitForIdle()

        assertEquals(listOf("com.google.android.youtube" to Category.of(AppCategory.VIDEO)), loader.chosenCategories)
        compose.onNodeWithContentDescription("Category: Video. Change category").assertExists()
    }

    @Test
    fun `the name field passes on what was typed`() {
        var named: String? = null
        compose.setContent {
            UsageSyncTheme { CategoryNameField("Create", onCancel = {}, onConfirm = { named = it }) }
        }
        compose.onNode(hasSetTextAction()).performTextInput("Evening")
        compose.onNodeWithText("Create").performClick()
        assertEquals("Evening", named)
    }

    @Test
    fun `a new category can be made from the detail and holds the app`() {
        val loader = FakeLoader { _, _ -> sampleDay }
        setApp(access = true, loader = loader)

        compose.onNodeWithText("YouTube").performClick()
        nameDialog(open = { compose.onNodeWithText("New category").performClick() }, "Evening", "Create")
        compose.waitForIdle()

        assertEquals(listOf("Evening"), loader.own.map { it.label })
        assertEquals(listOf("com.google.android.youtube" to loader.own.single()), loader.chosenCategories)
        compose.onNodeWithContentDescription("Category: Evening. Change category").assertExists()
    }

    @Test
    fun `a new category asks for its apps, and can be renamed and deleted`() {
        val loader = FakeLoader { _, _ -> sampleDay }
        setApp(access = true, loader = loader)
        openPage("Categories")
        compose.onNodeWithText("YouTube, Instagram").assertExists() // both in Other

        nameDialog(open = { clickSetting("Add category") }, "Work", "Create")
        compose.waitForIdle()
        compose.onNodeWithText("Add to Work").assertExists()
        compose.onNodeWithText("Pick apps to add").assertIsNotEnabled()
        compose.onNodeWithText("YouTube").performClick()
        compose.onNodeWithText("Instagram").performClick()
        compose.onNodeWithText("Add 2 apps").performClick()
        compose.waitForIdle()
        assertEquals(setOf("com.google.android.youtube", "com.instagram.android"), loader.inCategory.filterValues { it == loader.own.single() }.keys)
        compose.onNodeWithText("Instagram").assertExists()

        nameDialog(open = { compose.onNodeWithText("Rename").performClick() }, "Job", "Save", replace = true)
        compose.waitForIdle()
        assertEquals(listOf("Job"), loader.own.map { it.label })

        compose.onNodeWithText("Delete").performClick()
        compose.onNodeWithText("Delete category").performClick()
        compose.waitForIdle()
        assertTrue(loader.own.isEmpty())
        compose.onNodeWithText("Job").assertDoesNotExist()
        compose.onNodeWithText("YouTube, Instagram").assertExists()
    }

    @Test
    fun `an app is moved out of a built-in category and back to automatic`() {
        val loader = FakeLoader { _, _ -> sampleDay }
        setApp(access = true, loader = loader)
        openPage("Categories")
        clickSetting("Other")
        compose.onNodeWithText("Rename").assertDoesNotExist()

        compose.onNodeWithContentDescription("Move YouTube").performClick()
        compose.onNodeWithText("Automatic", substring = true).assertDoesNotExist() // it is there by itself
        compose.onNodeWithText("Video").performClick()
        compose.waitForIdle()
        assertEquals(Category.of(AppCategory.VIDEO), loader.inCategory["com.google.android.youtube"])
        compose.onNodeWithText("YouTube").assertDoesNotExist()

        compose.onNodeWithContentDescription("Back").performClick()
        clickSetting("Video")
        compose.onNodeWithContentDescription("Move YouTube").performClick()
        compose.onNodeWithText("Automatic (Other)").performClick()
        compose.waitForIdle()
        assertNull(loader.inCategory["com.google.android.youtube"])
        compose.onNodeWithText("No apps yet").assertExists()
    }

    @Test
    fun `own categories can be made when the apps can't be read`() {
        val loader = FakeLoader { _, _ -> sampleDay }
        loader.categoryAppsError = "The database is gone"
        setApp(access = true, loader = loader)
        openPage("Categories")
        compose.onNodeWithText("The database is gone").assertExists()

        nameDialog(open = { clickSetting("Add category") }, "Work", "Create")
        compose.waitForIdle()
        assertEquals(listOf("Work"), loader.own.map { it.label })
    }

    @Test
    fun `apps to add are found by name, and back closes one screen at a time`() {
        setApp(access = true)
        openPage("Categories")
        clickSetting("Video")
        compose.onNodeWithText("Add apps").performClick()

        compose.onNode(hasSetTextAction()).performTextInput("insta")
        compose.onNodeWithText("Instagram").assertExists()
        compose.onNodeWithText("YouTube").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).performTextReplacement("nothing like it")
        compose.onNodeWithText("No app called \"nothing like it\".").assertExists()

        pressBack()
        compose.onNodeWithText("Add apps").assertExists()
        pressBack()
        compose.onNodeWithText("Add category").assertExists()
        pressBack()
        compose.onNodeWithText("Version").assertExists()
    }

    @Test
    fun `apps in trends open their detail too`() {
        val loader = FakeLoader { _, _ -> sampleDay }
        setApp(access = true, loader = loader)
        openTab("Trends")

        compose.onNodeWithText("Top apps, last 7 days").assertExists()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("YouTube"))
        compose.onNodeWithText("YouTube").performClick()

        compose.onNodeWithContentDescription("Back").assertIsDisplayed()
        assertEquals("com.google.android.youtube", loader.appCalls.last())
    }

    @Test
    fun `back from a detail keeps the day and filter, and the detail ends on that day`() {
        val loader = FakeLoader { _, _ -> sampleDay }
        setApp(access = true, loader = loader)
        compose.onNodeWithContentDescription("Previous day").performClick()
        clickInList(hasText("Include system apps"))

        compose.onNodeWithText("YouTube").performClick()
        compose.onNodeWithContentDescription("Back").assertIsDisplayed()
        assertEquals(today.minusDays(1), loader.appEnds.last())
        compose.onNodeWithContentDescription("Back").performClick()

        compose.onNodeWithText("Yesterday").assertIsDisplayed()
        compose.waitForIdle()
        assertEquals(today.minusDays(1) to true, loader.calls.last())
    }

    @Test
    fun `trends day view steps back to earlier days and not past today`() {
        val loader = FakeLoader { _, _ -> sampleDay }
        setApp(access = true, loader = loader)
        openTab("Trends")
        compose.onNodeWithText("Day").performClick()
        compose.waitForIdle()
        assertEquals(today to 1, loader.trendCalls.last())
        compose.onNodeWithContentDescription("Next day").assertIsNotEnabled()

        compose.onNodeWithContentDescription("Previous day").performClick()
        compose.onNodeWithContentDescription("Previous day").performClick()
        compose.waitForIdle()
        assertEquals(today.minusDays(2) to 1, loader.trendCalls.last())
        compose.onNodeWithText("Screen time").assertIsDisplayed()

        compose.onNodeWithContentDescription("Next day").performClick()
        compose.waitForIdle()
        assertEquals(today.minusDays(1) to 1, loader.trendCalls.last())
        compose.onNodeWithText("Yesterday").assertIsDisplayed()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Top apps yesterday"))

        // 7 and 30 days always end today, and Day starts from today again.
        compose.onNodeWithText("7 days").performClick()
        compose.waitForIdle()
        assertEquals(today to 7, loader.trendCalls.last())
        compose.onNodeWithText("Day").performClick()
        compose.waitForIdle()
        assertEquals(today to 1, loader.trendCalls.last())
    }

    @Test
    fun `an app opened from an earlier day in trends opens on that day`() {
        val loader = FakeLoader { _, _ -> sampleDay }
        setApp(access = true, loader = loader)
        openTab("Trends")
        compose.onNodeWithText("Day").performClick()
        compose.onNodeWithContentDescription("Previous day").performClick()
        compose.onNodeWithContentDescription("Previous day").performClick()
        compose.waitForIdle()

        compose.onNode(hasScrollAction()).performScrollToNode(hasText("YouTube"))
        compose.onNodeWithText("YouTube").performClick()
        compose.waitForIdle()

        assertEquals(today.minusDays(2), loader.appEnds.last())
    }

    @Test
    fun `trends keep the chosen period across a detail`() {
        val loader = FakeLoader { _, _ -> sampleDay }
        setApp(access = true, loader = loader)
        openTab("Trends")
        compose.onNodeWithText("30 days").performClick()
        compose.waitForIdle()

        compose.onNode(hasScrollAction()).performScrollToNode(hasText("YouTube"))
        compose.onNodeWithText("YouTube").performClick()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()

        assertEquals(30, loader.trendCalls.last().second)
    }

    @Test
    fun `settings show the stored history and open the system settings`() {
        var usage = 0
        var battery = 0
        var code = 0
        setApp(access = true, onOpen = { usage++ }, onBattery = { battery++ }, onCode = { code++ })
        openTab("Settings")

        compose.onNodeWithText("Optimised").assertExists()
        compose.onNodeWithText("0.4-local").assertExists()

        // To the end, where everything is clear of the floating navigation.
        compose.onNode(hasScrollAction()).performTouchInput { repeat(5) { swipeUp() } }
        compose.onNodeWithText("Usage access").performClick()
        compose.onNodeWithText("Battery").performClick()
        compose.onNodeWithText("Source code").performClick()
        assertEquals(1, usage)
        assertEquals(1, battery)
        assertEquals(1, code)

        clickSetting("Data and history")
        compose.onNodeWithText("Sat 31 Oct").assertExists()
        compose.onNodeWithText("41").assertExists()
        compose.onNodeWithText("1.5 MB").assertExists()
        compose.onNodeWithText("Never").assertExists()
    }

    @Test
    fun `every settings row opens its page, and back returns to the settings`() {
        setApp(access = true)
        openTab("Settings")
        val inside = mapOf(
            "Pause before opening" to "Before an app you choose opens",
            "Categories" to "Add category",
            "Data and history" to "Phone only",
            "Summary for an assistant" to "See what it says",
            "Language" to "Slovenčina",
        )
        inside.forEach { (row, text) ->
            clickSetting(row)
            compose.onNodeWithText(text, substring = true).assertExists()
            compose.onNodeWithContentDescription("Trends").assertDoesNotExist()
            compose.onNodeWithContentDescription("Back").performClick()
            compose.onNodeWithText("Version").assertExists()
        }
    }

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h2400dp", fontScale = 2f)
    fun `with a large font a settings value goes under its title`() {
        setApp(access = true)
        openTab("Settings")

        val title = compose.onNodeWithText("Battery", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val value = compose.onNodeWithText("Optimised", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("value at ${value.top}, title ends at ${title.bottom}", value.top >= title.bottom)
    }

    @Test
    fun `places that don't exist yet can't be chosen`() {
        setApp(access = true)
        openPage("Data and history")

        compose.onNodeWithText("Phone only").assertExists()
        compose.onNodeWithText("Planned for later", substring = true).assertHasNoClickAction()
        compose.onNodeWithText("Sync to cloud").assertDoesNotExist()
        compose.onNodeWithText("Phone + relay connector").assertDoesNotExist()
    }

    @Test
    fun `the summary file is off by default and its text can be read first`() {
        setApp(access = true)
        openPage("Summary for an assistant")
        compose.onNodeWithText("Yesterday and the last 7 days for an assistant", substring = true).assertExists()

        clickSetting("See what it says")

        compose.onNodeWithText("Where Time Goes: phone use summary").assertExists()
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithText("Where Time Goes: phone use summary").assertDoesNotExist()
    }

    @Test
    fun `with a summary file the settings don't say that nothing leaves the phone`() {
        val loader = FakeLoader { _, _ -> sampleDay }
        loader.summary = SummaryState(on = true, fileName = "where-time-goes.txt", place = "Drive")
        setApp(access = true, loader = loader)
        openPage("Data and history")
        compose.onNodeWithText("Nothing leaves this phone", substring = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Only on this phone").assertDoesNotExist()

        clickSetting("Summary for an assistant")
        compose.onNodeWithText("where-time-goes.txt, Drive. Last written: never", substring = true).assertExists()
        clickSetting("Write a summary file")
        compose.waitForIdle()
        assertEquals(false, loader.summary.on)

        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Only on this phone").assertExists()
        clickSetting("Data and history")
        compose.onNodeWithText("Nothing leaves this phone", substring = true).assertExists()
    }

    @Test
    fun `a pause is off until switched on, and everything about it belongs to the app`() {
        val loader = FakeLoader { _, _ -> sampleDay }
        loader.pauses["com.google.android.youtube"] = PauseRule("com.google.android.youtube", waitSeconds = 5, waitGrows = false)
        setApp(access = true, loader = loader)
        openTab("Settings")
        compose.onNodeWithText("On for 1 app").assertExists()
        clickSetting("Pause before opening")
        compose.onNodeWithText("Every open · 5 s wait").assertExists()
        clickSetting("Instagram")
        compose.onNodeWithText("At every open").assertDoesNotExist() // nothing to choose while it is off

        clickSetting("Pause before opening")
        compose.waitForIdle()
        val instagram = PauseRule("com.instagram.android")
        assertEquals(instagram, loader.pauses["com.instagram.android"])

        clickSetting("After a daily limit")
        compose.waitForIdle()
        clickSetting("1h")
        compose.waitForIdle()
        clickSetting("10 s")
        compose.waitForIdle()
        assertEquals(PauseRule("com.instagram.android", PauseMode.AFTER_LIMIT, 60, 10, false), loader.pauses["com.instagram.android"])
        compose.onNodeWithText("A card once the app has had 1h today", substring = true).assertExists()
        clickSetting("Grows")
        compose.waitForIdle()
        assertEquals(PauseRule("com.instagram.android", PauseMode.AFTER_LIMIT, 60, 3, true), loader.pauses["com.instagram.android"])
        // The other app kept its own.
        assertEquals(5, loader.pauses["com.google.android.youtube"]?.waitSeconds)

        clickSetting("Pause before opening")
        compose.waitForIdle()
        assertNull(loader.pauses["com.instagram.android"])
    }

    @Test
    fun `two quick taps on a pause both count`() {
        val loader = FakeLoader { _, _ -> sampleDay }
        loader.pauses["com.instagram.android"] = PauseRule("com.instagram.android")
        setApp(access = true, loader = loader)
        openPage("Pause before opening")
        clickSetting("Instagram")
        compose.waitForIdle()

        // Before anything saved is shown again.
        val gate = CompletableDeferred<Unit>()
        loader.beforeSave = { gate.await() }
        compose.onNodeWithText("After a daily limit").performClick()
        compose.onNodeWithText("10 s").performClick()
        gate.complete(Unit)
        compose.waitForIdle()

        assertEquals(PauseRule("com.instagram.android", PauseMode.AFTER_LIMIT, 30, 10, false), loader.pauses["com.instagram.android"])
    }

    @Test
    fun `the search in the pause list stays while an app is open`() {
        setApp(access = true)
        openPage("Pause before opening")
        compose.onNode(hasSetTextAction()).performTextInput("insta")
        compose.onNodeWithText("YouTube").assertDoesNotExist()
        compose.onNodeWithText("Instagram").performClick()
        compose.onNodeWithText("Pause before opening").assertExists()

        pressBack()
        compose.onNodeWithText("insta").assertExists()
        compose.onNodeWithText("YouTube").assertDoesNotExist()
        pressBack()
        compose.onNodeWithText("Version").assertExists()
    }

    @Test
    fun `an app's detail leads to its pause and back`() {
        val loader = FakeLoader { _, _ -> sampleDay }
        setApp(access = true, loader = loader)
        compose.onNodeWithText("YouTube").performClick()
        clickSetting("Pause before opening")
        clickSetting("Pause before opening") // the switch
        compose.waitForIdle()
        assertEquals(setOf("com.google.android.youtube"), loader.pauses.keys)

        pressBack()
        compose.onNodeWithText("App detail").assertExists()
        compose.onNodeWithText("Every open · wait grows").assertExists()
        pressBack()
        compose.onNodeWithContentDescription("Trends").assertExists()
    }

    @Test
    fun `a pause that can't show its card asks for the permission`() {
        var opened = 0
        val loader = FakeLoader { _, _ -> sampleDay }
        loader.canShowPause = false
        setApp(access = true, loader = loader, onOverlay = { opened++ })
        openPage("Pause before opening")
        clickSetting("YouTube")
        compose.onNodeWithText("Allow \"Appear on top\"").assertDoesNotExist() // it isn't switched on yet

        clickSetting("Pause before opening")
        compose.waitForIdle()
        clickSetting("Allow \"Appear on top\"")

        assertEquals(1, opened)

        // Said in the list and in Settings too: without it no card comes for any app.
        pressBack()
        compose.onNodeWithText("Allow \"Appear on top\"").assertExists()
        pressBack()
        compose.onNodeWithText("Can't show its card, a permission is missing").assertExists()
    }

    @Test
    fun `a change right before going back is still saved`() {
        val loader = FakeLoader { _, _ -> sampleDay }
        loader.pauses["com.instagram.android"] = PauseRule("com.instagram.android")
        setApp(access = true, loader = loader)
        openPage("Pause before opening")
        clickSetting("Instagram")
        val gate = CompletableDeferred<Unit>()
        loader.beforeSave = { gate.await() }
        compose.onNodeWithText("10 s").performClick()
        pressBack()
        gate.complete(Unit)
        compose.waitForIdle()
        assertEquals(10, loader.pauses["com.instagram.android"]?.waitSeconds)
    }

    @Test
    fun `settings keep the access buttons when the database can't be read`() {
        val loader = FakeLoader { _, _ -> sampleDay }
        loader.settingsAnswer = { throw DatabaseKeyException("gone", null) }
        setApp(access = true, loader = loader)
        openTab("Settings")

        compose.onNodeWithText("Battery").assertExists()
        compose.onNodeWithText("0.4-local").assertExists()
        clickSetting("Data and history")
        compose.onNodeWithText("key of the usage database is no longer available", substring = true).assertExists()
    }

    @Test
    fun `shortening the history deletes days only after a confirmation`() {
        val loader = FakeLoader { _, _ -> sampleDay }
        loader.daysToDelete = 12
        setApp(access = true, loader = loader)
        openPage("Data and history")

        clickSetting("30 days")
        compose.onNodeWithText("This deletes 12 stored days older than 30 days. They can't be brought back.").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        assertEquals(HistorySettings(), loader.history)

        clickSetting("30 days")
        compose.onNodeWithText("Delete").performClick()
        compose.waitForIdle()
        assertEquals(HistorySettings(keepDays = 30), loader.history)
    }

    @Test
    fun `days before a picked day are deleted only after a confirmation`() {
        val loader = FakeLoader { _, _ -> sampleDay }
        loader.settingsAnswer = { SettingsInfo(1_000, today.minusDays(40), 41, null) }
        loader.daysToDelete = 31
        setApp(access = true, loader = loader)
        openPage("Data and history")

        clickSetting("Delete before a date")
        // Nothing is picked at first; November 30 is the last day that can be.
        compose.onNodeWithText("Next").assertIsNotEnabled()
        compose.onNodeWithContentDescription("next month", substring = true).performClick()
        compose.onNodeWithText("Tuesday, December 1, 2026", substring = true).assertIsNotEnabled()
        compose.onNodeWithContentDescription("previous month", substring = true).performClick()
        compose.onNodeWithText("Monday, November 30, 2026", substring = true).performClick()
        compose.onNodeWithText("Next").performClick()
        compose.onNodeWithText("This deletes 31 stored days before November 30, 2026. They can't be brought back.").assertIsDisplayed()
        assertEquals(emptyList<LocalDate>(), loader.deletedBefore)

        compose.onNodeWithText("Delete").performClick()
        compose.waitForIdle()
        assertEquals(listOf(LocalDate.of(2026, 11, 30)), loader.deletedBefore)
        assertEquals(HistorySettings(), loader.history)
    }

    @Test
    fun `rotating keeps the date picker open, and a new one starts empty`() {
        val loader = FakeLoader { _, _ -> sampleDay }
        val restoration = StateRestorationTester(compose)
        restoration.setContent { UsageSyncTheme(false) { Column { HistorySection(loader, { today }) {} } } }
        compose.onNodeWithText("Delete before a date").performClick()
        compose.onNodeWithText("Monday, November 30, 2026", substring = true).performClick()

        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Next").assertIsEnabled()
        compose.onNodeWithText("Cancel").performClick()

        compose.onNodeWithText("Delete before a date").performClick()
        compose.onNodeWithText("Next").assertIsNotEnabled()
    }

    @Test
    fun `without old days there is no day to pick`() {
        val loader = FakeLoader { _, _ -> sampleDay }
        loader.settingsAnswer = { SettingsInfo(1_000, today.minusDays(10), 11, null) }
        setApp(access = true, loader = loader)
        openPage("Data and history")

        clickSetting("Delete before a date")

        compose.onNodeWithText("Nothing is old enough to delete yet.").assertExists()
        compose.onNodeWithText("Next").assertDoesNotExist()
    }

    @Test
    fun `a limit that deletes nothing is saved right away`() {
        val loader = FakeLoader { _, _ -> sampleDay }
        setApp(access = true, loader = loader)
        openPage("Data and history")

        clickSetting("365 days")
        compose.waitForIdle()

        assertEquals(HistorySettings(keepDays = 365), loader.history)
        compose.onNodeWithText("Delete history?").assertDoesNotExist()
    }

    @Test
    fun `turning hours off asks first, turning them on doesn't`() {
        val loader = FakeLoader { _, _ -> sampleDay }
        setApp(access = true, loader = loader)
        openPage("Data and history")

        clickSetting("Store time per hour")
        compose.waitForIdle()
        assertEquals(true, loader.history.keepHours)
        compose.onNodeWithText("Delete").performClick()
        compose.waitForIdle()
        assertEquals(false, loader.history.keepHours)

        clickSetting("Store time per hour")
        compose.waitForIdle()
        assertEquals(true, loader.history.keepHours)
    }
}

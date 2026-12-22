package sk.usagesync.ui

import android.app.Application
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import org.robolectric.Shadows.shadowOf
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import sk.usagesync.core.data.HistorySettings
import sk.usagesync.core.data.QuietStep
import sk.usagesync.core.tools.RankedApp
import sk.usagesync.ui.theme.UsageSyncTheme
import java.time.LocalDate
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w390dp-h844dp")
class InsightsScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private val today = LocalDate.of(2026, 12, 20)
    private val min = 60_000L

    private class Source(val answer: Insights) : UsageSource {
        val calls = mutableListOf<Pair<LocalDate, Int>>()
        override suspend fun insights(end: LocalDate, days: Int): Insights {
            calls += end to days
            return answer
        }
        val marked = mutableMapOf<QuietStep, String>()
        override suspend fun quietDone() = marked.toMap()
        override suspend fun markQuiet(step: QuietStep, pkg: String?) {
            if (pkg == null) marked.remove(step) else marked[step] = pkg
        }
        override suspend fun day(day: LocalDate, includeSystem: Boolean) = error("not used")
        override suspend fun trend(end: LocalDate, days: Int) = error("not used")
        override suspend fun appHistory(pkg: String, end: LocalDate, days: Int) = error("not used")
        override suspend fun settings() = error("not used")
        override suspend fun history() = HistorySettings()
        override suspend fun daysToDelete(settings: HistorySettings) = 0
        override suspend fun changeHistory(settings: HistorySettings) {}
        override suspend fun daysBefore(day: LocalDate) = 0
        override suspend fun deleteBefore(day: LocalDate) {}
        override fun device() = DeviceInfo("test", batteryUnrestricted = true)
    }

    private fun show(insights: Insights, onOpenApp: (String) -> Unit = {}): Source {
        val source = Source(insights)
        compose.setContent {
            UsageSyncTheme { InsightsScreen(source, dataVersion = 0, today = { today }, onOpenApp = onOpenApp) }
        }
        return source
    }

    private fun day(back: Long, pickups: Int, quick: Int) = InsightDay(
        today.minusDays(back),
        DayInsight(pickups, quick, 25 * min, LocalTime.of(7, 10), LocalTime.of(23, 30), 20 * min),
    )

    @Test
    fun `shows the week's habits and opens an app`() {
        val opened = mutableListOf<String>()
        val insights = Insights(
            days = (6 downTo 1).map { day(it.toLong(), pickups = 60, quick = 40) } +
                InsightDay(today, DayInsight(12, 8, 5 * min, LocalTime.of(7, 0), LocalTime.of(9, 0), 0), partial = true),
            mostOpened = listOf(RankedApp(1, "ig", "Instagram", 90 * min, 140, 0.4)),
        )
        val source = show(insights, onOpenApp = { opened += it })

        // One sentence per card says the number; the line under it adds today and the highest day.
        compose.onNodeWithText("You pick up your phone 60 times a day.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("12 today so far · Most: ", substring = true).assertExists()
        val list = compose.onNode(hasScrollAction())
        // Every number is on the screen without opening anything.
        list.performScrollToNode(hasText("7 of 10 pickups are quick checks.", substring = true))
        list.performScrollToNode(hasText("40 a day, each under 2 minutes", substring = true))
        // 40 of 60 pickups a day, and 8 of today's 12: 7 of 10.
        list.performScrollToNode(hasContentDescription("7 of 10 pickups"))
        list.performScrollToNode(hasText("Your longest session ran 25m.", substring = true))
        list.performScrollToNode(hasText("7:10", substring = true)) // the space before AM differs between JDKs
        list.performScrollToNode(hasText("20m a day goes to late night.", substring = true))
        list.performScrollToNode(hasText("You open Instagram 20 times a day.", substring = true))
        list.performScrollToNode(hasText("Instagram"))
        // 140 opens over the 7 days with habits.
        compose.onNodeWithText("20×").assertIsDisplayed()
        compose.onNodeWithText("Instagram").performClick()
        assertEquals(listOf("ig"), opened)
        list.performScrollToNode(hasText("A quieter phone: 0 of 3 done.", substring = true))
        assertEquals(listOf(today to 7), source.calls)
    }

    @Test
    fun `each card explains its number in a popup`() {
        show(Insights(days = (6 downTo 0).map { day(it.toLong(), pickups = 60, quick = 40) }, mostOpened = emptyList()))

        compose.onNodeWithContentDescription("About Pickups").performClick()
        compose.onNodeWithText("How many times a day you unlock the phone", substring = true).assertIsDisplayed()
    }

    @Test
    fun `one-time changes come from the week, open the system page and can be marked done`() {
        val insights = Insights(
            days = (6 downTo 1).map { day(it.toLong(), pickups = 60, quick = 40) },
            mostOpened = listOf(RankedApp(1, "ig", "Instagram", 90 * min, 140, 0.4)),
        )
        val source = show(insights)
        val list = compose.onNode(hasScrollAction())
        val app = ApplicationProvider.getApplicationContext<Application>()

        // The phone's day usually ends at 23:30, so grey is offered from an hour before.
        list.performScrollToNode(hasText("Grey screen from", substring = true))
        list.performScrollToNode(hasText("Open Bedtime mode"))
        compose.onNodeWithText("Open Bedtime mode").performClick()
        assertEquals("android.settings.BEDTIME_SETTINGS", shadowOf(app).nextStartedActivity.action)

        list.performScrollToNode(hasText("Open its notification settings"))
        compose.onNodeWithText("Open its notification settings").performClick()
        val opened = shadowOf(app).nextStartedActivity
        assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, opened.action)
        assertEquals("ig", opened.getStringExtra(Settings.EXTRA_APP_PACKAGE))

        list.performScrollToNode(hasContentDescription("Mark Instagram off the home screen as done"))
        compose.onNodeWithContentDescription("Mark Instagram off the home screen as done").performClick()
        compose.waitForIdle()
        assertEquals(mapOf(QuietStep.OFF_HOME_SCREEN to "ig"), source.marked.toMap())
        compose.onNodeWithText("A quieter phone: 1 of 3 done.", substring = true).assertExists()

        compose.onNodeWithContentDescription("Undo Instagram off the home screen").performClick()
        compose.waitForIdle()
        assertEquals(emptyMap<QuietStep, String>(), source.marked.toMap())
    }

    @Test
    fun `made changes show as done and can be undone`() {
        val insights = Insights(
            days = (6 downTo 1).map { day(it.toLong(), pickups = 60, quick = 40) },
            mostOpened = listOf(RankedApp(1, "ig", "Instagram", 90 * min, 140, 0.4)),
        )
        val source = Source(insights)
        source.marked += mapOf(QuietStep.GREY_EVENINGS to "", QuietStep.NOTIFICATIONS_OFF to "ig", QuietStep.OFF_HOME_SCREEN to "ig")
        compose.setContent {
            UsageSyncTheme { InsightsScreen(source, dataVersion = 0, today = { today }, onOpenApp = {}) }
        }
        val list = compose.onNode(hasScrollAction())

        list.performScrollToNode(hasText("A quieter phone: 3 of 3 done.", substring = true))
        list.performScrollToNode(hasContentDescription("Undo Instagram off the home screen"))
        compose.onNodeWithText("Open Bedtime mode").assertDoesNotExist()
    }

    @Test
    fun `an app with an old enough pause gets its before and after`() {
        val insights = Insights(
            days = (6 downTo 1).map { day(it.toLong(), pickups = 60, quick = 40) },
            mostOpened = emptyList(),
            pauseEffects = listOf(PauseEffect("yt", "YouTube", beforeMs = 72.0 * min, afterMs = 48.0 * min)),
        )
        show(insights)

        val spoken = "YouTube: 24 minutes a day less than before the pause (48 minutes, was 1 hour 12 minutes). A hint, not proof."
        compose.onNode(hasScrollAction()).performScrollToNode(hasContentDescription(spoken))
        compose.onNodeWithContentDescription(spoken).assertIsDisplayed()
    }

    @Test
    fun `a week of one day so far says today's numbers`() {
        show(
            Insights(
                days = (6 downTo 1).map { InsightDay(today.minusDays(it.toLong()), null) } +
                    InsightDay(today, DayInsight(1, 0, 75 * min, null, null, null), partial = true),
                mostOpened = emptyList(),
            ),
        )

        compose.onNodeWithText("You picked up your phone 1 time today.", substring = true).assertIsDisplayed()
        val list = compose.onNode(hasScrollAction())
        list.performScrollToNode(hasText("0 of 10 pickups are quick checks.", substring = true))
        list.performScrollToNode(hasText("Your longest session ran 1h 15m.", substring = true))
    }

    @Test
    fun `a cut-short day with late-night time is never called a week without any`() {
        show(
            Insights(
                days = (6 downTo 2).map { InsightDay(today.minusDays(it.toLong()), null) } +
                    InsightDay(today.minusDays(1), DayInsight(5, 1, 10 * min, LocalTime.of(22, 0), LocalTime.of(23, 30), 30 * min), partial = true) +
                    InsightDay(today, DayInsight(3, 1, 5 * min, LocalTime.of(7, 0), LocalTime.of(9, 0), null), partial = true),
                mostOpened = emptyList(),
            ),
        )

        val list = compose.onNode(hasScrollAction())
        list.performScrollToNode(hasText("Late night on the phone, night by night.", substring = true))
        compose.onNodeWithText("No late night", substring = true).assertDoesNotExist()
    }

    @Test
    fun `a screen reader hears minutes, not metres`() {
        show(Insights(days = (6 downTo 0).map { day(it.toLong(), pickups = 60, quick = 40) }, mostOpened = emptyList()))

        val list = compose.onNode(hasScrollAction())
        list.performScrollToNode(hasContentDescription("Your longest session ran 25 minutes."))
        list.performScrollToNode(hasContentDescription("20 minutes a day goes to late night."))
    }

    @Test
    fun `the longest session is split into watching and everything else once sessions are kept`() {
        val days = (6 downTo 1).map { day(it.toLong(), pickups = 60, quick = 40) }.toMutableList()
        days[4] = days[4].copy(sessions = listOf(SessionInsight(95 * min, watching = true, app = "Netflix")))
        days[5] = days[5].copy(sessions = listOf(SessionInsight(35 * min, watching = false, app = "Instagram")))
        show(Insights(days = days, mostOpened = emptyList()))

        val list = compose.onNode(hasScrollAction())
        list.performScrollToNode(hasText("Your longest watching ran 1h 35m, the longest of everything else 35m.", substring = true))
        list.performScrollToNode(hasContentDescription("Your longest watching ran 1 hour 35 minutes, the longest of everything else 35 minutes."))
        list.performScrollToNode(hasText("Watching: Netflix, ", substring = true))
        list.performScrollToNode(hasText("Everything else: Instagram, Yesterday", substring = true))
        compose.onNodeWithText("Your longest session ran", substring = true).assertDoesNotExist()
        // Four of the six days are from before sessions were counted, and the card says so.
        list.performScrollToNode(hasText("Counted on 2 of 6 days so far.", substring = true))
    }

    @Test
    fun `only a week with every day's sessions says that nothing else was long`() {
        val film = listOf(SessionInsight(95 * min, watching = true, app = "Netflix"))
        val days = (6 downTo 1).map { day(it.toLong(), pickups = 60, quick = 40).copy(sessions = emptyList()) }.toMutableList()
        days[5] = days[5].copy(sessions = film)
        show(Insights(days = days, mostOpened = emptyList()))

        compose.onNode(hasScrollAction())
            .performScrollToNode(hasText("Your longest watching ran 1h 35m. Nothing else took 10 minutes in one go.", substring = true))
        compose.onNodeWithText("Counted on", substring = true).assertDoesNotExist()
    }

    @Test
    fun `without habits it explains why instead of showing zeros`() {
        show(Insights(days = (6 downTo 0).map { InsightDay(today.minusDays(it.toLong()), null) }, mostOpened = emptyList()))

        compose.onNodeWithText("Insights fill in as the app collects", substring = true).assertIsDisplayed()
    }
}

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
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.performScrollToNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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

        compose.onNodeWithText("Pickups a day").assertIsDisplayed()
        compose.onNodeWithText("60").assertIsDisplayed()
        compose.onNodeWithText("12 today so far").assertIsDisplayed()
        val list = compose.onNode(hasScrollAction())
        // What can be acted on comes right under the headline; the other numbers open on request.
        list.performScrollToNode(hasText("A quieter phone"))
        compose.onNodeWithText("Quick checks").assertDoesNotExist()
        list.performScrollToNode(hasText("More patterns"))
        compose.onNodeWithText("More patterns").performClick()
        list.performScrollToNode(hasText("Quick checks"))
        compose.onNodeWithText("Unlocks that last under 2 minutes. Most pickups last under 2 minutes. That's often the unlock, glance, lock loop.")
            .assertIsDisplayed()
        list.performScrollToNode(hasText("7:10", substring = true)) // the space before AM differs between JDKs
        list.performScrollToNode(hasText("Late night"))
        list.performScrollToNode(hasText("Instagram"))
        compose.onNodeWithText("Instagram").performClick()
        assertEquals(listOf("ig"), opened)
        list.performScrollToNode(hasText("A quieter phone"))
        assertEquals(listOf(today to 7), source.calls)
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
        list.performScrollToNode(hasText("Instagram off the home screen: done"))

        compose.onNodeWithContentDescription("Undo Instagram off the home screen").performClick()
        compose.waitForIdle()
        assertEquals(emptyMap<QuietStep, String>(), source.marked.toMap())
    }

    @Test
    fun `once every change is made the card goes after the patterns`() {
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

        list.performScrollToNode(hasText("A quieter phone"))
        val card = compose.onNodeWithText("A quieter phone").getUnclippedBoundsInRoot()
        // Short enough to be on screen together while the patterns are closed.
        val more = compose.onNodeWithText("More patterns").getUnclippedBoundsInRoot()
        assertTrue("card at ${card.top}, button at ${more.top}", card.top > more.top)
        compose.onNodeWithContentDescription("Undo Instagram off the home screen").assertExists()
    }

    @Test
    fun `an app with an old enough pause gets its before and after`() {
        val insights = Insights(
            days = (6 downTo 1).map { day(it.toLong(), pickups = 60, quick = 40) },
            mostOpened = emptyList(),
            pauseEffects = listOf(PauseEffect("yt", "YouTube", beforeMs = 72.0 * min, afterMs = 48.0 * min)),
        )
        show(insights)

        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Before and after the pause"))
        compose.onNodeWithText("YouTube: 24m a day less than before the pause (48m, was 1h 12m).").assertIsDisplayed()
    }

    @Test
    fun `without habits it explains why instead of showing zeros`() {
        show(Insights(days = (6 downTo 0).map { InsightDay(today.minusDays(it.toLong()), null) }, mostOpened = emptyList()))

        compose.onNodeWithText("Insights fill in as the app collects", substring = true).assertIsDisplayed()
    }
}

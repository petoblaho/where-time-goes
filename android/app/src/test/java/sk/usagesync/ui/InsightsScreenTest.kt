package sk.usagesync.ui

import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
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
        override suspend fun day(day: LocalDate, includeSystem: Boolean) = error("not used")
        override suspend fun trend(end: LocalDate, days: Int) = error("not used")
        override suspend fun appHistory(pkg: String, end: LocalDate, days: Int) = error("not used")
        override suspend fun settings() = error("not used")
        override suspend fun history() = HistorySettings()
        override suspend fun daysToDelete(settings: HistorySettings) = 0
        override suspend fun changeHistory(settings: HistorySettings) {}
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
        list.performScrollToNode(hasText("Quick checks"))
        compose.onNodeWithText("Unlocks that last under 2 minutes. Most pickups last under 2 minutes. That's often the unlock, glance, lock loop.")
            .assertIsDisplayed()
        list.performScrollToNode(hasText("7:10", substring = true)) // the space before AM differs between JDKs
        list.performScrollToNode(hasText("Late night"))
        list.performScrollToNode(hasText("Instagram"))
        compose.onNodeWithText("Instagram").performClick()
        assertEquals(listOf("ig"), opened)
        list.performScrollToNode(hasText("Small things to try, if you like"))
        assertEquals(listOf(today to 7), source.calls)
    }

    @Test
    fun `without habits it explains why instead of showing zeros`() {
        show(Insights(days = (6 downTo 0).map { InsightDay(today.minusDays(it.toLong()), null) }, mostOpened = emptyList()))

        compose.onNodeWithText("Insights fill in as the app collects", substring = true).assertIsDisplayed()
    }
}

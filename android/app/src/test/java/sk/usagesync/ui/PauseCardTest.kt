package sk.usagesync.ui

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import kotlinx.coroutines.delay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import sk.usagesync.core.data.PauseMode
import sk.usagesync.core.data.PauseMoment
import sk.usagesync.core.data.PauseReason
import sk.usagesync.core.data.PauseRule
import sk.usagesync.core.data.PauseUsual
import sk.usagesync.core.data.TimeBack
import sk.usagesync.ui.theme.UsageSyncTheme

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w390dp-h844dp")
class PauseCardTest {

    @get:Rule
    val compose = createComposeRule()

    private val min = 60_000L
    private val rule = PauseRule("yt", PauseMode.AFTER_LIMIT, limitMinutes = 30)

    private fun moment(usual: PauseUsual, opens: Int = 3, usedMs: Long = 0) = PauseMoment(opens, usedMs, usual)

    private fun headline(reason: PauseReason, usual: PauseUsual, opens: Int = 3, usedMs: Long = 0) =
        pauseHeadline("YouTube", reason, rule, moment(usual, opens, usedMs))

    @Test
    fun `the sentence carries a number from the app's own history`() {
        val usual = PauseUsual(opensPerDay = 18.5, openMs = 4.0 * min)

        assertEquals("One open of YouTube usually lasts 4m.", headline(PauseReason.EVERY_TIME, usual))
        assertEquals("YouTube has had 45m today. Your limit is 30m.", headline(PauseReason.OVER_LIMIT, usual, usedMs = 45 * min))
    }

    @Test
    fun `without history the sentence is a plain question`() {
        val none = PauseUsual(null, null)

        assertEquals("Open YouTube now?", headline(PauseReason.EVERY_TIME, none))
    }

    @Test
    fun `not now keeps the usual time of one open`() {
        val usual = PauseUsual(opensPerDay = 18.0, openMs = 4.0 * min)

        assertEquals(4 * min, pauseForecastMs(usual))
        assertNull(pauseForecastMs(PauseUsual(null, 30_000.0)))
    }

    @Test
    fun `the time kept is said after not now and on Today`() {
        assertEquals("4m kept. 2h 10m so far.", keptLine(4 * min, TimeBack(130 * min, 14)))
        assertEquals("2h 10m kept so far.", keptLine(null, TimeBack(130 * min, 15)))
        assertEquals("Okay, not now.", keptLine(null, TimeBack(0, 1)))

        assertNull(timeBackLine(TimeBack()))
        assertEquals("Time back: 2h 10m, from 14 pauses", timeBackLine(TimeBack(130 * min, 14)))
        assertEquals("Time back: 4m, from 1 pause", timeBackLine(TimeBack(4 * min, 1)))
        assertEquals("Not now chosen 2 times", timeBackLine(TimeBack(0, 2)))
        assertEquals("Time back: 2 hours 10 minutes, from 14 pauses", timeBackLine(TimeBack(130 * min, 14), ::spokenDuration))
    }

    @Test
    fun `both choices are one tap`() {
        val taps = mutableListOf<String>()
        compose.setContent {
            UsageSyncTheme {
                PauseCard(
                    "yt", "YouTube", "Around this hour, YouTube usually takes you 34m.", "spoken",
                    onNotNow = { taps += "not now" }, onOpen = { taps += "open" },
                )
            }
        }

        compose.onNodeWithText("Around this hour, YouTube usually takes you 34m.").assertIsDisplayed()
        compose.onNodeWithText("Not now").performClick()
        compose.onNodeWithText("Open YouTube").performClick()

        assertEquals(listOf("not now", "open"), taps)
    }

    @Test
    fun `with a wait the buttons come only after the countdown`() {
        var waited = 0
        compose.mainClock.autoAdvance = false
        compose.setContent {
            UsageSyncTheme {
                PauseCard(
                    "yt", "YouTube", "Open YouTube now?", "spoken",
                    onNotNow = {}, onOpen = {},
                    waitSeconds = 3, onWaited = { waited++ },
                )
            }
        }
        compose.mainClock.advanceTimeByFrame()

        compose.onNodeWithText("Open YouTube now?").assertIsDisplayed()
        compose.onNodeWithContentDescription("The buttons appear in 3 seconds").assertIsDisplayed()
        compose.onNodeWithText("Not now").assertDoesNotExist()
        compose.onNodeWithText("Open YouTube").assertDoesNotExist()
        assertEquals(0, waited)

        compose.mainClock.advanceTimeBy(2_100)
        compose.onNodeWithContentDescription("The buttons appear in 1 second").assertIsDisplayed()
        compose.onNodeWithText("Not now").assertDoesNotExist()

        compose.mainClock.advanceTimeBy(1_100)
        compose.onNodeWithText("Not now").assertIsDisplayed()
        compose.onNodeWithText("Open YouTube").assertIsDisplayed()
        assertEquals(1, waited)
    }

    @Test
    fun `a wait that grows mid-count keeps the seconds already waited and says why`() {
        var wait by mutableStateOf(3)
        var why by mutableStateOf<String?>(null)
        var waited = 0
        compose.mainClock.autoAdvance = false
        compose.setContent {
            UsageSyncTheme {
                PauseCard(
                    "yt", "YouTube", "Open YouTube now?", "spoken",
                    onNotNow = {}, onOpen = {},
                    waitSeconds = wait, onWaited = { waited++ }, waitKey = 1L, waitWhy = why,
                )
                // The numbers come while the card already counts.
                LaunchedEffect(Unit) {
                    delay(1_500)
                    wait = 8
                    why = "Open number 9 today, a usual day has 6. So the wait is a little longer."
                }
            }
        }
        compose.mainClock.advanceTimeBy(1_100)
        compose.onNodeWithContentDescription("The buttons appear in 2 seconds").assertIsDisplayed()

        // With the reason the card is taller than the small test screen, so from here on: exists.
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithContentDescription("The buttons appear in 7 seconds").assertExists()
        compose.onNodeWithText("Open number 9 today, a usual day has 6. So the wait is a little longer.").assertExists()

        compose.mainClock.advanceTimeBy(6_000)
        compose.onNodeWithText("Not now").assertDoesNotExist()
        assertEquals(0, waited)
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithText("Not now").assertExists()
        assertEquals(1, waited)
    }

    @Test
    fun `the longer wait is explained with the day's opens, once`() {
        val moment = PauseMoment(opensToday = 9, usedTodayMs = 0, usual = PauseUsual(6.5, null))
        assertEquals(
            "Open number 9 today, a usual day has 6. So the wait is a little longer.",
            pauseWaitWhy(PauseReason.EVERY_TIME, moment),
        )
        // Past a limit the card's sentence gives both numbers already.
        assertEquals("So the wait is a little longer.", pauseWaitWhy(PauseReason.OVER_LIMIT, moment))
        assertNull(pauseWaitWhy(PauseReason.EVERY_TIME, moment.copy(usual = PauseUsual(null, null))))
    }

    @Test
    fun `every combination is said in words`() {
        val every = PauseRule("yt")
        assertEquals("Every open · wait grows", pauseSummary(every))
        assertEquals(
            "A card at every open. It waits 3 s before its buttons, and step by step up to 10 s once you open the app more than on a usual day. Every day starts again.",
            pauseSentence(every),
        )
        assertEquals("A card at every open. Its buttons are there at once.", pauseSentence(every.copy(waitSeconds = 0, waitGrows = false)))
        val limit = PauseRule("yt", PauseMode.AFTER_LIMIT, limitMinutes = 45, waitSeconds = 5, waitGrows = false)
        assertEquals("After 45m a day · 5 s wait", pauseSummary(limit))
        assertEquals("A card once the app has had 45m today, and at every open after that. It waits 5 s before its buttons.", pauseSentence(limit))
        assertTrue(pauseSentence(limit.copy(waitGrows = true)).contains("the further you go past the limit"))
        assertEquals("Off for all apps", pausedAppsLine(PauseState(0, canShow = false)))
        assertEquals("On for 1 app", pausedAppsLine(PauseState(1)))
    }
}

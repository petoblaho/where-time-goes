package sk.usagesync.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import sk.usagesync.ui.theme.UsageSyncTheme

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class UsageSyncAppTest {

    @get:Rule
    val compose = createComposeRule()

    private fun setApp(access: Boolean, onOpen: () -> Unit = {}, collect: suspend () -> Int = { 0 }) {
        compose.setContent {
            UsageSyncTheme {
                UsageSyncApp(hasUsageAccess = { access }, openUsageAccessSettings = onOpen, collectNow = collect)
            }
        }
    }

    @Test
    fun `without usage access the onboarding opens the settings`() {
        var opened = 0
        setApp(access = false, onOpen = { opened++ })

        compose.onNodeWithText("Open Usage access settings").performClick()

        assertEquals(1, opened)
        compose.onNodeWithText("Today").assertDoesNotExist()
    }

    @Test
    fun `with usage access the app starts on an empty Today`() {
        setApp(access = true)

        compose.onNodeWithText("Nothing to show yet", substring = true).assertIsDisplayed()
    }

    @Test
    fun `the navigation bar switches screens`() {
        setApp(access = true)

        compose.onNodeWithText("Trends").performClick()
        compose.onNodeWithText("Daily totals and trends", substring = true).assertIsDisplayed()

        compose.onNodeWithText("Settings").performClick()
        compose.onNodeWithText("Settings come in a later update.").assertIsDisplayed()
    }

    @Test
    fun `collect now reports how many days were written`() {
        setApp(access = true, collect = { 3 })

        compose.onNodeWithText("Collect now").performClick()

        compose.onNodeWithText("Collected 3 day(s).").assertIsDisplayed()
    }
}

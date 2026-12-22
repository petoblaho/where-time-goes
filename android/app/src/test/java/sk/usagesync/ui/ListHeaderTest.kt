package sk.usagesync.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import sk.usagesync.ui.theme.UsageSyncTheme
import java.util.Locale

/** The Apps / Categories switch on Today stays where it is when tapped. Real text widths need native graphics. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp")
class ListHeaderTest {

    @get:Rule
    val compose = createComposeRule()

    private lateinit var saved: Locale

    @Before
    fun saveLocale() { saved = Locale.getDefault() }

    @After
    fun restore() = Locale.setDefault(saved)

    @Test
    fun `the switch and the list stay in place in English`() = staysInPlace("en-US", "Apps", "Categories")

    @Test
    fun `the switch and the list stay in place in Slovak`() = staysInPlace("sk-SK", "Aplikácie", "Kategórie")

    private fun staysInPlace(language: String, apps: String, categories: String) {
        Locale.setDefault(Locale.forLanguageTag(language))
        var byCategory by mutableStateOf(false)
        var fontScale by mutableStateOf(1f)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                UsageSyncTheme {
                    // The side margins of the Today list.
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        ListHeader(byCategory, onByCategory = { byCategory = it })
                        Text("list")
                    }
                }
            }
        }
        fun bounds() = listOf("Top", apps, categories, "list").map { compose.onNodeWithText(it).getUnclippedBoundsInRoot() }

        for (scale in listOf(1f, 1.15f, 1.3f, 2f)) {
            fontScale = scale
            compose.onNodeWithText(apps).performClick()
            val before = bounds()
            compose.onNodeWithText(categories).performClick()
            assertTrue(byCategory)
            assertEquals("font size $scale", before, bounds())
            // Up to the usual larger sizes the heading and the switch share one line.
            if (scale <= 1.15f) assertTrue("one line at $scale", before[0].bottom > before[1].top)
        }
    }
}

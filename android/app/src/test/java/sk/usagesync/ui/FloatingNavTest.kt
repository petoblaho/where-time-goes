package sk.usagesync.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import sk.usagesync.ui.theme.UsageSyncTheme
import java.util.Locale

/** The navigation where it is tightest: a narrow phone, the longer Slovak labels and a large font. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp")
class FloatingNavTest {

    @get:Rule
    val compose = createComposeRule()

    private lateinit var saved: Locale

    @Before
    fun slovak() {
        saved = Locale.getDefault()
        Locale.setDefault(Locale.forLanguageTag("sk-SK"))
    }

    @After
    fun restore() = Locale.setDefault(saved)

    @Test
    fun `every label fits, whatever the font size`() {
        var current by mutableStateOf(Tab.Today)
        var fontScale by mutableStateOf(1f)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                UsageSyncTheme { FloatingNav(current, onSelect = {}) }
            }
        }

        for (scale in listOf(1f, 1.3f, 2f)) for (tab in Tab.entries) {
            fontScale = scale
            current = tab
            compose.waitForIdle()
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(tab.label, useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertEquals(1, layouts.size)
            // Not didOverflowWidth: this result is laid out again at the full width on offer, so it is true for short labels too.
            val needed = layouts.single().multiParagraph.maxIntrinsicWidth
            val got = layouts.single().size.width
            assertTrue("${tab.label} needs $needed px but gets $got at font scale $scale", needed <= got)
        }
    }
}

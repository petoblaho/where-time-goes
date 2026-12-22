package sk.usagesync.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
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
            val needed = layouts.single().multiParagraph.maxIntrinsicWidth
            // The label is laid out at its full size and clipped by the tab, so compare it with the tab.
            val tabNode = compose.onNode(isSelected()).fetchSemanticsNode()
            val room = tabNode.size.width - with(tabNode.layoutInfo.density) { (24.dp + 8.dp).toPx() }
            assertTrue("${tab.label} needs $needed px but gets $room at font scale $scale", needed <= room)
        }
    }

    @Test
    fun `the pill keeps its ends while the highlight moves`() {
        var current by mutableStateOf(Tab.Today)
        compose.setContent { UsageSyncTheme { FloatingNav(current, onSelect = {}) } }
        compose.waitForIdle()
        fun tabs() = compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
            .fetchSemanticsNodes().map { it.boundsInRoot }
        val before = tabs()

        compose.mainClock.autoAdvance = false
        current = Tab.Settings
        var moving = 0
        repeat(40) { frame ->
            // Another tab tapped midway, too.
            if (frame == 8) current = Tab.Trends
            compose.mainClock.advanceTimeByFrame()
            val now = tabs()
            assertEquals("left end in frame $frame", before.first().left, now.first().left, 1f)
            assertEquals("right end in frame $frame", before.last().right, now.last().right, 1f)
            if (now.last().width > before.last().width + 1f && now.last().width < before.first().width - 1f) moving++
        }

        assertTrue("the width jumped instead of moving", moving > 3)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals("the current tab ends up as wide as the first one was", before.first().width, tabs()[1].width, 1f)
    }
}

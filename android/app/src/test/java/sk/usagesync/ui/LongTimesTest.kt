package sk.usagesync.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import sk.usagesync.core.data.HistorySettings
import sk.usagesync.ui.theme.UsageSyncTheme
import java.time.LocalDate

/** A time cut off at the edge still looks like a time, so on no screen may one be clipped. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h2000dp", fontScale = 1.3f)
class LongTimesTest {

    @get:Rule val compose = createComposeRule()

    private val today = LocalDate.of(2026, 12, 8)

    private val source = object : UsageSource {
        override suspend fun appHistory(pkg: String, end: LocalDate, days: Int) = AppHistory(
            pkg, "App",
            (0 until days).map { AppHistoryDay(end.minusDays(days - 1L - it), 107 * 60_000L, 3) },
            share = 0.5,
        )
        override suspend fun day(day: LocalDate, includeSystem: Boolean) = error("unused")
        override suspend fun trend(end: LocalDate, days: Int) = error("unused")
        override suspend fun settings() = error("unused")
        override suspend fun history() = HistorySettings()
        override suspend fun daysToDelete(settings: HistorySettings) = 0
        override suspend fun changeHistory(settings: HistorySettings) = Unit
        override suspend fun daysBefore(day: LocalDate) = 0
        override suspend fun deleteBefore(day: LocalDate) {}
        override fun device() = error("unused")
    }

    @Test
    fun `long times fit with a large font on a narrow phone`() {
        compose.setContent {
            UsageSyncTheme { AppDetailScreen("a", today, source, 0, onBack = {}, today = { today }) }
        }

        val time = Regex("""\d+h( \d+m)?|\d+:\d\d""")
        val isTime = SemanticsMatcher("shows a time") { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { time.matches(it.text) }
        }
        val nodes = compose.onAllNodes(isTime, useUnmergedTree = true).fetchSemanticsNodes()
        assertTrue("found ${nodes.size}", nodes.size >= 3)
        nodes.forEach { node ->
            val layouts = mutableListOf<TextLayoutResult>()
            node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
            val text = layouts.single()
            assertFalse("${text.layoutInput.text} is cut off", text.hasVisualOverflow)
        }
    }
}

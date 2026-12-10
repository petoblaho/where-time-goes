package sk.usagesync.core.tools

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import sk.usagesync.core.data.AppTotal
import sk.usagesync.core.data.UsageReader
import java.time.LocalDate

class UsageToolsTest {

    private class FakeReader(private val totals: List<AppTotal>) : UsageReader {
        var asked: Pair<LocalDate, LocalDate>? = null
        override suspend fun appTotals(from: LocalDate, to: LocalDate): List<AppTotal> {
            asked = from to to
            return totals
        }
        override suspend fun lastCollectedAtOrNull(): Long? = 42
    }

    private val d7 = LocalDate.of(2026, 12, 7)
    private val d8 = LocalDate.of(2026, 12, 8)
    private val min = 60_000L

    private val sample = listOf(
        AppTotal("com.android.chrome", "Chrome", false, 30 * min, 5),
        AppTotal("com.sec.android.app.launcher", "One UI Home", true, 50 * min, 40),
        AppTotal("com.google.android.youtube", "YouTube", false, 60 * min, 3),
        AppTotal("com.instagram.android", "Instagram", false, 10 * min, 9),
    )

    private fun ok(r: ToolResult<TopApps>) = (r as ToolResult.Ok).value

    @Test
    fun `top apps ranks by time and shares cover all counted apps`() = runTest {
        val r = ok(UsageTools(FakeReader(sample)).topApps(d7, d8, limit = 2))

        assertEquals(100 * min, r.totalMs)
        assertEquals(17, r.totalLaunches)
        assertEquals(listOf("YouTube", "Chrome"), r.apps.map { it.label })
        assertEquals(listOf(1, 2), r.apps.map { it.rank })
        assertEquals(0.6, r.apps[0].share, 1e-9)
        assertEquals(0.3, r.apps[1].share, 1e-9)
    }

    @Test
    fun `system apps are left out unless asked for`() = runTest {
        val tools = UsageTools(FakeReader(sample))

        assertTrue(ok(tools.allApps(d7, d7)).apps.none { it.pkg == "com.sec.android.app.launcher" })
        val all = ok(tools.allApps(d7, d7, excludeSystem = false))
        assertEquals("One UI Home", all.apps[1].label)
        assertEquals(150 * min, all.totalMs)
    }

    @Test
    fun `the reader gets the inclusive range`() = runTest {
        val reader = FakeReader(sample)

        UsageTools(reader).allApps(d7, d8)

        assertEquals(d7 to d8, reader.asked)
    }

    @Test
    fun `equal times are ordered by package so the ranking is stable`() = runTest {
        val r = ok(UsageTools(FakeReader(listOf(
            AppTotal("b", "B", false, min, 1),
            AppTotal("a", "A", false, min, 1),
        ))).allApps(d7, d7))

        assertEquals(listOf("a", "b"), r.apps.map { it.pkg })
    }

    @Test
    fun `an empty day has no apps and a zero total`() = runTest {
        val r = ok(UsageTools(FakeReader(emptyList())).allApps(d7, d7))

        assertEquals(TopApps(0, 0, emptyList()), r)
    }

    @Test
    fun `invalid input is a result, not an exception`() = runTest {
        val tools = UsageTools(FakeReader(sample))

        assertEquals(
            ToolResult.InvalidInput("end (2026-12-07) is before start (2026-12-08)"),
            tools.topApps(d8, d7),
        )
        assertTrue(tools.topApps(d7, d8, limit = 0) is ToolResult.InvalidInput)
        assertTrue(tools.topApps(d7, d8, limit = 51) is ToolResult.InvalidInput)
        assertTrue(tools.allApps(d7, d7.plusDays(399)) is ToolResult.Ok)
        assertTrue(tools.allApps(d7, d7.plusDays(400)) is ToolResult.InvalidInput)
    }
}

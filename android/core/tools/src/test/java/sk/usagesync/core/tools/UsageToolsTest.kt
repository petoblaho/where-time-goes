package sk.usagesync.core.tools

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import sk.usagesync.core.data.AppDayUsage
import sk.usagesync.core.data.AppTotal
import sk.usagesync.core.data.UsageReader
import java.time.LocalDate

class UsageToolsTest {

    private class FakeReader(
        private val totals: List<AppTotal> = emptyList(),
        private val days: List<AppDayUsage> = emptyList(),
        private val collected: Map<LocalDate, Boolean> = emptyMap(),
    ) : UsageReader {
        var asked: Pair<LocalDate, LocalDate>? = null
        override suspend fun appTotals(from: LocalDate, to: LocalDate): List<AppTotal> {
            asked = from to to
            return totals
        }
        override suspend fun appDays(from: LocalDate, to: LocalDate) = days.filter { it.day in from..to }
        override suspend fun collectedDays(from: LocalDate, to: LocalDate) = collected.filterKeys { it in from..to }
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
    fun `picture-in-picture time counts for the app but not in totals`() = runTest {
        val tools = UsageTools(
            FakeReader(
                totals = listOf(
                    AppTotal("yt", "YouTube", false, 40 * min, 3, pipMs = 21 * min),
                    AppTotal("ig", "Instagram", false, 60 * min, 9),
                ),
                days = listOf(
                    AppDayUsage(d7, "yt", "YouTube", false, 40 * min, 3, pipMs = 21 * min),
                    AppDayUsage(d7, "ig", "Instagram", false, 60 * min, 9),
                ),
                collected = mapOf(d7 to true),
            ),
        )

        val top = ok(tools.allApps(d7, d7))
        assertEquals(100 * min, top.totalMs)
        assertEquals(listOf("yt" to 61 * min, "ig" to 60 * min), top.apps.map { it.pkg to it.foregroundMs })
        assertEquals(61.0 / 121, top.apps[0].share, 1e-9)
        assertEquals(100 * min, (tools.dailyTotals(d7, d7) as ToolResult.Ok).value.days.single().foregroundMs)
        assertEquals(61 * min, (tools.usageByApp(d7, d7, "yt") as ToolResult.Ok).value.apps.single().totalMs)
    }

    @Test
    fun `an app seen only in picture-in-picture has a valid share`() = runTest {
        val r = ok(UsageTools(FakeReader(listOf(AppTotal("yt", "YouTube", false, 0, 0, pipMs = min)))).allApps(d7, d7))

        assertEquals(1.0, r.apps.single().share, 1e-9)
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

    private val d6 = LocalDate.of(2026, 12, 6)
    private val d9 = LocalDate.of(2026, 12, 9)
    private fun use(day: LocalDate, pkg: String, label: String, ms: Long, launches: Int = 1, system: Boolean = false) =
        AppDayUsage(day, pkg, label, system, ms, launches)

    private val history = listOf(
        use(d7, "com.google.android.youtube", "YouTube", 30 * min, 2),
        use(d7, "com.sec.android.app.launcher", "One UI Home", 10 * min, 9, system = true),
        use(d8, "com.google.android.youtube", "YouTube", 10 * min, 1),
        use(d8, "com.google.android.apps.youtube.music", "YouTube Music", 20 * min, 3),
        use(d8, "com.instagram.android", "Instagram", 5 * min, 4),
    )

    @Test
    fun `daily totals list every day, null where nothing was collected`() = runTest {
        val tools = UsageTools(FakeReader(days = history, collected = mapOf(d7 to true, d8 to true, d9 to true)))

        val r = (tools.dailyTotals(d6, d9) as ToolResult.Ok).value

        assertEquals(
            listOf(
                DayTotal(d6, null, null),
                DayTotal(d7, 30 * min, 2),
                DayTotal(d8, 35 * min, 8),
                DayTotal(d9, 0, 0),
            ),
            r.days,
        )
        // Average over the three days with data, unrounded.
        assertEquals(65.0 * min / 3, r.averageMs!!, 1e-6)
    }

    @Test
    fun `daily totals can include system apps, and have no average without data`() = runTest {
        val tools = UsageTools(FakeReader(days = history, collected = mapOf(d7 to true, d8 to true)))

        assertEquals(40 * min, (tools.dailyTotals(d7, d7, excludeSystem = false) as ToolResult.Ok).value.days.single().foregroundMs)
        assertEquals(null, (tools.dailyTotals(d6, d6) as ToolResult.Ok).value.averageMs)
        assertTrue(tools.dailyTotals(d8, d7) is ToolResult.InvalidInput)
    }

    @Test
    fun `today's partial day is listed but left out of the average`() = runTest {
        val tools = UsageTools(FakeReader(days = history, collected = mapOf(d7 to true, d8 to false)))

        val r = (tools.dailyTotals(d7, d8) as ToolResult.Ok).value

        assertEquals(DayTotal(d8, 35 * min, 8, partial = true), r.days[1])
        assertEquals(30.0 * min, r.averageMs!!, 1e-6)
    }

    @Test
    fun `usage by app matches label substrings and exact packages`() = runTest {
        val tools = UsageTools(FakeReader(days = history))

        val youtube = (tools.usageByApp(d7, d8, app = "youtube") as ToolResult.Ok).value.apps
        assertEquals(listOf("YouTube", "YouTube Music"), youtube.map { it.label })
        assertEquals(40 * min, youtube[0].totalMs)
        assertEquals(3, youtube[0].totalLaunches)
        assertEquals(listOf(AppDayPoint(d7, 30 * min, 2), AppDayPoint(d8, 10 * min, 1)), youtube[0].days)

        val exact = (tools.usageByApp(d7, d8, app = "COM.INSTAGRAM.ANDROID") as ToolResult.Ok).value.apps
        assertEquals(listOf("com.instagram.android"), exact.map { it.pkg })
    }

    @Test
    fun `usage by app without a filter lists every counted app`() = runTest {
        val tools = UsageTools(FakeReader(days = history))

        val all = (tools.usageByApp(d7, d8) as ToolResult.Ok).value.apps
        assertEquals(listOf("YouTube", "YouTube Music", "Instagram"), all.map { it.label })

        assertTrue((tools.usageByApp(d7, d8, app = "one ui") as ToolResult.Ok).value.apps.isEmpty())
        val withSystem = (tools.usageByApp(d7, d8, app = "one ui", excludeSystem = false) as ToolResult.Ok).value.apps
        assertEquals(listOf("com.sec.android.app.launcher"), withSystem.map { it.pkg })
    }
}

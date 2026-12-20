package sk.usagesync.core.tools

import org.junit.Assert.assertEquals
import org.junit.Test
import sk.usagesync.core.data.AppCategory
import sk.usagesync.core.data.Category

class CategoriesTest {

    private val min = 60_000L
    private val top = TopApps(
        totalMs = 100 * min,
        totalLaunches = 20,
        apps = listOf(
            RankedApp(1, "yt", "YouTube", 40 * min, 3, 0.4),
            RankedApp(2, "misc", "Something", 30 * min, 2, 0.3),
            RankedApp(3, "wa", "WhatsApp", 20 * min, 10, 0.2),
            RankedApp(4, "tg", "Telegram", 10 * min, 5, 0.1),
        ),
    )
    private val chat = Category("custom:1", "Chat")
    private val categories = mapOf("yt" to Category.of(AppCategory.VIDEO), "wa" to chat, "tg" to chat)

    @Test
    fun `apps are added up per category, most time first and Other last`() {
        val grouped = top.byCategory { categories[it] ?: Category.OTHER }

        assertEquals(listOf(Category.of(AppCategory.VIDEO), chat, Category.OTHER), grouped.map { it.category })
        val own = grouped[1]
        assertEquals(30 * min, own.foregroundMs)
        assertEquals(15, own.launches)
        assertEquals(0.3, own.share, 1e-9)
        assertEquals(listOf("wa", "tg"), own.apps.map { it.pkg })
    }

    @Test
    fun `no apps, no categories`() {
        assertEquals(emptyList<CategoryTotal>(), TopApps(0, 0, emptyList()).byCategory { Category.OTHER })
    }
}

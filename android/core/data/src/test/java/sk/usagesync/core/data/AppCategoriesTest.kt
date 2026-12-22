package sk.usagesync.core.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppCategoriesTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun `an app goes by its own category until the user picks one`() {
        val categories = AppCategories(context)
        assertEquals(Category.of(AppCategory.COMMUNICATION), categories.categoryOf("com.whatsapp"))
        assertEquals(Category.OTHER, categories.categoryOf("com.example.gone"))

        categories.choose("com.whatsapp", Category.of(AppCategory.SOCIAL))
        assertEquals(Category.of(AppCategory.SOCIAL), AppCategories(context).categoryOf("com.whatsapp"))

        categories.choose("com.whatsapp", null)
        assertNull(categories.chosen("com.whatsapp"))
    }

    @Test
    fun `own categories can be made, renamed and deleted`() {
        val categories = AppCategories(context)
        val work = categories.create("  Work   chat ")
        assertEquals("Work chat", work.label)
        assertTrue(work.isCustom)
        categories.choose("com.Slack", work)
        categories.choose("com.discord", work)
        assertEquals(work, categories.categoryOf("com.Slack"))

        categories.rename(work.id, "Job")
        assertEquals("Job", categories.categoryOf("com.Slack").label)
        assertTrue(categories.all().any { it.id == work.id && it.label == "Job" })
        assertEquals(Category.OTHER, categories.all().last())

        categories.delete(work.id)
        assertNull(categories.chosen("com.Slack"))
        assertEquals(Category.of(AppCategory.COMMUNICATION), categories.categoryOf("com.discord"))
        assertTrue(categories.customCategories().isEmpty())
    }

    @Test
    fun `several apps are put in a category at once, and back`() {
        val categories = AppCategories(context)
        val games = Category.of(AppCategory.GAMES)
        categories.chooseAll(listOf("com.whatsapp", "com.discord"), games)
        assertEquals(listOf(games, games), listOf("com.whatsapp", "com.discord").map(categories::categoryOf))

        categories.chooseAll(listOf("com.whatsapp", "com.discord"), null)
        assertEquals(listOf(null, null), listOf("com.whatsapp", "com.discord").map(categories::chosen))
    }

    @Test
    fun `a category needs a name`() {
        assertThrows(IllegalArgumentException::class.java) { AppCategories(context).create("   ") }
        assertEquals(AppCategories.MAX_NAME, AppCategories.cleanName("x".repeat(50)).length)
    }
}

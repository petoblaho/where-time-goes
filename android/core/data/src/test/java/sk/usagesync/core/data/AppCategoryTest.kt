package sk.usagesync.core.data

import android.content.pm.ApplicationInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class AppCategoryTest {

    @Test
    fun `the user's choice wins over everything`() {
        assertEquals(AppCategory.GAMES, AppCategory.resolve("com.whatsapp", ApplicationInfo.CATEGORY_SOCIAL, AppCategory.GAMES))
    }

    @Test
    fun `a known app wins over what it declares`() {
        assertEquals(AppCategory.COMMUNICATION, AppCategory.resolve("com.whatsapp", ApplicationInfo.CATEGORY_SOCIAL, null))
        assertEquals(AppCategory.BROWSING, AppCategory.resolve("com.android.chrome", ApplicationInfo.CATEGORY_UNDEFINED, null))
    }

    @Test
    fun `other apps go by what they declare`() {
        assertEquals(AppCategory.VIDEO, AppCategory.resolve("com.example.tv", ApplicationInfo.CATEGORY_VIDEO, null))
        assertEquals(AppCategory.GAMES, AppCategory.resolve("com.example.game", ApplicationInfo.CATEGORY_GAME, null))
        assertEquals(AppCategory.OTHER, AppCategory.resolve("com.example", ApplicationInfo.CATEGORY_UNDEFINED, null))
        assertEquals(AppCategory.OTHER, AppCategory.resolve("com.example", ApplicationInfo.CATEGORY_ACCESSIBILITY, null))
    }

    @Test
    fun `an uninstalled unknown app is Other`() {
        assertEquals(AppCategory.OTHER, AppCategory.resolve("com.gone", declared = null, chosen = null))
    }

    @Test
    fun `the known list puts Photos and Maps apart`() {
        assertEquals(AppCategory.PHOTOS, AppCategory.KNOWN_APPS["com.google.android.apps.photos"])
        assertEquals(AppCategory.MAPS, AppCategory.KNOWN_APPS["com.google.android.apps.maps"])
    }
}

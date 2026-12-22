package sk.usagesync.pause

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CanPauseTest {

    @Test
    fun `only an app with a launcher icon that isn't the home screen or this app`() {
        val pm = ApplicationProvider.getApplicationContext<Context>().packageManager
        fun install(pkg: String, vararg categories: String) {
            val screen = ComponentName(pkg, "$pkg.Main")
            shadowOf(pm).addActivityIfNotPresent(screen)
            categories.forEach { category ->
                shadowOf(pm).addIntentFilterForActivity(screen, IntentFilter(Intent.ACTION_MAIN).apply {
                    addCategory(category)
                    addCategory(Intent.CATEGORY_DEFAULT)
                })
            }
        }
        install("app", Intent.CATEGORY_LAUNCHER)
        install("home", Intent.CATEGORY_HOME, Intent.CATEGORY_LAUNCHER)
        install("service")

        assertEquals(listOf("app"), listOf("app", "home", "service", "gone").filter { canPause(pm, it, own = "own") })
        assertEquals(false, canPause(pm, "app", own = "app"))
    }
}

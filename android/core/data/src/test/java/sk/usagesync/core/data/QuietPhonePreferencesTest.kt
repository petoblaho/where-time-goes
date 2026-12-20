package sk.usagesync.core.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class QuietPhonePreferencesTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun `nothing is done until marked, and a mark can be taken back`() {
        val preferences = QuietPhonePreferences(context)
        assertEquals(emptyMap<QuietStep, String>(), preferences.done())

        preferences.mark(QuietStep.GREY_EVENINGS, "")
        preferences.mark(QuietStep.NOTIFICATIONS_OFF, "com.instagram.android")
        assertEquals(
            mapOf(QuietStep.GREY_EVENINGS to "", QuietStep.NOTIFICATIONS_OFF to "com.instagram.android"),
            QuietPhonePreferences(context).done(),
        )

        preferences.mark(QuietStep.GREY_EVENINGS, null)
        assertEquals(mapOf(QuietStep.NOTIFICATIONS_OFF to "com.instagram.android"), preferences.done())
    }
}

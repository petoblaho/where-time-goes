package sk.usagesync.core.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TimeBackPreferencesTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun `every not now adds up and is kept`() {
        val preferences = TimeBackPreferences(context)
        assertEquals(TimeBack(0, 0), preferences.total())

        assertEquals(TimeBack(240_000, 1), preferences.add(240_000))
        preferences.add(60_000)

        assertEquals(TimeBack(300_000, 2), TimeBackPreferences(context).total())
    }

    @Test
    fun `a pause without a usual time counts as a pause and never takes time away`() {
        val preferences = TimeBackPreferences(context)
        preferences.add(120_000)

        preferences.add(0)
        preferences.add(-5_000)

        assertEquals(TimeBack(120_000, 3), preferences.total())
    }
}

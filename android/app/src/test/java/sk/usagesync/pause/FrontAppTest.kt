package sk.usagesync.pause

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import sk.usagesync.core.data.PAUSE_CARD_CLASS
import sk.usagesync.core.data.PauseMode
import sk.usagesync.core.data.PauseRule

class FrontAppTest {

    private val sec = 1_000L
    private val min = 60 * sec

    @Test
    fun `another app coming to the front is an open, the same app again is not`() {
        val front = FrontApp(home = "launcher")

        assertTrue(front.resumed("yt", 0))
        assertFalse(front.resumed("yt", 5 * sec)) // another screen of the same app
        assertTrue(front.resumed("launcher", 10 * sec))
        assertTrue(front.resumed("yt", 12 * sec)) // by way of the home screen, however fast
        assertEquals("yt", front.pkg)
    }

    @Test
    fun `a short trip to a share sheet or a question and back is not a second open`() {
        val front = FrontApp(home = "launcher")
        front.resumed("yt", 0)

        assertTrue(front.resumed("android", 10 * sec))
        assertFalse(front.resumed("yt", 15 * sec))

        assertEquals("yt", front.pkg)
    }

    @Test
    fun `coming back after longer, or from a third app, is an open`() {
        val front = FrontApp(home = "launcher")
        front.resumed("yt", 0)
        front.resumed("maps", 10 * sec)
        assertTrue(front.resumed("yt", 10 * sec + FrontApp.RETURN_MS + 1))

        front.resumed("maps", 2 * min)
        front.resumed("mail", 2 * min + 5 * sec)
        assertTrue(front.resumed("yt", 2 * min + 10 * sec))
    }

    @Test
    fun `a daily limit is due when the time left runs out`() {
        val rule = PauseRule("yt", PauseMode.AFTER_LIMIT, limitMinutes = 30)

        assertEquals(1_000L + 10 * min, limitDueAt(rule, usedTodayMs = 20 * min, from = 1_000L))
        // Already over: there is nothing left to wait for.
        assertNull(limitDueAt(rule, usedTodayMs = 30 * min, from = 1_000L))
        assertNull(limitDueAt(PauseRule("yt", PauseMode.EVERY_TIME), usedTodayMs = 0, from = 1_000L))
        assertNull(limitDueAt(PauseRule("yt"), usedTodayMs = 0, from = 1_000L))
    }

    @Test
    fun `the collector knows the card's screen by its real name`() {
        assertEquals(PauseActivity::class.java.name, PAUSE_CARD_CLASS)
    }
}

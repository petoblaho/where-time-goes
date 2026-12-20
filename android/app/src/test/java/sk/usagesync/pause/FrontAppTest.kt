package sk.usagesync.pause

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import sk.usagesync.core.data.PauseMode
import sk.usagesync.core.data.PauseRule

class FrontAppTest {

    private val own = "sk.usagesync"

    @Test
    fun `another app coming to the front is an open, the same app again is not`() {
        val front = FrontApp(own)

        assertTrue(front.resumed("yt"))
        assertFalse(front.resumed("yt")) // another screen of the same app
        assertTrue(front.resumed("launcher"))
        assertTrue(front.resumed("yt"))
        assertEquals("yt", front.pkg)
    }

    @Test
    fun `closing the card over an app is not a second open of it`() {
        val front = FrontApp(own)
        front.resumed("yt")

        assertFalse(front.resumed(own)) // the card
        assertFalse(front.resumed("yt")) // "Open": the app is back in front

        assertEquals("yt", front.pkg)
    }

    @Test
    fun `not now goes home, so the next open counts again`() {
        val front = FrontApp(own)
        front.resumed("yt")
        front.resumed(own)

        assertTrue(front.resumed("launcher"))
        assertTrue(front.resumed("yt"))
    }

    @Test
    fun `a daily limit is due when the time left runs out`() {
        val min = 60_000L
        val rule = PauseRule("yt", PauseMode.AFTER_LIMIT, limitMinutes = 30)

        assertEquals(1_000L + 10 * min, limitDueAt(rule, usedTodayMs = 20 * min, openedAt = 1_000L))
        // Already over: the open itself gets the card.
        assertNull(limitDueAt(rule, usedTodayMs = 30 * min, openedAt = 1_000L))
        assertNull(limitDueAt(PauseRule("yt", PauseMode.EVERY_TIME), usedTodayMs = 0, openedAt = 1_000L))
        assertNull(limitDueAt(PauseRule("yt"), usedTodayMs = 0, openedAt = 1_000L))
    }
}

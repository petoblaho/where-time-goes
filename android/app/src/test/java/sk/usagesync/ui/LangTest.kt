package sk.usagesync.ui

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import sk.usagesync.core.data.AppCategory
import sk.usagesync.core.data.Category
import sk.usagesync.core.data.PauseMode
import sk.usagesync.core.data.PauseRule
import sk.usagesync.core.data.TimeBack
import java.time.LocalDate
import java.util.Locale

/** The texts in Slovak; everything else runs in English. */
class LangTest {

    private lateinit var saved: Locale

    @Before
    fun slovak() {
        saved = Locale.getDefault()
        Locale.setDefault(Locale.forLanguageTag("sk-SK"))
    }

    @After
    fun restore() = Locale.setDefault(saved)

    @Test
    fun `durations use Slovak units`() {
        assertEquals("42 min", formatDuration(42 * 60_000L))
        assertEquals("2 h", formatDuration(120 * 60_000L))
        assertEquals("1 h 05 min", formatDuration(65 * 60_000L))
        assertEquals("1 hodina 5 minút", spokenDuration(65 * 60_000L))
        assertEquals("2 hodiny 1 minúta", spokenDuration(121 * 60_000L))
    }

    @Test
    fun `plurals follow the Slovak forms`() {
        assertEquals("1 spustenie", launches(1))
        assertEquals("3 spustenia", launches(3))
        assertEquals("5 spustení", launches(5))
        assertEquals("0 spustení", launches(0))
    }

    @Test
    fun `days and comparisons`() {
        val today = LocalDate.of(2026, 12, 10)
        assertEquals("Dnes", dayTitle(today, today))
        assertEquals("Včera", dayTitle(today.minusDays(1), today))
        assertEquals("pred 5 dňami", daySubtitle(today.minusDays(5), today))
        assertEquals("20 min menej ako obvykle do tejto hodiny", usualComparison(100 * 60_000L, 120 * 60_000L))
    }

    @Test
    fun `built-in categories are translated, own ones keep their name`() {
        assertEquals("Hry", Category.of(AppCategory.GAMES).shownLabel)
        assertEquals("Moje", Category(Category.CUSTOM_PREFIX + "x", "Moje").shownLabel)
    }

    @Test
    fun `a pause in words`() {
        assertEquals("Zapnutá pre 2 aplikácie", pausedAppsLine(PauseState(2)))
        assertEquals("Po 15 min denne · čakanie rastie", pauseSummary(PauseRule("ig", PauseMode.AFTER_LIMIT, 15)))
        assertEquals("Karta pri každom otvorení. Tlačidlá má hneď.", pauseSentence(PauseRule("ig", waitSeconds = 0, waitGrows = false)))
    }

    @Test
    fun `time back line`() {
        assertEquals("Získaný čas: 2 h 10 min, z 14 páuz", timeBackLine(TimeBack(130 * 60_000L, 14)))
        assertEquals("Teraz nie zvolené 3 razy", timeBackLine(TimeBack(0, 3)))
    }

    @Test
    fun `English is the default for other languages`() {
        Locale.setDefault(Locale.GERMANY)
        assertEquals("Today", dayTitle(LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 10)))
        assertEquals("1h 05m", formatDuration(65 * 60_000L))
    }
}

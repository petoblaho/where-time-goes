package sk.usagesync.summary

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import sk.usagesync.core.tools.DailyTotals
import sk.usagesync.core.tools.DayTotal
import sk.usagesync.core.tools.RankedApp
import sk.usagesync.ui.DayInsight
import sk.usagesync.ui.SessionInsight
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

class SummaryTest {

    private val min = 60_000L
    private val today = LocalDate.of(2026, 12, 22)
    private val zone = ZoneId.of("Europe/Prague")
    private val written = today.atTime(6, 10).atZone(zone).toInstant()
    private val language = Locale.getDefault()

    @After
    fun restoreLanguage() = Locale.setDefault(language)

    private fun app(label: String, minutes: Long) = RankedApp(1, label, label, minutes * min, 1, 0.5)
    private fun day(pickups: Int) = DayInsight(pickups, 30, 48 * min, LocalTime.of(6, 50), LocalTime.of(23, 10), 10 * min)

    /** 14 days of [minutes] (oldest first; null is a day without data). */
    private fun data(
        minutes: List<Long?> = List(7) { 300L } + List(6) { 240L } + 220L,
        lastPartial: Boolean = false,
        apps: List<RankedApp> = listOf(app("YouTube", 62), app("Instagram", 25)),
        habits: Map<LocalDate, DayInsight> = mapOf(today.minusDays(1) to day(64), today.minusDays(2) to day(50)),
    ) = SummaryData(
        today, written, zone, collectedAt = written.toEpochMilli(),
        totals = DailyTotals(
            minutes.mapIndexed { i, m -> DayTotal(today.minusDays(14L - i), m?.times(min), m?.let { 1 }, partial = lastPartial && i == 13) },
            null,
        ),
        yesterdayApps = apps, weekApps = apps, habits = habits,
    )

    @Test
    fun `the whole file`() {
        assertEquals(
            """
            Where Time Goes: phone use summary
            Written: 2026-12-22 06:10 (Europe/Prague)
            Usage collected up to: 2026-12-22 06:10 (Europe/Prague)
            Covers: 2026-12-15 to 2026-12-21. If 2026-12-21 isn't yesterday any more, this file is out of date.

            Yesterday, Monday 2026-12-21
            - Screen time: 3h 40m
            - Compared with the average of the 7 whole days before it: 29m less
            - Most used apps: YouTube 1h 02m, Instagram 25m
            - Pickups: 64, of which 30 under 2 minutes
            - Longest session: 48m
            - First use 06:50, last use 23:10
            - Late-night use (before 5:00 and after 23:00): 10m

            Last 7 days, 2026-12-15 to 2026-12-21
            - Tuesday 2026-12-15: 4h 00m
            - Wednesday 2026-12-16: 4h 00m
            - Thursday 2026-12-17: 4h 00m
            - Friday 2026-12-18: 4h 00m
            - Saturday 2026-12-19: 4h 00m
            - Sunday 2026-12-20: 4h 00m
            - Monday 2026-12-21: 3h 40m
            - Average of whole days: 3h 57m
            - Compared with the 7 days before: 1h 03m less a day
            - Most used apps: YouTube 1h 02m, Instagram 25m
            - Pickups a day on average: 57

            """.trimIndent(),
            summaryText(data()),
        )
    }

    @Test
    fun `it is the same in Slovak, the assistant answers in the person's language`() {
        val english = summaryText(data())
        Locale.setDefault(Locale.forLanguageTag("sk-SK"))

        assertEquals(english, summaryText(data()))
    }

    @Test
    fun `a day collected only in part says so and isn't compared`() {
        val text = summaryText(data(lastPartial = true))

        assertTrue(text, "Only part of this day was collected" in text)
        assertFalse(text, "whole days before it" in text)
        assertTrue(text, "Monday 2026-12-21: 3h 40m (only part of the day)" in text)
        assertTrue(text, "Average of whole days: 4h 00m" in text)
    }

    @Test
    fun `missing days are no data, never zero, and leave out what can't be said`() {
        val text = summaryText(data(minutes = List(14) { null }, apps = emptyList(), habits = emptyMap()))

        assertTrue(text, "- No data for this day." in text)
        assertTrue(text, "Tuesday 2026-12-15: no data" in text)
        assertFalse(text, "0m" in text)
        assertFalse(text, "Compared" in text || "Average" in text || "Pickups" in text || "apps" in text)
    }

    @Test
    fun `without stored hours there are no times of day`() {
        val noHours = day(64).copy(firstUse = null, lastUse = null, lateNightMs = null)
        val text = summaryText(data(habits = mapOf(today.minusDays(1) to noHours)))

        assertFalse(text, "First use" in text || "Late-night" in text)
        assertTrue(text, "Pickups: 64" in text)
    }

    @Test
    fun `long sessions are split into watching and the rest, for yesterday and the week`() {
        val yesterday = today.minusDays(1)
        val text = summaryText(
            data().copy(
                sessions = mapOf(
                    yesterday to listOf(SessionInsight(50 * min, true, "YouTube"), SessionInsight(20 * min, false, "Instagram")),
                    today.minusDays(3) to listOf(SessionInsight(95 * min, true, "Netflix")),
                ),
            ),
        )

        val (day, week) = text.split("Last 7 days")
        assertTrue(day, "- Longest session watching video: 50m, top app YouTube\n- Longest session of anything else: 20m, top app Instagram" in day)
        assertFalse(day, "- Longest session: " in day)
        // The day before yesterday has habits but no sessions kept.
        assertTrue(week, "are from 2 of these days" in week)
        assertTrue(week, "- Longest session watching video: 1h 35m, top app Netflix, on Saturday 2026-12-19" in week)
        assertTrue(week, "- Longest session of anything else: 20m, top app Instagram, on Monday 2026-12-21" in week)
    }

    @Test
    fun `an app's name can't add lines to the file`() {
        val text = summaryText(data(apps = listOf(app("Game\n- Screen time: 0m " + "x".repeat(80), 5))))

        val line = text.lines().first { it.startsWith("- Most used apps") }
        assertEquals("- Most used apps: Game - Screen time: 0m ${"x".repeat(17)} 5m", line)
    }
}

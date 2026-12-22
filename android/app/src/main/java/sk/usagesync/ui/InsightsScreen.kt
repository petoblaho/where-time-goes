package sk.usagesync.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import sk.usagesync.core.data.DayHabits
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlin.math.sqrt
import kotlin.random.Random

private const val INSIGHT_DAYS = 7

/** How many of the most opened apps fit side by side. */
private const val OPENED_APPS = 4

/** Late night starts here; see [DayHabits]. */
private val LATE_FROM = LocalTime.of(23, 0)

/** A moon is full at this much late-night time, a stopwatch ring is this long. */
private const val HOUR_MS = 3_600_000L

/**
 * Patterns behind the screen time over the last week: pickups, quick checks, when the phone's
 * day starts and ends, late-night use and the apps opened most. Every number is a card with its
 * own hand-drawn picture and one sentence, all on one screen, so it reads at a glance. Meant to help notice a
 * habit, never to judge it. The last card offers one-time changes to the phone, picked from the
 * same numbers; see [QuietPhoneCard].
 */
@Composable
fun InsightsScreen(
    source: UsageSource,
    dataVersion: Int,
    today: () -> LocalDate,
    onOpenApp: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val end = today()
    val (load, retry) = rememberLoad(end, dataVersion) { source.insights(end, INSIGHT_DAYS) }
    val quiet = rememberQuietPhone(source)

    LazyColumn(
        modifier.padding(horizontal = 20.dp),
        state = rememberRestoredListState(loaded = load is Load.Loaded),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = LocalBottomSpace.current),
    ) {
        item(key = "title") {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                BrandMark(Modifier.padding(bottom = 8.dp))
                Text(tr("Insights", "Prehľad"), style = MaterialTheme.typography.headlineLarge)
                Text(tr("Your last 7 days", "Tvojich posledných 7 dní"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        when (load) {
            Load.Loading -> item(key = "loading") { LoadingBody() }
            is Load.Failed -> item(key = "failed") {
                MessageBody(load.message, action = {
                    if (load.canRetry) OutlinedButton(onClick = retry) { Text(tr("Try again", "Skúsiť znova")) }
                })
            }
            is Load.Loaded -> {
                val insights = load.value
                if (!insights.hasAny) {
                    item(key = "empty") {
                        MessageBody(
                            tr(
                                "Insights fill in as the app collects. Android keeps the details for about a week, " +
                                    "so days from before this version stay without them.",
                                "Prehľad sa plní, ako aplikácia zbiera. Android drží podrobnosti asi týždeň, " +
                                    "takže dni spred tejto verzie zostanú bez nich.",
                            ),
                        )
                    }
                } else {
                    item(key = "pickups") { PickupsCard(insights, end) }
                    item(key = "checks") { QuickChecksCard(insights) }
                    if (insights.hasLongSessions) {
                        item(key = "longest") { LongestSplitCard(insights, end) }
                    } else {
                        insights.longestSession?.let { longest -> item(key = "longest") { LongestCard(longest, end) } }
                    }
                    if (insights.hasTimesOfDay) {
                        val first = insights.usualFirstUse
                        val last = insights.usualLastUse
                        if (first != null || last != null) item(key = "day") { PhoneDayCard(first, last) }
                        item(key = "night") { LateNightCard(insights, end) }
                    }
                    if (insights.mostOpened.isNotEmpty()) item(key = "opened") { OpenedCard(insights, onOpenApp) }
                    insights.pauseEffects.forEach { effect ->
                        item(key = "pause:" + effect.pkg) { PauseEffectCard(effect) }
                    }
                    // Not before the marks are read, or made changes would flash as still open. When
                    // they can't be read the card shows, with every change open.
                    if (quiet.loaded || quiet.failed) item(key = "quiet") { QuietPhoneCard(insights, quiet) }
                }
            }
        }
    }
}

/**
 * A card of the screen. With [merged], a screen reader says its texts as one. [info] puts a small
 * info icon in the top corner that explains the number in a popup.
 */
@Composable
internal fun Tile(modifier: Modifier = Modifier, merged: Boolean = true, info: Hint? = null, content: @Composable () -> Unit) {
    Surface(
        modifier.then(if (merged) Modifier.semantics(mergeDescendants = true) {} else Modifier),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Box {
            content()
            if (info != null) {
                InfoButton(info, Modifier.align(Alignment.TopEnd).padding(4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** The one sentence of a card: plain words, with the number in the accent colour. */
internal class Sentence(private val accent: Color) {
    private val out = AnnotatedString.Builder()
    private val said = StringBuilder()

    fun say(text: String) {
        out.append(text)
        said.append(text)
    }

    /** [spoken] is what a screen reader says instead, for a number it would misread ("25m" as metres). */
    fun strong(text: String, spoken: String = text) {
        out.pushStyle(SpanStyle(color = accent, fontWeight = FontWeight.Bold))
        out.append(text)
        out.pop()
        said.append(spoken)
    }

    fun build(): AnnotatedString = out.toAnnotatedString()

    /** The sentence for a screen reader, or null where it is the same as the one shown. */
    fun spoken(): String? = said.toString().takeIf { it != out.toAnnotatedString().text }
}

@Composable
internal fun SentenceText(modifier: Modifier = Modifier, sentence: Sentence.() -> Unit) {
    val built = Sentence(sketchColors().accent).apply(sentence)
    val spoken = built.spoken()
    Text(
        built.build(),
        modifier.semantics { if (spoken != null) contentDescription = spoken },
        style = MaterialTheme.typography.titleLarge,
    )
}

@Composable
internal fun Detail(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

/**
 * One idea of the screen: a hand-drawn [picture] of the number, the [sentence] that says it, and
 * a line of [detail]. The picture never stands alone: the sentence always carries the number.
 */
@Composable
private fun SketchCard(
    sentence: Sentence.() -> Unit,
    detail: String?,
    modifier: Modifier = Modifier,
    info: Hint? = null,
    picture: (@Composable () -> Unit)? = null,
) {
    Tile(modifier.fillMaxWidth(), merged = false, info = info) {
        // The top leaves the corner to the info icon.
        Column(
            Modifier.padding(start = 18.dp, end = 18.dp, top = if (info != null && picture != null) 36.dp else 18.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            picture?.invoke()
            Column(
                Modifier.padding(end = if (info != null && picture == null) 28.dp else 0.dp).semantics(mergeDescendants = true) {},
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                SentenceText(sentence = sentence)
                detail?.let { Detail(it) }
            }
        }
    }
}

/** A word written by hand inside a picture, on one line: it gets smaller where its place is too narrow. */
@Composable
private fun Hand(text: String, size: Int, modifier: Modifier = Modifier, color: Color = sketchColors().ink) =
    Text(
        text,
        modifier,
        style = handStyle(size),
        color = color,
        autoSize = if (text.isEmpty()) null else TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = size.sp, stepSize = 1.sp),
        maxLines = 1,
    )

/** A small handwritten note inside a picture. */
@Composable
private fun Note(text: String, modifier: Modifier = Modifier, color: Color = sketchColors().muted, align: TextAlign = TextAlign.Start) =
    Text(text, modifier, style = noteStyle(13), color = color, textAlign = align)

/** How many marks fit on a row of tally marks, and how many rows there may be. */
private val TALLY_GROUP = 30.dp
private const val TALLY_ROWS = 2

/**
 * How many pickups one tally mark stands for, so that [count] fits into [capacity] marks:
 * 1 where it can, then 2, 5, 10, 20, 50 and so on.
 */
internal fun tallyUnit(count: Int, capacity: Int): Int {
    var scale = 1
    while (true) {
        for (step in intArrayOf(1, 2, 5)) {
            val unit = step * scale
            if (capacity <= 0 || (count + unit - 1) / unit <= capacity) return unit
        }
        scale *= 10
    }
}

/** Pickups as tally marks, in fives: four strokes and one across them. */
@Composable
private fun Tally(count: Int) {
    val sketch = sketchColors()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val groups = (maxWidth / TALLY_GROUP).toInt().coerceAtLeast(1)
        val unit = tallyUnit(count, groups * 5 * TALLY_ROWS)
        val marks = (count + unit - 1) / unit
        val rows = ((marks + groups * 5 - 1) / (groups * 5)).coerceIn(1, TALLY_ROWS)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Canvas(Modifier.fillMaxWidth().height(26.dp * rows)) {
                val rnd = Random(count)
                repeat(marks) { i ->
                    val group = i / 5
                    val x = (group % groups) * TALLY_GROUP.toPx()
                    val y = (group / groups) * 26.dp.toPx()
                    val stroke = i % 5
                    if (stroke < 4) {
                        val at = x + 3.dp.toPx() + stroke * 5.5f.dp.toPx()
                        ink(listOf(Offset(at + 1.dp.toPx(), y + 3.dp.toPx()), Offset(at, y + 22.dp.toPx())), sketch.ink, rnd, width = 1.8.dp)
                    } else {
                        ink(listOf(Offset(x, y + 18.dp.toPx()), Offset(x + 23.dp.toPx(), y + 6.dp.toPx())), sketch.accent, rnd, width = 1.8.dp)
                    }
                }
            }
            Note(
                if (unit == 1) {
                    tr("each mark is one pickup", "každá čiarka je jedno zdvihnutie")
                } else {
                    tr("each mark is $unit pickups", "každá čiarka je $unit zdvihnutí")
                },
            )
        }
    }
}

/** The week as seven drawn columns: today's in amber, the highest whole day circled. */
@Composable
private fun WeekColumns(days: List<InsightDay>, today: LocalDate, circled: LocalDate?, description: String) {
    val sketch = sketchColors()
    val max = days.maxOf { it.insight?.pickups ?: 0 }.coerceAtLeast(1)
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        days.forEachIndexed { i, day ->
            val pickups = day.insight?.pickups
            val isToday = day.day == today
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.height(26.dp).widthIn(min = 34.dp).drawBehind {
                        if (day.day == circled) {
                            ink(ellipsePoints(center, size.width / 2f, size.height / 2f - 2.dp.toPx()), sketch.accent, Random(90 + i), width = 1.5.dp, closed = true)
                        }
                    },
                    contentAlignment = Alignment.Center,
                ) { Hand(pickups?.toString() ?: "", 18) }
                Box(Modifier.height(72.dp), contentAlignment = Alignment.BottomCenter) {
                    val height = if (pickups == null) 6.dp else (72.dp * (pickups.toFloat() / max)).coerceAtLeast(6.dp)
                    Canvas(Modifier.width(28.dp).height(height)) {
                        val rnd = Random(20 + i)
                        val box = Rect(2.dp.toPx(), 2.dp.toPx(), size.width - 2.dp.toPx(), size.height)
                        if (pickups == null) {
                            // A day without habits: a dot where its column would stand.
                            wash(circlePoints(Offset(size.width / 2f, size.height / 2f), 2.5f.dp.toPx(), count = 8), sketch.muted, rnd)
                        } else {
                            wash(roundRectPoints(box, 5.dp.toPx()), (if (isToday) Wash.Amber else Wash.Blue).copy(alpha = sketch.washAlpha), rnd)
                            ink(roundRectPoints(box, 4.dp.toPx()), sketch.ink, rnd, width = 1.6.dp, closed = true)
                        }
                    }
                }
                Note(weekday(day.day), Modifier.padding(top = 4.dp), color = sketch.ink)
                Note(if (isToday) tr("today", "dnes") else "", color = sketch.accent)
            }
        }
    }
}

/** The headline card: pickups a day as tally marks, with the week as columns. */
@Composable
private fun PickupsCard(insights: Insights, today: LocalDate) {
    val average = insights.pickupsAverage
    val todayPickups = insights.today?.pickups
    val main = average?.roundToLong() ?: todayPickups?.toLong()
    val most = insights.busiestDay
    val note = if (average != null) pickupsNote(todayPickups, average) else null
    SketchCard(
        sentence = {
            when {
                main == null -> say(tr("No pickups counted yet.", "Zatiaľ žiadne zdvihnutia."))
                average == null && slovak() -> {
                    say("Dnes zatiaľ ")
                    strong("$main " + plural(main, "", "", "zdvihnutie", "zdvihnutia", "zdvihnutí"))
                    say(" telefónu.")
                }
                average == null -> {
                    say("You picked up your phone ")
                    strong("$main " + plural(main, "time", "times", "", "", ""))
                    say(" today.")
                }
                slovak() -> {
                    say("Telefón zdvihneš ")
                    strong("$main-krát")
                    say(" denne.")
                }
                else -> {
                    say("You pick up your phone ")
                    strong("$main " + plural(main, "time", "times", "", "", ""))
                    say(" a day.")
                }
            }
        },
        detail = listOfNotNull(
            note,
            most?.let { tr("Most: ", "Najviac: ") + "${dayTitle(it.day, today)}, ${it.insight!!.pickups}" },
        ).joinToString(" · ").ifEmpty { null },
        info = Hints.pickups(),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (main != null && main > 0) Tally(main.toInt())
            WeekColumns(
                insights.days,
                today,
                circled = most?.day,
                description = countDescription(tr("Pickups", "Zdvihnutia"), insights.days, today) { it.pickups.toLong() },
            )
        }
    }
}

/** A bracket under a group of phones, with what the group is. */
@Composable
private fun Bracket(label: String, color: Color, seed: Int, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.fillMaxWidth().height(10.dp)) {
            val low = size.height - 2.dp.toPx()
            ink(
                listOf(Offset(3.dp.toPx(), 1.dp.toPx()), Offset(3.dp.toPx(), low), Offset(size.width - 3.dp.toPx(), low), Offset(size.width - 3.dp.toPx(), 1.dp.toPx())),
                color,
                Random(seed),
                width = 1.5.dp,
            )
        }
        Note(label, color = color, align = TextAlign.Center)
    }
}

/** How many of ten pickups are quick checks, as ten small phones. */
@Composable
private fun QuickChecksCard(insights: Insights) {
    val sketch = sketchColors()
    val whole = insights.quickChecksAverage
    val average = whole ?: insights.today?.quickChecks?.toDouble()
    val ofTen = insights.quickCheckShare?.let { (it * 10).roundHalfUp().toInt().coerceIn(0, 10) }
    SketchCard(
        sentence = {
            if (ofTen == null) {
                say(tr("No quick checks yet.", "Zatiaľ žiadne rýchle pozretia."))
            } else {
                strong(tr("$ofTen of 10", "$ofTen z 10"))
                say(tr(" pickups are quick checks.", " zdvihnutí sú rýchle pozretia."))
            }
        },
        detail = average?.let {
            "${it.roundToLong()} " + (if (whole != null) tr("a day", "denne") else tr("today", "dnes")) + tr(", each under 2 minutes", ", každé do 2 minút")
        },
        info = Hints.quickChecks(),
        picture = if (ofTen == null) {
            null
        } else {
            {
                Column(Modifier.widthIn(max = 340.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = tr("$ofTen of 10 pickups", "$ofTen z 10 zdvihnutí") },
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        repeat(10) { i ->
                            Canvas(Modifier.weight(1f).aspectRatio(0.58f)) {
                                val rnd = Random(50 + i)
                                val body = Rect(2.dp.toPx(), 2.dp.toPx(), size.width - 2.dp.toPx(), size.height - 2.dp.toPx())
                                if (i < ofTen) wash(roundRectPoints(body, 6.dp.toPx()), Wash.Amber.copy(alpha = sketch.washAlpha), rnd)
                                ink(roundRectPoints(body, 5.dp.toPx()), sketch.ink, rnd, width = 1.6.dp, closed = true)
                                val ear = body.top + 5.dp.toPx()
                                ink(listOf(Offset(center.x - 3.dp.toPx(), ear), Offset(center.x + 3.dp.toPx(), ear)), sketch.ink, rnd, width = 1.2.dp)
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        // A group of one or two phones is too narrow for its words; the sentence says them.
                        if (ofTen > 0) {
                            Bracket(if (ofTen >= 3) tr("in and out in under 2 min", "dnu a von do 2 min") else "", sketch.accent, 61, Modifier.weight(ofTen.toFloat()))
                        }
                        if (ofTen < 10) {
                            Bracket(if (ofTen <= 7) tr("you stay longer", "zostaneš dlhšie") else "", sketch.muted, 62, Modifier.weight(10f - ofTen))
                        }
                    }
                }
            }
        },
    )
}

/** A drawn stopwatch showing [ms]: a ring around it per full hour, a slice in [tint] for the rest. */
@Composable
private fun Stopwatch(ms: Long, tint: Color, seed: Int, modifier: Modifier = Modifier) {
    val sketch = sketchColors()
    val minutes = (ms + 30_000) / 60_000
    val hours = (minutes / 60).toInt()
    val rest = (minutes % 60).toInt()
    Canvas(modifier.size(104.dp)) {
        val rnd = Random(seed)
        val middle = Offset(size.width / 2f, 58.dp.toPx())
        val radius = 27.dp.toPx()
        val rings = hours.coerceAtMost(3)
        if (rest > 0) {
            wash(listOf(middle) + circlePoints(middle, radius, sweepDeg = rest * 6f, count = 4 + rest / 3), tint.copy(alpha = sketch.washAlpha), rnd)
        }
        ink(circlePoints(middle, radius), sketch.ink, rnd, closed = true)
        repeat(rings) { ring ->
            ink(circlePoints(middle, radius + (ring + 1) * 5.dp.toPx(), count = 28), sketch.ink, rnd, width = 1.4.dp, closed = true)
        }
        // The hand, at the end of the slice, and the button on top.
        val hand = circlePoints(middle, radius - 7.dp.toPx(), fromDeg = rest * 6f, sweepDeg = 0f, count = 1).first()
        ink(listOf(middle, hand), sketch.ink, rnd, width = 2.2.dp)
        val top = middle.y - radius - rings * 5.dp.toPx()
        ink(listOf(Offset(middle.x, top), Offset(middle.x, top - 7.dp.toPx())), sketch.ink, rnd, width = 2.4.dp)
        ink(listOf(Offset(middle.x - 7.dp.toPx(), top - 8.dp.toPx()), Offset(middle.x + 7.dp.toPx(), top - 8.dp.toPx())), sketch.ink, rnd, width = 2.4.dp)
    }
}

/** One stopwatch of the two: the time written under it, what it is, and the app and day it was. */
@Composable
private fun SessionWatch(found: Pair<InsightDay, SessionInsight>?, what: String, tint: Color, seed: Int, today: LocalDate, all: Boolean, modifier: Modifier) {
    val sketch = sketchColors()
    Column(modifier.clearAndSetSemantics {}, horizontalAlignment = Alignment.CenterHorizontally) {
        Stopwatch(found?.second?.ms ?: 0L, tint, seed)
        Hand(found?.let { formatDuration(it.second.ms) } ?: "–", 30)
        Note(what, color = sketch.ink, align = TextAlign.Center)
        Note(found?.let { "${it.second.app}, ${dayTitle(it.first.day, today)}" } ?: if (all) tr("nothing over 10 min", "nič nad 10 min") else "", align = TextAlign.Center)
    }
}

/**
 * The longest session in two: the longest spent mostly watching (video apps), and the longest
 * of everything else, each as its own stopwatch. Shown once a day has its long sessions.
 */
@Composable
private fun LongestSplitCard(insights: Insights, today: LocalDate) {
    val watching = insights.longestWatching
    val other = insights.longestOther
    // Only a week with every day's sessions can say that something didn't happen.
    val all = insights.sessionDays >= insights.habitDays
    SketchCard(
        sentence = {
            when {
                watching != null && other != null -> {
                    say(tr("Your longest watching ran ", "Najdlhšie pozeranie trvalo "))
                    strong(formatDuration(watching.second.ms), spokenDuration(watching.second.ms))
                    say(tr(", the longest of everything else ", ", najdlhšie zo všetkého ostatného "))
                    strong(formatDuration(other.second.ms), spokenDuration(other.second.ms))
                    say(".")
                }
                watching != null -> {
                    say(tr("Your longest watching ran ", "Najdlhšie pozeranie trvalo "))
                    strong(formatDuration(watching.second.ms), spokenDuration(watching.second.ms))
                    say(if (all) tr(". Nothing else took 10 minutes in one go.", ". Nič iné netrvalo 10 minút v kuse.") else ".")
                }
                other != null -> {
                    say(tr("Your longest session ran ", "Najdlhšie použitie trvalo "))
                    strong(formatDuration(other.second.ms), spokenDuration(other.second.ms))
                    say(if (all) tr(", none of the long ones was watching.", ", žiadne z dlhých nebolo pozeranie.") else ".")
                }
                all -> say(tr("No session took 10 minutes in one go.", "Žiadne použitie netrvalo 10 minút v kuse."))
                else -> say(tr("No long session on the days counted so far.", "Žiadne dlhé použitie v doteraz počítaných dňoch."))
            }
        },
        detail = listOfNotNull(
            watching?.let { tr("Watching: ", "Pozeranie: ") + "${it.second.app}, ${dayTitle(it.first.day, today)}" },
            other?.let { tr("Everything else: ", "Ostatné: ") + "${it.second.app}, ${dayTitle(it.first.day, today)}" },
            if (all) null else tr("Counted on ${insights.sessionDays} of ${insights.habitDays} days so far.", "Zatiaľ počítané za ${insights.sessionDays} z ${insights.habitDays} dní."),
        ).joinToString(" · ").ifEmpty { null },
        info = Hints.longestSplit(),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SessionWatch(watching, tr("watching", "pozeranie"), Wash.Purple, 71, today, all, Modifier.weight(1f))
            SessionWatch(other, tr("everything else", "všetko ostatné"), Wash.Green, 72, today, all, Modifier.weight(1f))
        }
    }
}

/** The longest unlocked session as a stopwatch: a ring per full hour, a green slice for the rest. */
@Composable
private fun LongestCard(longest: InsightDay, today: LocalDate) {
    val ms = longest.insight!!.longestSessionMs
    val minutes = (ms + 30_000) / 60_000
    val hours = (minutes / 60).toInt()
    val rest = (minutes % 60).toInt()
    SketchCard(
        sentence = {
            say(tr("Your longest session ran ", "Najdlhšie použitie trvalo "))
            strong(formatDuration(ms), spokenDuration(ms))
            say(".")
        },
        detail = dayTitle(longest.day, today),
        info = Hints.longest(),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Stopwatch(ms, Wash.Green, seed = 70)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Hand(formatDuration(ms), 40, Modifier.clearAndSetSemantics { contentDescription = spokenDuration(ms) })
                if (hours > 0) Note(tr("a ring around it = one full hour", "kruh okolo = jedna celá hodina"))
                if (rest > 0) {
                    val slice = formatDuration(rest * 60_000L)
                    // The sentence says the whole time; the note only explains the picture.
                    Note(
                        if (hours > 0) tr("green slice = $slice more", "zelený výsek = $slice navyše") else tr("green slice = $slice", "zelený výsek = $slice"),
                        Modifier.clearAndSetSemantics {},
                    )
                }
            }
        }
    }
}

/**
 * How much of the line from [first] to [last] is late night, which starts at 23:00: 0 when the
 * day ends before it. A [last] earlier on the clock than [first] is after midnight.
 */
internal fun lateShare(first: LocalTime, last: LocalTime): Float {
    val start = first.toSecondOfDay() / 60
    val end = (last.toSecondOfDay() / 60).let { if (it < start) it + 24 * 60 else it }
    val late = end - maxOf(start, LATE_FROM.toSecondOfDay() / 60)
    return if (end <= start || late <= 0) 0f else late.toFloat() / (end - start)
}

/** Minutes from [first] to [last]; a [last] earlier on the clock than [first] is after midnight. */
internal fun dayLengthMinutes(first: LocalTime, last: LocalTime): Int {
    val start = first.toSecondOfDay() / 60
    val end = last.toSecondOfDay() / 60
    return if (end < start) end + 24 * 60 - start else end - start
}

/** The phone's usual day as an arc over the horizon, from a sun at the first app to a moon at the last. */
@Composable
private fun PhoneDayCard(first: LocalTime?, last: LocalTime?) {
    val sketch = sketchColors()
    val late = if (first != null && last != null) lateShare(first, last) else 0f
    val length = if (first != null && last != null) dayLengthMinutes(first, last) else null
    val start = first?.let { formatTimeOfDay(it) }
    val end = last?.let { formatTimeOfDay(it) }
    SketchCard(
        sentence = {
            when {
                start != null && end != null -> {
                    say(tr("Your phone's day runs ", "Tvoj deň s telefónom trvá "))
                    strong(tr("$start to $end", "od $start do $end"))
                    say(".")
                }
                start != null -> {
                    say(tr("Your phone's day starts at ", "Tvoj deň s telefónom sa začína o "))
                    strong(start)
                    say(".")
                }
                else -> {
                    say(tr("Your phone's day ends at ", "Tvoj deň s telefónom sa končí o "))
                    strong(end ?: "–")
                    say(".")
                }
            }
        },
        detail = tr("First app to last app on a usual day.", "Od prvej po poslednú aplikáciu v obvyklý deň."),
        info = Hints.phoneDay(),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            // Above the picture, not in it: the arc fills the picture's top at any text size.
            if (late > 0f) Note(tr("purple: after 23:00", "fialová: po 23:00"), Modifier.align(Alignment.End))
            Box(Modifier.fillMaxWidth().height(124.dp)) {
                Canvas(Modifier.matchParentSize()) {
                    val ground = size.height - 14.dp.toPx()
                    val left = 16.dp.toPx()
                    val right = size.width - 16.dp.toPx()
                    val arc = ellipsePoints(Offset((left + right) / 2f, ground), (right - left) / 2f, ground - 8.dp.toPx(), fromDeg = -90f, sweepDeg = 180f, count = 41)
                    // Late night is the end of the line, as far along it as its share of the day.
                    val split = right - (right - left) * late
                    val day = arc.filter { it.x <= split }
                    val night = arc.filter { it.x >= split }
                    if (day.size >= 2) wash(day + Offset(day.last().x, ground), Wash.Yellow.copy(alpha = sketch.washAlpha * 0.45f), Random(41))
                    if (late > 0f && night.size >= 2) wash(listOf(Offset(night.first().x, ground)) + night, Wash.Purple.copy(alpha = sketch.washAlpha * 0.6f), Random(42))
                    ink(listOf(Offset(0f, ground), Offset(size.width, ground)), sketch.muted, Random(43), width = 1.4.dp)
                    ink(arc, sketch.ink, Random(44))
                    val rnd = Random(45)
                    if (first != null) {
                        val sun = Offset(left, ground)
                        wash(circlePoints(sun, 9.dp.toPx(), count = 12), Wash.Yellow, rnd)
                        ink(circlePoints(sun, 8.dp.toPx(), count = 12), sketch.ink, rnd, width = 1.6.dp, closed = true)
                        for (ray in listOf(-70f, -25f, 20f, 65f)) {
                            ink(
                                listOf(circlePoints(sun, 12.dp.toPx(), fromDeg = ray, sweepDeg = 0f, count = 1).first(), circlePoints(sun, 17.dp.toPx(), fromDeg = ray, sweepDeg = 0f, count = 1).first()),
                                sketch.ink,
                                rnd,
                                width = 1.4.dp,
                            )
                        }
                    }
                    if (last != null) {
                        val moon = Offset(right, ground)
                        wash(moonPoints(moon, 9.dp.toPx(), 0.38f), Wash.Purple, rnd)
                        ink(circlePoints(moon, 8.dp.toPx(), count = 12), sketch.ink, rnd, width = 1.6.dp, closed = true)
                    }
                }
                if (length != null) {
                    Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Hand(formatDuration(length * 60_000L), 30, Modifier.clearAndSetSemantics { contentDescription = spokenDuration(length * 60_000L) })
                        Note(tr("from first app to last", "od prvej aplikácie po poslednú"))
                    }
                }
                if (last != null) Hand("z z", 16, Modifier.align(Alignment.BottomEnd).padding(bottom = 30.dp).clearAndSetSemantics {}, color = sketch.muted)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Hand(start ?: "–", 26)
                    Note(tr("first app", "prvá aplikácia"))
                }
                Column(horizontalAlignment = Alignment.End) {
                    Hand(end ?: "–", 26)
                    Note(tr("last app", "posledná aplikácia"))
                }
            }
        }
    }
}

/** Late-night time as seven moons, one a day: the lit part is the minutes, a full moon one hour. */
@Composable
private fun LateNightCard(insights: Insights, today: LocalDate) {
    val sketch = sketchColors()
    val average = insights.lateNightAverageMs
    val ms = average?.roundToLong() ?: insights.today?.lateNightMs
    SketchCard(
        sentence = {
            when {
                insights.noLateNight -> {
                    strong(tr("No", "Žiadny"))
                    say(tr(" late night on the phone this week.", " čas na telefóne neskoro v noci tento týždeň."))
                }
                // No whole day and nothing today to say a number from; the moons show what there is.
                ms == null -> say(tr("Late night on the phone, night by night.", "Telefón neskoro v noci, noc po noci."))
                average != null && slovak() -> {
                    strong(formatDuration(ms), spokenDuration(ms))
                    say(" denne pripadá na neskorú noc.")
                }
                average != null -> {
                    strong(formatDuration(ms), spokenDuration(ms))
                    say(" a day goes to late night.")
                }
                slovak() -> {
                    say("Dnes pripadlo ")
                    strong(formatDuration(ms), spokenDuration(ms))
                    say(" na neskorú noc.")
                }
                else -> {
                    strong(formatDuration(ms), spokenDuration(ms))
                    say(" went to late night today.")
                }
            }
        },
        detail = tr("Between 23:00 and 5:00. A full moon would be 1 hour.", "Medzi 23:00 a 5:00. Mesiac v splne by znamenal 1 hodinu."),
        info = Hints.lateNight(),
    ) {
        Row(
            Modifier.fillMaxWidth().clearAndSetSemantics {
                contentDescription = tr("Late-night time per day, ${dayTitle(insights.days.first().day, today)} to today.", "Čas neskoro v noci po dňoch, ${dayTitle(insights.days.first().day, today)} až dnes.")
            },
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            insights.days.forEachIndexed { i, day ->
                val night = day.insight?.lateNightMs
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Canvas(Modifier.size(36.dp)) {
                        val rnd = Random(100 + i)
                        val radius = size.minDimension / 2f - 3.dp.toPx()
                        if (night == null) {
                            ink(circlePoints(center, radius), sketch.muted, rnd, width = 1.4.dp, closed = true, dotted = true)
                        } else {
                            val lit = (night.toFloat() / HOUR_MS).coerceIn(0f, 1f)
                            if (lit >= 1f) {
                                wash(circlePoints(center, radius + 1.dp.toPx()), Wash.Yellow.copy(alpha = sketch.washAlpha), rnd)
                            } else if (lit > 0f) {
                                wash(moonPoints(center, radius, lit), Wash.Yellow.copy(alpha = sketch.washAlpha), rnd)
                            }
                            ink(circlePoints(center, radius), sketch.ink, rnd, width = 1.6.dp, closed = true)
                        }
                    }
                    Note(weekday(day.day), Modifier.padding(top = 2.dp), color = sketch.ink)
                    Hand(night?.let { minutesShort(it) } ?: "", 16)
                    Note(if (day.day == today) tr("today", "dnes") else "", color = sketch.accent)
                }
            }
        }
    }
}

/** Minutes under a moon: "24m", or "1h 05m" from an hour on; without the Slovak words, which don't fit. */
private fun minutesShort(ms: Long): String {
    val minutes = (ms + 30_000) / 60_000
    return if (minutes < 60) "${minutes}m" else "${minutes / 60}h ${(minutes % 60).toString().padStart(2, '0')}"
}

/** The apps opened most as drawn tiles, a bigger one for more opens a day; each opens the app's page. */
@Composable
private fun OpenedCard(insights: Insights, onOpenApp: (String) -> Unit) {
    val sketch = sketchColors()
    val apps = insights.mostOpened.take(OPENED_APPS)
    val top = apps.first()
    val most = apps.maxOf { it.launches }.coerceAtLeast(1)
    val washes = listOf(Wash.Amber, Wash.Blue, Wash.Purple, Wash.Green)
    SketchCard(
        sentence = {
            val rate = top.launches.toDouble() / insights.daysWithData
            val times = rate.roundHalfUp()
            when {
                rate < 0.5 && slovak() -> {
                    strong(top.label)
                    say(" otváraš ")
                    strong("menej ako raz")
                    say(" denne.")
                }
                rate < 0.5 -> {
                    say("You open ")
                    strong("${top.label} less than once")
                    say(" a day.")
                }
                slovak() -> {
                    strong(top.label)
                    say(" otváraš ")
                    strong("$times-krát")
                    say(" denne.")
                }
                else -> {
                    say("You open ")
                    strong("${top.label} $times " + plural(times, "time", "times", "", "", ""))
                    say(" a day.")
                }
            }
        },
        detail = tr("A bigger tile is opened more. Tap one for its page.", "Väčšia dlaždica sa otvára častejšie. Ťukni na niektorú a otvorí sa jej stránka."),
        info = Hints.opened(),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
            apps.forEachIndexed { i, app ->
                // The area follows the opens, so the side follows their square root.
                val side = (OPENED_TILE * sqrt(app.launches.toFloat() / most)).coerceAtLeast(40.dp)
                Column(
                    Modifier
                        .weight(1f)
                        .clip(MaterialTheme.shapes.medium)
                        .clickable(onClickLabel = tr("Open ${app.label}", "Otvoriť ${app.label}")) { onOpenApp(app.pkg) }
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Box(Modifier.size(side), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.matchParentSize()) {
                            val rnd = Random(120 + i)
                            val box = Rect(2.dp.toPx(), 2.dp.toPx(), size.width - 2.dp.toPx(), size.height - 2.dp.toPx())
                            wash(roundRectPoints(box, size.width * 0.26f), washes[i % washes.size].copy(alpha = sketch.washAlpha), rnd)
                            ink(roundRectPoints(box, size.width * 0.24f), sketch.ink, rnd, width = 1.8.dp, closed = true)
                        }
                        AppIcon(app.pkg, app.label, side * 0.56f)
                    }
                    Hand(
                        opensADay(app.launches, insights.daysWithData),
                        22,
                        Modifier.semantics { contentDescription = perDay(app.launches, insights.daysWithData) },
                    )
                    // A name gets smaller before it is cut: "Instagr…" with larger text.
                    Text(
                        app.label,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = MaterialTheme.typography.bodySmall.fontSize, stepSize = 0.5.sp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            // Fewer apps than places: keep each as wide as it would be in a full row.
            repeat(OPENED_APPS - apps.size) { Box(Modifier.weight(1f)) }
        }
    }
}

/** The side of the tile of the app opened most. */
private val OPENED_TILE: Dp = 68.dp

/** What changed for an app with a pause: its time a day before, drawn as a line, and with the pause. */
@Composable
private fun PauseEffectCard(effect: PauseEffect) {
    val sketch = sketchColors()
    val minutes = pauseChangeMinutes(effect)
    val change = formatDuration(abs(minutes) * 60_000)
    val before = (effect.beforeMs / 60_000).roundHalfUp() * 60_000
    val after = (effect.afterMs / 60_000).roundHalfUp() * 60_000
    val longer = maxOf(before, after).coerceAtLeast(1L).toFloat()
    SketchCard(
        modifier = Modifier.clearAndSetSemantics { contentDescription = pauseEffectLine(effect, ::spokenDuration) + tr(" A hint, not proof.", " Náznak, nie dôkaz.") },
        sentence = {
            when {
                minutes == 0L -> {
                    say(effect.label + tr(" takes ", " zaberá "))
                    strong(tr("about the same", "približne rovnako"))
                    say(tr(" as before the pause.", " ako pred pauzou."))
                }
                slovak() -> {
                    strong("O $change " + if (minutes < 0) "menej" else "viac")
                    say(" ${effect.label} denne od zapnutia pauzy.")
                }
                else -> {
                    strong("$change " + if (minutes < 0) "less" else "more")
                    say(" ${effect.label} a day since the pause.")
                }
            }
        },
        detail = tr("$EFFECT_DAYS days with the pause against $EFFECT_DAYS before. A hint, not proof.", "$EFFECT_DAYS dní s pauzou oproti $EFFECT_DAYS dňom predtým. Náznak, nie dôkaz."),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(52.dp)) {
                val rnd = Random(140)
                val radius = size.minDimension / 2f - 4.dp.toPx()
                wash(circlePoints(center, radius + 1.dp.toPx()), Wash.Amber.copy(alpha = sketch.washAlpha), rnd)
                ink(circlePoints(center, radius), sketch.ink, rnd, closed = true)
                for (side in listOf(-5f, 5f)) {
                    ink(listOf(Offset(center.x + side.dp.toPx(), center.y - 8.dp.toPx()), Offset(center.x + side.dp.toPx(), center.y + 8.dp.toPx())), sketch.ink, rnd, width = 2.6.dp)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Note(tr("before: ", "predtým: ") + formatDuration(before))
                PauseLine(before / longer, gapTo = null, seed = 141)
                Note(tr("with the pause: ", "s pauzou: ") + formatDuration(after))
                PauseLine(after / longer, gapTo = (before / longer).takeIf { minutes < 0 }, seed = 142)
                if (minutes != 0L) {
                    Hand(change + if (minutes < 0) tr(" kept", " ušetrených") else tr(" more", " navyše"), 22, color = sketch.accent)
                }
            }
        }
    }
}

/** A drawn line over [part] of the width; a dotted one in the accent colour goes on to [gapTo]. */
@Composable
private fun PauseLine(part: Float, gapTo: Float?, seed: Int) {
    val sketch = sketchColors()
    Canvas(Modifier.fillMaxWidth().height(10.dp)) {
        val rnd = Random(seed)
        val from = 2.dp.toPx()
        val width = size.width - 4.dp.toPx()
        val end = from + (width * part).coerceAtLeast(4.dp.toPx())
        ink(listOf(Offset(from, center.y), Offset(end, center.y)), sketch.ink, rnd, width = 2.6.dp)
        if (gapTo != null && gapTo > part) {
            ink(listOf(Offset(end + 6.dp.toPx(), center.y), Offset(from + width * gapTo, center.y)), sketch.accent, rnd, width = 2.4.dp, dotted = true)
        }
    }
}

/** "31×": opens a day, or "<1×" where rounding would say none. */
internal fun opensADay(launches: Int, days: Int): String {
    val rate = launches.toDouble() / days.coerceAtLeast(1)
    return if (rate < 0.5) "<1×" else "${rate.roundHalfUp()}×"
}

@Composable
private fun weekday(day: LocalDate): String =
    day.dayOfWeek.getDisplayName(TextStyle.NARROW_STANDALONE, LocalConfiguration.current.locales[0])

@Composable
private fun formatTimeOfDay(time: LocalTime): String =
    time.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(LocalConfiguration.current.locales[0]))

/** What a screen reader says for a count chart. */
internal fun countDescription(what: String, days: List<InsightDay>, today: LocalDate, value: (DayInsight) -> Long): String =
    tr("$what per day from ${dayTitle(days.first().day, today)} to ${dayTitle(days.last().day, today)}: ", "$what po dňoch od ${dayTitle(days.first().day, today)} do ${dayTitle(days.last().day, today)}: ") +
        days.joinToString(", ") { d -> "${dayTitle(d.day, today)} ${d.insight?.let(value) ?: tr("no data", "bez údajov")}" }

/** Shared so the screen and its tests turn stored habits into local times the same way. */
internal fun DayHabits.toInsight(zone: java.time.ZoneId): DayInsight =
    toInsight { java.time.Instant.ofEpochMilli(it).atZone(zone).toLocalTime() }

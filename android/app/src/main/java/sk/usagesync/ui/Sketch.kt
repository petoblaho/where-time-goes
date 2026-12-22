package sk.usagesync.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import sk.usagesync.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/*
 * The hand-drawn look of the Insights pictures: ink lines that wobble a little, a wash of colour
 * under them, and two handwriting fonts for the words inside a picture. Every line is drawn from
 * a seeded random, so a picture looks the same each time it is drawn. Font licences: assets/fonts.
 */

/** Numbers and short words written inside a sketch. */
private val HandFont = FontFamily(Font(R.font.caveat_bold, FontWeight.Bold))

/** Small notes inside a sketch. */
private val NoteFont = FontFamily(Font(R.font.patrick_hand, FontWeight.Normal))

internal fun handStyle(size: Int) =
    TextStyle(fontFamily = HandFont, fontWeight = FontWeight.Bold, fontSize = size.sp, lineHeight = (size * 1.05f).sp)

internal fun noteStyle(size: Int) =
    TextStyle(fontFamily = NoteFont, fontWeight = FontWeight.Normal, fontSize = size.sp, lineHeight = (size * 1.2f).sp)

/** The colours a sketch is drawn in: ink and notes follow the theme; [accent] marks the number in a sentence. */
internal data class SketchColors(val ink: Color, val muted: Color, val accent: Color, val washAlpha: Float)

@Composable
internal fun sketchColors(): SketchColors {
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < 0.5f
    return SketchColors(
        ink = colors.onSurface,
        muted = colors.onSurfaceVariant,
        accent = if (dark) Color(0xFFFFB23E) else Color(0xFFA85400),
        washAlpha = if (dark) 0.85f else 0.6f,
    )
}

/** The washes of colour under the ink; the same in both themes. */
internal object Wash {
    val Amber = Color(0xFFF2A541)
    val Blue = Color(0xFF7FA6D9)
    val Purple = Color(0xFF9B86C9)
    val Yellow = Color(0xFFF2C84E)
    val Green = Color(0xFF8DBF8B)
}

/** More points along [points], each nudged off its place by up to [amount]. */
private fun wobble(points: List<Offset>, closed: Boolean, rnd: Random, amount: Float, step: Float): List<Offset> {
    if (points.size < 2) return points
    val out = ArrayList<Offset>()
    val n = points.size
    val last = if (closed) n else n - 1
    for (i in 0 until last) {
        val a = points[i]
        val b = points[(i + 1) % n]
        val parts = max(1, ((b - a).getDistance() / step).roundToInt())
        for (k in 0 until parts) {
            val t = k.toFloat() / parts
            out += Offset(
                a.x + (b.x - a.x) * t + (rnd.nextFloat() - 0.5f) * 2f * amount,
                a.y + (b.y - a.y) * t + (rnd.nextFloat() - 0.5f) * 2f * amount,
            )
        }
    }
    if (!closed) out += points.last()
    return out
}

/** A curve through the middles of [points], so the nudges read as a hand and not as corners. */
private fun smooth(points: List<Offset>, closed: Boolean): Path {
    val path = Path()
    val n = points.size
    if (n < 2) return path
    fun mid(i: Int): Offset {
        val a = points[i % n]
        val b = points[(i + 1) % n]
        return Offset((a.x + b.x) / 2f, (a.y + b.y) / 2f)
    }
    if (closed) {
        val start = mid(n - 1)
        path.moveTo(start.x, start.y)
        for (i in 0 until n) {
            val m = mid(i)
            path.quadraticTo(points[i].x, points[i].y, m.x, m.y)
        }
        path.close()
    } else {
        path.moveTo(points[0].x, points[0].y)
        for (i in 1 until n - 1) {
            val m = mid(i)
            path.quadraticTo(points[i].x, points[i].y, m.x, m.y)
        }
        path.lineTo(points[n - 1].x, points[n - 1].y)
    }
    return path
}

/** An ink line through [points]: drawn twice, as a pen going over its own line. [dotted] draws dots instead. */
internal fun DrawScope.ink(
    points: List<Offset>,
    color: Color,
    rnd: Random,
    width: Dp = 2.dp,
    closed: Boolean = false,
    dotted: Boolean = false,
) {
    val w = width.toPx()
    val path = smooth(wobble(points, closed, rnd, w * 0.45f, 10.dp.toPx()), closed)
    if (dotted) {
        val dots = PathEffect.dashPathEffect(floatArrayOf(1f, 7.dp.toPx()))
        drawPath(path, color, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = dots))
        return
    }
    drawPath(path, color, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
    translate(0.9.dp.toPx(), 0.7.dp.toPx()) {
        drawPath(path, color.copy(alpha = color.alpha * 0.5f), style = Stroke(w * 0.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** A filled shape with an uneven edge, like colour brushed on before the ink. */
internal fun DrawScope.wash(points: List<Offset>, color: Color, rnd: Random) {
    drawPath(smooth(wobble(points, closed = true, rnd, 2.dp.toPx(), 9.dp.toPx()), closed = true), color)
}

/** Points on an ellipse around [center], from [fromDeg] clockwise from the top, over [sweepDeg]. */
internal fun ellipsePoints(center: Offset, rx: Float, ry: Float, fromDeg: Float = 0f, sweepDeg: Float = 360f, count: Int = 24): List<Offset> {
    // A full turn leaves out its last point: it would repeat the first.
    val steps = if (sweepDeg >= 360f) count else count - 1
    return List(count) { i ->
        val angle = (fromDeg + sweepDeg * i / steps.coerceAtLeast(1)) * PI.toFloat() / 180f
        Offset(center.x + rx * sin(angle), center.y - ry * cos(angle))
    }
}

internal fun circlePoints(center: Offset, radius: Float, fromDeg: Float = 0f, sweepDeg: Float = 360f, count: Int = 24) =
    ellipsePoints(center, radius, radius, fromDeg, sweepDeg, count)

/** The corners of [rect], each cut by [corner], clockwise from the top left. */
internal fun roundRectPoints(rect: Rect, corner: Float): List<Offset> {
    val c = corner.coerceAtMost(minOf(rect.width, rect.height) / 2f)
    val k = c * 0.3f
    return listOf(
        Offset(rect.left + c, rect.top), Offset(rect.right - c, rect.top),
        Offset(rect.right - k, rect.top + k), Offset(rect.right, rect.top + c),
        Offset(rect.right, rect.bottom - c), Offset(rect.right - k, rect.bottom - k),
        Offset(rect.right - c, rect.bottom), Offset(rect.left + c, rect.bottom),
        Offset(rect.left + k, rect.bottom - k), Offset(rect.left, rect.bottom - c),
        Offset(rect.left, rect.top + c), Offset(rect.left + k, rect.top + k),
    )
}

/**
 * The lit part of a moon of [radius] around [center]: its right edge, and a line that moves left
 * as [lit] goes from 0 (nothing) to 1 (all of it). The area grows evenly with [lit].
 */
internal fun moonPoints(center: Offset, radius: Float, lit: Float): List<Offset> {
    val edge = ellipsePoints(center, radius, radius, fromDeg = 0f, sweepDeg = 180f, count = 12)
    // Bottom to top; to the right of the middle for a crescent, to the left once past half.
    val bulge = radius * (1f - 2f * lit.coerceIn(0f, 1f))
    val line = List(10) { i ->
        val angle = (180f - 180f * (i + 1) / 11f) * PI.toFloat() / 180f
        Offset(center.x + bulge * sin(angle), center.y - radius * cos(angle))
    }
    return edge + line
}

/** A hand-drawn checkbox: an empty square, or a ticked one on a green wash. */
@Composable
internal fun SketchCheck(done: Boolean, modifier: Modifier = Modifier) {
    val sketch = sketchColors()
    Canvas(modifier.size(32.dp)) {
        val rnd = Random(if (done) 7 else 8)
        val box = Rect(4.dp.toPx(), 4.dp.toPx(), size.width - 4.dp.toPx(), size.height - 4.dp.toPx())
        if (done) wash(roundRectPoints(box.inflate(2.dp.toPx()), 6.dp.toPx()), Wash.Green.copy(alpha = sketch.washAlpha), rnd)
        ink(roundRectPoints(box, 5.dp.toPx()), if (done) sketch.muted else sketch.ink, rnd, closed = true)
        if (done) {
            val tick = listOf(
                Offset(box.left + box.width * 0.2f, box.top + box.height * 0.5f),
                Offset(box.left + box.width * 0.45f, box.top + box.height * 0.8f),
                Offset(box.right + 2.dp.toPx(), box.top - 1.dp.toPx()),
            )
            ink(tick, sketch.ink, rnd, width = 2.5.dp)
        }
    }
}

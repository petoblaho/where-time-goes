package sk.usagesync.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Space a scrolling screen leaves free at its end, so its last row can be scrolled clear of the
 * floating navigation and the system bar. Content itself runs behind both.
 */
internal val LocalBottomSpace = compositionLocalOf { 0.dp }

internal val NAV_HEIGHT = 72.dp

/** Between the navigation and the system bar. */
private val NAV_GAP = 4.dp

/** The least distance to the screen's edge, for phones that hide the gesture bar. */
private val NAV_MIN_BOTTOM = 12.dp
private val NAV_SIDE = 16.dp

/** Keeps it a pill in landscape and on tablets. */
private val NAV_MAX_WIDTH = 480.dp

/**
 * The current tab's share of the width against 1 for each other tab, at the normal font size; it
 * grows with the font. Room for the icon and the longest label ("Nastavenia") on a 360 dp screen.
 */
private const val CURRENT_SHARE = 2.2f

/** The label follows the phone's font size up to here; larger would leave the other tabs too narrow. */
private const val MAX_LABEL_SCALE = 1.3f

/** How far the navigation's lower edge is from the screen's, above a system bar of [systemBottom]. */
internal fun navBottom(systemBottom: Dp): Dp = (systemBottom + NAV_GAP).coerceAtLeast(NAV_MIN_BOTTOM)

/** Settles in about a third of a second, without bouncing past the tab. */
private val NAV_MOTION = spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow, visibilityThreshold = 0.001f)

/**
 * A pill with the top-level screens, as wide as the screen allows whichever is current. The
 * current one shows icon and label on a highlight, the others an icon.
 *
 * Changing tabs is one motion: the highlight glides over while the old tab narrows and the new one
 * widens. The animated values are read only while laying out and drawing, so no frame of it
 * recomposes anything.
 */
@Composable
internal fun FloatingNav(current: Tab, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val share = CURRENT_SHARE * density.fontScale.coerceIn(1f, MAX_LABEL_SCALE)
    val highlight = MaterialTheme.colorScheme.primary
    val animated = Tab.entries.map { tab -> animateFloatAsState(if (tab == current) 1f else 0f, NAV_MOTION, label = "tab open") }
    // How far each tab is open, 0 to 1. Divided by their sum: tapping another tab midway restarts
    // only some of the springs, a frame behind the rest, and the pill must keep its width then too.
    val open = { i: Int -> animated[i].value / animated.sumOf { it.value.toDouble() }.toFloat() }
    // Where the highlight is, counted in tabs: 0 on the first, 1.5 halfway from the second to the third.
    val position = { Tab.entries.indices.fold(0f) { sum, i -> sum + i * open(i) } }
    Surface(
        modifier = modifier.padding(horizontal = NAV_SIDE).widthIn(max = NAV_MAX_WIDTH).fillMaxWidth(),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        shadowElevation = 6.dp,
    ) {
        CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(MAX_LABEL_SCALE))) {
            Layout(
                content = {
                    Box(Modifier.background(highlight, CircleShape))
                    Tab.entries.forEachIndexed { i, tab ->
                        NavItem(
                            tab,
                            selected = tab == current,
                            onClick = { onSelect(tab) },
                            open = { open(i).coerceIn(0f, 1f) },
                            covered = { (1f - abs(position() - i)).coerceIn(0f, 1f) },
                        )
                    }
                },
                modifier = Modifier.height(NAV_HEIGHT).padding(8.dp).selectableGroup(),
            ) { measurables, constraints ->
                val width = constraints.maxWidth
                val height = constraints.maxHeight
                val gap = 4.dp.toPx()
                val closed = (width - gap * (Tab.entries.size - 1)) / (Tab.entries.size - 1 + share)
                val full = closed * share
                // Each tab's edges are rounded, not its width, so the last one always ends at the pill's end.
                var x = 0f
                val edges = Tab.entries.indices.map { i ->
                    val start = x
                    val end = start + closed + (full - closed) * open(i)
                    x = end + gap
                    start.roundToInt() to end.roundToInt()
                }
                val back = measurables.first().measure(Constraints.fixed(full.roundToInt(), height))
                val items = measurables.drop(1).mapIndexed { i, item ->
                    item.measure(Constraints.fixed((edges[i].second - edges[i].first).coerceAtLeast(0), height))
                }
                layout(width, height) {
                    back.placeRelative((position() * (closed + gap)).roundToInt(), 0)
                    items.forEachIndexed { i, item -> item.placeRelative(edges[i].first, 0) }
                }
            }
        }
    }
}

/**
 * One tab. [open] is how far it has widened for its label, [covered] how much of it the highlight
 * covers; they differ for a tab the highlight only passes on its way.
 */
@Composable
private fun NavItem(tab: Tab, selected: Boolean, onClick: () -> Unit, open: () -> Float, covered: () -> Float) {
    val colors = MaterialTheme.colorScheme
    val resting = colors.onSurfaceVariant
    val onHighlight = colors.onPrimary
    Layout(
        content = {
            Icon(
                rememberVectorPainter(tab.icon),
                tint = { lerp(resting, onHighlight, covered()) },
                contentDescription = if (selected) null else tab.label,
            )
            // Always there, so nothing is added while moving; screen readers get it only on the current tab.
            Text(
                tab.label,
                Modifier
                    .graphicsLayer { alpha = open() }
                    .then(if (selected) Modifier else Modifier.clearAndSetSemantics {}),
                color = onHighlight,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
            )
        },
        modifier = Modifier
            .clip(CircleShape)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick),
    ) { (iconPart, labelPart), constraints ->
        val space = 8.dp.roundToPx()
        val icon = iconPart.measure(Constraints())
        // At its full size from the start; the clip above hides what doesn't fit yet.
        val label = labelPart.measure(Constraints())
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        layout(width, height) {
            // From the icon alone in the middle to icon and label together in the middle.
            val x = (width - icon.width - open() * (space + label.width)) / 2
            icon.placeRelative(x.roundToInt(), (height - icon.height) / 2)
            label.placeRelative(x.roundToInt() + icon.width + space, (height - label.height) / 2)
        }
    }
}

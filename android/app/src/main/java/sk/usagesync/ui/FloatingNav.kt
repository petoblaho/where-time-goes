package sk.usagesync.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp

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

/** The current tab's share of the width against 1 for each other tab: room for icon and label. */
private const val CURRENT_SHARE = 2f

/** How far the navigation's lower edge is from the screen's, above a system bar of [systemBottom]. */
internal fun navBottom(systemBottom: Dp): Dp = (systemBottom + NAV_GAP).coerceAtLeast(NAV_MIN_BOTTOM)

/**
 * A pill with the top-level screens, as wide as the screen allows whichever is current. The
 * current one shows icon and label, the others an icon.
 */
@Composable
internal fun FloatingNav(current: Tab, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.padding(horizontal = NAV_SIDE).widthIn(max = NAV_MAX_WIDTH).fillMaxWidth(),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        shadowElevation = 6.dp,
    ) {
        Row(
            Modifier.height(NAV_HEIGHT).padding(8.dp).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Tab.entries.forEach { tab ->
                val selected = tab == current
                val share by animateFloatAsState(if (selected) CURRENT_SHARE else 1f, label = "tab width")
                NavItem(tab, selected, onClick = { onSelect(tab) }, Modifier.weight(share).fillMaxHeight())
            }
        }
    }
}

@Composable
private fun NavItem(tab: Tab, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val content = if (selected) colors.onPrimary else colors.onSurfaceVariant
    Row(
        modifier
            .clip(CircleShape)
            .background(if (selected) colors.primary else Color.Transparent)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(tab.icon, contentDescription = if (selected) null else tab.label, tint = content)
        if (selected) {
            Spacer(Modifier.width(8.dp))
            // Clipped, not "Sett…", while the tab is still growing.
            Text(tab.label, color = content, style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip)
        }
    }
}

package sk.usagesync.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * The app's one way to pick one of a few: buttons side by side, the chosen one a filled pill.
 * With [fill] they share the width given by [modifier]; without it each is as wide as its label.
 */
@Composable
fun <T> ChoicePills(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    fill: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    Row(modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEachIndexed { i, (value, label) ->
            val chosen = value == selected
            val start = if (chosen || i == 0) 24.dp else 8.dp
            val end = if (chosen || i == options.lastIndex) 24.dp else 8.dp
            Box(
                (if (fill) Modifier.weight(1f) else Modifier)
                    .clip(RoundedCornerShape(topStart = start, bottomStart = start, topEnd = end, bottomEnd = end))
                    .background(if (chosen) colors.primary else colors.surfaceContainer)
                    .selectable(selected = chosen, role = Role.RadioButton, onClick = { onSelect(value) })
                    .heightIn(min = 48.dp)
                    .padding(horizontal = if (fill) 4.dp else 20.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    // Sharing the width, a long label wraps and the pill grows; on its own it stays one line.
                    maxLines = if (fill) Int.MAX_VALUE else 1,
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (chosen) colors.onPrimary else colors.onSurface,
                )
            }
        }
    }
}

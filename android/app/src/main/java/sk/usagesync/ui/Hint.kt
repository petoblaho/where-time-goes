package sk.usagesync.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import sk.usagesync.R

/**
 * A title with a small info icon. Tapping either shows [hint], one or two plain sentences on what
 * the number or section means, right below; tapping again hides it. Nothing opens on its own and
 * there is nothing to dismiss, so the screen stays as calm as without it.
 */
@Composable
internal fun HintTitle(
    title: String,
    hint: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.titleMedium,
    color: Color = LocalContentColor.current,
    spokenTitle: String? = null,
    maxLines: Int = 1,
) {
    var open by rememberSaveable(hint) { mutableStateOf(false) }
    Column(modifier) {
        HintLabel(title, open, onToggle = { open = !open }, style = style, color = color, spokenTitle = spokenTitle, maxLines = maxLines)
        HintText(open, hint, color = color)
    }
}

/** The tappable title and icon of a [HintTitle], for layouts that put the text elsewhere. */
@Composable
internal fun HintLabel(
    title: String,
    open: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.titleMedium,
    color: Color = LocalContentColor.current,
    spokenTitle: String? = null,
    maxLines: Int = 1,
) {
    val shown = stringResource(R.string.hint_shown)
    val hidden = stringResource(R.string.hint_hidden)
    Row(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(
                role = Role.Button,
                onClickLabel = stringResource(if (open) R.string.hint_hide else R.string.hint_show),
                onClick = onToggle,
            )
            .semantics(mergeDescendants = true) { stateDescription = if (open) shown else hidden }
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            Modifier
                .weight(1f, fill = false)
                .semantics { if (spokenTitle != null) contentDescription = spokenTitle },
            style = style,
            color = color,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
        )
        // Said by the click label; the icon itself is only a visual cue.
        Icon(AppIcons.Info, contentDescription = null, Modifier.size(18.dp), tint = color.copy(alpha = if (open) 1f else 0.7f))
    }
}

/** The explanation of a [HintLabel], shown while [open]. */
@Composable
internal fun HintText(open: Boolean, hint: String, modifier: Modifier = Modifier, color: Color = LocalContentColor.current) {
    AnimatedVisibility(open, modifier) {
        Text(
            hint,
            Modifier.padding(top = 4.dp, bottom = 4.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = color,
        )
    }
}

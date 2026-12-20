package sk.usagesync.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** A section heading over a group of rows. */
@Composable
internal fun GroupTitle(text: String) = Text(
    text,
    Modifier.padding(start = 4.dp, end = 4.dp, top = 12.dp, bottom = 4.dp).semantics { heading() },
    style = MaterialTheme.typography.titleSmall,
    color = MaterialTheme.colorScheme.primary,
)

private const val LARGE_FONT = 1.3f

/** Round outside, 8 dp between the rows of a group. */
internal fun groupShape(index: Int, count: Int): Shape {
    val top = if (index == 0) 28.dp else 8.dp
    val bottom = if (index == count - 1) 28.dp else 8.dp
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

/**
 * One row of a settings group. [control] makes the whole row a control (click, choice or
 * switch); it is applied inside the row's shape, so the touch ripple follows it. [value] is a
 * text at the end of the row; with a large font it moves under the title, which would
 * otherwise get only a few letters per line.
 */
@Composable
internal fun GroupRow(
    title: String,
    shape: Shape,
    modifier: Modifier = Modifier,
    detail: String? = null,
    icon: ImageVector? = null,
    highlighted: Boolean = false,
    control: Modifier = Modifier,
    value: (@Composable () -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: @Composable () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val valueBelow = LocalDensity.current.fontScale >= LARGE_FONT
    val content = if (highlighted) colors.onPrimaryContainer else colors.onSurface
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (highlighted) colors.primaryContainer else colors.surfaceContainer)
            .then(control)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = content)
        leading?.invoke()
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = content)
            if (valueBelow) value?.invoke()
            if (detail != null) {
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (highlighted) colors.onPrimaryContainer else colors.onSurfaceVariant,
                )
            }
        }
        if (!valueBelow) value?.invoke()
        trailing()
    }
}

/** A short value at the end of a row. */
@Composable
internal fun RowValue(text: String, good: Boolean = false) {
    val color = if (good) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (good) Icon(AppIcons.Check, contentDescription = null, Modifier.size(18.dp), tint = color)
        Text(text, style = MaterialTheme.typography.labelLarge, color = color)
    }
}

package sk.usagesync.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import sk.usagesync.R

/** The app's name as it is written in the app and under the launcher icon. */
internal const val APP_NAME = "Where Time Goes"

/**
 * The launcher icon in small, as a circle: the same foreground drawable on the same blue, so it
 * matches the home screen in both themes. The adaptive icon canvas is 108 units and a launcher
 * shows the middle 72, so the foreground is drawn 1.5 times the circle and cut to it.
 */
@Composable
internal fun AppLogo(size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size).clip(CircleShape).background(LOGO_BACKGROUND),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painterResource(R.drawable.ic_launcher_foreground),
            contentDescription = null,
            modifier = Modifier.requiredSize(size * 1.5f),
        )
    }
}

/** Small logo and name above a tab's title, so it is clear which app this is. */
@Composable
internal fun BrandMark(modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AppLogo(22.dp)
        Text(
            APP_NAME,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

/** ic_launcher_background. */
private val LOGO_BACKGROUND = Color(0xFF2F4FB8)

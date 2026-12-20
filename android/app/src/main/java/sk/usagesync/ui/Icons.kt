package sk.usagesync.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** The design's line icons, so the app doesn't need the large material-icons-extended library. */
internal object AppIcons {
    val Today by lazy { icon("Today", "M3,12a9,9 0 1,0 18,0a9,9 0 1,0 -18,0M12,7v5l3,2") }
    val Trends by lazy { icon("Trends", "M5,20v-7M12,20V5M19,20v-10") }
    val Settings by lazy {
        icon("Settings", "M4,7h10M18,7h2M4,17h2M10,17h10M14,7a2,2 0 1,0 4,0a2,2 0 1,0 -4,0M6,17a2,2 0 1,0 4,0a2,2 0 1,0 -4,0")
    }
    val Previous by lazy { icon("Previous", "M15,6l-6,6 6,6", mirrored = true) }
    val Next by lazy { icon("Next", "M9,6l6,6 -6,6", mirrored = true) }
    val Refresh by lazy { icon("Refresh", "M20,12a8,8 0 1,1 -2.3,-5.7L20,8.5M20,4v4.5h-4.5") }
    val Phone by lazy {
        icon("Phone", "M9.5,3h5a2.5,2.5 0 0,1 2.5,2.5v13a2.5,2.5 0 0,1 -2.5,2.5h-5a2.5,2.5 0 0,1 -2.5,-2.5v-13a2.5,2.5 0 0,1 2.5,-2.5M11,18h2")
    }
    val Relay by lazy { icon("Relay", "M4,9h14l-3,-3M20,15H6l3,3") }
    val Cloud by lazy { icon("Cloud", "M7,18a4,4 0 0,1 -0.5,-7.97A5.5,5.5 0 0,1 17.2,9.1A4.5,4.5 0 0,1 17,18z") }
    val Eye by lazy {
        icon("Eye", "M2,12s3.6,-6.5 10,-6.5S22,12 22,12s-3.6,6.5 -10,6.5S2,12 2,12zM9.5,12a2.5,2.5 0 1,0 5,0a2.5,2.5 0 1,0 -5,0")
    }
    val Battery by lazy { icon("Battery", "M5,7h11a2,2 0 0,1 2,2v6a2,2 0 0,1 -2,2H5a2,2 0 0,1 -2,-2v-6a2,2 0 0,1 2,-2M21,10.5v3M7,10.5v3") }
    val Code by lazy { icon("Code", "M8,8l-4,4 4,4M16,8l4,4 -4,4") }
    val Check by lazy { icon("Check", "M5,12.5l4.5,4.5L19,7.5") }
    val Back by lazy { icon("Back", "M19,12H5M11,6l-6,6 6,6", mirrored = true) }

    private fun icon(name: String, path: String, mirrored: Boolean = false): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f, autoMirror = mirrored)
            .addPath(
                PathParser().parsePathString(path).toNodes(),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
            .build()
}

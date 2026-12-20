package sk.usagesync.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import sk.usagesync.core.data.AppCategory
import sk.usagesync.core.data.Category

/** The design's line icons, so the app doesn't need the large material-icons-extended library. */
internal object AppIcons {
    val Today by lazy { icon("Today", "M3,12a9,9 0 1,0 18,0a9,9 0 1,0 -18,0M12,7v5l3,2") }
    val Trends by lazy { icon("Trends", "M5,20v-7M12,20V5M19,20v-10") }
    val Insights by lazy {
        icon("Insights", "M9,18h6M10,21h4M12,3a6,6 0 0,0 -3.5,10.9c0.6,0.5 1,1.2 1,2.1h5c0,-0.9 0.4,-1.6 1,-2.1A6,6 0 0,0 12,3")
    }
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
    val Info by lazy { icon("Info", "M3,12a9,9 0 1,0 18,0a9,9 0 1,0 -18,0M12,11v5M12,8h0.01") }
    val Expand by lazy { icon("Expand", "M6,9l6,6 6,-6") }

    val Add by lazy { icon("Add", "M12,5v14M5,12h14") }
    val Edit by lazy { icon("Edit", "M4,20h4L19,9l-4,-4L4,16zM13.5,6.5l4,4") }
    val Delete by lazy { icon("Delete", "M5,7h14M10,7V5h4v2M7,7l1,12h8l1,-12M10,11v5M14,11v5") }
    val Tag by lazy { icon("Tag", "M4,4h7l9,9 -7,7 -9,-9zM8,8h0.01") }

    // Insights: one per number, so each is found by its picture.
    val Bolt by lazy { icon("Bolt", "M13,2L4.5,13.5H12L11,22l8.5,-11.5H12z") }
    val Hourglass by lazy { icon("Hourglass", "M6,3h12M6,21h12M7,3c0,5 5,6 5,9s-5,4 -5,9M17,3c0,5 -5,6 -5,9s5,4 5,9") }
    val Sunrise by lazy { icon("Sunrise", "M4,18h16M7,18a5,5 0 0,1 10,0M12,5v3M4.5,10.5l2,2M19.5,10.5l-2,2") }
    val Moon by lazy { icon("Moon", "M20,14.5A8,8 0 0,1 9.5,4A8,8 0 1,0 20,14.5z") }
    val MoonStar by lazy { icon("MoonStar", "M18,14.5A7,7 0 0,1 8.5,5A7,7 0 1,0 18,14.5zM17,3v4M15,5h4") }
    val Less by lazy { icon("Less", "M12,5v14M6,13l6,6 6,-6") }
    val More by lazy { icon("More", "M12,19V5M6,11l6,-6 6,6") }
    val Same by lazy { icon("Same", "M6,9h12M6,15h12") }
    val BellOff by lazy { icon("BellOff", "M6,16V11a6,6 0 0,1 9,-5.2M18,11v5l1.5,2H9M10,21h4M4,4l16,16") }
    val Home by lazy { icon("Home", "M4,11.5L12,4l8,7.5V20h-5v-5H9v5H4z") }
    val Grey by lazy { icon("Grey", "M3,12a9,9 0 1,0 18,0a9,9 0 1,0 -18,0M12,3v18M12,8h7.5M12,12h9M12,16h7.5") }

    /** One line icon per built-in category, in the same style as the others; a tag for the user's own. */
    fun category(category: Category): ImageVector = category.builtIn?.let { categoryIcons.getValue(it) } ?: Tag

    private val categoryIcons by lazy {
        mapOf(
            AppCategory.SOCIAL to icon("Social", "M9,11a3,3 0 1,0 0,-6a3,3 0 1,0 0,6M3,19a6,6 0 0,1 12,0M16,5.5a2.75,2.75 0 0,1 0,5.5M17.5,14a5,5 0 0,1 3.5,5"),
            AppCategory.COMMUNICATION to icon("Communication", "M5,5h14a1,1 0 0,1 1,1v9a1,1 0 0,1 -1,1H10l-5,4V6a1,1 0 0,1 1,-1"),
            AppCategory.VIDEO to icon("Video", "M5,6h14a1,1 0 0,1 1,1v10a1,1 0 0,1 -1,1H5a1,1 0 0,1 -1,-1V7a1,1 0 0,1 1,-1M10,9.5v5l4,-2.5z"),
            AppCategory.MUSIC_AUDIO to icon("Music", "M9,17V6l10,-2v11M9,17a2.5,2.5 0 1,1 -5,0a2.5,2.5 0 1,1 5,0M19,15a2.5,2.5 0 1,1 -5,0a2.5,2.5 0 1,1 5,0"),
            AppCategory.GAMES to icon("Games", "M7,8h10a4,4 0 0,1 0,8c-1.5,0 -2.4,-0.8 -3,-2h-4c-0.6,1.2 -1.5,2 -3,2a4,4 0 0,1 0,-8M7,10.5v3M5.5,12h3M16,11h0.01M18,13h0.01"),
            AppCategory.PHOTOS to icon("Photos", "M5,5h14a1,1 0 0,1 1,1v12a1,1 0 0,1 -1,1H5a1,1 0 0,1 -1,-1V6a1,1 0 0,1 1,-1M4,16l5,-5 4,4 2,-2 5,5M15,9h0.01"),
            AppCategory.NEWS to icon("News", "M5,5h11v13a1,1 0 0,1 -1,1H6a1,1 0 0,1 -1,-1zM16,9h3v9a1,1 0 0,1 -1,1h-3M8,9h5M8,12h5M8,15h3"),
            AppCategory.MAPS to icon("Maps", "M12,21s-6,-5.5 -6,-11a6,6 0 0,1 12,0c0,5.5 -6,11 -6,11zM12,10h0.01"),
            AppCategory.PRODUCTIVITY to icon("Productivity", "M4,8h16v11H4zM9,8V5h6v3M4,13h16"),
            AppCategory.BROWSING to icon("Browsing", "M3,12a9,9 0 1,0 18,0a9,9 0 1,0 -18,0M3,12h18M12,3c3,3 3,15 0,18M12,3c-3,3 -3,15 0,18"),
            AppCategory.OTHER to icon("Other", "M6,6h4v4H6zM14,6h4v4h-4zM6,14h4v4H6zM14,14h4v4h-4z"),
        )
    }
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

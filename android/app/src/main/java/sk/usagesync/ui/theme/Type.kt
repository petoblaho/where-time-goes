package sk.usagesync.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import sk.usagesync.R

/** One variable font file, used at the weights of the design. Licence: assets/fonts. */
@OptIn(ExperimentalTextApi::class)
private val GoogleSansFlex = FontFamily(
    listOf(400, 500, 600, 700, 800).map { weight ->
        Font(
            R.font.google_sans_flex,
            weight = FontWeight(weight),
            variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
        )
    },
)

private fun TextStyle.flex(weight: Int) = copy(fontFamily = GoogleSansFlex, fontWeight = FontWeight(weight))

/** Material's sizes with the design's weights: heavy for numbers and titles, normal for text. */
internal val AppTypography = Typography().run {
    copy(
        displayLarge = displayLarge.flex(800).copy(fontSize = 68.sp, lineHeight = 68.sp, letterSpacing = (-0.03).em),
        displayMedium = displayMedium.flex(800).copy(fontSize = 52.sp, lineHeight = 56.sp, letterSpacing = (-0.03).em),
        displaySmall = displaySmall.flex(800).copy(fontSize = 34.sp, lineHeight = 42.sp, letterSpacing = (-0.03).em),
        headlineLarge = headlineLarge.flex(800).copy(fontSize = 30.sp, lineHeight = 36.sp, letterSpacing = (-0.016).em),
        headlineMedium = headlineMedium.flex(800).copy(letterSpacing = (-0.016).em),
        headlineSmall = headlineSmall.flex(700),
        titleLarge = titleLarge.flex(700),
        titleMedium = titleMedium.flex(700),
        titleSmall = titleSmall.flex(700),
        bodyLarge = bodyLarge.flex(500),
        bodyMedium = bodyMedium.flex(400),
        bodySmall = bodySmall.flex(400),
        labelLarge = labelLarge.flex(700),
        labelMedium = labelMedium.flex(600),
        labelSmall = labelSmall.flex(600),
    )
}

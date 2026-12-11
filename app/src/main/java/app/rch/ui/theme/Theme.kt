package app.rch.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import app.rch.R
import app.rch.domain.Sport

/** Sport colors (SPEC §12): bright on dark backgrounds, darker shades for text on light ones. */
object SportColors {
    val Run = Color(0xFF3BE08A)
    val Ride = Color(0xFF3BA7FF)
    val Hike = Color(0xFFFFB020)
    val RunOnLight = Color(0xFF0B7A45)
    val RideOnLight = Color(0xFF1765B5)
    val HikeOnLight = Color(0xFF9A5F00)
}

private val LocalDark = staticCompositionLocalOf { true }

/** The sport's color for the current theme. */
val Sport.color: Color
    @Composable @ReadOnlyComposable
    get() = if (LocalDark.current) {
        when (this) {
            Sport.RUN -> SportColors.Run
            Sport.RIDE -> SportColors.Ride
            Sport.HIKE -> SportColors.Hike
        }
    } else {
        when (this) {
            Sport.RUN -> SportColors.RunOnLight
            Sport.RIDE -> SportColors.RideOnLight
            Sport.HIKE -> SportColors.HikeOnLight
        }
    }

/**
 * Big numbers and titles: Oswald (SPEC §4.1), one variable font file with Latin and Cyrillic.
 * License: assets/licenses/OFL-Oswald.txt.
 */
val NumberFont = FontFamily(
    listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map { weight ->
        Font(R.font.oswald, weight, variationSettings = FontVariation.Settings(weight, FontStyle.Normal))
    },
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFF2F4F7),
    onPrimary = Color(0xFF0B0D10),
    secondary = SportColors.Run,
    onSecondary = Color(0xFF0B0D10),
    background = Color(0xFF0B0D10),
    onBackground = Color(0xFFF2F4F7),
    surface = Color(0xFF0B0D10),
    onSurface = Color(0xFFF2F4F7),
    surfaceVariant = Color(0xFF1C2128),
    onSurfaceVariant = Color(0xFF9AA3B2),
    surfaceContainerLowest = Color(0xFF0B0D10),
    surfaceContainerLow = Color(0xFF0F1115),
    surfaceContainer = Color(0xFF15181D),
    surfaceContainerHigh = Color(0xFF1C2128),
    surfaceContainerHighest = Color(0xFF232830),
    outline = Color(0xFF2A3039),
    outlineVariant = Color(0xFF232830),
    error = Color(0xFFFF6B6B),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF0B0D10),
    onPrimary = Color(0xFFFFFFFF),
    secondary = SportColors.RunOnLight,
    onSecondary = Color(0xFFFFFFFF),
    background = Color(0xFFF5F6F8),
    onBackground = Color(0xFF0B0D10),
    surface = Color(0xFFF5F6F8),
    onSurface = Color(0xFF0B0D10),
    surfaceVariant = Color(0xFFE6E9EE),
    onSurfaceVariant = Color(0xFF545D6B),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFAFBFC),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFEDEFF3),
    surfaceContainerHighest = Color(0xFFE3E6EB),
    outline = Color(0xFFD3D8DF),
    outlineVariant = Color(0xFFE3E6EB),
)

private val Base = Typography()

private val RchTypography = Base.copy(
    displayLarge = Base.displayLarge.copy(fontFamily = NumberFont, fontWeight = FontWeight.SemiBold),
    displayMedium = Base.displayMedium.copy(fontFamily = NumberFont, fontWeight = FontWeight.SemiBold),
    displaySmall = Base.displaySmall.copy(fontFamily = NumberFont, fontWeight = FontWeight.SemiBold),
    headlineLarge = Base.headlineLarge.copy(fontFamily = NumberFont, fontWeight = FontWeight.SemiBold),
    headlineMedium = Base.headlineMedium.copy(fontFamily = NumberFont, fontWeight = FontWeight.SemiBold),
    headlineSmall = Base.headlineSmall.copy(fontFamily = NumberFont, fontWeight = FontWeight.Medium),
)

@Composable
fun RchTheme(dark: Boolean, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalDark provides dark) {
        MaterialTheme(
            colorScheme = if (dark) DarkColors else LightColors,
            typography = RchTypography,
            content = content,
        )
    }
}

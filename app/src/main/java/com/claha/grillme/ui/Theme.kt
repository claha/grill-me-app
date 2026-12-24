@file:OptIn(ExperimentalTextApi::class)

package com.claha.grillme.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.claha.grillme.R

/** Brand palette in light and dark. Wallpaper-based dynamic colour is deliberately not used. */
@Composable
fun GrillMeTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = GrillMeTypography,
        shapes = GrillMeShapes,
        content = content,
    )
}

// page, card and ink are the brand colours from docs/brand/README.md.
// muted and line are quieter mixes of them for secondary text and outlines.
private val LightColors = lightColorScheme().withPalette(
    page = Color(0xFFF3F5FD),
    card = Color(0xFFDCE3F9),
    ink = Color(0xFF1B2A52),
    muted = Color(0xFF4A5780),
    line = Color(0xFFB4BEDD),
)

private val DarkColors = darkColorScheme().withPalette(
    page = Color(0xFF1E2233),
    card = Color(0xFF2C3148),
    ink = Color(0xFFC7D2FB),
    muted = Color(0xFFA3ADD3),
    line = Color(0xFF4A5170),
)

/** Sets every non-error role, so Material's default purple never shows through. */
private fun ColorScheme.withPalette(page: Color, card: Color, ink: Color, muted: Color, line: Color) =
    copy(
        primary = ink,
        onPrimary = page,
        primaryContainer = card,
        onPrimaryContainer = ink,
        inversePrimary = card,
        secondary = muted,
        onSecondary = page,
        secondaryContainer = card,
        onSecondaryContainer = ink,
        tertiary = ink,
        onTertiary = page,
        tertiaryContainer = card,
        onTertiaryContainer = ink,
        background = page,
        onBackground = ink,
        surface = page,
        onSurface = ink,
        surfaceVariant = card,
        onSurfaceVariant = muted,
        surfaceTint = ink,
        inverseSurface = ink,
        inverseOnSurface = page,
        outline = muted,
        outlineVariant = line,
        surfaceBright = page,
        surfaceDim = card,
        surfaceContainerLowest = page,
        surfaceContainerLow = card,
        surfaceContainer = card,
        surfaceContainerHigh = card,
        surfaceContainerHighest = card,
    )

private val InstrumentSerif = FontFamily(
    Font(R.font.instrument_serif_regular, FontWeight.Normal, FontStyle.Normal),
    Font(R.font.instrument_serif_italic, FontWeight.Normal, FontStyle.Italic),
)

// One variable font file. Android 7 ignores the weight axis and draws its default weight.
private val SpaceGrotesk = FontFamily(
    Font(
        R.font.space_grotesk,
        FontWeight.Normal,
        variationSettings = FontVariation.Settings(FontVariation.weight(400)),
    ),
    Font(
        R.font.space_grotesk,
        FontWeight.SemiBold,
        variationSettings = FontVariation.Settings(FontVariation.weight(600)),
    ),
)

private val GrillMeTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = InstrumentSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 38.sp,
        lineHeight = 42.sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = InstrumentSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 28.sp,
        lineHeight = 34.sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = InstrumentSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 28.sp,
        lineHeight = 34.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = SpaceGrotesk,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = SpaceGrotesk,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = SpaceGrotesk,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 26.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = SpaceGrotesk,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 22.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = SpaceGrotesk,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = SpaceGrotesk,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = SpaceGrotesk,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
)

private val GrillMeShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

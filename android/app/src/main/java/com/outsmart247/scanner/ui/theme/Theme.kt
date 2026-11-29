@file:OptIn(ExperimentalTextApi::class)

package com.outsmart247.scanner.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.outsmart247.scanner.R

/** Sales and main actions. */
val Red = Color(0xFFD4162C)
val RedDeep = Color(0xFFA80F20)
/** GCash, money back, success. */
val Green = Color(0xFF0A7A45)
val GreenDeep = Color(0xFF075C33)
val GreenBright = Color(0xFF3DDC84)
/** Scanning, printing, selection. */
val Yellow = Color(0xFFFFC820)
val YellowSoft = Color(0xFFFFEFB8)
val Ink = Color(0xFF17191C)
val Charcoal = Color(0xFF202327)
val CharcoalSoft = Color(0xFF373B41)
val Mist = Color(0xFFF1F2F4)
val Slate = Color(0xFF555C64)

private val Colors = lightColorScheme(
    primary = Red, onPrimary = Color.White, primaryContainer = YellowSoft, onPrimaryContainer = Ink,
    secondary = Ink, onSecondary = Color.White, secondaryContainer = Mist, onSecondaryContainer = Ink,
    tertiary = Green, onTertiary = Color.White, tertiaryContainer = YellowSoft, onTertiaryContainer = Ink,
    background = Color.White, onBackground = Ink, surface = Color.White, onSurface = Ink,
    surfaceVariant = Mist, onSurfaceVariant = Slate,
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White, surfaceContainer = Color.White,
    surfaceContainerHigh = Color.White, surfaceContainerHighest = Mist, surfaceTint = Color.White,
    outline = Color(0xFF7B828A), outlineVariant = Color(0xFFE3E5E8),
    error = RedDeep, onError = Color.White, errorContainer = Color(0xFFFFE1E1), onErrorContainer = RedDeep,
    inverseSurface = Ink, inverseOnSurface = Color.White, inversePrimary = Yellow,
)

private fun face(w: FontWeight) =
    Font(R.font.archivo, w, variationSettings = FontVariation.Settings(FontVariation.weight(w.weight), FontVariation.width(100f)))

private val Archivo = FontFamily(
    face(FontWeight.Normal), face(FontWeight.Medium), face(FontWeight.SemiBold), face(FontWeight.Bold), face(FontWeight.ExtraBold),
)

private fun style(size: Int, line: Int, weight: FontWeight, spacing: Double = 0.0) =
    TextStyle(fontFamily = Archivo, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = spacing.sp)

private val Type = Typography(
    displayLarge = style(104, 106, FontWeight.ExtraBold, -4.0),
    displayMedium = style(60, 66, FontWeight.ExtraBold, -2.0),
    displaySmall = style(38, 42, FontWeight.ExtraBold, -1.0),
    headlineLarge = style(34, 38, FontWeight.Bold, -0.8),
    headlineMedium = style(28, 33, FontWeight.Bold, -0.5),
    headlineSmall = style(26, 31, FontWeight.Bold, -0.4),
    titleLarge = style(22, 27, FontWeight.Bold),
    titleMedium = style(20, 25, FontWeight.SemiBold),
    titleSmall = style(18, 23, FontWeight.SemiBold),
    bodyLarge = style(18, 26, FontWeight.Normal),
    bodyMedium = style(16, 23, FontWeight.Normal),
    bodySmall = style(16, 22, FontWeight.Normal),
    labelLarge = style(17, 22, FontWeight.SemiBold),
    labelMedium = style(16, 20, FontWeight.SemiBold),
    labelSmall = style(14, 18, FontWeight.Medium),
)

private val Corners = Shapes(
    extraSmall = RoundedCornerShape(12.dp),
    small = RoundedCornerShape(16.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/** One look in light and dark system modes: the colors carry meaning, so they don't change. */
@Composable
fun ScannerTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors, typography = Type, shapes = Corners, content = content)
}

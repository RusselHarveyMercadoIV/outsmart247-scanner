@file:OptIn(ExperimentalTextApi::class)

package com.outsmart247.scanner.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.outsmart247.scanner.R

/** Shelf-tag yellow; used only for prices, so the price is always the loudest thing on screen. */
val TagYellow = Color(0xFFFFD83D)
val TagInk = Color(0xFF2A1245)
private val Grape = Color(0xFF7E22CE)
private val Lilac = Color(0xFFF4F0FA)

private val Light = lightColorScheme(
    primary = Grape, onPrimary = Color.White,
    primaryContainer = Color(0xFFEBDDFB), onPrimaryContainer = TagInk,
    secondary = TagInk, onSecondary = Color.White,
    secondaryContainer = Color(0xFFEBDDFB), onSecondaryContainer = TagInk,
    tertiary = Grape, onTertiary = Color.White,
    tertiaryContainer = Color(0xFFEBDDFB), onTertiaryContainer = TagInk,
    background = Lilac, onBackground = TagInk,
    surface = Lilac, onSurface = TagInk,
    surfaceVariant = Color(0xFFE6DEF0), onSurfaceVariant = Color(0xFF65557A),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White, surfaceContainer = Color.White,
    surfaceContainerHigh = Color.White, surfaceContainerHighest = Color.White,
    outline = Color(0xFF8D7CA3), outlineVariant = Color(0xFFDDD2EA),
    error = Color(0xFFB3261E), errorContainer = Color(0xFFFFE1DD), onErrorContainer = Color(0xFF5C110B),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFC9A0F5), onPrimary = TagInk,
    primaryContainer = Color(0xFF4C2475), onPrimaryContainer = Color(0xFFF0E4FC),
    secondary = Color(0xFFD9C6EE), onSecondary = TagInk,
    secondaryContainer = Color(0xFF4C2475), onSecondaryContainer = Color(0xFFF0E4FC),
    tertiary = Color(0xFFC9A0F5), onTertiary = TagInk,
    tertiaryContainer = Color(0xFF4C2475), onTertiaryContainer = Color(0xFFF0E4FC),
    background = Color(0xFF1B0E2B), onBackground = Color(0xFFF0E8F8),
    surface = Color(0xFF1B0E2B), onSurface = Color(0xFFF0E8F8),
    surfaceVariant = Color(0xFF3B2A52), onSurfaceVariant = Color(0xFFC3B2D6),
    surfaceContainerLowest = Color(0xFF28183C), surfaceContainerLow = Color(0xFF28183C), surfaceContainer = Color(0xFF28183C),
    surfaceContainerHigh = Color(0xFF2F1D46), surfaceContainerHighest = Color(0xFF2F1D46),
    outline = Color(0xFF8D7CA3), outlineVariant = Color(0xFF46345E),
)

private fun face(w: FontWeight) =
    Font(R.font.familjen_grotesk, w, variationSettings = FontVariation.Settings(FontVariation.weight(w.weight)))

private val Familjen = FontFamily(face(FontWeight.Normal), face(FontWeight.Medium), face(FontWeight.SemiBold), face(FontWeight.Bold))

private fun style(size: Int, line: Int, weight: FontWeight) =
    TextStyle(fontFamily = Familjen, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight)

private val Type = Typography(
    displayLarge = style(56, 60, FontWeight.Bold),
    displayMedium = style(44, 48, FontWeight.Bold),
    displaySmall = style(36, 40, FontWeight.Bold),
    headlineLarge = style(32, 36, FontWeight.Bold),
    headlineMedium = style(28, 32, FontWeight.Bold),
    headlineSmall = style(24, 28, FontWeight.Bold),
    titleLarge = style(22, 26, FontWeight.Bold),
    titleMedium = style(18, 23, FontWeight.SemiBold),
    titleSmall = style(16, 21, FontWeight.SemiBold),
    bodyLarge = style(17, 24, FontWeight.Normal),
    bodyMedium = style(15, 21, FontWeight.Normal),
    bodySmall = style(14, 19, FontWeight.Normal),
    labelLarge = style(16, 20, FontWeight.SemiBold),
    labelMedium = style(14, 18, FontWeight.Medium),
    labelSmall = style(13, 17, FontWeight.Medium),
)

private val Corners = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun ScannerTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, typography = Type, shapes = Corners, content = content)
}

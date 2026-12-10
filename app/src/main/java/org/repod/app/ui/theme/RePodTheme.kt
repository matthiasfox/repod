package org.repod.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import org.repod.app.R
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val Ink = Color(0xFF17130F)
val Panel = Color(0xFF241E19)
val Muted = Color(0xFFB3A797)
/** Accent: the amber backlight of an early-2000s LCD player display. */
val Accent = Color(0xFFF0B44C)
val Cream = Color(0xFFF5EEE2)
/** Secondary: a pale LCD blue for category labels and small highlights. */
val Highlight = Color(0xFF8FC3D3)

private val Colors = darkColorScheme(
    primary = Accent,
    onPrimary = Ink,
    secondary = Highlight,
    background = Ink,
    onBackground = Cream,
    surface = Panel,
    onSurface = Cream,
    surfaceVariant = Color(0xFF2F2721),
    onSurfaceVariant = Muted,
    outline = Color(0xFF4B4037),
)

private val Type = Typography(
    headlineLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 34.sp, lineHeight = 40.sp, letterSpacing = (-1).sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = (-0.5).sp),
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 17.sp, lineHeight = 23.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 25.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 21.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    labelSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 16.sp, letterSpacing = 0.6.sp),
)

/** Subtle retro accent (VT323, SIL Open Font License): wordmark, clock, play times and percentages only. */
val Pixel = FontFamily(Font(R.font.vt323))
val PixelClock = TextStyle(fontFamily = Pixel, fontSize = 30.sp, lineHeight = 30.sp)
val PixelLabel = TextStyle(fontFamily = Pixel, fontSize = 18.sp, lineHeight = 20.sp)
val PixelValue = TextStyle(fontFamily = Pixel, fontSize = 24.sp, lineHeight = 24.sp)

@Composable
fun RePodTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors, typography = Type, content = content)
}

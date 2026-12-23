package com.skydroid.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object SkyDroidColors {
    val Obsidian = Color(0xFF070A11)
    val Surface = Color(0xFF0E1422)
    val SurfaceElevated = Color(0xFF151E31)
    val Border = Color(0xFF24324D)
    val BorderBright = Color(0xFF334970)

    val Cyan = Color(0xFF38BDF8)
    val CyanSoft = Color(0x2838BDF8)
    val Indigo = Color(0xFF818CF8)
    val IndigoSoft = Color(0x28818CF8)
    val Emerald = Color(0xFF34D399)
    val EmeraldSoft = Color(0x2434D399)
    val Amber = Color(0xFFFBBF24)
    val AmberSoft = Color(0x26FBBF24)
    val Coral = Color(0xFFF43F5E)
    val CoralSoft = Color(0x28F43F5E)

    val TextPrimary = Color(0xFFF1F5F9)
    val TextSecondary = Color(0xFF94A3B8)
    val TextMuted = Color(0xFF64748B)
}

private val SkyDroidDarkScheme = darkColorScheme(
    primary = SkyDroidColors.Cyan,
    onPrimary = Color(0xFF031321),
    secondary = SkyDroidColors.Indigo,
    onSecondary = Color.White,
    tertiary = SkyDroidColors.Emerald,
    background = SkyDroidColors.Obsidian,
    onBackground = SkyDroidColors.TextPrimary,
    surface = SkyDroidColors.Surface,
    onSurface = SkyDroidColors.TextPrimary,
    surfaceVariant = SkyDroidColors.SurfaceElevated,
    onSurfaceVariant = SkyDroidColors.TextSecondary,
    error = SkyDroidColors.Coral,
    onError = Color.White,
    outline = SkyDroidColors.Border
)

private val SkyDroidTypography = Typography(
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.5).sp,
        color = SkyDroidColors.TextPrimary
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.2).sp,
        color = SkyDroidColors.TextPrimary
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        color = SkyDroidColors.TextPrimary
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = SkyDroidColors.TextSecondary
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.2.sp,
        color = SkyDroidColors.TextSecondary
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Normal,
        fontSize = 11.5.sp,
        lineHeight = 16.sp,
        color = SkyDroidColors.TextPrimary
    )
)

@Composable
fun SkyDroidTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SkyDroidDarkScheme,
        typography = SkyDroidTypography,
        content = content
    )
}

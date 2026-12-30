package com.smartwatering.v4.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * 风格 C · 博朗工业配色 Token
 */
object BraunColors {
    val BgWarmGray = Color(0xFFF4F3EF)
    val CardWhite = Color(0xFFFFFFFF)
    val CardSubtle = Color(0xFFFAF9F6)
    val Border = Color(0xFFE5E3DC)
    val BorderStrong = Color(0xFFD4D1C7)

    val PineGreen = Color(0xFF0F766E)
    val PineGreenDark = Color(0xFF115E59)
    val PineGreenSoft = Color(0xFFE6F4F2)

    val Mustard = Color(0xFFEAB308)
    val MustardDark = Color(0xFFA16207)
    val MustardSoft = Color(0xFFFEF9C3)

    val AlertRed = Color(0xFFDC2626)
    val AlertRedSoft = Color(0xFFFEE2E2)

    val Ink = Color(0xFF18181B)
    val Muted = Color(0xFF71717A)
    val DisabledBg = Color(0xFFECEAE4)
    val DisabledText = Color(0xFF9CA3AF)
}

/** 等宽数字样式工具 */
val TabularNumStyle: TextStyle = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontFeatureSettings = "tnum"
)

private val WaterS3ColorScheme = lightColorScheme(
    primary = BraunColors.PineGreen,
    onPrimary = Color.White,
    primaryContainer = BraunColors.PineGreenSoft,
    onPrimaryContainer = BraunColors.PineGreenDark,
    secondary = BraunColors.Mustard,
    onSecondary = BraunColors.Ink,
    secondaryContainer = BraunColors.MustardSoft,
    onSecondaryContainer = BraunColors.MustardDark,
    error = BraunColors.AlertRed,
    onError = Color.White,
    errorContainer = BraunColors.AlertRedSoft,
    onErrorContainer = BraunColors.AlertRed,
    background = BraunColors.BgWarmGray,
    onBackground = BraunColors.Ink,
    surface = BraunColors.CardWhite,
    onSurface = BraunColors.Ink,
    surfaceVariant = BraunColors.CardSubtle,
    onSurfaceVariant = BraunColors.Muted,
    outline = BraunColors.Border,
    inverseSurface = Color(0xFF18181B),
    inverseOnSurface = Color(0xFFFFFFFF),
    inversePrimary = Color(0xFF5EEAD4)
)

private val WaterS3Typography = Typography(
    headlineSmall = TextStyle(
        fontSize = 20.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.3).sp
    ),
    titleMedium = TextStyle(
        fontSize = 15.sp,
        fontWeight = FontWeight.SemiBold
    ),
    titleSmall = TextStyle(
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold
    ),
    bodyMedium = TextStyle(
        fontSize = 13.sp,
        fontWeight = FontWeight.Normal,
        lineHeight = 18.sp
    ),
    bodySmall = TextStyle(
        fontSize = 11.5.sp,
        fontWeight = FontWeight.Normal,
        lineHeight = 16.sp
    ),
    labelMedium = TextStyle(
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.2.sp
    ),
    labelSmall = TextStyle(
        fontSize = 10.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.2.sp
    )
)

@Composable
fun WaterS3Theme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = WaterS3ColorScheme,
        typography = WaterS3Typography,
        content = content
    )
}

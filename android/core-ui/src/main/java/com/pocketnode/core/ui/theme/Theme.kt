package com.pocketnode.core.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object PocketColors {
    val PrimaryBlue = Color(0xFF1D4ED8)
    val PrimaryBlueSoft = Color(0xFFEFF6FF)
    val InkBlack = Color(0xFF0F172A)
    val TextSecondary = Color(0xFF475569)
    val TextMuted = Color(0xFF64748B)
    val SurfaceWhite = Color(0xFFFFFFFF)
    val BackgroundGrey = Color(0xFFF8FAFC)
    val SurfaceMuted = Color(0xFFF1F5F9)
    val BorderGrey = Color(0xFFE2E8F0)
    val StatusSuccess = Color(0xFF15803D)
    val StatusSuccessBg = Color(0xFFDCFCE7)
    val StatusWarning = Color(0xFFB45309)
    val StatusWarningBg = Color(0xFFFEF3C7)
    val StatusDanger = Color(0xFFB91C1C)
    val StatusDangerBg = Color(0xFFFEE2E2)
}

private val PocketLightScheme = lightColorScheme(
    primary = PocketColors.PrimaryBlue,
    onPrimary = Color.White,
    primaryContainer = PocketColors.PrimaryBlueSoft,
    onPrimaryContainer = PocketColors.PrimaryBlue,
    secondary = PocketColors.InkBlack,
    onSecondary = Color.White,
    background = PocketColors.BackgroundGrey,
    onBackground = PocketColors.InkBlack,
    surface = PocketColors.SurfaceWhite,
    onSurface = PocketColors.InkBlack,
    surfaceVariant = PocketColors.SurfaceMuted,
    onSurfaceVariant = PocketColors.TextSecondary,
    outline = PocketColors.BorderGrey,
    error = PocketColors.StatusDanger,
    onError = Color.White,
)

private val PocketTypography = Typography(
    headlineSmall = TextStyle(
        fontSize = 20.sp,
        lineHeight = 26.sp,
        fontWeight = FontWeight.SemiBold,
        color = PocketColors.InkBlack,
        letterSpacing = (-0.2).sp,
    ),
    titleMedium = TextStyle(
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold,
        color = PocketColors.InkBlack,
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal,
        color = PocketColors.InkBlack,
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Normal,
        color = PocketColors.TextSecondary,
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
        color = PocketColors.TextSecondary,
    ),
)

@Composable
fun PocketNodeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = PocketLightScheme,
        typography = PocketTypography,
        content = content,
    )
}

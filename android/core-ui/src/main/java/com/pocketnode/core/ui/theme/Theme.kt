package com.pocketnode.core.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Shared PocketNode design system for both apps (Agent + Client).
 *
 * Direction: Microsoft Fluent 2 / OneDrive enterprise — minimal, calm,
 * neutral surfaces, crisp hairline borders, restrained 4-8dp geometry,
 * and Microsoft brand blue (#0078D4) reserved for primary actions and
 * active navigation states.
 */
object PocketColors {
    // Fluent 2 Enterprise Brand Blue
    val PrimaryBlue = Color(0xFF0078D4)
    val PrimaryBlueDark = Color(0xFF005A9E)
    val PrimaryBlueSoft = Color(0xFFEFF6FC)  // selected tint / subtle highlight
    // Accent icon color (Fluent Teal for secondary accents & downloads)
    val IconBlue = Color(0xFF0078D4)
    val IconBlueSoft = Color(0xFFEFF6FC)
    val IconBlueText = Color(0xFF106EBE)
    val Teal = Color(0xFF038387)
    val TealSoft = Color(0xFFE6F4F4)
    val InkBlack = Color(0xFF201F1E)         // Fluent Neutral Foreground 1
    val TextSecondary = Color(0xFF605E5C)    // Fluent Neutral Foreground 2
    val TextMuted = Color(0xFF8A8886)        // Fluent Neutral Foreground 3
    val SurfaceWhite = Color(0xFFFFFFFF)     // Fluent Neutral Background 1
    val BackgroundGrey = Color(0xFFF5F5F5)   // Fluent Neutral Background 2
    val SurfaceMuted = Color(0xFFF3F2F1)     // Fluent Neutral Background 3
    val BorderGrey = Color(0xFFE1DFDD)       // Fluent hairline stroke
    val DividerGrey = Color(0xFFEDEBE9)      // Fluent subtle divider
    val StatusSuccess = Color(0xFF107C10)
    val StatusSuccessBg = Color(0xFFDFF6DD)
    val StatusWarning = Color(0xFF9D5D00)
    val StatusWarningBg = Color(0xFFFFF4CE)
    val StatusDanger = Color(0xFFC50F1F)
    val StatusDangerBg = Color(0xFFFDE7E9)
}

/** Crisp enterprise corner radii (Fluent 2 geometry). */
object PocketRadius {
    val Panel = RoundedCornerShape(8.dp)
    val Card = RoundedCornerShape(8.dp)
    val Row = RoundedCornerShape(6.dp)
    val Tile = RoundedCornerShape(6.dp)
    val Control = RoundedCornerShape(6.dp)
    val Pill = RoundedCornerShape(999.dp)
}

/** Clean minimal enterprise canvas backgrounds. */
object PocketGradients {
    val AppBackground: Brush = Brush.verticalGradient(
        colors = listOf(
            Color(0xFFF5F5F5),
            Color(0xFFF5F5F5),
        ),
    )

    val AgentAppBackground: Brush = AppBackground

    val UserAppBackground: Brush = Brush.verticalGradient(
        colors = listOf(
            Color(0xFFF5F5F5),
            Color(0xFFF5F5F5),
        ),
    )

    val UserHero: Brush = Brush.linearGradient(
        colors = listOf(
            Color(0xFFFFFFFF),
            Color(0xFFF8FBFE),
        ),
    )
}

private val PocketLightScheme = lightColorScheme(
    primary = PocketColors.PrimaryBlue,
    onPrimary = Color.White,
    primaryContainer = PocketColors.PrimaryBlueSoft,
    onPrimaryContainer = PocketColors.PrimaryBlue,
    secondary = PocketColors.PrimaryBlue,
    onSecondary = Color.White,
    secondaryContainer = PocketColors.PrimaryBlueSoft,
    onSecondaryContainer = PocketColors.PrimaryBlue,
    tertiary = PocketColors.TextSecondary,
    onTertiary = Color.White,
    background = PocketColors.BackgroundGrey,
    onBackground = PocketColors.InkBlack,
    surface = PocketColors.SurfaceWhite,
    onSurface = PocketColors.InkBlack,
    surfaceVariant = PocketColors.SurfaceMuted,
    onSurfaceVariant = PocketColors.TextSecondary,
    outline = PocketColors.BorderGrey,
    outlineVariant = PocketColors.BorderGrey,
    error = PocketColors.StatusDanger,
    onError = Color.White,
    errorContainer = PocketColors.StatusDangerBg,
    onErrorContainer = PocketColors.StatusDanger,
)

/** Apple/Drive-style type scale: tight headlines, quiet secondary text. */
private val PocketTypography = Typography(
    headlineSmall = TextStyle(
        fontSize = 24.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.SemiBold,
        color = PocketColors.InkBlack,
        letterSpacing = (-0.4).sp,
    ),
    titleLarge = TextStyle(
        fontSize = 20.sp,
        lineHeight = 27.sp,
        fontWeight = FontWeight.SemiBold,
        color = PocketColors.InkBlack,
        letterSpacing = (-0.3).sp,
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
        color = PocketColors.InkBlack,
        letterSpacing = (-0.1).sp,
    ),
    titleSmall = TextStyle(
        fontSize = 14.sp,
        lineHeight = 19.sp,
        fontWeight = FontWeight.SemiBold,
        color = PocketColors.InkBlack,
    ),
    bodyLarge = TextStyle(
        fontSize = 16.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.Normal,
        color = PocketColors.InkBlack,
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 21.sp,
        fontWeight = FontWeight.Normal,
        color = PocketColors.InkBlack,
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 17.sp,
        fontWeight = FontWeight.Normal,
        color = PocketColors.TextSecondary,
    ),
    // No baked-in color: Material buttons/chips use this style, and the label
    // must inherit the content color (white on primary-blue buttons/filled
    // chips) instead of rendering blue-on-blue.
    labelLarge = TextStyle(
        fontSize = 14.sp,
        lineHeight = 19.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
        color = PocketColors.TextSecondary,
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 15.sp,
        fontWeight = FontWeight.Medium,
        color = PocketColors.TextMuted,
    ),
)

private val PocketShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(20.dp),
)

@Composable
fun PocketNodeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = PocketLightScheme,
        typography = PocketTypography,
        shapes = PocketShapes,
        content = content,
    )
}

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
 * Direction: minimal and calm — Google Drive-style file surfaces and
 * Apple-style grouped panels/typography, finished with a restrained
 * enterprise navy/slate palette. Flat (no shadows/elevation): separation
 * comes from white panels, hairline borders and a very soft vertical
 * gradient canvas behind everything.
 */
object PocketColors {
    // Enterprise navy primary (buttons, links, selected states, folder tint)
    val PrimaryBlue = Color(0xFF0F4C9C)
    val PrimaryBlueSoft = Color(0xFFE8EFFA)  // soft primary tint (selected pill, icon tiles)
    // Icon identity color — light blue in the old Apple style. Icons use this;
    // the deep action blue above is reserved for buttons/links.
    val IconBlue = Color(0xFF2FA9E0)
    val IconBlueSoft = Color(0xFFE2F3FC)
    val IconBlueText = Color(0xFF1B8CC4)     // darker shade of the icon blue, for selected labels
    val InkBlack = Color(0xFF0A1628)         // primary text — deep slate-navy, not pure black
    val TextSecondary = Color(0xFF55677D)
    val TextMuted = Color(0xFF8B9BAE)
    val SurfaceWhite = Color(0xFFFFFFFF)
    val BackgroundGrey = Color(0xFFF5F7FA)   // crisp off-white canvas (bottom of the gradient)
    val SurfaceMuted = Color(0xFFEDF1F6)     // neutral tint (file tiles, tracks, log well)
    val BorderGrey = Color(0xFFDFE6EF)       // hairline border on white panels
    val StatusSuccess = Color(0xFF0E7A5F)
    val StatusSuccessBg = Color(0xFFE4F2EE)
    val StatusWarning = Color(0xFF9A5B06)
    val StatusWarningBg = Color(0xFFFBF0DC)
    val StatusDanger = Color(0xFFC62F3B)
    val StatusDangerBg = Color(0xFFFDECEC)
}

/** Corner radii used across both apps (Apple-like, generous but precise). */
object PocketRadius {
    val Panel = RoundedCornerShape(14.dp)
    val Card = RoundedCornerShape(12.dp)
    val Row = RoundedCornerShape(10.dp)
    val Tile = RoundedCornerShape(10.dp)
    val Control = RoundedCornerShape(10.dp)
    val Pill = RoundedCornerShape(999.dp)
}

/** Flat soft gradients: one calm canvas for both apps, fading top -> bottom. */
object PocketGradients {
    /** App canvas: barely-there cool tint at the top settling to off-white. */
    val AppBackground: Brush = Brush.verticalGradient(
        colors = listOf(
            Color(0xFFE9EFF7),
            Color(0xFFF3F6FA),
            Color(0xFFF8FAFC),
        ),
    )

    /** Same canvas for the Agent (admin) app — one system, both apps. */
    val AgentAppBackground: Brush = AppBackground

    /** User (Client) app canvas: a touch richer soft blue — modern, still flat and calm. */
    val UserAppBackground: Brush = Brush.verticalGradient(
        colors = listOf(
            Color(0xFFDCE7FB),
            Color(0xFFEDF3FC),
            Color(0xFFF9FBFF),
        ),
    )

    /** Hero surface for the User app: white melting into the softest blue tint. */
    val UserHero: Brush = Brush.linearGradient(
        colors = listOf(
            Color(0xFFFFFFFF),
            Color(0xFFEFF4FD),
            Color(0xFFE3ECFB),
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

package com.pocketnode.core.ui.theme

import android.content.Context
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * User theme choice, shared by Agent and Client.
 *  - [DEFAULT]: the apps' standard light appearance, exactly as shipped
 *    (no visual change, no contrast surprises).
 *  - [LIGHT]: explicitly the same light palette as DEFAULT.
 *  - [DARK]: high-contrast dark palette (bright foreground text on dark
 *    surfaces, adjusted button/accent colors — never low-contrast greys).
 */
enum class PocketThemeMode { DEFAULT, LIGHT, DARK }

object PocketThemeState {
    var mode by mutableStateOf(PocketThemeMode.DEFAULT)
        private set
    var systemDark by mutableStateOf(false)

    val isDark: Boolean get() = when (mode) { PocketThemeMode.DARK -> true; PocketThemeMode.LIGHT -> false; PocketThemeMode.DEFAULT -> systemDark }

    @JvmName("updateMode")
    fun setMode(newMode: PocketThemeMode) {
        mode = newMode
    }
}

fun loadPocketThemeMode(context: Context): PocketThemeMode = runCatching {
    val name = context.getSharedPreferences("pocketnode_theme", Context.MODE_PRIVATE)
        .getString("mode", null)
    if (name.isNullOrBlank()) PocketThemeMode.DEFAULT else PocketThemeMode.valueOf(name)
}.getOrDefault(PocketThemeMode.DEFAULT)

fun savePocketThemeMode(context: Context, mode: PocketThemeMode) {
    PocketThemeState.setMode(mode)
    runCatching {
        context.getSharedPreferences("pocketnode_theme", Context.MODE_PRIVATE)
            .edit().putString("mode", mode.name).apply()
    }
}

/**
 * Shared POCK design system for both apps (Agent + Client).
 *
 * Direction (POCK guide): minimal, calm, neutral surfaces on the
 * blue/white/black palette (#2563EB -> #0A1A44) with hairline slate
 * borders (#E2E8F0); brand blue reserved for primary actions and
 * active navigation states.
 */
object PocketColors {
    // POCK brand blue (guide #2563EB -> #0A1A44); dark mode lightens it for contrast
    val PrimaryBlue: Color get() = if (PocketThemeState.isDark) Color(0xFF5B8CFF) else Color(0xFF2563EB)
    val PrimaryBlueDark: Color get() = if (PocketThemeState.isDark) Color(0xFF3D6FE0) else Color(0xFF0A1A44)
    val PrimaryBlueSoft: Color get() = if (PocketThemeState.isDark) Color(0xFF1E2A45) else Color(0xFFEFF4FE)  // selected tint / subtle highlight
    // Accent icon color (brand-blue family)
    val IconBlue: Color get() = if (PocketThemeState.isDark) Color(0xFF5B8CFF) else Color(0xFF2563EB)
    val IconBlueSoft: Color get() = if (PocketThemeState.isDark) Color(0xFF1E2A45) else Color(0xFFEFF4FE)
    val IconBlueText: Color get() = if (PocketThemeState.isDark) Color(0xFF82B4FF) else Color(0xFF1D4ED8)
    val Teal: Color get() = if (PocketThemeState.isDark) Color(0xFF2DD4BF) else Color(0xFF1E40AF)
    val TealSoft: Color get() = if (PocketThemeState.isDark) Color(0xFF0E3532) else Color(0xFFEFF4FE)
    val InkBlack: Color get() = if (PocketThemeState.isDark) Color(0xFFF2F5FA) else Color(0xFF09090B)         // POCK obsidian ink
    val TextSecondary: Color get() = if (PocketThemeState.isDark) Color(0xFFB9C4D6) else Color(0xFF64748B)    // guide slate
    val TextMuted: Color get() = if (PocketThemeState.isDark) Color(0xFF9AA7BB) else Color(0xFF94A3B8)        // lighter slate
    val SurfaceWhite: Color get() = if (PocketThemeState.isDark) Color(0xFF14161A) else Color(0xFFFFFFFF)     // surface
    val BackgroundGrey: Color get() = if (PocketThemeState.isDark) Color(0xFF09090B) else Color(0xFFF8FAFC)   // guide surfaceLight/surfaceDark
    val SurfaceMuted: Color get() = if (PocketThemeState.isDark) Color(0xFF1B1E26) else Color(0xFFF1F5F9)     // subtle fill
    val BorderGrey: Color get() = if (PocketThemeState.isDark) Color(0xFF2A3040) else Color(0xFFE2E8F0)       // guide borderLight
    val DividerGrey: Color get() = if (PocketThemeState.isDark) Color(0xFF222837) else Color(0xFFEAF0F6)      // subtle divider
    val StatusSuccess: Color get() = if (PocketThemeState.isDark) Color(0xFF4ADE80) else Color(0xFF107C10)
    val StatusSuccessBg: Color get() = if (PocketThemeState.isDark) Color(0xFF14532D) else Color(0xFFDFF6DD)
    val StatusWarning: Color get() = if (PocketThemeState.isDark) Color(0xFFFBBF24) else Color(0xFF9D5D00)
    val StatusWarningBg: Color get() = if (PocketThemeState.isDark) Color(0xFF453206) else Color(0xFFFFF4CE)
    val StatusDanger: Color get() = if (PocketThemeState.isDark) Color(0xFFF87171) else Color(0xFFC50F1F)
    val StatusDangerBg: Color get() = if (PocketThemeState.isDark) Color(0xFF450A0A) else Color(0xFFFDE7E9)
}

/** Crisp corner radii (POCK geometry). */
object PocketRadius {
    val Panel = RoundedCornerShape(8.dp)
    val Card = RoundedCornerShape(8.dp)
    val Row = RoundedCornerShape(6.dp)
    val Tile = RoundedCornerShape(6.dp)
    val Control = RoundedCornerShape(6.dp)
    val Pill = RoundedCornerShape(999.dp)
}

/** Clean minimal enterprise canvas backgrounds (dark-aware). */
object PocketGradients {
    val AppBackground: Brush
        get() = if (PocketThemeState.isDark) {
            Brush.verticalGradient(colors = listOf(Color(0xFF09090B), Color(0xFF0C0E13)))
        } else {
            Brush.verticalGradient(colors = listOf(Color(0xFFF8FAFC), Color(0xFFF8FAFC)))
        }

    val AgentAppBackground: Brush get() = AppBackground

    /** POCK primary gradient (#2563EB -> #0A1A44) for heroes/brand surfaces. */
    val BrandPrimary: Brush get() = Brush.linearGradient(colors = listOf(Color(0xFF2563EB), Color(0xFF0A1A44)))

    val UserAppBackground: Brush
        get() = if (PocketThemeState.isDark) {
            Brush.verticalGradient(colors = listOf(Color(0xFF09090B), Color(0xFF0C0E13)))
        } else {
            Brush.verticalGradient(colors = listOf(Color(0xFFF8FAFC), Color(0xFFF8FAFC)))
        }

    val UserHero: Brush
        get() = if (PocketThemeState.isDark) {
            Brush.linearGradient(colors = listOf(Color(0xFF14161A), Color(0xFF10131A)))
        } else {
            Brush.linearGradient(colors = listOf(Color(0xFFFFFFFF), Color(0xFFF8FBFE)))
        }
}

// Literal values on purpose: the light scheme mirrors PocketColors' light
// values, independent of when its getters are evaluated.
private val PocketLightScheme = lightColorScheme(
    primary = Color(0xFF2563EB),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEFF4FE),
    onPrimaryContainer = Color(0xFF2563EB),
    secondary = Color(0xFF2563EB),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEFF4FE),
    onSecondaryContainer = Color(0xFF2563EB),
    tertiary = Color(0xFF64748B),
    onTertiary = Color.White,
    background = Color(0xFFF8FAFC),
    onBackground = Color(0xFF09090B),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF09090B),
    surfaceVariant = Color(0xFFF1F5F9),
    onSurfaceVariant = Color(0xFF64748B),
    outline = Color(0xFFE2E8F0),
    outlineVariant = Color(0xFFE2E8F0),
    error = Color(0xFFC50F1F),
    onError = Color.White,
    errorContainer = Color(0xFFFDE7E9),
    onErrorContainer = Color(0xFFC50F1F),
)

private val PocketDarkScheme = darkColorScheme(
    primary = Color(0xFF5B8CFF),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF1E2A45),
    onPrimaryContainer = Color(0xFF82B4FF),
    secondary = Color(0xFF5B8CFF),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF1E2A45),
    onSecondaryContainer = Color(0xFF82B4FF),
    tertiary = Color(0xFFB9C4D6),
    onTertiary = Color(0xFF141922),
    background = Color(0xFF09090B),
    onBackground = Color(0xFFF2F5FA),
    surface = Color(0xFF14161A),
    onSurface = Color(0xFFF2F5FA),
    surfaceVariant = Color(0xFF1B1E26),
    onSurfaceVariant = Color(0xFFB9C4D6),
    outline = Color(0xFF2A3040),
    outlineVariant = Color(0xFF222837),
    error = Color(0xFFF87171),
    onError = Color(0xFF2A0505),
    errorContainer = Color(0xFF450A0A),
    onErrorContainer = Color(0xFFFCA5A5),
)

/** Apple/Drive-style type scale: tight headlines, quiet secondary text.
 * Colors are parameters so each mode gets its own readable foregrounds. */
private fun pocketTypography(ink: Color, secondary: Color, muted: Color) = Typography(
    headlineSmall = TextStyle(
        fontSize = 24.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.SemiBold,
        color = ink,
        letterSpacing = (-0.4).sp,
    ),
    titleLarge = TextStyle(
        fontSize = 20.sp,
        lineHeight = 27.sp,
        fontWeight = FontWeight.SemiBold,
        color = ink,
        letterSpacing = (-0.3).sp,
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
        color = ink,
        letterSpacing = (-0.1).sp,
    ),
    titleSmall = TextStyle(
        fontSize = 14.sp,
        lineHeight = 19.sp,
        fontWeight = FontWeight.SemiBold,
        color = ink,
    ),
    bodyLarge = TextStyle(
        fontSize = 16.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.Normal,
        color = ink,
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 21.sp,
        fontWeight = FontWeight.Normal,
        color = ink,
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 17.sp,
        fontWeight = FontWeight.Normal,
        color = secondary,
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
        color = secondary,
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 15.sp,
        fontWeight = FontWeight.Medium,
        color = muted,
    ),
)

private val PocketShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(6.dp),
    large = RoundedCornerShape(8.dp),
    extraLarge = RoundedCornerShape(8.dp),
)


@Composable
fun PocketNodeTheme(mode: AppThemeMode = AppThemeMode.DEFAULT, content: @Composable () -> Unit) {
    PocketThemeState.systemDark = isSystemInDarkTheme()
    val dark = when (mode) { AppThemeMode.DEFAULT -> PocketThemeState.systemDark; AppThemeMode.LIGHT -> false; AppThemeMode.DARK -> true }
    MaterialTheme(
        colorScheme = if (dark) PocketDarkScheme else PocketLightScheme,
        typography = pocketTypography(
            ink = PocketColors.InkBlack,
            secondary = PocketColors.TextSecondary,
            muted = PocketColors.TextMuted,
        ),
        shapes = PocketShapes,
        content = content,
    )
}

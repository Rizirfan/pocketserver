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
 * Shared PocketNode design system for both apps (Agent + Client).
 *
 * Direction: Microsoft Fluent 2 / OneDrive enterprise — minimal, calm,
 * neutral surfaces, crisp hairline borders, restrained 4-8dp geometry,
 * and Microsoft brand blue (#0078D4) reserved for primary actions and
 * active navigation states.
 */
object PocketColors {
    // Fluent 2 Enterprise Brand Blue
    val PrimaryBlue: Color get() = if (PocketThemeState.isDark) Color(0xFF5B8CFF) else Color(0xFF0078D4)
    val PrimaryBlueDark: Color get() = if (PocketThemeState.isDark) Color(0xFF3D6FE0) else Color(0xFF005A9E)
    val PrimaryBlueSoft: Color get() = if (PocketThemeState.isDark) Color(0xFF1E2A45) else Color(0xFFEFF6FC)  // selected tint / subtle highlight
    // Accent icon color (Fluent Teal for secondary accents & downloads)
    val IconBlue: Color get() = if (PocketThemeState.isDark) Color(0xFF5B8CFF) else Color(0xFF0078D4)
    val IconBlueSoft: Color get() = if (PocketThemeState.isDark) Color(0xFF1E2A45) else Color(0xFFEFF6FC)
    val IconBlueText: Color get() = if (PocketThemeState.isDark) Color(0xFF82B4FF) else Color(0xFF106EBE)
    val Teal: Color get() = if (PocketThemeState.isDark) Color(0xFF2DD4BF) else Color(0xFF038387)
    val TealSoft: Color get() = if (PocketThemeState.isDark) Color(0xFF0E3532) else Color(0xFFE6F4F4)
    val InkBlack: Color get() = if (PocketThemeState.isDark) Color(0xFFF2F5FA) else Color(0xFF201F1E)         // Fluent Neutral Foreground 1
    val TextSecondary: Color get() = if (PocketThemeState.isDark) Color(0xFFB9C4D6) else Color(0xFF605E5C)    // Fluent Neutral Foreground 2
    val TextMuted: Color get() = if (PocketThemeState.isDark) Color(0xFF9AA7BB) else Color(0xFF8A8886)        // Fluent Neutral Foreground 3
    val SurfaceWhite: Color get() = if (PocketThemeState.isDark) Color(0xFF202736) else Color(0xFFFFFFFF)     // Fluent Neutral Background 1
    val BackgroundGrey: Color get() = if (PocketThemeState.isDark) Color(0xFF141922) else Color(0xFFF5F5F5)   // Fluent Neutral Background 2
    val SurfaceMuted: Color get() = if (PocketThemeState.isDark) Color(0xFF28303F) else Color(0xFFF3F2F1)     // Fluent Neutral Background 3
    val BorderGrey: Color get() = if (PocketThemeState.isDark) Color(0xFF39445A) else Color(0xFFE1DFDD)       // Fluent hairline stroke
    val DividerGrey: Color get() = if (PocketThemeState.isDark) Color(0xFF2C3547) else Color(0xFFEDEBE9)      // Fluent subtle divider
    val StatusSuccess: Color get() = if (PocketThemeState.isDark) Color(0xFF4ADE80) else Color(0xFF107C10)
    val StatusSuccessBg: Color get() = if (PocketThemeState.isDark) Color(0xFF14532D) else Color(0xFFDFF6DD)
    val StatusWarning: Color get() = if (PocketThemeState.isDark) Color(0xFFFBBF24) else Color(0xFF9D5D00)
    val StatusWarningBg: Color get() = if (PocketThemeState.isDark) Color(0xFF453206) else Color(0xFFFFF4CE)
    val StatusDanger: Color get() = if (PocketThemeState.isDark) Color(0xFFF87171) else Color(0xFFC50F1F)
    val StatusDangerBg: Color get() = if (PocketThemeState.isDark) Color(0xFF450A0A) else Color(0xFFFDE7E9)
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

/** Clean minimal enterprise canvas backgrounds (dark-aware). */
object PocketGradients {
    val AppBackground: Brush
        get() = if (PocketThemeState.isDark) {
            Brush.verticalGradient(colors = listOf(Color(0xFF141922), Color(0xFF12161F)))
        } else {
            Brush.verticalGradient(colors = listOf(Color(0xFFF5F5F5), Color(0xFFF5F5F5)))
        }

    val AgentAppBackground: Brush get() = AppBackground

    val UserAppBackground: Brush
        get() = if (PocketThemeState.isDark) {
            Brush.verticalGradient(colors = listOf(Color(0xFF141922), Color(0xFF12161F)))
        } else {
            Brush.verticalGradient(colors = listOf(Color(0xFFF5F5F5), Color(0xFFF5F5F5)))
        }

    val UserHero: Brush
        get() = if (PocketThemeState.isDark) {
            Brush.linearGradient(colors = listOf(Color(0xFF202736), Color(0xFF1A2130)))
        } else {
            Brush.linearGradient(colors = listOf(Color(0xFFFFFFFF), Color(0xFFF8FBFE)))
        }
}

// Literal values on purpose: the light scheme must stay exactly as shipped
// (DEFAULT/LIGHT), independent of when PocketColors getters are evaluated.
private val PocketLightScheme = lightColorScheme(
    primary = Color(0xFF0078D4),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEFF6FC),
    onPrimaryContainer = Color(0xFF0078D4),
    secondary = Color(0xFF0078D4),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEFF6FC),
    onSecondaryContainer = Color(0xFF0078D4),
    tertiary = Color(0xFF605E5C),
    onTertiary = Color.White,
    background = Color(0xFFF5F5F5),
    onBackground = Color(0xFF201F1E),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF201F1E),
    surfaceVariant = Color(0xFFF3F2F1),
    onSurfaceVariant = Color(0xFF605E5C),
    outline = Color(0xFFE1DFDD),
    outlineVariant = Color(0xFFE1DFDD),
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
    background = Color(0xFF141922),
    onBackground = Color(0xFFF2F5FA),
    surface = Color(0xFF202736),
    onSurface = Color(0xFFF2F5FA),
    surfaceVariant = Color(0xFF28303F),
    onSurfaceVariant = Color(0xFFB9C4D6),
    outline = Color(0xFF39445A),
    outlineVariant = Color(0xFF2C3547),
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

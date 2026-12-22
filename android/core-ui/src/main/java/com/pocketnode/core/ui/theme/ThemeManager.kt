package com.pocketnode.core.ui.theme

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class AppThemeMode(
    val id: String,
    val label: String,
    val icon: ImageVector,
) {
    DEFAULT("default", "Default", Icons.Outlined.BrightnessAuto),
    LIGHT("light", "Light", Icons.Outlined.LightMode),
    DARK("dark", "Dark", Icons.Outlined.DarkMode),
    ;

    companion object {
        fun fromId(id: String?): AppThemeMode =
            entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}

object ThemeManager {
    private const val PREFS = "pocketnode_theme_prefs"
    private const val KEY_MODE = "theme_mode"

    private val _mode = MutableStateFlow(AppThemeMode.DEFAULT)
    val mode: StateFlow<AppThemeMode> = _mode

    fun init(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val loaded = AppThemeMode.fromId(prefs.getString(KEY_MODE, AppThemeMode.DEFAULT.id))
        _mode.value = loaded
        PocketThemeState.setMode(
            when (loaded) {
                AppThemeMode.DEFAULT -> PocketThemeMode.DEFAULT
                AppThemeMode.LIGHT -> PocketThemeMode.LIGHT
                AppThemeMode.DARK -> PocketThemeMode.DARK
            }
        )
    }

    fun setMode(context: Context, mode: AppThemeMode) {
        _mode.value = mode
        PocketThemeState.setMode(
            when (mode) {
                AppThemeMode.DEFAULT -> PocketThemeMode.DEFAULT
                AppThemeMode.LIGHT -> PocketThemeMode.LIGHT
                AppThemeMode.DARK -> PocketThemeMode.DARK
            }
        )
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_MODE, mode.id)
            .apply()
    }
}

/** Minimal inline Theme switcher: label left, compact 3-icon segmented pill right. */
@Composable
fun ThemeSelectorRow(
    selected: AppThemeMode,
    onSelect: (AppThemeMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = PocketThemeState.isDark
    val trackBg = if (isDark) Color(0xFF1A253B) else Color(0xFFF1F4F9)
    val trackBorder = if (isDark) Color(0xFF24324B) else Color(0xFFE5E9F0)
    val activeBg = if (isDark) Color(0xFF2557D6) else Color.White
    val activeFg = if (isDark) Color.White else Color(0xFF2557D6)
    val inactiveFg = if (isDark) Color(0xFF94A3B8) else Color(0xFF64748B)
    val labelFg = if (isDark) Color(0xFFF1F5F9) else Color(0xFF111827)

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column {
            Text("Theme", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = labelFg)
            Text(selected.label, fontSize = 11.sp, color = inactiveFg)
        }
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(trackBg)
                .border(1.dp, trackBorder, RoundedCornerShape(8.dp))
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppThemeMode.entries.forEach { option ->
                val active = selected == option
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (active) activeBg else Color.Transparent)
                        .then(
                            if (active && !isDark) Modifier.border(1.dp, trackBorder, RoundedCornerShape(6.dp))
                            else Modifier
                        )
                        .clickable { onSelect(option) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = option.icon,
                        contentDescription = option.label,
                        tint = if (active) activeFg else inactiveFg,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

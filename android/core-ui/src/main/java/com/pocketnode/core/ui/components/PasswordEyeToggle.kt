package com.pocketnode.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.pocketnode.core.ui.theme.PocketColors

/**
 * Redesigned password visibility toggle: crisp rounded icon pill that highlights
 * primary blue when the password is revealed and stays calm slate when hidden.
 */
@Composable
fun PasswordEyeToggle(
    visible: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg = if (visible) PocketColors.PrimaryBlueSoft else MaterialTheme.colorScheme.surfaceVariant
    val border = if (visible) Color(0xFFD6E2FA) else MaterialTheme.colorScheme.outline
    val tint = if (visible) PocketColors.PrimaryBlue else MaterialTheme.colorScheme.onSurfaceVariant

    Box(
        modifier = modifier
            .size(30.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(8.dp))
            .clickable { onToggle() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
            contentDescription = if (visible) "Hide password" else "Show password",
            tint = tint,
            modifier = Modifier.size(17.dp),
        )
    }
}

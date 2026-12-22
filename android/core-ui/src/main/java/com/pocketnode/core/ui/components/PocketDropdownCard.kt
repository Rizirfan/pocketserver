package com.pocketnode.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties

data class DropdownCardAction(
    val label: String,
    val icon: ImageVector,
    val subtitle: String? = null,
    val iconTint: Color = Color(0xFF2557D6),
    val iconBg: Color = Color(0xFFEEF3FD),
    val isDestructive: Boolean = false,
    val dividerBefore: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * Custom enterprise dropdown action card replacing default Material DropdownMenu.
 * Crisp white card, hairline border, soft elevation, icon tiles, and clear
 * destructive action styling for Edit / Delete / Star / Share / Start actions.
 */
@Composable
fun PocketDropdownCard(
    expanded: Boolean,
    onDismiss: () -> Unit,
    actions: List<DropdownCardAction>,
    headerTitle: String? = null,
    headerSubtitle: String? = null,
    alignment: Alignment = Alignment.TopEnd,
    offset: IntOffset = IntOffset(0, 8),
) {
    if (!expanded) return

    Popup(
        alignment = alignment,
        offset = offset,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 210.dp, max = 250.dp)
                .shadow(
                    elevation = 10.dp,
                    shape = RoundedCornerShape(12.dp),
                    ambientColor = Color(0x1F0F172A),
                    spotColor = Color(0x260F172A),
                )
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White)
                .border(1.dp, Color(0xFFE5E9F0), RoundedCornerShape(12.dp))
                .padding(vertical = 6.dp),
        ) {
            if (!headerTitle.isNullOrBlank()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = headerTitle,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF111827),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!headerSubtitle.isNullOrBlank()) {
                        Text(
                            text = headerSubtitle,
                            fontSize = 10.sp,
                            color = Color(0xFF64748B),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = Color(0xFFEEF1F5))
                Spacer(Modifier.height(2.dp))
            }

            actions.forEach { action ->
                if (action.dividerBefore) {
                    Spacer(Modifier.height(3.dp))
                    HorizontalDivider(thickness = 1.dp, color = Color(0xFFEEF1F5))
                    Spacer(Modifier.height(3.dp))
                }
                val fg = if (action.isDestructive) Color(0xFFDC2626) else Color(0xFF111827)
                val iTint = if (action.isDestructive) Color(0xFFDC2626) else action.iconTint
                val iBg = if (action.isDestructive) Color(0xFFFEF2F2) else action.iconBg

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 1.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            onDismiss()
                            action.onClick()
                        }
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(iBg),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = action.icon,
                            contentDescription = action.label,
                            tint = iTint,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = action.label,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = fg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!action.subtitle.isNullOrBlank()) {
                            Text(
                                text = action.subtitle,
                                fontSize = 10.sp,
                                color = Color(0xFF64748B),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

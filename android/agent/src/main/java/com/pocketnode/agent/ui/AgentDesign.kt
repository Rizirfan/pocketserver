package com.pocketnode.agent.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pocketnode.core.ui.components.BadgeTone
import com.pocketnode.core.ui.components.formatBytes
import kotlin.math.roundToInt

/** Agent-app-only design tokens (mirrors the User app spec palette). */
object AgentColors {
    val Ink = Color(0xFF1E293B)
    val Action = Color(0xFF2563EB)
    val ActionSoft = Color(0xFFDBEAFE)
    val Accent = Color(0xFF0EA5E9)
    val AccentSoft = Color(0xFFE0F2FE)
    val Background = Color(0xFFF8FAFC)
    val Card = Color(0xFFFFFFFF)
    val Border = Color(0xFFE2E8F0)
    val SurfaceMuted = Color(0xFFF1F5F9)
    val TextSecondary = Color(0xFF64748B)
    val TextMuted = Color(0xFF94A3B8)
    val Danger = Color(0xFFDC2626)
    val DangerBg = Color(0xFFFEF2F2)
    val DangerBorder = Color(0xFFFECACA)
    val Success = Color(0xFF15803D)
    val SuccessBg = Color(0xFFDCFCE7)
    val Warning = Color(0xFFB45309)
    val WarningBg = Color(0xFFFEF3C7)
}

val AgentCardShape = RoundedCornerShape(12.dp)
val AgentControlShape = RoundedCornerShape(12.dp)
val AgentChipShape = RoundedCornerShape(999.dp)

/** Flat white card: 12dp radius, 1px border, 12dp padding. */
@Composable
fun AgentPanel(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(AgentCardShape)
            .background(AgentColors.Card)
            .border(1.dp, AgentColors.Border, AgentCardShape)
            .padding(12.dp),
        content = content,
    )
}

/** Static status text badge — soft tint, no dot. */
@Composable
fun AgentBadge(label: String, tone: BadgeTone, modifier: Modifier = Modifier) {
    val (bg, fg) = when (tone) {
        BadgeTone.SUCCESS -> AgentColors.SuccessBg to AgentColors.Success
        BadgeTone.WARNING -> AgentColors.WarningBg to AgentColors.Warning
        BadgeTone.DANGER -> AgentColors.DangerBg to AgentColors.Danger
        BadgeTone.INFO -> AgentColors.ActionSoft to AgentColors.Action
        BadgeTone.NEUTRAL -> AgentColors.SurfaceMuted to AgentColors.TextSecondary
    }
    Box(
        modifier = modifier
            .clip(AgentChipShape)
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = fg,
            maxLines = 1,
        )
    }
}

/** Page header row: title left, optional trailing action (refresh/status) right. */
@Composable
fun AgentPageHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = AgentColors.Ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (trailing != null) trailing()
    }
}

/** Slim progress bar without the Material3 end stop-dot. */
@Composable
fun AgentSlimBar(progress: Float, modifier: Modifier = Modifier, color: Color = AgentColors.Action) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(AgentChipShape)
            .background(AgentColors.Border),
    ) {
        if (progress > 0f) {
            Box(
                Modifier
                    .fillMaxWidth(progress.coerceIn(0f, 1f))
                    .height(4.dp)
                    .background(color),
            )
        }
    }
}

/** Slim storage usage bar (4dp track). */
@Composable
fun AgentStorageBar(label: String, usedBytes: Long, totalBytes: Long, modifier: Modifier = Modifier) {
    val ratio = if (totalBytes > 0) (usedBytes.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f) else 0f
    val pct = (ratio * 1000f).roundToInt() / 10f
    Column(modifier = modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = AgentColors.Ink)
            Text(
                text = if (totalBytes > 0) "${formatBytes(usedBytes)} / ${formatBytes(totalBytes)} ($pct%)"
                else "${formatBytes(usedBytes)} used",
                style = MaterialTheme.typography.bodySmall,
                color = AgentColors.TextSecondary,
            )
        }
        Spacer(Modifier.height(6.dp))
        AgentSlimBar(ratio)
    }
}

/** Small identity icon tile (accent sky by default). */
@Composable
fun AgentIconTile(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    tint: Color = AgentColors.Accent,
    backgroundColor: Color = AgentColors.AccentSoft,
    size: androidx.compose.ui.unit.Dp = 34.dp,
    iconSize: androidx.compose.ui.unit.Dp = 17.dp,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(10.dp))
            .background(backgroundColor),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(iconSize))
    }
}

@Composable
fun agentPrimaryButtonColors() = ButtonDefaults.buttonColors(
    containerColor = AgentColors.Action,
    contentColor = Color.White,
    disabledContainerColor = AgentColors.Border,
    disabledContentColor = AgentColors.TextSecondary,
)

@Composable
fun agentOutlinedButtonColors() = ButtonDefaults.outlinedButtonColors(
    containerColor = AgentColors.Card,
    contentColor = AgentColors.Ink,
)

@Composable
fun agentTextFieldColors() = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
    focusedContainerColor = AgentColors.Card,
    unfocusedContainerColor = AgentColors.Card,
    focusedBorderColor = AgentColors.Action,
    unfocusedBorderColor = AgentColors.Border,
    cursorColor = AgentColors.Action,
    focusedLabelColor = AgentColors.Action,
    unfocusedLabelColor = AgentColors.TextSecondary,
)

package com.pocketnode.client.ui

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pocketnode.core.ui.components.BadgeTone
import com.pocketnode.core.ui.components.formatBytes
import kotlin.math.roundToInt

/** User-app design tokens — Microsoft Fluent 2 / OneDrive Enterprise palette. */
object ClientColors {
    val Ink = Color(0xFF201F1E)
    val Action = Color(0xFF0078D4)
    val ActionDark = Color(0xFF005A9E)
    val ActionSoft = Color(0xFFEFF6FC)
    val ActionBorder = Color(0xFFC7E0F4)
    val Accent = Color(0xFF038387)
    val AccentSoft = Color(0xFFE6F4F4)
    val Background = Color(0xFFF5F5F5)
    val Card = Color(0xFFFFFFFF)
    val Border = Color(0xFFE1DFDD)
    val Divider = Color(0xFFEDEBE9)
    val SurfaceMuted = Color(0xFFF3F2F1)
    val TextSecondary = Color(0xFF605E5C)
    val TextMuted = Color(0xFF8A8886)
    val Danger = Color(0xFFC50F1F)
    val DangerBg = Color(0xFFFDE7E9)
    val DangerBorder = Color(0xFFF1BBBC)
    val Success = Color(0xFF107C10)
    val SuccessBg = Color(0xFFDFF6DD)
    val Warning = Color(0xFF9D5D00)
    val WarningBg = Color(0xFFFFF4CE)
}

val ClientCardShape = RoundedCornerShape(10.dp)
val ClientControlShape = RoundedCornerShape(6.dp)
val ClientChipShape = RoundedCornerShape(4.dp)

/** Modern elevated Fluent 2 surface card with subtle ambient shadow and hairline border. */
@Composable
fun ClientPanel(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = 3.dp,
                shape = ClientCardShape,
                ambientColor = Color(0x140F172A),
                spotColor = Color(0x140F172A),
            )
            .clip(ClientCardShape)
            .background(ClientColors.Card)
            .border(1.dp, ClientColors.Border, ClientCardShape)
            .padding(14.dp),
        content = content,
    )
}

/** Soft layered Fluent canvas gradient giving cards natural visual depth. */
val ClientCanvasBrush: Brush = Brush.verticalGradient(
    colors = listOf(
        Color(0xFFEDF2F9),
        Color(0xFFF4F6FA),
        Color(0xFFF8F9FB),
    ),
)

/** Subtle blue-to-white hero card gradient for the workspace summary. */
val ClientHeroBrush: Brush = Brush.linearGradient(
    colors = listOf(
        Color(0xFFFFFFFF),
        Color(0xFFF3F8FE),
        Color(0xFFE8F2FC),
    ),
)

/** Static status text badge — soft tint, no dot. */
@Composable
fun ClientBadge(label: String, tone: BadgeTone, modifier: Modifier = Modifier) {
    val (bg, fg) = when (tone) {
        BadgeTone.SUCCESS -> ClientColors.SuccessBg to ClientColors.Success
        BadgeTone.WARNING -> ClientColors.WarningBg to ClientColors.Warning
        BadgeTone.DANGER -> ClientColors.DangerBg to ClientColors.Danger
        BadgeTone.INFO -> ClientColors.ActionSoft to ClientColors.Action
        BadgeTone.NEUTRAL -> ClientColors.SurfaceMuted to ClientColors.TextSecondary
    }
    Box(
        modifier = modifier
            .clip(ClientChipShape)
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

/** Centered empty state: subtle slate icon tile, title, helper, optional 48dp CTA. */
@Composable
fun ClientEmptyState(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    primaryAction: Boolean = true,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(ClientCardShape)
                .background(ClientColors.SurfaceMuted),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = ClientColors.TextMuted, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.height(8.dp))
        Text(title, style = MaterialTheme.typography.titleSmall, color = ClientColors.Ink, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(
            subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = ClientColors.TextSecondary,
            textAlign = TextAlign.Center,
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(16.dp))
            if (primaryAction) {
                Button(
                    onClick = onAction,
                    shape = ClientControlShape,
                    colors = clientPrimaryButtonColors(),
                    modifier = Modifier.height(40.dp),
                ) {
                    Text(actionLabel, color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            } else {
                OutlinedButton(
                    onClick = onAction,
                    shape = ClientControlShape,
                    colors = clientOutlinedButtonColors(),
                    modifier = Modifier.height(40.dp),
                ) {
                    Text(actionLabel, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/** Slim progress bar without Material3's end stop-dot (which looked like a stray dot at 0%). */
@Composable
fun ClientSlimBar(progress: Float, modifier: Modifier = Modifier, color: Color = ClientColors.Action) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(ClientChipShape)
            .background(ClientColors.Border),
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

/** Slim storage/cache usage bar (4dp track). */
@Composable
fun ClientStorageBar(label: String, usedBytes: Long, totalBytes: Long, modifier: Modifier = Modifier) {
    val ratio = if (totalBytes > 0) (usedBytes.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f) else 0f
    val pct = (ratio * 1000f).roundToInt() / 10f
    Column(modifier = modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = ClientColors.Ink)
            Text(
                text = if (totalBytes > 0) "${formatBytes(usedBytes)} / ${formatBytes(totalBytes)} ($pct%)"
                else "${formatBytes(usedBytes)} used",
                style = MaterialTheme.typography.bodySmall,
                color = ClientColors.TextSecondary,
            )
        }
        Spacer(Modifier.height(6.dp))
        ClientSlimBar(ratio)
    }
}

/** Small identity icon tile (accent sky by default, slate for documents). */
@Composable
fun ClientIconTile(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    tint: Color = ClientColors.Accent,
    backgroundColor: Color = ClientColors.AccentSoft,
    size: androidx.compose.ui.unit.Dp = 34.dp,
    iconSize: androidx.compose.ui.unit.Dp = 17.dp,
) {
    Box(
        modifier = modifier.size(size).clip(RoundedCornerShape(10.dp)).background(backgroundColor),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(iconSize))
    }
}

@Composable
fun clientPrimaryButtonColors() = ButtonDefaults.buttonColors(
    containerColor = ClientColors.Action,
    contentColor = Color.White,
    disabledContainerColor = ClientColors.Border,
    disabledContentColor = ClientColors.TextSecondary,
)

@Composable
fun clientOutlinedButtonColors() = ButtonDefaults.outlinedButtonColors(
    containerColor = ClientColors.Card,
    contentColor = ClientColors.Ink,
)

@Composable
fun clientTextFieldColors() = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
    focusedContainerColor = ClientColors.Card,
    unfocusedContainerColor = ClientColors.Card,
    focusedBorderColor = ClientColors.Action,
    unfocusedBorderColor = ClientColors.Border,
    cursorColor = ClientColors.Action,
    focusedLabelColor = ClientColors.Action,
    unfocusedLabelColor = ClientColors.TextSecondary,
)

@Composable
fun ClientPageTitle(title: String, modifier: Modifier = Modifier) {
    Text(
        title,
        style = MaterialTheme.typography.titleMedium,
        color = ClientColors.Ink,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

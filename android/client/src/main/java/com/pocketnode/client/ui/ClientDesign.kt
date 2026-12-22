package com.pocketnode.client.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketnode.core.ui.components.BadgeTone
import com.pocketnode.core.ui.components.formatBytes
import com.pocketnode.core.ui.theme.PocketThemeState
import kotlin.math.roundToInt

/** Enterprise Cloud design tokens matching the redesigned 5-screen Client UI. */
object ClientColors {
    val Ink: Color get() = if (PocketThemeState.isDark) Color(0xFFF2F5FA) else Color(0xFF111827)
    val Action: Color get() = if (PocketThemeState.isDark) Color(0xFF5B8CFF) else Color(0xFF2557D6)
    val ActionDark: Color get() = if (PocketThemeState.isDark) Color(0xFF3D6FE0) else Color(0xFF1D44B8)
    val ActionSoft: Color get() = if (PocketThemeState.isDark) Color(0xFF1E2A45) else Color(0xFFEEF3FD)
    val ActionBorder: Color get() = if (PocketThemeState.isDark) Color(0xFF2C3E63) else Color(0xFFD6E2FA)
    val Accent: Color get() = if (PocketThemeState.isDark) Color(0xFF2DD4BF) else Color(0xFF0E8A7E)
    val AccentSoft: Color get() = if (PocketThemeState.isDark) Color(0xFF0E3532) else Color(0xFFE6F6F4)
    val Purple: Color get() = if (PocketThemeState.isDark) Color(0xFFA78BFA) else Color(0xFF7C3AED)
    val PurpleSoft: Color get() = if (PocketThemeState.isDark) Color(0xFF2A1A4E) else Color(0xFFF3EEFF)
    val Amber: Color get() = if (PocketThemeState.isDark) Color(0xFFFBBF24) else Color(0xFFD97706)
    val AmberSoft: Color get() = if (PocketThemeState.isDark) Color(0xFF453206) else Color(0xFFFEF3C7)
    val PdfRed: Color get() = if (PocketThemeState.isDark) Color(0xFFF87171) else Color(0xFFD9383A)
    val PdfRedSoft: Color get() = if (PocketThemeState.isDark) Color(0xFF450A0A) else Color(0xFFFDECEC)
    val ExcelGreen: Color get() = if (PocketThemeState.isDark) Color(0xFF4ADE80) else Color(0xFF15803D)
    val ExcelGreenSoft: Color get() = if (PocketThemeState.isDark) Color(0xFF14532D) else Color(0xFFE7F6EC)
    val PptOrange: Color get() = if (PocketThemeState.isDark) Color(0xFFFB923C) else Color(0xFFEA580C)
    val PptOrangeSoft: Color get() = if (PocketThemeState.isDark) Color(0xFF431407) else Color(0xFFFFF0E6)
    val Background: Color get() = if (PocketThemeState.isDark) Color(0xFF141922) else Color(0xFFF7F9FC)
    val Card: Color get() = if (PocketThemeState.isDark) Color(0xFF202736) else Color(0xFFFFFFFF)
    val Border: Color get() = if (PocketThemeState.isDark) Color(0xFF36415A) else Color(0xFFE5E9F0)
    val Divider: Color get() = if (PocketThemeState.isDark) Color(0xFF2C3547) else Color(0xFFEEF1F5)
    val SurfaceMuted: Color get() = if (PocketThemeState.isDark) Color(0xFF28303F) else Color(0xFFF1F4F9)
    val TextSecondary: Color get() = if (PocketThemeState.isDark) Color(0xFFB9C4D6) else Color(0xFF64748B)
    val TextMuted: Color get() = if (PocketThemeState.isDark) Color(0xFF9AA7BB) else Color(0xFF94A3B8)
    val Danger: Color get() = if (PocketThemeState.isDark) Color(0xFFF87171) else Color(0xFFDC2626)
    val DangerBg: Color get() = if (PocketThemeState.isDark) Color(0xFF450A0A) else Color(0xFFFEF2F2)
    val DangerBorder: Color get() = if (PocketThemeState.isDark) Color(0xFF7F1D1D) else Color(0xFFFECACA)
    val Success: Color get() = if (PocketThemeState.isDark) Color(0xFF4ADE80) else Color(0xFF15803D)
    val SuccessBg: Color get() = if (PocketThemeState.isDark) Color(0xFF14532D) else Color(0xFFDCFCE7)
    val Warning: Color get() = if (PocketThemeState.isDark) Color(0xFFFBBF24) else Color(0xFFB45309)
    val WarningBg: Color get() = if (PocketThemeState.isDark) Color(0xFF453206) else Color(0xFFFEF3C7)
}

val ClientCardShape = RoundedCornerShape(12.dp)
val ClientControlShape = RoundedCornerShape(8.dp)
val ClientChipShape = RoundedCornerShape(6.dp)

val ClientCanvasBrush: Brush
    get() = if (PocketThemeState.isDark) {
        Brush.verticalGradient(colors = listOf(Color(0xFF1C2333), Color(0xFF171C26), Color(0xFF141922)))
    } else {
        Brush.verticalGradient(colors = listOf(Color(0xFFFFFFFF), Color(0xFFF8FAFC), Color(0xFFF4F6FA)))
    }

val ClientHeroBrush: Brush
    get() = if (PocketThemeState.isDark) {
        Brush.linearGradient(colors = listOf(Color(0xFF202736), Color(0xFF1A2130)))
    } else {
        Brush.linearGradient(colors = listOf(Color(0xFFFFFFFF), Color(0xFFF5F8FE)))
    }

/** Clean enterprise white card with subtle shadow and hairline border. */
@Composable
fun ClientPanel(
    modifier: Modifier = Modifier,
    padding: Dp = 14.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = 2.dp,
                shape = ClientCardShape,
                ambientColor = Color(0x0D0F172A),
                spotColor = Color(0x0D0F172A),
            )
            .clip(ClientCardShape)
            .background(ClientColors.Card)
            .border(1.dp, ClientColors.Border, ClientCardShape)
            .padding(padding),
        content = content,
    )
}

/** Static status/permission chip — crisp soft tint. */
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
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            maxLines = 1,
        )
    }
}

/** Clean rounded search bar matching the mockup. */
@Composable
fun ClientSearchBar(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    onClick: (() -> Unit)? = null,
    trailingIcon: ImageVector? = null,
    onTrailingClick: (() -> Unit)? = null,
    trailingIconExpanded: Boolean = false,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(ClientControlShape)
            .background(ClientColors.SurfaceMuted)
            .border(1.dp, ClientColors.Border, ClientControlShape)
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Search, contentDescription = null, tint = ClientColors.TextMuted, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        if (readOnly) {
            Text(
                text = value.ifEmpty { placeholder },
                style = MaterialTheme.typography.bodyMedium,
                color = if (value.isEmpty()) ClientColors.TextMuted else ClientColors.Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        } else {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = ClientColors.Ink),
                cursorBrush = SolidColor(ClientColors.Action),
                modifier = Modifier.weight(1f),
                decorationBox = { inner ->
                    if (value.isEmpty()) {
                        Text(
                            placeholder,
                            style = MaterialTheme.typography.bodyMedium,
                            color = ClientColors.TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    inner()
                },
            )
        }
        if (value.isNotEmpty() && !readOnly) {
            Icon(
                Icons.Outlined.Close,
                contentDescription = "Clear",
                tint = ClientColors.TextMuted,
                modifier = Modifier
                    .size(18.dp)
                    .clickable { onValueChange("") },
            )
            if (trailingIcon != null) Spacer(Modifier.width(6.dp))
        }
        if (trailingIcon != null && onTrailingClick != null) {
            // While its dropdown is open the trigger shows a ✕ (tap to cancel).
            ClientExpandCollapseIcon(
                expanded = trailingIconExpanded,
                collapsedIcon = trailingIcon,
                tint = ClientColors.TextSecondary,
                modifier = Modifier.size(18.dp).clickable { onTrailingClick() },
            )
        } else if (trailingIcon != null) {
            ClientExpandCollapseIcon(
                expanded = trailingIconExpanded,
                collapsedIcon = trailingIcon,
                tint = ClientColors.TextMuted,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/** Multi-color segmented storage pool bar with legend dots matching the mockup. */
@Composable
fun ClientSegmentedStorageBar(
    usedBytes: Long,
    totalBytes: Long,
    modifier: Modifier = Modifier,
) {
    val ratio = if (totalBytes > 0L) (usedBytes.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f) else 0f
    val seg1 = (ratio * 0.44f).coerceAtLeast(if (usedBytes > 0) 0.04f else 0f)
    val seg2 = (ratio * 0.28f)
    val seg3 = (ratio * 0.16f)
    val seg4 = (ratio * 0.12f)
    val pct = (ratio * 1000f).roundToInt() / 10f

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    formatBytes(usedBytes),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = ClientColors.Ink,
                )
                if (totalBytes > 0L) {
                    Spacer(Modifier.width(4.dp))
                    Text(
                        "of ${formatBytes(totalBytes)} used",
                        style = MaterialTheme.typography.bodySmall,
                        color = ClientColors.TextSecondary,
                    )
                }
            }
            if (totalBytes > 0L) {
                Text(
                    "($pct%)",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = ClientColors.TextSecondary,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(Color(0xFFE9EDF3)),
        ) {
            if (seg1 > 0f) Box(Modifier.fillMaxHeight().weight(seg1).background(Color(0xFF2557D6)))
            if (seg2 > 0f) Box(Modifier.fillMaxHeight().weight(seg2).background(Color(0xFF3B82F6)))
            if (seg3 > 0f) Box(Modifier.fillMaxHeight().weight(seg3).background(Color(0xFF0E8A7E)))
            if (seg4 > 0f) Box(Modifier.fillMaxHeight().weight(seg4).background(Color(0xFFF59E0B)))
            val rest = (1f - (seg1 + seg2 + seg3 + seg4)).coerceAtLeast(0f)
            if (rest > 0f) Box(Modifier.fillMaxHeight().weight(rest))
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LegendDot("Photos", Color(0xFF2557D6))
            LegendDot("Documents", Color(0xFF3B82F6))
            LegendDot("Media", Color(0xFF0E8A7E))
            LegendDot("Archive", Color(0xFFF59E0B))
        }
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(color))
        Text(label, fontSize = 10.sp, color = ClientColors.TextSecondary, maxLines = 1)
    }
}

/** Crisp colored file-type badge icon matching the mockup (PDF red, DOC blue, XLS green, etc.). */
@Composable
fun ClientFileTypeBadge(
    mimeType: String,
    fileName: String,
    size: Dp = 36.dp,
    modifier: Modifier = Modifier,
) {
    val m = mimeType.lowercase()
    val n = fileName.lowercase()
    val (bg, fg, label, icon) = when {
        n.endsWith(".pdf") || m.contains("pdf") ->
            Quad(ClientColors.PdfRed, Color.White, "PDF", null)
        n.endsWith(".doc") || n.endsWith(".docx") || m.contains("word") ->
            Quad(ClientColors.Action, Color.White, "W", null)
        n.endsWith(".xls") || n.endsWith(".xlsx") || n.endsWith(".csv") || m.contains("sheet") || m.contains("excel") ->
            Quad(ClientColors.ExcelGreen, Color.White, "X", null)
        n.endsWith(".ppt") || n.endsWith(".pptx") || m.contains("presentation") ->
            Quad(ClientColors.PptOrange, Color.White, "P", null)
        n.endsWith(".zip") || n.endsWith(".rar") || n.endsWith(".7z") || n.endsWith(".tar") || m.contains("zip") ->
            Quad(Color(0xFFF59E0B), Color.White, "ZIP", null)
        m.startsWith("image/") || n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") || n.endsWith(".webp") ->
            Quad(ClientColors.ActionSoft, ClientColors.Action, null, Icons.Outlined.Image)
        m.startsWith("video/") || n.endsWith(".mp4") || n.endsWith(".mkv") || n.endsWith(".mov") ->
            Quad(ClientColors.PurpleSoft, ClientColors.Purple, null, Icons.Outlined.VideoLibrary)
        m.startsWith("audio/") || n.endsWith(".mp3") || n.endsWith(".wav") || n.endsWith(".flac") ->
            Quad(ClientColors.PptOrangeSoft, ClientColors.PptOrange, null, Icons.Outlined.AudioFile)
        n.endsWith(".fig") ->
            Quad(ClientColors.PurpleSoft, ClientColors.Purple, "FIG", null)
        else ->
            Quad(ClientColors.SurfaceMuted, ClientColors.TextSecondary, null, Icons.Outlined.Description)
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(8.dp))
            .background(bg),
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(size * 0.54f))
        } else if (label != null) {
            Text(
                text = label,
                color = fg,
                fontWeight = FontWeight.ExtraBold,
                fontSize = if (label.length >= 3) 9.sp else 13.sp,
                letterSpacing = (-0.2).sp,
                maxLines = 1,
            )
        }
    }
}

private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

/** Filled royal-blue folder icon matching the mockup's crisp folder style. */
@Composable
fun ClientBlueFolderIcon(
    size: Dp = 36.dp,
    tint: Color = ClientColors.Action,
    modifier: Modifier = Modifier,
) {
    Icon(
        imageVector = Icons.Filled.Folder,
        contentDescription = null,
        tint = tint,
        modifier = modifier.size(size),
    )
}

/** Centered empty state. */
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
            .padding(horizontal = 16.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(ClientColors.ActionSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = ClientColors.Action, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.height(10.dp))
        Text(title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = ClientColors.Ink, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        Text(
            subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = ClientColors.TextSecondary,
            textAlign = TextAlign.Center,
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(14.dp))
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
                    border = androidx.compose.foundation.BorderStroke(1.dp, ClientColors.Border),
                    modifier = Modifier.height(40.dp),
                ) {
                    Text(actionLabel, color = ClientColors.Ink, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/** Slim progress bar. */
@Composable
fun ClientSlimBar(progress: Float, modifier: Modifier = Modifier, color: Color = ClientColors.Action) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(5.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(Color(0xFFE9EDF3)),
    ) {
        if (progress > 0f) {
            Box(
                Modifier
                    .fillMaxWidth(progress.coerceIn(0f, 1f))
                    .height(5.dp)
                    .background(color),
            )
        }
    }
}

/** Slim storage usage bar. */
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

/** Small tinted icon tile. */
@Composable
fun ClientIconTile(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    tint: Color = ClientColors.Action,
    backgroundColor: Color = ClientColors.ActionSoft,
    size: Dp = 36.dp,
    iconSize: Dp = 18.dp,
) {
    Box(
        modifier = modifier.size(size).clip(RoundedCornerShape(8.dp)).background(backgroundColor),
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
fun clientTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = ClientColors.Card,
    unfocusedContainerColor = ClientColors.Card,
    focusedBorderColor = ClientColors.Action,
    unfocusedBorderColor = ClientColors.Border,
    cursorColor = ClientColors.Action,
    focusedLabelColor = ClientColors.Action,
    unfocusedLabelColor = ClientColors.TextSecondary,
)

/** Shared motion timing so dropdowns, arrows and navigation feel consistent. */
object ClientMotion {
    const val DROPDOWN_ITEM_STAGGER_MS = 35
    const val DROPDOWN_ITEM_MS = 200
    const val STATE_MS = 220
    const val NAV_MS = 300
}

/**
 * Styled dropdown used by every Client menu: rounded card surface with the
 * platform popup enter/exit animation (fade + scale from the anchor).
 */
/** Custom enterprise popup dropdown card (no default Material DropdownMenu). */
@Composable
fun ClientDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!expanded) return
    androidx.compose.ui.window.Popup(
        alignment = Alignment.TopEnd,
        offset = androidx.compose.ui.unit.IntOffset(0, 8),
        onDismissRequest = onDismissRequest,
        properties = androidx.compose.ui.window.PopupProperties(focusable = true),
    ) {
        Column(
            modifier = modifier
                .widthIn(min = 210.dp, max = 260.dp)
                .shadow(
                    elevation = 10.dp,
                    shape = RoundedCornerShape(12.dp),
                    ambientColor = Color(0x1F0F172A),
                    spotColor = Color(0x260F172A),
                )
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White)
                .border(1.dp, ClientColors.Border, RoundedCornerShape(12.dp))
                .padding(vertical = 6.dp),
            content = content,
        )
    }
}

/**
 * Dropdown item that fades/slides in with a per-item stagger ([index] from
 * the top of its menu), so menus open with a cascading motion instead of
 * appearing all at once.
 */
@Composable
fun ClientMenuItem(
    text: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    index: Int = 0,
) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = ClientMotion.DROPDOWN_ITEM_MS,
                delayMillis = index * ClientMotion.DROPDOWN_ITEM_STAGGER_MS,
                easing = FastOutSlowInEasing,
            ),
        )
    }
    DropdownMenuItem(
        text = text,
        onClick = onClick,
        modifier = modifier.graphicsLayer {
            alpha = progress.value
            translationY = (1f - progress.value) * 18f
        },
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        enabled = enabled,
    )
}

/**
 * Dropdown/expand trigger icon with two states:
 *  - collapsed: [collapsedIcon] (chevron, ⋮, tune, +, gear, …)
 *  - expanded: a ✕ cross — tapping it again cancels/closes the dropdown.
 *
 * The swap is animated: the collapsed icon rotates/scales/fades out while
 * the cross rotates/scales/fades in, driven by a single progress value so
 * reversing mid-animation stays smooth. Used by every dropdown trigger in
 * the Client app for a consistent open/cancel affordance.
 *
 * [modifier] should carry the desired size (the icons fill it).
 */
@Composable
fun ClientExpandCollapseIcon(
    expanded: Boolean,
    collapsedIcon: ImageVector,
    modifier: Modifier = Modifier,
    tint: Color = ClientColors.TextSecondary,
    closeIcon: ImageVector = Icons.Outlined.Close,
) {
    val progress by animateFloatAsState(
        targetValue = if (expanded) 1f else 0f,
        animationSpec = tween(ClientMotion.STATE_MS, easing = FastOutSlowInEasing),
        label = "clientExpandCollapse",
    )
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Icon(
            imageVector = collapsedIcon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                alpha = 1f - progress
                val s = 1f - progress * 0.35f
                scaleX = s
                scaleY = s
            },
        )
        Icon(
            imageVector = closeIcon,
            contentDescription = "Cancel",
            tint = tint,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                alpha = progress
                rotationZ = (1f - progress) * -90f
                val s = 0.6f + progress * 0.4f
                scaleX = s
                scaleY = s
            },
        )
    }
}

/**
 * Profile/section row chevron: points right when collapsed and morphs into
 * a ✕ (tap again to cancel) when its section is expanded.
 */
@Composable
fun ClientChevron(
    expanded: Boolean,
    modifier: Modifier = Modifier,
    tint: Color = ClientColors.TextMuted,
    size: Dp = 18.dp,
) {
    ClientExpandCollapseIcon(
        expanded = expanded,
        collapsedIcon = Icons.Outlined.KeyboardArrowDown,
        modifier = modifier.size(size),
        tint = tint,
    )
}

/**
 * Overflow (⋮ / ⋯) menu trigger. While its menu is open the dots morph
 * into a ✕ so the button itself reads as "tap to cancel", and it tints
 * with the app action color.
 */
@Composable
fun ClientOverflowButton(
    expanded: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    horizontal: Boolean = false,
    buttonSize: Dp = 30.dp,
    iconSize: Dp = 18.dp,
) {
    val tint by animateColorAsState(
        targetValue = if (expanded) ClientColors.Action else ClientColors.TextMuted,
        animationSpec = tween(180),
        label = "clientOverflowTint",
    )
    IconButton(onClick = onClick, modifier = modifier.size(buttonSize)) {
        ClientExpandCollapseIcon(
            expanded = expanded,
            collapsedIcon = if (horizontal) Icons.Outlined.MoreHoriz else Icons.Outlined.MoreVert,
            modifier = Modifier.size(iconSize),
            tint = tint,
        )
    }
}

/** Up/down transfer arrow that gently bobs while a transfer is running. */
@Composable
fun ClientDirectionIcon(
    upload: Boolean,
    active: Boolean,
    modifier: Modifier = Modifier,
    tint: Color = ClientColors.Action,
    size: Dp = 18.dp,
) {
    val transition = rememberInfiniteTransition(label = "clientDirectionArrow")
    val bob by transition.animateFloat(
        initialValue = -3f,
        targetValue = 3f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 650, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "clientDirectionBob",
    )
    Icon(
        imageVector = if (upload) Icons.Outlined.ArrowUpward else Icons.Outlined.ArrowDownward,
        contentDescription = null,
        tint = tint,
        modifier = modifier.size(size).graphicsLayer {
            translationY = if (active) bob else 0f
        },
    )
}

@Composable
fun ClientPageTitle(title: String, modifier: Modifier = Modifier) {
    Text(
        title,
        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold, fontSize = 22.sp),
        color = ClientColors.Ink,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

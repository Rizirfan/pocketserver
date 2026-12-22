package com.pocketnode.agent.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketnode.core.ui.theme.PocketThemeState
import com.pocketnode.core.ui.components.BadgeTone
import com.pocketnode.core.ui.components.formatBytes
import kotlin.math.roundToInt

/** Agent-app design tokens matching the enterprise monitoring mockup. */
object AgentColors {
    val Ink: Color get() = if (PocketThemeState.isDark) Color(0xFFF2F5FA) else Color(0xFF111827)
    val Action: Color get() = if (PocketThemeState.isDark) Color(0xFF5B8CFF) else Color(0xFF2557D6)
    val ActionDark: Color get() = if (PocketThemeState.isDark) Color(0xFF3D6FE0) else Color(0xFF1D44B8)
    val ActionSoft: Color get() = if (PocketThemeState.isDark) Color(0xFF1E2A45) else Color(0xFFEEF3FD)
    val ActionBorder: Color get() = if (PocketThemeState.isDark) Color(0xFF2C3E63) else Color(0xFFD6E2FA)
    val Accent: Color get() = if (PocketThemeState.isDark) Color(0xFF2DD4BF) else Color(0xFF0E8A7E)
    val AccentSoft: Color get() = if (PocketThemeState.isDark) Color(0xFF0E3532) else Color(0xFFE6F6F4)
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
    val WarningBorder: Color get() = if (PocketThemeState.isDark) Color(0xFF78350F) else Color(0xFFFDE68A)
}

val AgentCardShape = RoundedCornerShape(12.dp)
val AgentControlShape = RoundedCornerShape(6.dp)
val AgentChipShape = RoundedCornerShape(6.dp)

val AgentCanvasBrush: Brush
    get() = if (PocketThemeState.isDark) {
        Brush.verticalGradient(colors = listOf(Color(0xFF1C2333), Color(0xFF171C26), Color(0xFF141922)))
    } else {
        Brush.verticalGradient(colors = listOf(Color(0xFFFFFFFF), Color(0xFFF8FAFC), Color(0xFFF4F6FA)))
    }

/** Crisp white enterprise panel with subtle ambient shadow and hairline border. */
@Composable
fun AgentPanel(
    modifier: Modifier = Modifier,
    padding: Dp = 14.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = 2.dp,
                shape = AgentCardShape,
                ambientColor = Color(0x0D0F172A),
                spotColor = Color(0x0D0F172A),
            )
            .clip(AgentCardShape)
            .background(AgentColors.Card)
            .border(1.dp, AgentColors.Border, AgentCardShape)
            .padding(padding),
        content = content,
    )
}

/** Static status text badge. */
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
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            maxLines = 1,
        )
    }
}

/** Pill status badge with colored dot (e.g. ● Online). */
@Composable
fun AgentStatusDotBadge(label: String, online: Boolean, modifier: Modifier = Modifier) {
    val bg = if (online) AgentColors.SuccessBg else AgentColors.DangerBg
    val fg = if (online) AgentColors.Success else AgentColors.Danger
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(fg))
        Text(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = fg, maxLines = 1)
    }
}

/** Circular ring gauge matching the mockup's System Health row. */
@Composable
fun AgentCircularGauge(
    label: String,
    valueText: String,
    percent: Float,
    color: Color,
    icon: ImageVector,
    modifier: Modifier = Modifier,
) {
    val sweep = (percent.coerceIn(0f, 1f)) * 360f
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(modifier = Modifier.size(54.dp), contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val stroke = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round)
                val inset = 3.dp.toPx()
                val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
                drawArc(
                    color = Color(0xFFE9EDF3),
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = stroke,
                )
                if (sweep > 0f) {
                    drawArc(
                        color = color,
                        startAngle = -90f,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = stroke,
                    )
                }
            }
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.height(5.dp))
        Text(
            "$label: $valueText",
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = AgentColors.Ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Crisp lightweight sparkline / area chart matching the mockup cards. */
@Composable
fun AgentSparkline(
    points: List<Float>,
    color: Color,
    modifier: Modifier = Modifier,
    height: Dp = 36.dp,
) {
    val data = if (points.size >= 2) points else listOf(0.15f, 0.25f, 0.2f, 0.35f, 0.3f, 0.45f, 0.38f)
    Canvas(modifier = modifier.fillMaxWidth().height(height)) {
        val maxVal = (data.maxOrNull() ?: 1f).coerceAtLeast(0.01f)
        val stepX = size.width / (data.size - 1).coerceAtLeast(1)
        val linePath = Path()
        val fillPath = Path()
        data.forEachIndexed { idx, v ->
            val x = idx * stepX
            val y = size.height - (v.coerceIn(0f, maxVal) / maxVal) * (size.height * 0.85f) - 2.dp.toPx()
            if (idx == 0) {
                linePath.moveTo(x, y)
                fillPath.moveTo(x, size.height)
                fillPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
        }
        fillPath.lineTo(size.width, size.height)
        fillPath.close()
        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(listOf(color.copy(alpha = 0.20f), color.copy(alpha = 0.02f))),
        )
        drawPath(path = linePath, color = color, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
    }
}

/** Page header row: bold title left, optional trailing action right. */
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
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold, fontSize = 21.sp),
            color = AgentColors.Ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (trailing != null) trailing()
    }
}

/** Slim progress bar. */
@Composable
fun AgentSlimBar(progress: Float, modifier: Modifier = Modifier, color: Color = AgentColors.Action) {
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

/** Small identity icon tile. */
@Composable
fun AgentIconTile(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    tint: Color = AgentColors.Action,
    backgroundColor: Color = AgentColors.ActionSoft,
    size: Dp = 34.dp,
    iconSize: Dp = 17.dp,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(8.dp))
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
fun agentTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = AgentColors.Card,
    unfocusedContainerColor = AgentColors.Card,
    focusedBorderColor = AgentColors.Action,
    unfocusedBorderColor = AgentColors.Border,
    cursorColor = AgentColors.Action,
    focusedLabelColor = AgentColors.Action,
    unfocusedLabelColor = AgentColors.TextSecondary,
)

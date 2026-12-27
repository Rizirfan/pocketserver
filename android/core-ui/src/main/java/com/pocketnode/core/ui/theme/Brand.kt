package com.pocketnode.core.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * POCK master-brand tokens (see logo/pock_brand_identity_app_implementation_guide.md).
 *
 * One geometric "O" ring (viewBox 0 0 100 100, ring r=32, stroke=14) shared by
 * every app in the suite; only the inner glyph changes per variant. Internal
 * identifiers (packages, storage folders, preference keys) intentionally keep
 * their legacy `pocketnode` names so existing installs/data keep working —
 * only the visible brand changed.
 */
object PockBrand {
    const val NAME = "POCK"

    val BluePrimary = Color(0xFF2563EB)
    val BlueDeep = Color(0xFF0A1A44)
    val White = Color(0xFFFFFFFF)
    val Black = Color(0xFF000000)
    val SurfaceDark = Color(0xFF09090B)
    val SurfaceLight = Color(0xFFF8FAFC)
    val BorderLight = Color(0xFFE2E8F0)
    val TextMuted = Color(0xFF64748B)

    /** Primary brand gradient, top-start -> bottom-end. */
    val gradient: Brush
        get() = Brush.linearGradient(colors = listOf(BluePrimary, BlueDeep))

    object Spacing {
        val xs = 8.dp
        val sm = 16.dp
        val md = 24.dp
        val lg = 32.dp
        val touchTarget = 48.dp
    }
}

enum class PockAppVariant(val displayName: String) {
    AGENT("Pock Agent"),
    CLIENT("Pock Client"),
    GALLERY("Pock Gallery"),
    MOVIE("Pock Reel"),
}

enum class PockLogoTheme { COLOR, MONO }

/**
 * Reusable POCK "O" mark. [theme] COLOR draws the blue-gradient tile with a
 * white mark; MONO draws only the mark in [tint] (or the ambient content
 * color). Geometry matches the guide SVG exactly (ring r=32, stroke=14 in a
 * 100x100 box, mark scaled to 72% of the tile).
 */
@Composable
fun PockLogo(
    variant: PockAppVariant,
    modifier: Modifier = Modifier,
    size: Dp = 64.dp,
    theme: PockLogoTheme = PockLogoTheme.COLOR,
    tint: Color = Color.Unspecified,
) {
    val monoColor = if (tint == Color.Unspecified) LocalContentColor.current else tint
    Canvas(modifier = modifier.size(size)) {
        val side = this.size.minDimension
        if (theme == PockLogoTheme.COLOR) {
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(PockBrand.BluePrimary, PockBrand.BlueDeep),
                    start = Offset(0f, 0f),
                    end = Offset(side, side),
                ),
                cornerRadius = CornerRadius(side * 0.22f, side * 0.22f),
            )
        }
        val fg = if (theme == PockLogoTheme.COLOR) PockBrand.White else monoColor
        val u = side * 0.72f / 100f
        val c = Offset(side / 2f, side / 2f)

        fun p(x: Float, y: Float) = Offset(c.x + (x - 50f) * u, c.y + (y - 50f) * u)

        // Base O ring (shared by every variant).
        drawCircle(color = fg, radius = 32f * u, center = c, style = Stroke(width = 14f * u))

        when (variant) {
            PockAppVariant.AGENT -> {
                val sparkle = Path().apply {
                    moveTo(p(50f, 34f).x, p(50f, 34f).y)
                    cubicTo(p(50f, 44f).x, p(50f, 44f).y, p(56f, 50f).x, p(56f, 50f).y, p(66f, 50f).x, p(66f, 50f).y)
                    cubicTo(p(56f, 50f).x, p(56f, 50f).y, p(50f, 56f).x, p(50f, 56f).y, p(50f, 66f).x, p(50f, 66f).y)
                    cubicTo(p(50f, 56f).x, p(50f, 56f).y, p(44f, 50f).x, p(44f, 50f).y, p(34f, 50f).x, p(34f, 50f).y)
                    cubicTo(p(44f, 50f).x, p(44f, 50f).y, p(50f, 44f).x, p(50f, 44f).y, p(50f, 34f).x, p(50f, 34f).y)
                    close()
                }
                drawPath(sparkle, color = fg)
            }
            PockAppVariant.CLIENT -> {
                val hub = p(40f, 50f)
                drawLine(fg, hub, p(58f, 40f), strokeWidth = 4f * u, cap = StrokeCap.Round)
                drawLine(fg, hub, p(58f, 60f), strokeWidth = 4f * u, cap = StrokeCap.Round)
                for (node in listOf(hub, p(58f, 40f), p(58f, 60f))) {
                    drawCircle(color = fg, radius = 5f * u, center = node)
                }
            }
            PockAppVariant.GALLERY -> {
                // Dashed aperture ring (dash 10 gap 4 on r=14) drawn as 6 arc segments.
                val r = 14f * u
                for (i in 0 until 6) {
                    drawArc(
                        color = fg,
                        startAngle = -90f + i * 60f + 10f,
                        sweepAngle = 40f,
                        useCenter = false,
                        topLeft = Offset(c.x - r, c.y - r),
                        size = Size(2 * r, 2 * r),
                        style = Stroke(width = 3f * u, cap = StrokeCap.Round),
                    )
                }
            }
            PockAppVariant.MOVIE -> {
                val tri = Path().apply {
                    moveTo(p(44f, 38f).x, p(44f, 38f).y)
                    lineTo(p(64f, 50f).x, p(64f, 50f).y)
                    lineTo(p(44f, 62f).x, p(44f, 62f).y)
                    close()
                }
                drawPath(tri, color = fg)
                drawPath(tri, color = fg, style = Stroke(width = 3f * u, join = StrokeJoin.Round))
            }
        }
    }
}

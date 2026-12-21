package com.dparadox.vaultx.ui.theme

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

val LocalLiquidGlass = staticCompositionLocalOf { false }

/**
 * Full-app ambient liquid aurora backdrop matching Vault X design tokens:
 * 3 soft radial light orbs (primary blue, violet, sky) drifting slowly over 26s / 32s / 38s.
 */
@Composable
fun LiquidGlassBackdrop(
    enabled: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val bg = MaterialTheme.colorScheme.background
    val glass = LocalVxGlass.current
    val primary = MaterialTheme.colorScheme.primary
    // Ambient orbs follow the UI style identity, in light and dark alike.
    val (orb2, orb3) = when (LocalUiStyle.current) {
        UiStyle.PURPLE_DARK -> Color(0xFFF2B8D8) to Color(0xFF9B7BFF)
        UiStyle.CYAN_PRO -> Color(0xFF3EC6B8) to Color(0xFF2BD4F0)
        UiStyle.DUAL_PANE -> Color(0xFFFFC24B) to Color(0xFF6EA8FF)
        UiStyle.MARIN -> Color(0xFFFFB3CC) to Color(0xFFFFC98A)
        UiStyle.MAIN -> VxColor.Violet to VxColor.Sky
    }

    Box(modifier = modifier.fillMaxSize().background(bg)) {
        if (enabled && glass.blobAlpha > 0f) {
            val transition = rememberInfiniteTransition(label = "vx_ambient_blobs")
            val a1 = transition.animateFloat(
                initialValue = 0f,
                targetValue = (2.0 * PI).toFloat(),
                animationSpec = infiniteRepeatable(tween(26000, easing = LinearEasing), RepeatMode.Restart),
                label = "blob1"
            )
            val a2 = transition.animateFloat(
                initialValue = 0f,
                targetValue = (2.0 * PI).toFloat(),
                animationSpec = infiniteRepeatable(tween(32000, easing = LinearEasing), RepeatMode.Restart),
                label = "blob2"
            )
            val a3 = transition.animateFloat(
                initialValue = 0f,
                targetValue = (2.0 * PI).toFloat(),
                animationSpec = infiniteRepeatable(tween(38000, easing = LinearEasing), RepeatMode.Restart),
                label = "blob3"
            )
            // Quantize the drift: reading the raw animated values in the draw
            // phase redrew three full-screen radial gradients every frame,
            // behind every scrolling list. The orbs move so slowly that
            // ~8 steps/sec looks identical but frees the GPU for scrolling.
            val t1 by remember { derivedStateOf { (a1.value * 24f).toInt() / 24f } }
            val t2 by remember { derivedStateOf { (a2.value * 24f).toInt() / 24f } }
            val t3 by remember { derivedStateOf { (a3.value * 24f).toInt() / 24f } }

            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val baseRadius = maxOf(w, h) * 0.56f
                val a = glass.blobAlpha

                val c1 = Offset(w * (0.18f + 0.16f * cos(t1)), h * (0.12f + 0.10f * sin(t1)))
                val c2 = Offset(w * (0.86f + 0.14f * sin(t2)), h * (0.42f + 0.14f * cos(t2)))
                val c3 = Offset(w * (0.28f + 0.18f * sin(t3)), h * (0.86f + 0.10f * cos(t3)))

                drawCircle(
                    brush = Brush.radialGradient(listOf(primary.copy(alpha = a), Color.Transparent), center = c1, radius = baseRadius),
                    radius = baseRadius,
                    center = c1
                )
                drawCircle(
                    brush = Brush.radialGradient(listOf(orb2.copy(alpha = a * 0.88f), Color.Transparent), center = c2, radius = baseRadius * 0.92f),
                    radius = baseRadius * 0.92f,
                    center = c2
                )
                drawCircle(
                    brush = Brush.radialGradient(listOf(orb3.copy(alpha = a * 0.78f), Color.Transparent), center = c3, radius = baseRadius * 0.86f),
                    radius = baseRadius * 0.86f,
                    center = c3
                )
            }
        }
        content()
    }
}

/**
 * Frosted Liquid Glass surface: translucent fill, 1dp outer hairline, 1dp inner top specular highlight.
 * Falls back cleanly to solid surfaceContainer when Liquid Glass is off.
 */
fun Modifier.liquidGlassSurface(
    shape: Shape,
    elevated: Boolean = false
): Modifier = composed {
    val enabled = LocalLiquidGlass.current
    val cs = MaterialTheme.colorScheme
    val glass = LocalVxGlass.current
    if (!enabled) {
        return@composed this
            .clip(shape)
            .background(cs.surfaceContainer)
            .border(1.dp, cs.outlineVariant, shape)
    }

    val fill = if (elevated) glass.bgStrong else glass.bg
    this
        .clip(shape)
        .background(fill)
        .border(
            width = 1.dp,
            brush = Brush.verticalGradient(
                colors = listOf(glass.highlight, glass.border, glass.border)
            ),
            shape = shape
        )
}

/**
 * Hero card surface, styled per UI identity (same content, different face):
 * Main keeps the blue-to-violet gradient; Purple is a deep lavender-glow panel
 * with pink ambient light and rings; Cyan is a navy/teal panel with a cyan edge
 * bar and scan lines; Dual is a neutral gray panel with a blue accent bar, a
 * center split line and an amber folder motif. Light appearances use soft
 * tinted panels (hero text switches via heroForeground), AMOLED goes near-black.
 * The sweeping shine runs only while Liquid Glass is on.
 */
fun Modifier.heroCardSurface(shape: Shape): Modifier = composed {
    val enabled = LocalLiquidGlass.current
    val style = LocalUiStyle.current
    val dark = LocalVxDark.current
    val amoled = LocalVxAmoled.current
    val transition = rememberInfiniteTransition(label = "vx_hero_shine")
    val shineAnim = transition.animateFloat(
        initialValue = -0.6f,
        targetValue = 1.8f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 7000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shine"
    )
    // Quantized so the hero card does not redraw every frame while lists scroll.
    val shinePos by remember { derivedStateOf { (shineAnim.value * 60f).toInt() / 60f } }

    val gradient = when (style) {
        UiStyle.PURPLE_DARK -> when {
            amoled -> listOf(Color(0xFF241A3D), Color(0xFF150F26), Color(0xFF07050D))
            dark -> listOf(Color(0xFF5B4396), Color(0xFF3D2C66), Color(0xFF2A2145))
            else -> listOf(Color(0xFFE9E2FF), Color(0xFFF3E8FB), Color(0xFFF9E3F0))
        }
        UiStyle.CYAN_PRO -> when {
            amoled -> listOf(Color(0xFF07303E), Color(0xFF041A24), Color(0xFF01070B))
            dark -> listOf(Color(0xFF0E4A5C), Color(0xFF0B3547), Color(0xFF08222E))
            else -> listOf(Color(0xFFD8F4FB), Color(0xFFE6F8FC), Color(0xFFD2F2EC))
        }
        UiStyle.DUAL_PANE -> when {
            amoled -> listOf(Color(0xFF14181F), Color(0xFF0B0D11), Color(0xFF000000))
            dark -> listOf(Color(0xFF2E3542), Color(0xFF232830), Color(0xFF1A1E25))
            else -> listOf(Color(0xFFEFF2F6), Color(0xFFE8EBEF), Color(0xFFDFE6F2))
        }
        UiStyle.MARIN -> when {
            amoled -> listOf(Color(0xFF4A1530), Color(0xFF2A0E1E), Color(0xFF0D0409))
            dark -> listOf(Color(0xFF9E2A5C), Color(0xFF6E2447), Color(0xFF472A3C))
            else -> listOf(Color(0xFFFFD9E8), Color(0xFFFFE7D6), Color(0xFFFFF0F5))
        }
        UiStyle.MAIN -> listOf(VxColor.Primary, VxColor.HeroMid, VxColor.Violet)
    }
    val rim = when (style) {
        UiStyle.PURPLE_DARK -> if (dark) Color(0xFFCDBDFF).copy(alpha = 0.45f) else Color(0xFF6B4FD8).copy(alpha = 0.30f)
        UiStyle.CYAN_PRO -> if (dark) Color(0xFF2BD4F0).copy(alpha = 0.50f) else Color(0xFF0782A0).copy(alpha = 0.35f)
        UiStyle.DUAL_PANE -> if (dark) Color.White.copy(alpha = 0.16f) else Color(0xFF1D2026).copy(alpha = 0.14f)
        UiStyle.MARIN -> if (dark) Color(0xFFFFB3CC).copy(alpha = 0.50f) else Color(0xFFE91E7A).copy(alpha = 0.32f)
        UiStyle.MAIN -> Color.White.copy(alpha = 0.38f)
    }

    this
        .clip(shape)
        .background(Brush.linearGradient(colors = gradient))
        .drawWithContent {
            val w = size.width
            val h = size.height
            when (style) {
                UiStyle.PURPLE_DARK -> {
                    // Lavender glow top-right, pink ambient bottom-left, soft rings
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color(0xFFCDBDFF).copy(alpha = if (dark) 0.42f else 0.55f), Color.Transparent),
                            center = Offset(w * 0.92f, h * 0.05f), radius = w * 0.62f
                        ),
                        radius = w * 0.62f, center = Offset(w * 0.92f, h * 0.05f)
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color(0xFFF2B8D8).copy(alpha = if (dark) 0.34f else 0.45f), Color.Transparent),
                            center = Offset(w * 0.06f, h * 0.98f), radius = w * 0.58f
                        ),
                        radius = w * 0.58f, center = Offset(w * 0.06f, h * 0.98f)
                    )
                    val ringColor = if (dark) Color.White.copy(alpha = 0.07f) else Color(0xFF6B4FD8).copy(alpha = 0.09f)
                    listOf(0.30f, 0.22f, 0.14f).forEach { f ->
                        drawCircle(
                            color = ringColor,
                            radius = w * f,
                            center = Offset(w * 0.98f, h * 0.02f),
                            style = Stroke(width = 1.5.dp.toPx())
                        )
                    }
                }
                UiStyle.CYAN_PRO -> {
                    // Cyan edge bar on the left, faint scan lines, corner tick
                    drawRect(
                        brush = Brush.verticalGradient(listOf(Color(0xFF38E1FF), Color(0xFF0B7A6E))),
                        topLeft = Offset.Zero, size = Size(5.dp.toPx(), h)
                    )
                    val line = if (dark) Color(0xFF2BD4F0).copy(alpha = 0.06f) else Color(0xFF0782A0).copy(alpha = 0.07f)
                    var y = h * 0.12f
                    while (y < h * 0.42f) {
                        drawLine(line, Offset(w * 0.55f, y), Offset(w, y), strokeWidth = 1.dp.toPx())
                        y += 14.dp.toPx()
                    }
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color(0xFF2BD4F0).copy(alpha = if (dark) 0.30f else 0.35f), Color.Transparent),
                            center = Offset(w * 0.95f, h * 0.0f), radius = w * 0.55f
                        ),
                        radius = w * 0.55f, center = Offset(w * 0.95f, h * 0.0f)
                    )
                }
                UiStyle.DUAL_PANE -> {
                    // Blue accent bar on top + a small two-pane outline motif tucked into the
                    // top-right corner. Decoration stays in the corner, faint and behind the
                    // content, so it can never sit over buttons or text (the old filled amber
                    // folder at bottom-right showed through the translucent Share button).
                    drawRect(
                        brush = Brush.horizontalGradient(listOf(Color(0xFF6EA8FF), Color(0xFF2F6BDB))),
                        topLeft = Offset.Zero, size = Size(w, 5.dp.toPx())
                    )
                    val motif = (if (dark) Color(0xFFFFC24B) else Color(0xFFB97E10))
                        .copy(alpha = if (dark) 0.08f else 0.10f)
                    val pw = 24.dp.toPx()
                    val ph = 16.dp.toPx()
                    val px = w - pw * 2 - 16.dp.toPx()
                    val py = 14.dp.toPx()
                    // left pane outline
                    drawRoundRect(
                        color = motif, topLeft = Offset(px, py), size = Size(pw, ph),
                        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                        style = Stroke(width = 1.dp.toPx())
                    )
                    // right pane outline, amber like the folder icons
                    drawRoundRect(
                        color = motif, topLeft = Offset(px + pw + 4.dp.toPx(), py), size = Size(pw, ph),
                        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                }
                UiStyle.MARIN -> {
                    // Soft pink/peach glow with faint bubble rings, sticker-like
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color(0xFFFF8FB6).copy(alpha = if (dark) 0.40f else 0.45f), Color.Transparent),
                            center = Offset(w * 0.94f, h * 0.02f), radius = w * 0.60f
                        ),
                        radius = w * 0.60f, center = Offset(w * 0.94f, h * 0.02f)
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color(0xFFFFC98A).copy(alpha = if (dark) 0.30f else 0.40f), Color.Transparent),
                            center = Offset(w * 0.04f, h * 0.98f), radius = w * 0.55f
                        ),
                        radius = w * 0.55f, center = Offset(w * 0.04f, h * 0.98f)
                    )
                    val bubble = if (dark) Color.White.copy(alpha = 0.10f) else Color(0xFFE91E7A).copy(alpha = 0.12f)
                    listOf(0.10f, 0.07f, 0.045f).forEach { f ->
                        drawCircle(
                            color = bubble,
                            radius = w * f,
                            center = Offset(w * 0.90f, h * 0.16f),
                            style = Stroke(width = 1.5.dp.toPx())
                        )
                    }
                }
                UiStyle.MAIN -> {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color.White.copy(alpha = 0.24f), Color.Transparent),
                            center = Offset(w * 0.92f, h * 0.08f), radius = w * 0.65f
                        ),
                        radius = w * 0.65f, center = Offset(w * 0.92f, h * 0.08f)
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(VxColor.Violet.copy(alpha = 0.42f), Color.Transparent),
                            center = Offset(w * 0.10f, h * 0.95f), radius = w * 0.65f
                        ),
                        radius = w * 0.65f, center = Offset(w * 0.10f, h * 0.95f)
                    )
                }
            }
            drawContent()
            if (enabled) {
                val x = w * shinePos
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.Transparent,
                            (when {
                                dark || style == UiStyle.MAIN -> Color.White
                                style == UiStyle.CYAN_PRO -> Color(0xFF0782A0)
                                style == UiStyle.DUAL_PANE -> Color(0xFF2F6BDB)
                                style == UiStyle.MARIN -> Color(0xFFE91E7A)
                                else -> Color(0xFF6B4FD8)
                            }).copy(alpha = 0.16f),
                            Color.Transparent
                        ),
                        start = Offset(x - w * 0.28f, 0f),
                        end = Offset(x + w * 0.28f, h)
                    )
                )
            }
        }
        .border(
            width = 1.dp,
            brush = Brush.verticalGradient(colors = listOf(rim, rim.copy(alpha = rim.alpha * 0.5f))),
            shape = shape
        )
}

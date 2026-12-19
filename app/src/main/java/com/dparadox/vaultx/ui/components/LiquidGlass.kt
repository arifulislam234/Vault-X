package com.dparadox.vaultx.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.dparadox.vaultx.ui.theme.LocalLiquidGlass
import com.dparadox.vaultx.ui.theme.LocalVxDark
import com.dparadox.vaultx.ui.theme.LocalVxGlass

/**
 * Translucent glass surface with a subtle animated specular sheen and luminous rim border.
 * Uses the per-style glass tokens, so it tints correctly in every UI style and
 * appearance. Falls back to the standard solid card styling when Liquid Glass is off.
 */
fun Modifier.liquidGlassSurface(shape: Shape): Modifier = composed {
    val enabled = LocalLiquidGlass.current
    val cs = MaterialTheme.colorScheme
    if (!enabled) {
        return@composed this
            .clip(shape)
            .background(cs.surfaceContainer)
            .border(1.dp, cs.outlineVariant, shape)
    }

    val glass = LocalVxGlass.current
    val dark = LocalVxDark.current
    val transition = rememberInfiniteTransition(label = "liquid_glass_sheen")
    val sheenAnim = transition.animateFloat(
        initialValue = -0.35f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 5200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "sheen_pos",
    )
    // Quantized: every glass card animating every frame killed list scrolling.
    val sheen by remember { derivedStateOf { (sheenAnim.value * 40f).toInt() / 40f } }

    val glassFill = Brush.linearGradient(
        colors = listOf(glass.bg, glass.bgStrong, glass.bg)
    )
    val glassBorder = Brush.linearGradient(
        colors = listOf(
            glass.highlight,
            cs.primary.copy(alpha = 0.28f),
            glass.border,
        )
    )

    this
        .clip(shape)
        .background(glassFill)
        .drawWithContent {
            drawContent()
            val x = size.width * sheen
            val sweep = Brush.linearGradient(
                colors = listOf(
                    Color.Transparent,
                    (if (dark) Color.White else cs.primary).copy(alpha = 0.10f),
                    Color.Transparent,
                ),
                start = Offset(x - size.width * 0.35f, 0f),
                end = Offset(x + size.width * 0.35f, size.height),
            )
            drawRect(brush = sweep)
        }
        .border(1.dp, glassBorder, shape)
}

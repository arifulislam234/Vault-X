package com.dparadox.vaultx.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dparadox.vaultx.ui.theme.*

/** Set by the main scaffold in styles that have a navigation drawer. */
val LocalOpenDrawer = staticCompositionLocalOf<(() -> Unit)?> { null }

/**
 * Vault X logo mark. Tile, both X strokes and rim follow the active UI style
 * and appearance, so the logo recolors with the theme everywhere it appears.
 */
@Composable
fun VxLogoMark(size: Dp = 40.dp, modifier: Modifier = Modifier) {
    val style = LocalUiStyle.current
    val dark = LocalVxDark.current
    val amoled = LocalVxAmoled.current
    // tile gradient, main stroke gradient, cross stroke gradient, rim
    val (tile, mainStroke, crossStroke, rim) = when (style) {
        UiStyle.PURPLE_DARK -> when {
            amoled -> LogoColors(listOf(Color(0xFF0B0614), Color(0xFF1B0F33)), listOf(Color(0xFFE9E2FF), Color(0xFF9B7BFF)), listOf(Color(0xFFFFC7E3), Color(0xFFF06BA8)), Color(0xFF9B7BFF))
            dark -> LogoColors(listOf(Color(0xFF241447), Color(0xFF120A2E)), listOf(Color(0xFFE9E2FF), Color(0xFF9B7BFF)), listOf(Color(0xFFFFC7E3), Color(0xFFF06BA8)), Color(0xFFB79CFF))
            else -> LogoColors(listOf(Color(0xFFF3EFFF), Color(0xFFE0D4FF)), listOf(Color(0xFF7C4DFF), Color(0xFF4A1FB8)), listOf(Color(0xFFE91E8C), Color(0xFFB30F66)), Color(0xFF7C4DFF))
        }
        UiStyle.CYAN_PRO -> when {
            amoled -> LogoColors(listOf(Color(0xFF00090C), Color(0xFF03222B)), listOf(Color(0xFF7DEBFF), Color(0xFF0FB5D8)), listOf(Color(0xFF9FF5E2), Color(0xFF12B886)), Color(0xFF0FB5D8))
            dark -> LogoColors(listOf(Color(0xFF0A2E3D), Color(0xFF04141C)), listOf(Color(0xFF7DEBFF), Color(0xFF0FB5D8)), listOf(Color(0xFF9FF5E2), Color(0xFF12B886)), Color(0xFF2BD4F0))
            else -> LogoColors(listOf(Color(0xFFE6FAFF), Color(0xFFC4F0FA)), listOf(Color(0xFF0091B8), Color(0xFF005F7A)), listOf(Color(0xFF0B9E7E), Color(0xFF066B54)), Color(0xFF0091B8))
        }
        UiStyle.DUAL_PANE -> when {
            amoled -> LogoColors(listOf(Color(0xFF050505), Color(0xFF14161A)), listOf(Color(0xFFFFD98A), Color(0xFFF5A623)), listOf(Color(0xFF8FB8FF), Color(0xFF2F7BFF)), Color(0xFFF5A623))
            dark -> LogoColors(listOf(Color(0xFF2A2E36), Color(0xFF171A20)), listOf(Color(0xFFFFD98A), Color(0xFFF5A623)), listOf(Color(0xFF8FB8FF), Color(0xFF2F7BFF)), Color(0xFFF5A623))
            else -> LogoColors(listOf(Color(0xFFFFF6E0), Color(0xFFFFE9B8)), listOf(Color(0xFFD98A00), Color(0xFF9A5F00)), listOf(Color(0xFF2F7BFF), Color(0xFF1447D6)), Color(0xFFD98A00))
        }
        UiStyle.MARIN -> when {
            amoled -> LogoColors(listOf(Color(0xFF1A0812), Color(0xFF2E0F20)), listOf(Color(0xFFFFD9E8), Color(0xFFFF6FA5)), listOf(Color(0xFFFFE7D6), Color(0xFFFF9E57)), Color(0xFFFF6FA5))
            dark -> LogoColors(listOf(Color(0xFF4A1530), Color(0xFF2A0E1E)), listOf(Color(0xFFFFD9E8), Color(0xFFFF6FA5)), listOf(Color(0xFFFFE7D6), Color(0xFFFF9E57)), Color(0xFFFF8FB6))
            else -> LogoColors(listOf(Color(0xFFFFE3EE), Color(0xFFFFC7DC)), listOf(Color(0xFFE91E7A), Color(0xFFB30F5C)), listOf(Color(0xFFFF8A3D), Color(0xFFE05E00)), Color(0xFFE91E7A))
        }
        UiStyle.MAIN -> when {
            amoled -> LogoColors(listOf(Color(0xFF000000), VxColor.Navy), listOf(VxColor.Teal, VxColor.Emerald), listOf(Color.White, Color(0xFFD7F5EE)), VxColor.Teal)
            dark -> LogoColors(listOf(VxColor.Navy2, VxColor.Navy), listOf(VxColor.Teal, VxColor.Emerald), listOf(Color.White, Color(0xFFD7F5EE)), VxColor.Teal)
            else -> LogoColors(listOf(VxColor.Navy2, VxColor.Navy), listOf(VxColor.Teal, VxColor.Emerald), listOf(Color.White, Color(0xFFD7F5EE)), VxColor.Teal)
        }
    }
    val radius = size * 0.30f
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(radius))
            .background(Brush.linearGradient(tile))
            .border(1.dp, rim.copy(alpha = 0.55f), RoundedCornerShape(radius)),
        contentAlignment = Alignment.Center
    ) {
        // Vault-door wheel matching the launcher icon: ring, X spokes, gold hub + keyhole.
        Canvas(Modifier.size(size * 0.72f)) {
            val c = Offset(this.size.width / 2f, this.size.height / 2f)
            val radius = this.size.minDimension / 2f
            val ringW = radius * 0.20f
            drawCircle(
                brush = Brush.linearGradient(mainStroke),
                radius = radius - ringW / 2f,
                center = c,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = ringW)
            )
            val spokeW = radius * 0.13f
            val inner = radius - ringW
            listOf(45f, 135f, 225f, 315f).forEach { deg ->
                val rad = Math.toRadians(deg.toDouble())
                val end = Offset(
                    c.x + (kotlin.math.cos(rad) * inner).toFloat(),
                    c.y + (kotlin.math.sin(rad) * inner).toFloat()
                )
                drawLine(
                    brush = Brush.linearGradient(crossStroke),
                    start = c, end = end, strokeWidth = spokeW, cap = StrokeCap.Round
                )
                drawCircle(color = VxColor.Gold, radius = radius * 0.075f, center = end)
            }
            val hub = radius * 0.30f
            drawCircle(color = VxColor.Gold, radius = hub, center = c)
            // Keyhole
            drawCircle(color = VxColor.Navy, radius = hub * 0.42f, center = Offset(c.x, c.y - hub * 0.28f))
            drawLine(
                color = VxColor.Navy,
                start = Offset(c.x, c.y - hub * 0.1f),
                end = Offset(c.x, c.y + hub * 0.62f),
                strokeWidth = hub * 0.72f, cap = StrokeCap.Round
            )
        }
    }
}

private data class LogoColors(
    val tile: List<Color>,
    val mainStroke: List<Color>,
    val crossStroke: List<Color>,
    val rim: Color
)

/** Floating Liquid Glass top app bar matching the Vault X prototype. */
@Composable
fun VxTopAppBar(
    subtitle: String = "Your Files. Your Cloud.",
    onSearch: (() -> Unit)? = null,
    onSettings: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val style = LocalUiStyle.current
    val alt = style != UiStyle.MAIN
    val openDrawer = LocalOpenDrawer.current
    val shape = RoundedCornerShape(when (style) {
        UiStyle.DUAL_PANE -> 10.dp
        UiStyle.CYAN_PRO -> 14.dp
        UiStyle.PURPLE_DARK -> 20.dp
        UiStyle.MARIN -> 26.dp
        UiStyle.MAIN -> VxRadius.Card
    })
    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = VxSpace.md, vertical = VxSpace.sm)
            .heightIn(min = 64.dp)
            .then(if (alt && LocalVxDark.current) Modifier else Modifier.shadow(elevation = if (alt) 4.dp else 10.dp, shape = shape, ambientColor = Color(0x281B2A5C), spotColor = Color(0x281B2A5C)))
            .liquidGlassSurface(shape = shape, elevated = true)
            .padding(horizontal = VxSpace.md, vertical = VxSpace.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (alt && openDrawer != null) {
            IconButton(onClick = openDrawer) {
                Icon(Icons.Rounded.Menu, contentDescription = "Menu", tint = MaterialTheme.colorScheme.onSurface)
            }
        }
        if (style == UiStyle.MARIN) MarinFace(MarinFaces.happy, size = 44.dp) else VxLogoMark(size = 40.dp)
        Spacer(Modifier.width(VxSpace.md))
        Column(Modifier.weight(1f)) {
            Text(
                "Vault X",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (onSearch != null) {
            IconButton(onClick = onSearch) {
                Icon(Icons.Rounded.Search, contentDescription = "Search", tint = MaterialTheme.colorScheme.onSurface)
            }
        }
        if (onSettings != null) {
            IconButton(onClick = onSettings) {
                Icon(Icons.Rounded.Settings, contentDescription = "Settings", tint = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

/** Large screen title with optional subtitle and trailing actions. */
@Composable
fun VxHeader(title: String, subtitle: String? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = VxSpace.screen, end = VxSpace.sm, top = VxSpace.lg, bottom = VxSpace.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            subtitle?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        actions()
    }
}

@Composable
fun VxSectionLabel(text: String, modifier: Modifier = Modifier, trailing: @Composable (() -> Unit)? = null) {
    Row(
        modifier.fillMaxWidth().padding(top = VxSpace.xl, bottom = VxSpace.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (LocalUiStyle.current == UiStyle.MARIN) {
            MarinFace(MarinFaces.forLabel(text), size = 26.dp)
            Spacer(Modifier.width(VxSpace.sm))
        }
        Text(
            text.uppercase(),
            style = VxOverline,
            color = if (LocalUiStyle.current != UiStyle.MAIN) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        trailing?.invoke()
    }
}

/** Liquid Glass surface card with 24dp radius and specular rim. */
@Composable
fun VxCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    padding: Dp = VxSpace.lg,
    content: @Composable ColumnScope.() -> Unit
) {
    val style = LocalUiStyle.current
    val alt = style != UiStyle.MAIN
    val shape = RoundedCornerShape(when (style) {
        UiStyle.DUAL_PANE -> 10.dp
        UiStyle.CYAN_PRO -> 14.dp
        UiStyle.PURPLE_DARK -> 20.dp
        UiStyle.MARIN -> 26.dp
        UiStyle.MAIN -> VxRadius.Card
    })
    Column(
        modifier
            .then(if (alt && LocalVxDark.current) Modifier else Modifier.shadow(elevation = if (alt) 3.dp else 6.dp, shape = shape, ambientColor = Color(0x181B2A5C), spotColor = Color(0x181B2A5C)))
            .liquidGlassSurface(shape = shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(padding),
        content = content
    )
}

/** Glossy category/feature badge (140-deg gradient, white icon, 1dp inner top highlight). */
@Composable
fun VxBadge(
    icon: ImageVector,
    lightColor: Color,
    baseColor: Color,
    size: Dp = 44.dp,
    modifier: Modifier = Modifier
) {
    val style = LocalUiStyle.current
    val alt = style != UiStyle.MAIN
    val shape = when (style) {
        UiStyle.DUAL_PANE -> RoundedCornerShape(size * 0.18f)
        UiStyle.PURPLE_DARK -> CircleShape
        UiStyle.CYAN_PRO -> RoundedCornerShape(size * 0.28f)
        UiStyle.MARIN -> CircleShape
        UiStyle.MAIN -> RoundedCornerShape(size * 0.32f)
    }
    Box(
        modifier = modifier
            .size(size)
            .then(if (alt) Modifier else Modifier.shadow(elevation = 8.dp, shape = shape, ambientColor = baseColor.copy(alpha = 0.45f), spotColor = baseColor.copy(alpha = 0.45f)))
            .clip(shape)
            .background(
                if (alt) Brush.linearGradient(colors = listOf(baseColor.copy(alpha = 0.34f), baseColor.copy(alpha = 0.20f)))
                else Brush.linearGradient(colors = listOf(lightColor, baseColor))
            )
            .border(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    listOf(
                        if (LocalVxDark.current) Color.White.copy(alpha = 0.45f)
                        else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
                        Color.Transparent
                    )
                ),
                shape = shape
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon, contentDescription = null,
            tint = when {
                !alt -> Color.White
                LocalVxDark.current -> lerp(baseColor, Color.White, 0.45f)
                else -> lerp(baseColor, Color.Black, 0.22f)
            },
            modifier = Modifier.size(size * 0.52f)
        )
    }
}

/** Rounded glossy icon tile used in lists and shortcuts. */
@Composable
fun VxIconTile(icon: ImageVector, tint: Color = MaterialTheme.colorScheme.primary, size: Dp = 42.dp) {
    val lightStop = lerp(tint, Color.White, 0.38f)
    VxBadge(icon = icon, lightColor = lightStop, baseColor = tint, size = size)
}

/** Standard 64dp list row: glossy icon badge, title, supporting text, trailing slot. */
@Composable
fun VxListRow(
    icon: ImageVector,
    title: String,
    supporting: String? = null,
    tint: Color = MaterialTheme.colorScheme.primary,
    onClick: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = VxSpace.md, vertical = VxSpace.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (LocalUiStyle.current == UiStyle.MARIN) {
            MarinFace(MarinFaces.forLabel(title), size = 44.dp)
        } else {
            VxIconTile(icon, tint, size = 42.dp)
        }
        Spacer(Modifier.width(VxSpace.md))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = if (LocalUiStyle.current == UiStyle.MARIN) 2 else 1, overflow = TextOverflow.Ellipsis)
            supporting?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(VxSpace.sm)); trailing()
        } else if (onClick != null && LocalUiStyle.current != UiStyle.MAIN) {
            Spacer(Modifier.width(VxSpace.sm))
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Hero card; shape, glow and surface follow the UI style identity. */
@Composable
fun VxHeroCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val style = LocalUiStyle.current
    val shape = RoundedCornerShape(
        when (style) {
            UiStyle.DUAL_PANE -> 12.dp
            UiStyle.CYAN_PRO -> 16.dp
            UiStyle.PURPLE_DARK -> 30.dp
            UiStyle.MARIN -> 34.dp
            UiStyle.MAIN -> VxRadius.Hero
        }
    )
    val glow = when (style) {
        UiStyle.DUAL_PANE -> Color(0xFF2F6BDB)
        UiStyle.CYAN_PRO -> Color(0xFF0FB5D8)
        UiStyle.PURPLE_DARK -> Color(0xFF9B7BFF)
        UiStyle.MARIN -> Color(0xFFFF6FA5)
        UiStyle.MAIN -> VxColor.Primary
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = if (style == UiStyle.DUAL_PANE) 8.dp else 16.dp,
                shape = shape,
                ambientColor = glow.copy(alpha = 0.45f),
                spotColor = glow.copy(alpha = 0.50f)
            )
            .heroCardSurface(shape)
            .padding(VxSpace.xl),
        content = content
    )
}

/** Solid white button for primary action inside a Hero card. */
@Composable
fun VxHeroSolidButton(
    text: String,
    icon: ImageVector? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    stacked: Boolean = false
) {
    val style = LocalUiStyle.current
    val lightAlt = style != UiStyle.MAIN && !LocalVxDark.current
    val shape = RoundedCornerShape(
        when (style) {
            UiStyle.DUAL_PANE -> 10.dp
            UiStyle.CYAN_PRO -> 12.dp
            UiStyle.PURPLE_DARK -> 18.dp
            UiStyle.MARIN -> 22.dp
        UiStyle.MAIN -> VxRadius.Button
        }
    )
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = if (stacked) 68.dp else 48.dp),
        shape = shape,
        color = if (lightAlt) when (style) {
            UiStyle.DUAL_PANE -> Color(0xFF2F6BDB)
            UiStyle.CYAN_PRO -> Color(0xFF0782A0)
            UiStyle.MARIN -> Color(0xFFE91E7A)
            else -> Color(0xFF6B4FD8)
        } else Color.White,
        contentColor = if (lightAlt) Color.White else when (style) {
            UiStyle.DUAL_PANE -> Color(0xFF2A3444)
            UiStyle.CYAN_PRO -> Color(0xFF075E73)
            UiStyle.PURPLE_DARK -> Color(0xFF3A2B63)
            UiStyle.MARIN -> Color(0xFF8A1048)
            UiStyle.MAIN -> VxColor.PrimaryDeep
        }
    ) {
        if (stacked) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (style == UiStyle.MARIN) { MarinFace(MarinFaces.forLabel(text), size = 34.dp); Spacer(Modifier.height(4.dp)) }
                else icon?.let { Icon(it, null, Modifier.size(20.dp)); Spacer(Modifier.height(4.dp)) }
                Text(text, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            }
        } else {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (style == UiStyle.MARIN) { MarinFace(MarinFaces.forLabel(text), size = 30.dp); Spacer(Modifier.width(8.dp)) }
                else icon?.let { Icon(it, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }
                Text(text, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Translucent glass button for secondary action inside a Hero card. */
@Composable
fun VxHeroGlassButton(
    text: String,
    icon: ImageVector? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    stacked: Boolean = false
) {
    val style = LocalUiStyle.current
    val fg = heroForeground()
    val shape = RoundedCornerShape(
        when (style) {
            UiStyle.DUAL_PANE -> 10.dp
            UiStyle.CYAN_PRO -> 12.dp
            UiStyle.PURPLE_DARK -> 18.dp
            UiStyle.MARIN -> 22.dp
        UiStyle.MAIN -> VxRadius.Button
        }
    )
    Surface(
        onClick = onClick,
        modifier = modifier
            .heightIn(min = if (stacked) 68.dp else 48.dp)
            .border(1.dp, fg.copy(alpha = 0.30f), shape),
        shape = shape,
        color = fg.copy(alpha = 0.14f),
        contentColor = fg
    ) {
        if (stacked) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (style == UiStyle.MARIN) { MarinFace(MarinFaces.forLabel(text), size = 34.dp); Spacer(Modifier.height(4.dp)) }
                else icon?.let { Icon(it, null, Modifier.size(20.dp)); Spacer(Modifier.height(4.dp)) }
                Text(text, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            }
        } else {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (style == UiStyle.MARIN) { MarinFace(MarinFaces.forLabel(text), size = 30.dp); Spacer(Modifier.width(8.dp)) }
                else icon?.let { Icon(it, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }
                Text(text, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Gradient primary CTA button (52dp height, 16dp radius). */
@Composable
fun VxPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true
) {
    val style = LocalUiStyle.current
    val shape = RoundedCornerShape(when (style) {
        UiStyle.DUAL_PANE -> 10.dp
        UiStyle.CYAN_PRO -> 14.dp
        UiStyle.PURPLE_DARK -> 20.dp
        UiStyle.MARIN -> 22.dp
        UiStyle.MAIN -> VxRadius.Button
    })
    val brush = Brush.linearGradient(
        when {
            !enabled -> listOf(VxColor.Ink3.copy(alpha = 0.4f), VxColor.Ink3.copy(alpha = 0.4f))
            style == UiStyle.DUAL_PANE -> listOf(Color(0xFF8FBCFF), Color(0xFF2F6BDB))
            style == UiStyle.CYAN_PRO -> listOf(Color(0xFF38E1FF), Color(0xFF0FB5D8))
            style == UiStyle.PURPLE_DARK -> listOf(Color(0xFFD8CCFF), Color(0xFFB79CFF))
            style == UiStyle.MARIN -> listOf(Color(0xFFFF8FB6), Color(0xFFE91E7A))
            else -> listOf(VxColor.PrimaryGlow, VxColor.Primary)
        }
    )
    Box(
        modifier = modifier
            .heightIn(min = 52.dp)
            .shadow(if (enabled) 10.dp else 0.dp, shape, ambientColor = VxColor.Primary.copy(alpha = 0.45f), spotColor = VxColor.Primary.copy(alpha = 0.45f))
            .clip(shape)
            .background(brush)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = VxSpace.xl, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            val fg = when (style) {
                UiStyle.DUAL_PANE -> Color.White
                UiStyle.CYAN_PRO -> Color(0xFF032630)
                UiStyle.PURPLE_DARK -> Color(0xFF2B1B4D)
                UiStyle.MARIN -> Color.White
                UiStyle.MAIN -> Color.White
            }
            if (style == UiStyle.MARIN) { MarinFace(MarinFaces.forLabel(text), size = 32.dp, grayscale = !enabled); Spacer(Modifier.width(8.dp)) }
            else icon?.let { Icon(it, null, tint = fg, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
            Text(text, style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp), color = fg, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Floating glass segmented pill switcher with gradientPrimary active thumb. */
@Composable
fun VxSegmentedPill(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val outerShape = RoundedCornerShape(VxRadius.Tile)
    val innerShape = RoundedCornerShape(VxRadius.Button)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .liquidGlassSurface(shape = outerShape, elevated = true)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        options.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            val segStyle = LocalUiStyle.current
            val textColor by animateColorAsState(
                if (selected) (when (segStyle) {
                    UiStyle.DUAL_PANE -> Color.White
                    UiStyle.CYAN_PRO -> Color(0xFF032630)
                    UiStyle.PURPLE_DARK -> Color(0xFF2B1B4D)
                    UiStyle.MARIN -> Color.White
                UiStyle.MAIN -> Color.White
                }) else MaterialTheme.colorScheme.onSurfaceVariant,
                label = "seg_text"
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 40.dp)
                    .clip(innerShape)
                    .then(
                        if (selected) Modifier.background(
                            Brush.linearGradient(
                                when (segStyle) {
                                    UiStyle.DUAL_PANE -> listOf(Color(0xFF8FBCFF), Color(0xFF2F6BDB))
                                    UiStyle.CYAN_PRO -> listOf(Color(0xFF38E1FF), Color(0xFF0FB5D8))
                                    UiStyle.PURPLE_DARK -> listOf(Color(0xFFD8CCFF), Color(0xFFB79CFF))
                                    UiStyle.MARIN -> listOf(Color(0xFFFF8FB6), Color(0xFFE91E7A))
                                    UiStyle.MAIN -> listOf(VxColor.PrimaryGlow, VxColor.Primary)
                                }
                            )
                        ) else Modifier
                    )
                    .clickable { onSelect(index) },
                contentAlignment = Alignment.Center
            ) {
                // With 4 options (System/Light/Dark/AMOLED) each segment is
                // narrow, so the Marin face and label shrink to keep the full
                // label visible instead of ellipsizing ("AMOL...").
                val compact = options.size >= 4
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(horizontal = 1.dp, vertical = 6.dp)
                ) {
                    if (segStyle == UiStyle.MARIN) {
                        MarinFace(
                            if (selected) MarinFaces.happy else MarinFaces.sleepy,
                            size = if (compact) 14.dp else 22.dp, grayscale = !selected
                        )
                        Spacer(Modifier.width(if (compact) 2.dp else 5.dp))
                    }
                    Text(
                        label,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = if (compact) 10.5.sp else 13.sp
                        ),
                        color = textColor,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Visible
                    )
                }
            }
        }
    }
}

enum class VxTone { Neutral, Info, Success, Warning, Danger }

@Composable
fun toneColor(t: VxTone): Color {
    val s = LocalVxStatus.current
    return when (t) {
        VxTone.Info -> s.info
        VxTone.Success -> s.success
        VxTone.Warning -> s.warning
        VxTone.Danger -> s.danger
        VxTone.Neutral -> MaterialTheme.colorScheme.onSurfaceVariant
    }
}

/** Dot + label status pill, 24dp high, 14% tint. */
@Composable
fun VxStatusPill(label: String, tone: VxTone, modifier: Modifier = Modifier) {
    val c = toneColor(tone)
    Row(
        modifier
            .heightIn(min = 24.dp)
            .clip(CircleShape)
            .background(c.copy(alpha = 0.14f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(c))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = c, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Thick rounded usage bar; turns amber above 75 % and red above 90 %. */
@Composable
fun VxUsageBar(fraction: Float, modifier: Modifier = Modifier, tone: VxTone = VxTone.Info) {
    val f = fraction.coerceIn(0f, 1f)
    val c = when {
        f > 0.9f -> toneColor(VxTone.Danger)
        f > 0.75f -> toneColor(VxTone.Warning)
        else -> toneColor(tone)
    }
    LinearProgressIndicator(
        progress = { f },
        modifier = modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
        color = c,
        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    )
}

/** Empty / error / permission state inside a calm glass card. */
@Composable
fun VxEmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    actionLabel: String? = null,
    tone: VxTone = VxTone.Info,
    modifier: Modifier = Modifier,
    onAction: (() -> Unit)? = null
) {
    VxCard(modifier = modifier.fillMaxWidth(), padding = VxSpace.xxl) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            if (LocalUiStyle.current == UiStyle.MARIN) MarinFace(MarinFaces.forLabel(title), size = 68.dp) else VxIconTile(icon, toneColor(tone), 68.dp)
            Spacer(Modifier.height(VxSpace.lg))
            Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Spacer(Modifier.height(VxSpace.xs))
            Text(
                message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(VxSpace.xl))
                VxPrimaryButton(text = actionLabel, onClick = onAction, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

/** Switch that becomes the Marin face toggle in the Marin style. */
@Composable
fun VxSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    if (LocalUiStyle.current == UiStyle.MARIN) {
        MarinToggle(checked, onCheckedChange)
    } else {
        Switch(checked, onCheckedChange)
    }
}

/** Centered loading state: spinner + label, for screens waiting on IO. */
@Composable
fun VxLoadingState(label: String = "Loading…", modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(VxSpace.xxxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary, strokeWidth = 3.dp)
        Spacer(Modifier.height(VxSpace.lg))
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

package com.dparadox.vaultx.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/* ───────────── Vault X Design Tokens (Liquid Glass / M3) ───────────── */

/** Whole-app UI styles. Add new styles here; presentation reads [LocalUiStyle]. */
enum class UiStyle(val key: String, val label: String, val description: String) {
    MAIN("main", "VaultX Main", "The original VaultX look"),
    PURPLE_DARK("purple_dark", "Modern Purple Dark", "Deep purple-black cards with lavender accents"),
    CYAN_PRO("cyan_pro", "Root Files / Cyan Pro", "Dark navy pro file list with cyan accents"),
    DUAL_PANE("dual_pane", "Dual-Pane", "Two folders side by side, copy or move between panes"),
    MARIN("marin", "Marin", "Soft pink anime style with Marin faces on cards and toggles");

    companion object {
        fun fromKey(key: String?): UiStyle = values().firstOrNull { it.key == key } ?: MAIN
    }
}

val LocalUiStyle = staticCompositionLocalOf { UiStyle.MAIN }

/** True when the effective appearance (system/light/dark/AMOLED) is dark, in every UI style. */
val LocalVxDark = staticCompositionLocalOf { false }

/** True only for the AMOLED appearance (true-black surfaces), in every UI style. */
val LocalVxAmoled = staticCompositionLocalOf { false }

/**
 * Foreground for text/icons drawn on a hero card. Dark heroes keep white text;
 * the light variants of Purple/Cyan/Dual use soft tinted panels, so their hero
 * text switches to a deep ink of the same hue family.
 */
@Composable
fun heroForeground(): Color {
    val style = LocalUiStyle.current
    val dark = LocalVxDark.current
    return when {
        style == UiStyle.MAIN || dark -> Color.White
        style == UiStyle.PURPLE_DARK -> Color(0xFF2B1B4D)
        style == UiStyle.CYAN_PRO -> Color(0xFF06303E)
        style == UiStyle.MARIN -> Color(0xFF5C1030)
        else -> Color(0xFF1D2026)
    }
}

object VxColor {
    val Primary = Color(0xFF1F5EFF)
    val PrimaryDark = Color(0xFF3171FF)
    val PrimaryGlow = Color(0xFF5B8CFF)
    val PrimaryGlowDark = Color(0xFF6CA2FF)
    val PrimaryDeep = Color(0xFF1447D6)
    val Violet = Color(0xFF7A5CFF)
    val HeroMid = Color(0xFF4148F5)
    val Sky = Color(0xFF2BBDF5)
    // Brand (matches launcher icon: deep navy, teal/emerald vault ring, gold hub)
    val Navy = Color(0xFF061226)
    val Navy2 = Color(0xFF0A2A40)
    val Teal = Color(0xFF14B8A6)
    val Emerald = Color(0xFF10B981)
    val Gold = Color(0xFFF5C542)

    val Ink = Color(0xFF0A0C12)
    val Ink2 = Color(0xFF565E70)
    val Ink3 = Color(0xFF8A92A3)
    val Ink2Dark = Color(0xFFA6AEC0)
    val Ink3Dark = Color(0xFF6B7385)

    val BgGlassOff = Color(0xFFF5F7FB)
    val Surface2 = Color(0xFFF3F5FA)
    val SurfaceDark = Color(0xFF0B0D14)
    val Surface2Dark = Color(0xFF14171F)
    val Surface2Amoled = Color(0xFF06070B)

    val Success = Color(0xFF19C37D)
    val Warning = Color(0xFFF5A524)
    val Danger = Color(0xFFFF4D4F)

    // Category badge gradient stops (lightStop to base)
    val CatImages = Color(0xFFFF8FB6) to Color(0xFFFF4F8B)
    val CatVideos = Color(0xFFC39BFF) to Color(0xFF9B5CFF)
    val CatAudio = Color(0xFFFFC078) to Color(0xFFFF8A1F)
    val CatDocs = Color(0xFF7CCBFF) to Color(0xFF1FA2FF)
    val CatApks = Color(0xFF7BE3A8) to Color(0xFF1FC16B)
    val CatArchives = Color(0xFFFFD866) to Color(0xFFF5B301)
    val CatDownloads = Color(0xFF6FE3D4) to Color(0xFF12B8A6)
    val CatFolders = Color(0xFF5B8CFF) to Color(0xFF1F5EFF)
}

/** Legacy palette aliases kept for full compatibility across all screens. */
object VxPalette {
    val Blue = VxColor.Primary
    val BlueBright = VxColor.PrimaryDark
    val BlueDeep = VxColor.PrimaryDeep
    val Ink = VxColor.Ink
    val Navy900 = Color(0xFF000000)
    val Navy800 = VxColor.SurfaceDark
    val Navy700 = VxColor.Surface2Dark
    val Navy600 = Color(0xFF1E2433)
    val Mist = VxColor.BgGlassOff
    val Cloud = VxColor.Surface2
    val Slate = VxColor.Ink3
    val Success = VxColor.Success
    val Warning = VxColor.Warning
    val Danger = VxColor.Danger
}

object VxRadius {
    val Button = 16.dp
    val Tile = 20.dp
    val Card = 24.dp
    val Hero = 28.dp
    val Sheet = 32.dp
}

/** Spacing scale (4-pt grid). */
object VxSpace {
    val xxs = 2.dp
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 20.dp
    val xxl = 24.dp
    val xxxl = 32.dp
    val screen = 16.dp
    val touch = 48.dp
}

@Immutable
data class VxStatus(
    val success: Color,
    val warning: Color,
    val danger: Color,
    val info: Color,
    val divider: Color
)

val LocalVxStatus = staticCompositionLocalOf {
    VxStatus(VxColor.Success, VxColor.Warning, VxColor.Danger, VxColor.Primary, VxColor.Ink.copy(alpha = 0.08f))
}

@Immutable
data class VxGlass(
    val blur: Dp,
    val bg: Color,
    val bgStrong: Color,
    val border: Color,
    val highlight: Color,
    val blobAlpha: Float
)

val GlassLight = VxGlass(
    blur = 22.dp,
    bg = Color.White.copy(alpha = 0.68f),
    bgStrong = Color.White.copy(alpha = 0.84f),
    border = VxColor.Ink.copy(alpha = 0.07f),
    highlight = Color.White.copy(alpha = 0.90f),
    blobAlpha = 0.34f
)

val GlassDark = VxGlass(
    blur = 22.dp,
    bg = Color.White.copy(alpha = 0.075f),
    bgStrong = Color(0xFF0C0F18).copy(alpha = 0.82f),
    border = Color.White.copy(alpha = 0.10f),
    highlight = Color.White.copy(alpha = 0.14f),
    blobAlpha = 0.26f
)

val GlassAmoled = VxGlass(
    blur = 22.dp,
    bg = Color.White.copy(alpha = 0.035f),
    bgStrong = Color.Black.copy(alpha = 0.88f),
    border = Color.White.copy(alpha = 0.12f),
    highlight = Color.White.copy(alpha = 0.08f),
    blobAlpha = 0.16f
)

// Glass tokens exist for every style x appearance, so the Liquid Glass toggle
// (translucent surfaces + ambient blobs) works in all four UIs, not only Main.
val GlassPurpleLight = VxGlass(
    blur = 22.dp,
    bg = Color.White.copy(alpha = 0.62f),
    bgStrong = Color(0xFFF6F1FF).copy(alpha = 0.86f),
    border = Color(0xFF6B4FD8).copy(alpha = 0.14f),
    highlight = Color.White.copy(alpha = 0.90f),
    blobAlpha = 0.30f
)

val GlassPurpleDark = VxGlass(
    blur = 22.dp,
    bg = Color(0xFF9B7BFF).copy(alpha = 0.10f),
    bgStrong = Color(0xFF1D1828).copy(alpha = 0.84f),
    border = Color(0xFFCDBDFF).copy(alpha = 0.16f),
    highlight = Color.White.copy(alpha = 0.14f),
    blobAlpha = 0.24f
)

val GlassPurpleAmoled = VxGlass(
    blur = 22.dp,
    bg = Color(0xFF9B7BFF).copy(alpha = 0.06f),
    bgStrong = Color.Black.copy(alpha = 0.88f),
    border = Color(0xFFCDBDFF).copy(alpha = 0.18f),
    highlight = Color.White.copy(alpha = 0.10f),
    blobAlpha = 0.15f
)

val GlassCyanLight = VxGlass(
    blur = 22.dp,
    bg = Color.White.copy(alpha = 0.62f),
    bgStrong = Color(0xFFEFFAFE).copy(alpha = 0.86f),
    border = Color(0xFF0899B8).copy(alpha = 0.16f),
    highlight = Color.White.copy(alpha = 0.90f),
    blobAlpha = 0.28f
)

val GlassCyanDark = VxGlass(
    blur = 22.dp,
    bg = Color(0xFF2BD4F0).copy(alpha = 0.08f),
    bgStrong = Color(0xFF0A1B26).copy(alpha = 0.84f),
    border = Color(0xFF22D3EE).copy(alpha = 0.20f),
    highlight = Color.White.copy(alpha = 0.12f),
    blobAlpha = 0.22f
)

val GlassCyanAmoled = VxGlass(
    blur = 22.dp,
    bg = Color(0xFF2BD4F0).copy(alpha = 0.05f),
    bgStrong = Color.Black.copy(alpha = 0.88f),
    border = Color(0xFF22D3EE).copy(alpha = 0.22f),
    highlight = Color.White.copy(alpha = 0.09f),
    blobAlpha = 0.14f
)

val GlassDualLight = VxGlass(
    blur = 22.dp,
    bg = Color.White.copy(alpha = 0.64f),
    bgStrong = Color(0xFFF4F6F9).copy(alpha = 0.88f),
    border = Color(0xFF2F6BDB).copy(alpha = 0.14f),
    highlight = Color.White.copy(alpha = 0.90f),
    blobAlpha = 0.22f
)

val GlassDualDark = VxGlass(
    blur = 22.dp,
    bg = Color.White.copy(alpha = 0.07f),
    bgStrong = Color(0xFF1A1E25).copy(alpha = 0.84f),
    border = Color(0xFF6EA8FF).copy(alpha = 0.16f),
    highlight = Color.White.copy(alpha = 0.12f),
    blobAlpha = 0.18f
)

val GlassDualAmoled = VxGlass(
    blur = 22.dp,
    bg = Color.White.copy(alpha = 0.04f),
    bgStrong = Color.Black.copy(alpha = 0.88f),
    border = Color(0xFF6EA8FF).copy(alpha = 0.18f),
    highlight = Color.White.copy(alpha = 0.09f),
    blobAlpha = 0.12f
)

val GlassMarinLight = VxGlass(
    blur = 22.dp,
    bg = Color.White.copy(alpha = 0.62f),
    bgStrong = Color(0xFFFFF0F5).copy(alpha = 0.88f),
    border = Color(0xFFFF6FA5).copy(alpha = 0.18f),
    highlight = Color.White.copy(alpha = 0.92f),
    blobAlpha = 0.32f
)

val GlassMarinDark = VxGlass(
    blur = 22.dp,
    bg = Color(0xFFFF8FB6).copy(alpha = 0.10f),
    bgStrong = Color(0xFF2A1420).copy(alpha = 0.86f),
    border = Color(0xFFFFB3CC).copy(alpha = 0.20f),
    highlight = Color.White.copy(alpha = 0.14f),
    blobAlpha = 0.26f
)

val GlassMarinAmoled = VxGlass(
    blur = 22.dp,
    bg = Color(0xFFFF8FB6).copy(alpha = 0.06f),
    bgStrong = Color.Black.copy(alpha = 0.88f),
    border = Color(0xFFFFB3CC).copy(alpha = 0.22f),
    highlight = Color.White.copy(alpha = 0.10f),
    blobAlpha = 0.16f
)

val LocalVxGlass = staticCompositionLocalOf { GlassLight }

private val LightScheme = lightColorScheme(
    primary = VxColor.Primary,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE7FF),
    onPrimaryContainer = VxColor.PrimaryDeep,
    secondary = VxColor.Ink2,
    onSecondary = Color.White,
    secondaryContainer = VxColor.Surface2,
    onSecondaryContainer = VxColor.Ink,
    tertiary = VxColor.Violet,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFECE7FF),
    onTertiaryContainer = Color(0xFF2B1B7A),
    background = Color.White,
    onBackground = VxColor.Ink,
    surface = Color.White,
    onSurface = VxColor.Ink,
    surfaceVariant = VxColor.Surface2,
    onSurfaceVariant = VxColor.Ink2,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFAFBFE),
    surfaceContainer = Color.White,
    surfaceContainerHigh = VxColor.Surface2,
    surfaceContainerHighest = Color(0xFFE7ECF5),
    outline = VxColor.Ink3,
    outlineVariant = VxColor.Ink.copy(alpha = 0.08f),
    error = VxColor.Danger,
    onError = Color.White,
    errorContainer = Color(0xFFFFE5E6),
    onErrorContainer = Color(0xFF6B0A0D),
    inverseSurface = VxColor.Ink,
    inverseOnSurface = Color.White,
    inversePrimary = VxColor.PrimaryGlow,
)

private val DarkScheme = darkColorScheme(
    primary = VxColor.PrimaryDark,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF132C66),
    onPrimaryContainer = Color(0xFFD9E5FF),
    secondary = VxColor.Ink2Dark,
    onSecondary = Color.Black,
    secondaryContainer = VxColor.Surface2Dark,
    onSecondaryContainer = Color.White,
    tertiary = VxColor.Violet,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFF281D59),
    onTertiaryContainer = Color(0xFFE5DEFF),
    background = Color.Black,
    onBackground = Color.White,
    surface = Color.Black,
    onSurface = Color.White,
    surfaceVariant = VxColor.Surface2Dark,
    onSurfaceVariant = VxColor.Ink2Dark,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF07090F),
    surfaceContainer = VxColor.SurfaceDark,
    surfaceContainerHigh = VxColor.Surface2Dark,
    surfaceContainerHighest = Color(0xFF1D2230),
    outline = VxColor.Ink3Dark,
    outlineVariant = Color.White.copy(alpha = 0.09f),
    error = VxColor.Danger,
    onError = Color.White,
    errorContainer = Color(0xFF4F1316),
    onErrorContainer = Color(0xFFFFDADA),
    inverseSurface = Color.White,
    inverseOnSurface = VxColor.Ink,
    inversePrimary = VxColor.PrimaryGlowDark,
)

private val AmoledScheme = DarkScheme.copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color.Black,
    surfaceContainer = Color.Black,
    surfaceContainerHigh = VxColor.Surface2Amoled,
    surfaceContainerHighest = Color(0xFF10131C),
    surfaceVariant = VxColor.Surface2Amoled,
    outlineVariant = Color.White.copy(alpha = 0.11f),
)

private val PurpleDarkScheme = darkColorScheme(
    primary = Color(0xFFCDBDFF),
    onPrimary = Color(0xFF2B1B4D),
    primaryContainer = Color(0xFF4A3D75),
    onPrimaryContainer = Color(0xFFE9E2FF),
    secondary = Color(0xFFF2B8D8),
    onSecondary = Color(0xFF4A1030),
    secondaryContainer = Color(0xFF3A2B45),
    onSecondaryContainer = Color(0xFFF7DCEC),
    tertiary = Color(0xFF9FD8FF),
    onTertiary = Color(0xFF0B2E45),
    tertiaryContainer = Color(0xFF27435C),
    onTertiaryContainer = Color(0xFFD8EEFF),
    background = Color(0xFF141118),
    onBackground = Color(0xFFF3EFFA),
    surface = Color(0xFF17141F),
    onSurface = Color(0xFFF3EFFA),
    surfaceVariant = Color(0xFF252130),
    onSurfaceVariant = Color(0xFFB9B0CC),
    surfaceContainerLowest = Color(0xFF100D15),
    surfaceContainerLow = Color(0xFF1B1724),
    surfaceContainer = Color(0xFF211D2B),
    surfaceContainerHigh = Color(0xFF272233),
    surfaceContainerHighest = Color(0xFF322B42),
    outline = Color(0xFF8E84A8),
    outlineVariant = Color.White.copy(alpha = 0.08f),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF5F1410),
    errorContainer = Color(0xFF5C1D24),
    onErrorContainer = Color(0xFFFFDADA),
    inverseSurface = Color(0xFFE9E2FF),
    inverseOnSurface = Color(0xFF241D33),
    inversePrimary = Color(0xFF6B4FD8),
)

private val CyanProScheme = darkColorScheme(
    primary = Color(0xFF2BD4F0),
    onPrimary = Color(0xFF032630),
    primaryContainer = Color(0xFF0E3A47),
    onPrimaryContainer = Color(0xFFBFF1FC),
    secondary = Color(0xFF3EC6B8),
    onSecondary = Color(0xFF032B27),
    secondaryContainer = Color(0xFF12333B),
    onSecondaryContainer = Color(0xFFC8F2EC),
    tertiary = Color(0xFF6FB7FF),
    onTertiary = Color(0xFF0A2A45),
    tertiaryContainer = Color(0xFF17344D),
    onTertiaryContainer = Color(0xFFD6EBFF),
    background = Color(0xFF071018),
    onBackground = Color(0xFFE8F4F8),
    surface = Color(0xFF0A1620),
    onSurface = Color(0xFFE8F4F8),
    surfaceVariant = Color(0xFF14262F),
    onSurfaceVariant = Color(0xFF9FB6C1),
    surfaceContainerLowest = Color(0xFF050C12),
    surfaceContainerLow = Color(0xFF0C1A24),
    surfaceContainer = Color(0xFF0E1E2A),
    surfaceContainerHigh = Color(0xFF122634),
    surfaceContainerHighest = Color(0xFF1A3242),
    outline = Color(0xFF4A6B7A),
    outlineVariant = Color(0xFF22D3EE).copy(alpha = 0.12f),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF5F1410),
    errorContainer = Color(0xFF5C1D24),
    onErrorContainer = Color(0xFFFFDADA),
    inverseSurface = Color(0xFFD8F4FB),
    inverseOnSurface = Color(0xFF0C2530),
    inversePrimary = Color(0xFF0899B8),
)


private val DualPaneScheme = darkColorScheme(
    primary = Color(0xFF6EA8FF),
    onPrimary = Color(0xFF0A1F42),
    primaryContainer = Color(0xFF24344D),
    onPrimaryContainer = Color(0xFFD8E6FF),
    secondary = Color(0xFFB8C0CC),
    onSecondary = Color(0xFF1B1E24),
    secondaryContainer = Color(0xFF2A2F38),
    onSecondaryContainer = Color(0xFFE4E8EE),
    tertiary = Color(0xFFFFC24B),
    onTertiary = Color(0xFF3A2A00),
    tertiaryContainer = Color(0xFF4A3A12),
    onTertiaryContainer = Color(0xFFFFE9B8),
    background = Color(0xFF191C21),
    onBackground = Color(0xFFECEFF3),
    surface = Color(0xFF1D2026),
    onSurface = Color(0xFFECEFF3),
    surfaceVariant = Color(0xFF272C35),
    onSurfaceVariant = Color(0xFFA7AFBB),
    surfaceContainerLowest = Color(0xFF14171C),
    surfaceContainerLow = Color(0xFF1D2026),
    surfaceContainer = Color(0xFF22262E),
    surfaceContainerHigh = Color(0xFF272C35),
    surfaceContainerHighest = Color(0xFF313743),
    outline = Color(0xFF6B7482),
    outlineVariant = Color.White.copy(alpha = 0.10f),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF5F1410),
    errorContainer = Color(0xFF5C1D24),
    onErrorContainer = Color(0xFFFFDADA),
    inverseSurface = Color(0xFFE4E8EE),
    inverseOnSurface = Color(0xFF22262E),
    inversePrimary = Color(0xFF2F6BDB),
)

private val PurpleLightScheme = lightColorScheme(
    primary = Color(0xFF6B4FD8),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE9E2FF),
    onPrimaryContainer = Color(0xFF2B1B4D),
    secondary = Color(0xFFB83A7D),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF9E3F0),
    onSecondaryContainer = Color(0xFF4A1030),
    tertiary = Color(0xFF1B6FA8),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFDCEEFF),
    onTertiaryContainer = Color(0xFF0B2E45),
    background = Color(0xFFF6F2FC),
    onBackground = Color(0xFF241D33),
    surface = Color(0xFFFBF9FF),
    onSurface = Color(0xFF241D33),
    surfaceVariant = Color(0xFFEDE7F7),
    onSurfaceVariant = Color(0xFF5D5470),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF9F6FE),
    surfaceContainer = Color(0xFFF3EFFA),
    surfaceContainerHigh = Color(0xFFEDE7F7),
    surfaceContainerHighest = Color(0xFFE2D9F2),
    outline = Color(0xFF8E84A8),
    outlineVariant = Color(0xFF6B4FD8).copy(alpha = 0.12f),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    inverseSurface = Color(0xFF322B42),
    inverseOnSurface = Color(0xFFF3EFFA),
    inversePrimary = Color(0xFFCDBDFF),
)

private val PurpleAmoledScheme = PurpleDarkScheme.copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color.Black,
    surfaceContainer = Color(0xFF0B0910),
    surfaceContainerHigh = Color(0xFF14101D),
    surfaceContainerHighest = Color(0xFF1E1830),
    surfaceVariant = Color(0xFF14101D),
    outlineVariant = Color(0xFFCDBDFF).copy(alpha = 0.14f),
)

private val CyanLightScheme = lightColorScheme(
    primary = Color(0xFF0782A0),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCFF3FB),
    onPrimaryContainer = Color(0xFF06303E),
    secondary = Color(0xFF0B7A6E),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD2F2EC),
    onSecondaryContainer = Color(0xFF032B27),
    tertiary = Color(0xFF1B5FA8),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFDCEEFF),
    onTertiaryContainer = Color(0xFF0A2A45),
    background = Color(0xFFF2FAFC),
    onBackground = Color(0xFF0C2530),
    surface = Color(0xFFFAFEFF),
    onSurface = Color(0xFF0C2530),
    surfaceVariant = Color(0xFFDFEFF4),
    onSurfaceVariant = Color(0xFF46626E),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF5FCFE),
    surfaceContainer = Color(0xFFEBF6F9),
    surfaceContainerHigh = Color(0xFFDFEFF4),
    surfaceContainerHighest = Color(0xFFCCE5EC),
    outline = Color(0xFF6E8E9A),
    outlineVariant = Color(0xFF0899B8).copy(alpha = 0.14f),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    inverseSurface = Color(0xFF12333B),
    inverseOnSurface = Color(0xFFE8F4F8),
    inversePrimary = Color(0xFF2BD4F0),
)

private val CyanAmoledScheme = CyanProScheme.copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color.Black,
    surfaceContainer = Color(0xFF04090E),
    surfaceContainerHigh = Color(0xFF08141C),
    surfaceContainerHighest = Color(0xFF0E2230),
    surfaceVariant = Color(0xFF08141C),
    outlineVariant = Color(0xFF22D3EE).copy(alpha = 0.16f),
)

private val DualLightScheme = lightColorScheme(
    primary = Color(0xFF2F6BDB),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD8E6FF),
    onPrimaryContainer = Color(0xFF0A1F42),
    secondary = Color(0xFF5A6472),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE4E8EE),
    onSecondaryContainer = Color(0xFF1B1E24),
    tertiary = Color(0xFF9A6A00),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE9B8),
    onTertiaryContainer = Color(0xFF3A2A00),
    background = Color(0xFFF4F5F7),
    onBackground = Color(0xFF1D2026),
    surface = Color.White,
    onSurface = Color(0xFF1D2026),
    surfaceVariant = Color(0xFFE8EBEF),
    onSurfaceVariant = Color(0xFF5A6472),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFAFBFC),
    surfaceContainer = Color(0xFFF0F2F5),
    surfaceContainerHigh = Color(0xFFE8EBEF),
    surfaceContainerHighest = Color(0xFFDCE1E8),
    outline = Color(0xFF8A94A3),
    outlineVariant = Color(0xFF1D2026).copy(alpha = 0.10f),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    inverseSurface = Color(0xFF2A2F38),
    inverseOnSurface = Color(0xFFECEFF3),
    inversePrimary = Color(0xFF6EA8FF),
)

private val DualAmoledScheme = DualPaneScheme.copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color.Black,
    surfaceContainer = Color(0xFF08090C),
    surfaceContainerHigh = Color(0xFF101318),
    surfaceContainerHighest = Color(0xFF1A1F28),
    surfaceVariant = Color(0xFF101318),
    outlineVariant = Color.White.copy(alpha = 0.13f),
)

private val MarinLightScheme = lightColorScheme(
    primary = Color(0xFFE91E7A),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFD9E8),
    onPrimaryContainer = Color(0xFF5C1030),
    secondary = Color(0xFFB83A7D),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF9E3F0),
    onSecondaryContainer = Color(0xFF4A1030),
    tertiary = Color(0xFFFF8A3D),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE7D6),
    onTertiaryContainer = Color(0xFF5C2E00),
    background = Color(0xFFFFF5F8),
    onBackground = Color(0xFF3D1224),
    surface = Color(0xFFFFFBFC),
    onSurface = Color(0xFF3D1224),
    surfaceVariant = Color(0xFFFBE3EE),
    onSurfaceVariant = Color(0xFF7A4A5E),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFFF8FA),
    surfaceContainer = Color(0xFFFFF0F5),
    surfaceContainerHigh = Color(0xFFFBE3EE),
    surfaceContainerHighest = Color(0xFFF7CFE0),
    outline = Color(0xFFC98AA3),
    outlineVariant = Color(0xFFFF6FA5).copy(alpha = 0.16f),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    inverseSurface = Color(0xFF4A1E33),
    inverseOnSurface = Color(0xFFFFF0F5),
    inversePrimary = Color(0xFFFFB3CC),
)

private val MarinDarkScheme = darkColorScheme(
    primary = Color(0xFFFF8FB6),
    onPrimary = Color(0xFF5C1030),
    primaryContainer = Color(0xFF6E2447),
    onPrimaryContainer = Color(0xFFFFD9E8),
    secondary = Color(0xFFF2B8D8),
    onSecondary = Color(0xFF4A1030),
    secondaryContainer = Color(0xFF4A2B3D),
    onSecondaryContainer = Color(0xFFF7DCEC),
    tertiary = Color(0xFFFFB27A),
    onTertiary = Color(0xFF4A2400),
    tertiaryContainer = Color(0xFF5C3A1E),
    onTertiaryContainer = Color(0xFFFFE7D6),
    background = Color(0xFF1D0F16),
    onBackground = Color(0xFFFBE9F1),
    surface = Color(0xFF22121B),
    onSurface = Color(0xFFFBE9F1),
    surfaceVariant = Color(0xFF38202E),
    onSurfaceVariant = Color(0xFFD8AFC2),
    surfaceContainerLowest = Color(0xFF160A10),
    surfaceContainerLow = Color(0xFF261622),
    surfaceContainer = Color(0xFF2E1B29),
    surfaceContainerHigh = Color(0xFF38202E),
    surfaceContainerHighest = Color(0xFF472A3C),
    outline = Color(0xFFA87A90),
    outlineVariant = Color(0xFFFFB3CC).copy(alpha = 0.14f),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF5F1410),
    errorContainer = Color(0xFF5C1D24),
    onErrorContainer = Color(0xFFFFDADA),
    inverseSurface = Color(0xFFFFD9E8),
    inverseOnSurface = Color(0xFF3D1224),
    inversePrimary = Color(0xFFE91E7A),
)

private val MarinAmoledScheme = MarinDarkScheme.copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color.Black,
    surfaceContainer = Color(0xFF12060C),
    surfaceContainerHigh = Color(0xFF1E0F18),
    surfaceContainerHighest = Color(0xFF2C1826),
    surfaceVariant = Color(0xFF1E0F18),
    outlineVariant = Color(0xFFFFB3CC).copy(alpha = 0.18f),
)

private val VxType = Typography(
    displaySmall = TextStyle(fontSize = 44.sp, lineHeight = 48.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-1.3).sp),
    headlineLarge = TextStyle(fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.7).sp),
    headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.56).sp),
    headlineSmall = TextStyle(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.4).sp),
    titleLarge = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.33).sp),
    titleMedium = TextStyle(fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.17).sp),
    titleSmall = TextStyle(fontSize = 15.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.sp),
    bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp),
)

val VxOverline = TextStyle(fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp)

val PurpleShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

val CyanShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

val DualShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(14.dp),
    extraLarge = RoundedCornerShape(18.dp)
)

val MarinShapes = Shapes(
    extraSmall = RoundedCornerShape(14.dp),
    small = RoundedCornerShape(18.dp),
    medium = RoundedCornerShape(24.dp),
    large = RoundedCornerShape(30.dp),
    extraLarge = RoundedCornerShape(36.dp)
)

val VxShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun VaultXTheme(mode: String, liquidGlass: Boolean = false, style: UiStyle = UiStyle.MAIN, content: @Composable () -> Unit) {
    // Appearance (system/light/dark/AMOLED) and Liquid Glass apply in EVERY UI
    // style. Each style has its own light, dark and AMOLED palette below.
    val amoled = mode == "amoled"
    val dark = when (mode) {
        "dark", "amoled" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }
    val baseScheme = when (style) {
        UiStyle.PURPLE_DARK -> when {
            amoled -> PurpleAmoledScheme
            dark -> PurpleDarkScheme
            else -> PurpleLightScheme
        }
        UiStyle.CYAN_PRO -> when {
            amoled -> CyanAmoledScheme
            dark -> CyanProScheme
            else -> CyanLightScheme
        }
        UiStyle.DUAL_PANE -> when {
            amoled -> DualAmoledScheme
            dark -> DualPaneScheme
            else -> DualLightScheme
        }
        UiStyle.MARIN -> when {
            amoled -> MarinAmoledScheme
            dark -> MarinDarkScheme
            else -> MarinLightScheme
        }
        UiStyle.MAIN -> when {
            amoled -> AmoledScheme
            dark -> DarkScheme
            else -> LightScheme
        }
    }
    val glassOn = liquidGlass
    // Main light without glass sits on the soft gray-blue backdrop; the other
    // styles already carry their tint in the scheme background.
    val scheme = if (style == UiStyle.MAIN && !glassOn && !dark) {
        baseScheme.copy(background = VxColor.BgGlassOff, surface = VxColor.BgGlassOff)
    } else baseScheme
    val glass = when (style) {
        UiStyle.PURPLE_DARK -> when {
            amoled -> GlassPurpleAmoled
            dark -> GlassPurpleDark
            else -> GlassPurpleLight
        }
        UiStyle.CYAN_PRO -> when {
            amoled -> GlassCyanAmoled
            dark -> GlassCyanDark
            else -> GlassCyanLight
        }
        UiStyle.DUAL_PANE -> when {
            amoled -> GlassDualAmoled
            dark -> GlassDualDark
            else -> GlassDualLight
        }
        UiStyle.MARIN -> when {
            amoled -> GlassMarinAmoled
            dark -> GlassMarinDark
            else -> GlassMarinLight
        }
        UiStyle.MAIN -> when {
            amoled -> GlassAmoled
            dark -> GlassDark
            else -> GlassLight
        }
    }
    val divider = if (dark) Color.White.copy(alpha = 0.09f) else Color.Black.copy(alpha = 0.08f)
    val status = when (style) {
        UiStyle.DUAL_PANE -> VxStatus(
            VxColor.Success, VxColor.Warning,
            if (dark) Color(0xFFFF8A8A) else Color(0xFFBA1A1A),
            if (dark) Color(0xFF6EA8FF) else Color(0xFF2F6BDB), divider
        )
        UiStyle.CYAN_PRO -> VxStatus(
            VxColor.Success, VxColor.Warning,
            if (dark) Color(0xFFFF8A8A) else Color(0xFFBA1A1A),
            if (dark) Color(0xFF2BD4F0) else Color(0xFF0782A0), divider
        )
        UiStyle.PURPLE_DARK -> VxStatus(
            VxColor.Success, VxColor.Warning,
            if (dark) Color(0xFFFF8A8A) else Color(0xFFBA1A1A),
            if (dark) Color(0xFFCDBDFF) else Color(0xFF6B4FD8), divider
        )
        UiStyle.MARIN -> VxStatus(
            VxColor.Success, VxColor.Warning,
            if (dark) Color(0xFFFF8A8A) else Color(0xFFBA1A1A),
            if (dark) Color(0xFFFF8FB6) else Color(0xFFE91E7A), divider
        )
        UiStyle.MAIN -> VxStatus(
            VxColor.Success, VxColor.Warning, VxColor.Danger,
            if (dark) VxColor.PrimaryDark else VxColor.Primary, divider
        )
    }

    androidx.compose.runtime.CompositionLocalProvider(
        LocalVxStatus provides status,
        LocalLiquidGlass provides glassOn,
        LocalVxGlass provides glass,
        LocalUiStyle provides style,
        LocalVxDark provides dark,
        LocalVxAmoled provides amoled
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = VxType,
            shapes = when (style) {
                UiStyle.DUAL_PANE -> DualShapes
                UiStyle.CYAN_PRO -> CyanShapes
                UiStyle.PURPLE_DARK -> PurpleShapes
                UiStyle.MARIN -> MarinShapes
                UiStyle.MAIN -> VxShapes
            },
            content = content
        )
    }
}

package com.dparadox.vaultx.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dparadox.vaultx.R

/** Marin expression face resources, used across the Marin UI style. */
object MarinFaces {
    val happy = R.drawable.marin_happy
    val upset = R.drawable.marin_upset
    val shy = R.drawable.marin_shy
    val angry = R.drawable.marin_angry
    val cry = R.drawable.marin_cry
    val normal = R.drawable.marin_normal
    val sleepy = R.drawable.marin_sleepy
    val wink = R.drawable.marin_wink
    val surprised = R.drawable.marin_surprised
    val love = R.drawable.marin_love
    val cool = R.drawable.marin_cool
    val excited = R.drawable.marin_excited
    val hero = R.drawable.marin_hero

    val all = listOf(happy, wink, love, excited, shy, surprised, normal, cool, sleepy, angry, cry, upset)

    /** Stable face for a row/card, picked from its label so it never shuffles. */
    fun forLabel(label: String): Int {
        val idx = ((label.hashCode() % all.size) + all.size) % all.size
        return all[idx]
    }
}

/** Circular Marin face avatar with a soft pink ring. */
@Composable
fun MarinFace(res: Int, size: Dp = 44.dp, grayscale: Boolean = false, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(Color(0xFFFFE3EE))
            .border(1.5.dp, Color(0xFFFF8FB6).copy(alpha = 0.65f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        val faceImage = androidx.compose.ui.graphics.ImageBitmap.imageResource(res)
        Image(
            // Remember the painter: a fresh BitmapPainter every recomposition
            // forced image re-upload work while scrolling Marin lists.
            painter = remember(res) { BitmapPainter(image = faceImage, filterQuality = FilterQuality.High) },
            contentDescription = null,
            contentScale = ContentScale.Crop,
            colorFilter = if (grayscale) {
                ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
            } else null,
            modifier = Modifier.fillMaxSize()
        )
    }
}

/** Marin hero banner image for drawer / dashboard headers. */
@Composable
fun MarinHeroImage(modifier: Modifier = Modifier) {
    Image(
        painter = BitmapPainter(
            image = androidx.compose.ui.graphics.ImageBitmap.imageResource(MarinFaces.hero),
            filterQuality = FilterQuality.High
        ),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier
    )
}

/**
 * Marin toggle: OFF shows the upset face on the left in grayscale,
 * ON shows the happy face on the right in full color.
 */
@Composable
fun MarinToggle(checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val track = if (checked) Color(0xFFFF6FA5) else MaterialTheme.colorScheme.surfaceContainerHighest
    Box(
        modifier = modifier
            .width(68.dp)
            .height(38.dp)
            .clip(CircleShape)
            .background(track)
            .border(1.dp, Color(0xFFFF8FB6).copy(alpha = 0.55f), CircleShape)
            .clickable { onChange(!checked) }
            .padding(3.dp),
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart
    ) {
        MarinFace(
            res = if (checked) MarinFaces.happy else MarinFaces.upset,
            size = 32.dp,
            grayscale = !checked
        )
    }
}

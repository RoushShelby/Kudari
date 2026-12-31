package com.kudari.app.ui.components

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kudari.app.data.garage.GarageAchievement
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Bigger than this, the picture is read at its full size. */
private val SMALL_ICON = 80.dp

/**
 * The picture of an achievement in its metal rim, gray until it is [earned]. The gap inside the rim
 * is see-through, so it is white in light mode and near-black in dark mode. [shine] moves one glint
 * across it, from 0 to 1.
 */
@Composable
internal fun AchievementIcon(
    achievement: GarageAchievement,
    size: Dp,
    modifier: Modifier = Modifier,
    earned: Boolean = true,
    shine: () -> Float = { 0f }
) {
    val path = achievement.assetPath
    if (path == null) {
        PlainBadge(if (earned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, modifier.size(size))
        return
    }
    val context = LocalContext.current
    val image by produceState<ImageBitmap?>(null, path, size <= SMALL_ICON) {
        value = withContext(Dispatchers.IO) { loadIcon(context, path, if (size <= SMALL_ICON) 2 else 1) }
    }
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    // The title is always written beside it, so a screen reader doesn't need the picture.
    Box(modifier.size(size)) {
        image?.let {
            Image(
                bitmap = it,
                contentDescription = null,
                filterQuality = FilterQuality.Medium,
                colorFilter = if (earned) null else ColorFilter.colorMatrix(gray(if (dark) 0.62f else 1.15f)),
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(if (earned) 1f else if (dark) 0.55f else 0.38f)
                    .then(if (earned) Modifier.glint(shine) else Modifier)
            )
        }
    }
}

private fun gray(brightness: Float) = ColorMatrix().apply {
    setToSaturation(0f)
    for (row in 0..2) for (col in 0..2) this[row, col] *= brightness
}

/** A slanted streak of light that only shows on the picture itself. */
private fun Modifier.glint(at: () -> Float): Modifier = this
    .graphicsLayer {
        val t = at()
        compositingStrategy = if (t > 0f && t < 1f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
    }
    .drawWithContent {
        drawContent()
        val t = at()
        if (t <= 0f || t >= 1f) return@drawWithContent
        val x = size.width * (-0.3f + 1.9f * t)
        val lean = size.width * 0.38f
        fun streak(from: Float, width: Float, alpha: Float) = drawLine(
            Color.White.copy(alpha = alpha),
            Offset(x + from, -size.height * 0.05f),
            Offset(x + from - lean, size.height * 1.05f),
            width,
            blendMode = BlendMode.SrcAtop
        )
        streak(0f, size.width * 0.16f, 0.5f)
        streak(size.width * 0.18f, size.width * 0.05f, 0.35f)
    }

private fun loadIcon(context: Context, path: String, sample: Int): ImageBitmap? = runCatching {
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    context.assets.open(path).use { BitmapFactory.decodeStream(it, null, options) }?.asImageBitmap()
}.getOrNull()

/** The hexagon of an achievement without a picture. */
@Composable
private fun PlainBadge(color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val inset = size.width * 0.12f
        val w = size.width - 2 * inset
        val h = size.height - 2 * inset
        val hexagon = Path().apply {
            moveTo(inset + w / 2, inset)
            lineTo(inset + w, inset + h * 0.25f)
            lineTo(inset + w, inset + h * 0.75f)
            lineTo(inset + w / 2, inset + h)
            lineTo(inset, inset + h * 0.75f)
            lineTo(inset, inset + h * 0.25f)
            close()
        }
        drawPath(hexagon, color)
    }
}

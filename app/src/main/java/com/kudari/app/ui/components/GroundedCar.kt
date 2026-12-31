package com.kudari.app.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.kudari.app.data.garage.MarkerBlend
import com.kudari.app.data.garage.MarkerFooting
import com.kudari.app.data.garage.MarkerPicture
import com.kudari.app.ui.theme.ElectricCyan
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Width of the car on the map, zoomed in on the road and zoomed out over a town. */
private const val CAR_NEAR_DP = 46f
private const val CAR_FAR_DP = 32f
private const val CAR_NEAR_ZOOM = 16.5
private const val CAR_FAR_ZOOM = 13.0

/** Car width in dp at a map [zoom]: it shrinks with the roads, but stays big enough to spot. */
internal fun groundedCarWidthDp(zoom: Double): Float {
    val t = ((zoom - CAR_FAR_ZOOM) / (CAR_NEAR_ZOOM - CAR_FAR_ZOOM)).coerceIn(0.0, 1.0).toFloat()
    return CAR_FAR_DP + (CAR_NEAR_DP - CAR_FAR_DP) * t
}

/** How flat a circle painted on the road looks on a map tilted by [tiltDeg]. */
internal fun groundSquash(tiltDeg: Float): Float = cos(Math.toRadians(tiltDeg.toDouble())).toFloat()

// The ground effects are shapes of this radius, scaled into place, so their shaders are made once
// and not on every frame.
private const val UNIT = 100f

private fun fade(vararg stops: Pair<Float, Color>) =
    Brush.radialGradient(*stops, center = Offset.Zero, radius = UNIT)

private val glowBrush = fade(
    0f to ElectricCyan.copy(alpha = 0.6f),
    0.5f to ElectricCyan.copy(alpha = 0.3f),
    1f to ElectricCyan.copy(alpha = 0f)
)
private val beamBrush = fade(
    0f to ElectricCyan.copy(alpha = 0.07f),
    0.5f to ElectricCyan.copy(alpha = 0.05f),
    1f to ElectricCyan.copy(alpha = 0f)
)
private val contactBrush = fade(
    0f to Color.Black.copy(alpha = 0.9f),
    0.5f to Color.Black.copy(alpha = 0.65f),
    0.8f to Color.Black.copy(alpha = 0.2f),
    1f to Color.Transparent
)

/** Wedges pointing up, from wide to narrow. Stacked, they make a beam with soft sides. */
private val beamPaths by lazy {
    List(12) { i ->
        val spread = 0.42f - i * 0.03f
        Path().apply {
            moveTo(0f, 0f)
            lineTo(-sin(spread) * UNIT, -cos(spread) * UNIT)
            lineTo(sin(spread) * UNIT, -cos(spread) * UNIT)
            close()
        }
    }
}

/**
 * Pulls the car's colors toward the map it stands on: a hint of the [ground] color over all of it,
 * and on a [night] map a little less color too.
 */
internal fun mapTone(ground: Color, night: Boolean): ColorFilter {
    val haze = if (night) 0.12f else 0.06f
    val light = 1f - haze
    val matrix = ColorMatrix().apply { setToSaturation(if (night) 0.88f else 0.95f) }
    for (row in 0..2) for (col in 0..2) matrix[row, col] *= light
    matrix[0, 4] = ground.red * 255f * haze
    matrix[1, 4] = ground.green * 255f * haze
    matrix[2, 4] = ground.blue * 255f * haze
    return ColorFilter.colorMatrix(matrix)
}

/** How long the car's shadow is next to its height, and how far it leans to the right. */
private const val CAST_LENGTH = 0.5f
private const val CAST_LEAN = 0.55f
private const val CAST_ALPHA = 0.5f

/** The glow, the heading beam and the pulse, painted flat on the road around [center]. */
internal fun DrawScope.drawCarGroundLight(
    center: Offset,
    screenHeadingDeg: Double,
    tiltDeg: Float,
    carWidth: Float,
    pulse: Float
) {
    val squash = groundSquash(tiltDeg)
    fun onRoad(radius: Float, turnDeg: Float = 0f, draw: DrawScope.() -> Unit) = withTransform({
        translate(center.x, center.y)
        scale(radius / UNIT, radius / UNIT * squash, Offset.Zero)
        rotate(turnDeg, Offset.Zero)
    }, draw)
    onRoad(carWidth * (0.6f + pulse * 0.35f)) {
        drawCircle(glowBrush, UNIT, Offset.Zero, alpha = 1f - pulse * 0.6f)
    }
    onRoad(carWidth * (1.25f + 0.9f * (1f - squash)), screenHeadingDeg.toFloat()) {
        beamPaths.forEach { drawPath(it, beamBrush) }
    }
}

/**
 * The Garage car standing on the road at [center], mirrored to face the way it moves on screen.
 * Its tires, not the middle of the picture, are on the driver's position, with soft shadows under
 * and behind it.
 */
internal fun DrawScope.drawGroundedCar(
    marker: MarkerPicture,
    footing: MarkerFooting,
    center: Offset,
    carWidth: Float,
    facesRight: Boolean,
    tone: ColorFilter?
) {
    val side = carWidth / footing.width
    val mirror = if (facesRight) -1f else 1f
    scale(scaleX = mirror, scaleY = 1f, pivot = center) {
        marker.shadow?.let { shadow ->
            withTransform({
                translate(center.x, center.y)
                // Laid down on the road behind the car, always to the right: the light doesn't turn with the car.
                transform(Matrix().apply {
                    this[1, 0] = -CAST_LEAN * mirror
                    this[1, 1] = CAST_LENGTH
                })
            }) {
                val pad = side * MarkerBlend.SHADOW_PAD
                val across = (side + pad * 2).roundToInt()
                drawImage(
                    image = shadow,
                    dstOffset = IntOffset(
                        (-side * footing.centerX - pad).roundToInt(),
                        (-side * footing.groundY - pad).roundToInt()
                    ),
                    dstSize = IntSize(across, across),
                    alpha = CAST_ALPHA,
                    filterQuality = FilterQuality.Medium
                )
            }
        }
        withTransform({
            translate(center.x, center.y)
            // The car is seen from its front corner, so its shadow runs a little downhill to the front.
            rotate(-7f, Offset.Zero)
            scale(carWidth * 0.62f / UNIT, carWidth * 0.21f / UNIT, Offset.Zero)
        }) {
            drawCircle(contactBrush, UNIT, Offset.Zero)
        }
        drawImage(
            image = marker.image,
            dstOffset = IntOffset(
                (center.x - side * footing.centerX).roundToInt(),
                (center.y - side * footing.groundY).roundToInt()
            ),
            dstSize = IntSize(side.roundToInt(), side.roundToInt()),
            colorFilter = tone,
            filterQuality = FilterQuality.Medium
        )
    }
}

/** [groundedCarWidthDp] in pixels. */
internal fun DrawScope.groundedCarWidth(zoom: Double): Float = groundedCarWidthDp(zoom).dp.toPx()

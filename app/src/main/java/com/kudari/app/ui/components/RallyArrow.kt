package com.kudari.app.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.dp
import com.kudari.app.ui.theme.ElectricCyan
import kotlin.math.ceil
import kotlin.math.cos

/** Half the arrow's length at full size. */
private const val ARROW_DP = 19f

/** The arrow's shapes are this big, pointing up from the middle, and scaled into place. */
private const val UNIT = 100f

private fun shape(vararg points: Pair<Float, Float>) = Path().apply {
    points.forEachIndexed { i, (x, y) -> if (i == 0) moveTo(x * UNIT, y * UNIT) else lineTo(x * UNIT, y * UNIT) }
    close()
}

// Lazy, so plain unit tests can load this file.
private val outline by lazy { shape(0f to -1f, 0.78f to 0.82f, 0f to 0.44f, -0.78f to 0.82f) }
private val rightWing by lazy { shape(0f to -1f, 0.78f to 0.82f, 0f to 0.44f) }

private val Paper = Color(0xFFF8F6F0)
private val OrangeLit = Color(0xFFFB8B3C)
private val OrangeShade = Color(0xFFC2410C)
private val Side = Color(0xFF7C2D12)

/** How much shorter the arrow looks on a map tilted by [tiltDeg]. Less than the road, to keep it easy to read. */
internal fun arrowSquash(tiltDeg: Float): Float = (1f + cos(Math.toRadians(tiltDeg.toDouble())).toFloat()) / 2f

/**
 * The marker without a car: a folded paper plane arrow at [center] that points toward [headingDeg],
 * measured like in [drawMapCar]. [pulse] goes from 0 to 1.
 */
internal fun DrawScope.drawRallyArrow(
    center: Offset,
    headingDeg: Double,
    tiltDeg: Float,
    zoom: Double,
    pulse: Float
) {
    val size = ARROW_DP.dp.toPx() * mapCarScale(zoom)
    val squash = arrowSquash(tiltDeg)
    fun onMap(lift: Float, draw: DrawScope.() -> Unit) = withTransform({
        translate(center.x, center.y - lift)
        scale(size / UNIT, size / UNIT * squash, Offset.Zero)
        rotate(headingDeg.toFloat(), Offset.Zero)
    }, draw)

    onMap(0f) {
        drawCircle(ElectricCyan.copy(alpha = (1f - pulse) * 0.3f), UNIT * (0.9f + pulse), Offset.Zero)
    }
    // It floats a little over the road: a soft shadow, then its dark side, then the face.
    val thick = size * 0.16f
    for (i in 0..7) {
        onMap(-thick) { drawPath(outline, Color.Black.copy(alpha = 0.05f), style = Stroke(UNIT * (0.05f + i * 0.07f), join = StrokeJoin.Round)) }
    }
    // One layer per pixel, so the side has no steps.
    val layers = ceil(thick).toInt().coerceAtLeast(1)
    for (i in 0..layers) onMap(thick * i / layers) {
        drawPath(outline, Side)
        drawPath(outline, Side, style = Stroke(UNIT * 0.2f, join = StrokeJoin.Round))
    }
    onMap(thick) {
        drawPath(outline, Paper, style = Stroke(UNIT * 0.2f, join = StrokeJoin.Round))
        drawPath(outline, OrangeLit)
        drawPath(rightWing, OrangeShade)
    }
}

package com.kudari.app.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.dp
import com.kudari.app.ui.theme.ElectricCyan
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos

/** The looks the arrow can have. The map uses [CURRENT]. */
internal enum class RallyArrowLook {
    /** A folded paper plane in rally orange. */
    FOLDED,
    /** White with slanted orange and black stripes, like a rally car's livery. */
    LIVERY,
    /** Black with an orange edge and a chequered tail. */
    CHEQUERED;

    companion object {
        val CURRENT = CHEQUERED
    }
}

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

/** The white squares of the tail, slanted along with its edge. */
private val chequers by lazy {
    val cell = 0.17f
    // How far down the tail's edge is at x.
    fun edge(x: Float) = 0.44f + abs(x) * 0.49f
    Path().apply {
        for (row in 0..2) for (column in -5..4) {
            if ((row + column) and 1 != 0) continue
            val left = column * cell
            val right = left + cell
            addPath(shape(
                left to edge(left) - row * cell, right to edge(right) - row * cell,
                right to edge(right) - (row + 1) * cell, left to edge(left) - (row + 1) * cell
            ))
        }
    }
}

private val Ink = Color(0xFF0B0F17)
private val Paper = Color(0xFFF8F6F0)
private val OrangeLit = Color(0xFFFB8B3C)
private val OrangeShade = Color(0xFFC2410C)

/** How much shorter the arrow looks on a map tilted by [tiltDeg]. Less than the road, to keep it easy to read. */
internal fun arrowSquash(tiltDeg: Float): Float = (1f + cos(Math.toRadians(tiltDeg.toDouble())).toFloat()) / 2f

/**
 * The marker without a car: a paper plane arrow at [center] that points toward [headingDeg],
 * measured like in [drawMapCar]. [pulse] goes from 0 to 1.
 */
internal fun DrawScope.drawRallyArrow(
    center: Offset,
    headingDeg: Double,
    tiltDeg: Float,
    zoom: Double,
    pulse: Float,
    look: RallyArrowLook = RallyArrowLook.CURRENT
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
    val side = if (look == RallyArrowLook.FOLDED) Color(0xFF7C2D12) else Ink
    // One layer per pixel, so the side has no steps.
    val layers = ceil(thick).toInt().coerceAtLeast(1)
    for (i in 0..layers) onMap(thick * i / layers) {
        drawPath(outline, side)
        drawPath(outline, side, style = Stroke(UNIT * 0.2f, join = StrokeJoin.Round))
    }
    onMap(thick) {
        when (look) {
            RallyArrowLook.FOLDED -> {
                drawPath(outline, Paper, style = Stroke(UNIT * 0.2f, join = StrokeJoin.Round))
                drawPath(outline, OrangeLit)
                drawPath(rightWing, OrangeShade)
            }
            RallyArrowLook.LIVERY -> {
                drawPath(outline, Ink, style = Stroke(UNIT * 0.2f, join = StrokeJoin.Round))
                drawPath(outline, Paper)
                clipPath(outline) {
                    fun stripe(y: Float, color: Color, width: Float) = drawLine(
                        color, Offset(-UNIT, (y + 0.55f) * UNIT), Offset(UNIT, (y - 0.55f) * UNIT), UNIT * width
                    )
                    stripe(-0.1f, ElectricCyan, 0.3f)
                    stripe(0.17f, Ink, 0.12f)
                }
                drawPath(rightWing, Color.Black.copy(alpha = 0.16f))
            }
            RallyArrowLook.CHEQUERED -> {
                drawPath(outline, ElectricCyan, style = Stroke(UNIT * 0.22f, join = StrokeJoin.Round))
                drawPath(outline, Ink)
                clipPath(outline) { drawPath(chequers, Paper) }
                drawLine(ElectricCyan, Offset(0f, -UNIT * 0.62f), Offset(0f, -UNIT * 0.16f), UNIT * 0.1f, StrokeCap.Round)
            }
        }
    }
}

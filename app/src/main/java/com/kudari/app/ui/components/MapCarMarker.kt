package com.kudari.app.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.kudari.app.data.garage.MapCar
import com.kudari.app.data.garage.ToySheet
import com.kudari.app.ui.theme.ElectricCyan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Side of a toy car picture at full size. The car itself is about three quarters of it long. */
private const val TOY_DP = 72f

/** Radius of the badge's picture at full size, inside its ring. */
private const val BADGE_DP = 23f
private const val RING_DP = 3f

private const val NEAR_ZOOM = 16.5
private const val FAR_ZOOM = 13.0
private const val FAR_SCALE = 0.72f

/** The car shrinks as the map zooms out, but stays big enough to spot. 1 is full size. */
internal fun mapCarScale(zoom: Double): Float {
    val t = ((zoom - FAR_ZOOM) / (NEAR_ZOOM - FAR_ZOOM)).coerceIn(0.0, 1.0).toFloat()
    return FAR_SCALE + (1f - FAR_SCALE) * t
}

/**
 * The Garage car at the driver's position [center], pointing toward [headingDeg]: degrees clockwise
 * from the top of the screen, measured on the ground. [path] is only a scratch path to reuse.
 */
internal fun DrawScope.drawMapCar(
    car: MapCar,
    center: Offset,
    headingDeg: Double,
    tiltDeg: Float,
    zoom: Double,
    path: Path
) {
    val scale = mapCarScale(zoom)
    when (car) {
        is MapCar.Toy -> drawToyCar(car.sheet, center, headingDeg, tiltDeg, TOY_DP.dp.toPx() * scale)
        is MapCar.Badge -> drawCarBadge(car.face, center, headingDeg, tiltDeg, BADGE_DP.dp.toPx() * scale, RING_DP.dp.toPx() * scale, path)
    }
}

private fun DrawScope.drawToyCar(sheet: ImageBitmap, center: Offset, headingDeg: Double, tiltDeg: Float, side: Float) {
    val tilted = ToySheet.tiltShare(tiltDeg)
    // While the map tips over, the tilted picture fades in on top of the flat one.
    if (tilted < 1f) {
        drawToyFrame(sheet, ToySheet.FLAT_INDEX, false, headingDeg.toFloat(), center, 0.5f, side, 1f)
    }
    if (tilted > 0f) {
        val frame = ToySheet.turned(headingDeg)
        drawToyFrame(sheet, frame.index, frame.mirrored, frame.turnDeg, center, ToySheet.GROUND_Y, side, tilted)
    }
}

private fun DrawScope.drawToyFrame(
    sheet: ImageBitmap,
    index: Int,
    mirrored: Boolean,
    turnDeg: Float,
    center: Offset,
    groundY: Float,
    side: Float,
    alpha: Float
) {
    val cell = sheet.width / ToySheet.COLUMNS
    withTransform({
        translate(center.x, center.y)
        rotate(turnDeg, Offset.Zero)
        scale((if (mirrored) -side else side) / cell, side / cell, Offset.Zero)
    }) {
        drawImage(
            image = sheet,
            srcOffset = IntOffset(index % ToySheet.COLUMNS * cell, index / ToySheet.COLUMNS * cell),
            srcSize = IntSize(cell, cell),
            dstOffset = IntOffset(-cell / 2, -(cell * groundY).roundToInt()),
            dstSize = IntSize(cell, cell),
            alpha = alpha,
            filterQuality = FilterQuality.Medium
        )
    }
}

/** A round picture of the car, always upright, in a ring with a point that turns toward the heading. */
private fun DrawScope.drawCarBadge(
    face: ImageBitmap,
    center: Offset,
    headingDeg: Double,
    tiltDeg: Float,
    radius: Float,
    ring: Float,
    path: Path
) {
    val outer = radius + ring
    for (i in 0..7) {
        drawCircle(Color.Black.copy(alpha = 0.045f), outer + ring * i * 0.25f, Offset(center.x, center.y + ring * 1.2f))
    }
    // On a tilted map a heading on the ground looks squashed, and the point must match the road.
    val heading = Math.toRadians(headingDeg)
    val across = sin(heading)
    val up = cos(heading) * cos(Math.toRadians(tiltDeg.toDouble()))
    val angle = atan2(across, up)
    fun at(distance: Float, turn: Double) = Offset(
        center.x + (sin(angle + turn) * distance).toFloat(),
        center.y - (cos(angle + turn) * distance).toFloat()
    )
    val tip = at(outer * 1.4f, 0.0)
    val left = at(outer * 0.98f, -0.48)
    val right = at(outer * 0.98f, 0.48)
    path.rewind()
    path.moveTo(tip.x, tip.y)
    path.lineTo(left.x, left.y)
    path.lineTo(right.x, right.y)
    path.close()
    drawPath(path, ElectricCyan)
    drawCircle(ElectricCyan, outer, center)
    val side = (radius * 2f).roundToInt()
    drawImage(
        image = face,
        dstOffset = IntOffset((center.x - radius).roundToInt(), (center.y - radius).roundToInt()),
        dstSize = IntSize(side, side),
        filterQuality = FilterQuality.Medium
    )
}

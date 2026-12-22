package com.kudari.app.ui.components

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import com.kudari.app.navigation.RoadControlType
import kotlin.math.cos
import kotlin.math.sin

/** Half the height of a light or stop sign icon: full size on the street, smaller on a whole route. */
internal fun routeControlHalfDp(zoom: Double): Float = (6.5f + ((zoom - 12.0) * 1.5).toFloat()).coerceIn(6.5f, 11f)

/** A small traffic light or stop sign centered on [at]. [path] is scratch space reused every frame. */
internal fun DrawScope.drawRouteControl(type: RoadControlType, at: Offset, half: Float, path: Path) {
    val rim = 1.2.dp.toPx()
    when (type) {
        RoadControlType.TRAFFIC_LIGHT -> {
            val w = half * 0.62f
            drawRoundRect(
                color = Color.White,
                topLeft = Offset(at.x - w - rim, at.y - half - rim),
                size = Size((w + rim) * 2, (half + rim) * 2),
                cornerRadius = CornerRadius(w * 0.7f + rim)
            )
            drawRoundRect(
                color = Color(0xFF1B1D22),
                topLeft = Offset(at.x - w, at.y - half),
                size = Size(w * 2, half * 2),
                cornerRadius = CornerRadius(w * 0.7f)
            )
            val lamp = half * 0.25f
            drawCircle(Color(0xFFFF3B30), lamp, Offset(at.x, at.y - half * 0.6f))
            drawCircle(Color(0xFFFFC21A), lamp, at)
            drawCircle(Color(0xFF22C55E), lamp, Offset(at.x, at.y + half * 0.6f))
        }
        RoadControlType.STOP_SIGN -> {
            fun octagon(radius: Float) {
                path.rewind()
                for (k in 0 until 8) {
                    val a = Math.toRadians(22.5 + 45.0 * k)
                    val x = at.x + (cos(a) * radius).toFloat()
                    val y = at.y + (sin(a) * radius).toFloat()
                    if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
            }
            octagon(half + rim)
            drawPath(path, Color.White)
            octagon(half)
            drawPath(path, Color(0xFFC81E1E))
            // A white bar stands in for the word, which is unreadable at this size.
            drawRoundRect(
                color = Color.White,
                topLeft = Offset(at.x - half * 0.58f, at.y - half * 0.17f),
                size = Size(half * 1.16f, half * 0.34f),
                cornerRadius = CornerRadius(half * 0.08f)
            )
        }
    }
}

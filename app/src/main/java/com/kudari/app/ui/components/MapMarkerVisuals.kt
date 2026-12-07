package com.kudari.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.LocalHospital
import androidx.compose.material.icons.rounded.LocalPolice
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.Traffic
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.kudari.app.model.PoiCategory
import com.kudari.app.model.PoiShape
import com.kudari.app.model.RoadReportType
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Icon drawn inside a place marker. */
val PoiCategory.icon: ImageVector
    get() = when (this) {
        PoiCategory.FOOD_DRINK -> Icons.Rounded.Restaurant
        PoiCategory.GAS -> Icons.Rounded.LocalGasStation
        PoiCategory.AUTO_PARTS -> Icons.Rounded.Build
        PoiCategory.SHOPPING -> Icons.Rounded.ShoppingCart
        PoiCategory.HEALTH -> Icons.Rounded.LocalHospital
    }

/** Icon drawn inside a road alert marker and on the report buttons. */
val RoadReportType.icon: ImageVector
    get() = when (this) {
        RoadReportType.POLICE -> Icons.Rounded.LocalPolice
        RoadReportType.ACCIDENT -> Icons.Rounded.DirectionsCar
        RoadReportType.HAZARD -> Icons.Rounded.Warning
        RoadReportType.TRAFFIC_JAM -> Icons.Rounded.Traffic
        RoadReportType.SPEED_CAMERA -> Icons.Rounded.PhotoCamera
    }

/** One-line explanation shown on the report buttons. */
val RoadReportType.hint: String
    get() = when (this) {
        RoadReportType.POLICE -> "Officer or speed trap"
        RoadReportType.ACCIDENT -> "Crash on the road"
        RoadReportType.HAZARD -> "Debris, pothole, stalled car"
        RoadReportType.TRAFFIC_JAM -> "Slow or stopped traffic"
        RoadReportType.SPEED_CAMERA -> "Fixed or mobile camera"
    }

/**
 * Outline for a marker shape, centered on ([cx], [cy]) with "radius" [r]. Every shape is sized so
 * it looks about as big as the others.
 */
fun poiShapePath(shape: PoiShape, cx: Float, cy: Float, r: Float, path: Path = Path()): Path {
    path.reset()
    when (shape) {
        PoiShape.CIRCLE -> path.addOval(androidx.compose.ui.geometry.Rect(Offset(cx, cy), r * 0.92f))
        PoiShape.DIAMOND -> {
            path.moveTo(cx, cy - r * 1.08f)
            path.lineTo(cx + r * 1.08f, cy)
            path.lineTo(cx, cy + r * 1.08f)
            path.lineTo(cx - r * 1.08f, cy)
            path.close()
        }
        PoiShape.SQUARE -> {
            val h = r * 0.82f
            path.addRoundRect(
                androidx.compose.ui.geometry.RoundRect(
                    left = cx - h, top = cy - h, right = cx + h, bottom = cy + h,
                    radiusX = r * 0.22f, radiusY = r * 0.22f
                )
            )
        }
        PoiShape.TRIANGLE -> {
            // Point-up triangle, nudged down so its visual center sits on the coordinate.
            val rr = r * 1.18f
            val oy = r * 0.18f
            for (i in 0 until 3) {
                val a = -PI / 2 + i * 2 * PI / 3
                val x = cx + (rr * cos(a)).toFloat()
                val y = cy + oy + (rr * sin(a)).toFloat()
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
        }
        PoiShape.HEXAGON -> {
            for (i in 0 until 6) {
                val a = -PI / 2 + i * PI / 3
                val x = cx + (r * cos(a)).toFloat()
                val y = cy + (r * sin(a)).toFloat()
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
        }
    }
    return path
}

/** Compose [Shape] for a marker shape, for UI badges that match the map markers. */
fun poiShape(shape: PoiShape): Shape = object : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = minOf(size.width, size.height) / 2f / 1.08f
        return Outline.Generic(poiShapePath(shape, size.width / 2f, size.height / 2f, r))
    }
}

/** Small colored shape with the category icon, matching the map marker. */
@Composable
fun PoiCategoryBadge(
    category: PoiCategory,
    isDarkTheme: Boolean,
    size: Dp = 28.dp,
    modifier: Modifier = Modifier
) {
    val color = if (isDarkTheme) category.pinColorDark else category.pinColorLight
    val shape = poiShape(category.shape)
    Box(
        modifier = modifier
            .size(size)
            .background(color, shape)
            .border(1.5.dp, Color.White.copy(alpha = 0.9f), shape),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = category.icon,
            contentDescription = category.displayName,
            tint = Color.White,
            modifier = Modifier.size(size * 0.5f)
        )
    }
}

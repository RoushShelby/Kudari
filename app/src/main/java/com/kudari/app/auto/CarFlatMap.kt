package com.kudari.app.auto

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.kudari.app.data.GpsTelemetryManager
import com.kudari.app.data.MapTileCache
import com.kudari.app.data.VectorMapTileEngine
import com.kudari.app.model.GeoPointData
import com.kudari.app.model.MapStyle
import com.kudari.app.model.RouteLineStyle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.Collections
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.sinh
import kotlin.math.tan

private const val TILE_PX = 256.0

/** The simple map seen straight from above, north up, with [centerX], [centerY] on the camera's spot. */
internal class FlatCarProjection(
    val centerLat: Double,
    val centerLng: Double,
    override val zoom: Double,
    density: Float,
    val centerX: Float,
    val centerY: Float
) : CarProjection {
    override val bearingDeg = 0.0
    override val tiltDeg = 0f

    /** The tiles know no screen density, so they are zoomed in by it. */
    val tileZoom = (zoom + log2(density.toDouble())).coerceIn(3.0, 20.0)
    private val world = TILE_PX * 2.0.pow(tileZoom)
    val left = x(centerLng) * world - centerX
    val top = y(centerLat) * world - centerY

    override fun toScreen(lat: Double, lng: Double) =
        Offset((x(lng) * world - left).toFloat(), (y(lat) * world - top).toFloat())

    override fun inFront(lat: Double, lng: Double) = true

    /** Where the camera is after the map is dragged by [dx], [dy] pixels. */
    fun moved(dx: Float, dy: Float): Pair<Double, Double> {
        val nx = x(centerLng) + dx / world
        val ny = (y(centerLat) + dy / world).coerceIn(0.0, 1.0)
        return Math.toDegrees(atan(sinh(PI - 2.0 * PI * ny))) to nx * 360.0 - 180.0
    }

    private companion object {
        fun x(lng: Double) = (lng + 180.0) / 360.0
        fun y(lat: Double): Double {
            val rad = Math.toRadians(lat.coerceIn(-85.0511, 85.0511))
            return (1.0 - ln(tan(rad) + 1.0 / cos(rad)) / PI) / 2.0
        }
    }
}

/**
 * The simple map the car had before the 3D one, drawn without the graphics chip. It stands in
 * whenever the 3D map can't start or stops sending pictures, so the car screen is never empty.
 */
internal class CarFlatMap(private val scope: CoroutineScope, private val onTile: () -> Unit) {
    private val engine by lazy { MapTileCache().vectorTileEngine }
    private val pending = Collections.synchronizedSet(HashSet<String>())
    private val box = RectF()
    private val tilePaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()

    fun draw(
        canvas: Canvas,
        width: Int,
        height: Int,
        density: Float,
        projection: FlatCarProjection,
        dark: Boolean,
        snap: AutoTelemetrySnapshot,
        car: GeoPointData?
    ) {
        drawTiles(canvas, width, height, projection, dark, snap.mapStyle)
        snap.otherRoutes.forEach {
            stroke(canvas, projection, it.points, CarMapLines.OTHER_WIDTH * density, CarLineLook.otherRoute, 0.45f, 1.4f to 0.9f)
        }
        snap.activeRoute?.let {
            stroke(canvas, projection, it.points, CarMapLines.CASING_WIDTH * density, CarLineLook.routeCasing, 0.75f)
            stroke(canvas, projection, it.points, CarMapLines.ROUTE_WIDTH * density, CarLineLook.routeColor(it.congestionLevel))
        }
        val last = snap.trackedPath.lastOrNull() ?: return
        val joins = car != null && GpsTelemetryManager.haversineMeters(last.lat, last.lng, car.lat, car.lng) in 0.5..80.0
        val trail = if (joins && car != null) snap.trackedPath + car else snap.trackedPath
        val base = snap.lineWidthDp * CarMapLines.TRAIL_SCALE * density
        for (part in CarLineLook.strokes(snap.lineStyle, snap.lineColor.color)) {
            if (part.color == null && snap.lineStyle == RouteLineStyle.SPEED_HEATMAP) {
                for ((color, run) in CarLineLook.speedRuns(trail, snap.activeSpeedLimitMph.toDouble())) {
                    stroke(canvas, projection, run, base * part.width, color)
                }
            } else {
                stroke(canvas, projection, trail, base * part.width, part.color ?: continue, part.alpha, part.dash, part.round)
            }
        }
    }

    private fun stroke(
        canvas: Canvas,
        projection: FlatCarProjection,
        points: List<GeoPointData>,
        width: Float,
        color: Color,
        alpha: Float = 1f,
        dash: Pair<Float, Float>? = null,
        round: Boolean = true
    ) {
        if (points.size < 2) return
        path.rewind()
        points.forEachIndexed { i, p ->
            val at = projection.toScreen(p.lat, p.lng)
            if (i == 0) path.moveTo(at.x, at.y) else path.lineTo(at.x, at.y)
        }
        line.color = color.copy(alpha = alpha).toArgb()
        line.strokeWidth = width
        line.strokeCap = if (round) Paint.Cap.ROUND else Paint.Cap.BUTT
        line.pathEffect = dash?.let { (on, off) -> DashPathEffect(floatArrayOf(on * width, off * width), 0f) }
        canvas.drawPath(path, line)
    }

    private fun drawTiles(
        canvas: Canvas,
        width: Int,
        height: Int,
        projection: FlatCarProjection,
        dark: Boolean,
        mapStyle: MapStyle
    ) {
        // Satellite has no simple version.
        val style = if (mapStyle.resolveVectorTheme(dark) == null) MapStyle.MODERN else mapStyle
        val theme = style.resolveVectorTheme(dark) ?: return
        canvas.drawColor(theme.ground.toArgb())
        val z = floor(projection.tileZoom).toInt().coerceIn(2, VectorMapTileEngine.MAX_VECTOR_ZOOM)
        val side = TILE_PX * 2.0.pow(projection.tileZoom - z)
        val count = 1 shl z
        val key = "${style.name}_${if (dark) "dark" else "light"}"
        val rows = floor(projection.top / side).toInt().coerceAtLeast(0)..
            floor((projection.top + height) / side).toInt().coerceAtMost(count - 1)
        for (tx in floor(projection.left / side).toInt()..floor((projection.left + width) / side).toInt()) {
            val x = Math.floorMod(tx, count)
            for (y in rows) {
                val left = (tx * side - projection.left).toFloat()
                val top = (y * side - projection.top).toFloat()
                box.set(left, top, left + side.toFloat() + 0.75f, top + side.toFloat() + 0.75f)
                val tile = engine.getRenderedBitmap(key, z, x, y)
                if (tile != null) {
                    canvas.drawBitmap(tile, null, box, tilePaint)
                    continue
                }
                engine.findFallbackBitmap(key, z, x, y)?.let { canvas.drawBitmap(it.bitmap, it.srcRect, box, tilePaint) }
                val request = "${key}_${z}_${x}_$y"
                if (engine.isRenderPending(key, z, x, y) || !pending.add(request)) continue
                scope.launch {
                    try {
                        if (engine.fetchAndRenderTile(key, theme, z, x, y)) onTile()
                    } finally {
                        pending.remove(request)
                    }
                }
            }
        }
    }
}

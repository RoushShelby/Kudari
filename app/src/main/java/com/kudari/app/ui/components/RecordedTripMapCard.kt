package com.kudari.app.ui.components

import com.kudari.app.ui.theme.kudariShadow
import com.kudari.app.ui.theme.kudariShape
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.SatelliteAlt
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kudari.app.data.DecodedVectorTile
import com.kudari.app.data.MapTileCache
import com.kudari.app.data.VectorMapTileEngine
import com.kudari.app.model.MapStyle
import com.kudari.app.model.RouteLineColor
import com.kudari.app.model.RouteLineStyle
import com.kudari.app.model.RoutePointSample
import com.kudari.app.ui.theme.ElectricCyan
import com.kudari.app.ui.theme.HyperMint
import com.kudari.app.ui.theme.InkPrimary
import com.kudari.app.ui.theme.SignalCrimson
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.tan

private const val REPLAY_TILE_PX = 256.0

data class ReplayCarPose(
    val lat: Double,
    val lng: Double,
    val bearingDeg: Float,
    val routeProgressIndex: Int
)

/**
 * Computes interpolated car position and heading along the recorded route for a normalized
 * progress fraction in [0f, 1f].
 */
fun interpolateRoutePose(
    routePoints: List<RoutePointSample>,
    progressFraction: Float
): ReplayCarPose? {
    if (routePoints.isEmpty()) return null
    if (routePoints.size == 1) {
        val p = routePoints.first()
        return ReplayCarPose(p.lat, p.lng, 0f, 0)
    }

    val clamped = progressFraction.coerceIn(0f, 1f)
    val exactIdx = clamped * routePoints.lastIndex
    val idx0 = floor(exactIdx).toInt().coerceIn(0, routePoints.lastIndex - 1)
    val idx1 = (idx0 + 1).coerceAtMost(routePoints.lastIndex)
    val frac = (exactIdx - idx0).toDouble()

    val p0 = routePoints[idx0]
    val p1 = routePoints[idx1]
    val lat = p0.lat + (p1.lat - p0.lat) * frac
    val lng = p0.lng + (p1.lng - p0.lng) * frac

    // Look slightly ahead/behind for a stable heading vector
    val lookBack = routePoints[(idx0 - 1).coerceAtLeast(0)]
    val lookAhead = routePoints[(idx1 + 1).coerceAtMost(routePoints.lastIndex)]
    val bearing = computeRouteBearingDeg(lookBack.lat, lookBack.lng, lookAhead.lat, lookAhead.lng)

    return ReplayCarPose(
        lat = lat,
        lng = lng,
        bearingDeg = bearing,
        routeProgressIndex = idx1
    )
}

private fun computeRouteBearingDeg(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Float {
    val phi1 = Math.toRadians(lat1)
    val phi2 = Math.toRadians(lat2)
    val dLon = Math.toRadians(lng2 - lng1)
    val y = sin(dLon) * cos(phi2)
    val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLon)
    return (((Math.toDegrees(atan2(y, x)) + 360.0) % 360.0)).toFloat()
}

/** What the replay map shows: its middle, zoom, and the compass direction at the top. */
internal data class ReplayCamera(
    val lat: Double,
    val lng: Double,
    val zoom: Double,
    val bearingDeg: Double
) {
    /**
     * The camera after one step of a gesture. The spot that was under the fingers stays under them
     * while the map pans, zooms and turns. [touchX] and [touchY] are the fingers' new position in
     * pixels from the middle of the map, and [rotateDeg] is added to the bearing.
     */
    fun afterGesture(
        touchX: Double,
        touchY: Double,
        panX: Double,
        panY: Double,
        zoomDelta: Double,
        rotateDeg: Double
    ): ReplayCamera {
        val newZoom = (zoom + zoomDelta).coerceIn(3.5, 18.0)
        val newBearing = ((bearingDeg + rotateDeg) % 360.0 + 360.0) % 360.0
        val worldOld = REPLAY_TILE_PX * 2.0.pow(zoom)
        val worldNew = REPLAY_TILE_PX * 2.0.pow(newZoom)
        val (fromX, fromY) = screenToWorldOffset(touchX - panX, touchY - panY, bearingDeg)
        val (toX, toY) = screenToWorldOffset(touchX, touchY, newBearing)
        val growth = worldNew / worldOld
        val newCenterX = (replayLngToWorldX(lng, worldOld) + fromX) * growth - toX
        val newCenterY = (replayLatToWorldY(lat, worldOld) + fromY) * growth - toY
        return ReplayCamera(
            lat = replayWorldYToLat(newCenterY, worldNew).coerceIn(-84.5, 84.5),
            lng = replayWrapLng(replayWorldXToLng(newCenterX, worldNew)),
            zoom = newZoom,
            bearingDeg = newBearing
        )
    }

    private fun screenToWorldOffset(x: Double, y: Double, bearing: Double): Pair<Double, Double> {
        val rad = Math.toRadians(bearing)
        return (x * cos(rad) - y * sin(rad)) to (x * sin(rad) + y * cos(rad))
    }
}

private data class FitCameraParams(
    val centerLat: Double,
    val centerLng: Double,
    val zoom: Double
)

/**
 * Center and zoom that fit the whole route inside a map of [widthPx] x [heightPx], with a margin
 * all round and room for the buttons down the right edge. Worked out in map (Mercator) pixels, so
 * a short drive fills the box instead of sitting small in the middle of a zoomed-out map.
 */
internal fun fitRouteCameraForSize(
    lats: List<Double>,
    lngs: List<Double>,
    widthPx: Float,
    heightPx: Float,
    rightInsetPx: Float = 0f
): Triple<Double, Double, Double>? {
    if (lats.isEmpty() || lngs.size != lats.size || widthPx <= 0f || heightPx <= 0f) return null
    val world = REPLAY_TILE_PX
    val xs = lngs.map { replayLngToWorldX(it, world) }
    val ys = lats.map { replayLatToWorldY(it, world) }
    val minX = xs.min()
    val maxX = xs.max()
    val minY = ys.min()
    val maxY = ys.max()
    val usableW = (widthPx - rightInsetPx) * 0.84f
    val usableH = heightPx * 0.80f
    // A drive that barely moved still gets a street-level view, not an endless zoom.
    val spanX = (maxX - minX).coerceAtLeast(1e-5)
    val spanY = (maxY - minY).coerceAtLeast(1e-5)
    val zoom = (ln(minOf(usableW / spanX, usableH / spanY)) / ln(2.0)).coerceIn(3.5, 17.0)
    // Shift the center right by half the button column so the route sits in the clear part.
    val scale = 2.0.pow(zoom)
    val centerX = (minX + maxX) / 2.0 + (rightInsetPx / 2.0) / scale
    val centerY = (minY + maxY) / 2.0
    return Triple(replayWorldYToLat(centerY, world), replayWorldXToLng(centerX, world), zoom)
}

private fun computeFitRouteCamera(points: List<RoutePointSample>): FitCameraParams {
    if (points.isEmpty()) return FitCameraParams(30.2672, -97.7431, 13.0)
    val minLat = points.minOf { it.lat }
    val maxLat = points.maxOf { it.lat }
    val minLng = points.minOf { it.lng }
    val maxLng = points.maxOf { it.lng }
    val centerLat = (minLat + maxLat) / 2.0
    val centerLng = (minLng + maxLng) / 2.0
    val latSpan = (maxLat - minLat).coerceAtLeast(0.0012)
    val lngSpan = (maxLng - minLng).coerceAtLeast(0.0012)

    // Estimate zoom level to comfortably fit route with ~25% padding in a ~320x260dp card
    val latZoom = ln(160.0 / latSpan) / ln(2.0)
    val lngZoom = ln(260.0 / lngSpan) / ln(2.0)
    val zoom = minOf(latZoom, lngZoom).coerceIn(10.0, 16.2)
    return FitCameraParams(centerLat, centerLng, zoom)
}

/** A road drawn on the map, in one color. */
class MapRoad(val lats: DoubleArray, val lngs: DoubleArray, val color: Color, val glows: Boolean = false) {
    val north = lats.maxOrNull() ?: 0.0
    val south = lats.minOrNull() ?: 0.0
    val east = lngs.maxOrNull() ?: 0.0
    val west = lngs.minOrNull() ?: 0.0
}

/**
 * Renders the saved drive's recorded route directly on real OpenFreeMap vector tiles (or Satellite
 * imagery) with pinch-to-zoom, two-finger rotation, panning, continuous Speed Heatmap gradient support, and synchronized
 * moving-car Drive Replay.
 */
@Composable
fun RecordedTripMapCanvas(
    routePoints: List<RoutePointSample>,
    tileCache: MapTileCache,
    initialMapStyle: MapStyle,
    isDarkTheme: Boolean,
    lineStyle: RouteLineStyle,
    lineColor: RouteLineColor,
    speedLimitMph: Double,
    progressFraction: Float,
    isReplaying: Boolean,
    mapHeight: Dp? = 270.dp,
    modifier: Modifier = Modifier,
    /** Roads drawn under the route, or on their own when there is no route. */
    roads: List<MapRoad> = emptyList(),
    /** A tap on the map, with how many meters a finger's width is there. */
    onTap: ((lat: Double, lng: Double, reachMeters: Double) -> Unit)? = null
) {
    val fitPoints = remember(routePoints, roads) {
        routePoints.ifEmpty {
            roads.flatMap { road -> road.lats.indices.map { RoutePointSample(road.lats[it], road.lngs[it], 0.0) } }
        }
    }
    val fitCamera = remember(fitPoints) { computeFitRouteCamera(fitPoints) }
    var centerLat by remember(fitPoints) { mutableDoubleStateOf(fitCamera.centerLat) }
    var centerLng by remember(fitPoints) { mutableDoubleStateOf(fitCamera.centerLng) }
    var zoomLevel by remember(fitPoints) { mutableDoubleStateOf(fitCamera.zoom) }
    // Compass direction at the top of the map, turned with two fingers. Playback never changes it.
    var mapBearing by remember(fitPoints) { mutableDoubleStateOf(0.0) }
    val currentOnTap by rememberUpdatedState(onTap)
    var followCar by remember { mutableStateOf(false) }
    // Fit the route to the real size of the map once it is measured (and again after rotation).
    var boxSizePx by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val rightInsetPx = with(androidx.compose.ui.platform.LocalDensity.current) { 56.dp.toPx() }
    fun fitToBox(): Boolean {
        val fit = fitRouteCameraForSize(
            fitPoints.map { it.lat },
            fitPoints.map { it.lng },
            boxSizePx.width.toFloat(),
            boxSizePx.height.toFloat(),
            rightInsetPx
        ) ?: return false
        centerLat = fit.first
        centerLng = fit.second
        zoomLevel = fit.third
        // The fit is worked out north-up, so it also turns the map back to north.
        mapBearing = 0.0
        return true
    }
    LaunchedEffect(fitPoints, boxSizePx) {
        if (!followCar) fitToBox()
    }
    var useSatellite by remember(initialMapStyle) { mutableStateOf(initialMapStyle == MapStyle.SATELLITE) }

    val activeMapStyle = if (useSatellite) {
        MapStyle.SATELLITE
    } else if (initialMapStyle == MapStyle.SATELLITE) {
        MapStyle.MODERN
    } else {
        initialMapStyle
    }

    val replayPose = remember(routePoints, progressFraction) {
        interpolateRoutePose(routePoints, progressFraction)
    }

    LaunchedEffect(replayPose, followCar, isReplaying) {
        if (followCar && replayPose != null) {
            centerLat = replayPose.lat
            centerLng = replayPose.lng
            if (zoomLevel < 14.5) zoomLevel = 15.0
        }
    }

    val scope = rememberCoroutineScope()
    var tileRevision by remember { mutableIntStateOf(0) }
    val pendingKeys = remember { mutableSetOf<String>() }
    val dstRectF = remember { RectF() }
    val tileBitmapPaint = remember {
        Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG).apply { isAntiAlias = true }
    }
    val labelTextPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
    }
    val labelHaloPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
    }
    val reusableFullPath = remember { Path() }
    val reusableTraveledPath = remember { Path() }
    val reusableConePath = remember { Path() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(if (mapHeight != null) Modifier.height(mapHeight) else Modifier)
            .clip(kudariShape(10.dp))
            .onSizeChanged { boxSizePx = it }
            .testTag("recorded_trip_map_canvas")
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var wandered = 0f
                        var lifted = down.uptimeMillis
                        val lock = TwoFingerGestureLock()
                        do {
                            val event = awaitPointerEvent()
                            val pan = event.calculatePan()
                            wandered += pan.getDistance() + if (event.changes.size > 1) viewConfiguration.touchSlop else 0f
                            lifted = event.changes.maxOf { it.uptimeMillis }
                            val twoFingers = event.changes.count { it.pressed } >= 2
                            // Same feel as the drive map: a twist doesn't zoom, a pinch doesn't spin.
                            val step = if (twoFingers) {
                                lock.update(event.calculateZoom(), event.calculateRotation())
                            } else {
                                null
                            }
                            val zoomDelta = step?.zoomLevels ?: 0.0
                            val rotateDeg = step?.rotateDeg ?: 0.0
                            // Twisting while following the car turns the map around the car and
                            // keeps following. A pan or pinch lets go of it.
                            val turnAroundCar = followCar && twoFingers && zoomDelta == 0.0
                            if (pan != Offset.Zero || zoomDelta != 0.0 || rotateDeg != 0.0) {
                                val centroid = event.calculateCentroid(useCurrent = true)
                                val anchored = !turnAroundCar && centroid != Offset.Unspecified
                                if (!turnAroundCar) followCar = false
                                val next = ReplayCamera(centerLat, centerLng, zoomLevel, mapBearing).afterGesture(
                                    touchX = if (anchored) centroid.x - size.width / 2.0 else 0.0,
                                    touchY = if (anchored) centroid.y - size.height / 2.0 else 0.0,
                                    panX = if (turnAroundCar) 0.0 else pan.x.toDouble(),
                                    panY = if (turnAroundCar) 0.0 else pan.y.toDouble(),
                                    zoomDelta = zoomDelta,
                                    rotateDeg = rotateDeg
                                )
                                zoomLevel = next.zoom
                                mapBearing = next.bearingDeg
                                centerLat = next.lat
                                centerLng = next.lng
                                event.changes.forEach { it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                        val tapped = currentOnTap
                        if (tapped != null && wandered < viewConfiguration.touchSlop &&
                            lifted - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis
                        ) {
                            // Where the map would be centered if the tapped spot were dragged to its middle.
                            val spot = ReplayCamera(centerLat, centerLng, zoomLevel, mapBearing).afterGesture(
                                touchX = 0.0,
                                touchY = 0.0,
                                panX = size.width / 2.0 - down.position.x,
                                panY = size.height / 2.0 - down.position.y,
                                zoomDelta = 0.0,
                                rotateDeg = 0.0
                            )
                            val metersPerPx = 40_075_017.0 * cos(Math.toRadians(centerLat)) / (REPLAY_TILE_PX * 2.0.pow(zoomLevel))
                            tapped(spot.lat, spot.lng, metersPerPx * 24.dp.toPx())
                        }
                    }
                }
        ) {
            @Suppress("UNUSED_VARIABLE")
            val rev = tileRevision

            val vectorTheme = activeMapStyle.resolveVectorTheme(isDarkTheme)
            val zInt = if (vectorTheme != null) {
                floor(zoomLevel).toInt().coerceIn(2, VectorMapTileEngine.MAX_VECTOR_ZOOM)
            } else {
                floor(zoomLevel).toInt().coerceIn(2, 18)
            }
            val scale = 2.0.pow(zoomLevel - zInt)
            val tileDrawPx = REPLAY_TILE_PX * scale
            val worldSizeAtZ = REPLAY_TILE_PX * 2.0.pow(zInt)
            val worldSize = worldSizeAtZ * scale
            val centerWorldX = replayLngToWorldX(centerLng, worldSizeAtZ) * scale
            val centerWorldY = replayLatToWorldY(centerLat, worldSizeAtZ) * scale
            val topLeftWorldX = centerWorldX - size.width / 2.0
            val topLeftWorldY = centerWorldY - size.height / 2.0

            // Turned, the box's corners reach past its unturned edges, so load tiles out to there.
            val turnDeg = -mapBearing
            val turnCos = cos(Math.toRadians(turnDeg))
            val turnSin = sin(Math.toRadians(turnDeg))
            val reachX = (size.width * abs(turnCos) + size.height * abs(turnSin)) / 2.0
            val reachY = (size.width * abs(turnSin) + size.height * abs(turnCos)) / 2.0

            /** Where a point of the north-up map lands on the turned map. */
            fun turned(x: Double, y: Double): Offset {
                val dx = x - size.width / 2.0
                val dy = y - size.height / 2.0
                return Offset(
                    (size.width / 2.0 + dx * turnCos - dy * turnSin).toFloat(),
                    (size.height / 2.0 + dx * turnSin + dy * turnCos).toFloat()
                )
            }

            val maxTileIndex = (1 shl zInt)
            val minTileX = floor((centerWorldX - reachX) / tileDrawPx).toInt()
            val maxTileX = floor((centerWorldX + reachX) / tileDrawPx).toInt()
            val minTileY = floor((centerWorldY - reachY) / tileDrawPx).toInt().coerceAtLeast(0)
            val maxTileY = floor((centerWorldY + reachY) / tileDrawPx).toInt().coerceAtMost(maxTileIndex - 1)

            val visibleRoadLabelTiles = ArrayList<Triple<DecodedVectorTile, Float, Float>>()

            // 1. Real Map Tiles (OpenFreeMap Vector or Esri Satellite)
            if (vectorTheme != null) {
                drawRect(color = vectorTheme.ground)
                var drewTile = false
                drawIntoCanvas { canvas ->
                    val nc = canvas.nativeCanvas
                    val engine = tileCache.vectorTileEngine
                    val styleKey = "${activeMapStyle.name}_${if (isDarkTheme) "dark" else "light"}"

                    nc.save()
                    nc.rotate(turnDeg.toFloat(), size.width / 2f, size.height / 2f)
                    for (tx in minTileX..maxTileX) {
                        val wrappedX = ((tx % maxTileIndex) + maxTileIndex) % maxTileIndex
                        val originX = (tx * tileDrawPx - topLeftWorldX).toFloat()
                        for (ty in minTileY..maxTileY) {
                            val originY = (ty * tileDrawPx - topLeftWorldY).toFloat()
                            val tilePxF = tileDrawPx.toFloat()
                            dstRectF.set(originX, originY, originX + tilePxF + 0.75f, originY + tilePxF + 0.75f)

                            val bmp = engine.getRenderedBitmap(styleKey, zInt, wrappedX, ty)
                            if (bmp != null) {
                                nc.drawBitmap(bmp, null, dstRectF, tileBitmapPaint)
                                drewTile = true
                                engine.getCachedTile(zInt, wrappedX, ty)?.let { decoded ->
                                    visibleRoadLabelTiles.add(Triple(decoded, originX, originY))
                                }
                            } else {
                                val fallback = engine.findFallbackBitmap(styleKey, zInt, wrappedX, ty)
                                if (fallback != null) {
                                    nc.drawBitmap(fallback.bitmap, fallback.srcRect, dstRectF, tileBitmapPaint)
                                    drewTile = true
                                }
                                val reqKey = "rp_v_${styleKey}_${zInt}_${wrappedX}_${ty}"
                                if (!engine.isRenderPending(styleKey, zInt, wrappedX, ty) && pendingKeys.add(reqKey)) {
                                    scope.launch {
                                        try {
                                            if (engine.fetchAndRenderTile(styleKey, vectorTheme, zInt, wrappedX, ty)) {
                                                tileRevision += 1
                                            }
                                        } finally {
                                            pendingKeys.remove(reqKey)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    nc.restore()

                    // Draw crisp major road names over the vector tiles so the driver sees exact streets.
                    // They stay upright when the map is turned.
                    if (visibleRoadLabelTiles.isNotEmpty()) {
                        val textPx = 10.dp.toPx()
                        labelTextPaint.textSize = textPx
                        labelTextPaint.color = vectorTheme.labelText.toArgb()
                        labelHaloPaint.textSize = textPx
                        labelHaloPaint.color = vectorTheme.labelHalo.toArgb()
                        labelHaloPaint.strokeWidth = 2.8.dp.toPx()

                        val placedNames = HashSet<String>()
                        val placedBoxes = ArrayList<RectF>()
                        val tileScale = tileDrawPx.toFloat()

                        for ((decoded, ox, oy) in visibleRoadLabelTiles) {
                            if (placedBoxes.size >= 10) break
                            for (lbl in decoded.roadLabels) {
                                if (placedBoxes.size >= 10) break
                                val name = lbl.text.trim()
                                if (name.length < 2 || !placedNames.add(name)) continue
                                val (sx, sy) = turned(
                                    (ox + lbl.anchorX * tileScale).toDouble(),
                                    (oy + lbl.anchorY * tileScale).toDouble()
                                )
                                if (sx < 36f || sx > size.width - 36f || sy < 36f || sy > size.height - 32f) continue
                                val halfW = labelTextPaint.measureText(name) * 0.5f + 8f
                                val halfH = textPx * 0.8f
                                val box = RectF(sx - halfW, sy - halfH, sx + halfW, sy + halfH)
                                if (placedBoxes.any { RectF.intersects(it, box) }) continue
                                placedBoxes.add(box)
                                nc.drawText(name, sx, sy, labelHaloPaint)
                                nc.drawText(name, sx, sy, labelTextPaint)
                            }
                        }
                    }
                }
                if (!drewTile) {
                    val step = 48.dp.toPx()
                    var gx = 0f
                    while (gx < size.width) {
                        drawLine(vectorTheme.grid, Offset(gx, 0f), Offset(gx, size.height), 1f)
                        gx += step
                    }
                    var gy = 0f
                    while (gy < size.height) {
                        drawLine(vectorTheme.grid, Offset(0f, gy), Offset(size.width, gy), 1f)
                        gy += step
                    }
                }
            } else {
                drawRect(color = activeMapStyle.fallbackBgColor)
                rotate(turnDeg.toFloat()) {
                    for (tx in minTileX..maxTileX) {
                        val wrappedX = ((tx % maxTileIndex) + maxTileIndex) % maxTileIndex
                        for (ty in minTileY..maxTileY) {
                            val cached = tileCache.getCachedTile(activeMapStyle, zInt, wrappedX, ty)
                            if (cached != null) {
                                val left = (tx * tileDrawPx - topLeftWorldX).roundToInt()
                                val top = (ty * tileDrawPx - topLeftWorldY).roundToInt()
                                val dim = tileDrawPx.roundToInt() + 1
                                drawImage(
                                    image = cached,
                                    dstOffset = IntOffset(left, top),
                                    dstSize = IntSize(dim, dim)
                                )
                            } else {
                                val reqKey = "rp_r_${activeMapStyle.name}_${zInt}_${wrappedX}_${ty}"
                                if (!tileCache.isTilePending(activeMapStyle, zInt, wrappedX, ty) && pendingKeys.add(reqKey)) {
                                    scope.launch {
                                        try {
                                            if (tileCache.fetchTile(activeMapStyle, zInt, wrappedX, ty) != null) {
                                                tileRevision += 1
                                            }
                                        } finally {
                                            pendingKeys.remove(reqKey)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            fun toScreen(lat: Double, lng: Double): Offset {
                val wx = replayLngToWorldX(lng, worldSize)
                val wy = replayLatToWorldY(lat, worldSize)
                return turned(wx - topLeftWorldX, wy - topLeftWorldY)
            }

            for (road in roads) {
                if (road.lats.isEmpty()) continue
                val corner = toScreen(road.north, road.west)
                val opposite = toScreen(road.south, road.east)
                if (opposite.x < 0 || opposite.y < 0 || corner.x > size.width || corner.y > size.height) continue
                val line = Path()
                for (i in road.lats.indices) {
                    val at = toScreen(road.lats[i], road.lngs[i])
                    if (i == 0) line.moveTo(at.x, at.y) else line.lineTo(at.x, at.y)
                }
                if (road.glows) {
                    drawPath(line, road.color.copy(alpha = 0.3f), style = Stroke(13.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                drawPath(line, Color.Black.copy(alpha = 0.7f), style = Stroke(6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                drawPath(line, road.color, style = Stroke(3.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }

            // 2. Recorded Route Polyline Directly on the Real Map
            if (routePoints.size >= 2) {
                val allScreenPts = routePoints.map { pt -> toScreen(pt.lat, pt.lng) to pt.speedMph }

                if (replayPose != null && progressFraction < 0.995f && progressFraction > 0.005f) {
                    // Draw full future route subtly underneath so user sees entire road path
                    reusableFullPath.rewind()
                    allScreenPts.forEachIndexed { i, (off, _) ->
                        if (i == 0) reusableFullPath.moveTo(off.x, off.y) else reusableFullPath.lineTo(off.x, off.y)
                    }
                    drawPath(
                        path = reusableFullPath,
                        color = Color.White.copy(alpha = 0.45f),
                        style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                    drawPath(
                        path = reusableFullPath,
                        color = Color(0xFF64748B).copy(alpha = 0.55f),
                        style = Stroke(width = 4.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )

                    // Draw traveled portion up to the replay car position in vivid chosen style (smooth gradient!)
                    val traveledCount = replayPose.routeProgressIndex.coerceIn(1, allScreenPts.lastIndex)
                    val carOff = toScreen(replayPose.lat, replayPose.lng)
                    val traveledPts = allScreenPts.take(traveledCount) + (carOff to routePoints[traveledCount].speedMph)
                    if (traveledPts.size >= 2) {
                        drawInterchangeableRouteLine(
                            points = traveledPts,
                            lineStyle = lineStyle,
                            baseColor = lineColor.color,
                            strokeWidthPx = 5.2.dp.toPx(),
                            speedLimitMph = speedLimitMph,
                            reusablePath = reusableTraveledPath
                        )
                    }
                } else {
                    drawInterchangeableRouteLine(
                        points = allScreenPts,
                        lineStyle = lineStyle,
                        baseColor = lineColor.color,
                        strokeWidthPx = 5.2.dp.toPx(),
                        speedLimitMph = speedLimitMph,
                        reusablePath = reusableFullPath
                    )
                }

                // Start & Finish Markers
                val startOff = allScreenPts.first().first
                val endOff = allScreenPts.last().first
                drawCircle(color = Color.White, radius = 7.dp.toPx(), center = startOff)
                drawCircle(color = HyperMint, radius = 4.8.dp.toPx(), center = startOff)

                drawCircle(color = Color.White, radius = 7.dp.toPx(), center = endOff)
                drawCircle(color = SignalCrimson, radius = 4.8.dp.toPx(), center = endOff)
            } else if (routePoints.size == 1) {
                val pt = toScreen(routePoints.first().lat, routePoints.first().lng)
                drawCircle(color = Color.White, radius = 8.dp.toPx(), center = pt)
                drawCircle(color = HyperMint, radius = 5.dp.toPx(), center = pt)
            }

            // 3. Animated / Scrubbed Replay Car Position Puck
            if (replayPose != null) {
                val carOff = toScreen(replayPose.lat, replayPose.lng)
                val bearingRad = Math.toRadians(replayPose.bearingDeg - mapBearing - 90.0)
                val coneLen = 26.dp.toPx()
                val coneSpread = 0.44
                reusableConePath.rewind()
                reusableConePath.moveTo(carOff.x, carOff.y)
                reusableConePath.lineTo(
                    carOff.x + (cos(bearingRad - coneSpread) * coneLen).toFloat(),
                    carOff.y + (sin(bearingRad - coneSpread) * coneLen).toFloat()
                )
                reusableConePath.lineTo(
                    carOff.x + (cos(bearingRad + coneSpread) * coneLen).toFloat(),
                    carOff.y + (sin(bearingRad + coneSpread) * coneLen).toFloat()
                )
                reusableConePath.close()
                drawPath(path = reusableConePath, color = ElectricCyan.copy(alpha = 0.34f))

                drawCircle(
                    color = InkPrimary.copy(alpha = 0.25f),
                    radius = 11.dp.toPx(),
                    center = Offset(carOff.x, carOff.y + 1.5.dp.toPx())
                )
                drawCircle(color = Color.White, radius = 9.5.dp.toPx(), center = carOff)
                drawCircle(
                    color = if (isReplaying) Color(0xFF22FF44) else ElectricCyan,
                    radius = 6.2.dp.toPx(),
                    center = carOff
                )
            }
        }

        // Top-right mini map controls: Fit Route, Follow Car, Satellite toggle
        Column(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            MiniMapActionButton(
                icon = Icons.Rounded.CenterFocusStrong,
                contentDescription = "Fit entire route",
                active = false,
                testTag = "trip_map_fit_button",
                onClick = {
                    followCar = false
                    if (!fitToBox()) {
                        centerLat = fitCamera.centerLat
                        centerLng = fitCamera.centerLng
                        zoomLevel = fitCamera.zoom
                        mapBearing = 0.0
                    }
                }
            )
            if (routePoints.isNotEmpty()) MiniMapActionButton(
                icon = Icons.Rounded.MyLocation,
                contentDescription = "Follow car during replay",
                active = followCar,
                testTag = "trip_map_follow_button",
                onClick = { followCar = !followCar }
            )
            MiniMapActionButton(
                icon = if (useSatellite) Icons.Rounded.Map else Icons.Rounded.SatelliteAlt,
                contentDescription = "Toggle satellite imagery",
                active = useSatellite,
                testTag = "trip_map_satellite_button",
                onClick = { useSatellite = !useSatellite }
            )
        }

        // Bottom-left OpenStreetMap attribution badge
        Surface(
            shape = kudariShape(6.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(8.dp)
        ) {
            Text(
                text = if (useSatellite) "Esri, Maxar, Earthstar Geographics" else "© OpenStreetMap contributors",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }

        // Bottom-right Start / Finish / Replay legend pill
        if (routePoints.isNotEmpty()) Surface(
            shape = kudariShape(6.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(8.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "● Start",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = HyperMint,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "● End",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = SignalCrimson,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun MiniMapActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    active: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = kudariShape(10.dp),
        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        border = BorderStroke(
            1.dp,
            if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        shadowElevation = kudariShadow(3.dp),
        modifier = Modifier
            .size(36.dp)
            .testTag(testTag)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

private fun replayWrapLng(lng: Double): Double {
    var v = ((lng + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
    if (v == -180.0 && lng > 0) v = 180.0
    return v
}

private fun replayLngToWorldX(lng: Double, worldSize: Double): Double =
    ((lng + 180.0) / 360.0) * worldSize

private fun replayLatToWorldY(lat: Double, worldSize: Double): Double {
    val clamped = lat.coerceIn(-85.0511, 85.0511)
    val rad = Math.toRadians(clamped)
    return (1.0 - ln(tan(rad) + 1.0 / cos(rad)) / PI) / 2.0 * worldSize
}

private fun replayWorldXToLng(worldX: Double, worldSize: Double): Double =
    (worldX / worldSize) * 360.0 - 180.0

private fun replayWorldYToLat(worldY: Double, worldSize: Double): Double {
    val n = PI - 2.0 * PI * worldY / worldSize
    return Math.toDegrees(atan(sinh(n)))
}

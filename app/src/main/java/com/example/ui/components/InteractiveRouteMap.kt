package com.example.ui.components

import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.data.DecodedVectorTile
import com.example.data.GpsTelemetryManager
import com.example.data.LiveMotionSmoother
import com.example.data.MapTileCache
import com.example.data.VectorMapTileEngine
import com.example.data.VectorRoadTier
import com.example.model.CongestionLevel
import com.example.model.DestinationSuggestion
import com.example.model.GeoPointData
import com.example.model.MapPoiItem
import com.example.model.MapStyle
import com.example.model.OsmRoadMarker
import com.example.model.PoiCategory
import com.example.model.RoadReport
import com.example.model.RoadReportType
import com.example.model.RouteLineColor
import com.example.model.RouteLineStyle
import com.example.model.RouteOption
import com.example.model.VectorMapTheme
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.HyperMint
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.SolarAmber
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.tan

private const val TILE_SIZE_PX = 256.0
private const val MIN_ZOOM = 3.0
private const val MAX_ZOOM = 18.5

/**
 * Draw-phase camera state for InteractiveRouteMap.
 * Reading these properties only inside Canvas draw blocks guarantees zero Compose recompositions
 * across the screen during panning, flinging, and pinch-zooming.
 */
@Stable
class MapCameraState(
    initialLat: Double = 37.7749,
    initialLng: Double = -122.4194,
    initialZoom: Double = 15.5
) {
    var centerLat by mutableDoubleStateOf(initialLat)
    var centerLng by mutableDoubleStateOf(initialLng)
    var zoomLevel by mutableDoubleStateOf(initialZoom.coerceIn(MIN_ZOOM, MAX_ZOOM))

    fun snapTo(lat: Double, lng: Double) {
        centerLat = lat.coerceIn(-85.0, 85.0)
        centerLng = wrapLng(lng)
    }

    /** Map coordinate under a screen pixel inside a viewport of [viewportW] x [viewportH]. */
    fun screenToLatLng(x: Float, y: Float, viewportW: Float, viewportH: Float): Pair<Double, Double> {
        val worldSize = TILE_SIZE_PX * 2.0.pow(zoomLevel)
        val wx = lngToWorldX(centerLng, worldSize) + (x - viewportW * 0.5)
        val wy = latToWorldY(centerLat, worldSize) + (y - viewportH * 0.5)
        return worldYToLat(wy, worldSize).coerceIn(-85.0, 85.0) to wrapLng(worldXToLng(wx, worldSize))
    }

    fun zoomBy(delta: Double) {
        zoomLevel = (zoomLevel + delta).coerceIn(MIN_ZOOM, MAX_ZOOM)
    }

    fun panByPixels(dx: Float, dy: Float) {
        val worldSize = TILE_SIZE_PX * 2.0.pow(zoomLevel)
        val cx = lngToWorldX(centerLng, worldSize) - dx
        val cy = latToWorldY(centerLat, worldSize) - dy
        centerLng = wrapLng(worldXToLng(cx, worldSize))
        centerLat = worldYToLat(cy, worldSize).coerceIn(-85.0, 85.0)
    }

    /**
     * Applies simultaneous pan and focal-point pinch zoom anchored at [centroid] inside a viewport
     * of [viewportW] x [viewportH] pixels.
     */
    fun transformBy(
        centroid: Offset,
        pan: Offset,
        zoomFactor: Float,
        viewportW: Float,
        viewportH: Float
    ) {
        val oldZoom = zoomLevel
        val newZoom = if (zoomFactor != 1f && zoomFactor > 0.01f) {
            (oldZoom + ln(zoomFactor.toDouble()) / ln(2.0)).coerceIn(MIN_ZOOM, MAX_ZOOM)
        } else {
            oldZoom
        }

        val oldWorldSize = TILE_SIZE_PX * 2.0.pow(oldZoom)
        val newWorldSize = TILE_SIZE_PX * 2.0.pow(newZoom)
        val scaleRatio = newWorldSize / oldWorldSize

        val offsetX = if (centroid != Offset.Unspecified) centroid.x - viewportW * 0.5 else 0.0
        val offsetY = if (centroid != Offset.Unspecified) centroid.y - viewportH * 0.5 else 0.0

        val anchorWorldX = lngToWorldX(centerLng, oldWorldSize) + offsetX
        val anchorWorldY = latToWorldY(centerLat, oldWorldSize) + offsetY

        val newCenterWorldX = anchorWorldX * scaleRatio - (offsetX + pan.x)
        val newCenterWorldY = anchorWorldY * scaleRatio - (offsetY + pan.y)

        zoomLevel = newZoom
        centerLng = wrapLng(worldXToLng(newCenterWorldX, newWorldSize))
        centerLat = worldYToLat(newCenterWorldY, newWorldSize).coerceIn(-85.0, 85.0)
    }
}

private data class PositionedLabelTile(
    val tile: DecodedVectorTile,
    val originX: Float,
    val originY: Float,
    val tilePx: Float
)

private data class RenderedPoiTarget(
    val screenX: Float,
    val screenY: Float,
    val labelRightX: Float,
    val poi: MapPoiItem
)

@Composable
fun InteractiveRouteMap(
    cameraState: MapCameraState,
    mapStyle: MapStyle,
    isDarkTheme: Boolean = false,
    lineStyle: RouteLineStyle,
    lineColor: RouteLineColor,
    lineWidthDp: Float,
    currentLocation: GeoPointData?,
    trackedPath: List<GeoPointData>,
    activeSpeedLimitMph: Int,
    routeOptions: List<RouteOption>,
    selectedRouteIndex: Int,
    selectedDestination: DestinationSuggestion?,
    roadReports: List<RoadReport> = emptyList(),
    osmMarkers: List<OsmRoadMarker> = emptyList(),
    nearbyPois: List<MapPoiItem> = emptyList(),
    followGps: Boolean,
    recenterNonce: Int,
    tileCache: MapTileCache,
    onUserPan: () -> Unit,
    onPoiTapped: (MapPoiItem) -> Unit = {},
    customStart: GeoPointData? = null,
    customFinish: GeoPointData? = null,
    onLongPress: ((Double, Double) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val onLongPressState = rememberUpdatedState(onLongPress)
    var hasSnappedToGps by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val followGpsState = rememberUpdatedState(followGps)
    val onUserPanState = rememberUpdatedState(onUserPan)
    val onPoiTappedState = rememberUpdatedState(onPoiTapped)
    val renderedPoiTargets = remember { ArrayList<RenderedPoiTarget>(32) }

    // Per-frame motion smoothing: GPS arrives ~1 Hz, but the puck, heading cone and follow camera
    // glide at display refresh rate using dead-reckoning between fixes (see LiveMotionSmoother).
    val motionSmoother = remember { LiveMotionSmoother() }
    val smoothedLocation = remember { mutableStateOf<GeoPointData?>(null) }

    LaunchedEffect(currentLocation) {
        if (currentLocation == null) {
            motionSmoother.reset()
            smoothedLocation.value = null
        } else {
            motionSmoother.onFix(currentLocation, System.nanoTime() / 1_000_000L)
            if (smoothedLocation.value == null) smoothedLocation.value = motionSmoother.currentPoint()
        }
    }

    LaunchedEffect(followGps, recenterNonce) {
        val target = smoothedLocation.value ?: currentLocation
        if (target != null && (followGps || !hasSnappedToGps)) {
            cameraState.snapTo(target.lat, target.lng)
            hasSnappedToGps = true
        }
    }

    LaunchedEffect(motionSmoother) {
        while (isActive) {
            withFrameMillis { frameMs ->
                if (motionSmoother.step(frameMs)) {
                    val pt = motionSmoother.currentPoint()
                    smoothedLocation.value = pt
                    if (pt != null && (followGpsState.value || !hasSnappedToGps)) {
                        cameraState.snapTo(pt.lat, pt.lng)
                        hasSnappedToGps = true
                    }
                }
            }
        }
    }

    // Track active fling inertia job so any new touch cancels inertia instantly
    var flingJob by remember { mutableStateOf<Job?>(null) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(cameraState) {
                val tapSlopPx = 8.dp.toPx()
                val pinHitRadiusPx = 30.dp.toPx()
                val labelHitHalfHeightPx = 18.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val downPos = down.position
                    flingJob?.cancel()
                    flingJob = null

                    val velocityTracker = VelocityTracker()
                    var didMultiTouch = false
                    var didMove = false
                    var totalPanPx = 0f
                    var longPressFired = false
                    val longPressMs = viewConfiguration.longPressTimeoutMillis

                    while (true) {
                        // While the finger rests still, wait out the long-press timeout.
                        val waitingForLongPress = !longPressFired && !didMove && !didMultiTouch &&
                            onLongPressState.value != null
                        val event = if (waitingForLongPress) {
                            val elapsed = (currentEvent.changes.firstOrNull()?.uptimeMillis ?: down.uptimeMillis) - down.uptimeMillis
                            val remaining = (longPressMs - elapsed).coerceAtLeast(1L)
                            withTimeoutOrNull(remaining) { awaitPointerEvent() }
                        } else {
                            awaitPointerEvent()
                        }
                        if (event == null) {
                            longPressFired = true
                            val (lat, lng) = cameraState.screenToLatLng(
                                downPos.x, downPos.y,
                                size.width.toFloat(), size.height.toFloat()
                            )
                            onLongPressState.value?.invoke(lat, lng)
                            continue
                        }
                        val pressedChanges = event.changes.filter { it.pressed }
                        val pressedCount = pressedChanges.size
                        if (pressedCount >= 2) {
                            didMultiTouch = true
                        }

                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()
                        val centroid = event.calculateCentroid(useCurrent = true)

                        if (panChange != Offset.Zero || zoomChange != 1f) {
                            totalPanPx += hypot(panChange.x, panChange.y)
                            if (totalPanPx > tapSlopPx || zoomChange != 1f) {
                                didMove = true
                                if (followGpsState.value) {
                                    onUserPanState.value()
                                }
                                cameraState.transformBy(
                                    centroid = centroid,
                                    pan = panChange,
                                    zoomFactor = zoomChange,
                                    viewportW = size.width.toFloat(),
                                    viewportH = size.height.toFloat()
                                )
                            }

                            if (!didMultiTouch && pressedCount == 1) {
                                val p = pressedChanges[0]
                                velocityTracker.addPosition(p.uptimeMillis, p.position)
                            }
                            event.changes.forEach { change ->
                                if (change.position != change.previousPosition) {
                                    change.consume()
                                }
                            }
                        } else if (!didMultiTouch && pressedCount == 1) {
                            val p = pressedChanges[0]
                            velocityTracker.addPosition(p.uptimeMillis, p.position)
                        }
                        if (event.changes.none { it.pressed }) break
                    }

                    if (longPressFired) {
                        // Long press handled: no tap, no fling.
                    } else if (!didMove && !didMultiTouch) {
                        // Hit-test visible POI pins & labels for one-tap routing
                        var bestTarget: RenderedPoiTarget? = null
                        var bestDist = Float.MAX_VALUE
                        for (i in 0 until renderedPoiTargets.size) {
                            val target = renderedPoiTargets[i]
                            val dPin = hypot(downPos.x - target.screenX, downPos.y - target.screenY)
                            val hitLabel = downPos.x in (target.screenX - 12f)..target.labelRightX &&
                                abs(downPos.y - target.screenY) <= labelHitHalfHeightPx
                            if (dPin <= pinHitRadiusPx || hitLabel) {
                                val score = if (dPin <= pinHitRadiusPx) dPin else dPin * 0.7f
                                if (score < bestDist) {
                                    bestDist = score
                                    bestTarget = target
                                }
                            }
                        }
                        if (bestTarget != null) {
                            onPoiTappedState.value(bestTarget.poi)
                        }
                    } else if (didMove && !didMultiTouch) {
                        // Launch smooth exponential deceleration fling after a single-finger swipe
                        val vel = velocityTracker.calculateVelocity()
                        val initialVx = vel.x.coerceIn(-4800f, 4800f)
                        val initialVy = vel.y.coerceIn(-4800f, 4800f)
                        if (hypot(initialVx, initialVy) > 140f) {
                            flingJob = scope.launch {
                                var vx = initialVx
                                var vy = initialVy
                                var lastFrameNs = 0L
                                while (isActive && hypot(vx, vy) > 22f) {
                                    withFrameNanos { frameNs ->
                                        if (lastFrameNs != 0L) {
                                            val dt = ((frameNs - lastFrameNs) / 1_000_000_000f)
                                                .coerceIn(0.001f, 0.05f)
                                            cameraState.panByPixels(vx * dt, vy * dt)
                                            val decay = exp(-5.2f * dt)
                                            vx *= decay
                                            vy *= decay
                                        }
                                        lastFrameNs = frameNs
                                    }
                                }
                            }
                        }
                    }
                }
            }
    ) {
        // Layer 1: Static Base Map + Crisp Pre-Anchored Labels + Google Maps-Style POIs
        // Isolated from 60fps GPS pulse animations so it ONLY redraws when the camera or tiles change!
        BaseMapCanvas(
            cameraState = cameraState,
            mapStyle = mapStyle,
            isDarkTheme = isDarkTheme,
            nearbyPois = nearbyPois,
            renderedPoiTargets = renderedPoiTargets,
            tileCache = tileCache,
            modifier = Modifier.fillMaxSize()
        )

        // Layer 2: Lightweight Live Telemetry, Routes, Reports & Animated GPS Puck Overlay
        LiveMapOverlayCanvas(
            cameraState = cameraState,
            lineStyle = lineStyle,
            lineColor = lineColor,
            lineWidthDp = lineWidthDp,
            currentLocationState = smoothedLocation,
            trackedPath = trackedPath,
            activeSpeedLimitMph = activeSpeedLimitMph,
            routeOptions = routeOptions,
            selectedRouteIndex = selectedRouteIndex,
            selectedDestination = selectedDestination,
            roadReports = roadReports,
            osmMarkers = osmMarkers,
            customStart = customStart,
            customFinish = customFinish,
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
private fun BaseMapCanvas(
    cameraState: MapCameraState,
    mapStyle: MapStyle,
    isDarkTheme: Boolean,
    nearbyPois: List<MapPoiItem>,
    renderedPoiTargets: ArrayList<RenderedPoiTarget>,
    tileCache: MapTileCache,
    modifier: Modifier = Modifier
) {
    var tileRevision by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val pendingKeys = remember { HashSet<String>() }

    // Reusable zero-allocation native drawing objects
    val tileBitmapPaint = remember {
        Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    }
    val dstRectF = remember { RectF() }
    val shieldRectF = remember { RectF() }
    val visibleLabelTiles = remember { ArrayList<PositionedLabelTile>(16) }
    val placedBoxes = remember { ArrayList<RectF>(64) }
    val drawnNames = remember { HashSet<String>(64) }

    val labelTextPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
    }
    val labelHaloPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
        }
    }
    val shieldFillPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL } }
    val shieldStrokePaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE } }

    // Pre-allocated rally waypoint diamond, pace-note placard, glyph & code paints (zero per-frame alloc)
    val poiDiamondPath = remember { android.graphics.Path() }
    val poiTagRectF = remember { RectF() }
    val poiShadowPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = android.graphics.Color.argb(65, 0, 0, 0)
        }
    }
    val poiPinFillPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL } }
    val poiPinBorderPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.MITER
        }
    }
    val poiGlyphPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
    }
    val poiLabelPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.LEFT
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
    }
    val poiCodePaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.LEFT
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
    }
    val poiTagBgPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL } }
    val poiTagBorderPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE } }

    Canvas(modifier = modifier) {
        @Suppress("UNUSED_VARIABLE")
        val rev = tileRevision

        val zoomLevel = cameraState.zoomLevel
        val centerLat = cameraState.centerLat
        val centerLng = cameraState.centerLng
        val vectorTheme = mapStyle.resolveVectorTheme(isDarkTheme)

        val zInt = if (vectorTheme != null) {
            floor(zoomLevel).toInt().coerceIn(2, VectorMapTileEngine.MAX_VECTOR_ZOOM)
        } else {
            floor(zoomLevel).toInt().coerceIn(2, 18)
        }
        val scale = 2.0.pow(zoomLevel - zInt)
        val tileDrawPx = TILE_SIZE_PX * scale
        val worldSizeAtZ = TILE_SIZE_PX * 2.0.pow(zInt)
        val worldSize = worldSizeAtZ * scale
        val centerWorldX = lngToWorldX(centerLng, worldSizeAtZ) * scale
        val centerWorldY = latToWorldY(centerLat, worldSizeAtZ) * scale
        val topLeftWorldX = centerWorldX - size.width / 2.0
        val topLeftWorldY = centerWorldY - size.height / 2.0

        val maxTileIndex = (1 shl zInt)
        val minTileX = floor(topLeftWorldX / tileDrawPx).toInt()
        val maxTileX = floor((topLeftWorldX + size.width) / tileDrawPx).toInt()
        val minTileY = floor(topLeftWorldY / tileDrawPx).toInt().coerceAtLeast(0)
        val maxTileY = floor((topLeftWorldY + size.height) / tileDrawPx).toInt().coerceAtMost(maxTileIndex - 1)

        renderedPoiTargets.clear()

        if (vectorTheme != null) {
            drawRect(color = vectorTheme.ground)

            visibleLabelTiles.clear()
            var drewAnyTile = false

            // Pass 1: Blit pre-rendered 512x512 vector tile Bitmaps (< 0.4ms total on GPU!)
            drawIntoCanvas { canvas ->
                val nc = canvas.nativeCanvas
                val engine = tileCache.vectorTileEngine
                val styleKey = "${mapStyle.name}_${if (isDarkTheme) "dark" else "light"}"

                for (tx in minTileX..maxTileX) {
                    val wrappedX = ((tx % maxTileIndex) + maxTileIndex) % maxTileIndex
                    val originX = (tx * tileDrawPx - topLeftWorldX).toFloat()
                    for (ty in minTileY..maxTileY) {
                        val originY = (ty * tileDrawPx - topLeftWorldY).toFloat()
                        val tilePxF = tileDrawPx.toFloat()
                        // +0.75px bleed avoids hairline seams at fractional zoom levels
                        dstRectF.set(originX, originY, originX + tilePxF + 0.75f, originY + tilePxF + 0.75f)

                        val bmp = engine.getRenderedBitmap(styleKey, zInt, wrappedX, ty)
                        if (bmp != null) {
                            nc.drawBitmap(bmp, null, dstRectF, tileBitmapPaint)
                            drewAnyTile = true
                            engine.getCachedTile(zInt, wrappedX, ty)?.let { decoded ->
                                visibleLabelTiles.add(
                                    PositionedLabelTile(
                                        tile = decoded,
                                        originX = originX,
                                        originY = originY,
                                        tilePx = tilePxF
                                    )
                                )
                            }
                        } else {
                            // Instant ancestor fallback tile so panning/zooming never flashes blank
                            val fallback = engine.findFallbackBitmap(styleKey, zInt, wrappedX, ty)
                            if (fallback != null) {
                                nc.drawBitmap(fallback.bitmap, fallback.srcRect, dstRectF, tileBitmapPaint)
                                drewAnyTile = true
                            }

                            val reqKey = "v_${styleKey}_${zInt}_${wrappedX}_${ty}"
                            if (!engine.isRenderPending(styleKey, zInt, wrappedX, ty) && pendingKeys.add(reqKey)) {
                                scope.launch {
                                    try {
                                        val ready = engine.fetchAndRenderTile(styleKey, vectorTheme, zInt, wrappedX, ty)
                                        if (ready) {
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

            if (!drewAnyTile) {
                // Clean subtle grid only during the first ~150ms before any tile arrives
                val step = 64.dp.toPx()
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
            } else if (visibleLabelTiles.isNotEmpty() || nearbyPois.isNotEmpty()) {
                // Pass 2: Crisp upright street labels, highway shields, rally stage waypoints & place names
                drawPreAnchoredVectorLabelsAndPois(
                    tiles = visibleLabelTiles,
                    nearbyPois = nearbyPois,
                    theme = vectorTheme,
                    isDarkTheme = isDarkTheme,
                    zoomLevel = zoomLevel,
                    worldSize = worldSize,
                    topLeftWorldX = topLeftWorldX,
                    topLeftWorldY = topLeftWorldY,
                    placedBoxes = placedBoxes,
                    drawnNames = drawnNames,
                    renderedPoiTargets = renderedPoiTargets,
                    shieldRectF = shieldRectF,
                    labelTextPaint = labelTextPaint,
                    labelHaloPaint = labelHaloPaint,
                    shieldFillPaint = shieldFillPaint,
                    shieldStrokePaint = shieldStrokePaint,
                    poiDiamondPath = poiDiamondPath,
                    poiTagRectF = poiTagRectF,
                    poiShadowPaint = poiShadowPaint,
                    poiPinFillPaint = poiPinFillPaint,
                    poiPinBorderPaint = poiPinBorderPaint,
                    poiGlyphPaint = poiGlyphPaint,
                    poiLabelPaint = poiLabelPaint,
                    poiCodePaint = poiCodePaint,
                    poiTagBgPaint = poiTagBgPaint,
                    poiTagBorderPaint = poiTagBorderPaint
                )
            }
        } else {
            // Satellite Aerial Tile Renderer
            drawRect(color = mapStyle.fallbackBgColor)
            for (tx in minTileX..maxTileX) {
                val wrappedX = ((tx % maxTileIndex) + maxTileIndex) % maxTileIndex
                for (ty in minTileY..maxTileY) {
                    val cached = tileCache.getCachedTile(mapStyle, zInt, wrappedX, ty)
                    if (cached != null) {
                        val left = (tx * tileDrawPx - topLeftWorldX).roundToInt()
                        val top = (ty * tileDrawPx - topLeftWorldY).roundToInt()
                        val dim = tileDrawPx.roundToInt() + 1
                        drawImage(
                            image = cached,
                            dstOffset = IntOffset(left, top),
                            dstSize = IntSize(dim, dim),
                            colorFilter = mapStyle.tileColorFilter
                        )
                    } else {
                        val reqKey = "r_${mapStyle.name}_${zInt}_${wrappedX}_${ty}"
                        if (!tileCache.isTilePending(mapStyle, zInt, wrappedX, ty) && pendingKeys.add(reqKey)) {
                            scope.launch {
                                try {
                                    val loaded = tileCache.fetchTile(mapStyle, zInt, wrappedX, ty)
                                    if (loaded != null) {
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

            if (nearbyPois.isNotEmpty() && zoomLevel >= 13.6) {
                placedBoxes.clear()
                drawnNames.clear()
                drawIntoCanvas { canvas ->
                    drawPoiOverlayPass(
                        nc = canvas.nativeCanvas,
                        tiles = emptyList(),
                        nearbyPois = nearbyPois,
                        isDarkTheme = true,
                        ringColorArgb = Color(0xFF10141C).toArgb(),
                        zoomLevel = zoomLevel,
                        worldSize = worldSize,
                        topLeftWorldX = topLeftWorldX,
                        topLeftWorldY = topLeftWorldY,
                        minX = 24f,
                        maxX = size.width - 24f,
                        minY = 78f,
                        maxY = size.height - 200f,
                        placedBoxes = placedBoxes,
                        drawnNames = drawnNames,
                        renderedPoiTargets = renderedPoiTargets,
                        poiDiamondPath = poiDiamondPath,
                        poiTagRectF = poiTagRectF,
                        poiShadowPaint = poiShadowPaint,
                        poiPinFillPaint = poiPinFillPaint,
                        poiPinBorderPaint = poiPinBorderPaint,
                        poiGlyphPaint = poiGlyphPaint,
                        poiLabelPaint = poiLabelPaint,
                        poiCodePaint = poiCodePaint,
                        poiTagBgPaint = poiTagBgPaint,
                        poiTagBorderPaint = poiTagBorderPaint
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveMapOverlayCanvas(
    cameraState: MapCameraState,
    lineStyle: RouteLineStyle,
    lineColor: RouteLineColor,
    lineWidthDp: Float,
    currentLocationState: State<GeoPointData?>,
    trackedPath: List<GeoPointData>,
    activeSpeedLimitMph: Int,
    routeOptions: List<RouteOption>,
    selectedRouteIndex: Int,
    selectedDestination: DestinationSuggestion?,
    roadReports: List<RoadReport>,
    osmMarkers: List<OsmRoadMarker>,
    customStart: GeoPointData? = null,
    customFinish: GeoPointData? = null,
    modifier: Modifier = Modifier
) {
    val pulseTransition = rememberInfiniteTransition(label = "gpsPulse")
    val gpsPulseState = pulseTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "gpsPulseRadius"
    )
    val dashPhaseState = pulseTransition.animateFloat(
        initialValue = 0f,
        targetValue = 64f,
        animationSpec = infiniteRepeatable(
            animation = tween(1600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "dashPhase"
    )

    // Pre-allocated Path objects reused via rewind() to keep overlay draws GC-free
    val reusableAltPath = remember { Path() }
    val reusableRoutePath = remember { Path() }
    val reusableTrackPath = remember { Path() }
    val reusableConePath = remember { Path() }

    Canvas(modifier = modifier) {
        // Read in the draw phase only: per-frame puck motion redraws this canvas without recomposing.
        val currentLocation = currentLocationState.value
        val zoomLevel = cameraState.zoomLevel
        val centerLat = cameraState.centerLat
        val centerLng = cameraState.centerLng
        val worldSize = TILE_SIZE_PX * 2.0.pow(zoomLevel)
        val topLeftWorldX = lngToWorldX(centerLng, worldSize) - size.width / 2.0
        val topLeftWorldY = latToWorldY(centerLat, worldSize) - size.height / 2.0

        fun toScreenOffset(lat: Double, lng: Double): Offset {
            val wx = lngToWorldX(lng, worldSize)
            val wy = latToWorldY(lat, worldSize)
            return Offset(
                x = (wx - topLeftWorldX).toFloat(),
                y = (wy - topLeftWorldY).toFloat()
            )
        }

        // 1. Real-Time Traffic Route Alternatives & Recommended Route
        routeOptions.forEachIndexed { idx, route ->
            if (route.points.size >= 2 && idx != selectedRouteIndex) {
                reusableAltPath.rewind()
                route.points.forEachIndexed { i, pt ->
                    val off = toScreenOffset(pt.lat, pt.lng)
                    if (i == 0) reusableAltPath.moveTo(off.x, off.y) else reusableAltPath.lineTo(off.x, off.y)
                }
                drawPath(
                    path = reusableAltPath,
                    color = Color(0xFF71717A).copy(alpha = 0.45f),
                    style = Stroke(
                        width = 6.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 12f), 0f)
                    )
                )
            }
        }

        val activeRoute = routeOptions.getOrNull(selectedRouteIndex)
        if (activeRoute != null && activeRoute.points.size >= 2) {
            val routeColor = when (activeRoute.congestionLevel) {
                CongestionLevel.CLEAR -> HyperMint
                CongestionLevel.MODERATE -> SolarAmber
                CongestionLevel.HEAVY -> SignalCrimson
            }
            reusableRoutePath.rewind()
            activeRoute.points.forEachIndexed { i, pt ->
                val off = toScreenOffset(pt.lat, pt.lng)
                if (i == 0) reusableRoutePath.moveTo(off.x, off.y) else reusableRoutePath.lineTo(off.x, off.y)
            }
            drawPath(
                path = reusableRoutePath,
                color = Color.White.copy(alpha = 0.9f),
                style = Stroke(width = 11.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            drawPath(
                path = reusableRoutePath,
                color = routeColor,
                style = Stroke(width = 6.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }

        // 2. Interchangeable Live Tracked GPS Route Line
        if (trackedPath.size >= 2) {
            val screenPts = trackedPath.map { pt ->
                toScreenOffset(pt.lat, pt.lng) to pt.speedMph
            }.let { pts ->
                // Keep the trail attached to the gliding puck between GPS fixes.
                val puck = currentLocation
                val last = trackedPath.last()
                if (puck != null && GpsTelemetryManager.haversineMeters(last.lat, last.lng, puck.lat, puck.lng) in 0.5..80.0) {
                    pts + (toScreenOffset(puck.lat, puck.lng) to puck.speedMph)
                } else {
                    pts
                }
            }
            drawInterchangeableRouteLine(
                points = screenPts,
                lineStyle = lineStyle,
                baseColor = lineColor.color,
                strokeWidthPx = lineWidthDp.dp.toPx(),
                speedLimitMph = activeSpeedLimitMph.toDouble(),
                dashPhase = dashPhaseState.value,
                reusablePath = reusableTrackPath
            )
        }

        // 3. Public Crowdsourced Markers & Shared Driver Road Reports
        osmMarkers.forEach { marker ->
            val off = toScreenOffset(marker.lat, marker.lng)
            if (off.x in -40f..(size.width + 40f) && off.y in -40f..(size.height + 40f)) {
                drawCircle(color = Color.White, radius = 9.dp.toPx(), center = off)
                drawCircle(color = marker.type.color, radius = 6.5.dp.toPx(), center = off)
                drawCircle(color = Color.White, radius = 2.dp.toPx(), center = off)
            }
        }

        roadReports.forEach { report ->
            val off = toScreenOffset(report.lat, report.lng)
            if (off.x in -60f..(size.width + 60f) && off.y in -60f..(size.height + 60f)) {
                val type = RoadReportType.fromKey(report.reportType)
                drawCircle(color = type.color.copy(alpha = 0.22f), radius = 18.dp.toPx(), center = off)
                drawCircle(color = Color.White, radius = 11.dp.toPx(), center = off)
                drawCircle(color = type.color, radius = 8.5.dp.toPx(), center = off)
                drawCircle(color = Color.White, radius = 3.dp.toPx(), center = off)
            }
        }

        // 4. Destination Pin
        if (selectedDestination != null) {
            val destOff = toScreenOffset(selectedDestination.lat, selectedDestination.lng)
            drawCircle(color = SignalCrimson.copy(alpha = 0.22f), radius = 18.dp.toPx(), center = destOff)
            drawCircle(color = Color.White, radius = 9.5.dp.toPx(), center = destOff)
            drawCircle(color = SignalCrimson, radius = 6.5.dp.toPx(), center = destOff)
        }

        // 4b. Custom stage start (green) and finish (chequered) markers
        val stagePulse = gpsPulseState.value
        customStart?.let { pt ->
            val off = toScreenOffset(pt.lat, pt.lng)
            // Pulsing highlight so a dropped pin is easy to spot
            drawCircle(
                color = HyperMint.copy(alpha = (1f - stagePulse) * 0.55f),
                radius = (14f + stagePulse * 22f).dp.toPx(),
                center = off
            )
            drawCircle(color = HyperMint.copy(alpha = 0.25f), radius = 20.dp.toPx(), center = off)
            drawCircle(color = Color.White, radius = 11.dp.toPx(), center = off)
            drawCircle(color = Color(0xFF16A34A), radius = 8.dp.toPx(), center = off)
            drawLine(
                color = Color.White,
                start = Offset(off.x - 4.5.dp.toPx(), off.y),
                end = Offset(off.x + 4.5.dp.toPx(), off.y),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
        customFinish?.let { pt ->
            val off = toScreenOffset(pt.lat, pt.lng)
            drawCircle(
                color = SignalCrimson.copy(alpha = (1f - stagePulse) * 0.5f),
                radius = (14f + stagePulse * 22f).dp.toPx(),
                center = off
            )
            val cell = 4.dp.toPx()
            drawCircle(color = Color.White, radius = 12.dp.toPx(), center = off)
            for (r in 0 until 4) for (c in 0 until 4) {
                drawRect(
                    color = if ((r + c) % 2 == 0) Color(0xFF111111) else Color.White,
                    topLeft = Offset(off.x - cell * 2 + c * cell, off.y - cell * 2 + r * cell),
                    size = androidx.compose.ui.geometry.Size(cell, cell)
                )
            }
        }

        // 5. Live GPS Position Puck with Heading Cone & Animated Pulse Ring
        if (currentLocation != null) {
            val gpsOff = toScreenOffset(currentLocation.lat, currentLocation.lng)
            val gpsPulse = gpsPulseState.value

            drawCircle(
                color = ElectricCyan.copy(alpha = (1f - gpsPulse) * 0.35f),
                radius = (12f + gpsPulse * 24f).dp.toPx(),
                center = gpsOff
            )

            val bearingRad = Math.toRadians((currentLocation.bearing - 90f).toDouble())
            val coneLen = 30.dp.toPx()
            val coneSpread = 0.42
            reusableConePath.rewind()
            reusableConePath.moveTo(gpsOff.x, gpsOff.y)
            reusableConePath.lineTo(
                gpsOff.x + (cos(bearingRad - coneSpread) * coneLen).toFloat(),
                gpsOff.y + (sin(bearingRad - coneSpread) * coneLen).toFloat()
            )
            reusableConePath.lineTo(
                gpsOff.x + (cos(bearingRad + coneSpread) * coneLen).toFloat(),
                gpsOff.y + (sin(bearingRad + coneSpread) * coneLen).toFloat()
            )
            reusableConePath.close()
            drawPath(path = reusableConePath, color = ElectricCyan.copy(alpha = 0.28f))

            drawCircle(
                color = InkPrimary.copy(alpha = 0.2f),
                radius = 12.dp.toPx(),
                center = Offset(gpsOff.x, gpsOff.y + 1.5.dp.toPx())
            )
            drawCircle(color = Color.White, radius = 10.dp.toPx(), center = gpsOff)
            drawCircle(color = ElectricCyan, radius = 6.5.dp.toPx(), center = gpsOff)
        }
    }
}

/**
 * Draws crisp screen-space street names, highway shields, rally stage diamond waypoints &
 * pace-note tags, and neighborhood names using pre-computed tile-local anchors and shared
 * collision avoidance (zero per-frame Path or Paint allocations).
 */
private fun DrawScope.drawPreAnchoredVectorLabelsAndPois(
    tiles: List<PositionedLabelTile>,
    nearbyPois: List<MapPoiItem>,
    theme: VectorMapTheme,
    isDarkTheme: Boolean,
    zoomLevel: Double,
    worldSize: Double,
    topLeftWorldX: Double,
    topLeftWorldY: Double,
    placedBoxes: ArrayList<RectF>,
    drawnNames: HashSet<String>,
    renderedPoiTargets: ArrayList<RenderedPoiTarget>,
    shieldRectF: RectF,
    labelTextPaint: Paint,
    labelHaloPaint: Paint,
    shieldFillPaint: Paint,
    shieldStrokePaint: Paint,
    poiDiamondPath: android.graphics.Path,
    poiTagRectF: RectF,
    poiShadowPaint: Paint,
    poiPinFillPaint: Paint,
    poiPinBorderPaint: Paint,
    poiGlyphPaint: Paint,
    poiLabelPaint: Paint,
    poiCodePaint: Paint,
    poiTagBgPaint: Paint,
    poiTagBorderPaint: Paint
) {
    placedBoxes.clear()
    drawnNames.clear()

    val minX = 24f
    val maxX = size.width - 24f
    val minY = 78f
    val maxY = size.height - 200f
    val minSegPx = 28.dp.toPx()

    fun tryReserveBox(cx: Float, cy: Float, halfW: Float, halfH: Float): Boolean {
        if (cx < minX || cx > maxX || cy < minY || cy > maxY) return false
        val l = cx - halfW
        val t = cy - halfH
        val r = cx + halfW
        val b = cy + halfH
        for (i in 0 until placedBoxes.size) {
            val ex = placedBoxes[i]
            if (l < ex.right && r > ex.left && t < ex.bottom && b > ex.top) return false
        }
        placedBoxes.add(RectF(l, t, r, b))
        return true
    }

    drawIntoCanvas { canvas ->
        val nc = canvas.nativeCanvas

        val streetTextPx = 11.dp.toPx()
        val padX = 7.dp.toPx()
        val shieldHalfH = 9.5.dp.toPx()
        val shieldCorner = 5.dp.toPx()
        val boxPadX = 8.dp.toPx()
        val boxPadY = 6.dp.toPx()
        val streetHalfH = 10.dp.toPx()

        labelTextPaint.textSize = streetTextPx
        labelTextPaint.color = theme.labelText.toArgb()
        labelHaloPaint.textSize = streetTextPx
        labelHaloPaint.color = theme.labelHalo.toArgb()
        labelHaloPaint.strokeWidth = 3.2.dp.toPx()

        shieldFillPaint.color = theme.shieldBg.toArgb()
        shieldStrokePaint.color = theme.shieldBorder.toArgb()
        shieldStrokePaint.strokeWidth = 1.4.dp.toPx()

        // 1. Highway shields & major road labels (already sorted high-to-low tier per tile)
        val maxRoadLabels = if (zoomLevel >= 13.6) 15 else 20
        for (tIdx in 0 until tiles.size) {
            if (placedBoxes.size >= maxRoadLabels) break
            val pt = tiles[tIdx]
            val labels = pt.tile.roadLabels
            for (lIdx in 0 until labels.size) {
                if (placedBoxes.size >= maxRoadLabels) break
                val lbl = labels[lIdx]
                if (lbl.tier.drawOrder < VectorRoadTier.SECONDARY.drawOrder && zoomLevel < 13.2) continue
                if (lbl.ref == null && lbl.bestSegNormLen * pt.tilePx < minSegPx) continue

                val dedupKey = (lbl.ref ?: lbl.text).lowercase(Locale.US)
                if (dedupKey.isBlank() || dedupKey in drawnNames) continue

                val mx = pt.originX + lbl.anchorX * pt.tilePx
                val my = pt.originY + lbl.anchorY * pt.tilePx
                if (mx < minX || mx > maxX || my < minY || my > maxY) continue

                if (lbl.ref != null && (
                        lbl.tier == VectorRoadTier.MOTORWAY ||
                            lbl.tier == VectorRoadTier.TRUNK ||
                            lbl.tier == VectorRoadTier.PRIMARY
                        )
                ) {
                    val refText = lbl.ref.trim()
                    val textW = labelTextPaint.measureText(refText)
                    val halfW = textW * 0.5f + padX
                    if (tryReserveBox(mx, my, halfW + boxPadX, shieldHalfH + boxPadY)) {
                        drawnNames.add(dedupKey)
                        shieldRectF.set(mx - halfW, my - shieldHalfH, mx + halfW, my + shieldHalfH)
                        nc.drawRoundRect(shieldRectF, shieldCorner, shieldCorner, shieldFillPaint)
                        nc.drawRoundRect(shieldRectF, shieldCorner, shieldCorner, shieldStrokePaint)
                        labelTextPaint.color = theme.shieldText.toArgb()
                        nc.drawText(refText, mx, my + streetTextPx * 0.35f, labelTextPaint)
                        labelTextPaint.color = theme.labelText.toArgb()
                    }
                } else if (lbl.text.isNotBlank()) {
                    val textW = labelTextPaint.measureText(lbl.text)
                    if (tryReserveBox(mx, my, textW * 0.5f + boxPadX, streetHalfH)) {
                        drawnNames.add(dedupKey)
                        nc.save()
                        nc.rotate(lbl.angleDeg, mx, my)
                        val baselineY = my + streetTextPx * 0.34f
                        nc.drawText(lbl.text, mx, baselineY, labelHaloPaint)
                        nc.drawText(lbl.text, mx, baselineY, labelTextPaint)
                        nc.restore()
                    }
                }
            }
        }

        // 2. Rally Checkpoint Diamond Waypoints & Motorsport Pace-Note Tags
        if (zoomLevel >= 13.6) {
            drawPoiOverlayPass(
                nc = nc,
                tiles = tiles,
                nearbyPois = nearbyPois,
                isDarkTheme = isDarkTheme,
                ringColorArgb = if (isDarkTheme) theme.ground.toArgb() else android.graphics.Color.WHITE,
                zoomLevel = zoomLevel,
                worldSize = worldSize,
                topLeftWorldX = topLeftWorldX,
                topLeftWorldY = topLeftWorldY,
                minX = minX,
                maxX = maxX,
                minY = minY,
                maxY = maxY,
                placedBoxes = placedBoxes,
                drawnNames = drawnNames,
                renderedPoiTargets = renderedPoiTargets,
                poiDiamondPath = poiDiamondPath,
                poiTagRectF = poiTagRectF,
                poiShadowPaint = poiShadowPaint,
                poiPinFillPaint = poiPinFillPaint,
                poiPinBorderPaint = poiPinBorderPaint,
                poiGlyphPaint = poiGlyphPaint,
                poiLabelPaint = poiLabelPaint,
                poiCodePaint = poiCodePaint,
                poiTagBgPaint = poiTagBgPaint,
                poiTagBorderPaint = poiTagBorderPaint
            )
        }

        // 3. Neighborhood / City Place Labels
        val placeTextPx = 12.5.dp.toPx()
        val placePadX = 10.dp.toPx()
        val placeHalfH = 11.dp.toPx()
        labelTextPaint.textSize = placeTextPx
        labelHaloPaint.textSize = placeTextPx
        labelTextPaint.color = theme.labelText.copy(alpha = 0.85f).toArgb()
        labelHaloPaint.strokeWidth = 3.8.dp.toPx()

        val maxTotalWithPlaces = placedBoxes.size + 8
        for (tIdx in 0 until tiles.size) {
            if (placedBoxes.size >= maxTotalWithPlaces) break
            val pt = tiles[tIdx]
            val places = pt.tile.placeLabels
            for (pIdx in 0 until places.size) {
                if (placedBoxes.size >= maxTotalWithPlaces) break
                val place = places[pIdx]
                val key = place.text.lowercase(Locale.US)
                if (key in drawnNames) continue
                val sx = pt.originX + place.x * pt.tilePx
                val sy = pt.originY + place.y * pt.tilePx
                if (sx < minX || sx > maxX || sy < minY || sy > maxY) continue
                val textW = labelTextPaint.measureText(place.text)
                if (tryReserveBox(sx, sy, textW * 0.5f + placePadX, placeHalfH)) {
                    drawnNames.add(key)
                    nc.drawText(place.text, sx, sy, labelHaloPaint)
                    nc.drawText(place.text, sx, sy, labelTextPaint)
                }
            }
        }
    }
}

private fun DrawScope.drawPoiOverlayPass(
    nc: android.graphics.Canvas,
    tiles: List<PositionedLabelTile>,
    nearbyPois: List<MapPoiItem>,
    isDarkTheme: Boolean,
    ringColorArgb: Int,
    zoomLevel: Double,
    worldSize: Double,
    topLeftWorldX: Double,
    topLeftWorldY: Double,
    minX: Float,
    maxX: Float,
    minY: Float,
    maxY: Float,
    placedBoxes: ArrayList<RectF>,
    drawnNames: HashSet<String>,
    renderedPoiTargets: ArrayList<RenderedPoiTarget>,
    poiDiamondPath: android.graphics.Path,
    poiTagRectF: RectF,
    poiShadowPaint: Paint,
    poiPinFillPaint: Paint,
    poiPinBorderPaint: Paint,
    poiGlyphPaint: Paint,
    poiLabelPaint: Paint,
    poiCodePaint: Paint,
    poiTagBgPaint: Paint,
    poiTagBorderPaint: Paint
) {
    val maxPois = when {
        zoomLevel >= 15.6 -> 24
        zoomLevel >= 14.6 -> 16
        else -> 10
    }
    val diamondR = 10.dp.toPx()
    val ringStroke = 1.6.dp.toPx()
    val shadowOffY = 1.3.dp.toPx()
    val tagOverlap = 3.dp.toPx()
    val tagPadLeft = 7.dp.toPx()
    val tagPadRight = 6.dp.toPx()
    val codeGap = 4.dp.toPx()
    val tagHalfH = 8.5.dp.toPx()
    val tagCorner = 3.5.dp.toPx()
    val poiTextPx = 9.8.dp.toPx()
    val poiCodePx = 8.0.dp.toPx()
    val boxPadX = 5.dp.toPx()
    val boxHalfH = 12.dp.toPx()

    poiPinBorderPaint.color = ringColorArgb
    poiPinBorderPaint.strokeWidth = ringStroke
    poiLabelPaint.textSize = poiTextPx
    poiLabelPaint.color = if (isDarkTheme) Color(0xFFF4F4F5).toArgb() else Color(0xFF18181B).toArgb()
    poiCodePaint.textSize = poiCodePx
    poiTagBgPaint.color = if (isDarkTheme) {
        Color(0xE813161E).toArgb()
    } else {
        Color(0xEEFAF7F2).toArgb()
    }
    poiTagBorderPaint.strokeWidth = 1.1.dp.toPx()

    var drawnPoiCount = 0

    fun setDiamondPath(cx: Float, cy: Float, r: Float) {
        poiDiamondPath.rewind()
        poiDiamondPath.moveTo(cx, cy - r)
        poiDiamondPath.lineTo(cx + r, cy)
        poiDiamondPath.lineTo(cx, cy + r)
        poiDiamondPath.lineTo(cx - r, cy)
        poiDiamondPath.close()
    }

    fun tryDrawSinglePoi(
        sx: Float,
        sy: Float,
        poi: MapPoiItem
    ) {
        if (drawnPoiCount >= maxPois) return
        if (sx < minX + diamondR || sx > maxX - 68f || sy < minY + diamondR || sy > maxY - diamondR) return

        val dedupName = poi.name.lowercase(Locale.US)
        if (dedupName in drawnNames) return

        val displayLabel = if (poi.name.length > 19) "${poi.name.take(17).trimEnd()}…" else poi.name
        val codeText = poi.category.rallyCode
        val codeW = poiCodePaint.measureText(codeText)
        val textW = poiLabelPaint.measureText(displayLabel)

        val tagLeft = sx + diamondR - tagOverlap
        val codeX = tagLeft + tagPadLeft
        val labelStartX = codeX + codeW + codeGap
        val tagRight = labelStartX + textW + tagPadRight

        // Collision check across diamond + attached pace-note callout tag
        val boxL = sx - diamondR - boxPadX
        val boxT = sy - boxHalfH
        val boxR = (tagRight + boxPadX).coerceAtMost(size.width - 8f)
        val boxB = sy + boxHalfH
        if (tagRight > size.width - 12f) return

        for (i in 0 until placedBoxes.size) {
            val ex = placedBoxes[i]
            if (boxL < ex.right && boxR > ex.left && boxT < ex.bottom && boxB > ex.top) return
        }

        placedBoxes.add(RectF(boxL, boxT, boxR, boxB))
        drawnNames.add(dedupName)
        drawnPoiCount += 1

        val accentColor = if (isDarkTheme) poi.category.pinColorDark else poi.category.pinColorLight
        val codeColor = if (isDarkTheme) poi.category.labelColorDark else poi.category.labelColorLight

        // 1. Tactical Rally Pace-Note Placard (drawn behind right point of diamond)
        poiTagRectF.set(tagLeft, sy - tagHalfH + shadowOffY, tagRight, sy + tagHalfH + shadowOffY)
        nc.drawRoundRect(poiTagRectF, tagCorner, tagCorner, poiShadowPaint)

        poiTagRectF.set(tagLeft, sy - tagHalfH, tagRight, sy + tagHalfH)
        nc.drawRoundRect(poiTagRectF, tagCorner, tagCorner, poiTagBgPaint)
        poiTagBorderPaint.color = accentColor.copy(alpha = if (isDarkTheme) 0.72f else 0.58f).toArgb()
        nc.drawRoundRect(poiTagRectF, tagCorner, tagCorner, poiTagBorderPaint)

        // Monospace rally sector code (PIT / SVC / SUP / MED) + crisp business name
        poiCodePaint.color = codeColor.toArgb()
        nc.drawText(codeText, codeX, sy + poiCodePx * 0.34f, poiCodePaint)
        nc.drawText(displayLabel, labelStartX, sy + poiTextPx * 0.34f, poiLabelPaint)

        // 2. Rotated Rally Checkpoint Diamond Beacon anchored at exact GPS coordinate
        setDiamondPath(sx, sy + shadowOffY, diamondR + 0.5f)
        nc.drawPath(poiDiamondPath, poiShadowPaint)

        setDiamondPath(sx, sy, diamondR)
        poiPinFillPaint.color = accentColor.toArgb()
        nc.drawPath(poiDiamondPath, poiPinFillPaint)
        nc.drawPath(poiDiamondPath, poiPinBorderPaint)

        // Minimal white motorsport waypoint glyph inside diamond
        drawPoiCategoryGlyph(nc, poi.category, sx, sy, diamondR * 0.84f, poiGlyphPaint)

        renderedPoiTargets.add(
            RenderedPoiTarget(
                screenX = sx,
                screenY = sy,
                labelRightX = tagRight + 6f,
                poi = poi
            )
        )
    }

    // Source A: Live Overpass nearby POIs (food pit stops, auto parts/service, fuel, supply)
    for (i in 0 until nearbyPois.size) {
        if (drawnPoiCount >= maxPois) break
        val poi = nearbyPois[i]
        val sx = (lngToWorldX(poi.lng, worldSize) - topLeftWorldX).toFloat()
        val sy = (latToWorldY(poi.lat, worldSize) - topLeftWorldY).toFloat()
        tryDrawSinglePoi(sx, sy, poi)
    }

    // Source B: Worldwide OpenFreeMap MVT vector-tile POIs (for any panned stage area)
    for (tIdx in 0 until tiles.size) {
        if (drawnPoiCount >= maxPois) break
        val pt = tiles[tIdx]
        val tilePois = pt.tile.pois
        for (pIdx in 0 until tilePois.size) {
            if (drawnPoiCount >= maxPois) break
            val feat = tilePois[pIdx]
            val sx = pt.originX + feat.x * pt.tilePx
            val sy = pt.originY + feat.y * pt.tilePx
            if (sx < minX + diamondR || sx > maxX - 68f || sy < minY + diamondR || sy > maxY - diamondR) continue
            val lat = worldYToLat(topLeftWorldY + sy, worldSize)
            val lng = wrapLng(worldXToLng(topLeftWorldX + sx, worldSize))
            tryDrawSinglePoi(
                sx = sx,
                sy = sy,
                poi = MapPoiItem(
                    id = "mvt_${pt.tile.z}_${pt.tile.x}_${pt.tile.y}_$pIdx",
                    name = feat.name,
                    category = feat.category,
                    lat = lat,
                    lng = lng,
                    rank = feat.rank
                )
            )
        }
    }
}

/**
 * Draws crisp minimal white motorsport glyphs inside each rotated rally checkpoint diamond.
 */
private fun drawPoiCategoryGlyph(
    nc: android.graphics.Canvas,
    category: PoiCategory,
    cx: Float,
    cy: Float,
    pinR: Float,
    paint: Paint
) {
    val s = pinR * 0.46f
    val strokeW = (pinR * 0.16f).coerceAtLeast(1.4f)
    paint.strokeWidth = strokeW

    when (category) {
        PoiCategory.FOOD_DRINK -> {
            // Pit-stop utensil bars
            paint.style = Paint.Style.STROKE
            val lx = cx - s * 0.4f
            val rx = cx + s * 0.4f
            nc.drawLine(lx, cy - s * 0.82f, lx, cy + s * 0.82f, paint)
            nc.drawLine(lx - s * 0.28f, cy - s * 0.82f, lx - s * 0.28f, cy - s * 0.14f, paint)
            nc.drawLine(lx + s * 0.28f, cy - s * 0.82f, lx + s * 0.28f, cy - s * 0.14f, paint)
            nc.drawLine(lx - s * 0.28f, cy - s * 0.14f, lx + s * 0.28f, cy - s * 0.14f, paint)
            nc.drawLine(rx, cy - s * 0.82f, rx, cy + s * 0.82f, paint)
            paint.style = Paint.Style.FILL
            nc.drawOval(rx - s * 0.25f, cy - s * 0.85f, rx + s * 0.25f, cy + s * 0.05f, paint)
        }

        PoiCategory.AUTO_PARTS -> {
            // Service-park wrench silhouette
            paint.style = Paint.Style.STROKE
            nc.drawLine(cx - s * 0.62f, cy + s * 0.62f, cx + s * 0.62f, cy - s * 0.62f, paint)
            nc.drawCircle(cx + s * 0.52f, cy - s * 0.52f, s * 0.34f, paint)
            paint.style = Paint.Style.FILL
            nc.drawCircle(cx - s * 0.62f, cy + s * 0.62f, s * 0.22f, paint)
        }

        PoiCategory.SHOPPING -> {
            // Supply crate / bag icon
            paint.style = Paint.Style.FILL
            nc.drawRect(cx - s * 0.64f, cy - s * 0.24f, cx + s * 0.64f, cy + s * 0.76f, paint)
            paint.style = Paint.Style.STROKE
            nc.drawArc(
                cx - s * 0.38f,
                cy - s * 0.82f,
                cx + s * 0.38f,
                cy + s * 0.04f,
                180f,
                180f,
                false,
                paint
            )
        }

        PoiCategory.HEALTH -> {
            // Medical cross (+)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = strokeW * 1.4f
            nc.drawLine(cx - s * 0.7f, cy, cx + s * 0.7f, cy, paint)
            nc.drawLine(cx, cy - s * 0.7f, cx, cy + s * 0.7f, paint)
        }

        PoiCategory.LODGING -> {
            // Bivouac tent chevron
            paint.style = Paint.Style.STROKE
            nc.drawLine(cx - s * 0.75f, cy + s * 0.62f, cx, cy - s * 0.68f, paint)
            nc.drawLine(cx, cy - s * 0.68f, cx + s * 0.75f, cy + s * 0.62f, paint)
            nc.drawLine(cx - s * 0.75f, cy + s * 0.62f, cx + s * 0.75f, cy + s * 0.62f, paint)
        }

        PoiCategory.OUTDOORS -> {
            // Stage flag / waypoint pennant
            paint.style = Paint.Style.STROKE
            nc.drawLine(cx - s * 0.45f, cy - s * 0.78f, cx - s * 0.45f, cy + s * 0.8f, paint)
            paint.style = Paint.Style.FILL
            nc.drawRect(cx - s * 0.45f, cy - s * 0.75f, cx + s * 0.65f, cy - s * 0.05f, paint)
        }

        PoiCategory.CIVIC -> {
            // Control checkpoint target reticle
            paint.style = Paint.Style.STROKE
            nc.drawCircle(cx, cy, s * 0.62f, paint)
            paint.style = Paint.Style.FILL
            nc.drawCircle(cx, cy, s * 0.24f, paint)
        }
    }
}

fun DrawScope.drawInterchangeableRouteLine(
    points: List<Pair<Offset, Double>>,
    lineStyle: RouteLineStyle,
    baseColor: Color,
    strokeWidthPx: Float,
    speedLimitMph: Double,
    dashPhase: Float = 0f,
    reusablePath: Path? = null
) {
    if (points.size < 2) return

    val fullPath = (reusablePath?.also { it.rewind() } ?: Path()).apply {
        moveTo(points.first().first.x, points.first().first.y)
        for (i in 1 until points.size) {
            lineTo(points[i].first.x, points[i].first.y)
        }
    }

    when (lineStyle) {
        RouteLineStyle.NEON_SOLID -> {
            drawPath(
                path = fullPath,
                color = baseColor.copy(alpha = 0.28f),
                style = Stroke(width = strokeWidthPx * 2.3f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            drawPath(
                path = fullPath,
                color = Color.White,
                style = Stroke(width = strokeWidthPx * 1.35f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            drawPath(
                path = fullPath,
                color = baseColor,
                style = Stroke(width = strokeWidthPx, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }

        RouteLineStyle.SPEED_HEATMAP -> {
            // Single continuous outer casing drawn ONCE underneath so joints never look like dots
            drawPath(
                path = fullPath,
                color = Color.White.copy(alpha = 0.92f),
                style = Stroke(width = strokeWidthPx * 1.48f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            // Continuous color-interpolated gradient ribbon: Green (normal) -> Amber -> Red (higher speeding)
            for (i in 0 until points.size - 1) {
                val (p1, speed1) = points[i]
                val (p2, speed2) = points[i + 1]
                val c1 = speedHeatmapColor(speed1, speedLimitMph)
                val c2 = speedHeatmapColor(speed2, speedLimitMph)
                val dx = p2.x - p1.x
                val dy = p2.y - p1.y
                if (dx * dx + dy * dy > 0.25f) {
                    drawLine(
                        brush = Brush.linearGradient(
                            colors = listOf(c1, c2),
                            start = p1,
                            end = p2
                        ),
                        start = p1,
                        end = p2,
                        strokeWidth = strokeWidthPx * 1.06f,
                        cap = StrokeCap.Round
                    )
                } else {
                    drawLine(
                        color = c2,
                        start = p1,
                        end = p2,
                        strokeWidth = strokeWidthPx * 1.06f,
                        cap = StrokeCap.Round
                    )
                }
            }
        }

        RouteLineStyle.DASHED_TACTICAL -> {
            drawPath(
                path = fullPath,
                color = Color.White.copy(alpha = 0.85f),
                style = Stroke(width = strokeWidthPx * 1.45f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            drawPath(
                path = fullPath,
                color = baseColor,
                style = Stroke(
                    width = strokeWidthPx,
                    cap = StrokeCap.Butt,
                    join = StrokeJoin.Round,
                    pathEffect = PathEffect.dashPathEffect(
                        intervals = floatArrayOf(strokeWidthPx * 3.2f, strokeWidthPx * 1.8f),
                        phase = -dashPhase
                    )
                )
            )
        }

        RouteLineStyle.DOTTED_PULSE -> {
            drawPath(
                path = fullPath,
                color = baseColor.copy(alpha = 0.25f),
                style = Stroke(width = strokeWidthPx * 0.65f, cap = StrokeCap.Round)
            )
            drawPath(
                path = fullPath,
                color = baseColor,
                style = Stroke(
                    width = strokeWidthPx * 1.25f,
                    cap = StrokeCap.Round,
                    pathEffect = PathEffect.dashPathEffect(
                        intervals = floatArrayOf(1f, strokeWidthPx * 2.6f),
                        phase = -dashPhase
                    )
                )
            )
        }

        RouteLineStyle.DOUBLE_RAIL -> {
            drawPath(
                path = fullPath,
                color = baseColor,
                style = Stroke(width = strokeWidthPx * 1.65f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            drawPath(
                path = fullPath,
                color = Color.White,
                style = Stroke(width = strokeWidthPx * 0.68f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }
}

/**
 * Maps a point's speed relative to the active speed limit to a smooth continuous heatmap color:
 * - Normal driving (at or below limit - 4 mph): vibrant Green (HyperMint)
 * - Approaching / slightly over limit: smooth Green -> Amber blend
 * - Higher speeding (+2 mph to +15 mph over limit): smooth Amber -> Red (SignalCrimson) blend
 */
fun speedHeatmapColor(speedMph: Double, speedLimitMph: Double): Color {
    val safeLimit = speedLimitMph.coerceAtLeast(15.0)
    val delta = speedMph - safeLimit
    return when {
        delta <= -4.0 -> HyperMint
        delta <= 2.0 -> {
            val t = ((delta + 4.0) / 6.0).toFloat().coerceIn(0f, 1f)
            lerp(HyperMint, SolarAmber, t)
        }
        else -> {
            val t = ((delta - 2.0) / 13.0).toFloat().coerceIn(0f, 1f)
            lerp(SolarAmber, SignalCrimson, t)
        }
    }
}

private fun wrapLng(lng: Double): Double {
    var v = ((lng + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
    if (v == -180.0 && lng > 0) v = 180.0
    return v
}

private fun lngToWorldX(lng: Double, worldSize: Double): Double =
    ((lng + 180.0) / 360.0) * worldSize

private fun latToWorldY(lat: Double, worldSize: Double): Double {
    val clamped = lat.coerceIn(-85.0511, 85.0511)
    val rad = Math.toRadians(clamped)
    return (1.0 - ln(tan(rad) + 1.0 / cos(rad)) / PI) / 2.0 * worldSize
}

private fun worldXToLng(worldX: Double, worldSize: Double): Double =
    (worldX / worldSize) * 360.0 - 180.0

private fun worldYToLat(worldY: Double, worldSize: Double): Double {
    val n = PI - 2.0 * PI * worldY / worldSize
    return Math.toDegrees(atan(sinh(n)))
}

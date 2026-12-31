package com.kudari.app.ui.components

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.CustomAccessibilityAction
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.content.ContextWrapper
import android.view.WindowManager
import android.graphics.Paint
import android.graphics.PointF
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.kudari.app.data.MapLibreStyleBuilder
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.dp
import com.kudari.app.data.GpsTelemetryManager
import com.kudari.app.data.LiveMotionSmoother
import com.kudari.app.data.MapTileCache
import com.kudari.app.data.garage.MarkerPicture
import com.kudari.app.data.garage.markerFacesRight
import com.kudari.app.data.garage.rememberGarageMarker
import com.kudari.app.model.CongestionLevel
import com.kudari.app.model.DestinationSuggestion
import com.kudari.app.model.AlertGroups
import com.kudari.app.model.GeoPointData
import com.kudari.app.data.LocalPlaceIndex
import com.kudari.app.model.MapPlaces
import com.kudari.app.model.RallyWorld
import com.kudari.app.model.MapPoiItem
import com.kudari.app.model.MapStyle
import com.kudari.app.model.OsmRoadMarker
import com.kudari.app.model.PoiCategory
import com.kudari.app.model.RoadReport
import com.kudari.app.model.RoadReportType
import com.kudari.app.model.RouteLineColor
import com.kudari.app.model.RouteLineStyle
import com.kudari.app.model.RouteOption
import com.kudari.app.ui.theme.ElectricCyan
import com.kudari.app.ui.theme.HyperMint
import com.kudari.app.ui.theme.InkPrimary
import com.kudari.app.ui.theme.SignalCrimson
import com.kudari.app.ui.theme.SolarAmber
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import org.maplibre.android.style.sources.VectorSource
import org.maplibre.geojson.Point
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
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.roundToInt
import kotlin.math.tan

private const val TILE_SIZE_PX = 256.0
private const val MIN_ZOOM = 3.0
private const val MAX_ZOOM = 19.5

/** Camera pitch used by the tilted 3D view, in degrees. */
const val MAP_3D_TILT_DEG = 58f

/**
 * The phone's fastest screen refresh rate (60, 90, 120 Hz...). The map and follow camera run at
 * this rate so the map is as smooth as the screen allows at speed.
 */
@Suppress("DEPRECATION")
private fun maxDisplayRefreshHz(context: Context): Int {
    val display = (context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.defaultDisplay
    val best = display?.supportedModes?.maxOfOrNull { it.refreshRate } ?: display?.refreshRate ?: 60f
    return best.roundToInt().coerceAtLeast(60)
}

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Below this speed with no route shown, the GPS pulse holds still to save battery. */
private const val OVERLAY_IDLE_SPEED_MPH = 2.0
private const val OVERLAY_IDLE_CHECK_MS = 300L

/** Frame rate for the GPS pulse and moving route dashes drawn over the map. */
private const val OVERLAY_FPS = 20

/**
 * Draw-phase camera state for InteractiveRouteMap.
 * Reading these properties only inside Canvas draw blocks guarantees zero Compose recompositions
 * across the screen during panning, flinging, and pinch-zooming.
 *
 * [pixelScale] is the screen pixels per 256-unit tile pixel. The MapLibre map sets it to the
 * display density, so zoom `z` here equals MapLibre zoom `z - 1` and finger pans map 1:1.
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
    var pixelScale by mutableDoubleStateOf(1.0)

    /** Zoom the map followed the car at before it was moved off it; recentering goes back to it. */
    internal var followZoom: Double = Double.NaN

    /** Map rotation in degrees clockwise from north (the compass direction at the top of the screen). */
    var bearingDeg by mutableDoubleStateOf(0.0)

    private fun worldSizeAt(zoom: Double): Double = TILE_SIZE_PX * pixelScale * 2.0.pow(zoom)

    fun snapTo(lat: Double, lng: Double) {
        centerLat = lat.coerceIn(-85.0, 85.0)
        centerLng = wrapLng(lng)
    }

    fun rotateBy(deltaDeg: Double) {
        bearingDeg = normalizeBearing(bearingDeg + deltaDeg)
    }

    /** Screen-space offset (relative to the center) to world-pixel offset, undoing map rotation. */
    private fun screenToWorldOffset(dx: Double, dy: Double): Pair<Double, Double> {
        val b = Math.toRadians(bearingDeg)
        val c = cos(b)
        val s = sin(b)
        return (dx * c - dy * s) to (dx * s + dy * c)
    }

    private fun worldToScreenOffset(wx: Double, wy: Double): Pair<Double, Double> {
        val b = Math.toRadians(-bearingDeg)
        val c = cos(b)
        val s = sin(b)
        return (wx * c - wy * s) to (wx * s + wy * c)
    }

    /** Map coordinate under a screen pixel inside a viewport of [viewportW] x [viewportH] (untilted). */
    fun screenToLatLng(x: Float, y: Float, viewportW: Float, viewportH: Float): Pair<Double, Double> {
        val worldSize = worldSizeAt(zoomLevel)
        val (ox, oy) = screenToWorldOffset(x - viewportW * 0.5, y - viewportH * 0.5)
        val wx = lngToWorldX(centerLng, worldSize) + ox
        val wy = latToWorldY(centerLat, worldSize) + oy
        return worldYToLat(wy, worldSize).coerceIn(-85.0, 85.0) to wrapLng(worldXToLng(wx, worldSize))
    }

    /**
     * Rough distance in meters from the middle of the map to a corner of a [viewportW] x
     * [viewportH] pixel view: how much ground is on screen. Search uses it to look there first.
     */
    fun viewRadiusMeters(viewportW: Float, viewportH: Float): Double {
        val metersPerPixel = 40_075_016.686 * cos(Math.toRadians(centerLat)) / worldSizeAt(zoomLevel)
        return metersPerPixel * kotlin.math.hypot(viewportW.toDouble(), viewportH.toDouble()) / 2.0
    }

    fun zoomBy(delta: Double) {
        zoomLevel = (zoomLevel + delta).coerceIn(MIN_ZOOM, MAX_ZOOM)
    }

    fun panByPixels(dx: Float, dy: Float) {
        val worldSize = worldSizeAt(zoomLevel)
        val (ox, oy) = screenToWorldOffset(dx.toDouble(), dy.toDouble())
        val cx = lngToWorldX(centerLng, worldSize) - ox
        val cy = latToWorldY(centerLat, worldSize) - oy
        centerLng = wrapLng(worldXToLng(cx, worldSize))
        centerLat = worldYToLat(cy, worldSize).coerceIn(-85.0, 85.0)
    }

    /** Top-down fallback projection, used until the GL map is ready. */
    internal fun flatToScreen(lat: Double, lng: Double, viewportW: Float, viewportH: Float): Offset {
        val worldSize = worldSizeAt(zoomLevel)
        val (sx, sy) = worldToScreenOffset(
            lngToWorldX(lng, worldSize) - lngToWorldX(centerLng, worldSize),
            latToWorldY(lat, worldSize) - latToWorldY(centerLat, worldSize)
        )
        return Offset((sx + viewportW * 0.5).toFloat(), (sy + viewportH * 0.5).toFloat())
    }
}

/**
 * Heading the recenter button turns the map to: the car's last direction of travel when it has
 * moved (so a parked car's GPS noise can't point the camera sideways), else the smoothed heading,
 * else the last fix's GPS bearing. Android reports 0 for "no bearing", so 0 counts as unknown.
 */
internal fun recenterHeading(travelDeg: Double?, smoothedDeg: Double, fixBearing: Float): Double? = when {
    travelDeg != null && travelDeg.isFinite() -> ((travelDeg % 360.0) + 360.0) % 360.0
    smoothedDeg.isFinite() && smoothedDeg != 0.0 -> ((smoothedDeg % 360.0) + 360.0) % 360.0
    fixBearing.isFinite() && fixBearing > 0f -> fixBearing.toDouble() % 360.0
    else -> null
}

/** Zoom used behind the car when the driver's own isn't known. */
internal const val DEFAULT_FOLLOW_ZOOM = 16.6

/** Further out than this the road ahead can't be read, so it is never kept as the driving view. */
private const val MIN_FOLLOW_ZOOM = 13.0

/**
 * Zoom to go back to when the map picks the car up again, or null to leave the zoom alone. [saved]
 * is the zoom from before the map left the car (NaN when there is none) and [current] the zoom now.
 * [behindCar] always ends at a zoom to drive by, so a view of a whole route can't get stuck there.
 */
internal fun recenterZoom(saved: Double, current: Double, behindCar: Boolean): Double? {
    val target = if (saved.isFinite()) saved else current
    return when {
        behindCar && target < MIN_FOLLOW_ZOOM -> DEFAULT_FOLLOW_ZOOM
        saved.isFinite() -> saved
        else -> null
    }
}

/** Signed turn in degrees (-180..180] that takes [from] to [to] the short way round. */
internal fun shortestBearingDelta(from: Double, to: Double): Double {
    var d = (to - from) % 360.0
    if (d > 180.0) d -= 360.0 else if (d <= -180.0) d += 360.0
    return d
}

internal fun normalizeBearing(deg: Double): Double {
    var b = deg % 360.0
    if (b < 0) b += 360.0
    return b
}

/**
 * Keeps the MapLibre GL camera in lockstep with [MapCameraState] and exposes its projection, so
 * the Compose overlays (route, puck, pins) land on the right spot in 2D, tilted and rotated views.
 * The camera is only ever pushed one way (state -> MapLibre); MapLibre's own gestures are off.
 */
@Stable
class MapLibreCameraBridge {
    var map: MapLibreMap? = null

    /** Goes up each time a new style finishes loading, so effects can re-attach to its sources. */
    var styleVersion by mutableIntStateOf(0)
    var tiltDeg: Double = 0.0

    /** Pixels of top camera padding; pushes the camera's focus (and a followed car) down the screen. */
    var focusTopPx: Double = 0.0

    /** The same for the other sides, for a screen with cards on it (the car's). */
    var focusLeftPx: Double = 0.0
    var focusRightPx: Double = 0.0
    var focusBottomPx: Double = 0.0
    private var lastFocusTop = Double.NaN
    private var lastFocusOther = Double.NaN
    private var lastLat = Double.NaN
    private var lastLng = Double.NaN
    private var lastZoom = Double.NaN
    private var lastTilt = Double.NaN
    private var lastBearing = Double.NaN
    private val scratchPoint = PointF()

    val isReady: Boolean get() = map != null
    val isTilted: Boolean get() = map != null && tiltDeg > 1.0

    /** Hands the camera to the map. True when that moved it. */
    fun sync(cam: MapCameraState): Boolean {
        val m = map ?: return false
        val lat = cam.centerLat
        val lng = cam.centerLng
        val zoom = cam.zoomLevel - 1.0
        val tilt = tiltDeg
        val bearing = cam.bearingDeg
        val focusTop = focusTopPx
        val focusOther = focusLeftPx + focusRightPx * 7.0 + focusBottomPx * 31.0
        if (lat == lastLat && lng == lastLng && zoom == lastZoom && tilt == lastTilt &&
            bearing == lastBearing && focusTop == lastFocusTop && focusOther == lastFocusOther
        ) return false
        lastFocusTop = focusTop
        lastFocusOther = focusOther
        lastLat = lat
        lastLng = lng
        lastZoom = zoom
        lastTilt = tilt
        lastBearing = bearing
        m.moveCamera(
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder()
                    .target(LatLng(lat, lng))
                    .zoom(zoom)
                    .tilt(tilt)
                    .bearing(bearing)
                    .padding(focusLeftPx, focusTop, focusRightPx, focusBottomPx)
                    .build()
            )
        )
        return true
    }

    fun invalidate() {
        lastLat = Double.NaN
    }

    fun toScreen(lat: Double, lng: Double): Offset? {
        val m = map ?: return null
        val p = m.projection.toScreenLocation(LatLng(lat, lng))
        return Offset(p.x, p.y)
    }

    fun fromScreen(x: Float, y: Float): Pair<Double, Double>? {
        val m = map ?: return null
        scratchPoint.set(x, y)
        val ll = m.projection.fromScreenLocation(scratchPoint)
        if (ll.latitude.isNaN() || ll.longitude.isNaN()) return null
        return ll.latitude to ll.longitude
    }
}

/**
 * One gesture step: the ground point that was under [from] ends up under [to], while zoom and
 * rotation change by [zoomDelta] levels and [rotateDeg] degrees around that point. Goes through
 * the GL projection when it is ready, so it is exact in tilted and rotated views.
 */
internal fun MapCameraState.applyGesture(
    bridge: MapLibreCameraBridge,
    from: Offset,
    to: Offset,
    zoomDelta: Double,
    rotateDeg: Double,
    viewportW: Float,
    viewportH: Float
) {
    if (bridge.isReady) {
        bridge.sync(this)
        val anchor = bridge.fromScreen(from.x, from.y)
        if (zoomDelta != 0.0) zoomBy(zoomDelta)
        if (rotateDeg != 0.0) rotateBy(rotateDeg)
        if (anchor != null) {
            bridge.sync(this)
            val now = bridge.fromScreen(to.x, to.y)
            if (now != null) {
                var dLng = anchor.second - now.second
                if (dLng > 180.0) dLng -= 360.0 else if (dLng < -180.0) dLng += 360.0
                snapTo(centerLat + (anchor.first - now.first), centerLng + dLng)
                return
            }
        }
        return
    }
    // Top-down fallback before the GL map exists.
    val anchor = screenToLatLng(from.x, from.y, viewportW, viewportH)
    if (zoomDelta != 0.0) zoomBy(zoomDelta)
    if (rotateDeg != 0.0) rotateBy(rotateDeg)
    val now = screenToLatLng(to.x, to.y, viewportW, viewportH)
    snapTo(centerLat + (anchor.first - now.first), centerLng + (anchor.second - now.second))
}

internal data class RenderedPoiTarget(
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
    /** Traffic lights and stop signs on the selected route. */
    routeControls: List<com.kudari.app.navigation.RouteControl> = emptyList(),
    /** Junctions with traffic lights around the car, with or without a route. */
    nearbyLights: List<com.kudari.app.navigation.LightJunction> = emptyList(),
    nearbyPois: List<MapPoiItem> = emptyList(),
    showPois: Boolean = true,
    hiddenPoiCategories: Set<PoiCategory> = emptySet(),
    followGps: Boolean,
    recenterNonce: Int,
    tileCache: MapTileCache,
    onUserPan: () -> Unit,
    /** Every touch on the map: true while a finger is down, false when the last one lifts. */
    onMapTouch: (fingerDown: Boolean) -> Unit = {},
    onPoiTapped: (MapPoiItem) -> Unit = {},
    customStart: GeoPointData? = null,
    customFinish: GeoPointData? = null,
    onLongPress: ((Double, Double) -> Unit)? = null,
    threeD: Boolean = false,
    headingUpFollow: Boolean = false,
    modifier: Modifier = Modifier
) {
    @Suppress("UNUSED_VARIABLE")
    val unusedTileCache = tileCache // Kept for call-site compatibility; the GL map caches its own tiles.
    val onLongPressState = rememberUpdatedState(onLongPress)
    var hasSnappedToGps by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val followGpsState = rememberUpdatedState(followGps)
    val onUserPanState = rememberUpdatedState(onUserPan)
    val onMapTouchState = rememberUpdatedState(onMapTouch)
    val leaveFollow: () -> Unit = {
        // A zoom still being returned to is the one to keep, not the halfway point.
        if (followGpsState.value && !cameraState.followZoom.isFinite()) cameraState.followZoom = cameraState.zoomLevel
        onUserPanState.value()
    }
    val onPoiTappedState = rememberUpdatedState(onPoiTapped)
    val renderedPoiTargets = remember { ArrayList<RenderedPoiTarget>(32) }

    val density = LocalDensity.current.density
    LaunchedEffect(density) { cameraState.pixelScale = density.toDouble() }

    val bridge = remember { MapLibreCameraBridge() }

    // Places baked into the map tiles, read from whatever the map is showing. They need no network
    // call, so markers show up even when the live OpenStreetMap lookup fails or is rate limited.
    var tilePois by remember { mutableStateOf<List<MapPoiItem>>(emptyList()) }
    LaunchedEffect(bridge, showPois) {
        if (!showPois) {
            tilePois = emptyList()
            return@LaunchedEffect
        }
        var lastKey = ""
        var lastQueryMs = 0L
        var readsHere = 0
        while (isActive) {
            delay(800L)
            val now = System.currentTimeMillis()
            val key = "${(cameraState.centerLat * 2000).toLong()}_${(cameraState.centerLng * 2000).toLong()}_${(cameraState.zoomLevel * 4).toInt()}"
            // Re-read when the camera moved, and a few more times while tiles finish loading.
            if (key == lastKey && (now - lastQueryMs < 4000L || readsHere >= 3)) continue
            readsHere = if (key == lastKey) readsHere + 1 else 0
            lastKey = key
            lastQueryMs = now
            if (cameraState.zoomLevel - 1.0 < POI_MIN_GL_ZOOM) {
                if (tilePois.isNotEmpty()) tilePois = emptyList()
                continue
            }
            tilePois = queryTilePois(bridge)
            // Let search find places the map shows (see LocalPlaceIndex).
            LocalPlaceIndex.remember(tilePois)
        }
    }
    val shownPois = remember(nearbyPois, tilePois, hiddenPoiCategories, showPois) {
        if (!showPois) {
            emptyList()
        } else {
            MapPlaces.merge(nearbyPois, tilePois, hiddenPoiCategories, cameraState.centerLat, cameraState.centerLng)
        }
    }
    // While following during a drive, the map turns so the car's heading points up and the car
    // sits in the lower part of the screen, showing more road ahead (behind-the-car view).
    val headingUpState = rememberUpdatedState(headingUpFollow)
    val focusFractionState = animateFloatAsState(
        targetValue = if (headingUpFollow) 0.30f else 0f,
        animationSpec = tween(durationMillis = 650),
        label = "followFocus"
    )
    val tiltState = animateFloatAsState(
        targetValue = if (threeD) MAP_3D_TILT_DEG else 0f,
        animationSpec = tween(durationMillis = 650),
        label = "mapTilt"
    )

    // Per-frame motion smoothing: GPS arrives ~1 Hz, but the puck, heading cone and follow camera
    // glide at display refresh rate using dead-reckoning between fixes (see LiveMotionSmoother).
    val motionSmoother = remember { LiveMotionSmoother() }
    val smoothedLocation = remember { mutableStateOf<GeoPointData?>(null) }
    // Phone compass, for the puck heading cone while parked or slow (spinning the phone turns it).
    // Not while driving: a phone in a mount beside the car's metal can read any direction, and at a
    // light the cone then pointed back down the road. There it keeps the way the car was going.
    val phoneHeading = rememberDeviceHeading { smoothedLocation.value?.let { it.lat to it.lng } }
    val noHeading = remember { mutableStateOf<Float?>(null) }
    val compassHeading = if (headingUpFollow) noHeading else phoneHeading

    LaunchedEffect(currentLocation) {
        if (currentLocation == null) {
            motionSmoother.reset()
            smoothedLocation.value = null
        } else {
            motionSmoother.onFix(currentLocation, System.nanoTime() / 1_000_000L)
            if (smoothedLocation.value == null) smoothedLocation.value = motionSmoother.currentPoint()
        }
    }

    // True while the recenter button swings the map back behind the car, so the per-frame
    // heading-up easing below doesn't fight that turn.
    val recenterTurning = remember { mutableStateOf(false) }

    // Track active fling inertia job so any new touch (or a recenter) cancels inertia instantly
    var flingJob by remember { mutableStateOf<Job?>(null) }

    // Runs again when the first GPS fix arrives, so a drive started without one still gets its view.
    LaunchedEffect(followGps, recenterNonce, currentLocation != null) {
        if (followGps) {
            // A fling still coasting would drag the map off the car again.
            flingJob?.cancel()
            flingJob = null
        }
        val target = smoothedLocation.value ?: currentLocation
        if (target != null && (followGps || !hasSnappedToGps)) {
            cameraState.snapTo(target.lat, target.lng)
            hasSnappedToGps = true
        }
        if (target == null || !followGps) return@LaunchedEffect
        // Recentering during a drive puts the camera back behind the car (heading up, at the zoom
        // it was following at), even after the driver twisted or zoomed the map, and even when
        // stopped at a light: it uses the car's last direction of travel, not the parked phone's
        // GPS bearing. Works the same in 2D and 3D, since tilt comes from the view setting.
        val zoomFrom = cameraState.zoomLevel
        val zoomTo = recenterZoom(cameraState.followZoom, zoomFrom, behindCar = headingUpState.value)
        val heading = if (headingUpState.value) {
            recenterHeading(motionSmoother.travelBearingDeg, motionSmoother.bearingDeg, target.bearing)
        } else {
            null
        }
        if (heading == null && zoomTo == null) return@LaunchedEffect
        // Kept until the camera gets there: this can be cut short and has to finish next time.
        if (zoomTo != null) cameraState.followZoom = zoomTo
        recenterTurning.value = heading != null
        try {
            val start = cameraState.bearingDeg
            val progress = Animatable(0f)
            progress.animateTo(1f, tween(durationMillis = 450)) {
                if (heading != null) {
                    // Aim at the live heading each frame, so a car that keeps turning is met.
                    val goal = recenterHeading(
                        motionSmoother.travelBearingDeg,
                        motionSmoother.bearingDeg,
                        heading.toFloat()
                    ) ?: heading
                    val delta = shortestBearingDelta(start, goal)
                    cameraState.bearingDeg = normalizeBearing(start + delta * value)
                }
                if (zoomTo != null) {
                    cameraState.zoomLevel = (zoomFrom + (zoomTo - zoomFrom) * value).coerceIn(MIN_ZOOM, MAX_ZOOM)
                }
                // Keep the car pinned while the camera turns, so the snap holds mid-animation.
                motionSmoother.currentPoint()?.let { cameraState.snapTo(it.lat, it.lng) }
            }
            cameraState.followZoom = Double.NaN
        } finally {
            recenterTurning.value = false
        }
    }

    LaunchedEffect(motionSmoother) {
        var lastFrameMs = 0L
        var idle = false
        while (isActive) {
            // With nothing moving, check far less often.
            if (idle) delay(150L)
            // While moving, step on every display frame (vsync), at the screen's full refresh rate.
            // A fixed delay() before each frame landed between vsyncs, so camera moves came at
            // uneven 33/50 ms gaps and the map stuttered at speed.
            withFrameMillis { frameMs ->
                val dtSec = if (lastFrameMs == 0L) 0.016 else ((frameMs - lastFrameMs) / 1000.0).coerceIn(0.001, 0.1)
                lastFrameMs = frameMs
                val moved = motionSmoother.step(frameMs)
                var rotated = false
                if (moved) {
                    val pt = motionSmoother.currentPoint()
                    smoothedLocation.value = pt
                    if (pt != null && (followGpsState.value || !hasSnappedToGps)) {
                        cameraState.snapTo(pt.lat, pt.lng)
                        hasSnappedToGps = true
                    }
                }
                // Heading-up: ease the map rotation toward the car's (already smoothed) heading.
                // Only while moving, since GPS heading is noise when parked.
                val pt = smoothedLocation.value
                if (pt != null && followGpsState.value && headingUpState.value && pt.speedMph > 3.0 &&
                    !recenterTurning.value
                ) {
                    var delta = (pt.bearing.toDouble() - cameraState.bearingDeg) % 360.0
                    if (delta > 180.0) delta -= 360.0 else if (delta < -180.0) delta += 360.0
                    if (abs(delta) > 0.05) {
                        cameraState.rotateBy(delta * (1.0 - exp(-dtSec * 5.0)))
                        rotated = true
                    }
                }
                idle = !moved && !rotated
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .semantics {
                contentDescription = "Map"
                // TalkBack can't pinch or drag, so zoom and pan are offered as actions.
                customActions = listOf(
                    CustomAccessibilityAction("Zoom in") { cameraState.zoomBy(1.0); true },
                    CustomAccessibilityAction("Zoom out") { cameraState.zoomBy(-1.0); true },
                    CustomAccessibilityAction("Move map up") {
                        leaveFollow(); cameraState.panByPixels(0f, 400f); true
                    },
                    CustomAccessibilityAction("Move map down") {
                        leaveFollow(); cameraState.panByPixels(0f, -400f); true
                    },
                    CustomAccessibilityAction("Move map left") {
                        leaveFollow(); cameraState.panByPixels(400f, 0f); true
                    },
                    CustomAccessibilityAction("Move map right") {
                        leaveFollow(); cameraState.panByPixels(-400f, 0f); true
                    }
                )
            }
    ) {
        // Layer 1: GPU-rendered vector base map (MapLibre + OpenFreeMap) with 2D / tilted 3D views.
        MapLibreBaseMap(
            bridge = bridge,
            cameraState = cameraState,
            mapStyle = mapStyle,
            isDarkTheme = isDarkTheme,
            threeD = threeD,
            modifier = Modifier.fillMaxSize()
        )

        // Rally map: 3D pines, fences and the finish arch, built from the tiles around the camera.
        val finishTarget = remember(mapStyle, routeOptions, selectedRouteIndex, selectedDestination) {
            if (mapStyle != MapStyle.RALLY || selectedDestination == null) {
                null
            } else {
                rallyFinishTarget(
                    routeOptions.getOrNull(selectedRouteIndex)?.points.orEmpty(),
                    selectedDestination,
                    cameraState.bearingDeg
                )
            }
        }
        RallyMapSceneryEffects(
            bridge = bridge,
            cameraState = cameraState,
            active = mapStyle == MapStyle.RALLY,
            styleVersion = bridge.styleVersion,
            finish = finishTarget,
            places = shownPois
        )

        val junctionControls = remember(routeControls) { com.kudari.app.navigation.RouteControls.perJunction(routeControls) }
        val otherLights = remember(nearbyLights, routeControls) {
            com.kudari.app.navigation.NearbyLights.notOnRoute(nearbyLights, routeControls)
        }

        // Layer 2: route lines and the driven trail, under the place pins so a line never cuts
        // through a name like "McDonald's".
        LiveMapOverlayCanvas(
            part = OverlayPart.LINES,
            cameraState = cameraState,
            bridge = bridge,
            tiltState = tiltState,
            focusFractionState = focusFractionState,
            lineStyle = lineStyle,
            lineColor = lineColor,
            lineWidthDp = lineWidthDp,
            currentLocationState = smoothedLocation,
            compassHeadingState = compassHeading,
            trackedPath = trackedPath,
            activeSpeedLimitMph = activeSpeedLimitMph,
            routeOptions = routeOptions,
            selectedRouteIndex = selectedRouteIndex,
            selectedDestination = selectedDestination,
            roadReports = roadReports,
            osmMarkers = osmMarkers,
            routeControls = junctionControls,
            customStart = customStart,
            customFinish = customFinish,
            modifier = Modifier.fillMaxSize()
        )

        // Layer 3: Rally waypoint pins for nearby POIs, projected through the live camera.
        PoiPinsCanvas(
            cameraState = cameraState,
            bridge = bridge,
            tiltState = tiltState,
            focusFractionState = focusFractionState,
            isDarkTheme = isDarkTheme,
            ringColor = mapStyle.resolveVectorTheme(isDarkTheme)?.ground ?: Color(0xFF10141C),
            nearbyPois = shownPois,
            renderedPoiTargets = renderedPoiTargets,
            modifier = Modifier.fillMaxSize()
        )

        // Satellite has no theme colors; its photos are mostly dark green.
        val mapGround = mapStyle.resolveVectorTheme(isDarkTheme)?.ground ?: mapStyle.fallbackBgColor
        val carTone = remember(mapGround) { mapTone(mapGround, night = mapGround.luminance() < 0.3f) }
        // Layer 4: alerts, destination and stage markers and the GPS puck, above the place pins.
        LiveMapOverlayCanvas(
            part = OverlayPart.MARKERS,
            cameraState = cameraState,
            bridge = bridge,
            tiltState = tiltState,
            focusFractionState = focusFractionState,
            lineStyle = lineStyle,
            lineColor = lineColor,
            lineWidthDp = lineWidthDp,
            currentLocationState = smoothedLocation,
            compassHeadingState = compassHeading,
            trackedPath = trackedPath,
            activeSpeedLimitMph = activeSpeedLimitMph,
            routeOptions = routeOptions,
            selectedRouteIndex = selectedRouteIndex,
            selectedDestination = selectedDestination,
            roadReports = roadReports,
            osmMarkers = osmMarkers,
            routeControls = junctionControls,
            otherLights = otherLights,
            customStart = customStart,
            customFinish = customFinish,
            carTone = carTone,
            modifier = Modifier.fillMaxSize()
        )

        // Layer 5: Transparent gesture surface on top, so pans, pinches, rotations, taps and long
        // presses always drive MapCameraState (the GL map never handles touches itself).
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(cameraState) {
                    val tapSlopPx = 8.dp.toPx()
                    val pinHitRadiusPx = 30.dp.toPx()
                    val labelHitHalfHeightPx = 18.dp.toPx()
                    // Multi-tap zoom: double tap zooms in one level, triple tap zooms out one level.
                    // The double-tap zoom waits out the double-tap window so a third tap can turn
                    // it into a zoom out instead of zooming in and then back out.
                    val multiTapSlopPx = 40.dp.toPx()
                    val multiTapWindowMs = viewConfiguration.doubleTapTimeoutMillis
                    var tapCount = 0
                    var lastTapUpMs = 0L
                    var lastTapPos = Offset.Zero
                    var pendingDoubleTap: Job? = null
                    var tapZoomJob: Job? = null
                    fun animateTapZoom(at: Offset, levels: Double) {
                        val w = size.width.toFloat()
                        val h = size.height.toFloat()
                        // While following the car, zoom around the screen center and keep following.
                        val anchor = if (followGpsState.value) Offset(w / 2f, h / 2f) else at
                        tapZoomJob?.cancel()
                        tapZoomJob = scope.launch {
                            val durationNs = 260_000_000L
                            var startNs = 0L
                            var applied = 0.0
                            while (isActive && applied != levels) {
                                withFrameNanos { frameNs ->
                                    if (startNs == 0L) startNs = frameNs
                                    val t = ((frameNs - startNs).toDouble() / durationNs).coerceIn(0.0, 1.0)
                                    val eased = 1.0 - (1.0 - t) * (1.0 - t) * (1.0 - t)
                                    val target = levels * eased
                                    val before = cameraState.zoomLevel
                                    cameraState.applyGesture(bridge, anchor, anchor, target - applied, 0.0, w, h)
                                    applied = if (t >= 1.0 || (cameraState.zoomLevel == before && target != applied)) {
                                        levels
                                    } else {
                                        target
                                    }
                                }
                            }
                        }
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        onMapTouchState.value(true)
                        val downPos = down.position
                        flingJob?.cancel()
                        flingJob = null
                        tapZoomJob?.cancel()
                        val w = size.width.toFloat()
                        val h = size.height.toFloat()
                        val screenCenter = Offset(w / 2f, h / 2f)

                        val velocityTracker = VelocityTracker()
                        var didMultiTouch = false
                        var didMove = false
                        var totalPanPx = 0f
                        var longPressFired = false
                        val longPressMs = viewConfiguration.longPressTimeoutMillis

                        // Rotate and zoom each need a deliberate twist or pinch to start, and
                        // whichever starts first makes the other much harder to trigger.
                        val twoFingerLock = TwoFingerGestureLock()

                        // Pinch speed (zoom levels per second), smoothed, for the zoom fling.
                        var zoomVelocity = 0.0
                        var lastZoomMs = 0L
                        var lastPinchCentroid = screenCenter
                        var lastEventMs = down.uptimeMillis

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
                                bridge.sync(cameraState)
                                val (lat, lng) = bridge.fromScreen(downPos.x, downPos.y)
                                    ?: cameraState.screenToLatLng(downPos.x, downPos.y, w, h)
                                onLongPressState.value?.invoke(lat, lng)
                                continue
                            }
                            val stillDown = event.changes.any { it.pressed }
                            onMapTouchState.value(stillDown)
                            val nowMs = event.changes.firstOrNull()?.uptimeMillis ?: lastEventMs
                            lastEventMs = nowMs
                            val pressedChanges = event.changes.filter { it.pressed }
                            val pressedCount = pressedChanges.size
                            if (pressedCount >= 2) {
                                didMultiTouch = true
                            }

                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            val rotationChange = if (pressedCount >= 2) event.calculateRotation() else 0f
                            val centroid = event.calculateCentroid(useCurrent = true)

                            val twoFinger = if (pressedCount >= 2) {
                                twoFingerLock.update(zoomChange, rotationChange)
                            } else {
                                null
                            }
                            val rotateDeg = twoFinger?.rotateDeg ?: 0.0
                            // One finger can't pinch; with two, zoom waits for the lock to allow it.
                            val zoomDelta = twoFinger?.zoomLevels ?: 0.0

                            if (panChange != Offset.Zero || zoomDelta != 0.0 || rotateDeg != 0.0) {
                                totalPanPx += hypot(panChange.x, panChange.y)
                                if (totalPanPx > tapSlopPx || zoomDelta != 0.0 || rotateDeg != 0.0) {
                                    didMove = true
                                    if (followGpsState.value) {
                                        leaveFollow()
                                    }
                                    val c = if (centroid != Offset.Unspecified) centroid else screenCenter
                                    cameraState.applyGesture(
                                        bridge = bridge,
                                        from = c - panChange,
                                        to = c,
                                        zoomDelta = zoomDelta,
                                        rotateDeg = rotateDeg,
                                        viewportW = w,
                                        viewportH = h
                                    )
                                    if (pressedCount >= 2 && zoomDelta != 0.0) {
                                        val dtSec = if (lastZoomMs == 0L) {
                                            0.016
                                        } else {
                                            (nowMs - lastZoomMs).coerceIn(4L, 100L) / 1000.0
                                        }
                                        zoomVelocity = zoomVelocity * 0.5 + (zoomDelta / dtSec) * 0.5
                                        lastZoomMs = nowMs
                                        lastPinchCentroid = c
                                    }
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

                        if (longPressFired || didMove || didMultiTouch) {
                            // Anything but a clean tap ends a double/triple tap sequence.
                            pendingDoubleTap?.cancel()
                            pendingDoubleTap = null
                            tapCount = 0
                        }
                        if (longPressFired) {
                            // Long press handled: no tap, no fling.
                        } else if (!didMove && !didMultiTouch) {
                            val inSequence = tapCount > 0 &&
                                lastEventMs - lastTapUpMs <= multiTapWindowMs &&
                                hypot(downPos.x - lastTapPos.x, downPos.y - lastTapPos.y) <= multiTapSlopPx
                            tapCount = if (inSequence) tapCount + 1 else 1
                            lastTapUpMs = lastEventMs
                            lastTapPos = downPos
                            when (tapCount) {
                                2 -> {
                                    pendingDoubleTap?.cancel()
                                    pendingDoubleTap = scope.launch {
                                        delay(multiTapWindowMs)
                                        tapCount = 0
                                        animateTapZoom(downPos, 1.0)
                                    }
                                }
                                3 -> {
                                    pendingDoubleTap?.cancel()
                                    pendingDoubleTap = null
                                    tapCount = 0
                                    animateTapZoom(downPos, -1.0)
                                }
                            }
                            // Hit-test visible POI pins & labels for one-tap routing (first tap only)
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
                            if (bestTarget != null && tapCount == 1) {
                                onPoiTappedState.value(bestTarget.poi)
                            }
                        } else if (didMultiTouch) {
                            // Velocity zoom: a quick spread or pinch keeps zooming after the fingers
                            // lift, faster the quicker the flick, then eases out.
                            val recentPinch = lastZoomMs != 0L && lastEventMs - lastZoomMs <= 90L
                            if (recentPinch && abs(zoomVelocity) > 1.6) {
                                val anchor = lastPinchCentroid
                                flingJob = scope.launch {
                                    var v = zoomVelocity.coerceIn(-9.0, 9.0)
                                    var lastFrameNs = 0L
                                    while (isActive && abs(v) > 0.25) {
                                        withFrameNanos { frameNs ->
                                            if (lastFrameNs != 0L) {
                                                val dt = ((frameNs - lastFrameNs) / 1_000_000_000.0)
                                                    .coerceIn(0.001, 0.05)
                                                val before = cameraState.zoomLevel
                                                cameraState.applyGesture(bridge, anchor, anchor, v * dt, 0.0, w, h)
                                                // Stop at the zoom limits instead of pushing against them.
                                                if (cameraState.zoomLevel == before) v = 0.0
                                                v *= exp(-4.2 * dt)
                                            }
                                            lastFrameNs = frameNs
                                        }
                                    }
                                }
                            }
                        } else if (didMove) {
                            // Smooth exponential deceleration fling after a single-finger swipe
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
                                                cameraState.applyGesture(
                                                    bridge,
                                                    screenCenter,
                                                    Offset(screenCenter.x + vx * dt, screenCenter.y + vy * dt),
                                                    0.0,
                                                    0.0,
                                                    w,
                                                    h
                                                )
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
        )
    }
}

/**
 * Hosts the MapLibre [MapView]. Style JSON is generated from the app's map themes and only
 * reloaded when the theme changes; the 2D/3D switch just flips building layer visibility while
 * the camera pitch animates.
 */
@Composable
private fun MapLibreBaseMap(
    bridge: MapLibreCameraBridge,
    cameraState: MapCameraState,
    mapStyle: MapStyle,
    isDarkTheme: Boolean,
    threeD: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    // Raised buildings are the slowest part of the map. Old phones get them flat in the tilted view.
    val oldGraphics = remember { !hasVulkan(context) }
    val raisedBuildings = threeD && mapStyle.buildings3d && !oldGraphics
    val raisedBuildingsState = rememberUpdatedState(raisedBuildings)
    var loadedStyleKey by remember { mutableStateOf<String?>(null) }
    var mapReady by remember { mutableStateOf(false) }

    val mapView = remember {
        MapLibre.getInstance(context.applicationContext)
        val options = MapLibreMapOptions.createFromAttributes(context)
            .textureMode(true)
            .attributionEnabled(false)
            .logoEnabled(false)
            .compassEnabled(false)
        MapView(context, options).apply {
            onCreate(null)
            // Render as fast as the screen refreshes, matching the follow camera, so the map never
            // lags the Compose puck and route drawn over it.
            setMaximumFps(maxDisplayRefreshHz(context))
        }
    }

    // Many phones (adaptive refresh) keep an app at 60 Hz unless it asks for more. While the map
    // is on screen, ask for the screen's fastest mode at the current resolution.
    DisposableEffect(context) {
        val window = context.findActivity()?.window
        @Suppress("DEPRECATION")
        val display = (context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.defaultDisplay
        val previousModeId = window?.attributes?.preferredDisplayModeId ?: 0
        val current = display?.mode
        val fastest = display?.supportedModes
            ?.filter { current == null || (it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight) }
            ?.maxByOrNull { it.refreshRate }
        if (window != null && fastest != null) {
            window.attributes = window.attributes.also { it.preferredDisplayModeId = fastest.modeId }
        }
        onDispose {
            if (window != null && fastest != null) {
                window.attributes = window.attributes.also { it.preferredDisplayModeId = previousModeId }
            }
        }
    }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        // Catch up with the current lifecycle state.
        val state = lifecycleOwner.lifecycle.currentState
        if (state.isAtLeast(Lifecycle.State.STARTED)) mapView.onStart()
        if (state.isAtLeast(Lifecycle.State.RESUMED)) mapView.onResume()
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            bridge.map = null
            val now = lifecycleOwner.lifecycle.currentState
            if (now.isAtLeast(Lifecycle.State.RESUMED)) mapView.onPause()
            if (now.isAtLeast(Lifecycle.State.STARTED)) mapView.onStop()
            mapView.onDestroy()
        }
    }

    DisposableEffect(mapView) {
        mapView.getMapAsync { map ->
            map.uiSettings.setAllGesturesEnabled(false)
            map.uiSettings.setAttributionEnabled(false)
            map.uiSettings.setLogoEnabled(false)
            map.uiSettings.setCompassEnabled(false)
            map.setMinZoomPreference(1.0)
            map.setMaxZoomPreference(20.0)
            map.setMaxPitchPreference(60.0)
            bridge.map = map
            bridge.invalidate()
            bridge.sync(cameraState)
            mapReady = true
        }
        onDispose { }
    }

    // The map takes its tint from the app theme (palette, Material You or wallpaper colors).
    val accent = MaterialTheme.colorScheme.primary
    val surface = MaterialTheme.colorScheme.background
    val styleKey = "${mapStyle.name}_${if (isDarkTheme) "dark" else "light"}_${accent.toArgb()}_${surface.toArgb()}"
    LaunchedEffect(mapReady, styleKey) {
        val map = bridge.map ?: return@LaunchedEffect
        if (loadedStyleKey == styleKey) return@LaunchedEffect
        loadedStyleKey = styleKey
        val json = MapLibreStyleBuilder.build(mapStyle, isDarkTheme, raisedBuildingsState.value, accent, surface, oldGraphics)
        var builder = Style.Builder().fromJson(json)
        if (mapStyle == MapStyle.RALLY) {
            builder = builder
                .withImage(MapLibreStyleBuilder.IMAGE_RALLY_DIRT, RallyTextures.dirt(isDarkTheme))
                .withImage(MapLibreStyleBuilder.IMAGE_RALLY_GRASS, RallyTextures.grass(isDarkTheme))
        }
        map.setStyle(builder) { style ->
            applyBuildingMode(style, raisedBuildingsState.value)
            bridge.styleVersion += 1
        }
    }

    LaunchedEffect(mapReady, raisedBuildings) {
        val style = bridge.map?.style ?: return@LaunchedEffect
        if (style.isFullyLoaded) applyBuildingMode(style, raisedBuildings)
    }

    AndroidView(factory = { mapView }, modifier = modifier)
}

/** Lowest MapLibre zoom at which place markers are drawn (matches the overlay's cut-off). */
internal const val POI_MIN_GL_ZOOM = 13.6

/** Reads the named places (food, gas, shops, ...) out of the map tiles that are loaded right now. */
internal fun queryTilePois(bridge: MapLibreCameraBridge): List<MapPoiItem> {
    val style = bridge.map?.style ?: return emptyList()
    if (!style.isFullyLoaded) return emptyList()
    val source = style.getSource(MapLibreStyleBuilder.VECTOR_SOURCE_ID) as? VectorSource ?: return emptyList()
    return try {
        val features = source.querySourceFeatures(arrayOf("poi"), null)
        val out = ArrayList<MapPoiItem>(minOf(features.size, 400))
        for (f in features) {
            val pt = f.geometry() as? Point ?: continue
            fun str(key: String): String? =
                if (f.hasNonNullValueForProperty(key)) f.getStringProperty(key) else null
            val rank = if (f.hasNonNullValueForProperty("rank")) f.getNumberProperty("rank")?.toInt() else null
            MapPlaces.fromTile(
                id = f.id(),
                name = str("name") ?: str("name_en") ?: str("name:latin"),
                cls = str("class"),
                subclass = str("subclass"),
                tileRank = rank,
                lat = pt.latitude(),
                lng = pt.longitude()
            )?.let { out.add(it) }
            if (out.size >= 400) break
        }
        out
    } catch (e: Exception) {
        emptyList()
    }
}

/** Phones without Vulkan are old ones: the map draws with OpenGL ES and raised buildings make it lag. */
internal fun hasVulkan(context: Context): Boolean =
    context.packageManager.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_VERSION, VULKAN_1_0_3)

/** The version MapLibre asks for before it draws with Vulkan instead of OpenGL ES. */
private const val VULKAN_1_0_3 = 0x400003

internal fun applyBuildingMode(style: Style, raised: Boolean) {
    val flat = if (raised) Property.NONE else Property.VISIBLE
    val extruded = if (raised) Property.VISIBLE else Property.NONE
    MapLibreStyleBuilder.flatBuildingLayers.forEach { id ->
        style.getLayer(id)?.setProperties(PropertyFactory.visibility(flat))
    }
    style.getLayer(MapLibreStyleBuilder.LAYER_BUILDING_3D)?.setProperties(PropertyFactory.visibility(extruded))
}

@Composable
private fun PoiPinsCanvas(
    cameraState: MapCameraState,
    bridge: MapLibreCameraBridge,
    tiltState: State<Float>,
    focusFractionState: State<Float>,
    isDarkTheme: Boolean,
    ringColor: Color,
    nearbyPois: List<MapPoiItem>,
    renderedPoiTargets: ArrayList<RenderedPoiTarget>,
    modifier: Modifier = Modifier
) {
    val placedBoxes = remember { ArrayList<RectF>(64) }
    val drawnNames = remember { HashSet<String>(64) }
    val poiDiamondPath = remember { android.graphics.Path() }
    // Marker outlines are rebuilt into these two paths instead of new ones per marker per frame.
    val poiShadowShapePath = remember { Path() }
    val poiMarkerShapePath = remember { Path() }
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
    val iconPainters: Map<PoiCategory, Painter> = PoiCategory.entries.associateWith { rememberVectorPainter(it.icon) }
    val rallyStyle = com.kudari.app.ui.theme.isRallyUi

    Canvas(modifier = modifier) {
        val zoomLevel = cameraState.zoomLevel
        @Suppress("UNUSED_VARIABLE")
        val lat = cameraState.centerLat
        @Suppress("UNUSED_VARIABLE")
        val lng = cameraState.centerLng
        @Suppress("UNUSED_VARIABLE")
        val brg = cameraState.bearingDeg
        bridge.tiltDeg = tiltState.value.toDouble()
        bridge.focusTopPx = focusFractionState.value * size.height.toDouble()
        bridge.sync(cameraState)

        renderedPoiTargets.clear()
        if (nearbyPois.isEmpty() || zoomLevel < 14.6) return@Canvas
        placedBoxes.clear()
        drawnNames.clear()
        val w = size.width
        val h = size.height
        drawIntoCanvas { canvas ->
            drawPoiOverlayPass(
                nc = canvas.nativeCanvas,
                nearbyPois = nearbyPois,
                project = { la, ln -> bridge.toScreen(la, ln) ?: cameraState.flatToScreen(la, ln, w, h) },
                isDarkTheme = isDarkTheme,
                ringColorArgb = if (isDarkTheme) ringColor.toArgb() else android.graphics.Color.WHITE,
                zoomLevel = zoomLevel - 1.0,
                minX = 24f,
                maxX = w - 24f,
                minY = 78f,
                maxY = h - 200f,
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
                poiTagBorderPaint = poiTagBorderPaint,
                iconPainters = iconPainters,
                poiShadowShapePath = poiShadowShapePath,
                poiMarkerShapePath = poiMarkerShapePath,
                rallyStyle = rallyStyle
            )
        }
    }
}

/** The overlay is drawn in two parts, with the place pins between them. */
private enum class OverlayPart {
    /** Route choices, the active route and the driven trail. */
    LINES,
    /** Road alerts, destination and stage markers, and the GPS puck. */
    MARKERS
}

@Composable
private fun LiveMapOverlayCanvas(
    part: OverlayPart,
    cameraState: MapCameraState,
    bridge: MapLibreCameraBridge,
    tiltState: State<Float>,
    focusFractionState: State<Float>,
    lineStyle: RouteLineStyle,
    lineColor: RouteLineColor,
    lineWidthDp: Float,
    currentLocationState: State<GeoPointData?>,
    compassHeadingState: State<Float?>,
    trackedPath: List<GeoPointData>,
    activeSpeedLimitMph: Int,
    routeOptions: List<RouteOption>,
    selectedRouteIndex: Int,
    selectedDestination: DestinationSuggestion?,
    roadReports: List<RoadReport>,
    osmMarkers: List<OsmRoadMarker>,
    routeControls: List<com.kudari.app.navigation.RouteControl>,
    otherLights: List<com.kudari.app.navigation.LightJunction> = emptyList(),
    customStart: GeoPointData? = null,
    customFinish: GeoPointData? = null,
    /** Fits the Garage car's colors to the map under this overlay; see [mapTone]. */
    carTone: ColorFilter? = null,
    modifier: Modifier = Modifier
) {
    // The GPS pulse and the moving route dashes tick at OVERLAY_FPS instead of the display's full
    // refresh rate (often 90-120 Hz). An infinite transition would redraw this whole overlay, route
    // and all, every frame for as long as the map is open, which is a big part of the phone heating up.
    val gpsPulseState = remember { mutableFloatStateOf(0.35f) }
    val dashPhaseState = remember { mutableFloatStateOf(0f) }
    // "Remove animations" in Android settings: the pulse and dashes stay still.
    val reduceMotion = rememberReduceMotion()
    // The Garage car picked as the map marker, or null for the classic dot.
    val garageMarkerState = rememberGarageMarker()
    val markerFacing = remember { booleanArrayOf(false) }
    // Parked with no route on screen, nothing needs to move: the loop idles without touching
    // state, so the overlay stops redrawing until the car moves or a route appears.
    val hasRouteState = rememberUpdatedState(routeOptions.isNotEmpty())
    LaunchedEffect(reduceMotion) {
        if (reduceMotion) return@LaunchedEffect
        val start = System.nanoTime()
        while (isActive) {
            val moving = (currentLocationState.value?.speedMph ?: 0.0) > OVERLAY_IDLE_SPEED_MPH
            if (!moving && !hasRouteState.value) {
                delay(OVERLAY_IDLE_CHECK_MS)
                continue
            }
            val ms = (System.nanoTime() - start) / 1_000_000L
            gpsPulseState.floatValue = 0.35f + 0.65f * ((ms % 1500L) / 1500f)
            dashPhaseState.floatValue = 64f * ((ms % 1600L) / 1600f)
            delay(1000L / OVERLAY_FPS)
        }
    }

    // Pre-allocated Path objects reused via rewind() to keep overlay draws GC-free
    val reusableAltPath = remember { Path() }
    val reusableRoutePath = remember { Path() }
    val reusableTrackPath = remember { Path() }
    val reusableConePath = remember { Path() }
    val reusableAlertPath = remember { Path() }
    // Regrouped only when the zoom crosses a half level, not on every frame of a pinch.
    val alertZoom = remember(cameraState) { derivedStateOf { floor(cameraState.zoomLevel * 2.0) / 2.0 } }
    val alertGroups = remember(osmMarkers) { derivedStateOf { AlertGroups.of(osmMarkers, alertZoom.value) } }
    val alertCountPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
    }
    val alertPainters: Map<RoadReportType, Painter> =
        RoadReportType.entries.associateWith { rememberVectorPainter(it.icon) }

    Canvas(modifier = modifier) {
        // Read in the draw phase only: per-frame puck motion redraws this canvas without recomposing.
        val currentLocation = currentLocationState.value
        @Suppress("UNUSED_VARIABLE")
        val camKey = cameraState.zoomLevel + cameraState.centerLat + cameraState.centerLng
        val mapBearing = cameraState.bearingDeg
        bridge.tiltDeg = tiltState.value.toDouble()
        bridge.focusTopPx = focusFractionState.value * size.height.toDouble()
        bridge.sync(cameraState)
        val w = size.width
        val h = size.height

        // In the tilted view, ground points far behind the bottom of the screen can sit behind
        // the camera, where a perspective projection mirrors them back onto the screen. Lines are
        // clipped and markers skipped there. "Visible" is a half-plane on the ground: anything no
        // more than one bottom-to-center distance behind the bottom edge (works for any bearing).
        var clipLat0 = 0.0
        var clipLng0 = 0.0
        var clipDx = 0.0
        var clipDy = 0.0
        var clipLen2 = 0.0
        var clipCos = 1.0
        if (bridge.isTilted) {
            val bottom = bridge.fromScreen(w / 2f, h)
            val mid = bridge.fromScreen(w / 2f, h / 2f)
            if (bottom != null && mid != null) {
                clipCos = cos(Math.toRadians(bottom.first))
                clipLat0 = bottom.first
                clipLng0 = bottom.second
                clipDy = mid.first - bottom.first
                var dLng = mid.second - bottom.second
                if (dLng > 180.0) dLng -= 360.0 else if (dLng < -180.0) dLng += 360.0
                clipDx = dLng * clipCos
                clipLen2 = clipDx * clipDx + clipDy * clipDy
            }
        }

        /** >= 0 when the ground point is safely in front of the camera. */
        fun frontness(lat: Double, lng: Double): Double {
            if (clipLen2 <= 0.0) return 1.0
            var dLng = lng - clipLng0
            if (dLng > 180.0) dLng -= 360.0 else if (dLng < -180.0) dLng += 360.0
            return (dLng * clipCos) * clipDx + (lat - clipLat0) * clipDy + clipLen2
        }

        fun inFront(lat: Double, lng: Double): Boolean = frontness(lat, lng) >= 0.0

        fun toScreenOffset(lat: Double, lng: Double): Offset =
            bridge.toScreen(lat, lng) ?: cameraState.flatToScreen(lat, lng, w, h)

        fun projectRuns(points: List<GeoPointData>): List<List<Pair<Offset, Double>>> {
            val runs = ArrayList<List<Pair<Offset, Double>>>(1)
            var cur = ArrayList<Pair<Offset, Double>>(points.size)
            var prev: GeoPointData? = null
            var prevF = 0.0
            for (pt in points) {
                val p = prev
                val f = frontness(pt.lat, pt.lng)
                val ptIn = f >= 0.0
                if (p != null && (prevF >= 0.0) != ptIn && f != prevF) {
                    val t = prevF / (prevF - f)
                    val cross = toScreenOffset(
                        p.lat + (pt.lat - p.lat) * t,
                        p.lng + (pt.lng - p.lng) * t
                    ) to (p.speedMph + (pt.speedMph - p.speedMph) * t)
                    cur.add(cross)
                    if (!ptIn) {
                        if (cur.size >= 2) runs.add(cur)
                        cur = ArrayList()
                    }
                }
                if (ptIn) cur.add(toScreenOffset(pt.lat, pt.lng) to pt.speedMph)
                prev = pt
                prevF = f
            }
            if (cur.size >= 2) runs.add(cur)
            return runs
        }

        fun fillPath(path: Path, runs: List<List<Pair<Offset, Double>>>) {
            path.rewind()
            runs.forEach { run ->
                run.forEachIndexed { i, (off, _) ->
                    if (i == 0) path.moveTo(off.x, off.y) else path.lineTo(off.x, off.y)
                }
            }
        }

        if (part == OverlayPart.LINES) {
            // The ground on screen, so the parts of long lines that are far off it cost nothing.
            val edge = 24.dp.toPx()
            val shown = GroundBox.around(
                listOf(-edge to -edge, w + edge to -edge, -edge to h + edge, w + edge to h + edge).map { (x, y) ->
                    bridge.fromScreen(x, y)?.takeIf { inFront(it.first, it.second) }
                }
            )

            // 1. Real-Time Traffic Route Alternatives & Recommended Route
            routeOptions.forEachIndexed { idx, route ->
                if (route.points.size >= 2 && idx != selectedRouteIndex) {
                    fillPath(reusableAltPath, projectRuns(VisibleLine.withoutEnd(route.points, shown)))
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
                    CongestionLevel.CLEAR -> ElectricCyan
                    CongestionLevel.MODERATE -> SolarAmber
                    CongestionLevel.HEAVY -> SignalCrimson
                }
                fillPath(reusableRoutePath, projectRuns(VisibleLine.of(activeRoute.points, shown)))
                drawPath(
                    path = reusableRoutePath,
                    color = Color(0xFF0B0E14).copy(alpha = 0.75f),
                    style = Stroke(width = 9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                drawPath(
                    path = reusableRoutePath,
                    color = routeColor,
                    style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }

            // 2. Interchangeable Live Tracked GPS Route Line
            if (trackedPath.size >= 2) {
                // Keep the trail attached to the gliding puck between GPS fixes.
                val puck = currentLocation
                val last = trackedPath.last()
                val trail = if (puck != null &&
                    GpsTelemetryManager.haversineMeters(last.lat, last.lng, puck.lat, puck.lng) in 0.5..80.0
                ) {
                    trackedPath + puck
                } else {
                    trackedPath
                }
                val dashed = lineStyle == RouteLineStyle.DASHED_TACTICAL || lineStyle == RouteLineStyle.DOTTED_PULSE
                val seen = if (dashed) VisibleLine.withoutEnd(trail, shown) else VisibleLine.of(trail, shown)
                projectRuns(seen).forEach { run ->
                    drawInterchangeableRouteLine(
                        points = run,
                        lineStyle = lineStyle,
                        baseColor = lineColor.color,
                        strokeWidthPx = lineWidthDp.dp.toPx(),
                        speedLimitMph = activeSpeedLimitMph.toDouble(),
                        dashPhase = dashPhaseState.value,
                        reusablePath = reusableTrackPath
                    )
                }
            }
        }
        if (part == OverlayPart.LINES) return@Canvas

        val controlHalf = routeControlHalfDp(cameraState.zoomLevel).dp.toPx()

        // 2a. The other traffic lights around the car, only close enough in that they stay apart.
        if (cameraState.zoomLevel >= com.kudari.app.navigation.NearbyLights.MIN_ZOOM) {
            val lat = cameraState.centerLat
            val lng = cameraState.centerLng
            val reach = com.kudari.app.navigation.NearbyLights.reachMeters(cameraState.zoomLevel, lat, bridge.isTilted)
            otherLights.forEach { light ->
                // Cheap check first: only the few lights in reach are projected on every frame.
                if (com.kudari.app.navigation.NearbyLights.meters(lat, lng, light.lat, light.lng) > reach) return@forEach
                if (!inFront(light.lat, light.lng)) return@forEach
                val off = toScreenOffset(light.lat, light.lng)
                if (off.x !in -40f..(w + 40f) || off.y !in -40f..(h + 40f)) return@forEach
                drawRouteControl(
                    com.kudari.app.navigation.RoadControlType.TRAFFIC_LIGHT, off, controlHalf, reusableAlertPath
                )
            }
        }

        // 2b. Traffic lights and stop signs on the route. Zoomed out, ones that would overlap are left
        // out, so a long city route still shows its line.
        var lastControl: Offset? = null
        routeControls.forEach { control ->
            if (!inFront(control.lat, control.lng)) return@forEach
            val off = toScreenOffset(control.lat, control.lng)
            if (off.x !in -40f..(w + 40f) || off.y !in -40f..(h + 40f)) return@forEach
            val last = lastControl
            if (last != null && (off - last).getDistance() < controlHalf * 2.6f) return@forEach
            lastControl = off
            drawRouteControl(control.type, off, controlHalf, reusableAlertPath)
        }

        // 3. Road alerts (driver reports + mapped speed cameras etc.): a colored badge with a white
        // icon on a small pointer whose tip sits on the spot. Driver reports also get a soft
        // pulsing halo so fresh alerts catch the eye.
        val alertPulse = gpsPulseState.value
        fun drawAlertBadge(off: Offset, type: RoadReportType, live: Boolean, scale: Float) =
            drawMapAlertBadge(off, type, live, scale, alertPulse, reusableAlertPath, alertPainters[type])

        fun drawAlertCount(at: Offset, count: Int, color: Color, radius: Float) =
            drawMapAlertCount(at, count, color, radius, alertCountPaint)

        val dotsOnly = alertZoom.value < AlertGroups.DOT_ZOOM
        alertGroups.value.forEach { group ->
            val marker = group.lead
            if (!inFront(marker.lat, marker.lng)) return@forEach
            val off = toScreenOffset(marker.lat, marker.lng)
            if (off.x !in -40f..(size.width + 40f) || off.y !in -10f..(size.height + 60f)) return@forEach
            when {
                group.serious -> {
                    drawAlertBadge(off, marker.type, live = false, scale = 0.8f)
                    if (group.count > 1) {
                        val corner = Offset(off.x + 11.dp.toPx(), off.y - 26.dp.toPx())
                        drawAlertCount(corner, group.count, Color(0xFF1B1D22), 7.dp.toPx())
                    }
                }
                group.count > 1 -> drawAlertCount(off, group.count, marker.type.color, 10.dp.toPx())
                dotsOnly -> {
                    drawCircle(Color.White, 5.5.dp.toPx(), off)
                    drawCircle(marker.type.color, 4.dp.toPx(), off)
                }
                else -> drawAlertBadge(off, marker.type, live = false, scale = 0.8f)
            }
        }

        roadReports.forEach { report ->
            if (!inFront(report.lat, report.lng)) return@forEach
            val off = toScreenOffset(report.lat, report.lng)
            if (off.x in -60f..(size.width + 60f) && off.y in -10f..(size.height + 80f)) {
                drawAlertBadge(off, RoadReportType.fromKey(report.reportType), live = true, scale = 1f)
            }
        }

        // 4. Destination Pin
        if (selectedDestination != null && inFront(selectedDestination.lat, selectedDestination.lng)) {
            val destOff = toScreenOffset(selectedDestination.lat, selectedDestination.lng)
            drawCircle(color = SignalCrimson.copy(alpha = 0.22f), radius = 18.dp.toPx(), center = destOff)
            drawCircle(color = Color.White, radius = 9.5.dp.toPx(), center = destOff)
            drawCircle(color = SignalCrimson, radius = 6.5.dp.toPx(), center = destOff)
        }

        // 4b. Custom stage start (green) and finish (chequered) markers
        val stagePulse = gpsPulseState.value
        customStart?.takeIf { inFront(it.lat, it.lng) }?.let { pt ->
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
        customFinish?.takeIf { inFront(it.lat, it.lng) }?.let { pt ->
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
        if (currentLocation != null && inFront(currentLocation.lat, currentLocation.lng)) {
            val gpsOff = toScreenOffset(currentLocation.lat, currentLocation.lng)
            val gpsPulse = gpsPulseState.value

            // Moving: GPS course. Slow or parked: the phone's compass, so the cone turns with the
            // phone. The compass is only read when slow, so it doesn't redraw the overlay while driving.
            val slow = currentLocation.speedMph < PUCK_GPS_HEADING_MPH
            val heading = puckHeadingDeg(
                currentLocation.speedMph,
                currentLocation.bearing,
                if (slow) compassHeadingState.value else null
            )
            // Heading is relative to north; subtract the map rotation so it points the right way on screen.
            val screenHeading = heading - mapBearing
            val garageMarker = garageMarkerState.value
            val footing = garageMarker?.footing
            if (garageMarker != null && footing != null) {
                markerFacing[0] = markerFacesRight(screenHeading, markerFacing[0])
                val carWidth = groundedCarWidth(cameraState.zoomLevel)
                drawCarGroundLight(gpsOff, screenHeading, if (bridge.isTilted) tiltState.value else 0f, carWidth, gpsPulse)
                drawGroundedCar(garageMarker, footing, gpsOff, carWidth, markerFacing[0], carTone)
            } else {
                drawHeadingCone(reusableConePath, gpsOff, screenHeading, gpsPulse)
                if (garageMarker != null) {
                    drawPhotoMarker(garageMarker, gpsOff)
                } else {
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
    }
}

/** A road alert: a colored badge with a white icon on a pointer whose tip sits on [off]. */
internal fun DrawScope.drawMapAlertBadge(
    off: Offset,
    type: RoadReportType,
    live: Boolean,
    scale: Float,
    pulse: Float,
    path: Path,
    icon: Painter?
) {
    val half = 13.dp.toPx() * scale
    val corner = 8.dp.toPx() * scale
    val pointer = 6.dp.toPx() * scale
    val border = 2.dp.toPx() * scale
    val cx = off.x
    val cy = off.y - pointer - half
    if (live) {
        drawCircle(
            color = type.color.copy(alpha = (1f - pulse) * 0.45f),
            radius = half + (4f + pulse * 16f).dp.toPx(),
            center = Offset(cx, cy)
        )
    }
    // Shadow
    drawRoundRect(
        color = Color.Black.copy(alpha = 0.28f),
        topLeft = Offset(cx - half - border, cy - half - border + 2.dp.toPx()),
        size = androidx.compose.ui.geometry.Size((half + border) * 2, (half + border) * 2),
        cornerRadius = CornerRadius(corner + border)
    )
    // Pointer (white outline, then color)
    path.rewind()
    path.moveTo(cx - pointer - border, cy + half - 1f)
    path.lineTo(cx + pointer + border, cy + half - 1f)
    path.lineTo(off.x, off.y + border * 0.6f)
    path.close()
    drawPath(path, Color.White)
    path.rewind()
    path.moveTo(cx - pointer, cy + half - 1f)
    path.lineTo(cx + pointer, cy + half - 1f)
    path.lineTo(off.x, off.y - border * 0.4f)
    path.close()
    drawPath(path, type.color)
    // Badge
    drawRoundRect(
        color = Color.White,
        topLeft = Offset(cx - half - border, cy - half - border),
        size = androidx.compose.ui.geometry.Size((half + border) * 2, (half + border) * 2),
        cornerRadius = CornerRadius(corner + border)
    )
    drawRoundRect(
        color = type.color,
        topLeft = Offset(cx - half, cy - half),
        size = androidx.compose.ui.geometry.Size(half * 2, half * 2),
        cornerRadius = CornerRadius(corner)
    )
    icon?.let { painter ->
        val iconPx = half * 1.3f
        translate(left = cx - iconPx / 2f, top = cy - iconPx / 2f) {
            with(painter) {
                draw(
                    size = androidx.compose.ui.geometry.Size(iconPx, iconPx),
                    colorFilter = ColorFilter.tint(Color.White)
                )
            }
        }
    }
}

/** A round marker with the number of alerts in it. */
internal fun DrawScope.drawMapAlertCount(at: Offset, count: Int, color: Color, radius: Float, textPaint: Paint) {
    drawCircle(Color.Black.copy(alpha = 0.28f), radius + 1.5.dp.toPx(), Offset(at.x, at.y + 1.5.dp.toPx()))
    drawCircle(Color.White, radius + 1.5.dp.toPx(), at)
    drawCircle(color, radius, at)
    textPaint.textSize = radius * 1.25f
    drawContext.canvas.nativeCanvas.drawText(
        if (count > 99) "99" else count.toString(),
        at.x,
        at.y - (textPaint.ascent() + textPaint.descent()) / 2f,
        textPaint
    )
}

/** Where the Rally map's finish arch goes for a route along [points] to [destination]. */
internal fun rallyFinishTarget(
    points: List<GeoPointData>,
    destination: DestinationSuggestion,
    bearingDeg: Double
): RallyFinishTarget {
    if (points.size < 2) return RallyFinishTarget(destination.lat, destination.lng, bearingDeg)
    val end = points.last()
    // Heading over the last stretch (~30 m) so a tiny final segment doesn't twist the arch.
    var from = points[points.size - 2]
    for (i in points.size - 2 downTo 0) {
        from = points[i]
        if (abs(from.lat - end.lat) * 110_540.0 + abs(from.lng - end.lng) * 90_000.0 > 30.0) break
    }
    return RallyFinishTarget(end.lat, end.lng, RallyWorld.headingDeg(from.lat, from.lng, end.lat, end.lng))
}

/** The pulse and the heading cone under the classic dot and a car photo. */
private fun DrawScope.drawHeadingCone(path: Path, center: Offset, screenHeadingDeg: Double, pulse: Float) {
    drawCircle(
        color = ElectricCyan.copy(alpha = (1f - pulse) * 0.35f),
        radius = (12f + pulse * 24f).dp.toPx(),
        center = center
    )
    val bearingRad = Math.toRadians(screenHeadingDeg - 90.0)
    val coneLen = 30.dp.toPx()
    val coneSpread = 0.42
    path.rewind()
    path.moveTo(center.x, center.y)
    path.lineTo(
        center.x + (cos(bearingRad - coneSpread) * coneLen).toFloat(),
        center.y + (sin(bearingRad - coneSpread) * coneLen).toFloat()
    )
    path.lineTo(
        center.x + (cos(bearingRad + coneSpread) * coneLen).toFloat(),
        center.y + (sin(bearingRad + coneSpread) * coneLen).toFloat()
    )
    path.close()
    drawPath(path = path, color = ElectricCyan.copy(alpha = 0.28f))
}

/** A framed photo of the real car, drawn upright and never mirrored. */
private fun DrawScope.drawPhotoMarker(marker: MarkerPicture, center: Offset) {
    val side = PHOTO_MARKER_DP.dp.toPx()
    val half = side / 2f
    drawImage(
        image = marker.image,
        dstOffset = androidx.compose.ui.unit.IntOffset((center.x - half).roundToInt(), (center.y - half).roundToInt()),
        dstSize = androidx.compose.ui.unit.IntSize(side.roundToInt(), side.roundToInt()),
        filterQuality = androidx.compose.ui.graphics.FilterQuality.Medium
    )
}

/** Width of a car photo on the map. */
private const val PHOTO_MARKER_DP = 52f

internal fun DrawScope.drawPoiOverlayPass(
    nc: android.graphics.Canvas,
    nearbyPois: List<MapPoiItem>,
    project: (Double, Double) -> Offset,
    isDarkTheme: Boolean,
    ringColorArgb: Int,
    zoomLevel: Double,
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
    poiTagBorderPaint: Paint,
    iconPainters: Map<PoiCategory, Painter>,
    poiShadowShapePath: Path,
    poiMarkerShapePath: Path,
    rallyStyle: Boolean = true
) {
    val maxPois = when {
        zoomLevel >= 15.6 -> 24
        zoomLevel >= 14.6 -> 16
        else -> 10
    }
    val diamondR = 11.dp.toPx()
    val ringStroke = 1.6.dp.toPx()
    val shadowOffY = 1.3.dp.toPx()
    val tagOverlap = 3.dp.toPx()
    val tagPadLeft = 7.dp.toPx()
    val tagPadRight = 6.dp.toPx()
    val codeGap = 4.dp.toPx()
    val tagHalfH = 9.dp.toPx()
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

    fun drawPoiIcon(poi: MapPoiItem, cx: Float, cy: Float, iconPx: Float, tint: Color) {
        iconPainters[poi.category]?.let { painter ->
            translate(left = cx - iconPx / 2f, top = cy - iconPx / 2f) {
                with(painter) {
                    draw(
                        size = androidx.compose.ui.geometry.Size(iconPx, iconPx),
                        colorFilter = ColorFilter.tint(tint)
                    )
                }
            }
        }
    }

    // Rally: a route-book stage board. Black diamond marker with a livery-colored edge, and a
    // chamfered plate with a color bar, the category code in mono and the name in caps.
    fun drawRallyPoi(
        nc: android.graphics.Canvas,
        poi: MapPoiItem,
        sx: Float,
        sy: Float,
        label: String,
        tagLeft: Float,
        tagRight: Float,
        accent: Color
    ) {
        val plate = if (isDarkTheme) Color(0xF00B0F17) else Color(0xF5FFFFFF)
        val ink = if (isDarkTheme) Color(0xFFF4F4F5) else Color(0xFF0B0F17)
        val cut = 5.dp.toPx()
        val top = sy - tagHalfH
        val bottom = sy + tagHalfH
        // Plate shadow, then plate (cut top-right and bottom-left corners)
        poiDiamondPath.rewind()
        poiDiamondPath.moveTo(tagLeft, top + shadowOffY)
        poiDiamondPath.lineTo(tagRight - cut, top + shadowOffY)
        poiDiamondPath.lineTo(tagRight, top + cut + shadowOffY)
        poiDiamondPath.lineTo(tagRight, bottom + shadowOffY)
        poiDiamondPath.lineTo(tagLeft + cut, bottom + shadowOffY)
        poiDiamondPath.lineTo(tagLeft, bottom - cut + shadowOffY)
        poiDiamondPath.close()
        nc.drawPath(poiDiamondPath, poiShadowPaint)
        poiDiamondPath.offset(0f, -shadowOffY)
        poiTagBgPaint.color = plate.toArgb()
        nc.drawPath(poiDiamondPath, poiTagBgPaint)
        poiTagBorderPaint.color = accent.copy(alpha = 0.7f).toArgb()
        nc.drawPath(poiDiamondPath, poiTagBorderPaint)
        // Livery bar on the left edge
        poiPinFillPaint.color = accent.toArgb()
        poiTagRectF.set(tagLeft, top + 2.dp.toPx(), tagLeft + 2.5.dp.toPx(), bottom - cut)
        nc.drawRect(poiTagRectF, poiPinFillPaint)
        // Text: CODE in mono + NAME in caps
        val code = poi.category.rallyCode
        poiCodePaint.color = accent.toArgb()
        val textX = tagLeft + tagPadLeft
        nc.drawText(code, textX, sy + poiCodePx * 0.36f, poiCodePaint)
        poiLabelPaint.color = ink.toArgb()
        poiLabelPaint.letterSpacing = 0.04f
        nc.drawText(label, textX + poiCodePaint.measureText(code) + codeGap, sy + poiTextPx * 0.34f, poiLabelPaint)
        // Diamond marker
        setDiamondPath(sx, sy + shadowOffY, diamondR + 0.8f)
        nc.drawPath(poiDiamondPath, poiShadowPaint)
        setDiamondPath(sx, sy, diamondR)
        poiPinFillPaint.color = Color(0xFF0B0F17).toArgb()
        nc.drawPath(poiDiamondPath, poiPinFillPaint)
        poiPinBorderPaint.color = accent.toArgb()
        poiPinBorderPaint.strokeWidth = 2.dp.toPx()
        nc.drawPath(poiDiamondPath, poiPinBorderPaint)
        drawPoiIcon(poi, sx, sy, diamondR * 0.95f, accent)
    }

    // Minimal: quiet and premium. A solid category dot with a crisp ring and a soft shadow, and a
    // neutral pill label with a hairline border, like a shadcn badge.
    fun drawMinimalPoi(
        nc: android.graphics.Canvas,
        poi: MapPoiItem,
        sx: Float,
        sy: Float,
        label: String,
        tagLeft: Float,
        tagRight: Float,
        accent: Color
    ) {
        val pill = if (isDarkTheme) Color(0xF218181B) else Color(0xF7FFFFFF)
        val hairline = if (isDarkTheme) Color(0xFF3F3F46) else Color(0xFFE4E4E7)
        val ink = if (isDarkTheme) Color(0xFFFAFAFA) else Color(0xFF18181B)
        val ring = if (isDarkTheme) Color(0xFF09090B) else Color.White
        val r = diamondR * 0.9f
        // Label pill
        poiTagRectF.set(tagLeft, sy - tagHalfH + shadowOffY, tagRight, sy + tagHalfH + shadowOffY)
        nc.drawRoundRect(poiTagRectF, tagHalfH, tagHalfH, poiShadowPaint)
        poiTagRectF.set(tagLeft, sy - tagHalfH, tagRight, sy + tagHalfH)
        poiTagBgPaint.color = pill.toArgb()
        nc.drawRoundRect(poiTagRectF, tagHalfH, tagHalfH, poiTagBgPaint)
        poiTagBorderPaint.color = hairline.toArgb()
        nc.drawRoundRect(poiTagRectF, tagHalfH, tagHalfH, poiTagBorderPaint)
        poiLabelPaint.color = ink.toArgb()
        poiLabelPaint.letterSpacing = 0f
        nc.drawText(label, tagLeft + tagPadLeft, sy + poiTextPx * 0.34f, poiLabelPaint)
        // Dot marker: soft shadow, ring, fill, white glyph
        poiPinFillPaint.color = android.graphics.Color.argb(40, 0, 0, 0)
        nc.drawCircle(sx, sy + shadowOffY * 1.5f, r + 2.5.dp.toPx(), poiPinFillPaint)
        poiPinFillPaint.color = ring.toArgb()
        nc.drawCircle(sx, sy, r + 2.dp.toPx(), poiPinFillPaint)
        poiPinFillPaint.color = accent.toArgb()
        nc.drawCircle(sx, sy, r, poiPinFillPaint)
        drawPoiIcon(poi, sx, sy, r * 1.15f, Color.White)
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

        val shortName = if (poi.name.length > 19) "${poi.name.take(17).trimEnd()}…" else poi.name
        val displayLabel = if (rallyStyle) shortName.uppercase(Locale.US) else shortName
        poiLabelPaint.letterSpacing = if (rallyStyle) 0.04f else 0f
        poiLabelPaint.typeface = if (rallyStyle) RALLY_POI_TYPEFACE else MINIMAL_POI_TYPEFACE
        val codeW = if (rallyStyle) poiCodePaint.measureText(poi.category.rallyCode) + codeGap else 0f
        val textW = poiLabelPaint.measureText(displayLabel) + codeW

        val tagLeft = sx + diamondR + 3.dp.toPx()
        val labelStartX = tagLeft + tagPadLeft
        val tagRight = labelStartX + textW + tagPadRight

        // Collision check across marker + attached name label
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
        if (rallyStyle) {
            drawRallyPoi(nc, poi, sx, sy, displayLabel, tagLeft, tagRight, accentColor)
        } else {
            drawMinimalPoi(nc, poi, sx, sy, displayLabel, tagLeft, tagRight, accentColor)
        }

        renderedPoiTargets.add(
            RenderedPoiTarget(
                screenX = sx,
                screenY = sy,
                labelRightX = tagRight + 6f,
                poi = poi
            )
        )
    }

    // Live Overpass nearby POIs (food pit stops, auto parts/service, fuel, supply)
    for (i in 0 until nearbyPois.size) {
        if (drawnPoiCount >= maxPois) break
        val poi = nearbyPois[i]
        val off = project(poi.lat, poi.lng)
        tryDrawSinglePoi(off.x, off.y, poi)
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

// Lazy: Android typefaces can't be built in plain JVM unit tests that load this file.
private val RALLY_POI_TYPEFACE: Typeface by lazy { Typeface.create("sans-serif-condensed", Typeface.BOLD) }
private val MINIMAL_POI_TYPEFACE: Typeface by lazy { Typeface.create("sans-serif-medium", Typeface.NORMAL) }

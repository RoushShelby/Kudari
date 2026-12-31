package com.kudari.app.auto

import android.content.Context
import android.graphics.Canvas
import android.graphics.Rect
import android.util.Log
import androidx.car.app.CarContext
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import com.kudari.app.AppContainer
import com.kudari.app.data.LastLocationStore
import com.kudari.app.data.LocalPlaceIndex
import com.kudari.app.data.MapLibreStyleBuilder
import com.kudari.app.data.garage.GarageMarker
import com.kudari.app.data.garage.MarkerPicture
import com.kudari.app.model.GeoPointData
import com.kudari.app.model.MapPlaces
import com.kudari.app.model.MapPoiItem
import com.kudari.app.model.MapStyle
import com.kudari.app.model.PoiCategory
import com.kudari.app.model.RecordingState
import com.kudari.app.model.RouteOption
import com.kudari.app.ui.components.POI_MIN_GL_ZOOM
import com.kudari.app.ui.components.RallyTextures
import com.kudari.app.ui.components.applyBuildingMode
import com.kudari.app.ui.components.applyGesture
import com.kudari.app.ui.components.hasVulkan
import com.kudari.app.ui.components.keepRallyScenery
import com.kudari.app.ui.components.queryTilePois
import com.kudari.app.ui.components.rallyFinishTarget
import com.kudari.app.ui.components.setRallyFinish
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.maplibre.android.maps.Style
import kotlin.math.log2

/**
 * Draws Kudari on the car's screen: the phone's 3D map ([CarGlMap]) with the phone's signs, places
 * and car on it ([CarMapOverlay]), and the speed, limit and running drive in the corners ([CarHud]).
 * If the 3D map can't start or stops, the simple map ([CarFlatMap]) takes its place.
 *
 * Turn cards, arrival time and buttons are Android Auto's own.
 */
class KudariCarSurfaceRenderer(private val carContext: CarContext) : SurfaceCallback {

    private val renderScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val themeStore = AppContainer.get(carContext).themeStore
    private val mapPrefs = carContext.getSharedPreferences("kudari_map_view", Context.MODE_PRIVATE)
    private val oldGraphics = !hasVulkan(carContext)

    private var surfaceContainer: SurfaceContainer? = null
    private var visibleArea: Rect? = null
    private var stableArea: Rect? = null
    private var latestSnapshot: AutoTelemetrySnapshot = DriveAutoBridge.snapshot.value

    // Start where the car was last seen, not on a default city, until the first GPS fix.
    private val camera = LastLocationStore.get(carContext).let { CarMapCamera(it?.first ?: 37.7749, it?.second ?: -122.4194) }
    private var threeD = true
    private var showPlaces = true
    private var hiddenPlaces = emptySet<PoiCategory>()

    private var glMap: CarGlMap? = null
    private val health = CarMapHealth()
    private val lines = CarMapLines()
    private val overlay = CarMapOverlay()
    private val hud = CarHud()
    private val flatMap = CarFlatMap(renderScope) { requestRender() }
    private var look = readLook()
    private var loadedStyle: String? = null

    /** Before the first style is up, the map's window only sends empty pictures. */
    private var mapHasStyle = false
    private var sceneryJob: Job? = null
    private var finishFor: Any? = null

    private var tilePlaces = emptyList<MapPoiItem>()
    private var places = emptyList<MapPoiItem>()
    private var marker: MarkerPicture? = null

    private val frameClock = CarFrameClock { onFrame(it) }
    private var failedDraws = 0
    private var dirty = true
    private var destroyed = false
    private var lastRenderMs = 0L
    private var idleSinceMs = 0L
    private var lastRenderCostMs = 0L

    init {
        readMapPrefs()
        renderScope.launch {
            themeStore.settings.collect { onDarkModeChanged() }
        }
        renderScope.launch { keepMarker() }
        renderScope.launch { keepPlaces() }
        camera.onFix(latestSnapshot.currentLocation, monotonicMs())
    }

    fun updateSnapshot(snapshot: AutoTelemetrySnapshot) {
        val styleChanged = snapshot.mapStyle != latestSnapshot.mapStyle
        val nearbyChanged = snapshot.nearbyPois !== latestSnapshot.nearbyPois
        latestSnapshot = snapshot
        camera.onFix(snapshot.currentLocation, monotonicMs())
        if (styleChanged) loadStyle()
        if (nearbyChanged) mergePlaces()
        requestRender()
    }

    fun recenterOnGps() {
        camera.recenter()
        requestRender()
    }

    /** The car switched between day and night, or the phone's theme changed. */
    fun onDarkModeChanged() {
        look = readLook()
        loadStyle()
        requestRender()
    }

    fun destroy() {
        destroyed = true
        frameClock.stop()
        renderScope.cancel()
        surfaceContainer = null
        glMap?.close()
        glMap = null
    }

    override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
        if (destroyed) return
        this.surfaceContainer = surfaceContainer
        failedDraws = 0
        startMap(surfaceContainer)
        requestRender()
    }

    override fun onVisibleAreaChanged(visibleArea: Rect) {
        this.visibleArea = Rect(visibleArea)
        requestRender()
    }

    override fun onStableAreaChanged(stableArea: Rect) {
        this.stableArea = Rect(stableArea)
        requestRender()
    }

    override fun onSurfaceDestroyed(surfaceContainer: SurfaceContainer) {
        if (this.surfaceContainer?.surface == surfaceContainer.surface) {
            this.surfaceContainer = null
            glMap?.pause()
        }
    }

    override fun onScroll(distanceX: Float, distanceY: Float) {
        val container = surfaceContainer ?: return
        camera.onTouch(monotonicMs())
        val map = glMap
        if (map != null && health.picture(monotonicMs()) != CarMapHealth.Picture.SIMPLE) {
            val from = Offset(camera.focusX(container.width), camera.focusY(container.height))
            aim(map)
            camera.state.applyGesture(
                bridge = map.bridge,
                from = from,
                to = Offset(from.x - distanceX, from.y - distanceY),
                zoomDelta = 0.0,
                rotateDeg = 0.0,
                viewportW = container.width.toFloat(),
                viewportH = container.height.toFloat()
            )
        } else {
            val (lat, lng) = flatProjection(container).moved(distanceX, distanceY)
            camera.state.snapTo(lat, lng)
        }
        requestRender()
    }

    override fun onScale(focusX: Float, focusY: Float, scaleFactor: Float) {
        if (scaleFactor <= 0.01f) return
        // Zooming keeps the car where it is and the map following it, like a double tap on the phone.
        camera.zoomBy(log2(scaleFactor.toDouble()))
        requestRender()
    }

    /** All redraws go through here, so many changes in one frame become a single draw. */
    fun requestRender() {
        dirty = true
        if (frameClock.running || destroyed) return
        idleSinceMs = 0L
        frameClock.start()
    }

    // --- The 3D map ---

    private fun startMap(container: SurfaceContainer) {
        val width = container.width
        val height = container.height
        if (width <= 0 || height <= 0) return
        val density = densityOf(container)
        glMap?.let { map ->
            if (map.width == width && map.height == height && map.density == density) {
                map.resume()
                map.bridge.map?.triggerRepaint()
                health.onStarted(monotonicMs())
                return
            }
            map.close()
            glMap = null
        }
        loadedStyle = null
        mapHasStyle = false
        lines.onStyle(null)
        camera.state.pixelScale = density.toDouble()
        try {
            glMap = CarGlMap(
                context = carContext,
                width = width,
                height = height,
                density = density,
                onFrame = {
                    if (mapHasStyle) health.onFrame()
                    requestRender()
                },
                onMapReady = {
                    // The map's own callback can come while it is still being made.
                    renderScope.launch(Dispatchers.Main) { loadStyle() }
                }
            ).also { it.resume() }
            health.onStarted(monotonicMs())
        } catch (e: Throwable) {
            Log.w(TAG, "3D car map can't start, using the simple one: ${e.message}")
        }
    }

    private fun loadStyle() {
        val map = glMap ?: return
        if (map.bridge.map == null) return
        val mapStyle = latestSnapshot.mapStyle
        val accent = look.colors.primary
        val surface = look.colors.background
        val key = "${mapStyle.name}_${look.dark}_${accent.toArgb()}_${surface.toArgb()}"
        if (key == loadedStyle) return
        loadedStyle = key
        lines.onStyle(null)
        sceneryJob?.cancel()
        finishFor = null
        val json = MapLibreStyleBuilder.build(mapStyle, look.dark, raisedBuildings(), accent, surface, oldGraphics)
        val builder = Style.Builder().fromJson(json)
        if (mapStyle == MapStyle.RALLY) {
            builder
                .withImage(MapLibreStyleBuilder.IMAGE_RALLY_DIRT, RallyTextures.dirt(look.dark))
                .withImage(MapLibreStyleBuilder.IMAGE_RALLY_GRASS, RallyTextures.grass(look.dark))
        }
        map.setStyle(builder) { style ->
            if (key != loadedStyle || map !== glMap) return@setStyle
            mapHasStyle = true
            applyBuildingMode(style, raisedBuildings())
            lines.onStyle(style)
            if (mapStyle == MapStyle.RALLY) {
                sceneryJob = renderScope.launch { keepRallyScenery(map.bridge, camera.state) { places } }
            }
            requestRender()
        }
    }

    private fun raisedBuildings() = threeD && latestSnapshot.mapStyle.buildings3d && !oldGraphics

    /** Hands the camera to the map. True when it moved. */
    private fun aim(map: CarGlMap): Boolean {
        val bridge = map.bridge
        bridge.tiltDeg = camera.tiltDeg.toDouble()
        bridge.focusLeftPx = camera.focus[0].toDouble()
        bridge.focusTopPx = camera.focus[1].toDouble()
        bridge.focusRightPx = camera.focus[2].toDouble()
        bridge.focusBottomPx = camera.focus[3].toDouble()
        return bridge.sync(camera.state)
    }

    private fun updateFinish(map: CarGlMap) {
        if (latestSnapshot.mapStyle != MapStyle.RALLY) return
        val destination = latestSnapshot.selectedDestination
        val route: RouteOption? = latestSnapshot.activeRoute
        val wanted = destination?.let { it to route?.points }
        if (finishFor == (wanted ?: NO_FINISH)) return
        val target = destination?.let { rallyFinishTarget(route?.points.orEmpty(), it, camera.state.bearingDeg) }
        if (setRallyFinish(map.bridge, target)) finishFor = wanted ?: NO_FINISH
    }

    // --- What is drawn on it ---

    private fun readLook(): CarLook {
        val settings = themeStore.settings.value
        val carIsDark = runCatching { carContext.isDarkMode }.getOrDefault(true)
        return CarLook(carContext, settings, CarLook.isDark(settings, carIsDark))
    }

    /** The phone's 3D and places switches. They can change during a drive. */
    private fun readMapPrefs(): Boolean {
        val is3d = mapPrefs.getBoolean("three_d", true)
        val show = mapPrefs.getBoolean("show_poi", true)
        val hiddenNames = mapPrefs.getStringSet("hidden_poi", null).orEmpty()
        val hidden = PoiCategory.entries.filterTo(HashSet()) { it.name in hiddenNames }
        if (is3d == threeD && show == showPlaces && hidden == hiddenPlaces) return false
        threeD = is3d
        showPlaces = show
        hiddenPlaces = hidden
        return true
    }

    private suspend fun keepMarker() {
        GarageMarker.ensureLoaded(carContext)
        var ready: MarkerPicture? = null
        while (renderScope.isActive) {
            val picked = GarageMarker.state.value
            if (picked !== ready) {
                ready = picked
                marker = picked?.let { withContext(Dispatchers.Default) { runCatching { CarMarker.grounded(it) }.getOrDefault(it) } }
                requestRender()
            }
            delay(MARKER_CHECK_MS)
        }
    }

    /** Reads the places the map shows, as on the phone: when it moved, and again while tiles load. */
    private suspend fun keepPlaces() {
        var lastKey = ""
        var lastReadMs = 0L
        var readsHere = 0
        while (renderScope.isActive) {
            delay(PLACES_CHECK_MS)
            if (surfaceContainer == null) continue
            if (readMapPrefs()) {
                glMap?.bridge?.map?.style?.takeIf { it.isFullyLoaded }?.let { applyBuildingMode(it, raisedBuildings()) }
                mergePlaces()
                requestRender()
            }
            val bridge = glMap?.bridge ?: continue
            if (!showPlaces) continue
            val now = monotonicMs()
            val cam = camera.state
            val key = "${(cam.centerLat * 2000).toLong()}_${(cam.centerLng * 2000).toLong()}_${(cam.zoomLevel * 4).toInt()}"
            if (key == lastKey && (now - lastReadMs < 4000L || readsHere >= 3)) continue
            readsHere = if (key == lastKey) readsHere + 1 else 0
            lastKey = key
            lastReadMs = now
            tilePlaces = if (cam.zoomLevel - 1.0 < POI_MIN_GL_ZOOM) emptyList() else queryTilePois(bridge)
            LocalPlaceIndex.remember(tilePlaces)
            mergePlaces()
            requestRender()
        }
    }

    private fun mergePlaces() {
        places = if (showPlaces) {
            MapPlaces.merge(latestSnapshot.nearbyPois, tilePlaces, hiddenPlaces, camera.state.centerLat, camera.state.centerLng)
        } else {
            emptyList()
        }
    }

    // --- Frames ---

    /** Moves the car and the camera and redraws at up to ~30 fps. Stops after a short while of nothing moving. */
    private fun onFrame(frameTimeNanos: Long) {
        if (destroyed) return
        val nowMs = frameTimeNanos / 1_000_000L
        val container = surfaceContainer
        if (container != null) {
            val area = visibleArea?.takeIf { !it.isEmpty } ?: Rect(0, 0, container.width, container.height)
            camera.onAreaChanged(container.width, container.height, area.left, area.top, area.right, area.bottom)
        }
        val snap = latestSnapshot
        val driving = snap.recordingState != RecordingState.IDLE || snap.isTestDrive
        if (camera.step(nowMs, driving, threeD)) dirty = true

        if (container != null) {
            glMap?.let { map ->
                if (map.bridge.isReady && aim(map)) health.onAsked(nowMs)
            }
            // Watch a map that owes a picture, so the simple one steps in on time.
            if (health.isWaiting(nowMs)) dirty = true
        }

        if (dirty && container != null) {
            // Leave the main thread at least as much idle time as a draw costs, so the car's own
            // calls are never starved on slower head units.
            if (nowMs - lastRenderMs >= maxOf(TARGET_FRAME_INTERVAL_MS, lastRenderCostMs * 2)) {
                dirty = false
                lastRenderMs = nowMs
                val start = System.nanoTime()
                if (renderFrame(container, nowMs)) {
                    failedDraws = 0
                } else if (++failedDraws < MAX_DRAW_RETRIES) {
                    // The car can refuse a frame while it swaps its screen: try again, or the map
                    // stays empty until something else moves.
                    dirty = true
                }
                lastRenderCostMs = (System.nanoTime() - start) / 1_000_000L
            }
            idleSinceMs = 0L
        } else {
            if (idleSinceMs == 0L) idleSinceMs = nowMs
            if (nowMs - idleSinceMs > IDLE_STOP_MS) frameClock.stop()
        }
    }

    /** Draws and posts one frame. False when the car's surface didn't take it. */
    private fun renderFrame(container: SurfaceContainer, nowMs: Long): Boolean {
        val surface = container.surface ?: return false
        if (!surface.isValid || container.width <= 0 || container.height <= 0) return false

        // Software canvas only: the Android Auto host's surface does not reliably accept GPU
        // (lockHardwareCanvas) frames, which left the car screen blank.
        val canvas: Canvas = try {
            surface.lockCanvas(null)
        } catch (e: Throwable) {
            Log.w(TAG, "Unable to lock Android Auto surface: ${e.message}")
            return false
        }
        var posted = false
        try {
            drawScene(canvas, container, nowMs)
        } catch (e: Throwable) {
            Log.w(TAG, "Android Auto frame draw skipped: ${e.message}")
        } finally {
            try {
                surface.unlockCanvasAndPost(canvas)
                posted = true
            } catch (e: Throwable) {
                Log.w(TAG, "Unable to post Android Auto frame: ${e.message}")
            }
        }
        return posted
    }

    private fun drawScene(canvas: Canvas, container: SurfaceContainer, nowMs: Long) {
        val width = container.width
        val height = container.height
        val density = densityOf(container)
        val car: GeoPointData? = camera.motion.currentPoint()
        // The speed on screen glides with the car instead of jumping once a second.
        val snap = if (car == null) latestSnapshot else latestSnapshot.copy(currentSpeedMph = camera.motion.speedMph)

        val map = glMap
        val picture = if (map == null) CarMapHealth.Picture.SIMPLE else health.picture(nowMs)
        val projection: CarProjection
        if (map != null && picture != CarMapHealth.Picture.SIMPLE) {
            lines.update(snap, car)
            updateFinish(map)
            if (picture != CarMapHealth.Picture.MAP || !map.draw(canvas)) {
                val ground = snap.mapStyle.resolveVectorTheme(look.dark)?.ground ?: snap.mapStyle.fallbackBgColor
                canvas.drawColor(ground.toArgb())
            }
            projection = GlCarProjection(map.bridge, camera.state.zoomLevel, camera.state.bearingDeg, width, height)
        } else {
            val flat = flatProjection(container)
            flatMap.draw(canvas, width, height, density, flat, look.dark, snap, car)
            projection = flat
        }

        val safe = stableArea?.takeIf { !it.isEmpty } ?: visibleArea?.takeIf { !it.isEmpty } ?: Rect(0, 0, width, height)
        hud.layout(safe, density, look, snap)
        // Signs wait for the map they stand on.
        if (picture != CarMapHealth.Picture.WAITING) {
            val moving = (car?.speedMph ?: 0.0) > PULSE_MIN_MPH
            val pulse = if (moving) 0.35f + 0.65f * ((nowMs % 1500L) / 1500f) else 0.35f
            overlay.draw(canvas, width, height, density, projection, look, snap, car, marker, places, hud.taken.toList(), pulse)
        }
        hud.draw(canvas, safe, density, look, snap)
    }

    private fun flatProjection(container: SurfaceContainer) = FlatCarProjection(
        centerLat = camera.state.centerLat,
        centerLng = camera.state.centerLng,
        zoom = camera.state.zoomLevel,
        density = densityOf(container),
        centerX = camera.focusX(container.width),
        centerY = camera.focusY(container.height)
    )

    private fun densityOf(container: SurfaceContainer) = (container.dpi / 160f).coerceIn(1f, 3f)

    private fun monotonicMs(): Long = System.nanoTime() / 1_000_000L

    private companion object {
        const val TAG = "KudariAutoSurface"
        const val TARGET_FRAME_INTERVAL_MS = 30L // ~30 fps cap for the head unit
        const val IDLE_STOP_MS = 2_000L
        const val MAX_DRAW_RETRIES = 60
        const val MARKER_CHECK_MS = 1_000L
        const val PLACES_CHECK_MS = 800L
        const val PULSE_MIN_MPH = 2.0
        val NO_FINISH = Any()
    }
}

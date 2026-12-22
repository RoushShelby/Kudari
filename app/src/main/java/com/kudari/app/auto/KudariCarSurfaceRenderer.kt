package com.kudari.app.auto

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.util.Log
import android.view.Choreographer
import android.view.Surface
import androidx.car.app.CarContext
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.compose.ui.graphics.toArgb
import com.kudari.app.data.GpsTelemetryManager
import com.kudari.app.data.LiveMotionSmoother
import com.kudari.app.data.MapTileCache
import com.kudari.app.data.VectorMapTileEngine
import com.kudari.app.model.CongestionLevel
import com.kudari.app.model.RecordingState
import com.kudari.app.model.UnitFormatter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Collections
import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.tan

private const val AUTO_TILE_SIZE_PX = 256.0
private const val AUTO_MIN_ZOOM = 5.0
private const val AUTO_MAX_ZOOM = 18.0

/**
 * Hardware-accelerated Android Auto Surface renderer.
 * Draws Kudari's live keyless vector map, active route, tracked GPS path, rally waypoints,
 * and the always-visible Android Auto HUD overlays:
 *  - Bottom-Left Corner: Trip time & miles to destination (or live trip time & trip miles)
 *  - Bottom-Right Corner: Always-visible high-contrast Speed Limit sign + live speed badge
 *  (Top-Left Start/Stop button is provided natively via NavigationTemplate's ActionStrip)
 */
class KudariCarSurfaceRenderer(
    private val carContext: CarContext,
    private val tileCache: MapTileCache = MapTileCache()
) : SurfaceCallback {

    private val renderScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val pendingTileKeys = Collections.synchronizedSet(HashSet<String>())

    @Volatile
    private var surfaceContainer: SurfaceContainer? = null
    private var visibleArea: Rect? = null
    private var stableArea: Rect? = null

    // Start where the car was last seen, not on a default city, until the first GPS fix.
    private val startLocation = com.kudari.app.data.LastLocationStore.get(carContext)
    private var cameraLat: Double = startLocation?.first ?: 37.7749
    private var cameraLng: Double = startLocation?.second ?: -122.4194
    private var zoomLevel: Double = 15.5
    private var followGps: Boolean = true
    private var hasSnappedToGps: Boolean = false
    private var latestSnapshot: AutoTelemetrySnapshot = DriveAutoBridge.snapshot.value

    // Smooth per-frame motion between ~1 Hz GPS fixes (shared logic with the phone map)
    private val motionSmoother = LiveMotionSmoother()
    private val choreographer: Choreographer = Choreographer.getInstance()
    private val frameCallback = Choreographer.FrameCallback { onFrame(it) }
    private var frameLoopRunning = false
    private var dirty = true
    private var destroyed = false
    private var lastRenderMs = 0L
    private var idleSinceMs = 0L
    private var lastRenderCostMs = 0L

    // Reusable zero-allocation paints & geometry
    private val tileBitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val dstRectF = RectF()
    private val cardRectF = RectF()
    private val signRectF = RectF()
    private val routePath = Path()
    private val trackPath = Path()
    private val conePath = Path()
    private val diamondPath = Path()

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val monoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }

    fun updateSnapshot(snapshot: AutoTelemetrySnapshot) {
        latestSnapshot = snapshot
        val loc = snapshot.currentLocation
        if (loc == null) {
            motionSmoother.reset()
        } else {
            motionSmoother.onFix(loc, monotonicMs())
            if (!hasSnappedToGps) {
                cameraLat = motionSmoother.lat.coerceIn(-85.0, 85.0)
                cameraLng = wrapLng(motionSmoother.lng)
                hasSnappedToGps = true
            }
        }
        requestRender()
    }

    fun recenterOnGps() {
        followGps = true
        if (motionSmoother.hasPosition) {
            cameraLat = motionSmoother.lat.coerceIn(-85.0, 85.0)
            cameraLng = wrapLng(motionSmoother.lng)
            hasSnappedToGps = true
        }
        requestRender()
    }

    fun onDarkModeChanged() {
        requestRender()
    }

    fun destroy() {
        destroyed = true
        stopFrameLoop()
        renderScope.cancel()
        surfaceContainer = null
    }

    override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
        this.surfaceContainer = surfaceContainer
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

    /**
     * Marks the scene dirty and makes sure the vsync-driven frame loop is running. All redraws go through
     * here, so many updates in one frame (snapshot + tile + gesture) collapse into a single draw.
     */
    fun requestRender() {
        dirty = true
        startFrameLoop()
    }

    private fun startFrameLoop() {
        if (frameLoopRunning || destroyed) return
        frameLoopRunning = true
        idleSinceMs = 0L
        choreographer.postFrameCallback(frameCallback)
    }

    private fun stopFrameLoop() {
        if (!frameLoopRunning) return
        frameLoopRunning = false
        choreographer.removeFrameCallback(frameCallback)
    }

    /**
     * Per-vsync tick: advance the GPS motion smoother, glide the follow camera with it, and redraw at up
     * to [TARGET_FRAME_INTERVAL_MS] while anything is moving. Stops itself after a short idle period.
     */
    private fun onFrame(frameTimeNanos: Long) {
        if (!frameLoopRunning || destroyed) return
        val nowMs = frameTimeNanos / 1_000_000L
        val moved = motionSmoother.step(nowMs)
        if (motionSmoother.hasPosition && followGps) {
            val newLat = motionSmoother.lat.coerceIn(-85.0, 85.0)
            val newLng = wrapLng(motionSmoother.lng)
            if (newLat != cameraLat || newLng != cameraLng) {
                cameraLat = newLat
                cameraLng = newLng
                hasSnappedToGps = true
            }
        }
        if (moved) dirty = true

        if (dirty && surfaceContainer != null) {
            // Leave the main thread at least as much idle time as a draw costs, so the car host's
            // template/binder callbacks are never starved on slower head units.
            val minInterval = maxOf(TARGET_FRAME_INTERVAL_MS, lastRenderCostMs * 2)
            if (nowMs - lastRenderMs >= minInterval) {
                dirty = false
                lastRenderMs = nowMs
                val start = System.nanoTime()
                renderFrame()
                lastRenderCostMs = (System.nanoTime() - start) / 1_000_000L
            }
            idleSinceMs = 0L
        } else {
            if (idleSinceMs == 0L) idleSinceMs = nowMs
            if (nowMs - idleSinceMs > IDLE_STOP_MS) {
                frameLoopRunning = false
                return
            }
        }
        choreographer.postFrameCallback(frameCallback)
    }

    private fun monotonicMs(): Long = System.nanoTime() / 1_000_000L

    override fun onSurfaceDestroyed(surfaceContainer: SurfaceContainer) {
        if (this.surfaceContainer?.surface == surfaceContainer.surface) {
            this.surfaceContainer = null
        }
    }

    override fun onScroll(distanceX: Float, distanceY: Float) {
        followGps = false
        val worldSize = AUTO_TILE_SIZE_PX * 2.0.pow(zoomLevel)
        val cx = lngToWorldX(cameraLng, worldSize) + distanceX
        val cy = latToWorldY(cameraLat, worldSize) + distanceY
        cameraLng = wrapLng(worldXToLng(cx, worldSize))
        cameraLat = worldYToLat(cy, worldSize).coerceIn(-85.0, 85.0)
        requestRender()
    }

    override fun onScale(focusX: Float, focusY: Float, scaleFactor: Float) {
        if (scaleFactor <= 0.01f) return
        val delta = ln(scaleFactor.toDouble()) / ln(2.0)
        zoomLevel = (zoomLevel + delta).coerceIn(AUTO_MIN_ZOOM, AUTO_MAX_ZOOM)
        requestRender()
    }

    private fun renderFrame() {
        val container = surfaceContainer ?: return
        val surface: Surface = container.surface ?: return
        if (!surface.isValid || container.width <= 0 || container.height <= 0) return

        // Software canvas only: the Android Auto host's surface does not reliably accept GPU
        // (lockHardwareCanvas) frames, which left the car screen blank.
        val canvas: Canvas = try {
            surface.lockCanvas(null)
        } catch (e: Throwable) {
            Log.w(TAG, "Unable to lock Android Auto surface: ${e.message}")
            return
        }

        try {
            drawCarScene(canvas, container.width.toFloat(), container.height.toFloat(), container.dpi)
        } catch (e: Throwable) {
            Log.w(TAG, "Android Auto frame draw skipped: ${e.message}")
        } finally {
            try {
                surface.unlockCanvasAndPost(canvas)
            } catch (e: Throwable) {
                Log.w(TAG, "Unable to post Android Auto frame: ${e.message}")
            }
        }
    }

    private fun drawCarScene(canvas: Canvas, width: Float, height: Float, dpi: Int) {
        val density = (dpi / 160f).coerceIn(1f, 3f)
        val isDark = runCatching { carContext.isDarkMode }.getOrDefault(true)
        val rawSnap = latestSnapshot
        // Draw the puck, heading and speed readout from the smoothed per-frame state.
        val snap = motionSmoother.currentPoint()?.let { smooth ->
            rawSnap.copy(currentLocation = smooth, currentSpeedMph = motionSmoother.speedMph)
        } ?: rawSnap
        val mapStyle = snap.mapStyle
        val vectorTheme = mapStyle.resolveVectorTheme(isDark)
            ?: com.kudari.app.model.MapStyle.MODERN.resolveVectorTheme(isDark)!!

        // Safe viewport rect respecting Android Auto's top action bar and system bars
        val safeRect = stableArea?.takeIf { !it.isEmpty }
            ?: visibleArea?.takeIf { !it.isEmpty }
            ?: Rect(0, 0, width.toInt(), height.toInt())

        val mapCenterX = (safeRect.left + safeRect.right) * 0.5f
        val mapCenterY = (safeRect.top + safeRect.bottom) * 0.5f

        // 1. Background fill
        canvas.drawColor(vectorTheme.ground.toArgb())

        // 2. Vector Map Tile Layer (same keyless OpenFreeMap engine as phone!)
        val zInt = floor(zoomLevel).toInt().coerceIn(2, VectorMapTileEngine.MAX_VECTOR_ZOOM)
        val scale = 2.0.pow(zoomLevel - zInt)
        val tileDrawPx = AUTO_TILE_SIZE_PX * scale
        val worldSizeAtZ = AUTO_TILE_SIZE_PX * 2.0.pow(zInt)
        val worldSize = worldSizeAtZ * scale
        val centerWorldX = lngToWorldX(cameraLng, worldSizeAtZ) * scale
        val centerWorldY = latToWorldY(cameraLat, worldSizeAtZ) * scale
        val topLeftWorldX = centerWorldX - mapCenterX
        val topLeftWorldY = centerWorldY - mapCenterY

        val maxTileIndex = (1 shl zInt)
        val minTileX = floor(topLeftWorldX / tileDrawPx).toInt()
        val maxTileX = floor((topLeftWorldX + width) / tileDrawPx).toInt()
        val minTileY = floor(topLeftWorldY / tileDrawPx).toInt().coerceAtLeast(0)
        val maxTileY = floor((topLeftWorldY + height) / tileDrawPx).toInt().coerceAtMost(maxTileIndex - 1)

        val engine = tileCache.vectorTileEngine
        val styleKey = "${mapStyle.name}_${if (isDark) "dark" else "light"}"

        for (tx in minTileX..maxTileX) {
            val wrappedX = ((tx % maxTileIndex) + maxTileIndex) % maxTileIndex
            val originX = (tx * tileDrawPx - topLeftWorldX).toFloat()
            for (ty in minTileY..maxTileY) {
                val originY = (ty * tileDrawPx - topLeftWorldY).toFloat()
                val tilePxF = tileDrawPx.toFloat()
                dstRectF.set(originX, originY, originX + tilePxF + 0.75f, originY + tilePxF + 0.75f)

                val bmp = engine.getRenderedBitmap(styleKey, zInt, wrappedX, ty)
                if (bmp != null) {
                    canvas.drawBitmap(bmp, null, dstRectF, tileBitmapPaint)
                } else {
                    val fallback = engine.findFallbackBitmap(styleKey, zInt, wrappedX, ty)
                    if (fallback != null) {
                        canvas.drawBitmap(fallback.bitmap, fallback.srcRect, dstRectF, tileBitmapPaint)
                    }
                    val reqKey = "aa_${styleKey}_${zInt}_${wrappedX}_${ty}"
                    if (!engine.isRenderPending(styleKey, zInt, wrappedX, ty) && pendingTileKeys.add(reqKey)) {
                        renderScope.launch {
                            try {
                                val ready = engine.fetchAndRenderTile(styleKey, vectorTheme, zInt, wrappedX, ty)
                                if (ready) requestRender()
                            } finally {
                                pendingTileKeys.remove(reqKey)
                            }
                        }
                    }
                }
            }
        }

        fun toScreenX(lng: Double): Float = (lngToWorldX(lng, worldSize) - topLeftWorldX).toFloat()
        fun toScreenY(lat: Double): Float = (latToWorldY(lat, worldSize) - topLeftWorldY).toFloat()

        // 3. Rally Waypoint Diamonds (compact & clean on car screen)
        if (zoomLevel >= 13.8 && snap.nearbyPois.isNotEmpty()) {
            val r = 7.5f * density
            var drawn = 0
            for (poi in snap.nearbyPois) {
                if (drawn >= 12) break
                val sx = toScreenX(poi.lng)
                val sy = toScreenY(poi.lat)
                if (sx < safeRect.left + 20f || sx > safeRect.right - 20f ||
                    sy < safeRect.top + 20f || sy > safeRect.bottom - 90f * density
                ) continue
                diamondPath.rewind()
                diamondPath.moveTo(sx, sy - r)
                diamondPath.lineTo(sx + r, sy)
                diamondPath.lineTo(sx, sy + r)
                diamondPath.lineTo(sx - r, sy)
                diamondPath.close()

                fillPaint.color = (if (isDark) poi.category.pinColorDark else poi.category.pinColorLight).toArgb()
                canvas.drawPath(diamondPath, fillPaint)
                strokePaint.color = if (isDark) vectorTheme.ground.toArgb() else Color.WHITE
                strokePaint.strokeWidth = 1.5f * density
                canvas.drawPath(diamondPath, strokePaint)
                drawn++
            }
        }

        // 4. Active Traffic Route Polyline
        val activeRoute = snap.activeRoute
        if (activeRoute != null && activeRoute.points.size >= 2) {
            routePath.rewind()
            activeRoute.points.forEachIndexed { idx, pt ->
                val sx = toScreenX(pt.lng)
                val sy = toScreenY(pt.lat)
                if (idx == 0) routePath.moveTo(sx, sy) else routePath.lineTo(sx, sy)
            }
            strokePaint.color = Color.WHITE
            strokePaint.strokeWidth = 11f * density
            canvas.drawPath(routePath, strokePaint)

            strokePaint.color = when (activeRoute.congestionLevel) {
                CongestionLevel.CLEAR -> 0xFF10B981.toInt()
                CongestionLevel.MODERATE -> 0xFFF59E0B.toInt()
                CongestionLevel.HEAVY -> 0xFFEF4444.toInt()
            }
            strokePaint.strokeWidth = 6.5f * density
            canvas.drawPath(routePath, strokePaint)
        }

        // 5. Tracked GPS Route Trail (supports smooth continuous Speed Heatmap gradient!)
        if (snap.trackedPath.size >= 2) {
            trackPath.rewind()
            snap.trackedPath.forEachIndexed { idx, pt ->
                val sx = toScreenX(pt.lng)
                val sy = toScreenY(pt.lat)
                if (idx == 0) trackPath.moveTo(sx, sy) else trackPath.lineTo(sx, sy)
            }
            // Keep the trail attached to the gliding puck between GPS fixes.
            val puck = snap.currentLocation
            val lastPt = snap.trackedPath.last()
            if (puck != null &&
                GpsTelemetryManager.haversineMeters(lastPt.lat, lastPt.lng, puck.lat, puck.lng) in 0.5..80.0
            ) {
                trackPath.lineTo(toScreenX(puck.lng), toScreenY(puck.lat))
            }
            strokePaint.shader = null
            strokePaint.color = Color.WHITE
            strokePaint.strokeWidth = 8.5f * density
            canvas.drawPath(trackPath, strokePaint)

            if (snap.lineStyle == com.kudari.app.model.RouteLineStyle.SPEED_HEATMAP) {
                val limitMph = snap.activeSpeedLimitMph.toDouble().coerceAtLeast(15.0)
                strokePaint.strokeWidth = 5.8f * density
                for (i in 0 until snap.trackedPath.lastIndex) {
                    val p1 = snap.trackedPath[i]
                    val p2 = snap.trackedPath[i + 1]
                    val x1 = toScreenX(p1.lng)
                    val y1 = toScreenY(p1.lat)
                    val x2 = toScreenX(p2.lng)
                    val y2 = toScreenY(p2.lat)
                    // Skip off-screen segments: avoids allocating hundreds of gradients per frame.
                    if ((x1 < 0f && x2 < 0f) || (x1 > width && x2 > width) ||
                        (y1 < 0f && y2 < 0f) || (y1 > height && y2 > height)
                    ) continue
                    val c1 = com.kudari.app.ui.components.speedHeatmapColor(p1.speedMph, limitMph).toArgb()
                    val c2 = com.kudari.app.ui.components.speedHeatmapColor(p2.speedMph, limitMph).toArgb()
                    if ((x2 - x1) * (x2 - x1) + (y2 - y1) * (y2 - y1) > 0.5f) {
                        strokePaint.shader = android.graphics.LinearGradient(
                            x1, y1, x2, y2, c1, c2, android.graphics.Shader.TileMode.CLAMP
                        )
                    } else {
                        strokePaint.shader = null
                        strokePaint.color = c2
                    }
                    canvas.drawLine(x1, y1, x2, y2, strokePaint)
                }
                strokePaint.shader = null
            } else {
                strokePaint.color = snap.lineColor.color.toArgb()
                strokePaint.strokeWidth = 5.5f * density
                canvas.drawPath(trackPath, strokePaint)
            }
        }

        // 6. Destination Pin
        snap.selectedDestination?.let { dest ->
            val dx = toScreenX(dest.lng)
            val dy = toScreenY(dest.lat)
            fillPaint.color = 0x38EF4444
            canvas.drawCircle(dx, dy, 18f * density, fillPaint)
            fillPaint.color = Color.WHITE
            canvas.drawCircle(dx, dy, 9.5f * density, fillPaint)
            fillPaint.color = 0xFFEF4444.toInt()
            canvas.drawCircle(dx, dy, 6.5f * density, fillPaint)
        }

        // 7. Live GPS Heading Puck
        snap.currentLocation?.let { loc ->
            val gx = toScreenX(loc.lng)
            val gy = toScreenY(loc.lat)

            val bearingRad = Math.toRadians((loc.bearing - 90f).toDouble())
            val coneLen = 30f * density
            val coneSpread = 0.42
            conePath.rewind()
            conePath.moveTo(gx, gy)
            conePath.lineTo(
                gx + (cos(bearingRad - coneSpread) * coneLen).toFloat(),
                gy + (sin(bearingRad - coneSpread) * coneLen).toFloat()
            )
            conePath.lineTo(
                gx + (cos(bearingRad + coneSpread) * coneLen).toFloat(),
                gy + (sin(bearingRad + coneSpread) * coneLen).toFloat()
            )
            conePath.close()
            fillPaint.color = 0x4838BDF8
            canvas.drawPath(conePath, fillPaint)

            fillPaint.color = Color.WHITE
            canvas.drawCircle(gx, gy, 10.5f * density, fillPaint)
            fillPaint.color = 0xFF0EA5E9.toInt()
            canvas.drawCircle(gx, gy, 7f * density, fillPaint)
        }

        // 7b. Rally pace note for the next corner (top centre, clear of the action strip)
        snap.paceNote?.let { drawPaceNoteCard(canvas, safeRect, density, snap, it) }

        // 8. ALWAYS-VISIBLE BOTTOM-LEFT HUD: Trip Time & Miles to Destination / Trip
        drawBottomLeftTripCard(canvas, safeRect, density, isDark, snap)

        // 9. ALWAYS-VISIBLE BOTTOM-RIGHT HUD: Speed Limit Road Sign + Live Speed
        drawBottomRightSpeedLimitHud(canvas, safeRect, density, isDark, snap)

        // 10. OpenStreetMap ODbL Attribution (subtle centered caption along bottom safe edge)
        if (safeRect.width() > 480f * density) {
            val attrText = "© OpenStreetMap contributors"
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.textSize = 9.5f * density
            val tw = textPaint.measureText(attrText)
            val cx = (safeRect.left + safeRect.right) * 0.5f
            val bottom = safeRect.bottom - 10f * density
            val padH = 7f * density
            val pillH = 16f * density
            cardRectF.set(cx - tw * 0.5f - padH, bottom - pillH, cx + tw * 0.5f + padH, bottom)
            bgPaint.color = if (isDark) 0xB811151E.toInt() else 0xCCF4F4F5.toInt()
            canvas.drawRoundRect(cardRectF, 6f * density, 6f * density, bgPaint)
            textPaint.color = if (isDark) 0xFFCBD5E1.toInt() else 0xFF3F3F46.toInt()
            canvas.drawText(attrText, cx, bottom - 4.5f * density, textPaint)
        }
    }

    private val paceArrowPath = Path()

    private fun drawPaceNoteCard(
        canvas: Canvas,
        safeRect: Rect,
        density: Float,
        snap: AutoTelemetrySnapshot,
        guidance: com.kudari.app.navigation.PaceNoteGuidance
    ) {
        val note = guidance.note
        val accent = note.grade.colorArgb.toInt()
        val signSize = 64f * density
        val pad = 10f * density
        val distText = if (snap.rerouting || guidance.offRoute) {
            "Rerouting…"
        } else {
            com.kudari.app.navigation.PaceNoteGrader.formatDistance(guidance.distanceToTurnMeters, snap.useMetricUnits)
        }
        val callText = buildString {
            append(note.instruction.uppercase(Locale.US))
            guidance.intoNote?.let { append(", THEN ").append(it.shortInstruction.uppercase(Locale.US)) }
        }
        val roadText = com.kudari.app.ui.components.roadLine(guidance).let { if (it.length > 28) it.take(27) + "…" else it }

        textPaint.textAlign = Paint.Align.LEFT
        textPaint.textSkewX = -0.18f
        textPaint.textSize = 26f * density
        val distW = textPaint.measureText(distText)
        textPaint.textSize = 13f * density
        val callW = textPaint.measureText(callText)
        textPaint.textSkewX = 0f
        textPaint.textSize = 13f * density
        val roadW = textPaint.measureText(roadText)
        val textW = maxOf(distW, callW, roadW)

        val cardW = pad + signSize + pad + textW + pad * 1.6f
        val cardH = signSize + pad * 1.4f
        val cx = (safeRect.left + safeRect.right) * 0.5f
        val top = safeRect.top + 10f * density
        cardRectF.set(cx - cardW * 0.5f, top, cx + cardW * 0.5f, top + cardH)
        bgPaint.color = 0xF20B0F17.toInt()
        canvas.drawRoundRect(cardRectF, 14f * density, 14f * density, bgPaint)
        strokePaint.color = (accent and 0x00FFFFFF) or (0x8C shl 24)
        strokePaint.strokeWidth = 1.5f * density
        canvas.drawRoundRect(cardRectF, 14f * density, 14f * density, strokePaint)

        // Sign: tilted rounded square with the corner arrow
        val sx = cardRectF.left + pad
        val sy = cardRectF.top + pad * 0.7f
        val inset = signSize * 0.1f
        val box = signSize - inset * 2
        canvas.save()
        canvas.rotate(-5f, sx + signSize * 0.5f, sy + signSize * 0.5f)
        signRectF.set(sx + inset, sy + inset, sx + inset + box, sy + inset + box)
        fillPaint.color = 0xEB2A1618.toInt()
        canvas.drawRoundRect(signRectF, box * 0.2f, box * 0.2f, fillPaint)
        strokePaint.color = accent
        strokePaint.strokeWidth = signSize * 0.065f
        canvas.drawRoundRect(signRectF, box * 0.2f, box * 0.2f, strokePaint)
        val shape = com.kudari.app.navigation.PaceSignGeometry.shapeFor(note)
        fun px(x: Float) = sx + inset + x * box
        fun py(y: Float) = sy + inset + y * box
        shape.roundaboutCircle?.let { (rx, ry, rr) ->
            canvas.drawCircle(px(rx), py(ry), rr * box, strokePaint)
        }
        if (shape.otherBranch.isNotEmpty()) {
            paceArrowPath.rewind()
            shape.otherBranch.forEachIndexed { i, (x, y) ->
                if (i == 0) paceArrowPath.moveTo(px(x), py(y)) else paceArrowPath.lineTo(px(x), py(y))
            }
            strokePaint.color = com.kudari.app.navigation.PaceSignGeometry.OTHER_BRANCH_ARGB.toInt()
            canvas.drawPath(paceArrowPath, strokePaint)
            strokePaint.color = accent
        }
        paceArrowPath.rewind()
        var penUp = true
        for ((x, y) in shape.arrow) {
            if (x.isNaN()) { penUp = true; continue }
            if (penUp) paceArrowPath.moveTo(px(x), py(y)) else paceArrowPath.lineTo(px(x), py(y))
            penUp = false
        }
        val tip = shape.headTip
        val hl = shape.headLeft
        val hr = shape.headRight
        if (tip != null && hl != null && hr != null) {
            paceArrowPath.moveTo(px(hl.first), py(hl.second))
            paceArrowPath.lineTo(px(tip.first), py(tip.second))
            paceArrowPath.lineTo(px(hr.first), py(hr.second))
        }
        canvas.drawPath(paceArrowPath, strokePaint)
        canvas.restore()

        // Grade call in the sign's corner (6, Sq, Hp, Start, Fin)
        val label = when (note.grade) {
            com.kudari.app.navigation.PaceNoteGrade.START -> "START"
            com.kudari.app.navigation.PaceNoteGrade.FINISH -> "FIN"
            com.kudari.app.navigation.PaceNoteGrade.STRAIGHT,
            com.kudari.app.navigation.PaceNoteGrade.KEEP -> ""
            com.kudari.app.navigation.PaceNoteGrade.EXIT -> ""
            com.kudari.app.navigation.PaceNoteGrade.ROUNDABOUT -> note.roundaboutExit?.let { "R$it" } ?: "Rb"
            else -> note.grade.label
        }
        if (label.isNotEmpty()) {
            textPaint.textSkewX = -0.2f
            textPaint.textSize = if (label.length > 2) 13f * density else 24f * density
            textPaint.setShadowLayer(3f * density, 1.5f * density, 1.5f * density, Color.BLACK)
            textPaint.color = Color.WHITE
            canvas.drawText(label, sx, sy + signSize - 2f * density, textPaint)
            textPaint.clearShadowLayer()
        }

        // Distance, call and road name
        val tx = sx + signSize + pad
        textPaint.textSkewX = -0.18f
        textPaint.textSize = 26f * density
        textPaint.color = if (snap.rerouting || guidance.offRoute) 0xFFFFC21A.toInt() else Color.WHITE
        canvas.drawText(distText, tx, cardRectF.top + pad + 22f * density, textPaint)
        textPaint.textSize = 13f * density
        textPaint.color = accent
        canvas.drawText(callText, tx, cardRectF.top + pad + 40f * density, textPaint)
        textPaint.textSkewX = 0f
        textPaint.color = 0xFFD4D4D8.toInt()
        canvas.drawText(roadText, tx, cardRectF.top + pad + 57f * density, textPaint)
    }

    private fun drawBottomLeftTripCard(
        canvas: Canvas,
        safeRect: Rect,
        density: Float,
        isDark: Boolean,
        snap: AutoTelemetrySnapshot
    ) {
        val margin = 16f * density
        val padH = 14f * density
        val padV = 10f * density
        val corner = 14f * density

        val useMetric = snap.useMetricUnits
        val dest = snap.selectedDestination
        val activeRoute = snap.activeRoute

        val headerText: String
        val primaryTimeLabel: String
        val primaryDistLabel: String
        val subLine: String?

        if (dest != null) {
            headerText = "TO ${dest.title.take(18).uppercase(Locale.US)}"
            val liveDistMeters = if (activeRoute != null && activeRoute.distanceMeters > 0.0) {
                activeRoute.distanceMeters
            } else {
                snap.currentLocation?.let { loc ->
                    GpsTelemetryManager.haversineMeters(loc.lat, loc.lng, dest.lat, dest.lng)
                } ?: 0.0
            }
            val etaSeconds = activeRoute?.durationSeconds ?: ((liveDistMeters / 15.0).toLong().coerceAtLeast(60L))
            primaryTimeLabel = UnitFormatter.formatEta(etaSeconds)
            primaryDistLabel = UnitFormatter.formatDistance(liveDistMeters, useMetric)
            subLine = if (snap.recordingState != RecordingState.IDLE) {
                "TRIP ${UnitFormatter.formatDuration(snap.elapsedSeconds)} • ${
                    UnitFormatter.formatDistance(snap.distanceMeters, useMetric)
                }"
            } else {
                null
            }
        } else {
            headerText = when (snap.recordingState) {
                RecordingState.RECORDING -> "TRIP RECORDING"
                RecordingState.PAUSED -> "TRIP PAUSED"
                RecordingState.IDLE -> "TRIP TELEMETRY"
            }
            primaryTimeLabel = UnitFormatter.formatDuration(snap.elapsedSeconds)
            primaryDistLabel = UnitFormatter.formatDistance(snap.distanceMeters, useMetric)
            subLine = null
        }

        val headerSize = 10.5f * density
        val valueSize = 21f * density
        val subSize = 11.5f * density
        val dotGap = 14f * density

        textPaint.textAlign = Paint.Align.LEFT
        textPaint.textSize = headerSize
        val headerW = textPaint.measureText(headerText)

        monoPaint.textAlign = Paint.Align.LEFT
        monoPaint.textSize = valueSize
        val mainMetricsText = "$primaryTimeLabel  •  $primaryDistLabel"
        val mainW = monoPaint.measureText(mainMetricsText)

        var subW = 0f
        if (subLine != null) {
            textPaint.textSize = subSize
            subW = textPaint.measureText(subLine)
        }

        val cardW = maxOf(headerW, mainW, subW, 175f * density) + padH * 2f
        val cardH = padV * 2f + headerSize + 6f * density + valueSize +
            if (subLine != null) (6f * density + subSize) else 0f

        val left = safeRect.left + margin
        val bottom = safeRect.bottom - margin
        val top = bottom - cardH
        val right = left + cardW

        // Shadow + card container
        cardRectF.set(left, top + 2f * density, right, bottom + 2f * density)
        bgPaint.color = 0x55000000
        canvas.drawRoundRect(cardRectF, corner, corner, bgPaint)

        cardRectF.set(left, top, right, bottom)
        bgPaint.color = if (isDark) 0xEB11151E.toInt() else 0xF5FFFFFF.toInt()
        canvas.drawRoundRect(cardRectF, corner, corner, bgPaint)

        val borderColor = if (snap.recordingState == RecordingState.RECORDING) {
            0xFFEA580C.toInt()
        } else if (isDark) {
            0xFF2D3648.toInt()
        } else {
            0xFFD4D4D8.toInt()
        }
        strokePaint.color = borderColor
        strokePaint.strokeWidth = 1.6f * density
        canvas.drawRoundRect(cardRectF, corner, corner, strokePaint)

        // Header line (with live orange recording dot when active)
        var cursorX = left + padH
        val headerBaseline = top + padV + headerSize * 0.9f
        if (snap.recordingState == RecordingState.RECORDING) {
            fillPaint.color = 0xFFEA580C.toInt()
            canvas.drawCircle(cursorX + 4f * density, headerBaseline - headerSize * 0.35f, 4f * density, fillPaint)
            cursorX += dotGap
        }
        textPaint.textSize = headerSize
        textPaint.color = if (snap.recordingState == RecordingState.RECORDING) {
            0xFFEA580C.toInt()
        } else if (isDark) {
            0xFF94A3B8.toInt()
        } else {
            0xFF52525B.toInt()
        }
        canvas.drawText(headerText, cursorX, headerBaseline, textPaint)

        // Main Trip Time & Miles readout
        val valueBaseline = headerBaseline + 6f * density + valueSize * 0.9f
        monoPaint.textSize = valueSize
        monoPaint.color = if (isDark) 0xFFF8FAFC.toInt() else 0xFF09090B.toInt()
        canvas.drawText(mainMetricsText, left + padH, valueBaseline, monoPaint)

        // Optional secondary active trip line when routing to destination
        if (subLine != null) {
            val subBaseline = valueBaseline + 6f * density + subSize * 0.9f
            textPaint.textSize = subSize
            textPaint.color = if (isDark) 0xFF38BDF8.toInt() else 0xFF0284C7.toInt()
            canvas.drawText(subLine, left + padH, subBaseline, textPaint)
        }
    }

    private fun drawBottomRightSpeedLimitHud(
        canvas: Canvas,
        safeRect: Rect,
        density: Float,
        isDark: Boolean,
        snap: AutoTelemetrySnapshot
    ) {
        val margin = 16f * density
        val useMetric = snap.useMetricUnits
        val violating = snap.speedViolationActive

        // 1. Official High-Contrast SPEED LIMIT Road Sign (anchored bottom-right corner)
        val signW = 74f * density
        val signH = 88f * density
        val signCorner = 10f * density
        val signRight = safeRect.right - margin
        val signBottom = safeRect.bottom - margin
        val signLeft = signRight - signW
        val signTop = signBottom - signH

        // Speed limits are off: no sign, the live speed sits in the corner on its own.
        if (com.kudari.app.model.SpeedLimits.ENABLED) {
            // Drop shadow
            signRectF.set(signLeft, signTop + 2.5f * density, signRight, signBottom + 2.5f * density)
            bgPaint.color = 0x60000000
            canvas.drawRoundRect(signRectF, signCorner, signCorner, bgPaint)

            // Crisp white road sign background
            signRectF.set(signLeft, signTop, signRight, signBottom)
            bgPaint.color = Color.WHITE
            canvas.drawRoundRect(signRectF, signCorner, signCorner, bgPaint)

            // Thick outer frame (flashes Signal Crimson when speeding!)
            strokePaint.color = if (violating) 0xFFDC2626.toInt() else 0xFF111827.toInt()
            strokePaint.strokeWidth = (if (violating) 4.2f else 3.2f) * density
            canvas.drawRoundRect(signRectF, signCorner, signCorner, strokePaint)

            val signCenterX = (signLeft + signRight) * 0.5f
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.textSize = 9.5f * density
            textPaint.color = if (violating) 0xFFDC2626.toInt() else 0xFF111827.toInt()
            canvas.drawText("SPEED", signCenterX, signTop + 17f * density, textPaint)
            canvas.drawText("LIMIT", signCenterX, signTop + 28f * density, textPaint)

            val limitStr = if (snap.speedLimitOffRoad) "--" else UnitFormatter.formatSpeedInt(snap.activeSpeedLimitMph.toDouble(), useMetric)
            monoPaint.textAlign = Paint.Align.CENTER
            monoPaint.textSize = 36f * density
            monoPaint.color = if (violating) 0xFFDC2626.toInt() else 0xFF09090B.toInt()
            canvas.drawText(limitStr, signCenterX, signBottom - 16f * density, monoPaint)
        }

        // 2. Compact Live Speed Badge immediately left of the Speed Limit sign
        val speedW = 68f * density
        val speedH = 60f * density
        val speedGap = 10f * density
        val speedRight = if (com.kudari.app.model.SpeedLimits.ENABLED) signLeft - speedGap else signRight
        val speedLeft = speedRight - speedW
        val speedBottom = signBottom
        val speedTop = speedBottom - speedH

        cardRectF.set(speedLeft, speedTop, speedRight, speedBottom)
        bgPaint.color = if (violating) {
            0xF0DC2626.toInt()
        } else if (isDark) {
            0xEB11151E.toInt()
        } else {
            0xF5FFFFFF.toInt()
        }
        canvas.drawRoundRect(cardRectF, 12f * density, 12f * density, bgPaint)

        strokePaint.color = if (violating) Color.WHITE else if (isDark) 0xFF2D3648.toInt() else 0xFFD4D4D8.toInt()
        strokePaint.strokeWidth = 1.6f * density
        canvas.drawRoundRect(cardRectF, 12f * density, 12f * density, strokePaint)

        val speedCenterX = (speedLeft + speedRight) * 0.5f
        val speedStr = UnitFormatter.formatSpeedInt(snap.currentSpeedMph, useMetric)
        monoPaint.textAlign = Paint.Align.CENTER
        monoPaint.textSize = 26f * density
        monoPaint.color = if (violating || isDark) Color.WHITE else 0xFF09090B.toInt()
        canvas.drawText(speedStr, speedCenterX, speedTop + 34f * density, monoPaint)

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = 9.5f * density
        textPaint.color = if (violating) 0xFFFEE2E2.toInt() else if (isDark) 0xFF94A3B8.toInt() else 0xFF52525B.toInt()
        canvas.drawText(
            UnitFormatter.speedUnit(useMetric).uppercase(Locale.US),
            speedCenterX,
            speedBottom - 9f * density,
            textPaint
        )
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

    private companion object {
        const val TAG = "KudariAutoSurface"
        const val TARGET_FRAME_INTERVAL_MS = 30L // ~30 fps cap for the head unit
        const val IDLE_STOP_MS = 2_000L
    }
}

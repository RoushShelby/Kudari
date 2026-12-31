package com.kudari.app.auto

import android.app.Presentation
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import android.view.Display
import android.view.ViewGroup
import android.view.WindowManager
import com.kudari.app.ui.components.MapLibreCameraBridge
import org.maplibre.android.MapLibre
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import java.nio.ByteBuffer

/**
 * The phone's own map, running for the car. It lives in a window on a display that exists only in
 * memory; each finished frame is copied to a bitmap that the car screen is drawn from. The car's own
 * surface is never handed to the graphics chip: car screens have stayed blank that way before.
 *
 * Main thread only, except for the frame copy.
 */
internal class CarGlMap(
    context: Context,
    val width: Int,
    val height: Int,
    val density: Float,
    /** A new frame is ready to [draw]. Called on the main thread. */
    private val onFrame: () -> Unit,
    private val onMapReady: () -> Unit
) {
    val bridge = MapLibreCameraBridge()

    private val main = Handler(Looper.getMainLooper())
    private val copyThread = HandlerThread("CarMapFrames").apply { start() }
    private val copier = Handler(copyThread.looper)
    private val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3)
    private var display: VirtualDisplay? = null
    private var window: MapWindow? = null
    private var running = false
    private var closed = false

    // The copy thread fills [spare] and swaps it with [shown] under the lock.
    private val lock = Any()
    private var shown: Bitmap? = null
    private var spare: Bitmap? = null
    private var padded: ByteBuffer? = null
    private val source = Rect(0, 0, width, height)
    private val paint = Paint()

    init {
        try {
            open(context)
        } catch (e: Throwable) {
            close()
            throw e
        }
    }

    private fun open(context: Context) {
        reader.setOnImageAvailableListener({ copyFrame() }, copier)
        val displays = context.getSystemService(DisplayManager::class.java)
        val made = displays.createVirtualDisplay(
            "Kudari car map",
            width,
            height,
            (density * 160f).toInt(),
            reader.surface,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION
        ) ?: error("No display for the car map")
        display = made
        MapLibre.getInstance(context.applicationContext)
        val shownWindow = MapWindow(context, made.display, density)
        window = shownWindow
        shownWindow.show()
        shownWindow.map.getMapAsync { map ->
            if (closed) return@getMapAsync
            map.uiSettings.setAllGesturesEnabled(false)
            map.uiSettings.setAttributionEnabled(false)
            map.uiSettings.setLogoEnabled(false)
            map.uiSettings.setCompassEnabled(false)
            map.setMinZoomPreference(1.0)
            map.setMaxZoomPreference(20.0)
            map.setMaxPitchPreference(60.0)
            bridge.map = map
            bridge.invalidate()
            onMapReady()
        }
    }

    fun resume() {
        if (closed || running) return
        running = true
        window?.map?.run {
            onStart()
            onResume()
        }
    }

    fun pause() {
        if (closed || !running) return
        running = false
        window?.map?.run {
            onPause()
            onStop()
        }
    }

    fun setStyle(builder: Style.Builder, onLoaded: (Style) -> Unit) {
        bridge.map?.setStyle(builder) { style ->
            if (!closed) {
                onLoaded(style)
                bridge.styleVersion += 1
            }
        }
    }

    /** Draws the newest frame. False when there is none yet. */
    fun draw(canvas: Canvas): Boolean = synchronized(lock) {
        val frame = shown ?: return false
        canvas.drawBitmap(frame, source, source, paint)
        true
    }

    private fun copyFrame() {
        val image: Image = try {
            reader.acquireLatestImage()
        } catch (e: IllegalStateException) {
            null
        } ?: return
        val copied = try {
            image.use { copy(it) }
            true
        } catch (e: Exception) {
            Log.w(TAG, "Car map frame skipped: ${e.message}")
            false
        }
        if (copied) main.post { if (!closed) onFrame() }
    }

    private fun copy(image: Image) {
        val plane = image.planes[0]
        // Rows can be longer than the picture; the bitmap keeps that room and only [source] is drawn.
        val across = plane.rowStride / plane.pixelStride
        val into = spare?.takeIf { it.width == across && it.height == height }
            ?: Bitmap.createBitmap(across, height, Bitmap.Config.ARGB_8888).apply { setHasAlpha(false) }
        val pixels = plane.buffer
        if (pixels.remaining() >= into.byteCount) {
            into.copyPixelsFromBuffer(pixels)
        } else {
            // Some phones leave out the unused end of the last row.
            val full = padded?.takeIf { it.capacity() == into.byteCount }
                ?: ByteBuffer.allocateDirect(into.byteCount).also { padded = it }
            full.clear()
            full.put(pixels)
            full.rewind()
            into.copyPixelsFromBuffer(full)
        }
        synchronized(lock) {
            spare = shown
            shown = into
        }
    }

    fun close() {
        if (closed) return
        pause()
        closed = true
        bridge.map = null
        reader.setOnImageAvailableListener(null, null)
        runCatching { window?.map?.onDestroy() }
        runCatching { window?.dismiss() }
        window = null
        runCatching { display?.release() }
        display = null
        // After any copy still running: it reads from the reader.
        copier.post { reader.close() }
        copyThread.quitSafely()
    }

    private class MapWindow(context: Context, display: Display, private val density: Float) :
        Presentation(context, display) {
        lateinit var map: MapView
            private set

        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            // Only ever looked at: it must not take the keyboard or touches away from the phone.
            window?.addFlags(
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
            )
            // Not texture mode: that waits for the phone's screen signal for every frame, and the
            // phone stops sending it while its app isn't open.
            val options = MapLibreMapOptions.createFromAttributes(getContext())
                .textureMode(false)
                .pixelRatio(density)
                .attributionEnabled(false)
                .logoEnabled(false)
                .compassEnabled(false)
            map = MapView(getContext(), options).apply {
                onCreate(null)
                setMaximumFps(MAX_FPS)
            }
            setContentView(
                map,
                ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            )
            window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
    }

    private companion object {
        const val TAG = "CarGlMap"
        const val MAX_FPS = 30
    }
}

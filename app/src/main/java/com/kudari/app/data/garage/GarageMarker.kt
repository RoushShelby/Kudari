package com.kudari.app.data.garage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** The driver's car on the map. A photo is never mirrored: its sign writing would read backward. */
class MarkerPicture(
    val image: ImageBitmap,
    val isPhoto: Boolean,
    /** Where a cut-out car stands in [image], or null for a photo. */
    val footing: MarkerFooting? = null,
    /** The shadow a cut-out car throws, from [MarkerBlend.castShadow]. */
    val shadow: ImageBitmap? = null
)

/**
 * The picture the map draws at the driver's position: the Garage car being driven, or null for
 * the classic dot. Loaded once from `files/garage/<id>/marker.png` and reloaded when the Garage
 * changes, so drawing the map never touches the disk.
 */
object GarageMarker {
    private val current = mutableStateOf<MarkerPicture?>(null)
    private val loaded = AtomicBoolean(false)

    /** One at a time, or a slow load could put back the car picked before the last one. */
    private val reloading = Mutex()

    val state: State<MarkerPicture?> get() = current

    suspend fun ensureLoaded(context: Context) {
        if (loaded.compareAndSet(false, true)) reload(context)
    }

    suspend fun reload(context: Context) {
        loaded.set(true)
        // Compose state can be set from any thread, so this never waits for the main one.
        reloading.withLock {
            current.value = withContext(Dispatchers.IO) { load(context.applicationContext) }
        }
    }

    private fun load(context: Context): MarkerPicture? {
        val store = GarageStore(context)
        if (store.markerMode != MapMarkerMode.CAR) return null
        val id = store.activeCarId ?: return null
        if (!id.matches(Regex("[A-Za-z0-9-]{1,64}"))) return null
        val dir = File(File(context.filesDir, GarageRepository.GARAGE_DIR), id)
        // The photo marker is only there while the car's card shows its real photo.
        return read(File(dir, GarageRepository.PHOTO_MARKER_FILE), isPhoto = true)
            ?: read(File(dir, GarageRepository.MARKER_FILE), isPhoto = false)
    }

    private fun read(file: File, isPhoto: Boolean): MarkerPicture? {
        if (!file.isFile) return null
        return runCatching {
            BitmapFactory.decodeFile(file.path)?.let { if (isPhoto) MarkerPicture(it.asImageBitmap(), true) else cutOut(it) }
        }.getOrNull()
    }

    /** Shaded here and not in the saved file, so cars already in the Garage get it too. */
    private fun cutOut(saved: Bitmap): MarkerPicture {
        val w = saved.width
        val h = saved.height
        val pixels = IntArray(w * h)
        saved.getPixels(pixels, 0, w, 0, 0, w, h)
        val footing = MarkerBlend.footing(pixels, w, h) ?: return MarkerPicture(saved.asImageBitmap(), isPhoto = false)
        MarkerBlend.shadeTowardGround(pixels, w, h)
        val shaded = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        saved.recycle()
        val shadowPx = MarkerBlend.SHADOW_PX
        val shadow = Bitmap.createBitmap(MarkerBlend.castShadow(pixels, w, h), shadowPx, shadowPx, Bitmap.Config.ARGB_8888)
        return MarkerPicture(shaded.asImageBitmap(), isPhoto = false, footing = footing, shadow = shadow.asImageBitmap())
    }
}

/** The current map marker picture, loading it the first time a map asks. */
@Composable
fun rememberGarageMarker(): State<MarkerPicture?> {
    val context = LocalContext.current
    LaunchedEffect(Unit) { GarageMarker.ensureLoaded(context) }
    return GarageMarker.state
}

/**
 * Which way the car picture faces on screen. The cut-out art shows the car's front on the left,
 * so it is mirrored while the car moves right on screen. A small dead zone around straight up
 * and down keeps it from flipping back and forth.
 */
internal fun markerFacesRight(screenHeadingDeg: Double, facedRight: Boolean): Boolean {
    val dx = kotlin.math.sin(Math.toRadians(screenHeadingDeg))
    return when {
        dx > 0.25 -> true
        dx < -0.25 -> false
        else -> facedRight
    }
}

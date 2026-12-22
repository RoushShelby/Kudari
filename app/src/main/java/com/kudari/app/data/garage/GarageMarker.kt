package com.kudari.app.data.garage

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The picture the map draws at the driver's position: the Garage car being driven, or null for
 * the classic dot. Loaded once from `files/garage/<id>/marker.png` and reloaded when the Garage
 * changes, so drawing the map never touches the disk.
 */
object GarageMarker {
    private val current = mutableStateOf<ImageBitmap?>(null)
    private val loaded = AtomicBoolean(false)

    val state: State<ImageBitmap?> get() = current

    suspend fun ensureLoaded(context: Context) {
        if (loaded.compareAndSet(false, true)) reload(context)
    }

    suspend fun reload(context: Context) {
        loaded.set(true)
        // Compose state can be set from any thread, so this never waits for the main one.
        current.value = withContext(Dispatchers.IO) { load(context.applicationContext) }
    }

    private fun load(context: Context): ImageBitmap? {
        val store = GarageStore(context)
        if (store.markerMode != MapMarkerMode.CAR) return null
        val id = store.activeCarId ?: return null
        if (!id.matches(Regex("[A-Za-z0-9-]{1,64}"))) return null
        val file = File(File(File(context.filesDir, GarageRepository.GARAGE_DIR), id), GarageRepository.MARKER_FILE)
        if (!file.isFile) return null
        return runCatching { BitmapFactory.decodeFile(file.path)?.asImageBitmap() }.getOrNull()
    }
}

/** The current map marker picture, loading it the first time a map asks. */
@Composable
fun rememberGarageMarker(): State<ImageBitmap?> {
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

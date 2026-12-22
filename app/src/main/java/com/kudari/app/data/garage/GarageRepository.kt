package com.kudari.app.data.garage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.util.Log
import com.kudari.app.data.KudariDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The driver's Garage: their cars, each with a cut-out picture, and which one is being driven.
 * Everything stays on the phone: the database row, and the pictures in `files/garage/<id>/`.
 */
class GarageRepository(context: Context) {
    private val appContext = context.applicationContext
    private val dao = KudariDatabase.getInstance(appContext).garageCarDao()
    val store = GarageStore(appContext)

    sealed interface AddResult {
        data class Added(val car: GarageCarEntity) : AddResult
        /** The image has no plain one-color background to cut the car out of. */
        data object NoPlainBackground : AddResult
        /** A plain background was found but no car on it. */
        data object NoCarFound : AddResult
        data object CouldNotRead : AddResult
    }

    fun observeCars(): Flow<List<GarageCarEntity>> = dao.observeCars()

    fun observeTotals(): Flow<List<GarageCarTotals>> = dao.observeTotals()

    fun artFile(carId: String): File = File(carDir(carId), ART_FILE)

    fun markerFile(carId: String): File = File(carDir(carId), MARKER_FILE)

    /** Cuts the car out of [uri], saves it as a new Garage car, and makes it the car being driven. */
    suspend fun addCarFromImage(uri: Uri, name: String, background: GarageBackground = GarageBackground.DEFAULT): AddResult = withContext(Dispatchers.IO) {
        try {
            val source = decode(uri) ?: return@withContext AddResult.CouldNotRead
            val w = source.width
            val h = source.height
            val pixels = IntArray(w * h)
            source.getPixels(pixels, 0, w, 0, 0, w, h)
            source.recycle()
            val cut = when (val outcome = ChibiCutout.cut(pixels, w, h)) {
                is ChibiCutout.Outcome.Cut -> outcome.result
                is ChibiCutout.Outcome.Failed -> return@withContext when (outcome.reason) {
                    ChibiCutout.Failure.NO_FLAT_BACKDROP -> AddResult.NoPlainBackground
                    ChibiCutout.Failure.NO_SUBJECT -> AddResult.NoCarFound
                }
            }
            val art = Bitmap.createBitmap(cut.pixels, cut.width, cut.height, Bitmap.Config.ARGB_8888)
            saveCar(art, name, presetKey = "", background = background)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not add a Garage car: ${e.message}")
            AddResult.CouldNotRead
        } catch (e: OutOfMemoryError) {
            Log.w(TAG, "Garage image too large")
            AddResult.CouldNotRead
        }
    }

    /** Adds a ready-made car from the app's preset pictures and makes it the car being driven. */
    suspend fun addPresetCar(preset: GaragePreset, name: String, background: GarageBackground): AddResult =
        withContext(Dispatchers.IO) {
            try {
                val art = appContext.assets.open(preset.assetPath).use { BitmapFactory.decodeStream(it) }
                    ?: return@withContext AddResult.CouldNotRead
                saveCar(art, name.ifBlank { preset.defaultName }, preset.key, background)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not add a preset car: ${e.message}")
                AddResult.CouldNotRead
            }
        }

    /** Writes the car's pictures and its row, then makes it the car being driven. */
    private suspend fun saveCar(
        art: Bitmap,
        name: String,
        presetKey: String,
        background: GarageBackground
    ): AddResult {
        val id = UUID.randomUUID().toString()
        val dir = carDir(id).apply { mkdirs() }
        val scaledArt = scaleToFit(art, MAX_ART_PX)
        writePng(scaledArt, File(dir, ART_FILE))
        val marker = squareMarker(art, MARKER_PX)
        writePng(marker, File(dir, MARKER_FILE))
        if (scaledArt !== art) scaledArt.recycle()
        art.recycle()
        marker.recycle()
        val now = System.currentTimeMillis()
        val car = GarageCarEntity(
            id = id,
            name = cleanName(name),
            createdAtMs = now,
            updatedAtMs = now,
            presetKey = presetKey,
            backgroundKey = background.key
        )
        dao.upsertCar(car)
        if (GarageStore.NEW_CAR_BECOMES_MARKER) {
            store.activeCarId = id
            store.markerMode = MapMarkerMode.CAR
        }
        GarageMarker.reload(appContext)
        return AddResult.Added(car)
    }

    suspend fun setBackground(id: String, background: GarageBackground) = withContext(Dispatchers.IO) {
        dao.setBackground(id, background.key, System.currentTimeMillis())
    }

    suspend fun renameCar(id: String, name: String) = withContext(Dispatchers.IO) {
        dao.renameCar(id, cleanName(name), System.currentTimeMillis())
    }

    /** Removes a car and its pictures. Its drives stay, no longer linked to a car. */
    suspend fun deleteCar(id: String) = withContext(Dispatchers.IO) {
        dao.unlinkDrives(id)
        dao.deleteCar(id)
        carDir(id).deleteRecursively()
        if (store.activeCarId == id) store.activeCarId = dao.getCars().lastOrNull()?.id
        GarageMarker.reload(appContext)
    }

    suspend fun setActiveCar(id: String?) = withContext(Dispatchers.IO) {
        store.activeCarId = id
        GarageMarker.reload(appContext)
    }

    suspend fun setMarkerMode(mode: MapMarkerMode) = withContext(Dispatchers.IO) {
        store.markerMode = mode
        GarageMarker.reload(appContext)
    }

    private fun carDir(id: String): File {
        require(id.matches(Regex("[A-Za-z0-9-]{1,64}"))) { "bad car id" }
        return File(File(appContext.filesDir, GARAGE_DIR), id)
    }

    private fun decode(uri: Uri): Bitmap? {
        val resolver = appContext.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return null
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SOURCE_PX) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        val fitted = scaleToFit(bitmap, MAX_SOURCE_PX)
        if (fitted !== bitmap) bitmap.recycle()
        return fitted
    }

    companion object {
        private const val TAG = "GarageRepository"
        const val GARAGE_DIR = "garage"
        const val ART_FILE = "art.png"
        const val MARKER_FILE = "marker.png"
        private const val MAX_SOURCE_PX = 1600
        private const val MAX_ART_PX = 1024
        const val MARKER_PX = 192

        fun cleanName(raw: String): String =
            raw.replace(Regex("[<>\\p{Cntrl}]"), " ").trim().take(40).ifBlank { "My car" }

        private fun scaleToFit(src: Bitmap, maxPx: Int): Bitmap {
            val longest = max(src.width, src.height)
            if (longest <= maxPx) return src
            val k = maxPx.toFloat() / longest
            return Bitmap.createScaledBitmap(
                src,
                (src.width * k).roundToInt().coerceAtLeast(1),
                (src.height * k).roundToInt().coerceAtLeast(1),
                true
            )
        }

        /** The car centred in a transparent square, as wide as it fits. */
        private fun squareMarker(art: Bitmap, size: Int): Bitmap {
            val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val k = size.toFloat() / max(art.width, art.height)
            val w = (art.width * k).roundToInt()
            val h = (art.height * k).roundToInt()
            val left = (size - w) / 2
            val top = (size - h) / 2
            Canvas(out).drawBitmap(
                art,
                null,
                Rect(left, top, left + w, top + h),
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            )
            return out
        }

        private fun writePng(bitmap: Bitmap, file: File) {
            val tmp = File(file.parentFile, file.name + ".tmp")
            FileOutputStream(tmp).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (!tmp.renameTo(file)) {
                tmp.delete()
                error("could not save ${file.name}")
            }
        }
    }
}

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
import com.kudari.app.data.parseRoutePointsJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.roundToInt

/** The car on a shared drive card. Its [level] decides which finishes the card can have. */
class DriveCardCar(val name: String, val level: Int, val art: Bitmap?)

/**
 * The driver's Garage: their cars, each with a cut-out picture, and which one is being driven.
 * Everything stays on the phone: the database row, and the pictures in `files/garage/<id>/`.
 */
class GarageRepository(
    context: Context,
    private val dao: GarageCarDao = KudariDatabase.getInstance(context.applicationContext).garageCarDao()
) {
    private val appContext = context.applicationContext
    val store = GarageStore(appContext)

    /** Cards swapped with friends. */
    val binder = FriendBinder.get(appContext)

    sealed interface AddResult {
        data class Added(val car: GarageCarEntity) : AddResult
        data object CouldNotRead : AddResult
    }

    sealed interface CutResult {
        /** The car on a transparent background, to look at before it is added. */
        data class Ready(val art: Bitmap) : CutResult
        /** The image has no plain one-color background to cut the car out of. */
        data object NoPlainBackground : CutResult
        /** A plain background was found but no car on it. */
        data object NoCarFound : CutResult
        data object CouldNotRead : CutResult
    }

    fun observeCars(): Flow<List<GarageCarEntity>> = dao.observeCars()

    /** Level, XP and stats for every car with drives, worked out from the saved drives. */
    fun observeProgress(): Flow<Map<String, GarageCarProgress>> =
        dao.observeDrives().distinctUntilChanged().map { rows ->
            GarageXp.progressByCar(
                rows.map { row ->
                    GarageDrive(row.vehicleId, row.createdAtMs, row.distanceMeters, traceOf(row.id))
                }
            )
        }.flowOn(Dispatchers.Default)

    /** The roads of a saved drive. A drive's route never changes, so each is read once. */
    private suspend fun traceOf(tripId: String): RoadTrace = traces[tripId] ?: run {
        val points = parseRoutePointsJson(dao.getRouteJson(tripId).orEmpty())
        RoadTrace.of(
            DoubleArray(points.size) { points[it].lat },
            DoubleArray(points.size) { points[it].lng }
        ).also { traces[tripId] = it }
    }

    fun artFile(carId: String): File = File(carDir(carId), ART_FILE)

    fun markerFile(carId: String): File = File(carDir(carId), MARKER_FILE)

    /** Cuts the car out of [uri]. Nothing is saved until [addOwnCar]. */
    suspend fun cutOut(uri: Uri): CutResult = withContext(Dispatchers.Default) {
        try {
            val source = decode(uri) ?: return@withContext CutResult.CouldNotRead
            val w = source.width
            val h = source.height
            val pixels = IntArray(w * h)
            source.getPixels(pixels, 0, w, 0, 0, w, h)
            source.recycle()
            val cut = when (val outcome = ChibiCutout.cut(pixels, w, h)) {
                is ChibiCutout.Outcome.Cut -> outcome.result
                is ChibiCutout.Outcome.Failed -> return@withContext when (outcome.reason) {
                    ChibiCutout.Failure.NO_FLAT_BACKDROP -> CutResult.NoPlainBackground
                    ChibiCutout.Failure.NO_SUBJECT -> CutResult.NoCarFound
                }
            }
            CutResult.Ready(Bitmap.createBitmap(cut.pixels, cut.width, cut.height, Bitmap.Config.ARGB_8888))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not cut out a car: ${e.message}")
            CutResult.CouldNotRead
        } catch (e: OutOfMemoryError) {
            Log.w(TAG, "Garage image too large")
            CutResult.CouldNotRead
        }
    }

    /** Adds a car cut out by [cutOut] and makes it the car being driven. */
    suspend fun addOwnCar(art: Bitmap, name: String, background: GarageBackground): AddResult =
        withContext(Dispatchers.IO) {
            try {
                // Saving frees the picture it is given, and the screen may still be drawing this one.
                saveCar(art.copy(Bitmap.Config.ARGB_8888, false), name, presetKey = "", background = background)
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
        writePictures(id, art)
        val isFirstCar = dao.getCars().isEmpty()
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
        // Drives from before the Garage count toward the first car.
        if (isFirstCar) dao.adoptDrives(id, beforeMs = now, nowMs = now)
        if (GarageStore.NEW_CAR_BECOMES_MARKER) {
            store.activeCarId = id
            store.markerMode = MapMarkerMode.CAR
        }
        GarageMarker.reload(appContext)
        return AddResult.Added(car)
    }

    /** Saves a car's card and map pictures, and frees [art]. */
    private fun writePictures(id: String, art: Bitmap) {
        val dir = carDir(id).apply { mkdirs() }
        val scaledArt = scaleToFit(art, MAX_ART_PX)
        writePng(scaledArt, File(dir, ART_FILE))
        val marker = squareMarker(art, MARKER_PX)
        writePng(marker, File(dir, MARKER_FILE))
        if (scaledArt !== art) scaledArt.recycle()
        art.recycle()
        marker.recycle()
    }

    /**
     * The car's own picture made small enough to send to a friend's phone through QR codes, or
     * null for a preset car, which every Kudari already has.
     */
    suspend fun sharePicture(car: GarageCarEntity): ByteArray? = withContext(Dispatchers.Default) {
        if (car.presetKey.isNotEmpty()) return@withContext null
        val art = BitmapFactory.decodeFile(artFile(car.id).path) ?: return@withContext null
        for (px in SHARE_SIZES_PX) {
            val small = scaleToFit(art, px)
            for (quality in SHARE_QUALITIES) {
                val out = ByteArrayOutputStream()
                @Suppress("DEPRECATION") // WEBP_LOSSY needs Android 11; below quality 100 this is the same.
                small.compress(Bitmap.CompressFormat.WEBP, quality, out)
                if (out.size() in 1..SHARE_TARGET_BYTES) return@withContext out.toByteArray()
            }
        }
        null
    }

    /**
     * The car a drive was driven in, for its shared card: the one it is logged to, or the car being
     * driven when it has none. Null with an empty Garage.
     */
    suspend fun carForDrive(vehicleId: String): DriveCardCar? = withContext(Dispatchers.Default) {
        val cars = dao.getCars()
        val car = cars.firstOrNull { it.id == vehicleId }
            ?: cars.firstOrNull { it.id == store.activeCarId }
            ?: return@withContext null
        val level = (observeProgress().first()[car.id] ?: GarageXp.EMPTY).level
        DriveCardCar(car.name, level, BitmapFactory.decodeFile(artFile(car.id).path))
    }

    // --- Google Drive backup ---

    /** The Garage part of the backup file. XP is not in it: it comes from the drives. */
    suspend fun backupJson(): JSONObject =
        GarageBackup(dao.getCars(), store.activeCarId, store.achievements).toJson()
            .put("driverName", store.driverName)
            .put("looks", store.looksJson())
            .put("socialPlatform", store.social?.platform?.name.orEmpty())
            .put("socialHandle", store.social?.handle.orEmpty())
            .put("friends", binder.backupJson())

    /** Cars whose own picture has to be backed up. Preset cars come with the app. */
    suspend fun carsWithOwnPicture(): List<String> =
        dao.getCars().filter { it.presetKey.isEmpty() && artFile(it.id).isFile }.map { it.id }

    /**
     * Brings back the cars and achievements from a backup, keeping what is already here.
     * [loadPicture] gets an own picture from the backup, or null when it isn't there; the car
     * then comes back without one, so its name and drives aren't lost.
     */
    suspend fun restore(json: JSONObject?, loadPicture: suspend (carId: String) -> ByteArray?) = withContext(Dispatchers.IO) {
        if (json != null) {
            val backup = GarageBackup.fromJson(json)
            val here = dao.getCars().mapTo(HashSet()) { it.id }
            for (car in backup.cars) {
                if (car.id in here) continue
                val preset = GaragePreset.fromKey(car.presetKey)
                val art = if (preset != null) {
                    appContext.assets.open(preset.assetPath).use { BitmapFactory.decodeStream(it) }
                } else {
                    loadPicture(car.id)?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                }
                if (art != null) writePictures(car.id, art)
                dao.upsertCar(car)
            }
            backup.achievements.forEach { (achievement, atMs) -> store.earn(achievement, atMs) }
            if (store.driverName.isEmpty()) store.driverName = json.optString("driverName")
            store.restoreLooks(json.optJSONObject("looks"))
            if (store.social == null) {
                store.social = SocialPlatform.fromKey(json.optString("socialPlatform"))
                    ?.let { SocialHandle.read(it, json.optString("socialHandle")) }
            }
            binder.restore(json.optJSONArray("friends"))
            val cars = dao.getCars()
            if (cars.none { it.id == store.activeCarId }) {
                store.activeCarId = (cars.firstOrNull { it.id == backup.activeCarId } ?: cars.lastOrNull())?.id
            }
        }
        // Drives from before the Garage may have just come back too.
        dao.getCars().firstOrNull()?.let { dao.adoptDrives(it.id, it.createdAtMs, System.currentTimeMillis()) }
        GarageMarker.reload(appContext)
    }

    suspend fun setBackground(id: String, background: GarageBackground) = withContext(Dispatchers.IO) {
        dao.setBackground(id, background.key, System.currentTimeMillis())
    }

    suspend fun renameCar(id: String, name: String) = withContext(Dispatchers.IO) {
        dao.renameCar(id, cleanName(name), System.currentTimeMillis())
    }

    /** Removes a car and its pictures. Its drives stay, no longer linked to a car. */
    suspend fun deleteCar(id: String) = withContext(Dispatchers.IO) {
        dao.unlinkDrives(id, System.currentTimeMillis())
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
        require(GarageBackup.isCarId(id)) { "bad car id" }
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

        /** Shared pictures get smaller until they fit: about 30 codes, a few seconds to scan. */
        private const val SHARE_TARGET_BYTES = 9_000
        private val SHARE_SIZES_PX = intArrayOf(360, 300, 240, 180)
        private val SHARE_QUALITIES = intArrayOf(80, 60, 40)
        private val traces = ConcurrentHashMap<String, RoadTrace>()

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

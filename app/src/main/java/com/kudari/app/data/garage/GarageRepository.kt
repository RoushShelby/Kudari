package com.kudari.app.data.garage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.media.ExifInterface
import android.net.Uri
import android.util.Log
import com.kudari.app.data.KudariDatabase
import com.kudari.app.data.parseRoutePointsJson
import com.kudari.app.model.RoutePointSample
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** The car on a shared drive card. Its [level] decides which finishes it can have. [isPhoto] is for a real photo. */
class DriveCardCar(val name: String, val level: Int, val art: Bitmap?, val isPhoto: Boolean = false)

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

    /** Groups of friends. */
    val crews = CrewBook.get(appContext)

    /** What this driver puts on a crew's list, with the car they are driving. */
    fun crewDriver(): CrewDriver = CrewDriver(store.driverName, store.activeCarId)

    sealed interface AddResult {
        data class Added(val car: GarageCarEntity) : AddResult
        data object CouldNotRead : AddResult
    }

    sealed interface CutResult {
        /** The car on a transparent background, to look at before it is added. */
        data class Ready(val art: Bitmap) : CutResult
        /** The image has no plain one-color background to cut the car out of. */
        data object NoPlainBackground : CutResult
        /** The background is black or dark gray, like tires and dark paint. */
        data object DarkBackground : CutResult
        /** A plain background was found but no car on it. */
        data object NoCarFound : CutResult
        data object CouldNotRead : CutResult
    }

    fun observeCars(): Flow<List<GarageCarEntity>> = dao.observeCars()

    /** Level, XP and stats for every car with drives, worked out from the saved drives. */
    fun observeProgress(): Flow<Map<String, GarageCarProgress>> =
        dao.observeDrives().distinctUntilChanged().map { rows ->
            GarageXp.progressByCar(rows.map { driveOf(it) })
        }.flowOn(Dispatchers.Default)

    fun observeDrives(): Flow<List<GarageDriveRow>> = dao.observeDrives().distinctUntilChanged()

    suspend fun currentDrives(): List<GarageDriveRow> = dao.observeDrives().first()

    /** What a saved drive earned its car. Null when the drive isn't saved. */
    suspend fun rewardOf(tripId: String): DriveReward? = withContext(Dispatchers.Default) {
        GarageXp.rewardOf(currentDrives().map { driveOf(it) }, tripId)
    }

    suspend fun routeOf(tripId: String): List<RoutePointSample> =
        parseRoutePointsJson(dao.getRouteJson(tripId).orEmpty())

    /**
     * A saved drive with its roads. Each route is read once, and again only if the drive got
     * longer: a drive being recorded is saved over and over under the same id.
     */
    suspend fun driveOf(row: GarageDriveRow): GarageDrive {
        val known = traces[row.id]?.takeIf { it.first == row.distanceMeters }?.second
        val trace = known ?: run {
            val points = routeOf(row.id)
            RoadTrace.of(
                DoubleArray(points.size) { points[it].lat },
                DoubleArray(points.size) { points[it].lng }
            ).also { traces[row.id] = row.distanceMeters to it }
        }
        return GarageDrive(row.vehicleId, row.createdAtMs, row.distanceMeters, trace, row.id)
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
                    ChibiCutout.Failure.DARK_BACKDROP -> CutResult.DarkBackground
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
            } catch (e: OutOfMemoryError) {
                Log.w(TAG, "Not enough memory for a preset car")
                AddResult.CouldNotRead
            }
        }

    /**
     * Adds a car that shows the [crop] of [picture], a photo of the real car, and makes it the car
     * being driven. A chibi car can be added to it later with [setChibi].
     */
    suspend fun addPhotoCar(picture: Bitmap, crop: SceneCrop, name: String): AddResult {
        val id = UUID.randomUUID().toString()
        if (!keepCrop(picture, crop) { keepPhoto(id, newPhotoName(), it) }) return AddResult.CouldNotRead
        return withContext(Dispatchers.IO) {
            try {
                addRow(id, name, presetKey = "", GarageBackground.DEFAULT, photoFirst = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not add a photo car: ${e.message}")
                carDir(id).deleteRecursively()
                AddResult.CouldNotRead
            }
        }
    }

    /** Gives a car another chibi picture, a [preset] or an [art] cut out by [cutOut], and shows it on its card. */
    suspend fun setChibi(carId: String, preset: GaragePreset?, art: Bitmap?): Boolean = withContext(Dispatchers.IO) {
        try {
            val picture = if (preset != null) {
                appContext.assets.open(preset.assetPath).use { BitmapFactory.decodeStream(it) }
            } else {
                // Saving frees the picture it is given, and the screen may still be drawing this one.
                art?.copy(Bitmap.Config.ARGB_8888, false)
            } ?: return@withContext false
            writePictures(carId, picture)
            // The backup knows an own picture by its car, so a new one has to be sent again.
            store.backedUpArt = store.backedUpArt.filterNotTo(HashSet()) { it.endsWith("/$carId") }
            dao.setChibi(carId, preset?.key.orEmpty(), System.currentTimeMillis())
            store.countUp(GarageCounter.GARAGE_CHANGES)
            refreshPhotoMarker(carId)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not change a car's picture: ${e.message}")
            false
        } catch (e: OutOfMemoryError) {
            Log.w(TAG, "Not enough memory for a car picture")
            false
        }
    }

    /** Whether a car has a chibi picture. One added from a real photo may not have one yet. */
    fun hasChibi(carId: String): Boolean = artFile(carId).isFile

    /** Shows the photo of the real car on the card, or the chibi car in its scene. */
    suspend fun setPhotoFirst(carId: String, photoFirst: Boolean) = withContext(Dispatchers.IO) {
        if (dao.getCar(carId)?.photoFirst != photoFirst) store.countUp(GarageCounter.GARAGE_CHANGES)
        dao.setPhotoFirst(carId, photoFirst, System.currentTimeMillis())
        refreshPhotoMarker(carId)
    }

    /** A picture to make a background from, turned the right way up. Nothing is saved until [saveOwnScene]. */
    suspend fun loadScenePicture(uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        try {
            val picture = decode(uri) ?: return@withContext null
            val turn = appContext.contentResolver.openInputStream(uri)?.use(::turnOf) ?: return@withContext picture
            if (turn.isIdentity) return@withContext picture
            Bitmap.createBitmap(picture, 0, 0, picture.width, picture.height, turn, true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not open a background picture: ${e.message}")
            null
        } catch (e: OutOfMemoryError) {
            Log.w(TAG, "Background picture too large")
            null
        }
    }

    /** Keeps the [crop] of [picture] as the driver's own background, in place of the one before. */
    suspend fun saveOwnScene(picture: Bitmap, crop: SceneCrop): Boolean = keepCrop(picture, crop) { bytes ->
        keepOwnScene("scene-" + UUID.randomUUID(), bytes)
        store.countUp(GarageCounter.GARAGE_CHANGES)
    }

    /**
     * Hands the [crop] of [picture] to [keep] as a JPEG. Any picture ends up at one size in pixels
     * and under a limit in bytes. Only its pixels are in it, so the photo's location and other
     * details are not.
     */
    private suspend fun keepCrop(picture: Bitmap, crop: SceneCrop, keep: (ByteArray) -> Unit): Boolean = withContext(Dispatchers.IO) {
        try {
            val part = crop.window(picture.width, picture.height)
            val scene = Bitmap.createBitmap(
                if (crop.tall) SCENE_HEIGHT_PX else SCENE_WIDTH_PX,
                if (crop.tall) SCENE_WIDTH_PX else SCENE_HEIGHT_PX,
                Bitmap.Config.ARGB_8888
            )
            Canvas(scene).apply {
                // A see-through picture gets black behind it, as a JPEG would give it.
                drawColor(Color.BLACK)
                scale(scene.width / part.width, scene.height / part.height)
                translate(-part.left, -part.top)
                drawBitmap(picture, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
            }
            val sizes = SCENE_QUALITIES.asSequence().map { scene.toBytes(Bitmap.CompressFormat.JPEG, it) }
            keep(sizes.firstOrNull { it.size <= SCENE_MAX_BYTES } ?: sizes.last())
            scene.recycle()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not save a picture: ${e.message}")
            false
        } catch (e: OutOfMemoryError) {
            Log.w(TAG, "Picture too large")
            false
        }
    }

    // --- A photo of the real car, on one side of its card. Friends only get it when the driver says so. ---

    fun photoFile(carId: String): File? =
        carDir(carId).listFiles { f -> PHOTO_NAME.matches(f.nameWithoutExtension) && f.extension == "jpg" }?.maxByOrNull { it.name }

    /** Whether a car's photo is higher than it is wide. Only reads its size, so it is quick. */
    fun isPhotoTall(carId: String): Boolean {
        val file = photoFile(carId) ?: return false
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, size)
        return size.outHeight > size.outWidth
    }

    /** Keeps the [crop] of [picture] as the photo of a car, in place of the one before. */
    suspend fun savePhoto(carId: String, picture: Bitmap, crop: SceneCrop): Boolean {
        val saved = keepCrop(picture, crop) {
            // Sharing was allowed for the photo before. This one may show a plate, so it is off before the photo is there.
            store.sharedPhotoCars -= carId
            keepPhoto(carId, newPhotoName(), it)
        }
        if (saved) withContext(Dispatchers.IO) { refreshPhotoMarker(carId) }
        return saved
    }

    private fun newPhotoName() = "photo-${System.currentTimeMillis()}"

    suspend fun removePhoto(carId: String) = withContext(Dispatchers.IO) {
        photoFile(carId)?.delete()
        store.sharedPhotoCars -= carId
        pictureChanges.update { it + 1 }
        refreshPhotoMarker(carId)
    }

    /** A new photo gets a new name, so the Drive backup can tell it from the last. */
    private fun keepPhoto(carId: String, name: String, bytes: ByteArray) {
        val dir = carDir(carId).apply { mkdirs() }
        val file = File(dir, "$name.jpg")
        val tmp = File(dir, "$name.tmp").apply { writeBytes(bytes) }
        if (!tmp.renameTo(file)) {
            tmp.delete()
            error("could not save ${file.name}")
        }
        dir.listFiles { f -> f.name.startsWith("photo-") && f != file }?.forEach { it.delete() }
        pictureChanges.update { it + 1 }
    }

    /** The map shows a car's real photo while its card does. */
    private suspend fun refreshPhotoMarker(carId: String) {
        writePhotoMarker(carId)
        GarageMarker.reload(appContext)
    }

    private suspend fun writePhotoMarker(carId: String) {
        val file = File(carDir(carId), PHOTO_MARKER_FILE)
        try {
            val photo = if (dao.getCar(carId)?.photoFirst == true) loadPhoto(carId) else null
            if (photo == null) file.delete() else writePng(photoMarker(photo), file)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not make a photo marker: ${e.message}")
        } catch (e: OutOfMemoryError) {
            Log.w(TAG, "Not enough memory for a photo marker")
        }
    }

    private fun loadPhoto(carId: String): Bitmap? = photoFile(carId)?.let { BitmapFactory.decodeFile(it.path) }

    /** A car added from a real photo may not have a chibi picture yet. */
    private fun loadArt(carId: String): Bitmap? = artFile(carId).takeIf { it.isFile }?.let { BitmapFactory.decodeFile(it.path) }

    /** Every picture has its own folder, so the Drive backup can tell a new one from the last. */
    private fun keepOwnScene(id: String, bytes: ByteArray) {
        val before = store.ownSceneId
        val file = File(carDir(id).apply { mkdirs() }, SCENE_FILE)
        file.writeBytes(bytes)
        store.ownSceneId = id
        if (before != null && before != id) carDir(before).deleteRecursively()
        pictureChanges.update { it + 1 }
    }

    fun ownSceneFile(): File? = store.ownSceneId?.let { File(carDir(it), SCENE_FILE) }?.takeIf { it.isFile }

    /**
     * The picture of [background], or null when it can't be read. The standard scene stands in for an
     * own picture that is missing, such as after a restore that couldn't download it.
     */
    fun scene(background: GarageBackground): Bitmap? = runCatching {
        val own = if (background == GarageBackground.OWN) ownSceneFile()?.let { BitmapFactory.decodeFile(it.path) } else null
        own ?: appContext.assets.open(background.assetPath ?: GarageBackground.DEFAULT.assetPath.orEmpty())
            .use { BitmapFactory.decodeStream(it) }
    }.getOrNull()

    /** Writes the car's pictures and its row, then makes it the car being driven. */
    private suspend fun saveCar(
        art: Bitmap,
        name: String,
        presetKey: String,
        background: GarageBackground
    ): AddResult {
        val id = UUID.randomUUID().toString()
        writePictures(id, art)
        return addRow(id, name, presetKey, background, photoFirst = false)
    }

    private suspend fun addRow(
        id: String,
        name: String,
        presetKey: String,
        background: GarageBackground,
        photoFirst: Boolean
    ): AddResult {
        val isFirstCar = dao.getCars().isEmpty()
        val now = System.currentTimeMillis()
        val car = GarageCarEntity(
            id = id,
            name = cleanName(name),
            createdAtMs = now,
            updatedAtMs = now,
            presetKey = presetKey,
            backgroundKey = background.key,
            photoFirst = photoFirst
        )
        dao.upsertCar(car)
        // Drives from before the Garage count toward the first car.
        if (isFirstCar) dao.adoptDrives(id, beforeMs = now, nowMs = now)
        if (GarageStore.NEW_CAR_BECOMES_MARKER) {
            store.activeCarId = id
            store.markerMode = MapMarkerMode.CAR
        }
        refreshPhotoMarker(id)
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

    /** Whether friends get the real photo of [car]: its card shows it, and the driver turned that on. */
    fun sendsPhoto(car: GarageCarEntity): Boolean =
        car.photoFirst && car.id in store.sharedPhotoCars && photoFile(car.id) != null

    fun setSendsPhoto(carId: String, on: Boolean) {
        store.sharedPhotoCars = if (on) store.sharedPhotoCars + carId else store.sharedPhotoCars - carId
    }

    /** What friends see of [car]. A car with only a real photo gets a stand-in until the photo is shared. */
    fun friendLook(car: GarageCarEntity): FriendLook = when {
        sendsPhoto(car) -> FriendLook(presetKey = "", sendsPhoto = true)
        car.presetKey.isEmpty() && car.photoFirst && !hasChibi(car.id) -> FriendLook(GaragePreset.STAND_IN.key)
        else -> FriendLook(car.presetKey)
    }

    /**
     * The car's own picture made small enough to send to a friend's phone through QR codes, or
     * a sharper one for two linked phones when [sharp]. It is null for a preset car, which every Kudari already has, or one that shares its real photo.
     */
    suspend fun sharePicture(car: GarageCarEntity, sharp: Boolean = false): ByteArray? = withContext(Dispatchers.Default) {
        if (car.presetKey.isNotEmpty() || sendsPhoto(car)) return@withContext null
        val art = loadArt(car.id) ?: return@withContext null
        if (sharp) {
            shrink(art, SHARP_SIZES_PX, FriendCardCode.MAX_LINK_PICTURE_BYTES, SHARP_QUALITIES)
        } else {
            shrink(art, SHARE_SIZES_PX, SHARE_TARGET_BYTES)
        }
    }

    /**
     * A small copy of the driver's own background for [car]'s card, or null when the card shows a
     * built-in scene. It is just the middle, which is all a card has room for. A car that shares its
     * real photo sends that in its place.
     */
    suspend fun shareScene(car: GarageCarEntity, sharp: Boolean = false): ByteArray? = withContext(Dispatchers.Default) {
        if (sendsPhoto(car)) {
            return@withContext loadPhoto(car.id)?.let {
                if (sharp) shrinkSharpScene(it) else shrink(middleOf(it), SHARE_PHOTO_SIZES_PX, FriendCardCode.MAX_SCENE_BYTES)
            }
        }
        if (!store.carCardStyle.sendsOwnScene(car)) return@withContext null
        val scene = ownSceneFile()?.let { BitmapFactory.decodeFile(it.path) } ?: return@withContext null
        if (sharp) shrinkSharpScene(scene) else shrink(middleOf(scene), SHARE_SCENE_SIZES_PX, SHARE_SCENE_BYTES)
    }

    private fun shrinkSharpScene(scene: Bitmap): ByteArray? =
        shrink(middleOf(scene), SHARP_SIZES_PX, FriendCardCode.MAX_LINK_SCENE_BYTES, SHARP_QUALITIES)

    private fun middleOf(scene: Bitmap): Bitmap {
        val width = minOf(scene.width, scene.height * 3 / 2)
        return Bitmap.createBitmap(scene, (scene.width - width) / 2, 0, width, scene.height)
    }

    /** [picture] at the best of [sizesPx] and quality that fits in [maxBytes], or null when none does. */
    private fun shrink(picture: Bitmap, sizesPx: IntArray, maxBytes: Int, qualities: IntArray = SHARE_QUALITIES): ByteArray? {
        for (px in sizesPx) {
            val small = scaleToFit(picture, px)
            for (quality in qualities) {
                @Suppress("DEPRECATION") // WEBP_LOSSY needs Android 11; below quality 100 this is the same.
                val bytes = small.toBytes(Bitmap.CompressFormat.WEBP, quality)
                if (bytes.size in 1..maxBytes) return bytes
            }
        }
        return null
    }

    private fun Bitmap.toBytes(format: Bitmap.CompressFormat, quality: Int): ByteArray =
        ByteArrayOutputStream().also { compress(format, quality, it) }.toByteArray()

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
        val photo = if (car.photoFirst) loadPhoto(car.id) else null
        val art = photo?.let { roundedPhoto(it, it.width, it.height, corner = 48f, border = 0f) }
            ?: loadArt(car.id)
        DriveCardCar(car.name, level, art, isPhoto = photo != null)
    }

    /**
     * The car's card as this driver shares it: the card's own code, then the pieces of its pictures.
     * With [sharp] pictures it is too big for QR codes, and meant for two linked phones.
     */
    suspend fun cardCodes(car: GarageCarEntity, progress: GarageCarProgress, sharp: Boolean = false): List<String> = withContext(Dispatchers.Default) {
        val picture = sharePicture(car, sharp)
        val scene = shareScene(car, sharp)
        val card = FriendCard.of(
            car = car,
            progress = progress,
            driver = store.driverName,
            betaTester = store.betaTester,
            picture = picture?.let { CardPicture(FriendCardCode.checksum(it), it.size) },
            scene = scene?.let { CardPicture(FriendCardCode.checksum(it), it.size) },
            style = store.carCardStyle,
            social = store.social,
            look = friendLook(car)
        )
        listOf(FriendCardCode.encodeCard(card)) + listOfNotNull(picture, scene).flatMap(FriendCardCode::encodePicture)
    }

    // --- Google Drive backup ---

    /** The Garage part of the backup file. XP is not in it: it comes from the drives. */
    suspend fun backupJson(): JSONObject =
        GarageBackup(dao.getCars(), store.activeCarId, store.achievements).toJson()
            .put("driverName", store.driverName)
            .put("ownScene", store.ownSceneId.orEmpty())
            .put("photos", JSONObject(dao.getCars().mapNotNull { car -> photoFile(car.id)?.let { car.id to it.nameWithoutExtension } }.toMap()))
            .put("looks", store.looksJson())
            .put("counts", store.countsJson())
            .put("socialPlatform", store.social?.platform?.name.orEmpty())
            .put("socialHandle", store.social?.handle.orEmpty())
            .put("friends", binder.backupJson())
            .put("crews", crews.backupJson())

    /**
     * The pictures that have to be backed up, by the id they are kept under: own cars, photos of real cars
     * and the own background. Preset cars come with the app.
     */
    suspend fun ownPictures(): Map<String, File> = buildMap {
        dao.getCars().forEach { car ->
            if (car.presetKey.isEmpty()) put(car.id, artFile(car.id))
            photoFile(car.id)?.let { put(photoId(car.id, it.nameWithoutExtension), it) }
        }
        store.ownSceneId?.let { id -> ownSceneFile()?.let { put(id, it) } }
    }.filterValues { it.isFile }

    /**
     * Brings back the cars and achievements from a backup, keeping what is already here.
     * [loadPicture] gets an own picture from the backup, or null when it isn't there; the car
     * then comes back without one, so its name and drives aren't lost.
     */
    suspend fun restore(json: JSONObject?, loadPicture: suspend (id: String) -> ByteArray?) = withContext(Dispatchers.IO) {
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
            val photos = json.optJSONObject("photos")
            for (car in backup.cars) {
                val name = photos?.optString(car.id).orEmpty()
                if (!PHOTO_NAME.matches(name) || photoFile(car.id) != null) continue
                loadPicture(photoId(car.id, name))?.takeIf(::isPicture)?.let { keepPhoto(car.id, name, it) }
                writePhotoMarker(car.id)
            }
            backup.achievements.forEach { (achievement, atMs) -> store.earn(achievement, atMs) }
            if (store.driverName.isEmpty()) store.driverName = json.optString("driverName")
            val sceneId = json.optString("ownScene")
            if (store.ownSceneId == null && GarageBackup.isCarId(sceneId)) {
                loadPicture(sceneId)?.takeIf(::isPicture)?.let { keepOwnScene(sceneId, it) }
            }
            store.restoreLooks(json.optJSONObject("looks"))
            store.restoreCounts(json.optJSONObject("counts"))
            if (store.social == null) {
                store.social = SocialPlatform.fromKey(json.optString("socialPlatform"))
                    ?.let { SocialHandle.read(it, json.optString("socialHandle")) }
            }
            binder.restore(json.optJSONArray("friends"))
            crews.restore(json.optJSONObject("crews"))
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
        if (dao.getCar(id)?.backgroundKey != background.key) store.countUp(GarageCounter.GARAGE_CHANGES)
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
        store.sharedPhotoCars -= id
        if (store.activeCarId == id) store.activeCarId = dao.getCars().lastOrNull()?.id
        GarageMarker.reload(appContext)
    }

    /** Logs a saved drive to another car. Its miles and XP go with it, as both are worked out from the drives. */
    suspend fun setDriveCar(tripId: String, id: String) = withContext(Dispatchers.IO) {
        dao.setDriveCar(tripId, id, System.currentTimeMillis())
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
        // Only fills in the size: it returns null on a phone, so that says nothing about the picture.
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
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
        const val PHOTO_MARKER_FILE = "marker-photo.png"
        private val PHOTO_NAME = Regex("photo-[0-9]{1,16}")
        private const val SCENE_FILE = "scene.jpg"
        private const val SCENE_WIDTH_PX = 1280
        private const val SCENE_HEIGHT_PX = 720
        private const val SCENE_MAX_BYTES = 300_000
        private val SCENE_QUALITIES = listOf(85, 75, 60, 45, 30)
        private const val MAX_SOURCE_PX = 1600
        private const val MAX_ART_PX = 1024
        const val MARKER_PX = 192

        /** Shared pictures get smaller until they fit: about 30 codes, a few seconds to scan. */
        private const val SHARE_TARGET_BYTES = 9_000
        private val SHARE_SIZES_PX = intArrayOf(360, 300, 240, 180, 130, 90)
        private const val SHARE_SCENE_BYTES = 3_000
        private val SHARE_PHOTO_SIZES_PX = intArrayOf(480, 420, 360, 300, 240, 180, 120)
        private val SHARE_SCENE_SIZES_PX = intArrayOf(300, 270, 225, 180, 120, 90)
        private val SHARE_QUALITIES = intArrayOf(80, 60, 40)

        /** For linked phones: as many pixels as a card shows on a sharp screen. */
        private val SHARP_SIZES_PX = intArrayOf(960, 800, 640, 480, 360, 240, 120)
        private val SHARP_QUALITIES = intArrayOf(90, 80, 70)
        private val traces = ConcurrentHashMap<String, Pair<Double, RoadTrace>>()

        /** Goes up each time the driver's own background or a photo of a car changes, so screens showing it read it again. */
        private val pictureChanges = MutableStateFlow(0)
        val pictureRevision: StateFlow<Int> = pictureChanges.asStateFlow()

        /** How to turn a photo upright. Phones save it as the sensor saw it, with a note of the turn. */
        private fun turnOf(photo: InputStream): Matrix = Matrix().apply {
            when (ExifInterface(photo).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
                ExifInterface.ORIENTATION_ROTATE_180 -> setRotate(180f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> setScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> { setRotate(90f); postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_90 -> setRotate(90f)
                ExifInterface.ORIENTATION_TRANSVERSE -> { setRotate(-90f); postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_270 -> setRotate(270f)
            }
        }

        /** What a car's photo is kept under in the Drive backup. */
        private fun photoId(carId: String, name: String): String = "$carId-$name"

        private fun isPicture(bytes: ByteArray): Boolean = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) != null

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

        /** A small framed photo for the map, wide or tall, in the same square as [squareMarker]. */
        private fun photoMarker(photo: Bitmap): Bitmap {
            val short = MARKER_PX * 3 / 4
            val tall = photo.height > photo.width
            return squareMarker(
                roundedPhoto(photo, if (tall) short else MARKER_PX, if (tall) MARKER_PX else short, corner = 28f, border = 7f), MARKER_PX
            )
        }

        /** The middle of [photo] with round corners and a white [border]. */
        private fun roundedPhoto(photo: Bitmap, width: Int, height: Int, corner: Float, border: Float): Bitmap {
            val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val frame = RectF(0f, 0f, width.toFloat(), height.toFloat())
            if (border > 0f) {
                paint.color = Color.WHITE
                canvas.drawRoundRect(frame, corner, corner, paint)
                frame.inset(border, border)
            }
            val scale = max(frame.width() / photo.width, frame.height() / photo.height)
            paint.shader = BitmapShader(photo, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(Matrix().apply {
                    setScale(scale, scale)
                    postTranslate(frame.centerX() - photo.width * scale / 2, frame.centerY() - photo.height * scale / 2)
                })
            }
            canvas.drawRoundRect(frame, corner - border, corner - border, paint)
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

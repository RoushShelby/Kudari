package com.kudari.app.data.garage

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.ExifInterface
import android.net.Uri
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kudari.app.data.KudariDatabase
import com.kudari.app.data.LocalBackupPreferencesStore
import com.kudari.app.data.TripRepository
import com.kudari.app.model.MapStyle
import com.kudari.app.model.RouteLineColor
import com.kudari.app.model.RouteLineStyle
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Garage from adding a car to bringing it back from a backup, with real pictures and a real database. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GarageRepositoryTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, KudariDatabase::class.java)
        .allowMainThreadQueries().build()
    private val trips = TripRepository(context, db.localTripDao(), LocalBackupPreferencesStore(context))
    private val garage = GarageRepository(context, db.garageCarDao())
    private val preset = GaragePreset(GaragePreset.Body.HATCH, GaragePreset.Paint.RED)

    // runTest holds the main thread, so anything the Garage does on it runs in place.
    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() {
        Dispatchers.resetMain()
        db.close()
    }

    private suspend fun drive(miles: Double) = trips.saveTrip(
        userId = null, cloudBackupEnabled = false, title = "Drive", destinationLabel = "",
        distanceMeters = miles * 1609.344, durationSeconds = 600, maxSpeedMph = 30.0, avgSpeedMph = 20.0,
        avgAccelerationMs2 = 0.0, maxAccelerationMs2 = 0.0, speedLimitViolations = 0,
        maxExcessSpeedMph = 0.0, speedingDurationSeconds = 0, mapStyle = MapStyle.MODERN,
        lineStyle = RouteLineStyle.NEON_SOLID, lineColor = RouteLineColor.AMBER,
        trafficSummary = "", speedSamples = emptyList(), routePoints = emptyList(),
        tripId = TripRepository.newTripId()
    ).getOrThrow()

    private suspend fun addPreset(name: String): GarageCarEntity {
        // Times are in whole milliseconds, and a car only adopts drives saved before it.
        Thread.sleep(5)
        val added = garage.addPresetCar(preset, name, GarageBackground.RALLY)
        return (added as GarageRepository.AddResult.Added).car
    }

    @Test fun oldDrivesCountTowardTheFirstCarOnly() = runTest {
        drive(10.0)
        val first = addPreset("First")
        val second = addPreset("Second")
        drive(4.0)
        val progress = garage.observeProgress().first()
        assertEquals(1, progress.getValue(first.id).drives)
        assertEquals(10.0, progress.getValue(first.id).miles, 0.01)
        assertEquals(150L, progress.getValue(first.id).xp.toLong())
        // The newest car is the one being driven, so new drives go to it.
        assertEquals(second.id, garage.store.activeCarId)
        assertEquals(4.0, progress.getValue(second.id).miles, 0.01)
    }

    @Test fun aDriveCanBeMovedToTheCarThatWasReallyDriven() = runTest {
        val first = addPreset("First")
        val second = addPreset("Second")
        val moved = drive(10.0)
        drive(4.0)
        db.localTripDao().markTripsSynced(listOf(moved.id), Long.MAX_VALUE)

        garage.setDriveCar(moved.id, first.id)

        val progress = garage.observeProgress().first()
        assertEquals(10.0, progress.getValue(first.id).miles, 0.01)
        assertEquals(150L, progress.getValue(first.id).xp.toLong())
        assertEquals(4.0, progress.getValue(second.id).miles, 0.01)
        assertEquals(first.id, garage.rewardOf(moved.id)?.vehicleId)
        // The backup has to learn about it, and new drives still go to the car being driven.
        assertEquals(false, db.localTripDao().isTripSynced(moved.id))
        assertEquals(second.id, garage.store.activeCarId)
    }

    @Test fun aRemovedCarLeavesItsDrives() = runTest {
        val car = addPreset("Gone")
        drive(3.0)
        assertTrue(garage.artFile(car.id).isFile)
        garage.deleteCar(car.id)
        assertFalse(garage.artFile(car.id).exists())
        assertNull(garage.store.activeCarId)
        assertEquals("", db.localTripDao().getAllTrips().single().vehicleId)
    }

    // Android's own picture code: the simple stand-in opens pictures that a phone wouldn't.
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test fun anOwnPictureIsCutOutAndThenAdded() = runTest {
        val cut = garage.cutOut(picture(withCar = true)) as GarageRepository.CutResult.Ready
        assertEquals(0, Color.alpha(cut.art.getPixel(0, 0)))
        assertTrue(garage.observeCars().first().isEmpty())
        val added = garage.addOwnCar(cut.art, "Mine", GarageBackground.MINIMAL) as GarageRepository.AddResult.Added
        assertFalse("the screen may still be drawing it", cut.art.isRecycled)
        assertEquals("", added.car.presetKey)
        assertNotNull(BitmapFactory.decodeFile(garage.artFile(added.car.id).path))
        assertNotNull(BitmapFactory.decodeFile(garage.markerFile(added.car.id).path))
        assertEquals(setOf(added.car.id), garage.ownPictures().keys)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun aBlackCarThatIsAlreadyCutOutStaysWhole() = runTest {
        val black = Color.rgb(12, 12, 14)
        val bitmap = Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).drawRect(200f, 200f, 600f, 420f, Paint().apply { color = black })
        val file = File(context.cacheDir, "clear.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val art = (garage.cutOut(Uri.fromFile(file)) as GarageRepository.CutResult.Ready).art
        val pixels = IntArray(art.width * art.height)
        art.getPixels(pixels, 0, art.width, 0, 0, art.width, art.height)
        assertEquals(400 * 220, pixels.count { it == black })
        assertEquals(pixels.size - 400 * 220, pixels.count { Color.alpha(it) == 0 })
    }

    @Test fun aPictureWithoutACarIsTurnedDown() = runTest {
        assertFalse(garage.cutOut(picture(withCar = false)) is GarageRepository.CutResult.Ready)
        val missing = Uri.fromFile(File(context.cacheDir, "missing.png"))
        assertEquals(GarageRepository.CutResult.CouldNotRead, garage.cutOut(missing))
    }

    @Test fun theGarageComesBackOnANewPhone() = runTest {
        val cut = garage.cutOut(picture(withCar = true)) as GarageRepository.CutResult.Ready
        val own = (garage.addOwnCar(cut.art, "Mine", GarageBackground.MINIMAL) as GarageRepository.AddResult.Added).car
        val ready = addPreset("Hatch")
        garage.setActiveCar(own.id)
        garage.store.earn(GarageAchievement.BETA_TESTER, 5_000L)
        val json = garage.backupJson()
        val png = garage.artFile(own.id).readBytes()

        garage.deleteCar(own.id)
        garage.deleteCar(ready.id)
        context.getSharedPreferences(GarageStore.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        val asked = mutableListOf<String>()
        garage.restore(json) { id -> asked += id; png }

        assertEquals(listOf(own, ready).map { it.id }.toSet(), garage.observeCars().first().map { it.id }.toSet())
        assertEquals("only own pictures are downloaded", listOf(own.id), asked)
        assertTrue(garage.artFile(own.id).isFile)
        assertTrue(garage.artFile(ready.id).isFile)
        assertEquals(own.id, garage.store.activeCarId)
        assertEquals(mapOf(GarageAchievement.BETA_TESTER to 5_000L), garage.store.achievements)
    }

    @Test fun anOwnBackgroundIsCroppedReplacedAndBackedUp() = runTest {
        assertNotNull("a built-in scene stands in until there is one", garage.scene(GarageBackground.OWN))
        assertNull(garage.ownSceneFile())
        val photo = garage.loadScenePicture(picture(withCar = true))!!
        assertTrue(garage.saveOwnScene(photo, SceneCrop()))
        val first = garage.ownSceneFile()!!
        val scene = garage.scene(GarageBackground.OWN)!!
        assertEquals("every picture is kept at one size", 1280 to 720, scene.width to scene.height)

        assertTrue(garage.saveOwnScene(photo, SceneCrop(zoom = 2f)))
        assertFalse("only the newest is kept", first.exists())
        assertEquals(1280, garage.scene(GarageBackground.OWN)!!.width)

        val id = garage.ownPictures().keys.single()
        val bytes = garage.ownSceneFile()!!.readBytes()
        val json = garage.backupJson()
        garage.ownSceneFile()!!.delete()
        context.getSharedPreferences(GarageStore.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        garage.restore(json) { null }
        assertNull("nothing to bring back", garage.store.ownSceneId)
        garage.restore(json) { asked -> bytes.takeIf { asked == id } }
        assertEquals(1280, garage.scene(GarageBackground.OWN)!!.width)
    }

    @Test fun aPhotoOfTheRealCarIsKeptWithItsCar() = runTest {
        val car = addPreset("Hatch")
        val photo = garage.loadScenePicture(picture(withCar = true))!!
        assertTrue(garage.savePhoto(car.id, photo, SceneCrop()))
        val first = garage.photoFile(car.id)!!
        Thread.sleep(5)
        assertTrue(garage.savePhoto(car.id, photo, SceneCrop(zoom = 2f)))
        assertFalse("only the newest is kept", first.exists())

        val bytes = garage.photoFile(car.id)!!.readBytes()
        val id = garage.ownPictures().keys.single()
        assertTrue("fits the backup's file names", GarageBackup.isCarId(id))
        val json = garage.backupJson()
        garage.deleteCar(car.id)
        assertNull("goes with its car", garage.photoFile(car.id))
        garage.restore(json) { asked -> bytes.takeIf { asked == id } }
        assertArrayEquals(bytes, garage.photoFile(car.id)!!.readBytes())
        garage.removePhoto(car.id)
        assertNull(garage.photoFile(car.id))
    }

    // Android's own drawing code, or the pictures wouldn't really be scaled and compressed.
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test fun aBusyBackgroundStaysUnderItsLimits() = runTest {
        val random = java.util.Random(4)
        val busy = Bitmap.createBitmap(1600, 900, Bitmap.Config.ARGB_8888)
        val colors = IntArray(1600 * 900) { Color.rgb(random.nextInt(256), random.nextInt(256), random.nextInt(256)) }
        busy.setPixels(colors, 0, 1600, 0, 0, 1600, 900)
        assertTrue(garage.saveOwnScene(busy, SceneCrop()))
        // Pure noise is the hardest picture there is to compress.
        assertTrue(garage.ownSceneFile()!!.length() <= 300_000)

        assertTrue(garage.saveOwnScene(garage.loadScenePicture(picture(withCar = true))!!, SceneCrop()))
        assertTrue(garage.ownSceneFile()!!.length() < 300_000)
        val car = GarageCarEntity("mine", "Mine", 1, 1, preset.key, GarageBackground.OWN.key)
        val small = garage.shareScene(car)!!
        assertTrue(small.size <= FriendCardCode.MAX_SCENE_BYTES)
        val image = BitmapFactory.decodeByteArray(small, 0, small.size)
        assertEquals(1.5f, image.width.toFloat() / image.height, 0.02f)
        assertNull(garage.shareScene(car.copy(backgroundKey = "rally")))
        garage.store.carCardStyle = CarCardStyle(scene = GarageBackground.RALLY)
        assertNull(garage.shareScene(car))
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun aCarCanShowItsRealPhotoInsteadOfAChibiOne() = runTest {
        garage.store.markerMode = MapMarkerMode.BADGE
        val photo = Bitmap.createBitmap(1200, 900, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(30, 90, 60)) }
        val added = (garage.addPhotoCar(photo, SceneCrop(), "Mine") as GarageRepository.AddResult.Added).car
        assertTrue(added.photoFirst)
        assertEquals(added.id, garage.store.activeCarId)
        assertNotNull(garage.photoFile(added.id))
        assertTrue("on the map", (GarageMarker.state.value as MapCar.Badge).isPhoto)
        assertTrue("on drive cards", garage.carForDrive("")!!.isPhoto)

        // Friends don't get the photo until the driver turns that on.
        assertEquals(FriendLook(GaragePreset.STAND_IN.key), garage.friendLook(added))
        assertNull(garage.sharePicture(added))
        assertFalse("no chibi picture yet", garage.hasChibi(added.id))
        assertNull(garage.shareScene(added))
        garage.setSendsPhoto(added.id, true)
        assertEquals(FriendLook("", sendsPhoto = true), garage.friendLook(added))
        assertTrue(garage.shareScene(added)!!.size in 1..FriendCardCode.MAX_SCENE_BYTES)
        assertNull(garage.sharePicture(added))
        assertTrue(garage.savePhoto(added.id, photo, SceneCrop()))
        assertFalse("a new photo asks again", garage.sendsPhoto(added))

        // It can get a chibi picture later, and go back and forth.
        val files = garage.artFile(added.id).parentFile!!.list()!!.map { it.replace(Regex("[0-9]+"), "#") }.sorted()
        assertEquals(listOf("photo-#.jpg"), files)
        assertFalse(garage.hasChibi(added.id))
        assertTrue(garage.setChibi(added.id, preset, null))
        val chibi = garage.observeCars().first().single()
        assertFalse(chibi.photoFirst)
        assertEquals(preset.key, chibi.presetKey)
        assertFalse((GarageMarker.state.value as MapCar.Badge).isPhoto)
        garage.setPhotoFirst(added.id, true)
        assertTrue((GarageMarker.state.value as MapCar.Badge).isPhoto)
        val both = garage.observeCars().first().single()
        assertEquals("friends see its own chibi car", FriendLook(preset.key), garage.friendLook(both))
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun theMapShowsAToyCarABadgeOrTheArrow() = runTest {
        val red = GaragePreset(GaragePreset.Body.HATCH, GaragePreset.Paint.RED)
        garage.addPresetCar(red, "", GarageBackground.RALLY)
        assertEquals(MapMarkerMode.TOY, garage.store.markerMode)
        val sheet = (GarageMarker.state.value as MapCar.Toy).sheet.asAndroidBitmap()
        assertEquals(0, sheet.width % ToySheet.COLUMNS)
        assertEquals(sheet.width / ToySheet.COLUMNS, sheet.height / ToySheet.ROWS)
        // The roof, seen from straight above.
        val cell = sheet.width / ToySheet.COLUMNS
        val roof = sheet.getPixel(
            ToySheet.FLAT_INDEX % ToySheet.COLUMNS * cell + cell / 2, ToySheet.FLAT_INDEX / ToySheet.COLUMNS * cell + cell / 2
        )
        assertTrue("red roof", Color.red(roof) > 120 && Color.red(roof) > 1.5 * Color.blue(roof))

        garage.setMarkerMode(MapMarkerMode.BADGE)
        val face = (GarageMarker.state.value as MapCar.Badge).face.asAndroidBitmap()
        assertEquals("clear corner", 0, Color.alpha(face.getPixel(2, 2)))
        assertEquals(255, Color.alpha(face.getPixel(face.width / 2, face.height / 2)))
        garage.addPresetCar(red, "", GarageBackground.RALLY)
        assertEquals("another car keeps the choice", MapMarkerMode.BADGE, garage.store.markerMode)

        garage.setMarkerMode(MapMarkerMode.ARROW)
        assertNull(GarageMarker.state.value)
    }

    @Test fun aPhotoIsWideOrTall() = runTest {
        val square = Bitmap.createBitmap(900, 900, Bitmap.Config.ARGB_8888)
        val car = (garage.addPhotoCar(square, SceneCrop(tall = true), "Mine") as GarageRepository.AddResult.Added).car
        fun size() = BitmapFactory.decodeFile(garage.photoFile(car.id)!!.path).let { it.width to it.height }
        assertEquals(720 to 1280, size())
        val card = garage.carForDrive("")!!.art!!
        assertEquals("the drive card shows it whole", 720 to 1280, card.width to card.height)
        assertTrue(garage.savePhoto(car.id, square, SceneCrop()))
        assertEquals(1280 to 720, size())
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun aPhotoCarComesBackFromTheBackup() = runTest {
        garage.store.markerMode = MapMarkerMode.BADGE
        val photo = Bitmap.createBitmap(1200, 900, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(30, 90, 60)) }
        val car = (garage.addPhotoCar(photo, SceneCrop(), "Mine") as GarageRepository.AddResult.Added).car
        val json = garage.backupJson()
        val pictures = garage.ownPictures().mapValues { it.value.readBytes() }
        assertEquals(1, pictures.size)
        garage.deleteCar(car.id)
        garage.restore(json) { pictures[it] }
        assertTrue(garage.observeCars().first().single().photoFirst)
        assertNotNull(garage.photoFile(car.id))
        assertTrue((GarageMarker.state.value as MapCar.Badge).isPhoto)
        assertFalse("sharing stays off", garage.sendsPhoto(car))
    }

    @Test fun aSidewaysPhotoIsTurnedAndItsLocationIsNotKept() = runTest {
        val file = File(context.cacheDir, "sideways.jpg")
        file.outputStream().use {
            Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it)
        }
        ExifInterface(file.path).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            setAttribute(ExifInterface.TAG_GPS_LATITUDE, "30/1,15/1,0/1")
            setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
            saveAttributes()
        }
        assertNotNull(ExifInterface(file.path).getAttribute(ExifInterface.TAG_GPS_LATITUDE))
        val photo = garage.loadScenePicture(Uri.fromFile(file))!!
        assertEquals(600 to 800, photo.width to photo.height)
        assertTrue(garage.saveOwnScene(photo, SceneCrop()))
        assertNull(ExifInterface(garage.ownSceneFile()!!.path).getAttribute(ExifInterface.TAG_GPS_LATITUDE))
    }

    @Test fun geminiGetsACopyOfThePhotoAndThePromptIsCopied() = runTest {
        assertTrue(GeminiHandoff.open(context, picture(withCar = true), "2015 Subaru WRX"))
        val sent = shadowOf(context as android.app.Application).nextStartedActivity
        assertEquals(Intent.ACTION_SEND, sent.action)
        assertEquals(GeminiHandoff.GEMINI_PACKAGE, sent.`package`)
        assertNotEquals(0, sent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val clip = context.getSystemService(ClipboardManager::class.java).primaryClip
        assertEquals(GeminiHandoff.prompt("2015 Subaru WRX"), clip?.getItemAt(0)?.text.toString())
        assertNotNull(BitmapFactory.decodeFile(File(context.cacheDir, "shared/garage-photo.jpg").path))
    }

    @Test fun onlySharedPicturesReachTheGarage() {
        fun share(uri: String, type: String) = IncomingCarPicture.offer(
            Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, Uri.parse(uri))
        )
        IncomingCarPicture.offer(Intent(Intent.ACTION_MAIN))
        share("content://other.app/notes", "text/plain")
        share("file:///data/data/com.kudari.app/databases/x", "image/png")
        assertNull(IncomingCarPicture.take())
        share("content://other.app/car", "image/png")
        assertEquals(Uri.parse("content://other.app/car"), IncomingCarPicture.take())
        assertNull("used once", IncomingCarPicture.take())
        IncomingCarPicture.offer(
            Intent(Intent.ACTION_SEND).setType("image/png")
                .putExtra(Intent.EXTRA_STREAM, Uri.parse("content://other.app/car"))
                .addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)
        )
        assertNull("an old share from recents", IncomingCarPicture.take())
    }

    /** A plain blue studio picture, with a red block for a car or without one. */
    private fun picture(withCar: Boolean): Uri {
        val bitmap = Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.rgb(120, 180, 230))
        if (withCar) {
            val paint = Paint().apply { color = Color.rgb(190, 30, 30) }
            Canvas(bitmap).drawRect(200f, 200f, 600f, 420f, paint)
        }
        val file = File(context.cacheDir, "picture.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return Uri.fromFile(file)
    }
}

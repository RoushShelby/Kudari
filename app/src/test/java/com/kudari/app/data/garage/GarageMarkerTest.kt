package com.kudari.app.data.garage

import android.content.Context
import android.graphics.Bitmap
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kudari.app.data.KudariDatabase
import java.io.File
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GarageMarkerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, KudariDatabase::class.java).allowMainThreadQueries().build()

    @After fun close() = db.close()

    /** Noise, so a big one really takes long to read. */
    private suspend fun carWithPicture(id: String, side: Int, photo: Boolean) {
        db.garageCarDao().upsertCar(GarageCarEntity(id, id, 1, 1, photoFirst = photo))
        val dir = File(File(context.filesDir, GarageRepository.GARAGE_DIR), id).apply { mkdirs() }
        val random = Random(side)
        val pixels = IntArray(side * side) { random.nextInt() or (0xFF shl 24) }
        val picture = Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888)
        val file = File(dir, if (photo) "photo-1.jpg" else GarageRepository.MARKER_FILE)
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun theCarPickedLastIsOnTheMapEvenWhenTheOneBeforeLoadsSlowly() = runBlocking<Unit> {
        carWithPicture("slow-car", 3000, photo = false)
        carWithPicture("quick-car", 16, photo = true)
        val store = GarageStore(context).apply { markerMode = MapMarkerMode.BADGE }

        store.activeCarId = "slow-car"
        val first = launch(Dispatchers.Default) { GarageMarker.reload(context, db.garageCarDao()) }
        delay(60) // The first load has read which car it is for.
        store.activeCarId = "quick-car"
        GarageMarker.reload(context, db.garageCarDao())
        first.join()

        assertTrue("the quick car's photo", (GarageMarker.state.value as MapCar.Badge).isPhoto)
    }
}

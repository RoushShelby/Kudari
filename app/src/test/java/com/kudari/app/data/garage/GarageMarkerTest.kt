package com.kudari.app.data.garage

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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

    /** Noise, so a big one really takes long to read. */
    private fun carWithPicture(id: String, side: Int) {
        val dir = File(File(context.filesDir, GarageRepository.GARAGE_DIR), id).apply { mkdirs() }
        val random = Random(side)
        val pixels = IntArray(side * side) { random.nextInt() or (0xFF shl 24) }
        val picture = Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888)
        File(dir, GarageRepository.MARKER_FILE).outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun theCarPickedLastIsOnTheMapEvenWhenTheOneBeforeLoadsSlowly() = runBlocking {
        carWithPicture("slow-car", 3000)
        carWithPicture("quick-car", 16)
        val store = GarageStore(context).apply { markerMode = MapMarkerMode.CAR }

        store.activeCarId = "slow-car"
        val first = launch(Dispatchers.Default) { GarageMarker.reload(context) }
        delay(60) // The first load has read which car it is for.
        store.activeCarId = "quick-car"
        GarageMarker.reload(context)
        first.join()

        assertEquals(16, GarageMarker.state.value!!.image.width)
    }
}

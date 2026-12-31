package com.kudari.app.auto

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.test.core.app.ApplicationProvider
import com.kudari.app.data.garage.GarageMarker
import com.kudari.app.data.garage.GarageRepository
import com.kudari.app.data.garage.GarageStore
import com.kudari.app.data.garage.MapMarkerMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The phone already shades the Garage car when it loads it, so the car screen must not do it again. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CarMarkerOnceTest {
    @Test
    fun theCarScreenUsesThePhonesShadedCarAsItIs() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        val dir = File(File(context.filesDir, GarageRepository.GARAGE_DIR), "test-car").apply { mkdirs() }
        val art = context.assets.open("garage/presets/coupe-yellow.webp").use { BitmapFactory.decodeStream(it) }
        File(dir, GarageRepository.MARKER_FILE).outputStream().use { art.compress(Bitmap.CompressFormat.PNG, 100, it) }
        GarageStore(context).apply {
            activeCarId = "test-car"
            markerMode = MapMarkerMode.CAR
        }
        GarageMarker.reload(context)

        val phone = GarageMarker.state.value!!
        assertNotNull(phone.footing)
        assertNotNull(phone.shadow)
        assertSame(phone, CarMarker.grounded(phone))
    }
}

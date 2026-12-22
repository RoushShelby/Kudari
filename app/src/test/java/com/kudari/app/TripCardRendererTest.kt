package com.kudari.app

import android.graphics.Bitmap
import android.graphics.Color
import com.kudari.app.data.garage.CardFinish
import com.kudari.app.data.garage.CardScheme
import com.kudari.app.data.garage.DriveCardBackground
import com.kudari.app.data.garage.DriveCardCar
import com.kudari.app.data.garage.DriveCardLook
import com.kudari.app.data.garage.DriveStat
import com.kudari.app.data.garage.ShareCardStyle
import com.kudari.app.model.DriveTrip
import com.kudari.app.ui.components.TripCardRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TripCardRendererTest {
    private val trip = DriveTrip(
        id = "t", title = "A drive with a name that is far too long to fit on one line of the card",
        distanceMeters = 67_700.0, durationSeconds = 3_725, maxSpeedMph = 81.0, avgSpeedMph = 52.0,
        routePoints = List(40) { mapOf("lat" to 30.0 + it * 0.002, "lng" to -97.0 + (it % 7) * 0.003, "speedMph" to it * 2.0) }
    )
    private val art = Bitmap.createBitmap(300, 180, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }

    private fun draw(look: DriveCardLook, dark: Boolean = true, level: Int = 1) =
        TripCardRenderer.render(trip, look, dark, false, DriveCardCar("Coupe", level, art), art, "Instagram @someone")

    @Test fun everyLayoutDrawsWithAnyNumberOfStats() {
        for (style in ShareCardStyle.entries) for (count in 0..DriveStat.entries.size) for (route in listOf(true, false)) {
            val look = DriveCardLook(
                style = style, stats = mapOf(style to DriveStat.entries.take(count)),
                showRoute = route, showCar = count % 2 == 0, showHandle = true
            )
            assertEquals(TripCardRenderer.WIDTH, draw(look).width)
        }
    }

    @Test fun everyBackgroundAndColorDraws() {
        val plain = draw(DriveCardLook())
        for (background in DriveCardBackground.entries.drop(1)) for (dark in listOf(true, false)) {
            assertFalse(background.key, plain.sameAs(draw(DriveCardLook(background = background), dark)))
        }
        for (scheme in CardScheme.entries.drop(1)) assertFalse(scheme.key, plain.sameAs(draw(DriveCardLook(scheme = scheme))))
    }

    @Test fun aFinishShowsOnlyOnceItIsUnlocked() {
        val plain = draw(DriveCardLook())
        for (dark in listOf(true, false)) for (finish in listOf(CardFinish.FOIL, CardFinish.HOLO)) {
            val look = DriveCardLook(finish = finish)
            assertFalse(draw(DriveCardLook(), dark).sameAs(draw(look, dark, finish.fromLevel)))
        }
        assertTrue(plain.sameAs(draw(DriveCardLook(finish = CardFinish.HOLO), level = 1)))
    }
}

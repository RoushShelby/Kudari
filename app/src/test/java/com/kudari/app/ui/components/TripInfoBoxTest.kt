package com.kudari.app.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import com.kudari.app.ui.theme.AppUiStyle
import com.kudari.app.ui.theme.KudariTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The time, distance and arrival in the trip box are never cut off or covered. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TripInfoBoxTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private data class Case(val maxWidth: Int, val textScale: Float, val style: AppUiStyle, val time: String, val distance: String, val arrival: String)

    // The box's widest size in DriveMapScreen: Moto E4, S25 Ultra, and any phone sideways.
    private val widths = listOf(196, 216, 340)
    private val trips = listOf(
        Triple("11 min", "3.5 mi", "5:31 PM"),
        Triple("1 hr 25 min", "128.4 mi", "12:48 PM"),
        Triple("12 hr 48 min", "1284 km", "10:28 AM")
    )

    @Test fun nothingIsCutOff() {
        var case by mutableStateOf(Case(216, 1f, AppUiStyle.RALLY, "1 min", "50 ft", "1:00 PM"))
        compose.setContent { Show(case) }
        for (style in AppUiStyle.entries) for (width in widths) for (scale in listOf(1f, 1.3f, 2f)) for ((time, distance, arrival) in trips) {
            case = Case(width, scale, style, time, distance, arrival)
            compose.waitForIdle()
            val box = compose.onNodeWithTag("trip_info_box").getUnclippedBoundsInRoot()
            assertTrue("$case is ${box.right - box.left} wide", box.right - box.left <= width.dp + 0.5.dp)
            val parts = listOf("trip_time_left", "trip_distance_left", "trip_arrival", "voice_directions_mute", "end_navigation_button")
                .associateWith { compose.onNodeWithTag(it).getUnclippedBoundsInRoot() }
            parts.forEach { (tag, part) ->
                assertTrue("$tag sticks out: $case", part.left >= box.left && part.right <= box.right && part.top >= box.top && part.bottom <= box.bottom)
                assertEquals("$tag is cut off: $case", part, compose.onNodeWithTag(tag).getBoundsInRoot())
            }
            val all = parts.entries.toList()
            for (i in all.indices) for (j in i + 1 until all.size) {
                assertTrue("${all[i].key} covers ${all[j].key}: $case", !overlap(all[i].value, all[j].value))
            }
        }
    }

    @Test fun pictures() {
        compose.setContent {
            Column {
                for (style in AppUiStyle.entries) for (width in widths) for (trip in trips.take(2)) {
                    Box(Modifier.padding(3.dp)) { Show(Case(width, 1f, style, trip.first, trip.second, trip.third)) }
                }
            }
        }
        compose.waitForIdle()
        shot("normal")
    }

    @Test fun picturesLarge() {
        compose.setContent {
            Column {
                for (width in widths) for (trip in trips.take(2)) {
                    Box(Modifier.padding(3.dp)) { Show(Case(width, 1.3f, AppUiStyle.RALLY, trip.first, trip.second, trip.third)) }
                }
            }
        }
        compose.waitForIdle()
        shot("large")
    }

    private fun shot(name: String) = compose.runOnUiThread {
        val view = compose.activity.window.decorView
        val picture = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(picture))
        val file = java.io.File("build/ui-shots/$name.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { picture.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun overlap(a: DpRect, b: DpRect) =
        a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom

    @androidx.compose.runtime.Composable
    private fun Show(case: Case) = KudariTheme(darkTheme = true, uiStyle = case.style) {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, case.textScale)) {
            TripInfoBox(
                timeLeft = case.time,
                distanceLeft = case.distance,
                arrival = case.arrival,
                onEndNavigation = {},
                voice = TripBoxVoice(Icons.Rounded.Close, "Voice") {},
                modifier = Modifier.widthIn(max = case.maxWidth.dp)
            )
        }
    }
}

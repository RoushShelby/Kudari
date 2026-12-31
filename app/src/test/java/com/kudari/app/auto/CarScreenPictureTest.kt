package com.kudari.app.auto

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Region
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ApplicationProvider
import com.kudari.app.data.garage.MarkerPicture
import com.kudari.app.model.CongestionLevel
import com.kudari.app.model.DestinationSuggestion
import com.kudari.app.model.GeoPointData
import com.kudari.app.model.MapPoiItem
import com.kudari.app.model.MapStyle
import com.kudari.app.model.OsmRoadMarker
import com.kudari.app.model.PoiCategory
import com.kudari.app.model.RecordingState
import com.kudari.app.model.RoadReportType
import com.kudari.app.model.RouteLineStyle
import com.kudari.app.model.RouteOption
import com.kudari.app.navigation.PaceDirection
import com.kudari.app.navigation.PaceNote
import com.kudari.app.navigation.PaceNoteGrade
import com.kudari.app.navigation.PaceNoteGuidance
import com.kudari.app.navigation.RoadControlType
import com.kudari.app.navigation.RouteControl
import com.kudari.app.ui.theme.AppThemeSettings
import com.kudari.app.ui.theme.AppUiStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Draws the car screen's own parts for real. The pictures land in build/reports/car-screen to look at. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CarScreenPictureTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val density = 2f
    private val width = 1600
    private val height = 960
    private val safe = Rect(0, 0, width, height)

    // Made up: a straight road north through nowhere.
    private val car = GeoPointData(40.0, -100.0, 42.0, 40f, 0L)
    private val road = List(30) { GeoPointData(40.0 + it * 0.0002, -100.0 + it * 0.0001, 40.0, 40f, it.toLong()) }
    private val snap = AutoTelemetrySnapshot(
        currentLocation = car,
        recordingState = RecordingState.RECORDING,
        currentSpeedMph = 42.0,
        activeSpeedLimitMph = 45,
        speedLimitFromRoadTag = true,
        distanceMeters = 9_800.0,
        elapsedSeconds = 754,
        mapStyle = MapStyle.RALLY,
        trackedPath = road.map { it.copy(lat = 80.0 - it.lat, lng = -200.0 - it.lng) }.reversed(),
        lineStyle = RouteLineStyle.NEON_SOLID,
        activeRoute = RouteOption("r", "Route", 5_000.0, 400, 0, CongestionLevel.CLEAR, road, true, "test"),
        selectedDestination = DestinationSuggestion("End", "End", road.last().lat, road.last().lng),
        routeControls = listOf(
            RouteControl(RoadControlType.TRAFFIC_LIGHT, road[8].lat, road[8].lng, 200.0),
            RouteControl(RoadControlType.STOP_SIGN, road[14].lat, road[14].lng, 400.0)
        ),
        osmMarkers = listOf(OsmRoadMarker("c", RoadReportType.entries.first(), "Alert", 40.0010, -99.9985)),
        upcomingSpeedLimitMph = 35
    )
    private val places = listOf(
        MapPoiItem("1", "Corner Diner", PoiCategory.FOOD_DRINK, 40.0012, -100.0032),
        MapPoiItem("2", "Beside the car", PoiCategory.FOOD_DRINK, 40.0, -100.0)
    )

    private fun look(style: AppUiStyle, dark: Boolean) = CarLook(context, AppThemeSettings(uiStyle = style), dark)

    private fun marker(): MarkerPicture {
        val art = context.assets.open("garage/presets/coupe-yellow.webp").use { BitmapFactory.decodeStream(it) }
        return CarMarker.grounded(MarkerPicture(art.asImageBitmap(), isPhoto = false))
    }

    private fun projection() = FlatCarProjection(40.0, -100.0, 16.6, density, width * 0.6f, height * 0.65f)

    private fun picture(name: String, look: CarLook, snap: AutoTelemetrySnapshot, marker: MarkerPicture?): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(snap.mapStyle.resolveVectorTheme(look.dark)!!.ground.toArgb())
        val hud = CarHud()
        hud.layout(safe, density, look, snap)
        CarMapOverlay().draw(canvas, width, height, density, projection(), look, snap, car, marker, places, hud.taken.toList(), 0.5f)
        hud.draw(canvas, safe, density, look, snap)
        val dir = File("build/reports/car-screen").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return bitmap
    }

    @Test
    fun theCarStandsOnTheRoadWithItsShadow() {
        val marker = marker()
        assertNotNull(marker.footing)
        assertNotNull(marker.shadow)
        for (style in AppUiStyle.entries) for (dark in listOf(true, false)) {
            val with = picture("${style.name}-${if (dark) "dark" else "light"}", look(style, dark), snap, marker)
            val without = picture("${style.name}-${if (dark) "dark" else "light"}-dot", look(style, dark), snap, null)
            assertFalse(with.sameAs(without))
        }
        picture("rally-speeding", look(AppUiStyle.RALLY, true), snap.copy(speedViolationActive = true, currentSpeedMph = 104.0, isTestDrive = true, paceNote = guidance()), marker)
    }

    @Test
    fun cornersKeepOnlyWhatFitsAndNeverOverlap() {
        val hud = CarHud()
        val look = look(AppUiStyle.RALLY, true)
        for (w in listOf(1600, 900, 640, 480)) for (speed in listOf(5.0, 42.0, 123.0)) {
            hud.layout(Rect(100, 50, 100 + w, 900), density, look, snap.copy(currentSpeedMph = speed))
            val boxes = hud.taken
            assertTrue(boxes.size >= 4)
            for (i in boxes.indices) for (j in 0 until i) {
                assertFalse("$w: ${boxes[i]} on ${boxes[j]}", RectF.intersects(boxes[i], boxes[j]))
            }
        }
    }

    @Test
    fun rallyCardsAreCutLikeOnThePhoneAndMinimalOnesAreRound() {
        fun covers(style: AppUiStyle, x: Int, y: Int): Boolean {
            val path = Path()
            look(style, true).card(path, RectF(0f, 0f, 200f, 200f), 12f, density)
            val region = Region().apply { setPath(path, Region(0, 0, 200, 200)) }
            return region.contains(x, y)
        }
        // The top-right cut goes straight across 12 dp; the top-left one is small.
        assertFalse(covers(AppUiStyle.RALLY, 190, 10))
        assertTrue(covers(AppUiStyle.RALLY, 10, 10))
        assertFalse(covers(AppUiStyle.RALLY, 10, 190))
        assertTrue(covers(AppUiStyle.RALLY, 190, 190))
        assertTrue(covers(AppUiStyle.MINIMAL, 190, 10))
        assertFalse(covers(AppUiStyle.MINIMAL, 199, 0))
    }

    private fun guidance(offRoute: Boolean = false) = PaceNoteGuidance(
        note = PaceNote(PaceNoteGrade.SQUARE, PaceDirection.RIGHT, 90),
        distanceToTurnMeters = 200.0,
        roadName = "Main Street",
        remainingMeters = 4_000.0,
        offRoute = offRoute
    )

    @Test
    fun theDriveCardMakesRoomForTheArrivalCard() {
        val states = listOf(
            snap,
            snap.copy(paceNote = guidance()),
            snap.copy(paceNote = guidance(offRoute = true)),
            snap.copy(paceNote = guidance(), rerouting = true),
            snap.copy(recordingState = RecordingState.IDLE),
            snap.copy(recordingState = RecordingState.IDLE, activeRoute = null)
        )
        for (state in states) {
            assertEquals(CarTripBuilder.templateDestinationEstimate(state) != null, CarHud.hasArrivalCard(state))
        }
        assertEquals("RECORDING", CarHud.tripTitle(states[0]))
        assertNull(CarHud.tripTitle(states[1]))
        assertEquals("TEST DRIVE", CarHud.tripTitle(states[1].copy(isTestDrive = true)))
        assertNull(CarHud.tripTitle(states[5]))
    }

    @Test
    fun theTurnCardShowsThePhonesSign() {
        val dir = File("build/reports/car-screen").apply { mkdirs() }
        for (grade in PaceNoteGrade.entries) {
            val sign = CarTurnSign.of(PaceNote(grade, PaceDirection.RIGHT, 60))
            assertNotNull(grade.name, sign)
            assertTrue(Color.alpha(sign!!.getPixel(64, 20)) > 0)
            File(dir, "turn-${grade.name}.png").outputStream().use { sign.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}

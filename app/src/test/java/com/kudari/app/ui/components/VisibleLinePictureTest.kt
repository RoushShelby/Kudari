package com.kudari.app.ui.components

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.kudari.app.model.GeoPointData
import com.kudari.app.model.RouteLineStyle
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Leaving out what is off screen must not change the picture, in any line style. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VisibleLinePictureTest {
    private val width = 270
    private val height = 480

    private fun picture(camera: MapCameraState, line: List<GeoPointData>, style: RouteLineStyle): IntArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val points = line.map { p ->
            val at = camera.flatToScreen(p.lat, p.lng, width.toFloat(), height.toFloat())
            Offset(at.x, at.y) to p.speedMph
        }
        CanvasDrawScope().draw(
            Density(1f), LayoutDirection.Ltr, Canvas(bitmap.asImageBitmap()), Size(width.toFloat(), height.toFloat())
        ) {
            drawRect(Color.Black)
            drawInterchangeableRouteLine(points, style, Color.Cyan, strokeWidthPx = 6f, speedLimitMph = 45.0)
        }
        return IntArray(width * height).also { bitmap.getPixels(it, 0, width, 0, 0, width, height) }
    }

    private fun differentPixels(a: IntArray, b: IntArray): Int = a.indices.count { i ->
        listOf(0, 8, 16).any { abs((a[i] shr it and 0xFF) - (b[i] shr it and 0xFF)) > 3 }
    }

    /**
     * The drawing library smooths a line's edges in one of two ways, picked by how many points the
     * line has, so a few pixels along the edges may differ. A missing piece of line is far more.
     */
    private val allowed = width * height / 500

    @Test
    fun thePictureStaysTheSame() {
        val random = Random(11)
        // A winding road that leaves the screen and comes back over itself.
        val road = List(1500) { i ->
            val a = i * 0.021
            GeoPointData(
                lat = 30.0 + 0.012 * sin(a) + random.nextDouble(-0.00004, 0.00004),
                lng = -97.0 + 0.012 * cos(a * 1.37) + random.nextDouble(-0.00004, 0.00004),
                speedMph = 30.0 + 40.0 * abs(sin(a * 5))
            )
        }
        var drawn = 0
        for (turn in listOf(0.0, 35.0, 200.0)) for (style in RouteLineStyle.entries) for (spot in 0 until 3) {
            val middle = road[300 + spot * 400]
            val camera = MapCameraState(middle.lat, middle.lng, 16.5).apply { bearingDeg = turn }
            val w = width.toFloat()
            val h = height.toFloat()
            val box = GroundBox.around(
                listOf(-24f to -24f, w + 24f to -24f, -24f to h + 24f, w + 24f to h + 24f)
                    .map { (x, y) -> camera.screenToLatLng(x, y, w, h) }
            )
            val dashed = style == RouteLineStyle.DASHED_TACTICAL || style == RouteLineStyle.DOTTED_PULSE
            val short = if (dashed) VisibleLine.withoutEnd(road, box) else VisibleLine.of(road, box)
            assertTrue("$style kept ${short.size} of ${road.size}", short.size < road.size)
            val whole = picture(camera, road, style)
            if (whole.any { it and 0xFFFFFF != 0 }) drawn++
            val different = differentPixels(whole, picture(camera, short, style))
            assertTrue("$style turned $turn at $spot: $different pixels differ", different <= allowed)
        }
        assertTrue("The road was on screen", drawn == 3 * 3 * RouteLineStyle.entries.size)

        // The comparison would notice a short piece gone from the middle of the screen.
        val camera = MapCameraState(road[700].lat, road[700].lng, 16.5)
        val broken = road.take(697) + road.drop(703)
        val gone = differentPixels(
            picture(camera, road, RouteLineStyle.NEON_SOLID), picture(camera, broken, RouteLineStyle.NEON_SOLID)
        )
        assertTrue("Only $gone pixels differ", gone > allowed)
    }
}

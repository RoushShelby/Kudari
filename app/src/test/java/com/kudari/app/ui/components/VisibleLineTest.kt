package com.kudari.app.ui.components

import com.kudari.app.model.GeoPointData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class VisibleLineTest {
    private val box = GroundBox(south = 30.0, west = -97.0, north = 30.1, east = -96.9)

    private fun wander(random: Random, size: Int, step: Double): List<GeoPointData> {
        var lat = 30.05 + random.nextDouble(-0.2, 0.2)
        var lng = -96.95 + random.nextDouble(-0.2, 0.2)
        return List(size) {
            lat += random.nextDouble(-step, step)
            lng += random.nextDouble(-step, step)
            GeoPointData(lat, lng, timestampMs = it.toLong())
        }
    }

    /** Whether a piece of line comes into the box, by walking along it. */
    private fun comesIn(a: GeoPointData, b: GeoPointData) = (0..200).any {
        val t = it / 200.0
        box.beyond(a.lat + (b.lat - a.lat) * t, a.lng + (b.lng - a.lng) * t) == 0
    }

    private fun piecesOnScreen(line: List<GeoPointData>) = line.zipWithNext().filter { (a, b) -> comesIn(a, b) }

    @Test
    fun everythingOnScreenStaysAndNothingIsAdded() {
        val random = Random(7)
        repeat(300) {
            val line = wander(random, random.nextInt(2, 400), step = if (it % 2 == 0) 0.02 else 0.15)
            val expected = piecesOnScreen(line)
            assertEquals(expected, piecesOnScreen(VisibleLine.of(line, box)))
            assertEquals(expected, piecesOnScreen(VisibleLine.withoutEnd(line, box)))
        }
    }

    @Test
    fun aDashedLineKeepsItsWholeStart() {
        val random = Random(3)
        repeat(100) {
            val line = wander(random, 200, 0.03)
            val kept = VisibleLine.withoutEnd(line, box)
            assertEquals(line.take(kept.size), kept)
        }
    }

    @Test
    fun aLongTripCostsAlmostNothing() {
        // 20,000 points over about 550 km, with the screen near the middle.
        val line = List(20_000) { GeoPointData(27.5 + it * 0.00025, -96.95) }
        val kept = VisibleLine.of(line, box)
        assertTrue("${kept.size} points", kept.size < 420)
        assertEquals(line.first(), kept.first())
        assertEquals(line.last(), kept.last())
        // All of it off screen.
        assertEquals(2, VisibleLine.of(line, GroundBox(40.0, -97.0, 40.1, -96.9)).size)
        assertTrue(VisibleLine.withoutEnd(line, GroundBox(40.0, -97.0, 40.1, -96.9)).isEmpty())
    }

    @Test
    fun withoutAKnownViewTheLineIsLeftAlone() {
        val line = wander(Random(1), 50, 0.1)
        assertSame(line, VisibleLine.of(line, null))
        assertSame(line, VisibleLine.withoutEnd(line, null))
    }

    @Test
    fun theBoxHoldsTheWholeScreenOrIsNotUsed() {
        val corners = listOf(30.1 to -97.0, 30.12 to -96.9, 30.0 to -96.98, 30.02 to -96.92)
        val around = GroundBox.around(corners)
        assertNotNull(around)
        corners.forEach { (lat, lng) -> assertEquals(0, around!!.beyond(lat, lng)) }
        assertNull(GroundBox.around(corners.dropLast(1) + listOf(null)))
        assertNull(GroundBox.around(corners.dropLast(1) + listOf(Double.NaN to -96.0)))
        assertNull(GroundBox.around(listOf(1.0 to 179.9, 1.1 to -179.9, 1.0 to 179.8, 1.1 to -179.8)))
    }
}

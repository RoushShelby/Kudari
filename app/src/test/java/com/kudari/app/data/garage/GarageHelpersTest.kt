package com.kudari.app.data.garage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GarageHelpersTest {
    @Test fun markerFacesTheWayTheCarMovesOnScreen() {
        assertTrue(markerFacesRight(90.0, facedRight = false))
        assertFalse(markerFacesRight(270.0, facedRight = true))
    }

    @Test fun markerKeepsItsSideWhenMovingStraightUpOrDown() {
        assertTrue(markerFacesRight(5.0, facedRight = true))
        assertFalse(markerFacesRight(-5.0, facedRight = false))
        assertTrue(markerFacesRight(180.0, facedRight = true))
    }

    @Test fun carNamesAreTidied() {
        assertEquals("My car", GarageRepository.cleanName("   "))
        assertEquals("WRX", GarageRepository.cleanName("  WRX\n"))
        assertEquals(40, GarageRepository.cleanName("x".repeat(80)).length)
        assertEquals("a  b", GarageRepository.cleanName("a<>b"))
    }

    @Test fun unknownMarkerModeFallsBackToTheCar() {
        assertEquals(MapMarkerMode.CAR, MapMarkerMode.fromKey(null))
        assertEquals(MapMarkerMode.DOT, MapMarkerMode.fromKey("DOT"))
    }
}

class GarageCatalogTest {
    private val solid = 0xFF808080.toInt()
    private val shadow = 0x99000000.toInt()

    /** A 200x100 "car": body x 20..179, a tall wing sticking out to x 199 near the top,
     *  front tire lowest at y 90 around x 60, rear tire at y 80, see-through shadow below. */
    private fun car(): IntArray {
        val w = 200
        val px = IntArray(w * 100)
        for (y in 30..75) for (x in 20..179) px[y * w + x] = solid
        for (y in 10..20) for (x in 150..199) px[y * w + x] = solid
        for (y in 60..90) for (x in 45..75) px[y * w + x] = solid
        for (y in 60..80) for (x in 140..165) px[y * w + x] = solid
        for (y in 91..97) for (x in 30..170) px[y * w + x] = shadow
        return px
    }

    @Test fun metricsIgnoreShadowAndWing() {
        val m = GarageCarMetrics.of(car(), 200, 100)!!
        assertEquals(20, m.left)
        assertEquals(199, m.right)
        assertEquals(90, m.frontWheelY)
        // Lower half (y 50..90) spans x 20..179: the wing doesn't count.
        assertEquals(99.5f, m.lowCenterX, 0.01f)
    }

    @Test fun placementPutsFrontTireOnTheFloorLine() {
        val m = GarageCarMetrics.of(car(), 200, 100)!!
        val p = placeGarageCar(GarageBackground.GARAGE, 1000f, 562.5f, 200, 100, m)
        val scale = 1000f * GarageBackground.CAR_WIDTH / 180f
        assertEquals(562.5f * GarageBackground.WHEEL_LINE, p.carTop + 91 * scale, 0.5f)
        assertEquals(500f, p.carLeft + 99.5f * scale, 0.5f)
        assertEquals(200 * scale, p.carWidth, 0.5f)
    }

    @Test fun everyPresetHasAnAsset() {
        for (preset in GaragePreset.ALL) {
            assertTrue(preset.assetPath, java.io.File("src/main/assets/${preset.assetPath}").isFile)
        }
        for (bg in GarageBackground.entries) {
            assertTrue(bg.assetPath, java.io.File("src/main/assets/${bg.assetPath}").isFile)
        }
    }
}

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

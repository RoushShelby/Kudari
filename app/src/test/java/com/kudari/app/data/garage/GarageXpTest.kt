package com.kudari.app.data.garage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class GarageXpTest {
    private val utc = TimeZone.getTimeZone("UTC")
    private val hour = 3_600_000L
    private val mile = 1609.344

    /** A straight north-south road [miles] long at [lng], with a point about every 100 m. */
    private fun road(miles: Double, lng: Double = -97.0, startLat: Double = 30.1): RoadTrace {
        val n = (miles * mile / 100).toInt() + 1
        val step = miles * mile / 111_320.0 / (n - 1)
        return RoadTrace.of(DoubleArray(n) { startLat + it * step }, DoubleArray(n) { lng })
    }

    private fun drive(car: String, miles: Double, at: Long, trace: RoadTrace = RoadTrace.EMPTY, seconds: Long = 0) =
        GarageDrive(car, at, miles * mile, seconds, trace)

    @Test fun xpComesFromMilesDrivesAndNewRoads() {
        val p = GarageXp.progressByCar(listOf(drive("a", 10.0, 12 * hour, road(10.0))), utc).getValue("a")
        assertEquals(10.0, p.newRoadMiles, 0.05)
        assertEquals(10 * 10 + 50 + 10 * 15, p.xp, 2)
    }

    private fun assertEquals(expected: Int, actual: Int, within: Int) =
        assertTrue("expected about $expected, got $actual", actual in expected - within..expected + within)

    @Test fun sameRoadIsNewOnlyOnceAcrossAllCars() {
        val drives = listOf(
            drive("b", 5.0, 30 * hour, road(5.0, lng = -97.0002)),
            drive("a", 5.0, 12 * hour, road(5.0)),
            drive("b", 5.0, 40 * hour, road(5.0, lng = -97.1))
        )
        val p = GarageXp.progressByCar(drives, utc)
        assertEquals(5.0, p.getValue("a").newRoadMiles, 0.05)
        assertEquals(5.0, p.getValue("b").newRoadMiles, 0.05)
    }

    @Test fun drivesWithNoCarMarkRoadsButEarnNothing() {
        val drives = listOf(drive("", 5.0, 1 * hour, road(5.0)), drive("a", 5.0, 12 * hour, road(5.0)))
        val p = GarageXp.progressByCar(drives, utc)
        assertEquals(setOf("a"), p.keys)
        assertEquals(0.0, p.getValue("a").newRoadMiles, 0.001)
    }

    @Test fun drivingBackTheSameWayAddsNoNewRoad() {
        val out = DoubleArray(81) { 30.1 + it * 0.0009 }
        val there = RoadTrace.of(out, DoubleArray(81) { -97.0 })
        val andBack = RoadTrace.of(out + out.reversedArray(), DoubleArray(162) { -97.0 })
        assertEquals(there.newMeters(emptySet()), andBack.newMeters(emptySet()), 100.0)
    }

    @Test fun gapsInTheRecordingAreNotRoads() {
        val t = RoadTrace.of(doubleArrayOf(30.1, 30.5), doubleArrayOf(-97.0, -97.0))
        assertEquals(0.0, t.newMeters(emptySet()), 0.0)
    }

    @Test fun levelsTakeMoreXpEachTime() {
        assertEquals(1, GarageXp.EMPTY.level)
        assertEquals(500, GarageXp.EMPTY.xpForNextLevel)
        // 45 miles + a finished drive = 500 XP: exactly level 2.
        val p = GarageXp.progressByCar(listOf(drive("a", 45.0, 12 * hour)), utc).getValue("a")
        assertEquals(2, p.level)
        assertEquals(0, p.xpIntoLevel)
        assertEquals(750, p.xpForNextLevel)
        assertEquals("Hairpin Regular", GarageXp.titleFor(14))
    }

    @Test fun veryShortDrivesEarnNoFinishBonus() {
        val p = GarageXp.progressByCar(List(20) { drive("a", 0.1, 12 * hour + it) }, utc).getValue("a")
        assertEquals(20, p.xp, 1)
    }

    @Test fun milestonesUseTheStartTimeOfTheDrive() {
        fun unlocked(at: Long, seconds: Long) = GarageXp.progressByCar(listOf(drive("a", 5.0, at, seconds = seconds)), utc)
            .getValue("a").milestones.filter { it.unlocked }.map { it.kind }
        // Finished at 6:30, started at 5:30.
        assertTrue(GarageMilestone.Kind.TOFU_RUN in unlocked(6 * hour + hour / 2, 3600))
        assertTrue(GarageMilestone.Kind.NIGHT_RUN in unlocked(23 * hour, 600))
        assertFalse(GarageMilestone.Kind.NIGHT_RUN in unlocked(12 * hour, 600))
    }
}

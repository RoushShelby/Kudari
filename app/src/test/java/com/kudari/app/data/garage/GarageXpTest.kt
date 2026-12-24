package com.kudari.app.data.garage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GarageXpTest {
    private val hour = 3_600_000L
    private val mile = 1609.344

    /** A straight north-south road [miles] long at [lng], with a point about every 100 m. */
    private fun road(miles: Double, lng: Double = -97.0, startLat: Double = 30.1): RoadTrace {
        val n = (miles * mile / 100).toInt() + 1
        val step = miles * mile / 111_320.0 / (n - 1)
        return RoadTrace.of(DoubleArray(n) { startLat + it * step }, DoubleArray(n) { lng })
    }

    private fun drive(car: String, miles: Double, at: Long, trace: RoadTrace = RoadTrace.EMPTY) =
        GarageDrive(car, at, miles * mile, trace)

    @Test fun xpComesFromMilesDrivesAndNewRoads() {
        val p = GarageXp.progressByCar(listOf(drive("a", 10.0, 12 * hour, road(10.0)))).getValue("a")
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
        val p = GarageXp.progressByCar(drives)
        assertEquals(5.0, p.getValue("a").newRoadMiles, 0.05)
        assertEquals(5.0, p.getValue("b").newRoadMiles, 0.05)
    }

    @Test fun drivesWithNoCarMarkRoadsButEarnNothing() {
        val drives = listOf(drive("", 5.0, 1 * hour, road(5.0)), drive("a", 5.0, 12 * hour, road(5.0)))
        val p = GarageXp.progressByCar(drives)
        assertEquals(setOf("a"), p.keys)
        assertEquals(0.0, p.getValue("a").newRoadMiles, 0.001)
    }

    @Test fun aCarKnowsItsFirstDrive() {
        val p = GarageXp.progressByCar(listOf(drive("a", 5.0, 12 * hour), drive("", 5.0, hour), drive("a", 5.0, 3 * hour)))
        assertEquals(3 * hour, p.getValue("a").firstDriveAtMs)
        assertEquals(null, GarageXp.EMPTY.firstDriveAtMs)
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
        val p = GarageXp.progressByCar(listOf(drive("a", 45.0, 12 * hour))).getValue("a")
        assertEquals(2, p.level)
        assertEquals(0, p.xpIntoLevel)
        assertEquals(525, p.xpForNextLevel)
        assertEquals(GarageXp.MAX_LEVEL_XP, GarageXp.xpToNextLevel(1_000))
    }

    @Test fun newDriversMoveUpAtLevelTen() {
        assertEquals(GarageRank.WAKABA, GarageXp.rankFor(1))
        assertEquals(GarageRank.WAKABA, GarageXp.rankFor(9))
        assertEquals(GarageRank.SUNDAY_DRIVER, GarageXp.rankFor(10))
        assertEquals(GarageRank.KUDARI_LEGEND, GarageXp.rankFor(GarageXp.MAX_LEVEL))
        assertEquals(GarageRank.SUNDAY_DRIVER, GarageRank.WAKABA.next)
        assertEquals(null, GarageRank.KUDARI_LEGEND.next)
    }

    @Test fun veryShortDrivesEarnNoFinishBonus() {
        val p = GarageXp.progressByCar(List(20) { drive("a", 0.1, 12 * hour + it) }).getValue("a")
        assertEquals(20, p.xp, 1)
    }

    @Test fun levelsStopAtTheLastOneButXpKeepsCounting() {
        val p = GarageXp.progressByCar(listOf(drive("a", 50_000.0, 12 * hour))).getValue("a")
        assertEquals(GarageXp.MAX_LEVEL, p.level)
        assertTrue(p.atMaxLevel)
        assertEquals(500_050, p.xp, 1)
    }

    @Test fun aDriveSaysWhatItAddedToItsCar() {
        val drives = listOf(
            drive("a", 30.0, 12 * hour, road(3.0)).copy(id = "first"),
            drive("b", 30.0, 13 * hour).copy(id = "other"),
            drive("a", 20.3, 14 * hour, road(4.0)).copy(id = "last")
        )
        val reward = GarageXp.rewardOf(drives, "last")!!
        assertEquals("a", reward.vehicleId)
        // Three of the four miles were already driven the first time.
        assertEquals(1.0, reward.xp.newRoadMiles, 0.15)
        assertEquals(GarageXp.progressByCar(drives).getValue("a"), reward.after)
        assertEquals(reward.after.xp, reward.before.xp + reward.xp.total)
        assertEquals(1, reward.before.level)
        assertEquals(2, reward.after.level)
        assertEquals(null, reward.newRank)
        assertEquals(reward.after, GarageXp.atXp(reward.after, reward.after.xp))
        assertEquals(1, GarageXp.atXp(reward.after, reward.before.xp).level)

        // An older drive shows how far the car was back then.
        assertEquals(0, GarageXp.rewardOf(drives, "first")!!.before.xp)
        assertEquals(null, GarageXp.rewardOf(drives, "gone"))
    }

    @Test fun aDriveWithoutACarLevelsNothing() {
        val reward = GarageXp.rewardOf(listOf(drive("", 5.0, hour).copy(id = "x")), "x")!!
        assertEquals(100, reward.xp.total)
        assertEquals(0, reward.after.xp)
    }

    @Test fun aNewRankIsNoticed() {
        val drives = List(8) { drive("a", 100.0, hour * (it + 1)).copy(id = "$it") }
        val ranks = drives.map { GarageXp.rewardOf(drives, it.id)!!.newRank }
        assertEquals(listOf(GarageRank.SUNDAY_DRIVER), ranks.filterNotNull())
    }
}

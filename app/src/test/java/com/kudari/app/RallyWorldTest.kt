package com.kudari.app

import com.kudari.app.model.PoiCategory
import com.kudari.app.model.RallyWorld
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos

class RallyWorldTest {

    private val lat = 35.0
    private val lng = -97.0

    /** A straight east-west minor road through the center, about 1.1 km long. */
    private val road = RallyWorld.Road(
        points = listOf(lat to lng - 0.006, lat to lng + 0.006),
        cls = "minor"
    )

    private fun metersNorth(blockLat: Double) = (blockLat - lat) * 110_540.0

    @Test
    fun fencesRunAlongBothRoadEdges() {
        val blocks = RallyWorld.buildScenery(listOf(road), emptyList(), lat, lng, treeRadiusM = 0.0)
        val posts = blocks.filter { it.color == "#6A4E33" }
        assertTrue("expected fence posts, got ${posts.size}", posts.size > 100)
        val half = RallyWorld.roadWidthMeters("minor") * RallyWorld.drawnWidthScale(lat) / 2 + 1.4
        posts.forEach { p ->
            val y = metersNorth(p.ring.map { it.second }.average())
            assertEquals(half, abs(y), 0.5)
        }
        assertTrue(posts.any { metersNorth(it.ring[0].second) > 0 })
        assertTrue(posts.any { metersNorth(it.ring[0].second) < 0 })
    }

    @Test
    fun treesStayOffTheRoadAndOutOfBuildings() {
        val building = RallyWorld.Area(
            listOf(
                lat + 0.0005 to lng + 0.0005, lat + 0.0005 to lng + 0.0015,
                lat + 0.0015 to lng + 0.0015, lat + 0.0015 to lng + 0.0005,
                lat + 0.0005 to lng + 0.0005
            )
        )
        val blocks = RallyWorld.buildScenery(listOf(road), listOf(building), lat, lng, fenceRadiusM = 0.0)
        val trunks = blocks.filter { it.color == "#4A3424" }
        assertTrue("expected some trees", trunks.size > 20)
        val minClear = RallyWorld.roadWidthMeters("minor") * RallyWorld.drawnWidthScale(lat) / 2 + 4.0
        val mPerDegLng = 111_320.0 * cos(Math.toRadians(lat))
        trunks.forEach { t ->
            val cLat = t.ring.dropLast(1).map { it.second }.average()
            val cLng = t.ring.dropLast(1).map { it.first }.average()
            assertTrue(abs(metersNorth(cLat)) > minClear)
            val inBuilding = cLat in (lat + 0.0005)..(lat + 0.0015) && cLng in (lng + 0.0005)..(lng + 0.0015)
            assertTrue("tree inside building at ${(cLng - lng) * mPerDegLng}", !inBuilding)
        }
    }

    @Test
    fun sceneryIsStableAsTheCameraMoves() {
        val a = RallyWorld.buildScenery(listOf(road), emptyList(), lat, lng, fenceRadiusM = 0.0, treeRadiusM = 200.0)
        val b = RallyWorld.buildScenery(listOf(road), emptyList(), lat + 0.0001, lng, fenceRadiusM = 0.0, treeRadiusM = 200.0)
        val setA = a.filter { it.color == "#4A3424" }.map { it.ring[0] }.toSet()
        val setB = b.filter { it.color == "#4A3424" }.map { it.ring[0] }.toSet()
        // Most trees near both centers are the same trees in the same spots.
        assertTrue(setA.intersect(setB).size > setA.size / 2)
    }

    @Test
    fun finishArchHasPillarsAndCheckeredBanner() {
        val arch = RallyWorld.finishArch(lat, lng, headingDeg = 90.0, roadWidthM = 9.0, grow = 1.0)
        assertTrue(arch.any { it.color == "#D7261E" })
        assertTrue(arch.count { it.color == "#111111" } >= 8)
        assertEquals(7.4, arch.maxOf { it.height }, 1e-9)
        assertTrue(RallyWorld.finishArch(lat, lng, 0.0, 9.0, grow = 0.0).isEmpty())
    }

    @Test
    fun headingAndPopCurve() {
        assertEquals(90.0, RallyWorld.headingDeg(lat, lng, lat, lng + 0.01), 0.5)
        assertEquals(0.0, RallyWorld.headingDeg(lat, lng, lat + 0.01, lng), 0.5)
        assertEquals(1.0, RallyWorld.popCurve(1.0), 1e-9)
        assertEquals(0.0, RallyWorld.popCurve(0.0), 1e-9)
        assertTrue(RallyWorld.popCurve(0.8) > 1.0)
    }

    private fun square(n: Double, e: Double, sizeDeg: Double) = RallyWorld.Area(
        listOf(
            lat + n to lng + e, lat + n to lng + e + sizeDeg,
            lat + n + sizeDeg to lng + e + sizeDeg, lat + n + sizeDeg to lng + e,
            lat + n to lng + e
        )
    )

    @Test
    fun buildingsBecomeHousesWithWallsAndSteppedRoofs() {
        // ~11 m square house 60 m north of the road.
        val house = square(0.00055, 0.0, 0.0001)
        val blocks = RallyWorld.buildScenery(
            roads = listOf(road), keepOut = listOf(house), centerLat = lat, centerLng = lng,
            treeRadiusM = 0.0, fenceRadiusM = 0.0, buildings = listOf(house)
        )
        val walls = blocks.filter { it.base == 0.0 }
        assertEquals(1, walls.size)
        val roofs = blocks.filter { it.base > 0.0 && it.color != "#6E625A" }
        assertTrue("expected stepped roof, got ${roofs.size}", roofs.size >= 4)
        // Roof slabs stack upward.
        val bases = roofs.map { it.base }.sorted()
        assertTrue(bases.zipWithNext().all { (a, b) -> b >= a })
        assertTrue(roofs.maxOf { it.height } > walls.first().height + 1.0)
    }

    @Test
    fun placesColorTheirBuildingOrGetAHut() {
        val house = square(0.00055, 0.0, 0.0001)
        val inside = RallyWorld.Place(lat + 0.0006, lng + 0.00005, PoiCategory.GAS)
        val outside = RallyWorld.Place(lat - 0.0008, lng + 0.001, PoiCategory.FOOD_DRINK)
        val blocks = RallyWorld.buildScenery(
            roads = listOf(road), keepOut = listOf(house), centerLat = lat, centerLng = lng,
            treeRadiusM = 0.0, fenceRadiusM = 0.0, buildings = listOf(house), places = listOf(inside, outside)
        )
        assertTrue("gas roof on the building", blocks.any { it.color == "#2E9C59" })
        assertTrue("food hut for the outside place", blocks.any { it.color == "#E2702A" })
    }

    @Test
    fun longRowsSplitIntoSeparateHousesWithGaps() {
        // ~46 m east-west by ~9 m north-south row, 60 m north of the road.
        val eastDeg = 46.0 / (111_320.0 * cos(Math.toRadians(lat)))
        val northDeg = 9.0 / 110_540.0
        val row = RallyWorld.Area(
            listOf(
                lat + 0.00055 to lng, lat + 0.00055 to lng + eastDeg,
                lat + 0.00055 + northDeg to lng + eastDeg, lat + 0.00055 + northDeg to lng,
                lat + 0.00055 to lng
            )
        )
        val blocks = RallyWorld.buildScenery(
            roads = listOf(road), keepOut = listOf(row), centerLat = lat, centerLng = lng,
            treeRadiusM = 0.0, fenceRadiusM = 0.0, buildings = listOf(row)
        )
        val walls = blocks.filter { it.base == 0.0 }
        assertTrue("expected the row split into houses, got ${walls.size}", walls.size in 4..6)
        // Houses don't touch: sorted by west edge, each starts east of the previous one's east edge.
        val spans = walls.map { w -> w.ring.minOf { it.first } to w.ring.maxOf { it.first } }.sortedBy { it.first }
        spans.zipWithNext().forEach { (a, b) -> assertTrue(b.first > a.second) }
    }
}

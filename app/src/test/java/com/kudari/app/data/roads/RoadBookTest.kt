package com.kudari.app.data.roads

import com.kudari.app.data.garage.GarageDrive
import com.kudari.app.data.garage.GarageXp
import com.kudari.app.data.garage.RoadTrace
import com.kudari.app.model.RoutePointSample
import com.kudari.app.speedlimit.RoadTile
import com.kudari.app.speedlimit.RoadTileStore
import com.kudari.app.speedlimit.RoadWay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

/** Drives a small made-up road map and checks what ends up in the Road Book. */
class RoadBookTest {
    private val lat0 = 30.101
    private val lng0 = -97.099
    private val degPerMeter = 1 / 111_320.0

    /** A point [east] and [north] meters from the corner of the map. */
    private fun at(east: Double, north: Double) =
        lat0 + north * degPerMeter to lng0 + east * degPerMeter / 0.865

    private var nextNode = 1L

    private fun way(
        id: Long,
        name: String?,
        points: List<Pair<Double, Double>>,
        highway: String = "tertiary",
        ref: String? = null,
        nodes: LongArray = LongArray(points.size) { nextNode++ }
    ) = RoadWay(
        id, highway, name, ref, 0, null, null, nodes,
        DoubleArray(points.size) { points[it].first }, DoubleArray(points.size) { points[it].second }
    )

    private fun straight(east: Double, from: Double, to: Double) = List(((to - from) / 50).toInt() + 1) { at(east, from + it * 50) }

    /** A road of tight S bends going north. */
    private fun winding(east: Double, from: Double, to: Double) =
        List(((to - from) / 10).toInt() + 1) { at(east + 60 * sin(it * 10 / 45.0), from + it * 10) }

    private val mill = way(1, "Mill Road", straight(0.0, 0.0, 1_000.0))
    private val millNorth = way(2, "Mill Rd", straight(0.0, 1_000.0, 2_000.0),
        nodes = LongArray(21) { if (it == 0) mill.lastNode else nextNode++ })
    private val pass = way(3, "Foxglove Pass", winding(900.0, 0.0, 2_000.0))
    private val lane = way(4, null, straight(400.0, 0.0, 900.0), highway = "service")
    private val ways = listOf(mill, millNorth, pass, lane)

    /** The whole test map, whatever tile is asked for. */
    private val map: suspend (String) -> RoadTile? = { RoadTile(it, ways, 0) }

    private fun route(points: List<Pair<Double, Double>>) = points.map { RoutePointSample(it.first, it.second, 30.0) }

    private class Driven(val drive: GarageDrive, val roads: DriveRoads, val ways: List<RoadWay>)

    private fun drive(
        id: String,
        at: Long,
        points: List<Pair<Double, Double>>,
        car: String = "car",
        tile: suspend (String) -> RoadTile? = map
    ): Driven = runBlocking {
        val route = route(points)
        val trace = RoadTrace.of(DoubleArray(route.size) { route[it].lat }, DoubleArray(route.size) { route[it].lng })
        val found = RoadMatcher.match(route, trace, tile)
        Driven(GarageDrive(car, at, trace.meters.sum() * 1.01, trace, id), found.roads, found.ways)
    }

    private fun book(vararg driven: Driven, whole: List<WholeRoad> = emptyList()): RoadBook {
        val ways = driven.flatMap { it.ways }.associate { it.id to BookWay.of(it) }
        val roads = driven.associate { it.drive.id to it.roads }
        return RoadBook.build(driven.map { it.drive }, roads::get, ways::get, whole)
    }

    @Test fun aNamedRoadIsCollectedOnItsFirstDrive() {
        val book = book(
            drive("again", 2_000, straight(4.0, 0.0, 2_000.0)),
            drive("first", 1_000, straight(0.0, 0.0, 600.0))
        )
        val road = book.roads.single()
        assertEquals("Mill Road", road.title)
        assertEquals(1_000L, road.firstDrivenMs)
        assertEquals(2_000L, road.lastDrivenMs)
        assertEquals(2, road.drives)
        assertEquals("both spellings are one road", 2_000.0, road.drivenMeters, 60.0)
        assertEquals(listOf("Mill Road"), book.finds.getValue("first").roads.map { it.entry.title })
        assertTrue(book.finds.getValue("again").roads.isEmpty())
        assertTrue("a known road can still have new miles", book.finds.getValue("again").xp.newRoadMiles > 0.5)
        assertEquals(0, book.waiting)
    }

    @Test fun newRoadMilesAreTheOnesTheGarageCounts() {
        val drives = arrayOf(
            drive("a", 1_000, straight(0.0, 0.0, 1_500.0), car = "one"),
            drive("b", 2_000, winding(900.0, 0.0, 2_000.0), car = "two"),
            drive("c", 3_000, straight(0.0, 500.0, 2_000.0), car = "two"),
            drive("d", 4_000, straight(400.0, 0.0, 900.0), car = "one")
        )
        val book = book(*drives)
        val garage = GarageXp.progressByCar(drives.map { it.drive })
        assertEquals(garage.values.sumOf { it.newRoadMiles }, book.newRoadMeters / 1609.344, 1e-6)
        assertEquals(garage.values.sumOf { it.newRoadMiles }, book.finds.values.sumOf { it.xp.newRoadMiles }, 1e-6)
        assertEquals(garage.values.sumOf { it.xp }.toDouble(), book.finds.values.sumOf { it.xp.total }.toDouble(), 4.0)
        // Never more on the roads than the drive as a whole.
        for (found in book.finds.values) {
            assertTrue(found.roads.sumOf { it.newMeters } <= found.xp.newRoadMiles * 1609.344 + 1)
        }
    }

    @Test fun theTwistyRoadIsTheRareOne() {
        val book = book(drive("a", 1, straight(0.0, 0.0, 2_000.0)), drive("b", 2, winding(900.0, 0.0, 2_000.0)))
        val byTitle = book.roads.associateBy { it.title }
        assertEquals(RoadTier.STRAIGHT, byTitle.getValue("Mill Road").tier)
        assertTrue(byTitle.getValue("Mill Road").corners.isEmpty())
        assertEquals(RoadTier.TOUGE, byTitle.getValue("Foxglove Pass").tier)
        assertTrue(byTitle.getValue("Foxglove Pass").corners.size >= 10)
        assertEquals(1, book.count(RoadTier.TOUGE))
    }

    @Test fun aDriveOnlyTakesTheCornersItWasOn() {
        val book = book(
            drive("half", 1_000, winding(900.0, 0.0, 1_000.0)),
            drive("all", 2_000, winding(904.0, 0.0, 2_000.0)),
            drive("elsewhere", 3_000, straight(0.0, 0.0, 1_000.0))
        )
        val road = book.roads.single { it.title == "Foxglove Pass" }
        assertEquals(listOf("half", "all"), road.passes.map { it.driveId })
        assertEquals(listOf(1_000L, 2_000L), road.passes.map { it.finishedAtMs })
        val (half, all) = road.passes
        assertTrue("${road.corners.size} corners", road.corners.size >= 10)
        assertEquals(road.corners.size.toDouble(), all.corners.toDouble(), 1.0)
        assertEquals(road.corners.size / 2.0, half.corners.toDouble(), 2.0)
        assertTrue(all.meters > 1.7 * half.meters)
        assertFalse(road.isMainHighway)
        assertEquals(0, book.roads.single { it.title == "Mill Road" }.passes.sumOf { it.corners })
    }

    @Test fun aShortRoadIsNeverTouge() {
        assertEquals(RoadTier.SWEEPER, RoadBook.tierOf(900.0, 600.0))
        assertEquals(RoadTier.STRAIGHT, RoadBook.tierOf(900.0, 300.0))
        assertEquals(RoadTier.TWISTY, RoadBook.tierOf(900.0, 1_000.0))
        assertEquals(RoadTier.TOUGE, RoadBook.tierOf(900.0, 5_000.0))
        assertEquals(RoadTier.STRAIGHT, RoadBook.tierOf(0.0, 50_000.0))
    }

    @Test fun crossingARoadOrUsingADrivewayCollectsNothing() {
        val across = List(12) { at(-300.0 + it * 50, 500.0) }
        val book = book(drive("across", 1, across), drive("driveway", 2, straight(400.0, 0.0, 900.0)))
        assertTrue(book.roads.toString(), book.roads.isEmpty())
        assertTrue("the miles still count", book.newRoadMeters > 1_000)
    }

    @Test fun aLookedUpRoadShowsHowMuchIsLeft() {
        val half = drive("half", 1, straight(0.0, 0.0, 1_000.0))
        val unknown = book(half).roads.single()
        assertNull(unknown.fraction)
        assertTrue(unknown.canLookUpWhole)

        val whole = WholeRoad(listOf(mill, millNorth).map(BookWay::of), goesOn = false)
        val road = book(half, whole = listOf(whole)).roads.single()
        assertEquals(2_000.0, road.totalMeters!!, 20.0)
        assertEquals(0.5f, road.fraction!!, 0.06f)
        assertFalse(road.isDone)
        assertFalse(road.canLookUpWhole)
        assertTrue(road.notDriven.isNotEmpty())

        val rest = drive("rest", 2, straight(0.0, 900.0, 2_000.0))
        assertTrue(book(half, rest, whole = listOf(whole)).roads.single().isDone)
        assertNull(
            "no share of a road that goes on past what was looked up",
            book(half, whole = listOf(WholeRoad(whole.ways, goesOn = true))).roads.single().fraction
        )
    }

    @Test fun sameNameInAnotherTownIsAnotherRoad() {
        val far = way(9, "Mill Road", straight(0.0, 40_000.0, 41_000.0))
        val tile: suspend (String) -> RoadTile? = { RoadTile(it, ways + far, 0) }
        val here = drive("here", 1, straight(0.0, 0.0, 1_000.0), tile = tile)
        val there = drive("there", 2, straight(0.0, 40_000.0, 41_000.0), tile = tile)
        assertEquals(2, book(here, there).roads.size)
        // One long road that was looked up from end to end is one road again.
        val whole = WholeRoad(listOf(mill, far).map(BookWay::of), goesOn = false)
        assertEquals(1, book(here, there, whole = listOf(whole)).roads.size)
    }

    @Test fun missingRoadDataMeansTheDriveIsStillWaiting() {
        val key = RoadTileStore.tileKey(lat0, lng0)
        val partly = drive("partly", 1, straight(0.0, 0.0, 2_000.0), tile = { if (it == key) null else map(it) })
        assertFalse(partly.roads.complete)
        assertEquals(1, book(partly).waiting)
        val notYet = RoadBook.build(listOf(partly.drive), { null }, { null })
        assertEquals(1, notYet.waiting)
        assertTrue(notYet.roads.isEmpty())
        assertTrue("XP doesn't wait for road names", notYet.finds.getValue("partly").xp.newRoadMiles > 1.0)
    }

    @Test fun mainHighwaysGoByNumberAndRampsHaveNoEntry() {
        fun title(highway: String, name: String?, ref: String?) =
            BookWay.of(way(7, name, straight(0.0, 0.0, 100.0), highway, ref)).title
        assertEquals("I 35", title("motorway", "Purple Trail", "I 35;US 190"))
        assertEquals("Hill Road", title("secondary", "Hill Road", "RM 12"))
        assertEquals("RM 12", title("secondary", null, "RM 12"))
        assertNull(title("motorway_link", "Exit", null))
        assertNull(title("service", "Alley", null))
        assertNull(title("residential", null, null))
    }

    @Test fun aLongStraightWithoutPointsIsStillRoad() {
        val prairie = way(30, "Prairie Road", listOf(at(3_000.0, 0.0), at(3_000.0, 6_000.0)))
        val driven = drive("a", 1_000, straight(3_000.0, 0.0, 3_000.0)) { RoadTile(it, listOf(prairie), 0L) }
        val road = book(driven, whole = listOf(WholeRoad(listOf(BookWay.of(prairie)), goesOn = false))).roads.single()
        assertEquals(3_000.0, road.drivenMeters, 100.0)
        assertEquals(6_000.0, road.totalMeters!!, 50.0)
    }

    @Test fun aShortPieceThatWasNeverSavedLeavesNoHole() {
        val points = straight(0.0, 0.0, 2_000.0)
        val south = way(40, "Mill Road", points.subList(0, 21))
        val tiny = way(41, "Mill Road", points.subList(20, 22), nodes = longArrayOf(south.lastNode, 900_001))
        val north = way(42, "Mill Road", points.drop(21), nodes = LongArray(points.size - 21) { if (it == 0) tiny.lastNode else nextNode++ })
        val trace = RoadTrace.of(DoubleArray(points.size) { points[it].first }, DoubleArray(points.size) { points[it].second })
        // The square with the tiny piece in it went to a side street.
        val roads = LongArray(trace.cells.size) { c ->
            val (lat, lng) = RoadTrace.centerOf(trace.cells[c])
            val along = RoadTrace.metersBetween(at(0.0, 0.0).first, lng, lat, lng)
            if (along < 980) south.id else if (along < 1_070) 77 else north.id
        }
        val side = way(77, "Side Street", listOf(at(0.0, 1_020.0), at(300.0, 1_020.0)))
        val byId = listOf(south, north, side).associate { it.id to BookWay.of(it) }
        val drive = GarageDrive("car", 1_000, 2_000.0, trace, "a")
        val road = RoadBook.build(listOf(drive), { DriveRoads(roads, true) }, byId::get).roads.single()
        assertEquals(2_000.0, road.drivenMeters, 30.0)
        assertTrue("only real pieces are looked up", road.wayIds.all { it > 0 })
        val lines = road.driven.sortedBy { it.lats.min() }
        lines.zipWithNext().forEach { (a, b) -> assertEquals(a.lats.max(), b.lats.min(), 1e-5) }
    }

    @Test fun aStretchThatWasNotDrivenStaysOpen() {
        val south = way(50, "Mill Road", straight(0.0, 0.0, 1_000.0))
        val north = way(51, "Mill Road", straight(0.0, 1_130.0, 2_000.0))
        val cells = listOf(straight(0.0, 0.0, 1_000.0), straight(0.0, 1_130.0, 2_000.0)).flatMapTo(HashSet()) { part ->
            RoadTrace.of(DoubleArray(part.size) { part[it].first }, DoubleArray(part.size) { part[it].second }).cells.toList()
        }
        // The gap's own squares were never visited, so nothing says it was driven.
        val between = RoadTrace.cellAt(at(0.0, 1_065.0).first, at(0.0, 1_065.0).second)
        assertTrue(RoadBook.bridges(listOf(south, north).map(BookWay::of), cells - between).isEmpty())
    }

    @Test fun theTwoSidesOfADividedRoadAreNotJoined() {
        fun side(id: Long, points: List<Pair<Double, Double>>) = BookWay(
            id, "primary", true, "Wide Road", null, id * 10, id * 10 + 1,
            DoubleArray(points.size) { points[it].first }, DoubleArray(points.size) { points[it].second }
        )
        val up = side(60, straight(0.0, 0.0, 500.0))
        val down = side(61, straight(-20.0, 0.0, 500.0).reversed())
        val upNext = side(62, straight(0.0, 560.0, 1_000.0))
        val all = straight(0.0, 0.0, 1_000.0)
        val cells = RoadTrace.of(DoubleArray(all.size) { all[it].first }, DoubleArray(all.size) { all[it].second }).cells.toSet()
        val bridge = RoadBook.bridges(listOf(up, down, upNext), cells).single()
        assertEquals(up.lastNode to upNext.firstNode, bridge.firstNode to bridge.lastNode)
    }

    @Test fun aCornerCutInTwoIsStillOneCorner() {
        val bend = List(19) { at(100 - 100 * kotlin.math.cos(it * 5 * Math.PI / 180), 100 * sin(it * 5 * Math.PI / 180)) }
        val lead = List(10) { at(0.0, -200.0 + it * 20) }
        val a = way(20, "Bend", lead + bend.take(10))
        val b = way(21, "Bend", bend.drop(9), nodes = LongArray(10) { if (it == 0) a.lastNode else nextNode++ })
        val c = RoadBook.chains(listOf(b, a).map(BookWay::of))
        assertEquals(1, c.size)
        assertEquals(90.0, com.kudari.app.navigation.StageCorners.find(c.single()).single().totalAngleDeg, 15.0)
    }
}

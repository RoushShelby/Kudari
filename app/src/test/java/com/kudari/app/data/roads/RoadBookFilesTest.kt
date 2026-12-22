package com.kudari.app.data.roads

import com.kudari.app.speedlimit.RoadWay
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RoadBookFilesTest {
    @get:Rule val folder = TemporaryFolder()
    private val dir by lazy { File(folder.root, "garage/roads") }

    private fun road(id: Long, name: String = "Road $id", north: Double = 30.0, nodes: Pair<Long, Long> = id * 10 to id * 10 + 1) =
        RoadWay(
            id, "tertiary", name, null, 0, null, null, longArrayOf(nodes.first, nodes.second),
            doubleArrayOf(north, north + 0.01), doubleArrayOf(-97.5, -97.5)
        )

    private fun piece(id: Long) = BookWay.of(road(id))

    @Test fun whatWasLookedUpIsThereNextTime() {
        RoadBookFiles(dir).apply {
            save("a", 1234.5, DriveRoads(longArrayOf(1, 1, 0, 2), complete = true), listOf(piece(1), piece(2)))
            save("b", 99.0, DriveRoads(longArrayOf(2), complete = false), listOf(piece(2)))
            saveWhole(WholeRoad(listOf(piece(1), piece(3)), goesOn = true))
        }
        val again = RoadBookFiles(dir)
        assertArrayEquals(longArrayOf(1, 1, 0, 2), again.roadsOf("a", 1234.5)!!.wayByCell)
        assertTrue(again.roadsOf("a", 1234.5)!!.complete)
        assertFalse(again.roadsOf("b", 99.0)!!.complete)
        assertNull("the drive got longer", again.roadsOf("b", 100.0))
        assertEquals("Road 2", again.way(2)!!.name)
        assertEquals(30.01, again.way(2)!!.lats[1], 1e-6)
        assertTrue(again.wholeRoads().single().goesOn)
        assertEquals(2, File(dir, "ways.tsv").readLines().size)
    }

    @Test fun aDeletedDriveLeavesNoTrace() {
        val files = RoadBookFiles(dir)
        files.save("home", 1.0, DriveRoads(longArrayOf(1), true), listOf(piece(1)))
        files.save("work", 1.0, DriveRoads(longArrayOf(2), true), listOf(piece(2)))
        files.saveWhole(WholeRoad(listOf(piece(1)), goesOn = false))
        files.keepOnly(setOf("work"))
        val text = dir.walk().filter { it.isFile }.joinToString { it.readText() }
        assertFalse(text, "home" in text || "Road 1" in text)
        assertNull(files.way(1))
        assertEquals("Road 2", RoadBookFiles(dir).way(2)!!.name)
    }

    @Test fun aLineCutShortIsSkipped() {
        RoadBookFiles(dir).save("a", 1.0, DriveRoads(longArrayOf(1, 1), true), listOf(piece(1)))
        File(dir, "drives.tsv").appendText("1\tb\t5.0\t1\t12x1")
        File(dir, "ways.tsv").appendText("7\ttertiary\t0")
        val files = RoadBookFiles(dir)
        assertNull(files.roadsOf("b", 5.0))
        assertNull(files.way(7))
        assertTrue(files.roadsOf("a", 1.0)!!.complete)
        // The next line must not be glued to the broken one.
        files.save("c", 2.0, DriveRoads(longArrayOf(3), true), listOf(piece(3)))
        assertTrue(RoadBookFiles(dir).roadsOf("c", 2.0)!!.complete)
        assertEquals("Road 3", RoadBookFiles(dir).way(3)!!.name)
    }

    @Test fun aWholeRoadIsOnlyThePiecesThatConnect() {
        val driven = listOf(BookWay.of(road(1, "Mill Road")))
        val area = WholeRoadLookup.areaAround(driven)
        val next = road(2, "Mill Rd", north = 30.01)
        val namesake = road(3, "Mill Road", north = 30.15)
        val crossing = road(4, "Other Road", north = 30.01)
        val whole = WholeRoadLookup.connected(driven, listOf(namesake, crossing, next, road(1, "Mill Road")), area)
        assertEquals(setOf(1L, 2L), whole.ways.map { it.id }.toSet())
        assertFalse(whole.goesOn)
        val long = List(40) { road(it + 1L, "Mill Road", north = 30.0 + it * 0.01) }
        assertTrue(WholeRoadLookup.connected(driven, long, area).goesOn)
    }

    @Test fun roadNamesCantBreakTheQuestion() {
        val driven = listOf(BookWay.of(road(1, "The \"Old\" Road\\")))
        val q = WholeRoadLookup.query(driven, WholeRoadLookup.areaAround(driven))
        assertTrue(q, "[\"name\"=\"The \\\"Old\\\" Road\\\\\"]" in q)
    }
}

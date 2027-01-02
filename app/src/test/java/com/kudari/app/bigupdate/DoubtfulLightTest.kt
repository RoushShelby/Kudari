package com.kudari.app.bigupdate

import com.kudari.app.navigation.NearbyLights
import com.kudari.app.navigation.RoadControlNode
import com.kudari.app.navigation.RoadControlType
import com.kudari.app.navigation.RouteControl
import com.kudari.app.speedlimit.RoadData
import com.kudari.app.speedlimit.RoadTile
import com.kudari.app.speedlimit.RoadTileStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A made-up divided road (Main Road), its two sides 20 m apart, met by a side road at node 2. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DoubtfulLightTest {
    private fun node(id: Int, lat: Double, lng: Double, tags: String) =
        """{"type":"node","id":$id,"lat":$lat,"lon":$lng,"tags":{$tags}}"""

    private fun way(id: Int, nodes: List<Int>, points: List<Pair<Double, Double>>, tags: String): String {
        val geometry = points.joinToString(",") { """{"lat":${it.first},"lon":${it.second}}""" }
        return """{"type":"way","id":$id,"nodes":$nodes,"geometry":[$geometry],"tags":{$tags}}"""
    }

    private val light = "\"highway\":\"traffic_signals\""
    private val crossing = "\"highway\":\"crossing\",\"crossing\":\"traffic_signals\""

    /** [at] is the latitude of the junction; the tile runs from 10.00 to 10.02. */
    private fun tile(
        sideRoad: String = "service",
        oneway: Boolean = true,
        otherSide: Boolean = true,
        at: Double = 10.01,
        extra: List<String> = emptyList()
    ): RoadTile {
        val main = "\"highway\":\"primary\",\"name\":\"Main Road\"" + if (oneway) ",\"oneway\":\"yes\"" else ""
        val elements = listOfNotNull(
            node(2, at, 10.01, light),
            way(1, listOf(1, 2, 3), listOf(at + 0.002 to 10.01, at to 10.01, at - 0.002 to 10.01), main),
            way(2, listOf(4, 5), listOf(at - 0.002 to 10.0102, at + 0.002 to 10.0102), main).takeIf { otherSide },
            way(3, listOf(2, 6), listOf(at to 10.01, at to 10.009), "\"highway\":\"$sideRoad\"")
        ) + extra
        return RoadData.parseTile(RoadTileStore.tileKey(10.01, 10.01), """{"elements":[${elements.joinToString(",")}]}""", 0L)
    }

    private fun assertKept(tile: RoadTile) {
        assertTrue(tile.lights.any { it.id == 2L })
        assertTrue(tile.doubtfulLights.isEmpty())
    }

    @Test fun aLoneLightWhereADrivewayMeetsOneSideIsHidden() {
        val tile = tile()
        assertTrue(tile.lights.isEmpty())
        assertEquals(listOf(2L), tile.doubtfulLights.map { it.id })
    }

    @Test fun aLightOnTheOtherSideTooIsReal() = assertKept(tile(extra = listOf(node(5, 10.01, 10.0102, light))))

    @Test fun aCrosswalkWithSignalsMakesItReal() = assertKept(tile(extra = listOf(node(8, 10.0101, 10.01, crossing))))

    @Test fun aLightAtAStreetIsReal() = assertKept(tile(sideRoad = "residential"))

    @Test fun aLightOnAnUndividedRoadIsReal() = assertKept(tile(oneway = false, otherSide = false))

    @Test fun aLightOnAOneWayStreetIsReal() = assertKept(tile(otherSide = false))

    @Test fun nextToTheTilesEdgeItIsKept() = assertKept(tile(at = 10.0197))

    @Test fun aRouteLeavesItOutToo() {
        val onRoute = listOf(
            RouteControl(RoadControlType.TRAFFIC_LIGHT, 10.01, 10.01, 100.0),
            RouteControl(RoadControlType.TRAFFIC_LIGHT, 10.012, 10.01, 320.0)
        )
        val wrong = listOf(RoadControlNode(2, RoadControlType.TRAFFIC_LIGHT, 10.01, 10.01))
        assertEquals(listOf(onRoute[1]), NearbyLights.withoutDoubtful(onRoute, wrong))
        assertEquals(onRoute, NearbyLights.withoutDoubtful(onRoute, emptyList()))
    }
}

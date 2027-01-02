package com.kudari.app.bigupdate

import com.kudari.app.speedlimit.LimitSource
import com.kudari.app.speedlimit.RoadData
import com.kudari.app.speedlimit.RoadTile
import com.kudari.app.speedlimit.RoadTileStore
import com.kudari.app.speedlimit.SpeedLimitTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Robolectric: the speed limit parser reads Overpass JSON with org.json. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SpeedLimitRebuildTest {
    @Test fun parsesMaxspeedTags() {
        assertEquals(45, RoadData.parseMaxspeedMph("45 mph"))
        assertEquals(30, RoadData.parseMaxspeedMph("50"))
        assertEquals(35, RoadData.parseMaxspeedMph("35 mph;25 mph"))
        assertNull(RoadData.parseMaxspeedMph("signals"))
        assertNull(RoadData.parseMaxspeedMph("none"))
        assertNull(RoadData.parseMaxspeedMph(null))
    }

    private val overpass = """
        {"elements":[
          {"type":"way","id":1,"nodes":[10,11,12],
           "geometry":[{"lat":30.500,"lon":-97.800},{"lat":30.505,"lon":-97.800},{"lat":30.510,"lon":-97.800}],
           "tags":{"highway":"primary","name":"Bell Blvd","maxspeed":"50 mph"}},
          {"type":"way","id":2,"nodes":[12,13],
           "geometry":[{"lat":30.510,"lon":-97.800},{"lat":30.515,"lon":-97.800}],
           "tags":{"highway":"primary","name":"Bell Blvd"}},
          {"type":"way","id":3,"nodes":[20,21],
           "geometry":[{"lat":30.500,"lon":-97.790},{"lat":30.505,"lon":-97.790}],
           "tags":{"highway":"footway","name":"Trail"}},
          {"type":"way","id":4,"nodes":[30,31],
           "geometry":[{"lat":30.500,"lon":-97.780},{"lat":30.505,"lon":-97.780}],
           "tags":{"highway":"residential","name":"Quiet Ln"}}
        ]}
    """.trimIndent()

    @Test fun parsesOnlyDrivableWays() {
        val ways = RoadData.parseOverpassWays(overpass)
        assertEquals(listOf(1L, 2L, 4L), ways.map { it.id })
        assertEquals(50, ways.first().postedMph(true))
    }

    @Test fun aTileBringsItsTrafficLightsAlongWithItsRoads() {
        val light = """{"type":"node","id":%d,"lat":30.505,"lon":-97.8,"tags":{%s}},"""
        val json = overpass.replace(
            "\"elements\":[",
            "\"elements\":[" +
                light.format(50, "\"highway\":\"traffic_signals\"") +
                light.format(51, "\"highway\":\"traffic_signals\",\"traffic_signals\":\"ramp_meter\"") +
                light.format(52, "\"highway\":\"stop\"")
        )
        val tile = RoadData.parseTile("t", json, 7L)
        assertEquals(listOf(50L), tile.lights.map { it.id })
        assertEquals(listOf(1L, 2L, 4L), tile.ways.map { it.id })
        assertEquals(7L, tile.fetchedAtMs)
        // Tiles saved before lights were asked for simply have none.
        assertTrue(RoadData.parseTile("t", overpass, 0L).lights.isEmpty())
    }

    @Test fun oneRequestAsksForRoadsAndLights() {
        val query = RoadTileStore(null).tileQuery(30.26, -97.76)
        assertTrue(query, query.startsWith("[out:json][timeout:25][bbox:30.26000,-97.76000,30.28000,-97.74000];(way["))
        assertTrue(query, query.contains("node[\"highway\"=\"traffic_signals\"];node[\"highway\"=\"crossing\"][\"crossing\"=\"traffic_signals\"];);out body geom qt;"))
    }

    private fun drive(tracker: SpeedLimitTracker, tile: RoadTile, lat: Double, lng: Double, fixes: Int = 4) =
        (0 until fixes).map { i -> tracker.onFix(lat + i * 0.00005, lng, 40.0, 0.0, 5.0, listOf(tile), 1_000L * (i + 1)) }.last()

    @Test fun postedLimitOnTheMatchedRoad() {
        val tile = RoadTile("t", RoadData.parseOverpassWays(overpass), 0L)
        val r = drive(SpeedLimitTracker(), tile, 30.502, -97.80001)
        assertEquals(50, r.mph)
        assertEquals(LimitSource.POSTED, r.source)
        assertEquals("Bell Blvd", r.roadName)
    }

    @Test fun untaggedPieceInheritsFromTheSameRoad() {
        val tile = RoadTile("t", RoadData.parseOverpassWays(overpass), 0L)
        val r = drive(SpeedLimitTracker(), tile, 30.512, -97.80001)
        assertEquals(50, r.mph)
        assertTrue(r.isPostedOrInferred)
    }

    @Test fun untaggedResidentialIsAnEstimate() {
        val tile = RoadTile("t", RoadData.parseOverpassWays(overpass), 0L)
        val r = drive(SpeedLimitTracker(), tile, 30.502, -97.78001)
        assertEquals(LimitSource.ESTIMATE, r.source)
        assertEquals(RoadData.estimateMph("residential"), r.mph)
    }
}

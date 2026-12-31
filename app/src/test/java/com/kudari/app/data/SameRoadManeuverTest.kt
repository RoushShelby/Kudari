package com.kudari.app.data

import com.kudari.app.navigation.PaceNoteGuidance
import com.kudari.app.navigation.PaceNoteGrader
import com.kudari.app.navigation.RouteManeuver
import com.kudari.app.navigation.VoicePromptPlanner
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Runs with Robolectric for a working org.json, which plain unit tests only have as stubs. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SameRoadManeuverTest {
    private val provider = OsrmRoutingProvider(OkHttpClient())

    private fun step(
        type: String, modifier: String, before: Int, after: Int, name: String, ref: String, meters: Double,
        vararg points: Pair<Double, Double>
    ): JSONObject {
        val coordinates = JSONArray()
        points.forEach { (lat, lng) -> coordinates.put(JSONArray().put(lng).put(lat)) }
        return JSONObject()
            .put("name", name).put("ref", ref).put("distance", meters)
            .put("geometry", JSONObject().put("coordinates", coordinates))
            .put(
                "maneuver",
                JSONObject().put("type", type).put("modifier", modifier)
                    .put("bearing_before", before).put("bearing_after", after)
                    .put("location", JSONArray().put(points[0].second).put(points[0].first))
            )
    }

    private fun parse(vararg steps: JSONObject): List<RouteManeuver> {
        val list = JSONArray()
        steps.forEach { list.put(it) }
        return provider.parseManeuvers(JSONArray().put(JSONObject().put("steps", list)))
    }

    // West along latitude 30.56; 0.001 degrees of longitude is about 95.8 m here.
    private val first = step("depart", "", 0, 270, "University Boulevard", "RM 1431", 191.7, 30.56 to -97.690, 30.56 to -97.692)

    @Test fun aRoadWithSeveralNumbersReadsCleanly() {
        fun roadFor(name: String, ref: String) = parse(
            first, step("turn", "left", 270, 180, name, ref, 191.7, 30.56 to -97.692, 30.558 to -97.692)
        )[1].roadName
        assertEquals("US 183, TX 29", roadFor("", "US 183; TX 29; Loop 332"))
        assertEquals("Main Street (US 183, TX 29)", roadFor("Main Street", "US 183;TX 29"))
        assertEquals("Main Street (RM 1431)", roadFor("Main Street", "RM 1431"))
        assertEquals("US 183", roadFor("US 183", "US 183"))
    }

    @Test fun aSplitOnTheSameRouteNumberIsSpokenAsAKeep() {
        val split = parse(
            first,
            step("fork", "sharp left", 270, 150, "East Whitestone Boulevard", "RM 1431", 191.7, 30.56 to -97.692, 30.56 to -97.694)
        )[1]
        assertTrue(split.sameRoad)
        assertEquals(0, split.routeAngleDeg)
        val note = PaceNoteGrader.grade(split)!!
        val said = VoicePromptPlanner.modernCall(
            PaceNoteGuidance(note, 100.0, split.roadName, sameRoad = split.sameRoad), null, useMetric = false
        )
        assertEquals("Keep left to stay on East Whitestone Boulevard (RM 1431).", said)
    }

    @Test fun aShortUnnamedPieceDoesNotEndTheRoad() {
        val maneuvers = parse(
            first,
            step("continue", "straight", 270, 270, "", "", 47.9, 30.56 to -97.692, 30.56 to -97.6925),
            step("turn", "slight left", 270, 265, "East Whitestone Boulevard", "RM 1431", 95.8, 30.56 to -97.6925, 30.56 to -97.6935)
        )
        assertTrue(maneuvers[2].sameRoad)
    }

    @Test fun anotherRoadIsATurnOntoIt() {
        val turn = parse(
            first,
            step("turn", "left", 270, 180, "North Mays Street", "", 111.3, 30.56 to -97.692, 30.559 to -97.692)
        )[1]
        assertFalse(turn.sameRoad)
        assertEquals(-90, turn.routeAngleDeg)
        assertEquals("Turn left", PaceNoteGrader.grade(turn)!!.instruction)
    }

    @Test fun freewaysAreKnownFromTheRoadBefore() {
        fun ramp(roadClass: String): RouteManeuver {
            val before = JSONObject(first.toString()).put(
                "intersections", JSONArray().put(JSONObject().put("classes", JSONArray().put(roadClass)))
            )
            return parse(before, step("off ramp", "slight left", 270, 255, "", "", 95.8, 30.56 to -97.692, 30.56 to -97.693))[1]
        }
        assertTrue(ramp("motorway").fromFreeway)
        assertFalse(ramp("restricted").fromFreeway)
    }

    @Test fun theRouterIsToldWhichWayTheCarIsGoing() {
        assertEquals("&bearings=350,50;", provider.osrmBearings(-10, 2))
        assertEquals("&bearings=90,50;;", provider.osrmBearings(90, 3))
        assertEquals("", provider.osrmBearings(null, 2))
        val body = provider.buildValhallaRequest(listOf(-97.0 to 30.0, -97.1 to 30.1), false, false, 90)
        assertEquals(90, body.getJSONArray("locations").getJSONObject(0).getInt("heading"))
        assertFalse(body.getJSONArray("locations").getJSONObject(1).has("heading"))
    }

    @Test fun roadLabelsMatchByNameOrRouteNumber() {
        val road = OsrmRoutingProvider.RoadLabel("University Boulevard", null)
        assertTrue(road.sameAs(OsrmRoutingProvider.RoadLabel("University Boulevard", "RM 1431")))
        assertTrue(OsrmRoutingProvider.RoadLabel(null, "US 183; TX 29").sameAs(OsrmRoutingProvider.RoadLabel("Main Street", "TX 29")))
        assertFalse(OsrmRoutingProvider.RoadLabel(null, null).sameAs(OsrmRoutingProvider.RoadLabel(null, null)))
    }
}

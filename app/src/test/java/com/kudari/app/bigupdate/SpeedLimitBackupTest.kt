package com.kudari.app.bigupdate

import com.kudari.app.data.encodeSpeedSamplesJson
import com.kudari.app.data.parseSpeedSamplesJson
import com.kudari.app.model.SpeedLimits
import com.kudari.app.model.SpeedSample
import com.kudari.app.speedlimit.LimitSource
import com.kudari.app.speedlimit.RoadTileStore
import com.kudari.app.speedlimit.SpeedLimitEngine
import com.kudari.app.speedlimit.SpeedLimitFixStore
import com.kudari.app.speedlimit.SpeedLimitReading
import com.kudari.app.speedlimit.TomTomSpeedLimits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Robolectric: TomTom answers are read with org.json. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SpeedLimitBackupTest {
    @Test fun readsTomTomLimits() {
        assertEquals(45, TomTomSpeedLimits.parseLimit("45.00MPH"))
        assertEquals(50, TomTomSpeedLimits.parseLimit("80.00KPH"))
        assertNull(TomTomSpeedLimits.parseLimit("0.00MPH"))
        assertNull(TomTomSpeedLimits.parseLimit(""))
        assertNull(TomTomSpeedLimits.parseLimit(null))

        val body = """{"summary":{},"addresses":[{"address":{"streetName":"Bell Blvd","speedLimit":"50.00MPH"},"position":"30.5,-97.8"}]}"""
        val (mph, street) = TomTomSpeedLimits.parse(body)
        assertEquals(50, mph)
        assertEquals("Bell Blvd", street)
        assertEquals(null to null, TomTomSpeedLimits.parse("""{"addresses":[]}"""))
        assertEquals(null to null, TomTomSpeedLimits.parse("<html>"))
    }

    @Test fun rejectsBrokenOverpassAnswers() {
        assertTrue(RoadTileStore.isUsableAnswer("""{"version":0.6,"elements":[]}"""))
        assertFalse(RoadTileStore.isUsableAnswer("<?xml version=\"1.0\"?><osm><remark>runtime error: open64</remark></osm>"))
        assertFalse(RoadTileStore.isUsableAnswer("""{"elements":[],"remark":"runtime error: Query timed out"}"""))
        assertFalse(RoadTileStore.isUsableAnswer(""))
    }

    @Test fun tomTomFillsInWhenOpenStreetMapHasNoSignedLimit() {
        val engine = SpeedLimitEngine(null)
        val answer = TomTomSpeedLimits.Answer(40, "Main St", 30.5, -97.8, 0.0, 0L)
        val est = SpeedLimitReading(30, LimitSource.ESTIMATE, null, 7L, "residential")
        val combined = engine.combine(est, answer)
        assertEquals(40, combined.mph)
        assertEquals(LimitSource.POSTED, combined.source)
        assertEquals("Main St", combined.roadName)

        // No road data at all: TomTom alone still gives a sign.
        assertEquals(40, engine.combine(SpeedLimitReading.NONE, answer).mph)

        // A signed limit from OpenStreetMap wins.
        val posted = SpeedLimitReading(55, LimitSource.POSTED, "US 183", 8L, "trunk")
        assertEquals(55, engine.combine(posted, answer).mph)

        // TomTom without a limit leaves the estimate as it is.
        assertEquals(est, engine.combine(est, answer.copy(mph = null)))
    }

    @Test fun tomTomAboutAnotherStreetDoesNotReplaceAnEstimate() {
        val engine = SpeedLimitEngine(null)
        // Just turned off a 55 road: TomTom's last answer is still about the old road.
        val est = SpeedLimitReading(30, LimitSource.ESTIMATE, "Cottonwood Creek Trail", 7L, "residential")
        val old = TomTomSpeedLimits.Answer(55, "Lakeline Boulevard", 30.5, -97.8, 0.0, 0L)
        assertEquals(est, engine.combine(est, old))
        // The same street, or an answer with no street name, still fills in.
        assertEquals(35, engine.combine(est, old.copy(mph = 35, street = "Cottonwood Creek Trl")).mph)
        assertEquals(35, engine.combine(est, old.copy(mph = 35, street = null)).mph)
    }

    @Test fun tomTomAnswerOnlyAppliesNearby() {
        val tt = TomTomSpeedLimits("")
        assertNull(tt.current(30.5, -97.8, 0.0, 0L))
        assertTrue(TomTomSpeedLimits.metersBetween(30.5, -97.8, 30.51, -97.8) in 1_100.0..1_120.0)
    }

    @Test fun tomTomCorrectsALimitBorrowedFromTheSameRoad() {
        val engine = SpeedLimitEngine(null)
        // OpenStreetMap only has 35 on the next piece of Westinghouse; TomTom has 45 posted here.
        val inferred = SpeedLimitReading(35, LimitSource.INFERRED, "Westinghouse Road", 9L, "secondary")
        val answer = TomTomSpeedLimits.Answer(45, "Westinghouse Rd", 30.6, -97.7, 90.0, 0L)
        val combined = engine.combine(inferred, answer)
        assertEquals(45, combined.mph)
        assertEquals(LimitSource.POSTED, combined.source)
        assertEquals("Westinghouse Road", combined.roadName)

        // TomTom's last answer is for the road the car just turned off: keep the borrowed limit.
        assertEquals(inferred, engine.combine(inferred, answer.copy(street = "Inner Loop")))
        // No street name to compare, or nothing to add: keep it too.
        assertEquals(inferred, engine.combine(inferred, answer.copy(street = null)))
        assertEquals(inferred, engine.combine(inferred, answer.copy(mph = 35)))

        assertTrue(engine.sameStreet("W Westinghouse Rd", "Westinghouse Road"))
        assertFalse(engine.sameStreet("Main St", null))
    }

    @Test fun tomTomCorrectsAnOutOfDateSignedLimitOnTheSameStreet() {
        val engine = SpeedLimitEngine(null)
        // OpenStreetMap has 35 signed on Westinghouse Road east of Park Central; 45 is posted.
        val posted = SpeedLimitReading(35, LimitSource.POSTED, "Westinghouse Road", 11L, "secondary")
        val answer = TomTomSpeedLimits.Answer(45, "Westinghouse Rd", 30.588, -97.65, 70.0, 0L, osmMphAtAsk = 35)
        val combined = engine.combine(posted, answer)
        assertEquals(45, combined.mph)
        assertEquals(LimitSource.POSTED, combined.source)
        assertEquals("Westinghouse Road", combined.roadName)

        // Another street, or no street name: keep OpenStreetMap's limit.
        assertEquals(posted, engine.combine(posted, answer.copy(street = "Park Central Blvd")))
        assertEquals(posted, engine.combine(posted, answer.copy(street = null)))
        // Asked before the car entered this signed stretch (OpenStreetMap said 50 then): ignore it.
        assertEquals(posted, engine.combine(posted, answer.copy(osmMphAtAsk = 50)))
        // A big gap usually means TomTom matched the freeway beside a frontage road.
        val frontage = SpeedLimitReading(50, LimitSource.POSTED, "North Interstate 35", 12L, "secondary")
        val freeway = TomTomSpeedLimits.Answer(70, "North Interstate 35 Frontage Rd", 30.56, -97.69, 0.0, 0L, osmMphAtAsk = 50)
        assertEquals(frontage, engine.combine(frontage, freeway))
        assertEquals(60, engine.combine(frontage, freeway.copy(mph = 60)).mph)
    }

    @Test fun aSignedLimitIsNotRaisedByOneStep() {
        val engine = SpeedLimitEngine(null)
        // Westinghouse Road west of FM 1460: 45 is posted and in OpenStreetMap, and 50 was shown.
        val posted = SpeedLimitReading(45, LimitSource.POSTED, "Westinghouse Road", 21L, "secondary")
        val answer = TomTomSpeedLimits.Answer(50, "Westinghouse Rd", 30.59, -97.66, 250.0, 0L, osmMphAtAsk = 45)
        assertEquals(posted, engine.combine(posted, answer))
        // One step lower is still taken.
        assertEquals(40, engine.combine(posted, answer.copy(mph = 40)).mph)
        // A raise saved by an earlier version no longer shows.
        engine.remember(posted, answer, posted.copy(mph = 50), 1_000L)
        assertEquals(45, engine.withSavedFix(posted, 2_000L).mph)
    }

    @Test fun savedRoadDataIsRefreshedByItsFetchDate() {
        val now = 100L * 24 * 60 * 60 * 1000
        assertFalse(RoadTileStore.needsRefresh(now - RoadTileStore.REFRESH_AFTER_MS + 1, now))
        assertTrue(RoadTileStore.needsRefresh(now - RoadTileStore.REFRESH_AFTER_MS - 1, now))

        val dir = java.nio.file.Files.createTempDirectory("tiles").toFile()
        try {
            val tile = java.io.File(dir, "1_2.json.gz").apply { writeText("x") }
            // Tiles from before the change have no real fetch date, so they all count as old, once.
            RoadTileStore.markOldTiles(dir)
            assertTrue(RoadTileStore.needsRefresh(tile.lastModified(), System.currentTimeMillis()))
            tile.writeText("y")
            tile.setLastModified(System.currentTimeMillis())
            RoadTileStore.markOldTiles(dir)
            assertFalse(RoadTileStore.needsRefresh(tile.lastModified(), System.currentTimeMillis()))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun tomTomFixIsRememberedForTheNextDrive() {
        val engine = SpeedLimitEngine(null)
        val posted = SpeedLimitReading(35, LimitSource.POSTED, "Westinghouse Road", 11L, "secondary")
        val answer = TomTomSpeedLimits.Answer(45, "Westinghouse Rd", 30.588, -97.65, 70.0, 0L, osmMphAtAsk = 35)
        val live = engine.combine(posted, answer)
        engine.remember(posted, answer, live, 1_000L)
        // Next drive, no TomTom answer yet (or no signal): the saved fix shows.
        assertEquals(45, engine.withSavedFix(posted, 2_000L).mph)
        assertEquals(LimitSource.POSTED, engine.withSavedFix(posted, 2_000L).source)
        // The map data changed since: the fix no longer applies.
        assertEquals(40, engine.withSavedFix(posted.copy(mph = 40), 2_000L).mph)
        // Older than 30 days: dropped.
        assertEquals(35, engine.withSavedFix(posted, 1_000L + SpeedLimitFixStore.TTL_MS + 1).mph)
        // TomTom later agrees with OpenStreetMap: the saved fix is dropped.
        engine.remember(posted, answer, live, 3_000L)
        val agrees = answer.copy(mph = 35)
        engine.remember(posted, agrees, engine.combine(posted, agrees), 4_000L)
        assertEquals(35, engine.withSavedFix(posted, 5_000L).mph)
        // An answer about another street is never saved.
        val other = answer.copy(street = "Park Central Blvd")
        engine.remember(posted, other, engine.combine(posted, other), 6_000L)
        assertEquals(35, engine.withSavedFix(posted, 7_000L).mph)
    }

    @Test fun savedFixesRoundTrip() {
        val fixes = mapOf(
            11L to SpeedLimitFixStore.Fix(45, 35, 123L),
            12L to SpeedLimitFixStore.Fix(60, null, 456L)
        )
        assertEquals(fixes, SpeedLimitFixStore.decode(SpeedLimitFixStore.encode(fixes)))
        assertTrue(SpeedLimitFixStore.decode("junk\n1,2\n").isEmpty())
    }

    @Test fun samplesRememberWhetherTheLimitWasKnown() {
        val samples = listOf(
            SpeedSample(1L, 40.0, 45.0, 0.0),
            SpeedSample(2L, 50.0, 45.0, 0.0, limitKnown = false)
        )
        val back = parseSpeedSamplesJson(encodeSpeedSamplesJson(samples))
        assertEquals(listOf(true, false), back.map { it.limitKnown })
        // Older trips have no flag and read as known, as before.
        assertTrue(parseSpeedSamplesJson("""[{"t":1,"speed":30,"limit":45}]""").single().limitKnown)
        assertFalse(SpeedSample.fromMap(samples[1].toFirestoreMap()).limitKnown)
        assertTrue(SpeedSample.fromMap(mapOf("t" to 1, "speed" to 30.0, "limit" to 45.0)).limitKnown)
    }

    @Test fun onlyRealLimitsCountAsKnown() {
        val was = SpeedLimits.enabled
        try {
            SpeedLimits.enabled = true
            assertTrue(SpeedLimits.isKnown(fromRoadTag = true, offRoad = false, manualOverride = false))
            assertTrue(SpeedLimits.isKnown(fromRoadTag = false, offRoad = false, manualOverride = true))
            assertFalse(SpeedLimits.isKnown(fromRoadTag = false, offRoad = false, manualOverride = false))
            assertFalse(SpeedLimits.isKnown(fromRoadTag = true, offRoad = true, manualOverride = false))
            // Limits switched off (as on Dec 10 to 16): nothing is known, the default is not a limit.
            SpeedLimits.enabled = false
            assertFalse(SpeedLimits.isKnown(fromRoadTag = true, offRoad = false, manualOverride = true))
        } finally {
            SpeedLimits.enabled = was
        }
    }
}

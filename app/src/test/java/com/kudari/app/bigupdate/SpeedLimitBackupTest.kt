package com.kudari.app.bigupdate

import com.kudari.app.speedlimit.LimitSource
import com.kudari.app.speedlimit.RoadTileStore
import com.kudari.app.speedlimit.SpeedLimitEngine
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

    @Test fun tomTomAnswerOnlyAppliesNearby() {
        val tt = TomTomSpeedLimits("")
        assertNull(tt.current(30.5, -97.8, 0.0, 0L))
        assertTrue(TomTomSpeedLimits.metersBetween(30.5, -97.8, 30.51, -97.8) in 1_100.0..1_120.0)
    }
}

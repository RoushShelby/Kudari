package com.kudari.app.data

import com.kudari.app.model.DriveTrip
import com.kudari.app.model.RoutePointSample
import com.kudari.app.model.SpeedSample
import com.kudari.app.model.Timestamp
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Date

class GpxTimesTest {
    /** Noon, UTC. */
    private val savedAt = 1_798_718_400_000L

    private fun times(trip: DriveTrip) =
        Regex("<trkpt[^>]*><time>[^T]*T([0-9:]+)Z").findAll(GpxCodec.tripToGpx(trip)).map { it.groupValues[1] }.toList()

    @Test fun anExportedDriveEndsWhenItWasSavedAndShowsItsStops() {
        // A minute of driving, a minute at a light, a minute of driving.
        val samples = (1L..180L).map { SpeedSample(it, if (it in 61..120) 0.0 else 30.0, 45.0, 0.0) }
        val points = (0..4).map { RoutePointSample(30.0 + it * 0.001, -97.0, 30.0) }
        val at = times(
            DriveTrip(
                id = "t", durationSeconds = 180L, createdAt = Timestamp(Date(savedAt)),
                speedSamples = samples.map { it.toFirestoreMap() }, routePoints = points.map { it.toFirestoreMap() }
            )
        )
        assertEquals(5, at.size)
        assertEquals("11:57:01", at.first())
        assertEquals("12:00:00", at.last())
        assertEquals("11:57:30", at[1])
        assertEquals("11:59:30", at[3])
    }

    @Test fun aDriveWithoutSpeedsIsSpreadEvenly() {
        val points = (0..2).map { RoutePointSample(30.0 + it * 0.001, -97.0, 30.0) }
        val at = times(
            DriveTrip(id = "t", durationSeconds = 60L, createdAt = Timestamp(Date(savedAt)), routePoints = points.map { it.toFirestoreMap() })
        )
        assertEquals(listOf("11:59:00", "11:59:30", "12:00:00"), at)
    }
}

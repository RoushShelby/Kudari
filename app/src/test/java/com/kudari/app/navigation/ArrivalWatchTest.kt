package com.kudari.app.navigation

import com.kudari.app.model.GeoPointData
import com.kudari.app.navigation.ArrivalWatch.State
import org.junit.Assert.assertEquals
import org.junit.Test

class ArrivalWatchTest {
    private val watch = ArrivalWatch()
    private val routeEnd = GeoPointData(30.0, -97.0)
    /** The place itself is about 60 m north of where the road ends. */
    private val placeLat = 30.00054
    private var clock = 1_000_000L

    private fun metersNorth(m: Double) = 30.0 + m / 111_195.0

    /** The car, [north] meters from the end of the road and [offset] meters from the route's line. */
    private fun fix(north: Double, mph: Double, remaining: Double, offset: Double, seconds: Long = 1): State {
        clock += seconds * 1_000
        return watch.onFix(
            GeoPointData(metersNorth(north), -97.0, speedMph = mph, timestampMs = clock),
            placeLat, -97.0, routeEnd, remaining, offset
        )
    }

    @Test fun parkingNearThePlaceIsArrivedAndCirclingStaysQuiet() {
        assertEquals(State.DRIVING, fix(-200.0, 35.0, 200.0, 3.0))
        assertEquals(State.DRIVING, fix(-20.0, 20.0, 20.0, 3.0))
        assertEquals(State.ARRIVED, fix(-10.0, 8.0, 10.0, 3.0))
        assertEquals(State.ARRIVED, fix(50.0, 9.0, 0.0, 50.0))
        assertEquals(State.ARRIVED, fix(220.0, 12.0, 0.0, 220.0))
    }

    @Test fun turningIntoTheLotBeforeTheEndOfTheRouteIsArrived() {
        assertEquals(State.ARRIVED, fix(40.0, 7.0, 180.0, 45.0))
    }

    @Test fun waitingAtALightJustShortIsStillDriving() {
        assertEquals(State.DRIVING, fix(-80.0, 0.0, 80.0, 4.0))
        assertEquals(State.DRIVING, fix(-80.0, 0.0, 80.0, 4.0, seconds = 200))
        // So missing the last turn still gets new directions.
        assertEquals(State.DRIVING, fix(-80.0, 30.0, 80.0, 60.0))
    }

    @Test fun passingAtSpeedIsNotArriving() {
        assertEquals(State.DRIVING, fix(-10.0, 45.0, 10.0, 3.0))
        assertEquals(State.DRIVING, fix(90.0, 45.0, 0.0, 90.0))
    }

    @Test fun rollingPastSlowlyThenDrivingOnGetsDirectionsBack() {
        assertEquals(State.ARRIVED, fix(-10.0, 8.0, 10.0, 3.0))
        assertEquals(State.DRIVING, fix(200.0, 30.0, 0.0, 200.0))
    }

    @Test fun drivingOffAfterParkingEndsTheTrip() {
        assertEquals(State.ARRIVED, fix(-10.0, 8.0, 10.0, 3.0))
        assertEquals(State.ARRIVED, fix(50.0, 0.0, 0.0, 50.0))
        assertEquals(State.ARRIVED, fix(50.0, 0.0, 0.0, 50.0, seconds = 600))
        assertEquals(State.ARRIVED, fix(60.0, 12.0, 0.0, 60.0))
        assertEquals(State.LEFT, fix(400.0, 20.0, 0.0, 400.0))
    }

    @Test fun anotherPlaceStartsOver() {
        assertEquals(State.ARRIVED, fix(-10.0, 0.0, 10.0, 3.0))
        clock += 300_000
        val far = GeoPointData(30.5, -97.0)
        val next = watch.onFix(
            GeoPointData(30.0, -97.0, speedMph = 30.0, timestampMs = clock), 30.5, -97.0, far, 50_000.0, 5.0
        )
        assertEquals(State.DRIVING, next)
    }
}

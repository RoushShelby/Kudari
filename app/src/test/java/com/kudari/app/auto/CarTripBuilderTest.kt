package com.kudari.app.auto

import android.content.Context
import androidx.car.app.model.Distance
import androidx.test.core.app.ApplicationProvider
import com.kudari.app.model.CongestionLevel
import com.kudari.app.model.DestinationSuggestion
import com.kudari.app.model.RecordingState
import com.kudari.app.model.RouteOption
import com.kudari.app.navigation.PaceDirection
import com.kudari.app.navigation.PaceNote
import com.kudari.app.navigation.PaceNoteGrade
import com.kudari.app.navigation.PaceNoteGuidance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CarTripBuilderTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private val route = RouteOption(
        id = "r1",
        name = "Fastest",
        distanceMeters = 10_000.0,
        durationSeconds = 600L,
        trafficDelaySeconds = 0L,
        congestionLevel = CongestionLevel.CLEAR,
        points = emptyList(),
        recommended = true,
        sourceLabel = "OSRM"
    )

    private val destination = DestinationSuggestion(
        displayName = "123 Summit Rd, Austin, TX",
        shortName = "Summit Lookout",
        lat = 30.39,
        lng = -97.72,
        label = "Lookout"
    )

    private fun guidance(
        distanceToTurnMeters: Double = 400.0,
        remainingMeters: Double = 5_000.0,
        roadName: String? = "Lime Creek Rd",
        offRoute: Boolean = false
    ) = PaceNoteGuidance(
        note = PaceNote(PaceNoteGrade.THREE, PaceDirection.LEFT, turnAngleDeg = -70),
        distanceToTurnMeters = distanceToTurnMeters,
        roadName = roadName,
        remainingMeters = remainingMeters,
        offRoute = offRoute
    )

    @Test
    fun destinationEstimateUsesRemainingMetersAndScaledEta() {
        val g = guidance(remainingMeters = 5_000.0)
        val snap = AutoTelemetrySnapshot(
            recordingState = RecordingState.RECORDING,
            useMetricUnits = true,
            activeRoute = route,
            selectedDestination = destination,
            paceNote = g
        )
        val nowMs = 1_700_000_000_000L
        val utc = TimeZone.getTimeZone("UTC")

        val estimate = CarTripBuilder.destinationEstimate(snap, g, nowMs = nowMs, timeZone = utc)

        assertEquals(300L, estimate.remainingTimeSeconds)
        assertNotNull(estimate.remainingDistance)
        assertEquals(Distance.UNIT_KILOMETERS, estimate.remainingDistance!!.displayUnit)
        assertEquals(5.0, estimate.remainingDistance!!.displayDistance, 0.01)
        assertEquals(nowMs + 300_000L, estimate.arrivalTimeAtDestination!!.timeSinceEpochMillis)
    }

    @Test
    fun destinationEstimateSupportsImperialUnitsAndFallbackSpeed() {
        val g = guidance(remainingMeters = 1_609.344)
        val snap = AutoTelemetrySnapshot(
            recordingState = RecordingState.RECORDING,
            useMetricUnits = false,
            activeRoute = null,
            selectedDestination = destination,
            paceNote = g
        )

        val estimate = CarTripBuilder.destinationEstimate(
            snap,
            g,
            nowMs = 1_700_000_000_000L,
            timeZone = TimeZone.getTimeZone("UTC")
        )

        assertEquals(Distance.UNIT_MILES, estimate.remainingDistance!!.displayUnit)
        assertEquals(1.0, estimate.remainingDistance!!.displayDistance, 0.01)
        assertTrue(estimate.remainingTimeSeconds > 0L)
    }

    @Test
    fun buildTripPopulatesStepDistanceRoadAndDestinationEstimate() {
        val g = guidance(distanceToTurnMeters = 400.0, remainingMeters = 5_000.0, roadName = "Lime Creek Rd")
        val snap = AutoTelemetrySnapshot(
            recordingState = RecordingState.RECORDING,
            useMetricUnits = true,
            activeRoute = route,
            selectedDestination = destination,
            paceNote = g
        )
        val nowMs = 1_700_000_000_000L
        val utc = TimeZone.getTimeZone("UTC")

        val trip = CarTripBuilder.buildTrip(context, snap, nowMs = nowMs, timeZone = utc)

        assertFalse(trip.isLoading)
        assertEquals("Lime Creek Rd", trip.currentRoad?.toString())
        assertEquals(1, trip.steps.size)
        assertEquals("Lime Creek Rd", trip.steps.first().road?.toString())
        assertTrue(trip.steps.first().cue?.toString().orEmpty().contains("Turn left"))
        assertEquals(1, trip.stepTravelEstimates.size)
        assertEquals(400.0, trip.stepTravelEstimates.first().remainingDistance!!.displayDistance, 0.5)
        assertEquals(1, trip.destinations.size)
        assertEquals("Lookout", trip.destinations.first().name?.toString())
        assertEquals("123 Summit Rd, Austin, TX", trip.destinations.first().address?.toString())
        assertEquals(1, trip.destinationTravelEstimates.size)
        assertEquals(300L, trip.destinationTravelEstimates.first().remainingTimeSeconds)
        assertEquals(5.0, trip.destinationTravelEstimates.first().remainingDistance!!.displayDistance, 0.01)
    }

    @Test
    fun reroutingBuildsLoadingTripWithoutStepsOrDestinations() {
        val snap = AutoTelemetrySnapshot(
            recordingState = RecordingState.RECORDING,
            activeRoute = route,
            selectedDestination = destination,
            paceNote = guidance(),
            rerouting = true
        )

        val trip = CarTripBuilder.buildTrip(context, snap)

        assertTrue(trip.isLoading)
        assertTrue(trip.steps.isEmpty())
        assertTrue(trip.destinations.isEmpty())
    }

    @Test
    fun offRouteBuildsLoadingTripWithoutStepsOrDestinations() {
        val snap = AutoTelemetrySnapshot(
            recordingState = RecordingState.RECORDING,
            activeRoute = route,
            selectedDestination = destination,
            paceNote = guidance(offRoute = true),
            rerouting = false
        )

        val trip = CarTripBuilder.buildTrip(context, snap)

        assertTrue(trip.isLoading)
        assertTrue(trip.steps.isEmpty())
        assertTrue(trip.destinations.isEmpty())
    }

    @Test
    fun throttleAllowsImmediateFirstCallThenAtMostOncePerSecond() {
        val throttle = CarTripUpdateThrottle(minIntervalMs = 1_000L)

        assertTrue(throttle.shouldSend(1_000L))
        assertFalse(throttle.shouldSend(1_000L))
        assertFalse(throttle.shouldSend(1_500L))
        assertFalse(throttle.shouldSend(1_999L))
        assertTrue(throttle.shouldSend(2_000L))
        assertFalse(throttle.shouldSend(2_500L))

        throttle.reset()
        assertTrue(throttle.shouldSend(2_500L))
    }

    @Test
    fun stepRemainingSecondsScalesWithTotalRemaining() {
        assertEquals(0L, CarTripBuilder.stepRemainingSeconds(0.0, 5_000.0, 300L))
        assertEquals(30L, CarTripBuilder.stepRemainingSeconds(500.0, 5_000.0, 300L))
        assertEquals(300L, CarTripBuilder.stepRemainingSeconds(6_000.0, 5_000.0, 300L))
    }
}

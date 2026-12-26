package com.kudari.app.auto

import android.content.Context
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.Distance
import androidx.car.app.navigation.model.NavigationTemplate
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
import org.junit.Assert.assertNull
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
        intoNote: PaceNote? = null,
        offRoute: Boolean = false
    ) = PaceNoteGuidance(
        note = PaceNote(PaceNoteGrade.THREE, PaceDirection.LEFT, turnAngleDeg = -70),
        distanceToTurnMeters = distanceToTurnMeters,
        roadName = roadName,
        intoNote = intoNote,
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
    fun buildTripOmitsCurrentRoadKeepsStepRoadAndIncludesIntoCue() {
        val g = guidance(
            distanceToTurnMeters = 400.0,
            remainingMeters = 5_000.0,
            roadName = "Lime Creek Rd",
            intoNote = PaceNote(PaceNoteGrade.SQUARE, PaceDirection.RIGHT, turnAngleDeg = 90)
        )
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
        assertNull(trip.currentRoad)
        assertEquals(1, trip.steps.size)
        assertEquals("Lime Creek Rd", trip.steps.first().road?.toString())
        assertEquals("Turn left onto Lime Creek Rd · 3 Left, into Sq Right", trip.steps.first().cue?.toString())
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
    fun idleDestinationAndRouteProvideFullRouteEstimateWithoutGuiding() {
        val snap = AutoTelemetrySnapshot(
            recordingState = RecordingState.IDLE,
            useMetricUnits = true,
            activeRoute = route,
            selectedDestination = destination,
            paceNote = null
        )
        val nowMs = 1_700_000_000_000L
        val utc = TimeZone.getTimeZone("UTC")

        assertFalse(CarTripBuilder.shouldGuide(snap, activelyNavigating = false))
        val estimate = CarTripBuilder.templateDestinationEstimate(snap, nowMs = nowMs, timeZone = utc)
        assertNotNull(estimate)
        assertEquals(600L, estimate!!.remainingTimeSeconds)
        assertEquals(Distance.UNIT_KILOMETERS, estimate.remainingDistance!!.displayUnit)
        assertEquals(10.0, estimate.remainingDistance!!.displayDistance, 0.01)
        assertEquals(nowMs + 600_000L, estimate.arrivalTimeAtDestination!!.timeSinceEpochMillis)

        val template = NavigationTemplate.Builder()
            .setActionStrip(
                ActionStrip.Builder()
                    .addAction(Action.Builder().setTitle("Start").setOnClickListener {}.build())
                    .build()
            )
            .setDestinationTravelEstimate(estimate)
            .build()
        assertEquals(estimate, template.destinationTravelEstimate)
        assertNull(template.navigationInfo)
    }

    @Test
    fun templateRefreshTrackerRefreshesWhenArrivalMinuteAdvancesInTraffic() {
        val tracker = CarTemplateRefreshTracker(minIntervalMs = 1_000L)
        val snap = AutoTelemetrySnapshot(
            recordingState = RecordingState.RECORDING,
            useMetricUnits = true,
            activeRoute = route,
            selectedDestination = destination,
            paceNote = guidance(distanceToTurnMeters = 400.0, remainingMeters = 5_000.0)
        )
        // Aligned to exact minute boundary: arrival is 10:05:00
        val baseWallMs = 1_700_000_040_000L // multiple of 60_000
        assertEquals(0L, baseWallMs % 60_000L)

        // First observation refreshes
        assertTrue(tracker.shouldRefresh(snap, guiding = true, nowElapsedMs = 1_000L, nowWallMs = baseWallMs))
        // Still same arrival minute 20s later -> no refresh
        assertFalse(tracker.shouldRefresh(snap, guiding = true, nowElapsedMs = 21_000L, nowWallMs = baseWallMs + 20_000L))
        // Still same arrival minute at 59s -> no refresh
        assertFalse(tracker.shouldRefresh(snap, guiding = true, nowElapsedMs = 60_000L, nowWallMs = baseWallMs + 59_000L))
        // Arrival minute rolls over at +60s -> refreshes even though turn & distance did not change
        assertTrue(tracker.shouldRefresh(snap, guiding = true, nowElapsedMs = 61_000L, nowWallMs = baseWallMs + 60_000L))
        // Another minute change inside 1s throttle window -> throttled
        assertFalse(tracker.shouldRefresh(snap, guiding = true, nowElapsedMs = 61_500L, nowWallMs = baseWallMs + 120_000L))
        // Once 1s passes -> refreshes
        assertTrue(tracker.shouldRefresh(snap, guiding = true, nowElapsedMs = 62_000L, nowWallMs = baseWallMs + 120_000L))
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

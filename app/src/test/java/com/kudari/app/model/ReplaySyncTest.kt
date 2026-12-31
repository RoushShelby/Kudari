package com.kudari.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplaySyncTest {
    private fun samples(vararg mph: Double) = mph.mapIndexed { i, v -> SpeedSample(i + 1L, v, 45.0, 0.0) }
    private fun road(points: Int) = (0 until points).map { RoutePointSample(30.0 + it * 0.0001, -97.0, 30.0) }

    @Test fun aSteadyDriveRunsEvenly() {
        val sync = ReplaySync(samples(*DoubleArray(101) { 30.0 }), road(51))
        for (p in listOf(0f, 0.25f, 0.5f, 0.9f, 1f)) assertEquals(p, sync.routeFraction(p), 0.001f)
    }

    @Test fun theCarWaitsAtTheLight() {
        // 50 seconds of driving, 100 seconds at a light, 50 seconds of driving.
        val mph = DoubleArray(201) { if (it in 51..150) 0.0 else 30.0 }
        val sync = ReplaySync(samples(*mph), road(101))
        val atLight = sync.routeFraction(0.3f)
        assertEquals(0.5f, atLight, 0.01f)
        assertEquals(atLight, sync.routeFraction(0.7f), 0.001f)
        assertEquals(0.25f, sync.routeFraction(0.125f), 0.01f)
        assertEquals(1f, sync.routeFraction(1f), 0f)
    }

    @Test fun pointsFurtherApartAreCrossedFaster() {
        // The second half of the points covers three times the ground.
        val route = road(11) + (1..10).map { RoutePointSample(30.001 + it * 0.0003, -97.0, 30.0) }
        val sync = ReplaySync(samples(*DoubleArray(101) { 30.0 }), route)
        assertEquals(0.5f, sync.routeFraction(0.25f), 0.01f)
    }

    @Test fun everyPointKnowsWhenTheCarWasThere() {
        val mph = DoubleArray(201) { if (it in 51..150) 0.0 else 30.0 }
        val at = ReplaySync(samples(*mph), road(101)).secondsAtPoints()!!
        assertEquals(1.0, at.first(), 0.01)
        assertEquals(26.0, at[25], 1.0)
        // The next points come after the wait.
        assertTrue(at[49] < 52.0)
        assertTrue(at[52] > 150.0)
        assertEquals(201.0, at.last(), 0.01)
        assertTrue(at.zipWithNext().all { (a, b) -> b >= a })
        assertEquals(null, ReplaySync(emptyList(), road(5)).secondsAtPoints())
    }

    @Test fun itNeverRunsBackwards() {
        val mph = DoubleArray(400) { (it * 37 % 60).toDouble() }
        val sync = ReplaySync(samples(*mph), road(77))
        val steps = (0..1_000).map { sync.routeFraction(it / 1_000f) }
        assertEquals(0f, steps.first(), 0f)
        assertEquals(1f, steps.last(), 0f)
        assertTrue(steps.zipWithNext().all { (a, b) -> b >= a })
    }

    @Test fun drivesWithoutSpeedOrRouteStillPlay() {
        assertEquals(0.4f, ReplaySync(emptyList(), road(5)).routeFraction(0.4f), 0f)
        assertEquals(0.4f, ReplaySync(samples(0.0, 0.0, 0.0), road(5)).routeFraction(0.4f), 0f)
        assertEquals(0.4f, ReplaySync(samples(30.0, 30.0), emptyList()).routeFraction(0.4f), 0f)
    }
}

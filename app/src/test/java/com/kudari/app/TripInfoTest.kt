package com.kudari.app

import com.kudari.app.navigation.TripInfo
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class TripInfoTest {
    private val utc = TimeZone.getTimeZone("UTC")

    @Test fun timeLeftScalesWithRouteStillAhead() {
        assertEquals(600L, TripInfo.remainingSeconds(1200L, 20_000.0, 10_000.0))
        assertEquals(1200L, TripInfo.remainingSeconds(1200L, 20_000.0, 25_000.0))
        assertEquals(0L, TripInfo.remainingSeconds(1200L, 20_000.0, -5.0))
        assertEquals(1200L, TripInfo.remainingSeconds(1200L, 0.0, 500.0))
    }

    @Test fun formatsMinutesAndHours() {
        assertEquals("1 min", TripInfo.formatTimeLeft(5L))
        assertEquals("25 min", TripInfo.formatTimeLeft(25L * 60L))
        assertEquals("1 hr", TripInfo.formatTimeLeft(3600L))
        assertEquals("1 hr 5 min", TripInfo.formatTimeLeft(3900L))
    }

    @Test fun formatsMilesAndKilometres() {
        assertEquals("13 mi", TripInfo.formatDistanceLeft(13.2 * 1609.344, useMetric = false))
        assertEquals("4.2 mi", TripInfo.formatDistanceLeft(4.2 * 1609.344, useMetric = false))
        assertEquals("500 ft", TripInfo.formatDistanceLeft(152.4, useMetric = false))
        assertEquals("21 km", TripInfo.formatDistanceLeft(21_300.0, useMetric = true))
        assertEquals("3.4 km", TripInfo.formatDistanceLeft(3_400.0, useMetric = true))
        assertEquals("800 m", TripInfo.formatDistanceLeft(790.0, useMetric = true))
    }

    @Test fun arrivalClockTime() {
        val cal = Calendar.getInstance(utc).apply {
            clear(); set(2026, Calendar.DECEMBER, 8, 7, 39, 0)
        }
        val now = cal.timeInMillis
        assertEquals("8:04 AM", TripInfo.formatArrival(now, 25L * 60L, use24Hour = false, timeZone = utc))
        assertEquals("08:04", TripInfo.formatArrival(now, 25L * 60L, use24Hour = true, timeZone = utc))
        assertEquals("12:09 PM", TripInfo.formatArrival(now, 4L * 3600L + 30L * 60L, use24Hour = false, timeZone = utc))
    }
}

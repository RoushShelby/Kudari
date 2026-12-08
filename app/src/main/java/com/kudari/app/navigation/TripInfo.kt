package com.kudari.app.navigation

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToLong

/**
 * Numbers for the trip info box shown while navigating: time left, distance left and the
 * arrival time ("25 min  13 mi  Est: 8:04 AM").
 */
object TripInfo {

    private const val METERS_PER_MILE = 1609.344

    /**
     * Seconds left to the destination. The route's travel time is scaled by how much of the route
     * is still ahead, so it counts down between traffic refreshes.
     */
    fun remainingSeconds(routeDurationSeconds: Long, routeDistanceMeters: Double, remainingMeters: Double): Long {
        if (routeDurationSeconds <= 0L) return 0L
        if (routeDistanceMeters <= 0.0) return routeDurationSeconds
        val fraction = (remainingMeters / routeDistanceMeters).coerceIn(0.0, 1.0)
        return (routeDurationSeconds * fraction).roundToLong()
    }

    /** "25 min", "1 hr 5 min", "2 hr". Never below 1 min while there is distance left. */
    fun formatTimeLeft(seconds: Long): String {
        val minutes = ((seconds + 30L) / 60L).coerceAtLeast(1L)
        if (minutes < 60L) return "$minutes min"
        val hours = minutes / 60L
        val rest = minutes % 60L
        return if (rest == 0L) "$hours hr" else "$hours hr $rest min"
    }

    /** Distance left: "13 mi" / "4.2 mi" / "500 ft", or "21 km" / "3.4 km" / "800 m". */
    fun formatDistanceLeft(meters: Double, useMetric: Boolean): String {
        val m = meters.coerceAtLeast(0.0)
        return if (useMetric) {
            val km = m / 1000.0
            when {
                km >= 10.0 -> "${km.roundToLong()} km"
                km >= 1.0 -> String.format(Locale.US, "%.1f km", km)
                else -> "${((m / 50.0).roundToLong() * 50L).coerceAtLeast(50L)} m"
            }
        } else {
            val miles = m / METERS_PER_MILE
            when {
                miles >= 10.0 -> "${miles.roundToLong()} mi"
                miles >= 0.1 -> String.format(Locale.US, "%.1f mi", miles)
                else -> "${((m * 3.28084 / 50.0).roundToLong() * 50L).coerceAtLeast(50L)} ft"
            }
        }
    }

    /** Arrival clock time, "8:04 AM" (or "20:04" on a 24-hour phone). */
    fun formatArrival(
        nowMs: Long,
        secondsLeft: Long,
        use24Hour: Boolean,
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val cal = Calendar.getInstance(timeZone, Locale.US)
        cal.timeInMillis = nowMs + secondsLeft.coerceAtLeast(0L) * 1000L
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val minute = cal.get(Calendar.MINUTE)
        return if (use24Hour) {
            String.format(Locale.US, "%02d:%02d", hour, minute)
        } else {
            val h12 = if (hour % 12 == 0) 12 else hour % 12
            String.format(Locale.US, "%d:%02d %s", h12, minute, if (hour < 12) "AM" else "PM")
        }
    }
}

package com.kudari.app.auto

import com.kudari.app.data.RawGpsFix
import com.kudari.app.model.GeoPointData
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-Kotlin route simulator for Android Auto's `onAutoDriveEnabled` test drive mode.
 * Produces one [RawGpsFix] per second along the route polyline with a steady, believable speed
 * that slows for sharp corners and destination arrival, accurate forward bearing, and good
 * GPS accuracy. Contains zero Android classes so it can be unit-tested on the JVM.
 */
internal class CarAutoDriveSimulator(
    initialPoints: List<GeoPointData>,
    private val cruiseSpeedMph: Double = DEFAULT_CRUISE_MPH,
    private val minCornerSpeedMph: Double = DEFAULT_MIN_CORNER_MPH,
    private val accuracyMeters: Float = DEFAULT_ACCURACY_METERS
) {
    data class StepResult(
        val fix: RawGpsFix,
        val arrived: Boolean
    )

    private var points: List<GeoPointData> = emptyList()
    private var cumMeters: DoubleArray = DoubleArray(0)
    private var segBearings: FloatArray = FloatArray(0)
    private var vertexTurnDeg: DoubleArray = DoubleArray(0)

    var totalMeters: Double = 0.0
        private set
    var alongMeters: Double = 0.0
        private set
    var currentSpeedMph: Double = 0.0
        private set
    var currentPoint: GeoPointData? = null
        private set
    private var started = false

    init {
        loadRoute(initialPoints, preservePosition = false)
    }

    /**
     * Switches to a new route mid-test, continuing cleanly from the point on [newPoints]
     * closest to the pretend car's current position.
     */
    fun updateRoute(newPoints: List<GeoPointData>) {
        loadRoute(newPoints, preservePosition = currentPoint != null)
    }

    /** Advances the pretend car by [stepSeconds] (default 1 s) and returns its next [RawGpsFix]. */
    fun nextFix(timestampMs: Long, stepSeconds: Double = 1.0): StepResult {
        if (points.isEmpty()) {
            val fallback = currentPoint?.copy(speedMph = 0.0, timestampMs = timestampMs)
                ?: GeoPointData(0.0, 0.0, speedMph = 0.0, timestampMs = timestampMs)
            return StepResult(
                fix = RawGpsFix(fallback, accuracyMeters = accuracyMeters, hasHardwareSpeed = true),
                arrived = true
            )
        }
        if (points.size == 1 || totalMeters <= ARRIVAL_TOLERANCE_METERS) {
            val end = points.last()
            val bearing = currentPoint?.bearing ?: 0f
            currentSpeedMph = 0.0
            val pt = GeoPointData(end.lat, end.lng, speedMph = 0.0, bearing = bearing, timestampMs = timestampMs)
            currentPoint = pt
            alongMeters = totalMeters
            started = true
            return StepResult(
                fix = RawGpsFix(pt, accuracyMeters = accuracyMeters, hasHardwareSpeed = true),
                arrived = true
            )
        }

        val dt = stepSeconds.coerceAtLeast(0.1)
        if (!started) {
            started = true
            currentSpeedMph = minOf(START_SPEED_MPH, targetSpeedAt(alongMeters))
            val (lat, lng, bearing) = sampleAt(alongMeters)
            val pt = GeoPointData(lat, lng, speedMph = currentSpeedMph, bearing = bearing, timestampMs = timestampMs)
            currentPoint = pt
            return StepResult(
                fix = RawGpsFix(pt, accuracyMeters = accuracyMeters, hasHardwareSpeed = true),
                arrived = (totalMeters - alongMeters) <= ARRIVAL_TOLERANCE_METERS
            )
        }

        val targetMph = targetSpeedAt(alongMeters)
        currentSpeedMph = when {
            targetMph > currentSpeedMph -> minOf(targetMph, currentSpeedMph + MAX_ACCEL_MPH_PER_SEC * dt)
            targetMph < currentSpeedMph -> maxOf(targetMph, currentSpeedMph - MAX_DECEL_MPH_PER_SEC * dt)
            else -> targetMph
        }.coerceIn(MIN_MOVING_MPH, cruiseSpeedMph)

        val stepMeters = (currentSpeedMph * MPS_PER_MPH) * dt
        alongMeters = (alongMeters + stepMeters).coerceAtMost(totalMeters)

        val remaining = totalMeters - alongMeters
        val arrived = remaining <= ARRIVAL_TOLERANCE_METERS
        if (arrived) {
            alongMeters = totalMeters
        }
        val (lat, lng, bearing) = sampleAt(alongMeters)
        val emittedSpeed = if (arrived) minOf(currentSpeedMph, ARRIVAL_SPEED_MPH) else currentSpeedMph
        val pt = GeoPointData(lat, lng, speedMph = emittedSpeed, bearing = bearing, timestampMs = timestampMs)
        currentPoint = pt
        return StepResult(
            fix = RawGpsFix(pt, accuracyMeters = accuracyMeters, hasHardwareSpeed = true),
            arrived = arrived
        )
    }

    private fun loadRoute(rawPoints: List<GeoPointData>, preservePosition: Boolean) {
        val anchor = if (preservePosition) currentPoint else null
        val cleaned = dedupePoints(rawPoints)
        points = cleaned
        if (cleaned.size < 2) {
            cumMeters = DoubleArray(cleaned.size)
            segBearings = FloatArray(0)
            vertexTurnDeg = DoubleArray(cleaned.size)
            totalMeters = 0.0
            alongMeters = 0.0
            return
        }

        val n = cleaned.size
        cumMeters = DoubleArray(n)
        segBearings = FloatArray(n - 1)
        for (i in 0 until n - 1) {
            val a = cleaned[i]
            val b = cleaned[i + 1]
            val d = haversineMeters(a.lat, a.lng, b.lat, b.lng)
            cumMeters[i + 1] = cumMeters[i] + d
            segBearings[i] = bearingDegrees(a.lat, a.lng, b.lat, b.lng)
        }
        totalMeters = cumMeters[n - 1]

        vertexTurnDeg = DoubleArray(n)
        for (i in 1 until n - 1) {
            vertexTurnDeg[i] = abs(angleDeltaDegrees(segBearings[i - 1].toDouble(), segBearings[i].toDouble()))
        }

        alongMeters = if (anchor != null) {
            projectAlongRoute(anchor.lat, anchor.lng)
        } else {
            0.0
        }
    }

    private fun targetSpeedAt(along: Double): Double {
        var target = cruiseSpeedMph

        // Slow down smoothly for any upcoming (or just-entered) corner.
        val lookBehind = (along - CORNER_BEHIND_METERS).coerceAtLeast(0.0)
        val lookAhead = (along + CORNER_LOOKAHEAD_METERS).coerceAtMost(totalMeters)
        var sharpestTurn = 0.0
        for (i in 1 until points.size - 1) {
            val d = cumMeters[i]
            if (d in lookBehind..lookAhead) {
                if (vertexTurnDeg[i] > sharpestTurn) sharpestTurn = vertexTurnDeg[i]
            }
        }
        if (sharpestTurn >= MILD_TURN_DEG) {
            val t = ((sharpestTurn - MILD_TURN_DEG) / (SHARP_TURN_DEG - MILD_TURN_DEG)).coerceIn(0.0, 1.0)
            val cornerSpeed = cruiseSpeedMph - t * (cruiseSpeedMph - minCornerSpeedMph)
            target = minOf(target, cornerSpeed)
        }

        // Ease off smoothly approaching the destination.
        val remaining = (totalMeters - along).coerceAtLeast(0.0)
        if (remaining < APPROACH_SLOW_METERS) {
            val frac = (remaining / APPROACH_SLOW_METERS).coerceIn(0.0, 1.0)
            val approachSpeed = ARRIVAL_SPEED_MPH + frac * (cruiseSpeedMph - ARRIVAL_SPEED_MPH)
            target = minOf(target, approachSpeed)
        }

        return target.coerceIn(MIN_MOVING_MPH, cruiseSpeedMph)
    }

    private fun sampleAt(along: Double): Triple<Double, Double, Float> {
        if (points.size < 2) {
            val p = points.first()
            return Triple(p.lat, p.lng, 0f)
        }
        val clamped = along.coerceIn(0.0, totalMeters)
        var seg = 0
        for (i in 0 until points.size - 1) {
            seg = i
            if (clamped <= cumMeters[i + 1]) break
        }
        val segStart = cumMeters[seg]
        val segLen = (cumMeters[seg + 1] - segStart).coerceAtLeast(1e-6)
        val t = ((clamped - segStart) / segLen).coerceIn(0.0, 1.0)
        val a = points[seg]
        val b = points[seg + 1]
        val lat = a.lat + (b.lat - a.lat) * t
        val lng = a.lng + (b.lng - a.lng) * t
        return Triple(lat, lng, segBearings[seg])
    }

    /** Finds the closest distance along [points] to ([lat], [lng]) using local planar projection. */
    private fun projectAlongRoute(lat: Double, lng: Double): Double {
        if (points.size < 2) return 0.0
        val cosLat = cos(lat * PI / 180.0).coerceAtLeast(0.01)
        var bestDistSq = Double.POSITIVE_INFINITY
        var bestAlong = 0.0
        for (i in 0 until points.size - 1) {
            val a = points[i]
            val b = points[i + 1]
            val ax = (a.lng - lng) * METERS_PER_DEG * cosLat
            val ay = (a.lat - lat) * METERS_PER_DEG
            val bx = (b.lng - lng) * METERS_PER_DEG * cosLat
            val by = (b.lat - lat) * METERS_PER_DEG
            val dx = bx - ax
            val dy = by - ay
            val lenSq = dx * dx + dy * dy
            val t = if (lenSq <= 1e-6) 0.0 else (-(ax * dx + ay * dy) / lenSq).coerceIn(0.0, 1.0)
            val px = ax + dx * t
            val py = ay + dy * t
            val distSq = px * px + py * py
            if (distSq < bestDistSq) {
                bestDistSq = distSq
                bestAlong = cumMeters[i] + t * (cumMeters[i + 1] - cumMeters[i])
            }
        }
        return bestAlong.coerceIn(0.0, totalMeters)
    }

    private fun dedupePoints(raw: List<GeoPointData>): List<GeoPointData> {
        if (raw.isEmpty()) return emptyList()
        val out = ArrayList<GeoPointData>(raw.size)
        out.add(raw.first())
        for (i in 1 until raw.size) {
            val prev = out.last()
            val cur = raw[i]
            if (haversineMeters(prev.lat, prev.lng, cur.lat, cur.lng) >= 0.5) {
                out.add(cur)
            }
        }
        return out
    }

    internal companion object {
        const val DEFAULT_CRUISE_MPH = 38.0
        const val DEFAULT_MIN_CORNER_MPH = 14.0
        const val DEFAULT_ACCURACY_METERS = 4.0f
        private const val START_SPEED_MPH = 16.0
        private const val MIN_MOVING_MPH = 8.0
        private const val ARRIVAL_SPEED_MPH = 10.0
        private const val MAX_ACCEL_MPH_PER_SEC = 8.0
        private const val MAX_DECEL_MPH_PER_SEC = 10.0
        private const val CORNER_LOOKAHEAD_METERS = 65.0
        private const val CORNER_BEHIND_METERS = 15.0
        private const val MILD_TURN_DEG = 20.0
        private const val SHARP_TURN_DEG = 80.0
        private const val APPROACH_SLOW_METERS = 45.0
        private const val ARRIVAL_TOLERANCE_METERS = 5.0
        private const val MPS_PER_MPH = 0.44704
        private const val METERS_PER_DEG = 111_320.0
        private const val EARTH_RADIUS_METERS = 6_371_000.0

        fun haversineMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
            val dLat = (lat2 - lat1) * PI / 180.0
            val dLng = (lng2 - lng1) * PI / 180.0
            val rLat1 = lat1 * PI / 180.0
            val rLat2 = lat2 * PI / 180.0
            val sinLat = sin(dLat / 2.0)
            val sinLng = sin(dLng / 2.0)
            val a = sinLat * sinLat + cos(rLat1) * cos(rLat2) * sinLng * sinLng
            val c = 2.0 * atan2(sqrt(a.coerceIn(0.0, 1.0)), sqrt((1.0 - a).coerceIn(0.0, 1.0)))
            return EARTH_RADIUS_METERS * c
        }

        fun bearingDegrees(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Float {
            val phi1 = lat1 * PI / 180.0
            val phi2 = lat2 * PI / 180.0
            val dLng = (lng2 - lng1) * PI / 180.0
            val y = sin(dLng) * cos(phi2)
            val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLng)
            val deg = (atan2(y, x) * 180.0 / PI + 360.0) % 360.0
            return deg.toFloat()
        }

        fun angleDeltaDegrees(fromDeg: Double, toDeg: Double): Double {
            var d = (toDeg - fromDeg) % 360.0
            if (d > 180.0) d -= 360.0
            if (d < -180.0) d += 360.0
            return d
        }
    }
}

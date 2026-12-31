package com.kudari.app.model

import com.kudari.app.data.GpsTelemetryManager

/**
 * Keeps the replay's car on the map in step with the speed graph. Speed is saved every second, but
 * the route only gets a point when the car has moved, so halfway through the time isn't halfway along
 * the points: every stop pushed the car further ahead of its own speed. This matches the two by
 * distance driven instead.
 */
class ReplaySync(private val samples: List<SpeedSample>, private val route: List<RoutePointSample>) {
    /** Share of the whole distance driven, 0 to 1, at each speed sample. */
    private val drivenAt: DoubleArray? = shares(samples.size) { i ->
        val a = samples[i - 1]
        val b = samples[i]
        (a.speedMph + b.speedMph) / 2.0 * (b.elapsedSeconds - a.elapsedSeconds).coerceAtLeast(0L)
    }
    private val reachedAt: DoubleArray? = shares(route.size) { i ->
        GpsTelemetryManager.haversineMeters(route[i - 1].lat, route[i - 1].lng, route[i].lat, route[i].lng)
    }

    /** Where along the route's points (0 to 1) the car is, [progress] (0 to 1) into the drive. */
    fun routeFraction(progress: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        val driven = drivenAt ?: return p
        val reached = reachedAt ?: return p
        val at = p.toDouble() * (driven.size - 1)
        val i = at.toInt().coerceAtMost(driven.size - 2)
        val share = driven[i] + (driven[i + 1] - driven[i]) * (at - i)
        if (share >= 1.0) return 1f

        // The first piece of the route that ends past this distance.
        var low = 1
        var high = reached.size - 1
        while (low < high) {
            val mid = (low + high) / 2
            if (reached[mid] > share) high = mid else low = mid + 1
        }
        val length = reached[low] - reached[low - 1]
        val within = if (length > 0.0) ((share - reached[low - 1]) / length).coerceIn(0.0, 1.0) else 0.0
        return ((low - 1 + within) / (reached.size - 1)).toFloat()
    }

    /** When the car got to each point of the route, in seconds since the start. Null when unknown. */
    fun secondsAtPoints(): List<Double>? {
        val driven = drivenAt ?: return null
        val reached = reachedAt ?: return null
        var i = 0
        return reached.map { share ->
            while (i < driven.size - 1 && driven[i] < share) i++
            val to = samples[i].elapsedSeconds.toDouble()
            if (i == 0) return@map to
            val from = samples[i - 1].elapsedSeconds.toDouble()
            val length = driven[i] - driven[i - 1]
            val within = if (length > 0.0) ((share - driven[i - 1]) / length).coerceIn(0.0, 1.0) else 1.0
            from + (to - from) * within
        }
    }

    private companion object {
        /** Running totals of [step], scaled to end at 1. Null when there is nothing to go by. */
        fun shares(count: Int, step: (Int) -> Double): DoubleArray? {
            if (count < 2) return null
            val out = DoubleArray(count)
            for (i in 1 until count) out[i] = out[i - 1] + step(i).coerceAtLeast(0.0)
            val total = out.last()
            if (total <= 0.0 || total.isNaN()) return null
            for (i in out.indices) out[i] /= total
            return out
        }
    }
}

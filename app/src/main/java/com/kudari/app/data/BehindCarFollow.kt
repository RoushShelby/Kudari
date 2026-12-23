package com.kudari.app.data

/**
 * Decides when the drive map should sit behind the car (heading up, car low on the screen) and
 * when it should snap back there on its own.
 *
 * Behind-the-car follow is on while a drive is recorded, and also whenever the car is actually
 * moving, so driving with the map open but no drive recording still gets the driving view. Once
 * the car has moved it stays in that view through stops (lights, traffic) and only lets go after
 * [releaseAfterStoppedMs] of standing still.
 */
class BehindCarFollow(
    private val engageMph: Double = 8.0,
    private val stoppedMph: Double = 3.0,
    private val releaseAfterStoppedMs: Long = 120_000L
) {
    /** True while the car is (or was just) driving, regardless of drive recording. */
    var moving: Boolean = false
        private set

    private var stoppedSinceMs = -1L

    /** Feed the current speed. [nowMs] is any monotonic clock. Returns [moving]. */
    fun onSpeed(speedMph: Double, nowMs: Long): Boolean {
        when {
            speedMph >= engageMph -> {
                moving = true
                stoppedSinceMs = -1L
            }
            speedMph >= stoppedMph -> stoppedSinceMs = -1L
            moving -> {
                if (stoppedSinceMs < 0L) stoppedSinceMs = nowMs
                if (nowMs - stoppedSinceMs >= releaseAfterStoppedMs) {
                    moving = false
                    stoppedSinceMs = -1L
                }
            }
        }
        return moving
    }

    companion object {
        /** How long the map waits after the last touch before it goes back behind the car. */
        const val AUTO_RECENTER_IDLE_MS = 3_000L

        /** How long the map controls stay up after tapping the speedometer while cruising. */
        const val HUD_PEEK_MS = 10_000L

        /**
         * True when the map should show only the speedometer and speed limit: the car is moving but no drive was
         * started, the driver hasn't tapped to bring the controls back, and nothing (search, a
         * sheet, a panel) is open.
         */
        fun speedometerOnly(
            isDriving: Boolean,
            carMoving: Boolean,
            hudPeek: Boolean,
            overlayOpen: Boolean
        ): Boolean = !isDriving && carMoving && !hudPeek && !overlayOpen

        /**
         * True when the map should snap back behind the car: it isn't following, the driving view
         * is on, nothing is open over the map, no finger is on it, and it hasn't been touched for
         * [idleMs].
         */
        fun shouldAutoRecenter(
            following: Boolean,
            behindCar: Boolean,
            hasLocation: Boolean,
            overlayOpen: Boolean,
            fingerDown: Boolean,
            lastTouchMs: Long,
            nowMs: Long,
            idleMs: Long = AUTO_RECENTER_IDLE_MS
        ): Boolean = !following && behindCar && hasLocation && !overlayOpen && !fingerDown &&
            nowMs - lastTouchMs >= idleMs
    }
}

/**
 * When a finger last touched the map. Plain fields (not Compose state), so every touch event
 * doesn't recompose the screen; the auto-recenter loop just reads them.
 */
class MapTouchClock {
    @Volatile var lastTouchMs: Long = 0L
    @Volatile var fingerDown: Boolean = false

    fun onTouch(down: Boolean, nowMs: Long) {
        fingerDown = down
        lastTouchMs = nowMs
    }
}

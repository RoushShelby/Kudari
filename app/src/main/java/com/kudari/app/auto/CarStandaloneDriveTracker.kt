package com.kudari.app.auto

import com.kudari.app.data.RawGpsFix
import com.kudari.app.model.DriveRules
import com.kudari.app.model.GeoPointData
import com.kudari.app.model.SpeedSample
import com.kudari.app.tracking.FixStep
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** One processed GPS step for a car-only (standalone) Android Auto drive. */
internal data class StandaloneFixStep(
    val point: GeoPointData,
    val speedMph: Double,
    val deltaMeters: Double
)

/** Immutable snapshot of a finished car-only drive's totals, copied before launching the async save. */
internal data class StandaloneDriveTotals(
    val avgSpeedMph: Double,
    val maxSpeedMph: Double,
    val violations: Long,
    val maxExcessMph: Double,
    val speedingSeconds: Long,
    val samples: List<SpeedSample>
)

/**
 * Plain-Kotlin step and totals tracker for car-only Android Auto drives.
 * Uses the same [FixStep] distance and speed rules as `KudariViewModel.handleNewGpsFix`.
 */
internal class CarStandaloneDriveTracker {
    private var prevFix: RawGpsFix? = null
    private var speedSum = 0.0
    private var speedCount = 0L
    private var maxSpeed = 0.0
    private var violations = 0L
    private var maxExcess = 0.0
    private var speedingSecs = 0L
    private var wasViolating = false
    private val samples = mutableListOf<SpeedSample>()

    /** Clears the previous fix so stale positions (e.g. while a ViewModel fed the car) are never bridged. */
    fun clearPreviousFix() {
        prevFix = null
    }

    /** Resets all drive totals and forgets the previous fix when a car-only drive starts. */
    fun onStartDrive(initialSpeedMph: Double) {
        prevFix = null
        speedSum = 0.0
        speedCount = 0L
        maxSpeed = initialSpeedMph
        violations = 0L
        maxExcess = 0.0
        speedingSecs = 0L
        wasViolating = false
        samples.clear()
    }

    /**
     * Applies [FixStep] to [fix]. Returns `null` when [FixStep.isLate] says the fix arrived out of
     * order and must be skipped; otherwise returns the enriched point, speed, and meters to add.
     */
    fun onFix(fix: RawGpsFix): StandaloneFixStep? {
        val prev = prevFix
        if (prev != null && FixStep.isLate(prev, fix)) return null

        var speedMph = fix.point.speedMph
        var deltaMeters = 0.0
        if (prev != null) {
            val step = FixStep.between(prev, fix)
            if (step.meters > 0.0) {
                deltaMeters = step.meters
                if (!fix.hasHardwareSpeed) {
                    speedMph = step.derivedSpeedMph ?: prev.point.speedMph
                }
            }
        }
        val enriched = fix.point.copy(speedMph = speedMph)
        prevFix = fix.copy(point = enriched)
        return StandaloneFixStep(point = enriched, speedMph = speedMph, deltaMeters = deltaMeters)
    }

    fun recordSample(speedMph: Double, violating: Boolean, excessMph: Double) {
        speedSum += speedMph
        speedCount += 1L
        maxSpeed = maxOf(maxSpeed, speedMph)
        if (violating) {
            maxExcess = maxOf(maxExcess, excessMph)
            if (!wasViolating) violations += 1L
        }
        wasViolating = violating
    }

    fun onIdleFix() {
        wasViolating = false
    }

    fun onTimerTick(nextElapsed: Long, snap: AutoTelemetrySnapshot) {
        if (snap.speedViolationActive) speedingSecs += 1L
        samples.add(
            SpeedSample(
                elapsedSeconds = nextElapsed,
                speedMph = snap.currentSpeedMph,
                speedLimitMph = snap.activeSpeedLimitMph.toDouble(),
                accelerationMs2 = 0.0,
                limitKnown = com.kudari.app.model.SpeedLimits.isKnown(
                    fromRoadTag = snap.speedLimitFromRoadTag,
                    offRoad = snap.speedLimitOffRoad,
                    manualOverride = false
                )
            )
        )
        if (samples.size > MAX_SAMPLES) samples.removeAt(0)
    }

    /** Copies all mutable totals synchronously into an immutable [StandaloneDriveTotals]. */
    fun snapshotTotals(fallbackSpeedMph: Double): StandaloneDriveTotals = StandaloneDriveTotals(
        avgSpeedMph = if (speedCount > 0L) speedSum / speedCount else fallbackSpeedMph,
        maxSpeedMph = maxSpeed,
        violations = violations,
        maxExcessMph = maxExcess,
        speedingSeconds = speedingSecs,
        samples = samples.toList()
    )

    companion object {
        private const val MAX_SAMPLES = 14_400
    }
}

/**
 * Applies [DriveRules.tooShortToSave] and, if the drive qualifies, launches [saveBlock] on [scope]
 * with the already-copied immutable [snap] and [totals]. Returns `true` when a save was launched.
 */
internal fun launchStandaloneTripSave(
    scope: CoroutineScope,
    snap: AutoTelemetrySnapshot,
    totals: StandaloneDriveTotals,
    saveBlock: suspend (AutoTelemetrySnapshot, StandaloneDriveTotals) -> Unit
): Boolean {
    if (DriveRules.tooShortToSave(snap.elapsedSeconds, snap.distanceMeters)) return false
    scope.launch {
        saveBlock(snap, totals)
    }
    return true
}

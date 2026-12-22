package com.kudari.app.auto

import androidx.car.app.CarContext
import androidx.car.app.model.CarIcon
import androidx.car.app.model.Distance
import androidx.car.app.navigation.model.Maneuver
import androidx.car.app.navigation.model.RoutingInfo
import androidx.car.app.navigation.model.Step
import androidx.core.graphics.drawable.IconCompat
import com.kudari.app.R
import com.kudari.app.navigation.PaceDirection
import com.kudari.app.navigation.PaceNote
import com.kudari.app.navigation.PaceNoteGrade
import com.kudari.app.navigation.PaceNoteGuidance

/**
 * Turns the live pace note into Android Auto's turn-by-turn card (NavigationTemplate RoutingInfo),
 * which the car shows natively and, on cars that support it, in the instrument cluster.
 */
object CarRoutingInfo {

    fun build(carContext: CarContext, guidance: PaceNoteGuidance, metric: Boolean, rerouting: Boolean): RoutingInfo {
        if (rerouting || guidance.offRoute) return RoutingInfo.Builder().setLoading(true).build()
        val note = guidance.note
        val maneuver = Maneuver.Builder(maneuverType(note)).apply {
            if (note.grade == PaceNoteGrade.ROUNDABOUT && note.roundaboutExit != null) {
                setRoundaboutExitNumber(note.roundaboutExit)
            }
            setIcon(CarIcon.Builder(IconCompat.createWithResource(carContext, iconFor(note))).build())
        }.build()
        val cue = note.spokenInstruction + (
            guidance.roadName?.takeIf { it.isNotBlank() }?.let { " ${guidance.ontoWords} $it" }
                ?: guidance.destinations?.takeIf { it.isNotBlank() }?.let { " toward $it" }
                ?: ""
            )
        val step = Step.Builder(cue).setManeuver(maneuver).apply {
            guidance.roadName?.takeIf { it.isNotBlank() }?.let { setRoad(it) }
        }.build()
        return RoutingInfo.Builder()
            .setCurrentStep(step, distance(guidance.distanceToTurnMeters, metric))
            .build()
    }

    /** Pace-note grade and direction to Android Auto's maneuver type. US roundabouts run counterclockwise. */
    fun maneuverType(note: PaceNote): Int {
        val left = note.direction == PaceDirection.LEFT
        return when (note.grade) {
            PaceNoteGrade.START, PaceNoteGrade.STRAIGHT -> Maneuver.TYPE_STRAIGHT
            PaceNoteGrade.FINISH -> Maneuver.TYPE_DESTINATION
            PaceNoteGrade.ROUNDABOUT ->
                if (note.roundaboutExit != null) Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CCW
                else Maneuver.TYPE_ROUNDABOUT_ENTER_CCW
            PaceNoteGrade.EXIT ->
                if (note.direction == PaceDirection.LEFT) Maneuver.TYPE_OFF_RAMP_NORMAL_LEFT else Maneuver.TYPE_OFF_RAMP_NORMAL_RIGHT
            PaceNoteGrade.KEEP -> when (note.direction) {
                PaceDirection.LEFT -> Maneuver.TYPE_KEEP_LEFT
                PaceDirection.RIGHT -> Maneuver.TYPE_KEEP_RIGHT
                PaceDirection.STRAIGHT -> Maneuver.TYPE_STRAIGHT
            }
            else -> when {
                note.direction == PaceDirection.STRAIGHT -> Maneuver.TYPE_STRAIGHT
                note.grade in setOf(PaceNoteGrade.HAIRPIN, PaceNoteGrade.ONE, PaceNoteGrade.TWO) ->
                    if (left) Maneuver.TYPE_TURN_SHARP_LEFT else Maneuver.TYPE_TURN_SHARP_RIGHT
                // Same split as the card's wording: "Bear" for 5 and 6, "Turn" from 4 up.
                note.grade in setOf(PaceNoteGrade.FIVE, PaceNoteGrade.SIX) ->
                    if (left) Maneuver.TYPE_TURN_SLIGHT_LEFT else Maneuver.TYPE_TURN_SLIGHT_RIGHT
                else -> if (left) Maneuver.TYPE_TURN_NORMAL_LEFT else Maneuver.TYPE_TURN_NORMAL_RIGHT
            }
        }
    }

    private fun iconFor(note: PaceNote): Int = when {
        note.grade == PaceNoteGrade.FINISH -> R.drawable.ic_turn_arrive
        note.grade == PaceNoteGrade.KEEP && note.direction == PaceDirection.LEFT -> R.drawable.ic_keep_left
        note.grade == PaceNoteGrade.KEEP && note.direction == PaceDirection.RIGHT -> R.drawable.ic_keep_right
        note.direction == PaceDirection.LEFT -> R.drawable.ic_turn_left
        note.direction == PaceDirection.RIGHT -> R.drawable.ic_turn_right
        else -> R.drawable.ic_turn_straight
    }

    private fun distance(meters: Double, metric: Boolean): Distance {
        val m = meters.coerceAtLeast(0.0)
        return if (metric) {
            if (m >= 1000) Distance.create(m / 1000.0, Distance.UNIT_KILOMETERS)
            else Distance.create(m, Distance.UNIT_METERS)
        } else {
            val miles = m / 1609.344
            if (miles >= 0.1) Distance.create(miles, Distance.UNIT_MILES)
            else Distance.create(m * 3.28084, Distance.UNIT_FEET)
        }
    }
}

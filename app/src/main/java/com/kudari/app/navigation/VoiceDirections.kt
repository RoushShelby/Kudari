package com.kudari.app.navigation

import java.util.Locale
import kotlin.math.roundToInt

/** How spoken directions are phrased. Picked on first launch and in Settings > Driving. */
enum class VoiceDirectionStyle(val label: String, val example: String) {
    CASUAL("Casual", "\"In half a mile, turn left onto Main Street\""),
    PACE_NOTES("Rally pace notes", "\"150, 4 left into square right\"");

    companion object {
        fun fromKey(raw: String?): VoiceDirectionStyle = entries.firstOrNull { it.name == raw } ?: PACE_NOTES
    }
}

/**
 * Decides what to say, and when, for spoken turn-by-turn directions. Pure logic with no Android
 * types, so the timing and phrasing are unit tested; [com.kudari.app.audio.VoiceDirectionsSpeaker]
 * does the talking.
 *
 * Casual style: a heads-up call ("In half a mile, turn left onto Main Street") followed by a
 * "now" call just before the corner. Rally pace-note style: one co-driver pace note per corner, read early
 * enough to act on ("150, 4 left into square right").
 */
class VoicePromptPlanner {

    private var currentKey: String? = null
    private var earlySpoken = false
    private var nearSpoken = false
    private var wasOffRoute = false

    /** Forget every call made so far (a new drive, or directions were switched back on). */
    fun reset() {
        currentKey = null
        earlySpoken = false
        nearSpoken = false
        wasOffRoute = false
    }

    /**
     * Returns the phrase to speak for this GPS fix, or null when nothing new needs saying.
     * Call once per fix while a route is being followed.
     */
    fun next(guidance: PaceNoteGuidance?, speedMph: Double, useMetric: Boolean, rally: Boolean): String? {
        if (guidance == null) {
            currentKey = null
            wasOffRoute = false
            return null
        }
        if (guidance.offRoute) {
            if (wasOffRoute) return null
            wasOffRoute = true
            return if (rally) "Off route. Rerouting." else "Rerouting."
        }
        wasOffRoute = false

        // The corner's position along the route identifies it, so a fresh route restarts the calls.
        val cornerAt = guidance.remainingMeters - guidance.distanceToTurnMeters
        val key = "${guidance.note.callout}@${(cornerAt / 25.0).roundToInt()}"
        if (key != currentKey) {
            currentKey = key
            earlySpoken = false
            nearSpoken = false
        }

        val dist = guidance.distanceToTurnMeters
        val metersPerSecond = speedMph.coerceAtLeast(0.0) * 0.44704
        return if (rally) nextRally(guidance, dist, metersPerSecond, useMetric) else nextModern(guidance, dist, metersPerSecond, useMetric)
    }

    private fun nextRally(g: PaceNoteGuidance, dist: Double, mps: Double, useMetric: Boolean): String? {
        if (nearSpoken) return null
        val lead = rallyLeadMeters(mps)
        if (dist > lead) return null
        nearSpoken = true
        earlySpoken = true
        return rallyCall(g, dist, useMetric)
    }

    private fun nextModern(g: PaceNoteGuidance, dist: Double, mps: Double, useMetric: Boolean): String? {
        if (nearSpoken) return null
        val near = modernNearMeters(mps)
        if (dist <= near) {
            // A corner that showed up already close (just after starting or a reroute) gets its distance.
            val withDistance = dist >= 60.0 && !earlySpoken
            nearSpoken = true
            earlySpoken = true
            return modernCall(g, if (withDistance) dist else null, useMetric)
        }
        if (!earlySpoken && dist <= modernEarlyMeters(mps) && dist >= near + 150.0) {
            earlySpoken = true
            return modernCall(g, dist, useMetric)
        }
        return null
    }

    companion object {
        /** A rally note is read about 9 seconds out, never closer than 120 m or further than 450 m. */
        fun rallyLeadMeters(mps: Double): Double = (mps * 9.0).coerceIn(120.0, 450.0)

        /** The "now" call: about 7 seconds out, between 70 m and 300 m. */
        fun modernNearMeters(mps: Double): Double = (mps * 7.0).coerceIn(70.0, 300.0)

        /** The heads-up call: about 30 seconds out, between 400 m and 2 km. */
        fun modernEarlyMeters(mps: Double): Double = (mps * 30.0).coerceIn(400.0, 2000.0)

        fun modernCall(g: PaceNoteGuidance, distanceMeters: Double?, useMetric: Boolean): String {
            val prefix = distanceMeters?.let { "In ${spokenDistance(it, useMetric)}, " }.orEmpty()
            val road = g.roadName?.takeIf { it.isNotBlank() }
            val action = modernAction(g.note)
            val body = when (g.note.grade) {
                PaceNoteGrade.FINISH -> if (prefix.isEmpty()) "Your destination is ahead" else "you will arrive at your destination"
                PaceNoteGrade.START -> if (prefix.isEmpty()) "The stage start is ahead" else "you will reach the stage start"
                else -> action + (road?.let { " onto $it" } ?: "")
            }
            val then = g.intoNote?.takeIf { prefix.isEmpty() }?.let { ", then ${modernAction(it).replaceFirstChar { c -> c.lowercase() }}" }.orEmpty()
            val sentence = prefix + (if (prefix.isEmpty()) body else body.replaceFirstChar { it.lowercase() }) + then
            return sentence.replaceFirstChar { it.uppercase() } + "."
        }

        private fun modernAction(note: PaceNote): String {
            val side = when (note.direction) {
                PaceDirection.LEFT -> "left"
                PaceDirection.RIGHT -> "right"
                PaceDirection.STRAIGHT -> "straight"
            }
            return when (note.grade) {
                PaceNoteGrade.START -> "Stage start"
                PaceNoteGrade.FINISH -> "Arrive at your destination"
                PaceNoteGrade.STRAIGHT -> "Continue straight"
                PaceNoteGrade.KEEP -> "Keep $side"
                PaceNoteGrade.ROUNDABOUT ->
                    "At the roundabout, take the " + (note.roundaboutExit?.let { ordinal(it) + " exit" } ?: "exit")
                PaceNoteGrade.SIX, PaceNoteGrade.FIVE -> "Bear $side"
                PaceNoteGrade.FOUR, PaceNoteGrade.THREE, PaceNoteGrade.SQUARE -> "Turn $side"
                PaceNoteGrade.TWO, PaceNoteGrade.ONE -> "Turn sharp $side"
                PaceNoteGrade.HAIRPIN -> if (kotlin.math.abs(note.turnAngleDeg) >= 170) "Make a U-turn" else "Turn sharp $side"
            }
        }

        /** Co-driver phrasing: distance, then the note, then what follows ("150, 4 left into square right"). */
        fun rallyCall(g: PaceNoteGuidance, distanceMeters: Double, useMetric: Boolean): String {
            val note = rallyNote(g.note)
            val into = g.intoNote?.let { " into ${rallyNote(it)}" }.orEmpty()
            val lead = if (distanceMeters >= 40.0) rallyDistance(distanceMeters, useMetric) + ", " else ""
            return (lead + note + into).replaceFirstChar { it.uppercase() } + "."
        }

        private fun rallyNote(note: PaceNote): String {
            val side = when (note.direction) {
                PaceDirection.LEFT -> "left"
                PaceDirection.RIGHT -> "right"
                PaceDirection.STRAIGHT -> ""
            }
            return when (note.grade) {
                PaceNoteGrade.START -> "stage start"
                PaceNoteGrade.FINISH -> "flying finish"
                PaceNoteGrade.STRAIGHT -> "flat"
                PaceNoteGrade.KEEP -> "keep $side"
                PaceNoteGrade.ROUNDABOUT -> "roundabout" + (note.roundaboutExit?.let { ", exit $it" } ?: "")
                PaceNoteGrade.SQUARE -> "square $side"
                PaceNoteGrade.HAIRPIN -> "hairpin $side"
                else -> "${note.grade.label} $side"
            }.trim()
        }

        /** Rally distances are called as bare round numbers: "150", "300". Imperial drivers get feet. */
        fun rallyDistance(meters: Double, useMetric: Boolean): String = if (useMetric) {
            val step = if (meters < 200) 10 else 50
            "${roundStep(meters, step)}"
        } else {
            val feet = meters * 3.28084
            "${roundStep(feet, if (feet < 500) 50 else 100)} feet"
        }

        /** A distance read out loud: "500 feet", "half a mile", "1.5 kilometers". */
        fun spokenDistance(meters: Double, useMetric: Boolean): String {
            if (useMetric) {
                if (meters < 950) return "${roundStep(meters, if (meters < 200) 10 else 50).coerceAtLeast(10)} meters"
                val km = meters / 1000.0
                return if (km < 1.05) "1 kilometer" else "${trimDecimal(km)} kilometers"
            }
            val feet = meters * 3.28084
            if (feet < 1000) return "${roundStep(feet, if (feet < 300) 50 else 100).coerceAtLeast(50)} feet"
            val miles = meters / 1609.344
            return when {
                miles < 0.35 -> "a quarter mile"
                miles < 0.65 -> "half a mile"
                miles < 0.9 -> "three quarters of a mile"
                miles < 1.05 -> "1 mile"
                else -> "${trimDecimal(miles)} miles"
            }
        }

        private fun roundStep(value: Double, step: Int): Int = ((value / step).roundToInt() * step).coerceAtLeast(0)

        private fun trimDecimal(value: Double): String {
            val text = String.format(Locale.US, "%.1f", value)
            return if (text.endsWith(".0")) text.dropLast(2) else text
        }

        fun ordinal(n: Int): String = when {
            n % 100 in 11..13 -> "${n}th"
            n % 10 == 1 -> "${n}st"
            n % 10 == 2 -> "${n}nd"
            n % 10 == 3 -> "${n}rd"
            else -> "${n}th"
        }
    }
}

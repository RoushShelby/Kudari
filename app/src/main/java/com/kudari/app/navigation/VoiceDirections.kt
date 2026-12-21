package com.kudari.app.navigation

import java.util.Locale
import kotlin.math.roundToInt

/** How spoken directions are phrased. Picked on first launch and in Settings > Driving. */
enum class VoiceDirectionStyle(val label: String, val example: String) {
    CASUAL("Casual", "\"In half a mile, turn left onto Main Street\""),
    PACE_NOTES("Rally pace notes", "\"150, 4 left into square right\"");

    companion object {
        fun fromKey(raw: String?): VoiceDirectionStyle = entries.firstOrNull { it.name == raw } ?: CASUAL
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
    /** Highest call stage spoken for the current corner: -1 none, 0 = 2 mi, 1 = half a mile, 2 = 500 ft. */
    private var spokenStage = -1
    private var wasOffRoute = false

    /** Forget every call made so far (a new drive, or directions were switched back on). */
    fun reset() {
        currentKey = null
        spokenStage = -1
        wasOffRoute = false
    }

    /**
     * Returns the phrase to speak for this GPS fix, or null when nothing new needs saying.
     * Call once per fix while a route is being followed.
     *
     * Each corner is announced at up to three points: 2 miles, half a mile and 500 feet out
     * (3 km, 800 m and 150 m in metric). A corner that first shows up already inside a point
     * (just after the previous turn, or after a reroute) gets only the calls still ahead of it.
     */
    fun next(
        guidance: PaceNoteGuidance?,
        speedMph: Double,
        useMetric: Boolean,
        rally: Boolean,
        timing: CalloutTiming = CalloutTiming.NORMAL,
        nowMs: Long = System.currentTimeMillis()
    ): String? {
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
            spokenStage = -1
        }

        val dist = guidance.distanceToTurnMeters
        val stages = callStages(useMetric, speedMph, timing)
        // Deepest call point already reached; earlier ones that were skipped stay unsaid.
        val reached = stages.lastOrNull { dist <= it.second } ?: return null
        val level = reached.first
        if (level <= spokenStage) return null
        spokenStage = level
        val last = level == FINAL_LEVEL
        val phrase = if (rally) {
            rallyCall(guidance, dist, useMetric, finalCall = last)
        } else {
            // The last call keeps its distance unless the corner is right there.
            modernCall(guidance, if (dist >= 40.0) dist else null, useMetric)
        }
        // A reroute that lands on the same corner must not read the same call twice in a row.
        if (phrase == lastPhrase && nowMs - lastPhraseAtMs < REPEAT_WINDOW_MS) return null
        lastPhrase = phrase
        lastPhraseAtMs = nowMs
        return phrase
    }

    private var lastPhrase: String? = null
    private var lastPhraseAtMs = 0L

    companion object {
        private const val FINAL_LEVEL = 2
        private const val REPEAT_WINDOW_MS = 45_000L

        /**
         * Call points for the current speed, as (level, meters) pairs from farthest to nearest:
         * level 0 is the early heads-up (only at highway speed), 1 the main call, 2 the final call.
         * At speed the final call comes [CalloutTiming.leadSeconds] of travel ahead of the corner
         * instead of at a fixed 500 feet, so fast drivers aren't told too late.
         */
        fun callStages(useMetric: Boolean, speedMph: Double, timing: CalloutTiming): List<Pair<Int, Double>> {
            val base = callPointsMeters(useMetric)
            val speedMs = speedMph.coerceAtLeast(0.0) * 0.44704
            val final = maxOf(base[2] * timing.scale, speedMs * timing.leadSeconds).coerceAtMost(450.0)
            val main = maxOf(base[1] * timing.scale, speedMs * timing.leadSeconds * 4.0)
                .coerceAtMost(1_700.0)
                .coerceAtLeast(final + 150.0)
            val early = (base[0] * timing.scale).coerceAtLeast(main + 500.0)
            return buildList {
                if (speedMph >= 40.0) add(0 to early)
                add(1 to main)
                add(FINAL_LEVEL to final)
            }
        }

        /** Where calls are made: 2 mi, 0.5 mi and 500 ft, or 3 km, 800 m and 150 m. */
        fun callPointsMeters(useMetric: Boolean): List<Double> =
            if (useMetric) listOf(3000.0, 800.0, 150.0) else listOf(3218.7, 804.7, 152.4)

        fun modernCall(g: PaceNoteGuidance, distanceMeters: Double?, useMetric: Boolean): String {
            val prefix = distanceMeters?.let { "In ${spokenDistance(it, useMetric)}, " }.orEmpty()
            val road = g.roadName?.takeIf { it.isNotBlank() }
            val action = modernAction(g.note)
            val body = when (g.note.grade) {
                PaceNoteGrade.FINISH -> if (prefix.isEmpty()) "Your destination is ahead" else "you will arrive at your destination"
                PaceNoteGrade.START -> if (prefix.isEmpty()) "The stage start is ahead" else "you will reach the stage start"
                else -> action + (road?.let { " onto $it" } ?: g.destinations?.takeIf { it.isNotBlank() }?.let { " toward $it" } ?: "")
            }
            val then = g.intoNote?.takeIf { prefix.isEmpty() }?.let { ", then ${modernAction(it).replaceFirstChar { c -> c.lowercase() }}" }.orEmpty()
            val sentence = prefix + (if (prefix.isEmpty()) body else body.replaceFirstChar { it.lowercase() }) + then
            return sentence.replaceFirstChar { it.uppercase() } + "."
        }

        private fun modernAction(note: PaceNote): String = note.spokenInstruction

        /** Co-driver phrasing: distance, then the note, then what follows ("150, 4 left into square right"). */
        fun rallyCall(g: PaceNoteGuidance, distanceMeters: Double, useMetric: Boolean, finalCall: Boolean = true): String {
            val note = rallyNote(g.note)
            val into = g.intoNote?.takeIf { finalCall }?.let { " into ${rallyNote(it)}" }.orEmpty()
            val lead = when {
                distanceMeters < 40.0 -> ""
                // Early heads-up calls are read like a road sign: "2 miles", "half a mile".
                !finalCall -> spokenDistance(distanceMeters, useMetric) + ", "
                else -> rallyDistance(distanceMeters, useMetric) + ", "
            }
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
                PaceNoteGrade.EXIT -> note.exitNumber?.let { "exit $it, $side lane" } ?: "exit $side lane"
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

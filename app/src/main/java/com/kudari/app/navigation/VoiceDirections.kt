package com.kudari.app.navigation

import java.util.Locale
import kotlin.math.roundToInt

/** How spoken directions are phrased. Picked on first launch and in Settings > Driving. */
enum class VoiceDirectionStyle(val label: String, val example: String) {
    CASUAL("Standard", "\"In half a mile, turn left onto Main Street\""),
    PACE_NOTES("Rally pace notes", "\"150, 4 left into square right\"");

    companion object {
        fun fromKey(raw: String?): VoiceDirectionStyle = entries.firstOrNull { it.name == raw } ?: CASUAL
    }
}

/**
 * How much the app says out loud while driving. Picked in Settings > Driving, and the speaker
 * button on the drive screen steps through them.
 */
enum class VoiceMode(val label: String, val description: String) {
    DIRECTIONS("Directions", "Turns, traffic and speed alerts"),
    ALERTS_ONLY("Alerts only", "Traffic and speed alerts, no turns"),
    OFF("Off", "Nothing is read out loud");

    /** Turn-by-turn calls (and stage calls) are read. */
    val speaksDirections: Boolean get() = this == DIRECTIONS
    /** Warnings (crashes and jams ahead, over the limit) are read. */
    val speaksAlerts: Boolean get() = this != OFF

    /** The next mode for the drive screen's speaker button: Directions, Alerts only, Off, again. */
    fun next(): VoiceMode = entries[(ordinal + 1) % entries.size]

    companion object {
        fun fromKey(raw: String?): VoiceMode? = entries.firstOrNull { it.name == raw }
    }
}

/**
 * Decides what to say, and when, for spoken turn-by-turn directions. Pure logic with no Android
 * types, so the timing and phrasing are unit tested; [com.kudari.app.audio.VoiceDirectionsSpeaker]
 * does the talking.
 *
 * Standard style, the same pattern every time:
 *  1. On fast roads (40 mph and up) a heads-up at 2 miles: "In 2 miles, turn left onto Main Street."
 *  2. A prepare call at half a mile (a quarter mile on slower streets): "In half a mile, ..."
 *  3. The turn call about 10 seconds before the corner, with no distance: "Turn left onto Main
 *     Street." When another turn follows right after, it adds ", then turn right".
 *     When another road or entrance on the same side comes first, the call gives the distance
 *     ("In 500 feet, turn right onto Main Street") and "Turn right onto Main Street" follows once
 *     the car is past it, so it can't be taken for the wrong one.
 *     On faster roads the call comes hundreds of feet early, so it gives the distance as well, and
 *     the turn is said once more a few seconds before the corner.
 *     A turn first announced this late, just after another one, gets its distance too.
 * A turn made at a traffic light or stop sign says so: "At the light, turn left onto Main Street."
 * Spoken distances are rounded to the usual steps (500 feet, a quarter mile, half a mile, 1 mile,
 * 1.5 miles...) so the same corner always sounds the same. Rally pace-note style: one co-driver pace note per corner, read early
 * enough to act on ("150, 4 left into square right").
 */
class VoicePromptPlanner {

    private var currentKey: String? = null
    /** Highest call stage spoken for the current corner: -1 none, 0 = 2 mi, 1 = half a mile, 2 = 500 ft. */
    private var spokenStage = -1
    /** The turn call for the current corner gave a distance, so the turn is said again at the corner. */
    private var distanceSaid = false
    private var wasOffRoute = false
    /** Speed the call points are worked out from: see [approachSpeed]. */
    private var approachMph = 0.0
    private var approachAtMs = 0L

    /** Forget every call made so far (a new drive, or directions were switched back on). */
    fun reset() {
        currentKey = null
        spokenStage = -1
        wasOffRoute = false
        approachMph = 0.0
    }

    /**
     * Braking for a corner must not push its call back, so the call points follow the speed the car
     * was doing on the way in and come down slowly (about 1.5 mph a second), not as fast as it brakes.
     */
    private fun approachSpeed(speedMph: Double, nowMs: Long): Double {
        val seconds = ((nowMs - approachAtMs) / 1000.0).coerceIn(0.0, 60.0)
        approachAtMs = nowMs
        approachMph = maxOf(speedMph, approachMph - 1.5 * seconds)
        return approachMph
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
        val approach = approachSpeed(speedMph, nowMs)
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
            distanceSaid = false
        }

        val dist = guidance.distanceToTurnMeters
        val calls = callStages(useMetric, approach, timing, rally, arriving = guidance.note.grade == PaceNoteGrade.FINISH)
        // Passed before the turn call is due, another road needs no extra call.
        val confirm = if (rally) null else confirmPoint(guidance, approach)
            ?.takeIf { it < calls.last().second }
            ?: if (distanceSaid) maxOf(speedMph * MPH_TO_MS * AT_TURN_SECONDS, AT_TURN_MIN_METERS) else null
        val stages = if (confirm == null) calls else calls + (CONFIRM_LEVEL to confirm)
        // Deepest call point already reached; earlier ones that were skipped stay unsaid.
        val reached = stages.lastOrNull { dist <= it.second } ?: return null
        // First seen just short of the turn call: one call with the distance does for both, instead
        // of a second one a moment later.
        val nearlyDue = !rally && spokenStage < 0 && reached.first < FINAL_LEVEL && dist <= calls.last().second * NEARLY_DUE
        val level = if (nearlyDue) FINAL_LEVEL else reached.first
        if (level <= spokenStage) return null
        // Let the turn call finish before repeating it, unless the corner is nearly here.
        if (level == CONFIRM_LEVEL && spokenStage == FINAL_LEVEL && nowMs - lastPhraseAtMs < CONFIRM_GAP_MS) {
            if (dist < approach * MPH_TO_MS * CONFIRM_LEAD_SECONDS) spokenStage = level
            return null
        }
        val firstMention = spokenStage < 0
        spokenStage = level
        val last = level >= FINAL_LEVEL
        val phrase = if (rally) {
            rallyCall(guidance, dist, useMetric, finalCall = last)
        } else {
            // The turn call itself has no distance: it comes a few seconds before the corner.
            // With another place to turn the same way still ahead, it needs one after all, worked
            // out for where the car will be when the words are heard.
            val wrongTurnFirst = guidance.otherTurnsBeforeMeters.any { it < dist - PASSED_METERS }
            val heardAt = (dist - speedMph * MPH_TO_MS * SPEECH_DELAY_SECONDS).coerceAtLeast(30.0)
            // A turn right after another one was never announced with a distance. Said alone, "turn
            // right" would sound like right here, even when it is still a short street away.
            // On a fast road the call comes hundreds of feet early, so it says how many.
            val sayDistance = wrongTurnFirst || heardAt > TURN_NOW_METERS || (firstMention && dist > CLOSE_METERS)
            val arriving = guidance.note.grade == PaceNoteGrade.FINISH
            distanceSaid = last && level != CONFIRM_LEVEL && heardAt > TURN_NOW_METERS && !arriving
            modernCall(guidance, if (!last) dist else heardAt.takeIf { sayDistance && !arriving }, useMetric, finalCall = last)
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
        /** "Turn right" again, once the last wrong place to turn is behind the car. */
        private const val CONFIRM_LEVEL = 3
        private const val CONFIRM_GAP_MS = 5_000L
        /** A repeat needs at least this much driving left to be heard in time. */
        private const val CONFIRM_LEAD_SECONDS = 3.5
        private const val SPEECH_DELAY_SECONDS = 2.5
        private const val MPH_TO_MS = 0.44704
        /** Nearer than this (about 150 feet), a turn is simply "turn right". */
        private const val CLOSE_METERS = 45.0
        /** Farther than this (about 350 feet) when the words are heard, "turn right" alone sounds too early. */
        private const val TURN_NOW_METERS = 105.0
        /** Driving time left when the turn is said again at the corner on a fast road. */
        private const val AT_TURN_SECONDS = 4.5
        private const val AT_TURN_MIN_METERS = 40.0
        private const val NEARLY_DUE = 1.25
        /** Allowance for GPS lagging behind the car. */
        private const val PASSED_METERS = 5.0
        private const val REPEAT_WINDOW_MS = 45_000L

        /** Where the last other place to turn the same way is passed, or null when there is none or it is too late to speak. */
        private fun confirmPoint(g: PaceNoteGuidance, speedMph: Double): Double? =
            g.otherTurnsBeforeMeters.minOrNull()?.minus(PASSED_METERS)
                ?.takeIf { it >= maxOf(30.0, speedMph * MPH_TO_MS * CONFIRM_LEAD_SECONDS) }

        /**
         * Call points for the current speed, as (level, meters) pairs from farthest to nearest:
         * level 0 is the early heads-up (only at highway speed), 1 the main call, 2 the final call.
         * At speed the final call comes [CalloutTiming.leadSeconds] of travel ahead of the corner
         * instead of at a fixed 500 feet, so fast drivers aren't told too late.
         */
        fun callStages(
            useMetric: Boolean,
            speedMph: Double,
            timing: CalloutTiming,
            rally: Boolean = true,
            /** The destination gets half as much warning again: there is a place to park to look for. */
            arriving: Boolean = false
        ): List<Pair<Int, Double>> {
            val speedMs = speedMph.coerceAtLeast(0.0) * 0.44704
            val lead = timing.leadSeconds * if (arriving) 1.5 else 1.0
            if (!rally) {
                // Standard directions: heads-up (fast roads only), prepare, then the turn call
                // [CalloutTiming.leadSeconds] before the corner.
                val turn = (speedMs * lead).coerceIn((if (arriving) 150.0 else 90.0) * timing.scale, 600.0)
                val fast = speedMph >= 40.0
                val prepareBase = if (fast) {
                    if (useMetric) 800.0 else 804.7
                } else {
                    if (useMetric) 400.0 else 402.3
                }
                val prepare = (prepareBase * timing.scale).coerceAtLeast(turn + 150.0)
                val early = ((if (useMetric) 3000.0 else 3218.7) * timing.scale).coerceAtLeast(prepare + 500.0)
                return buildList {
                    if (fast) add(0 to early)
                    add(1 to prepare)
                    add(FINAL_LEVEL to turn)
                }
            }
            val base = callPointsMeters(useMetric)
            val final = maxOf(base[2] * timing.scale, speedMs * lead).coerceAtMost(600.0)
            val main = maxOf(base[1] * timing.scale, speedMs * lead * 3.0)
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

        fun modernCall(
            g: PaceNoteGuidance,
            distanceMeters: Double?,
            useMetric: Boolean,
            finalCall: Boolean = distanceMeters == null
        ): String {
            val prefix = distanceMeters?.let { "In ${spokenDistance(it, useMetric)}, " }.orEmpty()
            val road = g.roadName?.takeIf { it.isNotBlank() }
            val action = modernAction(g.note)
            val body = when (g.note.grade) {
                PaceNoteGrade.FINISH -> if (prefix.isEmpty()) "Your destination is ahead" else "you will arrive at your destination"
                PaceNoteGrade.START -> if (prefix.isEmpty()) "The stage start is ahead" else "you will reach the stage start"
                else -> action + (road?.let { " ${g.ontoWords} $it" } ?: g.destinations?.takeIf { it.isNotBlank() }?.let { " toward $it" } ?: "")
            }
            // On the turn call an earlier light would be taken for the one meant, so then it isn't said.
            val control = g.control?.takeIf { prefix.isNotEmpty() || g.controlIsNext }?.let { "${it.spoken}, " }.orEmpty()
            // "Then ..." only on the turn call, when the next move comes right after this one.
            val then = g.intoNote?.takeIf { finalCall }?.let { ", then ${modernAction(it).replaceFirstChar { c -> c.lowercase() }}" }.orEmpty()
            val sentence = prefix + control +
                (if (prefix.isEmpty() && control.isEmpty()) body else body.replaceFirstChar { it.lowercase() }) + then
            return sentence.replaceFirstChar { it.uppercase() } + "."
        }

        private fun modernAction(note: PaceNote): String = note.spokenInstruction

        /** Co-driver phrasing: distance, then the note, then what follows ("150, 4 left into square right"). */
        fun rallyCall(g: PaceNoteGuidance, distanceMeters: Double, useMetric: Boolean, finalCall: Boolean = true): String {
            val note = rallyNote(g.note) +
                g.control?.takeIf { !finalCall || g.controlIsNext }?.let { " ${it.spoken}" }.orEmpty()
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
                if (meters < 950) return "${roundStep(meters, if (meters < 300) 50 else 100).coerceAtLeast(50)} meters"
                val km = meters / 1000.0
                return when {
                    km < 1.25 -> "1 kilometer"
                    km < 10.0 -> "${trimDecimal((km * 2.0).roundToInt() / 2.0)} kilometers"
                    else -> "${km.roundToInt()} kilometers"
                }
            }
            val feet = meters * 3.28084
            if (feet < 900) return "${roundStep(feet, 100).coerceAtLeast(100)} feet"
            val miles = meters / 1609.344
            return when {
                miles < 0.2 -> "1,000 feet"
                miles < 0.375 -> "a quarter mile"
                miles < 0.625 -> "half a mile"
                miles < 0.875 -> "three quarters of a mile"
                miles < 1.25 -> "1 mile"
                // Half-mile steps up to 10 miles, whole miles after that.
                miles < 10.0 -> "${trimDecimal((miles * 2.0).roundToInt() / 2.0)} miles"
                else -> "${miles.roundToInt()} miles"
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

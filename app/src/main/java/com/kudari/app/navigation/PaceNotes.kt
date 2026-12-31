package com.kudari.app.navigation

import com.kudari.app.data.GpsTelemetryManager
import com.kudari.app.model.GeoPointData
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot

/** One turn instruction from the router, placed along the route polyline. */
data class RouteManeuver(
    val lat: Double,
    val lng: Double,
    /** OSRM maneuver type: turn, end of road, fork, merge, roundabout, arrive, depart... */
    val type: String,
    /** OSRM modifier: left, slight left, sharp left, straight, uturn, right... */
    val modifier: String?,
    val bearingBefore: Int,
    val bearingAfter: Int,
    /** Road the driver is on after the maneuver. */
    val roadName: String?,
    /** Distance from the start of the route to this maneuver, in meters. */
    val distanceFromStartMeters: Double,
    val roundaboutExit: Int? = null,
    /** True for an intermediate stop (the custom start line), not the final destination. */
    val isWaypoint: Boolean = false,
    /** Highway exit number from the road signs ("261"), when OSRM has one. */
    val exitNumber: String? = null,
    /** Where the ramp or fork leads, from the road signs ("I 35 North: Georgetown"). */
    val destinations: String? = null,
    /** Side roads and entrances passed shortly before this maneuver. */
    val otherTurns: List<OtherTurn> = emptyList(),
    /** True when the road keeps its name or route number through this maneuver. */
    val sameRoad: Boolean = false,
    /** True when the road before this maneuver is a freeway. */
    val fromFreeway: Boolean = false,
    /**
     * How far the route itself turns here in degrees, negative for left, measured between a little
     * before and a little after the maneuver. Null when the route's shape isn't known.
     */
    val routeAngleDeg: Int? = null
)

enum class PaceDirection { LEFT, RIGHT, STRAIGHT }

/**
 * Rally-style corner calls. 6 is the gentlest bend and 1 the tightest, followed by a square
 * (about 90 degrees at a junction) and a hairpin. Start, finish and roundabouts get their own signs.
 */
enum class PaceNoteGrade(val label: String) {
    SIX("6"),
    FIVE("5"),
    FOUR("4"),
    THREE("3"),
    TWO("2"),
    ONE("1"),
    SQUARE("Sq"),
    HAIRPIN("Hp"),
    KEEP("Kp"),
    EXIT("Exit"),
    ROUNDABOUT("Rb"),
    STRAIGHT("Str"),
    START("Start"),
    FINISH("Fin");

    /** Colour of the sign: green for fast corners, through yellow and orange, to red for hairpins. */
    val colorArgb: Long
        get() = when (this) {
            SIX, FIVE, STRAIGHT -> 0xFF22E06B
            // Keeps and exits are lane choices, not corners. Each has its own colour and sign, so
            // staying on the road is never mistaken for leaving it.
            KEEP -> 0xFF60A5FA
            EXIT -> 0xFFB48CFF
            FOUR -> 0xFFC6E01F
            THREE -> 0xFFFFC21A
            SQUARE, TWO -> 0xFFFF7A1A
            ONE -> 0xFFFF4D2E
            HAIRPIN -> 0xFFFF2D4A
            ROUNDABOUT -> 0xFF38BDF8
            START, FINISH -> 0xFFF5F5F5
        }
}

data class PaceNote(
    val grade: PaceNoteGrade,
    val direction: PaceDirection,
    /** Signed turn angle in degrees, negative for left. */
    val turnAngleDeg: Int,
    val roundaboutExit: Int? = null,
    /** Highway exit number for [PaceNoteGrade.EXIT], such as "261". */
    val exitNumber: String? = null
) {
    /** Spoken-style call, such as "6 Left", "Sq Right", "Hp Left", "Finish". */
    val callout: String
        get() = when (grade) {
            PaceNoteGrade.START -> "Start"
            PaceNoteGrade.FINISH -> "Finish"
            PaceNoteGrade.STRAIGHT -> "Straight"
            PaceNoteGrade.ROUNDABOUT -> "Roundabout" + (roundaboutExit?.let { " exit $it" } ?: "")
            PaceNoteGrade.KEEP -> "Keep " + dirWord()
            PaceNoteGrade.EXIT -> "Exit " + dirWord()
            else -> "${grade.label} ${dirWord()}"
        }

    /**
     * Plain driving wording for the on-screen card and Android Auto, such as "Turn left",
     * "Slight right", "Keep left": the same set of words every navigation app uses. The rally grade stays on the sign badge and in rally voice calls.
     */
    val instruction: String
        get() {
            val side = when (direction) {
                PaceDirection.LEFT -> "left"
                PaceDirection.RIGHT -> "right"
                PaceDirection.STRAIGHT -> "straight"
            }
            return when (grade) {
                PaceNoteGrade.START -> "Stage start"
                PaceNoteGrade.FINISH -> "Arrive at your destination"
                PaceNoteGrade.STRAIGHT -> "Continue straight"
                PaceNoteGrade.KEEP -> "Keep $side"
                PaceNoteGrade.EXIT -> "Take the exit on the $side"
                PaceNoteGrade.ROUNDABOUT ->
                    "At the roundabout, take the " + (roundaboutExit?.let { VoicePromptPlanner.ordinal(it) + " exit" } ?: "exit")
                PaceNoteGrade.SIX, PaceNoteGrade.FIVE -> "Slight $side"
                PaceNoteGrade.FOUR, PaceNoteGrade.THREE, PaceNoteGrade.SQUARE -> "Turn $side"
                PaceNoteGrade.TWO, PaceNoteGrade.ONE -> "Turn sharp $side"
                PaceNoteGrade.HAIRPIN -> if (abs(turnAngleDeg) >= 170) "Make a U-turn" else "Turn sharp $side"
            }
        }

    /** What is read out loud: the card wording, with the exit number when there is one. */
    val spokenInstruction: String
        get() = if (grade == PaceNoteGrade.EXIT && !exitNumber.isNullOrBlank()) {
            "Take exit $exitNumber on the ${dirWord().lowercase()}"
        } else {
            instruction
        }

    /** Short form of [instruction] for the "then ..." part of a card. */
    val shortInstruction: String
        get() = when (grade) {
            PaceNoteGrade.FINISH -> "Arrive"
            PaceNoteGrade.ROUNDABOUT -> "Roundabout" + (roundaboutExit?.let { ", exit $it" } ?: "")
            else -> instruction
        }

    private fun dirWord(): String = when (direction) {
        PaceDirection.LEFT -> "Left"
        PaceDirection.RIGHT -> "Right"
        PaceDirection.STRAIGHT -> "Straight"
    }
}

/** The live pace note shown while driving a route. */
data class PaceNoteGuidance(
    val note: PaceNote,
    val distanceToTurnMeters: Double,
    val roadName: String?,
    /** Where an exit or fork leads, from the road signs, for when the ramp itself has no name. */
    val destinations: String? = null,
    /** A second corner close behind the first ("6 Left into Sq Right"). */
    val intoNote: PaceNote? = null,
    val remainingMeters: Double = 0.0,
    val offRoute: Boolean = false,
    /** The traffic light or stop sign the turn is made at, when the map has one there. */
    val control: RoadControlType? = null,
    /** False while the car still has to pass another light (or stop sign) before that one. */
    val controlIsNext: Boolean = true,
    /** How far before the corner there are other places to turn the same way, nearest to it first. */
    val otherTurnsBeforeMeters: List<Double> = emptyList(),
    /** True when the car stays on the road it is already on ("to stay on", not "onto"). */
    val sameRoad: Boolean = false
) {
    /** The words between the call and the road's name. */
    val ontoWords: String
        get() = if (sameRoad && note.grade != PaceNoteGrade.HAIRPIN && note.grade != PaceNoteGrade.FINISH) "to stay on" else "onto"
}

object PaceNoteGrader {

    fun signedTurnAngle(bearingBefore: Int, bearingAfter: Int): Int {
        var delta = (bearingAfter - bearingBefore) % 360
        if (delta > 180) delta -= 360
        if (delta < -180) delta += 360
        return delta
    }

    fun grade(maneuver: RouteManeuver): PaceNote? {
        val angle = signedTurnAngle(maneuver.bearingBefore, maneuver.bearingAfter)
        val modifier = maneuver.modifier.orEmpty()
        val modifierDir = when {
            modifier.contains("left") -> PaceDirection.LEFT
            modifier.contains("right") -> PaceDirection.RIGHT
            else -> null
        }
        val direction = modifierDir ?: when {
            modifier == "uturn" -> PaceDirection.LEFT
            angle < -8 -> PaceDirection.LEFT
            angle > 8 -> PaceDirection.RIGHT
            else -> PaceDirection.STRAIGHT
        }
        // OSRM's modifier is its own classification of the turn and is more reliable than the two
        // bearings at the junction point, which follow turn lanes and slip roads. Keep the graded
        // angle inside the range the modifier allows, so "turn left" is never called as a gentle
        // bend (or a keep) and "slight right" is never called as a square.
        val absAngle = adjustedAngleForModifier(abs(angle), modifier)

        if (modifierDir != null && maneuver.type in LANE_CHOICE_TYPES) {
            // "Sharp" is sometimes said of a mere split, where the first few meters of a lane point
            // oddly. There the turn has to show in the junction and in the route's own shape too.
            val shown = if (modifier.startsWith("sharp")) {
                minOf(abs(angle), maneuver.routeAngleDeg?.let { abs(it) } ?: 180)
            } else if (modifier.startsWith("slight")) {
                abs(angle)
            } else {
                // A turn lane can leave the junction gently and still lead round a full corner.
                maxOf(abs(angle), maneuver.routeAngleDeg?.let { abs(it) } ?: 0)
            }
            if (maneuver.sameRoad) {
                if (shown < REAL_TURN_DEG) {
                    // Following the road you are on is never a turn: a lane choice at most.
                    val gentleBend = maneuver.type in BEND_TYPES && modifier.startsWith("slight") && shown < 30
                    return if (gentleBend) null else PaceNote(PaceNoteGrade.KEEP, direction, angle)
                }
                // The road itself turns at the junction. Call the turn it makes, not a sharper one.
                val turn = if (modifier.startsWith("sharp")) shown else absAngle
                return PaceNote(gradeForAngle(turn, atJunction = maneuver.type !in BEND_TYPES, modifier = modifier), direction, angle)
            }
            if (maneuver.type == "fork" && modifier.startsWith("sharp") && shown < REAL_TURN_DEG) {
                return PaceNote(PaceNoteGrade.KEEP, direction, angle)
            }
        }

        return when (maneuver.type) {
            "depart" -> null
            "arrive" -> PaceNote(
                if (maneuver.isWaypoint) PaceNoteGrade.START else PaceNoteGrade.FINISH,
                PaceDirection.STRAIGHT,
                0
            )
            "roundabout", "rotary", "roundabout turn", "exit roundabout", "exit rotary" ->
                if (maneuver.type.startsWith("exit")) {
                    null
                } else {
                    PaceNote(PaceNoteGrade.ROUNDABOUT, direction, angle, maneuver.roundaboutExit)
                }
            "off ramp" ->
                // Leaving the highway: "Take the exit on the right", unless OSRM says it is a real turn.
                if (absAngle < 35 && direction == PaceDirection.LEFT && !maneuver.fromFreeway && maneuver.exitNumber == null) {
                    // A left turn lane at an interchange on an ordinary road. "Take the exit" means
                    // leaving a freeway, so there it only confused.
                    PaceNote(PaceNoteGrade.KEEP, direction, angle)
                } else if (absAngle < 35 && !isRealTurnModifier(modifier)) {
                    PaceNote(
                        PaceNoteGrade.EXIT,
                        if (direction == PaceDirection.STRAIGHT) PaceDirection.RIGHT else direction,
                        angle,
                        exitNumber = maneuver.exitNumber
                    )
                } else {
                    PaceNote(gradeForAngle(absAngle, atJunction = false, modifier = modifier), direction, angle)
                }
            "fork", "on ramp", "merge" ->
                if (absAngle < 35 && !isRealTurnModifier(modifier)) {
                    PaceNote(PaceNoteGrade.KEEP, if (direction == PaceDirection.STRAIGHT) PaceDirection.RIGHT else direction, angle)
                } else {
                    PaceNote(gradeForAngle(absAngle, atJunction = false, modifier = modifier), direction, angle)
                }
            "new name", "continue", "notification" ->
                // Road just changes name, or follows a bend: call it only when it really is a corner.
                if (absAngle < 30 && modifier != "uturn") null
                else PaceNote(gradeForAngle(absAngle, atJunction = false, modifier = modifier), direction, angle)
            else -> {
                if (modifier == "straight" || (absAngle < 12 && modifierDir == null)) {
                    null // Straight through a junction needs no call.
                } else {
                    PaceNote(gradeForAngle(absAngle, atJunction = true, modifier = modifier), direction, angle)
                }
            }
        }
    }

    /** Less than this and staying on the same road is a lane choice, not a turn. */
    private const val REAL_TURN_DEG = 45
    private val BEND_TYPES = setOf("new name", "continue", "notification")
    private val LANE_CHOICE_TYPES = BEND_TYPES + setOf("turn", "end of road", "fork", "on ramp", "merge")

    /** "left", "right", "sharp left", "sharp right", "uturn": the driver really turns, not just bears. */
    private fun isRealTurnModifier(modifier: String): Boolean =
        modifier == "uturn" || ((modifier.contains("left") || modifier.contains("right")) && !modifier.startsWith("slight"))

    internal fun adjustedAngleForModifier(absAngle: Int, modifier: String): Int = when {
        modifier.startsWith("sharp") -> absAngle.coerceIn(110, 179)
        modifier.startsWith("slight") -> absAngle.coerceAtMost(44)
        modifier == "left" || modifier == "right" -> absAngle.coerceIn(60, 149)
        else -> absAngle
    }

    internal fun gradeForAngle(absAngle: Int, atJunction: Boolean, modifier: String): PaceNoteGrade = when {
        modifier == "uturn" || absAngle >= 150 -> PaceNoteGrade.HAIRPIN
        absAngle >= 128 -> PaceNoteGrade.ONE
        absAngle >= 108 -> PaceNoteGrade.TWO
        absAngle >= 78 -> if (atJunction) PaceNoteGrade.SQUARE else PaceNoteGrade.THREE
        absAngle >= 60 -> PaceNoteGrade.THREE
        absAngle >= 45 -> PaceNoteGrade.FOUR
        absAngle >= 30 -> PaceNoteGrade.FIVE
        else -> PaceNoteGrade.SIX
    }

    fun formatDistance(meters: Double, useMetric: Boolean): String {
        val m = meters.coerceAtLeast(0.0)
        return if (useMetric) {
            when {
                m < 1000 -> "${roundMeters(m)} m"
                else -> String.format(Locale.US, "%.1f km", m / 1000.0)
            }
        } else {
            val feet = m * 3.28084
            when {
                feet < 1000 -> "${roundFeet(feet)} ft"
                else -> String.format(Locale.US, "%.1f mi", m / 1609.344)
            }
        }
    }

    /** Steps a driver can read at a glance; Android Auto's turn card uses the same ones. */
    internal fun roundFeet(feet: Double): Int = roundTo(feet, if (feet < 300) 10 else 50)

    internal fun roundMeters(meters: Double): Int = roundTo(meters, if (meters < 100) 5 else 10)

    private fun roundTo(value: Double, step: Int): Int = ((value / step).toInt() * step).coerceAtLeast(0)
}

/**
 * Follows the driver along a route polyline: where they are along it, how far off it they are,
 * and which pace note is next. Searches near the last match so long routes stay cheap per GPS fix.
 */
class RouteProgressTracker(
    val routePoints: List<GeoPointData>,
    maneuvers: List<RouteManeuver>,
    /**
     * Rally stage mode: also call every corner found in the road's shape ([StageCorners]), not only
     * the router's junction turns.
     */
    private val stageCorners: Boolean = false
) {
    private val cumulative = DoubleArray(routePoints.size)
    val totalMeters: Double
    private var lastIndex = 0
    private var lastAlong: Double? = null
    private val gradedNotes: List<Pair<RouteManeuver, PaceNote>> = run {
        // The router's distances are placed on the line itself, so the countdown ends at the turn.
        val router = snappedToRoute(routePoints, maneuvers).mapNotNull { m -> PaceNoteGrader.grade(m)?.let { m to it } }
        if (!stageCorners) {
            router
        } else {
            val extra = StageCorners.asManeuverNotes(routePoints, router.map { it.first.distanceFromStartMeters })
            (router + extra).sortedBy { it.first.distanceFromStartMeters }
        }
    }

    init {
        var acc = 0.0
        for (i in routePoints.indices) {
            if (i > 0) {
                acc += GpsTelemetryManager.haversineMeters(
                    routePoints[i - 1].lat, routePoints[i - 1].lng,
                    routePoints[i].lat, routePoints[i].lng
                )
            }
            cumulative[i] = acc
        }
        totalMeters = acc
    }

    /** Lights and stop signs on this route; they arrive a moment after the route itself. */
    var controls: List<RouteControl> = emptyList()
        set(value) {
            field = value
            junctionControls = RouteControls.perJunction(value)
            turnControls = gradedNotes.map { (maneuver, note) ->
                if (value.isEmpty() || note.grade !in TURN_GRADES) return@map null
                val at = alongAt(maneuver) ?: return@map null
                RouteControls.atTurn(value, at)?.let { it to at }
            }
        }
    private var junctionControls: List<RouteControl> = emptyList()
    /** For each graded note, the control its turn is made at and how far along the route that is. */
    private var turnControls: List<Pair<RoadControlType, Double>?> = emptyList()

    /** Where a turn sits on this polyline; the router's own distances drift a little on long routes. */
    private fun alongAt(maneuver: RouteManeuver): Double? {
        val expected = maneuver.distanceFromStartMeters
        val slack = 60.0 + expected * 0.02
        val best = nearestPoint(routePoints, cumulative, maneuver, expected, slack)
        return best?.takeIf { it.second <= 30.0 }?.let { cumulative[it.first] }
    }

    data class Match(
        val alongMeters: Double,
        val offsetMeters: Double,
        val segmentIndex: Int,
        /** Which way the route runs here, in degrees. */
        val routeBearingDeg: Double = 0.0
    )

    /**
     * True when the car at [point] has clearly left the route: far from it, or some way from it and
     * driving in another direction, as right after turning off it, or on it but going back the
     * way it came.
     */
    fun hasLeft(match: Match, point: GeoPointData, accuracyMeters: Float): Boolean {
        val farMeters = maxOf(45.0, accuracyMeters * 1.5 + 15.0)
        if (match.offsetMeters > farMeters) return point.speedMph >= 4.0
        if (point.speedMph < 8.0 || point.bearing <= 0f) return false
        val turn = degreesApart(point.bearing.toDouble(), match.routeBearingDeg)
        if (point.speedMph >= WRONG_WAY_MPH && turn > WRONG_WAY_DEGREES) return true
        return match.offsetMeters > maxOf(15.0, accuracyMeters.toDouble()) && turn > 60.0
    }

    /**
     * Where on the route the car at [point] is. A route can pass the same place twice, such as out
     * and back on one road or on both sides of a divided one, so of the pieces nearby the one that
     * runs the car's way and carries on from the last match wins.
     */
    fun match(point: GeoPointData): Match? =
        match(point.lat, point.lng, point.bearing.toDouble().takeIf { point.speedMph >= HEADING_MIN_MPH && it > 0.0 })

    fun match(lat: Double, lng: Double, headingDeg: Double? = null): Match? {
        if (routePoints.size < 2) return null
        val window = 400
        var best = locateBest(lat, lng, headingDeg, (lastIndex - 40).coerceAtLeast(0), (lastIndex + window).coerceAtMost(routePoints.lastIndex))
        if (best == null || best.offsetMeters > 60.0) {
            // Lost the local window (GPS jump, reroute, tunnel): search the whole route.
            val global = locateBest(lat, lng, headingDeg, 0, routePoints.lastIndex)
            if (global != null && (best == null || global.offsetMeters < best.offsetMeters)) best = global
        }
        if (best != null) {
            lastIndex = best.segmentIndex
            lastAlong = best.alongMeters
        }
        return best
    }

    private fun locateBest(lat: Double, lng: Double, headingDeg: Double?, from: Int, to: Int): Match? {
        val mPerLat = 111_320.0
        val mPerLng = (111_320.0 * cos(Math.toRadians(lat))).coerceAtLeast(1.0)
        val last = lastAlong
        var bestCost = Double.MAX_VALUE
        var bestDist = Double.MAX_VALUE
        var bestAlong = 0.0
        var bestIdx = -1
        for (i in from until to) {
            val a = routePoints[i]
            val b = routePoints[i + 1]
            val ax = (a.lng - lng) * mPerLng
            val ay = (a.lat - lat) * mPerLat
            val bx = (b.lng - lng) * mPerLng
            val by = (b.lat - lat) * mPerLat
            val dx = bx - ax
            val dy = by - ay
            val lenSq = dx * dx + dy * dy
            val t = if (lenSq > 1e-6) ((-ax * dx - ay * dy) / lenSq).coerceIn(0.0, 1.0) else 0.0
            val d = hypot(ax + t * dx, ay + t * dy)
            if (d >= bestCost) continue
            val along = cumulative[i] + t * (cumulative[i + 1] - cumulative[i])
            var cost = d
            if (headingDeg != null && lenSq > 1e-6 &&
                degreesApart(headingDeg, Math.toDegrees(kotlin.math.atan2(dx, dy))) > OPPOSITE_DEGREES
            ) cost += OPPOSITE_COST_METERS
            if (last != null && abs(along - last) > FAR_ALONG_METERS) cost += FAR_ALONG_COST_METERS
            if (cost < bestCost) {
                bestCost = cost
                bestDist = d
                bestIdx = i
                bestAlong = along
            }
        }
        if (bestIdx < 0) return null
        val a = routePoints[bestIdx]
        val b = routePoints[bestIdx + 1]
        val bearing = Math.toDegrees(kotlin.math.atan2((b.lng - a.lng) * mPerLng, (b.lat - a.lat) * mPerLat))
        return Match(bestAlong, bestDist, bestIdx, (bearing + 360.0) % 360.0)
    }

    fun guidanceAt(alongMeters: Double, offRoute: Boolean): PaceNoteGuidance? {
        // A note stays up until the driver is a few meters past the corner.
        val idx = gradedNotes.indexOfFirst { it.first.distanceFromStartMeters > alongMeters - 6.0 }
        if (idx < 0) return null
        val (maneuver, note) = gradedNotes[idx]
        val dist = (maneuver.distanceFromStartMeters - alongMeters).coerceAtLeast(0.0)
        val into = gradedNotes.getOrNull(idx + 1)?.takeIf {
            it.first.distanceFromStartMeters - maneuver.distanceFromStartMeters <= (if (stageCorners) 120.0 else 200.0) &&
                it.second.grade != PaceNoteGrade.STRAIGHT
        }?.second
        val turnControl = turnControls.getOrNull(idx)
        val controlIsNext = turnControl == null || junctionControls.none {
            it.type == turnControl.first && it.alongMeters > alongMeters + 5.0 &&
                it.alongMeters < turnControl.second - RouteControls.reachBefore(it.type)
        }
        return PaceNoteGuidance(
            note = note,
            distanceToTurnMeters = dist,
            roadName = maneuver.roadName,
            destinations = maneuver.destinations,
            intoNote = into,
            remainingMeters = (totalMeters - alongMeters).coerceAtLeast(0.0),
            offRoute = offRoute,
            control = turnControl?.first,
            controlIsNext = controlIsNext,
            otherTurnsBeforeMeters = if (note.grade !in TURN_GRADES) emptyList() else {
                maneuver.otherTurns.filter { it.direction == note.direction }.map { it.beforeMeters }.sorted()
            },
            sameRoad = maneuver.sameRoad
        )
    }

    /** A point [aheadMeters] further along the route from [alongMeters]. */
    fun pointAhead(alongMeters: Double, aheadMeters: Double): GeoPointData? {
        if (routePoints.size < 2) return null
        val target = (alongMeters + aheadMeters).coerceAtMost(totalMeters)
        var i = lastIndex.coerceIn(0, routePoints.lastIndex - 1)
        while (i < routePoints.lastIndex - 1 && cumulative[i + 1] < target) i++
        val segLen = cumulative[i + 1] - cumulative[i]
        val t = if (segLen > 0.01) ((target - cumulative[i]) / segLen).coerceIn(0.0, 1.0) else 0.0
        val a = routePoints[i]
        val b = routePoints[i + 1]
        return GeoPointData(lat = a.lat + (b.lat - a.lat) * t, lng = a.lng + (b.lng - a.lng) * t)
    }

    companion object {
        /** Slower than this the GPS direction is noise. */
        private const val HEADING_MIN_MPH = 8.0
        /** Pieces of the route running more than this away from the car's direction go the other way... */
        private const val OPPOSITE_DEGREES = 120.0
        /** ...and only count when nothing running the car's way is about this much further off. */
        private const val OPPOSITE_COST_METERS = 30.0
        /** The car can't have moved this far along the route since the last fix a second ago... */
        private const val FAR_ALONG_METERS = 300.0
        /** ...so such a piece has to be clearly closer. */
        private const val FAR_ALONG_COST_METERS = 15.0
        /** On the route but driving back along it, after a U-turn. */
        private const val WRONG_WAY_MPH = 15.0
        private const val WRONG_WAY_DEGREES = 150.0

        private fun degreesApart(a: Double, b: Double): Double = abs(((a - b) % 360.0 + 540.0) % 360.0 - 180.0)

        /**
         * [maneuvers] with their distances measured along [points]. Routers measure a little
         * differently, and over a long route that adds up to a turn that is called late or stays up
         * after it is made. One that isn't found on the line keeps the router's distance.
         */
        fun snappedToRoute(points: List<GeoPointData>, maneuvers: List<RouteManeuver>): List<RouteManeuver> {
            if (points.size < 2 || maneuvers.isEmpty()) return maneuvers
            val along = DoubleArray(points.size)
            for (i in 1 until points.size) {
                along[i] = along[i - 1] + GpsTelemetryManager.haversineMeters(points[i - 1].lat, points[i - 1].lng, points[i].lat, points[i].lng)
            }
            return maneuvers.map { m ->
                val slack = 60.0 + m.distanceFromStartMeters * 0.02
                val best = nearestPoint(points, along, m, m.distanceFromStartMeters, slack)
                if (best == null || best.second >= 15.0) m else m.copy(distanceFromStartMeters = along[best.first])
            }
        }

        /**
         * The route point nearest to [m] among those within [slack] meters of [expected] along the
         * route, with its distance, or null when none is close. This runs for every turn each time
         * the route is refreshed, and a road trip has tens of thousands of points: only the few near
         * the turn are measured.
         */
        private fun nearestPoint(
            points: List<GeoPointData>,
            along: DoubleArray,
            m: RouteManeuver,
            expected: Double,
            slack: Double
        ): Pair<Int, Double>? {
            val found = java.util.Arrays.binarySearch(along, expected - slack)
            var i = if (found >= 0) found else -found - 1
            // The same distance can appear more than once.
            while (i > 0 && along[i - 1] >= expected - slack) i--
            var best = -1
            var bestOff = Double.MAX_VALUE
            while (i < along.size && along[i] <= expected + slack) {
                if (abs(points[i].lat - m.lat) <= NEARBY_LAT_DEG) {
                    val off = GpsTelemetryManager.haversineMeters(points[i].lat, points[i].lng, m.lat, m.lng)
                    if (off < bestOff) {
                        bestOff = off
                        best = i
                    }
                }
                i++
            }
            return if (best < 0) null else best to bestOff
        }

        /** About 55 m north to south: further away than any turn is looked for. */
        private const val NEARBY_LAT_DEG = 0.0005

        /** Real corners, where "at the light" helps: not lane choices, exits, roundabouts or the finish. */
        private val TURN_GRADES = setOf(
            PaceNoteGrade.SIX, PaceNoteGrade.FIVE, PaceNoteGrade.FOUR, PaceNoteGrade.THREE, PaceNoteGrade.TWO,
            PaceNoteGrade.ONE, PaceNoteGrade.SQUARE, PaceNoteGrade.HAIRPIN
        )
    }
}

/** Stage time as m:ss.t, for example 2:41.7. */
fun formatStageTime(ms: Long): String {
    val safe = ms.coerceAtLeast(0L)
    val minutes = safe / 60_000L
    val seconds = (safe % 60_000L) / 1000L
    val tenths = (safe % 1000L) / 100L
    return String.format(Locale.US, "%d:%02d.%d", minutes, seconds, tenths)
}

/**
 * Arrow drawing for a pace-note sign in a unit square (0..1, y down), shared by the phone UI and
 * the Android Auto surface so both draw the same sign.
 */
object PaceSignGeometry {
    /** Grey for the branch of a split that isn't taken. */
    const val OTHER_BRANCH_ARGB = 0xFF71717A

    data class Shape(
        val arrow: List<Pair<Float, Float>>,
        val headLeft: Pair<Float, Float>?,
        val headTip: Pair<Float, Float>?,
        val headRight: Pair<Float, Float>?,
        val roundaboutCircle: Triple<Float, Float, Float>? = null,
        /** The branch not taken, drawn dimmed behind the arrow. */
        val otherBranch: List<Pair<Float, Float>> = emptyList()
    )

    fun shapeFor(note: PaceNote): Shape {
        val dir = when (note.direction) {
            PaceDirection.LEFT -> -1f
            PaceDirection.RIGHT -> 1f
            PaceDirection.STRAIGHT -> 0f
        }
        return when (note.grade) {
            PaceNoteGrade.START, PaceNoteGrade.FINISH -> Shape(emptyList(), null, null, null)
            PaceNoteGrade.STRAIGHT -> build(0.5f, 0.86f, 0.66f, 0f, 0f, 0f)
            // The road splits in two and the arrow follows one side, still pointing ahead.
            PaceNoteGrade.KEEP -> keepShape(if (dir == 0f) 1f else dir)
            // Leaving the road: one straight diagonal arrow, like the ↗ / ↖ on an exit sign.
            PaceNoteGrade.EXIT ->
                build(0.5f - dir * 0.2f, 0.78f, 0.56f, 0f, 0f, 0f, initialHeading = dir * 45f)
            PaceNoteGrade.HAIRPIN -> build(0.5f - dir * 0.15f, 0.86f, 0.32f, dir * 180f, 0.47f, 0.12f)
            PaceNoteGrade.SQUARE -> build(0.5f - dir * 0.16f, 0.86f, 0.42f, dir * 90f, 0.02f, 0.30f)
            PaceNoteGrade.ROUNDABOUT -> {
                val turn = note.turnAngleDeg.toFloat().coerceIn(-170f, 170f)
                val base = build(0.5f, 0.9f, 0.18f, 0f, 0f, 0f)
                // Exit spoke leaving the ring at the turn angle.
                val cx = 0.5f
                val cy = 0.5f
                val r = 0.18f
                val rad = Math.toRadians(turn.toDouble())
                val sx = cx + (kotlin.math.sin(rad) * r).toFloat()
                val sy = cy - (kotlin.math.cos(rad) * r).toFloat()
                val exit = build(sx, sy, 0.2f, turn, 0f, 0f, initialHeading = turn)
                Shape(
                    arrow = base.arrow + listOf(Float.NaN to Float.NaN) + exit.arrow,
                    headLeft = exit.headLeft,
                    headTip = exit.headTip,
                    headRight = exit.headRight,
                    roundaboutCircle = Triple(cx, cy, r)
                )
            }
            else -> {
                val theta = when (note.grade) {
                    PaceNoteGrade.SIX -> 25f
                    PaceNoteGrade.FIVE -> 38f
                    PaceNoteGrade.FOUR -> 52f
                    PaceNoteGrade.THREE -> 68f
                    PaceNoteGrade.TWO -> 110f
                    PaceNoteGrade.ONE -> 132f
                    else -> 45f
                }
                val shift = 0.13f * (theta / 90f).coerceAtMost(1.2f)
                build(0.5f - dir * shift, 0.86f, 0.30f, dir * theta, 0.24f, 0.12f)
            }
        }
    }

    private fun keepShape(dir: Float): Shape {
        fun branch(side: Float, topY: Float): List<Pair<Float, Float>> {
            val spread = 0.21f
            // An S-bend from the stem out to the lane, then straight ahead.
            val bend = (0..8).map { k ->
                val t = k / 8f
                val ease = t * t * (3f - 2f * t)
                (0.5f + side * spread * ease) to (0.66f - 0.26f * t)
            }
            return bend + ((0.5f + side * spread) to topY)
        }
        val arrow = listOf(0.5f to 0.86f) + branch(dir, 0.17f)
        val (x, y) = arrow.last()
        return Shape(
            arrow = arrow,
            headLeft = (x - 0.10f) to (y + 0.11f),
            headTip = x to y,
            headRight = (x + 0.10f) to (y + 0.11f),
            otherBranch = branch(-dir, 0.24f)
        )
    }

    private fun build(
        startX: Float,
        startY: Float,
        straight1: Float,
        turnDeg: Float,
        arcLen: Float,
        straight2: Float,
        initialHeading: Float = 0f
    ): Shape {
        val pts = ArrayList<Pair<Float, Float>>(16)
        var x = startX
        var y = startY
        var heading = initialHeading.toDouble()
        pts.add(x to y)
        fun step(d: Float) {
            val r = Math.toRadians(heading)
            x += (kotlin.math.sin(r) * d).toFloat()
            y -= (kotlin.math.cos(r) * d).toFloat()
            pts.add(x to y)
        }
        if (straight1 > 0f) step(straight1)
        if (turnDeg != 0f) {
            val n = 8
            for (k in 1..n) {
                heading = initialHeading + turnDeg * k / n.toDouble()
                step(arcLen / n)
            }
        }
        if (straight2 > 0f) step(straight2)
        val headLen = 0.13f
        fun wing(offsetDeg: Double): Pair<Float, Float> {
            val r = Math.toRadians(heading + 180.0 + offsetDeg)
            return (x + (kotlin.math.sin(r) * headLen).toFloat()) to (y - (kotlin.math.cos(r) * headLen).toFloat())
        }
        return Shape(pts, wing(-38.0), x to y, wing(38.0))
    }
}

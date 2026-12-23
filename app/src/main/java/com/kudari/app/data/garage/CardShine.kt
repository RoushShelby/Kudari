package com.kudari.app.data.garage

import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * The light on foil and holofoil cards, shared by the Garage cards and the drive card: a wide, soft
 * sheen with no edges, and tiny flecks in the foil that sparkle where it falls.
 */
object CardShine {
    /** How bright the sheen is, from 0 to 1. Kept low, so the picture under it keeps its colors. */
    fun sheen(finish: CardFinish): Float = when (finish) {
        CardFinish.PLAIN -> 0f
        CardFinish.FOIL -> 0.2f
        // The rainbow already lights the card up.
        CardFinish.HOLO -> 0.13f
    }

    /** Where the sheen is worked out, evenly spread from one edge of its light to the other. */
    val STOPS: List<Float> = List(13) { it / 12f }

    /** A bit of foil. [x] and [y] go from 0 to 1 over the card, and [size] from 0 to 1. */
    class Fleck(val x: Float, val y: Float, val size: Float, private val facing: Float) {
        /** From 0 to 1: each fleck faces its own way, so they light up at different tilts. */
        fun sparkle(tiltX: Float, tiltY: Float): Float =
            sin(facing + tiltX * 9f + tiltY * 7f).coerceAtLeast(0f).pow(2)
    }

    /** The same flecks on every card and every phone. Most are tiny. */
    val flecks: List<Fleck> = Random(18).run {
        List(900) { Fleck(nextFloat(), nextFloat(), nextFloat().pow(8), nextFloat() * 2 * PI.toFloat()) }
    }

    /** The light at [at], from 0 to 1 across the sheen: full in the middle and fading out smoothly. */
    fun light(at: Float): Float = if (abs(at - 0.5f) >= 0.5f) 0f else cos((at - 0.5f) * PI.toFloat()).pow(2)
}

package com.kudari.app.data.garage

import androidx.compose.ui.graphics.ImageBitmap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** The driver's car as the map draws it. See [com.kudari.app.ui.components.drawMapCar]. */
sealed interface MapCar {
    /** A small 3D car in the paint color of the Garage car. [sheet] is laid out as in [ToySheet]. */
    class Toy(val sheet: ImageBitmap) : MapCar

    /** The Garage car's own picture, cut to a circle. */
    class Badge(val face: ImageBitmap, val isPhoto: Boolean) : MapCar
}

/** Which picture of a toy car to draw, mirrored or not, and how far to turn it on screen. */
data class ToyFrame(val index: Int, val mirrored: Boolean, val turnDeg: Float)

/** How the toy car sheets are laid out. Made by `tools/toy-cars/render.js`, which must match. */
object ToySheet {
    const val COLUMNS = 6
    const val ROWS = 7
    const val STEP_DEG = 5

    /** The map tilt the turned pictures were made for. */
    const val TILT_DEG = 58f

    /** The car from straight above, pointing up. */
    const val FLAT_INDEX = 180 / STEP_DEG + 1

    /** Where the car stands in a turned picture, as a share of its height. It is the middle in the flat one. */
    const val GROUND_Y = 0.5f + 0.35f / 3.9f

    /** The picture nearest to a heading on screen. The left half of the circle is the right half mirrored. */
    fun turned(headingDeg: Double): ToyFrame {
        val h = ((headingDeg % 360.0) + 360.0) % 360.0
        val mirrored = h > 180.0
        val half = if (mirrored) 360.0 - h else h
        val index = (half / STEP_DEG).roundToInt()
        // Half of what is left over: turning the picture all the way would make the car look like it leans.
        val rest = (half - index * STEP_DEG).toFloat() / 2f
        return ToyFrame(index, mirrored, if (mirrored) 0f - rest else rest)
    }

    /** 0 on a flat map, 1 once it is tilted enough for the turned pictures. */
    fun tiltShare(tiltDeg: Float): Float = ((tiltDeg - 12f) / 20f).coerceIn(0f, 1f)
}

/** Puts a toy car together from its pictures: paint, parts and edge. */
object CarPaint {
    /** Paints the body or wheels of [base] in place: adds [color], as bright as [light] says, and leaves the outline alone. */
    fun apply(base: IntArray, light: IntArray, color: Int) {
        for (i in base.indices) {
            val b = base[i]
            val l = light[i]
            if (b ushr 24 == 0 || l and 0xFFFFFF == 0) continue
            fun mix(shift: Int): Int {
                val added = (l shr shift and 0xFF) * (color shr shift and 0xFF) / 255
                return min(255, (b shr shift and 0xFF) + added) shl shift
            }
            base[i] = (b and 0xFF000000.toInt()) or mix(16) or mix(8) or mix(0)
        }
    }

    /** Puts the pixels of a scoop or wing over [base]. [part] is see-through where it changes nothing. */
    fun lay(base: IntArray, part: IntArray) {
        for (i in base.indices) if (part[i] ushr 24 != 0) base[i] = part[i]
    }

    /** Whether a car in this color gets lost on the dark map. */
    fun needsEdge(color: Int): Boolean =
        (color shr 16 and 0xFF) * 0.3f + (color shr 8 and 0xFF) * 0.59f + (color and 0xFF) * 0.11f < 64f

    private const val EDGE = 0xCDD3DE
    private const val EDGE_STRENGTH = 0.6f

    /** Lights up the outside edge of the car in [pixels], over its see-through shadow. [reach] is in pixels. */
    fun addEdge(pixels: IntArray, width: Int, reach: Int) {
        val height = pixels.size / width
        fun solid(x: Int, y: Int) = pixels[y * width + x] ushr 24 >= 200
        val light = FloatArray(pixels.size)
        for (y in 0 until height) for (x in 0 until width) {
            if (!solid(x, y)) continue
            val inside = x > 0 && x < width - 1 && y > 0 && y < height - 1 &&
                solid(x - 1, y) && solid(x + 1, y) && solid(x, y - 1) && solid(x, y + 1)
            if (inside) continue
            for (dy in -reach..reach) for (dx in -reach..reach) {
                val u = x + dx
                val v = y + dy
                if (u !in 0 until width || v !in 0 until height || solid(u, v)) continue
                val share = (reach + 0.7f - sqrt((dx * dx + dy * dy).toFloat())).coerceIn(0f, 1f) * EDGE_STRENGTH
                if (share > light[v * width + u]) light[v * width + u] = share
            }
        }
        for (i in pixels.indices) {
            val share = light[i]
            if (share == 0f) continue
            val under = pixels[i]
            val rest = (under ushr 24) / 255f * (1f - share)
            val alpha = share + rest
            fun mix(shift: Int) = (((EDGE shr shift and 0xFF) * share + (under shr shift and 0xFF) * rest) / alpha).roundToInt() shl shift
            pixels[i] = ((alpha * 255f).roundToInt() shl 24) or mix(16) or mix(8) or mix(0)
        }
    }

    private const val HUES = 24
    private val BLACK = 0xFF1C1C1F.toInt()
    private val SILVER = 0xFFA4A8AE.toInt()
    private val WHITE = 0xFFF0F0EC.toInt()

    /** The paint of the car in a cut-out picture, from its ARGB [pixels]: the main strong color, or else black, silver or white. */
    fun of(pixels: IntArray): Int {
        val count = IntArray(HUES)
        var solid = 0
        var bright = 0
        var middle = 0
        for (p in pixels) {
            if (p ushr 24 < 200) continue
            solid++
            val value = value(p)
            if (value > 0.72f) bright++ else if (value > 0.42f) middle++
            if (isStrong(p)) count[hueBin(p)]++
        }
        if (solid == 0) return SILVER
        // A color often falls on both sides of a bin's edge, so its neighbors count too.
        val best = (0 until HUES).maxBy { near(count, it) }
        if (near(count, best) < solid * 0.15f) {
            return when {
                bright > solid * 0.35f -> WHITE
                bright + middle > solid * 0.4f -> SILVER
                else -> BLACK
            }
        }
        // The brightest, most vivid half of the paint; shade and tinted glass would make the toy car dull.
        val paint = pixels.filter { it ushr 24 >= 200 && isStrong(it) && binsApart(hueBin(it), best) <= 1 }
            .sortedByDescending { 2 * high(it) - low(it) }
            .let { it.take((it.size + 1) / 2) }
        fun mean(shift: Int) = paint.sumOf { (it shr shift) and 0xFF } / paint.size
        return (0xFF shl 24) or (mean(16) shl 16) or (mean(8) shl 8) or mean(0)
    }

    private fun near(count: IntArray, bin: Int) = count[bin] + count[(bin + 1) % HUES] + count[(bin + HUES - 1) % HUES]

    private fun binsApart(a: Int, b: Int): Int = abs(a - b).let { min(it, HUES - it) }

    private fun high(p: Int) = max(p shr 16 and 0xFF, max(p shr 8 and 0xFF, p and 0xFF))
    private fun low(p: Int) = min(p shr 16 and 0xFF, min(p shr 8 and 0xFF, p and 0xFF))
    private fun value(p: Int) = high(p) / 255f
    private fun isStrong(p: Int) = high(p) > 50 && high(p) - low(p) > high(p) * 0.4f

    private fun hueBin(p: Int): Int {
        val r = p shr 16 and 0xFF
        val g = p shr 8 and 0xFF
        val b = p and 0xFF
        val span = (high(p) - low(p)).toFloat()
        val sixth = when (high(p)) {
            r -> (g - b) / span
            g -> (b - r) / span + 2f
            else -> (r - g) / span + 4f
        }
        return ((sixth + 6f) % 6f / 6f * HUES).toInt().coerceIn(0, HUES - 1)
    }
}

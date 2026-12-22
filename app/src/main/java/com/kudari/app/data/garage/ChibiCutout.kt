package com.kudari.app.data.garage

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Cuts a car out of an image that sits on one flat studio backdrop, such as the chibi renders
 * the Gemini app makes from the Chibi Car Studio prompt. Runs on the phone with plain pixel math:
 * no network, no model download.
 *
 * The backdrop color is not fixed. It is read from the image's edges, so a yellow, blue or gray
 * studio all work. The backdrop is flood-filled in from the edges, so a part of the car that
 * happens to match the backdrop is kept as long as the car's outline encloses it. The soft
 * contact shadow under the car is kept as a see-through dark shadow instead of a colored smear.
 *
 * The backdrop doesn't have to be evenly lit. An overhead spotlight that leaves a brighter pool of
 * light on the floor is followed step by step: each pixel is compared with its backdrop
 * neighbour, not with one studio color, as long as it keeps the backdrop's hue. Shadows and the
 * car's outline are then measured against the local backdrop color, so no halo is left where
 * the light was brighter.
 *
 * A picture that is already cut out, with a see-through background, is only cropped. Its hidden
 * pixels read as black, so looking for a backdrop color there would eat into a black car.
 *
 * Pixels are ARGB ints, row by row, as `Bitmap.getPixels` gives them.
 */
object ChibiCutout {

    /** Within this RGB distance of the backdrop, a pixel is backdrop. */
    internal const val HARD_DISTANCE = 44.0

    /** Between HARD and this distance, an edge pixel is partly see-through (anti-aliasing). */
    internal const val SOFT_DISTANCE = 120.0

    /** At least this share of the edge samples must match the backdrop for it to count as flat. */
    internal const val MIN_FLAT_EDGE_SHARE = 0.6

    /** A backdrop pixel may differ this much from its backdrop neighbour (light falloff, noise). */
    internal const val LOCAL_STEP = 24.0

    /** A shadow pixel may differ this much from the pixel it was reached from: shadows fade in. */
    internal const val SHADOW_STEP = 36.0

    /** With at least this share of see-through pixels, the picture is already cut out. */
    internal const val MIN_CLEAR_SHARE = 0.1

    /** Pixels this faint count as see-through. */
    internal const val CLEAR_ALPHA = 8

    /** [HARD_DISTANCE] and [SHADOW_STEP] on a gray or white backdrop, and the darkest shadow there. */
    internal const val NEUTRAL_HARD_DISTANCE = 26.0
    internal const val NEUTRAL_SHADOW_STEP = 20.0
    internal const val NEUTRAL_SHADOW_MAX = 0.6f

    /** A gray backdrop darker than this can't be told from tires and black paint. */
    internal const val DARK_BACKDROP = 96

    /** Pixels this close to the removed backdrop get its tint taken out. */
    internal const val SPILL_BAND = 3

    class Result(
        val width: Int,
        val height: Int,
        /** ARGB pixels of the car on a transparent background, cropped to the car plus a margin. */
        val pixels: IntArray,
        /** The backdrop color that was removed, opaque ARGB, or 0 when it was already see-through. */
        val backdrop: Int
    )

    enum class Failure {
        /** The image's edges are not one flat color, so there is no studio backdrop to remove. */
        NO_FLAT_BACKDROP,
        /** The backdrop is black or dark gray, the same as tires, shadows and dark paint. */
        DARK_BACKDROP,
        /** Almost nothing, or almost everything, matched the backdrop. */
        NO_SUBJECT
    }

    sealed interface Outcome {
        data class Cut(val result: Result) : Outcome
        data class Failed(val reason: Failure) : Outcome
    }

    /**
     * The backdrop color, read from a ring of pixels along the image's edges, or null when the
     * edges are not one flat color.
     */
    fun detectBackdrop(pixels: IntArray, width: Int, height: Int): Int? {
        require(pixels.size == width * height) { "pixels must be width x height" }
        if (width < 8 || height < 8) return null
        val samples = ArrayList<Int>()
        val ring = max(1, min(width, height) / 100)
        val stepX = max(1, width / 160)
        val stepY = max(1, height / 160)
        for (r in 0 until ring) {
            var x = 0
            while (x < width) {
                samples += pixels[r * width + x]
                samples += pixels[(height - 1 - r) * width + x]
                x += stepX
            }
            var y = 0
            while (y < height) {
                samples += pixels[y * width + r]
                samples += pixels[y * width + (width - 1 - r)]
                y += stepY
            }
        }
        val reds = samples.map { red(it) }.sorted()
        val greens = samples.map { green(it) }.sorted()
        val blues = samples.map { blue(it) }.sorted()
        val mid = samples.size / 2
        val bg = argb(255, reds[mid], greens[mid], blues[mid])
        val flat = samples.count { distance(it, bg) < HARD_DISTANCE }
        return if (flat >= samples.size * MIN_FLAT_EDGE_SHARE) bg else null
    }

    fun cut(pixels: IntArray, width: Int, height: Int): Outcome {
        require(pixels.size == width * height) { "pixels must be width x height" }
        val clear = pixels.count { alpha(it) <= CLEAR_ALPHA }
        if (clear >= pixels.size * MIN_CLEAR_SHARE) return cropOnly(pixels, width, height, clear)
        val bg = detectBackdrop(pixels, width, height) ?: return Outcome.Failed(Failure.NO_FLAT_BACKDROP)
        // Better no cut-out than a car without its tires.
        if (chroma(bg) < NEUTRAL_CHROMA && max(red(bg), max(green(bg), blue(bg))) < DARK_BACKDROP) {
            return Outcome.Failed(Failure.DARK_BACKDROP)
        }
        val n = width * height
        // 0 = keep, 1 = backdrop, 2 = shadow. Filled in from the edges through backdrop or shadow pixels.
        val kind = ByteArray(n)
        val shadowAlpha = FloatArray(n)
        // The lit backdrop color at each removed pixel: the pixel itself, or for shadow the color around it.
        val ref = IntArray(n)
        val queue = IntArray(n)
        var head = 0
        var tail = 0

        // Black, gray and white paint has no color of its own to tell it from a gray or white
        // backdrop, so there a shadow has to be fainter, softer and down by the floor.
        val neutral = chroma(bg) < NEUTRAL_CHROMA
        val plain = if (neutral) NEUTRAL_HARD_DISTANCE else HARD_DISTANCE
        val shadowStep = if (neutral) NEUTRAL_SHADOW_STEP else SHADOW_STEP
        val shadowTop = if (neutral) shadowTop(pixels, width, height, bg) else 0

        fun visit(i: Int, local: Int, seed: Boolean, from: Int) {
            if (kind[i] != 0.toByte()) return
            val p = pixels[i]
            val isBackdrop = if (seed) {
                distance(p, bg) < HARD_DISTANCE
            } else {
                // Only brighter than the edges: a spotlight lights the middle, so a darker patch of
                // the backdrop's hue is shadow, or a reflection on the paint, never plain backdrop.
                distance(p, local) < LOCAL_STEP &&
                    (distance(p, bg) < plain || (sameHue(p, bg) && brightnessRatio(p, bg) in 1.0..2.5))
            }
            if (isBackdrop) {
                kind[i] = 1
                ref[i] = p or OPAQUE
            } else {
                // A shadow fades in softly. A hard jump from the backdrop is the car's outline, even
                // when the paint looks like a darker shade of the backdrop (gray on light blue).
                if (!seed && distance(p, pixels[from]) >= shadowStep) return
                if (i / width < shadowTop) return
                val a = shadowOpacity(p, local) ?: return
                if (neutral && a > NEUTRAL_SHADOW_MAX) return
                kind[i] = 2
                shadowAlpha[i] = a
                ref[i] = local
            }
            queue[tail++] = i
        }

        for (x in 0 until width) {
            visit(x, bg, true, -1)
            visit((height - 1) * width + x, bg, true, -1)
        }
        for (y in 0 until height) {
            visit(y * width, bg, true, -1)
            visit(y * width + width - 1, bg, true, -1)
        }
        while (head < tail) {
            val i = queue[head++]
            val x = i % width
            val y = i / width
            val local = ref[i]
            if (x > 0) visit(i - 1, local, false, i)
            if (x < width - 1) visit(i + 1, local, false, i)
            if (y > 0) visit(i - width, local, false, i)
            if (y < height - 1) visit(i + width, local, false, i)
        }

        val removed = tail
        if (removed < n * 0.15 || removed > n * 0.98) return Outcome.Failed(Failure.NO_SUBJECT)

        // How many steps each kept pixel is from the removed backdrop, up to SPILL_BAND.
        // The local backdrop color each of those pixels is measured against.
        val near = ByteArray(n)
        val nearRef = IntArray(n)
        var frontier = IntArray(0)
        run {
            val first = ArrayList<Int>()
            for (i in 0 until n) if (kind[i] == 0.toByte()) {
                val j = backdropNeighbour(kind, i, width, height)
                if (j < 0) continue
                near[i] = 1
                nearRef[i] = ref[j]
                first += i
            }
            frontier = first.toIntArray()
        }
        for (step in 2..SPILL_BAND) {
            val next = ArrayList<Int>()
            for (i in frontier) {
                val x = i % width
                val y = i / width
                for (j in intArrayOf(if (x > 0) i - 1 else -1, if (x < width - 1) i + 1 else -1, if (y > 0) i - width else -1, if (y < height - 1) i + width else -1)) {
                    if (j >= 0 && kind[j] == 0.toByte() && near[j] == 0.toByte()) {
                        near[j] = step.toByte()
                        nearRef[j] = nearRef[i]
                        next += j
                    }
                }
            }
            frontier = next.toIntArray()
        }

        val out = IntArray(n)
        for (i in 0 until n) {
            out[i] = when (kind[i].toInt()) {
                1 -> 0
                2 -> argb((shadowAlpha[i] * 255).roundToInt(), 0, 0, 0)
                else -> {
                    val p = pixels[i]
                    val step = near[i].toInt()
                    when {
                        step == 1 -> despill(edgePixel(p, nearRef[i]), nearRef[i], 1.0)
                        step > 1 -> despill(p or OPAQUE, nearRef[i], 1.0 - (step - 1).toDouble() / SPILL_BAND)
                        else -> p or OPAQUE
                    }
                }
            }
        }
        return Outcome.Cut(crop(out, width, height, bg))
    }

    /** The row where the floor under the car may start: the lower part of what isn't backdrop. */
    private fun shadowTop(pixels: IntArray, width: Int, height: Int, bg: Int): Int {
        val busy = (0 until height).filter { y ->
            (0 until width).count { distance(pixels[y * width + it], bg) >= SOFT_DISTANCE } > width / 20
        }
        if (busy.isEmpty()) return 0
        return busy.first() + ((busy.last() - busy.first()) * 0.6).roundToInt()
    }

    /** Keeps an already cut out picture as it is, windows and shadow included, without its empty border. */
    private fun cropOnly(pixels: IntArray, width: Int, height: Int, clear: Int): Outcome {
        if (clear > pixels.size * 0.98) return Outcome.Failed(Failure.NO_SUBJECT)
        val out = IntArray(pixels.size) { if (alpha(pixels[it]) <= CLEAR_ALPHA) 0 else pixels[it] }
        return Outcome.Cut(crop(out, width, height, 0))
    }

    /**
     * How dark a shadow this pixel is (0..1 opacity), when it is the backdrop color darkened, or
     * null when it is something else. Very dark pixels are left alone: they are more likely tires
     * or dark paint than shadow.
     */
    internal fun shadowOpacity(p: Int, bg: Int): Float? {
        val br = red(bg).toDouble()
        val bgG = green(bg).toDouble()
        val bb = blue(bg).toDouble()
        val bgLen2 = br * br + bgG * bgG + bb * bb
        if (bgLen2 < 1.0) return null
        val pr = red(p).toDouble()
        val pg = green(p).toDouble()
        val pb = blue(p).toDouble()
        val pLen2 = pr * pr + pg * pg + pb * pb
        if (pLen2 < 1.0) return null
        val dot = pr * br + pg * bgG + pb * bb
        val s = dot / bgLen2
        if (s < 0.04 || s > 1.0) return null
        // Same hue as the backdrop, only darker. Neutral dark pixels (tires, black paint) are not.
        val cos = dot / sqrt(pLen2 * bgLen2)
        if (cos < 0.985) return null
        // In deep shadow the hue gets unreliable; there it must still show some of the backdrop's color.
        val chroma = max(red(p), max(green(p), blue(p))) - min(red(p), min(green(p), blue(p)))
        if (s < 0.2 && chroma < 14) return null
        // A shadow is the backdrop with less light, so it keeps the backdrop's saturation. Gray
        // paint that merely reflects a pale backdrop is much less saturated, and is kept.
        val bgChroma = max(red(bg), max(green(bg), blue(bg))) - min(red(bg), min(green(bg), blue(bg)))
        val bgSat = bgChroma / max(1.0, max(br, max(bgG, bb)))
        val pSat = chroma / max(1.0, max(pr, max(pg, pb)))
        if (s >= 0.2 && pSat < bgSat * 0.85) return null
        return ((1.0 - s) * 0.9).coerceIn(0.0, 0.75).toFloat()
    }

    /** A plain-backdrop pixel next to [i], or -1 when there is none. */
    private fun backdropNeighbour(kind: ByteArray, i: Int, width: Int, height: Int): Int {
        val x = i % width
        val y = i / width
        return when {
            x > 0 && kind[i - 1] == ONE -> i - 1
            x < width - 1 && kind[i + 1] == ONE -> i + 1
            y > 0 && kind[i - width] == ONE -> i - width
            y < height - 1 && kind[i + width] == ONE -> i + width
            else -> -1
        }
    }

    /**
     * Whether [p] is the backdrop's color under brighter or dimmer light. On a colored backdrop
     * the tint must point the same way and stay clearly colored; on a gray or white backdrop the
     * pixel must stay nearly gray.
     */
    internal fun sameHue(p: Int, bg: Int): Boolean {
        val bgChroma = chroma(bg)
        if (bgChroma < NEUTRAL_CHROMA) return chroma(p) < NEUTRAL_CHROMA
        if (chroma(p) < bgChroma * 0.35) return false
        val bm = (red(bg) + green(bg) + blue(bg)) / 3.0
        val pm = (red(p) + green(p) + blue(p)) / 3.0
        val ur = red(bg) - bm
        val ug = green(bg) - bm
        val ub = blue(bg) - bm
        val vr = red(p) - pm
        val vg = green(p) - pm
        val vb = blue(p) - pm
        val dot = ur * vr + ug * vg + ub * vb
        val len = sqrt((ur * ur + ug * ug + ub * ub) * (vr * vr + vg * vg + vb * vb))
        return len > 0 && dot / len >= 0.94
    }

    private fun brightnessRatio(p: Int, bg: Int): Double =
        (red(p) + green(p) + blue(p) + 1.0) / (red(bg) + green(bg) + blue(bg) + 1.0)

    private fun chroma(c: Int) = max(red(c), max(green(c), blue(c))) - min(red(c), min(green(c), blue(c)))

    private const val NEUTRAL_CHROMA = 24

    /**
     * An outline pixel is a blend of the car and the backdrop. Its opacity follows how far it is
     * from the backdrop color, and the backdrop's share is taken back out of its color so the car
     * keeps no colored fringe.
     */
    internal fun edgePixel(p: Int, bg: Int): Int {
        val d = distance(p, bg)
        if (d >= SOFT_DISTANCE) return p or OPAQUE
        val a = ((d - HARD_DISTANCE) / (SOFT_DISTANCE - HARD_DISTANCE)).coerceIn(0.15, 1.0)
        fun unmix(c: Int, b: Int) = ((c - (1 - a) * b) / a).roundToInt().coerceIn(0, 255)
        return argb(
            (a * 255).roundToInt(),
            unmix(red(p), red(bg)),
            unmix(green(p), green(bg)),
            unmix(blue(p), blue(bg))
        )
    }

    /**
     * Takes the backdrop's tint back out of a pixel near the outline, where the studio color
     * bleeds onto the car. Only the part of the color that leans toward the backdrop's hue is
     * removed, and only by [strength], so deliberate colors on the car survive.
     */
    internal fun despill(p: Int, bg: Int, strength: Double): Int {
        val bgMean = (red(bg) + green(bg) + blue(bg)) / 3.0
        val ur = red(bg) - bgMean
        val ug = green(bg) - bgMean
        val ub = blue(bg) - bgMean
        val uLen = sqrt(ur * ur + ug * ug + ub * ub)
        if (uLen < 1.0) return p
        val mean = (red(p) + green(p) + blue(p)) / 3.0
        val cr = red(p) - mean
        val cg = green(p) - mean
        val cb = blue(p) - mean
        val along = (cr * ur + cg * ug + cb * ub) / uLen
        if (along <= 0.0) return p
        val k = along * strength / uLen
        fun ch(c: Int, u: Double) = (c - k * u).roundToInt().coerceIn(0, 255)
        return argb(alpha(p), ch(red(p), ur), ch(green(p), ug), ch(blue(p), ub))
    }

    private fun crop(px: IntArray, width: Int, height: Int, bg: Int): Result {
        var minX = width
        var minY = height
        var maxX = -1
        var maxY = -1
        for (y in 0 until height) for (x in 0 until width) {
            if (alpha(px[y * width + x]) > 24) {
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
            }
        }
        val margin = (max(maxX - minX, maxY - minY) * 0.03).roundToInt()
        val x0 = max(0, minX - margin)
        val y0 = max(0, minY - margin)
        val x1 = min(width - 1, maxX + margin)
        val y1 = min(height - 1, maxY + margin)
        val w = x1 - x0 + 1
        val h = y1 - y0 + 1
        val out = IntArray(w * h)
        for (y in 0 until h) System.arraycopy(px, (y0 + y) * width + x0, out, y * w, w)
        return Result(w, h, out, bg)
    }

    private const val OPAQUE = 0xFF000000.toInt()
    private const val ONE: Byte = 1

    internal fun alpha(c: Int) = (c ushr 24) and 0xFF
    internal fun red(c: Int) = (c shr 16) and 0xFF
    internal fun green(c: Int) = (c shr 8) and 0xFF
    internal fun blue(c: Int) = c and 0xFF
    internal fun argb(a: Int, r: Int, g: Int, b: Int) = (a shl 24) or (r shl 16) or (g shl 8) or b

    internal fun distance(a: Int, b: Int): Double {
        val dr = (red(a) - red(b)).toDouble()
        val dg = (green(a) - green(b)).toDouble()
        val db = (blue(a) - blue(b)).toDouble()
        return sqrt(dr * dr + dg * dg + db * db)
    }
}

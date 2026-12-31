package com.kudari.app.data.garage

/**
 * Where a car picture touches the ground, as fractions of its square: the middle of the car
 * ([centerX]), the line its tires stand on ([groundY]) and the car's [width].
 */
class MarkerFooting(val centerX: Float, val groundY: Float, val width: Float)

/** Prepares a cut-out car picture so it can stand on the map instead of floating over it. */
internal object MarkerBlend {
    /** Below this a pixel is a soft edge or the shadow painted into the preset cars, not the car. */
    private const val SOLID_ALPHA = 245

    /** Used instead for a see-through cut-out with nothing that solid in it. */
    private const val FAINT_ALPHA = 64

    /** The near tires reach lower than the far ones; the car's weight rests a little above them. */
    private const val TIRE_SPREAD = 0.16f

    /** How much darker the car gets at the ground, and how far up that reaches. */
    private const val GROUND_SHADE = 0.42f
    private const val SHADE_HEIGHT = 0.6f

    /** Finds the car in ARGB [pixels], or null when there is nothing solid in the picture. */
    fun footing(pixels: IntArray, w: Int, h: Int): MarkerFooting? {
        val (left, top, right, bottom) = solidBox(pixels, w, h) ?: return null
        return MarkerFooting(
            centerX = (left + right + 1) / 2f / w,
            groundY = (bottom + 1 - (bottom + 1 - top) * TIRE_SPREAD) / h,
            width = (right + 1 - left).toFloat() / w
        )
    }

    /** Darkens the lower part of the car toward the ground, where a road blocks the light. */
    fun shadeTowardGround(pixels: IntArray, w: Int, h: Int) {
        val (_, top, _, bottom) = solidBox(pixels, w, h) ?: return
        val reach = ((bottom + 1 - top) * SHADE_HEIGHT).coerceAtLeast(1f)
        for (y in top until h) {
            val t = (1f - (bottom - y) / reach).coerceIn(0f, 1f)
            if (t <= 0f) continue
            val keep = 1f - GROUND_SHADE * t * t
            for (i in y * w until (y + 1) * w) {
                val p = pixels[i]
                val r = ((p shr 16 and 0xFF) * keep).toInt()
                val g = ((p shr 8 and 0xFF) * keep).toInt()
                val b = ((p and 0xFF) * keep).toInt()
                pixels[i] = (p and 0xFF000000.toInt()) or (r shl 16) or (g shl 8) or b
            }
        }
    }

    /** Width and height of [castShadow]. Drawn many times larger, so its edges come out soft. */
    const val SHADOW_PX = 30

    /** Empty room around the car in [castShadow], as a fraction of the picture's side. */
    const val SHADOW_PAD = 0.125f

    /** The car's outline as a small black picture, [SHADOW_PX] square with [SHADOW_PAD] around it. */
    fun castShadow(pixels: IntArray, w: Int, h: Int): IntArray {
        val out = IntArray(SHADOW_PX * SHADOW_PX)
        val cell = (1f + SHADOW_PAD * 2) / SHADOW_PX
        fun span(i: Int, size: Int): IntRange {
            val from = ((i * cell - SHADOW_PAD) * size).toInt().coerceIn(0, size)
            val to = (((i + 1) * cell - SHADOW_PAD) * size).toInt().coerceIn(0, size)
            return from until to
        }
        for (oy in 0 until SHADOW_PX) for (ox in 0 until SHADOW_PX) {
            var sum = 0
            var count = 0
            for (y in span(oy, h)) for (x in span(ox, w)) {
                sum += pixels[y * w + x] ushr 24
                count++
            }
            if (count > 0) out[oy * SHADOW_PX + ox] = (sum / count) shl 24
        }
        return out
    }

    /** Left, top, right and bottom of the car, all inclusive. */
    private fun solidBox(pixels: IntArray, w: Int, h: Int): IntArray? =
        boxOf(pixels, w, h, SOLID_ALPHA) ?: boxOf(pixels, w, h, FAINT_ALPHA)

    private fun boxOf(pixels: IntArray, w: Int, h: Int, minAlpha: Int): IntArray? {
        var left = w
        var top = h
        var right = -1
        var bottom = -1
        for (y in 0 until h) for (x in 0 until w) {
            if (pixels[y * w + x] ushr 24 < minAlpha) continue
            if (x < left) left = x
            if (x > right) right = x
            if (y < top) top = y
            bottom = y
        }
        return if (right < 0) null else intArrayOf(left, top, right, bottom)
    }
}

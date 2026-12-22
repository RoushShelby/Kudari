package com.kudari.app.data.garage

import com.kudari.app.data.garage.ChibiCutout.alpha
import com.kudari.app.data.garage.ChibiCutout.argb
import com.kudari.app.data.garage.ChibiCutout.blue
import com.kudari.app.data.garage.ChibiCutout.green
import com.kudari.app.data.garage.ChibiCutout.red
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ChibiCutoutTest {

    private val yellow = argb(255, 255, 215, 0)
    private val blue = argb(255, 40, 90, 220)
    private val carBlack = argb(255, 18, 20, 26)

    /** A studio shot: flat backdrop, a dark "car" in the middle, a soft shadow under it. */
    private fun studio(bg: Int, car: Int = carBlack, w: Int = 200, h: Int = 120, noise: Int = 6): IntArray {
        val rnd = Random(7)
        val px = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            fun jitter(c: Int) = (c + rnd.nextInt(-noise, noise + 1)).coerceIn(0, 255)
            var c = argb(255, jitter(red(bg)), jitter(green(bg)), jitter(blue(bg)))
            // Soft shadow under the car: down to 70% brightness, fading in over a few pixels like a real one.
            if (y in 84..97 && x in 36..164) {
                val edge = minOf(y - 83, 98 - y, x - 35, 165 - x).coerceAtMost(4)
                val k = 1.0 - 0.3 * edge / 4
                c = argb(255, (red(c) * k).toInt(), (green(c) * k).toInt(), (blue(c) * k).toInt())
            }
            // The car body.
            if (y in 30..88 && x in 50..150) c = car
            px[y * w + x] = c
        }
        return px
    }

    @Test
    fun `backdrop color is read from the edges, whatever the color`() {
        val y = ChibiCutout.detectBackdrop(studio(yellow), 200, 120)
        assertNotNull(y)
        assertTrue(ChibiCutout.distance(y!!, yellow) < 8)
        val b = ChibiCutout.detectBackdrop(studio(blue), 200, 120)
        assertTrue(ChibiCutout.distance(b!!, blue) < 8)
    }

    @Test
    fun `busy photo edges are not a studio backdrop`() {
        val rnd = Random(3)
        val px = IntArray(200 * 120) { argb(255, rnd.nextInt(256), rnd.nextInt(256), rnd.nextInt(256)) }
        assertNull(ChibiCutout.detectBackdrop(px, 200, 120))
        val outcome = ChibiCutout.cut(px, 200, 120)
        assertEquals(ChibiCutout.Outcome.Failed(ChibiCutout.Failure.NO_FLAT_BACKDROP), outcome)
    }

    @Test
    fun `car stays solid, backdrop goes clear, crop hugs the car`() {
        for (bg in listOf(yellow, blue)) {
            val outcome = ChibiCutout.cut(studio(bg), 200, 120)
            val r = (outcome as ChibiCutout.Outcome.Cut).result
            // Cropped close to the car and its shadow (101 x 66 plus a small margin), not the whole frame.
            assertTrue("width ${r.width}", r.width in 120..135)
            assertTrue("height ${r.height}", r.height in 64..76)
            // Corners are clear.
            assertEquals(0, alpha(r.pixels[0]))
            assertEquals(0, alpha(r.pixels[r.pixels.size - 1]))
            // The middle of the car is untouched and opaque.
            val mid = r.pixels[(r.height / 3) * r.width + r.width / 2]
            assertEquals(255, alpha(mid))
            assertEquals(red(carBlack), red(mid))
        }
    }

    @Test
    fun `shadow becomes see-through black, not a colored smear`() {
        val r = (ChibiCutout.cut(studio(yellow), 200, 120) as ChibiCutout.Outcome.Cut).result
        // A shadow pixel beside the car (x 45 in the source) on the shadow band (y 92).
        var found = false
        for (p in r.pixels) {
            val a = alpha(p)
            if (a in 1..254 && red(p) == 0 && green(p) == 0 && blue(p) == 0) found = true
        }
        assertTrue("expected a partly see-through black shadow", found)
        assertTrue(r.pixels.none { alpha(it) in 1..254 && red(it) > 200 && green(it) > 160 && blue(it) < 60 })
    }

    @Test
    fun `backdrop-colored detail inside the car outline is kept`() {
        val w = 200
        val h = 120
        val px = studio(yellow)
        // A yellow fog light fully inside the car body.
        for (y in 60..66) for (x in 70..80) px[y * w + x] = yellow
        val r = (ChibiCutout.cut(px, w, h) as ChibiCutout.Outcome.Cut).result
        val opaqueYellow = r.pixels.count { alpha(it) == 255 && red(it) > 240 && green(it) in 200..230 && blue(it) < 20 }
        assertTrue("fog light kept: $opaqueYellow", opaqueYellow >= 40)
    }

    @Test
    fun `an image that is all backdrop has no car`() {
        val px = IntArray(100 * 100) { yellow }
        assertEquals(ChibiCutout.Outcome.Failed(ChibiCutout.Failure.NO_SUBJECT), ChibiCutout.cut(px, 100, 100))
    }

    @Test
    fun `edge pixels lose the backdrop tint`() {
        // A quarter car, three quarters yellow, as anti-aliasing blends them.
        val blend = argb(255, (18 + 3 * 255) / 4, (20 + 3 * 215) / 4, (26 + 0) / 4)
        val e = ChibiCutout.edgePixel(blend, yellow)
        assertTrue(alpha(e) in 1..254)
        // With the yellow taken back out, the color moves toward the car's.
        val opaqueE = e or (0xFF shl 24)
        assertTrue(ChibiCutout.distance(opaqueE, carBlack) < ChibiCutout.distance(blend, carBlack))
    }

    /**
     * An overhead spotlight: the backdrop is dim at the edges and brighter in a pool on the floor
     * around the car, with a contact shadow inside the pool. None of it may stay as a halo.
     */
    @Test
    fun `spotlight pool of light is removed without a halo`() {
        val w = 240
        val h = 160
        val carGray = argb(255, 128, 130, 134)
        val rnd = Random(11)
        val px = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val dx = (x - 120) / 110.0
            val dy = (y - 110) / 70.0
            // 0.7 at the edges up to 1.25 in the middle of the pool.
            val light = 0.7 + 0.55 * kotlin.math.exp(-(dx * dx + dy * dy) * 2.2)
            fun ch(c: Int) = (c * light + rnd.nextInt(-4, 5)).toInt().coerceIn(0, 255)
            val base = argb(255, 210, 60, 70)
            var c = argb(255, ch(red(base)), ch(green(base)), ch(blue(base)))
            if (y in 106..120 && x in 51..189) {
                val edge = minOf(y - 105, 121 - y, x - 50, 190 - x).coerceAtMost(5)
                val k = 1.0 - 0.4 * edge / 5
                c = argb(255, (red(c) * k).toInt(), (green(c) * k).toInt(), (blue(c) * k).toInt())
            }
            if (y in 50..110 && x in 65..175) c = carGray
            px[y * w + x] = c
        }
        val r = (ChibiCutout.cut(px, w, h) as ChibiCutout.Outcome.Cut).result
        // Cropped to the car and its shadow, not the pool of light.
        assertTrue("width ${r.width}", r.width in 130..150)
        assertTrue("height ${r.height}", r.height in 68..80)
        var colored = 0
        for (p in r.pixels) {
            if (alpha(p) == 0) continue
            // Anything left is either the gray car or see-through black shadow: no red-pink halo.
            if (red(p) - green(p) > 30) colored++
        }
        assertEquals(0, colored)
        val mid = r.pixels[(r.height / 3) * r.width + r.width / 2]
        assertEquals(255, alpha(mid))
        assertEquals(red(carGray), red(mid))
    }
}

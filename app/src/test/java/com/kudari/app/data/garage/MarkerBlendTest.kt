package com.kudari.app.data.garage

import com.kudari.app.ui.components.groundSquash
import com.kudari.app.ui.components.groundedCarWidthDp
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkerBlendTest {
    private val size = 100

    /** A white car from (20, 30) to (79, 69), with a painted shadow under it down to row 79. */
    private fun car() = IntArray(size * size) { i ->
        val x = i % size
        when (i / size) {
            in 30..69 -> if (x in 20..79) -1 else 0
            in 70..79 -> if (x in 20..79) 0xE0000000.toInt() else 0
            else -> 0
        }
    }

    @Test
    fun `the car stands on its tires, not on its painted shadow`() {
        val foot = MarkerBlend.footing(car(), size, size)!!
        assertEquals(0.5f, foot.centerX, 0.001f)
        assertEquals(0.6f, foot.width, 0.001f)
        assertTrue("ground at ${foot.groundY}", foot.groundY in 0.6f..0.7f)
    }

    @Test
    fun `an empty picture has no footing`() {
        assertNull(MarkerBlend.footing(IntArray(size * size), size, size))
    }

    @Test
    fun `a see-through cut-out still has one`() {
        val faint = IntArray(size * size) { if (it / size in 40..59) 0x80FFFFFF.toInt() else 0 }
        assertEquals(1f, MarkerBlend.footing(faint, size, size)!!.width, 0.001f)
    }

    @Test
    fun `only the lower part gets darker, and its outline stays`() {
        val before = car()
        val after = car().also { MarkerBlend.shadeTowardGround(it, size, size) }
        assertEquals(-1, after[32 * size + 50])
        val bottom = after[69 * size + 50]
        assertTrue(bottom and 0xFF in 120..180)
        assertArrayEquals(IntArray(size * size) { before[it] ushr 24 }, IntArray(size * size) { after[it] ushr 24 })
    }

    @Test
    fun `the cast shadow is black, solid inside and clear at the rim`() {
        val n = MarkerBlend.SHADOW_PX
        val shadow = MarkerBlend.castShadow(car(), size, size)
        assertTrue(shadow.all { it and 0xFFFFFF == 0 })
        assertEquals(255, shadow[n / 2 * n + n / 2] ushr 24)
        for (i in 0 until n) assertEquals(0, shadow[i] or shadow[i * n] or shadow[(n - 1) * n + i] or shadow[i * n + n - 1])
    }

    @Test
    fun `the car shrinks as the map zooms out, within limits`() {
        assertEquals(groundedCarWidthDp(16.5), groundedCarWidthDp(20.0), 0f)
        assertEquals(groundedCarWidthDp(13.0), groundedCarWidthDp(4.0), 0f)
        assertTrue(groundedCarWidthDp(13.0) < groundedCarWidthDp(15.0))
        assertTrue(groundedCarWidthDp(15.0) < groundedCarWidthDp(16.5))
    }

    @Test
    fun `ground light lies flat on a tilted map`() {
        assertEquals(1f, groundSquash(0f), 0.001f)
        assertEquals(0.53f, groundSquash(58f), 0.01f)
    }
}

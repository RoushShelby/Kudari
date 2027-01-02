package com.kudari.app.data.garage

import com.kudari.app.ui.components.arrowSquash
import com.kudari.app.ui.components.mapCarScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MapCarTest {
    private fun picture(vararg parts: Pair<Int, Int>) = parts.flatMap { (color, count) -> List(count) { color } }.toIntArray()

    @Test
    fun `the toy car turns with the road`() {
        assertEquals(ToyFrame(0, false, 0f), ToySheet.turned(0.0))
        assertEquals(18, ToySheet.turned(90.0).index)
        assertEquals(36, ToySheet.turned(180.0).index)
        assertEquals(ToyFrame(18, true, 0f), ToySheet.turned(270.0))
        assertEquals("headings past a full turn", ToySheet.turned(30.0), ToySheet.turned(390.0))
        assertEquals(ToySheet.turned(330.0), ToySheet.turned(-30.0))
    }

    @Test
    fun `between two pictures it turns a little on screen`() {
        assertEquals(1f, ToySheet.turned(2.0).turnDeg, 0.001f)
        assertEquals(-1f, ToySheet.turned(-2.0).turnDeg, 0.001f)
        for (deg in 0..3600) {
            val frame = ToySheet.turned(deg / 10.0)
            assertTrue(frame.index in 0 until ToySheet.FLAT_INDEX)
            assertTrue(kotlin.math.abs(frame.turnDeg) <= ToySheet.STEP_DEG / 4f)
        }
    }

    @Test
    fun `every picture fits in the sheet`() {
        assertTrue(ToySheet.FLAT_INDEX < ToySheet.COLUMNS * ToySheet.ROWS)
        assertEquals(0f, ToySheet.tiltShare(0f), 0f)
        assertEquals(1f, ToySheet.tiltShare(ToySheet.TILT_DEG), 0f)
    }

    @Test
    fun `a colored car keeps its color`() {
        // Light and shaded green paint, with black tires and gray glass.
        val green = CarPaint.of(picture(0xFF20A040.toInt() to 40, 0xFF105020.toInt() to 20, 0xFF101010.toInt() to 30, 0xFF606468.toInt() to 20))
        assertTrue(Integer.toHexString(green), (green shr 8 and 0xFF) > 2 * (green shr 16 and 0xFF))
        assertTrue("not darkened by the shade", (green shr 8 and 0xFF) > 130)
    }

    @Test
    fun `red works on both sides of the color wheel's edge`() {
        val red = CarPaint.of(picture(0xFFD02030.toInt() to 10, 0xFFD03020.toInt() to 10, 0xFF101010.toInt() to 40))
        assertTrue(Integer.toHexString(red), (red shr 16 and 0xFF) > 180 && (red and 0xFF) < 80)
    }

    @Test
    fun `a car without a strong color is black, silver or white`() {
        fun light(color: Int) = color and 0xFF
        val black = CarPaint.of(picture(0xFF151517.toInt() to 80, 0xFFB08040.toInt() to 5, 0xFFE0E0E0.toInt() to 10))
        val silver = CarPaint.of(picture(0xFF909498.toInt() to 60, 0xFF101010.toInt() to 40))
        val white = CarPaint.of(picture(0xFFF4F4F4.toInt() to 60, 0xFF101010.toInt() to 40))
        assertTrue(light(black) < 60)
        assertTrue(light(silver) in 120..200)
        assertTrue(light(white) > 220)
        assertEquals("see-through pixels don't count", silver, CarPaint.of(picture(0x40FF0000 to 500, 0xFF909498.toInt() to 10)))
        assertEquals("nothing to go by", silver, CarPaint.of(IntArray(0)))
    }

    @Test
    fun `painting adds the color and keeps the outline`() {
        val base = intArrayOf(0xFF101010.toInt(), 0x80202020.toInt(), 0x40000000, 0, 0xFFF0F0F0.toInt())
        CarPaint.apply(base, intArrayOf(-1, 0xFF808080.toInt(), 0xFF000000.toInt(), -1, -1), 0xFFC00000.toInt())
        assertEquals(0xFFD01010.toInt(), base[0])
        assertEquals(0x80802020.toInt(), base[1])
        assertEquals("shadow", 0x40000000, base[2])
        assertEquals("nothing there", 0, base[3])
        assertEquals("never past full", 0xFFFFF0F0.toInt(), base[4])
    }

    @Test
    fun `a part covers only what it changes`() {
        val base = intArrayOf(-1, -1, 0)
        CarPaint.lay(base, intArrayOf(0, 0xFF101010.toInt(), 0x80202020.toInt()))
        assertEquals(listOf(-1, 0xFF101010.toInt(), 0x80202020.toInt()), base.toList())
    }

    @Test
    fun `a dark car gets a light edge around it`() {
        assertTrue(ToyPaint.entries.filter { CarPaint.needsEdge(it.argb) } == listOf(ToyPaint.BLACK))
        val black = 0xFF101010.toInt()
        val shadow = 0x60000000
        // A 3 by 3 car in a 9 by 9 picture, with shadow on its right.
        val pixels = IntArray(81) { if (it % 9 in 3..5 && it / 9 in 3..5) black else if (it % 9 > 5) shadow else 0 }
        val before = pixels.copyOf()
        CarPaint.addEdge(pixels, 9, reach = 1)
        for (i in pixels.indices) if (before[i] == black) assertEquals("the car stays", black, pixels[i])
        val left = pixels[4 * 9 + 2]
        assertEquals(0xCDD3DE, left and 0xFFFFFF)
        assertEquals(107, left ushr 24)
        assertTrue("over the shadow", (pixels[4 * 9 + 6] and 0xFF) in 100..200 && pixels[4 * 9 + 6] ushr 24 > 107)
        assertEquals("further out", 0, pixels[4 * 9])
        assertEquals(shadow, pixels[4 * 9 + 8])
    }

    @Test
    fun `the arrow stays longer than the road on a tilted map`() {
        assertEquals(1f, arrowSquash(0f), 0.001f)
        assertTrue(arrowSquash(58f) in 0.7f..0.8f)
    }

    @Test
    fun `the car shrinks as the map zooms out, within limits`() {
        assertEquals(1f, mapCarScale(20.0), 0f)
        assertEquals(mapCarScale(13.0), mapCarScale(4.0), 0f)
        assertTrue(mapCarScale(13.0) < mapCarScale(15.0) && mapCarScale(15.0) < 1f)
    }
}

package com.kudari.app.data.garage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CardShineTest {
    @Test fun theSheenFadesOutWithoutAnEdge() {
        assertEquals(1f, CardShine.light(0.5f), 0.001f)
        for (outside in listOf(-3f, 0f, 1f, 4f)) assertEquals(0f, CardShine.light(outside), 0f)
        val steps = (0..100).map { CardShine.light(it / 100f) }.zipWithNext { a, b -> kotlin.math.abs(a - b) }
        assertTrue("${steps.max()}", steps.max() < 0.04f)
    }

    @Test fun fleckLightStaysInRangeAndChangesWithTheTilt() {
        for (fleck in CardShine.flecks) {
            assertTrue(fleck.x in 0f..1f && fleck.y in 0f..1f && fleck.size in 0f..1f)
            for (tilt in listOf(-1f, 0f, 1f)) assertTrue(fleck.sparkle(tilt, -tilt) in 0f..1f)
        }
        val level = CardShine.flecks.filter { it.sparkle(0f, 0f) > 0.5f }
        assertNotEquals(level, CardShine.flecks.filter { it.sparkle(0.2f, 0f) > 0.5f })
    }

    @Test fun aPlainCardHasNoSheen() = assertEquals(0f, CardShine.sheen(CardFinish.PLAIN), 0f)
}

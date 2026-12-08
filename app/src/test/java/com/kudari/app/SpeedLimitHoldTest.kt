package com.kudari.app

import com.kudari.app.data.SpeedLimitHold
import com.kudari.app.data.SpeedLimitResult
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedLimitHoldTest {
    private val now = 1_000_000L

    private fun keep(
        result: SpeedLimitResult,
        showingPosted: Boolean = true,
        activeName: String? = "Main Street",
        activeClass: String? = "primary",
        lastPostedAt: Long = now - 5_000L
    ) = SpeedLimitHold.keepPostedLimit(showingPosted, result, activeName, activeClass, lastPostedAt, now)

    @Test
    fun `a lookup that matches no road keeps the posted limit`() {
        assertTrue(keep(SpeedLimitResult(45, null, false)))
    }

    @Test
    fun `lookup misses stop holding after a short while`() {
        assertFalse(keep(SpeedLimitResult(45, null, false), lastPostedAt = now - SpeedLimitHold.MISS_HOLD_MS - 1))
    }

    @Test
    fun `untagged piece of the same road keeps the posted limit`() {
        assertTrue(keep(SpeedLimitResult(40, "Main St", false, wayId = 7L, highwayClass = "primary")))
    }

    @Test
    fun `unnamed piece of the same kind of road keeps the posted limit`() {
        assertTrue(keep(SpeedLimitResult(40, null, false, wayId = 7L, highwayClass = "primary")))
    }

    @Test
    fun `a side street whose name contains the main road's name is a different road`() {
        assertFalse(keep(SpeedLimitResult(25, "Main Street Court", false, wayId = 9L, highwayClass = "residential")))
    }

    @Test
    fun `turning onto a different road takes its estimate`() {
        assertFalse(keep(SpeedLimitResult(30, "Oak Avenue", false, wayId = 8L, highwayClass = "residential")))
        assertFalse(keep(SpeedLimitResult(30, null, false, wayId = 8L, highwayClass = "residential")))
    }

    @Test
    fun `a posted result or an estimate on screen is never held`() {
        assertFalse(keep(SpeedLimitResult(50, "Main St", true, wayId = 7L, highwayClass = "primary")))
        assertFalse(keep(SpeedLimitResult(40, null, false), showingPosted = false))
    }
}

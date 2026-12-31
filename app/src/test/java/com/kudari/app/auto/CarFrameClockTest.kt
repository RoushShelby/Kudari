package com.kudari.app.auto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class CarFrameClockTest {

    private class FakeSource : CarFrameClock.Source {
        var now = 0L
        var vsync: ((Long) -> Unit)? = null
        var vsyncRequests = 0
        var timer: (() -> Unit)? = null
        var timerDelayMs = 0L

        override fun nowNanos() = now
        override fun requestVsync(callback: (Long) -> Unit) {
            vsync = callback
            vsyncRequests++
        }
        override fun cancelVsync() { vsync = null }
        override fun requestTimer(delayMs: Long, callback: () -> Unit) {
            timer = callback
            timerDelayMs = delayMs
        }
        override fun cancelTimer() { timer = null }

        fun fireTimer() {
            now += timerDelayMs * 1_000_000L
            timer.also { timer = null }?.invoke()
        }
        fun fireVsync() { vsync.also { vsync = null }?.invoke(now) }
    }

    private val source = FakeSource()
    private val frames = mutableListOf<Long>()
    private val clock = CarFrameClock(source) { frames += it }

    @Test
    fun keepsDrawingWhenThePhoneSendsNoFrameSignal() {
        clock.start()
        repeat(4) { source.fireTimer() }

        assertEquals(listOf(100L, 133L, 166L, 199L), frames.map { it / 1_000_000L })
        assertEquals("the unanswered request stays open", 1, source.vsyncRequests)
    }

    @Test
    fun goesBackToTheFrameSignalWhenItReturns() {
        clock.start()
        source.fireTimer()
        assertEquals(CarFrameClock.TIMER_FRAME_MS, source.timerDelayMs)

        source.fireVsync()

        assertEquals(2, frames.size)
        assertEquals(CarFrameClock.VSYNC_QUIET_AFTER_MS, source.timerDelayMs)
        assertEquals(2, source.vsyncRequests)
    }

    @Test
    fun stopsBothSignalsAndCanStartAgain() {
        clock.start()
        clock.stop()
        assertNull(source.vsync)
        assertNull(source.timer)
        assertFalse(clock.running)

        clock.start()
        source.fireVsync()
        assertEquals(1, frames.size)
    }

    @Test
    fun aFrameThatStopsTheClockSchedulesNothing() {
        lateinit var stopping: CarFrameClock
        stopping = CarFrameClock(source) { stopping.stop() }
        stopping.start()
        source.fireVsync()
        assertNull(source.vsync)
        assertNull(source.timer)
    }
}

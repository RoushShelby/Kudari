package com.kudari.app.auto

import android.os.Handler
import android.os.Looper
import android.view.Choreographer

/**
 * Drives the car map's redraws from the phone screen's frame signal ([Choreographer]), and from a plain
 * timer whenever that signal goes quiet. Some phones (seen on Samsung) stop sending it to an app that
 * isn't open on the phone, which left the car screen without a map until Kudari was opened again.
 */
internal class CarFrameClock(
    private val source: Source = AndroidSource(),
    private val onFrame: (frameTimeNanos: Long) -> Unit
) {
    /** The two signals, apart from their Android classes so tests can hold either one back. */
    interface Source {
        fun nowNanos(): Long
        fun requestVsync(callback: (Long) -> Unit)
        fun cancelVsync()
        fun requestTimer(delayMs: Long, callback: () -> Unit)
        fun cancelTimer()
    }

    var running = false
        private set
    private var vsyncPending = false
    private var vsyncQuiet = false

    fun start() {
        if (running) return
        running = true
        scheduleNext()
    }

    fun stop() {
        if (!running) return
        running = false
        vsyncPending = false
        source.cancelVsync()
        source.cancelTimer()
    }

    private fun scheduleNext() {
        // A request the phone hasn't answered stays open, so the screen's signal takes over again
        // as soon as it comes back.
        if (!vsyncPending) {
            vsyncPending = true
            source.requestVsync(::onVsync)
        }
        source.cancelTimer()
        source.requestTimer(if (vsyncQuiet) TIMER_FRAME_MS else VSYNC_QUIET_AFTER_MS, ::onTimer)
    }

    private fun onVsync(frameTimeNanos: Long) {
        if (!running) return
        vsyncPending = false
        vsyncQuiet = false
        tick(frameTimeNanos)
    }

    private fun onTimer() {
        if (!running) return
        vsyncQuiet = true
        tick(source.nowNanos())
    }

    private fun tick(frameTimeNanos: Long) {
        onFrame(frameTimeNanos)
        if (running) scheduleNext()
    }

    private class AndroidSource : Source {
        private val choreographer = Choreographer.getInstance()
        private val handler = Handler(Looper.getMainLooper())
        private var vsync: Choreographer.FrameCallback? = null
        private var timer: Runnable? = null

        override fun nowNanos(): Long = System.nanoTime()

        override fun requestVsync(callback: (Long) -> Unit) {
            vsync = Choreographer.FrameCallback { callback(it) }.also(choreographer::postFrameCallback)
        }

        override fun cancelVsync() {
            vsync?.let(choreographer::removeFrameCallback)
            vsync = null
        }

        override fun requestTimer(delayMs: Long, callback: () -> Unit) {
            timer = Runnable { callback() }.also { handler.postDelayed(it, delayMs) }
        }

        override fun cancelTimer() {
            timer?.let(handler::removeCallbacks)
            timer = null
        }
    }

    companion object {
        /** No screen signal for this long means the phone stopped sending it. */
        const val VSYNC_QUIET_AFTER_MS = 100L
        const val TIMER_FRAME_MS = 33L
    }
}

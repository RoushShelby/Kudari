package com.kudari.app.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceQueueTest {
    private val queue = VoiceQueue()
    private fun turn(text: String, at: Long) = VoicePhrase(text, rally = false, alert = false, askedAtMs = at)
    private fun alert(text: String, at: Long) = VoicePhrase(text, rally = false, alert = true, askedAtMs = at)

    @Test fun aWarningWaitsForTheTurn() {
        assertEquals("Turn left", queue.offer(turn("Turn left", 0), 0)?.text)
        assertNull(queue.offer(alert("Crash", 500), 500))
        assertTrue(queue.hasWaiting)
        assertEquals("Crash", queue.finished(2_000)?.text)
        assertNull(queue.finished(5_000))
    }

    @Test fun aTurnInterruptsAWarningWhichIsReadAgainAfterwards() {
        assertEquals("Crash", queue.offer(alert("Crash", 0), 0)?.text)
        assertEquals("Turn left", queue.offer(turn("Turn left", 1_000), 1_000)?.text)
        assertEquals("Crash", queue.finished(3_000)?.text)
    }

    @Test fun aNewerTurnReplacesTheOneBeingRead() {
        queue.offer(turn("In 600 feet, turn left", 0), 0)
        assertEquals("Turn left", queue.offer(turn("Turn left", 1_000), 1_000)?.text)
        assertFalse(queue.hasWaiting)
        assertNull(queue.finished(2_000))
    }

    @Test fun theNewestWarningIsTheOneKept() {
        queue.offer(alert("Old", 0), 0)
        assertNull(queue.offer(alert("New", 500), 500))
        queue.offer(turn("Turn left", 1_000), 1_000)
        assertEquals("New", queue.finished(3_000)?.text)
        assertNull(queue.finished(5_000))
    }

    @Test fun anOldWarningIsDropped() {
        queue.offer(alert("Crash", 0), 0)
        for (s in 1..4) queue.offer(turn("Turn $s", s * 9_000L), s * 9_000L)
        assertNull(queue.finished(40_000))
    }

    @Test fun aPhraseThatNeverEndsDoesNotBlockWarnings() {
        queue.offer(turn("Turn left", 0), 0)
        assertNull(queue.offer(alert("Crash", 1_000), 1_000))
        assertNull(queue.unstick(5_000))
        assertEquals("Crash", queue.unstick(16_000)?.text)
        assertEquals("Next", queue.offer(alert("Next", 40_000), 40_000)?.text)
    }

    @Test fun clearingForgetsEverything() {
        queue.offer(turn("Turn left", 0), 0)
        queue.offer(alert("Crash", 100), 100)
        queue.clear()
        assertNull(queue.finished(200))
    }
}

package com.kudari.app.audio

import android.content.Context
import android.os.Looper
import android.speech.tts.TextToSpeech
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowTextToSpeech
import java.time.Duration

/** The real speaker on a made-up speech engine, where every phrase takes a second to play. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VoiceDirectionsSpeakerTest {
    private val speaker = VoiceDirectionsSpeaker(ApplicationProvider.getApplicationContext<Context>())
    private val engine by lazy { shadowOf(ShadowTextToSpeech.getLastTextToSpeechInstance()) }

    @After fun close() = speaker.shutdown()

    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    /** The first phrase starts the engine. */
    private fun engineStarts() {
        engine.simulateSynthesizeToFileResult(TextToSpeech.SUCCESS)
        engine.onInitListener.onInit(TextToSpeech.SUCCESS)
        pass(300)
    }

    @Test fun aWarningCutOffByATurnIsReadAfterIt() {
        speaker.speakAlert("Crash ahead", rally = false)
        engineStarts()
        assertEquals("Crash ahead", engine.lastSynthesizeToFileText)
        speaker.speak("Turn left", rally = false)
        pass(300)
        assertEquals("Turn left", engine.lastSynthesizeToFileText)
        pass(2_000)
        assertEquals("Crash ahead", engine.lastSynthesizeToFileText)
    }

    @Test fun aWarningDoesNotCutOffATurn() {
        speaker.speak("Turn left", rally = false)
        engineStarts()
        speaker.speakAlert("Crash ahead", rally = false)
        pass(300)
        assertEquals("Turn left", engine.lastSynthesizeToFileText)
        pass(2_000)
        assertEquals("Crash ahead", engine.lastSynthesizeToFileText)
    }
}

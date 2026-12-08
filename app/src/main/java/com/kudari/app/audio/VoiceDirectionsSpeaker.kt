package com.kudari.app.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/** Something that can read a direction out loud. The view model only sees this. */
interface VoiceAnnouncer {
    fun speak(text: String, rally: Boolean)
    fun stop()
    fun shutdown()
}

/** The driver's voice settings: a voice by engine name (null for the default), speed and pitch. */
data class VoiceTuning(val voiceName: String? = null, val rate: Float = 1.0f, val pitch: Float = 1.0f)

/**
 * Reads directions with Android text-to-speech on the navigation audio stream. While it talks it
 * asks for transient, may-duck audio focus, so music and podcasts dip under the voice and come
 * back up afterwards. The engine starts lazily on the first call so drives without a route cost
 * nothing.
 */
class VoiceDirectionsSpeaker(
    context: Context,
    private val tuning: () -> VoiceTuning = { VoiceTuning() }
) : VoiceAnnouncer {
    private val _voices = MutableStateFlow<List<VoiceChoice>>(emptyList())
    /** Voices for the phone's language, filled in once the engine has started (see [warmUp]). */
    val voices: StateFlow<List<VoiceChoice>> = _voices.asStateFlow()

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focusRequest: AudioFocusRequest? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener { }
            .build()
    } else {
        null
    }
    private val focusListener = AudioManager.OnAudioFocusChangeListener { }

    private var tts: TextToSpeech? = null
    @Volatile private var ready = false
    private var pending: Pair<String, Boolean>? = null
    private val pendingUtterances = AtomicInteger(0)
    private var utteranceId = 0

    private fun engine(): TextToSpeech? {
        tts?.let { return it }
        return try {
            TextToSpeech(appContext) { status -> onEngineReady(status) }.also { tts = it }
        } catch (e: Exception) {
            Log.w(TAG, "Text-to-speech unavailable", e)
            null
        }
    }

    /** Starts the engine early so the voice list is ready, e.g. when Settings opens. */
    fun warmUp() {
        engine()
    }

    private fun refreshVoices(engine: TextToSpeech) {
        val raw = try {
            engine.voices.orEmpty().map { v ->
                TtsVoiceInfo(
                    name = v.name,
                    locale = v.locale,
                    quality = v.quality,
                    needsNetwork = v.isNetworkConnectionRequired,
                    notInstalled = v.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) == true
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't list voices", e)
            emptyList()
        }
        _voices.value = VoiceCatalog.choicesFor(raw, Locale.getDefault())
    }

    private fun applyTuning(engine: TextToSpeech, rally: Boolean) {
        val t = tuning()
        if (t.voiceName != appliedVoiceName) {
            val wanted = t.voiceName?.let { name -> engine.voices?.firstOrNull { it.name == name } }
            val voice = wanted ?: engine.defaultVoice
            if (voice != null) engine.setVoice(voice)
            appliedVoiceName = t.voiceName
        }
        // Rally calls come a little quicker on top of the driver's own speed, like a co-driver.
        engine.setSpeechRate(t.rate * if (rally) 1.15f else 1.0f)
        engine.setPitch(t.pitch)
    }

    private var appliedVoiceName: String? = null

    private fun onEngineReady(status: Int) {
        val engine = tts
        if (status != TextToSpeech.SUCCESS || engine == null) {
            Log.w(TAG, "Text-to-speech failed to start: $status")
            return
        }
        engine.setAudioAttributes(attributes)
        val result = engine.setLanguage(Locale.getDefault())
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            engine.setLanguage(Locale.US)
        }
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) = finishedOne()
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) = finishedOne()
            override fun onStop(utteranceId: String?, interrupted: Boolean) = finishedOne()
        })
        refreshVoices(engine)
        ready = true
        pending?.let { (text, rally) ->
            pending = null
            speak(text, rally)
        }
    }

    override fun speak(text: String, rally: Boolean) {
        val engine = engine() ?: return
        if (!ready) {
            pending = text to rally
            return
        }
        applyTuning(engine, rally)
        requestFocus()
        pendingUtterances.incrementAndGet()
        val id = "kudari-dir-${++utteranceId}"
        // The newest direction replaces any half-read one: it is always the one that matters.
        if (engine.speak(text, TextToSpeech.QUEUE_FLUSH, null as Bundle?, id) != TextToSpeech.SUCCESS) {
            finishedOne()
        }
    }

    private fun finishedOne() {
        if (pendingUtterances.decrementAndGet() <= 0) {
            pendingUtterances.set(0)
            abandonFocus()
        }
    }

    private fun requestFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && focusRequest != null) {
            am.requestAudioFocus(focusRequest)
        } else {
            @Suppress("DEPRECATION")
            am.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        }
    }

    private fun abandonFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && focusRequest != null) {
            am.abandonAudioFocusRequest(focusRequest)
        } else {
            @Suppress("DEPRECATION")
            am.abandonAudioFocus(focusListener)
        }
    }

    override fun stop() {
        pending = null
        tts?.stop()
        pendingUtterances.set(0)
        abandonFocus()
    }

    override fun shutdown() {
        stop()
        tts?.shutdown()
        tts = null
        ready = false
        appliedVoiceName = null
    }

    private companion object {
        const val TAG = "VoiceDirections"
    }
}

package com.kudari.app.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.io.File

/** Something that can read a direction out loud. The view model only sees this. */
interface VoiceAnnouncer {
    fun speak(text: String, rally: Boolean)
    /** A warning, such as a crash ahead: it waits for a direction being read instead of cutting it off. */
    fun speakAlert(text: String, rally: Boolean) = speak(text, rally)
    fun stop()
    fun shutdown()
}

/** The driver's voice settings: a voice by engine name (null for the default), speed and pitch. */
data class VoiceTuning(
    val voiceName: String? = null,
    val rate: Float = 1.0f,
    val pitch: Float = 1.0f,
    /** Pause other audio while talking (transient focus) instead of only ducking it. */
    val pauseOtherAudio: Boolean = false
)

/**
 * Reads directions with Android text-to-speech on the navigation audio stream, played by Kudari
 * itself so Android Auto routes it to the car. While it talks it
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
    // Two focus requests: may-duck (music dips under the voice) and transient (music pauses for
    // the length of the call). Which one is used follows the driver's setting.
    private val duckRequest: AudioFocusRequest? = focusRequestFor(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
    private val pauseRequest: AudioFocusRequest? = focusRequestFor(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
    private var heldRequest: AudioFocusRequest? = null

    private fun focusRequestFor(gain: Int): AudioFocusRequest? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            AudioFocusRequest.Builder(gain)
                .setAudioAttributes(attributes)
                // Directions always win: never wait for focus or let another app hold it back.
                .setAcceptsDelayedFocusGain(false)
                .setWillPauseWhenDucked(false)
                .setOnAudioFocusChangeListener { }
                .build()
        } else {
            null
        }
    private var enhancer: android.media.audiofx.LoudnessEnhancer? = null
    private val focusListener = AudioManager.OnAudioFocusChangeListener { }

    private var tts: TextToSpeech? = null
    @Volatile private var ready = false
    private var pending: Pair<String, Boolean>? = null
    private var utteranceId = 0
    private val mainHandler = Handler(Looper.getMainLooper())
    // The direction being read now; an older one finishing late is thrown away.
    private var latestId: String? = null
    private var latestText: String? = null
    private var latestRally = false
    private var player: MediaPlayer? = null
    private val clipDir: File by lazy { File(appContext.cacheDir, "voice-directions").apply { mkdirs() } }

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
            // Let go of it, so the next direction tries again instead of staying silent. Posted,
            // because a phone without any speech engine reports this before the engine is kept.
            mainHandler.post { if (!ready) dropEngine() }
            return
        }
        engine.setAudioAttributes(attributes)
        val result = engine.setLanguage(Locale.getDefault())
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            engine.setLanguage(Locale.US)
        }
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) {
                val id = utteranceId ?: return
                mainHandler.post { if (id.startsWith(DIRECT_PREFIX)) directFinished(id) else playClip(id) }
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                val id = utteranceId ?: return
                mainHandler.post { if (id.startsWith(DIRECT_PREFIX)) directFinished(id) else clipFailed(id) }
            }
            override fun onStop(utteranceId: String?, interrupted: Boolean) = Unit
        })
        refreshVoices(engine)
        ready = true
        pending?.let { (text, rally) ->
            pending = null
            read(text, rally)
        }
    }

    /**
     * The voice is rendered to a short clip, then played by Kudari itself with navigation-guidance
     * audio attributes while Kudari holds audio focus. Playing it from the app (instead of letting
     * the speech engine play it from its own process) is what lets Android Auto and car head units
     * route it to the car speakers. If a clip can't be made, the engine speaks directly instead.
     */
    /** Set while another navigation app has the car's guidance; directions stay quiet. */
    var suppressed: Boolean = false
        set(value) {
            field = value
            if (value) stop()
        }

    private val queue = VoiceQueue()
    private val unstickRunnable = Runnable { queue.unstick(SystemClock.elapsedRealtime())?.let { read(it.text, it.rally) } }

    override fun speak(text: String, rally: Boolean) = offer(text, rally, alert = false)

    override fun speakAlert(text: String, rally: Boolean) = offer(text, rally, alert = true)

    private fun offer(text: String, rally: Boolean, alert: Boolean) {
        if (suppressed) return
        val now = SystemClock.elapsedRealtime()
        queue.offer(VoicePhrase(text, rally, alert, now), now)?.let { read(it.text, it.rally) }
        // In case the phone never reports the end of the phrase being waited for.
        mainHandler.removeCallbacks(unstickRunnable)
        if (queue.hasWaiting) mainHandler.postDelayed(unstickRunnable, VoiceQueue.LONGEST_PHRASE_MS)
    }

    private fun phraseFinished() {
        mainHandler.removeCallbacks(unstickRunnable)
        queue.finished(SystemClock.elapsedRealtime())?.let { read(it.text, it.rally) }
    }

    private fun read(text: String, rally: Boolean) {
        val engine = engine() ?: return
        if (!ready) {
            pending = text to rally
            return
        }
        applyTuning(engine, rally)
        // The newest direction replaces any half-read one: it is always the one that matters.
        engine.stop()
        stopPlayer()
        clearOldClips()
        val id = "kudari-dir-${++utteranceId}"
        latestId = id
        latestText = text
        latestRally = rally
        val made = try {
            engine.synthesizeToFile(text, Bundle(), clipFile(id), id) == TextToSpeech.SUCCESS
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't render voice clip", e)
            false
        }
        if (!made) speakDirect(engine, text, id)
    }

    private fun clipFile(id: String) = File(clipDir, "$id.wav")

    private fun playClip(id: String) {
        val file = clipFile(id)
        if (id != latestId || !file.exists()) {
            file.delete()
            return
        }
        stopPlayer()
        cancelFocusRelease()
        // Checked before asking for focus: once Kudari holds it, other apps' music is ducked, not off.
        val otherAudioPlaying = audioManager?.isMusicActive == true
        val focus = requestFocus()
        if (focus != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            // Still play it: a missed corner call is worse than talking over the radio.
            Log.w(TAG, "Audio focus not granted ($focus), playing anyway")
        }
        val mp = MediaPlayer()
        player = mp
        try {
            mp.setAudioAttributes(attributes)
            mp.setDataSource(file.absolutePath)
            mp.setOnCompletionListener { finishClip(it, file) }
            mp.setOnErrorListener { p, what, extra ->
                Log.w(TAG, "Voice clip playback error $what/$extra")
                finishClip(p, file)
                true
            }
            mp.prepare()
            boostVoice(mp)
            // With music playing through Android Auto the car has to switch its speakers over to
            // the navigation channel before it plays anything from it, and audio sent before that
            // is dropped. A short direction ("Turn left") fits entirely inside that gap: the music
            // dips but no words come out. So wait for the car to switch before starting the clip.
            val leadInMs = if (otherAudioPlaying) LEAD_IN_WITH_MUSIC_MS else LEAD_IN_MS
            mainHandler.postDelayed({
                if (player === mp) {
                    runCatching { mp.start() }.onFailure { e ->
                        Log.w(TAG, "Couldn't start voice clip", e)
                        finishClip(mp, file)
                    }
                }
            }, leadInMs)
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't play voice clip, speaking directly", e)
            finishClip(mp, file, phraseOver = false)
            val text = latestText
            val engine = tts
            if (text != null && engine != null) speakDirect(engine, text, id)
        }
    }

    private fun clipFailed(id: String) {
        clipFile(id).delete()
        if (id != latestId) return
        val text = latestText ?: return
        val engine = tts ?: return
        speakDirect(engine, text, id)
    }

    private fun finishClip(mp: MediaPlayer, file: File, phraseOver: Boolean = true) {
        val wasPlaying = player === mp
        if (wasPlaying) releaseEnhancer()
        runCatching { mp.release() }
        if (wasPlaying) {
            player = null
            releaseFocusSoon()
        }
        file.delete()
        if (wasPlaying && phraseOver) phraseFinished()
    }

    // Focus is let go a moment after the clip ends: the car plays the navigation channel a little
    // behind the phone, and bringing the music straight back up can swallow the last word.
    private val releaseFocusRunnable = Runnable { if (player == null) abandonFocus() }

    private fun releaseFocusSoon() {
        mainHandler.removeCallbacks(releaseFocusRunnable)
        mainHandler.postDelayed(releaseFocusRunnable, FOCUS_TAIL_MS)
    }

    private fun cancelFocusRelease() {
        mainHandler.removeCallbacks(releaseFocusRunnable)
    }

    private fun stopPlayer() {
        val mp = player ?: return
        player = null
        releaseEnhancer()
        runCatching { mp.stop() }
        runCatching { mp.release() }
    }

    private fun clearOldClips() {
        runCatching { clipDir.listFiles()?.forEach { it.delete() } }
    }

    /** Fallback: the speech engine plays the words itself. */
    private fun speakDirect(engine: TextToSpeech, text: String, id: String) {
        cancelFocusRelease()
        requestFocus()
        val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f) }
        if (engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, DIRECT_PREFIX + id) != TextToSpeech.SUCCESS) {
            abandonFocus()
            // The speech engine went away, such as when Android updates or closes it. Without a new
            // one every direction for the rest of the drive would be silent.
            val now = SystemClock.elapsedRealtime()
            if (now - lastRestartMs < RESTART_GAP_MS && lastRestartMs > 0L) return
            lastRestartMs = now
            dropEngine()
            pending = text to latestRally
            engine()
        }
    }

    private var lastRestartMs = 0L

    private fun dropEngine() {
        runCatching { tts?.shutdown() }
        tts = null
        ready = false
        appliedVoiceName = null
    }

    private fun directFinished(id: String) {
        if (player == null) releaseFocusSoon()
        if (id == DIRECT_PREFIX + latestId) phraseFinished()
    }

    private fun requestFocus(): Int {
        val am = audioManager ?: return AudioManager.AUDIOFOCUS_REQUEST_FAILED
        val pause = tuning().pauseOtherAudio
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = (if (pause) pauseRequest else duckRequest) ?: return AudioManager.AUDIOFOCUS_REQUEST_FAILED
            heldRequest?.takeIf { it !== req }?.let { am.abandonAudioFocusRequest(it) }
            heldRequest = req
            am.requestAudioFocus(req)
        } else {
            @Suppress("DEPRECATION")
            am.requestAudioFocus(
                focusListener,
                AudioManager.STREAM_MUSIC,
                if (pause) AudioManager.AUDIOFOCUS_GAIN_TRANSIENT else AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
            )
        }
    }

    private fun abandonFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            heldRequest?.let { am.abandonAudioFocusRequest(it) }
            heldRequest = null
        } else {
            @Suppress("DEPRECATION")
            am.abandonAudioFocus(focusListener)
        }
    }

    /**
     * Lifts the voice clip above the ducked music: Android only lowers other apps a fixed amount,
     * so the voice itself is made louder (the enhancer limits peaks, so it doesn't clip).
     */
    private fun boostVoice(mp: MediaPlayer) {
        releaseEnhancer()
        enhancer = runCatching {
            android.media.audiofx.LoudnessEnhancer(mp.audioSessionId).apply {
                setTargetGain(VOICE_BOOST_MB)
                enabled = true
            }
        }.onFailure { e -> Log.w(TAG, "Voice boost unavailable: ${e.message}") }.getOrNull()
    }

    private fun releaseEnhancer() {
        enhancer?.let { runCatching { it.release() } }
        enhancer = null
    }

    override fun stop() {
        queue.clear()
        mainHandler.removeCallbacks(unstickRunnable)
        pending = null
        latestId = null
        latestText = null
        tts?.stop()
        stopPlayer()
        cancelFocusRelease()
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
        const val DIRECT_PREFIX = "direct-"
        /** Shortest time between two tries at getting a new speech engine. */
        const val RESTART_GAP_MS = 30_000L
        /** About +9 dB on the voice clip, on top of the ducked music. */
        const val VOICE_BOOST_MB = 900
        /** Wait before speaking when nothing else is playing. */
        const val LEAD_IN_MS = 150L
        /** Wait before speaking over music, so the car has switched to the navigation channel. */
        const val LEAD_IN_WITH_MUSIC_MS = 900L
        /** How long focus is kept after the voice ends. */
        const val FOCUS_TAIL_MS = 600L
    }
}

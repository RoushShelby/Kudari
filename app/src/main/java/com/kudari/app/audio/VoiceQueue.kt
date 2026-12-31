package com.kudari.app.audio

/** Something to read out loud. [alert] is a warning that can wait a few seconds; a turn can't. */
data class VoicePhrase(val text: String, val rally: Boolean, val alert: Boolean, val askedAtMs: Long)

/**
 * Decides who talks when a turn and a traffic warning come at the same time. The newest turn always
 * goes first, but it no longer wipes out a warning: the warning is read once the turn is done. And a
 * warning never cuts off a turn, which is said only once.
 */
class VoiceQueue {
    private var current: VoicePhrase? = null
    private var startedAtMs = 0L
    private var waiting: VoicePhrase? = null

    val hasWaiting: Boolean get() = waiting != null

    /** What to read right now, replacing anything being read, or null when [phrase] has to wait. */
    fun offer(phrase: VoicePhrase, nowMs: Long): VoicePhrase? {
        val talking = current?.takeIf { nowMs - startedAtMs < LONGEST_PHRASE_MS }
        if (phrase.alert && talking != null) {
            waiting = phrase
            return null
        }
        // A newer warning already waiting is worth more than the one cut off.
        if (!phrase.alert && talking?.alert == true && waiting == null) waiting = talking
        return start(phrase, nowMs)
    }

    /** The phrase being read is over: what to read next, if anything is still worth saying. */
    fun finished(nowMs: Long): VoicePhrase? {
        current = null
        val next = waiting ?: return null
        waiting = null
        return if (nowMs - next.askedAtMs > ALERT_KEEPS_MS) null else start(next, nowMs)
    }

    /** Like [finished], but only when the phrase being read has gone on for too long to be true. */
    fun unstick(nowMs: Long): VoicePhrase? =
        if (current != null && nowMs - startedAtMs < LONGEST_PHRASE_MS) null else finished(nowMs)

    fun clear() {
        current = null
        waiting = null
    }

    private fun start(phrase: VoicePhrase, nowMs: Long): VoicePhrase {
        current = phrase
        startedAtMs = nowMs
        return phrase
    }

    companion object {
        /** No phrase takes this long. If the phone never says one ended, it has by now. */
        const val LONGEST_PHRASE_MS = 15_000L
        /** A warning older than this is no longer news. */
        const val ALERT_KEEPS_MS = 30_000L
    }
}

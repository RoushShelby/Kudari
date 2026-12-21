package com.kudari.app.audio

import java.util.Locale

/** One text-to-speech voice as the app sees it, without Android types so the list logic is testable. */
data class TtsVoiceInfo(
    val name: String,
    val locale: Locale,
    val quality: Int,
    val needsNetwork: Boolean,
    val notInstalled: Boolean
)

/** A voice offered in Settings > Driving. [name] is what gets saved; [label] is what the driver sees. */
data class VoiceChoice(val name: String, val label: String)

/**
 * Turns the engine's raw voice list into a short, readable picker: only voices for the phone's
 * language that are ready to use, offline ones first, named "English (United States) · Voice 2"
 * instead of engine ids like "en-us-x-iol-local".
 */
object VoiceCatalog {
    fun choicesFor(voices: List<TtsVoiceInfo>, phoneLocale: Locale): List<VoiceChoice> {
        val usable = voices.filter { !it.notInstalled && it.locale.language == phoneLocale.language }
        val sorted = usable.sortedWith(
            compareBy<TtsVoiceInfo>(
                { it.locale.country != phoneLocale.country },
                { it.locale.toLanguageTag() },
                { it.needsNetwork },
                { -it.quality },
                { it.name }
            )
        )
        val counters = HashMap<String, Int>()
        return sorted.map { v ->
            val place = v.locale.getDisplayName(phoneLocale).ifBlank { v.locale.toLanguageTag() }
            val n = (counters[place] ?: 0) + 1
            counters[place] = n
            val suffix = if (v.needsNetwork) " · needs internet" else ""
            VoiceChoice(v.name, "$place · Voice $n$suffix")
        }
    }
}

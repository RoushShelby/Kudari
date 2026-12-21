package com.kudari.app.audio

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class VoiceCatalogTest {

    private fun v(name: String, locale: Locale, quality: Int = 300, network: Boolean = false, missing: Boolean = false) =
        TtsVoiceInfo(name, locale, quality, network, missing)

    @Test
    fun `keeps the phone's language, drops missing voices, offline and home country first`() {
        val voices = listOf(
            v("en-gb-x-a", Locale.UK),
            v("en-us-x-net", Locale.US, network = true),
            v("en-us-x-low", Locale.US, quality = 200),
            v("en-us-x-high", Locale.US, quality = 400),
            v("en-us-x-missing", Locale.US, missing = true),
            v("de-de-x-a", Locale.GERMANY)
        )
        val choices = VoiceCatalog.choicesFor(voices, Locale.US)
        assertEquals(listOf("en-us-x-high", "en-us-x-low", "en-us-x-net", "en-gb-x-a"), choices.map { it.name })
        assertEquals("English (United States) · Voice 1", choices[0].label)
        assertEquals("English (United States) · Voice 3 · needs internet", choices[2].label)
        assertEquals("English (United Kingdom) · Voice 1", choices[3].label)
    }

    @Test
    fun `no voices gives an empty list`() {
        assertEquals(emptyList<VoiceChoice>(), VoiceCatalog.choicesFor(emptyList(), Locale.US))
    }
}

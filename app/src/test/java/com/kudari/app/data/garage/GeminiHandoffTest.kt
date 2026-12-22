package com.kudari.app.data.garage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiHandoffTest {
    @Test fun thePromptNamesTheCar() {
        val lines = GeminiHandoff.prompt("  2015 Subaru WRX,\n black ").lines()
        assertEquals("Car: 2015 Subaru WRX, black.", lines[1])
        assertTrue(lines[2].startsWith("Keep its real details"))
    }

    @Test fun withoutACarThePromptGoesByThePhoto() {
        val prompt = GeminiHandoff.prompt("  ")
        assertFalse(prompt.contains("Car:"))
        assertTrue(prompt.lines()[1].startsWith("Keep its real details"))
        assertTrue(prompt.contains("one bright, solid color"))
    }
}

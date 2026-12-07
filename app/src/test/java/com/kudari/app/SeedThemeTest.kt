package com.kudari.app

import com.kudari.app.ui.theme.ColorMath
import com.kudari.app.ui.theme.DominantColorExtractor
import com.kudari.app.ui.theme.SchemeRoles
import com.kudari.app.ui.theme.SeedPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SeedThemeTest {

    private val seeds = listOf(
        SeedPalette.KudariDefault,
        SeedPalette(0xFF2563EB.toInt(), 0xFF64748B.toInt(), 0xFF9333EA.toInt()),
        SeedPalette(0xFFFACC15.toInt(), 0xFF84CC16.toInt(), 0xFF06B6D4.toInt()),
        SeedPalette(0xFF808080.toInt(), 0xFF202020.toInt(), 0xFFF0F0F0.toInt())
    )

    @Test
    fun toneHitsRequestedLightness() {
        for (t in listOf(10, 40, 80, 95)) {
            val c = ColorMath.tone(220f, 0.8f, t)
            assertEquals(t.toDouble(), ColorMath.lstar(c), 1.5)
        }
    }

    @Test
    fun generatedSchemesKeepTextReadable() {
        for (seed in seeds) {
            for (dark in listOf(false, true)) {
                val r = SchemeRoles.from(seed, dark)
                val pairs = listOf(
                    r.primary to r.onPrimary,
                    r.primaryContainer to r.onPrimaryContainer,
                    r.secondary to r.onSecondary,
                    r.tertiary to r.onTertiary,
                    r.surface to r.onSurface,
                    r.surfaceContainerHigh to r.onSurface,
                    r.surfaceVariant to r.onSurfaceVariant
                )
                pairs.forEach { (bg, fg) ->
                    val ratio = ColorMath.contrastRatio(bg, fg)
                    assertTrue("contrast $ratio too low for $seed dark=$dark", ratio >= 4.5)
                }
            }
        }
    }

    @Test
    fun extractorFindsTheMainColorsOfAnImage() {
        val blue = ColorMath.argb(30, 90, 200)
        val orange = ColorMath.argb(240, 120, 20)
        val grey = ColorMath.argb(128, 128, 128)
        val pixels = IntArray(10_000) { i ->
            when {
                i < 6_000 -> blue
                i < 8_500 -> orange
                else -> grey
            }
        }
        val colors = DominantColorExtractor.extract(pixels)
        assertEquals(blue, colors.first())
        assertTrue(colors.contains(orange))
        assertTrue(colors.size <= 6)
        assertNotNull(SeedPalette.fromExtracted(colors))
    }

    @Test
    fun seedPaletteRoundTripsAndHexParses() {
        val seed = SeedPalette(0xFF123456.toInt(), 0xFFABCDEF.toInt(), 0xFF00FF00.toInt())
        assertEquals(seed, SeedPalette.decode(seed.encode()))
        assertEquals(0xFF123456.toInt(), ColorMath.parseHex("#123456"))
        assertEquals("#ABCDEF", ColorMath.toHex(0xFFABCDEF.toInt()))
        assertEquals(null, ColorMath.parseHex("#12"))
        val hsv = ColorMath.toHsv(0xFF2563EB.toInt())
        assertEquals(0xFF2563EB.toInt(), ColorMath.fromHsv(hsv[0], hsv[1], hsv[2]))
    }
}

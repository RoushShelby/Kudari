package com.kudari.app.ui

import android.content.Context
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SmallPhoneScaleTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test fun shortPhonesShrinkAndTallOnesDoNot() {
        // Moto E4: 720 x 1280 at 320 dpi.
        assertEquals(0.889f, SmallPhoneScale.scaleFor(1280, 320), 0.001f)
        // Galaxy S25 Ultra at both of its resolutions, and a small Galaxy S23.
        assertEquals(1f, SmallPhoneScale.scaleFor(3120, 600), 0f)
        assertEquals(1f, SmallPhoneScale.scaleFor(2340, 450), 0f)
        assertEquals(1f, SmallPhoneScale.scaleFor(2340, 480), 0f)
        // Even a tiny screen keeps readable text.
        assertEquals(SmallPhoneScale.SMALLEST, SmallPhoneScale.scaleFor(800, 240), 0f)
    }

    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    @Test fun aSmallPhoneGetsALowerDensityAndKeepsItsTextSize() {
        val largeText = context.createConfigurationContext(Configuration().apply { fontScale = 1.3f })
        val change = SmallPhoneScale.overrideFor(largeText, stockDensityDpi = 320)
        assertNotNull(change)
        val scaled = largeText.createConfigurationContext(change!!).resources
        assertEquals(284, scaled.configuration.densityDpi)
        assertEquals(284 / 160f, scaled.displayMetrics.density, 0.001f)
        assertEquals(1.3f, scaled.configuration.fontScale, 0f)
    }

    @Config(qualifiers = "w640dp-h360dp-land-xhdpi")
    @Test fun turningThePhoneKeepsTheSameSize() {
        assertEquals(284, SmallPhoneScale.overrideFor(context, stockDensityDpi = 320)?.densityDpi)
    }

    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    @Test fun aBiggerDisplaySizeChosenOnThePhoneIsKept() {
        assertNull(SmallPhoneScale.overrideFor(context, stockDensityDpi = 280))
    }

    @Config(qualifiers = "w384dp-h832dp-xxhdpi")
    @Test fun aTallPhoneIsLeftAlone() {
        assertNull(SmallPhoneScale.overrideFor(context, stockDensityDpi = 480))
    }
}

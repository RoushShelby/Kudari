package com.kudari.app.ui

import android.content.Context
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.util.DisplayMetrics
import android.view.Display
import kotlin.math.roundToInt

/**
 * Draws the whole app a little smaller on short phones, such as the 5 inch Moto E4 (640 dp tall),
 * so screens laid out for today's taller phones keep their proportions there. It lowers the
 * density the activity sees, so text, buttons, dialogs and the map all shrink together. Phones
 * at least [FULL_SIZE_HEIGHT_DP] tall are left as they are.
 */
internal object SmallPhoneScale {
    const val FULL_SIZE_HEIGHT_DP = 720f

    /** Text and buttons never get smaller than this share of their size, however short the phone. */
    const val SMALLEST = 0.88f

    fun scaleFor(longSidePx: Int, densityDpi: Int): Float {
        if (longSidePx <= 0 || densityDpi <= 0) return 1f
        val longSideDp = longSidePx * DisplayMetrics.DENSITY_DEFAULT / densityDpi.toFloat()
        return (longSideDp / FULL_SIZE_HEIGHT_DP).coerceIn(SMALLEST, 1f)
    }

    /** What to change for the activity on this phone, or null to leave it alone. */
    fun overrideFor(context: Context, stockDensityDpi: Int = DisplayMetrics.DENSITY_DEVICE_STABLE): Configuration? {
        val densityDpi = context.resources.configuration.densityDpi
        // Someone who made everything bigger in Android's display settings gets what they asked for.
        if (densityDpi > stockDensityDpi) return null
        val display = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
            ?: return null
        // The whole screen, not the window: the size must not jump in split screen or when rotated.
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        display.getRealMetrics(metrics)
        val scale = scaleFor(maxOf(metrics.widthPixels, metrics.heightPixels), densityDpi)
        if (scale >= 1f) return null
        return Configuration().apply {
            // A new Configuration says "normal text size"; 0 keeps the size chosen on the phone.
            fontScale = 0f
            this.densityDpi = (densityDpi * scale).roundToInt()
        }
    }
}

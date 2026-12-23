package com.kudari.app.ui

import android.content.Context
import android.hardware.display.DisplayManager
import android.util.DisplayMetrics
import android.view.Display
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

/**
 * Draws the pages around driving (Trips, Garage, Settings) a little smaller on short phones, such
 * as the 5 inch Moto E4 (640 dp tall), so pages laid out for today's taller phones keep their
 * proportions there. The drive screen is never scaled, and phones at least [FULL_SIZE_HEIGHT_DP]
 * tall are left as they are.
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

    fun scaleFor(context: Context, stockDensityDpi: Int = DisplayMetrics.DENSITY_DEVICE_STABLE): Float {
        val densityDpi = context.resources.configuration.densityDpi
        // Someone who made everything bigger in Android's display settings gets what they asked for.
        if (densityDpi > stockDensityDpi) return 1f
        val display = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
            ?: return 1f
        // The whole screen, not the window: the size must not jump in split screen or when rotated.
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        display.getRealMetrics(metrics)
        return scaleFor(maxOf(metrics.widthPixels, metrics.heightPixels), densityDpi)
    }
}

/** The scale for this phone, see [SmallPhoneScale]. */
@Composable
internal fun rememberSmallPhoneScale(): Float {
    val context = LocalContext.current
    return remember(context, LocalConfiguration.current) { SmallPhoneScale.scaleFor(context) }
}

/** Draws [content] at [scale]. The text size chosen on the phone still applies on top. */
@Composable
internal fun ScaledContent(scale: Float, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides if (scale == 1f) density else Density(density.density * scale, density.fontScale),
        content = content
    )
}

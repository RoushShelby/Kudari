package com.kudari.app.auto

import android.content.Context
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.material3.ColorScheme
import androidx.core.content.res.ResourcesCompat
import com.kudari.app.R
import com.kudari.app.ui.theme.AppThemeMode
import com.kudari.app.ui.theme.AppThemeSettings
import com.kudari.app.ui.theme.AppUiStyle
import com.kudari.app.ui.theme.kudariColorScheme

/** The phone's look (Rally or Minimal, its colors, light or dark) for what Kudari draws in the car. */
internal class CarLook(context: Context, val settings: AppThemeSettings, val dark: Boolean) {
    val colors: ColorScheme = kudariColorScheme(context, settings, dark)
    val rally: Boolean = settings.uiStyle == AppUiStyle.RALLY

    val numberFont: Typeface = font(context, if (rally) R.font.saira_condensed_extrabold else R.font.geist_mono_semibold)
    val labelFont: Typeface = font(context, if (rally) R.font.saira_condensed_bold else R.font.geist_semibold)

    /** Rally lettering is slanted, by as much as Compose slants a font without an italic. */
    val skew: Float = if (rally) -0.25f else 0f

    /** The phone's card shape: Rally cuts the top-right and bottom-left corners, Minimal rounds all four. */
    fun card(path: Path, box: RectF, corner: Float, density: Float) {
        path.rewind()
        if (!rally) {
            val r = when {
                corner <= 6f -> 6f
                corner <= 10f -> 8f
                corner <= 14f -> 10f
                else -> 12f
            } * density
            path.addRoundRect(box, r, r, Path.Direction.CW)
            return
        }
        val big = corner * density
        val small = (corner / 3f).coerceAtLeast(1f) * density
        path.moveTo(box.left + small, box.top)
        path.lineTo(box.right - big, box.top)
        path.lineTo(box.right, box.top + big)
        path.lineTo(box.right, box.bottom - small)
        path.lineTo(box.right - small, box.bottom)
        path.lineTo(box.left + big, box.bottom)
        path.lineTo(box.left, box.bottom - big)
        path.lineTo(box.left, box.top + small)
        path.close()
    }

    companion object {
        private fun font(context: Context, id: Int): Typeface =
            runCatching { ResourcesCompat.getFont(context, id) }.getOrNull() ?: Typeface.DEFAULT_BOLD

        /** Light or dark as picked on the phone. "System" follows the car's day and night. */
        fun isDark(settings: AppThemeSettings, carIsDark: Boolean): Boolean = when (settings.themeMode) {
            AppThemeMode.LIGHT -> false
            AppThemeMode.DARK -> true
            AppThemeMode.SYSTEM -> carIsDark
        }
    }
}

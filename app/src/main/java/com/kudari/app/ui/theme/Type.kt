package com.kudari.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.kudari.app.R

val SpaceGroteskFontFamily = FontFamily(
    Font(R.font.space_grotesk, FontWeight.Normal),
    Font(R.font.space_grotesk, FontWeight.Medium),
    Font(R.font.space_grotesk, FontWeight.SemiBold),
    Font(R.font.space_grotesk, FontWeight.Bold)
)

val PlusJakartaSansFontFamily = FontFamily(
    Font(R.font.plus_jakarta_sans, FontWeight.Normal),
    Font(R.font.plus_jakarta_sans, FontWeight.Medium),
    Font(R.font.plus_jakarta_sans, FontWeight.SemiBold),
    Font(R.font.plus_jakarta_sans, FontWeight.Bold)
)

/**
 * Plus Jakarta Sans in its Light weight, for the back of a car card. A file of its own, because the
 * one above only holds the Regular weight.
 */
val ThinFontFamily = FontFamily(Font(R.font.plus_jakarta_sans_light, FontWeight.Normal))

val JetBrainsMonoFontFamily = FontFamily(
    Font(R.font.jetbrains_mono, FontWeight.Normal),
    Font(R.font.jetbrains_mono, FontWeight.Medium),
    Font(R.font.jetbrains_mono, FontWeight.Bold)
)

/**
 * Saira Condensed (SIL OFL 1.1, see licenses/SairaCondensed-OFL.txt): the rally display face used on
 * the drive dock and bottom bar. Slanted (synthesized oblique) it reads like stage-plate and
 * livery lettering.
 */
val RallyFontFamily = FontFamily(
    Font(R.font.saira_condensed_semibold, FontWeight.SemiBold),
    Font(R.font.saira_condensed_bold, FontWeight.Bold),
    Font(R.font.saira_condensed_extrabold, FontWeight.ExtraBold)
)

/** Big slanted rally numerals (speedometer, G meter). */
val RallyNumberStyle = TextStyle(
    fontFamily = RallyFontFamily,
    fontWeight = FontWeight.ExtraBold,
    fontStyle = FontStyle.Italic,
    fontFeatureSettings = "tnum",
    letterSpacing = (-0.5).sp
)

/** Uppercase slanted rally labels (buttons, tab names, small captions). */
val RallyLabelStyle = TextStyle(
    fontFamily = RallyFontFamily,
    fontWeight = FontWeight.Bold,
    fontStyle = FontStyle.Italic,
    fontSize = 13.sp,
    lineHeight = 16.sp,
    letterSpacing = 1.2.sp
)

/** Geist and Geist Mono (Vercel, SIL OFL 1.1, see licenses/Geist-OFL.txt): the Minimal UI face. */
val GeistFontFamily = FontFamily(
    Font(R.font.geist_regular, FontWeight.Normal),
    Font(R.font.geist_medium, FontWeight.Medium),
    Font(R.font.geist_semibold, FontWeight.SemiBold),
    Font(R.font.geist_bold, FontWeight.Bold)
)

val GeistMonoFontFamily = FontFamily(
    Font(R.font.geist_mono_medium, FontWeight.Medium),
    Font(R.font.geist_mono_semibold, FontWeight.SemiBold),
    Font(R.font.geist_mono_semibold, FontWeight.Bold)
)

private val MinimalTelemetryNumberStyle = TextStyle(
    fontFamily = GeistMonoFontFamily,
    fontWeight = FontWeight.SemiBold,
    fontFeatureSettings = "tnum",
    letterSpacing = (-0.3).sp
)

private fun geist(weight: FontWeight, size: Double, line: Int, tracking: Double) = TextStyle(
    fontFamily = GeistFontFamily,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = line.sp,
    letterSpacing = tracking.sp
)

/**
 * Minimal UI typography in the shadcn/ui spirit: one neutral sans (Geist) with tight tracking on
 * headings, medium-weight labels and quiet body text.
 */
val MinimalTypography = Typography(
    displayLarge = geist(FontWeight.SemiBold, 46.0, 50, -1.4),
    displaySmall = geist(FontWeight.SemiBold, 30.0, 36, -0.8),
    headlineMedium = geist(FontWeight.SemiBold, 24.0, 30, -0.6),
    headlineSmall = geist(FontWeight.SemiBold, 20.0, 26, -0.4),
    titleLarge = geist(FontWeight.SemiBold, 18.0, 24, -0.3),
    titleMedium = geist(FontWeight.Medium, 15.0, 21, -0.15),
    titleSmall = geist(FontWeight.Medium, 14.0, 20, -0.1),
    bodyLarge = geist(FontWeight.Normal, 15.0, 22, -0.1),
    bodyMedium = geist(FontWeight.Normal, 13.5, 20, -0.05),
    bodySmall = geist(FontWeight.Normal, 12.0, 17, 0.0),
    labelLarge = geist(FontWeight.Medium, 13.5, 18, -0.05),
    labelMedium = geist(FontWeight.Medium, 12.0, 16, 0.0),
    labelSmall = geist(FontWeight.Medium, 11.0, 14, 0.1)
)

/** Telemetry numerals: slanted Saira in the Rally UI, JetBrains Mono in the Minimal UI. */
val TelemetryNumberStyle: TextStyle
    @Composable @ReadOnlyComposable
    get() = if (isRallyUi) RallyNumberStyle else MinimalTelemetryNumberStyle

val Typography = Typography(
    displayLarge = TextStyle(
        fontFamily = SpaceGroteskFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 48.sp,
        lineHeight = 52.sp,
        letterSpacing = (-1.0).sp
    ),
    displaySmall = TextStyle(
        fontFamily = SpaceGroteskFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        lineHeight = 38.sp,
        letterSpacing = (-0.5).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = SpaceGroteskFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp
    ),
    headlineSmall = TextStyle(
        fontFamily = SpaceGroteskFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp
    ),
    titleLarge = TextStyle(
        fontFamily = SpaceGroteskFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp
    ),
    titleMedium = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 21.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.sp
    ),
    labelLarge = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.2.sp
    ),
    labelMedium = TextStyle(
        fontFamily = JetBrainsMonoFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.4.sp
    ),
    labelSmall = TextStyle(
        fontFamily = JetBrainsMonoFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 10.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.5.sp
    )
)

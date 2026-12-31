package com.kudari.app.ui.theme

import android.content.Context
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private val KudariLightColorScheme = lightColorScheme(
    primary = ElectricCyan,
    onPrimary = Color.White,
    primaryContainer = ElectricCyanSoft,
    onPrimaryContainer = ElectricCyanDark,
    secondary = SolarAmber,
    onSecondary = Color.White,
    secondaryContainer = SolarAmberContainer,
    onSecondaryContainer = Color(0xFF78350F),
    tertiary = HyperMint,
    onTertiary = Color.White,
    tertiaryContainer = HyperMintContainer,
    onTertiaryContainer = Color(0xFF14532D),
    error = SignalCrimson,
    onError = Color.White,
    errorContainer = SignalCrimsonContainer,
    onErrorContainer = Color(0xFF991B1B),
    background = ObsidianVoid,
    onBackground = InkPrimary,
    surface = ObsidianSurface,
    onSurface = InkPrimary,
    surfaceVariant = ObsidianContainer,
    onSurfaceVariant = InkMuted,
    inverseSurface = Color(0xFF27272A),
    inverseOnSurface = Color(0xFFFAFAFA),
    inversePrimary = Color(0xFFFDBA74),
    surfaceTint = ElectricCyan,
    outline = CockpitOutline,
    outlineVariant = HairlineBorder,
    scrim = Color.Black,
    // Material 3 fills these with its purple baseline unless they are set, which is what made
    // sheets, dialogs, menus and cards look off-palette.
    surfaceBright = ObsidianSurface,
    surfaceDim = Color(0xFFE4E4E7),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = ObsidianVoid,
    surfaceContainer = ObsidianContainer,
    surfaceContainerHigh = ObsidianElevated,
    surfaceContainerHighest = Color(0xFFE4E4E7)
)

private val KudariDarkColorScheme = darkColorScheme(
    primary = Color(0xFFF97316),
    onPrimary = Color(0xFF09090B),
    primaryContainer = Color(0xFF431407),
    onPrimaryContainer = Color(0xFFFDBA74),
    secondary = Color(0xFFF59E0B),
    onSecondary = Color(0xFF09090B),
    secondaryContainer = Color(0xFF451A03),
    onSecondaryContainer = Color(0xFFFDE68A),
    tertiary = Color(0xFF22C55E),
    onTertiary = Color(0xFF09090B),
    tertiaryContainer = Color(0xFF052E16),
    onTertiaryContainer = Color(0xFF86EFAC),
    error = Color(0xFFEF4444),
    onError = Color.White,
    errorContainer = Color(0xFF450A0A),
    onErrorContainer = Color(0xFFFCA5A5),
    background = DarkBackground,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkContainer,
    onSurfaceVariant = DarkSecondaryText,
    inverseSurface = Color(0xFFFAFAFA),
    inverseOnSurface = Color(0xFF18181B),
    inversePrimary = Color(0xFFC2410C),
    surfaceTint = Color(0xFFF97316),
    outline = DarkOutline,
    outlineVariant = Color(0xFF27272A),
    scrim = Color.Black,
    surfaceBright = Color(0xFF3F3F46),
    surfaceDim = DarkBackground,
    surfaceContainerLowest = Color(0xFF050506),
    surfaceContainerLow = DarkSurface,
    surfaceContainer = DarkSurface,
    surfaceContainerHigh = DarkContainer,
    surfaceContainerHighest = Color(0xFF323238)
)

// Crisp shadcn/ui geometric radii (6dp badges, 8dp controls, 12dp cards, 14dp sheets)
val KudariShapes = Shapes(
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(8.dp),
    large = RoundedCornerShape(12.dp),
    extraLarge = RoundedCornerShape(16.dp)
)

/** Builds a complete Material 3 color scheme from three seed colors. */
fun seededColorScheme(seeds: SeedPalette, dark: Boolean): ColorScheme {
    val r = SchemeRoles.from(seeds, dark)
    fun c(argb: Int) = Color(argb)
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = c(r.primary),
        onPrimary = c(r.onPrimary),
        primaryContainer = c(r.primaryContainer),
        onPrimaryContainer = c(r.onPrimaryContainer),
        inversePrimary = c(r.inversePrimary),
        secondary = c(r.secondary),
        onSecondary = c(r.onSecondary),
        secondaryContainer = c(r.secondaryContainer),
        onSecondaryContainer = c(r.onSecondaryContainer),
        tertiary = c(r.tertiary),
        onTertiary = c(r.onTertiary),
        tertiaryContainer = c(r.tertiaryContainer),
        onTertiaryContainer = c(r.onTertiaryContainer),
        background = c(r.background),
        onBackground = c(r.onBackground),
        surface = c(r.surface),
        onSurface = c(r.onSurface),
        surfaceVariant = c(r.surfaceVariant),
        onSurfaceVariant = c(r.onSurfaceVariant),
        surfaceTint = c(r.primary),
        inverseSurface = c(r.inverseSurface),
        inverseOnSurface = c(r.inverseOnSurface),
        error = c(r.error),
        onError = c(r.onError),
        errorContainer = c(r.errorContainer),
        onErrorContainer = c(r.onErrorContainer),
        outline = c(r.outline),
        outlineVariant = c(r.outlineVariant),
        scrim = Color.Black,
        surfaceBright = c(r.surfaceBright),
        surfaceDim = c(r.surfaceDim),
        surfaceContainer = c(r.surfaceContainer),
        surfaceContainerHigh = c(r.surfaceContainerHigh),
        surfaceContainerHighest = c(r.surfaceContainerHighest),
        surfaceContainerLow = c(r.surfaceContainerLow),
        surfaceContainerLowest = c(r.surfaceContainerLowest)
    )
}

private fun unseededColorScheme(context: Context, dark: Boolean, dynamicColor: Boolean): ColorScheme = when {
    dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    dark -> KudariDarkColorScheme
    else -> KudariLightColorScheme
}

/** The colors [KudariTheme] uses for [settings], for drawing outside Compose (the car screen). */
fun kudariColorScheme(context: Context, settings: AppThemeSettings, dark: Boolean): ColorScheme =
    settings.activeSeeds?.let { seededColorScheme(it, dark) }
        ?: unseededColorScheme(context, dark, settings.useDynamicColor)

@Composable
fun KudariTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    seedPalette: SeedPalette? = null,
    uiStyle: AppUiStyle = AppUiStyle.RALLY,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = when {
        seedPalette != null -> remember(seedPalette, darkTheme) {
            seededColorScheme(seedPalette, darkTheme)
        }
        else -> unseededColorScheme(context, darkTheme, dynamicColor)
    }

    val rally = uiStyle == AppUiStyle.RALLY
    CompositionLocalProvider(LocalUiStyle provides uiStyle) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = if (rally) RallyTypography else MinimalTypography,
            shapes = if (rally) RallyShapes else MinimalShapes,
            content = content
        )
    }
}

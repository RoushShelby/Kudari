package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private val DrivePulseLightColorScheme = lightColorScheme(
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
    surfaceContainerHigh = ObsidianElevated,
    outline = CockpitOutline,
    outlineVariant = HairlineBorder
)

private val DrivePulseDarkColorScheme = darkColorScheme(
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
    surfaceContainerHigh = DarkContainer,
    outline = DarkOutline,
    outlineVariant = Color(0xFF27272A)
)

// Crisp shadcn/ui geometric radii (6dp badges, 8dp controls, 12dp cards, 14dp sheets)
val DrivePulseShapes = Shapes(
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(8.dp),
    large = RoundedCornerShape(12.dp),
    extraLarge = RoundedCornerShape(16.dp)
)

@Composable
fun DrivePulseTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DrivePulseDarkColorScheme
        else -> DrivePulseLightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = DrivePulseShapes,
        content = content
    )
}

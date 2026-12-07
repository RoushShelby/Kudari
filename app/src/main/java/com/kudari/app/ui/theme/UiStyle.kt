package com.kudari.app.ui.theme

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The app's overall look. Rally is the default; Minimal is the original clean shadcn-style UI. */
enum class AppUiStyle(val label: String) {
    RALLY("Rally"),
    MINIMAL("Minimal");

    companion object {
        fun fromKey(raw: String?): AppUiStyle = entries.firstOrNull { it.name == raw } ?: RALLY
    }
}

val LocalUiStyle = staticCompositionLocalOf { AppUiStyle.RALLY }

val isRallyUi: Boolean
    @Composable @ReadOnlyComposable get() = LocalUiStyle.current == AppUiStyle.RALLY

/** Rally corner: chamfered top-right and bottom-left, a small cut on the other two corners. */
fun rallyCutShape(size: Dp): CornerBasedShape {
    val small = (size.value / 3f).coerceAtLeast(1f).dp
    return CutCornerShape(topStart = small, topEnd = size, bottomEnd = small, bottomStart = size)
}

/** Card/button corner for the active UI style: rally chamfer, or the original rounded corner. */
@Composable
@ReadOnlyComposable
fun kudariShape(size: Dp): CornerBasedShape =
    if (isRallyUi) rallyCutShape(size) else RoundedCornerShape(minimalRadius(size))

/** shadcn/ui radius scale (6 / 8 / 10 / 12dp) so Minimal corners stay small and consistent. */
private fun minimalRadius(size: Dp): Dp = when {
    size.value <= 6f -> 6.dp
    size.value <= 10f -> 8.dp
    size.value <= 14f -> 10.dp
    else -> 12.dp
}

/** Shadows: Rally keeps its depth; Minimal uses a restrained shadcn-style "shadow-sm". */
@Composable
@ReadOnlyComposable
fun kudariShadow(elevation: Dp): Dp = if (isRallyUi) elevation else minOf(elevation, 1.5.dp)

/** Small square map/icon buttons: an even chamfer on all four corners in Rally, rounded in Minimal. */
@Composable
@ReadOnlyComposable
fun kudariIconShape(): CornerBasedShape =
    if (isRallyUi) CutCornerShape(7.dp) else RoundedCornerShape(8.dp)

val MinimalShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(8.dp),
    large = RoundedCornerShape(10.dp),
    extraLarge = RoundedCornerShape(12.dp)
)

val RallyShapes = Shapes(
    extraSmall = rallyCutShape(4.dp),
    small = rallyCutShape(6.dp),
    medium = rallyCutShape(8.dp),
    large = rallyCutShape(12.dp),
    extraLarge = rallyCutShape(16.dp)
)

private fun rally(weight: FontWeight, size: Int, line: Int, tracking: Double) = TextStyle(
    fontFamily = RallyFontFamily,
    fontWeight = weight,
    fontStyle = FontStyle.Italic,
    fontSize = size.sp,
    lineHeight = line.sp,
    letterSpacing = tracking.sp
)

/** Rally typography: slanted Saira Condensed for headings and labels, Plus Jakarta Sans for body text. */
val RallyTypography = Typography.copy(
    displayLarge = rally(FontWeight.ExtraBold, 54, 56, -0.5),
    displaySmall = rally(FontWeight.ExtraBold, 36, 40, -0.3),
    headlineMedium = rally(FontWeight.ExtraBold, 28, 32, 0.2),
    headlineSmall = rally(FontWeight.Bold, 23, 28, 0.3),
    titleLarge = rally(FontWeight.Bold, 21, 26, 0.4),
    titleMedium = rally(FontWeight.Bold, 17, 22, 0.5),
    titleSmall = rally(FontWeight.Bold, 15, 20, 0.6),
    labelLarge = rally(FontWeight.Bold, 15, 18, 1.0),
    labelMedium = rally(FontWeight.SemiBold, 12, 15, 0.9),
    labelSmall = rally(FontWeight.SemiBold, 11, 14, 1.0)
)

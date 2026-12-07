package com.kudari.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kudari.app.ui.theme.RallyLabelStyle
import com.kudari.app.ui.theme.SignalCrimson
import com.kudari.app.ui.theme.SolarAmber
import com.kudari.app.ui.theme.HyperMint
import kotlin.math.roundToInt

/** Parallelogram leaning forward like stage-plate lettering. [slant] is the horizontal lean. */
class SlantedShape(private val slant: Dp = 10.dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val s = with(density) { slant.toPx() }.coerceAtMost(size.width / 3f)
        val path = Path().apply {
            moveTo(s, 0f)
            lineTo(size.width, 0f)
            lineTo(size.width - s, size.height)
            lineTo(0f, size.height)
            close()
        }
        return Outline.Generic(path)
    }
}

/** Card with chamfered top-right and bottom-left corners: a motorsport timing-board silhouette. */
class ChamferedShape(private val cut: Dp = 14.dp, private val radius: Dp = 6.dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val c = with(density) { cut.toPx() }
        val r = with(density) { radius.toPx() }
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(r, 0f)
            lineTo(w - c, 0f)
            lineTo(w, c)
            lineTo(w, h - r)
            quadraticTo(w, h, w - r, h)
            lineTo(c, h)
            lineTo(0f, h - c)
            lineTo(0f, r)
            quadraticTo(0f, 0f, r, 0f)
            close()
        }
        return Outline.Generic(path)
    }
}

/** Three slanted livery stripes in the theme accent, fading out to the right. */
@Composable
fun RallyLiveryStripes(modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary) {
    Canvas(modifier = modifier) {
        val h = size.height
        val lean = h * 0.9f
        val widths = floatArrayOf(size.width * 0.42f, size.width * 0.12f, size.width * 0.06f)
        val alphas = floatArrayOf(1f, 0.65f, 0.35f)
        var x = 0f
        widths.forEachIndexed { i, bw ->
            val p = Path().apply {
                moveTo(x + lean, 0f)
                lineTo(x + lean + bw, 0f)
                lineTo(x + bw, h)
                lineTo(x, h)
                close()
            }
            drawPath(p, color.copy(alpha = alphas[i]))
            x += bw + h * 0.6f
        }
    }
}

/** Small uppercase slanted caption, e.g. "SPEED", "G-METER". */
@Composable
fun RallyCaption(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(
        text = text.uppercase(),
        style = RallyLabelStyle.copy(fontSize = 10.sp, lineHeight = 12.sp, letterSpacing = 1.6.sp),
        color = color,
        modifier = modifier
    )
}

/**
 * Rev-light style G meter: ten slanted segments that fill green, amber then red as lateral load
 * rises toward [maxG].
 */
@Composable
fun RallyGMeter(gValue: Double, modifier: Modifier = Modifier, maxG: Double = 1.0, segments: Int = 10) {
    val lit = ((gValue / maxG).coerceIn(0.0, 1.0) * segments).roundToInt()
    val off = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    Canvas(modifier = modifier) {
        val gap = 3.dp.toPx()
        val segW = (size.width - gap * (segments - 1)) / segments
        val h = size.height
        val lean = h * 0.6f
        for (i in 0 until segments) {
            val x = i * (segW + gap)
            val on = i < lit
            val c = when {
                !on -> off
                i >= segments * 0.8 -> SignalCrimson
                i >= segments * 0.5 -> SolarAmber
                else -> HyperMint
            }
            val p = Path().apply {
                moveTo(x + lean, 0f)
                lineTo(x + segW, 0f)
                lineTo(x + segW - lean, h)
                lineTo(x, h)
                close()
            }
            drawPath(p, c)
        }
    }
}

/** Filled slanted primary action ("START DRIVE"), with trailing chevrons for a sense of pace. */
@Composable
fun RallyPrimaryButton(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false
) {
    val primary = MaterialTheme.colorScheme.primary
    val onPrimary = MaterialTheme.colorScheme.onPrimary
    val shape = remember { SlantedShape(12.dp) }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(shape)
            .background(
                Brush.horizontalGradient(
                    listOf(primary, primary.copy(alpha = if (enabled) 0.82f else 0.4f))
                )
            )
            .clickable(enabled = enabled && !loading, role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Spacer(Modifier.weight(1f))
            if (loading) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), color = onPrimary, strokeWidth = 2.dp)
            } else {
                Icon(icon, contentDescription = null, tint = onPrimary, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = text.uppercase(),
                style = RallyLabelStyle.copy(fontSize = 17.sp, lineHeight = 20.sp, letterSpacing = 1.6.sp),
                color = onPrimary,
                maxLines = 1
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "›››",
                style = RallyLabelStyle.copy(fontSize = 18.sp, letterSpacing = 0.sp),
                color = onPrimary.copy(alpha = 0.55f)
            )
        }
    }
}

/** Outlined slanted secondary action ("STYLE"). */
@Composable
fun RallySecondaryButton(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 18.dp)
) {
    val shape = remember { SlantedShape(12.dp) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f))
            .border(BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)), shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(contentPadding)
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(7.dp))
        Text(
            text = text.uppercase(),
            style = RallyLabelStyle.copy(fontSize = 15.sp, lineHeight = 18.sp),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1
        )
    }
}

data class RallyNavItem(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

/**
 * Rally-style bottom navigation: a livery stripe along the top edge, slanted active-tab plate and
 * marker, and slanted uppercase Saira labels.
 */
@Composable
fun RallyBottomBar(
    items: List<RallyNavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(color = MaterialTheme.colorScheme.surface, modifier = modifier.fillMaxWidth()) {
        Column {
            // Top edge: hairline with a short accent run on the left, like a livery pin-stripe.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(
                        Brush.horizontalGradient(
                            0f to MaterialTheme.colorScheme.primary,
                            0.35f to MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                            1f to MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                        )
                    )
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .height(68.dp)
                    .padding(horizontal = 6.dp)
                    .selectableGroup(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items.forEachIndexed { index, item ->
                    RallyBottomBarItem(
                        item = item,
                        selected = index == selectedIndex,
                        onClick = { onSelect(index) }
                    )
                }
            }
        }
    }
}

@Composable
private fun RowScope.RallyBottomBarItem(item: RallyNavItem, selected: Boolean, onClick: () -> Unit) {
    val primary = MaterialTheme.colorScheme.primary
    val tint by animateColorAsState(
        targetValue = if (selected) primary else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = tween(220),
        label = "rallyTabTint"
    )
    val plate by animateFloatAsState(if (selected) 1f else 0f, tween(260), label = "rallyTabPlate")
    val plateShape = remember { SlantedShape(9.dp) }
    val markerShape = remember { SlantedShape(4.dp) }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .selectable(
                selected = selected,
                onClick = onClick,
                role = Role.Tab,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = false, radius = 40.dp)
            )
            .padding(vertical = 4.dp)
            .testTag(item.testTag)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.height(30.dp).width(58.dp)) {
            Box(
                modifier = Modifier
                    .height(30.dp)
                    .width((40 + 18 * plate).dp)
                    .clip(plateShape)
                    .background(primary.copy(alpha = 0.16f * plate))
            )
            Icon(
                imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = item.label.uppercase(),
            style = RallyLabelStyle.copy(fontSize = 11.5.sp, lineHeight = 13.sp, letterSpacing = 1.1.sp),
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Clip
        )
        Spacer(Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .height(3.dp)
                .width((22 * plate).dp)
                .clip(markerShape)
                .background(primary)
        )
    }
}

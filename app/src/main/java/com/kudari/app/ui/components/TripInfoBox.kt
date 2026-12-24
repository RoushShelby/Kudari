package com.kudari.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kudari.app.ui.theme.RallyLabelStyle
import com.kudari.app.ui.theme.RallyNumberStyle
import com.kudari.app.ui.theme.isRallyUi
import com.kudari.app.ui.theme.kudariShadow

/**
 * Trip info box shown while navigating, like Google Maps: time left, distance left, arrival time,
 * and a round X that ends navigation. Modern is a rounded box; Rally is a clipped-corner timing
 * board with big slanted numbers.
 *
 * [timeLeft] and [distanceLeft] are "25 min" / "13 mi"; the number and unit are split for styling.
 */
@Composable
fun TripInfoBox(
    timeLeft: String,
    distanceLeft: String,
    arrival: String,
    onEndNavigation: () -> Unit,
    modifier: Modifier = Modifier,
    /** Voice mode button (Directions / Alerts only / Off), shown beside the X when given. */
    voice: TripBoxVoice? = null
) {
    val spoken = "$timeLeft, $distanceLeft left, arriving $arrival"
    if (isRallyUi) {
        RallyTripInfoBox(timeLeft, distanceLeft, arrival, spoken, onEndNavigation, modifier, voice)
    } else {
        ModernTripInfoBox(timeLeft, distanceLeft, arrival, spoken, onEndNavigation, modifier, voice)
    }
}

@Composable
private fun ModernTripInfoBox(
    timeLeft: String,
    distanceLeft: String,
    arrival: String,
    spoken: String,
    onEndNavigation: () -> Unit,
    modifier: Modifier,
    voice: TripBoxVoice?
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = kudariShadow(4.dp),
        modifier = modifier.testTag("trip_info_box")
    ) {
        TripBoxLayout(
            spoken = spoken,
            modifier = Modifier.padding(start = 16.dp, end = 10.dp, top = 9.dp, bottom = 9.dp),
            time = {
                Text(
                    text = timeLeft,
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 21.sp, lineHeight = 24.sp),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1
                )
            },
            distance = {
                Text(
                    text = distanceLeft,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
            },
            arrival = {
                Text(
                    text = "Est: $arrival",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        ) {
            voice?.let {
                RoundBoxButton(
                    icon = it.icon,
                    label = it.label,
                    testTag = "voice_directions_mute",
                    onClick = it.onClick,
                    container = MaterialTheme.colorScheme.surfaceVariant,
                    border = MaterialTheme.colorScheme.outlineVariant,
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
            EndNavigationButton(
                onClick = onEndNavigation,
                container = MaterialTheme.colorScheme.surfaceVariant,
                border = MaterialTheme.colorScheme.outlineVariant,
                tint = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun RallyTripInfoBox(
    timeLeft: String,
    distanceLeft: String,
    arrival: String,
    spoken: String,
    onEndNavigation: () -> Unit,
    modifier: Modifier,
    voice: TripBoxVoice?
) {
    // Follows the theme accent (Appearance settings), like the rest of the Rally UI.
    val accent = MaterialTheme.colorScheme.primary
    Surface(
        shape = ChamferedShape(cut = 16.dp, radius = 3.dp),
        color = Color(0xF20B0F17),
        border = BorderStroke(1.5.dp, accent.copy(alpha = 0.55f)),
        shadowElevation = kudariShadow(6.dp),
        modifier = modifier.testTag("trip_info_box")
    ) {
        TripBoxLayout(
            spoken = spoken,
            modifier = Modifier.padding(start = 14.dp, end = 12.dp, top = 6.dp, bottom = 8.dp),
            time = { RallyReadout(timeLeft, accent) },
            distance = { RallyReadout(distanceLeft, Color.White) },
            arrival = {
                Text(
                    text = "EST: ${arrival.uppercase()}",
                    style = RallyLabelStyle.copy(fontSize = 14.sp, lineHeight = 16.sp),
                    color = Color(0xFFD4D4D8),
                    maxLines = 1
                )
            }
        ) {
            voice?.let {
                RoundBoxButton(
                    icon = it.icon,
                    label = it.label,
                    testTag = "voice_directions_mute",
                    onClick = it.onClick,
                    container = Color(0xFF1F2937),
                    border = Color.White.copy(alpha = 0.5f),
                    tint = Color.White
                )
            }
            EndNavigationButton(
                onClick = onEndNavigation,
                container = Color(0xFF1F2937),
                border = Color.White.copy(alpha = 0.5f),
                tint = Color.White
            )
        }
    }
}

/** Text in the box follows the phone's text size up to here; any bigger and it can't fit beside the speed signs. */
private const val MAX_TRIP_TEXT_SCALE = 1.5f

/**
 * Lays the trip box out so the time, distance and arrival are never cut off. With room, the
 * buttons sit to the right of the text. In a narrow box they move down beside the arrival time,
 * and whatever still doesn't fit gets a line of its own.
 */
@Composable
private fun TripBoxLayout(
    spoken: String,
    modifier: Modifier,
    time: @Composable () -> Unit,
    distance: @Composable () -> Unit,
    arrival: @Composable () -> Unit,
    buttons: @Composable () -> Unit
) {
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(MAX_TRIP_TEXT_SCALE))
    ) {
        Layout(
            modifier = modifier,
            content = {
                // The whole sentence is read out once, on the time.
                Box(Modifier.clearAndSetSemantics { contentDescription = spoken; testTag = "trip_time_left" }) { time() }
                Box(Modifier.clearAndSetSemantics { testTag = "trip_distance_left" }) { distance() }
                Box(Modifier.clearAndSetSemantics { testTag = "trip_arrival" }) { arrival() }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { buttons() }
            }
        ) { measurables, constraints ->
            val (timeBox, distanceBox, arrivalBox, buttonRow) = measurables.map { it.measure(Constraints()) }
            val available = constraints.maxWidth
            val gap = 10.dp.roundToPx()
            val lineGap = 4.dp.roundToPx()
            val readouts = timeBox.width + gap + distanceBox.width
            val sideBySide = maxOf(readouts, arrivalBox.width) + gap + buttonRow.width <= available
            val readoutsShareLine = readouts <= available
            val buttonsBesideArrival = arrivalBox.width + gap + buttonRow.width <= available

            val firstLine = if (readoutsShareLine) maxOf(timeBox.height, distanceBox.height) else timeBox.height
            val arrivalTop = if (readoutsShareLine) firstLine else firstLine + distanceBox.height
            val textWidth = maxOf(
                if (readoutsShareLine) readouts else maxOf(timeBox.width, distanceBox.width),
                arrivalBox.width
            )
            val textHeight = arrivalTop + arrivalBox.height
            val width: Int
            val height: Int
            val buttonsTop: Int
            val arrivalY: Int
            if (sideBySide) {
                width = textWidth + gap + buttonRow.width
                height = maxOf(textHeight, buttonRow.height)
                buttonsTop = (height - buttonRow.height) / 2
                arrivalY = (height - textHeight) / 2 + arrivalTop
            } else if (buttonsBesideArrival) {
                width = maxOf(textWidth, arrivalBox.width + gap + buttonRow.width)
                val lastLine = maxOf(arrivalBox.height, buttonRow.height)
                height = arrivalTop + lineGap + lastLine
                buttonsTop = height - (lastLine + buttonRow.height) / 2
                arrivalY = height - (lastLine + arrivalBox.height) / 2
            } else {
                width = maxOf(textWidth, buttonRow.width)
                height = textHeight + lineGap + buttonRow.height
                buttonsTop = height - buttonRow.height
                arrivalY = arrivalTop
            }
            val textTop = if (sideBySide) (height - textHeight) / 2 else 0
            layout(width.coerceIn(constraints.minWidth, constraints.maxWidth), height) {
                timeBox.placeRelative(0, textTop + firstLine - timeBox.height)
                if (readoutsShareLine) {
                    distanceBox.placeRelative(timeBox.width + gap, textTop + firstLine - distanceBox.height)
                } else {
                    distanceBox.placeRelative(0, textTop + firstLine)
                }
                arrivalBox.placeRelative(0, arrivalY)
                buttonRow.placeRelative(width - buttonRow.width, buttonsTop)
            }
        }
    }
}

/** "43 min" as a big slanted number with a small unit after it; "1 hr 5 min" keeps each pair. */
@Composable
private fun RallyReadout(text: String, color: Color) {
    val parts = text.split(" ")
    Row(verticalAlignment = Alignment.Bottom) {
        parts.forEachIndexed { i, part ->
            val isNumber = part.firstOrNull()?.isDigit() == true
            Text(
                text = if (isNumber) part else part.uppercase(),
                style = if (isNumber) {
                    RallyNumberStyle.copy(fontSize = 30.sp, lineHeight = 32.sp)
                } else {
                    RallyLabelStyle.copy(fontSize = 12.sp, lineHeight = 18.sp)
                },
                color = color,
                maxLines = 1,
                modifier = Modifier.padding(start = if (isNumber && i > 0) 4.dp else if (!isNumber) 2.dp else 0.dp)
            )
        }
    }
}

/** The voice mode button inside the trip box: its icon, what TalkBack reads, and the tap. */
class TripBoxVoice(val icon: ImageVector, val label: String, val onClick: () -> Unit)

@Composable
private fun RoundBoxButton(
    icon: ImageVector,
    label: String,
    testTag: String,
    onClick: () -> Unit,
    container: Color,
    border: Color,
    tint: Color
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(container)
            .border(1.dp, border, CircleShape)
            .clickable(onClickLabel = label, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }
            .testTag(testTag)
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun EndNavigationButton(onClick: () -> Unit, container: Color, border: Color, tint: Color) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(container)
            .border(1.dp, border, CircleShape)
            .clickable(onClickLabel = "End navigation", role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "End navigation" }
            .testTag("end_navigation_button")
    ) {
        Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(24.dp)
        )
    }
}

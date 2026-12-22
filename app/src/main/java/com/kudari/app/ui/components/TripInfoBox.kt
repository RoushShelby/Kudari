package com.kudari.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 10.dp, top = 9.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .semantics(mergeDescendants = true) { contentDescription = spoken }
            ) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = timeLeft,
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 21.sp, lineHeight = 24.sp),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1
                    )
                    Text(
                        text = distanceLeft,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1
                    )
                }
                Text(
                    text = "Est: $arrival",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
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
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 12.dp, top = 6.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .semantics(mergeDescendants = true) { contentDescription = spoken }
            ) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    RallyReadout(timeLeft, accent)
                    RallyReadout(distanceLeft, Color.White)
                }
                Text(
                    text = "EST: ${arrival.uppercase()}",
                    style = RallyLabelStyle.copy(fontSize = 14.sp, lineHeight = 16.sp),
                    color = Color(0xFFD4D4D8),
                    maxLines = 1
                )
            }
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

@file:OptIn(ExperimentalMaterial3Api::class)

package com.kudari.app.ui.screens

import com.kudari.app.ui.theme.kudariShadow
import kotlin.math.roundToInt
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import com.kudari.app.ui.theme.kudariShape
import com.kudari.app.ui.theme.kudariIconShape
import com.kudari.app.ui.theme.isRallyUi
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import com.kudari.app.ui.components.ChamferedShape
import com.kudari.app.ui.components.RallyCaption
import com.kudari.app.ui.components.RallyGMeter
import com.kudari.app.ui.components.RallyLiveryStripes
import com.kudari.app.ui.components.RallyPrimaryButton
import com.kudari.app.ui.theme.RallyLabelStyle
import com.kudari.app.ui.theme.RallyNumberStyle
import com.kudari.app.ui.viewmodel.PlannerField
import com.kudari.app.ui.components.SavedPlacesSidebar
import com.kudari.app.ui.components.SwipeRightToDismiss
import com.kudari.app.ui.components.RoutePlannerBox
import com.kudari.app.ui.components.RouteChoicesSection
import com.kudari.app.ui.components.RecentPlacesPopup
import com.kudari.app.data.SavedPlacesStore
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddAlert
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Directions
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Hotel
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LocalHospital
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.NearMe
import androidx.compose.material.icons.rounded.Park
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.kudari.app.R
import com.kudari.app.data.GpsTelemetryManager
import com.kudari.app.data.MapTileCache
import com.kudari.app.model.DestinationSuggestion
import com.kudari.app.model.DriveTrip
import com.kudari.app.model.GeoPointData
import com.kudari.app.navigation.formatStageTime
import com.kudari.app.model.MapPoiItem
import com.kudari.app.model.MapStyle
import com.kudari.app.model.PoiCategory
import com.kudari.app.model.RecordingState
import com.kudari.app.model.RoadReportType
import com.kudari.app.model.RouteLineColor
import com.kudari.app.model.RouteLineStyle
import com.kudari.app.model.UnitFormatter
import com.kudari.app.ui.components.InteractiveRouteMap
import com.kudari.app.ui.components.MapCameraState
import com.kudari.app.ui.components.MapLayersPanel
import com.kudari.app.ui.components.PoiCategoryBadge
import com.kudari.app.ui.components.hint
import com.kudari.app.ui.components.icon
import com.kudari.app.ui.components.SpeedLimitAlertSheet
import com.kudari.app.ui.components.PaceNoteBanner
import com.kudari.app.ui.theme.HyperMint
import com.kudari.app.ui.theme.InkPrimary
import com.kudari.app.ui.theme.SignalCrimson
import com.kudari.app.ui.theme.SolarAmber
import com.kudari.app.ui.theme.TelemetryNumberStyle
import com.kudari.app.ui.viewmodel.KudariViewModel
import com.kudari.app.ui.viewmodel.DriveSessionUiState
import kotlinx.coroutines.launch

// Search bar, suggestions, waypoint card and map tool buttons for the drive map. Split out of DriveMapScreen.kt.

@Composable
internal fun ShadcnSearchBar(
    query: String,
    hasSelectedDestination: Boolean,
    hasSuggestions: Boolean,
    isSearching: Boolean,
    onQueryChange: (String) -> Unit,
    onSearchAction: () -> Unit,
    onClear: () -> Unit,
    onFocusChange: (Boolean) -> Unit = {},
    onOpenDirections: (() -> Unit)? = null,
    onSpeak: (() -> Unit)? = null
) {
    Surface(
        shape = kudariShape(10.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
        border = BorderStroke(
            width = 1.dp,
            color = if (hasSuggestions || hasSelectedDestination) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        ),
        shadowElevation = kudariShadow(3.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 46.dp)
                .padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = if (hasSelectedDestination) Icons.Rounded.Directions else Icons.Rounded.Search,
                contentDescription = stringResource(R.string.cd_search_destination),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = stringResource(R.string.map_search_placeholder),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                // Text lives in local state so every keystroke shows instantly; the view model
                // only hears about it (and searches) in the background.
                var fieldValue by remember { mutableStateOf(TextFieldValue(query, TextRange(query.length))) }
                LaunchedEffect(query) {
                    if (query != fieldValue.text) fieldValue = TextFieldValue(query, TextRange(query.length))
                }
                BasicTextField(
                    value = fieldValue,
                    onValueChange = { updated ->
                        val changed = updated.text != fieldValue.text
                        fieldValue = updated
                        if (changed) onQueryChange(updated.text)
                    },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearchAction() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { onFocusChange(it.isFocused) }
                        .testTag("map_destination_search_input")
                )
            }
            if (isSearching) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .size(16.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            if (onSpeak != null && query.isEmpty() && !hasSelectedDestination) {
                IconButton(
                    onClick = onSpeak,
                    modifier = Modifier
                        .size(38.dp)
                        .testTag("voice_search_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = "Search by voice",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            if (onOpenDirections != null) {
                IconButton(
                    onClick = onOpenDirections,
                    modifier = Modifier
                        .size(38.dp)
                        .testTag("open_route_planner_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Directions,
                        contentDescription = "Directions with a custom start",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            if (query.isNotEmpty() || hasSelectedDestination) {
                IconButton(
                    onClick = onClear,
                    modifier = Modifier
                        .size(38.dp)
                        .testTag("map_clear_destination_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.cd_clear_destination),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun ShadcnSuggestionsCard(
    suggestions: List<DestinationSuggestion>,
    hasLiveLocation: Boolean,
    useMetric: Boolean,
    maxHeight: Dp,
    isFavorite: (DestinationSuggestion) -> Boolean = { false },
    onToggleFavorite: ((DestinationSuggestion) -> Unit)? = null,
    onSelect: (DestinationSuggestion) -> Unit,
    onClose: () -> Unit
) {
    Surface(
        shape = kudariShape(10.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = kudariShadow(6.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight)
            .testTag("map_destination_suggestions_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 4.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.NearMe,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = if (hasLiveLocation) "CLOSEST NEAR YOU" else "NEARBY MATCHES",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Text(
                    text = "Close",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .clickable(onClick = onClose)
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                )
            }

            suggestions.forEachIndexed { idx, suggestion ->
                if (idx > 0) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                        modifier = Modifier.padding(horizontal = 12.dp)
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(suggestion) }
                        .padding(horizontal = 12.dp, vertical = 9.dp)
                        .testTag("map_destination_suggestion_$idx"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LocationOn,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = suggestion.title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val subLine = listOfNotNull(
                            suggestion.shortName.takeIf { it != suggestion.title },
                            suggestion.category,
                            suggestion.displayName.takeIf { it != suggestion.shortName }
                        ).joinToString(" • ")
                        if (subLine.isNotBlank()) {
                            Text(
                                text = subLine,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    suggestion.distanceMeters?.let { distMeters ->
                        Surface(
                            shape = kudariShape(6.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Text(
                                text = UnitFormatter.formatDistance(distMeters, useMetric),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                            )
                        }
                    }
                    if (onToggleFavorite != null) {
                        val fav = isFavorite(suggestion)
                        IconButton(
                            onClick = { onToggleFavorite(suggestion) },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = if (fav) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                contentDescription = if (fav) "Remove from favorites" else "Add to favorites",
                                tint = if (fav) Color(0xFFFFC21A) else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun TappedWaypointCard(
    poi: MapPoiItem,
    currentLocation: com.kudari.app.model.GeoPointData?,
    isDarkTheme: Boolean,
    useMetric: Boolean,
    onRoute: (Double?) -> Unit,
    onClose: () -> Unit
) {
    val poiPinColor = if (isDarkTheme) poi.category.pinColorDark else poi.category.pinColorLight
    val distMeters = currentLocation?.let { loc ->
        GpsTelemetryManager.haversineMeters(loc.lat, loc.lng, poi.lat, poi.lng)
    }

    Surface(
        shape = kudariShape(10.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = kudariShadow(4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("tapped_poi_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PoiCategoryBadge(category = poi.category, isDarkTheme = isDarkTheme, size = 32.dp)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = poi.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = buildString {
                        append(poi.category.displayName)
                        if (distMeters != null) {
                            append(" • ")
                            append(UnitFormatter.formatDistance(distMeters, useMetric))
                        }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Button(
                onClick = { onRoute(distMeters) },
                shape = kudariShape(8.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                modifier = Modifier
                    .height(36.dp)
                    .testTag("tapped_poi_route_button")
            ) {
                Text("Route", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            }
            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .size(36.dp)
                    .testTag("tapped_poi_close_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Close rally waypoint card",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

/**
 * True when the single map location button should show the compass (reset to north) instead of
 * the recenter icon. That is only in the regular, north-up map when it has been twisted away from
 * north. In the behind-the-car driving view the map turns with the car on purpose, so the button
 * always recenters there (a north-up tap would just be undone by the heading-up follow).
 */
internal fun locateButtonShowsCompass(headingUpFollow: Boolean, bearingDeg: Double): Boolean =
    !headingUpFollow && bearingDeg in 0.5..359.5

/**
 * One button for both recenter and reorient. While the north-up map is rotated it shows a compass
 * whose needle points north, and tapping it spins the map back to north-up. Otherwise it shows the
 * recenter icon (filled while the map is following the car), and tapping it picks the car back up
 * (behind the car, heading up, in the driving view).
 */
@Composable
internal fun MapLocateButton(
    cameraState: MapCameraState,
    following: Boolean,
    headingUpFollow: Boolean,
    size: Dp,
    onRecenter: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bearing = cameraState.bearingDeg
    if (!locateButtonShowsCompass(headingUpFollow, bearing)) {
        ShadcnMapIconButton(
            icon = Icons.Rounded.MyLocation,
            contentDescription = stringResource(R.string.cd_recenter_gps),
            highlighted = following,
            size = size,
            testTag = "recenter_gps_button",
            onClick = onRecenter,
            modifier = modifier
        )
        return
    }
    val scope = rememberCoroutineScope()
    Surface(
        onClick = {
            scope.launch {
                val start = cameraState.bearingDeg
                // Spin the short way round.
                val target = if (start > 180.0) 360.0 else 0.0
                val anim = Animatable(start.toFloat())
                anim.animateTo(target.toFloat(), tween(durationMillis = 380)) {
                    cameraState.bearingDeg = (value.toDouble() % 360.0 + 360.0) % 360.0
                }
                cameraState.bearingDeg = 0.0
            }
        },
        shape = kudariIconShape(),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = kudariShadow(3.dp),
        modifier = modifier
            .size(size)
            .testTag("map_compass_button")
            .semantics { contentDescription = "Reset map to north" }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Rounded.Navigation,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .size(22.dp)
                    .rotate(-bearing.toFloat())
            )
        }
    }
}

/** "3D" / "2D" switch for the map camera, styled like the other map tool buttons. */
@Composable
internal fun MapViewModeButton(
    is3d: Boolean,
    size: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = kudariIconShape(),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = kudariShadow(3.dp),
        modifier = modifier
            .size(size)
            .testTag("map_view_mode_button")
            .semantics {
                contentDescription = if (is3d) "Switch to 2D map" else "Switch to 3D map"
            }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                // Shows the view you switch to, like most map apps.
                text = if (is3d) "2D" else "3D",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
internal fun ShadcnMapIconButton(
    icon: ImageVector,
    contentDescription: String,
    highlighted: Boolean,
    size: Dp,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = kudariIconShape(),
        color = if (highlighted) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (highlighted) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        ),
        shadowElevation = kudariShadow(3.dp),
        modifier = modifier
            .size(size)
            .testTag(testTag)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (highlighted) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

/**
 * Eases a live telemetry readout from its previous value to the new one over roughly one GPS interval,
 * so speed counts 41 -> 42 -> 43 continuously instead of jumping once per fix.
 */
@Composable
internal fun rememberSmoothedTelemetry(target: Double, durationMs: Int = 900): Double {
    val animated by animateFloatAsState(
        targetValue = target.toFloat(),
        animationSpec = tween(durationMillis = durationMs, easing = LinearEasing),
        label = "smoothedTelemetry"
    )
    return animated.toDouble()
}

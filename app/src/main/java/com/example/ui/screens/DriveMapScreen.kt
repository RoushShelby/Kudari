package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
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
import androidx.compose.material.icons.rounded.MyLocation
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
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.R
import com.example.data.GpsTelemetryManager
import com.example.data.MapTileCache
import com.example.model.DestinationSuggestion
import com.example.model.DriveTrip
import com.example.model.MapPoiItem
import com.example.model.MapStyle
import com.example.model.PoiCategory
import com.example.model.RecordingState
import com.example.model.RoadReportType
import com.example.model.RouteLineColor
import com.example.model.RouteLineStyle
import com.example.model.UnitFormatter
import com.example.ui.components.InteractiveRouteMap
import com.example.ui.components.MapCameraState
import com.example.ui.components.MapStyleCustomizationSheet
import com.example.ui.theme.HyperMint
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.SolarAmber
import com.example.ui.theme.TelemetryNumberStyle
import com.example.ui.viewmodel.DrivePulseViewModel
import com.example.ui.viewmodel.DriveSessionUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DriveMapScreen(
    session: DriveSessionUiState,
    tileCache: MapTileCache,
    viewModel: DrivePulseViewModel,
    isDarkThemeActive: Boolean,
    onRequestLocationPermission: () -> Unit,
    onOpenTrafficTab: () -> Unit,
    onInspectSavedTrip: (DriveTrip) -> Unit,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    var followGps by remember { mutableStateOf(true) }
    val cameraState = remember {
        MapCameraState(
            initialLat = session.currentLocation?.lat ?: 37.7749,
            initialLng = session.currentLocation?.lng ?: -122.4194,
            initialZoom = 15.5
        )
    }
    var recenterNonce by remember { mutableIntStateOf(0) }
    var showCustomizeSheet by remember { mutableStateOf(false) }
    var showReportSheet by remember { mutableStateOf(false) }
    var reportNote by remember { mutableStateOf("") }
    var tappedPoi by remember { mutableStateOf<MapPoiItem?>(null) }

    val mapStyle = MapStyle.fromKey(session.preferences.mapStyle)
    val lineStyle = RouteLineStyle.fromKey(session.preferences.lineStyle)
    val lineColor = RouteLineColor.fromKey(session.preferences.lineColorKey)
    val useMetric = session.preferences.useMetricUnits

    Box(modifier = modifier.fillMaxSize()) {
        // 1. Full-bleed Interactive Slippy Tile Map with Interchangeable Route Line & POIs
        InteractiveRouteMap(
            cameraState = cameraState,
            mapStyle = mapStyle,
            isDarkTheme = isDarkThemeActive,
            lineStyle = lineStyle,
            lineColor = lineColor,
            lineWidthDp = session.preferences.lineWidthDp.toFloat(),
            currentLocation = session.currentLocation,
            trackedPath = session.trackedPath,
            activeSpeedLimitMph = session.activeSpeedLimitMph,
            routeOptions = session.routeOptions,
            selectedRouteIndex = session.selectedRouteIndex,
            selectedDestination = session.selectedDestination,
            roadReports = session.roadReports,
            osmMarkers = session.osmMarkers,
            nearbyPois = session.nearbyPois,
            followGps = followGps,
            recenterNonce = recenterNonce,
            tileCache = tileCache,
            onUserPan = { followGps = false },
            onPoiTapped = { poi ->
                tappedPoi = poi
                focusManager.clearFocus()
                keyboardController?.hide()
            },
            modifier = Modifier.fillMaxSize()
        )

        // 2. Top Floating Nearby-First Destination Search Bar + Speed Warning Banner
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .zIndex(2f)
                .fillMaxWidth()
                .widthIn(max = 640.dp)
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Floating Destination Search Bar (prioritizes nearby matching places as you type)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
                border = BorderStroke(
                    width = 1.dp,
                    color = if (session.destinationSuggestions.isNotEmpty() || session.selectedDestination != null) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    }
                ),
                shadowElevation = 5.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .padding(start = 14.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = if (session.selectedDestination != null) {
                            Icons.Rounded.Directions
                        } else {
                            Icons.Rounded.Search
                        },
                        contentDescription = stringResource(R.string.cd_search_destination),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (session.destinationQuery.isEmpty()) {
                            Text(
                                text = stringResource(R.string.map_search_placeholder),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = session.destinationQuery,
                            onValueChange = { typed ->
                                viewModel.onDestinationQueryChanged(
                                    query = typed,
                                    fallbackLat = cameraState.centerLat,
                                    fallbackLng = cameraState.centerLng
                                )
                            },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                color = MaterialTheme.colorScheme.onSurface
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = {
                                    viewModel.searchDestinations(
                                        fallbackLat = cameraState.centerLat,
                                        fallbackLng = cameraState.centerLng
                                    )
                                    keyboardController?.hide()
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("map_destination_search_input")
                        )
                    }
                    if (session.searchingDestinations) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .padding(end = 6.dp)
                                .size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (session.destinationQuery.isNotEmpty() || session.selectedDestination != null) {
                        IconButton(
                            onClick = {
                                viewModel.clearDestinationRoute()
                                focusManager.clearFocus()
                                keyboardController?.hide()
                            },
                            modifier = Modifier.testTag("map_clear_destination_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.cd_clear_destination),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            // Live Nearby-First Destination Suggestions Dropdown
            if (session.destinationSuggestions.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shadowElevation = 8.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp)
                        .testTag("map_destination_suggestions_card")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 6.dp),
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
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = if (session.currentLocation != null) {
                                        "CLOSEST MATCHES NEAR YOU"
                                    } else {
                                        "NEARBY MAP AREA MATCHES"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Text(
                                text = "Close",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .clickable {
                                        viewModel.dismissDestinationSuggestions()
                                        focusManager.clearFocus()
                                        keyboardController?.hide()
                                    }
                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                            )
                        }

                        session.destinationSuggestions.forEachIndexed { idx, suggestion ->
                            if (idx > 0) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                    modifier = Modifier.padding(horizontal = 14.dp)
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        viewModel.selectDestination(suggestion)
                                        focusManager.clearFocus()
                                        keyboardController?.hide()
                                        if (session.currentLocation == null) {
                                            followGps = false
                                            cameraState.snapTo(suggestion.lat, suggestion.lng)
                                        }
                                    }
                                    .padding(horizontal = 14.dp, vertical = 10.dp)
                                    .testTag("map_destination_suggestion_$idx"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.LocationOn,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = suggestion.shortName,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val subLine = listOfNotNull(
                                        suggestion.category,
                                        suggestion.displayName.takeIf { it != suggestion.shortName }
                                    ).joinToString(" • ")
                                    if (subLine.isNotBlank()) {
                                        Text(
                                            text = subLine,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                suggestion.distanceMeters?.let { distMeters ->
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant
                                    ) {
                                        Text(
                                            text = UnitFormatter.formatDistance(distMeters, useMetric),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Compact Active Destination Route Summary Pill (when a destination is selected)
            val activeDest = session.selectedDestination
            val activeRoute = session.routeOptions.getOrNull(session.selectedRouteIndex)
                ?: session.routeOptions.firstOrNull()
            if (activeDest != null && session.destinationSuggestions.isEmpty()) {
                Surface(
                    onClick = onOpenTrafficTab,
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shadowElevation = 4.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("active_destination_route_pill")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "To ${activeDest.shortName}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = when {
                                    session.trafficLoading -> "Calculating best route..."
                                    activeRoute != null -> "${UnitFormatter.formatEta(activeRoute.durationSeconds)} • ${
                                        UnitFormatter.formatDistance(activeRoute.distanceMeters, useMetric)
                                    } • ${activeRoute.congestionLevel.label}"
                                    session.trafficError != null -> session.trafficError
                                    else -> "Route pinned on map"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (activeRoute != null) HyperMint else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = "Routes",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(start = 10.dp)
                        )
                    }
                }
            }

            // Floating Tapped Rally Waypoint Card with One-Tap Stage Routing
            val selectedPoi = tappedPoi
            if (selectedPoi != null && session.destinationSuggestions.isEmpty()) {
                val poiPinColor = if (isDarkThemeActive) {
                    selectedPoi.category.pinColorDark
                } else {
                    selectedPoi.category.pinColorLight
                }
                val poiIcon = when (selectedPoi.category) {
                    PoiCategory.FOOD_DRINK -> Icons.Rounded.Restaurant
                    PoiCategory.AUTO_PARTS -> Icons.Rounded.Build
                    PoiCategory.SHOPPING -> Icons.Rounded.ShoppingBag
                    PoiCategory.HEALTH -> Icons.Rounded.LocalHospital
                    PoiCategory.LODGING -> Icons.Rounded.Hotel
                    PoiCategory.OUTDOORS -> Icons.Rounded.Park
                    PoiCategory.CIVIC -> Icons.Rounded.Flag
                }
                val distMeters = session.currentLocation?.let { loc ->
                    GpsTelemetryManager.haversineMeters(loc.lat, loc.lng, selectedPoi.lat, selectedPoi.lng)
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
                    border = BorderStroke(1.2.dp, poiPinColor.copy(alpha = 0.65f)),
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tapped_poi_card")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Rotated Rally Checkpoint Diamond Badge
                        Box(
                            modifier = Modifier.size(38.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .rotate(45f)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(poiPinColor)
                                    .border(1.5.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(4.dp))
                            )
                            Icon(
                                imageVector = poiIcon,
                                contentDescription = selectedPoi.category.displayName,
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(4.dp),
                                    color = poiPinColor.copy(alpha = 0.16f),
                                    border = BorderStroke(0.75.dp, poiPinColor.copy(alpha = 0.55f))
                                ) {
                                    Text(
                                        text = selectedPoi.category.rallyCode,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = poiPinColor,
                                        fontWeight = FontWeight.ExtraBold,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                    )
                                }
                                Text(
                                    text = selectedPoi.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            val detailText = buildString {
                                append(selectedPoi.category.displayName)
                                if (distMeters != null) {
                                    append(" • ")
                                    append(UnitFormatter.formatDistance(distMeters, useMetric))
                                }
                            }
                            Text(
                                text = detailText,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Button(
                            onClick = {
                                viewModel.selectDestination(
                                    DestinationSuggestion(
                                        displayName = selectedPoi.name,
                                        shortName = selectedPoi.name,
                                        lat = selectedPoi.lat,
                                        lng = selectedPoi.lng,
                                        distanceMeters = distMeters,
                                        category = selectedPoi.category.displayName
                                    )
                                )
                                tappedPoi = null
                            },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .heightIn(min = 40.dp)
                                .testTag("tapped_poi_route_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Flag,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Route",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        IconButton(
                            onClick = { tappedPoi = null },
                            modifier = Modifier.testTag("tapped_poi_close_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Close rally waypoint card",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            // High-Visibility Speed Limit Violation Safety Warning Banner
            AnimatedVisibility(
                visible = session.speedViolationActive,
                enter = slideInVertically() + fadeIn(),
                exit = slideOutVertically() + fadeOut()
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = SignalCrimson,
                    border = BorderStroke(2.dp, Color.White.copy(alpha = 0.75f)),
                    shadowElevation = 10.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("speed_violation_warning_banner")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Warning,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(26.dp)
                            )
                            Column {
                                Text(
                                    text = stringResource(R.string.speed_warning_banner),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color.White,
                                    fontWeight = FontWeight.ExtraBold
                                )
                                Text(
                                    text = "Slow down • Limit ${
                                        UnitFormatter.formatSpeedInt(session.activeSpeedLimitMph.toDouble(), useMetric)
                                    } ${UnitFormatter.speedUnit(useMetric)}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color.White.copy(alpha = 0.92f)
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color.Black.copy(alpha = 0.28f)
                        ) {
                            Text(
                                text = "+${
                                    UnitFormatter.formatSpeedInt(session.excessSpeedMph, useMetric)
                                } ${UnitFormatter.speedUnit(useMetric)}",
                                style = TelemetryNumberStyle.copy(fontSize = 18.sp),
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }

            // Location Permission Prompt Banner (when not granted)
            if (!session.hasLocationPermission) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
                    border = BorderStroke(1.dp, SolarAmber.copy(alpha = 0.65f)),
                    shadowElevation = 6.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.gps_permission_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = SolarAmber
                        )
                        Text(
                            text = stringResource(R.string.gps_permission_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = onRequestLocationPermission,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier.testTag("grant_gps_permission_button")
                        ) {
                            Text(
                                text = stringResource(R.string.gps_permission_grant),
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // Post-save quick jump banner to inspect stats & speeding graphs
            val savedTrip = session.lastSavedTrip
            if (savedTrip != null) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
                    border = BorderStroke(1.dp, HyperMint),
                    shadowElevation = 6.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Trip Saved!",
                                style = MaterialTheme.typography.titleMedium,
                                color = HyperMint
                            )
                            Text(
                                text = "${UnitFormatter.formatDistance(savedTrip.distanceMeters, useMetric)} • Max ${
                                    UnitFormatter.formatSpeedDecimal(savedTrip.maxSpeedMph, useMetric)
                                }",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        TextButton(
                            onClick = {
                                viewModel.clearLastSavedTripNotice()
                                onInspectSavedTrip(savedTrip)
                            },
                            modifier = Modifier.testTag("view_saved_trip_stats_button")
                        ) {
                            Text("View Graphs", color = HyperMint, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // 3. Floating Right-Side Map Controls
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            MapControlFab(
                icon = Icons.Rounded.AddAlert,
                contentDescription = "Report police, accident, or hazard",
                highlighted = false,
                testTag = "report_incident_fab",
                onClick = { showReportSheet = true }
            )
            MapControlFab(
                icon = Icons.Rounded.Layers,
                contentDescription = stringResource(R.string.cd_customize_layers),
                highlighted = true,
                testTag = "customize_map_line_button",
                onClick = { showCustomizeSheet = true }
            )
            MapControlFab(
                icon = Icons.Rounded.MyLocation,
                contentDescription = stringResource(R.string.cd_recenter_gps),
                highlighted = followGps,
                testTag = "recenter_gps_button",
                onClick = {
                    followGps = true
                    recenterNonce += 1
                }
            )
            MapControlFab(
                icon = Icons.Rounded.Add,
                contentDescription = stringResource(R.string.cd_zoom_in),
                highlighted = false,
                testTag = "zoom_in_button",
                onClick = { cameraState.zoomBy(1.0) }
            )
            MapControlFab(
                icon = Icons.Rounded.Remove,
                contentDescription = stringResource(R.string.cd_zoom_out),
                highlighted = false,
                testTag = "zoom_out_button",
                onClick = { cameraState.zoomBy(-1.0) }
            )
        }

        // 4. Bottom-Anchored OSM Attribution + Cockpit Telemetry & Drive Controls HUD
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .widthIn(max = 620.dp)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Mandatory OpenStreetMap ODbL map data attribution visibly displayed on the map canvas
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.84f),
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                modifier = Modifier.testTag("osm_attribution_badge")
            ) {
                Text(
                    text = if (mapStyle == MapStyle.SATELLITE) {
                        "Imagery © Esri • Data © OpenStreetMap contributors"
                    } else {
                        "© OpenStreetMap contributors"
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }

            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
                border = BorderStroke(
                    width = 1.dp,
                    color = if (session.speedViolationActive) SignalCrimson else MaterialTheme.colorScheme.outlineVariant
                ),
                shadowElevation = 8.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Hero Speedometer + Road Speed Limit Sign + Live Accel/Avg Strip
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    // Digital Speedometer
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = UnitFormatter.formatSpeedInt(session.currentSpeedMph, useMetric),
                            style = TelemetryNumberStyle.copy(fontSize = 46.sp, lineHeight = 46.sp),
                            color = if (session.speedViolationActive) SignalCrimson else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.testTag("live_speed_readout")
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Column(modifier = Modifier.padding(bottom = 6.dp)) {
                            Text(
                                text = UnitFormatter.speedUnit(useMetric).uppercase(),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (session.speedViolationActive) SignalCrimson else MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "AVG ${UnitFormatter.formatSpeedInt(session.avgSpeedMph, useMetric)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Active Speed Limit Road Sign (tappable to customize/override)
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color.White,
                        border = BorderStroke(
                            width = 2.5.dp,
                            color = if (session.speedViolationActive) SignalCrimson else InkPrimary
                        ),
                        modifier = Modifier
                            .clickable { showCustomizeSheet = true }
                            .testTag("speed_limit_sign")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "LIMIT",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                                color = InkPrimary,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = UnitFormatter.formatSpeedInt(session.activeSpeedLimitMph.toDouble(), useMetric),
                                style = TelemetryNumberStyle.copy(fontSize = 20.sp),
                                color = if (session.speedViolationActive) SignalCrimson else InkPrimary
                            )
                        }
                    }

                    // Acceleration Telemetry Block
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "AVG ACCEL",
                            style = MaterialTheme.typography.labelSmall,
                            color = SolarAmber
                        )
                        Text(
                            text = UnitFormatter.formatAccel(session.avgAccelMs2),
                            style = TelemetryNumberStyle.copy(fontSize = 18.sp),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.testTag("avg_accel_readout")
                        )
                        Text(
                            text = "Live ${UnitFormatter.formatAccel(session.currentAccelMs2)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Compact Live Trip Metrics Strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    HudStatCell(
                        label = "DISTANCE",
                        value = UnitFormatter.formatDistance(session.distanceMeters, useMetric)
                    )
                    HudStatCell(
                        label = "ELAPSED",
                        value = UnitFormatter.formatDuration(session.elapsedSeconds)
                    )
                    HudStatCell(
                        label = "MAX SPEED",
                        value = "${UnitFormatter.formatSpeedInt(session.maxSpeedMph, useMetric)} ${UnitFormatter.speedUnit(useMetric)}"
                    )
                    HudStatCell(
                        label = "ALERTS",
                        value = "${session.violationCount}",
                        valueColor = if (session.violationCount > 0) SignalCrimson else HyperMint
                    )
                }

                // Primary Drive Recording Controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    when (session.recordingState) {
                        RecordingState.IDLE -> {
                            Button(
                                onClick = {
                                    if (!session.hasLocationPermission) {
                                        onRequestLocationPermission()
                                    } else {
                                        viewModel.startDrive()
                                    }
                                },
                                enabled = !session.savingTrip,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("start_drive_button")
                            ) {
                                if (session.savingTrip) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Saving Trip...", fontWeight = FontWeight.Bold)
                                } else {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.action_start_drive),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            OutlinedButton(
                                onClick = { showCustomizeSheet = true },
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("open_style_studio_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Layers,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Style", color = MaterialTheme.colorScheme.onSurface)
                            }
                        }

                        RecordingState.RECORDING, RecordingState.PAUSED -> {
                            OutlinedButton(
                                onClick = {
                                    if (session.recordingState == RecordingState.RECORDING) {
                                        viewModel.pauseDrive()
                                    } else {
                                        viewModel.resumeDrive()
                                    }
                                },
                                shape = RoundedCornerShape(16.dp),
                                border = BorderStroke(1.dp, SolarAmber),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp)
                                    .testTag("pause_resume_drive_button")
                            ) {
                                Icon(
                                    imageVector = if (session.recordingState == RecordingState.RECORDING) {
                                        Icons.Rounded.Pause
                                    } else {
                                        Icons.Rounded.PlayArrow
                                    },
                                    contentDescription = null,
                                    tint = SolarAmber
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (session.recordingState == RecordingState.RECORDING) {
                                        stringResource(R.string.action_pause_drive)
                                    } else {
                                        stringResource(R.string.action_resume_drive)
                                    },
                                    color = SolarAmber,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Button(
                                onClick = { viewModel.stopAndSaveDrive() },
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = SignalCrimson,
                                    contentColor = Color.White
                                ),
                                modifier = Modifier
                                    .weight(1.2f)
                                    .height(50.dp)
                                    .testTag("stop_save_drive_button")
                            ) {
                                Icon(Icons.Rounded.Stop, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.action_stop_save),
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
            }
        }
    }

    if (showCustomizeSheet) {
        MapStyleCustomizationSheet(
            preferences = session.preferences,
            manualSpeedLimitOverride = session.manualSpeedLimitOverride,
            activeSpeedLimitMph = session.activeSpeedLimitMph,
            onDismiss = { showCustomizeSheet = false },
            onSelectMapStyle = { style ->
                viewModel.updatePreferences { it.copy(mapStyle = style.name) }
            },
            onSelectLineStyle = { style ->
                viewModel.updatePreferences { it.copy(lineStyle = style.name) }
            },
            onSelectLineColor = { color ->
                viewModel.updatePreferences { it.copy(lineColorKey = color.name) }
            },
            onLineWidthChanged = { width ->
                viewModel.updatePreferences { it.copy(lineWidthDp = width) }
            },
            onUnitsChanged = { metric ->
                viewModel.updatePreferences { it.copy(useMetricUnits = metric) }
            },
            onVibrationChanged = { vib ->
                viewModel.updatePreferences { it.copy(vibrationAlertEnabled = vib) }
            },
            onSelectManualSpeedLimit = { limit ->
                viewModel.setManualSpeedLimit(limit)
            }
        )
    }

    if (showReportSheet) {
        ModalBottomSheet(
            onDismissRequest = { showReportSheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Column {
                    Text(
                        text = "LIVE COMMUNITY ROAD REPORT",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Drop a Marker at Your GPS Location",
                        style = MaterialTheme.typography.headlineSmall
                    )
                }

                OutlinedTextField(
                    value = reportNote,
                    onValueChange = { reportNote = it.take(140) },
                    label = { Text("Optional note (e.g. Right lane blocked)") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    RoadReportType.entries.forEach { type ->
                        Surface(
                            onClick = {
                                viewModel.submitRoadReport(type, reportNote)
                                reportNote = ""
                                showReportSheet = false
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = type.color.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, type.color.copy(alpha = 0.7f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("quick_report_${type.name.lowercase()}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Report ${type.displayName}",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = type.color
                                ) {
                                    Text(
                                        text = type.shortBadge,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MapControlFab(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    highlighted: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    FilledTonalIconButton(
        onClick = onClick,
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = if (highlighted) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)
            },
            contentColor = if (highlighted) {
                MaterialTheme.colorScheme.onPrimary
            } else {
                MaterialTheme.colorScheme.onSurface
            }
        ),
        modifier = Modifier
            .size(48.dp)
            .border(
                width = 1.dp,
                color = if (highlighted) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.outlineVariant
                },
                shape = CircleShape
            )
            .testTag(testTag)
    ) {
        Icon(imageVector = icon, contentDescription = contentDescription)
    }
}

@Composable
private fun HudStatCell(
    label: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurface
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = TelemetryNumberStyle.copy(fontSize = 13.sp),
            color = valueColor
        )
    }
}

package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddAlert
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MoneyOff
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.Traffic
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.GpsTelemetryManager
import com.example.model.CongestionLevel
import com.example.model.MinuteUpdateItem
import com.example.model.OsmRoadMarker
import com.example.model.RoadReport
import com.example.model.RoadReportType
import com.example.model.RouteOption
import com.example.model.UnitFormatter
import com.example.ui.theme.HyperMint
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.SolarAmber
import com.example.ui.theme.TelemetryNumberStyle
import com.example.ui.viewmodel.DrivePulseViewModel
import com.example.ui.viewmodel.DriveSessionUiState

@Composable
fun TrafficRoutingScreen(
    session: DriveSessionUiState,
    viewModel: DrivePulseViewModel,
    onShowRouteOnMap: () -> Unit,
    modifier: Modifier = Modifier
) {
    val useMetric = session.preferences.useMetricUnits

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        val isLandscape = maxWidth > maxHeight && (maxWidth >= 560.dp || maxHeight < 500.dp)

        if (isLandscape) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Left Pane: Search, Quick Reports, Live Sync
                Column(
                    modifier = Modifier
                        .weight(0.45f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "OPENSTREETMAP • LIVE CROWDSOURCED TRAFFIC",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Routes & Road Alerts",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    DestinationSearchCard(
                        session = session,
                        viewModel = viewModel,
                        useMetric = useMetric
                    )

                    RouteOptionsToggleCard(session = session, viewModel = viewModel)

                    QuickRoadReportCard(viewModel = viewModel)

                    LiveSyncStatusStrip(session = session)

                    OpenMapFeedBanner()

                    Spacer(modifier = Modifier.height(6.dp))
                }

                // Right Pane: Route Options + Active Road Markers + Minute Updates
                LazyColumn(
                    modifier = Modifier
                        .weight(0.55f)
                        .fillMaxHeight(),
                    contentPadding = PaddingValues(bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (session.trafficLoading) {
                        item {
                            TrafficLoadingRow()
                        }
                    } else if (session.routeOptions.isNotEmpty()) {
                        item {
                            RoutesHeaderRow(session = session)
                        }
                        itemsIndexed(session.routeOptions, key = { _, opt -> opt.id }) { index, route ->
                            RouteOptionCard(
                                route = route,
                                selected = index == session.selectedRouteIndex,
                                useMetric = useMetric,
                                onSelect = { viewModel.selectRouteOption(index) },
                                onShowOnMap = {
                                    viewModel.selectRouteOption(index)
                                    onShowRouteOnMap()
                                }
                            )
                        }
                    }

                    if (session.roadReports.isNotEmpty() || session.osmMarkers.isNotEmpty()) {
                        item {
                            Text(
                                text = "Active Road Markers (${session.roadReports.size + session.osmMarkers.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        items(session.roadReports, key = { "rep_${it.id}" }) { report ->
                            LiveRoadReportCard(
                                report = report,
                                isOwner = report.reporterId == session.currentUserId,
                                originLat = session.currentLocation?.lat,
                                originLng = session.currentLocation?.lng,
                                useMetric = useMetric,
                                onConfirm = { viewModel.confirmRoadReport(report.id) },
                                onResolve = { viewModel.resolveRoadReport(report.id) }
                            )
                        }
                        items(session.osmMarkers.take(10), key = { it.id }) { marker ->
                            OsmMarkerCard(
                                marker = marker,
                                originLat = session.currentLocation?.lat,
                                originLng = session.currentLocation?.lng,
                                useMetric = useMetric
                            )
                        }
                    }

                    item {
                        Text(
                            text = "Every-Minute Live Updates",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    if (session.minuteUpdateHistory.isEmpty()) {
                        item { EmptyMinuteUpdatesCard() }
                    } else {
                        items(session.minuteUpdateHistory, key = { it.id }) { update ->
                            MinuteUpdateTimelineCard(update = update, useMetric = useMetric)
                        }
                    }
                }
            }
        } else {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter
            ) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 640.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "OPENSTREETMAP • PUBLIC CROWDSOURCED TRAFFIC",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Best Route & Live Road Alerts",
                                style = MaterialTheme.typography.headlineMedium
                            )
                        }
                    }

                    item {
                        DestinationSearchCard(
                            session = session,
                            viewModel = viewModel,
                            useMetric = useMetric
                        )
                    }

                    item {
                        RouteOptionsToggleCard(session = session, viewModel = viewModel)
                    }

                    item {
                        QuickRoadReportCard(viewModel = viewModel)
                    }

                    item {
                        LiveSyncStatusStrip(session = session)
                    }

                    if (session.trafficLoading) {
                        item { TrafficLoadingRow() }
                    } else if (session.routeOptions.isNotEmpty()) {
                        item { RoutesHeaderRow(session = session) }
                        itemsIndexed(session.routeOptions, key = { _, opt -> opt.id }) { index, route ->
                            RouteOptionCard(
                                route = route,
                                selected = index == session.selectedRouteIndex,
                                useMetric = useMetric,
                                onSelect = { viewModel.selectRouteOption(index) },
                                onShowOnMap = {
                                    viewModel.selectRouteOption(index)
                                    onShowRouteOnMap()
                                }
                            )
                        }
                    }

                    if (session.roadReports.isNotEmpty() || session.osmMarkers.isNotEmpty()) {
                        item {
                            Text(
                                text = "Active Road Markers (${session.roadReports.size + session.osmMarkers.size})",
                                style = MaterialTheme.typography.titleLarge
                            )
                        }

                        items(session.roadReports, key = { "rep_${it.id}" }) { report ->
                            LiveRoadReportCard(
                                report = report,
                                isOwner = report.reporterId == session.currentUserId,
                                originLat = session.currentLocation?.lat,
                                originLng = session.currentLocation?.lng,
                                useMetric = useMetric,
                                onConfirm = { viewModel.confirmRoadReport(report.id) },
                                onResolve = { viewModel.resolveRoadReport(report.id) }
                            )
                        }

                        items(session.osmMarkers.take(10), key = { it.id }) { marker ->
                            OsmMarkerCard(
                                marker = marker,
                                originLat = session.currentLocation?.lat,
                                originLng = session.currentLocation?.lng,
                                useMetric = useMetric
                            )
                        }
                    }

                    item {
                        OpenMapFeedBanner()
                    }

                    item {
                        Text(
                            text = "Every-Minute Live Updates",
                            style = MaterialTheme.typography.titleLarge
                        )
                    }

                    if (session.minuteUpdateHistory.isEmpty()) {
                        item { EmptyMinuteUpdatesCard() }
                    } else {
                        items(session.minuteUpdateHistory, key = { it.id }) { update ->
                            MinuteUpdateTimelineCard(update = update, useMetric = useMetric)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RouteOptionsToggleCard(
    session: DriveSessionUiState,
    viewModel: DrivePulseViewModel
) {
    val avoidTolls = session.preferences.avoidTolls
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.MoneyOff,
                contentDescription = null,
                tint = if (avoidTolls) HyperMint else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Avoid tolls",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                val activeRoute = session.routeOptions.getOrNull(session.selectedRouteIndex)
                Text(
                    text = if (avoidTolls && activeRoute?.tollAvoidanceUnavailable == true) {
                        "No toll-free route found, so this route may use tolls."
                    } else {
                        "Route around toll roads, bridges and tunnels."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = avoidTolls,
                onCheckedChange = { checked ->
                    viewModel.updatePreferences { it.copy(avoidTolls = checked) }
                },
                modifier = Modifier.testTag("avoid_tolls_switch")
            )
        }
    }
}

@Composable
private fun DestinationSearchCard(
    session: DriveSessionUiState,
    viewModel: DrivePulseViewModel,
    useMetric: Boolean
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = session.destinationQuery,
                onValueChange = { viewModel.onDestinationQueryChanged(it) },
                label = { Text("Enter destination address or landmark") },
                singleLine = true,
                leadingIcon = {
                    Icon(
                        Icons.Rounded.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                },
                trailingIcon = {
                    if (session.destinationQuery.isNotEmpty()) {
                        IconButton(onClick = { viewModel.clearDestinationRoute() }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear destination")
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { viewModel.searchDestinations() }),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("destination_search_input")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { viewModel.searchDestinations() },
                    enabled = !session.searchingDestinations && session.destinationQuery.trim().length >= 2,
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp)
                        .testTag("search_destination_button")
                ) {
                    if (session.searchingDestinations) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(Icons.Rounded.Traffic, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.action_find_route),
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                OutlinedButton(
                    onClick = { viewModel.triggerMinuteUpdate() },
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .height(46.dp)
                        .testTag("trigger_minute_update_now_button")
                ) {
                    Icon(
                        Icons.Rounded.Refresh,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Sync")
                }
            }

            if (session.destinationSuggestions.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    session.destinationSuggestions.forEach { suggestion ->
                        Surface(
                            onClick = { viewModel.selectDestination(suggestion) },
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.LocationOn,
                                    contentDescription = null,
                                    tint = SignalCrimson,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = suggestion.shortName,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = suggestion.displayName,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                suggestion.distanceMeters?.let { dist ->
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.surface,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                    ) {
                                        Text(
                                            text = UnitFormatter.formatDistance(dist, useMetric),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (session.trafficError != null) {
                Text(
                    text = session.trafficError,
                    style = MaterialTheme.typography.bodySmall,
                    color = SolarAmber
                )
            }
        }
    }
}

@Composable
private fun QuickRoadReportCard(viewModel: DrivePulseViewModel) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.AddAlert, contentDescription = null, tint = SolarAmber, modifier = Modifier.size(18.dp))
                Column {
                    Text(
                        text = "Drop Live Road Report",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Pin a shared marker at your GPS position",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RoadReportType.entries.forEach { type ->
                    Surface(
                        onClick = { viewModel.submitRoadReport(type, "") },
                        shape = RoundedCornerShape(8.dp),
                        color = type.color.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, type.color.copy(alpha = 0.55f)),
                        modifier = Modifier.testTag("traffic_report_${type.name.lowercase()}")
                    ) {
                        Text(
                            text = "+ ${type.displayName}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveSyncStatusStrip(session: DriveSessionUiState) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.NotificationsActive,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Column {
                    Text(
                        text = "1-Minute Live Sync",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Last check: ${session.lastTrafficRefreshLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Text(
                    text = "0:${session.secondsUntilNextUpdate.toString().padStart(2, '0')}",
                    style = TelemetryNumberStyle,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }
    }
}

@Composable
private fun OpenMapFeedBanner() {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        border = BorderStroke(1.dp, HyperMint.copy(alpha = 0.4f))
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = "OpenStreetMap + Crowdsourced Feed Active",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = HyperMint
            )
            Text(
                text = "Powered by OpenStreetMap tiles, Nominatim search, OSRM routing, Overpass road alerts, and shared driver reports.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun TrafficLoadingRow() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 18.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = "Evaluating live traffic routes & alerts...",
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
private fun RoutesHeaderRow(session: DriveSessionUiState) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "Best Driving Routes (${session.routeOptions.size})",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = session.routeOptions.first().sourceLabel,
            style = MaterialTheme.typography.labelSmall,
            color = HyperMint
        )
    }
}

@Composable
private fun EmptyMinuteUpdatesCard() {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.DirectionsCar,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp)
            )
            Text(
                text = "1-Minute Reports Appear Automatically",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "Start a live drive or select a destination. DrivePulse refreshes routes and road alerts every 60 seconds, or tap Sync.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun LiveRoadReportCard(
    report: RoadReport,
    isOwner: Boolean,
    originLat: Double?,
    originLng: Double?,
    useMetric: Boolean,
    onConfirm: () -> Unit,
    onResolve: () -> Unit
) {
    val type = RoadReportType.fromKey(report.reportType)
    val distLabel = if (originLat != null && originLng != null) {
        val m = GpsTelemetryManager.haversineMeters(originLat, originLng, report.lat, report.lng)
        "${UnitFormatter.formatDistance(m, useMetric)} away"
    } else {
        "Live GPS marker"
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, type.color.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = type.color
                    ) {
                        Text(
                            text = type.shortBadge,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = type.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "• $distLabel",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (report.note.isNotBlank()) {
                    Text(
                        text = report.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = "${report.confirmations} driver confirmation${if (report.confirmations == 1L) "" else "s"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onConfirm) {
                    Icon(
                        imageVector = Icons.Rounded.ThumbUp,
                        contentDescription = "Confirm report still there",
                        tint = HyperMint,
                        modifier = Modifier.size(18.dp)
                    )
                }
                if (isOwner) {
                    TextButton(onClick = onResolve) {
                        Text("Clear", color = SignalCrimson)
                    }
                }
            }
        }
    }
}

@Composable
private fun OsmMarkerCard(
    marker: OsmRoadMarker,
    originLat: Double?,
    originLng: Double?,
    useMetric: Boolean
) {
    val distLabel = if (originLat != null && originLng != null) {
        val m = GpsTelemetryManager.haversineMeters(originLat, originLng, marker.lat, marker.lng)
        UnitFormatter.formatDistance(m, useMetric)
    } else {
        "Nearby"
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Surface(shape = RoundedCornerShape(6.dp), color = marker.type.color) {
                    Text(
                        text = marker.type.shortBadge,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                Text(
                    text = marker.label,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = distLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun RouteOptionCard(
    route: RouteOption,
    selected: Boolean,
    useMetric: Boolean,
    onSelect: () -> Unit,
    onShowOnMap: () -> Unit
) {
    val flowColor = when (route.congestionLevel) {
        CongestionLevel.CLEAR -> HyperMint
        CongestionLevel.MODERATE -> SolarAmber
        CongestionLevel.HEAVY -> SignalCrimson
    }

    Surface(
        onClick = onSelect,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
        else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("route_option_${route.id}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    if (route.recommended) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = HyperMint.copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = "BEST",
                                style = MaterialTheme.typography.labelSmall,
                                color = HyperMint,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = route.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (selected) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "Selected route",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = UnitFormatter.formatEta(route.durationSeconds),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = flowColor
                    )
                    Text(
                        text = "${UnitFormatter.formatDistance(route.distanceMeters, useMetric)} • ${route.congestionLevel.label}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (route.trafficDelaySeconds >= 60L) {
                        Text(
                            text = "+${route.trafficDelaySeconds / 60L} min estimated delay",
                            style = MaterialTheme.typography.labelSmall,
                            color = flowColor
                        )
                    }
                }

                Button(
                    onClick = onShowOnMap,
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.height(40.dp)
                ) {
                    Icon(Icons.Rounded.Map, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("View Map", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun MinuteUpdateTimelineCard(
    update: MinuteUpdateItem,
    useMetric: Boolean
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "MINUTE #${update.minuteMark} REPORT",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = update.timeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = update.trafficStatus,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = update.bestRouteSummary,
                style = MaterialTheme.typography.bodySmall,
                color = HyperMint
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "+${UnitFormatter.formatDistance(update.distanceDeltaMeters, useMetric)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Avg ${UnitFormatter.formatSpeedDecimal(update.avgSpeedMph, useMetric)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "G ${UnitFormatter.formatGForce(update.avgAccelMs2)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = SolarAmber
                )
                Text(
                    text = "Alerts: ${update.violationsCount}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (update.violationsCount > 0) SignalCrimson else HyperMint
                )
            }
        }
    }
}

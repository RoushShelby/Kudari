package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddAlert
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Map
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

    Box(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "OPENSTREETMAP • PUBLIC CROWDSOURCED TRAFFIC",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Best Route & Live Road Alerts",
                        style = MaterialTheme.typography.headlineMedium
                    )
                }
            }

            // 1. Destination Search Box (Nominatim + OSRM Keyless)
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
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
                                Icon(Icons.Rounded.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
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
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("destination_search_input")
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = { viewModel.searchDestinations() },
                                enabled = !session.searchingDestinations && session.destinationQuery.trim().length >= 2,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("search_destination_button")
                            ) {
                                if (session.searchingDestinations) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(Icons.Rounded.Traffic, contentDescription = null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.action_find_route),
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            OutlinedButton(
                                onClick = { viewModel.triggerMinuteUpdate() },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("trigger_minute_update_now_button")
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Update")
                            }
                        }

                        if (session.destinationSuggestions.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                session.destinationSuggestions.forEach { suggestion ->
                                    Surface(
                                        onClick = { viewModel.selectDestination(suggestion) },
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.LocationOn,
                                                contentDescription = null,
                                                tint = SignalCrimson
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = suggestion.shortName,
                                                    style = MaterialTheme.typography.titleMedium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = suggestion.displayName,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            suggestion.distanceMeters?.let { dist ->
                                                Surface(
                                                    shape = RoundedCornerShape(8.dp),
                                                    color = MaterialTheme.colorScheme.surface
                                                ) {
                                                    Text(
                                                        text = UnitFormatter.formatDistance(dist, useMetric),
                                                        style = MaterialTheme.typography.labelSmall,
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

                        if (session.trafficError != null) {
                            Text(
                                text = session.trafficError,
                                style = MaterialTheme.typography.bodyMedium,
                                color = SolarAmber
                            )
                        }
                    }
                }
            }

            // 2. Quick 1-Tap Community Incident Reporting (Police, Accident, Jam, Hazard, Speed Cam)
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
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
                            Icon(Icons.Rounded.AddAlert, contentDescription = null, tint = SolarAmber)
                            Column {
                                Text(
                                    text = "Drop Live Road Report (Shared Map)",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = "Tap to pin a live marker at your GPS position — routes adjust automatically",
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
                                    shape = RoundedCornerShape(12.dp),
                                    color = type.color.copy(alpha = 0.18f),
                                    border = BorderStroke(1.dp, type.color.copy(alpha = 0.7f)),
                                    modifier = Modifier.testTag("traffic_report_${type.name.lowercase()}")
                                ) {
                                    Text(
                                        text = "+ ${type.displayName}",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 3. Independent OpenStreetMap + Public Crowdsourced Engine Status
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                    border = BorderStroke(1.dp, HyperMint.copy(alpha = 0.55f))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "OpenStreetMap + Public Crowdsourced Feed Active",
                            style = MaterialTheme.typography.titleMedium,
                            color = HyperMint
                        )
                        Text(
                            text = "Running 100% independently on OpenStreetMap tiles, Nominatim search, OSRM routing, Overpass public road hazards/cameras/police markers, and shared live driver reports.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 4. Live 1-Minute Auto-Update Status Strip
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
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
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Column {
                                Text(
                                    text = "1-Minute Live Sync Active",
                                    style = MaterialTheme.typography.titleMedium,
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
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Text(
                                text = "0:${session.secondsUntilNextUpdate.toString().padStart(2, '0')}",
                                style = TelemetryNumberStyle,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }

            // 5. Route Recommendations
            if (session.trafficLoading) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), color = MaterialTheme.colorScheme.primary)
                            Text("Evaluating live traffic routes & crowdsourced alerts...")
                        }
                    }
                }
            } else if (session.routeOptions.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Best Driving Routes (${session.routeOptions.size})",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = session.routeOptions.first().sourceLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = HyperMint
                        )
                    }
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

            // 6. Active Live Road Reports & OpenStreetMap Markers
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

            // 7. Every-Minute Live Updates Timeline
            item {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Every-Minute Live Updates",
                    style = MaterialTheme.typography.titleLarge
                )
            }

            if (session.minuteUpdateHistory.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DirectionsCar,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(32.dp)
                            )
                            Text(
                                text = "1-Minute Reports Appear Automatically",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "Start a live drive or pick a destination above. DrivePulse re-checks OpenStreetMap routes and public crowdsourced road reports every 60 seconds, or tap Update now.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(session.minuteUpdateHistory, key = { it.id }) { update ->
                    MinuteUpdateTimelineCard(update = update, useMetric = useMetric)
                }
            }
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
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, type.color.copy(alpha = 0.55f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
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
                        style = MaterialTheme.typography.titleMedium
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
                        style = MaterialTheme.typography.bodyMedium,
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
                        tint = HyperMint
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
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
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
                    style = MaterialTheme.typography.bodyMedium,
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
        shape = RoundedCornerShape(18.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("route_option_${route.id}")
    ) {
        Column(
            modifier = Modifier.padding(15.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (route.recommended) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = HyperMint.copy(alpha = 0.18f)
                        ) {
                            Text(
                                text = "BEST ROUTE",
                                style = MaterialTheme.typography.labelSmall,
                                color = HyperMint,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Text(
                        text = route.name,
                        style = MaterialTheme.typography.titleMedium
                    )
                }
                if (selected) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "Selected route",
                        tint = MaterialTheme.colorScheme.primary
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
                        style = MaterialTheme.typography.headlineSmall,
                        color = flowColor
                    )
                    Text(
                        text = "${UnitFormatter.formatDistance(route.distanceMeters, useMetric)} • ${route.congestionLevel.label}",
                        style = MaterialTheme.typography.bodyMedium,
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
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.height(44.dp)
                ) {
                    Icon(Icons.Rounded.Map, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("View Map", fontWeight = FontWeight.Bold)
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
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "MINUTE #${update.minuteMark} REPORT",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = update.timeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = update.trafficStatus,
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = update.bestRouteSummary,
                style = MaterialTheme.typography.bodyMedium,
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
                    text = "Accel ${UnitFormatter.formatAccel(update.avgAccelMs2)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = SolarAmber
                )
                Text(
                    text = "Violations: ${update.violationsCount}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (update.violationsCount > 0) SignalCrimson else HyperMint
                )
            }
        }
    }
}

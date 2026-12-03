package com.example.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.DriveTrip
import com.example.model.RouteLineColor
import com.example.model.RouteLineStyle
import com.example.model.UnitFormatter
import com.example.ui.components.AccelerationProfileGraph
import com.example.ui.components.RoutePreviewCanvas
import com.example.ui.components.SpeedComplianceDistribution
import com.example.ui.components.SpeedProfileGraph
import com.example.ui.theme.HyperMint
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.SolarAmber
import com.example.ui.theme.TelemetryNumberStyle
import com.example.ui.viewmodel.UiState
import com.google.firebase.Timestamp
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun TripStatsScreen(
    tripsState: UiState<List<DriveTrip>>,
    selectedTrip: DriveTrip?,
    useMetric: Boolean,
    storageModeLabel: String = "Local Device Storage",
    onSelectTrip: (DriveTrip) -> Unit,
    onClearSelectedTrip: () -> Unit,
    onRenameTrip: (String, String) -> Unit,
    onDeleteTrip: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (selectedTrip != null) {
        TripDetailScreen(
            trip = selectedTrip,
            useMetric = useMetric,
            onBack = onClearSelectedTrip,
            onRename = { newTitle -> onRenameTrip(selectedTrip.id, newTitle) },
            onDelete = {
                onDeleteTrip(selectedTrip.id)
                onClearSelectedTrip()
            },
            modifier = modifier
        )
        return
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        when (tripsState) {
            is UiState.Loading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
            }

            is UiState.Error -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.errorContainer
                    ) {
                        Text(
                            text = tripsState.message,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(18.dp)
                        )
                    }
                }
            }

            is UiState.Success -> {
                val trips = tripsState.data.sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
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
                                text = "POST-DRIVING TELEMETRY",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Trip Stats & Speeding Graphs",
                                style = MaterialTheme.typography.headlineMedium
                            )
                        }
                    }

                    // Aggregate summary across recorded trips
                    item {
                        val totalDist = trips.sumOf { it.distanceMeters }
                        val totalTime = trips.sumOf { it.durationSeconds }
                        val topSpeed = trips.maxOfOrNull { it.maxSpeedMph } ?: 0.0
                        val totalViolations = trips.sumOf { it.speedLimitViolations }

                        Surface(
                            shape = RoundedCornerShape(22.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "LIFETIME SUMMARY (${trips.size} DRIVES)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                    ) {
                                        Text(
                                            text = storageModeLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    SummaryMetric("Total Distance", UnitFormatter.formatDistance(totalDist, useMetric), MaterialTheme.colorScheme.primary)
                                    SummaryMetric("Time Driven", UnitFormatter.formatDuration(totalTime), MaterialTheme.colorScheme.onSurface)
                                    SummaryMetric(
                                        "Top Speed",
                                        "${UnitFormatter.formatSpeedInt(topSpeed, useMetric)} ${UnitFormatter.speedUnit(useMetric)}",
                                        SolarAmber
                                    )
                                    SummaryMetric(
                                        "Violations",
                                        "$totalViolations",
                                        if (totalViolations > 0) SignalCrimson else HyperMint
                                    )
                                }
                            }
                        }
                    }

                    if (trips.isEmpty()) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(22.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(28.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoGraph,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(42.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.empty_trips_title),
                                        style = MaterialTheme.typography.titleLarge
                                    )
                                    Text(
                                        text = stringResource(R.string.empty_trips_subtitle),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else {
                        items(trips, key = { it.id }) { trip ->
                            TripListItemCard(
                                trip = trip,
                                useMetric = useMetric,
                                onClick = { onSelectTrip(trip) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TripListItemCard(
    trip: DriveTrip,
    useMetric: Boolean,
    onClick: () -> Unit
) {
    val displayDate = remember(trip.createdAt, trip.updatedAt) {
        val ts = trip.createdAt ?: trip.updatedAt ?: Timestamp.now()
        SimpleDateFormat("MMM d, yyyy • h:mm a", Locale.US).format(ts.toDate())
    }
    val lineStyle = RouteLineStyle.fromKey(trip.lineStyle)
    val lineColor = RouteLineColor.fromKey(trip.lineColorKey)

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("trip_card_${trip.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RoutePreviewCanvas(
                points = trip.parsedRoutePoints(),
                lineStyle = lineStyle,
                lineColor = lineColor,
                modifier = Modifier.size(84.dp)
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = trip.title.ifBlank { "Recorded Drive" },
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (trip.speedLimitViolations > 0) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = SignalCrimson.copy(alpha = 0.18f)
                        ) {
                            Text(
                                text = "${trip.speedLimitViolations} alert${if (trip.speedLimitViolations == 1L) "" else "s"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = SignalCrimson,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                        }
                    }
                }

                Text(
                    text = displayDate,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    CompactStat(Icons.Rounded.Route, UnitFormatter.formatDistance(trip.distanceMeters, useMetric), MaterialTheme.colorScheme.primary)
                    CompactStat(Icons.Rounded.Timer, UnitFormatter.formatDuration(trip.durationSeconds), MaterialTheme.colorScheme.onSurface)
                    CompactStat(
                        Icons.Rounded.Speed,
                        "Max ${UnitFormatter.formatSpeedInt(trip.maxSpeedMph, useMetric)} ${UnitFormatter.speedUnit(useMetric)}",
                        SolarAmber
                    )
                }
            }
        }
    }
}

@Composable
private fun TripDetailScreen(
    trip: DriveTrip,
    useMetric: Boolean,
    onBack: () -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    var showRenameDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var renameText by remember(trip.title) { mutableStateOf(trip.title) }
    var previewLineStyle by remember(trip.lineStyle) {
        mutableStateOf(RouteLineStyle.fromKey(trip.lineStyle))
    }

    val samples = remember(trip.speedSamples) { trip.parsedSpeedSamples() }
    val routePoints = remember(trip.routePoints) { trip.parsedRoutePoints() }
    val lineColor = RouteLineColor.fromKey(trip.lineColorKey)

    Box(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("trip_detail_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back to trip list"
                        )
                    }
                    Column {
                        Text(
                            text = "POST-DRIVING STATS",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = trip.title.ifBlank { "Recorded Drive" },
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row {
                    IconButton(
                        onClick = { showRenameDialog = true },
                        modifier = Modifier.testTag("rename_trip_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = stringResource(R.string.cd_rename_trip),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(
                        onClick = { showDeleteDialog = true },
                        modifier = Modifier.testTag("delete_trip_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Delete,
                            contentDescription = stringResource(R.string.cd_delete_trip),
                            tint = SignalCrimson
                        )
                    }
                }
            }

            // Core Post-Driving Stats Cards (Total Distance, Time Elapsed, Max Speed, Avg Accel)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DetailMetricCard(
                    label = "TOTAL DISTANCE",
                    value = UnitFormatter.formatDistance(trip.distanceMeters, useMetric),
                    accent = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                DetailMetricCard(
                    label = "TIME ELAPSED",
                    value = UnitFormatter.formatDuration(trip.durationSeconds),
                    accent = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DetailMetricCard(
                    label = "MAX SPEED",
                    value = UnitFormatter.formatSpeedDecimal(trip.maxSpeedMph, useMetric),
                    accent = SolarAmber,
                    modifier = Modifier.weight(1f)
                )
                DetailMetricCard(
                    label = "AVG SPEED",
                    value = UnitFormatter.formatSpeedDecimal(trip.avgSpeedMph, useMetric),
                    accent = HyperMint,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DetailMetricCard(
                    label = "AVG ACCEL",
                    value = UnitFormatter.formatAccel(trip.avgAccelerationMs2),
                    accent = SolarAmber,
                    modifier = Modifier.weight(1f)
                )
                DetailMetricCard(
                    label = "SPEED VIOLATIONS",
                    value = "${trip.speedLimitViolations} (${UnitFormatter.formatDuration(trip.speedingDurationSeconds)})",
                    accent = if (trip.speedLimitViolations > 0) SignalCrimson else HyperMint,
                    modifier = Modifier.weight(1f)
                )
            }

            if (trip.trafficSummary.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Traffic & Route: ${trip.trafficSummary}",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }

            // 1. Speeding Profile Graph
            SpeedProfileGraph(
                samples = samples,
                useMetric = useMetric
            )

            // 2. Speed Compliance Breakdown Graph
            SpeedComplianceDistribution(samples = samples)

            // 3. Acceleration Profile Graph
            AccelerationProfileGraph(
                samples = samples,
                avgAccelMs2 = trip.avgAccelerationMs2
            )

            // 4. Recorded Route Preview with Interchangeable Line Style Selector
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "RECORDED ROUTE TRACE",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    RoutePreviewCanvas(
                        points = routePoints,
                        lineStyle = previewLineStyle,
                        lineColor = lineColor,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(170.dp)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        RouteLineStyle.entries.forEach { style ->
                            FilterChip(
                                selected = previewLineStyle == style,
                                onClick = { previewLineStyle = style },
                                label = { Text(style.displayName) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                                    selectedLabelColor = MaterialTheme.colorScheme.primary
                                )
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (showRenameDialog) {
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Rename Trip") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it.take(100) },
                    label = { Text("Trip title") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (renameText.isNotBlank()) {
                            onRename(renameText.trim())
                        }
                        showRenameDialog = false
                    }
                ) {
                    Text("Save", color = MaterialTheme.colorScheme.primary)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("Delete Trip Record?") },
            text = { Text("This permanently deletes the recorded route, stats, and speeding graphs from your account.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteDialog = false
                        onDelete()
                    }
                ) {
                    Text("Delete", color = SignalCrimson, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun SummaryMetric(label: String, value: String, color: Color) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = TelemetryNumberStyle.copy(fontSize = 14.sp),
            color = color
        )
    }
}

@Composable
private fun CompactStat(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    tint: Color
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = tint
        )
    }
}

@Composable
private fun DetailMetricCard(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = TelemetryNumberStyle.copy(fontSize = 18.sp),
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

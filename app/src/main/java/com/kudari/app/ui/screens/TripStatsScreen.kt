package com.kudari.app.ui.screens

import com.kudari.app.ui.theme.kudariShape
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.runtime.saveable.rememberSaveable
import com.kudari.app.model.DriveRules
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kudari.app.R
import com.kudari.app.data.MapTileCache
import com.kudari.app.model.DriveMonth
import com.kudari.app.model.DriveTrip
import com.kudari.app.model.MapStyle
import com.kudari.app.model.ReplaySync
import com.kudari.app.model.RouteLineColor
import com.kudari.app.model.RouteLineStyle
import com.kudari.app.model.RoutePointSample
import com.kudari.app.model.SpeedSample
import com.kudari.app.model.UnitFormatter
import com.kudari.app.ui.components.LatestDriveCard
import com.kudari.app.ui.components.MonthCardDialog
import com.kudari.app.ui.components.MonthRow
import com.kudari.app.ui.components.RecordedTripMapCanvas
import com.kudari.app.ui.components.RoutePreviewCanvas
import com.kudari.app.ui.components.SpeedComplianceDistribution
import com.kudari.app.ui.components.SpeedProfileGraph
import com.kudari.app.ui.components.TractionCircleGraph
import com.kudari.app.ui.components.resolveGForceTimeline
import com.kudari.app.ui.theme.HyperMint
import com.kudari.app.ui.theme.SignalCrimson
import com.kudari.app.ui.theme.SolarAmber
import com.kudari.app.ui.theme.TelemetryNumberStyle
import com.kudari.app.ui.viewmodel.UiState
import com.kudari.app.model.Timestamp
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun TripStatsScreen(
    tripsState: UiState<List<DriveTrip>>,
    selectedTrip: DriveTrip?,
    tileCache: MapTileCache,
    isDarkThemeActive: Boolean,
    useMetric: Boolean,
    storageModeLabel: String = "Local Device Storage",
    onSelectTrip: (DriveTrip) -> Unit,
    onClearSelectedTrip: () -> Unit,
    onRenameTrip: (String, String) -> Unit,
    onDeleteTrip: (String) -> Unit,
    /** The driver's current route line style and color, so every list thumbnail follows the palette. */
    routeLineStyle: RouteLineStyle = RouteLineStyle.NEON_SOLID,
    routeLineColor: RouteLineColor = RouteLineColor.AMBER,
    modifier: Modifier = Modifier
) {
    if (selectedTrip != null) {
        TripDetailScreen(
            trip = selectedTrip,
            tileCache = tileCache,
            isDarkThemeActive = isDarkThemeActive,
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

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        val isLandscape = maxWidth > maxHeight && (maxWidth >= 560.dp || maxHeight < 500.dp)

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
                        shape = kudariShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        border = BorderStroke(1.dp, SignalCrimson.copy(alpha = 0.45f))
                    ) {
                        Text(
                            text = tripsState.message,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            }

            is UiState.Success -> {
                var showAllTrips by rememberSaveable { mutableStateOf(false) }
                val trips = tripsState.data.sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                val totalDist = trips.sumOf { it.distanceMeters }
                val totalTime = trips.sumOf { it.durationSeconds }
                val topSpeed = trips.maxOfOrNull { it.maxSpeedMph } ?: 0.0
                val totalViolations = trips.sumOf { it.speedLimitViolations }
                val months = remember(tripsState.data) { DriveMonth.from(tripsState.data) }
                var showMonths by rememberSaveable { mutableStateOf(false) }
                if (showMonths && months.isNotEmpty()) {
                    val context = LocalContext.current
                    MonthCardDialog(
                        months = months,
                        useMetric = useMetric,
                        initialDark = isDarkThemeActive,
                        onDismiss = { showMonths = false },
                        onMessage = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(if (!isLandscape) Modifier.widthIn(max = 640.dp) else Modifier),
                        contentPadding = PaddingValues(
                            horizontal = 16.dp,
                            vertical = if (isLandscape) 10.dp else 14.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item {
                            if (isLandscape) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.Bottom
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = "POST-DRIVING TELEMETRY",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Text(
                                            text = "Trip Stats & Replay",
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Surface(
                                        shape = kudariShape(6.dp),
                                        color = MaterialTheme.colorScheme.surface,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                    ) {
                                        Text(
                                            text = "${trips.size} drives • $storageModeLabel",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "POST-DRIVING TELEMETRY",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = "Trip Stats & Speeding Graphs",
                                        style = MaterialTheme.typography.headlineMedium
                                    )
                                }
                            }
                        }

                        // Big card for the most recent drive, with a map picture of its route.
                        trips.firstOrNull()?.let { latest ->
                            item(key = "latest_drive") {
                                LatestDriveCard(
                                    trip = latest,
                                    useMetric = useMetric,
                                    isDarkTheme = isDarkThemeActive,
                                    onOpen = { onSelectTrip(latest) }
                                )
                            }
                        }

                        // Lifetime Summary KPI Strip
                        item {
                            Surface(
                                shape = kudariShape(12.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    if (!isLandscape) {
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
                                                shape = kudariShape(6.dp),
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
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        SummaryMetric(
                                            "Total Distance",
                                            UnitFormatter.formatDistance(totalDist, useMetric),
                                            MaterialTheme.colorScheme.primary
                                        )
                                        SummaryMetric(
                                            "Time Driven",
                                            UnitFormatter.formatDuration(totalTime),
                                            MaterialTheme.colorScheme.onSurface
                                        )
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

                        val latestMonth = months.firstOrNull()
                        if (latestMonth != null) {
                            item(key = "month_card") {
                                MonthRow(latestMonth, useMetric, onClick = { showMonths = true })
                            }
                        }

                        if (trips.isEmpty()) {
                            item {
                                Surface(
                                    shape = kudariShape(12.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(24.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.AutoGraph,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(38.dp)
                                        )
                                        Text(
                                            text = stringResource(R.string.empty_trips_title),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = stringResource(R.string.empty_trips_subtitle),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        } else if (trips.size > 1) {
                            // Only the latest drive shows up front; the rest sit behind "View all".
                            val olderTrips = trips.drop(1)
                            item(key = "view_all_toggle") {
                                OutlinedButton(
                                    onClick = { showAllTrips = !showAllTrips },
                                    shape = kudariShape(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("view_all_trips_button")
                                ) {
                                    Text(
                                        text = if (showAllTrips) "Show less" else "View all (${trips.size})",
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            if (showAllTrips) {
                                if (isLandscape) {
                                    val pairs = olderTrips.withIndex().toList().chunked(2)
                                    items(pairs, key = { pair -> pair.joinToString("_") { it.value.id } }) { rowTrips ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            rowTrips.forEach { (i, trip) ->
                                                TripListItemCard(
                                                    trip = trip,
                                                    useMetric = useMetric,
                                                    lineStyle = routeLineStyle,
                                                    lineColor = routeLineColor,
                                                    showEndpoints = i + 1 < DriveRules.RECENT_TRIPS_WITH_ENDPOINTS,
                                                    onClick = { onSelectTrip(trip) },
                                                    modifier = Modifier.weight(1f)
                                                )
                                            }
                                            if (rowTrips.size == 1) Spacer(modifier = Modifier.weight(1f))
                                        }
                                    }
                                } else {
                                    itemsIndexed(olderTrips, key = { _, trip -> trip.id }) { i, trip ->
                                        TripListItemCard(
                                            trip = trip,
                                            useMetric = useMetric,
                                            lineStyle = routeLineStyle,
                                            lineColor = routeLineColor,
                                            showEndpoints = i + 1 < DriveRules.RECENT_TRIPS_WITH_ENDPOINTS,
                                            onClick = { onSelectTrip(trip) }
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
}

@Composable
private fun TripListItemCard(
    trip: DriveTrip,
    useMetric: Boolean,
    lineStyle: RouteLineStyle,
    lineColor: RouteLineColor,
    onClick: () -> Unit,
    showEndpoints: Boolean = true,
    modifier: Modifier = Modifier
) {
    val displayDate = remember(trip.createdAt, trip.updatedAt) {
        val ts = trip.createdAt ?: trip.updatedAt ?: Timestamp.now()
        SimpleDateFormat("MMM d, yyyy • h:mm a", Locale.US).format(ts.toDate())
    }
    // Thumbnails use the current palette, not the style saved with each old trip, so
    // drives recorded with Speed Heat no longer show green/amber/red in the list.

    Surface(
        onClick = onClick,
        shape = kudariShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .testTag("trip_card_${trip.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RoutePreviewCanvas(
                points = trip.parsedRoutePoints(),
                lineStyle = lineStyle,
                lineColor = lineColor,
                modifier = Modifier.size(76.dp),
                showEndpoints = showEndpoints
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = trip.title.ifBlank { "Recorded Drive" },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (trip.speedLimitViolations > 0) {
                        Surface(
                            shape = kudariShape(6.dp),
                            color = SignalCrimson.copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = "${trip.speedLimitViolations} alert${if (trip.speedLimitViolations == 1L) "" else "s"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = SignalCrimson,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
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
                    CompactStat(
                        Icons.Rounded.Route,
                        UnitFormatter.formatDistance(trip.distanceMeters, useMetric),
                        MaterialTheme.colorScheme.primary
                    )
                    CompactStat(
                        Icons.Rounded.Timer,
                        UnitFormatter.formatDuration(trip.durationSeconds),
                        MaterialTheme.colorScheme.onSurface
                    )
                    CompactStat(
                        Icons.Rounded.Speed,
                        "${UnitFormatter.formatSpeedInt(trip.maxSpeedMph, useMetric)} ${UnitFormatter.speedUnit(useMetric)}",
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
    tileCache: MapTileCache,
    isDarkThemeActive: Boolean,
    useMetric: Boolean,
    onBack: () -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    var showRenameDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showShareDialog by remember { mutableStateOf(false) }
    var showFinds by remember(trip.id) { mutableStateOf(false) }
    if (showFinds) DriveCompleteDialog(trip, useMetric, isDarkThemeActive, onDismiss = { showFinds = false })
    val context = androidx.compose.ui.platform.LocalContext.current
    var renameText by remember(trip.title) { mutableStateOf(trip.title) }
    val previewLineStyle = remember(trip.lineStyle) {
        RouteLineStyle.fromKey(trip.lineStyle).let { saved ->
            if (saved == RouteLineStyle.NEON_SOLID) RouteLineStyle.SPEED_HEATMAP else saved
        }
    }

    val samples = remember(trip.speedSamples) { trip.parsedSpeedSamples() }
    val routePoints = remember(trip.routePoints) { trip.parsedRoutePoints() }
    val gForceTimeline = remember(samples, routePoints) { resolveGForceTimeline(samples, routePoints) }
    val lineColor = RouteLineColor.fromKey(trip.lineColorKey)
    val initialMapStyle = remember(trip.mapStyle) { MapStyle.fromKey(trip.mapStyle) }
    val avgLimitMph = remember(samples) {
        samples.filter { it.limitKnown }.map { it.speedLimitMph }.takeIf { it.isNotEmpty() }?.average() ?: 45.0
    }

    val defaultInspectIdx = remember(samples) {
        if (samples.isEmpty()) 0 else samples.indices.maxByOrNull { samples[it].speedMph } ?: 0
    }
    var selectedSampleIndex by remember(trip.id, samples.size) { mutableIntStateOf(defaultInspectIdx) }
    var replayProgress by remember(trip.id, samples.size) {
        mutableFloatStateOf(
            if (samples.size >= 2) defaultInspectIdx.toFloat() / samples.lastIndex.toFloat() else 0f
        )
    }
    var isReplaying by remember(trip.id) { mutableStateOf(false) }
    var playbackSpeed by remember { mutableIntStateOf(2) }

    LaunchedEffect(isReplaying, playbackSpeed, samples.size, routePoints.size) {
        if (!isReplaying) return@LaunchedEffect
        val totalDurationSec = (samples.lastOrNull()?.elapsedSeconds ?: trip.durationSeconds)
            .coerceAtLeast(8L)
            .toFloat()
        if (replayProgress >= 0.995f) {
            replayProgress = 0f
            selectedSampleIndex = 0
        }
        val frameMs = 33L
        while (isReplaying) {
            delay(frameMs)
            val stepFrac = ((frameMs / 1000f) * playbackSpeed.toFloat()) / totalDurationSec
            val next = (replayProgress + stepFrac).coerceAtMost(1f)
            replayProgress = next
            if (samples.size >= 2) {
                selectedSampleIndex = (next * samples.lastIndex).roundToInt().coerceIn(0, samples.lastIndex)
            }
            if (next >= 1f) {
                isReplaying = false
            }
        }
    }

    // Scrubbing pauses a playing replay; letting go resumes it from the new spot.
    var resumeAfterScrub by remember(trip.id) { mutableStateOf(false) }

    fun beginScrub() {
        if (isReplaying) resumeAfterScrub = true
        isReplaying = false
    }

    fun endScrub() {
        if (resumeAfterScrub) {
            resumeAfterScrub = false
            if (replayProgress < 0.995f) isReplaying = true
        }
    }

    fun jumpToSampleIndex(idx: Int) {
        beginScrub()
        if (samples.isNotEmpty()) {
            val safe = idx.coerceIn(0, samples.lastIndex)
            selectedSampleIndex = safe
            replayProgress = if (samples.size >= 2) safe.toFloat() / samples.lastIndex.toFloat() else 0f
        }
    }

    fun jumpToProgress(fraction: Float) {
        beginScrub()
        val clamped = fraction.coerceIn(0f, 1f)
        replayProgress = clamped
        if (samples.size >= 2) {
            selectedSampleIndex = (clamped * samples.lastIndex).roundToInt().coerceIn(0, samples.lastIndex)
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        val isLandscape = maxWidth > maxHeight && (maxWidth >= 560.dp || maxHeight < 500.dp)

        if (isLandscape) {
            // Landscape Dual-Pane Live Telemetry Cockpit:
            // Left: Full-height Recorded Map + Synchronized Replay Deck
            // Right: Scrollable KPI Grid + Speeding Graph + Traction Circle + Compliance
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TripDetailHeaderBar(
                    tripTitle = trip.title.ifBlank { "Recorded Drive" },
                    onBack = onBack,
                    onRenameClick = { showRenameDialog = true },
                    onDeleteClick = { showDeleteDialog = true },
                    onShareClick = { showShareDialog = true },
                    onExportGpx = {
                        com.kudari.app.ui.components.ShareFiles.shareText(
                            context,
                            com.kudari.app.data.GpxCodec.tripToGpx(trip),
                            com.kudari.app.ui.components.ShareFiles.safeName(trip.title.ifBlank { "kudari-drive" }) + ".gpx",
                            "application/gpx+xml"
                        )
                    }
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    RecordedRouteReplayCard(
                        trip = trip,
                        routePoints = routePoints,
                        samples = samples,
                        selectedSampleIndex = selectedSampleIndex,
                        replayProgress = replayProgress,
                        isReplaying = isReplaying,
                        playbackSpeed = playbackSpeed,
                        previewLineStyle = previewLineStyle,
                        lineColor = lineColor,
                        initialMapStyle = initialMapStyle,
                        avgLimitMph = avgLimitMph,
                        tileCache = tileCache,
                        isDarkThemeActive = isDarkThemeActive,
                        useMetric = useMetric,
                        fillAvailableMapHeight = true,
                        onToggleReplay = {
                            if (!isReplaying && replayProgress >= 0.99f) {
                                replayProgress = 0f
                                selectedSampleIndex = 0
                            }
                            isReplaying = !isReplaying
                        },
                        onRestartReplay = {
                            replayProgress = 0f
                            selectedSampleIndex = 0
                            isReplaying = true
                        },
                        onSelectSpeed = { playbackSpeed = it },
                        onScrubProgress = { jumpToProgress(it) },
                        onScrubFinished = { endScrub() },
                        modifier = Modifier
                            .weight(0.50f)
                            .fillMaxHeight()
                    )

                    Column(
                        modifier = Modifier
                            .weight(0.50f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        TripMetricGrid(trip = trip, useMetric = useMetric, compact = true)

                        TripFindsRow(trip, useMetric, onOpen = { showFinds = true })

                        if (trip.trafficSummary.isNotBlank()) {
                            TrafficSummaryStrip(summary = trip.trafficSummary)
                        }

                        SpeedProfileGraph(
                            samples = samples,
                            gForceTimeline = gForceTimeline,
                            selectedIndex = selectedSampleIndex,
                            onSelectIndex = { jumpToSampleIndex(it) },
                            onScrubEnd = { endScrub() },
                            useMetric = useMetric
                        )

                        TractionCircleGraph(
                            gForceTimeline = gForceTimeline,
                            avgAccelMs2 = trip.avgAccelerationMs2,
                            maxAccelMs2 = trip.maxAccelerationMs2,
                            selectedIndex = selectedSampleIndex
                        )

                        SpeedComplianceDistribution(samples = samples)

                        Spacer(modifier = Modifier.height(6.dp))
                    }
                }
            }
        } else {
            // Portrait: Single-Column Focused Telemetry Stack
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 640.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    TripDetailHeaderBar(
                        tripTitle = trip.title.ifBlank { "Recorded Drive" },
                        onBack = onBack,
                        onRenameClick = { showRenameDialog = true },
                        onDeleteClick = { showDeleteDialog = true },
                        onShareClick = { showShareDialog = true },
                        onExportGpx = {
                            com.kudari.app.ui.components.ShareFiles.shareText(
                                context,
                                com.kudari.app.data.GpxCodec.tripToGpx(trip),
                                com.kudari.app.ui.components.ShareFiles.safeName(trip.title.ifBlank { "kudari-drive" }) + ".gpx",
                                "application/gpx+xml"
                            )
                        }
                    )

                    TripMetricGrid(trip = trip, useMetric = useMetric, compact = false)

                    TripFindsRow(trip, useMetric, onOpen = { showFinds = true })

                    if (trip.trafficSummary.isNotBlank()) {
                        TrafficSummaryStrip(summary = trip.trafficSummary)
                    }

                    RecordedRouteReplayCard(
                        trip = trip,
                        routePoints = routePoints,
                        samples = samples,
                        selectedSampleIndex = selectedSampleIndex,
                        replayProgress = replayProgress,
                        isReplaying = isReplaying,
                        playbackSpeed = playbackSpeed,
                        previewLineStyle = previewLineStyle,
                        lineColor = lineColor,
                        initialMapStyle = initialMapStyle,
                        avgLimitMph = avgLimitMph,
                        tileCache = tileCache,
                        isDarkThemeActive = isDarkThemeActive,
                        useMetric = useMetric,
                        fillAvailableMapHeight = false,
                        onToggleReplay = {
                            if (!isReplaying && replayProgress >= 0.99f) {
                                replayProgress = 0f
                                selectedSampleIndex = 0
                            }
                            isReplaying = !isReplaying
                        },
                        onRestartReplay = {
                            replayProgress = 0f
                            selectedSampleIndex = 0
                            isReplaying = true
                        },
                        onSelectSpeed = { playbackSpeed = it },
                        onScrubProgress = { jumpToProgress(it) },
                        onScrubFinished = { endScrub() }
                    )

                    SpeedProfileGraph(
                        samples = samples,
                        gForceTimeline = gForceTimeline,
                        selectedIndex = selectedSampleIndex,
                        onSelectIndex = { jumpToSampleIndex(it) },
                        onScrubEnd = { endScrub() },
                        useMetric = useMetric
                    )

                    TractionCircleGraph(
                        gForceTimeline = gForceTimeline,
                        avgAccelMs2 = trip.avgAccelerationMs2,
                        maxAccelMs2 = trip.maxAccelerationMs2,
                        selectedIndex = selectedSampleIndex
                    )

                    SpeedComplianceDistribution(samples = samples)

                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }

    if (showRenameDialog) {
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            shape = kudariShape(12.dp),
            title = { Text("Rename Trip") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it.take(100) },
                    label = { Text("Trip title") },
                    singleLine = true,
                    shape = kudariShape(8.dp)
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

    if (showShareDialog) {
        com.kudari.app.ui.components.TripShareDialog(
            trip = trip,
            useMetric = useMetric,
            initialDark = isDarkThemeActive,
            onDismiss = { showShareDialog = false },
            onMessage = { msg -> android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show() }
        )
    }
    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            shape = kudariShape(12.dp),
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
private fun TripDetailHeaderBar(
    tripTitle: String,
    onBack: () -> Unit,
    onRenameClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onShareClick: () -> Unit,
    onExportGpx: () -> Unit
) {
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
                    text = "POST-DRIVING TELEMETRY",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = tripTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Row {
            IconButton(
                onClick = onShareClick,
                modifier = Modifier.testTag("share_trip_card_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.IosShare,
                    contentDescription = "Share trip card",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(
                onClick = onExportGpx,
                modifier = Modifier.testTag("export_trip_gpx_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.FileDownload,
                    contentDescription = "Export GPX",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(
                onClick = onRenameClick,
                modifier = Modifier.testTag("rename_trip_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Edit,
                    contentDescription = stringResource(R.string.cd_rename_trip),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(
                onClick = onDeleteClick,
                modifier = Modifier.testTag("delete_trip_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Delete,
                    contentDescription = stringResource(R.string.cd_delete_trip),
                    tint = SignalCrimson,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun TripMetricGrid(
    trip: DriveTrip,
    useMetric: Boolean,
    compact: Boolean
) {
    val gap = if (compact) 8.dp else 10.dp
    Column(verticalArrangement = Arrangement.spacedBy(gap)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(gap)
        ) {
            DetailMetricCard(
                label = "TOTAL DISTANCE",
                value = UnitFormatter.formatDistance(trip.distanceMeters, useMetric),
                accent = MaterialTheme.colorScheme.primary,
                compact = compact,
                modifier = Modifier.weight(1f)
            )
            DetailMetricCard(
                label = "TIME ELAPSED",
                value = UnitFormatter.formatDuration(trip.durationSeconds),
                accent = MaterialTheme.colorScheme.onSurface,
                compact = compact,
                modifier = Modifier.weight(1f)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(gap)
        ) {
            DetailMetricCard(
                label = "MAX SPEED",
                value = UnitFormatter.formatSpeedDecimal(trip.maxSpeedMph, useMetric),
                accent = SolarAmber,
                compact = compact,
                modifier = Modifier.weight(1f)
            )
            DetailMetricCard(
                label = "AVG SPEED",
                value = UnitFormatter.formatSpeedDecimal(trip.avgSpeedMph, useMetric),
                accent = HyperMint,
                compact = compact,
                modifier = Modifier.weight(1f)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(gap)
        ) {
            DetailMetricCard(
                label = "AVG G-FORCE",
                value = "${UnitFormatter.formatGForce(trip.avgAccelerationMs2)} (Pk ${UnitFormatter.formatGForce(trip.maxAccelerationMs2)})",
                accent = Color(0xFF22C55E),
                compact = compact,
                modifier = Modifier.weight(1f)
            )
            DetailMetricCard(
                label = "SPEED VIOLATIONS",
                value = "${trip.speedLimitViolations} (${UnitFormatter.formatDuration(trip.speedingDurationSeconds)})",
                accent = if (trip.speedLimitViolations > 0) SignalCrimson else HyperMint,
                compact = compact,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun TrafficSummaryStrip(summary: String) {
    Surface(
        shape = kudariShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "Traffic & Route: $summary",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@Composable
private fun RecordedRouteReplayCard(
    trip: DriveTrip,
    routePoints: List<RoutePointSample>,
    samples: List<SpeedSample>,
    selectedSampleIndex: Int,
    replayProgress: Float,
    isReplaying: Boolean,
    playbackSpeed: Int,
    previewLineStyle: RouteLineStyle,
    lineColor: RouteLineColor,
    initialMapStyle: MapStyle,
    avgLimitMph: Double,
    tileCache: MapTileCache,
    isDarkThemeActive: Boolean,
    useMetric: Boolean,
    fillAvailableMapHeight: Boolean,
    onToggleReplay: () -> Unit,
    onRestartReplay: () -> Unit,
    onSelectSpeed: (Int) -> Unit,
    onScrubProgress: (Float) -> Unit,
    onScrubFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = kudariShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.testTag("recorded_route_map_card")
    ) {
        Column(
            modifier = Modifier
                .then(if (fillAvailableMapHeight) Modifier.fillMaxSize() else Modifier.fillMaxWidth())
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "RECORDED ROUTE & REPLAY",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = if (isReplaying) "Replaying (${playbackSpeed}×)" else "Interactive Map Trace",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                val activeSample = samples.getOrNull(selectedSampleIndex)
                if (activeSample != null) {
                    Surface(
                        shape = kudariShape(6.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Text(
                            text = "${UnitFormatter.formatDuration(activeSample.elapsedSeconds)} • ${
                                UnitFormatter.formatSpeedInt(activeSample.speedMph, useMetric)
                            } ${UnitFormatter.speedUnit(useMetric)}",
                            style = TelemetryNumberStyle.copy(fontSize = 11.sp),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            val replaySync = remember(samples, routePoints) { ReplaySync(samples, routePoints) }
            RecordedTripMapCanvas(
                routePoints = routePoints,
                tileCache = tileCache,
                initialMapStyle = initialMapStyle,
                isDarkTheme = isDarkThemeActive,
                lineStyle = previewLineStyle,
                lineColor = lineColor,
                speedLimitMph = avgLimitMph,
                progressFraction = replaySync.routeFraction(replayProgress),
                isReplaying = isReplaying,
                mapHeight = if (fillAvailableMapHeight) null else 260.dp,
                modifier = if (fillAvailableMapHeight) Modifier.weight(1f) else Modifier
            )

            // Synchronized Replay Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onToggleReplay,
                    enabled = routePoints.size >= 2 || samples.size >= 2,
                    shape = kudariShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isReplaying) SolarAmber else MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .height(38.dp)
                        .testTag("replay_play_pause_button")
                ) {
                    Icon(
                        imageVector = if (isReplaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isReplaying) "Pause drive replay" else "Replay drive",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (isReplaying) "Pause" else "Replay",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                OutlinedButton(
                    onClick = onRestartReplay,
                    enabled = routePoints.size >= 2 || samples.size >= 2,
                    shape = kudariShape(8.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier
                        .height(38.dp)
                        .testTag("replay_restart_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Replay,
                        contentDescription = "Restart drive replay",
                        modifier = Modifier.size(16.dp)
                    )
                }

                Spacer(modifier = Modifier.weight(1f))

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(1, 2, 4, 8).forEach { mult ->
                        val active = playbackSpeed == mult
                        Surface(
                            onClick = { onSelectSpeed(mult) },
                            shape = kudariShape(6.dp),
                            color = if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                            else MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(
                                1.dp,
                                if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier.testTag("replay_speed_${mult}x")
                        ) {
                            Text(
                                text = "${mult}×",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                // One line always, so "8×" never breaks onto two lines on narrow phones.
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }

            if (routePoints.size >= 2 || samples.size >= 2) {
                Column {
                    Slider(
                        value = replayProgress,
                        onValueChange = onScrubProgress,
                        onValueChangeFinished = onScrubFinished,
                        colors = SliderDefaults.colors(
                            thumbColor = Color(0xFF22C55E),
                            activeTrackColor = MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(28.dp)
                            .testTag("replay_timeline_slider")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = UnitFormatter.formatDuration(
                                samples.getOrNull(selectedSampleIndex)?.elapsedSeconds ?: 0L
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (!fillAvailableMapHeight) {
                            Text(
                                text = "Synced with Speed Graph & G-Force",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = UnitFormatter.formatDuration(
                                samples.lastOrNull()?.elapsedSeconds ?: trip.durationSeconds
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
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
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(13.dp))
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
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = kudariShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(if (compact) 10.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = TelemetryNumberStyle.copy(fontSize = if (compact) 15.sp else 17.sp),
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

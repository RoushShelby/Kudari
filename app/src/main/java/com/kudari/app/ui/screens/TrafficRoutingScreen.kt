package com.kudari.app.ui.screens

import com.kudari.app.ui.theme.kudariShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kudari.app.model.NearbyAlert
import com.kudari.app.model.NearbyAlerts
import com.kudari.app.model.RoadReportType
import com.kudari.app.model.UnitFormatter
import com.kudari.app.ui.components.hint
import com.kudari.app.ui.components.icon
import com.kudari.app.ui.theme.HyperMint
import com.kudari.app.ui.theme.SignalCrimson
import com.kudari.app.ui.theme.TelemetryNumberStyle
import com.kudari.app.ui.viewmodel.KudariViewModel
import com.kudari.app.ui.viewmodel.DriveSessionUiState

/**
 * The Traffic tab: a live list of road alerts around the driver (driver reports plus mapped
 * cameras and hazards from OpenStreetMap), nearest first, with one-tap reporting.
 * Route planning lives on the map, so it is not repeated here.
 */
@Composable
fun TrafficRoutingScreen(
    session: DriveSessionUiState,
    viewModel: KudariViewModel,
    onOpenMap: () -> Unit,
    modifier: Modifier = Modifier
) {
    val useMetric = session.preferences.useMetricUnits
    val originLat = session.currentLocation?.lat
    val originLng = session.currentLocation?.lng
    val alerts = remember(session.roadReports, session.osmMarkers, originLat, originLng) {
        NearbyAlerts.build(session.roadReports, session.osmMarkers, originLat, originLng)
    }
    val counts = remember(alerts) { NearbyAlerts.countsByType(alerts) }
    var filterName by rememberSaveable { mutableStateOf<String?>(null) }
    val filter = filterName?.let { name -> RoadReportType.entries.firstOrNull { it.name == name } }
    val shown = if (filter == null) alerts else alerts.filter { it.type == filter }
    val onToggleFilter: (RoadReportType) -> Unit = { type ->
        filterName = if (filter == type) null else type.name
    }

    val alertList: LazyListScope.() -> Unit = {
        item(key = "list_header") {
            AlertListHeader(count = shown.size, filter = filter, onClearFilter = { filterName = null })
        }
        if (shown.isEmpty()) {
            item(key = "empty") { NoAlertsCard(filtered = filter != null) }
        } else {
            items(shown, key = { it.key }) { alert ->
                RoadAlertRow(
                    alert = alert,
                    useMetric = useMetric,
                    isOwner = alert.report != null && alert.report.reporterId == session.currentUserId,
                    onConfirm = { alert.report?.let { viewModel.confirmRoadReport(it.id) } },
                    onClear = { alert.report?.let { viewModel.resolveRoadReport(it.id) } }
                )
            }
        }
        item(key = "sources") { SourcesFootnote() }
    }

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
                Column(
                    modifier = Modifier
                        .weight(0.45f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AlertsHeader(onOpenMap = onOpenMap)
                    AlertSummaryCard(
                        session = session,
                        nearest = alerts.firstOrNull(),
                        counts = counts,
                        filter = filter,
                        useMetric = useMetric,
                        onToggleFilter = onToggleFilter
                    )
                    ReportGrid(tileHeight = 76.dp, onReport = { viewModel.submitRoadReport(it, "") })
                    Spacer(modifier = Modifier.height(6.dp))
                }
                LazyColumn(
                    modifier = Modifier
                        .weight(0.55f)
                        .fillMaxHeight(),
                    contentPadding = PaddingValues(bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    content = alertList
                )
            }
        } else {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 640.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item(key = "header") { AlertsHeader(onOpenMap = onOpenMap) }
                    item(key = "summary") {
                        AlertSummaryCard(
                            session = session,
                            nearest = alerts.firstOrNull(),
                            counts = counts,
                            filter = filter,
                            useMetric = useMetric,
                            onToggleFilter = onToggleFilter
                        )
                    }
                    item(key = "report") {
                        ReportGrid(tileHeight = 84.dp, onReport = { viewModel.submitRoadReport(it, "") })
                    }
                    alertList()
                }
            }
        }
    }
}

@Composable
private fun AlertsHeader(onOpenMap: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "AROUND YOU, LIVE",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = "Road Alerts",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
        }
        OutlinedButton(
            onClick = onOpenMap,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            modifier = Modifier.testTag("traffic_open_map")
        ) {
            Icon(Icons.Rounded.Map, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Map")
        }
    }
}

/** Nearest alert, per-type counts (tap one to filter the list) and the live refresh countdown. */
@Composable
private fun AlertSummaryCard(
    session: DriveSessionUiState,
    nearest: NearbyAlert?,
    counts: Map<RoadReportType, Int>,
    filter: RoadReportType?,
    useMetric: Boolean,
    onToggleFilter: (RoadReportType) -> Unit
) {
    Surface(
        shape = kudariShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, (nearest?.type?.color ?: HyperMint).copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (nearest != null) {
                    AlertTypeBadge(type = nearest.type, size = 44.dp)
                } else {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(kudariShape(12.dp))
                            .background(HyperMint.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = HyperMint,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = if (nearest != null) "NEAREST ALERT" else "ALL CLEAR",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = when {
                            nearest == null -> "No alerts reported nearby"
                            nearest.distanceMeters != null ->
                                "${nearest.type.displayName} · ${UnitFormatter.formatDistance(nearest.distanceMeters, useMetric)}"
                            else -> nearest.type.displayName
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Updated ${session.lastTrafficRefreshLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    shape = kudariShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Text(
                        text = "0:${session.secondsUntilNextUpdate.coerceIn(0, 59).toString().padStart(2, '0')}",
                        style = TelemetryNumberStyle,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                com.kudari.app.model.EnforcementAlerts.visibleTypes().forEach { type ->
                    val count = counts[type] ?: 0
                    val selected = filter == type
                    Surface(
                        onClick = { onToggleFilter(type) },
                        shape = RoundedCornerShape(50),
                        color = if (selected) type.color.copy(alpha = 0.28f) else type.color.copy(alpha = if (count > 0) 0.12f else 0.05f),
                        border = BorderStroke(
                            if (selected) 2.dp else 1.dp,
                            type.color.copy(alpha = if (selected) 1f else if (count > 0) 0.55f else 0.25f)
                        ),
                        modifier = Modifier.testTag("traffic_filter_${type.name.lowercase()}")
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 6.dp, end = 12.dp, top = 5.dp, bottom = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            AlertTypeBadge(type = type, size = 22.dp, round = true, dimmed = count == 0)
                            Text(
                                text = count.toString(),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = if (count > 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

/** One-tap reporting: a two-column grid of the report types, each pinned at the driver's GPS spot. */
@Composable
private fun ReportGrid(tileHeight: Dp, onReport: (RoadReportType) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Report something",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        com.kudari.app.model.EnforcementAlerts.visibleTypes().chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { type ->
                    ReportTile(
                        type = type,
                        height = tileHeight,
                        onClick = { onReport(type) },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ReportTile(
    type: RoadReportType,
    height: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = kudariShape(14.dp),
        color = type.color.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, type.color.copy(alpha = 0.45f)),
        modifier = modifier
            .height(height)
            .testTag("traffic_report_${type.name.lowercase()}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AlertTypeBadge(type = type, size = 36.dp)
            Column {
                Text(
                    text = type.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
                Text(
                    text = type.hint,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun AlertListHeader(count: Int, filter: RoadReportType?, onClearFilter: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = if (filter == null) "Nearby alerts ($count)" else "${filter.displayName} ($count)",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
        if (filter != null) {
            TextButton(onClick = onClearFilter) { Text("Show all") }
        }
    }
}

@Composable
private fun RoadAlertRow(
    alert: NearbyAlert,
    useMetric: Boolean,
    isOwner: Boolean,
    onConfirm: () -> Unit,
    onClear: () -> Unit
) {
    val report = alert.report
    Surface(
        shape = kudariShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, alert.type.color.copy(alpha = if (report != null) 0.45f else 0.25f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AlertTypeBadge(type = alert.type, size = 38.dp)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = alert.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (report != null) {
                        val n = report.confirmations
                        "Driver report · $n confirmation${if (n == 1L) "" else "s"}"
                    } else {
                        "Mapped on OpenStreetMap"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (report != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = alert.distanceMeters?.let { UnitFormatter.formatDistance(it, useMetric) } ?: "Nearby",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (report != null) {
                if (isOwner) {
                    TextButton(onClick = onClear) { Text("Clear", color = SignalCrimson) }
                } else {
                    IconButton(onClick = onConfirm) {
                        Icon(
                            Icons.Rounded.ThumbUp,
                            contentDescription = "Still there",
                            tint = HyperMint,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            } else {
                Spacer(modifier = Modifier.width(8.dp))
            }
        }
    }
}

@Composable
private fun NoAlertsCard(filtered: Boolean) {
    Surface(
        shape = kudariShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = HyperMint, modifier = Modifier.size(28.dp))
            Text(
                text = if (filtered) "None of these nearby" else "Nothing reported nearby",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "Your own reports, live traffic incidents and mapped cameras show up here, nearest first. The list refreshes every minute.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SourcesFootnote() {
    Text(
        text = "Alerts come from Kudari drivers and OpenStreetMap. Reports are pinned near your GPS position.",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 6.dp, start = 4.dp, end = 4.dp)
    )
}

@Composable
private fun AlertTypeBadge(
    type: RoadReportType,
    size: Dp,
    round: Boolean = false,
    dimmed: Boolean = false
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(if (round) CircleShape else RoundedCornerShape(size * 0.28f))
            .background(if (dimmed) type.color.copy(alpha = 0.35f) else type.color),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = type.icon,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(size * 0.58f)
        )
    }
}

package com.kudari.app.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kudari.app.data.MapLibreStyleBuilder
import com.kudari.app.model.DriveTrip
import com.kudari.app.model.MapStyle
import com.kudari.app.model.RouteSnapshotFrame
import com.kudari.app.model.UnitFormatter
import com.kudari.app.ui.theme.RallyLabelStyle
import com.kudari.app.ui.theme.isRallyUi
import com.kudari.app.ui.theme.rallyCutShape
import com.kudari.app.model.Timestamp
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.Style
import org.maplibre.android.snapshotter.MapSnapshotter
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * The big card at the top of Trip Stats: a map picture of the most recent drive with its route,
 * plus the key numbers. Two original looks: a quiet bordered card for the Minimal UI, and a
 * stage-card for the Rally UI. Tapping it opens the drive.
 */
@Composable
fun LatestDriveCard(
    trip: DriveTrip,
    useMetric: Boolean,
    isDarkTheme: Boolean,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (isRallyUi) {
        RallyLatestDriveCard(trip, useMetric, isDarkTheme, onOpen, modifier)
    } else {
        MinimalLatestDriveCard(trip, useMetric, isDarkTheme, onOpen, modifier)
    }
}

private fun tripDate(trip: DriveTrip, pattern: String): String {
    val ts = trip.createdAt ?: trip.updatedAt ?: Timestamp.now()
    return SimpleDateFormat(pattern, Locale.US).format(ts.toDate())
}

// ---------------------------------------------------------------------------------------------
// Minimal

@Composable
private fun MinimalLatestDriveCard(
    trip: DriveTrip,
    useMetric: Boolean,
    isDarkTheme: Boolean,
    onOpen: () -> Unit,
    modifier: Modifier
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onOpen,
        shape = RoundedCornerShape(14.dp),
        color = scheme.surface,
        border = BorderStroke(1.dp, scheme.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .testTag("latest_drive_card")
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Latest drive",
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant
                    )
                    Text(
                        text = trip.title.ifBlank { "Recorded drive" },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = tripDate(trip, "EEE, MMM d · h:mm a"),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = scheme.surface,
                    border = BorderStroke(1.dp, scheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("Replay", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, modifier = Modifier.size(14.dp))
                    }
                }
            }

            RouteMapPicture(
                trip = trip,
                mapStyle = MapStyle.MINIMAL,
                isDarkTheme = isDarkTheme,
                height = 210.dp,
                bottomPadFraction = 0.14f,
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(scheme.surfaceVariant)
            ) { start, end, path ->
                // Quiet route: a halo, then the line in the theme color; hollow start, solid end.
                drawPath(path, scheme.surface, style = Stroke(9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                drawPath(path, scheme.primary, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                drawCircle(scheme.surface, 7.dp.toPx(), start)
                drawCircle(scheme.primary, 7.dp.toPx(), start, style = Stroke(2.5.dp.toPx()))
                drawCircle(scheme.surface, 8.dp.toPx(), end)
                drawCircle(scheme.onSurface, 5.5.dp.toPx(), end)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                MinimalStat("Distance", UnitFormatter.formatDistance(trip.distanceMeters, useMetric))
                MinimalDivider()
                MinimalStat("Time", UnitFormatter.formatDuration(trip.durationSeconds))
                MinimalDivider()
                MinimalStat("Top speed", "${UnitFormatter.formatSpeedInt(trip.maxSpeedMph, useMetric)} ${UnitFormatter.speedUnit(useMetric)}")
                MinimalDivider()
                MinimalStat("Alerts", "${trip.speedLimitViolations}")
            }
        }
    }
}

@Composable
private fun RowScope.MinimalStat(label: String, value: String) {
    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun MinimalDivider() {
    Box(
        modifier = Modifier
            .padding(horizontal = 8.dp)
            .width(1.dp)
            .height(30.dp)
            .background(MaterialTheme.colorScheme.outlineVariant)
    )
}

// ---------------------------------------------------------------------------------------------
// Rally

@Composable
private fun RallyLatestDriveCard(
    trip: DriveTrip,
    useMetric: Boolean,
    isDarkTheme: Boolean,
    onOpen: () -> Unit,
    modifier: Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val accent = scheme.primary
    Surface(
        onClick = onOpen,
        shape = rallyCutShape(18.dp),
        color = Color(0xFF101114),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.55f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("latest_drive_card")
    ) {
        Column {
            Box {
                RouteMapPicture(
                    trip = trip,
                    mapStyle = MapStyle.RALLY,
                    isDarkTheme = isDarkTheme,
                    height = 250.dp,
                    bottomPadFraction = 0.36f,
                    modifier = Modifier.background(Color(0xFF26361C))
                ) { start, end, path ->
                    // Stage line: dark outline, accent fill, white dashes down the middle.
                    drawPath(path, Color(0xCC000000), style = Stroke(10.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                    drawPath(path, accent, style = Stroke(6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                    drawPath(
                        path,
                        Color.White.copy(alpha = 0.85f),
                        style = Stroke(
                            1.5.dp.toPx(),
                            cap = StrokeCap.Butt,
                            pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 6.dp.toPx()))
                        )
                    )
                    drawStartGate(start)
                    drawCheckeredFlag(end)
                }
                // Fade the bottom of the picture into the card for the title.
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.45f to Color.Transparent,
                                1f to Color(0xF2101114)
                            )
                        )
                )
                // Stage tag, top left.
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .clip(SlantedShape(8.dp))
                            .background(accent)
                            .padding(horizontal = 14.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = "LATEST STAGE",
                            style = RallyLabelStyle.copy(fontSize = 11.sp, letterSpacing = 1.6.sp),
                            color = scheme.onPrimary
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .clip(SlantedShape(8.dp))
                            .background(Color(0xCC101114))
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = tripDate(trip, "MMM d · h:mm a").uppercase(),
                            style = RallyLabelStyle.copy(fontSize = 11.sp, letterSpacing = 1.2.sp),
                            color = Color.White
                        )
                    }
                }
                // Title over the faded bottom.
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 16.dp, end = 16.dp, bottom = 10.dp)
                ) {
                    RallyLiveryStripes(modifier = Modifier.width(120.dp).height(6.dp), color = accent)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = trip.title.ifBlank { "Recorded drive" }.uppercase(),
                        style = MaterialTheme.typography.headlineSmall.copy(fontStyle = FontStyle.Italic),
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            CheckerStrip(modifier = Modifier.fillMaxWidth().height(6.dp))

            // Split-time style readout.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RallySplit("DIST", UnitFormatter.formatDistance(trip.distanceMeters, useMetric), Color.White)
                RallySplit("TIME", UnitFormatter.formatDuration(trip.durationSeconds), Color.White)
                RallySplit("TOP", "${UnitFormatter.formatSpeedInt(trip.maxSpeedMph, useMetric)}", accent, UnitFormatter.speedUnit(useMetric))
                RallySplit(
                    "PEN",
                    "${trip.speedLimitViolations}",
                    if (trip.speedLimitViolations > 0) Color(0xFFFF5A4F) else Color(0xFF4ADE80)
                )
            }
        }
    }
}

@Composable
private fun RowScope.RallySplit(label: String, value: String, color: Color, unit: String? = null) {
    Column(
        modifier = Modifier
            .weight(1f)
            .clip(SlantedShape(6.dp))
            .background(Color(0xFF1B1D22))
            .padding(horizontal = 10.dp, vertical = 7.dp)
    ) {
        RallyCaption(label, color = Color(0xFF9CA3AF))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(fontStyle = FontStyle.Italic),
                fontWeight = FontWeight.ExtraBold,
                color = color,
                maxLines = 1
            )
            if (unit != null) {
                Spacer(Modifier.width(2.dp))
                Text(unit, style = RallyLabelStyle.copy(fontSize = 9.sp), color = Color(0xFF9CA3AF), modifier = Modifier.padding(bottom = 2.dp))
            }
        }
    }
}

/** Two rows of small black and white squares, like a finish flag laid along the card. */
@Composable
private fun CheckerStrip(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val cell = size.height / 2
        var x = 0f
        var i = 0
        while (x < size.width) {
            drawRect(if (i % 2 == 0) Color.White else Color(0xFF111111), Offset(x, 0f), Size(cell, cell))
            drawRect(if (i % 2 == 0) Color(0xFF111111) else Color.White, Offset(x, cell), Size(cell, cell))
            x += cell
            i++
        }
    }
}

private fun DrawScope.drawStartGate(at: Offset) {
    val r = 9.dp.toPx()
    drawCircle(Color(0xFF111111), r + 2.dp.toPx(), at)
    drawCircle(Color(0xFF22C55E), r, at)
    // Small white "go" chevron.
    val p = Path().apply {
        moveTo(at.x - r * 0.25f, at.y - r * 0.45f)
        lineTo(at.x + r * 0.35f, at.y)
        lineTo(at.x - r * 0.25f, at.y + r * 0.45f)
    }
    drawPath(p, Color.White, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.drawCheckeredFlag(at: Offset) {
    val pole = 22.dp.toPx()
    val w = 18.dp.toPx()
    val h = 12.dp.toPx()
    val top = at.y - pole
    drawLine(Color(0xFF111111), at, Offset(at.x, top), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
    drawRect(Color(0xFF111111), Offset(at.x - 1, top - 1), Size(w + 2, h + 2))
    val cols = 4
    val rows = 3
    val cw = w / cols
    val ch = h / rows
    for (cx in 0 until cols) for (cy in 0 until rows) {
        drawRect(
            if ((cx + cy) % 2 == 0) Color.White else Color(0xFF111111),
            Offset(at.x + cx * cw, top + cy * ch),
            Size(cw, ch)
        )
    }
    drawCircle(Color(0xFF111111), 3.dp.toPx(), at)
}

// ---------------------------------------------------------------------------------------------
// Map picture

/**
 * A real map picture of the trip's area (rendered off-screen by MapLibre in [mapStyle]) with the
 * route drawn on top by [drawRoute], which gets the start point, end point and route path in
 * pixels. Until the picture is ready (or with no network) the route still shows on a plain
 * background.
 */
@Composable
private fun RouteMapPicture(
    trip: DriveTrip,
    mapStyle: MapStyle,
    isDarkTheme: Boolean,
    height: Dp,
    bottomPadFraction: Float,
    modifier: Modifier = Modifier,
    drawRoute: DrawScope.(start: Offset, end: Offset, path: Path) -> Unit
) {
    val points = remember(trip.id, trip.routePoints) {
        trip.parsedRoutePoints().filter { it.lat != 0.0 || it.lng != 0.0 }.map { it.lat to it.lng }
    }
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
    ) {
        val wDp = maxWidth.value.toDouble()
        val hDp = maxHeight.value.toDouble()
        val frame = remember(points, wDp, hDp, bottomPadFraction) {
            RouteSnapshotFrame.fit(points, wDp, hDp, padFraction = 0.12, bottomPadFraction = bottomPadFraction.toDouble())
        }
        val bitmap = rememberRouteSnapshot(frame, mapStyle, isDarkTheme)
        bitmap?.let {
            Image(
                bitmap = it.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize()
            )
        }
        if (frame != null && points.size >= 2) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val density = this.density
                fun px(p: Pair<Double, Double>): Offset {
                    val (x, y) = frame.project(p.first, p.second)
                    return Offset((x * density).toFloat(), (y * density).toFloat())
                }
                val path = Path()
                points.forEachIndexed { i, p ->
                    val o = px(p)
                    if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
                }
                drawRoute(px(points.first()), px(points.last()), path)
            }
        } else if (points.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Flag, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private val snapshotCache = object : LinkedHashMap<String, Bitmap>(8, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean = size > 6
}

/** Renders the map for [frame] off-screen once and keeps the picture (cached per trip view). */
@Composable
private fun rememberRouteSnapshot(frame: RouteSnapshotFrame?, mapStyle: MapStyle, isDarkTheme: Boolean): Bitmap? {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val accent = MaterialTheme.colorScheme.primary
    val surface = MaterialTheme.colorScheme.background
    val key = frame?.let {
        "${mapStyle.name}_${isDarkTheme}_${"%.5f".format(Locale.US, it.centerLat)}_${"%.5f".format(Locale.US, it.centerLng)}_" +
            "${"%.3f".format(Locale.US, it.zoom)}_${it.widthDp.toInt()}x${it.heightDp.toInt()}_${accent.value}"
    }
    var bitmap by remember(key) { mutableStateOf(key?.let { snapshotCache[it] }) }
    DisposableEffect(key) {
        if (frame == null || key == null || bitmap != null) return@DisposableEffect onDispose { }
        var snapshotter: MapSnapshotter? = null
        try {
            MapLibre.getInstance(context.applicationContext)
            val json = MapLibreStyleBuilder.build(
                mapStyle, isDarkTheme, buildings3d = false, accent = accent, surface = surface, oldGraphics = !hasVulkan(context)
            )
            var builder = Style.Builder().fromJson(json)
            if (mapStyle == MapStyle.RALLY) {
                builder = builder
                    .withImage(MapLibreStyleBuilder.IMAGE_RALLY_DIRT, RallyTextures.dirt(isDarkTheme))
                    .withImage(MapLibreStyleBuilder.IMAGE_RALLY_GRASS, RallyTextures.grass(isDarkTheme))
            }
            val options = MapSnapshotter.Options(frame.widthDp.toInt().coerceAtLeast(1), frame.heightDp.toInt().coerceAtLeast(1))
                .withStyleBuilder(builder)
                .withCameraPosition(
                    CameraPosition.Builder()
                        .target(LatLng(frame.centerLat, frame.centerLng))
                        .zoom(frame.zoom)
                        .bearing(0.0)
                        .tilt(0.0)
                        .build()
                )
                .withPixelRatio(density)
                .withLogo(false)
            snapshotter = MapSnapshotter(context, options).also { s ->
                s.start({ snapshot ->
                    val bmp = snapshot.bitmap
                    snapshotCache[key] = bmp
                    bitmap = bmp
                }, { _ -> /* No picture (offline): the route still shows on the plain background. */ })
            }
        } catch (e: Exception) {
            android.util.Log.d("LatestDriveCard", "Map picture skipped: ${e.message}")
        }
        onDispose { snapshotter?.cancel() }
    }
    return bitmap
}

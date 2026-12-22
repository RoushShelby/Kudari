package com.kudari.app.ui.components

import com.kudari.app.ui.theme.kudariShadow
import com.kudari.app.ui.theme.kudariShape
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Spring
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kudari.app.model.RouteLineColor
import com.kudari.app.model.RouteLineStyle
import com.kudari.app.model.RoutePointSample
import com.kudari.app.model.SpeedSample
import com.kudari.app.model.UnitFormatter
import com.kudari.app.ui.theme.HyperMint
import com.kudari.app.ui.theme.SignalCrimson
import com.kudari.app.ui.theme.SolarAmber
import com.kudari.app.ui.theme.TelemetryNumberStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

data class GForceVectorPoint(
    val elapsedSeconds: Long,
    val lateralG: Double,
    val longitudinalG: Double,
    val totalG: Double
)

/**
 * Resolves signed Lateral G (+Right / -Left) and Longitudinal G (+Accel / -Brake) for every sample.
 * Uses recorded sensor/fused G-forces when available, and seamlessly derives realistic Lat/Lon G
 * from speed deltas + GPS route heading changes for trips recorded prior to 2D G-force capture.
 */
fun resolveGForceTimeline(
    samples: List<SpeedSample>,
    routePoints: List<RoutePointSample>
): List<GForceVectorPoint> {
    if (samples.isEmpty()) return emptyList()

    val hasRecorded2D = samples.any { abs(it.lateralG) > 0.005 || abs(it.longitudinalG) > 0.005 }
    if (hasRecorded2D) {
        return samples.map { s ->
            val latG = s.lateralG.coerceIn(-2.0, 2.0)
            val lonG = s.longitudinalG.coerceIn(-2.0, 2.0)
            val total = max(hypot(latG, lonG), UnitFormatter.ms2ToG(s.accelerationMs2)).coerceIn(0.0, 2.5)
            GForceVectorPoint(s.elapsedSeconds, latG, lonG, total)
        }
    }

    // Derive signed Lon G (dv/dt) and Lat G (v * dHeading / dt) for legacy trips
    val bearings = if (routePoints.size >= 2) {
        List(routePoints.size) { i ->
            val a = routePoints[(i - 1).coerceAtLeast(0)]
            val b = routePoints[(i + 1).coerceAtMost(routePoints.lastIndex)]
            val phi1 = Math.toRadians(a.lat)
            val phi2 = Math.toRadians(b.lat)
            val dLon = Math.toRadians(b.lng - a.lng)
            val y = sin(dLon) * cos(phi2)
            val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLon)
            ((Math.toDegrees(atan2(y, x)) + 360.0) % 360.0)
        }
    } else {
        emptyList()
    }

    return samples.mapIndexed { idx, s ->
        val prev = samples[(idx - 1).coerceAtLeast(0)]
        val dt = (s.elapsedSeconds - prev.elapsedSeconds).coerceAtLeast(1L).toDouble()
        val prevMs = prev.speedMph / 2.23693629
        val currMs = s.speedMph / 2.23693629
        var lonG = ((currMs - prevMs) / dt / UnitFormatter.GRAVITY_MS2).coerceIn(-1.5, 1.5)

        var latG = 0.0
        if (bearings.size >= 2 && samples.size >= 2) {
            val fracPrev = ((idx - 1).coerceAtLeast(0).toDouble() / samples.lastIndex) * bearings.lastIndex
            val fracCurr = (idx.toDouble() / samples.lastIndex) * bearings.lastIndex
            val bPrev = bearings[fracPrev.roundToInt().coerceIn(0, bearings.lastIndex)]
            val bCurr = bearings[fracCurr.roundToInt().coerceIn(0, bearings.lastIndex)]
            var dHeading = bCurr - bPrev
            while (dHeading > 180.0) dHeading -= 360.0
            while (dHeading < -180.0) dHeading += 360.0
            val avgMs = (prevMs + currMs) * 0.5
            latG = ((avgMs * Math.toRadians(dHeading) / dt) / UnitFormatter.GRAVITY_MS2).coerceIn(-1.5, 1.5)
        }

        // Preserve recorded scalar acceleration magnitude if GPS-derived vector was smaller
        val recordedG = UnitFormatter.ms2ToG(s.accelerationMs2)
        val vecMag = hypot(latG, lonG)
        if (recordedG > vecMag + 0.02 && vecMag < 0.05) {
            val sign = if (currMs >= prevMs) 1.0 else -1.0
            lonG = (sign * recordedG).coerceIn(-1.5, 1.5)
        }
        val total = max(hypot(latG, lonG), recordedG).coerceIn(0.0, 2.5)
        GForceVectorPoint(s.elapsedSeconds, latG, lonG, total)
    }
}

/**
 * Interactive Speeding Profile Graph with an ALWAYS-VISIBLE inspected point & live Lat/Lon G
 * readout (no tap required first!), plus smooth tap and horizontal drag scrubbing synchronized
 * with the Map Replay and Traction Circle.
 */
@Composable
fun SpeedProfileGraph(
    samples: List<SpeedSample>,
    gForceTimeline: List<GForceVectorPoint>,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit,
    useMetric: Boolean,
    modifier: Modifier = Modifier,
    /** Called when a tap or drag on the graph is released. */
    onScrubEnd: () -> Unit = {}
) {
    val primaryAccent = MaterialTheme.colorScheme.primary
    val scrubberColor = MaterialTheme.colorScheme.onSurface
    val safeIndex = if (samples.isEmpty()) 0 else selectedIndex.coerceIn(0, samples.lastIndex)

    Surface(
        shape = kudariShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .testTag("speed_profile_graph_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Title, then the legend on its own line, so neither gets squeezed into wrapping.
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Column {
                    Text(
                        text = "SPEEDING PROFILE GRAPH",
                        style = MaterialTheme.typography.labelSmall,
                        color = primaryAccent
                    )
                    Text(
                        text = "Speed vs. Active Limit Over Time",
                        style = MaterialTheme.typography.titleMedium
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    LegendDot(color = primaryAccent, label = "Speed")
                    LegendDot(color = SignalCrimson, label = "Over")
                    LegendDot(color = SolarAmber, label = "Limit")
                }
            }

            // Always-visible inspected point banner (no initial tap needed!)
            val inspected = samples.getOrNull(safeIndex)
            val inspectedG = gForceTimeline.getOrNull(safeIndex)
            if (inspected != null) {
                val isOver = inspected.limitKnown && inspected.speedMph > inspected.speedLimitMph + 0.5
                Surface(
                    shape = kudariShape(8.dp),
                    color = if (isOver) MaterialTheme.colorScheme.errorContainer
                    else MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.testTag("speed_graph_inspected_banner")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "t=${UnitFormatter.formatDuration(inspected.elapsedSeconds)}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Speed: ${UnitFormatter.formatSpeedDecimal(inspected.speedMph, useMetric)}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (isOver) SignalCrimson else primaryAccent
                            )
                            Text(
                                text = if (inspected.limitKnown) {
                                    "Limit: ${UnitFormatter.formatSpeedInt(inspected.speedLimitMph, useMetric)} ${UnitFormatter.speedUnit(useMetric)}"
                                } else {
                                    "Limit: --"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = SolarAmber
                            )
                        }
                        if (inspectedG != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Lat G: ${UnitFormatter.formatSignedG(inspectedG.lateralG)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = HyperMint
                                )
                                Text(
                                    text = "Lon G: ${UnitFormatter.formatSignedG(inspectedG.longitudinalG)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SolarAmber
                                )
                                Text(
                                    text = "Total: ${UnitFormatter.formatGValue(inspectedG.totalG)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }

            if (samples.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No speed telemetry points recorded for this drive.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                val maxSpeedVal = max(
                    samples.maxOf { if (it.limitKnown) max(it.speedMph, it.speedLimitMph) else it.speedMph } * 1.15,
                    40.0
                )
                val gridColor = MaterialTheme.colorScheme.outlineVariant

                fun updateIndexFromX(x: Float, width: Int) {
                    if (width <= 0) return
                    val idx = if (samples.size >= 2) {
                        ((x / width.toFloat()).coerceIn(0f, 1f) * samples.lastIndex).roundToInt()
                    } else {
                        0
                    }
                    onSelectIndex(idx)
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(190.dp)
                ) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(samples) {
                                detectTapGestures { offset ->
                                    updateIndexFromX(offset.x, size.width)
                                    onScrubEnd()
                                }
                            }
                            .pointerInput(samples) {
                                detectHorizontalDragGestures(
                                    onDragEnd = { onScrubEnd() },
                                    onDragCancel = { onScrubEnd() }
                                ) { change, _ ->
                                    change.consume()
                                    updateIndexFromX(change.position.x, size.width)
                                }
                            }
                    ) {
                        val padLeft = 10.dp.toPx()
                        val padRight = 10.dp.toPx()
                        val padTop = 12.dp.toPx()
                        val padBottom = 14.dp.toPx()
                        val chartW = (size.width - padLeft - padRight).coerceAtLeast(1f)
                        val chartH = (size.height - padTop - padBottom).coerceAtLeast(1f)

                        for (g in 0..3) {
                            val y = padTop + chartH * (g / 3f)
                            drawLine(
                                color = gridColor.copy(alpha = 0.6f),
                                start = Offset(padLeft, y),
                                end = Offset(size.width - padRight, y),
                                strokeWidth = 1.dp.toPx()
                            )
                        }

                        fun xFor(index: Int): Float {
                            if (samples.size <= 1) return padLeft + chartW / 2f
                            return padLeft + (index.toFloat() / samples.lastIndex.toFloat()) * chartW
                        }

                        fun yFor(mph: Double): Float {
                            val ratio = (mph / maxSpeedVal).toFloat().coerceIn(0f, 1f)
                            return padTop + chartH * (1f - ratio)
                        }

                        val speedLinePath = Path()
                        val areaPath = Path()
                        val limitPath = Path()

                        var limitPenDown = false
                        samples.forEachIndexed { idx, s ->
                            val x = xFor(idx)
                            val ySpeed = yFor(s.speedMph)
                            if (idx == 0) {
                                speedLinePath.moveTo(x, ySpeed)
                                areaPath.moveTo(x, padTop + chartH)
                                areaPath.lineTo(x, ySpeed)
                            } else {
                                speedLinePath.lineTo(x, ySpeed)
                                areaPath.lineTo(x, ySpeed)
                            }
                            // The limit line has gaps where no limit was known.
                            if (s.limitKnown) {
                                val yLimit = yFor(s.speedLimitMph)
                                if (limitPenDown) limitPath.lineTo(x, yLimit) else limitPath.moveTo(x, yLimit)
                            }
                            limitPenDown = s.limitKnown
                        }

                        if (samples.size >= 2) {
                            areaPath.lineTo(xFor(samples.lastIndex), padTop + chartH)
                            areaPath.close()

                            drawPath(
                                path = areaPath,
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        primaryAccent.copy(alpha = 0.30f),
                                        primaryAccent.copy(alpha = 0.02f)
                                    ),
                                    startY = padTop,
                                    endY = padTop + chartH
                                )
                            )

                            // Violation spans shaded in crimson, built into one reused path
                            // instead of a new path per span.
                            val vPath = Path()
                            for (i in 1 until samples.size) {
                                val prev = samples[i - 1]
                                val curr = samples[i]
                                if (prev.limitKnown && curr.limitKnown &&
                                    (prev.speedMph > prev.speedLimitMph || curr.speedMph > curr.speedLimitMph)
                                ) {
                                    val x1 = xFor(i - 1)
                                    val x2 = xFor(i)
                                    vPath.apply {
                                        reset()
                                        moveTo(x1, yFor(prev.speedLimitMph))
                                        lineTo(x1, yFor(max(prev.speedMph, prev.speedLimitMph)))
                                        lineTo(x2, yFor(max(curr.speedMph, curr.speedLimitMph)))
                                        lineTo(x2, yFor(curr.speedLimitMph))
                                        close()
                                    }
                                    drawPath(path = vPath, color = SignalCrimson.copy(alpha = 0.36f))
                                }
                            }

                            // Dashed Speed Limit line
                            drawPath(
                                path = limitPath,
                                color = SolarAmber,
                                style = Stroke(
                                    width = 2.dp.toPx(),
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
                                )
                            )

                            // Smooth continuous color-transitioning speed curve
                            for (i in 1 until samples.size) {
                                val prev = samples[i - 1]
                                val curr = samples[i]
                                val p1 = Offset(xFor(i - 1), yFor(prev.speedMph))
                                val p2 = Offset(xFor(i), yFor(curr.speedMph))
                                val c1 = if (prev.limitKnown) speedHeatmapColor(prev.speedMph, prev.speedLimitMph) else primaryAccent
                                val c2 = if (curr.limitKnown) speedHeatmapColor(curr.speedMph, curr.speedLimitMph) else primaryAccent
                                drawLine(
                                    brush = Brush.linearGradient(listOf(c1, c2), start = p1, end = p2),
                                    start = p1,
                                    end = p2,
                                    strokeWidth = 3.2.dp.toPx(),
                                    cap = StrokeCap.Round
                                )
                            }
                        } else {
                            val single = samples.first()
                            drawCircle(
                                color = primaryAccent,
                                radius = 5.dp.toPx(),
                                center = Offset(xFor(0), yFor(single.speedMph))
                            )
                        }

                        // Peak speed beacon
                        val peakIdx = samples.indices.maxByOrNull { samples[it].speedMph } ?: 0
                        val peakPt = Offset(xFor(peakIdx), yFor(samples[peakIdx].speedMph))
                        drawCircle(color = Color.White, radius = 5.dp.toPx(), center = peakPt)
                        drawCircle(color = SignalCrimson, radius = 3.dp.toPx(), center = peakPt)

                        // Always-visible scrubber line & glowing marker at safeIndex
                        val sx = xFor(safeIndex)
                        val sy = yFor(samples[safeIndex].speedMph)
                        drawLine(
                            color = scrubberColor.copy(alpha = 0.65f),
                            start = Offset(sx, padTop),
                            end = Offset(sx, padTop + chartH),
                            strokeWidth = 1.6.dp.toPx()
                        )
                        drawCircle(
                            color = Color(0xFF22FF44).copy(alpha = 0.28f),
                            radius = 10.dp.toPx(),
                            center = Offset(sx, sy)
                        )
                        drawCircle(color = Color.White, radius = 6.dp.toPx(), center = Offset(sx, sy))
                        drawCircle(color = Color(0xFF22FF44), radius = 3.8.dp.toPx(), center = Offset(sx, sy))
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "00:00",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Drag or tap to scrub • Peak ${UnitFormatter.formatSpeedDecimal(samples.maxOf { it.speedMph }, useMetric)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = UnitFormatter.formatDuration(samples.last().elapsedSeconds),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/**
 * Motorsport Traction Circle G-Force Graph modeled after telemetry cockpit circles:
 * - Dark glass telemetry card (no title text over the ring)
 * - Concentric crisp white 0.5G & 1.0G (auto-scaled) circles + full vertical & horizontal crosshairs
 * - No trail or time span: the dot glides smoothly to the G-force at the current time
 * - Bright glowing lime-green dot (#22FF44) with white border indicating current Lat/Lon G
 * - Live Lat G (Left/Right), Lon G (Accel/Brake), Total G, and Peak G readouts synchronized
 *   with the Speeding Profile Graph and Drive Replay.
 */
@Composable
fun TractionCircleGraph(
    gForceTimeline: List<GForceVectorPoint>,
    avgAccelMs2: Double,
    maxAccelMs2: Double,
    selectedIndex: Int,
    modifier: Modifier = Modifier
) {
    val safeIndex = if (gForceTimeline.isEmpty()) 0 else selectedIndex.coerceIn(0, gForceTimeline.lastIndex)
    val currentPoint = gForceTimeline.getOrNull(safeIndex)
        ?: GForceVectorPoint(0L, 0.0, 0.0, 0.0)

    // Spring-follow the selected sample so the dot glides between 1 Hz samples instead of jumping.
    val animatedLatG by animateFloatAsState(
        targetValue = currentPoint.lateralG.toFloat(),
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessLow),
        label = "tractionLatG"
    )
    val animatedLonG by animateFloatAsState(
        targetValue = currentPoint.longitudinalG.toFloat(),
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessLow),
        label = "tractionLonG"
    )

    val peakG = remember(gForceTimeline, maxAccelMs2) {
        val fromTimeline = gForceTimeline.maxOfOrNull { it.totalG } ?: 0.0
        max(fromTimeline, UnitFormatter.ms2ToG(maxAccelMs2))
    }
    val outerRingG = remember(peakG) {
        when {
            peakG > 1.35 -> 2.0
            peakG > 0.92 -> 1.5
            else -> 1.0
        }
    }
    val innerRingG = outerRingG * 0.5

    val axisTextPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(185, 226, 232, 240)
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
    }

    Surface(
        shape = kudariShape(12.dp),
        color = Color(0xFF101318),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
        shadowElevation = kudariShadow(2.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("traction_circle_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Top bar: Motorsport title + Avg / Peak G badges
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "G-FORCE TELEMETRY",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF22FF44),
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Avg ${UnitFormatter.formatGForce(avgAccelMs2)} • Peak ${UnitFormatter.formatGValue(peakG)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFFCBD5E1)
                )
            }

            // Main Traction Circle HUD Panel matching the Assetto Corsa circle layout
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(kudariShape(10.dp))
                    .background(
                        Brush.radialGradient(
                            colors = listOf(Color(0xFF1A2029), Color(0xFF0D1015))
                        )
                    )
                    .border(1.dp, Color.White.copy(alpha = 0.12f), kudariShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                // Centered Traction Circle Canvas
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.76f)
                        .aspectRatio(1f)
                        .align(Alignment.Center)
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val outerRadius = (size.minDimension / 2f) - 10.dp.toPx()
                        val innerRadius = outerRadius * 0.5f

                        // Outer & inner concentric crisp white circles
                        drawCircle(
                            color = Color.White.copy(alpha = 0.90f),
                            radius = outerRadius,
                            center = center,
                            style = Stroke(width = 1.6.dp.toPx())
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = 0.80f),
                            radius = innerRadius,
                            center = center,
                            style = Stroke(width = 1.3.dp.toPx())
                        )

                        // Full vertical (Lon G) & horizontal (Lat G) white crosshairs
                        drawLine(
                            color = Color.White.copy(alpha = 0.85f),
                            start = Offset(center.x - outerRadius, center.y),
                            end = Offset(center.x + outerRadius, center.y),
                            strokeWidth = 1.2.dp.toPx()
                        )
                        drawLine(
                            color = Color.White.copy(alpha = 0.85f),
                            start = Offset(center.x, center.y - outerRadius),
                            end = Offset(center.x, center.y + outerRadius),
                            strokeWidth = 1.2.dp.toPx()
                        )

                        // Subtle ring scale & axis captions
                        drawIntoCanvas { canvas ->
                            val nc = canvas.nativeCanvas
                            axisTextPaint.textSize = 9.5.dp.toPx()
                            nc.drawText(
                                String.format(Locale.US, "%.1fG", innerRingG),
                                center.x + innerRadius * 0.72f,
                                center.y - 4.dp.toPx(),
                                axisTextPaint
                            )
                            nc.drawText(
                                String.format(Locale.US, "%.1fG", outerRingG),
                                center.x + outerRadius - 14.dp.toPx(),
                                center.y - 4.dp.toPx(),
                                axisTextPaint
                            )
                        }

                        fun gToOffset(latG: Double, lonG: Double): Offset {
                            val nx = (latG / outerRingG).toFloat()
                            val ny = (-lonG / outerRingG).toFloat() // +LonG (Accel) UP, -LonG (Brake) DOWN
                            val mag = hypot(nx.toDouble(), ny.toDouble()).toFloat()
                            val clampedScale = if (mag > 1f) 1f / mag else 1f
                            return Offset(
                                x = center.x + nx * clampedScale * outerRadius,
                                y = center.y + ny * clampedScale * outerRadius
                            )
                        }

                        if (gForceTimeline.isNotEmpty()) {
                            // Glowing lime-green live G-force dot, gliding to the current sample
                            val activeOff = gToOffset(animatedLatG.toDouble(), animatedLonG.toDouble())
                            drawCircle(
                                color = Color(0xFF22FF44).copy(alpha = 0.30f),
                                radius = 12.dp.toPx(),
                                center = activeOff
                            )
                            drawCircle(
                                color = Color.White,
                                radius = 7.2.dp.toPx(),
                                center = activeOff
                            )
                            drawCircle(
                                color = Color(0xFF22FF44),
                                radius = 5.4.dp.toPx(),
                                center = activeOff
                            )
                        }
                    }
                }

                // Bottom-right axis key
                Column(
                    modifier = Modifier.align(Alignment.BottomEnd),
                    horizontalAlignment = Alignment.End
                ) {
                    Text(
                        text = "↑ ACCEL / ↓ BRAKE",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                        color = Color(0xFF94A3B8)
                    )
                    Text(
                        text = "← LEFT / RIGHT →",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                        color = Color(0xFF94A3B8)
                    )
                }
            }

            // Live Lat / Lon / Combined G-Force Readout Strip for the selected graph point
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(kudariShape(8.dp))
                    .background(Color(0xFF181D26))
                    .border(1.dp, Color.White.copy(alpha = 0.10f), kudariShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                GForceMetricPill(
                    label = "LAT G (${if (currentPoint.lateralG >= 0) "R" else "L"})",
                    value = UnitFormatter.formatSignedG(currentPoint.lateralG),
                    color = Color(0xFF22FF44)
                )
                GForceMetricPill(
                    label = "LON G (${if (currentPoint.longitudinalG >= 0) "ACC" else "BRK"})",
                    value = UnitFormatter.formatSignedG(currentPoint.longitudinalG),
                    color = SolarAmber
                )
                GForceMetricPill(
                    label = "COMBINED",
                    value = UnitFormatter.formatGValue(currentPoint.totalG),
                    color = Color.White
                )
            }
        }
    }
}

@Composable
private fun GForceMetricPill(label: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
            color = Color(0xFF94A3B8)
        )
        Text(
            text = value,
            style = TelemetryNumberStyle.copy(fontSize = 15.sp),
            color = color
        )
    }
}

@Composable
fun SpeedComplianceDistribution(
    samples: List<SpeedSample>,
    modifier: Modifier = Modifier
) {
    // Only seconds with a real limit count; the rest say nothing about keeping to it.
    val known = samples.filter { it.limitKnown }
    val total = known.size.coerceAtLeast(1)
    val safeCount = known.count { it.speedMph <= it.speedLimitMph - 3.0 }
    val cautionCount = known.count { it.speedMph > it.speedLimitMph - 3.0 && it.speedMph <= it.speedLimitMph + 0.5 }
    val overCount = known.count { it.speedMph > it.speedLimitMph + 0.5 }

    val safePct = (safeCount * 100f / total)
    val cautionPct = (cautionCount * 100f / total)
    val overPct = (overCount * 100f / total)

    Surface(
        shape = kudariShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "SPEED COMPLIANCE BREAKDOWN",
                style = MaterialTheme.typography.labelSmall,
                color = HyperMint
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(14.dp)
                    .clip(kudariShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                if (safePct > 0f) {
                    Box(
                        modifier = Modifier
                            .weight(safePct.coerceAtLeast(1f))
                            .fillMaxSize()
                            .background(HyperMint)
                    )
                }
                if (cautionPct > 0f) {
                    Box(
                        modifier = Modifier
                            .weight(cautionPct.coerceAtLeast(1f))
                            .fillMaxSize()
                            .background(SolarAmber)
                    )
                }
                if (overPct > 0f) {
                    Box(
                        modifier = Modifier
                            .weight(overPct.coerceAtLeast(1f))
                            .fillMaxSize()
                            .background(SignalCrimson)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                ZoneStat(color = HyperMint, label = "Within Limit", pct = safePct)
                ZoneStat(color = SolarAmber, label = "Near Limit", pct = cautionPct)
                ZoneStat(color = SignalCrimson, label = "Over Limit", pct = overPct)
            }
        }
    }
}

@Composable
fun RoutePreviewCanvas(
    points: List<RoutePointSample>,
    lineStyle: RouteLineStyle,
    lineColor: RouteLineColor,
    speedLimitMph: Double = 45.0,
    modifier: Modifier = Modifier,
    /** Start and end dots; only the most recent drives show them, so the list stays calm. */
    showEndpoints: Boolean = true
) {
    val previewBg = MaterialTheme.colorScheme.surfaceVariant
    val previewGrid = MaterialTheme.colorScheme.outlineVariant

    Canvas(
        modifier = modifier
            .clip(kudariShape(12.dp))
            .background(previewBg)
    ) {
        val step = 28.dp.toPx()
        var x = 0f
        while (x < size.width) {
            drawLine(previewGrid, Offset(x, 0f), Offset(x, size.height), 1f)
            x += step
        }
        var y = 0f
        while (y < size.height) {
            drawLine(previewGrid, Offset(0f, y), Offset(size.width, y), 1f)
            y += step
        }

        if (points.size < 2) {
            val center = Offset(size.width / 2f, size.height / 2f)
            drawCircle(color = lineColor.color.copy(alpha = 0.25f), radius = 16.dp.toPx(), center = center)
            drawCircle(color = lineColor.color, radius = 5.dp.toPx(), center = center)
            return@Canvas
        }

        val minLat = points.minOf { it.lat }
        val maxLat = points.maxOf { it.lat }
        val minLng = points.minOf { it.lng }
        val maxLng = points.maxOf { it.lng }
        val latSpan = (maxLat - minLat).coerceAtLeast(0.0005)
        val lngSpan = (maxLng - minLng).coerceAtLeast(0.0005)

        val pad = 16.dp.toPx()
        val drawW = (size.width - pad * 2f).coerceAtLeast(1f)
        val drawH = (size.height - pad * 2f).coerceAtLeast(1f)

        val mapped = points.map { pt ->
            val nx = ((pt.lng - minLng) / lngSpan).toFloat()
            val ny = 1f - ((pt.lat - minLat) / latSpan).toFloat()
            Offset(pad + nx * drawW, pad + ny * drawH) to pt.speedMph
        }

        drawInterchangeableRouteLine(
            points = mapped,
            lineStyle = lineStyle,
            baseColor = lineColor.color,
            strokeWidthPx = 4.dp.toPx(),
            speedLimitMph = speedLimitMph
        )

        if (showEndpoints) {
            drawCircle(color = HyperMint, radius = 4.5.dp.toPx(), center = mapped.first().first)
            drawCircle(color = SignalCrimson, radius = 4.5.dp.toPx(), center = mapped.last().first)
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun ZoneStat(color: Color, label: String, pct: Float) {
    Column(horizontalAlignment = Alignment.Start) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(color)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = String.format(Locale.US, "%.0f%%", pct),
            style = MaterialTheme.typography.titleMedium,
            color = color
        )
    }
}

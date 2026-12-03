package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.example.model.RouteLineColor
import com.example.model.RouteLineStyle
import com.example.model.RoutePointSample
import com.example.model.SpeedSample
import com.example.model.UnitFormatter
import com.example.ui.theme.HyperMint
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.SolarAmber
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

@Composable
fun SpeedProfileGraph(
    samples: List<SpeedSample>,
    useMetric: Boolean,
    modifier: Modifier = Modifier
) {
    var selectedIndex by remember(samples) { mutableStateOf<Int?>(null) }

    val primaryAccent = MaterialTheme.colorScheme.primary
    val scrubberColor = MaterialTheme.colorScheme.onSurface

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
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
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LegendDot(color = primaryAccent, label = "Speed")
                    LegendDot(color = SignalCrimson, label = "Violation")
                    LegendDot(color = SolarAmber, label = "Limit")
                }
            }

            val inspected = selectedIndex?.let { samples.getOrNull(it) }
            if (inspected != null) {
                val isOver = inspected.speedMph > inspected.speedLimitMph + 0.5
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isOver) MaterialTheme.colorScheme.errorContainer
                    else MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "t=${UnitFormatter.formatDuration(inspected.elapsedSeconds)}",
                            style = MaterialTheme.typography.labelMedium
                        )
                        Text(
                            text = "Speed: ${UnitFormatter.formatSpeedDecimal(inspected.speedMph, useMetric)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isOver) SignalCrimson else primaryAccent
                        )
                        Text(
                            text = "Limit: ${UnitFormatter.formatSpeedInt(inspected.speedLimitMph, useMetric)} ${UnitFormatter.speedUnit(useMetric)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = SolarAmber
                        )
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
                    samples.maxOf { max(it.speedMph, it.speedLimitMph) } * 1.15,
                    40.0
                )
                val gridColor = MaterialTheme.colorScheme.outlineVariant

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
                                    if (samples.size >= 2) {
                                        val frac = (offset.x / size.width).coerceIn(0f, 1f)
                                        selectedIndex = (frac * (samples.lastIndex)).roundToInt()
                                    } else {
                                        selectedIndex = 0
                                    }
                                }
                            }
                    ) {
                        val padLeft = 10.dp.toPx()
                        val padRight = 10.dp.toPx()
                        val padTop = 12.dp.toPx()
                        val padBottom = 14.dp.toPx()
                        val chartW = (size.width - padLeft - padRight).coerceAtLeast(1f)
                        val chartH = (size.height - padTop - padBottom).coerceAtLeast(1f)

                        // Horizontal reference gridlines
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

                        // Build speed area fill & curve
                        val speedLinePath = Path()
                        val areaPath = Path()
                        val limitPath = Path()

                        samples.forEachIndexed { idx, s ->
                            val x = xFor(idx)
                            val ySpeed = yFor(s.speedMph)
                            val yLimit = yFor(s.speedLimitMph)
                            if (idx == 0) {
                                speedLinePath.moveTo(x, ySpeed)
                                areaPath.moveTo(x, padTop + chartH)
                                areaPath.lineTo(x, ySpeed)
                                limitPath.moveTo(x, yLimit)
                            } else {
                                speedLinePath.lineTo(x, ySpeed)
                                areaPath.lineTo(x, ySpeed)
                                limitPath.lineTo(x, yLimit)
                            }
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

                            // Shade violation spans above the limit in Signal Crimson
                            for (i in 1 until samples.size) {
                                val prev = samples[i - 1]
                                val curr = samples[i]
                                if (prev.speedMph > prev.speedLimitMph || curr.speedMph > curr.speedLimitMph) {
                                    val x1 = xFor(i - 1)
                                    val x2 = xFor(i)
                                    val vPath = Path().apply {
                                        moveTo(x1, yFor(prev.speedLimitMph))
                                        lineTo(x1, yFor(max(prev.speedMph, prev.speedLimitMph)))
                                        lineTo(x2, yFor(max(curr.speedMph, curr.speedLimitMph)))
                                        lineTo(x2, yFor(curr.speedLimitMph))
                                        close()
                                    }
                                    drawPath(path = vPath, color = SignalCrimson.copy(alpha = 0.36f))
                                }
                            }

                            // Dashed Speed Limit Threshold line
                            drawPath(
                                path = limitPath,
                                color = SolarAmber,
                                style = Stroke(
                                    width = 2.dp.toPx(),
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
                                )
                            )

                            // Crisp speed telemetry curve (segment colored crimson when violating)
                            for (i in 1 until samples.size) {
                                val prev = samples[i - 1]
                                val curr = samples[i]
                                val isViolating = curr.speedMph > curr.speedLimitMph + 0.5
                                drawLine(
                                    color = if (isViolating) SignalCrimson else primaryAccent,
                                    start = Offset(xFor(i - 1), yFor(prev.speedMph)),
                                    end = Offset(xFor(i), yFor(curr.speedMph)),
                                    strokeWidth = 3.dp.toPx(),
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
                        drawCircle(color = Color.White, radius = 5.5.dp.toPx(), center = peakPt)
                        drawCircle(color = SignalCrimson, radius = 3.5.dp.toPx(), center = peakPt)

                        // Interactive scrubber vertical line
                        selectedIndex?.let { idx ->
                            if (idx in samples.indices) {
                                val sx = xFor(idx)
                                val sy = yFor(samples[idx].speedMph)
                                drawLine(
                                    color = scrubberColor.copy(alpha = 0.55f),
                                    start = Offset(sx, padTop),
                                    end = Offset(sx, padTop + chartH),
                                    strokeWidth = 1.5.dp.toPx()
                                )
                                drawCircle(color = Color.White, radius = 6.dp.toPx(), center = Offset(sx, sy))
                                drawCircle(color = primaryAccent, radius = 3.5.dp.toPx(), center = Offset(sx, sy))
                            }
                        }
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
                        text = "Tap graph to inspect • Peak ${UnitFormatter.formatSpeedDecimal(samples.maxOf { it.speedMph }, useMetric)}",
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

@Composable
fun AccelerationProfileGraph(
    samples: List<SpeedSample>,
    avgAccelMs2: Double,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "ACCELERATION TELEMETRY",
                        style = MaterialTheme.typography.labelSmall,
                        color = SolarAmber
                    )
                    Text(
                        text = "Linear Acceleration (m/s²)",
                        style = MaterialTheme.typography.titleMedium
                    )
                }
                Text(
                    text = "Avg ${UnitFormatter.formatAccel(avgAccelMs2)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = SolarAmber
                )
            }

            if (samples.isEmpty()) {
                Text(
                    text = "No acceleration telemetry recorded.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                val maxA = max(samples.maxOf { it.accelerationMs2 } * 1.2, 3.0)
                val benchmarkColor = MaterialTheme.colorScheme.onSurface
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(110.dp)
                ) {
                    val barCount = samples.size.coerceAtMost(60)
                    val step = max(1, samples.size / barCount)
                    val condensed = samples.filterIndexed { index, _ -> index % step == 0 }.take(60)
                    val slotW = size.width / condensed.size.coerceAtLeast(1)
                    val barW = (slotW * 0.68f).coerceAtLeast(2f)

                    condensed.forEachIndexed { idx, s ->
                        val ratio = (s.accelerationMs2 / maxA).toFloat().coerceIn(0.03f, 1f)
                        val h = size.height * ratio
                        val color = when {
                            s.accelerationMs2 >= 3.2 -> SignalCrimson
                            s.accelerationMs2 >= 1.8 -> SolarAmber
                            else -> HyperMint
                        }
                        drawRoundRect(
                            color = color,
                            topLeft = Offset(idx * slotW + (slotW - barW) / 2f, size.height - h),
                            size = Size(barW, h),
                            cornerRadius = CornerRadius(4f, 4f)
                        )
                    }

                    // Average acceleration benchmark line
                    val avgY = size.height * (1f - (avgAccelMs2 / maxA).toFloat().coerceIn(0f, 1f))
                    drawLine(
                        color = benchmarkColor.copy(alpha = 0.55f),
                        start = Offset(0f, avgY),
                        end = Offset(size.width, avgY),
                        strokeWidth = 1.5.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                    )
                }
            }
        }
    }
}

@Composable
fun SpeedComplianceDistribution(
    samples: List<SpeedSample>,
    modifier: Modifier = Modifier
) {
    val total = samples.size.coerceAtLeast(1)
    val safeCount = samples.count { it.speedMph <= it.speedLimitMph - 3.0 }
    val cautionCount = samples.count { it.speedMph > it.speedLimitMph - 3.0 && it.speedMph <= it.speedLimitMph + 0.5 }
    val overCount = samples.count { it.speedMph > it.speedLimitMph + 0.5 }

    val safePct = (safeCount * 100f / total)
    val cautionPct = (cautionCount * 100f / total)
    val overPct = (overCount * 100f / total)

    Surface(
        shape = RoundedCornerShape(20.dp),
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
                    .clip(RoundedCornerShape(8.dp))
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
    modifier: Modifier = Modifier
) {
    val previewBg = MaterialTheme.colorScheme.surfaceVariant
    val previewGrid = MaterialTheme.colorScheme.outlineVariant

    Canvas(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(previewBg)
    ) {
        // Subtle stage grid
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
            // Draw single anchor beacon if stationary / short recording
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

        // Start & finish pins
        drawCircle(color = HyperMint, radius = 4.5.dp.toPx(), center = mapped.first().first)
        drawCircle(color = SignalCrimson, radius = 4.5.dp.toPx(), center = mapped.last().first)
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
            color = MaterialTheme.colorScheme.onSurfaceVariant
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

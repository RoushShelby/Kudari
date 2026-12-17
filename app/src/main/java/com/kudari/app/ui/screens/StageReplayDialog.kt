package com.kudari.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kudari.app.data.SavedStage
import com.kudari.app.data.TracePoint
import com.kudari.app.navigation.formatStageTime
import com.kudari.app.ui.theme.HyperMint
import com.kudari.app.ui.theme.SolarAmber
import com.kudari.app.ui.theme.TelemetryNumberStyle
import com.kudari.app.ui.theme.kudariShape
import kotlinx.coroutines.delay
import kotlin.math.cos

/**
 * S2 replay: the best run and the latest run of a stage drawn together, with a car for each
 * moving on the same clock, so you see where the time was won or lost.
 */
@Composable
fun StageReplayDialog(stage: SavedStage, onDismiss: () -> Unit) {
    val best = stage.bestTrace
    val last = stage.lastTrace
    val endMs = maxOf(best.lastOrNull()?.tMs ?: 0L, last.lastOrNull()?.tMs ?: 0L).coerceAtLeast(1L)
    var playing by remember { mutableStateOf(true) }
    var tMs by remember { mutableFloatStateOf(0f) }
    // Plays at 8x, so a 2-minute stage replays in 15 seconds.
    LaunchedEffect(playing) {
        while (playing) {
            delay(33L)
            tMs += 33f * REPLAY_SPEED
            if (tMs >= endMs) {
                tMs = endMs.toFloat()
                playing = false
            }
        }
    }
    val bestAt = TracePoint.at(best, tMs.toLong())
    val lastAt = TracePoint.at(last, tMs.toLong())
    val gapMs = gapAt(best, last, tMs.toLong())

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stage.name, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1.1f)
                        .clip(kudariShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .testTag("stage_replay_canvas")
                ) {
                    ReplayCanvas(best, last, bestAt, lastAt)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Legend(HyperMint, "Best ${stage.bestTimeMs?.let { formatStageTime(it) } ?: "--"}")
                    Legend(SolarAmber, "Latest ${stage.lastTimeMs?.let { formatStageTime(it) } ?: "--"}")
                }
                Text(
                    text = formatStageTime(tMs.toLong()) + (gapMs?.let { g ->
                        val sign = if (g <= 0) "-" else "+"
                        "   latest $sign${formatGhostDelta(kotlin.math.abs(g))}"
                    } ?: ""),
                    style = TelemetryNumberStyle,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Slider(
                    value = tMs / endMs,
                    onValueChange = {
                        playing = false
                        tMs = it * endMs
                    }
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (tMs >= endMs) tMs = 0f
                playing = !playing
            }) { Text(if (playing) "Pause" else "Play") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

private const val REPLAY_SPEED = 8f

/**
 * How far behind (positive) or ahead (negative) the latest run is at [tMs]: the best run's time
 * to the point the latest run has reached, compared with [tMs]. Null when either run is missing.
 */
internal fun gapAt(best: List<TracePoint>, last: List<TracePoint>, tMs: Long): Long? {
    if (best.size < 2 || last.size < 2) return null
    val here = TracePoint.at(last, tMs) ?: return null
    // Nearest best-run point to where the latest run is now.
    val nearest = best.minByOrNull { (it.lat - here.lat) * (it.lat - here.lat) + (it.lng - here.lng) * (it.lng - here.lng) } ?: return null
    return tMs - nearest.tMs
}

@Composable
private fun Legend(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(color))
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun ReplayCanvas(best: List<TracePoint>, last: List<TracePoint>, bestAt: TracePoint?, lastAt: TracePoint?) {
    val all = best + last
    if (all.size < 2) {
        Text(
            "Drive this stage twice to compare runs.",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(16.dp)
        )
        return
    }
    val minLat = all.minOf { it.lat }
    val maxLat = all.maxOf { it.lat }
    val minLng = all.minOf { it.lng }
    val maxLng = all.maxOf { it.lng }
    val cosLat = cos(Math.toRadians((minLat + maxLat) / 2.0))
    val outline = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier = Modifier.fillMaxWidth().aspectRatio(1.1f)) {
        val pad = 18.dp.toPx()
        val spanX = ((maxLng - minLng) * cosLat).coerceAtLeast(1e-6)
        val spanY = (maxLat - minLat).coerceAtLeast(1e-6)
        val scale = minOf((size.width - pad * 2) / spanX, (size.height - pad * 2) / spanY)
        val ox = (size.width - spanX * scale) / 2.0
        val oy = (size.height - spanY * scale) / 2.0
        fun at(p: TracePoint) = Offset(
            (ox + (p.lng - minLng) * cosLat * scale).toFloat(),
            (oy + (maxLat - p.lat) * scale).toFloat()
        )
        fun line(points: List<TracePoint>, color: Color, width: Float) {
            if (points.size < 2) return
            val path = Path()
            points.forEachIndexed { i, p -> val o = at(p); if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y) }
            drawPath(path, color, style = Stroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        line(best, outline, 9.dp.toPx())
        line(best, HyperMint, 3.dp.toPx())
        line(last, SolarAmber.copy(alpha = 0.85f), 2.dp.toPx())
        bestAt?.let { drawCircle(Color.White, 7.dp.toPx(), at(it)); drawCircle(HyperMint, 5.dp.toPx(), at(it)) }
        lastAt?.let { drawCircle(Color.White, 7.dp.toPx(), at(it)); drawCircle(SolarAmber, 5.dp.toPx(), at(it)) }
    }
}

package com.kudari.app.ui.components

import com.kudari.app.ui.theme.kudariShadow
import com.kudari.app.ui.theme.kudariShape
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kudari.app.navigation.PaceNote
import com.kudari.app.navigation.PaceNoteGrade
import com.kudari.app.navigation.PaceNoteGrader
import com.kudari.app.navigation.PaceNoteGuidance
import com.kudari.app.navigation.PaceSignGeometry

/**
 * Rally pace-note sign: a tilted rounded square in the corner's severity colour with the corner
 * arrow and its call (6, Sq, Hp...), beside the distance to the turn and the road name.
 */
@Composable
fun PaceNoteBanner(
    guidance: PaceNoteGuidance,
    useMetric: Boolean,
    rerouting: Boolean,
    modifier: Modifier = Modifier
) {
    val accent by animateColorAsState(
        targetValue = Color(guidance.note.grade.colorArgb),
        label = "paceNoteAccent"
    )
    Surface(
        shape = kudariShape(14.dp),
        color = Color(0xF20B0F17),
        border = BorderStroke(1.5.dp, accent.copy(alpha = 0.55f)),
        shadowElevation = kudariShadow(6.dp),
        modifier = modifier.testTag("pace_note_banner")
    ) {
        Row(
            modifier = Modifier.padding(start = 10.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            PaceNoteSign(note = guidance.note, size = 74.dp)
            Column(
                modifier = Modifier.widthIn(max = 250.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    text = when {
                        rerouting || guidance.offRoute -> "Rerouting…"
                        else -> PaceNoteGrader.formatDistance(guidance.distanceToTurnMeters, useMetric)
                    },
                    style = TextStyle(
                        fontSize = 30.sp,
                        lineHeight = 32.sp,
                        fontWeight = FontWeight.Black,
                        fontStyle = FontStyle.Italic
                    ),
                    color = if (rerouting || guidance.offRoute) Color(0xFFFFC21A) else Color.White,
                    maxLines = 1
                )
                val call = buildString {
                    append(guidance.note.instruction)
                    guidance.intoNote?.let { append(", then ").append(it.shortInstruction.lowercase()) }
                }
                Text(
                    text = call.uppercase(),
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontStyle = FontStyle.Italic,
                        letterSpacing = 0.6.sp
                    ),
                    color = accent,
                    // "Keep left, then turn left" needs the room; it was cut off after "then".
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = roadLine(guidance),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = Color(0xFFD4D4D8),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** Road line under the call: the road name, else where an exit or fork leads, else "Unnamed road". */
internal fun roadLine(guidance: PaceNoteGuidance): String {
    val toward = guidance.destinations?.takeIf { it.isNotBlank() }?.let { "Toward $it" }
    val exit = guidance.note.exitNumber?.takeIf { guidance.note.grade == PaceNoteGrade.EXIT }?.let { "Exit $it" }
    val main = guidance.roadName?.takeIf { it.isNotBlank() } ?: toward ?: return exit ?: "Unnamed road"
    return if (exit != null) "$exit · $main" else main
}

@Composable
fun PaceNoteSign(
    note: PaceNote,
    size: Dp,
    modifier: Modifier = Modifier
) {
    val accent = Color(note.grade.colorArgb)
    val shape = remember(note) { PaceSignGeometry.shapeFor(note) }
    val label = when (note.grade) {
        PaceNoteGrade.START -> "START"
        PaceNoteGrade.FINISH -> "FINISH"
        PaceNoteGrade.ROUNDABOUT -> note.roundaboutExit?.let { "R$it" } ?: "Rb"
        // The exit number goes on the road line ("Exit 251 · Toward ..."), keeping the arrow clear.
        PaceNoteGrade.STRAIGHT, PaceNoteGrade.KEEP, PaceNoteGrade.EXIT -> ""
        else -> note.grade.label
    }
    // A short call ("Sq", "6", "R2") sits in the sign's lower-left corner. The square shrinks
    // toward the upper right to leave that corner free, so the call never lands on the arrow.
    val shortCall = label.isNotEmpty() && label.length <= 2
    Box(modifier = modifier.size(size)) {
        Canvas(modifier = Modifier.size(size)) {
            val w = this.size.width
            val inset = w * 0.1f
            val boxSize = if (shortCall) w * 0.74f else w - inset * 2
            val left = if (shortCall) w - boxSize - w * 0.04f else inset
            val top = if (shortCall) w * 0.04f else inset
            val stroke = w * 0.065f
            // A slight forward lean, like a sign painted on a rally co-driver's screen.
            rotate(degrees = -5f) {
                drawRoundRect(
                    color = Color(0xFF2A1618).copy(alpha = 0.92f),
                    topLeft = Offset(left, top),
                    size = Size(boxSize, boxSize),
                    cornerRadius = CornerRadius(boxSize * 0.2f)
                )
                drawRoundRect(
                    color = accent,
                    topLeft = Offset(left, top),
                    size = Size(boxSize, boxSize),
                    cornerRadius = CornerRadius(boxSize * 0.2f),
                    style = Stroke(width = stroke)
                )
                fun map(p: Pair<Float, Float>) = Offset(left + p.first * boxSize, top + p.second * boxSize)
                when (note.grade) {
                    PaceNoteGrade.FINISH -> {
                        // Chequered flag block
                        val cells = 4
                        val cell = boxSize * 0.5f / cells
                        val ox = left + boxSize * 0.25f
                        val oy = top + boxSize * 0.22f
                        for (r in 0 until 3) for (c in 0 until cells) {
                            drawRect(
                                color = if ((r + c) % 2 == 0) Color.White else Color(0xFF18181B),
                                topLeft = Offset(ox + c * cell, oy + r * cell),
                                size = Size(cell, cell)
                            )
                        }
                    }
                    PaceNoteGrade.START -> {
                        drawLine(
                            color = Color(0xFF22E06B),
                            start = Offset(left + boxSize * 0.2f, top + boxSize * 0.42f),
                            end = Offset(left + boxSize * 0.8f, top + boxSize * 0.42f),
                            strokeWidth = stroke * 1.2f,
                            cap = StrokeCap.Round
                        )
                    }
                    else -> {
                        shape.roundaboutCircle?.let { (cx, cy, r) ->
                            drawCircle(
                                color = accent,
                                radius = r * boxSize,
                                center = map(cx to cy),
                                style = Stroke(width = stroke * 0.85f)
                            )
                        }
                        if (shape.otherBranch.isNotEmpty()) {
                            val other = Path()
                            shape.otherBranch.forEachIndexed { i, p ->
                                val o = map(p)
                                if (i == 0) other.moveTo(o.x, o.y) else other.lineTo(o.x, o.y)
                            }
                            drawPath(
                                path = other,
                                color = Color(PaceSignGeometry.OTHER_BRANCH_ARGB),
                                style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
                            )
                        }
                        val path = Path()
                        var penUp = true
                        shape.arrow.forEach { p ->
                            if (p.first.isNaN()) {
                                penUp = true
                            } else {
                                val o = map(p)
                                if (penUp) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
                                penUp = false
                            }
                        }
                        val tip = shape.headTip
                        val l = shape.headLeft
                        val r = shape.headRight
                        if (tip != null && l != null && r != null) {
                            val t = map(tip)
                            val lo = map(l)
                            val ro = map(r)
                            path.moveTo(lo.x, lo.y)
                            path.lineTo(t.x, t.y)
                            path.lineTo(ro.x, ro.y)
                        }
                        drawPath(
                            path = path,
                            color = accent,
                            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }
                }
            }
        }
        if (label.isNotEmpty()) {
            val isWord = label.length > 2
            // Sized from the sign, not the phone's font size setting, so it keeps its place.
            val density = LocalDensity.current
            val fontSize = with(density) { (size * if (isWord) 0.17f else 0.30f).toSp() }
            val lineHeight = with(density) { (size * if (isWord) 0.19f else 0.32f).toSp() }
            Text(
                text = label,
                style = TextStyle(
                    fontSize = fontSize,
                    lineHeight = lineHeight,
                    fontWeight = FontWeight.Black,
                    fontStyle = FontStyle.Italic,
                    color = Color.White,
                    shadow = Shadow(color = Color.Black, offset = Offset(2f, 2f), blurRadius = 4f)
                ),
                modifier = Modifier
                    .align(if (isWord) Alignment.BottomCenter else Alignment.BottomStart)
                    .padding(start = if (isWord) 0.dp else 0.dp, bottom = if (isWord) (size * 0.14f) else 0.dp)
            )
        }
    }
}

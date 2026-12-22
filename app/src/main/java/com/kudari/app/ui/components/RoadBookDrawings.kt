package com.kudari.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kudari.app.data.garage.RoadTrace
import com.kudari.app.data.roads.DriveFinds
import com.kudari.app.data.roads.RoadCorner
import com.kudari.app.data.roads.RoadEntry
import com.kudari.app.data.roads.RoadLine
import com.kudari.app.data.roads.RoadTier
import com.kudari.app.navigation.PaceNoteGrade
import com.kudari.app.ui.theme.GeistFontFamily
import com.kudari.app.ui.theme.RallyFontFamily
import com.kudari.app.ui.theme.isRallyUi
import com.kudari.app.ui.theme.kudariShape
import kotlin.math.PI
import kotlin.math.cos

/**
 * The tier's color. It is the same in every palette: a neutral one made from a photo would
 * otherwise leave the four looking alike.
 */
val RoadTier.color: Color
    get() = when (this) {
        RoadTier.STRAIGHT -> Color(0xFF7F8FA8)
        RoadTier.SWEEPER -> Color(0xFF38BDF8)
        RoadTier.TWISTY -> Color(0xFFA78BFA)
        RoadTier.TOUGE -> Color(0xFFF97316)
    }

/** [color], darkened on a light theme so words stay readable. */
val RoadTier.textColor: Color
    @Composable get() =
        if (MaterialTheme.colorScheme.background.luminance() > 0.5f) lerp(color, Color.Black, 0.35f) else color

private val TagInk = Color(0xFF09090B)

/** The tier's name on its color. Touge gets a foil shine, as the rare one. */
@Composable
fun TierTag(tier: RoadTier, modifier: Modifier = Modifier) {
    val fill = if (tier == RoadTier.TOUGE) {
        Brush.linearGradient(
            0f to Color(0xFFFB923C), 0.45f to Color(0xFFFDE68A), 0.6f to tier.color, 1f to Color(0xFFEF4444)
        )
    } else {
        SolidColor(tier.color)
    }
    val rally = isRallyUi
    Text(
        if (rally) tier.label.uppercase() else tier.label,
        color = TagInk,
        fontFamily = if (rally) RallyFontFamily else GeistFontFamily,
        fontWeight = if (rally) FontWeight.ExtraBold else FontWeight.SemiBold,
        fontStyle = if (rally) FontStyle.Italic else FontStyle.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        maxLines = 1,
        modifier = modifier
            .clip(if (rally) SlantedShape(6.dp) else kudariShape(6.dp))
            .background(fill)
            .padding(horizontal = if (rally) 11.dp else 8.dp, vertical = 2.dp)
    )
}

/** A progress bar: slanted in Rally, rounded in Minimal. */
@Composable
fun SlantBar(fraction: Float, color: Color, modifier: Modifier = Modifier) {
    val rest = MaterialTheme.colorScheme.outlineVariant
    val rally = isRallyUi
    Canvas(modifier) {
        drawBar(0f, size.width, rest, rally)
        if (fraction > 0f) drawBar(0f, (size.width * fraction.coerceAtMost(1f)).coerceAtLeast(size.height), color, rally)
    }
}

private fun DrawScope.drawBar(from: Float, to: Float, color: Color, slanted: Boolean) {
    if (!slanted) {
        val r = androidx.compose.ui.geometry.CornerRadius(minOf(size.height / 2, 4.dp.toPx()))
        drawRoundRect(color, Offset(from, 0f), Size(to - from, size.height), r)
        return
    }
    val lean = (size.height * 0.36f).coerceAtMost((to - from) / 2)
    drawPath(
        Path().apply {
            moveTo(from + lean, 0f)
            lineTo(to, 0f)
            lineTo(to - lean, size.height)
            lineTo(from, size.height)
            close()
        },
        color
    )
}

/** Twelve blocks, three for each tier, filled up to how twisty the road is. */
@Composable
fun TwistinessMeter(twistiness: Float, modifier: Modifier = Modifier) {
    val rest = MaterialTheme.colorScheme.outlineVariant
    val rally = isRallyUi
    Canvas(modifier) {
        val perTier = 3
        val blocks = RoadTier.entries.size * perTier
        val gap = 4.dp.toPx()
        val width = (size.width - gap * (blocks - 1)) / blocks
        for (i in 0 until blocks) {
            // The first block is always lit, so a dead straight road doesn't look unrated.
            val lit = i == 0 || twistiness * blocks > i
            val x = i * (width + gap)
            drawBar(x, x + width, if (lit) RoadTier.entries[i / perTier].color else rest, rally)
        }
    }
}

/** Puts map lines into a picture, north up, as large as they fit. */
private class LineFit(lines: List<RoadLine>, area: Rect) {
    private val south = lines.minOf { it.lats.min() }
    private val north = lines.maxOf { it.lats.max() }
    private val west = lines.minOf { it.lngs.min() }
    private val east = lines.maxOf { it.lngs.max() }
    private val narrow = cos((south + north) / 2 * PI / 180)
    private val scale = minOf(
        area.width / ((east - west) * narrow).coerceAtLeast(MIN_SPAN),
        area.height / (north - south).coerceAtLeast(MIN_SPAN)
    )
    private val center = area.center

    fun at(lat: Double, lng: Double) = Offset(
        (center.x + (lng - (west + east) / 2) * narrow * scale).toFloat(),
        (center.y - (lat - (south + north) / 2) * scale).toFloat()
    )

    fun path(lines: List<RoadLine>) = Path().apply {
        for (line in lines) for (i in line.lats.indices) {
            val p = at(line.lats[i], line.lngs[i])
            if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
        }
    }

    private companion object {
        const val MIN_SPAN = 0.0005
    }
}

private fun round(width: Float, effect: PathEffect? = null) =
    Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = effect)

private val DrawScope.canvasRect get() = Rect(Offset.Zero, size)

/** A road's shape, small. */
@Composable
fun RoadThumbnail(road: RoadEntry, modifier: Modifier = Modifier) {
    val ground = MaterialTheme.colorScheme.background
    val rest = MaterialTheme.colorScheme.outline
    Canvas(modifier.clip(kudariShape(6.dp)).background(ground)) {
        val fit = LineFit(road.driven + road.notDriven, canvasRect.deflate(8.dp.toPx()))
        drawPath(fit.path(road.notDriven), rest.copy(alpha = 0.6f), style = round(1.6.dp.toPx()))
        drawPath(fit.path(road.driven), road.tier.color, style = round(2.6.dp.toPx()))
    }
}

/**
 * A road drawn like a rally stage: the driven part in its color, the rest dashed, and pace notes
 * on its tightest corners.
 */
@Composable
fun StageMap(road: RoadEntry, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    val rally = isRallyUi
    val signText = TextStyle(
        color = TagInk,
        fontFamily = if (rally) RallyFontFamily else GeistFontFamily,
        fontWeight = if (rally) FontWeight.ExtraBold else FontWeight.SemiBold,
        fontStyle = if (rally) FontStyle.Italic else FontStyle.Normal,
        fontSize = 13.sp
    )
    val tightest = remember(road) { tightestCorners(road.corners) }
    Canvas(modifier.background(scheme.background)) {
        val step = 38.dp.toPx()
        var x = step
        while (x < size.width) {
            drawLine(scheme.outlineVariant.copy(alpha = 0.35f), Offset(x, 0f), Offset(x, size.height))
            x += step
        }
        var y = step
        while (y < size.height) {
            drawLine(scheme.outlineVariant.copy(alpha = 0.35f), Offset(0f, y), Offset(size.width, y))
            y += step
        }

        val fit = LineFit(road.driven + road.notDriven, canvasRect.deflate(38.dp.toPx()))
        val left = fit.path(road.notDriven)
        val done = fit.path(road.driven)
        drawPath(left, scheme.surface, style = round(9.dp.toPx()))
        val dash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 8.dp.toPx()))
        drawPath(left, scheme.onSurfaceVariant.copy(alpha = 0.7f), style = round(3.5.dp.toPx(), dash))
        drawPath(done, Color.Black.copy(alpha = 0.55f), style = round(9.dp.toPx()))
        drawPath(done, road.tier.color, style = round(5.5.dp.toPx()))

        road.ends?.let { (start, finish) ->
            val from = fit.at(start.lat, start.lng)
            drawCircle(Color.Black.copy(alpha = 0.7f), 8.dp.toPx(), from)
            drawCircle(Color(0xFF22C55E), 6.dp.toPx(), from)
            // An endless road has no finish line.
            if (road.totalMeters != null) drawFinishFlag(fit.at(finish.lat, finish.lng), scheme.onSurface)
        }

        val taken = ArrayList<Rect>()
        for (corner in tightest) {
            val at = fit.at(corner.lat, corner.lng)
            val label = measurer.measure(corner.grade.label, signText)
            val sign = Size(label.size.width + 16.dp.toPx(), label.size.height + 4.dp.toPx())
            // Away from the middle of the picture, where the road is least likely to be.
            val toRight = at.x >= size.width / 2
            val middle = Offset(at.x + (if (toRight) 1 else -1) * (sign.width / 2 + 12.dp.toPx()), at.y - 12.dp.toPx())
            val box = Rect(Offset(middle.x - sign.width / 2, middle.y - sign.height / 2), sign)
            if (taken.any { it.overlaps(box.inflate(4.dp.toPx())) }) continue
            if (box.left < 0 || box.top < 0 || box.right > size.width || box.bottom > size.height) continue
            taken += box
            drawCircle(Color.White, 3.dp.toPx(), at)
            val lean = if (rally) 5.dp.toPx() else 0f
            drawPath(
                Path().apply {
                    moveTo(box.left + lean, box.top)
                    lineTo(box.right, box.top)
                    lineTo(box.right - lean, box.bottom)
                    lineTo(box.left, box.bottom)
                    close()
                },
                Color(corner.grade.colorArgb)
            )
            drawText(label, topLeft = Offset(middle.x - label.size.width / 2f, middle.y - label.size.height / 2f))
        }
    }
}

private fun DrawScope.drawFinishFlag(at: Offset, pole: Color) {
    val square = 5.dp.toPx()
    val top = at.y - 20.dp.toPx()
    drawLine(pole, at, Offset(at.x, top), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
    for (col in 0 until 4) for (row in 0 until 2) {
        drawRect(
            if ((col + row) % 2 == 0) Color.White else Color(0xFF111111),
            Offset(at.x + col * square, top + row * square),
            Size(square, square)
        )
    }
}

/** The corners worth a sign: hairpins first, then by grade, and none right next to another. */
internal fun tightestCorners(corners: List<RoadCorner>, most: Int = 6): List<RoadCorner> {
    fun rank(grade: PaceNoteGrade) = when (grade) {
        PaceNoteGrade.HAIRPIN -> 0
        PaceNoteGrade.SQUARE, PaceNoteGrade.ONE -> 1
        PaceNoteGrade.TWO -> 2
        PaceNoteGrade.THREE -> 3
        PaceNoteGrade.FOUR -> 4
        else -> 5
    }
    val picked = ArrayList<RoadCorner>()
    for (corner in corners.sortedBy { rank(it.grade) }) {
        if (picked.size == most) break
        if (picked.none { RoadTrace.metersBetween(it.lat, it.lng, corner.lat, corner.lng) < 150.0 }) picked += corner
    }
    return picked
}

/** A road drawn on the map, in one color. */
class MapRoad(val lats: DoubleArray, val lngs: DoubleArray, val color: Color) {
    val north = lats.maxOrNull() ?: 0.0
    val south = lats.minOrNull() ?: 0.0
    val east = lngs.maxOrNull() ?: 0.0
    val west = lngs.minOrNull() ?: 0.0
}

/**
 * Draws [roads] as smooth lines. A road comes in many short pieces, so every outline goes under
 * every color: outlined one by one, their ends would show up as dots along the road.
 */
fun DrawScope.drawRoads(roads: List<MapRoad>, toScreen: (Double, Double) -> Offset) {
    val outline = Path()
    val byColor = LinkedHashMap<Color, Path>()
    for (road in roads) {
        if (road.lats.isEmpty()) continue
        val corner = toScreen(road.north, road.west)
        val opposite = toScreen(road.south, road.east)
        if (opposite.x < 0 || opposite.y < 0 || corner.x > size.width || corner.y > size.height) continue
        val fill = byColor.getOrPut(road.color) { Path() }
        for (i in road.lats.indices) {
            val at = toScreen(road.lats[i], road.lngs[i])
            if (i == 0) {
                outline.moveTo(at.x, at.y)
                fill.moveTo(at.x, at.y)
            } else {
                outline.lineTo(at.x, at.y)
                fill.lineTo(at.x, at.y)
            }
        }
    }
    drawPath(outline, Color.Black.copy(alpha = 0.7f), style = round(6.dp.toPx()))
    for ((color, fill) in byColor) drawPath(fill, color, style = round(3.6.dp.toPx()))
}

/** A drive's route in gray, with the roads it found in their colors. */
@Composable
fun DriveFindsPicture(finds: DriveFinds, route: RoadLine, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Canvas(modifier.background(scheme.background)) {
        if (route.lats.size < 2) return@Canvas
        val fit = LineFit(listOf(route), canvasRect.deflate(24.dp.toPx()))
        drawPath(fit.path(listOf(route)), scheme.outline, style = round(4.dp.toPx()))
        // Only what this drive covered: later drives may have added more of the same road.
        drawPath(fit.path(finds.roads.flatMap { it.driven }), Color.Black.copy(alpha = 0.55f), style = round(8.dp.toPx()))
        for (find in finds.roads.asReversed()) {
            drawPath(fit.path(find.driven), find.entry.tier.color, style = round(5.dp.toPx()))
        }
        fun end(i: Int, color: Color) {
            val at = fit.at(route.lats[i], route.lngs[i])
            drawCircle(Color.White, 7.dp.toPx(), at)
            drawCircle(color, 5.dp.toPx(), at)
        }
        end(0, Color(0xFF22C55E))
        end(route.lats.lastIndex, Color(0xFFEF4444))
    }
}

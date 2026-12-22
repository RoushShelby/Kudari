package com.kudari.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.DrawStyle
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kudari.app.ui.theme.ThinFontFamily
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

/** What is written on the back of a card, from top to bottom. A line the driver left empty is not there. */
internal fun cardBackLines(driver: String, handle: String?, miles: Double, sinceMs: Long, useMetric: Boolean): List<String> {
    val distance = garageDistance(miles, useMetric)
    val unit = if (useMetric) "km" else if (distance == "1") "mile" else "miles"
    val since = SimpleDateFormat("MMM yyyy", Locale.getDefault()).format(Date(sinceMs))
    return listOfNotNull(driver.takeIf { it.isNotBlank() }, handle, "$distance $unit \u00B7 driving since $since")
}

/**
 * The back of a car's card, after the driver's own sketch: a road coming down from snowy
 * mountains and their mist into the Kudari name, with thin [lines] under it. It stands upright in the middle.
 */
@Composable
internal fun CardBack(lines: List<String>, modifier: Modifier = Modifier) {
    val picked = GarageAccent
    val art = remember(picked) { CardBackArt(picked) }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxWidth()
            .background(GaragePanel)
            .padding(vertical = 14.dp)
    ) {
        BoxWithConstraints(
            Modifier
                .widthIn(max = 270.dp)
                .fillMaxWidth()
                .aspectRatio(CARD_W / CARD_H)
                .testTag("garage_card_back")
                .clearAndSetSemantics { contentDescription = "Back of the card. " + lines.joinToString(". ") }
                .drawBehind { with(art) { draw() } }
        ) {
            val scale = maxWidth / CARD_W.dp
            val density = LocalDensity.current
            // The phone's text size is left out, or the words would grow out of the card.
            CompositionLocalProvider(LocalDensity provides Density(density.density * scale, 1f)) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                    modifier = Modifier
                        .offset(x = 28.dp, y = 316.dp)
                        .size((CARD_W - 56).dp, 72.dp)
                ) {
                    lines.forEachIndexed { i, line ->
                        val last = i == lines.lastIndex
                        Text(
                            line,
                            color = if (last) art.paper.copy(alpha = 0.85f) else art.paper,
                            fontFamily = ThinFontFamily,
                            fontSize = if (last) 11.sp else if (line.startsWith("@")) 12.sp else 14.sp,
                            lineHeight = if (last) 15.sp else 18.sp,
                            letterSpacing = 0.2.sp,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/** The drawing, in the driver's [accent] on black, whatever the app's theme. All of it is in [CARD_W] by [CARD_H] units. */
private class CardBackArt(picked: Color) {
    // Dark accents would disappear on the black card.
    val accent = if (picked.luminance() < 0.12f) lerp(picked, Color.White, 0.6f) else picked
    val paper = lerp(accent, Color(0xFFF4F4F2), if (accent.isNearlyGray() && accent.luminance() > 0.5f) 0f else 0.9f)

    private val road = path(ROAD)
    private val roadMiddle = path(ROAD_MIDDLE)
    private val word = path(WORD)
    private val mountains = listOf(
        Mountain(95f, 147f, 56f, 132f, 213f, 0.36f, floatArrayOf(-5f, 4f, -6f, 3f)),
        Mountain(204f, 145f, 166f, 243f, 213f, 0.36f, floatArrayOf(4f, -6f, 4f, -5f)),
        Mountain(150f, 122f, 101f, 198f, 218f, 0.42f, floatArrayOf(-7f, 5f, -9f, 6f, -8f, 3f))
    )

    fun DrawScope.draw() = scale(size.width / CARD_W, pivot = Offset.Zero) {
        box(0.6f, 16f, lerp(INK, accent, 0.18f))
        box(0.6f, 16f, accent, Stroke(1.1f))
        box(13f, 11f, accent)
        box(22f, 7f, INK)
        box(22f, 7f, Brush.radialGradient(listOf(accent.copy(alpha = 0.16f), Color.Transparent), MOON, 120f))
        STARS.forEach { (x, y, width) ->
            rotate(-10f, Offset(x, y)) {
                drawLine(paper.copy(alpha = 0.8f), Offset(x, y), Offset(x + width, y), 0.9f, StrokeCap.Round)
            }
        }
        drawCircle(paper.copy(alpha = 0.55f), 40f, MOON, style = Stroke(0.8f))
        drawCircle(lerp(INK, accent, 0.76f), 31f, MOON)
        mountains.forEach { drawMountain(it) }
        // The ground is dark, and so are the feet of the mountains.
        drawRect(
            Brush.verticalGradient(0f to Color.Transparent, 0.4f to INK, 1f to Color.Transparent, startY = 188f, endY = 250f),
            Offset(22f, 188f),
            Size(CARD_W - 44, 62f)
        )
        drawPath(road, fadingRoad(INK), style = Stroke(5f))
        drawPath(road, fadingRoad(lerp(INK, accent, 0.14f)))
        drawPath(road, fadingRoad(paper), style = Stroke(1.1f, join = StrokeJoin.Round))
        drawPath(
            roadMiddle,
            fadingRoad(paper.copy(alpha = 0.8f)),
            style = Stroke(0.9f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f)))
        )
        MIST.forEach { drawPuff(it) }
        WISPS.forEach { wisp ->
            val color = paper.copy(alpha = wisp.strength)
            drawPath(
                wisp.path,
                Brush.horizontalGradient(0f to paper.copy(alpha = 0f), 0.45f to color, 1f to paper.copy(alpha = 0f), startX = wisp.from.x, endX = wisp.to.x)
            )
        }
        drawPath(word, INK, style = Stroke(5f, join = StrokeJoin.Round))
        drawPath(word, paper)
    }

    /** The road starts inside the mist and ends behind the name. */
    private fun fadingRoad(color: Color): Brush {
        val clear = color.copy(alpha = 0f)
        return Brush.verticalGradient(0f to clear, 0.15f to color, 0.54f to color, 1f to clear, startY = 207f, endY = 292f)
    }

    private fun DrawScope.drawPuff(puff: Puff) = withTransform({
        translate(puff.x, puff.y)
        rotate(puff.tilt, Offset.Zero)
        scale(puff.halfWidth, puff.halfHeight, Offset.Zero)
    }) {
        val color = paper.copy(alpha = puff.strength)
        val brush = Brush.radialGradient(
            0f to color,
            0.5f to color.copy(alpha = puff.strength * 0.55f),
            1f to color.copy(alpha = 0f),
            center = Offset.Zero,
            radius = 1f
        )
        drawCircle(brush, 1f, Offset.Zero)
    }

    private fun DrawScope.drawMountain(m: Mountain) {
        drawPath(m.face, lerp(INK, accent, 0.12f))
        drawPath(m.shade, lerp(INK, accent, 0.06f))
        drawPath(m.snow, paper)
        drawPath(m.ridge, paper, style = Stroke(0.9f, join = StrokeJoin.Round))
    }

    private fun DrawScope.box(inset: Float, corner: Float, color: Color, style: DrawStyle = Fill) =
        drawRoundRect(color, Offset(inset, inset), Size(CARD_W - inset * 2, CARD_H - inset * 2), CornerRadius(corner), style)

    private fun DrawScope.box(inset: Float, corner: Float, brush: Brush) =
        drawRoundRect(brush, Offset(inset, inset), Size(CARD_W - inset * 2, CARD_H - inset * 2), CornerRadius(corner))
}

/** A mountain with its tip, the ends of its foot, and [snow] down to a share of its height, with a jagged edge. */
private class Mountain(tipX: Float, tipY: Float, left: Float, right: Float, foot: Float, snowLine: Float, jags: FloatArray) {
    val face = lines(left to foot, tipX to tipY, right to foot)
    val ridge = lines(left to foot, tipX to tipY, right to foot, close = false)
    val shade = (foot - tipY).let { h ->
        lines(tipX to tipY, tipX + 3 to tipY + h * 0.4f, tipX - 4 to tipY + h * 0.7f, tipX + 4 to foot, right to foot)
    }
    val snow: Path

    init {
        val a = Offset(tipX + (left - tipX) * snowLine, tipY + (foot - tipY) * snowLine)
        val b = Offset(tipX + (right - tipX) * snowLine * 1.05f, tipY + (foot - tipY) * snowLine * 1.05f)
        val edge = jags.mapIndexed { i, jag ->
            val t = (i + 1f) / (jags.size + 1)
            (a.x + (b.x - a.x) * t) to (a.y + (b.y - a.y) * t + jag)
        }
        snow = lines(tipX to tipY, a.x to a.y, *edge.toTypedArray(), b.x to b.y)
    }
}

/** One soft, tilted oval of mist. */
private class Puff(val x: Float, val y: Float, val halfWidth: Float, val halfHeight: Float, val tilt: Float, val strength: Float)

/** A thin streak in the mist along a curve, widest halfway. */
private class Wisp(val from: Offset, bend: Offset, val to: Offset, halfHeight: Float, val strength: Float) {
    val path: Path

    init {
        val curve = (0..WISP_STEPS).map { i ->
            val t = i.toFloat() / WISP_STEPS
            from * ((1 - t) * (1 - t)) + bend * (2 * t * (1 - t)) + to * (t * t)
        }
        val half = (0..WISP_STEPS).map { i -> halfHeight * sin(PI * i / WISP_STEPS).coerceAtLeast(0.0).pow(1.2).toFloat() }
        val top = curve.mapIndexed { i, at -> at.x to at.y - half[i] }
        val bottom = curve.mapIndexed { i, at -> at.x to at.y + half[i] * 0.7f }
        path = lines(*(top + bottom.reversed()).toTypedArray())
    }
}

private fun lines(vararg points: Pair<Float, Float>, close: Boolean = true) = Path().apply {
    points.forEachIndexed { i, (x, y) -> if (i == 0) moveTo(x, y) else lineTo(x, y) }
    if (close) close()
}

private fun path(data: String): Path = PathParser().parsePathString(data).toPath()

private fun Color.isNearlyGray(): Boolean = maxOf(red, green, blue) - minOf(red, green, blue) < 0.15f

private const val CARD_W = 300f
private const val CARD_H = 420f
private val INK = Color(0xFF0C0C0B)
private val MOON = Offset(150f, 134f)

private const val WISP_STEPS = 24

/** The mist, a little thicker on the left and thinning out as it rises to the right. */
private val MIST = listOf(
    Puff(150f, 206f, 74f, 13f, -9f, 0.34f),
    Puff(86f, 208f, 26f, 8f, 2f, 0.38f),
    Puff(106f, 206f, 28f, 12f, 0f, 0.5f),
    Puff(124f, 208f, 30f, 13f, 0f, 0.62f),
    Puff(144f, 204f, 30f, 14f, -6f, 0.6f),
    Puff(163f, 201f, 28f, 12f, -12f, 0.52f),
    Puff(181f, 195f, 26f, 10.5f, -18f, 0.46f),
    Puff(198f, 188f, 24f, 8.5f, -22f, 0.4f),
    Puff(214f, 180f, 20f, 6f, -26f, 0.34f),
    Puff(132f, 215f, 40f, 7f, -2f, 0.3f),
    Puff(176f, 206f, 34f, 6f, -14f, 0.2f)
)

private val WISPS = listOf(
    Wisp(Offset(66f, 212f), Offset(140f, 219f), Offset(204f, 190f), 1.5f, 0.5f),
    Wisp(Offset(120f, 199f), Offset(170f, 195f), Offset(240f, 162f), 1.3f, 0.45f)
)

/** Where each star is, and how long: dots and short dashes. */
private val STARS = listOf(
    Triple(183f, 61.5f, 5f), Triple(177f, 88f, 5f), Triple(231f, 94f, 5f), Triple(210f, 114f, 4f), Triple(241f, 152f, 5f),
    Triple(151f, 64f, 0.4f), Triple(122f, 69f, 0.4f), Triple(77f, 107f, 5f), Triple(101f, 88f, 0.4f), Triple(57f, 136f, 0.4f),
    Triple(83f, 62.5f, 0.4f), Triple(209f, 52f, 0.4f), Triple(254f, 124f, 0.4f), Triple(49f, 83f, 0.4f)
)

private const val ROAD =
    "M115.5,201.2L115.9,202.2L116.5,203.9L117.3,205.9L118.4,208.2L119.7,210.5L121.3,212.9L123.3,215.1L125.5,217.3" +
        "L127.7,219.4L129.9,221.5L131.8,223.6L133.4,225.7L135.3,228.0L137.2,230.4L138.8,232.7L140.0,234.9L140.8,237.0" +
        "L141.0,238.8L141.1,240.9L141.1,243.2L140.8,245.5L140.3,247.6L139.6,249.7L138.8,251.5L138.0,252.8L136.6,254.6" +
        "L134.5,256.6L131.8,259.0L128.6,261.7L125.2,264.9L122.2,268.3L118.9,271.9L115.7,275.7L112.7,279.2L110.2,282.1" +
        "L108.5,284.2L135.5,295.8L136.9,293.4L138.6,290.2L140.7,286.3L142.8,282.3L144.9,278.4L146.8,275.1L148.1,272.5" +
        "L150.0,269.8L152.3,267.0L154.7,264.0L157.2,260.5L159.2,256.5L160.2,252.7L160.5,249.0L160.2,245.3L159.5,241.8" +
        "L158.4,238.4L157.0,235.2L154.9,232.0L152.4,229.2L149.8,226.7L147.3,224.4L144.8,222.3L142.6,220.3L139.9,218.2" +
        "L137.2,216.2L134.7,214.2L132.3,212.4L130.2,210.7L128.7,209.1L127.4,207.4L126.1,205.5L125.0,203.6L124.1,201.8" +
        "L123.3,200.1L122.5,198.8Z"

private const val ROAD_MIDDLE =
    "M123.5,209.0L125.0,211.0L126.8,212.9L128.9,214.9L131.2,216.8L133.6,218.8L135.9,220.9L138.0,223.0L140.1,225.2" +
        "L142.2,227.4L144.3,229.7L146.2,232.0L147.8,234.5L149.0,237.0L149.8,239.7L150.3,242.5L150.5,245.4L150.4,248.3" +
        "L149.9,251.2L149.0,254.0L147.6,256.7L145.7,259.3L143.4,261.8L140.9,264.4L138.4,267.1L136.0,270.0L133.6,273.3" +
        "L130.9,277.1L128.2,281.0L125.7,284.7L123.5,287.8L122.0,290.0"

/** The name in thin Plus Jakarta Sans (SIL OFL 1.1), as outlines, each letter a step further downhill. */
private const val WORD =
    "M73.6 280.6 78.5 246 80.8 246.3 77.8 267.7 77 267.2 99 248.9 102.1 249.3 85.8 262.9 86.1 261.3 98.3 284.1 95.4 283.7" +
        " 84.7 263.7 77.5 269.8 75.9 281ZM112.7 287.6Q110.3 287.2 108.3 285.8Q106.4 284.4 105.4 282.2Q104.5 279.9 104.9 276.9" +
        "L107.4 261.1L109.5 261.5L107 277.3Q106.7 279.6 107.4 281.4Q108.1 283.1 109.7 284.2Q111.2 285.3 113.2 285.6Q115.5 286" +
        " 117.4 285.2Q119.2 284.3 120.3 282.6Q121.4 280.9 121.8 278.7L124.2 263.8L126.2 264.1L122.4 288.5L120.3 288.2L121.1" +
        " 283.1L121.6 283.4Q120.5 285.7 118.1 286.9Q115.7 288.1 112.7 287.6ZM143.4 293.2Q140.1 292.6 137.6 290.4Q135.2 288.3" +
        " 134.1 285.1Q133.1 282 133.7 278.4Q134.3 274.8 136.4 272.1Q138.5 269.5 141.5 268.3Q144.6 267.2 147.9 267.8Q151.5 268.4" +
        " 153.9 270.7Q156.4 273 157.1 276.2L156.6 277L159.7 259.4L161.8 259.7L155.6 294.8L153.5 294.4L154.8 287.5L155 288.4" +
        "Q153.2 291.2 150.1 292.5Q147 293.8 143.4 293.2ZM143.8 291.1Q146.6 291.6 149.1 290.6Q151.6 289.6 153.3 287.5Q155 285.3" +
        " 155.5 282.2Q156.1 279.1 155.2 276.5Q154.3 273.9 152.4 272.1Q150.4 270.3 147.6 269.8Q144.7 269.3 142.3 270.3Q139.9" +
        " 271.3 138.2 273.5Q136.5 275.7 135.9 278.8Q135.4 281.8 136.2 284.4Q137.1 287.1 139 288.9Q141 290.6 143.8 291.1ZM170.4" +
        " 297.5Q168.2 297.1 166.5 295.9Q164.9 294.8 164.1 293Q163.3 291.3 163.7 289.2Q164 287.6 165 286.2Q166 284.7 168 283.9" +
        "Q169.9 283 172.9 283.1L183.4 283.2L183 285.2L173.3 285.1Q169.6 285 167.9 286.3Q166.2 287.6 165.8 289.5Q165.4 291.8" +
        " 166.9 293.5Q168.4 295.1 170.9 295.6Q173.7 296.1 176 295.1Q178.3 294.1 179.9 292.1Q181.4 290.1 181.9 287.6L182.9 281.7" +
        "Q183.4 279 181.8 277Q180.2 275 177.1 274.5Q174.7 274.1 172.5 274.9Q170.4 275.7 168.9 277.4L167.2 276.1Q168.2 274.8" +
        " 169.7 273.9Q171.3 272.9 173.3 272.5Q175.3 272.1 177.5 272.5Q180.1 273 181.9 274.3Q183.8 275.7 184.6 277.7Q185.4 279.7" +
        " 185 282.1L182 299L179.9 298.6L180.9 293.3L181 293.3Q180.2 294.7 178.5 295.8Q176.9 296.9 174.8 297.4Q172.7 297.9 170.4" +
        " 297.5ZM192.6 299.6 196.2 275.2 198.3 275.5 197.6 280.6 197 280.3Q198.1 278 200.4 276.9Q202.7 275.8 205.4 276.3L207" +
        " 276.5L206.7 278.6L205.1 278.3Q201.7 277.8 199.6 279.7Q197.4 281.7 196.9 285L194.7 299.9ZM211.1 302 214.1 277.5 216.2" +
        " 277.7 213.2 302.3ZM214.7 272.4 215.4 267.3 217.5 267.5 216.8 272.6Z"

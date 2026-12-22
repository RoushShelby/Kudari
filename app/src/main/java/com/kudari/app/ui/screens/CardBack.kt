package com.kudari.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.graphics.drawscope.clipRect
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
 * The back of a car's card, after the driver's own sketch: a road coming down from snowy mountains
 * and their mist to the top of the Kudari name, with thin [lines] under it. It fills the space it
 * is given, wide or tall, so that it is the same size as the front.
 */
@Composable
internal fun CardBack(lines: List<String>, modifier: Modifier = Modifier) {
    val picked = GarageAccent
    val art = remember(picked) { CardBackArt(picked) }
    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .background(GaragePanel)
            .testTag("garage_card_back")
            .clearAndSetSemantics { contentDescription = "Back of the card. " + lines.joinToString(". ") }
    ) {
        val shape = remember(maxWidth, maxHeight) { CardShape.fitting(maxWidth / maxHeight) }
        val scale = maxWidth / shape.width.dp
        val density = LocalDensity.current
        Canvas(Modifier.matchParentSize()) { with(art) { draw(shape) } }
        // The phone's text size is left out, or the words would grow out of the card.
        CompositionLocalProvider(LocalDensity provides Density(density.density * scale, 1f)) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(shape.lineGap.dp, Alignment.CenterVertically),
                modifier = Modifier
                    .offset(x = TEXT_MARGIN.dp, y = shape.textTop.dp)
                    .size((shape.width - TEXT_MARGIN * 2).dp, (shape.height - shape.edge - shape.textTop - 6).dp)
            ) {
                val shown = shape.arrange(lines)
                shown.forEachIndexed { i, line ->
                    val last = i == shown.lastIndex
                    Text(
                        line,
                        color = if (last) art.paper.copy(alpha = 0.85f) else art.paper,
                        fontFamily = ThinFontFamily,
                        fontSize = if (last) shape.smallText.sp else if (line.startsWith("@")) 12.sp else 14.sp,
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

/**
 * Where everything goes on a card, in units of its own. The scene is drawn once, in the units of a
 * [SCENE_W] wide card, and then moved and scaled into place.
 */
private class CardShape(
    val width: Float,
    val height: Float,
    /** How far in the black middle starts. */
    val edge: Float,
    val sceneScale: Float,
    val sceneTop: Float,
    val textTop: Float,
    val lineGap: Int,
    val smallText: Int,
    val stars: List<Triple<Float, Float, Float>>,
    private val oneLineForNames: Boolean
) {
    val sceneLeft: Float get() = (width - SCENE_W * sceneScale) / 2

    /** A wide card has little height, so the driver's name and handle share a line there. */
    fun arrange(lines: List<String>): List<String> =
        if (oneLineForNames && lines.size > 2) listOf(lines.dropLast(1).joinToString("  \u00B7  "), lines.last()) else lines

    companion object {
        fun fitting(aspect: Float): CardShape = if (aspect > 1f) {
            CardShape(
                width = 480f, height = 480f / aspect, edge = 17f, sceneScale = 0.8f, sceneTop = -48f, textTop = 198f,
                lineGap = 2, smallText = 12, stars = WIDE_STARS, oneLineForNames = true
            )
        } else {
            CardShape(
                width = 420f * aspect, height = 420f, edge = 22f, sceneScale = 1f, sceneTop = 0f, textTop = 316f,
                lineGap = 4, smallText = 11, stars = STARS, oneLineForNames = false
            )
        }
    }
}

/** The drawing, in the driver's [accent] on black, whatever the app's theme. */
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

    fun DrawScope.draw(shape: CardShape) = scale(size.width / shape.width, pivot = Offset.Zero) {
        val rim = shape.edge * 0.6f
        box(shape, 0.6f, 14f, lerp(INK, accent, 0.18f))
        box(shape, 0.6f, 14f, accent, Stroke(1.1f))
        box(shape, rim, 11f, accent)
        box(shape, shape.edge, 7f, INK)
        withTransform({
            clipRect(shape.edge, shape.edge, shape.width - shape.edge, shape.height - shape.edge)
            translate(shape.sceneLeft, shape.sceneTop)
            scale(shape.sceneScale, shape.sceneScale, Offset.Zero)
        }) { drawScene(shape.stars) }
    }

    private fun DrawScope.drawScene(stars: List<Triple<Float, Float, Float>>) {
        drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = 0.16f), Color.Transparent), MOON, GLOW), GLOW, MOON)
        stars.forEach { (x, y, width) ->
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
            Offset(MOON.x - GLOW, 188f),
            Size(GLOW * 2, 62f)
        )
        clipRect(right = SCENE_W, bottom = ROAD_END) {
            drawPath(road, outOfTheMist(INK), style = Stroke(5f))
            drawPath(road, outOfTheMist(lerp(INK, accent, 0.14f)))
            drawPath(road, outOfTheMist(paper), style = Stroke(1.1f, join = StrokeJoin.Round))
            drawPath(
                roadMiddle,
                outOfTheMist(paper.copy(alpha = 0.8f)),
                style = Stroke(0.9f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f)))
            )
        }
        MIST.forEach { drawPuff(it) }
        WISPS.forEach { wisp ->
            val color = paper.copy(alpha = wisp.strength)
            drawPath(
                wisp.path,
                Brush.horizontalGradient(0f to paper.copy(alpha = 0f), 0.45f to color, 1f to paper.copy(alpha = 0f), startX = wisp.from.x, endX = wisp.to.x)
            )
        }
        drawPath(word, paper)
    }

    private fun outOfTheMist(color: Color): Brush =
        Brush.verticalGradient(listOf(color.copy(alpha = 0f), color), startY = 207f, endY = 220f)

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

    private fun DrawScope.box(shape: CardShape, inset: Float, corner: Float, color: Color, style: DrawStyle = Fill) =
        drawRoundRect(color, Offset(inset, inset), Size(shape.width - inset * 2, shape.height - inset * 2), CornerRadius(corner), style)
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

private const val SCENE_W = 300f
private const val GLOW = 112f
private const val TEXT_MARGIN = 28f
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

/** A wide card has less sky above the moon and more beside it. */
private val WIDE_STARS = listOf(
    Triple(183f, 88f, 5f), Triple(231f, 94f, 5f), Triple(214f, 116f, 4f), Triple(247f, 146f, 5f), Triple(101f, 93f, 0.4f),
    Triple(77f, 107f, 5f), Triple(57f, 136f, 0.4f), Triple(49f, 92f, 0.4f), Triple(254f, 118f, 0.4f), Triple(24f, 116f, 5f),
    Triple(8f, 150f, 0.4f), Triple(-22f, 98f, 5f), Triple(-40f, 138f, 0.4f), Triple(-58f, 110f, 0.4f), Triple(-48f, 172f, 5f),
    Triple(276f, 92f, 0.4f), Triple(292f, 128f, 5f), Triple(318f, 100f, 0.4f), Triple(338f, 122f, 5f), Triple(356f, 96f, 0.4f),
    Triple(326f, 164f, 0.4f)
)

/** The road stops just above the name. */
private const val ROAD_END = 255.5f

private const val ROAD =
    "M115.8,201.5L116.3,202.5L117.2,204.0L118.3,205.9L119.8,208.0L121.8,210.2L124.1,212.4L126.9,214.2L130.0,216.0" +
        "L133.1,217.8L136.3,219.5L139.3,221.2L141.9,222.9L144.8,224.7L147.6,226.5L150.3,228.3L152.5,230.0L154.2,231.6" +
        "L155.0,233.0L155.5,234.4L155.7,235.7L155.7,236.9L155.5,238.1L155.2,239.1L154.8,240.1L154.6,240.6L154.0,241.6" +
        "L152.8,243.1L151.3,244.8L149.4,246.7L147.4,248.9L145.8,250.8L144.1,252.7L142.4,254.6L140.8,256.4L139.4,257.9" +
        "L138.4,259.0L163.6,269.0L164.1,267.8L164.9,266.0L165.7,263.9L166.7,261.6L167.7,259.3L168.6,257.1L169.2,255.4" +
        "L170.2,253.3L171.5,251.0L173.0,248.4L174.3,245.4L175.2,241.9L175.0,238.9L174.4,236.1L173.2,233.3L171.6,230.7" +
        "L169.5,228.3L167.0,226.0L163.9,223.9L160.7,222.1L157.5,220.5L154.2,219.0L151.0,217.5L148.1,216.1L144.7,214.6" +
        "L141.2,213.1L137.9,211.7L134.7,210.3L132.0,209.0L129.9,207.6L128.2,206.2L126.7,204.6L125.4,202.9L124.2,201.2" +
        "L123.2,199.7L122.2,198.5Z"

private const val ROAD_MIDDLE =
    "M125.0,208.2L127.0,210.0L129.4,211.6L132.3,213.2L135.5,214.8L138.8,216.3L142.0,217.9L145.0,219.5L147.9,221.1" +
        "L150.9,222.7L153.9,224.4L156.6,226.0L159.1,227.7L161.0,229.5L162.5,231.3L163.6,233.2L164.4,235.1L164.9,237.1" +
        "L165.1,239.0L165.0,241.0L164.5,243.0L163.5,245.0L162.2,247.0L160.7,249.1L159.3,251.1L158.0,253.0L156.8,255.0" +
        "L155.4,257.1L154.1,259.2L152.8,261.2L151.8,262.8L151.0,264.0"

/** The name in thin Plus Jakarta Sans (SIL OFL 1.1), as outlines. */
private const val WORD =
    "M80.4 296V261H82.8V282.6L81.9 282.2L101.1 261H104.3L90 276.8L90.1 275.1L105.4 296H102.4L89.1 277.7L82.8 284.7V296Z" +
        "M120.5 296.6Q118.1 296.6 116 295.5Q113.8 294.4 112.5 292.3Q111.2 290.3 111.2 287.3V271.3H113.3V287.3Q113.3 289.6 114.3" +
        " 291.3Q115.3 292.9 117 293.7Q118.7 294.5 120.7 294.5Q123.1 294.5 124.8 293.4Q126.4 292.3 127.3 290.5Q128.1 288.6 128.1" +
        " 286.3V271.3H130.2V296H128.1V290.8L128.7 291Q127.9 293.5 125.8 295Q123.6 296.6 120.5 296.6ZM150.9 296.6Q147.4 296.6" +
        " 144.7 294.8Q141.9 293.1 140.3 290.2Q138.7 287.3 138.7 283.6Q138.7 280 140.3 277Q141.9 274.1 144.7 272.4Q147.4 270.7" +
        " 150.9 270.7Q154.4 270.7 157.2 272.6Q160.1 274.4 161.4 277.5L161 278.3V260.4H163.1V296H161V289L161.4 289.8Q160.1 292.9" +
        " 157.2 294.7Q154.4 296.6 150.9 296.6ZM150.9 294.4Q153.7 294.4 156 293Q158.2 291.6 159.6 289.2Q160.9 286.7 160.9 283.6" +
        "Q160.9 280.5 159.6 278.1Q158.2 275.6 156 274.2Q153.7 272.8 150.9 272.8Q148 272.8 145.8 274.2Q143.5 275.6 142.2 278.1" +
        "Q140.9 280.5 140.9 283.6Q140.9 286.7 142.2 289.2Q143.5 291.6 145.8 293Q148 294.4 150.9 294.4ZM179.6 296.6Q177.3 296.6" +
        " 175.5 295.7Q173.7 294.8 172.6 293.3Q171.6 291.7 171.6 289.6Q171.6 287.9 172.3 286.3Q173.1 284.8 174.9 283.6Q176.6" +
        " 282.4 179.6 281.9L189.9 280.2V282.2L180.3 283.8Q176.6 284.4 175.2 286Q173.7 287.5 173.7 289.5Q173.7 291.9 175.5 293.2" +
        "Q177.2 294.6 179.8 294.6Q182.7 294.6 184.7 293.2Q186.8 291.9 188 289.6Q189.2 287.4 189.2 284.8V278.8Q189.2 276.1 187.3" +
        " 274.4Q185.4 272.7 182.2 272.7Q179.8 272.7 177.8 273.9Q175.8 275.1 174.7 277L172.8 276Q173.5 274.6 174.9 273.4Q176.3" +
        " 272.2 178.1 271.5Q180 270.7 182.2 270.7Q184.9 270.7 187 271.7Q189 272.8 190.2 274.6Q191.3 276.4 191.3 278.8V296H189.2" +
        "V290.6H189.4Q188.8 292.1 187.4 293.5Q185.9 294.9 184 295.7Q182 296.6 179.6 296.6ZM200.8 296V271.3H202.9V276.5L202.3" +
        " 276.3Q203 273.8 205.1 272.4Q207.3 271 210 271H211.6V273.1H210Q206.6 273.1 204.7 275.3Q202.9 277.5 202.9 281V296ZM218" +
        " 296V271.3H220.1V296ZM218 266.2V261H220.1V266.2Z"

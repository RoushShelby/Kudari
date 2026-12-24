package com.kudari.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kudari.app.data.garage.CardFinish
import com.kudari.app.data.garage.CardShine
import com.kudari.app.data.garage.CardStat
import com.kudari.app.data.garage.CardStatValue
import com.kudari.app.data.garage.FriendCard
import com.kudari.app.data.garage.GarageBackground
import com.kudari.app.ui.theme.RallyFontFamily
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

// A card looks the same on every phone, whatever the app's own style and theme, so a friend sees
// it the way its owner does. That is why its colors and lettering are fixed here.
private val CardInk = Color(0xFF09090B)
private val CardPanel = Color(0xFF18181B)
private val CardText = Color(0xFFFAFAFA)
private val CardMuted = Color(0xFFA1A1AA)

/** The card is laid out at this size and then scaled, like a printed card seen closer or further. */
private val CARD_WIDTH = 300.dp
private val CARD_HEIGHT = 420.dp

/**
 * A Garage trading card, as wide as it is given. [tilt] moves the light over a foil or holofoil
 * card, from -1 to 1 each way. [scene] is the owner's own background, when the card has one.
 */
@Composable
internal fun FriendCardView(
    card: FriendCard,
    art: CarArt?,
    useMetric: Boolean,
    modifier: Modifier = Modifier,
    scene: ImageBitmap? = null,
    tilt: () -> Offset = { Offset.Zero }
) {
    val accent = card.accentRgb?.let { Color(0xFF000000 or it.toLong()) } ?: Color(card.rarity.color)
    val summary = "${card.carName}, level ${card.level}, ${card.rarity.label}" +
        (if (card.driver.isEmpty()) "" else ", driven by ${card.driver}") +
        card.social?.let { ", ${it.platform.label} ${it.text}" }.orEmpty()
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .testTag("friend_card_${card.id}")
            .clearAndSetSemantics { contentDescription = summary }
    ) {
        val scale = maxWidth / CARD_WIDTH
        val density = LocalDensity.current
        Box(Modifier.size(maxWidth, CARD_HEIGHT * scale)) {
            // The phone's text size is left out, or the words would grow out of the card.
            CompositionLocalProvider(LocalDensity provides Density(density.density * scale, 1f)) {
                CardFace(card, art, scene, accent, useMetric, tilt)
            }
        }
    }
}

@Composable
private fun CardFace(card: FriendCard, art: CarArt?, scene: ImageBitmap?, accent: Color, useMetric: Boolean, tilt: () -> Offset) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        Modifier
            .size(CARD_WIDTH, CARD_HEIGHT)
            .clip(shape)
            .cardShine(card.finish, tilt)
            .background(Brush.linearGradient(listOf(accent, lerp(accent, CardInk, 0.55f), accent)))
            .padding(7.dp)
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(10.dp))
                .background(Brush.verticalGradient(listOf(lerp(CardPanel, accent, 0.16f), CardInk)))
                .padding(10.dp)
        ) {
            Row {
                CardLettering(
                    card.carName.uppercase(Locale.getDefault()),
                    size = 23,
                    modifier = Modifier
                        .weight(1f)
                        .alignByBaseline()
                )
                CardLettering("LVL", size = 13, color = accent, modifier = Modifier.alignByBaseline().padding(start = 8.dp, end = 3.dp))
                CardLettering(card.level.toString(), size = 27, modifier = Modifier.alignByBaseline())
            }
            Spacer(Modifier.height(6.dp))
            CardPictureBox(card, art, scene, accent)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                CardLettering(card.rank.label.uppercase(Locale.getDefault()), size = 16, color = accent, modifier = Modifier.weight(1f))
                if (card.betaTester) {
                    CardLettering(
                        "BETA TESTER",
                        size = 11,
                        color = CardInk,
                        modifier = Modifier
                            .background(accent, RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 1.dp)
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                card.stats.take(MAX_STATS).forEach { CardStatBox(it, accent, useMetric, Modifier.weight(1f)) }
            }
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    CardFooterText(if (card.driver.isEmpty()) "Kudari" else "Driven by ${card.driver}", CardMuted)
                    card.social?.let { CardFooterText("${it.platform.label} ${it.text}", CardText) }
                }
                CardLettering(card.rarity.label.uppercase(Locale.getDefault()), size = 12, color = accent, modifier = Modifier.padding(horizontal = 6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    repeat(card.rarity.stars) { Star(accent, 10.dp) }
                }
            }
        }
    }
}

@Composable
private fun CardPictureBox(card: FriendCard, art: CarArt?, scene: ImageBitmap?, accent: Color) {
    val height = 186.dp
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(8.dp))
            .border(1.5.dp, accent, RoundedCornerShape(8.dp))
    ) {
        // The scene is wider than the card, so its sides are cut off and the car in the middle is bigger.
        val size = Modifier.requiredSize(height * 16 / 9, height)
        if (scene != null) {
            val soft = rememberSoftCopy(scene)
            GarageStage(art, size) { if (soft != null) drawWhole(scene, soft) else drawMiddle(scene) }
        } else {
            GarageScene(GarageBackground.shared(card.backgroundKey), art, size)
        }
        // Without a preset or a cut-out, the scene is the photo of the real car.
        val waiting = art == null && (card.picture != null || (card.presetKey.isEmpty() && card.scene != null && scene == null))
        if (waiting) {
            Text(
                "Swap again to get the picture",
                color = CardText,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .background(CardInk.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }
    }
}

/** Draws [image] as high as the canvas. A friend's background is only the middle of the scene. */
private fun DrawScope.drawMiddle(image: ImageBitmap) {
    val width = size.height * image.width / image.height
    drawImage(
        image = image,
        dstOffset = IntOffset(((size.width - width) / 2).roundToInt(), 0),
        dstSize = IntSize(width.roundToInt(), size.height.roundToInt()),
        filterQuality = FilterQuality.Medium
    )
}

@Composable
private fun CardStatBox(value: CardStatValue, accent: Color, useMetric: Boolean, modifier: Modifier) {
    val miles = value.value / FriendCard.METERS_PER_MILE
    val (number, label) = when (value.stat) {
        CardStat.DRIVES -> String.format(Locale.US, "%,d", value.value) to "Drives"
        CardStat.DISTANCE -> garageDistance(miles, useMetric) to if (useMetric) "Km" else "Miles"
        CardStat.NEW_ROAD -> garageDistance(miles, useMetric) to if (useMetric) "Km explored" else "Mi explored"
    }
    Column(
        modifier
            .background(CardInk.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp)
    ) {
        CardLettering(number, size = 21)
        Text(label, color = CardMuted, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun CardFooterText(text: String, color: Color) {
    Text(text, color = color, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun CardLettering(text: String, size: Int, modifier: Modifier = Modifier, color: Color = CardText) {
    Text(
        text,
        color = color,
        fontFamily = RallyFontFamily,
        fontWeight = FontWeight.ExtraBold,
        fontStyle = FontStyle.Italic,
        fontSize = size.sp,
        lineHeight = (size * 1.15f).sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

@Composable
private fun Star(color: Color, size: Dp) {
    Canvas(Modifier.size(size)) {
        val r = this.size.minDimension / 2
        val star = Path()
        for (i in 0 until 10) {
            val angle = -PI / 2 + i * PI / 5
            val reach = if (i % 2 == 0) r else r * 0.45f
            val x = center.x + (cos(angle) * reach).toFloat()
            val y = center.y + (sin(angle) * reach).toFloat()
            if (i == 0) star.moveTo(x, y) else star.lineTo(x, y)
        }
        star.close()
        drawPath(star, color)
    }
}

/** Light on a foil card, or a rainbow on a holofoil one. It moves as the phone is tilted. */
private fun Modifier.cardShine(finish: CardFinish, tilt: () -> Offset): Modifier = when (finish) {
    CardFinish.PLAIN -> this
    CardFinish.FOIL -> drawWithContent {
        drawContent()
        drawSheen(tilt(), CardShine.sheen(finish))
    }
    CardFinish.HOLO -> drawWithContent {
        drawContent()
        val at = tilt()
        val shift = Offset(at.x * size.width * 0.9f, at.y * size.height * 0.5f)
        // Added light, so the picture and the words stay readable underneath.
        drawRect(
            Brush.linearGradient(
                HoloColors,
                start = shift,
                end = shift + Offset(size.width * 0.75f, size.height * 0.55f),
                tileMode = TileMode.Repeated
            ),
            alpha = 0.2f,
            blendMode = BlendMode.Screen
        )
        drawSheen(at, CardShine.sheen(finish))
    }
}

/** A soft light over the card, brightest on its metal frame, with flecks of foil sparkling in it. */
private fun ContentDrawScope.drawSheen(tilt: Offset, strength: Float) {
    val reach = Offset(size.width * 0.95f, size.height * 0.45f)
    val start = Offset(size.width * (0.35f + tilt.x * 0.8f), size.height * (0.3f + tilt.y * 0.2f)) - reach / 2f
    fun light(brightness: (Float) -> Float) = Brush.linearGradient(
        *CardShine.STOPS.map { it to Color.White.copy(alpha = brightness(CardShine.light(it))) }.toTypedArray(),
        start = start,
        end = start + reach
    )
    drawRect(light { it * strength }, blendMode = BlendMode.Screen)

    val frame = 7.dp.toPx()
    drawRoundRect(
        light { it.pow(3) * 0.8f },
        topLeft = Offset(frame / 2, frame / 2),
        size = Size(size.width - frame, size.height - frame),
        cornerRadius = CornerRadius(16.dp.toPx() - frame / 2),
        style = Stroke(frame),
        blendMode = BlendMode.Screen
    )

    val length = reach.getDistanceSquared()
    for (fleck in CardShine.flecks) {
        val at = Offset(fleck.x * size.width, fleck.y * size.height)
        val from = at - start
        val alpha = CardShine.light((from.x * reach.x + from.y * reach.y) / length) * fleck.sparkle(tilt.x, tilt.y)
        if (alpha < 0.05f) continue
        val color = Color.White.copy(alpha = alpha * (0.4f + fleck.size * 0.55f))
        drawCircle(color, radius = (0.3f + fleck.size * 0.5f).dp.toPx(), center = at)
        if (fleck.size > 0.7f) {
            // The biggest ones glint like a star.
            val ray = (1.5f + fleck.size * 2.5f).dp.toPx() * alpha
            drawLine(color, at - Offset(ray, 0f), at + Offset(ray, 0f), strokeWidth = 0.4.dp.toPx(), cap = StrokeCap.Round)
            drawLine(color, at - Offset(0f, ray), at + Offset(0f, ray), strokeWidth = 0.4.dp.toPx(), cap = StrokeCap.Round)
        }
    }
}

private val HoloColors = listOf(
    Color(0xFFFF3D81), Color(0xFFFFB03A), Color(0xFFE9FF4D), Color(0xFF3DFFA2),
    Color(0xFF3DC8FF), Color(0xFF8A5CFF), Color(0xFFFF3D81)
)

private const val MAX_STATS = 3

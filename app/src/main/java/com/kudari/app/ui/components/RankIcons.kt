package com.kudari.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.kudari.app.data.garage.GarageRank

/** One flat shape of a rank sticker, on a 48 x 48 sheet. A [stroke] above 0 draws only its line. */
private class Shape(data: String, val color: Color, val stroke: Float = 0f) {
    val path: Path = PathParser().parsePathString(data).toPath()
}

/** A rank's sticker: its cut-out shape, and the flat shapes on it from back to front. */
private class Sticker(cut: String, val shapes: List<Shape>) {
    val cut: Path = PathParser().parsePathString(cut).toPath()
}

private fun circle(x: Float, y: Float, r: Float) =
    "M${x - r},$y a$r,$r 0 1,0 ${2 * r},0 a$r,$r 0 1,0 ${-2 * r},0 Z "

private val Ink = Color(0xFF18181B)
private val Asphalt = Color(0xFF3F3F46)
private val Steel = Color(0xFFA1A1AA)
private val Paper = Color(0xFFFAFAFA)
private val Orange = Color(0xFFF97316)
private val Red = Color(0xFFDC2626)
private val Gold = Color(0xFFFBBF24)
private val DeepGold = Color(0xFFD97706)
private val Night = Color(0xFF312E81)
private val Pine = Color(0xFF166534)
private val Sky = Color(0xFF7DD3FC)
private val Dirt = Color(0xFFB45309)

private fun stickerOf(rank: GarageRank): Sticker = when (rank) {
    // Japan's new driver mark, a two-tone leaf.
    GarageRank.WAKABA -> Sticker(
        "M24,13 L39,4 L39,34 L24,44 L9,34 L9,4 Z",
        listOf(
            Shape("M24,13 L24,44 L9,34 L9,4 Z", Color(0xFFFFD400)),
            Shape("M24,13 L24,44 L39,34 L39,4 Z", Color(0xFF009A44))
        )
    )
    // A straight road into the sun.
    GarageRank.SUNDAY_DRIVER -> Sticker(
        circle(24f, 24f, 20f),
        listOf(
            Shape(circle(24f, 24f, 20f), Sky),
            Shape(circle(24f, 25f, 9f), Gold),
            Shape("M4.3,27 L43.7,27 A20,20 0 0 1 4.3,27 Z", Color(0xFF4ADE80)),
            Shape("M22,27 L26,27 L34.5,41 A20,20 0 0 1 13.5,41 Z", Asphalt),
            Shape("M23.6,29 L24.4,29 L24.7,32 L23.3,32 Z M23.1,34 L24.9,34 L25.2,37.5 L22.8,37.5 Z M22.6,39.5 L25.4,39.5 L25.6,43.9 L22.4,43.9 Z", Paper)
        )
    )
    // A knobbly rally tire digging into gravel.
    GarageRank.GRAVEL_ROOKIE -> Sticker(
        circle(24f, 24f, 20f),
        listOf(
            Shape(circle(24f, 24f, 20f), Color(0xFFFDE68A)),
            Shape("M6,32.7 L42,32.7 A20,20 0 0 1 6,32.7 Z", Dirt),
            Shape(circle(24f, 21f, 12f), Ink),
            Shape(knobs(24f, 21f, 11f, 14.5f, 12), Ink),
            Shape(circle(24f, 21f, 7.6f), Paper),
            Shape(spokes(24f, 21f, 2.4f, 6.8f, 8), Steel, 1.8f),
            Shape(circle(24f, 21f, 2.1f), Red),
            Shape("M9,32 L13,29.5 L16,32.5 L13,35 Z M31.5,33 L35,30 L39,32.5 L35.5,35.5 Z M18,35.5 L22,34 L24.5,37 L20.5,39 Z M27,37 L30.5,36 L31.5,39 L28,40 Z", Color(0xFFFCD34D))
        )
    )
    // A mountain pass, all hairpins.
    GarageRank.TOUGE_REGULAR -> Sticker(
        "M24,4 L46,42 L2,42 Z",
        listOf(
            Shape("M24,4 L46,42 L2,42 Z", Pine),
            Shape("M24,4 L30.4,15 L27,17 L24,14.5 L21,17.5 L17.6,15 Z", Paper),
            Shape("M13,42 C14,37 34,39 34,34.5 C34,30 16,32.5 16,28.5 C16,24.8 29,26 28,21.5", Ink, 5f),
            Shape("M13,42 C14,37 34,39 34,34.5 C34,30 16,32.5 16,28.5 C16,24.8 29,26 28,21.5", Gold, 1f)
        )
    )
    // The racing line clipping the curb.
    GarageRank.APEX_HUNTER -> Sticker(
        "M10,4 L38,4 Q44,4 44,10 L44,38 Q44,44 38,44 L10,44 Q4,44 4,38 L4,10 Q4,4 10,4 Z",
        listOf(
            Shape("M10,4 L38,4 Q44,4 44,10 L44,38 Q44,44 38,44 L10,44 Q4,44 4,38 L4,10 Q4,4 10,4 Z", Asphalt),
            Shape("M44,26 L44,38 Q44,44 38,44 L26,44 A18,18 0 0 1 44,26 Z", Color(0xFF4ADE80)),
            Shape("M26,44 A18,18 0 0 1 44,26", Paper, 4.5f),
            Shape("M26.4,40.2 A18,18 0 0 1 28,35.5 M30.4,32.1 A18,18 0 0 1 34.2,28.9 M38,27.1 A18,18 0 0 1 42.6,26.1", Red, 4.5f),
            Shape("M12,41 C13,30 24,25 28,22 C32,19 35,15 36,12", Orange, 4f),
            Shape("M37.5,5.5 L41.5,15.5 L31,13.5 Z", Orange)
        )
    )
    // The fastest watch of the stage.
    GarageRank.STAGE_WINNER -> Sticker(
        circle(24f, 27f, 18f) + "M19,2 L29,2 L29,12 L19,12 Z M37,8 L42.5,13.5 L38,18 L32,12 Z",
        listOf(
            Shape("M19,3 L29,3 L29,7 L26.5,7 L26.5,12 L21.5,12 L21.5,7 L19,7 Z", Steel),
            Shape("M37,9 L41.5,13.5 L38,17 L33.5,12.5 Z", Steel),
            Shape(circle(24f, 27f, 17f), Orange),
            Shape(circle(24f, 27f, 12.8f), Paper),
            Shape("M24,27 L24,14.2 A12.8,12.8 0 0 1 35.1,20.6 Z", Color(0xFFFED7AA)),
            Shape("M24,27 L32,22.4", Red, 2.4f),
            Shape("M24,27 L24,18", Ink, 2.4f),
            Shape(circle(24f, 27f, 2.2f), Ink)
        )
    )
    // The ace of spades, pointing downhill.
    GarageRank.DOWNHILL_ACE -> Sticker(
        "M13,3 L35,3 Q39,3 39,7 L39,41 Q39,45 35,45 L13,45 Q9,45 9,41 L9,7 Q9,3 13,3 Z",
        listOf(
            Shape("M13,3 L35,3 Q39,3 39,7 L39,41 Q39,45 35,45 L13,45 Q9,45 9,41 L9,7 Q9,3 13,3 Z", Ink),
            Shape("M24,9 C27,14 35,18 35,24 C35,28.5 29,30 26,26.5 C26,29.5 27,31 28.5,32 L19.5,32 C21,31 22,29.5 22,26.5 C19,30 13,28.5 13,24 C13,18 21,14 24,9 Z", Paper),
            Shape("M17,35 L24,38.5 L31,35", Orange, 2.6f),
            Shape("M17,39 L24,42.5 L31,39", Red, 2.6f)
        )
    )
    // First on the grid.
    GarageRank.POLE_SITTER -> Sticker(
        "M10,4 L38,4 Q44,4 44,10 L44,38 Q44,44 38,44 L10,44 Q4,44 4,38 L4,10 Q4,4 10,4 Z",
        listOf(
            Shape("M10,4 L38,4 Q44,4 44,10 L44,38 Q44,44 38,44 L10,44 Q4,44 4,38 L4,10 Q4,4 10,4 Z", Red),
            Shape("M10,20 L10,10 L38,10 L38,20", Paper, 3f),
            Shape("M21,17 L28,14.5 L28,34 L32,34 L32,39 L18,39 L18,34 L22,34 L22,21.5 L18,23 L18,18 Z", Paper)
        )
    )
    // Tail lights on the expressway after midnight.
    GarageRank.NIGHT_RUNNER -> Sticker(
        circle(24f, 24f, 20f),
        listOf(
            Shape(circle(24f, 24f, 20f), Night),
            Shape("M30,8.5 A8.5,8.5 0 1 0 37.5,20 A7,7 0 0 1 30,8.5 Z", Gold),
            Shape(circle(13f, 15f, 1.1f) + circle(19f, 9.5f, 0.8f) + circle(9.5f, 21f, 0.8f), Paper),
            Shape("M4.6,28.5 L43.4,28.5 A20,20 0 0 1 4.6,28.5 Z", Ink),
            Shape("M22,28.5 C20,33 15,37 10,39 M26,28.5 C28,33 33,37 38,39", Color(0xFFEF4444), 2.6f),
            Shape("M24,31 L24,34 M24,37 L24,41", Steel, 1.4f)
        )
    )
    // The cup.
    GarageRank.RALLY_CHAMPION -> Sticker(
        "M12,4 L36,4 L36,8 L44,8 C44,18 40,22 34,23 C32,27 29,29 27,30 L27,35 L34,37 L34,44 L14,44 L14,37 L21,35 L21,30 C19,29 16,27 14,23 C8,22 4,18 4,8 L12,8 Z",
        listOf(
            Shape("M13,10 L6.5,10 C6.5,16 9,19.5 14.5,20.5 M35,10 L41.5,10 C41.5,16 39,19.5 33.5,20.5", DeepGold, 3f),
            Shape("M12,5 L36,5 C36,18 33,27 26.5,29.5 L26.5,36 L21.5,36 L21.5,29.5 C15,27 12,18 12,5 Z", Gold),
            Shape("M29,5 L36,5 C36,18 33,27 26.5,29.5 C29,24 29.5,14 29,5 Z", DeepGold),
            Shape("M15,37 L33,37 L33,43 L15,43 Z", Ink),
            Shape("M15,37 L18,37 L18,40 L15,40 Z M21,37 L24,37 L24,40 L21,40 Z M27,37 L30,37 L30,40 L27,40 Z M18,40 L21,40 L21,43 L18,43 Z M24,40 L27,40 L27,43 L24,43 Z M30,40 L33,40 L33,43 L30,43 Z", Paper)
        )
    )
    // The pass at sunrise, crowned.
    GarageRank.KUDARI_LEGEND -> Sticker(
        circle(24f, 28f, 17f) + "M10,14 L8,2 L17,7 L24,1 L31,7 L40,2 L38,14 Z",
        listOf(
            Shape(circle(24f, 28f, 16f), Red),
            Shape(circle(24f, 27f, 8f), Gold),
            Shape("M9.2,34 L19,23 L24,28 L28.5,22 L38.8,34 A16,16 0 0 1 9.2,34 Z", Ink),
            Shape("M20,43.2 C20,39.5 31,40 31,36.5 C31,33.5 22,34.5 23,30", Orange, 2.6f),
            Shape("M11.5,14 L9.5,4.5 L17.3,9 L24,3 L30.7,9 L38.5,4.5 L36.5,14 Z", Gold),
            Shape("M11.5,14 L11,11.5 L37,11.5 L36.5,14 Z", DeepGold)
        )
    )
}

/** Tread blocks around a tire. */
private fun knobs(x: Float, y: Float, from: Float, to: Float, count: Int): String = buildString {
    for (i in 0 until count) {
        val a = 2 * Math.PI * i / count
        val half = Math.PI / count * 0.55
        fun at(r: Float, angle: Double) = "${x + r * Math.cos(angle).toFloat()},${y + r * Math.sin(angle).toFloat()}"
        append("M${at(from, a - half)} L${at(to, a - half * 0.8)} L${at(to, a + half * 0.8)} L${at(from, a + half)} Z ")
    }
}

private fun spokes(x: Float, y: Float, from: Float, to: Float, count: Int): String = buildString {
    for (i in 0 until count) {
        val a = 2 * Math.PI * i / count
        val c = Math.cos(a).toFloat()
        val s = Math.sin(a).toFloat()
        append("M${x + from * c},${y + from * s} L${x + to * c},${y + to * s} ")
    }
}

/**
 * A rank's icon, drawn like a sticker for the rear window: flat shapes on a white cut-out edge,
 * with a thin gray line that keeps the edge visible on a white card. All are our own drawings.
 */
@Composable
fun RankIcon(rank: GarageRank, modifier: Modifier = Modifier) {
    val sticker = remember(rank) { stickerOf(rank) }
    val line = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(modifier.semantics { contentDescription = "${rank.label} rank" }) {
        // The sheet plus the white edge around it.
        val unit = size.minDimension / 54f
        translate((size.width - 48 * unit) / 2, (size.height - 48 * unit) / 2) {
            scale(unit, pivot = Offset.Zero) {
                drawPath(sticker.cut, line, style = Stroke(5.2f, join = StrokeJoin.Round))
                drawPath(sticker.cut, Color.White, style = Stroke(4f, join = StrokeJoin.Round))
                drawPath(sticker.cut, Color.White)
                sticker.shapes.forEach { shape ->
                    if (shape.stroke > 0f) {
                        drawPath(shape.path, shape.color, style = Stroke(shape.stroke, cap = StrokeCap.Butt, join = StrokeJoin.Round))
                    } else {
                        drawPath(shape.path, shape.color)
                    }
                }
            }
        }
    }
}

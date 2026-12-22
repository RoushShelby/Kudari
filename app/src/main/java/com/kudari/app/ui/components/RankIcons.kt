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

/** A road that winds down from the saddle and gets wider toward the viewer. */
private const val LEGEND_ROAD =
    "M18.8,35.5 L19.7,35.1 L21.0,34.8 L22.4,34.6 L27.0,33.9 L28.4,33.6 L29.7,33.2 L30.8,32.7 L31.7,31.9 " +
        "L32.1,30.6 L31.8,29.7 L31.3,29.0 L30.6,28.6 L29.9,28.3 L28.4,27.8 L25.6,27.2 L24.8,26.9 L24.6,26.8 " +
        "L24.6,26.6 L23.4,26.6 L23.6,27.3 L24.0,27.9 L24.5,28.3 L25.1,28.6 L25.8,28.8 L28.0,29.4 L29.3,29.9 " +
        "L29.7,30.1 L29.9,30.3 L30.0,30.5 L29.9,30.6 L29.9,30.5 L28.9,30.8 L27.9,31.1 L26.6,31.3 L20.5,32.0 " +
        "L19.0,32.3 L17.7,32.7 L16.4,33.2 L15.3,34.2 L14.8,35.8 L15.0,37.4 L15.8,38.7 L16.9,39.6 L18.1,40.3 " +
        "L19.3,40.8 L23.0,42.1 L24.1,42.6 L24.9,43.1 L25.4,43.6 L25.6,43.9 L27.1,43.7 L28.3,43.4 L29.4,43.0 " +
        "L30.5,42.6 L30.7,42.5 L30.0,41.2 L28.8,39.9 L27.4,39.0 L25.9,38.4 L24.5,37.9 L19.7,36.5 L18.9,36.2 " +
        "L18.4,35.9 L18.2,35.8 Z"
private const val LEGEND_ROAD_EDGES =
    "M19.9,35.7 L21.1,35.4 L22.5,35.1 L27.1,34.4 L28.5,34.1 L29.8,33.7 L31.0,33.2 L32.1,32.2 L32.6,30.6 " +
        "L32.3,29.5 L31.7,28.6 L30.9,28.1 L30.2,27.7 L29.4,27.5 L26.4,26.9 L25.8,26.7 L25.2,26.5 L25.1,26.6 " +
        "L22.9,26.6 L23.1,27.6 L23.6,28.3 L24.3,28.8 L25.0,29.1 L25.7,29.3 L27.9,29.9 L28.9,30.3 L27.7,30.5 " +
        "L26.5,30.7 L20.4,31.5 L18.9,31.8 L17.5,32.2 L16.1,32.8 L14.9,33.9 L14.2,35.8 L14.5,37.6 L15.4,39.1 " +
        "L16.6,40.1 L17.9,40.8 L19.2,41.3 L22.8,42.6 L23.8,43.1 L24.6,43.6 L25.0,43.9 L26.7,43.7 L28.3,43.4 " +
        "L29.8,42.9 L31.2,42.3 L30.5,40.9 L29.1,39.5 L27.7,38.5 L26.2,37.9 L24.7,37.3 L20.8,36.3 L19.4,35.8 Z"

private fun stickerOf(rank: GarageRank): Sticker = when (rank) {
    // Japan's new driver mark, a two-tone leaf with a black edge all the way around.
    GarageRank.WAKABA -> Sticker(
        "M24,13 L40,3 L40,31 L24,46 L8,31 L8,3 Z",
        listOf(
            Shape("M24,13 L40,3 L40,31 L24,46 L8,31 L8,3 Z", Ink),
            Shape("M24,16.5 L24,41.9 L11,29.7 L11,8.4 Z", Color(0xFFFFD400)),
            Shape("M24,16.5 L24,41.9 L37,29.7 L37,8.4 Z", Color(0xFF009A44))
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
    // A rally car launching to the right on gravel, dust rolling off its front wheel.
    GarageRank.GRAVEL_ROOKIE -> Sticker(
        circle(24f, 24f, 20f),
        listOf(
            Shape(circle(24f, 24f, 20f), Color(0xFFFDE68A)),
            Shape("M7.2,35 L40.8,35 A20,20 0 0 1 7.2,35 Z", Dirt),
            // The front fender, with the dark of the wheel arch behind the tire.
            Shape(circle(25f, 26f, 12.6f), Asphalt),
            Shape("M4.9,30 A20,20 0 0 1 12,8 C21,7.6 33,10.4 40.4,17.4 L41.6,26.4 L37.6,27.4 A12.7,12.7 0 1 0 12.6,29 L11.6,31 L5.3,31 Z", Color(0xFF1D4ED8)),
            Shape("M33.4,14.6 C36.4,15.4 39,17 40.2,19.4 L35.6,18.2 Z", Paper),
            // A tall gravel tire on a small gold rim, spinning too fast to see any spokes.
            Shape(circle(25f, 27f, 11.2f), Ink),
            Shape("M17.8,21 A9.4,9.4 0 0 1 28.2,18.2", Color(0xFF52525B), 0.9f),
            Shape(circle(25f, 27f, 6.4f), Gold),
            Shape(circle(25f, 27f, 5.3f), DeepGold),
            Shape("M21,25.8 A4.1,4.1 0 0 1 26,23 M29,28.2 A4.1,4.1 0 0 1 24,31", Gold, 0.9f),
            Shape(circle(25f, 27f, 2.6f), Ink),
            // Dirt banked up around the tire, dust rolling off the back of it, and clods in the air.
            Shape("M14,37.5 L18,35.6 L23,36.6 L28,35.6 L33,36.4 L36,35 L40.8,35 A20,20 0 0 1 13,40.7 Z", Dirt),
            Shape(circle(9.4f, 28.6f, 3.4f) + circle(9.8f, 32.4f, 3.4f) + circle(14f, 32f, 4.6f), Color(0xFFD6A36A)),
            Shape(circle(12.6f, 35.6f, 3.6f) + circle(17.4f, 36f, 3.6f) + circle(21.4f, 37.4f, 2.4f), Color(0xFFF0D2A8)),
            Shape("M8.2,21 L10.4,19.8 L11.4,22 L9.2,23 Z M12,24.6 L13.8,23.8 L14.4,25.8 L12.6,26.4 Z M5.8,23.6 L7,23 L7.6,24.4 L6.4,25 Z M7.8,16.6 L9.2,16 L9.8,17.6 L8.4,18.2 Z M12.4,18.8 L13.6,18.2 L14.2,19.6 L13,20.2 Z", Color(0xFFD6A36A))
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
    // The racing line through a right-hander: wide in, over the inside curb, wide out.
    GarageRank.APEX_HUNTER -> Sticker(
        "M10,4 L38,4 Q44,4 44,10 L44,38 Q44,44 38,44 L10,44 Q4,44 4,38 L4,10 Q4,4 10,4 Z",
        listOf(
            Shape("M10,4 L38,4 Q44,4 44,10 L44,38 Q44,44 38,44 L10,44 Q4,44 4,38 L4,10 Q4,4 10,4 Z", Color(0xFF4ADE80)),
            Shape("M9,43.9 L9,29 A20,20 0 0 1 29,9 L43.9,9 L44,24 L29,24 A5,5 0 0 0 24,29 L24,44 L10,44 Z", Asphalt),
            Shape("M24,38 L24,29 A5,5 0 0 1 29,24 L38,24", Paper, 3.4f),
            Shape("M24,38 L24,35 M24,32 L24,29 M24.6,26.7 A5,5 0 0 1 26.7,24.6 M29,24 L32,24 M35,24 L38,24", Red, 3.4f),
            // One smooth arc: in from the outside, over the inside curb, and back out wide.
            Shape("M13.4,43.4 A40,40 0 0 1 35.5,16.2", Orange, 3.6f),
            Shape("M42.2,13.8 L36.3,21.2 L33,12.3 Z", Orange)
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
            Shape(
                "M22.8,28.5 C20.5,33 17,35.8 13.7,38.8 A18,18 0 0 1 11.3,36.7 C15,34 19.5,32 22,28.5 Z " +
                    "M25.2,28.5 C27.5,33 31,35.8 34.3,38.8 A18,18 0 0 0 36.7,36.7 C33,34 28.5,32 26,28.5 Z",
                Color(0xFFEF4444)
            ),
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
    // The whole pass, with the road winding down from the saddle, crowned.
    GarageRank.KUDARI_LEGEND -> Sticker(
        circle(24f, 28f, 17f) + "M10,14 L8,2 L17,7 L24,1 L31,7 L40,2 L38,14 Z",
        listOf(
            Shape(circle(24f, 28f, 16f), Sky),
            Shape("M8.8,33 L16.5,17.5 L24,27 L31.5,16.5 L39.2,33 Z", Color(0xFF64748B)),
            Shape("M16.5,17.5 L20.1,22 L18,21.4 L16.4,23.2 L13.9,22.7 Z M31.5,16.5 L34.2,22.3 L32.4,21.4 L30.4,23.2 L27.3,22.4 Z", Paper),
            Shape("M8.3,31 C14,28 20,26.5 24,26.5 C28,26.5 34,28 39.7,31 A16,16 0 0 1 8.3,31 Z", Pine),
            Shape(LEGEND_ROAD_EDGES, Paper),
            Shape(LEGEND_ROAD, Ink),
            Shape("M11.5,14 L9.5,4.5 L17.3,9 L24,3 L30.7,9 L38.5,4.5 L36.5,14 Z", Gold),
            Shape("M11.5,14 L11,11.5 L37,11.5 L36.5,14 Z", DeepGold)
        )
    )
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

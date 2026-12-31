package com.kudari.app.auto

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath

/**
 * Draws one of the app's single-color icons without a Compose screen: `rememberVectorPainter` only
 * works on one, and the car map has none. Moved or turned groups aren't supported; the icons have none.
 */
internal class VectorIconPainter(icon: ImageVector) : Painter() {
    private class Part(val path: Path, val filled: Boolean, val stroke: Stroke?)

    private val across = icon.viewportWidth
    private val down = icon.viewportHeight
    private val parts = ArrayList<Part>().also { collect(icon.root, it) }
    private var filter: ColorFilter? = null

    override val intrinsicSize = Size(across, down)

    override fun applyColorFilter(colorFilter: ColorFilter?): Boolean {
        filter = colorFilter
        return true
    }

    override fun DrawScope.onDraw() {
        scale(size.width / across, size.height / down, Offset.Zero) {
            for (part in parts) {
                if (part.filled) drawPath(part.path, Color.White, colorFilter = filter)
                part.stroke?.let { drawPath(part.path, Color.White, style = it, colorFilter = filter) }
            }
        }
    }

    private fun collect(group: VectorGroup, into: ArrayList<Part>) {
        for (node in group) when (node) {
            is VectorGroup -> collect(node, into)
            is VectorPath -> into += Part(
                path = PathParser().addPathNodes(node.pathData).toPath().apply { fillType = node.pathFillType },
                filled = node.fill != null,
                stroke = if (node.stroke == null) null else Stroke(
                    width = node.strokeLineWidth,
                    cap = node.strokeLineCap,
                    join = node.strokeLineJoin
                )
            )
        }
    }
}

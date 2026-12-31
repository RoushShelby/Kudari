package com.kudari.app.auto

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.kudari.app.navigation.PaceNote
import com.kudari.app.navigation.PaceSignGeometry
import com.kudari.app.ui.components.drawPaceNoteSign

/** The phone's rally turn sign as a picture for Android Auto's turn card. */
internal object CarTurnSign {
    private const val SIZE_PX = 128
    private const val KEEP = 6
    private val made = object : LinkedHashMap<PaceNote, Bitmap>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<PaceNote, Bitmap>?) = size > KEEP
    }

    /** Null when it can't be drawn; the card then uses the plain arrow. */
    fun of(note: PaceNote): Bitmap? = synchronized(made) {
        made[note] ?: runCatching { draw(note) }.getOrNull()?.also { made[note] = it }
    }

    private fun draw(note: PaceNote): Bitmap {
        val bitmap = Bitmap.createBitmap(SIZE_PX, SIZE_PX, Bitmap.Config.ARGB_8888)
        val side = SIZE_PX.toFloat()
        CanvasDrawScope().draw(
            Density(1f),
            LayoutDirection.Ltr,
            Canvas(android.graphics.Canvas(bitmap)),
            Size(side, side)
        ) {
            drawPaceNoteSign(note, PaceSignGeometry.shapeFor(note), shortCall = false)
        }
        return bitmap
    }
}

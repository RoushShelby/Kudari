package com.kudari.app.auto

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import androidx.compose.ui.graphics.toArgb
import com.kudari.app.model.MapStyle
import com.kudari.app.model.RecordingState
import com.kudari.app.model.SpeedLimits
import com.kudari.app.model.UnitFormatter
import com.kudari.app.ui.theme.InkPrimary
import com.kudari.app.ui.theme.SignalCrimson
import com.kudari.app.ui.theme.SolarAmber
import java.util.Locale

/**
 * What Kudari draws over the car's map, in the phone's shapes, letters and colors: the live speed and
 * the speed limit sign in the lower right, and the running drive in the lower left. Turns and arrival
 * are on Android Auto's own cards, never here (rule NF-2).
 */
internal class CarHud {
    /** Where the last frame put things, so place names can keep clear. */
    val taken = ArrayList<RectF>(4)

    private val box = RectF()
    private val path = Path()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)

    /** Places everything for this frame and fills [taken], without drawing. */
    fun layout(safe: Rect, density: Float, look: CarLook, snap: AutoTelemetrySnapshot) =
        render(null, safe, density, look, snap)

    fun draw(canvas: Canvas, safe: Rect, density: Float, look: CarLook, snap: AutoTelemetrySnapshot) =
        render(canvas, safe, density, look, snap)

    private fun render(canvas: Canvas?, safe: Rect, density: Float, look: CarLook, snap: AutoTelemetrySnapshot) {
        taken.clear()
        val bottom = safe.bottom - MARGIN * density
        var right = safe.right - MARGIN * density
        if (SpeedLimits.ENABLED) right = limitSign(canvas, right, bottom, density, look, snap) - GAP * density
        if (snap.showCurrentSpeed) right = speedBox(canvas, right, bottom, density, look, snap) - GAP * density
        val left = safe.left + MARGIN * density
        val tripRight = trip(canvas, left, right, bottom, density, look, snap)
        credit(canvas, left, tripRight, right, bottom, density, look, snap)
    }

    private fun limitSign(
        canvas: Canvas?,
        right: Float,
        bottom: Float,
        d: Float,
        look: CarLook,
        snap: AutoTelemetrySnapshot
    ): Float {
        val sign = CarSpeedLimitSign.of(snap)
        val over = snap.speedViolationActive
        val ink = (if (over) SignalCrimson else if (sign.faded) InkPrimary.copy(alpha = 0.55f) else InkPrimary).toArgb()
        val edge = (if (over) SignalCrimson else if (sign.faded) InkPrimary.copy(alpha = 0.35f) else InkPrimary).toArgb()
        letters(look, look.numberFont, SIGN_NUMBER, d)
        val width = maxOf(58f * d, text.measureText(sign.value) + 22f * d)
        box.set(right - width, bottom - BOX_HEIGHT * d, right, bottom)
        taken += RectF(box)
        canvas?.let { c ->
            val r = 10f * d
            shadow(c, d) { c.drawRoundRect(box, r, r, fill) }
            fill.color = WHITE
            c.drawRoundRect(box, r, r, fill)
            line.color = edge
            line.strokeWidth = 2.5f * d
            c.drawRoundRect(box, r, r, line)
            letters(look, look.numberFont, 15f, d, spacing = 0.06f)
            centered(c, look, sign.label, box.centerX(), box.top + 24f * d, ink)
            letters(look, look.numberFont, SIGN_NUMBER, d)
            centered(c, look, sign.value, box.centerX(), box.bottom - 15f * d, ink)
        }
        val signLeft = box.left
        val next = snap.upcomingSpeedLimitMph
        if (next != null && !snap.speedLimitOffRoad) {
            val label = "NEXT ${UnitFormatter.formatSpeedInt(next.toDouble(), snap.useMetricUnits)}"
            letters(look, look.numberFont, 13f, d, spacing = 0.06f)
            val w = text.measureText(label) + 16f * d
            val low = box.top - 5f * d
            box.set(right - w, low - 22f * d, right, low)
            taken += RectF(box)
            canvas?.let { c ->
                val slower = next < snap.activeSpeedLimitMph
                look.card(path, box, 8f, d)
                fill.color = if (slower) SolarAmber.toArgb() else look.colors.surface.toArgb()
                c.drawPath(path, fill)
                line.color = InkPrimary.copy(alpha = 0.6f).toArgb()
                line.strokeWidth = d
                c.drawPath(path, line)
                // Black on amber like the phone; on the theme's own card its text color, readable in the dark.
                val color = if (slower) InkPrimary else look.colors.onSurface
                centered(c, look, label, box.centerX(), box.bottom - 6.5f * d, color.toArgb())
            }
        }
        return signLeft
    }

    private fun speedBox(
        canvas: Canvas?,
        right: Float,
        bottom: Float,
        d: Float,
        look: CarLook,
        snap: AutoTelemetrySnapshot
    ): Float {
        val over = snap.speedViolationActive
        val value = UnitFormatter.formatSpeedInt(snap.currentSpeedMph, snap.useMetricUnits)
        letters(look, look.numberFont, SPEED_NUMBER, d)
        val width = maxOf(66f * d, text.measureText(value) + 28f * d)
        box.set(right - width, bottom - BOX_HEIGHT * d, right, bottom)
        taken += RectF(box)
        canvas?.let { c ->
            panel(c, look, 12f, d, if (over) SignalCrimson.toArgb() else look.colors.outlineVariant.toArgb(), if (over) 2f else 1.2f)
            centered(c, look, value, box.centerX(), box.top + 42f * d, (if (over) SignalCrimson else look.colors.onSurface).toArgb())
            letters(look, look.labelFont, 13f, d, spacing = 0.06f)
            centered(
                c,
                look,
                UnitFormatter.speedUnit(snap.useMetricUnits).uppercase(Locale.US),
                box.centerX(),
                box.bottom - 13f * d,
                (if (over) SignalCrimson else look.colors.onSurfaceVariant).toArgb()
            )
        }
        return box.left
    }

    /** The running drive. Beside the arrival card only a test drive still needs saying. Returns where the free space after it starts. */
    private fun trip(
        canvas: Canvas?,
        left: Float,
        right: Float,
        bottom: Float,
        d: Float,
        look: CarLook,
        snap: AutoTelemetrySnapshot
    ): Float {
        val title = tripTitle(snap) ?: return left
        val withArrival = hasArrivalCard(snap)
        val value = if (withArrival) {
            null
        } else {
            "${UnitFormatter.formatDuration(snap.elapsedSeconds)}  " +
                UnitFormatter.formatDistance(snap.distanceMeters, snap.useMetricUnits)
        }
        letters(look, look.labelFont, 13f, d, spacing = 0.08f)
        var width = text.measureText(title)
        if (value != null) {
            letters(look, look.numberFont, 25f, d)
            width = maxOf(width, text.measureText(value))
        }
        val height = if (value == null) 30f else 58f
        // No room beside the speed and limit: they matter more.
        if (left + width + 30f * d > right) return left
        box.set(left, bottom - height * d, left + width + 30f * d, bottom)
        taken += RectF(box)
        val edge = box.right
        canvas?.let { c ->
            panel(c, look, 12f, d, look.colors.primary.copy(alpha = 0.7f).toArgb(), 1.5f)
            text.textAlign = Paint.Align.LEFT
            letters(look, look.labelFont, 13f, d, spacing = 0.08f)
            text.color = look.colors.primary.toArgb()
            c.drawText(title, box.left + 15f * d, box.top + 20f * d, text)
            if (value != null) {
                letters(look, look.numberFont, 25f, d)
                text.color = look.colors.onSurface.toArgb()
                c.drawText(value, box.left + 15f * d, box.bottom - 12f * d, text)
            }
        }
        return edge + GAP * d
    }

    /** The map credit its data asks for, in the free space between the corners. */
    private fun credit(
        canvas: Canvas?,
        farLeft: Float,
        left: Float,
        right: Float,
        bottom: Float,
        d: Float,
        look: CarLook,
        snap: AutoTelemetrySnapshot
    ) {
        val options = if (snap.mapStyle == MapStyle.SATELLITE) {
            listOf("Esri, Maxar, Earthstar Geographics • © OpenStreetMap", "Esri, Maxar • © OSM")
        } else {
            listOf("© OpenStreetMap contributors", "© OpenStreetMap")
        }
        letters(look, look.labelFont, 10f, d, spacing = 0.03f)
        val label = options.firstOrNull { text.measureText(it) + 14f * d <= right - left } ?: options.last()
        val width = text.measureText(label) + 14f * d
        if (width <= right - left) {
            box.set(right - width, bottom - 18f * d, right, bottom)
        } else {
            // A narrow map: above the corner cards.
            val low = (taken.minOfOrNull { it.top } ?: bottom) - GAP * d
            box.set(farLeft, low - 18f * d, farLeft + width, low)
        }
        taken += RectF(box)
        canvas?.let { c ->
            look.card(path, box, 6f, d)
            fill.color = look.colors.surface.copy(alpha = 0.86f).toArgb()
            c.drawPath(path, fill)
            centered(c, look, label, box.centerX(), box.bottom - 5.5f * d, look.colors.onSurfaceVariant.toArgb())
        }
    }

    /** A phone card on [box]: shadow, surface and a border. */
    private fun panel(c: Canvas, look: CarLook, corner: Float, d: Float, border: Int, borderDp: Float) {
        look.card(path, box, corner, d)
        shadow(c, d) { c.drawPath(path, fill) }
        fill.color = look.colors.surface.copy(alpha = 0.96f).toArgb()
        c.drawPath(path, fill)
        line.color = border
        line.strokeWidth = borderDp * d
        c.drawPath(path, line)
    }

    private inline fun shadow(c: Canvas, d: Float, draw: () -> Unit) {
        fill.color = 0x40000000
        c.save()
        c.translate(0f, 2.5f * d)
        draw()
        c.restore()
    }

    private fun letters(look: CarLook, font: android.graphics.Typeface, sizeDp: Float, d: Float, spacing: Float = 0f) {
        text.typeface = font
        text.textSkewX = look.skew
        text.textSize = sizeDp * d
        text.letterSpacing = spacing
    }

    private fun centered(c: Canvas, look: CarLook, value: String, x: Float, y: Float, color: Int) {
        text.textAlign = Paint.Align.CENTER
        text.color = color
        // Slanted letters lean out to the right of their own middle.
        c.drawText(value, x + look.skew * text.textSize * 0.35f, y, text)
        text.textAlign = Paint.Align.LEFT
    }

    companion object {
        private const val MARGIN = 14f
        private const val GAP = 8f
        private const val BOX_HEIGHT = 78f
        private const val SPEED_NUMBER = 40f
        private const val SIGN_NUMBER = 36f
        private const val WHITE = 0xFFFFFFFF.toInt()

        /** The arrival card Android Auto shows sits in this corner whenever there is an arrival time. */
        fun hasArrivalCard(snap: AutoTelemetrySnapshot): Boolean = when {
            snap.rerouting -> false
            snap.recordingState == RecordingState.IDLE -> snap.activeRoute != null && snap.selectedDestination != null
            else -> snap.paceNote?.offRoute == false
        }

        /** The heading over the running drive, or null when none runs or the arrival card says it all. */
        fun tripTitle(snap: AutoTelemetrySnapshot): String? = when {
            snap.isTestDrive -> "TEST DRIVE"
            hasArrivalCard(snap) -> null
            snap.recordingState == RecordingState.RECORDING -> "RECORDING"
            snap.recordingState == RecordingState.PAUSED -> "PAUSED"
            else -> null
        }
    }
}

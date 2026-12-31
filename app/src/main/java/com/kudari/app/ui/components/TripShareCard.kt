package com.kudari.app.ui.components

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.annotation.RequiresApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.core.graphics.ColorUtils
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kudari.app.AppContainer
import com.kudari.app.data.garage.CardFinish
import com.kudari.app.data.garage.CardShine
import com.kudari.app.data.garage.CardScheme
import com.kudari.app.data.garage.DriveCardBackground
import com.kudari.app.data.garage.DriveCardCar
import com.kudari.app.data.garage.DriveCardLook
import com.kudari.app.data.garage.DriveStat
import com.kudari.app.data.garage.GarageRepository
import com.kudari.app.data.garage.ShareCardStyle
import com.kudari.app.model.DriveTrip
import com.kudari.app.model.Timestamp
import com.kudari.app.model.UnitFormatter
import com.kudari.app.ui.screens.rememberOwnBackground
import com.kudari.app.ui.screens.toCarArt
import com.kudari.app.ui.theme.kudariShape
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Draws a trip card as a 1080 x 1350 image (a portrait post), the way the driver set it up in their
 * [DriveCardLook]. Plain Android canvas drawing, so it renders off screen at full size.
 */
object TripCardRenderer {
    const val WIDTH = 1080
    const val HEIGHT = 1350

    internal const val LEFT = 72f
    internal const val RIGHT = WIDTH - 72f

    internal data class Palette(
        val bg: Int, val bg2: Int, val card: Int, val ink: Int, val muted: Int, val line: Int, val accent: Int
    )

    internal fun palette(dark: Boolean, scheme: CardScheme): Palette {
        val base = if (dark) {
            Palette(0xFF0B0F17.toInt(), 0xFF151B28.toInt(), 0xFF161D2B.toInt(), 0xFFF5F7FA.toInt(), 0xFF97A3B6.toInt(), 0xFF283245.toInt(), 0)
        } else {
            Palette(0xFFF7F7F5.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), 0xFF111827.toInt(), 0xFF6B7280.toInt(), 0xFFE5E7EB.toInt(), 0)
        }
        val accent = (if (dark) scheme.onDark else scheme.onLight).toInt()
        // Orange is Kudari's own look. The other schemes also color the card itself a little.
        if (scheme == CardScheme.ORANGE) return base.copy(accent = accent)
        return base.copy(
            bg = ColorUtils.blendARGB(base.bg, accent, if (dark) 0.05f else 0.04f),
            bg2 = ColorUtils.blendARGB(base.bg2, accent, if (dark) 0.16f else 0.10f),
            card = ColorUtils.blendARGB(base.card, accent, if (dark) 0.10f else 0.03f),
            line = ColorUtils.blendARGB(base.line, accent, 0.25f),
            accent = accent
        )
    }

    /** The colors of a whole card that looks like [look]. */
    internal fun palette(dark: Boolean, look: DriveCardLook, car: DriveCardCar?): Palette {
        val base = palette(dark, look.scheme)
        // The small gray words need to stand out more on a pattern, a picture or a holofoil.
        val busy = look.background != DriveCardBackground.PLAIN || look.finishAt(car?.level ?: 1) == CardFinish.HOLO
        return if (busy) base.copy(muted = ColorUtils.blendARGB(base.muted, base.ink, 0.5f)) else base
    }

    /**
     * [car] is the car the drive was driven in; its level decides whether a foil or holofoil finish
     * is drawn. [scene] is the picture of the look's background, when it has one. [handle] is the
     * driver's social media handle, drawn only when the look shows it.
     */
    fun render(
        trip: DriveTrip,
        look: DriveCardLook,
        dark: Boolean,
        useMetric: Boolean,
        car: DriveCardCar? = null,
        scene: Bitmap? = null,
        handle: String? = null
    ): Bitmap {
        val bmp = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = palette(dark, look, car)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        drawBackground(c, look.background, scene, p, dark)

        val bold = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        val mono = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        val hasRoute = look.showRoute || look.style == ShareCardStyle.ROUTE
        val carArt = car?.art?.takeIf { look.showCar }

        // Header: brand, title and date, with the car on the right when the route has the big spot.
        val headerEnd = if (carArt != null && hasRoute) {
            drawCar(c, carArt, RectF(730f, 50f, RIGHT, 250f))
            710f
        } else {
            RIGHT
        }
        text(c, "KUDARI", LEFT, 110f, 34f, p.accent, bold, letterSpacing = 0.25f)
        text(c, fitted(trip.title.ifBlank { "Drive" }, headerEnd - LEFT, 56f, bold), LEFT, 180f, 56f, p.ink, bold)
        if (look.showDate) {
            val date = (trip.createdAt ?: trip.updatedAt ?: Timestamp.now()).toDate()
            val dateText = SimpleDateFormat("EEE, MMM d yyyy · h:mm a", Locale.US).format(date)
            text(c, dateText, LEFT, 232f, 30f, p.muted, Typeface.DEFAULT)
        }

        val stats = look.shownStats
        val value = { stat: DriveStat -> statValue(stat, trip, useMetric) }

        /** The middle of the card: the route, or the car standing there instead. */
        fun picture(area: RectF, boxed: Boolean) {
            when {
                hasRoute -> drawRoute(c, trip, area, p, dark, boxed)
                carArt != null -> drawCar(c, carArt, area)
            }
        }
        val hasPicture = hasRoute || carArt != null

        when (look.style) {
            ShareCardStyle.STATS -> {
                val rows = (stats.size + 2) / 3
                if (hasPicture) {
                    val gridTop = 1220f - rows * 210f
                    picture(RectF(LEFT, 280f, RIGHT, if (rows > 0) gridTop - 40f else 1220f), boxed = true)
                    grid(c, stats.map { it.label to value(it) }, RectF(LEFT, gridTop, RIGHT, 1220f), p, bold)
                } else {
                    val half = rows * 150f
                    grid(c, stats.map { it.label to value(it) }, RectF(LEFT, 750f - half, RIGHT, 750f + half), p, bold)
                }
            }
            ShareCardStyle.ROUTE -> {
                val gridTop = 1250f - (stats.size + 2) / 3 * 140f
                picture(RectF(40f, 270f, WIDTH - 40f, gridTop - 10f), boxed = false)
                grid(c, stats.map { it.label to value(it) }, RectF(LEFT, gridTop, RIGHT, 1250f), p, bold)
            }
            ShareCardStyle.RALLY -> {
                // Timing board: the first stat huge, then splits-like rows.
                var top = 290f
                stats.firstOrNull()?.let { first ->
                    val board = RectF(LEFT, 290f, RIGHT, 640f)
                    paint.color = if (dark) 0xFF000000.toInt() else 0xFF111827.toInt()
                    c.drawRoundRect(board, 18f, 18f, paint)
                    paint.color = p.accent
                    c.drawRect(board.left, board.top, board.left + 220f, board.top + 14f, paint)
                    c.drawRect(board.left + 240f, board.top, board.left + 300f, board.top + 14f, paint)
                    val isTime = first == DriveStat.TIME
                    val label = if (isTime) "STAGE TIME" else first.label.uppercase(Locale.US)
                    val big = if (isTime) timing(trip.durationSeconds) else value(first)
                    val bigColor = if (look.scheme == CardScheme.ORANGE) 0xFFFFC21A else look.scheme.onDark
                    text(c, label, board.left + 40f, board.top + 90f, 32f, 0xFFB8C0CC.toInt(), bold, letterSpacing = 0.2f)
                    text(c, big, board.left + 40f, board.top + 260f, sizeToFit(big, board.width() - 80f, 170f, mono), bigColor.toInt(), mono)
                    top = 680f
                }
                val rest = stats.drop(1)
                // With nothing in between, the rows follow right under the board.
                val rowsTop = if (hasPicture) 1258f - rest.size * 62f else top + 60f
                picture(RectF(LEFT, top, RIGHT, if (rest.isEmpty()) 1220f else rowsTop - 50f), boxed = true)
                rows(c, rest.map { it.label to value(it) }, LEFT, rowsTop, p, bold, mono)
            }
            ShareCardStyle.MINIMAL -> {
                val first = stats.firstOrNull()
                var rest = stats.drop(1)
                if (first != null) {
                    if (first != DriveStat.DISTANCE) {
                        text(c, first.label.uppercase(Locale.US), LEFT, 370f, 32f, p.muted, bold, letterSpacing = 0.12f)
                    }
                    text(c, value(first), LEFT, 520f, sizeToFit(value(first), RIGHT - LEFT, 150f, bold), p.ink, bold)
                    rest.firstOrNull()?.let { second ->
                        val line = if (first == DriveStat.DISTANCE && second == DriveStat.TIME) "in ${value(second)}" else phrase(second, value(second))
                        text(c, line, LEFT, 600f, 48f, p.muted, Typeface.DEFAULT)
                        rest = rest.drop(1)
                    }
                }
                picture(RectF(LEFT, if (first == null) 300f else 680f, RIGHT, 1180f), boxed = false)
                val line = rest.joinToString("  ·  ") { phrase(it, value(it)) }
                text(c, line, LEFT, 1250f, sizeToFit(line, RIGHT - LEFT, 36f, Typeface.DEFAULT), p.muted, Typeface.DEFAULT)
            }
        }

        drawFooter(c, look, car, handle, p)
        drawFinish(c, look.finishAt(car?.level ?: 1), p, dark)
        return bmp
    }

    /** The line at the bottom, with the driver's handle and car when the look shows them. */
    internal fun drawFooter(c: Canvas, look: DriveCardLook, car: DriveCardCar?, handle: String?, p: Palette) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = p.line
        c.drawRect(LEFT, HEIGHT - 70f, RIGHT, HEIGHT - 68f, paint)
        val footer = listOfNotNull(
            handle?.takeIf { look.showHandle },
            car?.takeIf { look.showCar }?.let { "${it.name} · Lvl ${it.level}" }
        )
        // KUDARI is already at the top, so its line makes room when both others are there.
        val left = if (footer.size == 2) footer[0] else "Recorded with Kudari"
        val half = (RIGHT - LEFT) / 2 - 12f
        text(c, fitted(left, half, 26f, Typeface.DEFAULT), LEFT, HEIGHT - 28f, 26f, p.muted, Typeface.DEFAULT)
        footer.lastOrNull()?.let {
            text(c, fitted(it, half, 26f, Typeface.DEFAULT), RIGHT, HEIGHT - 28f, 26f, p.muted, Typeface.DEFAULT, align = Paint.Align.RIGHT)
        }
    }

    private fun statValue(stat: DriveStat, trip: DriveTrip, useMetric: Boolean): String {
        val unit = UnitFormatter.speedUnit(useMetric)
        return when (stat) {
            DriveStat.DISTANCE -> UnitFormatter.formatDistance(trip.distanceMeters, useMetric)
            DriveStat.TIME -> UnitFormatter.formatDuration(trip.durationSeconds)
            DriveStat.TOP_SPEED -> "${UnitFormatter.formatSpeedInt(trip.maxSpeedMph, useMetric)} $unit"
            DriveStat.AVG_SPEED -> "${UnitFormatter.formatSpeedInt(trip.avgSpeedMph, useMetric)} $unit"
            DriveStat.PEAK_G -> String.format(Locale.US, "%.2f g", UnitFormatter.ms2ToG(trip.maxAccelerationMs2))
            DriveStat.ALERTS -> trip.speedLimitViolations.toString()
        }
    }

    /** A stat as it reads in a line of text. */
    private fun phrase(stat: DriveStat, value: String): String = when (stat) {
        DriveStat.DISTANCE, DriveStat.TIME -> value
        DriveStat.TOP_SPEED -> "Top $value"
        DriveStat.AVG_SPEED -> "Avg $value"
        DriveStat.PEAK_G -> "Peak $value"
        DriveStat.ALERTS -> if (value == "1") "1 alert" else "$value alerts"
    }

    internal fun drawBackground(c: Canvas, background: DriveCardBackground, scene: Bitmap?, p: Palette, dark: Boolean) {
        val w = WIDTH.toFloat()
        val h = HEIGHT.toFloat()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        paint.shader = LinearGradient(0f, 0f, 0f, h, p.bg, p.bg2, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, paint)
        paint.shader = null
        when (background) {
            DriveCardBackground.PLAIN -> Unit
            DriveCardBackground.CARBON -> {
                // A twill weave: each strand passes over two others, one step further along every row.
                val cell = 18f
                for (row in 0..(h / cell).toInt()) for (col in 0..(w / cell).toInt()) {
                    val over = (row + col) % 4 < 2
                    paint.color = ColorUtils.setAlphaComponent(p.line, if (over) 150 else 45)
                    c.drawRect(col * cell + 1f, row * cell + 1f, (col + 1) * cell - 1f, (row + 1) * cell - 1f, paint)
                }
            }
            DriveCardBackground.CONTOURS -> {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 3f
                paint.color = p.line
                for ((cx, cy) in listOf(850f to 230f, 170f to 1130f)) for (ring in 1..13) {
                    val line = Path()
                    for (step in 0..120) {
                        val a = step / 120.0 * 2 * Math.PI
                        val r = ring * 62f * (1 + 0.16 * sin(a * 3 + ring * 0.22) + 0.08 * sin(a * 5 - ring * 0.35)).toFloat()
                        val x = cx + r * cos(a).toFloat()
                        val y = cy + r * sin(a).toFloat() * 0.8f
                        if (step == 0) line.moveTo(x, y) else line.lineTo(x, y)
                    }
                    line.close()
                    c.drawPath(line, paint)
                }
            }
            DriveCardBackground.CHECKERED -> {
                // A flag that fades out toward the middle, where the numbers are.
                val cell = 90f
                for (row in 0 until (h / cell).toInt()) for (col in 0 until (w / cell).toInt()) {
                    if ((row + col) % 2 != 0) continue
                    val edge = abs((row + 0.5f) * cell - h / 2) / (h / 2)
                    paint.color = ColorUtils.setAlphaComponent(p.line, (30 + 200 * edge * edge).toInt())
                    c.drawRect(col * cell, row * cell, (col + 1) * cell, (row + 1) * cell, paint)
                }
            }
            else -> if (scene != null) {
                val scale = max(w / scene.width, h / scene.height)
                val sw = scene.width * scale
                val sh = scene.height * scale
                c.drawBitmap(scene, null, RectF((w - sw) / 2, (h - sh) / 2, (w + sw) / 2, (h + sh) / 2), paint)
                // Toned down, so the words stay readable on top of it.
                paint.color = ColorUtils.setAlphaComponent(p.bg, if (dark) 175 else 200)
                c.drawRect(0f, 0f, w, h, paint)
            }
        }
    }

    /** The car's see-through picture or its photo, as big as fits in [area], standing on its bottom edge. */
    internal fun drawCar(c: Canvas, art: Bitmap, area: RectF) {
        val scale = min(area.width() / art.width, area.height() / art.height)
        val w = art.width * scale
        val h = art.height * scale
        val left = area.centerX() - w / 2
        c.drawBitmap(art, null, RectF(left, area.bottom - h, left + w, area.bottom), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
    }

    /** A shiny frame, and light (foil) or a rainbow (holofoil) over the whole card. */
    internal fun drawFinish(c: Canvas, finish: CardFinish, p: Palette, dark: Boolean) {
        if (finish == CardFinish.PLAIN) return
        val w = WIDTH.toFloat()
        val h = HEIGHT.toFloat()
        val rainbow = intArrayOf(
            0xFFFF3D81.toInt(), 0xFFFFB03A.toInt(), 0xFFE9FF4D.toInt(), 0xFF3DFFA2.toInt(),
            0xFF3DC8FF.toInt(), 0xFF8A5CFF.toInt(), 0xFFFF3D81.toInt()
        )
        val white = 0xFFFFFFFF.toInt()
        val holo = finish == CardFinish.HOLO

        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        // Light can't be added to a white card, so there the finish is a tint instead.
        paint.xfermode = PorterDuffXfermode(if (dark) PorterDuff.Mode.SCREEN else PorterDuff.Mode.MULTIPLY)
        if (holo) {
            val tints = IntArray(rainbow.size) {
                if (dark) ColorUtils.blendARGB(0xFF000000.toInt(), rainbow[it], 0.18f) else ColorUtils.blendARGB(white, rainbow[it], 0.24f)
            }
            paint.shader = LinearGradient(0f, 0f, w * 0.75f, h * 0.55f, tints, null, Shader.TileMode.REPEAT)
            c.drawRect(0f, 0f, w, h, paint)
        }
        // The same soft sheen and sparkle as on the Garage cards, with the light standing still.
        val none = if (dark) 0xFF000000.toInt() else white
        val lit = if (dark) white else 0xFF000000.toInt()
        val reachX = w * 0.95f
        val reachY = h * 0.45f
        val left = w * 0.45f - reachX / 2
        val top = h * 0.3f - reachY / 2
        paint.shader = LinearGradient(
            left, top, left + reachX, top + reachY,
            IntArray(CardShine.STOPS.size) { ColorUtils.blendARGB(none, lit, CardShine.light(CardShine.STOPS[it]) * CardShine.sheen(finish)) },
            CardShine.STOPS.toFloatArray(),
            Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, paint)
        paint.shader = null
        paint.xfermode = null
        // White flecks don't show on a white card.
        if (dark) for (fleck in CardShine.flecks) {
            val x = fleck.x * w
            val y = fleck.y * h
            val light = CardShine.light(((x - left) * reachX + (y - top) * reachY) / (reachX * reachX + reachY * reachY))
            paint.color = ColorUtils.setAlphaComponent(white, (light * fleck.sparkle(0f, 0f) * (0.4f + fleck.size * 0.55f) * 255).toInt())
            c.drawCircle(x, y, w / 300f * (0.3f + fleck.size * 0.5f), paint)
        }
        paint.color = white

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 14f
        val shine = ColorUtils.blendARGB(p.accent, white, 0.65f)
        val shade = ColorUtils.blendARGB(p.accent, 0xFF000000.toInt(), 0.35f)
        paint.shader = LinearGradient(
            0f, 0f, w, h,
            if (holo) rainbow else intArrayOf(p.accent, shine, shade, p.accent, shine, p.accent, shade),
            null, Shader.TileMode.CLAMP
        )
        c.drawRect(7f, 7f, w - 7f, h - 7f, paint)
    }

    private fun timing(seconds: Long): String {
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%d:%02d", m, s)
    }

    private fun widthOf(s: String, size: Float, tf: Typeface): Float = Paint(Paint.ANTI_ALIAS_FLAG).run {
        textSize = size
        typeface = tf
        measureText(s)
    }

    /** [s], cut short with a … when it is wider than [width]. */
    internal fun fitted(s: String, width: Float, size: Float, tf: Typeface): String {
        if (widthOf(s, size, tf) <= width) return s
        var end = s.length
        while (end > 0 && widthOf(s.take(end).trimEnd() + "…", size, tf) > width) end--
        // Never half of an emoji.
        if (end > 0 && s[end - 1].isHighSurrogate()) end--
        return s.take(end).trimEnd() + "…"
    }

    /** [size], or as small as it takes for [s] to fit in [width]. */
    internal fun sizeToFit(s: String, width: Float, size: Float, tf: Typeface): Float =
        size * min(1f, width / widthOf(s, size, tf).coerceAtLeast(1f))

    internal fun text(
        c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, tf: Typeface,
        letterSpacing: Float = 0f, align: Paint.Align = Paint.Align.LEFT
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.textSize = size
        paint.color = color
        paint.typeface = tf
        paint.letterSpacing = letterSpacing
        paint.textAlign = align
        c.drawText(s, x, y, paint)
    }

    /** Up to three stats a row; a shorter row gets wider boxes. */
    internal fun grid(c: Canvas, stats: List<Pair<String, String>>, area: RectF, p: Palette, bold: Typeface) {
        if (stats.isEmpty()) return
        // Four look better as two and two.
        val lines = stats.chunked(if (stats.size == 4) 2 else 3)
        val cellH = area.height() / lines.size
        val low = cellH < 170f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        lines.forEachIndexed { row, line ->
            val cellW = area.width() / line.size
            line.forEachIndexed { col, (label, value) ->
                val r = RectF(area.left + col * cellW + 8f, area.top + row * cellH + 8f, area.left + (col + 1) * cellW - 8f, area.top + (row + 1) * cellH - 8f)
                paint.color = p.card
                paint.style = Paint.Style.FILL
                c.drawRoundRect(r, 24f, 24f, paint)
                paint.color = p.line
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 2f
                c.drawRoundRect(r, 24f, 24f, paint)
                text(c, label.uppercase(Locale.US), r.left + 28f, r.top + if (low) 42f else 56f, if (low) 22f else 26f, p.muted, bold, letterSpacing = 0.12f)
                val size = sizeToFit(value, r.width() - 56f, if (low) 46f else 58f, bold)
                text(c, value, r.left + 28f, r.bottom - if (low) 24f else 40f, size, p.ink, bold)
            }
        }
    }

    private fun rows(c: Canvas, items: List<Pair<String, String>>, x: Float, top: Float, p: Palette, bold: Typeface, mono: Typeface) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        items.forEachIndexed { i, (label, value) ->
            val y = top + i * 62f
            text(c, label.uppercase(Locale.US), x, y, 30f, p.muted, bold, letterSpacing = 0.12f)
            text(c, value, WIDTH - x, y, 40f, p.ink, mono, align = Paint.Align.RIGHT)
            paint.color = p.line
            c.drawRect(x, y + 18f, WIDTH - x, y + 20f, paint)
        }
    }

    /** The driven route, coloured green to red by speed (the speed-heat look). */
    private fun drawRoute(c: Canvas, trip: DriveTrip, area: RectF, p: Palette, dark: Boolean, boxed: Boolean) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        if (boxed) {
            paint.color = p.card
            c.drawRoundRect(area, 28f, 28f, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2f
            paint.color = p.line
            c.drawRoundRect(area, 28f, 28f, paint)
            paint.style = Paint.Style.FILL
        }
        val pts = trip.parsedRoutePoints()
        if (pts.size < 2) {
            text(c, "No route recorded", area.centerX(), area.centerY(), 34f, p.muted, Typeface.DEFAULT, align = Paint.Align.CENTER)
            return
        }
        val minLat = pts.minOf { it.lat }
        val maxLat = pts.maxOf { it.lat }
        val minLng = pts.minOf { it.lng }
        val maxLng = pts.maxOf { it.lng }
        val cosLat = cos(Math.toRadians((minLat + maxLat) / 2.0))
        val w = max((maxLng - minLng) * cosLat, 1e-6)
        val h = max(maxLat - minLat, 1e-6)
        val inset = 48f
        val scale = min((area.width() - 2 * inset) / w, (area.height() - 2 * inset) / h)
        val ox = area.left + (area.width() - w * scale).toFloat() / 2f
        val oy = area.top + (area.height() - h * scale).toFloat() / 2f
        fun x(lng: Double) = ox + ((lng - minLng) * cosLat * scale).toFloat()
        fun y(lat: Double) = oy + ((maxLat - lat) * scale).toFloat()

        val top = max(pts.maxOf { it.speedMph }, 1.0)
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        // Halo under the line.
        val halo = Path().apply {
            moveTo(x(pts[0].lng), y(pts[0].lat))
            for (k in 1 until pts.size) lineTo(x(pts[k].lng), y(pts[k].lat))
        }
        paint.strokeWidth = 22f
        paint.color = if (dark) 0x55000000 else 0x33000000
        c.drawPath(halo, paint)
        paint.strokeWidth = 12f
        for (k in 1 until pts.size) {
            paint.color = heat((pts[k].speedMph / top).toFloat())
            c.drawLine(x(pts[k - 1].lng), y(pts[k - 1].lat), x(pts[k].lng), y(pts[k].lat), paint)
        }
        paint.style = Paint.Style.FILL
        paint.color = 0xFF22C55E.toInt()
        c.drawCircle(x(pts.first().lng), y(pts.first().lat), 16f, paint)
        paint.color = 0xFFEF4444.toInt()
        c.drawCircle(x(pts.last().lng), y(pts.last().lat), 16f, paint)
        paint.color = p.ink
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 4f
        c.drawCircle(x(pts.last().lng), y(pts.last().lat), 16f, paint)
    }

    private fun heat(f: Float): Int {
        val t = f.coerceIn(0f, 1f)
        // green -> yellow -> red
        val r = if (t < 0.5f) (34 + (250 - 34) * (t / 0.5f)).toInt() else 250 - ((250 - 239) * ((t - 0.5f) / 0.5f)).toInt()
        val g = if (t < 0.5f) (197 + (204 - 197) * (t / 0.5f)).toInt() else (204 - (204 - 68) * ((t - 0.5f) / 0.5f)).toInt()
        val b = if (t < 0.5f) (94 - 94 * (t / 0.5f)).toInt() else (21 + (68 - 21) * ((t - 0.5f) / 0.5f)).toInt()
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}

/** Saving and sharing images and files made by the app. */
object ShareFiles {
    private const val AUTHORITY_SUFFIX = ".updates"

    /**
     * Saves [bitmap] to Pictures/Kudari. Returns true when saved, and tells the person when it
     * couldn't be. Android 9 and older share instead.
     */
    fun saveToGallery(context: Context, bitmap: Bitmap, name: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            shareImage(context, bitmap, name)
            return false
        }
        val saved = runCatching { writeToGallery(context, bitmap, name) }.getOrDefault(false)
        if (!saved) {
            Toast.makeText(context, "Couldn't save the picture. Check that the phone has free space.", Toast.LENGTH_LONG).show()
        }
        return saved
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun writeToGallery(context: Context, bitmap: Bitmap, name: String): Boolean {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "$name.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Kudari")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
        return try {
            val written = resolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (written != true) throw IOException("The picture was not written")
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            true
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            false
        }
    }

    fun shareImage(context: Context, bitmap: Bitmap, name: String) {
        val file = File(sharedDir(context), "$name.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        share(context, file, "image/png")
    }

    /** Shares a text file such as a GPX export. */
    fun shareText(context: Context, text: String, fileName: String, mime: String) {
        val file = File(sharedDir(context), fileName)
        file.writeText(text)
        share(context, file, mime)
    }

    private fun sharedDir(context: Context): File =
        File(context.cacheDir, "shared").apply {
            mkdirs()
            // Only the latest few shared files are kept.
            listFiles()?.sortedByDescending { it.lastModified() }?.drop(5)?.forEach { it.delete() }
        }

    private fun share(context: Context, file: File, mime: String) {
        val uri = FileProvider.getUriForFile(context, context.packageName + AUTHORITY_SUFFIX, file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun safeName(s: String): String = s.replace(Regex("[^A-Za-z0-9_-]+"), "_").trim('_').take(40).ifBlank { "kudari" }
}

/** Set up the card, preview it, then save it to Photos or share it. The setup is kept for next time. */
@Composable
fun TripShareDialog(
    trip: DriveTrip,
    useMetric: Boolean,
    initialDark: Boolean,
    onDismiss: () -> Unit,
    onMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val repo = remember { GarageRepository(context) }
    val saved = remember { repo.store.driveCardLook }
    var look by remember { mutableStateOf(saved) }
    val dark = look.dark ?: initialDark
    val handle = remember { repo.store.social?.let { "${it.platform.label} ${it.text}" } }
    // Null until it is read. The card is drawn right away, and again with the car if it needs it.
    val car by produceState<DriveCardCar?>(null, trip.vehicleId) { value = repo.carForDrive(trip.vehicleId) }
    val ownScene by GarageRepository.pictureRevision.collectAsStateWithLifecycle()
    val firstOwnScene = remember { ownScene }
    val bitmap by produceState<Bitmap?>(null, trip.id, look, dark, useMetric, car, ownScene) {
        value = withContext(Dispatchers.Default) {
            val scene = look.background.scene?.let(repo::scene)
            TripCardRenderer.render(trip, look, dark, useMetric, car, scene, handle)
        }
    }
    val fileName = remember(trip.id) { "kudari_" + ShareFiles.safeName(trip.title) }

    fun update(new: DriveCardLook) {
        look = new
        repo.store.driveCardLook = new
    }

    fun close() {
        if (look != saved || ownScene != firstOwnScene) AppContainer.get(context).tripRepository.onGarageChanged()
        onDismiss()
    }

    ShareCardDialog(
        title = "Trip card",
        picture = bitmap,
        fileName = fileName,
        showsPhoto = look.showCar && car?.isPhoto == true,
        tabs = CardTab.entries,
        onClose = ::close,
        onMessage = onMessage
    ) { tab, onTab ->
        DriveCardOptions(tab, onTab, look, dark, car, handle, onLook = ::update)
    }
}

/**
 * A card with its buttons: customize, save and share. Customizing it is a screen of its own, with
 * the [options] of one of the [tabs] at a time. [above] goes between the title and the card.
 */
@Composable
internal fun ShareCardDialog(
    title: String,
    /** Null until it is drawn. */
    picture: Bitmap?,
    fileName: String,
    showsPhoto: Boolean,
    tabs: List<CardTab>,
    onClose: () -> Unit,
    onMessage: (String) -> Unit,
    above: @Composable () -> Unit = {},
    options: @Composable (tab: CardTab, onTab: (CardTab) -> Unit) -> Unit
) {
    val context = LocalContext.current
    var customizing by rememberSaveable { mutableStateOf(false) }
    var tab by rememberSaveable { mutableStateOf(tabs.first()) }

    // On a small phone, or one held sideways, everything scrolls. Otherwise the card and the buttons stay in place.
    val screenHeight = LocalConfiguration.current.screenHeightDp.dp
    val short = screenHeight < 700.dp

    Dialog(onDismissRequest = { if (customizing) customizing = false else onClose() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = kudariShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .padding(16.dp)
                .fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .then(if (short) Modifier.verticalScroll(rememberScrollState()) else Modifier),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (customizing) "Customize" else title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, contentDescription = "Close") }
                }
                if (!customizing) above()
                // The card stays in view while it is being changed.
                Box(
                    modifier = Modifier
                        .heightIn(max = minOf(400.dp, maxOf(screenHeight, 700.dp) * 0.45f))
                        .aspectRatio(TripCardRenderer.WIDTH / TripCardRenderer.HEIGHT.toFloat())
                        .align(Alignment.CenterHorizontally)
                ) {
                    picture?.let {
                        Image(
                            bitmap = it.asImageBitmap(),
                            contentDescription = "Preview: $title",
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                if (showsPhoto) {
                    Text(
                        "This shows your real photo. Check for your license plate before you share it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (customizing) {
                    Column(
                        modifier = if (short) Modifier else Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
                    ) {
                        options(tab) { tab = it }
                    }
                    CardSteps(tabs, tab, { tab = it }, onDone = { customizing = false })
                } else {
                    OutlinedButton(
                        onClick = {
                            tab = tabs.first()
                            customizing = true
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("drive_card_customize")
                    ) {
                        Icon(Icons.Rounded.Tune, null, modifier = Modifier.size(18.dp))
                        Text("  Customize")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                val card = picture ?: return@OutlinedButton
                                val done = runCatching { ShareFiles.saveToGallery(context, card, fileName) }.getOrDefault(false)
                                if (done) onMessage("$title saved to Pictures/Kudari")
                            },
                            enabled = picture != null,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Download, null, modifier = Modifier.size(18.dp))
                            Text("  Save")
                        }
                        Button(
                            onClick = { picture?.let { runCatching { ShareFiles.shareImage(context, it, fileName) } } },
                            enabled = picture != null,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Share, null, modifier = Modifier.size(18.dp))
                            Text("  Share")
                        }
                    }
                }
            }
        }
    }
}

/** What the drive card shows and how it looks, one tab at a time. */
@Composable
internal fun DriveCardOptions(
    tab: CardTab,
    onTab: (CardTab) -> Unit,
    look: DriveCardLook,
    dark: Boolean,
    car: DriveCardCar?,
    handle: String?,
    tabs: List<CardTab> = CardTab.entries,
    /** A card for a whole month has its own numbers, and no route or date to leave off. */
    forMonth: Boolean = false,
    onLook: (DriveCardLook) -> Unit
) {
    val level = car?.level ?: 1
    CardTabs(tabs, tab, onTab) {
        when (tab) {
            CardTab.LAYOUT -> ShareCardStyle.entries.forEach { s ->
                Choice(s.label, s == look.style, "drive_card_layout_${s.name.lowercase()}") { onLook(look.copy(style = s)) }
            }
            CardTab.SHOW -> {
                if (!forMonth) {
                    DriveStat.entries.forEach { stat ->
                        Choice(stat.label, stat in look.shownStats, "drive_card_stat_${stat.name.lowercase()}") { onLook(look.toggled(stat)) }
                    }
                    // The Route layout is nothing without it.
                    if (look.style != ShareCardStyle.ROUTE) {
                        Choice("Route", look.showRoute, "drive_card_route") { onLook(look.copy(showRoute = !look.showRoute)) }
                    }
                    Choice("Date", look.showDate, "drive_card_date") { onLook(look.copy(showDate = !look.showDate)) }
                }
                if (car != null) Choice(if (forMonth) "Most driven car" else "My car", look.showCar, "drive_card_car") { onLook(look.copy(showCar = !look.showCar)) }
                if (handle != null) Choice(handle, look.showHandle, "drive_card_handle") { onLook(look.copy(showHandle = !look.showHandle)) }
            }
            CardTab.BACKGROUND -> {
                val art = remember(car) { car?.takeIf { !it.isPhoto }?.art?.toCarArt() }
                val own = rememberOwnBackground(art) { onLook(look.copy(background = DriveCardBackground.OWN)) }
                DriveCardBackground.entries.forEach { bg ->
                    Choice(bg.label, bg == look.background, "drive_card_bg_${bg.key}") {
                        if (bg == DriveCardBackground.OWN) own.pick(isPicked = look.background == bg) else onLook(look.copy(background = bg))
                    }
                }
                if (look.background == DriveCardBackground.OWN) {
                    Text("Tap Your own again to change the picture.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            CardTab.COLOR -> {
                CardScheme.entries.forEach { scheme ->
                    ColorChoice(Color(if (dark) scheme.onDark else scheme.onLight), scheme.label, scheme == look.scheme, "drive_card_color_${scheme.key}") {
                        onLook(look.copy(scheme = scheme))
                    }
                }
                Choice("Light", !dark, "drive_card_light") { onLook(look.copy(dark = false)) }
                Choice("Dark", dark, "drive_card_dark") { onLook(look.copy(dark = true)) }
            }
            CardTab.FINISH -> CardFinish.entries.forEach { finish ->
                val unlocked = level >= finish.fromLevel
                Choice(
                    if (unlocked) finish.label else "${finish.label}, level ${finish.fromLevel}",
                    finish == look.finishAt(level),
                    "drive_card_finish_${finish.key}",
                    unlocked
                ) { onLook(look.copy(finish = finish)) }
            }
        }
    }
}

@Composable
private fun Choice(label: String, picked: Boolean, tag: String, unlocked: Boolean = true, onClick: () -> Unit) {
    FilterChip(
        selected = picked,
        onClick = onClick,
        enabled = unlocked,
        label = { Text(label) },
        leadingIcon = if (unlocked) null else {
            { Icon(Icons.Rounded.Lock, "Locked", modifier = Modifier.size(16.dp)) }
        },
        modifier = Modifier.testTag(tag)
    )
}

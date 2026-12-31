package com.kudari.app.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kudari.app.AppContainer
import com.kudari.app.data.garage.DriveCardCar
import com.kudari.app.data.garage.DriveCardLook
import com.kudari.app.data.garage.GarageRepository
import com.kudari.app.data.garage.GarageXp
import com.kudari.app.model.DriveMonth
import com.kudari.app.model.UnitFormatter
import com.kudari.app.ui.theme.kudariShape
import java.util.Calendar
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Draws a month of driving in the style of the trip card ([TripCardRenderer]). It has a calendar
 * where the trip card has its route: a month of routes would show where the driver lives.
 */
object MonthCardRenderer {
    /** [newRoadMeters] is the distance on roads never driven before. [today] tells whether the month is over. */
    fun render(
        month: DriveMonth,
        newRoadMeters: Double,
        look: DriveCardLook,
        dark: Boolean,
        useMetric: Boolean,
        car: DriveCardCar? = null,
        scene: Bitmap? = null,
        handle: String? = null,
        today: Calendar = Calendar.getInstance()
    ): Bitmap = with(TripCardRenderer) {
        val bmp = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = palette(dark, look, car)
        val bold = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        drawBackground(c, look.background, scene, p, dark)

        val carArt = car?.art?.takeIf { look.showCar }
        if (carArt != null) drawCar(c, carArt, RectF(690f, 60f, RIGHT, 400f))
        val headerEnd = if (carArt != null) 670f else RIGHT
        text(c, "KUDARI", LEFT, 110f, 34f, p.accent, bold, letterSpacing = 0.25f)
        text(c, month.title, LEFT, 180f, sizeToFit(month.title, headerEnd - LEFT, 56f, bold), p.ink, bold)

        val total = distance(month.meters, useMetric)
        text(c, total, LEFT, 340f, sizeToFit(total, headerEnd - LEFT, 130f, bold), p.ink, bold)
        val drives = "in ${count(month.drives, "drive")}" + if (isCurrent(month, today)) " so far" else ""
        text(c, drives, LEFT, 405f, 44f, p.muted, Typeface.DEFAULT)

        calendar(c, month, RectF(LEFT, 450f, RIGHT, 1010f), p, bold, today)
        grid(
            c,
            listOf(
                "Time" to UnitFormatter.formatEta(month.seconds),
                "New roads" to distance(newRoadMeters, useMetric),
                "Longest drive" to distance(month.longestMeters, useMetric)
            ),
            RectF(LEFT - 8f, 1020f, RIGHT + 8f, 1230f), p, bold
        )
        drawFooter(c, look, car, handle, p)
        drawFinish(c, look.finishAt(car?.level ?: 1), p, dark)
        bmp
    }

    /** Every day of the month, filled in more the further it was driven. */
    private fun calendar(c: Canvas, month: DriveMonth, area: RectF, p: TripCardRenderer.Palette, bold: Typeface, today: Calendar) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = p.card
        c.drawRoundRect(area, 28f, 28f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = p.line
        c.drawRoundRect(area, 28f, 28f, paint)

        val days = Calendar.getInstance().apply {
            clear()
            set(month.year, month.month, 1)
        }
        val blanks = blanksBefore(days)
        val last = days.getActualMaximum(Calendar.DAY_OF_MONTH)
        val end = if (isCurrent(month, today)) today[Calendar.DAY_OF_MONTH] else last
        val left = area.left + 24f
        val cellW = (area.width() - 48f) / 7
        val top = area.top + 116f
        val cellH = (area.bottom - 20f - top) / ((blanks + last + 6) / 7)
        TripCardRenderer.text(c, "${count(month.metersByDay.size, "day")} with a drive", left + 6f, area.top + 50f, 28f, p.ink, bold)
        for (col in 0..6) {
            val letter = "SMTWTFS"[(days.firstDayOfWeek - 1 + col) % 7].toString()
            TripCardRenderer.text(c, letter, left + (col + 0.5f) * cellW, area.top + 100f, 24f, p.muted, bold, align = Paint.Align.CENTER)
        }
        val most = month.metersByDay.values.max()
        for (day in 1..last) {
            val at = blanks + day - 1
            val x = left + at % 7 * cellW
            val y = top + at / 7 * cellH
            val box = RectF(x + 5f, y + 5f, x + cellW - 5f, y + cellH - 5f)
            val meters = month.metersByDay[day]
            val fill = meters?.let { ColorUtils.blendARGB(p.card, p.accent, shade(it, most)) }
            paint.style = if (fill != null) Paint.Style.FILL else Paint.Style.STROKE
            paint.color = fill ?: p.line
            c.drawRoundRect(box, 14f, 14f, paint)
            val ink = when {
                // Whichever reads better on the filled-in day.
                fill != null -> listOf(p.ink, p.bg).maxBy { ColorUtils.calculateContrast(it, fill) }
                day > end -> ColorUtils.blendARGB(p.card, p.muted, 0.55f)
                else -> p.muted
            }
            val size = 28f
            TripCardRenderer.text(
                c, day.toString(), box.centerX(), box.centerY() + size * 0.36f, size, ink,
                if (fill != null) bold else Typeface.DEFAULT, align = Paint.Align.CENTER
            )
        }
    }

    /** Four steps, so days are easy to tell apart. */
    private fun shade(meters: Double, most: Double): Float = when {
        meters > most * 0.75 -> 1f
        meters > most * 0.5 -> 0.75f
        meters > most * 0.25 -> 0.52f
        else -> 0.3f
    }

    /** Empty days in the first week, before the 1st. Weeks start on the phone's own first day. */
    internal fun blanksBefore(first: Calendar): Int = (first[Calendar.DAY_OF_WEEK] - first.firstDayOfWeek + 7) % 7

    internal fun isCurrent(month: DriveMonth, today: Calendar): Boolean =
        month.year == today[Calendar.YEAR] && month.month == today[Calendar.MONTH]

    internal fun count(n: Int, what: String): String = String.format(Locale.US, "%,d %s%s", n, what, if (n == 1) "" else "s")

    /** A month's distance needs no hundredths. */
    internal fun distance(meters: Double, useMetric: Boolean): String {
        val far = meters / if (useMetric) 1000.0 else 1609.344
        // From where %.1f would show 100.0.
        return String.format(Locale.US, if (far >= 99.95) "%,.0f %s" else "%.1f %s", far, if (useMetric) "km" else "mi")
    }
}

/** Opens the month cards from Trip Stats. Shows the newest month with a drive. */
@Composable
internal fun MonthRow(month: DriveMonth, useMetric: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = kudariShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("month_card_open")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            Icon(Icons.Rounded.CalendarMonth, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text("Your ${month.name}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    "${MonthCardRenderer.distance(month.meters, useMetric)} in ${MonthCardRenderer.count(month.drives, "drive")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** The card of each of [months], newest first, to customize, save or share. */
@Composable
internal fun MonthCardDialog(
    months: List<DriveMonth>,
    useMetric: Boolean,
    initialDark: Boolean,
    onDismiss: () -> Unit,
    onMessage: (String) -> Unit,
    repo: GarageRepository = GarageRepository(LocalContext.current)
) {
    val context = LocalContext.current
    val garage = remember { repo }
    val saved = remember { garage.store.monthCardLook }
    var look by remember { mutableStateOf(saved) }
    var picked by rememberSaveable { mutableIntStateOf(months.first().key) }
    val at = months.indexOfFirst { it.key == picked }.coerceAtLeast(0)
    val month = months[at]
    val dark = look.dark ?: initialDark
    val handle = remember { garage.store.social?.let { "${it.platform.label} ${it.text}" } }

    // Each is null until it is read, and says what it was read for: the card waits for both.
    val newRoads by produceState<Map<String, Double>?>(null, months) {
        value = withContext(Dispatchers.Default) {
            GarageXp.newRoads(garage.currentDrives().map { garage.driveOf(it) }).associate { it.drive.id to it.meters }
        }
    }
    val loadedCar by produceState<Pair<String, DriveCardCar?>?>(null, month.vehicleId) {
        // The month's most driven car. Never the one being driven now when no drive has a car.
        value = month.vehicleId to month.vehicleId.takeIf { it.isNotEmpty() }?.let { garage.carForDrive(it) }
    }
    val car = loadedCar?.takeIf { it.first == month.vehicleId }?.second
    val ownScene by GarageRepository.pictureRevision.collectAsStateWithLifecycle()
    val firstOwnScene = remember { ownScene }
    val drawn by produceState<Pair<DriveMonth, Bitmap>?>(null, month, look, dark, useMetric, loadedCar, newRoads, ownScene) {
        val roads = newRoads ?: return@produceState
        if (loadedCar?.first != month.vehicleId) return@produceState
        value = withContext(Dispatchers.Default) {
            val scene = look.background.scene?.let(garage::scene)
            val newMeters = month.tripIds.sumOf { roads[it] ?: 0.0 }
            month to MonthCardRenderer.render(month, newMeters, look, dark, useMetric, car, scene, handle)
        }
    }
    val tabs = CardTab.entries.filter {
        it != CardTab.LAYOUT && (it != CardTab.SHOW || car != null || handle != null)
    }

    ShareCardDialog(
        title = "Your ${month.name}",
        picture = drawn?.takeIf { it.first == month }?.second,
        fileName = "kudari_" + ShareFiles.safeName(month.title),
        showsPhoto = look.showCar && car?.isPhoto == true,
        tabs = tabs,
        onClose = {
            if (look != saved || ownScene != firstOwnScene) AppContainer.get(context).tripRepository.onGarageChanged()
            onDismiss()
        },
        onMessage = onMessage,
        above = {
            if (months.size > 1) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { picked = months[at + 1].key },
                        enabled = at < months.lastIndex,
                        modifier = Modifier.testTag("month_card_earlier")
                    ) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "Earlier month") }
                    Text(
                        month.title,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("month_card_title")
                    )
                    IconButton(
                        onClick = { picked = months[at - 1].key },
                        enabled = at > 0,
                        modifier = Modifier.testTag("month_card_later")
                    ) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = "Later month") }
                }
            }
        }
    ) { tab, onTab ->
        DriveCardOptions(tab, onTab, look, dark, car, handle, tabs, forMonth = true) {
            look = it
            garage.store.monthCardLook = it
        }
    }
}

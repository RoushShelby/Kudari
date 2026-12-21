package com.kudari.app.ui.components

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.kudari.app.ui.theme.kudariShape
import com.kudari.app.model.DriveTrip
import com.kudari.app.model.Timestamp
import com.kudari.app.model.UnitFormatter
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/** Looks for the shareable trip card. */
enum class ShareCardStyle(val label: String) {
    STATS("Full stats"),
    ROUTE("Route"),
    RALLY("Rally timing"),
    MINIMAL("Minimal")
}

/**
 * Draws a trip card as a 1080 x 1350 image (a portrait post), in light or dark, in one of the
 * [ShareCardStyle] looks. Plain Android canvas drawing, so it renders off screen at full size.
 */
object TripCardRenderer {
    const val WIDTH = 1080
    const val HEIGHT = 1350

    private data class Palette(
        val bg: Int, val bg2: Int, val card: Int, val ink: Int, val muted: Int, val line: Int, val accent: Int
    )

    private fun palette(dark: Boolean) = if (dark) {
        Palette(0xFF0B0F17.toInt(), 0xFF151B28.toInt(), 0xFF161D2B.toInt(), 0xFFF5F7FA.toInt(), 0xFF97A3B6.toInt(), 0xFF283245.toInt(), 0xFFFF7A3D.toInt())
    } else {
        Palette(0xFFF7F7F5.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), 0xFF111827.toInt(), 0xFF6B7280.toInt(), 0xFFE5E7EB.toInt(), 0xFFE85D1F.toInt())
    }

    fun render(trip: DriveTrip, style: ShareCardStyle, dark: Boolean, useMetric: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = palette(dark)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, 0f, HEIGHT.toFloat(), p.bg, p.bg2, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), paint)
        paint.shader = null

        val bold = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        val mono = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        val date = (trip.createdAt ?: trip.updatedAt ?: Timestamp.now()).toDate()
        val dateText = SimpleDateFormat("EEE, MMM d yyyy · h:mm a", Locale.US).format(date)
        val title = trip.title.ifBlank { "Drive" }
        val unit = UnitFormatter.speedUnit(useMetric)

        // Header: brand, title and date.
        text(c, "KUDARI", 72f, 110f, 34f, p.accent, bold, letterSpacing = 0.25f)
        text(c, ellipsize(title, 30), 72f, 180f, 56f, p.ink, bold)
        text(c, dateText, 72f, 232f, 30f, p.muted, Typeface.DEFAULT)

        val distance = UnitFormatter.formatDistance(trip.distanceMeters, useMetric)
        val duration = UnitFormatter.formatDuration(trip.durationSeconds)
        val maxSpeed = "${UnitFormatter.formatSpeedInt(trip.maxSpeedMph, useMetric)} $unit"
        val avgSpeed = "${UnitFormatter.formatSpeedInt(trip.avgSpeedMph, useMetric)} $unit"
        val maxG = String.format(Locale.US, "%.2f g", UnitFormatter.ms2ToG(trip.maxAccelerationMs2))

        when (style) {
            ShareCardStyle.STATS -> {
                drawRoute(c, trip, RectF(72f, 280f, WIDTH - 72f, 760f), p, dark, boxed = true)
                val stats = listOf(
                    "DISTANCE" to distance, "TIME" to duration, "TOP SPEED" to maxSpeed,
                    "AVG SPEED" to avgSpeed, "PEAK G" to maxG,
                    "ALERTS" to trip.speedLimitViolations.toString()
                )
                grid(c, stats, RectF(72f, 800f, WIDTH - 72f, 1220f), 3, p, bold)
            }
            ShareCardStyle.ROUTE -> {
                drawRoute(c, trip, RectF(40f, 270f, WIDTH - 40f, 1100f), p, dark, boxed = false)
                grid(c, listOf("DISTANCE" to distance, "TIME" to duration, "TOP SPEED" to maxSpeed), RectF(72f, 1110f, WIDTH - 72f, 1250f), 3, p, bold)
            }
            ShareCardStyle.RALLY -> {
                // Timing board: stage time huge, then splits-like rows.
                val board = RectF(72f, 290f, WIDTH - 72f, 640f)
                paint.color = if (dark) 0xFF000000.toInt() else 0xFF111827.toInt()
                c.drawRoundRect(board, 18f, 18f, paint)
                paint.color = p.accent
                c.drawRect(board.left, board.top, board.left + 220f, board.top + 14f, paint)
                c.drawRect(board.left + 240f, board.top, board.left + 300f, board.top + 14f, paint)
                text(c, "STAGE TIME", board.left + 40f, board.top + 90f, 32f, 0xFFB8C0CC.toInt(), bold, letterSpacing = 0.2f)
                text(c, timing(trip.durationSeconds), board.left + 40f, board.top + 260f, 170f, 0xFFFFC21A.toInt(), mono)
                drawRoute(c, trip, RectF(72f, 680f, WIDTH - 72f, 960f), p, dark, boxed = true)
                rows(c, listOf("Distance" to distance, "Top speed" to maxSpeed, "Average" to avgSpeed, "Peak g" to maxG), 72f, 1010f, p, bold, mono)
            }
            ShareCardStyle.MINIMAL -> {
                text(c, distance, 72f, 520f, 150f, p.ink, bold)
                text(c, "in $duration", 72f, 600f, 48f, p.muted, Typeface.DEFAULT)
                drawRoute(c, trip, RectF(72f, 680f, WIDTH - 72f, 1180f), p, dark, boxed = false)
                text(c, "Top $maxSpeed  ·  Avg $avgSpeed", 72f, 1250f, 36f, p.muted, Typeface.DEFAULT)
            }
        }

        // Footer
        paint.color = p.line
        c.drawRect(72f, HEIGHT - 70f, WIDTH - 72f, HEIGHT - 68f, paint)
        text(c, "Recorded with Kudari", 72f, HEIGHT - 28f, 26f, p.muted, Typeface.DEFAULT)
        return bmp
    }

    private fun timing(seconds: Long): String {
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%d:%02d", m, s)
    }

    private fun ellipsize(s: String, max: Int) = if (s.length <= max) s else s.take(max - 1) + "…"

    private fun text(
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

    private fun grid(c: Canvas, stats: List<Pair<String, String>>, area: RectF, cols: Int, p: Palette, bold: Typeface) {
        val rows = (stats.size + cols - 1) / cols
        val cellW = area.width() / cols
        val cellH = area.height() / rows
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        stats.forEachIndexed { i, (label, value) ->
            val col = i % cols
            val row = i / cols
            val r = RectF(area.left + col * cellW + 8f, area.top + row * cellH + 8f, area.left + (col + 1) * cellW - 8f, area.top + (row + 1) * cellH - 8f)
            paint.color = p.card
            paint.style = Paint.Style.FILL
            c.drawRoundRect(r, 24f, 24f, paint)
            paint.color = p.line
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2f
            c.drawRoundRect(r, 24f, 24f, paint)
            text(c, label, r.left + 28f, r.top + 56f, 26f, p.muted, bold, letterSpacing = 0.12f)
            val size = if (value.length > 8) 46f else 58f
            text(c, value, r.left + 28f, r.bottom - 40f, size, p.ink, bold)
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
        val cosLat = kotlin.math.cos(Math.toRadians((minLat + maxLat) / 2.0))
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

    /** Saves [bitmap] to Pictures/Kudari. Returns true when saved. Android 9 and older share instead. */
    fun saveToGallery(context: Context, bitmap: Bitmap, name: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            shareImage(context, bitmap, name)
            return false
        }
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "$name.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Kudari")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
        return try {
            resolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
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

/** Pick a card style and light or dark, preview it, then save it to Photos or share it. */
@Composable
fun TripShareDialog(
    trip: DriveTrip,
    useMetric: Boolean,
    initialDark: Boolean,
    onDismiss: () -> Unit,
    onMessage: (String) -> Unit
) {
    val context = LocalContext.current
    var styleName by rememberSaveable { mutableStateOf(ShareCardStyle.STATS.name) }
    var dark by rememberSaveable { mutableStateOf(initialDark) }
    val style = ShareCardStyle.valueOf(styleName)
    val bitmap = remember(trip.id, style, dark, useMetric) { TripCardRenderer.render(trip, style, dark, useMetric) }
    val fileName = remember(trip.id) { "kudari_" + ShareFiles.safeName(trip.title) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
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
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Trip card", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = "Preview of the trip card",
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .aspectRatio(TripCardRenderer.WIDTH / TripCardRenderer.HEIGHT.toFloat())
                        .align(Alignment.CenterHorizontally)
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                ) {
                    ShareCardStyle.entries.forEach { s ->
                        FilterChip(selected = s == style, onClick = { styleName = s.name }, label = { Text(s.label) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !dark,
                        onClick = { dark = false },
                        label = { Text("Light") },
                        leadingIcon = { Icon(Icons.Rounded.LightMode, null, modifier = Modifier.size(16.dp)) }
                    )
                    FilterChip(
                        selected = dark,
                        onClick = { dark = true },
                        label = { Text("Dark") },
                        leadingIcon = { Icon(Icons.Rounded.DarkMode, null, modifier = Modifier.size(16.dp)) }
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = {
                            val saved = runCatching { ShareFiles.saveToGallery(context, bitmap, fileName) }.getOrDefault(false)
                            if (saved) onMessage("Trip card saved to Pictures/Kudari")
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Download, null, modifier = Modifier.size(18.dp))
                        Text("  Save")
                    }
                    Button(
                        onClick = { runCatching { ShareFiles.shareImage(context, bitmap, fileName) } },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Share, null, modifier = Modifier.size(18.dp))
                        Text("  Share")
                    }
                }
                androidx.compose.material3.TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) {
                    Text("Close")
                }
            }
        }
    }
}

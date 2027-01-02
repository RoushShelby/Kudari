package com.kudari.app.data.garage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import com.kudari.app.data.KudariDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The car the map draws at the driver's position: the Garage car being driven as a toy car or a
 * badge, or null for the rally arrow. Loaded once and again when the Garage changes, so drawing
 * the map never touches the disk.
 */
object GarageMarker {
    private const val TAG = "GarageMarker"
    private const val BADGE_PX = 192

    private val current = mutableStateOf<MapCar?>(null)
    private val loaded = AtomicBoolean(false)

    /** One at a time, or a slow load could put back the car picked before the last one. */
    private val reloading = Mutex()

    val state: State<MapCar?> get() = current

    suspend fun ensureLoaded(context: Context) {
        if (loaded.compareAndSet(false, true)) reload(context)
    }

    suspend fun reload(context: Context, dao: GarageCarDao? = null) {
        loaded.set(true)
        val app = context.applicationContext
        // Compose state can be set from any thread, so this never waits for the main one.
        reloading.withLock {
            current.value = withContext(Dispatchers.IO) {
                try {
                    load(app, dao ?: KudariDatabase.getInstance(app).garageCarDao())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Could not load the map car: ${e.message}")
                    null
                } catch (e: OutOfMemoryError) {
                    Log.w(TAG, "Not enough memory for the map car")
                    null
                }
            }
        }
    }

    private suspend fun load(context: Context, dao: GarageCarDao): MapCar? {
        val garage = GarageRepository(context, dao)
        val mode = garage.store.markerMode
        if (mode == MapMarkerMode.ARROW) return null
        // The same car the Garage shows at the top, also when none is set as being driven.
        val cars = dao.getCars().filter { GarageBackup.isCarId(it.id) }
        val car = cars.firstOrNull { it.id == garage.store.activeCarId } ?: cars.lastOrNull() ?: return null
        return if (mode == MapMarkerMode.BADGE) badge(garage, car) else toy(context, garage, car)
    }

    private fun toy(context: Context, garage: GarageRepository, car: GarageCarEntity): MapCar? {
        val look = garage.store.toyLook(car)
        val paint = look.paint?.argb ?: GaragePreset.fromKey(car.presetKey)?.paint?.swatch?.toInt()
            ?: read(garage.markerFile(car.id)).let { CarPaint.of(it?.pixels() ?: IntArray(0)) }
        // Screens with fewer pixels don't need the full sheet, which takes 6 MB.
        val options = BitmapFactory.Options().apply {
            inScaled = false
            inMutable = true
            inSampleSize = if (context.resources.displayMetrics.density < 2f) 2 else 1
        }
        fun sheet(part: String) =
            context.assets.open("garage/toy/${look.shape.key}-$part.webp").use { BitmapFactory.decodeStream(it, null, options) }
        val sheet = sheet("base") ?: return null
        val cell = sheet.height / ToySheet.ROWS
        val base = IntArray(sheet.width * cell)
        val extra = IntArray(base.size)
        // One row of pictures at a time, to need little memory.
        fun eachRow(change: (row: Int) -> Unit) {
            for (row in 0 until ToySheet.ROWS) {
                sheet.getPixels(base, 0, sheet.width, 0, row * cell, sheet.width, cell)
                change(row)
                sheet.setPixels(base, 0, sheet.width, 0, row * cell, sheet.width, cell)
            }
        }
        fun add(part: String, change: () -> Unit): Boolean {
            val picture = sheet(part) ?: return false
            eachRow { row ->
                picture.getPixels(extra, 0, sheet.width, 0, row * cell, sheet.width, cell)
                change()
            }
            picture.recycle()
            return true
        }
        // The body's paint goes on before the parts, which cover some of it and have their own.
        if (!add("paint") { CarPaint.apply(base, extra, paint) }) return null
        if (!add("wheels") { CarPaint.apply(base, extra, look.wheels.argb) }) return null
        for (part in listOfNotNull("scoop".takeIf { look.scoop }, "wing".takeIf { look.wing })) {
            if (!add("$part-base") { CarPaint.lay(base, extra) }) return null
            if (!add("$part-paint") { CarPaint.apply(base, extra, paint) }) return null
        }
        if (CarPaint.needsEdge(paint)) eachRow { CarPaint.addEdge(base, sheet.width, reach = max(1, cell / 96)) }
        return MapCar.Toy(sheet.asImageBitmap())
    }

    /** The real photo while the car's card shows it, or else the chibi car in its scene. */
    private fun badge(garage: GarageRepository, car: GarageCarEntity): MapCar? {
        val square = Bitmap.createBitmap(BADGE_PX, BADGE_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(square)
        val smooth = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val photo = if (car.photoFirst) garage.photoFile(car.id)?.let(::read) else null
        val whole = RectF(0f, 0f, BADGE_PX.toFloat(), BADGE_PX.toFloat())
        if (photo != null) {
            canvas.drawBitmap(photo, middleSquare(photo), whole, smooth)
        } else {
            val art = read(garage.markerFile(car.id)) ?: return null
            garage.scene(GarageBackground.fromKey(car.backgroundKey))?.let { canvas.drawBitmap(it, middleSquare(it), whole, smooth) }
            // The art is a square as wide as the car. This keeps the bumpers inside the circle.
            val inset = BADGE_PX * 0.06f
            canvas.drawBitmap(art, null, RectF(inset, inset * 1.6f, BADGE_PX - inset, BADGE_PX + inset * 0.6f - inset), smooth)
        }
        val face = Bitmap.createBitmap(BADGE_PX, BADGE_PX, Bitmap.Config.ARGB_8888)
        smooth.shader = BitmapShader(square, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        Canvas(face).drawOval(whole, smooth)
        return MapCar.Badge(face.asImageBitmap(), isPhoto = photo != null)
    }

    private fun middleSquare(bitmap: Bitmap): Rect {
        val side = min(bitmap.width, bitmap.height)
        val left = ((bitmap.width - side) / 2f).roundToInt()
        val top = ((bitmap.height - side) / 2f).roundToInt()
        return Rect(left, top, left + side, top + side)
    }

    private fun read(file: File): Bitmap? = if (file.isFile) BitmapFactory.decodeFile(file.path) else null

    private fun Bitmap.pixels() = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }
}

/** The car to draw on the map, loading it the first time a map asks. */
@Composable
fun rememberGarageMarker(): State<MapCar?> {
    val context = LocalContext.current
    LaunchedEffect(Unit) { GarageMarker.ensureLoaded(context) }
    return GarageMarker.state
}

package com.kudari.app.data.garage

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

/**
 * "Make my own": hands a photo of the driver's car to their own Gemini app with the Chibi Car
 * Studio prompt. Kudari sends nothing itself; the driver shares the photo, and shares the
 * finished picture back to the Garage.
 */
object GeminiHandoff {
    private const val TAG = "GeminiHandoff"
    const val GEMINI_PACKAGE = "com.google.android.apps.bard"
    private const val PHOTO_FILE = "garage-photo.jpg"
    private const val MAX_PHOTO_PX = 2048

    /**
     * The Kudari car style, shared from Gemini. Drivers add it to their own Gemini library once and
     * then pick it with "@". The prompt works without it, for anyone who skips it or can't use styles.
     */
    const val STYLE_LINK =
        "https://gemini.google.com/shared-style/8df910f8-db05-42df-988b-b11efc5ebfb8.gL5joBa4VVv4AeBweU2H8Q"

    /** Opens the shared style in Gemini or the browser. Returns false when nothing can open it. */
    fun openStyle(context: Context): Boolean = try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(STYLE_LINK)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: ActivityNotFoundException) {
        false
    }

    /** The prompt, with [car] (such as "2015 Subaru WRX, black") filled in when it was given. */
    fun prompt(car: String): String {
        val described = car.replace(Regex("[\\p{Cntrl}\\s]+"), " ").trim().take(80)
        val subject = if (described.isEmpty()) "" else "Car: $described.\n"
        return "Turn the car in the attached photo into a chibi, toy-like version of itself.\n" +
            subject +
            """
            Keep its real details: wheels, spoiler or wing, lights and other mods.
            Keep the paint color and wheel color exactly as in the photo.
            Style: compress the wheelbase and exaggerate cabin height and wheel size for a playful, toy-like chibi silhouette. Crisp, photorealistic automotive lighting, glossy reflections and accurate vehicle details.
            Lighting: a distinct spotlight from above, casting a clean, soft-edged pool of light and natural contact shadows on the floor.
            View: clean front three-quarter angle, whole car in frame with margin.
            Background: a simple, uncluttered studio in one bright, solid color that contrasts with the car (e.g. yellow for a black or dark car, blue for a yellow car). Never a black, gray or white background.
            No license plate, no text, no people, no props, no outdoor scene. Square image.
            """.trimIndent()
    }

    /**
     * Copies the prompt and opens Gemini with the photo, or Android's share sheet when Gemini
     * isn't installed. Returns false when the photo couldn't be read or nothing can take it.
     */
    suspend fun open(context: Context, photo: Uri, car: String): Boolean {
        val shared = withContext(Dispatchers.IO) { copyPhoto(context, photo) } ?: return false
        val prompt = prompt(car)
        context.getSystemService(ClipboardManager::class.java)
            ?.setPrimaryClip(ClipData.newPlainText("Chibi Car Studio prompt", prompt))
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, shared)
            putExtra(Intent.EXTRA_TEXT, prompt)
            clipData = ClipData.newRawUri(null, shared)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            try {
                context.startActivity(Intent(send).setPackage(GEMINI_PACKAGE))
            } catch (e: ActivityNotFoundException) {
                context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "Could not open Gemini: ${e.message}")
            false
        }
    }

    /** A smaller, upright copy of the photo. Saving it again leaves out where it was taken. */
    private fun copyPhoto(context: Context, photo: Uri): Uri? = try {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(photo)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val longest = max(bounds.outWidth, bounds.outHeight)
        var sample = 1
        while (longest / (sample * 2) >= MAX_PHOTO_PX) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = resolver.openInputStream(photo)?.use { BitmapFactory.decodeStream(it, null, options) }
        if (decoded == null) {
            null
        } else {
            val upright = upright(decoded, turnOf(resolver, photo))
            val dir = File(context.cacheDir, "shared").apply { mkdirs() }
            val file = File(dir, PHOTO_FILE)
            file.outputStream().use { upright.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            FileProvider.getUriForFile(context, context.packageName + ".updates", file)
        }
    } catch (e: Exception) {
        Log.w(TAG, "Could not read the photo: ${e.message}")
        null
    } catch (e: OutOfMemoryError) {
        Log.w(TAG, "Photo too large")
        null
    }

    /** How far the camera says the photo has to be turned, in degrees. */
    private fun turnOf(resolver: ContentResolver, photo: Uri): Float {
        val orientation = runCatching {
            resolver.openInputStream(photo)?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            }
        }.getOrNull()
        return when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
    }

    private fun upright(photo: Bitmap, degrees: Float): Bitmap {
        val scale = (MAX_PHOTO_PX.toFloat() / max(photo.width, photo.height)).coerceAtMost(1f)
        if (degrees == 0f && scale == 1f) return photo
        val matrix = Matrix().apply {
            postScale(scale, scale)
            postRotate(degrees)
        }
        return Bitmap.createBitmap(photo, 0, 0, photo.width, photo.height, matrix, true)
    }
}

/**
 * A picture shared to "Add to Kudari Garage" from another app, waiting for the Garage tab to
 * take it.
 */
object IncomingCarPicture {
    private val _pending = MutableStateFlow<Uri?>(null)
    val pending: StateFlow<Uri?> = _pending

    fun offer(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND || intent.type?.startsWith("image/") != true) return
        // Reopening from recents delivers the old share again, and its picture can't be read anymore.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        @Suppress("DEPRECATION")
        val picture = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM) ?: return
        // Only real shared content, never a path into Kudari's own files.
        if (picture.scheme == ContentResolver.SCHEME_CONTENT) _pending.value = picture
    }

    /** Takes the waiting picture, so it is used once. */
    fun take(): Uri? = _pending.value.also { _pending.value = null }
}

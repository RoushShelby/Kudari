package com.kudari.app.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import android.provider.Settings
import android.util.Log
import android.util.Size
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BinaryBitmap
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.kudari.app.ui.components.rememberReduceMotion
import com.kudari.app.ui.theme.kudariShape
import java.nio.ByteBuffer
import java.util.concurrent.Executors

/**
 * The back camera, reading QR codes. Asks for the camera first if needed. Pictures are only looked
 * at on the phone, one at a time, and never saved.
 */
@Composable
internal fun CardCamera(onCode: (String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    fun allowed() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var granted by remember { mutableStateOf(allowed()) }
    var refused by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
        refused = !it
    }
    LaunchedEffect(Unit) { if (!granted) ask.launch(Manifest.permission.CAMERA) }
    // Back from Android's settings, where the camera may have been allowed.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { granted = allowed() }

    if (granted) {
        CameraPreview(onCode, modifier)
    } else {
        Column(
            modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)
        ) {
            Text(
                if (refused) "Kudari can't use the camera. Allow it in Android's settings for Kudari, under Permissions."
                else "Kudari needs the camera to scan a card. It's only used here.",
                color = GarageText,
                textAlign = TextAlign.Center
            )
            Button(
                onClick = {
                    if (refused) {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                        )
                    } else {
                        ask.launch(Manifest.permission.CAMERA)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = GarageAccent, contentColor = GarageOnAccent),
                shape = kudariShape(12.dp),
                modifier = Modifier.testTag("swap_allow_camera")
            ) { Text(if (refused) "Open settings" else "Allow camera") }
        }
    }
}

@Composable
private fun CameraPreview(onCode: (String) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val latestOnCode by rememberUpdatedState(onCode)
    val controller = remember {
        LifecycleCameraController(context).apply {
            cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
            setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
            imageAnalysisBackpressureStrategy = ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST
            // Enough detail for the picture codes without slowing down old phones.
            imageAnalysisResolutionSelector = ResolutionSelector.Builder()
                .setResolutionStrategy(
                    ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
                )
                .build()
        }
    }
    DisposableEffect(controller, owner) {
        val worker = Executors.newSingleThreadExecutor()
        val main = ContextCompat.getMainExecutor(context)
        val reader = CardCodeReader()
        controller.setImageAnalysisAnalyzer(worker) { image ->
            val text = image.use(reader::read)
            if (text != null) main.execute { latestOnCode(text) }
        }
        try {
            controller.bindToLifecycle(owner)
        } catch (e: Exception) {
            Log.w("CardCamera", "Camera could not start: ${e.message}")
        }
        onDispose {
            controller.clearImageAnalysisAnalyzer()
            controller.unbind()
            worker.shutdown()
        }
    }
    AndroidView(
        factory = {
            PreviewView(it).apply {
                // A texture is clipped and drawn in order with the rest of the dialog.
                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                this.controller = controller
            }
        },
        modifier = modifier.testTag("swap_camera")
    )
}

/** Finds a QR code in a camera image. Used from one thread at a time. */
internal class CardCodeReader {
    private val reader = QRCodeReader()
    private var bytes = ByteArray(0)

    /** The first plane is the brightness, which is all a QR code needs. */
    fun read(image: ImageProxy): String? =
        image.planes[0].let { read(it.buffer, it.rowStride, image.width, image.height) }

    /** Rows are [stride] bytes apart, and the last one may stop after [width]. */
    fun read(brightness: ByteBuffer, stride: Int, width: Int, height: Int): String? {
        val needed = stride * height
        if (bytes.size != needed) bytes = ByteArray(needed)
        brightness.rewind()
        brightness.get(bytes, 0, minOf(brightness.remaining(), needed))
        val source = PlanarYUVLuminanceSource(bytes, stride, height, 0, 0, width, height, false)
        return try {
            reader.decode(BinaryBitmap(HybridBinarizer(source))).text
        } catch (_: ReaderException) {
            null // No code in this image.
        } finally {
            reader.reset()
        }
    }
}

/** Full brightness, and no screen timeout, while a code is shown. */
@Composable
internal fun BrightScreen() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.parent as? DialogWindowProvider)?.window
        val before = window?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window?.attributes = window?.attributes?.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL }
        view.keepScreenOn = true
        onDispose {
            view.keepScreenOn = false
            window?.attributes = window?.attributes?.apply { screenBrightness = before }
        }
    }
}

/**
 * How the phone is held, from -1 to 1 left to right and up and down, for the light on shiny cards.
 * Stays level when the driver turned animations off.
 */
@Composable
internal fun rememberCardTilt(): State<Offset> {
    val context = LocalContext.current
    val still = rememberReduceMotion()
    val tilt = remember { mutableStateOf(Offset.Zero) }
    DisposableEffect(context, still) {
        val sensors = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = sensors?.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (still || sensors == null || sensor == null) return@DisposableEffect onDispose {}
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                // Phones are usually held leaning back about 45 degrees, so that counts as level.
                val now = Offset(
                    (-event.values[0] / 5f).coerceIn(-1f, 1f),
                    ((event.values[1] - 6.9f) / 5f).coerceIn(-1f, 1f)
                )
                tilt.value += (now - tilt.value) * 0.15f
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        sensors.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        onDispose { sensors.unregisterListener(listener) }
    }
    return tilt
}

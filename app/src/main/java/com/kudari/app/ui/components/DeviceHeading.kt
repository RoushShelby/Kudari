package com.kudari.app.ui.components

import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.abs

/**
 * The phone's compass heading, in degrees clockwise from true north, for the screen's current
 * orientation, or null when the phone has no rotation sensor (or it hasn't reported yet).
 * The sensor only runs while the screen is resumed. [latLng] is used once for the magnetic
 * declination, so the heading lines up with the map's true north.
 */
@Composable
internal fun rememberDeviceHeading(latLng: () -> Pair<Double, Double>?): State<Float?> {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val heading = remember { mutableStateOf<Float?>(null) }
    DisposableEffect(context, lifecycleOwner) {
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        val rot = FloatArray(9)
        val remapped = FloatArray(9)
        val orientation = FloatArray(3)
        var declination = Float.NaN
        var smoothed = Float.NaN
        var lastPublishMs = 0L

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                SensorManager.getRotationMatrixFromVector(rot, event.values)
                @Suppress("DEPRECATION")
                val (axisX, axisY) = when (windowManager?.defaultDisplay?.rotation) {
                    Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
                    Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
                    Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
                    else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
                }
                SensorManager.remapCoordinateSystem(rot, axisX, axisY, remapped)
                SensorManager.getOrientation(remapped, orientation)
                if (declination.isNaN()) {
                    latLng()?.let { (lat, lng) ->
                        declination = GeomagneticField(
                            lat.toFloat(), lng.toFloat(), 0f, System.currentTimeMillis()
                        ).declination
                    }
                }
                val magnetic = Math.toDegrees(orientation[0].toDouble()).toFloat()
                val trueDeg = magnetic + (if (declination.isNaN()) 0f else declination)
                smoothed = if (smoothed.isNaN()) {
                    normalizeDeg(trueDeg)
                } else {
                    normalizeDeg(smoothed + 0.25f * shortestDelta(smoothed, trueDeg))
                }
                // Publish at most ~15 times a second and only for a visible change, so a phone
                // lying still doesn't keep the map overlay redrawing.
                val now = event.timestamp / 1_000_000L
                val last = heading.value
                if (now - lastPublishMs >= 66L && (last == null || abs(shortestDelta(last, smoothed)) >= 1.5f)) {
                    lastPublishMs = now
                    heading.value = smoothed
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        var registered = false
        fun start() {
            if (!registered && sensorManager != null && sensor != null) {
                registered = sensorManager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
            }
        }
        fun stop() {
            if (registered) {
                sensorManager?.unregisterListener(listener)
                registered = false
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> start()
                Lifecycle.Event.ON_PAUSE -> stop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) start()
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            stop()
        }
    }
    return heading
}

private fun normalizeDeg(deg: Float): Float = ((deg % 360f) + 360f) % 360f

private fun shortestDelta(from: Float, to: Float): Float {
    var d = (to - from) % 360f
    if (d > 180f) d -= 360f else if (d < -180f) d += 360f
    return d
}

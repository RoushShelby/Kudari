package com.kudari.app.data

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.kudari.app.model.GeoPointData
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class RawGpsFix(
    val point: GeoPointData,
    val accuracyMeters: Float,
    val hasHardwareSpeed: Boolean
)

data class GForceSample(
    val lateralG: Double,
    val longitudinalG: Double,
    val totalG: Double,
    val magnitudeMs2: Double
)

/**
 * Fixes straight from the phone's GPS, for when Google Play services can't deliver them. Before
 * Android 11 the system calls all four methods and none has a default, so a lambda, which only has
 * the first, crashes the app as soon as the GPS reports its status.
 */
internal class PhoneGpsListener(private val onFix: (Location) -> Unit) : LocationListener {
    override fun onLocationChanged(location: Location) = onFix(location)
    override fun onProviderEnabled(provider: String) = Unit
    override fun onProviderDisabled(provider: String) = Unit

    @Deprecated("Not called since Android 10")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
}

/** TEMPORARY, for the Moto E4 test: why there is no location yet, shown on the map until there is one. */
internal object LocationTrace {
    val lines = MutableStateFlow(emptyList<String>())
    fun add(line: String) = lines.update { (it + line).takeLast(12) }
}

/**
 * The phone's own location: GPS, and Wi-Fi or cell towers until GPS has a fix, which indoors can be
 * never. A source that is switched off starts by itself when the driver turns location on.
 */
internal class PhoneLocationSource(
    private val manager: LocationManager?,
    private val onFix: (Location) -> Unit
) {
    private val listeners = mutableListOf<LocationListener>()
    private var lastGpsMs: Long? = null

    @SuppressLint("MissingPermission")
    fun start() {
        if (manager == null || listeners.isNotEmpty()) return
        val available = manager.allProviders
        LocationTrace.add("Phone has: ${available.joinToString()}")
        for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            if (provider !in available) continue
            val listener = PhoneGpsListener { onLocation(provider, it) }
            try {
                manager.requestLocationUpdates(provider, 1000L, 0f, listener, Looper.getMainLooper())
                listeners += listener
                LocationTrace.add("Asked phone $provider, on: ${manager.isProviderEnabled(provider)}")
            } catch (e: Exception) {
                // GPS needs the precise location permission, the network one doesn't.
                Log.w("GpsTelemetry", "LocationManager $provider unavailable: ${e.message}")
                LocationTrace.add("Phone $provider refused: ${e.message}")
            }
        }
    }

    fun stop() {
        listeners.forEach { listener ->
            try {
                manager?.removeUpdates(listener)
            } catch (_: Exception) {
            }
        }
        listeners.clear()
    }

    private fun onLocation(provider: String, location: Location) {
        val now = SystemClock.elapsedRealtime()
        if (provider == LocationManager.GPS_PROVIDER) {
            lastGpsMs = now
        } else if (lastGpsMs?.let { now - it < GPS_FRESH_MS } == true) {
            return // Much rougher than the GPS fix it would replace.
        }
        onFix(location)
    }

    private companion object {
        const val GPS_FRESH_MS = 10_000L
    }
}

open class GpsTelemetryManager(context: Context) {
    private val appContext = context.applicationContext
    private val fusedClient = LocationServices.getFusedLocationProviderClient(appContext)
    private val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager

    @SuppressLint("MissingPermission")
    open fun observeLocationFixes(): Flow<RawGpsFix> = callbackFlow {
        // 1 Hz GNSS fixes delivered immediately (no batching, no waiting for a "better" fix) so they
        // arrive evenly spaced. The UI interpolates between fixes per frame (LiveMotionSmoother).
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L)
            .setMinUpdateIntervalMillis(500L)
            .setMinUpdateDistanceMeters(0f)
            .setMaxUpdateDelayMillis(0L)
            .setWaitForAccurateLocation(false)
            .build()

        val locationManager = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

        fun emitLocation(location: Location) {
            val speedMph = if (location.hasSpeed()) {
                (location.speed * 2.23693629).coerceAtLeast(0.0)
            } else {
                0.0
            }
            val point = GeoPointData(
                lat = location.latitude,
                lng = location.longitude,
                speedMph = speedMph,
                bearing = if (location.hasBearing()) location.bearing else 0f,
                timestampMs = if (location.time > 0L) location.time else System.currentTimeMillis()
            )
            trySend(
                RawGpsFix(
                    point = point,
                    accuracyMeters = location.accuracy,
                    hasHardwareSpeed = location.hasSpeed()
                )
            )
        }

        val phoneFixes = PhoneLocationSource(locationManager, ::emitLocation)
        // Google's service can also accept the request and then never answer (old phones, outdated Play
        // services), so its silence starts the phone's own location too.
        val silence = launch(Dispatchers.Main.immediate) {
            delay(GOOGLE_SILENCE_MS)
            Log.w("GpsTelemetry", "No fix from FusedLocation yet, using LocationManager too")
            LocationTrace.add("Google: no answer in 6 s")
            phoneFixes.start()
        }

        val fusedCallback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                if (result.locations.isNotEmpty()) {
                    silence.cancel()
                    phoneFixes.stop()
                }
                // Deliver every fix in the result (not just the last) so no samples are dropped.
                result.locations.forEach { emitLocation(it) }
            }
        }

        try {
            fusedClient.lastLocation.addOnSuccessListener { loc ->
                if (loc != null) emitLocation(loc)
            }
            fusedClient.requestLocationUpdates(request, fusedCallback, Looper.getMainLooper())
                .addOnFailureListener { e ->
                    Log.w("GpsTelemetry", "FusedLocation fallback to LocationManager: ${e.message}")
                    LocationTrace.add("Google refused: ${e.message}")
                    // The driver may have left the map before the answer came.
                    if (isActive) {
                        silence.cancel()
                        phoneFixes.start()
                    }
                }
        } catch (e: SecurityException) {
            Log.w("GpsTelemetry", "Location permission missing: ${e.message}")
            LocationTrace.add("No permission: ${e.message}")
        } catch (e: Exception) {
            Log.w("GpsTelemetry", "Location request error: ${e.message}")
            LocationTrace.add("Request error: ${e.message}")
        }

        awaitClose {
            silence.cancel()
            try {
                fusedClient.removeLocationUpdates(fusedCallback)
            } catch (_: Exception) {
            }
            phoneFixes.stop()
        }
    }

    /**
     * Streams smoothed 2D + total G-forces from device linear accelerometer (gravity-compensated).
     * Emits nothing if hardware linear acceleration sensor is absent; ViewModel fuses/falls back to GPS kinematics.
     */
    fun observeGForce(): Flow<GForceSample> = callbackFlow {
        val linearSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
        if (sensorManager == null || linearSensor == null) {
            awaitClose {}
            return@callbackFlow
        }

        var smoothX = 0.0
        var smoothLon = 0.0
        var smoothMag = 0.0
        var lastEmitMs = 0L

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val ax = event.values[0].toDouble() // Phone lateral (+right / -left)
                val ay = event.values[1].toDouble() // Phone vertical/forward when flat
                val az = event.values[2].toDouble() // Phone forward/back when upright in dash mount
                val lonAxis = if (kotlin.math.abs(az) >= kotlin.math.abs(ay)) -az else ay
                val mag = sqrt(ax * ax + ay * ay + az * az)

                // Low-pass filter to reduce road chatter while staying responsive
                smoothX = smoothX * 0.72 + ax * 0.28
                smoothLon = smoothLon * 0.72 + lonAxis * 0.28
                smoothMag = smoothMag * 0.75 + mag * 0.25

                val now = System.currentTimeMillis()
                if (now - lastEmitMs >= 200L) {
                    lastEmitMs = now
                    val cleanMag = if (smoothMag < 0.14) 0.0 else smoothMag
                    val latG = (if (kotlin.math.abs(smoothX) < 0.12) 0.0 else smoothX / 9.80665).coerceIn(-2.5, 2.5)
                    val lonG = (if (kotlin.math.abs(smoothLon) < 0.12) 0.0 else smoothLon / 9.80665).coerceIn(-2.5, 2.5)
                    val totalG = (cleanMag / 9.80665).coerceIn(0.0, 3.0)
                    trySend(
                        GForceSample(
                            lateralG = latG,
                            longitudinalG = lonG,
                            totalG = totalG,
                            magnitudeMs2 = cleanMag
                        )
                    )
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        sensorManager.registerListener(listener, linearSensor, SensorManager.SENSOR_DELAY_UI)

        awaitClose {
            sensorManager.unregisterListener(listener)
        }
    }

    /**
     * Streams smoothed linear acceleration magnitude in m/s^2 from device accelerometer.
     */
    fun observeLinearAcceleration(): Flow<Double> = callbackFlow {
        val linearSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
        if (sensorManager == null || linearSensor == null) {
            awaitClose {}
            return@callbackFlow
        }

        var smoothed = 0.0
        var lastEmitMs = 0L

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val ax = event.values[0].toDouble()
                val ay = event.values[1].toDouble()
                val az = event.values[2].toDouble()
                val mag = sqrt(ax * ax + ay * ay + az * az)
                smoothed = smoothed * 0.8 + mag * 0.2
                val now = System.currentTimeMillis()
                if (now - lastEmitMs >= 250L) {
                    lastEmitMs = now
                    trySend(if (smoothed < 0.12) 0.0 else smoothed)
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        sensorManager.registerListener(listener, linearSensor, SensorManager.SENSOR_DELAY_UI)

        awaitClose {
            sensorManager.unregisterListener(listener)
        }
    }

    companion object {
        /** How long to wait for Google's location service before also asking the phone itself. */
        private const val GOOGLE_SILENCE_MS = 6_000L

        fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val r = 6371000.0
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)
            val a = sin(dLat / 2) * sin(dLat / 2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
                sin(dLon / 2) * sin(dLon / 2)
            val c = 2 * atan2(sqrt(a), sqrt(1 - a))
            return r * c
        }
    }
}

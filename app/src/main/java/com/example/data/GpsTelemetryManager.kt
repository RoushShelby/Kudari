package com.example.data

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import android.util.Log
import com.example.model.GeoPointData
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class RawGpsFix(
    val point: GeoPointData,
    val accuracyMeters: Float,
    val hasHardwareSpeed: Boolean
)

class GpsTelemetryManager(context: Context) {
    private val appContext = context.applicationContext
    private val fusedClient = LocationServices.getFusedLocationProviderClient(appContext)
    private val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager

    @SuppressLint("MissingPermission")
    fun observeLocationFixes(): Flow<RawGpsFix> = callbackFlow {
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L)
            .setMinUpdateIntervalMillis(500L)
            .setMinUpdateDistanceMeters(0f)
            .build()

        var fallbackListener: LocationListener? = null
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

        val fusedCallback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.lastLocation?.let { emitLocation(it) }
            }
        }

        try {
            fusedClient.lastLocation.addOnSuccessListener { loc ->
                if (loc != null) emitLocation(loc)
            }
            fusedClient.requestLocationUpdates(request, fusedCallback, Looper.getMainLooper())
                .addOnFailureListener { e ->
                    Log.w("GpsTelemetry", "FusedLocation fallback to LocationManager: ${e.message}")
                    if (locationManager != null && fallbackListener == null) {
                        val listener = LocationListener { loc -> emitLocation(loc) }
                        fallbackListener = listener
                        try {
                            if (locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                                locationManager.requestLocationUpdates(
                                    LocationManager.GPS_PROVIDER,
                                    1000L,
                                    0f,
                                    listener,
                                    Looper.getMainLooper()
                                )
                            } else if (locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                                locationManager.requestLocationUpdates(
                                    LocationManager.NETWORK_PROVIDER,
                                    1500L,
                                    0f,
                                    listener,
                                    Looper.getMainLooper()
                                )
                            }
                        } catch (sec: Exception) {
                            Log.w("GpsTelemetry", "LocationManager unavailable: ${sec.message}")
                        }
                    }
                }
        } catch (e: SecurityException) {
            Log.w("GpsTelemetry", "Location permission missing: ${e.message}")
        } catch (e: Exception) {
            Log.w("GpsTelemetry", "Location request error: ${e.message}")
        }

        awaitClose {
            try {
                fusedClient.removeLocationUpdates(fusedCallback)
            } catch (_: Exception) {
            }
            fallbackListener?.let { listener ->
                try {
                    locationManager?.removeUpdates(listener)
                } catch (_: Exception) {
                }
            }
        }
    }

    /**
     * Streams smoothed linear acceleration magnitude in m/s^2 from device accelerometer.
     * Emits nothing if hardware linear acceleration sensor is absent; ViewModel falls back to GPS dv/dt.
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
                // Low-pass filter to reduce chassis vibration noise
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

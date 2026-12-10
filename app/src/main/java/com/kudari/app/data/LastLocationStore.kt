package com.kudari.app.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager

/**
 * The last place the car was seen, so the map opens there instead of a default city while the
 * first GPS fix comes in. Kept on the phone only and excluded from Google backup.
 */
object LastLocationStore {
    private const val PREFS = "kudari_last_location"
    private const val KEY_LAT = "lat"
    private const val KEY_LNG = "lng"

    /** Saved position, else the system's last known fix if location access is allowed, else null. */
    fun get(context: Context): Pair<Double, Double>? {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.contains(KEY_LAT) && prefs.contains(KEY_LNG)) {
            val lat = prefs.getFloat(KEY_LAT, 0f).toDouble()
            val lng = prefs.getFloat(KEY_LNG, 0f).toDouble()
            if (lat != 0.0 || lng != 0.0) return lat to lng
        }
        return systemLastKnown(context)
    }

    fun save(context: Context, lat: Double, lng: Double) {
        if (lat.isNaN() || lng.isNaN() || (lat == 0.0 && lng == 0.0)) return
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putFloat(KEY_LAT, lat.toFloat())
            .putFloat(KEY_LNG, lng.toFloat())
            .apply()
    }

    @SuppressLint("MissingPermission")
    private fun systemLastKnown(context: Context): Pair<Double, Double>? {
        val fine = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) return null
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        return try {
            lm.getProviders(true)
                .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
                .maxByOrNull { it.time }
                ?.let { it.latitude to it.longitude }
        } catch (_: Exception) {
            null
        }
    }
}

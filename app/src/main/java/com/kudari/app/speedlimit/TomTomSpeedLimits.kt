package com.kudari.app.speedlimit

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Posted speed limits from TomTom's map (Reverse Geocoding with `returnSpeedLimit`). This is the
 * backup for when the OpenStreetMap road data can't be fetched or has no signed limit for the
 * road the car is on. Lookups run in the background and are spaced out (by distance and time, and
 * capped per day) so a drive uses a few hundred of the free daily requests at most.
 * Needs TOMTOM_API_KEY at build time; without one it never runs.
 */
class TomTomSpeedLimits(
    private val apiKey: String,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()
) {
    data class Answer(
        val mph: Int?,
        val street: String?,
        val lat: Double,
        val lng: Double,
        val bearingDeg: Double?,
        val atMs: Long,
        /**
         * The limit OpenStreetMap had signed for the car's road when this was asked (null when it
         * had none). An answer only corrects OpenStreetMap inside that same signed stretch.
         */
        val osmMphAtAsk: Int? = null
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val busy = AtomicBoolean(false)
    @Volatile private var last: Answer? = null
    @Volatile private var lastAskMs = 0L
    private var day = ""
    private var usedToday = 0

    val isEnabled: Boolean get() = apiKey.isNotBlank()

    /**
     * The latest answer if it still applies to the car at [lat],[lng] heading [bearingDeg]: close
     * to where it was asked, recent, and not after a sharp turn onto another road.
     */
    fun current(lat: Double, lng: Double, bearingDeg: Double?, nowMs: Long): Answer? {
        val a = last ?: return null
        if (nowMs - a.atMs > VALID_MS) return null
        if (metersBetween(a.lat, a.lng, lat, lng) > VALID_METERS) return null
        if (a.bearingDeg != null && bearingDeg != null && RoadData.angleDiff(a.bearingDeg, bearingDeg) > 50.0) return null
        return a
    }

    /**
     * Starts a lookup for this spot unless one ran recently nearby. Returns at once.
     * [osmPostedMph] is the limit OpenStreetMap has signed for the car's road right now (null when
     * none); when it changes, the car has entered a new stretch and TomTom is asked again.
     */
    fun refresh(lat: Double, lng: Double, bearingDeg: Double?, nowMs: Long, osmPostedMph: Int? = null) {
        if (!isEnabled) return
        if (nowMs - lastAskMs < MIN_GAP_MS) return
        val prev = last
        if (prev != null && prev.osmMphAtAsk == osmPostedMph && nowMs - prev.atMs < VALID_MS / 2 &&
            metersBetween(prev.lat, prev.lng, lat, lng) < REASK_METERS &&
            (prev.bearingDeg == null || bearingDeg == null || RoadData.angleDiff(prev.bearingDeg, bearingDeg) < 35.0)
        ) return
        if (!takeFromDailyBudget(nowMs)) return
        if (!busy.compareAndSet(false, true)) return
        lastAskMs = nowMs
        scope.launch {
            try {
                ask(lat, lng, bearingDeg)?.let { last = it.copy(osmMphAtAsk = osmPostedMph) }
            } finally {
                busy.set(false)
            }
        }
    }

    /** Drops the last answer so the next [refresh] asks again straight away. */
    fun forget() {
        last = null
        lastAskMs = 0L
    }

    @Synchronized
    private fun takeFromDailyBudget(nowMs: Long): Boolean {
        val today = (nowMs / DAY_MS).toString()
        if (today != day) {
            day = today
            usedToday = 0
        }
        if (usedToday >= DAILY_CAP) return false
        usedToday++
        return true
    }

    private fun ask(lat: Double, lng: Double, bearingDeg: Double?): Answer? {
        val heading = bearingDeg?.let { String.format(Locale.US, "&heading=%.1f", it) }.orEmpty()
        val url = String.format(Locale.US, "https://api.tomtom.com/search/2/reverseGeocode/%.6f,%.6f.json", lat, lng) +
            "?key=${URLEncoder.encode(apiKey, "UTF-8")}&returnSpeedLimit=true&radius=$RADIUS_METERS$heading"
        return try {
            client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.d(TAG, "TomTom speed limit HTTP ${response.code}")
                    return null
                }
                val (mph, street) = parse(response.body?.string().orEmpty())
                Answer(mph, street, lat, lng, bearingDeg, System.currentTimeMillis())
            }
        } catch (e: Exception) {
            Log.d(TAG, "TomTom speed limit skipped: ${e.message}")
            null
        }
    }

    companion object {
        private const val TAG = "TomTomLimits"
        const val RADIUS_METERS = 40
        /** Don't ask more often than this. */
        const val MIN_GAP_MS = 6_000L
        /** Ask again once the car has gone this far. */
        const val REASK_METERS = 200.0
        /** An answer stops applying this far from where it was asked... */
        const val VALID_METERS = 300.0
        /** ...or after this long. */
        const val VALID_MS = 60_000L
        /** Most lookups in one day, leaving room in TomTom's free tier for live traffic. */
        const val DAILY_CAP = 1_200
        private const val DAY_MS = 24L * 60 * 60 * 1000

        /** Reads the limit (in mph) and street name from a reverse geocoding answer. */
        fun parse(json: String): Pair<Int?, String?> {
            if (json.isBlank()) return null to null
            val root = runCatching { JSONObject(json) }.getOrNull() ?: return null to null
            val first = root.optJSONArray("addresses")?.optJSONObject(0) ?: return null to null
            val address = first.optJSONObject("address") ?: return null to null
            val street = address.optString("streetName").takeIf { it.isNotBlank() }
                ?: address.optString("street").takeIf { it.isNotBlank() }
            return parseLimit(address.optString("speedLimit")) to street
        }

        /** "45.00MPH" -> 45, "80.00KPH" -> 50. Null for anything else or a zero limit. */
        fun parseLimit(raw: String?): Int? {
            val m = Regex("""^\s*(\d+(?:\.\d+)?)\s*(MPH|KPH|KMH|KM/H)\s*$""", RegexOption.IGNORE_CASE)
                .find(raw ?: return null) ?: return null
            val value = m.groupValues[1].toDoubleOrNull() ?: return null
            if (value <= 0.0) return null
            val mph = if (m.groupValues[2].equals("MPH", ignoreCase = true)) value else value / 1.609344
            return mph.roundToInt().takeIf { it in 5..90 }
        }

        fun metersBetween(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
            val dLat = (lat2 - lat1) * 111_320.0
            val dLng = (lng2 - lng1) * 111_320.0 * cos(Math.toRadians((lat1 + lat2) / 2))
            return hypot(dLat, dLng)
        }
    }
}

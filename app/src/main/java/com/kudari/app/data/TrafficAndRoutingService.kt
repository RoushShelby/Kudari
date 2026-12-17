package com.kudari.app.data

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Log
import com.kudari.app.BuildConfig
import com.kudari.app.model.CongestionLevel
import com.kudari.app.model.DestinationSuggestion
import com.kudari.app.model.GeoPointData
import com.kudari.app.model.MapPoiItem
import com.kudari.app.model.OsmRoadMarker
import com.kudari.app.model.PoiCategory
import com.kudari.app.model.RoadReport
import com.kudari.app.model.RoadReportType
import com.kudari.app.model.RouteOption
import com.kudari.app.navigation.RouteManeuver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

data class SpeedLimitResult(
    val speedLimitMph: Int,
    val roadName: String?,
    val fromRoadTag: Boolean,
    /** OSM way the driver was matched to, or null when no road matched. */
    val wayId: Long? = null,
    /** Point index of the last speed-limit sign passed on that way, or null if none. */
    val signIndex: Int? = null,
    val highwayClass: String? = null,
    /** True when travelling along the OSM way's direction, false against it, null when unknown. */
    val forward: Boolean? = null,
    /** The road's route number from OSM (for example "FM 1460" or "CR 111"), if any. */
    val roadRef: String? = null,
    /** True when the limit came from TomTom rather than OpenStreetMap. */
    val fromTomTom: Boolean = false,
    /** True when the limit was remembered from an earlier lookup of this road, not found live. */
    val fromMemory: Boolean = false,
    /**
     * True when the driver is in a parking lot, on a parking aisle, driveway or other service road,
     * or nowhere near a public road. There is no posted limit there: a lot or service road shows an
     * estimated 15 mph ([highwayClass] "parking" or "service"), and off road shows none.
     */
    val offRoad: Boolean = false
) {
    /** Changes the moment the driver enters a new road piece or passes a speed-limit sign. */
    val zoneKey: String? get() = wayId?.let { "$it:${signIndex ?: -1}" }
}

/**
 * 100% Keyless, Nearby-First Destination Search, Traffic Routing & Crowdsourced Road Data Backend:
 * - Strict-local multi-source destination search (Native Android Geocoder + Live OSM Overpass POI/brand
 *   lookup + Strictly-Bounded Photon + Strictly-Bounded Nominatim) sorted closest-first
 * - OSRM multi-alternative driving route computation + live crowdsourced incident corridor scoring
 * - Overpass road speed limit lookups & public crowdsourced road markers
 */
class TrafficAndRoutingService(
    private val appContext: Context? = null
) {
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()
    /** Road corridor answers can be large in town; give them longer than other lookups. */
    private val corridorClient: OkHttpClient = client.newBuilder()
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    // Spatial cell caches to keep OpenStreetMap Overpass & reverse-geocoding queries fast and polite
    private val corridorTiles = java.util.concurrent.CopyOnWriteArrayList<RoadCorridorTile>()
    /** Posted limits found on earlier drives, so a known road never falls back to a guess. */
    private val knownLimits: KnownSpeedLimits by lazy { KnownSpeedLimits.get(appContext) }
    @Volatile
    private var lastCorridorErrorMs: Long = 0L
    private val osmMarkersCache = ConcurrentHashMap<String, List<OsmRoadMarker>>()
    // Places per ~3 km grid cell, most recently used kept; older cells fall out so memory stays flat
    // on long drives.
    private val nearbyPoisCache = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, List<MapPoiItem>>(32, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<MapPoiItem>>?): Boolean = size > 48
        }
    )
    private val poiCellsInFlight = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var poiRetryAfterMs = 0L
    private val localityCache = ConcurrentHashMap<String, String>()
    private val prefetchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Posted limits from TomTom, keyed by way id and direction of travel along it. A value of 0 means
    // TomTom had none for that road, so it isn't asked again. TomTom wins over OpenStreetMap's
    // maxspeed tag: OSM tags in fast-growing areas are often out of date (a road rebuilt and
    // re-signed 45 still tagged 35), while TomTom tracks posted signs.
    private val tomTomLimits = ConcurrentHashMap<String, Int>()
    // The last TomTom limit seen on each named road, so a new piece of the same road keeps it while
    // its own TomTom answer is on the way instead of flashing back to the OSM number.
    private val tomTomRoadHints = ConcurrentHashMap<String, TomTomRoadHint>()
    @Volatile private var tomTomInFlight = false
    @Volatile private var lastTomTomRequestMs = 0L
    private val tomTomKey: String = try { BuildConfig.TOMTOM_API_KEY } catch (e: Throwable) { "" }

    /**
     * False only when Android reports no validated internet connection, so an empty search can say
     * "you're offline" instead of "no places found". Unknown (no context) counts as online.
     */
    fun isOnline(): Boolean {
        val cm = appContext?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        return try {
            val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } catch (e: SecurityException) {
            true
        }
    }

    // Search runs on its own client with a hard per-call cap, so one slow server can never hold
    // up the suggestions list, and stale requests are abandoned as soon as the driver types on.
    private val searchClient: OkHttpClient = client.newBuilder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .callTimeout(4500, TimeUnit.MILLISECONDS)
        .build()
    private val searchIoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val searchCache = object : LinkedHashMap<String, List<DestinationSuggestion>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<DestinationSuggestion>>?): Boolean =
            size > 60
    }

    /**
     * Runs a blocking lookup off the caller's coroutine and waits at most [timeoutMs] for it.
     * withTimeoutOrNull around a blocking HTTP call cannot interrupt it; awaiting a separate job can.
     */
    private suspend fun <T> boundedLookup(timeoutMs: Long, block: suspend () -> List<T>): List<T> {
        val job = searchIoScope.async { runCatching { block() }.getOrDefault(emptyList()) }
        return withTimeoutOrNull(timeoutMs) { job.await() } ?: emptyList()
    }

    /**
     * Type-ahead search that emits suggestions as soon as each source answers (Photon and the
     * phone's geocoder usually reply in well under a second) instead of waiting for the slowest.
     * Nominatim and Overpass are only used when the driver presses search ([fullSearch]),
     * as Nominatim's usage policy forbids autocomplete and Overpass is slow.
     */
    fun searchDestinationsProgressive(
        query: String,
        nearLat: Double?,
        nearLng: Double?,
        fullSearch: Boolean
    ): Flow<List<DestinationSuggestion>> = channelFlow {
        val trimmed = query.trim()
        if (trimmed.length < 2) {
            send(emptyList())
            return@channelFlow
        }
        val cellKey = if (nearLat != null && nearLng != null) {
            String.format(Locale.US, "%.2f_%.2f", nearLat, nearLng)
        } else {
            "none"
        }
        val cacheKey = "${trimmed.lowercase(Locale.US)}|$cellKey|$fullSearch"
        // Places already on the map (tiles and live lookup) answer instantly and can't be
        // missed by the online services.
        val onMap = LocalPlaceIndex.search(trimmed, nearLat, nearLng)
        synchronized(searchCache) { searchCache[cacheKey] }?.let {
            send(deduplicateAndSortByDistance(onMap + it, nearLat, nearLng).take(8))
            return@channelFlow
        }

        val collected = java.util.Collections.synchronizedList(mutableListOf<DestinationSuggestion>())
        val emitLock = kotlinx.coroutines.sync.Mutex()
        suspend fun publish(batch: List<DestinationSuggestion>) {
            if (batch.isEmpty()) return
            emitLock.lock()
            try {
                collected.addAll(batch)
                val snapshot = synchronized(collected) { collected.toList() }
                send(deduplicateAndSortByDistance(snapshot, nearLat, nearLng).take(8))
            } finally {
                emitLock.unlock()
            }
        }

        publish(onMap)

        // A likely typo ("mcdonnalds") is searched as typed and as corrected ("McDonald's"),
        // since the online services only find exact spellings.
        val corrected = FuzzyPlaceMatcher.correction(trimmed, LocalPlaceIndex.knownNames(nearLat, nearLng))
        val queries = listOfNotNull(trimmed, corrected).distinct()
        if (corrected != null) publish(LocalPlaceIndex.search(corrected, nearLat, nearLng))

        coroutineScope {
            for (q in queries) {
                if (nearLat != null && nearLng != null) {
                    launch {
                        publish(boundedLookup(2500L) {
                            queryAndroidGeocoder(
                                query = q,
                                nearLat = nearLat,
                                nearLng = nearLng,
                                localCity = localityCache[cellKey]?.ifBlank { null },
                                bounded = true
                            )
                        })
                    }
                }
                // Nearby and wider Photon run side by side instead of one after the other, so a
                // place just outside the local box doesn't wait on the first answer.
                launch { publish(boundedLookup(3000L) { queryPhoton(q, nearLat, nearLng, bounded = nearLat != null) }) }
                if (nearLat != null) {
                    launch { publish(boundedLookup(3000L) { queryPhoton(q, nearLat, nearLng, bounded = false) }) }
                }
            }
            // Warm the locality cache for later searches without delaying this one.
            if (nearLat != null && nearLng != null && !localityCache.containsKey(cellKey)) {
                searchIoScope.launch { resolveLocalLocality(nearLat, nearLng) }
            }
            if (fullSearch) {
                for (q in queries) {
                    launch {
                        publish(boundedLookup(4000L) { queryNominatim(q, nearLat, nearLng, bounded = nearLat != null) })
                    }
                }
            }
            // Live OpenStreetMap lookup by name: on a full search, and while typing when the fast
            // sources found little nearby (new or small local businesses are often only there).
            if (nearLat != null && nearLng != null && trimmed.length >= 3) {
                launch {
                    if (!fullSearch) {
                        delay(900L)
                        val nearbyHits = synchronized(collected) {
                            collected.count { (it.distanceMeters ?: Double.MAX_VALUE) < 25_000.0 }
                        }
                        if (nearbyHits >= 3 || trimmed.length < 4) return@launch
                    }
                    publish(boundedLookup(4500L) { queryOverpassNearbyPlaces(corrected ?: trimmed, nearLat, nearLng) })
                }
            }
        }

        val final = deduplicateAndSortByDistance(synchronized(collected) { collected.toList() }, nearLat, nearLng).take(8)
        if (final.isNotEmpty()) synchronized(searchCache) { searchCache[cacheKey] = final }
        send(final)
    }
    @Volatile
    private var prefetchInFlight = false

    /**
     * Strict Nearby-First Destination Search:
     * Stage 1 (when user GPS/map center is known): Queries 4 strictly local sources in parallel
     * within ~25-40 km of the user:
     *   1. Native Android platform Geocoder (bounded to local area + local city context)
     *   2. Live OpenStreetMap Overpass `nwr` search matching `name` or `brand` within 25 km
     *   3. Strictly bounded Photon OSM autocomplete (`bbox`)
     *   4. Strictly bounded Nominatim (`viewbox` + `bounded=1`)
     * Stage 2: Only if fewer than 4 local matches are found, expands to broader proximity-biased
     * search and appends farther matches below the nearby ones.
     * Results are deduplicated and sorted strictly by Haversine distance (closest first).
     */
    suspend fun searchDestinations(
        query: String,
        nearLat: Double? = null,
        nearLng: Double? = null
    ): Result<List<DestinationSuggestion>> =
        withContext(Dispatchers.IO) {
            try {
                val trimmed = query.trim()
                if (trimmed.length < 2) return@withContext Result.success(emptyList())

                val localCollected = mutableListOf<DestinationSuggestion>()

                if (nearLat != null && nearLng != null) {
                    val localCity = resolveLocalLocality(nearLat, nearLng)

                    // Stage 1: Parallel strictly-local search across all keyless nearby backends
                    coroutineScope {
                        val nativeGeoDeferred = async {
                            withTimeoutOrNull(2800L) {
                                queryAndroidGeocoder(
                                    query = trimmed,
                                    nearLat = nearLat,
                                    nearLng = nearLng,
                                    localCity = localCity,
                                    bounded = true
                                )
                            }.orEmpty()
                        }
                        val photonLocalDeferred = async {
                            withTimeoutOrNull(3000L) {
                                queryPhoton(
                                    query = trimmed,
                                    nearLat = nearLat,
                                    nearLng = nearLng,
                                    bounded = true
                                )
                            }.orEmpty()
                        }
                        val nominatimLocalDeferred = async {
                            withTimeoutOrNull(3500L) {
                                queryNominatim(
                                    query = trimmed,
                                    nearLat = nearLat,
                                    nearLng = nearLng,
                                    bounded = true
                                )
                            }.orEmpty()
                        }
                        val overpassLocalDeferred = async {
                            if (trimmed.length >= 3) {
                                withTimeoutOrNull(3800L) {
                                    queryOverpassNearbyPlaces(trimmed, nearLat, nearLng)
                                }.orEmpty()
                            } else {
                                emptyList()
                            }
                        }

                        localCollected.addAll(nativeGeoDeferred.await())
                        localCollected.addAll(overpassLocalDeferred.await())
                        localCollected.addAll(photonLocalDeferred.await())
                        localCollected.addAll(nominatimLocalDeferred.await())
                    }
                }

                val dedupedLocal = deduplicateAndSortByDistance(localCollected, nearLat, nearLng)

                // Stage 2: Only expand beyond the local ~40km radius if fewer than 4 nearby matches exist
                val finalList = if (nearLat == null || nearLng == null || dedupedLocal.size < 4) {
                    val broadCollected = mutableListOf<DestinationSuggestion>()
                    broadCollected.addAll(dedupedLocal)
                    coroutineScope {
                        val photonBroad = async {
                            withTimeoutOrNull(3000L) {
                                queryPhoton(trimmed, nearLat, nearLng, bounded = false)
                            }.orEmpty()
                        }
                        val nominatimBroad = async {
                            withTimeoutOrNull(3500L) {
                                queryNominatim(trimmed, nearLat, nearLng, bounded = false)
                            }.orEmpty()
                        }
                        broadCollected.addAll(photonBroad.await())
                        broadCollected.addAll(nominatimBroad.await())
                    }
                    deduplicateAndSortByDistance(broadCollected, nearLat, nearLng)
                } else {
                    dedupedLocal
                }

                Result.success(finalList.take(8))
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Log.w("TrafficRouting", "Destination search error: ${e.message}")
                Result.failure(e)
            }
        }

    private fun deduplicateAndSortByDistance(
        raw: List<DestinationSuggestion>,
        nearLat: Double?,
        nearLng: Double?
    ): List<DestinationSuggestion> {
        val withDist = if (nearLat != null && nearLng != null) {
            raw.map { item ->
                val d = item.distanceMeters ?: GpsTelemetryManager.haversineMeters(
                    nearLat, nearLng, item.lat, item.lng
                )
                item.copy(distanceMeters = d)
            }.sortedBy { it.distanceMeters ?: Double.MAX_VALUE }
        } else {
            raw
        }

        val unique = mutableListOf<DestinationSuggestion>()
        for (item in withDist) {
            val dupIndex = unique.indexOfFirst { existing ->
                val metersApart = GpsTelemetryManager.haversineMeters(
                    existing.lat, existing.lng, item.lat, item.lng
                )
                metersApart < 90.0 ||
                    (metersApart < 250.0 && existing.shortName.equals(item.shortName, ignoreCase = true))
            }
            if (dupIndex < 0) {
                unique.add(item)
            } else {
                // Same spot: let a named result give its name to one that is only an address.
                unique[dupIndex] = SearchResultNaming.merge(unique[dupIndex], item)
            }
        }
        return unique
    }

    /**
     * Resolves & caches the driver's current city/state (e.g., "Leander, TX") so local business
     * queries match brand-new shops in the user's immediate city first.
     */
    private suspend fun resolveLocalLocality(lat: Double, lng: Double): String? {
        val key = String.format(Locale.US, "%.2f_%.2f", lat, lng)
        localityCache[key]?.let { return it.ifBlank { null } }
        val ctx = appContext ?: return null
        if (!Geocoder.isPresent()) return null

        val resolved = withTimeoutOrNull(1500L) {
            runCatching {
                val geocoder = Geocoder(ctx, Locale.getDefault())
                val addresses = reverseGeocodeCompat(geocoder, lat, lng)
                val first = addresses.firstOrNull()
                listOfNotNull(
                    first?.locality?.takeIf { it.isNotBlank() },
                    first?.adminArea?.takeIf { it.isNotBlank() }
                ).joinToString(", ")
            }.getOrDefault("")
        }.orEmpty()

        if (resolved.isNotBlank()) {
            localityCache[key] = resolved
            return resolved
        }
        return null
    }

    /**
     * Queries Android's built-in platform Geocoder (backed by Google Play Services on real devices)
     * using a tight bounding box around the driver plus local-city contextual query so newly opened
     * local businesses (even ones not yet added to OSM) show up immediately.
     */
    private suspend fun queryAndroidGeocoder(
        query: String,
        nearLat: Double,
        nearLng: Double,
        localCity: String?,
        bounded: Boolean
    ): List<DestinationSuggestion> {
        val ctx = appContext ?: return emptyList()
        if (!Geocoder.isPresent()) return emptyList()

        return try {
            val geocoder = Geocoder(ctx, Locale.getDefault())
            val dLat = if (bounded) 0.25 else 1.5
            val dLng = if (bounded) 0.30 else 2.0
            val lowerLat = (nearLat - dLat).coerceIn(-85.0, 85.0)
            val lowerLng = (nearLng - dLng).coerceIn(-180.0, 180.0)
            val upperLat = (nearLat + dLat).coerceIn(-85.0, 85.0)
            val upperLng = (nearLng + dLng).coerceIn(-180.0, 180.0)

            val allAddresses = mutableListOf<Address>()
            allAddresses.addAll(
                forwardGeocodeCompat(geocoder, query, 8, lowerLat, lowerLng, upperLat, upperLng)
            )

            // Also try "$query, $localCity" when query doesn't specify a city/zip to boost local POIs
            if (!localCity.isNullOrBlank() &&
                !query.contains(",") &&
                !query.contains(localCity.substringBefore(","), ignoreCase = true)
            ) {
                allAddresses.addAll(
                    forwardGeocodeCompat(
                        geocoder,
                        "$query, $localCity",
                        6,
                        lowerLat,
                        lowerLng,
                        upperLat,
                        upperLng
                    )
                )
            }

            allAddresses.mapNotNull { addr ->
                if (!addr.hasLatitude() || !addr.hasLongitude()) return@mapNotNull null
                val lat = addr.latitude
                val lng = addr.longitude
                val dist = GpsTelemetryManager.haversineMeters(nearLat, nearLng, lat, lng)
                if (bounded && dist > 65_000.0) return@mapNotNull null

                val fullLine = (0..addr.maxAddressLineIndex)
                    .mapNotNull { idx -> addr.getAddressLine(idx)?.takeIf { it.isNotBlank() } }
                    .joinToString(", ")
                val feature = addr.featureName?.takeIf {
                    it.isNotBlank() && it != addr.subThoroughfare
                }
                val streetLine = listOfNotNull(addr.subThoroughfare, addr.thoroughfare)
                    .filter { it.isNotBlank() }
                    .joinToString(" ")
                val shortName = when {
                    !feature.isNullOrBlank() && !feature.equals(streetLine, ignoreCase = true) -> feature
                    streetLine.isNotBlank() -> streetLine
                    fullLine.isNotBlank() -> fullLine.substringBefore(",")
                    else -> query
                }
                val displayName = fullLine.ifBlank {
                    listOfNotNull(streetLine.takeIf { it.isNotBlank() }, addr.locality, addr.adminArea)
                        .joinToString(", ")
                        .ifBlank { shortName }
                }
                // A business search often comes back as just the street address; title it
                // with the place the driver searched for and keep the address underneath.
                val title = if (SearchResultNaming.isAddressOnly(shortName, displayName)) {
                    SearchResultNaming.nameFromQuery(query, displayName) ?: shortName
                } else {
                    shortName
                }
                DestinationSuggestion(
                    displayName = displayName,
                    shortName = title,
                    lat = lat,
                    lng = lng,
                    distanceMeters = dist
                )
            }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.d("TrafficRouting", "Android Geocoder skipped: ${e.message}")
            emptyList()
        }
    }

    private suspend fun forwardGeocodeCompat(
        geocoder: Geocoder,
        query: String,
        maxResults: Int,
        lowerLat: Double,
        lowerLng: Double,
        upperLat: Double,
        upperLng: Double
    ): List<Address> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            suspendCancellableCoroutine { cont ->
                try {
                    geocoder.getFromLocationName(
                        query,
                        maxResults,
                        lowerLat,
                        lowerLng,
                        upperLat,
                        upperLng
                    ) { results ->
                        if (cont.isActive) cont.resume(results)
                    }
                } catch (_: Exception) {
                    if (cont.isActive) cont.resume(emptyList())
                }
            }
        } else {
            @Suppress("DEPRECATION")
            try {
                geocoder.getFromLocationName(
                    query,
                    maxResults,
                    lowerLat,
                    lowerLng,
                    upperLat,
                    upperLng
                ).orEmpty()
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                emptyList()
            }
        }
    }

    private suspend fun reverseGeocodeCompat(
        geocoder: Geocoder,
        lat: Double,
        lng: Double
    ): List<Address> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            suspendCancellableCoroutine { cont ->
                try {
                    geocoder.getFromLocation(lat, lng, 1) { results ->
                        if (cont.isActive) cont.resume(results)
                    }
                } catch (_: Exception) {
                    if (cont.isActive) cont.resume(emptyList())
                }
            }
        } else {
            @Suppress("DEPRECATION")
            try {
                geocoder.getFromLocation(lat, lng, 1).orEmpty()
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                emptyList()
            }
        }
    }

    /**
     * Queries LIVE OpenStreetMap via Overpass for any node/way/relation within 25 km whose
     * `name` or `brand` matches the typed text (catches brand-new OSM stores immediately!).
     */
    private fun queryOverpassNearbyPlaces(
        query: String,
        nearLat: Double,
        nearLng: Double
    ): List<DestinationSuggestion> {
        return try {
            val safePattern = query
                .replace(Regex("[^\\p{L}\\p{N}\\s'&-]+"), " ")
                .trim()
                .replace(Regex("\\s+"), ".*")
            if (safePattern.length < 3) return emptyList()

            // Named businesses and places only (not every street called "Main"), 20 km around.
            val overpassQl = String.format(
                Locale.US,
                "[out:json][timeout:5];(" +
                    "nwr(around:20000,%.5f,%.5f)[\"name\"~\"%s\",i][~\"^(amenity|shop|tourism|leisure|office|craft|healthcare)$\"~\".\"];" +
                    "nwr(around:20000,%.5f,%.5f)[\"brand\"~\"%s\",i];" +
                    ");out center 15;",
                nearLat, nearLng, safePattern,
                nearLat, nearLng, safePattern
            )
            overpassCall(searchClient, overpassQl) { response ->
                if (!response.isSuccessful) return emptyList()
                val root = JSONObject(response.body?.string().orEmpty())
                val elements = root.optJSONArray("elements") ?: return emptyList()
                val results = mutableListOf<DestinationSuggestion>()
                for (i in 0 until elements.length()) {
                    val el = elements.optJSONObject(i) ?: continue
                    val tags = el.optJSONObject("tags") ?: continue
                    val center = el.optJSONObject("center")
                    val lat = if (el.has("lat")) el.optDouble("lat") else center?.optDouble("lat") ?: continue
                    val lng = if (el.has("lon")) el.optDouble("lon") else center?.optDouble("lon") ?: continue
                    val name = tags.optString("name").ifBlank { tags.optString("brand") }.trim()
                    if (name.isBlank()) continue

                    val house = tags.optString("addr:housenumber").trim()
                    val street = tags.optString("addr:street").trim()
                    val city = tags.optString("addr:city").trim()
                    val state = tags.optString("addr:state").trim()
                    val streetLine = listOf(house, street).filter { it.isNotBlank() }.joinToString(" ")
                    val displayName = listOf(streetLine, city, state)
                        .filter { it.isNotBlank() }
                        .joinToString(", ")
                        .ifBlank { name }

                    val category = tags.optString("amenity")
                        .ifBlank { tags.optString("shop") }
                        .ifBlank { tags.optString("tourism") }
                        .ifBlank { tags.optString("leisure") }
                        .trim()
                        .replace("_", " ")
                        .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
                        .takeIf { it.isNotBlank() }

                    val dist = GpsTelemetryManager.haversineMeters(nearLat, nearLng, lat, lng)
                    results.add(
                        DestinationSuggestion(
                            displayName = displayName,
                            shortName = name,
                            lat = lat,
                            lng = lng,
                            distanceMeters = dist,
                            category = category
                        )
                    )
                }
                results
            }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.d("TrafficRouting", "Overpass nearby search skipped: ${e.message}")
            emptyList()
        }
    }

    /**
     * Runs an Overpass query, trying the next public mirror when one is busy or down, so a single
     * overloaded server doesn't stall search, places and road alerts.
     */
    private inline fun <T> overpassCall(
        http: OkHttpClient,
        ql: String,
        onResponse: (okhttp3.Response) -> T
    ): T {
        val encoded = URLEncoder.encode(ql, "UTF-8")
        var lastError: Exception? = null
        for ((i, base) in OVERPASS_MIRRORS.withIndex()) {
            if (i > 0 && System.currentTimeMillis() < overpassMirrorSkipUntil[base] ?: 0L) continue
            val request = Request.Builder()
                .url("$base?data=$encoded")
                .header("User-Agent", AppIdentity.USER_AGENT)
                .build()
            try {
                val response = http.newCall(request).execute()
                if (response.isSuccessful || i == OVERPASS_MIRRORS.lastIndex) {
                    return response.use(onResponse)
                }
                response.close()
                overpassMirrorSkipUntil[base] = System.currentTimeMillis() + 60_000L
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                lastError = e
                overpassMirrorSkipUntil[base] = System.currentTimeMillis() + 60_000L
            }
        }
        throw lastError ?: java.io.IOException("Overpass unavailable")
    }

    private val overpassMirrorSkipUntil = ConcurrentHashMap<String, Long>()

    private fun queryPhoton(
        query: String,
        nearLat: Double?,
        nearLng: Double?,
        bounded: Boolean
    ): List<DestinationSuggestion> {
        return try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val url = buildString {
                append("https://photon.komoot.io/api/?q=")
                append(encoded)
                append("&limit=10&lang=en")
                if (nearLat != null && nearLng != null) {
                    append(
                        String.format(
                            Locale.US,
                            "&lat=%.5f&lon=%.5f&location_bias_scale=1.0",
                            nearLat,
                            nearLng
                        )
                    )
                    if (bounded) {
                        val minLon = (nearLng - 0.45).coerceIn(-180.0, 180.0)
                        val maxLon = (nearLng + 0.45).coerceIn(-180.0, 180.0)
                        val minLat = (nearLat - 0.35).coerceIn(-85.0, 85.0)
                        val maxLat = (nearLat + 0.35).coerceIn(-85.0, 85.0)
                        append(
                            String.format(
                                Locale.US,
                                "&bbox=%.5f,%.5f,%.5f,%.5f",
                                minLon, minLat, maxLon, maxLat
                            )
                        )
                    }
                }
            }
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", AppIdentity.USER_AGENT)
                .build()

            searchClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return emptyList()
                val root = JSONObject(response.body?.string().orEmpty())
                val features = root.optJSONArray("features") ?: return emptyList()
                val results = mutableListOf<DestinationSuggestion>()
                for (i in 0 until features.length()) {
                    val feat = features.optJSONObject(i) ?: continue
                    val coords = feat.optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
                    if (coords.length() < 2) continue
                    val lng = coords.optDouble(0)
                    val lat = coords.optDouble(1)
                    val props = feat.optJSONObject("properties") ?: continue

                    val name = props.optString("name").trim()
                    val houseNumber = props.optString("housenumber").trim()
                    val street = props.optString("street").trim()
                    val city = props.optString("city").trim().ifBlank {
                        props.optString("town").trim().ifBlank { props.optString("locality").trim() }
                    }
                    val state = props.optString("state").trim()
                    val country = props.optString("country").trim()
                    val osmValue = props.optString("osm_value").trim()
                        .replace("_", " ")
                        .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
                        .takeIf { it.isNotBlank() && it.lowercase(Locale.US) !in setOf("yes", "residential", "unclassified") }

                    val streetLine = listOf(houseNumber, street).filter { it.isNotBlank() }.joinToString(" ")
                    val shortName = when {
                        name.isNotBlank() -> name
                        streetLine.isNotBlank() -> streetLine
                        city.isNotBlank() -> city
                        else -> continue
                    }
                    val addressParts = buildList {
                        if (streetLine.isNotBlank() && !streetLine.equals(shortName, ignoreCase = true)) {
                            add(streetLine)
                        }
                        if (city.isNotBlank() && !city.equals(shortName, ignoreCase = true)) add(city)
                        if (state.isNotBlank()) add(state)
                        if (country.isNotBlank() && state.isBlank()) add(country)
                    }
                    val displayName = addressParts.joinToString(", ").ifBlank { shortName }
                    val dist = if (nearLat != null && nearLng != null) {
                        GpsTelemetryManager.haversineMeters(nearLat, nearLng, lat, lng)
                    } else {
                        null
                    }
                    results.add(
                        DestinationSuggestion(
                            displayName = displayName,
                            shortName = shortName,
                            lat = lat,
                            lng = lng,
                            distanceMeters = dist,
                            category = osmValue
                        )
                    )
                }
                results
            }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.d("TrafficRouting", "Photon search skipped: ${e.message}")
            emptyList()
        }
    }

    private fun queryNominatim(
        query: String,
        nearLat: Double?,
        nearLng: Double?,
        bounded: Boolean
    ): List<DestinationSuggestion> {
        return try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val url = buildString {
                append("https://nominatim.openstreetmap.org/search?format=jsonv2&limit=8&q=")
                append(encoded)
                if (nearLat != null && nearLng != null) {
                    val deltaLat = if (bounded) 0.35 else 2.0
                    val deltaLng = if (bounded) 0.45 else 2.5
                    val left = (nearLng - deltaLng).coerceIn(-180.0, 180.0)
                    val right = (nearLng + deltaLng).coerceIn(-180.0, 180.0)
                    val top = (nearLat + deltaLat).coerceIn(-85.0, 85.0)
                    val bottom = (nearLat - deltaLat).coerceIn(-85.0, 85.0)
                    append(
                        String.format(
                            Locale.US,
                            "&viewbox=%.5f,%.5f,%.5f,%.5f&bounded=%d",
                            left, top, right, bottom, if (bounded) 1 else 0
                        )
                    )
                }
            }
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", AppIdentity.USER_AGENT)
                .build()

            searchClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return emptyList()
                val body = response.body?.string().orEmpty()
                val arr = JSONArray(body)
                val results = mutableListOf<DestinationSuggestion>()
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val fullName = obj.optString("display_name")
                    val lat = obj.optString("lat").toDoubleOrNull() ?: continue
                    val lng = obj.optString("lon").toDoubleOrNull() ?: continue
                    val placeName = obj.optString("name").trim()
                    val shortName = placeName.ifBlank {
                        fullName.split(",").take(2).joinToString(", ").trim()
                    }
                    // Name on top, the rest of the address underneath.
                    val displayName = if (placeName.isNotBlank() && fullName.startsWith("$placeName, ")) {
                        fullName.removePrefix("$placeName, ")
                    } else {
                        fullName
                    }
                    val dist = if (nearLat != null && nearLng != null) {
                        GpsTelemetryManager.haversineMeters(nearLat, nearLng, lat, lng)
                    } else {
                        null
                    }
                    results.add(
                        DestinationSuggestion(
                            displayName = displayName,
                            shortName = shortName.ifBlank { displayName },
                            lat = lat,
                            lng = lng,
                            distanceMeters = dist
                        )
                    )
                }
                results
            }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.d("TrafficRouting", "Nominatim search skipped: ${e.message}")
            emptyList()
        }
    }

    private val routing = OsrmRoutingProvider(client)

    /** Best routes from origin to destination; see [OsrmRoutingProvider]. */
    suspend fun fetchBestRoutes(
        originLat: Double,
        originLng: Double,
        destLat: Double,
        destLng: Double,
        activeReports: List<RoadReport> = emptyList(),
        viaPoints: List<GeoPointData> = emptyList(),
        avoidTolls: Boolean = false,
        liveIncidents: List<OsmRoadMarker> = emptyList(),
        liveTrafficTime: (suspend (slot: Int, points: List<GeoPointData>, freeFlowSeconds: Long) -> LiveTrafficTime?)? = null
    ): Result<List<RouteOption>> =
        routing.fetchBestRoutes(
            originLat, originLng, destLat, destLng, activeReports, viaPoints, avoidTolls,
            liveIncidents, liveTrafficTime
        )

    /**
     * Pulls public crowdsourced OpenStreetMap Overpass markers around the driver:
     * speed cameras, road construction/closures, road hazards, and police enforcement zones.
     */
    suspend fun fetchNearbyOsmMarkers(lat: Double, lng: Double): Result<List<OsmRoadMarker>> =
        withContext(Dispatchers.IO) {
            val cellKey = String.format(Locale.US, "%.2f_%.2f", lat, lng)
            osmMarkersCache[cellKey]?.let { return@withContext Result.success(it) }

            try {
                val query = String.format(
                    Locale.US,
                    "[out:json][timeout:8];(" +
                        "node(around:6000,%.5f,%.5f)[\"highway\"=\"speed_camera\"];" +
                        "node(around:6000,%.5f,%.5f)[\"enforcement\"=\"maxspeed\"];" +
                        "way(around:4500,%.5f,%.5f)[\"highway\"=\"construction\"];" +
                        "node(around:4500,%.5f,%.5f)[\"hazard\"];" +
                        "node(around:5000,%.5f,%.5f)[\"amenity\"=\"police\"];" +
                        ");out center 35;",
                    lat, lng, lat, lng, lat, lng, lat, lng, lat, lng
                )
                val encoded = URLEncoder.encode(query, "UTF-8")
                val request = Request.Builder()
                    .url("https://overpass-api.de/api/interpreter?data=$encoded")
                    .header("User-Agent", AppIdentity.USER_AGENT)
                    .build()

                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        return@withContext Result.failure(Exception("Overpass HTTP ${response.code}"))
                    }
                    val root = JSONObject(response.body?.string().orEmpty())
                    val elements = root.optJSONArray("elements") ?: JSONArray()
                    val markers = mutableListOf<OsmRoadMarker>()
                    val seenIds = mutableSetOf<String>()

                    for (i in 0 until elements.length()) {
                        val el = elements.getJSONObject(i)
                        val id = "osm_${el.optLong("id")}"
                        if (!seenIds.add(id)) continue
                        val tags = el.optJSONObject("tags") ?: continue
                        val highway = tags.optString("highway")
                        val enforcement = tags.optString("enforcement")
                        val hazard = tags.optString("hazard")
                        val amenity = tags.optString("amenity")
                        val center = el.optJSONObject("center")
                        val mLat = if (el.has("lat")) el.optDouble("lat") else center?.optDouble("lat") ?: continue
                        val mLng = if (el.has("lon")) el.optDouble("lon") else center?.optDouble("lon") ?: continue
                        val roadName = tags.optString("name").takeIf { it.isNotBlank() }

                        val (type, label) = when {
                            highway == "speed_camera" || enforcement == "maxspeed" -> {
                                RoadReportType.SPEED_CAMERA to "Mapped Speed Camera${roadName?.let { " • $it" } ?: ""}"
                            }
                            amenity == "police" -> {
                                RoadReportType.POLICE to "Police / Enforcement${roadName?.let { " • $it" } ?: ""}"
                            }
                            hazard.isNotBlank() -> {
                                val niceHazard = hazard.replace("_", " ").replaceFirstChar { it.uppercaseChar() }
                                RoadReportType.HAZARD to "Road Hazard: $niceHazard${roadName?.let { " • $it" } ?: ""}"
                            }
                            else -> {
                                RoadReportType.HAZARD to "Road Construction${roadName?.let { " • $it" } ?: ""}"
                            }
                        }

                        markers.add(
                            OsmRoadMarker(
                                id = id,
                                type = type,
                                label = label,
                                lat = mLat,
                                lng = mLng
                            )
                        )
                    }
                    osmMarkersCache[cellKey] = markers
                    Result.success(markers)
                }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Log.d("TrafficRouting", "Public OSM crowdsourced markers skipped: ${e.message}")
                Result.failure(e)
            }
        }

    /**
     * Fetches live OpenStreetMap Points of Interest around the driver (food places, auto parts
     * stores, repair shops, fuel stations, supermarkets, pharmacies, hardware stores) to supplement
     * vector-tile POIs with brand-new and detailed local businesses.
     */
    /** Grid cell (about 3 km) holding [lat],[lng]; places are fetched and cached per cell. */
    fun poiCellKey(lat: Double, lng: Double): String =
        "${kotlin.math.floor(lat / POI_CELL_DEG).toLong()}_${kotlin.math.floor(lng / POI_CELL_DEG).toLong()}"

    /** Cached places for the cell at [lat],[lng], or null when it hasn't been fetched yet. */
    fun cachedPois(lat: Double, lng: Double): List<MapPoiItem>? = nearbyPoisCache[poiCellKey(lat, lng)]

    suspend fun fetchNearbyMapPois(lat: Double, lng: Double): Result<List<MapPoiItem>> =
        withContext(Dispatchers.IO) {
            val cellKey = poiCellKey(lat, lng)
            nearbyPoisCache[cellKey]?.let { return@withContext Result.success(it) }
            // This runs on every GPS fix; after a failure (Overpass is often busy or rate limits
            // us) wait a bit instead of retrying every second. The map also reads places from its
            // own tiles, so markers still show meanwhile.
            if (System.currentTimeMillis() < poiRetryAfterMs) {
                return@withContext Result.failure(Exception("Overpass POI lookup backing off"))
            }
            if (!poiCellsInFlight.add(cellKey)) {
                return@withContext Result.failure(Exception("Places for this area are already loading"))
            }

            try {
                // Query around the cell's centre so one answer covers the whole cell, and the
                // same cell is never fetched twice however the driver moves inside it.
                val cLat = (kotlin.math.floor(lat / POI_CELL_DEG) + 0.5) * POI_CELL_DEG
                val cLng = (kotlin.math.floor(lng / POI_CELL_DEG) + 0.5) * POI_CELL_DEG
                val query = String.format(
                    Locale.US,
                    "[out:json][timeout:8];(" +
                        "nwr(around:2600,%.5f,%.5f)[\"name\"][\"amenity\"~\"^(restaurant|fast_food|cafe|bakery|bar|pub|ice_cream|fuel|charging_station|car_wash|pharmacy|hospital|clinic)$\"];" +
                        "nwr(around:2600,%.5f,%.5f)[\"name\"][\"shop\"~\"^(car_parts|car_repair|tyres|car|motorcycle|supermarket|convenience|grocery|hardware|doityourself|department_store|mall|electronics)$\"];" +
                        ");out center 150;",
                    cLat, cLng, cLat, cLng
                )

                overpassCall(client, query) { response ->
                    if (!response.isSuccessful) {
                        poiRetryAfterMs = System.currentTimeMillis() + POI_RETRY_DELAY_MS
                        return@withContext Result.failure(Exception("Overpass POI HTTP ${response.code}"))
                    }
                    val root = JSONObject(response.body?.string().orEmpty())
                    val elements = root.optJSONArray("elements") ?: JSONArray()
                    val pois = mutableListOf<MapPoiItem>()
                    val seenNames = mutableSetOf<String>()

                    for (i in 0 until elements.length()) {
                        val el = elements.optJSONObject(i) ?: continue
                        val tags = el.optJSONObject("tags") ?: continue
                        val center = el.optJSONObject("center")
                        val pLat = if (el.has("lat")) el.optDouble("lat") else center?.optDouble("lat") ?: continue
                        val pLng = if (el.has("lon")) el.optDouble("lon") else center?.optDouble("lon") ?: continue
                        val name = tags.optString("name").ifBlank { tags.optString("brand") }.trim()
                        if (name.length < 2) continue

                        val shopTag = tags.optString("shop").trim()
                        val amenityTag = tags.optString("amenity").trim()
                        val category = PoiCategory.fromOsmTags(
                            cls = amenityTag.ifBlank { shopTag },
                            subclass = shopTag.ifBlank { amenityTag }
                        ) ?: continue

                        val dedupKey = "${name.lowercase(Locale.US)}_${(pLat * 500).toInt()}_${(pLng * 500).toInt()}"
                        if (!seenNames.add(dedupKey)) continue

                        val rank = when (category) {
                            PoiCategory.GAS -> 3
                            PoiCategory.AUTO_PARTS -> if (shopTag in setOf("car_parts", "car_repair", "tyres")) 5 else 9
                            PoiCategory.FOOD_DRINK -> 7
                            PoiCategory.SHOPPING -> 13
                            PoiCategory.HEALTH -> 16
                        }

                        pois.add(
                            MapPoiItem(
                                id = "ovp_poi_${el.optLong("id")}",
                                name = name,
                                category = category,
                                lat = pLat,
                                lng = pLng,
                                rank = rank
                            )
                        )
                    }

                    val sorted = pois.sortedWith(
                        compareBy<MapPoiItem> { it.rank }
                            .thenBy { GpsTelemetryManager.haversineMeters(lat, lng, it.lat, it.lng) }
                    )
                    nearbyPoisCache[cellKey] = sorted
                    Result.success(sorted)
                }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                poiRetryAfterMs = System.currentTimeMillis() + POI_RETRY_DELAY_MS
                Log.d("TrafficRouting", "Nearby OSM POIs skipped: ${e.message}")
                Result.failure(e)
            } finally {
                poiCellsInFlight.remove(cellKey)
            }
        }

    /**
     * Speed limit for the road at [lat],[lng]. Once a 1.5 km road corridor is cached this answers
     * from memory without waiting on the network: the next corridor is fetched in the background,
     * centred ahead of the driver ([prefetchLat],[prefetchLng]), well before the current one runs out.
     */
    suspend fun lookupRoadSpeedLimit(
        lat: Double,
        lng: Double,
        fallbackMph: Int,
        bearingDeg: Float? = null,
        prefetchLat: Double? = null,
        prefetchLng: Double? = null,
        previousWayId: Long? = null,
        previousRoadName: String? = null
    ): SpeedLimitResult = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        corridorTiles.removeAll { now - it.fetchedAtMs > 15 * 60_000L }

        var tile = nearestTile(lat, lng, 1100.0)
        if (tile == null && now - lastCorridorErrorMs >= 8_000L) {
            // Nothing cached here at all: this one fetch has to block.
            tile = fetchAndCacheTile(lat, lng)
            if (tile == null) {
                lastCorridorErrorMs = now
                tile = nearestTile(lat, lng, 1450.0)
            }
        }

        // Start the next corridor early so a limit change is never waiting on Overpass.
        val needsPrefetch = tile == null ||
            GpsTelemetryManager.haversineMeters(lat, lng, tile.centerLat, tile.centerLng) > 550.0
        if (needsPrefetch && !prefetchInFlight && now - lastCorridorErrorMs >= 8_000L) {
            val pLat = prefetchLat ?: lat
            val pLng = prefetchLng ?: lng
            if (nearestTile(pLat, pLng, 550.0) == null) {
                prefetchInFlight = true
                prefetchScope.launch {
                    try {
                        if (fetchAndCacheTile(pLat, pLng) == null) {
                            lastCorridorErrorMs = System.currentTimeMillis()
                        }
                    } finally {
                        prefetchInFlight = false
                    }
                }
            }
        }

        val matched = matchFromTiles(lat, lng, bearingDeg, fallbackMph, tile, previousWayId, previousRoadName)
        // Parking lot, driveway or no public road nearby: no limit, and nothing to look up or learn.
        if (matched != null && matched.offRoad) return@withContext matched
        if (matched == null) {
            // No road data here right now: use a limit seen on this road before, else the default.
            val known = knownLimits.nearest(lat, lng, bearingDeg)
                ?: return@withContext SpeedLimitResult(fallbackMph, null, false)
            return@withContext SpeedLimitResult(
                speedLimitMph = known.mph,
                roadName = known.roadName,
                fromRoadTag = true,
                // No road piece: a remembered answer must not pull the next live match onto that road.
                wayId = null,
                highwayClass = known.highwayClass,
                forward = known.forward,
                fromMemory = true
            )
        }
        val live = withTomTomLimit(matched, lat, lng, bearingDeg, fetchIfMissing = true)
        withKnownLimit(live, lat, lng, bearingDeg, now)
    }

    /**
     * A posted limit is remembered for next time; a guess is replaced by the limit this road piece
     * showed before, if there is one.
     */
    private fun withKnownLimit(result: SpeedLimitResult, lat: Double, lng: Double, bearingDeg: Float?, now: Long): SpeedLimitResult {
        if (result.fromRoadTag) {
            knownLimits.remember(result, lat, lng, bearingDeg, now)
            return result
        }
        val wayId = result.wayId ?: return result
        val known = knownLimits.forWay(wayId, result.forward)
            ?.takeIf { isPlausibleLimit(it.mph, result.highwayClass) } ?: return result
        return result.copy(speedLimitMph = known.mph, fromRoadTag = true, fromMemory = true)
    }

    /** Save remembered limits now, for example when a drive ends. */
    fun flushKnownLimits() = knownLimits.flush()

    /**
     * Uses TomTom's posted limit for the matched road piece when there's a key. OpenStreetMap often
     * has no limit for US roads, and where it has one it can be years out of date, so TomTom wins
     * whenever it answers for the same road. Only a speed-limit sign mapped on the way itself
     * (which marks exactly where the limit changes) keeps the OSM value. Answers are cached per road
     * piece and direction, and fetched in the background at most every few seconds.
     */
    private fun withTomTomLimit(
        matched: SpeedLimitResult,
        lat: Double,
        lng: Double,
        bearingDeg: Float?,
        fetchIfMissing: Boolean
    ): SpeedLimitResult {
        val wayId = matched.wayId ?: return matched
        if (tomTomKey.isBlank() || matched.signIndex != null) return matched
        val key = tomTomCacheKey(wayId, matched.forward)
        val cached = tomTomLimits[key]
        if (cached != null) {
            if (cached > 0 && isPlausibleLimit(cached, matched.highwayClass)) {
                rememberRoadHint(matched, lat, lng, bearingDeg, cached)
                return matched.copy(speedLimitMph = cached, fromRoadTag = true, fromTomTom = true)
            }
            return matched
        }
        val now = System.currentTimeMillis()
        if (fetchIfMissing && !tomTomInFlight && now - lastTomTomRequestMs >= TOMTOM_MIN_INTERVAL_MS) {
            tomTomInFlight = true
            lastTomTomRequestMs = now
            prefetchScope.launch {
                try {
                    tomTomLimits[key] = fetchTomTomSpeedLimit(lat, lng, bearingDeg, matched.roadName, matched.roadRef) ?: 0
                } catch (e: Exception) {
                    e.rethrowIfCancellation()
                    Log.d("TrafficRouting", "TomTom speed limit failed: ${e.message}")
                } finally {
                    tomTomInFlight = false
                }
            }
        }
        // Still waiting on TomTom for this piece: keep the limit TomTom gave for the piece of the
        // same road just behind us, heading the same way.
        val hint = roadHintFor(matched, lat, lng, bearingDeg, now)
        if (hint != null && isPlausibleLimit(hint, matched.highwayClass)) return matched.copy(speedLimitMph = hint, fromRoadTag = true, fromTomTom = true)
        return matched
    }

    private fun roadHintKey(matched: SpeedLimitResult): String? =
        (matched.roadRef ?: matched.roadName)?.let { normalizeStreet(it) }?.takeIf { it.isNotBlank() }

    private fun rememberRoadHint(matched: SpeedLimitResult, lat: Double, lng: Double, bearingDeg: Float?, mph: Int) {
        if (bearingDeg == null) return
        val key = roadHintKey(matched) ?: return
        tomTomRoadHints[key] = TomTomRoadHint(mph, lat, lng, bearingDeg.toDouble(), System.currentTimeMillis())
    }

    private fun roadHintFor(matched: SpeedLimitResult, lat: Double, lng: Double, bearingDeg: Float?, now: Long): Int? {
        if (bearingDeg == null) return null
        val key = roadHintKey(matched) ?: return null
        val hint = tomTomRoadHints[key] ?: return null
        if (now - hint.atMs > 5 * 60_000L) return null
        if (angularDiffDeg(hint.bearingDeg, bearingDeg.toDouble()) > 60.0) return null
        if (GpsTelemetryManager.haversineMeters(lat, lng, hint.lat, hint.lng) > 1_500.0) return null
        return hint.mph
    }

    private data class TomTomRoadHint(
        val mph: Int,
        val lat: Double,
        val lng: Double,
        val bearingDeg: Double,
        val atMs: Long
    )

    private fun fetchTomTomSpeedLimit(lat: Double, lng: Double, bearingDeg: Float?, roadName: String?, roadRef: String?): Int? {
        val heading = bearingDeg?.let { "&heading=" + String.format(Locale.US, "%.1f", it) } ?: ""
        val url = String.format(
            Locale.US,
            "https://api.tomtom.com/search/2/reverseGeocode/%.6f,%.6f.json?key=%s&returnSpeedLimit=true&radius=25%s",
            lat, lng, tomTomKey, heading
        )
        client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (!response.isSuccessful) return null
            val address = JSONObject(response.body?.string().orEmpty())
                .optJSONArray("addresses")?.optJSONObject(0)
                ?.optJSONObject("address") ?: return null
            // Only trust it for the road we matched, so it can't hand us a nearby highway's limit.
            val street = address.optString("streetName").ifBlank { address.optString("street") }
            val routes = address.optJSONArray("routeNumbers")
                ?.let { arr -> (0 until arr.length()).map { arr.optString(it) } }
                .orEmpty()
            if (!tomTomMatchesRoad(street, routes, roadName, roadRef)) return null
            return parseTomTomSpeedLimit(address.optString("speedLimit"))
        }
    }

    /** Cached-only lookup (never touches the network), used to preview the limit just ahead. */
    fun peekCachedSpeedLimit(lat: Double, lng: Double, bearingDeg: Float?, fallbackMph: Int): SpeedLimitResult? =
        matchFromTiles(lat, lng, bearingDeg, fallbackMph, nearestTile(lat, lng, 1450.0))
            ?.takeIf { !it.offRoad }
            ?.let { withTomTomLimit(it, lat, lng, bearingDeg, fetchIfMissing = false) }
            ?.let { live ->
                if (live.fromRoadTag) live
                else live.wayId?.let { knownLimits.forWay(it, live.forward) }
                    ?.takeIf { isPlausibleLimit(it.mph, live.highwayClass) }
                    ?.let { live.copy(speedLimitMph = it.mph, fromRoadTag = true, fromMemory = true) }
                    ?: live
            }

    private fun matchFromTiles(
        lat: Double,
        lng: Double,
        bearingDeg: Float?,
        fallbackMph: Int,
        primary: RoadCorridorTile?,
        previousWayId: Long? = null,
        previousRoadName: String? = null
    ): SpeedLimitResult? {
        val ways = primary?.ways.orEmpty()
        if (ways.isEmpty()) return null
        return matchBestRoadSegment(
            lat, lng, bearingDeg, ways, fallbackMph, previousWayId, previousRoadName,
            parkingAreas = primary?.parkingAreas.orEmpty(),
            offRoadWhenNoMatch = true
        )
    }

    private fun nearestTile(lat: Double, lng: Double, maxMeters: Double): RoadCorridorTile? =
        corridorTiles.minByOrNull {
            GpsTelemetryManager.haversineMeters(lat, lng, it.centerLat, it.centerLng)
        }?.takeIf {
            GpsTelemetryManager.haversineMeters(lat, lng, it.centerLat, it.centerLng) <= maxMeters
        }

    private fun fetchAndCacheTile(lat: Double, lng: Double): RoadCorridorTile? {
        val (ways, parkingAreas) = fetchRoadCorridorWays(lat, lng) ?: return null
        val newTile = RoadCorridorTile(
            centerLat = lat,
            centerLng = lng,
            fetchedAtMs = System.currentTimeMillis(),
            ways = ways,
            parkingAreas = parkingAreas
        )
        corridorTiles.add(newTile)
        while (corridorTiles.size > 6) {
            corridorTiles.removeAt(0)
        }
        return newTile
    }

    private fun fetchRoadCorridorWays(lat: Double, lng: Double): Pair<List<RoadWaySegment>, List<List<Pair<Double, Double>>>>? =
        // The full query (with parking lots) is much bigger in town. If it fails on every server,
        // fall back to public roads only, so the limit still comes from the road being driven.
        fetchRoadCorridorWays(lat, lng, withParking = true) ?: fetchRoadCorridorWays(lat, lng, withParking = false)

    private fun fetchRoadCorridorWays(
        lat: Double,
        lng: Double,
        withParking: Boolean
    ): Pair<List<RoadWaySegment>, List<List<Pair<Double, Double>>>>? {
        // Ways with their node ids and geometry, plus any speed-limit sign nodes on them so a limit
        // can change exactly where a sign stands, even when the way itself isn't split there.
        val roadsQuery = String.format(
            Locale.US,
            "[out:json][timeout:25];way(around:1500,%.5f,%.5f)[\"highway\"~\"^(motorway|trunk|primary|secondary|tertiary|unclassified|residential|motorway_link|trunk_link|primary_link|secondary_link|living_street)$\"]->.r;.r out geom;node(w.r)[\"maxspeed\"];out;",
            lat, lng
        )
        // Service roads (parking aisles, driveways, drive-throughs) and parking lot outlines, only so
        // a car in a parking lot isn't matched to the boulevard next to it. They're only needed near
        // the car: fetching them across the whole 1.5 km corridor made the answer so big in town that
        // it often timed out, leaving no road data at all (the "EST. 45" shown on highways).
        val parkingQuery = String.format(
            Locale.US,
            "way(around:%d,%.5f,%.5f)[\"highway\"=\"service\"];out tags geom;" +
                "way(around:%d,%.5f,%.5f)[\"amenity\"=\"parking\"][\"parking\"!~\"^(underground|multi-storey|rooftop|street_side|lane|on_street)$\"];out tags geom;",
            PARKING_FETCH_RADIUS_M, lat, lng, PARKING_FETCH_RADIUS_M, lat, lng
        )
        val query = if (withParking) roadsQuery + parkingQuery else roadsQuery
        val encoded = URLEncoder.encode(query, "UTF-8")
        val endpoints = listOf(
            "https://overpass-api.de/api/interpreter?data=$encoded",
            "https://overpass.kumi.systems/api/interpreter?data=$encoded"
        )

        for (url in endpoints) {
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", AppIdentity.USER_AGENT)
                    .build()

                corridorClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        Log.d("TrafficRouting", "Corridor Overpass HTTP ${response.code} on $url")
                        return@use
                    }
                    val bodyStr = response.body?.string().orEmpty()
                    if (bodyStr.isBlank()) return@use
                    val root = JSONObject(bodyStr)
                    // Overpass answers a timed-out or overloaded query with HTTP 200, a "remark" and
                    // partial or no data. Caching that left whole areas with no roads for 15 minutes.
                    if (isOverpassError(root.optString("remark"))) {
                        Log.d("TrafficRouting", "Corridor Overpass error on $url: ${root.optString("remark")}")
                        return@use
                    }
                    val elements = root.optJSONArray("elements") ?: return@use
                    val ways = ArrayList<RoadWaySegment>(elements.length())
                    val parkingAreas = ArrayList<List<Pair<Double, Double>>>()

                    // Speed-limit sign nodes: id -> (maxspeed, direction tag)
                    val signNodes = HashMap<Long, Pair<Int, String>>()
                    for (i in 0 until elements.length()) {
                        val el = elements.optJSONObject(i) ?: continue
                        if (el.optString("type") != "node") continue
                        val tags = el.optJSONObject("tags") ?: continue
                        if (!isLegalLimitSign(tags)) continue
                        val mph = parseOsmMaxSpeedToMph(tags.optString("maxspeed")) ?: continue
                        val dir = tags.optString("traffic_sign:direction")
                            .ifBlank { tags.optString("direction") }
                        signNodes[el.optLong("id")] = mph to dir
                    }

                    // How many ways use each node. A sign on a node shared by two roads (a junction)
                    // can't say which road it is for: a side street's sign mapped on the corner would
                    // otherwise set the main road's limit, so those are skipped.
                    val nodeUse = HashMap<Long, Int>()
                    for (i in 0 until elements.length()) {
                        val el = elements.optJSONObject(i) ?: continue
                        if (el.optString("type", "way") != "way") continue
                        val ids = el.optJSONArray("nodes") ?: continue
                        for (k in 0 until ids.length()) {
                            val id = ids.optLong(k)
                            nodeUse[id] = (nodeUse[id] ?: 0) + 1
                        }
                    }

                    for (i in 0 until elements.length()) {
                        val el = elements.optJSONObject(i) ?: continue
                        if (el.optString("type", "way") != "way") continue
                        val tags = el.optJSONObject("tags") ?: continue
                        val geom = el.optJSONArray("geometry") ?: continue
                        if (geom.length() < 2) continue

                        val points = ArrayList<Pair<Double, Double>>(geom.length())
                        for (j in 0 until geom.length()) {
                            val pt = geom.optJSONObject(j) ?: continue
                            points.add(pt.optDouble("lat") to pt.optDouble("lon"))
                        }
                        if (points.size < 2) continue

                        if (tags.optString("amenity") == "parking" && tags.optString("highway").isBlank()) {
                            if (points.size >= 4) parkingAreas.add(points)
                            continue
                        }
                        if (tags.optString("highway") == "service") {
                            ways.add(
                                RoadWaySegment(
                                    wayId = el.optLong("id"),
                                    name = tags.optString("name").takeIf { it.isNotBlank() },
                                    highwayClass = "service",
                                    maxSpeedMph = null,
                                    forwardSpeedMph = null,
                                    backwardSpeedMph = null,
                                    points = points
                                )
                            )
                            continue
                        }

                        val nodeIds = el.optJSONArray("nodes")
                        val signs = if (nodeIds != null && nodeIds.length() == points.size && points.size == geom.length() && signNodes.isNotEmpty()) {
                            (0 until nodeIds.length()).mapNotNull { idx ->
                                val nodeId = nodeIds.optLong(idx)
                                if (idx == 0 || idx == nodeIds.length() - 1 || (nodeUse[nodeId] ?: 0) > 1) {
                                    return@mapNotNull null
                                }
                                val (mph, dir) = signNodes[nodeId] ?: return@mapNotNull null
                                signFromDirection(idx, mph, dir, points)
                            }
                        } else {
                            emptyList()
                        }

                        val highwayClass = tags.optString("highway").trim().lowercase(Locale.US)
                        val name = tags.optString("name").takeIf { it.isNotBlank() }
                            ?: tags.optString("ref").takeIf { it.isNotBlank() }

                        // Only the legal limit. A yellow advisory speed (curves, ramps) is often 15-25 mph
                        // on a 40+ road and must never be shown as the limit.
                        val maxSpeed = parseOsmMaxSpeedToMph(tags.optString("maxspeed"))
                        val fwdSpeed = parseOsmMaxSpeedToMph(tags.optString("maxspeed:forward"))
                        val bwdSpeed = parseOsmMaxSpeedToMph(tags.optString("maxspeed:backward"))

                        ways.add(
                            RoadWaySegment(
                                wayId = el.optLong("id"),
                                name = name,
                                highwayClass = highwayClass,
                                maxSpeedMph = maxSpeed,
                                forwardSpeedMph = fwdSpeed,
                                backwardSpeedMph = bwdSpeed,
                                points = points,
                                signs = signs,
                                ref = tags.optString("ref").takeIf { it.isNotBlank() }
                            )
                        )
                    }
                    // 1.5 km with no public road at all means the answer was cut short, not that
                    // there are no roads: try the next server instead of caching an empty area.
                    if (ways.none { it.highwayClass != "service" }) return@use
                    return ways to parkingAreas
                }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Log.d("TrafficRouting", "Corridor Overpass attempt failed: ${e.message}")
            }
        }
        return null
    }

    internal data class RoadWaySegment(
        val wayId: Long,
        val name: String?,
        val highwayClass: String,
        val maxSpeedMph: Int?,
        val forwardSpeedMph: Int?,
        val backwardSpeedMph: Int?,
        val points: List<Pair<Double, Double>>,
        val signs: List<SpeedSign> = emptyList(),
        val ref: String? = null
    )

    /**
     * A speed-limit sign standing on a way at vertex [pointIndex]. It sets the limit from there on
     * for traffic travelling along the way's direction ([forward]) or against it.
     */
    internal data class SpeedSign(
        val pointIndex: Int,
        val speedMph: Int,
        val forward: Boolean
    )

    private data class RoadCorridorTile(
        val centerLat: Double,
        val centerLng: Double,
        val fetchedAtMs: Long,
        val ways: List<RoadWaySegment>,
        val parkingAreas: List<List<Pair<Double, Double>>> = emptyList()
    )

    companion object {
        private const val POI_RETRY_DELAY_MS = 45_000L
        /** Size of the grid cells places are fetched in: about 3.3 km north to south. */
        internal const val POI_CELL_DEG = 0.03
        internal val OVERPASS_MIRRORS = listOf(
            "https://overpass-api.de/api/interpreter",
            "https://overpass.kumi.systems/api/interpreter",
            "https://overpass.private.coffee/api/interpreter"
        )
        private const val TOMTOM_MIN_INTERVAL_MS = 3_000L

        /** Way id plus the direction of travel along it, since a road can have a different limit each way. */
        internal fun tomTomCacheKey(wayId: Long, forward: Boolean?): String =
            "$wayId:" + when (forward) {
                true -> "f"
                false -> "b"
                null -> "x"
            }

        /** Reads TomTom's "45.00MPH" or "70.00KPH" into mph. */
        internal fun parseTomTomSpeedLimit(raw: String): Int? {
            val m = Regex("""^\s*(\d+(?:\.\d+)?)\s*(MPH|KPH|KMH)\s*$""", RegexOption.IGNORE_CASE).find(raw) ?: return null
            val value = m.groupValues[1].toDoubleOrNull() ?: return null
            if (value <= 0.0) return null
            val mph = if (m.groupValues[2].equals("MPH", ignoreCase = true)) value else value * 0.621371
            return (Math.round(mph / 5.0) * 5).toInt().coerceIn(5, 85)
        }

        private val STREET_WORDS = mapOf(
            "road" to "rd", "street" to "st", "drive" to "dr", "boulevard" to "blvd", "avenue" to "ave",
            "lane" to "ln", "highway" to "hwy", "parkway" to "pkwy", "trail" to "trl", "court" to "ct",
            "circle" to "cir", "place" to "pl", "terrace" to "ter", "expressway" to "expy",
            "freeway" to "fwy", "loop" to "lp", "route" to "rte"
        )
        private val DIRECTION_WORDS = setOf("n", "s", "e", "w", "north", "south", "east", "west", "ne", "nw", "se", "sw")

        /** Lowercase words with suffixes and route prefixes abbreviated, so "Westinghouse Road" == "Westinghouse Rd". */
        internal fun normalizeStreet(x: String): String {
            val text = x.lowercase(Locale.US)
                .replace(Regex("farm[ -]to[ -]market( road)?"), "fm")
                .replace(Regex("ranch[ -]to[ -]market( road)?"), "rm")
                .replace(Regex("county road"), "cr")
                .replace(Regex("state highway"), "sh")
                // "FM-1460" / "FM1460" -> "fm 1460"
                .replace(Regex("([a-z])-?(\\d)"), "$1 $2")
            return text.replace(Regex("[^a-z0-9 ]"), " ")
                .split(Regex("\\s+"))
                .filter { it.isNotBlank() && it !in DIRECTION_WORDS }
                .map { STREET_WORDS[it] ?: it }
                .joinToString(" ")
        }

        /** Street names match loosely ("W Hero Way" vs "Hero Way", "Westinghouse Road" vs "Westinghouse Rd"); a missing name on either side passes. */
        internal fun sameStreet(a: String?, b: String?): Boolean {
            if (a.isNullOrBlank() || b.isNullOrBlank()) return true
            val na = normalizeStreet(a)
            val nb = normalizeStreet(b)
            if (na.isBlank() || nb.isBlank()) return true
            return na == nb || na.contains(nb) || nb.contains(na)
        }

        /**
         * True when TomTom's answer is about the road we matched in OSM: by name, or by route number
         * (TomTom may call FM 1460 "N A.W. Grimes Blvd" but still list "FM-1460" as its route).
         */
        internal fun tomTomMatchesRoad(street: String?, routeNumbers: List<String>, osmName: String?, osmRef: String?): Boolean {
            val osmNames = listOfNotNull(osmName, osmRef).filter { it.isNotBlank() }
            if (osmNames.isEmpty() || street.isNullOrBlank() && routeNumbers.isEmpty()) return true
            val tomTomNames = (listOfNotNull(street) + routeNumbers).filter { it.isNotBlank() }
            return osmNames.any { o -> tomTomNames.any { t -> sameStreet(t, o) } } ||
                osmNames.flatMap { o -> routeKeys(o) }.toSet()
                    .intersect(tomTomNames.flatMap { routeKeys(it) }.toSet()).isNotEmpty()
        }

        /** "FM 1460;CR 111" -> {"fm 1460", "cr 111"}: route-style names only (a prefix plus a number). */
        private fun routeKeys(x: String): List<String> =
            x.split(';', '/', ',').map { normalizeStreet(it) }
                .filter { Regex("^[a-z]{1,4} \\d+[a-z]?$").matches(it) }
        /**
         * Lowest posted limit believable for a kind of road. Main roads are never 15 mph, so a
         * lower number there comes from a wrong match or a mis-tagged sign and is ignored.
         */
        internal fun minPlausibleMph(highwayClass: String?): Int =
            when (highwayClass) {
                "motorway" -> 45
                "trunk" -> 35
                "primary", "secondary" -> 25
                "tertiary", "unclassified", "residential" -> 20
                "motorway_link", "trunk_link", "primary_link", "secondary_link" -> 15
                else -> 5
            }

        internal fun isPlausibleLimit(mph: Int, highwayClass: String?): Boolean =
            mph >= minPlausibleMph(highwayClass)

        /** True for a node that marks a legal speed limit, not an advisory, hazard or speed bump. */
        internal fun isLegalLimitSign(tags: JSONObject): Boolean {
            if (tags.has("hazard") || tags.has("traffic_calming")) return false
            if (tags.optString("maxspeed:type").contains("advisory", ignoreCase = true)) return false
            val sign = tags.optString("traffic_sign").uppercase(Locale.US)
            // US W13 plaques are advisory speeds; W1 are curve warnings.
            if (sign.contains("W13") || sign.contains("W1-") || sign.contains("ADVISORY")) return false
            return true
        }

        internal fun parseOsmMaxSpeedToMph(raw: String): Int? {
            if (raw.isBlank()) return null
            val lower = raw.lowercase(Locale.US).trim()
            if (lower in setOf("none", "signals", "variable", "walk")) return null
            val digits = Regex("\\d+").find(lower)?.value?.toIntOrNull() ?: return null
            return if (lower.contains("mph")) {
                digits.coerceIn(10, 85)
            } else if (lower.contains("km/h") || lower.contains("kph") || digits > 85) {
                Math.round(digits * 0.621371).toInt().coerceIn(10, 85)
            } else {
                // Plain numeric maxspeed in OSM is km/h by standard
                Math.round(digits * 0.621371).toInt().coerceIn(10, 85)
            }
        }

        /**
         * Reads a sign's direction tag. "forward"/"backward" are relative to the way; a compass
         * value is the way the sign faces, so it is read by traffic heading the opposite way.
         * A sign with no direction is skipped: guessing would show the wrong limit half the time.
         */
        internal fun signFromDirection(
            index: Int,
            mph: Int,
            dir: String,
            points: List<Pair<Double, Double>>
        ): SpeedSign? {
            val d = dir.trim().lowercase(Locale.US)
            val forward = when {
                d == "forward" -> true
                d == "backward" -> false
                else -> {
                    val facing = compassDegrees(d) ?: return null
                    val a = points[if (index < points.lastIndex) index else index - 1]
                    val b = points[if (index < points.lastIndex) index + 1 else index]
                    val wayBearing = bearingDeg(a.first, a.second, b.first, b.second)
                    angularDiffDeg((facing + 180.0) % 360.0, wayBearing) < 90.0
                }
            }
            return SpeedSign(index, mph, forward)
        }

        private fun compassDegrees(d: String): Double? {
            d.toDoubleOrNull()?.let { return ((it % 360.0) + 360.0) % 360.0 }
            val names = listOf("n", "nne", "ne", "ene", "e", "ese", "se", "sse", "s", "ssw", "sw", "wsw", "w", "wnw", "nw", "nnw")
            val i = names.indexOf(d)
            return if (i >= 0) i * 22.5 else null
        }

        private fun bearingDeg(aLat: Double, aLng: Double, bLat: Double, bLng: Double): Double {
            val dx = (bLng - aLng) * kotlin.math.cos(Math.toRadians(aLat))
            val dy = bLat - aLat
            return (Math.toDegrees(kotlin.math.atan2(dx, dy)) + 360.0) % 360.0
        }

        /**
         * The last sign the driver has passed on [way], given they are on segment [segIndex]
         * (between vertices segIndex and segIndex+1) at fraction [t] and moving [forward].
         */
        internal fun lastPassedSign(way: RoadWaySegment, segIndex: Int, t: Double, forward: Boolean): SpeedSign? {
            if (way.signs.isEmpty()) return null
            return if (forward) {
                // Passed: signs at vertex <= segIndex, or at segIndex+1 once we're right on it.
                val reached = if (t >= 0.999) segIndex + 1 else segIndex
                way.signs.filter { it.forward && it.pointIndex <= reached }.maxByOrNull { it.pointIndex }
            } else {
                val reached = if (t <= 0.001) segIndex else segIndex + 1
                way.signs.filter { !it.forward && it.pointIndex >= reached }.minByOrNull { it.pointIndex }
            }
        }

        private fun defaultMphForHighwayClass(highwayClass: String, fallbackMph: Int): Int =
            when (highwayClass) {
                "motorway" -> 65
                "trunk" -> 55
                "primary" -> 50
                "secondary" -> 45
                "tertiary" -> 40
                "residential" -> 30
                // In the US "unclassified" is mostly minor rural roads, which are rarely 30 mph.
                "unclassified" -> fallbackMph
                "living_street" -> 20
                else -> fallbackMph
            }

        private fun roadClassBonusMeters(highwayClass: String): Double =
            when (highwayClass) {
                "motorway", "trunk" -> -7.0
                "primary" -> -6.0
                "secondary" -> -4.5
                "tertiary" -> -2.5
                "motorway_link", "trunk_link", "primary_link", "secondary_link" -> -1.5
                else -> 0.0
            }

        internal fun matchBestRoadSegment(
            lat: Double,
            lng: Double,
            bearingDeg: Float?,
            ways: List<RoadWaySegment>,
            fallbackMph: Int,
            previousWayId: Long? = null,
            previousRoadName: String? = null,
            /** Parking lot outlines: inside one, away from any public road, there is no limit. */
            parkingAreas: List<List<Pair<Double, Double>>> = emptyList(),
            /** Report "off road" instead of null when no road at all is within reach. */
            offRoadWhenNoMatch: Boolean = false
        ): SpeedLimitResult? {
            val metersPerDegLat = 111_320.0
            val metersPerDegLng = (111_320.0 * kotlin.math.cos(Math.toRadians(lat))).coerceAtLeast(1.0)
            val validBearing = bearingDeg != null && bearingDeg.isFinite() && bearingDeg >= 0f

            var bestScore = Double.MAX_VALUE
            var bestResult: SpeedLimitResult? = null
            // Closest public road (not a service road), in metres.
            var nearestPublicRoadMeters = Double.MAX_VALUE
            val inherited = inheritedSpeedsByName(ways)

            for (way in ways) {
                val pts = way.points
                if (pts.size < 2) continue

                var closestDistMeters = Double.MAX_VALUE
                var closestMovingForward = true
                var closestHeadingDiff = 0.0
                var closestSeg = 0
                var closestT = 0.0

                for (i in 0 until pts.lastIndex) {
                    val (aLat, aLng) = pts[i]
                    val (bLat, bLng) = pts[i + 1]

                    // Quick bounding rejection (~80m)
                    val minLat = minOf(aLat, bLat) - 0.0008
                    val maxLat = maxOf(aLat, bLat) + 0.0008
                    val minLng = minOf(aLng, bLng) - 0.0009
                    val maxLng = maxOf(aLng, bLng) + 0.0009
                    if (lat < minLat || lat > maxLat || lng < minLng || lng > maxLng) continue

                    val ax = (aLng - lng) * metersPerDegLng
                    val ay = (aLat - lat) * metersPerDegLat
                    val bx = (bLng - lng) * metersPerDegLng
                    val by = (bLat - lat) * metersPerDegLat

                    val dx = bx - ax
                    val dy = by - ay
                    val lenSq = dx * dx + dy * dy
                    val t = if (lenSq > 1e-6) {
                        ((-ax * dx - ay * dy) / lenSq).coerceIn(0.0, 1.0)
                    } else {
                        0.0
                    }
                    val projX = ax + t * dx
                    val projY = ay + t * dy
                    val dist = kotlin.math.hypot(projX, projY)

                    if (dist < closestDistMeters) {
                        closestDistMeters = dist
                        closestSeg = i
                        closestT = t
                        if (validBearing && lenSq > 1e-4) {
                            val segBearing = ((Math.toDegrees(kotlin.math.atan2(dx, dy)) + 360.0) % 360.0)
                            val driverBearing = bearingDeg!!.toDouble() % 360.0
                            val fwdDiff = angularDiffDeg(driverBearing, segBearing)
                            val bwdDiff = angularDiffDeg(driverBearing, (segBearing + 180.0) % 360.0)
                            closestMovingForward = fwdDiff <= bwdDiff
                            closestHeadingDiff = minOf(fwdDiff, bwdDiff)
                        }
                    }
                }

                // Ignore roads farther than 42 meters from the GPS position
                if (closestDistMeters > 42.0) continue

                if (way.highwayClass == "service") {
                    // A parking aisle, driveway or drive-through: no posted limit. It only wins when
                    // it is clearly closer than any public road, so a driveway that meets the road
                    // being driven can't take over.
                    val headingPenalty = if (validBearing && closestHeadingDiff > 32.0) 14.0 else 0.0
                    val serviceScore = closestDistMeters + SERVICE_ROAD_PENALTY_METERS + headingPenalty +
                        if (previousWayId != null && way.wayId == previousWayId) -6.0 else 0.0
                    if (serviceScore < bestScore) {
                        bestScore = serviceScore
                        bestResult = offRoadResult(fallbackMph, way.name, way.wayId, "service")
                    }
                    continue
                }
                nearestPublicRoadMeters = minOf(nearestPublicRoadMeters, closestDistMeters)

                // A sign we've already passed on this way wins over the way's own tag. Signs only
                // count when we know which way the driver is heading.
                val passedSign = if (validBearing) {
                    lastPassedSign(way, closestSeg, closestT, closestMovingForward)
                } else {
                    null
                }
                val directionalSpeed = passedSign?.speedMph ?: if (closestMovingForward) {
                    way.forwardSpeedMph ?: way.maxSpeedMph ?: way.backwardSpeedMph
                } else {
                    way.backwardSpeedMph ?: way.maxSpeedMph ?: way.forwardSpeedMph
                } ?: inherited[way.wayId]
                // A posted limit far below what this kind of road ever has is a mapping mistake
                // (a side street's or parking lot's limit, or an advisory sign): treat it as missing.
                val plausibleSpeed = directionalSpeed?.takeIf { isPlausibleLimit(it, way.highwayClass) }
                val hasExplicitTag = plausibleSpeed != null
                val resolvedSpeed = plausibleSpeed ?: defaultMphForHighwayClass(way.highwayClass, fallbackMph)

                val headingPenalty = when {
                    !validBearing -> 0.0
                    closestHeadingDiff <= 32.0 -> 0.0
                    closestHeadingDiff <= 60.0 -> 14.0
                    else -> 36.0
                }
                // A posted limit makes a road a slightly better guess, but not by so much that a tagged
                // side street next to the road being driven can take over its limit.
                val tagBonus = if (hasExplicitTag) -3.0 else 2.0
                // Bigger roads only get their edge when the driver is clearly heading along them.
                // Stopped (no heading) or crossing over/under, a nearby highway must not win.
                val classBonus = if (validBearing && closestHeadingDiff <= 32.0) {
                    roadClassBonusMeters(way.highwayClass)
                } else {
                    0.0
                }
                // Stay on the road we were already on unless another one is clearly better, so GPS
                // drift near a highway or frontage road doesn't flip the limit.
                val continuityBonus = when {
                    previousWayId != null && way.wayId == previousWayId -> -6.0
                    previousRoadName != null && way.name != null &&
                        way.name.equals(previousRoadName, ignoreCase = true) -> -4.0
                    else -> 0.0
                }
                val totalScore = closestDistMeters + headingPenalty + tagBonus + classBonus + continuityBonus

                if (totalScore < bestScore) {
                    bestScore = totalScore
                    bestResult = SpeedLimitResult(
                        speedLimitMph = resolvedSpeed,
                        roadName = way.name,
                        fromRoadTag = hasExplicitTag,
                        wayId = way.wayId,
                        signIndex = passedSign?.pointIndex,
                        highwayClass = way.highwayClass,
                        forward = if (validBearing) closestMovingForward else null,
                        roadRef = way.ref
                    )
                }
            }

            // Inside a mapped parking lot and not right on a public road: the lot has no limit.
            if (nearestPublicRoadMeters > PARKING_LOT_ROAD_MARGIN_METERS &&
                parkingAreas.any { pointInPolygon(lat, lng, it) }
            ) {
                return offRoadResult(fallbackMph, null, bestResult?.takeIf { it.offRoad }?.wayId, "parking")
            }
            if (bestResult == null && offRoadWhenNoMatch) {
                // Road data is loaded here but no road is within reach: off road.
                return offRoadResult(fallbackMph, null, null, null)
            }
            return bestResult
        }

        /** Radius around the corridor centre for parking aisles, driveways and lot outlines. */
        private const val PARKING_FETCH_RADIUS_M = 600

        /** True when an Overpass "remark" reports that the query failed (timeout, out of memory). */
        internal fun isOverpassError(remark: String?): Boolean {
            if (remark.isNullOrBlank()) return false
            val r = remark.lowercase(Locale.US)
            return "error" in r || "timed out" in r || "timeout" in r || "out of memory" in r
        }

        /** Service roads score as if this many metres farther than they are. */
        private const val SERVICE_ROAD_PENALTY_METERS = 4.0
        /** Within this distance of a public road a point in a parking lot still counts as on that road. */
        private const val PARKING_LOT_ROAD_MARGIN_METERS = 10.0

        /** Estimated limit shown in parking lots and on parking aisles and driveways. */
        internal const val PARKING_LOT_ESTIMATE_MPH = 15

        private fun offRoadResult(fallbackMph: Int, name: String?, wayId: Long?, highwayClass: String?) =
            SpeedLimitResult(
                // A parking lot or service road gets a 15 mph estimate; nowhere near a road, no limit.
                speedLimitMph = if (highwayClass == null) fallbackMph else PARKING_LOT_ESTIMATE_MPH,
                roadName = name,
                fromRoadTag = false,
                wayId = wayId,
                highwayClass = highwayClass,
                offRoad = true
            )

        /** Ray-casting test; [polygon] is a closed ring of (lat, lng) points. */
        internal fun pointInPolygon(lat: Double, lng: Double, polygon: List<Pair<Double, Double>>): Boolean {
            var inside = false
            var j = polygon.lastIndex
            for (i in polygon.indices) {
                val (yi, xi) = polygon[i]
                val (yj, xj) = polygon[j]
                if ((yi > lat) != (yj > lat) && lng < (xj - xi) * (lat - yi) / (yj - yi) + xi) {
                    inside = !inside
                }
                j = i
            }
            return inside
        }

        /**
         * Limits for untagged ways borrowed from the same named road. OSM often tags only some
         * pieces of a road, so an untagged piece takes the limit of a tagged piece of the same
         * name and class that it joins end to end (following the chain a few pieces deep).
         */
        internal fun inheritedSpeedsByName(ways: List<RoadWaySegment>): Map<Long, Int> {
            val result = HashMap<Long, Int>()
            val groups = ways.filter { it.name != null && it.points.size >= 2 }
                .groupBy { it.name!!.trim().lowercase(Locale.US) + "|" + it.highwayClass }
            for (group in groups.values) {
                if (group.size < 2) continue
                val known = HashMap<Long, Int>()
                group.forEach { w -> ownSpeed(w)?.let { known[w.wayId] = it } }
                if (known.isEmpty() || known.size == group.size) continue
                for (round in 0 until 6) {
                    var changed = false
                    for (w in group) {
                        if (known.containsKey(w.wayId)) continue
                        val donor = group.firstOrNull { o ->
                            o.wayId != w.wayId && known.containsKey(o.wayId) && waysTouch(w, o)
                        } ?: continue
                        known[w.wayId] = known.getValue(donor.wayId)
                        result[w.wayId] = known.getValue(donor.wayId)
                        changed = true
                    }
                    if (!changed) break
                }
            }
            return result
        }

        private fun ownSpeed(w: RoadWaySegment): Int? =
            w.maxSpeedMph ?: if (w.forwardSpeedMph != null && w.forwardSpeedMph == w.backwardSpeedMph) w.forwardSpeedMph else null

        /** True when two ways share an end point (within about 25 m). */
        private fun waysTouch(a: RoadWaySegment, b: RoadWaySegment): Boolean {
            val ends = listOf(a.points.first(), a.points.last())
            val other = listOf(b.points.first(), b.points.last())
            return ends.any { e -> other.any { o -> GpsTelemetryManager.haversineMeters(e.first, e.second, o.first, o.second) < 25.0 } }
        }

        private fun angularDiffDeg(a: Double, b: Double): Double {
            val diff = kotlin.math.abs(a - b) % 360.0
            return if (diff > 180.0) 360.0 - diff else diff
        }
    }
}

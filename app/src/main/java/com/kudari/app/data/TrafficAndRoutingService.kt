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
import kotlinx.coroutines.sync.withLock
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

/**
 * 100% Keyless, Nearby-First Destination Search, Traffic Routing & Crowdsourced Road Data Backend:
 * - Strict-local multi-source destination search (Native Android Geocoder + Live OSM Overpass POI/brand
 *   lookup + Strictly-Bounded Photon + Strictly-Bounded Nominatim) sorted closest-first
 * - OSRM multi-alternative driving route computation + live crowdsourced incident corridor scoring
 * - Public crowdsourced road markers (speed limits live in the speedlimit package)
 */
open class TrafficAndRoutingService(
    private val appContext: Context? = null,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()
) {
    private val osmMarkersCache = ConcurrentHashMap<String, List<OsmRoadMarker>>()
    @Volatile private var osmMarkersRetryAt = 0L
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
    open fun searchDestinationsProgressive(
        query: String,
        nearLat: Double?,
        nearLng: Double?,
        fullSearch: Boolean,
        onArea: ((AreaSearch.Match) -> Unit)? = null,
        userLat: Double? = null,
        userLng: Double? = null,
        viewRadiusMeters: Double? = null
    ): Flow<List<DestinationSuggestion>> = channelFlow {
        val trimmed = query.trim()
        if (trimmed.length < 2) {
            send(emptyList())
            return@channelFlow
        }
        // [nearLat]/[nearLng] is the middle of the map on screen: places there are searched first and
        // the list runs outward from it. The distance on each row is still from the car when its
        // position is known ([userLat]/[userLng]).
        val searchRadius = viewRadiusMeters?.takeIf { it.isFinite() && it > 0.0 }?.coerceIn(5_000.0, 1_200_000.0)
        fun forDisplay(list: List<DestinationSuggestion>): List<DestinationSuggestion> =
            if (userLat == null || userLng == null) list else list.map {
                it.copy(distanceMeters = GpsTelemetryManager.haversineMeters(userLat, userLng, it.lat, it.lng))
            }
        val cellKey = if (nearLat != null && nearLng != null) {
            String.format(Locale.US, "%.2f_%.2f", nearLat, nearLng)
        } else {
            "none"
        }
        val radiusKey = searchRadius?.let { kotlin.math.round(kotlin.math.log2(it)).toInt() } ?: 0
        val cacheKey = "${trimmed.lowercase(Locale.US)}|$cellKey|$radiusKey|$fullSearch"
        // "gas station", "food", "coffee near me": a type of place, whatever its name, closest first.
        val kind = GeneralSearch.of(trimmed)
        if (kind != null && nearLat != null && nearLng != null) {
            val cached = synchronized(searchCache) { searchCache[cacheKey] }.orEmpty()
            val found = searchByKind(kind, nearLat, nearLng, fullSearch, cached) { send(forDisplay(it.take(8))) }
            if (found.places.isNotEmpty()) {
                if (found.complete) synchronized(searchCache) { searchCache[cacheKey] = found.places }
                send(forDisplay(found.places.take(8)))
                return@channelFlow
            }
            // Nothing of that type for miles: fall through to a search by name, farther out.
        }
        // Places already on the map (tiles and live lookup) answer instantly and can't be
        // missed by the online services.
        val onMap = LocalPlaceIndex.search(trimmed, nearLat, nearLng)
        synchronized(searchCache) { searchCache[cacheKey] }?.let {
            val area = areaForQuery[cacheKey]
            if (area != null) {
                // Already ordered with the named town's places first.
                onArea?.invoke(area)
                send(forDisplay(it))
            } else {
                send(forDisplay(deduplicateAndSortByDistance(onMap + it, nearLat, nearLng).take(8)))
            }
            return@channelFlow
        }

        val collected = java.util.Collections.synchronizedList(mutableListOf<DestinationSuggestion>())
        // Results searched around a town the driver named ("heb georgetown"): these come first.
        val areaCollected = java.util.Collections.synchronizedList(mutableListOf<DestinationSuggestion>())
        val areaMatch = java.util.concurrent.atomic.AtomicReference<AreaSearch.Match?>(null)
        val emitLock = kotlinx.coroutines.sync.Mutex()

        val areaReported = java.util.concurrent.atomic.AtomicBoolean(false)

        fun rankedInArea(): List<DestinationSuggestion> {
            val m = areaMatch.get() ?: return emptyList()
            val areaKind = GeneralSearch.of(m.place)
            val raw = synchronized(areaCollected) { areaCollected.toList() }
            return AreaSearch.rankInArea(
                if (areaKind != null) GeneralSearch.closestFirst(areaKind, raw, m.area.lat, m.area.lng) else raw,
                m.area,
                listOf(m.place, m.placeLabel).distinct(),
                nearLat,
                nearLng,
                anyName = areaKind != null
            )
        }

        fun combined(): List<DestinationSuggestion> {
            val general = deduplicateAndSortByDistance(synchronized(collected) { collected.toList() }, nearLat, nearLng)
            val inArea = rankedInArea()
            // "gas in georgetown": only that type of place, not everything with those words in its name.
            if (inArea.isNotEmpty() && areaMatch.get()?.let { GeneralSearch.of(it.place) } != null) return inArea.take(8)
            return if (inArea.isEmpty()) general.take(8) else dedupeInOrder(inArea + general).take(8)
        }

        suspend fun publish(batch: List<DestinationSuggestion>, inArea: Boolean = false) {
            if (batch.isEmpty()) return
            emitLock.lock()
            try {
                if (inArea) areaCollected.addAll(batch) else collected.addAll(batch)
                // Say "H-E-B near Georgetown" only once something was actually found there.
                val m = areaMatch.get()
                if (inArea && m != null && rankedInArea().isNotEmpty() && areaReported.compareAndSet(false, true)) {
                    areaForQuery[cacheKey] = m
                    onArea?.invoke(m)
                }
                send(forDisplay(combined()))
            } finally {
                emitLock.unlock()
            }
        }

        publish(onMap)

        // A likely typo ("mcdonnalds") is searched as typed and as corrected ("McDonald's"),
        // since the online services only find exact spellings.
        val corrected = FuzzyPlaceMatcher.correction(trimmed, LocalPlaceIndex.knownNames(nearLat, nearLng))
        val queries = listOfNotNull(trimmed, corrected, FuzzyPlaceMatcher.canonicalBrand(trimmed)).distinct()
        if (corrected != null) publish(LocalPlaceIndex.search(corrected, nearLat, nearLng))

        coroutineScope {
            // "heb georgetown": find Georgetown first, then look for H-E-B around it.
            if (trimmed.contains(' ') || trimmed.contains(',')) {
                // A name the driver may have typed whole ("olive garden") is only split at "in",
                // "near" or a comma, so "garden" is never taken for a town.
                val wholeIsAPlace = onMap.any { AreaSearch.matchTier(trimmed, it.shortName) == 0 } ||
                    FuzzyPlaceMatcher.COMMON_BRANDS.any {
                        LocalPlaceIndex.normalize(it).startsWith(LocalPlaceIndex.normalize(trimmed))
                    }
                launch {
                    val match = withTimeoutOrNull(3500L) {
                        searchIoScope.async {
                            runCatching { resolveAreaQuery(trimmed, nearLat, nearLng, wholeIsAPlace) }.getOrNull()
                        }.await()
                    } ?: return@launch
                    areaMatch.set(match)
                    searchAroundArea(match, fullSearch) { batch -> publish(batch, inArea = true) }
                }
            }
            for (q in queries) {
                if (nearLat != null && nearLng != null) {
                    launch {
                        publish(boundedLookup(2500L) {
                            queryAndroidGeocoder(
                                query = q,
                                nearLat = nearLat,
                                nearLng = nearLng,
                                localCity = localityCache[cellKey]?.ifBlank { null },
                                bounded = true,
                                radiusMeters = searchRadius
                            )
                        })
                    }
                    // The same lookup with no box, so a town or place far from the map ("el paso
                    // texas" while looking at Georgetown) is still found if the online services
                    // don't answer. Nearer results still sort first.
                    launch {
                        publish(boundedLookup(2500L) {
                            queryAndroidGeocoder(
                                query = q,
                                nearLat = nearLat,
                                nearLng = nearLng,
                                localCity = null,
                                bounded = true,
                                anywhere = true
                            )
                        })
                    }
                }
                // Nearby and wider Photon run side by side instead of one after the other, so a
                // place just outside the local box doesn't wait on the first answer.
                launch { publish(boundedLookup(3000L) { queryPhoton(q, nearLat, nearLng, bounded = nearLat != null, radiusMeters = searchRadius) }) }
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

        val final = combined()
        if (final.isNotEmpty()) synchronized(searchCache) { searchCache[cacheKey] = final }
        send(forDisplay(final))
    }

    /** The town found for a recent "place + town" query, so a cached answer still shows it. */
    private val areaForQuery = ConcurrentHashMap<String, AreaSearch.Match>()

    /** Towns already looked up, by typed name and the driver's rough position. */
    private val areaCache = ConcurrentHashMap<String, AreaSearch.Area>()
    private val areaMisses = ConcurrentHashMap<String, Long>()

    /**
     * Reads [query] as "place + town" ("heb georgetown", "taco bell in round rock") when its last
     * words name a real town or area, nearest to the driver when several share the name.
     * Null when no reading names a town.
     */
    private suspend fun resolveAreaQuery(
        query: String,
        nearLat: Double?,
        nearLng: Double?,
        explicitOnly: Boolean
    ): AreaSearch.Match? {
        for (split in AreaSearch.splits(query).take(4)) {
            if (explicitOnly && !split.explicit) continue
            val area = lookUpArea(split.area, nearLat, nearLng, split.explicit) ?: continue
            val place = split.place
            val label = GeneralSearch.of(place)?.label
                ?: FuzzyPlaceMatcher.canonicalBrand(place)
                ?: FuzzyPlaceMatcher.correction(place, LocalPlaceIndex.knownNames(area.lat, area.lng))
                ?: place
            return AreaSearch.Match(place = place, placeLabel = label, area = area)
        }
        return null
    }

    private suspend fun lookUpArea(name: String, nearLat: Double?, nearLng: Double?, explicit: Boolean): AreaSearch.Area? {
        val cell = if (nearLat != null && nearLng != null) {
            String.format(Locale.US, "%.0f_%.0f", nearLat * 2, nearLng * 2)
        } else {
            "none"
        }
        val key = "${LocalPlaceIndex.normalize(name)}|$cell"
        areaCache[key]?.let { return it }
        if (System.currentTimeMillis() < (areaMisses[key] ?: 0L)) return null
        // A town the driver didn't mark with "in" or a comma must be within a few hours' drive,
        // so a word like "garden" in "olive garden" doesn't send the search across the country.
        val maxMeters = if (explicit || nearLat == null) Double.MAX_VALUE else 400_000.0
        val found = findTownWithPhoton(name, nearLat, nearLng, maxMeters)
            ?: findTownWithGeocoder(name, nearLat, nearLng, maxMeters)
        if (found != null) {
            areaCache[key] = found
        } else {
            areaMisses[key] = System.currentTimeMillis() + 10 * 60_000L
        }
        return found
    }

    private val townValues = setOf(
        "city", "town", "village", "hamlet", "suburb", "neighbourhood", "quarter", "borough", "locality", "municipality"
    )

    private fun findTownWithPhoton(name: String, nearLat: Double?, nearLng: Double?, maxMeters: Double): AreaSearch.Area? {
        return try {
            val url = buildString {
                append("https://photon.komoot.io/api/?q=")
                append(URLEncoder.encode(name, "UTF-8"))
                append("&limit=8&lang=en&osm_tag=place")
                if (nearLat != null && nearLng != null) {
                    append(String.format(Locale.US, "&lat=%.5f&lon=%.5f&location_bias_scale=0.5", nearLat, nearLng))
                }
            }
            val request = Request.Builder().url(url).header("User-Agent", AppIdentity.USER_AGENT).build()
            searchClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val features = JSONObject(response.body?.string().orEmpty()).optJSONArray("features") ?: return null
                var best: AreaSearch.Area? = null
                var bestMeters = Double.MAX_VALUE
                for (i in 0 until features.length()) {
                    val feat = features.optJSONObject(i) ?: continue
                    val props = feat.optJSONObject("properties") ?: continue
                    if (props.optString("osm_key") != "place" || props.optString("osm_value") !in townValues) continue
                    val townName = props.optString("name").trim()
                    if (!AreaSearch.areaNameMatches(name, townName)) continue
                    val coords = feat.optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
                    if (coords.length() < 2) continue
                    val lng = coords.optDouble(0)
                    val lat = coords.optDouble(1)
                    val meters = if (nearLat != null && nearLng != null) {
                        GpsTelemetryManager.haversineMeters(nearLat, nearLng, lat, lng)
                    } else {
                        i.toDouble()
                    }
                    if (meters > maxMeters) continue
                    if (meters < bestMeters) {
                        bestMeters = meters
                        best = AreaSearch.Area(townName, lat, lng)
                    }
                }
                best
            }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.d("TrafficRouting", "Town lookup skipped: ${e.message}")
            null
        }
    }

    private suspend fun findTownWithGeocoder(name: String, nearLat: Double?, nearLng: Double?, maxMeters: Double): AreaSearch.Area? {
        val ctx = appContext ?: return null
        if (!Geocoder.isPresent()) return null
        return runCatching {
            val geocoder = Geocoder(ctx, Locale.getDefault())
            val state = if (nearLat != null && nearLng != null) {
                resolveLocalLocality(nearLat, nearLng)?.substringAfter(", ", "")?.ifBlank { null }
            } else {
                null
            }
            val addresses = if (nearLat != null && nearLng != null) {
                forwardGeocodeCompat(
                    geocoder,
                    listOfNotNull(name, state).joinToString(", "),
                    5,
                    (nearLat - 4.0).coerceIn(-85.0, 85.0),
                    (nearLng - 5.0).coerceIn(-180.0, 180.0),
                    (nearLat + 4.0).coerceIn(-85.0, 85.0),
                    (nearLng + 5.0).coerceIn(-180.0, 180.0)
                )
            } else {
                forwardGeocodeCompat(geocoder, name, 5, -85.0, -180.0, 85.0, 180.0)
            }
            addresses.asSequence()
                .filter { it.hasLatitude() && it.hasLongitude() }
                .mapNotNull { a ->
                    val town = listOfNotNull(a.locality, a.subLocality, a.featureName)
                        .firstOrNull { AreaSearch.areaNameMatches(name, it) } ?: return@mapNotNull null
                    // A street called "Georgetown St" is not the town of Georgetown.
                    if (!a.thoroughfare.isNullOrBlank() && a.locality?.let { AreaSearch.areaNameMatches(name, it) } != true) {
                        return@mapNotNull null
                    }
                    val meters = if (nearLat != null && nearLng != null) {
                        GpsTelemetryManager.haversineMeters(nearLat, nearLng, a.latitude, a.longitude)
                    } else {
                        0.0
                    }
                    if (meters > maxMeters) null else Triple(town, a, meters)
                }
                .minByOrNull { it.third }
                ?.let { (town, a, _) -> AreaSearch.Area(town, a.latitude, a.longitude) }
        }.getOrNull()
    }

    /**
     * Looks for [match]'s place around its town with every source, as typed and in its usual
     * spelling ("heb" and "H-E-B"), and hands each batch to [publish].
     */
    private suspend fun searchAroundArea(
        match: AreaSearch.Match,
        fullSearch: Boolean,
        publish: suspend (List<DestinationSuggestion>) -> Unit
    ) {
        GeneralSearch.of(match.place)?.let { kind ->
            searchByKind(kind, match.area.lat, match.area.lng, fullSearch) { publish(it) }
            return
        }
        coroutineScope {
            val lat = match.area.lat
            val lng = match.area.lng
            val radius = AreaSearch.AREA_RADIUS_METERS
            val placeQueries = listOf(match.place, match.placeLabel).distinct()
            for (q in placeQueries) publish(LocalPlaceIndex.search(q, lat, lng, maxMeters = radius, limit = 8))
            for (q in placeQueries) {
                launch {
                    publish(boundedLookup(2500L) {
                        queryAndroidGeocoder(q, lat, lng, localCity = match.area.name, bounded = true)
                    })
                }
                launch { publish(boundedLookup(3000L) { queryPhoton(q, lat, lng, bounded = true) }) }
                if (fullSearch) {
                    launch { publish(boundedLookup(4000L) { queryNominatim(q, lat, lng, bounded = true) }) }
                }
            }
            // Live OpenStreetMap by name and brand: the most reliable source for chains in a town.
            if (LocalPlaceIndex.normalize(match.place).length >= 3) {
                launch {
                    if (!fullSearch) delay(700L)
                    publish(boundedLookup(4500L) { queryOverpassNearbyPlaces(match.place, lat, lng) })
                }
            }
            Unit
        }
    }

    /** What [searchByKind] found. [complete] is false when an online source didn't answer. */
    private class KindResult(val places: List<DestinationSuggestion>, val complete: Boolean)

    /**
     * Finds places of [kind] around a point by what they are, not by name: the ones already seen on
     * the map at once, then Photon's nearest of that type, then live OpenStreetMap in growing
     * circles. [onUpdate] gets the whole list so far, closest first, each time it grows.
     */
    private suspend fun searchByKind(
        kind: GeneralSearch.Kind,
        lat: Double,
        lng: Double,
        fullSearch: Boolean,
        known: List<DestinationSuggestion> = emptyList(),
        onUpdate: suspend (List<DestinationSuggestion>) -> Unit
    ): KindResult {
        val lock = kotlinx.coroutines.sync.Mutex()
        var places = emptyList<DestinationSuggestion>()
        val complete = java.util.concurrent.atomic.AtomicBoolean(known.isNotEmpty())

        suspend fun add(batch: List<DestinationSuggestion>) {
            if (batch.isEmpty()) return
            lock.lock()
            try {
                places = GeneralSearch.closestFirst(kind, places + batch, lat, lng)
                onUpdate(places)
            } finally {
                lock.unlock()
            }
        }

        add(LocalPlaceIndex.searchKind(kind, lat, lng) + known)
        // Asked a moment ago around here: no need to ask the servers again.
        if (known.isNotEmpty()) return KindResult(places, complete = true)

        coroutineScope {
            if (GeneralSearch.photonTags(kind).isNotEmpty()) {
                launch { add(boundedLookup(3000L) { queryPhotonKind(kind, lat, lng) }) }
            }
            launch {
                if (!fullSearch) {
                    // Still typing: give the quick sources a moment, and leave the slow one alone
                    // when they already filled the list.
                    delay(900L)
                    if (lock.withLock { places.size } >= GeneralSearch.ENOUGH) return@launch
                }
                for (radius in GeneralSearch.RADII_METERS) {
                    val answered = java.util.concurrent.atomic.AtomicBoolean(false)
                    val batch = boundedLookup(9000L) {
                        queryOverpassKind(kind, lat, lng, radius)?.also { answered.set(true) }.orEmpty()
                    }
                    add(batch)
                    if (!answered.get()) return@launch
                    if (batch.size >= GeneralSearch.ENOUGH) break
                }
                complete.set(true)
            }
        }
        return KindResult(places, complete.get())
    }

    /** Places of [kind] within [radiusMeters] from live OpenStreetMap, or null when no server answered. */
    private fun queryOverpassKind(
        kind: GeneralSearch.Kind,
        lat: Double,
        lng: Double,
        radiusMeters: Int
    ): List<DestinationSuggestion>? {
        return try {
            overpassCall(searchClient, GeneralSearch.overpassQuery(kind, lat, lng, radiusMeters)) { response ->
                if (!response.isSuccessful) return null
                val root = JSONObject(response.body?.string().orEmpty())
                if (isOverpassError(root.optString("remark"))) return null
                parseOverpassPlaces(root, lat, lng, unnamed = kind.label)
            }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.d("TrafficRouting", "Overpass ${kind.label} search skipped: ${e.message}")
            null
        }
    }

    /** The places of [kind] nearest to a point, from Photon's lookup by OpenStreetMap tag. */
    private fun queryPhotonKind(kind: GeneralSearch.Kind, lat: Double, lng: Double): List<DestinationSuggestion> {
        return try {
            val url = buildString {
                append(String.format(Locale.US, "https://photon.komoot.io/reverse?lat=%.5f&lon=%.5f&radius=25&limit=15&lang=en", lat, lng))
                for (tag in GeneralSearch.photonTags(kind)) append("&osm_tag=").append(URLEncoder.encode(tag, "UTF-8"))
            }
            val request = Request.Builder().url(url).header("User-Agent", AppIdentity.USER_AGENT).build()
            searchClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return emptyList()
                parsePhotonPlaces(JSONObject(response.body?.string().orEmpty()), lat, lng, unnamed = kind.label)
            }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.d("TrafficRouting", "Photon ${kind.label} search skipped: ${e.message}")
            emptyList()
        }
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

        return dedupeInOrder(withDist)
    }

    /** Drops repeats of the same spot, keeping the first one (with the best name of the two). */
    private fun dedupeInOrder(items: List<DestinationSuggestion>): List<DestinationSuggestion> {
        val unique = mutableListOf<DestinationSuggestion>()
        for (item in items) {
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
        bounded: Boolean,
        radiusMeters: Double? = null,
        /** Search the whole world (still nearest first): finds "el paso texas" from Georgetown. */
        anywhere: Boolean = false
    ): List<DestinationSuggestion> {
        val ctx = appContext ?: return emptyList()
        if (!Geocoder.isPresent()) return emptyList()

        return try {
            val geocoder = Geocoder(ctx, Locale.getDefault())
            // The box covers at least the part of the map on screen.
            val viewLat = (radiusMeters ?: 0.0) / 111_320.0
            val viewLng = (radiusMeters ?: 0.0) / (111_320.0 * kotlin.math.cos(Math.toRadians(nearLat))).coerceAtLeast(1.0)
            val dLat = (if (bounded) 0.25 else 1.5).coerceAtLeast(viewLat).coerceAtMost(12.0)
            val dLng = (if (bounded) 0.30 else 2.0).coerceAtLeast(viewLng).coerceAtMost(15.0)
            val maxBoundedMeters = maxOf(65_000.0, (radiusMeters ?: 0.0) * 1.2)
            val lowerLat = if (anywhere) -85.0 else (nearLat - dLat).coerceIn(-85.0, 85.0)
            val lowerLng = if (anywhere) -180.0 else (nearLng - dLng).coerceIn(-180.0, 180.0)
            val upperLat = if (anywhere) 85.0 else (nearLat + dLat).coerceIn(-85.0, 85.0)
            val upperLng = if (anywhere) 180.0 else (nearLng + dLng).coerceIn(-180.0, 180.0)

            val allAddresses = mutableListOf<Address>()
            allAddresses.addAll(
                forwardGeocodeCompat(geocoder, query, 8, lowerLat, lowerLng, upperLat, upperLng)
            )

            // Also try "$query, $localCity" when query doesn't specify a city/zip to boost local POIs
            if (!anywhere && !localCity.isNullOrBlank() &&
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
                if (bounded && !anywhere && dist > maxBoundedMeters) return@mapNotNull null

                val fullLine = (0..addr.maxAddressLineIndex)
                    .mapNotNull { idx -> addr.getAddressLine(idx)?.takeIf { it.isNotBlank() } }
                    .joinToString(", ")
                val feature = addr.featureName?.takeIf {
                    it.isNotBlank() && it != addr.subThoroughfare &&
                        // "B310" from "15609 Ronald Reagan Blvd B310" is the suite, not a name.
                        !SearchResultNaming.isUnitNumber(it, fullLine.ifBlank { null })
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
                // A search the geocoder can't place ("liberty walk japan, Georgetown, TX") comes
                // back as the town itself; that isn't what was asked for unless the town was typed.
                val townOnly = addr.thoroughfare.isNullOrBlank() && addr.subThoroughfare.isNullOrBlank() &&
                    listOfNotNull(addr.locality, addr.subAdminArea, addr.adminArea, addr.countryName)
                        .any { it.equals(shortName, ignoreCase = true) }
                if (townOnly && !SearchResultNaming.queryNames(query, shortName)) return@mapNotNull null
                val displayName = fullLine.ifBlank {
                    listOfNotNull(streetLine.takeIf { it.isNotBlank() }, addr.locality, addr.adminArea)
                        .joinToString(", ")
                        .ifBlank { shortName }
                }
                // A business search often comes back as just the street address; title it
                // with the place the driver searched for and keep the address underneath.
                val guessed = if (SearchResultNaming.isAddressOnly(shortName, displayName)) {
                    SearchResultNaming.nameFromQuery(query, displayName)
                } else {
                    null
                }
                DestinationSuggestion(
                    displayName = displayName,
                    shortName = guessed ?: shortName,
                    lat = lat,
                    lng = lng,
                    distanceMeters = dist,
                    nameGuessed = guessed != null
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
            val safePattern = OverpassNamePattern.of(query) ?: return emptyList()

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
                parseOverpassPlaces(root, nearLat, nearLng)
            }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.d("TrafficRouting", "Overpass nearby search skipped: ${e.message}")
            emptyList()
        }
    }

    /**
     * Reads the places in an Overpass answer. Ones with no name are called [unnamed], or left out
     * when that is null.
     */
    private fun parseOverpassPlaces(
        root: JSONObject,
        nearLat: Double,
        nearLng: Double,
        unnamed: String? = null
    ): List<DestinationSuggestion> {
        val elements = root.optJSONArray("elements") ?: return emptyList()
        val results = mutableListOf<DestinationSuggestion>()
        for (i in 0 until elements.length()) {
            val el = elements.optJSONObject(i) ?: continue
            val tags = el.optJSONObject("tags") ?: continue
            val center = el.optJSONObject("center")
            val lat = if (el.has("lat")) el.optDouble("lat") else center?.optDouble("lat") ?: continue
            val lng = if (el.has("lon")) el.optDouble("lon") else center?.optDouble("lon") ?: continue
            val name = tags.optString("name").ifBlank { tags.optString("brand") }
                .ifBlank { if (unnamed != null) tags.optString("operator") else "" }
                .ifBlank { unnamed.orEmpty() }
                .trim()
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
        return results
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
        bounded: Boolean,
        radiusMeters: Double? = null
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
                        // At least the part of the map on screen.
                        val viewLat = (radiusMeters ?: 0.0) / 111_320.0
                        val viewLng = (radiusMeters ?: 0.0) / (111_320.0 * kotlin.math.cos(Math.toRadians(nearLat))).coerceAtLeast(1.0)
                        val halfLat = 0.35.coerceAtLeast(viewLat).coerceAtMost(12.0)
                        val halfLng = 0.45.coerceAtLeast(viewLng).coerceAtMost(15.0)
                        val minLon = (nearLng - halfLng).coerceIn(-180.0, 180.0)
                        val maxLon = (nearLng + halfLng).coerceIn(-180.0, 180.0)
                        val minLat = (nearLat - halfLat).coerceIn(-85.0, 85.0)
                        val maxLat = (nearLat + halfLat).coerceIn(-85.0, 85.0)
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
                parsePhotonPlaces(root, nearLat, nearLng)
            }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.d("TrafficRouting", "Photon search skipped: ${e.message}")
            emptyList()
        }
    }

    /** Reads the places in a Photon answer. Ones with no name are called [unnamed] when given, else by their address. */
    private fun parsePhotonPlaces(
        root: JSONObject,
        nearLat: Double?,
        nearLng: Double?,
        unnamed: String? = null
    ): List<DestinationSuggestion> {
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
                unnamed != null -> unnamed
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
        return results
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
    open suspend fun fetchBestRoutes(
        originLat: Double,
        originLng: Double,
        destLat: Double,
        destLng: Double,
        activeReports: List<RoadReport> = emptyList(),
        viaPoints: List<GeoPointData> = emptyList(),
        avoidTolls: Boolean = false,
        liveIncidents: List<OsmRoadMarker> = emptyList(),
        liveTrafficTime: (suspend (slot: Int, points: List<GeoPointData>, freeFlowSeconds: Long) -> LiveTrafficTime?)? = null,
        originHeading: Int? = null
    ): Result<List<RouteOption>> =
        routing.fetchBestRoutes(
            originLat, originLng, destLat, destLng, activeReports, viaPoints, avoidTolls,
            liveIncidents, liveTrafficTime, originHeading
        )

    /**
     * Pulls public crowdsourced OpenStreetMap Overpass markers around the driver:
     * speed cameras, road construction/closures, road hazards, and police enforcement zones.
     */
    open suspend fun fetchNearbyOsmMarkers(lat: Double, lng: Double): Result<List<OsmRoadMarker>> =
        withContext(Dispatchers.IO) {
            // One answer per grid cell, asked for around the cell's centre: it covers the whole cell
            // and at least 3 km past its edges, so driving through needs a new one only every 2 km.
            val cellLat = kotlin.math.floor(lat / MARKER_CELL_DEG)
            val cellLng = kotlin.math.floor(lng / MARKER_CELL_DEG)
            val cellKey = "${cellLat.toLong()}_${cellLng.toLong()}"
            val cLat = (cellLat + 0.5) * MARKER_CELL_DEG
            val cLng = (cellLng + 0.5) * MARKER_CELL_DEG
            osmMarkersCache[cellKey]?.let { return@withContext Result.success(it) }
            // After a failure, wait before asking Overpass again: retrying on every GPS fix used up
            // the phone's Overpass allowance and starved the speed limit road data.
            if (System.currentTimeMillis() < osmMarkersRetryAt) {
                return@withContext Result.failure(Exception("Overpass resting after a failure"))
            }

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
                    cLat, cLng, cLat, cLng, cLat, cLng, cLat, cLng, cLat, cLng
                )
                val encoded = URLEncoder.encode(query, "UTF-8")
                val request = Request.Builder()
                    .url("https://overpass-api.de/api/interpreter?data=$encoded")
                    .header("User-Agent", AppIdentity.USER_AGENT)
                    .build()

                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        osmMarkersRetryAt = System.currentTimeMillis() + OSM_MARKERS_RETRY_MS
                        return@withContext Result.failure(Exception("Overpass HTTP ${response.code}"))
                    }
                    val root = JSONObject(response.body?.string().orEmpty())
                    // A busy server can answer "OK" with a failed query inside. Kept as it is, that
                    // would mean no cameras or hazards here until the app restarts.
                    if (isOverpassError(root.optString("remark"))) {
                        osmMarkersRetryAt = System.currentTimeMillis() + OSM_MARKERS_RETRY_MS
                        return@withContext Result.failure(Exception("Overpass query failed"))
                    }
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
                osmMarkersRetryAt = System.currentTimeMillis() + OSM_MARKERS_RETRY_MS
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

    open suspend fun fetchNearbyMapPois(lat: Double, lng: Double): Result<List<MapPoiItem>> =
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
                    if (isOverpassError(root.optString("remark"))) {
                        poiRetryAfterMs = System.currentTimeMillis() + POI_RETRY_DELAY_MS
                        return@withContext Result.failure(Exception("Overpass POI query failed"))
                    }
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

    companion object {
        private const val POI_RETRY_DELAY_MS = 45_000L
        /** Size of the grid cells places are fetched in: about 3.3 km north to south. */
        internal const val POI_CELL_DEG = 0.03
        /** Size of the grid cells cameras and hazards are fetched in: about 2.2 km north to south. */
        private const val MARKER_CELL_DEG = 0.02
        internal val OVERPASS_MIRRORS = listOf(
            "https://overpass-api.de/api/interpreter",
            "https://maps.mail.ru/osm/tools/overpass/api/interpreter",
            "https://overpass.kumi.systems/api/interpreter",
            "https://overpass.private.coffee/api/interpreter"
        )
        /** True when an Overpass "remark" reports that the query failed (timeout, out of memory). */
        /** Wait this long after a failed camera and hazard lookup before trying Overpass again. */
        const val OSM_MARKERS_RETRY_MS = 2 * 60 * 1000L

        internal fun isOverpassError(remark: String?): Boolean {
            if (remark.isNullOrBlank()) return false
            val r = remark.lowercase(Locale.US)
            return "error" in r || "timed out" in r || "timeout" in r || "out of memory" in r
        }

    }
}

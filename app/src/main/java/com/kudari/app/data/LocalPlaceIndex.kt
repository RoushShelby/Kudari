package com.kudari.app.data

import com.kudari.app.model.DestinationSuggestion
import com.kudari.app.model.MapPoiItem
import com.kudari.app.model.NearbyAlerts
import java.text.Normalizer
import java.util.Locale

/**
 * Places the app has already seen: the ones read from the map tiles and the live OpenStreetMap
 * lookup around the driver. Search checks these first, so a place that shows on the map (and
 * can be tapped) also turns up when you type its name, even if the online search services miss
 * it or rank it below farther branches.
 */
object LocalPlaceIndex {
    private const val MAX_PLACES = 4000

    private data class Entry(val poi: MapPoiItem, val key: String)

    private val entries = LinkedHashMap<String, Entry>(256, 0.75f, true)

    /** Adds or refreshes places. Oldest ones fall out past [MAX_PLACES]. */
    fun remember(places: Collection<MapPoiItem>) {
        if (places.isEmpty()) return
        synchronized(entries) {
            for (p in places) {
                val id = "${normalize(p.name)}_${(p.lat * 2000).toLong()}_${(p.lng * 2000).toLong()}"
                entries[id] = Entry(p, normalize(p.name))
            }
            while (entries.size > MAX_PLACES) {
                val first = entries.keys.iterator().next()
                entries.remove(first)
            }
        }
    }

    fun clear() = synchronized(entries) { entries.clear() }

    /**
     * Places whose name matches [query] (ignoring case, accents, apostrophes and spacing, so
     * "mcdonalds" finds "McDonald's"), within [maxMeters] of the driver, nearest first.
     */
    fun search(
        query: String,
        nearLat: Double?,
        nearLng: Double?,
        maxMeters: Double = 40_000.0,
        limit: Int = 6
    ): List<DestinationSuggestion> {
        val q = normalize(query)
        if (q.length < 2) return emptyList()
        val snapshot = synchronized(entries) { entries.values.toList() }
        return snapshot.asSequence()
            .filter { it.key.contains(q) }
            .map { e ->
                val d = if (nearLat != null && nearLng != null) {
                    NearbyAlerts.distanceMeters(nearLat, nearLng, e.poi.lat, e.poi.lng)
                } else {
                    null
                }
                e to d
            }
            .filter { (_, d) -> d == null || d <= maxMeters }
            .sortedWith(compareBy({ if (it.first.key.startsWith(q)) 0 else 1 }, { it.second ?: Double.MAX_VALUE }))
            .take(limit)
            .map { (e, d) ->
                DestinationSuggestion(
                    displayName = "${e.poi.name} · ${e.poi.category.displayName}",
                    shortName = e.poi.name,
                    lat = e.poi.lat,
                    lng = e.poi.lng,
                    distanceMeters = d,
                    category = e.poi.category.displayName
                )
            }
            .toList()
    }

    /** Lowercase letters and digits only, accents removed: "McDonald's" -> "mcdonalds". */
    fun normalize(s: String): String {
        val decomposed = Normalizer.normalize(s, Normalizer.Form.NFD)
        val sb = StringBuilder(decomposed.length)
        for (ch in decomposed.lowercase(Locale.US)) {
            if (ch.isLetterOrDigit() && Character.getType(ch) != Character.NON_SPACING_MARK.toInt()) sb.append(ch)
        }
        return sb.toString()
    }
}

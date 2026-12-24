package com.kudari.app.data

import com.kudari.app.model.DestinationSuggestion
import com.kudari.app.model.MapPoiItem
import com.kudari.app.model.NearbyAlerts
import com.kudari.app.model.PoiCategory
import java.io.File
import java.text.Normalizer
import java.util.Locale

/**
 * Places the app has already seen: the ones read from the map tiles and the live OpenStreetMap
 * lookup around the driver. Search checks these first, so a place that shows on the map (and
 * can be tapped) also turns up when you type its name, even if the online search services miss
 * it or rank it below farther branches.
 *
 * The index is kept on the phone between launches ([load] / [save]), so places near home are found
 * instantly, offline, and before any network search answers. Matching forgives typos (see
 * [FuzzyPlaceMatcher]).
 */
object LocalPlaceIndex {
    private const val MAX_PLACES = 6000

    private data class Entry(val poi: MapPoiItem, val key: String)

    private val entries = LinkedHashMap<String, Entry>(256, 0.75f, true)
    @Volatile private var dirty = false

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
            dirty = true
        }
    }

    fun clear() = synchronized(entries) {
        entries.clear()
        dirty = true
    }

    /** Distinct place names seen near [nearLat],[nearLng] (or anywhere), for typo correction. */
    fun knownNames(nearLat: Double? = null, nearLng: Double? = null, maxMeters: Double = 60_000.0): List<String> {
        val snapshot = synchronized(entries) { entries.values.toList() }
        return snapshot.asSequence()
            .filter { e ->
                nearLat == null || nearLng == null ||
                    NearbyAlerts.distanceMeters(nearLat, nearLng, e.poi.lat, e.poi.lng) <= maxMeters
            }
            .map { it.poi.name }
            .distinct()
            .toList()
    }

    /**
     * Places whose name matches [query] (ignoring case, accents, apostrophes and spacing, so
     * "mcdonalds" finds "McDonald's", and forgiving small typos such as "mcdonnalds"), within
     * [maxMeters] of the driver. Exact and prefix matches come first, then nearest.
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
        val scored = snapshot.asSequence()
            .map { e -> e to FuzzyPlaceMatcher.score(q, e.key) }
            .filter { it.second > 0.0 }
            .map { (e, s) ->
                val d = if (nearLat != null && nearLng != null) {
                    NearbyAlerts.distanceMeters(nearLat, nearLng, e.poi.lat, e.poi.lng)
                } else {
                    null
                }
                Triple(e, s, d)
            }
            .filter { (_, _, d) -> d == null || d <= maxMeters }
            .toList()
        // Typo matches only fill in when nothing matched as typed.
        val exactish = scored.filter { it.second >= 0.85 }
        val pool = exactish.ifEmpty { scored }
        return pool
            .sortedWith(compareBy({ -it.second }, { it.third ?: Double.MAX_VALUE }))
            .take(limit)
            .map { (e, _, d) ->
                DestinationSuggestion(
                    displayName = "${e.poi.name} · ${e.poi.category.displayName}",
                    shortName = e.poi.name,
                    lat = e.poi.lat,
                    lng = e.poi.lng,
                    distanceMeters = d,
                    category = e.poi.category.displayName
                )
            }
    }

    /** Places of [kind] seen on the map, whatever their name, nearest first. */
    fun searchKind(
        kind: GeneralSearch.Kind,
        nearLat: Double,
        nearLng: Double,
        maxMeters: Double = 40_000.0,
        limit: Int = 12
    ): List<DestinationSuggestion> {
        val snapshot = synchronized(entries) { entries.values.map { it.poi } }
        return snapshot.asSequence()
            .filter { kind.includes(it) }
            .map { it to NearbyAlerts.distanceMeters(nearLat, nearLng, it.lat, it.lng) }
            .filter { it.second <= maxMeters }
            .sortedBy { it.second }
            .take(limit)
            .map { (poi, meters) ->
                DestinationSuggestion(
                    displayName = "${poi.name} · ${poi.category.displayName}",
                    shortName = poi.name,
                    lat = poi.lat,
                    lng = poi.lng,
                    distanceMeters = meters,
                    category = poi.category.displayName
                )
            }
            .toList()
    }

    /** Reads the index saved by [save]. Unreadable lines are skipped. */
    fun load(file: File) {
        if (!file.exists()) return
        val loaded = ArrayList<MapPoiItem>()
        runCatching {
            file.forEachLine { line ->
                val parts = line.split('\t')
                if (parts.size < 5) return@forEachLine
                val category = PoiCategory.fromKey(parts[1]) ?: return@forEachLine
                val lat = parts[2].toDoubleOrNull() ?: return@forEachLine
                val lng = parts[3].toDoubleOrNull() ?: return@forEachLine
                loaded += MapPoiItem(
                    id = "saved_poi_${parts[0]}_${parts[2]}_${parts[3]}",
                    name = parts[0],
                    category = category,
                    lat = lat,
                    lng = lng,
                    rank = parts[4].toIntOrNull() ?: 50
                )
            }
        }
        // Older places first, so the ones seen this session stay the most recent.
        synchronized(entries) {
            val current = entries.values.map { it.poi }
            entries.clear()
            for (p in loaded + current) {
                val id = "${normalize(p.name)}_${(p.lat * 2000).toLong()}_${(p.lng * 2000).toLong()}"
                entries[id] = Entry(p, normalize(p.name))
            }
            while (entries.size > MAX_PLACES) entries.remove(entries.keys.iterator().next())
            dirty = false
        }
    }

    /** Writes the index to [file] when it changed since the last save. Small: about 60 bytes a place. */
    fun save(file: File) {
        val lines = synchronized(entries) {
            if (!dirty) return
            dirty = false
            entries.values.map { e ->
                val name = e.poi.name.replace('\t', ' ').replace('\n', ' ')
                String.format(Locale.US, "%s\t%s\t%.6f\t%.6f\t%d", name, e.poi.category.name, e.poi.lat, e.poi.lng, e.poi.rank)
            }
        }
        runCatching {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(lines.joinToString("\n"))
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        }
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

package com.kudari.app.data

import com.kudari.app.model.DestinationSuggestion
import com.kudari.app.model.NearbyAlerts
import java.util.Locale

/**
 * Searches like "heb georgetown" or "taco bell in round rock": the last words name a town or area
 * and the rest name the place. The area is looked up first, then the place is searched around
 * it, nearest to the middle of that area first. Pure logic (no Android types) so it is unit tested;
 * the lookups themselves live in [TrafficAndRoutingService].
 */
object AreaSearch {

    /** One way to read a query: [place] somewhere in [area]. */
    data class Split(val place: String, val area: String, val explicit: Boolean)

    /** A town or area found for a [Split]. */
    data class Area(val name: String, val lat: Double, val lng: Double)

    /** What the driver asked for and where: shown as "Showing results for H-E-B near Georgetown". */
    data class Match(val place: String, val placeLabel: String, val area: Area)

    private val explicitWords = Regex("^(.+?)\\s+(?:in|near|around|by)\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val stateWords = setOf("tx", "texas")
    private val houseNumberStart = Regex("^\\d+[A-Za-z]?\\s")

    /** How far from the middle of a town its places can be and still count as in it. */
    const val AREA_RADIUS_METERS = 30_000.0

    /**
     * The ways [query] could be "place + area", most likely first: "X in Y", "X near Y" and
     * "X, Y" first, then the last three, two or one words as the area. A street address
     * ("100 Main St Georgetown") is left to the address search.
     */
    fun splits(query: String): List<Split> {
        val q = query.trim().replace(Regex("\\s+"), " ")
        if (q.length < 4 || houseNumberStart.containsMatchIn(q)) return emptyList()
        val out = ArrayList<Split>()
        fun add(place: String, areaRaw: String, explicit: Boolean) {
            val p = place.trim().trim(',')
            val areaWords = areaRaw.trim().trim(',').split(' ', ',').filter { it.isNotBlank() }.toMutableList()
            while (areaWords.isNotEmpty() && areaWords.last().lowercase(Locale.US).trim('.') in stateWords) {
                areaWords.removeAt(areaWords.lastIndex)
            }
            val a = areaWords.joinToString(" ")
            if (LocalPlaceIndex.normalize(p).length < 2 || LocalPlaceIndex.normalize(a).length < 3) return
            if (out.none { it.place.equals(p, true) && it.area.equals(a, true) }) out += Split(p, a, explicit)
        }
        explicitWords.matchEntire(q)?.let { add(it.groupValues[1], it.groupValues[2], true) }
        if (q.contains(',')) add(q.substringBefore(','), q.substringAfter(','), true)
        val words = q.replace(",", " ").split(' ').filter { it.isNotBlank() }
        for (k in minOf(3, words.size - 1) downTo 1) {
            add(words.dropLast(k).joinToString(" "), words.takeLast(k).joinToString(" "), false)
        }
        return out
    }

    /** True when a town called [candidate] is the area the driver typed as [typed] (small typos allowed). */
    fun areaNameMatches(typed: String, candidate: String): Boolean {
        val t = LocalPlaceIndex.normalize(typed)
        val c = LocalPlaceIndex.normalize(candidate)
        if (t.isEmpty() || c.isEmpty()) return false
        if (t == c) return true
        // "Round Rock" for "round rok", but never a different town that merely starts the same.
        if (t.length < 5) return false
        val allowed = if (t.length <= 8) 1 else 2
        return FuzzyPlaceMatcher.distance(t, c) <= allowed
    }

    /**
     * How well a result called [name] fits the [place] the driver typed: 0 when the name is the
     * place or starts with it as whole words ("H-E-B", "H-E-B Pharmacy" for "heb"), 1 for any
     * other close match ("Hebron Church", typos, sounds-alike), -1 when it doesn't fit at all.
     */
    fun matchTier(place: String, name: String): Int {
        val q = LocalPlaceIndex.normalize(place)
        if (q.isEmpty()) return -1
        val words = name.lowercase(Locale.US).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        val sb = StringBuilder()
        for (w in words) {
            sb.append(LocalPlaceIndex.normalize(w))
            if (sb.length == q.length && sb.toString() == q) return 0
            if (sb.length >= q.length) break
        }
        return if (FuzzyPlaceMatcher.score(q, LocalPlaceIndex.normalize(name)) > 0.0) 1 else -1
    }

    /**
     * Results in [area] that fit one of [places], best fit first and then nearest to the middle of
     * the area, with places farther than [maxMeters] from it dropped. Distances shown stay measured
     * from the driver when their position is known.
     */
    fun rankInArea(
        results: List<DestinationSuggestion>,
        area: Area,
        places: List<String>,
        userLat: Double?,
        userLng: Double?,
        maxMeters: Double = AREA_RADIUS_METERS,
        /** For a type of place ("gas in georgetown"): every result fits, whatever its name. */
        anyName: Boolean = false
    ): List<DestinationSuggestion> =
        results.asSequence()
            .map { item ->
                val tier = if (anyName) 0 else places.map { matchTier(it, item.shortName) }.filter { it >= 0 }.minOrNull() ?: -1
                Triple(item, tier, NearbyAlerts.distanceMeters(area.lat, area.lng, item.lat, item.lng))
            }
            .filter { it.second >= 0 && it.third <= maxMeters }
            .sortedWith(compareBy({ it.second }, { it.third }))
            .map { (item, _, fromArea) ->
                val fromUser = if (userLat != null && userLng != null) {
                    NearbyAlerts.distanceMeters(userLat, userLng, item.lat, item.lng)
                } else {
                    fromArea
                }
                item.copy(distanceMeters = fromUser)
            }
            .toList()
}

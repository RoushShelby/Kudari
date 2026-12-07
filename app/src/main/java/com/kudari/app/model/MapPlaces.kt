package com.kudari.app.model

import java.util.Locale

/**
 * Builds the list of place markers shown on the map from two sources: the places baked into the
 * map's own vector tiles (always available, wherever the map is looking) and the live
 * OpenStreetMap lookup around the driver (fresher, but a network call that can fail).
 */
object MapPlaces {

    /** Turns one place from the map tiles (OpenMapTiles "poi" layer) into a marker, or null to skip it. */
    fun fromTile(
        id: String?,
        name: String?,
        cls: String?,
        subclass: String?,
        tileRank: Int?,
        lat: Double,
        lng: Double
    ): MapPoiItem? {
        val cleanName = name?.trim().orEmpty()
        if (cleanName.length < 2 || lat.isNaN() || lng.isNaN()) return null
        val category = PoiCategory.fromOsmTags(cls.orEmpty(), subclass.orEmpty()) ?: return null
        val key = id?.takeIf { it.isNotBlank() }
            ?: String.format(Locale.US, "%s_%.5f_%.5f", cleanName.lowercase(Locale.US), lat, lng)
        return MapPoiItem(
            id = "tile_poi_$key",
            name = cleanName,
            category = category,
            lat = lat,
            lng = lng,
            rank = categoryWeight(category) + (tileRank ?: 30).coerceIn(0, 60)
        )
    }

    /**
     * Merges live and tile places, drops duplicates (same name within ~100 m) and hidden
     * categories, and orders them most important first, so the map draws those before it runs
     * out of room.
     */
    fun merge(
        live: List<MapPoiItem>,
        fromTiles: List<MapPoiItem>,
        hidden: Set<PoiCategory>,
        centerLat: Double,
        centerLng: Double
    ): List<MapPoiItem> {
        val seen = HashSet<String>()
        val out = ArrayList<MapPoiItem>(live.size + fromTiles.size)
        for (poi in live.asSequence() + fromTiles.asSequence()) {
            if (poi.category in hidden) continue
            val key = "${poi.name.lowercase(Locale.US)}_${(poi.lat * 1000).toInt()}_${(poi.lng * 1000).toInt()}"
            if (seen.add(key)) out.add(poi)
        }
        return out.sortedWith(
            compareBy<MapPoiItem> { it.rank }
                .thenBy { NearbyAlerts.distanceMeters(centerLat, centerLng, it.lat, it.lng) }
        )
    }

    private fun categoryWeight(category: PoiCategory): Int = when (category) {
        PoiCategory.GAS -> 3
        PoiCategory.AUTO_PARTS -> 5
        PoiCategory.FOOD_DRINK -> 7
        PoiCategory.SHOPPING -> 13
        PoiCategory.HEALTH -> 16
    }
}

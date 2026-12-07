package com.kudari.app

import com.kudari.app.model.MapPlaces
import com.kudari.app.model.MapPoiItem
import com.kudari.app.model.PoiCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MapPlacesTest {

    @Test
    fun tilePlaceUsesOpenMapTilesClassAndSubclass() {
        val gas = MapPlaces.fromTile("1", "Shell", "fuel", "fuel", 5, 30.0, -97.0)
        assertNotNull(gas)
        assertEquals(PoiCategory.GAS, gas!!.category)
        assertEquals(PoiCategory.FOOD_DRINK, MapPlaces.fromTile("2", "Joe's", "fast_food", "fast_food", 1, 30.0, -97.0)?.category)
        assertEquals(PoiCategory.SHOPPING, MapPlaces.fromTile("3", "H-E-B", "grocery", "supermarket", 1, 30.0, -97.0)?.category)
    }

    @Test
    fun tilePlaceSkipsUnnamedAndUnknownKinds() {
        assertNull(MapPlaces.fromTile("1", "", "fuel", "fuel", 1, 30.0, -97.0))
        assertNull(MapPlaces.fromTile("1", "City Park", "park", "park", 1, 30.0, -97.0))
    }

    @Test
    fun mergeDropsDuplicatesAndHiddenAndSortsByRank() {
        val live = listOf(MapPoiItem("a", "Shell", PoiCategory.GAS, 30.0001, -97.0001, rank = 3))
        val tiles = listOfNotNull(
            MapPlaces.fromTile("1", "Shell", "fuel", "fuel", 1, 30.0002, -97.0002),
            MapPlaces.fromTile("2", "CVS", "pharmacy", "pharmacy", 1, 30.001, -97.0),
            MapPlaces.fromTile("3", "Taco Spot", "fast_food", "fast_food", 1, 30.002, -97.0)
        )
        val merged = MapPlaces.merge(live, tiles, setOf(PoiCategory.HEALTH), 30.0, -97.0)
        assertEquals(listOf("a", "tile_poi_3"), merged.map { it.id })
        assertTrue(MapPlaces.merge(live, tiles, PoiCategory.entries.toSet(), 30.0, -97.0).isEmpty())
    }
}

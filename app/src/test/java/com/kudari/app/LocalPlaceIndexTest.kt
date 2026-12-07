package com.kudari.app

import com.kudari.app.data.LocalPlaceIndex
import com.kudari.app.model.MapPoiItem
import com.kudari.app.model.PoiCategory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalPlaceIndexTest {

    @After
    fun tearDown() = LocalPlaceIndex.clear()

    @Test
    fun findsPlacesIgnoringApostrophesAndCase() {
        LocalPlaceIndex.remember(
            listOf(
                MapPoiItem("a", "McDonald's", PoiCategory.FOOD_DRINK, 30.010, -97.0),
                MapPoiItem("b", "Valero", PoiCategory.GAS, 30.011, -97.0)
            )
        )
        val hits = LocalPlaceIndex.search("mcdonalds", 30.0, -97.0)
        assertEquals(1, hits.size)
        assertEquals("McDonald's", hits[0].shortName)
        assertTrue(hits[0].distanceMeters!! in 1000.0..1200.0)
        assertEquals(1, LocalPlaceIndex.search("McDonald", 30.0, -97.0).size)
    }

    @Test
    fun nearestFirstAndFarOnesDropped() {
        LocalPlaceIndex.remember(
            listOf(
                MapPoiItem("far", "McDonald's", PoiCategory.FOOD_DRINK, 30.10, -97.0),
                MapPoiItem("near", "McDonald's", PoiCategory.FOOD_DRINK, 30.005, -97.0),
                MapPoiItem("very far", "McDonald's", PoiCategory.FOOD_DRINK, 31.5, -97.0)
            )
        )
        val hits = LocalPlaceIndex.search("mcdonald's", 30.0, -97.0)
        assertEquals(2, hits.size)
        assertTrue(hits[0].distanceMeters!! < hits[1].distanceMeters!!)
    }

    @Test
    fun normalizeStripsAccentsAndPunctuation() {
        assertEquals("cafemocha", LocalPlaceIndex.normalize("Café  Mocha!"))
        assertEquals("mcdonalds", LocalPlaceIndex.normalize("McDonald’s"))
    }
}

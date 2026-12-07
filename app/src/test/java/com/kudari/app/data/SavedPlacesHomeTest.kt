package com.kudari.app.data

import com.kudari.app.model.DestinationSuggestion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SavedPlacesHomeTest {
    private val home = DestinationSuggestion(
        displayName = "123 Oak St, Springfield",
        shortName = "123 Oak St",
        lat = 39.78,
        lng = -89.65
    )
    private val mcd = DestinationSuggestion("McDonald's, Main St", "McDonald's", 39.79, -89.64, 500.0, "Fast food")

    @Test
    fun homeQueryMatchesPrefixes() {
        assertTrue(SavedPlacesStore.matchesHome("home"))
        assertTrue(SavedPlacesStore.matchesHome(" Ho "))
        assertTrue(SavedPlacesStore.matchesHome("HOM"))
        assertFalse(SavedPlacesStore.matchesHome("h"))
        assertFalse(SavedPlacesStore.matchesHome("homes"))
        assertFalse(SavedPlacesStore.matchesHome("mcd"))
    }

    @Test
    fun savedHomeComesFirstForHomeQuery() {
        val out = SavedPlacesStore.withHome("home", home, listOf(mcd))
        assertEquals(2, out.size)
        assertEquals("Home", out[0].shortName)
        assertEquals("Home", out[0].category)
        assertEquals(home.lat, out[0].lat, 0.0)
        assertEquals("123 Oak St, Springfield", out[0].displayName)
        assertEquals(mcd, out[1])
    }

    @Test
    fun noHomeOrOtherQueryLeavesResultsAlone() {
        assertEquals(listOf(mcd), SavedPlacesStore.withHome("home", null, listOf(mcd)))
        assertEquals(listOf(mcd), SavedPlacesStore.withHome("mcdonalds", home, listOf(mcd)))
    }

    @Test
    fun homeShowsEvenWithNoSearchResults() {
        val out = SavedPlacesStore.withHome("ho", home, emptyList())
        assertEquals(1, out.size)
        assertEquals("Home", out[0].shortName)
    }

    @Test
    fun isHomeChecksPosition() {
        assertTrue(SavedPlacesStore.isHome(home, SavedPlacesStore.homeSuggestion(home)))
        assertFalse(SavedPlacesStore.isHome(home, mcd))
        assertFalse(SavedPlacesStore.isHome(null, mcd))
    }
}

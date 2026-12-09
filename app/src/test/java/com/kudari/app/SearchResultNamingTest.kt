package com.kudari.app

import com.kudari.app.data.SearchResultNaming
import com.kudari.app.model.DestinationSuggestion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchResultNamingTest {

    private val address = "100 Sundance Pkwy, Round Rock, TX 78681, USA"

    @Test
    fun businessSearchGetsThePlaceNameNotTheCity() {
        assertEquals("Olive Garden", SearchResultNaming.nameFromQuery("olive garden round rock", address))
        assertEquals("Olive Garden", SearchResultNaming.nameFromQuery("olive garden", address))
        assertEquals("Olive Garden", SearchResultNaming.nameFromQuery("Olive Garden in Round Rock, TX", address))
    }

    @Test
    fun addressSearchKeepsTheAddress() {
        assertNull(SearchResultNaming.nameFromQuery("100 sundance pkwy", address))
        assertNull(SearchResultNaming.nameFromQuery("round rock", address))
    }

    @Test
    fun spotsAddressOnlyTitles() {
        assertTrue(SearchResultNaming.isAddressOnly("100 Sundance Parkway", address))
        assertFalse(SearchResultNaming.isAddressOnly("Olive Garden", address))
        assertFalse(SearchResultNaming.isAddressOnly("24 Hour Fitness", "1234 Main St, Austin, TX"))
    }

    @Test
    fun namedResultGivesItsNameToAnAddressOnlyOne() {
        val geocoder = DestinationSuggestion(address, "100 Sundance Parkway", 30.5, -97.6, 100.0)
        val osm = DestinationSuggestion("100 Sundance Parkway, Round Rock, TX", "Olive Garden", 30.5001, -97.6, 110.0, "Restaurant")
        val merged = SearchResultNaming.merge(geocoder, osm)
        assertEquals("Olive Garden", merged.shortName)
        assertEquals("100 Sundance Parkway, Round Rock, TX", merged.displayName)
        assertEquals("Restaurant", merged.category)
        assertEquals(100.0, merged.distanceMeters!!, 0.0)
        // A real name is never replaced.
        assertEquals("Olive Garden", SearchResultNaming.merge(osm, geocoder).shortName)
    }
}

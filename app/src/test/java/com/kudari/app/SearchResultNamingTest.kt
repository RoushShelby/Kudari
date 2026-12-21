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
    @Test
    fun suiteNumberIsNotAName() {
        val address = "15609 Ronald Reagan Blvd B310, Leander, TX 78641, USA"
        assertTrue(SearchResultNaming.isUnitNumber("B310", address))
        assertTrue(SearchResultNaming.isUnitNumber("Suite 200"))
        assertTrue(SearchResultNaming.isUnitNumber("#4"))
        assertTrue(SearchResultNaming.isUnitNumber("Bldg C"))
        assertTrue(SearchResultNaming.isAddressOnly("B310", address))
        // Real names, including short ones and brand numbers, stay names.
        assertFalse(SearchResultNaming.isUnitNumber("DB World Foods", address))
        assertFalse(SearchResultNaming.isUnitNumber("No Frills"))
        assertFalse(SearchResultNaming.isUnitNumber("76", "1200 Main St, Austin, TX"))
        assertFalse(SearchResultNaming.isAddressOnly("H-E-B", "1000 Main St, Georgetown, TX"))
    }

    @Test
    fun realNameReplacesSuiteNumberOrGuessedTitle() {
        val address = "15609 Ronald Reagan Blvd B310, Leander, TX 78641, USA"
        val osm = DestinationSuggestion("15609 Ronald Reagan Blvd, Leander, TX", "DB World Foods Indian & International", 30.6, -97.8, 15_000.0, "Stores")
        val suite = DestinationSuggestion(address, "B310", 30.6001, -97.8, 14_990.0)
        assertEquals("DB World Foods Indian & International", SearchResultNaming.merge(suite, osm).shortName)
        val guessed = DestinationSuggestion(address, "Db World Food", 30.6001, -97.8, 14_990.0, nameGuessed = true)
        val merged = SearchResultNaming.merge(guessed, osm)
        assertEquals("DB World Foods Indian & International", merged.shortName)
        assertFalse(merged.nameGuessed)
        // A guessed title never replaces a real one.
        assertEquals(osm.shortName, SearchResultNaming.merge(osm, guessed).shortName)
    }

    @Test
    fun queryNamesTown() {
        assertTrue(SearchResultNaming.queryNames("el paso texas", "El Paso"))
        assertTrue(SearchResultNaming.queryNames("heb georgetown", "Georgetown"))
        assertFalse(SearchResultNaming.queryNames("liberty walk japan", "Georgetown"))
        assertFalse(SearchResultNaming.queryNames("pasta", "El Paso"))
    }
}

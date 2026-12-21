package com.kudari.app

import com.kudari.app.data.AreaSearch
import com.kudari.app.data.FuzzyPlaceMatcher
import com.kudari.app.data.OverpassNamePattern
import com.kudari.app.model.DestinationSuggestion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AreaSearchTest {

    @Test
    fun splitsPlaceAndTown() {
        val s = AreaSearch.splits("heb Georgetown")
        assertEquals(AreaSearch.Split("heb", "Georgetown", false), s.first())
    }

    @Test
    fun longerTownNamesAreTriedFirst() {
        val s = AreaSearch.splits("taco bell round rock")
        assertEquals(AreaSearch.Split("taco bell", "round rock", false), s[1])
        assertEquals(AreaSearch.Split("taco", "bell round rock", false), s[0])
        assertEquals(AreaSearch.Split("taco bell round", "rock", false), s[2])
    }

    @Test
    fun explicitWordsAndCommasComeFirstAndStateIsDropped() {
        assertEquals(AreaSearch.Split("gas", "Round Rock", true), AreaSearch.splits("gas in Round Rock")[0])
        assertEquals(AreaSearch.Split("whataburger", "Leander", true), AreaSearch.splits("whataburger near Leander TX")[0])
        assertEquals(AreaSearch.Split("heb", "Georgetown", true), AreaSearch.splits("heb, Georgetown, TX")[0])
        assertEquals(AreaSearch.Split("heb", "georgetown", false), AreaSearch.splits("heb georgetown tx")[0])
    }

    @Test
    fun addressesAndSingleWordsAreNotSplit() {
        assertTrue(AreaSearch.splits("100 Main St Georgetown").isEmpty())
        assertTrue(AreaSearch.splits("starbucks").isEmpty())
    }

    @Test
    fun townNamesMatchWithSmallTyposOnly() {
        assertTrue(AreaSearch.areaNameMatches("georgetown", "Georgetown"))
        assertTrue(AreaSearch.areaNameMatches("round rok", "Round Rock"))
        assertTrue(AreaSearch.areaNameMatches("georgtown", "Georgetown"))
        assertFalse(AreaSearch.areaNameMatches("rock", "Round Rock"))
        assertFalse(AreaSearch.areaNameMatches("austin", "Austwell"))
    }

    @Test
    fun brandNamesFitAsWholeWords() {
        assertEquals(0, AreaSearch.matchTier("heb", "H-E-B"))
        assertEquals(0, AreaSearch.matchTier("heb", "H-E-B Pharmacy"))
        assertEquals(1, AreaSearch.matchTier("heb", "Hebron Church"))
        assertEquals(-1, AreaSearch.matchTier("heb", "Georgetown Medical Clinic"))
    }

    @Test
    fun placesInTheTownComeFirstNearestToItsMiddle() {
        val georgetown = AreaSearch.Area("Georgetown", 30.6327, -97.6779)
        val results = listOf(
            DestinationSuggestion("Round Rock", "H-E-B", 30.5083, -97.6789),
            DestinationSuggestion("Georgetown", "H-E-B", 30.6400, -97.6900),
            DestinationSuggestion("Georgetown", "Georgetown Medical Clinic", 30.6300, -97.6800),
            DestinationSuggestion("Georgetown", "H-E-B Plus!", 30.6000, -97.6800),
            DestinationSuggestion("Dallas", "H-E-B", 32.7767, -96.7970)
        )
        val ranked = AreaSearch.rankInArea(results, georgetown, listOf("heb", "H-E-B"), 30.5083, -97.6789)
        assertEquals(listOf(30.6400, 30.6000, 30.5083), ranked.map { it.lat })
        // Distance shown is still from the driver (in Round Rock).
        assertTrue(ranked.last().distanceMeters!! < 10.0)
    }

    @Test
    fun soundsAlikeNamesMatch() {
        assertTrue(FuzzyPlaceMatcher.matches("kwiktrip", "QuikTrip"))
        assertTrue(FuzzyPlaceMatcher.matches("chikfila", "Chick-fil-A"))
        assertTrue(FuzzyPlaceMatcher.matches("wataburger", "Whataburger"))
        assertFalse(FuzzyPlaceMatcher.matches("kwiktrip", "Walmart"))
    }

    @Test
    fun aTownAfterThePlaceIsNotATypo() {
        assertNull(FuzzyPlaceMatcher.correction("heb Georgetown", listOf("Georgetown Oil Exchange")))
        assertEquals("QuikTrip", FuzzyPlaceMatcher.correction("kwiktrip"))
    }

    @Test
    fun usualBrandSpelling() {
        assertEquals("H-E-B", FuzzyPlaceMatcher.canonicalBrand("heb"))
        assertNull(FuzzyPlaceMatcher.canonicalBrand("H-E-B"))
        assertNull(FuzzyPlaceMatcher.canonicalBrand("pizza place"))
    }

    @Test
    fun overpassPatternIgnoresPunctuation() {
        assertEquals("h[-'.& ]?e[-'.& ]?b", OverpassNamePattern.of("heb"))
        assertEquals("t[-'.& ]?a[-'.& ]?c[-'.& ]?o.*b[-'.& ]?e[-'.& ]?l[-'.& ]?l", OverpassNamePattern.of("Taco Bell"))
        assertNull(OverpassNamePattern.of("a\""))
        val re = Regex(OverpassNamePattern.of("mcdonalds")!!, RegexOption.IGNORE_CASE)
        assertTrue(re.containsMatchIn("McDonald's"))
        assertTrue(Regex(OverpassNamePattern.of("heb")!!, RegexOption.IGNORE_CASE).containsMatchIn("H-E-B Plus!"))
    }
}

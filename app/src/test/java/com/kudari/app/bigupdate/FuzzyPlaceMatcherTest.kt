package com.kudari.app.bigupdate

import com.kudari.app.data.FuzzyPlaceMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FuzzyPlaceMatcherTest {
    @Test fun correctsCommonBrandTypo() {
        assertEquals("McDonald's", FuzzyPlaceMatcher.correction("McDonnalds"))
        assertEquals("Whataburger", FuzzyPlaceMatcher.correction("Whatabuger"))
    }

    @Test fun noCorrectionWhenTypedRight() {
        assertNull(FuzzyPlaceMatcher.correction("mcdonalds"))
        assertNull(FuzzyPlaceMatcher.correction("McDon"))
        assertNull(FuzzyPlaceMatcher.correction("Starbucks"))
    }

    @Test fun shortQueriesAreNotCorrected() {
        assertNull(FuzzyPlaceMatcher.correction("hbe"))
    }

    @Test fun knownNamesNearbyAreUsed() {
        assertEquals("Cedar Park Regional", FuzzyPlaceMatcher.correction("Cedr Park Regional", listOf("Cedar Park Regional")))
    }

    @Test fun matchesAllowTyposByLength() {
        assertTrue(FuzzyPlaceMatcher.matches("Whataburgr", "Whataburger"))
        assertTrue(FuzzyPlaceMatcher.matches("chik fil a", "Chick-fil-A"))
        assertFalse(FuzzyPlaceMatcher.matches("cat", "car wash"))
    }

    @Test fun distanceCountsSwapsAsOne() {
        assertEquals(1, FuzzyPlaceMatcher.distance("ab", "ba"))
        assertEquals(0, FuzzyPlaceMatcher.distance("same", "same"))
        assertEquals(3, FuzzyPlaceMatcher.distance("", "abc"))
    }
}

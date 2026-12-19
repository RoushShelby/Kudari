package com.kudari.app.navigation

import com.kudari.app.model.DestinationSuggestion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MapLinkTest {

    @Test
    fun addressFromOpenWith() {
        assertEquals(
            MapLink.Search("8557 Research Blvd Ste 130, Austin TX 78758"),
            MapLinkParser.parse("geo:0,0?q=8557+Research+Blvd+Ste+130%2C+Austin+TX+78758")
        )
        assertEquals(
            MapLink.Search("8557 Research Blvd Ste 130, Austin TX 78758"),
            MapLinkParser.parse("geo:0,0?q=8557%20Research%20Blvd%20Ste%20130,%20Austin%20TX%2078758")
        )
    }

    @Test
    fun addressOnTwoLinesBecomesOneLine() {
        assertEquals(
            MapLink.Search("8557 Research Blvd, Austin TX"),
            MapLinkParser.parse("geo:0,0?q=8557%20Research%20Blvd%0AAustin%20TX")
        )
    }

    @Test
    fun plainSpot() {
        assertEquals(MapLink.Coordinates(30.3912, -97.7201), MapLinkParser.parse("geo:30.3912,-97.7201"))
        assertEquals(MapLink.Coordinates(30.3912, -97.7201), MapLinkParser.parse("geo:30.3912,-97.7201?z=16"))
        assertEquals(MapLink.Coordinates(30.3912, -97.7201), MapLinkParser.parse("GEO:30.3912,-97.7201;u=35"))
    }

    @Test
    fun spotWithName() {
        assertEquals(
            MapLink.Coordinates(30.3912, -97.7201, "Ebisu Life Store"),
            MapLinkParser.parse("geo:0,0?q=30.3912,-97.7201(Ebisu+Life+Store)")
        )
        assertEquals(
            MapLink.Coordinates(30.3912, -97.7201),
            MapLinkParser.parse("geo:0,0?q=30.3912,-97.7201")
        )
    }

    @Test
    fun addressNearASpotKeepsTheSpotToSearchAround() {
        assertEquals(
            MapLink.Search("heb", 30.6, -97.7),
            MapLinkParser.parse("geo:30.6,-97.7?q=heb")
        )
    }

    @Test
    fun googleNavigationLinks() {
        assertEquals(
            MapLink.Search("8557 Research Blvd, Austin"),
            MapLinkParser.parse("google.navigation:q=8557+Research+Blvd,+Austin&mode=d")
        )
        assertEquals(
            MapLink.Coordinates(30.3912, -97.7201),
            MapLinkParser.parse("google.navigation:q=30.3912,-97.7201")
        )
        assertEquals(
            MapLink.Coordinates(30.3912, -97.7201),
            MapLinkParser.parse("google.navigation:ll=30.3912,-97.7201")
        )
    }

    @Test
    fun nothingUsable() {
        assertNull(MapLinkParser.parse(null))
        assertNull(MapLinkParser.parse(""))
        assertNull(MapLinkParser.parse("geo:0,0"))
        assertNull(MapLinkParser.parse("geo:0,0?q="))
        assertNull(MapLinkParser.parse("geo:95,10"))
        assertNull(MapLinkParser.parse("https://example.com/?q=hello"))
        assertNull(MapLinkParser.parse("google.navigation:mode=d"))
    }

    @Test
    fun strayPercentDoesNotCrash() {
        assertEquals(MapLink.Search("100% Beef Burgers"), MapLinkParser.parse("geo:0,0?q=100%+Beef+Burgers"))
        assertEquals(MapLink.Search("Café 50%"), MapLinkParser.parse("geo:0,0?q=Caf%C3%A9+50%"))
    }

    private fun place(name: String, address: String) =
        DestinationSuggestion(displayName = address, shortName = name, lat = 30.39, lng = -97.72)

    @Test
    fun picksTheOnlyResult() {
        val only = place("Ebisu", "8557 Research Blvd, Austin, TX")
        assertEquals(only, MapLinkSearch.pick("ebisu austin", listOf(only)))
    }

    @Test
    fun picksTheTopResultWhenItHasTheHouseNumber() {
        val top = place("Ebisu", "8557 Research Blvd Ste 130, Austin, TX 78758")
        val other = place("Research Blvd", "Research Blvd, Austin, TX")
        assertEquals(top, MapLinkSearch.pick("8557 Research Blvd Ste 130, Austin TX 78758", listOf(top, other)))
    }

    @Test
    fun leavesTheListWhenNotSure() {
        val a = place("Research Blvd", "Research Blvd, Austin, TX")
        val b = place("Ebisu", "8557 Research Blvd, Austin, TX")
        // Top result lacks the house number.
        assertNull(MapLinkSearch.pick("8557 Research Blvd, Austin TX", listOf(a, b)))
        // No house number in the words.
        assertNull(MapLinkSearch.pick("heb georgetown", listOf(b, a)))
        // 855 is not 8557.
        assertNull(MapLinkSearch.pick("855 Research Blvd", listOf(b, a)))
        assertNull(MapLinkSearch.pick("8557 Research Blvd", emptyList()))
    }

    @Test
    fun spotTitle() {
        assertEquals("30.39120, -97.72010", MapLinkSearch.spotLabel(30.3912, -97.7201))
    }
}

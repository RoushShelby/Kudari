package com.kudari.app

import com.kudari.app.data.AreaSearch
import com.kudari.app.data.FuzzyPlaceMatcher
import com.kudari.app.data.GeneralSearch
import com.kudari.app.data.LocalPlaceIndex
import com.kudari.app.model.DestinationSuggestion
import com.kudari.app.model.MapPoiItem
import com.kudari.app.model.PoiCategory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeneralSearchTest {

    @After
    fun tearDown() = LocalPlaceIndex.clear()

    private fun label(q: String) = GeneralSearch.of(q)?.label
    private fun poi(name: String, category: PoiCategory, lat: Double) = MapPoiItem(name, name, category, lat, -97.0)
    private fun row(name: String, lat: Double, address: String = name) =
        DestinationSuggestion(displayName = address, shortName = name, lat = lat, lng = -97.0)

    @Test
    fun understandsTypesOfPlaces() {
        for (q in listOf("gas station", "Gas", "gas stations", "gas near me", "nearest gas station", "find a gas station", "gas sta", "gas staton")) {
            assertEquals(q, "Gas station", label(q))
        }
        assertEquals("Restaurant", label("food"))
        assertEquals("Restaurant", label("resturant"))
        assertEquals("Restaurant", label("restaurants nearby"))
        assertEquals("Coffee shop", label("coffee"))
        assertEquals("Grocery store", label("groceries"))
        assertEquals("Movie theater", label("movies"))
        assertEquals("Pharmacy", label("pharmacies"))
        assertEquals("Car wash", label("car washes"))
        assertEquals("EV charger", label("EV charger"))
    }

    @Test
    fun namesTownsAndAddressesAreNotTypes() {
        for (q in listOf(
            "valero", "H-E-B", "h-e-b gas station", "burger king", "pizza hut", "food lion", "park place cafe",
            "round rock", "georgetown", "gas georgetown", "100 park st", "whataburger", "shell", "target", "barnes", "g"
        )) assertNull(q, GeneralSearch.of(q))
    }

    @Test
    fun theNearbyValeroComesBeforeTheFartherGasStationByName() {
        LocalPlaceIndex.remember(
            listOf(
                poi("H-E-B Gas Station", PoiCategory.GAS, 30.06),
                poi("Valero", PoiCategory.GAS, 30.004),
                poi("Tesla Supercharger", PoiCategory.GAS, 30.001),
                poi("McDonald's", PoiCategory.FOOD_DRINK, 30.002)
            )
        )
        val gas = LocalPlaceIndex.searchKind(GeneralSearch.of("gas station")!!, 30.0, -97.0)
        assertEquals(listOf("Valero", "H-E-B Gas Station"), gas.map { it.shortName })
        assertEquals(listOf("Tesla Supercharger"), LocalPlaceIndex.searchKind(GeneralSearch.of("ev charger")!!, 30.0, -97.0).map { it.shortName })
    }

    @Test
    fun aNarrowTypeOnlyTakesMapPlacesItKnows() {
        LocalPlaceIndex.remember(
            listOf(
                poi("McDonald's", PoiCategory.FOOD_DRINK, 30.001),
                poi("Starbucks", PoiCategory.FOOD_DRINK, 30.002),
                poi("Summer Moon Coffee", PoiCategory.FOOD_DRINK, 30.003)
            )
        )
        assertEquals(
            listOf("Starbucks", "Summer Moon Coffee"),
            LocalPlaceIndex.searchKind(GeneralSearch.of("coffee")!!, 30.0, -97.0).map { it.shortName }
        )
    }

    @Test
    fun wordsInsideANameAreNotATypoOfIt() {
        val known = listOf("H-E-B Gas Station")
        assertNull(FuzzyPlaceMatcher.correction("gas station", known))
        assertNull(FuzzyPlaceMatcher.correction("gas stat", known))
        assertEquals("H-E-B Gas Station", FuzzyPlaceMatcher.correction("heb gas staton", known))
    }

    @Test
    fun neighboursStayApartAndRepeatsMerge() {
        val food = GeneralSearch.of("food")!!
        val rows = GeneralSearch.closestFirst(
            food,
            listOf(
                row("Subway", 30.0032),
                row("McDonald's", 30.0030),
                row("McDonald's", 30.0033, "100 Main St, Georgetown"),
                row("Restaurant", 30.0029)
            ),
            30.0, -97.0
        )
        assertEquals(listOf("McDonald's", "Subway"), rows.map { it.shortName })
        assertEquals("100 Main St, Georgetown", rows[0].displayName)
    }

    @Test
    fun queriesAskByTagNotByName() {
        val q = GeneralSearch.overpassQuery(GeneralSearch.of("gas")!!, 30.0, -97.0, 2500)
        assertTrue(q, q.contains("nwr(around:2500,30.00000,-97.00000)[\"amenity\"~\"^(fuel)$\"]"))
        assertFalse(q, q.contains("\"name\""))
        assertEquals(listOf("amenity:fuel"), GeneralSearch.photonTags(GeneralSearch.of("gas")!!))
        assertTrue(GeneralSearch.photonTags(GeneralSearch.of("pizza")!!).isEmpty())
        assertTrue(GeneralSearch.overpassQuery(GeneralSearch.of("pizza")!!, 30.0, -97.0, 2500).contains("\"cuisine\"~\"pizza\",i"))
    }

    @Test
    fun aTypeInATownKeepsEveryName() {
        val area = AreaSearch.Area("Georgetown", 30.0, -97.0)
        val rows = listOf(row("Valero", 30.02), row("Shell", 30.01), row("Exxon", 31.0))
        assertEquals(
            listOf("Shell", "Valero"),
            AreaSearch.rankInArea(rows, area, listOf("gas"), null, null, anyName = true).map { it.shortName }
        )
    }
}

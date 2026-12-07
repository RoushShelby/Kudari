package com.kudari.app

import com.kudari.app.model.PoiCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PoiCategoryTest {

    @Test
    fun `osm tags map to the few general place types`() {
        assertEquals(PoiCategory.GAS, PoiCategory.fromOsmTags("fuel", "fuel"))
        assertEquals(PoiCategory.GAS, PoiCategory.fromOsmTags("charging_station"))
        assertEquals(PoiCategory.FOOD_DRINK, PoiCategory.fromOsmTags("restaurant", "restaurant"))
        assertEquals(PoiCategory.FOOD_DRINK, PoiCategory.fromOsmTags("fast_food"))
        assertEquals(PoiCategory.AUTO_PARTS, PoiCategory.fromOsmTags("shop", "car_repair"))
        assertEquals(PoiCategory.SHOPPING, PoiCategory.fromOsmTags("shop", "supermarket"))
        assertEquals(PoiCategory.HEALTH, PoiCategory.fromOsmTags("pharmacy"))
    }

    @Test
    fun `everything else is left off the map`() {
        assertNull(PoiCategory.fromOsmTags("school"))
        assertNull(PoiCategory.fromOsmTags("hotel", "hotel"))
        assertNull(PoiCategory.fromOsmTags("park"))
    }

    @Test
    fun `each place type has its own marker shape`() {
        assertEquals(PoiCategory.entries.size, PoiCategory.entries.map { it.shape }.toSet().size)
    }
}

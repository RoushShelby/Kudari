package com.kudari.app.model

import com.kudari.app.model.QuickPlaces.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickPlacesTest {
    private fun place(name: String, lat: Double) =
        DestinationSuggestion(displayName = name, shortName = name, lat = lat, lng = -97.0)

    private val home = place("House", 30.0)

    @Test fun homeThenFavoritesThenRecents() {
        val picked = QuickPlaces.pick(home, listOf(place("Work", 30.1)), listOf(place("Cafe", 30.2)))
        assertEquals(listOf(Kind.HOME, Kind.FAVORITE, Kind.RECENT), picked.map { it.kind })
    }

    @Test fun aPlaceIsListedOnce() {
        val work = place("Work", 30.1)
        val picked = QuickPlaces.pick(home, listOf(work, home), listOf(work, home, place("Cafe", 30.2)))
        assertEquals(listOf("House", "Work", "Cafe"), picked.map { it.place.shortName })
    }

    @Test fun manyFavoritesStillLeaveRoomForRecents() {
        val favorites = (1..10).map { place("Fav $it", 31.0 + it) }
        val recents = (1..5).map { place("Recent $it", 50.0 + it) }
        val picked = QuickPlaces.pick(home, favorites, recents)
        assertEquals(QuickPlaces.MAX, picked.size)
        assertEquals(listOf("Recent 1", "Recent 2"), picked.filter { it.kind == Kind.RECENT }.map { it.place.shortName })
    }

    @Test fun emptyWhenNothingIsSaved() = assertTrue(QuickPlaces.pick(null, emptyList(), emptyList()).isEmpty())
}

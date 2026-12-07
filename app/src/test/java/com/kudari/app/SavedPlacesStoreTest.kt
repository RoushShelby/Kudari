package com.kudari.app

import androidx.test.core.app.ApplicationProvider
import com.kudari.app.data.SavedPlacesStore
import com.kudari.app.model.DestinationSuggestion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SavedPlacesStoreTest {

    private val cafe = DestinationSuggestion("Cafe, Main St", "Cafe", 30.1, -97.7, 120.0, "Food")
    private val park = DestinationSuggestion("Park", "Park", 30.2, -97.8)

    @Test
    fun recentsAreNewestFirstWithoutDuplicates() {
        val store = SavedPlacesStore(ApplicationProvider.getApplicationContext())
        store.clearRecents()
        store.addRecent(cafe)
        store.addRecent(park)
        store.addRecent(cafe.copy(lat = 30.10001))
        assertEquals(listOf("Cafe", "Park"), store.recents.value.map { it.shortName })
    }

    @Test
    fun favoritesToggleAndPersist() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val store = SavedPlacesStore(ctx)
        if (store.isFavorite(park)) store.toggleFavorite(park)
        assertTrue(store.toggleFavorite(park))
        assertTrue(SavedPlacesStore(ctx).isFavorite(park))
        assertFalse(store.toggleFavorite(park))
        assertFalse(SavedPlacesStore(ctx).isFavorite(park))
    }

    @Test
    fun encodeDecodeRoundTrip() {
        val decoded = SavedPlacesStore.decode(SavedPlacesStore.encode(listOf(cafe, park)))
        assertEquals(2, decoded.size)
        assertEquals("Food", decoded[0].category)
        assertEquals(null, decoded[1].category)
        assertEquals(30.2, decoded[1].lat, 1e-9)
    }
}

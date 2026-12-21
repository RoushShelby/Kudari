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

    @Test
    fun labelsAreSavedFoundBySearchAndRemovable() {
        val store = SavedPlacesStore(ApplicationProvider.getApplicationContext())
        store.setLabel(park, null)
        if (store.isFavorite(park)) store.toggleFavorite(park)

        // Labelling a place that isn't saved yet saves it.
        store.setLabel(park, "  my   work ")
        assertTrue(store.isFavorite(park))
        assertEquals("my work", store.favoriteFor(park)?.label)
        assertEquals("my work", store.favoriteFor(park)?.title)

        // Survives a reload from disk.
        val reloaded = SavedPlacesStore(ApplicationProvider.getApplicationContext())
        assertEquals("my work", reloaded.favoriteFor(park)?.label)

        // Typing the start of any word of the label finds it first.
        val found = SavedPlacesStore.withLabels("wo", reloaded.favorites.value, listOf(cafe))
        assertEquals(listOf("my work", "Cafe"), found.map { it.title })
        assertEquals(listOf("Cafe"), SavedPlacesStore.withLabels("w", reloaded.favorites.value, listOf(cafe)).map { it.title })

        store.setLabel(park, " ")
        assertEquals(null, store.favoriteFor(park)?.label)
        assertEquals("Park", store.favoriteFor(park)?.title)
    }

    @Test
    fun labelsRoundTripThroughJson() {
        val labelled = cafe.copy(distanceMeters = null, label = "Coffee")
        val back = SavedPlacesStore.decode(SavedPlacesStore.encode(listOf(labelled, park)))
        assertEquals(listOf("Coffee", null), back.map { it.label })
        // Older saves without the field still load.
        assertEquals(null, SavedPlacesStore.decode("""[{"displayName":"P","shortName":"P","lat":1,"lng":2,"category":null}]""").single().label)
    }
}

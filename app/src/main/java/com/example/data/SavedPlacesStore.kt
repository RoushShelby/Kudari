package com.example.data

import android.content.Context
import android.content.SharedPreferences
import com.example.model.DestinationSuggestion
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * On-device list of recent searched places and starred favourites.
 */
class SavedPlacesStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _recents = MutableStateFlow(load(KEY_RECENTS))
    val recents: StateFlow<List<DestinationSuggestion>> = _recents.asStateFlow()

    private val _favorites = MutableStateFlow(load(KEY_FAVORITES))
    val favorites: StateFlow<List<DestinationSuggestion>> = _favorites.asStateFlow()

    fun addRecent(place: DestinationSuggestion) {
        val updated = (listOf(place.copy(distanceMeters = null)) +
            _recents.value.filterNot { samePlace(it, place) }).take(MAX_RECENTS)
        _recents.value = updated
        save(KEY_RECENTS, updated)
    }

    fun clearRecents() {
        _recents.value = emptyList()
        save(KEY_RECENTS, emptyList())
    }

    fun isFavorite(place: DestinationSuggestion): Boolean =
        _favorites.value.any { samePlace(it, place) }

    /** Stars or un-stars [place]. Returns true when it is now a favourite. */
    fun toggleFavorite(place: DestinationSuggestion): Boolean {
        val current = _favorites.value
        val nowFavorite = current.none { samePlace(it, place) }
        val updated = if (nowFavorite) {
            listOf(place.copy(distanceMeters = null)) + current
        } else {
            current.filterNot { samePlace(it, place) }
        }
        _favorites.value = updated
        save(KEY_FAVORITES, updated)
        return nowFavorite
    }

    private fun load(key: String): List<DestinationSuggestion> = try {
        decode(prefs.getString(key, null))
    } catch (e: Exception) {
        emptyList()
    }

    private fun save(key: String, places: List<DestinationSuggestion>) {
        prefs.edit().putString(key, encode(places)).apply()
    }

    companion object {
        private const val PREFS_NAME = "kudari_saved_places"
        private const val KEY_RECENTS = "recent_places"
        private const val KEY_FAVORITES = "favorite_places"
        private const val MAX_RECENTS = 15

        /** Two entries are the same place when they share a name and sit within about 30 m. */
        fun samePlace(a: DestinationSuggestion, b: DestinationSuggestion): Boolean =
            a.shortName.equals(b.shortName, ignoreCase = true) &&
                kotlin.math.abs(a.lat - b.lat) < 0.0003 &&
                kotlin.math.abs(a.lng - b.lng) < 0.0003

        fun encode(places: List<DestinationSuggestion>): String {
            val arr = JSONArray()
            places.forEach { p ->
                arr.put(
                    JSONObject()
                        .put("displayName", p.displayName)
                        .put("shortName", p.shortName)
                        .put("lat", p.lat)
                        .put("lng", p.lng)
                        .put("category", p.category ?: JSONObject.NULL)
                )
            }
            return arr.toString()
        }

        fun decode(raw: String?): List<DestinationSuggestion> {
            if (raw.isNullOrBlank()) return emptyList()
            val arr = JSONArray(raw)
            return (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                DestinationSuggestion(
                    displayName = o.optString("displayName"),
                    shortName = o.optString("shortName"),
                    lat = o.optDouble("lat"),
                    lng = o.optDouble("lng"),
                    category = if (o.isNull("category")) null else o.optString("category")
                )
            }
        }
    }
}

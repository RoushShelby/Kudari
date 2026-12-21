package com.kudari.app.data

import android.content.Context
import android.content.SharedPreferences
import com.kudari.app.model.DestinationSuggestion
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * On-device list of recent searched places and starred favourites. A favourite can carry the
 * driver's own label ("Work", "Gym", "Mom's"), which is shown instead of its name and found by
 * search.
 */
class SavedPlacesStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _recents = MutableStateFlow(load(KEY_RECENTS))
    val recents: StateFlow<List<DestinationSuggestion>> = _recents.asStateFlow()

    private val _favorites = MutableStateFlow(load(KEY_FAVORITES))
    val favorites: StateFlow<List<DestinationSuggestion>> = _favorites.asStateFlow()

    private val _home = MutableStateFlow(load(KEY_HOME).firstOrNull())
    /** The place saved as Home, or null when none is set. */
    val home: StateFlow<DestinationSuggestion?> = _home.asStateFlow()

    fun setHome(place: DestinationSuggestion) {
        val saved = place.copy(distanceMeters = null)
        _home.value = saved
        save(KEY_HOME, listOf(saved))
    }

    fun clearHome() {
        _home.value = null
        save(KEY_HOME, emptyList())
    }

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

    /**
     * Gives [place] the driver's own [label] (blank removes it). A place that isn't a favourite yet
     * is starred at the same time, since labels live on saved places.
     */
    fun setLabel(place: DestinationSuggestion, label: String?) {
        val clean = cleanLabel(label)
        val current = _favorites.value
        val updated = if (current.any { samePlace(it, place) }) {
            current.map { if (samePlace(it, place)) it.copy(label = clean) else it }
        } else {
            listOf(place.copy(distanceMeters = null, label = clean)) + current
        }
        _favorites.value = updated
        save(KEY_FAVORITES, updated)
        // Recent entries for the same place show the new label too.
        val recents = _recents.value.map { if (samePlace(it, place)) it.copy(label = clean) else it }
        if (recents != _recents.value) {
            _recents.value = recents
            save(KEY_RECENTS, recents)
        }
    }

    /** The saved favourite for [place] (with its label), or null when it isn't saved. */
    fun favoriteFor(place: DestinationSuggestion): DestinationSuggestion? =
        _favorites.value.firstOrNull { samePlace(it, place) }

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
        private const val KEY_HOME = "home_place"
        private const val MAX_RECENTS = 15
        const val HOME_LABEL = "Home"
        const val HOME_CATEGORY = "Home"
        /** Longest label kept, so it fits on the route card and the favourites chips. */
        const val MAX_LABEL_LENGTH = 30
        /** One-tap label choices offered in the label dialog. */
        val LABEL_IDEAS = listOf("Work", "School", "Gym", "Family", "Friend")

        /** Trimmed label, or null for a blank one. */
        fun cleanLabel(raw: String?): String? =
            raw?.trim()?.replace(Regex("\\s+"), " ")?.take(MAX_LABEL_LENGTH)?.takeIf { it.isNotEmpty() }

        /**
         * Labelled favourites whose label starts with [query] (2+ letters, any word of the label),
         * placed first in [results], like typing "ho" finds Home.
         */
        fun withLabels(
            query: String,
            favorites: List<DestinationSuggestion>,
            results: List<DestinationSuggestion>
        ): List<DestinationSuggestion> {
            val q = query.trim().lowercase()
            if (q.length < 2) return results
            val hits = favorites.filter { fav ->
                val label = fav.label?.lowercase() ?: return@filter false
                label.startsWith(q) || label.split(' ').any { it.startsWith(q) }
            }
            if (hits.isEmpty()) return results
            val rest = results.filterNot { r -> hits.any { samePlace(it, r) } }
            // Search results that are a labelled favourite keep its label.
            return hits.map { it.copy(distanceMeters = null) } + rest.map { r ->
                favorites.firstOrNull { it.label != null && samePlace(it, r) }?.let { r.copy(label = it.label) } ?: r
            }
        }

        /** Home first when asked for, then matching labels, then the search results. */
        fun withSaved(
            query: String,
            home: DestinationSuggestion?,
            favorites: List<DestinationSuggestion>,
            results: List<DestinationSuggestion>
        ): List<DestinationSuggestion> {
            val labelled = withLabels(query, favorites, results)
            return withHome(query, home, labelled)
        }

        /** True when [query] is the start of "home" (2+ letters), such as "ho" or "Home". */
        fun matchesHome(query: String): Boolean {
            val q = query.trim().lowercase()
            return q.length >= 2 && HOME_LABEL.lowercase().startsWith(q)
        }

        /** The saved home as it appears in search results and on the route card. */
        fun homeSuggestion(home: DestinationSuggestion): DestinationSuggestion =
            home.copy(
                shortName = HOME_LABEL,
                displayName = home.displayName.ifBlank { home.shortName },
                category = HOME_CATEGORY,
                distanceMeters = null
            )

        /** Puts the saved home first in [results] when [query] asks for it. */
        fun withHome(
            query: String,
            home: DestinationSuggestion?,
            results: List<DestinationSuggestion>
        ): List<DestinationSuggestion> {
            if (home == null || !matchesHome(query)) return results
            val entry = homeSuggestion(home)
            val rest = results.filterNot {
                kotlin.math.abs(it.lat - home.lat) < 0.0003 &&
                    kotlin.math.abs(it.lng - home.lng) < 0.0003 &&
                    (it.category == HOME_CATEGORY || it.shortName.equals(home.shortName, ignoreCase = true))
            }
            return listOf(entry) + rest
        }

        /** True when [place] sits on the saved home (within about 30 m). */
        fun isHome(home: DestinationSuggestion?, place: DestinationSuggestion): Boolean =
            home != null &&
                kotlin.math.abs(home.lat - place.lat) < 0.0003 &&
                kotlin.math.abs(home.lng - place.lng) < 0.0003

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
                        .put("label", p.label ?: JSONObject.NULL)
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
                    category = if (o.isNull("category")) null else o.optString("category"),
                    label = if (o.isNull("label")) null else cleanLabel(o.optString("label"))
                )
            }
        }
    }
}

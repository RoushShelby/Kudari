package com.kudari.app.data

import java.util.Locale

/**
 * A case-insensitive Overpass name pattern that ignores punctuation inside names, so "heb" finds
 * H-E-B, "mcdonalds" finds McDonald's and "bucees" finds Buc-ee's. Words may have anything between
 * them. Only letters and digits from the query are used, so the pattern is always safe to embed.
 */
object OverpassNamePattern {
    private const val PUNCT = "[-'.& ]?"

    fun of(query: String): String? {
        val words = query.lowercase(Locale.US)
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.isNotEmpty() }
        if (words.sumOf { it.length } < 3) return null
        return words.joinToString(".*") { word -> word.toList().joinToString(PUNCT) }
    }
}

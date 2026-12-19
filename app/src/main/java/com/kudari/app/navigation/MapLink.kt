package com.kudari.app.navigation

/**
 * A place handed to Kudari by another app through Android's "Open with" sheet: tapping an
 * address in a browser, a message or a post sends a `geo:` link, and some apps send Google's
 * `google.navigation:` link to start directions.
 */
sealed class MapLink {
    /** An exact spot. [label] is the name the other app gave it, if any. */
    data class Coordinates(val lat: Double, val lng: Double, val label: String? = null) : MapLink()

    /**
     * Words to search for, usually an address. [nearLat]/[nearLng] is where the other app said
     * to look, when it gave a real spot (not the usual 0,0).
     */
    data class Search(
        val query: String,
        val nearLat: Double? = null,
        val nearLng: Double? = null
    ) : MapLink()
}

/** Reads `geo:` and `google.navigation:` links. Plain strings in, so it runs in unit tests. */
object MapLinkParser {
    /** Link schemes registered in the manifest. */
    val SCHEMES = setOf("geo", "google.navigation")

    // "30.39,-97.72" with optional spaces, as used in geo: paths and q= values.
    private val COORDS = Regex("""^\s*(-?\d+(?:\.\d+)?)\s*,\s*(-?\d+(?:\.\d+)?)\s*$""")

    // "30.39,-97.72(Ebisu)": a spot with its name in brackets after it.
    private val COORDS_WITH_LABEL = Regex("""^\s*(-?\d+(?:\.\d+)?)\s*,\s*(-?\d+(?:\.\d+)?)\s*\((.*)\)\s*$""")

    fun parse(raw: String?): MapLink? {
        val link = raw?.trim().orEmpty()
        if (link.isEmpty()) return null
        val colon = link.indexOf(':')
        if (colon <= 0) return null
        val scheme = link.substring(0, colon).lowercase()
        val rest = link.substring(colon + 1).removePrefix("//")
        return when (scheme) {
            "geo" -> parseGeo(rest)
            "google.navigation" -> parseNavigation(rest)
            else -> null
        }
    }

    // geo:lat,lng  geo:lat,lng?z=15  geo:0,0?q=address  geo:0,0?q=lat,lng(Label)  geo:lat,lng?q=address
    private fun parseGeo(rest: String): MapLink? {
        val question = rest.indexOf('?')
        val path = if (question >= 0) rest.substring(0, question) else rest
        val params = if (question >= 0) queryParams(rest.substring(question + 1)) else emptyMap()

        // geo:lat,lng;u=35 (RFC 5870): drop the ";" extras.
        val point = coordinates(path.substringBefore(';'))
        val spot = point?.takeUnless { it.first == 0.0 && it.second == 0.0 }

        val q = params["q"]?.trim().orEmpty()
        if (q.isNotEmpty()) {
            return queryLink(q, nearLat = spot?.first, nearLng = spot?.second)
        }
        return spot?.let { MapLink.Coordinates(it.first, it.second) }
    }

    // google.navigation:q=address  google.navigation:q=lat,lng&mode=d  google.navigation:ll=lat,lng
    private fun parseNavigation(rest: String): MapLink? {
        val params = queryParams(rest.removePrefix("?"))
        val q = params["q"]?.trim().orEmpty()
        if (q.isNotEmpty()) return queryLink(q, nearLat = null, nearLng = null)
        val ll = params["ll"]?.let { coordinates(it) } ?: return null
        return MapLink.Coordinates(ll.first, ll.second)
    }

    /** A q= value: a spot ("lat,lng" or "lat,lng(Name)") or words to search for. */
    private fun queryLink(q: String, nearLat: Double?, nearLng: Double?): MapLink? {
        COORDS_WITH_LABEL.matchEntire(q)?.let { match ->
            val lat = match.groupValues[1].toDoubleOrNull()
            val lng = match.groupValues[2].toDoubleOrNull()
            if (lat != null && lng != null && validLatLng(lat, lng)) {
                return MapLink.Coordinates(lat, lng, match.groupValues[3].trim().ifEmpty { null })
            }
        }
        coordinates(q)?.let { return MapLink.Coordinates(it.first, it.second) }
        // Line breaks in an address shared from a post become commas.
        val words = q.replace(Regex("""\s*[\r\n]+\s*"""), ", ").replace(Regex("""\s+"""), " ").trim()
        if (words.isEmpty()) return null
        return MapLink.Search(words.take(MAX_QUERY_LENGTH), nearLat, nearLng)
    }

    private fun coordinates(text: String): Pair<Double, Double>? {
        val match = COORDS.matchEntire(text) ?: return null
        val lat = match.groupValues[1].toDoubleOrNull() ?: return null
        val lng = match.groupValues[2].toDoubleOrNull() ?: return null
        return if (validLatLng(lat, lng)) lat to lng else null
    }

    private fun validLatLng(lat: Double, lng: Double): Boolean =
        lat in -90.0..90.0 && lng in -180.0..180.0

    /** "a=1&q=8557+Research+Blvd" to a map; "+" and %XX are decoded. The first value wins. */
    private fun queryParams(query: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (part in query.split('&')) {
            if (part.isEmpty()) continue
            val eq = part.indexOf('=')
            val key = decode(if (eq >= 0) part.substring(0, eq) else part).lowercase()
            val value = if (eq >= 0) decode(part.substring(eq + 1)) else ""
            if (key.isNotEmpty() && key !in out) out[key] = value
        }
        return out
    }

    /** "+" is a space and %XX a byte (UTF-8); a "%" not followed by two hex digits stays as is. */
    private fun decode(text: String): String {
        val bytes = java.io.ByteArrayOutputStream()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                c == '+' -> { bytes.write(' '.code); i++ }
                c == '%' && i + 2 < text.length && hex(text[i + 1]) >= 0 && hex(text[i + 2]) >= 0 -> {
                    bytes.write(hex(text[i + 1]) * 16 + hex(text[i + 2]))
                    i += 3
                }
                else -> {
                    val end = if (Character.isHighSurrogate(c) && i + 1 < text.length) i + 2 else i + 1
                    bytes.write(text.substring(i, end).toByteArray(Charsets.UTF_8))
                    i = end
                }
            }
        }
        return String(bytes.toByteArray(), Charsets.UTF_8)
    }

    private fun hex(c: Char): Int = Character.digit(c, 16)

    private const val MAX_QUERY_LENGTH = 200
}

/** What to do with search results for an address another app opened Kudari with. */
object MapLinkSearch {
    private val HOUSE_NUMBER = Regex("""^\s*(\d+[A-Za-z]?)\b""")

    /**
     * The result to go to straight away, or null to leave the list open to pick from: the only
     * result, or the first one when the words start with a house number and that result has it.
     */
    fun pick(query: String, results: List<com.kudari.app.model.DestinationSuggestion>): com.kudari.app.model.DestinationSuggestion? {
        if (results.isEmpty()) return null
        if (results.size == 1) return results.first()
        val number = HOUSE_NUMBER.find(query)?.groupValues?.get(1) ?: return null
        val top = results.first()
        val numberInTop = Regex("""(^|\D)${Regex.escape(number)}(\D|$)""", RegexOption.IGNORE_CASE)
        return top.takeIf {
            numberInTop.containsMatchIn(it.displayName) || numberInTop.containsMatchIn(it.shortName)
        }
    }

    /** Title for a spot with no name: "30.39120, -97.72010". */
    fun spotLabel(lat: Double, lng: Double): String =
        String.format(java.util.Locale.US, "%.5f, %.5f", lat, lng)
}

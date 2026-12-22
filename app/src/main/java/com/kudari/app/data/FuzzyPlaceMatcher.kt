package com.kudari.app.data

import kotlin.math.max
import kotlin.math.min

/**
 * Typo-tolerant place-name matching, so "mcdonnalds" still finds McDonald's and "starbuks" finds
 * Starbucks. Pure logic (no Android types) so it is unit tested.
 *
 * Names are compared after [LocalPlaceIndex.normalize] (lowercase letters and digits only), with a
 * Damerau-Levenshtein distance that counts a swapped pair of letters as one typo. The number of
 * typos allowed grows with the length of what was typed: none for 1 to 3 letters, one for 4 to 6,
 * two for 7 to 10 and three beyond that.
 */
object FuzzyPlaceMatcher {

    /**
     * Chains and brands drivers often search for. A typo of one of these is corrected even before
     * the place has ever shown up on the map.
     */
    val COMMON_BRANDS: List<String> = listOf(
        "McDonald's", "Starbucks", "Chick-fil-A", "Whataburger", "Taco Bell", "Wendy's", "Burger King",
        "Sonic Drive-In", "Chipotle", "Subway", "Domino's", "Pizza Hut", "Papa John's", "Dairy Queen",
        "Jack in the Box", "Popeyes", "KFC", "Raising Cane's", "Panda Express", "Panera Bread",
        "Dunkin'", "Dutch Bros", "Shake Shack", "In-N-Out Burger", "Five Guys", "Wingstop",
        "Buffalo Wild Wings", "Olive Garden", "Applebee's", "Chili's", "Texas Roadhouse", "IHOP",
        "Denny's", "Waffle House", "Cracker Barrel", "Torchy's Tacos", "Whole Foods Market", "H-E-B",
        "Walmart", "Target", "Costco", "Sam's Club", "Kroger", "Trader Joe's", "Aldi", "Publix",
        "Safeway", "Walgreens", "CVS Pharmacy", "Home Depot", "Lowe's", "Best Buy", "Barnes & Noble",
        "Academy Sports", "Bass Pro Shops", "AutoZone", "O'Reilly Auto Parts", "Advance Auto Parts",
        "NAPA Auto Parts", "Discount Tire", "Jiffy Lube", "Valvoline", "Shell", "Exxon", "Chevron",
        "Valero", "Buc-ee's", "QuikTrip", "7-Eleven", "Circle K", "Wawa", "Sheetz", "Marathon",
        "Murphy USA", "Love's", "Pilot", "Tesla Supercharger", "Hobby Lobby", "Michaels", "PetSmart",
        "Petco", "Ulta Beauty", "Sephora", "TJ Maxx", "Marshalls", "Ross", "Kohl's", "Macy's",
        "Dillard's", "JCPenney", "Nordstrom", "IKEA", "Office Depot", "Staples", "Planet Fitness",
        "Gold's Gym", "24 Hour Fitness", "Chuy's", "P. F. Chang's", "Red Lobster", "Outback Steakhouse",
        "LongHorn Steakhouse", "Cheesecake Factory", "Jersey Mike's", "Jimmy John's", "Firehouse Subs",
        "Zaxby's", "Culver's", "Freddy's", "Arby's", "Hardee's", "Carl's Jr.", "Del Taco", "Krispy Kreme",
        "Baskin-Robbins", "Cold Stone Creamery", "Tropical Smoothie Cafe", "Smoothie King",
        "Jamba", "Kolache Factory", "Shipley Do-Nuts", "Rudy's", "Black Rock Coffee"
    )

    /** Typos allowed for a normalized query of this many characters. */
    fun allowedTypos(length: Int): Int = when {
        length <= 3 -> 0
        length <= 6 -> 1
        length <= 10 -> 2
        else -> 3
    }

    /**
     * How well [candidateNormalized] matches [queryNormalized], from 0 (no match) to 1 (exact).
     * Substring and prefix matches score highest; otherwise the query is compared with the start
     * of the name (people type names from the front) and with the whole name.
     */
    fun score(queryNormalized: String, candidateNormalized: String): Double {
        val q = queryNormalized
        val c = candidateNormalized
        if (q.isEmpty() || c.isEmpty()) return 0.0
        if (c == q) return 1.0
        if (c.startsWith(q)) return 0.95
        if (c.contains(q)) return 0.85
        val allowed = allowedTypos(q.length)
        if (allowed == 0) return 0.0
        // Compare with the name cut to about the query's length, and with the whole name.
        var best = Int.MAX_VALUE
        for (len in max(1, q.length - allowed)..min(c.length, q.length + allowed)) {
            best = min(best, distance(q, c.substring(0, len)))
        }
        best = min(best, distance(q, c))
        if (best <= allowed) return 0.8 - 0.15 * best
        return soundsAlikeScore(q, c)
    }

    /**
     * A rough "sounds like" key, so names spelled the way they sound still match: "kwiktrip"
     * finds QuikTrip, "wataburger" finds Whataburger, "chikfila" finds Chick-fil-A. Takes a
     * normalized name (lowercase letters and digits). Letters that sound alike become one letter
     * and vowels after the first letter are dropped.
     */
    fun soundKey(normalized: String): String {
        if (normalized.isEmpty()) return ""
        var s = normalized
        for ((from, to) in SOUND_RULES) s = s.replace(from, to)
        val sb = StringBuilder(s.length)
        for ((i, ch) in s.withIndex()) {
            val keep = i == 0 || (ch !in "aeiouyhw")
            if (!keep) continue
            if (sb.isNotEmpty() && sb[sb.length - 1] == ch) continue
            sb.append(ch)
        }
        return sb.toString()
    }

    private val SOUND_RULES = listOf(
        "ph" to "f", "gh" to "g", "ck" to "k", "qu" to "kw", "q" to "k", "x" to "ks", "wh" to "w",
        "kn" to "n", "wr" to "r", "dge" to "j", "ce" to "se", "ci" to "si", "cy" to "sy", "c" to "k",
        "z" to "s", "v" to "f"
    )

    /** Score for a name that only matches by sound: below every typo match, above nothing. */
    private fun soundsAlikeScore(q: String, c: String): Double {
        if (q.length < 4) return 0.0
        val qk = soundKey(q)
        val ck = soundKey(c)
        if (qk.length < 3 || ck.length < qk.length - 1) return 0.0
        if (ck.startsWith(qk)) return 0.55
        val allowed = if (qk.length >= 6) 1 else 0
        if (allowed == 0) return 0.0
        var best = Int.MAX_VALUE
        for (len in max(1, qk.length - allowed)..min(ck.length, qk.length + allowed)) {
            best = min(best, distance(qk, ck.substring(0, len)))
        }
        return if (best <= allowed) 0.45 else 0.0
    }

    /**
     * The usual spelling of a chain typed without its punctuation, such as "heb" for H-E-B or
     * "chickfila" for Chick-fil-A, or null when the query is not one of [COMMON_BRANDS] or is
     * already spelled that way. Online services often only find the usual spelling.
     */
    fun canonicalBrand(query: String): String? {
        val q = LocalPlaceIndex.normalize(query)
        if (q.length < 2) return null
        val brand = COMMON_BRANDS.firstOrNull { LocalPlaceIndex.normalize(it) == q } ?: return null
        return brand.takeIf { !it.equals(query.trim(), ignoreCase = true) }
    }

    /** True when [candidate] (any form) is a close enough match for [query] (any form). */
    fun matches(query: String, candidate: String): Boolean =
        score(LocalPlaceIndex.normalize(query), LocalPlaceIndex.normalize(candidate)) > 0.0

    /**
     * The name the driver most likely meant when [query] matches nothing exactly: the closest of
     * [knownNames] (plus [COMMON_BRANDS]) within the allowed typos, or null when the query is
     * already a correct prefix of some name or nothing is close.
     */
    fun correction(query: String, knownNames: Collection<String> = emptyList()): String? {
        val q = LocalPlaceIndex.normalize(query)
        if (q.length < 4) return null
        val pool = (COMMON_BRANDS.asSequence() + knownNames.asSequence()).distinct()
        var bestName: String? = null
        var bestScore = 0.0
        for (name in pool) {
            val n = LocalPlaceIndex.normalize(name)
            if (n.isEmpty()) continue
            // Already typed correctly: nothing to correct.
            if (n.startsWith(q) || n == q) return null
            // "gas station" is part of "H-E-B Gas Station", not a misspelling of it.
            if (startsAtAWord(name, q)) return null
            val s = score(q, n)
            // A different first letter is rarely a typo ("heb georgetown" is not "Georgetown
            // Oil Exchange"), so only a one-letter slip may change it.
            if (n[0] != q[0] && soundKey(n)[0] != soundKey(q)[0] && s < 0.65) continue
            if (s > bestScore) {
                bestScore = s
                bestName = name
            }
        }
        return bestName?.takeIf { bestScore > 0.0 }
    }

    /** True when [name] from one of its words on starts with [q] (normalized). */
    private fun startsAtAWord(name: String, q: String): Boolean {
        val words = name.split(' ').map { LocalPlaceIndex.normalize(it) }
        return words.indices.any { i -> words.drop(i).joinToString("").startsWith(q) }
    }

    /** Optimal string alignment distance: insertions, deletions, substitutions and adjacent swaps. */
    fun distance(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val rows = a.length + 1
        val cols = b.length + 1
        val d = Array(rows) { IntArray(cols) }
        for (i in 0 until rows) d[i][0] = i
        for (j in 0 until cols) d[0][j] = j
        for (i in 1 until rows) {
            for (j in 1 until cols) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                var v = min(min(d[i - 1][j] + 1, d[i][j - 1] + 1), d[i - 1][j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                    v = min(v, d[i - 2][j - 2] + 1)
                }
                d[i][j] = v
            }
        }
        return d[a.length][b.length]
    }
}

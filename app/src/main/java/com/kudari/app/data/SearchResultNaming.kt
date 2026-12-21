package com.kudari.app.data

import com.kudari.app.model.DestinationSuggestion
import java.util.Locale

/**
 * Keeps search results titled by the place's name, with the street address underneath.
 *
 * Some sources (notably the phone's geocoder) answer a business search like
 * "olive garden round rock" with only the street address, so the row would read
 * "100 Sundance Parkway" instead of "Olive Garden".
 */
object SearchResultNaming {

    private val houseNumberStart = Regex("^\\d+[A-Za-z]?(-\\d+)?\\s+\\S")
    private val wordSplit = Regex("[^\\p{L}\\p{N}']+")
    private val trailingFillers = setOf("in", "near", "at", "on", "by", "me")

    /** True when [text] reads like a street address ("100 Sundance Parkway") rather than a name. */
    fun looksLikeAddress(text: String): Boolean = houseNumberStart.containsMatchIn(text.trim())

    private val unitWords = Regex(
        "^(#|no\\.?|ste\\.?|suite|unit|apt\\.?|bldg\\.?|building|fl\\.?|floor|rm\\.?|room|space|spc)\\s*([a-z]|[a-z0-9-]*\\d[a-z0-9-]*)$",
        RegexOption.IGNORE_CASE
    )
    private val unitCode = Regex("^[A-Za-z]?\\d{1,5}[A-Za-z]?$|^[A-Za-z]{1,2}-?\\d{0,4}$")

    /**
     * True when [text] is a suite, unit or building number rather than a name: "B310",
     * "Suite 200", "#4", "Bldg C". The phone's geocoder puts that in the name field for shops in a
     * strip center, so "DB World Foods" came back titled "B310". When [address] is given, a bare
     * code like "B310" counts only if the address's first line has it too.
     */
    fun isUnitNumber(text: String, address: String? = null): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return false
        if (unitWords.matches(t)) return true
        if (!unitCode.matches(t) || !t.any { it.isDigit() }) return false
        if (address == null) return true
        val firstLine = address.substringBefore(',').lowercase(Locale.US)
        return firstLine.split(wordSplit).any { it == t.lowercase(Locale.US) }
    }

    /**
     * True when a result's title is just its own street address: it starts with a house number
     * and the address underneath starts with that same number. Names that begin with a number,
     * like "24 Hour Fitness" at "1234 Main St", don't count.
     */
    fun isAddressOnly(item: DestinationSuggestion): Boolean = isAddressOnly(item.shortName, item.displayName)

    fun isAddressOnly(title: String, address: String): Boolean {
        val t = title.trim()
        if (isUnitNumber(t, address)) return true
        if (!looksLikeAddress(t)) return false
        val number = t.substringBefore(' ')
        val a = address.trim()
        return a.isEmpty() || a.equals(t, ignoreCase = true) || a.substringBefore(' ').trim(',') == number
    }

    /**
     * The place name the driver typed, for a result that only came back as an address.
     * Trailing words that are part of the address (the city, state, zip) are dropped, so
     * "olive garden round rock" at "..., Round Rock, TX" becomes "Olive Garden".
     * Returns null when the query is itself an address or nothing is left.
     */
    fun nameFromQuery(query: String, address: String): String? {
        val trimmed = query.trim()
        if (trimmed.isBlank() || looksLikeAddress(trimmed)) return null
        val addressWords = address.lowercase(Locale.US).split(wordSplit).filter { it.isNotBlank() }.toSet()
        val words = trimmed.split(Regex("\\s+")).toMutableList()
        while (words.isNotEmpty()) {
            val last = words.last().lowercase(Locale.US).trim(',', '.')
            if (last in addressWords || last in trailingFillers || last.isBlank()) {
                words.removeAt(words.lastIndex)
            } else {
                break
            }
        }
        if (words.isEmpty()) return null
        return words.joinToString(" ") { w ->
            w.trim(',').replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
        }.ifBlank { null }
    }

    /** True when the driver's [query] mentions [name] ("georgetown tx" names Georgetown). */
    fun queryNames(query: String, name: String): Boolean {
        val q = query.lowercase(Locale.US).split(wordSplit).filter { it.isNotBlank() }.joinToString(" ")
        val n = name.lowercase(Locale.US).split(wordSplit).filter { it.isNotBlank() }.joinToString(" ")
        return n.isNotEmpty() && " $q ".contains(" $n ")
    }

    /**
     * Combines two results for the same spot. A named result wins the title over one that is
     * only an address, and the subtitle keeps a street address when either side has one.
     */
    fun merge(existing: DestinationSuggestion, other: DestinationSuggestion): DestinationSuggestion {
        val existingWeak = isAddressOnly(existing) || existing.nameGuessed
        val otherWeak = isAddressOnly(other) || other.nameGuessed
        if (!existingWeak || otherWeak || other.shortName.isBlank()) return existing
        val subtitle = when {
            other.displayName.isNotBlank() && other.displayName != other.shortName &&
                looksLikeAddress(other.displayName) -> other.displayName
            else -> existing.displayName
        }
        return existing.copy(
            shortName = other.shortName,
            displayName = subtitle,
            category = other.category ?: existing.category,
            nameGuessed = false
        )
    }
}

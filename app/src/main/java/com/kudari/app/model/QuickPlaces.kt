package com.kudari.app.model

/** The few places offered as large buttons while the car is moving. */
object QuickPlaces {
    enum class Kind { HOME, FAVORITE, RECENT }

    data class Item(val kind: Kind, val place: DestinationSuggestion)

    /** Few enough to read at a glance. */
    const val MAX = 6

    /**
     * Home, then favorites, then recent places, without repeats. When there are many favorites,
     * two rows are still kept for the latest recent places.
     */
    fun pick(
        home: DestinationSuggestion?,
        favorites: List<DestinationSuggestion>,
        recents: List<DestinationSuggestion>,
        max: Int = MAX
    ): List<Item> {
        val saved = (listOfNotNull(home).map { Item(Kind.HOME, it) } + favorites.map { Item(Kind.FAVORITE, it) })
            .distinctBy { it.place.spot() }
        val savedSpots = saved.map { it.place.spot() }.toSet()
        val recent = recents.filter { it.spot() !in savedSpots }.distinctBy { it.spot() }.map { Item(Kind.RECENT, it) }
        val roomForSaved = max - minOf(2, recent.size)
        return (saved.take(roomForSaved) + recent).take(max)
    }

    /** About 10 m, so the same place saved from two searches counts once. */
    private fun DestinationSuggestion.spot(): Pair<Long, Long> =
        Math.round(lat * 10_000) to Math.round(lng * 10_000)
}

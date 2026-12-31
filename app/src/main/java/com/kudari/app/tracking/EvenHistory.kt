package com.kudari.app.tracking

/**
 * Adds to a growing list without ever losing its start. When the list reaches [maxCount], every
 * second item goes and from then on half as many are kept, so a drive of any length stays evenly
 * spaced from its first moment to its last. The newest item is always in the list.
 *
 * The list itself lives in the screen's state; this only remembers how sparse it has become. One
 * per list, used from one thread. A list with at most one item is a new drive and starts over.
 */
class EvenHistory<T>(private val maxCount: Int) {
    private var stride = 1
    private var sinceKept = 0

    init {
        require(maxCount >= 4)
    }

    fun add(list: List<T>, item: T): List<T> {
        if (list.size <= 1) {
            stride = 1
            sinceKept = 0
        }
        // The last item only stays for good when it is due; until then the next one replaces it.
        var kept = if (sinceKept > 0) list.dropLast(1) else list
        var steps = sinceKept + 1
        if (kept.size >= maxCount) {
            // Dropping the last one of an even count leaves the one before it as the last kept.
            if (kept.size % 2 == 0) steps += stride
            kept = kept.filterIndexed { i, _ -> i % 2 == 0 }
            stride *= 2
        }
        sinceKept = steps % stride
        return kept + item
    }
}

package com.kudari.app.data

import kotlinx.coroutines.sync.Mutex

/**
 * One background Overpass request at a time for the whole app. The public servers allow only a
 * couple of parallel requests per phone and answer the rest with "too many requests".
 */
object OverpassGate {
    val lock = Mutex()
}

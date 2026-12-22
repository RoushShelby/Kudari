package com.kudari.app.data.roads

import com.kudari.app.speedlimit.RoadData
import com.kudari.app.speedlimit.RoadWay

/** One OpenStreetMap piece of a road in the Road Book: its name and shape. */
class BookWay(
    val id: Long,
    val highway: String,
    val oneway: Boolean,
    val name: String?,
    val ref: String?,
    val firstNode: Long,
    val lastNode: Long,
    val lats: DoubleArray,
    val lngs: DoubleArray
) {
    /** Freeways and other main highways, known by their number and far too long to finish. */
    val isMainHighway: Boolean get() = highway == "motorway" || highway == "trunk"

    /**
     * What the road is called in the Road Book, or null when it doesn't get an entry: ramps,
     * driveways, parking aisles and roads with no name.
     */
    val title: String?
        get() {
            if (highway == "service" || highway.endsWith("_link")) return null
            val number = ref?.substringBefore(';')?.trim()?.ifEmpty { null }
            return if (isMainHighway) number ?: name else name ?: number
        }

    /** Same for every spelling of the same name, such as "Rd" and "Road". */
    val titleKey: String? get() = title?.let { RoadData.normalizeName(it).ifEmpty { it } }

    companion object {
        fun of(way: RoadWay) = BookWay(
            id = way.id,
            highway = way.highway,
            oneway = way.oneway != 0,
            name = way.name,
            ref = way.ref,
            firstNode = way.firstNode,
            lastNode = way.lastNode,
            lats = way.lats,
            lngs = way.lngs
        )
    }
}

/** A road from end to end, as far as it was looked up. */
class WholeRoad(
    val ways: List<BookWay>,
    /** It goes on past the area that was looked at, so its full length isn't known. */
    val goesOn: Boolean
)

package com.kudari.app.data.roads

import com.kudari.app.speedlimit.RoadData
import com.kudari.app.speedlimit.RoadWay
import java.util.Locale
import kotlin.math.cos

/** Finds a road from end to end, starting from the part that was driven. */
object WholeRoadLookup {
    /** How far past the driven part to look, in degrees of latitude: about 15 miles. */
    private const val MARGIN_DEGREES = 0.22

    class Area(val south: Double, val west: Double, val north: Double, val east: Double) {
        fun contains(lat: Double, lng: Double) = lat in south..north && lng in west..east
    }

    fun areaAround(driven: List<BookWay>): Area {
        val south = driven.minOf { it.lats.min() }
        val north = driven.maxOf { it.lats.max() }
        val sideways = MARGIN_DEGREES / cos(Math.toRadians((south + north) / 2)).coerceAtLeast(0.2)
        return Area(
            south - MARGIN_DEGREES,
            driven.minOf { it.lngs.min() } - sideways,
            north + MARGIN_DEGREES,
            driven.maxOf { it.lngs.max() } + sideways
        )
    }

    /** The Overpass question for every road piece in [area] with one of the [driven] pieces' names. */
    fun query(driven: List<BookWay>, area: Area): String {
        val names = driven.mapNotNull { it.name }.distinct().take(MAX_NAMES)
        val filters = if (names.isNotEmpty()) {
            names.map { "[\"name\"=\"${quoted(it)}\"]" }
        } else {
            listOfNotNull(driven.first().ref).map { "[\"ref\"=\"${quoted(it)}\"]" }
        }
        val box = String.format(Locale.US, "(%.5f,%.5f,%.5f,%.5f)", area.south, area.west, area.north, area.east)
        return "[out:json][timeout:25];(" + filters.joinToString("") { "way[\"highway\"]$it$box;" } + ");out body geom qt;"
    }

    /** The pieces of [found] that connect to the driven ones, so a namesake across town stays out. */
    fun connected(driven: List<BookWay>, found: List<RoadWay>, area: Area): WholeRoad {
        val drivenIds = driven.mapTo(HashSet()) { it.id }
        val titles = driven.mapNotNullTo(HashSet()) { it.titleKey }
        val left = found.filterTo(ArrayList()) { BookWay.of(it).titleKey in titles }
        val road = ArrayList<RoadWay>()
        var edge = left.filter { it.id in drivenIds }
        while (edge.isNotEmpty()) {
            road += edge
            left.removeAll(edge.toSet())
            val from = edge
            edge = left.filter { way -> from.any { touches(it, way) } }
        }
        val goesOn = road.any { way -> way.lats.indices.any { !area.contains(way.lats[it], way.lngs[it]) } }
        return WholeRoad(road.map(BookWay::of), goesOn)
    }

    /** Roads often change name for a few meters at a junction, so nearly touching is enough. */
    private fun touches(a: RoadWay, b: RoadWay): Boolean =
        gap(a, b) <= MAX_GAP_METERS || gap(b, a) <= MAX_GAP_METERS

    private fun gap(a: RoadWay, b: RoadWay): Double = minOf(
        RoadData.project(b, a.lats.first(), a.lngs.first()).distanceMeters,
        RoadData.project(b, a.lats.last(), a.lngs.last()).distanceMeters
    )

    private fun quoted(text: String): String = text.replace("\\", "\\\\").replace("\"", "\\\"")

    private const val MAX_NAMES = 4
    private const val MAX_GAP_METERS = 80.0
}

package com.kudari.app.model

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Geometry for the Rally map's 3D world: pine trees scattered over open ground, fences and
 * guard rails along the road edges, and a checkered finish-line arch at the destination.
 *
 * MapLibre can only raise polygons straight up (`fill-extrusion`, with a base and a top height),
 * so every 3D object here is built from small extruded polygons: stacked hexagons for a pine,
 * thin floating strips for rails, small squares for posts, and floating blocks for the arch's
 * checkered banner. Everything is plain Kotlin so it runs off the main thread and can be tested.
 */
object RallyWorld {

    /** One extruded block: an outline in (lng, lat), raised from [base] to [height] meters. */
    data class Block(val ring: List<Pair<Double, Double>>, val base: Double, val height: Double, val color: String)

    /** A road from the map tiles. [points] are (lat, lng). */
    data class Road(val points: List<Pair<Double, Double>>, val cls: String)

    /** Something trees must not stand on, as an outline of (lat, lng). */
    data class Area(val ring: List<Pair<Double, Double>>)

    /** A place (food, gas, ...) at (lat, lng); shown as a small hut when it isn't inside a building. */
    data class Place(val lat: Double, val lng: Double, val category: PoiCategory)

    /** Full road width in meters per OpenMapTiles road class. The Rally style draws roads this wide. */
    fun roadWidthMeters(cls: String): Double = when (cls) {
        "motorway" -> 16.0
        "trunk", "primary" -> 12.0
        "secondary", "tertiary" -> 9.0
        "minor" -> 6.5
        else -> 4.5
    }

    /** Classes drawn as roads (and fenced) on the Rally map. */
    val drivableClasses = setOf(
        "motorway", "trunk", "primary", "secondary", "tertiary", "minor", "service", "track"
    )

    /**
     * The style sets road widths for latitude ~35°, so roads are really drawn a little wider or
     * narrower at other latitudes. This is that factor, so fences hug the drawn road edge.
     */
    fun drawnWidthScale(lat: Double): Double = cos(lat * PI / 180.0) / STYLE_COS_LAT

    const val STYLE_COS_LAT = 0.82

    private const val TREE_CELL_M = 15.0
    private const val POST_SPACING_M = 3.6

    // ---------------------------------------------------------------------------------------
    // Local flat projection (meters east / north of an origin), plenty accurate over a few km.

    private class Frame(val lat0: Double, val lng0: Double) {
        val mPerDegLat = 110_540.0
        val mPerDegLng = 111_320.0 * cos(lat0 * PI / 180.0)
        fun x(lng: Double) = (lng - lng0) * mPerDegLng
        fun y(lat: Double) = (lat - lat0) * mPerDegLat
        fun lng(x: Double) = lng0 + x / mPerDegLng
        fun lat(y: Double) = lat0 + y / mPerDegLat
    }

    private class Seg(val ax: Double, val ay: Double, val bx: Double, val by: Double, val halfWidth: Double, val cls: String) {
        val len = hypot(bx - ax, by - ay)
    }

    /** Segments bucketed on a coarse grid so "how close is the nearest road" stays cheap. */
    private class SegIndex(segs: List<Seg>, private val cell: Double = 40.0) {
        private val buckets = HashMap<Long, MutableList<Seg>>()
        init {
            for (s in segs) {
                val minX = floor((min(s.ax, s.bx) - s.halfWidth) / cell).toInt()
                val maxX = floor((max(s.ax, s.bx) + s.halfWidth) / cell).toInt()
                val minY = floor((min(s.ay, s.by) - s.halfWidth) / cell).toInt()
                val maxY = floor((max(s.ay, s.by) + s.halfWidth) / cell).toInt()
                for (cx in minX..maxX) for (cy in minY..maxY) {
                    buckets.getOrPut(key(cx, cy)) { ArrayList(4) }.add(s)
                }
            }
        }
        private fun key(cx: Int, cy: Int) = (cx.toLong() shl 32) xor (cy.toLong() and 0xffffffffL)

        /** True when (x, y) is within [margin] meters of the drawn edge of any road (other than [skip]). */
        fun nearRoad(x: Double, y: Double, margin: Double, skip: Seg? = null): Boolean {
            val cx = floor(x / cell).toInt()
            val cy = floor(y / cell).toInt()
            for (dx in -1..1) for (dy in -1..1) {
                val list = buckets[key(cx + dx, cy + dy)] ?: continue
                for (s in list) {
                    if (s === skip) continue
                    if (distToSeg(x, y, s) < s.halfWidth + margin) return true
                }
            }
            return false
        }
    }

    private fun distToSeg(px: Double, py: Double, s: Seg): Double {
        val vx = s.bx - s.ax
        val vy = s.by - s.ay
        val l2 = vx * vx + vy * vy
        val t = if (l2 <= 1e-9) 0.0 else (((px - s.ax) * vx + (py - s.ay) * vy) / l2).coerceIn(0.0, 1.0)
        return hypot(px - (s.ax + t * vx), py - (s.ay + t * vy))
    }

    private fun pointInRing(x: Double, y: Double, xs: DoubleArray, ys: DoubleArray): Boolean {
        var inside = false
        var j = xs.size - 1
        for (i in xs.indices) {
            if ((ys[i] > y) != (ys[j] > y) &&
                x < (xs[j] - xs[i]) * (y - ys[i]) / (ys[j] - ys[i]) + xs[i]
            ) inside = !inside
            j = i
        }
        return inside
    }

    /** Small deterministic hash -> [0, 1), so each spot always grows the same tree. */
    private fun hash01(a: Long, b: Long, salt: Int): Double {
        var h = a * 0x9E3779B97F4A7C15uL.toLong() xor (b * 0xC2B2AE3D27D4EB4FuL.toLong()) xor salt.toLong()
        h = (h xor (h ushr 31)) * 0xBF58476D1CE4E5B9uL.toLong()
        h = (h xor (h ushr 29)) * 0x94D049BB133111EBuL.toLong()
        h = h xor (h ushr 32)
        return ((h ushr 11).toDouble()) / (1L shl 53).toDouble()
    }

    // ---------------------------------------------------------------------------------------

    /**
     * Builds trees and fences around ([centerLat], [centerLng]).
     *
     * @param roads roads in view, from the map tiles
     * @param keepOut buildings and water: no trees there
     * @param treeRadiusM trees are placed within this distance of the center
     * @param fenceRadiusM fences are built along roads within this distance
     */
    fun buildScenery(
        roads: List<Road>,
        keepOut: List<Area>,
        centerLat: Double,
        centerLng: Double,
        treeRadiusM: Double = 420.0,
        fenceRadiusM: Double = 260.0,
        maxTrees: Int = 380,
        maxFencePieces: Int = 1200,
        buildings: List<Area> = emptyList(),
        places: List<Place> = emptyList(),
        cabinRadiusM: Double = 380.0,
        maxCabins: Int = 220
    ): List<Block> {
        // Anchor the frame to a rounded origin so tree spots don't shift while the camera moves.
        val f = Frame(floor(centerLat * 20.0) / 20.0, floor(centerLng * 20.0) / 20.0)
        val cx = f.x(centerLng)
        val cy = f.y(centerLat)
        val widthScale = drawnWidthScale(centerLat)

        val segs = ArrayList<Seg>()
        for (r in roads) {
            if (r.cls !in drivableClasses || r.points.size < 2) continue
            val half = roadWidthMeters(r.cls) * widthScale / 2.0
            for (i in 0 until r.points.size - 1) {
                val (la, lo) = r.points[i]
                val (lb, lob) = r.points[i + 1]
                val s = Seg(f.x(lo), f.y(la), f.x(lob), f.y(lb), half, r.cls)
                if (s.len < 0.5) continue
                // Skip segments far outside both radii.
                val mid = hypot((s.ax + s.bx) / 2 - cx, (s.ay + s.by) / 2 - cy)
                if (mid - s.len / 2 > treeRadiusM + 30.0) continue
                segs.add(s)
            }
        }
        val index = SegIndex(segs)

        val areas = keepOut.mapNotNull { a ->
            if (a.ring.size < 3) return@mapNotNull null
            val xs = DoubleArray(a.ring.size) { f.x(a.ring[it].second) }
            val ys = DoubleArray(a.ring.size) { f.y(a.ring[it].first) }
            AreaXY(xs, ys, xs.minOrNull()!! - 2.5, xs.maxOrNull()!! + 2.5, ys.minOrNull()!! - 2.5, ys.maxOrNull()!! + 2.5)
        }

        val out = ArrayList<Block>(maxTrees * 5 + maxFencePieces * 2 + maxCabins * 6)
        addFences(out, segs, index, f, cx, cy, fenceRadiusM, maxFencePieces)
        val huts = addCabins(out, buildings, places, index, f, cx, cy, cabinRadiusM, maxCabins)
        addTrees(out, index, areas + huts, f, cx, cy, treeRadiusM, maxTrees)
        return out
    }

    // ---------------------------------------------------------------------------------------
    // Houses and cabins

    private val WALL_COLORS = listOf(
        "#7A5233", // dark log
        "#8F633F", // light log
        "#9E2B25", // red barn
        "#E6DFD2", // white farmhouse
        "#D6C39C", // cream
        "#8B8782", // stone
        "#56704A"  // green cabin
    )
    private val ROOF_COLORS = listOf("#3A2E29", "#5B2C21", "#2E3A41", "#4A5937", "#6A4A2D", "#7A7A78")

    private fun categoryRoof(c: PoiCategory): String = when (c) {
        PoiCategory.FOOD_DRINK -> "#E2702A"
        PoiCategory.GAS -> "#2E9C59"
        PoiCategory.AUTO_PARTS -> "#3A7BD5"
        PoiCategory.SHOPPING -> "#E0B63A"
        PoiCategory.HEALTH -> "#D23A3A"
    }

    /**
     * Raises each building footprint into a little house: walls, then a roof built from stacked,
     * shrinking slabs (a gable for boxy footprints, a hip for odd shapes), sometimes a chimney.
     * Big footprints become low barns or lodges. A building holding a place gets that place's
     * color on its roof; places outside buildings get their own small hut. Returns the hut
     * outlines so trees keep clear of them.
     */
    private fun addCabins(
        out: MutableList<Block>,
        buildings: List<Area>,
        places: List<Place>,
        index: SegIndex,
        f: Frame,
        cx: Double,
        cy: Double,
        radius: Double,
        maxCabins: Int
    ): List<AreaXY> {
        class Fp(val xs: DoubleArray, val ys: DoubleArray, val mx: Double, val my: Double, val d: Double)
        val seen = HashSet<Long>()
        val fps = ArrayList<Fp>()
        for (b in buildings) {
            val ring = if (b.ring.size > 1 && b.ring.first() == b.ring.last()) b.ring.dropLast(1) else b.ring
            if (ring.size < 3) continue
            val xs = DoubleArray(ring.size) { f.x(ring[it].second) }
            val ys = DoubleArray(ring.size) { f.y(ring[it].first) }
            val mx = xs.average()
            val my = ys.average()
            val d = hypot(mx - cx, my - cy)
            if (d > radius) continue
            // Neighbouring tiles repeat buildings; keep one.
            if (!seen.add((Math.round(mx * 2) shl 32) xor (Math.round(my * 2) and 0xffffffffL))) continue
            fps.add(Fp(xs, ys, mx, my, d))
        }
        fps.sortBy { it.d }
        val kept = fps.take(maxCabins)

        val placeXY = places.map { Triple(f.x(it.lng), f.y(it.lat), it.category) }
        val housed = BooleanArray(placeXY.size)
        for (fp in kept) {
            var roofOverride: String? = null
            val minX = fp.xs.minOrNull()!!
            val maxX = fp.xs.maxOrNull()!!
            val minY = fp.ys.minOrNull()!!
            val maxY = fp.ys.maxOrNull()!!
            for (i in placeXY.indices) {
                val (px, py, cat) = placeXY[i]
                if (px in minX..maxX && py in minY..maxY && pointInRing(px, py, fp.xs, fp.ys)) {
                    housed[i] = true
                    if (roofOverride == null) roofOverride = categoryRoof(cat)
                }
            }
            addHouse(out, f, fp.xs, fp.ys, fp.mx, fp.my, roofOverride)
        }

        val huts = ArrayList<AreaXY>()
        for (i in placeXY.indices) {
            if (housed[i]) continue
            val (px, py, cat) = placeXY[i]
            if (hypot(px - cx, py - cy) > radius) continue
            if (index.nearRoad(px, py, 3.0)) continue
            if (huts.size >= 60) break
            huts.add(addPlaceHut(out, f, index, px, py, cat))
        }
        return huts
    }

    /** Gap left on each side of a footprint, so neighbouring buildings read as separate houses. */
    private const val HOUSE_INSET_M = 0.55

    /** Rows longer than this (and long and thin) are split into separate houses. */
    private const val ROW_MIN_LENGTH_M = 16.0
    private const val ROW_UNIT_M = 9.0

    private fun addHouse(out: MutableList<Block>, f: Frame, xs: DoubleArray, ys: DoubleArray, mx: Double, my: Double, roofOverride: String?) {
        val n = xs.size
        // Orientation from the longest edge.
        var bestLen = -1.0
        var ang = 0.0
        for (i in 0 until n) {
            val j = (i + 1) % n
            val l = hypot(xs[j] - xs[i], ys[j] - ys[i])
            if (l > bestLen) {
                bestLen = l
                ang = atan2(ys[j] - ys[i], xs[j] - xs[i])
            }
        }
        val ux = cos(ang)
        val uy = sin(ang)
        var u0 = Double.MAX_VALUE; var u1 = -Double.MAX_VALUE
        var v0 = Double.MAX_VALUE; var v1 = -Double.MAX_VALUE
        for (i in 0 until n) {
            val dx = xs[i] - mx
            val dy = ys[i] - my
            val u = dx * ux + dy * uy
            val v = -dx * uy + dy * ux
            u0 = min(u0, u); u1 = max(u1, u); v0 = min(v0, v); v1 = max(v1, v)
        }
        // Make u the long side.
        var flip = false
        if (v1 - v0 > u1 - u0) flip = true
        val boxArea = (u1 - u0) * (v1 - v0)
        if (boxArea < 4.0) return
        val area = abs(ringArea(xs, ys))
        val boxy = area / boxArea > 0.78

        /** A ring in footprint coordinates (a along the long side, b across it). */
        fun rect(a0: Double, a1: Double, b0: Double, b1: Double): List<Pair<Double, Double>> {
            fun pt(a: Double, b: Double): Pair<Double, Double> {
                val u = if (flip) b else a
                val v = if (flip) a else b
                return f.lng(mx + u * ux - v * uy) to f.lat(my + u * uy + v * ux)
            }
            return listOf(pt(a0, b0), pt(a1, b0), pt(a1, b1), pt(a0, b1), pt(a0, b0))
        }
        val a0 = if (flip) v0 else u0
        val a1 = if (flip) v1 else u1
        val b0 = if (flip) u0 else v0
        val b1 = if (flip) u1 else v1
        val length = a1 - a0
        val depth = b1 - b0
        val ix = Math.round(mx)
        val iy = Math.round(my)

        if (!boxy) {
            // Odd shapes: the real outline pulled in a little, with a flat roof and a small
            // rooftop box (stepped hips on concave shapes looked broken).
            val minSide = max(2.0, min(length, depth))
            val sc = (1.0 - 2 * HOUSE_INSET_M / minSide).coerceIn(0.6, 1.0)
            val ring = (0 until n).map { i -> f.lng(mx + (xs[i] - mx) * sc) to f.lat(my + (ys[i] - my) * sc) }
            val seed = hash01(ix, iy, 21)
            val wallH = if (area > 650.0) 5.5 + seed * 3.0 else 3.0 + seed * 2.0
            out.add(Block(ring + listOf(ring[0]), 0.0, wallH, pick(WALL_COLORS, seed)))
            val roof = roofOverride ?: pick(ROOF_COLORS, hash01(ix, iy, 22))
            out.add(Block(ring + listOf(ring[0]), wallH, wallH + 0.45, roof))
            val ac = (a0 + a1) / 2
            val bc = (b0 + b1) / 2
            val box = min(length, depth) * 0.18
            if (box > 0.8) out.add(Block(rect(ac - box, ac + box, bc - box, bc + box), wallH + 0.45, wallH + 1.6, roof))
            return
        }

        // Long thin rows (townhouses, strip buildings) become a row of separate houses.
        val units = if (length >= ROW_MIN_LENGTH_M && length / depth >= 1.9) {
            (length / ROW_UNIT_M).roundToIntSafe().coerceIn(2, 14)
        } else {
            1
        }
        val unitLen = length / units
        for (k in 0 until units) {
            val seed = hash01(ix * 31 + k, iy, 21)
            val ua = a0 + k * unitLen + HOUSE_INSET_M
            val ub = a0 + (k + 1) * unitLen - HOUSE_INSET_M
            val va = b0 + HOUSE_INSET_M
            val vb = b1 - HOUSE_INSET_M
            if (ub - ua < 1.5 || vb - va < 1.5) continue
            val big = (ub - ua) * (vb - va) > 650.0
            val wallH = if (big) 5.5 + seed * 2.5 else 2.8 + seed * 1.8
            val wall = if (big) (if (seed < 0.5) "#8A3A2A" else "#7B5A3C") else pick(WALL_COLORS, seed)
            val roof = roofOverride ?: pick(ROOF_COLORS, hash01(ix * 31 + k, iy, 22))
            out.add(Block(rect(ua, ub, va, vb), 0.0, wallH, wall))
            // Ridge runs along the unit's longer side.
            val ridgeAlongA = (ub - ua) >= (vb - va)
            addGable(out, ::rect, ua, ub, va, vb, wallH, roof, ridgeAlongA, steps = if (big) 3 else 4, low = big)
            if (!big && hash01(ix * 31 + k, iy, 23) < 0.4) {
                val cu = ua + (ub - ua) * 0.25
                val cv = va + (vb - va) * 0.3
                val top = wallH + min(ub - ua, vb - va) * 0.42 + 0.6
                out.add(Block(rect(cu - 0.35, cu + 0.35, cv - 0.35, cv + 0.35), wallH, top, "#6E625A"))
            }
        }
    }

    /** A stepped gable: slabs narrowing toward the ridge, with a small overhang on the bottom one. */
    private fun addGable(
        out: MutableList<Block>,
        rect: (Double, Double, Double, Double) -> List<Pair<Double, Double>>,
        a0: Double, a1: Double, b0: Double, b1: Double,
        wallH: Double, roof: String, ridgeAlongA: Boolean, steps: Int, low: Boolean
    ) {
        val span = if (ridgeAlongA) b1 - b0 else a1 - a0
        val rise = (span * (if (low) 0.18 else 0.42)).coerceIn(0.8, 4.0) / steps
        val over = 0.3
        for (k in 0 until steps) {
            val shrink = 1.0 - k.toDouble() / steps
            val base = wallH + k * rise
            val r = if (ridgeAlongA) {
                val half = (b1 - b0) / 2 * shrink + if (k == 0) over else 0.0
                val c = (b0 + b1) / 2
                rect(a0 - over, a1 + over, c - half, c + half)
            } else {
                val half = (a1 - a0) / 2 * shrink + if (k == 0) over else 0.0
                val c = (a0 + a1) / 2
                rect(c - half, c + half, b0 - over, b1 + over)
            }
            out.add(Block(r, base, base + rise, roof))
        }
    }

    private fun pick(list: List<String>, t: Double): String = list[(t * list.size).toInt().coerceIn(0, list.size - 1)]

    private fun Double.roundToIntSafe(): Int = Math.round(this).toInt()

    /** A small hut for a place that has no building on the map, roof in the place's color. */
    private fun addPlaceHut(out: MutableList<Block>, f: Frame, index: SegIndex, px: Double, py: Double, cat: PoiCategory): AreaXY {
        val ang = hash01(Math.round(px), Math.round(py), 31) * PI
        val ux = cos(ang)
        val uy = sin(ang)
        val hl = 3.6
        val hw = 2.6
        fun pt(u: Double, v: Double) = (px + u * ux - v * uy) to (py + u * uy + v * ux)
        fun ringOf(a0: Double, a1: Double, b0: Double, b1: Double): List<Pair<Double, Double>> =
            listOf(pt(a0, b0), pt(a1, b0), pt(a1, b1), pt(a0, b1), pt(a0, b0)).map { (x, y) -> f.lng(x) to f.lat(y) }
        val roof = categoryRoof(cat)
        out.add(Block(ringOf(-hl, hl, -hw, hw), 0.0, 3.0, "#7A5233"))
        for (k in 0 until 3) {
            val half = (hw + 0.3) * (1.0 - k / 3.0)
            out.add(Block(ringOf(-hl - 0.3, hl + 0.3, -half, half), 3.0 + k * 0.6, 3.6 + k * 0.6, roof))
        }
        if (cat == PoiCategory.GAS) {
            // Pump canopy on posts beside the hut.
            out.add(Block(ringOf(hl + 1.0, hl + 6.0, -hw - 0.5, hw + 0.5), 3.6, 4.0, roof))
            out.add(Block(ringOf(hl + 3.2, hl + 3.8, -0.3, 0.3), 0.0, 3.6, "#D8D8D8"))
        }
        val pts = listOf(pt(-hl - 2, -hw - 2), pt(hl + 7, -hw - 2), pt(hl + 7, hw + 2), pt(-hl - 2, hw + 2))
        val xs = DoubleArray(4) { pts[it].first }
        val ys = DoubleArray(4) { pts[it].second }
        return AreaXY(xs, ys, xs.minOrNull()!!, xs.maxOrNull()!!, ys.minOrNull()!!, ys.maxOrNull()!!)
    }

    private fun ringArea(xs: DoubleArray, ys: DoubleArray): Double {
        var a = 0.0
        for (i in xs.indices) {
            val j = (i + 1) % xs.size
            a += xs[i] * ys[j] - xs[j] * ys[i]
        }
        return a / 2
    }

    private class AreaXY(val xs: DoubleArray, val ys: DoubleArray, val minX: Double, val maxX: Double, val minY: Double, val maxY: Double)

    private fun addTrees(
        out: MutableList<Block>,
        index: SegIndex,
        areas: List<AreaXY>,
        f: Frame,
        cx: Double,
        cy: Double,
        radius: Double,
        maxTrees: Int
    ) {
        data class Spot(val x: Double, val y: Double, val d: Double, val size: Double, val shade: Int)
        val spots = ArrayList<Spot>()
        val c0x = floor((cx - radius) / TREE_CELL_M).toLong()
        val c1x = floor((cx + radius) / TREE_CELL_M).toLong()
        val c0y = floor((cy - radius) / TREE_CELL_M).toLong()
        val c1y = floor((cy + radius) / TREE_CELL_M).toLong()
        for (gx in c0x..c1x) for (gy in c0y..c1y) {
            // Clumpy forest: dense patches and open meadows.
            val clump = hash01(gx / 6, gy / 6, 7)
            val chance = if (clump > 0.45) 0.85 else 0.25
            if (hash01(gx, gy, 1) > chance) continue
            val x = (gx + 0.15 + 0.7 * hash01(gx, gy, 2)) * TREE_CELL_M
            val y = (gy + 0.15 + 0.7 * hash01(gx, gy, 3)) * TREE_CELL_M
            val d = hypot(x - cx, y - cy)
            if (d > radius) continue
            if (index.nearRoad(x, y, 4.5)) continue
            if (areas.any { a -> x in a.minX..a.maxX && y in a.minY..a.maxY && (pointInRing(x, y, a.xs, a.ys) || nearRingEdge(x, y, a)) }) continue
            spots.add(Spot(x, y, d, 0.75 + 0.55 * hash01(gx, gy, 4), (hash01(gx, gy, 5) * TREE_SHADES.size).toInt()))
        }
        spots.sortBy { it.d }
        for (s in spots.take(maxTrees)) addPine(out, f, s.x, s.y, s.size, TREE_SHADES[s.shade.coerceIn(0, TREE_SHADES.size - 1)])
    }

    /** Keeps trees from poking through building walls when their center is just outside. */
    private fun nearRingEdge(x: Double, y: Double, a: AreaXY): Boolean {
        val n = a.xs.size
        for (i in 0 until n) {
            val j = (i + 1) % n
            val vx = a.xs[j] - a.xs[i]
            val vy = a.ys[j] - a.ys[i]
            val l2 = vx * vx + vy * vy
            val t = if (l2 <= 1e-9) 0.0 else (((x - a.xs[i]) * vx + (y - a.ys[i]) * vy) / l2).coerceIn(0.0, 1.0)
            if (hypot(x - (a.xs[i] + t * vx), y - (a.ys[i] + t * vy)) < 2.5) return true
        }
        return false
    }

    private val TREE_SHADES = listOf("#1F3D1E", "#244522", "#2A4F26", "#1B361C", "#305628")
    private const val TRUNK = "#4A3424"

    private fun addPine(out: MutableList<Block>, f: Frame, x: Double, y: Double, s: Double, green: String) {
        out.add(Block(polygon(f, x, y, 0.32 * s, 6, 0.0), 0.0, 2.0 * s, TRUNK))
        // Stacked, shrinking tiers read as a conifer from the tilted camera.
        out.add(Block(polygon(f, x, y, 2.7 * s, 7, 0.3), 1.6 * s, 4.4 * s, green))
        out.add(Block(polygon(f, x, y, 2.0 * s, 7, 0.9), 4.0 * s, 6.8 * s, green))
        out.add(Block(polygon(f, x, y, 1.25 * s, 6, 0.2), 6.4 * s, 9.0 * s, green))
        out.add(Block(polygon(f, x, y, 0.5 * s, 5, 0.6), 8.6 * s, 10.6 * s, green))
    }

    private fun polygon(f: Frame, x: Double, y: Double, r: Double, sides: Int, rot: Double): List<Pair<Double, Double>> {
        val ring = ArrayList<Pair<Double, Double>>(sides + 1)
        for (i in 0 until sides) {
            val a = rot + 2 * PI * i / sides
            ring.add(f.lng(x + r * cos(a)) to f.lat(y + r * sin(a)))
        }
        ring.add(ring[0])
        return ring
    }

    private const val WOOD_RAIL = "#8B6B47"
    private const val WOOD_POST = "#6A4E33"
    private const val STEEL_RAIL = "#B9C0C7"
    private const val STEEL_POST = "#7C858F"

    private fun addFences(
        out: MutableList<Block>,
        segs: List<Seg>,
        index: SegIndex,
        f: Frame,
        cx: Double,
        cy: Double,
        radius: Double,
        maxPieces: Int
    ) {
        data class Piece(val d: Double, val blocks: List<Block>)
        val pieces = ArrayList<Piece>()
        for (s in segs) {
            val ux = (s.bx - s.ax) / s.len
            val uy = (s.by - s.ay) / s.len
            val nx = -uy
            val ny = ux
            val steel = s.cls in setOf("motorway", "trunk", "primary")
            val offset = s.halfWidth + 1.4
            val steps = max(1, (s.len / POST_SPACING_M).toInt())
            val stepLen = s.len / steps
            for (side in intArrayOf(-1, 1)) {
                val ox = nx * offset * side
                val oy = ny * offset * side
                for (k in 0 until steps) {
                    val t0 = k * stepLen
                    val t1 = t0 + stepLen
                    val x0 = s.ax + ux * t0 + ox
                    val y0 = s.ay + uy * t0 + oy
                    val x1 = s.ax + ux * t1 + ox
                    val y1 = s.ay + uy * t1 + oy
                    val mx = (x0 + x1) / 2
                    val my = (y0 + y1) / 2
                    val d = hypot(mx - cx, my - cy)
                    if (d > radius) continue
                    // Leave gaps where the fence would cross another road (junctions, driveways).
                    if (index.nearRoad(x0, y0, 0.8, s) || index.nearRoad(x1, y1, 0.8, s)) continue
                    val blocks = ArrayList<Block>(3)
                    if (steel) {
                        blocks.add(Block(strip(f, x0, y0, x1, y1, 0.10), 0.48, 0.78, STEEL_RAIL))
                        blocks.add(Block(square(f, x0, y0, 0.14), 0.0, 0.82, STEEL_POST))
                    } else {
                        blocks.add(Block(strip(f, x0, y0, x1, y1, 0.09), 0.42, 0.56, WOOD_RAIL))
                        blocks.add(Block(strip(f, x0, y0, x1, y1, 0.09), 0.86, 1.0, WOOD_RAIL))
                        blocks.add(Block(square(f, x0, y0, 0.13), 0.0, 1.12, WOOD_POST))
                    }
                    pieces.add(Piece(d, blocks))
                }
            }
        }
        pieces.sortBy { it.d }
        for (p in pieces.take(maxPieces)) out.addAll(p.blocks)
    }

    private fun strip(f: Frame, x0: Double, y0: Double, x1: Double, y1: Double, halfW: Double): List<Pair<Double, Double>> {
        val len = hypot(x1 - x0, y1 - y0).coerceAtLeast(1e-6)
        val nx = -(y1 - y0) / len * halfW
        val ny = (x1 - x0) / len * halfW
        return listOf(
            f.lng(x0 + nx) to f.lat(y0 + ny),
            f.lng(x1 + nx) to f.lat(y1 + ny),
            f.lng(x1 - nx) to f.lat(y1 - ny),
            f.lng(x0 - nx) to f.lat(y0 - ny),
            f.lng(x0 + nx) to f.lat(y0 + ny)
        )
    }

    private fun square(f: Frame, x: Double, y: Double, h: Double): List<Pair<Double, Double>> = listOf(
        f.lng(x - h) to f.lat(y - h),
        f.lng(x + h) to f.lat(y - h),
        f.lng(x + h) to f.lat(y + h),
        f.lng(x - h) to f.lat(y + h),
        f.lng(x - h) to f.lat(y - h)
    )

    // ---------------------------------------------------------------------------------------

    /**
     * A finish-line arch across the road at ([lat], [lng]): two red-and-white pillars and a
     * checkered banner. [headingDeg] is the direction of travel arriving there (0 = north).
     * [grow] runs 0..1 (a little over 1 for the pop overshoot) and scales the heights.
     */
    fun finishArch(lat: Double, lng: Double, headingDeg: Double, roadWidthM: Double, grow: Double): List<Block> {
        val g = grow.coerceIn(0.0, 1.25)
        if (g <= 0.001) return emptyList()
        val f = Frame(lat, lng)
        val h = headingDeg * PI / 180.0
        // Forward (travel) and across-road unit vectors in east/north meters.
        val fx = sin(h)
        val fy = cos(h)
        val ax = fy
        val ay = -fx
        val half = max(5.0, roadWidthM / 2.0 + 2.0)
        val top = 7.4 * g
        val bannerBase = 5.6 * g
        val mid = (bannerBase + top) / 2
        val out = ArrayList<Block>()

        fun box(cxm: Double, cym: Double, along: Double, across: Double, base: Double, height: Double, color: String) {
            // along = half size in travel direction, across = half size across the road.
            val pts = listOf(
                cxm + fx * along + ax * across to cym + fy * along + ay * across,
                cxm + fx * along - ax * across to cym + fy * along - ay * across,
                cxm - fx * along - ax * across to cym - fy * along - ay * across,
                cxm - fx * along + ax * across to cym - fy * along + ay * across
            )
            val ring = pts.map { (x, y) -> f.lng(x) to f.lat(y) } + listOf(f.lng(pts[0].first) to f.lat(pts[0].second))
            out.add(Block(ring, base, height, color))
        }

        // Pillars with red and white bands.
        for (side in intArrayOf(-1, 1)) {
            val px = ax * (half + 0.6) * side
            val py = ay * (half + 0.6) * side
            val bands = 6
            for (b in 0 until bands) {
                val b0 = top * b / bands
                val b1 = top * (b + 1) / bands
                box(px, py, 0.6, 0.6, b0, b1, if (b % 2 == 0) "#D7261E" else "#F4F4F4")
            }
        }
        // Checkered banner: two rows of alternating black and white blocks across the road.
        val cols = max(8, ((half * 2) / 1.0).toInt())
        val cellW = (half * 2 + 1.2) / cols
        for (c in 0 until cols) {
            val offset = -half - 0.6 + cellW * (c + 0.5)
            val bx = ax * offset
            val by = ay * offset
            box(bx, by, 0.35, cellW / 2, bannerBase, mid, if (c % 2 == 0) "#111111" else "#FAFAFA")
            box(bx, by, 0.35, cellW / 2, mid, top, if (c % 2 == 0) "#FAFAFA" else "#111111")
        }
        return out
    }

    /** Heading in degrees (0 = north, clockwise) from (lat1, lng1) to (lat2, lng2). */
    fun headingDeg(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dy = (lat2 - lat1) * 110_540.0
        val dx = (lng2 - lng1) * 111_320.0 * cos(lat1 * PI / 180.0)
        if (abs(dx) < 1e-9 && abs(dy) < 1e-9) return 0.0
        val deg = atan2(dx, dy) * 180.0 / PI
        return (deg + 360.0) % 360.0
    }

    /** Pop-up curve for the arch: grows past full size, then settles (ease-out-back). */
    fun popCurve(t: Double): Double {
        val x = t.coerceIn(0.0, 1.0)
        val c1 = 1.70158
        val c3 = c1 + 1
        val p = x - 1
        return 1 + c3 * p * p * p + c1 * p * p
    }
}

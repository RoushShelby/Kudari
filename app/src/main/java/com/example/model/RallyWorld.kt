package com.example.model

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
        maxFencePieces: Int = 1400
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

        val out = ArrayList<Block>(maxTrees * 5 + maxFencePieces * 2)
        addFences(out, segs, index, f, cx, cy, fenceRadiusM, maxFencePieces)
        addTrees(out, index, areas, f, cx, cy, treeRadiusM, maxTrees)
        return out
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

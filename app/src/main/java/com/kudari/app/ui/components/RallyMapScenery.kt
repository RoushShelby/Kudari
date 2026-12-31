package com.kudari.app.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameMillis
import com.kudari.app.data.MapLibreStyleBuilder
import com.kudari.app.model.MapPoiItem
import com.kudari.app.model.RallyWorld
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.VectorSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.MultiLineString
import org.maplibre.geojson.MultiPolygon
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.random.Random

/**
 * Procedural textures for the Rally map (drawn in code, no image assets): a gravel road surface
 * with two worn wheel tracks, and a grass ground. Both tile seamlessly.
 */
object RallyTextures {
    private val cache = HashMap<String, Bitmap>()

    fun dirt(dark: Boolean): Bitmap = cache.getOrPut("dirt_$dark") {
        val w = 128
        val h = 64
        val base = if (dark) intArrayOf(104, 86, 62) else intArrayOf(172, 144, 106)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val rnd = Random(7)
        val px = IntArray(w * h)
        for (y in 0 until h) {
            // Wheel tracks: two slightly darker, smoother bands along the road.
            val v = y.toFloat() / h
            val inTrack = v in 0.24f..0.38f || v in 0.62f..0.76f
            val trackShade = if (inTrack) -16 else 0
            val grain = if (inTrack) 8 else 18
            for (x in 0 until w) {
                val n = rnd.nextInt(-grain, grain + 1) + trackShade
                px[y * w + x] = rgb(base[0] + n, base[1] + n, base[2] + n - 2)
            }
        }
        bmp.setPixels(px, 0, w, 0, 0, w, h)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        // Pebbles, lighter and darker, wrapped across the tile edges so it repeats cleanly.
        repeat(220) {
            val x = rnd.nextFloat() * w
            val y = rnd.nextFloat() * h
            val r = 0.5f + rnd.nextFloat() * 1.3f
            val d = if (rnd.nextBoolean()) 38 else -34
            paint.color = rgb(base[0] + d, base[1] + d, base[2] + d)
            paint.alpha = 190 + rnd.nextInt(60)
            for (ox in -1..1) for (oy in -1..1) canvas.drawCircle(x + ox * w, y + oy * h, r, paint)
        }
        bmp
    }

    fun grass(dark: Boolean): Bitmap = cache.getOrPut("grass_$dark") {
        val s = 128
        val base = if (dark) intArrayOf(36, 54, 28) else intArrayOf(104, 136, 64)
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val rnd = Random(11)
        val px = IntArray(s * s)
        for (i in px.indices) {
            val n = rnd.nextInt(-10, 11)
            px[i] = rgb(base[0] + n, base[1] + n + rnd.nextInt(-4, 5), base[2] + n)
        }
        bmp.setPixels(px, 0, s, 0, 0, s, s)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 1f; strokeCap = Paint.Cap.ROUND }
        // Short blades and darker tufts.
        repeat(900) {
            val x = rnd.nextFloat() * s
            val y = rnd.nextFloat() * s
            val len = 1.5f + rnd.nextFloat() * 3f
            val lean = rnd.nextFloat() * 2f - 1f
            val d = if (rnd.nextInt(3) == 0) -26 else 22
            paint.color = rgb(base[0] + d / 2, base[1] + d, base[2] + d / 3)
            paint.alpha = 150 + rnd.nextInt(90)
            for (ox in -1..1) for (oy in -1..1) {
                canvas.drawLine(x + ox * s, y + oy * s, x + ox * s + lean, y + oy * s - len, paint)
            }
        }
        // Larger tile on screen: treat the bitmap as 1.5x density.
        bmp.density = 240
        bmp
    }

    private fun rgb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
}

private fun blocksToCollection(blocks: List<RallyWorld.Block>): FeatureCollection =
    FeatureCollection.fromFeatures(
        blocks.map { b ->
            Feature.fromGeometry(
                Polygon.fromLngLats(listOf(b.ring.map { (lng, lat) -> Point.fromLngLat(lng, lat) }))
            ).apply {
                addNumberProperty("b", b.base)
                addNumberProperty("h", b.height)
                addStringProperty("color", b.color)
            }
        }
    )

private val EMPTY_COLLECTION: FeatureCollection = FeatureCollection.fromFeatures(emptyList())

/** Where the finish arch goes: the end of the route, facing the way the route arrives. */
data class RallyFinishTarget(val lat: Double, val lng: Double, val headingDeg: Double)

/**
 * Keeps the Rally map's 3D world up to date: rebuilds trees and fences around the camera when it
 * moves (only at street zoom), and pops the finish arch up at [finish] when a route is set.
 * Does nothing unless [active] (the Rally map is showing).
 */
@Composable
internal fun RallyMapSceneryEffects(
    bridge: MapLibreCameraBridge,
    cameraState: MapCameraState,
    active: Boolean,
    styleVersion: Int,
    finish: RallyFinishTarget?,
    places: List<MapPoiItem> = emptyList()
) {
    val placesState = rememberUpdatedState(places)
    LaunchedEffect(active, styleVersion) {
        if (active) keepRallyScenery(bridge, cameraState) { placesState.value }
    }

    LaunchedEffect(active, styleVersion, finish) {
        // Wait for the style that holds the finish source.
        var source: GeoJsonSource? = null
        while (isActive && source == null) {
            val style = bridge.map?.style
            source = if (style != null && style.isFullyLoaded) {
                style.getSourceAs(MapLibreStyleBuilder.SOURCE_RALLY_FINISH)
            } else {
                null
            }
            if (source == null) {
                if (!active) return@LaunchedEffect
                delay(200L)
            }
        }
        val src = source ?: return@LaunchedEffect
        if (!active || finish == null) {
            src.setGeoJson(EMPTY_COLLECTION)
            return@LaunchedEffect
        }
        // Pop up: grow past full height, then settle.
        val durationMs = 750L
        var start = 0L
        var done = false
        while (isActive && !done) {
            withFrameMillis { ms ->
                if (start == 0L) start = ms
                val t = ((ms - start).toDouble() / durationMs).coerceIn(0.0, 1.0)
                val grow = RallyWorld.popCurve(t)
                src.setGeoJson(
                    blocksToCollection(RallyWorld.finishArch(finish.lat, finish.lng, finish.headingDeg, 9.0, grow))
                )
                done = t >= 1.0
            }
        }
    }
}

/** Rebuilds the trees and fences around the camera as it moves, until cancelled. */
internal suspend fun keepRallyScenery(
    bridge: MapLibreCameraBridge,
    cameraState: MapCameraState,
    places: () -> List<MapPoiItem>
) {
    var lastLat = Double.NaN
    var lastLng = Double.NaN
    var lastBuildMs = 0L
    var showing = false
    var lastPlaces: List<MapPoiItem>? = null
    var rebuildsHere = 0
    while (currentCoroutineContext().isActive) {
        delay(700L)
        val style = bridge.map?.style ?: continue
        if (!style.isFullyLoaded) continue
        val scenery = style.getSourceAs<GeoJsonSource>(MapLibreStyleBuilder.SOURCE_RALLY_SCENERY) ?: continue
        val glZoom = cameraState.zoomLevel - 1.0
        if (glZoom < MapLibreStyleBuilder.RALLY_SCENERY_MIN_ZOOM - 0.2) {
            if (showing) {
                scenery.setGeoJson(EMPTY_COLLECTION)
                showing = false
                lastLat = Double.NaN
            }
            continue
        }
        val lat = cameraState.centerLat
        val lng = cameraState.centerLng
        val movedM = if (lastLat.isNaN()) Double.MAX_VALUE else hypot(
            (lat - lastLat) * 110_540.0,
            (lng - lastLng) * 111_320.0 * cos(Math.toRadians(lat))
        )
        val now = System.currentTimeMillis()
        // Rebuild after a real move, and now and then while new tiles stream in.
        val currentPlaces = places()
        // Rebuild after a real move. When parked, rebuild a few more times while new tiles stream
        // in, then stop: rebuilding the same scenery forever only heats the phone.
        if (movedM < 70.0 && currentPlaces == lastPlaces &&
            (now - lastBuildMs < 6_000L || rebuildsHere >= 3)
        ) continue
        rebuildsHere = if (movedM < 70.0) rebuildsHere + 1 else 0
        val tiles = style.getSourceAs<VectorSource>(MapLibreStyleBuilder.VECTOR_SOURCE_ID) ?: continue
        // Only the tile query has to run on the main thread; sorting through thousands of
        // features is done in the background so it can't drop frames while driving fast.
        val raw = try {
            queryTileFeatures(tiles)
        } catch (e: Exception) {
            Log.d("RallyMap", "Scenery read skipped: ${e.message}")
            continue
        }
        val (roads, water, buildings) = try {
            withContext(Dispatchers.Default) { readTileGeometry(raw, lat, lng) }
        } catch (e: Exception) {
            Log.d("RallyMap", "Scenery read skipped: ${e.message}")
            continue
        }
        val blocks = withContext(Dispatchers.Default) {
            RallyWorld.buildScenery(
                roads = roads,
                keepOut = water + buildings,
                centerLat = lat,
                centerLng = lng,
                buildings = buildings,
                places = currentPlaces.map { RallyWorld.Place(it.lat, it.lng, it.category) }
            )
        }
        val collection = withContext(Dispatchers.Default) { blocksToCollection(blocks) }
        val current = bridge.map?.style ?: continue
        if (!current.isFullyLoaded) continue
        current.getSourceAs<GeoJsonSource>(MapLibreStyleBuilder.SOURCE_RALLY_SCENERY)?.setGeoJson(collection)
        showing = true
        lastLat = lat
        lastLng = lng
        lastBuildMs = now
        lastPlaces = currentPlaces
    }
}

/** Stands the finish arch at [finish], or takes it away. False while the map isn't ready for it. */
internal fun setRallyFinish(bridge: MapLibreCameraBridge, finish: RallyFinishTarget?): Boolean {
    val style = bridge.map?.style?.takeIf { it.isFullyLoaded } ?: return false
    val source = style.getSourceAs<GeoJsonSource>(MapLibreStyleBuilder.SOURCE_RALLY_FINISH) ?: return false
    source.setGeoJson(
        if (finish == null) EMPTY_COLLECTION
        else blocksToCollection(RallyWorld.finishArch(finish.lat, finish.lng, finish.headingDeg, 9.0, 1.0))
    )
    return true
}

/** Raw features from the loaded map tiles. MapLibre needs this call on the main thread. */
private class TileFeatures(
    val transportation: List<Feature>,
    val building: List<Feature>,
    val water: List<Feature>
)

private fun queryTileFeatures(tiles: VectorSource) = TileFeatures(
    transportation = tiles.querySourceFeatures(arrayOf("transportation"), null),
    building = tiles.querySourceFeatures(arrayOf("building"), null),
    water = tiles.querySourceFeatures(arrayOf("water"), null)
)

/** Roads, water and buildings near the camera, from [raw] tile features. Safe off the main thread. */
private fun readTileGeometry(
    raw: TileFeatures,
    lat: Double,
    lng: Double
): Triple<List<RallyWorld.Road>, List<RallyWorld.Area>, List<RallyWorld.Area>> {
    val maxDegLat = 650.0 / 110_540.0
    val maxDegLng = 650.0 / (111_320.0 * cos(Math.toRadians(lat)))
    fun near(p: Point) = abs(p.latitude() - lat) < maxDegLat && abs(p.longitude() - lng) < maxDegLng

    val roads = ArrayList<RallyWorld.Road>()
    val seenRoads = HashSet<String>()
    for (f in raw.transportation) {
        val cls = if (f.hasNonNullValueForProperty("class")) f.getStringProperty("class") else continue
        if (cls !in RallyWorld.drivableClasses) continue
        if (f.hasNonNullValueForProperty("brunnel") && f.getStringProperty("brunnel") == "tunnel") continue
        val lines: List<List<Point>> = when (val g = f.geometry()) {
            is LineString -> listOf(g.coordinates())
            is MultiLineString -> g.coordinates()
            else -> emptyList()
        }
        for (line in lines) {
            if (line.size < 2 || line.none { near(it) }) continue
            // Neighbouring tiles repeat the same road; keep one copy.
            val key = "${cls}_${line.first().latitude().toFloat()}_${line.first().longitude().toFloat()}_${line.size}"
            if (!seenRoads.add(key)) continue
            roads.add(RallyWorld.Road(line.map { it.latitude() to it.longitude() }, cls))
        }
    }

    val water = ArrayList<RallyWorld.Area>()
    val buildings = ArrayList<RallyWorld.Area>()
    for (layer in arrayOf("building", "water")) {
        val areas = if (layer == "water") water else buildings
        for (f in if (layer == "water") raw.water else raw.building) {
            val rings: List<List<Point>> = when (val g = f.geometry()) {
                is Polygon -> g.coordinates().take(1)
                is MultiPolygon -> g.coordinates().mapNotNull { it.firstOrNull() }
                else -> emptyList()
            }
            for (ring in rings) {
                if (ring.size < 3) continue
                // Keep big areas (lakes) whose outline is far away but which still cover the view.
                var minLat = Double.MAX_VALUE; var maxLat = -Double.MAX_VALUE
                var minLng = Double.MAX_VALUE; var maxLng = -Double.MAX_VALUE
                for (p in ring) {
                    minLat = minOf(minLat, p.latitude()); maxLat = maxOf(maxLat, p.latitude())
                    minLng = minOf(minLng, p.longitude()); maxLng = maxOf(maxLng, p.longitude())
                }
                if (maxLat < lat - maxDegLat || minLat > lat + maxDegLat ||
                    maxLng < lng - maxDegLng || minLng > lng + maxDegLng
                ) continue
                areas.add(RallyWorld.Area(ring.map { it.latitude() to it.longitude() }))
                if (areas.size > 2500) break
            }
        }
    }
    return Triple(roads, water, buildings)
}

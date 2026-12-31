package com.kudari.app.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.util.Log
import android.util.LruCache
import androidx.compose.ui.graphics.toArgb
import com.kudari.app.model.PoiCategory
import com.kudari.app.model.VectorMapTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import kotlin.math.atan2
import kotlin.math.hypot

enum class VectorRoadTier(val drawOrder: Int) {
    RAIL(0),
    PATH(1),
    SERVICE(2),
    MINOR(3),
    TERTIARY(4),
    SECONDARY(5),
    PRIMARY(6),
    TRUNK(7),
    MOTORWAY(8)
}

/**
 * Compact normalized [0f..1f] geometry inside a single Mapbox Vector Tile (MVT).
 * `coords` stores interleaved [x0, y0, x1, y1, ...].
 */
data class VectorPolygonFeature(
    val rings: List<FloatArray>
)

data class VectorRoadFeature(
    val tier: VectorRoadTier,
    val lines: List<FloatArray>
)

/**
 * Road label with pre-computed normalized anchor point and orientation angle so the UI thread
 * does zero trigonometry or segment scanning while panning/zooming.
 */
data class VectorRoadLabel(
    val text: String,
    val ref: String?,
    val tier: VectorRoadTier,
    val anchorX: Float,
    val anchorY: Float,
    val angleDeg: Float,
    val bestSegNormLen: Float
)

data class VectorPlaceLabel(
    val text: String,
    val rank: Int,
    val x: Float,
    val y: Float
)

data class VectorPoiFeature(
    val name: String,
    val category: PoiCategory,
    val rank: Int,
    val x: Float,
    val y: Float
)

data class DecodedVectorTile(
    val z: Int,
    val x: Int,
    val y: Int,
    val waterPolygons: List<VectorPolygonFeature>,
    val waterways: List<FloatArray>,
    val parkPolygons: List<VectorPolygonFeature>,
    val buildingPolygons: List<VectorPolygonFeature>,
    val roads: List<VectorRoadFeature>,
    val roadLabels: List<VectorRoadLabel>,
    val placeLabels: List<VectorPlaceLabel>,
    val pois: List<VectorPoiFeature> = emptyList()
)

data class FallbackTileBitmap(
    val bitmap: Bitmap,
    val srcRect: Rect
)

/**
 * Pure Kotlin Mapbox Vector Tile (.pbf / MVT v2.1) client, protobuf decoder, and offscreen
 * high-DPI tile rasterizer powered by OpenFreeMap (100% free, keyless OpenStreetMap vector tiles).
 *
 * Every tile's static vector geometry (parks, water, buildings, road casings & fills) is rasterized
 * once on Dispatchers.Default into a crisp 512x512 hardware-uploadable Bitmap and cached in RAM so
 * panning and zooming run at a locked 60 FPS with zero per-frame Path allocations on the UI thread.
 */
class VectorMapTileEngine(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build(),
    private val nowMs: () -> Long = System::currentTimeMillis
) {
    companion object {
        /** Wait this long before asking again which map is current. */
        internal const val TEMPLATE_RETRY_MS = 30_000L
        const val MAX_VECTOR_ZOOM = 14
        const val RENDER_TILE_PX = 512
        private const val TILEJSON_URL = "https://tiles.openfreemap.org/planet"
        private const val FALLBACK_TILE_TEMPLATE =
            "https://tiles.openfreemap.org/planet/20261122_124456_pt/{z}/{x}/{y}.pbf"
    }

    private val templateLock = Any()

    @Volatile
    private var resolvedTileTemplate: String? = null
    private var templateRetryAtMs = 0L

    private val decodedCache = object : LruCache<String, DecodedVectorTile>(96) {}

    // Cache up to ~48 crisp 512x512 RGB_565 bitmaps (~24 MB total, fast GPU upload & low memory)
    private val bitmapCache = object : LruCache<String, Bitmap>(64) {}

    private val inFlightDecode = ConcurrentHashMap.newKeySet<String>()
    private val inFlightRender = ConcurrentHashMap.newKeySet<String>()

    fun getCachedTile(z: Int, x: Int, y: Int): DecodedVectorTile? =
        decodedCache.get(decodeKey(z, x, y))

    fun getRenderedBitmap(styleKey: String, z: Int, x: Int, y: Int): Bitmap? =
        bitmapCache.get(bitmapKey(styleKey, z, x, y))

    fun isRenderPending(styleKey: String, z: Int, x: Int, y: Int): Boolean =
        inFlightRender.contains(bitmapKey(styleKey, z, x, y))

    /**
     * Finds an already-rendered ancestor tile (1 or 2 zoom levels up) to display seamlessly
     * as a placeholder while the exact zoom tile downloads and rasterizes.
     */
    fun findFallbackBitmap(styleKey: String, z: Int, x: Int, y: Int): FallbackTileBitmap? {
        for (dz in 1..2) {
            val pz = z - dz
            if (pz < 2) break
            val scale = 1 shl dz
            val px = x shr dz
            val py = y shr dz
            val bmp = bitmapCache.get(bitmapKey(styleKey, pz, px, py)) ?: continue
            val subX = x and (scale - 1)
            val subY = y and (scale - 1)
            val step = bmp.width / scale
            val left = subX * step
            val top = subY * step
            return FallbackTileBitmap(
                bitmap = bmp,
                srcRect = Rect(left, top, left + step, top + step)
            )
        }
        return null
    }

    /**
     * Fetches (if needed) and rasterizes a vector tile for [styleKey] & [theme] entirely off
     * the main thread. Returns true if a new bitmap became ready and the map should invalidate.
     */
    suspend fun fetchAndRenderTile(
        styleKey: String,
        theme: VectorMapTheme,
        z: Int,
        x: Int,
        y: Int
    ): Boolean {
        val bKey = bitmapKey(styleKey, z, x, y)
        if (bitmapCache.get(bKey) != null) return false
        if (!inFlightRender.add(bKey)) return false

        return try {
            val decoded = decodedCache.get(decodeKey(z, x, y)) ?: fetchTile(z, x, y)
            if (decoded == null) return false

            val rendered = withContext(Dispatchers.Default) {
                rasterizeVectorTile(decoded, theme)
            }
            bitmapCache.put(bKey, rendered)
            true
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.d("VectorMapEngine", "Tile rasterize skipped ($z/$x/$y): ${e.message}")
            false
        } finally {
            inFlightRender.remove(bKey)
        }
    }

    suspend fun fetchTile(z: Int, x: Int, y: Int): DecodedVectorTile? {
        val key = decodeKey(z, x, y)
        decodedCache.get(key)?.let { return it }
        if (!inFlightDecode.add(key)) return null

        return withContext(Dispatchers.IO) {
            try {
                val template = ensureTileTemplate()
                val url = template
                    .replace("{z}", z.toString())
                    .replace("{x}", x.toString())
                    .replace("{y}", y.toString())

                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", AppIdentity.USER_AGENT)
                    .build()

                client.newCall(req).execute().use { response ->
                    if (!response.isSuccessful) return@withContext null
                    val rawBytes = response.body?.bytes() ?: return@withContext null
                    if (rawBytes.isEmpty()) return@withContext null
                    val bytes = maybeGunzip(rawBytes)
                    val decoded = decodeMvtTile(z, x, y, bytes)
                    decodedCache.put(key, decoded)
                    decoded
                }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Log.d("VectorMapEngine", "MVT fetch skipped ($z/$x/$y): ${e.message}")
                null
            } finally {
                inFlightDecode.remove(key)
            }
        }
    }

    /**
     * Renders a single DecodedVectorTile into an opaque 512x512 RGB_565 Bitmap (512 KB per tile,
     * 2x retina crispness) using batched native android.graphics.Path draws.
     */
    private fun rasterizeVectorTile(tile: DecodedVectorTile, theme: VectorMapTheme): Bitmap {
        val sizePx = RENDER_TILE_PX
        val scale = sizePx.toFloat()
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.RGB_565)
        val canvas = Canvas(bitmap)

        // 1. Clean ground fill
        canvas.drawColor(theme.ground.toArgb())

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        // 2. Parks & greenery (single batched Path -> 2 draw calls total!)
        if (tile.parkPolygons.isNotEmpty()) {
            val parkPath = Path()
            for (poly in tile.parkPolygons) {
                appendPolygonToNativePath(parkPath, poly.rings, scale)
            }
            fillPaint.color = theme.park.toArgb()
            canvas.drawPath(parkPath, fillPaint)
            strokePaint.color = theme.parkRim.toArgb()
            strokePaint.strokeWidth = 1.6f
            canvas.drawPath(parkPath, strokePaint)
        }

        // 3. Water polygons & rivers (batched)
        if (tile.waterPolygons.isNotEmpty()) {
            val waterPath = Path()
            for (poly in tile.waterPolygons) {
                appendPolygonToNativePath(waterPath, poly.rings, scale)
            }
            fillPaint.color = theme.water.toArgb()
            canvas.drawPath(waterPath, fillPaint)
            strokePaint.color = theme.waterRim.toArgb()
            strokePaint.strokeWidth = 2.0f
            canvas.drawPath(waterPath, strokePaint)
        }
        if (tile.waterways.isNotEmpty()) {
            val riverPath = Path()
            for (line in tile.waterways) {
                appendLineToNativePath(riverPath, line, scale)
            }
            strokePaint.color = theme.water.toArgb()
            strokePaint.strokeWidth = 4.5f
            canvas.drawPath(riverPath, strokePaint)
        }

        // 4. Clean building footprints at close zooms (single batched Path -> 2 draw calls!)
        if (tile.z >= 13 && tile.buildingPolygons.isNotEmpty()) {
            val bldgPath = Path()
            for (bldg in tile.buildingPolygons) {
                appendPolygonToNativePath(bldgPath, bldg.rings, scale)
            }
            fillPaint.color = theme.buildingFill.toArgb()
            canvas.drawPath(bldgPath, fillPaint)
            strokePaint.color = theme.buildingRim.toArgb()
            strokePaint.strokeWidth = 1.2f
            canvas.drawPath(bldgPath, strokePaint)
        }

        // 5. Road Network — grouped into 1 Path per tier, rendered in Casing -> Core Fill passes
        val tierPaths = Array<Path?>(VectorRoadTier.entries.size) { null }
        for (road in tile.roads) {
            if (road.tier == VectorRoadTier.SERVICE && tile.z < 13) continue
            if (road.tier == VectorRoadTier.PATH && tile.z < 14) continue
            if (road.tier == VectorRoadTier.MINOR && tile.z < 12) continue
            val idx = road.tier.drawOrder
            val path = tierPaths[idx] ?: Path().also { tierPaths[idx] = it }
            for (line in road.lines) {
                appendLineToNativePath(path, line, scale)
            }
        }

        // Road core width in 512px tile-space (scales crisply with tile zoom)
        val zoomFactor = when {
            tile.z >= 14 -> 1.15f
            tile.z == 13 -> 0.95f
            tile.z == 12 -> 0.78f
            tile.z >= 10 -> 0.62f
            else -> 0.48f
        }
        fun coreWidthPx(tier: VectorRoadTier): Float = when (tier) {
            VectorRoadTier.MOTORWAY -> 10.5f * zoomFactor
            VectorRoadTier.TRUNK -> 9.0f * zoomFactor
            VectorRoadTier.PRIMARY -> 7.6f * zoomFactor
            VectorRoadTier.SECONDARY -> 6.0f * zoomFactor
            VectorRoadTier.TERTIARY -> 5.0f * zoomFactor
            VectorRoadTier.MINOR -> 3.8f * zoomFactor
            VectorRoadTier.SERVICE -> 2.3f * zoomFactor
            VectorRoadTier.PATH -> 1.8f * zoomFactor
            VectorRoadTier.RAIL -> 2.0f * zoomFactor
        }

        val casingPad = 3.0f
        val dashEffect = DashPathEffect(floatArrayOf(12f, 9f), 0f)

        // Pass 5a: Casings
        for (tier in VectorRoadTier.entries) {
            val path = tierPaths[tier.drawOrder] ?: continue
            val coreW = coreWidthPx(tier)
            when (tier) {
                VectorRoadTier.RAIL -> {
                    strokePaint.pathEffect = null
                    strokePaint.strokeCap = Paint.Cap.BUTT
                    strokePaint.color = theme.railColor.toArgb()
                    strokePaint.strokeWidth = coreW
                    canvas.drawPath(path, strokePaint)
                }
                VectorRoadTier.PATH -> {
                    strokePaint.strokeCap = Paint.Cap.ROUND
                    strokePaint.pathEffect = dashEffect
                    strokePaint.color = theme.roadCasing.toArgb()
                    strokePaint.strokeWidth = coreW
                    canvas.drawPath(path, strokePaint)
                    strokePaint.pathEffect = null
                }
                else -> {
                    strokePaint.pathEffect = null
                    strokePaint.strokeCap = Paint.Cap.ROUND
                    strokePaint.color = when (tier) {
                        VectorRoadTier.MOTORWAY, VectorRoadTier.TRUNK -> theme.motorwayCasing.toArgb()
                        VectorRoadTier.PRIMARY -> theme.roadPrimaryCasing.toArgb()
                        else -> theme.roadCasing.toArgb()
                    }
                    strokePaint.strokeWidth = coreW + casingPad
                    canvas.drawPath(path, strokePaint)
                }
            }
        }

        // Pass 5b: Core Road Fills (seamless intersections!)
        strokePaint.pathEffect = null
        strokePaint.strokeCap = Paint.Cap.ROUND
        for (tier in VectorRoadTier.entries) {
            val path = tierPaths[tier.drawOrder] ?: continue
            if (tier == VectorRoadTier.RAIL || tier == VectorRoadTier.PATH) continue
            strokePaint.color = when (tier) {
                VectorRoadTier.MOTORWAY, VectorRoadTier.TRUNK -> theme.motorwayFill.toArgb()
                VectorRoadTier.PRIMARY -> theme.roadPrimary.toArgb()
                VectorRoadTier.SECONDARY -> theme.roadSecondary.toArgb()
                else -> theme.roadMinor.toArgb()
            }
            strokePaint.strokeWidth = coreWidthPx(tier)
            canvas.drawPath(path, strokePaint)
        }

        return bitmap
    }

    private fun appendPolygonToNativePath(path: Path, rings: List<FloatArray>, scale: Float) {
        for (ring in rings) {
            if (ring.size < 6) continue
            path.moveTo(ring[0] * scale, ring[1] * scale)
            var i = 2
            while (i + 1 < ring.size) {
                path.lineTo(ring[i] * scale, ring[i + 1] * scale)
                i += 2
            }
            path.close()
        }
    }

    private fun appendLineToNativePath(path: Path, line: FloatArray, scale: Float) {
        if (line.size < 4) return
        path.moveTo(line[0] * scale, line[1] * scale)
        var i = 2
        while (i + 1 < line.size) {
            path.lineTo(line[i] * scale, line[i + 1] * scale)
            i += 2
        }
    }

    private fun decodeKey(z: Int, x: Int, y: Int): String = "${z}_${x}_${y}"

    private fun bitmapKey(styleKey: String, z: Int, x: Int, y: Int): String =
        "${styleKey}_${z}_${x}_${y}"

    /**
     * Where the current map's tiles are. The map gets a new address about every week and old ones
     * go away, so the built-in one is only a stand-in: without a connection it is used for now and
     * the real one is asked for again later, instead of leaving the maps empty until the app restarts.
     */
    internal fun ensureTileTemplate(): String {
        resolvedTileTemplate?.let { return it }
        synchronized(templateLock) {
            resolvedTileTemplate?.let { return it }
            if (nowMs() < templateRetryAtMs) return FALLBACK_TILE_TEMPLATE
            val resolved = try {
                val req = Request.Builder()
                    .url(TILEJSON_URL)
                    .header("User-Agent", AppIdentity.USER_AGENT)
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val root = JSONObject(resp.body?.string().orEmpty())
                        val tilesArr = root.optJSONArray("tiles")
                        tilesArr?.optString(0)?.takeIf { it.startsWith("http") }
                    } else {
                        null
                    }
                }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                null
            }
            if (resolved == null) templateRetryAtMs = nowMs() + TEMPLATE_RETRY_MS else resolvedTileTemplate = resolved
            return resolved ?: FALLBACK_TILE_TEMPLATE
        }
    }

    private fun maybeGunzip(raw: ByteArray): ByteArray {
        return if (raw.size >= 2 && raw[0] == 0x1F.toByte() && raw[1] == 0x8B.toByte()) {
            GZIPInputStream(ByteArrayInputStream(raw)).use { it.readBytes() }
        } else {
            raw
        }
    }

    private fun decodeMvtTile(z: Int, x: Int, y: Int, bytes: ByteArray): DecodedVectorTile {
        val waterPolys = mutableListOf<VectorPolygonFeature>()
        val waterways = mutableListOf<FloatArray>()
        val parkPolys = mutableListOf<VectorPolygonFeature>()
        val buildingPolys = mutableListOf<VectorPolygonFeature>()
        val roads = mutableListOf<VectorRoadFeature>()
        val roadLabels = mutableListOf<VectorRoadLabel>()
        val placeLabels = mutableListOf<VectorPlaceLabel>()
        val pois = mutableListOf<VectorPoiFeature>()

        val reader = ProtoReader(bytes, 0, bytes.size)
        while (reader.hasNext()) {
            val tag = reader.readVarint()
            val fieldNum = (tag ushr 3).toInt()
            val wireType = (tag and 0x7L).toInt()
            if (fieldNum == 3 && wireType == 2) {
                val len = reader.readVarint().toInt()
                val layerStart = reader.pos
                val layerEnd = (layerStart + len).coerceAtMost(bytes.size)
                decodeLayer(
                    bytes = bytes,
                    start = layerStart,
                    end = layerEnd,
                    waterPolys = waterPolys,
                    waterways = waterways,
                    parkPolys = parkPolys,
                    buildingPolys = buildingPolys,
                    roads = roads,
                    roadLabels = roadLabels,
                    placeLabels = placeLabels,
                    pois = pois
                )
                reader.pos = layerEnd
            } else {
                reader.skipField(wireType)
            }
        }

        return DecodedVectorTile(
            z = z,
            x = x,
            y = y,
            waterPolygons = waterPolys,
            waterways = waterways,
            parkPolygons = parkPolys,
            buildingPolygons = buildingPolys,
            roads = roads.sortedBy { it.tier.drawOrder },
            roadLabels = roadLabels.sortedByDescending { it.tier.drawOrder },
            placeLabels = placeLabels.sortedBy { it.rank },
            pois = pois.sortedBy { it.rank }
        )
    }

    private fun decodeLayer(
        bytes: ByteArray,
        start: Int,
        end: Int,
        waterPolys: MutableList<VectorPolygonFeature>,
        waterways: MutableList<FloatArray>,
        parkPolys: MutableList<VectorPolygonFeature>,
        buildingPolys: MutableList<VectorPolygonFeature>,
        roads: MutableList<VectorRoadFeature>,
        roadLabels: MutableList<VectorRoadLabel>,
        placeLabels: MutableList<VectorPlaceLabel>,
        pois: MutableList<VectorPoiFeature>
    ) {
        var name = ""
        var extent = 4096f
        val keys = ArrayList<String>(32)
        val values = ArrayList<String>(64)
        val featureRanges = ArrayList<Long>(64)

        val reader = ProtoReader(bytes, start, end)
        while (reader.hasNext()) {
            val tag = reader.readVarint()
            val fieldNum = (tag ushr 3).toInt()
            val wireType = (tag and 0x7L).toInt()
            when {
                fieldNum == 1 && wireType == 2 -> name = reader.readString()
                fieldNum == 2 && wireType == 2 -> {
                    val len = reader.readVarint().toInt()
                    val fStart = reader.pos
                    val fEnd = (fStart + len).coerceAtMost(end)
                    featureRanges.add((fStart.toLong() shl 32) or (fEnd.toLong() and 0xFFFFFFFFL))
                    reader.pos = fEnd
                }
                fieldNum == 3 && wireType == 2 -> keys.add(reader.readString())
                fieldNum == 4 && wireType == 2 -> {
                    val len = reader.readVarint().toInt()
                    val vStart = reader.pos
                    val vEnd = (vStart + len).coerceAtMost(end)
                    values.add(decodeValueAsString(bytes, vStart, vEnd))
                    reader.pos = vEnd
                }
                fieldNum == 5 && wireType == 0 -> extent = reader.readVarint().toFloat().coerceAtLeast(1f)
                else -> reader.skipField(wireType)
            }
        }

        val wanted = when (name) {
            "water", "waterway", "park", "landcover", "landuse",
            "building", "transportation", "transportation_name", "place", "poi" -> true
            else -> false
        }
        if (!wanted || featureRanges.isEmpty()) return

        val keyClassIdx = keys.indexOf("class")
        val keySubclassIdx = keys.indexOf("subclass")
        val keyNameIdx = keys.indexOf("name")
        val keyNameEnIdx = keys.indexOf("name:en").takeIf { it >= 0 } ?: keys.indexOf("name_en")
        val keyNameLatinIdx = keys.indexOf("name:latin")
        val keyRefIdx = keys.indexOf("ref")
        val keyRankIdx = keys.indexOf("rank")

        for (packed in featureRanges) {
            val fStart = (packed ushr 32).toInt()
            val fEnd = (packed and 0xFFFFFFFFL).toInt()

            var geomType = 0
            var cls = ""
            var subclass = ""
            var fName = ""
            var fNameEn = ""
            var fNameLatin = ""
            var fRef = ""
            var fRank = 50
            var geomStart = -1
            var geomEnd = -1

            val fr = ProtoReader(bytes, fStart, fEnd)
            while (fr.hasNext()) {
                val tag = fr.readVarint()
                val fn = (tag ushr 3).toInt()
                val wt = (tag and 0x7L).toInt()
                when {
                    fn == 2 && wt == 2 -> {
                        val len = fr.readVarint().toInt()
                        val tEnd = (fr.pos + len).coerceAtMost(fEnd)
                        while (fr.pos < tEnd) {
                            val kIdx = fr.readVarint().toInt()
                            if (fr.pos >= tEnd) break
                            val vIdx = fr.readVarint().toInt()
                            val vStr = values.getOrNull(vIdx) ?: continue
                            when (kIdx) {
                                keyClassIdx -> cls = vStr
                                keySubclassIdx -> subclass = vStr
                                keyNameIdx -> fName = vStr
                                keyNameEnIdx -> fNameEn = vStr
                                keyNameLatinIdx -> fNameLatin = vStr
                                keyRefIdx -> fRef = vStr
                                keyRankIdx -> fRank = vStr.toIntOrNull() ?: 50
                            }
                        }
                        fr.pos = tEnd
                    }
                    fn == 3 && wt == 0 -> geomType = fr.readVarint().toInt()
                    fn == 4 && wt == 2 -> {
                        val len = fr.readVarint().toInt()
                        geomStart = fr.pos
                        geomEnd = (geomStart + len).coerceAtMost(fEnd)
                        fr.pos = geomEnd
                    }
                    else -> fr.skipField(wt)
                }
            }

            if (geomStart < 0 || geomEnd <= geomStart) continue

            when (name) {
                "water" -> if (geomType == 3) {
                    val rings = decodeGeometry(bytes, geomStart, geomEnd, extent)
                    if (rings.isNotEmpty()) waterPolys.add(VectorPolygonFeature(rings))
                }
                "waterway" -> if (geomType == 2) {
                    val lines = decodeGeometry(bytes, geomStart, geomEnd, extent)
                    waterways.addAll(lines)
                }
                "park" -> if (geomType == 3) {
                    val rings = decodeGeometry(bytes, geomStart, geomEnd, extent)
                    if (rings.isNotEmpty()) parkPolys.add(VectorPolygonFeature(rings))
                }
                "landcover", "landuse" -> if (geomType == 3) {
                    val isGreen = cls == "wood" || cls == "forest" || cls == "grass" ||
                        cls == "park" || cls == "cemetery" || cls == "meadow" || cls == "wetland"
                    if (isGreen) {
                        val rings = decodeGeometry(bytes, geomStart, geomEnd, extent)
                        if (rings.isNotEmpty()) parkPolys.add(VectorPolygonFeature(rings))
                    }
                }
                "building" -> if (geomType == 3 && buildingPolys.size < 220) {
                    val rings = decodeGeometry(bytes, geomStart, geomEnd, extent)
                    if (rings.isNotEmpty()) buildingPolys.add(VectorPolygonFeature(rings))
                }
                "transportation" -> if (geomType == 2) {
                    val tier = mapRoadTier(cls) ?: continue
                    val lines = decodeGeometry(bytes, geomStart, geomEnd, extent)
                    if (lines.isNotEmpty()) {
                        roads.add(VectorRoadFeature(tier = tier, lines = lines))
                    }
                }
                "transportation_name" -> if (geomType == 2 && roadLabels.size < 40) {
                    val tier = mapRoadTier(cls) ?: VectorRoadTier.MINOR
                    val label = fNameEn.ifBlank { fNameLatin }.ifBlank { fName }
                    val refClean = fRef.takeIf { it.isNotBlank() && it.length <= 10 }
                    if (label.isNotBlank() || refClean != null) {
                        val lines = decodeGeometry(bytes, geomStart, geomEnd, extent)
                        val longest = lines.maxByOrNull { it.size }
                        if (longest != null && longest.size >= 4) {
                            // Pre-compute best anchor segment & rotation angle once off the UI thread
                            var bestIdx = 0
                            var bestLen = 0f
                            var i = 0
                            while (i + 3 < longest.size) {
                                val dx = longest[i + 2] - longest[i]
                                val dy = longest[i + 3] - longest[i + 1]
                                val segLen = hypot(dx, dy)
                                if (segLen > bestLen) {
                                    bestLen = segLen
                                    bestIdx = i
                                }
                                i += 2
                            }
                            val x1 = longest[bestIdx]
                            val y1 = longest[bestIdx + 1]
                            val x2 = longest[bestIdx + 2]
                            val y2 = longest[bestIdx + 3]
                            var angleDeg = Math.toDegrees(atan2((y2 - y1).toDouble(), (x2 - x1).toDouble())).toFloat()
                            if (angleDeg > 90f) angleDeg -= 180f
                            if (angleDeg < -90f) angleDeg += 180f

                            roadLabels.add(
                                VectorRoadLabel(
                                    text = label,
                                    ref = refClean,
                                    tier = tier,
                                    anchorX = (x1 + x2) * 0.5f,
                                    anchorY = (y1 + y2) * 0.5f,
                                    angleDeg = angleDeg,
                                    bestSegNormLen = bestLen
                                )
                            )
                        }
                    }
                }
                "place" -> if (geomType == 1) {
                    val label = fNameEn.ifBlank { fNameLatin }.ifBlank { fName }
                    if (label.isNotBlank()) {
                        val pts = decodeGeometry(bytes, geomStart, geomEnd, extent)
                        val first = pts.firstOrNull()
                        if (first != null && first.size >= 2) {
                            placeLabels.add(
                                VectorPlaceLabel(
                                    text = label,
                                    rank = fRank,
                                    x = first[0],
                                    y = first[1]
                                )
                            )
                        }
                    }
                }
                "poi" -> if (geomType == 1 && pois.size < 80) {
                    val label = fNameEn.ifBlank { fNameLatin }.ifBlank { fName }.trim()
                    if (label.isNotBlank()) {
                        val category = PoiCategory.fromOsmTags(cls, subclass)
                        if (category != null) {
                            val pts = decodeGeometry(bytes, geomStart, geomEnd, extent)
                            val first = pts.firstOrNull()
                            if (first != null && first.size >= 2) {
                                // Prioritize food, auto parts, and retail POIs cleanly
                                val adjustedRank = when (category) {
                                    PoiCategory.AUTO_PARTS -> (fRank - 15).coerceAtLeast(1)
                                    PoiCategory.FOOD_DRINK -> (fRank - 10).coerceAtLeast(1)
                                    PoiCategory.SHOPPING -> (fRank - 5).coerceAtLeast(1)
                                    else -> fRank
                                }
                                pois.add(
                                    VectorPoiFeature(
                                        name = label,
                                        category = category,
                                        rank = adjustedRank,
                                        x = first[0],
                                        y = first[1]
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun mapRoadTier(cls: String): VectorRoadTier? = when (cls) {
        "motorway" -> VectorRoadTier.MOTORWAY
        "trunk" -> VectorRoadTier.TRUNK
        "primary" -> VectorRoadTier.PRIMARY
        "secondary" -> VectorRoadTier.SECONDARY
        "tertiary" -> VectorRoadTier.TERTIARY
        "minor", "residential", "unclassified", "street" -> VectorRoadTier.MINOR
        "service" -> VectorRoadTier.SERVICE
        "track", "path" -> VectorRoadTier.PATH
        "rail", "transit" -> VectorRoadTier.RAIL
        else -> null
    }

    private fun decodeGeometry(
        bytes: ByteArray,
        start: Int,
        end: Int,
        extent: Float
    ): List<FloatArray> {
        val parts = ArrayList<FloatArray>(2)
        val current = ArrayList<Float>(16)
        var cx = 0
        var cy = 0
        val r = ProtoReader(bytes, start, end)

        while (r.hasNext()) {
            val cmdInt = r.readVarint().toInt()
            val cmdId = cmdInt and 0x7
            val count = cmdInt ushr 3

            when (cmdId) {
                1 -> { // MoveTo
                    if (current.size >= 2) {
                        parts.add(current.toFloatArray())
                        current.clear()
                    }
                    for (i in 0 until count) {
                        if (!r.hasNext()) break
                        cx += zigzag(r.readVarint())
                        if (!r.hasNext()) break
                        cy += zigzag(r.readVarint())
                        current.add(cx / extent)
                        current.add(cy / extent)
                    }
                }
                2 -> { // LineTo
                    for (i in 0 until count) {
                        if (!r.hasNext()) break
                        cx += zigzag(r.readVarint())
                        if (!r.hasNext()) break
                        cy += zigzag(r.readVarint())
                        current.add(cx / extent)
                        current.add(cy / extent)
                    }
                }
                7 -> { // ClosePath
                    if (current.size >= 4) {
                        parts.add(current.toFloatArray())
                        current.clear()
                    }
                }
                else -> break
            }
        }

        if (current.size >= 2) {
            parts.add(current.toFloatArray())
        }
        return parts
    }

    private fun decodeValueAsString(bytes: ByteArray, start: Int, end: Int): String {
        val r = ProtoReader(bytes, start, end)
        while (r.hasNext()) {
            val tag = r.readVarint()
            val fn = (tag ushr 3).toInt()
            val wt = (tag and 0x7L).toInt()
            return when {
                fn == 1 && wt == 2 -> r.readString()
                fn == 4 && wt == 0 -> r.readVarint().toString()
                fn == 5 && wt == 0 -> r.readVarint().toString()
                fn == 6 && wt == 0 -> zigzag(r.readVarint()).toString()
                else -> {
                    r.skipField(wt)
                    continue
                }
            }
        }
        return ""
    }

    private fun zigzag(v: Long): Int = ((v ushr 1) xor -(v and 1L)).toInt()

    private class ProtoReader(
        private val buf: ByteArray,
        start: Int,
        private val limit: Int
    ) {
        var pos: Int = start

        fun hasNext(): Boolean = pos < limit

        fun readVarint(): Long {
            var result = 0L
            var shift = 0
            while (pos < limit) {
                val b = buf[pos++].toInt() and 0xFF
                result = result or ((b and 0x7F).toLong() shl shift)
                if ((b and 0x80) == 0) return result
                shift += 7
                if (shift > 63) break
            }
            return result
        }

        fun readString(): String {
            val len = readVarint().toInt().coerceAtLeast(0)
            val safeEnd = (pos + len).coerceAtMost(limit)
            val str = String(buf, pos, safeEnd - pos, Charsets.UTF_8)
            pos = safeEnd
            return str
        }

        fun skipField(wireType: Int) {
            when (wireType) {
                0 -> readVarint()
                1 -> pos = (pos + 8).coerceAtMost(limit)
                2 -> {
                    val len = readVarint().toInt().coerceAtLeast(0)
                    pos = (pos + len).coerceAtMost(limit)
                }
                5 -> pos = (pos + 4).coerceAtMost(limit)
                else -> pos = limit
            }
        }
    }
}

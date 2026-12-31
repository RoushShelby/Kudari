package com.kudari.app.auto

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.kudari.app.data.garage.MarkerPicture
import com.kudari.app.data.garage.markerFacesRight
import com.kudari.app.model.AlertGroups
import com.kudari.app.model.GeoPointData
import com.kudari.app.model.MapPoiItem
import com.kudari.app.model.MapStyle
import com.kudari.app.model.OsmRoadMarker
import com.kudari.app.model.PoiCategory
import com.kudari.app.model.RoadReportType
import com.kudari.app.navigation.RouteControl
import com.kudari.app.navigation.RouteControls
import com.kudari.app.ui.components.MapLibreCameraBridge
import com.kudari.app.ui.components.RenderedPoiTarget
import com.kudari.app.ui.components.drawCarGroundLight
import com.kudari.app.ui.components.drawGroundedCar
import com.kudari.app.ui.components.drawMapAlertBadge
import com.kudari.app.ui.components.drawMapAlertCount
import com.kudari.app.ui.components.drawPoiOverlayPass
import com.kudari.app.ui.components.drawRouteControl
import com.kudari.app.ui.components.groundedCarWidth
import com.kudari.app.ui.components.icon
import com.kudari.app.ui.components.mapTone
import com.kudari.app.ui.components.routeControlHalfDp
import com.kudari.app.ui.theme.ElectricCyan
import com.kudari.app.ui.theme.InkPrimary
import com.kudari.app.ui.theme.SignalCrimson
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

/** How the map under the overlay is looked at this frame. */
internal interface CarProjection {
    val zoom: Double
    val bearingDeg: Double
    val tiltDeg: Float
    fun toScreen(lat: Double, lng: Double): Offset

    /** False for places behind the camera of a tilted map: they would land on the screen mirrored. */
    fun inFront(lat: Double, lng: Double): Boolean
}

/** The 3D map's own projection. Made new for each frame. */
internal class GlCarProjection(
    private val bridge: MapLibreCameraBridge,
    override val zoom: Double,
    override val bearingDeg: Double,
    width: Int,
    height: Int
) : CarProjection {
    override val tiltDeg = bridge.tiltDeg.toFloat()

    // Same rule as on the phone: in front is all but what lies further behind the bottom edge than
    // the bottom edge is from the middle.
    private var lat0 = 0.0
    private var lng0 = 0.0
    private var dx = 0.0
    private var dy = 0.0
    private var length2 = 0.0
    private var shrink = 1.0

    init {
        if (bridge.isTilted) {
            val bottom = bridge.fromScreen(width / 2f, height.toFloat())
            val mid = bridge.fromScreen(width / 2f, height / 2f)
            if (bottom != null && mid != null) {
                lat0 = bottom.first
                lng0 = bottom.second
                shrink = cos(Math.toRadians(lat0))
                dy = mid.first - lat0
                dx = around(mid.second - lng0) * shrink
                length2 = dx * dx + dy * dy
            }
        }
    }

    private fun around(deg: Double) = if (deg > 180.0) deg - 360.0 else if (deg < -180.0) deg + 360.0 else deg

    override fun toScreen(lat: Double, lng: Double): Offset = bridge.toScreen(lat, lng) ?: Offset(-9999f, -9999f)

    override fun inFront(lat: Double, lng: Double): Boolean =
        length2 <= 0.0 || around(lng - lng0) * shrink * dx + (lat - lat0) * dy + length2 >= 0.0
}

/**
 * Everything the phone draws on top of its map, drawn on the car's with the phone's own code: lights
 * and stop signs, alerts, places, the destination and the car.
 */
internal class CarMapOverlay {
    private val scope = CanvasDrawScope()
    private val path = Path()

    private val controlsOf = Remembered<List<RouteControl>, List<RouteControl>>()
    private var alertsFor: List<OsmRoadMarker>? = null
    private var alertsZoom = Double.NaN
    private var alerts = emptyList<com.kudari.app.model.AlertGroup>()

    private val placedBoxes = ArrayList<RectF>(64)
    private val drawnNames = HashSet<String>(64)
    private val poiTargets = ArrayList<RenderedPoiTarget>(32)
    private val poiPath = android.graphics.Path()
    private val poiShadowPath = Path()
    private val poiShapePath = Path()
    private val poiRect = RectF()
    private val poiShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x41000000 }
    private val poiFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val poiBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.MITER
    }
    private val poiGlyph = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE }
    private val poiLabel = Paint(Paint.ANTI_ALIAS_FLAG)
    private val poiCode = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    private val poiTag = Paint(Paint.ANTI_ALIAS_FLAG)
    private val poiTagBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val countPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }

    private val poiIcons: Map<PoiCategory, Painter> by lazy {
        PoiCategory.entries.associateWith { VectorIconPainter(it.icon) }
    }
    private val alertIcons: Map<RoadReportType, Painter> by lazy {
        RoadReportType.entries.associateWith { VectorIconPainter(it.icon) }
    }

    private var facesRight = false
    private val toneOf = Remembered<Color, ColorFilter>()

    /** One frame. [taken] is where the speed, limit and trip cards sit; place names stay off them. */
    fun draw(
        canvas: Canvas,
        width: Int,
        height: Int,
        density: Float,
        projection: CarProjection,
        look: CarLook,
        snap: AutoTelemetrySnapshot,
        car: GeoPointData?,
        marker: MarkerPicture?,
        places: List<MapPoiItem>,
        taken: List<RectF>,
        pulse: Float
    ) = scope.draw(
        Density(density * SCALE),
        LayoutDirection.Ltr,
        androidx.compose.ui.graphics.Canvas(canvas),
        Size(width.toFloat(), height.toFloat())
    ) {
        val carAt = car?.takeIf { projection.inFront(it.lat, it.lng) }?.let { projection.toScreen(it.lat, it.lng) }
        val carWidth = groundedCarWidth(projection.zoom) * SCALE
        if (places.isNotEmpty() && projection.zoom >= PLACES_MIN_ZOOM) {
            placedBoxes.clear()
            taken.forEach { placedBoxes += it }
            carAt?.let {
                placedBoxes += RectF(it.x - carWidth * 0.7f, it.y - carWidth, it.x + carWidth * 0.7f, it.y + carWidth * 0.4f)
            }
            drawPlaces(canvas, projection, look, snap.mapStyle, places)
        }
        drawControls(projection, snap)
        drawAlerts(projection, snap, pulse)
        snap.selectedDestination?.takeIf { projection.inFront(it.lat, it.lng) }?.let {
            val at = projection.toScreen(it.lat, it.lng)
            drawCircle(SignalCrimson.copy(alpha = 0.22f), 18.dp.toPx(), at)
            drawCircle(Color.White, 9.5.dp.toPx(), at)
            drawCircle(SignalCrimson, 6.5.dp.toPx(), at)
        }
        if (car != null && carAt != null) {
            drawCar(projection, look, snap.mapStyle, carAt, car.bearing - projection.bearingDeg, marker, carWidth, pulse)
        }
    }

    private fun DrawScope.drawPlaces(
        canvas: Canvas,
        projection: CarProjection,
        look: CarLook,
        mapStyle: MapStyle,
        places: List<MapPoiItem>
    ) {
        drawnNames.clear()
        poiTargets.clear()
        val ring = mapStyle.resolveVectorTheme(look.dark)?.ground ?: Color(0xFF10141C)
        drawPoiOverlayPass(
            nc = canvas,
            nearbyPois = places,
            project = { lat, lng ->
                if (projection.inFront(lat, lng)) projection.toScreen(lat, lng) else Offset(-9999f, -9999f)
            },
            isDarkTheme = look.dark,
            ringColorArgb = if (look.dark) ring.toArgb() else android.graphics.Color.WHITE,
            zoomLevel = projection.zoom - 1.0,
            minX = 12f,
            maxX = size.width - 12f,
            minY = 12f,
            maxY = size.height - 12f,
            placedBoxes = placedBoxes,
            drawnNames = drawnNames,
            renderedPoiTargets = poiTargets,
            poiDiamondPath = poiPath,
            poiTagRectF = poiRect,
            poiShadowPaint = poiShadow,
            poiPinFillPaint = poiFill,
            poiPinBorderPaint = poiBorder,
            poiGlyphPaint = poiGlyph,
            poiLabelPaint = poiLabel,
            poiCodePaint = poiCode,
            poiTagBgPaint = poiTag,
            poiTagBorderPaint = poiTagBorder,
            iconPainters = poiIcons,
            poiShadowShapePath = poiShadowPath,
            poiMarkerShapePath = poiShapePath,
            rallyStyle = look.rally
        )
    }

    private fun DrawScope.drawControls(projection: CarProjection, snap: AutoTelemetrySnapshot) {
        val half = routeControlHalfDp(projection.zoom).dp.toPx()
        var last: Offset? = null
        for (control in controlsOf.of(snap.routeControls) { RouteControls.perJunction(it) }) {
            if (!projection.inFront(control.lat, control.lng)) continue
            val at = projection.toScreen(control.lat, control.lng)
            if (!onScreen(at, 40f)) continue
            if (last != null && (at - last).getDistance() < half * 2.6f) continue
            last = at
            drawRouteControl(control.type, at, half, path)
        }
    }

    private fun DrawScope.drawAlerts(projection: CarProjection, snap: AutoTelemetrySnapshot, pulse: Float) {
        val zoom = floor(projection.zoom * 2.0) / 2.0
        if (alertsFor !== snap.osmMarkers || alertsZoom != zoom) {
            alerts = AlertGroups.of(snap.osmMarkers, zoom)
            alertsFor = snap.osmMarkers
            alertsZoom = zoom
        }
        for (group in alerts) {
            val lead = group.lead
            if (!projection.inFront(lead.lat, lead.lng)) continue
            val at = projection.toScreen(lead.lat, lead.lng)
            if (!onScreen(at, 60f)) continue
            when {
                group.serious -> {
                    drawMapAlertBadge(at, lead.type, false, 0.8f, pulse, path, alertIcons[lead.type])
                    if (group.count > 1) {
                        val corner = Offset(at.x + 11.dp.toPx(), at.y - 26.dp.toPx())
                        drawMapAlertCount(corner, group.count, Color(0xFF1B1D22), 7.dp.toPx(), countPaint)
                    }
                }
                group.count > 1 -> drawMapAlertCount(at, group.count, lead.type.color, 10.dp.toPx(), countPaint)
                zoom < AlertGroups.DOT_ZOOM -> {
                    drawCircle(Color.White, 5.5.dp.toPx(), at)
                    drawCircle(lead.type.color, 4.dp.toPx(), at)
                }
                else -> drawMapAlertBadge(at, lead.type, false, 0.8f, pulse, path, alertIcons[lead.type])
            }
        }
        for (report in snap.roadReports) {
            if (!projection.inFront(report.lat, report.lng)) continue
            val at = projection.toScreen(report.lat, report.lng)
            if (!onScreen(at, 80f)) continue
            val type = RoadReportType.fromKey(report.reportType)
            drawMapAlertBadge(at, type, true, 1f, pulse, path, alertIcons[type])
        }
    }

    private fun DrawScope.onScreen(at: Offset, spare: Float) =
        at.x in -spare..(size.width + spare) && at.y in -spare..(size.height + spare)

    private fun DrawScope.drawCar(
        projection: CarProjection,
        look: CarLook,
        mapStyle: MapStyle,
        at: Offset,
        headingDeg: Double,
        marker: MarkerPicture?,
        carWidth: Float,
        pulse: Float
    ) {
        val footing = marker?.footing
        if (marker != null && footing != null) {
            facesRight = markerFacesRight(headingDeg, facesRight)
            val ground = mapStyle.resolveVectorTheme(look.dark)?.ground ?: mapStyle.fallbackBgColor
            val tone = toneOf.of(ground) { mapTone(it, night = it.luminance() < 0.3f) }
            drawCarGroundLight(at, headingDeg, projection.tiltDeg, carWidth, pulse)
            drawGroundedCar(marker, footing, at, carWidth, facesRight, tone)
            return
        }
        drawCircle(ElectricCyan.copy(alpha = (1f - pulse) * 0.35f), (12f + pulse * 24f).dp.toPx(), at)
        val heading = Math.toRadians(headingDeg - 90.0)
        val reach = 30.dp.toPx()
        path.rewind()
        path.moveTo(at.x, at.y)
        path.lineTo(at.x + (cos(heading - 0.42) * reach).toFloat(), at.y + (sin(heading - 0.42) * reach).toFloat())
        path.lineTo(at.x + (cos(heading + 0.42) * reach).toFloat(), at.y + (sin(heading + 0.42) * reach).toFloat())
        path.close()
        drawPath(path, ElectricCyan.copy(alpha = 0.28f))
        if (marker != null) {
            // A photo is never mirrored: its lettering would read backward.
            val side = PHOTO_DP.dp.toPx()
            drawImage(
                image = marker.image,
                dstOffset = IntOffset((at.x - side / 2f).roundToInt(), (at.y - side / 2f).roundToInt()),
                dstSize = IntSize(side.roundToInt(), side.roundToInt()),
                filterQuality = FilterQuality.Medium
            )
        } else {
            drawCircle(InkPrimary.copy(alpha = 0.2f), 12.dp.toPx(), Offset(at.x, at.y + 1.5.dp.toPx()))
            drawCircle(Color.White, 10.dp.toPx(), at)
            drawCircle(ElectricCyan, 6.5.dp.toPx(), at)
        }
    }

    /** Keeps the last result for as long as its input stays the same object. */
    private class Remembered<K : Any, V : Any> {
        private var key: K? = null
        private var value: V? = null

        fun of(key: K, make: (K) -> V): V {
            val known = value?.takeIf { this.key == key } ?: make(key)
            this.key = key
            value = known
            return known
        }
    }

    companion object {
        /** A car screen is further away than a phone, so its signs are a little bigger. */
        const val SCALE = 1.2f
        private const val PLACES_MIN_ZOOM = 14.6
        private const val PHOTO_DP = 52f
    }
}

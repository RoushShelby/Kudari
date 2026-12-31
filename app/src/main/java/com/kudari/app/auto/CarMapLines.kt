package com.kudari.app.auto

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.kudari.app.model.CongestionLevel
import com.kudari.app.model.GeoPointData
import com.kudari.app.model.RouteLineStyle
import com.kudari.app.model.RouteOption
import com.kudari.app.ui.components.speedHeatmapColor
import com.kudari.app.ui.theme.ElectricCyan
import com.kudari.app.ui.theme.SignalCrimson
import com.kudari.app.ui.theme.SolarAmber
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonOptions
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import java.util.Locale
import kotlin.math.roundToInt

/** One stroke of a line: the phone draws its line styles as a few of these on top of each other. */
internal data class CarStroke(
    /** Times the line's own width. */
    val width: Float,
    /** Null: colored by speed. */
    val color: Color?,
    val alpha: Float = 1f,
    /** Dash and gap, in stroke widths. */
    val dash: Pair<Float, Float>? = null,
    val round: Boolean = true
)

/** The phone's line styles, colors and splitting of long trails. Pure logic so it is unit tested. */
internal object CarLineLook {
    val routeCasing = Color(0xFF0B0E14)
    val otherRoute = Color(0xFF71717A)

    fun routeColor(level: CongestionLevel): Color = when (level) {
        CongestionLevel.CLEAR -> ElectricCyan
        CongestionLevel.MODERATE -> SolarAmber
        CongestionLevel.HEAVY -> SignalCrimson
    }

    /** The same strokes as the phone's `drawInterchangeableRouteLine`, bottom first. */
    fun strokes(style: RouteLineStyle, color: Color): List<CarStroke> = when (style) {
        RouteLineStyle.NEON_SOLID -> listOf(
            CarStroke(2.3f, color, alpha = 0.28f),
            CarStroke(1.35f, Color.White),
            CarStroke(1f, color)
        )
        RouteLineStyle.SPEED_HEATMAP -> listOf(
            CarStroke(1.48f, Color.White, alpha = 0.92f),
            CarStroke(1.06f, null)
        )
        RouteLineStyle.DASHED_TACTICAL -> listOf(
            CarStroke(1.45f, Color.White, alpha = 0.85f),
            CarStroke(1f, color, dash = 3.2f to 1.8f, round = false)
        )
        RouteLineStyle.DOTTED_PULSE -> listOf(
            CarStroke(0.65f, color, alpha = 0.25f),
            CarStroke(1.25f, color, dash = 0.01f to 2.08f)
        )
        RouteLineStyle.DOUBLE_RAIL -> listOf(
            CarStroke(1.65f, color),
            CarStroke(0.68f, Color.White)
        )
    }

    /** Splits a trail where its speed color changes, to the nearest 1 mph. Neighbours share a point. */
    fun speedRuns(points: List<GeoPointData>, limitMph: Double): List<Pair<Color, List<GeoPointData>>> {
        if (points.size < 2) return emptyList()
        val limit = limitMph.coerceAtLeast(15.0)
        fun over(p: GeoPointData) = (p.speedMph - limit).roundToInt().coerceIn(-4, 15)
        val runs = ArrayList<Pair<Color, List<GeoPointData>>>()
        var from = 0
        for (i in 1..points.lastIndex) {
            if (i == points.lastIndex || over(points[i + 1]) != over(points[from + 1])) {
                runs += speedHeatmapColor(limit + over(points[from + 1]), limit) to points.subList(from, i + 1)
                from = i
            }
        }
        return runs
    }

    /** New points a trail's still-growing end may hold before they join the part that is left alone. */
    const val TAIL_POINTS = 120
}

/**
 * The route and the driven trail as part of the map itself, so they stay glued to the road while it
 * moves. A drive can hold thousands of points, so only the trail's last stretch is sent again as it grows.
 */
internal class CarMapLines {
    private var style: Style? = null
    private var look: Any? = null
    private var routeSent: List<GeoPointData>? = null
    private var routeColorSent: Color? = null
    private var othersSent: List<RouteOption>? = null

    private var settledEnd: GeoPointData? = null
    private var tailSent: Any? = null

    /** A new style came up without our lines. */
    fun onStyle(style: Style?) {
        this.style = style
        look = null
    }

    fun update(snap: AutoTelemetrySnapshot, puck: GeoPointData?) {
        val style = style?.takeIf { it.isFullyLoaded } ?: return
        val width = snap.lineWidthDp * TRAIL_SCALE
        val wanted = listOf(snap.lineStyle, snap.lineColor, width, if (bySpeed(snap)) snap.activeSpeedLimitMph else 0)
        if (look != wanted) {
            look = wanted
            build(style, snap, width)
        }
        val route = snap.activeRoute?.points.orEmpty()
        if (route !== routeSent) {
            routeSent = route
            send(style, ROUTE, listOfNotNull(line(route)))
        }
        val color = snap.activeRoute?.let { CarLineLook.routeColor(it.congestionLevel) }
        if (color != null && color != routeColorSent) {
            routeColorSent = color
            style.getLayer("$ROUTE-1")?.setProperties(PropertyFactory.lineColor(color.toArgb()))
        }
        if (snap.otherRoutes != othersSent) {
            othersSent = snap.otherRoutes
            send(style, OTHERS, snap.otherRoutes.mapNotNull { line(it.points) })
        }
        updateTrail(style, snap, puck)
    }

    private fun bySpeed(snap: AutoTelemetrySnapshot) = snap.lineStyle == RouteLineStyle.SPEED_HEATMAP

    private fun updateTrail(style: Style, snap: AutoTelemetrySnapshot, puck: GeoPointData?) {
        val path = snap.trackedPath
        // The far end of the part already sent. The list drops its oldest points on long drives, so
        // it is looked up from the end and not by its place.
        val end = settledEnd
        var from = if (end == null) 0 else path.indexOfLast { it === end || it == end }
        if (from < 0 || path.size < 2) {
            from = 0
            settledEnd = null
            if (end != null) send(style, SETTLED, emptyList())
        }
        if (path.size - from > CarLineLook.TAIL_POINTS) {
            val keep = path.lastIndex - KEEP_IN_TAIL
            send(style, SETTLED, features(path.subList(0, keep + 1), snap))
            settledEnd = path[keep]
            from = keep
        }
        val tail = path.subList(from.coerceAtMost(path.size), path.size)
        val key = Triple(tail.size, tail.lastOrNull(), puck?.let { (it.lat * PUCK_STEP).toLong() to (it.lng * PUCK_STEP).toLong() })
        if (key == tailSent) return
        tailSent = key
        val last = tail.lastOrNull()
        val joined = if (puck != null && last != null && near(last, puck)) tail + puck else tail
        send(style, TAIL, features(joined, snap))
    }

    private fun near(a: GeoPointData, b: GeoPointData) =
        com.kudari.app.data.GpsTelemetryManager.haversineMeters(a.lat, a.lng, b.lat, b.lng) in 0.5..80.0

    private fun features(points: List<GeoPointData>, snap: AutoTelemetrySnapshot): List<Feature> =
        if (bySpeed(snap)) {
            CarLineLook.speedRuns(points, snap.activeSpeedLimitMph.toDouble()).mapNotNull { (color, run) ->
                line(run)?.apply { addStringProperty(COLOR, String.format(Locale.US, "#%06X", color.toArgb() and 0xFFFFFF)) }
            }
        } else {
            listOfNotNull(line(points))
        }

    private fun line(points: List<GeoPointData>): Feature? =
        if (points.size < 2) null
        else Feature.fromGeometry(LineString.fromLngLats(points.map { Point.fromLngLat(it.lng, it.lat) }))

    private fun send(style: Style, id: String, features: List<Feature>) {
        style.getSourceAs<GeoJsonSource>(id)?.setGeoJson(FeatureCollection.fromFeatures(features))
    }

    /** Puts every line on top of the map: other routes, the route, then the trail. */
    private fun build(style: Style, snap: AutoTelemetrySnapshot, trailWidth: Float) {
        for (id in listOf(OTHERS, ROUTE, SETTLED, TAIL)) {
            if (style.getSource(id) == null) {
                style.addSource(GeoJsonSource(id, FeatureCollection.fromFeatures(emptyList()), GeoJsonOptions().withTolerance(0.2f)))
            }
        }
        if (style.getLayer("$ROUTE-1") == null) {
            add(style, OTHERS, 0, CarStroke(1f, CarLineLook.otherRoute, alpha = 0.45f, dash = 1.4f to 0.9f), OTHER_WIDTH)
            add(style, ROUTE, 0, CarStroke(1f, CarLineLook.routeCasing, alpha = 0.75f), CASING_WIDTH)
            add(style, ROUTE, 1, CarStroke(1f, ElectricCyan), ROUTE_WIDTH)
        }
        for (id in listOf(SETTLED, TAIL)) for (i in 0 until MAX_STROKES) style.removeLayer("$id-$i")
        CarLineLook.strokes(snap.lineStyle, snap.lineColor.color).forEachIndexed { i, stroke ->
            add(style, SETTLED, i, stroke, trailWidth)
            add(style, TAIL, i, stroke, trailWidth)
        }
        routeSent = null
        routeColorSent = null
        othersSent = null
        settledEnd = null
        tailSent = null
        send(style, SETTLED, emptyList())
    }

    private fun add(style: Style, source: String, index: Int, stroke: CarStroke, width: Float) {
        val end = if (stroke.round) Property.LINE_CAP_ROUND else Property.LINE_CAP_BUTT
        val layer = LineLayer("$source-$index", source).withProperties(
            PropertyFactory.lineCap(end),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            PropertyFactory.lineWidth(width * stroke.width),
            PropertyFactory.lineOpacity(stroke.alpha),
            if (stroke.color != null) {
                PropertyFactory.lineColor(stroke.color.toArgb())
            } else {
                PropertyFactory.lineColor(Expression.toColor(Expression.get(COLOR)))
            }
        )
        stroke.dash?.let { (dash, gap) -> layer.setProperties(PropertyFactory.lineDasharray(arrayOf(dash, gap))) }
        style.addLayer(layer)
    }

    companion object {
        private const val OTHERS = "kudari-car-others"
        private const val ROUTE = "kudari-car-route"
        private const val SETTLED = "kudari-car-trail"
        private const val TAIL = "kudari-car-trail-end"
        private const val COLOR = "color"
        private const val MAX_STROKES = 3

        /** Points kept in the growing end, so its start stays well behind the car. */
        private const val KEEP_IN_TAIL = 20

        /** The trail follows the gliding car in steps of about 2 m: the car covers the gap. */
        private const val PUCK_STEP = 50_000.0

        // A car screen is further away than a phone, so lines are a little wider, as in the mockup.
        const val TRAIL_SCALE = 1.2f
        const val ROUTE_WIDTH = 7f
        const val CASING_WIDTH = 11f
        const val OTHER_WIDTH = 7f
    }
}

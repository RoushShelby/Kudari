package com.kudari.app.data

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.kudari.app.model.MapStyle
import com.kudari.app.model.RallyWorld
import com.kudari.app.model.VectorMapTheme
import com.kudari.app.model.tintedWith

/**
 * Builds MapLibre style JSON for the phone map from the app's [VectorMapTheme] colors.
 *
 * Data comes from OpenFreeMap (free, keyless OpenStreetMap vector tiles in the OpenMapTiles
 * schema) and its hosted glyphs, so there is no API key and nothing to pay for.
 *
 * Buildings are drawn twice: flat outlined footprints for the 2D top-down view, and extruded
 * `fill-extrusion` blocks (using OSM `render_height`) for the tilted 3D view. Only one of the two
 * is visible at a time; layer visibility is flipped at runtime without reloading the style.
 */
object MapLibreStyleBuilder {
    const val OPENFREEMAP_TILEJSON = "https://tiles.openfreemap.org/planet"
    const val OPENFREEMAP_GLYPHS = "https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf"

    const val VECTOR_SOURCE_ID = "openmaptiles"
    const val LAYER_BUILDING_FLAT = "building-flat"
    const val LAYER_BUILDING_OUTLINE = "building-outline"
    const val LAYER_BUILDING_3D = "building-3d"

    /** Rally map: images the app adds to the style (procedural textures). */
    const val IMAGE_RALLY_DIRT = "rally-dirt"
    const val IMAGE_RALLY_GRASS = "rally-grass"

    /** Rally map: GeoJSON sources the app fills with 3D scenery and the finish arch. */
    const val SOURCE_RALLY_SCENERY = "rally-scenery"
    const val SOURCE_RALLY_FINISH = "rally-finish"

    /** Lowest zoom at which the Rally map shows trees and fences. */
    const val RALLY_SCENERY_MIN_ZOOM = 15.0

    /**
     * An empty 3D layer right below the names, for old phones. On a Moto E4 (Adreno 308) names only showed
     * while a 3D layer was on the map. MapLibre draws what is above a 3D layer without a depth test, and
     * that test is the likely reason they vanished. The Rally map always has a 3D layer there.
     */
    const val NAMES_ON_TOP = "names-on-top"

    /** Layers shown only in 2D. */
    val flatBuildingLayers = listOf(LAYER_BUILDING_FLAT, LAYER_BUILDING_OUTLINE)

    /**
     * [accent] and [surface] are the app theme's primary and background colors; when given, the
     * map is tinted to match them (see [tintedWith]). 3D buildings only appear on styles that
     * have them ([MapStyle.buildings3d]). [oldGraphics] is for phones without Vulkan (see [NAMES_ON_TOP]).
     */
    fun build(
        mapStyle: MapStyle,
        isDarkTheme: Boolean,
        buildings3d: Boolean,
        accent: Color? = null,
        surface: Color? = null,
        oldGraphics: Boolean = false
    ): String {
        val theme = resolveTheme(mapStyle, isDarkTheme, accent, surface)
        return when {
            theme == null -> satelliteStyle(mapStyle.tileUrlTemplate)
            mapStyle == MapStyle.RALLY -> rallyStyle(theme, oldGraphics)
            else -> vectorStyle(theme, buildings3d && mapStyle.buildings3d, oldGraphics)
        }
    }

    fun resolveTheme(mapStyle: MapStyle, isDarkTheme: Boolean, accent: Color?, surface: Color?): VectorMapTheme? {
        val base = mapStyle.resolveVectorTheme(isDarkTheme) ?: return null
        return if (accent != null && surface != null) base.tintedWith(accent, surface, mapStyle.themeTint) else base
    }

    private fun hex(c: Color): String = String.format("#%06X", c.toArgb() and 0xFFFFFF)

    private fun vis(visible: Boolean) = if (visible) "visible" else "none"

    private fun satelliteStyle(template: String): String = """
{
  "version": 8,
  "name": "Kudari Satellite",
  "sources": {
    "sat": { "type": "raster", "tiles": ["$template"], "tileSize": 256, "maxzoom": 19 }
  },
  "layers": [
    { "id": "background", "type": "background", "paint": { "background-color": "#0E1B1A" } },
    { "id": "satellite", "type": "raster", "source": "sat" }
  ]
}
""".trimIndent()

    private fun vectorStyle(t: VectorMapTheme, buildings3d: Boolean, oldGraphics: Boolean): String {
        val ground = hex(t.ground)
        val water = hex(t.water)
        val park = hex(t.park)
        val bFill = hex(t.buildingFill)
        val bRim = hex(t.buildingRim)
        // Extruded blocks read a touch lighter than flat footprints so walls and roofs separate.
        val bExtrude = hex(lerpColor(t.buildingFill, t.buildingRim, 0.55f))
        val casing = hex(t.roadCasing)
        val minor = hex(t.roadMinor)
        val secondary = hex(t.roadSecondary)
        val primary = hex(t.roadPrimary)
        val primaryCasing = hex(t.roadPrimaryCasing)
        val motorway = hex(t.motorwayFill)
        val motorwayCasing = hex(t.motorwayCasing)
        val rail = hex(t.railColor)
        val label = hex(t.labelText)
        val halo = hex(t.labelHalo)

        val minorClasses = """["minor","service","track","raceway","busway","bus_guideway"]"""
        val midClasses = """["secondary","tertiary"]"""
        val majorClasses = """["primary","trunk"]"""

        val emptyGeo = """{ "type": "geojson", "data": { "type": "FeatureCollection", "features": [] } }"""
        val namesOnTopSource = if (oldGraphics) ", \"$NAMES_ON_TOP\": $emptyGeo" else ""
        val namesOnTopLayer =
            if (oldGraphics) """    { "id": "$NAMES_ON_TOP", "type": "fill-extrusion", "source": "$NAMES_ON_TOP" },""" else ""

        return """
{
  "version": 8,
  "name": "Kudari",
  "glyphs": "$OPENFREEMAP_GLYPHS",
  "sources": {
    "openmaptiles": { "type": "vector", "url": "$OPENFREEMAP_TILEJSON" }$namesOnTopSource
  },
  "layers": [
    { "id": "background", "type": "background", "paint": { "background-color": "$ground" } },
    { "id": "park", "type": "fill", "source": "openmaptiles", "source-layer": "park",
      "paint": { "fill-color": "$park", "fill-opacity": 0.9 } },
    { "id": "landcover-green", "type": "fill", "source": "openmaptiles", "source-layer": "landcover",
      "filter": ["in", ["get", "class"], ["literal", ["wood","grass","farmland","wetland"]]],
      "paint": { "fill-color": "$park", "fill-opacity": 0.7 } },
    { "id": "water", "type": "fill", "source": "openmaptiles", "source-layer": "water",
      "filter": ["!=", ["get", "brunnel"], "tunnel"],
      "paint": { "fill-color": "$water" } },
    { "id": "waterway", "type": "line", "source": "openmaptiles", "source-layer": "waterway",
      "paint": { "line-color": "$water", "line-width": ["interpolate", ["linear"], ["zoom"], 10, 0.5, 16, 2.5] } },
${borders(label)}

    { "id": "path", "type": "line", "source": "openmaptiles", "source-layer": "transportation", "minzoom": 14,
      "filter": ["==", ["get", "class"], "path"],
      "layout": { "line-cap": "round" },
      "paint": { "line-color": "$minor", "line-width": ["interpolate", ["linear"], ["zoom"], 14, 0.6, 18, 1.6],
                 "line-dasharray": [2, 2] } },
    { "id": "rail", "type": "line", "source": "openmaptiles", "source-layer": "transportation", "minzoom": 12,
      "filter": ["in", ["get", "class"], ["literal", ["rail","transit"]]],
      "paint": { "line-color": "$rail", "line-width": ["interpolate", ["linear"], ["zoom"], 12, 0.6, 18, 2],
                 "line-dasharray": [3, 3] } },

    { "id": "road-minor-casing", "type": "line", "source": "openmaptiles", "source-layer": "transportation", "minzoom": 13,
      "filter": ["in", ["get", "class"], ["literal", $minorClasses]],
      "layout": { "line-cap": "round", "line-join": "round" },
      "paint": { "line-color": "$casing", "line-width": ["interpolate", ["exponential", 1.5], ["zoom"], 13, 2.5, 16, 8.5, 19, 26] } },
    { "id": "road-mid-casing", "type": "line", "source": "openmaptiles", "source-layer": "transportation", "minzoom": 10,
      "filter": ["in", ["get", "class"], ["literal", $midClasses]],
      "layout": { "line-cap": "round", "line-join": "round" },
      "paint": { "line-color": "$casing", "line-width": ["interpolate", ["exponential", 1.5], ["zoom"], 10, 2.2, 16, 12, 19, 34] } },
    { "id": "road-major-casing", "type": "line", "source": "openmaptiles", "source-layer": "transportation", "minzoom": 7,
      "filter": ["in", ["get", "class"], ["literal", $majorClasses]],
      "layout": { "line-cap": "round", "line-join": "round" },
      "paint": { "line-color": "$primaryCasing", "line-width": ["interpolate", ["exponential", 1.5], ["zoom"], 7, 2.2, 16, 15, 19, 42] } },
    { "id": "road-motorway-casing", "type": "line", "source": "openmaptiles", "source-layer": "transportation", "minzoom": 5,
      "filter": ["==", ["get", "class"], "motorway"],
      "layout": { "line-cap": "round", "line-join": "round" },
      "paint": { "line-color": "$motorwayCasing", "line-width": ["interpolate", ["exponential", 1.5], ["zoom"], 5, 2.2, 16, 17, 19, 48] } },

    { "id": "road-minor", "type": "line", "source": "openmaptiles", "source-layer": "transportation", "minzoom": 13,
      "filter": ["in", ["get", "class"], ["literal", $minorClasses]],
      "layout": { "line-cap": "round", "line-join": "round" },
      "paint": { "line-color": "$minor", "line-width": ["interpolate", ["exponential", 1.5], ["zoom"], 13, 1.3, 16, 5.5, 19, 21] } },
    { "id": "road-mid", "type": "line", "source": "openmaptiles", "source-layer": "transportation", "minzoom": 10,
      "filter": ["in", ["get", "class"], ["literal", $midClasses]],
      "layout": { "line-cap": "round", "line-join": "round" },
      "paint": { "line-color": "$secondary", "line-width": ["interpolate", ["exponential", 1.5], ["zoom"], 10, 1.2, 16, 8.5, 19, 28] } },
    { "id": "road-major", "type": "line", "source": "openmaptiles", "source-layer": "transportation", "minzoom": 7,
      "filter": ["in", ["get", "class"], ["literal", $majorClasses]],
      "layout": { "line-cap": "round", "line-join": "round" },
      "paint": { "line-color": "$primary", "line-width": ["interpolate", ["exponential", 1.5], ["zoom"], 7, 1.2, 16, 11.5, 19, 36] } },
    { "id": "road-motorway", "type": "line", "source": "openmaptiles", "source-layer": "transportation", "minzoom": 5,
      "filter": ["==", ["get", "class"], "motorway"],
      "layout": { "line-cap": "round", "line-join": "round" },
      "paint": { "line-color": "$motorway", "line-width": ["interpolate", ["exponential", 1.5], ["zoom"], 5, 1.2, 16, 13, 19, 42] } },

    { "id": "$LAYER_BUILDING_FLAT", "type": "fill", "source": "openmaptiles", "source-layer": "building", "minzoom": 13,
      "layout": { "visibility": "${vis(!buildings3d)}" },
      "paint": { "fill-color": "$bFill", "fill-opacity": ["interpolate", ["linear"], ["zoom"], 13, 0, 14, 1] } },
    { "id": "$LAYER_BUILDING_OUTLINE", "type": "line", "source": "openmaptiles", "source-layer": "building", "minzoom": 14,
      "layout": { "visibility": "${vis(!buildings3d)}" },
      "paint": { "line-color": "$bRim", "line-width": ["interpolate", ["linear"], ["zoom"], 14, 0.4, 18, 1.4] } },
    { "id": "$LAYER_BUILDING_3D", "type": "fill-extrusion", "source": "openmaptiles", "source-layer": "building", "minzoom": 14,
      "filter": ["!=", ["get", "hide_3d"], true],
      "layout": { "visibility": "${vis(buildings3d)}" },
      "paint": {
        "fill-extrusion-color": "$bExtrude",
        "fill-extrusion-height": ["interpolate", ["linear"], ["zoom"], 14, 0, 15, ["coalesce", ["get", "render_height"], 6]],
        "fill-extrusion-base": ["coalesce", ["get", "render_min_height"], 0],
        "fill-extrusion-opacity": 0.92,
        "fill-extrusion-vertical-gradient": true
      } },

    { "id": "poi-probe", "type": "circle", "source": "openmaptiles", "source-layer": "poi", "minzoom": 13,
      "paint": { "circle-radius": 0, "circle-opacity": 0 } },
$namesOnTopLayer
    { "id": "road-label", "type": "symbol", "source": "openmaptiles", "source-layer": "transportation_name", "minzoom": 13,
      "filter": ["has", "name"],
      "layout": {
        "symbol-placement": "line",
        "text-field": ["coalesce", ["get", "name:latin"], ["get", "name"]],
        "text-font": ["Noto Sans Bold"],
        "text-transform": "uppercase",
        "text-letter-spacing": 0.08,
        "text-size": ["interpolate", ["linear"], ["zoom"], 13, 10, 16, 13, 19, 15.5],
        "text-max-angle": 30,
        "symbol-spacing": 320
      },
      "paint": { "text-color": "$label", "text-halo-color": "$halo", "text-halo-width": 2.0 } },
${placeLabels(label, halo, 0.85, oldGraphics)}
  ]
}
""".trimIndent()
    }

    /**
     * Road width in pixels that matches [RallyWorld.roadWidthMeters] on the ground (at the
     * latitude in [RallyWorld.STYLE_COS_LAT]), so the 3D fences line up with the drawn road edge.
     * [extraMeters] widens it (for the verge under the road).
     */
    private fun rallyWidth(extraMeters: Double): String {
        val meters = """["+", ["match", ["get", "class"],
          "motorway", ${RallyWorld.roadWidthMeters("motorway")},
          ["trunk", "primary"], ${RallyWorld.roadWidthMeters("primary")},
          ["secondary", "tertiary"], ${RallyWorld.roadWidthMeters("secondary")},
          "minor", ${RallyWorld.roadWidthMeters("minor")},
          ${RallyWorld.roadWidthMeters("service")}], $extraMeters]"""
        // Pixels per meter at zoom z: 2^z * 512 / (earth circumference * cos(lat)).
        val pxPerMeterZ0 = 512.0 / (40_075_016.0 * RallyWorld.STYLE_COS_LAT)
        val z14 = pxPerMeterZ0 * Math.pow(2.0, 14.0)
        val z20 = pxPerMeterZ0 * Math.pow(2.0, 20.0)
        return """["interpolate", ["exponential", 2], ["zoom"],
          8, 0.6,
          14, ["*", $meters, $z14],
          20, ["*", $meters, $z20]]"""
    }

    /**
     * Rally map: grass everywhere, every road a dirt track with a darker verge, olive scrub for
     * parks and woods, and two GeoJSON layers the app fills at street zoom with 3D pines, fences,
     * guard rails and the finish-line arch. Textures are added by the app as style images.
     */
    private fun rallyStyle(t: VectorMapTheme, oldGraphics: Boolean): String {
        val ground = hex(t.ground)
        val water = hex(t.water)
        val park = hex(t.park)
        val bFill = hex(t.buildingFill)
        val bRim = hex(t.buildingRim)
        val verge = hex(t.roadCasing)
        val dirt = hex(t.roadMinor)
        val rail = hex(t.railColor)
        val label = hex(t.labelText)
        val halo = hex(t.labelHalo)
        val roadClasses = RallyWorld.drivableClasses.joinToString(",") { "\"$it\"" }
        val emptyGeo = """{ "type": "geojson", "data": { "type": "FeatureCollection", "features": [] } }"""

        return """
{
  "version": 8,
  "name": "Kudari Rally",
  "glyphs": "$OPENFREEMAP_GLYPHS",
  "sources": {
    "openmaptiles": { "type": "vector", "url": "$OPENFREEMAP_TILEJSON" },
    "$SOURCE_RALLY_SCENERY": $emptyGeo,
    "$SOURCE_RALLY_FINISH": $emptyGeo
  },
  "layers": [
    { "id": "background", "type": "background",
      "paint": { "background-color": "$ground", "background-pattern": "$IMAGE_RALLY_GRASS" } },
    { "id": "park", "type": "fill", "source": "openmaptiles", "source-layer": "park",
      "paint": { "fill-color": "$park", "fill-opacity": 0.45 } },
    { "id": "landcover-green", "type": "fill", "source": "openmaptiles", "source-layer": "landcover",
      "filter": ["in", ["get", "class"], ["literal", ["wood","wetland"]]],
      "paint": { "fill-color": "$park", "fill-opacity": 0.4 } },
    { "id": "water", "type": "fill", "source": "openmaptiles", "source-layer": "water",
      "filter": ["!=", ["get", "brunnel"], "tunnel"],
      "paint": { "fill-color": "$water" } },
    { "id": "waterway", "type": "line", "source": "openmaptiles", "source-layer": "waterway",
      "paint": { "line-color": "$water", "line-width": ["interpolate", ["linear"], ["zoom"], 10, 0.5, 16, 2.5] } },
${borders(label)}

    { "id": "path", "type": "line", "source": "openmaptiles", "source-layer": "transportation", "minzoom": 14,
      "filter": ["==", ["get", "class"], "path"],
      "layout": { "line-cap": "round" },
      "paint": { "line-color": "$dirt", "line-width": ["interpolate", ["linear"], ["zoom"], 14, 0.8, 18, 2.2],
                 "line-dasharray": [2, 1.5] } },
    { "id": "rail", "type": "line", "source": "openmaptiles", "source-layer": "transportation", "minzoom": 12,
      "filter": ["in", ["get", "class"], ["literal", ["rail","transit"]]],
      "paint": { "line-color": "$rail", "line-width": ["interpolate", ["linear"], ["zoom"], 12, 0.6, 18, 2],
                 "line-dasharray": [3, 3] } },

    { "id": "rally-verge", "type": "line", "source": "openmaptiles", "source-layer": "transportation", "minzoom": 8,
      "filter": ["in", ["get", "class"], ["literal", [$roadClasses]]],
      "layout": { "line-cap": "round", "line-join": "round" },
      "paint": { "line-color": "$verge", "line-opacity": 0.85, "line-width": ${rallyWidth(2.0)} } },
    { "id": "rally-road", "type": "line", "source": "openmaptiles", "source-layer": "transportation", "minzoom": 8,
      "filter": ["in", ["get", "class"], ["literal", [$roadClasses]]],
      "layout": { "line-cap": "round", "line-join": "round" },
      "paint": { "line-color": "$dirt", "line-pattern": "$IMAGE_RALLY_DIRT", "line-width": ${rallyWidth(0.0)} } },

    { "id": "$LAYER_BUILDING_FLAT", "type": "fill", "source": "openmaptiles", "source-layer": "building", "minzoom": 13,
      "paint": { "fill-color": "$bFill", "fill-opacity": ["interpolate", ["linear"], ["zoom"], 13, 0, 14, 1] } },
    { "id": "$LAYER_BUILDING_OUTLINE", "type": "line", "source": "openmaptiles", "source-layer": "building", "minzoom": 14,
      "paint": { "line-color": "$bRim", "line-width": ["interpolate", ["linear"], ["zoom"], 14, 0.4, 18, 1.4] } },

    { "id": "rally-scenery-3d", "type": "fill-extrusion", "source": "$SOURCE_RALLY_SCENERY", "minzoom": $RALLY_SCENERY_MIN_ZOOM,
      "paint": {
        "fill-extrusion-color": ["get", "color"],
        "fill-extrusion-base": ["get", "b"],
        "fill-extrusion-height": ["get", "h"],
        "fill-extrusion-opacity": ["interpolate", ["linear"], ["zoom"], $RALLY_SCENERY_MIN_ZOOM, 0, ${RALLY_SCENERY_MIN_ZOOM + 0.4}, 1],
        "fill-extrusion-vertical-gradient": true
      } },
    { "id": "rally-finish-3d", "type": "fill-extrusion", "source": "$SOURCE_RALLY_FINISH",
      "paint": {
        "fill-extrusion-color": ["get", "color"],
        "fill-extrusion-base": ["get", "b"],
        "fill-extrusion-height": ["get", "h"],
        "fill-extrusion-vertical-gradient": true
      } },

    { "id": "poi-probe", "type": "circle", "source": "openmaptiles", "source-layer": "poi", "minzoom": 13,
      "paint": { "circle-radius": 0, "circle-opacity": 0 } },

    { "id": "road-label", "type": "symbol", "source": "openmaptiles", "source-layer": "transportation_name", "minzoom": 14,
      "filter": ["has", "name"],
      "layout": {
        "symbol-placement": "line",
        "text-field": ["coalesce", ["get", "name:latin"], ["get", "name"]],
        "text-font": ["Noto Sans Bold"],
        "text-transform": "uppercase",
        "text-letter-spacing": 0.08,
        "text-size": ["interpolate", ["linear"], ["zoom"], 14, 9, 16, 11.5, 19, 14],
        "text-max-angle": 30,
        "symbol-spacing": 360
      },
      "paint": { "text-color": "$label", "text-halo-color": "$halo", "text-halo-width": 1.6 } },
${placeLabels(label, halo, 0.9, oldGraphics)}
  ]
}
""".trimIndent()
    }

    /** Faint country and state borders, for the zoomed-out map. They fade out before driving zooms. */
    private fun borders(color: String): String {
        fun layer(id: String, level: Int, opacity: Double, width: String) = """
    { "id": "$id", "type": "line", "source": "openmaptiles", "source-layer": "boundary", "maxzoom": 11,
      "filter": ["all", ["==", ["get", "admin_level"], $level], ["!=", ["get", "maritime"], 1]],
      "layout": { "line-join": "round" },
      "paint": { "line-color": "$color", "line-width": $width,
                 "line-opacity": ["interpolate", ["linear"], ["zoom"], 9, $opacity, 11, 0] } },"""
        return (layer("border-state", 4, 0.3, "0.8") + layer("border-country", 2, 0.5, "1.4")).removePrefix("\n")
    }

    /**
     * Names of places, from neighborhoods up to countries as the map zooms out. The last layers get their
     * room first. Each kind has its own layer with a size that only depends on the zoom, like the road
     * names: with one layer that looked the size up per place, a Moto E4 showed road names but no cities.
     * [oldGraphics] also lays them flat on the map in 3D, again like the road names.
     */
    private fun placeLabels(label: String, halo: String, opacity: Double, oldGraphics: Boolean): String {
        val flat = if (oldGraphics) """"text-pitch-alignment": "map", "text-rotation-alignment": "viewport",""" else ""
        val localName = """["coalesce", ["get", "name:latin"], ["get", "name"]]"""
        val englishName = """["coalesce", ["get", "name:en"], ["get", "name:latin"], ["get", "name"]]"""
        fun layer(id: String, classes: String, zooms: String, size: String, name: String = localName) = """
    { "id": "$id", "type": "symbol", "source": "openmaptiles", "source-layer": "place", $zooms
      "filter": ["in", ["get", "class"], ["literal", [$classes]]],
      "layout": { $flat
        "text-field": $name,
        "text-font": ["Noto Sans Bold"],
        "text-transform": "uppercase",
        "text-letter-spacing": 0.1,
        "text-size": ["interpolate", ["linear"], ["zoom"], $size],
        "text-max-width": 8
      },
      "paint": { "text-color": "$label", "text-halo-color": "$halo", "text-halo-width": 1.6, "text-opacity": $opacity } }"""
        return listOf(
            layer("place-local", """"village","suburb","neighbourhood","hamlet"""", """"minzoom": 9,""", "9, 10, 16, 12"),
            layer("place-town", """"town"""", """"minzoom": 6,""", "6, 11, 14, 14"),
            layer("place-city", """"city"""", "", "3, 11, 8, 14, 14, 16"),
            layer("place-state", """"state","province"""", """"minzoom": 3, "maxzoom": 8,""", "3, 10, 7, 14", englishName),
            layer("place-country", """"country"""", """"maxzoom": 7,""", "2, 11, 6, 17", englishName)
        ).joinToString(",").removePrefix("\n")
    }

    private fun lerpColor(a: Color, b: Color, t: Float): Color = Color(
        red = a.red + (b.red - a.red) * t,
        green = a.green + (b.green - a.green) * t,
        blue = a.blue + (b.blue - a.blue) * t,
        alpha = 1f
    )
}

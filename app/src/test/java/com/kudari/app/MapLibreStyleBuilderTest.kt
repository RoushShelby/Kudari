package com.kudari.app

import com.kudari.app.data.MapLibreStyleBuilder
import com.kudari.app.model.MapStyle
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MapLibreStyleBuilderTest {

    private fun layers(json: String): Map<String, JSONObject> {
        val arr = JSONObject(json).getJSONArray("layers")
        return (0 until arr.length()).associate { i ->
            val layer = arr.getJSONObject(i)
            layer.getString("id") to layer
        }
    }

    private fun visibility(layer: JSONObject?): String =
        layer?.optJSONObject("layout")?.optString("visibility", "visible") ?: "missing"

    @Test
    fun `every vector style is valid json with keyless OpenFreeMap tiles`() {
        MapStyle.entries.filter { it != MapStyle.SATELLITE }.forEach { style ->
            listOf(true, false).forEach { dark ->
                val json = MapLibreStyleBuilder.build(style, dark, buildings3d = false)
                val root = JSONObject(json)
                assertEquals(8, root.getInt("version"))
                val url = root.getJSONObject("sources").getJSONObject("openmaptiles").getString("url")
                assertEquals(MapLibreStyleBuilder.OPENFREEMAP_TILEJSON, url)
                assertTrue(root.getString("glyphs").contains("{fontstack}"))
            }
        }
    }

    @Test
    fun `3D mode shows extruded buildings and hides flat footprints`() {
        val l3 = layers(MapLibreStyleBuilder.build(MapStyle.MODERN, true, buildings3d = true))
        assertEquals("fill-extrusion", l3[MapLibreStyleBuilder.LAYER_BUILDING_3D]?.getString("type"))
        assertEquals("visible", visibility(l3[MapLibreStyleBuilder.LAYER_BUILDING_3D]))
        assertEquals("none", visibility(l3[MapLibreStyleBuilder.LAYER_BUILDING_FLAT]))
        assertEquals("none", visibility(l3[MapLibreStyleBuilder.LAYER_BUILDING_OUTLINE]))

        val l2 = layers(MapLibreStyleBuilder.build(MapStyle.MODERN, true, buildings3d = false))
        assertEquals("none", visibility(l2[MapLibreStyleBuilder.LAYER_BUILDING_3D]))
        assertEquals("visible", visibility(l2[MapLibreStyleBuilder.LAYER_BUILDING_FLAT]))
        assertEquals("visible", visibility(l2[MapLibreStyleBuilder.LAYER_BUILDING_OUTLINE]))
    }

    @Test
    fun `names go from neighborhoods to countries as the map zooms out`() {
        listOf(MapStyle.MODERN, MapStyle.RALLY).forEach { style ->
            val all = layers(MapLibreStyleBuilder.build(style, true, buildings3d = false)).values
                .filter { it.optString("source-layer") == "place" }
            val classes = all.flatMap { layer ->
                val listed = layer.getJSONArray("filter").getJSONArray(2).getJSONArray(1)
                (0 until listed.length()).map { listed.getString(it) }
            }
            assertTrue(classes.containsAll(listOf("suburb", "town", "city", "state", "country")))
            assertEquals("each kind of place is named once", classes.size, classes.toSet().size)
            // A size looked up per place left the Moto E4 without city names.
            assertTrue(layers(MapLibreStyleBuilder.build(style, true, buildings3d = false)).keys.containsAll(listOf("border-state", "border-country")))
            all.forEach { assertEquals("interpolate", it.getJSONObject("layout").getJSONArray("text-size").getString(0)) }
        }
    }

    @Test
    fun `old phones get an empty 3D layer right below the names`() {
        val old = JSONObject(MapLibreStyleBuilder.build(MapStyle.MODERN, true, buildings3d = false, oldGraphics = true))
        val ids = old.getJSONArray("layers").let { all -> (0 until all.length()).map { all.getJSONObject(it).getString("id") } }
        assertEquals(ids.indexOf("road-label") - 1, ids.indexOf(MapLibreStyleBuilder.NAMES_ON_TOP))
        assertEquals("map", layers(old.toString())["place-city"]!!.getJSONObject("layout").getString("text-pitch-alignment"))
        assertTrue(old.getJSONObject("sources").has(MapLibreStyleBuilder.NAMES_ON_TOP))

        val new = layers(MapLibreStyleBuilder.build(MapStyle.MODERN, true, buildings3d = false))
        assertEquals(null, new[MapLibreStyleBuilder.NAMES_ON_TOP])
    }

    @Test
    fun `modern style at night uses the dark navy ground when not tinted`() {
        val bg = layers(MapLibreStyleBuilder.build(MapStyle.MODERN, true, buildings3d = false))["background"]!!
        assertEquals("#0B0E14", bg.getJSONObject("paint").getString("background-color"))
    }

    @Test
    fun `only the modern style raises 3D buildings`() {
        val l = layers(MapLibreStyleBuilder.build(MapStyle.MINIMAL, true, buildings3d = true))
        assertEquals("none", visibility(l[MapLibreStyleBuilder.LAYER_BUILDING_3D]))
        assertEquals("visible", visibility(l[MapLibreStyleBuilder.LAYER_BUILDING_FLAT]))
        val rally = layers(MapLibreStyleBuilder.build(MapStyle.RALLY, true, buildings3d = true))
        assertEquals(null, rally[MapLibreStyleBuilder.LAYER_BUILDING_3D])
        assertTrue(rally.containsKey(MapLibreStyleBuilder.LAYER_BUILDING_FLAT))
    }

    @Test
    fun `rally style has dirt roads, grass ground and 3D scenery layers`() {
        listOf(true, false).forEach { dark ->
            val json = MapLibreStyleBuilder.build(MapStyle.RALLY, dark, buildings3d = true)
            val root = JSONObject(json)
            val sources = root.getJSONObject("sources")
            assertTrue(sources.has(MapLibreStyleBuilder.SOURCE_RALLY_SCENERY))
            assertTrue(sources.has(MapLibreStyleBuilder.SOURCE_RALLY_FINISH))
            val l = layers(json)
            assertEquals(
                MapLibreStyleBuilder.IMAGE_RALLY_DIRT,
                l["rally-road"]!!.getJSONObject("paint").getString("line-pattern")
            )
            assertEquals(
                MapLibreStyleBuilder.IMAGE_RALLY_GRASS,
                l["background"]!!.getJSONObject("paint").getString("background-pattern")
            )
            assertEquals("fill-extrusion", l["rally-scenery-3d"]!!.getString("type"))
            assertEquals("fill-extrusion", l["rally-finish-3d"]!!.getString("type"))
            // The road width is an interpolate on zoom with data-driven stops.
            val width = l["rally-road"]!!.getJSONObject("paint").getJSONArray("line-width")
            assertEquals("interpolate", width.getString(0))
        }
    }

    @Test
    fun `theme colors tint the map`() {
        val accent = androidx.compose.ui.graphics.Color(0xFF22C55E)
        val surface = androidx.compose.ui.graphics.Color(0xFF101418)
        val plain = MapLibreStyleBuilder.resolveTheme(MapStyle.MODERN, true, null, null)!!
        val tinted = MapLibreStyleBuilder.resolveTheme(MapStyle.MODERN, true, accent, surface)!!
        assertTrue(tinted.motorwayCasing.green > plain.motorwayCasing.green)
        assertTrue(tinted.ground != plain.ground)
        // Minimal keeps its neutral ground and only picks up the accent on highways.
        val minimalPlain = MapLibreStyleBuilder.resolveTheme(MapStyle.MINIMAL, false, null, null)!!
        val minimalTinted = MapLibreStyleBuilder.resolveTheme(MapStyle.MINIMAL, false, accent, surface)!!
        assertEquals(minimalPlain.ground, minimalTinted.ground)
        assertTrue(minimalTinted.motorwayCasing != minimalPlain.motorwayCasing)
    }

    @Test
    fun `satellite style is a raster style`() {
        val root = JSONObject(MapLibreStyleBuilder.build(MapStyle.SATELLITE, true, buildings3d = true))
        assertEquals("raster", root.getJSONObject("sources").getJSONObject("sat").getString("type"))
    }

    @Test
    fun `unknown or missing map style falls back to modern`() {
        assertEquals(MapStyle.MODERN, MapStyle.fromKey(null))
        assertEquals(MapStyle.MODERN, MapStyle.fromKey("NOPE"))
    }

    @Test
    fun `old saved map styles map onto the four new ones`() {
        assertEquals(MapStyle.MODERN, MapStyle.fromKey("NAVY"))
        assertEquals(MapStyle.MODERN, MapStyle.fromKey("STREET"))
        assertEquals(MapStyle.MINIMAL, MapStyle.fromKey("SILVER"))
        assertEquals(MapStyle.MINIMAL, MapStyle.fromKey("MIDNIGHT"))
        assertEquals(MapStyle.RALLY, MapStyle.fromKey("DAYLIGHT"))
        assertEquals(MapStyle.SATELLITE, MapStyle.fromKey("SATELLITE"))
        assertEquals(4, MapStyle.entries.size)
    }
}

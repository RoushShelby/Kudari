package com.example

import com.example.data.MapLibreStyleBuilder
import com.example.model.MapStyle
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
    fun `modern style at night uses the dark navy ground when not tinted`() {
        val bg = layers(MapLibreStyleBuilder.build(MapStyle.MODERN, true, buildings3d = false))["background"]!!
        assertEquals("#0B0E14", bg.getJSONObject("paint").getString("background-color"))
    }

    @Test
    fun `only the modern style raises 3D buildings`() {
        listOf(MapStyle.MINIMAL, MapStyle.RALLY).forEach { style ->
            val l = layers(MapLibreStyleBuilder.build(style, true, buildings3d = true))
            assertEquals("none", visibility(l[MapLibreStyleBuilder.LAYER_BUILDING_3D]))
            assertEquals("visible", visibility(l[MapLibreStyleBuilder.LAYER_BUILDING_FLAT]))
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

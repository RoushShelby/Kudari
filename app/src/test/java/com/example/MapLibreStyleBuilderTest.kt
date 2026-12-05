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
        val l3 = layers(MapLibreStyleBuilder.build(MapStyle.NAVY, true, buildings3d = true))
        assertEquals("fill-extrusion", l3[MapLibreStyleBuilder.LAYER_BUILDING_3D]?.getString("type"))
        assertEquals("visible", visibility(l3[MapLibreStyleBuilder.LAYER_BUILDING_3D]))
        assertEquals("none", visibility(l3[MapLibreStyleBuilder.LAYER_BUILDING_FLAT]))
        assertEquals("none", visibility(l3[MapLibreStyleBuilder.LAYER_BUILDING_OUTLINE]))

        val l2 = layers(MapLibreStyleBuilder.build(MapStyle.NAVY, true, buildings3d = false))
        assertEquals("none", visibility(l2[MapLibreStyleBuilder.LAYER_BUILDING_3D]))
        assertEquals("visible", visibility(l2[MapLibreStyleBuilder.LAYER_BUILDING_FLAT]))
        assertEquals("visible", visibility(l2[MapLibreStyleBuilder.LAYER_BUILDING_OUTLINE]))
    }

    @Test
    fun `navy style uses the dark navy ground`() {
        val bg = layers(MapLibreStyleBuilder.build(MapStyle.NAVY, false, buildings3d = false))["background"]!!
        assertEquals("#0B0E14", bg.getJSONObject("paint").getString("background-color"))
    }

    @Test
    fun `satellite style is a raster style`() {
        val root = JSONObject(MapLibreStyleBuilder.build(MapStyle.SATELLITE, true, buildings3d = true))
        assertEquals("raster", root.getJSONObject("sources").getJSONObject("sat").getString("type"))
    }

    @Test
    fun `unknown or missing map style falls back to navy`() {
        assertEquals(MapStyle.NAVY, MapStyle.fromKey(null))
        assertEquals(MapStyle.NAVY, MapStyle.fromKey("NOPE"))
    }
}

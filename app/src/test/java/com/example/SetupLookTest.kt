package com.example

import com.example.model.MapStyle
import com.example.ui.screens.SetupLook
import com.example.ui.theme.AppUiStyle
import org.junit.Assert.assertEquals
import org.junit.Test

class SetupLookTest {
    @Test
    fun eachLookSetsTheMatchingUiAndMap() {
        assertEquals(AppUiStyle.MINIMAL, SetupLook.MINIMAL.uiStyle)
        assertEquals(MapStyle.MINIMAL, SetupLook.MINIMAL.mapStyle)
        assertEquals(AppUiStyle.RALLY, SetupLook.RALLY.uiStyle)
        assertEquals(MapStyle.RALLY, SetupLook.RALLY.mapStyle)
        assertEquals(MapStyle.MODERN, SetupLook.MODERN.mapStyle)
        assertEquals(listOf("Minimal", "Rally", "Modern"), SetupLook.entries.map { it.title })
    }
}

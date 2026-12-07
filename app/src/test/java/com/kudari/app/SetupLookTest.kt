package com.kudari.app

import com.kudari.app.model.MapStyle
import com.kudari.app.ui.screens.SetupLook
import com.kudari.app.ui.theme.AppUiStyle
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

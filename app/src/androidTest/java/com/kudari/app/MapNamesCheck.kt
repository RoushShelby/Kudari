package com.kudari.app

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.kudari.app.data.MapTileCache
import com.kudari.app.model.MapStyle
import com.kudari.app.model.RouteLineColor
import com.kudari.app.model.RouteLineStyle
import com.kudari.app.ui.components.InteractiveRouteMap
import com.kudari.app.ui.components.MapCameraState
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** TEMPORARY: pictures of the map in 3D and 2D on an emulator, to find why names vanish in 2D. */
@RunWith(AndroidJUnit4::class)
class MapNamesCheck {
    @Test
    fun takePictures() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val folder = File(instrumentation.targetContext.getExternalFilesDir(null), "names").apply { mkdirs() }
        val threeD = mutableStateOf(true)
        val camera = MapCameraState(initialZoom = 17.0)

        fun picture(name: String, waitMs: Long) {
            SystemClock.sleep(waitMs)
            val full = instrumentation.uiAutomation.takeScreenshot()
            val shot = Bitmap.createScaledBitmap(full, full.width / 2, full.height / 2, true)
            File(folder, "$name.jpg").outputStream().use { shot.compress(Bitmap.CompressFormat.JPEG, 70, it) }
        }

        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    MaterialTheme {
                        val tilted by threeD
                        InteractiveRouteMap(
                            cameraState = camera,
                            mapStyle = MapStyle.entries.first { it.buildings3d },
                            lineStyle = RouteLineStyle.entries.first(),
                            lineColor = RouteLineColor.entries.first(),
                            lineWidthDp = 5f,
                            currentLocation = null,
                            trackedPath = emptyList(),
                            activeSpeedLimitMph = 30,
                            routeOptions = emptyList(),
                            selectedRouteIndex = 0,
                            selectedDestination = null,
                            showPois = false,
                            followGps = false,
                            recenterNonce = 0,
                            tileCache = MapTileCache(),
                            onUserPan = {},
                            threeD = tilted,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
            picture("1-3d", 45_000)
            scenario.onActivity { threeD.value = false }
            picture("2-2d", 12_000)
            scenario.onActivity { camera.zoomLevel = 14.0 }
            picture("3-2d-far", 15_000)
            scenario.onActivity { threeD.value = true }
            picture("4-3d-far", 12_000)
        }
    }
}

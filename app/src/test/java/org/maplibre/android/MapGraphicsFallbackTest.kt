package org.maplibre.android

import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The map has to draw on phones without Vulkan, such as the Moto E4 (Android 7.1). MapLibre's plain
 * android-sdk package is Vulkan only and crashes there. In MapLibre's package because its choice of
 * graphics is package-private.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [25, 36])
class MapGraphicsFallbackTest {
  private val context = ApplicationProvider.getApplicationContext<Context>()

  @Test fun phoneWithoutVulkanDrawsWithOpenGl() {
    vulkan(false)
    assertEquals(RenderingEngine.Type.OPENGL, RenderingEngine.getDefaultRenderingEngine(context))
  }

  @Test fun phoneWithVulkanKeepsIt() {
    vulkan(true)
    assertEquals(RenderingEngine.Type.VULKAN, RenderingEngine.getDefaultRenderingEngine(context))
  }

  private fun vulkan(supported: Boolean) = shadowOf(context.packageManager)
    .setSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_VERSION, VULKAN_1_0_3, supported)

  private companion object {
    const val VULKAN_1_0_3 = 0x400003
  }
}

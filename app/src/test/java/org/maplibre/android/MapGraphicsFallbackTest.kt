package org.maplibre.android

import android.content.pm.PackageManager
import com.kudari.app.ui.components.canDrawRaisedBuildings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowApplicationPackageManager

/**
 * The map has to draw on phones without Vulkan, such as the Moto E4 (Android 7.1). MapLibre's plain
 * android-sdk package is Vulkan only and crashes there. In MapLibre's package because its choice of
 * graphics is package-private.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [25, 36], shadows = [VulkanPackageManager::class])
class MapGraphicsFallbackTest {
  @Test fun phoneWithoutVulkanDrawsWithOpenGl() {
    VulkanPackageManager.vulkanVersion = 0
    assertEquals(RenderingEngine.Type.OPENGL, chosen())
    assertFalse("raised buildings are too slow there", canDrawRaisedBuildings(RuntimeEnvironment.getApplication()))
  }

  @Test fun phoneWithVulkanKeepsIt() {
    VulkanPackageManager.vulkanVersion = 0x400003
    assertEquals(RenderingEngine.Type.VULKAN, chosen())
    assertTrue(canDrawRaisedBuildings(RuntimeEnvironment.getApplication()))
  }

  private fun chosen() = RenderingEngine.getDefaultRenderingEngine(RuntimeEnvironment.getApplication())
}

/** Robolectric answers "no" to every question about a feature's version, so this one answers for Vulkan. */
@Implements(className = "android.app.ApplicationPackageManager", isInAndroidSdk = false)
class VulkanPackageManager : ShadowApplicationPackageManager() {
  @Implementation
  public override fun hasSystemFeature(name: String, version: Int): Boolean =
    name == PackageManager.FEATURE_VULKAN_HARDWARE_VERSION && vulkanVersion >= version

  companion object {
    var vulkanVersion = 0
  }
}

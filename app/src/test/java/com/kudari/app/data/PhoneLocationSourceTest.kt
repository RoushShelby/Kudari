package com.kudari.app.data

import android.Manifest
import android.app.Application
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock

/** The phone's own location, used when Google's location service fails or stays silent. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [25, 36])
class PhoneLocationSourceTest {
  private val app = ApplicationProvider.getApplicationContext<Application>().also {
    shadowOf(it).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
  }
  private val manager = app.getSystemService(Context.LOCATION_SERVICE) as LocationManager
  private val fixes = mutableListOf<String?>()
  private val source = PhoneLocationSource(manager) { fixes += it.provider }

  private fun provider(name: String, on: Boolean) = shadowOf(manager).setProviderEnabled(name, on)

  private fun arrive(provider: String) {
    ShadowSystemClock.advanceBy(Duration.ofSeconds(2))
    shadowOf(manager).simulateLocation(
      Location(provider).apply {
        latitude = 30.0
        longitude = -97.0
        accuracy = 10f
        time = System.currentTimeMillis()
        elapsedRealtimeNanos = android.os.SystemClock.elapsedRealtimeNanos()
      }
    )
    shadowOf(Looper.getMainLooper()).idle()
  }

  @Test fun networkFixesCountUntilGpsHasOne() {
    provider(LocationManager.GPS_PROVIDER, true)
    provider(LocationManager.NETWORK_PROVIDER, true)
    source.start()
    arrive(LocationManager.NETWORK_PROVIDER)
    arrive(LocationManager.GPS_PROVIDER)
    arrive(LocationManager.NETWORK_PROVIDER)
    assertEquals(listOf("network", "gps"), fixes)
  }

  @Test fun startsWhenLocationIsTurnedOnLater() {
    provider(LocationManager.GPS_PROVIDER, false)
    provider(LocationManager.NETWORK_PROVIDER, false)
    source.start()
    provider(LocationManager.GPS_PROVIDER, true)
    arrive(LocationManager.GPS_PROVIDER)
    assertEquals(listOf("gps"), fixes)
  }

  @Test fun stopsForGood() {
    provider(LocationManager.GPS_PROVIDER, true)
    source.start()
    source.stop()
    arrive(LocationManager.GPS_PROVIDER)
    assertEquals(emptyList<String>(), fixes)
  }
}

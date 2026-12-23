package com.kudari.app.data

import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Android 7 to 10 call every method of a location listener, and a missing one crashes the app. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [25, 36])
class PhoneGpsListenerTest {
  @Suppress("DEPRECATION")
  @Test fun takesEveryCallOldAndroidMakes() {
    val fixes = mutableListOf<Location>()
    val listener: LocationListener = PhoneGpsListener { fixes += it }

    listener.onProviderDisabled(LocationManager.GPS_PROVIDER)
    listener.onProviderEnabled(LocationManager.GPS_PROVIDER)
    listener.onStatusChanged(LocationManager.GPS_PROVIDER, 2, Bundle())
    listener.onLocationChanged(Location(LocationManager.GPS_PROVIDER))

    assertEquals(1, fixes.size)
  }
}

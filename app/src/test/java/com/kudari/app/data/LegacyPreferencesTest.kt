package com.kudari.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LegacyPreferencesTest {
  private val context: Context = ApplicationProvider.getApplicationContext()

  @Test fun movesOldSettingsAndClearsOldFile() {
    context.getSharedPreferences("old_prefs", Context.MODE_PRIVATE).edit()
      .putBoolean("flag", true).putString("mode", "dark").putInt("count", 3).commit()

    val prefs = context.preferencesMovedFrom("old_prefs", "new_prefs")

    assertEquals(true, prefs.getBoolean("flag", false))
    assertEquals("dark", prefs.getString("mode", null))
    assertEquals(3, prefs.getInt("count", 0))
    assertTrue(context.getSharedPreferences("old_prefs", Context.MODE_PRIVATE).all.isEmpty())
  }

  @Test fun keepsNewSettingsWhenBothExist() {
    context.getSharedPreferences("old_b", Context.MODE_PRIVATE).edit().putString("mode", "old").commit()
    context.getSharedPreferences("new_b", Context.MODE_PRIVATE).edit().putString("mode", "new").commit()

    val prefs = context.preferencesMovedFrom("old_b", "new_b")

    assertEquals("new", prefs.getString("mode", null))
    assertTrue(context.getSharedPreferences("old_b", Context.MODE_PRIVATE).all.isEmpty())
  }

  @Test fun freshInstallGetsEmptySettings() {
    assertTrue(context.preferencesMovedFrom("old_c", "new_c").all.isEmpty())
  }
}

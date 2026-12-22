package com.kudari.app.ui.theme

import android.content.Context
import com.kudari.app.data.TripRepository
import com.kudari.app.model.DriverPreferences
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ThemeBackupTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val photo = listOf(0xFF123456.toInt(), 0xFF654321.toInt(), 0xFF22AA88.toInt())

    /** What an uninstall leaves behind: nothing. */
    private fun reinstalled(): ThemePreferencesStore {
        context.getSharedPreferences("kudari_theme_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        return ThemePreferencesStore(context)
    }

    private fun throughDrive(store: ThemePreferencesStore): JSONObject {
        val snapshot = TripRepository.buildSnapshot(emptyList(), DriverPreferences(), 42L, theme = store.backupJson())
        return JSONObject(snapshot.toString()).getJSONObject("theme")
    }

    @Test fun aNewInstallStartsWithTheKudariColors() {
        val settings = reinstalled().settings.value
        assertEquals(ThemeColorSource.KUDARI, settings.colorSource)
        assertEquals(AppUiStyle.RALLY, settings.uiStyle)
        assertEquals(null, settings.activeSeeds)
    }

    @Test fun aPhotoPaletteComesBackAfterAReinstall() {
        val store = reinstalled()
        store.setUiStyle(AppUiStyle.MINIMAL)
        store.setThemeMode(AppThemeMode.DARK)
        store.applyPhotoColors(photo)
        val before = store.settings.value
        val backup = throughDrive(store)

        val fresh = reinstalled()
        fresh.restore(backup)
        assertEquals(before.copy(setupDone = true), fresh.settings.value)
        assertEquals(ThemeColorSource.PHOTO, fresh.settings.value.colorSource)
        // Still there the next time the app opens.
        assertEquals(fresh.settings.value, ThemePreferencesStore(context).settings.value)
    }

    @Test fun aHandPickedPaletteComesBackAfterAReinstall() {
        val store = reinstalled()
        val seeds = SeedPalette(photo[0], photo[1], photo[2])
        store.setCustomSeeds(seeds)
        val backup = throughDrive(store)

        val fresh = reinstalled()
        fresh.restore(backup)
        assertEquals(seeds, fresh.settings.value.activeSeeds)
    }

    @Test fun anOlderBackupLeavesTheColorsAlone() {
        val store = reinstalled()
        store.applyPhotoColors(photo)
        val before = store.settings.value
        store.restore(null)
        store.restore(JSONObject())
        assertEquals(before, store.settings.value)
        assertTrue(before.photoColors.isNotEmpty())
    }
}

package com.kudari.app.ui.screens

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.kudari.app.model.DriverPreferences
import com.kudari.app.data.ProfileAvatarMode
import com.kudari.app.ui.ScaledContent
import com.kudari.app.ui.SmallPhoneScale
import com.kudari.app.ui.components.RallyBottomBar
import com.kudari.app.ui.components.RallyNavItem
import com.kudari.app.ui.theme.AppThemeSettings
import com.kudari.app.ui.theme.AppUiStyle
import com.kudari.app.ui.theme.KudariTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Settings menu shows all of itself, without scrolling, on small and big phones. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsMenuFitTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    // 360 x 640 dp less the status bar and the three buttons.
    @Config(qualifiers = "w360dp-h568dp-xhdpi")
    @Test fun fitsAMotoE4() = menuFits("e4", SmallPhoneScale.scaleFor(1280, 320))

    @Config(qualifiers = "w384dp-h760dp-xhdpi")
    @Test fun fitsAGalaxyS25Ultra() = menuFits("s25ultra")

    // A small current phone, with the three buttons on.
    @Config(qualifiers = "w360dp-h708dp-xhdpi")
    @Test fun fitsASmallerGalaxy() = menuFits("s23")

    private fun menuFits(name: String, scale: Float = 1f) {
        var style by mutableStateOf(AppUiStyle.RALLY)
        compose.setContent {
            KudariTheme(darkTheme = true, uiStyle = style) {
                Column {
                    Box(Modifier.weight(1f)) { ScaledContent(scale) { Menu(style) } }
                    if (style == AppUiStyle.RALLY) {
                        val icon = Icons.Filled.Navigation
                        RallyBottomBar(
                            items = listOf("Live Drive", "Trips", "Garage", "Settings").map { RallyNavItem(it, icon, icon, it) },
                            selectedIndex = 3,
                            onSelect = {}
                        )
                    } else {
                        // Material's own tab bar and the line above it.
                        Spacer(Modifier.height(81.dp))
                    }
                }
            }
        }
        AppUiStyle.entries.forEach { s ->
            style = s
            compose.waitForIdle()
            shot("$name-$s")
            compose.onNodeWithTag("settings_menu_fun").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            val scroll = compose.onNodeWithTag("settings_list").fetchSemanticsNode()
                .config[SemanticsProperties.VerticalScrollAxisRange]
            assertEquals("$name $s still scrolls", 0f, scroll.maxValue(), 0f)
        }
    }

    // Temporary: pictures to look at while this is being made.
    private fun shot(name: String) = compose.runOnUiThread {
        val view = compose.activity.window.decorView
        val picture = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(picture))
        val file = java.io.File("build/ui-shots/$name.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { picture.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    @androidx.compose.runtime.Composable
    private fun Menu(style: AppUiStyle) = SettingsScreen(
        themeSettings = AppThemeSettings(uiStyle = style),
        isDarkThemeActive = true,
        driverPreferences = DriverPreferences(),
        gpsStatusLabel = "GPS locked",
        hasGpsLock = true,
        activeRoadName = "Main Street",
        isSignedIn = false,
        cloudBackupEnabled = false,
        showCurrentSpeedWhileDriving = true,
        unsyncedLocalCount = 0,
        backingUpLocalDrives = false,
        userDisplayName = "Driver",
        userEmail = "",
        userPhotoUrl = null,
        avatarMode = ProfileAvatarMode.RALLY_WHEEL,
        customAvatarPath = null,
        onSelectThemeMode = {},
        onToggleDynamicColor = {},
        onToggleCloudBackup = {},
        driveFolderName = null,
        lastDriveBackupAtMs = 0L,
        onChangeDriveFolder = {},
        onToggleShowCurrentSpeedWhileDriving = {},
        onPickCustomAvatar = {},
        onUseGoogleAvatar = {},
        onUseDefaultRallyWheel = {},
        onBackupLocalDrivesNow = {},
        onGoogleSignInSuccess = {},
        onSelectMapStyle = {},
        onSelectLineStyle = {},
        onSelectLineColor = {},
        onLineWidthChanged = {},
        onUnitsChanged = {},
        onVibrationChanged = {},
        onAvoidTollsChanged = {},
        timeStagesOverLimit = false,
        onTimeStagesOverLimitChanged = {},
        onSignOut = {}
    )
}

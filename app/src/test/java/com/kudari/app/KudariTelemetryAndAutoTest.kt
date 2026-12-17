package com.kudari.app

import android.content.Context
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarIcon
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.core.graphics.drawable.IconCompat
import androidx.test.core.app.ApplicationProvider
import com.kudari.app.data.LocalBackupPreferencesStore
import com.kudari.app.data.ProfileAvatarMode
import com.kudari.app.data.TrafficAndRoutingService
import com.kudari.app.model.RoutePointSample
import com.kudari.app.model.SpeedSample
import com.kudari.app.model.UnitFormatter
import com.kudari.app.ui.components.ResolvedProfileAvatar
import com.kudari.app.ui.components.interpolateRoutePose
import com.kudari.app.ui.components.resolveGForceTimeline
import com.kudari.app.ui.components.resolveProfileAvatar
import com.kudari.app.ui.components.speedHeatmapColor
import com.kudari.app.ui.theme.HyperMint
import com.kudari.app.ui.theme.SignalCrimson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class KudariTelemetryAndAutoTest {

    @Test
    fun `android auto navigation template action strip builds without throwing`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        for (isRecording in listOf(false, true)) {
            val startStopIcon = CarIcon.Builder(
                IconCompat.createWithResource(
                    context,
                    if (isRecording) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
                )
            )
                .setTint(if (isRecording) CarColor.RED else CarColor.GREEN)
                .build()

            val actionStrip = ActionStrip.Builder()
                .addAction(
                    Action.Builder()
                        .setTitle(if (isRecording) "STOP" else "START")
                        .setIcon(startStopIcon)
                        .setOnClickListener { }
                        .build()
                )
                .build()

            val template = NavigationTemplate.Builder()
                .setActionStrip(actionStrip)
                .build()

            assertNotNull(template)
            assertEquals(1, template.actionStrip?.actions?.size)
        }
    }

    @Test
    fun `g-force timeline and formatting convert m_s2 to g and compute lat lon vectors`() {
        assertEquals("1.00 g", UnitFormatter.formatGForce(9.80665))

        val samples = listOf(
            SpeedSample(elapsedSeconds = 0L, speedMph = 30.0, speedLimitMph = 45.0, accelerationMs2 = 0.0),
            SpeedSample(elapsedSeconds = 1L, speedMph = 40.0, speedLimitMph = 45.0, accelerationMs2 = 4.47),
            SpeedSample(elapsedSeconds = 2L, speedMph = 35.0, speedLimitMph = 45.0, accelerationMs2 = 2.23)
        )
        val route = listOf(
            RoutePointSample(30.5100, -97.8500, 30.0),
            RoutePointSample(30.5100, -97.8490, 40.0),
            RoutePointSample(30.5105, -97.8482, 35.0)
        )

        val timeline = resolveGForceTimeline(samples, route)
        assertEquals(3, timeline.size)
        // Accelerating 30 -> 40 mph in 1s yields positive longitudinal G (~+0.46g)
        assertTrue(timeline[1].longitudinalG > 0.35)
        // Braking 40 -> 35 mph in 1s yields negative longitudinal G (~-0.23g)
        assertTrue(timeline[2].longitudinalG < -0.15)
        // Turning north-east from east yields non-zero lateral G
        assertTrue(abs(timeline[2].lateralG) > 0.05)
    }

    @Test
    fun `heatmap color transitions smoothly and replay pose interpolates accurately`() {
        assertEquals(HyperMint, speedHeatmapColor(speedMph = 35.0, speedLimitMph = 45.0))
        assertEquals(SignalCrimson, speedHeatmapColor(speedMph = 70.0, speedLimitMph = 45.0))

        val pts = listOf(
            RoutePointSample(30.5000, -97.8500, 45.0),
            RoutePointSample(30.5100, -97.8500, 55.0)
        )
        val mid = interpolateRoutePose(pts, 0.5f)
        assertNotNull(mid)
        assertEquals(30.5050, mid!!.lat, 0.0001)
        assertEquals(-97.8500, mid.lng, 0.0001)
        // Moving due North => bearing ~0°
        assertTrue(mid.bearingDeg < 5f || mid.bearingDeg > 355f)
    }

    @Test
    fun `active drive current speed HUD preference defaults true and persists across store instances`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val storeA = LocalBackupPreferencesStore(context)
        assertTrue(storeA.backupSettings.value.showCurrentSpeedWhileDriving)

        storeA.setShowCurrentSpeedWhileDriving(false)
        assertFalse(storeA.backupSettings.value.showCurrentSpeedWhileDriving)

        val storeB = LocalBackupPreferencesStore(context)
        assertFalse(storeB.backupSettings.value.showCurrentSpeedWhileDriving)

        storeB.setShowCurrentSpeedWhileDriving(true)
        assertTrue(LocalBackupPreferencesStore(context).backupSettings.value.showCurrentSpeedWhileDriving)
    }

    @Test
    fun `profile avatar resolves rally wheel locally, google photo on sign-in, and custom photo when chosen`() {
        // 1. Local user defaults to grey rally steering wheel
        val localDefault = resolveProfileAvatar(
            isSignedIn = false,
            googlePhotoUrl = null,
            avatarMode = ProfileAvatarMode.AUTO,
            customAvatarPath = null
        )
        assertEquals(ResolvedProfileAvatar.DefaultRallyWheel, localDefault)

        // 2. Signed in with Google automatically switches to Google account photo
        val googleUrl = "https://lh3.googleusercontent.com/a/example-photo"
        val googleAuto = resolveProfileAvatar(
            isSignedIn = true,
            googlePhotoUrl = googleUrl,
            avatarMode = ProfileAvatarMode.AUTO,
            customAvatarPath = null
        )
        assertEquals(ResolvedProfileAvatar.GooglePhoto(googleUrl), googleAuto)

        // 3. User custom photo overrides both local default and Google photo
        val customPhoto = resolveProfileAvatar(
            isSignedIn = true,
            googlePhotoUrl = googleUrl,
            avatarMode = ProfileAvatarMode.CUSTOM,
            customAvatarPath = "/data/user/0/com.kudari.app/files/custom.img"
        )
        assertEquals(
            ResolvedProfileAvatar.CustomFile("/data/user/0/com.kudari.app/files/custom.img"),
            customPhoto
        )

        // 4. Explicit Rally Wheel mode resets to grey rally steering wheel even if signed in
        val forcedWheel = resolveProfileAvatar(
            isSignedIn = true,
            googlePhotoUrl = googleUrl,
            avatarMode = ProfileAvatarMode.RALLY_WHEEL,
            customAvatarPath = null
        )
        assertEquals(ResolvedProfileAvatar.DefaultRallyWheel, forcedWheel)
    }
}

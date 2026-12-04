package com.example

import android.content.Context
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarIcon
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.core.graphics.drawable.IconCompat
import androidx.test.core.app.ApplicationProvider
import com.example.data.LocalBackupPreferencesStore
import com.example.data.ProfileAvatarMode
import com.example.data.TrafficAndRoutingService
import com.example.model.RoutePointSample
import com.example.model.SpeedSample
import com.example.model.UnitFormatter
import com.example.ui.components.ResolvedProfileAvatar
import com.example.ui.components.interpolateRoutePose
import com.example.ui.components.resolveGForceTimeline
import com.example.ui.components.resolveProfileAvatar
import com.example.ui.components.speedHeatmapColor
import com.example.ui.theme.HyperMint
import com.example.ui.theme.SignalCrimson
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
class DrivePulseTelemetryAndAutoTest {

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
    fun `dynamic road corridor speed limits transition 45 to 50 to 55 to 60 and reject side streets`() {
        val rm1431Ways = listOf(
            TrafficAndRoutingService.RoadWaySegment(
                wayId = 1L,
                name = "RM 1431",
                highwayClass = "primary",
                maxSpeedMph = 45,
                forwardSpeedMph = null,
                backwardSpeedMph = null,
                points = listOf(30.5100 to -97.8600, 30.5100 to -97.8500)
            ),
            TrafficAndRoutingService.RoadWaySegment(
                wayId = 2L,
                name = "RM 1431",
                highwayClass = "primary",
                maxSpeedMph = 50,
                forwardSpeedMph = null,
                backwardSpeedMph = null,
                points = listOf(30.5100 to -97.8500, 30.5100 to -97.8400)
            ),
            TrafficAndRoutingService.RoadWaySegment(
                wayId = 3L,
                name = "RM 1431",
                highwayClass = "primary",
                maxSpeedMph = 55,
                forwardSpeedMph = null,
                backwardSpeedMph = null,
                points = listOf(30.5100 to -97.8400, 30.5100 to -97.8300)
            ),
            TrafficAndRoutingService.RoadWaySegment(
                wayId = 4L,
                name = "RM 1431",
                highwayClass = "primary",
                maxSpeedMph = 60,
                forwardSpeedMph = null,
                backwardSpeedMph = null,
                points = listOf(30.5100 to -97.8300, 30.5100 to -97.8200)
            ),
            // Crossing residential street intersecting at 90 degrees with 25 mph
            TrafficAndRoutingService.RoadWaySegment(
                wayId = 5L,
                name = "Oak Creek Ln",
                highwayClass = "residential",
                maxSpeedMph = 25,
                forwardSpeedMph = null,
                backwardSpeedMph = null,
                points = listOf(30.5090 to -97.8450, 30.5110 to -97.8450)
            )
        )

        // Heading east (90°) along RM 1431 through all 4 speed zones
        val zone45 = TrafficAndRoutingService.matchBestRoadSegment(30.5100, -97.8550, 90f, rm1431Ways, 45)
        val zone50AtCrossStreet = TrafficAndRoutingService.matchBestRoadSegment(30.5100, -97.8450, 90f, rm1431Ways, 45)
        val zone55 = TrafficAndRoutingService.matchBestRoadSegment(30.5100, -97.8350, 90f, rm1431Ways, 45)
        val zone60 = TrafficAndRoutingService.matchBestRoadSegment(30.5100, -97.8250, 90f, rm1431Ways, 45)

        assertEquals(45, zone45?.speedLimitMph)
        assertEquals(50, zone50AtCrossStreet?.speedLimitMph)
        assertEquals("RM 1431", zone50AtCrossStreet?.roadName)
        assertEquals(55, zone55?.speedLimitMph)
        assertEquals(60, zone60?.speedLimitMph)
        assertTrue(zone60?.fromRoadTag == true)
    }

    @Test
    fun `osm maxspeed parser handles mph and kmh cleanly`() {
        assertEquals(55, TrafficAndRoutingService.parseOsmMaxSpeedToMph("55 mph"))
        assertEquals(60, TrafficAndRoutingService.parseOsmMaxSpeedToMph("60 mph"))
        assertEquals(50, TrafficAndRoutingService.parseOsmMaxSpeedToMph("80 km/h"))
        assertEquals(null, TrafficAndRoutingService.parseOsmMaxSpeedToMph("none"))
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
            customAvatarPath = "/data/user/0/com.aistudio.drivepulse.vqtrkx/files/custom.img"
        )
        assertEquals(
            ResolvedProfileAvatar.CustomFile("/data/user/0/com.aistudio.drivepulse.vqtrkx/files/custom.img"),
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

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
    fun `speed limit switches at a mapped sign mid-way, per direction of travel`() {
        // One unsplit way running east, 45 mph, with a 30 mph sign at vertex 2 for eastbound
        // traffic and a 55 mph sign at vertex 1 for westbound traffic.
        val points = listOf(
            30.5100 to -97.8600,
            30.5100 to -97.8550,
            30.5100 to -97.8500,
            30.5100 to -97.8450
        )
        val way = TrafficAndRoutingService.RoadWaySegment(
            wayId = 10L,
            name = "Main St",
            highwayClass = "secondary",
            maxSpeedMph = 45,
            forwardSpeedMph = null,
            backwardSpeedMph = null,
            points = points,
            signs = listOf(
                TrafficAndRoutingService.SpeedSign(pointIndex = 2, speedMph = 30, forward = true),
                TrafficAndRoutingService.SpeedSign(pointIndex = 1, speedMph = 55, forward = false)
            )
        )
        val ways = listOf(way)

        val eastBeforeSign = TrafficAndRoutingService.matchBestRoadSegment(30.5100, -97.8510, 90f, ways, 45)
        val eastAfterSign = TrafficAndRoutingService.matchBestRoadSegment(30.5100, -97.8495, 90f, ways, 45)
        assertEquals(45, eastBeforeSign?.speedLimitMph)
        assertEquals(30, eastAfterSign?.speedLimitMph)
        // Passing the sign changes the zone key, which is what makes the switch instant.
        assertTrue(eastBeforeSign?.zoneKey != eastAfterSign?.zoneKey)

        val westBeforeSign = TrafficAndRoutingService.matchBestRoadSegment(30.5100, -97.8540, 270f, ways, 45)
        val westAfterSign = TrafficAndRoutingService.matchBestRoadSegment(30.5100, -97.8560, 270f, ways, 45)
        assertEquals(45, westBeforeSign?.speedLimitMph)
        assertEquals(55, westAfterSign?.speedLimitMph)
        // The eastbound-only 30 sign never applies to westbound traffic.
        val westPastEastSign = TrafficAndRoutingService.matchBestRoadSegment(30.5100, -97.8460, 270f, ways, 45)
        assertEquals(45, westPastEastSign?.speedLimitMph)
    }

    @Test
    fun `sign direction tags resolve against the way bearing`() {
        val eastbound = listOf(30.5100 to -97.8600, 30.5100 to -97.8500)
        assertEquals(true, TrafficAndRoutingService.signFromDirection(0, 30, "forward", eastbound)?.forward)
        assertEquals(false, TrafficAndRoutingService.signFromDirection(0, 30, "backward", eastbound)?.forward)
        // A sign facing west is read by eastbound drivers.
        assertEquals(true, TrafficAndRoutingService.signFromDirection(0, 30, "W", eastbound)?.forward)
        assertEquals(false, TrafficAndRoutingService.signFromDirection(1, 30, "90", eastbound)?.forward)
        assertEquals(null, TrafficAndRoutingService.signFromDirection(0, 30, "", eastbound))
    }

    @Test
    fun `turning onto a cross street matches the new road as soon as heading follows it`() {
        val ways = listOf(
            TrafficAndRoutingService.RoadWaySegment(
                wayId = 1L, name = "Main St", highwayClass = "primary", maxSpeedMph = 45,
                forwardSpeedMph = null, backwardSpeedMph = null,
                points = listOf(30.5100 to -97.8600, 30.5100 to -97.8400)
            ),
            TrafficAndRoutingService.RoadWaySegment(
                wayId = 2L, name = "Oak Ln", highwayClass = "residential", maxSpeedMph = 25,
                forwardSpeedMph = null, backwardSpeedMph = null,
                points = listOf(30.5100 to -97.8500, 30.5130 to -97.8500)
            )
        )
        // ~15 m up the side street, still mid-turn (heading 45 degrees).
        val midTurn = TrafficAndRoutingService.matchBestRoadSegment(30.51014, -97.8500, 45f, ways, 45)
        assertEquals(25, midTurn?.speedLimitMph)
        assertEquals(2L, midTurn?.wayId)
    }

    @Test
    fun `untagged piece of a road takes the limit of the tagged piece it joins`() {
        val ways = listOf(
            TrafficAndRoutingService.RoadWaySegment(
                wayId = 1L, name = "Ronald Reagan Blvd", highwayClass = "secondary", maxSpeedMph = 45,
                forwardSpeedMph = null, backwardSpeedMph = null,
                points = listOf(30.5100 to -97.8600, 30.5100 to -97.8500)
            ),
            // Bridge split off with no maxspeed tag.
            TrafficAndRoutingService.RoadWaySegment(
                wayId = 2L, name = "Ronald Reagan Blvd", highwayClass = "secondary", maxSpeedMph = null,
                forwardSpeedMph = null, backwardSpeedMph = null,
                points = listOf(30.5100 to -97.8500, 30.5100 to -97.8450)
            ),
            TrafficAndRoutingService.RoadWaySegment(
                wayId = 3L, name = "Ronald Reagan Blvd", highwayClass = "secondary", maxSpeedMph = null,
                forwardSpeedMph = null, backwardSpeedMph = null,
                points = listOf(30.5100 to -97.8450, 30.5100 to -97.8400)
            )
        )
        val onBridge = TrafficAndRoutingService.matchBestRoadSegment(30.5100, -97.8470, 90f, ways, 45)
        val pastBridge = TrafficAndRoutingService.matchBestRoadSegment(30.5100, -97.8420, 90f, ways, 30)
        assertEquals(45, onBridge?.speedLimitMph)
        assertTrue(onBridge?.fromRoadTag == true)
        assertEquals(45, pastBridge?.speedLimitMph)
    }

    @Test
    fun `tagged side street next to an untagged main road does not steal its limit`() {
        val ways = listOf(
            TrafficAndRoutingService.RoadWaySegment(
                wayId = 1L, name = "FM 620", highwayClass = "tertiary", maxSpeedMph = null,
                forwardSpeedMph = null, backwardSpeedMph = null,
                points = listOf(30.5100 to -97.8600, 30.5100 to -97.8400)
            ),
            // Parallel residential street about 11 m north, tagged 30 mph.
            TrafficAndRoutingService.RoadWaySegment(
                wayId = 2L, name = "Elm St", highwayClass = "residential", maxSpeedMph = 30,
                forwardSpeedMph = null, backwardSpeedMph = null,
                points = listOf(30.51010 to -97.8600, 30.51010 to -97.8400)
            )
        )
        val res = TrafficAndRoutingService.matchBestRoadSegment(30.51002, -97.8500, 90f, ways, 45)
        assertEquals(1L, res?.wayId)
    }

    @Test
    fun `untagged unclassified road uses the default limit instead of 30`() {
        val ways = listOf(
            TrafficAndRoutingService.RoadWaySegment(
                wayId = 1L, name = "County Road 12", highwayClass = "unclassified", maxSpeedMph = null,
                forwardSpeedMph = null, backwardSpeedMph = null,
                points = listOf(30.5100 to -97.8600, 30.5100 to -97.8400)
            )
        )
        val res = TrafficAndRoutingService.matchBestRoadSegment(30.5100, -97.8500, 90f, ways, 45)
        assertEquals(45, res?.speedLimitMph)
    }

    @Test
    fun `a nearby highway does not take over the road being driven`() {
        val ways = listOf(
            // Hero Way, no limit tagged, running east.
            TrafficAndRoutingService.RoadWaySegment(
                wayId = 1L, name = "Hero Way", highwayClass = "tertiary", maxSpeedMph = null,
                forwardSpeedMph = null, backwardSpeedMph = null,
                points = listOf(30.5800 to -97.8600, 30.5800 to -97.8400)
            ),
            // Tollway crossing north-south, tagged 65.
            TrafficAndRoutingService.RoadWaySegment(
                wayId = 2L, name = "183A Toll", highwayClass = "motorway", maxSpeedMph = 65,
                forwardSpeedMph = null, backwardSpeedMph = null,
                points = listOf(30.5700 to -97.85008, 30.5900 to -97.85008)
            )
        )
        // Stopped near the crossing (no heading), coming from Hero Way.
        val stopped = TrafficAndRoutingService.matchBestRoadSegment(
            30.58002, -97.85000, null, ways, 45, previousWayId = 1L, previousRoadName = "Hero Way"
        )
        assertEquals(1L, stopped?.wayId)
        // Driving east under the tollway.
        val crossing = TrafficAndRoutingService.matchBestRoadSegment(30.58000, -97.85004, 90f, ways, 45)
        assertEquals(1L, crossing?.wayId)
    }

    @Test
    fun `tomtom speed limits parse and round to posted values`() {
        assertEquals(45, TrafficAndRoutingService.parseTomTomSpeedLimit("45.00MPH"))
        assertEquals(30, TrafficAndRoutingService.parseTomTomSpeedLimit("30.00MPH"))
        assertEquals(45, TrafficAndRoutingService.parseTomTomSpeedLimit("70.00KPH"))
        assertEquals(null, TrafficAndRoutingService.parseTomTomSpeedLimit(""))
        assertEquals(null, TrafficAndRoutingService.parseTomTomSpeedLimit("fast"))
    }

    @Test
    fun `tomtom street must match the matched road`() {
        assertTrue(TrafficAndRoutingService.sameStreet("W Hero Way", "Hero Way"))
        assertTrue(TrafficAndRoutingService.sameStreet("Hero Way", null))
        assertTrue(!TrafficAndRoutingService.sameStreet("183A Toll", "Hero Way"))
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

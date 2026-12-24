package com.kudari.app.ui.tutorial

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AddAlert
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Warehouse
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kudari.app.data.garage.CardStat
import com.kudari.app.data.garage.CardStatValue
import com.kudari.app.data.garage.DriveXp
import com.kudari.app.data.garage.FriendCard
import com.kudari.app.data.garage.GarageBackground
import com.kudari.app.data.garage.GaragePreset
import com.kudari.app.data.garage.GarageRank
import com.kudari.app.data.garage.GarageXp
import com.kudari.app.data.roads.RoadCorner
import com.kudari.app.data.roads.RoadEntry
import com.kudari.app.data.roads.RoadLine
import com.kudari.app.data.roads.RoadTier
import com.kudari.app.model.CongestionLevel
import com.kudari.app.model.DestinationSuggestion
import com.kudari.app.model.GeoPointData
import com.kudari.app.model.RecordingState
import com.kudari.app.model.RoadReportType
import com.kudari.app.model.RouteOption
import com.kudari.app.navigation.PaceDirection
import com.kudari.app.navigation.PaceNote
import com.kudari.app.navigation.PaceNoteGrade
import com.kudari.app.navigation.PaceNoteGuidance
import com.kudari.app.navigation.VoiceMode
import com.kudari.app.ui.components.PaceNoteBanner
import com.kudari.app.ui.components.PaceNoteSign
import com.kudari.app.ui.components.RankIcon
import com.kudari.app.ui.components.RouteChoicesSection
import com.kudari.app.ui.components.StageMap
import com.kudari.app.ui.components.TierTag
import com.kudari.app.ui.components.TripBoxVoice
import com.kudari.app.ui.components.TripInfoBox
import com.kudari.app.ui.components.TwistinessMeter
import com.kudari.app.ui.components.icon
import com.kudari.app.ui.components.rememberReduceMotion
import com.kudari.app.ui.screens.ActiveDriveControlCapsule
import com.kudari.app.ui.screens.CardBack
import com.kudari.app.ui.screens.FriendCardView
import com.kudari.app.ui.screens.GarageAccent
import com.kudari.app.ui.screens.GarageInk
import com.kudari.app.ui.screens.GarageLine
import com.kudari.app.ui.screens.GarageMuted
import com.kudari.app.ui.screens.GarageScene
import com.kudari.app.ui.screens.GarageStat
import com.kudari.app.ui.screens.GarageText
import com.kudari.app.ui.screens.LevelBlock
import com.kudari.app.ui.screens.MapViewModeButton
import com.kudari.app.ui.screens.SettingsPage
import com.kudari.app.ui.screens.ShadcnMapIconButton
import com.kudari.app.ui.screens.SpeedLimitRoadSign
import com.kudari.app.ui.screens.StageTimerPill
import com.kudari.app.ui.screens.StartDrivePrimaryButton
import com.kudari.app.ui.screens.cardBackLines
import com.kudari.app.ui.screens.rememberPresetArt
import com.kudari.app.ui.theme.kudariShape
import kotlin.math.roundToInt

/**
 * The pictures in the tutorial. They are the app's own buttons, signs and cards filled with made-up
 * drives, so they follow the driver's style and colors and can't fall behind the real screens.
 * [spoken] is what TalkBack reads, or null for one the driver can play with.
 */
enum class TutorialPicture(val spoken: String?) {
    TABS("The Live Drive, Trip Stats, Garage and Settings tabs"),
    MAP_BUTTONS("The map's buttons: layers, 3D view, locate, alerts and rally stages"),
    START_STOP("The Start Drive button, and the Pause and Stop buttons"),
    AUTO_START("Auto start is on. Car Bluetooth and sensed driving are off."),
    SEARCH("A search for gas station, with the closest ones first"),
    ROUTES("A route card for each way to get there"),
    TURN("Turn left in 0.2 miles onto Mill Creek Road"),
    VOICE(null),
    MID_DRIVE("Say a place, pick a saved one, or let a passenger type"),
    SPEED_SIGN(null),
    ALERTS("Icons for police, accidents, hazards, jams and speed cameras"),
    PACE_NOTES("Corner signs from 6, the gentlest, to 1, then square and hairpin"),
    STAGE_TIMER("A route from start to finish with its last and best time"),
    DRIVE_COMPLETE("A finished drive with its route and stats"),
    REPLAY("A replay on the map with its slider and speed graph"),
    CARS("Three of the ready-made cars"),
    LEVEL(null),
    RANKS("The icons of all eleven ranks"),
    FLIP(null),
    ROAD("A road's page, with part of it still to drive"),
    ROAD_TIERS("The four kinds of road: Straight, Sweeper, Twisty and Touge"),
    SWAP("Two car cards being swapped"),
    CARD_FINISHES("A plain, a foil and a holofoil card"),
    SETTINGS("The five Settings menus"),
    BACKUP("From your phone to your own Google Drive"),
    FINISH("A finish sign")
}

@Composable
internal fun TutorialPictureView(picture: TutorialPicture) {
    val spoken = picture.spoken
    if (spoken == null) {
        Drawing(picture)
        return
    }
    // The buttons are only a picture here, so taps don't reach them and TalkBack reads one line.
    Box(Modifier.clearAndSetSemantics { contentDescription = spoken }, contentAlignment = Alignment.Center) {
        Drawing(picture)
        Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures {} })
    }
}

@Composable
private fun Drawing(picture: TutorialPicture) = when (picture) {
    TutorialPicture.TABS -> Tabs()
    TutorialPicture.MAP_BUTTONS -> MapButtons()
    TutorialPicture.START_STOP -> StartStop()
    TutorialPicture.AUTO_START -> AutoStart()
    TutorialPicture.SEARCH -> SearchResults()
    TutorialPicture.ROUTES -> Routes()
    TutorialPicture.TURN -> PaceNoteBanner(TURN, useMetric = false, rerouting = false)
    TutorialPicture.VOICE -> Voice()
    TutorialPicture.MID_DRIVE -> MidDrive()
    TutorialPicture.SPEED_SIGN -> SpeedSign()
    TutorialPicture.ALERTS -> Alerts()
    TutorialPicture.PACE_NOTES -> PaceNotes()
    TutorialPicture.STAGE_TIMER -> StageTimer()
    TutorialPicture.DRIVE_COMPLETE -> DriveComplete()
    TutorialPicture.REPLAY -> Replay()
    TutorialPicture.CARS -> Cars()
    TutorialPicture.LEVEL -> Level()
    TutorialPicture.RANKS -> Ranks()
    TutorialPicture.FLIP -> Flip()
    TutorialPicture.ROAD -> StageMap(ROAD, Modifier.fillMaxWidth().height(210.dp).clip(kudariShape(10.dp)))
    TutorialPicture.ROAD_TIERS -> RoadTiers()
    TutorialPicture.SWAP -> Swap()
    TutorialPicture.CARD_FINISHES -> CardFinishes()
    TutorialPicture.SETTINGS -> SettingsMenus()
    TutorialPicture.BACKUP -> Backup()
    TutorialPicture.FINISH -> PaceNoteSign(PaceNote(PaceNoteGrade.FINISH, PaceDirection.STRAIGHT, 0), 150.dp)
}

@Composable
private fun Caption(text: String, modifier: Modifier = Modifier, color: Color = GarageMuted) {
    Text(text, color = color, fontSize = 13.sp, lineHeight = 17.sp, textAlign = TextAlign.Center, modifier = modifier)
}

/** An icon and a line of text, as in a list. [end] goes at the far side. */
@Composable
private fun IconLine(icon: ImageVector, text: String, note: String? = null, end: @Composable () -> Unit = {}) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(icon, contentDescription = null, tint = GarageAccent, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f)) {
            Text(text, color = GarageText, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            note?.let { Text(it, color = GarageMuted, fontSize = 13.sp) }
        }
        end()
    }
}

@Composable
private fun IconList(content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.widthIn(max = 360.dp)) { content() }
}

// ---- Around the app ----

@Composable
private fun Tabs() {
    val tabs = listOf(
        Icons.Rounded.Navigation to "Live Drive",
        Icons.Rounded.AutoGraph to "Trip Stats",
        Icons.Rounded.Warehouse to "Garage",
        Icons.Rounded.Settings to "Settings"
    )
    Row(Modifier.fillMaxWidth()) {
        tabs.forEachIndexed { i, (icon, label) ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(52.dp)
                        .background(if (i == 0) GarageAccent.copy(alpha = 0.16f) else GarageInk, kudariShape(12.dp))
                ) { Icon(icon, contentDescription = null, tint = if (i == 0) GarageAccent else GarageText, modifier = Modifier.size(26.dp)) }
                Caption(label, color = GarageText)
            }
        }
    }
}

@Composable
private fun MapButtons() {
    @Composable
    fun Line(label: String, button: @Composable () -> Unit) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            button()
            Text(label, color = GarageText, fontSize = 15.sp)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Line("Layers: map style and places") { MapButton(Icons.Rounded.Layers, on = true) }
        Line("Flat or 3D view") { MapViewModeButton(is3d = false, size = 40.dp, onClick = {}) }
        Line("Locate: back to your car") { MapButton(Icons.Rounded.MyLocation) }
        Line("Alerts: report something") { MapButton(Icons.Rounded.AddAlert) }
        Line("Rally stages") { MapButton(Icons.Rounded.Flag) }
    }
}

@Composable
private fun MapButton(icon: ImageVector, on: Boolean = false) =
    ShadcnMapIconButton(icon, contentDescription = "", highlighted = on, size = 40.dp, testTag = "tutorial_map_button", onClick = {})

// ---- Recording a drive ----

@Composable
private fun StartStop() {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        StartDrivePrimaryButton(savingTrip = false, onClick = {}, modifier = Modifier.width(260.dp).height(48.dp))
        Caption("then, while you drive")
        ActiveDriveControlCapsule(RecordingState.RECORDING, onPauseResume = {}, onStopAndSave = {})
    }
}

@Composable
private fun AutoStart() = IconList {
    IconLine(Icons.Rounded.AutoMode, "Auto start and stop") { Switch(checked = true, onCheckedChange = null) }
    IconLine(Icons.Rounded.Bluetooth, "Car Bluetooth", "Works with Kudari closed") { Switch(checked = false, onCheckedChange = null) }
    IconLine(Icons.Rounded.DirectionsCar, "Sensed driving", "Works with Kudari closed") { Switch(checked = false, onCheckedChange = null) }
}

// ---- Directions ----

@Composable
private fun SearchResults() = IconList {
    Surface(shape = kudariShape(10.dp), color = GarageInk, border = BorderStroke(1.dp, GarageLine)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(12.dp)
        ) {
            Icon(Icons.Rounded.Search, contentDescription = null, tint = GarageMuted, modifier = Modifier.size(20.dp))
            Text("gas station", color = GarageText, fontSize = 16.sp, modifier = Modifier.weight(1f))
            Icon(Icons.Rounded.Mic, contentDescription = null, tint = GarageAccent, modifier = Modifier.size(20.dp))
        }
    }
    IconLine(Icons.Rounded.LocalGasStation, "Hilltop Fuel", "0.8 mi") {
        Icon(Icons.Rounded.Star, contentDescription = null, tint = Color(0xFFFFC21A))
    }
    IconLine(Icons.Rounded.LocalGasStation, "Cedar Stop", "2.1 mi") {
        Icon(Icons.Rounded.StarBorder, contentDescription = null, tint = GarageMuted)
    }
}

@Composable
private fun Routes() {
    fun route(id: String, minutes: Long, miles: Double, traffic: CongestionLevel, delayMinutes: Long) = RouteOption(
        id = id, name = id, distanceMeters = miles * 1609.344, durationSeconds = minutes * 60, trafficDelaySeconds = delayMinutes * 60,
        congestionLevel = traffic, points = emptyList(), recommended = id == "a", sourceLabel = ""
    )
    RouteChoicesSection(
        destination = DestinationSuggestion("Lakeview Park", "Lakeview Park", 0.0, 0.0),
        alertCount = 2,
        isFavorite = true,
        isHome = false,
        routes = listOf(route("a", 24, 16.2, CongestionLevel.CLEAR, 0), route("b", 31, 14.9, CongestionLevel.MODERATE, 6)),
        selectedIndex = 0,
        loading = false,
        error = null,
        useMetric = false,
        onSelectRoute = {},
        onToggleFavorite = {},
        onSetLabel = {},
        onToggleHome = {},
        onClear = {}
    )
}

private val TURN = PaceNoteGuidance(
    note = PaceNote(PaceNoteGrade.THREE, PaceDirection.LEFT, -70),
    distanceToTurnMeters = 402.0,
    roadName = "Mill Creek Road"
)

@Composable
private fun Voice() {
    var mode by rememberSaveable { mutableStateOf(VoiceMode.DIRECTIONS) }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TripInfoBox(
            timeLeft = "24 min",
            distanceLeft = "16 mi",
            arrival = "5:42 PM",
            onEndNavigation = {},
            voice = TripBoxVoice(
                icon = when (mode) {
                    VoiceMode.DIRECTIONS -> Icons.AutoMirrored.Rounded.VolumeUp
                    VoiceMode.ALERTS_ONLY -> Icons.Rounded.NotificationsActive
                    VoiceMode.OFF -> Icons.AutoMirrored.Rounded.VolumeOff
                },
                label = "Voice: ${mode.label}. Tap for ${mode.next().label}",
                onClick = { mode = mode.next() }
            )
        )
        Text(mode.label, color = GarageText, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.testTag("tutorial_voice_mode"))
        Caption(mode.description)
    }
}

@Composable
private fun MidDrive() = IconList {
    IconLine(Icons.Rounded.Mic, "Say a place")
    IconLine(Icons.Rounded.Star, "Tap a saved or recent one")
    IconLine(Icons.Rounded.Keyboard, "Let your passenger type")
}

// ---- Speed limits and alerts ----

private enum class SignDemo(val speed: Int, val label: String) {
    POSTED(43, "The posted limit"),
    OVER(52, "You're over it"),
    ESTIMATED(43, "A guess, not a posted limit"),
    NONE(8, "No limit here")
}

@Composable
private fun SpeedSign() {
    var at by rememberSaveable { mutableIntStateOf(0) }
    val demo = SignDemo.entries[at]
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.graphicsLayer { scaleX = 1.5f; scaleY = 1.5f }.padding(vertical = 18.dp)) {
            SpeedLimitRoadSign(
                speedLimitMph = 45,
                estimatedLimit = demo == SignDemo.ESTIMATED,
                noLimit = demo == SignDemo.NONE,
                isViolating = demo == SignDemo.OVER,
                useMetric = false,
                onClick = { at = (at + 1) % SignDemo.entries.size },
                onHold = {}
            )
        }
        Text(demo.label, color = GarageText, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.testTag("tutorial_sign_label"))
        Caption("At ${demo.speed} mph")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Alerts() {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        RoadReportType.entries.forEach { type ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.width(84.dp)
            ) {
                Box(Modifier.size(46.dp).background(type.color, kudariShape(11.dp)), contentAlignment = Alignment.Center) {
                    Icon(type.icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(26.dp))
                }
                Caption(type.displayName, color = GarageText)
            }
        }
    }
}

// ---- Rally stages ----

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PaceNotes() {
    val signs = listOf(
        PaceNoteGrade.SIX to 15, PaceNoteGrade.FIVE to 30, PaceNoteGrade.FOUR to 45, PaceNoteGrade.THREE to 65,
        PaceNoteGrade.TWO to 100, PaceNoteGrade.ONE to 125, PaceNoteGrade.SQUARE to 90, PaceNoteGrade.HAIRPIN to 165
    )
    FlowRow(
        maxItemsInEachRow = 4,
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        signs.forEach { (grade, angle) -> PaceNoteSign(PaceNote(grade, PaceDirection.RIGHT, angle), 66.dp) }
    }
}

@Composable
private fun StageTimer() {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        RoutePicture(Modifier.fillMaxWidth().height(130.dp))
        StageTimerPill(startedAtMs = null, lastStageTimeMs = 161_400L, bestMs = 158_900L)
    }
}

// ---- After the drive ----

/** A made-up winding route across the picture, from left to right, as shares of its size. */
private val ROUTE = listOf(
    0.05f to 0.80f, 0.14f to 0.62f, 0.24f to 0.66f, 0.32f to 0.84f, 0.42f to 0.74f, 0.44f to 0.48f, 0.36f to 0.30f,
    0.46f to 0.14f, 0.58f to 0.24f, 0.62f to 0.48f, 0.72f to 0.60f, 0.84f to 0.50f, 0.84f to 0.28f, 0.95f to 0.16f
)

/** A smooth line through the points of [ROUTE] up to [until], and where it ends. */
private fun DrawScope.routePath(until: Int): Pair<Path, Offset> {
    val points = ROUTE.take(until + 1).map { (x, y) -> Offset(x * size.width, y * size.height) }
    val path = Path().apply {
        moveTo(points[0].x, points[0].y)
        for (i in 1 until points.size) {
            // Each curve leaves a point in the direction of its two neighbors, so there are no kinks.
            val a = points[i - 1]
            val b = points[i]
            val from = a + (b - points.getOrElse(i - 2) { a }) / 6f
            val to = b - (points.getOrElse(i + 1) { b } - a) / 6f
            cubicTo(from.x, from.y, to.x, to.y, b.x, b.y)
        }
    }
    return path to points.last()
}

@Composable
private fun RoutePicture(modifier: Modifier, until: Int = ROUTE.lastIndex) {
    val line = GarageAccent
    val rest = GarageLine
    Canvas(modifier.background(GarageInk, kudariShape(10.dp))) {
        val round = Stroke(5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val (whole, end) = routePath(ROUTE.lastIndex)
        drawPath(whole, rest, style = round)
        val (driven, car) = routePath(until)
        drawPath(driven, line, style = round)
        fun dot(at: Offset, color: Color) {
            drawCircle(Color.White, 8.dp.toPx(), at)
            drawCircle(color, 5.5.dp.toPx(), at)
        }
        dot(Offset(ROUTE[0].first * size.width, ROUTE[0].second * size.height), Color(0xFF22C55E))
        dot(end, Color(0xFFEF4444))
        if (until < ROUTE.lastIndex) dot(car, line)
    }
}

@Composable
private fun DriveComplete() {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        RoutePicture(Modifier.fillMaxWidth().height(110.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GarageStat("16.2", "Miles", Modifier.weight(1f))
            GarageStat("27 min", "Time", Modifier.weight(1f))
            GarageStat("+365", "XP", Modifier.weight(1f))
        }
    }
}

@Composable
private fun Replay() {
    val accent = GarageAccent
    val rest = GarageLine
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        RoutePicture(Modifier.fillMaxWidth().height(110.dp), until = 8)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = accent)
            Canvas(Modifier.weight(1f).height(16.dp)) {
                val middle = size.height / 2
                val at = size.width * 0.6f
                drawLine(rest, Offset(0f, middle), Offset(size.width, middle), 4.dp.toPx(), StrokeCap.Round)
                drawLine(accent, Offset(0f, middle), Offset(at, middle), 4.dp.toPx(), StrokeCap.Round)
                drawCircle(accent, 7.dp.toPx(), Offset(at, middle))
            }
        }
        Canvas(Modifier.fillMaxWidth().height(44.dp)) {
            val speeds = listOf(0f, 0.4f, 0.55f, 0.5f, 0.3f, 0.62f, 0.7f, 0.66f, 0.72f, 0.35f, 0.5f, 0.6f, 0.45f, 0f)
            val path = Path()
            speeds.forEachIndexed { i, v ->
                val x = size.width * i / speeds.lastIndex
                val y = size.height * (1 - v)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawLine(Color(0xFFEF4444).copy(alpha = 0.8f), Offset(0f, size.height * 0.2f), Offset(size.width, size.height * 0.2f), 1.5.dp.toPx())
            drawPath(path, accent, style = Stroke(2.5.dp.toPx(), join = StrokeJoin.Round))
        }
    }
}

// ---- The Garage ----

private fun preset(body: GaragePreset.Body, paint: GaragePreset.Paint) = GaragePreset(body, paint)

private val HATCH = preset(GaragePreset.Body.HATCH, GaragePreset.Paint.BLUE)
private val COUPE = preset(GaragePreset.Body.COUPE, GaragePreset.Paint.RED)
private val SEDAN = preset(GaragePreset.Body.SEDAN, GaragePreset.Paint.YELLOW)

@Composable
private fun CarPicture(car: GaragePreset, background: GarageBackground, modifier: Modifier = Modifier) =
    GarageScene(background, rememberPresetArt(car), modifier.clip(kudariShape(10.dp)))

@Composable
private fun Cars() {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.widthIn(max = 320.dp)) {
        CarPicture(HATCH, GarageBackground.RALLY)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CarPicture(COUPE, GarageBackground.GARAGE, Modifier.weight(1f))
            CarPicture(SEDAN, GarageBackground.MINIMAL, Modifier.weight(1f))
        }
    }
}

/** What the made-up drive on the XP page earns: 20 miles, half of them on new roads. */
private val DEMO_DRIVE_XP = DriveXp(miles = 20.0, newRoadMiles = 10.0).total

@Composable
private fun Level() {
    var drives by rememberSaveable { mutableIntStateOf(0) }
    val still = rememberReduceMotion()
    // Counted up, so the marker travels around the track and past each new level.
    val xp by animateFloatAsState(
        drives * DEMO_DRIVE_XP.toFloat(),
        if (still) snap() else tween(1_400, easing = FastOutSlowInEasing),
        label = "tutorialXp"
    )
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LevelBlock(GarageXp.atXp(GarageXp.EMPTY, xp.roundToInt()), showRank = false)
        OutlinedButton(
            onClick = { drives++ },
            shape = kudariShape(12.dp),
            modifier = Modifier.testTag("tutorial_add_drive")
        ) { Text("20 miles, 10 on new roads: +$DEMO_DRIVE_XP XP", color = GarageText, textAlign = TextAlign.Center) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Ranks() {
    FlowRow(
        maxItemsInEachRow = 4,
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        GarageRank.entries.forEach { rank ->
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(70.dp)) {
                RankIcon(rank, Modifier.size(46.dp))
                Caption(rank.label, color = GarageText)
                Caption("Lvl ${rank.fromLevel}")
            }
        }
    }
}

@Composable
private fun Flip() {
    var flipped by rememberSaveable { mutableStateOf(false) }
    val still = rememberReduceMotion()
    val turn by animateFloatAsState(if (flipped) 180f else 0f, if (still) snap() else tween(450), label = "tutorialFlip")
    val back = remember { cardBackLines("", null, miles = 512.0, sinceMs = 1_796_000_000_000L, useMetric = false) }
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .graphicsLayer {
                rotationY = turn
                cameraDistance = 14f * density
            }
            .clip(kudariShape(10.dp))
            .clickable(onClickLabel = if (flipped) "Show the front of the card" else "Show the back of the card") { flipped = !flipped }
            .testTag("tutorial_flip")
    ) {
        if (turn > 90f) CardBack(back, Modifier.graphicsLayer { rotationY = 180f }) else CarPicture(HATCH, GarageBackground.GARAGE)
    }
}

// ---- The Road Book ----

/** A made-up mountain road, most of it driven, near nowhere in particular. */
private val ROAD: RoadEntry = run {
    val meter = 1 / 111_320.0
    val points = ROUTE.zipWithNext().flatMap { (a, b) -> List(8) { i -> a.first + (b.first - a.first) * i / 8 to a.second + (b.second - a.second) * i / 8 } } + ROUTE.last()
    // Rounded off by averaging each point with its neighbors, or the corners would be sharp.
    val smooth = points.indices.map { i ->
        val near = points.subList((i - 4).coerceAtLeast(0), (i + 5).coerceAtMost(points.size))
        near.map { it.first }.average() to near.map { it.second }.average()
    }
    val lats = DoubleArray(smooth.size) { (1 - smooth[it].second) * 1_600 * meter }
    val lngs = DoubleArray(smooth.size) { smooth[it].first * 3_400 * meter }
    val split = smooth.size * 7 / 10
    fun line(from: Int, to: Int) = RoadLine(lats.copyOfRange(from, to), lngs.copyOfRange(from, to))
    fun corner(at: Int, grade: PaceNoteGrade) = RoadCorner(lats[at * 8], lngs[at * 8], grade)
    RoadEntry(
        id = 1L,
        title = "Foxglove Pass",
        tier = RoadTier.TOUGE,
        twistiness = 0.9f,
        corners = listOf(corner(3, PaceNoteGrade.TWO), corner(6, PaceNoteGrade.HAIRPIN), corner(8, PaceNoteGrade.THREE), corner(11, PaceNoteGrade.ONE)),
        drivenMeters = 3_900.0,
        totalMeters = 5_600.0,
        canLookUpWhole = false,
        firstDrivenMs = 0L,
        firstVehicleId = "",
        lastDrivenMs = 0L,
        drives = 1,
        driven = listOf(line(0, split + 1)),
        notDriven = listOf(line(split, smooth.size)),
        ends = GeoPointData(lats.first(), lngs.first()) to GeoPointData(lats.last(), lngs.last()),
        wayIds = setOf(1L)
    )
}

@Composable
private fun RoadTiers() {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.widthIn(max = 360.dp)) {
        RoadTier.entries.forEach { tier ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.width(96.dp)) { TierTag(tier) }
                TwistinessMeter((tier.ordinal + 0.9f) / RoadTier.entries.size, Modifier.weight(1f).height(14.dp))
            }
        }
    }
}

// ---- Swapping cards ----

private fun card(id: String, driver: String, car: GaragePreset, background: GarageBackground, level: Int): FriendCard {
    var xp = 0
    for (l in 1 until level) xp += GarageXp.xpToNextLevel(l)
    return FriendCard(
        id = "tutorial-$id",
        driver = driver,
        carName = car.defaultName,
        presetKey = car.key,
        backgroundKey = background.key,
        xp = xp,
        stats = listOf(CardStatValue(CardStat.DRIVES, level * 7L), CardStatValue(CardStat.DISTANCE, level * 180_000L))
    )
}

private val MY_CARD = card("mine", "You", HATCH, GarageBackground.RALLY, 12)
private val FRIEND_CARD = card("friend", "Your friend", COUPE, GarageBackground.GARAGE, 27)
private val FINISH_CARDS = listOf(
    card("plain", "", SEDAN, GarageBackground.MINIMAL, 8),
    card("foil", "", COUPE, GarageBackground.GARAGE, 30),
    card("holo", "", HATCH, GarageBackground.RALLY, 78)
)

@Composable
private fun Card(card: FriendCard, modifier: Modifier) =
    FriendCardView(card, GaragePreset.fromKey(card.presetKey)?.let { rememberPresetArt(it) }, useMetric = false, modifier = modifier)

@Composable
private fun Swap() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.widthIn(max = 380.dp)
    ) {
        Card(MY_CARD, Modifier.weight(1f))
        Icon(Icons.Rounded.SwapHoriz, contentDescription = null, tint = GarageAccent, modifier = Modifier.size(36.dp))
        Card(FRIEND_CARD, Modifier.weight(1f))
    }
}

@Composable
private fun CardFinishes() {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.widthIn(max = 420.dp)) {
        FINISH_CARDS.forEach { card ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Card(card, Modifier)
                Caption(card.finish.label, color = GarageText)
            }
        }
    }
}

// ---- Settings and backup ----

@Composable
private fun SettingsMenus() = IconList {
    SettingsPage.entries.forEach { IconLine(it.icon, it.title) }
}

@Composable
private fun Backup() {
    @Composable
    fun Place(icon: ImageVector, label: String) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.width(130.dp)) {
            Box(Modifier.size(72.dp).background(GarageAccent.copy(alpha = 0.14f), CircleShape), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = GarageAccent, modifier = Modifier.size(36.dp))
            }
            Caption(label, color = GarageText)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Place(Icons.Rounded.PhoneAndroid, "This phone")
        Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, tint = GarageMuted, modifier = Modifier.size(28.dp))
        Place(Icons.Rounded.CloudDone, "Your Google Drive")
    }
}

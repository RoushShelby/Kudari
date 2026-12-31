package com.kudari.app.ui.screens

import android.util.Log
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kudari.app.AppContainer
import com.kudari.app.data.MapTileCache
import com.kudari.app.data.garage.DriveReward
import com.kudari.app.data.garage.DriveXp
import com.kudari.app.data.garage.GarageAchievement
import com.kudari.app.data.garage.GarageCarEntity
import com.kudari.app.data.garage.GarageRank
import com.kudari.app.data.garage.GarageRepository
import com.kudari.app.data.garage.GarageXp
import com.kudari.app.data.roads.DriveFinds
import com.kudari.app.data.roads.RoadLine
import com.kudari.app.model.DriveTrip
import com.kudari.app.model.MapStyle
import com.kudari.app.model.RouteLineColor
import com.kudari.app.model.RouteLineStyle
import com.kudari.app.model.UnitFormatter
import com.kudari.app.ui.components.DriveFindsPicture
import com.kudari.app.ui.components.RankIcon
import com.kudari.app.ui.components.RecordedTripMapCanvas
import com.kudari.app.ui.components.rememberReduceMotion
import com.kudari.app.ui.theme.kudariShape
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** The screens after a drive, in order. Only the first is there for every drive. */
internal enum class DrivePage(val title: String) {
    SUMMARY("Drive complete"),
    XP("XP earned"),
    RANK("New rank"),
    ACHIEVEMENTS("New achievement"),
    ROADS("New roads");

    companion object {
        /** [loading] is while [reward] is still being worked out. */
        fun of(loading: Boolean, reward: DriveReward?, finds: DriveFinds?, achievements: Int = 0): List<DrivePage> = buildList {
            add(SUMMARY)
            if (loading || reward != null) add(XP)
            if (reward?.newRank != null) add(RANK)
            if (achievements > 0) add(ACHIEVEMENTS)
            if ((reward?.xp?.newRoadMiles ?: 0.0) >= MIN_NEW_ROAD_MILES || finds?.roads?.isNotEmpty() == true) add(ROADS)
        }

        private const val MIN_NEW_ROAD_MILES = 0.1
    }
}

/**
 * What the driver sees after Stop: the drive, the XP it earned going into the car's level, and the
 * new roads it found, one screen at a time. With more than one car in the Garage, it also asks which
 * one was driven. [justDriven] is for right after a drive: the car picked then is also the one new
 * drives go to. [onStats] and [onShare] are left out where the driver already has them.
 */
@Composable
fun DriveCompleteDialog(
    trip: DriveTrip,
    useMetric: Boolean,
    isDark: Boolean,
    justDriven: Boolean = false,
    onStats: (() -> Unit)? = null,
    onShare: ((DriveTrip) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val app = AppContainer.get(context)
    val roads = app.roadBook
    val garage = remember { GarageRepository(context) }
    val book by roads.book.collectAsStateWithLifecycle()
    val cars by remember(garage) { garage.observeCars() }.collectAsStateWithLifecycle(initialValue = emptyList())
    // Read from the saved drive, so it is right however often the car is changed.
    val carId by remember(garage, trip.id) {
        garage.observeDrives()
            .map { drives -> drives.firstOrNull { it.id == trip.id }?.vehicleId ?: trip.vehicleId }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = trip.vehicleId)
    var loading by remember(trip.id) { mutableStateOf(true) }
    val reward by produceState<DriveReward?>(null, trip.id, carId) {
        // Another car has another level, so what the one before earned must not show.
        loading = true
        value = null
        // The drive is saved either way: without its XP, the other screens still show.
        value = try {
            garage.rewardOf(trip.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("DriveComplete", "Couldn't work out the XP", e)
            null
        }
        loading = false
    }
    val finds = book?.finds?.get(trip.id)
    val route = remember(trip.id) {
        val points = trip.parsedRoutePoints()
        RoadLine(DoubleArray(points.size) { points[it].lat }, DoubleArray(points.size) { points[it].lng })
    }
    val earned by remember(garage) { garage.store.observeAchievements() }.collectAsStateWithLifecycle(initialValue = emptyMap())
    // An achievement is saved with the time of the drive that earned it.
    val savedAtMs = trip.createdAt?.toDate()?.time
    val won = earned.filterValues { it == savedAtMs }.keys.sorted()
    var showBook by rememberSaveable { mutableStateOf(false) }

    DriveCompletePages(
        pages = DrivePage.of(loading, reward, finds, won.size),
        onDismiss = onDismiss,
        window = { onBack, content -> FullScreenDialog(onBack, content) }
    ) { page, settled ->
        when (page) {
            DrivePage.SUMMARY -> SummaryPage(
                trip = trip,
                useMetric = useMetric,
                onStats = onStats,
                onShare = onShare?.let { share -> { share(trip.copy(vehicleId = carId)) } },
                cars = cars,
                carId = carId,
                onCar = { picked ->
                    // Kept going when the screens are closed right after the tap.
                    app.appScope.launch {
                        garage.setDriveCar(trip.id, picked)
                        if (justDriven) garage.setActiveCar(picked)
                        app.tripRepository.onGarageChanged()
                    }
                }
            ) { DriveMap(trip, isDark, it) }
            // The counting starts over for another car.
            DrivePage.XP -> key(carId) {
                val clock = rememberXpClock(playing = reward != null && settled)
                XpPage(reward, cars.firstOrNull { it.id == reward?.vehicleId }?.name, useMetric, clock.at, clock.finish)
            }
            DrivePage.RANK -> reward?.let { RankPage(it.after.rank, it.after.level) }
            DrivePage.ACHIEVEMENTS -> {
                val tracker = AppContainer.get(context).achievements
                LaunchedEffect(settled, won) { if (settled) tracker.markSeen(won) }
                AchievementPage(won, earned.size, GarageAchievement.shownTo(earned).size, useMetric)
            }
            DrivePage.ROADS -> RoadsPage(finds, reward?.xp, route, useMetric, onRoadBook = { showBook = true })
        }
    }
    if (showBook) RoadBookDialog(roads, cars, useMetric) { showBook = false }
}

/**
 * [pages] to go through by swiping or with Next, in a [window]. They can change while they are on
 * screen: the XP, a new rank and the new roads are only known a moment after the drive is saved.
 * [page] is told whether the driver has arrived at it.
 */
@Composable
internal fun DriveCompletePages(
    pages: List<DrivePage>,
    onDismiss: () -> Unit,
    window: @Composable (onBack: () -> Unit, content: @Composable () -> Unit) -> Unit,
    page: @Composable (DrivePage, settled: Boolean) -> Unit
) {
    // The pager asks for the number of pages and for each page's key at different moments. Both have
    // to read this one state, or it looks for a page that was just added in the list from before.
    val shown by rememberUpdatedState(pages)
    val pager = rememberPagerState { shown.size }
    val scope = rememberCoroutineScope()
    fun go(to: Int) {
        scope.launch { pager.animateScrollToPage(to) }
    }

    window({ if (pager.currentPage > 0) go(pager.currentPage - 1) else onDismiss() }) {
        DriveCompleteFrame(
            pages = pages,
            at = pager.currentPage.coerceAtMost(pages.lastIndex),
            onNext = { if (pager.currentPage < shown.lastIndex) go(pager.currentPage + 1) else onDismiss() },
            onClose = onDismiss
        ) {
            HorizontalPager(pager, Modifier.fillMaxSize(), key = { shown.getOrNull(it) ?: it }) { i ->
                shown.getOrNull(i)?.let { page(it, pager.settledPage == i) }
            }
        }
    }
}

/** The title, the dots and the Next button around the pages. In landscape they share one row, so the page has room. */
@Composable
internal fun DriveCompleteFrame(
    pages: List<DrivePage>,
    at: Int,
    onNext: () -> Unit,
    onClose: () -> Unit,
    content: @Composable () -> Unit
) {
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .displayCutoutPadding()
            .testTag("drive_complete")
    ) {
        val wide = maxWidth > maxHeight
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(start = 16.dp, end = 4.dp, top = 6.dp)
            ) {
                RoadTitle(pages[at].title, size = if (wide) 26 else 34, modifier = Modifier.weight(1f))
                if (wide) {
                    PageDots(pages.size, at)
                    NextButton(at == pages.lastIndex, onNext, Modifier.width(140.dp))
                }
                IconButton(onClick = onClose, modifier = Modifier.testTag("drive_complete_close")) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close", tint = GarageMuted)
                }
            }
            Box(Modifier.weight(1f)) { content() }
            if (!wide) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    PageDots(pages.size, at)
                    NextButton(at == pages.lastIndex, onNext, Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun PageDots(count: Int, at: Int) {
    if (count < 2) return
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        repeat(count) { Box(Modifier.size(8.dp).background(if (it == at) GarageAccent else GarageLine, CircleShape)) }
    }
}

@Composable
private fun NextButton(isLast: Boolean, onClick: () -> Unit, modifier: Modifier) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(containerColor = GarageAccent, contentColor = GarageOnAccent),
        shape = kudariShape(12.dp),
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag("drive_complete_next")
    ) { Text(if (isLast) "Done" else "Next", fontWeight = FontWeight.Bold, fontSize = 17.sp) }
}

/** Two halves of a page: below each other, or side by side in landscape. Both get the height there is to fill. */
@Composable
private fun PageHalves(
    first: @Composable ColumnScope.(wide: Boolean, height: Dp) -> Unit,
    second: @Composable ColumnScope.(wide: Boolean) -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp)) {
        val height = maxHeight
        if (maxWidth > maxHeight) {
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp), modifier = Modifier.fillMaxSize()) {
                Half { first(true, height) }
                Half { second(true) }
            }
        } else {
            Column(
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
            ) {
                first(false, height)
                second(false)
            }
        }
    }
}

@Composable
private fun RowScope.Half(content: @Composable ColumnScope.() -> Unit) {
    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .verticalScroll(rememberScrollState()),
        content = content
    )
}

/**
 * The route, with how far, how long, how fast on average and the most g-force. With more than one of
 * [cars] it also asks which was driven, with [carId] already picked.
 */
@Composable
internal fun SummaryPage(
    trip: DriveTrip,
    useMetric: Boolean,
    onStats: (() -> Unit)?,
    onShare: (() -> Unit)?,
    cars: List<GarageCarEntity> = emptyList(),
    carId: String = "",
    onCar: (String) -> Unit = {},
    map: @Composable (Modifier) -> Unit
) = PageHalves(
    first = { wide, height ->
        Surface(color = GaragePanel, shape = kudariShape(14.dp), border = BorderStroke(1.dp, GarageLine)) {
            map(Modifier.fillMaxWidth().height(if (wide) height else height * (if (cars.size > 1) 0.4f else 0.5f)))
        }
    },
    second = {
        if (cars.size > 1) WhichCar(cars, carId, onCar)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BigStat(distance(trip.distanceMeters, useMetric), "Distance", Modifier.weight(1f))
            BigStat(UnitFormatter.formatDuration(trip.durationSeconds), "Time", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BigStat(UnitFormatter.formatSpeedDecimal(trip.avgSpeedMph, useMetric), "Average speed", Modifier.weight(1f))
            BigStat(UnitFormatter.formatGForce(trip.maxAccelerationMs2), "Most g-force", Modifier.weight(1f))
        }
        if (onStats != null || onShare != null) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            onStats?.let { SideButton("All stats", it, Modifier.weight(1f).testTag("view_saved_trip_stats_button")) }
            onShare?.let { SideButton("Share card", it, Modifier.weight(1f).testTag("share_saved_trip_button")) }
        }
    }
)

/** Asks which car was driven. The answer is already there, so it only takes a tap when it is wrong. */
@Composable
private fun WhichCar(cars: List<GarageCarEntity>, carId: String, onCar: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag("drive_which_car")) {
        Text("Which car did you drive?", color = GarageText, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.selectableGroup()
        ) {
            cars.forEach { car ->
                GarageChip(car.name, car.id == carId, "drive_car_${car.id}") { if (car.id != carId) onCar(car.id) }
            }
        }
    }
}

@Composable
private fun BigStat(value: String, label: String, modifier: Modifier) {
    Column(
        modifier
            .background(GaragePanel, kudariShape(12.dp))
            .border(1.dp, GarageLine, kudariShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        RoadTitle(value, size = 26)
        Text(label, color = GarageMuted, fontSize = 13.sp, maxLines = 1)
    }
}

@Composable
private fun SideButton(label: String, onClick: () -> Unit, modifier: Modifier) {
    OutlinedButton(onClick = onClick, shape = kudariShape(12.dp), modifier = modifier) { Text(label, color = GarageText) }
}

@Composable
private fun DriveMap(trip: DriveTrip, isDark: Boolean, modifier: Modifier) {
    val points = remember(trip.id) { trip.parsedRoutePoints() }
    if (points.size < 2) {
        Box(modifier, contentAlignment = Alignment.Center) { Text("No route was recorded.", color = GarageMuted) }
        return
    }
    RecordedTripMapCanvas(
        routePoints = points,
        tileCache = remember { MapTileCache() },
        initialMapStyle = MapStyle.fromKey(trip.mapStyle),
        isDarkTheme = isDark,
        lineStyle = RouteLineStyle.fromKey(trip.lineStyle),
        lineColor = RouteLineColor.fromKey(trip.lineColorKey),
        speedLimitMph = 0.0,
        progressFraction = 0f,
        isReplaying = false,
        mapHeight = null,
        modifier = modifier
    )
}

/** Where the counting on the XP page is, in milliseconds up to [XP_END_MS]. */
private class XpClock(val at: Float, val finish: () -> Unit)

/** Runs once, when the page is first looked at. A tap, or animations turned off on the phone, skips to the end. */
@Composable
private fun rememberXpClock(playing: Boolean): XpClock {
    var done by rememberSaveable { mutableStateOf(false) }
    val still = rememberReduceMotion()
    val clock = remember { Animatable(if (done) XP_END_MS else 0f) }
    LaunchedEffect(playing, done) {
        if (done || still) {
            clock.snapTo(XP_END_MS)
        } else if (playing) {
            clock.animateTo(XP_END_MS, tween(XP_END_MS.toInt(), easing = LinearEasing))
            done = true
        }
    }
    return XpClock(clock.value) { done = true }
}

/** The XP counted up line by line, which then goes into the car's ring or rectangle. [at] is how far that is. */
@Composable
internal fun XpPage(reward: DriveReward?, carName: String?, useMetric: Boolean, at: Float, onFinish: () -> Unit) {
    if (reward == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = GarageAccent) }
        return
    }
    val xp = reward.xp
    val lines = listOf(
        distance(xp.miles * METERS_PER_MILE, useMetric) + " driven" to xp.forMiles,
        distance(xp.newRoadMiles * METERS_PER_MILE, useMetric) + " of new road" to xp.forNewRoads,
        (if (xp.forFinishing > 0) "Drive finished" else "Drive finished (from ${distance(GarageXp.MIN_FINISHED_DRIVE_MILES * METERS_PER_MILE, useMetric)})") to
            xp.forFinishing
    )
    fun counted(line: Int): Int = (lines[line].second * part(at, line * LINE_MS, LINE_MS)).roundToInt()
    val added = (xp.total * FastOutSlowInEasing.transform(part(at, RING_START_MS, RING_MS))).roundToInt()
    val now = GarageXp.atXp(reward.after, reward.before.xp + added)
    val levels = now.level - reward.before.level
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(levels) { if (levels > 0 && at < XP_END_MS) haptics.performHapticFeedback(HapticFeedbackType.LongPress) }

    // Only a shortcut, so not a button: a screen reader keeps reading the page line by line.
    val finish by rememberUpdatedState(onFinish)
    Box(Modifier.pointerInput(Unit) { detectTapGestures { finish() } }) {
        PageHalves(
            first = { _, _ ->
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .background(GaragePanel, kudariShape(14.dp))
                        .border(1.dp, GarageLine, kudariShape(14.dp))
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    lines.forEachIndexed { i, (what, _) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.alpha(part(at, i * LINE_MS, LINE_MS / 3))
                        ) {
                            Text(what, color = GarageText, fontSize = 16.sp, modifier = Modifier.weight(1f))
                            Text(xpText(counted(i)), style = GarageNumber.copy(fontSize = 22.sp), color = GarageText)
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(GarageLine))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(garageCase("Total"), style = GarageLabel.copy(fontSize = 18.sp), color = GarageText, modifier = Modifier.weight(1f))
                        Text(
                            xpText(lines.indices.sumOf(::counted)) + " XP",
                            style = GarageNumber.copy(fontSize = 34.sp, lineHeight = 40.sp),
                            color = GarageAccent,
                            modifier = Modifier.testTag("drive_xp_total")
                        )
                    }
                }
            },
            second = { wide ->
                if (carName == null) {
                    Text(
                        "This drive wasn't driven with a Garage car. Pick one in the Garage and your next drives level it up.",
                        color = GarageMuted
                    )
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        // Its room is always kept, so the ring doesn't jump when it shows up.
                        val news = when {
                            levels == 1 -> "Level up!"
                            levels > 1 -> "$levels levels up!"
                            else -> null
                        }
                        RoadTitle(news ?: carName, size = 26, color = if (news != null) GarageAccent else GarageText)
                        // Sideways there is only height for the ring.
                        LevelBlock(now, showRank = !wide)
                    }
                }
            }
        )
    }
}

/** How much of a step that starts at [start] and takes [length] is done, from 0 to 1. */
private fun part(at: Float, start: Float, length: Float): Float = ((at - start) / length).coerceIn(0f, 1f)

private const val LINE_MS = 650f
private const val RING_START_MS = 3 * LINE_MS + 350f
private const val RING_MS = 1_900f
internal const val XP_END_MS = RING_START_MS + RING_MS
private const val METERS_PER_MILE = 1609.344

/** The car reached a new rank. */
@Composable
internal fun RankPage(rank: GarageRank, level: Int) {
    val still = rememberReduceMotion()
    val size = remember { Animatable(if (still) 1f else 0.6f) }
    LaunchedEffect(Unit) { size.animateTo(1f, tween(500, easing = FastOutSlowInEasing)) }
    PageHalves(
        first = { wide, height ->
            Box(Modifier.fillMaxWidth().height(if (wide) height else height * 0.5f), contentAlignment = Alignment.Center) {
                RankIcon(rank, Modifier.size(minOf(220.dp, height * 0.8f)).scale(size.value))
            }
        },
        second = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth().testTag("drive_new_rank")
            ) {
                RoadTitle(rank.label, size = 38, color = GarageAccent)
                Text("You reached level $level", color = GarageText, fontSize = 18.sp)
                rank.next?.let {
                    Text("Next up: ${it.label} at level ${it.fromLevel}", color = GarageMuted, textAlign = TextAlign.Center)
                }
            }
        }
    )
}

/** The new roads, lit up on the route and listed. [finds] is null for a moment, until the Road Book has the drive. */
@Composable
internal fun RoadsPage(finds: DriveFinds?, xp: DriveXp?, route: RoadLine, useMetric: Boolean, onRoadBook: () -> Unit) = PageHalves(
    first = { wide, height ->
        Surface(color = GaragePanel, shape = kudariShape(14.dp), border = BorderStroke(1.dp, GarageLine)) {
            val room = Modifier.fillMaxWidth().height(if (wide) height else height * 0.42f)
            if (finds != null) {
                DriveFindsPicture(finds, route, room.clip(kudariShape(14.dp)))
            } else {
                Box(room, contentAlignment = Alignment.Center) { CircularProgressIndicator(color = GarageAccent) }
            }
        }
    },
    second = {
        val earned = finds?.xp ?: xp
        Column {
            RoadTitle(finds?.let { findsHeadline(it, useMetric) } ?: "New roads", size = 30)
            if (earned != null) Text(
                "${distance(earned.newRoadMiles * METERS_PER_MILE, useMetric)} you'd never driven before",
                color = GarageMuted,
                fontSize = 14.sp
            )
            if (finds == null || !finds.lookedUp) {
                Text("Still looking up the road names. They'll show up here and in your Road Book.", color = GarageMuted, fontSize = 13.sp)
            }
        }
        FoundRoads(finds?.roads.orEmpty(), useMetric)
        SideButton("Open Road Book", onRoadBook, Modifier.fillMaxWidth().testTag("drive_finds_open_book"))
        Spacer(Modifier.height(4.dp))
    }
)

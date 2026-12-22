package com.kudari.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kudari.app.data.MapTileCache
import com.kudari.app.data.garage.GarageCarEntity
import com.kudari.app.data.garage.GarageCarProgress
import com.kudari.app.data.roads.DriveFinds
import com.kudari.app.data.roads.RoadBook
import com.kudari.app.data.roads.RoadBookRepository
import com.kudari.app.data.roads.RoadEntry
import com.kudari.app.data.roads.RoadLine
import com.kudari.app.data.roads.RoadTier
import com.kudari.app.model.MapStyle
import com.kudari.app.model.RouteLineColor
import com.kudari.app.model.RouteLineStyle
import com.kudari.app.navigation.PaceNoteGrade
import com.kudari.app.speedlimit.RoadData
import com.kudari.app.ui.components.DriveFindsPicture
import com.kudari.app.ui.components.MapRoad
import com.kudari.app.ui.components.RecordedTripMapCanvas
import com.kudari.app.ui.components.RoadThumbnail
import com.kudari.app.ui.components.SlantBar
import com.kudari.app.ui.components.StageMap
import com.kudari.app.ui.components.TierTag
import com.kudari.app.ui.components.TwistinessMeter
import com.kudari.app.ui.components.color
import com.kudari.app.ui.components.textColor
import com.kudari.app.ui.theme.kudariShape
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.floor

/** The ways the Road Book can be laid out. */
enum class RoadBookView(val label: String) {
    NEWEST("Newest"),
    TWISTIEST("Twistiest"),
    MOST_DRIVEN("Most driven"),
    MAP("Map")
}

/** The Garage's way into the Road Book: one slim row, so the tab stays uncluttered. */
@Composable
internal fun RoadBookRow(roads: RoadBookRepository, cars: List<GarageCarEntity>, useMetric: Boolean) {
    val book by roads.book.collectAsStateWithLifecycle()
    var open by rememberSaveable { mutableStateOf(false) }
    RoadBookRowCard(book) { open = true }
    if (open) RoadBookDialog(roads, cars, useMetric) { open = false }
}

@Composable
internal fun RoadBookRowCard(book: RoadBook?, onOpen: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(kudariShape(12.dp))
            .background(GaragePanel)
            .border(1.dp, GarageLine, kudariShape(12.dp))
            .clickable(onClick = onOpen)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("garage_road_book")
    ) {
        Icon(Icons.AutoMirrored.Rounded.MenuBook, contentDescription = null, tint = GarageAccent, modifier = Modifier.size(28.dp))
        Column(Modifier.weight(1f)) {
            RoadTitle("Road Book", size = 18)
            val newest = book?.roads?.firstOrNull()
            Text(
                when {
                    newest != null -> "${countOf(book.roads.size, "road")}, newest: ${newest.title}"
                    book != null && book.waiting > 0 -> "Looking up the roads you've driven"
                    else -> "Every road you drive gets collected here"
                },
                color = GarageMuted,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = GarageMuted)
    }
}

@Composable
private fun FullScreenDialog(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(color = GarageInk, modifier = Modifier.fillMaxSize(), content = content)
    }
}

@Composable
internal fun RoadBookDialog(
    roads: RoadBookRepository,
    cars: List<GarageCarEntity>,
    useMetric: Boolean,
    onDismiss: () -> Unit
) {
    val book by roads.book.collectAsStateWithLifecycle()
    var openRoad by rememberSaveable { mutableStateOf<Long?>(null) }
    // A road can be merged with another while its page is open, so any of its pieces finds it.
    val road = openRoad?.let { id -> book?.roads?.firstOrNull { it.id == id || id in it.wayIds } }
    FullScreenDialog(onDismiss = { if (road != null) openRoad = null else onDismiss() }) {
        if (road != null) {
            var looking by remember(road.id) { mutableStateOf(road.canLookUpWhole) }
            LaunchedEffect(road.id) {
                roads.lookUpWhole(road)
                looking = false
            }
            RoadPage(road, cars, useMetric, looking = looking && road.canLookUpWhole) { openRoad = null }
        } else {
            RoadBookPage(book, useMetric, onRoad = { openRoad = it.id }, onBack = onDismiss)
        }
    }
}

/** The Road Book: every road collected so far, as a list or on a map. */
@Composable
internal fun RoadBookPage(
    book: RoadBook?,
    useMetric: Boolean,
    onRoad: (RoadEntry) -> Unit,
    onBack: () -> Unit,
    startWith: RoadBookView = RoadBookView.NEWEST
) {
    var view by rememberSaveable { mutableStateOf(startWith) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("road_book"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        GarageTopBar("Road Book", onBack)
        if (book == null) {
            CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally), color = GarageAccent)
            return@Column
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GarageStat(String.format(Locale.US, "%,d", book.roads.size), "Roads", Modifier.weight(1f))
            GarageStat(
                wholeDistance(book.newRoadMeters, useMetric),
                if (useMetric) "New road km" else "New road mi",
                Modifier.weight(1f)
            )
            GarageStat(book.count(RoadTier.TOUGE).toString(), "Touge roads", Modifier.weight(1f))
        }
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // No check mark, so all four fit next to each other.
            RoadBookView.entries.forEach { v ->
                GarageChip(v.label, v == view, "road_book_${v.name.lowercase(Locale.US)}", checkMark = false) { view = v }
            }
        }
        if (book.waiting > 0) {
            Text(
                "${countOf(book.waiting, "drive")} still to look up. Older drives are done on Wi-Fi, a few at a time.",
                color = GarageMuted,
                fontSize = 13.sp,
                modifier = Modifier.testTag("road_book_waiting")
            )
        }
        when {
            book.roads.isEmpty() -> Text(
                "No roads yet. Drive one and it shows up here, with how twisty it is and how much of it you've done.",
                color = GarageMuted
            )
            view == RoadBookView.MAP -> RoadBookMap(book, useMetric, onRoad)
            else -> {
                val sorted = remember(book, view) { sortedRoads(book.roads, view) }
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                    items(sorted, key = { it.id }) { road -> RoadCard(road, useMetric) { onRoad(road) } }
                    item { Spacer(Modifier.height(12.dp)) }
                }
            }
        }
    }
}

internal fun sortedRoads(roads: List<RoadEntry>, view: RoadBookView): List<RoadEntry> = when (view) {
    RoadBookView.NEWEST, RoadBookView.MAP -> roads
    RoadBookView.TWISTIEST -> roads.sortedByDescending { it.twistiness }
    RoadBookView.MOST_DRIVEN -> roads.sortedWith(
        compareByDescending<RoadEntry> { it.drives }.thenByDescending { it.drivenMeters }
    )
}

@Composable
private fun RoadCard(road: RoadEntry, useMetric: Boolean, onClick: () -> Unit) {
    val rare = road.tier == RoadTier.TOUGE
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(kudariShape(12.dp))
            .background(GaragePanel)
            .border(1.dp, if (rare) road.tier.color else GarageLine, kudariShape(12.dp))
            .clickable(onClick = onClick)
            .padding(10.dp)
            .testTag("road_${road.id}")
    ) {
        RoadThumbnail(road, Modifier.size(width = 74.dp, height = 58.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RoadTitle(road.title, size = 18, modifier = Modifier.weight(1f))
                TierTag(road.tier)
            }
            Row {
                Text(drivenText(road, useMetric), color = GarageText, fontSize = 12.sp, modifier = Modifier.weight(1f))
                Text("Since ${dateText(road.firstDrivenMs)}", color = GarageMuted, fontSize = 12.sp, maxLines = 1)
            }
            road.fraction?.let { fraction ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SlantBar(fraction, road.tier.color, Modifier.weight(1f).height(6.dp))
                    Text(shareText(fraction), style = GarageLabel.copy(fontSize = 12.sp), color = GarageText)
                }
            }
        }
    }
}

/** Collected roads on the real map. A tap on one shows its card, and a tap on that opens its page. */
@Composable
private fun RoadBookMap(book: RoadBook, useMetric: Boolean, onRoad: (RoadEntry) -> Unit) {
    var picked by remember { mutableStateOf(book.roads.first().id) }
    // Twisty roads last, so they end up on top.
    val lines = remember(book) {
        book.roads.sortedBy { it.tier }.flatMap { road ->
            road.driven.map { MapRoad(it.lats, it.lngs, road.tier.color, glows = road.tier == RoadTier.TOUGE) }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxHeight()) {
        RecordedTripMapCanvas(
            routePoints = emptyList(),
            tileCache = remember { MapTileCache() },
            initialMapStyle = MapStyle.MINIMAL,
            isDarkTheme = GarageInk.luminance() < 0.5f,
            lineStyle = RouteLineStyle.NEON_SOLID,
            lineColor = RouteLineColor.AMBER,
            speedLimitMph = 0.0,
            progressFraction = 0f,
            isReplaying = false,
            mapHeight = null,
            modifier = Modifier
                .weight(1f)
                .testTag("road_book_map"),
            roads = lines,
            onTap = { lat, lng, reach -> nearestRoad(book.roads, lat, lng, reach)?.let { picked = it.id } }
        )
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            RoadTier.entries.forEach { tier ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SlantBar(1f, tier.color, Modifier.size(width = 16.dp, height = 5.dp))
                    Text("${tier.label} ${book.count(tier)}", color = GarageText, fontSize = 12.sp)
                }
            }
        }
        (book.roads.firstOrNull { it.id == picked } ?: book.roads.first()).let { road ->
            RoadCard(road, useMetric) { onRoad(road) }
        }
    }
}

internal fun nearestRoad(roads: List<RoadEntry>, lat: Double, lng: Double, reachMeters: Double): RoadEntry? =
    roads
        .map { road -> road to road.driven.minOf { RoadData.project(it.lats, it.lngs, lat, lng).distanceMeters } }
        .filter { it.second <= reachMeters }
        .minByOrNull { it.second }
        ?.first

/** One road's page: its shape like a stage map, and what the driver has done of it. */
@Composable
internal fun RoadPage(
    road: RoadEntry,
    cars: List<GarageCarEntity>,
    useMetric: Boolean,
    looking: Boolean,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("road_page"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { GarageTopBar(road.title, onBack) }
            TierTag(road.tier)
        }
        Surface(color = GaragePanel, shape = kudariShape(14.dp), border = BorderStroke(1.dp, GarageLine)) {
            StageMap(road, Modifier.fillMaxWidth().height(340.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row {
                Text(
                    garageCase(drivenText(road, useMetric) + " driven"),
                    style = GarageLabel,
                    color = GarageText,
                    modifier = Modifier.weight(1f)
                )
                road.fraction?.let { Text(shareText(it), style = GarageLabel, color = road.tier.textColor) }
            }
            road.fraction?.let { SlantBar(it, road.tier.color, Modifier.fillMaxWidth().height(9.dp)) }
            if (road.fraction == null) {
                Text(
                    when {
                        looking -> "Finding out how long the whole road is"
                        road.canLookUpWhole -> "Its full length couldn't be looked up right now."
                        else -> "This one goes on too far to finish, so it just counts your ${if (useMetric) "kilometers" else "miles"}."
                    },
                    color = GarageMuted,
                    fontSize = 13.sp
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GarageStat(road.corners.size.toString(), "Corners", Modifier.weight(1f))
            GarageStat(road.corners.count { it.grade == PaceNoteGrade.HAIRPIN }.toString(), "Hairpins", Modifier.weight(1f))
            GarageStat(road.drives.toString(), "Drives", Modifier.weight(1f))
        }
        Surface(color = GaragePanel, shape = kudariShape(12.dp), border = BorderStroke(1.dp, GarageLine)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row {
                    Text(garageCase("Twistiness"), style = GarageLabel, color = GarageText, modifier = Modifier.weight(1f))
                    Text(garageCase(road.tier.label), style = GarageLabel, color = road.tier.textColor)
                }
                TwistinessMeter(road.twistiness, Modifier.fillMaxWidth().height(15.dp))
                Row {
                    RoadTier.entries.forEach {
                        Text(it.label, color = GarageMuted, fontSize = 11.sp, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
        val car = cars.firstOrNull { it.id == road.firstVehicleId }?.let { " in ${it.name}" }.orEmpty()
        Fact("First driven", dateText(road.firstDrivenMs) + car)
        Fact("Last driven", dateText(road.lastDrivenMs))
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun Fact(label: String, value: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, color = GarageMuted, fontSize = 14.sp)
        Text(
            value,
            color = GarageText,
            fontSize = 14.sp,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f)
        )
    }
}

/** What a finished drive found, in one tappable line. Shows nothing while there is nothing to say. */
@Composable
internal fun DriveFindsRow(finds: DriveFinds?, useMetric: Boolean, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    if (finds == null) return
    val headline = findsHeadline(finds, useMetric) ?: return
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier
            .fillMaxWidth()
            .clip(kudariShape(10.dp))
            .background(GaragePanel)
            .border(1.dp, finds.roads.firstOrNull()?.entry?.tier?.color ?: GarageLine, kudariShape(10.dp))
            .clickable(onClick = onOpen)
            .padding(horizontal = 12.dp, vertical = 9.dp)
            .testTag("drive_finds_row")
    ) {
        Icon(Icons.AutoMirrored.Rounded.MenuBook, contentDescription = null, tint = GarageAccent, modifier = Modifier.size(22.dp))
        RoadTitle(headline, size = 16, modifier = Modifier.weight(1f))
        Text(xpText(finds.xp.total) + " XP", style = GarageLabel, color = GarageAccent)
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = GarageMuted)
    }
}

/** "3 new roads!", or null when a drive found nothing new. */
internal fun findsHeadline(finds: DriveFinds, useMetric: Boolean): String? = when {
    finds.roads.isNotEmpty() -> countOf(finds.roads.size, "new road") + "!"
    finds.xp.newRoadMiles >= 0.1 -> distance(finds.xp.newRoadMiles * METERS_PER_MILE, useMetric) + " of new road"
    else -> null
}

/** The end-of-drive page: the new roads lit up on the route, and the XP they earned. */
@Composable
internal fun DriveFindsDialog(
    finds: DriveFinds,
    route: RoadLine,
    car: GarageCarEntity?,
    progress: GarageCarProgress?,
    useMetric: Boolean,
    onRoadBook: (() -> Unit)?,
    onDismiss: () -> Unit
) = FullScreenDialog(onDismiss) {
    DriveFindsPage(finds, route, car, progress, useMetric, onRoadBook, onDismiss)
}

@Composable
internal fun DriveFindsPage(
    finds: DriveFinds,
    route: RoadLine,
    car: GarageCarEntity?,
    progress: GarageCarProgress?,
    useMetric: Boolean,
    onRoadBook: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("drive_finds"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        GarageTopBar("Drive finished", onDismiss)
        Column {
            RoadTitle(findsHeadline(finds, useMetric) ?: "No new roads this time", size = 36)
            Text(
                "${distance(finds.xp.miles * METERS_PER_MILE, useMetric)}, " +
                    "${distance(finds.xp.newRoadMiles * METERS_PER_MILE, useMetric)} of it on road you'd never driven",
                color = GarageMuted,
                fontSize = 14.sp
            )
            if (!finds.lookedUp) {
                Text("Still looking up some of the road names.", color = GarageMuted, fontSize = 13.sp)
            }
        }
        Surface(color = GaragePanel, shape = kudariShape(14.dp), border = BorderStroke(1.dp, GarageLine)) {
            DriveFindsPicture(finds, route, Modifier.fillMaxWidth().height(200.dp))
        }
        finds.roads.take(MAX_FINDS).forEach { find ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(GaragePanel, kudariShape(12.dp))
                    .border(1.dp, find.entry.tier.color, kudariShape(12.dp))
                    .padding(9.dp)
            ) {
                RoadThumbnail(find.entry, Modifier.size(width = 64.dp, height = 48.dp))
                Column(Modifier.weight(1f)) {
                    RoadTitle(find.entry.title, size = 18)
                    Text(distance(find.newMeters, useMetric) + " new", color = GarageMuted, fontSize = 12.sp)
                }
                TierTag(find.entry.tier)
            }
        }
        if (finds.roads.size > MAX_FINDS) {
            Text("and ${finds.roads.size - MAX_FINDS} more in the Road Book", color = GarageMuted)
        }
        Surface(color = GaragePanel, shape = kudariShape(12.dp), border = BorderStroke(1.dp, GarageLine)) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(garageCase("XP earned"), style = GarageLabel, color = GarageText, modifier = Modifier.weight(1f))
                    Text(xpText(finds.xp.total), style = GarageNumber.copy(fontSize = 28.sp), color = GarageAccent)
                }
                XpLine(distance(finds.xp.miles * METERS_PER_MILE, useMetric), finds.xp.forMiles)
                XpLine(distance(finds.xp.newRoadMiles * METERS_PER_MILE, useMetric) + " of new road", finds.xp.forNewRoads)
                if (finds.xp.forFinishing > 0) XpLine("Finished drive", finds.xp.forFinishing)
                if (car != null && progress != null) {
                    SlantBar(
                        if (progress.atMaxLevel) 1f else progress.xpIntoLevel.toFloat() / progress.xpForNextLevel,
                        GarageAccent,
                        Modifier.fillMaxWidth().padding(top = 6.dp).height(8.dp)
                    )
                    Row {
                        Text("${car.name}, Lvl ${progress.level}", color = GarageMuted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                        if (!progress.atMaxLevel) {
                            Text(
                                String.format(Locale.US, "%,d / %,d XP", progress.xpIntoLevel, progress.xpForNextLevel),
                                color = GarageMuted,
                                fontSize = 12.sp
                            )
                        }
                    }
                } else if (car == null) {
                    Text("Pick a car in the Garage and your drives earn it this XP.", color = GarageMuted, fontSize = 12.sp)
                }
            }
        }
        if (onRoadBook != null) {
            Button(
                onClick = onRoadBook,
                colors = ButtonDefaults.buttonColors(containerColor = GarageAccent, contentColor = GarageOnAccent),
                shape = kudariShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("drive_finds_open_book")
            ) { Text("Open Road Book", fontWeight = FontWeight.Bold) }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun XpLine(what: String, xp: Int) {
    Row {
        Text(what, color = GarageMuted, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Text(xpText(xp), style = GarageLabel, color = GarageText)
    }
}

/** A road name or heading in the Garage's lettering. */
@Composable
private fun RoadTitle(text: String, size: Int, modifier: Modifier = Modifier, color: Color = GarageText) {
    Text(
        garageCase(text),
        color = color,
        fontFamily = GarageFont,
        fontWeight = FontWeight.ExtraBold,
        fontStyle = GarageSlant,
        fontSize = size.sp,
        lineHeight = (size * 1.15f).sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

private const val METERS_PER_MILE = 1609.344
private const val MAX_FINDS = 6

internal fun countOf(n: Int, what: String): String = String.format(Locale.US, "%,d %s%s", n, what, if (n == 1) "" else "s")

private fun xpText(xp: Int): String = String.format(Locale.US, "+%,d", xp)

/** One decimal, such as "4.2 mi". */
internal fun distance(meters: Double, useMetric: Boolean): String =
    if (useMetric) String.format(Locale.US, "%.1f km", meters / 1000)
    else String.format(Locale.US, "%.1f mi", meters / METERS_PER_MILE)

private fun wholeDistance(meters: Double, useMetric: Boolean): String =
    String.format(Locale.US, "%,d", floor(meters / if (useMetric) 1000.0 else METERS_PER_MILE).toLong())

/** "4.2 of 6.1 mi", or "4.2 mi" when the road's length isn't known. */
internal fun drivenText(road: RoadEntry, useMetric: Boolean): String {
    val total = road.totalMeters ?: return distance(road.drivenMeters, useMetric)
    // A finished road is all of it, whatever the last few meters say.
    val driven = if (road.isDone) total else road.drivenMeters
    return distance(driven, useMetric).substringBefore(' ') + " of " + distance(total, useMetric)
}

/** Rounded down, so only a finished road ever says it is done. */
internal fun shareText(fraction: Float): String = if (fraction >= 1f) "Done" else "${(fraction * 100).toInt()}%"

private fun dateText(ms: Long): String = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(ms))

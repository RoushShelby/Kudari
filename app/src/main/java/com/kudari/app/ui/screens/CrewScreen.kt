package com.kudari.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.withStarted
import com.kudari.app.data.garage.BinderCard
import com.kudari.app.data.garage.CodeSwap
import com.kudari.app.data.garage.Crew
import com.kudari.app.data.garage.CrewMember
import com.kudari.app.data.garage.FriendCard
import com.kudari.app.data.garage.FriendCardCode
import com.kudari.app.data.garage.GarageCarEntity
import com.kudari.app.data.garage.GarageCarProgress
import com.kudari.app.data.garage.GarageRepository
import com.kudari.app.data.garage.JoinedCrew
import com.kudari.app.ui.components.HoldRotation
import com.kudari.app.ui.theme.kudariShape
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private sealed interface CrewPage {
    data object All : CrewPage
    data object Start : CrewPage
    data object Scan : CrewPage
    data class Join(val scan: FriendCardCode.Scan.Crew) : CrewPage
    data class Open(val crewId: String) : CrewPage
    data class Invite(val crewId: String) : CrewPage
}

/** What the crew screens need to link two phones. Tests put their own in. */
internal typealias CrewLinking = @Composable () -> NearbySwap

/** The driver's groups of friends. Opens on [scanned], a crew's code that was read somewhere else, when there is one. */
@Composable
internal fun Crews(
    repo: GarageRepository,
    cars: List<GarageCarEntity>,
    activeCar: GarageCarEntity?,
    progress: Map<String, GarageCarProgress>?,
    useMetric: Boolean,
    onChanged: () -> Unit,
    onDismiss: () -> Unit,
    scanned: FriendCardCode.Scan.Crew? = null,
    linking: CrewLinking = { rememberNearbySwap(repo, cars, progress, onChanged) },
    camera: @Composable ((String) -> Unit) -> Unit = { CardCamera(onCode = it, modifier = Modifier.fillMaxSize()) }
) {
    val scope = rememberCoroutineScope()
    val crews by repo.crews.crews.collectAsStateWithLifecycle()
    var ready by remember { mutableStateOf(false) }
    var page by remember { mutableStateOf(scanned?.let { CrewPage.Join(it) } ?: CrewPage.All) }
    LaunchedEffect(repo) {
        // The name or the car may have changed since the last time.
        repo.crews.update(repo.crewDriver())
        ready = true
    }
    fun find(id: String) = crews.firstOrNull { it.crew.id == id }

    val now = page
    val back: () -> Unit = {
        when (now) {
            CrewPage.All -> onDismiss()
            is CrewPage.Invite -> page = CrewPage.Open(now.crewId)
            else -> page = CrewPage.All
        }
    }
    val title = when (now) {
        CrewPage.All -> "Crews"
        CrewPage.Start -> "Start a crew"
        CrewPage.Scan -> "Scan a crew code"
        is CrewPage.Join -> "Join a crew"
        is CrewPage.Open -> find(now.crewId)?.crew?.name ?: "Crews"
        is CrewPage.Invite -> "Crew code"
    }
    FullScreen(title = title, onDismiss = back) {
        if (!ready) return@FullScreen
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            when (now) {
                CrewPage.All -> CrewList(
                    crews,
                    onOpen = { page = CrewPage.Open(it) },
                    onStart = { page = CrewPage.Start },
                    onScan = { page = CrewPage.Scan }
                )
                CrewPage.Start -> StartCrew(repo.store.driverName) { name, color, driver ->
                    repo.store.driverName = driver
                    scope.launch {
                        val crew = repo.crews.start(name, color, repo.crewDriver())
                        onChanged()
                        page = CrewPage.Open(crew.crew.id)
                    }
                }
                CrewPage.Scan -> ScanCrew(camera) { page = CrewPage.Join(it) }
                is CrewPage.Join -> JoinCrew(repo, now.scan, activeCar, onChanged, linking()) { page = CrewPage.Open(now.scan.crew.id) }
                is CrewPage.Open -> find(now.crewId)?.let { crew ->
                    CrewDetail(
                        repo, crew, activeCar, progress, useMetric, onChanged,
                        onInvite = { page = CrewPage.Invite(now.crewId) },
                        onLeave = {
                            page = CrewPage.All
                            scope.launch {
                                repo.crews.leave(now.crewId)
                                onChanged()
                            }
                        }
                    )
                }
                is CrewPage.Invite -> find(now.crewId)?.let { CrewCode(it, activeCar, progress, linking()) }
            }
        }
    }
}

@Composable
internal fun CrewList(crews: List<JoinedCrew>, onOpen: (String) -> Unit, onStart: () -> Unit, onScan: () -> Unit) {
    if (crews.isEmpty()) {
        Text(
            "A crew is your group of friends. Start one and let them scan its code, or scan theirs to join.",
            color = GarageMuted,
            modifier = Modifier.fillMaxWidth()
        )
    }
    crews.forEach { joined ->
        CrewPanel(
            Modifier
                .clickable { onOpen(joined.crew.id) }
                .testTag("crew_${joined.crew.id}")
        ) {
            CrewBadge(joined.crew)
            Column(Modifier.weight(1f)) {
                CrewName(joined.crew.name)
                Text(
                    drivers(joined.crew.members.size) + joined.others.takeIf { it.isNotEmpty() }?.let { ": you, " + names(it) }.orEmpty(),
                    color = GarageMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
    MainButton("Scan a crew code", "crew_scan", onClick = onScan)
    SecondButton("Start a crew", "crew_start", onStart)
}

@Composable
internal fun StartCrew(driverName: String, onStart: (name: String, color: Int, driver: String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var color by remember { mutableIntStateOf(Crew.COLORS.first()) }
    var driver by remember { mutableStateOf(driverName) }
    var started by remember { mutableStateOf(false) }
    CrewBadge(Crew("", name.ifBlank { "?" }, color, emptyList()), 72.dp)
    OutlinedTextField(
        value = name,
        onValueChange = { name = it.take(Crew.MAX_NAME) },
        singleLine = true,
        label = { Text("Crew name") },
        modifier = Modifier
            .fillMaxWidth()
            .testTag("crew_name")
    )
    // All of them fit next to each other on the smallest phones.
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Crew.COLORS.forEachIndexed { i, rgb ->
            Box(
                Modifier
                    .size(44.dp)
                    .border(2.dp, if (rgb == color) GarageText else Color.Transparent, CircleShape)
                    .padding(6.dp)
                    .clip(CircleShape)
                    .background(crewColor(rgb))
                    .selectable(rgb == color) { color = rgb }
                    .semantics { contentDescription = "Color ${i + 1}" }
            )
        }
    }
    DriverNameField(driver) { driver = it }
    MainButton(
        "Start crew", "crew_start_done",
        enabled = !started && Crew.cleanName(name).isNotEmpty() && FriendCard.cleanDriver(driver).isNotEmpty()
    ) {
        started = true
        onStart(name, color, driver)
    }
    Text("The crew keeps this name and color.", color = GarageMuted, textAlign = TextAlign.Center)
}

@Composable
private fun DriverNameField(value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.take(FriendCard.MAX_DRIVER)) },
        singleLine = true,
        label = { Text("Your name in the crew") },
        supportingText = { Text("Also the name on your car cards.") },
        modifier = Modifier
            .fillMaxWidth()
            .testTag("crew_driver_name")
    )
}

@Composable
private fun ScanCrew(camera: @Composable ((String) -> Unit) -> Unit, onCrew: (FriendCardCode.Scan.Crew) -> Unit) {
    val haptics = LocalHapticFeedback.current
    var message by remember { mutableStateOf<String?>(null) }
    var found by remember { mutableStateOf(false) }
    Surface(shape = kudariShape(12.dp), color = GaragePanel, border = BorderStroke(1.dp, GarageLine)) {
        Box(
            Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .aspectRatio(1f)
        ) {
            camera { text ->
                if (!found) {
                    when (val scan = FriendCardCode.decode(text)) {
                        is FriendCardCode.Scan.Crew -> {
                            found = true
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onCrew(scan)
                        }
                        FriendCardCode.Scan.NotACard -> message = "That isn't a Kudari crew code."
                        FriendCardCode.Scan.NeedsUpdate -> message = "That code is from a newer Kudari. Update Kudari to scan it."
                        else -> message = "That code is for swapping car cards. Scan it under Swap cards."
                    }
                }
            }
        }
    }
    Text(
        message ?: "Point the camera at the crew code on your friend's phone. They find it under Garage, Crews.",
        color = GarageText,
        textAlign = TextAlign.Center,
        modifier = Modifier.testTag("crew_scan_message")
    )
}

/** Joins the crew in [scan], then links to the phone that showed it, so that one has this driver on its list too. */
@Composable
private fun JoinCrew(
    repo: GarageRepository,
    scan: FriendCardCode.Scan.Crew,
    activeCar: GarageCarEntity?,
    onChanged: () -> Unit,
    nearby: NearbySwap,
    onOpen: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val state by nearby.swap.state.collectAsStateWithLifecycle()
    val wasIn = remember { repo.crews.crew(scan.crew.id) != null }
    var joined by remember { mutableStateOf(wasIn) }
    var joining by remember { mutableStateOf(false) }
    var driver by remember { mutableStateOf(repo.store.driverName) }
    val host = scan.crew.members.firstOrNull { it.id == scan.from }?.name.orEmpty()
    val their = if (host.isEmpty()) "your friend's" else "$host's"
    val they = host.ifEmpty { "your friend" }

    fun join() {
        joining = true
        scope.launch {
            val crew = repo.crews.join(scan, repo.crewDriver())
            onChanged()
            joining = false
            if (crew == null) return@launch
            joined = true
            scan.link?.let { link ->
                nearby.whenAllowed {
                    nearby.swap.join(link) { nearby.card(activeCar) + FriendCardCode.encodeCrew(crew.crew, crew.me) }
                }
            }
        }
    }
    // Scanning a crew this driver is already in brings both lists up to date.
    LaunchedEffect(Unit) { if (wasIn) join() }

    CrewBadge(scan.crew, 72.dp)
    CrewName(scan.crew.name, 24)
    if (!joined) {
        Text(
            drivers(scan.crew.members.size) + if (scan.crew.members.isEmpty()) "" else ": " + names(scan.crew.members),
            color = GarageMuted,
            textAlign = TextAlign.Center
        )
        if (!repo.crews.canJoin(scan.crew)) {
            Text("This crew is full. A crew has up to ${Crew.MAX_MEMBERS} drivers.", color = GarageText, textAlign = TextAlign.Center, modifier = Modifier.testTag("crew_full"))
            return
        }
        DriverNameField(driver) { driver = it }
        MainButton("Join crew", "crew_join", enabled = !joining && FriendCard.cleanDriver(driver).isNotEmpty()) {
            repo.store.driverName = driver
            join()
        }
        Text(
            "Everyone in the crew can see this name." +
                if (activeCar == null || scan.link == null) "" else " Joining also swaps car cards: $they gets your ${activeCar.name}, and you get theirs.",
            color = GarageMuted,
            textAlign = TextAlign.Center
        )
        return
    }

    Text(if (wasIn) "Your list is up to date" else "You're in", color = GarageText, fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.testTag("crew_joined"))
    val now = state
    when {
        now == CodeSwap.State.Looking || now == CodeSwap.State.Swapping -> {
            KeepScreenOn()
            Busy("Linking to $their phone")
            Text("Stay close, with Bluetooth and Wi-Fi on.", color = GarageMuted, textAlign = TextAlign.Center)
        }
        now is CodeSwap.State.Done -> Text(
            "${their.replaceFirstChar { it.uppercase(Locale.getDefault()) }} phone has you on the list." +
                if (now.card == null) "" else " Their car card is in your binder.",
            color = GarageText,
            textAlign = TextAlign.Center,
            modifier = Modifier.testTag("crew_linked")
        )
        !wasIn || scan.link == null || nearby.refused || now is CodeSwap.State.Stopped -> Text(
            "${they.replaceFirstChar { it.uppercase(Locale.getDefault()) }} can't see you on their list yet. Open the crew and let them scan your crew code.",
            color = GarageText,
            textAlign = TextAlign.Center,
            modifier = Modifier.testTag("crew_one_way")
        )
    }
    MainButton("Open crew", "crew_open", onClick = onOpen)
}

@Composable
private fun CrewDetail(
    repo: GarageRepository,
    joined: JoinedCrew,
    activeCar: GarageCarEntity?,
    progress: Map<String, GarageCarProgress>?,
    useMetric: Boolean,
    onChanged: () -> Unit,
    onInvite: () -> Unit,
    onLeave: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val cards by repo.binder.cards.collectAsStateWithLifecycle()
    LaunchedEffect(repo) { repo.binder.load() }
    val byCar = remember(cards) { cards.associateBy { Crew.carKey(it.card.id) } }
    var editing by remember { mutableStateOf(false) }
    var openId by remember { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf<CrewMember?>(null) }
    var leaving by remember { mutableStateOf(false) }

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
        CrewBadge(joined.crew)
        Text(drivers(joined.crew.members.size), color = GarageMuted, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        if (joined.others.isNotEmpty()) {
            TextButton(onClick = { editing = !editing }, modifier = Modifier.testTag("crew_edit")) {
                Text(if (editing) "Done" else "Edit", color = GarageAccent)
            }
        }
    }
    MainButton("Show crew code", "crew_invite", icon = true, onClick = onInvite)
    joined.crew.members.firstOrNull { it.id == joined.me }?.let { me ->
        CrewRow(
            name = me.name + " (you)",
            about = activeCar?.let { car -> carLine(car.name, progress?.get(car.id)?.level) } ?: "No car in your Garage yet",
            picture = activeCar?.let { rememberCarArt(repo.artFile(it.id), it.updatedAtMs) }?.image
        )
    }
    joined.others.sortedBy { it.name.lowercase(Locale.getDefault()) }.forEach { member ->
        val entry = byCar[member.carKey]
        CrewRow(
            name = member.name.ifEmpty { "Driver" },
            about = entry?.let { carLine(it.card.carName, it.card.level) } ?: "Swap cards to see their car",
            picture = entry?.let { memberPicture(repo, it) },
            modifier = if (entry == null) Modifier else Modifier.clickable { openId = entry.card.id },
            onRemove = if (editing) ({ removing = member }) else null
        )
    }
    if (joined.others.isEmpty()) {
        Text("Just you so far. Let a friend scan the crew code.", color = GarageMuted, textAlign = TextAlign.Center)
    }
    TextButton(onClick = { leaving = true }, modifier = Modifier.testTag("crew_leave")) { Text("Leave crew", color = GarageMuted) }

    cards.firstOrNull { it.card.id == openId }?.let { CardDetail(repo.binder, it, useMetric, onChanged, onDismiss = { openId = null }) }
    removing?.let { member ->
        Confirm(
            title = "Remove ${member.name.ifEmpty { "this driver" }}?",
            text = "This only changes your own list. They come back if you scan their crew code.",
            action = "Remove",
            onDismiss = { removing = null }
        ) {
            scope.launch {
                repo.crews.remove(joined.crew.id, member.id)
                onChanged()
            }
        }
    }
    if (leaving) {
        Confirm(
            title = "Leave ${joined.crew.name}?",
            text = "The crew goes off this phone. The others still see your name until they remove you. To come back, scan a crew code from someone in it.",
            action = "Leave",
            onDismiss = { leaving = false },
            onConfirm = onLeave
        )
    }
}

/** The code that lets a friend join. Theirs is the only scan needed: their phone links to this one and says who joined. */
@Composable
private fun CrewCode(
    joined: JoinedCrew,
    activeCar: GarageCarEntity?,
    progress: Map<String, GarageCarProgress>?,
    nearby: NearbySwap
) {
    val swap = nearby.swap
    val state by swap.state.collectAsStateWithLifecycle()
    val unavailable = nearby.refused || state == CodeSwap.State.Stopped(CodeSwap.Why.UNAVAILABLE)
    val here = remember { joined.crew.members.mapTo(HashSet()) { it.id } }
    val newcomers = joined.others.filter { it.id !in here }
    val lines by produceState<List<String>?>(null, joined, activeCar, progress) {
        value = nearby.card(activeCar) + FriendCardCode.encodeCrew(joined.crew, joined.me)
    }
    val hasLines = lines != null
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(state, unavailable, hasLines) {
        if (unavailable || !hasLines) return@LaunchedEffect
        when (state) {
            CodeSwap.State.Idle -> Unit
            // The other phone still needs the end of the swap. Then this one is ready for the next friend.
            is CodeSwap.State.Done, CodeSwap.State.Stopped(CodeSwap.Why.FAILED) -> delay(NEXT_FRIEND_MS)
            is CodeSwap.State.Stopped -> Unit
            else -> return@LaunchedEffect
        }
        lifecycle.withStarted { nearby.whenAllowed { swap.host { lines.orEmpty() } } }
    }
    val link = (state as? CodeSwap.State.Showing)?.code
    LaunchedEffect(link, lines) { lines?.let(swap::useCard) }
    val code = remember(joined, link, unavailable) {
        if (link == null && !unavailable) return@remember null
        qrCodes(listOf(FriendCardCode.encodeCrew(joined.crew, joined.me, link, FriendCardCode.MAX_CREW_QR_BYTES))).first()
    }

    BrightScreen()
    HoldRotation()
    CrewName(joined.crew.name, 24)
    if (newcomers.isNotEmpty()) {
        Text("Joined: ${names(newcomers)}", color = GarageAccent, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.testTag("crew_newcomers"))
    }
    if (state == CodeSwap.State.Swapping || state is CodeSwap.State.Done) {
        Busy(if (state == CodeSwap.State.Swapping) "Linking to your friend's phone" else "Getting ready for the next friend")
        return
    }
    QrCodeView(
        code,
        Modifier
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .testTag("crew_qr"),
        description = "QR code to join ${joined.crew.name}"
    )
    if (joined.crew.isFull) {
        Text("This crew is full, so only drivers already in it can use the code.", color = GarageText, textAlign = TextAlign.Center)
    } else {
        Text("Your friend scans this under Garage, Crews, Scan a crew code.", color = GarageText, textAlign = TextAlign.Center)
    }
    when {
        nearby.refused -> NearbyRefused()
        unavailable -> {
            Text(why(CodeSwap.Why.UNAVAILABLE), color = GarageText, textAlign = TextAlign.Center)
            TextButton(onClick = swap::stop, modifier = Modifier.testTag("crew_link_again")) { Text("Try again", color = GarageAccent) }
        }
        else -> Text(
            "Stay close, with Bluetooth and Wi-Fi on. Your phones also swap car cards" + if (activeCar == null) "." else ": they get your ${activeCar.name}.",
            color = GarageMuted,
            textAlign = TextAlign.Center
        )
    }
    if (unavailable) {
        Text("They can still join with this code. To get them on your list, scan the crew code on their phone after.", color = GarageMuted, textAlign = TextAlign.Center)
    }
    Text(
        "Anyone who scans this can join and sees the names of everyone in the crew. It never has your location.",
        color = GarageMuted,
        fontSize = 13.sp,
        textAlign = TextAlign.Center
    )
}

private const val NEXT_FRIEND_MS = 3_000L

private fun crewColor(rgb: Int) = Color(0xFF000000 or rgb.toLong())

private fun drivers(count: Int) = if (count == 1) "1 driver" else "$count drivers"

private fun names(members: List<CrewMember>) = members.joinToString(", ") { it.name.ifEmpty { "Driver" } }

private fun carLine(name: String, level: Int?) = if (level == null) name else "$name, level $level"

@Composable
private fun memberPicture(repo: GarageRepository, entry: BinderCard): ImageBitmap? =
    // A card with a photo of the real car has no car picture in front of it.
    rememberFriendArt(repo.binder, entry)?.image ?: rememberFriendScene(repo.binder, entry)

/** The first letters of the crew's name on its color. */
@Composable
internal fun CrewBadge(crew: Crew, size: Dp = 48.dp) {
    val color = crewColor(crew.color)
    val letters = crew.name.split(' ').filter { it.isNotBlank() }.take(2)
        .joinToString("") { String(Character.toChars(it.codePointAt(0))) }.uppercase(Locale.getDefault())
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size)
            .clip(kudariShape(12.dp))
            .background(color)
            .clearAndSetSemantics {}
    ) {
        Text(
            letters,
            color = if (color.luminance() > 0.2f) Color(0xFF09090B) else Color.White,
            fontFamily = GarageFont,
            fontWeight = FontWeight.ExtraBold,
            fontStyle = GarageSlant,
            fontSize = (size.value * 0.42f).sp,
            maxLines = 1
        )
    }
}

@Composable
private fun CrewName(name: String, size: Int = 18) {
    Text(
        garageCase(name),
        color = GarageText,
        fontFamily = GarageFont,
        fontWeight = FontWeight.ExtraBold,
        fontStyle = GarageSlant,
        fontSize = size.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun CrewPanel(modifier: Modifier = Modifier, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(kudariShape(12.dp))
            .background(GaragePanel)
            .border(1.dp, GarageLine, kudariShape(12.dp))
            .then(modifier)
            .padding(12.dp),
        content = content
    )
}

@Composable
private fun CrewRow(name: String, about: String, picture: ImageBitmap?, modifier: Modifier = Modifier, onRemove: (() -> Unit)? = null) {
    CrewPanel(modifier.testTag("crew_member")) {
        Box(Modifier.size(width = 72.dp, height = 44.dp), contentAlignment = Alignment.Center) {
            if (picture != null) {
                Image(picture, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            } else {
                Text(name.take(1).uppercase(Locale.getDefault()), color = GarageMuted, fontWeight = FontWeight.Bold, fontSize = 20.sp)
            }
        }
        Column(Modifier.weight(1f)) {
            Text(name, color = GarageText, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(about, color = GarageMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onRemove != null) {
            IconButton(onClick = onRemove) { Icon(Icons.Rounded.Close, contentDescription = "Remove $name", tint = GarageMuted) }
        }
    }
}

@Composable
private fun MainButton(text: String, tag: String, enabled: Boolean = true, icon: Boolean = false, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(containerColor = GarageAccent, contentColor = GarageOnAccent),
        shape = kudariShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag)
    ) {
        if (icon) Icon(Icons.Rounded.QrCode2, contentDescription = null)
        Text(text, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = if (icon) 8.dp else 0.dp))
    }
}

@Composable
private fun SecondButton(text: String, tag: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        shape = kudariShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag)
    ) { Text(text, color = GarageText) }
}

@Composable
private fun Confirm(title: String, text: String, action: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = kudariShape(12.dp),
        title = { Text(title, fontWeight = FontWeight.SemiBold) },
        text = { Text(text) },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    onConfirm()
                },
                modifier = Modifier.testTag("crew_confirm")
            ) { Text(action) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

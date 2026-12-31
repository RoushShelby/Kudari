package com.kudari.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.withStarted
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
import com.kudari.app.data.garage.BinderCard
import com.kudari.app.data.garage.CarCardStyle
import com.kudari.app.data.garage.CodeSwap
import com.kudari.app.data.garage.FriendBinder
import com.kudari.app.data.garage.FriendCard
import com.kudari.app.data.garage.FriendCardCode
import com.kudari.app.data.garage.FriendCardReceiver
import com.kudari.app.data.garage.GarageCarEntity
import com.kudari.app.data.garage.GarageCarProgress
import com.kudari.app.data.garage.GaragePreset
import com.kudari.app.data.garage.GarageRepository
import com.kudari.app.data.garage.GarageXp
import com.kudari.app.data.garage.SocialHandle
import com.kudari.app.data.garage.SocialPlatform
import com.kudari.app.ui.components.HoldRotation
import com.kudari.app.ui.theme.kudariShape
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** How long each code of an own picture stays up. Slower phones catch what they miss next round. */
private const val CODE_MS = 130L

/** The picture on a friend's card: a preset every Kudari has, or the one that came with the card. */
@Composable
internal fun rememberFriendArt(binder: FriendBinder, entry: BinderCard): CarArt? {
    val preset = GaragePreset.fromKey(entry.card.presetKey)
    if (preset != null) return rememberPresetArt(preset)
    val file = binder.pictureFile(entry.card) ?: return null
    return rememberCarArt(file, entry.updatedAtMs)
}

/** The friend's own background, or null when the card has a built-in scene. */
@Composable
internal fun rememberFriendScene(binder: FriendBinder, entry: BinderCard): ImageBitmap? {
    val file = binder.sceneFile(entry.card)
    val scene by produceState<ImageBitmap?>(null, file?.path, entry.updatedAtMs) {
        value = file?.let { withContext(Dispatchers.IO) { BitmapFactory.decodeFile(it.path)?.asImageBitmap() } }
    }
    return scene
}

/** The Garage's friends part: swap cards in person, and the latest cards in the binder. */
@Composable
internal fun FriendsSection(
    repo: GarageRepository,
    cars: List<GarageCarEntity>,
    activeCar: GarageCarEntity?,
    progress: Map<String, GarageCarProgress>?,
    useMetric: Boolean,
    onChanged: () -> Unit
) {
    val binder = repo.binder
    val cards by binder.cards.collectAsStateWithLifecycle()
    var swapping by remember { mutableStateOf(false) }
    var binderOpen by remember { mutableStateOf(false) }
    var openId by remember { mutableStateOf<String?>(null) }
    var crewsOpen by remember { mutableStateOf(false) }
    var crewScan by remember { mutableStateOf<FriendCardCode.Scan.Crew?>(null) }
    LaunchedEffect(binder) { binder.load() }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Friends", color = GarageMuted, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        TextButton(onClick = { crewsOpen = true }, modifier = Modifier.testTag("friends_open_crews")) {
            Text("Crews", color = GarageAccent)
        }
        if (cards.isNotEmpty()) {
            TextButton(onClick = { binderOpen = true }, modifier = Modifier.testTag("friends_open_binder")) {
                Text(if (cards.size == 1) "Binder: 1 card" else "Binder: ${cards.size} cards", color = GarageAccent)
            }
        }
    }
    if (cards.isEmpty()) {
        Text(
            "Meet another Kudari driver? One scan swaps your car cards, or type in a friend code. They stay on your phone, in your binder.",
            color = GarageMuted
        )
    } else {
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            cards.take(6).forEach { entry ->
                FriendCardView(
                    card = entry.card,
                    art = rememberFriendArt(binder, entry),
                    scene = rememberFriendScene(binder, entry),
                    useMetric = useMetric,
                    modifier = Modifier
                        .width(150.dp)
                        .clickable { openId = entry.card.id }
                )
            }
        }
    }
    OutlinedButton(
        onClick = { swapping = true },
        shape = kudariShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("friends_swap")
    ) {
        Icon(Icons.Rounded.QrCode2, contentDescription = null, tint = GarageText)
        Text("Swap cards", color = GarageText, modifier = Modifier.padding(start = 8.dp))
    }

    if (binderOpen) {
        FullScreen(title = "Binder", onDismiss = { binderOpen = false }) {
            BinderGrid(binder, cards, useMetric, onOpen = { openId = it })
        }
    }
    cards.firstOrNull { it.card.id == openId }?.let { entry ->
        CardDetail(binder, entry, useMetric, onChanged = onChanged, onDismiss = { openId = null })
    }
    if (swapping) {
        SwapCards(
            repo = repo,
            cars = cars,
            activeCar = activeCar,
            progress = progress,
            useMetric = useMetric,
            onChanged = onChanged,
            onCrew = {
                swapping = false
                crewScan = it
                crewsOpen = true
            },
            onDismiss = { swapping = false }
        )
    }
    if (crewsOpen) {
        Crews(
            repo = repo,
            cars = cars,
            activeCar = activeCar,
            progress = progress,
            useMetric = useMetric,
            onChanged = onChanged,
            onDismiss = {
                crewsOpen = false
                crewScan = null
            },
            scanned = crewScan
        )
    }
}

@Composable
internal fun FullScreen(title: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(color = GarageInk, modifier = Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = GarageText)
                    }
                    Text(
                        garageCase(title),
                        color = GarageText,
                        fontFamily = GarageFont,
                        fontWeight = FontWeight.ExtraBold,
                        fontStyle = GarageSlant,
                        fontSize = 24.sp
                    )
                }
                content()
            }
        }
    }
}

private enum class BinderOrder(val label: String) { NEWEST("Newest"), RAREST("Rarest") }

@Composable
internal fun BinderGrid(binder: FriendBinder, cards: List<BinderCard>, useMetric: Boolean, onOpen: (String) -> Unit) {
    var order by remember { mutableStateOf(BinderOrder.NEWEST) }
    val sorted = remember(cards, order) {
        if (order == BinderOrder.RAREST) cards.sortedByDescending { it.card.xp } else cards
    }
    Column {
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BinderOrder.entries.forEach { o ->
                GarageChip(o.label, o == order, "binder_order_${o.name.lowercase()}") { order = o }
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(150.dp),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.testTag("friends_binder")
        ) {
            items(sorted, key = { it.card.id }) { entry ->
                FriendCardView(
                    card = entry.card,
                    art = rememberFriendArt(binder, entry),
                    scene = rememberFriendScene(binder, entry),
                    useMetric = useMetric,
                    modifier = Modifier.clickable { onOpen(entry.card.id) }
                )
            }
        }
    }
}

@Composable
internal fun CardDetail(
    binder: FriendBinder,
    entry: BinderCard,
    useMetric: Boolean,
    onChanged: () -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val tilt = rememberCardTilt()
    var removing by remember { mutableStateOf(false) }
    val days = remember { DateFormat.getDateInstance(DateFormat.MEDIUM) }
    FullScreen(title = entry.card.driver.ifEmpty { "Friend's card" }, onDismiss = onDismiss) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp)
        ) {
            FriendCardView(
                card = entry.card,
                art = rememberFriendArt(binder, entry),
                scene = rememberFriendScene(binder, entry),
                useMetric = useMetric,
                tilt = { tilt.value },
                modifier = Modifier.widthIn(max = 380.dp)
            )
            Text("Card from ${days.format(Date(entry.updatedAtMs))}. First swapped ${days.format(Date(entry.metAtMs))}.", color = GarageMuted)
            entry.card.social?.let { social ->
                val context = LocalContext.current
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${social.platform.label} ${social.text}", color = GarageText, modifier = Modifier.weight(1f, fill = false))
                    // Copied, never opened: the handle came from someone else's code.
                    TextButton(
                        onClick = {
                            context.getSystemService(ClipboardManager::class.java)
                                ?.setPrimaryClip(ClipData.newPlainText("Handle", social.handle))
                        },
                        modifier = Modifier.testTag("friends_copy_handle")
                    ) { Text("Copy", color = GarageAccent) }
                }
            }
            Text("Swap again to see how far the car has come.", color = GarageMuted, textAlign = TextAlign.Center)
            TextButton(onClick = { removing = true }, modifier = Modifier.testTag("friends_remove_card")) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = GarageMuted)
                Text("Remove from binder", color = GarageMuted, modifier = Modifier.padding(start = 6.dp))
            }
        }
    }
    if (removing) {
        AlertDialog(
            onDismissRequest = { removing = false },
            shape = kudariShape(12.dp),
            title = { Text("Remove this card?", fontWeight = FontWeight.SemiBold) },
            text = { Text("You can get it back by scanning your friend's code again.") },
            confirmButton = {
                TextButton(onClick = {
                    removing = false
                    scope.launch {
                        binder.remove(entry.card.id)
                        onChanged()
                    }
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { removing = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun SwapCards(
    repo: GarageRepository,
    cars: List<GarageCarEntity>,
    activeCar: GarageCarEntity?,
    progress: Map<String, GarageCarProgress>?,
    useMetric: Boolean,
    onChanged: () -> Unit,
    onCrew: (FriendCardCode.Scan.Crew) -> Unit,
    onDismiss: () -> Unit
) {
    var way by remember { mutableStateOf(if (activeCar == null) SwapWay.SCAN else SwapWay.SHOW) }
    var showsResult by remember { mutableStateOf(false) }
    HoldRotation()
    FullScreen(title = if (showsResult) "Swapped" else "Swap cards", onDismiss = onDismiss) {
        // Under "My QR", a card that just came in would look like the one being shared.
        if (!showsResult) {
            Row(
                Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SwapWay.entries.forEach { w -> GarageChip(w.label, w == way, w.tag) { way = w } }
            }
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            when {
                way == SwapWay.SCAN -> ScanToSwap(
                    repo, cars, activeCar, progress, useMetric, onChanged,
                    onShowMine = { way = SwapWay.SHOW }, onResult = { showsResult = it }, onCrew = onCrew
                )
                way == SwapWay.CODE -> FriendCode(repo, cars, activeCar, progress, useMetric, onChanged, onResult = { showsResult = it })
                activeCar == null -> Text("Add a car to your Garage first, so there's a card to share.", color = GarageMuted)
                else -> MyCode(repo, cars, activeCar, progress, useMetric, onChanged, onResult = { showsResult = it })
            }
        }
    }
}

private enum class SwapWay(val label: String, val tag: String) {
    SHOW("My QR", "swap_show"),
    SCAN("Scan a friend", "swap_scan"),
    CODE("Friend code", "swap_code")
}

/** A QR code as its dark squares: [size] squares a side, [dark] row by row. */
internal class QrCode(val size: Int, val dark: BooleanArray)

/** Draws [texts] as QR codes that all have the same size, so they don't jump when shown in turn. */
internal fun qrCodes(texts: List<String>): List<QrCode> {
    val level = ErrorCorrectionLevel.M
    val version = texts.maxOf { Encoder.encode(it, level).version.versionNumber }
    return texts.map { text ->
        val matrix = Encoder.encode(text, level, mapOf(EncodeHintType.QR_VERSION to version)).matrix
        QrCode(matrix.width, BooleanArray(matrix.width * matrix.height) { matrix.get(it % matrix.width, it / matrix.width).toInt() == 1 })
    }
}

/** Always black on white with a clear edge, whatever the theme: cameras need that. */
@Composable
internal fun QrCodeView(code: QrCode?, modifier: Modifier = Modifier, description: String = "QR code to swap cards") {
    Canvas(
        modifier
            .aspectRatio(1f)
            .clip(kudariShape(12.dp))
            .background(Color.White)
            .semantics { contentDescription = description }
    ) {
        if (code == null) return@Canvas
        // Whole pixels per square keep the edges sharp.
        val square = (size.minDimension / (code.size + 2 * QUIET_SQUARES)).toInt().coerceAtLeast(1).toFloat()
        val edge = ((size.minDimension - square * code.size) / 2).toInt().toFloat()
        for (y in 0 until code.size) {
            var x = 0
            while (x < code.size) {
                if (!code.dark[y * code.size + x]) {
                    x++
                    continue
                }
                val from = x
                while (x < code.size && code.dark[y * code.size + x]) x++
                drawRect(Color.Black, Offset(edge + from * square, edge + y * square), Size((x - from) * square, square))
            }
        }
    }
}

private const val QUIET_SQUARES = 4

/**
 * One scan of this links both phones and swaps both cards. Where phones can't be linked, it shows
 * the card itself as QR codes, which only go one way.
 */
@Composable
internal fun MyCode(
    repo: GarageRepository,
    cars: List<GarageCarEntity>,
    activeCar: GarageCarEntity,
    progress: Map<String, GarageCarProgress>?,
    useMetric: Boolean,
    onChanged: () -> Unit,
    onResult: (Boolean) -> Unit = {},
    nearby: NearbySwap = rememberNearbySwap(repo, cars, progress, onChanged)
) {
    val swap = nearby.swap
    val state by swap.state.collectAsStateWithLifecycle()
    var oneWay by remember { mutableStateOf(false) }
    val linking = !oneWay && !nearby.refused && state != CodeSwap.State.Stopped(CodeSwap.Why.UNAVAILABLE)
    var carId by remember { mutableStateOf(activeCar.id) }
    val car = cars.firstOrNull { it.id == carId } ?: activeCar
    var driver by remember { mutableStateOf(repo.store.driverName) }
    var platform by remember { mutableStateOf(repo.store.social?.platform ?: SocialPlatform.INSTAGRAM) }
    var handle by remember { mutableStateOf(repo.store.social?.handle.orEmpty()) }
    val social = SocialHandle.typed(platform, handle)
    fun saveSocial() {
        repo.store.social = SocialHandle.typed(platform, handle)
        onChanged()
    }
    var sharesPhoto by remember(car.id) { mutableStateOf(repo.sendsPhoto(car)) }
    val codes by produceState<List<QrCode>?>(null, car, driver, social, progress, sharesPhoto, linking) {
        if (progress == null || linking) return@produceState
        delay(250) // Waits for a pause in typing.
        value = withContext(Dispatchers.Default) {
            qrCodes(repo.cardCodes(car, progress[car.id] ?: GarageXp.EMPTY))
        }
    }
    var card by remember { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(car, driver, social, progress, sharesPhoto) {
        if (card != null) delay(250)
        card = nearby.card(car)
    }
    // A code that ran out is replaced for as long as this is on screen.
    val needsCode = when (val now = state) {
        CodeSwap.State.Idle -> true
        is CodeSwap.State.Stopped -> now.why == CodeSwap.Why.EXPIRED || now.why == CodeSwap.Why.TOO_MANY_WRONG
        else -> false
    }
    val hasCard = card != null
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(linking, needsCode, hasCard) {
        if (!linking || !needsCode || !hasCard) return@LaunchedEffect
        lifecycle.withStarted { nearby.whenAllowed { swap.host { card.orEmpty() } } }
    }
    val linkCode = (state as? CodeSwap.State.Showing)?.code
    // The card may have changed while the code was being made.
    LaunchedEffect(linkCode, card) { card?.let(swap::useCard) }
    val linkQr = remember(linkCode) { linkCode?.let { qrCodes(listOf(FriendCardCode.encodeLink(it))).first() } }
    var showing by remember { mutableIntStateOf(0) }
    LaunchedEffect(codes) {
        showing = 0
        val pieces = (codes?.size ?: 0) - 1
        if (pieces < 1) return@LaunchedEffect
        while (true) {
            for (i in FriendCardCode.playOrder(pieces)) {
                showing = i
                delay(CODE_MS)
            }
        }
    }

    BrightScreen()
    when (val now = state) {
        CodeSwap.State.Swapping -> {
            Busy("Swapping cards")
            return
        }
        is CodeSwap.State.Done -> {
            SwapDone(repo, now, useMetric, sent = car.name, onResult = onResult)
            SwapAgain(shareAgain(car)) { swap.stop() }
            return
        }
        CodeSwap.State.Stopped(CodeSwap.Why.FAILED) -> {
            Text(why(CodeSwap.Why.FAILED), color = GarageText, textAlign = TextAlign.Center)
            SwapAgain("Show a new code") { swap.stop() }
            return
        }
        else -> Unit
    }
    if (cars.size > 1) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            cars.forEach { c -> GarageChip(c.name, c.id == car.id, "swap_car_${c.id}") { carId = c.id } }
        }
    }
    QrCodeView(
        if (linking) linkQr else codes?.let { it.getOrNull(showing) ?: it.first() },
        Modifier
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .testTag("swap_qr")
    )
    Text(
        if (linking) "One scan swaps both cards: your friend gets your ${car.name}, and you get theirs. On your friend's phone: Garage, Swap cards, Scan a friend."
        else "This code only sends your ${car.name}. Scan your friend's code after to get theirs.",
        color = GarageText,
        textAlign = TextAlign.Center
    )
    if (linking) {
        Text(
            "Stay close, with Bluetooth and Wi-Fi on. Your friend's card is the car picked in their Garage.",
            color = GarageMuted,
            textAlign = TextAlign.Center
        )
    } else if (nearby.refused) {
        NearbyRefused()
    } else if (!oneWay) {
        Text(why(CodeSwap.Why.UNAVAILABLE), color = GarageText, textAlign = TextAlign.Center)
    }
    TextButton(
        onClick = {
            if (linking) {
                oneWay = true
                swap.stop()
            } else {
                oneWay = false
                swap.stop()
                if (nearby.refused) nearby.whenAllowed {}
            }
        },
        modifier = Modifier.testTag("swap_one_way")
    ) { Text(if (linking) "Phones won't link? Only send my card" else "Link both phones", color = GarageAccent) }
    if (!linking && (codes?.size ?: 0) > 1) {
        Text(
            "The code keeps changing because it's sending your own ${ownPictures(car, repo.store.carCardStyle, sharesPhoto)}. Your friend holds their camera on it for a few seconds.",
            color = GarageMuted,
            textAlign = TextAlign.Center
        )
    }
    if (car.photoFirst) {
        SharePhotoSwitch(sharesPhoto) {
            sharesPhoto = it
            repo.setSendsPhoto(car.id, it)
        }
    }
    OutlinedTextField(
        value = driver,
        onValueChange = {
            driver = it.take(FriendCard.MAX_DRIVER)
            repo.store.driverName = driver
            onChanged()
        },
        singleLine = true,
        label = { Text("Name on your card") },
        placeholder = { Text("Optional") },
        modifier = Modifier
            .fillMaxWidth()
            .testTag("swap_driver_name")
    )
    Text("Social media (optional)", color = GarageMuted, fontWeight = FontWeight.SemiBold, modifier = Modifier.fillMaxWidth())
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        SocialPlatform.entries.forEach { p ->
            GarageChip(p.label, p == platform, "swap_social_${p.name.lowercase()}") {
                platform = p
                saveSocial()
            }
        }
    }
    val badHandle = handle.isNotBlank() && social == null
    OutlinedTextField(
        value = handle,
        onValueChange = {
            handle = it.take(120)
            saveSocial()
        },
        singleLine = true,
        isError = badHandle,
        label = { Text("${platform.label} handle") },
        placeholder = { Text("Leave empty to share none") },
        supportingText = {
            Text(
                if (badHandle) "Use letters, numbers, dots, dashes and underscores, up to ${SocialHandle.MAX_HANDLE}."
                else "Anyone who scans your card can see this."
            )
        },
        modifier = Modifier
            .fillMaxWidth()
            .testTag("swap_social_handle")
    )
    Text(
        "Your card has the car, its level and stats, and what you type here" +
            when {
                sharesPhoto -> ", with a copy of your real photo. "
                repo.store.carCardStyle.sendsOwnScene(car) -> ", with a copy of your own background. "
                else -> ". "
            } +
            "It never has your location, routes or Google account.",
        color = GarageMuted,
        fontSize = 13.sp,
        textAlign = TextAlign.Center
    )
}

/** Always the driver's own car: cards in the binder can't be shared. */
internal fun shareAgain(car: GarageCarEntity?): String = if (car == null) "Swap again" else "Share my ${car.name} again"

@Composable
internal fun SwapAgain(text: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(containerColor = GarageAccent, contentColor = GarageOnAccent),
        shape = kudariShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("swap_again")
    ) { Text(text, fontWeight = FontWeight.Bold) }
}

/** What the changing code sends, in words. */
private fun ownPictures(car: GarageCarEntity, style: CarCardStyle, sharesPhoto: Boolean): String = when {
    sharesPhoto -> "car photo"
    !style.sendsOwnScene(car) -> "car picture"
    car.presetKey.isEmpty() -> "car picture and background"
    else -> "background"
}

/** Scans a friend's code. When it links the phones, the friend gets the card of [activeCar]. */
@Composable
internal fun ScanToSwap(
    repo: GarageRepository,
    cars: List<GarageCarEntity>,
    activeCar: GarageCarEntity?,
    progress: Map<String, GarageCarProgress>?,
    useMetric: Boolean,
    onChanged: () -> Unit,
    onShowMine: () -> Unit,
    onResult: (Boolean) -> Unit = {},
    onCrew: (FriendCardCode.Scan.Crew) -> Unit = {},
    nearby: NearbySwap = rememberNearbySwap(repo, cars, progress, onChanged),
    camera: @Composable ((String) -> Unit) -> Unit = { CardCamera(onCode = it, modifier = Modifier.fillMaxSize()) }
) {
    val swap = nearby.swap
    val state by swap.state.collectAsStateWithLifecycle()
    when (val now = state) {
        is CodeSwap.State.Done -> {
            SwapDone(repo, now, useMetric, sent = activeCar?.name, onResult = onResult)
            SwapAgain("Scan another") { swap.stop() }
        }
        is CodeSwap.State.Stopped -> {
            Text(why(now.why), color = GarageText, textAlign = TextAlign.Center, modifier = Modifier.testTag("swap_link_problem"))
            Text(
                "Still not linking? Your friend can tap \"Only send my card\" under their code.",
                color = GarageMuted,
                textAlign = TextAlign.Center
            )
            SwapAgain("Scan again") { swap.stop() }
        }
        CodeSwap.State.Idle -> {
            if (activeCar != null) Text("Your friend gets your ${activeCar.name}.", color = GarageText, textAlign = TextAlign.Center)
            if (nearby.refused) NearbyRefused()
            // Started over once linking is allowed, or the code seen before would be ignored.
            key(nearby.allowedLater) {
                ScanFriend(
                    binder = repo.binder,
                    cars = cars,
                    useMetric = useMetric,
                    onChanged = onChanged,
                    onShowMine = onShowMine,
                    onLink = { code -> nearby.whenAllowed { swap.join(code) { nearby.card(activeCar) } } },
                    onCrew = onCrew,
                    camera = camera
                )
            }
        }
        else -> {
            KeepScreenOn()
            Busy(if (now == CodeSwap.State.Swapping) "Swapping cards" else "Linking to your friend's phone")
            OutlinedButton(
                onClick = swap::stop,
                shape = kudariShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) { Text("Cancel", color = GarageText) }
        }
    }
}

/** [camera] calls back with the text of every code it sees, and [onLink] with a code that links the phones. */
@Composable
internal fun ScanFriend(
    binder: FriendBinder,
    cars: List<GarageCarEntity>,
    useMetric: Boolean,
    onChanged: () -> Unit,
    onShowMine: () -> Unit,
    onLink: (String) -> Unit = {},
    onCrew: (FriendCardCode.Scan.Crew) -> Unit = {},
    camera: @Composable ((String) -> Unit) -> Unit = { CardCamera(onCode = it, modifier = Modifier.fillMaxSize()) }
) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val cards by binder.cards.collectAsStateWithLifecycle()
    var round by remember { mutableIntStateOf(0) }
    val receiver = remember(round) { FriendCardReceiver(binder::hasPicture, binder::hasScene) }
    var state by remember(round) { mutableStateOf<FriendCardReceiver.State?>(null) }
    var finished by remember(round) { mutableStateOf(false) }
    var message by remember(round) { mutableStateOf<String?>(null) }
    // The camera sees the same code many times a second.
    var linked by remember { mutableStateOf<String?>(null) }
    val tilt = rememberCardTilt()

    fun onCode(text: String) {
        if (finished) return
        val scan = FriendCardCode.decode(text)
        if (scan is FriendCardCode.Scan.Link) {
            if (scan.code != linked) {
                linked = scan.code
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                onLink(scan.code)
            }
            return
        }
        if (scan is FriendCardCode.Scan.Crew) {
            finished = true
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            onCrew(scan)
            return
        }
        message = when {
            scan is FriendCardCode.Scan.NotACard -> "That isn't a Kudari card."
            scan is FriendCardCode.Scan.NeedsUpdate -> "That card is from a newer Kudari. Update Kudari to scan it."
            scan is FriendCardCode.Scan.Card && cars.any { it.id == scan.card.id } -> "That's your own card."
            else -> null
        }
        if (message != null) return
        val before = state?.card
        val now = receiver.accept(scan) ?: return
        state = now
        finished = now.done
        if (now.done) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        // The card is kept as soon as it is read, even if its picture never finishes.
        if (now.card != before || now.done) {
            scope.launch {
                if (now.card != before) binder.add(text)
                now.picture?.let { binder.savePicture(now.card, it) }
                now.scene?.let { binder.saveScene(now.card, it) }
                onChanged()
            }
        }
    }

    val entry = cards.firstOrNull { it.card.id == state?.card?.id }
    if (finished && entry != null) {
        FriendCardView(
            card = entry.card,
            art = rememberFriendArt(binder, entry),
            scene = rememberFriendScene(binder, entry),
            useMetric = useMetric,
            tilt = { tilt.value },
            modifier = Modifier
                .widthIn(max = 340.dp)
                .testTag("swap_new_card")
        )
        Text("It's in your binder. Now let your friend scan yours.", color = GarageText, textAlign = TextAlign.Center)
        Button(
            onClick = onShowMine,
            colors = ButtonDefaults.buttonColors(containerColor = GarageAccent, contentColor = GarageOnAccent),
            shape = kudariShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("swap_show_mine")
        ) { Text("Show my QR code", fontWeight = FontWeight.Bold) }
        OutlinedButton(
            onClick = { round++ },
            shape = kudariShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("swap_scan_another")
        ) { Text("Scan another", color = GarageText) }
        return
    }

    Surface(shape = kudariShape(12.dp), color = GaragePanel, border = BorderStroke(1.dp, GarageLine)) {
        Box(
            Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .aspectRatio(1f)
        ) {
            camera(::onCode)
        }
    }
    val current = state
    if (current == null) {
        Text(
            message ?: "Point the camera at the code on your friend's phone.",
            color = GarageText,
            textAlign = TextAlign.Center
        )
    } else {
        val who = current.card.driver.ifEmpty { "Your friend" }
        Text(
            message ?: "$who's ${current.card.carName} is in your binder. Hold still while its picture comes over.",
            color = GarageText,
            textAlign = TextAlign.Center
        )
        LinearProgressIndicator(
            progress = { current.have.toFloat() / current.total.coerceAtLeast(1) },
            color = GarageAccent,
            trackColor = GarageLine,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("swap_picture_progress")
        )
        Text("${current.have} of ${current.total}", color = GarageMuted)
    }
    Spacer(Modifier.height(4.dp))
}

package com.kudari.app.ui.screens

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kudari.app.data.garage.CodeSwap
import com.kudari.app.data.garage.GarageCarEntity
import com.kudari.app.data.garage.GarageCarProgress
import com.kudari.app.data.garage.GarageRepository
import com.kudari.app.data.garage.GarageXp
import com.kudari.app.data.garage.NearbySwapLink
import com.kudari.app.data.garage.SwapCode
import com.kudari.app.data.garage.SwapLink
import com.kudari.app.ui.theme.kudariShape
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import java.util.Locale

/** Swapping cards with a phone nearby, for as long as the screen that made it is open. */
internal class NearbySwap(
    val swap: CodeSwap,
    private val missing: () -> List<String>,
    private val cardOf: suspend (GarageCarEntity) -> List<String>
) {
    /** The driver didn't allow finding nearby phones. */
    var refused by mutableStateOf(false)
        private set
    private var afterAllowed: (() -> Unit)? = null
    internal var ask: (List<String>) -> Unit = {}

    /** Does [action] once Android lets Kudari find phones, asking the driver first if needed. */
    fun whenAllowed(action: () -> Unit) {
        val missing = missing()
        if (missing.isEmpty()) {
            refused = false
            action()
        } else {
            afterAllowed = action
            ask(missing)
        }
    }

    /** Goes up when the driver allowed it after all, in Android's settings. */
    var allowedLater by mutableIntStateOf(0)
        private set

    /** Back in the app, maybe from Android's settings. */
    internal fun onReturn() {
        if (!refused || missing().isNotEmpty()) return
        refused = false
        allowedLater++
    }

    internal fun onAnswer() {
        refused = missing().isNotEmpty()
        val action = afterAllowed
        afterAllowed = null
        if (!refused) action?.invoke()
    }

    /** What a linked phone gets: [car]'s card with sharp pictures, or nothing without a car. */
    suspend fun card(car: GarageCarEntity?): List<String> = car?.let { cardOf(it) }.orEmpty()
}

@Composable
internal fun rememberNearbySwap(
    repo: GarageRepository,
    cars: List<GarageCarEntity>,
    progress: Map<String, GarageCarProgress>?,
    onChanged: () -> Unit,
    newLink: (() -> SwapLink)? = null,
    permissions: List<String> = remember { NearbySwapLink.permissions() }
): NearbySwap {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latestOnChanged by rememberUpdatedState(onChanged)
    val latestCars by rememberUpdatedState(cars)
    val latestProgress by rememberUpdatedState(progress)
    val nearby = remember {
        NearbySwap(
            swap = CodeSwap(
                link = newLink?.invoke() ?: NearbySwapLink(context),
                scope = scope,
                keep = { codes ->
                    repo.crews.mergeAll(codes)
                    repo.binder.addWhole(codes, latestCars.mapTo(HashSet()) { it.id }).also { latestOnChanged() }
                }
            ),
            missing = {
                permissions.filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }
            },
            cardOf = { car ->
                // A card made before the drives are counted would say level 1.
                val counted = snapshotFlow { latestProgress }.filterNotNull().first()
                repo.cardCodes(car, counted[car.id] ?: GarageXp.EMPTY, sharp = true)
            }
        )
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { nearby.onAnswer() }
    nearby.ask = { launcher.launch(it.toTypedArray()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { nearby.onReturn() }
    DisposableEffect(nearby) { onDispose { nearby.swap.stop() } }
    return nearby
}

/** Shown when [NearbySwap.refused], with the way to change it. */
@Composable
internal fun NearbyRefused() {
    val context = LocalContext.current
    Text(
        "Android didn't allow finding nearby phones, so the two phones can't be linked. You can allow it in Kudari's settings, under Permissions.",
        color = GarageText,
        textAlign = TextAlign.Center
    )
    OutlinedButton(
        onClick = {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            )
        },
        shape = kudariShape(12.dp)
    ) { Text("Open settings", color = GarageText) }
}

/** Adding a friend next to you by reading out a code. It works for as long as this is open. */
@Composable
internal fun FriendCode(
    repo: GarageRepository,
    cars: List<GarageCarEntity>,
    activeCar: GarageCarEntity?,
    progress: Map<String, GarageCarProgress>?,
    useMetric: Boolean,
    onChanged: () -> Unit,
    onResult: (Boolean) -> Unit = {},
    newLink: (() -> SwapLink)? = null,
    permissions: List<String> = remember { NearbySwapLink.permissions() }
) {
    val nearby = rememberNearbySwap(repo, cars, progress, onChanged, newLink, permissions)
    val swap = nearby.swap
    val state by swap.state.collectAsStateWithLifecycle()
    var typed by remember { mutableStateOf("") }
    // When each shown code runs out. A try that fails halfway doesn't give the code more time.
    val ends = remember { HashMap<String, Long>() }
    // A card made before the drives are counted would say level 1.
    val ready = activeCar == null || progress != null
    suspend fun myCard() = nearby.card(activeCar)

    KeepScreenOn()

    when (val now = state) {
        CodeSwap.State.Preparing -> Busy("Making a code")
        CodeSwap.State.Looking -> Busy("Looking for your friend's phone")
        CodeSwap.State.Swapping -> Busy("Swapping cards")
        is CodeSwap.State.Showing -> ShownCode(
            code = now.code,
            endsAt = ends.getOrPut(now.code) { SystemClock.elapsedRealtime() + SwapCode.LIFETIME_MS }
        )
        is CodeSwap.State.Done -> {
            SwapDone(repo, now, useMetric, sent = activeCar?.name, onResult = onResult)
            SwapAgain(shareAgain(activeCar)) { swap.stop() }
        }
        CodeSwap.State.Idle, is CodeSwap.State.Stopped -> {
            if (nearby.refused) {
                NearbyRefused()
            } else if (now is CodeSwap.State.Stopped) {
                Text(why(now.why), color = GarageText, textAlign = TextAlign.Center, modifier = Modifier.testTag("friend_code_problem"))
            }
        }
    }

    when (state) {
        CodeSwap.State.Preparing, CodeSwap.State.Looking, CodeSwap.State.Swapping, is CodeSwap.State.Showing ->
            OutlinedButton(
                onClick = swap::stop,
                shape = kudariShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("friend_code_cancel")
            ) { Text("Cancel", color = GarageText) }
        is CodeSwap.State.Done -> Unit
        CodeSwap.State.Idle, is CodeSwap.State.Stopped -> {
            Text(
                "Next to a friend? One of you gets a code and the other types it in. Your cards are swapped straight between the phones, the same way as with a QR code." +
                    if (activeCar == null) "" else " You share your ${activeCar.name}.",
                color = GarageMuted,
                textAlign = TextAlign.Center
            )
            Button(
                onClick = { nearby.whenAllowed { swap.host(::myCard) } },
                enabled = activeCar != null && ready,
                colors = ButtonDefaults.buttonColors(containerColor = GarageAccent, contentColor = GarageOnAccent),
                shape = kudariShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("friend_code_get")
            ) { Text("Get a code", fontWeight = FontWeight.Bold) }
            if (activeCar == null) {
                Text("Add a car to your Garage to get a code of your own.", color = GarageMuted, textAlign = TextAlign.Center)
            }
            OutlinedTextField(
                value = typed,
                onValueChange = { typed = it.uppercase(Locale.US).take(SwapCode.LENGTH + 2) },
                singleLine = true,
                label = { Text("Your friend's code") },
                placeholder = { Text("ABC-DEF") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("friend_code_field")
            )
            val code = SwapCode.typed(typed)
            OutlinedButton(
                onClick = {
                    if (code != null) nearby.whenAllowed {
                        typed = ""
                        swap.join(code, ::myCard)
                    }
                },
                enabled = code != null && ready,
                shape = kudariShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("friend_code_add")
            ) { Text("Add friend", color = if (code != null) GarageText else GarageMuted) }
            Text(
                "Uses Bluetooth and Wi-Fi between the two phones, not the internet. Turn both on, and Location too on older phones.",
                color = GarageMuted,
                fontSize = 13.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun ShownCode(code: String, endsAt: Long) {
    fun timeLeft() = (endsAt - SystemClock.elapsedRealtime()).coerceAtLeast(0)
    val left by produceState(timeLeft(), endsAt) {
        while (value > 0) {
            delay(500)
            value = timeLeft()
        }
    }
    Text(
        SwapCode.show(code),
        style = GarageNumber.copy(fontSize = 56.sp, lineHeight = 64.sp),
        color = GarageText,
        maxLines = 1,
        modifier = Modifier.testTag("friend_code_shown")
    )
    val seconds = (left + 999) / 1000
    Text(
        String.format(Locale.US, "Works once, for %d:%02d more", seconds / 60, seconds % 60),
        color = GarageAccent,
        fontWeight = FontWeight.SemiBold
    )
    Text(
        "Your friend types it in under Garage, Swap cards, Friend code. Keep this open and stay close.",
        color = GarageMuted,
        textAlign = TextAlign.Center
    )
}

/**
 * How a swap ended. The friend's card is large here, so the words make clear that it was received,
 * and that what was [sent] is the driver's own car. [onResult] says whether this is on screen.
 */
@Composable
internal fun SwapDone(repo: GarageRepository, done: CodeSwap.State.Done, useMetric: Boolean, sent: String?, onResult: (Boolean) -> Unit) {
    DisposableEffect(Unit) {
        onResult(true)
        onDispose { onResult(false) }
    }
    val cards by repo.binder.cards.collectAsStateWithLifecycle()
    val entry = cards.firstOrNull { it.card.id == done.card?.id }
    if (entry == null) {
        Text("Your ${sent ?: "card"} is in your friend's binder. They don't have a car to share yet.", color = GarageText, textAlign = TextAlign.Center)
        return
    }
    Text(
        if (entry.card.driver.isEmpty()) "You got your friend's card" else "You got ${entry.card.driver}'s card",
        color = GarageText,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        textAlign = TextAlign.Center,
        modifier = Modifier.testTag("swap_received")
    )
    val tilt = rememberCardTilt()
    FriendCardView(
        card = entry.card,
        art = rememberFriendArt(repo.binder, entry),
        scene = rememberFriendScene(repo.binder, entry),
        useMetric = useMetric,
        tilt = { tilt.value },
        modifier = Modifier
            .widthIn(max = 340.dp)
            .testTag("friend_code_new_card")
    )
    Text(
        "It's in your binder." + if (sent == null) "" else " They got your $sent.",
        color = GarageText,
        textAlign = TextAlign.Center
    )
}

@Composable
internal fun Busy(text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.padding(vertical = 24.dp)
    ) {
        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = GarageAccent)
        Text(text, color = GarageText, fontWeight = FontWeight.SemiBold)
    }
}

internal fun why(why: CodeSwap.Why): String = when (why) {
    CodeSwap.Why.EXPIRED -> "That code has expired. Get a new one."
    CodeSwap.Why.NOT_FOUND ->
        "Kudari couldn't find a phone nearby with that code. Check the code, and that your friend still has it on their screen."
    CodeSwap.Why.TOO_MANY_WRONG -> "Too many wrong codes were tried, so that code was turned off. Get a new one."
    CodeSwap.Why.UNAVAILABLE ->
        "This phone couldn't look for others nearby. Turn on Bluetooth, Wi-Fi and Location, then try again."
    CodeSwap.Why.FAILED -> "Your friend's card didn't arrive whole. Try again with a new code."
}

@Composable
internal fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

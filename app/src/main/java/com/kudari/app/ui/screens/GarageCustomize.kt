package com.kudari.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kudari.app.data.garage.CarCardStyle
import com.kudari.app.data.garage.CardFinish
import com.kudari.app.data.garage.CardScheme
import com.kudari.app.data.garage.CardStat
import com.kudari.app.data.garage.FriendCard
import com.kudari.app.data.garage.GarageBackground
import com.kudari.app.data.garage.GarageCarEntity
import com.kudari.app.data.garage.GarageCarPart
import com.kudari.app.data.garage.GarageCarProgress
import com.kudari.app.data.garage.GarageLayout
import com.kudari.app.data.garage.GaragePreset
import com.kudari.app.data.garage.GarageRepository
import com.kudari.app.ui.components.CardTab
import com.kudari.app.ui.components.CardTabs
import com.kudari.app.ui.components.ColorChoice
import com.kudari.app.ui.theme.kudariShape
import kotlinx.coroutines.launch

/** Choose what the Garage shows, and how the driver's own cards look to their friends. */
@Composable
internal fun CustomizeGarage(
    repo: GarageRepository,
    car: GarageCarEntity,
    art: CarArt?,
    progress: GarageCarProgress?,
    useMetric: Boolean,
    layout: GarageLayout,
    onLayout: (GarageLayout) -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var card by remember { mutableStateOf(false) }
    var style by remember { mutableStateOf(repo.store.carCardStyle) }
    var sharesPhoto by remember(car.id) { mutableStateOf(repo.sendsPhoto(car)) }
    FullScreen(title = "Customize", onDismiss = onDismiss) {
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GarageChip("Garage", !card, "customize_garage") { card = false }
            GarageChip("Car card", card, "customize_card") { card = true }
        }
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            if (!card) {
                GarageLayoutOptions(layout, onLayout)
            } else {
                val look = remember(car, sharesPhoto) { repo.friendLook(car) }
                CarCardOptions(
                    card = progress?.let {
                        FriendCard.of(car, it, repo.store.driverName, repo.store.betaTester, null, style, repo.store.social, look = look)
                    },
                    // Just what friends see, so not the photo unless they get it.
                    art = when {
                        look.sendsPhoto -> null
                        look.presetKey != car.presetKey -> rememberPresetArt(GaragePreset.STAND_IN)
                        else -> art
                    },
                    useMetric = useMetric,
                    style = style,
                    scene = when {
                        look.sendsPhoto -> rememberCarPhoto(repo, car.id)?.image
                        style.sendsOwnScene(car) -> rememberScene(GarageBackground.OWN)
                        else -> null
                    },
                    sharesPhoto = sharesPhoto.takeIf { car.photoFirst },
                    onSharePhoto = {
                        sharesPhoto = it
                        repo.setSendsPhoto(car.id, it)
                    },
                    background = GarageBackground.fromKey(car.backgroundKey),
                    onBackground = { bg -> scope.launch { repo.setBackground(car.id, bg) } },
                    onStyle = {
                        style = it
                        repo.store.carCardStyle = it
                    }
                )
            }
        }
    }
}

@Composable
internal fun GarageLayoutOptions(layout: GarageLayout, onLayout: (GarageLayout) -> Unit) {
    OptionTitle("On the car you're driving")
    OptionPanel {
        GarageCarPart.entries.forEach { part ->
            OptionRow(part.label) {
                Switch(
                    checked = layout.shows(part),
                    onCheckedChange = { onLayout(layout.with(part, it)) },
                    modifier = Modifier
                        .semantics { contentDescription = part.label }
                        .testTag("customize_part_${part.name.lowercase()}")
                )
            }
        }
    }
    OptionTitle("Below it, from top to bottom")
    OptionPanel {
        layout.order.forEachIndexed { i, section ->
            OptionRow(section.label) {
                IconButton(
                    onClick = { onLayout(layout.moved(section, -1)) },
                    enabled = i > 0,
                    modifier = Modifier.testTag("customize_up_${section.name.lowercase()}")
                ) {
                    Icon(Icons.Rounded.KeyboardArrowUp, "Move ${section.label} up", tint = GarageText, modifier = Modifier.alpha(if (i > 0) 1f else 0.3f))
                }
                val last = i == layout.order.lastIndex
                IconButton(
                    onClick = { onLayout(layout.moved(section, 1)) },
                    enabled = !last,
                    modifier = Modifier.testTag("customize_down_${section.name.lowercase()}")
                ) {
                    Icon(Icons.Rounded.KeyboardArrowDown, "Move ${section.label} down", tint = GarageText, modifier = Modifier.alpha(if (last) 0.3f else 1f))
                }
                if (section.canHide) {
                    Switch(
                        checked = section in layout.shownSections,
                        onCheckedChange = { onLayout(layout.with(section, it)) },
                        modifier = Modifier
                            .semantics { contentDescription = section.label }
                            .testTag("customize_section_${section.name.lowercase()}")
                    )
                } else {
                    Text("Always", color = GarageMuted, textAlign = TextAlign.Center, modifier = Modifier.width(52.dp))
                }
            }
        }
    }
    if (layout != GarageLayout()) {
        TextButton(onClick = { onLayout(GarageLayout()) }, modifier = Modifier.testTag("customize_reset_garage")) {
            Text("Put everything back", color = GarageAccent)
        }
    }
}

@Composable
internal fun CarCardOptions(
    card: FriendCard?,
    art: CarArt?,
    useMetric: Boolean,
    style: CarCardStyle,
    scene: ImageBitmap?,
    background: GarageBackground,
    onBackground: (GarageBackground) -> Unit,
    onStyle: (CarCardStyle) -> Unit,
    /** Null for a car with the chibi picture on the front. */
    sharesPhoto: Boolean? = null,
    onSharePhoto: (Boolean) -> Unit = {}
) {
    // Its level decides the finishes, so nothing is offered until that is known.
    if (card == null) return
    val tilt = rememberCardTilt()
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        FriendCardView(card, art, useMetric, Modifier.widthIn(max = 250.dp), scene, tilt = { tilt.value })
    }
    Text(
        "This is the card friends get when they scan your code.",
        color = GarageMuted,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth()
    )
    if (sharesPhoto != null) SharePhotoSwitch(sharesPhoto, onSharePhoto)

    var tab by rememberSaveable { mutableStateOf(CardTab.SHOW) }
    CardTabs(CardTab.entries - CardTab.LAYOUT, tab, { tab = it }) {
        when (tab) {
            CardTab.LAYOUT -> Unit
            CardTab.SHOW -> CardStat.entries.forEach { stat ->
                val on = stat in style.stats
                GarageChip(cardStatLabel(stat), on, "card_stat_${stat.name.lowercase()}") {
                    onStyle(style.copy(stats = if (on) style.stats - stat else style.stats + stat))
                }
            }
            CardTab.BACKGROUND -> {
                val own = background == GarageBackground.OWN
                (if (own) GarageBackground.entries else GarageBackground.builtIn).forEach { bg ->
                    GarageChip(bg.label, bg == if (own) style.scene else background, "card_bg_${bg.key}") {
                        if (own) onStyle(style.copy(scene = bg)) else onBackground(bg)
                    }
                }
                if (own) {
                    Text(
                        if (style.scene == GarageBackground.OWN) {
                            "Friends get a small copy of your picture. It makes the scan a few seconds longer."
                        } else {
                            "Friends see this scene. Your own picture stays in your Garage."
                        },
                        color = GarageMuted,
                        fontSize = 13.sp
                    )
                }
            }
            CardTab.COLOR -> {
                // The first one changes as the car levels up.
                ColorChoice(Color(card.rarity.color), "Rarity color", style.scheme == null, "card_color_rarity") {
                    onStyle(style.copy(scheme = null))
                }
                CardScheme.entries.forEach { s ->
                    ColorChoice(Color(s.onDark), s.label, s == style.scheme, "card_color_${s.key}") { onStyle(style.copy(scheme = s)) }
                }
                if (style.scheme == null) Text("This color goes with the card's rarity.", color = GarageMuted, fontSize = 13.sp)
            }
            CardTab.FINISH -> CardFinish.entries.forEach { finish ->
                if (card.level >= finish.fromLevel) {
                    GarageChip(finish.label, card.finish == finish, "card_finish_${finish.key}") { onStyle(style.copy(finish = finish)) }
                } else {
                    LockedChip("${finish.label}, level ${finish.fromLevel}", "card_finish_${finish.key}")
                }
            }
        }
    }
    if (style != CarCardStyle()) {
        TextButton(onClick = { onStyle(CarCardStyle()) }, modifier = Modifier.testTag("customize_reset_card")) {
            Text("Back to the standard card", color = GarageAccent)
        }
    }
    Spacer(Modifier.height(8.dp))
}

private fun cardStatLabel(stat: CardStat): String = when (stat) {
    CardStat.DISTANCE -> "Distance"
    CardStat.DRIVES -> "Drives"
    CardStat.NEW_ROAD -> "Distance explored"
}

@Composable
private fun OptionTitle(text: String) {
    Text(text, color = GarageMuted, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun OptionPanel(content: @Composable () -> Unit) {
    Surface(color = GaragePanel, shape = kudariShape(12.dp), border = BorderStroke(1.dp, GarageLine)) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) { content() }
    }
}

@Composable
private fun OptionRow(label: String, controls: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, color = GarageText, modifier = Modifier.weight(1f))
        controls()
    }
}

/** A finish the car has yet to unlock. */
@Composable
private fun LockedChip(label: String, tag: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .border(1.dp, GarageLine, kudariShape(10.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .testTag(tag)
    ) {
        Icon(Icons.Rounded.Lock, contentDescription = "Locked", tint = GarageMuted, modifier = Modifier.size(16.dp))
        Text(label, color = GarageMuted)
    }
}

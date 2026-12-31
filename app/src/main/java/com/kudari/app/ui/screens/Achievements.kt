package com.kudari.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kudari.app.data.garage.AchievementGroup
import com.kudari.app.data.garage.AchievementProgress
import com.kudari.app.data.garage.GarageAchievement
import com.kudari.app.ui.components.AchievementIcon
import com.kudari.app.ui.components.rememberReduceMotion
import com.kudari.app.ui.theme.kudariShape
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

private const val COLUMNS = 4

/** The driver's latest achievements in one row, and the way to all of them. */
@Composable
internal fun AchievementsSection(
    earned: Map<GarageAchievement, Long>,
    progress: Map<GarageAchievement, AchievementProgress>,
    useMetric: Boolean
) {
    var showAll by remember { mutableStateOf(false) }
    Text("Achievements", color = GarageMuted, fontWeight = FontWeight.SemiBold)
    if (earned.isEmpty()) {
        Text("None yet. They show up here as you earn them.", color = GarageMuted)
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            val latest = GarageAchievement.newestFirst(earned).take(GarageAchievement.RECENT)
            latest.forEach { AchievementTile(it, earned = true, note = null, Modifier.weight(1f)) }
            repeat(GarageAchievement.RECENT - latest.size) { Spacer(Modifier.weight(1f)) }
        }
    }
    OutlinedButton(
        onClick = { showAll = true },
        shape = kudariShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("garage_all_achievements")
    ) { Text("All achievements", color = GarageText) }

    if (showAll) {
        Dialog(
            onDismissRequest = { showAll = false },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
        ) {
            Surface(color = GarageInk, modifier = Modifier.fillMaxSize()) {
                AllAchievements(earned, progress, useMetric, onBack = { showAll = false })
            }
        }
    }
}

/** Every achievement in its group, gray until it is earned. A tap tells what it takes. */
@Composable
internal fun AllAchievements(
    earned: Map<GarageAchievement, Long>,
    progress: Map<GarageAchievement, AchievementProgress>,
    useMetric: Boolean,
    onBack: () -> Unit
) {
    var open by remember { mutableStateOf<GarageAchievement?>(null) }
    val shown = GarageAchievement.shownTo(earned)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("garage_achievements"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { GarageTopBar("Achievements", onBack) }
            Text(
                "${shown.count { it in earned }} of ${shown.size}",
                style = GarageLabel,
                color = GarageMuted,
                modifier = Modifier.testTag("garage_achievements_count")
            )
        }
        AchievementGroup.entries.forEach { group ->
            val own = shown.filter { it.group == group }
            if (own.isEmpty()) return@forEach
            Row(Modifier.padding(top = 8.dp)) {
                Text(group.label, style = GarageLabel.copy(fontSize = 18.sp), color = GarageAccent, modifier = Modifier.weight(1f).alignByBaseline())
                Text(
                    "${own.count { it in earned }} of ${own.size}",
                    style = GarageLabel,
                    color = GarageMuted,
                    modifier = Modifier.alignByBaseline()
                )
            }
            own.chunked(COLUMNS).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { achievement ->
                        val has = achievement in earned
                        AchievementTile(
                            achievement,
                            earned = has,
                            note = progress[achievement]?.takeIf { !has && it.amount > 0 }?.let { achievement.progressText(it.amount, useMetric) },
                            modifier = Modifier
                                .weight(1f)
                                .clip(kudariShape(10.dp))
                                .clickable(onClickLabel = "Show what it takes") { open = achievement }
                        )
                    }
                    repeat(COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
    open?.let { achievement ->
        Dialog(onDismissRequest = { open = null }) {
            Surface(color = GaragePanel, shape = kudariShape(16.dp), border = BorderStroke(1.dp, GarageLine)) {
                AchievementDetails(achievement, earned[achievement], progress[achievement], useMetric)
            }
        }
    }
}

/** An achievement's picture over its name, with an optional [note] such as how far it has come. */
@Composable
private fun AchievementTile(achievement: GarageAchievement, earned: Boolean, note: String?, modifier: Modifier = Modifier) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier
            .semantics(mergeDescendants = true) { stateDescription = if (earned) "Earned" else "Not earned yet" }
            .padding(horizontal = 3.dp, vertical = 4.dp)
            .testTag("garage_achievement_${achievement.key}")
    ) {
        AchievementIcon(achievement, size = 64.dp, earned = earned)
        Text(
            achievement.title,
            color = if (earned) GarageText else GarageMuted,
            fontFamily = GarageFont,
            fontWeight = FontWeight.SemiBold,
            fontStyle = GarageSlant,
            fontSize = 13.sp,
            lineHeight = 15.sp,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
        if (note != null) Text(note, color = GarageMuted, fontSize = 11.sp, lineHeight = 13.sp, textAlign = TextAlign.Center)
    }
}

/** A name in full, over two lines if it has to be. */
@Composable
private fun AchievementTitle(text: String, size: Int, color: Color, align: TextAlign = TextAlign.Start) {
    Text(
        garageCase(text),
        color = color,
        fontFamily = GarageFont,
        fontWeight = FontWeight.ExtraBold,
        fontStyle = GarageSlant,
        fontSize = size.sp,
        lineHeight = (size * 1.15f).sp,
        textAlign = align
    )
}

/** What one achievement takes, and either when it was earned or how far it has come. */
@Composable
internal fun AchievementDetails(achievement: GarageAchievement, earnedAtMs: Long?, progress: AchievementProgress?, useMetric: Boolean) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 24.dp)
            .testTag("achievement_details")
    ) {
        AchievementIcon(achievement, size = 132.dp, earned = earnedAtMs != null)
        AchievementTitle(achievement.title, 26, GarageText, TextAlign.Center)
        Text(achievement.description(useMetric), color = GarageText, textAlign = TextAlign.Center)
        val tier = achievement.tier?.label
        val count = achievement.progressText(progress?.amount ?: 0.0, useMetric)
        when {
            earnedAtMs != null -> Text(
                listOfNotNull(tier, "Earned ${DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(earnedAtMs))}").joinToString(" · "),
                color = GarageMuted,
                fontSize = 14.sp
            )
            count != null -> {
                val part = ((progress?.amount ?: 0.0) / achievement.goal).coerceIn(0.0, 1.0).toFloat()
                Box(
                    Modifier
                        .padding(top = 8.dp)
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(kudariShape(4.dp))
                        .background(GarageLine)
                ) { Box(Modifier.fillMaxWidth(part).height(8.dp).background(GarageAccent)) }
                Row(Modifier.fillMaxWidth()) {
                    Text(tier.orEmpty(), color = GarageMuted, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Text(count, color = GarageMuted, fontSize = 14.sp)
                }
            }
            tier != null -> Text(tier, color = GarageMuted, fontSize = 14.sp)
        }
    }
}

/** The achievements a drive earned: one big, or several below each other. */
@Composable
internal fun AchievementPage(achievements: List<GarageAchievement>, earnedInAll: Int, outOf: Int, useMetric: Boolean) {
    val still = rememberReduceMotion()
    val size = remember { Animatable(if (still) 1f else 0.86f) }
    val shine = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(Unit) {
        launch { size.animateTo(1f, tween(450, easing = FastOutSlowInEasing)) }
        delay(550)
        shine.animateTo(1f, tween(700, easing = LinearEasing))
    }
    val one = achievements.singleOrNull()
    val count = listOfNotNull(one?.tier?.label, "$earnedInAll of $outOf earned").joinToString(" · ")
    BoxWithConstraints(
        Modifier.fillMaxSize().padding(horizontal = 16.dp).testTag("drive_achievements"),
        contentAlignment = Alignment.Center
    ) {
        val room = maxHeight
        if (one != null && maxWidth > room) {
            // Sideways there is only room next to the picture.
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                AchievementIcon(one, minOf(196.dp, room * 0.8f), Modifier.scale(size.value), shine = { shine.value })
                Column(Modifier.widthIn(max = 360.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                    AchievementTitle(one.title, 34, GarageAccent)
                    Text(one.description(useMetric), color = GarageText, fontSize = 16.sp)
                    Text(count, color = GarageMuted, fontSize = 14.sp)
                }
            }
            return@BoxWithConstraints
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(vertical = 10.dp)
        ) {
            if (one != null) {
                AchievementIcon(one, 196.dp, Modifier.scale(size.value), shine = { shine.value })
                AchievementTitle(one.title, 34, GarageAccent, TextAlign.Center)
                Text(one.description(useMetric), color = GarageText, fontSize = 16.sp, textAlign = TextAlign.Center)
            } else {
                achievements.forEach { achievement ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth()
                    ) {
                        AchievementIcon(achievement, 88.dp, Modifier.scale(size.value), shine = { shine.value })
                        Column(Modifier.weight(1f)) {
                            AchievementTitle(achievement.title, 24, GarageAccent)
                            Text(achievement.description(useMetric), color = GarageText, fontSize = 15.sp)
                        }
                    }
                }
            }
            Text(count, color = GarageMuted, fontSize = 14.sp)
        }
    }
}

/**
 * A small note at the top of the screen for achievements that no drive screen has shown. [parked] has
 * to be true for it to come up, and it leaves by itself, or at once when the car moves.
 */
@Composable
internal fun AchievementNote(
    unseen: List<GarageAchievement>,
    parked: Boolean,
    onSeen: (List<GarageAchievement>) -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showing by remember { mutableStateOf<List<GarageAchievement>>(emptyList()) }
    var up by remember { mutableStateOf(false) }
    val seen by rememberUpdatedState(onSeen)
    LaunchedEffect(unseen, parked) {
        if (!parked) {
            up = false
            return@LaunchedEffect
        }
        if (unseen.isEmpty()) return@LaunchedEffect
        showing = unseen
        up = true
        delay(NOTE_MS)
        up = false
        seen(unseen)
    }
    AnimatedVisibility(
        visible = up && parked,
        enter = slideInVertically { -it } + fadeIn(),
        exit = slideOutVertically { -it } + fadeOut(),
        modifier = modifier
    ) {
        val first = showing.firstOrNull() ?: return@AnimatedVisibility
        Surface(
            color = GaragePanel,
            shape = kudariShape(14.dp),
            border = BorderStroke(1.dp, GarageAccent),
            shadowElevation = 6.dp,
            modifier = Modifier
                .statusBarsPadding()
                .padding(12.dp)
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .semantics { liveRegion = LiveRegionMode.Polite }
                .testTag("achievement_note")
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .clickable(onClickLabel = "Open the Garage") {
                        up = false
                        seen(showing)
                        onOpen()
                    }
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                AchievementIcon(first, 56.dp)
                Column {
                    val more = showing.size - 1
                    Text(
                        if (more == 0) "Achievement earned" else "${showing.size} achievements earned",
                        color = GarageMuted,
                        fontSize = 13.sp
                    )
                    RoadTitle(if (more == 0) first.title else "${first.title} + $more more", size = 20)
                }
            }
        }
    }
}

private const val NOTE_MS = 4_500L

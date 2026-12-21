package com.kudari.app.ui.components

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One page of the quick tour. */
data class TourPage(val icon: ImageVector, val title: String, val body: String)

/**
 * S5: a short, skippable tour of the app. Shown once after setup (and once to existing drivers
 * after this update), never while driving, and replayable from Settings > About.
 */
object QuickTour {
    private const val PREFS = "kudari_tour"
    private const val KEY_SEEN = "seen_v1"

    private val _replay = MutableStateFlow(false)
    /** True while a replay from Settings is waiting to show. */
    val replay: StateFlow<Boolean> = _replay.asStateFlow()

    fun seen(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_SEEN, false)

    fun markSeen(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_SEEN, true).apply()
        _replay.value = false
    }

    fun requestReplay() {
        _replay.value = true
    }

    val pages: List<TourPage> = listOf(
        TourPage(
            Icons.Rounded.MyLocation,
            "The map follows you",
            "While you drive the map sits behind the car. Move it and it comes back on its own after a few seconds, or tap the locate button."
        ),
        TourPage(
            Icons.Rounded.Search,
            "Search and go",
            "Search any place (typos are fine), pick a route and press Start Drive. Mid-drive, search opens when you're stopped or a passenger is typing."
        ),
        TourPage(
            Icons.Rounded.RecordVoiceOver,
            "A co-driver's voice",
            "Turns are read aloud in Standard or Rally style. Pick how early calls come and your voice in Settings > Driving."
        ),
        TourPage(
            Icons.Rounded.Flag,
            "Rally stages",
            "Long-press the map for a start, then a finish. Save it as a stage: every corner is called, each run is timed, and a ghost of your best rides along."
        ),
        TourPage(
            Icons.Rounded.AutoGraph,
            "After the drive",
            "Trip Stats has your latest drive, replays, a share card and GPX export. Drives start and stop on their own if you leave auto start on."
        ),
        TourPage(
            Icons.Rounded.Info,
            "Made with AI",
            "Kudari is designed by me, with ideas from family and friends. The code is written with AI (Claude), which is why this version is free. More in Settings."
        )
    )
}

@Composable
fun QuickTourDialog(onDone: () -> Unit) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    val pages = QuickTour.pages
    val p = pages[page.coerceIn(0, pages.lastIndex)]
    val last = page >= pages.lastIndex
    AlertDialog(
        onDismissRequest = onDone,
        modifier = Modifier.testTag("quick_tour_dialog"),
        icon = {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(p.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }
        },
        title = { Text(p.title, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.fillMaxWidth()) {
                Text(p.body, style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.align(Alignment.CenterHorizontally)) {
                    pages.indices.forEach { i ->
                        Box(
                            modifier = Modifier
                                .size(if (i == page) 8.dp else 6.dp)
                                .clip(CircleShape)
                                .background(
                                    if (i == page) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outlineVariant
                                )
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (last) onDone() else page += 1 },
                modifier = Modifier.testTag("quick_tour_next")
            ) { Text(if (last) "Done" else "Next") }
        },
        dismissButton = {
            TextButton(onClick = onDone, modifier = Modifier.testTag("quick_tour_skip")) { Text("Skip") }
        }
    )
}

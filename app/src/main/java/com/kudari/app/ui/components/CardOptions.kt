package com.kudari.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** The sets of choices for a card. Only one is on the screen at a time. */
internal enum class CardTab(val label: String) {
    LAYOUT("Layout"),
    SHOW("Show"),
    BACKGROUND("Background"),
    COLOR("Color"),
    FINISH("Finish")
}

/** A row of [tabs] with the choices of the [picked] one under it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CardTabs(
    tabs: List<CardTab>,
    picked: CardTab,
    onPick: (CardTab) -> Unit,
    modifier: Modifier = Modifier,
    choices: @Composable () -> Unit
) {
    Column(modifier.fillMaxWidth()) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState())
        ) {
            tabs.forEach { tab ->
                val on = tab == picked
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .selectable(selected = on, role = Role.Tab) { onPick(tab) }
                        .heightIn(min = 48.dp)
                        .testTag("card_tab_${tab.name.lowercase()}")
                ) {
                    Text(
                        tab.label,
                        color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                        modifier = Modifier.padding(top = 12.dp, bottom = 6.dp)
                    )
                    Box(
                        Modifier
                            .width(24.dp)
                            .height(3.dp)
                            .background(if (on) MaterialTheme.colorScheme.primary else Color.Transparent, CircleShape)
                    )
                }
            }
        }
        // Room for two rows, so what is below doesn't jump from tab to tab.
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .padding(top = 8.dp)
                .heightIn(min = 104.dp)
        ) { choices() }
    }
}

/** Back and Next through [tabs], with Done on the last one. Back on the first one is also done. */
@Composable
internal fun CardSteps(tabs: List<CardTab>, picked: CardTab, onPick: (CardTab) -> Unit, onDone: () -> Unit) {
    val at = tabs.indexOf(picked)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        OutlinedButton(
            onClick = { if (at > 0) onPick(tabs[at - 1]) else onDone() },
            modifier = Modifier
                .weight(1f)
                .testTag("card_step_back")
        ) { Text("Back") }
        Button(
            onClick = { if (at < tabs.lastIndex) onPick(tabs[at + 1]) else onDone() },
            modifier = Modifier
                .weight(1f)
                .testTag("card_step_next")
        ) { Text(if (at < tabs.lastIndex) "Next" else "Done") }
    }
}

/** A round color to pick. */
@Composable
internal fun ColorChoice(color: Color, label: String, picked: Boolean, tag: String, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(color)
            .border(3.dp, if (picked) MaterialTheme.colorScheme.onSurface else Color.Transparent, CircleShape)
            .clickable(onClick = onClick)
            .semantics {
                contentDescription = label
                selected = picked
            }
            .testTag(tag)
    ) {
        if (picked) {
            Icon(Icons.Rounded.Check, contentDescription = null, tint = if (color.luminance() > 0.4f) Color.Black else Color.White)
        }
    }
}

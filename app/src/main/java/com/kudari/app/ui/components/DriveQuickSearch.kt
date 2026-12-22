@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.kudari.app.ui.components

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kudari.app.data.SavedPlacesStore
import com.kudari.app.model.DestinationSuggestion
import com.kudari.app.model.QuickPlaces
import com.kudari.app.model.UnitFormatter
import com.kudari.app.ui.theme.kudariShape
import com.kudari.app.ui.viewmodel.DriveSessionUiState

/**
 * Asks for a place out loud with the phone's own speech screen, so Kudari needs no microphone
 * permission. Returns the function that starts listening.
 */
@Composable
fun rememberVoicePlaceSearch(onSpoken: (String) -> Unit, onUnavailable: () -> Unit): () -> Unit {
    val currentOnSpoken by rememberUpdatedState(onSpoken)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull { it.isNotBlank() }
            ?.let { currentOnSpoken(it.trim()) }
    }
    return {
        try {
            launcher.launch(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_PROMPT, "Where to?")
                    .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            )
        } catch (_: ActivityNotFoundException) {
            onUnavailable()
        }
    }
}

/**
 * New directions while the car is moving, without typing: say a place, or tap one of a few large
 * rows. Typing is one more tap away, for a passenger.
 */
@Composable
fun DriveQuickSearchSheet(
    session: DriveSessionUiState,
    useMetric: Boolean,
    onSpeak: () -> Unit,
    onSelect: (DestinationSuggestion) -> Unit,
    onPassengerTyping: () -> Unit,
    onDismiss: () -> Unit
) {
    val voice = session.voiceSearch
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 12.dp)
                .testTag("drive_quick_search"),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onSpeak,
                shape = kudariShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp)
                    .testTag("drive_voice_search_button")
            ) {
                Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(28.dp))
                Text(
                    text = if (voice == null) "Say a place" else "Say another place",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 10.dp)
                )
            }
            if (voice != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "“${voice.query}”",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    if (voice.searching) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                }
                voice.results.forEach { place ->
                    QuickPlaceRow(Icons.Rounded.LocationOn, place, useMetric) { onSelect(place) }
                }
                voice.error?.let { error ->
                    Text(error, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                }
            } else {
                QuickPlaces.pick(session.homePlace, session.favoritePlaces, session.recentPlaces).forEach { quick ->
                    val icon = when (quick.kind) {
                        QuickPlaces.Kind.HOME -> Icons.Rounded.Home
                        QuickPlaces.Kind.FAVORITE -> Icons.Rounded.Star
                        QuickPlaces.Kind.RECENT -> Icons.Rounded.History
                    }
                    val place = if (quick.kind == QuickPlaces.Kind.HOME) SavedPlacesStore.homeSuggestion(quick.place) else quick.place
                    QuickPlaceRow(icon, place, useMetric) { onSelect(place) }
                }
            }
            TextButton(
                onClick = onPassengerTyping,
                modifier = Modifier.align(Alignment.CenterHorizontally).testTag("drive_passenger_typing_button")
            ) { Text("I'm a passenger, let me type") }
        }
    }
}

@Composable
private fun QuickPlaceRow(icon: ImageVector, place: DestinationSuggestion, useMetric: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = kudariShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = place.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (place.displayName != place.title) {
                    Text(
                        text = place.displayName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            place.distanceMeters?.let {
                Text(
                    text = UnitFormatter.formatDistance(it, useMetric),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

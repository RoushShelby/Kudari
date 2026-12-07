package com.kudari.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kudari.app.BuildConfig
import com.kudari.app.data.AppUpdater
import com.kudari.app.data.AvailableUpdate
import com.kudari.app.ui.theme.kudariShape
import kotlinx.coroutines.launch
import java.io.File

/** What the updater is doing, shared by the Settings card and the start-up prompt. */
private sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data object UpToDate : UpdateUiState
    data class Available(val update: AvailableUpdate) : UpdateUiState
    data class Downloading(val update: AvailableUpdate, val progress: Float) : UpdateUiState
    data class ReadyToInstall(val update: AvailableUpdate, val apk: File) : UpdateUiState
    data class Failed(val message: String) : UpdateUiState
}

@Composable
private fun rememberAppUpdater(): AppUpdater {
    val context = LocalContext.current
    return remember(context) { AppUpdater(context) }
}

/** Downloads [update] and opens the installer, moving [setState] through each step. */
private suspend fun downloadAndInstall(
    updater: AppUpdater,
    update: AvailableUpdate,
    setState: (UpdateUiState) -> Unit
) {
    setState(UpdateUiState.Downloading(update, 0f))
    updater.download(update) { p -> setState(UpdateUiState.Downloading(update, p)) }.fold(
        onSuccess = { apk ->
            setState(UpdateUiState.ReadyToInstall(update, apk))
            updater.launchInstaller(apk)
        },
        onFailure = { e -> setState(UpdateUiState.Failed(e.message ?: "Download failed.")) }
    )
}

/** Settings card: check for a newer release, then download and install it. Hidden for Play installs. */
@Composable
fun AppUpdateCard(modifier: Modifier = Modifier) {
    val updater = rememberAppUpdater()
    if (!updater.isEnabled()) return
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<UpdateUiState>(UpdateUiState.Idle) }
    var autoChecks by remember { mutableStateOf(updater.autoChecksEnabled()) }

    Surface(
        shape = kudariShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.fillMaxWidth().testTag("settings_update_card")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Rounded.SystemUpdate, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column(modifier = Modifier.weight(1f)) {
                    Text("App updates", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = when (val s = state) {
                            UpdateUiState.Idle -> "You have ${BuildConfig.VERSION_NAME}"
                            UpdateUiState.Checking -> "Checking…"
                            UpdateUiState.UpToDate -> "You're on the latest version (${BuildConfig.VERSION_NAME})"
                            is UpdateUiState.Available -> "Kudari ${s.update.versionName} is available"
                            is UpdateUiState.Downloading -> "Downloading ${s.update.versionName}…"
                            is UpdateUiState.ReadyToInstall -> "Ready to install ${s.update.versionName}"
                            is UpdateUiState.Failed -> s.message
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (state is UpdateUiState.Failed) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("settings_update_status")
                    )
                }
            }
            // Unchecked: no start-up prompt and no daily notification, so a driver can stay on a
            // version that works if a new one breaks something. "Check for updates" still works.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .toggleable(
                        value = autoChecks,
                        role = Role.Checkbox,
                        onValueChange = { on ->
                            autoChecks = on
                            updater.setAutoChecksEnabled(on)
                        }
                    )
                    .testTag("settings_update_auto_toggle")
            ) {
                Checkbox(checked = autoChecks, onCheckedChange = null, modifier = Modifier.scale(0.8f))
                Text(
                    "Auto-update",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            when (val s = state) {
                is UpdateUiState.Available -> {
                    if (s.update.notes.isNotBlank()) {
                        Text(
                            text = s.update.notes,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 8,
                            modifier = Modifier.heightIn(max = 160.dp)
                        )
                    }
                    Button(
                        onClick = { scope.launch { downloadAndInstall(updater, s.update) { state = it } } },
                        modifier = Modifier.testTag("settings_update_install")
                    ) { Text("Download and install") }
                }
                is UpdateUiState.Downloading -> LinearProgressIndicator(
                    progress = { s.progress },
                    modifier = Modifier.fillMaxWidth()
                )
                is UpdateUiState.ReadyToInstall -> Button(onClick = { updater.launchInstaller(s.apk) }) {
                    Text("Install")
                }
                UpdateUiState.Checking -> LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                else -> OutlinedButton(
                    onClick = {
                        state = UpdateUiState.Checking
                        scope.launch {
                            state = updater.checkForUpdate().fold(
                                onSuccess = { found -> found?.let { UpdateUiState.Available(it) } ?: UpdateUiState.UpToDate },
                                onFailure = { e -> UpdateUiState.Failed(e.message ?: "Couldn't check for updates.") }
                            )
                        }
                    },
                    modifier = Modifier.testTag("settings_update_check")
                ) { Text("Check for updates") }
            }
        }
    }
}

/**
 * Checks once when the app opens. If a newer release exists and the driver hasn't chosen
 * "Later" for it, offers to download and install it. Silent when up to date or offline.
 */
@Composable
fun AppUpdatePrompt() {
    val updater = rememberAppUpdater()
    if (!updater.isEnabled()) return
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<UpdateUiState>(UpdateUiState.Idle) }
    LaunchedEffect(Unit) {
        if (!updater.autoChecksEnabled()) return@LaunchedEffect
        updater.checkForUpdate().getOrNull()?.let { found ->
            if (!updater.wasPromptDismissed(found.versionCode)) state = UpdateUiState.Available(found)
        }
    }
    val update = when (val s = state) {
        is UpdateUiState.Available -> s.update
        is UpdateUiState.Downloading -> s.update
        else -> null
    } ?: return
    val downloading = state as? UpdateUiState.Downloading
    AlertDialog(
        onDismissRequest = {
            if (downloading == null) {
                updater.dismissPrompt(update.versionCode)
                state = UpdateUiState.Idle
            }
        },
        shape = kudariShape(12.dp),
        icon = { Icon(Icons.Rounded.SystemUpdate, contentDescription = null) },
        title = { Text("Kudari ${update.versionName} is ready", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("You have ${BuildConfig.VERSION_NAME}.")
                if (update.notes.isNotBlank()) Text(update.notes, style = MaterialTheme.typography.bodySmall)
                if (downloading != null) {
                    LinearProgressIndicator(progress = { downloading.progress }, modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            Button(
                enabled = downloading == null,
                onClick = {
                    scope.launch {
                        downloadAndInstall(updater, update) { next ->
                            // The installer takes over once the download finishes; close the prompt.
                            state = if (next is UpdateUiState.Downloading) next else UpdateUiState.Idle
                        }
                    }
                },
                modifier = Modifier.testTag("update_prompt_install")
            ) { Text("Update") }
        },
        dismissButton = {
            TextButton(
                enabled = downloading == null,
                onClick = {
                    updater.dismissPrompt(update.versionCode)
                    state = UpdateUiState.Idle
                }
            ) { Text("Later") }
        }
    )
}

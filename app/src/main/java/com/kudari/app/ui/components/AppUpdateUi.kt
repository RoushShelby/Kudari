package com.kudari.app.ui.components

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.NewReleases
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.kudari.app.data.ReleaseEntry
import com.kudari.app.data.ReleaseHistory
import com.kudari.app.data.ReleaseNotes
import kotlinx.coroutines.Job
import com.kudari.app.ui.theme.kudariShape
import com.kudari.app.ui.tutorial.Tutorial
import com.kudari.app.ui.tutorial.TutorialDialog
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
            // Unchecked: the start-up pop-up still says an update is out, but nothing downloads until
            // the driver taps Download, and there is no daily notification. Later hides that version.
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
                    ReleaseNotesSections(
                        ReleaseNotes.parse(s.update.notes),
                        modifier = Modifier.heightIn(max = 200.dp).verticalScroll(rememberScrollState())
                    )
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
 * Everything the app shows about updates when it opens: first "What's new" after an update, then
 * the tutorial when it was asked for, then the "new update available" pop-up if a newer release
 * exists. One at a time, never stacked.
 */
@Composable
fun StartupUpdateDialogs(driving: Boolean = false) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var whatsNewDone by rememberSaveable { mutableStateOf(false) }
    val tutorial by Tutorial.asked.collectAsState()
    LaunchedEffect(Unit) { Tutorial.openIfWaiting(context) }
    // Never over the map during a drive, whoever asked for it, and not at the next red light either.
    LaunchedEffect(driving, tutorial) {
        if (driving && tutorial) {
            Tutorial.closeForDrive()
            Toast.makeText(context, "The tutorial waits until you're parked. It's in Settings > About & Updates.", Toast.LENGTH_LONG).show()
        }
    }
    when {
        !whatsNewDone -> WhatsNewPrompt(onDone = { whatsNewDone = true })
        tutorial && !driving -> TutorialDialog(onClose = { Tutorial.close(context) })
        else -> AppUpdatePrompt()
    }
}

/**
 * The pop-up when the app opens and a newer release exists, whether or not Auto-update is checked,
 * until the driver taps Later for that version. It lists what changed since the installed build,
 * split into new features and bug fixes. With Auto-update on and on Wi-Fi it downloads the update
 * straight away, so the driver only taps Install: Android never lets a sideloaded app install itself
 * silently. With Auto-update off, or on mobile data, it waits for a tap before downloading.
 */
@Composable
fun AppUpdatePrompt() {
    val updater = rememberAppUpdater()
    if (!updater.isEnabled()) return
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<UpdateUiState>(UpdateUiState.Idle) }
    var notes by remember { mutableStateOf(ReleaseNotes()) }
    var downloadJob by remember { mutableStateOf<Job?>(null) }

    fun startDownload(update: AvailableUpdate) {
        downloadJob?.cancel()
        downloadJob = scope.launch {
            state = UpdateUiState.Downloading(update, 0f)
            updater.download(update) { p -> state = UpdateUiState.Downloading(update, p) }.fold(
                onSuccess = { apk -> state = UpdateUiState.ReadyToInstall(update, apk) },
                onFailure = { e -> state = UpdateUiState.Failed(e.message ?: "Download failed.") }
            )
        }
    }

    var update by remember { mutableStateOf<AvailableUpdate?>(null) }
    LaunchedEffect(Unit) {
        val found = updater.checkForUpdate().getOrNull() ?: return@LaunchedEffect
        if (updater.wasPromptDismissed(found.versionCode)) return@LaunchedEffect
        update = found
        // Show the latest release's own notes at once, then everything since the installed build.
        notes = ReleaseNotes.parse(found.notes)
        val cached = updater.downloadedApk(found)
        when {
            cached != null -> state = UpdateUiState.ReadyToInstall(found, cached)
            updater.autoChecksEnabled() && updater.onUnmeteredNetwork() -> startDownload(found)
            else -> state = UpdateUiState.Available(found)
        }
        updater.fetchReleaseHistory().getOrNull()?.let { history ->
            val since = ReleaseHistory.combined(
                ReleaseHistory.between(history, BuildConfig.VERSION_CODE, found.versionCode)
            )
            if (!since.isEmpty) notes = since
        }
    }

    val shown = update ?: return
    if (state == UpdateUiState.Idle) return
    val dismiss = {
        downloadJob?.cancel()
        updater.dismissPrompt(shown.versionCode)
        update = null
        state = UpdateUiState.Idle
    }
    AlertDialog(
        onDismissRequest = dismiss,
        shape = kudariShape(12.dp),
        icon = { Icon(Icons.Rounded.SystemUpdate, contentDescription = null) },
        title = { Text("A new update is available", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState())
                    .testTag("update_prompt"),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Kudari ${shown.versionName} is out. You have ${BuildConfig.VERSION_NAME}.")
                ReleaseNotesSections(notes)
                when (val s = state) {
                    is UpdateUiState.Downloading -> {
                        Text(
                            "Downloading… ${(s.progress * 100).toInt()}%",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth())
                    }
                    is UpdateUiState.ReadyToInstall -> Text(
                        "Downloaded. Tap Install to finish updating.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    is UpdateUiState.Failed -> Text(
                        s.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                    is UpdateUiState.Available -> if (shown.apkSizeBytes > 0) {
                        Text(
                            "Download size: ${formatMegabytes(shown.apkSizeBytes)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    else -> Unit
                }
            }
        },
        confirmButton = {
            when (val s = state) {
                is UpdateUiState.ReadyToInstall -> Button(
                    // If Android first asks to allow installs from Kudari, the pop-up stays so the
                    // driver can tap Install again when they come back.
                    onClick = { updater.launchInstaller(s.apk) },
                    modifier = Modifier.testTag("update_prompt_install")
                ) { Text("Install") }
                is UpdateUiState.Downloading -> Button(onClick = {}, enabled = false) { Text("Downloading…") }
                is UpdateUiState.Failed -> Button(
                    onClick = { startDownload(shown) },
                    modifier = Modifier.testTag("update_prompt_retry")
                ) { Text("Try again") }
                else -> Button(
                    onClick = { startDownload(shown) },
                    modifier = Modifier.testTag("update_prompt_download")
                ) { Text("Download") }
            }
        },
        dismissButton = {
            TextButton(onClick = dismiss, modifier = Modifier.testTag("update_prompt_later")) { Text("Later") }
        }
    )
}

/**
 * "What's new", once, the first time the app opens after an update: the new features and bug
 * fixes of every release since the build the driver last saw. Calls [onDone] straight away when
 * there's nothing to show (fresh install, same build, or notes can't be loaded yet).
 */
@Composable
fun WhatsNewPrompt(onDone: () -> Unit) {
    val updater = rememberAppUpdater()
    val context = LocalContext.current
    val offerTutorial = remember { !Tutorial.wasOpened(context) }
    var entries by remember { mutableStateOf<List<ReleaseEntry>?>(null) }
    LaunchedEffect(Unit) {
        val current = BuildConfig.VERSION_CODE
        val lastSeen = updater.lastSeenWhatsNew()
        if (!ReleaseHistory.shouldShowWhatsNew(current, lastSeen, updater.wasUpdatedSinceInstall())) {
            // Fresh install or already seen: start counting from this build.
            if (lastSeen < current) updater.markWhatsNewSeen(current)
            onDone()
            return@LaunchedEffect
        }
        val history = updater.fetchReleaseHistory().getOrNull()
        if (history == null) {
            // Offline: try again next time the app opens.
            onDone()
            return@LaunchedEffect
        }
        val since = ReleaseHistory.between(history, ReleaseHistory.whatsNewFrom(current, lastSeen), current)
            .filterNot { it.notes.isEmpty }
        if (since.isEmpty()) {
            updater.markWhatsNewSeen(current)
            onDone()
        } else {
            entries = since
        }
    }
    val shown = entries ?: return
    val close = {
        updater.markWhatsNewSeen(BuildConfig.VERSION_CODE)
        entries = null
        onDone()
    }
    AlertDialog(
        onDismissRequest = close,
        shape = kudariShape(12.dp),
        icon = { Icon(Icons.Rounded.NewReleases, contentDescription = null) },
        title = { Text("What's new in Kudari", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 400.dp)
                    .verticalScroll(rememberScrollState())
                    .testTag("whats_new_dialog"),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "You're now on ${BuildConfig.VERSION_NAME}.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                ReleaseNotesSections(ReleaseHistory.combined(shown))
            }
        },
        confirmButton = {
            Button(onClick = close, modifier = Modifier.testTag("whats_new_ok")) { Text("Got it") }
        },
        // Drivers who update are offered the tutorial, not sent through it.
        dismissButton = if (offerTutorial) {
            {
                TextButton(
                    onClick = {
                        close()
                        Tutorial.open()
                    },
                    modifier = Modifier.testTag("whats_new_tutorial")
                ) { Text("See the tutorial") }
            }
        } else {
            null
        }
    )
}

/** Settings > About: every published update with its features and fixes, loaded on request. */
@Composable
fun PastUpdatesCard(modifier: Modifier = Modifier) {
    val updater = rememberAppUpdater()
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var entries by remember { mutableStateOf<List<ReleaseEntry>?>(null) }
    var expanded by remember { mutableStateOf<Int?>(null) }

    Surface(
        shape = kudariShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.fillMaxWidth().testTag("settings_past_updates_card")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Rounded.History, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column(modifier = Modifier.weight(1f)) {
                    Text("Past updates", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "New features and bug fixes in each version",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            val list = entries
            when {
                loading -> LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                list == null -> {
                    error?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    OutlinedButton(
                        onClick = {
                            loading = true
                            error = null
                            scope.launch {
                                updater.fetchReleaseHistory().fold(
                                    onSuccess = { found ->
                                        entries = found
                                        expanded = found.firstOrNull()?.versionCode
                                    },
                                    onFailure = { e -> error = e.message ?: "Couldn't load past updates." }
                                )
                                loading = false
                            }
                        },
                        modifier = Modifier.testTag("settings_past_updates_show")
                    ) { Text("Show past updates") }
                }
                list.isEmpty() -> Text("No updates published yet.", style = MaterialTheme.typography.bodySmall)
                else -> list.forEach { entry ->
                    val open = expanded == entry.versionCode
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { expanded = if (open) null else entry.versionCode }
                            .padding(vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = buildString {
                                    append(entry.versionName)
                                    if (entry.versionCode == BuildConfig.VERSION_CODE) append(" (installed)")
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                entry.publishedDate,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Icon(
                                if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = if (open) "Hide" else "Show"
                            )
                        }
                        if (open) {
                            if (entry.notes.isEmpty) {
                                Text(
                                    "No notes for this version.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                ReleaseNotesSections(entry.notes)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** "New features" and "Bug fixes" as two short bulleted lists, then anything else. */
@Composable
fun ReleaseNotesSections(notes: ReleaseNotes, modifier: Modifier = Modifier) {
    if (notes.isEmpty) return
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        NotesSection("New features", notes.features)
        NotesSection("Bug fixes", notes.fixes)
        NotesSection(if (notes.features.isEmpty() && notes.fixes.isEmpty()) null else "Other changes", notes.other)
    }
}

@Composable
private fun NotesSection(title: String?, items: List<String>) {
    if (items.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (title != null) {
            Text(
                title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
        }
        items.forEach { item ->
            Text("•  $item", style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun formatMegabytes(bytes: Long): String = "%.0f MB".format(java.util.Locale.US, bytes / 1_000_000.0)

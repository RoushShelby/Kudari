package com.kudari.app.ui.components

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kudari.app.data.DriveBackupClient
import com.kudari.app.data.DriveConsentRequiredException
import com.kudari.app.data.DriveFolder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Lets the driver browse their Google Drive and choose (or create) the folder Kudari backs up to.
 * [onFolderPicked] receives the folder id and a readable path like "My Drive / Cars / Kudari".
 */
@Composable
fun DriveFolderPickerDialog(
    onFolderPicked: (folderId: String, folderPath: String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val client = remember(context) { DriveBackupClient(context) }

    // Breadcrumb trail; the first entry is the top of My Drive.
    val trail = remember { mutableStateListOf(DriveFolder(DriveBackupClient.ROOT_FOLDER_ID, "My Drive")) }
    var folders by remember { mutableStateOf<List<DriveFolder>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var newFolderName by remember { mutableStateOf("") }
    var creatingFolder by remember { mutableStateOf(false) }
    var reloadTick by remember { mutableIntStateOf(0) }

    val consentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            reloadTick += 1
        } else {
            loading = false
            error = "Kudari needs access to Google Drive to save backups there."
        }
    }

    suspend fun <T> withDrive(block: suspend (token: String) -> T): T? {
        return try {
            block(client.requireAccessToken())
        } catch (e: CancellationException) {
            throw e
        } catch (e: DriveConsentRequiredException) {
            val pending = e.pendingIntent
            if (pending != null) {
                consentLauncher.launch(IntentSenderRequest.Builder(pending.intentSender).build())
            } else {
                error = "Google Drive access expired. Sign out and sign in again."
            }
            null
        } catch (e: Exception) {
            error = e.localizedMessage ?: "Could not reach Google Drive."
            null
        }
    }

    val current = trail.last()
    LaunchedEffect(current.id, reloadTick) {
        loading = true
        error = null
        val result = withDrive { token -> client.listFolders(token, current.id) }
        if (result != null) folders = result
        loading = false
    }

    val pathLabel = trail.joinToString(" / ") { it.name }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Folder, contentDescription = null) },
        title = { Text("Where should Kudari back up?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Name a backup folder, or pick one Kudari made before. Your drives and settings are saved there as kudari_backup.json. You can move the folder anywhere in Google Drive later and backups will follow it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (trail.size > 1) {
                        IconButton(onClick = { trail.removeAt(trail.lastIndex) }) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Up one folder")
                        }
                    }
                    Text(
                        text = pathLabel,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
                HorizontalDivider()
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 300.dp)
                ) {
                    when {
                        loading -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                        error != null -> Column(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = error.orEmpty(),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall
                            )
                            TextButton(onClick = { reloadTick += 1 }) { Text("Try again") }
                        }
                        folders.isEmpty() -> Text(
                            text = "No Kudari folders here yet. Create one below, e.g. Kudari Backups.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.align(Alignment.Center)
                        )
                        else -> LazyColumn(modifier = Modifier.testTag("drive_folder_list")) {
                            items(folders, key = { it.id }) { folder ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { trail.add(folder) }
                                        .padding(vertical = 10.dp, horizontal = 4.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.Folder,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        text = folder.name,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(
                                        Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newFolderName,
                        onValueChange = { newFolderName = it.take(80) },
                        singleLine = true,
                        placeholder = { Text("New folder, e.g. Kudari Backups") },
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        enabled = newFolderName.isNotBlank() && !creatingFolder,
                        onClick = {
                            val name = newFolderName.trim()
                            creatingFolder = true
                            scope.launch {
                                val created = withDrive { token -> client.createFolder(token, name, current.id) }
                                creatingFolder = false
                                if (created != null) {
                                    newFolderName = ""
                                    trail.add(created)
                                }
                            }
                        }
                    ) {
                        Icon(Icons.Rounded.CreateNewFolder, contentDescription = "Create folder")
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !loading && error == null,
                onClick = { onFolderPicked(current.id, pathLabel) },
                modifier = Modifier.testTag("drive_folder_confirm")
            ) {
                Text("Back up here")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Not now") }
        }
    )
}

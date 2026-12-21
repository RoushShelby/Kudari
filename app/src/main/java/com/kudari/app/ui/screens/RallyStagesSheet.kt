package com.kudari.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kudari.app.data.GpxCodec
import com.kudari.app.data.SavedStage
import com.kudari.app.navigation.CalloutTiming
import com.kudari.app.navigation.formatStageTime
import com.kudari.app.ui.components.ShareFiles
import com.kudari.app.ui.theme.TelemetryNumberStyle
import com.kudari.app.ui.theme.kudariShape
import com.kudari.app.ui.viewmodel.DriveSessionUiState
import com.kudari.app.ui.viewmodel.KudariViewModel

/**
 * Rally stages: save the start and finish set by long-pressing the map, run saved stages
 * (with automatic corner calls and a ghost of the best run), pick how early calls come, and
 * move stages in and out as GPX.
 */
@Composable
fun RallyStagesSheet(
    session: DriveSessionUiState,
    viewModel: KudariViewModel,
    calloutTiming: CalloutTiming,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    var newName by rememberSaveable { mutableStateOf("") }
    var renaming by remember { mutableStateOf<SavedStage?>(null) }
    var deleting by remember { mutableStateOf<SavedStage?>(null) }
    var replaying by remember { mutableStateOf<SavedStage?>(null) }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val xml = runCatching {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }
            }.getOrNull()
            if (xml.isNullOrBlank()) {
                viewModel.showMessage("Couldn't read that file.")
            } else {
                val name = uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.') ?: "Imported stage"
                viewModel.importStageGpx(xml, name)
            }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("rally_stages_sheet"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "header") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "PACE NOTES · ${session.savedStages.size} SAVED",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text("Rally stages", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                }
                TextButton(onClick = onClose) { Text("Done") }
            }
        }

        item(key = "current") {
            Surface(
                shape = kudariShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!session.stageMode) {
                        Text("New stage", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "Long-press the map to drop a start line, then again for the finish. " +
                                "Every corner on the route is called like a co-driver would.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        val active = session.savedStages.firstOrNull { it.id == session.activeStageId }
                        Text(
                            text = active?.name ?: "Unsaved stage",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (active == null) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = newName,
                                    onValueChange = { newName = it.take(40) },
                                    placeholder = { Text("Stage name") },
                                    singleLine = true,
                                    shape = kudariShape(10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("stage_name_field")
                                )
                                Button(
                                    onClick = {
                                        viewModel.saveCurrentStage(newName.trim())
                                        newName = ""
                                    },
                                    shape = kudariShape(10.dp),
                                    modifier = Modifier.testTag("save_stage_button")
                                ) { Text("Save") }
                            }
                        } else {
                            Text(
                                text = active.bestTimeMs?.let { "Best ${formatStageTime(it)} · ${active.runs} run${if (active.runs == 1) "" else "s"}" }
                                    ?: "No timed run yet",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(
                            onClick = { viewModel.clearCustomStage() },
                            shape = kudariShape(10.dp)
                        ) { Text("Clear start and finish") }
                    }
                }
            }
        }

        item(key = "timing") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Callout timing", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    CalloutTiming.entries.forEach { timing ->
                        val selected = timing == calloutTiming
                        Surface(
                            onClick = { viewModel.setCalloutTiming(timing) },
                            shape = RoundedCornerShape(8.dp),
                            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("callout_${timing.name.lowercase()}")
                        ) {
                            Text(
                                text = timing.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (selected) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                modifier = Modifier.padding(vertical = 9.dp).fillMaxWidth(),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                        }
                    }
                }
                Text(
                    text = "How far before each corner its call comes. Applies to directions too.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item(key = "saved_header") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Saved stages",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = { importLauncher.launch(arrayOf("application/gpx+xml", "application/xml", "text/xml", "application/octet-stream", "*/*")) },
                    modifier = Modifier.testTag("import_gpx_button")
                ) {
                    Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text("  Import GPX")
                }
            }
        }
        if (session.savedStages.isEmpty()) {
            item(key = "empty") {
                Text(
                    text = "No saved stages yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        items(session.savedStages, key = { it.id }) { stage ->
            Surface(
                shape = kudariShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    1.dp,
                    if (stage.id == session.activeStageId) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                )
            ) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            stage.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stage.bestTimeMs?.let { "Best ${formatStageTime(it)}" } ?: "Not run yet",
                            style = TelemetryNumberStyle.copy(fontSize = MaterialTheme.typography.labelSmall.fontSize),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { viewModel.loadStage(stage); onClose() }) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = "Load ${stage.name}")
                    }
                    if (stage.bestTrace.size >= 2 && stage.lastTrace.size >= 2) {
                        IconButton(onClick = { replaying = stage }, modifier = Modifier.testTag("stage_replay_${stage.id}")) {
                            Icon(Icons.Rounded.Compare, contentDescription = "Replay best against latest", modifier = Modifier.size(18.dp))
                        }
                    }
                    IconButton(onClick = { renaming = stage }) {
                        Icon(Icons.Rounded.Edit, contentDescription = "Rename", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = {
                        ShareFiles.shareText(
                            context,
                            GpxCodec.stageToGpx(stage),
                            ShareFiles.safeName(stage.name) + ".gpx",
                            "application/gpx+xml"
                        )
                    }) {
                        Icon(Icons.Rounded.FileDownload, contentDescription = "Export GPX", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = { deleting = stage }) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Delete", modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }

    replaying?.let { stage -> StageReplayDialog(stage = stage, onDismiss = { replaying = null }) }
    renaming?.let { stage ->
        var text by remember(stage.id) { mutableStateOf(stage.name) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Rename stage") },
            text = {
                OutlinedTextField(value = text, onValueChange = { text = it.take(40) }, singleLine = true)
            },
            confirmButton = {
                TextButton(onClick = {
                    if (text.isNotBlank()) viewModel.renameStage(stage.id, text.trim())
                    renaming = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel") } }
        )
    }
    deleting?.let { stage ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete ${stage.name}?") },
            text = { Text("Its best time and runs are deleted too.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteStage(stage.id)
                    deleting = null
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } }
        )
    }
}

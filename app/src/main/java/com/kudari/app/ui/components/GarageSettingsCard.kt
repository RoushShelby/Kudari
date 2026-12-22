package com.kudari.app.ui.components

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kudari.app.data.garage.GarageCarEntity
import com.kudari.app.data.garage.GarageRepository
import com.kudari.app.data.garage.MapMarkerMode
import com.kudari.app.ui.theme.kudariShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Early Garage test entry (Settings > Fun): add a car from a picture with a plain background,
 * pick which car is being driven, and choose the map marker. The full Garage screen comes later.
 */
@Composable
fun GarageSettingsCard() {
    val context = LocalContext.current
    val repo = remember { GarageRepository(context) }
    val scope = rememberCoroutineScope()
    val cars by repo.observeCars().collectAsStateWithLifecycle(initialValue = emptyList())
    // Bumped after each change so the active car and marker choice are read again.
    var revision by remember { mutableIntStateOf(0) }
    val activeId = remember(revision) { repo.store.activeCarId }
    val markerMode = remember(revision) { repo.store.markerMode }

    var pickedUri by remember { mutableStateOf<Uri?>(null) }
    var name by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<GarageCarEntity?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            pickedUri = uri
            name = ""
            message = null
        }
    }

    Surface(
        shape = kudariShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("garage_settings_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.DirectionsCar, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.padding(start = 10.dp)) {
                    Text("Garage (early test)", fontWeight = FontWeight.SemiBold)
                    Text(
                        "Add a picture of your car on a plain one-color background. Kudari cuts it out and uses it as your map marker.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            cars.forEach { car ->
                GarageCarRow(
                    car = car,
                    repo = repo,
                    revision = revision,
                    active = car.id == activeId,
                    onSelect = {
                        scope.launch {
                            repo.setActiveCar(car.id)
                            revision++
                        }
                    },
                    onDelete = { deleting = car }
                )
            }

            if (cars.isNotEmpty()) {
                Text("Map marker", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MarkerChoice("My car", markerMode == MapMarkerMode.CAR, "garage_marker_car") {
                        scope.launch { repo.setMarkerMode(MapMarkerMode.CAR); revision++ }
                    }
                    MarkerChoice("Classic dot", markerMode == MapMarkerMode.DOT, "garage_marker_dot") {
                        scope.launch { repo.setMarkerMode(MapMarkerMode.DOT); revision++ }
                    }
                }
            }

            message?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }

            OutlinedButton(
                onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                enabled = !working,
                modifier = Modifier.testTag("garage_add_car")
            ) {
                if (working) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null)
                }
                Text("Add a car", modifier = Modifier.padding(start = 8.dp))
            }
        }
    }

    pickedUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { pickedUri = null },
            shape = kudariShape(12.dp),
            title = { Text("Name this car", fontWeight = FontWeight.SemiBold) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    singleLine = true,
                    placeholder = { Text("My car") },
                    modifier = Modifier.testTag("garage_car_name")
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pickedUri = null
                    working = true
                    scope.launch {
                        message = when (repo.addCarFromImage(uri, name)) {
                            is GarageRepository.AddResult.Added -> null
                            GarageRepository.AddResult.NoPlainBackground ->
                                "That picture doesn't have a plain one-color background to cut the car out of."
                            GarageRepository.AddResult.NoCarFound ->
                                "Kudari couldn't find a car on that background."
                            GarageRepository.AddResult.CouldNotRead -> "Kudari couldn't open that picture."
                        }
                        working = false
                        revision++
                    }
                }) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { pickedUri = null }) { Text("Cancel") } }
        )
    }

    deleting?.let { car ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            shape = kudariShape(12.dp),
            title = { Text("Remove ${car.name}?", fontWeight = FontWeight.SemiBold) },
            text = { Text("Its picture is deleted. Drives you logged with it stay in your history.") },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    scope.launch { repo.deleteCar(car.id); revision++ }
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun GarageCarRow(
    car: GarageCarEntity,
    repo: GarageRepository,
    revision: Int,
    active: Boolean,
    onSelect: () -> Unit,
    onDelete: () -> Unit
) {
    val art by produceState<ImageBitmap?>(initialValue = null, car.id, revision) {
        value = withContext(Dispatchers.IO) {
            runCatching { BitmapFactory.decodeFile(repo.artFile(car.id).path)?.asImageBitmap() }.getOrNull()
        }
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect)
            .testTag("garage_car_${car.id}")
    ) {
        Icon(
            if (active) Icons.Rounded.RadioButtonChecked else Icons.Rounded.RadioButtonUnchecked,
            contentDescription = if (active) "Driving this car" else "Drive this car",
            tint = MaterialTheme.colorScheme.primary
        )
        Box(Modifier.padding(horizontal = 10.dp).width(96.dp), contentAlignment = Alignment.Center) {
            art?.let { Image(it, contentDescription = car.name, modifier = Modifier.size(width = 96.dp, height = 56.dp)) }
        }
        Text(car.name, modifier = Modifier.weight(1f), fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
        IconButton(onClick = onDelete) {
            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove ${car.name}")
        }
    }
}

@Composable
private fun MarkerChoice(label: String, selected: Boolean, tag: String, onClick: () -> Unit) {
    Surface(
        shape = kudariShape(10.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .clickable(onClick = onClick)
            .testTag(tag)
    ) {
        Text(label, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
    }
}

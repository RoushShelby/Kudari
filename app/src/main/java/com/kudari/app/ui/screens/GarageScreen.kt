package com.kudari.app.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kudari.app.data.garage.GarageBackground
import com.kudari.app.data.garage.GarageCarEntity
import com.kudari.app.data.garage.GarageCarMetrics
import com.kudari.app.data.garage.GaragePreset
import com.kudari.app.data.garage.GarageRepository
import com.kudari.app.data.garage.MapMarkerMode
import com.kudari.app.data.garage.placeGarageCar
import com.kudari.app.ui.theme.ElectricCyan
import com.kudari.app.ui.theme.RallyFontFamily
import com.kudari.app.ui.theme.kudariShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

private val GarageInk = Color(0xFF09090B)
private val GaragePanel = Color(0xFF18181B)
private val GarageLine = Color(0xFF3F3F46)
private val GarageMuted = Color(0xFFA1A1AA)

/** A car picture ready to draw, with where the car sits inside it. */
private class CarArt(val image: ImageBitmap, val metrics: GarageCarMetrics)

private fun Bitmap.toCarArt(): CarArt? {
    val px = IntArray(width * height)
    getPixels(px, 0, width, 0, 0, width, height)
    val metrics = GarageCarMetrics.of(px, width, height) ?: return null
    return CarArt(asImageBitmap(), metrics)
}

private fun loadAssetBitmap(context: Context, path: String): Bitmap? =
    runCatching { context.assets.open(path).use { BitmapFactory.decodeStream(it) } }.getOrNull()

@Composable
private fun rememberAssetImage(path: String): ImageBitmap? {
    val context = LocalContext.current
    val image by produceState<ImageBitmap?>(null, path) {
        value = withContext(Dispatchers.IO) { loadAssetBitmap(context, path)?.asImageBitmap() }
    }
    return image
}

@Composable
private fun rememberPresetArt(preset: GaragePreset): CarArt? {
    val context = LocalContext.current
    val art by produceState<CarArt?>(null, preset.key) {
        value = withContext(Dispatchers.Default) { loadAssetBitmap(context, preset.assetPath)?.toCarArt() }
    }
    return art
}

@Composable
private fun rememberCarArt(file: File, revision: Long): CarArt? {
    val art by produceState<CarArt?>(null, file.path, revision) {
        value = withContext(Dispatchers.Default) {
            runCatching { BitmapFactory.decodeFile(file.path)?.toCarArt() }.getOrNull()
        }
    }
    return art
}

/** A Garage scene: the chosen background with the car standing in its spot. */
@Composable
private fun GarageScene(
    background: GarageBackground,
    art: CarArt?,
    modifier: Modifier = Modifier
) {
    val scene = rememberAssetImage(background.assetPath)
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .background(GaragePanel)
    ) {
        scene?.let { drawFitted(it) }
        if (art != null) {
            val place = placeGarageCar(
                background = background,
                sceneWidth = size.width,
                sceneHeight = size.height,
                pictureWidth = art.image.width,
                pictureHeight = art.image.height,
                metrics = art.metrics
            )
            drawImage(
                image = art.image,
                dstOffset = IntOffset(place.carLeft.roundToInt(), place.carTop.roundToInt()),
                dstSize = IntSize(place.carWidth.roundToInt(), place.carHeight.roundToInt()),
                filterQuality = FilterQuality.High
            )
        }
    }
}

/** Draws [image] to fill the canvas, cropping whatever doesn't fit (the scenes are already 16:9). */
private fun DrawScope.drawFitted(image: ImageBitmap) {
    val scale = maxOf(size.width / image.width, size.height / image.height)
    val w = image.width * scale
    val h = image.height * scale
    drawImage(
        image = image,
        dstOffset = IntOffset(((size.width - w) / 2).roundToInt(), ((size.height - h) / 2).roundToInt()),
        dstSize = IntSize(w.roundToInt(), h.roundToInt()),
        filterQuality = FilterQuality.Medium
    )
}

/** Opens the Garage full screen over whatever is showing. */
@Composable
fun GarageDialog(onClose: () -> Unit) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(color = GarageInk, modifier = Modifier.fillMaxSize()) {
            GarageScreen(onClose = onClose)
        }
    }
}

@Composable
fun GarageScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val repo = remember { GarageRepository(context) }
    val scope = rememberCoroutineScope()
    val cars by repo.observeCars().collectAsStateWithLifecycle(initialValue = emptyList())
    val totals by repo.observeTotals().collectAsStateWithLifecycle(initialValue = emptyList())
    var revision by remember { mutableIntStateOf(0) }
    val activeId = remember(revision, cars) { repo.store.activeCarId }
    val markerMode = remember(revision) { repo.store.markerMode }
    var adding by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<GarageCarEntity?>(null) }
    var renaming by remember { mutableStateOf<GarageCarEntity?>(null) }

    val active = cars.firstOrNull { it.id == activeId } ?: cars.lastOrNull()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("garage_screen"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose, modifier = Modifier.testTag("garage_close")) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
            Text(
                "GARAGE",
                color = Color.White,
                fontFamily = RallyFontFamily,
                fontWeight = FontWeight.ExtraBold,
                fontStyle = FontStyle.Italic,
                fontSize = 28.sp
            )
        }

        if (active == null) {
            EmptyGarage(onAdd = { adding = true })
        } else {
            val total = totals.firstOrNull { it.vehicleId == active.id }
            HeroCard(
                car = active,
                art = rememberCarArt(repo.artFile(active.id), active.updatedAtMs),
                drives = total?.drives ?: 0,
                miles = (total?.distanceMeters ?: 0.0) / 1609.344,
                isDriving = active.id == activeId,
                onBackground = { bg -> scope.launch { repo.setBackground(active.id, bg) } },
                onRename = { renaming = active },
                onDelete = { deleting = active }
            )

            val others = cars.filter { it.id != active.id }
            if (others.isNotEmpty()) {
                Text("Your other cars", color = GarageMuted, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    others.forEach { car ->
                        SmallCarCard(
                            car = car,
                            art = rememberCarArt(repo.artFile(car.id), car.updatedAtMs),
                            onClick = { scope.launch { repo.setActiveCar(car.id); revision++ } }
                        )
                    }
                }
            }

            Text("Map marker", color = GarageMuted, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GarageChip("My car", markerMode == MapMarkerMode.CAR, "garage_marker_car") {
                    scope.launch { repo.setMarkerMode(MapMarkerMode.CAR); revision++ }
                }
                GarageChip("Classic dot", markerMode == MapMarkerMode.DOT, "garage_marker_dot") {
                    scope.launch { repo.setMarkerMode(MapMarkerMode.DOT); revision++ }
                }
            }

            Button(
                onClick = { adding = true },
                colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = Color.White),
                shape = kudariShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("garage_add_car")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null)
                Text("Add a car", modifier = Modifier.padding(start = 8.dp), fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(12.dp))
    }

    if (adding) {
        AddCarDialog(
            repo = repo,
            onDone = {
                adding = false
                revision++
            },
            onDismiss = { adding = false }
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

    renaming?.let { car ->
        var name by remember(car.id) { mutableStateOf(car.name) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            shape = kudariShape(12.dp),
            title = { Text("Rename car", fontWeight = FontWeight.SemiBold) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    singleLine = true,
                    modifier = Modifier.testTag("garage_rename_field")
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    renaming = null
                    scope.launch { repo.renameCar(car.id, name) }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun EmptyGarage(onAdd: () -> Unit) {
    val sample = rememberPresetArt(GaragePreset(GaragePreset.Body.HATCH, GaragePreset.Paint.RED))
    Surface(color = GaragePanel, shape = kudariShape(16.dp), border = BorderStroke(1.dp, GarageLine)) {
        Column {
            GarageScene(GarageBackground.RALLY, sample, Modifier.clip(kudariShape(16.dp)))
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Your Garage is empty",
                    color = Color.White,
                    fontFamily = RallyFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontStyle = FontStyle.Italic,
                    fontSize = 22.sp
                )
                Text(
                    "Pick a car to drive. It shows on its own card and as your marker on the map.",
                    color = GarageMuted
                )
                Button(
                    onClick = onAdd,
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = Color.White),
                    shape = kudariShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("garage_add_first_car")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null)
                    Text("Add a car", modifier = Modifier.padding(start = 8.dp), fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun HeroCard(
    car: GarageCarEntity,
    art: CarArt?,
    drives: Int,
    miles: Double,
    isDriving: Boolean,
    onBackground: (GarageBackground) -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    val background = GarageBackground.fromKey(car.backgroundKey)
    Surface(
        color = GaragePanel,
        shape = kudariShape(16.dp),
        border = BorderStroke(1.dp, GarageLine),
        modifier = Modifier.testTag("garage_hero_card")
    ) {
        Column {
            Box {
                GarageScene(background, art, Modifier.clip(kudariShape(16.dp)))
                if (isDriving) {
                    Text(
                        "DRIVING",
                        color = Color.White,
                        fontFamily = RallyFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontStyle = FontStyle.Italic,
                        fontSize = 13.sp,
                        modifier = Modifier
                            .padding(10.dp)
                            .background(ElectricCyan, kudariShape(6.dp))
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        car.name.uppercase(Locale.getDefault()),
                        color = Color.White,
                        fontFamily = RallyFontFamily,
                        fontWeight = FontWeight.ExtraBold,
                        fontStyle = FontStyle.Italic,
                        fontSize = 24.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onRename, modifier = Modifier.testTag("garage_rename")) {
                        Icon(Icons.Rounded.Edit, contentDescription = "Rename", tint = GarageMuted)
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.testTag("garage_delete")) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove car", tint = GarageMuted)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Stat(String.format(Locale.US, "%,.0f", miles), "MILES")
                    Stat(drives.toString(), "DRIVES")
                }
                Text("Background", color = GarageMuted, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GarageBackground.entries.forEach { bg ->
                        GarageChip(bg.label, bg == background, "garage_bg_${bg.key}") { onBackground(bg) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Stat(value: String, label: String) {
    Column {
        Text(
            value,
            color = ElectricCyan,
            fontFamily = RallyFontFamily,
            fontWeight = FontWeight.ExtraBold,
            fontStyle = FontStyle.Italic,
            fontSize = 26.sp
        )
        Text(label, color = GarageMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SmallCarCard(car: GarageCarEntity, art: CarArt?, onClick: () -> Unit) {
    Surface(
        color = GaragePanel,
        shape = kudariShape(12.dp),
        border = BorderStroke(1.dp, GarageLine),
        modifier = Modifier
            .width(180.dp)
            .clickable(onClick = onClick)
            .testTag("garage_car_${car.id}")
    ) {
        Column {
            GarageScene(GarageBackground.fromKey(car.backgroundKey), art, Modifier.clip(kudariShape(12.dp)))
            Text(
                car.name,
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
            )
        }
    }
}

@Composable
private fun GarageChip(label: String, selected: Boolean, tag: String, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(kudariShape(10.dp))
            .background(if (selected) ElectricCyan else GaragePanel)
            .border(1.dp, if (selected) ElectricCyan else GarageLine, kudariShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .testTag(tag)
    ) {
        if (selected) {
            Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(label, color = Color.White, fontWeight = FontWeight.SemiBold)
    }
}

/** Pick a body style, a paint color and a scene, or bring your own picture. */
@Composable
private fun AddCarDialog(repo: GarageRepository, onDone: () -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var body by remember { mutableStateOf(GaragePreset.Body.HATCH) }
    var paint by remember { mutableStateOf(GaragePreset.Paint.RED) }
    var background by remember { mutableStateOf(GarageBackground.DEFAULT) }
    var name by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val preset = GaragePreset(body, paint)
    val art = rememberPresetArt(preset)

    fun finish(result: GarageRepository.AddResult) {
        working = false
        message = when (result) {
            is GarageRepository.AddResult.Added -> null
            GarageRepository.AddResult.NoPlainBackground ->
                "That picture doesn't have a plain one-color background to cut the car out of."
            GarageRepository.AddResult.NoCarFound -> "Kudari couldn't find a car on that background."
            GarageRepository.AddResult.CouldNotRead -> "Kudari couldn't open that picture."
        }
        if (result is GarageRepository.AddResult.Added) onDone()
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) {
            working = true
            message = null
            scope.launch { finish(repo.addCarFromImage(uri, name, background)) }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(color = GarageInk, modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .testTag("garage_add_dialog"),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
                    }
                    Text(
                        "ADD A CAR",
                        color = Color.White,
                        fontFamily = RallyFontFamily,
                        fontWeight = FontWeight.ExtraBold,
                        fontStyle = FontStyle.Italic,
                        fontSize = 24.sp
                    )
                }

                GarageScene(background, art, Modifier.clip(kudariShape(16.dp)))

                Text("Body", color = GarageMuted, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GaragePreset.Body.entries.forEach { b ->
                        GarageChip(b.label, b == body, "garage_body_${b.key}") { body = b }
                    }
                }

                Text("Paint", color = GarageMuted, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    GaragePreset.Paint.entries.forEach { p ->
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(Color(p.swatch))
                                .border(3.dp, if (p == paint) Color.White else Color.Transparent, CircleShape)
                                .clickable { paint = p }
                                .testTag("garage_paint_${p.key}")
                        ) {
                            if (p == paint) Icon(Icons.Rounded.Check, contentDescription = p.label, tint = Color.White)
                        }
                    }
                }

                Text("Background", color = GarageMuted, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GarageBackground.entries.forEach { bg ->
                        GarageChip(bg.label, bg == background, "garage_add_bg_${bg.key}") { background = bg }
                    }
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    singleLine = true,
                    label = { Text("Name") },
                    placeholder = { Text(preset.defaultName) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("garage_car_name")
                )

                message?.let { Text(it, color = MaterialTheme.colorScheme.error) }

                Button(
                    onClick = {
                        working = true
                        message = null
                        scope.launch { finish(repo.addPresetCar(preset, name, background)) }
                    },
                    enabled = !working,
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = Color.White),
                    shape = kudariShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("garage_add_preset")
                ) {
                    if (working) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                    } else {
                        Text("Add to Garage", fontWeight = FontWeight.Bold)
                    }
                }

                Text(
                    "Or use your own picture: a car on a plain one-color background, like the ones the Gemini app makes.",
                    color = GarageMuted
                )
                OutlinedButton(
                    onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    enabled = !working,
                    shape = kudariShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("garage_add_own")
                ) {
                    Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, tint = Color.White)
                    Text("Use my own picture", color = Color.White, modifier = Modifier.padding(start = 8.dp))
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Tune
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kudari.app.AppContainer
import com.kudari.app.data.garage.GarageAchievement
import com.kudari.app.data.garage.GarageBackground
import com.kudari.app.data.garage.GarageCarEntity
import com.kudari.app.data.garage.GarageCarMetrics
import com.kudari.app.data.garage.GarageCarPart
import com.kudari.app.data.garage.GarageCarProgress
import com.kudari.app.data.garage.GarageLayout
import com.kudari.app.data.garage.GaragePreset
import com.kudari.app.data.garage.GarageRank
import com.kudari.app.data.garage.GarageRepository
import com.kudari.app.data.garage.GarageSection
import com.kudari.app.data.garage.GarageXp
import com.kudari.app.data.garage.GeminiHandoff
import com.kudari.app.data.garage.IncomingCarPicture
import com.kudari.app.data.garage.MapMarkerMode
import com.kudari.app.data.garage.SceneCrop
import com.kudari.app.data.garage.placeGarageCar
import com.kudari.app.data.roads.RoadBookRepository
import com.kudari.app.ui.components.HoldRotation
import com.kudari.app.ui.components.RankIcon
import com.kudari.app.ui.theme.GeistFontFamily
import com.kudari.app.ui.theme.RallyFontFamily
import com.kudari.app.ui.theme.RallyLabelStyle
import com.kudari.app.ui.theme.RallyNumberStyle
import com.kudari.app.ui.theme.isRallyUi
import com.kudari.app.ui.theme.kudariShape
import java.lang.ref.WeakReference
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.floor
import kotlin.math.roundToInt

internal val GarageInk @Composable get() = MaterialTheme.colorScheme.background
internal val GaragePanel @Composable get() = MaterialTheme.colorScheme.surface
internal val GarageLine @Composable get() = MaterialTheme.colorScheme.outlineVariant
internal val GarageMuted @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
internal val GarageText @Composable get() = MaterialTheme.colorScheme.onSurface
internal val GarageAccent @Composable get() = MaterialTheme.colorScheme.primary
internal val GarageOnAccent @Composable get() = MaterialTheme.colorScheme.onPrimary

// Slanted stage lettering in the Rally style, plain Geist in Minimal.
internal val GarageFont @Composable get() = if (isRallyUi) RallyFontFamily else GeistFontFamily
internal val GarageSlant @Composable get() = if (isRallyUi) FontStyle.Italic else FontStyle.Normal
internal val GarageLabel: TextStyle
    @Composable get() = if (isRallyUi) RallyLabelStyle else MaterialTheme.typography.labelLarge
internal val GarageNumber: TextStyle
    @Composable get() = if (isRallyUi) {
        RallyNumberStyle
    } else {
        TextStyle(
            fontFamily = GeistFontFamily,
            fontWeight = FontWeight.Bold,
            fontFeatureSettings = "tnum",
            letterSpacing = (-0.5).sp
        )
    }

/** Rally writes its headings in capitals; Minimal leaves them as they are. */
@Composable
internal fun garageCase(text: String): String = if (isRallyUi) text.uppercase(Locale.getDefault()) else text

/** A car picture ready to draw, with where the car sits inside it. */
internal class CarArt(val image: ImageBitmap, val metrics: GarageCarMetrics)

internal fun Bitmap.toCarArt(): CarArt? {
    val px = IntArray(width * height)
    getPixels(px, 0, width, 0, 0, width, height)
    val metrics = GarageCarMetrics.of(px, width, height) ?: return null
    return CarArt(asImageBitmap(), metrics)
}

private fun loadAssetBitmap(context: Context, path: String): Bitmap? =
    runCatching { context.assets.open(path).use { BitmapFactory.decodeStream(it) } }.getOrNull()

/**
 * Pictures that some screen is showing right now, so a binder full of the same car reads it once.
 * They are held loosely: a picture nobody shows any more doesn't use memory.
 */
private class ShownPictures<T : Any> {
    private val held = ConcurrentHashMap<String, WeakReference<T>>()

    operator fun get(key: String): T? = held[key]?.get()

    inline fun getOrLoad(key: String, load: () -> T?): T? = get(key) ?: load()?.also { keep(key, it) }

    fun keep(key: String, picture: T) {
        held[key] = WeakReference(picture)
    }
}

private val shownPresets = ShownPictures<CarArt>()
private val shownScenes = ShownPictures<ImageBitmap>()

@Composable
internal fun rememberScene(background: GarageBackground): ImageBitmap? {
    val repo = rememberGarage()
    val ownRevision by GarageRepository.pictureRevision.collectAsStateWithLifecycle()
    val image by produceState(shownScenes[background.key], background, if (background == GarageBackground.OWN) ownRevision else 0) {
        value = withContext(Dispatchers.IO) {
            // The driver's own picture can change, so only the built-in ones are shared.
            if (background == GarageBackground.OWN) {
                repo.scene(background)?.asImageBitmap()
            } else {
                shownScenes.getOrLoad(background.key) { repo.scene(background)?.asImageBitmap() }
            }
        }
    }
    return image
}

@Composable
internal fun rememberPresetArt(preset: GaragePreset): CarArt? {
    val context = LocalContext.current
    val art by produceState(shownPresets[preset.key], preset.key) {
        value = withContext(Dispatchers.Default) {
            shownPresets.getOrLoad(preset.key) { loadAssetBitmap(context, preset.assetPath)?.toCarArt() }
        }
    }
    return art
}

@Composable
internal fun rememberCarArt(file: File, revision: Long): CarArt? {
    val art by produceState<CarArt?>(null, file.path, revision) {
        value = withContext(Dispatchers.Default) {
            runCatching { file.takeIf { it.isFile }?.let { BitmapFactory.decodeFile(it.path) }?.toCarArt() }.getOrNull()
        }
    }
    return art
}

/** A Garage scene: the chosen background with the car standing in the middle. */
@Composable
internal fun GarageScene(
    background: GarageBackground,
    art: CarArt?,
    modifier: Modifier = Modifier
) {
    val scene = rememberScene(background)
    GarageStage(art, modifier) { scene?.let { drawFitted(it) } }
}

/** A car standing in front of whatever [backdrop] draws. */
@Composable
internal fun GarageStage(art: CarArt?, modifier: Modifier = Modifier, backdrop: DrawScope.() -> Unit) {
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .background(GaragePanel)
    ) {
        backdrop()
        if (art != null) {
            val place = placeGarageCar(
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
internal fun DrawScope.drawFitted(image: ImageBitmap) {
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

@Composable
private fun rememberGarage(): GarageRepository {
    val context = LocalContext.current
    return remember { GarageRepository(context) }
}

/** The Garage tab: the car being driven with its level, and the driver's other cars. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GarageScreen(
    useMetric: Boolean,
    repo: GarageRepository = rememberGarage(),
    onChanged: () -> Unit = AppContainer.get(LocalContext.current).tripRepository::onGarageChanged,
    roads: RoadBookRepository = AppContainer.get(LocalContext.current).roadBook
) {
    val scope = rememberCoroutineScope()
    // Null until they are read, so a full Garage never flashes as empty or level 1.
    val loadedCars by remember(repo) { repo.observeCars() }.collectAsStateWithLifecycle(initialValue = null)
    val cars = loadedCars.orEmpty()
    val progress by remember(repo) { repo.observeProgress() }.collectAsStateWithLifecycle(initialValue = null)
    val incoming by IncomingCarPicture.pending.collectAsStateWithLifecycle()
    var sharedPicture by remember { mutableStateOf<Uri?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    val activeId = remember(revision, cars) { repo.store.activeCarId }
    val markerMode = remember(revision) { repo.store.markerMode }
    var adding by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<GarageCarEntity?>(null) }
    var renaming by remember { mutableStateOf<GarageCarEntity?>(null) }
    var chibiFor by remember { mutableStateOf<GarageCarEntity?>(null) }
    var layout by remember { mutableStateOf(repo.store.layout) }
    var customizing by remember { mutableStateOf(false) }
    var editingToy by remember { mutableStateOf(false) }

    val active = cars.firstOrNull { it.id == activeId } ?: cars.lastOrNull()

    LaunchedEffect(incoming) {
        if (incoming == null) return@LaunchedEffect
        sharedPicture = IncomingCarPicture.take()
        adding = true
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(GarageInk)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("garage_screen"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                garageCase("Garage"),
                color = GarageText,
                fontFamily = GarageFont,
                fontWeight = FontWeight.ExtraBold,
                fontStyle = GarageSlant,
                fontSize = 28.sp,
                modifier = Modifier.weight(1f)
            )
            if (cars.isNotEmpty()) {
                Text(garageCase(if (cars.size == 1) "1 car" else "${cars.size} cars"), style = GarageLabel, color = GarageMuted)
                IconButton(onClick = { customizing = true }, modifier = Modifier.testTag("garage_customize")) {
                    Icon(Icons.Rounded.Tune, contentDescription = "Customize", tint = GarageMuted)
                }
            }
        }

        if (active == null) {
            if (loadedCars != null) EmptyGarage(onAdd = { adding = true })
        } else {
            HeroCard(
                repo = repo,
                car = active,
                art = rememberCarArt(repo.artFile(active.id), active.updatedAtMs),
                progress = progress?.let { it[active.id] ?: GarageXp.EMPTY },
                useMetric = useMetric,
                layout = layout,
                isDriving = active.id == activeId,
                onBackground = { bg -> scope.launch { repo.setBackground(active.id, bg); onChanged() } },
                onChanged = onChanged,
                onChibi = { chibiFor = active },
                onRename = { renaming = active },
                onDelete = { deleting = active }
            )
        }
        if (loadedCars != null) {
            layout.shownSections.forEach { section ->
                key(section) {
                    when (section) {
                        GarageSection.OTHER_CARS -> if (active != null) {
                            val others = cars.filter { it.id != active.id }
                            if (others.isNotEmpty()) {
                                Text("Your other cars", color = GarageMuted, fontWeight = FontWeight.SemiBold)
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    others.forEach { car ->
                                        SmallCarCard(
                                            repo = repo,
                                            car = car,
                                            art = rememberCarArt(repo.artFile(car.id), car.updatedAtMs),
                                            level = progress?.let { (it[car.id] ?: GarageXp.EMPTY).level },
                                            onClick = { scope.launch { repo.setActiveCar(car.id); revision++; onChanged() } }
                                        )
                                    }
                                }
                            }
                        }
                        GarageSection.ACHIEVEMENTS -> if (active != null) AchievementsSection(repo.store.achievements)
                        GarageSection.ROAD_BOOK -> if (active != null) RoadBookRow(roads, cars, useMetric)
                        GarageSection.MAP_MARKER -> if (active != null) {
                            Text("Map marker", color = GarageMuted, fontWeight = FontWeight.SemiBold)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                GarageChip("Toy car", markerMode == MapMarkerMode.TOY, "garage_marker_toy") {
                                    scope.launch { repo.setMarkerMode(MapMarkerMode.TOY); revision++ }
                                }
                                GarageChip("Badge", markerMode == MapMarkerMode.BADGE, "garage_marker_badge") {
                                    scope.launch { repo.setMarkerMode(MapMarkerMode.BADGE); revision++ }
                                }
                                GarageChip("Rally arrow", markerMode == MapMarkerMode.ARROW, "garage_marker_arrow") {
                                    scope.launch { repo.setMarkerMode(MapMarkerMode.ARROW); revision++ }
                                }
                            }
                            if (markerMode == MapMarkerMode.TOY) {
                                TextButton(onClick = { editingToy = true }, modifier = Modifier.testTag("garage_edit_toy")) {
                                    Text("Edit toy car", color = GarageAccent)
                                }
                            }
                        }
                        GarageSection.ADD_CAR -> if (active != null) {
                            Button(
                                onClick = { adding = true },
                                colors = ButtonDefaults.buttonColors(containerColor = GarageAccent, contentColor = GarageOnAccent),
                                shape = kudariShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("garage_add_car")
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null)
                                Text("Add a car", modifier = Modifier.padding(start = 8.dp), fontWeight = FontWeight.Bold)
                            }
                        }
                        GarageSection.FRIENDS -> {
                            FriendsSection(
                                repo = repo,
                                cars = cars,
                                activeCar = active,
                                progress = progress,
                                useMetric = useMetric,
                                onChanged = onChanged
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }

    if (adding) {
        AddCarDialog(
            repo = repo,
            sharedPicture = sharedPicture,
            onDone = {
                adding = false
                sharedPicture = null
                revision++
                onChanged()
            },
            onDismiss = {
                adding = false
                sharedPicture = null
            }
        )
    }

    chibiFor?.let { car ->
        AddCarDialog(
            repo = repo,
            sharedPicture = null,
            chibiFor = car,
            onDone = {
                chibiFor = null
                onChanged()
            },
            onDismiss = { chibiFor = null }
        )
    }

    if (editingToy && active != null) ToyCarEditor(repo, active, onDismiss = { editingToy = false; onChanged() })

    if (customizing && active != null) {
        CustomizeGarage(
            repo = repo,
            car = active,
            art = rememberCarArt(repo.artFile(active.id), active.updatedAtMs),
            progress = progress?.let { it[active.id] ?: GarageXp.EMPTY },
            useMetric = useMetric,
            layout = layout,
            onLayout = {
                layout = it
                repo.store.layout = it
            },
            onDismiss = {
                customizing = false
                onChanged()
            }
        )
    }

    deleting?.let { car ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            shape = kudariShape(12.dp),
            title = { Text("Remove ${car.name}?", fontWeight = FontWeight.SemiBold) },
            text = { Text("Its picture, level and XP are deleted. Drives you logged with it stay in your history.") },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    scope.launch { repo.deleteCar(car.id); revision++; onChanged() }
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
                    scope.launch { repo.renameCar(car.id, name); onChanged() }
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
            GarageScene(GarageBackground.RALLY, sample, Modifier.insetPicture())
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Your Garage is empty",
                    color = GarageText,
                    fontFamily = GarageFont,
                    fontWeight = FontWeight.Bold,
                    fontStyle = GarageSlant,
                    fontSize = 22.sp
                )
                Text(
                    "Pick a car to drive. It levels up as you drive and shows as your marker on the map. " +
                        "Drives you already have count toward your first car.",
                    color = GarageMuted
                )
                Button(
                    onClick = onAdd,
                    colors = ButtonDefaults.buttonColors(containerColor = GarageAccent, contentColor = GarageOnAccent),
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

/** Which picture is on the front of the car's card. Tapping the picked one again changes it. */
@Composable
private fun PictureChoices(repo: GarageRepository, car: GarageCarEntity, onChibi: () -> Unit, onChanged: () -> Unit) {
    val scope = rememberCoroutineScope()
    fun showPhoto(on: Boolean) {
        scope.launch {
            repo.setPhotoFirst(car.id, on)
            onChanged()
        }
    }
    val pickPhoto = rememberCarPhotoPicker(repo) { picture, crop ->
        repo.savePhoto(car.id, picture, crop).also { if (it) showPhoto(true) }
    }
    Text("Picture", color = GarageMuted, fontWeight = FontWeight.SemiBold)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GarageChip("Chibi car", !car.photoFirst, "garage_show_chibi") {
            if (car.photoFirst && repo.hasChibi(car.id)) showPhoto(false) else onChibi()
        }
        GarageChip("Real photo", car.photoFirst, "garage_show_photo") {
            if (!car.photoFirst && repo.photoFile(car.id) != null) showPhoto(true) else pickPhoto()
        }
    }
    Text("To change it, tap the pencil on the picture.", color = GarageMuted)
    val pictures by GarageRepository.pictureRevision.collectAsStateWithLifecycle()
    val hasPhoto = remember(car.id, pictures) { repo.photoFile(car.id) != null }
    // The card only shows the picture that is picked, so the other one is deleted here.
    if (!car.photoFirst && hasPhoto) {
        TextButton(
            onClick = {
                scope.launch {
                    repo.removePhoto(car.id)
                    onChanged()
                }
            },
            modifier = Modifier.testTag("garage_photo_remove")
        ) { Text("Delete the real photo", color = GarageText) }
    }
}

/** Sets a card's picture in from the card's edge by a small gap, with rounded corners of its own. */
@Composable
private fun Modifier.insetPicture(): Modifier = this
    .padding(start = 6.dp, top = 6.dp, end = 6.dp)
    .clip(kudariShape(10.dp))

@Composable
private fun HeroCard(
    repo: GarageRepository,
    car: GarageCarEntity,
    art: CarArt?,
    progress: GarageCarProgress?,
    useMetric: Boolean,
    layout: GarageLayout,
    isDriving: Boolean,
    onBackground: (GarageBackground) -> Unit,
    onChanged: () -> Unit,
    onChibi: () -> Unit,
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
            val backLines = cardBackLines(
                driver = repo.store.driverName,
                handle = repo.store.social?.text,
                miles = progress?.miles ?: 0.0,
                sinceMs = progress?.firstDriveAtMs ?: car.createdAtMs,
                useMetric = useMetric
            )
            FlipCard(repo, car, art, backLines, onChanged, onChibi, Modifier.insetPicture()) {
                if (isDriving) {
                    Text(
                        garageCase("Driving"),
                        color = GarageOnAccent,
                        fontFamily = GarageFont,
                        fontWeight = FontWeight.Bold,
                        fontStyle = GarageSlant,
                        fontSize = 13.sp,
                        modifier = Modifier
                            .padding(10.dp)
                            .background(GarageAccent, kudariShape(6.dp))
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        garageCase(car.name),
                        color = GarageText,
                        fontFamily = GarageFont,
                        fontWeight = FontWeight.ExtraBold,
                        fontStyle = GarageSlant,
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
                val showLevel = layout.shows(GarageCarPart.LEVEL)
                if (progress == null) {
                    if (showLevel) Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(320.dp)
                    ) { CircularProgressIndicator(color = GarageAccent) }
                } else {
                    if (showLevel) LevelBlock(progress)
                    CarStats(progress, useMetric, layout)
                }
                if (layout.shows(GarageCarPart.BACKGROUNDS)) {
                    PictureChoices(repo, car, onChibi, onChanged)
                    if (!car.photoFirst) {
                        Text("Background", color = GarageMuted, fontWeight = FontWeight.SemiBold)
                        BackgroundChoices(background, art, "garage_bg", onBackground)
                    }
                }
            }
        }
    }
}

@Composable
private fun CarStats(progress: GarageCarProgress, useMetric: Boolean, layout: GarageLayout) {
    val stats = buildList {
        if (layout.shows(GarageCarPart.MILES)) add(garageDistance(progress.miles, useMetric) to if (useMetric) "Km" else "Miles")
        if (layout.shows(GarageCarPart.DRIVES)) add(String.format(Locale.US, "%,d", progress.drives) to "Drives")
        if (layout.shows(GarageCarPart.NEW_ROADS)) {
            add(garageDistance(progress.newRoadMiles, useMetric) to if (useMetric) "Km explored" else "Mi explored")
        }
    }
    if (stats.isEmpty()) return
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        stats.forEach { (value, label) -> GarageStat(value, label, Modifier.weight(1f)) }
    }
}

/** Whole miles or kilometers, rounded down so a goal never looks reached before it is. */
internal fun garageDistance(miles: Double, useMetric: Boolean): String =
    String.format(Locale.US, "%,d", floor(if (useMetric) miles * 1.609344 else miles).toLong())

private val GarageCarProgress.levelFraction: Float
    get() = if (atMaxLevel) 1f else (xpIntoLevel.toFloat() / xpForNextLevel).coerceIn(0f, 1f)

private val GarageCarProgress.xpText: String
    get() = if (atMaxLevel) {
        String.format(Locale.US, "%,d XP", xp)
    } else {
        String.format(Locale.US, "%,d / %,d XP", xpIntoLevel, xpForNextLevel)
    }

/** The rank's icon and name. */
@Composable
private fun RankLine(rank: GarageRank, modifier: Modifier = Modifier) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier
    ) {
        RankIcon(rank, Modifier.size(44.dp))
        Text(garageCase(rank.label), style = GarageLabel.copy(fontSize = 18.sp), color = GarageAccent)
    }
}

/**
 * A rounded rectangle traced clockwise from the left end of its top edge. With corners of half its
 * size it is a circle traced from the top.
 */
private fun levelTrack(bounds: Rect, corner: Float) = Path().apply {
    val turn = corner * 2
    moveTo(bounds.left + corner, bounds.top)
    lineTo(bounds.right - corner, bounds.top)
    arcTo(Rect(bounds.right - turn, bounds.top, bounds.right, bounds.top + turn), -90f, 90f, false)
    lineTo(bounds.right, bounds.bottom - corner)
    arcTo(Rect(bounds.right - turn, bounds.bottom - turn, bounds.right, bounds.bottom), 0f, 90f, false)
    lineTo(bounds.left + corner, bounds.bottom)
    arcTo(Rect(bounds.left, bounds.bottom - turn, bounds.left + turn, bounds.bottom), 90f, 90f, false)
    lineTo(bounds.left, bounds.top + corner)
    arcTo(Rect(bounds.left, bounds.top, bounds.left + turn, bounds.top + turn), 180f, 90f, false)
    close()
}

/** The car's level, rank and XP: a ring in the Rally style, a rounded rectangle in Minimal. */
@Composable
internal fun LevelBlock(progress: GarageCarProgress, showRank: Boolean = true) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("garage_level")
    ) {
        if (isRallyUi) RallyLevel(progress) else MinimalLevel(progress)
        if (showRank) RankLine(progress.rank)
    }
}

@Composable
private fun RallyLevel(progress: GarageCarProgress) {
    // Smaller numbers for higher levels, so four digits still fit.
    val levelSize = when (progress.level.toString().length) {
        1, 2 -> 60.sp
        3 -> 52.sp
        else -> 42.sp
    }
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(208.dp)) {
        LevelTrack(progress.levelFraction, corner = null)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("XP", style = GarageLabel.copy(fontSize = 18.sp, lineHeight = 20.sp), color = GarageAccent)
            Row {
                Text(
                    "Lvl.",
                    style = GarageNumber.copy(fontSize = 22.sp),
                    color = GarageText,
                    modifier = Modifier
                        .alignByBaseline()
                        .padding(end = 4.dp)
                )
                Text(
                    progress.level.toString(),
                    style = GarageNumber.copy(fontSize = levelSize, lineHeight = 62.sp),
                    color = GarageText,
                    modifier = Modifier.alignByBaseline()
                )
            }
            Text(
                progress.xpText,
                style = GarageLabel.copy(fontSize = 15.sp, letterSpacing = 0.5.sp),
                color = GarageText
            )
        }
    }
}

@Composable
private fun MinimalLevel(progress: GarageCarProgress) {
    val nextRank = progress.rank.next?.let {
        val levels = it.fromLevel - progress.level
        "Next rank in $levels ${if (levels == 1) "lvl" else "lvls"}"
    } ?: "Top rank"
    // At least the drawn height, and taller when the phone uses large text.
    Box(
        Modifier
            .width(300.dp)
            .heightIn(min = 200.dp)
    ) {
        LevelTrack(
            progress.levelFraction,
            corner = 44.dp,
            modifier = Modifier.matchParentSize()
        )
        Column(Modifier.padding(start = 40.dp, top = 32.dp, end = 32.dp, bottom = 30.dp)) {
            Text("XP", style = GarageLabel.copy(fontSize = 18.sp, lineHeight = 22.sp), color = GarageAccent)
            Text(
                "Lvl ${progress.level}",
                style = GarageNumber.copy(fontSize = 48.sp, lineHeight = 56.sp),
                color = GarageText
            )
            Text(progress.xpText, color = GarageText, fontSize = 18.sp, lineHeight = 26.sp)
            Text(nextRank, color = GarageMuted, fontSize = 15.sp, lineHeight = 22.sp)
        }
    }
}

private const val MIN_TRACK_CONTRAST = 1.8f

/** How far apart two colors are in brightness, from 1 (the same) to 21 (black on white). */
private fun contrast(a: Color, b: Color): Float {
    val x = a.luminance()
    val y = b.luminance()
    return (maxOf(x, y) + 0.05f) / (minOf(x, y) + 0.05f)
}

/**
 * The XP track. It lies on the edge of the face, half over it, and fills clockwise from a pointer
 * at the top, with a dot at the current spot. The part still to earn is always drawn, so it is clear
 * that the line goes all the way around. A null [corner] draws a circle.
 */
@Composable
private fun LevelTrack(
    fraction: Float,
    corner: Dp?,
    modifier: Modifier = Modifier.fillMaxSize()
) {
    val earned = GarageAccent
    val face = GarageLine
    // A pale palette's accent is close to white, so there the part still to earn is a dimmer shade,
    // between the face and the text. The color behind the card would look like a gap.
    val track = if (contrast(earned, Color.White) < MIN_TRACK_CONTRAST) lerp(face, GarageText, 0.38f) else Color.White
    Canvas(modifier) {
        val band = (if (corner == null) 12.dp else 6.dp).toPx()
        val dot = (if (corner == null) 11.dp else 7.dp).toPx()
        val line = 2.dp.toPx()
        // Leaves room for the dot and the pointer, which stick out of the track.
        val bounds = Rect(Offset.Zero, size).deflate(dot + line)
        val path = levelTrack(bounds, corner?.toPx() ?: (bounds.minDimension / 2))
        val measure = PathMeasure().apply { setPath(path, false) }
        val earnedLength = measure.length * fraction
        val filled = Path()
        measure.getSegment(0f, earnedLength, filled, true)
        drawPath(path, face)
        // One black outline runs along both edges of the track and around the pointer and the dot.
        drawPath(path, Color.Black, style = Stroke(band + line * 2))
        drawPath(path, track, style = Stroke(band))
        drawPath(filled, earned, style = Stroke(band))

        val start = measure.getPosition(0f)
        // Smaller on the rectangle, where the track is thinner.
        val wide = (if (corner == null) 9.dp else 7.dp).toPx()
        val above = band / 2 + (if (corner == null) 5.dp else 4.dp).toPx()
        val below = band / 2 + 6.dp.toPx()
        val pointer = Path().apply {
            moveTo(start.x - wide, start.y - above)
            lineTo(start.x + wide, start.y - above)
            lineTo(start.x, start.y + below)
            close()
        }
        drawPath(pointer, Color.Black, style = Stroke(line * 2))
        drawPath(pointer, earned)

        val at = if (fraction > 0f) measure.getPosition(earnedLength) else start
        drawCircle(Color.Black, dot + line, at)
        drawCircle(earned, dot, at)
    }
}

@Composable
internal fun GarageStat(value: String, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .border(1.dp, GarageLine, kudariShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Text(
            value,
            color = GarageText,
            fontFamily = GarageFont,
            fontWeight = FontWeight.ExtraBold,
            fontStyle = GarageSlant,
            fontSize = 24.sp,
            maxLines = 1
        )
        Text(garageCase(label), color = GarageMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** The hexagon badge of an earned achievement. */
@Composable
private fun Badge(color: Color) {
    Canvas(Modifier.size(28.dp)) {
        val hexagon = Path().apply {
            moveTo(size.width / 2, 0f)
            lineTo(size.width, size.height * 0.25f)
            lineTo(size.width, size.height * 0.75f)
            lineTo(size.width / 2, size.height)
            lineTo(0f, size.height * 0.75f)
            lineTo(0f, size.height * 0.25f)
            close()
        }
        drawPath(hexagon, color)
    }
}

/** The driver's latest achievements, and the way to all of them. */
@Composable
private fun AchievementsSection(earned: Map<GarageAchievement, Long>) {
    var showAll by remember { mutableStateOf(false) }
    Text("Achievements", color = GarageMuted, fontWeight = FontWeight.SemiBold)
    if (earned.isEmpty()) {
        Text("None yet. They show up here as you earn them.", color = GarageMuted)
    } else {
        GarageAchievement.newestFirst(earned).take(GarageAchievement.RECENT).forEach { AchievementCard(it, earned[it]) }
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
                AllAchievements(earned, onBack = { showAll = false })
            }
        }
    }
}

/** Every achievement: the earned ones newest first, then what is left to earn. */
@Composable
private fun AllAchievements(earned: Map<GarageAchievement, Long>, onBack: () -> Unit) {
    val leftToEarn = GarageAchievement.leftToEarn(earned)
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
        GarageTopBar("Achievements", onBack)
        Text("Earned: ${earned.size}", color = GarageMuted, fontWeight = FontWeight.SemiBold)
        GarageAchievement.newestFirst(earned).forEach { AchievementCard(it, earned[it]) }
        if (leftToEarn.isNotEmpty()) {
            Text("Still to earn", color = GarageMuted, fontWeight = FontWeight.SemiBold)
            leftToEarn.forEach { AchievementCard(it, earnedAtMs = null) }
        }
        Spacer(Modifier.height(12.dp))
    }
}

/** One achievement, dimmed until it is earned. */
@Composable
private fun AchievementCard(achievement: GarageAchievement, earnedAtMs: Long?) {
    val earned = earnedAtMs != null
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .background(GaragePanel, kudariShape(12.dp))
            .border(1.dp, if (earned) GarageAccent else GarageLine, kudariShape(12.dp))
            .padding(14.dp)
            .testTag("garage_achievement_${achievement.key}")
    ) {
        Badge(if (earned) GarageAccent else GarageLine)
        Column {
            Text(
                achievement.title,
                color = if (earned) GarageText else GarageMuted,
                fontFamily = GarageFont,
                fontWeight = FontWeight.Bold,
                fontStyle = GarageSlant,
                fontSize = 18.sp
            )
            Text(achievement.description, color = GarageMuted, fontSize = 13.sp)
            if (earnedAtMs != null) {
                Text(
                    "Earned ${DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(earnedAtMs))}",
                    color = GarageMuted,
                    fontSize = 13.sp
                )
            }
        }
    }
}

/** The back arrow and title of a full-screen Garage page. */
@Composable
internal fun GarageTopBar(title: String, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = GarageText)
        }
        Text(
            garageCase(title),
            color = GarageText,
            fontFamily = GarageFont,
            fontWeight = FontWeight.ExtraBold,
            fontStyle = GarageSlant,
            fontSize = 24.sp
        )
    }
}

@Composable
private fun SmallCarCard(repo: GarageRepository, car: GarageCarEntity, art: CarArt?, level: Int?, onClick: () -> Unit) {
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
            CarPicture(repo, car, art, Modifier.insetPicture())
            Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    car.name,
                    color = GarageText,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (level != null) {
                    Text(
                        if (isRallyUi) "LV $level" else "Lvl. $level",
                        style = GarageLabel,
                        color = GarageAccent,
                        modifier = Modifier.padding(start = 6.dp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun GarageChip(label: String, selected: Boolean, tag: String, compact: Boolean = false, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(kudariShape(10.dp))
            .background(if (selected) GarageAccent else GaragePanel)
            .border(1.dp, if (selected) GarageAccent else GarageLine, kudariShape(10.dp))
            .selectable(selected, onClick = onClick)
            .padding(horizontal = if (compact) 10.dp else 14.dp, vertical = 8.dp)
            .testTag(tag)
    ) {
        if (selected && !compact) {
            Icon(Icons.Rounded.Check, contentDescription = null, tint = GarageOnAccent, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(label, color = if (selected) GarageOnAccent else GarageText, fontWeight = FontWeight.SemiBold)
    }
}

/** Where the picture of a new car comes from. */
private enum class CarSource(val label: String, val tag: String) {
    READY("Ready-made", "garage_add_ready"),
    PHOTO("Real photo", "garage_add_photo"),
    OWN("Make my own", "garage_add_mine")
}

private class PickedPhoto(val picture: Bitmap, val crop: SceneCrop) {
    val image = picture.asImageBitmap()
}

/**
 * Add a car: a ready-made chibi one, a photo of the real car, or a chibi one made from the driver's
 * own photo. With [chibiFor] it only gives that car another chibi picture.
 */
@Composable
private fun AddCarDialog(
    repo: GarageRepository,
    sharedPicture: Uri?,
    onDone: () -> Unit,
    onDismiss: () -> Unit,
    chibiFor: GarageCarEntity? = null
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        HoldRotation()
        Surface(color = GarageInk, modifier = Modifier.fillMaxSize()) {
            AddCarForm(repo, sharedPicture, chibiFor, onDone, onDismiss)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddCarForm(
    repo: GarageRepository,
    sharedPicture: Uri?,
    chibiFor: GarageCarEntity?,
    onDone: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val current = remember { GaragePreset.fromKey(chibiFor?.presetKey) }
    var source by remember { mutableStateOf(CarSource.READY) }
    val ownCar = source == CarSource.OWN
    var body by remember { mutableStateOf(current?.body ?: GaragePreset.Body.HATCH) }
    var paint by remember { mutableStateOf(current?.paint ?: GaragePreset.Paint.RED) }
    var background by remember { mutableStateOf(GarageBackground.fromKey(chibiFor?.backgroundKey)) }
    var photo by remember { mutableStateOf<PickedPhoto?>(null) }
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var cutOut by remember { mutableStateOf<Bitmap?>(null) }
    var working by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val preset = GaragePreset(body, paint)
    val presetArt = rememberPresetArt(preset)
    val ownArt by produceState<CarArt?>(null, cutOut) {
        value = withContext(Dispatchers.Default) { cutOut?.toCarArt() }
    }

    suspend fun useFinished(picture: Uri) {
        working = true
        message = null
        when (val result = repo.cutOut(picture)) {
            is GarageRepository.CutResult.Ready -> cutOut = result.art
            GarageRepository.CutResult.NoPlainBackground ->
                message = "That picture doesn't have a plain one-color background to cut the car out of. To show the photo as it is, pick Real photo instead."
            GarageRepository.CutResult.DarkBackground ->
                message = "That background is too dark to tell from the tires. Ask Gemini to make it bright yellow or blue."
            GarageRepository.CutResult.NoCarFound -> message = "Kudari couldn't find a car on that background."
            GarageRepository.CutResult.CouldNotRead -> message = "Kudari couldn't open that picture."
        }
        working = false
    }

    LaunchedEffect(sharedPicture) {
        if (sharedPicture != null) {
            source = CarSource.OWN
            useFinished(sharedPicture)
        }
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) {
            working = true
            message = null
            scope.launch {
                if (!GeminiHandoff.open(context, uri, description)) message = "Kudari couldn't share that photo."
                working = false
            }
        }
    }
    val pickRealPhoto = rememberCarPhotoPicker(repo) { picture, crop ->
        photo = PickedPhoto(picture, crop)
        true
    }
    val finishedPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) scope.launch { useFinished(uri) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("garage_add_dialog"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        GarageTopBar(if (chibiFor == null) "Add a car" else "Chibi car", onDismiss)

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val sources = if (chibiFor == null) CarSource.entries else CarSource.entries - CarSource.PHOTO
            sources.forEach { s ->
                GarageChip(s.label, s == source, s.tag) { source = s; message = null }
            }
        }

        val realPhoto = photo
        val showForm = when (source) {
            CarSource.READY -> true
            CarSource.PHOTO -> realPhoto != null
            CarSource.OWN -> cutOut != null
        }
        if (source == CarSource.PHOTO && realPhoto != null) {
            CropFrame(
                realPhoto.image,
                realPhoto.crop,
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .clip(kudariShape(16.dp))
                    .semantics { contentDescription = "Your car" }
            )
        } else if (showForm) {
            GarageScene(background, if (ownCar) ownArt else presetArt, Modifier.clip(kudariShape(16.dp)))
        }

        if (source == CarSource.READY) {
            PresetChoices(body, paint, onBody = { body = it }, onPaint = { paint = it })
        } else if (source == CarSource.PHOTO) {
            if (realPhoto == null) RealPhotoStep(onPick = pickRealPhoto)
        } else if (cutOut == null) {
            MakeMyOwnSteps(
                description = description,
                onDescription = { description = it.take(80) },
                enabled = !working,
                onStyle = { if (!GeminiHandoff.openStyle(context)) message = "Kudari couldn't open the style link." },
                onPhoto = { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                onFinished = { finishedPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            )
        }

        // A photo is its own background, and a car that is only changed keeps what it has.
        if (showForm && chibiFor == null) {
            if (source != CarSource.PHOTO) {
                Text("Background", color = GarageMuted, fontWeight = FontWeight.SemiBold)
                BackgroundChoices(background, if (ownCar) ownArt else presetArt, "garage_add_bg") { background = it }
            }

            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(40) },
                singleLine = true,
                label = { Text("Name") },
                placeholder = { Text(if (source == CarSource.READY) preset.defaultName else "My car") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("garage_car_name")
            )
        }

        message?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        if (showForm) {
            Button(
                onClick = {
                    working = true
                    message = null
                    scope.launch {
                        val art = cutOut
                        val saved = if (chibiFor != null) {
                            repo.setChibi(chibiFor.id, preset.takeIf { !ownCar }, art)
                        } else {
                            val result = if (source == CarSource.PHOTO && realPhoto != null) {
                                repo.addPhotoCar(realPhoto.picture, realPhoto.crop, name)
                            } else if (ownCar && art != null) {
                                repo.addOwnCar(art, name, background)
                            } else {
                                repo.addPresetCar(preset, name, background)
                            }
                            result is GarageRepository.AddResult.Added
                        }
                        working = false
                        if (saved) onDone() else message = "Kudari couldn't save that car."
                    }
                },
                enabled = !working,
                colors = ButtonDefaults.buttonColors(containerColor = GarageAccent, contentColor = GarageOnAccent),
                shape = kudariShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("garage_add_save")
            ) {
                if (working) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = GarageOnAccent)
                } else {
                    Text(if (chibiFor == null) "Add to Garage" else "Use this car", fontWeight = FontWeight.Bold)
                }
            }
            if (source != CarSource.READY) {
                TextButton(onClick = { if (ownCar) cutOut = null else pickRealPhoto() }, enabled = !working, modifier = Modifier.fillMaxWidth()) {
                    Text("Use a different picture", color = GarageText)
                }
            }
        } else if (working) {
            CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally), color = GarageAccent)
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun PresetChoices(
    body: GaragePreset.Body,
    paint: GaragePreset.Paint,
    onBody: (GaragePreset.Body) -> Unit,
    onPaint: (GaragePreset.Paint) -> Unit
) {
    Text("Body", color = GarageMuted, fontWeight = FontWeight.SemiBold)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GaragePreset.Body.entries.forEach { b ->
            GarageChip(b.label, b == body, "garage_body_${b.key}") { onBody(b) }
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
                    .border(3.dp, if (p == paint) GarageText else Color.Transparent, CircleShape)
                    .clickable { onPaint(p) }
                    .semantics { contentDescription = p.label }
                    .testTag("garage_paint_${p.key}")
            ) {
                if (p == paint) Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White)
            }
        }
    }
}

@Composable
private fun RealPhotoStep(onPick: () -> Unit) {
    Text(
        "Use a photo of your real car just as it is. No Gemini needed. It stays private unless you choose to share it.",
        color = GarageMuted
    )
    Button(
        onClick = onPick,
        colors = ButtonDefaults.buttonColors(containerColor = GarageAccent, contentColor = GarageOnAccent),
        shape = kudariShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("garage_real_photo")
    ) {
        Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null)
        Text("Pick a photo", modifier = Modifier.padding(start = 8.dp), fontWeight = FontWeight.Bold)
    }
}

/** How a photo becomes a Garage car: the driver's own Gemini app draws it, for free. */
@Composable
private fun MakeMyOwnSteps(
    description: String,
    onDescription: (String) -> Unit,
    enabled: Boolean,
    onStyle: () -> Unit,
    onPhoto: () -> Unit,
    onFinished: () -> Unit
) {
    Text(
        "Turn a photo of your real car into a Garage car with your own Gemini app. It's free, and Kudari never uploads the photo itself.",
        color = GarageMuted
    )
    MakeMyOwnStep(1, "First time only: open the Kudari car style and tap Add to Library, so your car matches the others.") {
        OutlinedButton(
            onClick = onStyle,
            shape = kudariShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("garage_own_style")
        ) { Text("Get the Chibi Car Studio style", color = GarageText) }
    }
    MakeMyOwnStep(2, "Say what car it is, then pick a photo. Kudari copies the instructions and opens Gemini with your photo.") {
        OutlinedTextField(
            value = description,
            onValueChange = onDescription,
            singleLine = true,
            label = { Text("Your car") },
            placeholder = { Text("Year, make, model and color") },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("garage_own_description")
        )
        Button(
            onClick = onPhoto,
            enabled = enabled,
            colors = ButtonDefaults.buttonColors(containerColor = GarageAccent, contentColor = GarageOnAccent),
            shape = kudariShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("garage_own_photo")
        ) {
            Icon(Icons.Rounded.AutoAwesome, contentDescription = null)
            Text("Pick a photo and open Gemini", modifier = Modifier.padding(start = 8.dp), fontWeight = FontWeight.Bold)
        }
    }
    MakeMyOwnStep(3, "In Gemini, paste the instructions if they aren't there already. Type @, pick Chibi Car Studio and send.")
    MakeMyOwnStep(4, "Share the finished picture and choose Add to Kudari Garage. Or save it and pick it here.") {
        OutlinedButton(
            onClick = onFinished,
            enabled = enabled,
            shape = kudariShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("garage_add_own")
        ) {
            Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, tint = GarageText)
            Text("Pick the finished picture", color = GarageText, modifier = Modifier.padding(start = 8.dp))
        }
    }
}

@Composable
private fun MakeMyOwnStep(number: Int, text: String, content: @Composable () -> Unit = {}) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(28.dp)
                .background(GarageLine, CircleShape)
        ) { Text(number.toString(), color = GarageText, fontWeight = FontWeight.Bold) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(text, color = GarageText)
            content()
        }
    }
}

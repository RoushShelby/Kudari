package com.kudari.app.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.kudari.app.data.garage.GarageBackground
import com.kudari.app.data.garage.GarageRepository
import com.kudari.app.data.garage.SceneCrop
import com.kudari.app.ui.components.HoldRotation
import com.kudari.app.ui.theme.kudariShape
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** The scenes to pick from. Picking "Your own" for the first time asks for a picture. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BackgroundChoices(
    picked: GarageBackground,
    art: CarArt?,
    tag: String,
    onPick: (GarageBackground) -> Unit
) {
    val own = rememberOwnBackground(art) { onPick(GarageBackground.OWN) }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        GarageBackground.entries.forEach { bg ->
            GarageChip(bg.label, bg == picked, "${tag}_${bg.key}") {
                if (bg == GarageBackground.OWN) own.pick(isPicked = picked == bg) else onPick(bg)
            }
        }
    }
    if (picked == GarageBackground.OWN) {
        Text("Tap Your own again to change the picture.", color = GarageMuted)
    }
}

/** Opens the driver's own background, or the phone's pictures to choose one. */
internal class OwnBackground(
    private val repo: GarageRepository,
    private val openPictures: () -> Unit,
    private val onUse: () -> Unit
) {
    /** Uses the saved picture. When there is none, or it [isPicked] already, asks for a new one. */
    fun pick(isPicked: Boolean) = if (isPicked || repo.ownSceneFile() == null) openPictures() else onUse()
}

/** [onUse] runs when the own picture is to be used, also when a new one has replaced it. */
@Composable
internal fun rememberOwnBackground(art: CarArt?, onUse: () -> Unit): OwnBackground {
    val context = LocalContext.current
    val repo = remember { GarageRepository(context) }
    val openPictures = rememberPicturePicker(
        repo = repo,
        title = "Your background",
        note = "Any picture works: Kudari crops and shrinks it for you. All your cars and drive cards share this one. " +
            "It's kept on this phone and in your own Drive backup, without the photo's location. Friends who scan your " +
            "car card get a small copy, unless you pick another scene for the card in Customize.",
        art = art,
        onSave = { picture, crop -> repo.saveOwnScene(picture, crop).also { if (it) onUse() } }
    )
    return OwnBackground(repo, openPictures, onUse)
}

/** Pick a picture from the phone and position it. Returns what opens the pictures. */
@Composable
internal fun rememberPicturePicker(
    repo: GarageRepository,
    title: String,
    note: String,
    art: CarArt?,
    canBeTall: Boolean = false,
    onSave: suspend (Bitmap, SceneCrop) -> Boolean
): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var picture by remember { mutableStateOf<Bitmap?>(null) }
    val pictures = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) scope.launch {
            picture = repo.loadScenePicture(uri)
            if (picture == null) Toast.makeText(context, "Kudari couldn't open that picture", Toast.LENGTH_SHORT).show()
        }
    }
    picture?.let { chosen ->
        FullScreen(title = title, onDismiss = { picture = null }) {
            PositionPicture(chosen, art, note, canBeTall) { crop ->
                if (onSave(chosen, crop)) {
                    picture = null
                } else {
                    Toast.makeText(context, "Kudari couldn't save that picture", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    return { pictures.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
}

/** Fills the canvas with the [crop] of [image]. */
internal fun DrawScope.drawCrop(image: ImageBitmap, crop: SceneCrop) {
    val part = crop.window(image.width, image.height)
    drawImage(
        image = image,
        srcOffset = IntOffset(part.left.toInt(), part.top.toInt()),
        srcSize = IntSize(part.width.toInt().coerceAtLeast(1), part.height.toInt().coerceAtLeast(1)),
        dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
        filterQuality = FilterQuality.Medium
    )
}

/** The [crop] of [image], wide or tall. */
@Composable
internal fun CropFrame(image: ImageBitmap, crop: SceneCrop, modifier: Modifier = Modifier) {
    val frame = if (crop.tall) Modifier.height(TALL_FRAME) else Modifier.fillMaxWidth()
    Canvas(frame.aspectRatio(crop.ratio).then(modifier)) { drawCrop(image, crop) }
}

private val TALL_FRAME = 420.dp

/**
 * Move and zoom [picture] in its frame. With [art], the car stands in front of it as in every scene.
 * The frame is wide (16:9). With [canBeTall] the driver can also pick a tall one (9:16).
 */
@Composable
internal fun PositionPicture(
    picture: Bitmap,
    art: CarArt?,
    note: String,
    canBeTall: Boolean = false,
    onSave: suspend (SceneCrop) -> Unit
) {
    HoldRotation()
    val scope = rememberCoroutineScope()
    val image = remember(picture) { picture.asImageBitmap() }
    var crop by remember(picture) { mutableStateOf(SceneCrop(tall = canBeTall && picture.height > picture.width)) }
    var saving by remember { mutableStateOf(false) }
    Column(
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        if (canBeTall) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GarageChip("Wide 16:9", !crop.tall, "photo_wide") { crop = SceneCrop() }
                GarageChip("Tall 9:16", crop.tall, "photo_tall") { crop = SceneCrop(tall = true) }
            }
        }
        val frame = Modifier
            .clip(kudariShape(16.dp))
            .pointerInput(picture) {
                detectTransformGestures { _, pan, zoomBy, _ ->
                    crop = crop.moved(pan.x / size.width, pan.y / size.height, zoomBy, picture.width, picture.height)
                }
            }
            .semantics { contentDescription = if (art == null) "Your picture" else "Your picture behind the car" }
            .testTag("own_bg_frame")
        if (art == null) {
            CropFrame(image, crop, Modifier.align(Alignment.CenterHorizontally).then(frame))
        } else {
            GarageStage(art, frame) { drawCrop(image, crop) }
        }
        Text("Drag the picture to move it. Pinch or use the slider to zoom.", color = GarageMuted)
        Slider(
            value = crop.zoom,
            onValueChange = { crop = crop.moved(0f, 0f, it / crop.zoom, picture.width, picture.height) },
            valueRange = 1f..SceneCrop.MAX_ZOOM,
            modifier = Modifier
                .semantics { contentDescription = "Zoom" }
                .testTag("own_bg_zoom")
        )
        Text(note, color = GarageMuted)
        Button(
            onClick = {
                saving = true
                scope.launch {
                    onSave(crop)
                    saving = false
                }
            },
            enabled = !saving,
            colors = ButtonDefaults.buttonColors(containerColor = GarageAccent, contentColor = GarageOnAccent),
            shape = kudariShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("own_bg_save")
        ) { Text("Use this picture", fontWeight = FontWeight.Bold) }
    }
}

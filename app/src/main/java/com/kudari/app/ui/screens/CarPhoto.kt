package com.kudari.app.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.Cached
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kudari.app.data.garage.GarageBackground
import com.kudari.app.data.garage.GarageCarEntity
import com.kudari.app.data.garage.GarageRepository
import com.kudari.app.data.garage.SceneCrop
import com.kudari.app.ui.components.rememberReduceMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Whether the photo has been read yet, and the photo if the car has one. */
internal class CarPhoto(val image: ImageBitmap?)

@Composable
internal fun rememberCarPhoto(repo: GarageRepository, carId: String): CarPhoto? {
    val revision by GarageRepository.pictureRevision.collectAsStateWithLifecycle()
    val photo by produceState<CarPhoto?>(null, carId, revision) {
        value = withContext(Dispatchers.IO) {
            CarPhoto(repo.photoFile(carId)?.let { BitmapFactory.decodeFile(it.path)?.asImageBitmap() })
        }
    }
    return photo
}

/** What a car's card shows: the photo of the real car, or the chibi car in its scene. */
@Composable
internal fun CarPicture(repo: GarageRepository, car: GarageCarEntity, art: CarArt?, modifier: Modifier = Modifier) {
    if (!car.photoFirst) {
        GarageScene(GarageBackground.fromKey(car.backgroundKey), art, modifier)
        return
    }
    val photo = rememberCarPhoto(repo, car.id)?.image
    val soft = rememberSoftCopy(photo)
    Canvas(
        modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .background(GaragePanel)
    ) { photo?.let { drawWhole(it, soft) } }
}

private val ImageBitmap.isTall: Boolean get() = height > width

/** A tiny copy of a tall photo. Stretched out it is a soft blur, for the space beside the photo. Null for a wide one. */
@Composable
internal fun rememberSoftCopy(photo: ImageBitmap?): ImageBitmap? = remember(photo) {
    photo?.takeIf { it.isTall }?.let { Bitmap.createScaledBitmap(it.asAndroidBitmap(), 9, 16, true).asImageBitmap() }
}

/** Fills the canvas with a wide [photo]. A tall one is shown whole, with its [soft] copy at the sides. */
internal fun DrawScope.drawWhole(photo: ImageBitmap, soft: ImageBitmap?) {
    if (soft == null) {
        drawFitted(photo)
        return
    }
    drawFitted(soft)
    drawRect(Color.Black, alpha = 0.35f)
    val width = size.height * photo.width / photo.height
    drawImage(
        image = photo,
        dstOffset = IntOffset(((size.width - width) / 2).roundToInt(), 0),
        dstSize = IntSize(width.roundToInt(), size.height.roundToInt()),
        filterQuality = FilterQuality.Medium
    )
}

/** Picks and positions a photo of the real car. Returns what opens the pictures. */
@Composable
internal fun rememberCarPhotoPicker(repo: GarageRepository, onSave: suspend (Bitmap, SceneCrop) -> Boolean): () -> Unit =
    rememberPicturePicker(
        repo = repo,
        title = "Your real car",
        note = "Trading cards cut off the sides of a wide photo, so leave a little room there. A tall photo is shown whole. It's " +
            "kept on this phone and in your own Drive backup, without its location. Friends don't get it unless you turn that on.",
        art = null,
        canBeTall = true,
        onSave = onSave
    )

/** The sides of a card in the order that taps turn them up. */
private enum class CardSide { FRONT, BACK, OTHER_PICTURE }

/**
 * The [car]'s card in the Garage. The driver picks if the chibi car or a photo of the real car is
 * the front. A tap turns it over like a trading card, to a drawn back with [backLines]. If the car
 * has both pictures, the next tap shows the other one.
 */
@Composable
internal fun FlipCard(
    repo: GarageRepository,
    car: GarageCarEntity,
    art: CarArt?,
    backLines: List<String>,
    onChanged: () -> Unit,
    modifier: Modifier = Modifier,
    badge: @Composable () -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    val photo = rememberCarPhoto(repo, car.id)
    val hasOther = if (car.photoFirst) remember(car.id, car.updatedAtMs) { repo.hasChibi(car.id) } else photo?.image != null
    val sides = if (hasOther) CardSide.entries else listOf(CardSide.FRONT, CardSide.BACK)
    // How many times the card was turned. It keeps turning the same way.
    var turns by rememberSaveable(car.id, car.photoFirst) { mutableIntStateOf(0) }
    val still = rememberReduceMotion()
    val angle by animateFloatAsState(turns * 180f, if (still) snap() else tween(FLIP_MS), label = "flip")
    // The next side shows once the card is past its edge.
    val shown = ((angle + 90f) / 180f).toInt()
    val side = sides[shown % sides.size]
    val label = when (sides[(turns + 1) % sides.size]) {
        CardSide.BACK -> "Show the back of the card"
        CardSide.FRONT -> "Show the front of the card"
        CardSide.OTHER_PICTURE -> if (car.photoFirst) "Show the chibi car" else "Show the photo of the real car"
    }
    Box(
        modifier
            .graphicsLayer {
                rotationY = angle % 360f
                cameraDistance = 14f * density
            }
            .clickable(onClickLabel = label) { turns++ }
            .testTag("garage_flip")
    ) {
        // Every second side is turned once more, or it would be a mirror image.
        Box(Modifier.graphicsLayer { rotationY = if (shown % 2 == 1) 180f else 0f }) {
            when {
                side == CardSide.BACK -> CardBack(backLines)
                (side == CardSide.FRONT) == car.photoFirst -> PhotoSide(
                    photo = photo,
                    onPick = rememberCarPhotoPicker(repo) { picture, crop ->
                        repo.savePhoto(car.id, picture, crop).also { if (it) onChanged() }
                    },
                    // The front always has a picture. To take this one off, the driver first picks the chibi car.
                    onRemove = if (car.photoFirst) null else {
                        {
                            scope.launch {
                                repo.removePhoto(car.id)
                                turns = 0
                                onChanged()
                            }
                        }
                    }
                )
                else -> GarageScene(GarageBackground.fromKey(car.backgroundKey), art)
            }
            if (side == CardSide.FRONT) badge()
            CornerIcon(Icons.Rounded.Cached, Modifier.align(Alignment.TopEnd))
        }
    }
}

@Composable
private fun PhotoSide(photo: CarPhoto?, onPick: () -> Unit, onRemove: (() -> Unit)?) {
    val image = photo?.image
    val soft = rememberSoftCopy(image)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(if (image?.isTall == true) TALL_SIDE else 16f / 9f)
            .background(GaragePanel)
    ) {
        if (image != null) {
            Canvas(
                Modifier
                    .matchParentSize()
                    .semantics { contentDescription = "Photo of the real car" }
                    .testTag("garage_photo")
            ) { drawWhole(image, soft) }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
            ) {
                PhotoButton(Icons.Rounded.Edit, "Change the photo", "garage_photo_change", onPick)
                if (onRemove != null) PhotoButton(Icons.Rounded.DeleteOutline, "Remove the photo", "garage_photo_remove", onRemove)
            }
        } else if (photo != null) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("The real one goes here.", color = GarageMuted, fontSize = 14.sp, textAlign = TextAlign.Center)
                AddPictureButton(Icons.Rounded.AddAPhoto, "Add a photo of your car", "garage_photo_add", onPick)
            }
        }
    }
}

@Composable
private fun AddPictureButton(icon: ImageVector, label: String, tag: String, onClick: () -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .background(GarageAccent, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 12.dp)
            .testTag(tag)
    ) {
        Icon(icon, contentDescription = null, tint = GarageOnAccent, modifier = Modifier.size(18.dp))
        Text(label, color = GarageOnAccent, fontWeight = FontWeight.Bold)
    }
}

/** Lets friends have the photo of the real car. Shown for cars with the photo on the front. */
@Composable
internal fun SharePhotoSwitch(shared: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.weight(1f)) {
            Text("Show friends my real photo", color = GarageText, fontWeight = FontWeight.SemiBold)
            Text(
                if (shared) "They get a small copy and keep it. Check that you're okay with the license plate and anyone in the photo being seen."
                else "They see a chibi car instead. Before you turn this on, check the photo for your license plate.",
                color = GarageMuted,
                fontSize = 13.sp
            )
        }
        Switch(
            checked = shared,
            onCheckedChange = onChange,
            modifier = Modifier
                .semantics { contentDescription = "Show friends my real photo" }
                .testTag("share_photo")
        )
    }
}

@Composable
private fun PhotoButton(icon: ImageVector, label: String, tag: String, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .background(OnPhoto, CircleShape)
            .testTag(tag)
    ) { Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(20.dp)) }
}

/** Shows that the card can be turned over. The whole card is the button. */
@Composable
private fun CornerIcon(icon: ImageVector, modifier: Modifier) {
    Icon(
        icon,
        contentDescription = null,
        tint = Color.White,
        modifier = modifier
            .padding(10.dp)
            .background(OnPhoto, CircleShape)
            .padding(5.dp)
            .size(16.dp)
    )
}

private const val FLIP_MS = 450

/** Tall enough to show a 9:16 photo big, and short enough to keep the level in view. */
private const val TALL_SIDE = 4f / 5f
private val OnPhoto = Color(0x99000000)

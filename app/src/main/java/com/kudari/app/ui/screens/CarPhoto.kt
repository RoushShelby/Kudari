package com.kudari.app.ui.screens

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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kudari.app.data.garage.GarageCarEntity
import com.kudari.app.data.garage.GarageRepository
import com.kudari.app.ui.components.rememberReduceMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Whether the photo has been read yet, and the photo if the car has one. */
private class CarPhoto(val image: ImageBitmap?)

/** The [car] in its scene. A tap turns it over like a trading card, to a photo of the real car. */
@Composable
internal fun FlipCard(
    repo: GarageRepository,
    car: GarageCarEntity,
    onChanged: () -> Unit,
    modifier: Modifier = Modifier,
    front: @Composable () -> Unit
) {
    val scope = rememberCoroutineScope()
    var flipped by rememberSaveable(car.id) { mutableStateOf(false) }
    val still = rememberReduceMotion()
    val turn by animateFloatAsState(if (flipped) 180f else 0f, if (still) snap() else tween(FLIP_MS), label = "flip")
    val showBack = turn > 90f
    Box(
        modifier
            .graphicsLayer {
                rotationY = turn
                cameraDistance = 14f * density
            }
            .clickable(onClickLabel = if (flipped) "Show the Garage car" else "Show the photo of the real car") { flipped = !flipped }
            .testTag("garage_flip")
    ) {
        if (!showBack) {
            front()
            CornerIcon(Icons.Rounded.Cached, Modifier.align(Alignment.TopEnd))
        } else {
            val revision by GarageRepository.pictureRevision.collectAsStateWithLifecycle()
            val photo by produceState<CarPhoto?>(null, car.id, revision) {
                value = withContext(Dispatchers.IO) {
                    CarPhoto(repo.photoFile(car.id)?.let { BitmapFactory.decodeFile(it.path)?.asImageBitmap() })
                }
            }
            val pick = rememberPicturePicker(
                repo = repo,
                title = "Your real car",
                note = "It goes on the back of ${car.name}'s card in your Garage. It's kept on this phone and in your own Drive " +
                    "backup, without the photo's location. Friends who scan your card don't get it.",
                art = null,
                onSave = { picture, crop -> repo.savePhoto(car.id, picture, crop).also { if (it) onChanged() } }
            )
            // Turned once more, or the back would be a mirror image.
            Box(Modifier.graphicsLayer { rotationY = 180f }) {
                CardBack(
                    photo = photo,
                    onPick = pick,
                    onRemove = {
                        scope.launch {
                            repo.removePhoto(car.id)
                            onChanged()
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun CardBack(photo: CarPhoto?, onPick: () -> Unit, onRemove: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .background(GaragePanel)
    ) {
        val image = photo?.image
        if (image != null) {
            Canvas(
                Modifier
                    .matchParentSize()
                    .semantics { contentDescription = "Photo of the real car" }
                    .testTag("garage_photo")
            ) { drawFitted(image) }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
            ) {
                PhotoButton(Icons.Rounded.Edit, "Change the photo", "garage_photo_change", onPick)
                PhotoButton(Icons.Rounded.DeleteOutline, "Remove the photo", "garage_photo_remove", onRemove)
            }
            CornerIcon(Icons.Rounded.Cached, Modifier.align(Alignment.TopEnd))
        } else if (photo != null) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("The real one goes here.", color = GarageMuted, fontSize = 14.sp, textAlign = TextAlign.Center)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .background(GarageAccent, CircleShape)
                        .clickable(onClick = onPick)
                        .padding(horizontal = 18.dp, vertical = 12.dp)
                        .testTag("garage_photo_add")
                ) {
                    Icon(Icons.Rounded.AddAPhoto, contentDescription = null, tint = GarageOnAccent, modifier = Modifier.size(18.dp))
                    Text("Add a photo of your car", color = GarageOnAccent, fontWeight = FontWeight.Bold)
                }
            }
            CornerIcon(Icons.Rounded.Cached, Modifier.align(Alignment.TopEnd))
        }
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
private val OnPhoto = Color(0x99000000)

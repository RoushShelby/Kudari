package com.kudari.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.kudari.app.data.garage.GarageCarEntity
import com.kudari.app.data.garage.GaragePreset
import com.kudari.app.data.garage.GarageRepository
import com.kudari.app.data.garage.MapCar
import com.kudari.app.data.garage.ToyLook
import com.kudari.app.data.garage.ToyPaint
import com.kudari.app.data.garage.ToyShape
import com.kudari.app.data.garage.ToySheet
import com.kudari.app.data.garage.ToyWheels
import com.kudari.app.data.garage.rememberGarageMarker
import com.kudari.app.ui.components.ColorChoice
import com.kudari.app.ui.components.drawMapCar
import com.kudari.app.ui.theme.kudariShape
import kotlinx.coroutines.launch

/** Change the toy car that stands for [car], the one being driven, on the map. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ToyCarEditor(repo: GarageRepository, car: GarageCarEntity, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val start = remember(car.presetKey) { ToyLook.of(GaragePreset.fromKey(car.presetKey)) }
    var look by remember(car.id) { mutableStateOf(repo.store.toyLook(car)) }
    fun change(to: ToyLook) {
        look = to
        scope.launch { repo.setToyLook(car.id, to.takeIf { it != start }) }
    }
    FullScreen(title = "Toy car", onDismiss = onDismiss) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            ToyCarPreview()
            OptionTitle("Shape")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ToyShape.entries.forEach { shape ->
                    GarageChip(shape.label, look.shape == shape, "toy_shape_${shape.key}") { change(look.copy(shape = shape)) }
                }
            }
            OptionTitle("Paint")
            GarageChip("Match my car", look.paint == null, "toy_paint_own") { change(look.copy(paint = null)) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ToyPaint.entries.forEach { paint ->
                    ColorChoice(Color(paint.argb), paint.label, look.paint == paint, "toy_paint_${paint.name.lowercase()}") {
                        change(look.copy(paint = paint))
                    }
                }
            }
            OptionTitle("Wheels")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ToyWheels.entries.forEach { wheels ->
                    ColorChoice(Color(wheels.argb), "${wheels.label} wheels", look.wheels == wheels, "toy_wheels_${wheels.name.lowercase()}") {
                        change(look.copy(wheels = wheels))
                    }
                }
            }
            OptionPanel {
                OptionRow("Hood scoop") {
                    Switch(
                        checked = look.scoop,
                        onCheckedChange = { change(look.copy(scoop = it)) },
                        modifier = Modifier.semantics { contentDescription = "Hood scoop" }.testTag("toy_scoop")
                    )
                }
                OptionRow("Rear wing") {
                    Switch(
                        checked = look.wing,
                        onCheckedChange = { change(look.copy(wing = it)) },
                        modifier = Modifier.semantics { contentDescription = "Rear wing" }.testTag("toy_wing")
                    )
                }
            }
            if (look != start) {
                TextButton(onClick = { change(start) }, modifier = Modifier.testTag("toy_reset")) {
                    Text("Start over", color = GarageAccent)
                }
            }
        }
    }
}

/** The toy car on a piece of the dark map. Dragging sideways turns it. */
@Composable
private fun ToyCarPreview() {
    val marker by rememberGarageMarker()
    var heading by remember { mutableFloatStateOf(50f) }
    val path = remember { Path() }
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(190.dp)
            .clip(kudariShape(12.dp))
            .pointerInput(Unit) { detectHorizontalDragGestures { _, by -> heading = (heading - by / density * 0.8f) % 360f } }
            .semantics { contentDescription = "Your toy car. Drag to turn it." }
            .testTag("toy_preview")
    ) {
        drawRect(Color(0xFF111315))
        val middle = Offset(size.width / 2f, size.height * 0.58f)
        // Two roads at the slant of the map, one under the car.
        for ((down, width) in listOf(0f to 30.dp, -size.height * 0.75f to 12.dp)) {
            drawLine(
                Color(0xFF3E465C),
                Offset(middle.x - size.width, middle.y + down + size.width * 0.45f),
                Offset(middle.x + size.width, middle.y + down - size.width * 0.45f),
                strokeWidth = width.toPx()
            )
        }
        val toy = marker as? MapCar.Toy ?: return@Canvas
        scale(2.2f, middle) { drawMapCar(toy, middle, heading.toDouble(), ToySheet.TILT_DEG, 18.0, path) }
    }
}

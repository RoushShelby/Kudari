package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.LocationCity
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Terrain
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.MapStyle
import com.example.ui.theme.AppUiStyle
import com.example.ui.theme.ThemeColorSource

/** The overall look picked on first launch: the app's UI style plus the map that goes with it. */
enum class SetupLook(
    val title: String,
    val description: String,
    val uiStyle: AppUiStyle,
    val mapStyle: MapStyle
) {
    MINIMAL("Minimal", "Clean, quiet screens and a neutral grey map.", AppUiStyle.MINIMAL, MapStyle.MINIMAL),
    RALLY("Rally", "Rally stage styling with a dirt-road 3D world map.", AppUiStyle.RALLY, MapStyle.RALLY),
    MODERN("Modern", "Clean screens with a themed map and 3D buildings.", AppUiStyle.MINIMAL, MapStyle.MODERN)
}

/**
 * Two-step setup shown once after a fresh install: pick a look (Minimal, Rally or Modern), then
 * pick Kudari's colors or the phone's Material colors. Both can be changed later in Settings.
 */
@Composable
fun FirstRunSetupScreen(
    materialColorsSupported: Boolean,
    onFinish: (SetupLook, ThemeColorSource) -> Unit
) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    var look by rememberSaveable { mutableStateOf(SetupLook.RALLY) }
    var colors by rememberSaveable { mutableStateOf(ThemeColorSource.KUDARI) }

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize().testTag("first_run_setup")) {
        Box(modifier = Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxSize()
                    .padding(horizontal = 20.dp, vertical = 24.dp)
            ) {
                Text(
                    text = "Step ${step + 1} of 2",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(6.dp))
                AnimatedContent(targetState = step, label = "setupStep", modifier = Modifier.weight(1f)) { s ->
                    Column(
                        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (s == 0) {
                            SetupHeader("Pick your look", "Choose how Kudari looks. You can change it later in Settings.")
                            SetupLook.entries.forEach { option ->
                                SetupOptionBox(
                                    icon = when (option) {
                                        SetupLook.MINIMAL -> Icons.Rounded.ViewAgenda
                                        SetupLook.RALLY -> Icons.Rounded.Terrain
                                        SetupLook.MODERN -> Icons.Rounded.LocationCity
                                    },
                                    title = option.title,
                                    description = option.description,
                                    selected = look == option,
                                    enabled = true,
                                    onClick = { look = option },
                                    testTag = "setup_look_${option.name.lowercase()}"
                                )
                            }
                        } else {
                            SetupHeader("Pick your colors", "Use Kudari's own colors, or match your phone's Material colors.")
                            SetupOptionBox(
                                icon = Icons.Rounded.Palette,
                                title = "Kudari colors",
                                description = "Kudari's rally orange on dark zinc.",
                                selected = colors == ThemeColorSource.KUDARI,
                                enabled = true,
                                onClick = { colors = ThemeColorSource.KUDARI },
                                testTag = "setup_colors_kudari"
                            )
                            SetupOptionBox(
                                icon = Icons.Rounded.AutoAwesome,
                                title = "Material colors",
                                description = if (materialColorsSupported) {
                                    "Colors taken from your phone's wallpaper."
                                } else {
                                    "Needs Android 12 or newer."
                                },
                                selected = colors == ThemeColorSource.MATERIAL_YOU,
                                enabled = materialColorsSupported,
                                onClick = { colors = ThemeColorSource.MATERIAL_YOU },
                                testTag = "setup_colors_material"
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (step > 0) {
                        TextButton(onClick = { step = 0 }) { Text("Back") }
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    Button(
                        onClick = { if (step == 0) step = 1 else onFinish(look, colors) },
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.height(46.dp).testTag("setup_next_button")
                    ) {
                        Text(if (step == 0) "Next" else "Get started", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun SetupHeader(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(bottom = 4.dp)) {
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SetupOptionBox(
    icon: ImageVector,
    title: String,
    description: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    val accent = MaterialTheme.colorScheme.primary
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) accent.copy(alpha = 0.10f) else MaterialTheme.colorScheme.surface,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) accent else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (selected) accent.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceVariant
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (enabled) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(10.dp).size(26.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (selected) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = "Selected", tint = accent)
            }
        }
    }
}

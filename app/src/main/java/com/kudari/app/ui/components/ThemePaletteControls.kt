package com.kudari.app.ui.components

import com.kudari.app.ui.theme.kudariShape
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.kudari.app.ui.theme.AppThemeSettings
import com.kudari.app.ui.theme.ColorMath
import com.kudari.app.ui.theme.LocalThemePreferencesStore
import com.kudari.app.ui.theme.SeedPalette
import com.kudari.app.ui.theme.ThemeColorSource
import com.kudari.app.ui.theme.WallpaperPaletteLoader
import kotlinx.coroutines.launch

private enum class SeedRole(val label: String) { PRIMARY("Primary"), SECONDARY("Secondary"), TERTIARY("Tertiary") }

private fun SeedPalette.get(role: SeedRole): Int = when (role) {
    SeedRole.PRIMARY -> primary
    SeedRole.SECONDARY -> secondary
    SeedRole.TERTIARY -> tertiary
}

private fun SeedPalette.with(role: SeedRole, color: Int): SeedPalette = when (role) {
    SeedRole.PRIMARY -> copy(primary = color)
    SeedRole.SECONDARY -> copy(secondary = color)
    SeedRole.TERTIARY -> copy(tertiary = color)
}

/**
 * Lets the user choose where the app palette comes from: Kudari's own colors, Material You,
 * the dominant colors of a photo (such as a wallpaper), or colors they pick themselves.
 */
@Composable
fun ThemeColorSourceSection(
    themeSettings: AppThemeSettings,
    dynamicSupported: Boolean,
    modifier: Modifier = Modifier
) {
    val store = LocalThemePreferencesStore.current ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var extracting by remember { mutableStateOf(false) }
    var activePhotoRole by remember { mutableStateOf(SeedRole.PRIMARY) }
    var editingCustomRole by remember { mutableStateOf<SeedRole?>(null) }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        extracting = true
        scope.launch {
            val colors = runCatching { WallpaperPaletteLoader.extractColors(context, uri) }
                .getOrDefault(emptyList())
            extracting = false
            if (colors.isEmpty()) {
                Toast.makeText(context, "Couldn't read colors from that photo", Toast.LENGTH_SHORT).show()
            } else {
                store.applyPhotoColors(colors)
                activePhotoRole = SeedRole.PRIMARY
            }
        }
    }
    val launchPhotoPicker = {
        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "COLOR PALETTE",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            SourceChip(
                label = "Kudari",
                icon = Icons.Rounded.Palette,
                selected = themeSettings.colorSource == ThemeColorSource.KUDARI,
                enabled = true,
                testTag = "color_source_kudari",
                onClick = { store.setColorSource(ThemeColorSource.KUDARI) },
                modifier = Modifier.weight(1f)
            )
            SourceChip(
                label = "Material You",
                icon = Icons.Rounded.AutoAwesome,
                selected = themeSettings.colorSource == ThemeColorSource.MATERIAL_YOU,
                enabled = dynamicSupported,
                testTag = "color_source_material_you",
                onClick = { store.setColorSource(ThemeColorSource.MATERIAL_YOU) },
                modifier = Modifier.weight(1f)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            SourceChip(
                label = "From photo",
                icon = Icons.Rounded.Wallpaper,
                selected = themeSettings.colorSource == ThemeColorSource.PHOTO,
                enabled = true,
                testTag = "color_source_photo",
                onClick = {
                    if (themeSettings.photoSeeds == null) launchPhotoPicker()
                    else store.setColorSource(ThemeColorSource.PHOTO)
                },
                modifier = Modifier.weight(1f)
            )
            SourceChip(
                label = "Custom",
                icon = Icons.Rounded.ColorLens,
                selected = themeSettings.colorSource == ThemeColorSource.CUSTOM,
                enabled = true,
                testTag = "color_source_custom",
                onClick = { store.setColorSource(ThemeColorSource.CUSTOM) },
                modifier = Modifier.weight(1f)
            )
        }

        Text(
            text = when (themeSettings.colorSource) {
                ThemeColorSource.KUDARI -> "Rally orange on zinc, the original Kudari look."
                ThemeColorSource.MATERIAL_YOU ->
                    "Follows your phone's wallpaper colors (Android 12 and newer)."
                ThemeColorSource.PHOTO ->
                    "Built from the main colors in a photo you pick. Tap a role, then a color to swap it."
                ThemeColorSource.CUSTOM -> "Pick each color yourself. The rest of the palette is generated to match."
            } + if (!dynamicSupported && themeSettings.colorSource == ThemeColorSource.KUDARI) {
                " Material You needs Android 12 or newer."
            } else {
                ""
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        when (themeSettings.colorSource) {
            ThemeColorSource.PHOTO -> {
                val seeds = themeSettings.photoSeeds
                if (seeds != null) {
                    SeedRoleRow(
                        seeds = seeds,
                        highlighted = activePhotoRole,
                        onRoleClick = { activePhotoRole = it }
                    )
                }
                if (themeSettings.photoColors.isNotEmpty()) {
                    Text(
                        text = "Colors found in your photo",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        themeSettings.photoColors.forEach { color ->
                            ColorDot(
                                color = color,
                                size = 32,
                                selected = seeds?.get(activePhotoRole) == color,
                                onClick = {
                                    val current = themeSettings.photoSeeds ?: return@ColorDot
                                    store.setPhotoSeeds(current.with(activePhotoRole, color))
                                }
                            )
                        }
                    }
                }
                PhotoButton(extracting = extracting, hasPhoto = seeds != null, onClick = launchPhotoPicker)
            }
            ThemeColorSource.CUSTOM -> {
                SeedRoleRow(
                    seeds = themeSettings.customSeeds,
                    highlighted = null,
                    onRoleClick = { editingCustomRole = it }
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { store.setCustomSeeds(SeedPalette.KudariDefault) }) {
                        Text("Reset to Kudari colors")
                    }
                }
            }
            else -> {
                // First photo picked from another source: show progress while colors are read.
                if (extracting) PhotoButton(extracting = true, hasPhoto = false, onClick = {})
            }
        }
    }

    val role = editingCustomRole
    if (role != null) {
        ColorPickerDialog(
            title = "${role.label} color",
            initial = themeSettings.customSeeds.get(role),
            onDismiss = { editingCustomRole = null },
            onConfirm = { picked ->
                store.setCustomSeeds(themeSettings.customSeeds.with(role, picked))
                editingCustomRole = null
            }
        )
    }
}

@Composable
private fun PhotoButton(extracting: Boolean, hasPhoto: Boolean, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        enabled = !extracting,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("pick_wallpaper_photo")
    ) {
        if (extracting) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            Spacer(modifier = Modifier.width(8.dp))
            Text("Reading colors…")
        } else {
            Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(if (hasPhoto) "Choose a different photo" else "Choose wallpaper photo")
        }
    }
}

@Composable
private fun SourceChip(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    enabled: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = kudariShape(8.dp),
        color = if (selected) scheme.primaryContainer else scheme.surfaceVariant,
        border = BorderStroke(1.dp, if (selected) scheme.primary else scheme.outlineVariant),
        modifier = modifier
            .height(42.dp)
            .clip(kudariShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            val content = when {
                !enabled -> scheme.onSurfaceVariant.copy(alpha = 0.4f)
                selected -> scheme.onPrimaryContainer
                else -> scheme.onSurfaceVariant
            }
            Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = content,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun SeedRoleRow(
    seeds: SeedPalette,
    highlighted: SeedRole?,
    onRoleClick: (SeedRole) -> Unit
) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SeedRole.entries.forEach { role ->
            val selected = highlighted == role
            Surface(
                shape = kudariShape(8.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    if (selected) 2.dp else 1.dp,
                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                ),
                modifier = Modifier
                    .weight(1f)
                    .clip(kudariShape(8.dp))
                    .clickable { onRoleClick(role) }
                    .testTag("seed_role_${role.name.lowercase()}")
            ) {
                Column(
                    modifier = Modifier.padding(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ColorDot(color = seeds.get(role), size = 28, selected = false, onClick = { onRoleClick(role) })
                    Text(
                        text = role.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = ColorMath.toHex(seeds.get(role)),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun ColorDot(color: Int, size: Int, selected: Boolean, onClick: () -> Unit) {
    val fill = Color(color)
    Box(
        modifier = Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(fill)
            .border(
                if (selected) 3.dp else 1.dp,
                if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline,
                CircleShape
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (selected) {
            val tint = if (ColorMath.lstar(color) > 60) Color.Black else Color.White
            Icon(Icons.Rounded.Check, contentDescription = null, tint = tint, modifier = Modifier.size((size / 2).dp))
        }
    }
}

private val PresetColors = listOf(
    0xFFEA580C, 0xFFDC2626, 0xFFDB2777, 0xFF9333EA, 0xFF4F46E5, 0xFF2563EB,
    0xFF0284C7, 0xFF0D9488, 0xFF16A34A, 0xFF65A30D, 0xFFD97706, 0xFF57534E
).map { it.toInt() }

/** A simple hue / saturation / brightness picker with presets and a hex field. */
@Composable
fun ColorPickerDialog(
    title: String,
    initial: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    val start = remember(initial) { ColorMath.toHsv(initial) }
    var hue by remember { mutableFloatStateOf(start[0]) }
    var sat by remember { mutableFloatStateOf(start[1]) }
    var value by remember { mutableFloatStateOf(start[2]) }
    val current = ColorMath.fromHsv(hue, sat, value)
    var hexText by remember { mutableStateOf(ColorMath.toHex(initial)) }
    var hexEditing by remember { mutableStateOf(false) }
    val shownHex = if (hexEditing) hexText else ColorMath.toHex(current)

    fun setColor(c: Int) {
        val hsv = ColorMath.toHsv(c)
        hue = hsv[0]
        sat = hsv[1]
        value = hsv[2]
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .clip(kudariShape(10.dp))
                        .background(Color(current))
                        .border(1.dp, MaterialTheme.colorScheme.outline, kudariShape(10.dp))
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PresetColors.chunked(6).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { preset ->
                                ColorDot(
                                    color = preset,
                                    size = 30,
                                    selected = preset == current,
                                    onClick = {
                                        hexEditing = false
                                        setColor(preset)
                                    }
                                )
                            }
                        }
                    }
                }
                GradientSlider(
                    label = "Hue",
                    value = hue / 360f,
                    gradient = (0..6).map { Color(ColorMath.fromHsv(it * 60f, 1f, 1f)) },
                    onChange = { hexEditing = false; hue = it * 360f }
                )
                GradientSlider(
                    label = "Saturation",
                    value = sat,
                    gradient = listOf(Color(ColorMath.fromHsv(hue, 0f, value)), Color(ColorMath.fromHsv(hue, 1f, value))),
                    onChange = { hexEditing = false; sat = it }
                )
                GradientSlider(
                    label = "Brightness",
                    value = value,
                    gradient = listOf(Color.Black, Color(ColorMath.fromHsv(hue, sat, 1f))),
                    onChange = { hexEditing = false; value = it }
                )
                OutlinedTextField(
                    value = shownHex,
                    onValueChange = { raw ->
                        hexEditing = true
                        hexText = raw.take(7)
                        ColorMath.parseHex(hexText)?.let { setColor(it) }
                    },
                    label = { Text("Hex") },
                    singleLine = true,
                    isError = hexEditing && ColorMath.parseHex(hexText) == null,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(current) }) { Text("Use color") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun GradientSlider(
    label: String,
    value: Float,
    gradient: List<Color>,
    onChange: (Float) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Box(contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(kudariShape(5.dp))
                    .background(Brush.horizontalGradient(gradient))
            )
            Slider(
                value = value.coerceIn(0f, 1f),
                onValueChange = onChange,
                colors = SliderDefaults.colors(
                    activeTrackColor = Color.Transparent,
                    inactiveTrackColor = Color.Transparent,
                    activeTickColor = Color.Transparent,
                    inactiveTickColor = Color.Transparent
                )
            )
        }
    }
}

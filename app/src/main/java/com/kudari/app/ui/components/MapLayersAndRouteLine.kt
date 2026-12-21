package com.kudari.app.ui.components

import com.kudari.app.ui.theme.kudariShadow
import com.kudari.app.ui.theme.kudariShape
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kudari.app.data.MapLibreStyleBuilder
import com.kudari.app.model.DriverPreferences
import com.kudari.app.model.MapStyle
import com.kudari.app.model.PoiCategory
import com.kudari.app.model.RouteLineColor
import com.kudari.app.model.RouteLineStyle
import kotlin.math.roundToInt

/**
 * Compact, non-modal "Layers" panel: just the map types and the 2D/3D view. It floats over the
 * bottom of the map with no scrim, so the map stays visible and every change shows live.
 * Route line and alert settings live in Settings instead.
 */
@Composable
fun MapLayersPanel(
    selectedMap: MapStyle,
    lineColor: RouteLineColor,
    is3d: Boolean,
    onSelectMapStyle: (MapStyle) -> Unit,
    onSet3d: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    isDarkTheme: Boolean = true,
    hiddenPoiCategories: Set<PoiCategory> = emptySet(),
    onTogglePoiCategory: (PoiCategory) -> Unit = {},
    showPlaces: Boolean = true,
    onSetShowPlaces: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    Surface(
        shape = kudariShape(18.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = kudariShadow(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("map_layers_panel")
    ) {
        Column(
            modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Map type",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                ViewModeSegment(label = "2D", selected = !is3d, onClick = { onSet3d(false) })
                Spacer(modifier = Modifier.width(6.dp))
                ViewModeSegment(label = "3D", selected = is3d, onClick = { onSet3d(true) })
                IconButton(onClick = onDismiss, modifier = Modifier.testTag("close_map_layers")) {
                    Icon(imageVector = Icons.Rounded.Close, contentDescription = "Close map layers")
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MapStyle.entries.forEach { style ->
                    MapStyleTile(
                        style = style,
                        isSelected = style == selectedMap,
                        selectedColor = lineColor,
                        isDarkTheme = isDarkTheme,
                        onClick = { onSelectMapStyle(style) }
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Places",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (showPlaces) "Food, gas and shops on the map" else "Hidden",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = showPlaces,
                    onCheckedChange = onSetShowPlaces,
                    modifier = Modifier.testTag("layers_show_places")
                )
            }
            if (showPlaces) Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PoiCategory.entries.forEach { category ->
                    val shown = category !in hiddenPoiCategories
                    FilterChip(
                        selected = shown,
                        onClick = { onTogglePoiCategory(category) },
                        label = { Text(category.displayName) },
                        leadingIcon = {
                            PoiCategoryBadge(
                                category = category,
                                isDarkTheme = isDarkTheme,
                                size = 20.dp,
                                modifier = Modifier.alpha(if (shown) 1f else 0.4f)
                            )
                        },
                        modifier = Modifier.testTag("poi_filter_${category.name.lowercase()}")
                    )
                }
            }
        }
    }
}

@Composable
private fun ViewModeSegment(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = kudariShape(8.dp),
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.testTag("layers_view_${label.lowercase()}")
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun MapStyleTile(
    style: MapStyle,
    isSelected: Boolean,
    selectedColor: RouteLineColor,
    isDarkTheme: Boolean,
    onClick: () -> Unit
) {
    // Preview in the same theme-tinted colors the map will use.
    val vt = MapLibreStyleBuilder.resolveTheme(
        style,
        isDarkTheme,
        MaterialTheme.colorScheme.primary,
        MaterialTheme.colorScheme.background
    )
    Surface(
        onClick = onClick,
        shape = kudariShape(16.dp),
        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(
            width = if (isSelected) 2.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .width(118.dp)
            .testTag("map_style_${style.name.lowercase()}")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Mini map preview swatch
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(kudariShape(10.dp))
                    .background(style.fallbackBgColor)
            ) {
                Canvas(modifier = Modifier.fillMaxWidth().height(44.dp)) {
                    if (vt != null) {
                        drawRect(vt.ground)
                        // Mini water corner + park patch + crisp highway/street lines
                        drawRect(
                            color = vt.water,
                            topLeft = Offset(0f, 0f),
                            size = androidx.compose.ui.geometry.Size(size.width * 0.32f, size.height * 0.45f)
                        )
                        drawRect(
                            color = vt.park,
                            topLeft = Offset(size.width * 0.65f, size.height * 0.55f),
                            size = androidx.compose.ui.geometry.Size(size.width * 0.35f, size.height * 0.45f)
                        )
                        drawLine(
                            color = vt.roadMinor,
                            start = Offset(0f, size.height * 0.52f),
                            end = Offset(size.width, size.height * 0.52f),
                            strokeWidth = 3f
                        )
                        drawLine(
                            color = vt.motorwayFill,
                            start = Offset(size.width * 0.32f, 0f),
                            end = Offset(size.width * 0.68f, size.height),
                            strokeWidth = 4.5f
                        )
                    } else {
                        drawLine(
                            color = style.fallbackGridColor,
                            start = Offset(0f, size.height * 0.5f),
                            end = Offset(size.width, size.height * 0.5f),
                            strokeWidth = 2f
                        )
                        drawLine(
                            color = style.fallbackGridColor,
                            start = Offset(size.width * 0.35f, 0f),
                            end = Offset(size.width * 0.65f, size.height),
                            strokeWidth = 2f
                        )
                    }
                    drawLine(
                        color = selectedColor.color,
                        start = Offset(10f, size.height * 0.72f),
                        end = Offset(size.width - 10f, size.height * 0.25f),
                        strokeWidth = 4.5f
                    )
                }
                if (isSelected) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp)
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }
            }
            Text(
                text = style.displayName,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = style.subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

/**
 * Route line look (style, color, thickness). Shown in Settings.
 */
@Composable
fun RouteLineCustomizationSection(
    preferences: DriverPreferences,
    onSelectLineStyle: (RouteLineStyle) -> Unit,
    onSelectLineColor: (RouteLineColor) -> Unit,
    onLineWidthChanged: (Double) -> Unit,
    modifier: Modifier = Modifier
) {
    val selectedLine = RouteLineStyle.fromKey(preferences.lineStyle)
    val selectedColor = RouteLineColor.fromKey(preferences.lineColorKey)
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(18.dp)) {
        // 2. Interchangeable Route Line Styles
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "Interchangeable Route Line",
                style = MaterialTheme.typography.titleMedium
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                RouteLineStyle.entries.forEach { style ->
                    val isSelected = style == selectedLine
                    Surface(
                        onClick = { onSelectLineStyle(style) },
                        shape = kudariShape(14.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                        else MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("line_style_${style.name.lowercase()}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Canvas(
                                modifier = Modifier
                                    .width(72.dp)
                                    .height(26.dp)
                            ) {
                                val previewPts = listOf(
                                    Offset(4f, size.height * 0.72f) to 28.0,
                                    Offset(size.width * 0.35f, size.height * 0.25f) to 44.0,
                                    Offset(size.width * 0.68f, size.height * 0.75f) to 56.0,
                                    Offset(size.width - 4f, size.height * 0.3f) to 38.0
                                )
                                drawInterchangeableRouteLine(
                                    points = previewPts,
                                    lineStyle = style,
                                    baseColor = selectedColor.color,
                                    strokeWidthPx = 4.dp.toPx(),
                                    speedLimitMph = 45.0
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = style.displayName,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                )
                                Text(
                                    text = style.description,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3. Route Line Color Swatches & Width Slider
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "Route Line Color",
                style = MaterialTheme.typography.titleMedium
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                RouteLineColor.entries.forEach { swatch ->
                    val isSelected = swatch == selectedColor
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable { onSelectLineColor(swatch) }
                            .testTag("line_color_${swatch.name.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(if (isSelected) 38.dp else 32.dp)
                                .clip(CircleShape)
                                .background(swatch.color)
                                .border(
                                    width = if (isSelected) 3.dp else 1.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant,
                                    shape = CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = swatch.displayName,
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Line Thickness",
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = "${preferences.lineWidthDp.roundToInt()} dp",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Slider(
                value = preferences.lineWidthDp.toFloat().coerceIn(2f, 12f),
                onValueChange = { onLineWidthChanged(it.toDouble()) },
                valueRange = 2f..12f,
                colors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.primary,
                    activeTrackColor = MaterialTheme.colorScheme.primary
                ),
                modifier = Modifier.testTag("line_width_slider")
            )
        }
    }
}

/**
 * Speed limit alert override, opened by tapping the speed limit sign on the map.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpeedLimitAlertSheet(
    manualSpeedLimitOverride: Int?,
    activeSpeedLimitMph: Int,
    onSelectManualSpeedLimit: (Int?) -> Unit,
    onDismiss: () -> Unit,
    /** Looks the limit up again from fresh map data. */
    onRecheck: (() -> Unit)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Speed Limit Alert (Current: $activeSpeedLimitMph mph)",
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = "Use the limit tagged on the road, or pick one to alert against.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (onRecheck != null) {
                androidx.compose.material3.OutlinedButton(
                    onClick = onRecheck,
                    modifier = Modifier.testTag("speed_limit_recheck")
                ) {
                    Text("Check the limit again")
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = manualSpeedLimitOverride == null,
                    onClick = { onSelectManualSpeedLimit(null) },
                    label = { Text("Auto Road Tag") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                        selectedLabelColor = MaterialTheme.colorScheme.primary
                    )
                )
                listOf(25, 35, 45, 55, 65, 70).forEach { limit ->
                    FilterChip(
                        selected = manualSpeedLimitOverride == limit,
                        onClick = { onSelectManualSpeedLimit(limit) },
                        label = { Text("$limit mph") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                            selectedLabelColor = MaterialTheme.colorScheme.primary
                        )
                    )
                }
            }
        }
    }
}

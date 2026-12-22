package com.kudari.app.ui.components

import com.kudari.app.ui.theme.kudariShadow
import com.kudari.app.ui.theme.kudariShape
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.kudari.app.data.SavedPlacesStore
import com.kudari.app.model.CongestionLevel
import com.kudari.app.model.DestinationSuggestion
import com.kudari.app.model.RouteOption
import com.kudari.app.model.UnitFormatter
import com.kudari.app.ui.theme.HyperMint
import com.kudari.app.ui.theme.SignalCrimson
import com.kudari.app.ui.theme.SolarAmber
import com.kudari.app.ui.viewmodel.PlannerField

private val StarGold = Color(0xFFFFC21A)

/**
 * Two-field start/destination box shown in place of the search bar after a long-press on the map
 * or a tap on the directions button. The active field (outlined in the primary colour) is the one
 * the next long-press or search result fills.
 */
@Composable
fun RoutePlannerBox(
    startQuery: String,
    startLabel: String?,
    destinationQuery: String,
    activeField: PlannerField,
    isSearching: Boolean,
    onStartQueryChange: (String) -> Unit,
    onDestinationQueryChange: (String) -> Unit,
    onFieldFocused: (PlannerField) -> Unit,
    onFocusChange: (Boolean) -> Unit,
    onSearchAction: () -> Unit,
    onUseMyLocation: () -> Unit,
    onSwap: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = kudariShape(14.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = kudariShadow(4.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("route_planner_box")
    ) {
        Row(
            modifier = Modifier.padding(start = 10.dp, end = 2.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Start circle, dotted connector, destination pin
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.width(22.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(16.dp)
                )
                repeat(3) {
                    Box(
                        modifier = Modifier
                            .padding(vertical = 2.dp)
                            .size(3.dp)
                            .background(MaterialTheme.colorScheme.onSurfaceVariant, CircleShape)
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.LocationOn,
                    contentDescription = null,
                    tint = SignalCrimson,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PlannerInputField(
                    value = startQuery,
                    placeholder = startLabel ?: "Your location, or hold on the map",
                    placeholderIsValue = startLabel != null,
                    active = activeField == PlannerField.START,
                    isSearching = isSearching && activeField == PlannerField.START,
                    trailingIcon = if (startLabel != null) Icons.Rounded.MyLocation else Icons.Rounded.Search,
                    trailingDescription = if (startLabel != null) "Start from my location" else null,
                    onTrailingClick = if (startLabel != null) onUseMyLocation else null,
                    onValueChange = onStartQueryChange,
                    onFocused = { focused ->
                        if (focused) onFieldFocused(PlannerField.START)
                        onFocusChange(focused)
                    },
                    onSearchAction = onSearchAction,
                    testTag = "planner_start_input"
                )
                PlannerInputField(
                    value = destinationQuery,
                    placeholder = "Choose destination, or hold on the map",
                    placeholderIsValue = false,
                    active = activeField == PlannerField.DESTINATION,
                    isSearching = isSearching && activeField == PlannerField.DESTINATION,
                    trailingIcon = Icons.Rounded.Search,
                    trailingDescription = null,
                    onTrailingClick = null,
                    onValueChange = onDestinationQueryChange,
                    onFocused = { focused ->
                        if (focused) onFieldFocused(PlannerField.DESTINATION)
                        onFocusChange(focused)
                    },
                    onSearchAction = onSearchAction,
                    testTag = "planner_destination_input"
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(onClick = onClose, modifier = Modifier.size(40.dp).testTag("planner_close_button")) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close directions", modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onSwap, modifier = Modifier.size(40.dp).testTag("planner_swap_button")) {
                    Icon(Icons.Rounded.SwapVert, contentDescription = "Swap start and destination")
                }
            }
        }
    }
}

@Composable
private fun PlannerInputField(
    value: String,
    placeholder: String,
    placeholderIsValue: Boolean,
    active: Boolean,
    isSearching: Boolean,
    trailingIcon: ImageVector,
    trailingDescription: String?,
    onTrailingClick: (() -> Unit)?,
    onValueChange: (String) -> Unit,
    onFocused: (Boolean) -> Unit,
    onSearchAction: () -> Unit,
    testTag: String
) {
    val borderColor = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    Surface(
        shape = kudariShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(if (active) 2.dp else 1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 42.dp)
                .padding(start = 12.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (placeholderIsValue) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = if (placeholderIsValue) FontWeight.Medium else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                var fieldValue by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
                LaunchedEffect(value) {
                    if (value != fieldValue.text) fieldValue = TextFieldValue(value, TextRange(value.length))
                }
                BasicTextField(
                    value = fieldValue,
                    onValueChange = { updated ->
                        val changed = updated.text != fieldValue.text
                        fieldValue = updated
                        if (changed) onValueChange(updated.text)
                    },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearchAction() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { onFocused(it.isFocused) }
                        .testTag(testTag)
                )
            }
            if (isSearching) {
                CircularProgressIndicator(
                    modifier = Modifier.padding(end = 8.dp).size(16.dp),
                    strokeWidth = 2.dp
                )
            } else if (onTrailingClick != null) {
                IconButton(onClick = onTrailingClick, modifier = Modifier.size(36.dp)) {
                    Icon(trailingIcon, contentDescription = trailingDescription, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                }
            } else {
                Icon(
                    imageVector = trailingIcon,
                    contentDescription = null,
                    tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(end = 10.dp).size(18.dp)
                )
            }
        }
    }
}

/** Popup under the search bar with starred favourites and recent searches. */
@Composable
fun RecentPlacesPopup(
    home: DestinationSuggestion?,
    recents: List<DestinationSuggestion>,
    favorites: List<DestinationSuggestion>,
    isFavorite: (DestinationSuggestion) -> Boolean,
    maxHeight: Dp,
    onSelect: (DestinationSuggestion) -> Unit,
    onToggleFavorite: (DestinationSuggestion) -> Unit,
    onClearRecents: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = kudariShape(10.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = kudariShadow(6.dp),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight)
            .testTag("recent_places_popup")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 4.dp)
        ) {
            if (home != null) {
                HomeRow(home = home, onClick = { onSelect(SavedPlacesStore.homeSuggestion(home)) }, onRemove = null, testTag = "home_place_row")
            } else {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Outlined.Home, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                    Text(
                        text = "Set Home: pick a place, then tap the house on its route card.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (favorites.isNotEmpty()) {
                SectionHeader(icon = Icons.Rounded.Star, title = "FAVORITES", tint = StarGold)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    favorites.forEach { place ->
                        Surface(
                            onClick = { onSelect(place) },
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(1.dp, StarGold.copy(alpha = 0.6f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Rounded.Star, contentDescription = null, tint = StarGold, modifier = Modifier.size(14.dp))
                                Text(
                                    text = place.title,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 150.dp)
                                )
                            }
                        }
                    }
                }
            }
            if (recents.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        SectionHeader(icon = Icons.Rounded.History, title = "RECENT", tint = MaterialTheme.colorScheme.primary)
                    }
                    Text(
                        text = "Clear",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .clickable(onClick = onClearRecents)
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                }
                recents.forEachIndexed { idx, place ->
                    if (idx > 0) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                            modifier = Modifier.padding(horizontal = 12.dp)
                        )
                    }
                    PlaceRow(
                        place = place,
                        leadingIcon = Icons.Rounded.History,
                        favorite = isFavorite(place),
                        trailingText = null,
                        onClick = { onSelect(place) },
                        onToggleFavorite = { onToggleFavorite(place) },
                        testTag = "recent_place_$idx"
                    )
                }
            }
        }
    }
}

/** The saved Home, shown at the top of the saved and recent lists. */
@Composable
private fun HomeRow(
    home: DestinationSuggestion,
    onClick: () -> Unit,
    onRemove: (() -> Unit)?,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 2.dp, top = 6.dp, bottom = 6.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)) {
            Icon(
                Icons.Rounded.Home,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(6.dp).size(18.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = SavedPlacesStore.HOME_LABEL,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = home.displayName.ifBlank { home.shortName },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (onRemove != null) {
            IconButton(onClick = onRemove, modifier = Modifier.size(38.dp)) {
                Icon(Icons.Rounded.Close, contentDescription = "Remove Home", modifier = Modifier.size(18.dp))
            }
        } else {
            Spacer(modifier = Modifier.width(10.dp))
        }
    }
}

@Composable
private fun SectionHeader(icon: ImageVector, title: String, tint: Color) {
    Row(
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(12.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.SemiBold
        )
    }
}

/** One place in a list, with a star to add or remove it from favourites. */
@Composable
fun PlaceRow(
    place: DestinationSuggestion,
    leadingIcon: ImageVector,
    favorite: Boolean,
    trailingText: String?,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    testTag: String,
    /** Shows a pencil to give the place the driver's own label ("Work"). */
    onEditLabel: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 2.dp, top = 4.dp, bottom = 4.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(leadingIcon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = place.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            // A labelled place still says what it really is underneath ("Work" over "Acme Inc").
            val realName = place.shortName.takeIf { place.title != place.shortName }
            val sub = listOfNotNull(realName, place.category, place.displayName.takeIf { it != place.shortName }).joinToString(" • ")
            if (sub.isNotBlank()) {
                Text(
                    text = sub,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (trailingText != null) {
            Text(text = trailingText, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (onEditLabel != null) {
            IconButton(onClick = onEditLabel, modifier = Modifier.size(38.dp).testTag("${testTag}_label")) {
                Icon(
                    imageVector = Icons.Outlined.Edit,
                    contentDescription = if (place.label != null) "Change label" else "Add a label",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        IconButton(onClick = onToggleFavorite, modifier = Modifier.size(38.dp)) {
            Icon(
                imageVector = if (favorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                contentDescription = if (favorite) "Remove from favorites" else "Add to favorites",
                tint = if (favorite) StarGold else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

/** Side bar of starred places, opened from the bookmark button on the map. */
@Composable
fun SavedPlacesSidebar(
    visible: Boolean,
    home: DestinationSuggestion?,
    favorites: List<DestinationSuggestion>,
    onSelect: (DestinationSuggestion) -> Unit,
    onRemove: (DestinationSuggestion) -> Unit,
    onRemoveHome: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    /** Gives a saved place the driver's own label, or removes it (null). */
    onSetLabel: ((DestinationSuggestion, String?) -> Unit)? = null
) {
    var labelFor by remember { mutableStateOf<DestinationSuggestion?>(null) }
    labelFor?.let { place ->
        PlaceLabelDialog(
            place = place,
            onSave = { label ->
                onSetLabel?.invoke(place, label)
                labelFor = null
            },
            onDismiss = { labelFor = null }
        )
    }
    Box(modifier = modifier.fillMaxSize()) {
        AnimatedVisibility(visible = visible, enter = fadeIn(), exit = fadeOut()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.35f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
            )
        }
        AnimatedVisibility(
            visible = visible,
            enter = slideInHorizontally { -it },
            exit = slideOutHorizontally { -it },
            modifier = Modifier.zIndex(1f)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = kudariShadow(12.dp),
                shape = RoundedCornerShape(topEnd = 18.dp, bottomEnd = 18.dp),
                modifier = Modifier
                    .fillMaxHeight()
                    .widthIn(min = 260.dp, max = 320.dp)
                    .testTag("saved_places_sidebar")
            ) {
                Column(modifier = Modifier.statusBarsPadding().padding(vertical = 12.dp)) {
                    Row(
                        modifier = Modifier.padding(start = 16.dp, end = 4.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Bookmarks, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Saved places",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close saved places")
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    if (home != null) {
                        HomeRow(
                            home = home,
                            onClick = { onSelect(SavedPlacesStore.homeSuggestion(home)) },
                            onRemove = onRemoveHome,
                            testTag = "saved_home"
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    }
                    if (favorites.isEmpty()) {
                        Text(
                            text = "Tap the star next to any search result, recent place or destination to save it here. Tap the house on a route card to make it Home. Tap the pencil on a saved place to label it, like \"Work\".",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    } else {
                        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                            favorites.forEachIndexed { idx, place ->
                                PlaceRow(
                                    place = place,
                                    leadingIcon = Icons.Rounded.LocationOn,
                                    favorite = true,
                                    trailingText = null,
                                    onClick = { onSelect(place) },
                                    onToggleFavorite = { onRemove(place) },
                                    testTag = "saved_place_$idx",
                                    onEditLabel = onSetLabel?.let { { labelFor = place } }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Destination header and route choices, shown inside the bottom Start Drive panel once a place
 * is picked.
 */
@Composable
fun RouteChoicesSection(
    destination: DestinationSuggestion,
    isFavorite: Boolean,
    isHome: Boolean,
    routes: List<RouteOption>,
    selectedIndex: Int,
    loading: Boolean,
    error: String?,
    useMetric: Boolean,
    onSelectRoute: (Int) -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleHome: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    /** Gives the destination the driver's own label (saving it), or removes it (null). */
    onSetLabel: ((String?) -> Unit)? = null,
    /** Alerts on the selected route; their icons stay off the map until the drive starts. */
    alertCount: Int = 0
) {
    var editingLabel by remember { mutableStateOf(false) }
    if (editingLabel && onSetLabel != null) {
        PlaceLabelDialog(
            place = destination,
            onSave = { label ->
                onSetLabel(label)
                editingLabel = false
            },
            onDismiss = { editingLabel = false }
        )
    }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.LocationOn, contentDescription = null, tint = SignalCrimson, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "To ${destination.title}",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (destination.category != "Custom stage") {
                IconButton(onClick = onToggleHome, modifier = Modifier.size(34.dp).testTag("home_destination_button")) {
                    Icon(
                        imageVector = if (isHome) Icons.Rounded.Home else Icons.Outlined.Home,
                        contentDescription = if (isHome) "Remove Home" else "Set as Home",
                        tint = if (isHome) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            if (onSetLabel != null && destination.category != "Custom stage" && destination.category != "Home") {
                IconButton(onClick = { editingLabel = true }, modifier = Modifier.size(34.dp).testTag("label_destination_button")) {
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription = if (destination.label != null) "Change label" else "Add a label",
                        tint = if (destination.label != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            if (destination.category != "Custom stage" && destination.category != "Home") {
                IconButton(onClick = onToggleFavorite, modifier = Modifier.size(34.dp).testTag("favorite_destination_button")) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        contentDescription = if (isFavorite) "Remove from favorites" else "Add to favorites",
                        tint = if (isFavorite) StarGold else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            IconButton(onClick = onClear, modifier = Modifier.size(34.dp).testTag("clear_route_button")) {
                Icon(Icons.Rounded.Close, contentDescription = "Clear route", modifier = Modifier.size(18.dp))
            }
        }
        when {
            loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Finding the best routes…", style = MaterialTheme.typography.bodySmall)
            }
            routes.isEmpty() -> Text(
                text = error ?: "No route yet",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            else -> Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                routes.forEachIndexed { idx, route ->
                    RouteChoiceCard(
                        route = route,
                        selected = idx == selectedIndex,
                        fastest = idx == 0,
                        useMetric = useMetric,
                        onClick = { onSelectRoute(idx) },
                        modifier = Modifier.testTag("route_choice_$idx")
                    )
                }
            }
        }
        val alerts = com.kudari.app.model.RouteAlerts.label(alertCount)
        if (alerts != null && !loading && routes.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.testTag("route_alert_count")) {
                Icon(
                    imageVector = com.kudari.app.model.RoadReportType.HAZARD.icon,
                    contentDescription = null,
                    tint = SolarAmber,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(alerts, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun RouteChoiceCard(
    route: RouteOption,
    selected: Boolean,
    fastest: Boolean,
    useMetric: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val trafficColor = when (route.congestionLevel) {
        CongestionLevel.CLEAR -> HyperMint
        CongestionLevel.MODERATE -> SolarAmber
        CongestionLevel.HEAVY -> SignalCrimson
    }
    Surface(
        onClick = onClick,
        shape = kudariShape(10.dp),
        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.widthIn(min = 128.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(
                text = UnitFormatter.formatEta(route.durationSeconds),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = trafficColor
            )
            Text(
                text = UnitFormatter.formatDistance(route.distanceMeters, useMetric),
                style = MaterialTheme.typography.labelMedium
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = if (fastest) "Fastest • ${route.congestionLevel.label}" else route.congestionLevel.label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            routeTrafficNote(route)?.let { note ->
                Text(
                    text = note,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = trafficColor,
                    maxLines = 1
                )
            }
        }
    }
}

/** "+13 min traffic • Crash" under a route's ETA, or null when the route is clear. */
internal fun routeTrafficNote(route: RouteOption): String? {
    val parts = mutableListOf<String>()
    val delayMin = route.trafficDelaySeconds / 60L
    if (delayMin >= 1L) parts += "+$delayMin min traffic"
    val crashes = route.trafficAlerts.count { it.type == com.kudari.app.model.RoadReportType.ACCIDENT }
    if (crashes > 0) parts += if (crashes == 1) "Crash" else "$crashes crashes"
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" • ")
}

/**
 * Lets the driver name a saved place in their own words ("Work", "Mom's"), with one-tap ideas.
 * Saving a label also saves the place to favourites. [onSave] gets null to remove the label.
 */
@Composable
fun PlaceLabelDialog(
    place: DestinationSuggestion,
    onSave: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember(place) { mutableStateOf(place.label.orEmpty()) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (place.label != null) "Change label" else "Label this place") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = place.displayName.ifBlank { place.shortName },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                androidx.compose.material3.OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(SavedPlacesStore.MAX_LABEL_LENGTH) },
                    singleLine = true,
                    label = { Text("Label") },
                    placeholder = { Text("Work, Gym, Mom's…") },
                    keyboardOptions = KeyboardOptions(
                        capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Words,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(onDone = { onSave(SavedPlacesStore.cleanLabel(text)) }),
                    modifier = Modifier.fillMaxWidth().testTag("place_label_field")
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SavedPlacesStore.LABEL_IDEAS.forEach { idea ->
                        androidx.compose.material3.AssistChip(
                            onClick = { text = idea },
                            label = { Text(idea) }
                        )
                    }
                }
                Text(
                    text = "Labeled places are saved to favorites, and typing the label in search finds them.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(
                onClick = { onSave(SavedPlacesStore.cleanLabel(text)) },
                enabled = SavedPlacesStore.cleanLabel(text) != null,
                modifier = Modifier.testTag("place_label_save")
            ) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (place.label != null) {
                    androidx.compose.material3.TextButton(onClick = { onSave(null) }) { Text("Remove label") }
                }
                androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    )
}

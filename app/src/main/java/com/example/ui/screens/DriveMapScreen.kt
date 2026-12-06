package com.example.ui.screens

import com.example.ui.theme.kudariShadow
import kotlin.math.roundToInt
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import com.example.ui.theme.kudariShape
import com.example.ui.theme.kudariIconShape
import com.example.ui.theme.isRallyUi
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import com.example.ui.components.ChamferedShape
import com.example.ui.components.RallyCaption
import com.example.ui.components.RallyGMeter
import com.example.ui.components.RallyLiveryStripes
import com.example.ui.components.RallyPrimaryButton
import com.example.ui.components.RallySecondaryButton
import com.example.ui.theme.RallyLabelStyle
import com.example.ui.theme.RallyNumberStyle
import com.example.ui.viewmodel.PlannerField
import com.example.ui.components.SavedPlacesSidebar
import com.example.ui.components.SwipeRightToDismiss
import com.example.ui.components.RoutePlannerBox
import com.example.ui.components.RouteChoicesSection
import com.example.ui.components.RecentPlacesPopup
import com.example.data.SavedPlacesStore
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddAlert
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Directions
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Hotel
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LocalHospital
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.NearMe
import androidx.compose.material.icons.rounded.Park
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.R
import com.example.data.GpsTelemetryManager
import com.example.data.MapTileCache
import com.example.model.DestinationSuggestion
import com.example.model.DriveTrip
import com.example.model.GeoPointData
import com.example.navigation.formatStageTime
import com.example.model.MapPoiItem
import com.example.model.MapStyle
import com.example.model.PoiCategory
import com.example.model.RecordingState
import com.example.model.RoadReportType
import com.example.model.RouteLineColor
import com.example.model.RouteLineStyle
import com.example.model.UnitFormatter
import com.example.ui.components.InteractiveRouteMap
import com.example.ui.components.MapCameraState
import com.example.ui.components.MapLayersPanel
import com.example.ui.components.PoiCategoryBadge
import com.example.ui.components.hint
import com.example.ui.components.icon
import com.example.ui.components.SpeedLimitAlertSheet
import com.example.ui.components.PaceNoteBanner
import com.example.ui.theme.HyperMint
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.SolarAmber
import com.example.ui.theme.TelemetryNumberStyle
import com.example.ui.viewmodel.DrivePulseViewModel
import com.example.ui.viewmodel.DriveSessionUiState
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DriveMapScreen(
    session: DriveSessionUiState,
    tileCache: MapTileCache,
    viewModel: DrivePulseViewModel,
    isDarkThemeActive: Boolean,
    onRequestLocationPermission: () -> Unit,
    onOpenTrafficTab: () -> Unit,
    onInspectSavedTrip: (DriveTrip) -> Unit,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current

    var followGps by remember { mutableStateOf(true) }
    val cameraState = remember {
        MapCameraState(
            initialLat = session.currentLocation?.lat ?: 37.7749,
            initialLng = session.currentLocation?.lng ?: -122.4194,
            initialZoom = 16.6
        )
    }
    // 2D top-down vs tilted 3D view with extruded buildings, remembered across launches.
    val mapViewPrefs = remember {
        context.getSharedPreferences("kudari_map_view", android.content.Context.MODE_PRIVATE)
    }
    var map3d by remember { mutableStateOf(mapViewPrefs.getBoolean("three_d", true)) }
    // Place types the driver turned off in the Layers panel.
    var hiddenPoiCategories by remember {
        mutableStateOf(
            mapViewPrefs.getStringSet("hidden_poi", emptySet()).orEmpty()
                .mapNotNull { PoiCategory.fromKey(it) }.toSet()
        )
    }
    val togglePoiCategory: (PoiCategory) -> Unit = { category ->
        hiddenPoiCategories = if (category in hiddenPoiCategories) {
            hiddenPoiCategories - category
        } else {
            hiddenPoiCategories + category
        }
        mapViewPrefs.edit().putStringSet("hidden_poi", hiddenPoiCategories.map { it.name }.toSet()).apply()
    }
    var showPlaces by remember { mutableStateOf(mapViewPrefs.getBoolean("show_poi", true)) }
    val setShowPlaces: (Boolean) -> Unit = { show ->
        showPlaces = show
        mapViewPrefs.edit().putBoolean("show_poi", show).apply()
    }
    val toggleMap3d: () -> Unit = {
        map3d = !map3d
        mapViewPrefs.edit().putBoolean("three_d", map3d).apply()
    }
    var recenterNonce by remember { mutableIntStateOf(0) }
    var showLayersPanel by remember { mutableStateOf(false) }
    // Portrait layout guard: the right-edge map buttons slide up so they never sit under the
    // bottom dock (whose height changes with route choices, road name and UI style).
    var dockTopPx by remember { mutableFloatStateOf(Float.MAX_VALUE) }
    var controlsNaturalTopPx by remember { mutableFloatStateOf(0f) }
    var controlsNaturalBottomPx by remember { mutableFloatStateOf(0f) }
    var showSpeedLimitSheet by remember { mutableStateOf(false) }
    var showReportSheet by remember { mutableStateOf(false) }
    var reportNote by remember { mutableStateOf("") }
    var tappedPoi by remember { mutableStateOf<MapPoiItem?>(null) }
    var searchFocused by remember { mutableStateOf(false) }
    var showSavedPlaces by remember { mutableStateOf(false) }

    val mapStyle = MapStyle.fromKey(session.preferences.mapStyle)
    val lineStyle = RouteLineStyle.fromKey(session.preferences.lineStyle)
    val lineColor = RouteLineColor.fromKey(session.preferences.lineColorKey)
    val useMetric = session.preferences.useMetricUnits
    val isDriving = session.recordingState != RecordingState.IDLE

    // Drives follow behind the car (heading-up). When the drive ends, turn the map back to north
    // and pick the car back up.
    LaunchedEffect(isDriving) {
        if (isDriving) {
            followGps = true
            recenterNonce += 1
        } else if (cameraState.bearingDeg != 0.0) {
            val start = cameraState.bearingDeg
            val anim = Animatable(start.toFloat())
            anim.animateTo(if (start > 180.0) 360f else 0f, tween(durationMillis = 500)) {
                cameraState.bearingDeg = (value.toDouble() % 360.0 + 360.0) % 360.0
            }
            cameraState.bearingDeg = 0.0
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isLandscape = maxWidth > maxHeight && (maxWidth >= 560.dp || maxHeight < 500.dp)

        // 1. Full-bleed Interactive Map Canvas
        InteractiveRouteMap(
            cameraState = cameraState,
            mapStyle = mapStyle,
            isDarkTheme = isDarkThemeActive,
            lineStyle = lineStyle,
            lineColor = lineColor,
            lineWidthDp = session.preferences.lineWidthDp.toFloat(),
            currentLocation = session.currentLocation,
            trackedPath = session.trackedPath,
            activeSpeedLimitMph = session.activeSpeedLimitMph,
            routeOptions = session.routeOptions,
            selectedRouteIndex = session.selectedRouteIndex,
            selectedDestination = session.selectedDestination,
            roadReports = session.roadReports,
            osmMarkers = session.osmMarkers,
            nearbyPois = session.nearbyPois,
            showPois = showPlaces,
            hiddenPoiCategories = hiddenPoiCategories,
            followGps = followGps,
            recenterNonce = recenterNonce,
            tileCache = tileCache,
            onUserPan = { followGps = false },
            onPoiTapped = { poi ->
                if (!isDriving) {
                    tappedPoi = poi
                    focusManager.clearFocus()
                    keyboardController?.hide()
                }
            },
            customStart = session.customStart,
            customFinish = session.customFinish,
            onLongPress = { lat, lng ->
                if (!isDriving) viewModel.onMapLongPress(lat, lng)
                tappedPoi = null
                focusManager.clearFocus()
                keyboardController?.hide()
            },
            threeD = map3d,
            headingUpFollow = isDriving,
            modifier = Modifier.fillMaxSize()
        )

        // Rally pace note for the next corner (turn, distance to it, road name)
        val paceNote = session.paceNote
        // Directions only show once Start Drive is pressed.
        if (isDriving && paceNote != null && session.selectedDestination != null) {
            PaceNoteBanner(
                guidance = paceNote,
                useMetric = useMetric,
                rerouting = session.rerouting,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .zIndex(4f)
                    .statusBarsPadding()
                    .padding(
                        top = if (isLandscape) 8.dp else 62.dp,
                        start = if (isLandscape) 72.dp else 12.dp,
                        end = if (isLandscape) 72.dp else 12.dp
                    )
            )
        }

        // Stage timer while a custom stage is running, and the last stage time after the finish
        if (session.customStart != null && (session.stageStartedAtMs != null || session.lastStageTimeMs != null)) {
            StageTimerPill(
                startedAtMs = session.stageStartedAtMs,
                lastStageTimeMs = session.lastStageTimeMs,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .zIndex(4f)
                    .navigationBarsPadding()
                    .padding(bottom = 12.dp)
            )
        }

        if (isDriving) {
            // =========================================================================
            // ACTIVE DRIVE MODE (Portrait & Landscape):
            // - Big search bar at top is GONE!
            // - Clean shadcn Pause/Stop controls top-left
            // - Speed Limit sign anchored bottom-right + optional Current Speed beside it
            // =========================================================================

            // Top-Left: Minimalist Pause / Stop Drive Control Capsule
            ActiveDriveControlCapsule(
                recordingState = session.recordingState,
                onPauseResume = {
                    if (session.recordingState == RecordingState.RECORDING) {
                        viewModel.pauseDrive()
                    } else {
                        viewModel.resumeDrive()
                    }
                },
                onStopAndSave = { viewModel.stopAndSaveDrive() },
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .zIndex(3f)
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            )

            // Top-Right: Recenter GPS + 2D/3D view toggle
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .zIndex(3f)
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ShadcnMapIconButton(
                    icon = Icons.Rounded.MyLocation,
                    contentDescription = stringResource(R.string.cd_recenter_gps),
                    highlighted = followGps,
                    size = 44.dp,
                    testTag = "recenter_gps_button",
                    onClick = {
                        followGps = true
                        recenterNonce += 1
                    }
                )
                MapViewModeButton(is3d = map3d, size = 44.dp, onClick = toggleMap3d)
                MapCompassButton(cameraState = cameraState, size = 44.dp)
                // Road alerts are reported while driving, so the button only shows then.
                ShadcnMapIconButton(
                    icon = Icons.Rounded.AddAlert,
                    contentDescription = "Report police, accident, or hazard",
                    highlighted = false,
                    size = 44.dp,
                    testTag = "report_incident_fab",
                    onClick = { showReportSheet = true }
                )
            }

            // Sleek Compact Speeding Alert Pill (Top-Center in landscape, below controls in portrait)
            AnimatedVisibility(
                visible = session.speedViolationActive,
                enter = slideInVertically() + fadeIn(),
                exit = slideOutVertically() + fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .zIndex(2f)
                    .statusBarsPadding()
                    .padding(
                        top = when {
                            session.paceNote != null && session.selectedDestination != null ->
                                if (isLandscape) 104.dp else 160.dp
                            isLandscape -> 10.dp
                            else -> 66.dp
                        },
                        start = 16.dp,
                        end = 16.dp
                    )
            ) {
                SpeedViolationPill(
                    excessSpeedMph = session.excessSpeedMph,
                    limitMph = session.activeSpeedLimitMph,
                    useMetric = useMetric
                )
            }

            // Bottom-Left: Minimal OSM Attribution
            OsmAttributionPill(
                isSatellite = mapStyle == MapStyle.SATELLITE,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            )

            // Bottom-Right Corner: Current Speed (toggleable in Settings) + Speed Limit Sign
            SpeedAndLimitCornerCluster(
                showCurrentSpeed = session.showCurrentSpeedWhileDriving,
                currentSpeedMph = session.currentSpeedMph,
                speedLimitMph = session.activeSpeedLimitMph,
                upcomingLimitMph = session.upcomingSpeedLimitMph,
                isViolating = session.speedViolationActive,
                useMetric = useMetric,
                onTapSpeedLimit = { showSpeedLimitSheet = true },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .zIndex(3f)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            )
        } else {
            // =========================================================================
            // IDLE / PRE-DRIVE MODE (Distinct Portrait vs. Landscape shadcn/ui Layouts)
            // =========================================================================
            val searchWidthModifier = if (isLandscape) {
                Modifier
                    .align(Alignment.TopStart)
                    .widthIn(max = 340.dp)
            } else {
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .widthIn(max = 580.dp)
            }

            // 2. Top Floating Search & Contextual Notices (Hidden during Active Drive)
            Column(
                modifier = searchWidthModifier
                    .zIndex(3f)
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (session.routePlannerOpen) {
                    RoutePlannerBox(
                        startQuery = session.startQuery,
                        startLabel = session.customStartLabel,
                        destinationQuery = session.destinationQuery,
                        activeField = session.plannerActiveField,
                        isSearching = session.searchingDestinations,
                        onStartQueryChange = { typed ->
                            viewModel.onStartQueryChanged(typed, cameraState.centerLat, cameraState.centerLng)
                        },
                        onDestinationQueryChange = { typed ->
                            viewModel.setPlannerActiveField(PlannerField.DESTINATION)
                            viewModel.onDestinationQueryChanged(
                                query = typed,
                                fallbackLat = cameraState.centerLat,
                                fallbackLng = cameraState.centerLng
                            )
                        },
                        onFieldFocused = { viewModel.setPlannerActiveField(it) },
                        onFocusChange = { searchFocused = it },
                        onSearchAction = { keyboardController?.hide() },
                        onUseMyLocation = { viewModel.useCurrentLocationAsStart() },
                        onSwap = { viewModel.swapPlannerFields() },
                        onClose = {
                            viewModel.closeRoutePlanner()
                            focusManager.clearFocus()
                            keyboardController?.hide()
                        }
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            ShadcnSearchBar(
                                query = session.destinationQuery,
                                hasSelectedDestination = session.selectedDestination != null,
                                hasSuggestions = session.destinationSuggestions.isNotEmpty(),
                                isSearching = session.searchingDestinations,
                                onQueryChange = { typed ->
                                    viewModel.onDestinationQueryChanged(
                                        query = typed,
                                        fallbackLat = cameraState.centerLat,
                                        fallbackLng = cameraState.centerLng
                                    )
                                },
                                onSearchAction = {
                                    viewModel.searchDestinations(
                                        fallbackLat = cameraState.centerLat,
                                        fallbackLng = cameraState.centerLng
                                    )
                                    keyboardController?.hide()
                                },
                                onClear = {
                                    viewModel.clearDestinationRoute()
                                    focusManager.clearFocus()
                                    keyboardController?.hide()
                                },
                                onFocusChange = { searchFocused = it },
                                onOpenDirections = {
                                    viewModel.openRoutePlanner(
                                        if (session.selectedDestination != null) PlannerField.START else PlannerField.DESTINATION
                                    )
                                }
                            )
                        }
                        // Saved places, right beside the search bar
                        ShadcnMapIconButton(
                            icon = Icons.Rounded.Bookmarks,
                            contentDescription = "Saved places",
                            highlighted = session.favoritePlaces.isNotEmpty(),
                            size = 46.dp,
                            testTag = "saved_places_button",
                            onClick = { showSavedPlaces = true }
                        )
                    }
                }

                // Recent searches & favorites when the search box is tapped
                val activeQuery = if (session.routePlannerOpen && session.plannerActiveField == PlannerField.START) {
                    session.startQuery
                } else {
                    session.destinationQuery.takeIf { session.selectedDestination == null || session.routePlannerOpen } ?: ""
                }
                val showPlacesPopup = searchFocused &&
                    session.destinationSuggestions.isEmpty() &&
                    (activeQuery.isBlank() || session.selectedDestination?.shortName == activeQuery) &&
                    (session.recentPlaces.isNotEmpty() || session.favoritePlaces.isNotEmpty() || session.homePlace != null)
                if (showPlacesPopup) {
                    RecentPlacesPopup(
                        home = session.homePlace,
                        recents = session.recentPlaces,
                        favorites = session.favoritePlaces,
                        isFavorite = { place -> session.favoritePlaces.any { SavedPlacesStore.samePlace(it, place) } },
                        maxHeight = if (isLandscape) 200.dp else 300.dp,
                        onSelect = { place ->
                            viewModel.selectPlace(place)
                            focusManager.clearFocus()
                            keyboardController?.hide()
                        },
                        onToggleFavorite = { viewModel.toggleFavorite(it) },
                        onClearRecents = { viewModel.clearRecentPlaces() }
                    )
                }

                // Nearby-First Suggestions Dropdown
                if (session.destinationSuggestions.isNotEmpty()) {
                    ShadcnSuggestionsCard(
                        suggestions = session.destinationSuggestions,
                        hasLiveLocation = session.currentLocation != null,
                        useMetric = useMetric,
                        maxHeight = if (isLandscape) 180.dp else 260.dp,
                        isFavorite = { place -> session.favoritePlaces.any { SavedPlacesStore.samePlace(it, place) } },
                        onToggleFavorite = { viewModel.toggleFavorite(it) },
                        onSelect = { suggestion ->
                            viewModel.selectPlace(suggestion)
                            focusManager.clearFocus()
                            keyboardController?.hide()
                            if (session.currentLocation == null) {
                                followGps = false
                                cameraState.snapTo(suggestion.lat, suggestion.lng)
                            }
                        },
                        onClose = {
                            viewModel.dismissDestinationSuggestions()
                            focusManager.clearFocus()
                            keyboardController?.hide()
                        }
                    )
                }

                // Tapped Rally Waypoint Card
                val selectedPoi = tappedPoi
                if (selectedPoi != null && session.destinationSuggestions.isEmpty()) {
                    TappedWaypointCard(
                        poi = selectedPoi,
                        currentLocation = session.currentLocation,
                        isDarkTheme = isDarkThemeActive,
                        useMetric = useMetric,
                        onRoute = { distMeters ->
                            viewModel.selectDestination(
                                DestinationSuggestion(
                                    displayName = selectedPoi.name,
                                    shortName = selectedPoi.name,
                                    lat = selectedPoi.lat,
                                    lng = selectedPoi.lng,
                                    distanceMeters = distMeters,
                                    category = selectedPoi.category.displayName
                                )
                            )
                            tappedPoi = null
                        },
                        onClose = { tappedPoi = null }
                    )
                }

                // GPS Permission Prompt (when not granted)
                if (!session.hasLocationPermission) {
                    Surface(
                        shape = kudariShape(12.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
                        border = BorderStroke(1.dp, SolarAmber.copy(alpha = 0.7f)),
                        shadowElevation = kudariShadow(3.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.gps_permission_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = SolarAmber,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = stringResource(R.string.gps_permission_body),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(
                                onClick = onRequestLocationPermission,
                                shape = kudariShape(8.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                modifier = Modifier.testTag("grant_gps_permission_button")
                            ) {
                                Text(
                                    text = stringResource(R.string.gps_permission_grant),
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                // Post-Save Quick Jump Banner
                val savedTrip = session.lastSavedTrip
                if (savedTrip != null) {
                    // Swipe right to dismiss the banner.
                    SwipeRightToDismiss(
                        resetKey = savedTrip.id,
                        onDismissed = { viewModel.clearLastSavedTripNotice() },
                        modifier = Modifier.fillMaxWidth().testTag("saved_trip_banner")
                    ) {
                        Surface(
                            shape = kudariShape(12.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
                            border = BorderStroke(1.dp, HyperMint),
                            shadowElevation = kudariShadow(3.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Drive Saved",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = HyperMint,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "${UnitFormatter.formatDistance(savedTrip.distanceMeters, useMetric)} • Max ${
                                            UnitFormatter.formatSpeedDecimal(savedTrip.maxSpeedMph, useMetric)
                                        }",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                TextButton(
                                    onClick = {
                                        viewModel.clearLastSavedTripNotice()
                                        onInspectSavedTrip(savedTrip)
                                    },
                                    modifier = Modifier.testTag("view_saved_trip_stats_button")
                                ) {
                                    Text("Replay & Stats", color = HyperMint, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

            // 3. Map Tool Controls — Horizontal Top-Right in Landscape, Vertical Right-Edge in Portrait
            if (isLandscape) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .zIndex(2f)
                        .statusBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ShadcnMapIconButton(
                        icon = Icons.Rounded.Layers,
                        contentDescription = stringResource(R.string.cd_customize_layers),
                        highlighted = true,
                        size = 42.dp,
                        testTag = "customize_map_line_button",
                        onClick = { showLayersPanel = !showLayersPanel }
                    )
                    MapViewModeButton(is3d = map3d, size = 42.dp, onClick = toggleMap3d)
                    MapCompassButton(cameraState = cameraState, size = 42.dp)
                    ShadcnMapIconButton(
                        icon = Icons.Rounded.MyLocation,
                        contentDescription = stringResource(R.string.cd_recenter_gps),
                        highlighted = followGps,
                        size = 42.dp,
                        testTag = "recenter_gps_button",
                        onClick = {
                            followGps = true
                            recenterNonce += 1
                        }
                    )
                    ShadcnMapIconButton(
                        icon = Icons.Rounded.Add,
                        contentDescription = stringResource(R.string.cd_zoom_in),
                        highlighted = false,
                        size = 42.dp,
                        testTag = "zoom_in_button",
                        onClick = { cameraState.zoomBy(1.0) }
                    )
                    ShadcnMapIconButton(
                        icon = Icons.Rounded.Remove,
                        contentDescription = stringResource(R.string.cd_zoom_out),
                        highlighted = false,
                        size = 42.dp,
                        testTag = "zoom_out_button",
                        onClick = { cameraState.zoomBy(-1.0) }
                    )
                }
            } else {
                val density = LocalDensity.current
                val controlsGapPx = with(density) { 10.dp.toPx() }
                val controlsMinTopPx = with(density) { 120.dp.toPx() }
                val controlsShiftPx = run {
                    val overlap = controlsNaturalBottomPx + controlsGapPx - dockTopPx
                    if (overlap <= 0f || dockTopPx == Float.MAX_VALUE) 0f
                    else -overlap.coerceAtMost((controlsNaturalTopPx - controlsMinTopPx).coerceAtLeast(0f))
                }
                Column(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .zIndex(2f)
                        .padding(end = 12.dp)
                        .onGloballyPositioned { coords ->
                            val top = coords.positionInRoot().y
                            controlsNaturalTopPx = top
                            controlsNaturalBottomPx = top + coords.size.height
                        }
                        .offset { IntOffset(0, controlsShiftPx.roundToInt()) },
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ShadcnMapIconButton(
                        icon = Icons.Rounded.Layers,
                        contentDescription = stringResource(R.string.cd_customize_layers),
                        highlighted = true,
                        size = 44.dp,
                        testTag = "customize_map_line_button",
                        onClick = { showLayersPanel = !showLayersPanel }
                    )
                    MapViewModeButton(is3d = map3d, size = 44.dp, onClick = toggleMap3d)
                    MapCompassButton(cameraState = cameraState, size = 44.dp)
                    ShadcnMapIconButton(
                        icon = Icons.Rounded.MyLocation,
                        contentDescription = stringResource(R.string.cd_recenter_gps),
                        highlighted = followGps,
                        size = 44.dp,
                        testTag = "recenter_gps_button",
                        onClick = {
                            followGps = true
                            recenterNonce += 1
                        }
                    )
                    ShadcnMapIconButton(
                        icon = Icons.Rounded.Add,
                        contentDescription = stringResource(R.string.cd_zoom_in),
                        highlighted = false,
                        size = 44.dp,
                        testTag = "zoom_in_button",
                        onClick = { cameraState.zoomBy(1.0) }
                    )
                    ShadcnMapIconButton(
                        icon = Icons.Rounded.Remove,
                        contentDescription = stringResource(R.string.cd_zoom_out),
                        highlighted = false,
                        size = 44.dp,
                        testTag = "zoom_out_button",
                        onClick = { cameraState.zoomBy(-1.0) }
                    )
                }
            }

            // 4. Bottom Pre-Drive Controls — Split Corners in Landscape, Sleek shadcn Dock in Portrait
            if (isLandscape) {
                // Bottom-Left: Compact Start Drive + Style Dock
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .zIndex(2f)
                        .widthIn(max = 310.dp)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OsmAttributionPill(isSatellite = mapStyle == MapStyle.SATELLITE)
                    Surface(
                        shape = if (isRallyUi) remember { ChamferedShape(cut = 12.dp, radius = 6.dp) } else RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        shadowElevation = kudariShadow(4.dp)
                    ) {
                      Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        session.selectedDestination?.let { dest ->
                            RouteChoicesSection(
                                destination = dest,
                                isFavorite = session.favoritePlaces.any { SavedPlacesStore.samePlace(it, dest) },
                                isHome = SavedPlacesStore.isHome(session.homePlace, dest),
                                routes = session.routeOptions,
                                selectedIndex = session.selectedRouteIndex,
                                loading = session.trafficLoading,
                                error = session.trafficError,
                                useMetric = useMetric,
                                onSelectRoute = { viewModel.selectRouteOption(it) },
                                onToggleFavorite = { viewModel.toggleFavorite(dest) },
                                onToggleHome = { viewModel.toggleHome(dest) },
                                onClear = {
                                    viewModel.clearDestinationRoute()
                                    if (session.routePlannerOpen) viewModel.closeRoutePlanner()
                                }
                            )
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            StartDrivePrimaryButton(
                                savingTrip = session.savingTrip,
                                onClick = {
                                    if (!session.hasLocationPermission) onRequestLocationPermission()
                                    else viewModel.startDrive()
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                            )
                            if (isRallyUi) {
                                RallySecondaryButton(
                                    text = "Style",
                                    icon = Icons.Rounded.Layers,
                                    onClick = { showLayersPanel = !showLayersPanel },
                                    contentPadding = PaddingValues(horizontal = 14.dp),
                                    modifier = Modifier
                                        .height(44.dp)
                                        .testTag("open_style_studio_button")
                                )
                            } else {
                                OutlinedButton(
                                    onClick = { showLayersPanel = !showLayersPanel },
                                    shape = RoundedCornerShape(6.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    contentPadding = PaddingValues(horizontal = 12.dp),
                                    modifier = Modifier
                                        .height(44.dp)
                                        .testTag("open_style_studio_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Layers,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Style",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                      }
                    }
                }

                // Bottom-Right Corner: Current Speed + Speed Limit Sign (NEVER in the middle!)
                SpeedAndLimitCornerCluster(
                    showCurrentSpeed = session.showCurrentSpeedWhileDriving,
                    currentSpeedMph = session.currentSpeedMph,
                    speedLimitMph = session.activeSpeedLimitMph,
                    isViolating = session.speedViolationActive,
                    useMetric = useMetric,
                    onTapSpeedLimit = { showSpeedLimitSheet = true },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .zIndex(2f)
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                )
            } else {
                // Portrait Bottom Dock: Speed Limit anchored at FAR RIGHT, never in the middle!
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .zIndex(2f)
                        .fillMaxWidth()
                        .widthIn(max = 580.dp)
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .onGloballyPositioned { dockTopPx = it.positionInRoot().y },
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Attribution on left + Speed Limit Sign cleanly floated on bottom-right above dock
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        OsmAttributionPill(isSatellite = mapStyle == MapStyle.SATELLITE)
                        SpeedLimitRoadSign(
                            speedLimitMph = session.activeSpeedLimitMph,
                            isViolating = session.speedViolationActive,
                            useMetric = useMetric,
                            onClick = { showSpeedLimitSheet = true }
                        )
                    }

                    if (isRallyUi) {
                        // Rally cockpit dock: chamfered timing-board card with livery stripes
                        val dockShape = remember { ChamferedShape(cut = 16.dp, radius = 8.dp) }
                        Surface(
                            shape = dockShape,
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
                            border = BorderStroke(
                                width = 1.dp,
                                color = if (session.speedViolationActive) SignalCrimson else MaterialTheme.colorScheme.outlineVariant
                            ),
                            shadowElevation = kudariShadow(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 0.dp, bottom = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                RallyLiveryStripes(
                                    color = if (session.speedViolationActive) SignalCrimson else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .width(150.dp)
                                        .height(4.dp)
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.Bottom,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    // Left: slanted rally speedometer
                                    Column {
                                        RallyCaption("Speed")
                                        Row(verticalAlignment = Alignment.Bottom) {
                                            Text(
                                                text = UnitFormatter.formatSpeedInt(rememberSmoothedTelemetry(session.currentSpeedMph), useMetric),
                                                style = RallyNumberStyle.copy(fontSize = 54.sp, lineHeight = 50.sp),
                                                color = if (session.speedViolationActive) SignalCrimson else MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.testTag("live_speed_readout")
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = UnitFormatter.speedUnit(useMetric).uppercase(),
                                                style = RallyLabelStyle.copy(fontSize = 14.sp),
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.padding(bottom = 6.dp)
                                            )
                                        }
                                    }

                                    // Right: G meter (rev-light segments) + road context
                                    val smoothedG = rememberSmoothedTelemetry(session.currentGForce, durationMs = 220)
                                    Column(
                                        horizontalAlignment = Alignment.End,
                                        modifier = Modifier.padding(bottom = 4.dp)
                                    ) {
                                        // The G meter only appears once a drive has started.
                                        if (isDriving) {
                                            Row(verticalAlignment = Alignment.Bottom) {
                                                RallyCaption("G-Meter", modifier = Modifier.padding(bottom = 3.dp))
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text(
                                                    text = UnitFormatter.formatGValue(smoothedG),
                                                    style = RallyNumberStyle.copy(fontSize = 22.sp, lineHeight = 22.sp),
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.testTag("avg_accel_readout")
                                                )
                                            }
                                            Spacer(modifier = Modifier.height(5.dp))
                                            RallyGMeter(
                                                gValue = smoothedG,
                                                modifier = Modifier
                                                    .width(128.dp)
                                                    .height(7.dp)
                                            )
                                        }
                                        if (!session.activeRoadName.isNullOrBlank()) {
                                            Spacer(modifier = Modifier.height(5.dp))
                                            Text(
                                                text = session.activeRoadName.uppercase(),
                                                style = RallyLabelStyle.copy(fontSize = 11.sp, lineHeight = 13.sp, letterSpacing = 0.8.sp),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.widthIn(max = 150.dp)
                                            )
                                        }
                                    }
                                }

                                // Route choices for the picked destination sit right above Start Drive
                                session.selectedDestination?.let { dest ->
                                    RouteChoicesSection(
                                        destination = dest,
                                        isFavorite = session.favoritePlaces.any { SavedPlacesStore.samePlace(it, dest) },
                                        isHome = SavedPlacesStore.isHome(session.homePlace, dest),
                                        routes = session.routeOptions,
                                        selectedIndex = session.selectedRouteIndex,
                                        loading = session.trafficLoading,
                                        error = session.trafficError,
                                        useMetric = useMetric,
                                        onSelectRoute = { viewModel.selectRouteOption(it) },
                                        onToggleFavorite = { viewModel.toggleFavorite(dest) },
                                        onToggleHome = { viewModel.toggleHome(dest) },
                                        onClear = {
                                            viewModel.clearDestinationRoute()
                                            if (session.routePlannerOpen) viewModel.closeRoutePlanner()
                                        }
                                    )
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                }

                                // Primary Action Row: Start Drive + Style
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    StartDrivePrimaryButton(
                                        savingTrip = session.savingTrip,
                                        onClick = {
                                            if (!session.hasLocationPermission) onRequestLocationPermission()
                                            else viewModel.startDrive()
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                    )
                                    RallySecondaryButton(
                                        text = "Style",
                                        icon = Icons.Rounded.Layers,
                                        onClick = { showLayersPanel = !showLayersPanel },
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("open_style_studio_button")
                                    )
                                }
                            }
                        }
                    } else {
                        // Crisp shadcn/ui Pre-Drive Cockpit Dock
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
                            border = BorderStroke(
                                width = 1.dp,
                                color = if (session.speedViolationActive) SignalCrimson else MaterialTheme.colorScheme.outlineVariant
                            ),
                            shadowElevation = kudariShadow(4.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    // Left: Crisp Tabular Speedometer
                                    Row(verticalAlignment = Alignment.Bottom) {
                                        Text(
                                            text = UnitFormatter.formatSpeedInt(rememberSmoothedTelemetry(session.currentSpeedMph), useMetric),
                                            style = TelemetryNumberStyle.copy(fontSize = 36.sp, lineHeight = 36.sp),
                                            color = if (session.speedViolationActive) SignalCrimson else MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.testTag("live_speed_readout")
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = UnitFormatter.speedUnit(useMetric).uppercase(),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(bottom = 5.dp)
                                        )
                                    }

                                    // Right: Compact G-Force & Road Context Badge
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        if (isDriving) {
                                            Column(horizontalAlignment = Alignment.End) {
                                                Text(
                                                    text = "G-force",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                Text(
                                                    text = UnitFormatter.formatGValue(rememberSmoothedTelemetry(session.currentGForce, durationMs = 220)),
                                                    style = TelemetryNumberStyle.copy(fontSize = 15.sp),
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.testTag("avg_accel_readout")
                                                )
                                            }
                                        }
                                        if (!session.activeRoadName.isNullOrBlank()) {
                                            if (isDriving) {
                                                VerticalDivider(
                                                    modifier = Modifier.height(26.dp),
                                                    color = MaterialTheme.colorScheme.outlineVariant
                                                )
                                            }
                                            Column(
                                                horizontalAlignment = Alignment.End,
                                                modifier = Modifier.widthIn(max = 120.dp)
                                            ) {
                                                Text(
                                                    text = "Road",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                Text(
                                                    text = session.activeRoadName,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }

                                // Route choices for the picked destination sit right above Start Drive
                                session.selectedDestination?.let { dest ->
                                    RouteChoicesSection(
                                        destination = dest,
                                        isFavorite = session.favoritePlaces.any { SavedPlacesStore.samePlace(it, dest) },
                                        isHome = SavedPlacesStore.isHome(session.homePlace, dest),
                                        routes = session.routeOptions,
                                        selectedIndex = session.selectedRouteIndex,
                                        loading = session.trafficLoading,
                                        error = session.trafficError,
                                        useMetric = useMetric,
                                        onSelectRoute = { viewModel.selectRouteOption(it) },
                                        onToggleFavorite = { viewModel.toggleFavorite(dest) },
                                        onToggleHome = { viewModel.toggleHome(dest) },
                                        onClear = {
                                            viewModel.clearDestinationRoute()
                                            if (session.routePlannerOpen) viewModel.closeRoutePlanner()
                                        }
                                    )
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                }

                                // Primary Action Row: Start Drive + Style
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    StartDrivePrimaryButton(
                                        savingTrip = session.savingTrip,
                                        onClick = {
                                            if (!session.hasLocationPermission) onRequestLocationPermission()
                                            else viewModel.startDrive()
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(46.dp)
                                    )
                                    OutlinedButton(
                                        onClick = { showLayersPanel = !showLayersPanel },
                                        shape = RoundedCornerShape(6.dp),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                        modifier = Modifier
                                            .height(46.dp)
                                            .testTag("open_style_studio_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Layers,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.size(17.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Style",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        // Saved places side bar (bookmark button)
        SavedPlacesSidebar(
            visible = showSavedPlaces && !isDriving,
            home = session.homePlace,
            favorites = session.favoritePlaces,
            onSelect = { place ->
                showSavedPlaces = false
                viewModel.selectPlace(place)
            },
            onRemove = { viewModel.toggleFavorite(it) },
            onRemoveHome = { viewModel.clearHome() },
            onDismiss = { showSavedPlaces = false },
            modifier = Modifier.zIndex(10f)
        )

        // Compact Layers panel: floats over the bottom of the map (no scrim) so style and
        // 2D/3D changes are visible the moment they're tapped.
        AnimatedVisibility(
            visible = showLayersPanel,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .zIndex(9f)
                .navigationBarsPadding()
                .widthIn(max = 560.dp)
                .padding(horizontal = 10.dp, vertical = 10.dp)
        ) {
            MapLayersPanel(
                selectedMap = mapStyle,
                lineColor = lineColor,
                is3d = map3d,
                onSelectMapStyle = { style ->
                    viewModel.updatePreferences { it.copy(mapStyle = style.name) }
                },
                onSet3d = { want -> if (want != map3d) toggleMap3d() },
                onDismiss = { showLayersPanel = false },
                isDarkTheme = isDarkThemeActive,
                hiddenPoiCategories = hiddenPoiCategories,
                onTogglePoiCategory = togglePoiCategory,
                showPlaces = showPlaces,
                onSetShowPlaces = setShowPlaces
            )
        }
    }

    if (showSpeedLimitSheet) {
        SpeedLimitAlertSheet(
            manualSpeedLimitOverride = session.manualSpeedLimitOverride,
            activeSpeedLimitMph = session.activeSpeedLimitMph,
            onSelectManualSpeedLimit = { limit -> viewModel.setManualSpeedLimit(limit) },
            onDismiss = { showSpeedLimitSheet = false }
        )
    }

    if (showReportSheet) {
        ModalBottomSheet(
            onDismissRequest = { showReportSheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Report on the road",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Pinned at your current location for other drivers",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                OutlinedTextField(
                    value = reportNote,
                    onValueChange = { reportNote = it.take(140) },
                    placeholder = { Text("Add a note (optional), e.g. right lane blocked") },
                    singleLine = true,
                    shape = kudariShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    RoadReportType.entries.chunked(2).forEach { rowTypes ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            rowTypes.forEach { type ->
                                RoadAlertReportTile(
                                    type = type,
                                    onClick = {
                                        viewModel.submitRoadReport(type, reportNote)
                                        reportNote = ""
                                        showReportSheet = false
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (rowTypes.size == 1) Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

/** One big, colored "report this" button in the road report sheet. */
@Composable
private fun RoadAlertReportTile(
    type: RoadReportType,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = kudariShape(16.dp),
        color = type.color.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, type.color.copy(alpha = 0.45f)),
        modifier = modifier
            .height(104.dp)
            .testTag("quick_report_${type.name.lowercase()}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(kudariShape(11.dp))
                    .background(type.color),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = type.icon,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column {
                Text(
                    text = type.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = type.hint,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ActiveDriveControlCapsule(
    recordingState: RecordingState,
    onPauseResume: () -> Unit,
    onStopAndSave: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = kudariShape(12.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = kudariShadow(4.dp),
        modifier = modifier.testTag("active_drive_control_capsule")
    ) {
        Row(
            modifier = Modifier.padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = onPauseResume,
                shape = kudariShape(8.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                modifier = Modifier
                    .height(42.dp)
                    .testTag("pause_resume_drive_button")
            ) {
                Icon(
                    imageVector = if (recordingState == RecordingState.RECORDING) {
                        Icons.Rounded.Pause
                    } else {
                        Icons.Rounded.PlayArrow
                    },
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = if (recordingState == RecordingState.RECORDING) {
                        stringResource(R.string.action_pause_drive)
                    } else {
                        stringResource(R.string.action_resume_drive)
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Button(
                onClick = onStopAndSave,
                shape = kudariShape(8.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = SignalCrimson,
                    contentColor = Color.White
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                modifier = Modifier
                    .height(42.dp)
                    .testTag("stop_save_drive_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Stop,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = "Stop",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun SpeedAndLimitCornerCluster(
    showCurrentSpeed: Boolean,
    currentSpeedMph: Double,
    speedLimitMph: Int,
    upcomingLimitMph: Int? = null,
    isViolating: Boolean,
    useMetric: Boolean,
    onTapSpeedLimit: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        if (showCurrentSpeed) {
            Surface(
                shape = kudariShape(12.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                border = BorderStroke(
                    width = if (isViolating) 1.5.dp else 1.dp,
                    color = if (isViolating) SignalCrimson else MaterialTheme.colorScheme.outlineVariant
                ),
                shadowElevation = kudariShadow(4.dp),
                modifier = Modifier.testTag("active_drive_speed_card")
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = UnitFormatter.formatSpeedInt(rememberSmoothedTelemetry(currentSpeedMph), useMetric),
                        style = TelemetryNumberStyle.copy(fontSize = 30.sp, lineHeight = 30.sp),
                        color = if (isViolating) SignalCrimson else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.testTag("live_speed_readout")
                    )
                    Text(
                        text = UnitFormatter.speedUnit(useMetric).uppercase(),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                        color = if (isViolating) SignalCrimson else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            // Heads-up for the next posted limit, a few seconds before the sign
            AnimatedVisibility(
                visible = upcomingLimitMph != null,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                val next = upcomingLimitMph ?: speedLimitMph
                Surface(
                    shape = kudariShape(8.dp),
                    color = if (next < speedLimitMph) SolarAmber else MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, InkPrimary.copy(alpha = 0.6f)),
                    shadowElevation = kudariShadow(3.dp),
                    modifier = Modifier.testTag("upcoming_speed_limit")
                ) {
                    Text(
                        text = "NEXT ${UnitFormatter.formatSpeedInt(next.toDouble(), useMetric)}",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        fontWeight = FontWeight.ExtraBold,
                        color = InkPrimary,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
            }
            SpeedLimitRoadSign(
                speedLimitMph = speedLimitMph,
                isViolating = isViolating,
                useMetric = useMetric,
                onClick = onTapSpeedLimit
            )
        }
    }
}

@Composable
private fun StageTimerPill(
    startedAtMs: Long?,
    lastStageTimeMs: Long?,
    modifier: Modifier = Modifier
) {
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(startedAtMs) {
        while (startedAtMs != null) {
            nowMs = System.currentTimeMillis()
            kotlinx.coroutines.delay(100L)
        }
    }
    val running = startedAtMs != null
    val text = if (startedAtMs != null) {
        "STAGE  ${formatStageTime(nowMs - startedAtMs)}"
    } else {
        "LAST STAGE  ${formatStageTime(lastStageTimeMs ?: 0L)}"
    }
    Surface(
        shape = kudariShape(10.dp),
        color = Color(0xF20B0F17),
        border = BorderStroke(1.dp, if (running) HyperMint else Color(0xFF52525B)),
        shadowElevation = kudariShadow(4.dp),
        modifier = modifier.testTag("stage_timer_pill")
    ) {
        Text(
            text = text,
            style = TelemetryNumberStyle.copy(fontSize = 18.sp, lineHeight = 20.sp),
            color = if (running) HyperMint else Color.White,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun SpeedLimitRoadSign(
    speedLimitMph: Int,
    isViolating: Boolean,
    useMetric: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = Color.White,
        border = BorderStroke(
            width = 2.5.dp,
            color = if (isViolating) SignalCrimson else InkPrimary
        ),
        shadowElevation = kudariShadow(4.dp),
        modifier = modifier
            .clickable(onClick = onClick)
            .testTag("speed_limit_sign")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "LIMIT",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp, lineHeight = 9.sp),
                color = InkPrimary,
                fontWeight = FontWeight.ExtraBold
            )
            Text(
                text = UnitFormatter.formatSpeedInt(speedLimitMph.toDouble(), useMetric),
                style = TelemetryNumberStyle.copy(fontSize = 24.sp, lineHeight = 25.sp),
                color = if (isViolating) SignalCrimson else InkPrimary
            )
        }
    }
}

@Composable
private fun SpeedViolationPill(
    excessSpeedMph: Double,
    limitMph: Int,
    useMetric: Boolean
) {
    Surface(
        shape = kudariShape(10.dp),
        color = SignalCrimson,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.65f)),
        shadowElevation = kudariShadow(6.dp),
        modifier = Modifier.testTag("speed_violation_warning_banner")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Warning,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = "Limit ${UnitFormatter.formatSpeedInt(limitMph.toDouble(), useMetric)} • +${
                    UnitFormatter.formatSpeedInt(excessSpeedMph, useMetric)
                } ${UnitFormatter.speedUnit(useMetric)}",
                style = MaterialTheme.typography.labelLarge,
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun StartDrivePrimaryButton(
    savingTrip: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!isRallyUi) {
        Button(
            onClick = onClick,
            enabled = !savingTrip,
            shape = RoundedCornerShape(6.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ),
            modifier = modifier.testTag("start_drive_button")
        ) {
            if (savingTrip) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = MaterialTheme.colorScheme.onPrimary,
                    strokeWidth = 2.dp
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Saving...", fontWeight = FontWeight.SemiBold)
            } else {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.action_start_drive),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        return
    }
    RallyPrimaryButton(
        text = if (savingTrip) "Saving..." else stringResource(R.string.action_start_drive),
        icon = Icons.Rounded.PlayArrow,
        onClick = onClick,
        enabled = !savingTrip,
        loading = savingTrip,
        modifier = modifier.testTag("start_drive_button")
    )
}

@Composable
private fun OsmAttributionPill(
    isSatellite: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = kudariShape(6.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.86f),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.testTag("osm_attribution_badge")
    ) {
        Text(
            text = if (isSatellite) {
                "Imagery © Esri • © OpenStreetMap"
            } else {
                "© OpenStreetMap contributors"
            },
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun ShadcnSearchBar(
    query: String,
    hasSelectedDestination: Boolean,
    hasSuggestions: Boolean,
    isSearching: Boolean,
    onQueryChange: (String) -> Unit,
    onSearchAction: () -> Unit,
    onClear: () -> Unit,
    onFocusChange: (Boolean) -> Unit = {},
    onOpenDirections: (() -> Unit)? = null
) {
    Surface(
        shape = kudariShape(10.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
        border = BorderStroke(
            width = 1.dp,
            color = if (hasSuggestions || hasSelectedDestination) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        ),
        shadowElevation = kudariShadow(3.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 46.dp)
                .padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = if (hasSelectedDestination) Icons.Rounded.Directions else Icons.Rounded.Search,
                contentDescription = stringResource(R.string.cd_search_destination),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = stringResource(R.string.map_search_placeholder),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                // Text lives in local state so every keystroke shows instantly; the view model
                // only hears about it (and searches) in the background.
                var fieldValue by remember { mutableStateOf(TextFieldValue(query, TextRange(query.length))) }
                LaunchedEffect(query) {
                    if (query != fieldValue.text) fieldValue = TextFieldValue(query, TextRange(query.length))
                }
                BasicTextField(
                    value = fieldValue,
                    onValueChange = { updated ->
                        val changed = updated.text != fieldValue.text
                        fieldValue = updated
                        if (changed) onQueryChange(updated.text)
                    },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearchAction() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { onFocusChange(it.isFocused) }
                        .testTag("map_destination_search_input")
                )
            }
            if (isSearching) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .size(16.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            if (onOpenDirections != null) {
                IconButton(
                    onClick = onOpenDirections,
                    modifier = Modifier
                        .size(38.dp)
                        .testTag("open_route_planner_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Directions,
                        contentDescription = "Directions with a custom start",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            if (query.isNotEmpty() || hasSelectedDestination) {
                IconButton(
                    onClick = onClear,
                    modifier = Modifier
                        .size(38.dp)
                        .testTag("map_clear_destination_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.cd_clear_destination),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ShadcnSuggestionsCard(
    suggestions: List<DestinationSuggestion>,
    hasLiveLocation: Boolean,
    useMetric: Boolean,
    maxHeight: Dp,
    isFavorite: (DestinationSuggestion) -> Boolean = { false },
    onToggleFavorite: ((DestinationSuggestion) -> Unit)? = null,
    onSelect: (DestinationSuggestion) -> Unit,
    onClose: () -> Unit
) {
    Surface(
        shape = kudariShape(10.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = kudariShadow(6.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight)
            .testTag("map_destination_suggestions_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 4.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.NearMe,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = if (hasLiveLocation) "CLOSEST NEAR YOU" else "NEARBY MATCHES",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Text(
                    text = "Close",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .clickable(onClick = onClose)
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                )
            }

            suggestions.forEachIndexed { idx, suggestion ->
                if (idx > 0) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                        modifier = Modifier.padding(horizontal = 12.dp)
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(suggestion) }
                        .padding(horizontal = 12.dp, vertical = 9.dp)
                        .testTag("map_destination_suggestion_$idx"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LocationOn,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = suggestion.shortName,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val subLine = listOfNotNull(
                            suggestion.category,
                            suggestion.displayName.takeIf { it != suggestion.shortName }
                        ).joinToString(" • ")
                        if (subLine.isNotBlank()) {
                            Text(
                                text = subLine,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    suggestion.distanceMeters?.let { distMeters ->
                        Surface(
                            shape = kudariShape(6.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Text(
                                text = UnitFormatter.formatDistance(distMeters, useMetric),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                            )
                        }
                    }
                    if (onToggleFavorite != null) {
                        val fav = isFavorite(suggestion)
                        IconButton(
                            onClick = { onToggleFavorite(suggestion) },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = if (fav) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                contentDescription = if (fav) "Remove from favorites" else "Add to favorites",
                                tint = if (fav) Color(0xFFFFC21A) else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TappedWaypointCard(
    poi: MapPoiItem,
    currentLocation: com.example.model.GeoPointData?,
    isDarkTheme: Boolean,
    useMetric: Boolean,
    onRoute: (Double?) -> Unit,
    onClose: () -> Unit
) {
    val poiPinColor = if (isDarkTheme) poi.category.pinColorDark else poi.category.pinColorLight
    val distMeters = currentLocation?.let { loc ->
        GpsTelemetryManager.haversineMeters(loc.lat, loc.lng, poi.lat, poi.lng)
    }

    Surface(
        shape = kudariShape(10.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = kudariShadow(4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("tapped_poi_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PoiCategoryBadge(category = poi.category, isDarkTheme = isDarkTheme, size = 32.dp)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = poi.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = buildString {
                        append(poi.category.displayName)
                        if (distMeters != null) {
                            append(" • ")
                            append(UnitFormatter.formatDistance(distMeters, useMetric))
                        }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Button(
                onClick = { onRoute(distMeters) },
                shape = kudariShape(8.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                modifier = Modifier
                    .height(36.dp)
                    .testTag("tapped_poi_route_button")
            ) {
                Text("Route", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            }
            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .size(36.dp)
                    .testTag("tapped_poi_close_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Close rally waypoint card",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

/**
 * Compass shown only while the map is rotated. The needle points north; tapping it spins the
 * map back to north-up.
 */
@Composable
private fun MapCompassButton(
    cameraState: MapCameraState,
    size: Dp,
    modifier: Modifier = Modifier
) {
    val bearing = cameraState.bearingDeg
    val rotated = bearing in 0.5..359.5
    if (!rotated) return
    val scope = rememberCoroutineScope()
    Surface(
        onClick = {
            scope.launch {
                val start = cameraState.bearingDeg
                // Spin the short way round.
                val target = if (start > 180.0) 360.0 else 0.0
                val anim = Animatable(start.toFloat())
                anim.animateTo(target.toFloat(), tween(durationMillis = 380)) {
                    cameraState.bearingDeg = (value.toDouble() % 360.0 + 360.0) % 360.0
                }
                cameraState.bearingDeg = 0.0
            }
        },
        shape = kudariIconShape(),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = kudariShadow(3.dp),
        modifier = modifier
            .size(size)
            .testTag("map_compass_button")
            .semantics { contentDescription = "Reset map to north" }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Rounded.Navigation,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .size(22.dp)
                    .rotate(-bearing.toFloat())
            )
        }
    }
}

/** "3D" / "2D" switch for the map camera, styled like the other map tool buttons. */
@Composable
private fun MapViewModeButton(
    is3d: Boolean,
    size: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = kudariIconShape(),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = kudariShadow(3.dp),
        modifier = modifier
            .size(size)
            .testTag("map_view_mode_button")
            .semantics {
                contentDescription = if (is3d) "Switch to 2D map" else "Switch to 3D map"
            }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                // Shows the view you switch to, like most map apps.
                text = if (is3d) "2D" else "3D",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun ShadcnMapIconButton(
    icon: ImageVector,
    contentDescription: String,
    highlighted: Boolean,
    size: Dp,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = kudariIconShape(),
        color = if (highlighted) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (highlighted) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        ),
        shadowElevation = kudariShadow(3.dp),
        modifier = modifier
            .size(size)
            .testTag(testTag)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (highlighted) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

/**
 * Eases a live telemetry readout from its previous value to the new one over roughly one GPS interval,
 * so speed counts 41 -> 42 -> 43 continuously instead of jumping once per fix.
 */
@Composable
private fun rememberSmoothedTelemetry(target: Double, durationMs: Int = 900): Double {
    val animated by animateFloatAsState(
        targetValue = target.toFloat(),
        animationSpec = tween(durationMillis = durationMs, easing = LinearEasing),
        label = "smoothedTelemetry"
    )
    return animated.toDouble()
}

package com.kudari.app.ui.screens

import com.kudari.app.ui.theme.kudariShadow
import kotlin.math.roundToInt
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import com.kudari.app.ui.theme.kudariShape
import com.kudari.app.ui.theme.kudariIconShape
import com.kudari.app.ui.theme.isRallyUi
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
import com.kudari.app.ui.components.ChamferedShape
import com.kudari.app.ui.components.RallyCaption
import com.kudari.app.ui.components.RallyGMeter
import com.kudari.app.ui.components.RallyLiveryStripes
import com.kudari.app.ui.components.RallyPrimaryButton
import com.kudari.app.ui.theme.RallyLabelStyle
import com.kudari.app.ui.theme.RallyNumberStyle
import com.kudari.app.ui.viewmodel.PlannerField
import com.kudari.app.ui.components.SavedPlacesSidebar
import com.kudari.app.ui.components.SwipeRightToDismiss
import com.kudari.app.ui.components.RoutePlannerBox
import com.kudari.app.ui.components.RouteChoicesSection
import com.kudari.app.ui.components.RecentPlacesPopup
import com.kudari.app.data.SavedPlacesStore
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
import com.kudari.app.R
import com.kudari.app.data.GpsTelemetryManager
import com.kudari.app.data.MapTileCache
import com.kudari.app.model.DestinationSuggestion
import com.kudari.app.model.DriveTrip
import com.kudari.app.model.GeoPointData
import com.kudari.app.navigation.formatStageTime
import com.kudari.app.model.MapPoiItem
import com.kudari.app.model.MapStyle
import com.kudari.app.model.PoiCategory
import com.kudari.app.model.RecordingState
import com.kudari.app.model.RoadReportType
import com.kudari.app.model.RouteLineColor
import com.kudari.app.model.RouteLineStyle
import com.kudari.app.model.UnitFormatter
import com.kudari.app.ui.components.InteractiveRouteMap
import com.kudari.app.ui.components.MapCameraState
import com.kudari.app.ui.components.MapLayersPanel
import com.kudari.app.ui.components.PoiCategoryBadge
import com.kudari.app.ui.components.hint
import com.kudari.app.ui.components.icon
import com.kudari.app.ui.components.SpeedLimitAlertSheet
import com.kudari.app.ui.components.PaceNoteBanner
import com.kudari.app.ui.theme.HyperMint
import com.kudari.app.ui.theme.InkPrimary
import com.kudari.app.ui.theme.SignalCrimson
import com.kudari.app.ui.theme.SolarAmber
import com.kudari.app.ui.theme.TelemetryNumberStyle
import com.kudari.app.ui.viewmodel.KudariViewModel
import com.kudari.app.ui.viewmodel.DriveSessionUiState
import kotlinx.coroutines.launch
import android.os.SystemClock
import com.kudari.app.data.BehindCarFollow
import com.kudari.app.data.MapTouchClock
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DriveMapScreen(
    session: DriveSessionUiState,
    tileCache: MapTileCache,
    viewModel: KudariViewModel,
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

    // Behind-the-car view: on while a drive records, and whenever the car is actually moving, so
    // driving with the map open (no drive recording) still gets it. Stays on through stops.
    val behindCarLatch = remember { BehindCarFollow() }
    val carMoving = remember(session.currentSpeedMph, session.currentLocation) {
        behindCarLatch.onSpeed(
            if (session.currentLocation == null) 0.0 else session.currentSpeedMph,
            SystemClock.elapsedRealtime()
        )
    }
    val behindCar = isDriving || carMoving

    // Follow behind the car (heading-up). When that ends, turn the map back to north and pick the
    // car back up.
    LaunchedEffect(behindCar) {
        if (behindCar) {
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

    // Auto-recenter: when the map was moved off the car, go back behind it once nobody has touched
    // the map for a few seconds (only in the driving view, and not while a sheet or search is open).
    val mapTouch = remember { MapTouchClock() }
    val overlayOpen = showLayersPanel || showSpeedLimitSheet || showReportSheet || tappedPoi != null ||
        searchFocused || showSavedPlaces
    val hasLocation = session.currentLocation != null
    LaunchedEffect(followGps, behindCar, overlayOpen, hasLocation) {
        if (followGps || !behindCar || overlayOpen || !hasLocation) return@LaunchedEffect
        // Count the idle time from now too, so closing a sheet doesn't snap the map straight away.
        mapTouch.lastTouchMs = maxOf(mapTouch.lastTouchMs, SystemClock.uptimeMillis())
        while (true) {
            delay(250L)
            if (BehindCarFollow.shouldAutoRecenter(
                    following = followGps,
                    behindCar = behindCar,
                    hasLocation = hasLocation,
                    overlayOpen = overlayOpen,
                    fingerDown = mapTouch.fingerDown,
                    lastTouchMs = mapTouch.lastTouchMs,
                    nowMs = SystemClock.uptimeMillis()
                )
            ) {
                followGps = true
                recenterNonce += 1
                break
            }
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
            onUserPan = {
                mapTouch.lastTouchMs = SystemClock.uptimeMillis()
                followGps = false
            },
            onMapTouch = { down -> mapTouch.onTouch(down, SystemClock.uptimeMillis()) },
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
            headingUpFollow = behindCar,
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
                estimatedLimit = !session.speedLimitFromRoadTag && session.manualSpeedLimitOverride == null,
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
                                // A visible way to close it, for drivers who can't swipe.
                                IconButton(
                                    onClick = { viewModel.clearLastSavedTripNotice() },
                                    modifier = Modifier.testTag("saved_trip_banner_close")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Close",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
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
                        }
                      }
                    }
                }

                // Bottom-Right Corner: Current Speed + Speed Limit Sign (NEVER in the middle!)
                SpeedAndLimitCornerCluster(
                    showCurrentSpeed = session.showCurrentSpeedWhileDriving,
                    currentSpeedMph = session.currentSpeedMph,
                    speedLimitMph = session.activeSpeedLimitMph,
                    estimatedLimit = !session.speedLimitFromRoadTag && session.manualSpeedLimitOverride == null,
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
                            estimatedLimit = !session.speedLimitFromRoadTag && session.manualSpeedLimitOverride == null,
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
                                                modifier = Modifier
                                                    .semantics {
                                                        contentDescription = liveSpeedSpoken(session.currentSpeedMph, session.speedViolationActive, useMetric)
                                                    }
                                                    .testTag("live_speed_readout")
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

                                // Primary Action Row: Start Drive (map style lives in the Layers panel)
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
                                            modifier = Modifier
                                                .semantics {
                                                    contentDescription = liveSpeedSpoken(session.currentSpeedMph, session.speedViolationActive, useMetric)
                                                }
                                                .testTag("live_speed_readout")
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

                                // Primary Action Row: Start Drive (map style lives in the Layers panel)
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
                        text = "Pinned at your current location. Saved on this phone only; other drivers don't see it.",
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
                    com.kudari.app.model.EnforcementAlerts.visibleTypes().chunked(2).forEach { rowTypes ->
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

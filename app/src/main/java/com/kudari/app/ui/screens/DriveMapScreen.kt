package com.kudari.app.ui.screens

import com.kudari.app.ui.theme.kudariShadow
import kotlin.math.roundToInt
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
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
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.NotificationsActive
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
import androidx.compose.foundation.layout.statusBars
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
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import com.kudari.app.ui.components.ChamferedShape
import com.kudari.app.ui.components.MapInsets
import com.kudari.app.ui.components.recenterZoom
import com.kudari.app.ui.components.routePreviewCamera
import com.kudari.app.ui.components.shortestBearingDelta
import com.kudari.app.ui.components.RallyLiveryStripes
import com.kudari.app.ui.components.RallyPrimaryButton
import com.kudari.app.ui.theme.RallyLabelStyle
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
import androidx.compose.material.icons.rounded.AddAlert
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Directions
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Hotel
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LocalHospital
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.NearMe
import androidx.compose.material.icons.rounded.Park
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.unit.coerceAtLeast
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
import com.kudari.app.ui.components.TripInfoBox
import com.kudari.app.navigation.TripInfo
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
import com.kudari.app.ui.viewmodel.KudariViewModel
import com.kudari.app.ui.viewmodel.DriveSessionUiState
import kotlinx.coroutines.launch
import android.os.SystemClock
import com.kudari.app.data.BehindCarFollow
import com.kudari.app.data.MapTouchClock
import kotlinx.coroutines.delay
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalView

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun DriveMapScreen(
    session: DriveSessionUiState,
    tileCache: MapTileCache,
    viewModel: KudariViewModel,
    isDarkThemeActive: Boolean,
    onRequestLocationPermission: () -> Unit,
    onInspectSavedTrip: (DriveTrip) -> Unit,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current

    var followGps by remember { mutableStateOf(true) }
    val cameraState = remember {
        // Open where the car was last seen, not on a default city, while the first GPS fix comes in.
        val start = session.currentLocation?.let { it.lat to it.lng }
            ?: com.kudari.app.data.LastLocationStore.get(context)
        MapCameraState(
            initialLat = start?.first ?: 37.7749,
            initialLng = start?.second ?: -122.4194,
            initialZoom = if (start != null) 16.6 else 4.0
        )
    }
    // How much ground the map shows, so search looks at the part of the map on screen first.
    val searchScreen = androidx.compose.ui.platform.LocalConfiguration.current
    val searchDensity = LocalDensity.current.density
    fun searchViewRadius(): Double = cameraState.viewRadiusMeters(
        searchScreen.screenWidthDp * searchDensity,
        searchScreen.screenHeightDp * searchDensity
    )
    // Remember roughly where the car is (to ~100 m) for next launch.
    val lastLatKey = session.currentLocation?.lat?.let { kotlin.math.round(it * 1000.0) }
    val lastLngKey = session.currentLocation?.lng?.let { kotlin.math.round(it * 1000.0) }
    LaunchedEffect(lastLatKey, lastLngKey) {
        session.currentLocation?.let { com.kudari.app.data.LastLocationStore.save(context, it.lat, it.lng) }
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
    var recenterNonce by remember { mutableIntStateOf(0) }
    var showLayersPanel by rememberSaveable { mutableStateOf(false) }
    // Portrait layout guard: the right-edge map buttons slide up so they never sit under the
    // bottom dock (whose height changes with route choices, road name and UI style).
    var dockTopPx by remember { mutableFloatStateOf(Float.MAX_VALUE) }
    var controlsNaturalTopPx by remember { mutableFloatStateOf(0f) }
    var controlsNaturalBottomPx by remember { mutableFloatStateOf(0f) }
    var showSpeedLimitSheet by rememberSaveable { mutableStateOf(false) }
    var showReportSheet by rememberSaveable { mutableStateOf(false) }
    var showStagesSheet by rememberSaveable { mutableStateOf(false) }
    // S11: searching mid-drive. Typing opens only when stopped, or once the driver says a
    // passenger is typing; saved and recent places can be picked any time.
    var driveSearchRequested by remember { mutableStateOf(false) }
    var passengerMode by remember { mutableStateOf(false) }
    // Saveable so a rotation while the phone listens doesn't lose the sheet the answer goes to.
    var askPassenger by rememberSaveable { mutableStateOf(false) }
    var shareTrip by remember { mutableStateOf<DriveTrip?>(null) }
    var tappedPoi by remember { mutableStateOf<MapPoiItem?>(null) }
    var searchFocused by remember { mutableStateOf(false) }
    var showSavedPlaces by rememberSaveable { mutableStateOf(false) }

    val mapStyle = MapStyle.fromKey(session.preferences.mapStyle)
    val lineStyle = RouteLineStyle.fromKey(session.preferences.lineStyle)
    val lineColor = RouteLineColor.fromKey(session.preferences.lineColorKey)
    val useMetric = session.preferences.useMetricUnits
    val isDriving = session.recordingState != RecordingState.IDLE
    LaunchedEffect(isDriving) {
        // The search field from before (or during) the drive is gone from the screen now, and a
        // removed field doesn't always report losing focus, so don't let it hold the search open.
        searchFocused = false
        if (!isDriving) {
            driveSearchRequested = false
            passengerMode = false
        }
    }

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

    // Looking over a route before setting off: the whole of it, flat and from above, whatever view
    // the driver normally uses. Driving off goes back behind the car in their own 2D or 3D view.
    val routePreview = !behindCar && session.routeReady
    // Lasts until the driver asks for 3D during the preview; the next destination starts flat again.
    var previewFlat by remember(session.selectedDestination) { mutableStateOf(true) }
    // The driver moved the map during the preview: leave it where they put it.
    var previewMoved by remember(session.selectedDestination) { mutableStateOf(false) }
    val destinationPicked = session.selectedDestination != null
    val shown3d = map3d && !(destinationPicked && !behindCar && previewFlat)
    val toggleMap3d: () -> Unit = {
        map3d = !shown3d
        previewFlat = false
        mapViewPrefs.edit().putBoolean("three_d", map3d).apply()
    }
    val alertsCounted = destinationPicked && !behindCar
    val routeAlertCount by androidx.compose.runtime.produceState(
        0, session.routeOptions, session.selectedRouteIndex, session.osmMarkers, session.roadReports, alertsCounted
    ) {
        val route = session.routeOptions.getOrNull(session.selectedRouteIndex)
        value = if (!alertsCounted || route == null) {
            0
        } else {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                com.kudari.app.model.RouteAlerts.count(route, session.osmMarkers, session.roadReports)
            }
        }
    }
    var inPreview by remember { mutableStateOf(false) }
    LaunchedEffect(routePreview, behindCar, destinationPicked) {
        if (routePreview) {
            // The driver's own zoom, unless one is already waiting to be returned to: the zoom now
            // can be the overview of an earlier route.
            if (!cameraState.followZoom.isFinite()) {
                cameraState.followZoom = recenterZoom(Double.NaN, cameraState.zoomLevel, behindCar = true) ?: cameraState.zoomLevel
            }
            followGps = false
            inPreview = true
        } else if (inPreview && behindCar) {
            // Setting off: the effect below puts the map back behind the car.
            inPreview = false
        } else if (inPreview && !destinationPicked) {
            // Route closed without driving: back to the car. While another place's route is still
            // loading the map stays where it is.
            inPreview = false
            followGps = true
            recenterNonce += 1
        }
    }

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
    val overlayOpen = showLayersPanel || showSpeedLimitSheet || showReportSheet || showStagesSheet || tappedPoi != null ||
        searchFocused || showSavedPlaces
    val hasLocation = session.currentLocation != null

    // Driving without pressing Start Drive: hide everything but a big speedometer and the limit. Tapping it
    // brings the controls back for a few seconds.
    var hudPeek by remember { mutableStateOf(false) }
    LaunchedEffect(hudPeek, overlayOpen) {
        if (hudPeek && !overlayOpen) {
            delay(BehindCarFollow.HUD_PEEK_MS)
            hudPeek = false
        }
    }
    // Keep the screen awake the whole time the car is moving without a drive (the HUD peeking
    // included). A started drive keeps it awake on its own, so hand back to that when this ends.
    // Keeping the screen awake is handled in one place, in MainActivity (DriveRules.keepScreenAwake).
    val speedometerOnly = BehindCarFollow.speedometerOnly(
        isDriving = isDriving,
        carMoving = carMoving,
        hudPeek = hudPeek,
        overlayOpen = overlayOpen || session.routePlannerOpen || tappedPoi != null
    )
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

    // Spoken search. Moving, the results are a few large rows; otherwise they fill the search bar.
    val speakPlace = com.kudari.app.ui.components.rememberVoicePlaceSearch(
        onSpoken = { spoken ->
            if (askPassenger) {
                viewModel.searchByVoice(spoken)
            } else {
                viewModel.onDestinationQueryChanged(spoken)
                viewModel.searchDestinations(
                    fallbackLat = cameraState.centerLat,
                    fallbackLng = cameraState.centerLng,
                    viewRadiusMeters = searchViewRadius()
                )
            }
        },
        onUnavailable = { viewModel.showMessage("This phone has no voice input app") }
    )
    val closeQuickSearch: () -> Unit = {
        askPassenger = false
        viewModel.clearVoiceSearch()
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isLandscape = maxWidth > maxHeight && (maxWidth >= 560.dp || maxHeight < 500.dp)
        val screenWidth = maxWidth
        // The Pause / Stop box is measured so the turn card and the search bar sit below it in
        // portrait and beside it in landscape, whatever the font size or screen. Fallbacks are its
        // usual size, used until the first measure.
        val layoutDensity = LocalDensity.current
        var capsuleWidthPx by remember { mutableIntStateOf(0) }
        var capsuleHeightPx by remember { mutableIntStateOf(0) }
        val capsuleWidth = with(layoutDensity) { if (capsuleWidthPx > 0) capsuleWidthPx.toDp() else 190.dp }
        val capsuleHeight = with(layoutDensity) { if (capsuleHeightPx > 0) capsuleHeightPx.toDp() else 54.dp }
        // Below the Pause / Stop box (portrait) or right of it (landscape), with an even 8 dp gap,
        // and clear of the map buttons down the right edge (44 dp buttons + 12 dp margins).
        val topCardTop = if (isLandscape) DRIVE_EDGE_PADDING else DRIVE_EDGE_PADDING + capsuleHeight + DRIVE_GAP
        val topCardStart = if (isLandscape) 12.dp + capsuleWidth + DRIVE_GAP else 12.dp
        // Map buttons down the right edge and the speed signs under them. On a short screen
        // (landscape) the buttons wrap into a second column instead of running under the signs,
        // and the turn card keeps clear of however wide the buttons end up.
        var rightButtonsWidthPx by remember { mutableIntStateOf(0) }
        var speedClusterHeightPx by remember { mutableIntStateOf(0) }
        val rightButtonsWidth = with(layoutDensity) { rightButtonsWidthPx.toDp() }
        val speedClusterHeight = with(layoutDensity) { speedClusterHeightPx.toDp() }
        val topCardEnd = maxOf(DRIVE_RIGHT_COLUMN_CLEARANCE, rightButtonsWidth + 12.dp + DRIVE_GAP)
        var paceBannerHeightPx by remember { mutableIntStateOf(0) }
        val paceBannerHeight = with(layoutDensity) { paceBannerHeightPx.toDp() }

        // Route preview: fit every route on offer between the search bar, the map buttons and the
        // Start Drive card. Runs again when the card changes height as the routes come in.
        val statusBarPx = androidx.compose.foundation.layout.WindowInsets.statusBars.getTop(layoutDensity)
        val previewInsets = with(layoutDensity) {
            val searchBottom = statusBarPx + (if (session.routePlannerOpen) 150.dp else 72.dp).toPx()
            if (isLandscape) {
                MapInsets(left = 322.dp.toPx(), top = searchBottom, right = 24.dp.toPx(), bottom = 24.dp.toPx())
            } else {
                val cardTop = dockTopPx.takeIf { it < constraints.maxHeight } ?: (constraints.maxHeight * 0.6f)
                MapInsets(
                    left = 8.dp.toPx(),
                    top = searchBottom,
                    right = 64.dp.toPx(),
                    bottom = constraints.maxHeight - cardTop
                )
            }
        }
        val previewRoutes = session.routeOptions
        LaunchedEffect(routePreview, previewRoutes, previewInsets, constraints, cameraState.pixelScale) {
            if (!routePreview || previewMoved) return@LaunchedEffect
            val target = routePreviewCamera(
                points = previewRoutes.flatMap { it.points },
                widthPx = constraints.maxWidth.toFloat(),
                heightPx = constraints.maxHeight.toFloat(),
                insets = previewInsets,
                pixelScale = cameraState.pixelScale
            ) ?: return@LaunchedEffect
            val lat = cameraState.centerLat
            val lng = cameraState.centerLng
            val zoom = cameraState.zoomLevel
            val bearing = cameraState.bearingDeg
            val turn = shortestBearingDelta(bearing, 0.0)
            Animatable(0f).animateTo(1f, tween(durationMillis = 700)) {
                if (previewMoved) return@animateTo
                cameraState.snapTo(lat + (target.lat - lat) * value, lng + (target.lng - lng) * value)
                cameraState.zoomLevel = zoom + (target.zoom - zoom) * value
                cameraState.bearingDeg = ((bearing + turn * value) % 360.0 + 360.0) % 360.0
            }
        }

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
            // Before the drive the route card counts the alerts instead; driving shows them again.
            roadReports = if (alertsCounted) emptyList() else session.roadReports,
            osmMarkers = if (alertsCounted) emptyList() else session.osmMarkers,
            routeControls = session.routeControls,
            nearbyPois = session.nearbyPois,
            showPois = showPlaces,
            hiddenPoiCategories = hiddenPoiCategories,
            followGps = followGps,
            recenterNonce = recenterNonce,
            tileCache = tileCache,
            onUserPan = {
                mapTouch.lastTouchMs = SystemClock.uptimeMillis()
                followGps = false
                if (routePreview) previewMoved = true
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
            threeD = shown3d,
            headingUpFollow = behindCar,
            modifier = Modifier.fillMaxSize()
        )

        // During a drive the driver can search for new directions while paused, or while stopped
        // with no route (after ending navigation). It stays open while being typed in.
        val stoppedNow = session.currentSpeedMph < STOPPED_FOR_SEARCH_MPH
        // Moving faster than a crawl with no passenger typing, the search never shows, whatever
        // opened it (a field that kept focus, leftover suggestions, a search opened before the
        // drive started).
        val driveSearchVisible = isDriving &&
            com.kudari.app.model.DriveRules.driveSearchAllowed(passengerMode, session.currentSpeedMph) && (
            (session.recordingState == RecordingState.PAUSED && (stoppedNow || passengerMode)) ||
                (stoppedNow && session.selectedDestination == null) ||
                driveSearchRequested && (stoppedNow || passengerMode) ||
                searchFocused || session.destinationSuggestions.isNotEmpty()
            )
        // Search opened while stopped closes when the car pulls away, so the driver can't keep
        // typing once moving. The passenger question comes up, so a passenger can carry on.
        val closeSearchNow = isDriving && com.kudari.app.model.DriveRules.closeDriveSearch(
            searchOpen = driveSearchRequested || searchFocused || session.destinationSuggestions.isNotEmpty(),
            passengerMode = passengerMode,
            speedMph = session.currentSpeedMph
        )
        LaunchedEffect(closeSearchNow) {
            if (closeSearchNow) {
                driveSearchRequested = false
                // The field leaves the screen without always reporting focus lost; forget it here.
                searchFocused = false
                focusManager.clearFocus()
                keyboardController?.hide()
                viewModel.dismissDestinationSuggestions()
                askPassenger = true
            }
        }

        // Rally pace note for the next corner (turn, distance to it, road name)
        val paceNote = session.paceNote
        // Directions only show once Start Drive is pressed.
        if (isDriving && !driveSearchVisible && paceNote != null && session.selectedDestination != null) {
            PaceNoteBanner(
                guidance = paceNote,
                useMetric = useMetric,
                rerouting = session.rerouting,
                modifier = Modifier
                    .align(if (isLandscape) Alignment.TopStart else Alignment.TopCenter)
                    .zIndex(4f)
                    .statusBarsPadding()
                    .padding(top = topCardTop, start = topCardStart, end = topCardEnd)
                    .widthIn(max = 520.dp)
                    .onSizeChanged { paceBannerHeightPx = it.height }
            )
        }

        // Trip info box (time left, distance left, arrival) while navigating to a destination.
        val activeRoute = session.routeOptions.getOrNull(session.selectedRouteIndex)
            ?: session.routeOptions.firstOrNull()
        val showTripBox = isDriving && session.selectedDestination != null && activeRoute != null
        var clockMs by remember { mutableStateOf(System.currentTimeMillis()) }
        LaunchedEffect(showTripBox) {
            while (showTripBox) {
                clockMs = System.currentTimeMillis()
                delay(15_000L)
            }
        }

        // Over the limit during a stage run: a soft red glow around the screen edges instead of
        // ending the run.
        OverLimitEdgeGlow(
            visible = isDriving && session.stageStartedAtMs != null &&
                com.kudari.app.model.SpeedLimits.ENABLED && session.speedViolationActive,
            modifier = Modifier.fillMaxSize().zIndex(2f)
        )

        // Stage timer while a custom stage is running, and the last stage time after the finish
        if (session.customStart != null && (session.stageStartedAtMs != null || session.lastStageTimeMs != null)) {
            StageTimerPill(
                startedAtMs = session.stageStartedAtMs,
                lastStageTimeMs = session.lastStageTimeMs,
                ghostDeltaMs = session.ghostDeltaMs,
                bestMs = session.stageBestMs,
                overLimitSeconds = session.stageOverLimitSeconds,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .zIndex(4f)
                    .navigationBarsPadding()
                    .padding(bottom = if (showTripBox && !isLandscape) 104.dp else 12.dp)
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
                    .padding(horizontal = 12.dp, vertical = DRIVE_EDGE_PADDING)
                    .onSizeChanged {
                        capsuleWidthPx = it.width
                        capsuleHeightPx = it.height
                    }
            )

            if (driveSearchVisible) {
                Column(
                    modifier = Modifier
                        .align(if (isLandscape) Alignment.TopStart else Alignment.TopCenter)
                        .zIndex(5f)
                        .statusBarsPadding()
                        .padding(top = topCardTop, start = topCardStart, end = topCardEnd)
                        .widthIn(max = 520.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ShadcnSearchBar(
                        query = session.destinationQuery,
                        hasSelectedDestination = session.selectedDestination != null,
                        hasSuggestions = session.destinationSuggestions.isNotEmpty(),
                        isSearching = session.searchingDestinations,
                        onQueryChange = { typed ->
                            viewModel.onDestinationQueryChanged(
                                query = typed,
                                fallbackLat = cameraState.centerLat,
                                fallbackLng = cameraState.centerLng,
                                viewRadiusMeters = searchViewRadius()
                            )
                        },
                        onSearchAction = {
                            viewModel.searchDestinations(
                                fallbackLat = cameraState.centerLat,
                                fallbackLng = cameraState.centerLng,
                                viewRadiusMeters = searchViewRadius()
                            )
                            keyboardController?.hide()
                        },
                        onClear = {
                            viewModel.clearDestinationRoute()
                            focusManager.clearFocus()
                            keyboardController?.hide()
                        },
                        onFocusChange = { searchFocused = it },
                        onOpenDirections = { },
                        onSpeak = speakPlace
                    )
                    if (session.destinationSuggestions.isEmpty() &&
                        (session.favoritePlaces.isNotEmpty() || session.homePlace != null)
                    ) {
                        // On its own pill, so it reads as a button and not as loose text on the map.
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            shadowElevation = 4.dp
                        ) {
                            TextButton(
                                onClick = { showSavedPlaces = true },
                                modifier = Modifier.testTag("drive_saved_places_button")
                            ) { Text("Saved places") }
                        }
                    }
                    session.searchCorrection?.let { corrected ->
                        if (session.destinationSuggestions.isNotEmpty()) SearchCorrectionNote(corrected)
                    }
                    if (session.destinationSuggestions.isNotEmpty()) {
                        ShadcnSuggestionsCard(
                            suggestions = session.destinationSuggestions,
                            hasLiveLocation = session.currentLocation != null,
                            useMetric = useMetric,
                            maxHeight = if (isLandscape) 160.dp else 240.dp,
                            isFavorite = { place -> session.favoritePlaces.any { SavedPlacesStore.samePlace(it, place) } },
                            onToggleFavorite = { viewModel.toggleFavorite(it) },
                            onSelect = { suggestion ->
                                driveSearchRequested = false
                                viewModel.selectPlace(suggestion)
                                focusManager.clearFocus()
                                keyboardController?.hide()
                            },
                            onClose = {
                                viewModel.dismissDestinationSuggestions()
                                focusManager.clearFocus()
                                keyboardController?.hide()
                            }
                        )
                    }
                }
            }

            // Top-Right: Recenter / north-up button + 2D/3D view toggle. The column stops above
            // the speed signs; buttons that don't fit wrap into a column to the LEFT (laid out
            // right-to-left, each button itself still left-to-right).
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Rtl
            ) {
            androidx.compose.foundation.layout.FlowColumn(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .zIndex(3f)
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp)
                    .padding(top = DRIVE_EDGE_PADDING, bottom = speedClusterHeight + DRIVE_GAP)
                    .onSizeChanged { rightButtonsWidthPx = it.width },
                verticalArrangement = Arrangement.spacedBy(DRIVE_GAP),
                horizontalArrangement = Arrangement.spacedBy(DRIVE_GAP)
            ) {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr
            ) {
                MapLocateButton(
                    cameraState = cameraState,
                    following = followGps,
                    headingUpFollow = behindCar,
                    size = 44.dp,
                    onRecenter = {
                        followGps = true
                        recenterNonce += 1
                    }
                )
                MapViewModeButton(is3d = shown3d, size = 44.dp, onClick = toggleMap3d)
                // Road alerts are reported while driving, so the button only shows then.
                ShadcnMapIconButton(
                    icon = Icons.Rounded.AddAlert,
                    contentDescription = "Live traffic and reports",
                    highlighted = false,
                    size = 44.dp,
                    testTag = "report_incident_fab",
                    onClick = { showReportSheet = true }
                )
                // New directions mid-drive: saved and recent places any time, typing when safe.
                ShadcnMapIconButton(
                    icon = Icons.Rounded.Search,
                    contentDescription = "Search for a place",
                    highlighted = driveSearchVisible,
                    size = 44.dp,
                    testTag = "drive_search_button",
                    onClick = {
                        if (driveSearchVisible) {
                            driveSearchRequested = false
                            focusManager.clearFocus()
                            keyboardController?.hide()
                            viewModel.dismissDestinationSuggestions()
                        } else if (stoppedNow || passengerMode) {
                            driveSearchRequested = true
                        } else {
                            askPassenger = true
                        }
                    }
                )

            }
            }
            }

            // Sleek Compact Speeding Alert Pill (Top-Center in landscape, below controls in portrait)
            AnimatedVisibility(
                visible = com.kudari.app.model.SpeedLimits.ENABLED && session.speedViolationActive,
                enter = slideInVertically() + fadeIn(),
                exit = slideOutVertically() + fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .zIndex(2f)
                    .statusBarsPadding()
                    .padding(
                        top = if (session.paceNote != null && session.selectedDestination != null && paceBannerHeightPx > 0) {
                            topCardTop + paceBannerHeight + DRIVE_GAP
                        } else {
                            topCardTop
                        },
                        start = if (isLandscape) topCardStart else 16.dp,
                        end = topCardEnd
                    )
            ) {
                SpeedViolationPill(
                    excessSpeedMph = session.excessSpeedMph,
                    limitMph = session.activeSpeedLimitMph,
                    useMetric = useMetric
                )
            }

            // Bottom-Left: the OSM attribution, then the trip info box while navigating, so the
            // trip box's bottom lines up with the speed signs in the opposite corner. Both corners
            // stay above the gesture bar.
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .zIndex(3f)
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = DRIVE_EDGE_PADDING),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OsmAttributionPill(isSatellite = mapStyle == MapStyle.SATELLITE)
                if (showTripBox && activeRoute != null) {
                    val remainingMeters = paceNote?.remainingMeters?.takeIf { it > 0.0 }
                        ?: activeRoute.distanceMeters
                    val secondsLeft = TripInfo.remainingSeconds(
                        routeDurationSeconds = activeRoute.durationSeconds,
                        routeDistanceMeters = activeRoute.distanceMeters,
                        remainingMeters = remainingMeters
                    )
                    TripInfoBox(
                        timeLeft = TripInfo.formatTimeLeft(secondsLeft),
                        distanceLeft = TripInfo.formatDistanceLeft(remainingMeters, useMetric),
                        arrival = TripInfo.formatArrival(
                            nowMs = clockMs,
                            secondsLeft = secondsLeft,
                            use24Hour = android.text.format.DateFormat.is24HourFormat(context)
                        ),
                        onEndNavigation = { viewModel.clearDestinationRoute() },
                        // The voice mode button sits in the trip box beside the X, not on its own.
                        voice = session.voiceMode.let { voiceMode ->
                            com.kudari.app.ui.components.TripBoxVoice(
                                icon = when (voiceMode) {
                                    com.kudari.app.navigation.VoiceMode.DIRECTIONS -> Icons.AutoMirrored.Rounded.VolumeUp
                                    com.kudari.app.navigation.VoiceMode.ALERTS_ONLY -> Icons.Rounded.NotificationsActive
                                    com.kudari.app.navigation.VoiceMode.OFF -> Icons.AutoMirrored.Rounded.VolumeOff
                                },
                                label = "Voice: ${voiceMode.label}. Tap for ${voiceMode.next().label}",
                                onClick = { viewModel.cycleVoiceMode() }
                            )
                        },
                        // Leave room for the speed and limit signs in the bottom-right corner.
                        modifier = Modifier.widthIn(
                            max = if (isLandscape) 340.dp else (screenWidth - 168.dp).coerceAtLeast(196.dp)
                        )
                    )
                }
            }

            // Bottom-Right Corner: Current Speed (toggleable in Settings) + Speed Limit Sign
            SpeedAndLimitCornerCluster(
                showCurrentSpeed = session.showCurrentSpeedWhileDriving,
                currentSpeedMph = session.currentSpeedMph,
                speedLimitMph = session.activeSpeedLimitMph,
                estimatedLimit = !session.speedLimitFromRoadTag && session.manualSpeedLimitOverride == null,
                noLimit = session.speedLimitOffRoad && session.manualSpeedLimitOverride == null,
                upcomingLimitMph = session.upcomingSpeedLimitMph,
                isViolating = session.speedViolationActive,
                useMetric = useMetric,
                onTapSpeedLimit = { viewModel.recheckSpeedLimit() },
                onHoldSpeedLimit = { showSpeedLimitSheet = true },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .zIndex(3f)
                    .onSizeChanged { speedClusterHeightPx = it.height }
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = DRIVE_EDGE_PADDING)
            )
        } else if (speedometerOnly) {
            // =========================================================================
            // CRUISING WITHOUT A DRIVE: just the speed and the limit (plus the map credit).
            // Tapping anywhere on the screen brings the controls back.
            // =========================================================================
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(1f)
                    .testTag("cruise_tap_to_show_hud")
                    .pointerInput(Unit) { detectTapGestures { hudPeek = true } }
            )
            OsmAttributionPill(
                isSatellite = mapStyle == MapStyle.SATELLITE,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .zIndex(2f)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Bottom,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .zIndex(3f)
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                CruiseSpeedometer(
                    currentSpeedMph = session.currentSpeedMph,
                    useMetric = useMetric,
                    onTap = { hudPeek = true }
                )
                if (com.kudari.app.model.SpeedLimits.ENABLED) SpeedLimitRoadSign(
                    speedLimitMph = session.activeSpeedLimitMph,
                    estimatedLimit = !session.speedLimitFromRoadTag && session.manualSpeedLimitOverride == null,
                    noLimit = session.speedLimitOffRoad && session.manualSpeedLimitOverride == null,
                    isViolating = session.speedViolationActive,
                    useMetric = useMetric,
                    onClick = { viewModel.recheckSpeedLimit() },
                    onHold = { showSpeedLimitSheet = true }
                )
            }
        } else {
            // =========================================================================
            // IDLE / PRE-DRIVE MODE (Distinct Portrait vs. Landscape shadcn/ui Layouts)
            // =========================================================================
            val searchWidthModifier = if (isLandscape) {
                Modifier
                    .align(Alignment.TopStart)
                    // Wide enough for its hint, but never under the row of map buttons.
                    .widthIn(max = (screenWidth - LANDSCAPE_MAP_BUTTONS_WIDTH).coerceIn(280.dp, 400.dp))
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
                            viewModel.onStartQueryChanged(typed, cameraState.centerLat, cameraState.centerLng, searchViewRadius())
                        },
                        onDestinationQueryChange = { typed ->
                            viewModel.setPlannerActiveField(PlannerField.DESTINATION)
                            viewModel.onDestinationQueryChanged(
                                query = typed,
                                fallbackLat = cameraState.centerLat,
                                fallbackLng = cameraState.centerLng,
                                viewRadiusMeters = searchViewRadius()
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
                                        fallbackLng = cameraState.centerLng,
                                        viewRadiusMeters = searchViewRadius()
                                    )
                                },
                                onSearchAction = {
                                    viewModel.searchDestinations(
                                        fallbackLat = cameraState.centerLat,
                                        fallbackLng = cameraState.centerLng,
                                        viewRadiusMeters = searchViewRadius()
                                    )
                                    keyboardController?.hide()
                                },
                                onClear = {
                                    viewModel.clearDestinationRoute()
                                    focusManager.clearFocus()
                                    keyboardController?.hide()
                                },
                                onFocusChange = { searchFocused = it },
                                onSpeak = speakPlace,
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

                // "Showing results for McDonald's" when the typed name looked like a typo
                session.searchCorrection?.let { corrected ->
                    if (session.destinationSuggestions.isNotEmpty()) SearchCorrectionNote(corrected)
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
                // The card hides itself after a few seconds (a thin bar along its bottom shows the
                // time left); the trip stays in Trip Stats. Keyed on the save, not the trip id, which
                // can change once the database writes it, so the timer never starts over.
                val savedCardLeft = remember { Animatable(1f) }
                LaunchedEffect(savedTrip != null) {
                    if (savedTrip != null) {
                        savedCardLeft.snapTo(1f)
                        savedCardLeft.animateTo(
                            0f,
                            tween(
                                durationMillis = com.kudari.app.model.DriveRules.SAVED_CARD_MS.toInt(),
                                easing = androidx.compose.animation.core.LinearEasing
                            )
                        )
                        viewModel.clearLastSavedTripNotice()
                    }
                }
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
                          Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Drive saved",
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
                                    Text("Stats", color = HyperMint, fontWeight = FontWeight.Bold)
                                }
                                // The share card is the main thing to do here, so it's a filled
                                // button with an icon instead of a bare word.
                                androidx.compose.material3.Button(
                                    onClick = {
                                        shareTrip = savedTrip
                                        viewModel.clearLastSavedTripNotice()
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = HyperMint,
                                        contentColor = Color(0xFF0B0F17)
                                    ),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    modifier = Modifier.testTag("share_saved_trip_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Share,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Share card", fontWeight = FontWeight.Bold)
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
                            // Time left before the card hides itself.
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(savedCardLeft.value)
                                    .height(3.dp)
                                    .background(HyperMint.copy(alpha = 0.7f))
                                    .testTag("saved_trip_banner_timer")
                            )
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
                    MapViewModeButton(is3d = shown3d, size = 42.dp, onClick = toggleMap3d)
                    MapLocateButton(
                        cameraState = cameraState,
                        following = followGps,
                        headingUpFollow = behindCar,
                        size = 42.dp,
                        onRecenter = {
                            followGps = true
                            recenterNonce += 1
                            if (routePreview) previewMoved = true
                        }
                    )
                    ShadcnMapIconButton(
                        icon = Icons.Rounded.AddAlert,
                        contentDescription = "Live traffic and reports",
                        highlighted = false,
                        size = 42.dp,
                        testTag = "live_traffic_button",
                        onClick = { showReportSheet = true }
                    )
                    ShadcnMapIconButton(
                        icon = Icons.Rounded.Flag,
                        contentDescription = "Rally stages",
                        highlighted = session.stageMode,
                        size = 42.dp,
                        testTag = "rally_stages_button",
                        onClick = { showStagesSheet = true }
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
                    MapViewModeButton(is3d = shown3d, size = 44.dp, onClick = toggleMap3d)
                    MapLocateButton(
                        cameraState = cameraState,
                        following = followGps,
                        headingUpFollow = behindCar,
                        size = 44.dp,
                        onRecenter = {
                            followGps = true
                            recenterNonce += 1
                            if (routePreview) previewMoved = true
                        }
                    )
                    ShadcnMapIconButton(
                        icon = Icons.Rounded.AddAlert,
                        contentDescription = "Live traffic and reports",
                        highlighted = false,
                        size = 44.dp,
                        testTag = "live_traffic_button",
                        onClick = { showReportSheet = true }
                    )
                    ShadcnMapIconButton(
                        icon = Icons.Rounded.Flag,
                        contentDescription = "Rally stages",
                        highlighted = session.stageMode,
                        size = 44.dp,
                        testTag = "rally_stages_button",
                        onClick = { showStagesSheet = true }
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
                                alertCount = routeAlertCount,
                                isFavorite = session.favoritePlaces.any { SavedPlacesStore.samePlace(it, dest) },
                                isHome = SavedPlacesStore.isHome(session.homePlace, dest),
                                routes = session.routeOptions,
                                selectedIndex = session.selectedRouteIndex,
                                loading = session.trafficLoading,
                                error = session.trafficError,
                                useMetric = useMetric,
                                onSelectRoute = { viewModel.selectRouteOption(it) },
                                onToggleFavorite = { viewModel.toggleFavorite(dest) },
                                onSetLabel = { label -> viewModel.setPlaceLabel(dest, label) },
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

                // Bottom-Right Corner: Speed Limit Sign (NEVER in the middle!). No current speed
                // before a drive starts.
                SpeedAndLimitCornerCluster(
                    showCurrentSpeed = false,
                    currentSpeedMph = session.currentSpeedMph,
                    speedLimitMph = session.activeSpeedLimitMph,
                    estimatedLimit = !session.speedLimitFromRoadTag && session.manualSpeedLimitOverride == null,
                    noLimit = session.speedLimitOffRoad && session.manualSpeedLimitOverride == null,
                    isViolating = session.speedViolationActive,
                    useMetric = useMetric,
                    onTapSpeedLimit = { viewModel.recheckSpeedLimit() },
                    onHoldSpeedLimit = { showSpeedLimitSheet = true },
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
                        if (com.kudari.app.model.SpeedLimits.ENABLED) SpeedLimitRoadSign(
                            speedLimitMph = session.activeSpeedLimitMph,
                            estimatedLimit = !session.speedLimitFromRoadTag && session.manualSpeedLimitOverride == null,
                            noLimit = session.speedLimitOffRoad && session.manualSpeedLimitOverride == null,
                            isViolating = session.speedViolationActive,
                            useMetric = useMetric,
                            onClick = { viewModel.recheckSpeedLimit() },
                            onHold = { showSpeedLimitSheet = true }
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
                                // No speed readout before a drive: the car isn't being timed yet.
                                if (!session.activeRoadName.isNullOrBlank()) {
                                    Text(
                                        text = session.activeRoadName.uppercase(),
                                        style = RallyLabelStyle.copy(fontSize = 11.sp, lineHeight = 13.sp, letterSpacing = 0.8.sp),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                // Route choices for the picked destination sit right above Start Drive
                                session.selectedDestination?.let { dest ->
                                    RouteChoicesSection(
                                        destination = dest,
                                        alertCount = routeAlertCount,
                                        isFavorite = session.favoritePlaces.any { SavedPlacesStore.samePlace(it, dest) },
                                        isHome = SavedPlacesStore.isHome(session.homePlace, dest),
                                        routes = session.routeOptions,
                                        selectedIndex = session.selectedRouteIndex,
                                        loading = session.trafficLoading,
                                        error = session.trafficError,
                                        useMetric = useMetric,
                                        onSelectRoute = { viewModel.selectRouteOption(it) },
                                        onToggleFavorite = { viewModel.toggleFavorite(dest) },
                                onSetLabel = { label -> viewModel.setPlaceLabel(dest, label) },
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
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                // No speed readout before a drive: the car isn't being timed yet.
                                if (!session.activeRoadName.isNullOrBlank()) {
                                    Text(
                                        text = session.activeRoadName,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                // Route choices for the picked destination sit right above Start Drive
                                session.selectedDestination?.let { dest ->
                                    RouteChoicesSection(
                                        destination = dest,
                                        alertCount = routeAlertCount,
                                        isFavorite = session.favoritePlaces.any { SavedPlacesStore.samePlace(it, dest) },
                                        isHome = SavedPlacesStore.isHome(session.homePlace, dest),
                                        routes = session.routeOptions,
                                        selectedIndex = session.selectedRouteIndex,
                                        loading = session.trafficLoading,
                                        error = session.trafficError,
                                        useMetric = useMetric,
                                        onSelectRoute = { viewModel.selectRouteOption(it) },
                                        onToggleFavorite = { viewModel.toggleFavorite(dest) },
                                onSetLabel = { label -> viewModel.setPlaceLabel(dest, label) },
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
            visible = showSavedPlaces,
            home = session.homePlace,
            favorites = session.favoritePlaces,
            onSelect = { place ->
                showSavedPlaces = false
                viewModel.selectPlace(place)
            },
            onRemove = { viewModel.toggleFavorite(it) },
            onRemoveHome = { viewModel.clearHome() },
            onDismiss = { showSavedPlaces = false },
            modifier = Modifier.zIndex(10f),
            onSetLabel = { place, label -> viewModel.setPlaceLabel(place, label) }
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
                is3d = shown3d,
                onSelectMapStyle = { style ->
                    viewModel.updatePreferences { it.copy(mapStyle = style.name) }
                },
                onSet3d = { want -> if (want != shown3d) toggleMap3d() },
                onDismiss = { showLayersPanel = false },
                isDarkTheme = isDarkThemeActive,
                hiddenPoiCategories = hiddenPoiCategories,
                onTogglePoiCategory = togglePoiCategory,
                showPlaces = showPlaces,
                onSetShowPlaces = setShowPlaces
            )
        }
    }

    // Every week or so (and on first launch) the driver agrees to obey the laws of the road.
    var roadLawsAgreedAt by remember { mutableStateOf(mapViewPrefs.getLong("road_laws_agreed_at", 0L)) }
    if (!com.kudari.app.model.SpeedLimits.ENABLED &&
        System.currentTimeMillis() - roadLawsAgreedAt > com.kudari.app.model.SpeedLimits.AGREEMENT_INTERVAL_MS
    ) {
        RoadLawsAgreementDialog(onAgree = {
            val now = System.currentTimeMillis()
            mapViewPrefs.edit().putLong("road_laws_agreed_at", now).apply()
            roadLawsAgreedAt = now
        })
    }

    if (showSpeedLimitSheet && com.kudari.app.model.SpeedLimits.ENABLED) {
        SpeedLimitAlertSheet(
            manualSpeedLimitOverride = session.manualSpeedLimitOverride,
            activeSpeedLimitMph = session.activeSpeedLimitMph,
            onSelectManualSpeedLimit = { limit -> viewModel.setManualSpeedLimit(limit) },
            onRecheck = { viewModel.recheckSpeedLimit() },
            onDismiss = { showSpeedLimitSheet = false }
        )
    }

    // New directions while moving: say a place or tap a saved or recent one. Typing is for a passenger.
    if (askPassenger) {
        com.kudari.app.ui.components.DriveQuickSearchSheet(
            session = session,
            useMetric = useMetric,
            onSpeak = speakPlace,
            onSelect = { place ->
                closeQuickSearch()
                viewModel.selectPlace(place)
            },
            onPassengerTyping = {
                closeQuickSearch()
                passengerMode = true
                driveSearchRequested = true
            },
            onDismiss = closeQuickSearch
        )
    }

    if (showStagesSheet) {
        val prefs = remember { com.kudari.app.AppContainer.get(context).backupPrefsStore }
        val settings by prefs.backupSettings.collectAsStateWithLifecycle()
        ModalBottomSheet(
            onDismissRequest = { showStagesSheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            RallyStagesSheet(
                session = session,
                viewModel = viewModel,
                calloutTiming = settings.calloutTiming,
                onClose = { showStagesSheet = false }
            )
        }
    }

    shareTrip?.let { trip ->
        com.kudari.app.ui.components.TripShareDialog(
            trip = trip,
            useMetric = useMetric,
            initialDark = isDarkThemeActive,
            onDismiss = { shareTrip = null },
            onMessage = { viewModel.showMessage(it) }
        )
    }

    if (showReportSheet) {
        ModalBottomSheet(
            onDismissRequest = { showReportSheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            LiveTrafficSheet(
                session = session,
                viewModel = viewModel,
                onClose = { showReportSheet = false }
            )
        }
    }
}

/** Below this speed the driver counts as stopped and can search for new directions mid-drive. */
private const val STOPPED_FOR_SEARCH_MPH = 3.0

/** Drive screen spacing: from the screen edges, and between neighbouring boxes. */
private val DRIVE_EDGE_PADDING = 10.dp
private val DRIVE_GAP = 8.dp
/** The five map buttons across the top in landscape before a drive, with their margins. */
private val LANDSCAPE_MAP_BUTTONS_WIDTH = 258.dp
/** Room for the map button column on the right: 44 dp buttons with 12 dp on each side. */
private val DRIVE_RIGHT_COLUMN_CLEARANCE = 68.dp

@Composable
private fun SearchCorrectionNote(corrected: String) {
    Surface(
        shape = kudariShape(8.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.testTag("search_correction_note")
    ) {
        Text(
            text = "Showing results for \u201C$corrected\u201D",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}

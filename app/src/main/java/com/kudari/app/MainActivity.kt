package com.kudari.app

import com.kudari.app.data.UpdateCheckWorker
import com.kudari.app.ui.ScaledContent
import com.kudari.app.ui.rememberSmallPhoneScale
import com.kudari.app.ui.components.StartupUpdateDialogs
import androidx.compose.material3.TextButton
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.rounded.Close
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.filled.AutoGraph
import androidx.compose.material.icons.filled.Warehouse
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.AutoGraph
import androidx.compose.material.icons.outlined.Warehouse
import androidx.compose.material.icons.outlined.Navigation
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import android.net.Uri
import com.kudari.app.auth.AuthScreen
import com.kudari.app.auth.signOutUser
import com.kudari.app.data.GoogleAccountStore
import com.kudari.app.ui.components.DriveFolderPickerDialog
import com.kudari.app.data.BackupStorageSettings
import com.kudari.app.data.LocalBackupPreferencesStore
import com.kudari.app.data.MapTileCache
import com.kudari.app.data.ProfileAvatarMode
import com.kudari.app.data.garage.IncomingCarPicture
import com.kudari.app.model.DriveRules
import kotlinx.coroutines.delay
import com.kudari.app.model.DriveTrip
import com.kudari.app.ui.components.SwipeToDismiss
import androidx.compose.material3.Snackbar
import com.kudari.app.model.RecordingState
import com.kudari.app.model.RouteLineColor
import com.kudari.app.model.RouteLineStyle
import com.kudari.app.tracking.CarStart
import com.kudari.app.tracking.CarStartCue
import com.kudari.app.tracking.CarStartSession
import com.kudari.app.tracking.DriveTrackingService
import com.kudari.app.ui.screens.AchievementNote
import com.kudari.app.ui.screens.DriveMapScreen
import com.kudari.app.ui.screens.FirstRunSetupScreen
import com.kudari.app.ui.screens.GarageScreen
import com.kudari.app.ui.screens.SettingsScreen
import com.kudari.app.ui.screens.TripStatsScreen
import com.kudari.app.ui.components.ChamferedShape
import com.kudari.app.ui.components.RallyBottomBar
import com.kudari.app.ui.components.RallyNavItem
import com.kudari.app.ui.components.SideNavBar
import com.kudari.app.ui.theme.AppThemeMode
import com.kudari.app.ui.theme.isRallyUi
import com.kudari.app.ui.theme.AppThemeSettings
import com.kudari.app.ui.theme.KudariTheme
import com.kudari.app.ui.theme.LocalThemePreferencesStore
import com.kudari.app.navigation.VoiceDirectionStyle
import com.kudari.app.ui.theme.ThemePreferencesStore
import com.kudari.app.ui.viewmodel.KudariViewModel
import com.kudari.app.ui.viewmodel.kudariViewModelFactory

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Keep map tiles and other caches within about 200 MB.
        com.kudari.app.data.StorageBudget.apply(this)
        val themeStore = AppContainer.get(this).themeStore
        val backupPrefsStore = AppContainer.get(this).backupPrefsStore
        // Sideloaded installs: check once a day for a new release and notify.
        UpdateCheckWorker.schedule(applicationContext)
        AppContainer.get(this).startRoadBook()
        AppContainer.get(this).startAchievements()
        // Opened from "Open with" on an address or map link. Not again after a rotation, which
        // re-delivers the same intent.
        if (savedInstanceState == null) {
            IncomingMapLinks.offer(intent)
            IncomingCarPicture.offer(intent)
            IncomingCarStart.offer(intent)
        }
        CarStartSession.onUiCreated()
        // Android drops driving detection now and then (a restart, clearing Play services data).
        if (savedInstanceState == null) CarStart.syncMotionDetection(this)

        setContent {
            val themeSettings by themeStore.settings.collectAsStateWithLifecycle()
            val backupSettings by backupPrefsStore.backupSettings.collectAsStateWithLifecycle()
            val systemDark = isSystemInDarkTheme()
            val isDarkTheme = when (themeSettings.themeMode) {
                AppThemeMode.LIGHT -> false
                AppThemeMode.DARK -> true
                AppThemeMode.SYSTEM -> systemDark
            }

            DisposableEffect(isDarkTheme) {
                val barStyle = if (isDarkTheme) {
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT
                    )
                }
                enableEdgeToEdge(
                    statusBarStyle = barStyle,
                    navigationBarStyle = barStyle
                )
                onDispose {}
            }

            KudariTheme(
                darkTheme = isDarkTheme,
                dynamicColor = themeSettings.useDynamicColor,
                seedPalette = themeSettings.activeSeeds,
                uiStyle = themeSettings.uiStyle
            ) {
                CompositionLocalProvider(LocalThemePreferencesStore provides themeStore) {
                    AppContent(
                        themeSettings = themeSettings,
                        backupSettings = backupSettings,
                        backupPrefsStore = backupPrefsStore,
                        isDarkThemeActive = isDarkTheme,
                        onSelectThemeMode = { themeStore.setThemeMode(it) },
                        onToggleDynamicColor = { themeStore.setUseDynamicColor(it) }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        IncomingMapLinks.offer(intent)
        IncomingCarPicture.offer(intent)
        IncomingCarStart.offer(intent)
    }

    override fun onStart() {
        super.onStart()
        CarStartSession.onUiVisible(true)
    }

    override fun onStop() {
        CarStartSession.onUiVisible(false)
        super.onStop()
    }

    override fun onDestroy() {
        super.onDestroy()
        CarStartSession.onUiDestroyed(recreating = isChangingConfigurations)
    }
}

/** A tap on the "Car connected" notification, waiting for the drive screen to start the drive. */
internal object IncomingCarStart {
    private val _pending = kotlinx.coroutines.flow.MutableStateFlow<CarStartCue?>(null)
    val pending: kotlinx.coroutines.flow.StateFlow<CarStartCue?> = _pending

    fun offer(intent: android.content.Intent?) {
        val key = intent?.getStringExtra(CarStart.EXTRA_START_DRIVE) ?: return
        // Reopening from recents delivers the old tap again.
        if (intent.flags and android.content.Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        _pending.value = CarStartCue.entries.firstOrNull { it.name == key }
    }

    /** Takes the waiting start, so it is used once. */
    fun take(): CarStartCue? = _pending.value.also { _pending.value = null }
}

/**
 * A place another app sent with "Open with" (a geo: or google.navigation: link), waiting for the
 * drive screen to take it. singleTask in the manifest brings the running Kudari forward, so a
 * second tap arrives in onNewIntent instead of opening another copy.
 */
internal object IncomingMapLinks {
    private val _pending = kotlinx.coroutines.flow.MutableStateFlow<com.kudari.app.navigation.MapLink?>(null)
    val pending: kotlinx.coroutines.flow.StateFlow<com.kudari.app.navigation.MapLink?> = _pending

    fun offer(intent: android.content.Intent?) {
        val action = intent?.action
        if (action != android.content.Intent.ACTION_VIEW &&
            action != androidx.car.app.CarContext.ACTION_NAVIGATE
        ) return
        val scheme = intent.data?.scheme?.lowercase() ?: return
        if (scheme !in com.kudari.app.navigation.MapLinkParser.SCHEMES) return
        com.kudari.app.navigation.MapLinkParser.parse(intent.dataString)?.let { _pending.value = it }
    }

    /** Takes the waiting link, so it is used once. */
    fun take(): com.kudari.app.navigation.MapLink? {
        val link = _pending.value
        _pending.value = null
        return link
    }
}

private enum class DriveTab(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    DRIVE(R.string.nav_drive, Icons.Filled.Navigation, Icons.Outlined.Navigation, "nav_tab_drive"),
    STATS(R.string.nav_stats, Icons.Filled.AutoGraph, Icons.Outlined.AutoGraph, "nav_tab_stats"),
    GARAGE(R.string.nav_garage, Icons.Filled.Warehouse, Icons.Outlined.Warehouse, "nav_tab_garage"),
    SETTINGS(R.string.nav_settings, Icons.Filled.Settings, Icons.Outlined.Settings, "nav_tab_settings")
}

@Composable
private fun AppContent(
    themeSettings: AppThemeSettings,
    backupSettings: BackupStorageSettings,
    backupPrefsStore: LocalBackupPreferencesStore,
    isDarkThemeActive: Boolean,
    onSelectThemeMode: (AppThemeMode) -> Unit,
    onToggleDynamicColor: (Boolean) -> Unit
) {
    val appContext = LocalContext.current.applicationContext
    val accountStore = remember(appContext) { GoogleAccountStore.init(appContext) }
    val user by accountStore.account.collectAsStateWithLifecycle()
    if (user == null && !backupSettings.continueWithoutSignIn) {
        AuthScreen(
            isDarkThemeActive = isDarkThemeActive,
            onToggleDarkMode = { dark ->
                onSelectThemeMode(if (dark) AppThemeMode.DARK else AppThemeMode.LIGHT)
            },
            onContinueLocally = {
                backupPrefsStore.setContinueWithoutSignIn(true)
            },
            onAuthSuccess = {
                backupPrefsStore.setContinueWithoutSignIn(false)
                if (backupPrefsStore.backupSettings.value.avatarMode == ProfileAvatarMode.RALLY_WHEEL) {
                    backupPrefsStore.setAvatarMode(ProfileAvatarMode.AUTO)
                }
            }
        )
    } else {
        val signedIn = user
        val sessionKey = signedIn?.id ?: LocalBackupPreferencesStore.LOCAL_USER_ID
        val resolvedGooglePhotoUrl = signedIn?.photoUrl?.takeIf { it.isNotBlank() }
        key(sessionKey) {
            KudariShell(
                currentUserId = signedIn?.id,
                userDisplayName = signedIn?.displayName?.ifBlank { null } ?: signedIn?.email ?: "Local Driver",
                userEmail = signedIn?.email.orEmpty(),
                userPhotoUrl = resolvedGooglePhotoUrl,
                themeSettings = themeSettings,
                backupSettings = backupSettings,
                backupPrefsStore = backupPrefsStore,
                isDarkThemeActive = isDarkThemeActive,
                onSelectThemeMode = onSelectThemeMode,
                onToggleDynamicColor = onToggleDynamicColor,
                onAuthChanged = { }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KudariShell(
    currentUserId: String?,
    userDisplayName: String,
    userEmail: String,
    userPhotoUrl: String?,
    themeSettings: AppThemeSettings,
    backupSettings: BackupStorageSettings,
    backupPrefsStore: LocalBackupPreferencesStore,
    isDarkThemeActive: Boolean,
    onSelectThemeMode: (AppThemeMode) -> Unit,
    onToggleDynamicColor: (Boolean) -> Unit,
    onAuthChanged: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tileCache = remember { MapTileCache() }
    val snackbarHostState = remember { SnackbarHostState() }

    val vmKey = currentUserId ?: LocalBackupPreferencesStore.LOCAL_USER_ID
    // A drive the car started while the app was closed already has its view model: carry on with it.
    val viewModel: KudariViewModel = remember(vmKey) { CarStartSession.viewModelFor(currentUserId) }
        ?: viewModel(key = vmKey, factory = kudariViewModelFactory(context, currentUserId))

    val session by viewModel.session.collectAsStateWithLifecycle()
    val tripsState by viewModel.tripsState.collectAsStateWithLifecycle()

    // Both survive turning the phone, so nobody is thrown back to the map in the middle of something.
    var activeTab by rememberSaveable { mutableStateOf(DriveTab.DRIVE) }
    var selectedTripId by rememberSaveable { mutableStateOf<String?>(null) }
    var pickedTrip by remember { mutableStateOf<DriveTrip?>(null) }
    val selectedTrip = selectedTripId?.let { id ->
        pickedTrip?.takeIf { it.id == id }
            ?: (tripsState as? com.kudari.app.ui.viewmodel.UiState.Success)?.data?.firstOrNull { it.id == id }
    }
    val selectTrip: (DriveTrip?) -> Unit = { trip ->
        pickedTrip = trip
        selectedTripId = trip?.id
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = (grants[Manifest.permission.ACCESS_FINE_LOCATION] == true) ||
            (grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true)
        viewModel.onLocationPermissionResult(granted)
    }

    // GPS and motion sensors stop while the app is in the background with nothing recording.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> viewModel.onAppVisibilityChanged(true)
                Lifecycle.Event.ON_STOP -> viewModel.onAppVisibilityChanged(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        viewModel.onAccountShown()
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            // Gone while the screen lives on: the driver signed in or out.
            if (lifecycleOwner.lifecycle.currentState != Lifecycle.State.DESTROYED) viewModel.onAccountLeft()
        }
    }

    // Ask for location only after first-run setup has explained what it is used for.
    LaunchedEffect(themeSettings.setupDone) {
        if (!themeSettings.setupDone) return@LaunchedEffect
        val hasFine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (hasFine || hasCoarse) {
            viewModel.onLocationPermissionResult(true)
        } else {
            val requested = mutableListOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
            // Lets the "Drive in progress" notification show while recording with the screen off.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                requested += Manifest.permission.POST_NOTIFICATIONS
            }
            locationPermissionLauncher.launch(requested.toTypedArray())
        }
    }

    // While a drive is active (Start Drive until Stop & Save), keep the screen awake and run the
    // tracking foreground service. keepScreenOn is FLAG_KEEP_SCREEN_ON: it only stops the screen
    // timing out, so the power button still turns the screen off, and the foreground service keeps
    // GPS and the drive tick running while it is off.
    val driveActive = session.recordingState != RecordingState.IDLE
    val hostView = LocalView.current
    // Before Android 12, Back closes the app for good and the drive with it. Screens and dialogs on
    // top handle Back themselves.
    BackHandler(enabled = driveActive) {
        if (activeTab != DriveTab.DRIVE) {
            selectTrip(null)
            activeTab = DriveTab.DRIVE
        } else {
            (context as? ComponentActivity)?.moveTaskToBack(true)
        }
    }
    // One owner for keeping the screen awake (it used to be set in two places that undid each
    // other): a running drive, a route being followed, or moving in the last five minutes.
    val navigatingNow = session.selectedDestination != null && session.routeOptions.isNotEmpty()
    var lastMovingAtMs by remember { mutableStateOf(0L) }
    var awakeClock by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(session.currentSpeedMph) {
        if (session.currentSpeedMph > DriveRules.MOVING_MPH) lastMovingAtMs = System.currentTimeMillis()
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            awakeClock = System.currentTimeMillis()
        }
    }
    val keepAwake = DriveRules.keepScreenAwake(
        driveActive = driveActive,
        navigating = navigatingNow,
        lastMovingAtMs = lastMovingAtMs,
        nowMs = maxOf(awakeClock, lastMovingAtMs)
    )
    DisposableEffect(keepAwake) {
        val window = (context as? ComponentActivity)?.window
        if (keepAwake) {
            window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            hostView.keepScreenOn = true
        } else {
            window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            hostView.keepScreenOn = false
        }
        onDispose { }
    }
    DisposableEffect(driveActive) {
        if (driveActive) {
            DriveTrackingService.start(context.applicationContext)
        } else {
            DriveTrackingService.stop(context.applicationContext)
        }
        onDispose {
            // Leaving the app for good ends the drive's view model, so end the service with it.
            // (A rotation or other config change also disposes, but must not stop tracking.)
            // A drive the car started with the app closed carries on without the app.
            if ((context as? ComponentActivity)?.isFinishing == true && !CarStartSession.keepsDriveWithoutScreen()) {
                DriveTrackingService.stop(context.applicationContext)
            }
        }
    }

    // Trigger short haptic pulse on speed limit violation
    LaunchedEffect(session.vibrationPulseId) {
        if (session.vibrationPulseId > 0L) {
            triggerSafetyVibration(context)
        }
    }

    // Display transient status messages cleanly
    LaunchedEffect(session.statusMessage) {
        val msg = session.statusMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    val handleSignOut: () -> Unit = {
        backupPrefsStore.setContinueWithoutSignIn(false)
        backupPrefsStore.setDriveFolder(null, null)
        backupPrefsStore.setLastDriveBackupAt(0L)
        signOutUser(context, scope)
    }

    // After Google sign-in, ask where in Google Drive to back up (until a folder is chosen).
    var folderPromptDismissed by rememberSaveable { mutableStateOf(false) }
    var showFolderPicker by remember { mutableStateOf(false) }
    val needsFolder = currentUserId != null && backupSettings.driveFolderId.isNullOrBlank()
    if ((needsFolder && !folderPromptDismissed) || (showFolderPicker && currentUserId != null)) {
        DriveFolderPickerDialog(
            onFolderPicked = { folderId, folderPath ->
                backupPrefsStore.setDriveFolder(folderId, folderPath)
                if (!backupPrefsStore.backupSettings.value.cloudBackupEnabled) {
                    backupPrefsStore.setCloudBackupEnabled(true)
                }
                showFolderPicker = false
                folderPromptDismissed = true
                viewModel.onDriveFolderSelected(folderPath)
            },
            onDismiss = {
                showFolderPicker = false
                folderPromptDismissed = true
            }
        )
    }
    val openFolderPicker: () -> Unit = { showFolderPicker = true }

    // Google asks testers to re-approve Drive access periodically; show that screen when needed.
    val driveConsentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        viewModel.onDriveConsentHandled(result.resultCode == android.app.Activity.RESULT_OK)
    }
    LaunchedEffect(session.driveConsentIntent) {
        session.driveConsentIntent?.let { pending ->
            driveConsentLauncher.launch(
                androidx.activity.result.IntentSenderRequest.Builder(pending.intentSender).build()
            )
        }
    }

    // First launch after a fresh install: pick a look and colors before the app opens.
    if (!themeSettings.setupDone) {
        val themeStore = LocalThemePreferencesStore.current
        FirstRunSetupScreen(
            materialColorsSupported = ThemePreferencesStore.dynamicColorSupported,
            onFinish = { look, colors, voiceStyle ->
                viewModel.updatePreferences { it.copy(mapStyle = look.mapStyle.name) }
                backupPrefsStore.setVoiceDirectionStyle(voiceStyle)
                themeStore?.completeSetup(look.uiStyle, colors)
                com.kudari.app.ui.tutorial.Tutorial.openAfterSetup(context)
            }
        )
        return
    }

    // A place sent from another app with "Open with": show it on the drive screen, routed.
    val incomingLink by IncomingMapLinks.pending.collectAsStateWithLifecycle()
    LaunchedEffect(incomingLink) {
        if (incomingLink == null) return@LaunchedEffect
        val link = IncomingMapLinks.take() ?: return@LaunchedEffect
        activeTab = DriveTab.DRIVE
        selectTrip(null)
        viewModel.openMapLink(link)
    }

    // A car picture shared from another app: the Garage tab takes it from here.
    val incomingCarPicture by IncomingCarPicture.pending.collectAsStateWithLifecycle()
    LaunchedEffect(incomingCarPicture) {
        if (incomingCarPicture == null) return@LaunchedEffect
        activeTab = DriveTab.GARAGE
        selectTrip(null)
    }

    // The driver tapped "Car connected" or "Looks like you're driving".
    val incomingCarStart by IncomingCarStart.pending.collectAsStateWithLifecycle()
    LaunchedEffect(incomingCarStart) {
        if (incomingCarStart == null) return@LaunchedEffect
        val cue = IncomingCarStart.take() ?: return@LaunchedEffect
        activeTab = DriveTab.DRIVE
        selectTrip(null)
        viewModel.startDriveFromCar(cue.startedMessage)
    }

    // "What's new" after an update, then (sideloaded installs) the new-update pop-up.
    StartupUpdateDialogs(
        driving = session.recordingState != RecordingState.IDLE || session.currentSpeedMph > DriveRules.MOVING_MPH
    )

    // The bottom tab bar hides on the map while driving (a drive running, or faster than 5 mph)
    // and comes back for a few seconds when the screen is touched.
    var navPeekAtMs by remember { mutableStateOf(0L) }
    var navPeeking by remember { mutableStateOf(false) }
    LaunchedEffect(navPeekAtMs) {
        if (navPeekAtMs > 0L) {
            navPeeking = true
            delay(DriveRules.NAV_BAR_PEEK_MS)
            navPeeking = false
        }
    }
    val hideTabs = activeTab == DriveTab.DRIVE && DriveRules.hideBottomBar(
        driveActive = driveActive,
        speedMph = session.currentSpeedMph,
        peeking = navPeeking
    )
    val currentHideTabs by rememberUpdatedState(hideTabs)
    val peekOnTouch = Modifier.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                if (event.type == androidx.compose.ui.input.pointer.PointerEventType.Press && currentHideTabs) {
                    navPeekAtMs = System.currentTimeMillis()
                }
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize().then(peekOnTouch)) {
        val useNavRail = maxWidth >= 560.dp || (maxWidth > maxHeight && maxHeight < 500.dp)

        if (useNavRail) {
            Row(modifier = Modifier.fillMaxSize()) {
                // No camera-cutout inset: in landscape Android reserves a whole band down the
                // left edge for a small camera hole, which pushed the rail's buttons right and left
                // a wide empty strip. The bar itself keeps the status and navigation bars clear.
                val tabs = DriveTab.entries
                if (!hideTabs) SideNavBar(
                    items = tabs.map { tab ->
                        RallyNavItem(
                            label = stringResource(tab.labelRes),
                            selectedIcon = tab.selectedIcon,
                            unselectedIcon = tab.unselectedIcon,
                            testTag = tab.testTag
                        )
                    },
                    selectedIndex = tabs.indexOf(activeTab),
                    onSelect = { index ->
                        val tab = tabs[index]
                        activeTab = tab
                        if (tab != DriveTab.STATS) selectTrip(null)
                    },
                    markerShape = if (isRallyUi) remember { ChamferedShape(cut = 8.dp, radius = 4.dp) } else CircleShape
                )
                if (!hideTabs) VerticalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant
                )
                Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    snackbarHost = { SwipeableSnackbarHost(snackbarHostState) },
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    modifier = Modifier.weight(1f)
                ) { innerPadding ->
                    DriveTabBody(
                        activeTab = activeTab,
                        session = session,
                        tripsState = tripsState,
                        selectedTrip = selectedTrip,
                        tileCache = tileCache,
                        viewModel = viewModel,
                        themeSettings = themeSettings,
                        isDarkThemeActive = isDarkThemeActive,
                        userDisplayName = userDisplayName,
                        userEmail = userEmail,
                        userPhotoUrl = userPhotoUrl,
                        avatarMode = backupSettings.avatarMode,
                        customAvatarPath = backupSettings.customAvatarPath,
                        onSelectThemeMode = onSelectThemeMode,
                        onToggleDynamicColor = onToggleDynamicColor,
                        onToggleCloudBackup = { enabled ->
                            backupPrefsStore.setCloudBackupEnabled(enabled)
                            if (enabled && backupPrefsStore.backupSettings.value.driveFolderId.isNullOrBlank()) {
                                openFolderPicker()
                            }
                        },
                        driveFolderName = backupSettings.driveFolderName,
                        lastDriveBackupAtMs = backupSettings.lastDriveBackupAtMs,
                        onChangeDriveFolder = openFolderPicker,
                        onToggleShowCurrentSpeedWhileDriving = { enabled ->
                            backupPrefsStore.setShowCurrentSpeedWhileDriving(enabled)
                        },
                        onPickCustomAvatar = { uri -> backupPrefsStore.saveCustomAvatarFromUri(uri) },
                        onUseGoogleAvatar = { backupPrefsStore.setAvatarMode(ProfileAvatarMode.AUTO) },
                        onUseDefaultRallyWheel = { backupPrefsStore.clearCustomAvatarAndReset(ProfileAvatarMode.RALLY_WHEEL) },
                        onGoogleSignInSuccess = {
                            backupPrefsStore.setContinueWithoutSignIn(false)
                            if (backupPrefsStore.backupSettings.value.avatarMode == ProfileAvatarMode.RALLY_WHEEL) {
                                backupPrefsStore.setAvatarMode(ProfileAvatarMode.AUTO)
                            }
                            onAuthChanged()
                        },
                        onSignOut = handleSignOut,
                        onRequestLocation = {
                            locationPermissionLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                )
                            )
                        },
                        onSwitchTab = { activeTab = it },
                        onSelectTrip = { trip ->
                            selectTrip(trip)
                            activeTab = DriveTab.STATS
                        },
                        onClearSelectedTrip = { selectTrip(null) },
                        modifier = Modifier.padding(innerPadding)
                    )
                }
            }
        } else {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                snackbarHost = { SwipeableSnackbarHost(snackbarHostState) },
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                bottomBar = {
                    val tabs = DriveTab.entries
                    androidx.compose.animation.AnimatedVisibility(
                        visible = !hideTabs,
                        enter = androidx.compose.animation.expandVertically(expandFrom = Alignment.Top) + androidx.compose.animation.fadeIn(),
                        exit = androidx.compose.animation.shrinkVertically(shrinkTowards = Alignment.Top) + androidx.compose.animation.fadeOut()
                    ) {
                    if (!isRallyUi) {
                        Column {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            NavigationBar(
                                containerColor = MaterialTheme.colorScheme.surface,
                                tonalElevation = 0.dp
                            ) {
                                tabs.forEach { tab ->
                                    val selected = activeTab == tab
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = {
                                            activeTab = tab
                                            if (tab != DriveTab.STATS) selectTrip(null)
                                        },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = stringResource(tab.labelRes)
                                            )
                                        },
                                        label = { Text(stringResource(tab.labelRes)) },
                                        // shadcn-style: active tab in foreground ink on a quiet muted
                                        // pill, inactive tabs in muted ink.
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = MaterialTheme.colorScheme.onSurface,
                                            selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                                            indicatorColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f)
                                        ),
                                        modifier = Modifier.testTag(tab.testTag)
                                    )
                                }
                            }
                        }
                    } else RallyBottomBar(
                        items = tabs.map { tab ->
                            RallyNavItem(
                                label = stringResource(tab.labelRes),
                                selectedIcon = tab.selectedIcon,
                                unselectedIcon = tab.unselectedIcon,
                                testTag = tab.testTag
                            )
                        },
                        selectedIndex = tabs.indexOf(activeTab),
                        onSelect = { index ->
                            val tab = tabs[index]
                            activeTab = tab
                            if (tab != DriveTab.STATS) selectTrip(null)
                        }
                    )
                    }
                }
            ) { innerPadding ->
                DriveTabBody(
                    activeTab = activeTab,
                    session = session,
                    tripsState = tripsState,
                    selectedTrip = selectedTrip,
                    tileCache = tileCache,
                    viewModel = viewModel,
                    themeSettings = themeSettings,
                    isDarkThemeActive = isDarkThemeActive,
                    userDisplayName = userDisplayName,
                    userEmail = userEmail,
                    userPhotoUrl = userPhotoUrl,
                    avatarMode = backupSettings.avatarMode,
                    customAvatarPath = backupSettings.customAvatarPath,
                    onSelectThemeMode = onSelectThemeMode,
                    onToggleDynamicColor = onToggleDynamicColor,
                    onToggleCloudBackup = { enabled ->
                            backupPrefsStore.setCloudBackupEnabled(enabled)
                            if (enabled && backupPrefsStore.backupSettings.value.driveFolderId.isNullOrBlank()) {
                                openFolderPicker()
                            }
                        },
                        driveFolderName = backupSettings.driveFolderName,
                        lastDriveBackupAtMs = backupSettings.lastDriveBackupAtMs,
                        onChangeDriveFolder = openFolderPicker,
                    onToggleShowCurrentSpeedWhileDriving = { enabled ->
                        backupPrefsStore.setShowCurrentSpeedWhileDriving(enabled)
                    },
                    onPickCustomAvatar = { uri -> backupPrefsStore.saveCustomAvatarFromUri(uri) },
                    onUseGoogleAvatar = { backupPrefsStore.setAvatarMode(ProfileAvatarMode.AUTO) },
                    onUseDefaultRallyWheel = { backupPrefsStore.clearCustomAvatarAndReset(ProfileAvatarMode.RALLY_WHEEL) },
                    onGoogleSignInSuccess = {
                        backupPrefsStore.setContinueWithoutSignIn(false)
                        if (backupPrefsStore.backupSettings.value.avatarMode == ProfileAvatarMode.RALLY_WHEEL) {
                            backupPrefsStore.setAvatarMode(ProfileAvatarMode.AUTO)
                        }
                        onAuthChanged()
                    },
                    onSignOut = handleSignOut,
                    onRequestLocation = {
                        locationPermissionLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                        )
                    },
                    onSwitchTab = { activeTab = it },
                    onSelectTrip = { trip ->
                        selectTrip(trip)
                        activeTab = DriveTab.STATS
                    },
                    onClearSelectedTrip = { selectTrip(null) },
                    // The tab bar already keeps clear of the phone's own buttons, so the pages above it
                    // must not leave that room a second time. The map does its own spacing.
                    modifier = Modifier
                        .padding(innerPadding)
                        .then(if (activeTab == DriveTab.DRIVE) Modifier else Modifier.consumeWindowInsets(innerPadding))
                )
            }
        }

        // Never while driving, and never over the map: whoever is on another tab isn't following a route.
        // Drive complete shows a drive's own achievements, so this is for the ones it didn't.
        val achievements = AppContainer.get(LocalContext.current).achievements
        val unseen by achievements.unseen.collectAsStateWithLifecycle()
        AchievementNote(
            unseen = unseen,
            parked = activeTab != DriveTab.DRIVE && !driveActive && session.currentSpeedMph <= DriveRules.MOVING_MPH,
            onSeen = achievements::markSeen,
            onOpen = {
                activeTab = DriveTab.GARAGE
                selectTrip(null)
            },
            modifier = Modifier.align(Alignment.TopCenter)
        )
    }
}

@Composable
private fun DriveTabBody(
    activeTab: DriveTab,
    session: com.kudari.app.ui.viewmodel.DriveSessionUiState,
    tripsState: com.kudari.app.ui.viewmodel.UiState<List<DriveTrip>>,
    selectedTrip: DriveTrip?,
    tileCache: MapTileCache,
    viewModel: KudariViewModel,
    themeSettings: AppThemeSettings,
    isDarkThemeActive: Boolean,
    userDisplayName: String,
    userEmail: String,
    userPhotoUrl: String?,
    avatarMode: ProfileAvatarMode,
    customAvatarPath: String?,
    onSelectThemeMode: (AppThemeMode) -> Unit,
    onToggleDynamicColor: (Boolean) -> Unit,
    onToggleCloudBackup: (Boolean) -> Unit,
    driveFolderName: String?,
    lastDriveBackupAtMs: Long,
    onChangeDriveFolder: () -> Unit,
    onToggleShowCurrentSpeedWhileDriving: (Boolean) -> Unit,
    onPickCustomAvatar: (Uri) -> Unit,
    onUseGoogleAvatar: () -> Unit,
    onUseDefaultRallyWheel: () -> Unit,
    onGoogleSignInSuccess: () -> Unit,
    onSignOut: () -> Unit,
    onRequestLocation: () -> Unit,
    onSwitchTab: (DriveTab) -> Unit,
    onSelectTrip: (DriveTrip) -> Unit,
    onClearSelectedTrip: () -> Unit,
    modifier: Modifier = Modifier
) {
    val prefsStore = AppContainer.get(LocalContext.current).backupPrefsStore
    val backupSettings by prefsStore.backupSettings.collectAsStateWithLifecycle()
    // Only the pages around driving shrink on a short phone. The drive screen keeps its size.
    val scale = if (activeTab == DriveTab.DRIVE) 1f else rememberSmallPhoneScale()
    Box(modifier = modifier.fillMaxSize()) {
        ScaledContent(scale) {
            when (activeTab) {
                DriveTab.DRIVE -> DriveMapScreen(
                    session = session,
                    tileCache = tileCache,
                    viewModel = viewModel,
                    isDarkThemeActive = isDarkThemeActive,
                    onRequestLocationPermission = onRequestLocation,
                    onInspectSavedTrip = onSelectTrip
                )

                DriveTab.STATS -> TripStatsScreen(
                    tripsState = tripsState,
                    selectedTrip = selectedTrip,
                    tileCache = tileCache,
                    isDarkThemeActive = isDarkThemeActive,
                    useMetric = session.preferences.useMetricUnits,
                    storageModeLabel = if (session.isSignedIn && session.cloudBackupEnabled && driveFolderName != null) {
                        "Google Drive Backup"
                    } else {
                        "Local Device Storage"
                    },
                    onSelectTrip = onSelectTrip,
                    onClearSelectedTrip = onClearSelectedTrip,
                    onRenameTrip = { id, title -> viewModel.renameTrip(id, title) },
                    onDeleteTrip = { id -> viewModel.deleteTrip(id) },
                    routeLineStyle = RouteLineStyle.fromKey(session.preferences.lineStyle),
                    routeLineColor = RouteLineColor.fromKey(session.preferences.lineColorKey)
                )

                DriveTab.GARAGE -> GarageScreen(useMetric = session.preferences.useMetricUnits)

                DriveTab.SETTINGS -> {
                val voiceSpeaker = AppContainer.get(LocalContext.current).voiceSpeaker
                // Start the voice engine so the voice list is ready when the Driving page opens.
                LaunchedEffect(voiceSpeaker) { voiceSpeaker.warmUp() }
                val voiceChoices by voiceSpeaker.voices.collectAsStateWithLifecycle()
                SettingsScreen(
                    themeSettings = themeSettings,
                    isDarkThemeActive = isDarkThemeActive,
                    driverPreferences = session.preferences,
                    gpsStatusLabel = session.gpsStatusLabel,
                    hasGpsLock = session.currentLocation != null,
                    activeRoadName = session.activeRoadName,
                    isSignedIn = session.isSignedIn,
                    cloudBackupEnabled = session.cloudBackupEnabled,
                    showCurrentSpeedWhileDriving = session.showCurrentSpeedWhileDriving,
                    unsyncedLocalCount = session.unsyncedLocalCount,
                    backingUpLocalDrives = session.backingUpLocalDrives,
                    userDisplayName = userDisplayName,
                    userEmail = userEmail,
                    userPhotoUrl = userPhotoUrl,
                    avatarMode = avatarMode,
                    customAvatarPath = customAvatarPath,
                    onSelectThemeMode = onSelectThemeMode,
                    onToggleDynamicColor = onToggleDynamicColor,
                    onToggleCloudBackup = onToggleCloudBackup,
                    driveFolderName = driveFolderName,
                    lastDriveBackupAtMs = lastDriveBackupAtMs,
                    onChangeDriveFolder = onChangeDriveFolder,
                    onToggleShowCurrentSpeedWhileDriving = onToggleShowCurrentSpeedWhileDriving,
                    onPickCustomAvatar = onPickCustomAvatar,
                    onUseGoogleAvatar = onUseGoogleAvatar,
                    onUseDefaultRallyWheel = onUseDefaultRallyWheel,
                    onBackupLocalDrivesNow = { viewModel.backupLocalDrivesNow() },
                    onGoogleSignInSuccess = onGoogleSignInSuccess,
                    onSelectMapStyle = { style ->
                        viewModel.updatePreferences { it.copy(mapStyle = style.name) }
                    },
                    onSelectLineStyle = { style ->
                        viewModel.updatePreferences { it.copy(lineStyle = style.name) }
                    },
                    onSelectLineColor = { color ->
                        viewModel.updatePreferences { it.copy(lineColorKey = color.name) }
                    },
                    onLineWidthChanged = { width ->
                        viewModel.updatePreferences { it.copy(lineWidthDp = width) }
                    },
                    onUnitsChanged = { metric ->
                        viewModel.updatePreferences { it.copy(useMetricUnits = metric) }
                    },
                    onVibrationChanged = { vib ->
                        viewModel.updatePreferences { it.copy(vibrationAlertEnabled = vib) }
                    },
                    onAvoidTollsChanged = { avoid ->
                        viewModel.updatePreferences { it.copy(avoidTolls = avoid) }
                    },
                    timeStagesOverLimit = backupSettings.timeStagesOverLimit,
                    onTimeStagesOverLimitChanged = { on -> prefsStore.setTimeStagesOverLimit(on) },
                    voiceDirectionsEnabled = session.voiceDirectionsEnabled,
                    onVoiceDirectionsChanged = { on -> viewModel.setVoiceDirectionsEnabled(on) },
                    voiceMode = session.voiceMode,
                    onVoiceModeChanged = { mode -> viewModel.setVoiceMode(mode) },
                    voiceDirectionStyle = backupSettings.voiceDirectionStyle,
                    onVoiceDirectionStyleChanged = { style -> prefsStore.setVoiceDirectionStyle(style) },
                    voiceChoices = voiceChoices,
                    voiceName = backupSettings.voiceName,
                    voiceRate = backupSettings.voiceRate,
                    voicePitch = backupSettings.voicePitch,
                    onVoiceNameChanged = { name -> prefsStore.setVoiceName(name) },
                    onVoiceRateChanged = { rate -> prefsStore.setVoiceRate(rate) },
                    onVoicePitchChanged = { pitch -> prefsStore.setVoicePitch(pitch) },
                    onTestVoice = {
                        val pace = backupSettings.voiceDirectionStyle == VoiceDirectionStyle.PACE_NOTES
                        voiceSpeaker.speak(
                            if (pace) "150, 4 left into square right." else "In half a mile, turn left onto Main Street.",
                            pace
                        )
                    },
                    onSignOut = onSignOut
                )
                }
            }
        }
    }
}

private fun triggerSafetyVibration(context: Context) {
    try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator?.vibrate(
                VibrationEffect.createOneShot(220L, VibrationEffect.DEFAULT_AMPLITUDE)
            )
        } else {
            @Suppress("DEPRECATION")
            val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(
                    VibrationEffect.createOneShot(220L, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(220L)
            }
        }
    } catch (_: Exception) {
    }
}

/** Snackbar host whose messages (e.g. "Trip saved") can be swiped left or right to dismiss. */
@Composable
private fun SwipeableSnackbarHost(hostState: SnackbarHostState) {
    SnackbarHost(hostState) { data ->
        SwipeToDismiss(resetKey = data, onDismissed = { data.dismiss() }) {
            // A close button as well as the swipe, for drivers who can't swipe.
            Snackbar(
                modifier = Modifier.padding(12.dp),
                action = data.visuals.actionLabel?.let { label ->
                    { TextButton(onClick = { data.performAction() }) { Text(label) } }
                },
                dismissAction = {
                    IconButton(onClick = { data.dismiss() }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close")
                    }
                }
            ) {
                Text(data.visuals.message)
            }
        }
    }
}

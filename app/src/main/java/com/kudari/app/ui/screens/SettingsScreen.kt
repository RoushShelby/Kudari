package com.kudari.app.ui.screens

import com.kudari.app.ui.components.AppUpdateCard
import com.kudari.app.ui.components.PastUpdatesCard
import com.kudari.app.ui.theme.kudariShape
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.GpsNotFixed
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MoneyOff
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import com.kudari.app.navigation.VoiceDirectionStyle
import com.kudari.app.audio.VoiceChoice
import com.kudari.app.data.LocalBackupPreferencesStore
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.MusicOff
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kudari.app.BuildConfig
import com.kudari.app.R
import com.kudari.app.auth.rememberGoogleSignIn
import com.kudari.app.data.ProfileAvatarMode
import com.kudari.app.model.DriverPreferences
import com.kudari.app.model.MapStyle
import com.kudari.app.model.RouteLineColor
import com.kudari.app.model.RouteLineStyle
import com.kudari.app.ui.components.RouteLineCustomizationSection
import com.kudari.app.ui.components.DriverProfileAvatar
import com.kudari.app.ui.components.ThemeColorSourceSection
import com.kudari.app.ui.theme.AppUiStyle
import com.kudari.app.ui.theme.LocalThemePreferencesStore
import androidx.compose.material.icons.rounded.SportsScore
import androidx.compose.material.icons.rounded.CropSquare
import com.kudari.app.ui.theme.AppThemeMode
import com.kudari.app.ui.theme.AppThemeSettings
import com.kudari.app.ui.theme.HyperMint
import com.kudari.app.ui.theme.ThemeColorSource
import com.kudari.app.ui.theme.SolarAmber

@Composable
fun SettingsScreen(
    themeSettings: AppThemeSettings,
    isDarkThemeActive: Boolean,
    driverPreferences: DriverPreferences,
    gpsStatusLabel: String,
    hasGpsLock: Boolean,
    activeRoadName: String?,
    isSignedIn: Boolean,
    cloudBackupEnabled: Boolean,
    showCurrentSpeedWhileDriving: Boolean,
    unsyncedLocalCount: Int,
    backingUpLocalDrives: Boolean,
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
    onBackupLocalDrivesNow: () -> Unit,
    onGoogleSignInSuccess: () -> Unit,
    onSelectMapStyle: (MapStyle) -> Unit,
    onSelectLineStyle: (RouteLineStyle) -> Unit,
    onSelectLineColor: (RouteLineColor) -> Unit,
    onLineWidthChanged: (Double) -> Unit,
    onUnitsChanged: (Boolean) -> Unit,
    onVibrationChanged: (Boolean) -> Unit,
    onAvoidTollsChanged: (Boolean) -> Unit,
    timeStagesOverLimit: Boolean,
    onTimeStagesOverLimitChanged: (Boolean) -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier,
    voiceDirectionsEnabled: Boolean = true,
    onVoiceDirectionsChanged: (Boolean) -> Unit = {},
    voiceMode: com.kudari.app.navigation.VoiceMode =
        if (voiceDirectionsEnabled) com.kudari.app.navigation.VoiceMode.DIRECTIONS else com.kudari.app.navigation.VoiceMode.OFF,
    onVoiceModeChanged: (com.kudari.app.navigation.VoiceMode) -> Unit = { onVoiceDirectionsChanged(it.speaksDirections) },
    voiceDirectionStyle: VoiceDirectionStyle = VoiceDirectionStyle.CASUAL,
    onVoiceDirectionStyleChanged: (VoiceDirectionStyle) -> Unit = {},
    voiceChoices: List<VoiceChoice> = emptyList(),
    voiceName: String? = null,
    voiceRate: Float = 1.0f,
    voicePitch: Float = 1.0f,
    onVoiceNameChanged: (String?) -> Unit = {},
    onVoiceRateChanged: (Float) -> Unit = {},
    onVoicePitchChanged: (Float) -> Unit = {},
    onTestVoice: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var signingIn by remember { mutableStateOf(false) }
    var signInError by remember { mutableStateOf<String?>(null) }
    var showAvatarDialog by remember { mutableStateOf(false) }

    // Zero-permission Android Photo Picker (Play Policy compliant)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { pickedUri ->
        if (pickedUri != null) {
            onPickCustomAvatar(pickedUri)
        }
    }

    val dynamicSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val activeMapStyle = MapStyle.fromKey(driverPreferences.mapStyle)
    val activeLineStyle = RouteLineStyle.fromKey(driverPreferences.lineStyle)

    val startGoogleSignIn = rememberGoogleSignIn(
        onAuthSuccess = {
            signingIn = false
            onGoogleSignInSuccess()
        },
        onAuthError = { msg ->
            signingIn = false
            signInError = msg
        },
        onAuthCancelled = { signingIn = false }
    )
    val handleGoogleSignIn: () -> Unit = {
        signInError = null
        signingIn = true
        startGoogleSignIn()
    }

    var openPage by rememberSaveable { mutableStateOf<SettingsPage?>(null) }
    BackHandler(enabled = openPage != null) { openPage = null }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        val uprightPhone = maxHeight > maxWidth && maxWidth < 480.dp
        // On a short phone held upright, the menu closes up so all of it shows without scrolling.
        val compact = openPage == null && uprightPhone && maxHeight < COMPACT_MENU_BELOW
        val gap = if (compact) 8.dp else 14.dp
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .testTag("settings_list"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = gap),
            verticalArrangement = Arrangement.spacedBy(gap)
        ) {
            val page = openPage
            if (page == null) {
                // Top level: who you are, then a short list of plain menus.
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "COCKPIT CONFIGURATION",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = stringResource(R.string.settings_title),
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }
                item {
                    DriverStatusCard(
                        userDisplayName = userDisplayName,
                        gpsStatusLabel = gpsStatusLabel,
                        hasGpsLock = hasGpsLock,
                        activeRoadName = activeRoadName,
                        activeMapStyle = activeMapStyle,
                        activeLineStyle = activeLineStyle,
                        isSignedIn = isSignedIn,
                        userPhotoUrl = userPhotoUrl,
                        avatarMode = avatarMode,
                        customAvatarPath = customAvatarPath,
                        onChangeAvatarClick = { showAvatarDialog = true }
                    )
                }
                item {
                    SettingsMenu(
                        pages = SettingsPage.entries.filter { it != SettingsPage.FUN },
                        summaryFor = { p ->
                            when (p) {
                                SettingsPage.DRIVING -> listOfNotNull(
                                    if (driverPreferences.useMetricUnits) "km/h" else "mph",
                                    if (driverPreferences.avoidTolls) "No tolls" else null,
                                    if (com.kudari.app.model.SpeedLimits.ENABLED && driverPreferences.vibrationAlertEnabled) "Speed buzz on" else null
                                ).joinToString(" • ")
                                SettingsPage.APPEARANCE ->
                                    "${if (isDarkThemeActive) "Dark" else "Light"} • ${activeMapStyle.displayName} • ${themeSettings.uiStyle.label}"
                                SettingsPage.BACKUP -> when {
                                    isSignedIn && cloudBackupEnabled && driveFolderName != null -> "Backing up to Google Drive"
                                    isSignedIn -> "Signed in • Drives kept on this phone"
                                    else -> "Drives kept on this phone"
                                }
                                SettingsPage.ABOUT -> "Kudari ${BuildConfig.VERSION_NAME}"
                                SettingsPage.FUN -> p.blurb
                            }
                        },
                        onOpen = { openPage = it },
                        compact = compact
                    )
                }
                item {
                    Text(
                        text = "MORE",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp)
                    )
                }
                item {
                    SettingsMenu(
                        pages = listOf(SettingsPage.FUN),
                        summaryFor = { it.blurb },
                        onOpen = { openPage = it },
                        compact = compact
                    )
                }
            } else {
                item {
                    SettingsPageHeader(page = page, onBack = { openPage = null })
                }
                when (page) {
                    SettingsPage.DRIVING -> item {
                        DrivingTelemetryCard(
                            driverPreferences = driverPreferences,
                            showCurrentSpeedWhileDriving = showCurrentSpeedWhileDriving,
                            onToggleShowCurrentSpeedWhileDriving = onToggleShowCurrentSpeedWhileDriving,
                            onUnitsChanged = onUnitsChanged,
                            onVibrationChanged = onVibrationChanged,
                            onAvoidTollsChanged = onAvoidTollsChanged,
                            voiceDirectionsEnabled = voiceDirectionsEnabled,
                            onVoiceDirectionsChanged = onVoiceDirectionsChanged,
                            voiceMode = voiceMode,
                            onVoiceModeChanged = onVoiceModeChanged,
                            voiceDirectionStyle = voiceDirectionStyle,
                            onVoiceDirectionStyleChanged = onVoiceDirectionStyleChanged,
                            voiceChoices = voiceChoices,
                            voiceName = voiceName,
                            voiceRate = voiceRate,
                            voicePitch = voicePitch,
                            onVoiceNameChanged = onVoiceNameChanged,
                            onVoiceRateChanged = onVoiceRateChanged,
                            onVoicePitchChanged = onVoicePitchChanged,
                            onTestVoice = onTestVoice
                        )
                    }
                    SettingsPage.APPEARANCE -> {
                        item {
                            AppearanceCard(
                                themeSettings = themeSettings,
                                isDarkThemeActive = isDarkThemeActive,
                                activeMapStyle = activeMapStyle,
                                onSelectThemeMode = onSelectThemeMode,
                                onSelectMapStyle = onSelectMapStyle
                            )
                        }
                        item {
                            FunLookCard(
                                themeSettings = themeSettings,
                                dynamicSupported = dynamicSupported
                            )
                        }
                    }
                    SettingsPage.BACKUP -> item {
                        StorageAndCloudCard(
                            isSignedIn = isSignedIn,
                            cloudBackupEnabled = cloudBackupEnabled,
                            unsyncedLocalCount = unsyncedLocalCount,
                            backingUpLocalDrives = backingUpLocalDrives,
                            userDisplayName = userDisplayName,
                            userEmail = userEmail,
                            userPhotoUrl = userPhotoUrl,
                            avatarMode = avatarMode,
                            customAvatarPath = customAvatarPath,
                            signingIn = signingIn,
                            signInError = signInError,
                            onChangeAvatarClick = { showAvatarDialog = true },
                            onToggleCloudBackup = onToggleCloudBackup,
                            driveFolderName = driveFolderName,
                            lastDriveBackupAtMs = lastDriveBackupAtMs,
                            onChangeDriveFolder = onChangeDriveFolder,
                            onBackupLocalDrivesNow = onBackupLocalDrivesNow,
                            onGoogleSignIn = handleGoogleSignIn,
                            onSignOut = onSignOut
                        )
                    }
                    SettingsPage.ABOUT -> {
                        item {
                            androidx.compose.material3.OutlinedButton(
                                onClick = { com.kudari.app.ui.tutorial.Tutorial.open() },
                                shape = kudariShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("open_tutorial_button")
                            ) { Text("Tutorial") }
                        }
                        item { SafetyPrivacyCreditsCard() }
                        item { DeleteAllDataCard() }
                        item { AppVersionCard() }
                        item { AppUpdateCard() }
                        item { PastUpdatesCard() }
                        item { HowKudariIsMadeCard() }
                    }
                    SettingsPage.FUN -> {
                        item {
                            RouteLineSettingsCard(
                                driverPreferences = driverPreferences,
                                onSelectLineStyle = onSelectLineStyle,
                                onSelectLineColor = onSelectLineColor,
                                onLineWidthChanged = onLineWidthChanged
                            )
                        }
                        item {
                            StageTimingCard(
                                timeStagesOverLimit = timeStagesOverLimit,
                                onChanged = onTimeStagesOverLimitChanged
                            )
                        }
                    }
                }
            }
            // Sideways the tabs are on the left, so the end of the list has to clear the phone's own
            // buttons. Upright, the tab bar under the list already does.
            if (!uprightPhone) item { Spacer(modifier = Modifier.navigationBarsPadding().height(8.dp)) }
        }
    }

    if (showAvatarDialog) {
        ProfilePictureDialog(
            isSignedIn = isSignedIn,
            googlePhotoUrl = userPhotoUrl,
            avatarMode = avatarMode,
            customAvatarPath = customAvatarPath,
            onDismiss = { showAvatarDialog = false },
            onChoosePhotoFromDevice = {
                showAvatarDialog = false
                photoPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            },
            onUseGooglePhoto = {
                onUseGoogleAvatar()
                showAvatarDialog = false
            },
            onUseDefaultRallyWheel = {
                onUseDefaultRallyWheel()
                showAvatarDialog = false
            }
        )
    }
}

@Composable
private fun DriverStatusCard(
    userDisplayName: String,
    gpsStatusLabel: String,
    hasGpsLock: Boolean,
    activeRoadName: String?,
    activeMapStyle: MapStyle,
    activeLineStyle: RouteLineStyle,
    isSignedIn: Boolean,
    userPhotoUrl: String?,
    avatarMode: ProfileAvatarMode,
    customAvatarPath: String?,
    onChangeAvatarClick: () -> Unit
) {
    Surface(
        shape = kudariShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_driver_gps_status_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            DriverProfileAvatar(
                isSignedIn = isSignedIn,
                googlePhotoUrl = userPhotoUrl,
                avatarMode = avatarMode,
                customAvatarPath = customAvatarPath,
                size = 52.dp,
                onClick = onChangeAvatarClick,
                testTagName = "settings_driver_avatar"
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = userDisplayName,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = if (hasGpsLock) Icons.Rounded.GpsFixed else Icons.Rounded.GpsNotFixed,
                        contentDescription = null,
                        tint = if (hasGpsLock) HyperMint else SolarAmber,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (!activeRoadName.isNullOrBlank()) {
                            "$gpsStatusLabel • $activeRoadName"
                        } else {
                            gpsStatusLabel
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = "${activeMapStyle.displayName} • ${activeLineStyle.displayName}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Surface(
                onClick = onChangeAvatarClick,
                shape = kudariShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.testTag("settings_change_avatar_button")
            ) {
                Text(
                    text = "Edit",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                )
            }
        }
    }
}

@Composable
private fun DrivingTelemetryCard(
    driverPreferences: DriverPreferences,
    showCurrentSpeedWhileDriving: Boolean,
    onToggleShowCurrentSpeedWhileDriving: (Boolean) -> Unit,
    onUnitsChanged: (Boolean) -> Unit,
    onVibrationChanged: (Boolean) -> Unit,
    onAvoidTollsChanged: (Boolean) -> Unit,
    voiceDirectionsEnabled: Boolean,
    onVoiceDirectionsChanged: (Boolean) -> Unit,
    voiceMode: com.kudari.app.navigation.VoiceMode,
    onVoiceModeChanged: (com.kudari.app.navigation.VoiceMode) -> Unit,
    voiceDirectionStyle: VoiceDirectionStyle,
    onVoiceDirectionStyleChanged: (VoiceDirectionStyle) -> Unit,
    voiceChoices: List<VoiceChoice>,
    voiceName: String?,
    voiceRate: Float,
    voicePitch: Float,
    onVoiceNameChanged: (String?) -> Unit,
    onVoiceRateChanged: (Float) -> Unit,
    onVoicePitchChanged: (Float) -> Unit,
    onTestVoice: () -> Unit
) {
    Surface(
        shape = kudariShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SectionHeader(
                icon = Icons.Rounded.Tune,
                title = "Driving",
                subtitle = "What you see and feel on a drive"
            )

            // Toggleable Current Speed during Active Drive
            SettingsToggleRow(
                icon = Icons.Rounded.Visibility,
                title = stringResource(R.string.settings_show_speed_title),
                description = stringResource(R.string.settings_show_speed_desc),
                checked = showCurrentSpeedWhileDriving,
                onCheckedChange = onToggleShowCurrentSpeedWhileDriving,
                testTag = "settings_show_speed_while_driving_switch"
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            SettingsToggleRow(
                icon = Icons.Rounded.Speed,
                title = "Metric Units (km/h & km)",
                description = "Switch speedometer and trip distances",
                checked = driverPreferences.useMetricUnits,
                onCheckedChange = onUnitsChanged,
                testTag = "settings_metric_units_switch"
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            val drivePrefs = com.kudari.app.AppContainer.get(androidx.compose.ui.platform.LocalContext.current).backupPrefsStore
            val driveSettings by drivePrefs.backupSettings.collectAsStateWithLifecycle()

            SettingsToggleRow(
                icon = Icons.Rounded.AutoMode,
                title = "Auto start and stop drives",
                description = "Start recording once you're clearly driving, or as soon as you set off with a destination picked, and save after 5 minutes parked",
                checked = driveSettings.autoDriveDetection,
                onCheckedChange = { drivePrefs.setAutoDriveDetection(it) },
                testTag = "settings_auto_drive_switch"
            )

            // Starting with the app closed relies on auto stop to end the drive once parked.
            if (driveSettings.autoDriveDetection) com.kudari.app.ui.components.CarStartSettingsSection()

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            SettingsToggleRow(
                icon = Icons.Rounded.Speed,
                title = "Show speed limits",
                description = "Posted limits from OpenStreetMap; EST marks a guess from the road type",
                checked = driveSettings.showSpeedLimits,
                onCheckedChange = { drivePrefs.setShowSpeedLimits(it) },
                testTag = "settings_show_speed_limits_switch"
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Speed limits are off, so there's nothing to warn about.
            if (driveSettings.showSpeedLimits) {
                SettingsToggleRow(
                    icon = Icons.Rounded.Vibration,
                    title = "Haptic Speed Limit Warning",
                    description = "Vibrate briefly when active limit is exceeded",
                    checked = driverPreferences.vibrationAlertEnabled,
                    onCheckedChange = onVibrationChanged,
                    testTag = "settings_haptic_switch"
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }

            // Moved here from the map so the drive screen stays clean.
            SettingsToggleRow(
                icon = Icons.Rounded.MoneyOff,
                title = "Avoid tolls",
                description = "Route around toll roads, bridges and tunnels when there's a way",
                checked = driverPreferences.avoidTolls,
                onCheckedChange = onAvoidTollsChanged,
                testTag = "avoid_tolls_switch"
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // What is read out loud: everything, only warnings, or nothing. The speaker button on
            // the drive screen steps through the same three.
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "VOICE",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(kudariShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, kudariShape(8.dp))
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    com.kudari.app.navigation.VoiceMode.entries.forEach { mode ->
                        ThemeModeSegment(
                            label = mode.label,
                            icon = when (mode) {
                                com.kudari.app.navigation.VoiceMode.DIRECTIONS -> Icons.Rounded.RecordVoiceOver
                                com.kudari.app.navigation.VoiceMode.ALERTS_ONLY -> Icons.Rounded.NotificationsActive
                                com.kudari.app.navigation.VoiceMode.OFF -> Icons.AutoMirrored.Rounded.VolumeOff
                            },
                            selected = voiceMode == mode,
                            testTag = if (mode == com.kudari.app.navigation.VoiceMode.DIRECTIONS) "voice_directions_switch" else "voice_mode_${mode.name.lowercase()}",
                            onClick = { onVoiceModeChanged(mode) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Text(
                    text = voiceMode.description + if (voiceMode != com.kudari.app.navigation.VoiceMode.OFF) ". Music dips while it talks" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            SettingsToggleRow(
                icon = Icons.Rounded.MusicOff,
                title = "Pause music for directions",
                description = "Off: music drops low and the voice is boosted. On: music pauses while a direction is read",
                checked = driveSettings.pauseMusicForDirections,
                onCheckedChange = { drivePrefs.setPauseMusicForDirections(it) },
                testTag = "settings_pause_music_switch"
            )

            // Voice style is its own choice, not tied to the Rally or Minimal look.
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "VOICE STYLE",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(kudariShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, kudariShape(8.dp))
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    VoiceDirectionStyle.entries.forEach { style ->
                        ThemeModeSegment(
                            label = style.label,
                            icon = if (style == VoiceDirectionStyle.PACE_NOTES) Icons.Rounded.SportsScore else Icons.Rounded.RecordVoiceOver,
                            selected = voiceDirectionStyle == style,
                            testTag = "voice_style_${style.name.lowercase()}",
                            onClick = { onVoiceDirectionStyleChanged(style) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Text(
                    text = voiceDirectionStyle.example,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // How early turn calls and pace notes come.
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "CALLOUT TIMING",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(kudariShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, kudariShape(8.dp))
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    com.kudari.app.navigation.CalloutTiming.entries.forEach { timing ->
                        val selected = driveSettings.calloutTiming == timing
                        Surface(
                            onClick = { drivePrefs.setCalloutTiming(timing) },
                            shape = kudariShape(6.dp),
                            color = if (selected) MaterialTheme.colorScheme.surface else androidx.compose.ui.graphics.Color.Transparent,
                            border = if (selected) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant) else null,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("settings_callout_${timing.name.lowercase()}")
                        ) {
                            Text(
                                text = timing.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                modifier = Modifier.padding(vertical = 8.dp)
                            )
                        }
                    }
                }
                Text(
                    text = "How far before each turn or corner its call comes. Rally stages use it too.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            VoiceTuningSection(
                voiceChoices = voiceChoices,
                voiceName = voiceName,
                voiceRate = voiceRate,
                voicePitch = voicePitch,
                onVoiceNameChanged = onVoiceNameChanged,
                onVoiceRateChanged = onVoiceRateChanged,
                onVoicePitchChanged = onVoicePitchChanged,
                onTestVoice = onTestVoice
            )
        }
    }
}

/** Route line look (style, color, thickness), moved here from the map's Layers button. */
@Composable
private fun RouteLineSettingsCard(
    driverPreferences: DriverPreferences,
    onSelectLineStyle: (RouteLineStyle) -> Unit,
    onSelectLineColor: (RouteLineColor) -> Unit,
    onLineWidthChanged: (Double) -> Unit
) {
    Surface(
        shape = kudariShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.testTag("route_line_settings_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SectionHeader(
                icon = Icons.Rounded.Timeline,
                title = "Route Line",
                subtitle = "${RouteLineStyle.fromKey(driverPreferences.lineStyle).displayName} • " +
                    RouteLineColor.fromKey(driverPreferences.lineColorKey).displayName
            )
            RouteLineCustomizationSection(
                preferences = driverPreferences,
                onSelectLineStyle = onSelectLineStyle,
                onSelectLineColor = onSelectLineColor,
                onLineWidthChanged = onLineWidthChanged
            )
        }
    }
}

/** Everyday look: light/dark and which map. UI style and colours sit just below it on the same page. */
@Composable
private fun AppearanceCard(
    themeSettings: AppThemeSettings,
    isDarkThemeActive: Boolean,
    activeMapStyle: MapStyle,
    onSelectThemeMode: (AppThemeMode) -> Unit,
    onSelectMapStyle: (MapStyle) -> Unit
) {
    Surface(
        shape = kudariShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SectionHeader(
                icon = Icons.Rounded.Palette,
                title = stringResource(R.string.settings_theme_section),
                subtitle = if (isDarkThemeActive) "Dark" else "Light"
            )

            // Light / Dark / System (one control instead of a switch plus tabs)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(kudariShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant,
                        kudariShape(8.dp)
                    )
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                ThemeModeSegment(
                    label = "Light",
                    icon = Icons.Rounded.LightMode,
                    selected = themeSettings.themeMode == AppThemeMode.LIGHT,
                    testTag = "theme_mode_light",
                    onClick = { onSelectThemeMode(AppThemeMode.LIGHT) },
                    modifier = Modifier.weight(1f)
                )
                ThemeModeSegment(
                    label = "Dark",
                    icon = Icons.Rounded.DarkMode,
                    selected = themeSettings.themeMode == AppThemeMode.DARK,
                    testTag = "theme_mode_dark",
                    onClick = { onSelectThemeMode(AppThemeMode.DARK) },
                    modifier = Modifier.weight(1f)
                )
                ThemeModeSegment(
                    label = "System",
                    icon = Icons.Rounded.BrightnessAuto,
                    selected = themeSettings.themeMode == AppThemeMode.SYSTEM,
                    testTag = "theme_mode_system",
                    onClick = { onSelectThemeMode(AppThemeMode.SYSTEM) },
                    modifier = Modifier.weight(1f)
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Quick Map Theme Sync Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Map,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Column {
                        Text(
                            text = "Map Style",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = activeMapStyle.displayName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Surface(
                    onClick = {
                        val next = if (activeMapStyle == MapStyle.RALLY) {
                            MapStyle.MODERN
                        } else {
                            MapStyle.RALLY
                        }
                        onSelectMapStyle(next)
                    },
                    shape = kudariShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.testTag("quick_map_theme_toggle")
                ) {
                    Text(
                        text = if (activeMapStyle == MapStyle.RALLY) "Use Modern Map" else "Use Rally Map",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}

/** Style & colors: UI style and colour palette, shown on the Appearance page under the light/dark and map controls. */
@Composable
private fun FunLookCard(
    themeSettings: AppThemeSettings,
    dynamicSupported: Boolean
) {
    Surface(
        shape = kudariShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.testTag("fun_look_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SectionHeader(
                icon = Icons.Rounded.SportsScore,
                title = "Style & colors",
                subtitle = when (themeSettings.colorSource) {
                    ThemeColorSource.KUDARI -> "Kudari Zinc"
                    ThemeColorSource.MATERIAL_YOU -> "Material You"
                    ThemeColorSource.PHOTO -> "Photo palette"
                    ThemeColorSource.CUSTOM -> "Custom palette"
                } + " • ${themeSettings.uiStyle.label}"
            )

            // UI style: Rally (slanted Saira type, chamfered cards) or the original Minimal look
            val themeStore = LocalThemePreferencesStore.current
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "UI STYLE",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(kudariShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, kudariShape(8.dp))
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ThemeModeSegment(
                        label = AppUiStyle.RALLY.label,
                        icon = Icons.Rounded.SportsScore,
                        selected = themeSettings.uiStyle == AppUiStyle.RALLY,
                        testTag = "ui_style_rally",
                        onClick = { themeStore?.setUiStyle(AppUiStyle.RALLY) },
                        modifier = Modifier.weight(1f)
                    )
                    ThemeModeSegment(
                        label = AppUiStyle.MINIMAL.label,
                        icon = Icons.Rounded.CropSquare,
                        selected = themeSettings.uiStyle == AppUiStyle.MINIMAL,
                        testTag = "ui_style_minimal",
                        onClick = { themeStore?.setUiStyle(AppUiStyle.MINIMAL) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Palette source: Kudari, Material You, a wallpaper photo, or custom colors
            ThemeColorSourceSection(
                themeSettings = themeSettings,
                dynamicSupported = dynamicSupported
            )

            // Active Palette Swatches
            Surface(
                shape = kudariShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "ACTIVE ${themeSettings.colorSource.label.uppercase()} PALETTE",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        PaletteSwatch("Primary", MaterialTheme.colorScheme.primary)
                        PaletteSwatch("Secondary", MaterialTheme.colorScheme.secondary)
                        PaletteSwatch("Tertiary", MaterialTheme.colorScheme.tertiary)
                        PaletteSwatch("Container", MaterialTheme.colorScheme.primaryContainer)
                        PaletteSwatch("Surface", MaterialTheme.colorScheme.surface)
                    }
                }
            }
        }
    }
}

@Composable
private fun DriveFolderRow(
    folderName: String?,
    lastBackupAtMs: Long,
    onChangeFolder: () -> Unit
) {
    Surface(
        shape = kudariShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Folder,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = folderName ?: "No Google Drive folder picked yet",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = if (lastBackupAtMs > 0L) {
                        "Last backup " + java.text.SimpleDateFormat("MMM d, h:mm a", java.util.Locale.getDefault())
                            .format(java.util.Date(lastBackupAtMs))
                    } else {
                        "Your drives and settings are backed up to this folder"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(
                onClick = onChangeFolder,
                modifier = Modifier.testTag("change_drive_folder_button")
            ) {
                Text(if (folderName == null) "Pick" else "Change")
            }
        }
    }
}

@Composable
private fun StorageAndCloudCard(
    isSignedIn: Boolean,
    cloudBackupEnabled: Boolean,
    unsyncedLocalCount: Int,
    backingUpLocalDrives: Boolean,
    userDisplayName: String,
    userEmail: String,
    userPhotoUrl: String?,
    avatarMode: ProfileAvatarMode,
    customAvatarPath: String?,
    signingIn: Boolean,
    signInError: String?,
    onChangeAvatarClick: () -> Unit,
    onToggleCloudBackup: (Boolean) -> Unit,
    driveFolderName: String?,
    lastDriveBackupAtMs: Long,
    onChangeDriveFolder: () -> Unit,
    onBackupLocalDrivesNow: () -> Unit,
    onGoogleSignIn: () -> Unit,
    onSignOut: () -> Unit
) {
    Surface(
        shape = kudariShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SectionHeader(
                icon = when {
                    isSignedIn && cloudBackupEnabled -> Icons.Rounded.CloudDone
                    isSignedIn -> Icons.Rounded.CloudOff
                    else -> Icons.Rounded.PhoneAndroid
                },
                title = stringResource(R.string.settings_storage_section),
                subtitle = when {
                    isSignedIn && cloudBackupEnabled && driveFolderName != null -> "Google Drive Backup Active"
                    isSignedIn && cloudBackupEnabled -> "Signed In • Pick a Google Drive Folder"
                    isSignedIn -> "Signed In • Keeping Drives Locally Only"
                    else -> "Local-Only Mode • Stored On This Device"
                }
            )

            if (isSignedIn) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.settings_cloud_backup_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (cloudBackupEnabled) {
                                stringResource(R.string.settings_cloud_backup_on)
                            } else {
                                stringResource(R.string.settings_cloud_backup_off)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = cloudBackupEnabled,
                        onCheckedChange = onToggleCloudBackup,
                        modifier = Modifier.testTag("cloud_backup_switch")
                    )
                }

                if (cloudBackupEnabled) {
                    DriveFolderRow(
                        folderName = driveFolderName,
                        lastBackupAtMs = lastDriveBackupAtMs,
                        onChangeFolder = onChangeDriveFolder
                    )
                }

                if (unsyncedLocalCount > 0 && cloudBackupEnabled && driveFolderName != null) {
                    OutlinedButton(
                        onClick = onBackupLocalDrivesNow,
                        enabled = !backingUpLocalDrives,
                        shape = kudariShape(8.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp)
                            .testTag("backup_local_drives_button")
                    ) {
                        if (backingUpLocalDrives) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Backing Up Local Drives...")
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.CloudUpload,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Back Up $unsyncedLocalCount Local Drive${if (unsyncedLocalCount == 1) "" else "s"}",
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    DriverProfileAvatar(
                        isSignedIn = isSignedIn,
                        googlePhotoUrl = userPhotoUrl,
                        avatarMode = avatarMode,
                        customAvatarPath = customAvatarPath,
                        size = 42.dp,
                        onClick = onChangeAvatarClick,
                        testTagName = "settings_account_avatar"
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = userDisplayName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (userEmail.isNotBlank()) {
                            Text(
                                text = userEmail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Button(
                    onClick = onSignOut,
                    shape = kudariShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                        .testTag("settings_sign_out_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.sign_out), fontWeight = FontWeight.SemiBold)
                }
            } else {
                Surface(
                    shape = kudariShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Text(
                        text = "All recorded drives, route traces, and telemetry graphs are stored privately on this device. Sign in with Google anytime to back them up to a Google Drive folder you choose.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp)
                    )
                }

                if (signInError != null) {
                    Text(
                        text = signInError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                Button(
                    onClick = onGoogleSignIn,
                    enabled = !signingIn,
                    shape = kudariShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                        .testTag("settings_google_sign_in_button")
                ) {
                    if (signingIn) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Signing in...", fontWeight = FontWeight.SemiBold)
                    } else {
                        Icon(Icons.AutoMirrored.Rounded.Login, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Sign in with Google to Back Up to Drive", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

/** Shows the installed version, so testers can tell which release they're on. */
@Composable
private fun AppVersionCard() {
    Surface(
        shape = kudariShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().testTag("settings_version_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Text(
                text = "Version",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "Kudari ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("settings_version_text")
            )
        }
    }
}

/** The person's own note on who designs Kudari and how the code is written. */
@Composable
private fun HowKudariIsMadeCard() {
    Surface(
        shape = kudariShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.testTag("settings_how_made_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            LegalNoticeRow(
                icon = Icons.Rounded.Info,
                tint = MaterialTheme.colorScheme.primary,
                title = stringResource(R.string.how_made_title),
                body = stringResource(R.string.how_made_body)
            )
        }
    }
}

@Composable
private fun SafetyPrivacyCreditsCard() {
    Surface(
        shape = kudariShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.testTag("settings_safety_privacy_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.settings_legal_section),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )

            LegalNoticeRow(
                icon = Icons.Rounded.Warning,
                tint = SolarAmber,
                title = stringResource(R.string.safety_disclaimer_title),
                body = stringResource(R.string.safety_disclaimer_body)
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            LegalNoticeRow(
                icon = Icons.Rounded.Shield,
                tint = HyperMint,
                title = stringResource(R.string.privacy_notice_title),
                body = stringResource(R.string.privacy_notice_body)
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            LegalNoticeRow(
                icon = Icons.Rounded.Public,
                tint = MaterialTheme.colorScheme.primary,
                title = stringResource(R.string.map_attribution_title),
                body = stringResource(R.string.map_attribution_body)
            )
        }
    }
}

@Composable
private fun SectionHeader(
    icon: ImageVector,
    title: String,
    subtitle: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(kudariShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, kudariShape(8.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
        }
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * Voice picker, speed and pitch, and a Test voice button, so testers never have to dig through
 * Android's own text-to-speech settings.
 */
@Composable
private fun VoiceTuningSection(
    voiceChoices: List<VoiceChoice>,
    voiceName: String?,
    voiceRate: Float,
    voicePitch: Float,
    onVoiceNameChanged: (String?) -> Unit,
    onVoiceRateChanged: (Float) -> Unit,
    onVoicePitchChanged: (Float) -> Unit,
    onTestVoice: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    // Sliders move freely and save when the finger lifts.
    var rate by remember(voiceRate) { mutableStateOf(voiceRate) }
    var pitch by remember(voicePitch) { mutableStateOf(voicePitch) }
    val selectedLabel = voiceChoices.firstOrNull { it.name == voiceName }?.label ?: "Phone default"

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "VOICE",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Box {
            Surface(
                onClick = { menuOpen = true },
                shape = kudariShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("voice_picker")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = selectedLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(Icons.Rounded.ArrowDropDown, contentDescription = "Choose voice")
                }
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text("Phone default") },
                    onClick = {
                        menuOpen = false
                        onVoiceNameChanged(null)
                    }
                )
                voiceChoices.forEach { choice ->
                    DropdownMenuItem(
                        text = { Text(choice.label) },
                        onClick = {
                            menuOpen = false
                            onVoiceNameChanged(choice.name)
                        }
                    )
                }
            }
        }
        if (voiceChoices.isEmpty()) {
            Text(
                text = "Loading voices. If none show up, this phone has no text-to-speech voices for its language.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Text(
            text = "Speed ${String.format(java.util.Locale.US, "%.1f", rate)}×",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Slider(
            value = rate,
            onValueChange = { rate = it },
            onValueChangeFinished = { onVoiceRateChanged(rate) },
            valueRange = LocalBackupPreferencesStore.VOICE_TUNE_MIN..LocalBackupPreferencesStore.VOICE_TUNE_MAX,
            modifier = Modifier.testTag("voice_speed_slider")
        )
        Text(
            text = "Pitch ${String.format(java.util.Locale.US, "%.1f", pitch)}×",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Slider(
            value = pitch,
            onValueChange = { pitch = it },
            onValueChangeFinished = { onVoicePitchChanged(pitch) },
            valueRange = LocalBackupPreferencesStore.VOICE_TUNE_MIN..LocalBackupPreferencesStore.VOICE_TUNE_MAX,
            modifier = Modifier.testTag("voice_pitch_slider")
        )
        OutlinedButton(
            onClick = onTestVoice,
            shape = kudariShape(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("voice_test_button")
        ) {
            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Test voice")
        }
    }
}

@Composable
private fun SettingsToggleRow(
    icon: ImageVector,
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun LegalNoticeRow(
    icon: ImageVector,
    tint: Color,
    title: String,
    body: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(18.dp)
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ThemeModeSegment(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = kudariShape(6.dp),
        color = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
        border = if (selected) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant) else null,
        modifier = modifier
            .height(40.dp)
            .clip(kudariShape(6.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
    }
}

@Composable
private fun PaletteSwatch(
    label: String,
    color: Color
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(CircleShape)
                .background(color)
                .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ProfilePictureDialog(
    isSignedIn: Boolean,
    googlePhotoUrl: String?,
    avatarMode: ProfileAvatarMode,
    customAvatarPath: String?,
    onDismiss: () -> Unit,
    onChoosePhotoFromDevice: () -> Unit,
    onUseGooglePhoto: () -> Unit,
    onUseDefaultRallyWheel: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = kudariShape(12.dp),
        title = {
            Text(
                text = stringResource(R.string.avatar_dialog_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                DriverProfileAvatar(
                    isSignedIn = isSignedIn,
                    googlePhotoUrl = googlePhotoUrl,
                    avatarMode = avatarMode,
                    customAvatarPath = customAvatarPath,
                    size = 76.dp,
                    testTagName = "avatar_dialog_preview"
                )

                Text(
                    text = when {
                        avatarMode == ProfileAvatarMode.CUSTOM && !customAvatarPath.isNullOrBlank() ->
                            "Using custom device photo"
                        isSignedIn && avatarMode == ProfileAvatarMode.AUTO && !googlePhotoUrl.isNullOrBlank() ->
                            "Synced with your Google account photo"
                        else ->
                            "Using default grey rally steering wheel"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Button(
                    onClick = onChoosePhotoFromDevice,
                    shape = kudariShape(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                        .testTag("avatar_choose_device_photo_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PhotoLibrary,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.avatar_option_choose_photo),
                        fontWeight = FontWeight.SemiBold
                    )
                }

                if (isSignedIn && !googlePhotoUrl.isNullOrBlank()) {
                    OutlinedButton(
                        onClick = onUseGooglePhoto,
                        shape = kudariShape(8.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .testTag("avatar_use_google_photo_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AccountCircle,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = stringResource(R.string.avatar_option_use_google))
                    }
                }

                OutlinedButton(
                    onClick = onUseDefaultRallyWheel,
                    shape = kudariShape(8.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .testTag("avatar_use_rally_wheel_button")
                ) {
                    Text(text = stringResource(R.string.avatar_option_use_rally_wheel))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done")
            }
        }
    )
}

/** The top-level Settings menus. Fun Settings holds the tinkering options, kept out of the way. */
internal enum class SettingsPage(val title: String, val blurb: String, val icon: ImageVector, val testTag: String) {
    DRIVING("Driving", "Speed display, units, alerts and tolls", Icons.Rounded.Speed, "settings_menu_driving"),
    APPEARANCE("Appearance", "Light or dark, map style, UI style and colors", Icons.Rounded.Palette, "settings_menu_appearance"),
    BACKUP("Backup & Account", "Google sign-in and Drive backup", Icons.Rounded.CloudDone, "settings_menu_backup"),
    ABOUT("About & Updates", "Tutorial, safety, privacy and version", Icons.Rounded.Info, "settings_menu_about"),
    FUN("Fun Settings", "Route line and stage timing", Icons.Rounded.SportsScore, "settings_menu_fun")
}

/** The menu is about 625 dp tall at its normal spacing, and about 535 dp closed up. */
private val COMPACT_MENU_BELOW = 630.dp

@Composable
private fun SettingsMenu(
    pages: List<SettingsPage>,
    summaryFor: (SettingsPage) -> String,
    onOpen: (SettingsPage) -> Unit,
    compact: Boolean = false
) {
    Surface(
        shape = kudariShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            pages.forEachIndexed { index, page ->
                if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpen(page) }
                        .padding(horizontal = 14.dp, vertical = if (compact) 9.dp else 14.dp)
                        .testTag(page.testTag),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(kudariShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, kudariShape(8.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = page.icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = page.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = summaryFor(page),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsPageHeader(page: SettingsPage, onBack: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        IconButton(onClick = onBack, modifier = Modifier.testTag("settings_back_button")) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Back to Settings",
                tint = MaterialTheme.colorScheme.onBackground
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "SETTINGS",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = page.title,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground
            )
        }
    }
}

/**
 * Opt-in to keep timing a stage after going over a posted limit. Off by default; turning it on
 * needs the driver to accept that Kudari is not liable. Going over an estimated limit never
 * voids a run, with or without this.
 */
@Composable
private fun StageTimingCard(
    timeStagesOverLimit: Boolean,
    onChanged: (Boolean) -> Unit
) {
    var confirming by remember { mutableStateOf(false) }
    Surface(
        shape = kudariShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("stage_timing_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SectionHeader(
                icon = Icons.Rounded.Timer,
                title = "Open-road stage timing",
                subtitle = "Off by default"
            )
            SettingsToggleRow(
                icon = Icons.Rounded.Timer,
                title = "Time runs over the posted limit",
                description = "Normally a stage run that goes over a posted limit isn't timed. Going over an EST. limit never stops the timer.",
                checked = timeStagesOverLimit,
                onCheckedChange = { on -> if (on) confirming = true else onChanged(false) },
                testTag = "stage_timing_over_limit_toggle"
            )
        }
    }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            shape = kudariShape(12.dp),
            title = { Text("Kudari is not liable", fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    "Stage timing is for fun, not racing on public roads. Always obey posted limits and traffic laws. " +
                        "You alone are responsible for how you drive, and Kudari and its makers are not liable for any " +
                        "tickets, crashes, injuries or damage. Turn this on only if you agree."
                )
            },
            confirmButton = {
                TextButton(onClick = { confirming = false; onChanged(true) }) { Text("I agree, turn on") }
            },
            dismissButton = {
                TextButton(onClick = { confirming = false }) { Text("Cancel") }
            }
        )
    }
}

/** Erases everything Kudari stored on this phone. Backups already in the driver's Google Drive stay there. */
@Composable
private fun DeleteAllDataCard() {
    val context = LocalContext.current
    var confirming by remember { mutableStateOf(false) }
    Surface(
        shape = kudariShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("delete_all_data_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SectionHeader(
                icon = Icons.Rounded.DeleteForever,
                title = "Delete all my data",
                subtitle = "Drives, reports, places, settings and sign-in"
            )
            Text(
                text = "Erases everything Kudari stored on this phone. Backups already in your Google Drive stay there; delete them in Drive if you want them gone.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(
                onClick = { confirming = true },
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.testTag("delete_all_data_button")
            ) {
                Text("Delete all my data")
            }
        }
    }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            shape = kudariShape(12.dp),
            title = { Text("Delete everything?", fontWeight = FontWeight.SemiBold) },
            text = { Text("All drives, reports, places and settings on this phone are erased and you're signed out. This can't be undone. Kudari will close.") },
            confirmButton = {
                // Android wipes all app data and closes the app, so nothing is left to clean up by hand.
                TextButton(onClick = {
                    confirming = false
                    context.getSystemService(android.app.ActivityManager::class.java)?.clearApplicationUserData()
                }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirming = false }) { Text("Cancel") }
            }
        )
    }
}

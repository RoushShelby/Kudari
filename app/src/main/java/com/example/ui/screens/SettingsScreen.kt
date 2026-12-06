package com.example.ui.screens

import com.example.ui.theme.kudariShape
import android.net.Uri
import android.os.Build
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
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.GpsNotFixed
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.example.BuildConfig
import com.example.R
import com.example.auth.rememberGoogleSignIn
import com.example.data.ProfileAvatarMode
import com.example.model.DriverPreferences
import com.example.model.MapStyle
import com.example.model.RouteLineColor
import com.example.model.RouteLineStyle
import com.example.ui.components.RouteLineCustomizationSection
import com.example.ui.components.DriverProfileAvatar
import com.example.ui.components.ThemeColorSourceSection
import com.example.ui.theme.AppUiStyle
import com.example.ui.theme.LocalThemePreferencesStore
import androidx.compose.material.icons.rounded.SportsScore
import androidx.compose.material.icons.rounded.CropSquare
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.AppThemeSettings
import com.example.ui.theme.HyperMint
import com.example.ui.theme.ThemeColorSource
import com.example.ui.theme.SolarAmber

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
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier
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

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        val isLandscape = maxWidth > maxHeight && (maxWidth >= 560.dp || maxHeight < 500.dp)

        if (isLandscape) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "COCKPIT CONFIGURATION",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = stringResource(R.string.settings_title),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Surface(
                        shape = kudariShape(6.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = if (hasGpsLock) Icons.Rounded.GpsFixed else Icons.Rounded.GpsNotFixed,
                                contentDescription = null,
                                tint = if (hasGpsLock) HyperMint else SolarAmber,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = activeRoadName?.takeIf { it.isNotBlank() } ?: gpsStatusLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .weight(0.5f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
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
                        DrivingTelemetryCard(
                            driverPreferences = driverPreferences,
                            showCurrentSpeedWhileDriving = showCurrentSpeedWhileDriving,
                            onToggleShowCurrentSpeedWhileDriving = onToggleShowCurrentSpeedWhileDriving,
                            onUnitsChanged = onUnitsChanged,
                            onVibrationChanged = onVibrationChanged
                        )
                        RouteLineSettingsCard(
                            driverPreferences = driverPreferences,
                            onSelectLineStyle = onSelectLineStyle,
                            onSelectLineColor = onSelectLineColor,
                            onLineWidthChanged = onLineWidthChanged
                        )
                        ThemeSectionCard(
                            themeSettings = themeSettings,
                            isDarkThemeActive = isDarkThemeActive,
                            dynamicSupported = dynamicSupported,
                            activeMapStyle = activeMapStyle,
                            onSelectThemeMode = onSelectThemeMode,
                            onToggleDynamicColor = onToggleDynamicColor,
                            onSelectMapStyle = onSelectMapStyle
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                    }

                    Column(
                        modifier = Modifier
                            .weight(0.5f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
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
                        SafetyPrivacyCreditsCard()
                        AppVersionCard()
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                }
            }
        } else {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter
            ) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 640.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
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
                        DrivingTelemetryCard(
                            driverPreferences = driverPreferences,
                            showCurrentSpeedWhileDriving = showCurrentSpeedWhileDriving,
                            onToggleShowCurrentSpeedWhileDriving = onToggleShowCurrentSpeedWhileDriving,
                            onUnitsChanged = onUnitsChanged,
                            onVibrationChanged = onVibrationChanged
                        )
                    }

                    item {
                        RouteLineSettingsCard(
                            driverPreferences = driverPreferences,
                            onSelectLineStyle = onSelectLineStyle,
                            onSelectLineColor = onSelectLineColor,
                            onLineWidthChanged = onLineWidthChanged
                        )
                    }

                    item {
                        ThemeSectionCard(
                            themeSettings = themeSettings,
                            isDarkThemeActive = isDarkThemeActive,
                            dynamicSupported = dynamicSupported,
                            activeMapStyle = activeMapStyle,
                            onSelectThemeMode = onSelectThemeMode,
                            onToggleDynamicColor = onToggleDynamicColor,
                            onSelectMapStyle = onSelectMapStyle
                        )
                    }

                    item {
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

                    item {
                        SafetyPrivacyCreditsCard()
                    }

                    item {
                        AppVersionCard()
                    }
                }
            }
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
                showEditBadge = true,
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
    onVibrationChanged: (Boolean) -> Unit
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
                title = "Driving & HUD Telemetry",
                subtitle = "Active drive overlay & safety alerts"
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
                description = "Switch speedometer, limits, and trip distances",
                checked = driverPreferences.useMetricUnits,
                onCheckedChange = onUnitsChanged,
                testTag = "settings_metric_units_switch"
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            SettingsToggleRow(
                icon = Icons.Rounded.Vibration,
                title = "Haptic Speed Limit Warning",
                description = "Vibrate briefly when active limit is exceeded",
                checked = driverPreferences.vibrationAlertEnabled,
                onCheckedChange = onVibrationChanged,
                testTag = "settings_haptic_switch"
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

@Composable
private fun ThemeSectionCard(
    themeSettings: AppThemeSettings,
    isDarkThemeActive: Boolean,
    dynamicSupported: Boolean,
    activeMapStyle: MapStyle,
    onSelectThemeMode: (AppThemeMode) -> Unit,
    onToggleDynamicColor: (Boolean) -> Unit,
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
                subtitle = when (themeSettings.colorSource) {
                    ThemeColorSource.KUDARI -> "Kudari Zinc"
                    ThemeColorSource.MATERIAL_YOU -> "Material You"
                    ThemeColorSource.PHOTO -> "Photo palette"
                    ThemeColorSource.CUSTOM -> "Custom palette"
                } + " • ${if (isDarkThemeActive) "Dark" else "Light"}"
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

            // Quick Dark / Light Toggle
            SettingsToggleRow(
                icon = if (isDarkThemeActive) Icons.Rounded.DarkMode else Icons.Rounded.LightMode,
                title = stringResource(R.string.settings_dark_mode),
                description = if (isDarkThemeActive) {
                    "Dark zinc surfaces and dark roads active"
                } else {
                    "Crisp daylight surfaces active"
                },
                checked = isDarkThemeActive,
                onCheckedChange = { dark ->
                    onSelectThemeMode(if (dark) AppThemeMode.DARK else AppThemeMode.LIGHT)
                },
                testTag = "dark_mode_switch"
            )

            // shadcn-style Segmented Tabs (Light / Dark / System)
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
                        "Backups go to kudari_backup.json in this folder"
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
                        showEditBadge = true,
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

@file:OptIn(ExperimentalMaterial3Api::class)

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
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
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

// Speed, limit, stage-timer and drive controls drawn over the drive map. Split out of DriveMapScreen.kt.

/** One big, colored "report this" button in the road report sheet. */
@Composable
internal fun RoadAlertReportTile(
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
internal fun ActiveDriveControlCapsule(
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
internal fun SpeedAndLimitCornerCluster(
    showCurrentSpeed: Boolean,
    currentSpeedMph: Double,
    speedLimitMph: Int,
    estimatedLimit: Boolean = false,
    /** In a parking lot or off road: the sign shows no number. */
    noLimit: Boolean = false,
    upcomingLimitMph: Int? = null,
    isViolating: Boolean,
    useMetric: Boolean,
    onTapSpeedLimit: () -> Unit,
    onHoldSpeedLimit: () -> Unit,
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
                        modifier = Modifier
                            .semantics { contentDescription = liveSpeedSpoken(currentSpeedMph, isViolating, useMetric) }
                            .testTag("live_speed_readout")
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

        // Speed limits are off: no sign, the live speed sits in the corner on its own.
        if (com.kudari.app.model.SpeedLimits.ENABLED) Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            // Heads-up for the next posted limit, a few seconds before the sign
            AnimatedVisibility(
                visible = upcomingLimitMph != null && !noLimit,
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
                estimatedLimit = estimatedLimit,
                noLimit = noLimit,
                isViolating = isViolating,
                useMetric = useMetric,
                onClick = onTapSpeedLimit,
                onHold = onHoldSpeedLimit
            )
        }
    }
}

/**
 * Speed limits are off. Instead of a card on the map (one more thing to look at while driving),
 * the driver agrees to obey the laws of the road now and then, when the app opens.
 */
@Composable
internal fun RoadLawsAgreementDialog(onAgree: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = {},
        properties = androidx.compose.ui.window.DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false
        ),
        title = { Text("Drive safely", fontWeight = FontWeight.SemiBold) },
        text = {
            Text(
                "${com.kudari.app.model.SpeedLimits.ROAD_LAWS_NOTICE}. Kudari doesn't show speed limits. " +
                    "Watch for posted signs, follow traffic laws and road conditions, and don't use your phone while driving."
            )
        },
        confirmButton = {
            androidx.compose.material3.TextButton(
                onClick = onAgree,
                modifier = Modifier.testTag("road_laws_agree")
            ) { Text("I agree", fontWeight = FontWeight.Bold) }
        },
        modifier = Modifier.testTag("road_laws_dialog")
    )
}

@Composable
internal fun StageTimerPill(
    startedAtMs: Long?,
    lastStageTimeMs: Long?,
    modifier: Modifier = Modifier,
    ghostDeltaMs: Long? = null,
    bestMs: Long? = null,
    overLimitSeconds: Int = 0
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
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = text,
                style = TelemetryNumberStyle.copy(fontSize = 18.sp, lineHeight = 20.sp),
                color = if (running) HyperMint else Color.White
            )
            // Live gap to the best run: green ahead, red behind.
            if (running && ghostDeltaMs != null) {
                val ahead = ghostDeltaMs <= 0L
                Text(
                    text = (if (ahead) "-" else "+") + formatGhostDelta(kotlin.math.abs(ghostDeltaMs)),
                    style = TelemetryNumberStyle.copy(fontSize = 15.sp, lineHeight = 18.sp),
                    color = if (ahead) HyperMint else SignalCrimson,
                    modifier = Modifier.testTag("ghost_delta")
                )
            } else if (!running && bestMs != null) {
                Text(
                    text = "BEST ${formatStageTime(bestMs)}",
                    style = TelemetryNumberStyle.copy(fontSize = 13.sp, lineHeight = 16.sp),
                    color = Color(0xFFA1A1AA)
                )
            }
            if (running && overLimitSeconds > 0) {
                Text(
                    text = "OVER ${overLimitSeconds}s",
                    style = TelemetryNumberStyle.copy(fontSize = 13.sp, lineHeight = 16.sp),
                    color = SignalCrimson
                )
            }
        }
    }
}

/** Gap to the ghost: "1.4" under a minute, "1:02.3" above. */
internal fun formatGhostDelta(ms: Long): String {
    val tenths = (ms / 100L)
    val minutes = tenths / 600L
    val secTenths = tenths % 600L
    val sec = secTenths / 10L
    val t = secTenths % 10L
    return if (minutes > 0) "$minutes:${sec.toString().padStart(2, '0')}.$t" else "$sec.$t"
}

/** What TalkBack reads for the speed limit sign, e.g. "Speed limit 45 mph, over the limit". */
internal fun speedLimitSpoken(speedLimitMph: Int, estimated: Boolean, over: Boolean, useMetric: Boolean): String {
    val value = "${UnitFormatter.formatSpeedInt(speedLimitMph.toDouble(), useMetric)} ${UnitFormatter.speedUnit(useMetric)}"
    val base = if (estimated) "Estimated speed limit $value" else "Speed limit $value"
    return if (over) "$base, over the limit" else base
}

/** What TalkBack reads for the live speed, which the screen shows as a bare number. */
internal fun liveSpeedSpoken(speedMph: Double, over: Boolean, useMetric: Boolean): String {
    val value = "${UnitFormatter.formatSpeedInt(speedMph, useMetric)} ${UnitFormatter.speedUnit(useMetric)}"
    return if (over) "Speed $value, over the limit" else "Speed $value"
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SpeedLimitRoadSign(
    speedLimitMph: Int,
    /** True when no posted limit is known and the number is a guess from the road type. */
    estimatedLimit: Boolean = false,
    /** True in a parking lot, on a driveway or off road, where there is no limit: shows a dash. */
    noLimit: Boolean = false,
    isViolating: Boolean,
    useMetric: Boolean,
    /** Looks the limit up again. */
    onClick: () -> Unit,
    /** Opens the limit options. */
    onHold: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = Color.White,
        border = BorderStroke(
            width = 2.5.dp,
            color = if (isViolating) SignalCrimson else if (estimatedLimit || noLimit) InkPrimary.copy(alpha = 0.35f) else InkPrimary
        ),
        shadowElevation = kudariShadow(4.dp),
        modifier = modifier
            .combinedClickable(
                onClickLabel = "check the limit again",
                onLongClickLabel = "speed limit options",
                onLongClick = onHold,
                onClick = onClick
            )
            .semantics(mergeDescendants = true) {
                contentDescription = if (noLimit) {
                    "No speed limit here"
                } else {
                    speedLimitSpoken(speedLimitMph, estimatedLimit, isViolating, useMetric)
                }
            }
            .testTag("speed_limit_sign")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Speeding is shown in words as well as red, for drivers who can't tell the colours apart.
            Text(
                text = when {
                    isViolating -> "OVER"
                    noLimit -> "LIMIT"
                    estimatedLimit -> "EST."
                    else -> "LIMIT"
                },
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, lineHeight = 13.sp),
                color = when {
                    isViolating -> SignalCrimson
                    estimatedLimit || noLimit -> InkPrimary.copy(alpha = 0.55f)
                    else -> InkPrimary
                },
                fontWeight = FontWeight.ExtraBold
            )
            Text(
                text = if (noLimit) "--" else UnitFormatter.formatSpeedInt(speedLimitMph.toDouble(), useMetric),
                style = TelemetryNumberStyle.copy(fontSize = 24.sp, lineHeight = 25.sp),
                color = if (isViolating) SignalCrimson else if (estimatedLimit || noLimit) InkPrimary.copy(alpha = 0.55f) else InkPrimary
            )
        }
    }
}

@Composable
internal fun SpeedViolationPill(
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
internal fun StartDrivePrimaryButton(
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
internal fun OsmAttributionPill(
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
                "Esri, Maxar, Earthstar Geographics • © OpenStreetMap"
            } else {
                "© OpenStreetMap contributors"
            },
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
        )
    }
}

/**
 * On screen when the car is moving but no drive was started, beside the speed limit sign: a big
 * live speed, with everything else out of the way.
 * Tapping it brings the rest of the map controls back for a little while.
 */
@Composable
internal fun CruiseSpeedometer(
    currentSpeedMph: Double,
    useMetric: Boolean,
    onTap: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = kudariShape(16.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = kudariShadow(4.dp),
        modifier = modifier
            .clickable(onClickLabel = "Show map controls", onClick = onTap)
            .testTag("cruise_speedometer")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = UnitFormatter.formatSpeedInt(rememberSmoothedTelemetry(currentSpeedMph), useMetric),
                style = TelemetryNumberStyle.copy(fontSize = 44.sp, lineHeight = 44.sp),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .semantics { contentDescription = liveSpeedSpoken(currentSpeedMph, false, useMetric) }
                    .testTag("cruise_speed_readout")
            )
            Text(
                text = UnitFormatter.speedUnit(useMetric).uppercase(),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

/**
 * Soft red glow around the screen edges while a stage run is over the limit. It fades in and out
 * and breathes slowly (still when "Remove animations" is on), never covers the middle of the map,
 * and lets every touch through.
 */
@Composable
internal fun OverLimitEdgeGlow(visible: Boolean, modifier: Modifier = Modifier) {
    val reduceMotion = com.kudari.app.ui.components.rememberReduceMotion()
    androidx.compose.animation.AnimatedVisibility(
        visible = visible,
        enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(600)),
        exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(900)),
        modifier = modifier
    ) {
        val strength = if (reduceMotion) {
            0.32f
        } else {
            val pulse = androidx.compose.animation.core.rememberInfiniteTransition(label = "overLimitGlow")
            val v by pulse.animateFloat(
                initialValue = 0.22f,
                targetValue = 0.40f,
                animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                    animation = androidx.compose.animation.core.tween(1_800, easing = androidx.compose.animation.core.FastOutSlowInEasing),
                    repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
                ),
                label = "overLimitGlowStrength"
            )
            v
        }
        androidx.compose.foundation.Canvas(
            modifier = Modifier
                .fillMaxSize()
                .testTag("over_limit_glow")
        ) {
            val depth = minOf(size.width, size.height) * 0.14f
            val red = Color(0xFFFF2D4A)
            val edge = red.copy(alpha = strength)
            val clear = red.copy(alpha = 0f)
            fun band(start: Offset, end: Offset, topLeft: Offset, bandSize: Size) = drawRect(
                brush = androidx.compose.ui.graphics.Brush.linearGradient(listOf(edge, clear), start = start, end = end),
                topLeft = topLeft,
                size = bandSize
            )
            band(Offset(0f, 0f), Offset(0f, depth), Offset.Zero, Size(size.width, depth))
            band(Offset(0f, size.height), Offset(0f, size.height - depth), Offset(0f, size.height - depth), Size(size.width, depth))
            band(Offset(0f, 0f), Offset(depth, 0f), Offset.Zero, Size(depth, size.height))
            band(Offset(size.width, 0f), Offset(size.width - depth, 0f), Offset(size.width - depth, 0f), Size(depth, size.height))
        }
    }
}

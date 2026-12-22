package com.kudari.app.ui.components

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothDrive
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kudari.app.AppContainer
import com.kudari.app.tracking.CarStart
import com.kudari.app.tracking.CarStartRules

/**
 * Settings for starting a drive with Kudari closed: when the car's Bluetooth connects, or when the
 * phone senses driving. Each permission is asked for only when its switch is turned on.
 */
@Composable
fun CarStartSettingsSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val store = remember { AppContainer.get(context).carStartStore }
    val settings by store.settings.collectAsStateWithLifecycle()

    // Permissions can change in Android's settings, so look again each time the screen comes back.
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        refresh++
        onPauseOrDispose { }
    }
    val bluetoothAllowed = remember(refresh) { CarStart.hasBluetooth(context) }
    val motionAllowed = remember(refresh) { CarStart.hasMotion(context) }
    val backgroundAllowed = remember(refresh) { CarStart.hasBackgroundLocation(context) }
    val devices = remember(refresh, settings.bluetoothEnabled) {
        if (settings.bluetoothEnabled) CarStart.pairedDevices(context) else emptyList()
    }

    val bluetoothPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        store.setBluetoothEnabled(granted)
        refresh++
    }
    val motionPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        store.setMotionEnabled(granted)
        if (granted) CarStart.syncMotionDetection(context)
        refresh++
    }
    val backgroundPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh++ }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        StartRow(
            icon = Icons.Rounded.BluetoothDrive,
            title = "Start when my car's Bluetooth connects",
            description = "Works with Kudari closed. Pick your car below",
            checked = settings.bluetoothEnabled && bluetoothAllowed,
            onCheckedChange = { on ->
                if (on && !bluetoothAllowed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    bluetoothPermission.launch(Manifest.permission.BLUETOOTH_CONNECT)
                } else {
                    store.setBluetoothEnabled(on)
                }
            },
            testTag = "settings_bluetooth_start_switch"
        )
        if (settings.bluetoothEnabled && bluetoothAllowed) {
            var showAll by rememberSaveable { mutableStateOf(false) }
            val likely = CarStartRules.likelyCars(devices, settings.carAddresses)
            if (devices.isEmpty()) {
                Note("No paired devices found. Turn Bluetooth on and pair your phone with your car first.")
            } else if (likely.isEmpty() && !showAll) {
                Note("None of your paired devices looks like a car. If yours is missing, show all devices.")
            }
            Column {
                (if (showAll) devices else likely).forEach { device ->
                    val picked = device.address in settings.carAddresses
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .toggleable(value = picked, role = Role.Checkbox) { store.setCar(device.address, it) }
                            .padding(start = 18.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Checkbox(checked = picked, onCheckedChange = null)
                        Text(
                            text = device.name + if (showAll && device.kind == CarStartRules.DeviceKind.CAR) " (car)" else "",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
            if (likely.size < devices.size) {
                TextButton(
                    onClick = { showAll = !showAll },
                    modifier = Modifier.testTag("settings_bluetooth_show_all_button")
                ) { Text(if (showAll) "Show only cars" else "Show all devices") }
            }
        }
        StartRow(
            icon = Icons.Rounded.DirectionsCar,
            title = "Start when driving is sensed",
            description = "Works with Kudari closed, in any car. Can take a minute or two, and rides as a passenger count too",
            checked = settings.motionEnabled && motionAllowed,
            onCheckedChange = { on ->
                if (on && !motionAllowed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    motionPermission.launch(Manifest.permission.ACTIVITY_RECOGNITION)
                } else {
                    store.setMotionEnabled(on)
                    CarStart.syncMotionDetection(context)
                }
            },
            testTag = "settings_motion_start_switch"
        )
        if (settings.anyEnabled && !backgroundAllowed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Note(
                "Right now you'll get a notification to tap. To let drives start by themselves, set location to " +
                    "\"Allow all the time\". Kudari then uses your location in the background only while a drive is recording."
            )
            OutlinedButton(
                onClick = { backgroundPermission.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION) },
                modifier = Modifier.testTag("settings_background_location_button")
            ) { Text("Change location setting") }
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun StartRow(
    icon: ImageVector,
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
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
        Switch(checked = checked, onCheckedChange = onCheckedChange, modifier = Modifier.testTag(testTag))
    }
}

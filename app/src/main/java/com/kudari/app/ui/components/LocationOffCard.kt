package com.kudari.app.ui.components

import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.LocationManager
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.kudari.app.R
import com.kudari.app.ui.theme.SolarAmber
import com.kudari.app.ui.theme.kudariShadow
import com.kudari.app.ui.theme.kudariShape

private fun isLocationTurnedOn(context: Context): Boolean {
    val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return true
    return LocationManagerCompat.isLocationEnabled(manager)
}

/** Whether location is switched on in the phone's settings, kept up to date while on screen. */
@Composable
internal fun rememberLocationTurnedOn(): Boolean {
    val context = LocalContext.current
    var turnedOn by remember { mutableStateOf(isLocationTurnedOn(context)) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(received: Context, intent: Intent) {
                turnedOn = isLocationTurnedOn(received)
            }
        }
        val changes = IntentFilter(LocationManager.PROVIDERS_CHANGED_ACTION).apply {
            addAction(LocationManager.MODE_CHANGED_ACTION)
        }
        ContextCompat.registerReceiver(context, receiver, changes, ContextCompat.RECEIVER_NOT_EXPORTED)
        turnedOn = isLocationTurnedOn(context)
        onDispose { context.unregisterReceiver(receiver) }
    }
    return turnedOn
}

/** Kudari is allowed to use location, but the phone has it switched off, so no fix can ever come. */
@Composable
internal fun LocationOffCard() {
    val context = LocalContext.current
    Surface(
        shape = kudariShape(12.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
        border = BorderStroke(1.dp, SolarAmber.copy(alpha = 0.7f)),
        shadowElevation = kudariShadow(3.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(R.string.location_off_title),
                style = MaterialTheme.typography.titleSmall,
                color = SolarAmber,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = stringResource(R.string.location_off_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(
                onClick = {
                    try {
                        context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                    } catch (_: ActivityNotFoundException) {
                        // A phone without that screen: the text above still says what to do.
                    }
                },
                shape = kudariShape(8.dp),
                modifier = Modifier.testTag("open_location_settings_button")
            ) {
                Text(text = stringResource(R.string.location_off_open), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

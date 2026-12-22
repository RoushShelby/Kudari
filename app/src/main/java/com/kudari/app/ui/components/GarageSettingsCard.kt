package com.kudari.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kudari.app.data.garage.GarageRepository
import com.kudari.app.ui.screens.GarageDialog
import com.kudari.app.ui.theme.kudariShape

/** Entry to the Garage (early test, Settings > Fun). The Garage itself opens full screen. */
@Composable
fun GarageSettingsCard() {
    val context = LocalContext.current
    val repo = remember { GarageRepository(context) }
    val cars by repo.observeCars().collectAsStateWithLifecycle(initialValue = emptyList())
    var open by remember { mutableStateOf(false) }
    val driving = cars.firstOrNull { it.id == repo.store.activeCarId }

    Surface(
        shape = kudariShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("garage_settings_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.DirectionsCar, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.padding(start = 10.dp)) {
                    Text("Garage (early test)", fontWeight = FontWeight.SemiBold)
                    Text(
                        when {
                            cars.isEmpty() -> "Pick a car to drive. It shows on its card and as your map marker."
                            driving != null -> "Driving ${driving.name} · ${cars.size} in your Garage"
                            else -> "${cars.size} in your Garage"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Button(
                onClick = { open = true },
                shape = kudariShape(10.dp),
                modifier = Modifier.testTag("garage_open")
            ) { Text("Open Garage") }
        }
    }

    if (open) GarageDialog(onClose = { open = false })
}

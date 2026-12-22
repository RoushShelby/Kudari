package com.kudari.app.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kudari.app.AppContainer
import com.kudari.app.data.garage.GarageRepository
import com.kudari.app.data.roads.RoadLine
import com.kudari.app.model.DriveTrip

/** The line that says what a saved drive found, such as "3 new roads!". Empty when it found nothing. */
@Composable
fun TripFindsRow(trip: DriveTrip, useMetric: Boolean, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val book by AppContainer.get(LocalContext.current).roadBook.book.collectAsStateWithLifecycle()
    DriveFindsRow(book?.finds?.get(trip.id), useMetric, onOpen, modifier)
}

/** The full page behind [TripFindsRow], which can lead on to the Road Book. */
@Composable
fun TripFindsDialog(trip: DriveTrip, useMetric: Boolean, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val roads = AppContainer.get(context).roadBook
    val garage = remember { GarageRepository(context) }
    val book by roads.book.collectAsStateWithLifecycle()
    val cars by remember(garage) { garage.observeCars() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val progress by remember(garage) { garage.observeProgress() }.collectAsStateWithLifecycle(initialValue = emptyMap())
    val route = remember(trip.id) {
        val points = trip.parsedRoutePoints()
        RoadLine(DoubleArray(points.size) { points[it].lat }, DoubleArray(points.size) { points[it].lng })
    }
    var showBook by remember { mutableStateOf(false) }
    val finds = book?.finds?.get(trip.id) ?: return
    DriveFindsDialog(
        finds = finds,
        route = route,
        car = cars.firstOrNull { it.id == finds.vehicleId },
        progress = progress[finds.vehicleId],
        useMetric = useMetric,
        onRoadBook = { showBook = true },
        onDismiss = onDismiss
    )
    if (showBook) RoadBookDialog(roads, cars, useMetric) { showBook = false }
}

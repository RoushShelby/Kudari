package com.kudari.app.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kudari.app.AppContainer
import com.kudari.app.model.DriveTrip

/** The line that says what a saved drive found, such as "3 new roads!". It opens the [DriveCompleteDialog]. */
@Composable
fun TripFindsRow(trip: DriveTrip, useMetric: Boolean, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val book by AppContainer.get(LocalContext.current).roadBook.book.collectAsStateWithLifecycle()
    DriveFindsRow(book?.finds?.get(trip.id), useMetric, onOpen, modifier)
}

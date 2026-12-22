package com.kudari.app.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.kudari.app.AppContainer
import com.kudari.app.data.GpsTelemetryManager
import com.kudari.app.data.SavedPlacesStore
import com.kudari.app.data.TrafficAndRoutingService

/** Builds the drive view model, for the app's screen and for drives started with the app closed. */
fun kudariViewModelFactory(context: Context, currentUserId: String?): ViewModelProvider.Factory {
    val app = context.applicationContext
    return viewModelFactory {
        initializer {
            val container = AppContainer.get(app)
            KudariViewModel(
                tripRepository = container.tripRepository,
                localPrefsStore = container.backupPrefsStore,
                trafficService = TrafficAndRoutingService(app),
                gpsManager = GpsTelemetryManager(app),
                currentUserId = currentUserId,
                savedPlacesStore = SavedPlacesStore(app),
                saveScope = container.appScope,
                voiceAnnouncer = container.voiceSpeaker,
                speedLimitEngine = container.speedLimitEngine,
                stageStore = container.stageStore,
                placeIndexFile = container.placeIndexFile,
                routeControlsService = container.routeControlsService
            )
        }
    }
}

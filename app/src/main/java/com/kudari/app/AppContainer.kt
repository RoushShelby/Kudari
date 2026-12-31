package com.kudari.app

import android.content.Context
import android.telephony.TelephonyManager
import com.kudari.app.audio.VoiceDirectionsSpeaker
import com.kudari.app.audio.VoiceTuning
import com.kudari.app.data.KudariDatabase
import com.kudari.app.data.LocalBackupPreferencesStore
import com.kudari.app.data.TripRepository
import com.kudari.app.model.EnforcementAlerts
import com.kudari.app.ui.theme.ThemePreferencesStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * One copy of the app-wide stores, shared by the phone UI and the Android Auto session, so both
 * see the same settings and trips. [appScope] lives as long as the process: a save started there
 * is not cancelled when a screen or the car session closes.
 */
class AppContainer private constructor(context: Context) {
    val backupPrefsStore = LocalBackupPreferencesStore(context)
    /** The look and colors. One copy, so a palette restored from a backup shows right away. */
    val themeStore = ThemePreferencesStore(context)
    val tripRepository = TripRepository(
        context = context,
        localTripDao = KudariDatabase.getInstance(context).localTripDao(),
        localPrefsStore = backupPrefsStore,
        theme = themeStore
    )
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** One voice for directions, shared by the drive screen and the Settings voice picker. */
    val voiceSpeaker = VoiceDirectionsSpeaker(context) {
        val s = backupPrefsStore.backupSettings.value
        VoiceTuning(
            voiceName = s.voiceName,
            rate = s.voiceRate,
            pitch = s.voicePitch,
            pauseOtherAudio = s.pauseMusicForDirections
        )
    }

    /** Speed limits for the phone screen and Android Auto, with road data cached on the phone. */
    val speedLimitEngine = com.kudari.app.speedlimit.SpeedLimitEngine(
        context,
        com.kudari.app.speedlimit.TomTomSpeedLimits(com.kudari.app.BuildConfig.TOMTOM_API_KEY)
    )

    /** What may start a drive while the app is closed (car Bluetooth, sensed driving). */
    val carStartStore = com.kudari.app.tracking.CarStartStore(context)

    /** Traffic lights and stop signs along routes. */
    val routeControlsService = com.kudari.app.data.RouteControlsService()

    /** The roads the driver has collected. It follows the saved drives once [startRoadBook] is called. */
    val roadBook by lazy {
        com.kudari.app.data.roads.RoadBookRepository(
            context = context,
            source = object : com.kudari.app.data.roads.RoadSource {
                override suspend fun tile(key: String, mayDownload: Boolean) =
                    speedLimitEngine.store.tileForHistory(key, mayDownload)

                override suspend fun ways(query: String) = speedLimitEngine.store.waysForHistory(query)
            },
            recording = com.kudari.app.auto.DriveAutoBridge.snapshot
                .map { it.recordingState != com.kudari.app.model.RecordingState.IDLE }
        )
    }

    fun startRoadBook() = roadBook.start(appScope)

    /** Gives the driver their achievements, once [startAchievements] is called. */
    val achievements by lazy {
        com.kudari.app.data.garage.AchievementTracker(
            garage = com.kudari.app.data.garage.GarageRepository(context),
            book = roadBook.book,
            recording = com.kudari.app.auto.DriveAutoBridge.snapshot
                .map { it.recordingState != com.kudari.app.model.RecordingState.IDLE },
            onEarned = tripRepository::onGarageChanged
        )
    }

    fun startAchievements() = achievements.start(appScope)

    /** Saved rally stages and their best runs. */
    val stageStore = com.kudari.app.data.StageStore(context)

    /** Where places seen on the map are kept between launches, for instant offline search. */
    val placeIndexFile = java.io.File(context.filesDir, "place-index.tsv")

    init {
        // Beta Tester is earned by using a build from before the Play Store release, and kept after it.
        if (BuildConfig.BETA_TESTING) appScope.launch(Dispatchers.IO) {
            com.kudari.app.data.garage.GarageStore(context)
                .earn(com.kudari.app.data.garage.GarageAchievement.BETA_TESTER)
        }
        appScope.launch { themeStore.settings.drop(1).collect { tripRepository.onThemeChanged() } }
        appScope.launch(Dispatchers.IO) { com.kudari.app.data.LocalPlaceIndex.load(placeIndexFile) }
        val tm = context.getSystemService(TelephonyManager::class.java)
        val country = listOfNotNull(tm?.simCountryIso, tm?.networkCountryIso, java.util.Locale.getDefault().country)
            .firstOrNull { it.isNotBlank() }
        EnforcementAlerts.setCountry(country)
    }

    companion object {
        @Volatile private var instance: AppContainer? = null

        fun get(context: Context): AppContainer = instance ?: synchronized(this) {
            instance ?: AppContainer(context.applicationContext).also { instance = it }
        }
    }
}

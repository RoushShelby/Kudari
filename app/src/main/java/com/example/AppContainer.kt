package com.example

import android.content.Context
import android.telephony.TelephonyManager
import com.example.data.DrivePulseDatabase
import com.example.data.LocalBackupPreferencesStore
import com.example.data.TripRepository
import com.example.model.EnforcementAlerts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * One copy of the app-wide stores, shared by the phone UI and the Android Auto session, so both
 * see the same settings and trips. [appScope] lives as long as the process: a save started there
 * is not cancelled when a screen or the car session closes.
 */
class AppContainer private constructor(context: Context) {
    val backupPrefsStore = LocalBackupPreferencesStore(context)
    val tripRepository = TripRepository(
        context = context,
        localTripDao = DrivePulseDatabase.getInstance(context).localTripDao(),
        localPrefsStore = backupPrefsStore
    )
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    init {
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

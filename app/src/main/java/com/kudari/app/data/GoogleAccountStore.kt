package com.kudari.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The Google account the driver signed in with. Replaces the old Firebase Auth user. */
data class GoogleDriveAccount(
    val id: String,
    val email: String,
    val displayName: String,
    val photoUrl: String?
)

/**
 * Process-wide holder for the signed-in Google account, persisted in SharedPreferences so the
 * phone UI and the Android Auto session see the same account.
 */
object GoogleAccountStore {
    private const val PREFS_NAME = "kudari_google_account"
    private const val KEY_ID = "id"
    private const val KEY_EMAIL = "email"
    private const val KEY_NAME = "display_name"
    private const val KEY_PHOTO = "photo_url"

    private val _account = MutableStateFlow<GoogleDriveAccount?>(null)
    val account: StateFlow<GoogleDriveAccount?> = _account.asStateFlow()

    @Volatile
    private var loaded = false

    fun init(context: Context): GoogleAccountStore {
        if (!loaded) {
            synchronized(this) {
                if (!loaded) {
                    val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    val id = prefs.getString(KEY_ID, null)
                    _account.value = if (id.isNullOrBlank()) null else GoogleDriveAccount(
                        id = id,
                        email = prefs.getString(KEY_EMAIL, "").orEmpty(),
                        displayName = prefs.getString(KEY_NAME, "").orEmpty(),
                        photoUrl = prefs.getString(KEY_PHOTO, null)
                    )
                    loaded = true
                }
            }
        }
        return this
    }

    fun current(context: Context): GoogleDriveAccount? = init(context).account.value

    fun save(context: Context, account: GoogleDriveAccount) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_ID, account.id)
            .putString(KEY_EMAIL, account.email)
            .putString(KEY_NAME, account.displayName)
            .putString(KEY_PHOTO, account.photoUrl)
            .apply()
        loaded = true
        _account.value = account
    }

    fun clear(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().clear().apply()
        loaded = true
        _account.value = null
    }
}

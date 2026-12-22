package com.kudari.app.data.garage

import android.content.Context
import android.content.SharedPreferences

/** What the map draws at the driver's position. */
enum class MapMarkerMode {
    /** The Garage car being driven, falling back to the dot when there is none. */
    CAR,
    /** Kudari's classic cyan dot. */
    DOT;

    companion object {
        fun fromKey(key: String?): MapMarkerMode = entries.firstOrNull { it.name == key } ?: CAR
    }
}

/** Small Garage settings: which car is being driven and what the map marker shows. */
class GarageStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** The car new drives are logged to and the map marker shows, or null for none. */
    var activeCarId: String?
        get() = prefs.getString(KEY_ACTIVE_CAR, null)?.takeIf { it.isNotBlank() }
        set(value) {
            prefs.edit().putString(KEY_ACTIVE_CAR, value).apply()
        }

    var markerMode: MapMarkerMode
        get() = MapMarkerMode.fromKey(prefs.getString(KEY_MARKER_MODE, null))
        set(value) {
            prefs.edit().putString(KEY_MARKER_MODE, value.name).apply()
        }

    /** Every achievement this driver has, with when it was earned in ms. */
    val achievements: Map<GarageAchievement, Long>
        get() = GarageAchievement.entries
            .filter { prefs.contains(KEY_ACHIEVEMENT + it.key) }
            .associateWith { prefs.getLong(KEY_ACHIEVEMENT + it.key, 0L) }

    /** Gives an achievement. One the driver already has keeps the earlier time. */
    fun earn(achievement: GarageAchievement, atMs: Long = System.currentTimeMillis()) {
        val key = KEY_ACHIEVEMENT + achievement.key
        if (prefs.contains(key) && prefs.getLong(key, 0L) <= atMs) return
        prefs.edit().putLong(key, atMs).apply()
    }

    /** The Beta Tester achievement: this driver used Kudari before its Play Store release. */
    val betaTester: Boolean
        get() = GarageAchievement.BETA_TESTER in achievements

    /** The name on the cards this driver shares, or empty. Never filled in from their account. */
    var driverName: String
        get() = prefs.getString(KEY_DRIVER_NAME, null).orEmpty()
        set(value) {
            prefs.edit().putString(KEY_DRIVER_NAME, FriendCard.cleanDriver(value)).apply()
        }

    /** The social media handle on the cards this driver shares, or null. Only what they typed in. */
    var social: SocialHandle?
        get() = SocialPlatform.fromKey(prefs.getString(KEY_SOCIAL_PLATFORM, null))
            ?.let { SocialHandle.read(it, prefs.getString(KEY_SOCIAL_HANDLE, null).orEmpty()) }
        set(value) {
            prefs.edit()
                .putString(KEY_SOCIAL_PLATFORM, value?.platform?.name)
                .putString(KEY_SOCIAL_HANDLE, value?.handle)
                .apply()
        }

    /** Own pictures already in the Drive backup, as "folder id/car id", so each is sent once. */
    var backedUpArt: Set<String>
        get() = prefs.getStringSet(KEY_BACKED_UP_ART, null)?.toSet().orEmpty()
        set(value) {
            prefs.edit().putStringSet(KEY_BACKED_UP_ART, value).apply()
        }

    companion object {
        const val PREFS_NAME = "kudari_garage"
        private const val KEY_DRIVER_NAME = "driver_name"
        private const val KEY_SOCIAL_PLATFORM = "social_platform"
        private const val KEY_SOCIAL_HANDLE = "social_handle"
        private const val KEY_ACTIVE_CAR = "active_car_id"
        private const val KEY_MARKER_MODE = "map_marker_mode"
        private const val KEY_ACHIEVEMENT = "achievement_"
        private const val KEY_BACKED_UP_ART = "backed_up_art"

        /**
         * A newly added car becomes the car being driven, and the map marker switches to it, so
         * it shows up on the map straight away. The classic dot stays one tap away.
         */
        const val NEW_CAR_BECOMES_MARKER = true
    }
}
